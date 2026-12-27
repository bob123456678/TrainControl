package ui;

import com.formdev.flatlaf.ui.FlatLineBorder;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import support.Components;
import support.MainWindow;
import support.Narrowed;
import support.Railway;
import support.Reflect;
import support.Settle;
import support.WindowPerClaimTest;

/**
 * The Auto tab keeps its cards across a running-layout rebuild that leaves the same trains in the same order, and a
 * kept card shows exactly what a card built anew would (OB-460).  On the single-switch railway, in a sandbox.
 */
public class testTheAutoTabKeepsItsCards extends WindowPerClaimTest
{
    private static final String PAGE = "1 - Junction";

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

        Layout was = layout();

        rebuild();

        assertNotSame(layout(), was, "precondition: the rebuild did not replace the running layout");

        assertSameCards(before, "the rebuild");
        assertEveryCardIsAsNew();

        Components.run(() -> ui.autonomySetupChanged());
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

        Components.run(() -> MainWindow.call(ui, "followTheTurn", gamma.getName()));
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

        Components.run(() ->
        {
            session.trains().placeLocomotive(new TileKey(PAGE, 7, 3), null);
            layout().moveLocomotive(null, layout().getLocomotiveLocation(gamma).getName(), false);
        });
        rebuild();

        assertNull(layout().getLocomotiveLocation(gamma), "precondition: the train is still on the railway");
        assertEveryCardIsAsNew();

        kept = cards();

        arrives(beta, "Approach");
        rebuild();

        assertTrue(station(beta).contains("Approach"), "a train arrived has its old station: " + station(beta));
        assertSameCards(kept, "an arrival");
        assertEveryCardIsAsNew();
    }

    /**
     * In a run, cards on a hidden tab are not drawn at each step but once as the tab opens, before it is painted; one
     * whose run has ended meanwhile gets its routes too.  Standing by they are drawn as before (OB-819).
     *
     * MUTATION: in `TrainControlUI.repaintAutoLocListLite`, leave out `isShowing()`, and they are drawn hidden; leave
     * out `isAutoRunning()`, and they are not standing by; leave out the call of `drawTheOldCards`, and the tab opens
     * on old cards; in it, leave out `searchThenDraw`, and the routes stay away.
     */
    @Test(timeOut = 120000)
    public void testHiddenCardsAreDrawnAsTheirTabOpens() throws Exception
    {
        final javax.swing.JTabbedPane tabs = MainWindow.keyboard(ui);
        final javax.swing.JTabbedPane inner = MainWindow.part(ui, "locCommandPanels");
        final java.awt.Component auto = MainWindow.part(ui, "autoPanel"), commands = MainWindow.part(ui, "locCommandTab");
        final AtomicInteger drawn = new AtomicInteger();

        Components.run(() ->
        {
            inner.setSelectedComponent(commands);
            tabs.setSelectedIndex(0);

            for (AutonomyLocomotiveStatus card : cards())
            {
                routes(card).addPropertyChangeListener("model", change -> drawn.incrementAndGet());
            }
        });

        ui.repaintAutoLocListLite();
        Settle.theCards(ui);
        assertEquals(drawn.getAndSet(0), 2, "hidden cards drawn while the railway stands by");

        final String was = Components.onTheEventThread(() -> look(card(beta)));

        autonomyRuns(true);

        try
        {
            // What a card shows and no event tells: the station is taken out of use
            layout().getLocomotiveLocation(beta).setActive(false);

            for (int step = 0; step < 3; step++) ui.repaintAutoLocListLite();
            Settle.theCards(ui);
            assertEquals(drawn.get(), 0, "hidden cards drawn in a run");

            // In the event that opens the tab, as the paint comes after it
            Components.run(() ->
            {
                tabs.setSelectedComponent(auto);
                assertEquals(drawn.getAndSet(0), 2, "cards drawn as the tab opened");
                assertNotEquals(look(card(beta)), was, "precondition: the card would not have changed");

                for (AutonomyLocomotiveStatus card : cards())
                {
                    assertEquals(look(card), look(aNewCardFor(card.getLocomotive())), "the card the tab opens on");
                }
            });

            ui.repaintAutoLocListLite();
            Settle.theCards(ui);
            assertEquals(drawn.get(), 2, "cards drawn on the open tab");

            Components.run(() -> tabs.setSelectedIndex(0));
            ui.repaintAutoLocListLite();
            Settle.theCards(ui);
        }
        finally
        {
            autonomyRuns(false);
        }

        Components.run(() -> tabs.setSelectedComponent(auto));
        Settle.theCards(ui);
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

        assertTrue(card == card(alpha) && card.getRunningLayout() == layout() && layout() != before, "precondition: the"
            + " rebuild did not keep the card on a new running layout");
        assertFalse(routes(card).getModel().getSize() == 0, "precondition: the card"
            + " offers no routes, so an answer of none would change nothing");

        Components.run(() -> card.updateState(alpha, new ArrayList<>(), before));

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
        List<List<Edge>> paths = new ArrayList<>();

        drawn.createPoint("From", false, null);

        for (String to : new String[] {"Track 10", "Zoo", "\u00d6lberg", "Track 4"})
        {
            drawn.createPoint(to, false, null);
            paths.add(Collections.singletonList(drawn.createEdge("From", to)));
        }

        AutonomyLocomotiveStatus card = card(alpha);
        List<String> shown = Components.onTheEventThread(() ->
        {
            card.updateState(alpha, paths, layout());

            List<String> rows = new ArrayList<>();
            JList<?> list = routes(card);

            for (int i = 0; i < list.getModel().getSize(); i++) rows.add(String.valueOf(list.getModel().getElementAt(i)));

            return rows;
        });

        assertEquals(shown, Arrays.asList("-> \u00d6lberg", "-> Track 4", "-> Track 10", "-> Zoo"),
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
        Components.run(() -> ui.repaintAutoLocList(false));
        Settle.theCards(ui);

        assertTrue(station(alpha).contains(" *"), "precondition: the card does not mark the timetable's start: "
            + station(alpha));

        layout().emptyTimetable();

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
        CountDownLatch shown = new CountDownLatch(1);
        String[] line = new String[1];

        assertTrue(Components.withTheMonitorHeld(layout(), () ->
        {
            SwingUtilities.invokeLater(() ->
            {
                card.showOn(layout());
                line[0] = text(card, "locStation");
                shown.countDown();
            });

            return shown.await(30, TimeUnit.SECONDS);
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
        CountDownLatch hold = new CountDownLatch(1);
        Future<?> held = renderer.submit(() -> { hold.await(); return null; });
        boolean answered;

        // The arrival's pass waits behind the hold; its search runs with the railway running, so it answers null
        try
        {
            ui.repaintAutoLocListLite();
            Components.drain(2);
            autonomyRuns(true);

            answered = Components.withTheMonitorHeld(layout(), () ->
            {
                // The answer lands only once the railway stands by again
                Components.withTheEventThreadHeld(() -> null, () ->
                {
                    hold.countDown();
                    renderer.submit(() -> { }).get();
                    autonomyRuns(false);
                    return null;
                });

                CountDownLatch turn = new CountDownLatch(1);

                SwingUtilities.invokeLater(turn::countDown);

                return turn.await(30, TimeUnit.SECONDS);
            });
        }
        finally
        {
            hold.countDown();
            autonomyRuns(false);
        }

        held.get();
        assertTrue(answered, "the event thread waited for the railway's monitor when a card's empty answer landed");

        Settle.theCards(ui);
        assertEveryCardIsAsNew();
        assertTrue(Components.onTheEventThread(() -> routes(card(alpha)).getModel()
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
        Point at = layout().getLocomotiveLocation(alpha);
        AtomicInteger searches = new AtomicInteger();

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
            public Point getLocomotiveLocation(Locomotive loc)
            {
                return loc == alpha ? at : null;
            }
        };

        Components.run(() -> drawFrom(card, split));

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
        JLabel badge = badge(card);
        Object blue = Components.onTheEventThread(badge::getBorder);
        Color tab = Components.onTheEventThread(badge::getBackground);
        Point at = layout().getLocomotiveLocation(alpha);
        List<List<Edge>> routes = card.findPaths();

        Components.run(() -> Narrowed.updateState(card, alpha, routes));

        assertSame(Components.onTheEventThread(badge::getBorder), blue, "an unchanged refresh set a new border");

        for (boolean active : new boolean[] {false, true})
        {
            at.setActive(active);
            Components.run(() -> Narrowed.updateState(card, alpha, routes));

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

        CountDownLatch hold = new CountDownLatch(1);
        Future<?> held = ui.autonomyRenderer().submit(() -> { hold.await(); return null; });
        try
        {
            pass.run();
            Components.drain(2);

            Components.run(() ->
            {
                drawFrom(both.get(0), throwing);

                for (AutonomyLocomotiveStatus card : both) badge(card).setToolTipText("stale");
            });
        }
        finally
        {
            hold.countDown();
        }

        held.get();
        Settle.theCards(ui);

        assertTrue(cards().equals(both), "precondition: the pass built the cards anew");

        return Components.onTheEventThread(() -> badge(both.get(shown)).getToolTipText());
    }

    @BeforeMethod
    public void open() throws Exception
    {
        use(Railway.open("single-switch"));

        assertTrue(Components.waitFor(() -> ui.getAutonomySession() != null
            && model.getAutoLayoutIfLoaded() != null, 30000), "the window built no railway");

        session = ui.getAutonomySession();

        alpha = train("Alpha Train");
        beta = train("Beta Train");

        stand(alpha, 1, 3);
        stand(beta, 6, 2);
        rebuild();

        assertEquals(cards().size(), 2, "precondition: the two trains have no cards");
    }

    /** The railway as it runs. */
    private Layout layout()
    {
        return model.getAutoLayout();
    }

    /** Says that autonomy runs, or that it does not, with no train sent. */
    private void autonomyRuns(boolean runs) throws Exception
    {
        Reflect.set(Layout.class, layout(), "running", runs);
    }

    /** A timetable of one entry, the train's first route, so its card marks where it stands as the start. */
    private void timetableFrom(Locomotive train)
    {
        List<Edge> route = layout().getPossiblePaths(train, true).get(0);

        layout().setTimetable(new ArrayList<>(Arrays.asList(new TimetablePath(train, route, 0))));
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

        Components.run(() ->
        {
            session.trains().placeLocomotive(tile, train.getName());

            String copy = session.stations().facingsFor(tile).keySet().iterator().next();

            layout().moveLocomotive(train.getName(), copy, false);
        });
    }

    /** The diagram menu's rebuild of the running layout from the setup. */
    private void rebuild() throws Exception
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());
        Settle.theCards(ui);
    }

    /** Renames the train through the door Locomotive Settings' Save goes through. */
    private void renamed(Locomotive train, String name) throws Exception
    {
        Object actions = ui.locomotiveActions();

        Components.run(() -> assertTrue(Reflect.<Boolean>call(actions.getClass(), actions, "writeNameAndAddress", ui, train,
            name, null, null), "the rename was refused"));

        Settle.theCards(ui);
    }

    /** Drives the train to the station on the running layout, simulated, and waits for it to arrive. */
    private void arrives(Locomotive train, String station) throws Exception
    {
        final Layout running = layout();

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

            AutonomyLocomotiveStatus fresh = Components.onTheEventThread(() -> aNewCardFor(train));

            List<List<Edge>> found = fresh.findPaths();

            Components.run(() -> Narrowed.updateState(fresh, train, found));

            assertEquals(Components.onTheEventThread(() -> look(card)),
                Components.onTheEventThread(() -> look(fresh)), "the card of " + train.getName()
                + " does not say what a new card says");
        }
    }

    /**
     * The card, after `before`, shown on the running layout as the rebuild that keeps it does, and read in the same
     * turn of the event thread, before its search lands: it says what a new card says while it waits.
     */
    private void assertWaitingCardIsAsNew(AutonomyLocomotiveStatus card,
        Consumer<AutonomyLocomotiveStatus> before) throws Exception
    {
        String[] looks = new String[2];

        Components.run(() ->
        {
            before.accept(card);
            card.showOn(layout());

            AutonomyLocomotiveStatus fresh = aNewCardFor(card.getLocomotive());

            looks[0] = look(card) + " at " + scroller(card).getViewport().getViewPosition();
            looks[1] = look(fresh) + " at " + scroller(fresh).getViewport().getViewPosition();
        });

        assertEquals(looks[0], looks[1], "the kept card, waiting for its search, does not say what a new card says");
    }

    /** A card as the Auto tab builds it, its search not yet made. */
    private AutonomyLocomotiveStatus aNewCardFor(Locomotive train)
    {
        return new AutonomyLocomotiveStatus(train, ui, MainWindow.part(ui, "autoLocScroll"));
    }

    /** Has the card draw from this railway in place of the running one. */
    private static void drawFrom(AutonomyLocomotiveStatus card, Layout drawn) throws Exception
    {
        Reflect.set(AutonomyLocomotiveStatus.class, card, "layout", drawn);
    }

    private static JLabel badge(AutonomyLocomotiveStatus card)
    {
        return part(card, "locStation");
    }

    private static JList<?> routes(AutonomyLocomotiveStatus card)
    {
        return part(card, "locAvailPaths");
    }

    private static JScrollPane scroller(AutonomyLocomotiveStatus card)
    {
        return part(card, "availablePathScroll");
    }

    /** All a card shows, and the running layout it sends on. */
    private String look(AutonomyLocomotiveStatus card)
    {
        StringBuilder out = new StringBuilder();

        for (String name : new String[] {"locName", "locStation", "locDest"})
        {
            JLabel label = part(card, name);

            out.append(name).append('=').append(label.getText()).append(' ').append(label.getForeground()).append(' ')
                .append(label.getBackground()).append(' ').append(label.getIcon() != null).append(' ')
                .append(label.getToolTipText()).append('\n');
        }

        JList<?> list = routes(card);

        out.append("paths=").append(list.isVisible());

        for (int i = 0; i < list.getModel().getSize(); i++) out.append(" | ").append(list.getModel().getElementAt(i));

        JToggleButton pause = part(card, "pauseButton");

        out.append("\npause=").append(pause.isSelected()).append(' ').append(pause.isVisible());

        out.append("\non the running layout=").append(part(card, "layout") == layout());

        return out.toString();
    }

    private static String text(AutonomyLocomotiveStatus card, String label)
    {
        return Components.onTheEventThread(() -> testTheAutoTabKeepsItsCards.<JLabel>part(card, label).getText());
    }

    @SuppressWarnings("unchecked")
    private static <T> T part(AutonomyLocomotiveStatus card, String name)
    {
        try
        {
            return (T) Reflect.get(AutonomyLocomotiveStatus.class, card, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(name + " is not on the card: " + missing, missing);
        }
    }
}
