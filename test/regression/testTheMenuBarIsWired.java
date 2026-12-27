package regression;

import java.awt.Component;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.ButtonGroup;
import javax.swing.DefaultButtonModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.gui.HoverTooltips;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.AboutPanel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Menus;
import support.ProgramConstants;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.Scenario;
import support.SettingsWindow;

/**
 * The main window's menu bar as the owner's answers to the menu review arrange it (
 * FR-198 for the Central Station menu not built): every item that moved, was renamed or is new does what it did before,
 * or what the answer says it does now, found by its text in the real menu bar and clicked.
 *
 * One window over the live snapshot for the class, in the run's own preference node; each claim puts back what it sets.
 */
public class testTheMenuBarIsWired
{
    private static final long PATIENCE_MS = 20000;

    /** What a grayed item reads as, after its text. */
    private static final String GRAY = " [gray]";

    private static final SandboxedWindow WINDOW = new SandboxedWindow();
    private static TrainControlUI ui;
    private static String recentWas;

    /** Each Preferences row's setting as it was before the class stored a value away from its default. */
    private static final Map<String, String> settingsWere = new LinkedHashMap<>();

    @BeforeClass(timeOut = 180000)
    public static void setUpClass() throws Exception
    {
        Display.needed("the menu bar is part of the window, and the window needs a display");

        recentWas = prefs().get(Preference.RECENT_LAYOUTS.key, null);

        // No other layout recorded: an earlier class in the run may have recorded one, which would be listed.
        prefs().put(Preference.RECENT_LAYOUTS.key, "");

        // Every Preferences row stored away from its default before the window reads it, so an item that shows its
        // default whatever is stored fails: a checkbox the opposite of its default, a radio group its last row's value.
        for (Object[] row : preferences())
        {
            String preference = (String) row[1];

            if (!settingsWere.containsKey(preference)) settingsWere.put(preference, prefs().get(preference, null));

            if (row[2] instanceof Boolean) prefs().putBoolean(preference, !(Boolean) row[2]);
            else prefs().putInt(preference, (Integer) row[2]);
        }

        WINDOW.hold(LayoutSandbox.open(Scenario.folderFor("live-snapshot")));

        ui = WINDOW.hold(SandboxedWindow.openSettled());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        MainWindow.openPagesWith(null);
        MainWindow.findRelease(null);

        try
        {
            Questions.closeAll();

            WINDOW.close();
        }
        finally
        {
            putBack(Preference.RECENT_LAYOUTS.key, recentWas);

            settingsWere.forEach(testTheMenuBarIsWired::putBack);
        }
    }

    /**
     * Each menu reads as the answers arrange it: the menu review's inventory changed only as they say, nothing
     * reachable before is lost, and nothing is there twice.
     *
     * MUTATION: leave `arrangeMainMenus` out of the constructor (Utilities and the old Preferences order are back).
     */
    @Test(timeOut = 120000)
    public void testEachMenuReadsAsTheAnswersArrangeIt() throws Exception
    {
        // Sync joins the function read in Locomotives; Check for Renamed Locomotives is gone, as Sync asks (FR-220)
        assertEquals(read(menu("ui.main.toolbar.file")), keys("ui.main.toolbar.changeIP",
            "---", "ui.main.toolbar.backupData", "ui.main.toolbar.restoreData", "---", "ui.main.toolbar.exportLog", "---",
            "ui.main.toolbar.exit"), "File");

        assertEquals(read(menu("ui.main.toolbar.locomotives")), keys("ui.main.toolbar.quickFindLoc",
            "ui.main.toolbar.browseDatabase", "ui.main.toolbar.addLoc", "---", "ui.main.toolbar.turnOffFunctions",
            "ui.main.toolbar.turnOnLights", "---", "ui.main.toolbar.syncDBWithCS", "ui.main.toolbar.syncFullFunctionState",
            "---", "ui.main.toolbar.exportToCSV", "ui.main.toolbar.importFromCSV"),
            "Locomotives");

        List<String> layouts = keys("ui.main.toolbar.openLayout", "ui.main.toolbar.recentLayouts", "ui.main.toolbar.managePages",
            "ui.main.toolbar.createLayout", "---");

        layouts.add(0, I18n.f("ui.main.toolbar.headingInUse", I18n.t("ui.main.toolbar.headingLocalLayout")) + GRAY);
        layouts.set(2, layouts.get(2) + " >");
        layouts.add(I18n.t("ui.main.toolbar.headingCentralStationLayout") + GRAY);

        // Never connected in a test, so the three Central Station items are grayed.
        for (String key : new String[] {"ui.main.toolbar.switchToCSLayout", "ui.main.toolbar.downloadCSLayout",
            "ui.main.toolbar.openCS3WebApp"})
        {
            layouts.add(I18n.t(key) + GRAY);
        }

        layouts.addAll(keys("---", "layout.ui.menuExportActiveDiagram"));

        assertEquals(read(menu("ui.main.toolbar.layouts")), layouts, "Layouts");

        assertEquals(read(submenu(menu("ui.main.toolbar.layouts"), "ui.main.toolbar.recentLayouts")),
            Arrays.asList(I18n.t("ui.main.toolbar.noOtherLayouts") + GRAY, "---",
                I18n.t("ui.main.toolbar.showCurrentLayoutFolder")), "Layouts > Recent Layouts, with no other layout");

        JMenu preferences = menu("ui.main.toolbar.preferences");

        List<String> top = keys("ui.main.toolbar.winOnTop", "ui.main.toolbar.rememberWindowLoc",
            "ui.main.toolbar.hideRightClickTips", "---");

        for (String key : new String[] {"ui.main.toolbar.locControl", "ui.main.toolbar.trackDiagramPreferences",
            "autolayout.ui.tabAutonomy", "ui.main.toolbar.startup", "ui.main.toolbar.debug"})
        {
            top.add(I18n.t(key) + " >");
        }

        assertEquals(read(preferences), top, "Preferences (Debug is there because the class runs in debug)");

        List<String> control = keys("ui.main.toolbar.slidersChangeActiveLoc", "ui.main.toolbar.showKeyboardControlHints",
            "ui.main.toolbar.activeLocInPopupTitles", "ui.main.toolbar.showPagesAsTabs", "ui.main.toolbar.showPageNumbers",
            "---", "ui.main.toolbar.qwertyKeyboard", "ui.main.toolbar.qwertzKeyboard", "ui.main.toolbar.azertyKeyboard");

        control.add(6, I18n.t("ui.main.toolbar.headingKeyboardLayout") + GRAY);

        assertEquals(read(submenu(preferences, "ui.main.toolbar.locControl")), control, "Preferences > Locomotive Control");

        assertEquals(read(submenu(preferences, "ui.main.toolbar.trackDiagramPreferences")),
            keys("ui.main.toolbar.showAddresses"), "Preferences > Track Diagram");

        assertEquals(read(submenu(preferences, "autolayout.ui.tabAutonomy")), keys(
            "autolayout.ui.tabAutonomyEnhancedValidation", "autolayout.ui.tabAutonomyCountLaterSensors", "---",
            "autolayout.ui.menuShowInactiveLabels",
            "ui.main.toolbar.greyStationLabels", "ui.main.toolbar.restrictionArrows", "ui.main.toolbar.allowedDirections"),
            "Preferences > Autonomy");

        List<String> startup = keys("ui.main.toolbar.powerOn", "ui.main.toolbar.powerOff", "ui.main.toolbar.doNothing",
            "---", "ui.main.toolbar.loadAutonomy", "---", "ui.main.toolbar.checkForUpdates");

        startup.add(0, I18n.t("ui.main.toolbar.headingTrackPowerAtStartup") + GRAY);

        assertEquals(read(submenu(preferences, "ui.main.toolbar.startup")), startup, "Preferences > Startup");

        // Download Update is there, hidden, until a check finds a release.
        assertEquals(read(menu("ui.main.toolbar.help")), keys("ui.main.userGuide", "ui.menu.autonomyGuide", "---",
            "ui.main.checkForUpdatesNow", "ui.main.viewReleases", "---", "ui.main.aboutReadme"), "Help");
    }

    /**
     * The items that moved or were renamed are the same items, so each reaches the handler it reached before: the
     * generated block's listener, or the hand-built one, travels with the item.
     *
     * MUTATION: build Locomotive Database... as a new item in `arrangeMainMenus` (with the same text) instead of
     * moving `viewDatabaseMenuItem`, and its row fails.
     */
    @Test(dataProvider = "movedItems", timeOut = 60000)
    public void testAMovedItemIsTheSameDoor(String[] path, String field) throws Exception
    {
        JMenuItem found = itemAt(path);

        assertNotNull(found, "no item " + Arrays.toString(path));

        assertSame(found, MainWindow.part(ui, field), String.join(" > ", path) + " is not the item "
            + field + " was, so it does not reach that item's handler");
    }

    /** A row: the item's path of keys from the menu bar ("ui.main.toolbar." left off), then the field it was. */
    @DataProvider
    public static Object[][] movedItems()
    {
        return rows("file>changeIP changeIPMenuItem; file>backupData backupDataMenuItem; file>restoreData restoreDataMenuItem;"
            + " locomotives>quickFindLoc quickFindMenuItem; locomotives>browseDatabase viewDatabaseMenuItem;"
            + " locomotives>addLoc addLocomotiveMenuItem; locomotives>turnOffFunctions turnOffFunctionsMenuItem;"
            + " locomotives>turnOnLights turnOnLightsMenuItem; locomotives>syncFullFunctionState syncFullLocStateMenuItem;"
            + " locomotives>syncDBWithCS syncMenuItem; locomotives>exportToCSV exportLocsToCSVMenuItem;"
            + " layouts>createLayout initializeLocalLayoutMenuItem; layouts>downloadCSLayout downloadCSLayoutMenuItem;"
            + " layouts>recentLayouts>showCurrentLayoutFolder showCurrentLayoutFolderMenuItem;"
            + " preferences>locControl>slidersChangeActiveLoc slidersChangeActiveLocMenuItem;"
            + " preferences>locControl>qwertyKeyboard keyboardQwertyMenuItem;"
            + " preferences>locControl>qwertzKeyboard keyboardQwertzMenuItem;"
            + " preferences>locControl>azertyKeyboard keyboardAzertyMenuItem;"
            + " preferences>trackDiagramPreferences layoutMenuItem; preferences>startup startupToolbarMenu;"
            + " preferences>startup>powerOn powerOnStartup; preferences>startup>powerOff powerOffStartup;"
            + " preferences>startup>doNothing powerNoChangeStartup; help>ui.main.viewReleases viewReleasesMenuItem;"
            + " help>ui.main.aboutReadme aboutMenuItem");
    }

    /**
     * Quick Find Locomotive..., Locomotive Database... and Add Locomotive... show their keys on the right, taken from
     * the window's shortcut table, and have no tooltip that only named the key; the menu does not act on the key a
     * second time, as the table already does.
     *
     * MUTATION: drop the "none" binding in `showShortcut`, and a Control+D the window's bindings see clicks the item.
     */
    @Test(timeOut = 60000)
    public void testTheShortcutsShowAndActOnlyThroughTheTable() throws Exception
    {
        String[][] rows = {{"ui.main.toolbar.quickFindLoc", "find a locomotive"},
            {"ui.main.toolbar.browseDatabase", "choose a locomotive"}, {"ui.main.toolbar.addLoc", "add a locomotive"}};

        JMenuBar bar = Components.onTheEventThread(ui::getJMenuBar);

        // What the window's key handling asks of its menu bar for a key no component took (Swing's KeyboardManager);
        // asked directly, as a test window may not be the one on screen.
        Method bindings = Reflect.method(JMenuBar.class, "processKeyBinding", KeyStroke.class, KeyEvent.class, int.class,
            boolean.class);

        for (String[] row : rows)
        {
            JMenuItem item = itemAt(new String[] {"ui.main.toolbar.locomotives", row[0]});

            KeyStroke keys = TrainControlUI.KeyShortcuts.named(row[1]).stroke();

            assertEquals(item.getAccelerator(), keys, row[0] + " does not show the table's keys for \"" + row[1] + "\"");

            assertNull(item.getToolTipText(), row[0] + " still has a tooltip");

            final int[] clicked = new int[1];

            ActionListener counting = e -> clicked[0]++;

            // Taken off before the key, so the item's own handler is not run if the mutation clicks it.
            ActionListener[] own = item.getActionListeners();

            Components.run(() ->
            {
                for (ActionListener each : own) item.removeActionListener(each);

                item.addActionListener(counting);

                bindings.invoke(bar, keys, new KeyEvent(ui.getRootPane(), KeyEvent.KEY_PRESSED,
                    System.currentTimeMillis(), keys.getModifiers(), keys.getKeyCode(), KeyEvent.CHAR_UNDEFINED),
                    JComponent.WHEN_IN_FOCUSED_WINDOW, true);

                item.removeActionListener(counting);

                for (ActionListener each : own) item.addActionListener(each);
            });

            assertEquals(clicked[0], 0, row[0] + " acted on " + keys + " itself: with the table, the key acts twice");
        }
    }

    /**
     * File > Change Central Station IP Address... asks with the stored address filled in, a gray line saying where the
     * address is found (D536); OK stores what was typed and says it is used from the next start; Cancel changes nothing.
     *
     * MUTATION: put back the old handler body (it erases the address without asking), or drop the gray line.
     */
    @Test(timeOut = 120000)
    public void testChangeCentralStationAddressAsksAndStores() throws Exception
    {
        String was = prefs().get(Preference.CENTRAL_STATION_IP.key, null);

        try
        {
            prefs().put(Preference.CENTRAL_STATION_IP.key, "192.168.1.50");

            JMenuItem item = itemAt(new String[] {"ui.main.toolbar.file", "ui.main.toolbar.changeIP"});

            final String[] shown = new String[1];

            List<Answering.Question> asked = Menus.choose(item, message ->
            {
                if (!message.equals(I18n.t("ui.main.promptCentralStationAddress") + "\n"
                    + I18n.t("ui.hintCentralStationIp"))) return null;

                Questions.inTheQuestion(JTextField.class, field -> true, field -> shown[0] = field.getText());

                return Answering.type("192.168.1.60");
            }, 2);

            assertEquals(shown[0], "192.168.1.50", "the question does not start from the stored address");

            assertEquals(prefs().get(Preference.CENTRAL_STATION_IP.key, null), "192.168.1.60", "OK did not store the address");

            assertEquals(asked.get(1).message, I18n.t("ui.main.infoAddressFromNextStart"), "OK did not say when it applies");

            Menus.choose(item, message -> Answering.pressAt(1), 1);

            assertEquals(prefs().get(Preference.CENTRAL_STATION_IP.key, null), "192.168.1.60", "Cancel changed the address");
        }
        finally
        {
            putBack(Preference.CENTRAL_STATION_IP.key, was);
        }
    }

    /**
     * While a run would refuse them, the File and Locomotives items that touch the database or the Central Station are
     * grayed with the refusal's own sentence, and lit again with their own tooltips after it.
     *
     * MUTATION: leave out `greyWhatARunRefuses` on the File and Locomotives menus.
     */
    @Test(timeOut = 120000)
    public void testWhatARunRefusesIsGrayedWithItsReason() throws Exception
    {
        String[][] items = {{"ui.main.toolbar.locomotives", "ui.main.toolbar.syncDBWithCS"},
            {"ui.main.toolbar.locomotives", "ui.main.toolbar.addLoc"},
            {"ui.main.toolbar.locomotives", "ui.main.toolbar.importFromCSV"},
            {"ui.main.toolbar.locomotives", "ui.main.toolbar.syncFullFunctionState"}};

        String[] restore = {"ui.main.toolbar.file", "ui.main.toolbar.restoreData"};

        String restoreTip = itemAt(restore).getToolTipText();

        duringARun(() ->
        {
            for (String[] each : items)
            {
                JMenuItem item = itemAt(each);

                assertFalse(item.isEnabled(), each[1] + " is live while a run would refuse it");

                assertEquals(plain(item.getToolTipText()), plain(I18n.t("autolayout.ui.errorCannotEditLocomotivesWhileRunning")),
                    each[1] + " does not say the refusal's reason");
            }

            JMenuItem item = itemAt(restore);

            assertFalse(item.isEnabled(), "Restore from Backup... is live while a run holds the setup");

            assertEquals(plain(item.getToolTipText()), plain(I18n.t("ui.main.errorNoEditsWhileRunning")),
                "Restore from Backup... does not say the refusal's reason");
        });

        for (String[] each : items) assertTrue(itemAt(each).isEnabled(), each[1] + " stays grayed after the run");

        assertTrue(itemAt(restore).isEnabled(), "Restore from Backup... stays grayed after the run");

        assertEquals(itemAt(restore).getToolTipText(), restoreTip, "Restore from Backup... did not get its tooltip back");
    }

    /**
     * An item a sync or a functions command grays while it works, and a run grays too, is lit once both are over,
     * whichever ends first: the menu works the item out from both each time, so neither gives back a state saved
     * while the other held it.
     *
     * MUTATION: in `greyWhatARunRefuses`, give Sync Database w/ Central Station `LayoutMenus.greyForTheRun(...,
     * owned=true)` again, and have `setLocomotiveWorkInFlight` set it directly; saved off at the run's first opening,
     * it stays gray after the run.
     */
    @Test(timeOut = 120000)
    public void testAnItemFreedDuringARunIsLitAfterIt() throws Exception
    {
        String[] sync = {"ui.main.toolbar.locomotives", "ui.main.toolbar.syncDBWithCS"};

        try
        {
            duringARun(() ->
            {
                // A sync under way as the run's first opening of the menu sees it, ending before the run does
                locomotiveWork(true);

                assertFalse(itemAt(sync).isEnabled(), "precondition: Sync Database is live during a sync and a run");

                locomotiveWork(false);

                assertFalse(itemAt(sync).isEnabled(), "Sync Database is live while a run would refuse it");
            });
        }
        finally
        {
            locomotiveWork(false);
        }

        assertTrue(itemAt(sync).isEnabled(), "Sync Database stays gray after the run, kept from the sync it outlived");

        for (String key : new String[] {"ui.main.toolbar.syncFullFunctionState", "ui.main.toolbar.turnOffFunctions",
            "ui.main.toolbar.turnOnLights"})
        {
            assertTrue(itemAt(new String[] {"ui.main.toolbar.locomotives", key}).isEnabled(), key + " stays gray");
        }
    }

    /**
     * Control+D, the Add Locomotive... shortcut, goes through the item's own door: while a run would refuse it, the key
     * says the refusal's sentence and opens nothing, as the grayed item would.
     *
     * MUTATION: point the "add a locomotive" shortcut row back at `openAddLocomotive`.
     */
    @Test(timeOut = 120000)
    public void testControlDWaitsForARunAsItsItemDoes() throws Exception
    {
        // The row the window's key handler picks for Control+D, run as it runs it; a dispatched key reaches the handler
        // only through the focus owner, which a test window may not have.
        final TrainControlUI.KeyShortcuts.Row row = TrainControlUI.KeyShortcuts.choose(KeyEvent.VK_D,
            InputEvent.CTRL_DOWN_MASK, MainWindow.<Map<Integer, ?>>part(ui, "buttonMapping"));

        assertEquals(row.name(), "add a locomotive", "precondition: Control+D is another shortcut");

        final KeyEvent press = new KeyEvent(ui.getRootPane(), KeyEvent.KEY_PRESSED, System.currentTimeMillis(),
            InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_D, KeyEvent.CHAR_UNDEFINED);

        duringARun(() ->
        {
            try (Answering answering = Answering.start(message -> null))
            {
                SwingUtilities.invokeLater(() -> Reflect.call(TrainControlUI.KeyShortcuts.Row.class, row, "run", ui, press));

                assertTrue(answering.awaitAsked(1, 5000), "Control+D said nothing while a run would refuse it");

                assertEquals(answering.asked().get(0), I18n.t("autolayout.ui.errorCannotEditLocomotivesWhileRunning"),
                    "Control+D did not say the refusal's sentence");

                Components.settle();

                assertNull(SettingsWindow.showing(), "Control+D opened Add Locomotive while a run would refuse it");
            }
        });
    }

    /** Runs `claim` while Return Home stages a train, a run to every door that asks. */
    private static void duringARun(Components.Action claim) throws Exception
    {
        final Layout railway = ui.getModel().getAutoLayout();

        assertNotNull(railway, "precondition: no autonomy setup to run");

        try
        {
            railway.setStagingInProgress(true);

            assertTrue(ui.getModel().isAutonomyRunning(), "precondition: the run is not seen");

            claim.run();
        }
        finally
        {
            railway.setStagingInProgress(false);
        }
    }

    /** Says that a sync or a functions command works on the locomotives, or that it is over. */
    private static void locomotiveWork(boolean underWay)
    {
        Components.run(() -> MainWindow.call(ui, "setLocomotiveWorkInFlight", underWay));
    }

    /**
     * Grayed Download Central Station Layout Files... on this computer's layout says "Switch to the Central Station
     * layout first." on one line in every language, at 100% and at 125% scaling (the tooltip font and the width a
     * tooltip line holds both 25% larger).
     *
     * MUTATION: put back ", then download its files" in the English bundle, and it wraps.
     */
    @Test
    public void testTheDownloadReasonIsOneLine() throws Exception
    {
        Font font = UIManager.getFont("ToolTip.font");

        int width = ProgramConstants.integer(TooltipText.class, "TOOLTIP_WIDTH");

        Graphics2D scratch = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();

        List<String> tooWide = new ArrayList<>();

        try
        {
            for (String language : LANGUAGES)
            {
                String text = valueIn(language, "ui.main.toolbar.tooltip.downloadNeedsCSLayout");

                // At 125% the font and the width a line holds (`wrappingWidth`, by the screen's dots per inch) both grow.
                for (float scale : new float[] {1f, 1.25f})
                {
                    int wide = scratch.getFontMetrics(font.deriveFont(font.getSize2D() * scale)).stringWidth(text);

                    if (wide > Math.round(width * scale))
                    {
                        tooWide.add("\"" + text + "\" (messages" + language + ") is " + wide + " px at " + scale
                            + "x, wider than the " + Math.round(width * scale) + " px a tooltip line holds");
                    }
                }
            }
        }
        finally
        {
            scratch.dispose();
        }

        assertTrue(tooWide.isEmpty(), "the Download reason wraps: " + tooWide);
    }

    /**
     * Layouts marks the heading of the layout in use, and the grayed items say why: on this computer's layout, Switch,
     * Download and Open CS3 Web App say what they need and Recent Layouts says there is no other layout; on a Central
     * Station layout the other heading is marked, Switch is in use, Edit/Add Pages... says only local files can be
     * edited, and there is no layout folder to show.
     *
     * MUTATION: leave out the `sayWhy` calls in `repaintPathLabel` and `applyLayoutEditingAvailability`.
     */
    @Test(timeOut = 120000)
    public void testTheLayoutsMenuSaysWhatIsInUseAndWhyItemsAreGray() throws Exception
    {
        JMenu layouts = menu("ui.main.toolbar.layouts");

        read(layouts);

        assertTip(layouts, "ui.main.toolbar.switchToCSLayout", "ui.main.toolbar.tooltip.centralStationNotConnected");
        assertTip(layouts, "ui.main.toolbar.downloadCSLayout", "ui.main.toolbar.tooltip.downloadNeedsCSLayout");
        assertTip(layouts, "ui.main.toolbar.openCS3WebApp", "ui.main.toolbar.tooltip.needsCS3");

        assertTrue(submenu(layouts, "ui.main.toolbar.recentLayouts").isEnabled(), "Recent Layouts is grayed with no"
            + " other layout");

        String folder = prefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, null);

        try
        {
            // What switching to a Central Station layout stores, as testTheOldAutonomyTabIsGone does.
            prefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

            ui.repaintPathLabel();

            Components.drain(4);

            List<String> read = read(menu("ui.main.toolbar.layouts"));

            assertTrue(read.contains(I18n.f("ui.main.toolbar.headingInUse",
                I18n.t("ui.main.toolbar.headingCentralStationLayout")) + GRAY), "the Central Station heading is not"
                + " marked in use: " + read);

            assertTrue(read.contains(I18n.t("ui.main.toolbar.headingLocalLayout") + GRAY), "the local heading is"
                + " still marked: " + read);

            assertTip(layouts, "ui.main.toolbar.switchToCSLayout", "ui.main.toolbar.tooltip.alreadyInUse");
            assertTip(layouts, "ui.main.toolbar.managePages", "layout.ui.errorEditingOnlySupportedForLocalFiles");

            assertFalse(read(submenu(layouts, "ui.main.toolbar.recentLayouts")).contains(
                I18n.t("ui.main.toolbar.showCurrentLayoutFolder")), "a Central Station layout offers a layout folder");
        }
        finally
        {
            putBack(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, folder);

            ui.repaintPathLabel();

            Components.drain(4);

            menu("ui.main.toolbar.layouts");
        }
    }

    /**
     * Every Preferences checkbox and radio shows the choice stored before the window was built, never its default (see
     * `setUpClass`), and, ticked, stores it under the same preference as before; ticked back, the choice is back
     * (headings, names and order changed, the stored preferences did not).  Echo Sent Commands is left out: an
     * unattended run never stores it.
     *
     * MUTATION: point Startup's Off at `AUTO_POWER_ON` 2 (Leave as It Was's value), or have Remember Window Location
     * start unticked whatever is stored, and that row fails.
     */
    @Test(dataProvider = "preferences", timeOut = 60000)
    public void testAPreferenceStoresWhatItShows(String[] path, String preference, Object onValue) throws Exception
    {
        final JMenuItem item = itemAt(path);

        String name = String.join(" > ", path);

        String before = prefs().get(preference, null);

        try
        {
            if (item instanceof JRadioButtonMenuItem)
            {
                JMenuItem chosen = selectedIn((JRadioButtonMenuItem) item);

                // Shows what is stored: the radio of the stored value is the chosen one.
                assertEquals(item.isSelected(), prefs().getInt(preference, 0) == (Integer) onValue, name
                    + " does not show the stored choice");

                Components.run(() -> item.doClick(0));

                assertTrue(item.isSelected(), name + " is not chosen once clicked");
                assertEquals(prefs().get(preference, null), String.valueOf(onValue), name + " stored the wrong choice");

                if (chosen != null && chosen != item) Components.run(() -> chosen.doClick(0));
            }
            else
            {
                // Shows what is stored, read with the window's own default for a choice never made.
                assertEquals(item.isSelected(), prefs().getBoolean(preference, (Boolean) onValue), name
                    + " does not show the stored choice");

                boolean was = item.isSelected();

                Components.run(() -> item.doClick(0));

                assertEquals(prefs().getBoolean(preference, !was), !was, name + " did not store its new tick");

                Components.run(() -> item.doClick(0));

                assertEquals(prefs().getBoolean(preference, was), was, name + " did not store its tick taken back");
            }
        }
        finally
        {
            putBack(preference, before);
        }
    }

    /**
     * Show Keyboard Control Hints shows the keyboard's key hints ticked and hides them unticked; Show Menu Bar does the
     * same for the menu bar, except that menus in the title bar, where it is hidden, always show (OB-484).  Each is set
     * both ways, never toggled, and put back.
     *
     * MUTATION: have `displayKeyboardHints` ignore its argument and show the hints, and this fails.
     */
    @Test(timeOut = 60000)
    public void testTheHintsAndMenuBarSwitchesShowAndHideThem() throws Exception
    {
        final AbstractButton hints = MainWindow.part(ui, "showKeyboardHintsMenuItem");
        final AbstractButton bar = MainWindow.part(ui, "toggleMenuBar");
        final Component keys = MainWindow.part(ui, "PrimaryControls");
        final Component menus = ui.getJMenuBar();

        String hintsWere = prefs().get(Preference.KEYBOARD_HINTS.key, null);
        String barWas = prefs().get(Preference.MENU_BAR.key, null);

        final boolean hintsShown = Components.onTheEventThread(hints::isSelected);
        final boolean barShown = Components.onTheEventThread(bar::isSelected);
        final boolean hideable = Components.onTheEventThread(bar::isVisible);

        try
        {
            for (boolean on : new boolean[] {false, true})
            {
                tick(hints, on);
                tick(bar, on);

                assertEquals(Components.onTheEventThread(keys::isVisible), (Boolean) on, "Show Keyboard Control Hints, "
                    + (on ? "ticked, hides" : "unticked, shows") + " the keyboard's key hints");
                assertEquals(Components.onTheEventThread(menus::isVisible), (Boolean) (on || !hideable), "Show Menu Bar, "
                    + (on ? "ticked, hides" : "unticked, shows") + " the menu bar" + (hideable ? "" : " in the title bar"));
            }
        }
        finally
        {
            // Each ticked as it was, so the window and the store agree for later claims
            tick(hints, hintsShown);
            tick(bar, barShown);

            putBack(Preference.KEYBOARD_HINTS.key, hintsWere);
            putBack(Preference.MENU_BAR.key, barWas);
        }
    }

    /** Ticks or unticks a checkbox as a click does, whatever it showed before. */
    private static void tick(final AbstractButton item, final boolean on)
    {
        Components.run(() ->
        {
            item.setSelected(!on);
            item.doClick(0);
        });
    }

    /**
     * A row: the item's path, the window's constant for its preference, and for a checkbox the default the window reads
     * it with, for a radio the value it stores.
     */
    @DataProvider
    public static Object[][] preferences() throws Exception
    {
        Object[][] rows = rows("preferences>winOnTop ONTOP_SETTING_PREF true;"
            + " preferences>rememberWindowLoc REMEMBER_WINDOW_LOCATION true;"
            + " preferences>hideRightClickTips HoverTooltips.PREF false;"
            + " preferences>locControl>slidersChangeActiveLoc SLIDER_SETTING_PREF false;"
            + " preferences>locControl>showKeyboardControlHints SHOW_KEYBOARD_HINTS_PREF true;"
            + " preferences>locControl>activeLocInPopupTitles ACTIVE_LOC_IN_TITLE true;"
            + " preferences>locControl>showPagesAsTabs TABS_SETTING_PREF false;"
            + " preferences>locControl>showPageNumbers SHOW_PAGE_NUMBERS false;"
            + " preferences>locControl>qwertyKeyboard KEYBOARD_LAYOUT 0; preferences>locControl>qwertzKeyboard KEYBOARD_LAYOUT 1;"
            + " preferences>locControl>azertyKeyboard KEYBOARD_LAYOUT 2;"
            + " preferences>trackDiagramPreferences>showAddresses LAYOUT_SHOW_ADDRESSES false;"
            + " preferences>autolayout.ui.tabAutonomy>autolayout.ui.tabAutonomyEnhancedValidation ENHANCED_PATH_VALIDATION true;"
            + " preferences>autolayout.ui.tabAutonomy>autolayout.ui.tabAutonomyCountLaterSensors Preference.COUNT_LATER_SENSORS"
            + " false;"
            + " preferences>autolayout.ui.tabAutonomy>autolayout.ui.menuShowInactiveLabels Preference.INACTIVE_LABELS"
            + " true; preferences>autolayout.ui.tabAutonomy>greyStationLabels Preference.GRAY_STATION_LABELS true;"
            + " preferences>autolayout.ui.tabAutonomy>restrictionArrows Preference.RESTRICTION_ARROWS true;"
            + " preferences>autolayout.ui.tabAutonomy>allowedDirections Preference.ALLOWED_DIRECTIONS false;"
            + " preferences>startup>powerOn AUTO_POWER_ON 0; preferences>startup>powerOff AUTO_POWER_ON 1;"
            + " preferences>startup>doNothing AUTO_POWER_ON 2; preferences>startup>loadAutonomy AUTO_LOAD_AUTONOMY true;"
            + " preferences>startup>checkForUpdates CHECK_FOR_UPDATES true");

        for (Object[] row : rows)
        {
            row[1] = "HoverTooltips.PREF".equals(row[1]) ? HoverTooltips.PREF : constant((String) row[1]);

            String value = (String) row[2];

            row[2] = value.matches("\\d+") ? (Object) Integer.valueOf(value)
                : (Object) Boolean.valueOf(value);
        }

        return rows;
    }

    /** One row per ";": its path of keys (">"; "ui.main.toolbar." where a key has no dot), then its other words. */
    private static Object[][] rows(String table)
    {
        String[] lines = table.split(";");

        Object[][] rows = new Object[lines.length][];

        for (int i = 0; i < lines.length; i++)
        {
            String[] words = lines[i].trim().split(" ");
            String[] path = words[0].split(">");

            for (int k = 0; k < path.length; k++) if (!path[k].contains(".")) path[k] = "ui.main.toolbar." + path[k];

            rows[i] = new Object[words.length];
            rows[i][0] = path;

            System.arraycopy(words, 1, rows[i], 1, words.length - 1);
        }

        return rows;
    }

    /** A constant of the window or a class above it, by name, private ones included; or a `Preference` entry's key. */
    private static Object constant(String name)
    {
        if (name.startsWith("Preference.")) return Preference.valueOf(name.substring("Preference.".length())).key;

        for (Class<?> type = TrainControlUI.class; type != null; type = type.getSuperclass())
        {
            try
            {
                return Reflect.field(type, name).get(null);
            }
            catch (ReflectiveOperationException notHere)
            {
                // A class above may declare it
            }
        }

        throw new IllegalStateException("the window has no constant " + name);
    }

    /**
     * Help > User Guide opens the Readme, the page About's link opens, and Help > Autonomy Guide the guide the Autonomy
     * menu opens.
     *
     * MUTATION: swap the two URLs in `arrangeHelpMenu`.
     */
    @Test(timeOut = 60000)
    public void testTheGuidesOpenTheirPages() throws Exception
    {
        final List<String> opened = Collections.synchronizedList(new ArrayList<>());

        MainWindow.openPagesWith(opened::add);

        try
        {
            Components.run(() ->
            {
                itemAt(new String[] {"ui.main.toolbar.help", "ui.main.userGuide"}).doClick(0);
                itemAt(new String[] {"ui.main.toolbar.help", "ui.menu.autonomyGuide"}).doClick(0);
            });

            assertEquals(opened, Arrays.asList(AboutPanel.USER_GUIDE_URL, ProgramConstants.get(TrainControlUI.class, "README_URL")),
                "the guides open the wrong pages");
        }
        finally
        {
            MainWindow.openPagesWith(null);
        }
    }

    /**
     * Help > Check for Updates Now runs the start-up check: a newer release shows Download Update and says how to get
     * it; the release in use says TrainControl is up to date.
     *
     * MUTATION: drop the message in `checkForUpdate` (`asked` ignored), and nothing is said.
     */
    @Test(timeOut = 120000)
    public void testCheckForUpdatesNowSaysWhatItFound() throws Exception
    {
        JMenuItem download = MainWindow.part(ui, "downloadUpdateMenuItem");
        JMenuItem releases = MainWindow.part(ui, "viewReleasesMenuItem");
        JMenu help = MainWindow.menu(ui, "ui.main.toolbar.help");

        String releasesWas = releases.getText();
        String helpWas = help.getText();
        String urlWas = MainWindow.part(null, "UPDATE_URL");

        JMenuItem item = itemAt(new String[] {"ui.main.toolbar.help", "ui.main.checkForUpdatesNow"});

        try
        {
            MainWindow.findRelease(() -> release("TrainControl v99.0.0"));

            assertEquals(Menus.choose(item, message -> null, 1).get(0).message, I18n.f("ui.main.infoUpdateFound", "99.0.0",
                I18n.t("ui.main.downloadUpdate"), I18n.t("ui.main.toolbar.help")), "a newer release is not said");

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(download::isVisible), PATIENCE_MS),
                "Download Update is not shown for a newer release");

            MainWindow.findRelease(() -> release("TrainControl v" + MarklinControlStation.RAW_VERSION));

            assertEquals(Menus.choose(item, message -> null, 1).get(0).message, I18n.f("ui.main.infoUpToDate",
                MarklinControlStation.RAW_VERSION), "the release in use is not called up to date");
        }
        finally
        {
            MainWindow.findRelease(null);
            MainWindow.set(null, "UPDATE_URL", urlWas);

            Components.run(() ->
            {
                download.setVisible(false);
                releases.setText(releasesWas);
                help.setText(helpWas);
            });
        }
    }

    /**
     * Help > About TrainControl opens the About box, as About / Readme did.
     *
     * MUTATION: empty `aboutMenuItemActionPerformed`.
     */
    @Test(timeOut = 60000)
    public void testAboutTrainControlOpensTheAboutBox() throws Exception
    {
        JMenuItem item = itemAt(new String[] {"ui.main.toolbar.help", "ui.main.aboutReadme"});

        assertEquals(Menus.choose(item, message -> null, 1).get(0).title, I18n.t("ui.about"),
            "About TrainControl showed another box");
    }

    /**
     * The Layout tab's All button, after S, M and L, pops up every page, as Layouts > Pop-up all Layout Pages did;
     * the menu item is gone (the census claim).
     *
     * MUTATION: wire the button to `layoutNewWindowActionPerformed` (one page) instead.
     */
    @Test(timeOut = 120000)
    public void testTheAllButtonPopsUpEveryPage() throws Exception
    {
        JButton all = Components.named(ui, "popUpAllButton", JButton.class);

        assertNotNull(all, "the Layout tab has no All button");

        assertEquals(all.getText(), I18n.t("ui.main.allLayoutsButton"));

        JButton large = MainWindow.part(ui, "layoutNewWindow");

        assertSame(all.getParent(), large.getParent(), "All is not beside L");

        int pages = ui.getModel().getLayoutList().size();

        assertTrue(pages > 1, "precondition: one page cannot tell All from one");

        try
        {
            Components.press(all);

            assertTrue(Components.waitFor(() -> popups().size() == pages, PATIENCE_MS), "All popped up " + popups().size()
                + " of " + pages + " pages");
        }
        finally
        {
            closePopups();
        }
    }

    /**
     * The Layout tab's S, M and L buttons open their own sizes after the language changes while the window is up: the
     * size is not looked up by the button's name in the language on show.
     *
     * MUTATION: look Small up as `layoutSizes.get(I18n.t("layout.ui.small"))` again in `smallButtonActionPerformed`.
     */
    @Test(timeOut = 120000)
    public void testTheSizeButtonsOpenTheirSizeInAnotherLanguage() throws Exception
    {
        List<Integer> opened = new ArrayList<>();
        Locale was = I18n.getLocale();

        try
        {
            I18n.setLocale(Locale.GERMAN);

            for (String name : new String[] {"smallButton", "mediumButton", "layoutNewWindow"})
            {
                List<LayoutPopupWindow> before = popups();
                JButton button = MainWindow.part(ui, name);

                try
                {
                    Components.run(button::doClick);
                }
                catch (RuntimeException failed)
                {
                    fail(name + " threw in German: " + failed);
                }

                assertTrue(Components.waitFor(() -> popups().size() > before.size(), PATIENCE_MS),
                    name + " opened no window in German");

                List<LayoutPopupWindow> now = popups();

                now.removeAll(before);
                opened.add(now.get(0).getLayoutSize());
            }

            assertEquals(opened, Arrays.asList(30, ProgramConstants.integer(TrainControlUI.class, "MEDIUM_TILE_SIZE"), 60), "S, M and L opened these sizes in German");
        }
        finally
        {
            I18n.setLocale(was);

            closePopups();
        }
    }

    /**
     * The All button is as wide as its word and the button's own margins, in every language, so it differs by language;
     * no floor widens it.
     *
     * MUTATION: drop the `MINIMUM_WIDTH` in `installPopUpAllButton`, and the look and feel's floor widens it.
     */
    @Test(timeOut = 120000)
    public void testTheAllButtonIsAsWideAsItsWord() throws Exception
    {
        JButton all = Components.named(ui, "popUpAllButton", JButton.class);

        List<String> wrong = Components.onTheEventThread(() ->
        {
            String was = all.getText();
            List<String> found = new ArrayList<>();

            try
            {
                for (String language : LANGUAGES)
                {
                    String word = valueIn(language, "ui.main.allLayoutsButton");

                    all.setText(word);

                    Insets edge = all.getInsets();
                    int own = all.getFontMetrics(all.getFont()).stringWidth(word) + edge.left + edge.right;

                    if (all.getPreferredSize().width != own)
                    {
                        found.add(word + " (messages" + language + ") is " + all.getPreferredSize().width + " px, not "
                            + own);
                    }
                }
            }
            finally
            {
                all.setText(was);
            }

            return found;
        });

        assertTrue(wrong.isEmpty(), "All is not as wide as its word: " + wrong);
    }

    // ------------------------------------------------------------------------------------------------

    /** The bundles' suffixes, English first. */
    private static final String[] LANGUAGES = java.util.Arrays.stream(support.LanguageFit.BUNDLED)
        .map(each -> "en".equals(each) ? "" : "_" + each).toArray(String[]::new);

    /** A key's value in one language's bundle, read from the source. */
    private static String valueIn(String language, String key) throws IOException
    {
        Properties bundle = new Properties();

        try (InputStream in = new FileInputStream(
            "src/org/traincontrol/resources/messages" + language + ".properties"))
        {
            bundle.load(in);
        }

        return bundle.getProperty(key);
    }

    private static List<LayoutPopupWindow> popups()
    {
        return Components.onTheEventThread(() ->
        {
            List<LayoutPopupWindow> found = new ArrayList<>();

            for (Window each : Window.getWindows())
            {
                if (each instanceof LayoutPopupWindow && each.isShowing()) found.add((LayoutPopupWindow) each);
            }

            return found;
        });
    }

    private static void closePopups()
    {
        Components.run(() -> popups().forEach(Window::dispose));
    }

    /** What the program's page of releases answers for this release. */
    private static JSONObject release(String name)
    {
        return new JSONObject().put("name", name).put("html_url", "https://example.invalid/releases")
            .put("assets", new JSONArray().put(new JSONObject()
                .put("browser_download_url", "https://example.invalid/TrainControl.jar").put("size", 1)));
    }

    private static void assertTip(JMenu menu, String itemKey, String whyKey)
    {
        JMenuItem item = Components.onTheEventThread(() -> child(menu, I18n.t(itemKey)));

        assertNotNull(item, "no " + itemKey);

        assertFalse(item.isEnabled(), "precondition: " + itemKey + " is live");

        assertEquals(plain(item.getToolTipText()), plain(I18n.t(whyKey)), itemKey + " grayed does not say why");
    }

    /** A tooltip's words, without the wrapping's tags and line breaks. */
    private static String plain(String tip)
    {
        return String.valueOf(tip).replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
    }

    /** The item chosen in the group of this one, or null. */
    private static JMenuItem selectedIn(JRadioButtonMenuItem radio)
    {
        ButtonGroup group = ((DefaultButtonModel) radio.getModel()).getGroup();

        if (group == null) return null;

        for (AbstractButton button : Collections.list(group.getElements()))
        {
            if (button.isSelected()) return (JMenuItem) button;
        }

        return null;
    }

    /** A menu of the menu bar by its key, opened, so it is up to date. */
    private static JMenu menu(String key)
    {
        return MainWindow.openMenu(ui, key);
    }

    private static JMenu submenu(JMenu menu, String key)
    {
        JMenuItem found = Components.onTheEventThread(() -> child(menu, I18n.t(key)));

        assertTrue(found instanceof JMenu, menu.getText() + " has no submenu " + key);

        return (JMenu) found;
    }

    /** The item down this path of keys from the menu bar, its menus opened on the way. */
    private static JMenuItem itemAt(String[] path)
    {
        JMenuItem at = menu(path[0]);

        for (int i = 1; i < path.length; i++)
        {
            final JMenuItem in = at;
            final String text = I18n.t(path[i]);

            at = Components.onTheEventThread(() -> child((JMenu) in, text));

            assertNotNull(at, "no " + path[i] + " under " + in.getText());
        }

        return at;
    }

    /** The item of the menu itself that shows and says this, or null. */
    private static JMenuItem child(JMenu menu, String text)
    {
        for (Component each : menu.getMenuComponents())
        {
            if (each instanceof JMenuItem && each.isVisible() && text.equals(((JMenuItem) each).getText()))
            {
                return (JMenuItem) each;
            }
        }

        return null;
    }

    /** What a menu shows, top to bottom: "---" for a divider, " >" after a submenu, " [gray]" after a grayed item. */
    private static List<String> read(JMenu menu)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> shown = new ArrayList<>();

            for (Component each : menu.getMenuComponents())
            {
                if (!each.isVisible()) continue;

                if (each instanceof JSeparator)
                {
                    shown.add("---");

                    continue;
                }

                JMenuItem item = (JMenuItem) each;

                shown.add(item.getText() + (item instanceof JMenu ? " >" : "") + (item.isEnabled() ? "" : GRAY));
            }

            return shown;
        });
    }

    private static List<String> keys(String... keys)
    {
        List<String> texts = new ArrayList<>();

        for (String key : keys) texts.add(key.equals("---") ? key : I18n.t(key));

        return texts;
    }

    private static Preferences prefs()
    {
        return TrainControlUI.getPrefs();
    }

    private static void putBack(String key, String value)
    {
        if (value == null) prefs().remove(key);
        else prefs().put(key, value);
    }
}
