package ui;

import com.formdev.flatlaf.ui.FlatLineBorder;
import java.awt.Color;
import java.awt.Component;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.Narrowed;
import support.Reflect;
import support.Settle;

/**
 * The Auto tab keeps its cards across a running-layout rebuild that leaves the same trains in the same order, and a
 * kept card shows exactly what a card built anew would (OB-460).  On the single-switch railway, in a sandbox.
 */
public class testTheAutoTabKeepsItsCards
{
    private static final String PAGE = "1 - Junction";

    private support.LayoutSandbox sandbox;
    private MarklinControlStation model;
    private TrainControlUI ui;
    private AutonomySession session;
    private Locomotive alpha, beta;

    /**
     * With nothing changed, the diagram menu's rebuild and a setup change keep every card, each now on the running
     * layout the rebuild made, saying what a new card says.
     *
     * MUTATION: in `repaintAutoLocListFull`, build every card anew (`kept = null`), and this fails.
     */
    @Test(timeOut = 120000)
    public void testARebuildWithNothingChangedKeepsTheCards() throws Exception
    {
        List<AutonomyLocomotiveStatus> before = cards();

        Layout was = railway();

        SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());
        Settle.theCards(ui);

        assertNotSame(railway(), was, "precondition: the rebuild did not replace the running layout");

        assertSameCards(before, "the rebuild");
        assertEveryCardIsAsNew();

        SwingUtilities.invokeAndWait(() -> ui.autonomySetupChanged());
        Settle.theCards(ui);

        assertSameCards(before, "a setup change");
        assertEveryCardIsAsNew();
    }

    /**
     * Each change a card shows still reaches it through its door: a train placed, moved, turned, renamed, taken off,
     * and arriving from a run; after each, every card says what a new card says.  Placing and taking off change the
     * list of trains, so they build the cards; the other four keep them.
     *
     * MUTATION: in `AutonomyLocomotiveStatus.showOn`, leave out the name, and the rename fails.
     */
    @Test(timeOut = 180000)
    public void testEachChangeRedrawsItsCard() throws Exception
    {
        Locomotive gamma = train("Gamma Train");

        stand(gamma, 3, 3);
        rebuild();

        assertNotNull(card(gamma), "a train placed has no card");
        assertEveryCardIsAsNew();

        Object facing = session.facingOf(gamma.getName());
        List<AutonomyLocomotiveStatus> kept = cards();

        SwingUtilities.invokeAndWait(() -> call("followTheTurn", gamma.getName()));
        Settle.theCards(ui);

        assertNotEquals(session.facingOf(gamma.getName()), facing, "precondition: the train did not turn");
        assertSameCards(kept, "a turn");
        assertEveryCardIsAsNew();

        stand(gamma, 7, 3);
        rebuild();

        assertTrue(station(gamma).contains("MainPlatform"), "a train moved has its old station: " + station(gamma));
        assertSameCards(kept, "a move");
        assertEveryCardIsAsNew();

        renamed(alpha, "Aardvark Train");

        assertEquals(text(card(alpha), "locName"), "Aardvark Train", "a train renamed has its old name");
        assertSameCards(kept, "a rename");
        assertEveryCardIsAsNew();

        SwingUtilities.invokeAndWait(() ->
        {
            session.trains().placeLocomotive(new TileKey(PAGE, 7, 3), null);
            railway().moveLocomotive(null, railway().getLocomotiveLocation(gamma).getName(), false);
        });
        rebuild();

        assertNull(railway().getLocomotiveLocation(gamma), "precondition: the train is still on the railway");
        assertEveryCardIsAsNew();

        kept = cards();

        arrives(beta, "Approach");
        rebuild();

        assertTrue(station(beta).contains("Approach"), "a train arrived has its old station: " + station(beta));
        assertSameCards(kept, "an arrival");
        assertEveryCardIsAsNew();
    }

    /**
     * A search begun on the running layout before a rebuild that keeps the cards does not land on them afterwards: the
     * card goes on saying what a new card says, so a double-click cannot send the old layout's routes.  The landing is
     * driven directly, as the moment a search straddles the rebuild cannot be timed from a test.
     *
     * MUTATION: in the four-argument `AutonomyLocomotiveStatus.updateState`, drop the layout comparison, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASearchFromBeforeTheRebuildDoesNotLand() throws Exception
    {
        AutonomyLocomotiveStatus card = card(alpha);
        Layout before = card.getRunningLayout();

        rebuild();

        assertTrue(card == card(alpha) && card.getRunningLayout() == railway() && railway() != before, "precondition: the"
            + " rebuild did not keep the card on a new running layout");
        assertFalse(((JList<?>) field(card, "locAvailPaths")).getModel().getSize() == 0, "precondition: the card"
            + " offers no routes, so an answer of none would change nothing");

        SwingUtilities.invokeAndWait(() -> card.updateState(alpha, new ArrayList<>(), before));

        assertEveryCardIsAsNew();
    }

    /**
     * A card lists its stations as a person reads their names (OB-713), as the diagram's menu does.
     *
     * MUTATION: in `AutonomyLocomotiveStatus`, sort by `Edge.pathToString` alone, and this fails.
     */
    @Test(timeOut = 120000)
    public void testACardListsItsStationsAsRead() throws Exception
    {
        Layout drawn = new Layout(model);
        List<List<org.traincontrol.automation.Edge>> paths = new ArrayList<>();

        drawn.createPoint("From", false, null);

        for (String to : new String[] {"Track 10", "Zoo", "\u00d6lberg", "Track 4"})
        {
            drawn.createPoint(to, false, null);
            paths.add(java.util.Collections.singletonList(drawn.createEdge("From", to)));
        }

        AutonomyLocomotiveStatus card = card(alpha);
        List<String> shown = Components.onTheEventThread(() ->
        {
            card.updateState(alpha, paths, railway());

            List<String> rows = new ArrayList<>();
            JList<?> list = (JList<?>) field(card, "locAvailPaths");

            for (int i = 0; i < list.getModel().getSize(); i++) rows.add(String.valueOf(list.getModel().getElementAt(i)));

            return rows;
        });

        assertEquals(shown, java.util.Arrays.asList("-> \u00d6lberg", "-> Track 4", "-> Track 10", "-> Zoo"),
            "the stations are not in the order they are read");
    }

    /**
     * A kept card reads the timetable's start afresh: its train's entry taken out, the card waiting for its search no
     * longer marks the station as where the timetable starts, as a new card does not.
     *
     * MUTATION: in `AutonomyLocomotiveStatus`, keep the start read by the card's last search, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAKeptCardReadsTheTimetableAfresh() throws Exception
    {
        timetableFrom(alpha);
        SwingUtilities.invokeAndWait(() -> ui.repaintAutoLocList(false));
        Settle.theCards(ui);

        assertTrue(station(alpha).contains(" *"), "precondition: the card does not mark the timetable's start: "
            + station(alpha));

        railway().emptyTimetable();

        assertWaitingCardIsAsNew(card(alpha), card -> { });
    }

    /**
     * A card reads the timetable's start without the railway's monitor (OB-570): shown on the running layout while a
     * search holds the monitor, it comes back, marking the start as at rest.  A bounded wait, so a hang fails.
     *
     * MUTATION: make `Layout.getTimetableStartingPoint` synchronized again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testACardReadsTheTimetableWhileASearchHolds() throws Exception
    {
        timetableFrom(alpha);

        AutonomyLocomotiveStatus card = card(alpha);
        java.util.concurrent.CountDownLatch shown = new java.util.concurrent.CountDownLatch(1);
        String[] line = new String[1];

        assertTrue(Components.withTheMonitorHeld(railway(), () ->
        {
            SwingUtilities.invokeLater(() ->
            {
                card.showOn(railway());
                line[0] = text(card, "locStation");
                shown.countDown();
            });

            return shown.await(30, java.util.concurrent.TimeUnit.SECONDS);
        }), "the card waited for the railway's monitor to read the timetable's start");

        assertTrue(line[0].contains(" *"), "the card does not mark the timetable's start: " + line[0]);
    }

    /**
     * A card that did not search, the railway running then, lands on the railway standing by without a search on the
     * event thread (OB-572): with another thread holding the railway's monitor, the event thread keeps answering.  The
     * cards' worker is asked again, and the card then says what a new card says.
     *
     * MUTATION: in `searchThenDraw`, leave out asking again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testANullAnswerLandsWithoutASearch() throws Exception
    {
        ExecutorService renderer = ui.autonomyRenderer();
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Future<?> held = renderer.submit(() -> { hold.await(); return null; });
        boolean answered;

        // The arrival's pass waits behind the hold; its search runs with the railway running, so it answers null
        try
        {
            ui.repaintAutoLocListLite();
            Components.drain(2);
            Reflect.set(Layout.class, railway(), "running", true);

            answered = Components.withTheMonitorHeld(railway(), () ->
            {
                // The answer lands only once the railway stands by again
                Components.withTheEventThreadHeld(() -> null, () ->
                {
                    hold.countDown();
                    renderer.submit(() -> { }).get();
                    Reflect.set(Layout.class, railway(), "running", false);
                    return null;
                });

                java.util.concurrent.CountDownLatch turn = new java.util.concurrent.CountDownLatch(1);

                SwingUtilities.invokeLater(turn::countDown);

                return turn.await(30, java.util.concurrent.TimeUnit.SECONDS);
            });
        }
        finally
        {
            hold.countDown();
            Reflect.set(Layout.class, railway(), "running", false);
        }

        held.get();
        assertTrue(answered, "the event thread waited for the railway's monitor when a card's empty answer landed");

        Settle.theCards(ui);
        assertEveryCardIsAsNew();
        assertTrue(Components.onTheEventThread(() -> ((JList<?>) field(card(alpha), "locAvailPaths")).getModel()
            .getSize()) > 0, "the card, asked again, offers no routes");
    }

    /**
     * A card that never gets an answer, though it would search each time one lands, is asked again only once: its
     * railway reads as running on the worker and standing by on the event thread, so every search answers null.
     *
     * MUTATION: in `searchThenDraw`, pass `again` for `false` on the second pass, and this fails.
     */
    @Test(timeOut = 120000)
    public void testACardWithNoAnswerIsAskedAgainOnce() throws Exception
    {
        AutonomyLocomotiveStatus card = card(alpha);
        org.traincontrol.automation.Point at = railway().getLocomotiveLocation(alpha);
        java.util.concurrent.atomic.AtomicInteger searches = new java.util.concurrent.atomic.AtomicInteger();

        Layout split = new Layout(model)
        {
            @Override
            public boolean isAutoRunning()
            {
                if (SwingUtilities.isEventDispatchThread()) return false;

                searches.incrementAndGet();
                return true;
            }

            @Override
            public org.traincontrol.automation.Point getLocomotiveLocation(Locomotive loc)
            {
                return loc == alpha ? at : null;
            }
        };

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                Reflect.set(AutonomyLocomotiveStatus.class, card, "layout", split);
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        ui.repaintAutoLocListLite();
        Settle.theCards(ui);

        assertTrue(searches.get() >= 2, "precondition: the card was not asked again (" + searches.get() + " searches)");

        // Another round of both threads, in which an unbounded asking would go on searching
        Settle.theCards(ui);
        assertEquals(searches.get(), 2, "the searches of the card with no answer");
    }

    /**
     * A kept card shows its routes from the top, as a new card does, though it was scrolled down before.
     *
     * MUTATION: in `AutonomyLocomotiveStatus.showOn`, leave out the scroll reset, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAKeptCardShowsItsRoutesFromTheTop() throws Exception
    {
        assertWaitingCardIsAsNew(card(alpha), card -> scroller(card).getViewport().setViewPosition(new java.awt.Point(0,
            40)));
    }

    /**
     * A card's path search, off the event thread as the cards' worker runs it, with no setup built, builds none: a
     * build there would race the doors on the event thread.
     *
     * MUTATION: in `AutonomyLocomotiveStatus.withoutGoingNowhere`, ask `getAutonomySession()` again, and this fails.
     */
    @Test(timeOut = 120000)
    public void testACardsSearchBuildsNoSetup() throws Exception
    {
        AutonomyLocomotiveStatus card = card(alpha);

        // None built, and the event thread held meanwhile, so a build seen is the search's and not one there
        Object[] seen = Components.withTheEventThreadHeld(() ->
        {
            Reflect.setRun(ui, "autonomySession", null);
            return null;
        }, () -> new Object[] {card.findPaths(), ui.autonomySession()});

        assertNotNull(seen[0], "precondition: the card did not search");
        assertNull(seen[1], "the card's search built a setup off the event thread");
    }

    /**
     * A refresh that changes nothing sets no new border on the station badge, as each one repaints the badge; a train
     * whose station goes out of service and back still gets the gray border and then the blue one (FR-315).
     *
     * MUTATION: in `AutonomyLocomotiveStatus.colorBadge`, set the border every time, or never once set, and this fails.
     */
    @Test(timeOut = 120000)
    public void testOnlyAChangeSetsTheBadgesBorder() throws Exception
    {
        AutonomyLocomotiveStatus card = card(alpha);
        JLabel badge = (JLabel) field(card, "locStation");
        Object blue = Components.onTheEventThread(badge::getBorder);
        Color tab = Components.onTheEventThread(badge::getBackground);
        org.traincontrol.automation.Point at = railway().getLocomotiveLocation(alpha);
        List<List<Edge>> routes = card.findPaths();

        SwingUtilities.invokeAndWait(() -> Narrowed.updateState(card, alpha, routes));

        assertSame(Components.onTheEventThread(badge::getBorder), blue, "an unchanged refresh set a new border");

        for (boolean active : new boolean[] {false, true})
        {
            at.setActive(active);
            SwingUtilities.invokeAndWait(() -> Narrowed.updateState(card, alpha, routes));

            String border = Components.onTheEventThread(() -> ((FlatLineBorder) badge.getBorder()).getLineColor() + " on "
                + badge.getBackground());

            Color want = active ? tab : Color.LIGHT_GRAY;

            assertEquals(border, want + " on " + want, "the badge's border with its station "
                + (active ? "back in service" : "out of service"));
        }

        assertNotSame(Components.onTheEventThread(badge::getBorder), blue, "precondition: the border was never set anew");
    }

    // ---------------------------------------------------------------- the railway

    /**
     * A card whose search throws ends an arrival's refresh: the cards after it are left for the next refresh.
     *
     * MUTATION: in `searchThenDraw`'s catch, take out the `return`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASearchThatThrowsEndsAnArrivalsRefresh() throws Exception
    {
        assertEquals(afterAThrowingSearch(() -> ui.repaintAutoLocListLite(), 1), "stale", "the arrival's refresh drew"
            + " the card after the one whose search threw");
    }

    /**
     * A card whose search throws in a full repaint is drawn as "did not search", and the cards after it are drawn.
     *
     * MUTATION: in `searchThenDraw`'s catch, `if (true)` for `if (!full)`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASearchThatThrowsLeavesAFullRepaintDrawingTheRest() throws Exception
    {
        assertNotEquals(afterAThrowingSearch(() -> ui.repaintAutoLocListFull(), 1), "stale", "the full repaint left"
            + " the card after the one whose search threw undrawn");
    }

    /**
     * A card whose search throws after it noted its running layout is still drawn by a full repaint, as "did not
     * search".
     *
     * MUTATION: in `searchThenDraw`'s catch, take out `found.put(panel, null)`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAThrowingCardIsStillDrawnByAFullRepaint() throws Exception
    {
        assertNotEquals(afterAThrowingSearch(() -> ui.repaintAutoLocListFull(), 0), "stale", "the full repaint left"
            + " the card whose search threw undrawn");
    }

    /**
     * Runs `pass` with the cards' search thread held, then makes the first card's search throw (through a running
     * layout that throws off the event thread) and marks both cards stale; returns the station tooltip of card `shown`
     * once the search is let go, which every drawing of the card clears.
     */
    private String afterAThrowingSearch(Runnable pass, int shown) throws Exception
    {
        List<AutonomyLocomotiveStatus> both = cards();
        Layout throwing = new Layout(model)
        {
            @Override
            public boolean isAutoRunning()
            {
                if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("the claim's search");
                return super.isAutoRunning();
            }
        };

        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.Future<?> held = ui.autonomyRenderer().submit(() -> { hold.await(); return null; });
        try
        {
            pass.run();
            Components.drain(2);

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    Reflect.set(AutonomyLocomotiveStatus.class, both.get(0), "layout", throwing);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
                ((JLabel) field(both.get(0), "locStation")).setToolTipText("stale");
                ((JLabel) field(both.get(1), "locStation")).setToolTipText("stale");
            });
        }
        finally
        {
            hold.countDown();
        }

        held.get();
        Settle.theCards(ui);

        assertTrue(cards().equals(both), "precondition: the pass built the cards anew");

        return Components.onTheEventThread(() -> ((JLabel) field(both.get(shown), "locStation")).getToolTipText());
    }

    @BeforeMethod
    public void open() throws Exception
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the Auto tab is a window");

        // Closed again if anything here throws, which puts the layout preference back (OB-111)
        try
        {
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("single-switch"));

            model = support.TestStation.simulatedWithWindowInDebug();
            model.setNetworkCommState(false);

            ui = (TrainControlUI) model.getGUI();

            assertTrue(Components.waitFor(() -> ui.getAutonomySession() != null
                && model.getAutoLayoutIfLoaded() != null, 30000), "the window built no railway");
        }
        catch (Throwable failed)
        {
            close();

            throw failed;
        }

        session = ui.getAutonomySession();

        alpha = train("Alpha Train");
        beta = train("Beta Train");

        stand(alpha, 1, 3);
        stand(beta, 6, 2);
        rebuild();

        assertEquals(cards().size(), 2, "precondition: the two trains have no cards");
    }

    @AfterMethod(alwaysRun = true)
    public void close() throws Exception
    {
        try
        {
            if (ui != null) SwingUtilities.invokeAndWait(() -> ui.dispose());

            if (model != null) model.stop();
        }
        finally
        {
            ui = null;
            model = null;

            if (sandbox != null) sandbox.close();

            sandbox = null;
        }
    }

    private Layout railway()
    {
        return model.getAutoLayout();
    }

    /** A timetable of one entry, the train's first route, so its card marks where it stands as the start. */
    private void timetableFrom(Locomotive train)
    {
        List<Edge> route = railway().getPossiblePaths(train, true).get(0);

        railway().setTimetable(new ArrayList<>(java.util.Arrays.asList(
            new org.traincontrol.automation.TimetablePath(train, route, 0))));
    }

    private int nextAddress = 3501;

    /** A reversible train made for the claim, in memory only. */
    private Locomotive train(String name)
    {
        Locomotive made = model.newMM2Locomotive(name, nextAddress++);

        made.setReversible(true);

        return made;
    }

    /** Stands the train on the square in the setup and on the running layout, as the diagram's placement does. */
    private void stand(Locomotive train, int x, int y) throws Exception
    {
        final TileKey tile = new TileKey(PAGE, x, y);

        SwingUtilities.invokeAndWait(() ->
        {
            session.trains().placeLocomotive(tile, train.getName());

            String copy = session.stations().facingsFor(tile).keySet().iterator().next();

            railway().moveLocomotive(train.getName(), copy, false);
        });
    }

    /** The diagram menu's rebuild of the running layout from the setup. */
    private void rebuild() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());
        Settle.theCards(ui);
    }

    /** Renames the train through the door Locomotive Settings' Save goes through. */
    private void renamed(Locomotive train, String name) throws Exception
    {
        Object actions = ui.locomotiveActions();

        Method write = Reflect.method(actions.getClass(), "writeNameAndAddress", Component.class, Locomotive.class,
            String.class, String.class, Locomotive.decoderType.class);

        SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                assertTrue((Boolean) write.invoke(actions, ui, train, name, null, null), "the rename was refused");
            }
            catch (ReflectiveOperationException e)
            {
                throw new IllegalStateException(e);
            }
        });

        Settle.theCards(ui);
    }

    /** Drives the train to the station on the running layout, simulated, and waits for it to arrive. */
    private void arrives(Locomotive train, String station) throws Exception
    {
        final Layout running = railway();

        running.setSimulate(true);

        List<Edge> path = null;

        for (List<Edge> each : running.getPossiblePaths(train, true))
        {
            if (each.get(each.size() - 1).getEnd().getName().startsWith(station)) path = each;
        }

        assertNotNull(path, "precondition: " + train.getName() + " has no way to " + station);

        final List<Edge> chosen = path;

        Thread driving = new Thread(() -> running.executePath(chosen, train, 30, null), "driven by the claim");

        driving.setDaemon(true);
        driving.start();

        assertTrue(Components.waitFor(() -> !driving.isAlive() && running.getLocomotiveLocation(train) != null
            && running.getLocomotiveLocation(train).getName().startsWith(station), 60000), train.getName()
            + " did not arrive at " + station);

        assertTrue(Components.waitFor(() -> station(train).contains(station), 30000), "the arrival did not reach the"
            + " card: " + station(train));
    }

    private void call(String method, String argument)
    {
        try
        {
            Reflect.method(TrainControlUI.class, method, String.class).invoke(ui, argument);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- the cards

    private List<AutonomyLocomotiveStatus> cards()
    {
        return Components.onTheEventThread(() -> Components.all(ui.getContentPane(), AutonomyLocomotiveStatus.class,
            c -> true));
    }

    private AutonomyLocomotiveStatus card(Locomotive train)
    {
        for (AutonomyLocomotiveStatus card : cards()) if (card.getLocomotive() == train) return card;

        return null;
    }

    private String station(Locomotive train)
    {
        AutonomyLocomotiveStatus card = card(train);

        return card == null ? "(no card)" : text(card, "locStation");
    }

    private void assertSameCards(List<AutonomyLocomotiveStatus> before, String after)
    {
        List<AutonomyLocomotiveStatus> now = cards();

        assertEquals(now.size(), before.size(), "the cards after " + after);

        for (int i = 0; i < now.size(); i++)
        {
            assertTrue(now.get(i) == before.get(i), "the card of " + now.get(i).getLocomotive().getName() + " was"
                + " built again after " + after);
        }
    }

    /** Every card says what a card built now for its train says once its search is in, and is on the running layout. */
    private void assertEveryCardIsAsNew() throws Exception
    {
        for (AutonomyLocomotiveStatus card : cards())
        {
            Locomotive train = card.getLocomotive();

            AutonomyLocomotiveStatus[] fresh = new AutonomyLocomotiveStatus[1];
            javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) Reflect.get(TrainControlUI.class, ui, "autoLocScroll");

            SwingUtilities.invokeAndWait(() -> fresh[0] = new AutonomyLocomotiveStatus(train, ui, scroll));

            List<List<Edge>> found = fresh[0].findPaths();

            SwingUtilities.invokeAndWait(() -> Narrowed.updateState(fresh[0], train, found));

            assertEquals(Components.onTheEventThread(() -> look(card)),
                Components.onTheEventThread(() -> look(fresh[0])), "the card of " + train.getName()
                + " does not say what a new card says");
        }
    }

    /**
     * The card, after `before`, shown on the running layout as the rebuild that keeps it does, and read in the same
     * turn of the event thread, before its search lands: it says what a new card says while it waits.
     */
    private void assertWaitingCardIsAsNew(AutonomyLocomotiveStatus card, java.util.function.Consumer<AutonomyLocomotiveStatus>
        before) throws Exception
    {
        String[] looks = new String[2];
        javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) Reflect.get(TrainControlUI.class, ui, "autoLocScroll");

        SwingUtilities.invokeAndWait(() ->
        {
            before.accept(card);
            card.showOn(railway());

            AutonomyLocomotiveStatus fresh = new AutonomyLocomotiveStatus(card.getLocomotive(), ui, scroll);

            looks[0] = look(card) + " at " + scroller(card).getViewport().getViewPosition();
            looks[1] = look(fresh) + " at " + scroller(fresh).getViewport().getViewPosition();
        });

        assertEquals(looks[0], looks[1], "the kept card, waiting for its search, does not say what a new card says");
    }

    private static javax.swing.JScrollPane scroller(AutonomyLocomotiveStatus card)
    {
        return (javax.swing.JScrollPane) field(card, "availablePathScroll");
    }

    /** All a card shows, and the running layout it sends on. */
    private String look(AutonomyLocomotiveStatus card)
    {
        StringBuilder out = new StringBuilder();

        for (String name : new String[] {"locName", "locStation", "locDest"})
        {
            JLabel label = (JLabel) field(card, name);

            out.append(name).append('=').append(label.getText()).append(' ').append(label.getForeground()).append(' ')
                .append(label.getBackground()).append(' ').append(label.getIcon() != null).append(' ')
                .append(label.getToolTipText()).append('\n');
        }

        JList<?> list = (JList<?>) field(card, "locAvailPaths");

        out.append("paths=").append(list.isVisible());

        for (int i = 0; i < list.getModel().getSize(); i++) out.append(" | ").append(list.getModel().getElementAt(i));

        JToggleButton pause = (JToggleButton) field(card, "pauseButton");

        out.append("\npause=").append(pause.isSelected()).append(' ').append(pause.isVisible());

        out.append("\non the running layout=").append(field(card, "layout") == railway());

        return out.toString();
    }

    private static String text(AutonomyLocomotiveStatus card, String label)
    {
        return Components.onTheEventThread(() -> ((JLabel) field(card, label)).getText());
    }

    private static Object field(AutonomyLocomotiveStatus card, String name)
    {
        try
        {
            return Reflect.get(AutonomyLocomotiveStatus.class, card, name);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }
}
