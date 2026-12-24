package ui;

import org.traincontrol.util.Preference;
import java.awt.Component;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetContext;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadPoolExecutor;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveSelector;
import org.traincontrol.gui.locomotive.LocomotiveSelectorItem;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Keys;
import support.Mouse;
import support.OwnClipboard;
import support.Reflect;

/**
 * The locomotive keyboard's pages as the operator works them: deleting a page from the page menu, jumping to a
 * locomotive with Quick Find, mapping the unassigned locomotives, and dragging a locomotive from one key to another.
 *
 * Every claim starts from six empty pages with no names; the page count is a preference, so the class puts Adam's
 * value back and never saves the window's state.  A real pointer drag hands the drag to the operating system, so a
 * drag is made the way Swing makes it, against the real handler and each component's own drop target.
 *
 * @author Adam
 */
public class testTheKeyboardPages
{
    private static final String ONE = "KP one";
    private static final String MORE = "KP one more";
    private static final String GHOST = "KP ghost";
    private static final String ALIKE = "BR 218 47 ";

    private static final String[] NAMES = {ONE, MORE, GHOST};

    private static final int PAGES = 6;

    private static final long WAIT = 8000;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static Integer pagesPrefWas;

    private static MarklinLocomotive one;
    private static MarklinLocomotive more;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the keyboard is on a window");

        OwnClipboard.take();

        sandbox = support.LayoutSandbox.open();

        int stored = TrainControlUI.getPrefs().getInt(Preference.LOC_MAPPING_PAGES.key, -1);

        pagesPrefWas = stored < 0 ? null : stored;

        model = support.TestStation.simulatedWithWindowInDebug();

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "the model has no window");

        Components.settle();

        for (String name : NAMES)
        {
            if (model.getLocByName(name) != null) model.deleteLoc(name);
        }

        one = model.newMFXLocomotive(ONE, 3411);
        more = model.newMFXLocomotive(MORE, 3412);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (pagesPrefWas == null) TrainControlUI.getPrefs().remove(Preference.LOC_MAPPING_PAGES.key);
            else TrainControlUI.getPrefs().putInt(Preference.LOC_MAPPING_PAGES.key, pagesPrefWas);

            if (model != null)
            {
                for (String name : NAMES)
                {
                    if (model.getLocByName(name) != null) model.deleteLoc(name);
                }
            }

            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() ->
                {
                    Reflect.call(TrainControlUI.class, closing, "stopDrivingTrainsFromTheWholeWindow");
                    closing.dispose();
                });
            }

            if (model != null) model.stop();
        }
        finally
        {
            if (sandbox != null) sandbox.close();

            OwnClipboard.giveBack();
        }
    }

    /** Six pages, none named, nothing on any key, page 1 showing with its Q key chosen. */
    @BeforeMethod
    public void lay() throws Exception
    {
        closeStrayDialogs();

        Components.onTheEventThread(() ->
        {
            for (Map<JButton, Locomotive> page : pages()) page.clear();

            ((Map<?, ?>) field("pageNames")).clear();

            return null;
        });

        pagesTo(PAGES);

        Components.onTheEventThread(() ->
        {
            for (Map<JButton, Locomotive> page : pages()) page.clear();

            ((Map<?, ?>) field("pageNames")).clear();

            // A window just opened has searched for nothing yet
            setField("lastSearch", "");
            ((Set<?>) field("lastResults")).clear();

            call("retitlePages");

            return null;
        });

        turnTo(1);

        Keys.press(keyboard(), KeyEvent.VK_Q);

        assertTrue(Components.waitFor(() -> field0("currentButton") == key(KeyEvent.VK_Q), WAIT),
            "precondition: Q did not choose its key");
        assertEquals(ui.getNumLocMappings(), PAGES, "precondition: there are not six pages");
    }

    // Deleting a page

    /**
     * Delete Page, from the page menu, takes away an empty page: the pages after it move up with their trains and
     * their names, the page number that was deleted now shows what followed it, and the new count is what is stored.
     *
     * MUTATION: take `renumber(going, count)` out of `LocomotiveKeyboardPages.deleteCurrentLocMappingPage`, which moves
     * the names up, and the names stay on the wrong pages.
     */
    @Test
    public void testDeletingAnEmptyPageMovesTheLaterOnesUp() throws Exception
    {
        nameThePage(3, "Shed");
        nameThePage(4, "Yard");
        nameThePage(6, "Depot");

        put(4, KeyEvent.VK_A, one);
        put(6, KeyEvent.VK_S, more);

        turnTo(3);

        deleteThroughTheMenu(3);

        assertEquals(ui.getNumLocMappings(), PAGES - 1, "the page count did not fall by one");
        assertEquals((int) Components.onTheEventThread(tabs()::getTabCount), PAGES - 1, "the page tabs did not fall by one");
        assertEquals(ui.getLocMappingNumber(), 3, "the page showing is not the one that took the deleted page's place");

        assertTrue(titleOfPage(3).contains("Yard"), "page 3 is not the old page 4, Yard; it reads " + titleOfPage(3));
        assertTrue(titleOfPage(5).contains("Depot"), "page 5 is not the old page 6, Depot; it reads " + titleOfPage(5));

        for (int page = 1; page <= PAGES - 1; page++)
        {
            assertFalse(titleOfPage(page).contains("Shed"), "the deleted page's name is still on page " + page);
        }

        assertEquals(titleOfPage(1), I18n.f("page.ui.pageNo", 1), "an unnamed page is not worded as Page 1");
        assertEquals(titleOfPage(4), I18n.f("page.ui.pageNo", 4), "page 4, now unnamed, is not worded as Page 4");

        assertSame(onKey(3, KeyEvent.VK_A), one, "the train that was on page 4 did not move up to page 3");
        assertSame(onKey(5, KeyEvent.VK_S), more, "the train that was on page 6 did not move up to page 5");

        assertEquals(TrainControlUI.getPrefs().getInt(Preference.LOC_MAPPING_PAGES.key, -1), PAGES - 1,
            "the new page count is not what the next start would open with");
    }

    /**
     * A copied locomotive moves from the page it was copied on when an earlier page was deleted (OB-646): the key of
     * the page now numbered as that one was keeps its train.  Copied on the last page, the keys' menus still open.
     *
     * MUTATION: in `TrainControlUI.movePage`, take out the line on `copyTargetPage`.
     */
    @Test
    public void testACopiedLocomotiveMovesFromItsOwnPageAfterADeletion() throws Exception
    {
        put(4, KeyEvent.VK_D, one);
        put(5, KeyEvent.VK_D, more);

        copyTheKey(4, KeyEvent.VK_D);
        turnTo(2);
        deleteThroughTheMenu(2);

        turnTo(1);
        choose(KeyEvent.VK_W);
        Keys.press(keyboard(), KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK);
        Components.settle();

        assertSame(onKey(1, KeyEvent.VK_W), one, "Move did not put the copied train on the key");
        assertNull(onKey(3, KeyEvent.VK_D), "the copied train is still on the page it was moved from");
        assertSame(onKey(4, KeyEvent.VK_D), more, "Move took the train off another page");

        copyTheKey(1, KeyEvent.VK_W);
        put(5, KeyEvent.VK_E, one);
        copyTheKey(5, KeyEvent.VK_E);
        turnTo(2);
        deleteThroughTheMenu(2);

        assertTrue(Mouse.rightClick(key(KeyEvent.VK_W), 3000) != null, "with a train copied on the last page, a key's menu"
            + " does not open after a deletion");
        Mouse.closeMenus();
    }

    /**
     * Copied mappings are pasted from the page they were copied on when an earlier page was deleted, and the question
     * names that page (OB-646).  The deleted page's own mappings are let go; a locomotive copied there is still pasted.
     *
     * MUTATION: in `LocomotiveKeyboardPages.renumber`, take out the line on `pageToCopy`; in
     * `TrainControlUI.removePage`, call `clearCopyTarget()` where the page is the copied locomotive's.
     */
    @Test
    public void testCopiedMappingsFollowTheirPageAndGoWithIt() throws Exception
    {
        put(PAGES, KeyEvent.VK_A, one);

        turnTo(PAGES);
        chooseMenu(I18n.t("page.ui.menuCopyMappings"));
        turnTo(3);
        deleteThroughTheMenu(3);
        turnTo(2);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            chooseMenu(I18n.t("page.ui.menuPasteMappings"));

            assertTrue(answering.awaitAsked(1, WAIT), "Paste Mappings asked nothing");
            assertEquals(answering.asked().get(0), I18n.f("page.ui.confirmReplaceMappings", I18n.f("page.ui.pageNo", 2),
                I18n.f("page.ui.pageNo", PAGES - 1)), "the question does not name the page copied");
            Components.settle();
        }

        assertSame(onKey(2, KeyEvent.VK_A), one, "Paste Mappings did not paste the page copied");

        put(3, KeyEvent.VK_D, more);
        copyTheKey(3, KeyEvent.VK_D);
        chooseMenu(I18n.t("page.ui.menuCopyMappings"));
        put(3, KeyEvent.VK_D, null);
        deleteThroughTheMenu(3);

        assertFalse(ui.locMappingPages().pageCopied(), "the deleted page's mappings can still be pasted");

        turnTo(1);
        choose(KeyEvent.VK_W);
        Keys.press(keyboard(), KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
        Components.settle();

        assertSame(onKey(1, KeyEvent.VK_W), more, "a locomotive copied on the deleted page is not pasted");
    }

    /**
     * Control+X again on the key it emptied, as a held key repeats it, keeps the locomotive cut for Control+V (OB-639);
     * so do Control+C and Delete on an empty key (OB-702).  Each lets go of a locomotive copied, still on its key.
     *
     * MUTATION: in `TrainControlUI`'s key row "cut the button", "copy the button" or "clear the button", take out the
     * `wouldLoseTheCut` question; in it, leave out the test on the swap target, and the copied one is kept.
     */
    @Test
    public void testARepeatedCutKeepsTheLocomotiveCut() throws Exception
    {
        put(2, KeyEvent.VK_D, one);
        turnTo(2);
        choose(KeyEvent.VK_D);

        int[][] onTheEmptyKey = {{KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK}, {KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK},
            {KeyEvent.VK_DELETE, 0}};
        StringBuilder lost = new StringBuilder(), kept = new StringBuilder();

        for (int[] again : onTheEmptyKey)
        {
            put(2, KeyEvent.VK_D, one);
            Keys.press(keyboard(), KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK);
            Components.settle();
            assertNull(onKey(2, KeyEvent.VK_D), "precondition: Control+X left the locomotive on its key");

            Keys.press(keyboard(), again[0], again[1]);
            Keys.press(keyboard(), KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
            Components.settle();
            if (onKey(2, KeyEvent.VK_D) != one) lost.append(' ').append(KeyEvent.getKeyText(again[0]));

            put(2, KeyEvent.VK_D, one);
            copyTheKey(2, KeyEvent.VK_D);
            choose(KeyEvent.VK_E);
            Keys.press(keyboard(), again[0], again[1]);
            if (ui.hasCopyTarget()) kept.append(' ').append(KeyEvent.getKeyText(again[0]));
            choose(KeyEvent.VK_D);
        }

        assertEquals(lost.toString(), "", "the cut locomotive did not come back after these on the empty key");
        assertEquals(kept.toString(), "", "a copied locomotive is still held after these on an empty key");
    }

    /**
     * The chosen key keeps its page when an earlier one is deleted: the row over the name has the page's new number, and
     * the key is marked there (OB-646).  A key chosen on the last page, deleted, is chosen on the page shown in its place.
     *
     * MUTATION: in `TrainControlUI.movePage`, take out the line on `currentButtonlocMappingNumber`, and the row names a
     * page that is not there; in `removePage`, take out `redisplayCurrentKey()`, and the last page's key shows no train.
     */
    @Test
    public void testTheChosenKeyKeepsItsPageAfterADeletion() throws Exception
    {
        put(PAGES, KeyEvent.VK_A, one);

        turnTo(PAGES);
        choose(KeyEvent.VK_A);
        assertTrue(Components.waitFor(() -> pageOverTheName() == PAGES, WAIT), "precondition: the row over the name says"
            + " page " + pageOverTheName());

        turnTo(3);
        deleteThroughTheMenu(3);

        assertTrue(Components.waitFor(() -> pageOverTheName() == PAGES - 1, WAIT), "the row over the name says page "
            + pageOverTheName() + " of " + ui.getNumLocMappings());
        assertSame(ui.getActiveLoc(), one, "the deletion changed the locomotive driven");
        assertTrue(Components.onTheEventThread(key(KeyEvent.VK_A)::isEnabled), "the key is marked on another page");

        turnTo(PAGES - 1);
        assertTrue(Components.waitFor(() -> !Components.onTheEventThread(key(KeyEvent.VK_A)::isEnabled), WAIT),
            "the chosen key is not marked on its own page");

        put(PAGES - 1, KeyEvent.VK_A, null);
        put(PAGES - 2, KeyEvent.VK_A, more);
        choose(KeyEvent.VK_A);
        Components.settle();
        deleteThroughTheMenu(PAGES - 1);

        assertTrue(Components.waitFor(() -> pageOverTheName() == PAGES - 2 && ui.getActiveLoc() == more, WAIT), "with its"
            + " page deleted, the row over the name says page " + pageOverTheName() + " of " + ui.getNumLocMappings()
            + " and the locomotive driven is " + ui.getActiveLoc());
    }

    /**
     * Renaming a page keeps the picture on its keys while the key chosen is the same letter of another page (OB-696).
     *
     * MUTATION: in `TrainControlUI.repaintIcon`, leave out the first line, and S loses its picture.
     */
    @Test
    public void testRenamingAPageKeepsThePictureOnTheChosenLetter() throws Exception
    {
        File picture = pictureFile();
        try
        {
            more.setImageURL(picture.toURI().toString());
            put(1, KeyEvent.VK_S, one);
            put(2, KeyEvent.VK_S, more);

            choose(KeyEvent.VK_S);
            assertTrue(Components.waitFor(() -> ui.getActiveLoc() == one, WAIT), "precondition: S drives nothing");
            turnTo(2);
            assertTrue(Components.waitFor(() -> key(KeyEvent.VK_S).getIcon() != null, WAIT),
                "precondition: S shows no picture");

            try (Answering answering = Answering.start(message -> Answering.type("Shed")))
            {
                chooseMenu(I18n.f("page.ui.menuRenamePage", 2));
                assertTrue(answering.awaitAsked(1, WAIT), "Rename Page asked nothing");
            }
            assertTrue(Components.waitFor(() -> "Shed".equals(titleOfPage(2)), WAIT), "precondition: not renamed");
            Components.waitForTheLocRender(ui);
            Components.settle();

            assertNotNull(Components.onTheEventThread(key(KeyEvent.VK_S)::getIcon), "the rename took S's picture away");
        }
        finally
        {
            more.setImageURL(null);
            picture.delete();
        }
    }

    private static File pictureFile() throws Exception
    {
        File picture = File.createTempFile("tc-key", ".png");
        ImageIO.write(new BufferedImage(120, 50, BufferedImage.TYPE_INT_ARGB), "png", picture);
        return picture;
    }

    /**
     * A picture that a sync changed shows on every key once the sync ends, not on the chosen key alone (OB-724).
     *
     * MUTATION: in `TrainControlUI.repaintMappings`, leave the picture out of what was drawn.
     */
    @Test
    public void testASyncedPictureShowsOnEveryKey() throws Exception
    {
        File picture = pictureFile();
        try
        {
            put(1, KeyEvent.VK_S, one);
            put(1, KeyEvent.VK_D, more);
            choose(KeyEvent.VK_S);
            Components.waitForTheLocRender(ui);
            Components.settle();
            assertNull(Components.onTheEventThread(key(KeyEvent.VK_D)::getIcon), "precondition: D shows a picture");

            // What the station's answer does to a locomotive held, then how Sync ends
            more.setImageURL(picture.toURI().toString());
            ui.doSync(null);
            assertTrue(Components.waitFor(() -> key(KeyEvent.VK_D).getIcon() != null, WAIT), "D keeps the old picture");
        }
        finally
        {
            more.setImageURL(null);
            picture.delete();
        }
    }

    /**
     * A picture that could not be read is asked for again when Sync is pressed, on a key that is not the chosen one, and
     * not at the usual repaints (OB-732).
     *
     * MUTATION: in `TrainControlUI.holdingTheSync`, leave out the line on `drawnOnKey`, and D stays without its picture;
     * in `repaintMappings`, forget the keys without a picture, and each repaint asks again.
     */
    @Test
    public void testAPictureNotReadIsAskedForAgainAtTheNextSync() throws Exception
    {
        ThreadPoolExecutor loader = (ThreadPoolExecutor) field("ImageLoader");
        File picture = pictureFile();
        byte[] readable = java.nio.file.Files.readAllBytes(picture.toPath());
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.syncFailedCloseButton"))))
        {
            assertTrue(picture.delete(), "precondition: the picture can still be read");
            more.setImageURL(picture.toURI().toString());
            long before = loader.getCompletedTaskCount();
            put(1, KeyEvent.VK_S, one);
            put(1, KeyEvent.VK_D, more);
            choose(KeyEvent.VK_S);
            assertTrue(Components.waitFor(() -> loader.getCompletedTaskCount() > before, WAIT), "precondition: D asked for no"
                + " picture");
            Components.waitForTheLocRender(ui);
            Components.settle();

            long asked = loader.getTaskCount();
            for (int i = 0; i < 5; i++)
            {
                ui.repaintMappings();
                Components.settle();
            }
            assertEquals(loader.getTaskCount(), asked, "pictures asked for after five usual repaints");
            assertNull(Components.onTheEventThread(key(KeyEvent.VK_D)::getIcon), "precondition: D shows a picture");

            java.nio.file.Files.write(picture.toPath(), readable);
            SwingUtilities.invokeLater(() -> ui.doSync(ui));
            assertTrue(answering.awaitAsked(1, 30000), "precondition: the Sync never ended");
            assertTrue(Components.waitFor(() -> key(KeyEvent.VK_D).getIcon() != null, WAIT), "D is still without its picture");
        }
        finally
        {
            more.setImageURL(null);
            picture.delete();
        }
    }

    /**
     * Two locomotives whose names begin alike, on the same letter of two pages: turning the page shows the second one's
     * picture, here none, not the first one's (OB-707).
     *
     * MUTATION: in `TrainControlUI.repaintMappings`, compare the name alone.
     */
    @Test
    public void testLocomotivesNamedAlikeKeepTheirOwnPictures() throws Exception
    {
        File picture = pictureFile();
        try
        {
            MarklinLocomotive pictured = model.newMFXLocomotive(ALIKE + "473", 3414);
            pictured.setImageURL(picture.toURI().toString());
            put(1, KeyEvent.VK_S, pictured);
            put(2, KeyEvent.VK_S, model.newMFXLocomotive(ALIKE + "476", 3415));

            turnTo(2);
            turnTo(1);
            assertTrue(Components.waitFor(() -> key(KeyEvent.VK_S).getIcon() != null, WAIT),
                "S does not show the picture of page 1's locomotive");
            turnTo(2);
            assertTrue(Components.waitFor(() -> key(KeyEvent.VK_S).getIcon() == null, WAIT),
                "S shows the picture of page 1's locomotive");
        }
        finally
        {
            model.deleteLoc(ALIKE + "473");
            model.deleteLoc(ALIKE + "476");
            picture.delete();
        }
    }

    /**
     * With another locomotive put on the copied one's key since, Move leaves it there, and Swap exchanges it, the one the
     * menu names, so neither leaves the keyboard (OB-697).
     *
     * MUTATION: in `TrainControlUI.doPaste`, `copyTargetPage > 0` for the test on the swap target, and Move empties D;
     * leave out `copyTarget = getSwapTarget()`, and Swap loses D's; in the key's menu, name `getCopyTarget()` on Swap.
     */
    @Test
    public void testALocomotivePutOnTheCopiedOnesKeyStaysOnTheKeyboard() throws Exception
    {
        MarklinLocomotive third = model.newMFXLocomotive(GHOST, 3413);
        try
        {
            put(1, KeyEvent.VK_D, one);
            copyTheKey(1, KeyEvent.VK_D);
            assignFromTheList(MORE);
            assertSame(onKey(1, KeyEvent.VK_D), more, "precondition: the list put nothing on D");
            assertTrue(ui.hasCopyTarget(), "precondition: nothing is copied any more");

            choose(KeyEvent.VK_W);
            Keys.press(keyboard(), KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK);
            Components.settle();
            assertSame(onKey(1, KeyEvent.VK_W), one, "Move did not put the copied locomotive on W");
            assertSame(onKey(1, KeyEvent.VK_D), more, "Move took D's locomotive off its key");

            copyTheKey(1, KeyEvent.VK_W);
            assignFromTheList(GHOST);
            choose(KeyEvent.VK_D);
            Components.select(key(KeyEvent.VK_D));
            JPopupMenu menu = Mouse.rightClick(key(KeyEvent.VK_D), 3000);
            assertNotNull(menu, "the right-click opened no menu");
            assertNotNull(Components.withText(menu, I18n.f("loc.ui.menuSwapLocomotive", GHOST)),
                "the menu does not name the locomotive Swap brings");
            Mouse.closeMenus();

            Keys.press(keyboard(), KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
            Components.settle();
            assertSame(onKey(1, KeyEvent.VK_D), third, "Swap did not bring what is on W now");
            assertSame(onKey(1, KeyEvent.VK_W), more, "Swap did not put D's locomotive on W");
        }
        finally
        {
            model.deleteLoc(GHOST);
        }
    }

    /**
     * A key's menu left open closes when a shortcut acts, so its Paste or Swap cannot empty the key of what is no longer
     * copied, nor paste on the page turned to (OB-706).
     *
     * MUTATION: in `KeyShortcuts.Row.run`, leave out `closeOpenMenu()`, and W's locomotive leaves the keyboard.
     */
    @Test
    public void testAKeysMenuClosesWhenAShortcutActs() throws Exception
    {
        int[][] shortcuts = {{KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK}, {KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK},
            {KeyEvent.VK_PERIOD, 0}};
        StringBuilder lost = new StringBuilder();

        for (int[] shortcut : shortcuts)
        {
            put(1, KeyEvent.VK_D, one);
            put(1, KeyEvent.VK_W, more);
            put(2, KeyEvent.VK_W, more);
            copyTheKey(1, KeyEvent.VK_D);

            Components.select(key(KeyEvent.VK_W));
            JPopupMenu menu = Mouse.rightClick(key(KeyEvent.VK_W), 3000);
            assertNotNull(menu, "the right-click opened no menu");
            AbstractButton item = Components.withText(menu, I18n.f(shortcut[0] == KeyEvent.VK_X
                ? "loc.ui.menuSwapLocomotive" : "loc.ui.menuPasteLocomotiveNamed", ONE));
            assertNotNull(item, "precondition: the menu does not offer the copied locomotive");

            Keys.press(keyboard(), shortcut[0], shortcut[1]);
            if (Components.onTheEventThread(menu::isShowing)) Mouse.choose((JMenuItem) item);
            Components.settle();
            if (onKey(1, KeyEvent.VK_W) != more || onKey(2, KeyEvent.VK_W) != more)
                lost.append(' ').append(KeyEvent.getKeyText(shortcut[0]));
        }

        assertEquals(lost.toString(), "", "W lost its locomotive to the menu left open after these");
    }

    /**
     * A cut locomotive can still be pasted after another one is deleted from the database; the deleted one is forgotten
     * (OB-710).
     *
     * MUTATION: in `TrainControlUI.forgetDeletedLocomotive`, leave out the line on `copyTarget`, and the deleted one can
     * be pasted; leave out its test, and the other one is lost.
     */
    @Test
    public void testDeletingALocomotiveForgetsOnlyThatOne() throws Exception
    {
        put(1, KeyEvent.VK_D, one);
        cutThenDeleteTheGhost(KeyEvent.VK_D);
        choose(KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_V, InputEvent.CTRL_DOWN_MASK);
        Components.settle();
        assertSame(onKey(1, KeyEvent.VK_D), one, "the cut locomotive was forgotten when another one was deleted");

        cutThenDeleteTheGhost(KeyEvent.VK_S);
        assertFalse(ui.hasCopyTarget(), "the deleted locomotive can still be pasted");
    }

    /** With GHOST on keys S and W: cuts the key's locomotive, then deletes GHOST with Control+Delete on W. */
    private static void cutThenDeleteTheGhost(int cut) throws Exception
    {
        MarklinLocomotive ghost = model.newMFXLocomotive(GHOST, 3413);
        put(1, KeyEvent.VK_S, ghost);
        put(1, KeyEvent.VK_W, ghost);
        choose(cut);
        Keys.press(keyboard(), KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK);
        assertTrue(Components.waitFor(ui::hasCopyTarget, WAIT), "precondition: Control+X cut nothing");
        choose(KeyEvent.VK_W);

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Keys.press(keyboard(), KeyEvent.VK_DELETE, InputEvent.CTRL_DOWN_MASK);
            assertTrue(answering.awaitAsked(1, WAIT), "Control+Delete asked nothing");
            assertTrue(Components.waitFor(() -> model.getLocByName(GHOST) == null, WAIT), "precondition: not deleted");
        }
        Components.settle();
    }

    /** Opens the locomotive list with Control+A and clicks a locomotive in it, for the chosen key. */
    private static void assignFromTheList(String name) throws Exception
    {
        LocomotiveSelector list = ui.getLocSelector();
        list.refreshLocSelectorList();
        Components.settle();
        Keys.press(keyboard(), KeyEvent.VK_A, InputEvent.CTRL_DOWN_MASK);
        assertTrue(Components.waitFor(list::isShowing, WAIT), "Control+A opened no list");
        Components.settle();

        Mouse.click(Components.inside(list, LocomotiveSelectorItem.class, each -> name.equals(each.getText())));
        Components.settle();
        Components.onTheEventThread(() ->
        {
            list.setVisible(false);
            return null;
        });
        Components.settle();
    }

    /**
     * Control+S asks what the menu's Swap asks: after a cut, over a key with a locomotive, it does nothing and the cut
     * one stays cut (OB-698).  An empty key has nothing to give back, and still takes the locomotive as Move does.
     *
     * MUTATION: in the row "swap with the button", ask `hasCopyTarget()` alone, and W's locomotive leaves the keyboard;
     * leave out the test on the empty key, and E stays empty.
     */
    @Test
    public void testSwapAfterACutLeavesTheOtherLocomotive() throws Exception
    {
        put(1, KeyEvent.VK_D, one);
        put(1, KeyEvent.VK_W, more);
        choose(KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_X, InputEvent.CTRL_DOWN_MASK);
        assertTrue(Components.waitFor(ui::hasCopyTarget, WAIT), "precondition: Control+X cut nothing");

        choose(KeyEvent.VK_W);
        Keys.press(keyboard(), KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
        Components.settle();
        assertSame(onKey(1, KeyEvent.VK_W), more, "Control+S took W's locomotive off the keyboard");
        assertTrue(ui.hasCopyTarget(), "Control+S let go of the cut locomotive");

        choose(KeyEvent.VK_E);
        Keys.press(keyboard(), KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
        Components.settle();
        assertSame(onKey(1, KeyEvent.VK_E), one, "Control+S on an empty key did not put the cut locomotive down");

        copyTheKey(1, KeyEvent.VK_E);
        choose(KeyEvent.VK_D);
        Keys.press(keyboard(), KeyEvent.VK_S, InputEvent.CTRL_DOWN_MASK);
        Components.settle();
        assertSame(onKey(1, KeyEvent.VK_D), one, "Control+S on an empty key did not bring the copied locomotive");
        assertNull(onKey(1, KeyEvent.VK_E), "the copied locomotive is still on E too");
    }

    /** The page in the row over the locomotive's name. */
    private static int pageOverTheName()
    {
        return Components.onTheEventThread(() -> ((org.traincontrol.gui.locomotive.CurrentKeyRow) field0("currentKeyRow"))
            .getContent().getPage());
    }

    /** Turns to the page, chooses the key and presses Control+C. */
    private static void copyTheKey(int page, int code) throws Exception
    {
        turnTo(page);
        choose(code);
        Components.settle();
        Keys.press(keyboard(), KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK);
        assertTrue(Components.waitFor(ui::hasCopyTarget, WAIT), "precondition: Control+C copied nothing");
    }

    /**
     * Deleting the last page leaves the others as they were, shows the page that is last now, and Next is grayed on it.
     *
     * MUTATION: `this.locMapping.remove(0)` in place of `remove(last - 1)` in `TrainControlUI.removePage`, and the
     * trains move up a page.
     */
    @Test
    public void testDeletingTheLastPageLeavesTheOthersAlone() throws Exception
    {
        put(1, KeyEvent.VK_E, more);
        put(5, KeyEvent.VK_W, one);

        turnTo(PAGES);

        deleteThroughTheMenu(PAGES);

        assertEquals(ui.getNumLocMappings(), PAGES - 1, "the page count did not fall by one");
        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == PAGES - 1, WAIT),
            "the window is not on the page that is last now");
        assertEquals((int) Components.onTheEventThread(tabs()::getSelectedIndex), PAGES - 2, "the tab shown is not the last");
        assertFalse(Components.onTheEventThread(((JButton) field("NextLocMapping"))::isEnabled),
            "Next is still lit on the last page");

        assertSame(onKey(1, KeyEvent.VK_E), more, "the train on page 1 is not where it was");
        assertSame(onKey(5, KeyEvent.VK_W), one, "the train on page 5 is not where it was");
    }

    /**
     * A page with a locomotive on it cannot be deleted: its menu item is grayed, and the method itself says why and
     * changes nothing, the locomotive still on its key.
     *
     * MUTATION: answer true at once in `LocomotiveKeyboardPages.isEmpty`, and the item is lit and the page goes.
     */
    @Test
    public void testAPageWithATrainCannotBeDeleted() throws Exception
    {
        put(2, KeyEvent.VK_D, one);

        turnTo(2);

        AbstractButton item = pageMenuItem(I18n.f("page.ui.menuDeletePage", 2));

        assertFalse(Components.onTheEventThread(item::isEnabled), "Delete Page is lit over a page with a train on it");

        Mouse.closeMenus();

        String said = askedByDeleting();

        assertEquals(said, I18n.t("page.ui.errorPageNotEmpty"), "deleting a page with a train did not say why not");
        assertEquals(ui.getNumLocMappings(), PAGES, "the page with a train was deleted");
        assertSame(onKey(2, KeyEvent.VK_D), one, "the train left its key");
    }

    /**
     * There are always at least two pages: at two, an empty page's Delete item is grayed, and the method says so and
     * changes nothing.
     *
     * MUTATION: delete the `numLocMappings <= MIN_LOC_MAPPINGS` test from `canDeleteCurrentPage`, and the last page
     * goes.
     */
    @Test
    public void testTwoPagesStay() throws Exception
    {
        pagesTo(2);

        turnTo(2);

        AbstractButton item = pageMenuItem(I18n.f("page.ui.menuDeletePage", 2));

        assertFalse(Components.onTheEventThread(item::isEnabled), "Delete Page is lit with only two pages");

        Mouse.closeMenus();

        assertEquals(askedByDeleting(), I18n.f("page.ui.errorNeedAtLeast", 2), "the refusal does not say why");
        assertEquals(ui.getNumLocMappings(), 2, "a page was deleted below two");
    }

    /**
     * The locomotive tab's icon wears the page showing as a blue badge from page 2 on; page 1 has the plain icon.
     *
     * MUTATION: return `icon` at once in `LocomotiveKeyboardPages.withPageBadge`, and page 3 wears no badge.
     */
    @Test
    public void testThePageShowingIsBadgedOnTheLocomotiveTab() throws Exception
    {
        turnTo(3);
        assertTrue(badgeInk() > 20, "page 3 is not badged on the locomotive tab: " + badgeInk() + " blue pixels");

        turnTo(1);
        assertEquals(badgeInk(), 0, "page 1 wears a badge on the locomotive tab");
    }

    // Quick Find

    /**
     * Quick Find, from the Locomotive menu, takes the window to the page and key where the locomotive is mapped, and
     * makes it the one driven; the name is read in any case.
     *
     * MUTATION: `if (false)` for the `locMappingNumber != e.getPage()` test in `jumpToLocomotive`, and the window stays
     * on its page.
     */
    @Test
    public void testQuickFindGoesToTheKeyThePageAndTheLocomotive() throws Exception
    {
        put(4, KeyEvent.VK_E, one);

        JMenuItem find = (JMenuItem) Components.withText(menuBar(), I18n.t("ui.main.toolbar.quickFindLoc"));

        assertNotNull(find, "the Locomotive menu has no Quick Find");

        try (Answering answering = Answering.start(message -> Answering.type("KP ONE")))
        {
            Mouse.choose(find);

            assertTrue(answering.awaitAsked(1, WAIT), "Quick Find asked nothing");
            assertEquals(answering.asked().get(0), I18n.t("loc.ui.promptEnterLocomotiveNameToJumpTo"),
                "Quick Find does not ask for a name");
        }

        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == 4, WAIT), "Quick Find did not turn to page 4");
        assertTrue(Components.waitFor(() -> field0("currentButton") == key(KeyEvent.VK_E), WAIT),
            "Quick Find did not choose the key");
        assertTrue(Components.waitFor(() -> ui.getActiveLoc() == one, WAIT), "Quick Find did not make it the one driven");
        assertEquals((int) Components.onTheEventThread(tabs()::getSelectedIndex), 3, "the page tab is not page 4");
    }

    /**
     * Asking again with nothing typed repeats the search and goes to the next key holding the locomotive, in page
     * order, round to the first again; the key it is on is never the answer unless it is the only one.  A page deleted
     * in between leaves the keys already visited visited (OB-653).
     *
     * MUTATION: delete the second `this.lastResults.clear();` in `jumpToLocomotive`, and the search stops after one
     * round; leave `lastResults` as it is in `movePage`, and it goes back to B.
     */
    @Test
    public void testAskingAgainVisitsEachKeyInTurn() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(3, KeyEvent.VK_B, one);
        put(5, KeyEvent.VK_C, one);

        turnTo(1);
        choose(KeyEvent.VK_A);

        search("kp one");

        assertVisited(3, KeyEvent.VK_B);

        search("");

        assertVisited(5, KeyEvent.VK_C);

        turnTo(2);
        deleteThroughTheMenu(2);

        search("");

        assertVisited(1, KeyEvent.VK_A);

        search("");

        assertVisited(2, KeyEvent.VK_B);
    }

    /**
     * With the locomotive on exactly two keys and the first search made from one of them, it goes to the other; and so
     * does a search from one of them once both were seen, when the round starts over.
     *
     * MUTATION: in `jumpToLocomotive`, skip the current key only while `> 1` keys are left unseen, and the last search
     * stays put.
     */
    @Test
    public void testTwoKeysTheFirstSearchGoesToTheOther() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(2, KeyEvent.VK_B, one);

        turnTo(1);
        choose(KeyEvent.VK_A);

        search("kp one");

        assertVisited(2, KeyEvent.VK_B);

        search("");

        assertVisited(1, KeyEvent.VK_A);

        search("");

        assertVisited(2, KeyEvent.VK_B);

        turnTo(1);
        choose(KeyEvent.VK_A);

        search("");

        assertVisited(2, KeyEvent.VK_B);
    }

    /**
     * The chosen key is the one on the page it was chosen on: with the locomotive on A of two pages, turning to the
     * other page without choosing a key and searching again goes to that page's A, not back to the chosen one.
     *
     * MUTATION: in `jumpToLocomotive`, take the chosen key's page from `locMappingNumber`, for `here` and in the skip
     * both, and the search goes back to A of page 1.
     */
    @Test
    public void testTheSameLetterOnAnotherPageIsTheOtherKey() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(2, KeyEvent.VK_A, one);

        turnTo(5);
        choose(KeyEvent.VK_Q);

        search("kp one");

        assertVisited(1, KeyEvent.VK_A);

        turnTo(2);

        search("");

        assertTrue(Components.waitFor(() -> (Integer) field0("currentButtonlocMappingNumber") == 2, WAIT),
            "the search went back to A of page " + field0("currentButtonlocMappingNumber") + ", not to A of page 2");

        assertVisited(2, KeyEvent.VK_A);
    }

    /**
     * Turned to by hand, the last key not yet seen counts as seen: the search goes on to the other one rather than
     * staying.
     *
     * MUTATION: in `jumpToLocomotive`, drop the lines that count the chosen key as seen, and the search stays on B.
     */
    @Test
    public void testTheKeyTurnedToByHandCountsAsSeen() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(2, KeyEvent.VK_B, one);

        turnTo(5);
        choose(KeyEvent.VK_Q);

        search("kp one");

        assertVisited(1, KeyEvent.VK_A);

        turnTo(2);
        choose(KeyEvent.VK_B);

        search("");

        assertVisited(1, KeyEvent.VK_A);
    }

    /**
     * A remap between two searches does not cut the round short: a key that no longer holds the locomotive is forgotten,
     * so every key that does is visited before the round starts again (OB-386).
     *
     * MUTATION: delete the `this.lastResults.retainAll(results);` in `jumpToLocomotive`, and page 4 is never visited.
     */
    @Test
    public void testARemapBetweenSearchesSkipsNoKey() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(2, KeyEvent.VK_B, one);

        turnTo(5);
        choose(KeyEvent.VK_Q);

        search("kp one");

        assertVisited(1, KeyEvent.VK_A);

        // Off page 1, and on pages 3 and 4
        put(1, KeyEvent.VK_A, null);
        put(3, KeyEvent.VK_C, one);
        put(4, KeyEvent.VK_D, one);

        search("");

        assertVisited(2, KeyEvent.VK_B);

        search("");

        assertVisited(3, KeyEvent.VK_C);

        search("");

        assertVisited(4, KeyEvent.VK_D);

        search("");

        assertVisited(2, KeyEvent.VK_B);
    }

    /**
     * A name that is exactly a locomotive's is answered before one that merely contains it, whatever the page order.
     *
     * MUTATION: compare with `equals("")` in the first loop of `getAllLocButtonMappingsMap`, and the earlier page wins.
     */
    @Test
    public void testAnExactNameBeatsALongerOne() throws Exception
    {
        put(1, KeyEvent.VK_A, more);
        put(3, KeyEvent.VK_B, one);

        turnTo(5);
        choose(KeyEvent.VK_Q);

        search("kp one");

        assertVisited(3, KeyEvent.VK_B);

        search("kp one");

        assertVisited(1, KeyEvent.VK_A);
    }

    /**
     * A name nobody holds goes nowhere.
     *
     * MUTATION: `contains("")` in place of `contains(s.trim().toLowerCase())` in `getAllLocButtonMappingsMap`, and
     * the search finds every key.
     */
    @Test
    public void testAMissingNameGoesNowhere() throws Exception
    {
        put(3, KeyEvent.VK_B, one);

        turnTo(5);
        choose(KeyEvent.VK_W);

        search("no such locomotive");

        assertNothingMoved(5, KeyEvent.VK_W);
    }

    /**
     * The keys Quick Find walks for a name: exact names first, then longer ones that contain it, each in page order,
     * every key once and a free key skipped; case and outer spaces do not count, and no name finds nothing.
     *
     * MUTATION: in `getAllLocButtonMappingsMap`, add a longer name's key to `out` at once instead of after the exact
     * ones, and page 1's longer name comes first.
     */
    @Test
    public void testTheKeysOfANameListExactNamesFirstThenLongerOnesInPageOrder() throws Exception
    {
        put(1, KeyEvent.VK_A, more);
        put(1, KeyEvent.VK_Q, null);
        put(2, KeyEvent.VK_B, one);
        put(3, KeyEvent.VK_C, more);
        put(4, KeyEvent.VK_D, one);

        assertEquals(keysOf("  kp ONE "), java.util.Arrays.asList("2B", "4D", "1A", "3C"), "exact names, then longer ones");
        assertEquals(keysOf("MORE "), java.util.Arrays.asList("1A", "3C"), "only longer names");
        assertEquals(keysOf("no such locomotive"), Collections.emptyList(), "a name nobody holds");
        assertEquals(keysOf(null), Collections.emptyList(), "no name");
    }

    /** `getAllLocButtonMappingsMap(name)` as page number and letter, in its order. */
    private static List<String> keysOf(String name)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> keys = new ArrayList<>();

            for (org.traincontrol.gui.locomotive.LocomotiveButtonSlot slot : Reflect.<java.util.LinkedHashSet<org.traincontrol.gui.locomotive.LocomotiveButtonSlot>>call(TrainControlUI.class, ui, "getAllLocButtonMappingsMap", name))
            {
                keys.add(slot.getPage() + slot.getButton().getText());
            }

            return keys;
        });
    }

    /**
     * Canceling Quick Find goes nowhere and forgets nothing: asking again with nothing typed still repeats the last
     * name.
     *
     * MUTATION: `if (true)` in place of `if (input != null)` in `LocomotiveActions.quickLocSearch`, and the repeat
     * after the cancel finds no last name.
     */
    @Test
    public void testCancelingQuickFindChangesNothing() throws Exception
    {
        put(1, KeyEvent.VK_A, one);
        put(2, KeyEvent.VK_B, one);

        turnTo(3);
        choose(KeyEvent.VK_Q);

        search("kp one");

        assertVisited(1, KeyEvent.VK_A);

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            Keys.press(keyboard(), KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);

            assertTrue(answering.awaitAsked(1, WAIT), "Control+F asked nothing");
        }

        Components.settle();

        assertNothingMoved(1, KeyEvent.VK_A);

        search("");

        assertVisited(2, KeyEvent.VK_B);
    }

    // Map Unassigned Locomotives

    /**
     * Map Unassigned Locomotives fills the keys that are free, in the order they lie on the keyboard, with the
     * locomotives mapped nowhere, in alphabetical order; a key already holding one is left alone and a locomotive
     * already on a page is not put on a second key.  Choosing it again changes nothing.
     *
     * MUTATION: delete `&& this.getAllLocButtonMappings(l).isEmpty()` in `mapUnassignedLocomotives`, and the
     * locomotive already mapped is mapped again.
     */
    @Test
    public void testMapUnassignedFillsTheFreeKeysInOrder() throws Exception
    {
        List<String> names = model.getLocList();

        assertTrue(names.size() > 30, "precondition: the database has too few locomotives to fill a page");

        Locomotive elsewhere = model.getLocByName(names.get(0));

        put(4, KeyEvent.VK_B, elsewhere);
        put(2, KeyEvent.VK_T, one);

        turnTo(2);

        chooseMenu(I18n.t("page.ui.menuMapUnassignedLocomotives"));

        List<String> unmapped = new ArrayList<>(names);

        unmapped.remove(names.get(0));
        unmapped.remove(ONE);

        List<JButton> free = keysInKeyboardOrder();

        free.remove(key(KeyEvent.VK_T));

        assertTrue(Components.waitFor(() -> ui.getButtonLocomotive(free.get(free.size() - 1)) != null, WAIT),
            "the last free key was never filled");

        assertSame(ui.getButtonLocomotive(key(KeyEvent.VK_T)), one, "the key that held a locomotive was filled over");

        List<String> got = new ArrayList<>();
        List<String> want = new ArrayList<>();

        for (int at = 0; at < free.size(); at++)
        {
            Locomotive on = ui.getButtonLocomotive(free.get(at));

            got.add(on == null ? null : on.getName());
            want.add(unmapped.get(at));
        }

        assertEquals(got, want, "the free keys, along the keyboard, do not hold the unmapped locomotives A to Z");

        chooseMenu(I18n.t("page.ui.menuMapUnassignedLocomotives"));

        Components.settle();

        List<String> again = new ArrayList<>();

        for (JButton free1 : free)
        {
            Locomotive on = ui.getButtonLocomotive(free1);

            again.add(on == null ? null : on.getName());
        }

        assertEquals(again, got, "choosing Map Unassigned a second time changed the page");
    }

    /**
     * A key holding a locomotive that has since been deleted counts as free.
     *
     * MUTATION: delete `|| this.model.getLocByName(this.currentLocMapping().get(key).getName()) == null` in
     * `mapUnassignedLocomotives`, and the key keeps the deleted locomotive.
     */
    @Test
    public void testADeletedLocomotiveLeavesItsKeyFree() throws Exception
    {
        MarklinLocomotive ghost = model.newMFXLocomotive(GHOST, 3413);

        put(2, KeyEvent.VK_Q, ghost);

        model.deleteLoc(GHOST);

        turnTo(2);

        Locomotive stale = ui.getButtonLocomotive(key(KeyEvent.VK_Q));

        assertTrue(stale != null && model.getLocByName(GHOST) == null,
            "precondition: the key did not keep the deleted locomotive");

        chooseMenu(I18n.t("page.ui.menuMapUnassignedLocomotives"));

        String first = model.getLocList().get(0);

        assertTrue(Components.waitFor(() ->
        {
            Locomotive on = ui.getButtonLocomotive(key(KeyEvent.VK_Q));

            return on != null && first.equals(on.getName());
        }, WAIT), "the key with the deleted locomotive was not filled with the first unmapped one");
    }

    // Dragging

    /**
     * A drag picks the locomotive up from its key, rests over Next until the page turns, and lands on a key of the
     * next page: the key it came from is empty, the key it fell on holds the locomotive, and nothing is left picked up.
     *
     * MUTATION: delete `ui.doPaste((JButton) support.getComponent(), false, false);` in `importData`, and the drop is
     * accepted and the key stays empty.
     */
    @Test
    public void testADraggedLocomotiveLandsOnTheKeyOfAnotherPage() throws Exception
    {
        put(1, KeyEvent.VK_A, one);

        turnTo(1);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        assertNull(ui.getButtonLocomotive(key(KeyEvent.VK_A)), "the key still holds the locomotive being dragged");

        rest(field("NextLocMapping"), held, 2);

        Drop drop = dropOn(key(KeyEvent.VK_S), held);

        assertTrue(drop.accepted && drop.completed, "the drop on the next page's S was not taken");
        assertSame(ui.getButtonLocomotive(key(KeyEvent.VK_S)), one, "the locomotive did not land on S");
        assertFalse(ui.hasCopyTarget(), "the locomotive is still held after it landed");

        endDrag(key(KeyEvent.VK_A), held, DnDConstants.ACTION_MOVE);

        assertSame(ui.getButtonLocomotive(key(KeyEvent.VK_S)), one, "ending the drag moved the locomotive");
        assertNull(onKey(1, KeyEvent.VK_A), "the locomotive is back on the key it came from");
    }

    /**
     * Resting over Next turns to the next page and over Prev to the one before.
     *
     * MUTATION: `+ 1 - offset` for `+ 1 + offset` in `enablePageSwitching`, and the controls turn the wrong way.
     */
    @Test
    public void testRestingOverNextAndPrevTurnsThePage() throws Exception
    {
        put(3, KeyEvent.VK_A, one);

        turnTo(3);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        rest(field("NextLocMapping"), held, 4);
        rest(field("PrevLocMapping"), held, 3);
        rest(field("PrevLocMapping"), held, 2);

        endDrag(key(KeyEvent.VK_A), held, DnDConstants.ACTION_NONE);
    }

    /**
     * A drag that leaves the control before the page turns does not turn it.
     *
     * MUTATION: empty `PageSwitcher.cancel` (its `timer.stop();` and `pending = 0;`), and the page turns after the pointer has
     * gone.
     */
    @Test
    public void testLeavingTheControlBeforeThePageTurnsLeavesThePage() throws Exception
    {
        put(3, KeyEvent.VK_A, one);

        turnTo(3);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        JComponent next = (JComponent) field("NextLocMapping");

        Peer peer = new Peer(held);

        DropTarget target = next.getDropTarget();

        Components.onTheEventThread(() ->
        {
            target.dragOver(new DropTargetDragEvent(contextOf(target, peer), new Point(2, 2),
                DnDConstants.ACTION_MOVE, DnDConstants.ACTION_MOVE));

            target.dragExit(new java.awt.dnd.DropTargetEvent(contextOf(target, peer)));

            return null;
        });

        Thread.sleep(1500);

        Components.settle();

        assertEquals(ui.getLocMappingNumber(), 3, "the page turned after the pointer had left the control");

        endDrag(key(KeyEvent.VK_A), held, DnDConstants.ACTION_NONE);
    }

    /**
     * A page control is no destination: over it the drag is refused, and a drop on it is refused with the locomotive
     * still held.
     *
     * MUTATION: `e.acceptDrop(DnDConstants.ACTION_MOVE)` for `e.rejectDrop()` in `PageSwitcher.drop`, and this fails.
     */
    @Test
    public void testAPageControlIsNotADestination() throws Exception
    {
        put(3, KeyEvent.VK_A, one);

        turnTo(3);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        JComponent next = (JComponent) field("NextLocMapping");

        Drop drop = dropOn(next, held);

        assertTrue(drop.rejected && !drop.accepted, "a drop on Next was not refused");
        assertTrue(ui.hasCopyTarget(), "a drop on Next used up the locomotive");

        endDrag(key(KeyEvent.VK_A), held, DnDConstants.ACTION_NONE);
    }

    /**
     * A drag dropped nowhere puts the locomotive back on the key it came from, even after the page was turned in the
     * meantime, and the window returns to that page.
     *
     * MUTATION: delete `tabs.setSelectedIndex(origin.page - 1);` in `exportDone`, and the locomotive is put on the page
     * the drag ended on.
     */
    @Test
    public void testACanceledDragPutsTheLocomotiveBack() throws Exception
    {
        put(1, KeyEvent.VK_A, one);

        turnTo(1);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        assertNull(ui.getButtonLocomotive(key(KeyEvent.VK_A)), "precondition: the key still holds what is picked up");

        rest(field("NextLocMapping"), held, 2);
        rest(field("NextLocMapping"), held, 3);

        endDrag(key(KeyEvent.VK_A), held, DnDConstants.ACTION_NONE);

        assertEquals(ui.getLocMappingNumber(), 1, "the window did not go back to the page the drag began on");
        assertSame(onKey(1, KeyEvent.VK_A), one, "the locomotive is not back on its key");
        assertNull(onKey(3, KeyEvent.VK_A), "the locomotive was put on the page the drag ended on");
        assertFalse(ui.hasCopyTarget(), "the locomotive is still held");
    }

    /**
     * Dropping on the key it was picked up from is refused; the same letter on another page is not.
     *
     * MUTATION: delete `&& origin.page == ui.getLocMappingNumber()` in `canImport`, and the letter on another page is
     * refused.
     */
    @Test
    public void testTheKeyItCameFromIsNotADestinationButItsLetterElsewhereIs() throws Exception
    {
        put(1, KeyEvent.VK_A, one);

        turnTo(1);

        Transferable held = pickUp(key(KeyEvent.VK_A));

        Drop onItself = dropOn(key(KeyEvent.VK_A), held);

        assertTrue(onItself.rejected && !onItself.accepted, "the key it came from took the drop");
        assertTrue(ui.hasCopyTarget(), "a refused drop used up the locomotive");

        rest(field("NextLocMapping"), held, 2);

        Drop elsewhere = dropOn(key(KeyEvent.VK_A), held);

        assertTrue(elsewhere.accepted, "the same letter on another page was refused");
        assertSame(onKey(2, KeyEvent.VK_A), one, "the locomotive did not land on A of page 2");
        assertNull(onKey(1, KeyEvent.VK_A), "A of page 1 still holds the locomotive");
    }

    /**
     * A wiggle of a few pixels is a click, not a drag; the right button never drags; and an empty key has nothing to
     * drag.  None of them picks anything up.
     *
     * MUTATION: `DRAG_THRESHOLD = 0` in `LocomotiveButtonTransferHandler`, and the wiggle picks the locomotive up.
     */
    @Test
    public void testOnlyARealDragFromAFullKeyPicksAnythingUp() throws Exception
    {
        put(1, KeyEvent.VK_A, one);

        turnTo(1);

        JButton full = key(KeyEvent.VK_A);
        JButton empty = key(KeyEvent.VK_S);

        gesture(full, MouseEvent.BUTTON1, 3);

        assertFalse(ui.hasCopyTarget(), "a three pixel wiggle picked the locomotive up");
        assertSame(ui.getButtonLocomotive(full), one, "a wiggle took the locomotive off its key");

        gesture(full, MouseEvent.BUTTON3, 40);

        assertFalse(ui.hasCopyTarget(), "a drag with the right button picked the locomotive up");
        assertSame(ui.getButtonLocomotive(full), one, "a right drag took the locomotive off its key");

        gesture(empty, MouseEvent.BUTTON1, 40);

        assertFalse(ui.hasCopyTarget(), "dragging an empty key picked something up");
    }

    // Pages and keys

    @SuppressWarnings("unchecked")
    private static List<Map<JButton, Locomotive>> pages()
    {
        return (List<Map<JButton, Locomotive>>) field0("locMapping");
    }

    /** Page `page`'s key, as the user sees it: what the window would show on that page. */
    private static Locomotive onKey(int page, int key)
    {
        return Components.onTheEventThread(() -> pages().get(page - 1).get(key(key)));
    }

    /** Sets what a key of a page holds, as the selector does: by the page's own mapping. */
    private static void put(int page, int key, Locomotive loco)
    {
        Components.onTheEventThread(() ->
        {
            pages().get(page - 1).put(key(key), loco);

            return null;
        });
    }

    private static JButton key(int code)
    {
        @SuppressWarnings("unchecked")
        Map<Integer, JButton> letters = (Map<Integer, JButton>) field0("buttonMapping");

        return letters.get(code);
    }

    /** The keys as they lie on the keyboard: row by row, left to right. */
    private static List<JButton> keysInKeyboardOrder()
    {
        return Components.onTheEventThread(() ->
        {
            List<JButton> keys = new ArrayList<>(((Map<JButton, ?>) field0("labelMapping")).keySet());

            Component top = SwingUtilities.getRoot(keys.get(0));

            Comparator<JButton> byRow = Comparator.comparingInt(b -> SwingUtilities.convertPoint(b, 0, 0, top).y);

            Collections.sort(keys, byRow.thenComparingInt(b -> SwingUtilities.convertPoint(b, 0, 0, top).x));

            return keys;
        });
    }

    private static void pagesTo(int count) throws Exception
    {
        while (ui.getNumLocMappings() > count)
        {
            turnTo(ui.getNumLocMappings());

            Components.onTheEventThread(() ->
            {
                ui.locMappingPages().deleteCurrentLocMappingPage(ui);

                return null;
            });
        }

        while (ui.getNumLocMappings() < count)
        {
            Components.onTheEventThread(() ->
            {
                ui.locMappingPages().addLocMappingPage(ui);

                return null;
            });
        }

        Components.settle();
    }

    private static void turnTo(int page) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            tabs().setSelectedIndex(page - 1);

            return null;
        });

        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == page, WAIT), "page " + page + " did not show");

        Components.settle();
    }

    private static void choose(int code)
    {
        Keys.press(keyboardOrNull(), code);

        assertTrue(Components.waitFor(() -> field0("currentButton") == key(code), WAIT), "the key was not chosen");
    }

    private static void nameThePage(int page, String name)
    {
        Components.onTheEventThread(() ->
        {
            @SuppressWarnings("unchecked")
            Map<Integer, String> names = (Map<Integer, String>) field0("pageNames");

            names.put(page, name);

            call("retitlePages");

            return null;
        });
    }

    /** What the tab of a page says. */
    private static String titleOfPage(int page)
    {
        return Components.onTheEventThread(() -> tabs().getTitleAt(page - 1));
    }

    private static void assertVisited(int page, int code)
    {
        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == page && field0("currentButton") == key(code), WAIT),
            "the search did not end on " + (char) code + " of page " + page + ", but on "
            + ((JButton) field0("currentButton")).getText() + " of page " + ui.getLocMappingNumber());
    }

    private static void assertNothingMoved(int page, int code)
    {
        Components.settle();

        assertEquals(ui.getLocMappingNumber(), page, "the page changed");
        assertSame(field0("currentButton"), key(code), "the chosen key changed");
    }

    /** Asks Quick Find with Control+F and types the name into its question. */
    private static void search(String name) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.type(name)))
        {
            Keys.press(keyboard(), KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK);

            assertTrue(answering.awaitAsked(1, WAIT), "Control+F asked nothing");
        }

        Components.settle();
    }

    // The page menu

    /**
     * The page menu as a right-click opens it, on the page label or, where tabs are shown instead, the page's tab.  A
     * menu closes when another program's window takes the focus, so a right-click that opened none is made again.
     */
    private static JPopupMenu pageMenu() throws Exception
    {
        Component label = (Component) field("LocMappingNumberLabel");

        JTabbedPane tabs = tabs();

        for (int attempt = 0; attempt < 3; attempt++)
        {
            Components.select(label);

            JPopupMenu menu;

            if (Components.onTheEventThread(label::isShowing))
            {
                menu = Mouse.rightClick(label, 3000);
            }
            else
            {
                Rectangle tab = Components.onTheEventThread(() -> tabs.getBoundsAt(tabs.getSelectedIndex()));

                menu = Mouse.rightClickAt(tabs, new Point(tab.x + tab.width / 2, tab.y + tab.height / 2), 3000);
            }

            if (menu != null) return menu;

            Mouse.closeMenus();
        }

        return null;
    }

    private static AbstractButton pageMenuItem(String text) throws Exception
    {
        JPopupMenu menu = pageMenu();

        assertNotNull(menu, "the right-click opened no page menu");

        AbstractButton item = Components.withText(menu, text);

        assertNotNull(item, "the page menu has no \"" + text + "\"");

        return item;
    }

    private static void chooseMenu(String text) throws Exception
    {
        Mouse.choose((JMenuItem) pageMenuItem(text));
    }

    private static void deleteThroughTheMenu(int page) throws Exception
    {
        AbstractButton item = pageMenuItem(I18n.f("page.ui.menuDeletePage", page));

        assertTrue(Components.onTheEventThread(item::isEnabled), "Delete Page " + page + " is grayed over an empty page");

        Mouse.choose((JMenuItem) item);

        Components.settle();
    }

    /** Asks the window to delete the page showing, answers its refusal, and gives what it said. */
    private static String askedByDeleting() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.ok"))))
        {
            Thread asking = new Thread(() -> ui.locMappingPages().deleteCurrentLocMappingPage(ui));

            asking.setDaemon(true);
            asking.start();

            assertTrue(answering.awaitAsked(1, WAIT), "the window said nothing about the page");

            asking.join(WAIT);

            return answering.asked().get(0);
        }
    }

    // Drag and drop, as Swing does it

    /** What a drop target was told. */
    private static final class Drop
    {
        boolean accepted;
        boolean rejected;
        boolean completed;
    }

    /** The drag-and-drop system's side of a drag in this JVM: the transferable, and a record of the answers. */
    private static final class Peer implements InvocationHandler
    {
        final Transferable held;
        final Drop drop = new Drop();

        DropTarget target;

        Peer(Transferable held)
        {
            this.held = held;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args)
        {
            switch (method.getName())
            {
                case "getTransferable":
                    return held;
                case "getTransferDataFlavors":
                    return held.getTransferDataFlavors();
                case "isTransferableJVMLocal":
                    return true;
                case "getDropTarget":
                    return target;
                case "acceptDrop":
                    drop.accepted = true;
                    return null;
                case "rejectDrop":
                    drop.rejected = true;
                    return null;
                case "dropComplete":
                    drop.completed = (Boolean) args[0];
                    return null;
                case "getTargetActions":
                    return DnDConstants.ACTION_MOVE;
                default:
                    return null;
            }
        }
    }

    private static DropTargetContext contextOf(DropTarget target, Peer peer)
    {
        try
        {
            DropTargetContext context = target.getDropTargetContext();

            peer.target = target;

            Class<?> contextPeer = Class.forName("java.awt.dnd.peer.DropTargetContextPeer");

            // Java 9 renamed it
            Method notify = Reflect.method(DropTargetContext.class,
                System.getProperty("java.specification.version").startsWith("1.") ? "addNotify" : "setDropTargetContextPeer",
                contextPeer);
            notify.invoke(context, Proxy.newProxyInstance(contextPeer.getClassLoader(), new Class<?>[] {contextPeer},
                peer));

            return context;
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the drag-and-drop context cannot be given a stand-in for the system: " + e, e);
        }
    }

    /** What Swing does when a drag begins on a key: the handler makes what is carried, and the key is cut. */
    private static Transferable pickUp(JButton from) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.TransferHandler handler = from.getTransferHandler();

            Method make = Reflect.method(javax.swing.TransferHandler.class, "createTransferable", JComponent.class);

            return (Transferable) make.invoke(handler, from);
        });
    }

    /** What Swing does when a drag ends: the handler is told what became of it. */
    private static void endDrag(JButton from, Transferable held, int action) throws Exception
    {
        Components.onTheEventThread(() ->
        {
            Method done = Reflect.method(javax.swing.TransferHandler.class,
                "exportDone", JComponent.class, Transferable.class, int.class);
            done.invoke(from.getTransferHandler(), from, held, action);

            return null;
        });

        Components.settle();
    }

    /** The pointer lets go over a component: its drop target is given the drop. */
    private static Drop dropOn(JComponent where, Transferable held) throws Exception
    {
        Peer peer = new Peer(held);

        DropTarget target = Components.onTheEventThread(where::getDropTarget);

        assertNotNull(target, "the component takes no drops");

        Components.onTheEventThread(() ->
        {
            DropTargetContext context = contextOf(target, peer);

            target.dragEnter(new DropTargetDragEvent(context, new Point(3, 3), DnDConstants.ACTION_MOVE,
                DnDConstants.ACTION_MOVE));
            target.drop(new DropTargetDropEvent(context, new Point(3, 3), DnDConstants.ACTION_MOVE,
                DnDConstants.ACTION_MOVE));

            return null;
        });

        Components.settle();

        return peer.drop;
    }

    /** The pointer rests over a page control until the window is on this page. */
    private static void rest(Object control, Transferable held, int page) throws Exception
    {
        JComponent over = (JComponent) control;

        Peer peer = new Peer(held);

        DropTarget target = Components.onTheEventThread(over::getDropTarget);

        Components.onTheEventThread(() ->
        {
            target.dragOver(new DropTargetDragEvent(contextOf(target, peer), new Point(2, 2), DnDConstants.ACTION_MOVE,
                DnDConstants.ACTION_MOVE));

            return null;
        });

        assertTrue(Components.waitFor(() -> ui.getLocMappingNumber() == page, 4000),
            "resting over the control did not turn to page " + page + "; the window is on " + ui.getLocMappingNumber());

        Components.onTheEventThread(() ->
        {
            target.dragExit(new java.awt.dnd.DropTargetEvent(contextOf(target, peer)));

            return null;
        });
    }

    /** Press, move this far with this button, and let go, on a component, as the key's own listeners see them. */
    private static void gesture(JButton on, int button, int distance)
    {
        int down = button == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK;

        Components.onTheEventThread(() ->
        {
            long now = System.currentTimeMillis();

            on.dispatchEvent(new MouseEvent(on, MouseEvent.MOUSE_PRESSED, now, down, 4, 4, 1, false, button));
            on.dispatchEvent(new MouseEvent(on, MouseEvent.MOUSE_DRAGGED, now + 5, down, 4 + distance, 4, 0, false,
                MouseEvent.NOBUTTON));
            on.dispatchEvent(new MouseEvent(on, MouseEvent.MOUSE_RELEASED, now + 10, 0, 4 + distance, 4, 1, false, button));

            return null;
        });

        Components.settle();
    }

    // The window

    private static Component keyboardOrNull()
    {
        return (Component) field0("KeyboardTab");
    }

    /** How many pixels of the locomotive tab's picture are the badge's blue, fully opaque. */
    private static int badgeInk()
    {
        java.awt.Image tab = Components.onTheEventThread(
            () -> ((javax.swing.ImageIcon) ((JTabbedPane) keyboardOrNull()).getIconAt(0)).getImage());

        return support.Pixels.count(org.traincontrol.util.ImageUtil.toTransparentBufferedImage(tab),
            argb -> (argb >>> 24) == 0xFF && Math.abs((argb >> 16 & 0xFF) - 0x26) < 16
                && Math.abs((argb >> 8 & 0xFF) - 0x75) < 16 && Math.abs((argb & 0xFF) - 0xBF) < 16);
    }

    private static Component keyboard() throws Exception
    {
        return (Component) field("KeyboardTab");
    }

    private static javax.swing.JMenuBar menuBar()
    {
        return Components.onTheEventThread(ui::getJMenuBar);
    }

    private static JTabbedPane tabs()
    {
        return (JTabbedPane) field0("locKeyTabs");
    }

    private static void call(String method)
    {
        try
        {
            Reflect.method(org.traincontrol.gui.locomotive.LocomotiveKeyboardPages.class, method).invoke(ui.locMappingPages());
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the window has no " + method + ": " + e, e);
        }
    }

    private static Object field(String name) throws Exception
    {
        return Reflect.get(TrainControlUI.class, ui, name);
    }

    private static void setField(String name, Object value) throws Exception
    {
        Reflect.set(TrainControlUI.class, ui, name, value);
    }

    private static Object field0(String name)
    {
        try
        {
            return field(name);
        }
        catch (Exception e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static void closeStrayDialogs()
    {
        Components.onTheEventThread(() ->
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof JDialog && w.isShowing()) w.dispose();
            }

            javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();

            return null;
        });
    }
}
