# TrainControl pour les Märklin Central Station 2 et 3

[English](../../Readme.md)

TrainControl vous permet de piloter votre réseau miniature depuis votre ordinateur. Ce logiciel libre et gratuit fonctionne sous Windows, macOS et Linux, avec votre Central Station. En Märklin, en Trix ou en DCC, vous conduisez vous-même vos trains ou vous les laissez rouler tout seuls.

<img src="../../assets/languages/main_fr.png?raw=true" alt="La fenêtre principale de TrainControl en français : à gauche, les locomotives affectées aux lettres du clavier ; à droite, la vitesse, l’image et les fonctions de la locomotive choisie" width="792">

## Ce que vous pouvez faire

* **Conduire au clavier.** Chaque locomotive a sa lettre : appuyez dessus pour en prendre les commandes. Une page contient 26 locomotives, et vous pouvez avoir jusqu’à 50 pages.
* **Reprendre les données de votre Central Station.** Les locomotives, leurs images et le plan de voies sont importés automatiquement.
* **Tout commander sur le plan de voies.** Cliquez sur un aiguillage, un signal ou un itinéraire pour l’actionner. Les capteurs s88 montrent les voies occupées.
* **Créer des itinéraires.** Ils positionnent les aiguillages et les signaux, commandent des locomotives et peuvent être déclenchés par un capteur.
* **Laisser les trains rouler tout seuls.** Vous indiquez sur le plan où sont les gares et quels trains s’y trouvent. TrainControl cherche les parcours et manœuvre les aiguillages. Le programme appelle cela `Autonomie`.

## Ce qu’il vous faut

* Une Märklin Central Station 2, 3 ou 3 Plus. Pour importer le plan de voies d’une Central Station 3, il faut la version 2.5.0 de son logiciel ou une version plus récente.
* Un ordinateur sur le même réseau informatique, par câble ou en Wi-Fi.
* Java 8 ou plus récent. Nous conseillons Java 21.
* Pour la conduite automatique, des capteurs s88 et des aiguillages numériques.

## Télécharger

1. Installez Java, par exemple [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), qui est gratuit. Prenez le `JRE` pour votre système : le fichier `.msi` sous Windows, le fichier `.pkg` sur Mac. Gardez les options proposées par l’installateur.
2. Téléchargez [la dernière version de `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) et placez le fichier dans un dossier à part. TrainControl y enregistre aussi ses données.

## Premiers pas

1. **Vérifiez que les voies sont libres.** TrainControl met les voies sous tension au démarrage. Vous pourrez changer cela dans `Préférences` > `Démarrage`.
2. **Lancez le programme.** Double-cliquez sur `TrainControl.jar`. Si le pare-feu de Windows vous le demande, autorisez Java sur les réseaux privés. TrainControl reste devant les autres fenêtres. Vous pouvez changer cela dans `Préférences` > `Fenêtre toujours au premier plan`.
3. **Connectez-vous.** Cliquez sur `Détection automatique` ou saisissez l’adresse IP de la Central Station. Nous vous conseillons de donner une adresse IP fixe à la Central Station. Sinon, le routeur peut lui en attribuer une nouvelle. TrainControl vous redemande alors l’adresse au démarrage, et vous cliquez chaque fois sur `Détection automatique`.
4. **Activez la diffusion CAN (broadcast) sur la Central Station.** Sans ce réglage, TrainControl ne voit pas ce qui change sur votre réseau miniature. Le [guide en anglais](../../Readme.md#download-and-run-traincontrol) le montre en images. Redémarrez ensuite TrainControl.
5. **Roulez.** Appuyez sur **W**, puis sur **Ctrl+A**, et choisissez une locomotive posée sur la voie. Les flèches haut et bas règlent la vitesse, les flèches gauche et droite le sens de marche. La barre d’espace arrête aussitôt la locomotive, et **Échap** coupe le courant. **Alt+G** le rétablit.
6. **Affectez vos autres locomotives.** Au début, une seule locomotive a une touche, la touche **Q**. Pour chacune des autres, cliquez sur une touche libre dans la fenêtre et choisissez la locomotive.

TrainControl s’affiche dans la langue de votre ordinateur. Si vous avez un clavier français, choisissez `Préférences` > `Contrôle des locomotives` > `AZERTY`.

## Pour aller plus loin

Les guides détaillés n’existent qu’en anglais :

* [Toutes les fonctions](../../Readme.md#overview)
* [La conduite automatique, étape par étape](../../Automation.md)
* [Tous les raccourcis clavier](../keyboard.md)
* [En cas de problème](../../Readme.md#troubleshooting)
