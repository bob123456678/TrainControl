# TrainControl für die Märklin Central Station 2 und 3

[English](../../Readme.md)

Mit TrainControl steuern Sie Ihre Modellbahn vom Computer aus. Das Programm ist kostenlos und quelloffen, läuft unter Windows, macOS und Linux und arbeitet mit Ihrer Central Station zusammen. Ob Märklin, Trix oder DCC: Sie fahren selbst oder lassen die Züge automatisch fahren.

<img src="../../assets/languages/main_de.png?raw=true" alt="Das Hauptfenster von TrainControl auf Deutsch: links die Lokomotiven auf den Buchstabentasten, rechts Geschwindigkeit, Bild und Funktionen der gewählten Lokomotive" width="792">

## Was Sie damit machen können

* **Mit der Tastatur fahren.** Jede Lokomotive bekommt eine Buchstabentaste, und ein Tastendruck wechselt zu ihr. Auf eine Seite passen 26 Lokomotiven, und Sie können bis zu 50 Seiten anlegen.
* **Die Daten der Central Station nutzen.** Lokomotiven, Bilder und Gleisbild werden automatisch übernommen.
* **Im Gleisbild schalten.** Klicken Sie auf eine Weiche, ein Signal oder eine Fahrstraße. Belegte s88-Rückmelder sehen Sie sofort.
* **Fahrstraßen anlegen.** Eine Fahrstraße stellt Weichen und Signale, steuert Lokomotiven und lässt sich durch einen Rückmelder auslösen.
* **Züge automatisch fahren lassen.** Sie legen im Gleisbild fest, wo die Bahnhöfe sind und welche Züge dort stehen. TrainControl sucht die Wege und stellt die Weichen. Im Programm heißt das `Autonomie`.

## Was Sie brauchen

* Eine Märklin Central Station 2, 3 oder 3 Plus. Das Gleisbild einer Central Station 3 lässt sich ab Softwareversion 2.5.0 übernehmen.
* Einen Computer im selben Netzwerk, per Kabel oder WLAN.
* Java 8 oder neuer. Wir empfehlen Java 21.
* Für den automatischen Betrieb außerdem s88-Rückmelder und digitale Weichen.

## Herunterladen

1. Installieren Sie Java, zum Beispiel das kostenlose [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21). Nehmen Sie dort das `JRE` für Ihr System: unter Windows die `.msi`-Datei, auf dem Mac die `.pkg`-Datei. Lassen Sie die Voreinstellungen des Installers unverändert.
2. Laden Sie [die neueste `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) herunter und legen Sie sie in einen eigenen Ordner. Dort speichert TrainControl auch seine Daten.

## Erste Schritte

1. **Prüfen, ob die Gleise frei sind.** TrainControl schaltet beim Start die Gleisspannung ein. Unter `Einstellungen` > `Start` können Sie das später abstellen.
2. **Starten.** Doppelklicken Sie auf `TrainControl.jar`. Fragt die Windows-Firewall nach, erlauben Sie Java den Zugriff in privaten Netzwerken. TrainControl bleibt vor den anderen Fenstern. Das können Sie unter `Einstellungen` > `Fenster immer im Vordergrund` abstellen.
3. **Verbinden.** Klicken Sie auf `Automatisch erkennen` oder geben Sie die IP-Adresse der Central Station selbst ein. Wir empfehlen, an der Central Station eine feste IP-Adresse einzustellen. Sonst kann der Router ihr eine neue zuweisen. TrainControl fragt dann beim Start wieder nach der Adresse, und Sie klicken jedes Mal auf `Automatisch erkennen`.
4. **CAN-Broadcast einschalten.** Diese Einstellung an der Central Station ist nötig, damit TrainControl Änderungen auf der Anlage mitbekommt. Die [englische Anleitung](../../Readme.md#download-and-run-traincontrol) zeigt sie mit Bildern. Starten Sie TrainControl danach neu.
5. **Losfahren.** Drücken Sie **W**, dann **Strg+A**, und wählen Sie eine Lokomotive, die auf dem Gleis steht. Die Pfeiltasten nach oben und unten ändern die Geschwindigkeit, die nach links und rechts die Richtung. Die Leertaste hält die Lokomotive sofort an, und **Esc** schaltet die Gleisspannung ab. Mit **Alt+G** schalten Sie sie wieder ein.
6. **Weitere Lokomotiven zuordnen.** Am Anfang liegt nur eine Lokomotive auf einer Taste, auf **Q**. Für jede weitere klicken Sie im Fenster auf eine freie Taste und wählen die Lokomotive aus.

TrainControl erscheint in der Sprache Ihres Computers. Für eine deutsche Tastatur wählen Sie `Einstellungen` > `Lokomotivsteuerung` > `QWERTZ`.

## Weiterlesen

Die ausführlichen Anleitungen gibt es nur auf Englisch:

* [Alle Funktionen im Überblick](../../Readme.md#overview)
* [Automatischer Betrieb, Schritt für Schritt](../../Automation.md)
* [Alle Tastenkürzel](../keyboard.md)
* [Hilfe bei Problemen](../../Readme.md#troubleshooting)
