package support;

import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.testng.Assert;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu;
import org.traincontrol.gui.layouteditor.LayoutEditor;

/**
 * Drives Station Settings and its Train tab as the user does (FR-111): by their controls' names, on the event thread,
 * with the program's own questions answered by {@link Answering}.
 */
public final class StationDoors
{
    private StationDoors()
    {
    }

    /** A panel on this page in a frame never shown, as the editor's window holds it: its dialogs hang off one of ours. */
    public static AutonomyEditorPanel inAWindow(final org.traincontrol.automationui.AutonomySession session,
        final String page)
    {
        return Components.onTheEventThread(() ->
        {
            org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();

            final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, page, () -> { });

            new javax.swing.JFrame().add(panel);

            return panel;
        });
    }

    /** Opens Station Settings on a square, and waits for the matrix's answer. */
    public static StationSettingsWindow open(final AutonomyEditorPanel panel, final TileKey square)
    {
        StationSettingsWindow window = Components.onTheEventThread(() -> panel.openStationSettings(square));

        current(window);

        return window;
    }

    /** The same with Advanced open. */
    public static StationSettingsWindow openWithAdvanced(final AutonomyEditorPanel panel, final TileKey square)
    {
        return withAdvanced(open(panel, square));
    }

    /** The window with Advanced open, pressed if it is folded. */
    public static StationSettingsWindow withAdvanced(final StationSettingsWindow window)
    {
        if (!shows(window, "station.priority")) Components.run(window::openAdvancedForTest);

        current(window);

        return window;
    }

    /** Picks these squares with Pick Stations, a click on each; the one window about them all. */
    public static StationSettingsWindow pickTogether(final AutonomyEditorPanel panel, final List<TileKey> squares)
        throws Exception
    {
        press(panel, "autonomy.pickStations");

        for (TileKey each : squares) clickTile(panel, each);

        StationSettingsWindow window = showing(StationSettingsWindow.class);

        Assert.assertNotNull(window, "precondition: picking stations opened no window");

        current(window);

        return window;
    }

    /** Clicks a square of the editor as its diagram hands the click on, whatever tool is armed. */
    public static void clickTile(final AutonomyEditorPanel panel, final TileKey square)
    {
        final org.traincontrol.automationui.AutonomySession session = AutonomyPanel.part(panel, "session");

        Components.run(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), false));

        Components.settle();
    }

    /** Opens Station Settings on a square's Train tab, as Change Train at... does. */
    public static StationSettingsWindow openTrain(final AutonomyEditorPanel panel, final TileKey square)
    {
        StationSettingsWindow window = Components.onTheEventThread(() -> panel.openTrainTab(square));

        Components.settle();

        return window;
    }

    /** Whether Station Settings shows its tabs with the Train tab chosen (FR-195). */
    public static boolean showsTheTrainTab(final java.awt.Window window)
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JTabbedPane tabs = Components.named(window, "station.tabs", javax.swing.JTabbedPane.class);

            return tabs != null && tabs.isShowing() && Components.named(tabs.getSelectedComponent(), "train.form",
                java.awt.Container.class) != null;
        });
    }

    /** Waits until the rebuild a change posted has reached the window and its matrix answers the latest question. */
    public static void current(StationSettingsWindow window)
    {
        Components.settle();

        Assert.assertTrue(Components.waitFor(window::matrixIsCurrent, 30000), "the matrix never answered");

        Components.settle();
    }

    /** A control of a window by its name. */
    public static <T extends Component> T part(Component window, String name, Class<T> type)
    {
        T found = Components.onTheEventThread(() -> Components.named(window, name, type));

        Assert.assertNotNull(found, "the window has no " + name);

        return found;
    }

    /** Clicks a named button, box or radio; its door's questions are answered by the rule; what was asked comes back. */
    public static List<String> press(Component window, String name, Function<String, Answering.Answer> rule) throws Exception
    {
        return pressAndAnswer(part(window, name, AbstractButton.class), rule);
    }

    /** Clicks a named control whose door asks nothing. */
    public static void press(Component window, String name) throws Exception
    {
        press(window, name, message -> null);
    }

    /** Clicks these controls in turn, whose doors ask nothing, then waits until the window and its matrix follow. */
    public static void pressAndWait(StationSettingsWindow window, String... names) throws Exception
    {
        for (String each : names) press(window, each);

        current(window);
    }

    /** Clicks a named control whose door asks one question, answered with this button; that question. */
    public static Answering.Question pressAndAnswerOne(Component window, String name, String button) throws Exception
    {
        List<Answering.Question> asked = pressAndAsk(part(window, name, AbstractButton.class), message -> Answering.press(button));

        Assert.assertEquals(asked.size(), 1, "precondition: the questions " + name + " asks");

        return asked.get(0);
    }

    /** Clicks this control as a click does, answers its questions by the rule, and returns once the click's work is done. */
    public static List<String> pressAndAnswer(final AbstractButton item, Function<String, Answering.Answer> rule)
        throws Exception
    {
        return pressing(item, rule, Answering::asked);
    }

    /** The same, with all there is to say of each question: its title, its buttons, the window it hung off. */
    public static List<Answering.Question> pressAndAsk(final AbstractButton item, Function<String, Answering.Answer> rule)
        throws Exception
    {
        return pressing(item, rule, Answering::questions);
    }

    private static <T> T pressing(final AbstractButton item, Function<String, Answering.Answer> rule,
        Function<Answering, T> heard) throws Exception
    {
        final CountDownLatch done = new CountDownLatch(1);

        try (Answering answering = Answering.start(rule))
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    item.doClick();
                }
                finally
                {
                    done.countDown();
                }
            });

            Assert.assertTrue(done.await(30, TimeUnit.SECONDS), "\"" + item.getName() + "\" did not finish; it asked: "
                + answering.asked());

            Components.settle();

            return heard.apply(answering);
        }
    }

    /** On the event thread: a control's own listeners, as a click the instant before it grayed runs them. */
    public static void fireThoughGrayed(AbstractButton control)
    {
        // Listeners read the box's state, which a click turns over
        control.setSelected(!control.isSelected());

        for (ActionListener listener : control.getActionListeners())
        {
            listener.actionPerformed(new ActionEvent(control, ActionEvent.ACTION_PERFORMED, ""));
        }
    }

    /**
     * That from a test's thread: a run may begin in the second before the window notices, and the door must refuse by
     * itself.  Its message is answered, and comes back.
     */
    public static List<String> pressThoughGrayed(final AbstractButton control) throws Exception
    {
        final CountDownLatch done = new CountDownLatch(1);

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    fireThoughGrayed(control);
                }
                finally
                {
                    done.countDown();
                }
            });

            Assert.assertTrue(done.await(30, TimeUnit.SECONDS), "\"" + control.getName() + "\" did not finish; it asked: "
                + answering.asked());

            Components.settle();

            return answering.asked();
        }
    }

    /** Lets a named field hold what its box refuses to take (a length past 5 digits), to reach the refusal behind it. */
    public static void unfilter(Component window, String name) throws Exception
    {
        final JTextField field = part(window, name, JTextField.class);

        Components.run(() -> field.setDocument(new javax.swing.text.PlainDocument()));
    }

    /** Types into a named field and presses Enter. */
    public static void typeAndEnter(Component window, String name, final String text) throws Exception
    {
        final JTextField field = part(window, name, JTextField.class);

        Components.run(() ->
        {
            field.setText(text);
            field.postActionEvent();
        });

        Components.settle();
    }

    /** Picks an item of a named list. */
    public static void pick(Component window, String name, Object item) throws Exception
    {
        Components.select(part(window, name, JComboBox.class), item);

        Components.settle();
    }

    /** Puts a train on a square through Station Settings' Train tab in the editor, picked from its list, and closes the window. */
    public static void placeFromTheList(AutonomyEditorPanel panel, TileKey square, String train) throws Exception
    {
        StationSettingsWindow window = openTrain(panel, square);

        pickTrain(window, train);

        close(window);
    }

    /**
     * Picks a train in the Train tab's list; one the list leaves out through its last row, Another Locomotive..., and
     * that row of the picker it opens (OB-574).
     */
    public static void pickTrain(Component window, String train) throws Exception
    {
        JComboBox<?> list = part(window, "train.train", JComboBox.class);

        if (Components.onTheEventThread(() -> ((javax.swing.DefaultComboBoxModel<?>) list.getModel()).getIndexOf(train) >= 0))
        {
            pick(window, "train.train", train);
            return;
        }

        try (Answering answering = Answering.start(message -> Answering.type(train)))
        {
            pick(window, "train.train", org.traincontrol.util.I18n.t("autosetup.ui.trainsForAnother"));
            // The picker alone, which has no words, answered
            Assert.assertEquals(answering.asked(), java.util.Collections.singletonList(""), "picking " + train + " asked "
                + answering.asked());
        }
    }

    /** The text of a named label or field. */
    public static String text(Component window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            JLabel label = Components.named(window, name, JLabel.class);

            return label != null ? label.getText() : Components.named(window, name, JTextField.class).getText();
        });
    }

    /** A named label's words, past the wrapping. */
    public static String said(Component window, String name)
    {
        return text(window, name).replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
    }

    /** Picks an item of a named list whose door asks, answering by the rule; what was asked. */
    public static List<Answering.Question> pickAndAnswer(Component window, String name, Object item,
        Function<String, Answering.Answer> rule) throws Exception
    {
        try (Answering answering = Answering.start(rule))
        {
            Components.select(part(window, name, JComboBox.class), item);

            Components.settle();

            return answering.questions();
        }
    }

    /** Opens a guard signal window by its pencil in Station Settings, `station.exitGuardChange` or `station.entryGuardChange`. */
    public static javax.swing.JDialog openGuardWindow(Component window, String pencil)
    {
        Components.press(part(window, pencil, AbstractButton.class));

        javax.swing.JDialog guard = awaitGuardWindow();

        Assert.assertNotNull(guard, "precondition: the guard window did not open");

        return guard;
    }

    /** The guard signal window once it shows; null when none does in fifteen seconds. */
    public static javax.swing.JDialog awaitGuardWindow()
    {
        Components.waitFor(() -> guardWindow() != null, 15000);

        return guardWindow();
    }

    /** Posts what the Exit or Entry Guard Signal item of a square's menu calls; its window opens over the panel's. */
    public static void askAboutSignals(final AutonomyEditorPanel panel, final boolean entry, final TileKey square)
    {
        final Object signals = AutonomyPanel.part(panel, "signalPairing");

        SwingUtilities.invokeLater(() -> Reflect.call(signals.getClass(), signals, "askAboutSignals", guard(entry), square));
    }

    /** Adds a guard signal as the guard window's own doors do. */
    public static void addGuard(final AutonomyEditorPanel panel, final boolean entry, final TileKey square,
        final org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal signal)
    {
        final Object signals = AutonomyPanel.part(panel, "signalPairing");
        final Object guard = guard(entry);

        Components.run(() -> Reflect.method(signals.getClass(), "addGuardSignal", guard.getClass(), TileKey.class,
            signal.getClass(), boolean.class).invoke(signals, guard, square, signal, true));
    }

    // The panel's own word for which guard, an enum private to its package
    private static Object guard(boolean entry)
    {
        for (Class<?> inner : AutonomyEditorPanel.class.getDeclaredClasses())
        {
            if (!inner.getSimpleName().equals("Guard")) continue;

            for (Object each : inner.getEnumConstants()) if (each.toString().equals(entry ? "ENTRY" : "EXIT")) return each;
        }

        throw new AssertionError("precondition: the panel has no Guard kind");
    }

    /** The guard signal window (Exit or Entry) showing, or null. */
    public static javax.swing.JDialog guardWindow()
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                String title = each instanceof javax.swing.JDialog ? ((javax.swing.JDialog) each).getTitle() : null;

                if (each.isShowing() && (org.traincontrol.util.I18n.t("autosetup.ui.menuPairSignal").equals(title)
                    || org.traincontrol.util.I18n.t("autosetup.ui.menuPairEntrySignal").equals(title)))
                {
                    return (javax.swing.JDialog) each;
                }
            }

            return null;
        });
    }

    /** The one showing window of this kind, or null. */
    public static <T extends java.awt.Window> T showing(Class<T> kind)
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window each : java.awt.Window.getWindows())
            {
                if (kind.isInstance(each) && each.isShowing()) return kind.cast(each);
            }

            return null;
        });
    }

    /** Whether the square's window offers this control: it opens there, and the control takes clicks. */
    public static boolean offeredInTheWindow(final AutonomyEditorPanel panel, final TileKey tile, final String control)
    {
        return Components.onTheEventThread(() ->
        {
            if (!panel.offersStationSettings(tile)) return false;

            StationSettingsWindow window = panel.openStationSettings(tile);

            boolean live = part(window, control, Component.class).isEnabled();

            panel.closeStationWindows();

            return live;
        });
    }

    /** Whether a named control takes clicks. */
    public static boolean live(Component window, String name)
    {
        return Components.onTheEventThread(() -> part(window, name, Component.class).isEnabled());
    }

    /** Whether a named part is there and on screen. */
    public static boolean shows(Component window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            Component part = Components.named(window, name, Component.class);

            return part != null && part.isShowing();
        });
    }

    /** What a named list shows as its choice. */
    public static Object chosen(Component window, String name)
    {
        return Components.onTheEventThread(part(window, name, JComboBox.class)::getSelectedItem);
    }

    /** The tooltip of a named part, or null. */
    public static String hover(Component window, String name)
    {
        return Components.onTheEventThread(part(window, name, javax.swing.JComponent.class)::getToolTipText);
    }

    /** What the (i) of this row says: `depart`, `which`, `runsThrough`... */
    public static String info(StationSettingsWindow window, String row)
    {
        return Components.onTheEventThread(() -> window.flyoverForTest(row));
    }

    /** Whether a named box or radio is on. */
    public static boolean on(Component window, String name)
    {
        return Components.onTheEventThread(() -> part(window, name, AbstractButton.class).isSelected());
    }

    /** Steps a list with an arrow, down or, at its last answer, up, as the user does (it only shows); what it showed before. */
    public static Object step(JComboBox<?> list)
    {
        Object was = Components.onTheEventThread(list::getSelectedItem);

        Keys.press(list, Components.onTheEventThread(() -> list.getSelectedIndex() < list.getItemCount() - 1)
            ? java.awt.event.KeyEvent.VK_DOWN : java.awt.event.KeyEvent.VK_UP);

        return was;
    }

    /** A control loses the keyboard, as AWT tells it: for now (another window clicked) or for good, to `next` (or none). */
    public static void loseKeyboard(Component focused, boolean forNow, Component next)
    {
        Components.run(() ->
        {
            for (java.awt.event.FocusListener each : focused.getFocusListeners())
            {
                each.focusLost(new java.awt.event.FocusEvent(focused, java.awt.event.FocusEvent.FOCUS_LOST, forNow, next));
            }
        });
        Components.settle();
    }

    /** Another window is clicked, as AWT tells it: the control with the keyboard loses it for now, then the window its focus. */
    public static void toAnotherWindow(java.awt.Window window, Component focused)
    {
        loseKeyboard(focused, true, null);

        Components.run(() ->
        {
            for (java.awt.event.WindowFocusListener each : window.getWindowFocusListeners())
            {
                each.windowLostFocus(new java.awt.event.WindowEvent(window, java.awt.event.WindowEvent.WINDOW_LOST_FOCUS));
            }
        });
        Components.settle();
    }

    /** Marks a point the editor's undo goes back to, as each of its edits does before it writes. */
    public static void undoPoint(LayoutEditor editor)
    {
        Components.run(() -> EditorWindow.call(editor, "snapshotLayout"));
    }

    /** The editor's undo, and Station Settings read again after it. */
    public static void undo(LayoutEditor editor, StationSettingsWindow window)
    {
        Components.run(editor::undo);

        current(window);
    }

    /** The editor's redo, and Station Settings read again after it. */
    public static void redo(LayoutEditor editor, StationSettingsWindow window)
    {
        Components.run(editor::redo);

        current(window);
    }

    /** Aims an open window at other squares, as a click on one of them, or Pick Stations, does. */
    public static void aimAt(StationSettingsWindow window, TileKey... squares)
    {
        Components.run(() -> Reflect.call(StationSettingsWindow.class, window, "aimAt", java.util.Arrays.asList(squares)));

        Components.settle();
    }

    /** Puts a line on the window's strip. */
    public static void sayOnTheStrip(StationSettingsWindow window, String said)
    {
        Components.run(() -> Reflect.call(StationSettingsWindow.class.getSuperclass(), window, "sayOnTheStrip", said));

        Components.settle();
    }

    /** Holds the window's least height as on a screen with this much room; on the event thread. */
    public static void holdTheHeight(StationSettingsWindow window, java.awt.Rectangle usable)
    {
        Reflect.call(StationSettingsWindow.class, window, "holdTheHeight", usable);
    }

    /** Both columns of the settings: the whole of the window about several squares. */
    public static javax.swing.JComponent columns(StationSettingsWindow window)
    {
        return (javax.swing.JComponent) field(StationSettingsWindow.class, window, "columns");
    }

    /** The square the window's picture draws the station on. */
    public static org.traincontrol.gui.layout.LayoutLabel pictured(StationSettingsWindow window)
    {
        Object picture = field(StationSettingsWindow.class, window, "picture");

        return (org.traincontrol.gui.layout.LayoutLabel) field(picture.getClass(), picture, "square");
    }

    /** Does this while the picture knows no answer, so that it draws its track without the ways; on the event thread. */
    public static <T> T withNoWaysPictured(StationSettingsWindow window, java.util.function.Supplier<T> doing)
        throws ReflectiveOperationException
    {
        Object picture = field(StationSettingsWindow.class, window, "picture");
        Object rules = field(picture.getClass(), picture, "rules");

        Reflect.set(picture.getClass(), picture, "rules", null);

        try
        {
            return doing.get();
        }
        finally
        {
            Reflect.set(picture.getClass(), picture, "rules", rules);
        }
    }

    /** Asks the table about these trains alone, as Information For's OK does; on the event thread. */
    public static void askAbout(StationSettingsWindow window, List<String> trains)
    {
        Object matrix = field(StationSettingsWindow.class, window, "matrix");

        Reflect.call(matrix.getClass(), matrix, "choose", trains);
    }

    private static Object field(Class<?> owner, Object of, String name)
    {
        try
        {
            return Reflect.get(owner, of, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not in Station Settings: " + missing, missing);
        }
    }

    /** Stops the window looking at the railway once a second, so it changes only as a claim presses it. */
    public static void stopTheWatch(final StationSettingsWindow window) throws Exception
    {
        final javax.swing.Timer watch = (javax.swing.Timer) field(window.getClass().getSuperclass(), window, "watch");

        Components.run(watch::stop);
    }

    /** Closes a window with its Close button. */
    public static void close(Component window) throws Exception
    {
        press(window, "station.close");
    }

    /** Selects this locomotive in the list of the question on screen and presses OK (`Answering` does not type into lists). */
    public static Answering.Answer choosing(final String... names)
    {
        final List<String> wanted = java.util.Arrays.asList(names);

        return choosingRows(wanted::contains);
    }

    /** The locomotive picker's class (OB-574), package-private in the autonomy editor. */
    public static final String PICKER = "org.traincontrol.gui.autonomyeditor.LocomotivePicker";

    /** The locomotive picker inside `root`, or null. */
    public static java.awt.Container picker(Component root)
    {
        return Components.find(root, javax.swing.JPanel.class, panel -> PICKER.equals(panel.getClass().getName()));
    }

    /** The rows the picker in this dialog lists, top to bottom; a heading among them starts with "# ". */
    public static List<String> pickerRows(final javax.swing.JDialog dialog)
    {
        return Components.onTheEventThread(() ->
        {
            List<String> out = new java.util.ArrayList<>();

            javax.swing.JScrollPane scroll = Components.inside(picker(dialog.getContentPane()), javax.swing.JScrollPane.class);

            for (Component each : ((java.awt.Container) scroll.getViewport().getView()).getComponents())
            {
                if (each instanceof AbstractButton) out.add(((AbstractButton) each).getText());
                else if (each instanceof JLabel) out.add("# " + ((JLabel) each).getText());
            }

            return out;
        });
    }

    /** Where the picker puts a dialog of this size it opens over this window. */
    public static java.awt.Point pickerOver(final java.awt.Window window, final java.awt.Dimension size)
        throws ReflectiveOperationException
    {
        Function<java.awt.Dimension, java.awt.Point> over = Reflect.call(Class.forName(PICKER), null, "over", window);

        return Components.onTheEventThread(() -> over.apply(size));
    }

    /** What Tab from the first train's row of the picker in this dialog hands the keyboard to, or null. */
    public static Component tabFromThePicker(final javax.swing.JDialog dialog)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Container picker = picker(dialog.getContentPane());
            java.lang.reflect.Field focus = Reflect.field(picker.getClass(), "focus");
            Object was = focus.get(picker);
            Component[] sent = new Component[1];

            // A window on a hidden desktop has no keyboard to move: what would have it is caught instead
            focus.set(picker, (java.util.function.Consumer<Component>) to -> sent[0] = to);

            Components.find(picker, AbstractButton.class, b -> b.getName() != null && b.getName().contains(".train."))
                .getActionMap().get("picker.TAB").actionPerformed(null);

            focus.set(picker, was);

            return sent[0];
        });
    }

    /** Waits for the locomotive picker, then presses `train`'s row in it and OK, for a door whose other questions wait. */
    public static void answerThePicker(String train)
    {
        java.util.function.Supplier<java.awt.Container> showing = () ->
        {
            for (java.awt.Window w : java.awt.Window.getWindows()) if (w.isShowing() && picker(w) != null) return picker(w);
            return null;
        };

        Assert.assertTrue(Components.waitFor(() -> Components.onTheEventThread(showing::get) != null, 10000),
            "no locomotive picker opened");

        Components.run(() ->
        {
            java.awt.Container picker = showing.get();

            Components.find(picker, AbstractButton.class, b -> String.valueOf(b.getName()).endsWith(".train." + train)).doClick();
            Components.find(SwingUtilities.getWindowAncestor(picker), javax.swing.JButton.class,
                b -> String.valueOf(b.getName()).endsWith(".ok")).doClick();
        });
    }

    /** Ticks the locomotive picker's rows (OB-574) that `row` takes, by name, and unticks the rest. */
    public static void tickRows(Component picker, java.util.function.Predicate<String> row)
    {
        for (AbstractButton each : support.Components.all(picker, AbstractButton.class,
            b -> b.getName() != null && b.getName().contains(".train.")))
        {
            if (each.isSelected() != row.test(each.getName().substring(each.getName().indexOf(".train.") + 7))) each.doClick();
        }
    }

    /** Selects every row of the list of the question on screen, or ticks the picker's, that `row` takes; presses OK. */
    public static Answering.Answer choosingRows(final java.util.function.Predicate<String> row)
    {
        Components.run(() ->
        {
            for (java.awt.Window w : java.awt.Window.getWindows())
            {
                if (!w.isShowing()) continue;

                Component picker = picker(w);

                if (picker != null) tickRows(picker, row);

                JOptionPane pane = Components.find(w, JOptionPane.class, null);

                if (pane == null) continue;

                @SuppressWarnings("unchecked")
                javax.swing.JList<String> list = Components.find(pane, javax.swing.JList.class, null);

                if (list == null) continue;

                list.clearSelection();

                for (int i = 0; i < list.getModel().getSize(); i++)
                {
                    if (row.test(String.valueOf(list.getModel().getElementAt(i)))) list.addSelectionInterval(i, i);
                }
            }
        });

        return Answering.pressAt(0);
    }

    /** The heading put on top of a {@link #diagramMenu}, as the right-click puts it there. */
    public static void head(final javax.swing.JPopupMenu menu)
    {
        Components.run(() -> Reflect.call(menu.getClass(), menu, "headline"));
    }

    /**
     * The track diagram's right-click menu on a square, built as a right-click builds it: the paths gathered off the
     * event thread, the menu made on it.  Call it off the event thread.
     */
    public static javax.swing.JPopupMenu diagramMenu(final org.traincontrol.gui.TrainControlUI ui, final TileKey square)
        throws Exception
    {
        return diagramMenu(ui, square, Components.onTheEventThread(() -> ui.stationCaptions().getAutonomyPointForTile(square)));
    }

    /** The same, for the railway's Point the menu is about. */
    public static javax.swing.JPopupMenu diagramMenu(final org.traincontrol.gui.TrainControlUI ui, final TileKey square,
        org.traincontrol.automation.Point standing) throws Exception
    {
        final Class<?> menuClass = Class.forName("org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu");

        final java.lang.reflect.Method gather = menuClass.getDeclaredMethod("gatherPathOptions",
            DiagramAutonomyContextMenu.Main.class, org.traincontrol.automation.Point.class);

        gather.setAccessible(true);

        final java.lang.reflect.Constructor<?> make = menuClass.getDeclaredConstructor(
            DiagramAutonomyContextMenu.Main.class, TileKey.class, TileKey.class,
            Class.forName("org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu$PathOptions"));

        make.setAccessible(true);

        final Object options = gather.invoke(null, ui, standing);

        return Components.onTheEventThread(() -> (javax.swing.JPopupMenu) make.newInstance(ui, square, square, options));
    }
}
