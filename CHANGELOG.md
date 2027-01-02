# Historia zmian — MicroGeek Czat

Kod aplikacji pisze Zorza, asystentka AI Grzegorza (acid3), a Grzegorz testuje
ją na tablecie i zgłasza, co nie działa.

## 1.9.5 — 2027-01-02

- Ciemny motyw: linki w treści wiadomości czatu są niebieskie jak inne
  linki, a nie białe jak zwykły tekst; odwiedzony link dalej fioletowy.
  Kolory grup i nicków z forum bez zmian, jasny motyw bez zmian.

## 1.9.4 — 2027-01-01

- Powiadomienia nie przychodzą, gdy aplikacja jest otwarta na ekranie
  (pierwszy plan) — użytkownik i tak widzi czat. Dotyczy powiadomień
  o wzmiankach i zwykłych powiadomień o nowych wiadomościach.
- Otwarcie aplikacji kasuje jej wiszące powiadomienia z paska.

## 1.9.3 — 2026-12-30

- Ekran startowy podąża za motywem systemowym: przy ciemnym systemie
  start jest ciemny, przy jasnym jasny jak dotąd. Ręczny przełącznik
  motywu aplikacji bez zmian.
- Nowa ikona aplikacji nawiązująca do baneru forum: dwie postacie
  w kapturach na niebieskim tle PCB, napis microgeek.eu i otwarta
  książka. Ikona adaptacyjna na Androidzie 8+; grafikę generuje
  `make_icon.py` (źródło osadzone w skrypcie).

## 1.9.2 — 2026-12-30

- Ciemny motyw nie przykrywa już kolorów grup użytkowników na niebiesko:
  nicki przy wiadomościach, lista „kto jest obecny” i legenda grup
  zachowują kolory z forum. Jasny motyw bez zmian.
- Start aplikacji w ciemnym motywie bez błysku jasnego ekranu: ciemne
  tło okna i ekranu startowego, ciemne tło WebView od razu i ciemny
  CSS wstrzykiwany już na początku ładowania strony.

## 1.9.1 — 2026-12-22

- Naprawione dziwne przewijanie czatu przy otwartej klawiaturze:
  aplikacja uwzględnia teraz wysokość klawiatury (wcięcia IME)
  przy rysowaniu edge-to-edge, więc widok kurczy się nad klawiaturę.

## 1.9 — 2026-12-22

- Powiększenie tekstu: suwak 80–200% co 10% z podglądem na żywo, gotowe
  rozmiary 100/125/150/175/200% i powrót do 100%. Tekst przełamuje się
  bez przewijania w poziomie.
- Gest odświeżania w dół na stronie czatu: naprawione sprawdzanie góry
  listy wiadomości.
- Powiadomienie o wzmiance krócej: tytuł „<autor> wspomniał Cię”,
  pod spodem początek wiadomości.
- Interwały sprawdzania czatu: 1/3/5/10/15 minut, domyślnie 5.
- Motyw wyłącznie ręczny: przełącznik jasny/ciemny w menu.
- targetSdk 36 i budowanie pakietu AAB pod Google Play.

## 1.8 — 2026-12-14

- Wyraźne powiadomienia o wzmiankach `@nick` dla zalogowanego użytkownika:
  osobny kanał powiadomień „Wzmianki na czacie” o wysokiej ważności, inny
  dźwięk i wyraźny wzorzec wibracji. Sam nick bez `@` daje zwykłe
  powiadomienie, własne wiadomości nie powiadamiają.
- Osobny wyłącznik wzmianek w menu, niezależny od zwykłych powiadomień.
- Zwykłe powiadomienia o pozostałych nowych wiadomościach.
- Wybór częstotliwości sprawdzania czatu w menu: 5, 15 albo 30 minut,
  domyślnie 5 minut; zmiana od razu przeprogramowuje alarm.

## 1.7 — 2026-12-14

Pakiet bezpieczeństwa. Wersja opublikowana na forum microgeek.eu
2026-12-14.

- Automatyczne logowanie działa wyłącznie na dokładny `https://microgeek.eu`,
  sprawdzany przed rozpoznaniem strony logowania, przed wpisaniem hasła
  i w samej stronie.
- Adres czatu ograniczony do `https://microgeek.eu/...`; adresy `http://`
  i obce hosty są odrzucane, zapisany zły adres zastępowany domyślnym.
- Ciasteczka sesji wysyłane tylko do `https://microgeek.eu`: przy
  sprawdzaniu czatu w tle (przekierowania obsługiwane ręcznie, bez
  podążania na inny host) i przy pobieraniu plików.
- Kopia zapasowa danych aplikacji wyłączona (`allowBackup=false` oraz
  reguły wykluczające dane z kopii w chmurze i transferu na inne
  urządzenie).
- WebView: wyłączone ciasteczka firm trzecich, treść mieszana, dostęp do
  plików i treści lokalnych, otwieranie okien przez stronę i zapisywanie
  formularzy. Linki `intent://` i obce schematy blokowane; działają
  `mailto:`, `tel:` i `sms:` po kliknięciu. Błąd certyfikatu SSL zawsze
  anuluje połączenie.

## 1.6 — 2026-12-14

- Białe ikony akcji mChat w ciemnym motywie: kontener ikon odwracany
  filtrem, awatary i emotikony bez zmian, jasny motyw bez zmian.

## 1.5 — 2026-12-14

- Ciemny motyw czytelny w czacie: CSS nadpisuje tła wierszy mChat dwoma
  ciemnymi odcieniami, jasny tekst, rozjaśnione ikony.
- Auto-logowanie rozstrzygane po treści strony phpBB, przekierowanie
  logowania prosto na czat, komunikat „Wykryto wylogowanie, loguję
  automatycznie…”.

## 1.4 — 2026-12-14

- Auto-logowanie po wylogowaniu albo wygaśnięciu sesji, z limitem prób
  i bez pętli przy błędnym haśle.
- Czytelniejszy ciemny motyw, menu pokazuje jego stan wprost.
- Pliki APK nazywane z wersją, np. `Microgeekczat_1.4.apk`.

## 1.3 — 2026-12-14

- Odświeżanie gestem w dół na górze czatu.
- Rozmiar tekstu 100% / 125% / 150% i zoom gestem szczypania.
- Ciemny motyw.
- Odświeżenie czatu po powrocie do aplikacji po ponad 5 minutach, przy
  pustym polu wiadomości.
- Powiadomienia o nowych wiadomościach bez push: sprawdzanie w tle co
  ok. 15 minut, domyślnie wyłączone, włączane w menu.

## 1.2 — wersja oryginalna

- Prosta aplikacja WebView otwierająca czat mChat forum microgeek.eu,
  bez paska adresu.
- Pamiętanie sesji phpBB między uruchomieniami.
- Automatyczne logowanie zapisanymi danymi, szyfrowanymi AES-256 kluczem
  z Android Keystore.
- Menu: Odśwież, Przejdź do czatu, Otwórz w przeglądarce, Zmień adres
  czatu, Dane logowania.
- Ekran błędu przy braku internetu, pobieranie i wybieranie plików,
  obsługa przycisku Wstecz.
