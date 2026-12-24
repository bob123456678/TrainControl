package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.function.Function;
import java.util.function.Predicate;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.Run;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Route;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONObject;
import org.traincontrol.automation.Point;

/** A session's files brought up to date as they open, and what it says about what it brought. */
public final class SetupMigration
{
    private final AutonomySession owner;

    SetupMigration(AutonomySession owner)
    {
        this.owner = owner;
    }

    Map<TileKey, String> broughtToTheirArrows = new LinkedHashMap<>();
    List<String> offTheContact = new ArrayList<>();
    final Set<String> describedConfigurations = new HashSet<>();

    /** Each configuration's sentences once from open on, as it opens or before its save drops them (OB-611). */
    void describeTheOtherCurves()
    {
        if (describedConfigurations.add(String.valueOf(owner.store.getActiveConfiguration())))
            offTheContact.addAll(arrivalsOffTheContact());
    }

    /** A sentence per double curve with track only, settings or out of service by its road without the contact. */
    private List<String> arrivalsOffTheContact()
    {
        List<String> out = new ArrayList<>();
        owner.graph.getTiles().forEach((square, component) ->
        {
            Predicate<Side> off = side -> TilePorts.passesTheSensor(component, side);
            Function<String, String> say = key -> I18n.f(key, owner.stations().describeTile(square), square.getX() + "," + square.getY(),
                square.getPage());
            boolean station = owner.store.isStation(square);
            Object rows = owner.stations().getPointProperty(square, Point.TRAINS_BY_SIDE);
            boolean listed = rows instanceof JSONObject
                && Arrays.stream(Side.values()).anyMatch(side -> off.test(side) && ((JSONObject) rows).has(side.name()));
            Set<Side> track = Arrays.stream(Side.values()).filter(side -> owner.graph.landing(square, side) != null)
                .collect(Collectors.toSet());
            String key = station && !track.isEmpty() && track.stream().allMatch(off) ? "autosetup.log.stationOffTheContact"
                : station && (listed || owner.store.getBarredArrivals(square).stream().anyMatch(off))
                ? "autosetup.log.arrivalOffTheContact" : listed ? "autosetup.log.listsOffTheContact" : null;
            if (key != null) out.add(say.apply(key));
            if (Boolean.FALSE.equals(owner.stations().getPointProperty(square, "active")) && track.stream().filter(off).count() > 1)
                out.add(say.apply("autosetup.log.outOfServiceOffTheContact"));
        });
        return out;
    }

    /** The squares whose directions now run as their arrows show, each to a sentence for the log (OB-351). */
    public Map<TileKey, String> getSquaresBroughtToTheirArrows()
    {
        return Collections.unmodifiableMap(broughtToTheirArrows);
    }

    /** @return why the setup could not be saved with squares brought to their arrows, or null */
    public String getArrowsSaveFailure()
    {
        return arrowsSaveFailure;
    }

    String arrowsSaveFailure;

    boolean arrowsSaveFailureToSay;

    /** The sentences for the squares brought to their arrows, handed over once. */
    public List<String> takeSquaresBroughtToTheirArrows()
    {
        List<String> out = new ArrayList<>(broughtToTheirArrows.values());
        out.addAll(offTheContact);
        offTheContact = new ArrayList<>();

        if (arrowsSaveFailureToSay)
        {
            out.add(I18n.f("autosetup.log.followsItsArrowsNotSaved", arrowsSaveFailure));

            arrowsSaveFailureToSay = false;
        }

        broughtToTheirArrows = new LinkedHashMap<>();

        return out;
    }

    /** A sentence per switch square brought to its arrows (OB-351), and per run brought to one direction (OB-361). */
    Map<TileKey, String> sentencesForWhatWasBrought()
    {
        Map<TileKey, String> out = sentencesFor(owner.graph.getNormalizedToArms().keySet());

        for (Map.Entry<TileKey, Map<TileKey, Map<RouteId, Direction>>> brought : owner.graph.getNormalizedRuns().entrySet())
        {
            TileKey leader = brought.getKey();

            // Not a square just built over taking its run's direction: that is the edit itself (OB-361)
            if (owner.joiningTheirRuns.containsAll(brought.getValue().keySet())) continue;

            Run run = owner.graph.runs().get(leader);

            Direction now = owner.graph.runsAs(leader);

            if (run == null || now == null) continue;

            List<TileKey> tiles = run.getTiles();

            TileKey last = tiles.get(tiles.size() - 1);

            String way;

            if (now == Direction.NONE)
            {
                way = I18n.t("autosetup.log.runClosed");
            }
            else
            {
                Route road = owner.graph.getRoutes(leader).values().iterator().next();

                Side toward = now == Direction.TOWARD_A ? road.getA() : road.getB();

                TileKey end = toward == owner.graph.sideTowardNeighbour(leader, tiles.get(1)) ? last : leader;

                way = I18n.f("autosetup.log.runOneWay", end.getX() + "," + end.getY());
            }

            out.put(leader, I18n.f("autosetup.log.runBroughtIntoLine", leader.getX() + "," + leader.getY(),
                last.getX() + "," + last.getY(), leader.getPage(), way));
        }

        return out;
    }

    /** For each square: what it is, where, and the arms trains may now leave it by. */
    private Map<TileKey, String> sentencesFor(Collection<TileKey> squares)
    {
        Map<TileKey, String> out = new LinkedHashMap<>();

        for (TileKey square : squares)
        {
            LayoutDiagramComponent component = owner.graph.getTiles().get(square);

            String named = owner.store.getPointName(square);

            String what = named != null && !named.trim().isEmpty() ? named.trim()
                : component != null && !component.toSimpleString().isEmpty() ? component.toSimpleString()
                : I18n.t("autosetup.log.followsItsArrowsSquare");

            out.put(square, I18n.f("autosetup.log.followsItsArrows", what, square.getX() + "," + square.getY(),
                square.getPage(), TileGraph.armsInWords(owner.graph.armMask(square), owner.graph.armsOf(square))));
        }

        return out;
    }

    Map<TileKey, TileKey> foldedRouteTiles = new LinkedHashMap<>();

    /** @return route tile to the square that took its length as this setup was opened, empty when none */
    public Map<TileKey, TileKey> getFoldedRouteTiles()
    {
        return Collections.unmodifiableMap(foldedRouteTiles);
    }

    /**
     * Moves any length a route tile holds onto the track beside it, keeping the total: a route tile takes no length
     * (OB-273) but the room and tail sums still add it.  Plain track before a switch, never a sensor; with no neighbor
     * it keeps its length.
     */
    public Map<TileKey, TileKey> foldRouteTileLengths()
    {
        Map<TileKey, TileKey> moved = new LinkedHashMap<>();

        if (owner.graph == null) return moved;

        for (Map.Entry<TileKey, LayoutDiagramComponent> tile
            : new LinkedHashMap<>(owner.graph.getTiles()).entrySet())
        {
            if (tile.getValue() == null || !TilePorts.takesNoLength(tile.getValue().getType())) continue;

            int length = owner.store.getTileLength(tile.getKey());

            if (length <= 0) continue;

            TileKey into = null;

            for (TileKey beside : owner.graph.trackBesideARouteTile(tile.getKey()))
            {
                LayoutDiagramComponent track = owner.graph.getTiles().get(beside);

                if (track == null || track.isFeedback()) continue;

                if (into == null) into = beside;

                if (!track.isSwitch())
                {
                    into = beside;

                    break;
                }
            }

            if (into == null) continue;

            owner.store.setTileLength(into, Math.max(0, owner.store.getTileLength(into)) + length);
            owner.store.setTileLength(tile.getKey(), 0);

            moved.put(tile.getKey(), into);
        }

        return moved;
    }

    /** Drops arrival restrictions naming sides the square no longer has, so an edit back to that shape revives none. */
    void forgetArrivalsThatNoLongerExist()
    {
        describeTheOtherCurves();
        for (Map.Entry<TileKey, Set<Side>> entry
            : new LinkedHashMap<>(owner.store.getBarredArrivals()).entrySet())
        {
            // Only squares this setup can see: excluding a page must be reversible, so its restrictions stay
            if (!owner.getStationIndex().squares().contains(entry.getKey())) continue;

            // The piece's own sides, as one that meets no track for now stays closed (OB-704)
            LayoutDiagramComponent sensor = owner.graph.getTiles().get(entry.getKey());
            Set<Side> live = new LinkedHashSet<>(entry.getValue());

            live.removeIf(side -> !TilePorts.contactRoad(sensor.getType(), sensor.getOrientation()).touches(side));

            if (live.size() != entry.getValue().size()) owner.store.setBarredArrivals(entry.getKey(), live);
        }
        // And trains listed by a side of a double curve's road without the contact (OB-609)
        owner.graph.getTiles().forEach((square, component) ->
        {
            Object grid = owner.stations().getPointProperty(square, Point.TRAINS_BY_SIDE);
            if (!(grid instanceof JSONObject)) return;
            JSONObject rows = new JSONObject(grid.toString());
            for (Side side : Side.values()) if (TilePorts.passesTheSensor(component, side)) rows.remove(side.name());
            if (rows.length() == ((JSONObject) grid).length()) return;
            if (rows.length() == 0) owner.stations().setPointProperty(square, Point.TRAINS_BY_SIDE, null);
            else owner.stations().storeGrid(square, rows);
        });
    }

    List<String> migrationFailures = new ArrayList<>();

    public List<String> getMigrationFailures()
    {
        return Collections.unmodifiableList(migrationFailures);
    }

    /** The pages it did rewrite, to report: `saveChanges` keeps a `.cs2.bak` the first time. */
    List<String> migratedPages = new ArrayList<>();

    public List<String> getMigratedPages()
    {
        return Collections.unmodifiableList(migratedPages);
    }

    int migratedCaptions;

    public int getMigratedCaptions()
    {
        return migratedCaptions;
    }

    /**
     * Brings "Point:<name>" diagram labels into the setup as captions keyed by square, once; a label naming nothing is
     * dropped.  Setup first, so a failed page write leaves both and it reruns.  Returns the pages not written.
     */
    List<String> migrateStationLabels()
    {
        Map<LayoutDiagram, List<LayoutDiagramComponent>> found = new LinkedHashMap<>();

        boolean migrated = false;

        for (LayoutDiagram page : owner.pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component == null || component.getLabel() == null) continue;

                if (!component.getLabel().startsWith(AutonomySession.STATION_LABEL_PREFIX)) continue;

                if (!found.containsKey(page)) found.put(page, new ArrayList<LayoutDiagramComponent>());

                found.get(page).add(component);
            }
        }

        if (found.isEmpty()) return new ArrayList<>();

        Map<LayoutDiagram, Integer> takenFrom = new LinkedHashMap<>();

        for (Map.Entry<LayoutDiagram, List<LayoutDiagramComponent>> entry : found.entrySet())
        {
            for (LayoutDiagramComponent component : entry.getValue())
            {
                String name = component.getLabel().substring(AutonomySession.STATION_LABEL_PREFIX.length());

                TileKey where = new TileKey(entry.getKey().getName(),
                    component.getX(), component.getY());

                TileKey station = tileNamed(name);

                if (station != null)
                {
                    // One caption per station per page (OB-341): the setup's, chosen by somebody, stays; the label
                    // still leaves the page, or it would be found at every open.
                    if (!owner.captions().isCaptionedOnPage(station, where.getPage())) owner.store.setCaption(where, station);

                    migrated = true;

                    // Counted per page and totalled only once the page is written: a page whose write threw is in
                    // neither.
                    Integer soFar = takenFrom.get(entry.getKey());

                    takenFrom.put(entry.getKey(), soFar == null ? 1 : soFar + 1);
                }
            }
        }

        List<String> failures = new ArrayList<>();

        // Nothing to write: saving would create a setup for a layout with no autonomy and rewrite pages at every
        // launch.
        if (!migrated) return failures;

        try
        {
            owner.store.save();
        }
        catch (IOException e)
        {
            failures.add(String.valueOf(e.getMessage()));

            return failures;
        }

        for (Map.Entry<LayoutDiagram, List<LayoutDiagramComponent>> entry : found.entrySet())
        {
            boolean changed = false;

            for (LayoutDiagramComponent component : entry.getValue())
            {
                // Only labels that became a caption: dropping orphans meant not drawing them, not editing the diagram.
                String was = component.getLabel();

                if (was == null || !was.startsWith(AutonomySession.STATION_LABEL_PREFIX)) continue;

                if (tileNamed(was.substring(AutonomySession.STATION_LABEL_PREFIX.length())) == null) continue;

                // Emptied: the exporter writes no TEXT element without text.
                component.setLabel("");

                changed = true;
            }

            if (!changed) continue;

            try
            {
                entry.getKey().saveChanges(null, false);

                migratedPages.add(entry.getKey().getName());

                Integer took = takenFrom.get(entry.getKey());

                if (took != null) migratedCaptions += took;
            }
            catch (Exception e)
            {
                failures.add(entry.getKey().getName() + ": " + e.getMessage());
            }
        }

        return failures;
    }

    private TileKey tileNamed(String name)
    {
        if (name == null) return null;

        // Every named square, not only the reduction's (built without excluded pages, and excluding is reversible).
        for (Map.Entry<String, String> entry : owner.store.getPointNames().entrySet())
        {
            if (name.equals(entry.getValue()))
            {
                TileKey tile = AutonomyCompanionStore.parseTileKey(entry.getKey());

                if (tile != null) return tile;
            }
        }

        return null;
    }
}
