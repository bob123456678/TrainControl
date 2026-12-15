package org.traincontrol.automationui;

import org.traincontrol.automationui.TileGraph.TileKey;

/** Station Settings' two section boxes as the setup says them (FR-111): neither is Nothing Can Pass. */
public final class StationBoxes
{
    /** Trains can stop here. */
    public final boolean stops;

    /** Trains can pass through. */
    public final boolean runsThrough;

    private StationBoxes(boolean stops, boolean runsThrough)
    {
        this.stops = stops;
        this.runsThrough = runsThrough;
    }

    /** The two boxes as this square has them. */
    public static StationBoxes of(AutonomySession session, TileKey tile)
    {
        // Stored only when off: an old station reads both on, an old out-of-service square both off
        if (Boolean.FALSE.equals(session.stations().getPointProperty(tile, "active"))) return new StationBoxes(false, false);

        return new StationBoxes(session.getStore().isStation(tile), !session.stations().isStopOnly(tile));
    }
}
