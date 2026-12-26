# TrainControl til Märklin Central Station 2 og 3

[English](../../Readme.md)

Med TrainControl styrer du din modeljernbane fra computeren. Programmet er gratis og open source, kører på Windows, macOS og Linux og arbejder sammen med din Central Station. Uanset om du kører med Märklin, Trix eller DCC, kan du selv køre togene eller lade dem køre automatisk.

<img src="../../assets/languages/main_da.png?raw=true" alt="Hovedvinduet i TrainControl på dansk: til venstre lokomotiverne på bogstavtasterne, til højre hastighed, billede og funktioner for det valgte lokomotiv" width="792">

## Det kan du bruge det til

* **Kør med tastaturet.** Hvert lokomotiv får sit eget bogstav. Tryk på bogstavet, så styrer du lokomotivet. Der er plads til 26 lokomotiver på en side, og du kan have op til 50 sider.
* **Brug dataene fra din Central Station.** Lokomotiver, billeder og sporplan bliver hentet automatisk.
* **Styr det hele fra sporplanen.** Klik på et sporskifte, et signal eller en rute for at betjene det. s88-sensorerne viser, hvilke spor der er optaget.
* **Lav ruter.** De stiller sporskifter og signaler, styrer lokomotiver og kan startes af en sensor.
* **Lad togene køre selv.** Du angiver på sporplanen, hvor stationerne er, og hvilke tog der holder der. TrainControl finder vej og stiller sporskifterne. I programmet hedder det `Autonomi`.

## Det skal du bruge

* En Märklin Central Station 2, 3 eller 3 Plus. Sporplanen på en Central Station 3 kan hentes, hvis dens software er version 2.5.0 eller nyere.
* En computer på samme netværk, med kabel eller wi-fi.
* Java 8 eller nyere. Vi anbefaler Java 21.
* Til automatisk kørsel også s88-sensorer og digitale sporskifter.

## Hent programmet

1. Installer Java, for eksempel [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), som er gratis. Vælg `JRE` til dit system: `.msi`-filen til Windows eller `.pkg`-filen til Mac. Behold de indstillinger, som installationsprogrammet foreslår.
2. Hent [den nyeste `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest), og læg filen i en mappe for sig selv. TrainControl gemmer også sine data der.

## Kom i gang

1. **Sørg for, at sporene er frie.** TrainControl tænder for sporstrømmen, når det starter. Det kan du slå fra senere under `Præferencer` > `Opstart`.
2. **Start programmet.** Dobbeltklik på `TrainControl.jar`. Hvis Windows Firewall spørger, skal du give Java adgang på private netværk. TrainControl bliver liggende foran de andre vinduer. Det kan du slå fra under `Præferencer` > `Vindue altid øverst`.
3. **Opret forbindelse.** Tryk på `Automatisk registrering`, eller skriv selv din Central Stations IP-adresse. Vi anbefaler, at du giver din Central Station en fast IP-adresse. Ellers kan routeren tildele den en ny. Så spørger TrainControl efter adressen igen ved start, og du trykker på `Automatisk registrering` hver gang.
4. **Slå CAN-broadcast til på din Central Station.** Uden den indstilling opdager TrainControl ikke, hvad der ændrer sig på anlægget. Den [engelske vejledning](../../Readme.md#download-and-run-traincontrol) viser det med billeder. Start derefter TrainControl igen.
5. **Kør.** Tryk på **W** og derefter på **Ctrl+A**, og vælg et lokomotiv, der holder på sporet. Pil op og pil ned ændrer hastigheden, og pil til venstre og højre skifter retning. Mellemrumstasten stopper lokomotivet med det samme, og **Esc** slukker for sporstrømmen. **Alt+G** tænder for den igen.
6. **Tildel dine andre lokomotiver hver sin tast.** Til at begynde med har kun ét lokomotiv en tast, nemlig **Q**. Til hvert af de andre klikker du på en tom tast i vinduet og vælger lokomotivet.

TrainControl bruger det sprog, din computer er sat til.

## Læs mere

De grundige vejledninger findes kun på engelsk:

* [Oversigt over alle funktioner](../../Readme.md#overview)
* [Automatisk kørsel trin for trin](../../Automation.md)
* [Alle tastaturgenveje](../keyboard.md)
* [Hvis noget ikke virker](../../Readme.md#troubleshooting)
