# TrainControl for Märklin Central Station 2 & 3

[![Latest release](https://img.shields.io/github/v/release/bob123456678/TrainControl?label=latest%20release&color=success)](https://github.com/bob123456678/TrainControl/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue)](https://www.gnu.org/licenses/gpl-3.0)
![Java 8 or 21](https://img.shields.io/badge/Java-8%20%7C%2021-orange)

**Run your Märklin (Marklin), Trix, or DCC model railroad from your computer: easily run large layouts yourself, or let your trains run fully automatically.** TrainControl is a free, open-source program for Windows, macOS, and Linux. It works together with your Central Station 2, 3, or 3 Plus. If your existing controller is taking the fun out of running your trains, consider trying TrainControl!

Available in 🇬🇧 English · 🇩🇪 Deutsch · 🇩🇰 Dansk · 🇵🇱 Polski · 🇫🇷 Français · 🇮🇹 Italiano · 🇪🇸 Español · 🇳🇱 Nederlands · 🇸🇪 Svenska

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

<img src="assets/main23_2.png?raw=true" alt="TrainControl main window, showing locomotive control with keyboard mappings, locomotive thumbnails, and function buttons" width="792">

<a id="features"></a>**What you can do with it**

* **Easily run large layouts yourself.** Map each locomotive to a specific letter on the keyboard so you can instantly switch between them, and maintain dozens of presets.
* **Automatically import your Central Station data.** Your locomotives, their pictures and your track diagram are ready to use.
* **Control your whole layout from one place.** Click a switch, signal or route on the track diagram to change it.
* **Let trains run by themselves.** They drive from station to station using the sensors in your track.
* **Set up routes** that switch the track for you, or act when a train passes a sensor.
* **Keep your Central Station.** It still runs the track. TrainControl is made for layouts with many locomotives, where changing trains or switching functions on the Central Station takes too many steps.

**On this page:** [What you need](#requirements) · [Getting started](#download-and-run-traincontrol) · [If something doesn't work](#if-something-doesnt-work) · [A tour](#overview) · [For technical users](#for-technical-users) · [Changelog](#changelog)

<a id="requirements"></a>

## What you need

* **Java**, a free program that TrainControl needs to run. [Download Java here](https://adoptium.net/temurin/releases/?version=21): take version 21, type `JRE`, for your kind of computer. For most Windows computers that is `Windows`, `x64`, and the file ending in `.msi`. For a Mac with an Apple chip, it is `macOS`, `aarch64`, and `.pkg`. If you already have Java 8 or newer, you can keep it. Java 21 is the better choice if Windows makes everything larger on your screen (a display scale above 100%), as TrainControl then looks sharp and has the right size.
* **A Märklin Central Station 2, 3, or 3 Plus**, connected to your layout and to your home network (your router).
* **A computer on the same network**, by cable or Wi-Fi. Windows, Mac and Linux all work.

**Will it work with my Central Station?**

| You have | What works |
| --- | --- |
| Central Station 2 | Everything |
| Central Station 3 or 3 Plus, software 2.5.0 or newer | Everything. Of the diagrams on the CS3, TrainControl reads the Track Boards |
| Central Station 3 with older software | Everything except reading the track diagram from the CS3. You can [draw it in TrainControl](#track-diagrams) instead |

Locomotives can be MM2, MFX or DCC, and switches and signals MM2 or DCC. To let trains run by themselves, you also need [track sensors and digital switches](#full-autonomy).

<a id="download-and-run-traincontrol"></a>

## Getting started

You do this once. After that, you only double-click `TrainControl.jar`.

**1. Find the Central Station's IP address.** This is its number on your home network, for example `192.168.0.10`. Write it down.

* **Central Station 3:** tap the `System` icon at the upper left, then `IP`.
* **Central Station 2:** open the `Setup` tab at the upper right, then its `IP` tab.

If the boxes there are empty, look for the Central Station in your router's list of connected devices, or let TrainControl search for it in step 5.

**2. Turn on broadcasting in the Central Station.** The Central Station then tells your computer what happens on the layout, such as a switch that moved or a train that reached a sensor. Without it, TrainControl cannot follow your trains.

* **Central Station 3:** on the same `IP` page, scroll down to `Settings CAN` and choose `broadcast`.
* **Central Station 2:** open the `CAN` tab next to `IP` and make the same settings.
* At `Destination Address`, enter the first three numbers of the address from step 1, then 255. For many homes that is `192.168.1.255`.

<details>
<summary>Show me the pictures (Central Station 3)</summary>

Tap the **System** icon in the upper-left corner of the main screen. Then tap **IP**, toward the bottom of the page that opens.

<img src="assets/network1.png?raw=true" alt="Marklin Central Station 3 System page, where network settings are opened" width="718" height="442">

This page has the Central Station's address on your network, called its *IP Address*. With *auto (DHCP)*, your router picks the address. You can also enter one here yourself.

In this example, the Central Station has the address 192.168.50.25. If you fill in the page by hand, the *IP Gateway* and *DNS Server* are your router's address, here 192.168.50.1, and the *IP Network Template* is 255.255.255.0.

<img src="assets/network3.png?raw=true" alt="Central Station 3 IP settings page, with the network mode and the boxes for the IP address, network template, gateway and DNS server" width="711" height="442">

Scroll down to **Settings CAN** and choose *broadcast* from the list. Set the *Destination Address* to the highest address in your network. That is usually the Central Station's address with 255 as the last number, here 192.168.50.255. You can ignore the warning icon.

<img src="assets/network2.png?raw=true" alt="Central Station 3 CAN settings page with broadcast enabled and the destination address set" width="710" height="442">

---

</details>

**3. Install Java.** [Download it](https://adoptium.net/temurin/releases/?version=21), open the file and follow the steps. Leave the choices as they are.

**4. Download TrainControl.** Get [the latest `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest), listed under `Assets`. If your browser asks whether to keep the file, keep it. Move it to a new folder of its own, such as `Documents\TrainControl`, because TrainControl saves your data next to it.

**5. Double-click `TrainControl.jar`.** First check that the track is clear, because TrainControl turns the track power on when it starts. (You can change this later under `Preferences` > `Startup`.) TrainControl asks for the Central Station's IP address. Type the number from step 1 and press `OK`, or press `Auto-Detect` to search for it. If Windows asks whether Java may use the network, allow it for private networks.

**6. Look at the main window.** TrainControl reads your locomotives, which can take a moment. Then you see a picture of a keyboard, with your first locomotive on the letter **Q**. Your track diagram is on the second tab at the left. If the Central Station has none that TrainControl can read, you get a small sample to change.

**7. Drive.** Press **Q**, then the **up arrow** a few times. The locomotive moves. The **down arrow** slows it, the **left or right arrow** changes its direction, and the **spacebar** stops it at once. **Escape** turns off the power to the whole track.

**8. Add your other locomotives.** Click an empty letter in the window, then click a locomotive in the list that opens. From now on, that letter drives it.

**What next?**

* Open your [track diagram](#track-diagrams), or draw one.
* Let your trains run by themselves with [the autonomy guide](Automation.md).
* [Take the tour](#overview) to see the rest.

TrainControl uses your computer's language. You can also [choose another one](#starting-with-a-command).

## If something doesn't work

**Double-clicking the file does nothing, or opens an archive program such as WinRAR or 7-Zip.**
Windows does not know yet that Java should open the file. Install Java as in step 3, even if you have it already, and leave `Associate .jar` switched on. If it still does not open, right-click `TrainControl.jar`, choose `Open with`, and pick Java (it can be called `OpenJDK Platform binary`). On a Mac or Linux, or if nothing else helps, [start it with a command](#starting-with-a-command).

**It says `TrainControl is already running`.**
Close the other TrainControl window, or restart your computer if you see none.

**It can't find the Central Station (`No response from ...`).**

* Check the IP address for typing mistakes, and that the Central Station has finished starting.
* Check that both are on the same network. A guest Wi-Fi usually keeps them apart.
* If it worked before, your router may have given the Central Station a new address. Look it up as in step 1. TrainControl asks for the address again, or you can choose `File` > `Change Central Station IP Address...`. To stop this, have your router always give it the same one (a "static" or "reserved" address).
* `Auto-Detect` does not find every Central Station. Typing the address is safer.

**A warning says that no CAN messages have been detected.**
TrainControl shows this after 15 seconds when it hears nothing from the Central Station. Broadcasting is probably off, or the `Destination Address` is wrong. Go through step 2 again: the first three numbers must be the same as in the Central Station's own address. If they are, your firewall may be blocking the messages (see below). Then restart TrainControl.

**The firewall asked something, and I said no.**
The firewall decides which programs may use the network. In Windows, search the Start menu for `Allow an app through Windows Firewall`, press `Change settings`, find Java or `OpenJDK Platform binary`, and tick `Private`. If you use another security program, allow Java there.

**I see a small sample instead of my track diagram.**
Your Central Station has no track diagram that TrainControl can read. This is normal with a CS3 whose software is older than 2.5.0. If you update the CS3 and make a Track Board on it, choose `Layouts` > `Switch to Central Station Layout`. Otherwise, [draw your layout in TrainControl](#track-diagrams).

**Some of my locomotives are missing.**

* At first, only your first locomotive is on a letter. Add the others as in step 8.
* If one is not in the list either, check that it is in the Central Station's own list. Then choose `Locomotives` > `Sync Database w/ Central Station`.
* If two locomotives have the same name, TrainControl takes only one. Rename the other on the Central Station and sync again. The `Log` tab, the last one at the left, says which it left out.
* You can also add one by hand with `Locomotives` > `Add Locomotive...`.

**My trains don't run by themselves as they should.**
See [When trains will not move](Automation.md#when-trains-will-not-move) in the autonomy guide.

Still stuck? Write to [traincontrol@adamoest.com](mailto:traincontrol@adamoest.com). `File` > `Export Log...` saves a file that helps to find the cause.

<a id="overview"></a>

## A tour of TrainControl

### Driving trains

Map each locomotive to a letter key, then press the letter to drive it. One page holds 26 locomotives. You can have up to 50 pages, for 1,300 locomotives, so you can keep a page for each era, yard or operating session. More than one computer can drive the same layout at once.

![TrainControl locomotive selector, used to assign a locomotive from the database to a keyboard button](assets/ui_sel_loc.png?raw=true)

Right-click a letter for quick actions, such as saving the speed and functions you like and setting them again later. With the track power off, you can also drag locomotives from one letter to another.

<img src="assets/ui_right_click.png?raw=true" alt="Right-click menu on a locomotive key, with Change Locomotive... and Edit Locomotive... first, then copy and paste, function and speed presets, Set as Multi-Unit..., Cut and Clear Button" width="420" height="281">

<a id="keyboard-commands--key-mappings"></a>

### The keyboard

These keys are enough for most days:

| Key | What it does |
| --- | --- |
| A letter | Pick a locomotive |
| Up and down arrow | Faster and slower |
| 1 to 0 | Set the speed, from stopped to full |
| Left and right arrow | Change direction |
| F1 to F24 | Switch the locomotive's functions, such as lights and sounds |
| Shift | Slow to a gentle stop |
| Spacebar | Stop at once |
| Enter | Stop all locomotives |
| Escape | Turn off the track power |
| Alt+G | Turn on the track power |

If your keyboard is German or French, choose `QWERTZ` or `AZERTY` under `Preferences` > `Locomotive Control`.

There are many more shortcuts. The pictures show them, and [the full keyboard list](docs/keyboard.md) explains each one.

<img src="assets/keyboard.png?raw=true" alt="Diagram of TrainControl's main window keyboard mappings, showing the plain, Control and Alt keys for locomotive and function control" width="800">

<img src="assets/keyboard_editor.png?raw=true" alt="Diagram of the keyboard shortcuts in the track and autonomy editors" width="800">

### Your locomotives

Right-click a locomotive's letter, name or picture and choose `Edit Locomotive...`. One window has everything: its name, address, picture and function icons, your notes, and similar ones in your collection. Your changes stay in TrainControl and don't alter the Central Station.

<img src="assets/locomotive_settings.png?raw=true" alt="The Locomotive Settings window on its Basic Settings tab, with the name, decoder type, address, preset speed and picture of a locomotive, and a gray label saying the picture is a Local File" width="400" height="281">

On the `Functions` tab, tick `Preset` for the functions that `Apply Saved Function Preset` should turn on together.

<img src="assets/locomotive_functions.png?raw=true" alt="Locomotive Settings on its Functions tab: each function's icon, behavior, preset and a test button, with the Clear Preset arrow in the Preset heading" width="479">

On the `Multi-Unit` tab, you can link locomotives so that they drive as one. This can be simpler than on the Central Station.

<img src="assets/multiunit.png?raw=true" alt="Configuring a Marklin multi-unit in TrainControl by linking two DSB railcars, ER 2035 and MF 5028, into one unit" width="503">

Good to know:

* `Locomotives` > `Sync Database w/ Central Station` lists each locomotive that has a new name or address there, and you choose what to take.
* A warning triangle next to `Address` means that another locomotive uses it too. Click it to see which.
* You can't edit a locomotive while autonomy is running, or while it is moving with the power on.
* The `Locomotives` menu can also turn off all functions, turn on all lights, and copy your locomotives to another computer (`Export to CSV...` and `Import from CSV...`).
* To change one function, right-click its button. With the track power off, the wrench on the large picture opens the locomotive's menu.

### Track diagrams

The track diagram shows your layout as it is right now. Click a switch, signal, light, uncoupler or route to change it. Sensors show when a train is on them. You can open pages in as many windows as you like, and they open in the same place next time.

<img src="assets/layout23.png?raw=true" alt="Interactive track diagram in TrainControl, with clickable switches, signals, and S88 feedback indicators" width="792">

You can also draw your own. Press `Edit` under the diagram. If the diagram comes from your Central Station, first choose `Layouts` > `Download Central Station Layout Files...` to get a copy you can change.

<img src="assets/editor.png?raw=true" alt="TrainControl's built-in track diagram editor, used to draw and edit a model railway layout" width="746">

<details>
<summary>More about track diagrams, copies and the CS3</summary>

**Drawing a new one.** Choose `Layouts` > `Create New Layout...` and pick a folder. The new layout starts with a small sample that you can change or delete. In the editor, the icons under `Page` add, duplicate, rename, delete and move pages, and the `Tools` menu has the rest, such as `Sort Pages by Name`.

**Copying the one on your Central Station.** Choose `Layouts` > `Switch to Central Station Layout`, then `Download Central Station Layout Files...`. TrainControl saves the copy in a folder you choose and uses it from then on.

**Opening one you already have.** Choose `Layouts` > `Open Layout...` and pick the folder with the layout files. There is an example in the `cs2_sample_layout` folder of this project. If you change the files outside TrainControl, choose `Locomotives` > `Sync Database w/ Central Station` to read them again.

**With a CS3.** TrainControl uses the diagram format of the CS2. From software 2.5.0, the CS3 hands out its Track Boards in that format, and TrainControl reads them by itself. Other CS3 layouts can't be read.

* Where tracks cross each other, you may need to use a double slip switch or a Y-switch from the "manual" menu on the CS3 for them to look right.
* You may also need to change some straight tracks, as the CS3 sometimes connects them wrongly in this format.
* TrainControl also reads from the CS3 which sensors are occupied when it connects, including those on a Link S88.

---

</details>

### Full autonomy

TrainControl can run your trains for you. This is called autonomy. You set it up on the track diagram: choose the sensors where trains should stop, make them stations, and say which train stands where. TrainControl works out how the track connects, sets the switches, and follows each train from sensor to sensor. It checks your setup first, and clicking a problem takes you to its place on the diagram.

You need at least one S88 sensor for each station, and digital switches. Signals are optional. Your network must be reliable too, so use a cable or 5 GHz Wi-Fi.

**Start here:** [the autonomy guide](Automation.md), step by step and with examples.

<img src="assets/autonomy_editor3.png?raw=true" alt="The autonomy editor: the track diagram with its stations named, a list of things to look at below it, and tools and settings on the right" width="800">

While trains run, the diagram shows each train's route, the track it is holding, and where every train is standing. TrainControl remembers this when you close it.

<img src="assets/autonomy3.png?raw=true" alt="A train running under autonomy on the track diagram: its route ahead in blue, the track it has passed and still holds in dark gray, and a second train standing at its station" width="522">

Trains can choose where to go, or you can send one yourself: right-click it and pick a station.

<img src="assets/easyauto3.png?raw=true" alt="Right-clicking the train BR 103 137-6 at Bramley on the track diagram, with Ashby and Carlton offered under Send BR 103 137-6 To" width="432">

Right-click a station and choose `Station Settings...` to say what trains may do there: stop, pass through, turn around or park. The buttons under `Presets` set the usual kinds of station with one click.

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

A route does several things with one click. It can set switches and signals, change a locomotive's speed, functions and direction, and run other routes. You start it from the `Routes` tab or the track diagram.

A route can also start by itself when a train reaches a sensor. For example, it can guide a train that comes in to a free track, or make an emergency stop. You can add conditions, joined with AND and OR, for when it may run.

One thing to know: `Locomotive Stop & Reverse Direction` stops the locomotive and turns it around. To keep it moving, add a `Locomotive Speed` step after it.

<img src="assets/ui_route3.png?raw=true" alt="TrainControl's route editor: each command a row of dropdowns, and its conditions in outlined groups, each with its rule written on its outline" width="752">

### Switches and signals by number

The `Signals & Switches` tab has a key for each of the 2,048 digital addresses, on 16 tabs of 128. It is handy for testing a switch or signal. Click the red or green half of a key to send that color, even if it is already lit.

Tick `Show Counts` to see how often each one was switched. `Export Counts` saves the numbers to a file for a spreadsheet, and `Reset Counts` sets them back to zero.

<img src="assets/ui_keyboard.png?raw=true" alt="Accessory keyboard in TrainControl, with Show Counts ticked so each key shows how many times it was switched, and Reset Counts and Export Counts beside it" width="792">

### Statistics

See how long each locomotive has run, and how much your trains ran each day.

<img src="assets/stats23.png?raw=true" alt="Locomotive usage statistics in TrainControl, showing runtime per locomotive over the past 30 days" width="792">

### Updates and backups

**Updating.** When there is a new version, the `Help` menu shows a "*" and the item `Download Update`, which downloads and installs it for you. You can also replace `TrainControl.jar` with the new file yourself. Make a backup first.

**Making a backup.** Choose `File` > `Back Up TrainControl Data...`. This saves one zip file in the `tc_backup` folder, next to TrainControl, with your locomotives and their pictures, letter keys, routes, track diagrams and autonomy setups. If your track diagram is on the Central Station, TrainControl offers to download it first, so that it is included. With a CS3, the Central Station's own locomotives, routes and accessories are saved too.

**Going back to a backup, or moving to another computer.** Choose `File` > `Restore from Backup...` and pick the zip file. TrainControl shows what will be replaced, saves what you have now as a backup whose name ends in `before-restore`, restores the backup, and closes. Start it again to go on. To undo the restore, restore the `before-restore` file.

### Small things that help

* The lower right of the main window shows how quickly the Central Station answers.
* The `Log` tab lists what happened. You can search it, and show only information, warnings or errors.
* `Preferences` > `Hide Hover Tooltips` hides the explanations under the pointer and the shortcut keys in menus.

## What's new in 3.1

* All settings of a station are now in one window, `Station Settings`, and all settings of a locomotive in `Locomotive Settings`.
* When you sync with the Central Station, you choose which changes to take.
* `Force End Autonomy...` ends a run and turns the track power off in an emergency.
* TrainControl is now also in Swedish.

Since 3.0.0, you set up autonomy right on the track diagram, with no files to write.

The [Changelog](Changelog.md) has everything else, version by version.

## For technical users

You don't need this part to run your trains.

### Starting with a command

Open a terminal, the window where you type commands, in the folder with `TrainControl.jar`. On Windows, open the folder, click the address bar at the top of the window, type `cmd` and press Enter. Then type this and press Enter:

```
java -jar TrainControl.jar
```

You can save the command in a `.bat` file (`.sh` on Mac and Linux) in the same folder, to start it with a double-click. The full form is:

```
java -jar TrainControl.jar [CS2_IP_address [debug [simulate]]]
```

| Command | What it does |
| --- | --- |
| `java -jar TrainControl.jar` | Asks for the IP address the first time, as a double-click does |
| `java -jar TrainControl.jar 192.168.50.10` | Connects to the Central Station at 192.168.50.10 |
| `java -jar TrainControl.jar 192.168.50.10 debug` | The same, with extra error logging |
| `java -jar TrainControl.jar 0 debug simulate` | Runs without a Central Station ([how to try autonomy this way](Automation.md#trying-it-out-without-a-central-station)) |

**Another language.** TrainControl follows your computer's language. To choose another, add its two codes before `-jar`. This starts it in German:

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

### Restoring a backup by hand

Close TrainControl, unzip the backup next to `TrainControl.jar`, and start TrainControl again. `LocDB.data` and `UIState.data` go next to `TrainControl.jar`. The layout folder can go anywhere, and you select it with `Layouts` > `Open Layout...`.

### Controlling the layout from your own programs

TrainControl speaks the Marklin CAN protocol, so you can control the whole layout from your own Java programs ([see the API](AutomationAPI.md)) or [Python (Jython) scripts](src/org/traincontrol/examples/traincontrol_python_example.py).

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

What changed in each version is on its own page: [Changelog](Changelog.md).
