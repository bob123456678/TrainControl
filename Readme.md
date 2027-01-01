# TrainControl for Märklin Central Station 2 & 3

[![Latest release](https://img.shields.io/github/v/release/bob123456678/TrainControl?label=latest%20release&color=success)](https://github.com/bob123456678/TrainControl/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue)](https://www.gnu.org/licenses/gpl-3.0)
![Java 8 or 21](https://img.shields.io/badge/Java-8%20%7C%2021-orange)

**Run your Märklin (Marklin), Trix, or DCC model railroad from your computer: easily run large layouts yourself, or let your trains run fully automatically.** TrainControl is a free, open-source program for Windows, macOS, and Linux. It works together with your Central Station 2, 3, or 3 Plus. If your existing controller is taking the fun out of running your trains, consider trying TrainControl!

**[Download TrainControl](https://github.com/bob123456678/TrainControl/releases/latest)**, then follow [Getting started](#download-and-run-traincontrol).

Available in 🇬🇧 English · 🇩🇪 [Deutsch](docs/languages/de.md) · 🇩🇰 [Dansk](docs/languages/da.md) · 🇵🇱 [Polski](docs/languages/pl.md) · 🇫🇷 [Français](docs/languages/fr.md) · 🇮🇹 [Italiano](docs/languages/it.md) · 🇪🇸 [Español](docs/languages/es.md) · 🇳🇱 [Nederlands](docs/languages/nl.md) · 🇸🇪 [Svenska](docs/languages/sv.md) · 🇨🇿 [Čeština](docs/languages/cs.md)

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

<img src="assets/main23_2.png?raw=true" alt="TrainControl main window, showing locomotive control with keyboard mappings, locomotive thumbnails, and function buttons" width="792">

<a id="features"></a>**What you can do with it**

* **Easily run large layouts yourself.** Map each locomotive to a specific letter on the keyboard so you can instantly switch between them, and maintain dozens of presets.
* **Automatically import your Central Station data.** Your locomotives, their pictures and your track diagram are ready to use.
* **Control your whole layout from one place.** Click a switch, signal or route on the track diagram to change it.
* **Fully automate your trains.** With just S88 sensors, you can set up full automation directly on the track diagram.
* **Create routes** that set switches and signals, control locomotives, and can be triggered by a sensor.
* **Keep your Central Station** as the track interface and MFX locomotive database. TrainControl is designed for layouts with many locomotives, where switching between them or triggering functions on the Central Station takes too many steps.

**On this page:** [What you need](#requirements) · [Getting started](#download-and-run-traincontrol) · [Overview](#overview) · [Command line, API and building](#command-line-api-and-building) · [Changelog](#changelog) · [Troubleshooting](#troubleshooting)

<a id="requirements"></a>

## What you need

* **Java 8 or newer**, from any vendor. We recommend Java 8. Java 21 works too, and looks sharper if Windows is set to a scale above 125%.
* **A Märklin Central Station 2, 3, or 3 Plus**, connected to your network. You can also [try TrainControl without one](#try-without-a-central-station).
* **A Windows, macOS, or Linux computer** on the same network, by cable or Wi-Fi.

**Compatibility**

| Controller | What works |
| --- | --- |
| Central Station 2 | Everything. After a start, a sensor may show an old state until it next changes. Click a wrong one to correct it |
| Central Station 3 or 3 Plus, software 2.5.0 or newer | Everything. Track diagrams are imported from the Track Boards |
| Central Station 3 with older software | Everything except importing track diagrams. You can [draw them in TrainControl](#track-diagrams) instead |
| Mobile Station 2 | Not supported. Control is theoretically possible with custom CAN hardware and code modifications |

Locomotives can be MM2, MFX or DCC, and switches and signals MM2 or DCC. Full automation also needs [S88 sensors and digital switches](#full-autonomy).

<a id="download-and-run-traincontrol"></a>

## Getting started

**1. Install Java**, if you don't have it yet. We suggest Java 8, the standard download on [java.com](https://www.java.com/download/), which is free for personal use. Keep the installer's default options, so that `.jar` files open with Java.

**2. Download [the latest `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest)** and put it in a folder of its own, such as `Documents\TrainControl`. TrainControl saves its data next to it.

**3. Start TrainControl and connect.** Make sure the track is clear, because TrainControl turns the track power on when it starts. (You can turn this off later under `Preferences` > `Startup`.) Then double-click `TrainControl.jar`. If Windows Firewall asks, allow Java on private networks.

When asked for the Central Station's IP address, press `Auto-Detect`. It finds the Central Station if your computer is on the same network. Once connected, the address is shown on the first tab, to the right of `Primary Keyboard Controls`. Write it down for the next step. If a warning says that no CAN messages have been detected, step 4 takes care of it.

We recommend that you set a fixed (static) IP address on the Central Station, and enter that one. You set it under `System` > `IP` on a Central Station 3, and under `Setup` > `IP` on a Central Station 2. Without a fixed address, your router can assign a new one. TrainControl then asks for it again when it starts, and you press `Auto-Detect` each time.

TrainControl stays in front of your other windows, such as the browser with this page. To turn this off, untick `Preferences` > `Window Always on Top`.

<a id="try-without-a-central-station"></a>**No Central Station at hand?** When asked for the address, click `Try a simulation` under it, and skip step 4. Nothing is sent to your trains or switches, so what you do shows only on the screen. The simulation ends when you close TrainControl.

**4. Enable CAN broadcasting on the Central Station.** This is required. It is how TrainControl learns about changes on the layout, such as a switch that was thrown or a sensor that was triggered.

* **Central Station 3:** tap the `System` icon at the upper left, then `IP`. Scroll down to `Settings CAN`, tap it to open it, and set `Start CAN gateway` to `broadcast`.
* **Central Station 2:** open the `Setup` tab at the upper right, then its `CAN` tab, and choose the same setting.
* **On both:** set the `Destination Address` to your network's broadcast address. This is usually the Central Station's IP address with 255 as the last number, such as `192.168.1.255`.

Then restart TrainControl.

<details>
<summary>Screenshots (Central Station 3)</summary>

Tap the **System** icon in the upper-left corner of the main screen. Then tap **IP**, toward the bottom of the page that opens.

<img src="assets/network1.png?raw=true" alt="Marklin Central Station 3 System page, where network settings are opened" width="718" height="442">

With *auto (DHCP)*, your router assigns the *IP Address*, and it can change. We recommend that you set a static one here.

In this example, the Central Station has the address 192.168.50.25. For a static address, the *IP Gateway* and *DNS Server* are your router's address, here 192.168.50.1, and the *IP Network Template* is 255.255.255.0.

<img src="assets/network3.png?raw=true" alt="Central Station 3 IP settings page, with the network mode and the boxes for the IP address, network template, gateway and DNS server" width="711" height="442">

Scroll down to **Settings CAN**, tap it to open it, and set *Start CAN gateway* to *broadcast*. Set the *Destination Address* to your network's broadcast address, here 192.168.50.255. You can ignore the warning icon.

<img src="assets/network2.png?raw=true" alt="Central Station 3 CAN settings page with broadcast enabled and the destination address set" width="710" height="442">

---

</details>

**5. Check your data.** TrainControl imports your locomotives, which can take a moment. At first, only one of them has a key, **Q**. You give the others a key in steps 6 and 7. Your track diagram is on the second tab at the left. If the Central Station has none that TrainControl can read, a small editable sample opens instead.

**6. Drive.** Press **W**, then **Control+A**, and pick a locomotive that is on your tracks. It is now mapped to **W**, and you can run it. Use the **up and down arrows** to change the speed. The **left or right arrow** changes direction, and the **spacebar** stops the locomotive at once. **Escape** turns off the track power, and **Alt+G** turns it on again.

**7. Map your other locomotives.** On the first tab at the left, click an empty key and pick a locomotive for it.

If something doesn't work, see [Troubleshooting](#troubleshooting).

**What next?**

* Open or draw your [track diagram](#track-diagrams).
* Automate your trains with [the autonomy guide](Automation.md).
* See [everything else](#overview) TrainControl can do.

TrainControl uses your computer's language. You can [choose another one](#command-line) from the command line.

<a id="overview"></a>

## Overview

The tabs at the left of the main window are pictures. From top to bottom, they are `Locomotive Control`, `Track Diagram`, `Autonomy`, `Routes`, `Signals & Switches`, `Statistics` and `Log`. Hold the mouse over one to see its name.

### Driving trains

Map each locomotive to a letter key, then press the letter to drive it. One page holds 26 locomotives. You can have up to 50 pages, for 1,300 locomotives, so you can keep a page for each era, yard or operating session. More than one computer can drive the same layout at once.

![TrainControl locomotive selector, used to assign a locomotive from the database to a keyboard button](assets/ui_sel_loc.png?raw=true)

Right-click a key for quick actions, such as saving and applying function and speed presets. With the track power off, you can also drag locomotives from one key to another.

<img src="assets/ui_right_click.png?raw=true" alt="Right-click menu on a locomotive key, with Change Locomotive... and Edit Locomotive... first, then copy and paste, function and speed presets, Set as Multi-Unit..., Cut and Clear Button" width="420" height="281">

<a id="keyboard-commands--key-mappings"></a>

### The keyboard

The most important keys:

| Key | What it does |
| --- | --- |
| A letter | Switch to its locomotive |
| Up and down arrow | Faster and slower |
| 1 to 0 | Set the speed, from stopped to full |
| Left and right arrow | Change direction |
| Alt+0, or 0 on the number pad | Turn the lights (F0) on or off |
| F1 to F24 | Turn the other functions, such as sounds, on or off |
| Shift | Slow to a gentle stop |
| Spacebar | Stop at once |
| Enter | Stop all locomotives |
| Escape | Turn off the track power |
| Alt+G | Turn on the track power |

If your keyboard is German or French, choose `QWERTZ` or `AZERTY` under `Preferences` > `Locomotive Control`.

The pictures show more shortcuts, and [the full keyboard list](docs/keyboard.md) explains all of them.

<img src="assets/keyboard.png?raw=true" alt="Diagram of TrainControl's main window keyboard mappings, showing the plain, Control and Alt keys for locomotive and function control" width="800">

<img src="assets/keyboard_editor.png?raw=true" alt="Diagram of the keyboard shortcuts in the track and autonomy editors" width="800">

### Your locomotives

Right-click a locomotive's key, name or picture and choose `Edit Locomotive...`. One window has everything: its name, address, picture and function icons, your notes, and similar ones in your collection. Your changes stay in TrainControl and don't alter the Central Station.

<img src="assets/locomotive_settings.png?raw=true" alt="The Locomotive Settings window on its Basic Settings tab, with the name, decoder type, address, preset speed and picture of a locomotive, and a gray label saying the picture is a Local File" width="400" height="281">

On the `Functions` tab, tick `Preset` for the functions that `Apply Saved Function Preset` should turn on together.

<img src="assets/locomotive_functions.png?raw=true" alt="Locomotive Settings on its Functions tab: each function's icon, behavior, preset and a test button, with the Clear Preset arrow in the Preset heading" width="479">

On the `Multi-Unit` tab, you can link locomotives so that they run as one, which can be simpler than on the Central Station.

<img src="assets/multiunit.png?raw=true" alt="Configuring a Marklin multi-unit in TrainControl by linking two DSB railcars, ER 2035 and MF 5028, into one unit" width="503">

Also:

* `Locomotives` > `Sync Database w/ Central Station` lists each locomotive whose name or address changed there, and you choose which changes to import.
* A warning triangle next to `Address` means that another locomotive uses it too. Click it to see which.
* You can't edit a locomotive while autonomy is running, or while it is moving with the power on.
* The `Locomotives` menu can also turn off all functions, turn on all lights, and copy your locomotives to another computer (`Export to CSV...` and `Import from CSV...`).
* To change one function, right-click its button. With the track power off, point at the large picture to see a wrench, which opens the locomotive's menu.

### Track diagrams

The track diagram shows the live state of your layout. Click a switch, signal, light, uncoupler or route to operate it. S88 sensors show when they are occupied. You can open pages in as many windows as you like, and they reopen where you left them.

<img src="assets/layout23.png?raw=true" alt="Interactive track diagram in TrainControl, with clickable switches, signals, and S88 feedback indicators" width="792">

You can also draw your own. Press `Edit` under the diagram. If the diagram comes from your Central Station, first choose `Layouts` > `Download Central Station Layout Files...` to get an editable copy.

<img src="assets/editor.png?raw=true" alt="TrainControl's built-in track diagram editor, used to draw and edit a model railway layout" width="746">

<details>
<summary>More about track diagrams, copies and the CS3</summary>

**Drawing a new one.** Choose `Layouts` > `Create New Layout...` and pick a folder. The new layout starts with a small sample that you can change or delete. In the editor, the icons under `Page` add, duplicate, rename, delete and move pages, and the `Tools` menu has the rest, such as `Sort Pages by Name`.

**Copying the one on your Central Station.** Choose `Layouts` > `Download Central Station Layout Files...`. TrainControl saves the copy in a folder you choose and uses it from then on. If you have a layout of your own open, choose `Switch to Central Station Layout` first.

**Opening one you already have.** Choose `Layouts` > `Open Layout...` and pick the folder with the layout files. There is an example in the `cs2_sample_layout` folder of this project. If you change the files outside TrainControl, choose `Locomotives` > `Sync Database w/ Central Station` to read them again.

**With a CS3.** TrainControl uses the CS2 layout format. From software 2.5.0, the CS3 exports its Track Boards in that format, and TrainControl imports them automatically. Native CS3 layouts are not supported.

* Where tracks cross each other, you may need to use a double slip switch or a Y-switch from the "manual" menu on the CS3 for them to look right.
* You may also need to change some straight tracks, as the CS3 sometimes exports them incorrectly.
* TrainControl also reads from the CS3 which sensors are occupied when it connects, including those on a Link S88.

---

</details>

### Full autonomy

TrainControl can run your trains fully automatically, which it calls autonomy. With just S88 sensors, you can set it up directly on the track diagram: turn the sensors where trains should stop into stations, and place your trains. TrainControl works out how the track connects, sets the switches, and follows each train from sensor to sensor. The setup is checked before it runs, and clicking a problem takes you to its square.

Each station needs at least one S88 sensor, and the switches must be digital. Signals are optional. A reliable network connection is important, so use a cable or 5 GHz Wi-Fi.

**Start here:** [the autonomy guide](Automation.md), step by step and with examples.

<img src="assets/autonomy_editor3.png?raw=true" alt="The autonomy editor: the track diagram with its stations named, a list of things to look at below it, and tools and settings on the right" width="800">

While trains run, the diagram shows each train's route, the track it is holding, and where every train is standing. TrainControl remembers this when you close it.

<img src="assets/autonomy3.png?raw=true" alt="A train running under autonomy on the track diagram: its route ahead in blue, the track it has passed and still holds in dark gray, and a second train standing at its station" width="522">

Trains can choose where to go, or you can send one yourself: right-click it and pick a station.

<img src="assets/easyauto3.png?raw=true" alt="Right-clicking the train BR 103 137-6 at Bramley on the track diagram, with Ashby and Carlton offered under Send BR 103 137-6 To" width="432">

Right-click a station and choose `Station Settings...` to choose what trains may do there: stop, pass through, turn around or park. The `Presets` cover the usual kinds of station.

<img src="assets/station_menu.png?raw=true" alt="Right-clicking the station Ashby on the track diagram, with Station Settings... right under its name in the menu" width="507" height="204">

<img src="assets/station_settings.png?raw=true" alt="The Station Settings window for a station called Bramley, with its name, what trains may do there, which sides trains may arrive from, side by side, and a picture of the station" width="731">

If a train stays where it is, stop autonomy and use `Why Not Moving?` in the autonomy editor. It shows where the train can go, and what keeps it from the other stations.

<img src="assets/automation/08-why-not-moving.png?raw=true" alt="Why Not Moving? on BR 218 at Bramley: it can go to Ashby and Carlton, both marked green with the routes to them drawn in yellow, while Thornbury, where ICE 3 is standing, is marked gray" width="800">

You can record what your trains do as a timetable and play it back, or give each train a home station and send them all back with one button.

<img src="assets/timetable3.png?raw=true" alt="The timetable in TrainControl: a captured sequence of journeys, played back in order" width="528">

In an emergency, press `Escape` to turn off the track power. `Force End Autonomy...` in the `Autonomy` menu stops every train, turns the power off and ends the run. It records each moving train at the station it was heading to, so check where your trains really are before you start again.

<details>
<summary>More you can set</summary>

* How important a station is, the longest train it takes, which trains may stop there, and from which side they may arrive
* A signal that turns red while a train is standing at a station, and green when it leaves
* Several stations at once
* The length of your track and trains, how fast each train runs, and how long it may stay idle
* How trains pick their route, such as over the shortest track or past the fewest stations
* Several setups for one layout, each with its own name
* Whether the diagram shows the names of stations that autonomy never sends a train to

If you set up autonomy in version 2.8.2 or older, you can import its [configuration file](AutomationAPI.md#autonomy-in-v282-and-older) from the `Autonomy` menu.

</details>

### Routes

A route runs several commands with one click. It can set switches and signals, change a locomotive's speed, functions and direction, and run other routes. You start it from the `Routes` tab or the track diagram.

A route can also be triggered by an S88 sensor, for example to guide an arriving train to a free track or to make an emergency stop. Conditions, combined with AND and OR, decide whether it runs.

Note that `Locomotive Stop & Reverse Direction` stops the locomotive and turns it around. To keep it moving, add a `Locomotive Speed` step after it.

<img src="assets/ui_route3.png?raw=true" alt="TrainControl's route editor: each command a row of dropdowns, and its conditions in outlined groups, each with its rule written on its outline" width="752">

### Switches and signals by address

The `Signals & Switches` tab has a key for each of the 2,048 digital addresses, on 16 tabs of 128. This is useful for testing. Click the red or green half of a key to send that color, even if it is already lit.

<img src="assets/ui_keyboard.png?raw=true" alt="Accessory keyboard in TrainControl, with a red and a green half on the key of each address" width="792">

### Statistics

See how long each locomotive has run, and how much your trains ran each day.

<img src="assets/stats23.png?raw=true" alt="Locomotive usage statistics in TrainControl, listing how long each locomotive has run in total and today, and when it first and last ran" width="792">

### Updates and backups

**Updating.** When there is a new version, the `Help` menu shows a "*" and the item `Download Update`, which downloads and installs it for you. You can also replace `TrainControl.jar` with the new file yourself. Make a backup first.

**Making a backup.** Choose `File` > `Back Up TrainControl Data...`. This saves one zip file in the `tc_backup` folder, next to TrainControl, with your locomotives and their pictures, letter keys, routes, track diagrams and autonomy setups. If your track diagram is on the Central Station, TrainControl offers to add a copy of it. With a CS3, this copy also has the Central Station's own locomotives, routes and accessories. TrainControl does not put this copy back when you restore the backup.

**Going back to a backup, or moving to another computer.** Choose `File` > `Restore from Backup...` and pick the zip file. TrainControl shows what will be replaced, saves what you have now as a backup whose name ends in `before-restore`, restores the backup, and closes. Start it again to go on. To undo the restore, restore the `before-restore` file. Your choices in the `Preferences` menu are not in the backup, so set them again on another computer.

### Other features

* The lower right of the main window shows how quickly the Central Station answers.
* The `Log` tab lists what happened. You can search it, and show only information, warnings or errors.
* `Preferences` > `Hide Hover Tooltips` hides the tips and shortcut keys in menus.

## What's new in 3.1

**Visual autonomy editing is now both more powerful and easier to use.** Version 3.0 replaced configuration files with an editor on your own track diagram, where you see and change stations, directions and trains in place. Version 3.1 builds on it:

* **One window for each station.** `Station Settings` has everything in one place, with presets for the usual kinds of station. Its picture shows the station and its tracks, and you click them to change the directions.
* **Faster editing.** Drag trains between stations, change several stations at once with `Mass Edit...`, and use keyboard shortcuts for the most common steps.
* **Finer control.** Choose which trains may stop at a station, even separately for each side they arrive from.
* **Clear answers.** `Why Not Moving?` lists every station a train could go to, and what keeps it from getting there.

Version 3.1 also connects to a Central Station 3 over TCP, so the diagram shows every sensor's current state from the start. All settings of a locomotive are in one window too, and TrainControl looks sharp on scaled displays with Java 21. It is now also in Swedish and Czech.

The [full changelog](Changelog.md) lists everything, version by version.

## Command line, API and building

### Command line

In the folder with `TrainControl.jar`, run:

```
java -jar TrainControl.jar [CS2_IP_address [debug [simulate]]]
```

| Command | What it does |
| --- | --- |
| `java -jar TrainControl.jar` | Asks for the IP address the first time, as a double-click does |
| `java -jar TrainControl.jar 192.168.50.10` | Connects to the Central Station at 192.168.50.10 |
| `java -jar TrainControl.jar 192.168.50.10 debug` | The same, with extra error logging |
| `java -jar TrainControl.jar 0 debug simulate` | Runs without a Central Station ([how to try autonomy this way](Automation.md#trying-it-out-without-a-central-station)) |

**Language.** TrainControl uses your computer's language. To choose another, set its codes before `-jar`. For German:

```
java -Duser.language=de -Duser.country=DE -jar TrainControl.jar
```

| Language | `user.language` | `user.country` |
| --- | --- | --- |
| English | en | US |
| German | de | DE |
| Danish | da | DK |
| French | fr | FR |
| Polish | pl | PL |
| Italian | it | IT |
| Spanish | es | ES |
| Dutch | nl | NL |
| Swedish | sv | SE |
| Czech | cs | CZ |

### Restoring a backup manually

Close TrainControl, unzip the backup next to `TrainControl.jar`, and start TrainControl again. `LocDB.data` and `UIState.data` go next to `TrainControl.jar`. The layout folder can go anywhere, and you select it with `Layouts` > `Open Layout...`.

### Java and Python API

TrainControl implements the Marklin CAN protocol, so you can control the whole layout from your own Java programs ([see the API](AutomationAPI.md)) or [Python (Jython) scripts](src/org/traincontrol/examples/traincontrol_python_example.py).

### Building from source

Requires JDK 8 and the following libraries:

* org.json (json-20260814.jar)
* com.formdev.flatlaf.FlatLightLaf (flatlaf-3.7.2.jar)
* jcommander-1.69.jar, testng-6.14.3.jar (for unit tests only)

```ant -f /path/to/project/ -Dnb.internal.action.name=rebuild clean jar```

## Support TrainControl

TrainControl is free, with no ads or locked features. I develop it in my spare time, so if you enjoy using it, please consider buying me a coffee.

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

## License & Contact

TrainControl was created and is maintained by Adam Oest.

Feedback and suggestions are welcome at [traincontrol@adamoest.com](mailto:traincontrol@adamoest.com).

This is free software released under the GNU General Public License v3.

No copyright claim is made to any Central Station icons rendered during the use of this program.

Tab icons provided by Freepik.

## Changelog

The two latest versions in short. The [full changelog](Changelog.md) lists every change, and all earlier versions.

* v3.1.9 [01/01/2027]
    - New Features
        - The `Autonomy` tab of `Locomotive Settings` shows which way a train faces and where it stands. You can turn it with `Change Direction`, or choose another station under `Location`.
        - `Skip Missed Sensors` is now on by default. To turn it off, for example if your sensors sometimes trip by mistake, untick it under `Preferences` > `Autonomy`.
        - If a sensor is tripped while the track power is off, for example when you put a wagon back on the track, autonomy now stops gracefully.
        - On a CS3, TrainControl asks for the state of a route's sensors before and after each trip, and connects over TCP by itself later if the first try fails.
        - Locomotive pictures appear at once from the second start on.
        - You can try TrainControl in a simulation, without a Central Station.
    - Bug Fixes (mainly these)
        - Saving: your changes are kept when Windows shuts down with TrainControl open, or when TrainControl is ended in the middle of a save.
        - Autonomy: trains you drive by hand now also stop when you answer Yes to stopping every train, and `Why Not Moving?` says when a train is only paused.
        - Central Station: commands given while a CS3 is still starting up are no longer lost.
        - Track diagram editor: a piece you cut can still be pasted after you delete or edit another square.
* v3.1.8 [12/26/2026]
    - New Features
        - TrainControl is now available in Czech.
        - You can rearrange the pages of the locomotive keyboard: right-click a page's name and choose `Move Page Left` or `Move Page Right`, or drag its tab if you show the pages as tabs.
        - With `Skip Missed Sensors`, a train carries on when one sensor misses it and a later one sees it. It was off by default, and is on since v3.1.9.
        - Messages are shorter and clearer in every language, and some options have clearer names. For example, `Whitelist` is now `Only`.
        - On an s88 double curve, only the curve with the sensor contact is now a station. If a train was placed on the other curve, place it again before you start autonomy.
    - Bug Fixes (more than 100, mainly these)
        - Autonomy: the track under a standing train's last cars is kept clear in more situations, and routes that would move a switch under a train's own cars are no longer offered.
        - Central Station: trains no longer set off too soon, or into an occupied station, when the connection to a CS3 drops. Routes from a CS3 no longer leave out the switch at address 1.
        - Timetable: a train no longer loses its place, its home or its entries when an error ends its trip, and captured journeys get the right delay.
        - Track diagram editor: stations keep their names, settings and trains when you cut, paste, rotate or undo.
        - Locomotive keyboard: a locomotive you cut stays available until you paste it, and keys show the right pictures.

## Troubleshooting

### Starting TrainControl

#### Double-clicking the file does nothing, or opens WinRAR or 7-Zip

`.jar` files are not associated with Java. Any of these fixes it:

* Run the Java installer again with `Associate .jar` selected.
* Right-click `TrainControl.jar`, choose `Open with`, and pick Java. It can be listed as `OpenJDK Platform binary`.
* [Start it from the command line](#command-line).

#### `TrainControl is already running`

Close the other TrainControl window. If there is none, end the Java process or restart your computer.

#### Part of the main window is off the screen

Choose a lower scale in Windows, under `Settings` > `System` > `Display`. A Full HD screen (1920 x 1080) holds the main window at up to 150%.

### Connecting to the Central Station

#### `No response from ...`, or `Auto-Detect` finds nothing

* Check that the Central Station has finished starting.
* Make sure that both are on the same network. Guest Wi-Fi networks are usually isolated.
* Enter the address yourself. Your router's list of connected devices shows it.
* If it worked before, your router may have assigned a new address. Press `OK`, then press `Auto-Detect` or enter the new address. To prevent this, set a fixed address on the Central Station, as in [step 3](#getting-started).

#### A warning says that no CAN messages have been detected

TrainControl received nothing from the Central Station for 15 seconds.

* Check that broadcasting is on and that its `Destination Address` is right, as in [step 4](#getting-started).
* Check that a firewall isn't blocking the messages (see below).
* Restart TrainControl after any change.

#### The firewall blocks TrainControl

* **Windows:** open `Allow an app through Windows Firewall`, press `Change settings`, and tick `Private` for Java or `OpenJDK Platform binary`. If that isn't enough, Windows may treat your home network as a public one. Open `Settings` > `Network & internet`, choose your connection and its properties, and set the network to private.
* **Other firewalls:** allow Java, or the ports TrainControl uses. It receives on UDP port 15730, sends to the Central Station on port 15731 (UDP, and TCP with a CS3), and reads its data over HTTP (port 80).

### Your data and trains

#### A locomotive does not move

* Turn on the track power: press `ON` at the upper right, or Alt+G.
* Check that the right locomotive is shown at the right of the window. If not, press its letter.
* Try to drive it from the Central Station. If it does not move there either, check its address and the track.

#### A small sample opens instead of my track diagram

Your Central Station has no track diagram that TrainControl can read. This is normal with CS3 software older than 2.5.0.

* Update the CS3, make a Track Board on it, and choose `Layouts` > `Switch to Central Station Layout`.
* Or [draw your layout in TrainControl](#track-diagrams).

#### Some of my locomotives are missing

* **Not on a key:** only one locomotive is mapped at first. Map the others as in [step 7](#getting-started).
* **Not in the list:** check that the Central Station has it, then choose `Locomotives` > `Sync Database w/ Central Station`. You can also add it yourself with `Locomotives` > `Add Locomotive...`.
* **Two with the same name:** TrainControl imports only one. Rename the other on the Central Station and sync again. The `Log` tab says which one was left out.

#### Trains do not move in autonomy

See [When trains will not move](Automation.md#when-trains-will-not-move) in the autonomy guide.

### Still stuck?

Write to [traincontrol@adamoest.com](mailto:traincontrol@adamoest.com), and attach the log (`File` > `Export Log...`).
