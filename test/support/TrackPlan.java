package support;

import org.traincontrol.automation.Layout;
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

    public Layout layout()
    {
        return layout;
    }
}
