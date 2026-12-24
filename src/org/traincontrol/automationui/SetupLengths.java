package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagramComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.json.JSONArray;
import org.json.JSONObject;

/** A session's lengths: Mass Assign Lengths, track and station lengths, and the berth and run-in checks on them. */
public final class SetupLengths
{
    private final AutonomySession owner;

    SetupLengths(AutonomySession owner)
    {
        this.owner = owner;
    }

    /**
     * Squares where trains turn around whose stretch back to the last switch is not fully measured (OB-171):
     * `Layout.isPathClear` cannot refuse a reversal into such a berth.  Maps each square to how many squares its guard
     * still needs.
     */
    public Map<TileKey, Integer> reversalsWithoutLength()
    {
        Map<TileKey, Integer> out = new LinkedHashMap<>();

        if (owner.store == null || owner.reducer == null) return out;

        // Asked of the store: the plain track between sensors carries a length but no point.
        if (!owner.store.measuresAnyTrack()) return out;

        for (TileKey tile : owner.reducer.getPoints().keySet())
        {
            if (!owner.stations().isTurnAround(tile)) continue;

            Set<TileKey> missing = new LinkedHashSet<>();

            // The reversal square is part of the stretch (MT-364); asked alone only where no edge arrives.
            boolean anApproachExists = false;

            // And the track behind it after the last switch.  A partly measured stretch still reports: the guard is
            // then pessimistic, the safe way, and still worth telling (MT-305).
            for (GraphReducer.ReducedEdge arriving : owner.reducer.getEdges())
            {
                if (!arriving.getEnd().equals(tile)) continue;

                // A side no train stops from is still asked about: a barred side keeps its turning copy, and the room
                // rule judges that turn over this stretch.
                anApproachExists = true;

                // An answered 0 is measured track of no length, not missing.
                for (TileKey unmeasured : owner.reducer.unmeasuredAfterTheLastSwitch(arriving))
                {
                    if (!owner.store.isTileLengthAnswered(unmeasured)) missing.add(unmeasured);
                }
            }

            if (!anApproachExists && owner.store.getTileLength(tile) <= 0 && !owner.store.isTileLengthAnswered(tile))
            {
                missing.add(tile);
            }

            if (!missing.isEmpty()) out.put(tile, missing.size());
        }

        return out;
    }

    /**
     * One piece of track to measure for Mass Assign Lengths: the squares of a leg between two fixed points (sensor or
     * switch), switches excluded, so an even share never lands across a switch.  A sensor square ending several legs
     * belongs to the first, so no answer overwrites another.
     */
    public static final class Stretch
    {
        private final List<TileKey> tiles;
        private final TileKey from;
        private final TileKey to;

        Stretch(List<TileKey> tiles, TileKey from, TileKey to)
        {
            this.tiles = Collections.unmodifiableList(new ArrayList<>(tiles));
            this.from = from;
            this.to = to;
        }

        /** @return the squares, in the order the leg runs */
        public List<TileKey> getTiles()
        {
            return tiles;
        }

        /** @return the fixed point at one end (a sensor square, or the switch the piece stops short of) */
        public TileKey getFrom()
        {
            return from;
        }

        /** @return the fixed point at the other end */
        public TileKey getTo()
        {
            return to;
        }

        @Override
        public String toString()
        {
            return tiles + " between " + from + " and " + to;
        }
    }

    /**
     * Every piece of track a length rule reads, on the pages autonomy uses: every leg, cut at its switches, ordered by
     * page and position.  Unlike the quieter `reversalsWithoutLength` notice (MT-305), a tool for measuring everything.
     */
    public List<Stretch> stretchesALengthRuleReads()
    {
        List<Stretch> out = new ArrayList<>();

        if (owner.store == null || owner.reducer == null || owner.getGraph() == null) return out;

        Set<TileKey> placed = new HashSet<>();

        // A square two legs run over is cut out, as a switch is.
        Set<TileKey> shared = sharedSquaresALengthRuleReads();

        for (List<TileKey> leg : legsOnce())
        {
            List<TileKey> piece = new ArrayList<>();
            int firstIndex = -1;

            for (int i = 0; i <= leg.size(); i++)
            {
                // A route tile is in no piece and cuts none (OB-273): the piece runs on across it.
                if (i < leg.size() && takesNoLength(leg.get(i))) continue;

                boolean boundary = i == leg.size()
                    || isSwitchSquare(leg.get(i)) || shared.contains(leg.get(i));

                if (!boundary)
                {
                    if (firstIndex < 0) firstIndex = i;

                    // The first piece that reaches a square keeps it, so no answer is overwritten.
                    if (placed.add(leg.get(i))) piece.add(leg.get(i));

                    continue;
                }

                if (firstIndex >= 0 && !piece.isEmpty())
                {
                    TileKey from = firstIndex > 0 ? leg.get(firstIndex - 1) : leg.get(0);
                    TileKey to = i < leg.size() ? leg.get(i) : leg.get(leg.size() - 1);

                    out.add(new Stretch(piece, from, to));
                }

                piece = new ArrayList<>();
                firstIndex = -1;
            }
        }

        Collections.sort(out, (one, two) -> compareSquares(one.getTiles().get(0), two.getTiles().get(0)));

        return out;
    }

    /** Every switch square on a leg autonomy uses, asked for on their own: one turnout length a page. */
    public Set<TileKey> switchesALengthRuleReads()
    {
        List<TileKey> out = new ArrayList<>();

        if (owner.store == null || owner.reducer == null || owner.getGraph() == null) return new LinkedHashSet<>(out);

        Set<TileKey> seen = new HashSet<>();

        for (List<TileKey> leg : legsOnce())
        {
            for (TileKey tile : leg)
            {
                if (isSwitchSquare(tile) && seen.add(tile)) out.add(tile);
            }
        }

        Collections.sort(out, this::compareSquares);

        return new LinkedHashSet<>(out);
    }

    /**
     * The pieces still needing a length, ordered as `stretchesALengthRuleReads` orders them: those whose squares add up
     * to nothing (the store keeps 0 and "not given" alike).
     */
    public List<Stretch> stretchesNeedingALength()
    {
        List<Stretch> out = new ArrayList<>();

        for (Stretch stretch : stretchesALengthRuleReads())
        {
            if (needsALength(stretch)) out.add(stretch);
        }

        return out;
    }

    /** The pieces needing a length with a square on this page, which Mass Assign Lengths walks. */
    public List<Stretch> stretchesNeedingALengthOn(String page)
    {
        List<Stretch> out = new ArrayList<>();

        for (Stretch stretch : stretchesNeedingALength())
        {
            for (TileKey tile : stretch.getTiles())
            {
                if (tile.getPage() != null && tile.getPage().equals(page))
                {
                    out.add(stretch);

                    break;
                }
            }
        }

        return out;
    }

    /** The switch squares on this page with no length, which Mass Assign Lengths asks for together. */
    public Set<TileKey> switchesNeedingALengthOn(String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey tile : switchesALengthRuleReads())
        {
            if (tile.getPage() != null && tile.getPage().equals(page) && squareNeedsALength(tile)) out.add(tile);
        }

        return out;
    }

    /** Every square Unmeasured Track highlights: pieces adding up to nothing and switches with no length. */
    public Set<TileKey> squaresNeedingALength()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (Stretch stretch : stretchesNeedingALength()) out.addAll(stretch.getTiles());

        for (TileKey tile : switchesALengthRuleReads())
        {
            if (squareNeedsALength(tile)) out.add(tile);
        }

        for (TileKey tile : sharedSquaresALengthRuleReads())
        {
            if (squareNeedsALength(tile)) out.add(tile);
        }

        return out;
    }

    /** The least whole length `assignStretchLength` accepts for a piece (OB-274): 0, or what it already holds. */
    public int leastWholeLengthOf(Stretch stretch)
    {
        if (stretch == null) return 0;

        int measured = measuredIn(stretch);

        return measured > 0 ? measured : 0;
    }

    /**
     * Shares a piece's length (at least 1) evenly over its squares, writing only a piece that adds up to nothing.  A
     * leftover unit goes first to a square a train stands on (OB-278); the rules read only the total.
     */
    public boolean assignStretchLength(Stretch stretch, int wholeLength)
    {
        if (stretch == null || wholeLength < 0 || measuredIn(stretch) > 0) return false;

        // A deliberate 0 is an answer (OB-274): measured track of no length to every rule but the own-tail one
        // (OB-300).
        if (wholeLength == 0)
        {
            for (TileKey tile : stretch.getTiles()) owner.store.answerTileLengthZero(tile);

            owner.touched();

            return true;
        }

        List<TileKey> order = new ArrayList<>();

        for (TileKey tile : stretch.getTiles())
        {
            if (owner.store.isStation(tile) || owner.stations().isTurnAround(tile)) order.add(tile);
        }

        for (TileKey tile : stretch.getTiles())
        {
            if (!order.contains(tile)) order.add(tile);
        }

        int each = wholeLength / order.size();
        int over = wholeLength % order.size();

        for (int i = 0; i < order.size(); i++) owner.store.setTileLength(order.get(i), each + (i < over ? 1 : 0));

        owner.touched();

        return true;
    }

    /** Gives one turnout length to every switch here that has none; true if it was written. */
    public boolean assignSwitchLength(Collection<TileKey> switches, int length)
    {
        if (switches == null || switches.isEmpty() || length < 0) return false;

        boolean wrote = false;

        for (TileKey tile : switches)
        {
            if (owner.store.getTileLength(tile) > 0) continue;

            // 0 answers it (OB-274): two switches back to back are adjacent tracks
            if (length == 0)
            {
                if (owner.store.isTileLengthAnswered(tile)) continue;

                owner.store.answerTileLengthZero(tile);
            }
            else
            {
                owner.store.setTileLength(tile, length);
            }

            wrote = true;
        }

        if (wrote) owner.touched();

        return wrote;
    }

    /**
     * This page's stations with no maximum train length, row by row, for Mass Assign Station Max Train Lengths.  Asks
     * `hasNoMaximumTrainLength` as the notice does, without the notice's gate.
     */
    public List<TileKey> stationsWithoutAMaximumOn(String page)
    {
        if (owner.store == null || page == null) return new ArrayList<>();

        List<TileKey> out =
            new ArrayList<>(owner.pointsWhere(square -> page.equals(square.getPage()) && hasNoMaximumTrainLength(square)));

        out.sort(Comparator.comparingInt(TileKey::getY).thenComparingInt(TileKey::getX));

        return out;
    }

    /**
     * Gives a station its maximum train length if it has none yet (one set meanwhile is kept).  0 is refused: to the
     * railway 0 is "any length".
     */
    public boolean assignMaxTrainLength(TileKey station, int length)
    {
        if (station == null || length < 1 || !hasNoMaximumTrainLength(station)) return false;

        owner.stations().setPointProperty(station, "maxTrainLength", length);

        return true;
    }

    /** Whether this square is a running-graph station taking a train of any length (no maximum, or 0). */
    private boolean hasNoMaximumTrainLength(TileKey square)
    {
        if (owner.reducer == null || owner.store == null || !owner.reducer.getPoints().containsKey(square) || !owner.store.isStation(square))
        {
            return false;
        }

        Object value = owner.stations().getPointProperty(square, "maxTrainLength");

        return !(value instanceof Number) || ((Number) value).intValue() <= 0;
    }

    /**
     * Every leg once, in the direction whose key sorts first, so the answer does not depend on edge order: those on one
     * page before those crossing pages, as the first to reach a square keeps it, then by page id, which a rename keeps
     * (OB-684).
     */
    private List<List<TileKey>> legsOnce()
    {
        TreeMap<String, List<TileKey>> byRun = new TreeMap<>();

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            List<TileKey> line = new ArrayList<>();

            line.add(edge.getStart());

            for (GraphReducer.TileStep step : edge.getPath()) line.add(step.getTile());

            line.add(edge.getEnd());

            String key = legKey(line);

            String direction = byPageId(edge.getStart()) + " > " + byPageId(edge.getEnd());

            List<TileKey> known = byRun.get(key);

            if (known == null || direction.compareTo(byPageId(known.get(0)) + " > " + byPageId(known.get(known.size() - 1))) < 0)
            {
                byRun.put(key, line);
            }
        }

        return new ArrayList<>(byRun.values());
    }

    /**
     * Squares more than one leg runs OVER (crossings, double curves with track on both roads), cut out of every piece
     * and asked for alone, or a piece's shared length would count on the other road too.  Not sensors or switches.
     */
    public Set<TileKey> sharedSquaresALengthRuleReads()
    {
        List<TileKey> out = new ArrayList<>();

        if (owner.store == null || owner.reducer == null || owner.getGraph() == null) return new LinkedHashSet<>(out);

        Map<TileKey, Integer> crossedBy = new LinkedHashMap<>();

        for (List<TileKey> leg : legsOnce())
        {
            // Occurrences, not legs: a figure of eight runs one leg over its own crossing twice.
            for (int i = 1; i + 1 < leg.size(); i++) crossedBy.merge(leg.get(i), 1, Integer::sum);
        }

        for (Map.Entry<TileKey, Integer> entry : crossedBy.entrySet())
        {
            // Not a route tile: it takes no length (OB-273).
            if (entry.getValue() > 1 && !isSwitchSquare(entry.getKey())
                && !takesNoLength(entry.getKey())
                && owner.directions().getRoutes(entry.getKey()).size() > 1)
            {
                out.add(entry.getKey());
            }
        }

        Collections.sort(out, this::compareSquares);

        return new LinkedHashSet<>(out);
    }

    /** The shared squares on this page with no length, which Mass Assign Lengths asks for together. */
    public Set<TileKey> sharedSquaresNeedingALengthOn(String page)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey tile : sharedSquaresALengthRuleReads())
        {
            if (tile.getPage() != null && tile.getPage().equals(page) && squareNeedsALength(tile)) out.add(tile);
        }

        return out;
    }

    private boolean takesNoLength(TileKey tile)
    {
        LayoutDiagramComponent component = owner.getGraph().getTiles().get(tile);

        return component != null && TilePorts.takesNoLength(component.getType());
    }

    /**
     * Whether a length rule's piece is cut here, as `GraphReducer.boundsTheRoom` cuts the room walk: a switch or a
     * permanent turnout (OB-233), but not a square of a two-square crossing (OB-320).
     */
    private boolean isSwitchSquare(TileKey tile)
    {
        LayoutDiagramComponent component = owner.getGraph().getTiles().get(tile);

        if (component == null || owner.getGraph().crossingPartner(tile) != null) return false;

        return component.isSwitch() || TileGraph.isPermanentTurnout(component.getType());
    }

    /**
     * Whether a berth's room ends here: a switch or permanent turnout (OB-233), or a crossing another road runs over.
     * Errs to warning where that road is unreachable.
     */
    private boolean endsTheBerthsRoom(TileKey tile, TileKey berth)
    {
        LayoutDiagramComponent component = owner.getGraph().getTiles().get(tile);

        if (component == null) return false;

        // A two-square crossing is a crossing (OB-320), not two turnouts
        if (owner.getGraph().crossingPartner(tile) != null) return anotherRoadRunsOver(tile, berth);

        if (component.isSwitch() || TileGraph.isPermanentTurnout(component.getType())) return true;

        return component.getType() == LayoutDiagramComponent.componentType.CROSSING && anotherRoadRunsOver(tile, berth);
    }

    /** Whether a road not starting or ending at this berth runs over this square (`TrainFit.whyABerthCannotHoldIt`). */
    private boolean anotherRoadRunsOver(TileKey tile, TileKey berth)
    {
        if (owner.reducer == null) return false;

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            if (berth.equals(edge.getStart()) || berth.equals(edge.getEnd())) continue;

            for (GraphReducer.TileStep step : edge.getPath())
            {
                if (tile.equals(step.getTile())) return true;
            }
        }

        return false;
    }

    /** By page, then row, then column. */
    private int compareSquares(TileKey x, TileKey y)
    {
        int byPage = String.valueOf(x.getPage()).compareTo(String.valueOf(y.getPage()));

        if (byPage != 0) return byPage;
        if (x.getY() != y.getY()) return Integer.compare(x.getY(), y.getY());

        return Integer.compare(x.getX(), y.getX());
    }

    private String legKey(Collection<TileKey> tiles)
    {
        TreeSet<String> names = new TreeSet<>();
        Set<String> pages = new HashSet<>();

        for (TileKey tile : tiles)
        {
            names.add(byPageId(tile));
            pages.add(tile.getPage());
        }

        return pages.size() + names.toString();
    }

    private String byPageId(TileKey tile)
    {
        return owner.store.pageNameToId.getOrDefault(tile.getPage(), tile.getPage()) + ":" + tile.getX() + "," + tile.getY();
    }

    /** Whether a piece still needs asking: nothing measured, not answered 0 (OB-274); a new square reopens it. */
    public boolean needsALength(Stretch stretch)
    {
        if (stretch == null || measuredIn(stretch) > 0) return false;

        for (TileKey tile : stretch.getTiles())
        {
            if (!owner.store.isTileLengthAnswered(tile)) return true;
        }

        return false;
    }

    /** Whether a switch or shared square still needs asking: neither measured nor answered 0 (OB-274). */
    private boolean squareNeedsALength(TileKey tile)
    {
        return owner.store.getTileLength(tile) <= 0 && !owner.store.isTileLengthAnswered(tile);
    }

    private int measuredIn(Stretch stretch)
    {
        int total = 0;

        for (TileKey tile : stretch.getTiles()) total += Math.max(0, owner.store.getTileLength(tile));

        return total;
    }

    /** What Mass Assign Lengths asks a length for, square to answer key (OB-297): pieces, page switches, crossings. */
    Map<TileKey, String> piecesToMeasure()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        int piece = 0;

        for (Stretch stretch : stretchesNeedingALength())
        {
            piece++;

            for (TileKey tile : stretch.getTiles()) out.put(tile, "piece " + piece);
        }

        for (TileKey tile : switchesALengthRuleReads())
        {
            if (!out.containsKey(tile) && squareNeedsALength(tile)) out.put(tile, "switches on " + tile.getPage());
        }

        for (TileKey tile : sharedSquaresALengthRuleReads())
        {
            if (!out.containsKey(tile) && squareNeedsALength(tile)) out.put(tile, "crossings on " + tile.getPage());
        }

        return out;
    }

    /**
     * Every station with a maximum train length above 0, and every square with a negative one, which `Layout.fromJSON`
     * refuses outright.
     */
    public List<TileKey> tilesWithAMaxTrainLength()
    {
        return owner.tilesWhere((key, point) ->
        {
            if (!(point.opt("maxTrainLength") instanceof Number)) return false;

            int maximum = ((Number) point.opt("maxTrainLength")).intValue();

            // Stations only (OB-291), but a negative one anywhere: it still stops the railway loading.
            TileKey tile = AutonomyCompanionStore.parseTileKey(key);

            return maximum < 0 || (maximum != 0 && tile != null && owner.store.isStation(tile));
        });
    }

    /** Takes the maximum train length off every square, re-deriving once. */
    public int clearEveryMaxTrainLength()
    {
        List<TileKey> limited = tilesWithAMaxTrainLength();

        for (TileKey tile : limited) owner.writePointProperty(tile, "maxTrainLength", null);

        owner.deriveStationIndex();

        return limited.size();
    }

    public void setTileLength(TileKey tile, int length)
    {
        owner.store.setTileLength(tile, length);
        owner.touched();
    }

    /** Answers these squares 0 on purpose (OB-274), re-deriving once; `setTileLength(tile, 0)` removes the answer. */
    public void answerTileLengthsZero(Collection<TileKey> tiles)
    {
        if (tiles == null || tiles.isEmpty()) return;

        for (TileKey tile : tiles)
        {
            owner.store.setTileLength(tile, 0);
            owner.store.answerTileLengthZero(tile);
        }

        owner.touched();
    }

    /** Writes several squares' lengths and re-derives once. */
    public void setTileLengths(Map<TileKey, Integer> lengths)
    {
        if (lengths == null || lengths.isEmpty()) return;

        for (Map.Entry<TileKey, Integer> square : lengths.entrySet())
        {
            owner.store.setTileLength(square.getKey(), square.getValue() == null ? 0 : square.getValue());
        }

        owner.touched();
    }

    public List<TileKey> tilesWithALength()
    {
        return owner.store.tilesWithALength();
    }

    /** Forgets every length on every page, re-deriving once (FR-069); returns how many squares had a length. */
    public int clearEveryTileLength()
    {
        int cleared = owner.store.clearEveryTileLength();

        owner.touched();

        return cleared;
    }

    /**
     * Who stands where: the railway's trains, then the setup's placements of trains it lacks on squares it leaves free.
     */
    public Map<TileKey, String> trainsWhereTheyStand()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        Map<String, Object[]> railway = owner.railwayTrains();

        for (Map.Entry<String, Object[]> train : railway.entrySet())
        {
            out.putIfAbsent((TileKey) train.getValue()[0], train.getKey());
        }

        for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
        {
            if (placed.getValue() == null || railway.containsKey(placed.getValue())) continue;

            out.putIfAbsent(placed.getKey(), placed.getValue());
        }

        return out;
    }

    /** Squares holding a train with no length set, the railway's first; empty with no source (unknown is not unset). */
    Map<TileKey, String> placedTrainsWithoutLength()
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        if (owner.trainLengths == null) return out;

        for (Map.Entry<TileKey, String> placed : trainsWhereTheyStand().entrySet())
        {
            if (placed.getValue() == null || placed.getValue().trim().isEmpty()) continue;

            Integer length = owner.trainLengths.apply(placed.getValue());

            // Zero is unset to the railway: never too long.
            if (length == null || length <= 0) out.put(placed.getKey(), placed.getValue());
        }

        return out;
    }

    /**
     * Whether this railway models lengths at all (a measured tile, a station maximum, a train length): with none,
     * length notices would list things that are not wrong.
     */
    private boolean modelsAnyLength()
    {
        if (owner.store != null && owner.store.measuresAnyTrack()) return true;

        if (owner.reducer != null && owner.store != null)
        {
            for (TileKey square : owner.reducer.getPoints().keySet())
            {
                if (!owner.store.isStation(square)) continue;

                Object value = owner.stations().getPointProperty(square, "maxTrainLength");

                if (value instanceof Number && ((Number) value).intValue() > 0) return true;
            }
        }

        if (owner.trainLengths != null)
        {
            for (String standing : owner.placedLocomotives().values())
            {
                if (standing == null || standing.trim().isEmpty()) continue;

                Integer length = owner.trainLengths.apply(standing);

                if (length != null && length > 0) return true;
            }
        }

        return false;
    }

    /**
     * Stations taking a train of any length (FR-046), gated on the railway modeling any length, not track lengths:
     * `maxTrainLength` compares only with the train's own length.  Empty when the layout models no lengths anywhere.
     */

    Set<TileKey> stationsWithoutMaxLength()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (owner.reducer == null || owner.store == null) return out;

        if (!modelsAnyLength()) return out;

        for (TileKey square : owner.reducer.getPoints().keySet())
        {
            if (hasNoMaximumTrainLength(square)) out.add(square);
        }

        return out;
    }

    /** Whether any length-taking square of a leg has a length, which makes the berth rule judge it (OB-273). */
    private boolean anythingMeasuredOn(List<TileKey> squares)
    {
        // A leg answered 0 throughout is measured, at no length (`Edge.isMeasured`).
        boolean anySquare = false;
        boolean answeredThroughout = true;

        for (TileKey tile : squares)
        {
            if (owner.getGraph() != null && takesNoLength(tile)) continue;

            anySquare = true;

            if (owner.store.getTileLength(tile) > 0) return true;

            if (!owner.store.isTileLengthAnswered(tile)) answeredThroughout = false;
        }

        return anySquare && answeredThroughout;
    }

    /**
     * The track a parking berth's rule spends walking back from the berth over one leg until it stops (OB-288), as
     * `TrainFit.whyABerthCannotHoldIt` spends it.  Returns {measured length before the stop, squares before it with no
     * length, how it stops}.
     */
    private int[] berthTrackBeforeTheStop(List<TileKey> squares)
    {
        int held = 0;
        int unmeasured = 0;

        TileKey berth = squares.isEmpty() ? null : squares.get(squares.size() - 1);

        for (int at = squares.size() - 1; at >= 0; at--)
        {
            TileKey tile = squares.get(at);

            if (owner.getGraph() != null && takesNoLength(tile)) continue;

            if (owner.getGraph() != null && berth != null && endsTheBerthsRoom(tile, berth))
            {
                return new int[] {held, unmeasured, anotherRoadRunsOver(tile, berth) ? 1 : 2};
            }

            int length = owner.store.getTileLength(tile);

            held += Math.max(0, length);

            // An answered 0 is not missing.
            if (length <= 0 && !owner.store.isTileLengthAnswered(tile)) unmeasured++;
        }

        return new int[] {held, unmeasured, 0};
    }

    /**
     * Parking berths whose approach is measured in part, the state that refuses trains that fit; asked per arriving leg
     * against the station's longest train (OB-288, MT-552).  Maps each station to how many squares of its approach
     * before the stop still have no length.
     */
    public Map<TileKey, Integer> stationsWithAHalfMeasuredApproach()
    {
        Map<TileKey, Integer> out = new LinkedHashMap<>();

        if (owner.reducer == null || owner.store == null) return out;

        for (TileKey square : owner.reducer.getPoints().keySet())
        {
            if (!owner.store.isStation(square)) continue;

            // Stations autonomy chooses are exempt from the rule, so not warned about.
            if (owner.stations().isAutoDestination(square)) continue;

            Object stated = owner.stations().getPointProperty(square, "maxTrainLength");

            int longest = stated instanceof Number ? ((Number) stated).intValue() : 0;

            // One approach at a time: the walk judges the approach a train arrives on.
            int worst = 0;

            for (GraphReducer.ReducedEdge arriving : owner.reducer.getEdges())
            {
                if (!arriving.getEnd().equals(square)) continue;

                // Not a side no train stops from (MT-552).
                if (owner.stations().getBarredArrivals(square).contains(arriving.getEntrySide())) continue;

                boolean anyMeasured = false;

                // The path and the berth itself, which the walk spends first (OB-278).
                List<TileKey> squares = new ArrayList<>();

                for (GraphReducer.TileStep step : arriving.getPath()) squares.add(step.getTile());

                squares.add(square);

                // Measured anywhere on the leg makes the rule judge it, as for the run-in notice.
                anyMeasured = anythingMeasuredOn(squares);

                if (!anyMeasured) continue;

                // Not where the measured track before the stop holds its longest train (OB-288, MT-552);
                // only holes before the stop count.
                int[] before = berthTrackBeforeTheStop(squares);

                if (longest > 0 && before[0] >= longest) continue;

                if (before[1] > worst) worst = before[1];
            }

            if (worst > 0) out.put(square, worst);
        }

        return out;
    }

    /**
     * Stations told they hold more train than their run-in measures (FR-087).  Maps each station to {the stated
     * maximum, the smallest measured room}, and at a platform with a refusing figure under its maximum, that figure
     * third.  Silent without a maximum or with no track measured.
     */
    Map<TileKey, int[]> runInsShorterThanTheBerth()
    {
        return runInFigures(null, owner.checks().builtForInspection(), null);
    }

    /**
     * The walk behind `runInsShorterThanTheBerth`, collecting too into `givenNoRoom` (null: nobody asks) the parking
     * berths given no room by a way in answered 0 throughout.  `built` and `named` (null: asked of the builder) give
     * the refusing figures.
     */
    Map<TileKey, int[]> runInFigures(Set<TileKey> givenNoRoom, JSONObject built,
        Map<String, TileKey> named)
    {
        Map<TileKey, int[]> out = new LinkedHashMap<>();

        Map<TileKey, Integer> refusing = refusingFigures(built, named);

        if (owner.reducer == null || owner.store == null) return out;

        if (!owner.store.measuresAnyTrack()) return out;

        for (TileKey square : owner.reducer.getPoints().keySet())
        {
            if (!owner.store.isStation(square)) continue;

            Object value = owner.stations().getPointProperty(square, "maxTrainLength");

            int max = value instanceof Number ? ((Number) value).intValue() : 0;

            if (max <= 0) continue;

            int worst = -1;

            for (GraphReducer.ReducedEdge arriving : owner.reducer.getEdges())
            {
                if (!arriving.getEnd().equals(square)) continue;

                if (owner.stations().getBarredArrivals(square).contains(arriving.getEntrySide())) continue;

                int room = arriving.getRoomAtTheEnd();

                // A parking berth's room ends where the berth rule stops, at a crossing too; a choosable platform keeps
                // the room walk's figure.  With nothing spent before the stop, every train is refused there, so no
                // figure is quoted.
                boolean theBerthRulesFigure = false;

                if (!owner.stations().isAutoDestination(square))
                {
                    List<TileKey> squares = new ArrayList<>();

                    for (GraphReducer.TileStep step : arriving.getPath()) squares.add(step.getTile());

                    squares.add(square);

                    int[] before = berthTrackBeforeTheStop(squares);

                    if (before[2] == 1 && anythingMeasuredOn(squares) && (room <= 0 || before[0] < room))
                    {
                        if (before[0] == 0 && before[1] > 0) continue;

                        room = before[0];
                        theBerthRulesFigure = true;

                        // Nothing before the stop, answered so: a warning of its own.
                        if (room == 0)
                        {
                            if (givenNoRoom != null) givenNoRoom.add(square);

                            continue;
                        }
                    }
                }

                if (room == Integer.MIN_VALUE)
                {
                    // No switch: the guard keeps walking back, unless the train turns where this edge starts.
                    if (!owner.stations().isTurnAround(arriving.getStart())) continue;

                    room = arriving.getLength();
                }

                // Unmeasured is unknown, not short: -1 is "bounded, nothing measured".
                if ((room <= 0 && !theBerthRulesFigure) || room >= max) continue;

                if (worst < 0 || room < worst) worst = room;
            }

            // At a platform, the shortest way in: a longer train is refused there.
            Integer refusedAbove = owner.stations().isAutoDestination(square) ? refusing.get(square) : null;

            if (worst >= 0)
            {
                // Never under {3}, as both are taken over the same ways in; given where it equals {3}.
                out.put(square, refusedAbove != null && refusedAbove > 0 && refusedAbove < max
                    ? new int[] {max, worst, refusedAbove} : new int[] {max, worst});
            }
        }

        return out;
    }

    /**
     * The figure a train is refused above at each platform: the least, over the notice's own ways in
     * (`roomTheNoticeQuotes`), of what `TrainFit.whyTooLongForThisRoute` refuses above (FR-087).  Off the built railway,
     * as a square's copies are its directions.  Empty when the setup does not build.
     */
    private Map<TileKey, Integer> refusingFigures(JSONObject built, Map<String, TileKey> named)
    {
        Map<TileKey, Integer> out = new HashMap<>();

        if (built == null || !built.has("points") || !built.has("edges")) return out;

        Map<String, TileKey> byName = named != null ? named : owner.builder(null).tilesByName();

        // Where a train stops, where the route in stops (started or turned there), and where nothing runs.
        Set<String> stops = new HashSet<>();
        Set<String> setsOff = new HashSet<>();
        Set<String> turns = new HashSet<>();
        Set<String> off = new HashSet<>();

        JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject point = points.getJSONObject(i);

            String name = point.getString("name");

            // Switched off, nothing passes or arrives.
            if (!point.optBoolean("active", true)) off.add(name);

            if (point.optBoolean("station", false))
            {
                stops.add(name);
                setsOff.add(name);
            }

            if (point.optBoolean("reversing", false)) setsOff.add(name);

            if (point.optBoolean("reversing", false) || point.optBoolean("terminus", false)) turns.add(name);
        }

        List<JSONObject> legs = new ArrayList<>();
        Map<TileKey, List<JSONObject>> waysIn = new LinkedHashMap<>();

        JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++)
        {
            JSONObject edge = edges.getJSONObject(i);

            // Into a switched-off point no leg runs; out of one, only the first.
            if (off.contains(edge.getString("end"))) continue;

            legs.add(edge);

            if (!stops.contains(edge.getString("end"))) continue;

            TileKey square = byName.get(edge.getString("end"));

            if (square != null && roomTheNoticeQuotes(edge, turns) > 0)
            {
                waysIn.computeIfAbsent(square, k -> new ArrayList<>()).add(edge);
            }
        }

        for (Map.Entry<TileKey, List<JSONObject>> platform : waysIn.entrySet())
        {
            Map<JSONObject, Integer> routeIn = routesIn(platform.getKey(), byName, legs, stops, setsOff);

            for (JSONObject edge : platform.getValue())
            {
                Integer walked = routeIn.get(edge);

                if (walked == null) continue;

                out.merge(platform.getKey(), Math.max(roomTheNoticeQuotes(edge, turns), walked), Math::min);
            }
        }

        return out;
    }

    /**
     * The room `{3}` is taken over for a leg into a platform: past a switch, what is measured there (-1 where nothing);
     * from a copy trains turn at, the leg's length; else 0, as the room walk keeps walking back.
     * @return the room, 0 or less where it gives none
     */
    private static int roomTheNoticeQuotes(JSONObject leg, Set<String> turns)
    {
        if (leg.has("roomAtTheEnd")) return leg.optInt("roomAtTheEnd", -1);

        return turns.contains(leg.getString("start")) ? leg.optInt("length", 0) : 0;
    }

    /** Whether a built leg was answered 0 at every place (`Edge.isMeasured`). */
    private static boolean answeredThroughout(JSONObject leg)
    {
        JSONArray places = leg.optJSONArray("places");

        if (places == null || places.length() == 0) return false;

        for (int i = 0; i < places.length(); i++)
        {
            if (!places.getJSONObject(i).optBoolean("answered", false)) return false;
        }

        return true;
    }

    /**
     * The least the route in counts for a train coming along each built leg towards this platform
     * (`TrainFit.measuredRouteIn`), lowered until nothing changes so a loop of sensors is walked whole.  The route in
     * stops at a start or turn copy (`setsOff`) and at an unmeasured leg; never through the platform's own square.
     */
    private static Map<JSONObject, Integer> routesIn(TileKey platform,
        Map<String, TileKey> byName, List<JSONObject> legs, Set<String> stops,
        Set<String> setsOff)
    {
        Set<String> own = new HashSet<>();

        for (Map.Entry<String, TileKey> point : byName.entrySet())
        {
            if (platform.equals(point.getValue())) own.add(point.getKey());
        }

        Map<String, List<JSONObject>> into = new HashMap<>();
        Map<String, List<String>> onward = new HashMap<>();

        for (JSONObject leg : legs)
        {
            into.computeIfAbsent(leg.getString("end"), k -> new ArrayList<>()).add(leg);
            onward.computeIfAbsent(leg.getString("start"), k -> new ArrayList<>()).add(leg.getString("end"));
        }

        Set<String> reached = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>();

        for (String stop : stops)
        {
            if (!own.contains(stop) && reached.add(stop)) todo.push(stop);
        }

        while (!todo.isEmpty())
        {
            for (String next : onward.getOrDefault(todo.pop(), Collections.<String>emptyList()))
            {
                if (!own.contains(next) && reached.add(next)) todo.push(next);
            }
        }

        Map<JSONObject, Integer> way = new IdentityHashMap<>();

        boolean lowered = true;

        while (lowered)
        {
            lowered = false;

            for (JSONObject leg : legs)
            {
                String from = leg.getString("start");

                if (own.contains(from) || !reached.contains(from)) continue;

                int length = leg.optInt("length", 0);

                Integer least;

                if (length <= 0 && !answeredThroughout(leg))
                {
                    least = 0;
                }
                else if (setsOff.contains(from))
                {
                    least = length;
                }
                else
                {
                    Integer before = null;

                    for (JSONObject previous : into.getOrDefault(from,
                        Collections.<JSONObject>emptyList()))
                    {
                        Integer known = way.get(previous);

                        if (known != null && (before == null || known < before)) before = known;
                    }

                    least = before == null ? null : length + before;
                }

                Integer had = way.get(leg);

                if (least != null && (had == null || least < had))
                {
                    way.put(leg, least);

                    lowered = true;
                }
            }
        }

        return way;
    }

    /**
     * Must-turn stations reached by more than one unbarred side (MT-361), an ERROR the user has to fix.  Counted as
     * sides, not edges (a portal arrives by a real side).  Maps each square to how many unbarred sides reach it.
     */
    public Map<TileKey, Integer> terminiWithTwoWaysIn()
    {
        Map<TileKey, Integer> out = new LinkedHashMap<>();

        if (owner.reducer == null || owner.store == null) return out;

        Map<TileKey, Set<Side>> barred = owner.stations().barredArrivals();

        for (TileKey tile : owner.stations().mandatoryTurnTiles())
        {
            if (!owner.store.isStation(tile)) continue;

            Set<Side> sides = new LinkedHashSet<>();

            for (GraphReducer.ReducedEdge arriving : owner.reducer.getEdges())
            {
                if (!arriving.getEnd().equals(tile)) continue;

                Side entry = arriving.getEntrySide();

                if (entry == null) continue;

                Set<Side> shut = barred.get(tile);

                if (shut != null && shut.contains(entry)) continue;

                sides.add(entry);
            }

            if (sides.size() > 1) out.put(tile, sides.size());
        }

        return out;
    }
}
