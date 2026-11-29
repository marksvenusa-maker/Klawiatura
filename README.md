# Klawiatura – duża klawiatura na Androida

Własna klawiatura (InputMethodService, Kotlin) dla Androida 8.0 i nowszych:

- **Duże klawisze** QWERTY – domyślnie litery w 4 rzędach po 7 (szersze klawisze; w ustawieniach można wrócić do 3 rzędów), polskie znaki pod długim przytrzymaniem
  (a→ą, c→ć, e→ę, l→ł, n→ń, o→ó, s→ś, z→ż/ź – przesuń palec, by wybrać wariant),
- rząd cyfr włączany przyciskiem **123**, Shift (dwuklik = Caps Lock), spacja,
  Backspace z powtarzaniem, Enter, kropka i przecinek (przytrzymaj – inne znaki),
- symbole pod przytrzymaniem liter (żółte w lewym górnym rogu): m = minus, p = plus, r = równa się, x = razy, d = dzielenie, o = procent, k/l = nawiasy, v/b = < >,
- tryb terminala (znaki jako naciśnięcia klawiszy) dla aplikacji, w których zwykłe wpisywanie nie działa,
- **schowek** zapisywany w bazie Room (limit 500, ustawialny), przypinanie wpisów,
- **dyktowanie** po polsku (Google SpeechRecognizer) – przycisk mikrofonu działa
  jak przełącznik i nasłuchuje bez przerwy, aż go wyłączysz,
- wibracja i wysokość klawiatury regulowane w ustawieniach.

## Pobranie APK na telefon

APK buduje się automatycznie w GitHub Actions po każdym wypchnięciu zmian
(plik `.github/workflows/build-apk.yml`).

**Sposób A – Releases (najprostszy na telefonie):**
1. Otwórz stronę repozytorium na GitHubie → **Releases** (lub dopisz `/releases` do adresu).
2. Otwórz wydanie **„Klawiatura – najnowsza wersja debug”**.
3. W sekcji *Assets* dotknij **Klawiatura-debug.apk** – pobierze się sam plik APK.

**Sposób B – artefakt z Actions:**
1. Zakładka **Actions** → najnowsze uruchomienie „Zbuduj APK” z zielonym ✔.
2. Na dole, w sekcji *Artifacts*, dotknij **Klawiatura-debug** (trzeba być zalogowanym).
3. Pobierze się plik ZIP – otwórz go w aplikacji *Pliki* i wypakuj `Klawiatura-debug.apk`.

## Instalacja i włączenie

1. Otwórz pobrany plik APK. Android zapyta o zgodę na instalowanie z tego źródła
   (przeglądarki / aplikacji Pliki) – włącz **„Zezwalaj z tego źródła”** i wróć.
2. Naciśnij **Zainstaluj** (jeśli pojawi się Play Protect – „Zainstaluj mimo to”).
3. Uruchom aplikację **Klawiatura**:
   - **Zezwól na użycie mikrofonu** → „Podczas używania aplikacji” / „Zezwól”.
   - **Włącz klawiaturę w ustawieniach systemu** → włącz „Duża Klawiatura”
     i potwierdź ostrzeżenie (standardowy komunikat Androida dla każdej klawiatury).
   - Wróć i naciśnij **Ustaw jako aktywną klawiaturę** → wybierz „Duża Klawiatura”.
4. Wypróbuj w polu testowym na dole ekranu ustawień.

Kolejne wersje APK instalują się jako aktualizacja (stały klucz podpisu w `keystore/`).

## Uwagi

- Dyktowanie wymaga aplikacji Google (rozpoznawanie mowy) i zwykle internetu.
  Przy każdym wznowieniu nasłuchu Google może odtwarzać krótki sygnał dźwiękowy.
- Schowek jest zapisywany, gdy ta klawiatura jest aktywna (ograniczenie Androida 10+).
  Teksty oznaczone przez aplikacje jako poufne (np. hasła z menedżera haseł) są pomijane.
- Przytrzymanie spacji otwiera okno zmiany klawiatury.
