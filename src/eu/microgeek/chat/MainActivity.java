package eu.microgeek.chat;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.net.http.SslError;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JsResult;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.SslErrorHandler;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

public class MainActivity extends Activity {

    private static final String PREFS = "settings";
    private static final String PREF_URL = "chat_url";
    private static final String PREF_TEXT_ZOOM = "text_zoom";
    private static final String PREF_DARK = "dark_theme";

    /** Adres strony czatu. Można go zmienić z menu aplikacji. */
    private static final String DEFAULT_URL = "https://microgeek.eu/app.php/mchat";
    private static final String BASE_URL = "https://microgeek.eu";
    private static final String LOGIN_URL = BASE_URL + "/ucp.php?mode=login";

    /** Strona logowania z przekierowaniem po zalogowaniu prosto na czat. */
    private String loginUrl() {
        return LOGIN_URL + "&redirect=" + Uri.encode("app.php/mchat");
    }

    private static final int REQ_FILE = 1001;
    private static final int REQ_NOTIFICATIONS = 1002;
    private static final long RESUME_REFRESH_MS = 5L * 60L * 1000L;

    private WebView web;
    private FrameLayout root;
    private boolean firstPageShown = false;
    private ProgressBar progress;
    private LinearLayout errorPanel;
    private TextView errorTitle;
    private TextView errorText;
    private Button errorButton;
    private Button errorSecondButton;

    private ValueCallback<Uri[]> fileCallback;
    private CredentialsStore credentials;
    // Automatyczne logowanie: licznik prób w jednym "epizodzie" wylogowania.
    // Resetuje się po wykryciu zalogowanej sesji albo zmianie danych logowania,
    // więc wylogowanie w trakcie działania też uruchamia ponowne logowanie,
    // a błędne dane nie powodują pętli (po odrzuceniu loginFailed blokuje
    // automatyczne próby do ręcznej interwencji użytkownika).
    private int autoLoginAttempts = 0;
    private boolean loginSubmitted = false;
    private long loginSubmittedAtMs = 0L;
    private boolean loginFailed = false;
    private boolean awaitingLogin = false;
    private long lastAutoLoginFlowMs = 0L;
    private int redirectGuard = 0;
    private static final int MAX_AUTO_LOGIN_ATTEMPTS = 3;
    private long pausedAtMs = 0L;
    private float pullDownY = -1f;
    private boolean pullAtTop = false;
    private boolean pullTriggered = false;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Ciemny motyw bez błysku jasnego ekranu (1.9.2): motyw okna
        // wybieramy jeszcze przed super.onCreate(), na podstawie zapisanego
        // ustawienia, żeby ekran startowy i tło okna były ciemne od
        // pierwszej klatki. Jasny motyw zostaje jak dotychczas.
        boolean dark = false;
        try {
            dark = isDark();
        } catch (Exception ignored) {
        }
        if (dark) {
            setTheme(R.style.AppThemeDark);
        }
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(
                dark ? Color.parseColor("#FF121212") : Color.WHITE));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.setStatusBarColor(Color.parseColor(
                    dark ? "#FF121212" : "#FF1F2428"));
        }

        credentials = new CredentialsStore(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(dark ? Color.parseColor("#FF121212")
                : themeColor(android.R.attr.colorBackground));

        web = new WebView(this);
        // Tło WebView od razu w kolorze motywu (nie przezroczyste),
        // a w ciemnym motywie WebView pokazuje się dopiero po pierwszym
        // załadowaniu strony i wstrzyknięciu ciemnego CSS — inaczej
        // jasna strona migała przed oczami, zanim CSS zdążył zadziałać.
        web.setBackgroundColor(dark ? Color.parseColor("#FF121212") : Color.WHITE);
        if (dark) {
            web.setVisibility(View.INVISIBLE);
            // Bezpiecznik: gdyby strona nie skończyła się ładować,
            // pokaż WebView po kilku sekundach zamiast pustego ekranu.
            web.postDelayed(new Runnable() {
                @Override
                public void run() {
                    revealWebView();
                }
            }, 8000);
        }
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        FrameLayout.LayoutParams progLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP);
        progress.setLayoutParams(progLp);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        root.addView(progress);

        errorPanel = new LinearLayout(this);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER);
        errorPanel.setPadding(dp(28), dp(28), dp(28), dp(28));
        errorPanel.setBackgroundColor(themeColor(android.R.attr.colorBackground));
        errorPanel.setVisibility(View.GONE);
        errorPanel.setClickable(true);

        errorTitle = new TextView(this);
        errorTitle.setTextSize(20);
        errorTitle.setTextColor(themeColor(android.R.attr.textColorPrimary));
        errorTitle.setGravity(Gravity.CENTER);

        errorText = new TextView(this);
        errorText.setTextSize(15);
        errorText.setTextColor(themeColor(android.R.attr.textColorSecondary));
        errorText.setGravity(Gravity.CENTER);
        errorText.setPadding(0, dp(10), 0, dp(20));

        errorButton = new Button(this);
        errorButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideError();
                web.reload();
            }
        });

        errorSecondButton = new Button(this);
        errorSecondButton.setVisibility(View.GONE);
        errorSecondButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideError();
                resetAutoLogin();
                awaitingLogin = true;
                redirectGuard = 0;
                web.loadUrl(loginUrl());
            }
        });

        errorPanel.addView(errorTitle);
        errorPanel.addView(errorText);
        errorPanel.addView(errorButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        errorPanel.addView(errorSecondButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(errorPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Od targetSdk 35 Android wymusza rysowanie pod paskami systemowymi
        // (edge-to-edge) i adjustResize nie kurczy już okna pod klawiaturę.
        // Dokładamy więc jako padding korzenia wcięcia pasków systemowych
        // ORAZ klawiatury (IME): bez tego WebView zachowywał pełną wysokość
        // pod otwartą klawiaturą, strona nie widziała mniejszego widoku
        // i czat dziwnie przeskakiwał przy przewijaniu. Dolny padding to
        // większa z wartości: pasek nawigacji albo klawiatura.
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars()
                                | android.view.WindowInsets.Type.displayCutout());
                android.graphics.Insets ime = insets.getInsets(
                        android.view.WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right,
                        Math.max(bars.bottom, ime.bottom));
                // Wcięcia obsłużone tutaj; nie przekazujemy ich dalej,
                // żeby WebView nie dokładał ich drugi raz.
                return android.view.WindowInsets.CONSUMED;
            });
        }

        setContentView(root);
        if (Build.VERSION.SDK_INT >= 30) {
            root.requestApplyInsets();
        }

        configureWebView();
        applyDisplaySettings();
        ChatNotifications.schedule(this);
        web.loadUrl(chatUrl());
    }

    /**
     * Jedyny zaufany adres: https i dokładny host microgeek.eu (bez
     * subdomen, bez danych użytkownika w adresie, bez niestandardowego
     * portu). Tylko tam aplikacja wpisuje hasło, wysyła ciasteczka sesji
     * i rozpoznaje stronę logowania/wylogowania.
     */
    static boolean isTrustedUrl(Uri uri) {
        if (uri == null) {
            return false;
        }
        String scheme = uri.getScheme();
        String host = uri.getHost();
        int port = uri.getPort();
        return scheme != null && scheme.equalsIgnoreCase("https")
                && host != null && host.equalsIgnoreCase("microgeek.eu")
                && uri.getUserInfo() == null
                && (port == -1 || port == 443);
    }

    static boolean isTrustedUrl(String url) {
        return url != null && isTrustedUrl(Uri.parse(url));
    }

    /** Adres czatu z menu: tylko zaufany adres (https://microgeek.eu/...). */
    static boolean isAllowedChatUrl(String url) {
        return isTrustedUrl(url);
    }

    private String chatUrl() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = p.getString(PREF_URL, DEFAULT_URL);
        if (!isAllowedChatUrl(saved)) {
            // Adres zapisany przez starszą wersję (http albo obcy host)
            // nie spełnia reguł bezpieczeństwa — wracamy do domyślnego.
            p.edit().putString(PREF_URL, DEFAULT_URL).apply();
            return DEFAULT_URL;
        }
        return saved;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setTextZoom(textZoom());
        s.setSupportMultipleWindows(false);
        // Strona nie otwiera sama nowych okien; czat ich nie potrzebuje.
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        // Brak dostępu strony do plików i treści lokalnych urządzenia.
        // Wybieranie plików do wysłania działa przez systemowy selektor
        // (onShowFileChooser), nie przez dostęp WebView do dysku.
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        // Bez zapisywania danych formularzy/haseł przez sam WebView —
        // danymi logowania zarządza wyłącznie CredentialsStore.
        s.setSaveFormData(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // Żadnej treści http na stronie https.
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // Ciasteczka tylko dla samej strony forum, nie dla firm trzecich.
            cm.setAcceptThirdPartyCookies(web, false);
        }

        web.setBackgroundColor(isDark() ? Color.parseColor("#FF121212") : Color.WHITE);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(request.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(Uri.parse(url));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
                noteLogoutUrl(url);
                // Ciemny CSS możliwie najwcześniej, nie dopiero po
                // załadowaniu całej strony (1.9.2). Tylko zaufany adres,
                // tak jak przy onPageFinished.
                if (isTrustedUrl(url)) {
                    applyDarkThemeCss();
                }
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                super.onPageCommitVisible(view, url);
                if (isTrustedUrl(url)) {
                    applyDarkThemeCss();
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                CookieManager.getInstance().flush();
                // Pierwsza strona załadowana: CSS ciemnego motywu jest już
                // wstrzyknięty poniżej / w onPageStarted, więc WebView
                // może się pokazać bez jasnego błysku.
                if (isTrustedUrl(url)) {
                    applyDarkThemeCss();
                }
                revealWebView();
                if (url == null) {
                    return;
                }
                if (!isTrustedUrl(url)) {
                    // Strona spoza https://microgeek.eu: nie wstrzykujemy
                    // CSS, nie rozpoznajemy logowania i nie wpisujemy hasła.
                    // Linki zewnętrzne i tak otwierają się w przeglądarce.
                    return;
                }
                applyDarkThemeCss();

                boolean isLogin = url.contains("ucp.php") && url.contains("mode=login");
                boolean isLogout = url.contains("mode=logout");
                boolean isChat = url.contains("mchat");

                if (isLogout) {
                    // Strona potwierdzenia wylogowania: od razu logujemy się
                    // z powrotem zapisanymi danymi (albo pokazujemy czat,
                    // gdy danych nie ma — wtedy zadziała ręczny ekran logowania).
                    if (credentials.has()) {
                        resetAutoLogin();
                        startAutoLoginFlow();
                    } else {
                        awaitingLogin = false;
                        view.loadUrl(chatUrl());
                    }
                    return;
                }
                if (isLogin) {
                    if (loginSubmitted) {
                        // Po wysłaniu formularza phpBB pokazuje stronę
                        // informacyjną (sukces, z meta-refresh na czat) albo
                        // wraca do formularza z błędem. Rozstrzygamy po
                        // treści strony, nie po czasie — heurystyka czasowa
                        // z 1.4 potrafiła uznać udane logowanie za błąd
                        // i zostawić użytkownika na stronie głównej.
                        checkLoginResult(0);
                    } else {
                        tryAutoLogin();
                    }
                    return;
                }
                if (isChat) {
                    rememberLatestSeenMessage();
                }
                // Każda inna strona forum: sprawdzamy, czy sesja jest zalogowana.
                // To łapie wylogowanie lądujące na stronie głównej/info phpBB
                // oraz wygaśnięcie sesji w trakcie działania aplikacji.
                probeAuthState(url);
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            android.webkit.WebResourceResponse response) {
                if (request.isForMainFrame() && response.getStatusCode() == 403
                        && isTrustedUrl(request.getUrl())) {
                    showLoginHint();
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                // Błąd certyfikatu = koniec połączenia. Nigdy nie ignorujemy
                // go (handler.proceed()), nawet dla microgeek.eu.
                handler.cancel();
                showError(getString(R.string.ssl_error_title),
                        getString(R.string.ssl_error_text),
                        getString(R.string.retry), null);
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                    showOffline();
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showOffline();
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton(android.R.string.ok, (d, w) -> result.confirm())
                        .setNegativeButton(android.R.string.cancel, (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) {
                    fileCallback.onReceiveValue(null);
                }
                fileCallback = callback;

                Intent intent = params.createIntent();
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    startActivityForResult(intent, REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        // Pull-to-refresh bez AndroidX: nie konsumujemy zdarzeń (return false),
        // więc przewijanie i pisanie działają jak wcześniej.
        // Poprawka 1.9: w 1.8 gest nie działał na stronie czatu nawet na samej
        // górze listy. Stary warunek szukał tylko #mchat-messages/.mchat-messages
        // i ufał wyłącznie jego scrollTop, a wynik JS wracał asynchronicznie —
        // szybkie pociągnięcie mogło minąć próg, zanim pullAtTop się ustawiło.
        // Teraz: sprawdzamy wszystkie przewijalne kontenery mChatu i stronę,
        // pytamy JS także w trakcie ruchu (gdy odpowiedź jeszcze nie wróciła),
        // a natywne położenie WebView (scrollY) jest dodatkowym potwierdzeniem.
        web.setOnTouchListener(new View.OnTouchListener() {
            private boolean checkingTop = false;

            private void checkAtTop() {
                if (checkingTop) return;
                checkingTop = true;
                web.evaluateJavascript(
                        "(function(){"
                        + "var els=document.querySelectorAll("
                        + "'#mchat-messages,.mchat-messages,#mChatData,.mchat-body,#mchat-body');"
                        + "var found=false;"
                        + "for(var i=0;i<els.length;i++){var e=els[i];"
                        + "if(e.scrollHeight>e.clientHeight+4){found=true;"
                        + "if(e.scrollTop>2)return 'scroll';}}"
                        + "var se=document.scrollingElement;"
                        + "var pageTop=se?se.scrollTop:window.scrollY;"
                        + "if(pageTop>2)return 'scroll';"
                        + "return 'top';})();",
                        value -> {
                            checkingTop = false;
                            pullAtTop = value != null && value.contains("top");
                        });
            }

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        pullDownY = event.getY();
                        pullAtTop = web.getScrollY() <= 2;
                        pullTriggered = false;
                        if (event.getY() < v.getHeight() * 2f / 3f) {
                            checkAtTop();
                        }
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (!pullAtTop && pullDownY >= 0
                                && event.getY() - pullDownY > dp(24)) {
                            // Odpowiedź JS mogła jeszcze nie wrócić przy
                            // szybkim geście — pytamy ponownie w ruchu.
                            checkAtTop();
                        }
                        if (!pullTriggered && pullAtTop && pullDownY >= 0
                                && event.getY() - pullDownY > dp(80)) {
                            pullTriggered = true;
                            progress.setVisibility(View.VISIBLE);
                            hideError();
                            web.reload();
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        pullDownY = -1f;
                        pullAtTop = false;
                        break;
                    default:
                        break;
                }
                return false;
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
                // Ciasteczka sesji doklejamy wyłącznie do pobrań
                // z https://microgeek.eu. Inne hosty pobierają bez nich,
                // więc przekierowanie pobrania nie wyniesie sesji na zewnątrz.
                String cookies = isTrustedUrl(url)
                        ? CookieManager.getInstance().getCookie(url) : null;
                boolean queued = enqueueDownload(url, userAgent, cookies, mimeType, fileName, true);
                if (!queued) {
                    // Android 9 i starsze wymagają uprawnienia do katalogu publicznego —
                    // wtedy zapisujemy do katalogu aplikacji, bez proszenia o zgodę.
                    queued = enqueueDownload(url, userAgent, cookies, mimeType, fileName, false);
                }
                Toast.makeText(MainActivity.this,
                        queued ? R.string.download_started : R.string.download_failed,
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean enqueueDownload(String url, String userAgent, String cookies, String mimeType,
                                    String fileName, boolean publicDir) {
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            if (cookies != null) {
                request.addRequestHeader("Cookie", cookies);
            }
            if (userAgent != null) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            if (mimeType != null) {
                request.setMimeType(mimeType);
            }
            request.setTitle(fileName);
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            if (publicDir) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            } else {
                request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName);
            }
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm == null) {
                return false;
            }
            dm.enqueue(request);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private boolean handleUrl(Uri uri) {
        if (uri == null) {
            return true;
        }
        noteLogoutUrl(uri.toString());
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();

        if (scheme.equals("https")) {
            // W aplikacji zostaje tylko https://microgeek.eu. Subdomeny
            // i wszystkie inne strony otwierają się w przeglądarce.
            return !isTrustedUrl(uri) && openExternally(uri);
        }
        if (scheme.equals("http")) {
            String host = uri.getHost();
            if (host != null && host.equalsIgnoreCase("microgeek.eu")
                    && uri.getUserInfo() == null) {
                // Link http do samego forum podnosimy do https w aplikacji,
                // zamiast ładować go bez szyfrowania.
                web.loadUrl(uri.buildUpon().scheme("https").build().toString());
                return true;
            }
            return openExternally(uri);
        }
        if (scheme.equals("mailto") || scheme.equals("tel") || scheme.equals("sms")) {
            // Bezpieczne schematy po kliknięciu użytkownika.
            return openExternally(uri);
        }
        // intent:// i wszystkie inne schematy: strona nie uruchamia sama
        // innych aplikacji ani komponentów systemowych.
        Toast.makeText(this, R.string.blocked_link, Toast.LENGTH_SHORT).show();
        return true;
    }

    private boolean openExternally(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, uri.toString(), Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private void showOffline() {
        showError(getString(R.string.offline_title), getString(R.string.offline_text),
                getString(R.string.retry), null);
    }

    private void showLoginHint() {
        if (credentials.has() && !loginFailed
                && autoLoginAttempts < MAX_AUTO_LOGIN_ATTEMPTS) {
            hideError();
            awaitingLogin = true;
            web.loadUrl(loginUrl());
            return;
        }
        showError(getString(R.string.login_title), getString(R.string.login_text),
                getString(R.string.login_button), getString(R.string.retry));
    }

    /** Pokazuje WebView ukryty na starcie w ciemnym motywie (1.9.2). */
    private void revealWebView() {
        if (!firstPageShown) {
            firstPageShown = true;
            if (web != null) {
                web.setVisibility(View.VISIBLE);
            }
        }
    }

    private void showError(String title, String text, String buttonLabel, String secondLabel) {
        revealWebView();
        errorTitle.setText(title);
        errorText.setText(text);
        errorButton.setText(buttonLabel);
        if (secondLabel == null) {
            errorSecondButton.setVisibility(View.GONE);
            errorButton.setOnClickListener(v -> {
                hideError();
                web.reload();
            });
        } else {
            errorSecondButton.setVisibility(View.VISIBLE);
            errorSecondButton.setText(secondLabel);
            errorButton.setOnClickListener(v -> {
                // Ręczne kliknięcie "Zaloguj się" to świadoma decyzja
                // użytkownika — zerujemy blokadę po błędnym logowaniu.
                hideError();
                resetAutoLogin();
                awaitingLogin = true;
                redirectGuard = 0;
                web.loadUrl(loginUrl());
            });
            errorSecondButton.setOnClickListener(v -> {
                hideError();
                awaitingLogin = false;
                web.reload();
            });
        }
        errorPanel.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        errorPanel.setVisibility(View.GONE);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.menu_refresh);
        menu.add(0, 2, 1, R.string.menu_chat);
        menu.add(0, 3, 2, R.string.menu_browser);
        menu.add(0, 4, 3, R.string.menu_url);
        menu.add(0, 5, 4, R.string.menu_credentials);
        menu.add(0, 6, 5, R.string.menu_text_size);
        MenuItem dark = menu.add(0, 7, 6,
                isDark() ? R.string.menu_dark_on : R.string.menu_dark_off);
        dark.setCheckable(true);
        dark.setChecked(isDark());
        MenuItem notifications = menu.add(0, 8, 7, R.string.menu_notifications);
        notifications.setCheckable(true);
        notifications.setChecked(ChatNotifications.isEnabled(this));
        MenuItem mentions = menu.add(0, 9, 8, R.string.menu_mentions);
        mentions.setCheckable(true);
        mentions.setChecked(ChatNotifications.isMentionsEnabled(this));
        menu.add(0, 10, 9, getString(R.string.menu_check_interval,
                ChatNotifications.getIntervalMinutes(this)));
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                hideError();
                web.reload();
                return true;
            case 2:
                hideError();
                web.loadUrl(chatUrl());
                return true;
            case 3:
                openExternally(Uri.parse(web.getUrl() == null ? chatUrl() : web.getUrl()));
                return true;
            case 4:
                showUrlDialog();
                return true;
            case 5:
                showCredentialsDialog();
                return true;
            case 6:
                showTextSizeDialog();
                return true;
            case 7: {
                boolean dark = !isDark();
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean(PREF_DARK, dark).apply();
                item.setChecked(dark);
                item.setTitle(dark ? R.string.menu_dark_on : R.string.menu_dark_off);
                applyDisplaySettings();
                // Efekt od razu, bez przeładowania strony — wpisany tekst
                // w polu wiadomości zostaje na miejscu.
                applyDarkThemeCss();
                Toast.makeText(this,
                        dark ? R.string.dark_on : R.string.dark_off,
                        Toast.LENGTH_SHORT).show();
                return true;
            }
            case 8:
                toggleNotifications(item);
                return true;
            case 10:
                showCheckIntervalDialog();
                return true;
            case 9: {
                boolean mentions = !ChatNotifications.isMentionsEnabled(this);
                ChatNotifications.setMentionsEnabled(this, mentions);
                item.setChecked(mentions);
                Toast.makeText(this,
                        mentions ? R.string.mentions_on : R.string.mentions_off,
                        Toast.LENGTH_LONG).show();
                return true;
            }
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private int textZoom() {
        int zoom = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(PREF_TEXT_ZOOM, 100);
        // Suwak daje 80-200% co 10%, gotowe rozmiary dokładają 125/175%.
        if (zoom < 80) return 80;
        if (zoom > 200) return 200;
        return zoom;
    }

    private void setTextZoom(int zoom) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(PREF_TEXT_ZOOM, zoom).apply();
        // textZoom WebView przełamuje tekst od nowa, więc większe litery
        // nie wymuszają przewijania w poziomie jak zwykły zoom strony.
        applyDisplaySettings();
    }

    // Motyw wyłącznie ręczny (decyzja 2026-12-22): przełącznik jasny/ciemny
    // w menu, zapisywany w ustawieniach. Bez podążania za motywem systemu.
    private boolean isDark() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_DARK, false);
    }

    private void applyDisplaySettings() {
        web.getSettings().setTextZoom(textZoom());
        boolean dark = isDark();
        // Ciemny motyw robimy własnym CSS (applyDarkThemeCss), bo force dark
        // WebView na stronie mChat po prostu nie działa. Force dark wyłączamy,
        // żeby nie przyciemniał strony drugi raz w nieprzewidywalny sposób.
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                // WebSettings.FORCE_DARK_OFF = 0
                web.getSettings().getClass()
                        .getMethod("setForceDark", int.class)
                        .invoke(web.getSettings(), 0);
            } catch (Exception ignored) {
            }
        }
        int bg = dark ? Color.parseColor("#FF121212") : themeColor(android.R.attr.colorBackground);
        web.setBackgroundColor(bg);
        if (root != null) {
            root.setBackgroundColor(bg);
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(bg));
        if (errorPanel != null) {
            errorPanel.setBackgroundColor(bg);
            errorTitle.setTextColor(dark ? Color.parseColor("#FFE6E6E6")
                    : themeColor(android.R.attr.textColorPrimary));
            errorText.setTextColor(dark ? Color.parseColor("#FFBDBDBD")
                    : themeColor(android.R.attr.textColorSecondary));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            getWindow().setStatusBarColor(
                    dark ? Color.parseColor("#FF121212") : Color.parseColor("#FF1F2428"));
        }
    }

    /**
     * Ciemny motyw przez wstrzyknięty arkusz stylów. Działa na każdej wersji
     * Androida i na stronie mChat, w przeciwieństwie do force dark WebView.
     * Stosowany po każdym załadowaniu strony i od razu po przełączeniu w menu;
     * nowe wiadomości dociągane przez AJAX dziedziczą te same reguły.
     * Zdjęć i awatarów nie odwracamy.
     */
    // Uwaga na specyficzność: reguła "body *:not(...)" ma niską wagę wobec
    // klas stylu phpBB/mChat (.mchat-message, .bg1 itd.), więc w 1.4 jasne
    // tła wierszy wiadomości zostawały, a wymuszony jasny tekst był na nich
    // nieczytelny. Dlatego wiersze mChat i elementy forum nadpisujemy
    // osobnymi regułami z prefiksem body i !important.
    private static final String DARK_CSS =
            ":root{color-scheme:dark!important}"
            + "html,body{background:#121212!important;color:#e6e6e6!important}"
            + "body *:not(img):not(video):not(canvas):not(svg):not(input)"
            + ":not(textarea):not(select):not(button)"
            + "{background-color:transparent!important;border-color:#3a3a3a!important}"
            // Kontenery forum i czatu
            + "body #wrap,body .wrap,body #page-body,body .page-body,"
            + "body .panel,body .forumbg,body .forabg,body .headerbar,"
            + "body .navbar,body #mchat-main,body #mchat-panel,body .mchat-wrapper,"
            + "body #mchat-body,body .mchat-panel,body #mchat-input,"
            + "body .mchat-row-limit,body .mChatRowLimit,body .mChatRowLimitCustom,"
            + "body #mChatData,body .stat-block,body .copyright"
            + "{background:#1c1c1c!important;background-color:#1c1c1c!important;"
            + "color:#e6e6e6!important}"
            // Wiersze wiadomości mChat (dmzx: .mchat-message + .mchat-bg-1/2,
            // starsze warianty .mChatBG1/2) i posty phpBB (.bg1/.bg2/.bg3):
            // dwa lekko różne ciemne odcienie dla naprzemiennych wierszy.
            + "body .mchat-message,body .mchat-bg-1,body .mChatBG1,body .bg1,"
            + "body .row1,body li.row.bg1,body .post.bg1,body [id^=mess].bg1"
            + "{background:#1a1a1a!important;background-color:#1a1a1a!important;"
            + "color:#e6e6e6!important}"
            + "body .mchat-bg-2,body .mChatBG2,body .bg2,body .row2,"
            + "body li.row.bg2,body .post.bg2,body [id^=mess].bg2"
            + "{background:#242424!important;background-color:#242424!important;"
            + "color:#e6e6e6!important}"
            + "body .bg3,body .post,body .mchat-row,body [id^=mess]"
            + "{background-color:#1e1e1e!important;color:#e6e6e6!important}"
            + "body .mchat-message:hover,body .mChatHover:hover"
            + "{background:#2a2a2a!important;background-color:#2a2a2a!important}"
            // Tekst w wiadomościach i na forum: jasny, także w spanach
            // z kolorami BBCode ustawionymi na ciemne odcienie.
            // Wyjątek (1.9.2): kolory grup użytkowników z forum zostają.
            // phpBB/mChat ustawia je stylem inline (style="color:...") na
            // linkach nicków (a.username-coloured), liście „kto jest
            // obecny” i w legendzie grup, a nasze !important wcześniej
            // przykrywało je wszystkie na niebiesko/jasno. Dlatego reguły
            // koloru tekstu i linków pomijają elementy z własnym kolorem
            // inline oraz kolorowane nicki — ich kolor z forum wygrywa.
            + "body h1,body h2,body h3,body h4,body h5,body h6,body p,body li,"
            + "body td,body th,body label,body legend,body dt,body dd,body div,"
            + "body span:not([style*='color']),"
            + "body .mchat-message *:not(.username-coloured):not([style*='color']),"
            + "body .postbody,body .content,"
            + "body .mchat-text,body .mChatMessage,body .author,body .postprofile"
            + "{color:#e6e6e6!important}"
            + "body .mchat-time,body .mchat-date,body .datetime,body .responsive-hide"
            + "{color:#bdbdbd!important}"
            + "body a:not(.username-coloured):not([style*='color'])"
            + "{color:#8ab4f8!important}"
            + "body a:visited:not(.username-coloured):not([style*='color'])"
            + "{color:#c58af9!important}"
            // Linki w treści wiadomości (1.9.5): ogólna reguła linków
            // powyżej przegrywała specyficznością z regułą koloru tekstu
            // ".mchat-message *:not(...):not(...)", więc link w czacie był
            // biały jak tekst, a dopiero :visited (wyższa specyficzność)
            // robił go fioletowym. Osobna reguła dla linków w wiadomościach
            // wygrywa z regułą tekstu; wyjątki dla nicków i kolorów inline
            // z 1.9.2 zostają. Dzieci linku (np. span) też kolorujemy,
            // inaczej span w linku znów byłby biały.
            + "body .mchat-message a:not(.username-coloured):not([style*='color']),"
            + "body .mchat-message a:not(.username-coloured):not([style*='color']) *"
            + "{color:#8ab4f8!important}"
            + "body .mchat-message a:visited:not(.username-coloured)"
            + ":not([style*='color']),"
            + "body .mchat-message a:visited:not(.username-coloured)"
            + ":not([style*='color']) *"
            + "{color:#c58af9!important}"
            // Kolory BBCode w samej treści wiadomości/postu nadal
            // rozjaśniamy (ciemny odcień byłby nieczytelny na ciemnym
            // tle) — wyjątek powyżej dotyczy nicków i legendy, nie treści.
            + "body .mchat-text span[style*='color'],"
            + "body .mChatMessage span[style*='color'],"
            + "body .content span[style*='color']"
            + "{color:#e6e6e6!important}"
            // Ikony akcji przy wiadomościach: w 1.5 wymuszenie jasnego
            // koloru (color) nie zadziałało i ikony zostały czarne na
            // ciemnym tle, więc nie są prostym fontem reagującym na color
            // (obrazki/sprite tła/SVG z własnym wypełnieniem albo glyph
            // z kolorem spoza dziedziczenia). Dlatego odwracamy cały
            // kontener ikon mChat filtrem: czarne ikony na przezroczystym
            // tle stają się białe niezależnie od tego, czym są rysowane.
            // Wewnątrz kontenera wymuszamy czerń, żeby ewentualny glyph
            // fontu też odwrócił się na biel, a nie odwrotnie. Awatary
            // i emotikony są poza kontenerem ikon, więc ich nie ruszamy.
            + "body .mchat-message-icons,body .mchat-buttons"
            + "{filter:invert(1) brightness(1.15)!important;opacity:1!important}"
            + "body .mchat-message-icons *,body .mchat-buttons *,"
            + "body .mchat-message-icons *::before,"
            + "body .mchat-message-icons *::after,"
            + "body .mchat-buttons *::before,body .mchat-buttons *::after"
            + "{color:#000000!important;fill:#000000!important;opacity:1!important}"
            // Glyphy fontu ikon w kontenerze: selektor musi wygrać
            // specyficznością z ogólną regułą jasnych ikon poniżej,
            // inaczej jasny glyph po odwróceniu kontenera znów byłby ciemny.
            + "body .mchat-message-icons i.fa,body .mchat-buttons i.fa,"
            + "body .mchat-message-icons .icon,body .mchat-buttons .icon,"
            + "body .mchat-message-icons a,body .mchat-buttons a"
            + "{color:#000000!important;opacity:1!important}"
            // Ikony akcji są linkami wewnątrz .mchat-message, więc reguła
            // niebieskich linków z 1.9.5 też by je objęła; tu wygrywamy
            // z nią specyficznością i ikony dalej odwracają się na biel.
            + "body .mchat-message .mchat-message-icons"
            + " a:not(.username-coloured):not([style*='color']),"
            + "body .mchat-message .mchat-message-icons"
            + " a:not(.username-coloured):not([style*='color']) *,"
            + "body .mchat-message .mchat-buttons"
            + " a:not(.username-coloured):not([style*='color']),"
            + "body .mchat-message .mchat-buttons"
            + " a:not(.username-coloured):not([style*='color']) *"
            + "{color:#000000!important;opacity:1!important}"
            // Obrazki/SVG w kontenerze odwraca już filtr kontenera;
            // własny filtr dałby podwójne odwrócenie z powrotem na czarno.
            + "body .mchat-message-icons img,body .mchat-buttons img,"
            + "body .mchat-message-icons svg,body .mchat-buttons svg"
            + "{filter:none!important}"
            // Ikony poza wierszami mChat (nawigacja forum itp.):
            // jasny kolor fontu ikon jak dotychczas.
            + "body a i.fa,body i.fa,body .icon,body ul.profile-icons a"
            + "{color:#cfcfcf!important;opacity:1!important}"
            // Cytaty i kod
            + "body blockquote,body .codebox,body code,body pre"
            + "{background:#262626!important;background-color:#262626!important;"
            + "color:#e6e6e6!important;border-color:#444444!important}"
            // Pola pisania i przyciski
            + "body input,body textarea,body select,body #mchat-input,"
            + "body .inputbox,body .mChatText"
            + "{background:#1e1e1e!important;background-color:#1e1e1e!important;"
            + "color:#eeeeee!important;border:1px solid #4a4a4a!important}"
            + "body button,body input[type=submit],body input[type=button],"
            + "body .button,body a.button,body .mChatButton"
            + "{background:#2b2b2b!important;background-color:#2b2b2b!important;"
            + "color:#eeeeee!important;border:1px solid #4a4a4a!important}"
            + "::placeholder{color:#9e9e9e!important}";

    private void applyDarkThemeCss() {
        if (web == null) {
            return;
        }
        if (isDark()) {
            web.evaluateJavascript(
                    "(function(){var st=document.getElementById('mg-dark');"
                            + "if(!st){st=document.createElement('style');st.id='mg-dark';"
                            + "(document.head||document.documentElement).appendChild(st);}"
                            + "st.textContent=" + JSONObject.quote(DARK_CSS) + ";})();",
                    null);
        } else {
            web.evaluateJavascript(
                    "(function(){var st=document.getElementById('mg-dark');"
                            + "if(st){st.remove();}})();",
                    null);
        }
    }

    private void showTextSizeDialog() {
        final int original = textZoom();
        final int[] current = {original};

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(24), dp(16), dp(24), dp(8));

        final TextView label = new TextView(this);
        label.setTextSize(16);
        label.setGravity(Gravity.CENTER);
        layout.addView(label);

        final SeekBar slider = new SeekBar(this);
        slider.setMax(12); // 80,90,...,200%
        layout.addView(slider);

        TextView presetsLabel = new TextView(this);
        presetsLabel.setText(R.string.text_size_presets);
        presetsLabel.setPadding(0, dp(12), 0, dp(4));
        layout.addView(presetsLabel);

        LinearLayout presets = new LinearLayout(this);
        presets.setOrientation(LinearLayout.HORIZONTAL);
        final int[] presetValues = {100, 125, 150, 175, 200};
        for (final int preset : presetValues) {
            Button b = new Button(this);
            b.setText(preset + "%");
            b.setOnClickListener(v -> {
                current[0] = preset;
                slider.setProgress(Math.round((preset - 80) / 10f));
                label.setText(getString(R.string.text_size_value, preset));
                setTextZoom(preset);
            });
            presets.addView(b, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        layout.addView(presets);

        Button reset = new Button(this);
        reset.setText(R.string.text_size_reset);
        reset.setOnClickListener(v -> {
            current[0] = 100;
            slider.setProgress(2);
            label.setText(getString(R.string.text_size_value, 100));
            setTextZoom(100);
        });
        layout.addView(reset);

        slider.setProgress(Math.round((original - 80) / 10f));
        label.setText(getString(R.string.text_size_value, original));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                int zoom = 80 + progress * 10;
                current[0] = zoom;
                label.setText(getString(R.string.text_size_value, zoom));
                setTextZoom(zoom); // podgląd na żywo pod oknem dialogowym
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_text_size)
                .setView(layout)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, (d, w) -> setTextZoom(original))
                .setOnCancelListener(d -> setTextZoom(original))
                .show();
    }

    private void showCheckIntervalDialog() {
        final int[] values = {1, 3, 5, 10, 15};
        String[] labels = new String[values.length];
        int current = ChatNotifications.getIntervalMinutes(this);
        int checked = 2; // domyślnie 5 minut
        for (int i = 0; i < values.length; i++) {
            labels[i] = getString(R.string.check_interval_value, values[i]);
            if (values[i] == current) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.menu_check_interval_title)
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    ChatNotifications.setIntervalMinutes(this, values[which]);
                    invalidateOptionsMenu();
                    Toast.makeText(this,
                            getString(R.string.check_interval_set, values[which]),
                            Toast.LENGTH_LONG).show();
                    d.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void toggleNotifications(MenuItem item) {
        boolean enable = !ChatNotifications.isEnabled(this);
        if (enable && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},
                    REQ_NOTIFICATIONS);
            return;
        }
        ChatNotifications.setEnabled(this, enable);
        item.setChecked(enable);
        Toast.makeText(this,
                enable ? getString(R.string.notifications_on,
                        ChatNotifications.getIntervalMinutes(this))
                        : getString(R.string.notifications_off),
                Toast.LENGTH_LONG).show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_NOTIFICATIONS) {
            return;
        }
        boolean granted = grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        ChatNotifications.setEnabled(this, granted);
        invalidateOptionsMenu();
        Toast.makeText(this,
                granted ? getString(R.string.notifications_on,
                        ChatNotifications.getIntervalMinutes(this))
                        : getString(R.string.notifications_denied),
                Toast.LENGTH_LONG).show();
    }

    /** Zapisuje najnowszą wiadomość widoczną na czacie jako już widzianą. */
    private void rememberLatestSeenMessage() {
        web.evaluateJavascript(
                "(function(){var els=document.querySelectorAll('[data-mchat-id]');"
                        + "if(els.length)return els[els.length-1].getAttribute('data-mchat-id');"
                        + "var m=document.body.innerHTML.match(/mchat-message-(\\d+)/g);"
                        + "if(!m||!m.length)return '';"
                        + "var max=0;for(var i=0;i<m.length;i++){"
                        + "var n=parseInt(m[i].replace(/\\D/g,''),10);if(n>max)max=n;}"
                        + "return String(max);})();",
                value -> {
                    if (value == null) {
                        return;
                    }
                    String digits = value.replaceAll("[^0-9]", "");
                    if (!digits.isEmpty()) {
                        try {
                            ChatNotifications.rememberSeen(
                                    MainActivity.this, Long.parseLong(digits));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                });
    }

    private void showUrlDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(chatUrl());
        input.setSelection(input.getText().length());
        int pad = dp(20);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(8), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.change_url_title)
                .setView(wrap)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String value = input.getText().toString().trim();
                    if (!isAllowedChatUrl(value)) {
                        Toast.makeText(this, R.string.bad_url, Toast.LENGTH_LONG).show();
                        return;
                    }
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_URL, value).apply();
                    hideError();
                    web.loadUrl(value);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** Pokazuje komunikat phpBB, gdy automatyczne logowanie zostało odrzucone. */
    private void reportLoginResult() {
        web.evaluateJavascript(
                "(function(){var e=document.querySelector('.error');"
                        + "var t=e?(e.innerText||e.textContent||''):'';"
                        + "if(!t){var a=document.querySelector('.alert');t=a?(a.innerText||a.textContent||''):'';}"
                        + "return t.replace(/\\s+/g,' ').trim();})();",
                value -> {
                    String text = value == null ? "" : value;
                    if (text.startsWith("\"") && text.endsWith("\"") && text.length() > 1) {
                        text = text.substring(1, text.length() - 1);
                    }
                    if (text.isEmpty() || text.equals("null")) {
                        text = getString(R.string.login_failed_text);
                    }
                    showError(getString(R.string.login_failed_title), text,
                            getString(R.string.login_button), getString(R.string.retry));
                });
    }

    private void resetAutoLogin() {
        autoLoginAttempts = 0;
        loginSubmitted = false;
        loginFailed = false;
    }

    /** Kliknięcie/redirect na wylogowanie: szykujemy automatyczne zalogowanie z powrotem. */
    private void noteLogoutUrl(String url) {
        if (isTrustedUrl(url) && url.contains("mode=logout") && credentials != null
                && credentials.has()) {
            resetAutoLogin();
            awaitingLogin = true;
            redirectGuard = 0;
        }
    }

    /**
     * Start automatycznego logowania po wykryciu wylogowania/gościnnej
     * sesji. Komunikat Toast jest celowy: Grzegorz widzi, czy wykrywanie
     * w ogóle zadziałało, gdyby znów coś poszło nie tak.
     */
    private void startAutoLoginFlow() {
        long now = System.currentTimeMillis();
        if (now - lastAutoLoginFlowMs < 3000L) {
            return; // kilka sprawdzeń sesji naraz — jeden start wystarczy
        }
        lastAutoLoginFlowMs = now;
        awaitingLogin = true;
        redirectGuard = 0;
        hideError();
        Toast.makeText(this, R.string.auto_login_detected, Toast.LENGTH_SHORT).show();
        web.loadUrl(loginUrl());
    }

    /**
     * Po wysłaniu formularza logowania rozstrzyga wynik po treści strony:
     * link wylogowania = zalogowano (idziemy na czat), komunikat błędu albo
     * formularz logowania z powrotem = odrzucono (nie próbujemy w kółko).
     * Strona informacyjna phpBB bez formularza i bez nagłówka sesji dostaje
     * jeszcze jedną próbę sprawdzenia po chwili (meta-refresh).
     */
    private void checkLoginResult(final int attempt) {
        if (!isTrustedUrl(web.getUrl())) {
            return;
        }
        web.evaluateJavascript(
                "(function(){"
                        + "if(document.querySelector('a[href*=\"mode=logout\"]'))return 'in';"
                        + "var e=document.querySelector('.error');"
                        + "if(e&&(e.innerText||e.textContent||'').trim())return 'error';"
                        + "if(document.querySelector('input[name=\"password\"]'))return 'form';"
                        + "return 'unknown';})();",
                value -> {
                    if (value != null && value.contains("\"in\"")) {
                        loginSubmitted = false;
                        resetAutoLogin();
                        awaitingLogin = false;
                        hideError();
                        if (web.getUrl() == null || !web.getUrl().contains("mchat")) {
                            web.loadUrl(chatUrl());
                        }
                        return;
                    }
                    if (value != null && (value.contains("\"error\"")
                            || value.contains("\"form\""))) {
                        loginSubmitted = false;
                        loginFailed = true;
                        awaitingLogin = false;
                        reportLoginResult();
                        return;
                    }
                    if (attempt < 2) {
                        web.postDelayed(() -> {
                            String u = web.getUrl();
                            if (isTrustedUrl(u) && u.contains("mode=login") && loginSubmitted) {
                                checkLoginResult(attempt + 1);
                            }
                        }, 1200L);
                    }
                    // Po wyczerpaniu prób zostawiamy stronę phpBB w spokoju:
                    // jej meta-refresh zaprowadzi na czat (redirect w adresie
                    // logowania), a probeAuthState domknie sprawę na kolejnej
                    // stronie. loginSubmitted celowo zostaje ustawione, żeby
                    // nie wysyłać formularza drugi raz.
                });
    }

    /**
     * Sprawdza na stronie forum, czy sesja jest zalogowana (link wylogowania)
     * czy gościnna (link logowania / formularz logowania). Zalogowana +
     * oczekiwanie na logowanie = przejście na czat. Gościnna na dowolnej
     * stronie forum + zapisane dane = automatyczne logowanie. Dzięki temu
     * działa to także po wylogowaniu lądującym na stronie głównej oraz po
     * wygaśnięciu sesji w trakcie działania aplikacji.
     */
    private void probeAuthState(final String url) {
        probeAuthState(url, 0);
    }

    private void probeAuthState(final String url, final int attempt) {
        if (!isTrustedUrl(url)) {
            return;
        }
        web.evaluateJavascript(
                "(function(){"
                        + "if(document.querySelector('a[href*=\"mode=logout\"]'))return 'in';"
                        + "if(document.querySelector('a[href*=\"mode=login\"]'))return 'out';"
                        + "if(document.querySelector('form#login input[name=\"password\"]'))return 'out';"
                        + "return 'unknown';})();",
                value -> {
                    // Nie porównujemy adresów co do znaku: phpBB dokleja sid
                    // i przekierowuje, więc dokładna równość z 1.4 potrafiła
                    // odrzucić poprawny wynik sprawdzenia. Wystarczy, że
                    // nadal jesteśmy na forum.
                    String current = web.getUrl();
                    if (value == null || !isTrustedUrl(current)) {
                        return;
                    }
                    if (value.contains("\"in\"")) {
                        resetAutoLogin();
                        if (awaitingLogin) {
                            awaitingLogin = false;
                            if (!current.contains("mchat") && redirectGuard++ < 3) {
                                hideError();
                                web.loadUrl(chatUrl());
                            }
                        }
                        return;
                    }
                    if (!value.contains("\"out\"")) {
                        if (attempt < 1) {
                            web.postDelayed(() -> {
                                String u = web.getUrl();
                                if (isTrustedUrl(u) && !u.contains("mode=login")
                                        && !u.contains("mode=logout")) {
                                    probeAuthState(u, attempt + 1);
                                }
                            }, 1000L);
                        }
                        return;
                    }
                    if (current.contains("mode=login")
                            || current.contains("mode=logout")) {
                        return;
                    }
                    if (!credentials.has() || loginFailed
                            || autoLoginAttempts >= MAX_AUTO_LOGIN_ATTEMPTS) {
                        if (awaitingLogin && !credentials.has()) {
                            awaitingLogin = false;
                        }
                        return;
                    }
                    startAutoLoginFlow();
                });
    }

    /**
     * phpBB wymaga pola submit o nazwie "login" — bez niego żądanie POST jest odrzucane.
     * Dlatego przed wysłaniem formularza dogrywamy ukryte pole.
     */
    private void tryAutoLogin() {
        if (loginSubmitted || loginFailed
                || autoLoginAttempts >= MAX_AUTO_LOGIN_ATTEMPTS) {
            return;
        }
        String current = web.getUrl();
        if (!isTrustedUrl(current) || !current.contains("ucp.php")
                || !current.contains("mode=login")) {
            // Hasło wpisujemy wyłącznie na stronie logowania
            // https://microgeek.eu — nigdzie indziej, bez wyjątków.
            return;
        }
        final String[] saved = credentials.load();
        if (saved == null) {
            return;
        }
        autoLoginAttempts++;
        loginSubmitted = true;
        loginSubmittedAtMs = System.currentTimeMillis();
        awaitingLogin = true;

        String js = "(function(){"
                // Druga linia obrony w samej stronie: gdyby adres zmienił
                // się między sprawdzeniem a wstrzyknięciem, nie wypełniamy.
                + "if(location.protocol!=='https:'"
                + "||location.hostname!=='microgeek.eu')return 'untrusted';"
                + "var u=document.querySelector('input[name=\"username\"]');"
                + "var p=document.querySelector('input[name=\"password\"]');"
                + "if(!u||!p){return 'nofields';}"
                + "u.focus();u.value=" + JSONObject.quote(saved[0]) + ";"
                + "p.focus();p.value=" + JSONObject.quote(saved[1]) + ";"
                + "u.dispatchEvent(new Event('input',{bubbles:true}));"
                + "p.dispatchEvent(new Event('input',{bubbles:true}));"
                + "u.dispatchEvent(new Event('change',{bubbles:true}));"
                + "p.dispatchEvent(new Event('change',{bubbles:true}));"
                + "var a=document.querySelector('input[name=\"autologin\"]');"
                + "if(a){a.checked=true;}"
                + "var f=p.form||document.getElementById('login');"
                + "if(!f){return 'noform';}"
                + "var b=f.querySelector('input[name=\"login\"]');"
                + "setTimeout(function(){"
                + "if(b){b.click();}else{"
                + "if(!f.querySelector('input[name=\"login\"]')){"
                + "var h=document.createElement('input');h.type='hidden';"
                + "h.name='login';h.value='Zaloguj';f.appendChild(h);}"
                + "f.submit();}},400);"
                + "return 'scheduled';})();";

        web.evaluateJavascript(js, value -> {
            if (value != null && value.contains("untrusted")) {
                loginSubmitted = false;
                awaitingLogin = false;
                Toast.makeText(MainActivity.this, R.string.blocked_link,
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (value == null || value.contains("nofields") || value.contains("noform")) {
                // Strona logowania bez formularza (np. captcha albo zmiana
                // struktury) — nie zgadujemy i nie próbujemy w kółko.
                loginSubmitted = false;
                loginFailed = true;
                awaitingLogin = false;
                reportLoginResult();
            }
        });
    }

    private void showCredentialsDialog() {
        final EditText loginInput = new EditText(this);
        loginInput.setHint(R.string.cred_login);
        loginInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        loginInput.setText(credentials.savedLogin());

        final EditText passwordInput = new EditText(this);
        passwordInput.setHint(R.string.cred_password);
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);

        TextView note = new TextView(this);
        note.setText(R.string.cred_note);
        note.setTextSize(12);
        note.setTextColor(themeColor(android.R.attr.textColorSecondary));
        note.setPadding(0, dp(12), 0, 0);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(loginInput);
        box.addView(passwordInput);
        box.addView(note);

        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(R.string.cred_title)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String login = loginInput.getText().toString().trim();
                    String password = passwordInput.getText().toString();
                    if (login.isEmpty() || password.isEmpty()) {
                        Toast.makeText(this, R.string.cred_empty, Toast.LENGTH_LONG).show();
                        return;
                    }
                    credentials.save(login, password);
                    resetAutoLogin();
                    Toast.makeText(this, R.string.cred_saved, Toast.LENGTH_SHORT).show();
                    String current = web.getUrl();
                    if (errorPanel.getVisibility() == View.VISIBLE
                            || (isTrustedUrl(current) && current.contains("ucp.php"))) {
                        // Nowe dane po błędzie logowania: od razu próbujemy
                        // wejść na czat, a automatyczne logowanie zrobi resztę.
                        hideError();
                        awaitingLogin = true;
                        web.loadUrl(chatUrl());
                    }
                })
                .setNegativeButton(R.string.cancel, null);
        if (credentials.has()) {
            builder.setNeutralButton(R.string.cred_clear, (d, w) -> {
                credentials.clear();
                resetAutoLogin();
                awaitingLogin = false;
                Toast.makeText(this, R.string.cred_cleared, Toast.LENGTH_SHORT).show();
            });
        }
        builder.show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_FILE) {
            if (fileCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK && data != null) {
                    if (data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                }
                fileCallback.onReceiveValue(results);
                fileCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onBackPressed() {
        if (errorPanel.getVisibility() == View.VISIBLE) {
            hideError();
            return;
        }
        if (web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onPause() {
        ChatNotifications.setAppInForeground(false);
        pausedAtMs = System.currentTimeMillis();
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Aplikacja na pierwszym planie: bez powiadomień o nowych
        // wiadomościach i bez wiszących powiadomień na pasku.
        ChatNotifications.setAppInForeground(true);
        ChatNotifications.cancelAllNotifications(this);
        web.onResume();
        String resumeUrl = web.getUrl();
        if (isTrustedUrl(resumeUrl) && resumeUrl.contains("ucp.php")
                && resumeUrl.contains("mode=login")) {
            tryAutoLogin();
        }
        long awayMs = pausedAtMs == 0L ? 0L : System.currentTimeMillis() - pausedAtMs;
        pausedAtMs = 0L;
        String url = web.getUrl();
        if (awayMs > RESUME_REFRESH_MS && url != null && url.startsWith(chatUrl())
                && errorPanel.getVisibility() != View.VISIBLE) {
            // Odświeżamy tylko, gdy pole wiadomości jest puste — wpisany,
            // niewysłany tekst ma pierwszeństwo przed świeżością czatu.
            web.evaluateJavascript(
                    "(function(){var els=document.querySelectorAll('textarea,input[type=\"text\"]');"
                            + "for(var i=0;i<els.length;i++){"
                            + "if(els[i].value&&els[i].value.trim())return 'typed';}"
                            + "return 'empty';})();",
                    value -> {
                        if (value != null && value.contains("empty")) {
                            web.reload();
                        }
                    });
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
        }
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                getResources().getDisplayMetrics()));
    }

    private int themeColor(int attr) {
        TypedValue tv = new TypedValue();
        if (getTheme().resolveAttribute(attr, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return tv.data;
            }
            if (tv.resourceId != 0) {
                return getResources().getColor(tv.resourceId);
            }
        }
        return Color.WHITE;
    }
}
