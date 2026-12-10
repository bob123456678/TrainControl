package org.traincontrol.gui.util;

/** What asking about a route's conflict came back with; "nothing to confirm" must not become a full override. */
public enum RouteConflict
{
    NOTHING_TO_CONFIRM,

    OVERRIDE,

    REFUSED
}
