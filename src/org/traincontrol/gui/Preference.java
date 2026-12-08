package org.traincontrol.gui;

import java.io.File;
import java.util.prefs.Preferences;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.Conversion;

/**
 * The defaults registry (FR-272): every preference the application reads by a fixed key, with its default and why.  A
 * read goes through its entry, so each default is written once; `regression.testTheDefaultsAgree` fails a read that
 * names a fallback itself or a key that is not here.  The keys never change: a stored choice must carry over.
 */
public enum Preference
{
    // Preferences menu
    ALWAYS_ON_TOP(perFolder("OnTop"), true, "Adam's ruling: the keyboard stays in view over the Central Station app"),
    REMEMBER_WINDOW_LOCATIONS(perFolder("WindowLocation"), true, "windows reopen where they were left"),
    HIDE_HOVER_TOOLTIPS(HoverTooltips.PREF, false, "new users need the tips"),
    SLIDERS_CHANGE_ACTIVE_LOC(TrainControlUI.SLIDER_SETTING_PREF, false, "a slider drives only its own locomotive"),
    KEYBOARD_HINTS(TrainControlUI.SHOW_KEYBOARD_HINTS_PREF, true, "teaches the keyboard, the app's core"),
    ACTIVE_LOC_IN_TITLE(TrainControlUI.ACTIVE_LOC_IN_TITLE, true, "a popup says which locomotive it drives"),
    PAGE_TABS(TrainControlUI.TABS_SETTING_PREF, false, "the arrows take less room than a tab per page"),
    PAGE_NUMBERS(TrainControlUI.SHOW_PAGE_NUMBERS, false, "the page's name alone reads cleaner"),
    KEYBOARD_LAYOUT(TrainControlUI.KEYBOARD_LAYOUT, 0, "Adam's ruling: QWERTY, the first of KEYBOARD_TYPES"),
    ACCESSORIES_MM2(TrainControlUI.PREFERRED_KEYBOARD_MM2, true, "Marklin's accessory decoders are MM2"),
    KEYBOARD_COUNTS("KeyboardShowCounts", false, "Adam's ruling: the keys show only their addresses (FR-289)"),
    DIAGRAM_ADDRESSES(TrainControlUI.LAYOUT_SHOW_ADDRESSES, false, "a clean diagram first"),
    PATH_VALIDATION(perFolder("EnhancedPathValidation"), true, "a safety check"),
    INACTIVE_LABELS(TrainControlUI.SHOW_INACTIVE_LABELS_PREF, true, "a caption that vanishes surprises more"),
    GRAY_STATION_LABELS(TrainControlUI.STATION_LABELS_GREY, true, "gray captions stay behind the track"),
    RESTRICTION_ARROWS(TrainControlUI.DIAGRAM_RESTRICTION_ARROWS, true, "one-way track is shown (FR-037)"),
    ALLOWED_DIRECTIONS(TrainControlUI.DIAGRAM_ALLOWED_DIRECTIONS, false, "green on every open run is most of a layout"),
    POWER_AT_START(perFolder("AutoPowerOn"), 0, "Adam's ruling: power On; 1 is Off, 2 leaves it as it was"),
    LOAD_AUTONOMY(perFolder("AutoLoadAutonomy"), true, "a setup opens loaded; running it is a separate press"),
    CHECK_FOR_UPDATES(TrainControlUI.CHECK_FOR_UPDATES, true, "users hear of new releases"),
    MENU_BAR(TrainControlUI.MENUBAR_SETTING_PREF, true, "the menus are where a new user looks"),
    ROUTES_BY_NAME(TrainControlUI.ROUTE_SORT_PREF, false, "routes listed by ID, as the Central Station numbers them"),
    ECHO_COMMANDS(TrainControlUI.ECHO_COMMANDS_PREF, false, "debug only; a simulation turns it on itself"),
    // Remembered between runs
    EDITOR_GRID(TrainControlUI.EDITOR_GRID_PREF, true, "the grid shows where a piece goes"),
    EDIT_OPENS_AUTONOMY(TrainControlUI.LAST_EDITOR_AUTONOMY_PREF, false, "Edit opens the track editor at first"),
    CROP_ICON(TrainControlUI.CROP_LOC_ICON_PREF, false, "off until asked for (FR-022)"),
    LOC_MAPPING_PAGES(perFolder("LocMappingPages"), 10, "ten keyboard pages to start with"),
    CENTRAL_STATION_IP(perFolder("initIP"), "", "none until the user gives one"),
    LAYOUT_FOLDER(perFolder("LayoutOverridePath"), "", "none: the Central Station's own layout"),
    LAST_LOCAL_LAYOUT(perFolder("LastLocalLayoutFolder"), "", "none until a local layout is opened"),
    RECENT_LAYOUTS(perFolder("RecentLayoutFolders"), "", "none opened yet"),
    LAST_USED_FOLDER(TrainControlUI.LAST_USED_FOLDER, workingFolder(), "choosers open in the working folder at first"),
    LAST_USED_ICON_FOLDER(TrainControlUI.LAST_USED_ICON_FOLDER, workingFolder(), "the same, for icons"),
    PAGE_TITLES(TrainControlUI.LAYOUT_TITLES_PREF, "", "no diagram windows to reopen; read per page size"),
    DIAGRAM_SQUARE_SIZE("MainDiagramSquareSize", TrainControlUI.SMALL_TILE_SIZE, "Small, as the main window opened"),
    // The autonomy editor's view
    EDITOR_DIRECTIONS("autonomyEditorDirections", 1, "restrictions only: open track is most of a layout"),
    EDITOR_LENGTHS("autonomyEditorLengths", false, "lengths only once asked for"),
    EDITOR_UNMEASURED("autonomyEditorUnmeasured", false, "a new setup is all unmeasured"),
    EDITOR_TRAINS("autonomyEditorTrains", true, "where the trains stand"),
    EDITOR_IGNORED("autonomyEditorIgnoredSquares", true, "what autonomy leaves out"),
    EDITOR_CAPTIONS("autonomyEditorCaptionMode", AutonomyEditorPanel.CAPTIONS_STATIONS, "Adam: Station Names first"),
    EDITOR_TEXT_LABELS("autonomyEditorTextLabels", false, "station names first");

    /** The stored name. */
    public final String key;
    /** A Boolean, Integer or String: what a read gives while nothing is stored. */
    public final Object fallback;
    public final String reason;

    Preference(String key, Object fallback, String reason)
    {
        this.key = key;
        this.fallback = fallback;
        this.reason = reason;
    }

    /** A key kept per working folder, so each copy of the application has its own. */
    private static String perFolder(String name)
    {
        return name + Conversion.getFolderHash(10);
    }
    private static String workingFolder()
    {
        return new File(".").getAbsolutePath();
    }

    public boolean flag()
    {
        return flag(TrainControlUI.getPrefs());
    }
    public boolean flag(Preferences node)
    {
        return node.getBoolean(key, (Boolean) fallback);
    }

    public int number()
    {
        return number(TrainControlUI.getPrefs());
    }
    /** Reads a value stored as text too, as `KEYBOARD_LAYOUT` was before 3.1.3. */
    public int number(Preferences node)
    {
        return node.getInt(key, (Integer) fallback);
    }

    public String text()
    {
        return text(TrainControlUI.getPrefs(), "");
    }
    /** The value under this key with `suffix` appended, for a setting kept per page size. */
    public String text(Preferences node, String suffix)
    {
        return node.get(key + suffix, (String) fallback);
    }
}
