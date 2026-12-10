package regression;

import java.lang.reflect.Field;
import javax.swing.JButton;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.gui.app.UpdateFlow;
import org.traincontrol.gui.locomotive.LocomotiveButtonContextMenu;
import org.traincontrol.gui.locomotive.LocomotiveButtonTransferHandler;
import org.traincontrol.gui.locomotive.LocomotiveKeyboardPages;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.route.RouteListPanel;
import support.Reflect;

/**
 * The route and app features reach the window only as their `Main`, and the controls they draw on are handed over
 * once (FR-339): each holds the window itself and the window's own controls.
 */
public class testTheFeaturesHoldTheirWindow
{
    /**
     * Every control the route list holds is the window's control of the same name, so a stray one cannot gray, select
     * or fill the wrong thing.
     *
     * MUTATION: hand `new javax.swing.JMenuItem()` for `importRoutesMenuItem` in the window's constructor.
     */
    @Test
    public void testTheRouteListHoldsTheWindowsOwnControls() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            RouteListPanel routes = ui.routeListPanel();
            Object controls = Reflect.get(RouteListPanel.class, routes, "controls");
            int checked = 0;

            for (Field field : RouteListPanel.Controls.class.getDeclaredFields())
            {
                if (field.isSynthetic()) continue;

                field.setAccessible(true);

                Object held = field.get(controls);

                assertNotNull(held, field.getName() + " was handed over as null");
                assertSame(held, Reflect.get(TrainControlUI.class, ui, field.getName()),
                    "the route list's " + field.getName() + " is not the window's");
                checked++;
            }

            assertEquals(checked, 4, "the route list holds another number of controls than the four it is handed");
            assertSame(Reflect.get(RouteListPanel.class, routes, "ui"), ui,
                "the route list's Main is not the window");
        });
    }

    /**
     * Backup and Download Update gray and label their own menu items, the window's.
     *
     * MUTATION: hand `importRoutesMenuItem` to `BackupAction` in the window's constructor.
     */
    @Test
    public void testTheBackupAndTheUpdateHoldTheirMenuItems() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            Object backup = Reflect.get(TrainControlUI.class, ui, "backupAction");
            Object update = Reflect.get(TrainControlUI.class, ui, "updateFlow");
            Object backupItem = Reflect.get(TrainControlUI.class, ui, "backupDataMenuItem");
            Object updateItem = Reflect.get(TrainControlUI.class, ui, "downloadUpdateMenuItem");

            assertNotNull(backupItem, "precondition: the window has its Backup item");
            assertNotNull(updateItem, "precondition: the window has its Download Update item");
            assertSame(Reflect.get(BackupAction.class, backup, "backupDataMenuItem"), backupItem,
                "the backup grays another item than File > Backup TrainControl Data");
            assertSame(Reflect.get(UpdateFlow.class, update, "downloadUpdateMenuItem"), updateItem,
                "the update shows its progress on another item than Help > Download Update");
            assertSame(Reflect.get(BackupAction.class, backup, "ui"), ui, "the backup's Main is not the window");
            assertSame(Reflect.get(UpdateFlow.class, update, "ui"), ui, "the update's Main is not the window");
        });
    }

    /**
     * The keyboard's pages label, retitle and extend the window's own page label, tabs and menu.
     *
     * MUTATION: hand `new javax.swing.JMenu()` for `locomotiveControlMenu` in the window's constructor.
     */
    @Test
    public void testTheKeyboardPagesHoldTheWindowsOwnControls() throws Exception
    {
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            Object controls = Reflect.get(LocomotiveKeyboardPages.class, ui.locMappingPages(), "controls");
            int checked = 0;

            for (Field field : LocomotiveKeyboardPages.Controls.class.getDeclaredFields())
            {
                if (field.isSynthetic()) continue;

                field.setAccessible(true);
                assertNotNull(field.get(controls), field.getName() + " was handed over as null");
                assertSame(field.get(controls), Reflect.get(TrainControlUI.class, ui, field.getName()),
                    "the keyboard pages' " + field.getName() + " is not the window's");
                checked++;
            }

            assertEquals(checked, 4,
                "the keyboard pages hold another number of controls than the four they are handed");
            assertSame(Reflect.get(LocomotiveKeyboardPages.class, ui.locMappingPages(), "ui"), ui,
                "the keyboard pages' Main is not the window");
        });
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
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            JButton key = ui.keyButtons().iterator().next();
            LocomotiveButtonContextMenu menu = null;

            for (java.awt.event.MouseListener listener : key.getMouseListeners())
                if (listener instanceof LocomotiveButtonContextMenu) menu = (LocomotiveButtonContextMenu) listener;

            assertNotNull(menu, "the key has no locomotive menu");
            assertSame(Reflect.get(LocomotiveButtonContextMenu.class, menu, "ui"), ui,
                "the key menu's Main is not the window");
            assertSame(Reflect.get(LocomotiveButtonTransferHandler.class, key.getTransferHandler(), "ui"), ui,
                "the key's drag and drop does not reach the window");

            LocomotiveButtonContextMenu built = menu;
            JMenuItem[] change = new JMenuItem[1];

            SwingUtilities.invokeAndWait(() -> change[0] = (JMenuItem) built.locomotiveMenu(null, null).getComponent(0));
            assertEquals(change[0].getAccelerator(), TrainControlUI.KeyShortcuts.named("choose a locomotive").stroke(),
                "Change Locomotive shows another key than the shortcut table's");

            assertNotNull(ui.getLocSelector(), "precondition: the window has its locomotive database");
            assertSame(ui.getLocSelector().getUI(), ui, "the locomotive database's Main is not the window");
        });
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
        testTheLogIsStampedAndExports.inAWindow(ui ->
        {
            ui.routeListPanel().addRoute();

            assertTrue(support.Settle.until(() -> ui.routeEditorOpen() != null, 10000),
                "Add Route opened no route editor that the window keeps");

            RouteEditorWindow editor = ui.routeEditorOpen();

            try
            {
                assertSame(Reflect.get(TrainControlUI.class, ui, "routeEditor"), editor,
                    "the window keeps another route editor than the one showing");
                assertSame(ui.frame(), ui, "the features' dialogs hang off another frame than the window");
                assertSame(Reflect.get(RouteEditorWindow.class, editor, "parent"), ui,
                    "the editor's Main is not the window");
            }
            finally
            {
                SwingUtilities.invokeAndWait(editor::dispose);
            }
        });
    }
}
