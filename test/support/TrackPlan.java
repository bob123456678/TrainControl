package support;

import java.util.ArrayList;
import java.util.List;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * A hand-built railway: each point on the next fresh sensor from the first one given, in the order written, and each
 * rail measured as it is laid.
 */
public final class TrackPlan
{
    private final Layout layout;

    private final MarklinControlStation model;

    private int s88;

    private TrackPlan(Layout layout, MarklinControlStation model, int s88)
    {
        this.layout = layout;
        this.model = model;
        this.s88 = s88;
    }

    /** A plan on a new layout of the model's. */
    public static TrackPlan on(MarklinControlStation model, int s88)
    {
        return new TrackPlan(new Layout(model), model, s88);
    }

    /** A plan on a layout the caller has already set up. */
    public static TrackPlan on(Layout layout, MarklinControlStation model, int s88)
    {
        return new TrackPlan(layout, model, s88);
    }

    /** Destinations, a sensor each. */
    public TrackPlan stations(String... names) throws Exception
    {
        return points(true, names);
    }

    /** Points that are not destinations, a sensor each. */
    public TrackPlan plain(String... names) throws Exception
    {
        return points(false, names);
    }

    private TrackPlan points(boolean destination, String... names) throws Exception
    {
        for (String name : names) layout.createPoint(name, destination, model.newFeedback(s88++, null).getName());

        return this;
    }

    /** Points that are not destinations and have no sensor. */
    public TrackPlan unsensed(String... names) throws Exception
    {
        for (String name : names) layout.createPoint(name, false, null);

        return this;
    }

    /** Points on the sensor another point is on, each a place of its own. */
    public TrackPlan onTheSensorOf(String other, boolean destination, String... names) throws Exception
    {
        for (String name : names) layout.createPoint(name, destination, layout.getPoint(other).getS88());

        return this;
    }

    /** Stations that are copies of one square, a block and a sensor between them. */
    public TrackPlan square(String block, String... copies) throws Exception
    {
        String sensor = model.newFeedback(s88++, null).getName();

        for (String copy : copies) layout.createPoint(copy, true, sensor);

        return block(block, copies);
    }

    /** These points made copies of one square. */
    public TrackPlan block(String block, String... names)
    {
        for (String name : names) layout.getPoint(name).setBlock(block);

        return this;
    }

    /** A rail from start to end, unmeasured. */
    public TrackPlan rail(String start, String end) throws Exception
    {
        layout.createEdge(start, end);

        return this;
    }

    /** A rail from start to end of this length. */
    public TrackPlan rail(String start, String end, int length) throws Exception
    {
        layout.createEdge(start, end).setLength(length);

        return this;
    }

    /** A rail of this length that trains enter the end point by this side. */
    public TrackPlan rail(String start, String end, int length, String entrySide) throws Exception
    {
        rail(start, end, length);

        layout.getEdge(start, end).setEntrySide(entrySide);

        return this;
    }

    /** The rails of one road in turn, all entered by this side: place, length, place, length, place. */
    public TrackPlan road(String entrySide, Object... way) throws Exception
    {
        for (int i = 2; i < way.length; i += 2) rail((String) way[i - 2], (String) way[i], (Integer) way[i - 1], entrySide);

        return this;
    }

    /** An unmeasured rail from each of these points to the next. */
    public TrackPlan line(String... names) throws Exception
    {
        for (int i = 1; i < names.length; i++) rail(names[i - 1], names[i]);

        return this;
    }

    /** The route through these points in this order, over rails that are laid. */
    public static List<Edge> path(Layout layout, String... names)
    {
        List<Edge> path = new ArrayList<>();

        for (int i = 1; i < names.length; i++) path.add(layout.getEdge(names[i - 1], names[i]));

        return path;
    }

    /** A route's points in order with this between them, as "A>B>C"; null for no route. */
    public static String spelled(List<Edge> path, String between)
    {
        if (path == null) return null;

        StringBuilder out = new StringBuilder(path.get(0).getStart().getName());
        for (Edge edge : path) out.append(between).append(edge.getEnd().getName());

        return out.toString();
    }

    /** The finished railway, simulating its trains by itself and with no pauses. */
    public Layout simulated() throws Exception
    {
        Settle.simulate(layout);
        layout.setSimulate(true);

        return layout;
    }

    public Layout layout()
    {
        return layout;
    }

    /**
     * A rail over these squares in turn (name, what it measures, name, ...), as long as they are together.  Trains enter
     * its end by this side, or by none that is said (null).
     */
    public TrackPlan over(String start, String end, String entrySide, Object... squares) throws Exception
    {
        List<String> names = new ArrayList<>();
        List<Integer> lengths = new ArrayList<>();

        for (int i = 0; i < squares.length; i += 2)
        {
            names.add((String) squares[i]);
            lengths.add((Integer) squares[i + 1]);
        }

        rail(start, end, lengths.stream().mapToInt(Integer::intValue).sum(), entrySide);

        layout.getEdge(start, end).setPlaces(names, lengths);

        return this;
    }

    /** These points at this place on the grid, which says on what side of one point another lies. */
    public TrackPlan at(int x, int y, String... names)
    {
        for (String name : names)
        {
            layout.getPoint(name).setX(x);
            layout.getPoint(name).setY(y);
        }

        return this;
    }

    /** Two rails over the same metal, as the two legs of a switch are: each locks the other. */
    public TrackPlan crossing(String start, String end, String otherStart, String otherEnd)
    {
        Edge one = layout.getEdge(start, end);
        Edge other = layout.getEdge(otherStart, otherEnd);

        one.addLockEdge(other);
        other.addLockEdge(one);

        return this;
    }

    /** A train of this length standing at a point, with nothing recorded about how it came there. */
    public TrackPlan stands(Locomotive train, int length, String at)
    {
        train.setTrainLength(length);
        layout.getPoint(at).setLocomotive(train);

        return this;
    }

    /**
     * A train of this length standing at the last of these points, with what an arrival records: the side it came in by
     * and the rails it came over, through these points (none for a single point).
     */
    public TrackPlan arrived(Locomotive train, int length, String side, String... way)
    {
        String at = way[way.length - 1];

        stands(train, length, at);

        layout.getPoint(at).setArrivedFrom(side);

        if (way.length > 1) layout.getPoint(at).setArrivedAlong(path(layout, way));

        return this;
    }

    /** Every route the railway finds from one point to another, in the order it finds them, up to this many. */
    public static List<List<Edge>> routesBetween(Layout layout, Point from, Point to, int atMost) throws Exception
    {
        List<List<Edge>> found = new ArrayList<>();

        while (found.size() < atMost)
        {
            List<Edge> route = layout.bfs(from, to, found);

            if (route == null || route.isEmpty() || found.contains(route)) break;

            found.add(route);
        }

        return found;
    }
}
