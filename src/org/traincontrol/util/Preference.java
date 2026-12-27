package org.traincontrol.util;

import java.io.File;
import java.util.prefs.Preferences;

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
    HIDE_HOVER_TOOLTIPS("HideRightClickMenuTips", false, "new users need the tips"),
    SLIDERS_CHANGE_ACTIVE_LOC("SliderSetting", false, "a slider drives only its own locomotive"),
    KEYBOARD_HINTS("KeyboardHits", true, "teaches the keyboard, the app's core"),
    ACTIVE_LOC_IN_TITLE("ActiveLocInTitle", true, "a popup says which locomotive it drives"),
    PAGE_TABS("MappingTabs", false, "the arrows take less room than a tab per page"),
    PAGE_NUMBERS("ShowPageNumbers", false, "the page's name alone reads cleaner"),
    KEYBOARD_LAYOUT("KeyboardLayout", 0, "Adam's ruling: QWERTY, the first of KEYBOARD_TYPES"),
    ACCESSORIES_MM2("PreferredKeyboardMM2", true, "Marklin's accessory decoders are MM2"),
    KEYBOARD_COUNTS("KeyboardShowCounts", false, "Adam's ruling: the keys show only their addresses (FR-289)"),
    DIAGRAM_ADDRESSES("LayoutShowAddresses", false, "a clean diagram first"),
    PATH_VALIDATION(perFolder("EnhancedPathValidation"), true, "a safety check"),
    COUNT_LATER_SENSORS(perFolder("CountLaterSensors"), false, "Adam's ruling: off, each sensor trips in order (FR-320)"),
    INACTIVE_LABELS("ShowInactiveLabels", true, "a caption that vanishes surprises more"),
    GRAY_STATION_LABELS("StationLabelsGrey", true, "gray captions stay behind the track"),
    RESTRICTION_ARROWS("DiagramRestrictionArrows", true, "one-way track is shown (FR-037)"),
    ALLOWED_DIRECTIONS("DiagramAllowedDirections", false, "green on every open run is most of a layout"),
    POWER_AT_START(perFolder("AutoPowerOn"), 0, "Adam's ruling: power On; 1 is Off, 2 leaves it as it was"),
    LOAD_AUTONOMY(perFolder("AutoLoadAutonomy"), true, "a setup opens loaded; running it is a separate press"),
    CHECK_FOR_UPDATES("CheckForUpdates", true, "users hear of new releases"),
    MENU_BAR("MenuBarOn", true, "the menus are where a new user looks"),
    ROUTES_BY_NAME("RouteSorting", false, "routes listed by ID, as the Central Station numbers them"),
    ECHO_COMMANDS("EchoSentCommandsWhenSimulating", false, "debug only; a simulation turns it on itself"),
    // Remembered between runs
    EDITOR_GRID("EditorGrid", true, "the grid shows where a piece goes"),
    EDIT_OPENS_AUTONOMY("LastEditorWasAutonomy", false, "Edit opens the track editor at first"),
    CROP_ICON("CropLocIcon", false, "off until asked for (FR-022)"),
    LOC_MAPPING_PAGES(perFolder("LocMappingPages"), 10, "ten keyboard pages to start with"),
    CENTRAL_STATION_IP(perFolder("initIP"), "", "none until the user gives one"),
    LAYOUT_FOLDER(perFolder("LayoutOverridePath"), "", "none: the Central Station's own layout"),
    LAST_LOCAL_LAYOUT(perFolder("LastLocalLayoutFolder"), "", "none until a local layout is opened"),
    RECENT_LAYOUTS(perFolder("RecentLayoutFolders"), "", "none opened yet"),
    LAST_USED_FOLDER("LastUsedFolder", workingFolder(), "choosers open in the working folder at first"),
    LAST_USED_ICON_FOLDER("LastUsedIconFolder", workingFolder(), "the same, for icons"),
    PAGE_TITLES("LayoutTitlesPref", "", "no diagram windows to reopen; read per page size"),
    DIAGRAM_SQUARE_SIZE("MainDiagramSquareSize", 30, "Small, as the main window opened"),
    // The autonomy editor's view
    EDITOR_DIRECTIONS("autonomyEditorDirections", 1, "restrictions only: open track is most of a layout"),
    EDITOR_LENGTHS("autonomyEditorLengths", false, "lengths only once asked for"),
    EDITOR_UNMEASURED("autonomyEditorUnmeasured", false, "a new setup is all unmeasured"),
    EDITOR_TRAINS("autonomyEditorTrains", true, "where the trains stand"),
    EDITOR_IGNORED("autonomyEditorIgnoredSquares", true, "what autonomy leaves out"),
    EDITOR_CAPTIONS("autonomyEditorCaptionMode", 0, "Adam: Station Names first"),
    EDITOR_TEXT_LABELS("autonomyEditorTextLabels", false, "station names first");

    /** The stored name. */
    public final String key;
    /** A Boolean, Integer or String: what a read gives while nothing is stored. */
    public final Object fallback;
    public final String reason;

    /** The windows' node, /org/traincontrol/gui, or a test run's own (`Util.preferencesFor`). */
    private static final Preferences NODE = Util.preferencesFor("org.traincontrol.gui",
        System.getProperty(Util.PREFERENCES_PROPERTY));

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

    public static Preferences node()
    {
        return NODE;
    }

    public boolean flag()
    {
        return flag(node());
    }
    public boolean flag(Preferences node)
    {
        return node.getBoolean(key, (Boolean) fallback);
    }

    public int number()
    {
        return number(node());
    }
    /** Reads a value stored as text too, as `KEYBOARD_LAYOUT` was before 3.1.3. */
    public int number(Preferences node)
    {
        return node.getInt(key, (Integer) fallback);
    }

    public String text()
    {
        return text(node(), "");
    }
    /** The value under this key with `suffix` appended, for a setting kept per page size. */
    public String text(Preferences node, String suffix)
    {
        return node.get(key + suffix, (String) fallback);
    }
}
