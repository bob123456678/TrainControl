package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JRadioButtonMenuItem;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.SetupGuards;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.layout.DiagramHighlights;
import org.traincontrol.util.I18n;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TilePorts;

/** What the autonomy editor draws over each square, and the direction items its menus offer. */
final class EditorAnnotations
{
    private final AutonomyEditorPanel panel;

    EditorAnnotations(AutonomyEditorPanel panel)
    {
        this.panel = panel;
    }

    /**
     * Whether Why Not Moving waits for its click and this square has a train (FR-102), the railway's else the setup's.
     */
    private boolean whyWaitsOn(TileKey tile)
    {
        if (panel.tool != AutonomyEditorPanel.Tool.WHY || panel.lastWhyTile != null || tile == null) return false;

        Layout now = panel.runningLayout == null ? null : panel.runningLayout.get();

        if (now != null && panel.session.getStationIndex() != null)
        {
            for (org.traincontrol.automation.Point point : now.getPoints())
            {
                if (point.getCurrentLocomotive() != null && tile.equals(panel.session.getStationIndex().squareOf(point)))
                {
                    return true;
                }
            }

            return false;
        }

        return panel.session.trains().getLocomotiveNameAt(tile) != null;
    }

    /**
     * What the editor draws over one square: its routes and directions, its length, its selection; asked per tile by
     * the editor's own walk.
     * @return the annotation, possibly blank, never null
     */
    public TileAnnotation annotationFor(TileKey tile)
    {
        List<TileAnnotation.Mark> marks = new ArrayList<>();

        boolean ignored = panel.session.ignores(tile);

        // Stationless track is grayed and arrowless (OB-353), but still editable.
        boolean stationless = !ignored && panel.session.checks().reachesNoStation(tile);

        // Everything not a signal gets out of the way (OB-040), asked once for its three uses.
        final boolean focused = panel.isFocusedOnSignals();

        // While picking a signal, everything else is grayed, and nothing for its track (OB-353).
        boolean pickable = false;

        if (focused) { pickable = SetupGuards.isPairableSignal(panel.componentAt(tile)); ignored = !pickable; stationless = false; }

        // An ignored link carries no trains, so no arrows.
        LayoutDiagramComponent atTile =
            panel.session.getGraph() == null ? null : panel.session.getGraph().getTiles().get(tile);

        if (atTile != null && TilePorts.hasPortal(atTile.getType())
            && panel.session.getStore().isPortalDisabled(tile))
        {
            ignored = true;
        }

        // A follower draws no arrows of its own, but is not shaded: it is usable.
        boolean follower = panel.session.directions().followsItsRun(tile);

        if (panel.isShowingDirections() && !focused && panel.session.getGraph() != null && !ignored && !follower && !stationless)
        {
            // Asked of the session (FR-037), as the track diagram is; every state drawn, both-ways included.
            marks.addAll(panel.session.directions().directionMarks(tile));

            // A bare layout gets one arrow per run between sensors.
            if (marks.isEmpty() && panel.flowMarks.containsKey(tile)) marks.add(panel.flowMarks.get(tile));
        }

        // 0 is "does not count", not drawn
        int length = -1;

        if (panel.showLengths.isSelected() && !focused)
        {
            int stored = panel.session.getStore().getTileLength(tile);

            if (stored > 0) length = stored;
        }

        boolean outlined = panel.isOutlined(tile);

        // Shaded from the same answer as above, not `isDimmed`; an empty square never.
        boolean shaded = ignored && panel.componentAt(tile) != null;

        TileAnnotation annotation =
            new TileAnnotation(marks, length, outlined,
            badgeFor(tile), shaded, panel.session.directions().isCurveSquare(tile), isPairedPortal(tile),
            panel.traces.get(tile), panel.directionsView() == 1,
            ignored ? null : panel.session.directions().arrivalMarks(tile));

        // Unticked, a square autonomy ignores is left empty; picking a signal still grays the rest (FR-197).  A page left
        // out of autonomy stays drawn, so the user sees the page to put back (OB-500).
        if (shaded && !panel.showIgnored.isSelected() && panel.session.ignores(tile)
            && !panel.session.getStore().getExcludedPages().contains(tile.getPage())) annotation.leftEmpty();

        // None where a crossing's squares meet (OB-322)
        panel.session.directions().withoutTheCrossingsMiddle(tile, annotation);

        // Grayed where no station is on its track (OB-353)
        if (stationless && !ignored && panel.componentAt(tile) != null) annotation.withNoStation();

        if (panel.directionsView() == AutonomyEditorPanel.VIEW_ALLOWED) annotation.withoutRestrictions();

        // Signals and lamps (isSignal) in gray, to simplify the picture, but in color while they can be picked.
        if (!pickable && panel.componentAt(tile) != null && panel.componentAt(tile).isSignal()) annotation.inGray();

        // A train the setup puts here gets its own mark, unless Show Trains is off.
        if (panel.locomotiveAt(tile) != null && panel.isShowingTrains()) annotation.withTrain();

        // Unmeasured track, by the session's one answer, as Mass Assign Lengths.
        if (panel.showUnmeasured.isSelected())
        {
            if (panel.unmeasuredSquares == null) panel.unmeasuredSquares = panel.session.lengths().squaresNeedingALength();

            if (panel.unmeasuredSquares.contains(tile)) annotation.needsALength();
        }

        TileAnnotation.ToolMark mark = toolMark(tile);

        if (mark != null) annotation.markedByATool(mark);

        return annotation;
    }

    /**
     * The armed tool's mark on a square (FR-159): what can be clicked, then Why not Moving?'s answer once it has one.
     */
    private TileAnnotation.ToolMark toolMark(TileKey tile)
    {
        if (panel.tool == AutonomyEditorPanel.Tool.STATIONS)
        {
            if (panel.stationPicks.contains(tile)) return TileAnnotation.ToolMark.TOGETHER;

            return panel.offersStationSettings(tile) && tile.equals(leaderOf(tile)) ? TileAnnotation.ToolMark.PICKABLE : null;
        }

        if (panel.tool == AutonomyEditorPanel.Tool.TEST)
        {
            // Both ends stay blue while their answer shows (OB-395)
            boolean picked = panel.testFrom != null ? tile.equals(panel.testFrom)
                : tile.equals(panel.lastTestFrom) || tile.equals(panel.lastTestTo);

            if (picked) return TileAnnotation.ToolMark.PICKED;

            boolean station = panel.session.getReducer() != null && panel.session.getReducer().getPoints().containsKey(tile)
                && panel.session.getStore().isStation(tile);

            return station ? TileAnnotation.ToolMark.CLICKABLE : null;
        }

        if (panel.tool == AutonomyEditorPanel.Tool.WHY)
        {
            if (panel.lastWhyTile == null)
            {
                return whyWaitsOn(tile) ? TileAnnotation.ToolMark.CLICKABLE : null;
            }

            return panel.whyMarks.get(tile);
        }

        return null;
    }

    /** Whether this square is a paired link: an unpaired one draws no door, and has its own finding. */
    private boolean isPairedPortal(TileKey tile)
    {
        if (panel.session.getStore().isPortalDisabled(tile)) return false;

        LayoutDiagramComponent component =
            panel.session.getGraph() == null ? null : panel.session.getGraph().getTiles().get(tile);

        return component != null
            && TilePorts.hasPortal(component.getType())
            && panel.session.getStore().getPortalPartner(tile) != null;
    }

    /**
     * The answers for one route, named by where they lead, only those the hardware allows; the tick follows `inForce`.
     */
    List<JMenuItem> directionItems(final TileKey tile, final RouteId routeId,
        TilePorts.Route route)
    {
        List<JMenuItem> items = new ArrayList<>();

        // In force, as the arm boxes ask, so the two tick alike.
        Direction current = inForce(panel.session.directions().directionAsDrawn(tile, routeId), route);

        if (TileGraph.directionIsPossible(Direction.BOTH, route))
        {
            items.add(directionItem(tile, routeId, Direction.BOTH,
                I18n.t("autosetup.ui.menuRouteBoth"), current));
        }

        if (TileGraph.directionIsPossible(Direction.TOWARD_A, route))
        {
            items.add(directionItem(tile, routeId, Direction.TOWARD_A,
                I18n.f("autosetup.ui.menuRouteToward", AutonomyEditorPanel.compass(route.getA())), current));
        }

        if (TileGraph.directionIsPossible(Direction.TOWARD_B, route))
        {
            items.add(directionItem(tile, routeId, Direction.TOWARD_B,
                I18n.f("autosetup.ui.menuRouteToward", AutonomyEditorPanel.compass(route.getB())), current));
        }

        items.add(directionItem(tile, routeId, Direction.NONE,
            I18n.t("autosetup.ui.menuRouteNone"), current));

        return items;
    }

    /** The answer in force on a route: stored, narrowed by the hardware; one answer for submenus and arm boxes. */
    private static Direction inForce(Direction stored, TilePorts.Route route)
    {
        return TileGraph.inForce(stored, route);
    }

    private JMenuItem directionItem(final TileKey tile, final RouteId routeId,
        final Direction direction, String text, Direction current)
    {
        JRadioButtonMenuItem item = new JRadioButtonMenuItem(text, direction == current);

        item.addActionListener(e ->
        {
            if (panel.refusedWhileRunning()) return;

            setRunDirection(tile, routeId, direction, false);
        });

        return item;
    }

    /**
     * Sets which way trains may run over a square's run; `offer` first asks whether to carry it on down the line (D194).
     */
    void setRunDirection(TileKey tile, RouteId routeId, Direction direction, boolean offer)
    {
        Boolean along = offer ? alongTheLine(tile, routeId, direction) : Boolean.FALSE;
        if (along == null) return;
        // Set on the run, not the tile: a run has one direction.
        int set = panel.session.directions().setRunDirection(tile, routeId, direction, along);
        if (set == 0) panel.say(panel.hint, I18n.t("autosetup.ui.oneWayNoPath"));
        panel.refresh();

        // Here, beside the write, through the light door (MT-334).
        panel.annotationsChanged();
    }

    /**
     * Whether to carry a run's direction on along the line: false when nothing past it changes, else asked; null Cancel.
     */
    private Boolean alongTheLine(TileKey tile, RouteId routeId, Direction direction)
    {
        Set<TileKey> further = panel.session.directions().alongTheLine(tile, routeId, direction).keySet();
        if (further.isEmpty()) return false;
        Set<TileKey> lit = new LinkedHashSet<>(panel.session.getGraph().runOf(tile).getTiles());
        lit.addAll(further);
        light(lit, true);
        try
        {
            Object[] answers = {I18n.t("autosetup.ui.buttonCarryOn"), I18n.t("autosetup.ui.buttonThisRunAlone"),
                I18n.t("ui.cancel")};
            int answer = JOptionPane.showOptionDialog(panel.owner(), I18n.t("autosetup.ui.alongTheLine"),
                I18n.t("autosetup.ui.titleAlongTheLine"), JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, answers, answers[0]);
            return answer == 0 ? Boolean.TRUE : answer == 1 ? Boolean.FALSE : null;
        }
        finally
        {
            light(lit, false);
        }
    }

    /** Lights squares where this surface draws, or puts them out: outlined in the editor, yellow on the track diagram. */
    private void light(Set<TileKey> squares, boolean on)
    {
        if (panel.menuOnly && panel.parentWindow() != null)
        {
            DiagramHighlights.hold(panel.parentWindow(), squares, on);
            return;
        }
        panel.noticeOutline.clear();
        if (on) panel.noticeOutline.addAll(squares);
        panel.redrawTheMarks();
    }

    /** What this sensor has been designated as, or null when it is not a station. */
    private TileAnnotation.Badge badgeFor(TileKey tile)
    {
        // Every sensor in the graph gets a badge: a plain point is a decision too.
        if (panel.session.getReducer() == null
            || !panel.session.getReducer().getPoints().containsKey(tile)) return null;

        String name = panel.session.getStore().getPointName(tile);

        // the contact's road, as on the track diagram (MT-712)
        TilePorts.Route route = panel.session.directions().stationRoad(tile);

        boolean station = panel.session.getStore().isStation(tile);

        // Read off the three switches, not their derived flags: a station that turns trains is a terminus badge.
        boolean turns = panel.session.stations().isTurnAround(tile);

        return new TileAnnotation.Badge(
            station,
            station && turns,
            !station && turns,
            Boolean.FALSE.equals(panel.session.stations().getPointProperty(tile, "active"))
                || !panel.session.stations().isAutoDestination(tile),
            name != null && !name.trim().isEmpty(),
            route == null ? null : route.getA(),
            route == null ? null : route.getB(),
            turns && !panel.session.stations().isMustTurnAround(tile),
            Boolean.FALSE.equals(panel.session.stations().getPointProperty(tile, "active")),
            // which way a station's track runs out, for the terminus's flat end (FR-118)
            station ? panel.session.directions().deadEndSide(tile) : null,
            panel.session.stations().isStopOnly(tile));
    }

    /**
     * Re-derives only the run map the menu binds items by, announcing nothing: `refresh()` would save and run the
     * findings on every right-click.
     */
    public void refreshRunLeaders()
    {
        panel.runLeaders = panel.session.directions().runLeaders();
    }

    /**
     * What Segment Length shows for this square: the whole run's measure, not the leader's share after Mass Assign
     * Lengths (`behaviour/length.md` 5b).
     * @return the sum over every square the run covers
     */
    public int lengthShownFor(TileKey tile)
    {
        int total = 0;

        for (TileKey square : runTilesOf(tile)) total += Math.max(0, panel.session.getStore().getTileLength(square));

        return total;
    }

    /**
     * Gives a run the length typed: the leader holds it and the followers 0, or Mass Assign's shares would add on.
     * @param length the whole run's length
     */
    public void setRunLength(TileKey tile, int length)
    {
        TileKey leader = leaderOf(tile);

        // One re-derivation for the whole run.
        Map<TileKey, Integer> lengths = new LinkedHashMap<>();

        for (TileKey square : runTilesOf(tile)) lengths.put(square, square.equals(leader) ? length : 0);

        panel.session.lengths().setTileLengths(lengths);

        // And the running layout told: a public door with no Save (MT-246).
        panel.setupChanged();
    }

    /** Every square of this one's run, the leader included; itself when in none. */
    Set<TileKey> runTilesOf(TileKey tile)
    {
        TileKey leader = leaderOf(tile);

        Set<TileKey> run = new LinkedHashSet<>();

        run.add(leader);

        for (Map.Entry<TileKey, TileKey> entry : panel.runLeaders.entrySet())
        {
            if (leader.equals(entry.getValue())) run.add(entry.getKey());
        }

        return run;
    }

    /** The tile that actually gets set when the user acts on this one. */
    TileKey leaderOf(TileKey tile)
    {
        TileKey leader = panel.runLeaders.get(tile);

        return leader == null ? tile : leader;
    }
}
