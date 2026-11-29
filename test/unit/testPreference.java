package unit;

import java.util.HashSet;
import java.util.Set;
import java.util.prefs.Preferences;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.Preference;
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
