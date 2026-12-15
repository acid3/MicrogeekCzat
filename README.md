# MicroGeek Czat — aplikacja Android

Natywna aplikacja-opakowanie (WebView), która po uruchomieniu otwiera wyłącznie stronę czatu
forum microgeek.eu. Bez paska adresu, bez możliwości wpisania innej strony — poza linkami,
które prowadzą poza forum (te otwierają się w przeglądarce).

Od razu wprost: sam nie piszę kodu na Androida. Kod tej aplikacji napisała dla mnie
Zorza, moja asystentka AI, a ja testowałem ją na tablecie i zgłaszałem, co nie działa.
Nie zamierzam udawać mądrego. — Grzegorz (acid3)

Historia zmian: [CHANGELOG.md](CHANGELOG.md).

## Parametry

| Element | Wartość |
|---|---|
| Pakiet | `eu.microgeek.chat` |
| Wersja | 1.8 (versionCode 9) |
| Minimalny Android | 6.0 (API 23) |
| Docelowy Android | 14 (API 34) |
| Rozmiar APK | ok. 65 KB |
| Plik APK | `Microgeekczat_1.8.apk` (nazwa z wersją, generowana przez `build.sh` z `versionName`) |
| Domyślny adres | `https://microgeek.eu/app.php/mchat` |

## Co potrafi

- Otwiera czat od razu po starcie, w trybie pełnoekranowym (bez paska adresu).
- Pamięta sesję logowania (ciasteczka phpBB są trwałe między uruchomieniami).
- Gdy forum zwróci 403 (czat tylko dla zalogowanych), pokazuje ekran „Czat wymaga zalogowania”
  z przyciskiem przejścia do logowania, a po zalogowaniu wraca automatycznie na czat.
- Obsługa przycisku Wstecz (najpierw historia w WebView, potem wyjście).
- Pasek postępu ładowania, ekran błędu przy braku internetu z przyciskiem ponowienia.
- Obsługa powiadomień JS (`alert`, `confirm`), wybierania plików do wysłania i pobierania plików
  przez systemowy menedżer pobierania.
- Menu: Odśwież, Przejdź do czatu, Otwórz w przeglądarce, Zmień adres czatu, Dane logowania,
  Rozmiar tekstu, Ciemny motyw, Powiadomienia o nowych wiadomościach,
  Wyraźne powiadomienia o wzmiankach, Częstotliwość sprawdzania czatu.
- Odświeżanie gestem w dół (gdy czat jest przewinięty na samą górę), zoom gestem oraz
  rozmiar tekstu 100% / 125% / 150% zapamiętywany między uruchomieniami.
- Ciemny motyw z menu („Ciemny motyw: włączony/wyłączony”), zapamiętywany i stosowany
  od razu, bez przeładowania strony. Działa przez wstrzykiwany CSS, bo force dark
  WebView na stronie mChat nie działał. Od 1.5 CSS nadpisuje też jasne tła wierszy
  wiadomości mChat (`.mchat-message`, `.mchat-bg-1/2`, `.bg1/.bg2`) dwoma ciemnymi
  odcieniami i rozjaśnia ikony akcji — w 1.4 jasny tekst lądował na jasnym tle
  górnych wiadomości i był nieczytelny. Zdjęć i awatarów nie odwraca. Od 1.6
  ikony akcji w wierszach mChat są odwracane filtrem na całym kontenerze ikon
  (`.mchat-message-icons`), bo samo wymuszenie jasnego koloru w 1.5 nie
  działało i ikony zostawały czarne na ciemnym tle.
- Po powrocie do aplikacji po ponad 5 minutach czat odświeża się sam, o ile pole
  wiadomości jest puste — wpisany, niewysłany tekst nie ginie.
- Powiadomienia o nowych wiadomościach (domyślnie wyłączone, włączane w menu): bez
  serwera push/FCM aplikacja sprawdza czat w tle co 5, 15 albo 30 minut (wybór
  w menu „Częstotliwość sprawdzania czatu”, domyślnie 5 minut; zmiana od razu
  przeprogramowuje alarm), używając zapisanej sesji logowania, i pokazuje
  powiadomienie systemowe tylko przy nowej wiadomości. Kliknięcie powiadomienia
  otwiera aplikację na czacie. Częstsze sprawdzanie zużywa więcej baterii
  i danych, a Android (Doze, oszczędzanie baterii) może alarmy w praktyce
  opóźniać — wybrany interwał to cel, nie gwarancja co do sekundy.
- Wyraźne powiadomienia o wzmiankach (od 1.8, osobny przełącznik w menu, domyślnie
  włączony; działają razem z powiadomieniami o nowych wiadomościach): gdy w nowych
  wiadomościach ktoś napisze wzmiankę `@nick` (nick brany z zapisanych danych
  logowania, więc działa dla każdego zalogowanego użytkownika; sam nick bez `@`
  nie jest wzmianką i daje zwykłe powiadomienie), aplikacja pokazuje zamiast
  zwykłego powiadomienie „Wspomniano Cię na czacie” z autorem i fragmentem
  wiadomości. Ma ono osobny kanał powiadomień „Wzmianki na czacie” o wysokiej
  ważności (heads-up), inny dźwięk niż zwykłe powiadomienie (domyślny dźwięk
  alarmu systemowego) i wyraźny wzorzec wibracji; kanał można osobno ustawić
  w ustawieniach Androida. Własne wiadomości użytkownika nie wywołują
  powiadomienia. Bez zapisanych danych logowania wzmianki nie działają (zwykłe
  powiadomienia tak), bo aplikacja nie wie, jaki jest nick użytkownika.
- Zapamiętane dane logowania: login i hasło szyfrowane AES-256 kluczem z Android Keystore
  (klucz zostaje w sprzętowym magazynie, w preferencjach leży tylko szyfrogram). Aplikacja
  wpisuje je sama na stronie logowania phpBB, klika „Zaloguj się” i zaznacza
  „Zaloguj mnie automatycznie”. Jeśli serwer odrzuci logowanie, aplikacja pokazuje
  dokładny komunikat phpBB (np. „Podano nieprawidłową nazwę użytkownika”) i nie próbuje
  w kółko — automatyczne próby wznawia dopiero ręczne kliknięcie „Zaloguj się” albo
  zmiana zapisanych danych.
- Po wylogowaniu (także gdy sesja wygaśnie w trakcie działania) aplikacja sama loguje
  się zapisanymi danymi i wraca na czat; start automatycznego logowania sygnalizuje
  komunikat „Wykryto wylogowanie, loguję automatycznie…”. Od 1.5 wynik logowania jest
  rozstrzygany po treści strony phpBB, a nie po czasie, a adres logowania zawiera
  przekierowanie prosto na czat. Bez zapisanych danych pokazuje ręczny ekran
  logowania jak dotychczas.

## Bezpieczeństwo

Dokładnie, co aplikacja robi i czego nie robi (stan na wersję 1.8):

- **Dane logowania** (login i hasło, jeśli użytkownik je zapisze w menu) są szyfrowane
  AES-256-GCM kluczem wygenerowanym w Android Keystore. Klucz nie opuszcza urządzenia,
  a w pamięci aplikacji leży tylko szyfrogram. Hasło nie jest wysyłane nigdzie poza
  formularzem logowania forum.
- **Automatyczne logowanie działa wyłącznie na `https://microgeek.eu`** — dokładny host,
  bez subdomen i bez `http://`. Aplikacja sprawdza adres przed wpisaniem hasła i jeszcze
  raz w samej stronie przed wypełnieniem formularza. Na każdej innej stronie hasło nie
  jest wpisywane.
- **Adres czatu** można zmienić w menu tylko na adres `https://microgeek.eu/...`.
  Adresy `http://` i obce domeny są odrzucane; wcześniej zapisany taki adres aplikacja
  zastępuje domyślnym. W aplikacji ładuje się tylko `https://microgeek.eu`; linki do
  subdomen i innych stron otwierają się w przeglądarce, a link `http://` do samego
  forum jest podnoszony do `https://`.
- **Ciasteczka sesji** (zalogowanie na forum) są wysyłane tylko do `microgeek.eu`:
  przy sprawdzaniu czatu w tle dla powiadomień (także przy przekierowaniach — aplikacja
  nie podąża za przekierowaniem na inny host) oraz przy pobieraniu plików wyłącznie
  z `https://microgeek.eu`. Pobieranie z innych hostów odbywa się bez ciasteczek sesji.
- **Kopia zapasowa jest wyłączona** (`allowBackup=false` oraz reguły wykluczające
  wszystkie dane dla kopii w chmurze i transferu na inne urządzenie). Zaszyfrowane
  dane logowania i dane sesji WebView nie trafiają do backupu Androida. Skutek uboczny:
  po zmianie telefonu aplikację trzeba zalogować i ustawić od nowa.
- **WebView** ma wyłączone: ciasteczka firm trzecich, treść mieszaną (żadnego `http://`
  na stronie `https://`), dostęp strony do plików i treści lokalnych urządzenia,
  otwieranie okien przez stronę oraz zapisywanie danych formularzy przez WebView.
  Linki `intent://` i inne obce schematy nie uruchamiają aplikacji; po kliknięciu
  działają tylko `mailto:`, `tel:` i `sms:`. Błąd certyfikatu SSL przerywa połączenie —
  aplikacja nigdy go nie ignoruje. Ruch bez szyfrowania jest wyłączony
  (`usesCleartextTraffic=false`). Aplikacja nie wystawia stronie żadnego interfejsu
  JavaScript do kodu natywnego (brak `addJavascriptInterface`).
- **Uprawnienia:** internet, stan sieci, powiadomienia (Android 13+, tylko po zgodzie
  przy włączaniu powiadomień w menu), wibracje (wyraźny wzorzec przy wzmiankach)
  i uruchamianie po restarcie urządzenia (żeby przywrócić sprawdzanie czatu w tle,
  jeśli powiadomienia są włączone). Aplikacja nie
  prosi o dostęp do kontaktów, lokalizacji, aparatu, mikrofonu ani plików; plik do
  wysłania wybiera użytkownik systemowym selektorem.
- **Brak analityki i telemetrii.** Aplikacja nie zawiera bibliotek zewnętrznych ani
  AndroidX i sama nie wysyła danych do żadnych serwerów poza `microgeek.eu`.
  Wyjątki wynikające z treści strony: osadzone w postach obrazki z innych hostów
  ładują się z tych hostów (jak w przeglądarce, bez ciasteczek sesji forum), a plik
  pobierany po kliknięciu z innego hosta jest pobierany z tego hosta, również bez
  ciasteczek sesji. Powiadomienia nie używają FCM/push: aplikacja sama sprawdza czat
  co wybrany interwał (5, 15 albo 30 minut), używając zapisanej sesji.
- **Ograniczenie, wprost:** automatyczne logowanie oznacza, że hasło do forum jest
  przechowywane na urządzeniu (zaszyfrowane, ale odtwarzalne przez aplikację). Kto ma
  odblokowane urządzenie z zalogowaną aplikacją, ma dostęp do konta na forum. Nie
  zapisuj danych logowania, jeśli Ci to nie odpowiada — aplikacja działa też bez nich,
  z ręcznym logowaniem i pamiętaną sesją.

## Instalacja na telefonie

1. Przenieś `Microgeekczat_1.8.apk` na telefon (kabel, e-mail, dysk w chmurze).
2. Otwórz plik menedżerem plików.
3. Zezwól na „Instalowanie nieznanych aplikacji” dla tej aplikacji, jeśli system zapyta.
4. Uruchom „MicroGeek Czat”.

Alternatywnie przez ADB:

```
adb install -r Microgeekczat_1.8.apk
```

## Klucz podpisu — ważne przy budowaniu ze źródeł

Ta paczka źródeł celowo **nie zawiera klucza podpisu** oficjalnego APK
`Microgeekczat_1.8.apk`. Klucz podpisu jest prywatny i nie wolno go
udostępniać publicznie, dlatego każdy, kto buduje aplikację ze źródeł,
podpisuje ją własnym kluczem.

Skutek jest normalny dla Androida: APK zbudowany własnym kluczem ma inny
podpis niż oficjalny, więc nie zainstaluje się „na wierzch” na oficjalną
wersję. Przed instalacją własnego buildu trzeba odinstalować oficjalną
aplikację (i odwrotnie).

## Budowanie ze źródeł własnym kluczem

Wymagania: JDK 17, Android SDK z `platforms;android-34` i `build-tools;34.0.0`.
Ścieżka do SDK w zmiennej `ANDROID_HOME` (domyślnie `~/android-sdk`).

Ikony aplikacji generuje skrypt `make_icon.py` (wymaga Pillow). Uruchom go raz
przed pierwszym budowaniem, żeby utworzyć pliki `res/mipmap-*/ic_launcher.png`:

```
python3 make_icon.py
```

Ustaw hasło do własnego klucza i uruchom skrypt:

```
export KEYSTORE_PASSWORD='twoje-haslo-do-wlasnego-klucza'
./build.sh
```

Jeśli plik klucza (domyślnie `./keystore.jks`) nie istnieje, skrypt
wygeneruje nowy klucz chroniony tym hasłem. Hasło nie jest zapisywane
w skrypcie ani w źródłach. Jeśli zmienna `KEYSTORE_PASSWORD` nie jest
ustawiona, skrypt zapyta o hasło w terminalu.

Opcjonalnie można ustawić `KEYSTORE_FILE` (ścieżka do pliku klucza)
i `KEY_ALIAS` (alias klucza, domyślnie `microgeekczat`).

Własny plik klucza trzymaj w bezpiecznym miejscu i nie udostępniaj go
publicznie. Kolejne aktualizacje własnego buildu muszą być podpisane tym
samym kluczem, inaczej Android odmówi instalacji „na wierzch”.

Skrypt wykonuje: `aapt2 compile` → `aapt2 link` → `javac` → `d8` → `zipalign` → `apksigner`.
Bez Gradle, bez zależności zewnętrznych (brak AndroidX).
Wynikowy plik nazywa się `Microgeekczat_<wersja>.apk`.

## Struktura

```
AndroidManifest.xml
src/eu/microgeek/chat/MainActivity.java   # główny ekran i menu
src/eu/microgeek/chat/ChatNotifications.java # sprawdzanie czatu w tle i powiadomienia
src/eu/microgeek/chat/ChatCheckReceiver.java # alarm okresowego sprawdzania
src/eu/microgeek/chat/BootReceiver.java   # przywracanie sprawdzania po restarcie
res/xml/backup_rules.xml                  # wykluczenie danych z kopii zapasowej
res/xml/data_extraction_rules.xml         # jw. dla Androida 12+
res/values/strings.xml                    # teksty (PL)
res/mipmap-*/ic_launcher.png              # ikona
make_icon.py                              # generator ikony
build.sh                                  # budowanie APK
```

## Znane ograniczenia

- Aplikacja nie jest w Google Play — instalujesz ją z pliku (sideload).
- Powiadomienia nie są push: działają przez okresowe sprawdzanie co wybrany
  interwał (5, 15 albo 30 minut, domyślnie 5), więc mogą przyjść z opóźnieniem
  do tego interwału, a Android (Doze, oszczędzanie baterii) może alarmy
  dodatkowo opóźnić — interwał to cel, nie gwarancja co do sekundy. Sprawdzanie
  co 5 minut zużywa więcej baterii i danych niż co 15 albo 30 minut.
- Wzmianki `@nick` są wykrywane przez przeglądanie nowych wiadomości na pobranej
  stronie czatu w poszukiwaniu nicku z zapisanych danych logowania. Zależą więc
  od zapisanych danych (bez nich wzmianki nie działają; jeśli loginem jest
  e-mail, a nie nick z forum, wzmianka może się nie wykryć), od struktury strony
  mChat i od tego, czy wiadomość jest
  jeszcze widoczna na stronie czatu przy kolejnym sprawdzeniu. Gdy struktury nie
  da się rozpoznać, aplikacja pokazuje zwykłe powiadomienie, bez zgadywania.
- Powiadomienia zależą od ważnej sesji logowania i struktury strony mChat. Przy braku
  sesji, błędzie 403, braku sieci albo zmianie struktury strony aplikacja po prostu
  nic nie pokazuje, zamiast zgadywać.
- Jeśli administrator forum zmieni adres czatu, wystarczy menu → „Zmień adres czatu”.
  Od 1.7 adres musi być na `https://microgeek.eu` — adresy `http://` i inne domeny
  są odrzucane.
