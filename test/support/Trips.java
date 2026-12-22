package support;

import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;

/**
 * What a railway has recorded of a train's trip (`Trip`), its own live sets, for a claim that writes in them what a run
 * would have.  A train on no trip is given an empty one.
 */
public final class Trips
{
    private Trips()
    {
    }

    /** The edges the train has finished with, tail and all. */
    public static Set<Edge> cleared(Layout layout, Locomotive train)
    {
        return edges(layout, train, "cleared");
    }

    /** Of those, the edges it has given back already. */
    public static Set<Edge> releasedEarly(Layout layout, Locomotive train)
    {
        return edges(layout, train, "releasedEarly");
    }

    @SuppressWarnings("unchecked")
    private static Set<Edge> edges(Layout layout, Locomotive train, String which)
    {
        try
        {
            Class<?> type = Class.forName("org.traincontrol.automation.Trip");
            Map<Locomotive, Object> trips = (Map<Locomotive, Object>) Reflect.get(Layout.class, layout, "trips");

            if (!trips.containsKey(train))
            {
                Constructor<?> made = type.getDeclaredConstructor();

                made.setAccessible(true);
                trips.put(train, made.newInstance());
            }

            return (Set<Edge>) Reflect.get(type, trips.get(train), which);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }
}
