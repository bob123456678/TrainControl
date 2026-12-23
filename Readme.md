# TrainControl for Märklin Central Station 2 & 3

[![Latest release](https://img.shields.io/github/v/release/bob123456678/TrainControl?label=latest%20release&color=success)](https://github.com/bob123456678/TrainControl/releases/latest)
[![License: GPL v3](https://img.shields.io/badge/license-GPL%20v3-blue)](https://www.gnu.org/licenses/gpl-3.0)
![Java 8 or 21](https://img.shields.io/badge/Java-8%20%7C%2021-orange)

**Free, open-source software for controlling and fully automating your Märklin (Marklin), Trix, or DCC model railroad from your computer.**  Runs on Windows, macOS, and Linux.

Available in 🇬🇧 English · 🇩🇪 Deutsch · 🇩🇰 Dansk · 🇵🇱 Polski · 🇫🇷 Français · 🇮🇹 Italiano · 🇪🇸 Español · 🇳🇱 Nederlands · 🇸🇪 Svenska

[![Buy Me a Coffee](https://img.shields.io/badge/Buy%20Me%20a%20Coffee-Support%20TrainControl-FFDD00?style=for-the-badge&logo=buymeacoffee&logoColor=black)](https://www.buymeacoffee.com/traincontrol)

<img src="assets/main23_2.png?raw=true" alt="TrainControl main window, showing locomotive control with keyboard mappings, locomotive thumbnails, and function buttons" width="792">

TrainControl connects to a Central Station 2, 3, or 3 Plus over your network.  It is designed for model railways with many locomotives, where the standard Marklin UI makes common tasks (such as quickly switching between locomotives or triggering functions) overly tedious.  It is a complete replacement for the CS2/CS3 when operating your layout, with the Central Station serving solely as the track interface and MFX locomotive database.  If your existing controller is taking the fun out of running your trains, consider trying TrainControl!

**What's new in 3.1**

*Station Settings.*  Everything about a station is now in one window: right-click a station on the track diagram and choose `Station Settings...`.

<img src="assets/station_menu.png?raw=true" alt="Right-clicking the station Ashby on the track diagram, with Station Settings... right under its name in the menu" width="507" height="204"> <img src="assets/station_settings_ashby.png?raw=true" alt="The Station Settings window for Ashby, with what trains may do there on the left and a picture of the station on the right" width="313" height="204">

* Tick whether trains can stop there and whether they can run through, or press a button under `Presets` to set it up in one click.
* Choose which ways trains may leave the station under `May depart`, or click a station in the autonomy editor to open its window.
* Under `Advanced`, `Allowed trains` keeps some trains away or lets only the ones you pick stop there, and ticking `Different per side` gives each side trains arrive from its own lists under `Trains can stop here` and `Trains can pass through`.
* A table beside the picture tells you what trains may do at the station, whether autonomy sends them or you do.

*Locomotive Settings.*  All of a locomotive's settings are now in one window, with tabs for `Basic Settings`, `Functions`, `Notes`, `Multi-Unit` and `Autonomy`: right-click its button and choose `Edit Locomotive...`, or press Ctrl+E.  Right-clicking the locomotive's name or picture on the main window offers `Edit Locomotive...` too.

<img src="assets/ui_right_click.png?raw=true" alt="Right-click menu on a locomotive key, with Change Locomotive... and Edit Locomotive... first, then copy and paste, function and speed presets, Set as Multi-Unit..., Cut and Clear Button" width="420" height="281"> <img src="assets/locomotive_settings.png?raw=true" alt="The Locomotive Settings window on its Basic Settings tab, with the name, decoder type, address, preset speed and picture of a locomotive, and a gray label saying the picture is a Local File" width="400" height="281">

* `Basic Settings` has the name, address and picture, and a small gray label tells you whether the picture came from your Central Station or from a file on your computer.
* `Functions` lists every function in one table: tick `Preset` for the ones `Apply Saved Function Preset` turns on, then press `Save`.
* `Notes` keeps the years it ran in real life, its railway and your own notes, and `Find Similar Locomotives...` finds others like it in your collection.
* `Autonomy` has what autonomy needs to know about it, such as how long the train is and whether it can change direction.

*Autonomy on your track diagram.*  Since 3.0.0 you set up automation right on the track diagram, with no files to write: name your stations, click the track to show which way trains may run, and drag each train to the station where it stands.  See [Full Autonomy](#full-autonomy) and [the autonomy guide](Automation.md) to get started, and the [Changelog](#changelog) for everything else in 3.1.0.

*3.1.2 to 3.1.7.*  `Sync Database w/ Central Station` shows in one table every locomotive the Central Station has renamed or given another address, and changes only what you choose.  Windows reopen where you left them, and the lower right of the main window shows how quickly the Central Station answers, or `Reconnecting...` while TrainControl reconnects.  Right-click the name, picture or function buttons of the locomotive you are driving for one menu with all its settings, search and filter the `Log` tab, and show on the accessory keyboard how often each accessory was switched.  `Station Settings` shows what's allowed for the locomotives you pick, and a guard signal stays when you move or delete its square on the diagram.  In an emergency, `Force End Autonomy...` ends a run with the track power off and records each moving train at the station it was heading to.  TrainControl is now also in Swedish, and `Edit Address` in the track diagram editor steps through addresses with arrows.  See the [Changelog](#changelog) for everything else.

**Why TrainControl?**

* Conveniently control any locomotive instantly from your keyboard
* Interactive track diagrams that you can edit in the app, in any number of windows
* Fully hands-off, UI-built train automation based on S88 sensors and digital switches (signals optional)
* Multi-units, function presets, conditional routes, and usage statistics
* Locomotive and layout data downloaded automatically from your Central Station
* Free and open source

**Getting started**

1. Connect your Central Station 2/3 to your network and enable CAN broadcasting in its settings ([details](#requirements))
2. [Download the latest `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest)
3. Run it, and enter your Central Station's IP address when prompted ([details](#download-and-run-traincontrol))

Under the hood, this program implements the Marklin CAN protocol and can therefore
also be used to programmatically control the entire layout ([see API](AutomationAPI.md)).  Layout and locomotive information is automatically
downloaded from the CS2/CS3 (with minor limitations on the CS3). Track diagrams can also be designed entirely in TrainControl.

For easy scripting or interactive control, you can write [Python (Jython) scripts to call the TrainControl API](src/org/traincontrol/examples/traincontrol_python_example.py).

TrainControl also lets you set up automation on the track diagram itself.  Paired with S88 sensors, it keeps track
of where every train is, for *fully autonomous* operation at the push of a single button, as well as point-to-point
operation between stations.  You can of course also set up traditional/conditional routes to automate switch and signal
commands while operating trains manually.

TrainControl uses your computer's language automatically.  To run it in another language, you can [choose one from the command line](#download-and-run-traincontrol).

## Overview

**Main UI**

As shown above, you can assign locomotives to any letter on the keyboard, then quickly switch between them.  Easy keyboard shortcuts let you control locomotives.  Thumbnails are automatically downloaded from the CS2/CS3 or can be set manually.  Drag-and-drop locomotives while the power is off.

Right-click a locomotive button for its quick actions, such as function and speed presets, or choose `Edit Locomotive...` to change its name, address, picture, functions, notes and multi-unit in one window.  For the locomotive you are driving, right-click its name, its picture or a function button to open its menu: `Change Locomotive...`, `Edit Locomotive...`, `Edit Functions...` (on that function, from a function button) and `Change Icon...` (with the power off).  With the power off, the wrench on its picture opens the same menu.  `Add Locomotive...` (Ctrl+D) opens the settings window too, ready for a new locomotive.  If another locomotive already uses the same address, a warning triangle shows next to `Address` on the `Basic Settings` tab; click it to see which.  A locomotive can't be edited while autonomy is running or while it is moving with the power on: the window then opens grayed out.  To copy locomotives between TrainControl installations, use `Export to CSV...` and `Import from CSV...` on the `Locomotives` menu.

<img src="assets/ui_right_click.png?raw=true" alt="Right-click menu on a locomotive key, with Change Locomotive... and Edit Locomotive... first, then copy and paste, function and speed presets, Set as Multi-Unit..., Cut and Clear Button" width="461">

The Locomotive Settings window, on its `Basic Settings` tab, with the locomotive's name, address, decoder and picture.

<img src="assets/locomotive_settings.png?raw=true" alt="The Locomotive Settings window on its Basic Settings tab, with the name, decoder type, address, preset speed and picture of a locomotive, and a gray label saying the picture is a Local File" width="479">

<img src="assets/locomotive_functions.png?raw=true" alt="Locomotive Settings on its Functions tab: each function's icon, behavior, preset and a test button, with the Clear Preset arrow in the Preset heading" width="479">

![TrainControl locomotive selector, used to assign a locomotive from the database to a keyboard button](assets/ui_sel_loc.png?raw=true)

Multi-units can be configured in TrainControl, which can be simpler than using the Central Station.

<img src="assets/multiunit.png?raw=true" alt="Configuring a Marklin multi-unit in TrainControl by linking two DSB railcars, ER 2035 and MF 5028, into one unit" width="503">

**Layout View & Layout Editing**

Track diagrams for your layout are downloaded automatically from the CS2 / CS3 (Track Boards only), or you can customize them in layout files kept on your computer.  All components (switches, signals, S88, routes) are clickable and reflect the layout state.  Multiple pages can be opened across unlimited popup windows, which reopen where you left them the next time you start TrainControl.

<img src="assets/layout23.png?raw=true" alt="Interactive track diagram in TrainControl, with clickable switches, signals, and S88 feedback indicators" width="792">

Track diagrams can be created and edited directly within TrainControl, on any platform.

<img src="assets/editor.png?raw=true" alt="TrainControl's built-in track diagram editor, used to draw and edit a model railway layout" width="746">

<details>
<summary>Instructions for Managing and Importing Layouts</summary>

**Layouts and the CS3**

This program was originally written to import and display layouts created/configured from within the CS2, but you can also customize your own layouts without a Central Station.

Because the CS3 uses a different layout format than the CS2, this program does not support displaying native CS3 layouts. 
However, from CS3 v2.5.0, the CS3 now exports its Track Board layouts using the CS2 file format.  TrainControl supports such layouts, and they are automatically imported by default.
In some cases, you may need to use a double slip switch or a Y-switch from the "manual" menu in the CS3 to get tracks that cross over each other to render correctly.  You may also need to change certain straight tracks as the CS3 has a tendency to incorrectly connect tracks in the CS2 format.

If you have an older CS3 or don't want to use the CS3 Track Board layouts, you can import and edit layouts in TrainControl as follows:

- If you have a CS2/CS3 with a layout, import your layout:
    - From the Layouts menu in TrainControl, switch to the Central Station layout, then select "Download Central Station Layout Files...".
    - The layout will be saved to a folder of your choosing, and TrainControl will switch to it as the local data source.  It will now be shown in the Track Diagram tab and can be edited if desired.
    - If you already have layout files on your computer, use "Open Layout..." in the Layouts menu to select the folder containing them.
- Otherwise, to create a new layout:
    - Start TrainControl, then from the Layouts menu, click on "Create New Layout..."
    - If no Central Station layout is detected and no static layout is manually selected, TrainControl will automatically create an editable demo layout at startup.

Complete editing support is accessible via the "Edit" button within the Track Diagram tab.  In the editor, a strip of icons under `Page` adds, duplicates, renames, deletes and moves pages, and the `Tools` menu has the rest, such as `Sort Pages by Name`.  Pages are shown in the order they have in the layout's files.  This will let you fully customize your layout.

If you change the local files, clicking on "Sync Database w/ Central Station" in the Locomotives menu will update the layouts.  This effectively lets you customize the layout even without a CS2/CS3.  Some users might find this easier than inputting data into the Central Station UI.

Some sample files are included in the `cs2_sample_layout` folder.

---

</details>

<a id="full-autonomy"></a>**Full Autonomy**

TrainControl can run your trains on its own.  From version 3.0, you set this up on the track diagram itself, in the autonomy editor: TrainControl works out how your track connects, and you set up stations, directions and settings by clicking and right-clicking squares.  A station's settings are all in one `Station Settings` window.  The setup is checked before it runs, and each problem it finds takes you to the square it is about.

You need S88 sensors (at least one per station) and digital switches; signals are optional ([what you need](Automation.md#what-you-need)).  Once you have placed your trains, TrainControl keeps track of where every train is, and saves where they stand when you exit.  You can let your trains pick destinations at random, or send a particular train to a station.  If you set up autonomy in an older version, its [JSON configuration file](AutomationAPI.md) can be imported from the Autonomy menu.

**Full guide:** [The autonomy editor: a user guide](Automation.md)

<img src="assets/autonomy_editor3.png?raw=true" alt="The autonomy editor: the track diagram with its stations named, a list of things to look at below it, and tools and settings on the right" width="800">

A station's settings are all in one window, beside a picture of the station and a table of what trains may do there.

<img src="assets/station_settings.png?raw=true" alt="The Station Settings window for a station called Bramley, with its name, what trains may do there, which sides trains may arrive from, side by side, and a picture of the station" width="731">

<img src="assets/autonomy3.png?raw=true" alt="A train running under autonomy on the track diagram: its route ahead in blue, the track it has passed and still holds in dark gray, and a second train standing at its station" width="522">

The track diagram shows each running train's route, the track it is holding, and where every train is standing.  While trains are stopped, you can right-click a station to place a train there, or to open the settings of the train standing on it.  In the autonomy editor you can also drag a train from one station to another.

When a train is not moving, `Why not Moving?` in the autonomy editor shows where it can go, with the route it would take to each station, and why it cannot go to the others.

<img src="assets/automation/08-why-not-moving.png?raw=true" alt="Why not Moving? on BR 218 at Bramley: it can go to Ashby and Carlton, both marked green with the routes to them drawn in yellow, while Thornbury, where ICE 3 is standing, is marked gray" width="800">

You can set home stations and have TrainControl automatically route all your trains back to where they started. You can also record timetables and play them back, with the same protections as autonomous operation.

<img src="assets/timetable3.png?raw=true" alt="The timetable in TrainControl: a captured sequence of journeys, played back in order" width="528">

To send a train to a station yourself, right-click it on the track diagram.

<img src="assets/easyauto3.png?raw=true" alt="Right-clicking the train BR 103 137-6 at Bramley on the track diagram, with Ashby and Carlton offered under Send BR 103 137-6 To" width="432">

**Routes**

Conditional routes can be defined for semi-automatic layout operation, such as setting a switch to guide an incoming train to an unoccupied station track, or triggering an emergency stop.  Manual routes can also be defined and activated directly or from the Track Diagram tab.

In addition to all Central Station functionality, complex logical expressions are supported.

A route can set switches, signals, locomotive speeds, functions and directions, and run other routes.  `Locomotive Stop & Reverse Direction` turns a locomotive the other way from whichever way it faces when that step runs.  This also stops the locomotive, so to keep it moving, add a `Locomotive Speed` step after it.

<img src="assets/ui_route3.png?raw=true" alt="TrainControl's route editor: each command a row of dropdowns, and its conditions in outlined groups, each with its rule written on its outline" width="752">

**Keyboard**

Useful for testing, the keyboard lets you control individual accessories directly by their digital address.  Each key has a red half and a green half, and clicking either sends that color, even if it is already lit.  The 2,048 addresses are on 16 tabs of 128.  Tick `Show Counts` to see on each key how many times its accessory has been switched; `Export Counts` saves the counts to a CSV file and `Reset Counts` sets them back to zero.

<img src="assets/ui_keyboard.png?raw=true" alt="Accessory keyboard in TrainControl, with Show Counts ticked so each key shows how many times it was switched, and Reset Counts and Export Counts beside it" width="792">

**Statistics**

Monitor the usage of different locomotives.

<img src="assets/stats23.png?raw=true" alt="Locomotive usage statistics in TrainControl, showing runtime per locomotive over the past 30 days" width="792">

## Features

* Easily control locomotives (MM2, MFX, DCC), multi-units, signals/switches (MM2, DCC), and routes
* Download locomotive, layout, and route information from the CS2/CS3
* See in one table what the Central Station changed, such as a renamed locomotive or a new address, and choose what to take
* Customize locomotive icons and function icons without needing to set them in the CS2/CS3
* Edit a locomotive's name, address, picture, functions, notes, multi-unit and autonomy settings in one window, and add locomotives there
* Export locomotives to a CSV file and import them into another TrainControl
* Powerful keyboard interface
    * Configure up to 50 different key mappings for up to 1,300 locomotives
    * Convenient hotkeys for power off, emergency stop, and smooth deceleration
    * Simultaneous operation across multiple PCs
    * An accessory keyboard of 2,048 addresses on 16 tabs, with a red and a green half on every key, a key number you can click to switch it, and counts of how often each accessory was switched, which you can show on the keys, export or reset
* Track diagrams
    * View unlimited layout diagrams, with support for multiple windows that reopen where you left them
    * Toggle signals, switches, lights, uncouplers, and routes
    * View S88 feedback, read from a CS3 when TrainControl connects, including sensors on a Link S88, so the diagram shows each sensor as it really is
    * Full UI for editing track diagrams
    * Add, duplicate, rename, delete and rearrange pages from a strip of icons
* Basic automation
    * Set up automatic and conditional routes triggered by S88 feedback modules
    * Automate bulk tasks such as turning off all functions
    * Set function and speed presets for locomotives
* Advanced automation
    * Fully autonomous train operation, set up on the track diagram itself in the autonomy editor ([user guide](Automation.md)), with every train's location tracked by S88 sensors
    * Several named autonomy configurations per layout; an older JSON configuration can be imported
    * Set up a station in one window, with a picture of it and a table of what trains may do there, or set several stations at once
    * Send a train to a station by right-clicking it on the track diagram
    * Find a point by name, filter the list of things to look at, and drag a train from one station to another in the autonomy editor
    * The setup is checked before it runs, and each problem opens the editor on the square it is about
    * Customize autonomous operation by setting station importance, maximum train lengths, track lengths, speed multipliers, and maximum train idle time
    * Choose how trains pick their route, such as over the shortest track or past the fewest stations
    * Pair a station with signals that turn red while a train is standing there, and back to green when it leaves
    * Restrict which directions a station will accept trains from, or make a station that trains must stop at and can't run through
    * Record and play back timetables, and send every train back home
    * Hide the names of stations autonomy will never send a train to
* Back up everything in one archive (locomotives, keyboard mappings, track diagrams, routes and
  autonomy setups) and restore it on another machine
* Hide the tooltips and shortcut keys in menus, if you don't need them
* Search the log and filter it by info, warnings and errors
* Programmatic layout control via Java API (uses CAN protocol; [see documentation](AutomationAPI.md)) 
* Monitor locomotive usage stats

## Keyboard Commands / Key Mappings

TrainControl's key mappings are designed to allow you to send any command nearly instantly.

The primary controls are the up and down arrows for speed, the left and right arrows for direction, the letter keys to pick a locomotive, the number keys to set its speed (functions are on F1 to F24), Spacebar for an instant stop, Enter to stop all locomotives, and Escape for power off.  The rest follow the screenshots below, and the full list is underneath.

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
        * Control+Enter (save changes; it also saves in Locomotive Settings and the route editor, and is Done Editing in Station Settings)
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

* Install Java 8 or later on your computer.  TrainControl also runs on Java 21: on a Windows display set above 100% (for example 125% or 150%), Java 21 draws the whole window at the size Windows asks for, with sharp text, icons and track diagram, while Java 8 keeps most of the window at its usual size
* Requires a Marklin Central Station 2 or Central Station 3 connected to your network and layout
* The computer running TrainControl must be on the same network as your CS2/CS3 (Wi-Fi or Ethernet)
* Ensure that your firewall allows TrainControl/Java to access the local network
* Important: CS2/CS3 CAN bus and broadcasting needs to be enabled in the settings (TrainControl will show a warning popup after 15 seconds if this is not enabled)
* For fully autonomous operation, your network connection must be reliable (Ethernet or 5 GHz Wi-Fi recommended)

<details>
<summary>How to enable CAN broadcasting</summary>

**Central Station 3:**

From the upper-left corner of the CS3 main screen, click on the **System** icon.  Then click on **IP** toward the bottom of the page that is shown.

<img src="assets/network1.png?raw=true" alt="Marklin Central Station 3 System page, where network settings are opened" width="718" height="442">

Typically, you would either manually input a specific IP on this page, or have your router assign a static IP based on the CS3's MAC address.

In this example, the network mode is *auto (DHCP)* and the CS3 has been automatically assigned an *IP Address* of 192.168.50.25 on the local network. The *IP Gateway* and *DNS Server* are 192.168.50.1 with an *IP Network Template* of 255.255.255.0.

<img src="assets/network3.png?raw=true" alt="Central Station 3 IP settings page showing the assigned local network IP address" width="711" height="442">

Scroll down to **Settings CAN** and select *broadcast* from the dropdown.  Set the *Destination Address* to the highest allowed IP in your subnet, which usually means setting the last octet to 255.  In this case, the *Destination Address* is therefore 192.168.50.255.  You can safely ignore the warning icon shown.

<img src="assets/network2.png?raw=true" alt="Central Station 3 CAN settings page with broadcast enabled and the destination address set" width="710" height="442">

Many routers assign addresses within the 192.168.1.x range by default, so most users will need to set **192.168.1.255** here.

**Central Station 2:**

On the CS2, identical settings are found by going to the **Setup** tab in the upper-right of the main screen, then the *IP* and *CAN* sub-tabs, respectively.

---

</details>

**Limitations:**

* Central Station IP address must be manually entered the first time you run TrainControl (recommend configuring a static IP in your router).  Auto-detection is available, but is not guaranteed to find your Central Station.
* Central Station track diagrams can only be viewed with a CS2, or CS3 v2.5+ (local layouts can also be created and edited in TrainControl)

## Download and Run TrainControl

**Running the application (build or release JAR):**

Download the latest `TrainControl.jar` [JAR file from the releases page](https://github.com/bob123456678/TrainControl/releases).

Some operating systems allow you to simply double-click the JAR file to run it.  On others, you may wish to create a `.sh` or `.bat` file to execute the command below.

To run TrainControl, open a terminal / command prompt window, and from the directory containing TrainControl.jar, execute the following command.

```java -jar TrainControl.jar [CS2_IP_address [debug [simulate]]]```

Examples:

* ```java -jar TrainControl.jar``` (UI will prompt for IP)
* ```java -jar TrainControl.jar 192.168.50.10``` (Will attempt to connect to the Central Station at 192.168.50.10)
* ```java -jar TrainControl.jar 192.168.50.10 debug``` (Same as above, but with debug mode: extra error logging)
* ```java -jar TrainControl.jar 0 debug simulate``` (Same as above, but allows the program to run without any central station; [how to test autonomy this way](Automation.md#trying-it-out-without-a-central-station))

TrainControl uses your computer's language automatically.  To run it in a different language, add the locale flags shown below.

* ```java -Duser.language=en -Duser.country=US -jar TrainControl.jar``` (Force English locale/language)
* ```java -Duser.language=de -Duser.country=DE -jar TrainControl.jar``` (Force German locale/language)
* ```java -Duser.language=da -Duser.country=DK -jar TrainControl.jar``` (Force Danish locale/language)
* ```java -Duser.language=fr -Duser.country=FR -jar TrainControl.jar``` (Force French locale/language)
* ```java -Duser.language=pl -Duser.country=PL -jar TrainControl.jar``` (Force Polish locale/language)
* ```java -Duser.language=it -Duser.country=IT -jar TrainControl.jar``` (Force Italian locale/language)
* ```java -Duser.language=es -Duser.country=ES -jar TrainControl.jar``` (Force Spanish locale/language)
* ```java -Duser.language=nl -Duser.country=NL -jar TrainControl.jar``` (Force Dutch locale/language)
* ```java -Duser.language=sv -Duser.country=SE -jar TrainControl.jar``` (Force Swedish locale/language)

**Updating TrainControl:**

When a new version is available, the Help menu shows a "*" and a "Download Update" item that can download and install it for you, or you can simply replace the JAR file by hand.  Making a backup first is recommended (File > "Back Up TrainControl Data...").

**Backing up and restoring your data:**

To make a backup, select "Back Up TrainControl Data..." from the File menu.  This saves a single zip file in the `tc_backup` folder with your locomotives and their icons, keyboard mappings, routes, and, for a layout stored on your computer, its track diagrams and autonomy setups.

If your track diagram is on the Central Station, TrainControl offers to download it first so that it is included.  On a CS3, the backup also includes the Central Station's own locomotive, route and accessory data.

To restore, select "Restore from Backup..." from the File menu and pick the zip file.  TrainControl shows what the backup contains and what it will replace, saves your current data first as a backup whose name ends in `before-restore`, puts the backup back, and closes; start it again to use the restored data.  To undo a restore, restore the `before-restore` file.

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
            - Ctrl+H over a station in the autonomy editor now opens its `Station Settings` with `Home locomotive` open; its `Another Locomotive...` row opens a list of all your locomotives with `Find`.
            - The arrows showing which ways trains may arrive at a station are now all one size, sit at their own end of the track clear of the rails, and show on top of station names.  The autonomy editor's `Station Arrivals` view now shows them only at stations where a way in is closed, as the track diagram does.
            - On an s88 double curve, only the curve with the sensor contact is now a station.  The other curve is plain track that trains pass along without stopping.
            - On an s88 double curve, switching the square out of service, its lists of which trains may run through, and letting trains turn around there now cover only the curve with the sensor contact.  Trains may run along the other curve.
            - A station on an s88 double curve whose track joins only the other curve is no longer a stop.
            - Closed ways in and lists of trains saved for the other curve of an s88 double curve are ignored, and removed the next time the setup is saved.  A note in the log says so, and names each double curve switched out of service with track at both ends of its other curve, when the setup is opened or another configuration is made active.
            - A train recorded on the other curve of an s88 double curve must be moved or placed again before autonomy sends anything.  A timetable stops at a step ending there and says why in the log.
            - Added an option, `Skip Missed Sensors` in `Preferences` > `Autonomy`, that counts a train as having reached a sensor further along its route when that sensor is tripped before the ones in between.  It is off unless you turn it on.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where the first locomotive was already chosen, so `OK` used it, when you opened `Another Locomotive...` in the `Train` list on the `Train Placement` tab of `Station Settings`.
            - Fixed a bug where the buttons and words were cut off when you made a window for choosing locomotives small in `Station Settings`.
            - Fixed a bug where the chosen locomotive scrolled out of sight when you cleared `Find` in a window for choosing a locomotive in `Station Settings`.
            - Fixed a bug where the home locomotive was out of sight, far down the list, when you chose a station's home locomotive in the autonomy editor.
            - Fixed a bug where `OK` stayed lit while `Find` showed no locomotive in a window for choosing a locomotive in `Station Settings`.
            - Fixed a bug where an empty gray band, not more locomotives, filled the window when you made a window for choosing locomotives larger in `Station Settings`.
            - Fixed a bug where the pencil and red X of `Exit guard signal` and `Entry guard signal` did not line up when their signal numbers had different lengths in `Station Settings`.
            - Fixed a bug where the pencil next to `General` did not line up with the right edge of the table under it when no train was chosen for `Information for` in `Station Settings`.
            - Fixed a bug where tips, messages and log lines about home locomotives, among them the question for choosing one, named `Return Home` differently from its button when you used TrainControl in any language.
            - Fixed a bug where a page just made with `Combine Linked Pages` could be put back into autonomy when you clicked a finding on another page, or closed the window, before the new page had opened in the autonomy editor.
            - Fixed a bug where `Clear All Track Lengths` and the items like it did nothing after you answered `Yes` when you chose one just as another page was opening in the autonomy editor.
            - Fixed a bug where a message said the configuration was imported, although it could not be saved, when you imported a configuration from the `Autonomy` menu.
            - Fixed a bug where Ctrl+H, Ctrl+S, Ctrl+E and the other keys for the square under the mouse did nothing, or used another square, when the diagram had been redrawn or scrolled and the mouse had not moved in the autonomy editor.
            - Fixed a bug where Ctrl+V, Ctrl+X, Ctrl+C, Ctrl+R, Ctrl+T, Ctrl+A and Delete used another square than the one under the mouse, when the diagram had been redrawn or scrolled and the mouse had not moved, or the mouse had left the diagram, in the track diagram editor.
            - Fixed a bug where changes you had saved in the autonomy editor could be lost when you opened it right after closing the track diagram editor just as another page was opening.
            - Fixed a bug where the reasons a train has nowhere to go did not show until you moved the mouse again, when you stopped it on `No available paths.` before they were ready on the Auto tab.
            - Fixed a bug where the reasons a train has nowhere to go could go away when the Auto tab was redrawn with the mouse resting on `No available paths.`, such as when `Return Home` ended.
            - Fixed a bug where `Why not Moving?` did not say that the setup had unsaved changes when an error, such as a link that is not paired, kept the setup from loading and you had changed only `Unavailable while` in the autonomy editor.
            - Fixed a bug where a train you had paused with `Active` on the `Autonomy` tab of `Locomotive Settings` was set going again when you then pressed `Cancel` in the autonomy editor.
            - Fixed a bug where a train you had just paused was set going again, and settings you had just changed went back, on the Auto tab when you closed the track diagram editor, or opened another page in it, after deleting or moving a square.
            - Fixed a bug where timetable entries you had just deleted came back, and a delay you had just changed went back, when you closed the track diagram editor, or opened another page in it, after deleting or moving a square.
            - Fixed a bug where the list of findings still showed what you had just fixed when you gave a name, a length or a maximum train length with Ctrl+S, Ctrl+E or Ctrl+B in the autonomy editor.
            - Fixed a bug where a train kept driving, and its track stayed reserved, when TrainControl hit a serious error, such as running out of memory, during a trip in autonomy.
            - Fixed a bug where a train stood still, and its track stayed reserved until you reloaded the autonomy setup, when an error occurred just before it set off in autonomy.
            - Fixed a bug where a train was taken off its station, and lost its home station and its timetable entries, when an error ended its trip just as its next trip was starting in `Execute Timetable`.
            - Improved input validation on the guard signal windows in `Station Settings`: an address no signal can have is refused with a message giving the ranges, and `DCC` typed after an invalid address is no longer applied to the signal before it.
            - Fixed a bug where the `Timetable` tab kept the previous configuration's entries when you loaded another configuration or chose `Stop Using Autonomy`.
            - Fixed a bug where a train you had cut was forgotten, and Control+V placed the selected locomotive instead, when you pressed Control+X again, or Delete, over an empty station on the track diagram.
            - Fixed a bug where `Toggle specified routes` switched when you right-clicked it, or pressed it and moved the mouse away, in the autonomy settings.
            - Fixed a bug where clicks on the track diagram's sensors did nothing when the question about where a train's tail is was left open and its window was closed, the train was moved or autonomy was stopped.
            - Fixed a bug where the answer to where a train's tail is was lost when you renamed a station while the question was open on the track diagram.
        - Automation API
            - Fixed a bug where `Execute Timetable`, autonomy or a train sent by hand stopped with an error when a program that uses the Java API deleted a locomotive just as its journey was starting.
            - Fixed a bug where a locomotive deleted by a program that uses the Java API was put back on its starting point, so the saved autonomy setup could not be loaded, when the trains were stopped just as its journey was starting.
            - Fixed a bug where each log line was printed several times, and closed windows were kept in memory, when a program that uses the Java API closed and reopened the connection more than once.
            - Fixed a bug where the trains kept running when a program that uses the Java API asked autonomy to stop just as autonomy, `Execute Timetable` or `Return Home` was starting.
            - Fixed a bug where `Gracefully Stop Autonomy` said there was nothing to stop, and the trains kept running, when a program that uses the Java API had started autonomy itself.
        - Central Station
            - Fixed a bug where the search for the Central Station could not be canceled when you pressed `Auto-Detect` at start-up.
            - Fixed a bug where the track diagram kept outdated switch addresses and protocols when you used `Sync Database w/ Central Station` after choosing `Switch to Central Station Layout`.
            - Fixed a bug where your layout was gone and you could not try again when you pressed `Close` on `Sync failed` after choosing `Switch to Central Station Layout` in the `Layouts` menu.
            - Fixed a bug where the message said everything matched when you used `Sync Database w/ Central Station` after pages were added, removed or renamed on the Central Station or in the layout folder.
            - Fixed a bug where there was no busy sign, and no error message saying what to do when the picture could not be read, when you cropped a locomotive's Central Station picture in `Locomotive Settings`.
            - Fixed a bug where a failed sync showed no message when TrainControl synced on its own after you changed a route or a locomotive.
            - Fixed a bug where the log said the connection was back, and autonomy sent trains on new trips, while the Central Station still could not be reached, when a CS3's network connection was lost for longer than TrainControl tries to reconnect.
            - Fixed a bug where autonomy could send a train into a station that had become occupied while the Central Station could not be reached, when a CS3's network connection was lost for a few seconds in the middle of a run.
        - Interface
            - Fixed a bug where nothing was saved, and no message said so, when you exported anything under a file name Windows does not allow, such as one with a colon.  TrainControl now says why and keeps the `Save` window open with what you typed.
        - Locomotive Control
            - Fixed a bug where a function button showed the previous locomotive's icon when you changed locomotives before its icons had loaded in the main window.
            - Fixed a bug where a locomotive picture on a key kept the old letter's shadow when you changed the keyboard layout in the main window.
            - Fixed a bug where a multi-unit lost a locomotive when a sync or an import renamed it while the multi-unit was open in `Locomotive Settings`.
            - Fixed a bug where no lights turned on, and the menu items stayed gray, when you chose `Turn On All Lights` with a cleared key in the locomotive keyboard.
            - Fixed a bug where a locomotive you had cut was lost when you pressed Control+X again, or held it, on its empty key in the locomotive keyboard.
            - Fixed a bug where the copied locomotive, the copied mappings and the page number shown pointed at the wrong page when you deleted a page of the locomotive keyboard.
            - Fixed a bug where a page's locomotives were replaced without a question when you chose `Map to Page...` in the search for similar locomotives.
        - Routes
            - Fixed a bug where a route could get a negative ID after you imported a file with a very large or very negative route ID using `Import Routes` in the `Routes` menu.
            - Fixed a bug where no copy was made when you chose `Duplicate Route` for a route with a percent sign in its name on the `Routes` tab.
        - Track Diagram
            - Fixed a bug where a station you had deleted, and the train standing on it, did not come back with its track when you pressed `Cancel` in the track diagram editor after answering `Save and Continue` while closing TrainControl and then choosing not to close it.
            - Fixed a bug where clicking a route on the track diagram could run it as it was before you changed it, when you had used `Clear Local Locomotive Icon` or reset a locomotive's functions in `Locomotive Settings` just before.
            - Fixed a bug where the track diagram stayed empty until you pressed `Sync Database w/ Central Station` when you used `Clear Local Locomotive Icon` or reset a locomotive's functions in `Locomotive Settings` while no page was shown.
            - Fixed a bug where the track diagram jumped to another page when you used `Sync Database w/ Central Station` after a page before it was added or removed.
            - Fixed a bug where a page could go missing from the layout when you renamed or deleted it while another program was using the layout's page list.
            - Fixed a bug where you were asked again about changes you had already answered `Discard` for when you closed TrainControl or the editor just as another page was opening in the track diagram editor.
            - Fixed a bug where a message said pages were missing, or the autonomy configuration had to be loaded again, when you closed the editor just as another page was opening in the track diagram editor.
            - Fixed a bug where another piece was deleted when you pasted a cut piece or group after shifting a row or column in the track diagram editor.
            - Fixed a bug where names and lengths stayed behind when you pasted a cut piece or group after an undo or redo in the track diagram editor.
            - Fixed a bug where a square lost its name, length or caption when you pasted a copied piece back onto it, or filled over it, in the track diagram editor.
            - Fixed a bug where the first route was shown and saved when you edited the route ID of a square whose route had been deleted in the track diagram editor.
            - Fixed a bug where autonomy stopped working when you duplicated a page in the `Layouts` menu or the track diagram editor.  The new page is now left out of autonomy, and a message says so.
* v3.1.7 [12/09/2026]
    - New Features
        - Autonomy
            - `Allowed Locomotives` and `Locomotive Exclusions` now use check boxes and a `Find` box, list the trains on this layout first, and open over `Station Settings`.
            - `Set Home Locomotive...` (Ctrl+H) now has `(none)` above a `Find` box, and Up and Down move from `Find` into the list.
            - The `Train` list on the `Train Placement` tab of `Station Settings` is now short: `(none)`, the train there and the trains already in autonomy, then `Another Locomotive...`, which opens a list with a `Find` box for the rest of your locomotives.
            - For emergencies, such as after moving trains by hand, the `Autonomy` menu now has `Force End Autonomy...` while autonomy runs: it stops the trains, turns the track power off if it is on, and ends the run within a few seconds, recording each moving train at the station it was heading to.  A timetable executed again afterwards also runs the entries whose trains had not yet set off.
        - Interface
            - TrainControl is now available in nine languages, with Swedish added: it shows in Swedish when your computer is set to Swedish.
        - Track Diagram
            - The `Edit Address` window in the track diagram editor now has up and down arrows beside the address of a switch, signal, uncoupler or s88 sensor, and the Up and Down keys do the same: each step is one, within the range the square takes.
            - Right-click a route square on the track diagram and choose `Edit Route` to open its route in the route editor.  It is grayed, saying why, when no route has that square's ID.
        - Automation API
            - Programs that use the Java API can now also copy, rename, export, import, choose and delete autonomy configurations, rename stations, show or take away their names on the track diagram, leave pages out of autonomy, name, pair and switch off links, make one-way runs, choose which way trains may depart, give track lengths as `Mass Assign Lengths` does, pause trains and use most of the `Bulk Tools`, as the `Autonomy` menu and the autonomy editor do.
            - Changes a program makes to the autonomy setup are now also refused while the track diagram's `Station Settings` is open, or while `Locomotive Settings` has changes on its `Autonomy` tab that are not saved.  `setPreset` and `setStopsAndRunsThrough` now also show the station's name on the track diagram where none showed, as the autonomy editor does.
    - Bug Fixes
        - Autonomy
            - Improved how quickly `Pick on the Diagram...` for `Unavailable while` in the track diagram's `Station Settings` opens the autonomy editor, most of all on large pages.
            - Fixed a bug where the finding about a station at the end of a line named a setting that does not exist, instead of `Changing direction` set to `Must` in its `Station Settings`, when you checked the setup in the autonomy editor.
            - Fixed a bug where sides and corners showed as English letters, such as E or NW-SE, in other languages when you clicked a crossing or opened a square's menu in the autonomy editor.
            - Fixed a bug where TrainControl could stop responding for a moment when the locomotive list on the `Autonomy` tab refreshed with a locomotive off the track or just after a run ended.
            - Fixed a bug where quotation marks typed into a name were kept when naming sensors with `Name Everything...` in the autonomy editor.
            - Fixed a bug where TrainControl asked you to move a locomotive to its start, though the timetable would stop before sending it, when you pressed `Execute Timetable` on the `Autonomy` tab with a timetable entry through a station with `Trains can pass through` unticked.
            - Fixed a bug where nothing visible happened when you pressed Delete, Ctrl+X or Ctrl+V over a station on the track diagram during a run.  TrainControl now says why, as its right-click menu does.
            - Fixed a bug where `Remove <name>` left the train in the autonomy setup, and `Place <name> Here` did nothing, when you right-clicked a station on the track diagram with the `Autonomy Controls` box unticked.
            - Fixed a bug where `Execute Timetable` could be clicked again while its timetable was running when you pressed it twice quickly on the `Autonomy` tab.
            - Fixed a bug where `Start Autonomous Operation` became available again while the timetable was running when you pressed it and `Execute Timetable` at almost the same moment on the `Autonomy` tab.
        - Routes
            - Fixed a bug where the route squares on your track diagram pages stopped working, and autonomy could go on switching the old route number, when you used `Change Route ID` on the `Routes` tab.  A route square an earlier version left on the old number is not repaired: choose its route again with `Edit Address` in the track diagram editor.
            - Fixed a bug where some track diagram pages or the autonomy setup kept a route's old number, without telling you, when they could not be saved after you used `Change Route ID` on the `Routes` tab.  TrainControl now says so and writes the new number the next time it saves them, or when you close it.
            - Fixed a bug where saving in the route editor could overwrite another route when the route you were editing was deleted, or replaced by `Import Routes`, and another route took its number.
        - Track Diagram
            - Improved input validation on the `Edit Address` window in the track diagram editor: an address out of range, or not a number, now says why and shows the window again with your typing.
            - Fixed a bug where a plain track square was given an address when you pressed Ctrl+A over it in the track diagram editor.  Ctrl+A now edits the address only of a square that has one.
            - Fixed a bug where a route square was called `Rutekort` instead of `Rute` when you used TrainControl in Danish on the track diagram.
            - Fixed a bug where a square's tooltip stayed on top of the window a shortcut key opened, such as `Edit Address`, hiding its box, when you pressed the key with the pointer resting on the square in the track diagram editor or the autonomy editor.
        - Automation API
            - Fixed a bug where `Graceful Stop` stayed available and `Start Autonomous Operation` stayed grayed after the trains had stopped when a program that uses the Java API stopped autonomy.
            - Fixed a bug where changes a program that uses the Java API had made to the autonomy setup and not yet saved were undone when you opened the autonomy editor, used the `Autonomy` tab or menu, chose `Stop Using Autonomy` or closed TrainControl.
            - Fixed a bug where `Execute Timetable` could skip an entry, or keep running until stopped by hand, when a program that uses the Java API deleted a locomotive in the timetable while it ran.
    - Notes
        - If you go back to 3.1.6 or older after `Force End Autonomy...` ended a timetable, executing that timetable again there can run some entries a second time: those that had run after an entry whose train had not yet set off.
        - For developers: some public methods that were never part of the documented Java API changed, so Java code that used them must be updated: `TrainControlUI.aTrainNotAtItsStart(Layout)` is now `Layout.aTrainNotAtItsStart()`, `Layout.claimRun` is now `claimTheRun`, `AutonomySetup.Host`'s `editorOpen()` and `saved()` are replaced by `whyAnEditHoldsTheSetup()` and `saved(Set)`, `View` and `ViewListener` have new methods, and `AutonomySession.setGuards` and `whyNotThisNumber` and `StationPreset.may` and `must` are no longer public.
* v3.1.6 [12/07/2026]
    - New Features
        - Autonomy
            - `Station Settings` can now show what's allowed for the locomotives you pick: click the pencil beside `Information for`, over the table, to tick one or more.
            - Guard signals are now kept by their signal's address, so a guard stays when you delete or move its square on the diagram, and each guard's row shows where that signal is on the track diagram pages.
            - `Pick on the Diagram...` for where a train's tail reaches back to now also works from the track diagram's right-click menu and the `Train Placement` tab of its `Station Settings`: it opens the autonomy editor on that station and waits for your click there.
            - Adding or removing a guard signal is clearer: the box for its address and the messages open over the guard signal window, and each message names the signal by its number and square, says which other station it already guards, if any, and also shows at the top of `Station Settings`.
            - The `Home locomotive` list in `Station Settings`, and the list for choosing a station's home, now show the locomotives in alphabetical order.
            - A pencil in `Station Settings` grayed during a run, or while the layout editor is open, now says why on its tooltip.
        - Interface
            - The `Keyboard` tab has a cleaner layout: taller keys with more room around each address number, the address ranges shown as one bar with the chosen range filled in blue, and the `MM2`/`DCC` choice and the count buttons at the bottom.
            - The track diagram now opens at the size you last chose in the `Layout` tab's size list.
            - The tooltips of `Start Autonomous Operation` and `Graceful Stop` now name their shortcuts, Ctrl+G and Ctrl+Q.
        - Automation API
            - Programs that use the Java API can now read and change `Station Settings`, guard signals and the autonomy settings, and save them, as the autonomy editor does.
    - Bug Fixes
        - Autonomy
            - Improved input validation on the `Maximum train length` box in `Station Settings` and its `Ctrl+B` question, and on the `Train Length` box on the `Autonomy` tab of `Locomotive Settings`.
            - Fixed a bug where autonomy, a timetable, `Return Home` or a train sent by hand could start when the track diagram's `Station Settings` was open, or the `Autonomy` tab of `Locomotive Settings` had changes that were not saved.
            - Fixed a bug where the trains did not stop when you pressed `Graceful Stop` right after pressing `Start Autonomous Operation`.
            - Fixed a bug where autonomy and the timetable could both run at once when you pressed `Start Autonomous Operation` and `Execute Timetable` at almost the same moment.
            - Fixed a bug where `Return Home` or `Start Autonomous Operation` could still be clicked for a moment, and then started something or showed a message, when you pressed `Start Autonomous Operation` or `Execute Timetable`.
            - Fixed a bug where the track diagram's `Station Settings` stayed open behind the autonomy editor, and a guard signal pencil or `Pick on the Diagram...` in `Unavailable while` opened only the editor, when you opened the editor from that window or while it was open.
            - Fixed a bug where an `Exit guard signal` stayed green over a train that had come into its station past it, when trains arrived at that station from both ends in autonomy.
            - Fixed a bug where a change was still saved when you pressed `OK` in the `Unavailable while` list or a locomotive list, or added or removed a guard signal, after a run had begun while that window was open.
            - Fixed a bug where `Station Settings` could still grow one line taller after it appeared when a table cell answered differently for the two sides.
            - Fixed a bug where `Station Settings` could be made so narrow that its settings were cut off when you resized it.
            - Fixed a bug where TrainControl could stop responding for a moment when the locomotive list on the `Autonomy` tab refreshed while routes were being worked out or set.
        - Central Station
            - Fixed a bug where a route could fire by itself on an old sensor change when TrainControl connected to a Central Station 3 at startup.
        - Routes
            - Fixed a bug where the route editor would not open, saying to close the editor first, when you used `Open in Route Editor...` in the layout editor, or `Edit Route`, `Add Route`, `New Route...` or a right-click on a route square while the layout editor was open.
        - Interface
            - Fixed a bug where some track pieces showed no picture in the track diagram, and a three-way switch's straight and right settings were not translated in the route editor, when the computer language was set to Turkish.
        - Automation API
            - Fixed a bug where some route commands written in capital letters were refused when a program that uses the Java API read them.
    - Notes
        - If you go back to 3.1.5 or older, a guard signal set by its address alone (typed with `Enter Its Address...`, left after its square was deleted, or added through the Java API) is kept but not switched there, and works again in 3.1.6.
* v3.1.5 [12/05/2026]
    - New Features
        - Autonomy
            - The guard signal and `Unavailable while` windows now open over `Station Settings`.  While you pick on the diagram, a click that is not a signal keeps you picking, and a right-click or Escape brings the window back.
        - Interface
            - On the `Functions` tab of `Locomotive Settings`, the `Save Active Functions as Preset` button is gone: tick `Preset` and press `Save`, or use the same item on the key menu.  The arrow that clears the preset now sits in the `Preset` heading and shows only while the preset has a function.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a locomotive's status line was cut off when the window was small and showed three locomotives side by side on the `Autonomy` tab.
            - Fixed a bug where `Station Settings` flickered and grew taller just after it appeared when you opened it for a station in the autonomy editor.
            - Fixed a bug where the `May arrive from` boxes stood far apart when you opened `Station Settings` for a station trains can enter from two sides.
            - Fixed a bug where the prompt disappeared after a refused square when you picked the squares for `Unavailable while` on the diagram.
            - Fixed a bug where a click on the diagram could change a track's direction when you stopped picking a guard signal or an `Unavailable while` station and clicked again right away.
            - Fixed a bug where autonomy stayed busy, so no train could be started, sent home or moved, when you agreed to stop the trains to load a configuration that then could not be loaded.
            - Fixed a bug where `Return Home` or `Execute Timetable` ran anyway, or TrainControl said a stop was already requested, when you used `Gracefully Stop Autonomy` while `Return Home` was planning, while either one was starting, or while a train you sent by hand was running.
            - Fixed a bug where a train could set off over a switch the Central Station was still about to throw the other way when an earlier journey ended with its commands still queued, such as after a route gave up, a Stop, a power change, a reconnect or a reload in autonomy.
            - Fixed a bug where the list of renamed locomotives cut off its last line and put each name at the end of a long file path when you closed TrainControl while autonomy files could not be saved.
            - Fixed a bug where a train could be moved, removed or placed, or a guard signal added, when you pressed Delete, Control+V or Escape while picking on the diagram or dragging a train in the autonomy editor.
            - Fixed a bug where a click on a guard signal could start a `One-Way Run`, a station name could be dragged away, or a second quick Escape could close the editor, when you picked a guard signal or an `Unavailable while` station on the diagram in the autonomy editor.
        - Interface
            - Fixed a bug where the `Preset` column did not show a preset saved with Alt+S or the key menu, and `Save` then stored ticks it had not shown, when `Locomotive Settings` was open on the `Functions` tab.
            - Fixed a bug where the `Preset` box stayed white while the rest of its row turned blue when you clicked it on an unselected row in the `Functions` tab of `Locomotive Settings`.
            - Fixed a bug where some buttons were a little shorter than the others on the `Layout` tab and the keyboard tab when you ran TrainControl on a newer Java version.
        - Track Diagram
            - Fixed a bug where a click that closed a right-click menu also changed the square under it or started dragging a train or a square, when you clicked the diagram in the track diagram editor or the autonomy editor.
* v3.1.4 [12/03/2026]
    - New Features
        - Autonomy
            - In `Station Settings`, with `Different per side` ticked, the `Trains can stop here` list for a side trains cannot arrive from is grayed out, and hovering over it says why.
            - Hovering over the grayed `Simulate` box in `Autonomy Settings` says how to start simulation mode.
        - Routes
            - Route commands spell out `Locomotive` in full, so `Loc. Stop & Reverse Direction` is now `Locomotive Stop & Reverse Direction`.
        - Interface
            - Right-clicking the name, picture or function buttons of the locomotive you are driving, or clicking its wrench, opens one menu: `Change Locomotive...`, `Edit Locomotive...`, `Edit Functions...` and `Change Icon...`.  A locomotive button's menu starts with the same first two items.
            - The `Log` tab has a `Search` box that shows only the lines containing your text, and Escape clears it.
            - The accessory keyboard's `Show Counts` checkbox shows on each key how many times its accessory has been switched, in place of the tooltip, and `Reset Counts` sets every count back to zero after asking.
            - The keyboard tab shows the Central Station's IP address after its connection type, for example (UDP, 192.168.1.50).
            - Hovering over the page name above the locomotive's name shows the page's number and full name only when they are not already shown.
            - Switching pages on the keyboard tab is faster.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where autonomy could forget a train's place, home and timetable rows when you renamed its locomotive while the setup's files could not be saved.
            - Fixed a bug where the `Routing Logic` label looked like part of the `Turn On Functions on Departure` line when you opened the `Autonomy Settings` page.
            - Fixed a bug where the `Autonomy` menu told you to download a new copy of the track diagram when you started TrainControl with a layout folder that could not be read.
        - Interface
            - Fixed a bug where the wrench next to a function's icon showed no hand pointer or highlight when you pointed at it in the `Functions` tab of `Locomotive Settings`.
            - Fixed a bug where a locomotive's name could be split across two lines in messages that list locomotives, such as `Clear All Locomotives` in the autonomy editor.
            - Fixed a bug where most windows used a plain fallback font instead of your system's font when you ran TrainControl on Linux or macOS.
            - Fixed a bug where the tabs and `Save` button of `Locomotive Settings`, or the picture in `Station Settings`, were cut off when you made the window too short.
            - Fixed a bug where open page windows switched to unrelated pages when you used `Sync Database w/ Central Station` after an unreadable layout folder became readable again.
        - Central Station
            - Fixed a bug where the `Starting TrainControl...` window took up to 17 seconds to appear when you started TrainControl with a Central Station that was slow to respond.
* v3.1.3 [11/30/2026]
    - New Features
        - Autonomy
            - In `Station Settings`, tick `Different per side` to set `Allowed trains` separately for each side trains arrive from.
            - In `Station Settings`, a red X beside a pencil resets that setting to its default, after asking, and the settings under each heading are grouped more clearly.
            - In simulation mode, `Simulate` in `Autonomy Settings` is always on, so starting autonomy no longer asks about it.
        - Routes
            - Routes can include `Loc. Stop & Reverse Direction`, which stops a locomotive and reverses it, whichever way it is facing.
        - Interface
            - The `Log` tab has `Info`, `Warnings` and `Errors` checkboxes to show or hide each type of message, keeps five times as many lines, and `Export Log...` saves only what is shown.
            - The Central Station's response time in the lower right shows times over one second in full (for example `4500 ms`) and over ten seconds as `>10 s`.
            - When the Central Station stops responding, a spinning red icon shows `Reconnecting...` while TrainControl reconnects.  Without a connection it shows `Not Connected`, and in simulation mode `Simulation Mode`.
            - In simulation mode, the start button and the track diagram's right-click menu say `Simulate Autonomous Operation`, and `Echo Sent Commands` stays on.
            - `Cancel` stops a sync that is still waiting for the Central Station and leaves everything unchanged.  If you cancel `Switch to Central Station Layout` or `Download Central Station Layout Files...`, you stay on your current layout.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a new autonomy setup did not start with the default settings when you set up autonomy for a layout for the first time.
            - Fixed a bug where a renamed locomotive was lost from the autonomy setup when you quit TrainControl while one of the setup's files could not be saved.  TrainControl now retries, and asks before closing if it still fails.
            - Fixed a bug where `Station Settings` kept showing the old choices when you used Undo or Redo in the autonomy editor.
        - Routes
            - Fixed a bug where speed and direction commands you entered for one locomotive were merged when you used `Capture from the layout` in the route editor.
            - Fixed a bug where a new command was not scrolled into view and selected when you added it with `Add Command` or `Capture from the layout` in the route editor.
        - Central Station
            - Fixed a bug where the question asking for the Central Station's address could fall behind other programs when you started TrainControl without a connection.
            - Fixed a bug where TrainControl kept running when you closed its window while it was still connecting to the Central Station at start-up.
            - Fixed a bug where the previous layout's track diagram came back with no page selected when you used `Sync Database w/ Central Station` after `Switch to Central Station Layout` failed.
            - Fixed a bug where a multi-unit sharing another locomotive's address was offered that locomotive's name, and that locomotive's renames were not offered, when you used `Sync Database w/ Central Station`.
            - Fixed a bug where locomotives set to `Ignore` were listed again when you used `Sync Database w/ Central Station`.
        - Interface
            - Fixed a bug where the main window opened in the top left corner of the screen when TrainControl started for the first time or with `Remember Window Locations` unticked.
            - Fixed a bug where the locomotive picture's tooltip sometimes did not show when you hovered over it with the power on after start-up.
            - Fixed a bug where the `Autonomy Controls` checkbox did not line up with the left edge of the track diagram.
            - Fixed a bug where the main window could cover the layout editor opened just after start-up, or the `Sync failed` message, when `Window Always on Top` was ticked.
            - Fixed a bug where the `Exit Guard Signal...` and `Entry Guard Signal...` windows could fall behind the editor when you picked a guard signal in `Station Settings`.
            - Fixed a bug where the route list could be left partly drawn, or a route's right-click menu would not open, when a sync or `Enable Auto Execution` changed a route in the `Routes` tab.
            - Fixed a bug where locomotive keyboard shortcuts did nothing after you clicked into the text of the `Log` tab.
            - Fixed a bug where some labels were cut off on Linux, such as `Alle stoppen` on the `Locomotive Control` tab in German, the `Statistics` headings, `Exclude Page` in the editor and `Sort by:` on the `Routes` tab.
            - Fixed a bug where the `Autonomy Settings` page and the start button above it were cut off, and its sliders did not line up, when you used TrainControl in Spanish, French, Italian or Polish.
    - Notes
        - If you go back to 3.1.2, a route step `Loc. Stop & Reverse Direction` runs as a change of direction to forward, and per-side `Allowed trains` lists are ignored in favor of the station's single list.
* v3.1.2 [11/27/2026]
    - New Features
        - Autonomy
            - In the `Station Settings` picture, clicking the station changes `May depart` and clicking an arrow changes that track, offering `Up to Next Station` or `Only Clicked Track` when the line further on points the other way.
            - A station's `Priority` is now `Importance`, also in the route choices: a higher number is preferred, and a negative one makes the station a last choice.
            - `Manage Configurations` has `Save As...` to copy the current configuration with its trains and timetable, and `New Configuration...` now starts blank.
        - Locomotive Control
            - `Sync Database w/ Central Station` lists in one table every locomotive the Central Station has renamed or given another address, changes only the rows you answer, and the `Locomotives` menu shows `*` until you do.  Automatic syncs no longer change addresses.
            - `Import from CSV...` asks what to do with locomotives that may already be here under another name: `Merge`, `Replace`, `Keep Both` or `Ignore`.
        - Interface
            - The lower right of the main window shows how quickly the Central Station answers, in green, yellow or red, and the line beside `Primary Keyboard Controls` names the station and its firmware.
            - Windows reopen where you left them, page windows included; untick `Remember Window Locations` under `Preferences` to turn this off.
            - Long messages wrap instead of growing wider than the screen, and many are shorter and clearer.
            - The `Log` tab marks warnings with a yellow triangle and errors with a red one.
            - The pointer is a hand over the X that removes a guard signal and over the accessory keyboard's red and green halves.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where page windows stopped showing routes and trains when you used `Stop Using Autonomy` or switched configurations.
            - Fixed a bug where the `Station Settings` picture left out some of the station's arrows, such as the green ones, depending on the track diagram's display settings.
            - Fixed a bug where a train on track with only one way out did not show that direction on its caption, and `Change Direction` offered both ways.
            - Fixed a bug where a negative maximum number of active trains in an autonomy file was not read as no limit, and a damaged file gave no clear message, when you loaded it.
        - Locomotive Control
            - Fixed a bug where a locomotive already in a multi-unit could head another one when you set up a multi-unit.
            - Fixed a bug where renaming a locomotive that heads a multi-unit added a second copy of it at the next sync.
            - Fixed a bug where nothing told you when you renamed a locomotive and the autonomy files could not be updated; a message now offers `Retry`.
        - Interface
            - Fixed a bug where train icons vanished from the track diagram and page windows when an editor closed soon after the page windows opened.
            - Fixed a bug where file windows such as `Export to CSV...` opened hidden behind TrainControl and locked every window when `Window Always on Top` was ticked.
            - Fixed a bug where canceling the Save window of `Export to CSV...` or `Export Routes...` opened a second window instead of ending the export.
            - Fixed a bug where an unreadable layout was not handled when you opened, created, downloaded or synced it, or started TrainControl with it: the current layout or folder now stays and a message says so.
            - Fixed a bug where a sync that read only part of the Central Station's data ended without a warning.
            - Fixed a bug where a square that links to another page showed that page's name as an address when `Show Addresses` was ticked.
            - Fixed a bug where pictures were blurry, (i) marks differed in size, four-digit addresses and tight station names were cut short, and a parked train hid a small curved sensor's arrows when you used Java 21 with Windows display scaling above 100%.
* v3.1.1 [11/21/2026]
    - New Features
        - Java 21
            - TrainControl runs on Java 21, which draws the whole window sharp, track diagram and pictures included, at Windows display scaling above 100% (for example 125% or 150%).  Java 8 keeps working as before.
            - The Large track diagram has new, finer squares.
            - On any Java newer than 8, the file chooser's `Look In` list works, and settings are kept when the folder path has a non-English letter.
        - Autonomy
            - Ctrl+G starts autonomy, Ctrl+Q stops it gracefully, and Ctrl+H sends every locomotive home after asking.  In the autonomy editor, Ctrl+V places the selected locomotive on a station and Delete takes its train off.
            - `Test a path` and `Why not Moving?` give one answer for automatic and hand sends, with a path only a hand send can take in purple and the destinations in a table; the `Path Type` choice is gone.
            - The autonomy editor's list of things to look at agrees with `Test a path` about which stations can be reached.
            - The `Station` preset lets trains run through, while `Terminus` and `Parking` untick `Trains can pass through`, and a small white dot marks a station trains must stop at.  `Parking` is a terminus full autonomy never chooses.
            - The autonomy editor has a `Grayed-out Icons` box under `Visible Elements`: untick it to leave the squares autonomy ignores empty instead of grayed.
            - `Station Settings` shows an `*` on `Advanced` when a setting under it has been changed, the `Maximum train length` box has arrows and shows `Any` at 0, and hovering over `Some trains` explains each condition.
            - `Debugging Tools` is now `Path Debugging`, and the filter box sits below the list of `Things to look at`, with a gray `Filter` hint.
        - Locomotive Control
            - `Sync Database w/ Central Station` is now in the `Locomotives` menu and first asks about locomotives renamed at the Central Station; `Check for Renamed Locomotives` is gone.
        - Interface
            - Ctrl+Enter saves in the editors, `Locomotive Settings` and the route editor, and is `Done Editing` in `Station Settings`.
            - On Java 8, the pointer over links and buttons is a smooth, bold hand.
            - The Layout tab's `All` button opens its windows about twice as fast, and after you save or cancel in the track editor only the page windows whose page changed are redrawn.
            - In simulation, a red triangle in the lower right of the main window reminds you that TrainControl is not connected to a Central Station, and the yellow triangle for a Central Station that is not answering moved to the same place.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a page left out of autonomy was drawn as an empty grid instead of in gray when `Grayed-out Icons` was unticked in the autonomy editor.
            - Fixed a bug where `Cancel` in the autonomy editor undid the last pause or go you pressed on a train while the editor was open, even after `Activate All Trains`.
            - Fixed a bug where a train whose journey failed partway was not recorded where it stopped, and its destination stayed taken.
            - Fixed a bug where `Station Settings` showed arrival arrows on a station that allows trains from every side.
            - Fixed a bug where `Station Settings` stayed in the way when you picked a train's tail on the diagram.
            - Fixed a bug where the station picture in `Station Settings` showed which S88 squares were occupied, with parts of it faded.
            - Fixed a bug where the `Autonomy Controls` box above the track diagram did not hide the trains' orange lines, or show the trains at once when ticked again.
            - Fixed a bug where the picture in `Station Settings` did not show which way trains may run beside the station when the track diagram drew that arrow further along; clicking it now sets that whole stretch.
            - Fixed a bug where the `Start Autonomous Operation` button ran past the track diagram's right edge.
        - Central Station
            - Fixed a bug where a train's stop (speed 0) could be lost when a CS3 stopped answering.
            - Fixed a bug where a route that syncing replaced was no longer armed, and an armed S88 route could fire on a late sensor answer just after a sync.
            - Fixed a bug where a sync downloaded some Central Station files more than once, and hung when a station picture never arrived.
            - Fixed a bug where a stop sent from a CS3 for a single locomotive did not show that locomotive stopped in TrainControl.
        - Locomotive Control
            - Fixed a bug where `Cancel` in `Locomotive Settings` threw away what you typed without asking first.
        - Interface
            - Fixed a bug where menus were smaller than the rest of the window's text at 100% display scaling.
            - Fixed a bug where the uncoupler square on the track diagram was lopsided and showed a seam beside the track; the turntable square is also redrawn, with eight tracks leading out of it.
            - Fixed a bug where a new route item did not start at address 0; in a route you can edit, a cell its row has no use for now shows `---`.
            - Fixed a bug where page windows lost their addresses when you edited the layout while `Show Addresses` was ticked.
            - Fixed a bug where `Open Layout` and `Recent Layouts` accepted a folder whose layout lists no pages, instead of keeping the current layout.
            - Fixed a bug where messages about autonomy used different words for it in some translations, and several translations now read more naturally.
    - Notes
        - A station set up with 3.1.0's `Terminus` or `Parking` preset keeps letting trains run through until you press `Terminus` or `Parking` again in `Station Settings`.
* v3.1.0 [11/15/2026]
    - New Features
        - Locomotive Control
            - `Locomotive Settings` replaces the separate dialogs with one window of tabs: `Basic Settings`, `Functions`, `Notes`, `Multi-Unit` and `Autonomy`.  Open it with Ctrl+E or from the key menu.
            - The `Functions` tab lists every function in one table, and the `Autonomy` tab has the train length, `Reversible`, and the departure and arrival functions.
            - `Add Locomotive...` (Ctrl+D) opens the same window, and a warning shows when another locomotive uses the address.
            - The window opens grayed out while autonomy runs or the locomotive is moving, though you can still save presets.
            - A locomotive in a multi-unit shows the unit's name as a link on its `Multi-Unit` tab, which opens the unit's settings.
            - With the power off, hovering over a locomotive's picture shows a wrench that opens its settings.
            - `Import from CSV...` reads a file saved by `Export to CSV`, adding new locomotives and merging the ones you have, after showing what will change.
            - `Save Current Speed as Preset` (Alt+U) also sets the speed autonomy uses.
        - Autonomy
            - `Station Settings` puts all of a station's settings in one window (right-click menu or Ctrl+O), with `Trains can stop here` and `Trains can pass through` boxes and a `Train Placement` tab for the train standing there.
            - `Mass Edit...` under `Station Tools` changes several stations at once.
            - A station's right-click menu groups the train items, such as `Change Direction`, `Change Arrived From` and `Is Active`, and every square's menu starts with its name and `Station Settings...`.
            - In the autonomy editor, you can place the selected locomotive from a station's menu, drag a train between stations, filter `Things to look at`, and use `Find a Point...` (Ctrl+F).
            - You can send a standing train while another one is still on its way, and no new trips start while the CS3 connection is down.
            - `May depart` shows the only way out at a dead end, the setup check warns about directions that leave trains no way out, and `Closed - No Trains` is gone: untick `Trains can stop here` or press `Off`.
        - Track Diagram
            - The track diagram editor has icons to add, duplicate, rename, delete and move pages, `Manage Pages` is now `Tools`, and page links keep working when pages are renamed or moved.
            - Ctrl+R rotates the squares you have picked, and diagrams draw faster and flash less.
        - Central Station
            - TrainControl connects to a CS3 over TCP, falls back to UDP, and switches to UDP at once if the connection drops; a CS2 still uses UDP.  A warning shows while the Central Station isn't answering.
            - Startup and sync with a CS3 read every sensor's state, so the track diagram shows them as they are, and S88 routes wait until every sensor has reported.
            - `Download Central Station Layout Files...` asks before replacing a layout and no longer freezes the window.
            - When the Central Station cuts the track power after a short circuit, TrainControl shows the power as off and names the output that tripped.
            - A failed sync says what went wrong, with `Retry`, and a CS3 sync skips what it can't read instead of failing.
        - Interface
            - `Layouts` > `Manage Pages...` is now `Edit/Add Pages...` (it replaces the separate `Edit Layout Page` menu), `Show Current Layout Folder` is under `Recent Layouts`, and the layout in use is marked `(in use)`.
            - `Hide Hover Tooltips` on the `Preferences` menu hides tooltips and the shortcut keys in menus.
            - The accessory keyboard has 16 tabs of 128 addresses, each key with a red and a green half, and `Export Counts` saves how often each was used.
            - The log shows the time of each line, `File` > `Export Log...` saves it, and `File` > `Change Central Station IP Address...` sets the address for the next start.
            - Click an (i) to read its explanation at once, and menu items show their shortcut keys.
            - Grayed menu items, such as those grayed while autonomy runs, say why when you hover over them.
            - The `Preferences` menu is rearranged, keeping your settings.  The `Help` menu has the guides, `Check for Updates Now`, `View Releases` and `About TrainControl`, and `Routes` has `New Route...`.
            - An `All` button after the Layout tab's S, M and L buttons opens every page in its own window.  Where the menus are in the title bar, `Window Always on Top` is on the Keyboard tab.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where `Return Home` could find a different plan on another computer; it may now take up to about 15 seconds on a crowded layout.
            - Fixed a bug where `Cancel` in the autonomy editor did not put every train back where it stood, and could lose a paused train or mix up a timetable entry.
            - Fixed a bug where changes `Cancel` could not undo, such as a sync or switching layouts, were allowed while an editor was open.
            - Fixed a bug where a command window that stopped showing output held up sensor reports, which could make trains run past their stops.
            - Fixed a bug where `Path Integrity Validation` stopped the train while the Central Station was busy, instead of waiting up to 30 seconds.
            - Fixed a bug where a train's destinations in the right-click menu were not in reading order (ParkingTrack10 before ParkingTrack4).
        - Locomotive Control
            - Fixed a bug where Ctrl+B did not move the copied locomotive to the active button, and saving a typed address could change the decoder type you had not changed.
        - Track Diagram
            - Fixed a bug where S88 squares showed no tooltip, and page windows did not redraw after a sync, follow a renamed page or close when their layout or page was gone.
        - Central Station
            - Fixed a bug where TrainControl looked stuck during `Auto-Detect` at start-up; it now shows which networks it is searching.
            - Fixed a bug where a file that arrived cut off from the Central Station was not asked for again, and names with umlauts or accents from older Central Stations showed wrongly.
            - Fixed a bug where a sync could change the address of a moving locomotive, and `Check for Renamed Locomotives` missed a locomotive renamed at the Central Station.
        - Interface
            - Fixed a bug where questions and messages did not open over the window you were working in.
            - Fixed a bug where `Restore from Backup` and `Open Layout...` accepted a folder that isn't a layout, and a backup holding an empty file could replace yours.
            - Fixed a bug where TrainControl did not say which file could not be saved when you closed it; it now asks you to `Retry` or `Exit Without Saving`.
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
            - Fixed a bug where a switch and a signal sharing an address did not change together, and on a CS3 a square could control the wrong one of an MM2 and a DCC accessory at the same address.
        - Central Station
            - Fixed a bug where locomotive pictures stored outside the CS3's standard folders did not show.
    - Notes
        - Saving a track diagram page now records each accessory's protocol, MM2 included.
* v3.0.7 [11/02/2026]
    - New Features
        - Routes
            - The route editor is rebuilt so commands and conditions work alike: drag rows by their handle, use Alt+Up and Alt+Down, or right-click to insert, move, duplicate or delete.  `Undo` and `Redo` (Ctrl+Z, Ctrl+Y) work in both lists.
            - Conditions sit in outlined groups whose rule, `All of these must be true` or `At least one must be true`, you change by clicking it, and `Group Selected`, `Ungroup` and `Split Here` build the groups.
            - On the Routes tab, with the track power off, each route shows a wrench that opens it for editing.
        - Autonomy
            - In the autonomy editor, `Test a path` and `Why not Moving?` outline what you can click in orange, and their answers stay on screen until you close them.
            - `Why not Moving?` names every station the train can go to, not just the first four.
    - Bug Fixes
        - Routes
            - Fixed a bug where a value typed into a cell in the route editor was not saved by `Save`; `Cancel` now asks before throwing it away.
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
            - Fixed a bug where `Recent Layouts` showed long folder paths that made the menu very wide.
            - Fixed a bug where right-clicking a locomotive's picture opened the icon file chooser while the power was on.
* v3.0.5 [10/29/2026]
    - New Features
        - Interface
            - The Stats tab's `Usage Graph` is a new chart: show 7 days, 30 days, 90 days, a year or everything, page back and forth, and hover over a bar to see its hours and most-run locomotives.
        - Track Diagram
            - `Add Blank Page` suggests a name, `New Page 1` or the next number not taken.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where text labels flashed in black when the editor switched to `Autonomy Setup` with `Text Labels` off.
        - Interface
            - Fixed a bug where typing a bracket or other symbol in the Stats tab's filter caused an error.
            - Fixed a bug where the usage graph counted a multi-unit's running time twice.
            - Fixed a bug where `Quick Find Locomotive` skipped a locomotive's key or went to an old one after you remapped keys.
        - Routes
            - Fixed a bug where `Delete` in the route editor's right-click menu removed only one of the selected conditions.
        - Track Diagram
            - Fixed a bug where the editors' `Text Labels` box also hid text in the main window, pop-up windows and saved pictures.
* v3.0.4 [10/26/2026]
    - New Features
        - Interface
            - `File` > `Restore from Backup` restores a backup made with `Back Up TrainControl Data...`, saving your current data first as a backup ending in `before-restore`; start TrainControl again to use the restored data.
            - `Layouts` > `Recent Layouts` lists the last five layouts you opened.
            - Messages and tooltips are shorter in every language, and long lists in popups scroll instead of stretching the window.
        - Routes
            - Right-click a condition, or an `and` or `or` line, to insert, move, indent or delete it, and right-click below the list to add one.
        - Track Diagram
            - The layout editor has a `Manage Pages` menu to add, rename, duplicate, delete or combine pages.
            - `Save Current Track Diagram as a Picture...` offers Small, Medium and Large.
    - Bug Fixes
        - Updates
            - Fixed a bug where `Help` > `Download Update` stopped working because GitHub had started refusing it.
        - Autonomy
            - Fixed a bug where `Test a Path` did not start a train facing the way it stands at the station.
    - Notes
        - On 3.0.3 or older, download 3.0.4 by hand from the releases page; `Download Update` works again from 3.0.4 on.
* v3.0.3 [10/25/2026]
    - New Features
        - Locomotive Control
            - The locomotive icon window has a `Clear Local Locomotive Icon` button.
        - Routes
            - Shift-click several conditions to indent or outdent them together, and moving a condition moves it past a whole group.
        - Autonomy
            - Notices float over the bottom of the autonomy editor's diagram, and an X hides each one.
            - While autonomy or a route runs, a refused edit says why, and so does a grayed-out item when you point at it.
            - `Name Everything...` and `Rename...` refuse a name another station or sensor already has.
        - Automation API
            - The API guide links six short example programs, one for each common job.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where the previous layout's trains stayed in memory when you opened another layout.
            - Fixed a bug where pasting a train onto a square that is not a station did not say that trains can only be placed at stations.
            - Fixed a bug where a train placed with `Place` on a station that no train can leave was not saved.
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
            - Clearer tunnel, link and signal icons, and new track placed in the editor turns to join the track beside it.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where locomotives missing from your database stayed in the autonomy setup; they are now taken out when it loads, and a popup names them.
            - Fixed a bug where direction arrows on switches and slips did not fully decide which way trains run; older setups are corrected when they load.
            - Fixed a bug where setup edits, Start, Execute Timetable, Return Home and sending a train did not wait while a route ran.
            - Fixed a bug where `Return Home` said every train was home when some were paused.
            - Fixed a bug where a locomotive turned around during a route was not turned around in the autonomy setup.
            - Fixed a bug where the track diagram and the autonomy editor drew different direction arrows.
* v3.0.1 [10/13/2026]
    - New Features
        - Updates
            - `Download Update` can install the new version: it backs up your data, keeps the old version beside it, and restarts TrainControl.
        - Locomotive Control
            - The active locomotive's key, page and decoder are shown above its name, and `Show Page Numbers` in the Preferences menu shows each page's number on its tab.
        - Autonomy
            - Bulk Tools can activate or deactivate all trains, and a station's name can appear on more than one page.
        - Documentation
            - The autonomy guide explains how to try a setup in simulation, without a Central Station.
    - Bug Fixes
        - Autonomy
            - Fixed a bug where a train leaving a station did not turn that station's exit guard signals green.
            - Fixed a bug where a train paused on the Auto tab did not stay paused when another train's settings changed.
            - Fixed a bug where the autonomy editor's smallest size hid some of its controls at display scaling up to 175%.
            - Fixed a bug where a train on a square with no way out did not face along its track, and its tail was drawn under the switches behind it.
        - Central Station
            - Fixed a bug where TrainControl did not say why when the Central Station's data could not load at startup; it now offers to try again.
            - Fixed a bug where starting in simulation forgot your Central Station's address.
* v3.0.0 [10/12/2026]
    - New Features
        - Autonomy
            - Autonomy is set up directly on your track diagram, with no separate graph or JSON file.  It needs a track diagram stored on this computer, and offers to download one from your Central Station.
            - Setups are saved as named configurations you can copy, rename, export and import, including an older autonomy.json.
            - The setup is checked before it runs: click a finding to go to its square, or let the autonomy button fix the errors.  Anything that would change the setup is grayed out while trains are running.
            - Stations can have exit and entry guard signals, accept trains from one side only, be taken out of service, or allow only chosen locomotives, and `Is Active` in a station's right-click menu pauses its train.
            - Choose how trains pick their route: shortest track, fewest stations, or the station that has waited longest.
            - Bulk Tools fill in missing track and train lengths, reopen one-way track, and set or restore every train's home.
            - Set a train's length from its right-click menu, and `Show Trains` hides the editor's trains.  `Atomic Routes` stays on until every track and train has a length.
            - Right-click a train to see where it can be sent, and when a train is not moving, the locomotive list and `Why not Moving?` say why.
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
            - Shift+click, or drag a box (Control+M), to select squares to move, copy, rotate or delete together; one undo takes it all back.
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
            - Fixed a bug where an interrupted layout download left a half-written file.
        - Interface
            - Fixed a bug where confirmations that delete or overwrite had Yes selected.
    - Notes
        - **Before going back to v2.8.2 or earlier, keep a copy of your settings:** those versions read only the first 10 keyboard pages and discard the rest when they save.
        - A station out of service can no longer be sent to or driven through, even by hand.  To keep a parking track reachable by hand, untick its `Full autonomy` choice in `Station Settings` instead.
        - A route with an emergency stop can no longer contain other commands; older ones are split in two automatically.
        - The "paste entire row" and "paste entire column" options were removed.
* v2.8.3 [11/16/2026]
    - Bug Fixes
        - Central Station
            - Syncing with a CS3 and starting TrainControl now read the real state of its feedback sensors, and a route triggered by an S88 sensor does not fire until the CS3 has confirmed those states.  Previously a route could fire on a sensor state that was out of date.
            - A short circuit at the Central Station now shows the track power as off in TrainControl, with one warning each time the power is cut.
            - When a CS3 has an MM2 accessory and a DCC accessory on the same address, each square on the track diagram now switches the right one, and downloading the layout keeps each square's protocol.
            - Station files that arrive cut off are now fetched again instead of being used, and names with accented letters in files from the Central Station are read correctly.
            - A switch and a signal on the same address now both follow the Central Station on the track diagram.  Previously the signal could stay red there while a route had turned it green.
            - A short message from the Central Station is no longer taken for an emergency stop, and Stop now works while TrainControl is not connected.
            - Locomotive pictures stored outside the CS3's standard folders now show up.
            - A sync no longer gives a locomotive a new address while it is moving.
            - Starting a simulation now keeps the Central Station's address.
            - The page list of a downloaded layout is saved safely, so an interrupted download cannot leave it cut off.
            - A sensor that an S88 route uses is no longer lost when the layout is read, even if no track diagram page shows it.
            - Sensor changes are no longer held up when the command window stops accepting output, and short bursts of messages from the Central Station are no longer dropped.
        - Autonomy
            - `Path Integrity Validation` now waits while a busy CS3 is still switching other accessories, instead of reporting a path as broken.
            - Autonomy, timetables and `Return Home` now wait while the track power is off, and no train leaves while it is off.  If the power is switched off and on again before a train leaves, the train is held back.
        - General
            - `Download Update` works again.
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
