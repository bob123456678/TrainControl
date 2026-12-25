package ui;

import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.event.MenuListener;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AutonomyPanel;
import support.Components;
import support.EditorWindow;
import support.FrozenEditor;
import support.LayoutSandbox;
import support.MainWindow;
import support.Questions;
import static support.StationDoors.pressAndAnswer;

/**
 * Three doors of the autonomy setup, pressed as the user presses them and answered both ways: Bulk Tools' Allow Every
 * Path (in the editor, and on the track diagram's own menu, which saves at once), Pair with a Link... on a link's
 * right-click menu, and the Autonomy menu's Delete This Layout's Whole Autonomy Setup.
 *
 * Each claim opens its own sandboxed railway (the frozen copy, or the single-switch scenario for the deletion), builds
 * the menu the user would open, answers the real dialog, and reads the setup in memory and then back from the files.
 */
public class testTheAutonomyEditorsBulkDoors
{
    private static final String PAGE = "1 - Main";

    private static FrozenEditor frozen;
    private static AutonomySession session;
    private static LayoutEditor editor;

    // ---------------------------------------------------------------- Allow Every Path

    /**
     * In the editor, Allow Every Path asks how many squares it will open, and a Yes opens them all: no square is left
     * one-way or closed, the diagram's directions read both ways, the selection goes, the strip says how many were
     * opened, and Save writes it.
     *
     * MUTATION: drop `session.allowEveryPath()` from `allowEveryPath`, and the Yes opens nothing; drop
     * `selection.clear()` from `squaresChangedInBulk`, and the selection stays.
     */
    @Test
    public void testAllowEveryPathAnsweredYesOpensEverySquare() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            Map<TileKey, List<RouteId>> shut = someSquaresAreShut();

            int count = shut.size();

            Set<TileKey> selection = AutonomyPanel.selection(panel());

            TileKey picked = shut.keySet().iterator().next();

            Components.onTheEventThread(() -> selection.add(picked));

            List<String> asked = pressAndAnswer(editorBulkItem(count), message -> Answering.press(Questions.YES));

            assertEquals(asked, Collections.singletonList(I18n.f("autolayout.ui.confirmAllowEveryPath" + I18n.countForm(count),
                count)), "the editor's question is not the one that says how many squares and that Cancel undoes it");

            assertEquals(session.directions().routesNotOpenBothWays().size(), 0, "squares are still one-way or closed after Yes: "
                + session.directions().routesNotOpenBothWays().keySet());

            assertTrue(Components.onTheEventThread(() -> selection.isEmpty()),
                "the selection outlived Allow Every Path");

            assertEquals(AutonomyPanel.strip(panel()), I18n.f("autosetup.ui.infoEveryPathAllowed", count),
                "the strip does not say how many squares were opened");

            for (Map.Entry<TileKey, List<RouteId>> square : shut.entrySet())
            {
                for (RouteId road : square.getValue())
                {
                    assertEquals(session.getGraph().getDirection(square.getKey(), road), Direction.BOTH,
                        square.getKey() + "'s road " + road + " is not drawn both ways after Yes");
                }
            }

            AbstractButton again = AutonomyPanel.bulkItem(panel(), I18n.f("autolayout.ui.menuAllowEveryPath",
                Components.onTheEventThread(() -> session.directions().routesNotOpenBothWays().size())));

            assertFalse(again.isEnabled(), "Allow Every Path is still offered with nothing left to open");

            assertEquals(frozen.saveAndReadBack(editor).directions().routesNotOpenBothWays().size(), 0, "Save did not keep the opened squares");
        });
    }

    /**
     * Answered No, it opens nothing: the same squares are shut in the editor and in the files after Save.
     *
     * MUTATION: in `allowEveryPath`, go back only when the dialog was closed (`== CLOSED_OPTION`), and No falls through
     * to the opening; this and the diagram's No below go red.
     */
    @Test
    public void testAllowEveryPathAnsweredNoOpensNothing() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            Map<TileKey, List<RouteId>> shut = someSquaresAreShut();

            pressAndAnswer(editorBulkItem(shut.size()), message -> Answering.press(Questions.NO));

            assertEquals(session.directions().routesNotOpenBothWays(), shut, "No changed what is shut");

            assertEquals(frozen.saveAndReadBack(editor).directions().routesNotOpenBothWays(), shut, "after No and Save, the files differ");
        });
    }

    /**
     * The warning says Cancel undoes it, and it does: after a Yes, the editor's Cancel (answered Yes to throwing the
     * changes away) puts every square back as it was.
     *
     * MUTATION: in the editor's Cancel, skip `autonomy.restoreSetup`, and the opened squares stay open.
     */
    @Test
    public void testCancelingTheEditorShutsThemAgain() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            Map<TileKey, List<RouteId>> shut = someSquaresAreShut();

            pressAndAnswer(editorBulkItem(shut.size()), message -> Answering.press(Questions.YES));

            assertEquals(session.directions().routesNotOpenBothWays().size(), 0, "precondition: Yes opened nothing");

            try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
            {
                Components.press(Components.withText(editor, I18n.t("ui.cancel")));

                assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 15000), "Cancel did not close the editor");
            }

            assertEquals(session.directions().routesNotOpenBothWays(), shut, "Cancel did not put the squares back as they were");
        });
    }

    /**
     * On the track diagram's own menu there is no Cancel to undo it, so the question says the opening is saved at once,
     * and a Yes writes the setup there and then.
     *
     * MUTATION: in `onThisSurface`, give the diagram the editor's wording (`return key;`), and the question promises a
     * Cancel it does not have.  The write itself goes out three ways (the panel's change callback, the item's
     * `refresh()` and the rebuild), so removing any one leaves it green.
     */
    @Test
    public void testTheDiagramsMenuSavesAtOnceAfterYes() throws Exception
    {
        onARailway("live-snapshot", false, () ->
        {
            Map<TileKey, List<RouteId>> shut = someSquaresAreShut();

            int count = shut.size();

            List<String> asked = pressAndAnswer(diagramBulkItem(count), message -> Answering.press(Questions.YES));

            assertEquals(asked, Collections.singletonList(I18n.f(
                "autolayout.ui.confirmAllowEveryPathAtOnce" + I18n.countForm(count), count)),
                "the diagram's question does not say the opening is saved at once");

            assertEquals(readBack().directions().routesNotOpenBothWays().size(), 0, "the files still have shut squares, so Yes was not"
                + " saved");
        });
    }

    /** And a No on the diagram's menu leaves the files as they were. */
    @Test
    public void testTheDiagramsMenuLeavesTheFilesAfterNo() throws Exception
    {
        onARailway("live-snapshot", false, () ->
        {
            Map<TileKey, List<RouteId>> shut = someSquaresAreShut();

            pressAndAnswer(diagramBulkItem(shut.size()), message -> Answering.press(Questions.NO));

            assertEquals(readBack().directions().routesNotOpenBothWays(), shut, "No on the diagram's menu changed the files");
        });
    }

    // ---------------------------------------------------------------- Pair with a Link

    /**
     * Pair with a Link... lists every other link of the kind, and pairing with the one chosen makes the two partners of
     * each other, whatever either was paired with.
     *
     * MUTATION: in `pairFromList`, pair with `candidates.get(0)` whichever is chosen, and the first listed is paired.  Leave out
     * `UiStyle.plain` there, and a name that looks like HTML is drawn as HTML (OB-765).
     */
    @Test
    public void testPairingWithTheLinkChosenFromTheList() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            List<TileKey> links = linksOnTheRailway();

            TileKey from = links.get(0);

            List<TileKey> others = new ArrayList<>(links.subList(1, links.size()));

            TileKey chosen = others.get(others.size() - 1);

            List<String> listed = new ArrayList<>();

            pressAndAnswer(tileItem(from, I18n.t("autosetup.ui.menuPairLink")), pickingFromTheList(chosen, listed));

            assertEquals(listed.size(), others.size(), "the list does not offer each other link once: " + listed);

            for (TileKey other : others)
            {
                assertTrue(containsOne(listed, other.toString()), other + " is not in the list: " + listed);
            }

            assertFalse(containsOne(listed, from.toString()), "the list offers the link its own partner: " + listed);

            assertEquals(session.getStore().getPortalPartner(from), chosen, "the link is not paired with the one chosen");
            assertEquals(session.getStore().getPortalPartner(chosen), from, "a pairing is not mutual");

            assertEquals(frozen.saveAndReadBack(editor).getStore().getPortalPartner(from), chosen, "Save did not keep the pairing");
        });
    }

    /**
     * Canceling the list pairs nothing: every link keeps its partner.
     *
     * MUTATION: in `pairFromList`, go on to pair when the dialog is canceled (`== CLOSED_OPTION` in place of
     * `!= OK_OPTION`), and the first listed is paired.
     */
    @Test
    public void testCancelingTheListPairsNothing() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            List<TileKey> links = linksOnTheRailway();

            Map<TileKey, TileKey> before = partnersOf(links);

            pressAndAnswer(tileItem(links.get(0), I18n.t("autosetup.ui.menuPairLink")),
                message -> Answering.press(I18n.t("ui.cancel")));

            assertEquals(partnersOf(links), before, "Cancel changed who is paired with whom");
        });
    }

    /**
     * A tunnel is offered only the tunnels of its own page, and never a link: like pairs with like.
     *
     * MUTATION: drop the `component.getType() != from.getType()` filter, and every square of the railway is listed.
     */
    @Test
    public void testATunnelIsOfferedOnlyTheOtherTunnelsOfItsPage() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            List<TileKey> tunnels = new ArrayList<>();

            for (Map.Entry<TileKey, LayoutDiagramComponent> tile : session.getGraph().getTiles().entrySet())
            {
                if (tile.getValue() != null && tile.getValue().getType() == LayoutDiagramComponent.componentType.TUNNEL)
                {
                    tunnels.add(tile.getKey());
                }
            }

            assertTrue(tunnels.size() >= 2, "precondition: the frozen railway has no pair of tunnels: " + tunnels);

            TileKey from = tunnels.get(0);

            List<String> listed = new ArrayList<>();

            pressAndAnswer(tileItem(from, I18n.t("autosetup.ui.menuPairLink")), pickingFromTheList(null, listed));

            int onItsPage = 0;

            for (TileKey other : tunnels)
            {
                if (!other.equals(from) && other.getPage().equals(from.getPage())) onItsPage++;
            }

            assertEquals(listed.size(), onItsPage, "the tunnel is offered something other than the tunnels of its page: "
                + listed);
        });
    }

    // ---------------------------------------------------------------- Delete This Layout's Whole Autonomy Setup

    /**
     * The Autonomy menu's delete asks first, with No as the answer the Enter key gives, and No (or closing the question)
     * changes nothing: the configurations and the files stay, and the railway stays built.
     *
     * MUTATION: in `deleteEverything`, go back only for a closed-box answer (`answer < -5`) and No deletes the setup;
     * give the dialog `YES_NO_OPTS[0]` as its default and the default is Yes.
     */
    @Test
    public void testDeleteEverythingAnsweredNoChangesNothing() throws Exception
    {
        onARailway("single-switch", false, () ->
        {
            List<String> names = new ArrayList<>(session.getStore().getConfigurationNames());

            assertFalse(names.isEmpty(), "precondition: the railway has no configuration to delete");

            frozen.model.parseAuto(session.buildConfiguration());

            Object[] defaultWas = new Object[1];

            List<String> asked = pressAndAnswer(deleteItem(), message ->
            {
                defaultWas[0] = defaultOptionOfTheQuestionOnScreen();

                return Answering.press(Questions.NO);
            });

            assertEquals(asked, Collections.singletonList(I18n.f("autosetup.ui.confirmDeleteSetup", names.size())),
                "the delete did not ask, or asked something else");

            assertEquals(String.valueOf(defaultWas[0]), String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]),
                "the question's default answer is not No");

            assertSetupStands(names);

            pressAndAnswer(deleteItem(), message -> Answering.press("no such button, so the question is closed as its box does"));

            assertSetupStands(names);
        });
    }

    /**
     * Yes removes the whole setup: no configuration is left in the store, the setup files and their folder are gone,
     * the running railway is dropped, and the track diagram's own files are untouched.
     *
     * MUTATION: drop `session.getStore().configurationFiles().deleteEverything()` from `deleteEverything`, and the files remain.
     */
    @Test
    public void testDeleteEverythingAnsweredYesLeavesAnEmptyStore() throws Exception
    {
        onARailway("single-switch", false, () ->
        {
            List<String> names = new ArrayList<>(session.getStore().getConfigurationNames());

            File autonomy = new File(frozen.sandbox.getFolder(), "config/autonomy");

            File page = new File(frozen.sandbox.getFolder(), "config/gleisbilder/1 - Junction.cs2");

            long pageBytes = page.length();

            assertTrue(autonomy.isDirectory() && autonomy.list().length > 0, "precondition: the sandbox has no setup files");

            frozen.model.parseAuto(session.buildConfiguration());

            assertTrue(frozen.model.hasAutoLayout(), "precondition: no railway is built from the setup");

            pressAndAnswer(deleteItem(), message -> Answering.press(Questions.YES));

            Components.settle();

            AutonomySession now = frozen.ui.getAutonomySession();

            assertTrue(now == null || now.getStore().getConfigurationNames().isEmpty(), "configurations remain in the store:"
                + " " + (now == null ? "" : now.getStore().getConfigurationNames()));

            assertFalse(autonomy.isDirectory(), "the setup files are still in " + autonomy + ": "
                + Arrays.toString(autonomy.list()));

            assertFalse(frozen.model.hasAutoLayout(), "the railway built from the deleted setup is still there");

            assertTrue(page.isFile() && page.length() == pageBytes, "the track diagram's page was touched");

            assertFalse(names.isEmpty(), "precondition: there was no configuration to delete");
        });
    }

    // ---------------------------------------------------------------- between two pages

    /**
     * While a page action is under way (OB-612) the panel's own controls write nothing and ask nothing, as a click on
     * the diagram does not: a bulk item, an ordinary item and the Exclude Page box.  They work again once the action
     * has failed, and where the user stayed for unsaved work.
     *
     * The action is the editor's own (`stepOutFor`), its work held by a latch: it ends where the claim calls `arriveOn`.
     *
     * MUTATION: drop `changingPage` from `refusedWhileRunning`, and the bulk item asks; drop it from `heldByARun`, and
     * the box asks; drop the check from `saveButtonActionPerformed` or `reopenInAutonomyEditor`, and the window closes;
     * drop `changingPage` from `hasUnsavedAutonomyWork`, and the action's change is asked about.
     */
    @Test
    public void testNoControlWritesUntilAPageActionFails() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            int shut = someSquaresAreShut().size();

            Map.Entry<TileKey, String> first = aTrain();

            assertNothingWritesWhileAPageActionRuns(shut, first);

            // It failed: the arrival a refused or failed action makes
            arriveOn(null);

            pressAndAnswer(removeItem(first), message -> null);

            assertFalse(placed().containsKey(first.getKey()), "Remove does nothing after a page action that failed");

            // The user stays for the unsaved removal, and the page action never starts
            final CountDownLatch never = new CountDownLatch(1);

            List<String> asked = asking(() -> editor.stepOutFor(never::countDown), message -> Answering.press(I18n.t("layout.ui.switchCancel")));

            assertEquals(asked.size(), 1, "precondition: the unsaved removal was not asked about: " + asked);

            assertEquals(pressAndAnswer(panel().getExcludePage(), message -> Answering.press(Questions.NO)),
                Collections.singletonList(I18n.f("autosetup.ui.confirmExcludePage", PAGE)),
                "Exclude Page is dead after a page action the user stayed out of");

            assertEquals(never.getCount(), 1, "precondition: the page action ran though the user stayed");
        });
    }

    /**
     * The same until a page action brings another page: its Allow Every Path asks, and a Yes opens every square.
     *
     * MUTATION: never lower the latch `arriveAt` clears, and the question is not asked on the page arrived at.
     */
    @Test
    public void testNoControlWritesUntilThePageArrives() throws Exception
    {
        onARailway("live-snapshot", true, () ->
        {
            int shut = someSquaresAreShut().size();

            assertNothingWritesWhileAPageActionRuns(shut, aTrain());

            arriveOn(frozen.model.getLayoutList().stream().filter(page -> !PAGE.equals(page)).findFirst().get());

            assertEquals(pressAndAnswer(editorBulkItem(shut), message -> Answering.press(Questions.YES)).size(), 1, "Allow Every Path asks nothing on the"
                + " page arrived at");

            assertEquals(session.directions().routesNotOpenBothWays().size(), 0, "a Yes on the page arrived at opened"
                + " nothing");
        });
    }

    /** Starts a page action that does not end, and presses three controls made before it. */
    private static void assertNothingWritesWhileAPageActionRuns(int shut, Map.Entry<TileKey, String> train) throws Exception
    {
        AbstractButton bulk = editorBulkItem(shut);
        AbstractButton remove = removeItem(train);
        AbstractButton exclude = panel().getExcludePage();

        final CountDownLatch underWay = new CountDownLatch(1);

        // The action writes the setup, as Combine Linked Pages does
        SwingUtilities.invokeLater(() -> editor.stepOutFor(() ->
        {
            session.lengths().setTileLength(train.getKey(), session.getStore().getTileLength(train.getKey()) + 3);
            underWay.countDown();
        }));

        assertTrue(underWay.await(15, TimeUnit.SECONDS), "precondition: the page action never ran");

        assertEquals(pressAndAnswer(bulk, message -> Answering.press(Questions.YES)), Collections.emptyList(), "a bulk question was asked between pages");

        assertEquals(session.directions().routesNotOpenBothWays().size(), shut, "Allow Every Path wrote between pages");

        pressAndAnswer(remove, message -> null);

        assertEquals(placed().get(train.getKey()), train.getValue(), "Remove wrote between pages");

        assertEquals(pressAndAnswer(exclude, message -> Answering.press(Questions.YES)), Collections.emptyList(), "Exclude Page asked between pages");

        assertFalse(exclude.isSelected() || session.getStore().getExcludedPages().contains(PAGE),
            "Exclude Page was taken between pages");

        // And the two ways to close the window that a page action must not be left by: Save, and a finding elsewhere
        pressAndAnswer(EditorWindow.part(editor, "saveButton"), message -> null);

        assertTrue(editor.isDisplayable(), "Save closed the editor between pages");

        assertEquals(asking(() -> editor.jumpToSquare(train.getKey()), message -> null), Collections.emptyList(),
            "the page action's own change was offered to be discarded");

        assertTrue(editor.isDisplayable(), "a jump to a square closed the editor between pages");
    }

    /** Ends the page action under way as its work does, and waits for the editor to show the page in its setup. */
    private static void arriveOn(String page) throws Exception
    {
        final Object leaving = panel();

        editor.arriveOn(page);

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> editor.isAutonomyMode()
            && panel() != leaving), 15000), "the editor never arrived");

        Components.settle();
    }

    private static Map<TileKey, String> placed()
    {
        return Components.onTheEventThread(() -> new LinkedHashMap<>(session.trains().placementsAutonomyWillWrite()));
    }

    private static Map.Entry<TileKey, String> aTrain()
    {
        assertFalse(placed().isEmpty(), "precondition: no train stands on the railway");

        return placed().entrySet().iterator().next();
    }

    private static AbstractButton removeItem(Map.Entry<TileKey, String> train) throws Exception
    {
        return tileItem(train.getKey(), I18n.f("layout.ui.menuRemoveLocomotive", train.getValue()));
    }

    // ---------------------------------------------------------------- the railway

    /**
     * A claim on a railway of its own: a sandboxed copy of the scenario with the window's setup open, and the editor on
     * the main page where asked; all of it closed whatever the claim does.
     */
    private static void onARailway(String scenario, boolean withEditor, Components.Action claim) throws Exception
    {
        frozen = FrozenEditor.window(scenario);

        try
        {
            session = frozen.sessionOrFail("precondition: " + scenario + " opened with no autonomy configuration");

            if ("live-snapshot".equals(scenario)) shutTwoStraights();

            if (withEditor) editor = frozen.editorOn(PAGE);

            claim.run();
        }
        finally
        {
            try
            {
                if (editor != null) Components.run(editor::dispose);
            }
            finally
            {
                editor = null;
                session = null;

                frozen.close();
            }
        }
    }

    private static AutonomyEditorPanel panel()
    {
        return AutonomyEditorPanel.of(editor);
    }

    /**
     * The setup made to shut something for sure and saved, before any editor opens on it: a straight of the main page
     * closed and another made one-way, on top of whatever the frozen railway already shuts.
     */
    private static void shutTwoStraights() throws Exception
    {
        List<TileKey> straights = new ArrayList<>();

        for (Map.Entry<TileKey, LayoutDiagramComponent> tile : session.getGraph().getTiles().entrySet())
        {
            if (PAGE.equals(tile.getKey().getPage()) && tile.getValue() != null
                && tile.getValue().getType() == LayoutDiagramComponent.componentType.STRAIGHT) straights.add(tile.getKey());
        }

        assertTrue(straights.size() >= 2, "precondition: the main page has no two straights to shut");

        session.directions().setDirection(Collections.singleton(straights.get(0)), Direction.NONE);
        session.directions().setDirection(Collections.singleton(straights.get(1)), Direction.TOWARD_B);

        session.save();
    }

    /** The squares that are one-way or closed now, which are at least the two made so. */
    private static Map<TileKey, List<RouteId>> someSquaresAreShut()
    {
        Map<TileKey, List<RouteId>> shut = Components.onTheEventThread(() -> session.directions().routesNotOpenBothWays());

        assertTrue(shut.size() >= 2, "precondition: nothing is shut, so Allow Every Path has nothing to open");

        return new LinkedHashMap<>(shut);
    }

    /** The setup read back from the files, as a restart reads it. */
    private static AutonomySession readBack() throws Exception
    {
        AutonomySession reread = new AutonomySession(frozen.sandbox.getFolder());

        reread.open(LayoutSandbox.wiredPages(frozen.model));

        return reread;
    }

    // ---------------------------------------------------------------- the menus

    /** Bulk Tools' Allow Every Path as the editor builds it, for this many shut squares. */
    private static AbstractButton editorBulkItem(int count)
    {
        AbstractButton item = AutonomyPanel.bulkItem(panel(), I18n.f("autolayout.ui.menuAllowEveryPath", count));

        assertTrue(item.isEnabled(), "Allow Every Path is greyed: " + item.getToolTipText());

        return item;
    }

    /** The same on the track diagram's right-click menu of a square. */
    private static AbstractButton diagramBulkItem(int count) throws Exception
    {
        TileKey square = session.getGraph().getTiles().keySet().iterator().next();

        JPopupMenu menu = Components.onTheEventThread(() -> frozen.ui.buildAutonomyTileMenu(square));

        assertNotNull(menu, "precondition: the diagram offers no menu on " + square);

        AbstractButton item = Components.withText(menu, I18n.f("autolayout.ui.menuAllowEveryPath", count));

        assertNotNull(item, "the diagram's Bulk Tools has no \"" + I18n.f("autolayout.ui.menuAllowEveryPath", count) + "\"");

        return item;
    }

    /** An item of a square's right-click menu in the editor. */
    private static AbstractButton tileItem(final TileKey square, String text) throws Exception
    {
        JPopupMenu menu = AutonomyPanel.menuOn(panel(), square);

        assertNotNull(menu, "precondition: " + square + " has no menu");

        AbstractButton item = Components.withText(menu, text);

        assertNotNull(item, "the menu of " + square + " has no \"" + text + "\"");

        return item;
    }

    /** The Autonomy menu's delete item, in the menu opened as the user opens it. */
    private static AbstractButton deleteItem() throws Exception
    {
        final JMenu menu = MainWindow.part(frozen.ui, "autonomyMenu");

        assertNotNull(menu, "precondition: the window has no Autonomy menu");

        Components.run(() ->
        {
            for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
        });

        AbstractButton item = Components.withText(menu, I18n.t("autosetup.ui.menuDeleteSetup"));

        assertNotNull(item, "the Autonomy menu has no \"" + I18n.t("autosetup.ui.menuDeleteSetup") + "\"");

        return item;
    }

    // ---------------------------------------------------------------- the questions

    /** Something done on the event thread, its questions answered by the rule; what they were, once it is done. */
    private static List<String> asking(Runnable gesture, Function<String, Answering.Answer> rule) throws Exception
    {
        final CountDownLatch done = new CountDownLatch(1);

        try (Answering answering = Answering.start(rule))
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    gesture.run();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(30, TimeUnit.SECONDS), "the gesture did not finish; it asked "
                + answering.asked());

            Components.settle();

            return answering.asked();
        }
    }

    /** The option the question on screen has as its default, which Enter would press. */
    private static Object defaultOptionOfTheQuestionOnScreen()
    {
        return Components.onTheEventThread(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (!window.isShowing()) continue;

                JOptionPane pane = Components.find(window, JOptionPane.class, null);

                if (pane != null) return pane.getInitialValue();
            }

            return null;
        });
    }

    /**
     * Answers Pair with a Link...: lists what the combo box offers into `listed`, then picks the entry for this link
     * (the first when none is given) and presses OK.
     */
    private static Function<String, Answering.Answer> pickingFromTheList(final TileKey wanted, final List<String> listed)
    {
        return message ->
        {
            Components.run(() ->
            {
                for (Window window : Window.getWindows())
                {
                    if (!window.isShowing()) continue;

                    JOptionPane pane = Components.find(window, JOptionPane.class, null);

                    if (pane == null) continue;

                    @SuppressWarnings("unchecked")
                    JComboBox<String> box = Components.find(pane, JComboBox.class, null);

                    if (box == null) continue;

                    if (((javax.swing.JComponent) box.getRenderer()).getClientProperty("html.disable") == null) listed.add("drawn as HTML");
                    for (int at = 0; at < box.getItemCount(); at++)
                    {
                        listed.add(box.getItemAt(at));

                        if (wanted != null && box.getItemAt(at).contains(wanted.toString())) box.setSelectedIndex(at);
                    }
                }
            });

            return Answering.pressAt(0);
        };
    }

    private static boolean containsOne(List<String> listed, String key)
    {
        int found = 0;

        for (String each : listed)
        {
            if (each.contains(key)) found++;
        }

        return found == 1;
    }

    // ---------------------------------------------------------------- the links

    /** The links of the railway that pair with each other (portals of the kind the first is), the first being paired. */
    private static List<TileKey> linksOnTheRailway()
    {
        List<TileKey> links = new ArrayList<>();

        TileKey first = null;

        for (Map.Entry<TileKey, LayoutDiagramComponent> tile : session.getGraph().getTiles().entrySet())
        {
            LayoutDiagramComponent component = tile.getValue();

            if (component == null || !component.isLink()) continue;

            if (first == null && session.getStore().getPortalPartner(tile.getKey()) != null) first = tile.getKey();
        }

        assertNotNull(first, "precondition: no link is paired on the frozen railway");

        links.add(first);

        for (Map.Entry<TileKey, LayoutDiagramComponent> tile : session.getGraph().getTiles().entrySet())
        {
            LayoutDiagramComponent component = tile.getValue();

            if (component != null && component.isLink() && component.getType() == session.getGraph().getTiles().get(first).getType()
                && !tile.getKey().equals(first)) links.add(tile.getKey());
        }

        assertTrue(links.size() >= 3, "precondition: fewer than three links of one kind: " + links);

        return links;
    }

    private static Map<TileKey, TileKey> partnersOf(List<TileKey> links)
    {
        Map<TileKey, TileKey> out = new LinkedHashMap<>();

        for (TileKey link : links) out.put(link, session.getStore().getPortalPartner(link));

        return out;
    }

    /** The configurations and the files are as they were: nothing was deleted. */
    private static void assertSetupStands(List<String> names)
    {
        assertEquals(session.getStore().getConfigurationNames(), names, "the configurations changed");

        assertSame(frozen.ui.getAutonomySession(), session, "the window dropped its setup");

        assertTrue(new File(frozen.sandbox.getFolder(), "config/autonomy/setup.json").isFile(), "the setup file is gone");

        assertTrue(frozen.model.hasAutoLayout(), "the railway built from the setup is gone");
    }
}
