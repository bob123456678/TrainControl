package org.traincontrol.automation;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A train's trip, claim to end; others read it unlocked. */
final class Trip
{
    final List<Edge> path;
    final Layout.ReversalPolicy reversals;

    List<Edge> roadBefore;

    // Until the hand-over
    volatile boolean claimed = true;
    // Null till then
    volatile List<Point> milestones;

    // Where it stands, locked but not under way (OB-631)
    Point unrunAt;

    // Its tail passed, by pass (OB-651)
    final List<Edge> cleared = new CopyOnWriteArrayList<>();

    // Given back
    final List<Edge> releasedEarly = new CopyOnWriteArrayList<>();

    // How many milestones it had when it last turned, or 0 (OB-493, OB-726)
    int turnedAt;

    Trip(List<Edge> path, Layout.ReversalPolicy reversals)
    {
        this.path = path;
        this.reversals = reversals;
    }

    /** Whether `passes` has every pass of it. */
    boolean isDoneWith(Edge e, List<Edge> passes)
    {
        return passes.contains(e) && Collections.frequency(passes, e) >= Collections.frequency(path, e);
    }
}
