package org.traincontrol.gui.autonomyeditor;

import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileAnnotation.ToolMark;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.util.SettledQuestion;
import org.traincontrol.gui.autonomy.DestinationTable;
import org.traincontrol.gui.autonomy.DestinationTable.Status;
import org.traincontrol.util.I18n;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.automationui.TilePorts;

/**
 * The autonomy editor's answer to Why Not Moving?: for the train on the clicked square, every station it might be
 * sent to, by autonomy or by hand, in a table (FR-221), composed on the WhyRenderer thread and handed back to be painted
 * (FR-136).  Reads the panel's fields through `editor`; the railway's monitor is taken by the Layout calls the answer
 * is made of, off the event thread.
 */
final class EditorWhy extends SettledQuestion
{
    private final AutonomyEditorPanel editor;

    final AtomicInteger whyWorking = new AtomicInteger();

    /** Notified when an ask finishes; the count changes under it, so `awaitWhy` cannot miss the moment. */
    final Object whySettled = new Object();

    EditorWhy(AutonomyEditorPanel editor)
    {
        this.editor = editor;
    }

    /**
     * Composes the answer on a worker thread rather than painting one, into a value object handed over: `traces` is
     * read by the paint, so writing it from here would draw from the wrong thread.
     *
     * @param layout the railway
     * @param index the square-to-Point translation
     * @param setup the edge names the routes are drawn by, read on the event thread
     * @param tile the square that was clicked
     * @return what to say and what to draw
     */
    WhyAnswer composeWhy(Layout layout,
        org.traincontrol.automationui.StationIndex index, WhySetup setup, TileKey tile)
    {
        // Which train is standing here, asked of the layout rather than the setup, whose opinion of where trains are
        // decides what runs.
        org.traincontrol.base.Locomotive standing = null;

        // Through StationIndex, the one place that knows a square is several Points and which ones.
        for (String pointName : index.pointNamesAt(tile))
        {
            Point p = layout.getPoint(pointName);

            if (p != null && p.getCurrentLocomotive() != null)
            {
                standing = p.getCurrentLocomotive();
                break;
            }
        }

        if (standing == null)
        {
            // Empty, so the previous train's lines and marks go: they answered a question about another square.
            return new WhyAnswer(I18n.t("autosetup.ui.whyNoTrainHere"), false,
                new HashMap<TileKey, List<TileAnnotation.Trace>>(),
                java.util.Collections.<TileKey, ToolMark>emptyMap());
        }

        // The lines this answer draws, installed by the paint.  Empty rather than null from here on: an answer about a
        // train that draws nothing has to take the previous answer's lines off the diagram.
        Map<TileKey, List<TileAnnotation.Trace>> drawn = new LinkedHashMap<>();

        // The train's square and the stations, marked by the answer (FR-159)
        Map<TileKey, ToolMark> marks = new HashMap<>();

        marks.put(tile, ToolMark.PICKED);

        // Both tiers at once (FR-221)
        DestinationTable table = new DestinationTable(layout, standing);

        if (table.cannotStart != null)
        {
            return new WhyAnswer(I18n.f("autosetup.ui.whyCannotStart",
                escape(standing.getName()), escape(table.cannotStart))
                + unsavedWarning(), true, drawn, marks);
        }

        // By page first, the train's own first (MT-429)
        final String currentPage = editor.page != null ? editor.page : tile.getPage();

        // Each square's best answer: by square, not by the name shown, which two unnamed squares on one sensor share
        Map<TileKey, Status> best = new LinkedHashMap<>();

        for (String point : table.points())
        {
            TileKey where = index.squareOf(point);

            String station = where == null ? point : editor.describeTile(where);

            // And its page, where that is not the current page: a name with no page is one somebody has to go and look
            // for, or two squares that read as one.
            String nameOnly = station;

            boolean elsewhere = where != null && where.getPage() != null && !where.getPage().equals(currentPage);

            if (elsewhere) station = I18n.f("autosetup.ui.whyStationOnPage", station, where.getPage());

            if (where != null) settle(best, where, table.statusOf(point));

            table.file(point, station,
                where == null || where.getPage() == null ? "2" : elsewhere ? "1" + where.getPage() : "0", nameOnly);
        }

        // Drawn, so "where can it go" is read off the track: the route of a copy that gave its square's answer, green
        // first, so track a purple route shares with a green one stays the green one's.
        Map<TileKey, List<Edge>> routeTo = new HashMap<>();

        for (String point : table.points())
        {
            TileKey where = index.squareOf(point);
            List<Edge> route = table.routeTo(point);

            if (where != null && route != null && best.get(where) == table.statusOf(point)) routeTo.putIfAbsent(where, route);
        }

        for (Status color : new Status[] {Status.CAN_GO, Status.BY_HAND})
        {
            for (Map.Entry<TileKey, Status> square : best.entrySet())
            {
                if (square.getValue() == color && routeTo.containsKey(square.getKey()))
                {
                    drawRoute(drawn, routeTo.get(square.getKey()), setup.edgesByName, color == Status.BY_HAND);
                }
            }
        }

        for (Map.Entry<TileKey, Status> square : best.entrySet())
        {
            marks.putIfAbsent(square.getKey(), square.getValue() == Status.CAN_GO ? ToolMark.CAN_GO
                : square.getValue() == Status.BY_HAND ? ToolMark.BY_HAND : ToolMark.NOT_NOW);
        }

        int available = 0;
        boolean byHand = false;

        for (DestinationTable.Row row : table.rows())
        {
            if (row.status == Status.CAN_GO) available++;

            byHand |= row.status == Status.BY_HAND;
        }

        // A count only, the table names them (D175)
        String name = escape(standing.getName());
        String going = available == 0 ? I18n.f("autosetup.ui.whyReport", name, I18n.t("autosetup.ui.whyNowhere"), "")
            : I18n.f("autosetup.ui.whyCanGo" + I18n.countForm(available), name, available);

        // "Nowhere to go", with nothing after it, is not an answer: "every station refused this train" cannot be told
        // from "there were no stations to refuse it", which need opposite things done.  So when nothing was considered,
        // say what the setup holds.
        String detail = table.points().isEmpty()
            ? "<br>" + escape(I18n.f("autosetup.ui.whyNothingConsidered",
                countStations(layout), countDestinations(layout),
                escape(describeBlock(layout.getLocomotiveLocation(standing)))))
            : "<br>" + table.html(Integer.MAX_VALUE);

        // The reason behind the reason: "No track route leads there", said once per station, is what a severed railway
        // looks like (a switch or signal drawn without an accessory address cannot be routed over), so with nowhere
        // either tier can send it and blocking findings, say that first.
        if (available == 0 && !byHand)
        {
            int blockingFindings = countBlockingFindings();

            if (blockingFindings > 0)
            {
                detail = "<br><b>" + escape(I18n.f("autosetup.ui.whyBlockedBySetup", blockingFindings))
                    + "</b>" + detail;
            }
        }

        return new WhyAnswer(going + detail + unsavedWarning(), true, drawn, marks);
    }

    /**
     * Lays the router's route on the diagram, each stretch of track once (OB-394): where another route already runs
     * through a square the same way this one's line adds nothing, and a line that only ends in a square another runs
     * through is already shown arriving.  Nothing where the route crosses an edge the drawing does not know.
     */
    private void drawRoute(
        Map<TileKey, List<TileAnnotation.Trace>> drawn,
        List<Edge> route,
        Map<String, GraphReducer.ReducedEdge> edgesByName,
        boolean purple)
    {
        List<GraphReducer.ReducedEdge> run = new ArrayList<>();

        for (Edge edge : route)
        {
            GraphReducer.ReducedEdge reduced = edgesByName.get(edge.getName());

            if (reduced == null) return;

            run.add(reduced);
        }

        if (run.isEmpty()) return;

        Map<TileKey, List<TileAnnotation.Trace>> one = new LinkedHashMap<>();

        trace(one, run, run.get(0).getStart(), true, purple);

        for (Map.Entry<TileKey, List<TileAnnotation.Trace>> square
            : one.entrySet())
        {
            List<TileAnnotation.Trace> here = drawn.computeIfAbsent(square.getKey(), k -> new ArrayList<>());

            for (TileAnnotation.Trace line : square.getValue()) addLine(here, line);
        }
    }

    /**
     * One route's line added to a square's, each stretch once: a stub it runs through gives way to it where both are
     * one color; one of the other color keeps its half, and this line adds only the other half (OB-394).
     */
    static void addLine(List<TileAnnotation.Trace> here,
        TileAnnotation.Trace line)
    {
        if (alreadyDrawn(here, line)) return;

        TileAnnotation.Trace stub = null;

        for (TileAnnotation.Trace old : here)
        {
            if ((old.getFrom() == null || old.getTo() == null) && touches(line, old)) stub = old;
        }

        if (stub == null || line.getFrom() == null || line.getTo() == null)
        {
            here.add(line);
        }
        else if (stub.isManualOnly() == line.isManualOnly())
        {
            here.remove(stub);
            here.add(line);
        }
        else
        {
            org.traincontrol.automationui.TilePorts.Side taken = stub.getFrom() != null ? stub.getFrom() : stub.getTo();

            here.add(new TileAnnotation.Trace(null,
                line.getFrom() == taken ? line.getTo() : line.getFrom(), true, line.isManualOnly()));
        }
    }

    /** Whether a square's lines already show this one: the same two sides either way round, or a stub of one. */
    private static boolean alreadyDrawn(List<TileAnnotation.Trace> here,
        TileAnnotation.Trace line)
    {
        for (TileAnnotation.Trace old : here)
        {
            boolean same = (old.getFrom() == line.getFrom() && old.getTo() == line.getTo())
                || (old.getFrom() == line.getTo() && old.getTo() == line.getFrom());

            boolean stubOfIt = (line.getFrom() == null || line.getTo() == null) && touches(old, line);

            if (same || stubOfIt) return true;
        }

        return false;
    }

    /** Whether two lines in one square share a side. */
    private static boolean touches(TileAnnotation.Trace a,
        TileAnnotation.Trace b)
    {
        return (a.getFrom() != null && (a.getFrom() == b.getFrom() || a.getFrom() == b.getTo()))
            || (a.getTo() != null && (a.getTo() == b.getFrom() || a.getTo() == b.getTo()));
    }

    /** Keeps the best answer of a square's copies, can go over by hand over not now, as the table files a station. */
    static void settle(Map<TileKey, Status> best, TileKey square, Status status)
    {
        Status had = best.get(square);

        if (had == null || status.compareTo(had) < 0) best.put(square, status);
    }

    /**
     * How many findings would stop this setup being built at all: the list the findings box shows, counted, since
     * blocking findings are the cause of a train that cannot go anywhere.
     */
    private int countBlockingFindings()
    {
        int count = 0;

        for (AutonomyChecks.Finding finding : editor.session.checks().check())
        {
            if (finding.getSeverity() == AutonomyChecks.Severity.ERROR) count++;
        }

        return count;
    }

    /**
     * How many stations the running setup holds at all, counted from the running layout rather than the store: the
     * store can hold a station the last build refused, and the question is why the train in front of the user is not
     * moving now.
     */
    private static int countStations(Layout layout)
    {
        int count = 0;

        for (Point point : layout.getPoints())
        {
            if (point.isDestination()) count++;
        }

        return count;
    }

    /**
     * And how many of those a train may actually be SENT to - a station can be a place trains stop
     * without being a place autonomy chooses.
     */
    private static int countDestinations(Layout layout)
    {
        int count = 0;

        for (Point point : layout.getPoints())
        {
            // The rule, asked rather than spelled out again.
            if (layout.isSendableDestination(point)) count++;
        }

        return count;
    }

    /**
     * What the train is standing on, for a report that has nothing else to say.  The block matters only here: every
     * station sharing a block with the train is skipped before it is given a reason, so with one block holding all the
     * platforms the considered list comes back empty and nothing says why.
     */
    private static String describeBlock(Point standing)
    {
        if (standing == null) return "?";

        return standing.getBlock() == null ? standing.getName() : String.valueOf(standing.getBlock());
    }

    /**
     * A line warning that this answer is about the SAVED setup, when there are edits that are not in it; only then,
     * since a caveat printed every time is a caveat nobody reads.
     *
     * @return the warning, or an empty string when the setup is saved
     */
    private String unsavedWarning()
    {
        return editor.session != null && editor.session.isDirty()
            ? "<br><br>" + escape(I18n.t("autosetup.ui.whyUnsaved")) : "";
    }

    @Override
    protected Object settledLock()
    {
        return whySettled;
    }

    /** Counted, not coalesced: every ask started is its own question until its worker gives it up. */
    @Override
    protected boolean outstanding()
    {
        return whyWorking.get() > 0;
    }

    @Override
    protected void giveUp()
    {
        whyWorking.decrementAndGet();
    }

    /** Says why the train here is not moving; off the event thread (OB-192), as it takes the Layout's monitor. */
    void applyWhy(TileKey tile, LayoutDiagramComponent component)
    {
        Layout layout = editor.layoutSource == null ? null : editor.layoutSource.get();

        if (layout == null)
        {
            editor.say(editor.hint, I18n.t("autosetup.ui.whyNoLayout"));
            return;
        }

        if (component == null || !component.isFeedback())
        {
            editor.say(editor.hint, I18n.t("autosetup.ui.labelPointNotStation"));
            return;
        }

        // Captured on the event thread, which owns the setup.
        StationIndex index = editor.session.getStationIndex();

        // And the edge names the routes are drawn by, from the setup this thread edits: kept until the next edit.
        if (editor.whySetup == null || editor.whySetup.reducer != editor.session.getReducer()) editor.whySetup = new WhySetup(editor.session);

        final WhySetup setup = editor.whySetup;

        editor.lastWhyTile = tile;

        // Said now, as the answer lands a beat later.
        editor.say(editor.hint, I18n.t("autolayout.ui.whyWorking"));

        // Numbered, so `paintWhy` drops any answer but the latest.
        long asked = editor.whyAsked.incrementAndGet();

        whyWorking.incrementAndGet();

        try
        {
            editor.WhyRenderer.execute(() -> workOutWhy(asked, layout, index, setup, tile));
        }
        catch (RuntimeException refused)
        {
            // Counted down before rethrowing, so `awaitWhy` cannot wait for nothing.
            settle();

            throw refused;
        }
    }

    /** Works the answer out off the event thread and hands it back to paint; a stale `asked` is discarded. */
    private void workOutWhy(long asked, Layout layout,
        StationIndex index, WhySetup setup, TileKey tile)
    {
        try
        {
            WhyAnswer answer;

            try
            {
                answer = composeWhy(layout, index, setup, tile);
            }
            catch (RuntimeException failed)
            {
                // Said, not swallowed, or "Working out the reasons..." stays for ever.
                answer = new WhyAnswer(String.valueOf(failed.getMessage()), false, null);
            }

            WhyAnswer painted = answer;

            SwingUtilities.invokeLater(() -> paintWhy(asked, painted));
        }
        finally
        {
            settle();
        }
    }

    /** Paints the worker's answer, on the event thread; only the latest ask's answer (`asked`) paints. */
    private void paintWhy(long asked, WhyAnswer answer)
    {
        if (asked != editor.whyAsked.get()) return;

        if (answer.drawn != null)
        {
            editor.traces.clear();
            editor.traces.putAll(answer.drawn);
        }

        if (answer.marks != null)
        {
            editor.whyMarks.clear();
            editor.whyMarks.putAll(answer.marks);
        }

        editor.answer(answer.message, answer.rich);

        editor.refresh();
    }

    /**
     * For a test, off the event thread: waits for every started ask's answer, not its paint; true when none is left.
     */
    boolean awaitWhy(long millis)
    {
        return awaitSettled(millis);
    }

    /** What a why ask needs of the setup, read on the event thread for the worker. */
    static final class WhySetup
    {
        /** The setup's edge names to the reduced edges they were built from, to draw the router's routes. */
        final Map<String, GraphReducer.ReducedEdge> edgesByName;

        /** The reduction they were read from. */
        final GraphReducer reducer;

        private WhySetup(AutonomySession session)
        {
            this.reducer = session.getReducer();
            this.edgesByName = reducer == null ? Collections.emptyMap() : session.builder(null).edgesByName();
        }
    }

    /** What one why ask worked out, a message and lines to draw: finished before the event thread sees it. */
    static final class WhyAnswer
    {
    /** The report, mark-up included when `rich`. */
        private final String message;

        private final boolean rich;

        /** The lines to lay on the diagram, or null to leave what is drawn. */
        private final Map<TileKey, List<TileAnnotation.Trace>> drawn;

        /** The marks for the train's square and the stations (FR-159), or null to leave what is marked. */
        private final Map<TileKey, TileAnnotation.ToolMark> marks;

        WhyAnswer(String message, boolean rich, Map<TileKey,
            List<TileAnnotation.Trace>> drawn)
        {
            this(message, rich, drawn, null);
        }

        WhyAnswer(String message, boolean rich, Map<TileKey,
            List<TileAnnotation.Trace>> drawn,
            Map<TileKey, TileAnnotation.ToolMark> marks)
        {
            this.message = message;
            this.rich = rich;
            this.drawn = drawn;
            this.marks = marks;
        }
    }

    /** Asks whether a train could get from one sensor to another and draws the route, off the shared reduction. */
    void applyTest(TileKey tile, LayoutDiagramComponent component)
    {
        if (component == null || !component.isFeedback())
        {
            editor.say(editor.hint, I18n.t("autosetup.ui.labelPointNotStation"));
            return;
        }

        if (editor.testFrom == null)
        {
            editor.testFrom = tile;
            editor.traces.clear();
            editor.waitFor(I18n.t("autosetup.ui.promptTestDestination"));
            return;
        }

        if (editor.testFrom.equals(tile))
        {
            editor.say(editor.hint, I18n.t("autosetup.ui.testSameTile"));
            return;
        }

        // Autonomy's route each way, else one only a hand send can take, drawn purple (FR-221)
        Map<TileKey, Set<org.traincontrol.automationui.TilePorts.Side>> arrivals = editor.session.checks().startingArrivals();

        List<GraphReducer.ReducedEdge> there = editor.session.testPathForAutonomy(editor.testFrom, tile, arrivals);
        List<GraphReducer.ReducedEdge> back = editor.session.testPathForAutonomy(tile, editor.testFrom, arrivals);

        boolean thereByHand = there == null && (there = editor.session.testPath(editor.testFrom, tile, arrivals)) != null;
        boolean backByHand = back == null && (back = editor.session.testPath(tile, editor.testFrom, arrivals)) != null;

        editor.traces.clear();

        trace(editor.traces, there, editor.testFrom, true, thereByHand);
        trace(editor.traces, back, tile, false, backByHand);

        // A shut square binds every tier; a purple leg says why autonomy would not take it.
        Set<String> notes = new LinkedHashSet<>();

        if (editor.session.guards().shutTiles().contains(tile)) notes.add(I18n.f("autosetup.ui.testSquareIsOutOfService", editor.describeTile(tile)));

        if (thereByHand || backByHand) notes.add(I18n.t("autosetup.ui.testColorLegend"));

        // On every known railway a purple leg ends at a station left alone (D184).
        Set<TileKey> leftAlone = editor.session.stations().manualOnlyStations();

        if (thereByHand && leftAlone.contains(tile)) notes.add(I18n.f("autosetup.ui.testNotAnAutoDestination", editor.describeTile(tile)));
        if (backByHand && leftAlone.contains(editor.testFrom)) notes.add(I18n.f("autosetup.ui.testNotAnAutoDestination", editor.describeTile(editor.testFrom)));

        StringBuilder said = new StringBuilder();

        for (String note : notes) said.append("<br>").append(escape(note));

        // Named: the sensors it calls at say where it went.
        editor.answer(I18n.f("autosetup.ui.testBothWays",
            escape(editor.describeTile(editor.testFrom)), escape(editor.describeTile(tile)),
            leg(there), escape(via(there)), leg(back), legColor(thereByHand, true), legColor(backByHand, false)) + said,
            true);

        editor.lastTestFrom = editor.testFrom;
        editor.lastTestTo = tile;

        editor.testFrom = null;
    }

    static String escape(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;");
    }

    private String leg(List<GraphReducer.ReducedEdge> run)
    {
        return run == null ? I18n.t("autosetup.ui.testLegBlocked")
            : I18n.f("autosetup.ui.testLegReachable", run.size());
    }

    /** The color a tested leg is drawn in, as `trace` draws it: purple where only a hand send takes it. */
    private String legColor(boolean byHand, boolean forward)
    {
        return I18n.t(byHand ? "autosetup.ui.testColorPurple"
            : forward ? "autosetup.ui.testColorYellow" : "autosetup.ui.testColorAmber");
    }

    /** Lays one leg of a route onto the squares it crosses, into the given map; `manualOnly` draws it purple. */
    void trace(Map<TileKey,
        List<TileAnnotation.Trace>> into,
        List<GraphReducer.ReducedEdge> run,
        TileKey from, boolean forward, boolean manualOnly)
    {
        if (run == null) return;

        // The squares in order: each edge carries the track between its Points, which go back between them.
        List<TileKey> seq = new ArrayList<>();
        seq.add(from);

        for (GraphReducer.ReducedEdge edge : run)
        {
            for (GraphReducer.TileStep step : edge.getPath()) seq.add(step.getTile());

            seq.add(edge.getEnd());
        }

        for (int i = 0; i < seq.size(); i++)
        {
            TileKey at = seq.get(i);

            // Which way the line enters and leaves; null at the run's ends, where it stops mid-square.
            TilePorts.Side in = i == 0 ? null : towards(at, seq.get(i - 1));

            TilePorts.Side out = i == seq.size() - 1 ? null : towards(at, seq.get(i + 1));

            List<TileAnnotation.Trace> here = into.get(at);

            if (here == null)
            {
                here = new ArrayList<>();
                into.put(at, here);
            }

            here.add(new TileAnnotation.Trace(in, out, forward, manualOnly));
        }
    }

    /** Which side of one square faces another, or null when not neighbors (a jump through a link). */
    private TilePorts.Side towards(TileKey from, TileKey to)
    {
        return TileGraph.gridSideTowards(from, to);
    }

    /** The sensors a route calls at, in order, ends excluded, so a disputed route can be checked. */
    private String via(List<GraphReducer.ReducedEdge> run)
    {
        if (run == null || run.size() < 2) return "";

        List<String> names = new ArrayList<>();

        for (int i = 0; i < run.size() - 1; i++) names.add(editor.describeTile(run.get(i).getEnd()));

        // The space is here because Properties strips a value's leading whitespace.
        return " " + I18n.f("autosetup.ui.testVia", String.join(", ", names));
    }
}
