# TrainControl keyboard commands

Every key in TrainControl, window by window. The [Readme](../Readme.md#the-keyboard) has the few you need every day, and pictures of the keyboard.

"Loc" is short for locomotive, and "Numpad" is the number pad at the right of a full-size keyboard. "Toggle" means one press turns it on and the next turns it off.

## Primary controls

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

## Locomotive shortcuts

* Alt+P (apply saved function preset for current loc)
* Alt+O (turn off all functions for current loc)
* Alt+S (save active functions as a preset for current loc)
* Alt+U (save current speed as a preset for current loc)
* Alt+V (apply saved speed preset for current loc)

## Locomotive management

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

## Tabs, pages and the menu bar

* Control+M (show or hide the menu bar, where it is not part of the window's title bar, such as on a Mac)
* Backspace/Alt+backspace, CapsLock/Alt+CapsLock (cycle through tabs)
* Minus/plus, \[/\], '/( (previous/next accessory keyboard, or previous/next layout page on the Track Diagram tab; Control with these jumps 4 accessory keyboards)
* Slash/question mark, < (cycle through function tabs on the locomotive panel)

## Track diagram editor

* Editing tiles
    * Left mouse click (cut hovered tile / paste new tile)
    * Middle-mouse click (rotate hovered tile)
    * Right mouse click (show all options)
    * Control+C (copy the selected squares, or the hovered tile when none are selected)
    * Control+X (cut the selected squares, or the hovered tile when none are selected)
    * Control+V (paste tile)
    * Control+R (rotate the selected squares, or the hovered tile when none are selected)
    * Control+T (edit text of hovered tile)
    * Control+A (edit address of hovered tile)
    * Delete (delete the selected squares, or the hovered tile when none are selected)
    * Control+Z (undo)
    * Control+Y (redo)
    * Control+Enter (save changes)
* Picking squares
    * Shift+click (select several squares at once)
    * Shift+drag (select a box of squares)
    * Control+M (select by dragging a box)
    * Escape (let go of whatever is held; with nothing held, close the editor)
* What is shown
    * Control+L (show text labels)
    * Control+D (show address labels)
    * Control+K (show the grid)
* Pages and size
    * Plus/minus, also on the number pad (next / previous page)
    * Control+I (increase diagram by 1 row and 1 column)

## Autonomy editor

* A square's settings
    * Control+S (name the hovered square)
    * Control+N (show a station name on the hovered square)
    * Control+E (set the length of the hovered piece of track)
    * Control+B (set the hovered station's longest train)
    * Control+H (set the hovered station's home locomotive)
* Trains and saving
    * Control+V (place the locomotive selected in the main window on the hovered station)
    * Delete (take the train off the hovered station)
    * Control+Enter (save changes)
* What is shown
    * Control+G (show track lengths)
    * Control+L (go to the next choice under `Station Labels`)
    * Control+D (show address labels)
    * Control+K (show the grid)
* Moving around
    * Plus/minus, also on the number pad (next / previous page)
    * Control+F (find a point by its name, on any page)
    * Control+O (open Station Settings for the hovered square, or for the finding chosen in the list)
    * Double-click a finding (open Station Settings for its station)
    * Shift+click (select several squares at once)
    * Escape (put down an armed tool; with nothing armed, close the editor)

## Track diagram (with autonomy loaded and stopped, pointer over a station)

* Control+X (pick up the train standing there)
* Control+V (put it, or the locomotive selected in the main window, down)
* Delete (take the train off)

## Route editor

* The list of commands or conditions you clicked in
    * Alt+up/down arrow (move the selected rows up/down)
    * Delete (delete the selected rows)
    * Control+Z (undo)
    * Control+Y (redo)
* Conditions
    * Control+G (put the selected conditions in a group of their own)
    * Control+Shift+G (ungroup: move the selected group's conditions into the group around it)
    * Control+Shift+S (split the group above the selected condition)
* The window
    * Control+Enter (save changes)
    * Escape (cancel)

## Other windows

* Locomotive Settings: Control+Enter (save changes), Escape (cancel)
* Station Settings: Control+Enter (done editing), Escape (close)
* The list of locomotives: Escape (close)
* The search box of the Log tab: Escape (clear)
