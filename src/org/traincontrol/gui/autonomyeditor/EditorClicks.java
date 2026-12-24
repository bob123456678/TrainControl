package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JOptionPane;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.SetupGuards;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.util.I18n;
import org.traincontrol.automationui.TilePorts;

/** What a click on a square does in the autonomy editor: the armed tool's gesture, else the next direction. */
final class EditorClicks
{
    private final AutonomyEditorPanel panel;

    EditorClicks(AutonomyEditorPanel panel)
    {
        this.panel = panel;
    }

    /**
     * A tile on the diagram was clicked while autonomy mode is on.
     * @param addToSelection whether the click was a shift-click, which adds to a bulk selection instead
     *        of acting immediately
     */
    public void tileClicked(TileKey tile, LayoutDiagramComponent component, boolean addToSelection)
    {
        if (tile == null || panel.session.getGraph() == null || panel.pickReturning) return;

        if (!panel.noticeOutline.isEmpty())
        {
            panel.noticeOutline.clear();

            panel.refresh();
        }

        panel.rememberIfStation(tile);

        // A tail pick waits for this click: answered first, as every gesture that asked for a square is.
        if (panel.tailFor != null)
        {
            if (panel.heldByARun()) return;

            List<TailCrossedPrompt.Choice> here = panel.tailPicks.get(tile);

            if (here == null)
            {
                // Stays armed: Escape or a right-click cancels.
                panel.say(panel.hint, I18n.t("autosetup.ui.errorNotATailCrossing"));

                return;
            }

            TileKey standing = panel.tailFor;

            TailCrossedPrompt.Choice chosen = here.size() == 1 ? here.get(0)
                : TailCrossedPrompt.ask(panel.owner(), panel.locomotiveAt(standing), panel.describeTile(standing), here);

            panel.dropTailPick();

            if (chosen != null) panel.recordTailRoad(standing, chosen.getRoad());
            else panel.refresh();

            panel.say(panel.hint, I18n.t("autosetup.ui.hintClickToCycle"));

            return;
        }

        if (panel.tool == AutonomyEditorPanel.Tool.ONE_WAY && panel.oneWayFrom == null)
        {
            if (panel.heldByARun()) return;

            if (panel.needsTheGrid(tile)) return;

            // Not on a square autonomy ignores (OB-235).
            if (panel.session.ignores(tile))
            {
                panel.say(panel.hint, panel.session.whyIgnored(tile));

                return;
            }

            panel.oneWayFrom = tile;

            panel.say(panel.hint, I18n.f("autosetup.ui.promptOneWayTo", panel.describeTile(tile)));

            panel.refresh();
            return;
        }

        if (panel.oneWayFrom != null)
        {
            if (panel.heldByARun()) return;

            TileKey from = panel.oneWayFrom;

            // Cleared before the dialog, whose event loop could take a second click.
            panel.oneWayFrom = null;

            if (from.equals(tile))
            {
                panel.say(panel.hint, I18n.t("autosetup.ui.oneWaySameSquare"));

                panel.oneWayFrom = from;

                panel.refresh();
                return;
            }

            if (panel.session.getGraph().findUndirectedPath(from, tile) == null)
            {
                panel.say(panel.hint, I18n.t("autosetup.ui.oneWayNoPath"));

                panel.refresh();
                return;
            }

            // Which way, asked (OB-006): two squares name a run, not a direction; named by the squares on screen.
            String there = I18n.f("autosetup.ui.oneWayLeaving",
                panel.describeTile(from), panel.describeTile(tile));

            String back = I18n.f("autosetup.ui.oneWayLeaving",
                panel.describeTile(tile), panel.describeTile(from));

            Object[] answers = { there, back, I18n.t("autosetup.ui.oneWayCancel") };

            int answer = JOptionPane.showOptionDialog(panel,
                I18n.t("autosetup.ui.oneWayWhichWay"),
                I18n.t("autosetup.ui.oneWayTitle"),
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null, answers, answers[0]);

            if (answer != 0 && answer != 1)
            {
                panel.say(panel.hint, I18n.t("autosetup.ui.promptOneWayFrom"));

                panel.refresh();
                return;
            }

            int changed = answer == 0
                ? panel.session.directions().setOneWayRun(from, tile)
                : panel.session.directions().setOneWayRun(tile, from);

            panel.say(panel.hint, changed < 0 ? I18n.t("autosetup.ui.oneWayNoPath")
                : I18n.f("autosetup.ui.oneWayDone", changed));

            if (changed >= 0) showRestrictionsIfHidden();

            // The arrows, not the diagram (OB-185): redrawing every label would flicker per click.
            if (changed >= 0) panel.annotationsChanged();

            // Armed for the next: a yard is several runs.
            if (changed >= 0 && panel.tool == AutonomyEditorPanel.Tool.ONE_WAY) panel.say(panel.hint, I18n.f("autosetup.ui.oneWayDoneAgain", changed));

            panel.refresh();
            return;
        }

        // A signal pick waits for this click, answered before the ignored check, which grays signals.
        if (panel.signalFor != null)
        {
            if (panel.heldByARun()) return;

            TileKey station = panel.signalFor;

            // Stays armed for another click, as the blocker pick does (FR-283)
            if (!SetupGuards.isPairableSignal(component))
            {
                panel.refuseAndAskAgain(I18n.t("autosetup.ui.errorNotASignal"), () -> panel.signalFor == station
                    ? I18n.f(panel.signalForGuard.click, panel.describeTile(station)) : null);
                return;
            }

            AutonomyEditorPanel.Guard guard = panel.signalForGuard;

            // Still awaited while it is answered, so the pick stays on until the answer is in (MT-956)
            String refused = panel.signalPairing.addGuardSignal(guard, station, tile, true);

            // On the line, and in a popup over the list once it is back: *"any rejection errors should trigger a popup."*
            if (refused != null) panel.say(panel.hint, refused);

            panel.signalFor = null;

            // And back to the list, where the signal now appears.
            panel.signalPairing.refuseOverTheList(refused);
            panel.signalPairing.pairGuardSignals(guard, station);
            return;
        }

        // A blocker pick waits for this click (FR-025), answered before the ignored check too.
        if (panel.blockingFor != null)
        {
            if (panel.heldByARun()) return;

            TileKey station = panel.blockingFor;

            String refusal = panel.whyNotABlocker(station, tile);

            if (refusal != null)
            {
                // Stays armed on a refusal: missing a small square is the ordinary mistake.
                panel.refuseAndAskAgain(refusal, () -> panel.blockingFor == station
                    ? I18n.f("autosetup.ui.promptClickBlocker", panel.describeTile(station)) : null);
                return;
            }

            panel.blockingFor = null;

            // The pick's prompt, or a refusal before it, is answered
            panel.say(panel.hint, I18n.t("autosetup.ui.hintClickToCycle"));

            List<TileKey> held = new ArrayList<>(panel.session.getStore().getBlockingPoints(station));

            if (!held.contains(tile)) held.add(tile);

            panel.session.stations().setBlockingPoints(station, held);

            // Built as lock edges, so the running layout is regenerated.
            panel.placementChanged(null);

            // And back to the list, the square now ticked.
            panel.prompts.promptBlockingPoints(station);
            return;
        }

        // A square autonomy ignores: a route button's connections are inferred, so setting them would be discarded.
        if (panel.session.ignores(tile))
        {
            panel.say(panel.hint, panel.session.whyIgnored(tile));
            return;
        }

        // Picking only reads, so a run does not stop it; the window opens read-only then
        if (panel.tool == AutonomyEditorPanel.Tool.STATIONS)
        {
            panel.pickStation(tile);

            panel.refresh();
            return;
        }

        if (addToSelection)
        {
            if (!panel.selection.remove(tile)) panel.selection.add(tile);

            panel.refresh();
            return;
        }

        try
        {
            switch (panel.tool)
            {
                case TEST: panel.whyAnswers.applyTest(tile, component); break;
                case WHY: panel.whyAnswers.applyWhy(tile, component); break;
                default: if (clickOnlyOpens(tile) || !panel.heldByARun()) cycle(tile); break;
            }
        }
        catch (RuntimeException e)
        {
            JOptionPane.showMessageDialog(panel.owner(), String.valueOf(e.getMessage()));
        }

        panel.refresh();
    }

    /** Turns the arrows back to Restrictions where an edit would be invisible under None (OB-008), only from None. */
    private void showRestrictionsIfHidden()
    {
        if (panel.directionsView() != 2) return;

        panel.showDirectionsView(1);

        panel.say(panel.hint, I18n.t("autosetup.ui.infoDirectionsShownAgain"));
    }

    /**
     * Whether an ordinary click here changes a direction, as the pointer and tooltip offer (FR-112): `tileClicked` and
     * `cycle`'s questions in their order (`regression.testTheEditorSaysWhatItsToolsDo.testTheClickAndItsPointerAgree`).
     * @param tile a square, or null
     */
    public boolean clickChangesDirections(TileKey tile)
    {
        if (tile == null || panel.session.getGraph() == null || panel.anythingIsArmed() || panel.session.ignores(tile)) return false;

        TileKey target = panel.annotations.leaderOf(tile);

        // An s88 square's click opens Station Settings (OB-472); nor a link, nor stationless track (OB-353)
        if (panel.session.stations().isSensorSquare(target) || isALink(target) || panel.session.checks().reachesNoStation(target)) return false;

        Map<RouteId, TilePorts.Route> routes = panel.session.directions().getRoutes(target);

        if (routes.isEmpty()) return false;

        // A switch, crossing or double curve steps through its arms, always
        if (routes.size() > 1) return true;

        // One track: one way lands only on a run with track between its ends (`cycle`)
        Direction next = after(panel.session.directions().directionAsDrawn(target, routes.keySet().iterator().next()));

        return next == Direction.BOTH || next == Direction.NONE || panel.session.directions().canRunOneWay(target);
    }

    /** Whether a click here only opens Station Settings, a read, which a run does not stop (OB-472). */
    private boolean clickOnlyOpens(TileKey tile)
    {
        return panel.session.stations().isSensorSquare(panel.annotations.leaderOf(tile));
    }

    /** Whether a square is a link, which has no direction of its own. */
    private boolean isALink(TileKey target)
    {
        LayoutDiagramComponent here = panel.session.getGraph() == null ? null : panel.session.getGraph().getTiles().get(target);
        return here != null && TilePorts.hasPortal(here.getType());
    }

    /**
     * Left-click: the next of both ways, one way, the other, closed; a branching square steps arms; s88 opens (OB-472).
     */
    private void cycle(TileKey tile)
    {
        TileKey target = panel.annotations.leaderOf(tile);

        if (clickOnlyOpens(target))
        {
            panel.openStationSettings(target);
            return;
        }

        // A link has no direction (its route is a stub); the menu declines it too.
        if (isALink(target))
        {
            panel.say(panel.hint, I18n.t("autosetup.ui.infoLinkHasNoDirection"));
            return;
        }

        // Nor stationless track (OB-353), which draws no arrows
        if (panel.session.checks().reachesNoStation(target))
        {
            panel.say(panel.hint, I18n.t("autosetup.ui.infoNoStationHasNoDirection"));
            return;
        }

        Map<RouteId, TilePorts.Route> routes = panel.session.directions().getRoutes(target);

        if (routes.isEmpty()) return;

        // A two-square crossing steps through its tracks' ways (OB-320)
        if (routes.size() == 2 && panel.session.getGraph().crossingPartner(target) != null)
        {
            cycleCrossing(target);
            return;
        }

        if (routes.size() > 1)
        {
            cycleBranching(target, routes);
            return;
        }

        Map.Entry<RouteId, TilePorts.Route> only = routes.entrySet().iterator().next();

        TilePorts.Route route = only.getValue();

        Direction next = after(panel.session.directions().directionAsDrawn(target, only.getKey()));

        int changed = panel.session.directions().setRunDirection(target, only.getKey(), next);

        // The tile changed can be the head of a long run, so it is flashed too.
        if (!target.equals(tile) && panel.onReveal != null) panel.onReveal.accept(target);

        // A run that could not be set must not report success.
        panel.say(panel.hint, changed == 0 ? I18n.t("autosetup.ui.oneWayNoPath")
            : I18n.f("autosetup.ui.cycledTo", panel.describeTile(target), describeDirection(next, route)));

        if (changed != 0) showRestrictionsIfHidden();

        // The arrows, not the diagram (MT-334).
        panel.annotationsChanged();
    }

    /**
     * Left-click on a switch, crossing or double curve: a counter over its arms, one bit each; a shared toe is one bit.
     */
    private void cycleBranching(TileKey target,
        Map<RouteId, TilePorts.Route> routes)
    {
        List<TilePorts.Side> sides = armsOf(routes);

        if (sides.isEmpty()) return;

        // Most wanted first: everything, each route alone, nothing, then the rest.
        List<Integer> states = cycleStates(routes, sides);

        // Counted from what is in force, as shown: from what is stored a turnout's closure matches no state.
        int current = armMask(target, routes, sides);

        int at = states.indexOf(current);

        int next = states.get((at + 1) % states.size());

        applyArmMask(target, routes, sides, next);

        panel.say(panel.hint, I18n.f("autosetup.ui.cycledSwitch", panel.describeTile(target), armState(next, sides)));

        showRestrictionsIfHidden();

        // Not refreshed here: the click's caller refreshes.
    }

    /** Left-click on a two-square crossing (OB-320): its tracks' ways, counted on its north or west square. */
    private void cycleCrossing(TileKey clicked)
    {
        TileGraph graph = panel.session.getGraph();

        TileKey other = graph.crossingPartner(clicked);

        TilePorts.Side clickedToe = graph.sideTowardNeighbour(clicked, other);

        boolean clickedLeads = clickedToe == TilePorts.Side.S || clickedToe == TilePorts.Side.E;

        TileKey leader = clickedLeads ? clicked : other;
        TileKey follower = clickedLeads ? other : clicked;

        TilePorts.Side toe = graph.sideTowardNeighbour(leader, follower);

        Map<RouteId, TilePorts.Route> routes = panel.session.directions().getRoutes(leader);

        List<RouteId> tracks = new ArrayList<>(routes.keySet());

        if (tracks.size() != 2 || toe == null) return;

        Direction[] onto = new Direction[2];
        Direction[] off = new Direction[2];

        for (int i = 0; i < 2; i++)
        {
            onto[i] = routes.get(tracks.get(i)).getA() == toe ? Direction.TOWARD_A : Direction.TOWARD_B;
            off[i] = onto[i] == Direction.TOWARD_A ? Direction.TOWARD_B : Direction.TOWARD_A;
        }

        Direction[][] states =
        {
            {Direction.BOTH, Direction.BOTH},
            // One track one way, the other both ways (MT-688)
            {onto[0], Direction.BOTH}, {off[0], Direction.BOTH}, {Direction.BOTH, onto[1]}, {Direction.BOTH, off[1]},
            {onto[0], onto[1]}, {onto[0], off[1]}, {off[0], onto[1]}, {off[0], off[1]},
            {Direction.NONE, Direction.NONE}
        };

        Direction[] now = {graph.getDirection(leader, tracks.get(0)), graph.getDirection(leader, tracks.get(1))};

        int at = -1;

        for (int i = 0; i < states.length; i++)
        {
            if (Arrays.equals(states[i], now)) at = i;
        }

        Direction[] next = states[(at + 1) % states.length];

        Map<RouteId, Direction> wanted = new LinkedHashMap<>();

        wanted.put(tracks.get(0), next[0]);
        wanted.put(tracks.get(1), next[1]);

        panel.session.directions().setDirections(leader, wanted);

        String[] said = new String[4];

        for (int i = 0; i < 2; i++)
        {
            TilePorts.Side leg = routes.get(tracks.get(i)).other(toe);

            // Each end by its corner, or by its side where the track runs straight through the toes
            String near = end(toe.opposite(), leg);
            String far = end(toe, leg.opposite());

            boolean nearFirst = near.contains("N") || !far.contains("N") && near.contains("W");

            said[2 * i] = AutonomyEditorPanel.compass(nearFirst ? near + "-" + far : far + "-" + near);

            said[2 * i + 1] = next[i] == Direction.BOTH ? I18n.t("autosetup.ui.dirBoth")
                : next[i] == Direction.NONE ? I18n.t("autosetup.ui.dirNone")
                : I18n.f("autosetup.ui.dirToward", AutonomyEditorPanel.compass(next[i] == onto[i] ? far : near));
        }

        panel.say(panel.hint, I18n.f("autosetup.ui.cycledCrossing", panel.describeTile(clicked), said[0], said[1], said[2], said[3]));

        showRestrictionsIfHidden();

        panel.annotationsChanged();
    }

    /** Where a crossing's track ends: a square's side, where the track runs straight on, else its corner - NW, SE. */
    private static String end(TilePorts.Side square,
        TilePorts.Side leg)
    {
        return leg == square ? leg.toString() : corner(square, leg);
    }

    /** A corner of a square, named north or south first: NW, SE. */
    private static String corner(TilePorts.Side one,
        TilePorts.Side two)
    {
        boolean oneIsNorthOrSouth = one == TilePorts.Side.N || one == TilePorts.Side.S;
        return oneIsNorthOrSouth ? one.toString() + two : two.toString() + one;
    }

    /** Turns open arms into each route's direction and applies them together: one translation for click and boxes. */
    private void applyArmMask(TileKey target,
        Map<RouteId, TilePorts.Route> routes,
        List<TilePorts.Side> sides, int mask)
    {
        Map<RouteId, Direction> wanted = new LinkedHashMap<>();

        for (Map.Entry<RouteId, TilePorts.Route> entry
            : routes.entrySet())
        {
            wanted.put(entry.getKey(), answerFor(entry.getValue(), sides, mask));
        }

        panel.session.directions().setDirections(target, wanted);

        // The arrows, not the diagram (MT-334).
        panel.annotationsChanged();
    }

    /** Opens or shuts one arm of a square, leaving the others as they are. */
    void setArm(TileKey target, TilePorts.Side arm, boolean open)
    {
        Map<RouteId, TilePorts.Route> routes = panel.session.directions().getRoutes(target);

        List<TilePorts.Side> sides = armsOf(routes);

        int at = sides.indexOf(arm);

        if (at < 0) return;

        int mask = armMask(target, routes, sides);

        applyArmMask(target, routes, sides, open ? mask | (1 << at) : mask & ~(1 << at));
    }

    /** The direction a route stores for these open arms: `applyArmMask`'s translation, the click's too. */
    private static Direction answerFor(TilePorts.Route route,
        List<TilePorts.Side> sides, int mask)
    {
        // One translation, the session's too (OB-351)
        return TileGraph.answerFor(route, sides, mask);
    }

    /** Whether every route's answer for these open arms has a meaning the hardware allows (`cycleStates`). */
    private static boolean everyAnswerIsPossible(Map<RouteId, TilePorts.Route> routes,
        List<TilePorts.Side> sides, int mask)
    {
        for (TilePorts.Route route : routes.values())
        {
            if (!TileGraph.directionIsPossible(answerFor(route, sides, mask), route)) return false;
        }

        return true;
    }

    /** The masks a click steps through: everything open, each route's own arms, then everything shut. */
    private List<Integer> cycleStates(
        Map<RouteId, TilePorts.Route> routes,
        List<TilePorts.Side> sides)
    {
        List<Integer> states = new ArrayList<>();

        int all = (1 << sides.size()) - 1;

        states.add(all);

        // One state per route, its own arms open, unless it repeats one listed.
        for (TilePorts.Route route : routes.values())
        {
            int mask = 0;

            if (sides.indexOf(route.getA()) >= 0) mask |= 1 << sides.indexOf(route.getA());
            if (sides.indexOf(route.getB()) >= 0) mask |= 1 << sides.indexOf(route.getB());

            if (mask != 0 && mask != all && !states.contains(mask)) states.add(mask);
        }

        states.add(0);

        // Then everything else, so every combination is reachable.
        for (int mask = 1; mask < all; mask++)
        {
            if (!states.contains(mask)) states.add(mask);
        }

        // Only states the click stores as it means them (`TileGraph.directionIsPossible`); all shut always qualifies.
        states.removeIf(state -> !everyAnswerIsPossible(routes, sides, state));

        return states;
    }

    /** The arms of a tile, every side any route touches, in a fixed order. */
    static List<TilePorts.Side> armsOf(
        Map<RouteId, TilePorts.Route> routes)
    {
        return TileGraph.armsOf(routes.values());
    }

    /** Which arms are open in force, a bitmask over armsOf() as the arrows draw them, not stored values. */
    int armMask(TileKey target,
        Map<RouteId, TilePorts.Route> routes,
        List<TilePorts.Side> sides)
    {
        TileGraph graph = panel.session.getGraph();
        return graph == null ? 0 : graph.armMask(target, routes, sides);
    }

    /** The open arms in words ("N, W"), or the whole-tile answer when all or none are open. */
    private String armState(int mask, List<TilePorts.Side> sides)
    {
        if (mask == 0) return I18n.t("autosetup.ui.dirNone");

        if (mask == (1 << sides.size()) - 1) return I18n.t("autosetup.ui.dirBoth");

        return I18n.f("autosetup.ui.dirOpenArms", AutonomyEditorPanel.compass(TileGraph.armsInWords(mask, sides)));
    }

    /** The next state: both ways, one way, the other way, closed. */
    private static Direction after(Direction current)
    {
        switch (current)
        {
            case BOTH: return Direction.TOWARD_A;
            case TOWARD_A: return Direction.TOWARD_B;
            case TOWARD_B: return Direction.NONE;
            default: return Direction.BOTH;
        }
    }

    /** What a direction means, in words, naming the side. */
    private String describeDirection(Direction direction, TilePorts.Route route)
    {
        switch (direction)
        {
            case TOWARD_A: return I18n.f("autosetup.ui.dirToward", AutonomyEditorPanel.compass(route.getA()));
            case TOWARD_B: return I18n.f("autosetup.ui.dirToward", AutonomyEditorPanel.compass(route.getB()));
            case NONE: return I18n.t("autosetup.ui.dirNone");
            default: return I18n.t("autosetup.ui.dirBoth");
        }
    }
}
