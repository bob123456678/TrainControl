package regression;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.TreeSet;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.Document;
import javax.swing.UIManager;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation.ToolMark;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.Tool;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.Diagrams;
import support.LanguageFit;
import support.LayoutSandbox;
import support.Questions;
import support.Reflect;
import support.Scenario;
import support.StationDoors;
import support.Teardown;
import support.TestStation;
import support.Trees;

/**
 * The autonomy editor says what its items do, and shows where its tools can be used (OB-293, FR-102).
 *
 * @author Adam
 */
public class testTheEditorSaysWhatItsToolsDo
{
    private File folder;
    private AutonomySession session;

    private static final TileKey WITH_A_TRAIN = new TileKey("main", 3, 1);
    private static final TileKey EMPTY = new TileKey("main", 1, 1);

    @BeforeMethod
    public void setUp() throws IOException
    {
        folder = Files.createTempDirectory("tc-editor-tools").toFile();
        session = new AutonomySession(folder);

        // 1,1 station - 2,1 - 3,1 station, a train standing at 3,1.
        LayoutDiagram page = new LayoutDiagram("main", 6, 3, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.feedback(page, 3, 1, 6, 12);

        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize("Tools");
        session.stations().setStation(EMPTY, true);
        session.stations().setStation(WITH_A_TRAIN, true);
        session.trains().placeLocomotive(WITH_A_TRAIN, "FR-102 train");
        session.rebuild();
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        Questions.closeAll();

        Trees.delete(folder);
    }

    /**
     * The exit and entry guard rows of Station Settings say what the two guards do (OB-293), each its OWN guard's text.
     *
     * MUTATION: leave either flyover out, or give the two rows each other's.
     */
    @Test
    public void testTheGuardItemsSayWhatTheGuardsDo() throws Exception
    {
        // "OCCUPIED", NOT "TAKEN" (MT-569)
        assertTrue(I18n.t("autosetup.ui.flyExitNoneChange").contains("while this station is occupied")
            && !I18n.t("autosetup.ui.flyExitNoneChange").contains("taken"), "the exit guard's flyover does not say"
            + " \"occupied\" (MT-569): " + I18n.t("autosetup.ui.flyExitNoneChange"));

        final AutonomyEditorPanel panel = StationDoors.inAWindow(session, "main");

        final StationSettingsWindow window = StationDoors.open(panel, EMPTY);

        String[][] items = {{"exitGuard", "autosetup.ui.flyExitNoneChange"}, {"entryGuard", "autosetup.ui.flyEntryNoneChange"}};

        for (String[] pair : items)
        {
            String key = pair[0];

            String tip = window.flyoverForTest(key);

            assertTrue(tip != null && !tip.replaceAll("<[^>]*>", "").trim().isEmpty(), key + " has no flyover -"
                + " Adam, OB-293: \"add brief tooltips on what entry guards and exit guards are\"");

            // ITS OWN GUARD'S TEXT, read past the wrapping.
            String said = tip.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replaceAll("\\s+", " ").trim();
            String own = I18n.t(pair[1]).replaceAll("\\s+", " ").trim();

            assertTrue(said.contains(own.substring(0, Math.min(40, own.length()))), key + " says what the"
                + " other guard does, or something else: " + said);
        }
    }

    /**
     * With Why Not Moving armed and nothing drawn yet, the squares with trains are marked in blue (FR-102).
     *
     * MUTATION: outline nothing while the tool waits, or every station.
     */
    @Test
    public void testWhyNotMovingOutlinesTheTrains() throws Exception
    {
        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, "main", () -> { });

        assertNull(AutonomyPanel.toolMark(panel, WITH_A_TRAIN), "precondition: the train's square is marked before"
            + " the tool is armed");

        final AbstractButton why = AutonomyPanel.toolButton(panel, Tool.WHY);

        Components.run(why::doClick);

        assertTrue(why.isSelected(), "precondition: Why Not Moving did not arm");

        assertEquals(AutonomyPanel.toolMark(panel, WITH_A_TRAIN), ToolMark.CLICKABLE,
            "Why Not Moving is waiting for a click and the square with a train on it is not marked in blue - Adam,"
            + " FR-102: \"highlight stations w/ trains on the editor diagram so it's clear what the user can click on\"");

        assertNull(AutonomyPanel.toolMark(panel, EMPTY), "a station with no train on it is marked, and there is"
            + " nothing there to ask about");
    }

    /**
     * Where a railway is running, the outline follows the trains on it, not the setup's placements, and once a square
     * is clicked the outlines go (FR-102).  The claim above builds the panel with no railway, so only the setup arm
     * was asked.
     *
     * MUTATION: read the setup's placements while a railway runs, or keep the outlines after the click.
     */
    @Test
    public void testWhyNotMovingFollowsTheRunningRailway() throws Exception
    {
        // A SANDBOX FIRST, so the model does not load the machine's own railway (OB-111).
        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;

        try
        {
            sandbox = LayoutSandbox.open();
            model = TestStation.simulated();

            Locomotive moved = model.newMM2Locomotive("FR-102 moved", 2301);

            assertNotNull(moved, "could not create this test's train");

            model.parseAuto(session.buildConfiguration());

            final Layout railway = model.getAutoLayout();

            assertNotNull(railway, "precondition: the fixture built no railway");

            // ON THE RAILWAY THE TRAIN STANDS AT 1,1, where the setup has none; the setup's train at 3,1 is not there.
            for (Point point : railway.getPoints()) point.setLocomotive(null);

            Point atEmpty = null;

            for (Point point : railway.getPoints())
            {
                if (EMPTY.equals(session.getStationIndex().squareOf(point))) atEmpty = point;
            }

            assertNotNull(atEmpty, "precondition: the railway has no Point at 1,1");

            atEmpty.setLocomotive(moved);

            final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, "main", () -> { });

            panel.setRunningLayoutSource(() -> railway);
            panel.setLayoutSource(() -> railway);

            Components.run(AutonomyPanel.toolButton(panel, Tool.WHY)::doClick);

            assertEquals(AutonomyPanel.toolMark(panel, EMPTY), ToolMark.CLICKABLE, "a railway is running"
                + " with a train at 1,1 and Why Not Moving does not mark it - it read the setup, which has none there");

            assertNull(AutonomyPanel.toolMark(panel, WITH_A_TRAIN), "a railway is running with no train at 3,1 and"
                + " Why Not Moving marks it - it read the setup's placement, not the railway");

            // AND ONCE A SQUARE IS CLICKED, THE OUTLINES GO: a second train on the railway at 3,1 is outlined while the
            // tool waits, and not once 1,1 has been asked about.
            Locomotive second = model.newMM2Locomotive("FR-102 second", 2302);

            for (Point point : railway.getPoints())
            {
                if (WITH_A_TRAIN.equals(session.getStationIndex().squareOf(point))) point.setLocomotive(second);
            }

            // Asked of the waiting outline itself: once a square is asked about, the answer draws outlines of its own.
            assertTrue(askTheMarks(panel, "whyWaitsOn", WITH_A_TRAIN), "precondition: the second train at 3,1 is not"
                + " outlined as somewhere to click while Why Not Moving waits");

            Components.run(() ->
                panel.tileClicked(EMPTY, session.getGraph().getTiles().get(EMPTY), false));

            assertFalse(askTheMarks(panel, "whyWaitsOn", WITH_A_TRAIN), "Why Not Moving was asked about 1,1 and still"
                + " outlines the train at 3,1 as somewhere to click");
        }
        finally
        {
            try
            {
                if (model != null)
                {
                    model.deleteLoc("FR-102 moved");
                    model.deleteLoc("FR-102 second");
                }
            }
            finally
            {
                sandbox.close();
            }
        }
    }

    /**
     * On the frozen railway, a station's exit guard chosen as its entry guard is refused, with the sentence saying the
     * signal is already the exit guard, so it can't be the entry guard too (MT-504).
     * `core.testASignalGuardsItsStationAndTheNoticeNamesIt.testAStationsEntryGuardIsNeverItsExitGuard` holds the
     * store's own refusal below this.
     *
     * MUTATION: take the editor's refusal out, or have it say the other guard's sentence.
     */
    @Test
    public void testHisExitGuardIsRefusedAsTheEntryGuard() throws Exception
    {
        onTheFrozenRailway((his, pages) ->
        {
            // STEP 1'S STATION: one with an exit guard, or given one through Exit Guard Signal..., as a person
            // does.
            TileKey[] pair = aStationWithAnExitGuard(his);

            final boolean hisOwn = pair != null;

            if (pair == null) pair = aStationAndASignalBesideIt(his);

            assertNotNull(pair, "precondition: no page of the frozen railway has both a station and a signal");

            final TileKey station = pair[0];
            final TileKey signal = pair[1];

            final AutonomyEditorPanel panel = StationDoors.inAWindow(his, station.getPage());

            if (!hisOwn) pickTheGuard(panel, his, station, signal, false, new ArrayList<>());

            final List<TileKey> exitGuards = new ArrayList<>(his.guards().getProtectingSignals(station));

            final List<TileKey> entryGuards = new ArrayList<>(his.guards().getEntrySignals(station));

            assertTrue(exitGuards.contains(signal) && !entryGuards.contains(signal), "precondition: " + signal + " is"
                + " not the exit guard of " + station + " alone: exit " + exitGuards + ", entry " + entryGuards);

            // STEP 2: Entry Guard Signal..., and the same signal.
            final List<String> popups = new ArrayList<>();

            String said = pickTheGuard(panel, his, station, signal, true, popups);

            assertEquals(said, I18n.f("autosetup.ui.signalIsTheExitGuard", numberOf(panel, signal),
                nameOf(panel, station)), "choosing the exit guard as the entry guard is not refused"
                + " with the sentence saying it is already the exit guard (MT-504)");

            // AND IN A POPUP, in front of the guard window that comes back (MT-505)
            assertEquals(popups, Arrays.asList(plain(said)), "the refusal is not said in a popup (MT-505)");

            assertEquals(his.guards().getEntrySignals(station), entryGuards, "the exit guard was made the entry guard as well"
                + " (MT-504)");

            assertEquals(his.guards().getProtectingSignals(station), exitGuards, "the refusal changed the exit guards");
        });
    }

    /**
     * A signal refused as a guard is refused in a popup, not only on the gray line (MT-505): the guard window comes
     * back the moment the click is answered and sits in front of the line that said why.  Both refusals a click can
     * meet: a signal already on the list, and the station's other guard.
     *
     * MUTATION: say either refusal on the gray line alone.
     */
    @Test
    public void testARefusedGuardClickIsAPopup() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);

        List<String> popups = new ArrayList<>();

        pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups);

        assertTrue(popups.isEmpty(), "precondition: pairing a signal nothing refuses raised a popup: " + popups);
        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "precondition: the exit guard was"
            + " not paired");

        // ALREADY ON THE LIST
        pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups);

        assertEquals(popups, Arrays.asList(plain(I18n.f("autosetup.ui.signalAlreadyPaired",
            numberOf(panel, SIGNAL_86)))), "a signal already on the exit guard list is not refused in a"
            + " popup (MT-505)");

        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the refusal changed the list");

        // THE STATION'S OTHER GUARD
        popups.clear();

        pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, true, popups);

        assertEquals(popups, Arrays.asList(plain(I18n.f("autosetup.ui.signalIsTheExitGuard",
            numberOf(panel, SIGNAL_86), nameOf(panel, SIGNALLED)))), "the station's"
            + " exit guard, clicked as its entry guard, is not refused in a popup (MT-505)");

        assertTrue(his.guards().getEntrySignals(SIGNALLED).isEmpty(), "the exit guard was made the entry guard as well");
    }

    /**
     * A click on a square that is not a signal, while a guard is being picked, says why on the hint line, with no popup,
     * and the pick stays on, so the next click on a signal pairs it and brings the guard window back (FR-283).
     *
     * MUTATION: end the pick at a non-signal click in `EditorClicks.tileClicked`, or refuse it in a popup again.
     */
    @Test
    public void testANonSignalClickedAsAGuardKeepsThePickOn() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);

        final String title = I18n.t("autosetup.ui.menuPairEntrySignal");

        clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

        // THE STATION ITSELF, which is no signal
        clickTheSquare(panel, his, SIGNALLED);

        assertNull(Questions.awaitPane(null, 1500), "a square that is not a signal is refused in a popup");
        assertEquals(plain(AutonomyPanel.hint(panel)), plain(I18n.t("autosetup.ui.errorNotASignal")),
            "the hint line does not say why the square is no signal");
        assertTrue(Components.onTheEventThread(panel::isFocusedOnSignals), "the pick ended at a non-signal click");
        assertTrue(his.guards().getEntrySignals(SIGNALLED).isEmpty(), "the refusal paired something");

        // THE NEXT CLICK, on a signal, pairs it and brings the window back
        clickTheSquare(panel, his, SIGNAL_87);

        JDialog back = awaitTheWindow(title);

        assertEquals(his.guards().getEntrySignals(SIGNALLED), Arrays.asList(SIGNAL_87), "the pick kept on does not pair a signal");

        Components.run(Components.withText(back, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);
    }

    /**
     * The editor's banner shows the guard pick's prompt again once the not-a-signal notice fades, since the pick is
     * still on (FR-283), and does not when the pick has ended.
     *
     * MUTATION: drop the `showThen` call in `EditorClicks.tileClicked` (say it with `show` alone), and this fails.
     */
    @Test
    public void testTheGuardPickPromptComesBackAfterTheNoticeFades() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);
        aBannerOn(panel);

        final String title = I18n.t("autosetup.ui.menuPairEntrySignal");
        final String prompt = plain(I18n.t("autosetup.ui.promptClickEntrySignal").split("\\{0\\}")[0]);

        clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

        promptComesBackWhilePicking(his, panel, plain(I18n.t("autosetup.ui.errorNotASignal")), prompt, "signalFor");
    }

    /**
     * The same for the Closed while occupied pick (D295): its prompt comes back once a refused square's notice fades, and
     * not once the pick has ended.
     *
     * MUTATION: say the refusal with `say` alone in the blocker branch of `EditorClicks.tileClicked`, and this fails.
     */
    @Test
    public void testTheBlockerPickPromptComesBackAfterTheNoticeFades() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);
        aBannerOn(panel);

        final String prompt = plain(I18n.f("autosetup.ui.promptClickBlocker", nameOf(panel, SIGNALLED)));
        Components.run(() -> AutonomyPanel.call(panel, "armBlockerPick", SIGNALLED));

        assertTrue(bannerSays(panel).contains(prompt), "precondition: the pick's prompt is not on the banner: " + bannerSays(panel));

        // THE STATION ITSELF, which cannot hold itself back
        promptComesBackWhilePicking(his, panel, plain(I18n.f("autosetup.ui.errorBlockerIsTheStation",
            nameOf(panel, SIGNALLED))), prompt, "blockingFor");
    }

    /**
     * The picks' prompts in English, as the banner shows them (D341): the guard pick says only what to click and how to
     * stop, and the Closed while occupied pick names the stations that must stay clear.
     *
     * MUTATION: put "Everything that is not a signal is grayed out." back into `autosetup.ui.promptClickSignal`.
     */
    @Test
    public void testThePicksPromptsSayWhatToClickAndHowToStop() throws Exception
    {
        final Locale was = I18n.getLocale();
        I18n.setLocale(Locale.ENGLISH);

        try
        {
            final AutonomySession his = withTwoSignals();
            final AutonomyEditorPanel panel = guardPanel(his);
            aBannerOn(panel);
            final String station = nameOf(panel, SIGNALLED);
            final String title = I18n.t("autosetup.ui.menuPairSignal");

            clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

            assertEquals(bannerSays(panel), "Click the signal that protects " + station + ". Right-click anywhere to stop.",
                "the guard pick's prompt");

            AutonomyPanel.set(panel, "signalFor", null);
            Components.run(() -> AutonomyPanel.call(panel, "armBlockerPick", SIGNALLED));

            String blockers = bannerSays(panel);

            assertTrue(blockers.contains("must be free before a train is sent to " + station + ".")
                && blockers.endsWith("Right-click anywhere to stop."), "the Closed while occupied pick's prompt: " + blockers);
        }
        finally
        {
            I18n.setLocale(was);
        }
    }

    /**
     * The notice that refuses a click during a pick fades sooner than a plain notice of the same words (D341): the
     * pick's prompt, back after it, is what to read next.  The editor says a pick's refusals with `showThen`, as the
     * two claims above prove.
     *
     * MUTATION: drop the shorter `setInitialDelay` from `AutonomyBanner.showThen`.
     */
    @Test
    public void testAPickRefusalFadesSoonerThanANotice() throws Exception
    {
        final String refusal = I18n.t("autosetup.ui.errorNotASignal");
        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, "main", () -> { });
        final AutonomyBanner banner = aBannerOn(panel);

        Components.run(() -> banner.showThen(refusal, () -> null));
        final int refused = AutonomyPanel.stripClock(panel).getInitialDelay();

        Components.run(() -> banner.show(refusal));
        final int plain = AutonomyPanel.stripClock(panel).getInitialDelay();

        assertTrue(refused == plain / 2 && refused >= 3000, "the refusal \"" + refusal + "\" stays " + refused
            + " ms, not half of the same words as a notice (" + plain + " ms) and at least 3 s");
    }

    /**
     * A click on the station refused with `refusal` on the banner, then `prompt` once the notice fades; a second refusal
     * after the pick has ended (its field `pick` cleared) fades to no prompt.
     */
    private static void promptComesBackWhilePicking(AutonomySession his, AutonomyEditorPanel panel, String refusal,
        String prompt, String pick) throws Exception
    {
        final LayoutDiagramComponent station = his.getGraph().getTiles().get(SIGNALLED);

        Components.run(() -> panel.tileClicked(SIGNALLED, station, false));

        assertTrue(bannerSays(panel).contains(refusal), "the refusal is not on the banner: " + bannerSays(panel));

        // THE NOTICE FADES: its timer fires
        fadeTheNotice(panel);

        assertTrue(bannerSays(panel).contains(prompt), "the prompt did not come back to the banner: " + bannerSays(panel));

        // A PICK THAT HAS ENDED LEAVES THE BANNER BLANK
        Components.run(() -> panel.tileClicked(SIGNALLED, station, false));
        AutonomyPanel.set(panel, pick, null);

        fadeTheNotice(panel);

        assertFalse(bannerSays(panel).contains(prompt), "the prompt came back after the pick ended");
    }

    /** A banner for the editor, as its window gives it one. */
    private static AutonomyBanner aBannerOn(AutonomyEditorPanel panel) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            AutonomyBanner strip = new AutonomyBanner();
            panel.setBanner(strip);
            return strip;
        });
    }

    /** What the banner says, from its document: getText() would write an apostrophe as an entity. */
    private static String bannerSays(AutonomyEditorPanel panel)
    {
        return Components.onTheEventThread(() ->
        {
            Document said = AutonomyPanel.stripText(panel).getDocument();

            return plain(said.getText(0, said.getLength()));
        });
    }

    /** Fires the banner's fade timer as its linger would. */
    private static void fadeTheNotice(AutonomyEditorPanel panel)
    {
        Components.run(() -> AutonomyPanel.stripClock(panel).getActionListeners()[0].actionPerformed(null));
    }

    /**
     * Signals refused when given by address are refused in the one popup that reports the addresses (MT-505): a popup
     * per address would be a row of them to dismiss.
     *
     * MUTATION: leave the refusals out of that popup.
     */
    @Test
    public void testARefusedGuardAddressIsAPopup() throws Exception
    {
        final AutonomySession his = withTwoSignals();

        his.guards().setProtectingSignals(SIGNALLED, Arrays.asList(SIGNAL_86));
        his.guards().setEntrySignals(SIGNALLED, Arrays.asList(SIGNAL_87));

        final AutonomyEditorPanel panel = guardPanel(his);

        final String title = I18n.t("autosetup.ui.menuPairSignal");

        JDialog window = openTheGuardWindow(panel, SIGNALLED, title);

        // THE QUESTION: both addresses, one already on the list and one the station's entry guard
        final String typed = numberOf(panel, SIGNAL_86) + ", " + numberOf(panel, SIGNAL_87);
        JOptionPane popup = typeTheAddress(askTheAddress(window), typed, 5000);
        String said = popup == null ? null : dismiss(popup);

        assertNotNull(said, "two signals refused by address raised no popup (MT-505)");

        assertTrue(said.contains(plain(I18n.f("autosetup.ui.signalAlreadyPaired", numberOf(panel, SIGNAL_86))))
            && said.contains(plain(I18n.f("autosetup.ui.signalIsTheEntryGuard", numberOf(panel, SIGNAL_87),
                nameOf(panel, SIGNALLED)))), "the popup does not say why each signal was refused (MT-505): " + said);

        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the refusals changed the list");
    }

    /**
     * A guard that already guards another station is taken, as shared guards are by design, and the notice names the
     * station it also guards, picked on the diagram or typed by address; a typed one raises no popup for it.
     *
     * MUTATION: drop the `alsoGuards` sentence from `EditorSignals.addGuardSignal`.
     */
    @Test
    public void testAGuardOfAnotherStationIsSaidToBeShared() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final TileKey other = new TileKey("main", 3, 1);

        his.stations().setStation(other, true);
        his.rebuild();
        his.guards().setProtectingSignals(other, Arrays.asList(SIGNAL_86));
        his.guards().setEntrySignals(other, Arrays.asList(SIGNAL_87));

        final AutonomyEditorPanel panel = guardPanel(his);

        final String name = nameOf(panel, other);
        List<String> popups = new ArrayList<>();

        // PICKED: the other station's exit guard, as this one's exit guard
        String said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups));

        assertTrue(said.contains(name), "the notice does not say the picked guard also guards " + name + ": " + said);
        assertTrue(said.endsWith(plain(I18n.f("autosetup.ui.signalAlsoGuards", numberOf(panel, SIGNAL_86),
            name))), "the notice does not end saying the guard also guards " + name + ": " + said);
        assertTrue(popups.isEmpty(), "a shared guard was refused: " + popups);
        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the shared guard was not taken");

        // TYPED: the other station's entry guard, by its address
        JDialog window = openTheGuardWindow(panel, SIGNALLED, I18n.t("autosetup.ui.menuPairSignal"));
        JOptionPane popup = typeTheAddress(askTheAddress(window), numberOf(panel, SIGNAL_87), 2000);

        assertNull(popup, "a typed guard nothing refuses raised a popup");
        said = plain(AutonomyPanel.hint(panel));
        assertTrue(said.endsWith(plain(I18n.f("autosetup.ui.signalAlsoGuards", numberOf(panel, SIGNAL_87),
            name))), "the notice does not end saying the typed guard also guards " + name + ", and only it: " + said);
        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86, SIGNAL_87), "the typed guard was not taken");
    }

    /**
     * The notices of a guard added and removed name the signal by its number and its square, as its row does, the
     * sentence opening with a capital where it opens with the signal.
     *
     * MUTATION: name the guard by its square alone in `EditorSignals.named`.
     */
    @Test
    public void testTheGuardNoticesNameTheSignalByNumber() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);

        List<String> popups = new ArrayList<>();
        final String station = nameOf(panel, SIGNALLED);
        final String n86 = numberOf(panel, SIGNAL_86);
        final String n87 = numberOf(panel, SIGNAL_87);

        // SET, then ADDED: exit guards
        String said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups));

        assertTrue(said.contains(n86), "the notice of a guard set does not name signal " + n86 + ": " + said);
        assertEquals(said, plain(I18n.f("autosetup.ui.setSignal", station, I18n.f("autosetup.ui.signalNamed", n86,
            nameOf(panel, SIGNAL_86)))), "the notice of a guard set does not name it as its row does");

        said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_87, false, popups));

        assertTrue(said.contains(n87), "the notice of a guard added does not name signal " + n87 + ": " + said);

        // REMOVED: the first row's X, from the keyboard
        final String title = I18n.t("autosetup.ui.menuPairSignal");
        final JDialog window = openTheGuardWindow(panel, SIGNALLED, title);
        final JList<?> list = Components.inside(window, JList.class);

        Components.run(() ->
        {
            list.setSelectedIndex(0);
            list.getActionMap().get("removeChosen").actionPerformed(null);
        });

        said = plain(AutonomyPanel.hint(panel));

        assertEquals(his.guards().getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_87), "precondition: the first row was not removed");
        assertTrue(said.contains(n86), "the notice of a guard removed does not name signal " + n86 + ": " + said);

        done(window, title);

        // OPENING WITH THE SIGNAL: an entry guard set
        said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, true, popups));

        assertTrue(said.contains(n86) && Character.isUpperCase(said.charAt(0)), "the notice of an entry guard set does not"
            + " name signal " + n86 + " with a capital to open the sentence: " + said);
        assertTrue(popups.isEmpty(), "a guard was refused: " + popups);
    }

    /**
     * The address question and its answer, and the popup of a refused click, hang off the guard window under its
     * title, not off the editor titled "Message".
     *
     * MUTATION: show the answer to Enter Its Address... over `editor.owner()` again in `pairSignalsByAddress`.
     */
    @Test
    public void testTheGuardWindowsMessagesHangOffIt() throws Exception
    {
        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = guardPanel(his);

        final String title = I18n.t("autosetup.ui.menuPairSignal");
        JDialog window = openTheGuardWindow(panel, SIGNALLED, title);

        // THE QUESTION, and its answer to text that is no address
        final JOptionPane asked = askTheAddress(window);

        assertHangsOff(asked, window, title, "the address question");

        JOptionPane answer = typeTheAddress(asked, "abc", 5000);

        assertNotNull(answer, "text that is no address raised no popup");
        assertHangsOff(answer, window, title, "the answer to a typed address");
        dismiss(answer);
        done(window, title);

        // A REFUSED CLICK: a signal already on the list
        pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, new ArrayList<>());
        window = openTheGuardWindow(panel, SIGNALLED, title);
        clickOnTheDiagram(window, title);
        clickTheSquare(panel, his, SIGNAL_86);

        JOptionPane refused = Questions.awaitPane(null, 10000);

        assertNotNull(refused, "a signal already on the list was not refused in a popup");
        assertHangsOff(refused, null, title, "the refusal of a signal already on the list");
        dismiss(refused);
    }

    /** A popup titled as the guard window and owned by it, that window or any guard window showing when null. */
    private static void assertHangsOff(JOptionPane pane, JDialog window, String title, String what)
        throws Exception
    {
        Window shown = Components.onTheEventThread(() -> SwingUtilities.getWindowAncestor(pane));
        Window owner = shown.getOwner();

        assertTrue(owner instanceof JDialog && (window == null || owner == window) && owner.isShowing()
            && title.equals(((JDialog) owner).getTitle()), what + " does not hang off the guard window: " + owner);
        assertEquals(((Dialog) shown).getTitle(), title.replaceFirst("\\.\\.\\.$", ""), what
            + " is not titled as the guard window, without its \"...\"");
    }

    /** The editor on `withTwoSignals` in a window, for a claim the guard window takes part in; skipped with no display. */
    private static AutonomyEditorPanel guardPanel(AutonomySession his) throws Exception
    {
        return StationDoors.inAWindow(his, "main");
    }

    /** Enter Its Address... pressed in the guard window: the question it asks. */
    private static JOptionPane askTheAddress(JDialog window) throws Exception
    {
        final AbstractButton byAddress = Components.withText(window, I18n.t("autosetup.ui.optionSignalAddress"));

        assertNotNull(byAddress, "the guard window has no Enter Its Address... button");
        SwingUtilities.invokeLater(byAddress::doClick);

        final JOptionPane asked = Questions.awaitPane(null, 10000);

        assertNotNull(asked, "Enter Its Address... asked for no address");

        return asked;
    }

    /** The address question answered with `typed` and OK: the popup that follows within the time, or null. */
    private static JOptionPane typeTheAddress(final JOptionPane asked, final String typed, long millis)
        throws Exception
    {
        Components.run(() ->
        {
            Components.inside(asked, JTextField.class).setText(typed);
            Components.withText(asked, UIManager.getString("OptionPane.okButtonText")).doClick();
        });

        return Questions.awaitPane(asked, millis);
    }

    /** A square clicked on the diagram, as the editor's grid hands a click on; answered on the event thread later. */
    private static void clickTheSquare(final AutonomyEditorPanel panel, AutonomySession his, final TileKey square)
    {
        final LayoutDiagramComponent component = his.getGraph().getTiles().get(square);

        SwingUtilities.invokeLater(() -> panel.tileClicked(square, component, false));
    }

    /** The guard window's Done, and the window gone. */
    private static void done(JDialog window, String title) throws Exception
    {
        Components.run(Components.withText(window, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);
        awaitItGone(title);
    }

    private static final TileKey SIGNALLED = new TileKey("main", 1, 1);
    private static final TileKey SIGNAL_86 = new TileKey("main", 2, 0);
    private static final TileKey SIGNAL_87 = new TileKey("main", 3, 0);

    /** A page of its own: a station at 1,1 on a line to 3,1, and signals 86 and 87 beside it, both addressed. */
    private AutonomySession withTwoSignals() throws Exception
    {
        File own = new File(folder, "signals");

        assertTrue(own.mkdirs(), "precondition: could not make " + own);

        AutonomySession his = new AutonomySession(own);

        LayoutDiagram page = new LayoutDiagram("main", 6, 3, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.feedback(page, 3, 1, 6, 12);
        Diagrams.put(page, componentType.SIGNAL, 2, 0, 0, 86, 0);
        Diagrams.put(page, componentType.SIGNAL, 3, 0, 0, 87, 0);

        // Wired, as parsing a real layout does: a signal with no accessory is not one a guard can be
        for (int x : new int[] {2, 3})
        {
            int address = page.getComponent(x, 0).getAddress();

            page.getComponent(x, 0).setAccessory(new MarklinAccessory(null, address,
                Accessory.accessoryType.SIGNAL, accessoryDecoderType.MM2, "Signal " + address, false,
                0));
        }

        page.setPageId("1");

        his.open(Arrays.asList(page));
        his.initialize("Signals");
        his.stations().setStation(SIGNALLED, true);
        his.rebuild();

        return his;
    }

    /** The station's window, its guard row's pencil pressed, and the guard window titled so that it opens. */
    private static JDialog openTheGuardWindow(final AutonomyEditorPanel panel, final TileKey station,
        String title) throws Exception
    {
        final StationSettingsWindow settings = StationDoors.open(panel, station);

        boolean entry = title.equals(I18n.t("autosetup.ui.menuPairEntrySignal"));

        Components.press(StationDoors.part(settings, entry ? "station.entryGuardChange"
            : "station.exitGuardChange", AbstractButton.class));

        return awaitTheWindow(title);
    }

    /** Click It on the Diagram, and the window gone to let the click through. */
    private static void clickOnTheDiagram(JDialog window, String title) throws Exception
    {
        final AbstractButton byClick = Components.withText(window, I18n.t("autosetup.ui.optionClickSignal"));

        assertNotNull(byClick, "the " + title + " window has no Click It on the Diagram button");

        Components.run(byClick::doClick);

        awaitItGone(title);

        Components.run(() -> { });
    }

    /** The guard window titled so, back again, with every popup raised on the way read and dismissed into `popups`. */
    private static JDialog awaitWindowTitledDismissing(String title, List<String> popups)
    {
        final JDialog[] back = new JDialog[1];

        assertTrue(Components.waitFor(() ->
        {
            JOptionPane popup = Questions.awaitPane(null, 0);

            if (popup != null)
            {
                popups.add(dismiss(popup));

                return false;
            }

            back[0] = Questions.titled(title);

            // A refusal is said over the window once it is back, posted as it opens: in after one pass of the queue
            Components.settle();

            return back[0] != null && Questions.awaitPane(null, 0) == null;
        }, 10000), "no window titled \"" + title + "\" appeared");

        return back[0];
    }

    /** A popup's words, as read - and the popup answered, as OK answers it. */
    private static String dismiss(final JOptionPane popup)
    {
        String said = plain(String.valueOf(popup.getMessage()));

        Components.run(() -> popup.setValue(JOptionPane.OK_OPTION));

        return said;
    }

    /** A sentence as a reader sees it: no markup, and the spacing between sentences as one space. */
    private static String plain(String text)
    {
        return text.replaceAll("<[^>]*>", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .replaceAll("\\s+", " ").trim();
    }

    /** What a claim asks of the frozen railway's setup and its pages. */
    private interface OnTheFrozenRailway
    {
        void ask(AutonomySession railway, List<LayoutDiagram> pages) throws Exception;
    }

    /** A claim on the setup of the frozen copy, not of the railway he is operating (OB-111). */
    private static void onTheFrozenRailway(OnTheFrozenRailway claim) throws Exception
    {
        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;

        try
        {
            sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));
            model = TestStation.simulated();

            List<LayoutDiagram> pages = LayoutSandbox.pagesIn(model, sandbox.getFolder());

            AutonomySession railway = new AutonomySession(sandbox.getFolder());

            railway.open(pages);

            claim.ask(railway, pages);
        }
        finally
        {
            Teardown.close(sandbox, model);
        }
    }

    /** The first station, by name, with an exit guard, and that guard. */
    private static TileKey[] aStationWithAnExitGuard(AutonomySession his)
    {
        List<TileKey> stations = new ArrayList<>();

        for (TileKey key : his.getStore().getNamedTiles())
        {
            if (his.getStore().isStation(key) && !his.guards().getProtectingSignals(key).isEmpty()) stations.add(key);
        }

        stations.sort(Comparator.comparing(TileKey::toString));

        for (TileKey station : stations)
        {
            for (TileKey signal : his.guards().getProtectingSignals(station))
            {
                if (!his.guards().getEntrySignals(station).contains(signal)) return new TileKey[] {station, signal};
            }
        }

        return null;
    }

    /** The first station, by name, on a page that has a pairable signal - and the first such signal on that page. */
    private static TileKey[] aStationAndASignalBesideIt(AutonomySession his)
    {
        List<TileKey> stations = new ArrayList<>();

        for (TileKey key : his.getStore().getNamedTiles())
        {
            if (his.getStore().isStation(key)) stations.add(key);
        }

        stations.sort(Comparator.comparing(TileKey::toString));

        for (TileKey station : stations)
        {
            TileKey found = null;

            for (Map.Entry<TileKey, LayoutDiagramComponent> entry
                : his.getGraph().getTiles().entrySet())
            {
                LayoutDiagramComponent component = entry.getValue();

                if (!station.getPage().equals(entry.getKey().getPage()) || component == null
                    || component.getType() != componentType.SIGNAL || component.getAccessory() == null) continue;

                if (found == null || entry.getKey().toString().compareTo(found.toString()) < 0) found = entry.getKey();
            }

            if (found != null) return new TileKey[] {station, found};
        }

        return null;
    }

    /**
     * One guard given as a person gives it: menu item, window, Click It on the Diagram, a click, Done.  Returns the
     * hint line after the click; popups raised on the way go into `popups` (MT-505).
     */
    private static String pickTheGuard(final AutonomyEditorPanel panel, AutonomySession his, final TileKey station,
        final TileKey signal, boolean entry, List<String> popups) throws Exception
    {
        // THE WINDOW'S TITLE is the item's name with nothing paired, whatever the item's label now says.
        final String title = I18n.t(entry ? "autosetup.ui.menuPairEntrySignal" : "autosetup.ui.menuPairSignal");

        JDialog window = openTheGuardWindow(panel, station, title);

        clickOnTheDiagram(window, title);

        clickTheSquare(panel, his, signal);

        // THE WINDOW COMES BACK once the click is answered; the hint line says what the click did.
        JDialog back = awaitWindowTitledDismissing(title, popups);

        final String said = AutonomyPanel.hint(panel).trim();

        final AbstractButton done = Components.withText(back, I18n.t("autosetup.ui.optionSignalsDone"));

        assertNotNull(done, "the " + title + " window has no Done button");

        Components.run(done::doClick);

        awaitItGone(title);

        Components.run(() -> { });

        return said;
    }

    /** The guard window titled so, once it shows. */
    private static JDialog awaitTheWindow(String title)
    {
        return Questions.awaitTitled(title, null, "no window titled \"" + title + "\" appeared");
    }

    private static void awaitItGone(String title)
    {
        Questions.awaitGone(title, "the window titled \"" + title + "\" did not close");
    }

    /** A signal's address, as the panel's sentences give it. */
    private static String numberOf(AutonomyEditorPanel panel, TileKey signal)
    {
        return AutonomyPanel.call(panel, "addressOf", signal);
    }

    /** A square as the panel's sentences name it. */
    private static String nameOf(AutonomyEditorPanel panel, TileKey square)
    {
        return AutonomyPanel.call(panel, "describeTile", square);
    }

    /** One of the questions about a square that the panel's marks are drawn from. */
    private static <T> T askTheMarks(AutonomyEditorPanel panel, String question, TileKey square)
    {
        Object marks = AutonomyPanel.part(panel, "annotations");

        return Reflect.call(marks.getClass(), marks, question, square);
    }

    /**
     * Everything the tile menus read off a square for a tooltip, and nothing of where it is (FR-209): what is drawn
     * there, whether autonomy ignores it, the point's station-ness and train, the roads and arms it has, its caption
     * and link.  The page's counts the bulk tools carry are the page's, so the caller adds the page.
     */
    private static String kindOf(AutonomyEditorPanel panel, AutonomySession railway, TileKey tile)
    {
        LayoutDiagramComponent c = AutonomyPanel.call(panel, "componentAt", tile);
        boolean live = !railway.ignores(tile) && c != null && !c.isText();
        boolean point = railway.getReducer() != null && railway.getReducer().getPoints().containsKey(tile);
        boolean standing = panel.locomotiveAt(tile) != null;
        TileKey caption = railway.captions().getCaptionTarget(tile);

        return (c == null ? "-" : c.getType() + "." + c.isText() + c.isLink() + c.isSwitch() + c.isSignal()
            + (c.getLabel() == null || c.getLabel().trim().isEmpty())) + "|" + live + point
            + railway.getStore().isStation(tile) + standing + railway.captions().isInTheDrawnArea(tile)
            + (caption == null ? "-" : String.valueOf(caption.equals(tile)))
            + (railway.getStore().getPortalPartner(tile) != null) + "|"
            + (live ? railway.directions().canCarryDirection(tile) + "," + railway.directions().getRoutes(tile).size() + ","
                + railway.getGraph().sharesAnArm(tile) : "") + "|"
            + (standing ? String.valueOf(railway.trains().facingChoices(tile).size()) : "");
    }

    /**
     * Every tooltip on the autonomy right-click menus is short, in every language, and one too wide for a line is
     * wrapped (FR-112).  Asked of the built menus over the frozen railway, from both doors, with the menus a standing
     * train adds.
     *
     * MUTATION: put a long sentence back in any of these tooltips, or a bulk tool's whole confirmation.
     */
    @Test
    public void testEveryTileMenuTooltipIsShort() throws Exception
    {
        final Locale was = I18n.getLocale();

        onTheFrozenRailway((railway, pages) ->
        {
            try
            {
                final List<String> tooLong = new ArrayList<>();
                final int[] seen = {0};
                final List<TileKey> kinds = new ArrayList<>();
                // ONE SQUARE PER KIND (FR-209): a menu's tooltips are read off the facts `kindOf` lists and the page's counts, never
                // off where the square is, so a square whose kind and page are seen is not built again.
                Components.run(() ->
                {
                    AutonomyEditorPanel own = new AutonomyEditorPanel(railway, null, () -> { });
                    Set<String> met = new HashSet<>();

                    for (LayoutDiagram page : pages)
                    {
                        for (int x = 0; x < page.getSx(); x++)
                        {
                            for (int y = 0; y < page.getSy(); y++)
                            {
                                TileKey tile = new TileKey(page.getName(), x, y);

                                if (met.add(page.getName() + "|" + kindOf(own, railway, tile) + "/"
                                    + kindOf(own, railway, askTheMarks(own, "leaderOf", tile)))) kinds.add(tile);
                            }
                        }
                    }
                });

                assertTrue(kinds.size() > 100, "precondition: the frozen railway has only " + kinds.size() + " kinds of square");

                for (String language : LanguageFit.BUNDLED)
                {
                    I18n.setLocale(new Locale(language));

                    final int limit = "en".equals(language) ? 100 : 130;
                    final String lang = language;

                    Components.run(() ->
                    {
                        AutonomyEditorPanel diagrams = new AutonomyEditorPanel(railway, null, () -> { });
                        diagrams.setMenuOnly(true);

                        Set<String> tips = new LinkedHashSet<>();

                        for (TileKey tile : kinds)
                        {
                            AutonomyEditorPanel own = new AutonomyEditorPanel(railway, tile.getPage(), () -> { });

                            for (AutonomyEditorPanel panel : new AutonomyEditorPanel[] {own, diagrams})
                            {
                                tipsIn(panel.buildTileMenu(tile, null), tips);
                                JPopupMenu facing = new JPopupMenu();

                                panel.addFacingItems(facing, tile);

                                tipsIn(facing, tips);
                                tipsIn(panel.buildArrivedFromMenu(tile), tips);
                            }
                        }

                        seen[0] += tips.size();
                        for (String tip : tips)
                        {
                            String said = plain(tip);

                            if (said.length() > limit) tooLong.add(language + " (" + said.length() + "): " + said);
                            else if (!tip.contains("width") && !fitsOnALine(said)) tooLong.add(language + " (unwrapped): " + said);
                        }
                    });
                }
                assertTrue(seen[0] > LanguageFit.BUNDLED.length * 20, "precondition: the menus over the frozen"
                    + " railway carried only " + seen[0] + " tooltips in " + LanguageFit.BUNDLED.length
                    + " languages, so the walk did not reach them");

                assertTrue(tooLong.isEmpty(), tooLong.size() + " tooltips on the autonomy right-click menus are too long or too"
                    + " wide (FR-112): " + tooLong);
            }
            finally
            {
                I18n.setLocale(was);
            }
        });
    }

    /** Every tooltip on a menu, its items and its submenus. */
    private static void tipsIn(Container menu, Set<String> into)
    {
        if (menu == null) return;

        if (menu instanceof JComponent && ((JComponent) menu).getToolTipText() != null)
        {
            into.add(((JComponent) menu).getToolTipText());
        }

        Component[] items = menu instanceof JMenu
            ? ((JMenu) menu).getMenuComponents() : menu.getComponents();

        for (Component item : items)
        {
            if (item instanceof JMenu) tipsIn((JMenu) item, into);
            else if (item instanceof JComponent && ((JComponent) item).getToolTipText() != null)
            {
                into.add(((JComponent) item).getToolTipText());
            }
        }
    }

    /**
     * Whether text fits on one tooltip line, by the editor's own rule (`TooltipText.fitsOnOneLine`), so the
     * claim and the wrapping cannot disagree.
     */
    private static boolean fitsOnALine(String text)
    {
        return Reflect.<Boolean>call(TooltipText.class, null, "fitsOnOneLine", text);
    }

    /**
     * The pointer's rule and the click agree about every kind of square (FR-112): `clickChangesDirections` is the
     * diagram's second copy of the questions `tileClicked` and `cycle` ask.  Both answers have to occur, or the
     * agreement is between two constants.
     *
     * MUTATION: drop the link, the ignored or the armed question from the rule.
     */
    @Test
    public void testTheClickAndItsPointerAgree() throws Exception
    {
        List<String> disagreed = new ArrayList<>();
        int turns = 0;
        int leaves = 0;

        for (String page : new String[] {"kinds", "left out"})
        {
            for (int x = 0; x < componentType.values().length + 1; x++)
            {
                for (int y = 0; y < 3; y++)
                {
                    if ("left out".equals(page) && (x > 2 || y != 1)) continue;

                    File doors = Files.createTempDirectory("tc-two-doors").toFile();

                    try
                    {
                        final AutonomySession setup = everyKindOfSquare(doors);
                        final TileKey tile = new TileKey(page, x, y);
                        final AutonomyEditorPanel panel = StationDoors.inAWindow(setup, page);

                        String before = saved(setup, doors);

                        assertEquals(saved(setup, doors), before, "precondition: the setup saves differently twice"
                            + " running, so a change could not be told from no change");

                        final boolean rule = Components.onTheEventThread(() ->
                        {
                            boolean says = panel.clickChangesDirections(tile);

                            panel.tileClicked(tile, squareOf(setup, tile), false);

                            return says;
                        });

                        boolean changed = !before.equals(saved(setup, doors));

                        if (rule != changed)
                        {
                            disagreed.add(tile + " (" + squareOf(setup, tile) + "): the pointer says a click "
                                + (rule ? "turns it" : "leaves it alone") + ", and the click "
                                + (changed ? "changed the setup" : "changed nothing"));
                        }

                        if (rule) turns++;
                        else leaves++;
                    }
                    finally
                    {
                        Trees.delete(doors);
                    }
                }
            }
        }

        assertTrue(disagreed.isEmpty(), disagreed.size() + " squares where the hand and the click disagree (FR-112): "
            + disagreed);

        assertTrue(turns > 0 && leaves > 0, "precondition: the rule said only " + (turns > 0 ? "yes" : "no") + ", so the"
            + " agreement is with a constant");

        // AND ARMED, NOTHING
        File armed = Files.createTempDirectory("tc-two-doors-armed").toFile();

        try
        {
            final AutonomySession setup = everyKindOfSquare(armed);
            final AutonomyEditorPanel panel = StationDoors.inAWindow(setup, "kinds");

            Components.run(AutonomyPanel.toolButton(panel, Tool.TEST)::doClick);

            assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.TEST, "precondition: pressing Test did not arm it");

            List<TileKey> offered = new ArrayList<>();

            for (int x = 0; x < componentType.values().length + 1; x++)
            {
                if (panel.clickChangesDirections(new TileKey("kinds", x, 1))) offered.add(new TileKey("kinds", x, 1));
            }

            assertTrue(offered.isEmpty(), "with Test armed a click tests a path, and the pointer still offers to change the"
                + " directions on " + offered);
        }
        finally
        {
            Trees.delete(armed);
        }
    }

    /** The setup as it saves, every file it writes in order: what a click changes is written there. */
    private static String saved(AutonomySession setup, File folder) throws IOException
    {
        setup.getStore().save();

        StringBuilder text = new StringBuilder();

        try (Stream<Path> files = Files.walk(folder.toPath()))
        {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile).sorted()::iterator)
            {
                text.append(file.getFileName()).append(" = ").append(new String(Files.readAllBytes(file), "UTF-8"));
            }
        }

        return text.toString();
    }

    /** What the setup's graph has on a square, or null - a page left out has none. */
    private static LayoutDiagramComponent squareOf(AutonomySession setup, TileKey tile)
    {
        return setup.getGraph() == null ? null : setup.getGraph().getTiles().get(tile);
    }

    /**
     * A setup with one square of every kind on a row (but the two scissors), a station among them, and a second page
     * left out of autonomy.
     */
    private static AutonomySession everyKindOfSquare(File folder) throws IOException
    {
        componentType[] kinds = componentType.values();

        LayoutDiagram row = new LayoutDiagram("kinds", kinds.length + 1, 3, null, null);

        for (int i = 0; i < kinds.length; i++)
        {
            if (kinds[i] == componentType.CUSTOM_SCISSORS || kinds[i] == componentType.CUSTOM_PERM_SCISSORS) continue;

            String text = kinds[i] == componentType.TEXT ? "words" : kinds[i] == componentType.LINK ? "A" : null;

            row.addComponent(kinds[i], i + 1, 1, 0, 0, 20 + i, 20 + i, accessoryDecoderType.MM2, text);
        }

        row.setPageId("1");

        LayoutDiagram out = new LayoutDiagram("left out", 4, 3, null, null);

        Diagrams.straight(out, 1, 1);
        out.setPageId("2");

        AutonomySession setup = new AutonomySession(folder);

        setup.open(Arrays.asList(row, out));
        setup.initialize("Doors");
        setup.stations().setStation(new TileKey("kinds", 1 + componentType.FEEDBACK.ordinal(), 1), true);
        setup.setPageExcluded("left out", true);
        setup.rebuild();

        return setup;
    }

    /**
     * The guard notices follow the routes the built railway sets each guard by.  The reduction knows a square and not
     * which way a train faces on it, so walking it turned back at any plain sensor.  On the frozen railway: his nine
     * exit guards get exactly two notices (Signals 86 and 87, which routes between the tunnel sidings and the station
     * throats cross) and his six exit signals none; Signal 39 as BottomMainA's exit guard is noticed; a guard no route
     * commands is told so, not that routes turn it green.  How far the notices should follow the routes the runtime
     * runs (Signal 107) is not asserted.
     *
     * MUTATION: walk the built edges as the reduction was walked, every edge from a square whatever its copy, and this
     * fails on Signal 39; call every guard off its station's ways crossed, and it fails on the last.
     */
    @Test
    public void testTheGuardNoticesFollowTheBuiltRailway() throws Exception
    {
        onTheFrozenRailway((railway, pages) ->
        {
            // HIS OWN PAIRINGS, as they are
            assertEquals(exitGuardNotices(railway), new TreeSet<>(Arrays.asList(
                "autosetup.ui.checkExitGuardCrossed BottomMainA Signal 87",
                "autosetup.ui.checkExitGuardCrossed BottomMainB Signal 86")), "the exit guard notices on Adam's own pairings"
                + " are not the two his railway's routes give - 86 and 87, crossed by routes elsewhere");

            TileKey mainA = stationNamed(railway, "BottomMainA");

            assertNotNull(mainA, "precondition: the frozen railway has no BottomMainA");

            // CROSSED ONLY ELSEWHERE, past a sensor the reduction's walk turned back at
            railway.guards().setProtectingSignals(mainA, Arrays.asList(signalNamed(railway, "Signal 39")));

            assertTrue(exitGuardNotices(railway).contains("autosetup.ui.checkExitGuardCrossed BottomMainA Signal 39"), "Signal 39"
                + " as BottomMainA's exit guard is not noticed, though only routes to other stations set it: "
                + exitGuardNotices(railway));

            // NO ROUTE COMMANDS IT: told so, not that routes turn it green
            railway.guards().setProtectingSignals(mainA, Arrays.asList(signalNamed(railway, "Signal 85")));

            assertTrue(exitGuardNotices(railway).contains("autosetup.ui.checkExitGuardOffTheWay BottomMainA Signal 85"),
                "Signal 85, which no route sets, is not told it only shows whether the station is occupied: "
                + exitGuardNotices(railway));
        });
    }

    /** The exit guard notices, as "key station signal". */
    private static Set<String> exitGuardNotices(AutonomySession railway)
    {
        Set<String> out = new TreeSet<>();

        for (AutonomyChecks.Finding finding : railway.checks().check())
        {
            if (finding.getMessageKey().startsWith("autosetup.ui.checkExitGuard"))
            {
                out.add(finding.getMessageKey() + " " + railway.getStore().getPointName(finding.getTile()) + " "
                    + finding.getSubject());
            }
        }

        return out;
    }

    /** The square of the station with this name, or null. */
    private static TileKey stationNamed(AutonomySession railway, String name)
    {
        for (TileKey tile : railway.getStore().getNamedTiles())
        {
            if (name.equals(railway.getStore().getPointName(tile))) return tile;
        }

        return null;
    }

    /** The square of the signal with this accessory name. */
    private static TileKey signalNamed(AutonomySession railway, String name)
    {
        for (Map.Entry<TileKey, LayoutDiagramComponent> tile
            : railway.getGraph().getTiles().entrySet())
        {
            if (tile.getValue().getAccessory() != null && name.equals(tile.getValue().getAccessory().getName()))
            {
                return tile.getKey();
            }
        }

        throw new AssertionError("precondition: the frozen railway has no " + name);
    }
}
