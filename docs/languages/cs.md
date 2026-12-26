# TrainControl pro Märklin Central Station 2 a 3

[English](../../Readme.md)

S programem TrainControl ovládáte modelovou železnici z počítače. Program je zdarma, má otevřený zdrojový kód, běží ve Windows, macOS a Linuxu a spolupracuje s vaší Central Station. Ať jezdíte s vlaky Märklin, Trix nebo DCC, můžete je řídit sami, nebo je nechat jezdit automaticky.

<img src="../../assets/languages/main_cs.png?raw=true" alt="Hlavní okno programu TrainControl v češtině: vlevo lokomotivy přiřazené k písmenům na klávesnici, vpravo rychlost, obrázek a funkce vybrané lokomotivy" width="792">

## Co s ním můžete dělat

* **Řídit z klávesnice.** Každá lokomotiva má své písmeno. Stačí ho stisknout a lokomotivu ovládáte. Na jednu stránku se vejde 26 lokomotiv a stránek může být až 50.
* **Využít data z Central Station.** Lokomotivy, jejich obrázky i schéma kolejiště se načtou automaticky.
* **Ovládat vše ze schématu kolejiště.** Kliknutím přestavíte výhybku nebo návěstidlo a spustíte trasu. Snímače s88 ukazují, které koleje jsou obsazené.
* **Vytvářet trasy.** Přestavují výhybky a návěstidla, řídí lokomotivy a může je spustit i snímač.
* **Nechat vlaky jezdit samy.** Ve schématu určíte, kde jsou stanice a které vlaky v nich stojí. TrainControl najde cestu a přestaví výhybky. V programu to najdete jako `Automatický provoz`.

## Co potřebujete

* Märklin Central Station 2, 3 nebo 3 Plus. Schéma z Central Station 3 lze načíst, pokud má software verze 2.5.0 nebo novější.
* Počítač ve stejné síti, připojený kabelem nebo přes Wi-Fi.
* Javu 8 nebo novější. Doporučujeme verzi 21.
* Pro automatický provoz také snímače s88 a digitální výhybky.

## Stažení

1. Nainstalujte Javu, například [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), která je zdarma. Vyberte `JRE` pro svůj systém: soubor `.msi` pro Windows nebo soubor `.pkg` pro Mac. Výchozí volby instalátoru ponechte.
2. Stáhněte si [nejnovější soubor `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) a uložte ho do samostatné složky. TrainControl si do ní ukládá i svá data.

## První kroky

1. **Zkontrolujte, že jsou koleje volné.** TrainControl po spuštění zapne napájení kolejí. Později to můžete změnit v nabídce `Předvolby` > `Spuštění`.
2. **Spusťte program.** Dvakrát klikněte na `TrainControl.jar`. Pokud se zeptá brána firewall systému Windows, povolte Javě přístup v soukromých sítích. Okno TrainControl zůstává před ostatními okny. Můžete to vypnout v nabídce `Předvolby` > `Okno vždy navrchu`.
3. **Připojte se.** Klikněte na `Najít automaticky` nebo zadejte IP adresu Central Station sami. Doporučujeme nastavit v Central Station pevnou IP adresu. Jinak jí router může přidělit novou. TrainControl se pak při spuštění na adresu zeptá znovu a pokaždé je třeba kliknout na `Najít automaticky`.
4. **Zapněte na Central Station vysílání CAN (broadcast).** Bez tohoto nastavení se TrainControl nedozví, co se na kolejišti mění. [Anglický návod](../../Readme.md#download-and-run-traincontrol) ho ukazuje na obrázcích. Potom TrainControl spusťte znovu.
5. **Rozjeďte první lokomotivu.** Stiskněte **W**, potom **Ctrl+A** a vyberte lokomotivu, která stojí na kolejích. Šipkami nahoru a dolů měníte rychlost, šipkami doleva a doprava směr jízdy. Mezerník lokomotivu okamžitě zastaví a **Esc** vypne napájení kolejí. **Alt+G** ho znovu zapne.
6. **Přiřaďte další lokomotivy.** Na začátku má klávesu jen jedna lokomotiva, a to **Q**. Pro každou další klikněte v okně na volnou klávesu a vyberte lokomotivu.

TrainControl se zobrazí v jazyce vašeho počítače. Máte-li českou klávesnici s rozložením QWERTZ, zvolte `Předvolby` > `Ovládání lokomotiv` > `QWERTZ`.

## Další informace

Podrobné návody jsou jen v angličtině:

* [Přehled všech funkcí](../../Readme.md#overview)
* [Automatický provoz krok za krokem](../../Automation.md)
* [Všechny klávesové zkratky](../keyboard.md)
* [Když něco nefunguje](../../Readme.md#troubleshooting)
