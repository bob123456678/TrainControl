package org.traincontrol.automation;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A train's trip, claim to end; others read it unlocked. */
final class Trip
{
    final List<Edge> path;
    final Layout.ReversalPolicy reversals;

    // Until the hand-over
    volatile boolean claimed = true;
    // Null till then
    volatile List<Point> milestones;

    // Where it stands, locked but not under way (OB-631)
    Point unrunAt;

    // Its tail passed
    final Set<Edge> cleared = ConcurrentHashMap.newKeySet();

    // Of those, given back
    final Set<Edge> releasedEarly = ConcurrentHashMap.newKeySet();

    // For a failure (OB-493)
    Point turnedAt;

    Trip(List<Edge> path, Layout.ReversalPolicy reversals)
    {
        this.path = path;
        this.reversals = reversals;
    }
}
