package ui;

import java.awt.Component;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.LogTap;
import support.Menus;
import support.Questions;
import support.Scenario;
import support.Teardown;
import support.TestStation;

/**
 * Mass Assign Locomotive Train Lengths' prompt has the keyboard in the real editor window - on the first train, after a
 * length is refused, and on the next train (MT-474).
 *
 * Adam: "Works, make sure the text field is focused by default."  A desktop that will not give the editor the keyboard
 * at all says so as a skip; the naming claims type their answer into the prompt, so there they fail.
 *
 * On the frozen railway (OB-111).  The two trains measured here are given back their lengths afterwards.
 *
 * @author Adam
 */
public class testTheLengthPromptHasTheKeyboard
{
    private static final String PAGE = "1 - Main";

    /** The walks, each by the key of its Bulk Tools item, which is its prompt's title too. */
    private static final String TRAINS = "autosetup.ui.menuMassAssignTrainLengths";
    private static final String NAMES = "autosetup.ui.btnNameEverything";

    private static LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static LayoutEditor editor;

    private static final List<Locomotive> unmeasured = new ArrayList<>();
    private static final List<Integer> theirLengths = new ArrayList<>();

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the autonomy editor and its prompts need a display");

        sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));

        // THE WHOLE APPLICATION, as testNonAtomicRoutesNeedTheirLengths starts it: only its own start-up puts the
        // setup's trains on the running railway, and the walk is about those.
        model = TestStation.simulatedWithWindowInDebug();

        model.setNetworkCommState(false);

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "precondition: there is no main window");

        Components.drain(2);

        session = ui.getAutonomySession();

        if (session == null || session.getStore().getActiveConfiguration() == null || !model.hasAutoLayout())
        {
            throw new AssertionError("no autonomy configuration, so there is no walk to open");
        }

        // TWO TRAINS WITH NO LENGTH, the walk's subject - standing on the page on screen, so each is outlined and
        // scrolled to before it is asked about, as it is when the operator is looking at his trains.
        Set<String> onThisPage = new HashSet<>();

        for (Map.Entry<TileKey, String> placed : session.trains().placementsAutonomyWillWrite().entrySet())
        {
            if (PAGE.equals(placed.getKey().getPage())) onThisPage.add(placed.getValue());
        }

        List<Locomotive> running = new ArrayList<>(model.getAutoLayout().getLocomotivesToRun());

        running.removeIf(l -> l == null || !onThisPage.contains(l.getName()));
        running.sort((a, b) -> a.getName().compareTo(b.getName()));

        if (running.size() < 2) throw new AssertionError("the frozen railway places fewer than two trains on " + PAGE);

        for (Locomotive loc : running.subList(0, 2))
        {
            unmeasured.add(loc);
            theirLengths.add(loc.getTrainLength());
            loc.setTrainLength(0);
        }

        final LayoutDiagram page = model.getLayout(PAGE);

        if (page == null) throw new AssertionError("no page " + PAGE);

        editor = Components.onTheEventThread(() -> new LayoutEditor(page, 30, ui, 0));

        Components.run(() ->
        {
            editor.render();
            editor.setAutonomyMode(session);
            editor.setVisible(true);
            editor.toFront();
        });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            closeEveryPrompt();

            for (int i = 0; i < unmeasured.size(); i++) unmeasured.get(i).setTrainLength(theirLengths.get(i));
        }
        finally
        {
            Teardown.close(sandbox, model, editor, ui);
        }
    }

    /**
     * The first prompt, the prompt after a refused length, and the next train's prompt each have the number field
     * focused.
     */
    @Test
    public void testEveryPromptOfTheWalkHasTheFieldFocused() throws Exception
    {
        awaitTheEditorFocused();

        JDialog first = startedFrom(TRAINS);

        JTextField field = focusedField(first, "the first train's prompt");

        // A REFUSED LENGTH: 0 is not a train length, and the same prompt comes back after the sentence saying so.
        type(field, "0");

        closeMessage(awaitMessage(first, TRAINS, "0 was typed and no refusal appeared"));

        JDialog again = awaitPrompt(first, TRAINS);

        field = focusedField(again, "the prompt asked again after 0 was refused");

        type(field, "3");

        JDialog second = awaitPrompt(again, TRAINS);

        focusedField(second, "the second train's prompt, after the first was answered");

        answer(second, I18n.t("ui.cancel"));
    }

    /**
     * And started the way a person starts it: the real right-click menu, Bulk Tools open, and the item released on.
     *
     * A release on a menu item is handled by Swing's own menu code, which takes the whole menu down and only then runs
     * the item's action; `doClick` runs it with nothing taken down.  The release is given to the item as an event
     * rather than made with the mouse, because a locked desktop, where these tests run unattended, drops synthetic
     * mouse input.
     */
    @Test(dependsOnMethods = "testEveryPromptOfTheWalkHasTheFieldFocused")
    public void testThePromptOpenedFromTheRightClickMenuHasTheFieldFocused() throws Exception
    {
        awaitTheEditorFocused();

        final TileKey track = aSquareOfTrack();

        final JMenuItem item = Components.onTheEventThread(() ->
        {
            AutonomyEditorPanel.of(editor).tileRightClicked(track, null, editor.getContentPane(), 40, 40);

            JPopupMenu shown = Components.popupShowing();
            JMenu bulk = (JMenu) Menus.find(shown, I18n.t("autosetup.ui.menuBulkTools"));

            if (bulk == null) return null;

            // OPEN, as hovering it opens it.
            MenuSelectionManager.defaultManager().setSelectedPath(
                new MenuElement[] { shown, bulk, bulk.getPopupMenu() });

            return trainWalkIn(bulk);
        });

        assertNotNull(item, "precondition: the square's right-click menu has no Bulk Tools holding Mass Assign Train"
            + " Lengths");

        // THE RELEASE, as a button let go over the middle of the item.
        SwingUtilities.invokeLater(() ->
        {
            long now = System.currentTimeMillis();
            int x = item.getWidth() / 2;
            int y = item.getHeight() / 2;

            item.dispatchEvent(new MouseEvent(item, MouseEvent.MOUSE_PRESSED, now,
                InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, MouseEvent.BUTTON1));

            item.dispatchEvent(new MouseEvent(item, MouseEvent.MOUSE_RELEASED, now,
                0, x, y, 1, false, MouseEvent.BUTTON1));
        });

        JDialog first = awaitPrompt(null, TRAINS);

        focusedField(first, "the first train's prompt, opened from the right-click menu");

        answer(first, I18n.t("ui.cancel"));
    }

    /**
     * Name Everything asks in the same prompt: its field has the keyboard, and its long question wraps (OB-371).
     *
     * MUTATION: give `askForName` its own prompt again, labeled `new JLabel(question)`: red on the wrapping.
     */
    @Test
    public void testTheNamePromptHasTheFieldFocusedAndWrapsItsQuestion() throws Exception
    {
        awaitTheEditorFocused();

        final Map<TileKey, String> before = namesOnThePage();

        // The walk needs one to ask about
        unname(before.keySet().iterator().next());

        try
        {
            JDialog prompt = startedFrom(NAMES);

            final List<JLabel> labels = Components.all((Component) Questions.pane(prompt).getMessage(), JLabel.class, null);

            focusedField(prompt, "Name Everything's prompt");

            answer(prompt, I18n.t("ui.cancel"));

            String question = labels.isEmpty() ? null : labels.get(labels.size() - 1).getText();

            assertTrue(question != null && question.startsWith("<html><body style='width"),
                "Name Everything's question runs on one line instead of wrapping: " + question);
        }
        finally
        {
            putBack(before);
        }
    }

    /**
     * Name Everything refuses a name another square already has, says so, and asks again; the free name typed next is
     * stored and the taken one is not (OB-376; Adam, MT-815: "shouldn't a name that's already taken be refused?").
     *
     * MUTATION: drop the `isPointNameTaken` test from `whyNotNamed`: red, as no refusal appears.
     */
    @Test
    public void testNameEverythingRefusesATakenName() throws Exception
    {
        final Map<TileKey, String> before = namesOnThePage();
        final TileKey sensor = before.keySet().iterator().next();
        final String taken = aPlainNameNotOn(sensor);
        final String free = "OB376 Free Name";

        unname(sensor);

        // Every square the walk can ask about, any of which may come first
        final Map<TileKey, String> askedAbout = namesOnTheEventThread();

        askedAbout.values().removeIf(name -> name != null && !name.trim().isEmpty());

        try
        {
            JDialog prompt = startedFrom(NAMES);

            type(fieldIn(prompt), taken);

            final String said = readAndClose(awaitMessage(prompt, NAMES, "\"" + taken + "\", another square's name,"
                + " was typed into Name Everything and no refusal appeared"));

            assertTrue(said.contains(I18n.f("autosetup.ui.errorPointNameTaken", taken)),
                "Name Everything's refusal of a taken name does not say it is taken: " + said);

            JDialog again = awaitPrompt(prompt, NAMES);

            type(fieldIn(again), free);

            // The walk goes on to the next square, or ends
            Thread.sleep(500);
            closeEveryPrompt();

            final List<TileKey> holdingTaken = squaresWhoseName(name -> taken.equalsIgnoreCase(name.trim()));
            final List<TileKey> holdingFree = squaresWhoseName(free::equals);

            assertEquals(holdingTaken.size(), 1, "the taken name was stored by Name Everything as well: " + holdingTaken);
            assertEquals(holdingFree.size(), 1, "the free name typed after the refusal was not stored: " + holdingFree);
            assertTrue(askedAbout.containsKey(holdingFree.get(0)), "the free name went on a square the walk does not ask"
                + " about: " + holdingFree);
        }
        finally
        {
            closeEveryPrompt();
            putBack(before);
        }
    }

    /**
     * A name with quotation marks typed into Name Everything is stored without them, as every door that names a square
     * stores it (OB-578): the running layout drops them, so a quoted name in the setup matches nothing there.
     *
     * MUTATION: in `asAName` keep the quotes: red, the quotes are stored.
     */
    @Test
    public void testNameEverythingTakesOutQuotes() throws Exception
    {
        final Map<TileKey, String> before = namesOnThePage();
        final AtomicInteger asked = new AtomicInteger();

        // The first question named, the walk stopped at the next
        try (Answering answering = Answering.start(message -> asked.getAndIncrement() == 0
            ? Answering.type("OB578 \"Quoted\" Name") : Answering.press(I18n.t("ui.cancel"))))
        {
            unname(before.keySet().iterator().next());

            Components.press(bulkItem(NAMES));

            assertTrue(Components.waitFor(() -> namesOnTheEventThread().toString().contains("OB578"), 10000),
                "Name Everything named nothing: " + answering.asked());

            assertTrue(namesOnTheEventThread().containsValue("OB578 Quoted Name"), "Name Everything stored the quotes"
                + " typed: " + namesOnTheEventThread().values());
        }
        finally
        {
            closeEveryPrompt();
            putBack(before);
        }
    }

    /**
     * Set Name (Control+S) takes quotation marks out of a name, and says so (OB-578).
     *
     * MUTATION: drop the warning from `promptName`: red, nothing is said.
     */
    @Test
    public void testSetNameTakesOutQuotesAndSaysSo() throws Exception
    {
        final Map<TileKey, String> before = namesOnThePage();
        final TileKey sensor = before.keySet().iterator().next();
        final String prompt = I18n.t("autosetup.ui.promptPointName");

        try (Answering answering = Answering.start(
            message -> prompt.equals(message) ? Answering.type("OB578 \"Typed\" Name") : null))
        {
            SwingUtilities.invokeLater(() -> AutonomyEditorPanel.of(editor).promptNameFor(sensor));

            assertTrue(answering.awaitAsked(2, 10000), "Set Name asked, then said nothing: " + answering.asked());

            assertEquals(answering.asked().get(1), I18n.t("autosetup.ui.warnQuotesStrippedFromName"),
                "Set Name did not say the quotes are taken out");

            assertTrue(Components.waitFor(() -> "OB578 Typed Name".equals(namesOnTheEventThread().get(sensor)),
                10000), "Set Name did not store the name without its quotes: " + namesOnTheEventThread().get(sensor));
        }
        finally
        {
            closeEveryPrompt();
            putBack(before);
        }
    }

    /**
     * A Name Everything walk rebuilds the running layout once, at its end, not once a name inside the next prompt (on
     * a large layout each rebuild holds the prompt back half a second); the names it gave are stored.
     *
     * MUTATION: have `applyName` call `setupChanged`, and each name loads the configuration.
     */
    @Test(timeOut = 120000)
    public void testNameEverythingRebuildsTheRailwayOnce() throws Exception
    {
        final Map<TileKey, String> before = namesOnThePage();
        final List<TileKey> blanked = new ArrayList<>(before.keySet());

        assertTrue(blanked.size() >= 3, "precondition: " + PAGE + " has fewer than three sensors to name");

        final List<String> said = Collections.synchronizedList(new ArrayList<>());
        final Handler tap = LogTap.messagesInto(said);
        final Logger at = Logger.getLogger(MarklinControlStation.class.getName());
        final AtomicInteger asked = new AtomicInteger();

        // Three names, then the walk stopped at the next square if there is one
        try (Answering answering = Answering.start(message -> asked.get() < 3
            ? Answering.type("OB578 Walk " + asked.incrementAndGet()) : Answering.press(I18n.t("ui.cancel"))))
        {
            unname(blanked.get(0), blanked.get(1), blanked.get(2));
            Components.settle();
            at.addHandler(tap);

            Components.press(bulkItem(NAMES));

            assertTrue(Components.waitFor(() -> namesOnTheEventThread().values().containsAll(Arrays.asList(
                "OB578 Walk 1", "OB578 Walk 2", "OB578 Walk 3")), 20000), "Name Everything did not store the three names: "
                + answering.asked());

            // The page has more unnamed sensors, so the walk ends at a fourth prompt the answering thread cancels in
            // its own time; the walk's rebuild follows that
            String loaded = I18n.f("autosetup.ui.infoLoadedConfiguration", ui.getActiveDiagramConfiguration());
            Components.waitFor(() -> new ArrayList<>(said).stream().anyMatch(line -> line.contains(loaded)),
                20000);
            Components.settle();

            List<String> rebuilds = new ArrayList<>(said);
            rebuilds.removeIf(line -> !line.contains(loaded));

            assertEquals(rebuilds.size(), 1, "a walk of three names did not rebuild the running layout once: " + said);
        }
        finally
        {
            at.removeHandler(tap);
            closeEveryPrompt();
            putBack(before);
        }
    }

    /** A square of track on the page. */
    private static TileKey aSquareOfTrack()
    {
        final LayoutDiagram page = model.getLayout(PAGE);

        for (int x = 0; x < 60; x++)
        {
            for (int y = 0; y < 60; y++)
            {
                LayoutDiagramComponent c = page.getComponent(x, y);

                if (c != null && !c.isText()) return new TileKey(PAGE, x, y);
            }
        }

        throw new AssertionError("precondition: " + PAGE + " has no square of track");
    }

    /** A name another square than this one has, plain text so that a refusal's markup is not in the way. */
    private static String aPlainNameNotOn(TileKey square)
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey other : session.getStore().getNamedTiles())
            {
                String name = session.getStore().getPointName(other);

                if (!other.equals(square) && name != null && name.trim().matches("[A-Za-z0-9 ]+")) return name.trim();
            }

            throw new AssertionError("precondition: no other square has a plain name to reuse");
        });
    }

    /** The squares, on any page, with such a name. */
    private static List<TileKey> squaresWhoseName(Predicate<String> which)
    {
        return Components.onTheEventThread(() ->
        {
            List<TileKey> holding = new ArrayList<>();

            for (TileKey tile : session.getStore().getNamedTiles())
            {
                String name = session.getStore().getPointName(tile);

                if (name != null && which.test(name)) holding.add(tile);
            }

            return holding;
        });
    }

    /** Takes the names off these sensors, so that Name Everything has something to ask; `putBack` gives them back. */
    private static void unname(TileKey... sensors)
    {
        Components.run(() ->
        {
            for (TileKey sensor : sensors) session.stations().setPointName(sensor, "");

            AutonomyEditorPanel.of(editor).refresh();
        });
    }

    /** Every sensor on the page and its name; a precondition that there is one. */
    private static Map<TileKey, String> namesOnThePage() throws Exception
    {
        Map<TileKey, String> names = namesOnTheEventThread();

        assertTrue(!names.isEmpty(), "precondition: " + PAGE + " has no sensor to name");

        return names;
    }

    private static Map<TileKey, String> namesOnTheEventThread()
    {
        return Components.onTheEventThread(() ->
        {
            Map<TileKey, String> names = new LinkedHashMap<>();

            for (TileKey tile : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(tile.getPage())) names.put(tile, session.getStore().getPointName(tile));
            }

            return names;
        });
    }

    /** Gives every sensor on the page back the name it had. */
    private static void putBack(Map<TileKey, String> names) throws Exception
    {
        Components.run(() ->
        {
            for (Map.Entry<TileKey, String> each : names.entrySet())
            {
                String was = each.getValue() == null ? "" : each.getValue();

                if (!Objects.equals(session.getStore().getPointName(each.getKey()), each.getValue()))
                {
                    session.stations().setPointName(each.getKey(), was);
                }
            }

            AutonomyEditorPanel.of(editor).refresh();
        });
    }

    /**
     * Mass Assign Lengths and Mass Assign Station Max Train Lengths ask in the same prompt: the number field has the
     * keyboard, Enter after a number submits it and the walk moves on, and Escape on the next prompt stops the walk
     * (MT-454, MT-520).  The railway's lengths and maxima are cleared so there is something to ask, and the setup is put
     * back after.
     *
     * MUTATION: in `askInWalkPrompt` give the option pane `answers[0]` as its initial value instead of null and drop the
     * two `field.requestFocusInWindow()` calls, and the keyboard goes to the OK button; make the field's Enter answer
     * `answers[2]`, and no second prompt comes.
     */
    @Test
    public void testTheLengthsAndMaximaWalksTakeEnterAndEscapeInTheFocusedField() throws Exception
    {
        awaitTheEditorFocused();

        final JSONObject was = session.edits().snapshotSetup();

        try
        {
            Components.run(() ->
            {
                session.lengths().clearEveryTileLength();
                session.lengths().clearEveryMaxTrainLength();
            });

            for (String key : new String[] {"autosetup.ui.menuMassAssignLengths",
                "autosetup.ui.menuMassAssignMaxTrainLengths"})
            {
                JDialog first = startedFrom(key);

                type(focusedField(first, "the first prompt of " + I18n.t(key)), "3");

                final JDialog second = awaitPrompt(first, key);

                final JTextField next = focusedField(second, "the prompt after Enter in " + I18n.t(key));

                Components.run(() -> press(next, KeyEvent.VK_ESCAPE));

                assertTrue(Components.waitFor(() -> !Components.onTheEventThread(second::isShowing), 5000),
                    "Escape did not close the " + I18n.t(key) + " prompt");
            }
        }
        finally
        {
            closeEveryPrompt();

            Components.run(() ->
            {
                session.edits().restoreSetup(was);
                AutonomyEditorPanel.of(editor).refresh();
            });
        }
    }

    /** Clicks the Bulk Tools item and waits for the walk's first prompt, titled by the item's key. */
    private static JDialog startedFrom(String key)
    {
        final AbstractButton item = bulkItem(key);

        assertTrue(item.isEnabled(), "precondition: " + I18n.t(key) + " is grayed with something to ask about");

        Components.press(item);

        return awaitPrompt(null, key);
    }

    private static JTextField fieldIn(JDialog prompt)
    {
        return focusedField(prompt, "the prompt that is typed into");
    }

    private static void awaitTheEditorFocused()
    {
        if (!Components.waitFor(() ->
        {
            if (Components.onTheEventThread(editor::isFocused)) return true;

            Components.run(() ->
            {
                editor.toFront();
                editor.requestFocus();
            });

            return false;
        }, 5000)) throw new SkipException("this desktop did not give the autonomy editor the keyboard, so where it goes"
            + " inside a prompt cannot be seen");
    }

    /**
     * The prompt's number field, once it has the keyboard - waited for, because the focus arrives after the window is
     * shown.  Fails naming where the keyboard went instead.
     */
    private static JTextField focusedField(JDialog prompt, String which)
    {
        final KeyboardFocusManager keyboard = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        final Component[] owner = new Component[1];

        if (Components.waitFor(() ->
        {
            owner[0] = Components.onTheEventThread(keyboard::getFocusOwner);

            return owner[0] instanceof JTextField && SwingUtilities.getWindowAncestor(owner[0]) == prompt;
        }, 3000)) return (JTextField) owner[0];

        final Window active = Components.onTheEventThread(keyboard::getFocusedWindow);

        answer(prompt, I18n.t("ui.cancel"));

        throw new AssertionError("on " + which + " the keyboard is not in the number field - it is on "
            + (owner[0] == null ? "nothing" : owner[0].getClass().getSimpleName()) + " in "
            + (active == null ? "no window" : describe(active)) + ", so what is typed goes nowhere.  Adam, MT-474:"
            + " \"make sure the text field is focused by default\"");
    }

    /** Types into the field and presses Enter on it, as a person does. */
    private static void type(JTextField field, String text)
    {
        Components.run(() ->
        {
            field.setText(text);

            press(field, KeyEvent.VK_ENTER);
        });
    }

    /** One key pressed on the field, as the keyboard presses it; on the event thread. */
    private static void press(JTextField field, int key)
    {
        field.dispatchEvent(new KeyEvent(field, KeyEvent.KEY_PRESSED,
            System.currentTimeMillis(), 0, key, KeyEvent.CHAR_UNDEFINED));
    }

    private static AbstractButton bulkItem(String key)
    {
        final AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor);

        if (!TRAINS.equals(key)) return AutonomyPanel.bulkItem(panel, I18n.t(key));

        AbstractButton item = trainWalkIn(Components.onTheEventThread(panel::buildBulkMenuForTest));

        assertNotNull(item, "precondition: Bulk Tools has no Mass Assign Locomotive Train Lengths item");

        return item;
    }

    /** The train walk's item, by its name: its text carries the count (MT-533). */
    private static JMenuItem trainWalkIn(JMenu bulk)
    {
        return Components.named(bulk, "massAssignTrainLengths", JMenuItem.class);
    }

    /** The prompt of the walk with this key, once it shows, another window than the one given. */
    private static JDialog awaitPrompt(JDialog notThisOne, String key)
    {
        return awaitDialog(dialog -> dialog != notThisOne && I18n.t(key).equals(dialog.getTitle()),
            "no " + I18n.t(key) + " prompt appeared");
    }

    /** The refusal: a dialog on screen that is neither the prompt it answers nor titled as one. */
    private static JDialog awaitMessage(JDialog prompt, String key, String failure)
    {
        return awaitDialog(dialog -> dialog != prompt && !I18n.t(key).equals(dialog.getTitle()), failure);
    }

    private static JDialog awaitDialog(Predicate<JDialog> which, String failure)
    {
        final JDialog[] found = new JDialog[1];

        if (!Components.waitFor(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing() && which.test((JDialog) window))
                {
                    found[0] = (JDialog) window;
                }
            }

            return found[0] != null;
        }, 10000)) throw new AssertionError(failure + ".  Showing now: " + showing());

        return found[0];
    }

    /** The message a refusal shows, read before the refusal is closed. */
    private static String readAndClose(JDialog refusal)
    {
        String said = Components.onTheEventThread(() -> String.valueOf(Questions.pane(refusal).getMessage()));

        closeMessage(refusal);

        return said;
    }

    private static void closeMessage(JDialog message)
    {
        Components.run(() ->
        {
            JOptionPane pane = Questions.pane(message);

            if (pane != null) pane.setValue(JOptionPane.OK_OPTION);
            else message.dispose();
        });
    }

    /** Presses one of the prompt's buttons, the way a click does: by giving the option pane that value. */
    private static void answer(JDialog dialog, String button)
    {
        Components.run(() ->
        {
            JOptionPane pane = Questions.pane(dialog);

            if (pane == null) return;

            for (Object option : pane.getOptions())
            {
                if (button.equals(option)) pane.setValue(option);
            }
        });
    }

    private static void closeEveryPrompt() throws Exception
    {
        for (int round = 0; round < 10; round++)
        {
            boolean any = false;

            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing())
                {
                    any = true;

                    answer((JDialog) window, I18n.t("ui.cancel"));
                    closeMessage((JDialog) window);
                }
            }

            if (!any) return;

            Thread.sleep(200);
        }
    }

    private static String showing()
    {
        StringBuilder open = new StringBuilder();

        for (Window window : Window.getWindows())
        {
            if (window.isShowing()) open.append(open.length() > 0 ? ", " : "").append(describe(window));
        }

        return open.length() == 0 ? "nothing" : open.toString();
    }

    private static String describe(Window window)
    {
        String title = window instanceof JDialog ? ((JDialog) window).getTitle()
            : window instanceof Frame ? ((Frame) window).getTitle() : "";

        return window.getClass().getSimpleName() + " \"" + title + "\"";
    }
}
