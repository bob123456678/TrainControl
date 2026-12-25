package regression;

import java.awt.event.MouseListener;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.function.Function;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.gui.app.UpdateFlow;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomySettingsTab;
import org.traincontrol.gui.autonomy.ReturnHomeController;
import org.traincontrol.gui.autonomy.TimetableTab;
import org.traincontrol.gui.layout.LayoutFileActions;
import org.traincontrol.gui.layout.LayoutMenus;
import org.traincontrol.gui.locomotive.LocomotiveButtonContextMenu;
import org.traincontrol.gui.locomotive.LocomotiveButtonTransferHandler;
import org.traincontrol.gui.locomotive.LocomotiveKeyboardPages;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.route.RouteListPanel;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Reflect;
import support.SandboxedWindow;
import support.Scenario;

/**
 * The route, app and autonomy run features reach the window only as their `Main`, and the controls they draw on are handed over
 * once (FR-339): each holds the window itself and the window's own controls.
 *
 * One window for the class, which the claims read and leave as it was.
 */
public class testTheFeaturesHoldTheirWindow
{
    private static final SandboxedWindow WINDOW = new SandboxedWindow();

    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the features are on the window");

        WINDOW.hold(LayoutSandbox.open(Scenario.folderFor("live-snapshot")));

        ui = WINDOW.hold(SandboxedWindow.openSettled());
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        WINDOW.close();
    }

    /** A row: the feature, how many controls it is handed, their class, and where the window holds the feature. */
    @DataProvider
    public static Object[][] features()
    {
        return new Object[][] {
            row("the route list", 4, RouteListPanel.Controls.class, TrainControlUI::routeListPanel),
            row("the keyboard pages", 4, LocomotiveKeyboardPages.Controls.class, TrainControlUI::locMappingPages),
            row("the autonomy run's lifecycle", 12, AutonomyLifecycle.Controls.class, TrainControlUI::autonomyLifecycle),
            row("Return Home", 3, ReturnHomeController.Controls.class, TrainControlUI::returnHomeController),
            row("the timetable", 2, TimetableTab.Controls.class, TrainControlUI::timetableTab),
            row("the Auto tab's settings", 15, AutonomySettingsTab.Controls.class, TrainControlUI::autonomySettingsTab),
            row("the Layouts menu", 13, LayoutMenus.Controls.class, TrainControlUI::layoutMenus)};
    }

    private static Object[] row(String feature, int controls, Class<?> type, Function<TrainControlUI, Object> from)
    {
        return new Object[] {feature, controls, type, from};
    }

    /**
     * A feature holds the window as its Main, and each control it is handed is the window's of the same name: most are of
     * a few types, so two swapped in the window's constructor would still compile, and gray, select or fill the wrong thing.
     *
     * MUTATION: in the window's constructor, hand `new javax.swing.JMenuItem()` for the route list's `importRoutesMenuItem`
     * or `new javax.swing.JMenu()` for the keyboard pages' `locomotiveControlMenu`; or swap `timetablePanel` and
     * `autoSettingsPanel` of the lifecycle, `maxDelay` and `minDelay` of the settings, or `switchCSLayoutMenuItem` and
     * `downloadCSLayoutMenuItem` of the Layouts menu.  That row fails.
     */
    @Test(dataProvider = "features")
    public void testAFeatureHoldsTheWindowsOwnControls(String feature, int controls, Class<?> type,
        Function<TrainControlUI, Object> from) throws Exception
    {
        Object holder = from.apply(ui);

        assertHoldsTheWindow(holder.getClass(), holder, feature + "'s Main is not the window");

        Object held = Reflect.get(holder.getClass(), holder, "controls");
        int checked = 0;

        for (Field field : type.getDeclaredFields())
        {
            if (field.isSynthetic()) continue;

            Object control = Reflect.get(type, held, field.getName());

            assertNotNull(control, feature + " was handed " + field.getName() + " as null");
            assertSame(control, MainWindow.part(ui, field.getName()), feature + "'s " + field.getName() + " is not the window's");
            checked++;
        }

        assertEquals(checked, controls, feature + " holds another number of controls than it is handed");
    }

    /**
     * The run Return Home works on is the lifecycle's, not one of its own.
     *
     * MUTATION: have `ReturnHomeController.run` answer a new `AutonomyRun`.
     */
    @Test
    public void testReturnHomeWorksOnTheLifecyclesRun()
    {
        assertSame(Reflect.call(ReturnHomeController.class, ui.returnHomeController(), "run"), ui.autonomyLifecycle().run(),
            "the run's state is not the lifecycle's");
    }

    /**
     * Backup and Download Update gray and label their own menu items, the window's.
     *
     * MUTATION: hand `importRoutesMenuItem` to `BackupAction` in the window's constructor.
     */
    @Test
    public void testTheBackupAndTheUpdateHoldTheirMenuItems() throws Exception
    {
        Object backup = MainWindow.part(ui, "backupAction");
        Object update = MainWindow.part(ui, "updateFlow");
        Object backupItem = MainWindow.part(ui, "backupDataMenuItem");
        Object updateItem = MainWindow.part(ui, "downloadUpdateMenuItem");

        assertNotNull(backupItem, "precondition: the window has its Backup item");
        assertNotNull(updateItem, "precondition: the window has its Download Update item");
        assertSame(Reflect.get(BackupAction.class, backup, "backupDataMenuItem"), backupItem,
            "the backup grays another item than File > Backup TrainControl Data");
        assertSame(Reflect.get(UpdateFlow.class, update, "downloadUpdateMenuItem"), updateItem,
            "the update shows its progress on another item than Help > Download Update");
        assertHoldsTheWindow(BackupAction.class, backup, "the backup's Main is not the window");
        assertHoldsTheWindow(UpdateFlow.class, update, "the update's Main is not the window");
    }

    /**
     * A key's menu, its drag and drop and the locomotive database reach the window itself, and the key's menu shows
     * the key the window's shortcut table gives each row.
     *
     * MUTATION: have the window's `shortcutKeys` answer null; or build the database with another Main than the window.
     */
    @Test
    public void testTheKeysAndTheDatabaseHoldTheWindow() throws Exception
    {
        JButton key = ui.keyButtons().iterator().next();
        MouseListener menu = Arrays.stream(key.getMouseListeners())
            .filter(each -> each instanceof LocomotiveButtonContextMenu).findFirst().orElse(null);

        assertNotNull(menu, "the key has no locomotive menu");
        assertHoldsTheWindow(LocomotiveButtonContextMenu.class, menu, "the key menu's Main is not the window");
        assertHoldsTheWindow(LocomotiveButtonTransferHandler.class, key.getTransferHandler(),
            "the key's drag and drop does not reach the window");

        JMenuItem change = Components.onTheEventThread(() ->
            (JMenuItem) ((LocomotiveButtonContextMenu) menu).locomotiveMenu(null, null).getComponent(0));

        assertEquals(change.getAccelerator(), TrainControlUI.KeyShortcuts.named("choose a locomotive").stroke(),
            "Change Locomotive shows another key than the shortcut table's");

        assertNotNull(ui.getLocSelector(), "precondition: the window has its locomotive database");
        assertSame(ui.getLocSelector().getUI(), ui, "the locomotive database's Main is not the window");
    }

    /**
     * Add Route opens the editor through the window, which keeps it as its one route editor, with itself as the parent;
     * the window is also the frame its features' dialogs hang off.
     *
     * MUTATION: build the editor in the window's `openRouteEditor` without keeping it in `routeEditor`; or have the
     * window's `frame()` answer null.
     */
    @Test
    public void testTheRouteEditorOpensThroughTheWindow() throws Exception
    {
        ui.routeListPanel().addRoute();

        assertTrue(Components.waitFor(() -> ui.routeEditorOpen() != null, 10000),
            "Add Route opened no route editor that the window keeps");

        RouteEditorWindow editor = ui.routeEditorOpen();

        try
        {
            assertSame(MainWindow.part(ui, "routeEditor"), editor,
                "the window keeps another route editor than the one showing");
            assertSame(ui.frame(), ui, "the features' dialogs hang off another frame than the window");
            assertSame(Reflect.get(RouteEditorWindow.class, editor, "parent"), ui,
                "the editor's Main is not the window");
        }
        finally
        {
            Components.run(editor::dispose);
        }
    }

    /**
     * Create New Layout grays its own menu item while the new layout unpacks: the file actions hold the window as their
     * Main and the window's Create New Layout item, not another item of the same type.
     *
     * MUTATION: hand `LayoutFileActions` the window's `chooseLocalDataFolderMenuItem` instead.
     */
    @Test
    public void testTheLayoutFileActionsHoldCreateNewLayout() throws Exception
    {
        Object actions = MainWindow.part(ui, "layoutFileActions");

        assertHoldsTheWindow(LayoutFileActions.class, actions, "the file actions' Main is not the window");
        assertSame(Reflect.get(LayoutFileActions.class, actions, "initializeLocalLayoutMenuItem"),
            MainWindow.part(ui, "initializeLocalLayoutMenuItem"),
            "Create New Layout grays another item than the window's own while the new layout unpacks");
    }

    private static void assertHoldsTheWindow(Class<?> type, Object feature, String failure) throws Exception
    {
        assertSame(Reflect.get(type, feature, "ui"), ui, failure);
    }
}
