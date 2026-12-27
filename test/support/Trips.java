package support;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;

/**
 * A railway's record of a train's trip (`Trip`), for a claim that writes in it what a run would have, or asks how far it
 * is.  The edges are its own live lists, one entry for each pass; a train on no trip is given one that has set off.
 */
public final class Trips
{
    private Trips()
    {
    }

    /** The edges the train has finished with, tail and all. */
    public static List<Edge> cleared(Layout layout, Locomotive train)
    {
        return edges(layout, train, "cleared");
    }

    /** Of those, the edges it has given back already. */
    public static List<Edge> releasedEarly(Layout layout, Locomotive train)
    {
        return edges(layout, train, "releasedEarly");
    }

    /** Records the claim on a route with its reversal answer, and locks nothing. */
    public static void claim(Layout layout, Locomotive train, List<Edge> path, Layout.ReversalPolicy reversals)
    {
        try
        {
            Constructor<?> made = type().getDeclaredConstructor(List.class, Layout.ReversalPolicy.class);

            made.setAccessible(true);
            all(layout).put(train, made.newInstance(path, reversals));
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Drops the claim, as the hand-over does; `reached` is the points passed, or null. */
    public static void setOff(Layout layout, Locomotive train, List<Point> reached)
    {
        try
        {
            Reflect.set(type(), all(layout).get(train), "milestones", reached);
            Reflect.set(type(), all(layout).get(train), "claimed", false);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Whether the train is on a trip that is still locking its route. */
    public static boolean isClaimed(Layout layout, Locomotive train)
    {
        try
        {
            Object trip = all(layout).get(train);

            return trip != null && (boolean) Reflect.get(type(), trip, "claimed");
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Whether this send waits for the station to confirm the switches of its route. */
    public static boolean isBeingChecked(Thread send)
    {
        return send.getState() == Thread.State.TIMED_WAITING
            && Arrays.stream(send.getStackTrace()).anyMatch(at -> "validatePathActuation".equals(at.getMethodName()));
    }

    /** The railway's own map of trips. */
    @SuppressWarnings("unchecked")
    public static Map<Locomotive, Object> all(Layout layout) throws ReflectiveOperationException
    {
        return (Map<Locomotive, Object>) Reflect.get(Layout.class, layout, "trips");
    }

    private static Class<?> type() throws ClassNotFoundException
    {
        return Class.forName("org.traincontrol.automation.Trip");
    }

    @SuppressWarnings("unchecked")
    private static List<Edge> edges(Layout layout, Locomotive train, String which)
    {
        try
        {
            if (!all(layout).containsKey(train))
            {
                claim(layout, train, Collections.emptyList(), null);
                setOff(layout, train, null);
            }

            return (List<Edge>) Reflect.get(type(), all(layout).get(train), which);
        }
        catch (ReflectiveOperationException e)
        {
            throw new AssertionError(e);
        }
    }

    /** The operator's one fixed answer about turning, asked about this point alone; null: wherever the railway asks. */
    public static Layout.ReversalPolicy answering(boolean turn, Point askedAbout)
    {
        return new Layout.ReversalPolicy()
        {
            @Override
            public boolean shouldReverse(Locomotive train, Point at)
            {
                return turn;
            }

            @Override
            public boolean asksAbout(Point at)
            {
                return askedAbout == null ? Layout.ReversalPolicy.super.asksAbout(at) : at == askedAbout;
            }
        };
    }
}
