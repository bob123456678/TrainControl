# TrainControl for Märklin Central Station 2 & 3

[![Latest release](https://img.shields.io/github/v/release/bob123456678/TrainControl?label=latest%20release&color=success)](https://github.com/bob123456678/TrainControl/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue)](https://www.gnu.org/licenses/gpl-3.0)
![Java 8 or 21](https://img.shields.io/badge/Java-8%20%7C%2021-orange)

**Run your Märklin (Marklin), Trix, or DCC model railroad from your computer: easily run large layouts yourself, or let your trains run fully automatically.** TrainControl is a free, open-source program for Windows, macOS, and Linux. It works together with your Central Station 2, 3, or 3 Plus. If your existing controller is taking the fun out of running your trains, consider trying TrainControl!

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

* **Java 8 or newer**, from any vendor. Java 21 is recommended, and also looks sharp on displays scaled above 100%.
* **A Märklin Central Station 2, 3, or 3 Plus**, connected to your network.
* **A Windows, macOS, or Linux computer** on the same network, by cable or Wi-Fi.

**Compatibility**

| Controller | What works |
| --- | --- |
| Central Station 2 | Everything |
| Central Station 3 or 3 Plus, software 2.5.0 or newer | Everything. Track diagrams are imported from the Track Boards |
| Central Station 3 with older software | Everything except importing track diagrams. You can [draw them in TrainControl](#track-diagrams) instead |
| Mobile Station 2 | Not supported. Control is theoretically possible with custom CAN hardware and code modifications |

Locomotives can be MM2, MFX or DCC, and switches and signals MM2 or DCC. Full automation also needs [S88 sensors and digital switches](#full-autonomy).

<a id="download-and-run-traincontrol"></a>

## Getting started

**1. Install Java**, if you don't have it yet. We suggest the free [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21). Keep the installer's default options, so that `.jar` files open with Java.

**2. Download [the latest `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest)** and put it in a folder of its own, such as `Documents\TrainControl`. TrainControl saves its data next to it.

**3. Start TrainControl and connect.** Make sure the track is clear, because TrainControl turns the track power on when it starts. (You can turn this off later under `Preferences` > `Startup`.) Then run `TrainControl.jar`. If Windows Firewall asks, allow Java on private networks.

When asked for the Central Station's IP address, press `Auto-Detect`. It finds the Central Station if your computer is on the same network. Once connected, the address is shown on the first tab, to the right of `Primary Keyboard Controls`. Write it down for the next step. If a warning says that no CAN messages have been detected, step 4 takes care of it.

You can also enter the address yourself. A Central Station 3 shows it under `System` > `IP`, and a Central Station 2 under `Setup` > `IP`.

**4. Enable CAN broadcasting on the Central Station.** This is required. It is how TrainControl learns about changes on the layout, such as a switch that was thrown or a sensor that was triggered.

* **Central Station 3:** tap the `System` icon at the upper left, then `IP`. Scroll down to `Settings CAN` and choose `broadcast`.
* **Central Station 2:** open the `Setup` tab at the upper right, then its `CAN` tab, and choose the same setting.
* **On both:** set the `Destination Address` to your network's broadcast address. This is usually the Central Station's IP address with 255 as the last number, such as `192.168.1.255`.

Then restart TrainControl.

<details>
<summary>Screenshots (Central Station 3)</summary>

Tap the **System** icon in the upper-left corner of the main screen. Then tap **IP**, toward the bottom of the page that opens.

<img src="assets/network1.png?raw=true" alt="Marklin Central Station 3 System page, where network settings are opened" width="718" height="442">

With *auto (DHCP)*, your router assigns the *IP Address*. You can also set a static one here.

In this example, the Central Station has the address 192.168.50.25. For a static address, the *IP Gateway* and *DNS Server* are your router's address, here 192.168.50.1, and the *IP Network Template* is 255.255.255.0.

<img src="assets/network3.png?raw=true" alt="Central Station 3 IP settings page, with the network mode and the boxes for the IP address, network template, gateway and DNS server" width="711" height="442">

Scroll down to **Settings CAN** and choose *broadcast* from the list. Set the *Destination Address* to your network's broadcast address, here 192.168.50.255. You can ignore the warning icon.

<img src="assets/network2.png?raw=true" alt="Central Station 3 CAN settings page with broadcast enabled and the destination address set" width="710" height="442">

---

</details>

**5. Check your data.** TrainControl imports your locomotives, which can take a moment. Your track diagram is on the second tab at the left. If the Central Station has none that TrainControl can read, a small editable sample opens instead.

**6. Drive.** Press **W**, then **Control+A**, and pick a locomotive that is on your tracks. It is now mapped to **W**, and you can run it. Use the **up and down arrows** to change the speed. The **left or right arrow** changes direction, and the **spacebar** stops the locomotive at once. **Escape** turns off the track power.

**7. Map your other locomotives.** Click an empty key in the window and pick a locomotive for it.

If something doesn't work, see [Troubleshooting](#troubleshooting).

**What next?**

* Open or draw your [track diagram](#track-diagrams).
* Automate your trains with [the autonomy guide](Automation.md).
* See [everything else](#overview) TrainControl can do.

TrainControl uses your computer's language. You can [choose another one](#command-line) from the command line.

<a id="overview"></a>

## Overview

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
| F1 to F24 | Toggle the locomotive's functions, such as lights and sounds |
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
* To change one function, right-click its button. With the track power off, the wrench on the large picture opens the locomotive's menu.

### Track diagrams

The track diagram shows the live state of your layout. Click a switch, signal, light, uncoupler or route to operate it. S88 sensors show when they are occupied. You can open pages in as many windows as you like, and they reopen where you left them.

<img src="assets/layout23.png?raw=true" alt="Interactive track diagram in TrainControl, with clickable switches, signals, and S88 feedback indicators" width="792">

You can also draw your own. Press `Edit` under the diagram. If the diagram comes from your Central Station, first choose `Layouts` > `Download Central Station Layout Files...` to get an editable copy.

<img src="assets/editor.png?raw=true" alt="TrainControl's built-in track diagram editor, used to draw and edit a model railway layout" width="746">

<details>
<summary>More about track diagrams, copies and the CS3</summary>

**Drawing a new one.** Choose `Layouts` > `Create New Layout...` and pick a folder. The new layout starts with a small sample that you can change or delete. In the editor, the icons under `Page` add, duplicate, rename, delete and move pages, and the `Tools` menu has the rest, such as `Sort Pages by Name`.

**Copying the one on your Central Station.** Choose `Layouts` > `Switch to Central Station Layout`, then `Download Central Station Layout Files...`. TrainControl saves the copy in a folder you choose and uses it from then on.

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

If a train stays where it is, `Why Not Moving?` in the autonomy editor shows where it can go, and what keeps it from the other stations.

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

<img src="assets/stats23.png?raw=true" alt="Locomotive usage statistics in TrainControl, showing runtime per locomotive over the past 30 days" width="792">

### Updates and backups

**Updating.** When there is a new version, the `Help` menu shows a "*" and the item `Download Update`, which downloads and installs it for you. You can also replace `TrainControl.jar` with the new file yourself. Make a backup first.

**Making a backup.** Choose `File` > `Back Up TrainControl Data...`. This saves one zip file in the `tc_backup` folder, next to TrainControl, with your locomotives and their pictures, letter keys, routes, track diagrams and autonomy setups. If your track diagram is on the Central Station, TrainControl offers to download it first, so that it is included. With a CS3, the Central Station's own locomotives, routes and accessories are saved too.

**Going back to a backup, or moving to another computer.** Choose `File` > `Restore from Backup...` and pick the zip file. TrainControl shows what will be replaced, saves what you have now as a backup whose name ends in `before-restore`, restores the backup, and closes. Start it again to go on. To undo the restore, restore the `before-restore` file.

### Other features

* The lower right of the main window shows how quickly the Central Station answers.
* The `Log` tab lists what happened. You can search it, and show only information, warnings or errors.
* `Preferences` > `Hide Hover Tooltips` hides tooltips and the shortcut keys in menus.

## What's new in 3.1

**Visual autonomy editing is now both more powerful and easier to use.** Version 3.0 replaced configuration files with an editor on your own track diagram, where you see and change stations, directions and trains in place. Version 3.1 builds on it:

* **One window for each station.** `Station Settings` has everything in one place, with presets for the usual kinds of station. Its picture shows the station and its tracks, and you click them to change the directions.
* **Faster editing.** Drag trains between stations, change several stations at once with `Mass Edit...`, and use keyboard shortcuts for the most common steps.
* **Finer control.** Choose which trains may stop at a station, even separately for each side they arrive from.
* **Clear answers.** `Why Not Moving?` lists every station a train could go to, and what keeps it from getting there.

Version 3.1 also connects to a Central Station 3 over TCP, so the diagram shows every sensor's current state from the start. All settings of a locomotive are in one window too, and TrainControl looks sharp on scaled displays with Java 21. It is now also in Swedish and Czech.

The [changelog](#changelog) lists everything, version by version.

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

**Firewall.** TrainControl receives on UDP port 15730, sends to the Central Station on port 15731 (UDP, and TCP with a CS3), and reads its data over HTTP (port 80).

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

The two latest versions:

* v3.1.8
    - New Features
        - Autonomy
            - Tick `Skip Missed Sensors` under `Preferences` > `Autonomy` to let a train carry on when one sensor misses it and a later one on its route sees it.  A stray trip of a later sensor counts too, so it is off by default.
            - On an s88 double curve, only the curve with the sensor contact is now a station.  Trains pass along the other curve without stopping.
            - A train placed on that other curve must be placed again before autonomy can start, and a timetable stops at an entry that starts or ends there.  Other settings saved for that curve are removed the next time you save.
            - The arrows showing where trains may arrive are now all one size and clear of the rails and station names.  `Station Arrivals` in the autonomy editor shows them only where a way in is closed.
            - Ctrl+H over a station in the autonomy editor opens `Home locomotive` in its `Station Settings`.  Choose `Another Locomotive...` there to search all your locomotives.
        - Interface
            - You can rearrange the pages of the locomotive keyboard: drag a page's tab, or right-click it and choose `Move Page Left` or `Move Page Right`.
            - Messages are shorter and clearer in every language.  Some options have new names: `Blacklist` and `Whitelist` are now `All except` and `Only`, `Unavailable while` is now `Closed while occupied`, and `Path Debugging` is now `Check Paths`.
            - TrainControl is now available in Czech.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where another train could be sent into a standing train's cars after that train had changed direction, moved on to its next station or been placed by hand in autonomy.
            - Fixed a bug where the track under a train's last cars was not kept clear when the train was almost as long as its loop, its length was raised after it arrived, or a configuration was loaded or unloaded while it was moving in autonomy.
            - Fixed a bug where a switch could be moved under a train's own cars when the train left a station after turning around, or on a route that loops back over that switch, in autonomy.  Such routes are no longer offered.
            - Fixed a bug where a train kept driving, or never set off, and its track stayed reserved when TrainControl ran into an error during a trip in autonomy.
            - Fixed a bug where a paused train was set going again when you pressed `Cancel` in the autonomy editor, or deleted or moved a square in the track diagram editor.
            - Fixed a bug where changes to the settings and the timetable on the Auto tab were undone when you deleted or moved a square in the track diagram editor.
            - Fixed a bug where a train lost its place, its home and its timetable entries when an error ended its trip during `Execute Timetable`.
            - Fixed a bug where a guard signal was green in front of a standing train when another train had set it, or had just left, in autonomy.
            - Fixed a bug where a train could leave before a switch was set when that switch had been thrown the other way just before in autonomy with `Path Integrity Validation` on.
            - Fixed a bug where TrainControl forgot from which side a standing train had arrived when the train before it reached its destination with `Atomic Routes` off in autonomy.
            - Fixed a bug where a captured journey got a delay of days or years when you captured it after `Restart Timetable`, or after loading a timetable from an earlier session, on the `Timetable` tab.
            - Fixed a bug where saved autonomy changes could be lost when you opened the autonomy editor right after closing the track diagram editor.
            - Fixed a bug where shortcuts such as Ctrl+V and Delete used the wrong square when you had scrolled without moving the mouse in the autonomy editor or the track diagram editor.
            - Fixed a bug where a page made with `Combine Linked Pages` could be put back into autonomy when you clicked a finding or closed the window before the page had opened in the autonomy editor.
            - Fixed a bug where clicks on sensors stopped working when you closed the question about where a train's tail is, or moved the train, on the track diagram.
            - Fixed a bug where your answer to where a train's tail is was lost when you renamed a station while the question was open on the track diagram.
            - Fixed a bug where a train you had cut was forgotten when you pressed Ctrl+X again, or Delete, over an empty station on the track diagram.
            - Fixed a bug where a station's right-click menu stayed open, offering what no longer applied, when you pressed Ctrl+V, Ctrl+X or Delete over the station on the track diagram.
            - Fixed a bug where the `Timetable` tab kept the old entries when you loaded another configuration or chose `Stop Using Autonomy`.
            - Fixed a bug where the wrong entry number was shown when you deleted an entry on the `Timetable` tab.
            - Fixed a bug where a timetable waited three minutes and then asked you to clear the way when a train was too long for its next entry on the `Timetable` tab.
            - Fixed a bug where a timetable stopped and asked you to clear the way when a train's trip ran more than three minutes past the start of its next one on the `Timetable` tab.
            - Fixed a bug where `Why Not Moving?` blamed a train or a route in progress when a route needed the same switch both ways while autonomy was running.
            - Fixed a bug where the wrong entry number was shown when an error stopped `Execute Timetable` on the `Timetable` tab.
            - Fixed a bug where TrainControl said there were no timetable entries when you pressed `Execute Timetable` with an error in the saved autonomy setup.
            - Fixed a bug where `Why Not Moving?` blamed another train or route when a train was too long for its station or track while autonomy was running.
            - Fixed a bug where "Pending Start" was shown in English in every language on the `Timetable` tab.
            - Fixed a bug where TrainControl asked you to add locomotives, instead of saying which setting was wrong, when you pressed `Start Autonomous Operation` with an error in the saved autonomy setup.
            - Fixed a bug where a message said a configuration was imported, although it could not be saved, when you imported it from the `Autonomy` menu.
            - Fixed a bug where the wrong reason was given when `Return Home` could not bring a train home in autonomy.
            - Fixed a bug where your `Yes` was ignored when you chose an item such as `Clear All Track Lengths` while another page was opening in the autonomy editor.
            - Fixed a bug where an empty list opened when you chose `Place a Locomotive Here...` with no locomotives in the autonomy editor.
            - Fixed a bug where the reasons a train has nowhere to go did not show, or went away, when you rested the mouse on `No available paths.` on the Auto tab.
            - Fixed a bug where `Why Not Moving?` did not mention unsaved changes when the setup had an error in the autonomy editor.
            - Fixed a bug where the list of findings still showed what you had fixed when you used Ctrl+S, Ctrl+E or Ctrl+B in the autonomy editor.
            - Fixed a bug where the log gave directions as English letters in every language when an older autonomy setup was opened.
            - Fixed a bug where `Toggle specified routes` switched when you right-clicked it in the autonomy settings.
            - Fixed a bug where a station without a name was missing from the list when you chose `Show a Station Name Here...` in the autonomy editor.
            - Fixed a bug where station names with accented letters came last, and Track 10 came before Track 4, when you looked for a station in the lists of autonomy.
            - Fixed a bug where `Segment Length...` changed the selected squares instead of the one you clicked when you right-clicked a square outside the selection in the autonomy editor.
            - Fixed a bug where a link lost its partner without a message when you paired another link with it in the autonomy editor.
            - Fixed a bug where the wrong reason was given when you used a keyboard shortcut on a page left out of autonomy in the autonomy editor.
            - Fixed a bug where `Mass Edit...` stayed on when you ticked `Exclude Page` in the autonomy editor.
            - Fixed a bug where the same question could open twice when you pressed a shortcut twice quickly in the track diagram editor or the autonomy editor.
            - Fixed a bug where `One-Way Run` asked for a direction when no track joins the two squares you clicked in the autonomy editor.
            - Fixed a bug where an old message stayed on the screen when you chose a station for `Closed while occupied` in the autonomy editor.
            - Fixed a bug where `Mass Assign Lengths...` could ask about a different number of track pieces after you renamed a page in the autonomy editor.
            - Fixed a bug where `OK` could be pressed with no locomotive chosen, buttons were cut off or the chosen locomotive was out of sight in the locomotive lists of `Station Settings`.
            - Fixed a bug where the only side trains can arrive from could not be opened again when it was closed in `Station Settings`.
            - Improved input validation on the guard signal windows in `Station Settings`.
            - Improved input validation on the names of autonomy configurations, and on `Change Delay` on the `Timetable` tab.
        - Automation API
            - Fixed a bug where trains stopped with an error, or the saved autonomy setup could not be loaded, when a program deleted a locomotive as its journey was starting.
            - Fixed a bug where track stayed locked when a program deleted a locomotive during its trip.
            - Fixed a bug where the trains kept running when a program asked autonomy to stop while it was starting, or when you pressed `Gracefully Stop Autonomy` after a program had started it.
            - Fixed a bug where each log line was printed several times when a program closed and reopened the connection.
            - Fixed a bug where `Return Home` blamed a blocked path when a program had made the autonomy setup invalid.
            - Fixed a bug where a station was open to another train, and its own train left on no point, when a program's route passed through its own destination.
        - Central Station
            - Fixed a bug where a train could be sent into an occupied station, or set off too soon, when the connection to a CS3 was lost or had just come back in autonomy.
            - Fixed a bug where your layout was gone when you chose `Switch to Central Station Layout` in the `Layouts` menu and pressed `Close` on the `Sync failed` message.
            - Fixed a bug where the track diagram kept old switch addresses and protocols when you used `Sync Database w/ Central Station` after `Switch to Central Station Layout`.
            - Fixed a bug where `Sync Database w/ Central Station` said everything matched when pages had been added, removed or renamed.
            - Fixed a bug where no message appeared when an automatic sync failed after you changed a route or a locomotive.
            - Fixed a bug where the search for the Central Station could not be canceled when you pressed `Auto-Detect` at start-up.
            - Fixed a bug where no message appeared when a locomotive's Central Station picture could not be read in `Locomotive Settings`.
        - Interface
            - Fixed a bug where an export was not saved, without a message, when its file name had a character Windows does not allow, such as a colon.  TrainControl now says why, and keeps the `Save` window open.
            - Fixed a bug where an existing file was replaced without asking when you exported under its name.
            - Fixed a bug where the file got no extension when you left it out while exporting routes, an autonomy configuration or locomotive statistics.
            - Fixed a bug where a menu closed by itself when you opened it right after start-up with `Window Always on Top` off.
            - Fixed a bug where names starting with an HTML tag were not shown as written in messages, for locomotives and on the page tabs of the locomotive keyboard.
        - Locomotive Control
            - Fixed a bug where a multi-unit lost a locomotive when a sync or an import renamed it while the multi-unit was open in `Locomotive Settings`.
            - Fixed a bug where a page's locomotives were replaced without asking when you chose `Map to Page...` in the search for similar locomotives.
            - Fixed a bug where a locomotive you had cut was lost when you pressed Ctrl+X again, Ctrl+C or Delete on an empty key in the locomotive keyboard.
            - Fixed a bug where a locomotive you had cut was lost when you renamed or deleted another one, or changed its address.
            - Fixed a bug where a locomotive was taken off the locomotive keyboard when you moved or swapped a copied one whose key had been given to another, pressed Ctrl+S after cutting another one, or used a shortcut while a key's menu was open.
            - Fixed a bug where a key had no picture, or the picture of another locomotive, when you renamed or changed pages, swapped locomotives with similar names, or chose a picture while another was loading in the locomotive keyboard.
            - Fixed a bug where a key kept a locomotive's old picture when you synced with the Central Station in the locomotive keyboard.
            - Fixed a bug where two pages could show the same name when you gave one the name of another, such as Page 5, in the locomotive keyboard.
            - Fixed a bug where copied locomotives and mappings pointed at the wrong page when you deleted a page of the locomotive keyboard.
            - Fixed a bug where `Turn On All Lights` did nothing when you had cleared a key in the locomotive keyboard.
            - Fixed a bug where a function button showed the last locomotive's icon when you changed locomotives in the main window.
            - Fixed a bug where the message about having no locomotives appeared twice when you changed the locomotive of an empty key in the locomotive keyboard.
            - Fixed a bug where TrainControl asked for a name or offered a sync when you used Quick Find or `Sync Full Function State` before there were any locomotives.
            - Fixed a bug where the window froze for several seconds when you chose `Sync Full Function State w/ Central Station` with many locomotives and a full log.
            - Fixed a bug where a key was shown again when you repeated Quick Find after deleting a page of the locomotive keyboard.
            - Fixed a bug where the search for similar locomotives failed when a key was cleared on the current page of the locomotive keyboard.
            - Fixed a bug where long and renamed locomotives were not found when you filtered the Multi-Unit list in `Locomotive Settings`.
            - Fixed a bug where the filter was dropped when you clicked `Refresh` in the locomotive statistics.
            - Fixed a bug where days were written in the English order, such as Nov 26, in every language when you opened the usage graph.
        - Routes
            - Fixed a bug where no copy was made when you chose `Duplicate Route` for a route with a percent sign in its name on the `Routes` tab.
            - Fixed a bug where a route could get a negative ID when you used `Import Routes` on a file with a very large or negative ID.
            - Fixed a bug where `Save` and `Cancel` were cut off or hidden behind the taskbar when you opened a route on a small screen in the route editor.
            - Improved input validation on route IDs.
        - Track Diagram
            - Fixed a bug where Czech and Polish letters in station names were shown as empty boxes on the track diagram.
            - Fixed a bug where a sensor could stay red when it was occupied and free again within a moment in the track diagram.
            - Fixed a bug where the page changed when you right-clicked a page link in the track diagram.
            - Fixed a bug where some squares stopped updating when a switch, signal, sensor or route changed while the page was opening in its own window in the track diagram.
            - Fixed a bug where a page could go missing when you renamed or deleted it while another program was using the layout's page list.
            - Fixed a bug where a deleted station and its train did not come back when you started to close TrainControl, then pressed `Cancel` in the track diagram editor.
            - Fixed a bug where a route square ran its route as it was before you changed it, or the track diagram stayed empty, when you had used `Clear Local Locomotive Icon` or reset a locomotive's functions in `Locomotive Settings`.
            - Fixed a bug where autonomy stopped working when you duplicated a page in the `Layouts` menu or the track diagram editor.  The new page is now left out of autonomy, and a message says so.
            - Fixed a bug where another piece was deleted, or names and lengths were lost, when you pasted in the track diagram editor.
            - Fixed a bug where a station lost its name, settings and train when you cut it and pasted it on another page, or opened, renamed or deleted a page before pasting it, in the track diagram editor.
            - Fixed a bug where a cut station's name and settings were removed without a message when you built on its empty square in the track diagram editor.
            - Fixed a bug where a new station could have the settings of one you had deleted from the same square in the track diagram editor.
            - Fixed a bug where a station's closed sides, its allowed trains for each side, and the way its train faces, were wrong or lost when you rotated its track in the track diagram editor.
            - Fixed a bug where the direction of a one-way or closed track spread to the track beside it when you rotated it in the track diagram editor.
            - Fixed a bug where a train disappeared from its station when you rotated track and pressed `Undo` in the track diagram editor.
            - Fixed a bug where what you had cut or copied was forgotten when you pressed Ctrl+X or Ctrl+C over a blank square in the track diagram editor.
            - Fixed a bug where pieces or station labels were lost when you made a page smaller, or undid that, in the track diagram editor.
            - Fixed a bug where an edit, or a station's settings, could be lost without a question when you left the track diagram editor after more than 100 edits that you then undid.
            - Fixed a bug where the first route was shown and saved when you edited a square whose route had been deleted in the track diagram editor.
            - Fixed a bug where the track diagram jumped to another page when you synced after adding or removing one.
            - Fixed a bug where the log ended in an English sentence in every language when the layout folder could not be read at start-up.
            - Fixed a bug where files of the sample layout were added to an existing layout when you chose its folder for `Create New Layout...` in the `Layouts` menu.
            - Fixed a bug where a layout could not be created, opened or saved when its folder or a page had a character such as % or # in its name.
            - Fixed a bug where you were asked again about changes you had discarded when you closed the track diagram editor while another page was opening.
            - Fixed a bug where track directions and station settings changed, and trains were taken off the railway, when you canceled or discarded an edit that moved track in the track diagram editor.
            - Fixed a bug where a station kept the direction of a deleted locomotive when you discarded changes in the track diagram editor.
            - Fixed a bug where TrainControl used more and more memory when you opened and closed track diagram windows.
            - Fixed a bug where track diagram symbols that TrainControl does not support were saved one square off when you had undone a shift in the track diagram editor.
    - Notes
        - For developers: some public methods outside the documented Java API moved or changed, and code that used them must be updated.  Many methods of `Layout` are now in its parts: `runs()`, `journeys()`, `standingTrains()`, `timetable()`, `routes()`, `locks()`, `fit()` and `explanations()`, such as `layout.runs().stopGracefully()`.  `Preference` is now in `org.traincontrol.util`, `ViewListener` has a new method, `MarklinLocomotiveCsv.read` and `CSDetect.detectCentralStation` take one more argument, and `addTile` takes a `DeviceTile`.  Some methods of `TrainControlUI` are no longer public.
* v3.1.7 [12/09/2026]
    - New Features
        - Autonomy
            - `Allowed Locomotives` and `Locomotive Exclusions` now use check boxes and a `Find` box, and list the trains on this layout first.
            - `Set Home Locomotive...` (Ctrl+H) has `(none)` at the top and a `Find` box.  Up and Down move from `Find` into the list.
            - The `Train` list on the `Train Placement` tab of `Station Settings` is now short.  Choose `Another Locomotive...` to search the rest of your locomotives.
            - For emergencies, the `Autonomy` menu now has `Force End Autonomy...` while autonomy runs.  It stops the trains, turns the track power off, and records each moving train at the station it was heading to.  A timetable executed again afterwards also runs the entries whose trains had not yet set off.
        - Interface
            - TrainControl is now available in Swedish.
        - Track Diagram
            - The `Edit Address` window in the track diagram editor now has up and down arrows beside the address, and the Up and Down keys work too.
            - Right-click a route square on the track diagram and choose `Edit Route` to open its route.
        - Automation API
            - Programs can now copy, rename, export, import, choose and delete autonomy configurations, rename stations, show or hide their names, leave pages out of autonomy, and name, pair and switch off links.  They can also make one-way runs, choose which way trains may depart, set track lengths, pause trains and use most of the `Bulk Tools`.
            - A program can't change the autonomy setup while `Station Settings` is open on the track diagram, or while `Locomotive Settings` has unsaved changes on its `Autonomy` tab.  `setPreset` and `setStopsAndRunsThrough` now also show the station's name on the track diagram.
    - Bug Fixes
        - Autonomy
            - Improved how quickly `Pick on the Diagram...` for `Unavailable while` opens the autonomy editor from the track diagram's `Station Settings`.
            - Fixed a bug where the finding about a station at the end of a line named a setting that does not exist when you checked the setup in the autonomy editor.
            - Fixed a bug where sides and corners showed as English letters, such as E or NW-SE, when you used the autonomy editor in another language.
            - Fixed a bug where TrainControl could stop responding for a moment when the locomotive list refreshed on the `Autonomy` tab.
            - Fixed a bug where quotation marks were kept in sensor names when you used `Name Everything...` in the autonomy editor.
            - Fixed a bug where TrainControl asked you to move a locomotive to its start, though the timetable would stop before sending it, when you pressed `Execute Timetable` on the `Autonomy` tab.
            - Fixed a bug where nothing happened, and no message said why, when you pressed Delete, Ctrl+X or Ctrl+V over a station on the track diagram during a run.
            - Fixed a bug where `Remove <name>` left the train in the autonomy setup, and `Place <name> Here` did nothing, when `Autonomy Controls` was unticked on the track diagram.
            - Fixed a bug where `Execute Timetable` and `Start Autonomous Operation` could be pressed again while a timetable was running on the `Autonomy` tab.
        - Routes
            - Fixed a bug where route squares stopped working, and autonomy could switch the old route number, when you used `Change Route ID` on the `Routes` tab.  If an earlier version left a square on the old number, choose its route again with `Edit Address` in the track diagram editor.
            - Fixed a bug where a page or the autonomy setup kept a route's old number when it could not be saved after `Change Route ID` on the `Routes` tab.  TrainControl now says so and tries again the next time it saves.
            - Fixed a bug where saving could overwrite another route when the route you were editing was deleted, or replaced by `Import Routes`, in the route editor.
        - Track Diagram
            - Improved input validation on the `Edit Address` window in the track diagram editor.
            - Fixed a bug where a plain track square was given an address when you pressed Ctrl+A over it in the track diagram editor.
            - Fixed a bug where a route square was called `Rutekort` instead of `Rute` when you used TrainControl in Danish.
            - Fixed a bug where a square's tooltip covered the window a shortcut key opened, such as `Edit Address`, in the track diagram editor or the autonomy editor.
        - Automation API
            - Fixed a bug where `Graceful Stop` stayed available, and `Start Autonomous Operation` stayed grayed, when a program had stopped autonomy.
            - Fixed a bug where a program's unsaved changes to the autonomy setup were undone when you opened the autonomy editor, used the `Autonomy` tab or menu, or closed TrainControl.
            - Fixed a bug where `Execute Timetable` could skip an entry, or keep running until stopped by hand, when a program deleted a locomotive in the timetable.
    - Notes
        - If you go back to 3.1.6 or older after `Force End Autonomy...` ended a timetable, executing that timetable again can run some entries a second time.
        - For developers: some public methods outside the documented Java API changed, and code that used them must be updated.  `TrainControlUI.aTrainNotAtItsStart(Layout)` is now `Layout.aTrainNotAtItsStart()`, `Layout.claimRun` is now `claimTheRun`, `AutonomySetup.Host`'s `editorOpen()` and `saved()` are now `whyAnEditHoldsTheSetup()` and `saved(Set)`, `View` and `ViewListener` have new methods, and `AutonomySession.setGuards` and `whyNotThisNumber` and `StationPreset.may` and `must` are no longer public.

For all earlier versions, see the [full changelog](Changelog.md).

## Troubleshooting

### Starting TrainControl

#### Double-clicking the file does nothing, or opens WinRAR or 7-Zip

`.jar` files are not associated with Java. Any of these fixes it:

* Run the Java installer again with `Associate .jar` selected.
* Right-click `TrainControl.jar`, choose `Open with`, and pick Java. It can be listed as `OpenJDK Platform binary`.
* [Start it from the command line](#command-line).

#### `TrainControl is already running`

Close the other TrainControl window. If there is none, end the Java process or restart your computer.

### Connecting to the Central Station

#### `No response from ...`, or `Auto-Detect` finds nothing

* Check that the Central Station has finished starting.
* Make sure that both are on the same network. Guest Wi-Fi networks are usually isolated.
* Enter the address yourself, as in [step 3](#getting-started). If the Central Station shows none, look in your router's list of connected devices.
* If it worked before, your router may have assigned a new address. Change it under `File` > `Change Central Station IP Address...`. To prevent this, reserve the address in your router or set a static one.

#### A warning says that no CAN messages have been detected

TrainControl received nothing from the Central Station for 15 seconds.

* Check that broadcasting is on and that its `Destination Address` is right, as in [step 4](#getting-started).
* Check that a firewall isn't blocking the messages (see below).
* Restart TrainControl after any change.

#### The firewall blocks TrainControl

* **Windows:** open `Allow an app through Windows Firewall`, press `Change settings`, and tick `Private` for Java or `OpenJDK Platform binary`.
* **Other firewalls:** allow Java, or the [ports TrainControl uses](#java-and-python-api).

### Your data and trains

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
