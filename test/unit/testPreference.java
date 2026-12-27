package unit;

import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.prefs.Preferences;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Conversion;
import org.traincontrol.util.Util;

/**
 * `Preference` on its own (FR-272): a read gives the entry's default until something is stored, and the stored value
 * after.  On a node of its own, so neither the run's settings nor the user's are read or written.  Its integration
 * tests are `ui.testWhatANewUserSees` and `regression.testTheDefaultsAgree`.
 */
public class testPreference
{
    private static Preferences node;

    @BeforeClass
    public static void setUpClass()
    {
        node = Preferences.userRoot().node(Util.ISOLATED_PREFERENCES_ROOT + "/unit-preference-" + System.nanoTime());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (node != null) node.removeNode();
    }

    /**
     * Each entry has its own key, a default of a type a reader takes, and a reason.
     *
     * MUTATION: give two entries the same key, or one a Long default or an empty reason, and this fails.
     */
    @Test
    public void testEveryEntryHasItsOwnKeyADefaultAndAReason()
    {
        Set<String> keys = new HashSet<>();

        for (Preference each : Preference.values())
        {
            assertTrue(keys.add(each.key), each + " shares its key " + each.key + " with another entry");
            assertTrue(each.fallback instanceof Boolean || each.fallback instanceof Integer
                || each.fallback instanceof String, each + "'s default is a " + each.fallback.getClass());
            assertFalse(each.reason.trim().isEmpty(), each + " gives no reason for its default");
        }
    }

    /**
     * The settings live in the windows' node, /org/traincontrol/gui, where every release stored them, or in a test
     * run's own copy of it.
     *
     * MUTATION: build `Preference.node()` with `Util.preferencesFor(Preference.class)`, and this fails.
     */
    @Test
    public void testTheSettingsStayInTheWindowsNode()
    {
        String run = System.getProperty(Util.PREFERENCES_PROPERTY);
        String root = run == null || run.trim().isEmpty() ? "" : "/" + Util.ISOLATED_PREFERENCES_ROOT + "/" + run.trim();

        assertEquals(Preference.node().absolutePath(), root + "/org/traincontrol/gui", "the settings moved to another"
            + " node, so every choice a user stored is lost");
    }

    /**
     * Every entry's key and default, written out: changing a default, or a key a stored choice lives under, is an edit
     * here too.  "+" marks a key kept per working folder.
     *
     * MUTATION: start `PAGE_TABS` on, or rename `KEYBOARD_LAYOUT`'s key, and this fails.
     */
    @Test
    public void testEveryKeyAndDefaultIsTheOneAgreed()
    {
        String agreed = "ALWAYS_ON_TOP OnTop+ true; REMEMBER_WINDOW_LOCATIONS WindowLocation+ true;"
            + " HIDE_HOVER_TOOLTIPS HideRightClickMenuTips false; SLIDERS_CHANGE_ACTIVE_LOC SliderSetting false;"
            + " KEYBOARD_HINTS KeyboardHits true; ACTIVE_LOC_IN_TITLE ActiveLocInTitle true; PAGE_TABS MappingTabs false;"
            + " PAGE_NUMBERS ShowPageNumbers false; KEYBOARD_LAYOUT KeyboardLayout 0; ACCESSORIES_MM2 PreferredKeyboardMM2 true;"
            + " KEYBOARD_COUNTS KeyboardShowCounts false;"
            + " DIAGRAM_ADDRESSES LayoutShowAddresses false; PATH_VALIDATION EnhancedPathValidation+ true;"
            + " COUNT_LATER_SENSORS CountLaterSensors+ false;"
            + " INACTIVE_LABELS ShowInactiveLabels true; GRAY_STATION_LABELS StationLabelsGrey true;"
            + " RESTRICTION_ARROWS DiagramRestrictionArrows true; ALLOWED_DIRECTIONS DiagramAllowedDirections false;"
            + " POWER_AT_START AutoPowerOn+ 0; LOAD_AUTONOMY AutoLoadAutonomy+ true; CHECK_FOR_UPDATES CheckForUpdates true;"
            + " MENU_BAR MenuBarOn true; ROUTES_BY_NAME RouteSorting false; ECHO_COMMANDS EchoSentCommandsWhenSimulating false;"
            + " EDITOR_GRID EditorGrid true; EDIT_OPENS_AUTONOMY LastEditorWasAutonomy false; CROP_ICON CropLocIcon false;"
            + " LOC_MAPPING_PAGES LocMappingPages+ 10; CENTRAL_STATION_IP initIP+ \"\"; LAYOUT_FOLDER LayoutOverridePath+ \"\";"
            + " LAST_LOCAL_LAYOUT LastLocalLayoutFolder+ \"\"; RECENT_LAYOUTS RecentLayoutFolders+ \"\";"
            + " LAST_USED_FOLDER LastUsedFolder (working folder); LAST_USED_ICON_FOLDER LastUsedIconFolder (working folder);"
            + " PAGE_TITLES LayoutTitlesPref \"\"; DIAGRAM_SQUARE_SIZE MainDiagramSquareSize 30;"
            + " EDITOR_DIRECTIONS autonomyEditorDirections 1;"
            + " EDITOR_LENGTHS autonomyEditorLengths false; EDITOR_UNMEASURED autonomyEditorUnmeasured false;"
            + " EDITOR_TRAINS autonomyEditorTrains true; EDITOR_IGNORED autonomyEditorIgnoredSquares true;"
            + " EDITOR_CAPTIONS autonomyEditorCaptionMode 0; EDITOR_TEXT_LABELS autonomyEditorTextLabels false";
        String folder = Conversion.getFolderHash(10), working = new File(".").getAbsolutePath();
        List<String> now = new ArrayList<>();

        for (Preference each : Preference.values())
        {
            Object value = working.equals(each.fallback) ? "(working folder)"
                : each.fallback instanceof String ? "\"" + each.fallback + "\"" : each.fallback;

            now.add(each + " " + (each.key.endsWith(folder) ? each.key.replace(folder, "+") : each.key) + " " + value);
        }

        assertEquals(String.join("; ", now), agreed.replaceAll("\\s*;\\s*", "; "), "the registry's keys or defaults"
            + " changed");
    }

    /**
     * Nothing stored, each reader gives the default; stored, the stored value, a page size's titles under their own key.
     *
     * MUTATION: have `flag(Preferences)` ignore the node, or `text` drop its suffix, and this fails.
     */
    @Test
    public void testAReadGivesTheDefaultUntilAChoiceIsStored()
    {
        assertTrue(Preference.ALWAYS_ON_TOP.flag(node), "Always on Top is not on for a new user");
        assertEquals(Preference.POWER_AT_START.number(node), 0, "power is not On at start-up for a new user");
        assertEquals(Preference.KEYBOARD_LAYOUT.number(node), 0, "the keyboard is not QWERTY for a new user");
        assertEquals(Preference.PAGE_TITLES.text(node, "_3"), "", "a new user has page titles");

        node.putBoolean(Preference.ALWAYS_ON_TOP.key, false);
        node.put(Preference.PAGE_TITLES.key + "_3", "a<<delimiter>>b");

        assertFalse(Preference.ALWAYS_ON_TOP.flag(node), "the stored choice was not read");
        assertEquals(Preference.PAGE_TITLES.text(node, "_3"), "a<<delimiter>>b", "the titles stored were not read");
        assertEquals(Preference.PAGE_TITLES.text(node, "_4"), "", "another page size read the titles of size 3");
    }

    /**
     * A keyboard layout stored as text, as every version before 3.1.3 stored it, reads as the same layout.
     *
     * MUTATION: make `KEYBOARD_LAYOUT` a String entry holding the layout's name, as `KEYBOARD_TYPES` spells it, and the
     * stored "2" no longer reads as AZERTY.
     */
    @Test
    public void testAnOldStoredKeyboardLayoutStillLoads()
    {
        node.put(Preference.KEYBOARD_LAYOUT.key, Integer.toString(2));

        assertEquals(Preference.KEYBOARD_LAYOUT.number(node), 2, "a keyboard layout stored as text by 3.1.2 is lost");

        node.putInt(Preference.KEYBOARD_LAYOUT.key, 1);

        assertEquals(Preference.KEYBOARD_LAYOUT.number(node), 1, "a keyboard layout stored as a number is lost");
    }
}
