package support;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.GraphReducer;
import org.traincontrol.automationui.TileGraph.TileKey;

/**
 * The tiles a session's reduction knows, and one length given to all of them, for a test that needs a measured railway.
 */
public final class TileLengths
{
    private TileLengths()
    {
    }

    /** The tiles along the reduction's edges, in path order: not the points' own squares. */
    public static Set<TileKey> onTheEdges(AutonomySession session)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (GraphReducer.ReducedEdge edge : session.getReducer().getEdges())
        {
            for (GraphReducer.TileStep step : edge.getPath())
            {
                if (step.getTile() != null) out.add(step.getTile());
            }
        }

        return out;
    }

    /**
     * Gives every tile the reduction knows, the points' and the edges', this length.  Collected first and written
     * together: writing re-derives the reduction, whose collections must not be walked meanwhile.
     */
    public static void measureEveryTileAs(AutonomySession session, int units)
    {
        Map<TileKey, Integer> lengths = new LinkedHashMap<>();

        for (TileKey tile : everyTile(session)) lengths.put(tile, units);

        session.lengths().setTileLengths(lengths);
    }

    /** Every tile the reduction knows: the points' own squares and those along the edges. */
    public static Set<TileKey> everyTile(AutonomySession session)
    {
        Set<TileKey> out = new LinkedHashSet<>(session.getReducer().getPoints().keySet());

        out.addAll(onTheEdges(session));

        return out;
    }

    /**
     * Only `live-snapshot`'s three tight squares measured, at this length, and nothing else on the railway: 22,7 is the
     * last unswitched square before BottomMainPost, and the other two are the same before BottomMainB and BottomMainC.
     */
    public static void measureOnlyTheTightSquares(AutonomySession session, int units)
    {
        session.lengths().clearEveryTileLength();

        Map<TileKey, Integer> lengths = new LinkedHashMap<>();

        for (int[] at : new int[][] {{22, 7}, {19, 12}, {14, 13}}) lengths.put(new TileKey("1 - Main", at[0], at[1]), units);

        session.lengths().setTileLengths(lengths);
    }

    /** The square a place id names, `page:x,y` or, on a double curve or an overpass, `page:x,y/road`; null for neither. */
    public static TileKey squareOf(String place)
    {
        return AutonomyCompanionStore.parseTileKey(place.split("/")[0]);
    }
}
