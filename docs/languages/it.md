# TrainControl per Märklin Central Station 2 e 3

[English](../../Readme.md)

Con TrainControl controlli il tuo plastico ferroviario dal computer. È un programma gratuito e open source per Windows, macOS e Linux, e funziona insieme alla tua Central Station. Che tu abbia treni Märklin, Trix o DCC, puoi guidarli tu stesso o lasciarli circolare da soli.

<img src="../../assets/languages/main_it.png?raw=true" alt="La finestra principale di TrainControl in italiano: a sinistra le locomotive assegnate alle lettere della tastiera, a destra velocità, immagine e funzioni della locomotiva scelta" width="792">

## Che cosa puoi fare

* **Guidare con la tastiera.** Ogni locomotiva ha la sua lettera: basta premerla per prenderne i comandi. Una pagina contiene 26 locomotive e puoi avere fino a 50 pagine.
* **Usare i dati della Central Station.** Le locomotive, le loro immagini e lo schema dei binari vengono importati automaticamente.
* **Comandare tutto dallo schema dei binari.** Fai clic su uno scambio, un segnale o un itinerario per azionarlo. I sensori s88 mostrano quali binari sono occupati.
* **Creare itinerari.** Azionano scambi e segnali, comandano le locomotive e possono essere attivati da un sensore.
* **Lasciar circolare i treni da soli.** Indichi sullo schema dove sono le stazioni e quali treni vi si trovano. TrainControl cerca i percorsi e aziona gli scambi. Nel programma si chiama `Autonomia`.

## Che cosa ti serve

* Una Märklin Central Station 2, 3 o 3 Plus. Per importare lo schema dei binari da una Central Station 3 serve la versione 2.5.0 del suo software, o una più recente.
* Un computer sulla stessa rete, via cavo o Wi-Fi.
* Java 8 o più recente. Consigliamo Java 21.
* Per la circolazione automatica, anche sensori s88 e scambi digitali.

## Scaricare il programma

1. Installa Java, per esempio [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), che è gratuito. Scegli il `JRE` per il tuo sistema: il file `.msi` su Windows, il file `.pkg` su Mac. Lascia le opzioni proposte dal programma di installazione.
2. Scarica [l’ultima versione di `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) e metti il file in una cartella tutta sua. TrainControl salva lì anche i suoi dati.

## Primi passi

1. **Controlla che i binari siano liberi.** All’avvio TrainControl dà corrente ai binari. Puoi cambiare questa impostazione in `Preferenze` > `Avvio`.
2. **Avvia il programma.** Fai doppio clic su `TrainControl.jar`. Se il firewall di Windows lo chiede, consenti a Java l’accesso alle reti private. TrainControl resta davanti alle altre finestre. Puoi cambiare questa impostazione in `Preferenze` > `Finestra sempre in primo piano`.
3. **Collegati.** Premi `Rilevamento automatico` oppure inserisci tu l’indirizzo IP della Central Station. Ti consigliamo di impostare un indirizzo IP fisso sulla Central Station. Altrimenti il router può assegnargliene uno nuovo. In quel caso TrainControl chiede di nuovo l’indirizzo all’avvio e ogni volta devi premere `Rilevamento automatico`.
4. **Attiva il broadcast CAN sulla Central Station.** Senza questa impostazione TrainControl non si accorge di ciò che cambia sul plastico. La [guida in inglese](../../Readme.md#download-and-run-traincontrol) la mostra con le immagini. Poi riavvia TrainControl.
5. **Fai partire una locomotiva.** Premi **W**, poi **Ctrl+A**, e scegli una locomotiva che si trova sul binario. Le frecce su e giù cambiano la velocità, quelle a sinistra e a destra il senso di marcia. La barra spaziatrice ferma subito la locomotiva ed **Esc** toglie corrente ai binari. **Alt+G** la ridà.
6. **Assegna le altre locomotive.** All’inizio solo una locomotiva ha un tasto, **Q**. Per ciascuna delle altre fai clic su un tasto libero nella finestra e scegli la locomotiva.

TrainControl usa la lingua del tuo computer.

## Per saperne di più

Le guide complete sono disponibili solo in inglese:

* [Tutte le funzioni](../../Readme.md#overview)
* [La circolazione automatica, passo per passo](../../Automation.md)
* [Tutte le scorciatoie da tastiera](../keyboard.md)
* [Se qualcosa non funziona](../../Readme.md#troubleshooting)
