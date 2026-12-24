# TrainControl for Märklin Central Station 2 & 3

[![Latest release](https://img.shields.io/github/v/release/bob123456678/TrainControl?label=latest%20release&color=success)](https://github.com/bob123456678/TrainControl/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue)](https://www.gnu.org/licenses/gpl-3.0)
![Java 8 or 21](https://img.shields.io/badge/Java-8%20%7C%2021-orange)

**Free, open-source software for controlling and fully automating your Märklin (Marklin), Trix, or DCC model railroad from your computer.**  Runs on Windows, macOS, and Linux.

Available in 🇬🇧 English · 🇩🇪 Deutsch · 🇩🇰 Dansk · 🇵🇱 Polski · 🇫🇷 Français · 🇮🇹 Italiano · 🇪🇸 Español · 🇳🇱 Nederlands · 🇸🇪 Svenska · 🇨🇿 Čeština

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

<img src="assets/main23_2.png?raw=true" alt="TrainControl main window, showing locomotive control with keyboard mappings, locomotive thumbnails, and function buttons" width="792">

TrainControl connects to a Central Station 2, 3, or 3 Plus over your network.  It is designed for model railways with many locomotives, where the standard Marklin UI makes common tasks (such as quickly switching between locomotives or triggering functions) overly tedious.  You can operate your whole layout from TrainControl, with the Central Station serving solely as the track interface and MFX locomotive database.  If your existing controller is taking the fun out of running your trains, consider trying TrainControl!

**What's new in 3.1**

*Station Settings.*  All of a station's settings are now in one window.  Right-click a station on the track diagram and choose `Station Settings...`.

<img src="assets/station_menu.png?raw=true" alt="Right-clicking the station Ashby on the track diagram, with Station Settings... right under its name in the menu" width="507" height="204"> <img src="assets/station_settings_ashby.png?raw=true" alt="The Station Settings window for Ashby, with what trains may do there on the left and a picture of the station on the right" width="313" height="204">

* Tick whether trains can stop there and whether they can run through, or press a button under `Presets`.
* Choose which ways trains may leave under `May depart`.
* Under `Advanced`, use `Allowed trains` to choose which trains can stop there.  Tick `Different per side` to choose them separately for each side trains arrive from.
* The table beside the picture shows what trains may do at the station, whether autonomy sends them or you do.

*Locomotive Settings.*  All of a locomotive's settings are now in one window.  Right-click its button, name or picture and choose `Edit Locomotive...`, or press Ctrl+E.

<img src="assets/ui_right_click.png?raw=true" alt="Right-click menu on a locomotive key, with Change Locomotive... and Edit Locomotive... first, then copy and paste, function and speed presets, Set as Multi-Unit..., Cut and Clear Button" width="420" height="281"> <img src="assets/locomotive_settings.png?raw=true" alt="The Locomotive Settings window on its Basic Settings tab, with the name, decoder type, address, preset speed and picture of a locomotive, and a gray label saying the picture is a Local File" width="400" height="281">

* `Basic Settings` has the name, address, decoder type, preset speed and picture.
* `Functions` lists every function in one table.  Tick `Preset` for the ones `Apply Saved Function Preset` turns on, then press `Save`.
* `Notes` keeps the years it ran in real life, its railway and your own notes.  `Find Similar Locomotives...` finds others like it in your collection.
* `Multi-Unit` links it to other locomotives.
* `Autonomy` has the train's length, whether it can change direction, and its departure and arrival functions.

*Autonomy on your track diagram.*  Since 3.0.0 you set up automation right on the track diagram, with no files to write.  Name your stations, click the track to show which way trains may run, and drag each train to the station where it stands.  See [Full Autonomy](#full-autonomy) and [the autonomy guide](Automation.md) to get started.

*Since 3.1.2.*

* `Sync Database w/ Central Station` lists every locomotive the Central Station has renamed or given another address, and you choose what to take.
* Windows reopen where you left them.
* The lower right of the main window shows how quickly the Central Station answers.
* You can search and filter the `Log` tab, and see on the accessory keyboard how often each accessory was switched.
* In an emergency, `Force End Autonomy...` in the `Autonomy` menu stops every train and turns the track power off.  It records each moving train at the station it was heading to, so check where your trains are afterwards.
* TrainControl is now also in Swedish and Czech.

See the [Changelog](#changelog) for everything else.

**Why TrainControl?**

* Control any locomotive instantly from your keyboard
* Interactive track diagrams that you can edit in the app, in any number of windows
* Hands-off train automation using S88 sensors and digital switches (signals optional)
* Multi-units, function presets, conditional routes, and usage statistics
* Locomotive and layout data downloaded automatically from your Central Station
* Free and open source

**Getting started**

1. Connect your Central Station 2/3 to your network and enable CAN broadcasting in its settings ([details](#requirements))
2. [Download the latest `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest)
3. Run it, and enter your Central Station's IP address when prompted ([details](#download-and-run-traincontrol))

TrainControl implements the Marklin CAN protocol, so you can also control the entire layout from your own Java programs ([see API](AutomationAPI.md)) or [Python (Jython) scripts](src/org/traincontrol/examples/traincontrol_python_example.py).

TrainControl uses your computer's language automatically.  To run it in another language, you can [choose one from the command line](#download-and-run-traincontrol).

## Overview

**Main UI**

You can assign locomotives to any letter on the keyboard, then quickly switch between them and control them with keyboard shortcuts.  Thumbnails are automatically downloaded from the CS2/CS3 or can be set manually.  With the power off, you can drag and drop locomotives between keys.

Right-click a locomotive button for its quick actions, such as function and speed presets.  For the locomotive you are driving, right-click its name, its picture or a function button to change or edit it, edit its functions, or (with the power off) change its icon.  With the power off, the wrench on its picture opens the same menu.

`Edit Locomotive...` opens the Locomotive Settings window, and `Add Locomotive...` (Ctrl+D) opens it for a new locomotive.  If another locomotive already uses the same address, click the warning triangle next to `Address` to see which.  You can't edit a locomotive while autonomy is running, or while it is moving with the power on.

To copy locomotives to another TrainControl, use `Export to CSV...` and `Import from CSV...` on the `Locomotives` menu.

<img src="assets/locomotive_functions.png?raw=true" alt="Locomotive Settings on its Functions tab: each function's icon, behavior, preset and a test button, with the Clear Preset arrow in the Preset heading" width="479">

![TrainControl locomotive selector, used to assign a locomotive from the database to a keyboard button](assets/ui_sel_loc.png?raw=true)

Multi-units can be configured in TrainControl, which can be simpler than using the Central Station.

<img src="assets/multiunit.png?raw=true" alt="Configuring a Marklin multi-unit in TrainControl by linking two DSB railcars, ER 2035 and MF 5028, into one unit" width="503">

**Layout View & Layout Editing**

Track diagrams for your layout are downloaded automatically from the CS2 / CS3 (Track Boards only), or you can keep and edit your own on your computer.  All components (switches, signals, S88, routes) are clickable and reflect the layout state.  You can open pages in any number of popup windows, which reopen where you left them.

<img src="assets/layout23.png?raw=true" alt="Interactive track diagram in TrainControl, with clickable switches, signals, and S88 feedback indicators" width="792">

You can create and edit track diagrams directly in TrainControl, on any platform.

<img src="assets/editor.png?raw=true" alt="TrainControl's built-in track diagram editor, used to draw and edit a model railway layout" width="746">

<details>
<summary>Instructions for Managing and Importing Layouts</summary>

**Layouts and the CS3**

TrainControl uses the CS2 layout format, and does not support native CS3 layouts.  From CS3 v2.5.0, the CS3 exports its Track Board layouts in the CS2 format, and TrainControl imports them automatically.
Where tracks cross over each other, you may need to use a double slip switch or a Y-switch from the "manual" menu in the CS3 for them to show correctly.  You may also need to change certain straight tracks, as the CS3 sometimes connects them incorrectly in the CS2 format.

If you have an older CS3 or don't want to use the CS3 Track Board layouts, you can import and edit layouts in TrainControl as follows:

- If you have a CS2/CS3 with a layout, import your layout:
    - From the Layouts menu in TrainControl, switch to the Central Station layout, then select "Download Central Station Layout Files...".
    - The layout is saved to a folder of your choosing, and TrainControl switches to it.  You can then edit it from the Track Diagram tab.
    - If you already have layout files on your computer, use "Open Layout..." in the Layouts menu to select the folder containing them.
- Otherwise, to create a new layout:
    - Start TrainControl, then from the Layouts menu, click on "Create New Layout..."
    - If there is no Central Station layout and you have not chosen one of your own, TrainControl creates an editable demo layout at startup.

To edit a layout, press the "Edit" button in the Track Diagram tab.  In the editor, a strip of icons under `Page` adds, duplicates, renames, deletes and moves pages, and the `Tools` menu has the rest, such as `Sort Pages by Name`.

If you change the layout files outside TrainControl, click on "Sync Database w/ Central Station" in the Locomotives menu to update the layout.

Some sample files are included in the `cs2_sample_layout` folder.

---

</details>

<a id="full-autonomy"></a>**Full Autonomy**

TrainControl can run your trains on its own.  From version 3.0, you set this up on the track diagram itself, in the autonomy editor.  TrainControl works out how your track connects, and you set up stations and directions by clicking and right-clicking squares.  The setup is checked before it runs, and clicking a problem takes you to its square.

You need S88 sensors (at least one per station) and digital switches; signals are optional ([what you need](Automation.md#what-you-need)).  Once you have placed your trains, TrainControl keeps track of where each one is, and saves this when you exit.  Trains can pick destinations at random, or you can send one to a station yourself.  If you set up autonomy in an older version, you can import its [JSON configuration file](AutomationAPI.md#autonomy-in-v282-and-older) from the Autonomy menu.

**Full guide:** [The autonomy editor: a user guide](Automation.md)

<img src="assets/autonomy_editor3.png?raw=true" alt="The autonomy editor: the track diagram with its stations named, a list of things to look at below it, and tools and settings on the right" width="800">

The Station Settings window has a picture of the station and a table of what trains may do there.

<img src="assets/station_settings.png?raw=true" alt="The Station Settings window for a station called Bramley, with its name, what trains may do there, which sides trains may arrive from, side by side, and a picture of the station" width="731">

<img src="assets/autonomy3.png?raw=true" alt="A train running under autonomy on the track diagram: its route ahead in blue, the track it has passed and still holds in dark gray, and a second train standing at its station" width="522">

The track diagram shows each running train's route, the track it is holding, and where every train is standing.  While trains are stopped, right-click a station to place a train there, or to change the settings of the train standing on it.

When a train is not moving, `Why Not Moving?` in the autonomy editor shows where it can go, and why it can't go to the other stations.

<img src="assets/automation/08-why-not-moving.png?raw=true" alt="Why Not Moving? on BR 218 at Bramley: it can go to Ashby and Carlton, both marked green with the routes to them drawn in yellow, while Thornbury, where ICE 3 is standing, is marked gray" width="800">

You can give your trains home stations and send them all back with one button.  You can also record timetables and play them back.

<img src="assets/timetable3.png?raw=true" alt="The timetable in TrainControl: a captured sequence of journeys, played back in order" width="528">

To send a train to a station yourself, right-click it on the track diagram.

<img src="assets/easyauto3.png?raw=true" alt="Right-clicking the train BR 103 137-6 at Bramley on the track diagram, with Ashby and Carlton offered under Send BR 103 137-6 To" width="432">

**Routes**

You can define conditional routes for semi-automatic operation, such as setting a switch to guide an incoming train to an unoccupied station track, or triggering an emergency stop.  You can also define manual routes, and run them from the Routes tab or the track diagram.

A route can set switches, signals, locomotive speeds, functions and directions, and run other routes.  Its conditions can be combined with AND and OR.  `Locomotive Stop & Reverse Direction` stops a locomotive and turns it around, so to keep it moving, add a `Locomotive Speed` step after it.

<img src="assets/ui_route3.png?raw=true" alt="TrainControl's route editor: each command a row of dropdowns, and its conditions in outlined groups, each with its rule written on its outline" width="752">

**Keyboard**

The keyboard lets you control individual accessories by their digital address, which is useful for testing.  Click the red or green half of a key to send that color, even if it is already lit.  The 2,048 addresses are on 16 tabs of 128.  Tick `Show Counts` to see on each key how many times its accessory has been switched.  `Export Counts` saves the counts to a CSV file, and `Reset Counts` sets them back to zero.

<img src="assets/ui_keyboard.png?raw=true" alt="Accessory keyboard in TrainControl, with Show Counts ticked so each key shows how many times it was switched, and Reset Counts and Export Counts beside it" width="792">

**Statistics**

See how long each locomotive has run, and how much your trains ran each day.

<img src="assets/stats23.png?raw=true" alt="Locomotive usage statistics in TrainControl, showing runtime per locomotive over the past 30 days" width="792">

## Features

* Control locomotives (MM2, MFX, DCC), multi-units, signals/switches (MM2, DCC), and routes
* Download locomotive, layout, and route information from the CS2/CS3, and choose which changes to take
* Customize locomotive icons and function icons without needing to set them in the CS2/CS3
* Edit all of a locomotive's settings in one window
* Export locomotives to a CSV file and import them into another TrainControl
* Powerful keyboard interface
    * Configure up to 50 different key mappings for up to 1,300 locomotives
    * Convenient hotkeys for power off, emergency stop, and smooth deceleration
    * Simultaneous operation across multiple PCs
    * An accessory keyboard for 2,048 addresses, with counts of how often each accessory was switched
* Track diagrams
    * View unlimited layout diagrams, in any number of windows
    * Toggle signals, switches, lights, uncouplers, and routes
    * View S88 feedback, read from a CS3 when TrainControl connects, including sensors on a Link S88
    * Full UI for editing track diagrams and their pages
* Basic automation
    * Set up automatic and conditional routes triggered by S88 feedback modules
    * Automate bulk tasks such as turning off all functions
    * Set function and speed presets for locomotives
* Advanced automation
    * Fully autonomous train operation, set up on the track diagram itself in the autonomy editor ([user guide](Automation.md)), with every train's location tracked by S88 sensors
    * Several named autonomy configurations per layout, and import of an older JSON configuration
    * Set up a station in one window, or several stations at once
    * Send a train to a station by right-clicking it on the track diagram
    * Set station importance, maximum train lengths, track lengths, speed multipliers, and maximum train idle time
    * Choose how trains pick their route, such as over the shortest track or past the fewest stations
    * Pair a station with signals that turn red while a train is standing there, and back to green when it leaves
    * Choose which directions a station accepts trains from, and whether trains can run through it
    * Record and play back timetables, and send every train back home
    * Hide the names of stations autonomy will never send a train to
* Back up everything in one archive (locomotives, keyboard mappings, track diagrams, routes and autonomy setups) and restore it on another machine
* Hide the tooltips and shortcut keys in menus
* Search the log and filter it by info, warnings and errors
* Programmatic layout control via Java API (uses CAN protocol; [see documentation](AutomationAPI.md))
* Monitor locomotive usage stats

## Keyboard Commands / Key Mappings

Press a letter key to pick a locomotive.  Set its speed with the up and down arrows or the number keys, and its direction with the left and right arrows.  F1 to F24 switch functions, Spacebar is an instant stop, Enter stops all locomotives, and Escape turns the power off.  The full list is under the pictures.

<img src="assets/keyboard.png?raw=true" alt="Diagram of TrainControl's main window keyboard mappings, showing the plain, Control and Alt keys for locomotive and function control" width="800">

<img src="assets/keyboard_editor.png?raw=true" alt="Diagram of the keyboard shortcuts in the track and autonomy editors" width="800">

<details>
<summary>Show all keyboard commands</summary>

* Primary controls
    * Selecting and speed
        * A-Z letter keys (select a locomotive; Alt with a letter that has no Alt shortcut of its own does the same)
        * Up/down arrow (speed up/slow down by 4%) (hold Alt to double the increment or Control to reduce it to 1%)
        * 1 through 0 (set locomotive speed, 1 is stopped and 0 is max)
    * Direction
        * Left/right arrow (switch direction)
        * Control+Left/right arrow (set direction as reverse / set direction as forward)
    * Functions
        * Numpad 0/backquote/Alt+0 (toggle lights/F0)
        * F1-F24 (toggle functions F1-F24)
        * Numpad 1-9, Alt+1-9 (toggle functions F1-F9)
        * Control+0-9 (toggle functions F10-F19, also works with Numpad)
        * Control+Alt+0-9 (toggle functions F20-F29, also works with Numpad)
    * Stopping and power
        * Shift (slow stop)
        * Spacebar (instant stop)
        * Enter (stop all locs)
        * Escape (power off/emergency stop)
        * Alt+G (power on)
        * Control+G (start autonomous operation)
        * Control+Q (gracefully stop autonomy)
        * Control+H (return locomotives home, after asking first)
* Locomotive shortcuts
    * Alt+P (apply saved function preset for current loc)
    * Alt+O (turn off all functions for current loc)
    * Alt+S (save active functions as a preset for current loc)
    * Alt+U (save current speed as a preset for current loc)
    * Alt+V (apply saved speed preset for current loc)
* Locomotive management
    * Pages
        * Comma/period, semicolon/colon, Alt+left/right arrow (cycle to previous/next loc page)
        * Alt+comma/period, Alt+semicolon/colon (jump to first/last loc page)
    * Key mappings
        * Control+F (quickly jump to/search for any locomotive)
        * Control+C (copy locomotive at currently active button)
        * Delete (clear mapping of currently active button)
        * Control+X (cut locomotive and clear mapping of currently active button)
        * Control+V (paste copied locomotive at currently active button)
        * Control+B (move copied locomotive to currently active button, clearing the button it came from)
        * Control+S (swap copied locomotive with currently active button)
        * Control+A (assign a new locomotive to the currently active button)
    * The locomotive database
        * Control+D (add a new locomotive to the database, in the Locomotive Settings window)
        * Control+E (open Locomotive Settings)
        * Control+N (open Locomotive Settings on the notes)
        * Control+R (open Locomotive Settings to change the name or address)
        * Control+L (open Locomotive Settings on the multi-unit)
        * Control+Delete (permanently delete locomotive from database)
* UI shortcuts
    * Control+M (show or hide the menu bar, where it is not part of the window's title bar, such as on a Mac)
    * Backspace/Alt+backspace, CapsLock/Alt+CapsLock (cycle through tabs)
    * Minus/plus, \[/\], '/( (previous/next accessory keyboard, or previous/next layout page on the Track Diagram tab; Control with these jumps 4 accessory keyboards)
    * Slash/question mark, < (cycle through function tabs on the locomotive panel)
* Track diagram editor
    * Editing tiles
        * Left mouse click (cut hovered tile / paste new tile)
        * Middle-mouse click (rotate hovered tile)
        * Right mouse click (show all options)
        * Control+C (copy the picked squares, or the hovered tile when none are picked)
        * Control+X (cut the picked squares, or the hovered tile when none are picked)
        * Control+V (paste tile)
        * Control+R (rotate the picked squares, or the hovered tile when none are picked)
        * Control+T (edit text of hovered tile)
        * Control+A (edit address of hovered tile)
        * Delete (delete the picked squares, or the hovered tile when none are picked)
        * Control+Z (undo)
        * Control+Y (redo)
        * Control+Enter (save changes)
    * Picking squares
        * Shift+click (pick several squares at once)
        * Shift+drag (pick a box of squares)
        * Control+M (select by dragging a box)
        * Escape (let go of whatever is held; with nothing held, close the editor)
    * What is shown
        * Control+L (show text labels)
        * Control+D (show address labels)
        * Control+K (show the grid)
    * Pages and size
        * Plus/minus, also on the number pad (next / previous page)
        * Control+I (increase diagram by 1 row and 1 column)
* Autonomy editor
    * A square's settings
        * Control+S (name the hovered square)
        * Control+N (show a station name on the hovered square)
        * Control+E (set the length of the hovered piece of track)
        * Control+B (set the hovered station's longest train)
        * Control+H (set the hovered station's home locomotive)
    * Trains and saving
        * Control+V (place the locomotive selected in the main window on the hovered station)
        * Delete (take the train off the hovered station)
        * Control+Enter (save changes; also works in Locomotive Settings, the route editor and Station Settings)
    * What is shown
        * Control+G (show track lengths)
        * Control+L (step through the station caption options)
        * Control+D (show address labels)
        * Control+K (show the grid)
    * Moving around
        * Plus/minus, also on the number pad (next / previous page)
        * Control+F (find a point by its name, on any page)
        * Control+O (open Station Settings for the hovered square, or for the finding chosen in the list)
        * Double-click a finding (open Station Settings for its station)
        * Shift+click (pick several squares at once)
        * Escape (put down an armed tool; with nothing armed, close the editor)
* Track diagram (with autonomy loaded and stopped, pointer over a station)
    * Control+X (pick up the train standing there)
    * Control+V (put it, or the locomotive selected in the main window, down)
    * Delete (take the train off)

</details>

## Requirements

* Install Java 8 or later on your computer.  If your Windows display is set above 100% (for example 125% or 150%), Java 21 draws the whole window sharp and at the right size
* Requires a Marklin Central Station 2 or Central Station 3 connected to your network and layout
* The computer running TrainControl must be on the same network as your CS2/CS3 (Wi-Fi or Ethernet)
* Your firewall must allow TrainControl/Java to access the local network
* Important: CAN broadcasting must be enabled in the CS2/CS3's settings (TrainControl shows a warning after 15 seconds if it is not)
* For fully autonomous operation, your network connection must be reliable (Ethernet or 5 GHz Wi-Fi recommended)

<details>
<summary>How to enable CAN broadcasting</summary>

**Central Station 3:**

From the upper-left corner of the CS3 main screen, click on the **System** icon.  Then click on **IP** toward the bottom of the page that is shown.

<img src="assets/network1.png?raw=true" alt="Marklin Central Station 3 System page, where network settings are opened" width="718" height="442">

Either enter a specific IP on this page, or have your router assign a static IP based on the CS3's MAC address.

In this example, the network mode is *auto (DHCP)* and the CS3 has been automatically assigned an *IP Address* of 192.168.50.25 on the local network. The *IP Gateway* and *DNS Server* are 192.168.50.1 with an *IP Network Template* of 255.255.255.0.

<img src="assets/network3.png?raw=true" alt="Central Station 3 IP settings page showing the assigned local network IP address" width="711" height="442">

Scroll down to **Settings CAN** and select *broadcast* from the dropdown.  Set the *Destination Address* to the highest allowed IP in your subnet, which usually means setting the last octet to 255.  In this case, it is 192.168.50.255.  You can ignore the warning icon shown.

<img src="assets/network2.png?raw=true" alt="Central Station 3 CAN settings page with broadcast enabled and the destination address set" width="710" height="442">

Many routers assign addresses within the 192.168.1.x range by default, so most users will need to set **192.168.1.255** here.

**Central Station 2:**

On the CS2, identical settings are found by going to the **Setup** tab in the upper-right of the main screen, then the *IP* and *CAN* sub-tabs, respectively.

---

</details>

**Limitations:**

* You must enter the Central Station's IP address the first time you run TrainControl (we recommend a static IP in your router).  Auto-detection is available, but is not guaranteed to find your Central Station.
* Central Station track diagrams can only be viewed with a CS2, or CS3 v2.5+ (local layouts can also be created and edited in TrainControl)

## Download and Run TrainControl

**Running the application (build or release JAR):**

Download the latest `TrainControl.jar` [from the releases page](https://github.com/bob123456678/TrainControl/releases).

On some operating systems you can double-click the JAR file to run it.  Otherwise, open a terminal / command prompt window, and from the directory containing TrainControl.jar, execute the following command.  You can save it in a `.sh` or `.bat` file.

```java -jar TrainControl.jar [CS2_IP_address [debug [simulate]]]```

Examples:

* ```java -jar TrainControl.jar``` (UI will prompt for IP)
* ```java -jar TrainControl.jar 192.168.50.10``` (Will attempt to connect to the Central Station at 192.168.50.10)
* ```java -jar TrainControl.jar 192.168.50.10 debug``` (Same as above, but with debug mode: extra error logging)
* ```java -jar TrainControl.jar 0 debug simulate``` (Same as above, but allows the program to run without any central station; [how to test autonomy this way](Automation.md#trying-it-out-without-a-central-station))

To run TrainControl in a language other than your computer's, add the locale flags shown below.

* ```java -Duser.language=en -Duser.country=US -jar TrainControl.jar``` (Force English locale/language)
* ```java -Duser.language=de -Duser.country=DE -jar TrainControl.jar``` (Force German locale/language)
* ```java -Duser.language=da -Duser.country=DK -jar TrainControl.jar``` (Force Danish locale/language)
* ```java -Duser.language=fr -Duser.country=FR -jar TrainControl.jar``` (Force French locale/language)
* ```java -Duser.language=pl -Duser.country=PL -jar TrainControl.jar``` (Force Polish locale/language)
* ```java -Duser.language=it -Duser.country=IT -jar TrainControl.jar``` (Force Italian locale/language)
* ```java -Duser.language=es -Duser.country=ES -jar TrainControl.jar``` (Force Spanish locale/language)
* ```java -Duser.language=nl -Duser.country=NL -jar TrainControl.jar``` (Force Dutch locale/language)
* ```java -Duser.language=sv -Duser.country=SE -jar TrainControl.jar``` (Force Swedish locale/language)
* ```java -Duser.language=cs -Duser.country=CZ -jar TrainControl.jar``` (Force Czech locale/language)

**Updating TrainControl:**

When a new version is available, the Help menu shows a "*" and a "Download Update" item that can download and install it for you.  You can also replace the JAR file by hand; make a backup first (File > "Back Up TrainControl Data...").

**Backing up and restoring your data:**

To make a backup, select "Back Up TrainControl Data..." from the File menu.  This saves a single zip file in the `tc_backup` folder with your locomotives and their icons, keyboard mappings, routes, and, for a layout stored on your computer, its track diagrams and autonomy setups.

If your track diagram is on the Central Station, TrainControl offers to download it first so that it is included.  On a CS3, the backup also includes the Central Station's own locomotive, route and accessory data.

To restore, select "Restore from Backup..." from the File menu and pick the zip file.  TrainControl shows what will be replaced, saves your current data as a backup whose name ends in `before-restore`, restores the backup, and closes.  Start it again to use the restored data.  To undo a restore, restore the `before-restore` file.

You can also restore by hand: close TrainControl, unzip the archive next to the JAR file, and start TrainControl again.  `LocDB.data` and `UIState.data` go next to the JAR; the layout folder can go anywhere, and you select it with "Open Layout...".

## Support TrainControl

TrainControl is free, with no ads or locked features.  I develop it in my spare time, so if you enjoy using it, please consider buying me a coffee.

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

## Building from Source

Requires JDK 8 and the following libraries:

* org.json (json-20260814.jar)
* com.formdev.flatlaf.FlatLightLaf (flatlaf-3.7.2.jar)
* jcommander-1.69.jar, testng-6.14.3.jar (for unit tests only)

```ant -f /path/to/project/ -Dnb.internal.action.name=rebuild clean jar```

## License & Contact

TrainControl was created and is maintained by Adam Oest.

Feedback and suggestions are welcome at [traincontrol@adamoest.com](mailto:traincontrol@adamoest.com).

This is free software released under the GNU General Public License v3.

No copyright claim is made to any Central Station icons rendered during the use of this program.

Tab icons provided by Freepik.

## Changelog

* v3.1.8
    - New Features
        - Autonomy
            - Tick `Skip Missed Sensors` under `Preferences` > `Autonomy` to let a train carry on when one sensor misses it and a later one on its route sees it.  A stray trip of a later sensor counts too, so it is off by default.
            - On an s88 double curve, only the curve with the sensor contact is now a station.  Trains pass along the other curve without stopping, even with the square out of service.
            - A train placed on that other curve must be placed again before autonomy can start, and a timetable stops at an entry that ends there.  Other settings saved for that curve are removed the next time you save.
            - The arrows showing where trains may arrive are now all one size and clear of the rails and station names.  `Station Arrivals` in the autonomy editor shows them only where a way in is closed.
            - Ctrl+H over a station in the autonomy editor opens `Home locomotive` in its `Station Settings`.  Choose `Another Locomotive...` there to search all your locomotives.
        - Interface
            - You can rearrange the pages of the locomotive keyboard: drag a page's tab, or right-click it and choose `Move Page Left` or `Move Page Right`.
            - Messages are shorter and clearer in every language.  Some options have new names: `Blacklist` and `Whitelist` are now `All except` and `Only`, `Unavailable while` is now `Closed while occupied`, and `Path Debugging` is now `Check Paths`.
            - TrainControl is now available in Czech.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where another train could be sent over a train's cars when that train had gone on to its next station, come through a station where trains may turn, been turned where it stands, or been placed by hand in autonomy.
            - Fixed a bug where the track under a train's last cars was not kept clear when the train was almost as long as its loop, its length was raised after it arrived, or a configuration was loaded or unloaded while it was moving in autonomy.
            - Fixed a bug where a train kept driving, or never set off, and its track stayed reserved when TrainControl ran into an error during a trip in autonomy.
            - Fixed a bug where a paused train was set going again when you pressed `Cancel` in the autonomy editor, or deleted or moved a square in the track diagram editor.
            - Fixed a bug where changes to the settings and the timetable on the Auto tab were undone when you deleted or moved a square in the track diagram editor.
            - Fixed a bug where a train lost its place, its home and its timetable entries when an error ended its trip during `Execute Timetable`.
            - Fixed a bug where a guard signal was green in front of a standing train when another train had set it, or had just left, in autonomy.
            - Fixed a bug where a train could leave before a switch was set when that switch had been thrown the other way just before in autonomy with `Path Integrity Validation` on.
            - Fixed a bug where a standing train lost the side it came in by when the train before it at that platform reached its destination with `Atomic Routes` off in autonomy.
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
            - Fixed a bug where "Pending Start" was shown in English in every language on the `Timetable` tab.
            - Fixed a bug where TrainControl asked you to add locomotives, instead of saying which setting was wrong, when you pressed `Start Autonomous Operation` with an error in the saved autonomy setup.
            - Fixed a bug where a message said a configuration was imported, although it could not be saved, when you imported it from the `Autonomy` menu.
            - Fixed a bug where the wrong reason was given when `Return Home` could not bring a train home in autonomy.
            - Fixed a bug where items such as `Clear All Track Lengths` did nothing when another page was opening in the autonomy editor.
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
            - Fixed a bug where autonomy could send a train into an occupied station, or start new trips too soon, when a CS3's network connection was lost during a run.
            - Fixed a bug where a train could be sent into an occupied station when the connection to a CS3 had just come back in autonomy.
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
            - Fixed a bug where `Turn On All Lights` did nothing when a key was cleared in the locomotive keyboard.
            - Fixed a bug where a function button showed the last locomotive's icon when you changed locomotives in the main window.
            - Fixed a bug where the message about having no locomotives appeared twice when you changed the locomotive of an empty key in the locomotive keyboard.
            - Fixed a bug where TrainControl asked for a name or offered a sync when you used Quick Find by key or `Sync Full Function State` with no locomotives in the `Locomotives` menu.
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
            - Fixed a bug where a station lost its name, settings and train when you cut it and pasted it on another page, or opened another page before pasting it back, in the track diagram editor.
            - Fixed a bug where a cut station's name and settings were removed without a message when you built on its empty square in the track diagram editor.
            - Fixed a bug where a station's closed sides, and the way its train faces, were wrong or lost when you rotated its track in the track diagram editor.
            - Fixed a bug where the direction of a one-way or closed track spread to the track beside it when you rotated it in the track diagram editor.
            - Fixed a bug where a train disappeared from its station when you rotated track and pressed `Undo` in the track diagram editor.
            - Fixed a bug where what you had cut or copied was forgotten when you pressed Control+X or Control+C over a blank square in the track diagram editor.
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
            - Fixed a bug where track diagram windows stayed in memory when you closed them.
            - Fixed a bug where elements TrainControl does not know were saved one square off when you had undone a shift in the track diagram editor.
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
* v3.1.6 [12/07/2026]
    - New Features
        - Autonomy
            - `Station Settings` can now show what's allowed for the locomotives you pick: click the pencil beside `Information for`, over the table.
            - A guard signal now stays when you delete or move its square on the diagram.  Each guard's row shows where its signal is on the track diagram.
            - You can now use `Pick on the Diagram...` for where a train's tail reaches back to from the track diagram's right-click menu and its `Station Settings`, too.
            - Messages about adding or removing a guard signal now open over its window, name the signal by its number and square, and say which other station it already guards.
            - Lists of home locomotives are now in alphabetical order.
            - A grayed pencil in `Station Settings` now says why when you hover over it.
        - Interface
            - The `Keyboard` tab has a cleaner layout, with taller keys and the chosen address range filled in blue.  The `MM2`/`DCC` choice and the count buttons are at the bottom.
            - The track diagram now opens at the size you last chose in the `Layout` tab's size list.
            - The tooltips of `Start Autonomous Operation` and `Graceful Stop` now name their shortcuts, Ctrl+G and Ctrl+Q.
        - Automation API
            - Programs can now read, change and save `Station Settings`, guard signals and the autonomy settings.
    - Bug Fixes
        - Autonomy
            - Improved input validation on the `Maximum train length` box in `Station Settings`, and on the `Train Length` box on the `Autonomy` tab of `Locomotive Settings`.
            - Fixed a bug where trains could start when `Station Settings` was open on the track diagram, or the `Autonomy` tab of `Locomotive Settings` had unsaved changes.
            - Fixed a bug where the trains did not stop when you pressed `Graceful Stop` right after `Start Autonomous Operation`.
            - Fixed a bug where autonomy and the timetable could both run at once when you pressed `Start Autonomous Operation` and `Execute Timetable` at almost the same moment.
            - Fixed a bug where `Return Home` or `Start Autonomous Operation` could still be clicked for a moment when you had started a run.
            - Fixed a bug where the track diagram's `Station Settings` stayed open behind the autonomy editor when you opened the editor from it or while it was open.
            - Fixed a bug where an `Exit guard signal` stayed green over a train that had come in past it when trains arrived at the station from both ends in autonomy.
            - Fixed a bug where a change was still saved when you pressed `OK` in the guard signal, `Unavailable while` or locomotive windows after a run had begun.
            - Fixed a bug where `Station Settings` could grow one line taller after it opened, or be made so narrow that its settings were cut off.
            - Fixed a bug where TrainControl could stop responding for a moment when the locomotive list refreshed on the `Autonomy` tab.
        - Central Station
            - Fixed a bug where a route could fire by itself on an old sensor change when TrainControl connected to a Central Station 3 at startup.
        - Routes
            - Fixed a bug where the route editor would not open when the layout editor was open.
        - Interface
            - Fixed a bug where some track pieces showed no picture, and some three-way switch settings were not translated, when the computer's language was Turkish.
        - Automation API
            - Fixed a bug where some route commands in capital letters were refused when a program read them.
    - Notes
        - If you go back to 3.1.5 or older, a guard signal set by its address alone is kept but not switched there.  It works again in 3.1.6.
* v3.1.5 [12/05/2026]
    - New Features
        - Autonomy
            - The guard signal and `Unavailable while` windows now open over `Station Settings`.  While you pick on the diagram, a right-click or Escape brings the window back.
        - Interface
            - On the `Functions` tab of `Locomotive Settings`, tick `Preset` and press `Save` to store a preset; the `Save Active Functions as Preset` button is now only on the key menu.  The arrow that clears the preset is in the `Preset` heading.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a locomotive's status line was cut off when the window was small on the `Autonomy` tab.
            - Fixed a bug where `Station Settings` flickered, or its `May arrive from` boxes stood far apart, when you opened it.
            - Fixed a bug where a click could change a track's direction, or the prompt disappeared, when you picked a guard signal or an `Unavailable while` station on the diagram.
            - Fixed a bug where no train could be started, sent home or moved when you stopped the trains to load a configuration that then could not be loaded.
            - Fixed a bug where `Return Home` or `Execute Timetable` ran anyway, or TrainControl said a stop was already requested, when you used `Gracefully Stop Autonomy` as they were starting or while a train you sent by hand was running.
            - Fixed a bug where a train could set off over a switch that was about to be thrown the other way when an earlier journey ended with its commands still waiting in autonomy.
            - Fixed a bug where the list of renamed locomotives was cut off when you closed TrainControl while autonomy files could not be saved.
            - Fixed a bug where a train could be moved, removed or placed when you pressed Delete, Ctrl+V or Escape while picking on the diagram or dragging a train in the autonomy editor.
            - Fixed a bug where a click could start a `One-Way Run`, drag a station name away or close the editor when you picked a guard signal or an `Unavailable while` station in the autonomy editor.
        - Interface
            - Fixed a bug where the `Preset` column did not show a preset saved with Alt+S or the key menu, and `Save` then stored the wrong ticks, when `Locomotive Settings` was open on the `Functions` tab.
            - Fixed a bug where some buttons were shorter than the others on the `Layout` and keyboard tabs when you ran TrainControl on a newer Java version.
        - Track Diagram
            - Fixed a bug where a click that closed a right-click menu also changed the square under it, or started dragging, in the track diagram editor or the autonomy editor.
* v3.1.4 [12/03/2026]
    - New Features
        - Autonomy
            - In `Station Settings`, with `Different per side` ticked, the `Trains can stop here` list is grayed out for a side trains cannot arrive from.
            - Hovering over the grayed `Simulate` box in `Autonomy Settings` says how to start simulation mode.
        - Routes
            - Route commands spell out `Locomotive` in full, so `Loc. Stop & Reverse Direction` is now `Locomotive Stop & Reverse Direction`.
        - Interface
            - Right-click the name, picture or function buttons of the locomotive you are driving, or click its wrench, for one menu: `Change Locomotive...`, `Edit Locomotive...`, `Edit Functions...` and `Change Icon...`.  A locomotive button's menu starts with the same first two items.
            - The `Log` tab has a `Search` box that shows only the lines containing your text.  Escape clears it.
            - Tick `Show Counts` on the accessory keyboard to see on each key how many times its accessory has been switched.  `Reset Counts` sets every count back to zero after asking.
            - The keyboard tab shows the Central Station's IP address after its connection type, for example (UDP, 192.168.1.50).
            - Hovering over the page name above the locomotive's name shows the page's number and full name when they are not already shown.
            - Switching pages on the keyboard tab is faster.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where autonomy could forget a train's place, home and timetable rows when you renamed its locomotive while the setup's files could not be saved.
            - Fixed a bug where the `Autonomy` menu told you to download a new copy of the track diagram when the layout folder could not be read.
        - Interface
            - Fixed a bug where the wrench next to a function's icon showed no hand pointer when you pointed at it in the `Functions` tab of `Locomotive Settings`.
            - Fixed a bug where a locomotive's name could be split across two lines in messages that list locomotives.
            - Fixed a bug where most windows used a plain font instead of your system's font when you ran TrainControl on Linux or macOS.
            - Fixed a bug where parts of `Locomotive Settings` or `Station Settings` were cut off when you made the window too short.
            - Fixed a bug where open page windows switched to unrelated pages when you used `Sync Database w/ Central Station` after an unreadable layout folder became readable again.
        - Central Station
            - Fixed a bug where the `Starting TrainControl...` window took up to 17 seconds to appear when the Central Station was slow to respond.
* v3.1.3 [11/30/2026]
    - New Features
        - Autonomy
            - In `Station Settings`, tick `Different per side` to set `Allowed trains` separately for each side trains arrive from.
            - In `Station Settings`, a red X beside a pencil resets that setting to its default, after asking.
            - In simulation mode, `Simulate` in `Autonomy Settings` is always on, so starting autonomy no longer asks about it.
        - Routes
            - Routes can include `Loc. Stop & Reverse Direction`, which stops a locomotive and reverses it, whichever way it is facing.
        - Interface
            - The `Log` tab has `Info`, `Warnings` and `Errors` checkboxes to show or hide each type of message, and keeps five times as many lines.  `Export Log...` saves only what is shown.
            - The Central Station's response time in the lower right shows times over one second in full (for example `4500 ms`) and over ten seconds as `>10 s`.
            - When the Central Station stops responding, a spinning red icon shows `Reconnecting...` while TrainControl reconnects.  Without a connection it shows `Not Connected`, and in simulation mode `Simulation Mode`.
            - In simulation mode, the start button and the track diagram's right-click menu say `Simulate Autonomous Operation`, and `Echo Sent Commands` stays on.
            - `Cancel` stops a sync that is still waiting for the Central Station and leaves everything unchanged.  If you cancel `Switch to Central Station Layout` or `Download Central Station Layout Files...`, you stay on your current layout.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a new autonomy setup did not start with the default settings when you set up autonomy for a layout for the first time.
            - Fixed a bug where a renamed locomotive was lost from the autonomy setup when you quit TrainControl while one of the setup's files could not be saved.
            - Fixed a bug where `Station Settings` kept showing the old choices when you used Undo or Redo in the autonomy editor.
        - Routes
            - Fixed a bug where speed and direction commands for one locomotive were merged when you used `Capture from the layout` in the route editor.
            - Fixed a bug where a new command was not selected and scrolled into view when you used `Add Command` or `Capture from the layout` in the route editor.
        - Central Station
            - Fixed a bug where the question asking for the Central Station's address could fall behind other programs when you started TrainControl without a connection.
            - Fixed a bug where TrainControl kept running when you closed its window while it was still connecting at start-up.
            - Fixed a bug where the previous layout's track diagram came back with no page selected when you used `Sync Database w/ Central Station` after `Switch to Central Station Layout` failed.
            - Fixed a bug where a multi-unit sharing another locomotive's address was offered that locomotive's name when you used `Sync Database w/ Central Station`.
            - Fixed a bug where locomotives set to `Ignore` were listed again when you used `Sync Database w/ Central Station`.
        - Interface
            - Fixed a bug where the main window opened in the top left corner of the screen when TrainControl started for the first time or with `Remember Window Locations` unticked.
            - Fixed a bug where the locomotive picture's tooltip sometimes did not show when you hovered over it with the power on.
            - Fixed a bug where the main window could cover the layout editor or the `Sync failed` message when `Window Always on Top` was ticked.
            - Fixed a bug where the guard signal windows could fall behind the editor when you picked a guard signal in `Station Settings`.
            - Fixed a bug where the route list could be left partly drawn, or a route's right-click menu would not open, when a sync or `Enable Auto Execution` changed a route in the `Routes` tab.
            - Fixed a bug where locomotive keyboard shortcuts did nothing when you had clicked into the text of the `Log` tab.
            - Fixed a bug where some labels were cut off when you used TrainControl on Linux, or the `Autonomy Settings` page in Spanish, French, Italian or Polish.
    - Notes
        - If you go back to 3.1.2, a route step `Loc. Stop & Reverse Direction` runs as a change of direction to forward, and per-side `Allowed trains` lists are ignored in favor of the station's single list.
* v3.1.2 [11/27/2026]
    - New Features
        - Autonomy
            - In the `Station Settings` picture, click the station to change `May depart`, or click an arrow to change that track.  You are offered `Up to Next Station` or `Only Clicked Track` when the line further on points the other way.
            - A station's `Priority` is now `Importance`: a higher number is preferred, and a negative one makes the station a last choice.
            - `Manage Configurations` has `Save As...` to copy the current configuration with its trains and timetable, and `New Configuration...` now starts blank.
        - Locomotive Control
            - `Sync Database w/ Central Station` lists in one table every locomotive the Central Station has renamed or given another address, and changes only the rows you answer.  The `Locomotives` menu shows `*` until you do, and automatic syncs no longer change addresses.
            - `Import from CSV...` asks what to do with locomotives that may already be here under another name: `Merge`, `Replace`, `Keep Both` or `Ignore`.
        - Interface
            - The lower right of the main window shows how quickly the Central Station answers, in green, yellow or red.  The line beside `Primary Keyboard Controls` names the station and its firmware.
            - Windows reopen where you left them, page windows included.  Untick `Remember Window Locations` under `Preferences` to turn this off.
            - Long messages wrap to fit the screen, and many are shorter and clearer.
            - The `Log` tab marks warnings with a yellow triangle and errors with a red one.
            - The pointer is a hand over the X that removes a guard signal and over the accessory keyboard's red and green halves.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where page windows stopped showing routes and trains when you used `Stop Using Autonomy` or switched configurations.
            - Fixed a bug where the `Station Settings` picture left out some of the station's arrows, depending on the track diagram's display settings.
            - Fixed a bug where a train on track with only one way out did not show that direction on its caption, and `Change Direction` offered both ways.
            - Fixed a bug where a negative maximum number of active trains was not read as no limit, and a damaged file gave no clear message, when you loaded an autonomy file.
        - Locomotive Control
            - Fixed a bug where a locomotive already in a multi-unit could head another one when you set up a multi-unit.
            - Fixed a bug where a second copy of a locomotive that heads a multi-unit appeared at the next sync when you renamed it.
            - Fixed a bug where nothing told you that the autonomy files could not be updated when you renamed a locomotive.  A message now offers `Retry`.
        - Interface
            - Fixed a bug where train icons vanished from the track diagram and page windows when an editor closed soon after the page windows opened.
            - Fixed a bug where file windows such as `Export to CSV...` opened behind TrainControl and locked every window when `Window Always on Top` was ticked.
            - Fixed a bug where a second window opened when you canceled the Save window of `Export to CSV...` or `Export Routes...`.
            - Fixed a bug where your current layout was not kept, and no message appeared, when you opened, created, downloaded or synced a layout that could not be read.
            - Fixed a bug where no warning appeared when a sync read only part of the Central Station's data.
            - Fixed a bug where a square that links to another page showed that page's name as an address when `Show Addresses` was ticked.
            - Fixed a bug where pictures were blurry, and some addresses, station names and arrows were cut short or hidden, when you used Java 21 with Windows display scaling above 100%.
* v3.1.1 [11/21/2026]
    - New Features
        - Java 21
            - TrainControl runs on Java 21, which draws the whole window sharp at Windows display scaling above 100% (for example 125% or 150%).  Java 8 keeps working as before.
            - The Large track diagram has new, finer squares.
            - On any Java newer than 8, the file chooser's `Look In` list works, and settings are kept when the folder path has a non-English letter.
        - Autonomy
            - Ctrl+G starts autonomy, Ctrl+Q stops it gracefully, and Ctrl+H sends every locomotive home after asking.  In the autonomy editor, Ctrl+V places the selected locomotive on a station and Delete takes its train off.
            - `Test a path` and `Why not Moving?` now list the destinations in a table, and show in purple a path only you can send a train along.  The `Path Type` choice is gone.
            - The autonomy editor's list of things to look at agrees with `Test a path` about which stations can be reached.
            - The `Station` preset lets trains run through, while `Terminus` and `Parking` untick `Trains can pass through`.  Full autonomy never chooses a `Parking` station, and a small white dot marks a station trains must stop at.
            - Untick `Grayed-out Icons` under `Visible Elements` in the autonomy editor to hide the squares autonomy ignores.
            - `Station Settings` shows an `*` on `Advanced` when a setting under it has been changed.  The `Maximum train length` box has arrows and shows `Any` at 0, and hovering over `Some trains` explains each condition.
            - `Debugging Tools` is now `Path Debugging`, and the filter box sits below the list of `Things to look at`.
        - Locomotive Control
            - `Sync Database w/ Central Station` is now in the `Locomotives` menu and first asks about locomotives renamed at the Central Station.  `Check for Renamed Locomotives` is gone.
        - Interface
            - Ctrl+Enter saves in the editors, `Locomotive Settings` and the route editor, and is `Done Editing` in `Station Settings`.
            - On Java 8, the pointer over links and buttons is a smooth, bold hand.
            - The Layout tab's `All` button opens its windows about twice as fast.
            - In simulation, a red triangle in the lower right of the main window reminds you that TrainControl is not connected to a Central Station.  The yellow triangle for a Central Station that is not answering is now there too.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a page left out of autonomy was drawn as an empty grid when `Grayed-out Icons` was unticked in the autonomy editor.
            - Fixed a bug where a train you had paused or set going went back when you pressed `Cancel` in the autonomy editor.
            - Fixed a bug where a train was not recorded where it stopped, and its destination stayed taken, when its journey failed partway in autonomy.
            - Fixed a bug where `Station Settings` stayed in the way when you picked a train's tail on the diagram.
            - Fixed a bug where unticking the `Autonomy Controls` box did not hide the trains' orange lines, or ticking it did not show the trains at once, on the track diagram.
            - Fixed a bug where the picture in `Station Settings` left out an arrow beside the station, showed arrows it did not need or was partly faded.
            - Fixed a bug where the `Start Autonomous Operation` button ran past the track diagram's right edge.
        - Central Station
            - Fixed a bug where a train's stop (speed 0) could be lost when a CS3 stopped answering.
            - Fixed a bug where a route a sync had replaced was no longer armed, and an armed S88 route could fire on a late sensor answer, when you synced.
            - Fixed a bug where a sync hung when a station picture never arrived.
            - Fixed a bug where a locomotive did not show as stopped in TrainControl when you stopped it on a CS3.
        - Locomotive Control
            - Fixed a bug where what you typed was thrown away without asking when you pressed `Cancel` in `Locomotive Settings`.
        - Interface
            - Fixed a bug where menus were smaller than the rest of the window's text at 100% display scaling.
            - Fixed a bug where the uncoupler square was lopsided on the track diagram.  The turntable square is also redrawn, with eight tracks leading out of it.
            - Fixed a bug where a new route item did not start at address 0 in the route editor.
            - Fixed a bug where page windows lost their addresses when you edited the layout while `Show Addresses` was ticked.
            - Fixed a bug where `Open Layout` and `Recent Layouts` replaced the current layout when the folder you chose had no pages.
            - Fixed a bug where messages about autonomy used different words for it in some translations.
    - Notes
        - A station set up with 3.1.0's `Terminus` or `Parking` preset keeps letting trains run through until you press `Terminus` or `Parking` again in `Station Settings`.
* v3.1.0 [11/15/2026]
    - New Features
        - Locomotive Control
            - `Locomotive Settings` replaces the separate dialogs with one window of tabs: `Basic Settings`, `Functions`, `Notes`, `Multi-Unit` and `Autonomy`.  Open it with Ctrl+E or from the key menu.
            - The `Functions` tab lists every function in one table.  The `Autonomy` tab has the train length, `Reversible`, and the departure and arrival functions.
            - `Add Locomotive...` (Ctrl+D) opens the same window, and a warning shows when another locomotive uses the address.
            - The window opens grayed out while autonomy runs or the locomotive is moving, though you can still save presets.
            - A locomotive in a multi-unit shows the unit's name as a link on its `Multi-Unit` tab.
            - With the power off, hovering over a locomotive's picture shows a wrench that opens its settings.
            - `Import from CSV...` reads a file saved by `Export to CSV`.  It adds new locomotives and merges the ones you have, after showing what will change.
            - `Save Current Speed as Preset` (Alt+U) also sets the speed autonomy uses.
        - Autonomy
            - `Station Settings` puts all of a station's settings in one window (right-click menu or Ctrl+O), with `Trains can stop here` and `Trains can pass through` boxes and a `Train Placement` tab for the train standing there.
            - `Mass Edit...` under `Station Tools` changes several stations at once.
            - A station's right-click menu groups the train items, such as `Change Direction`, `Change Arrived From` and `Is Active`.  Every square's menu starts with its name and `Station Settings...`.
            - In the autonomy editor, you can place the selected locomotive from a station's menu, drag a train between stations, filter `Things to look at`, and use `Find a Point...` (Ctrl+F).
            - You can send a standing train while another one is still on its way.  No new trips start while the CS3 connection is down.
            - `May depart` shows the only way out at a dead end, and the setup check warns about directions that leave trains no way out.
            - `Closed - No Trains` is gone: untick `Trains can stop here` or press `Off`.
        - Track Diagram
            - The track diagram editor has icons to add, duplicate, rename, delete and move pages, and `Manage Pages` is now `Tools`.  Page links keep working when pages are renamed or moved.
            - Ctrl+R rotates the squares you have picked, and diagrams draw faster and flash less.
        - Central Station
            - TrainControl connects to a CS3 over TCP and switches to UDP if that fails or the connection drops.  A CS2 still uses UDP, and a warning shows while the Central Station isn't answering.
            - Startup and sync with a CS3 read every sensor's state, so the track diagram shows them as they are.  S88 routes wait until every sensor has reported.
            - `Download Central Station Layout Files...` asks before replacing a layout and no longer freezes the window.
            - When the Central Station cuts the track power after a short circuit, TrainControl shows the power as off and names the output that tripped.
            - A failed sync says what went wrong, with `Retry`.  A CS3 sync skips what it can't read instead of failing.
        - Interface
            - `Layouts` > `Manage Pages...` is now `Edit/Add Pages...` and replaces the `Edit Layout Page` menu.  `Show Current Layout Folder` is under `Recent Layouts`, and the layout in use is marked `(in use)`.
            - `Hide Hover Tooltips` on the `Preferences` menu hides tooltips and the shortcut keys in menus.
            - The accessory keyboard has 16 tabs of 128 addresses, each key with a red and a green half.  `Export Counts` saves how often each was used.
            - The log shows the time of each line, and `File` > `Export Log...` saves it.
            - `File` > `Change Central Station IP Address...` sets the address for the next start.
            - Click an (i) to read its explanation at once, and menu items show their shortcut keys.
            - Grayed menu items say why when you hover over them.
            - The `Preferences` menu is rearranged, keeping your settings.  The `Help` menu has the guides, `Check for Updates Now`, `View Releases` and `About TrainControl`, and `Routes` has `New Route...`.
            - An `All` button after the Layout tab's S, M and L buttons opens every page in its own window.  Where the menus are in the title bar, `Window Always on Top` is on the Keyboard tab.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where `Return Home` could find a different plan on another computer.  It may now take up to about 15 seconds on a crowded layout.
            - Fixed a bug where a train was not put back where it stood, or a pause or timetable entry was lost, when you pressed `Cancel` in the autonomy editor.
            - Fixed a bug where you could sync or switch layouts, which `Cancel` could not undo, when an editor was open.
            - Fixed a bug where trains could run past their stops when the command window stopped showing output.
            - Fixed a bug where `Path Integrity Validation` stopped the train when the Central Station was busy.  It now waits up to 30 seconds.
            - Fixed a bug where a train's destinations were not in reading order in the right-click menu (ParkingTrack10 before ParkingTrack4).
        - Locomotive Control
            - Fixed a bug where Ctrl+B did not move the copied locomotive to the active button.
            - Fixed a bug where the decoder type could change when you saved a new address for a locomotive.
        - Track Diagram
            - Fixed a bug where S88 squares showed no tooltip on the track diagram.
            - Fixed a bug where page windows showed old pages when you synced, renamed a page or switched layouts.
        - Central Station
            - Fixed a bug where TrainControl looked stuck when you used `Auto-Detect` at start-up.  It now shows which networks it is searching.
            - Fixed a bug where a file that arrived cut off was used, and names with umlauts or accents showed wrongly, when TrainControl read data from the Central Station.
            - Fixed a bug where a moving locomotive could get a new address when you synced, and `Check for Renamed Locomotives` missed one renamed at the Central Station.
        - Interface
            - Fixed a bug where questions and messages did not open over the window you were working in.
            - Fixed a bug where `Restore from Backup` and `Open Layout...` accepted a folder that isn't a layout, and a backup holding an empty file could replace yours.
            - Fixed a bug where TrainControl did not say which file could not be saved when you closed it.  It now asks you to `Retry` or `Exit Without Saving`.
            - Fixed a bug where a backup did not name a file it couldn't read, and could be left half written.
            - Fixed a bug where TrainControl sometimes stopped with an error at start-up.
    - Notes
        - The first time you open a layout saved by an earlier version, TrainControl updates its page links and keeps a `.bak` copy of each page it changed.  A layout and a setup saved by 3.1.0 still open in 3.0.8.
        - A station set to `Closed - No Trains` in an earlier version stays closed, and `May depart` shows no choice for it until you pick one.
        - For developers: `MarklinControlStation.saveState(boolean)` and `ViewListener.saveState` now return the reason a save failed, or null, so Java code compiled against an older jar must be recompiled.
* v3.0.8 [11/04/2026]
    - New Features
        - Central Station
            - Syncing with a CS3 reads the position of every two-position switch and signal, so one thrown while TrainControl was closed shows correctly.
        - Interface
            - TrainControl starts a little faster, and syncing with a CS3 is faster.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where `Save Changes` and `Cancel` were cut off when you made the autonomy editor very short.
        - Track Diagram
            - Fixed a bug where the red arrows on a curved S88 sensor were hard to see on the track diagram.
            - Fixed a bug where a switch and a signal sharing an address did not change together on the track diagram.
            - Fixed a bug where a square could control the wrong accessory when a CS3 had an MM2 and a DCC accessory at the same address.
        - Central Station
            - Fixed a bug where locomotive pictures stored outside the CS3's standard folders did not show.
    - Notes
        - Saving a track diagram page now records each accessory's protocol, MM2 included.
* v3.0.7 [11/02/2026]
    - New Features
        - Routes
            - In the new route editor, commands and conditions work alike: drag rows by their handle, use Alt+Up and Alt+Down, or right-click to insert, move, duplicate or delete.  `Undo` and `Redo` (Ctrl+Z, Ctrl+Y) work in both lists.
            - Conditions sit in outlined groups.  Click a group's rule to choose `All of these must be true` or `At least one must be true`, and use `Group Selected`, `Ungroup` and `Split Here` to build the groups.
            - On the Routes tab, with the track power off, each route shows a wrench that opens it for editing.
        - Autonomy
            - In the autonomy editor, `Test a path` and `Why not Moving?` outline what you can click in orange, and their answers stay on screen until you close them.
            - `Why not Moving?` names every station the train can go to.
    - Bug Fixes
        - Routes
            - Fixed a bug where a value typed into a cell was lost when you pressed `Save` in the route editor.  `Cancel` now asks before throwing it away.
        - Autonomy
            - Fixed a bug where `Why not Moving?` colored a station purple when the train could not be sent there by hand, and listed a reachable station as unreachable.
* v3.0.6 [10/30/2026]
    - New Features
        - Autonomy
            - In the autonomy editor, what you can click is marked in blue while `Test a path` or `Why not Moving?` is on.
            - `Why not Moving?` colors stations green where the train can go now, gray where it can't right now, and purple where autonomy will never choose it.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a message across the bottom of the autonomy editor's diagram hid its last row.
        - Interface
            - Fixed a bug where long folder paths made the `Recent Layouts` menu very wide.
            - Fixed a bug where the icon file chooser opened when you right-clicked a locomotive's picture with the power on.
* v3.0.5 [10/29/2026]
    - New Features
        - Interface
            - The Stats tab's `Usage Graph` is a new chart: show 7 days, 30 days, 90 days, a year or everything, page back and forth, and hover over a bar to see its hours and most-run locomotives.
        - Track Diagram
            - `Add Blank Page` suggests a name, such as `New Page 1`.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where text labels flashed in black when the editor switched to `Autonomy Setup` with `Text Labels` off.
        - Interface
            - Fixed a bug where an error appeared when you typed a bracket or other symbol in the Stats tab's filter.
            - Fixed a bug where the usage graph counted a multi-unit's running time twice.
            - Fixed a bug where `Quick Find Locomotive` skipped a locomotive's key or went to an old one when you had remapped keys.
        - Routes
            - Fixed a bug where only one of the selected conditions was removed when you chose `Delete` in the route editor's right-click menu.
        - Track Diagram
            - Fixed a bug where the editors' `Text Labels` box also hid text in the main window, pop-up windows and saved pictures.
* v3.0.4 [10/26/2026]
    - New Features
        - Interface
            - `File` > `Restore from Backup` restores a backup made with `Back Up TrainControl Data...`.  It first saves your current data as a backup ending in `before-restore`; start TrainControl again to use the restored data.
            - `Layouts` > `Recent Layouts` lists the last five layouts you opened.
            - Messages and tooltips are shorter in every language, and long lists in popups scroll.
        - Routes
            - Right-click a condition, or an `and` or `or` line, to insert, move, indent or delete it.  Right-click below the list to add one.
        - Track Diagram
            - The layout editor has a `Manage Pages` menu to add, rename, duplicate, delete or combine pages.
            - `Save Current Track Diagram as a Picture...` offers Small, Medium and Large.
    - Bug Fixes
        - Updates
            - Fixed a bug where `Help` > `Download Update` stopped working because GitHub had started refusing it.
        - Autonomy
            - Fixed a bug where a train did not start facing the way it stands at the station when you used `Test a path`.
    - Notes
        - On 3.0.3 or older, download 3.0.4 by hand from the releases page.  `Download Update` works again from 3.0.4 on.
* v3.0.3 [10/25/2026]
    - New Features
        - Locomotive Control
            - The locomotive icon window has a `Clear Local Locomotive Icon` button.
        - Routes
            - Shift-click several conditions to indent or outdent them together.  Moving a condition moves it past a whole group.
        - Autonomy
            - Notices float over the bottom of the autonomy editor's diagram, and an X hides each one.
            - While autonomy or a route runs, a refused edit says why, and so does a grayed-out item when you point at it.
            - `Name Everything...` and `Rename...` refuse a name another station or sensor already has.
        - Automation API
            - The API guide links six short example programs, one for each common job.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where the previous layout's trains stayed in memory when you opened another layout.
            - Fixed a bug where no message said that trains can only be placed at stations when you pasted one onto another square.
            - Fixed a bug where a train was not saved when you used `Place` on a station that no train can leave.
        - Routes
            - Fixed a bug where the route editor did not show switch, signal and sensor settings in your language.
        - Automation API
            - Fixed a bug where the full autonomy example in the API guide did not run as written.
* v3.0.2 [10/18/2026]
    - New Features
        - Autonomy
            - Right-click `Return Home` to choose `Run Trains to Their Homes`, or `Place All Trains at Their Homes`, which puts each train on its home in the setup without moving it.
            - The autonomy editor has a `Text Labels` box, and its `Station Labels` list offers Station Names, Standing Locs, Home Locs and Hide.
            - The setup check warns when two sensors on one page share an address or track squares point opposite ways, and the One-Way tool sets a whole stretch.
            - `Create New Layout` starts from a small sample with two stations, ready to try.
        - Routes
            - A turning mark shows which routes are running, and a message that has to wait names the route.
            - A condition can ask whether an autonomy train is not at a sensor.
        - Track Diagram
            - Tunnel, link and signal icons are clearer, and new track placed in the editor turns to join the track beside it.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where locomotives missing from your database stayed in the autonomy setup.  They are now taken out when it loads, and a popup names them.
            - Fixed a bug where direction arrows on switches and slips did not fully decide which way trains run.  Older setups are corrected when they load.
            - Fixed a bug where you could change the setup, start autonomy or send a train when a route was still running.
            - Fixed a bug where `Return Home` said every train was home when some were paused.
            - Fixed a bug where a locomotive was not turned around in the autonomy setup when a route had turned it around.
            - Fixed a bug where the track diagram and the autonomy editor drew different direction arrows.
* v3.0.1 [10/13/2026]
    - New Features
        - Updates
            - `Download Update` can install the new version: it backs up your data, keeps the old version beside it, and restarts TrainControl.
        - Locomotive Control
            - The active locomotive's key, page and decoder are shown above its name.  `Show Page Numbers` in the Preferences menu shows each page's number on its tab.
        - Autonomy
            - Bulk Tools can activate or deactivate all trains, and a station's name can appear on more than one page.
        - Documentation
            - The autonomy guide explains how to try a setup in simulation, without a Central Station.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a station's exit guard signals did not turn green when a train left it.
            - Fixed a bug where a paused train was set going again when another train's settings changed on the Auto tab.
            - Fixed a bug where some controls were hidden when you made the autonomy editor small at display scaling up to 175%.
            - Fixed a bug where a train did not face along its track, and its tail was drawn under the switches behind it, when it stood on a square with no way out.
        - Central Station
            - Fixed a bug where TrainControl did not say why the Central Station's data could not load at startup.  It now offers to try again.
            - Fixed a bug where TrainControl forgot your Central Station's address when you started it in simulation.
* v3.0.0 [10/12/2026]
    - New Features
        - Autonomy
            - Autonomy is set up directly on your track diagram, with no separate graph or JSON file.  It needs a track diagram stored on this computer, and offers to download one from your Central Station.
            - Setups are saved as named configurations you can copy, rename, export and import, including an older autonomy.json.
            - The setup is checked before it runs: click a finding to go to its square, or let the autonomy button fix the errors.  The setup can't be changed while trains are running.
            - Stations can have exit and entry guard signals, accept trains from one side only, be taken out of service, or allow only chosen locomotives.  `Is Active` in a station's right-click menu pauses its train.
            - Choose how trains pick their route: shortest track, fewest stations, or the station that has waited longest.
            - Bulk Tools fill in missing track and train lengths, reopen one-way track, and set or restore every train's home.
            - Set a train's length from its right-click menu, and use `Show Trains` to hide the editor's trains.  `Atomic Routes` stays on until every track and train has a length.
            - Right-click a train to see where it can be sent.  When a train is not moving, the locomotive list and `Why not Moving?` say why.
            - A running train's route is drawn on the track: blue ahead, gray behind, the train in orange.  The editor can show only the directions trains may run, and the track diagram can draw them in green.
            - Names of stations autonomy never chooses can be hidden (`Preferences` > `Autonomy` > `Show Inactive Labels`).
            - Autonomy pauses when the track power goes off and resumes when it comes back.
            - The autonomy setup is translated into all eight languages.
        - Routes
            - A new route editor builds commands from lists and shows conditions as an indented list.
            - Each route has a play button, `Find Route` accepts part of a name, and routes from the Central Station open read-only.
            - While autonomy runs, a route asks before changing a switch under a train or turning a signal green at an occupied platform.
            - Imported routes arrive with `Automatically Fire` off, and you are asked whether to turn it back on.
        - Track Diagram
            - Stations are marked with a circle, diamond or square, and each train with a small locomotive.
            - A Medium size, faster scrolling, and new tunnel and overpass icons.
            - Shift+click, or drag a box (Ctrl+M), to select squares to move, copy, rotate or delete together.  One undo takes it all back.
            - The editor can add or remove a row and a column, the `+` and `-` keys step through pages, and switches without a decoder can be drawn as static switches.
            - `Layouts` > `Manage Pages` > `Combine Linked Pages...` makes one page from a page and the pages it links to, and a page can be saved as a picture.
        - Central Station
            - Backups are a single archive, and can include the Central Station's track diagram.
            - Syncing with the Central Station no longer freezes the window.
        - Interface
            - New flat sidebar icons, and you can crop and pan a locomotive's icon when you pick it.
            - Up to 50 locomotive keyboard pages.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where track shorter than a train was released while the train still stood on it.
            - Fixed a bug where autonomy got stuck when every locomotive was skipped at startup.
            - Fixed a bug where `Return Home` failed when home stations shared a sensor, and could plan impossible moves.
        - Track Diagram
            - Fixed a bug where one unreadable page stopped a layout from loading.
        - Central Station
            - Fixed a bug where a short message from another device on the CAN bus was taken for an emergency stop.
            - Fixed a bug where a half-written file was left behind when a layout download was interrupted.
        - Interface
            - Fixed a bug where confirmations that delete or overwrite had Yes selected.
    - Notes
        - **Before going back to v2.8.2 or earlier, keep a copy of your settings:** those versions read only the first 10 keyboard pages and discard the rest when they save.
        - A station out of service can no longer be sent to or driven through, even by hand.  To keep a parking track reachable by hand, untick its `Full autonomy` choice in `Station Settings` instead.
        - A route with an emergency stop can no longer contain other commands.  Older ones are split in two automatically.
        - The "paste entire row" and "paste entire column" options were removed.
* v2.8.3 [11/16/2026]
    - Bug Fixes
        - Central Station
            - Fixed a bug where a route could fire on an out-of-date sensor state when TrainControl started or synced with a CS3.
            - Fixed a bug where the track power still showed as on when the Central Station had a short circuit.
            - Fixed a bug where a square could switch the wrong accessory when a CS3 had an MM2 and a DCC accessory at the same address.
            - Fixed a bug where files that arrived cut off were used, and accented letters were read wrongly, when TrainControl read data from the Central Station.
            - Fixed a bug where a signal could stay red on the track diagram when a route turned it green and a switch had the same address.
            - Fixed a bug where a short message from the Central Station was taken for an emergency stop, and Stop did not work when TrainControl was not connected.
            - Fixed a bug where locomotive pictures stored outside the CS3's standard folders did not show.
            - Fixed a bug where a sync could give a locomotive a new address while it was moving.
            - Fixed a bug where TrainControl forgot the Central Station's address when you started a simulation.
            - Fixed a bug where a layout's page list could be cut off when a download was interrupted.
            - Fixed a bug where a sensor an S88 route uses was lost when no track diagram page showed it.
            - Fixed a bug where sensor changes were held up when the command window stopped showing output, and some were lost when many arrived at once.
        - Autonomy
            - Fixed a bug where `Path Integrity Validation` reported a path as broken when a busy CS3 was still switching other accessories.
            - Fixed a bug where trains could leave when the track power was off in autonomy, timetables and `Return Home`.
        - General
            - Fixed a bug where `Download Update` did not work.
* v2.8.x [8/2026 - 11/2026]
    - Added French, Italian, Spanish, Dutch and Polish translations, Path Integrity Validation (a train runs only once the Central Station confirms its switches and signals), and a "return home" feature.  Later 2.8 versions fixed many autonomy, route and Central Station problems, and 2.8.2 no longer loses page names when you go back to it after using 3.0.

<details>
<summary>Show older versions</summary>

* v2.7.x [5/2026 - 7/2026]
    - Added support for CS3 firmware v2.6.0 (March 2026) alongside older versions, drag and drop of locomotive buttons across pages while the power is off, and a right-click menu on function icons for saving and recalling presets.  Autonomy can be started, stopped and rearranged from the track diagram, update downloads show their progress in the menu bar, and backups are saved to the tc_backup folder.

* v2.6.x [11/2025 - 3/2026]
    - Added translations, starting with Danish and German, and drag and drop in the track diagram editor.  Made autonomy settings and destinations quicker to reach from the track diagram; these versions support CS3 firmware up to v2.5.x and read save files from v2.4.3 onwards.

* v2.5.x [4/2025 - 9/2025]
    - Added a built-in track diagram editor that also works on Mac and Linux, and support for DCC switches and signals up to address 2048.  Routes can trigger other routes and react to where autonomy trains are, and the locomotive database gained notes on years and railways, a search for similar locomotives, and CSV export.

* v2.4.x [12/2024 - 3/2025]
    - Any locomotive can be made into a multi-unit, and route conditions can combine AND and OR in a clearer editor.  Autonomy gained a limit on how many trains run at once, per-station speed adjustment, a power cut-off when the network is slow, and train names on the track diagram.

* v2.3.x [11/2024 - 12/2024]
    - Gave TrainControl a modern look with a menu bar and icon tabs, and let individual trains be paused during autonomous operation.  The Central Station can be found automatically at startup, and function icons can be copied from one locomotive to another.

* v2.2.x [6/2024 - 9/2024]
    - Routes and Track Board layouts can be imported from the CS3, and locomotives can have notes.  The autonomy graph gained keyboard shortcuts for placing and removing trains and can be dragged around, and the Stats tab gained a 30-day usage chart.

* v2.1.x [4/2024 - 6/2024]
    - Added timetables, which record trains' journeys and play them back in order, and support for all 296 CS3 function icons as well as your own pictures.  Locomotives can be kept away from chosen stations, and autonomy runs more reliably on slower PCs.

* v2.0.x [11/2023 - 4/2024]
    - Made TrainControl an all-in-one layout controller, with a track diagram editor (Windows), custom locomotive and function icons, usage statistics, and better syncing with the Central Station.  Later 2.0 versions added speed and function commands in routes, ten named mapping pages, and shortcuts for copying, moving, and finding locomotives.

* v1.10.x [8/2023 - 10/2023]
    - Added reversing points for one-click parking, station priorities, and a settings tab, so autonomy no longer needs hand-edited files.  Also started tracking how long each locomotive runs.

* v1.9.x [7/2023]
    - Autonomy graphs can be built and edited entirely with the mouse, and the main window can be kept on top.  Later 1.9 versions added an option to free track as soon as a train has passed it, and fixed switches being missed when several trains started at once.

* v1.8.x [5/2023 - 7/2023]
    - Introduced autonomous operation: trains drive themselves between stations on a graph, with a window to watch them and controls to send them by hand.  Later 1.8 versions added smarter route choice, graceful stops, terminus stations, and train lengths.

* v1.7.x [4/2023]
    - Routes can fire automatically from S88 sensors, with conditions on other sensors, and a wizard helps create them.  Route timing, order, and conditions are read from the CS2, and there are now eight locomotive pages.

* v1.6.x [10/2022 - 4/2023]
    - Added CS3 and DCC support, layouts loaded from your computer, speed sliders under each button, and many function hotkeys.  Routes can be added, edited, duplicated, and sorted in TrainControl.

* v1.5.x [12/2021 - 9/2022]
    - Improved CS2 compatibility, with function types and icons read from the Central Station, multi-unit locomotives, and many new layout icons.  Locomotives can be copied between buttons from a right-click menu, and the first programming interface for automating trains was added.

* v1.4.x [11/2021 - 12/2021]
    - Layouts can be shown in any number of pop-up windows, and hotkeys were added for functions F1 to F16.  Also added double slip switches and other less common Marklin layout pieces.

* v1.3.2
    - First public release.

</details>
