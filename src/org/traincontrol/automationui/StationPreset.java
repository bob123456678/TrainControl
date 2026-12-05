package org.traincontrol.automationui;

import org.traincontrol.automationui.TileGraph.TileKey;

/**
 * Station Settings' shortcuts (FR-176): each names one combination of the two boxes, May choose this station and
 * Changing direction, and nothing else.  Off is an s88 square that is no station (MT-917), whose May choose is grayed,
 * so neither set nor read.  Terminus and Parking are stations trains must stop at (MT-1017); Parking is a Terminus full
 * autonomy never chooses (FR-235).
 */
public enum StationPreset
{
    STATION("autosetup.ui.presetStation", "autosetup.ui.presetStationTip", true, true, true, false, false),
    TERMINUS("autosetup.ui.presetTerminus", "autosetup.ui.presetTerminusTip", true, false, true, false, true),
    PARKING("autosetup.ui.presetParking", "autosetup.ui.presetParkingTip", true, false, false, false, true),
    REVERSING_POINT("autosetup.ui.presetReversingPoint", "autosetup.ui.presetReversingPointTip", true, true, false, true,
        false),
    OFF("autosetup.ui.presetOff", "autosetup.ui.presetOffTip", false, true, null, false, false);

    /** The message keys of its button and tooltip. */
    public final String labelKey;
    /** The tooltip's key. */
    public final String tipKey;
    /** Trains stop here. */
    public final boolean stops;
    /** Trains run through. */
    public final boolean runsThrough;
    /** May choose this station, or null where the preset leaves it alone. */
    public final Boolean fullAutonomy;
    /** Trains may change direction here. */
    public final boolean may;
    /** Trains must change direction here. */
    public final boolean must;

    StationPreset(String labelKey, String tipKey, boolean stops, boolean runsThrough, Boolean fullAutonomy, boolean may,
        boolean must)
    {
        this.labelKey = labelKey;
        this.tipKey = tipKey;
        this.stops = stops;
        this.runsThrough = runsThrough;
        this.fullAutonomy = fullAutonomy;
        this.may = may;
        this.must = must;
    }

    /** The preset this square's settings match, however they got there, or null. */
    public static StationPreset matching(AutonomySession session, TileKey tile)
    {
        StationBoxes boxes = StationBoxes.of(session, tile);

        boolean must = session.isMustTurnAround(tile);
        boolean may = session.isTurnAround(tile) && !must;

        for (StationPreset preset : values())
        {
            if (preset.stops == boxes.stops && preset.runsThrough == boxes.runsThrough && preset.may == may
                && preset.must == must
                && (preset.fullAutonomy == null || preset.fullAutonomy == session.isAutoDestination(tile)))
            {
                return preset;
            }
        }

        return null;
    }
}
