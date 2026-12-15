package regression;

import java.util.Collections;
import java.util.Map;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import static regression.testNoSetupEditDuringARun.showsSomethingRuns;
import support.Components;
import support.Display;
import support.Reflect;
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
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;

    /**
     * A record the drain can never write: `AutonomySession.faceTheWayItCameIn` answers null for a Point that is not
     * there, so it is retried at every idle refresh and never consumed.  One that COULD be written would make the test
     * a race between the rebuild and the next refresh.
     */
    private static final String PENDING_LOC = "D3C5 nobody";

    private static final String PENDING_POINT = "D3C5 no such point";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the rebuild is a method on the window");

        // The frozen copy, never the operator's own railway.  `Scenario.folderFor` cannot spell its way out to
        // `cs2_sample_layout`, and the sandbox is opened BEFORE `init`, which reads the layout preference (OB-111).
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

        model = support.TestStation.simulatedWithWindowInDebug();
        model.setNetworkCommState(false);

        ui = (TrainControlUI) model.getGUI();

        assertNotNull(ui, "there is no window, so the rebuild this class is about cannot be reached");

        // `init` posts `display()` to the event thread without waiting for it.
        Components.drain(1);
        Components.drain(1);

        session = ui.getAutonomySession();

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
    public static void tearDownClass()
    {
        try
        {
            if (model != null && model.hasAutoLayout()) model.getAutoLayout().stopLocomotives();
        }
        finally
        {
            if (sandbox != null) sandbox.close();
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
            before.journeys().restoreReversalsOnArrival(
                Collections.singletonMap(PENDING_LOC, PENDING_POINT));

            // The precondition, measured: the drain declines this one and puts it back; if it could be written the
            // final assertion would be a race.
            ui.diagramLocGestures().reconcileFacingWhenIdle();

            Components.drain(1);

            Map<String, String> stillOwed = before.journeys().takeReversalsOnArrival();

            assertEquals(stillOwed.get(PENDING_LOC), PENDING_POINT,
                "the drain consumed a turn it cannot possibly have written, so the record this test"
                + " is about is not the one being carried and nothing below means anything");

            before.journeys().restoreReversalsOnArrival(stillOwed);

            // THE REBUILD: the same call every setup gesture on the diagram's right-click menu makes.
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());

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
            if (model.hasAutoLayout())
            {
                Layout now = model.getAutoLayout();

                // The seeded record goes, whatever happened above; the railway's own goes back.
                now.journeys().takeReversalsOnArrival();

                now.journeys().restoreReversalsOnArrival(owed);
            }
        }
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

        javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());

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

        java.awt.Component before = shownDiagram();

        assertNotNull(before, "precondition: the window shows no track diagram");

        String page = String.valueOf(((javax.swing.JComboBox<?>) windowField("LayoutList")).getSelectedItem());

        // A DIRECTION ON A PIECE OF TRACK ON THE PAGE SHOWN, as an arrow click sets one, and put back
        org.traincontrol.automationui.TileGraph.TileKey track = null;
        org.traincontrol.automationui.TileGraph.RouteId road = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!page.equals(square.getPage()) || ui.stationCaptions().autonomyCaptionAt(square) != null) continue;

            java.util.Map<org.traincontrol.automationui.TileGraph.RouteId, ?> roads = session.getGraph().getRoutes(square);

            if (roads.size() == 1)
            {
                track = square;
                road = roads.keySet().iterator().next();
                break;
            }
        }

        assertNotNull(track, "precondition: page " + page + " has no plain track to set a direction on");

        org.traincontrol.automationui.TileGraph.Direction was = session.getGraph().getDirection(track, road);

        try
        {
            session.directions().setDirection(track, road, was == org.traincontrol.automationui.TileGraph.Direction.NONE
                ? org.traincontrol.automationui.TileGraph.Direction.BOTH : org.traincontrol.automationui.TileGraph.Direction.NONE);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();

            org.testng.Assert.assertSame(shownDiagram(), before, "a direction set on " + track + " rebuilt the whole track diagram, though"
                + " no caption changed (MT-670)");
        }
        finally
        {
            session.directions().setDirection(track, road, was);
        }

        // A STATION RENAMED: its caption's name changes, which a built grid cannot be told
        org.traincontrol.automationui.TileGraph.TileKey station = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            org.traincontrol.automationui.TileGraph.TileKey captioned = page.equals(square.getPage()) ? ui.stationCaptions().autonomyCaptionAt(square) : null;

            if (captioned != null && session.getStore().getPointName(captioned) != null)
            {
                station = captioned;
                break;
            }
        }

        assertNotNull(station, "precondition: page " + page + " has no named station");

        String name = session.getStore().getPointName(station);

        try
        {
            session.stations().setPointName(station, name + " MT670");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();

            assertNotSame(shownDiagram(), before, "a station renamed did not rebuild the track diagram, so its caption"
                + " cannot carry the new name (MT-670)");
        }
        finally
        {
            session.stations().setPointName(station, name);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();
        }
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
        java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        String restrictionsWere = prefs.get(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, null);
        String allowedWere = prefs.get(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, null);

        java.lang.reflect.Field flag = Reflect.field(Layout.class, "running");

        final javax.swing.JButton graceful = (javax.swing.JButton) windowField("gracefulStop");

        final java.util.concurrent.atomic.AtomicInteger hands =
            (java.util.concurrent.atomic.AtomicInteger) windowField("handSendsUnderWay");

        final boolean gracefulWas = graceful.isEnabled();

        boolean handSent = false;

        Layout railway = model.getAutoLayout();

        try
        {
            // WHAT THE DIAGRAM DRAWS WITH BOTH KINDS OF ARROW TURNED OFF, which is what hidden means
            prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, false);
            prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, false);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.refreshStaticAutonomyLayer());

            settle();

            int none = arrowPixels();

            // BOTH ASKED FOR, so every square in use draws one
            prefs.putBoolean(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, true);
            prefs.putBoolean(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, true);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.refreshStaticAutonomyLayer());

            theSpinnersRefresh();

            assertFalse(showsSomethingRuns(ui), "precondition: the spinner turns with nothing running");

            assertTrue(arrowPixels() > none, "precondition: the track diagram draws no arrows with the railway at rest");

            // THE RUN STARTS
            flag.setBoolean(railway, true);

            theSpinnersRefresh();

            assertTrue(showsSomethingRuns(ui), "precondition: the spinner does not turn with autonomy running");

            assertEquals(arrowPixels(), none, "the track diagram still draws arrows while autonomy runs");

            // GRACEFUL STOP: the run is over, and the trains coast down, the spinner turning
            flag.setBoolean(railway, false);

            javax.swing.SwingUtilities.invokeAndWait(() -> graceful.setEnabled(true));

            theSpinnersRefresh();

            assertTrue(showsSomethingRuns(ui), "precondition: the spinner stops for a Graceful Stop's coast-down");

            assertEquals(arrowPixels(), none, "the arrows came back as Graceful Stop was pressed, while the trains still"
                + " coasted down and the spinner turned (MT-686)");

            // AND THE LAST TRAIN STOPS
            javax.swing.SwingUtilities.invokeAndWait(() -> graceful.setEnabled(false));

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
            flag.setBoolean(railway, false);

            if (handSent) hands.decrementAndGet();

            javax.swing.SwingUtilities.invokeAndWait(() -> graceful.setEnabled(gracefulWas));

            if (restrictionsWere == null) prefs.remove(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key);
            else prefs.put(org.traincontrol.util.Preference.RESTRICTION_ARROWS.key, restrictionsWere);

            if (allowedWere == null) prefs.remove(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key);
            else prefs.put(org.traincontrol.util.Preference.ALLOWED_DIRECTIONS.key, allowedWere);

            theSpinnersRefresh();

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.refreshStaticAutonomyLayer());

            settle();
        }
    }

    /** The refresh that turns the spinner on Start or stops it, as the window makes it where what runs changes. */
    private static void theSpinnersRefresh() throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() -> ((AutonomyLifecycle.Main) ui).refreshWhatWaitsForTheTrains());

        settle();
    }

    /** How many red or green pixels the track diagram's marks paint over every square it marks, each on black. */
    private static int arrowPixels() throws Exception
    {
        java.lang.reflect.Field last =
            Reflect.field(org.traincontrol.gui.layout.DiagramTileRegistry.class, "lastAnnotated");

        final java.util.Map<?, ?> marks = new java.util.HashMap<>((java.util.Map<?, ?>) last.get(ui.getDiagramTileRegistry()));

        int count = 0;

        for (Object mark : marks.values())
        {
            if (!(mark instanceof org.traincontrol.automationui.TileAnnotation)) continue;

            java.awt.image.BufferedImage shot = new java.awt.image.BufferedImage(30, 30,
                java.awt.image.BufferedImage.TYPE_INT_RGB);

            java.awt.Graphics2D g = shot.createGraphics();

            try
            {
                g.setColor(java.awt.Color.BLACK);
                g.fillRect(0, 0, 30, 30);

                ((org.traincontrol.automationui.TileAnnotation) mark).paint(g, 30, 30, false);
            }
            finally
            {
                g.dispose();
            }

            for (int x = 0; x < 30; x++)
            {
                for (int y = 0; y < 30; y++)
                {
                    java.awt.Color c = new java.awt.Color(shot.getRGB(x, y));

                    boolean green = c.getGreen() > 150 && c.getRed() < 120 && c.getBlue() < 140;
                    boolean red = c.getRed() > 150 && c.getGreen() < 80 && c.getBlue() < 80;

                    if (green || red) count++;
                }
            }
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

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        final Object first = pages.getSelectedItem();

        Object other = null;

        for (int i = 0; i < pages.getItemCount(); i++)
        {
            if (!pages.getItemAt(i).equals(first)) other = pages.getItemAt(i);
        }

        if (other == null) throw new AssertionError("the frozen railway has one page, so no other page can be cached");

        final Object second = other;

        try
        {
            // THE OTHER PAGE DRAWN, AND THIS ONE BROUGHT BACK, so both are in the page cache
            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(second));
            settle();
            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(first));
            settle();

            @SuppressWarnings("unchecked")
            java.util.Map<String, javax.swing.JPanel> cache = (java.util.Map<String, javax.swing.JPanel>) windowField(
                "layoutCache");

            assertTrue(cache.size() >= 2, "precondition: the page cache does not hold both pages: " + cache.keySet());

            java.awt.Component before = shownDiagram();

            final int captionsBefore = captionsOf(before);

            assertTrue(captionsBefore > 0, "precondition: the page shown has no captions in the station map");

            // AN EDIT THAT KEEPS THE DIAGRAM ON SCREEN
            setADirectionAndPutItBack(() ->
            {
                javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                    new java.util.LinkedHashSet<String>()));

                settle();

                org.testng.Assert.assertSame(shownDiagram(), before, "precondition: the edit did not keep the diagram on screen");

                @SuppressWarnings("unchecked")
                java.util.Map<String, javax.swing.JPanel> after = (java.util.Map<String, javax.swing.JPanel>)
                    windowField("layoutCache");

                for (javax.swing.JPanel kept : after.values())
                {
                    org.testng.Assert.assertSame(kept, before, "an edit that kept the diagram on screen kept another page in the page"
                        + " cache, which comes back as it was drawn before the edit (RSA38-B1): " + after.keySet());
                }

                // AND THE PAGE SHOWN KEEPS ITS CAPTIONS: forgotten with the rest, no update would reach them
                assertEquals(captionsOf(before), captionsBefore, "an edit that kept the diagram on screen let go of its"
                    + " captions, which nothing then writes (RSA39-C2)");
            });
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(first));

            settle();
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

        java.lang.ref.WeakReference<org.traincontrol.gui.layout.LayoutGrid> old =
            new java.lang.ref.WeakReference<>(org.traincontrol.gui.layout.LayoutGrid.of(shownDiagram()));

        assertNotNull(old.get(), "precondition: the window's diagram is no grid's");

        // A STATION RENAMED AND PUT BACK: two rebuilds, the grid replaced
        org.traincontrol.automationui.TileGraph.TileKey station = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            org.traincontrol.automationui.TileGraph.TileKey captioned = ui.stationCaptions().autonomyCaptionAt(square);

            if (captioned != null && session.getStore().getPointName(captioned) != null)
            {
                station = captioned;
                break;
            }
        }

        assertNotNull(station, "precondition: the frozen railway has no named station");

        String name = session.getStore().getPointName(station);

        try
        {
            session.stations().setPointName(station, name + " C3");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();
        }
        finally
        {
            session.stations().setPointName(station, name);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();
        }

        assertNotSame(org.traincontrol.gui.layout.LayoutGrid.of(shownDiagram()), old.get(), "precondition: the rename did not"
            + " replace the grid");

        // Up to 10 s for the collector under a laned battery's load; a grid still held never clears, so the wait cannot
        // pass a leak.
        for (int i = 0; i < 100 && old.get() != null; i++)
        {
            System.gc();

            Thread.sleep(100);
        }

        org.testng.Assert.assertNull(old.get(), "a grid the window replaced is still held, as every one it builds would be (RSA38-C3)");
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
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.repaintLayout());

        settle();

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> sizes = (javax.swing.JComboBox<Object>) windowField("SizeList");

        final Object page = pages.getSelectedItem();
        final Object size = sizes.getSelectedItem();

        Object otherPage = null;
        Object otherSize = null;

        for (int i = 0; i < pages.getItemCount(); i++) if (!pages.getItemAt(i).equals(page)) otherPage = pages.getItemAt(i);
        for (int i = 0; i < sizes.getItemCount(); i++) if (!sizes.getItemAt(i).equals(size)) otherSize = sizes.getItemAt(i);

        if (otherPage == null || otherSize == null) throw new AssertionError("the window has one page or one size");

        final Object away = otherPage;
        final Object bigger = otherSize;

        try
        {
            // ANOTHER PAGE, THE OTHER SIZE, THIS PAGE AT IT, AND THIS SIZE AGAIN - this page's panel from the cache
            for (Runnable step : java.util.Arrays.<Runnable>asList(() -> pages.setSelectedItem(away),
                () -> sizes.setSelectedItem(bigger), () -> pages.setSelectedItem(page), () -> sizes.setSelectedItem(size)))
            {
                javax.swing.SwingUtilities.invokeAndWait(step);

                settle();
            }

            java.awt.Component shown = shownDiagram();

            org.traincontrol.gui.layout.LayoutGrid grid = org.traincontrol.gui.layout.LayoutGrid.of(shown);

            assertNotNull(grid, "precondition: the page shown is no grid's");

            assertTrue(grid.tilesAreStillRegistered(), "a page brought back from the page cache has tiles nobody tells"
                + " anything - its switches, sensors, trains' lines and arrows frozen (RSA39)");

            assertTrue(captionsOf(shown) > 0, "a page brought back from the page cache has no captions in the station map -"
                + " frozen (RSA39)");
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                sizes.setSelectedItem(size);
                pages.setSelectedItem(page);
            });

            settle();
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

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        final Object page = pages.getSelectedItem();

        Object out = null;

        for (int i = 0; i < pages.getItemCount(); i++)
        {
            if (String.valueOf(pages.getItemAt(i)).startsWith("2 - ")) out = pages.getItemAt(i);
        }

        if (out == null || out.equals(page)) throw new AssertionError("the frozen railway has no page 2 to leave out");

        final Object leftOut = out;

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(leftOut));
            settle();
            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(page));
            settle();

            @SuppressWarnings("unchecked")
            java.util.Map<String, javax.swing.JPanel> cache = (java.util.Map<String, javax.swing.JPanel>) windowField(
                "layoutCache");

            assertTrue(cache.keySet().stream().anyMatch(k -> k.startsWith(leftOut + " ")), "precondition: page "
                + leftOut + " is not in the page cache: " + cache.keySet());

            Layout railway = model.getAutoLayout();

            session.setPageExcluded(String.valueOf(leftOut), true);

            // The build refuses, for the page left out: a link pointing at it is the blocking problem the load door
            // refuses on.  Without this a harmless page left out takes the unchanged-railway branch and the claim meets
            // no refusal
            assertTrue(refusedForALinkToAPageLeftOut(), "precondition: leaving page " + leftOut + " out does not leave the"
                + " setup unable to build, so there is no refused build for this claim to be about (RSA39-C3)");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();

            if (model.getAutoLayout() != railway)
            {
                throw new AssertionError("leaving " + leftOut + " out did not stop the build here, so the door the build"
                    + " refuses is not reached");
            }

            @SuppressWarnings("unchecked")
            java.util.Map<String, javax.swing.JPanel> after = (java.util.Map<String, javax.swing.JPanel>) windowField(
                "layoutCache");

            assertFalse(after.keySet().stream().anyMatch(k -> k.startsWith(leftOut + " ")), "a page left out in an edit the"
                + " build refused is still in the page cache, and comes back with the captions it had (RSA39-C3): "
                + after.keySet());
        }
        finally
        {
            session.setPageExcluded(String.valueOf(leftOut), false);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            javax.swing.SwingUtilities.invokeAndWait(() -> pages.setSelectedItem(page));

            settle();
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
        final org.traincontrol.automationui.TileGraph.TileKey station =
            new org.traincontrol.automationui.TileGraph.TileKey("RSA40-C1", 1, 1);

        final javax.swing.JPanel owner = new javax.swing.JPanel();

        final javax.swing.JLabel first = new javax.swing.JLabel();
        final javax.swing.JLabel second = new javax.swing.JLabel();
        final javax.swing.JLabel later = new javax.swing.JLabel();

        Object build = new Object();

        first.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_BUILD, build);
        second.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_BUILD, build);
        later.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_BUILD, new Object());

        try
        {
            // ONE BUILD'S TWO CAPTIONS OF THE STATION, neither on screen yet
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                ui.addLayoutStation(station, first, owner);
                ui.addLayoutStation(station, second, owner);
            });

            assertEquals(new java.util.HashSet<>(ui.getLayoutStations(station)), new java.util.HashSet<>(
                java.util.Arrays.asList(first, second)), "a build let go of its own caption of a station captioned twice,"
                + " which is then never written (RSA40-C1)");

            // AND THE NEXT BUILD'S, which takes their place
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.addLayoutStation(station, later, owner));

            assertEquals(new java.util.HashSet<>(ui.getLayoutStations(station)), new java.util.HashSet<>(
                java.util.Arrays.asList(later)), "a later build's caption did not take the earlier build's place");
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.forgetLayoutStations(
                java.util.Arrays.asList(first, second, later), null));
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
        final org.traincontrol.automationui.TileGraph.TileKey station = aCaptionedStationOnTheShownPage();

        final javax.swing.JPanel owner = new javax.swing.JPanel();

        final org.traincontrol.gui.layout.StationCaption onPageA = new org.traincontrol.gui.layout.StationCaption();
        final org.traincontrol.gui.layout.StationCaption onPageB = new org.traincontrol.gui.layout.StationCaption();

        onPageA.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_BUILD, new Object());
        onPageB.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_BUILD, new Object());
        onPageA.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_PAGE, "OB-341 page A");
        onPageB.putClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_PAGE, "OB-341 page B");

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                ui.addLayoutStation(station, onPageA, owner);
                ui.addLayoutStation(station, onPageB, owner);
            });

            assertTrue(ui.getLayoutStations(station).contains(onPageA), "page B's caption let go of page A's, which is"
                + " detached in the page cache and alive: back on page A it would be written never again");

            assertTrue(ui.getLayoutStations(station).contains(onPageB), "page B's caption is not registered");

            // THE WINDOW WRITES ITS CAPTIONS
            ui.updateVisiblePoints();

            Components.drain(1);
            Components.drain(1);

            String shown = null;

            for (javax.swing.JLabel real : ui.getLayoutStations(station))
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
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.forgetLayoutStations(
                java.util.Arrays.asList(onPageA, onPageB), null));
        }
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
        org.traincontrol.automationui.TileGraph.TileKey station = aCaptionedStationOnTheShownPage();

        for (javax.swing.JLabel real : ui.getLayoutStations(station))
        {
            assertEquals(real.getClientProperty(org.traincontrol.gui.layout.LayoutGrid.LAYOUT_STATION_PAGE), station.getPage(),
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

        final org.traincontrol.automationui.TileGraph.TileKey[] drawnOnce = aStationDrawnOnceOnTheShownPage();

        final org.traincontrol.automationui.TileGraph.TileKey station = drawnOnce[0];
        final org.traincontrol.automationui.TileGraph.TileKey square = drawnOnce[1];

        final org.traincontrol.gui.layout.LayoutPopupWindow popup = openAMediumPopUp();

        try
        {
            Components.drain(1);
            Components.drain(1);

            assertTrue(labelsInPopup(station, popup) > 0, "precondition: the pop-up draws no caption of " + station);

            // TAKEN OFF through the editor's door, and the window told as the editor tells it
            session.captions().setCaption(square, null);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.autonomySetupChanged());

            for (int i = 0; i < 20; i++) Components.drain(1);

            assertEquals(labelsInPopup(station, popup), 0, "the pop-up still holds a caption of " + station + " that was taken"
                + " off the setup, and goes on writing the station into it");
        }
        finally
        {
            session.captions().setCaption(square, station);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.autonomySetupChanged());

            javax.swing.SwingUtilities.invokeAndWait(popup::dispose);

            Components.drain(1);
        }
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

        final org.traincontrol.automationui.TileGraph.TileKey[] drawnOnce = aStationDrawnOnceOnTheShownPage();

        final org.traincontrol.automationui.TileGraph.TileKey station = drawnOnce[0];
        final org.traincontrol.automationui.TileGraph.TileKey square = drawnOnce[1];

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        // REMEMBER WINDOW LOCATION, the operator's own choice put back below: off while it opens, or it would open at the
        // size another class of a battery's lane left for the page's name, not at its page's; then on
        final java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        final String rememberWas = prefs.get(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, null);

        prefs.putBoolean(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, false);

        org.traincontrol.gui.layout.LayoutPopupWindow popup = null;
        String kept = null;

        try
        {
            popup = openAMediumPopUp();

            final org.traincontrol.gui.layout.LayoutPopupWindow window = popup;

            kept = "LayoutPopupUI_" + window.getLayoutTitle() + "_" + window.getLayoutSize();

            for (String suffix : new String[] {"_x", "_y", "_width", "_height", "_state"}) prefs.remove(kept + suffix);

            Components.drain(1);
            Components.drain(1);

            prefs.putBoolean(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, true);

            final java.awt.Dimension[] natural = new java.awt.Dimension[1];
            final java.awt.Dimension[] sized = new java.awt.Dimension[1];
            final java.awt.Point[] placed = new java.awt.Point[1];

            // THE OPERATOR SIZES IT AND MOVES IT
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                natural[0] = window.getSize();

                window.setSize(Math.max(300, natural[0].width - 160), Math.max(250, natural[0].height - 120));
                window.setLocation(window.getX() + 37, window.getY() + 23);
            });

            for (int i = 0; i < 10; i++) Components.drain(1);

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                sized[0] = window.getSize();
                placed[0] = window.getLocation();
            });

            assertTrue(sized[0].width < natural[0].width && sized[0].height < natural[0].height,
                "precondition: the pop-up was not made smaller: " + natural[0] + " then " + sized[0]);

            final String keptName = kept;

            Components.waitFor(() -> prefs.getInt(keptName + "_width", -1) == sized[0].width, 5000);

            final StringBuilder rememberedNow = new StringBuilder();

            for (String suffix : new String[] {"_x", "_y", "_width", "_height", "_state"})
                rememberedNow.append(' ').append(suffix).append('=').append(prefs.getInt(keptName + suffix, -1));

            assertEquals(prefs.getInt(kept + "_width", -1), sized[0].width,
                "precondition: the size the operator chose is not what is remembered for the window (visible "
                + window.isVisible() + ", remembers locations "
                + org.traincontrol.gui.widgets.PositionAwareJFrame.remembersWindowLocations() + ", key " + kept + ", kept"
                + rememberedNow + ", popups saved " + savedPopUps(prefs) + ", window " + window.getTitle() + " "
                + window.getBounds() + ")");

            // A CAPTION OF ITS PAGE TAKEN OFF, the window told as the editor tells it
            session.captions().setCaption(square, null);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.autonomySetupChanged());

            for (int i = 0; i < 20; i++) Components.drain(1);

            Components.waitFor(() ->
            {
                try
                {
                    return labelsInPopup(station, window) == 0;
                }
                catch (Exception e)
                {
                    return false;
                }
            }, 5000);

            for (int i = 0; i < 5; i++) Components.drain(1);

            // IT WAS REDRAWN, or what follows would pass for a window nothing touched
            assertEquals(labelsInPopup(station, window), 0, "precondition: the pop-up was not redrawn, so nothing here was"
                + " asked");

            final java.awt.Dimension[] after = new java.awt.Dimension[1];
            final java.awt.Point[] stands = new java.awt.Point[1];

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                after[0] = window.getSize();
                stands[0] = window.getLocation();
            });

            assertEquals(after[0], sized[0], "the pop-up the operator sized went back to " + after[0] + " when a caption of"
                + " its page changed");

            assertEquals(stands[0], placed[0], "the pop-up the operator moved went to " + stands[0] + " when a caption of"
                + " its page changed");

            assertEquals(prefs.getInt(kept + "_width", -1), sized[0].width, "the width remembered for the window was written"
                + " over with the natural size");

            assertEquals(prefs.getInt(kept + "_height", -1), sized[0].height, "the height remembered for the window was written"
                + " over with the natural size");

            // AN EXPLICIT PAGE CHANGE STILL SIZES IT, as it did: the page is drawn and the window fits it
            final int shown = pages.getSelectedIndex();

            window.goToLayoutPage(shown);

            for (int i = 0; i < 20; i++) Components.drain(1);

            // The resize can follow the pumps on a busy machine: waited for, and judged below either way
            support.Components.waitFor(() -> natural[0].equals(support.Components.onTheEventThread(window::getSize)), 5000);

            javax.swing.SwingUtilities.invokeAndWait(() -> after[0] = window.getSize());

            assertEquals(after[0], natural[0], "a page change no longer sizes the pop-up to its page");
        }
        finally
        {
            session.captions().setCaption(square, station);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.autonomySetupChanged());

            if (popup != null)
            {
                final org.traincontrol.gui.layout.LayoutPopupWindow closing = popup;

                javax.swing.SwingUtilities.invokeAndWait(closing::dispose);
            }

            if (kept != null)
            {
                for (String suffix : new String[] {"_x", "_y", "_width", "_height", "_state"}) prefs.remove(kept + suffix);
            }

            if (rememberWas == null) prefs.remove(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION);
            else prefs.put(org.traincontrol.gui.widgets.PositionAwareJFrame.REMEMBER_WINDOW_LOCATION, rememberWas);

            Components.drain(1);
        }
    }

    /** How many of the station's registered caption labels sit inside this pop-up. */
    private static int labelsInPopup(final org.traincontrol.automationui.TileGraph.TileKey station,
        final org.traincontrol.gui.layout.LayoutPopupWindow popup) throws Exception
    {
        final int[] count = new int[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (javax.swing.JLabel label : ui.getLayoutStations(station))
            {
                if (javax.swing.SwingUtilities.isDescendingFrom(label, popup)) count[0]++;
            }
        });

        return count[0];
    }

    /** The pop-up size keys now in the preferences, for a failure message. */
    private static String savedPopUps(java.util.prefs.Preferences prefs)
    {
        try
        {
            StringBuilder keys = new StringBuilder();

            for (String key : prefs.keys()) if (key.startsWith("LayoutPopupUI") && key.endsWith("_width")) keys.append(key).append(' ');

            return keys.toString();
        }
        catch (java.util.prefs.BackingStoreException e)
        {
            return e.toString();
        }
    }

    /** The Medium button's pop-up of the page shown, once it is up. */
    private static org.traincontrol.gui.layout.LayoutPopupWindow openAMediumPopUp() throws Exception
    {
        final javax.swing.JButton medium = (javax.swing.JButton) Reflect.get(TrainControlUI.class, ui, "mediumButton");

        java.util.Set<java.awt.Window> before = new java.util.HashSet<>(java.util.Arrays.asList(java.awt.Window.getWindows()));

        javax.swing.SwingUtilities.invokeAndWait(medium::doClick);

        for (long end = System.currentTimeMillis() + 15000; System.currentTimeMillis() < end; )
        {
            Thread.sleep(100);

            for (java.awt.Window w : java.awt.Window.getWindows())
            {
                if (w instanceof org.traincontrol.gui.layout.LayoutPopupWindow && w.isDisplayable() && !before.contains(w))
                {
                    javax.swing.SwingUtilities.invokeAndWait(() -> { });

                    Thread.sleep(1500);

                    return (org.traincontrol.gui.layout.LayoutPopupWindow) w;
                }
            }
        }

        org.testng.Assert.fail("the Medium button opened no pop-up window");

        return null;
    }

    /** Whether the setup's graph blocks the build because a link points at a page left out of autonomy. */
    private static boolean refusedForALinkToAPageLeftOut()
    {
        for (org.traincontrol.automationui.TileGraph.Problem problem : session.getGraph().getProblems())
        {
            if (problem.isBlocking()
                && org.traincontrol.automationui.TileGraph.ERROR_PORTAL_EXCLUDED.equals(problem.getMessageKey()))
            {
                return true;
            }
        }

        return false;
    }

    /** A station on the page shown that the window draws a caption for. */
    private static org.traincontrol.automationui.TileGraph.TileKey aCaptionedStationOnTheShownPage() throws Exception
    {
        settle();

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        String shownPage = String.valueOf(pages.getSelectedItem());

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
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

        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        String shownPage = String.valueOf(pages.getSelectedItem());

        Object out = null;

        for (int i = 0; i < pages.getItemCount(); i++)
        {
            if (String.valueOf(pages.getItemAt(i)).startsWith("2 - ")) out = pages.getItemAt(i);
        }

        if (out == null || String.valueOf(out).equals(shownPage)) throw new AssertionError("no page 2 to leave out");

        // A STATION ON THE PAGE SHOWN WITH A TRAIN STANDING AT IT
        org.traincontrol.automationui.TileGraph.TileKey station = null;
        String train = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!shownPage.equals(square.getPage()) || ui.getLayoutStations(square).isEmpty()) continue;

            java.util.List<org.traincontrol.automation.Point> standing = ui.stationCaptions().getAutonomyOccupantsForTile(square);

            if (!standing.isEmpty() && session.getStore().getPointName(square) != null)
            {
                station = square;
                train = standing.get(0).getCurrentLocomotive().getName();
                break;
            }
        }

        if (station == null) throw new AssertionError("no train stands at a captioned station on page " + shownPage);

        final org.traincontrol.automationui.TileGraph.TileKey at = station;

        // Inactive captions hidden, so the half that hides a station autonomy cannot choose is asked too; the setting
        // is the operator's, put back below
        final java.util.prefs.Preferences prefs = TrainControlUI.getPrefs();

        final String inactiveWere = prefs.get(org.traincontrol.util.Preference.INACTIVE_LABELS.key, null);

        prefs.putBoolean(org.traincontrol.util.Preference.INACTIVE_LABELS.key, false);

        captionsSettled();

        // WHAT IT SAYS WITH THE TRAIN STANDING THERE - the train's name, shortened as a caption shortens it, and its arrow
        final String said = captionText(at);

        assertFalse(said.trim().isEmpty(), "precondition: the caption at " + at + " says nothing of " + train);

        String name = session.getStore().getPointName(at);

        Layout railway = model.getAutoLayout();

        try
        {
            // THE SETUP UNABLE TO BUILD, and the station renamed through the editor's door
            session.setPageExcluded(String.valueOf(out), true);
            session.stations().setPointName(at, name + " C2");

            // THE BUILD REFUSES, as in testARefusedRebuildStillTellsTheDiagram
            assertTrue(refusedForALinkToAPageLeftOut(), "precondition: leaving page " + out + " out does not leave the"
                + " setup unable to build, so there is no refused build for this claim to be about (RSA40-C2)");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();

            if (model.getAutoLayout() != railway) throw new AssertionError("leaving " + out + " out did not stop the build");

            captionsSettled();

            assertEquals(captionText(at), said, "the caption at " + at + " no longer shows " + train + " standing there"
                + " after the station was renamed while the setup could not build (RSA40-C2)");
        }
        finally
        {
            if (inactiveWere == null) prefs.remove(org.traincontrol.util.Preference.INACTIVE_LABELS.key);
            else prefs.put(org.traincontrol.util.Preference.INACTIVE_LABELS.key, inactiveWere);

            session.stations().setPointName(at, name);
            session.setPageExcluded(String.valueOf(out), false);

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup(true,
                new java.util.LinkedHashSet<String>()));

            settle();
        }
    }

    /** Asks the window which captions to hide, as a setup change does, and waits for its worker's answer to be painted. */
    private static void captionsSettled() throws Exception
    {
        Object captions = Reflect.get(TrainControlUI.class, ui, "captionVisibility");
        java.lang.reflect.Method ask = Reflect.method(captions.getClass(), "refreshCaptionVisibility");

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ask.invoke(captions);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        java.util.concurrent.atomic.AtomicBoolean busy =
            (java.util.concurrent.atomic.AtomicBoolean) Reflect.get(captions.getClass(), captions, "captionVisibilityInFlight");
        java.util.concurrent.atomic.AtomicBoolean dirty =
            (java.util.concurrent.atomic.AtomicBoolean) Reflect.get(captions.getClass(), captions, "captionVisibilityDirty");

        Settle.until(() -> !(busy.get() || dirty.get()), 30000);

        assertFalse(busy.get() || dirty.get(), "precondition: the window never finished working out which captions to"
            + " hide");

        Components.drain(1);
        Components.drain(1);
    }

    /** What the visible captions of a station say, together. */
    private static String captionText(org.traincontrol.automationui.TileGraph.TileKey station) throws Exception
    {
        final StringBuilder said = new StringBuilder();

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (javax.swing.JLabel label : ui.getLayoutStations(station))
            {
                if (label.isVisible()) said.append(label.getText()).append(' ');
            }
        });

        return said.toString();
    }

    /** How many caption labels in the station map are on this panel. */
    @SuppressWarnings("unchecked")
    private static int captionsOf(java.awt.Component panel) throws Exception
    {
        java.util.Map<Object, java.util.Set<javax.swing.JLabel>> stations =
            (java.util.Map<Object, java.util.Set<javax.swing.JLabel>>) windowField("layoutStations");

        final int[] count = new int[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (java.util.Set<javax.swing.JLabel> labels : stations.values())
            {
                for (javax.swing.JLabel label : labels)
                {
                    if (panel instanceof java.awt.Container
                        && javax.swing.SwingUtilities.isDescendingFrom(label, (java.awt.Container) panel)) count[0]++;
                }
            }
        });

        return count[0];
    }

    /** A station of the page shown that its grid draws exactly once, and the square that caption is drawn on. */
    private static org.traincontrol.automationui.TileGraph.TileKey[] aStationDrawnOnceOnTheShownPage() throws Exception
    {
        @SuppressWarnings("unchecked")
        final javax.swing.JComboBox<Object> pages = (javax.swing.JComboBox<Object>) windowField("LayoutList");

        String shownPage = String.valueOf(pages.getSelectedItem());

        org.traincontrol.automationui.TileGraph.TileKey drawnAt = null;
        org.traincontrol.automationui.TileGraph.TileKey found = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!shownPage.equals(square.getPage()) || !session.getStore().isStation(square)
                || ui.getLayoutStations(square).isEmpty())
            {
                continue;
            }

            java.util.List<org.traincontrol.automationui.TileGraph.TileKey> drawn = session.captions().drawnCaptionsFor(square);

            if (drawn.size() == 1 && shownPage.equals(drawn.get(0).getPage()))
            {
                found = square;
                drawnAt = drawn.get(0);
                break;
            }
        }

        if (found == null) throw new AssertionError("no station on page " + shownPage + " drawn exactly once");

        return new org.traincontrol.automationui.TileGraph.TileKey[] {found, drawnAt};
    }

    /** Something to run with a direction set on plain track of the page shown, put back however it ends. */
    private interface WithADirection
    {
        void run() throws Exception;
    }

    /**
     * Sets a direction on a piece of plain track on the page shown, as an arrow click does, runs `then`, and puts it
     * back.
     */
    private static void setADirectionAndPutItBack(WithADirection then) throws Exception
    {
        String page = String.valueOf(((javax.swing.JComboBox<?>) windowField("LayoutList")).getSelectedItem());

        org.traincontrol.automationui.TileGraph.TileKey track = null;
        org.traincontrol.automationui.TileGraph.RouteId road = null;

        for (org.traincontrol.automationui.TileGraph.TileKey square : session.getGraph().getTiles().keySet())
        {
            if (!page.equals(square.getPage()) || ui.stationCaptions().autonomyCaptionAt(square) != null) continue;

            java.util.Map<org.traincontrol.automationui.TileGraph.RouteId, ?> roads = session.getGraph().getRoutes(square);

            if (roads.size() == 1)
            {
                track = square;
                road = roads.keySet().iterator().next();
                break;
            }
        }

        assertNotNull(track, "precondition: page " + page + " has no plain track to set a direction on");

        org.traincontrol.automationui.TileGraph.Direction was = session.getGraph().getDirection(track, road);

        try
        {
            session.directions().setDirection(track, road, was == org.traincontrol.automationui.TileGraph.Direction.NONE
                ? org.traincontrol.automationui.TileGraph.Direction.BOTH : org.traincontrol.automationui.TileGraph.Direction.NONE);

            then.run();
        }
        finally
        {
            session.directions().setDirection(track, road, was);
        }
    }

    /** The panel the track diagram shows, or null. */
    private static java.awt.Component shownDiagram() throws Exception
    {
        javax.swing.JPanel inner = (javax.swing.JPanel) windowField("InnerLayoutPanel");

        final java.awt.Component[] shown = new java.awt.Component[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> shown[0] = inner.getComponentCount() == 1 ? inner.getComponent(0)
            : null);

        return shown[0];
    }

    /** One of the window's own fields. */
    private static Object windowField(String name) throws Exception
    {
        return Reflect.get(TrainControlUI.class, ui, name);
    }

    /** Lets a setup change finish on the window: the posted refresh, the grid renderer's job, and the grid it posts. */
    private static void settle() throws Exception
    {
        java.util.concurrent.ExecutorService renderer =
            (java.util.concurrent.ExecutorService) windowField("LayoutGridRenderer");

        for (int round = 0; round < 3; round++)
        {
            Components.drain(1);
            Components.drain(1);

            renderer.submit(() -> { }).get(30, java.util.concurrent.TimeUnit.SECONDS);

            Components.drain(1);
            Components.drain(1);
        }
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
        org.traincontrol.automation.Point at = null;
        org.traincontrol.automationui.TileGraph.TileKey square = null;

        for (org.traincontrol.automation.Point p : before.getPoints())
        {
            if (at != null || !p.isDestination() || p.getCurrentLocomotive() != null) continue;

            org.traincontrol.automationui.TileGraph.TileKey sq = session.getStationIndex().squareOf(p.getName());

            if (sq != null && session.getStore().getPointName(sq) != null)
            {
                at = p;
                square = sq;
            }
        }

        assertNotNull(at, "precondition: his railway has no named station free");

        final org.traincontrol.automationui.TileGraph.TileKey renamedSquare = square;
        final String oldName = session.getStore().getPointName(square);
        final String renamed = "RSA5 turn renamed";

        Map<String, String> owed = before.journeys().takeReversalsOnArrival();

        try
        {
            before.journeys().restoreReversalsOnArrival(Collections.singletonMap(PENDING_LOC, at.getName()));

            // THE PRECONDITION, MEASURED: nobody can write it, so it is still owed at the rename
            ui.diagramLocGestures().reconcileFacingWhenIdle();

            Components.drain(1);

            Map<String, String> stillOwed = before.journeys().takeReversalsOnArrival();

            assertEquals(stillOwed.get(PENDING_LOC), at.getName(), "precondition: the drain consumed the turn");

            before.journeys().restoreReversalsOnArrival(stillOwed);

            // THE RENAME, from the diagram's setup menu, and the rebuild it makes
            javax.swing.SwingUtilities.invokeAndWait(() ->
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
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                session.stations().setPointName(renamedSquare, oldName);

                ui.rebuildRunningLayoutFromSetup(true, null);
            });

            Components.drain(1);

            if (model.hasAutoLayout())
            {
                Layout now = model.getAutoLayout();

                now.journeys().takeReversalsOnArrival();

                now.journeys().restoreReversalsOnArrival(owed);
            }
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

        assertTrue(supplier != null && ((java.util.function.Supplier<?>) supplier).get() == model.getAutoLayoutIfLoaded(),
            "the session the window made cannot see the running railway, so a direction refused over a train the run"
            + " left is judged against where the setup last had it (RSA6-A1): " + supplier);
    }
}
