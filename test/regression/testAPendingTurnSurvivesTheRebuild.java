package regression;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.Problem;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.widgets.PositionAwareJFrame;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.Preference;
import static org.testng.Assert.assertSame;
import static org.testng.Assert.assertNull;
import static support.MainWindow.showsSomethingRuns;
import support.Components;
import support.MainWindow;
import support.PageWindow;
import support.Pixels;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.Settle;

/**
 * A destination turn nobody has managed to write down yet survives a setup rebuild.  `Layout.reversedOnArrival` holds
 * reversals not yet drained into the setup, and `rebuildRunningLayoutFromSetup` replaces the `Layout` wholesale, so
 * the carry (OB-183) must keep them: a turn destroyed mid-drain never self-heals (OB-189).  The rebuild is RUN, and
 * the `assertNotSame` shows it really happened (it is a no-op with no configuration, autonomy busy or no viewer).
 *
 * MUTATION: take the `takeThePendingTurns()` / `putThePendingTurnsBack(...)` pair out of
 * `RunningLayoutSync.rebuildRunningLayoutFromSetup` and this fails, with the record gone.
 *
 * @author Adam
 */
public class testAPendingTurnSurvivesTheRebuild
{
    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;

    /**
     * A record the drain can never write: `SetupTrains.faceTheWayItCameIn` answers null for a Point that is not
     * there, so it is retried at every idle refresh and never consumed.  One that COULD be written would make the test
     * a race between the rebuild and the next refresh.
     */
    private static final String PENDING_LOC = "D3C5 nobody";

    private static final String PENDING_POINT = "D3C5 no such point";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = Railway.open("live-snapshot");
        model = railway.model;
        ui = railway.ui;
        session = railway.session();

        assertNotNull(session, "the snapshot holds no autonomy setup, so there is nothing to rebuild");

        model.parseAuto(session.buildConfiguration());

        assertNotNull(model.getAutoLayout(), "the snapshot did not build to a layout");

        // The configuration the rebuild loads: a null makes the whole method a no-op.
        if (ui.getActiveDiagramConfiguration() == null)
        {
            String active = session.getStore().getActiveConfiguration();

            assertNotNull(active, "the snapshot names no active configuration");

            Reflect.setRun(ui, "activeDiagramConfiguration", active);
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null && model.hasAutoLayout()) model.getAutoLayout().stopLocomotives();
        }
        finally
        {
            if (railway != null) railway.close();
        }
    }

    /** The turn the railway owes the setup is still owed after the setup is rebuilt. */
    @Test
    public void testATurnNobodyHasWrittenYetSurvivesTheRebuild() throws Exception
    {
        Layout before = model.getAutoLayout();

        assertNotNull(before, "there is no running layout to record a turn on");

        // Put back at the end so this class leaves the railway as it found it.
        Map<String, String> owed = before.journeys().takeReversalsOnArrival();

        try
        {
            assertEquals(oweATurnAt(before, PENDING_POINT), PENDING_POINT,
                "the drain consumed a turn it cannot possibly have written, so the record this test"
                + " is about is not the one being carried and nothing below means anything");

            // THE REBUILD: the same call every setup gesture on the diagram's right-click menu makes.
            Components.run(() -> ui.rebuildRunningLayoutFromSetup());

            Components.drain(1);

            Layout after = model.getAutoLayout();

            assertNotNull(after, "the rebuild left no running layout at all");

            assertNotSame(after, before,
                "the rebuild did not replace the running Layout, so nothing had to survive it and this"
                + " test measured nothing.  `rebuildRunningLayoutFromSetup` is a no-op without an"
                + " active configuration, with autonomy busy, or with no viewer panel - one of those"
                + " three is true, and the fixture needs fixing rather than the code");

            Map<String, String> carried = after.journeys().takeReversalsOnArrival();

            try
            {
                assertEquals(carried.get(PENDING_LOC), PENDING_POINT,
                    "a destination turn the railway had not yet managed to write down was discarded by"
                    + " a setup rebuild.  The map lives on the Layout and the rebuild replaces the"
                    + " Layout, so any right-click gesture on the diagram - a home, a direction, a"
                    + " caption - destroys it, and a turn that declined to write once has its retries"
                    + " destroyed with it (D3-C5).  The next dispatch is then offered paths for the"
                    + " wrong heading, which is OB-189.  It owes: " + carried);
            }
            finally
            {
                after.journeys().restoreReversalsOnArrival(carried);
            }
        }
        finally
        {
            owesOnly(owed);
        }
    }

    /**
     * Has the railway owe the setup one turn, nobody's, at this Point, and the window try to write it down: where it is
     * still owed after that.  MEASURED, since a turn that could be written would make what follows a race.
     */
    private static String oweATurnAt(Layout running, String point) throws Exception
    {
        running.journeys().restoreReversalsOnArrival(Collections.singletonMap(PENDING_LOC, point));

        ui.diagramLocGestures().reconcileFacingWhenIdle();

        Components.drain(1);

        Map<String, String> stillOwed = running.journeys().takeReversalsOnArrival();

        running.journeys().restoreReversalsOnArrival(stillOwed);

        return stillOwed.get(PENDING_LOC);
    }

    /** The seeded record goes, whatever became of it, and the railway's own turns go back. */
    private static void owesOnly(Map<String, String> owed)
    {
        if (!model.hasAutoLayout()) return;

        Layout now = model.getAutoLayout();

        now.journeys().takeReversalsOnArrival();
        now.journeys().restoreReversalsOnArrival(owed);
    }

    /**
     * The window's rebuild is the method this class calls and does replace a layout: a fixture that cannot rebuild
     * fails HERE.
     */
    @Test
    public void testTheRebuildReplacesTheRunningLayout() throws Exception
    {
        Layout before = model.getAutoLayout();

        assertNotNull(before, "there is no running layout to rebuild");

        assertTrue(!model.getAutoLayout().isRunning(),
            "the railway is running, and the rebuild refuses while autonomy is busy - so nothing in"
            + " this class is reaching the code it is about");

        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        Components.drain(1);

        assertNotSame(model.getAutoLayout(), before,
            "the window's rebuild did not produce a new Layout, so the carry this class tests has"
            + " nothing to carry anything across");
    }

    /**
     * A setup edit that leaves every caption as it was keeps the track diagram on screen, and one that renames a
     * station builds it again (MT-670).
     *
     * MUTATION: rebuild the grid at every setup change again, or never, and this fails.
     */
    @Test
    public void testAnEditThatLeavesTheCaptionsKeepsTheDiagram() throws Exception
    {
        settle();

        Component before = Rendered.shownPage(ui);

        assertNotNull(before, "precondition: the window shows no track diagram");

        // A DIRECTION ON A PIECE OF TRACK ON THE PAGE SHOWN, as an arrow click sets one, and put back
        setADirectionAndPutItBack(track ->
        {
            rebuild();

            assertSame(Rendered.shownPage(ui), before, "a direction set on " + track + " rebuilt the whole track diagram,"
                + " though no caption changed (MT-670)");
        });

        // A STATION RENAMED: its caption's name changes, which a built grid cannot be told
        String page = shownPageName();
        TileKey station = aNamedStationCaptioned(square -> page.equals(square.getPage()));

        assertNotNull(station, "precondition: page " + page + " has no named station");

        String name = session.getStore().getPointName(station);

        try
        {
            rename(station, name + " MT670");

            assertNotSame(Rendered.shownPage(ui), before, "a station renamed did not rebuild the track diagram, so its caption"
                + " cannot carry the new name (MT-670)");
        }
        finally
        {
            rename(station, name);
        }
    }

    /** What a setup edit is followed by: the railway built from the setup again, and the window finished with it. */
    private static void rebuild() throws Exception
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup(true, new LinkedHashSet<String>()));

        settle();
    }

    private static void rename(TileKey station, String name) throws Exception
    {
        session.stations().setPointName(station, name);

        rebuild();
    }

    /** The first station with a name whose caption is drawn on such a square, or null. */
    private static TileKey aNamedStationCaptioned(Predicate<TileKey> on)
    {
        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            TileKey station = on.test(square) ? ui.stationCaptions().autonomyCaptions().apply(square) : null;

            if (station != null && session.getStore().getPointName(station) != null) return station;
        }

        return null;
    }

    /**
     * While anything runs (the spinner's gate: a run, a Graceful Stop's coast-down, a hand send) the track diagram
     * draws none of the directions trains may or may not take, and they come back as the spinner stops (MT-686).
     *
     * MUTATION: draw the arrows whatever runs, gate them on the run alone, or leave the spinner's refresh not asking
     * after them, and this fails.
     */
    @Test
    public void testTheArrowsAreHiddenWhileAutonomyRuns() throws Exception
    {
        Preferences prefs = TrainControlUI.getPrefs();

        String restrictionsWere = prefs.get(Preference.RESTRICTION_ARROWS.key, null);
        String allowedWere = prefs.get(Preference.ALLOWED_DIRECTIONS.key, null);

        final JButton graceful = MainWindow.part(ui, "gracefulStop");
        final AtomicInteger hands = MainWindow.part(ui, "handSendsUnderWay");

        final boolean gracefulWas = graceful.isEnabled();

        final Layout running = model.getAutoLayout();
        boolean handSent = false;

        try
        {
            // WHAT THE DIAGRAM DRAWS WITH BOTH KINDS OF ARROW TURNED OFF, which is what hidden means
            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, false);
            prefs.putBoolean(Preference.ALLOWED_DIRECTIONS.key, false);

            theMarksRefresh();

            int none = arrowPixels();

            // BOTH ASKED FOR, so every square in use draws one
            prefs.putBoolean(Preference.RESTRICTION_ARROWS.key, true);
            prefs.putBoolean(Preference.ALLOWED_DIRECTIONS.key, true);

            theMarksRefresh();
            theSpinnersRefresh();

            assertFalse(showsSomethingRuns(ui), "precondition: the spinner turns with nothing running");

            assertTrue(arrowPixels() > none, "precondition: the track diagram draws no arrows with the railway at rest");

            // THE RUN STARTS
            Reflect.set(Layout.class, running, "running", true);

            theSpinnersRefresh();

            assertTrue(showsSomethingRuns(ui), "precondition: the spinner does not turn with autonomy running");

            assertEquals(arrowPixels(), none, "the track diagram still draws arrows while autonomy runs");

            // GRACEFUL STOP: the run is over, and the trains coast down, the spinner turning
            Reflect.set(Layout.class, running, "running", false);

            Components.run(() -> graceful.setEnabled(true));

            theSpinnersRefresh();

            assertTrue(showsSomethingRuns(ui), "precondition: the spinner stops for a Graceful Stop's coast-down");

            assertEquals(arrowPixels(), none, "the arrows came back as Graceful Stop was pressed, while the trains still"
                + " coasted down and the spinner turned (MT-686)");

            // AND THE LAST TRAIN STOPS
            Components.run(() -> graceful.setEnabled(false));

            theSpinnersRefresh();

            assertFalse(showsSomethingRuns(ui), "precondition: the spinner turns on after the run");

            assertTrue(arrowPixels() > none, "the arrows did not come back as the spinner stopped");

            // A HAND SEND, which the spinner shows too
            hands.incrementAndGet();
            handSent = true;

            theSpinnersRefresh();

            assertTrue(showsSomethingRuns(ui), "precondition: the spinner does not turn for a hand send");

            assertEquals(arrowPixels(), none, "the track diagram draws arrows while a train sent by hand runs, the"
                + " spinner turning");

            hands.decrementAndGet();
            handSent = false;

            theSpinnersRefresh();

            assertTrue(arrowPixels() > none, "the arrows did not come back after the hand send");
        }
        finally
        {
            Reflect.set(Layout.class, running, "running", false);

            if (handSent) hands.decrementAndGet();

            Components.run(() -> graceful.setEnabled(gracefulWas));

            putBack(Preference.RESTRICTION_ARROWS.key, restrictionsWere);
            putBack(Preference.ALLOWED_DIRECTIONS.key, allowedWere);

            theSpinnersRefresh();
            theMarksRefresh();
        }
    }

    /** The refresh that turns the spinner on Start or stops it, as the window makes it where what runs changes. */
    private static void theSpinnersRefresh() throws Exception
    {
        Components.run(() -> ((AutonomyLifecycle.Main) ui).refreshWhatWaitsForTheTrains());

        settle();
    }

    private static void theMarksRefresh() throws Exception
    {
        Components.run(ui::refreshStaticAutonomyLayer);

        settle();
    }

    /** A setting of the operator's as it was before a claim changed it; null where it was not set. */
    private static void putBack(String key, String was)
    {
        if (was == null) TrainControlUI.getPrefs().remove(key);
        else TrainControlUI.getPrefs().put(key, was);
    }

    /** How many red or green pixels the track diagram's marks paint over every square it marks, each on black. */
    private static int arrowPixels()
    {
        int count = 0;

        for (TileAnnotation mark : Rendered.marks(ui).values())
        {
            if (mark == null) continue;

            count += Pixels.count(Pixels.on(Color.BLACK, 30, 30, g -> mark.paint(g, 30, 30, false)), rgb ->
            {
                Color c = new Color(rgb);

                boolean green = c.getGreen() > 150 && c.getRed() < 120 && c.getBlue() < 140;
                boolean red = c.getRed() > 150 && c.getGreen() < 80 && c.getBlue() < 80;

                return green || red;
            });
        }

        return count;
    }

    /**
     * A setup edit that keeps the track diagram on screen forgets the other pages the page cache keeps, as the rebuild
     * it skips did: a page put back into autonomy would otherwise come back with none of its captions.
     *
     * MUTATION: keep the other cached pages through an edit that keeps the diagram, and this fails.
     */
    @Test
    public void testAnEditThatKeepsTheDiagramForgetsTheOtherPages() throws Exception
    {
        settle();

        final String first = shownPageName();
        final Object second = anotherIn("LayoutList");

        if (second == null) throw new AssertionError("the frozen railway has one page, so no other page can be cached");

        try
        {
            // THE OTHER PAGE DRAWN, AND THIS ONE BROUGHT BACK, so both are in the page cache
            pick("LayoutList", second);
            pick("LayoutList", first);

            Map<String, JPanel> cache = Rendered.cachedPages(ui);

            assertTrue(cache.size() >= 2, "precondition: the page cache does not hold both pages: " + cache.keySet());

            Container before = Rendered.shownPage(ui);
            final int captionsBefore = captionsOf(before);

            assertTrue(captionsBefore > 0, "precondition: the page shown has no captions in the station map");

            // AN EDIT THAT KEEPS THE DIAGRAM ON SCREEN
            setADirectionAndPutItBack(track ->
            {
                rebuild();

                assertSame(Rendered.shownPage(ui), before, "precondition: the edit did not keep the diagram on screen");

                Map<String, JPanel> after = Rendered.cachedPages(ui);

                for (JPanel kept : after.values())
                {
                    assertSame(kept, before, "an edit that kept the diagram on screen kept another page in the page"
                        + " cache, which comes back as it was drawn before the edit (RSA38-B1): " + after.keySet());
                }

                // AND THE PAGE SHOWN KEEPS ITS CAPTIONS: forgotten with the rest, no update would reach them
                assertEquals(captionsOf(before), captionsBefore, "an edit that kept the diagram on screen let go of its"
                    + " captions, which nothing then writes (RSA39-C2)");
            });
        }
        finally
        {
            pick("LayoutList", first);
        }
    }

    /**
     * A grid the window has replaced is let go (the map that found a panel's grid once kept every grid ever built).
     *
     * MUTATION: keep the window's grids in a map again, and this fails.
     */
    @Test
    public void testAReplacedGridIsLetGo() throws Exception
    {
        settle();

        WeakReference<LayoutGrid> old = new WeakReference<>(LayoutGrid.of(Rendered.shownPage(ui)));

        assertNotNull(old.get(), "precondition: the window's diagram is no grid's");

        // A STATION RENAMED AND PUT BACK: two rebuilds, the grid replaced
        TileKey station = aNamedStationCaptioned(square -> true);

        assertNotNull(station, "precondition: the frozen railway has no named station");

        String name = session.getStore().getPointName(station);

        try
        {
            rename(station, name + " C3");
        }
        finally
        {
            rename(station, name);
        }

        assertNotSame(LayoutGrid.of(Rendered.shownPage(ui)), old.get(), "precondition: the rename did not"
            + " replace the grid");

        // Up to 20 s for the collector under a laned battery's load; a grid still held never clears, so the wait cannot
        // pass a leak.
        Components.waitFor(() ->
        {
            System.gc();

            return old.get() == null;
        }, 20000);

        assertNull(old.get(), "a grid the window replaced is still held, as every one it builds would be (RSA38-C3)");
    }

    /**
     * A page the page cache brings back is wired, every tile and caption of it registered, after the same page was
     * drawn at the other size while it was put away: the registrations are kept by square, the same at both sizes.
     *
     * MUTATION: put a cached page back without asking whether it is still wired, and this fails.
     */
    @Test
    public void testACachedPageComesBackWired() throws Exception
    {
        // An empty page cache first: a page already kept at the other size would come back from it below and take
        // nothing
        Components.run(ui::repaintLayout);

        settle();

        final JComboBox<?> sizes = MainWindow.part(ui, "SizeList");
        final Object page = shownPageName();
        final Object size = sizes.getSelectedItem();
        final Object away = anotherIn("LayoutList");
        final Object bigger = anotherIn("SizeList");

        if (away == null || bigger == null) throw new AssertionError("the window has one page or one size");

        try
        {
            // ANOTHER PAGE, THE OTHER SIZE, THIS PAGE AT IT, AND THIS SIZE AGAIN - this page's panel from the cache
            pick("LayoutList", away);
            pick("SizeList", bigger);
            pick("LayoutList", page);
            pick("SizeList", size);

            Container shown = Rendered.shownPage(ui);

            LayoutGrid grid = LayoutGrid.of(shown);

            assertNotNull(grid, "precondition: the page shown is no grid's");

            assertTrue(grid.tilesAreStillRegistered(), "a page brought back from the page cache has tiles nobody tells"
                + " anything - its switches, sensors, trains' lines and arrows frozen (RSA39)");

            assertTrue(captionsOf(shown) > 0, "a page brought back from the page cache has no captions in the station map -"
                + " frozen (RSA39)");
        }
        finally
        {
            pick("SizeList", size);
            pick("LayoutList", page);
        }
    }

    /**
     * A setup edit the build refuses still tells the track diagram, as the Autonomy menu's door does: through the
     * editor's door the railway was left as it was and nothing else followed.
     *
     * MUTATION: leave the diagram untold where the build refuses, and this fails.
     */
    @Test
    public void testARefusedRebuildStillTellsTheDiagram() throws Exception
    {
        settle();

        final String page = shownPageName();
        final String leftOut = pageTwoToLeaveOut();

        try
        {
            pick("LayoutList", leftOut);
            pick("LayoutList", page);

            Map<String, JPanel> cache = Rendered.cachedPages(ui);

            assertTrue(cache.keySet().stream().anyMatch(k -> k.startsWith(leftOut + " ")), "precondition: page "
                + leftOut + " is not in the page cache: " + cache.keySet());

            Layout before = model.getAutoLayout();

            session.setPageExcluded(leftOut, true);

            // The build refuses, for the page left out: a link pointing at it is the blocking problem the load door
            // refuses on.  Without this a harmless page left out takes the unchanged-railway branch and the claim meets
            // no refusal
            assertTrue(refusedForALinkToAPageLeftOut(), "precondition: leaving page " + leftOut + " out does not leave the"
                + " setup unable to build, so there is no refused build for this claim to be about (RSA39-C3)");

            rebuild();

            if (model.getAutoLayout() != before)
            {
                throw new AssertionError("leaving " + leftOut + " out did not stop the build here, so the door the build"
                    + " refuses is not reached");
            }

            Map<String, JPanel> after = Rendered.cachedPages(ui);

            assertFalse(after.keySet().stream().anyMatch(k -> k.startsWith(leftOut + " ")), "a page left out in an edit the"
                + " build refused is still in the page cache, and comes back with the captions it had (RSA39-C3): "
                + after.keySet());
        }
        finally
        {
            session.setPageExcluded(leftOut, false);

            rebuild();

            pick("LayoutList", page);
        }
    }

    /**
     * A build keeps both of its captions of a station captioned on two squares (a long platform labeled at both ends),
     * and a later build's caption still takes an earlier build's place.
     *
     * MUTATION: let a build evict its own caption again, or no caption evict another, and this fails.
     */
    @Test
    public void testABuildKeepsBothCaptionsOfAStation() throws Exception
    {
        final TileKey station =
            new TileKey("RSA40-C1", 1, 1);

        final JPanel owner = new JPanel();

        final JLabel first = new JLabel();
        final JLabel second = new JLabel();
        final JLabel later = new JLabel();

        Object build = new Object();

        first.putClientProperty(LayoutGrid.LAYOUT_STATION_BUILD, build);
        second.putClientProperty(LayoutGrid.LAYOUT_STATION_BUILD, build);
        later.putClientProperty(LayoutGrid.LAYOUT_STATION_BUILD, new Object());

        try
        {
            // ONE BUILD'S TWO CAPTIONS OF THE STATION, neither on screen yet
            Components.run(() ->
            {
                ui.addLayoutStation(station, first, owner);
                ui.addLayoutStation(station, second, owner);
            });

            assertEquals(new HashSet<>(ui.getLayoutStations(station)), new HashSet<>(
                Arrays.asList(first, second)), "a build let go of its own caption of a station captioned twice,"
                + " which is then never written (RSA40-C1)");

            // AND THE NEXT BUILD'S, which takes their place
            Components.run(() -> ui.addLayoutStation(station, later, owner));

            assertEquals(new HashSet<>(ui.getLayoutStations(station)), new HashSet<>(
                Arrays.asList(later)), "a later build's caption did not take the earlier build's place");
        }
        finally
        {
            Components.run(() -> ui.forgetLayoutStations(
                Arrays.asList(first, second, later), null));
        }
    }

    /**
     * A station captioned on two pages keeps a caption on each, and both are written (OB-341): the station map is
     * keyed by the STATION's square, and a label is let go of only by a successor on the SAME page.
     *
     * MUTATION: let a later page's label evict another page's, and this fails.
     */
    @Test
    public void testAStationCaptionedOnTwoPagesKeepsACaptionOnEach() throws Exception
    {
        final TileKey station = aCaptionedStationOnTheShownPage();

        final JPanel owner = new JPanel();

        final StationCaption onPageA = aCaptionOf("OB-341 page A");
        final StationCaption onPageB = aCaptionOf("OB-341 page B");

        try
        {
            Components.run(() ->
            {
                ui.addLayoutStation(station, onPageA, owner);
                ui.addLayoutStation(station, onPageB, owner);
            });

            assertTrue(ui.getLayoutStations(station).contains(onPageA), "page B's caption let go of page A's, which is"
                + " detached in the page cache and alive: back on page A it would be written never again");

            assertTrue(ui.getLayoutStations(station).contains(onPageB), "page B's caption is not registered");

            // THE WINDOW WRITES ITS CAPTIONS
            ui.updateVisiblePoints();

            Components.drain(2);

            String shown = null;

            for (JLabel real : ui.getLayoutStations(station))
            {
                if (real != onPageA && real != onPageB) shown = real.getText();
            }

            assertNotNull(shown, "precondition: the window has no caption of its own at " + station);

            assertFalse(onPageB.getText().isEmpty(), "page B's caption was not written: it still says nothing");

            assertEquals(onPageA.getText(), shown, "page A's caption was not written with the station's text");
            assertEquals(onPageB.getText(), shown, "page B's caption was not written with the station's text");
        }
        finally
        {
            Components.run(() -> ui.forgetLayoutStations(
                Arrays.asList(onPageA, onPageB), null));
        }
    }

    /** A caption as a build of its own on this page stamps it. */
    private static StationCaption aCaptionOf(String page)
    {
        StationCaption caption = new StationCaption();

        caption.putClientProperty(LayoutGrid.LAYOUT_STATION_BUILD, new Object());
        caption.putClientProperty(LayoutGrid.LAYOUT_STATION_PAGE, page);

        return caption;
    }

    /**
     * The grid stamps every caption it registers with the page it drew it on (OB-341), which lets a later page's build
     * tell its own page's earlier label from another page's.
     *
     * MUTATION: leave the stamp off the grid's labels, and this fails.
     */
    @Test
    public void testTheGridStampsItsCaptionsWithTheirPage() throws Exception
    {
        TileKey station = aCaptionedStationOnTheShownPage();

        for (JLabel real : ui.getLayoutStations(station))
        {
            assertEquals(real.getClientProperty(LayoutGrid.LAYOUT_STATION_PAGE), station.getPage(),
                "a caption the grid of " + station.getPage() + " registered does not carry the page it was drawn on");
        }
    }

    /**
     * A pop-up diagram follows a caption that is taken off, and stops writing the station into it (OB-341):
     * `autonomySetupChanged` brought only the main window's diagram into step.  "Stop Showing" is the remedy the setup
     * check's duplicate-caption error asks for.
     *
     * MUTATION: leave the pop-ups out of `autonomySetupChanged`, and this fails.
     */
    @Test
    public void testAPopUpFollowsACaptionThatIsTakenOff() throws Exception
    {
        settle();

        final TileKey station = aStationDrawnOnceOnTheShownPage();
        final TileKey square = session.captions().drawnCaptionsFor(station).get(0);

        final LayoutPopupWindow popup = openAMediumPopUp();

        try
        {
            assertTrue(labelsInPopup(station, popup) > 0, "precondition: the pop-up draws no caption of " + station);

            // TAKEN OFF through the editor's door, and the window told as the editor tells it
            caption(square, null);

            Components.drain(20);

            assertEquals(labelsInPopup(station, popup), 0, "the pop-up still holds a caption of " + station + " that was taken"
                + " off the setup, and goes on writing the station into it");
        }
        finally
        {
            caption(square, station);

            Components.run(popup::dispose);

            Components.drain(1);
        }
    }

    /** Has a square show this station, or none (null), through the editor's door, and tells the window as the editor does. */
    private static void caption(TileKey square, TileKey station) throws Exception
    {
        session.captions().setCaption(square, station);

        Components.run(ui::autonomySetupChanged);
    }

    /**
     * A pop-up the operator has sized and placed keeps its size and place when a caption on its page changes, and the
     * bounds remembered for it are not overwritten (OB-341); an explicit page change still sizes the window.  Modeled
     * on the validator's probe; Remember Window Location is switched on and put back after.
     *
     * MUTATION: let the caption redraw pack and save as `refreshDiagram` does, and this fails.
     */
    @Test
    public void testAPopUpKeepsItsSizeAndPlaceWhenACaptionChanges() throws Exception
    {
        settle();

        final TileKey station = aStationDrawnOnceOnTheShownPage();
        final TileKey square = session.captions().drawnCaptionsFor(station).get(0);

        // REMEMBER WINDOW LOCATION, the operator's own choice put back below: off while it opens, or it would open at the
        // size another class of a battery's lane left for the page's name, not at its page's; then on
        final Preferences prefs = TrainControlUI.getPrefs();

        final String rememberWas = prefs.get(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);

        prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);

        LayoutPopupWindow popup = null;
        String kept = null;

        try
        {
            popup = openAMediumPopUp();

            final LayoutPopupWindow window = popup;

            kept = "LayoutPopupUI_" + window.getLayoutTitle() + "_" + window.getLayoutSize();

            forgetTheBounds(kept);

            prefs.putBoolean(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);

            final Dimension natural = sizeOf(window);

            // THE OPERATOR SIZES IT AND MOVES IT
            Components.run(() ->
            {
                window.setSize(Math.max(300, natural.width - 160), Math.max(250, natural.height - 120));
                window.setLocation(window.getX() + 37, window.getY() + 23);
            });

            Components.drain(10);

            final Dimension sized = sizeOf(window);
            final java.awt.Point placed = Components.onTheEventThread(window::getLocation);

            assertTrue(sized.width < natural.width && sized.height < natural.height,
                "precondition: the pop-up was not made smaller: " + natural + " then " + sized);

            final String keptName = kept;

            Components.waitFor(() -> prefs.getInt(keptName + "_width", -1) == sized.width, 5000);

            final StringBuilder rememberedNow = new StringBuilder();

            for (String suffix : BOUNDS)
                rememberedNow.append(' ').append(suffix).append('=').append(prefs.getInt(keptName + suffix, -1));

            assertEquals(prefs.getInt(kept + "_width", -1), sized.width,
                "precondition: the size the operator chose is not what is remembered for the window (visible "
                + window.isVisible() + ", remembers locations "
                + PositionAwareJFrame.remembersWindowLocations() + ", key " + kept + ", kept"
                + rememberedNow + ", popups saved " + savedPopUps(prefs) + ", window " + window.getTitle() + " "
                + window.getBounds() + ")");

            // A CAPTION OF ITS PAGE TAKEN OFF, the window told as the editor tells it
            caption(square, null);

            Components.drain(20);

            Components.waitFor(() -> labelsInPopup(station, window) == 0, 5000);

            Components.drain(5);

            // IT WAS REDRAWN, or what follows would pass for a window nothing touched
            assertEquals(labelsInPopup(station, window), 0, "precondition: the pop-up was not redrawn, so nothing here was"
                + " asked");

            final Dimension after = sizeOf(window);
            final java.awt.Point stands = Components.onTheEventThread(window::getLocation);

            assertEquals(after, sized, "the pop-up the operator sized went back to " + after + " when a caption of"
                + " its page changed");

            assertEquals(stands, placed, "the pop-up the operator moved went to " + stands + " when a caption of"
                + " its page changed");

            assertEquals(prefs.getInt(kept + "_width", -1), sized.width, "the width remembered for the window was written"
                + " over with the natural size");

            assertEquals(prefs.getInt(kept + "_height", -1), sized.height, "the height remembered for the window was written"
                + " over with the natural size");

            // AN EXPLICIT PAGE CHANGE STILL SIZES IT, as it did: the page is drawn and the window fits it
            window.goToLayoutPage(MainWindow.<JComboBox<?>>part(ui, "LayoutList").getSelectedIndex());

            Components.drain(20);

            // The resize can follow the pumps on a busy machine: waited for, and judged below either way
            Components.waitFor(() -> natural.equals(sizeOf(window)), 5000);

            assertEquals(sizeOf(window), natural, "a page change no longer sizes the pop-up to its page");
        }
        finally
        {
            caption(square, station);

            if (popup != null) Components.run(popup::dispose);

            if (kept != null) forgetTheBounds(kept);

            putBack(PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);

            Components.drain(1);
        }
    }

    /** What a remembered window's preferences end in. */
    private static final String[] BOUNDS = {"_x", "_y", "_width", "_height", "_state"};

    private static void forgetTheBounds(String window)
    {
        for (String suffix : BOUNDS) TrainControlUI.getPrefs().remove(window + suffix);
    }

    private static Dimension sizeOf(Component window)
    {
        return Components.onTheEventThread(window::getSize);
    }

    /** How many of the station's registered caption labels sit inside this pop-up. */
    private static int labelsInPopup(TileKey station, LayoutPopupWindow popup)
    {
        return Components.onTheEventThread(() -> labelsIn(ui.getLayoutStations(station), popup));
    }

    private static int labelsIn(Collection<JLabel> labels, Container container)
    {
        return (int) labels.stream().filter(label -> SwingUtilities.isDescendingFrom(label, container)).count();
    }

    /** The pop-up size keys now in the preferences, for a failure message. */
    private static String savedPopUps(Preferences prefs)
    {
        try
        {
            StringBuilder keys = new StringBuilder();

            for (String key : prefs.keys()) if (key.startsWith("LayoutPopupUI") && key.endsWith("_width")) keys.append(key).append(' ');

            return keys.toString();
        }
        catch (BackingStoreException e)
        {
            return e.toString();
        }
    }

    /** The Medium button's pop-up of the page shown, once it is up and its pictures are drawn. */
    private static LayoutPopupWindow openAMediumPopUp() throws Exception
    {
        LayoutPopupWindow popup = PageWindow.openMedium(ui);

        Rendered.tilesSettled(ui);

        settle();

        return popup;
    }

    /** Whether the setup's graph blocks the build because a link points at a page left out of autonomy. */
    private static boolean refusedForALinkToAPageLeftOut()
    {
        for (Problem problem : session.getGraph().getProblems())
        {
            if (problem.isBlocking()
                && TileGraph.ERROR_PORTAL_EXCLUDED.equals(problem.getMessageKey()))
            {
                return true;
            }
        }

        return false;
    }

    /** A station on the page shown that the window draws a caption for. */
    private static TileKey aCaptionedStationOnTheShownPage() throws Exception
    {
        settle();

        String shownPage = shownPageName();

        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            if (shownPage.equals(square.getPage()) && session.getStore().isStation(square)
                && !ui.getLayoutStations(square).isEmpty())
            {
                return square;
            }
        }

        throw new AssertionError("no captioned station on page " + shownPage);
    }

    /**
     * A station renamed while the setup cannot build keeps the train standing at it on its caption: the railway, left
     * as it was, still carries the names it was built with, and the caption, asked by the new name, found no Point
     * there.
     *
     * MUTATION: find the railway's Points by the setup's names alone, and this fails.
     */
    @Test
    public void testARenameTheBuildRefusesKeepsTheTrainOnItsCaption() throws Exception
    {
        settle();

        String shownPage = shownPageName();
        String out = pageTwoToLeaveOut();

        // A STATION ON THE PAGE SHOWN WITH A TRAIN STANDING AT IT
        TileKey station = null;
        String train = null;

        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!shownPage.equals(square.getPage()) || ui.getLayoutStations(square).isEmpty()) continue;

            List<Point> standing = ui.stationCaptions().getAutonomyOccupantsForTile(square);

            if (!standing.isEmpty() && session.getStore().getPointName(square) != null)
            {
                station = square;
                train = standing.get(0).getCurrentLocomotive().getName();
                break;
            }
        }

        if (station == null) throw new AssertionError("no train stands at a captioned station on page " + shownPage);

        final TileKey at = station;

        // Inactive captions hidden, so the half that hides a station autonomy cannot choose is asked too; the setting
        // is the operator's, put back below
        final String inactiveWere = TrainControlUI.getPrefs().get(Preference.INACTIVE_LABELS.key, null);

        TrainControlUI.getPrefs().putBoolean(Preference.INACTIVE_LABELS.key, false);

        captionsSettled();

        // WHAT IT SAYS WITH THE TRAIN STANDING THERE - the train's name, shortened as a caption shortens it, and its arrow
        final String said = captionText(at);

        assertFalse(said.trim().isEmpty(), "precondition: the caption at " + at + " says nothing of " + train);

        String name = session.getStore().getPointName(at);

        Layout before = model.getAutoLayout();

        try
        {
            // THE SETUP UNABLE TO BUILD, and the station renamed through the editor's door
            session.setPageExcluded(out, true);
            session.stations().setPointName(at, name + " C2");

            // THE BUILD REFUSES, as in testARefusedRebuildStillTellsTheDiagram
            assertTrue(refusedForALinkToAPageLeftOut(), "precondition: leaving page " + out + " out does not leave the"
                + " setup unable to build, so there is no refused build for this claim to be about (RSA40-C2)");

            rebuild();

            if (model.getAutoLayout() != before) throw new AssertionError("leaving " + out + " out did not stop the build");

            captionsSettled();

            assertEquals(captionText(at), said, "the caption at " + at + " no longer shows " + train + " standing there"
                + " after the station was renamed while the setup could not build (RSA40-C2)");
        }
        finally
        {
            putBack(Preference.INACTIVE_LABELS.key, inactiveWere);

            session.stations().setPointName(at, name);
            session.setPageExcluded(out, false);

            rebuild();
        }
    }

    /** Asks the window which captions to hide, as a setup change does, and waits for its worker's answer to be painted. */
    private static void captionsSettled() throws Exception
    {
        Object captions = MainWindow.part(ui, "captionVisibility");

        Components.run(() -> Reflect.call(captions.getClass(), captions, "refreshCaptionVisibility"));

        AtomicBoolean busy = (AtomicBoolean) Reflect.get(captions.getClass(), captions, "captionVisibilityInFlight");
        AtomicBoolean dirty = (AtomicBoolean) Reflect.get(captions.getClass(), captions, "captionVisibilityDirty");

        Settle.until(() -> !(busy.get() || dirty.get()), 30000);

        assertFalse(busy.get() || dirty.get(), "precondition: the window never finished working out which captions to"
            + " hide");

        Components.drain(2);
    }

    /** What the visible captions of a station say, together. */
    private static String captionText(TileKey station)
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder said = new StringBuilder();

            for (JLabel label : ui.getLayoutStations(station)) if (label.isVisible()) said.append(label.getText()).append(' ');

            return said.toString();
        });
    }

    /** How many caption labels in the station map are on this panel. */
    private static int captionsOf(Container panel)
    {
        Map<Object, Set<JLabel>> stations = MainWindow.part(ui, "layoutStations");

        return Components.onTheEventThread(() -> stations.values().stream().mapToInt(labels -> labelsIn(labels, panel)).sum());
    }

    /** A station of the page shown that its grid draws exactly once, on that page. */
    private static TileKey aStationDrawnOnceOnTheShownPage()
    {
        String shownPage = shownPageName();

        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!shownPage.equals(square.getPage()) || !session.getStore().isStation(square)
                || ui.getLayoutStations(square).isEmpty())
            {
                continue;
            }

            List<TileKey> drawn = session.captions().drawnCaptionsFor(square);

            if (drawn.size() == 1 && shownPage.equals(drawn.get(0).getPage())) return square;
        }

        throw new AssertionError("no station on page " + shownPage + " drawn exactly once");
    }

    /** The name of the page the main window's list has picked. */
    private static String shownPageName()
    {
        return String.valueOf(MainWindow.<JComboBox<?>>part(ui, "LayoutList").getSelectedItem());
    }

    /** Picks this in the window's list of pages or of sizes, and waits until it is drawn. */
    private static void pick(String list, Object item) throws Exception
    {
        Components.select(MainWindow.<JComboBox<?>>part(ui, list), item);

        settle();
    }

    /** What such a list offers besides what it has picked, the last of it; null for nothing. */
    private static Object anotherIn(String list)
    {
        final JComboBox<?> box = MainWindow.part(ui, list);
        Object other = null;

        for (int i = 0; i < box.getItemCount(); i++)
        {
            if (!box.getItemAt(i).equals(box.getSelectedItem())) other = box.getItemAt(i);
        }

        return other;
    }

    /** Page 2, which a link of another page points at, so that leaving it out of autonomy stops the build. */
    private static String pageTwoToLeaveOut()
    {
        for (String page : model.getLayoutList())
        {
            if (page.startsWith("2 - ") && !page.equals(shownPageName())) return page;
        }

        throw new AssertionError("the frozen railway has no page 2 to leave out");
    }

    /** Something to run with a direction set on this piece of plain track. */
    private interface WithADirection
    {
        void run(TileKey track) throws Exception;
    }

    /**
     * Sets a direction on a piece of plain track on the page shown, as an arrow click does, runs `then`, and puts it
     * back.
     */
    private static void setADirectionAndPutItBack(WithADirection then) throws Exception
    {
        String page = shownPageName();

        TileKey track = null;
        RouteId road = null;

        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!page.equals(square.getPage()) || ui.stationCaptions().autonomyCaptions().apply(square) != null) continue;

            Map<RouteId, ?> roads = session.getGraph().getRoutes(square);

            if (roads.size() == 1)
            {
                track = square;
                road = roads.keySet().iterator().next();
                break;
            }
        }

        assertNotNull(track, "precondition: page " + page + " has no plain track to set a direction on");

        Direction was = session.getGraph().getDirection(track, road);

        try
        {
            session.directions().setDirection(track, road, was == Direction.NONE ? Direction.BOTH : Direction.NONE);

            then.run(track);
        }
        finally
        {
            session.directions().setDirection(track, road, was);
        }
    }

    /** Lets a setup change finish on the window: the posted refresh, the grid renderer's job, and the grid it posts. */
    private static void settle() throws Exception
    {
        Settle.theDiagram(ui);
    }

    /**
     * A turn the railway owes at a station renamed since is carried to the station's new name: the turns owed are
     * carried across a rebuild by the name of the Point the train turned at, and after a rename no Point had it.
     *
     * MUTATION: carry the turns owed by the names recorded alone, and this fails.
     */
    @Test
    public void testATurnOwedAtARenamedStationFollowsTheRename() throws Exception
    {
        Layout before = model.getAutoLayout();

        assertNotNull(before, "there is no running layout to record a turn on");

        // A COPY OF A STATION WITH A NAME OF ITS OWN, nobody on it
        Point at = null;
        TileKey square = null;

        for (Point p : before.getPoints())
        {
            if (at != null || !p.isDestination() || p.getCurrentLocomotive() != null) continue;

            TileKey sq = session.getStationIndex().squareOf(p.getName());

            if (sq != null && session.getStore().getPointName(sq) != null)
            {
                at = p;
                square = sq;
            }
        }

        assertNotNull(at, "precondition: his railway has no named station free");

        final TileKey renamedSquare = square;
        final String oldName = session.getStore().getPointName(square);
        final String renamed = "RSA5 turn renamed";

        Map<String, String> owed = before.journeys().takeReversalsOnArrival();

        try
        {
            assertEquals(oweATurnAt(before, at.getName()), at.getName(), "precondition: the drain consumed the turn");

            // THE RENAME, from the diagram's setup menu, and the rebuild it makes
            Components.run(() ->
            {
                session.stations().setPointName(renamedSquare, renamed);

                ui.rebuildRunningLayoutFromSetup(true, null);
            });

            Components.drain(1);

            Layout after = model.getAutoLayout();

            assertNotSame(after, before, "precondition: the rename rebuilt nothing");

            Map<String, String> carried = after.journeys().takeReversalsOnArrival();

            try
            {
                String now = carried.get(PENDING_LOC);

                assertTrue(now != null && now.startsWith(renamed)
                    && renamedSquare.equals(session.getStationIndex().squareOf(now)), "a turn owed at " + at.getName()
                    + " was carried by that name, which the rename gave no Point, so it is never written (RSA5-C2): "
                    + carried);
            }
            finally
            {
                after.journeys().restoreReversalsOnArrival(carried);
            }
        }
        finally
        {
            Components.run(() ->
            {
                session.stations().setPointName(renamedSquare, oldName);

                ui.rebuildRunningLayoutFromSetup(true, null);
            });

            Components.drain(1);

            owesOnly(owed);
        }
    }

    /**
     * The session sees the running railway from the moment the window makes it: the direction refusal asks where the
     * railway's trains stand, so after start-up or any reset a direction set from a plain track square's menu would
     * otherwise be judged against the setup alone.
     *
     * MUTATION: tell the session only from the menus, and this fails.
     */
    @Test
    public void testTheSessionSeesTheRailwayFromTheStart() throws Exception
    {
        AutonomySession made = ui.getAutonomySession();

        assertNotNull(made, "precondition: the window made no session");

        Object supplier = Reflect.get(AutonomySession.class, made, "runningLayout");

        assertTrue(supplier != null && ((Supplier<?>) supplier).get() == model.getAutoLayoutIfLoaded(),
            "the session the window made cannot see the running railway, so a direction refused over a train the run"
            + " left is judged against where the setup last had it (RSA6-A1): " + supplier);
    }
}
