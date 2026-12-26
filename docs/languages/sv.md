# TrainControl för Märklin Central Station 2 och 3

[English](../../Readme.md)

Med TrainControl styr du din modelljärnväg från datorn. Programmet är gratis och har öppen källkod, finns för Windows, macOS och Linux och fungerar tillsammans med din Central Station. Oavsett om du kör Märklin, Trix eller DCC kan du köra tågen själv eller låta dem gå automatiskt.

<img src="../../assets/languages/main_sv.png?raw=true" alt="Huvudfönstret i TrainControl på svenska: till vänster loken på bokstavstangenterna, till höger hastighet, bild och funktioner för det valda loket" width="792">

## Det här kan du göra

* **Köra med tangentbordet.** Varje lok får en egen bokstav. Tryck på bokstaven så styr du loket. En sida rymmer 26 lok, och du kan ha upp till 50 sidor.
* **Använda det som finns i din Central Station.** Lok, bilder och spårplan hämtas automatiskt.
* **Styra allt från spårplanen.** Klicka på en växel eller en signal för att ställa om den, eller på en tågväg för att köra den. På s88-sensorerna ser du vilka spår som är belagda.
* **Skapa tågvägar.** De ställer växlar och signaler, styr lok och kan startas av en sensor.
* **Låta tågen gå själva.** Du anger på spårplanen var stationerna är och vilka tåg som står där. TrainControl hittar vägen och lägger växlarna. I programmet heter det `Autonomi`.

## Det här behöver du

* En Märklin Central Station 2, 3 eller 3 Plus. Spårplanen i en Central Station 3 kan hämtas om dess programvara är version 2.5.0 eller nyare.
* En dator i samma nätverk, med kabel eller wifi.
* Java 8 eller nyare. Vi rekommenderar Java 21.
* För automatisk körning även s88-sensorer och digitala växlar.

## Ladda ner

1. Installera Java, till exempel [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), som är gratis. Välj `JRE` för ditt system: `.msi`-filen för Windows eller `.pkg`-filen för Mac. Behåll de val som installationsprogrammet föreslår.
2. Ladda ner [den senaste `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) och lägg filen i en egen mapp. TrainControl sparar också sina data där.

## Kom i gång

1. **Se till att spåren är fria.** TrainControl slår på spårströmmen när det startar. Du kan stänga av det senare under `Inställningar` > `Start`.
2. **Starta programmet.** Dubbelklicka på `TrainControl.jar`. Om Windows brandvägg frågar ska du ge Java åtkomst i privata nätverk. TrainControl ligger kvar framför andra fönster. Du kan stänga av det under `Inställningar` > `Fönster alltid överst`.
3. **Anslut.** Tryck på `Sök automatiskt` eller skriv in Central Stations IP-adress själv. Vi rekommenderar att du ställer in en fast IP-adress i Central Station. Annars kan routern ge den en ny. Då frågar TrainControl efter adressen igen vid start, och du trycker på `Sök automatiskt` varje gång.
4. **Slå på CAN-broadcast i Central Station.** Utan den inställningen märker TrainControl inte vad som ändras på anläggningen. Den [engelska guiden](../../Readme.md#download-and-run-traincontrol) visar hur du gör, med bilder. Starta sedan om TrainControl.
5. **Kör.** Tryck på **W** och sedan på **Ctrl+A**, och välj ett lok som står på spåret. Uppil och nedpil ändrar hastigheten, vänsterpil och högerpil byter riktning. Mellanslag stoppar loket direkt, och **Esc** bryter spårströmmen. **Alt+G** slår på den igen.
6. **Koppla dina andra lok till tangenter.** Från början har bara ett lok en tangent, **Q**. För vart och ett av de andra klickar du på en tom tangent i fönstret och väljer loket.

TrainControl visas på det språk som din dator använder.

## Läs mer

De utförliga guiderna finns bara på engelska:

* [Översikt över alla funktioner](../../Readme.md#overview)
* [Automatisk körning steg för steg](../../Automation.md)
* [Alla kortkommandon](../keyboard.md)
* [Om något inte fungerar](../../Readme.md#troubleshooting)
