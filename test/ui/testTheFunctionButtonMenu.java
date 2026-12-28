package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Image;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.locomotive.LocomotiveFunctionsTab;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.file.StationPictures;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.Mouse;
import support.Questions;
import support.SettingsFixture;
import support.SettingsWindow;

/**
 * Right-clicking a function button on the locomotive panel: the menu it opens, the dialog behind "Edit Function", and
 * in that dialog choosing a picture of one's own for the button and Reset.  Each claim acts as the operator (a right
 * click, a menu item, a button, a file picked in the chooser, an answered question) and asserts what the button then
 * shows and what the locomotive holds.
 *
 * The railway is a sandbox with no Central Station; the model runs in debug and later syncs are pointed at nowhere.
 *
 * MUTATION: each claim names the change to the program that turns it red.
 *
 * @author Adam
 */
public class testTheFunctionButtonMenu
{
    private static final String NAME = "Fmenu menu train";
    private static final int ADDRESS = 3301;

    /** The function the claims work on: low enough for every decoder, and not F0, which is the lights. */
    private static final int F = 3;

    private static final long WAIT = 8000;

    private static SettingsFixture fixture;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static MarklinLocomotive loc;

    /** What the locomotive held before any claim, put back before each. */
    private static Locomotive.Customizations pristine;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        fixture = SettingsFixture.open();

        // The Reset question syncs with the station afterwards, as the application's own address: pointed at nowhere
        fixture.needPictures("fmenu");
        fixture.forget(NAME);

        model = fixture.model;
        ui = fixture.ui;
        loc = model.newDCCLocomotive(NAME, ADDRESS);

        pristine = loc.captureCustomizations();

        Components.settle();

        showTheTrain();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        SettingsFixture.tearDown(fixture, NAME);
    }

    /** The train as it came, nothing open, and the picture on the button the one it started with. */
    @BeforeMethod
    public void lay() throws Exception
    {
        fixture.quiet();
        Questions.closeAll();

        loc.applyCustomizations(pristine);
        loc.setDepartureFunc(null);
        loc.setArrivalFunc(null);
        loc.setSpeed(0);
        loc.functionsOff();

        ui.repaintLoc(true, null);

        Components.settle();
    }

    @AfterMethod(alwaysRun = true)
    public void tidy() throws Exception
    {
        fixture.quiet();
        Questions.closeAll();
    }

    // The right-click

    /**
     * Edit Functions... from a function button's menu opens the Locomotive Settings window on the Functions tab, on that
     * function; from the name, or from a function the train does not have, on F0 (FR-281).
     *
     * MUTATION: in `TrainControlUI.EditFunction`, drop the `b.isEnabled()` test or aim at `fNumber + 1`; or open Edit
     * Functions... on null rather than F0 in `LocomotiveButtonContextMenu.addTop`, and this fails.
     */
    @Test
    public void testEditFunctionsOpensTheTabOnThatFunction() throws Exception
    {
        editFunctionsFrom(button(F));

        assertNotNull(SettingsWindow.awaited(), "Edit Functions... from F" + F + " opened no window");
        assertEquals(SettingsWindow.tabShowing(), 1, "the window did not open on the Functions tab");
        assertEquals(selectedRow(), F, "the Functions tab is not on F" + F);

        // F30 is past the 29 functions of a DCC decoder: grayed, so its menu opens on F0 as the name's does
        final JToggleButton beyond = button(30);

        assertFalse(Components.onTheEventThread(beyond::isEnabled), "precondition: F30 is enabled on a DCC train");

        for (Component door : new Component[] {name(), beyond})
        {
            SettingsWindow.closeIfOpen();

            String which = door == beyond ? "F30" : "the name";

            editFunctionsFrom(door);

            assertNotNull(SettingsWindow.awaited(), "Edit Functions... from " + which + " opened no window");
            assertEquals(selectedRow(), 0, "Edit Functions... from " + which + " is not on F0");
        }
    }

    /**
     * Every door on the active locomotive opens the same menu, the same items in the same order with the same keys: the
     * line above the name, the name, the picture, a function button, and the wrench's left and right click.  The key's
     * menu starts with the same first two items (FR-281).
     *
     * MUTATION: put a door back on its old direct jump in `TrainControlUI` (the name, the picture, `EditFunction`, the
     * wrench's either click), give the line above the name no menu or open it on a left click there or in `EditFunction`,
     * or build the key menu's top apart from `addTop`.
     */
    @Test
    public void testEveryDoorOpensTheSameMenu() throws Exception
    {
        boolean powerWas = model.getPowerState(), f3Was = loc.getF(F);

        MainWindow.power(ui, model, false);

        Component wrench = MainWindow.part(ui, "iconWrench");

        List<String> menu = Arrays.asList(item("loc.ui.menuChangeLocomotive", "choose a locomotive"),
            "|", item("loc.ui.menuEditLocomotive", "locomotive settings"), item("loc.ui.menuEditFunctions", null), "|",
            item("loc.ui.menuChangeIcon", null));

        Component[] doors = {MainWindow.<Component>part(ui, "currentKeyRow"), name(),
            MainWindow.<Component>part(ui, "locIcon"), button(F), wrench, wrench};

        String[] said = {"the line above the name", "the name", "the picture", "F" + F, "the wrench's left click",
            "the wrench's right click"};

        try
        {
            for (int door = 0; door < doors.length; door++)
            {
                if (doors[door] == wrench)
                {
                    // Shown as a hover with the power off shows it, and released on with no pointer entering, which
                    // would ask the real pointer and hide it again
                    int button = door == 4 ? MouseEvent.BUTTON1 : MouseEvent.BUTTON3;

                    Components.run(() ->
                    {
                        wrench.setVisible(true);
                        wrench.dispatchEvent(new MouseEvent(wrench, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0,
                            5, 5, 1, button == MouseEvent.BUTTON3, button));
                    });

                    Components.waitFor(() -> Components.popupShowing() != null, WAIT);
                }
                else
                {
                    // An earlier claim can leave the F20-F31 tab in front
                    Components.select(doors[door]);
                    Mouse.rightClick(doors[door], WAIT);
                }

                JPopupMenu opened = Components.popupShowing();

                assertNotNull(opened, said[door] + " opened no menu");
                assertEquals(itemsOf(opened), menu, "the menu from " + said[door] + " is not the locomotive menu");
                assertNull(SettingsWindow.showing(), said[door] + " opened a window as well");

                Mouse.closeMenus();
            }

            // A left click on the line or on a function button is no door: F3 toggles, as before
            for (int door : new int[] {0, 3})
            {
                Mouse.click(doors[door]);
                Components.settle();

                assertNull(Components.popupShowing(), "a left click on " + said[door] + " opened a menu");
            }

            assertTrue(Components.waitFor(() -> loc.getF(F) != f3Was, WAIT), "a left click on F" + F + " did not toggle it");

            JPopupMenu keyMenu = SettingsWindow.rightClickKey(MainWindow.key(ui, KeyEvent.VK_A));

            assertNotNull(keyMenu, "the key opened no menu");
            assertEquals(itemsOf(keyMenu).subList(0, 3), menu.subList(0, 3), "the key menu's top is not the locomotive menu's");
        }
        finally
        {
            Components.run(() -> wrench.setVisible(false));

            // The power and F3 as they were, for the claims after this one
            MainWindow.power(ui, model, powerWas);
            loc.setF(F, f3Was);
        }
    }

    /**
     * The picture's wrench stays while the menu it or the picture opened is showing, though the menu takes the pointer
     * from the picture; once the menu closes it shows only with the pointer over the picture.  The menu from the name
     * leaves it hidden, and with the power on the picture's menu does not show it (FR-281).
     *
     * MUTATION: hold the wrench for no door, for the picture alone or for every door, keep holding it once the menu has
     * closed, skip the look at the pointer then, or hold it whatever the power, and this fails.
     */
    @Test
    public void testTheWrenchStaysWhileItsMenuIsOpen() throws Exception
    {
        boolean powerWas = model.getPowerState();

        Component wrench = MainWindow.part(ui, "iconWrench");
        Component picture = MainWindow.part(ui, "locIcon");

        // Where the pointer is, said rather than moved, as the hidden desktop's pointer is nowhere near the picture
        BooleanSupplier realPointer = MainWindow.part(ui, "pointerOnThePicture");

        try
        {
            MainWindow.power(ui, model, false);

            boolean[] both = {false, true};

            for (boolean fromTheWrench : both) for (boolean overAtClose : both)
            {
                String door = fromTheWrench ? "the wrench's click" : "the picture's right-click";

                pointerOnThePicture(true);
                Mouse.enter(picture);
                Components.settle();

                assertTrue(wrench.isVisible(), "the wrench did not show with the pointer over the picture");

                JPopupMenu opened = fromTheWrench ? Mouse.menuBy(() -> Mouse.release(wrench, MouseEvent.BUTTON1), WAIT)
                    : Mouse.rightClick(picture, WAIT);

                assertNotNull(opened, door + " opened no menu");

                // The menu takes the pointer: the picture hears it leave
                pointerOnThePicture(false);
                Mouse.exit(picture);
                Components.settle();

                assertTrue(wrench.isVisible(), "the wrench went while the menu from " + door + " was open");

                pointerOnThePicture(overAtClose);
                Mouse.closeMenus();
                Components.settle();

                assertEquals(wrench.isVisible(), overAtClose, "the menu from " + door + " closed with the pointer "
                    + (overAtClose ? "over the picture, and the wrench went" : "away, and the wrench stayed"));
            }

            // FROM THE NAME the wrench stays hidden
            pointerOnThePicture(false);
            Mouse.exit(picture);
            Components.settle();

            assertNotNull(Mouse.rightClick(name(), WAIT), "the name opened no menu");
            Components.settle();
            assertFalse(wrench.isVisible(), "the menu from the name showed the wrench");
            Mouse.closeMenus();

            // WITH THE POWER ON the picture's menu does not show it (MT-591)
            MainWindow.power(ui, model, true);
            pointerOnThePicture(true);

            assertNotNull(Mouse.rightClick(picture, WAIT), "with the power on the picture opened no menu");
            Components.settle();
            assertFalse(wrench.isVisible(), "with the power on the picture's menu showed the wrench");
        }
        finally
        {
            Mouse.closeMenus();
            MainWindow.set(ui, "pointerOnThePicture", realPointer);

            Components.run(() -> wrench.setVisible(false));

            MainWindow.power(ui, model, powerWas);
        }
    }

    /** Says whether the pointer is over the picture, as the window asks it. */
    private static void pointerOnThePicture(boolean over)
    {
        MainWindow.set(ui, "pointerOnThePicture", (BooleanSupplier) () -> over);
    }

    /**
     * Change Icon... waits for the power off (OB-392): with it on the item is grayed and says why, with it off the item
     * opens the icon chooser, answered with a picture that cannot be read, so its refusal says the chooser opened; and
     * chosen after the power came on with the menu open, it opens nothing.
     *
     * MUTATION: enable Change Icon... whatever the power in `LocomotiveButtonContextMenu.addTop`, drop its tooltip, or
     * drop the power check in its action.
     */
    @Test
    public void testChangeIconWaitsForThePowerOff() throws Exception
    {
        boolean cropWas = TrainControlUI.getPrefs().getBoolean(Preference.CROP_ICON.key, false);
        boolean powerWas = model.getPowerState();
        File unreadable = new File(fixture.folder, "unreadable.png");

        Files.write(unreadable.toPath(), "a png in name only".getBytes("UTF-8"));

        try
        {
            TrainControlUI.getPrefs().putBoolean(Preference.CROP_ICON.key, false);

            MainWindow.power(ui, model, true);

            JMenuItem on = changeIcon();

            assertFalse(on.isEnabled(), "Change Icon... is offered with the power on");
            assertEquals(on.getToolTipText(), I18n.t("loc.ui.tooltip.powerOffToManageIcon"), "the grayed item does not say why");

            Mouse.closeMenus();

            MainWindow.power(ui, model, false);

            JMenuItem off = changeIcon();

            assertTrue(off.isEnabled(), "Change Icon... is grayed with the power off");
            assertNull(off.getToolTipText(), "Change Icon... still says to turn the power off");

            try (Answering answering = Answering.start(message -> null).choosing(unreadable))
            {
                Mouse.choose(off);

                assertTrue(answering.awaitAsked(1, 10000), "Change Icon... did not open the icon chooser");
            }

            // The power coming on while the menu is open keeps the chooser shut
            JMenuItem stale = changeIcon();

            assertTrue(stale.isEnabled(), "precondition: Change Icon... is grayed with the power off");

            MainWindow.power(ui, model, true);

            try (Answering answering = Answering.start(message -> null).choosing(unreadable))
            {
                Mouse.choose(stale);
                Components.settle();

                // A chooser it opened is on screen by now, or already read by the watcher: no wait needed
                boolean showing = Components.onTheEventThread(() -> Arrays.stream(Window.getWindows())
                    .anyMatch(w -> w.isShowing() && Components.find(w, javax.swing.JFileChooser.class, null) != null));

                assertTrue(!showing && answering.choosers().isEmpty(), "Change Icon... opened the icon chooser after the"
                    + " power came on");
            }
        }
        finally
        {
            TrainControlUI.getPrefs().putBoolean(Preference.CROP_ICON.key, cropWas);

            MainWindow.power(ui, model, powerWas);

            unreadable.delete();
        }
    }

    /**
     * An empty key's menu has only Change Locomotive... above Copy.  With no locomotive on the key, the name says to
     * click it, and no tooltip offers a menu; a click opens the chooser and a right-click opens no menu.  Once a
     * locomotive shows, the tooltip comes back.  The name shows the hand throughout, as a click opens the chooser
     * (FR-281, MT-1133).
     *
     * MUTATION: drop the name's hand from the `TrainControlUI` constructor; drop the tooltip's removal from the
     * no-locomotive branch of `renderActiveLoc`, keep the missing tooltip for a locomotive, or let `addTop` go on with
     * no locomotive.
     */
    @Test
    public void testTheEmptyRowShowsTheHandAndOpensTheChooser() throws Exception
    {
        JLabel name = name();
        JButton empty = MainWindow.key(ui, KeyEvent.VK_B);

        assertNull(ui.getButtonLocomotive(empty), "precondition: key B holds a locomotive");
        assertEquals(Components.onTheEventThread(name::getCursor), HandPointer.cursor(),
            "the name shows no hand with a locomotive on it");

        // The empty key's own menu: Change Locomotive... alone above Copy and Paste
        JPopupMenu keyMenu = SettingsWindow.rightClickKey(empty);

        assertNotNull(keyMenu, "the empty key opened no menu");
        assertEquals(itemsOf(keyMenu).subList(0, 3), Arrays.asList(item("loc.ui.menuChangeLocomotive",
            "choose a locomotive"), "|", I18n.t("loc.ui.menuCopyLocomotive")), "the empty key's menu is not picture E's");

        Mouse.closeMenus();

        try
        {
            Components.run(() -> empty.doClick(0));

            String click = I18n.t("loc.ui.labelNoLocomotiveClickHere");

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> click.equals(name.getText())), WAIT),
                "precondition: the empty key did not empty the row");
            assertEquals(Components.onTheEventThread(name::getCursor), HandPointer.cursor(),
                "the empty row's name does not show the hand");
            assertNull(Components.onTheEventThread(name::getToolTipText), "the empty row's name offers a menu it has not");

            assertNull(Mouse.rightClick(name, 1000), "a right click on the empty row opened a menu");

            Mouse.click(name);

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> ui.getLocSelector().isShowing()), WAIT),
                "a click on the empty row did not open the locomotive chooser");
        }
        finally
        {
            Components.run(() ->
            {
                if (ui.getLocSelector() != null) ui.getLocSelector().setVisible(false);
            });

            showTheTrain();
        }

        assertEquals(Components.onTheEventThread(name::getCursor), HandPointer.cursor(),
            "the hand went once a locomotive showed");
        assertEquals(Components.onTheEventThread(name::getToolTipText), I18n.t("ui.main.tooltip.locName"),
            "the name's tooltip did not come back once a locomotive showed");
    }

    /** An item of the locomotive menu as `itemsOf` words it: its text and the key its shortcut row binds. */
    private static String item(String text, String row)
    {
        return I18n.t(text) + (row == null ? "" : " " + TrainControlUI.KeyShortcuts.named(row).stroke());
    }

    /** A menu's items in order, a divider as "|". */
    private static List<String> itemsOf(JPopupMenu menu)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new java.util.ArrayList<>();

            for (Component c : menu.getComponents())
            {
                if (c instanceof javax.swing.JSeparator) out.add("|");
                else if (c instanceof JMenuItem) out.add(((JMenuItem) c).getText()
                    + (((JMenuItem) c).getAccelerator() == null ? "" : " " + ((JMenuItem) c).getAccelerator()));
            }

            return out;
        });
    }

    /** Change Icon... in the menu a right-click on the name opens. */
    private static JMenuItem changeIcon() throws Exception
    {
        JPopupMenu menu = Mouse.rightClick(name(), WAIT);

        assertNotNull(menu, "the name opened no menu");

        JMenuItem item = (JMenuItem) Components.withText(menu, I18n.t("loc.ui.menuChangeIcon"));

        assertNotNull(item, "the locomotive menu has no Change Icon...");

        return item;
    }

    private static JLabel name()
    {
        return MainWindow.part(ui, "ActiveLocLabel");
    }

    private static int selectedRow()
    {
        JTable table = SettingsWindow.part("functions.table", JTable.class);

        return Components.onTheEventThread(table::getSelectedRow);
    }

    /** Whether the Functions table has this function's row selected and wholly inside what it shows. */
    private static boolean rowOnShow(JTable table, int row)
    {
        return Components.onTheEventThread(() -> table.getSelectedRow() == row
            && table.getVisibleRect().contains(table.getCellRect(row, 0, true)));
    }

    /**
     * A right click on a high function button opens the window with that function's row selected and scrolled into view;
     * with the window already open on another tab, or scrolled elsewhere, a right click on another function brings that
     * row into view too.
     *
     * MUTATION: drop the `scrollRectToVisible` from `LocomotiveFunctionsTab.select`, or ask for it before the tab is
     * laid out, and this fails.
     */
    @Test
    public void testARightClickScrollsToThatFunction() throws Exception
    {
        final int high = 28;

        editFunctionsFrom(button(high));

        assertNotNull(SettingsWindow.awaited(), "a right click on F" + high + " opened no window");

        JTable table = SettingsWindow.part("functions.table", JTable.class);

        assertTrue(Components.waitFor(() -> rowOnShow(table, high), WAIT), "F" + high + " is not selected and on show");

        // Already open on another tab: switched to Functions, and the row brought in
        SettingsWindow.selectTab(0);

        Components.run(() -> table.scrollRectToVisible(table.getCellRect(0, 0, true)));

        editFunctionsFrom(button(25));

        assertTrue(Components.waitFor(() -> SettingsWindow.tabShowing() == 1, WAIT), "the window stayed on its other tab");
        assertTrue(Components.waitFor(() -> rowOnShow(SettingsWindow.part("functions.table", JTable.class), 25), WAIT),
            "F25 is not selected and on show after the tab changed");

        // Scrolled to the bottom, then a function at the top
        Components.run(() -> table.scrollRectToVisible(table.getCellRect(high, 0, true)));

        editFunctionsFrom(button(F));

        assertTrue(Components.waitFor(() -> rowOnShow(SettingsWindow.part("functions.table", JTable.class), F), WAIT),
            "F" + F + " is not on show after the table was scrolled to the bottom");
    }

    /**
     * The presets act on the train that is showing, from the key menu where they live now: Save Current Functions
     * keeps what is on, Turn Off Functions switches them off, Apply puts the saved ones back, and the speed pair does
     * the same for the speed.
     *
     * MUTATION: connect Turn Off Functions to `ui.applyPreferredFunctions` in `LocomotiveButtonContextMenu`, and this fails.
     */
    @Test
    public void testThePresetsActOnTheTrain() throws Exception
    {
        loc.setF(1, true);
        loc.setF(F, true);

        assertTrue(Components.waitFor(() -> loc.getF(1) && loc.getF(F), WAIT), "precondition: f1 and f3 did not switch on");

        choose(I18n.t("loc.ui.menuSaveFunctionsAsPreset"));

        assertTrue(Components.waitFor(() -> saved(1) && saved(F), WAIT), "Save Current Functions as Preset did not save f1 and f3");

        choose(I18n.t("loc.ui.menuTurnOffFunctions"));

        assertTrue(Components.waitFor(() -> !loc.getF(1) && !loc.getF(F), WAIT), "Turn Off Functions left a function on");

        choose(I18n.t("loc.ui.menuApplySavedFunctionPreset"));

        assertTrue(Components.waitFor(() -> loc.getF(1) && loc.getF(F), WAIT * 4),
            "Apply Saved Function Preset did not put the saved functions back");

        loc.setSpeed(41);

        choose(I18n.t("loc.ui.menuSaveSpeedAsPreset"));

        assertTrue(Components.waitFor(() -> loc.getPreferredSpeed() == 41, WAIT), "Save Current Speed as Preset did not keep 41");

        loc.setSpeed(0);

        choose(I18n.f("loc.ui.menuApplySavedSpeedPreset", 41));

        assertTrue(Components.waitFor(() -> loc.getSpeed() == 41, WAIT), "Apply Saved Speed Preset did not drive the train at 41");
    }

    /**
     * An error thrown while a sensor message is handled is written to TrainControl's log window, naming the thread, and
     * its stack trace is printed on the console, rather than being lost in a Future nobody reads.
     *
     * MUTATION: in `MarklinControlStation.receiveMessage`, `feedbackMessageProcessor.execute(` to `.submit(`; or drop
     * `thread.setUncaughtExceptionHandler(THREAD_ERRORS)` from `messageProcessor`, or the `station.log(said)` in the
     * handler.
     */
    @Test
    public void testAFailureInASensorTaskReachesTheLogWindow() throws Exception
    {
        // A sensor frame with no payload: the task reads the sensor number from it and fails on the message thread.
        model.receiveMessage(new CS2Message(CS2Message.CMD_ACC_SENSOR, 0x7b34, true, new byte[0]));

        assertTrue(theLogWindowSays("cs2-feedback-messages", 30000), "an error thrown while a sensor message was handled never reached the log window: submit keeps it "
            + "in a Future nobody reads, and without the thread's handler nothing is written");
    }

    /**
     * An error that ends a picture-loading task is written to the log window, naming the thread.
     *
     * MUTATION: drop `thread.setUncaughtExceptionHandler(...)` from `StationPictures`.
     */
    @Test
    public void testAnErrorInAPictureTaskReachesTheLogWindow() throws Exception
    {
        StationPictures.load(StationPictures.Turn.PAGE, false, () -> true, () -> { throw new IllegalStateException("picture task boom"); });

        assertTrue(theLogWindowSays("picture task boom", WAIT),
            "an error that ended a picture task never reached the log window");
    }

    /**
     * A locomotive picture that cannot be loaded is said in the log window, and the train shows no picture.
     *
     * MUTATION: drop `this.model.logf("loc.ui.errorImageLoad", url)` from the `IOException` catch in
     * `TrainControlUI.repaintLoc`.
     */
    @Test
    public void testAPictureThatCannotBeLoadedIsSaidInTheLogWindow() throws Exception
    {
        String missing = new File(fixture.folder, "no such picture.png").toURI().toString();

        String imageWas = loc.getImageURL();

        loc.setImageURL(missing);

        try
        {
            ui.repaintLoc(true, null);

            assertTrue(theLogWindowSays(I18n.f("loc.ui.errorImageLoad", missing), WAIT),
                "a picture that could not be loaded was not said in the log window");
        }
        finally
        {
            loc.setImageURL(imageWas);
        }
    }

    /**
     * A train deselected while its picture task runs: the task runs to its end, here saying the picture is missing,
     * as it reads the shown train once; a second read would end it with a NullPointerException first.  The train
     * deselects itself when the task first asks for its picture, once the render that queued the task is done.
     *
     * MUTATION: in `TrainControlUI.renderActiveLoc`'s picture task, read `this.activeLoc.getImageURL()` again after
     * the null test, and this fails.
     */
    @Test
    public void testATrainDeselectedWhileItsPictureLoadsLeavesNoError() throws Exception
    {
        final String missing = new File(fixture.folder, "deselected meanwhile.png").toURI().toString();
        final AtomicBoolean deselected = new AtomicBoolean();
        final Locomotive shownWas = MainWindow.part(ui, "activeLoc");

        // Named as the class's train, so the render finds it in the model
        MarklinLocomotive train = new MarklinLocomotive(model, ADDRESS, MarklinLocomotive.decoderType.MM2, NAME)
        {
            @Override
            public String getImageURL()
            {
                if (onThePictureTask() && deselected.compareAndSet(false, true))
                {
                    Components.run(() -> { });
                    MainWindow.set(ui, "activeLoc", null);
                }

                return missing;
            }
        };

        try
        {
            MainWindow.set(ui, "activeLoc", train);
            ui.repaintLoc(true, null);

            // The window keeps only its latest lines, so the file's own line is looked for, not what came after a mark
            boolean ended = theLogWindowSays(I18n.f("loc.ui.errorImageLoad", missing), WAIT);

            assertTrue(deselected.get(), "precondition: the picture task never asked for the train's picture");
            assertTrue(ended, "a train deselected while its picture loaded ended the picture task before it loaded the"
                + " picture, with an error");
        }
        finally
        {
            MainWindow.set(ui, "activeLoc", shownWas);
            ui.repaintLoc(true, null);
        }
    }

    /** Whether the log window comes to say this within `millis`. */
    private static boolean theLogWindowSays(String text, long millis)
    {
        LogPanel area = MainWindow.part(ui, "logView");

        return Components.waitFor(() -> Components.onTheEventThread(area::text).contains(text), millis);
    }

    /** Whether the caller is the active train's picture task: a window task off the event thread, not a key's. */
    private static boolean onThePictureTask()
    {
        if (SwingUtilities.isEventDispatchThread()) return false;

        boolean inATask = false;

        for (StackTraceElement frame : Thread.currentThread().getStackTrace())
        {
            if (frame.getMethodName().contains("repaintIcon")) return false;

            inATask |= frame.getClassName().equals(TrainControlUI.class.getName())
                && frame.getMethodName().startsWith("lambda$");
        }

        return inATask;
    }

    /**
     * A picture that will not decode shows the placeholder, as a train with no picture does, with no error in the log
     * window.
     *
     * MUTATION: in `TrainControlUI.repaintLoc`'s picture task, hand `getLocImageMaxHeight`'s null to `ImageIcon`.
     */
    @Test
    public void testAPictureThatWillNotDecodeShowsThePlaceholder() throws Exception
    {
        final JLabel shown = MainWindow.part(ui, "locIcon");
        File text = new File(fixture.folder, "not a picture.png");

        Files.write(text.toPath(), "not a picture".getBytes("US-ASCII"));

        String imageWas = loc.getImageURL();

        loc.setImageURL(text.toURI().toString());

        try
        {
            Components.run(() -> shown.setIcon(null));
            ui.repaintLoc(true, null);

            Components.waitFor(() -> shown.getIcon() != null, WAIT);

            assertNotNull(shown.getIcon(), "a picture that will not decode showed nothing, not the placeholder: its"
                + " task ended with an error");
        }
        finally
        {
            loc.setImageURL(imageWas);
        }
    }

    /**
     * A train with no saved speed preset has nothing to apply: the menu item is grayed and says why.
     *
     * MUTATION: drop the `getPreferredSpeed() < 1` test in `LocomotiveButtonContextMenu`, and this fails.
     */
    @Test
    public void testApplyingNoSpeedPresetIsGrayedOut() throws Exception
    {
        loc.setPreferredSpeed(0);

        JMenuItem item = keyMenuItem(I18n.f("loc.ui.menuApplySavedSpeedPreset", 0));

        assertFalse(Components.onTheEventThread(item::isEnabled), "Apply Saved Speed Preset is enabled with no preset saved");
        assertEquals(Components.onTheEventThread(item::getToolTipText), I18n.t("loc.ui.tooltip.noSpeedPreset"),
            "the grayed item does not say why");
    }

    /**
     * A key menu closed as it opens, as AWT closes it when the window's focus goes to the app's hidden locomotive list
     * and so ends the menu's window grab, opens on a second click (OB-514).
     *
     * MUTATION: drop the second click from `Mouse.menuBy` and this fails.
     */
    @Test
    public void testAKeyMenuClosedAsItOpensOpensAgain() throws Exception
    {
        JButton key = MainWindow.key(ui, KeyEvent.VK_A);

        assertNotNull(Mouse.closingTheFirstMenus(1, true, () -> SettingsWindow.rightClickKey(key)),
            "a key menu closed as it opened did not open again");
    }

    // A picture of one's own for the button

    /**
     * The wrench in a row opens the chooser; the picture picked shows in the table, and Save gives the function that
     * picture, which the button then shows.  The train is then customized.
     *
     * MUTATION: leave the picked image out of the row in `useOwnImage`, and this fails.
     */
    @Test
    public void testACustomIconPickedOnTheTabReachesTheButton() throws Exception
    {
        File picture = SettingsWindow.picture(fixture.folder, "green.png", Color.GREEN);
        String url = picture.toPath().toUri().toString();

        openTheTab(F);

        SettingsWindow.pickAnImage(F, picture);

        assertNull(loc.getLocalFunctionImageURL(F), "the picture was given to the function before Save");

        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> url.equals(loc.getLocalFunctionImageURL(F)), WAIT),
            "Save did not give F" + F + " the picture chosen: it has " + loc.getLocalFunctionImageURL(F));

        assertTrue(loc.isCustomFunctions(), "a train with a custom icon is not marked as customized");

        assertTrue(Components.waitFor(() -> centerIs(button(F), Color.GREEN), WAIT),
            "the button for F" + F + " does not show the picture chosen");
    }

    /**
     * Picking a standard icon in the row of a function that has a picture of one's own replaces the picture at Save, and
     * the button goes back to the icon its type gives; the picture itself is the user's file and stays.
     *
     * MUTATION: keep the picture when a standard icon is picked, in `useStandardIcon`, and this fails.
     */
    @Test
    public void testAStandardIconGivesTheButtonItsOwnBack() throws Exception
    {
        File picture = SettingsWindow.picture(fixture.folder, "blue.png", Color.BLUE);

        loc.setFunctionType(F, 5, Locomotive.FUNCTION_TOGGLE);
        loc.setLocalFunctionImageURL(F, picture.toURI().toString());

        ui.repaintLoc(true, null);

        assertTrue(Components.waitFor(() -> centerIs(button(F), Color.BLUE), WAIT), "precondition: the button does not show the picture");

        openTheTab(F);

        SettingsWindow.pickIcon(F, 5);

        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> loc.getLocalFunctionImageURL(F) == null, WAIT),
            "Save after picking a standard icon left the picture on the function");

        assertTrue(Components.waitFor(() -> shows(button(F), currentIcon(F)), WAIT),
            "the button does not go back to the icon the function's type gives");

        assertTrue(picture.isFile(), "replacing the picture deleted the user's file");
    }

    // Reset

    /**
     * Reset All Customizations asks first: No changes nothing; Yes marks the train for Save, which takes the custom
     * functions and pictures off it and the button goes back to the Central Station's icon.  Grayed on a train that is
     * not customized.
     *
     * MUTATION: in `resetEverything`, test for `JOptionPane.NO_OPTION` instead of `YES_OPTION`, and this fails.
     */
    @Test
    public void testResetAsksAndThenGivesTheStationsFunctionsBack() throws Exception
    {
        File picture = SettingsWindow.picture(fixture.folder, "yellow.png", Color.YELLOW);

        openTheTab(F);

        assertFalse(Components.onTheEventThread(SettingsWindow.part("functions.resetAll", JButton.class)::isEnabled),
            "Reset is offered on a train that is not customized");

        SettingsWindow.closeIfOpen();

        loc.setFunctionType(F, 9, Locomotive.FUNCTION_PULSE);
        loc.setLocalFunctionImageURL(F + 1, picture.toURI().toString());

        ui.repaintLoc(true, null);

        openTheTab(F);

        assertTrue(Components.onTheEventThread(SettingsWindow.part("functions.resetAll", JButton.class)::isEnabled), "Reset is grayed on a customized train");

        // NO: nothing changes
        assertEquals(SettingsWindow.resetAll(I18n.t("ui.no")),
            Arrays.asList(I18n.t("loc.ui.confirmResetFunctionsToCentralStation")));

        SettingsWindow.closeIfOpen();

        assertTrue(loc.isCustomFunctions(), "No on the Reset question took the customizations off");
        assertNotNull(loc.getLocalFunctionImageURL(F + 1), "No on the Reset question took a picture off");
        assertEquals(loc.getFunctionType(F), 9, "No on the Reset question changed a function's icon");

        // YES: the train is the station's again, at Save
        openTheTab(F);

        SettingsWindow.resetAll(I18n.t("ui.yes"));

        assertTrue(loc.isCustomFunctions(), "Yes on the Reset question reset the train before Save");

        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> !loc.isCustomFunctions(), WAIT),
            "Save after Yes on the Reset question left the train customized");

        assertTrue(loc.getLocalFunctionImageURLs().isEmpty(), "Save after Yes on the Reset question left a picture on a function");

        assertTrue(Components.waitFor(() -> shows(button(F), currentIcon(F)), WAIT),
            "the button does not show the icon its function type gives after Reset");
    }

    // The window

    /** Makes the train the one on show, as choosing it on the keyboard does. */
    private static void showTheTrain() throws Exception
    {
        MainWindow.showOnKeyA(ui, loc);

        // Rendered once its function buttons are enabled and on screen
        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> button(F).isEnabled() && button(F).isShowing()), WAIT),
            "precondition: the function buttons did not come up");
    }

    private static JToggleButton button(int function)
    {
        return MainWindow.part(ui, "F" + function);
    }

    /** Edit Functions... from the menu of a right click on this door, and the window it opens. */
    private static void editFunctionsFrom(Component door)
    {
        SettingsWindow.fromTheLocomotiveMenu(door, I18n.t("loc.ui.menuEditFunctions"));

        Components.waitFor(() -> SettingsWindow.showing() != null, WAIT);
    }

    /** Opens the key's menu and chooses an item of it. */
    private static void choose(String item) throws Exception
    {
        Mouse.choose(keyMenuItem(item));
    }

    /** Opens the key's menu and finds an item in it. */
    private static JMenuItem keyMenuItem(String item) throws Exception
    {
        JPopupMenu menu = SettingsWindow.rightClickKey(MainWindow.key(ui, KeyEvent.VK_A));

        assertNotNull(menu, "a right click on the key opened no menu");

        JMenuItem found = (JMenuItem) Components.withText(menu, item);

        assertNotNull(found, "the key's menu has no \"" + item + "\"");

        return found;
    }

    /** The right-click on a function's button, and the window it opens. */
    private static void openTheTab(int function) throws Exception
    {
        editFunctionsFrom(button(function));

        assertNotNull(SettingsWindow.awaited(), "Edit Functions... from F" + function + " opened no window");

        // Its icons load after it opens, and choosing one before they have replaced the list is lost
        Components.settle();
        Components.settle();
    }

    private static boolean saved(int function)
    {
        boolean[] preset = loc.getPreferredFunctions();

        return preset != null && preset.length > function && preset[function];
    }

    // Pictures

    /** What the window itself loads for a function's current icon: the same picture the button shows. */
    private static Image currentIcon(int function)
    {
        return MainWindow.call(ui, "getLocImage", loc.getFunctionIconUrl(function, loc.getFunctionType(function),
            model.isCS3() || !model.getNetworkCommState(), true), LocomotiveFunctionsTab.BUTTON_ICON_WIDTH);
    }

    private static boolean shows(JToggleButton button, Image picture)
    {
        return Components.onTheEventThread(() ->
            button.getIcon() instanceof ImageIcon && ((ImageIcon) button.getIcon()).getImage() == picture);
    }

    /** Whether the middle of the button's icon is this color. */
    private static boolean centerIs(JToggleButton button, Color color)
    {
        return Components.onTheEventThread(() ->
        {
            if (!(button.getIcon() instanceof ImageIcon)) return false;

            Image image = ((ImageIcon) button.getIcon()).getImage();

            BufferedImage read = new BufferedImage(image.getWidth(null), image.getHeight(null), BufferedImage.TYPE_INT_ARGB);

            java.awt.Graphics2D g = read.createGraphics();

            g.drawImage(image, 0, 0, null);
            g.dispose();

            return read.getRGB(read.getWidth() / 2, read.getHeight() / 2) == color.getRGB();
        });
    }
}
