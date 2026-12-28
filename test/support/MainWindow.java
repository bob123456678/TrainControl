package support;

import java.awt.Component;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JSlider;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.json.JSONObject;
import org.testng.Assert;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.accessory.AccessoryKeyboard;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import org.traincontrol.gui.autonomy.AutonomyOverlayToggle;
import org.traincontrol.gui.autonomy.DiagramTrainKeys;
import org.traincontrol.gui.autonomy.FacingPrompt;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layout.DiagramMonitorDriver;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.CurrentKeyRow;
import org.traincontrol.gui.locomotive.KeyboardPageContextMenu;
import org.traincontrol.gui.locomotive.LocomotiveButtonSlot;
import org.traincontrol.gui.locomotive.LocomotiveKeyboardPages;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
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

    /** Right-clicks the square in this window, as the mouse does; the menu that opens, its destinations found. */
    public static JPopupMenu menuOn(TrainControlUI ui, Window window, TileKey square)
    {
        JPopupMenu menu = Mouse.rightClick(awaitTileIn(ui, window, square), PATIENCE_MS);

        Assert.assertNotNull(menu, "no menu opened on " + square);

        return withItsDestinations(menu);
    }

    /** The diagram's menu once it no longer looks for destinations, as it does while the railway is busy (FR-355). */
    public static JPopupMenu withItsDestinations(JPopupMenu menu)
    {
        Assert.assertTrue(Components.waitFor(() -> !Menus.has(menu, I18n.t("autolayout.ui.menuLooking")), PATIENCE_MS),
            "the menu's destinations never came");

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
        Components.run(() ->
        {
            Class<?> type = Reflect.field(DiagramTrainKeys.class, "held").getType();
            Object held = Reflect.unconstructed(type);

            Reflect.set(type, held, "train", train);
            Reflect.set(type, held, "facing", facing);
            Reflect.set(DiagramTrainKeys.class, ui.diagramLocGestures(), "held", held);
        });
    }

    /** The way the train on the diagram's clipboard faced as it was cut, which a paste keeps where it can. */
    public static void setCutFacing(TrainControlUI ui, Side facing)
    {
        Components.run(() ->
        {
            Object held = Reflect.get(DiagramTrainKeys.class, ui.diagramLocGestures(), "held");
            Reflect.set(held.getClass(), held, "facing", facing);
        });
    }

    /** The train on the diagram's clipboard, or null. */
    public static Locomotive cutTrain(TrainControlUI ui)
    {
        return (Locomotive) ofTheCut(ui, "train");
    }

    /** The way that train faced as it was cut, or null. */
    public static Side cutFacing(TrainControlUI ui)
    {
        return (Side) ofTheCut(ui, "facing");
    }

    private static Object ofTheCut(TrainControlUI ui, String what)
    {
        return Components.onTheEventThread(() ->
        {
            Object held = Reflect.get(DiagramTrainKeys.class, ui.diagramLocGestures(), "held");
            return held == null ? null : Reflect.get(held.getClass(), held, what);
        });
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

    /** The same menu, opened ({@link Menus#open}), so it reads as the operator sees it now. */
    public static JMenu openMenu(TrainControlUI ui, String key)
    {
        final JMenu menu = menu(ui, key);

        Menus.open(menu);

        return menu;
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

    /**
     * Puts the form's empty placeholder back where the Autonomy menu was built, as a window that started on a layout
     * without autonomy has it.  On the event thread.
     */
    public static void takeTheAutonomyMenuOut(TrainControlUI ui)
    {
        final JMenu built = part(ui, "autonomyMenu");

        if (built == null) return;

        final JMenuBar bar = ui.getJMenuBar();
        final int at = bar.getComponentIndex(built);

        bar.remove(built);
        bar.add(MainWindow.<JMenu>part(ui, "autonomyTopMenu"), at);

        set(ui, "autonomyMenu", null);
    }

    /** The Autonomy menu's items as it opens: each one's text, " (gray)" when grayed, and ": " and its tooltip. */
    public static List<String> autonomyBody(TrainControlUI ui) throws Exception
    {
        JMenu menu = autonomySlot(ui);
        return Components.onTheEventThread(() ->
        {
            Menus.open(menu);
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

    /** What the window's code calls one of its parts: the field holding it, or null. */
    public static String nameOf(TrainControlUI ui, Component part)
    {
        for (Field each : TrainControlUI.class.getDeclaredFields())
        {
            if (each.getType().isInstance(part) && part(ui, each.getName()) == part) return each.getName();
        }

        return null;
    }

    /** Shows the Auto tab's cards: in a run they are drawn only on screen. */
    public static void showTheCards(TrainControlUI ui)
    {
        Components.run(() ->
        {
            MainWindow.<JTabbedPane>part(ui, "locCommandPanels").setSelectedComponent(part(ui, "locCommandTab"));
            keyboard(ui).setSelectedComponent(part(ui, "autoPanel"));
        });
    }

    /** The keyboard, whose key map a key pressed on it reaches. */
    public static JTabbedPane keyboard(TrainControlUI ui)
    {
        return part(ui, "KeyboardTab");
    }

    /** The key chosen last, whose locomotive is the one driven; null before the first. */
    public static JButton chosenKey(TrainControlUI ui)
    {
        return part(ui, "currentButton");
    }

    /** A letter of the keyboard whose key is not this one (null: any), so pressing it can be seen to choose another. */
    public static int aLetterNotOn(TrainControlUI ui, JButton taken)
    {
        for (int letter = KeyEvent.VK_A; letter <= KeyEvent.VK_Z; letter++)
        {
            JButton button = key(ui, letter);

            if (button != null && button != taken) return letter;
        }

        throw new AssertionError("precondition: no letter of the keyboard has a key other than the chosen one");
    }

    /** What each key holds, one map for each page of the keyboard; a page not shown yet holds none. */
    public static List<Map<JButton, Locomotive>> keyPages(TrainControlUI ui)
    {
        return part(ui, "locMapping");
    }

    /** The tabs of the keyboard's pages, page 1's at 0. */
    public static JTabbedPane pageTabs(TrainControlUI ui)
    {
        return part(ui, "locKeyTabs");
    }

    /** The label naming the page showing, where the pages have no tabs. */
    public static Component pageLabel(TrainControlUI ui)
    {
        return part(ui, "LocMappingNumberLabel");
    }

    /** The button that turns to the next page of the keyboard, or to the one before. */
    public static JButton pageButton(TrainControlUI ui, boolean next)
    {
        return part(ui, next ? "NextLocMapping" : "PrevLocMapping");
    }

    /** The page the chosen key was chosen on, which need not be the one showing. */
    public static int chosenKeyPage(TrainControlUI ui)
    {
        return part(ui, "currentButtonlocMappingNumber");
    }

    /** The row over the locomotive's name, which says its page and key. */
    public static CurrentKeyRow keyRow(TrainControlUI ui)
    {
        return part(ui, "currentKeyRow");
    }

    /** Every page of the keyboard empty and without a name, and nothing searched for yet. */
    public static void emptyTheKeyboard(TrainControlUI ui)
    {
        Components.run(() ->
        {
            for (Map<JButton, Locomotive> page : keyPages(ui)) page.clear();

            MainWindow.<Map<Integer, String>>part(ui, "pageNames").clear();
            retitleThePages(ui);

            set(ui, "lastSearch", "");
            MainWindow.<Set<LocomotiveButtonSlot>>part(ui, "lastResults").clear();
        });
    }

    /** Names a page of the keyboard, as Rename Page does with its answer. */
    public static void nameThePage(TrainControlUI ui, int page, String name)
    {
        Components.run(() ->
        {
            MainWindow.<Map<Integer, String>>part(ui, "pageNames").put(page, name);
            retitleThePages(ui);
        });
    }

    private static void retitleThePages(TrainControlUI ui)
    {
        Reflect.call(LocomotiveKeyboardPages.class, ui.locMappingPages(), "retitlePages");
    }

    /** The keys Quick Find walks for a name, in its order. */
    public static Set<LocomotiveButtonSlot> keysFoundFor(TrainControlUI ui, String name)
    {
        return call(ui, "getAllLocButtonMappingsMap", name);
    }

    /** Has the window count this many keyboard pages, with none built and nothing stored. */
    public static void setPageCount(TrainControlUI ui, int pages)
    {
        Components.run(() -> set(ui, "numLocMappings", pages));
    }

    /** Puts a locomotive on the throttle, whatever key is chosen. */
    public static void setActiveLocomotive(TrainControlUI ui, Locomotive loc)
    {
        Components.run(() -> set(ui, "activeLoc", loc));
    }

    /** Raises the window over other programs, as its start does: on top at once, and given its own setting back soon after. */
    public static void comeToTheForeground(TrainControlUI ui)
    {
        arrival(ui, "comeToTheForeground");
    }

    /** Asks for the keyboard, as the window does when it becomes the active one. */
    public static void focusTheKeyboard(TrainControlUI ui)
    {
        arrival(ui, "focusTheKeyboard");
    }

    /** Grays the menu bar while the window connects, or gives each menu it grayed back. */
    public static void grayTheMenus(TrainControlUI ui, boolean gray)
    {
        arrival(ui, gray ? "greyTheMenus" : "ungreyTheMenus");
    }

    /** A step of the window's `ConnectingNotice`, which keeps the menus, the raise and the keyboard of its arrival. */
    private static void arrival(TrainControlUI ui, String step)
    {
        final Object notice = part(ui, "connectingNotice");

        Components.run(() -> Reflect.call(notice.getClass(), notice, step));
    }

    /** The Log tab's panel. */
    public static LogPanel log(TrainControlUI ui)
    {
        return part(ui, "logView");
    }

    /** What the Log tab shows, once everything logged so far has reached it. */
    public static String logText(TrainControlUI ui)
    {
        Components.onTheEventThread(() -> null);

        return Components.onTheEventThread(log(ui)::text);
    }

    /** Hands every web page the window opens to `browser`, no page opening on the desktop; null for the desktop's own again. */
    public static void openPagesWith(Consumer<String> browser)
    {
        set(null, "browserForTests", browser);
    }

    /** Has a check for updates find this release, asking nothing of the network; null to ask it again. */
    public static void findRelease(Callable<JSONObject> release)
    {
        set(null, "releaseInfoForTests", release);
    }

    /** The tooltip of Help > Download Update, with a jar to replace or without. */
    public static String updateItemTooltip(boolean aJar)
    {
        return call(null, "updateItemTooltip", aJar);
    }

    /** Why an update may not start now, or null: something runs on this railway, or Return Home works out its plan. */
    public static String whyAnUpdateMustWait(ViewListener railway, boolean returnHomePlans)
    {
        return call(null, "whyAnUpdateMustWait", railway, returnHomePlans);
    }

    /** The button of a letter key on the keyboard page. */
    public static JButton key(TrainControlUI ui, int keyCode)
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

    /** The slider under a letter's key. */
    public static JSlider sliderOf(TrainControlUI ui, int keyCode)
    {
        return MainWindow.<Map<JButton, JSlider>>part(ui, "sliderMapping").get(key(ui, keyCode));
    }

    /** The accessory keyboard's keys and range tabs. */
    public static AccessoryKeyboard accessoryKeys(TrainControlUI ui)
    {
        return part(ui, "keyboardKeys");
    }

    /** Clicks DCC or MM2 under the accessory keyboard. */
    public static void chooseAccessoryProtocol(TrainControlUI ui, boolean dcc)
    {
        Components.press(MainWindow.<JRadioButton>part(ui, dcc ? "DCC" : "MM2"));
        Components.settle();
    }

    /** The accessory keyboard's protocol, as its radio buttons show it. */
    public static accessoryDecoderType accessoryProtocol(TrainControlUI ui)
    {
        JRadioButton dcc = part(ui, "DCC");
        JRadioButton mm2 = part(ui, "MM2");

        return Accessory.stringToAccessoryDecoderType(dcc.isSelected() ? dcc.getText() : mm2.getText());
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

    /** Puts a locomotive on the throttle and asks for its drawing, waiting for no picture. */
    public static void askToShow(TrainControlUI ui, Locomotive loc)
    {
        setActiveLocomotive(ui, loc);

        Components.run(() -> ui.repaintLoc(true, null));
    }

    /**
     * Puts a locomotive on the throttle and waits until it is drawn.  Any drawing under way is waited out first, as a
     * repaint asked for during one is not made at once.
     */
    public static void show(TrainControlUI ui, Locomotive loc) throws Exception
    {
        Components.waitForTheLocRender(ui);

        askToShow(ui, loc);

        Components.waitForTheLocRender(ui);
    }

    /** Runs this on the render thread before each drawing of the throttle is handed to the event thread; null for nothing. */
    public static void beforeADrawingIsPosted(Runnable hook)
    {
        set(null, "beforeARenderIsPosted", hook);
    }

    /** Waits until the throttle is drawn, not for a picture still loading as {@link Components#waitForTheLocRender} does. */
    public static void awaitTheDrawingWithoutAPicture(TrainControlUI ui) throws Exception
    {
        Assert.assertTrue(Components.waitFor(() -> !Components.<Boolean>onTheEventThread(() -> part(ui, "locRenderInFlight")),
            10000), "precondition: the render never ended");

        MainWindow.<ExecutorService>part(ui, "ImageLoaderLoc").submit(() -> null).get(10, TimeUnit.SECONDS);
        Components.stationPictures().submit(() -> null).get(10, TimeUnit.SECONDS);

        Components.drain(2);
    }

    /** The picture of the locomotive on the throttle. */
    public static JLabel drivenPicture(TrainControlUI ui)
    {
        return part(ui, "locIcon");
    }

    /** Draws a key of the page showing with this locomotive's picture, which it then loads. */
    public static void drawKey(TrainControlUI ui, JButton key, Locomotive loc)
    {
        Components.run(() -> call(ui, "repaintIcon", key, loc, ui.getLocMappingNumber()));
    }

    /** Waits until no key's picture is loading and the event thread is past what the last one posted. */
    public static void awaitTheKeysPictures(TrainControlUI ui) throws Exception
    {
        final ThreadPoolExecutor loader = part(ui, "ImageLoader"), station = Components.stationPictures();

        Components.drain(2);

        Assert.assertTrue(Components.waitFor(() -> loader.getActiveCount() == 0 && loader.getQueue().isEmpty()
            && station.getActiveCount() == 0 && station.getQueue().isEmpty(), 10000),
            "precondition: the keys' pictures never finished loading");

        Components.drain(2);
    }

    /** The locomotive's name under a key. */
    public static String nameUnder(TrainControlUI ui, JButton key)
    {
        return Components.onTheEventThread(MainWindow.<Map<JButton, JTextField>>part(ui, "labelMapping").get(key)::getText);
    }

    /** Gives the keys the letters of a "QWERTY", "AZERTY" or "QWERTZ" keyboard, as Preferences does, on a later turn. */
    public static void setKeyboardLayout(TrainControlUI ui, String letters)
    {
        Components.run(() -> call(ui, "applyKeyboardType", letters));
    }

    /** The autonomy setup the window holds, or null; `ui.getAutonomySession()` would build one. */
    public static AutonomySession sessionHeld(TrainControlUI ui) throws ReflectiveOperationException
    {
        return (AutonomySession) Reflect.getRun(ui, "autonomySession");
    }

    /** Has the window hold this autonomy setup; null for none, as after a reset. */
    public static void setSession(TrainControlUI ui, AutonomySession session) throws ReflectiveOperationException
    {
        Reflect.setRun(ui, "autonomySession", session);
    }

    /** The names of the keyboard's pages, by page number; a change here retitles nothing. */
    public static Map<Integer, String> pageNames(TrainControlUI ui)
    {
        return part(ui, "pageNames");
    }

    /** The names no other page of the keyboard may be given. */
    public static Set<String> namesOfPages(TrainControlUI ui)
    {
        return Reflect.call(LocomotiveKeyboardPages.class, ui.locMappingPages(), "namesOfPages");
    }

    /** Names the page showing as Rename does with its answer, null for none, and waits until the line over the locomotive says so. */
    public static void renameThePageShowing(TrainControlUI ui, String name) throws Exception
    {
        Components.run(() -> Reflect.call(LocomotiveKeyboardPages.class, ui.locMappingPages(), "setPageName", name));

        Components.waitForTheLocRender(ui);
    }

    /** Waits until the window has titled its keyboard pages, which another thread works out. */
    public static void awaitThePageTitles(TrainControlUI ui) throws Exception
    {
        Components.waitForTheLocRender(ui);

        MainWindow.<ExecutorService>part(ui, "MappingRenderer").submit(() -> { }).get(10, TimeUnit.SECONDS);

        Components.drain(2);
    }

    /** Preferences > Locomotive > Show Page Numbers. */
    public static JCheckBoxMenuItem pageNumbersItem(TrainControlUI ui)
    {
        return part(ui, "showPageNumbersMenuItem");
    }

    /** The menu of a right-click on the name of the keyboard's page, built and not shown. */
    public static JPopupMenu pageMenu(TrainControlUI ui) throws Exception
    {
        final Constructor<?> menu = Class.forName(KeyboardPageContextMenu.class.getName() + "$RightClickMenu")
            .getDeclaredConstructors()[0];

        menu.setAccessible(true);

        return Components.onTheEventThread(() -> (JPopupMenu) menu.newInstance(new KeyboardPageContextMenu(ui), ui,
            new MouseEvent(new JPanel(), MouseEvent.MOUSE_PRESSED, 0L, 0, 1, 1, 1, true)));
    }

    /** "Show autonomy" over the diagram. */
    public static JCheckBox showAutonomyBox(TrainControlUI ui) throws ReflectiveOperationException
    {
        return (JCheckBox) Reflect.get(AutonomyOverlayToggle.class, part(ui, "autonomyOverlayToggle"), "show");
    }

    /** The key pressed over a square as {@link #keyOver} presses it, posted and not waited for. */
    public static void keyOverLater(TrainControlUI ui, TileKey square, int key, boolean control)
    {
        SwingUtilities.invokeLater(() ->
        {
            ui.diagramLocGestures().setHoveredDiagramTile(square.getPage(), square.getX(), square.getY());

            call(ui, "locomotiveGestureOnDiagram", key, control);
        });
    }

    /** Forgets which station the last placement asked about, so what the next one asks can be read. */
    public static void forgetWhatThePlacementAsked() throws ReflectiveOperationException
    {
        Reflect.set(FacingPrompt.class, null, "askedAboutByATest", null);
        Reflect.set(ArrivalSidePrompt.class, null, "askedAboutByATest", null);
    }

    /** The sensors lit on the diagram for a tail question, a click on one answering it; none while no question waits there. */
    @SuppressWarnings("unchecked")
    public static Set<TileKey> sensorsLitForTheTail()
    {
        return Components.onTheEventThread(() ->
        {
            final Object asking = Reflect.get(TailCrossedPrompt.class, null, "armed");

            return asking == null ? Collections.<TileKey>emptySet()
                : ((Map<TileKey, ?>) Reflect.get(asking.getClass(), asking, "bySquare")).keySet();
        });
    }

    /** Opens the Locomotive Database window, picking no locomotive for a key. */
    public static void openTheDatabase(TrainControlUI ui)
    {
        Components.run(() -> call(ui, "showLocSelector", false));
    }

    /** Has the window owe a sync, as an edit of the layout leaves it; the next sync pays it. */
    public static void oweASync(TrainControlUI ui)
    {
        MainWindow.<AtomicBoolean>part(ui, "syncOwed").set(true);
    }

    /** Has the window hold that an editor is about to open, or no more. */
    public static void setEditorOnItsWay(TrainControlUI ui, boolean onItsWay)
    {
        set(ui, "editorOnItsWay", onItsWay);
    }

    /** Opens a page in a window of its own at this tile size, as the Layout tab's buttons do; it shows on a later turn. */
    public static void openPageWindow(TrainControlUI ui, String page, int tile)
    {
        Components.run(() -> call(ui, "showLayoutPopup", page, tile));
    }

    /** The page windows the window keeps that are open. */
    public static List<LayoutPopupWindow> pageWindows(TrainControlUI ui)
    {
        List<LayoutPopupWindow> open = new ArrayList<>(MainWindow.<List<LayoutPopupWindow>>part(ui, "popups"));

        open.removeIf(page -> !page.isVisible());

        return open;
    }

    /**
     * Shows the window as with a station from now on, as a simulation's saves nothing when Windows ends the session
     * (OB-843); the shutdown hook it then has.
     */
    public static Thread shownAsWithAStation(TrainControlUI ui) throws Exception
    {
        Reflect.set(org.traincontrol.marklin.MarklinControlStation.class, ui.getModel(), "simulation", false);
        Components.run(ui::display);
        Components.settle();

        return sessionHook(ui);
    }

    /** What saves when Windows ends the session, or null. */
    public static Thread sessionHook(TrainControlUI ui)
    {
        return part(ui, "sessionEnd");
    }
}
