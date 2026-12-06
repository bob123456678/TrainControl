package regression;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation.ToolMark;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.util.I18n;
import support.Diagrams;
import support.Reflect;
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
        session.setStation(EMPTY, true);
        session.setStation(WITH_A_TRAIN, true);
        session.placeLocomotive(WITH_A_TRAIN, "FR-102 train");
        session.rebuild();
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown()
    {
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

        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(session, "main");

        final org.traincontrol.gui.autonomyeditor.StationSettingsWindow window = support.StationDoors.open(panel, EMPTY);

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

        assertNull(markOf(panel, WITH_A_TRAIN), "precondition: the train's square is marked before"
            + " the tool is armed");

        java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "whyButton");

        final javax.swing.AbstractButton why = (javax.swing.AbstractButton) field.get(panel);

        javax.swing.SwingUtilities.invokeAndWait(() -> why.doClick());

        assertTrue(why.isSelected(), "precondition: Why Not Moving did not arm");

        assertEquals(markOf(panel, WITH_A_TRAIN), ToolMark.CLICKABLE,
            "Why Not Moving is waiting for a click and the square with a train on it is not marked in blue - Adam,"
            + " FR-102: \"highlight stations w/ trains on the editor diagram so it's clear what the user can click on\"");

        assertNull(markOf(panel, EMPTY), "a station with no train on it is marked, and there is"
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
        support.LayoutSandbox sandbox = null;

        org.traincontrol.marklin.MarklinControlStation model = null;

        try
        {
            // A SANDBOX FIRST, so the model does not load the machine's own railway (OB-111).
            sandbox = support.LayoutSandbox.open();

            model = support.TestStation.simulated();

            org.traincontrol.base.Locomotive moved = model.newMM2Locomotive("FR-102 moved", 2301);

            assertNotNull(moved, "could not create this test's train");

            model.parseAuto(session.buildConfiguration());

            final org.traincontrol.automation.Layout railway = model.getAutoLayout();

            assertNotNull(railway, "precondition: the fixture built no railway");

            // ON THE RAILWAY THE TRAIN STANDS AT 1,1, where the setup has none; the setup's train at 3,1 is not there.
            for (org.traincontrol.automation.Point point : railway.getPoints()) point.setLocomotive(null);

            org.traincontrol.automation.Point atEmpty = null;

            for (org.traincontrol.automation.Point point : railway.getPoints())
            {
                if (EMPTY.equals(session.getStationIndex().squareOf(point))) atEmpty = point;
            }

            assertNotNull(atEmpty, "precondition: the railway has no Point at 1,1");

            atEmpty.setLocomotive(moved);

            final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, "main", () -> { });

            panel.setRunningLayoutSource(() -> railway);
            panel.setLayoutSource(() -> railway);

            java.lang.reflect.Field field = Reflect.field(AutonomyEditorPanel.class, "whyButton");

            final javax.swing.AbstractButton why = (javax.swing.AbstractButton) field.get(panel);

            javax.swing.SwingUtilities.invokeAndWait(() -> why.doClick());

            assertEquals(markOf(panel, EMPTY), ToolMark.CLICKABLE, "a railway is running"
                + " with a train at 1,1 and Why Not Moving does not mark it - it read the setup, which has none there");

            assertNull(markOf(panel, WITH_A_TRAIN), "a railway is running with no train at 3,1 and"
                + " Why Not Moving marks it - it read the setup's placement, not the railway");

            // AND ONCE A SQUARE IS CLICKED, THE OUTLINES GO: a second train on the railway at 3,1 is outlined while the
            // tool waits, and not once 1,1 has been asked about.
            org.traincontrol.base.Locomotive second = model.newMM2Locomotive("FR-102 second", 2302);

            for (org.traincontrol.automation.Point point : railway.getPoints())
            {
                if (WITH_A_TRAIN.equals(session.getStationIndex().squareOf(point))) point.setLocomotive(second);
            }

            // Asked of the waiting outline itself: once a square is asked about, the answer draws outlines of its own.
            java.lang.reflect.Method waitsOn = Reflect.method(AutonomyEditorPanel.class, "whyWaitsOn", TileKey.class);

            assertTrue((Boolean) waitsOn.invoke(panel, WITH_A_TRAIN), "precondition: the second train at 3,1 is not"
                + " outlined as somewhere to click while Why Not Moving waits");

            javax.swing.SwingUtilities.invokeAndWait(() ->
                panel.tileClicked(EMPTY, session.getGraph().getTiles().get(EMPTY), false));

            assertFalse((Boolean) waitsOn.invoke(panel, WITH_A_TRAIN), "Why Not Moving was asked about 1,1 and still"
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
                if (sandbox != null) sandbox.close();
            }
        }
    }

    /** How the editor marks a square for its tools, asked on the event thread. */
    private static ToolMark markOf(final AutonomyEditorPanel panel, final TileKey tile) throws Exception
    {
        final ToolMark[] out = new ToolMark[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> out[0] = panel.annotationFor(tile).getToolMark());

        return out[0];
    }

    /** The menu item with this text, anywhere in the menu. */
    private static javax.swing.JMenuItem find(java.awt.Container container, String text)
    {
        for (java.awt.Component c : container instanceof javax.swing.JMenu
            ? ((javax.swing.JMenu) container).getMenuComponents() : container.getComponents())
        {
            if (c instanceof javax.swing.JMenuItem && text.equals(((javax.swing.JMenuItem) c).getText()))
            {
                return (javax.swing.JMenuItem) c;
            }

            if (c instanceof java.awt.Container)
            {
                javax.swing.JMenuItem inner = find((java.awt.Container) c, text);

                if (inner != null) return inner;
            }
        }

        return null;
    }

    /**
     * On the frozen railway, a station's exit guard chosen as its entry guard is refused, with the sentence saying the
     * signal is already the exit guard and one signal cannot guard both the way in and the way out (MT-504).
     * `core.testASignalGuardsItsStationAndTheNoticeNamesIt.testAStationsEntryGuardIsNeverItsExitGuard` holds the
     * store's own refusal below this.
     *
     * MUTATION: take the editor's refusal out, or have it say the other guard's sentence.
     */
    @Test
    public void testHisExitGuardIsRefusedAsTheEntryGuard() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        support.LayoutSandbox sandbox = null;

        try
        {
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

            org.traincontrol.marklin.MarklinControlStation model =
                support.TestStation.simulated();

            try
            {
                AutonomySession his = new AutonomySession(sandbox.getFolder());

                his.open(support.LayoutSandbox.wiredPages(model));

                // STEP 1'S STATION: one with an exit guard, or given one through Exit Guard Signal..., as a person
                // does.
                TileKey[] pair = aStationWithAnExitGuard(his);

                final boolean hisOwn = pair != null;

                if (pair == null) pair = aStationAndASignalBesideIt(his);

                assertNotNull(pair, "precondition: no page of the frozen railway has both a station and a signal");

                final TileKey station = pair[0];
                final TileKey signal = pair[1];

                final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, station.getPage());

                if (!hisOwn) pickTheGuard(panel, his, station, signal, false, new java.util.ArrayList<>());

                final java.util.List<TileKey> exitGuards = new java.util.ArrayList<>(his.getProtectingSignals(station));

                final java.util.List<TileKey> entryGuards = new java.util.ArrayList<>(his.getEntrySignals(station));

                assertTrue(exitGuards.contains(signal) && !entryGuards.contains(signal), "precondition: " + signal + " is"
                    + " not the exit guard of " + station + " alone: exit " + exitGuards + ", entry " + entryGuards);

                // STEP 2: Entry Guard Signal..., and the same signal.
                final java.util.List<String> popups = new java.util.ArrayList<>();

                String said = pickTheGuard(panel, his, station, signal, true, popups);

                assertEquals(said, I18n.f("autosetup.ui.signalIsTheExitGuard", privately(panel, "addressOf", signal),
                    privately(panel, "describeTile", station)), "choosing the exit guard as the entry guard is not refused"
                    + " with the sentence saying it is already the exit guard (MT-504)");

                // AND IN A POPUP, in front of the guard window that comes back (MT-505)
                assertEquals(popups, Arrays.asList(plain(said)), "the refusal is not said in a popup (MT-505)");

                assertEquals(his.getEntrySignals(station), entryGuards, "the exit guard was made the entry guard as well"
                    + " (MT-504)");

                assertEquals(his.getProtectingSignals(station), exitGuards, "the refusal changed the exit guards");
            }
            finally
            {
                model.stop();
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            java.util.List<String> popups = new java.util.ArrayList<>();

            pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups);

            assertTrue(popups.isEmpty(), "precondition: pairing a signal nothing refuses raised a popup: " + popups);
            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "precondition: the exit guard was"
                + " not paired");

            // ALREADY ON THE LIST
            pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups);

            assertEquals(popups, Arrays.asList(plain(I18n.f("autosetup.ui.signalAlreadyPaired",
                privately(panel, "addressOf", SIGNAL_86)))), "a signal already on the exit guard list is not refused in a"
                + " popup (MT-505)");

            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the refusal changed the list");

            // THE STATION'S OTHER GUARD
            popups.clear();

            pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, true, popups);

            assertEquals(popups, Arrays.asList(plain(I18n.f("autosetup.ui.signalIsTheExitGuard",
                privately(panel, "addressOf", SIGNAL_86), privately(panel, "describeTile", SIGNALLED)))), "the station's"
                + " exit guard, clicked as its entry guard, is not refused in a popup (MT-505)");

            assertTrue(his.getEntrySignals(SIGNALLED).isEmpty(), "the exit guard was made the entry guard as well");
        }
        finally
        {
            closeEveryDialog();
        }
    }

    /**
     * A click on a square that is not a signal, while a guard is being picked, says why on the hint line, with no popup,
     * and the pick stays on, so the next click on a signal pairs it and brings the guard window back (FR-283).
     *
     * MUTATION: end the pick at a non-signal click in `AutonomyEditorPanel.tileClicked`, or refuse it in a popup again.
     */
    @Test
    public void testANonSignalClickedAsAGuardKeepsThePickOn() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            final String title = I18n.t("autosetup.ui.menuPairEntrySignal");

            clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

            // THE STATION ITSELF, which is no signal
            final org.traincontrol.base.LayoutDiagramComponent station = his.getGraph().getTiles().get(SIGNALLED);

            javax.swing.SwingUtilities.invokeLater(() -> panel.tileClicked(SIGNALLED, station, false));

            assertNull(awaitAPopup(null, 1500), "a square that is not a signal is refused in a popup");
            assertEquals(plain(support.Components.onTheEventThread(() -> hintOf(panel))), plain(I18n.t("autosetup.ui.errorNotASignal")),
                "the hint line does not say why the square is no signal");
            assertTrue(support.Components.onTheEventThread(panel::isFocusedOnSignals), "the pick ended at a non-signal click");
            assertTrue(his.getEntrySignals(SIGNALLED).isEmpty(), "the refusal paired something");

            // THE NEXT CLICK, on a signal, pairs it and brings the window back
            final org.traincontrol.base.LayoutDiagramComponent signal = his.getGraph().getTiles().get(SIGNAL_87);

            javax.swing.SwingUtilities.invokeLater(() -> panel.tileClicked(SIGNAL_87, signal, false));

            javax.swing.JDialog back = awaitWindowTitled(title, null);

            assertEquals(his.getEntrySignals(SIGNALLED), Arrays.asList(SIGNAL_87), "the pick kept on does not pair a signal");

            javax.swing.SwingUtilities.invokeAndWait(buttonIn(back, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);
        }
        finally
        {
            closeEveryDialog();
        }
    }

    /**
     * The editor's banner shows the guard pick's prompt again once the not-a-signal notice fades, since the pick is
     * still on (FR-283), and does not when the pick has ended.
     *
     * MUTATION: drop the `showThen` call in `AutonomyEditorPanel.tileClicked` (say it with `show` alone), and this fails.
     */
    @Test
    public void testTheGuardPickPromptComesBackAfterTheNoticeFades() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");
        final org.traincontrol.gui.autonomy.AutonomyBanner banner = aBannerOn(panel);

        try
        {
            final String title = I18n.t("autosetup.ui.menuPairEntrySignal");
            final String prompt = plain(I18n.t("autosetup.ui.promptClickEntrySignal").split("\\{0\\}")[0]);

            clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

            promptComesBackWhilePicking(his, panel, banner, plain(I18n.t("autosetup.ui.errorNotASignal")), prompt, "signalFor");
        }
        finally
        {
            closeEveryDialog();
        }
    }

    /**
     * The same for the Unavailable while pick (D295): its prompt comes back once a refused square's notice fades, and
     * not once the pick has ended.
     *
     * MUTATION: say the refusal with `say` alone in the blocker branch of `AutonomyEditorPanel.tileClicked`, and this fails.
     */
    @Test
    public void testTheBlockerPickPromptComesBackAfterTheNoticeFades() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the editor needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");
        final org.traincontrol.gui.autonomy.AutonomyBanner banner = aBannerOn(panel);

        try
        {
            final String prompt = plain(I18n.f("autosetup.ui.promptClickBlocker", privately(panel, "describeTile", SIGNALLED)));
            javax.swing.SwingUtilities.invokeAndWait(() -> asked(panel, "armBlockerPick", SIGNALLED));

            assertTrue(bannerSays(banner).contains(prompt), "precondition: the pick's prompt is not on the banner: " + bannerSays(banner));

            // THE STATION ITSELF, which cannot hold itself back
            promptComesBackWhilePicking(his, panel, banner, plain(I18n.f("autosetup.ui.errorBlockerIsTheStation",
                privately(panel, "describeTile", SIGNALLED))), prompt, "blockingFor");
        }
        finally
        {
            closeEveryDialog();
        }
    }

    /**
     * The picks' prompts in English, as the banner shows them (D341): the guard pick says only what to click and how to
     * stop, and the Unavailable while pick names the stations that must stay clear.
     *
     * MUTATION: put "Everything that is not a signal is grayed out." back into `autosetup.ui.promptClickSignal`.
     */
    @Test
    public void testThePicksPromptsSayWhatToClickAndHowToStop() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final java.util.Locale was = I18n.getLocale();
        I18n.setLocale(java.util.Locale.ENGLISH);

        try
        {
            final AutonomySession his = withTwoSignals();
            final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");
            final org.traincontrol.gui.autonomy.AutonomyBanner banner = aBannerOn(panel);
            final String station = privately(panel, "describeTile", SIGNALLED);
            final String title = I18n.t("autosetup.ui.menuPairSignal");

            clickOnTheDiagram(openTheGuardWindow(panel, SIGNALLED, title), title);

            assertEquals(bannerSays(banner), "Click the signal that protects " + station + ". Right-click anywhere to stop.",
                "the guard pick's prompt");

            Reflect.set(AutonomyEditorPanel.class, panel, "signalFor", null);
            javax.swing.SwingUtilities.invokeAndWait(() -> asked(panel, "armBlockerPick", SIGNALLED));

            assertEquals(bannerSays(banner), "Click the stations that must never be occupied when sending trains to "
                + station + ". Right-click anywhere to stop.", "the Unavailable while pick's prompt");
        }
        finally
        {
            I18n.setLocale(was);
            closeEveryDialog();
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
        final org.traincontrol.gui.autonomy.AutonomyBanner banner = support.Components.onTheEventThread(
            org.traincontrol.gui.autonomy.AutonomyBanner::new);

        javax.swing.SwingUtilities.invokeAndWait(() -> banner.showThen(refusal, () -> null));
        final int refused = lingerOf(banner);

        javax.swing.SwingUtilities.invokeAndWait(() -> banner.show(refusal));
        final int plain = lingerOf(banner);

        assertTrue(refused == plain / 2 && refused >= 3000, "the refusal \"" + refusal + "\" stays " + refused
            + " ms, not half of the same words as a notice (" + plain + " ms) and at least 3 s");
    }

    /** How long the banner leaves what it says now before it fades. */
    private static int lingerOf(org.traincontrol.gui.autonomy.AutonomyBanner banner) throws Exception
    {
        return support.Components.onTheEventThread(() ->
            ((javax.swing.Timer) Reflect.get(banner.getClass(), banner, "clear")).getInitialDelay());
    }

    /**
     * A click on the station refused with `refusal` on the banner, then `prompt` once the notice fades; a second refusal
     * after the pick has ended (its field `pick` cleared) fades to no prompt.
     */
    private static void promptComesBackWhilePicking(AutonomySession his, AutonomyEditorPanel panel,
        org.traincontrol.gui.autonomy.AutonomyBanner banner, String refusal, String prompt, String pick) throws Exception
    {
        final org.traincontrol.base.LayoutDiagramComponent station = his.getGraph().getTiles().get(SIGNALLED);

        javax.swing.SwingUtilities.invokeAndWait(() -> panel.tileClicked(SIGNALLED, station, false));

        assertTrue(bannerSays(banner).contains(refusal), "the refusal is not on the banner: " + bannerSays(banner));

        // THE NOTICE FADES: its timer fires
        fadeTheNotice(banner);

        assertTrue(bannerSays(banner).contains(prompt), "the prompt did not come back to the banner: " + bannerSays(banner));

        // A PICK THAT HAS ENDED LEAVES THE BANNER BLANK
        javax.swing.SwingUtilities.invokeAndWait(() -> panel.tileClicked(SIGNALLED, station, false));
        Reflect.set(AutonomyEditorPanel.class, panel, pick, null);

        fadeTheNotice(banner);

        assertFalse(bannerSays(banner).contains(prompt), "the prompt came back after the pick ended");
    }

    /** A banner for the editor, as its window gives it one. */
    private static org.traincontrol.gui.autonomy.AutonomyBanner aBannerOn(AutonomyEditorPanel panel) throws Exception
    {
        return support.Components.onTheEventThread(() ->
        {
            org.traincontrol.gui.autonomy.AutonomyBanner strip = new org.traincontrol.gui.autonomy.AutonomyBanner();
            panel.setBanner(strip);
            return strip;
        });
    }

    private static String bannerSays(org.traincontrol.gui.autonomy.AutonomyBanner banner) throws Exception
    {
        return support.Components.onTheEventThread(() ->
        {
            try
            {
                return plain(((javax.swing.JEditorPane) Reflect.get(banner.getClass(), banner, "message")).getText());
            }
            catch (ReflectiveOperationException cannot)
            {
                throw new AssertionError(cannot);
            }
        });
    }

    /** Fires the banner's fade timer as its linger would. */
    private static void fadeTheNotice(org.traincontrol.gui.autonomy.AutonomyBanner banner) throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                javax.swing.Timer clear = (javax.swing.Timer) Reflect.get(banner.getClass(), banner, "clear");

                clear.getActionListeners()[0].actionPerformed(null);
            }
            catch (ReflectiveOperationException cannot)
            {
                throw new AssertionError(cannot);
            }
        });
    }

    /**
     * Station Settings opened from the track diagram, which has no grid to click (FR-283): a guard's pencil opens the
     * editor on the station, arms no pick and opens no guard window, and Station Settings stays up.
     *
     * MUTATION: drop the `needsTheGrid` test from `StationSettingsWindow.pressGuard`, and this fails.
     */
    @Test
    public void testTheTrackDiagramsGuardPickOpensTheEditor() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("Station Settings needs a display");

        final AutonomySession his = withTwoSignals();
        final java.util.List<TileKey> jumps = new java.util.ArrayList<>();
        final javax.swing.JFrame frame = support.Components.onTheEventThread(() ->
        {
            javax.swing.JFrame main = new javax.swing.JFrame();
            main.setBounds(100, 100, 600, 400);
            main.setVisible(true);
            return main;
        });

        // Set up as AutonomyLifecycle sets up the track diagram's menus
        final AutonomyEditorPanel panel = support.Components.onTheEventThread(() ->
        {
            AutonomyEditorPanel menus = new AutonomyEditorPanel(his, null, () -> { });
            menus.setMenuOnly(true);
            menus.setDialogOwner(frame);
            menus.setOnJumpToPage(jumps::add);
            return menus;
        });

        try
        {
            org.traincontrol.gui.autonomyeditor.StationSettingsWindow window = support.StationDoors.open(panel, SIGNALLED);

            support.Components.press(support.StationDoors.part(window, "station.exitGuardChange", javax.swing.AbstractButton.class));
            support.Components.settle();

            assertEquals(jumps, Arrays.asList(SIGNALLED), "the guard pencil did not open the editor on the station");
            assertFalse(support.Components.onTheEventThread(panel::isFocusedOnSignals), "a pick was armed with no grid to click");
            assertNull(support.StationDoors.guardWindow(), "a guard window opened with no grid to click");
            assertTrue(support.Components.onTheEventThread(window::isShowing), "Station Settings stepped aside for no pick");
        }
        finally
        {
            closeEveryDialog();
            javax.swing.SwingUtilities.invokeAndWait(frame::dispose);
        }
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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();

        his.setProtectingSignals(SIGNALLED, Arrays.asList(SIGNAL_86));
        his.setEntrySignals(SIGNALLED, Arrays.asList(SIGNAL_87));

        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            final String title = I18n.t("autosetup.ui.menuPairSignal");

            javax.swing.JDialog window = openTheGuardWindow(panel, SIGNALLED, title);

            final javax.swing.AbstractButton byAddress = buttonIn(window, I18n.t("autosetup.ui.optionSignalAddress"));

            assertNotNull(byAddress, "the " + title + " window has no By Address button");

            javax.swing.SwingUtilities.invokeLater(byAddress::doClick);

            // THE QUESTION: both addresses, one already on the list and one the station's entry guard
            final javax.swing.JOptionPane asked = awaitAnOptionPane(null, 10000);

            assertNotNull(asked, "By Address asked for no address");

            final String typed = privately(panel, "addressOf", SIGNAL_86) + ", " + privately(panel, "addressOf", SIGNAL_87);

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                textFieldIn(asked).setText(typed);

                buttonIn(asked, javax.swing.UIManager.getString("OptionPane.okButtonText")).doClick();
            });

            String said = awaitAPopup(asked, 5000);

            assertNotNull(said, "two signals refused by address raised no popup (MT-505)");

            assertTrue(said.contains(plain(I18n.f("autosetup.ui.signalAlreadyPaired", privately(panel, "addressOf",
                SIGNAL_86)))) && said.contains(plain(I18n.f("autosetup.ui.signalIsTheEntryGuard", privately(panel,
                "addressOf", SIGNAL_87), privately(panel, "describeTile", SIGNALLED)))), "the popup does not say why each"
                + " signal was refused (MT-505): " + said);

            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the refusals changed the list");
        }
        finally
        {
            closeEveryDialog();
        }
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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final TileKey other = new TileKey("main", 3, 1);

        his.setStation(other, true);
        his.rebuild();
        his.setProtectingSignals(other, Arrays.asList(SIGNAL_86));
        his.setEntrySignals(other, Arrays.asList(SIGNAL_87));

        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            final String name = privately(panel, "describeTile", other);
            java.util.List<String> popups = new java.util.ArrayList<>();

            // PICKED: the other station's exit guard, as this one's exit guard
            String said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups));

            assertTrue(said.contains(name), "the notice does not say the picked guard also guards " + name + ": " + said);
            assertTrue(said.endsWith(plain(I18n.f("autosetup.ui.signalAlsoGuards", privately(panel, "addressOf", SIGNAL_86),
                name))), "the notice does not end saying the guard also guards " + name + ": " + said);
            assertTrue(popups.isEmpty(), "a shared guard was refused: " + popups);
            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86), "the shared guard was not taken");

            // TYPED: the other station's entry guard, by its address
            javax.swing.JDialog window = openTheGuardWindow(panel, SIGNALLED, I18n.t("autosetup.ui.menuPairSignal"));
            javax.swing.JOptionPane popup = typeTheAddress(window, privately(panel, "addressOf", SIGNAL_87));

            assertNull(popup, "a typed guard nothing refuses raised a popup");
            said = plain(support.Components.onTheEventThread(() -> hintOf(panel)));
            assertTrue(said.endsWith(plain(I18n.f("autosetup.ui.signalAlsoGuards", privately(panel, "addressOf", SIGNAL_87),
                name))), "the notice does not end saying the typed guard also guards " + name + ", and only it: " + said);
            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_86, SIGNAL_87), "the typed guard was not taken");
        }
        finally
        {
            closeEveryDialog();
        }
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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            final String station = privately(panel, "describeTile", SIGNALLED);
            final String n86 = privately(panel, "addressOf", SIGNAL_86);
            final String n87 = privately(panel, "addressOf", SIGNAL_87);
            java.util.List<String> popups = new java.util.ArrayList<>();

            // SET, then ADDED: exit guards
            String said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, popups));

            assertTrue(said.contains(n86), "the notice of a guard set does not name signal " + n86 + ": " + said);
            assertEquals(said, plain(I18n.f("autosetup.ui.setSignal", station, I18n.f("autosetup.ui.signalNamed", n86,
                privately(panel, "describeTile", SIGNAL_86)))), "the notice of a guard set does not name it as its row does");

            said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_87, false, popups));

            assertTrue(said.contains(n87), "the notice of a guard added does not name signal " + n87 + ": " + said);

            // REMOVED: the first row's X, from the keyboard
            final String title = I18n.t("autosetup.ui.menuPairSignal");
            final javax.swing.JDialog window = openTheGuardWindow(panel, SIGNALLED, title);
            final javax.swing.JList<?> list = support.Components.inside(window, javax.swing.JList.class);

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                list.setSelectedIndex(0);
                list.getActionMap().get("removeChosen").actionPerformed(null);
            });

            said = plain(support.Components.onTheEventThread(() -> hintOf(panel)));

            assertEquals(his.getProtectingSignals(SIGNALLED), Arrays.asList(SIGNAL_87), "precondition: the first row was not removed");
            assertTrue(said.contains(n86), "the notice of a guard removed does not name signal " + n86 + ": " + said);

            javax.swing.SwingUtilities.invokeAndWait(buttonIn(window, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);
            awaitNoWindowTitled(title);

            // OPENING WITH THE SIGNAL: an entry guard set
            said = plain(pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, true, popups));

            assertTrue(said.contains(n86) && Character.isUpperCase(said.charAt(0)), "the notice of an entry guard set does not"
                + " name signal " + n86 + " with a capital to open the sentence: " + said);
            assertTrue(popups.isEmpty(), "a guard was refused: " + popups);
        }
        finally
        {
            closeEveryDialog();
        }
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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the guard window needs a display");

        final AutonomySession his = withTwoSignals();
        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(his, "main");

        try
        {
            final String title = I18n.t("autosetup.ui.menuPairSignal");
            javax.swing.JDialog window = openTheGuardWindow(panel, SIGNALLED, title);
            final javax.swing.AbstractButton byAddress = buttonIn(window, I18n.t("autosetup.ui.optionSignalAddress"));

            javax.swing.SwingUtilities.invokeLater(byAddress::doClick);

            // THE QUESTION, and its answer to text that is no address
            final javax.swing.JOptionPane asked = awaitAnOptionPane(null, 10000);

            assertNotNull(asked, "Enter Its Address... asked for no address");
            assertHangsOff(asked, window, title, "the address question");

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                textFieldIn(asked).setText("abc");
                buttonIn(asked, javax.swing.UIManager.getString("OptionPane.okButtonText")).doClick();
            });

            javax.swing.JOptionPane answer = awaitAnOptionPane(asked, 5000);

            assertNotNull(answer, "text that is no address raised no popup");
            assertHangsOff(answer, window, title, "the answer to a typed address");
            dismiss(answer);
            javax.swing.SwingUtilities.invokeAndWait(buttonIn(window, I18n.t("autosetup.ui.optionSignalsDone"))::doClick);
            awaitNoWindowTitled(title);

            // A REFUSED CLICK: a signal already on the list
            pickTheGuard(panel, his, SIGNALLED, SIGNAL_86, false, new java.util.ArrayList<>());
            window = openTheGuardWindow(panel, SIGNALLED, title);
            clickOnTheDiagram(window, title);

            final org.traincontrol.base.LayoutDiagramComponent signal = his.getGraph().getTiles().get(SIGNAL_86);

            javax.swing.SwingUtilities.invokeLater(() -> panel.tileClicked(SIGNAL_86, signal, false));

            javax.swing.JOptionPane refused = awaitAnOptionPane(null, 10000);

            assertNotNull(refused, "a signal already on the list was not refused in a popup");
            assertHangsOff(refused, null, title, "the refusal of a signal already on the list");
            dismiss(refused);
        }
        finally
        {
            closeEveryDialog();
        }
    }

    /** A popup titled as the guard window and owned by it, that window or any guard window showing when null. */
    private static void assertHangsOff(javax.swing.JOptionPane pane, javax.swing.JDialog window, String title, String what)
        throws Exception
    {
        java.awt.Window shown = support.Components.onTheEventThread(() -> javax.swing.SwingUtilities.getWindowAncestor(pane));
        java.awt.Window owner = shown.getOwner();

        assertTrue(owner instanceof javax.swing.JDialog && (window == null || owner == window) && owner.isShowing()
            && title.equals(((javax.swing.JDialog) owner).getTitle()), what + " does not hang off the guard window: " + owner);
        assertEquals(((java.awt.Dialog) shown).getTitle(), title, what + " is not titled as the guard window");
    }

    /** Enter Its Address... in the guard window, `typed` given and OK pressed: the popup that follows, or null. */
    private static javax.swing.JOptionPane typeTheAddress(javax.swing.JDialog window, final String typed) throws Exception
    {
        final javax.swing.AbstractButton byAddress = buttonIn(window, I18n.t("autosetup.ui.optionSignalAddress"));

        javax.swing.SwingUtilities.invokeLater(byAddress::doClick);

        final javax.swing.JOptionPane asked = awaitAnOptionPane(null, 10000);

        assertNotNull(asked, "Enter Its Address... asked for no address");

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            textFieldIn(asked).setText(typed);
            buttonIn(asked, javax.swing.UIManager.getString("OptionPane.okButtonText")).doClick();
        });

        return awaitAnOptionPane(asked, 2000);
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

            page.getComponent(x, 0).setAccessory(new org.traincontrol.marklin.MarklinAccessory(null, address,
                org.traincontrol.base.Accessory.accessoryType.SIGNAL, accessoryDecoderType.MM2, "Signal " + address, false,
                0));
        }

        page.setPageId("1");

        his.open(Arrays.asList(page));
        his.initialize("Signals");
        his.setStation(SIGNALLED, true);
        his.rebuild();

        return his;
    }

    /** The station's window, its guard row's pencil pressed, and the guard window titled so that it opens. */
    private static javax.swing.JDialog openTheGuardWindow(final AutonomyEditorPanel panel, final TileKey station,
        String title) throws Exception
    {
        final org.traincontrol.gui.autonomyeditor.StationSettingsWindow settings = support.StationDoors.open(panel, station);

        boolean entry = title.equals(I18n.t("autosetup.ui.menuPairEntrySignal"));

        support.Components.press(support.StationDoors.part(settings, entry ? "station.entryGuardChange"
            : "station.exitGuardChange", javax.swing.AbstractButton.class));

        return awaitWindowTitled(title, null);
    }

    /** Click It on the Diagram, and the window gone to let the click through. */
    private static void clickOnTheDiagram(javax.swing.JDialog window, String title) throws Exception
    {
        final javax.swing.AbstractButton byClick = buttonIn(window, I18n.t("autosetup.ui.optionClickSignal"));

        assertNotNull(byClick, "the " + title + " window has no Click It on the Diagram button");

        javax.swing.SwingUtilities.invokeAndWait(byClick::doClick);

        awaitNoWindowTitled(title);

        javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    /** The guard window titled so, back again, with every popup raised on the way read and dismissed into `popups`. */
    private static javax.swing.JDialog awaitWindowTitledDismissing(String title, javax.swing.JDialog notThisOne,
        java.util.List<String> popups) throws Exception
    {
        long giveUp = System.currentTimeMillis() + 10000;

        while (System.currentTimeMillis() < giveUp)
        {
            javax.swing.JOptionPane popup = awaitAnOptionPane(null, 0);

            if (popup != null)
            {
                popups.add(dismiss(popup));

                continue;
            }

            javax.swing.JDialog found = null;

            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window != notThisOne && window.isShowing()
                    && title.equals(((javax.swing.JDialog) window).getTitle())
                    && optionPaneIn((javax.swing.JDialog) window) == null) found = (javax.swing.JDialog) window;
            }

            // A refusal is said over the window once it is back, posted as it opens: in after one pass of the queue
            javax.swing.SwingUtilities.invokeAndWait(() -> { });

            if (found != null && awaitAnOptionPane(null, 0) == null) return found;

            Thread.sleep(50);
        }

        fail("no window titled \"" + title + "\" appeared");

        return null;
    }

    /** What the next popup says, once dismissed - or null if none shows within the time. */
    private static String awaitAPopup(javax.swing.JOptionPane notThisOne, long millis) throws Exception
    {
        javax.swing.JOptionPane popup = awaitAnOptionPane(notThisOne, millis);

        return popup == null ? null : dismiss(popup);
    }

    /** A showing window's option pane - a message or a question - other than the one given, within the time, or null. */
    private static javax.swing.JOptionPane awaitAnOptionPane(javax.swing.JOptionPane notThisOne, long millis)
        throws Exception
    {
        long giveUp = System.currentTimeMillis() + millis;

        do
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof javax.swing.JDialog) || !window.isShowing()) continue;

                javax.swing.JOptionPane pane = optionPaneIn((javax.swing.JDialog) window);

                if (pane != null && pane != notThisOne) return pane;
            }

            if (millis > 0) Thread.sleep(50);
        }
        while (System.currentTimeMillis() < giveUp);

        return null;
    }

    private static javax.swing.JOptionPane optionPaneIn(java.awt.Container container)
    {
        return support.Components.inside(container instanceof javax.swing.JDialog
            ? ((javax.swing.JDialog) container).getContentPane() : container, javax.swing.JOptionPane.class);
    }

    private static javax.swing.JTextField textFieldIn(java.awt.Container container)
    {
        return support.Components.inside(container, javax.swing.JTextField.class);
    }

    /** A popup's words, as read - and the popup answered, as OK answers it. */
    private static String dismiss(final javax.swing.JOptionPane popup) throws Exception
    {
        String said = plain(String.valueOf(popup.getMessage()));

        javax.swing.SwingUtilities.invokeAndWait(() -> popup.setValue(javax.swing.JOptionPane.OK_OPTION));

        return said;
    }

    /** A sentence as a reader sees it: no markup, and the spacing between sentences as one space. */
    private static String plain(String text)
    {
        return text.replaceAll("<[^>]*>", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
            .replaceAll("\\s+", " ").trim();
    }

    /** Every window a claim left open, closed - so that a red claim leaves nothing modal in front of the next. */
    private static void closeEveryDialog() throws Exception
    {
        for (int round = 0; round < 5; round++)
        {
            boolean any = false;

            for (final java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing())
                {
                    any = true;

                    javax.swing.SwingUtilities.invokeLater(window::dispose);
                }
            }

            if (!any) return;

            Thread.sleep(200);
        }
    }

    /** The first station, by name, with an exit guard, and that guard. */
    private static TileKey[] aStationWithAnExitGuard(AutonomySession his)
    {
        java.util.List<TileKey> stations = new java.util.ArrayList<>();

        for (TileKey key : his.getStore().getNamedTiles())
        {
            if (his.getStore().isStation(key) && !his.getProtectingSignals(key).isEmpty()) stations.add(key);
        }

        stations.sort(java.util.Comparator.comparing(TileKey::toString));

        for (TileKey station : stations)
        {
            for (TileKey signal : his.getProtectingSignals(station))
            {
                if (!his.getEntrySignals(station).contains(signal)) return new TileKey[] {station, signal};
            }
        }

        return null;
    }

    /** The first station, by name, on a page that has a pairable signal - and the first such signal on that page. */
    private static TileKey[] aStationAndASignalBesideIt(AutonomySession his)
    {
        java.util.List<TileKey> stations = new java.util.ArrayList<>();

        for (TileKey key : his.getStore().getNamedTiles())
        {
            if (his.getStore().isStation(key)) stations.add(key);
        }

        stations.sort(java.util.Comparator.comparing(TileKey::toString));

        for (TileKey station : stations)
        {
            TileKey found = null;

            for (java.util.Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> entry
                : his.getGraph().getTiles().entrySet())
            {
                org.traincontrol.base.LayoutDiagramComponent component = entry.getValue();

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
        final TileKey signal, boolean entry, java.util.List<String> popups) throws Exception
    {
        // THE WINDOW'S TITLE is the item's name with nothing paired, whatever the item's label now says.
        final String title = I18n.t(entry ? "autosetup.ui.menuPairEntrySignal" : "autosetup.ui.menuPairSignal");

        javax.swing.JDialog window = openTheGuardWindow(panel, station, title);

        clickOnTheDiagram(window, title);

        final org.traincontrol.base.LayoutDiagramComponent component = his.getGraph().getTiles().get(signal);

        javax.swing.SwingUtilities.invokeLater(() -> panel.tileClicked(signal, component, false));

        // THE WINDOW COMES BACK once the click is answered; the hint line says what the click did.
        javax.swing.JDialog back = awaitWindowTitledDismissing(title, window, popups);

        final String[] said = new String[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> said[0] = hintOf(panel));

        final javax.swing.AbstractButton done = buttonIn(back, I18n.t("autosetup.ui.optionSignalsDone"));

        assertNotNull(done, "the " + title + " window has no Done button");

        javax.swing.SwingUtilities.invokeAndWait(done::doClick);

        awaitNoWindowTitled(title);

        javax.swing.SwingUtilities.invokeAndWait(() -> { });

        return said[0];
    }

    private static javax.swing.JMenuItem itemNamed(java.awt.Container menu, String text)
    {
        java.awt.Component[] children = menu instanceof javax.swing.JMenu
            ? ((javax.swing.JMenu) menu).getMenuComponents() : menu.getComponents();

        for (java.awt.Component child : children)
        {
            if (child instanceof javax.swing.JMenu)
            {
                javax.swing.JMenuItem found = itemNamed((javax.swing.JMenu) child, text);

                if (found != null) return found;
            }
            else if (child instanceof javax.swing.JMenuItem && text.equals(((javax.swing.JMenuItem) child).getText()))
            {
                return (javax.swing.JMenuItem) child;
            }
        }

        return null;
    }

    private static javax.swing.AbstractButton buttonIn(java.awt.Container container, String text)
    {
        return support.Components.inside(container, javax.swing.AbstractButton.class,
            button -> text.equals(button.getText()));
    }

    private static javax.swing.JDialog awaitWindowTitled(String title, javax.swing.JDialog notThisOne) throws Exception
    {
        long giveUp = System.currentTimeMillis() + 10000;

        while (System.currentTimeMillis() < giveUp)
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window != notThisOne && window.isShowing()
                    && title.equals(((javax.swing.JDialog) window).getTitle())) return (javax.swing.JDialog) window;
            }

            Thread.sleep(50);
        }

        fail("no window titled \"" + title + "\" appeared");

        return null;
    }

    private static void awaitNoWindowTitled(String title) throws Exception
    {
        long giveUp = System.currentTimeMillis() + 10000;

        while (System.currentTimeMillis() < giveUp)
        {
            boolean showing = false;

            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing()
                    && title.equals(((javax.swing.JDialog) window).getTitle())) showing = true;
            }

            if (!showing) return;

            Thread.sleep(50);
        }

        fail("the window titled \"" + title + "\" did not close");
    }

    private static String hintOf(AutonomyEditorPanel panel)
    {
        try
        {
            String text = ((javax.swing.JLabel) Reflect.get(AutonomyEditorPanel.class, panel, "hint")).getText();

            return text == null ? null : text.replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").trim();
        }
        catch (ReflectiveOperationException cannot)
        {
            throw new IllegalStateException(cannot);
        }
    }

    /** The addresses of these signals, as the station's menu lists them in its guard items' labels. */
    private static String addressesOf(AutonomyEditorPanel panel, java.util.List<TileKey> signals) throws Exception
    {
        java.lang.reflect.Method describe =
            Reflect.method(AutonomyEditorPanel.class, "signalAddresses", java.util.List.class);

        return (String) describe.invoke(panel, signals);
    }

    /** One of the panel's private one-square describers, as its sentences use them. */
    private static String privately(AutonomyEditorPanel panel, String method, TileKey tile) throws Exception
    {
        return (String) asked(panel, method, tile);
    }

    private static Object asked(AutonomyEditorPanel panel, String method, TileKey tile)
    {
        try
        {
            return Reflect.method(AutonomyEditorPanel.class, method, TileKey.class).invoke(panel, tile);
        }
        catch (ReflectiveOperationException cannot)
        {
            throw new IllegalStateException(cannot);
        }
    }

    /**
     * Everything the tile menus read off a square for a tooltip, and nothing of where it is (FR-209): what is drawn
     * there, whether autonomy ignores it, the point's station-ness and train, the roads and arms it has, its caption
     * and link.  The page's counts the bulk tools carry are the page's, so the caller adds the page.
     */
    private static String kindOf(AutonomyEditorPanel panel, AutonomySession railway, TileKey tile)
    {
        org.traincontrol.base.LayoutDiagramComponent c =
            (org.traincontrol.base.LayoutDiagramComponent) asked(panel, "componentAt", tile);
        boolean live = !(Boolean) asked(panel, "isIgnored", tile) && c != null && !c.isText();
        boolean point = railway.getReducer() != null && railway.getReducer().getPoints().containsKey(tile);
        boolean standing = panel.locomotiveAt(tile) != null;
        TileKey caption = railway.getCaptionTarget(tile);

        return (c == null ? "-" : c.getType() + "." + c.isText() + c.isLink() + c.isSwitch() + c.isSignal()
            + (c.getLabel() == null || c.getLabel().trim().isEmpty())) + "|" + live + point
            + railway.getStore().isStation(tile) + standing + railway.isInTheDrawnArea(tile)
            + (caption == null ? "-" : String.valueOf(caption.equals(tile)))
            + (railway.getStore().getPortalPartner(tile) != null) + "|"
            + (live ? railway.canCarryDirection(tile) + "," + railway.getRoutes(tile).size() + ","
                + railway.getGraph().sharesAnArm(tile) : "") + "|"
            + (standing ? String.valueOf(railway.facingChoices(tile).size()) : "");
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
        support.LayoutSandbox sandbox = null;
        org.traincontrol.marklin.MarklinControlStation model = null;
        java.util.Locale was = I18n.getLocale();

        try
        {
            // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111)
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

            model = support.TestStation.simulated();

            String path = "file:///" + sandbox.getFolder().getAbsolutePath().replace(File.separatorChar, '/') + "/";

            org.traincontrol.marklin.file.CS2File parser = new org.traincontrol.marklin.file.CS2File(path, model);
            parser.setLayoutDataLoc(path);

            final java.util.List<LayoutDiagram> pages = support.LayoutSandbox.wired(model, parser);

            final AutonomySession railway = new AutonomySession(sandbox.getFolder());
            railway.open(pages);

            final java.util.List<String> tooLong = new java.util.ArrayList<>();
            final int[] seen = {0};
            final java.util.List<TileKey> kinds = new java.util.ArrayList<>();
            // ONE SQUARE PER KIND (FR-209): a menu's tooltips are read off the facts `kindOf` lists and the page's counts, never
            // off where the square is, so a square whose kind and page are seen is not built again.
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                AutonomyEditorPanel own = new AutonomyEditorPanel(railway, null, () -> { });
                java.util.Set<String> met = new java.util.HashSet<>();

                for (LayoutDiagram page : pages)
                {
                    for (int x = 0; x < page.getSx(); x++)
                    {
                        for (int y = 0; y < page.getSy(); y++)
                        {
                            TileKey tile = new TileKey(page.getName(), x, y);

                            if (met.add(page.getName() + "|" + kindOf(own, railway, tile) + "/"
                                + kindOf(own, railway, (TileKey) asked(own, "leaderOf", tile)))) kinds.add(tile);
                        }
                    }
                }
            });

            assertTrue(kinds.size() > 100, "precondition: the frozen railway has only " + kinds.size() + " kinds of square");

            for (String language : new String[] {"en", "de", "fr", "nl", "it", "es", "da", "pl"})
            {
                I18n.setLocale(new java.util.Locale(language));

                final int limit = "en".equals(language) ? 100 : 130;
                final String lang = language;

                javax.swing.SwingUtilities.invokeAndWait(() ->
                {
                    AutonomyEditorPanel diagrams = new AutonomyEditorPanel(railway, null, () -> { });
                    diagrams.setMenuOnly(true);

                    java.util.Set<String> tips = new java.util.LinkedHashSet<>();

                    for (TileKey tile : kinds)
                    {
                        AutonomyEditorPanel own = new AutonomyEditorPanel(railway, tile.getPage(), () -> { });

                        for (AutonomyEditorPanel panel : new AutonomyEditorPanel[] {own, diagrams})
                        {
                            tipsIn(panel.buildTileMenu(tile, null), tips);
                            javax.swing.JPopupMenu facing = new javax.swing.JPopupMenu();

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
            assertTrue(seen[0] > 8 * 20, "precondition: the menus over the frozen railway carried only " + seen[0]
                + " tooltips in eight languages, so the walk did not reach them");

            assertTrue(tooLong.isEmpty(), tooLong.size() + " tooltips on the autonomy right-click menus are too long or too"
                + " wide (FR-112): " + tooLong);
        }
        finally
        {
            I18n.setLocale(was);

            if (model != null) model.stop();

            if (sandbox != null) sandbox.close();
        }
    }

    /** Every tooltip on a menu, its items and its submenus. */
    private static void tipsIn(java.awt.Container menu, java.util.Set<String> into)
    {
        if (menu == null) return;

        if (menu instanceof javax.swing.JComponent && ((javax.swing.JComponent) menu).getToolTipText() != null)
        {
            into.add(((javax.swing.JComponent) menu).getToolTipText());
        }

        java.awt.Component[] items = menu instanceof javax.swing.JMenu
            ? ((javax.swing.JMenu) menu).getMenuComponents() : menu.getComponents();

        for (java.awt.Component item : items)
        {
            if (item instanceof javax.swing.JMenu) tipsIn((javax.swing.JMenu) item, into);
            else if (item instanceof javax.swing.JComponent && ((javax.swing.JComponent) item).getToolTipText() != null)
            {
                into.add(((javax.swing.JComponent) item).getToolTipText());
            }
        }
    }

    /**
     * Whether text fits on one tooltip line, by the editor's own rule (`AutonomyEditorPanel.fitsOnOneLine`), so the
     * claim and the wrapping cannot disagree.
     */
    private static boolean fitsOnALine(String text)
    {
        try
        {
            java.lang.reflect.Method rule = Reflect.method(AutonomyEditorPanel.class, "fitsOnOneLine", String.class);

            return (Boolean) rule.invoke(null, text);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError("the editor's one-line rule is not where this claim looks for it", e);
        }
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
        java.util.List<String> disagreed = new java.util.ArrayList<>();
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
                        final AutonomyEditorPanel panel = support.StationDoors.inAWindow(setup, page);

                        String before = saved(setup, doors);

                        assertEquals(saved(setup, doors), before, "precondition: the setup saves differently twice"
                            + " running, so a change could not be told from no change");

                        final boolean[] rule = new boolean[1];

                        javax.swing.SwingUtilities.invokeAndWait(() ->
                        {
                            rule[0] = panel.clickChangesDirections(tile);

                            panel.tileClicked(tile, squareOf(setup, tile), false);
                        });

                        boolean changed = !before.equals(saved(setup, doors));

                        if (rule[0] != changed)
                        {
                            disagreed.add(tile + " (" + squareOf(setup, tile) + "): the pointer says a click "
                                + (rule[0] ? "turns it" : "leaves it alone") + ", and the click "
                                + (changed ? "changed the setup" : "changed nothing"));
                        }

                        if (rule[0]) turns++;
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
            final AutonomyEditorPanel panel = support.StationDoors.inAWindow(setup, "kinds");

            java.lang.reflect.Field button = Reflect.field(AutonomyEditorPanel.class, "testButton");
            final javax.swing.JToggleButton test = (javax.swing.JToggleButton) button.get(panel);

            javax.swing.SwingUtilities.invokeAndWait(() -> test.doClick());

            assertEquals(panel.getTool(), AutonomyEditorPanel.Tool.TEST, "precondition: pressing Test did not arm it");

            java.util.List<TileKey> offered = new java.util.ArrayList<>();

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

        try (java.util.stream.Stream<java.nio.file.Path> files = Files.walk(folder.toPath()))
        {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) files.filter(Files::isRegularFile).sorted()::iterator)
            {
                text.append(file.getFileName()).append(" = ").append(new String(Files.readAllBytes(file), "UTF-8"));
            }
        }

        return text.toString();
    }

    /** What the setup's graph has on a square, or null - a page left out has none. */
    private static org.traincontrol.base.LayoutDiagramComponent squareOf(AutonomySession setup, TileKey tile)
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
        setup.setStation(new TileKey("kinds", 1 + componentType.FEEDBACK.ordinal(), 1), true);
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
        support.LayoutSandbox sandbox = null;
        org.traincontrol.marklin.MarklinControlStation model = null;

        try
        {
            // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111)
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

            model = support.TestStation.simulated();

            String path = "file:///" + sandbox.getFolder().getAbsolutePath().replace(File.separatorChar, '/') + "/";

            org.traincontrol.marklin.file.CS2File parser = new org.traincontrol.marklin.file.CS2File(path, model);
            parser.setLayoutDataLoc(path);

            AutonomySession railway = new AutonomySession(sandbox.getFolder());
            railway.open(support.LayoutSandbox.wired(model, parser));

            // HIS OWN PAIRINGS, as they are
            assertEquals(exitGuardNotices(railway), new java.util.TreeSet<>(Arrays.asList(
                "autosetup.ui.checkExitGuardCrossed BottomMainA Signal 87",
                "autosetup.ui.checkExitGuardCrossed BottomMainB Signal 86")), "the exit guard notices on Adam's own pairings"
                + " are not the two his railway's routes give - 86 and 87, crossed by routes elsewhere");

            TileKey mainA = stationNamed(railway, "BottomMainA");

            assertNotNull(mainA, "precondition: the frozen railway has no BottomMainA");

            // CROSSED ONLY ELSEWHERE, past a sensor the reduction's walk turned back at
            railway.setProtectingSignals(mainA, Arrays.asList(signalNamed(railway, "Signal 39")));

            assertTrue(exitGuardNotices(railway).contains("autosetup.ui.checkExitGuardCrossed BottomMainA Signal 39"), "Signal 39"
                + " as BottomMainA's exit guard is not noticed, though only routes to other stations set it: "
                + exitGuardNotices(railway));

            // NO ROUTE COMMANDS IT: told so, not that routes turn it green
            railway.setProtectingSignals(mainA, Arrays.asList(signalNamed(railway, "Signal 85")));

            assertTrue(exitGuardNotices(railway).contains("autosetup.ui.checkExitGuardOffTheWay BottomMainA Signal 85"),
                "Signal 85, which no route sets, is not told it only shows whether the station is occupied: "
                + exitGuardNotices(railway));

        }
        finally
        {
            if (model != null) model.stop();

            if (sandbox != null) sandbox.close();
        }
    }

    /** The exit guard notices, as "key station signal". */
    private static java.util.Set<String> exitGuardNotices(AutonomySession railway)
    {
        java.util.Set<String> out = new java.util.TreeSet<>();

        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : railway.check())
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
        for (java.util.Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> tile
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
