# TrainControl dla Märklin Central Station 2 i 3

[English](../../Readme.md)

TrainControl pozwala sterować makietą kolejową z komputera. To bezpłatny program o otwartym kodzie dla systemów Windows, macOS i Linux, który współpracuje z Central Station. Niezależnie od tego, czy na makiecie jeżdżą pociągi Märklin, Trix czy DCC, można prowadzić je samemu albo pozwolić im jeździć automatycznie.

<img src="../../assets/languages/main_pl.png?raw=true" alt="Główne okno TrainControl po polsku: po lewej lokomotywy przypisane do liter na klawiaturze, po prawej prędkość, zdjęcie i funkcje wybranej lokomotywy" width="792">

## Co potrafi TrainControl

* **Jazda z klawiatury.** Każda lokomotywa ma swoją literę. Wystarczy ją nacisnąć, aby przejąć sterowanie. Na jednej stronie mieści się 26 lokomotyw, a stron może być nawet 50.
* **Dane z Central Station.** Lokomotywy, ich zdjęcia i schemat torów są importowane automatycznie.
* **Obsługa ze schematu torów.** Kliknięcie przestawia rozjazd lub semafor albo uruchamia trasę. Czujniki s88 pokazują, które tory są zajęte.
* **Trasy.** Ustawiają rozjazdy i semafory, sterują lokomotywami i mogą być uruchamiane przez czujnik.
* **Automatyczna jazda.** Na schemacie torów zaznacza się stacje i stojące na nich pociągi. TrainControl sam znajduje drogę i przestawia rozjazdy. W programie nazywa się to `Autonomia`.

## Co jest potrzebne

* Märklin Central Station 2, 3 lub 3 Plus. Schemat torów z Central Station 3 można zaimportować, jeśli jej oprogramowanie ma wersję 2.5.0 lub nowszą.
* Komputer w tej samej sieci, podłączony kablem lub przez Wi-Fi.
* Java 8 lub nowsza. Zalecamy wersję 21.
* Do automatycznej jazdy także czujniki s88 i cyfrowe rozjazdy.

## Pobieranie

1. Zainstaluj Javę, na przykład bezpłatną [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21). Wybierz `JRE` dla swojego systemu: plik `.msi` w systemie Windows albo plik `.pkg` na Macu. Zostaw domyślne opcje instalatora.
2. Pobierz [najnowszy plik `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) i umieść go w osobnym folderze. TrainControl zapisuje tam również swoje dane.

## Pierwsze kroki

1. **Sprawdź, czy tory są wolne.** Przy uruchomieniu TrainControl włącza zasilanie torów. Można to później zmienić w menu `Preferencje` > `Uruchamianie`.
2. **Uruchom program.** Kliknij dwukrotnie plik `TrainControl.jar`. Jeśli zapora systemu Windows zapyta o zgodę, zezwól programowi Java na dostęp w sieciach prywatnych. Okno TrainControl pozostaje przed innymi oknami. Można to wyłączyć w menu `Preferencje` > `Okno zawsze na wierzchu`.
3. **Połącz się.** Naciśnij `Wykryj automatycznie` albo wpisz adres IP Central Station. Zalecamy ustawienie w Central Station stałego adresu IP. Bez niego router może przydzielić jej nowy adres. TrainControl zapyta wtedy o adres ponownie przy uruchomieniu i za każdym razem trzeba nacisnąć `Wykryj automatycznie`.
4. **Włącz rozgłaszanie CAN (broadcast) w Central Station.** Bez tego ustawienia TrainControl nie wie, co zmienia się na makiecie. [Przewodnik po angielsku](../../Readme.md#download-and-run-traincontrol) pokazuje je na zrzutach ekranu. Potem uruchom TrainControl ponownie.
5. **Ruszaj.** Naciśnij **W**, następnie **Ctrl+A** i wybierz lokomotywę, która stoi na torach. Prędkość zmienia się strzałkami w górę i w dół, a kierunek jazdy strzałkami w lewo i w prawo. Spacja od razu zatrzymuje lokomotywę, a **Esc** wyłącza zasilanie torów. **Alt+G** włącza je z powrotem.
6. **Przypisz pozostałe lokomotywy.** Na początku tylko jedna lokomotywa ma swój klawisz: **Q**. Dla każdej następnej kliknij wolny klawisz w oknie i wybierz lokomotywę.

TrainControl używa języka ustawionego w systemie.

## Więcej informacji

Szczegółowe przewodniki są dostępne tylko po angielsku:

* [Przegląd wszystkich funkcji](../../Readme.md#overview)
* [Automatyczna jazda krok po kroku](../../Automation.md)
* [Wszystkie skróty klawiaturowe](../keyboard.md)
* [Gdy coś nie działa](../../Readme.md#troubleshooting)
