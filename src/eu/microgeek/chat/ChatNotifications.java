package eu.microgeek.chat;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.webkit.CookieManager;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Okresowe sprawdzanie czatu w tle (bez FCM/push), co 5, 15 albo 30 minut
 * (wybór w menu, domyślnie 5 minut).
 * Defensywnie: brak sesji, 403, błąd sieci albo nierozpoznana struktura strony
 * oznaczają ciche zakończenie — bez powiadomienia i bez zmiany zapamiętanego stanu,
 * chyba że udało się odczytać najnowszy identyfikator wiadomości.
 *
 * Wzmianki (od 1.8): nowe wiadomości (id większe od zapamiętanego) są wycinane
 * ze strony czatu jako osobne bloki HTML i przeglądane w poszukiwaniu wzmianki
 * @nick użytkownika (nick z zapisanych danych logowania, więc działa dla
 * każdego zalogowanego użytkownika, nie tylko jednego). Sam nick bez @ nie
 * jest wzmianką. Własne wiadomości są pomijane. Gdy parsowanie się
 * nie uda, aplikacja pokazuje zwykłe powiadomienie — nigdy nie zgaduje wzmianki.
 */
public final class ChatNotifications {

    public static final String PREFS = "settings";
    public static final String PREF_ENABLED = "notifications_enabled";
    public static final String PREF_MENTIONS_ENABLED = "mention_notifications_enabled";
    public static final String PREF_INTERVAL_MINUTES = "notifications_interval_minutes";
    public static final String PREF_LAST_ID = "notifications_last_message_id";
    public static final String PREF_URL = "chat_url";
    public static final String DEFAULT_URL = "https://microgeek.eu/app.php/mchat";

    private static final String CHANNEL_ID = "mchat_new_messages";
    private static final String MENTION_CHANNEL_ID = "mchat_mentions";
    private static final int NOTIFICATION_ID = 1301;
    private static final int MENTION_NOTIFICATION_ID = 1302;
    private static final int REQUEST_CODE = 1301;
    private static final int MENTION_REQUEST_CODE = 1302;
    /**
     * Domyślny interwał sprawdzania: 5 minut (Grzegorz chciał częściej niż
     * dotychczasowe 15; w menu można wybrać 15 albo 30 minut dla baterii).
     * Android (Doze/oszczędzanie baterii) może alarmy opóźniać.
     */
    static final int DEFAULT_INTERVAL_MINUTES = 5;

    private static final long[] MENTION_VIBRATION = {0L, 250L, 100L, 250L, 100L, 400L};

    private static final Pattern[] ID_PATTERNS = {
            Pattern.compile("data-mchat-id\\s*=\\s*[\"'](\\d+)[\"']"),
            Pattern.compile("id\\s*=\\s*[\"']mess(\\d+)[\"']"),
            Pattern.compile("mchat-message-(\\d+)"),
            Pattern.compile("[?&]message_id=(\\d+)")
    };

    /** Link autora: klasa username / username-coloured (phpBB). */
    private static final Pattern AUTHOR_PATTERN = Pattern.compile(
            "class\\s*=\\s*[\"'][^\"']*\\busername(?:-coloured)?\\b[^\"']*[\"'][^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    /** Awaryjnie: link do profilu autora. */
    private static final Pattern PROFILE_PATTERN = Pattern.compile(
            "memberlist\\.php\\?mode=viewprofile[^\"']*[\"'][^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");

    /** Znaczniki końca listy wiadomości — ostatni blok ucinamy przed nimi. */
    private static final String[] BLOCK_END_MARKERS = {
            "mchat-panel", "mchat-whois", "mchat-stats", "WHO IS CHATTING",
            "id=\"mchat-input\"", "id='mchat-input'", "mchat-input",
            "page-footer", "overall_footer"
    };

    /**
     * Czy aplikacja jest na pierwszym planie (MainActivity w onResume).
     * Gdy jest otwarta na ekranie, nie wysyłamy powiadomień — użytkownik
     * i tak widzi czat. Ustawiane z wątku UI, czytane z wątku sprawdzania.
     */
    private static volatile boolean appInForeground;

    public static void setAppInForeground(boolean foreground) {
        appInForeground = foreground;
    }

    public static boolean isAppInForeground() {
        return appInForeground;
    }

    /** Kasuje wiszące powiadomienia aplikacji (przy otwarciu aplikacji). */
    public static void cancelAllNotifications(Context context) {
        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.cancel(NOTIFICATION_ID);
            nm.cancel(MENTION_NOTIFICATION_ID);
        }
    }

    private ChatNotifications() {
    }

    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(PREF_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
        if (enabled) {
            schedule(context);
        } else {
            cancel(context);
        }
    }

    /** Wyraźne powiadomienia o wzmiankach; domyślnie włączone, działają w ramach powiadomień. */
    public static boolean isMentionsEnabled(Context context) {
        return prefs(context).getBoolean(PREF_MENTIONS_ENABLED, true);
    }

    public static void setMentionsEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(PREF_MENTIONS_ENABLED, enabled).apply();
    }

    /** Dozwolone interwały sprawdzania czatu w tle (minuty). */
    static boolean isAllowedInterval(int minutes) {
        return minutes == 1 || minutes == 3 || minutes == 5
                || minutes == 10 || minutes == 15;
    }

    /** Interwał sprawdzania czatu w tle w minutach: 1, 3, 5, 10 albo 15 (domyślnie 5). */
    public static int getIntervalMinutes(Context context) {
        int minutes = prefs(context).getInt(PREF_INTERVAL_MINUTES, DEFAULT_INTERVAL_MINUTES);
        // Stare ustawienie 30 minut z 1.8 nie ma odpowiednika — wraca do 5.
        return isAllowedInterval(minutes) ? minutes : DEFAULT_INTERVAL_MINUTES;
    }

    /** Zapisuje interwał i od razu przeprogramowuje alarm, jeśli powiadomienia są włączone. */
    public static void setIntervalMinutes(Context context, int minutes) {
        int value = isAllowedInterval(minutes) ? minutes : DEFAULT_INTERVAL_MINUTES;
        prefs(context).edit().putInt(PREF_INTERVAL_MINUTES, value).apply();
        if (isEnabled(context)) {
            cancel(context);
            schedule(context);
        }
    }

    private static long intervalMs(Context context) {
        return getIntervalMinutes(context) * 60L * 1000L;
    }

    public static void schedule(Context context) {
        if (!isEnabled(context)) {
            return;
        }
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm == null) {
            return;
        }
        long interval = intervalMs(context);
        long first = SystemClock.elapsedRealtime() + interval;
        alarm.setInexactRepeating(AlarmManager.ELAPSED_REALTIME_WAKEUP, first, interval,
                pendingIntent(context));
    }

    public static void cancel(Context context) {
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (alarm != null) {
            alarm.cancel(pendingIntent(context));
        }
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, ChatCheckReceiver.class);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags);
    }

    /** Zapamiętuje wiadomość widzianą w aplikacji, żeby nie powiadamiać o niej później. */
    public static void rememberSeen(Context context, long messageId) {
        if (messageId <= 0) {
            return;
        }
        SharedPreferences p = prefs(context);
        if (messageId > p.getLong(PREF_LAST_ID, 0L)) {
            p.edit().putLong(PREF_LAST_ID, messageId).apply();
        }
    }

    /** Wywoływane z wątku roboczego receivera. */
    public static void checkNow(Context context) {
        if (!isEnabled(context)) {
            return;
        }
        String chatUrl = prefs(context).getString(PREF_URL, DEFAULT_URL);
        if (!MainActivity.isTrustedUrl(chatUrl)) {
            // Ciasteczka sesji wysyłamy wyłącznie na https://microgeek.eu.
            // Inny zapisany adres = ciche pominięcie sprawdzenia.
            return;
        }
        String cookies = CookieManager.getInstance().getCookie(chatUrl);
        if (cookies == null || cookies.trim().isEmpty()) {
            return; // brak zapisanej sesji
        }

        HttpURLConnection conn = null;
        try {
            // Przekierowania obsługujemy ręcznie i podążamy za nimi tylko
            // w obrębie https://microgeek.eu, żeby nagłówek Cookie
            // z sesją nigdy nie poszedł na inny host.
            String target = chatUrl;
            String html = null;
            for (int redirect = 0; redirect <= 3; redirect++) {
                if (!MainActivity.isTrustedUrl(target)) {
                    return;
                }
                conn = (HttpURLConnection) new URL(target).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setInstanceFollowRedirects(false);
                conn.setRequestProperty("Cookie", cookies);
                conn.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android) MicroGeekCzat/1.8");
                conn.setRequestProperty("Accept", "text/html");
                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_MOVED_PERM
                        || code == HttpURLConnection.HTTP_MOVED_TEMP
                        || code == HttpURLConnection.HTTP_SEE_OTHER
                        || code == 307 || code == 308) {
                    String location = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (location == null) {
                        return;
                    }
                    target = new URL(new URL(target), location).toString();
                    continue;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    return; // m.in. 403 przy wygasłej sesji — cicho
                }
                html = readAll(conn.getInputStream());
                break;
            }
            if (html == null) {
                return;
            }
            if (html.contains("mode=login") && !html.contains("mchat")) {
                return;
            }
            long latestId = latestMessageId(html);
            if (latestId <= 0) {
                return; // nierozpoznana struktura — nie zgadujemy
            }

            SharedPreferences p = prefs(context);
            long lastId = p.getLong(PREF_LAST_ID, 0L);
            if (lastId == 0L) {
                // Pierwsze sprawdzenie: tylko punkt odniesienia, bez powiadomienia.
                p.edit().putLong(PREF_LAST_ID, latestId).apply();
                return;
            }
            if (latestId <= lastId) {
                return;
            }
            // Zapamiętujemy najnowszą wiadomość także na pierwszym planie:
            // użytkownik widzi czat na ekranie, więc wzmianka nie jest
            // zgubiona, a po zamknięciu aplikacji nie przyjdzie spóźnione
            // powiadomienie o czymś, co już widział.
            p.edit().putLong(PREF_LAST_ID, latestId).apply();
            if (appInForeground) {
                return; // aplikacja otwarta na ekranie — bez powiadomienia
            }

            String login = new CredentialsStore(context).savedLogin();
            List<Message> newMessages = parseMessages(html, lastId);
            if (!newMessages.isEmpty()) {
                Message mention = null;
                boolean hasForeign = false;
                for (Message message : newMessages) {
                    if (isOwn(message, login)) {
                        continue;
                    }
                    hasForeign = true;
                    if (mention == null && login != null
                            && mentionsNick(message.text, login.trim())) {
                        mention = message;
                    }
                }
                if (!hasForeign) {
                    return; // tylko własne wiadomości
                }
                if (mention != null && isMentionsEnabled(context)) {
                    showMentionNotification(context, mention);
                } else {
                    showNotification(context);
                }
                return;
            }

            // Nie udało się sparsować bloków wiadomości — zachowanie jak
            // dotychczas: zwykłe powiadomienie, bez zgadywania wzmianki.
            if (looksLikeOwnMessage(context, html, latestId)) {
                return;
            }
            showNotification(context);
        } catch (Exception ignored) {
            // Błąd sieci itd. — następna próba za interwał, bez spamowania.
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static long latestMessageId(String html) {
        long max = 0L;
        for (Pattern pattern : ID_PATTERNS) {
            Matcher m = pattern.matcher(html);
            while (m.find()) {
                try {
                    long id = Long.parseLong(m.group(1));
                    if (id > max) {
                        max = id;
                    }
                } catch (NumberFormatException ignored) {
                }
            }
            if (max > 0) {
                return max;
            }
        }
        return 0L;
    }

    /** Jedna wiadomość wycięta ze strony czatu. */
    static final class Message {
        final long id;
        final String author; // może być null, gdy nie udało się ustalić
        final String text;   // treść jako czysty tekst, bez nagłówka autora

        Message(long id, String author, String text) {
            this.id = id;
            this.author = author;
            this.text = text;
        }
    }

    /**
     * Wycina bloki wiadomości o id większym niż {@code afterId}.
     * Blok zaczyna się przy znaczniku id wiadomości i kończy przy następnym
     * bloku albo przy znaczniku końca listy (panel, „who is chatting”, stopka).
     * Zwraca pustą listę, gdy struktury nie da się rozpoznać.
     */
    static List<Message> parseMessages(String html, long afterId) {
        // Pozycje znaczników id; dla tego samego id zostaje najwcześniejsza.
        Map<Long, Integer> starts = new LinkedHashMap<>();
        for (Pattern pattern : ID_PATTERNS) {
            Matcher m = pattern.matcher(html);
            while (m.find()) {
                long id;
                try {
                    id = Long.parseLong(m.group(1));
                } catch (NumberFormatException ignored) {
                    continue;
                }
                if (id <= 0) {
                    continue;
                }
                Integer existing = starts.get(id);
                if (existing == null || m.start() < existing) {
                    starts.put(id, m.start());
                }
            }
            if (!starts.isEmpty()) {
                break; // pierwszy rozpoznany format id wystarcza
            }
        }
        if (starts.isEmpty()) {
            return Collections.emptyList();
        }

        List<Map.Entry<Long, Integer>> ordered =
                new ArrayList<>(starts.entrySet());
        Collections.sort(ordered, new Comparator<Map.Entry<Long, Integer>>() {
            @Override
            public int compare(Map.Entry<Long, Integer> a, Map.Entry<Long, Integer> b) {
                return a.getValue().compareTo(b.getValue());
            }
        });

        List<Message> result = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            long id = ordered.get(i).getKey();
            if (id <= afterId) {
                continue;
            }
            int start = ordered.get(i).getValue();
            int end = (i + 1 < ordered.size())
                    ? ordered.get(i + 1).getValue()
                    : html.length();
            end = Math.min(end, start + 12000);
            String block = html.substring(start, Math.min(end, html.length()));
            block = cutAtBlockEnd(block);
            String author = extractAuthor(block);
            String text = extractText(block, author);
            result.add(new Message(id, author, text));
        }
        return result;
    }

    private static String cutAtBlockEnd(String block) {
        int cut = block.length();
        for (String marker : BLOCK_END_MARKERS) {
            int idx = block.indexOf(marker);
            if (idx >= 0 && idx < cut) {
                cut = idx;
            }
        }
        return block.substring(0, cut);
    }

    private static String extractAuthor(String block) {
        Matcher m = AUTHOR_PATTERN.matcher(block);
        if (m.find()) {
            String author = plainText(m.group(1));
            if (!author.isEmpty()) {
                return author;
            }
        }
        m = PROFILE_PATTERN.matcher(block);
        if (m.find()) {
            String author = plainText(m.group(1));
            if (!author.isEmpty()) {
                return author;
            }
        }
        return null;
    }

    /**
     * Treść wiadomości jako czysty tekst. Preferuje element .mchat-text;
     * awaryjnie bierze cały blok i usuwa z niego pierwsze wystąpienie
     * nazwy autora (nagłówek), żeby sam autor nie był liczony jako wzmianka.
     */
    private static String extractText(String block, String author) {
        int textClass = block.indexOf("mchat-text");
        if (textClass >= 0) {
            int tagEnd = block.indexOf('>', textClass);
            if (tagEnd >= 0 && tagEnd + 1 < block.length()) {
                String text = plainText(block.substring(tagEnd + 1));
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        String text = plainText(block);
        if (author != null && !author.isEmpty()) {
            int idx = indexOfIgnoreCase(text, author);
            if (idx >= 0) {
                text = (text.substring(0, idx) + " "
                        + text.substring(idx + author.length())).trim();
            }
        }
        return text;
    }

    /** HTML → czysty tekst: usuwa znaczniki (wraz z atrybutami) i encje. */
    static String plainText(String html) {
        if (html == null) {
            return "";
        }
        String text = TAG_PATTERN.matcher(html).replaceAll(" ");
        text = text.replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'");
        return text.replaceAll("\\s+", " ").trim();
    }

    private static int indexOfIgnoreCase(String text, String needle) {
        return text.toLowerCase().indexOf(needle.toLowerCase());
    }

    private static boolean isOwn(Message message, String login) {
        return login != null && message.author != null
                && message.author.trim().equalsIgnoreCase(login.trim());
    }

    /**
     * Czy treść zawiera wzmiankę @nick, bez rozróżniania wielkości liter.
     * Sam nick bez @ nie jest wzmianką (daje zwykłe powiadomienie), a @nick
     * będący częścią dłuższego słowa/nicku (np. „@acid3x” dla nicku „acid3”
     * albo „x@acid3”) też nie.
     */
    static boolean mentionsNick(String text, String nick) {
        if (text == null || nick == null || nick.trim().isEmpty()) {
            return false;
        }
        Pattern pattern = Pattern.compile(
                "(?<![\\p{L}\\p{N}_])@" + Pattern.quote(nick.trim())
                        + "(?![\\p{L}\\p{N}_])",
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        return pattern.matcher(text).find();
    }

    private static boolean looksLikeOwnMessage(Context context, String html, long messageId) {
        String login = new CredentialsStore(context).savedLogin();
        if (login == null || login.trim().isEmpty()) {
            return false;
        }
        String marker = String.valueOf(messageId);
        int idx = html.lastIndexOf(marker);
        if (idx < 0) {
            return false;
        }
        int end = Math.min(html.length(), idx + 2500);
        String segment = html.substring(idx, end);
        // Autor zwykle występuje jako tekst linku profilu tuż przy wiadomości.
        return segment.contains(">" + login.trim() + "<");
    }

    private static String readAll(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192];
            int n;
            while ((n = reader.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (sb.length() > 2_000_000) {
                    break;
                }
            }
        }
        return sb.toString();
    }

    private static PendingIntent openChatIntent(Context context, int requestCode) {
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(context, requestCode, open, flags);
    }

    private static void showNotification(Context context) {
        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel),
                    NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription(context.getString(R.string.notification_channel_desc));
            nm.createNotificationChannel(channel);
        }

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
        }
        Notification notification = builder
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(context.getString(R.string.notification_title))
                .setContentText(context.getString(R.string.notification_text))
                .setContentIntent(openChatIntent(context, REQUEST_CODE))
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
            // Brak zgody POST_NOTIFICATIONS — system i tak by nie pokazał.
        }
    }

    /**
     * Wyraźne powiadomienie o wzmiance: osobny kanał o wysokiej ważności
     * (heads-up), własny dźwięk i wyraźny wzorzec wibracji. Kanał można
     * osobno ustawić w ustawieniach Androida.
     */
    private static void showMentionNotification(Context context, Message mention) {
        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        // Inny dźwięk niż zwykłe powiadomienie: domyślny dźwięk alarmu
        // systemowego, awaryjnie dźwięk powiadomienia.
        Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (sound == null) {
            sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    MENTION_CHANNEL_ID,
                    context.getString(R.string.mention_channel),
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription(context.getString(R.string.mention_channel_desc));
            channel.enableVibration(true);
            channel.setVibrationPattern(MENTION_VIBRATION);
            if (sound != null) {
                channel.setSound(sound, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            nm.createNotificationChannel(channel);
        }

        // Krótko i autor na pierwszym miejscu (decyzja 2026-12-22):
        // tytuł "<autor> wspomniał Cię", pod spodem tylko początek wiadomości.
        String title;
        if (mention.author != null && !mention.author.isEmpty()) {
            title = context.getString(R.string.mention_title_author, mention.author);
        } else {
            title = context.getString(R.string.mention_title);
        }
        String body = mention.text == null ? "" : mention.text.trim();
        if (body.length() > 80) {
            body = body.substring(0, 80).trim() + "…";
        }
        if (body.isEmpty()) {
            body = context.getString(R.string.mention_text);
        }

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, MENTION_CHANNEL_ID);
        } else {
            builder = new Notification.Builder(context);
            builder.setPriority(Notification.PRIORITY_HIGH);
            builder.setVibrate(MENTION_VIBRATION);
            if (sound != null) {
                builder.setSound(sound);
            }
        }
        Notification notification = builder
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(title)
                .setContentText(body)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setContentIntent(openChatIntent(context, MENTION_REQUEST_CODE))
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(MENTION_NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
            // Brak zgody POST_NOTIFICATIONS — system i tak by nie pokazał.
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
