package org.traincontrol.gui.autonomyeditor;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.StationBoxes;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;

/**
 * What each (i) on Station Settings and its Train tab says (FR-111): what the setting means now and what changing it
 * does, from the value it has.  Dynamic information, so FR-168's off switch leaves these on.
 */
final class StationFlyovers
{
    private StationFlyovers()
    {
    }

    /** "Now" and "If you change it", as one tooltip. */
    static String nowThenChange(String now, String change)
    {
        return "<html><body style='width: 300px'><b>" + I18n.t("autosetup.ui.flyNow") + "</b> " + TooltipText.escaped(now)
            + "<br><b>" + I18n.t("autosetup.ui.flyChange") + "</b> " + TooltipText.escaped(change) + "</body></html>";
    }

    static String stops(boolean on)
    {
        return on ? nowThenChange(I18n.t("autosetup.ui.flyStopOnNow"), I18n.t("autosetup.ui.flyStopOnChange"))
            : nowThenChange(I18n.t("autosetup.ui.flyStopOffNow"), I18n.t("autosetup.ui.flyStopOffChange"));
    }

    static String through(StationBoxes boxes, boolean must)
    {
        if (!boxes.runsThrough)
        {
            return nowThenChange(I18n.t(boxes.stops ? "autosetup.ui.flyThroughOffStopsNow" : "autosetup.ui.flyThroughOffNow"),
                I18n.t("autosetup.ui.flyThroughOffChange"));
        }

        // On a station, unticking it makes every trip end here first (stop-only)
        return nowThenChange(I18n.t(must ? "autosetup.ui.flyThroughMustNow" : "autosetup.ui.flyThroughOnNow"),
            I18n.t(boxes.stops ? "autosetup.ui.flyThroughOnStopsChange" : "autosetup.ui.flyThroughOnChange"));
    }

    static String fullAutonomy(boolean on)
    {
        return on ? nowThenChange(I18n.t("autosetup.ui.flyAutoOnNow"), I18n.t("autosetup.ui.flyAutoOnChange"))
            : nowThenChange(I18n.t("autosetup.ui.flyAutoOffNow"), I18n.t("autosetup.ui.flyAutoOffChange"));
    }

    static String maxLength(int length)
    {
        return nowThenChange(length == 0 ? I18n.t("autosetup.ui.flyMaxAnyNow") : I18n.f("autosetup.ui.flyMaxNow", length),
            I18n.t("autosetup.ui.flyMaxChange"));
    }

    /** @param open the names of the sides trains may arrive by, of `all` */
    static String arrivals(List<String> open, List<String> all)
    {
        if (all.isEmpty()) return nowThenChange(I18n.t("autosetup.ui.flyArriveNoneNow"), I18n.t("autosetup.ui.flyArriveNoneChange"));

        if (all.size() < 2) return nowThenChange(I18n.t("autosetup.ui.flyArriveOneNow"), I18n.t("autosetup.ui.flyArriveOneChange"));

        if (open.size() == all.size())
        {
            return nowThenChange(I18n.f("autosetup.ui.flyArriveAllNow", String.join(", ", all)), I18n.t("autosetup.ui.flyArriveAllChange"));
        }

        List<String> shut = new java.util.ArrayList<>(all);

        shut.removeAll(open);

        return nowThenChange(I18n.f("autosetup.ui.flyArriveSomeNow", String.join(", ", open), String.join(", ", shut)),
            I18n.f("autosetup.ui.flyArriveSomeChange", String.join(", ", shut)));
    }

    static String exitGuard(String signals)
    {
        return signals == null ? nowThenChange(I18n.t("autosetup.ui.flyExitNoneNow"), I18n.t("autosetup.ui.flyExitNoneChange"))
            : nowThenChange(I18n.f("autosetup.ui.flyExitNow", signals), I18n.t("autosetup.ui.flyExitChange"));
    }

    static String entryGuard(String signals)
    {
        return signals == null ? nowThenChange(I18n.t("autosetup.ui.flyEntryNoneNow"), I18n.t("autosetup.ui.flyEntryNoneChange"))
            : nowThenChange(I18n.f("autosetup.ui.flyEntryNow", signals), I18n.t("autosetup.ui.flyEntryChange"));
    }

    /** The (i) line of May depart: what the dropdown says, and why it is grayed (or null). */
    static String depart(String direction, String why)
    {
        return nowThenChange(I18n.f("autosetup.ui.flyDepartNow", direction),
            why != null ? why : I18n.t("autosetup.ui.flyDepartChange"));
    }

    static String turning(boolean may, boolean must)
    {
        String never = I18n.t("autosetup.ui.flyTurnNever");
        String mayText = I18n.t("autosetup.ui.flyTurnMay");
        String mustText = I18n.t("autosetup.ui.flyTurnMust");

        if (must) return nowThenChange(mustText, never + "  " + mayText);

        return may ? nowThenChange(mayText, never + "  " + mustText) : nowThenChange(never, mayText + "  " + mustText);
    }

    static String priority(int priority)
    {
        return nowThenChange(priority == 0 ? I18n.t("autosetup.ui.flyPriorityNoneNow") : I18n.f("autosetup.ui.flyPriorityNow", priority),
            I18n.t("autosetup.ui.flyPriorityChange"));
    }

    static String speed(int percent)
    {
        return nowThenChange(I18n.f("autosetup.ui.flySpeedNow", percent), I18n.t("autosetup.ui.flySpeedChange"));
    }

    /** `passing` is `keptOut`'s. */
    static String whichTrains(AutonomySession.WhichTrains which, int listed, String passing)
    {
        switch (which)
        {
            case BLACKLIST:
                return nowThenChange(I18n.f("autosetup.ui.flyBlackNow", listed) + "  " + passing,
                    I18n.t("autosetup.ui.flyBlackChange"));

            case WHITELIST:
                return nowThenChange(I18n.f("autosetup.ui.flyWhiteNow", listed) + "  " + passing,
                    I18n.t("autosetup.ui.flyWhiteChange"));

            default:
                return nowThenChange(I18n.t("autosetup.ui.flyAllNow"), I18n.t("autosetup.ui.flyAllChange") + "  " + passing);
        }
    }

    /** Allowed trains set per side (FR-260); a square that isn't a station heeds only Run through. */
    static String whichBySide(boolean station)
    {
        String now = I18n.t("autosetup.ui.flyWhichBySide");
        return nowThenChange(station ? now : now + "  " + I18n.t("autosetup.ui.flyWhichBySideTrack"),
            I18n.t("autosetup.ui.flyWhichBySideChange"));
    }

    /**
     * What a list does to a train kept out of these squares, a line for each kind among them (OB-483): it may run
     * through a station that trains run through, and never through any other square.
     */
    static String keptOut(AutonomySession session, List<TileKey> squares)
    {
        Set<String> lines = new LinkedHashSet<>();

        for (TileKey each : squares)
        {
            StationBoxes boxes = StationBoxes.of(session, each);

            lines.add(I18n.t(!session.getStore().isStation(each) ? "autosetup.ui.flyWhichTrack"
                : boxes.stops && boxes.runsThrough && !session.stations().isMustTurnAround(each) ? "autosetup.ui.flyWhichStation"
                : "autosetup.ui.flyWhichStop"));
        }

        return String.join("  ", lines);
    }

    static String unavailable(String names)
    {
        return nowThenChange(names == null ? I18n.t("autosetup.ui.flyBlockNoneNow") : I18n.f("autosetup.ui.flyBlockNow", names),
            I18n.t("autosetup.ui.flyBlockChange"));
    }

    static String active(String train, boolean on)
    {
        return on ? nowThenChange(I18n.f("autosetup.ui.flyActiveOnNow", train), I18n.t("autosetup.ui.flyActiveOnChange"))
            : nowThenChange(I18n.f("autosetup.ui.flyActiveOffNow", train), I18n.t("autosetup.ui.flyActiveOffChange"));
    }

    static String facing(String train)
    {
        return nowThenChange(I18n.f("autosetup.ui.flyFacingNow", train), I18n.t("autosetup.ui.flyFacingChange"));
    }

    static String arrivedFrom()
    {
        return nowThenChange(I18n.t("autosetup.ui.flyArrivedNow"), I18n.t("autosetup.ui.flyArrivedChange"));
    }

    static String tail()
    {
        return nowThenChange(I18n.t("autosetup.ui.flyTailNow"), I18n.t("autosetup.ui.flyTailChange"));
    }

    /** A train row's (i) where the row has no answer: what the row is, then why it is empty now (OB-429). */
    static String unanswered(String means, String now)
    {
        return "<html><body style='width: 300px'>" + TooltipText.escaped(means) + "<br><b>"
            + I18n.t("autosetup.ui.flyNow") + "</b> " + TooltipText.escaped(now) + "</body></html>";
    }

    /** The same where no train stands here. */
    static String noTrain(String meansKey)
    {
        return unanswered(I18n.t(meansKey), I18n.t("autosetup.ui.flyNoTrain"));
    }
}
