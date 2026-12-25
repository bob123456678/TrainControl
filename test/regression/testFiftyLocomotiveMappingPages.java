package regression;

import java.util.prefs.Preferences;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveKeyboardPages;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.SandboxedWindow;
import support.TestStation;

/**
 * The locomotive mapping pages stop at fifty, in the method as well as in the menu (FR-033, MT-383):
 * `canAddLocMappingPage` is what the menu grays itself on, and `addLocMappingPage` refuses again on its own account.
 * NOT asserted: that loading cannot exceed fifty, since `setViewListener` grows the count past the ceiling on purpose.
 * The window is built through `LayoutSandbox` (OB-111), so Adam's own railway is never opened.
 *
 * @author Adam
 */
public class testFiftyLocomotiveMappingPages
{
    private static final SandboxedWindow WINDOW = new SandboxedWindow();
    private static TrainControlUI ui;

    private static int pagesWere;

    /** What the user-wide store said before this class ran, or null when it said nothing. */
    private static String storedWas;

    /** Builds the window on a throwaway layout. */
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the mapping pages live on a window");

        WINDOW.hold(LayoutSandbox.open());

        ui = WINDOW.openWindow(TestStation.simulated());

        pagesWere = ui.getNumLocMappings();

        // AND WHAT THE STORE SAYS, because the passing path is not the only path: under the mutation this class
        // documents, `addLocMappingPage` succeeds and writes 51 to the store before the assertion can object.
        storedWas = TrainControlUI.getPrefs().get(Preference.LOC_MAPPING_PAGES.key, null);
    }

    /**
     * Puts the page count back, and the layout preference with it: the pages are a PREFERENCE, so leaving fifty behind
     * would change what Adam's window opens with.
     */
    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (ui == null) return;

            MainWindow.setPageCount(ui, pagesWere);

            // AND THE STORE GOES BACK TO WHAT IT SAID, whether or not this class changed it: `alwaysRun`, so a
            // failed or mutated run undoes it too.
            Preferences store = TrainControlUI.getPrefs();

            if (storedWas == null) store.remove(Preference.LOC_MAPPING_PAGES.key);
            else store.put(Preference.LOC_MAPPING_PAGES.key, storedWas);
        }
        finally
        {
            WINDOW.close();
        }
    }

    /**
     * The ceiling is refused by the menu's own question and by the method behind it.
     *
     * MUTATION: delete the `canAddLocMappingPage()` guard from `LocomotiveKeyboardPages.addLocMappingPage` and the second
     * claim fails while the first still passes, which is the whole reason both are here.
     */
    @Test(timeOut = 120000)
    public void testTheFiftiethPageIsTheLast() throws Exception
    {
        final int ceiling = LocomotiveKeyboardPages.MAX_LOC_MAPPINGS;

        // SET, NOT FILLED: `addLocMappingPage` writes the page count into the user-wide Java Preferences on every
        // successful add, and setting the count touches no preference.
        MainWindow.setPageCount(ui, ceiling);

        assertEquals(ui.getNumLocMappings(), ceiling,
            "the page count could not be set to the ceiling, so nothing below is being asked at it");

        // THE AFFORDANCE: what the menu grays itself on.
        assertFalse(ui.canAddLocMappingPage(),
            "at " + ceiling + " pages the window still says another may be added, so the menu item"
            + " that asks this stays live at the ceiling (FR-033)");

        // AND THE GUARD, a separate rule and not the menu's manners, called directly: it says why, which a guard that
        // returns quietly would not, and the count does not move.  On a thread of its own, so that a refusal that
        // never returns is seen rather than waited for.
        final Thread refusing = new Thread(() -> ui.locMappingPages().addLocMappingPage(ui));

        refusing.setDaemon(true);

        try (Answering answering = Answering.start(message -> null))
        {
            refusing.start();

            assertTrue(Components.waitFor(() -> answering.asked().contains(I18n.f("page.ui.errorTooManyPages", ceiling)), 12000),
                "at the ceiling, addLocMappingPage neither added a page nor said anything - no dialog"
                + " appeared within twelve seconds. A guard that refuses in silence leaves the operator"
                + " pressing an item that does nothing.  Said: " + answering.asked());

            refusing.join(12000);
        }

        assertFalse(refusing.isAlive(), "the refusal did not return after its dialog was closed");

        assertEquals(ui.getNumLocMappings(), ceiling,
            "addLocMappingPage added a " + (ceiling + 1) + "th page when called directly. The menu"
            + " greys itself on canAddLocMappingPage, but that is one caller's manners - the method is"
            + " public and refuses on its own account, which is the half of FR-033 a test of the"
            + " greying alone would miss.");
    }
}
