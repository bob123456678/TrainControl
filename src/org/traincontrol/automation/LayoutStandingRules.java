package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.traincontrol.automation.StandingRules.Answer;
import org.traincontrol.automation.StandingRules.Cell;
import org.traincontrol.automation.StandingRules.Limit;
import org.traincontrol.automation.StandingRules.Row;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;

/**
 * The body of `LayoutExplanations.standingRulesAt` (FR-111): which copies of a square the build emitted, read with the clauses the
 * real doors ask (`isSendableDestination`, `autonomyMayEndAt`, `strandsATrainThatCannotReverse`, the start rules) and,
 * for ways on and out, the path search (`anyStandingRoute`), so it holds no rule of its own.  Occupancy is left out.  A
 * length or list limit turns a Yes into Some trains, or No for an empty whitelist (`limited`): for a trip ending here,
 * and, by its list alone, for one running through, turning on or starting from a square that is no station.  Takes no
 * lock, so one is made for each question.  With trains chosen, each Some trains is settled for them (`settled`).
 */
final class LayoutStandingRules
{
    private final Layout owner;
    private final LayoutExplanations explanations;

    /** The trains asked about, or none for any train. */
    private final List<Locomotive> trains;

    /** `mayEndAt`'s answers. */
    private final Map<Point, Boolean> endings = new HashMap<>();

    LayoutStandingRules(Layout owner, LayoutExplanations explanations, Collection<Locomotive> trains)
    {
        this.owner = owner;
        this.explanations = explanations;
        this.trains = new ArrayList<>(trains);
    }

    StandingRules at(List<Point> copies)
    {
        StandingRules rules = new StandingRules();

        Set<String> arrivals = arrivals(copies);
        // Nothing leads in: the three rows about arriving have no side, and each says so
        if (arrivals.isEmpty())
        {
            Cell none = cell(Answer.NO, "autolayout.rules.noWayIn");

            rules.put(Row.SENT_HERE, StandingRules.NO_SIDE, none, none);
            rules.put(Row.SENT_THROUGH, StandingRules.NO_SIDE, none, none);
            rules.put(Row.TURNED_ROUND, StandingRules.NO_SIDE, none, none);
        }

        for (String side : arrivals)
        {
            List<Point> landing = arrivingBy(copies, side);

            stopping(rules, copies, landing, side);
            passing(rules, landing, side);
            turning(rules, landing, side);
        }

        for (String side : exits(copies, arrivals)) leaving(rules, copies, side);

        // A way out the path search sends a train along
        for (Point copy : copies)
        {
            for (Edge out : owner.getNeighbors(copy))
            {
                if (owner.routes().anyStandingRoute(copy, end -> true, path -> path.get(0) == out))
                {
                    rules.wayOut(sideLeftBy(copy, out));
                }
            }
        }

        return rules;
    }

    /** How many lines each row's cells may draw for any trains (D367): the clauses below less the route searches. */
    Map<Row, Integer> lines(List<Point> copies)
    {
        List<Map<String, Set<Map<Limit, String>>>> may = new ArrayList<>();
        for (int i = 0; i < 2 * Row.values().length; i++) may.add(new HashMap<>());
        Cell yes = cell(Answer.YES, "autolayout.rules.mayStart");
        Cell turns = reversing("autolayout.rules.askedWhenSent");
        Set<String> arrivals = arrivals(copies);
        for (String side : arrivals)
        {
            Point terminus = null;
            Point reversing = null;
            boolean plain = false;
            for (Point copy : arrivingBy(copies, side))
            {
                boolean turning = copy.isTerminus() || copy.isReversing();
                if (copy.isDestination() && !isClosed(copies))
                {
                    may(may, Row.SENT_HERE, side, limited(copy.isTerminus() ? turns : yes, copy),
                        limited(explanations.strandsATrainThatCannotReverse(copy) ? turns : yes, copy));
                }
                if (copy.isActive() && !turning && hasAWayOut(copy) && !copy.isStopOnly())
                {
                    may(may, Row.SENT_THROUGH, side, limited(yes, copy, false), limited(yes, copy, false));
                }
                if (copy.isTerminus()) terminus = copy;
                else if (copy.isReversing()) reversing = copy;
                else plain |= hasAWayOut(copy);
            }
            Point turn = terminus != null ? terminus : reversing;
            if (turn == null || !turn.isActive() || !hasAWayOut(turn)) continue;
            if (terminus != null)
            {
                may(may, Row.TURNED_ROUND, side, limited(turns, terminus), limited(plain
                    || explanations.strandsATrainThatCannotReverse(terminus) ? turns : yes, terminus));
            }
            else if (!turn.isStopOnly()) may(may, Row.TURNED_ROUND, side, null, limited(yes, turn, false));
        }
        Set<String> exits = exits(copies, arrivals);
        for (String side : exits)
        {
            for (Point copy : copies)
            {
                boolean wayOut = false;
                for (Edge out : owner.getNeighbors(copy)) wayOut |= leavesBy(copy, out, side);
                if (wayOut && (copy.getCopyFacing() == null || copy.getCopyFacing().equals(side)))
                {
                    may(may, Row.SENT_FROM, side, yes, limited(yes, copy, false));
                }
            }
        }
        Map<Row, Integer> out = new EnumMap<>(Row.class);
        for (Row row : Row.values())
        {
            int lines = 1;
            for (int tier = 0; tier < 2; tier++)
            {
                Map<String, Set<Map<Limit, String>>> sides = may.get(2 * row.ordinal() + tier);
                Set<Map<Limit, String>> said = new HashSet<>();
                for (Set<Map<Limit, String>> each : sides.values()) said.addAll(each);
                int all = row == Row.SENT_FROM ? exits.size() : arrivals.size();
                lines = Math.max(lines, said.size() > 1 || sides.size() < all ? sides.size() : sides.size() - 1);
            }
            out.put(row, lines);
        }
        return out;
    }

    /** Notes the limits a side's cell may say, by autonomy and by hand, where it may say other than No. */
    private static void may(List<Map<String, Set<Map<Limit, String>>>> may, Row row, String side, Cell auto, Cell hand)
    {
        Cell[] tiers = {auto, hand};
        for (int tier = 0; tier < 2; tier++)
        {
            if (tiers[tier] != null && tiers[tier].getAnswer() != Answer.NO)
            {
                may.get(2 * row.ordinal() + tier).computeIfAbsent(side, s -> new HashSet<>()).add(tiers[tier].getLimits());
            }
        }
    }

    /** The sides trains come in by. */
    private Set<String> arrivals(List<Point> copies)
    {
        Set<String> out = new LinkedHashSet<>();
        for (Point copy : copies)
        {
            for (Edge in : incoming(copy)) out.add(sideOf(in));
        }
        return out;
    }

    /** The sides Sent From Here asks about. */
    private Set<String> exits(List<Point> copies, Set<String> arrivals)
    {
        Set<String> exits = new LinkedHashSet<>();
        for (Point copy : copies)
        {
            if (copy.getCopyFacing() != null) exits.add(copy.getCopyFacing());

            // A square's only copy has no facing: it leaves by the sides its edges leave by
            else for (Edge out : owner.getNeighbors(copy)) exits.add(sideLeftBy(copy, out));
        }
        // Track on a side no copy faces is a way out that was closed
        exits.addAll(arrivals);
        if (exits.isEmpty()) exits.add(StandingRules.NO_SIDE);
        if (exits.size() > 1) exits.remove(StandingRules.NO_SIDE);
        return exits;
    }

    /**
     * The side of its square a train leaves by along this edge, which the model does not keep (a one-Point square has
     * no facing): toward the first place the build says the edge runs over.  `NO_SIDE` where it does not say.
     */
    private static String sideLeftBy(Point copy, Edge out)
    {
        String from = copy.getSquare();
        String to = out.getPlaceIds().isEmpty() ? null : StandingTrains.tileOf(out.getPlaceIds().get(0));

        int colon = from == null || to == null ? -1 : from.lastIndexOf(':');

        if (colon < 0 || to.lastIndexOf(':') != colon || !to.startsWith(from.substring(0, colon + 1)))
        {
            return StandingRules.NO_SIDE;
        }

        try
        {
            String[] a = from.substring(colon + 1).split(",");
            String[] b = to.substring(colon + 1).split(",");

            int dx = Integer.parseInt(b[0].trim()) - Integer.parseInt(a[0].trim());
            int dy = Integer.parseInt(b[1].trim()) - Integer.parseInt(a[1].trim());

            if (Math.abs(dx) + Math.abs(dy) != 1) return StandingRules.NO_SIDE;

            // y grows southward on the diagram
            return dx > 0 ? "E" : dx < 0 ? "W" : dy > 0 ? "S" : "N";
        }
        catch (NumberFormatException | ArrayIndexOutOfBoundsException e)
        {
            return StandingRules.NO_SIDE;
        }
    }

    /** A train coming in by this side and ending its trip here. */
    private void stopping(StandingRules rules, List<Point> copies, List<Point> landing, String side)
    {
        if (isClosed(copies))
        {
            Cell closed = closed();

            rules.put(Row.SENT_HERE, side, closed, closed);

            return;
        }

        List<Point> stops = new ArrayList<>();

        for (Point copy : landing)
        {
            if (copy.isDestination()) stops.add(copy);
        }

        if (stops.isEmpty())
        {
            boolean aStation = false;

            for (Point copy : copies) aStation |= copy.isDestination() || owner.journeys().isABarredCopyOfAStation(copy);

            Cell no = cell(Answer.NO, aStation ? "autolayout.rules.arrivalsShut" : "autolayout.rules.notAStation");

            rules.put(Row.SENT_HERE, side, no, no);

            return;
        }

        rules.put(Row.SENT_HERE, side, stoppingChosen(stops), stoppingSent(stops));
    }

    private Cell stoppingChosen(List<Point> stops)
    {
        Cell best = null;

        for (Point stop : stops)
        {
            Cell here;

            if (!owner.isSendableDestination(stop))
            {
                // Autonomy's own reason, except a square it leaves alone, which is this window's tick
                here = stop.isAutoDestination() ? new Cell(Answer.NO, owner.explanations().whyBarredFromAutonomy(stop))
                    : cell(Answer.NO, "autolayout.rules.notChosen");
            }
            else if (!stop.isTerminus())
            {
                here = cell(Answer.YES, hasAWayOut(stop) ? "autolayout.rules.mayEndHere" : "autolayout.rules.mayEndHereStuck");
            }
            else if (mayEndAt(stop))
            {
                here = reversing("autolayout.rules.reversibleThatCanLeave");
            }
            else
            {
                here = cell(Answer.NO, "autolayout.rules.couldNotLeave");
            }

            best = better(best, limited(here, stop));
        }

        return best;
    }

    private Cell stoppingSent(List<Point> stops)
    {
        Cell best = null;

        for (Point stop : stops)
        {
            Cell here = explanations.strandsATrainThatCannotReverse(stop)
                ? reversing("autolayout.rules.reversibleOffered")
                : cell(Answer.YES, stop.isAutoDestination() ? "autolayout.rules.mayBeSentHere" : "autolayout.rules.mayBeSentHereMore");

            best = better(best, limited(here, stop));
        }

        return best;
    }

    /** A train coming in by this side and carrying on out of another, on a trip the path search gives. */
    private void passing(StandingRules rules, List<Point> landing, String side)
    {
        Cell auto = null;
        Cell hand = null;

        for (Point copy : landing)
        {
            Cell refused = null;

            if (!copy.isActive())
            {
                refused = closed();
            }
            else if (copy.isTerminus() || copy.isReversing())
            {
                refused = cell(Answer.NO, "autolayout.rules.onlyTurnsHere");
            }
            else if (!hasAWayOut(copy))
            {
                refused = cell(Answer.NO, "autolayout.rules.wayOnShut");
            }
            else if (copy.isStopOnly())
            {
                refused = cell(Answer.NO, "autolayout.rules.mustStop");
            }
            else if (!sentOver(copy, side))
            {
                refused = cell(Answer.NO, "autolayout.rules.noTripThrough");
            }

            if (refused != null)
            {
                auto = better(auto, refused);
                hand = better(hand, refused);

                continue;
            }

            Cell yes = limited(cell(Answer.YES, copy.isDestination() || !owner.journeys().isABarredCopyOfAStation(copy)
                ? "autolayout.rules.runsThrough" : "autolayout.rules.runsThroughNoStop"), copy, false);

            hand = better(hand, yes);
            auto = better(auto, chosenOver(copy, side) ? yes : cell(Answer.NO, "autolayout.rules.noTripThroughAuto"));
        }

        if (hand == null)
        {
            hand = cell(Answer.NO, "autolayout.rules.wayOnShut");
            auto = hand;
        }

        rules.put(Row.SENT_THROUGH, side, auto, hand);
    }

    /**
     * Whether a trip sent by hand runs over this copy, coming in by this side.  Asked from the track just behind it: a
     * train may be sent from any square, and a longer trip over it passes there too.
     */
    private boolean sentOver(Point copy, String side)
    {
        for (Edge in : incoming(copy))
        {
            if (side.equals(sideOf(in))
                && owner.routes().anyStandingRoute(in.getStart(), end -> true, path -> runsOver(path, copy, side)))
            {
                return true;
            }
        }

        return false;
    }

    /** Whether a trip autonomy may choose, from a square it starts trains from, runs over this copy coming in by this side. */
    private boolean chosenOver(Point copy, String side)
    {
        for (Point start : new ArrayList<>(owner.getPoints()))
        {
            if (explanations.whyNoTrainIsStartedFrom(start) != null) continue;

            if (owner.routes().anyStandingRoute(start, this::mayEndAt,
                path -> !owner.routes().reversesAlongTheWay(path) && runsOver(path, copy, side)))
            {
                return true;
            }
        }

        return false;
    }

    /** `LayoutExplanations.autonomyMayEndAt` for any reversible train, asked once a question. */
    private boolean mayEndAt(Point end)
    {
        return endings.computeIfAbsent(end, at -> owner.explanations().autonomyMayEndAt(at, null));
    }

    private static boolean runsOver(List<Edge> path, Point copy, String side)
    {
        for (int i = 0; i < path.size() - 1; i++)
        {
            if (path.get(i).getEnd() == copy && side.equals(sideOf(path.get(i)))) return true;
        }

        return false;
    }

    private static String sideOf(Edge in)
    {
        return in.getEntrySide() == null ? StandingRules.NO_SIDE : in.getEntrySide();
    }

    /** A train coming in by this side and going back out of it. */
    private void turning(StandingRules rules, List<Point> landing, String side)
    {
        Point terminus = null;
        Point reversing = null;
        boolean plain = false;

        for (Point copy : landing)
        {
            if (copy.isTerminus()) terminus = copy;
            else if (copy.isReversing()) reversing = copy;
            else plain |= hasAWayOut(copy);
        }

        Cell auto;
        Cell hand;

        Point turn = terminus != null ? terminus : reversing;

        if (turn == null)
        {
            auto = cell(Answer.NO, "autolayout.rules.neverTurns");
            hand = auto;
        }
        else if (!turn.isActive())
        {
            auto = closed();
            hand = auto;
        }
        else if (!hasAWayOut(turn))
        {
            auto = cell(Answer.NO, "autolayout.rules.wayBackShut");
            hand = auto;
        }
        else if (terminus == null)
        {
            // A way of turning partway through a trip: refused to autonomy by `reversesAlongTheWay`, and a stop-only
            // station's arrivals-shut side would have to be run through to use it
            auto = cell(Answer.NO, turn.isStopOnly() ? "autolayout.rules.mustStop" : "autolayout.rules.noTurnPartway");
            hand = turn.isStopOnly() ? auto
                : sentOver(turn, side) ? limited(cell(Answer.YES, "autolayout.rules.mayTurnOnTheWay"), turn, false)
                : cell(Answer.NO, "autolayout.rules.noTripTurnsHere");
        }
        else
        {
            auto = !owner.isSendableDestination(terminus) ? cell(Answer.NO, "autolayout.rules.notChosen")
                : mayEndAt(terminus) ? reversing("autolayout.rules.reversibleThatCanLeave")
                : cell(Answer.NO, "autolayout.rules.couldNotLeave");

            hand = plain ? reversing("autolayout.rules.askedWhenSent")
                : explanations.strandsATrainThatCannotReverse(terminus) ? reversing("autolayout.rules.reversibleOffered")
                : cell(Answer.YES, "autolayout.rules.mayBeSentAndTurns");

            auto = limited(auto, terminus);
            hand = limited(hand, terminus);
        }

        rules.put(Row.TURNED_ROUND, side, auto, hand);
    }

    /** A train standing here and starting a trip out of this side. */
    private void leaving(StandingRules rules, List<Point> copies, String side)
    {
        Cell auto = null;
        Cell hand = null;

        boolean leadsNowhere = false;

        for (Point copy : copies)
        {
            if (copy.getCopyFacing() != null && !copy.getCopyFacing().equals(side)) continue;

            boolean wayOut = false;

            for (Edge out : owner.getNeighbors(copy)) wayOut |= leavesBy(copy, out, side);

            if (!wayOut) continue;

            if (!owner.routes().anyStandingRoute(copy, end -> true, path -> leavesBy(copy, path.get(0), side)))
            {
                leadsNowhere = true;

                continue;
            }

            // Autonomy's start question, as `explainCannotStart` asks it, but for the pause
            String refused = explanations.whyNoTrainIsStartedFrom(copy);

            if (refused == null) refused = explanations.whyItReachesNoStation(copy);

            // Not `limited`: autonomy starts trains at stations only, so off one this is No before any list counts
            auto = better(auto, refused == null ? cell(Answer.YES, "autolayout.rules.mayStart")
                : !copy.isActive() ? closed() : new Cell(Answer.NO, refused));

            hand = better(hand, limited(cell(Answer.YES, copy.isActive() ? "autolayout.rules.maySendOut"
                : "autolayout.rules.maySendOutClosed"), copy, false));
        }

        if (auto == null)
        {
            auto = cell(Answer.NO, leadsNowhere ? "autolayout.rules.leadsNowhere" : "autolayout.rules.wayOutShut");
            hand = auto;
        }

        rules.put(Row.SENT_FROM, side, auto, hand);
    }

    /**
     * Whether an edge leaves a copy by this side: any edge of a copy facing it; for a square's only copy, which has no
     * facing, an edge toward that side, or one whose side the build does not say.
     */
    private static boolean leavesBy(Point copy, Edge out, String side)
    {
        String by = copy.getCopyFacing() != null ? side : sideLeftBy(copy, out);
        return by.equals(side) || by.equals(StandingRules.NO_SIDE);
    }

    private boolean isClosed(List<Point> copies)
    {
        for (Point copy : copies)
        {
            if (copy.isActive()) return false;
        }

        return true;
    }

    private boolean hasAWayOut(Point copy)
    {
        return !owner.getNeighbors(copy).isEmpty();
    }

    private List<Edge> incoming(Point copy)
    {
        List<Edge> out = new ArrayList<>();

        for (Edge edge : owner.getEdges())
        {
            if (edge.getEnd() == copy) out.add(edge);
        }

        return out;
    }

    private List<Point> arrivingBy(List<Point> copies, String side)
    {
        List<Point> out = new ArrayList<>();

        for (Point copy : copies)
        {
            for (Edge in : incoming(copy))
            {
                if (sideOf(in).equals(side) && !out.contains(copy)) out.add(copy);
            }
        }

        return out;
    }

    private static Cell better(Cell one, Cell other)
    {
        return one == null || other.getAnswer().ordinal() < one.getAnswer().ordinal() ? other : one;
    }

    /** `limited` for a trip ending at `end`. */
    private Cell limited(Cell yes, Point end)
    {
        return limited(yes, end, true);
    }

    /**
     * A Yes or Some trains says Some trains while a limit keeps trains out, the reason naming it (OB-440, FR-226); an
     * empty whitelist, which keeps every train out (`Point.excludes`), says No.  A trip ending at `at` meets its maximum
     * length and its list; one running through, turning on or starting from it meets only the list of a square that is
     * no station.
     */
    private Cell limited(Cell yes, Point at, boolean ending)
    {
        // The copy's own cell where it has cells per side (FR-260); otherwise a station's list bars only stopping
        Point.Allowed rule = ending ? at.allowedToStop() : at.allowedToPass();

        if (rule == null && owner.journeys().isAStationSquare(at)) return yes;
        if (rule == null) rule = at.allowedToStop();
        if (yes.getAnswer() != Answer.NO && rule.isOnly() && rule.getListed().isEmpty())
        {
            return cell(Answer.NO, ending ? "autolayout.rules.limitNoneAllowed" : "autolayout.rules.limitNoneThrough");
        }

        Map<Limit, String> limits = new EnumMap<>(Limit.class);

        limits.putAll(yes.getLimits());

        if (ending && at.isDestination() && at.getMaxTrainLength() > 0)
        {
            limits.put(Limit.LENGTH, I18n.f("autolayout.rules.limitLength", at.getMaxTrainLength()));
        }

        if (rule.isOnly() || !rule.getListed().isEmpty())
        {
            List<String> names = new ArrayList<>();

            for (Locomotive each : rule.getListed()) names.add(each.getName());

            java.util.Collections.sort(names);

            limits.put(Limit.LIST, I18n.f(rule.isOnly() ? "autolayout.rules.limitWhitelist"
                : "autolayout.rules.limitBlacklist", String.join(", ", names)));
        }

        Cell out = yes.getAnswer() == Answer.NO || limits.equals(yes.getLimits()) ? yes
            : new Cell(Answer.SOME, yes.getAnswer() == Answer.YES ? yes.getWhy() : yes.getReason(), limits);
        return trains.isEmpty() || out.getAnswer() != Answer.SOME ? out : settled(out, at, rule);
    }

    /** Settles Some trains for the trains chosen (FR-325): Yes if all meet its limits, No if none, else who may not. */
    private Cell settled(Cell some, Point at, Point.Allowed rule)
    {
        List<String> met = new ArrayList<>();
        List<String> refused = new ArrayList<>();
        for (Locomotive train : trains)
        {
            List<String> why = new ArrayList<>();
            if (some.getLimits().containsKey(Limit.LENGTH) && !at.validateTrainLength(train))
            {
                why.add(I18n.f("autolayout.rules.trainTooLong", train.getName(), train.getTrainLength(),
                    at.getMaxTrainLength()));
            }
            if (some.getLimits().containsKey(Limit.LIST) && rule.excludes(train))
            {
                why.add(I18n.f(rule.isOnly() ? "autolayout.rules.trainNotListed" : "autolayout.rules.trainListed",
                    train.getName()));
            }
            if (some.getLimits().containsKey(Limit.REVERSING) && !train.isReversible())
            {
                why.add(I18n.f("autolayout.rules.trainCannotReverse", train.getName()));
            }
            if (why.isEmpty()) met.add(train.getName());
            else refused.add(String.join("  ", why));
        }
        if (refused.isEmpty())
        {
            String all = I18n.f("autolayout.rules.trainsMeetEveryLimit", String.join(", ", met));
            return new Cell(Answer.YES, some.getReason() == null ? all : some.getReason() + "  " + all);
        }
        if (!met.isEmpty()) refused.add(I18n.f("autolayout.rules.othersMay" + I18n.countForm(met.size()), met.size()));
        return new Cell(met.isEmpty() ? Answer.NO : Answer.SOME, String.join("  ", refused));
    }

    /** Some trains: only one that can reverse, as the sentence says. */
    private static Cell reversing(String key)
    {
        return new Cell(Answer.SOME, null, java.util.Collections.singletonMap(Limit.REVERSING, I18n.t(key)));
    }

    private static Cell closed()
    {
        return cell(Answer.NO, "autolayout.rules.closed");
    }

    private static Cell cell(Answer answer, String key)
    {
        return new Cell(answer, I18n.t(key));
    }
}
