package org.traincontrol.automation;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** One trip of one train, from the claim on its route to its end; others read it without a lock. */
final class Trip
{
    final List<Edge> path;
    final Layout.ReversalPolicy reversals;

    // Still locking its route; false from the hand-over, once activeLocomotives holds the train
    volatile boolean claimed = true;
    // Where its train stands from the lock to the hand-over, else null: what a failure gives back (OB-631)
    Point unrunAt;

    // The points reached, its start first; null until the hand-over
    volatile List<Point> milestones;

    // Finished with, tail and all; atomic routes hold their locks to the end all the same
    final Set<Edge> cleared = ConcurrentHashMap.newKeySet();

    // Of those, the ones given back already: the unlock must not give them back again
    final Set<Edge> releasedEarly = ConcurrentHashMap.newKeySet();

    // Where it last turned part way, for a failure that stops it there (OB-493)
    Point turnedAt;

    Trip(List<Edge> path, Layout.ReversalPolicy reversals)
    {
        this.path = path;
        this.reversals = reversals;
    }
}
