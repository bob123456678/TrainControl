# TrainControl voor de Märklin Central Station 2 en 3

[English](../../Readme.md)

Met TrainControl bestuurt u uw modelspoorbaan vanaf de computer. Het is een gratis opensourceprogramma voor Windows, macOS en Linux dat samenwerkt met uw Central Station. Of u nu met Märklin, Trix of DCC rijdt: u bestuurt de treinen zelf of laat ze automatisch rijden.

<img src="../../assets/languages/main_nl.png?raw=true" alt="Het hoofdvenster van TrainControl in het Nederlands: links de locomotieven op de lettertoetsen, rechts de snelheid, de afbeelding en de functies van de gekozen locomotief" width="792">

## Wat u ermee kunt

* **Rijden met het toetsenbord.** Elke locomotief krijgt een letter. Druk op die letter en u bestuurt hem. Op een pagina passen 26 locomotieven en u kunt tot 50 pagina’s maken.
* **De gegevens van uw Central Station gebruiken.** Locomotieven, afbeeldingen en het sporenplan worden automatisch overgenomen.
* **Alles bedienen op het sporenplan.** Klik op een wissel, sein of route om die te schakelen. De s88-sensoren laten zien welke sporen bezet zijn.
* **Routes maken.** Ze zetten wissels en seinen goed, besturen locomotieven en kunnen door een sensor worden gestart.
* **Treinen automatisch laten rijden.** U geeft op het sporenplan aan waar de stations zijn en welke treinen er staan. TrainControl zoekt de weg en zet de wissels om. In het programma heet dat `Autonomie`.

## Wat u nodig hebt

* Een Märklin Central Station 2, 3 of 3 Plus. Het sporenplan van een Central Station 3 is over te nemen vanaf softwareversie 2.5.0.
* Een computer in hetzelfde netwerk, via een kabel of wifi.
* Java 8 of nieuwer. Wij raden Java 21 aan.
* Voor automatisch rijden ook s88-sensoren en digitale wissels.

## Downloaden

1. Installeer Java, bijvoorbeeld de gratis [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21). Kies de `JRE` voor uw systeem: het `.msi`-bestand voor Windows of het `.pkg`-bestand voor de Mac. Laat de standaardopties van het installatieprogramma staan.
2. Download [de nieuwste `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) en zet het bestand in een eigen map. TrainControl bewaart daar ook zijn gegevens.

## Eerste stappen

1. **Controleer of de sporen vrij zijn.** TrainControl zet bij het opstarten spanning op de baan. Later kunt u dat uitzetten onder `Voorkeuren` > `Opstarten`.
2. **Start het programma.** Dubbelklik op `TrainControl.jar`. Vraagt de firewall van Windows iets, geef Java dan toegang tot privénetwerken. TrainControl blijft vóór de andere vensters staan. U kunt dat uitzetten onder `Voorkeuren` > `Venster altijd op de voorgrond`.
3. **Maak verbinding.** Klik op `Automatisch detecteren` of vul zelf het IP-adres van de Central Station in. We raden u aan de Central Station een vast IP-adres te geven. Anders kan de router een nieuw adres toewijzen. TrainControl vraagt dan bij het opstarten opnieuw om het adres, en u klikt elke keer op `Automatisch detecteren`.
4. **Zet CAN-broadcast aan op de Central Station.** Zonder deze instelling merkt TrainControl niet wat er op de baan verandert. De [Engelse handleiding](../../Readme.md#download-and-run-traincontrol) laat met afbeeldingen zien hoe het moet. Start TrainControl daarna opnieuw.
5. **Ga rijden.** Druk op **W**, dan op **Ctrl+A**, en kies een locomotief die op het spoor staat. Met de pijlen omhoog en omlaag regelt u de snelheid, met de pijlen naar links en rechts de rijrichting. De spatiebalk stopt de locomotief meteen en **Esc** haalt de spanning van de baan. Met **Alt+G** zet u die er weer op.
6. **Wijs uw andere locomotieven toe.** In het begin heeft maar één locomotief een toets, namelijk **Q**. Klik voor elke andere locomotief in het venster op een lege toets en kies de locomotief.

TrainControl gebruikt de taal van uw computer.

## Meer lezen

De uitgebreide handleidingen zijn er alleen in het Engels:

* [Overzicht van alle functies](../../Readme.md#overview)
* [Automatisch rijden, stap voor stap](../../Automation.md)
* [Alle sneltoetsen](../keyboard.md)
* [Als iets niet werkt](../../Readme.md#troubleshooting)
