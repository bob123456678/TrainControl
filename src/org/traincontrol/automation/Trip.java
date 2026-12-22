package org.traincontrol.automation;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** What one running trip has done, written by its own thread; the edges are read by others without a lock. */
final class Trip
{
    // Finished with, tail and all; atomic routes hold their locks to the end all the same
    final Set<Edge> cleared = ConcurrentHashMap.newKeySet();

    // Of those, the ones given back already: the unlock must not give them back again
    final Set<Edge> releasedEarly = ConcurrentHashMap.newKeySet();

    // Where it last turned part way, for a failure that stops it there (OB-493)
    Point turnedAt;
}
