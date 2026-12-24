package support;

import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuListener;
import org.testng.Assert;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomy.DiagramTrainKeys;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layout.DiagramMonitorDriver;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * The main window: pressed, opened and read as a user would, and the only class that names its private members, so that a
 * renamed field changes one file here.
 */
public final class MainWindow
{
    private static final long PATIENCE_MS = 20000;

    /** What waits for the trains on the Auto tab: its settings, Execute Timetable, the capture toggle and Activate Routes. */
    public static final String[] WAITING_FOR_THE_TRAINS = {"minDelay", "maxDelay", "maxLocInactiveSeconds",
        "defaultLocSpeed", "preArrivalSpeedReduction", "maxActiveTrains", "maximumLatency", "atomicRoutes",
        "turnOffFunctionsOnArrival", "turnOnFunctionsOnDeparture", "algorithmType", "executeTimetable",
        "timetableCapture", "toggleSpecifiedRoutes"};

    private MainWindow()
    {
    }

    /** The value of a private field of the window. */
    @SuppressWarnings("unchecked")
    public static <T> T part(TrainControlUI ui, String name)
    {
        try
        {
            return (T) Reflect.get(TrainControlUI.class, ui, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the window: " + missing, missing);
        }
    }

    /** Sets a private field of the window. */
    public static void set(TrainControlUI ui, String name, Object value)
    {
        try
        {
            Reflect.set(TrainControlUI.class, ui, name, value);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the window: " + missing, missing);
        }
    }

    /** Calls a private method of the window on this thread, as {@link Reflect#call}. */
    public static <T> T call(TrainControlUI ui, String name, Object... args)
    {
        return Reflect.call(TrainControlUI.class, ui, name, args);
    }

    /** Calls the window's action handler of this name on this thread, as its button does. */
    public static void press(TrainControlUI ui, String handler)
    {
        Reflect.press(TrainControlUI.class, ui, handler).run();
    }

    /** The same, posted to the event thread, for a handler that may ask something. */
    public static void pressLater(TrainControlUI ui, String handler)
    {
        Reflect.pressLater(TrainControlUI.class, ui, handler);
    }

    /** One of its controls, for a claim that asks what every control has: a tooltip, whether it is grayed. */
    public static JComponent control(TrainControlUI ui, String name)
    {
        return part(ui, name);
    }

    /** The editor the window holds as open, or null. */
    public static LayoutEditor openEditor(TrainControlUI ui)
    {
        return part(ui, "openEditor");
    }

    /** Picks this page in the Layout tab's list, as the operator does, and waits until it is drawn. */
    public static void showPage(TrainControlUI ui, String page) throws Exception
    {
        Components.select(MainWindow.<JComboBox<?>>part(ui, "LayoutList"), page);

        Settle.theDiagram(ui);
    }

    /** Picks the square's page in the Layout tab's list, as the operator does, and waits until it is drawn. */
    public static void showThePageOf(TrainControlUI ui, TileKey square) throws Exception
    {
        final JComboBox<?> pages = part(ui, "LayoutList");

        Components.select(pages);

        Components.select(pages, square.getPage());

        Assert.assertTrue(Components.waitFor(() -> tileIn(ui, ui, square) != null, PATIENCE_MS),
            "precondition: the main window did not draw " + square);

        Components.settle();
    }

    /** Right-clicks the square in this window, as the mouse does; the menu that opens. */
    public static JPopupMenu menuOn(TrainControlUI ui, Window window, TileKey square)
    {
        JPopupMenu menu = Mouse.rightClick(awaitTileIn(ui, window, square), PATIENCE_MS);

        Assert.assertNotNull(menu, "no menu opened on " + square);

        return menu;
    }

    /**
     * A square as this window shows it.
     *
     * @param ui the main window
     * @param window the window it is drawn in
     * @param square the square
     * @return its label, or null while it is not on screen there
     */
    public static LayoutLabel tileIn(TrainControlUI ui, Window window, TileKey square)
    {
        for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(square))
        {
            if (label.getComponent() != null && label.isShowing()
                && SwingUtilities.getWindowAncestor(label) == window) return label;
        }

        return null;
    }

    /** {@link #tileIn}, waited for: a new window draws its squares after it opens. */
    public static LayoutLabel awaitTileIn(TrainControlUI ui, Window window, TileKey square)
    {
        Assert.assertTrue(Components.waitFor(() -> tileIn(ui, window, square) != null, PATIENCE_MS),
            "precondition: " + square + " is not drawn in " + window.getClass().getSimpleName());

        return tileIn(ui, window, square);
    }

    /**
     * What Start Autonomous Operation, Execute Timetable and Return Home say, each question answered with its first
     * button, then Start's second look over `over`, which must refuse; every question asked, in order.
     */
    public static List<String> whatTheStartDoorsSay(TrainControlUI ui, Window over) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            pressLater(ui, "startAutonomyActionPerformed");
            pressLater(ui, "executeTimetableActionPerformed");
            SwingUtilities.invokeLater(ui::requestReturnToHome);

            Assert.assertTrue(answering.awaitAsked(3, 15000), "a start door said nothing: " + answering.asked());
            Assert.assertTrue(Components.onTheEventThread(() -> MainWindow.<Boolean>call(ui, "refusedForAnEditorOnItsWay", over)),
                "Start's second look let a run begin: " + answering.asked());

            return new ArrayList<>(answering.asked());
        }
    }

    /**
     * A key pressed over a square through the diagram's own gesture door (`locomotiveGestureOnDiagram`), on the event
     * thread, with Control held or not: what the door returned, or what it threw.
     */
    public static Object keyOver(TrainControlUI ui, TileKey square, int key, boolean control) throws Exception
    {
        final java.lang.reflect.Method door = Reflect.method(TrainControlUI.class, "locomotiveGestureOnDiagram", int.class, boolean.class);

        final Object[] handled = new Object[1];

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ui.diagramLocGestures().setHoveredDiagramTile(square.getPage(), square.getX(), square.getY());

                handled[0] = door.invoke(ui, key, control);
            }
            catch (Exception refused)
            {
                handled[0] = refused;
            }
        });

        return handled[0];
    }

    /** Puts this train on the diagram's clipboard as Control+X leaves it, with the way it faced (null: not known). */
    public static void setCutTrain(TrainControlUI ui, Locomotive train, Side facing)
    {
        Components.run(() -> Reflect.set(DiagramTrainKeys.class, ui.diagramLocGestures(), "cutLocomotive", train));

        setCutFacing(ui, facing);
    }

    /** The way the train on the diagram's clipboard faced as it was cut, which a paste keeps where it can. */
    public static void setCutFacing(TrainControlUI ui, Side facing)
    {
        Components.run(() -> Reflect.set(DiagramTrainKeys.class, ui.diagramLocGestures(), "cutFacing", facing));
    }

    /** The train on the diagram's clipboard, or null. */
    public static Locomotive cutTrain(TrainControlUI ui)
    {
        return (Locomotive) Components.onTheEventThread(() -> Reflect.get(DiagramTrainKeys.class, ui.diagramLocGestures(),
            "cutLocomotive"));
    }

    /**
     * Answers what placing a train may ask, so no dialog waits for a person: the side it came in by, the way it faces and
     * the farthest sensor its tail crossed (`TailCrossedPrompt.DISMISSED`: Cancel).  Each null is asked on screen again.
     */
    public static void answerThePlacement(String cameInBy, Side faces, String tailCrossed)
    {
        ArrivalSidePrompt.answerForTests(cameInBy);
        FacingPrompt.answerForTests(faces);
        TailCrossedPrompt.answerForTests(tailCrossed);
    }

    /** Starts drawing this setup's trains on the diagram, whatever the overlay's tick box was left at. */
    public static void showTheTrains(TrainControlUI ui, AutonomySession session)
    {
        final DiagramMonitorDriver driver = ui.getDiagramMonitorDriver();

        Components.run(() ->
        {
            driver.bind(session);
            driver.setEnabled(true);
            driver.start();
        });
    }

    /** What the diagram draws over the square, waited for until it is as asked, ten seconds at most; null for nothing. */
    public static TileOverlay awaitMark(TrainControlUI ui, TileKey square, Predicate<TileOverlay> asAsked)
    {
        final TileOverlay[] seen = new TileOverlay[1];

        Components.waitFor(() ->
        {
            Components.settle();
            Components.settle();

            seen[0] = ui.getDiagramTileRegistry().overlayAt(square);

            return asAsked.test(seen[0]);
        }, 10000);

        return seen[0];
    }

    /** The menu of the menu bar with this bundle key; fails when the bar has none. */
    public static JMenu menu(TrainControlUI ui, String key)
    {
        final String heading = I18n.t(key);

        final JMenu found = Components.onTheEventThread(() ->
        {
            JMenuBar bar = ui.getJMenuBar();

            for (int i = 0; i < bar.getMenuCount(); i++)
            {
                if (bar.getMenu(i) != null && heading.equals(bar.getMenu(i).getText())) return bar.getMenu(i);
            }

            return null;
        });

        Assert.assertNotNull(found, "precondition: the menu bar has no \"" + heading + "\" menu");

        return found;
    }

    /** An item of that menu, its submenus searched too, by its bundle key; fails when the menu has none. */
    public static JMenuItem menuItem(TrainControlUI ui, String menuKey, String itemKey)
    {
        final JMenu menu = menu(ui, menuKey);

        return Components.onTheEventThread(() -> Menus.item(menu, I18n.t(itemKey)));
    }

    /** The Autonomy menu in the bar: the real one, else the start-up placeholder. */
    private static JMenu autonomySlot(TrainControlUI ui)
    {
        Object menu = part(ui, "autonomyMenu");
        return (JMenu) (menu != null ? menu
            : part(ui, "autonomyTopMenu"));
    }

    /** The Autonomy menu's items as it opens: each one's text, " (gray)" when grayed, and ": " and its tooltip. */
    public static List<String> autonomyBody(TrainControlUI ui) throws Exception
    {
        JMenu menu = autonomySlot(ui);
        return Components.onTheEventThread(() ->
        {
            for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
            List<String> body = new ArrayList<>();
            for (int i = 0; i < menu.getItemCount(); i++)
            {
                JMenuItem item = menu.getItem(i);
                if (item != null) body.add(item.getText() + (item.isEnabled() ? "" : " (gray)")
                    + (item.getToolTipText() == null ? "" : ": " + item.getToolTipText()));
            }
            return body;
        });
    }

    /** Whether Start shows its turning mark, the window saying something runs (OB-309). */
    public static boolean showsSomethingRuns(TrainControlUI ui)
    {
        return call(ui, "isShowingSomethingRuns");
    }

    /** The button of a letter key on the keyboard page. */
    public static JButton key(TrainControlUI ui, int keyCode) throws Exception
    {
        return MainWindow.<Map<Integer, JButton>>part(ui, "buttonMapping").get(keyCode);
    }

    /**
     * Puts a locomotive on key A and makes it the one on show, as the keyboard does, and answers the key's button.
     */
    public static JButton showOnKeyA(TrainControlUI ui, Locomotive loc) throws Exception
    {
        JButton button = key(ui, KeyEvent.VK_A);

        Keys.press(part(ui, "KeyboardTab"), KeyEvent.VK_A);

        if (!Components.waitFor(() -> part(ui, "currentButton") == button, 5000)) throw new AssertionError("key A was not chosen");

        Components.run(() ->
        {
            if (ui.getButtonLocomotive(button) != loc) ui.mapLocToCurrentButton(loc.getName());
        });

        if (!Components.waitFor(() -> ui.getActiveLoc() == loc, 5000)) throw new AssertionError("the locomotive is not on show");

        ui.repaintLoc(true, null);

        Components.settle();

        return button;
    }

    /** The function button F-number of the locomotive panel. */
    public static JToggleButton functionButton(TrainControlUI ui, int function) throws Exception
    {
        return part(ui, "F" + function);
    }

    /** Sets whether the power is on, as the station would say it. */
    public static void power(TrainControlUI ui, MarklinControlStation model, boolean on)
        throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "powerState", on);

        set(ui, "powerHeard", true);
    }
}
