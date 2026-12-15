package org.traincontrol.automationui;

import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.function.Predicate;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.util.I18n;
import org.json.JSONArray;
import org.json.JSONObject;

/** A session's station guards and protecting signals (FR-096, FR-326), and the notices about them. */
public final class SetupGuards
{
    private final AutonomySession owner;

    SetupGuards(AutonomySession owner)
    {
        this.owner = owner;
    }

    /** The square of the first signal protecting a station, or null. */
    public TileKey getProtectingSignal(TileKey station)
    {
        // A station's only: a demoted square keeps its guards, guarding nothing
        return owner.store.isStation(station) ? owner.store.getProtectingSignal(station) : null;
    }

    /** The squares the signals protecting a station were picked on; `squaresOf` finds every square by address. */
    public List<TileKey> getProtectingSignals(TileKey station)
    {
        return owner.store.isStation(station) ? owner.store.getProtectingSignals(station) : new ArrayList<TileKey>();
    }

    /** A station's entry guards (FR-096) or exit guards, by address (FR-326); none for a square that is not a station. */
    public List<GuardSignal> getGuards(TileKey station, boolean entry)
    {
        return owner.store.isStation(station) ? owner.store.getGuards(station, entry) : new ArrayList<GuardSignal>();
    }

    /** Replaces a station's entry or exit guards, by address (FR-326). */
    void setGuards(TileKey station, boolean entry, List<GuardSignal> guards)
    {
        owner.store.setGuards(station, entry, guards);
        owner.touched();
    }

    /** Adds a guard to a station's entry or exit list (FR-326); returns why it was refused, or null. */
    public String addGuard(TileKey station, boolean entry, GuardSignal guard)
    {
        List<GuardSignal> paired = getGuards(station, entry);
        if (paired.stream().anyMatch(guard::sameDecoder)) return I18n.f("autosetup.ui.signalAlreadyPaired", guard.label());
        // NOT THE STATION'S OTHER GUARD (*"make sure the entry guard can never be the same as the exit guard"*).
        // The store refuses it as well; this is where the operator is told why.
        if (getGuards(station, !entry).stream().anyMatch(guard::sameDecoder))
        {
            return I18n.f(entry ? "autosetup.ui.signalIsTheExitGuard" : "autosetup.ui.signalIsTheEntryGuard",
                guard.label(), owner.stations().describeTile(station));
        }
        paired.add(guard);
        setGuards(station, entry, paired);
        return null;
    }

    /** Takes the guard on `guard`'s decoder off a station's entry or exit list; false where none was on it. */
    public boolean removeGuard(TileKey station, boolean entry, GuardSignal guard)
    {
        List<GuardSignal> paired = getGuards(station, entry);
        if (!paired.removeIf(guard::sameDecoder)) return false;
        setGuards(station, entry, paired);
        return true;
    }

    /**
     * A typed address as a guard, at a signal on the diagram carrying it if there is one.  With no protocol typed, that
     * of the signals carrying it; MM2 where none or both do (FR-326).
     */
    public GuardSignal typedGuard(int address, Accessory.accessoryDecoderType typed)
    {
        List<GuardSignal> onTheDiagram = new ArrayList<>();
        for (Accessory.accessoryDecoderType protocol : Accessory.accessoryDecoderType.values())
        {
            if (typed != null && protocol != typed) continue;
            squaresOf(new GuardSignal(address, protocol, null)).stream()
                .filter(square -> isPairableSignal(componentOn(square))).findFirst()
                .ifPresent(square -> onTheDiagram.add(new GuardSignal(address, protocol, square)));
        }
        GuardSignal chosen = new GuardSignal(address, typed, null);
        return onTheDiagram.size() == 1 ? onTheDiagram.get(0)
            : onTheDiagram.stream().filter(one -> one.protocol == chosen.protocol).findFirst().orElse(chosen);
    }

    /** Whether a square can be a station's guard: a SIGNAL with an address (isSignal() is true of a lamp). */
    public static boolean isPairableSignal(LayoutDiagramComponent component)
    {
        return component != null && component.getType() == LayoutDiagramComponent.componentType.SIGNAL
            && component.getAccessory() != null;
    }

    /** A signal's address or protocol edited on the diagram: every guard picked on its square follows (FR-326). */
    public boolean signalReaddressed(TileKey square, int address, Accessory.accessoryDecoderType protocol)
    {
        boolean changed = owner.store.readdressSignal(square, address, protocol);
        if (changed) owner.touched();
        return changed;
    }

    /** The accessory on a square of any page, as a guard picked there; null where there is none with an address. */
    public GuardSignal guardAt(TileKey square)
    {
        LayoutDiagramComponent component = componentOn(square);
        return component == null || !component.isAccessory() || component.getAddress() <= 0 ? null
            : new GuardSignal(component.getAddress(), component.getProtocol(), square);
    }

    /** Whether a switch or uncoupler is drawn at a guard's address on any page, which the guard throws (FR-326). */
    public boolean isSwitchAddress(GuardSignal guard)
    {
        java.util.function.Predicate<LayoutDiagramComponent> throwing = c -> c != null && (c.isSwitch() || c.isUncoupler());
        return squaresOf(guard).stream().map(this::componentOn).anyMatch(throwing)
            || owner.pages.stream().flatMap(page -> page.getAll().stream()).filter(throwing)
                .anyMatch(c -> c.getLogicalAddress() > 0 && c.answersToAccessoryAddress(guard.address, guard.protocol));
    }

    /** Every square on any page whose accessory has a guard's address and protocol, page by page (FR-326). */
    public List<TileKey> squaresOf(GuardSignal guard)
    {
        List<TileKey> out = new ArrayList<>();
        if (guard.address <= 0 && componentOn(guard.square) != null) out.add(guard.square);
        for (LayoutDiagram page : guard.address <= 0 ? Collections.<LayoutDiagram>emptyList() : owner.pages)
        {
            for (LayoutDiagramComponent component : page.getAll())
            {
                if (component.isAccessory() && component.getAddress() == guard.address
                    && component.getProtocol() == guard.protocol)
                {
                    out.add(new TileKey(page.getName(), component.getX(), component.getY()));
                }
            }
        }
        return out;
    }

    /** The squares of all these guards, each once. */
    public List<TileKey> squaresOfAll(List<GuardSignal> guards)
    {
        return guards.stream().flatMap(guard -> squaresOf(guard).stream()).distinct().collect(Collectors.toList());
    }

    private LayoutDiagramComponent componentOn(TileKey square)
    {
        for (LayoutDiagram page : square == null ? Collections.<LayoutDiagram>emptyList() : owner.pages)
        {
            if (page.getName().equals(square.getPage())) return page.getComponent(square.getX(), square.getY());
        }
        return null;
    }

    /** Pairs a station with a signal; a null signal unpairs. */
    public void setProtectingSignal(TileKey station, TileKey signal)
    {
        owner.store.setProtectingSignal(station, signal);
        owner.touched();
    }

    /** Replaces every signal protecting a station; empty or null unpairs. */
    public void setProtectingSignals(TileKey station, List<TileKey> signals)
    {
        owner.store.setProtectingSignals(station, signals);
        owner.touched();
    }

    /** The squares the signals guarding the way into a station were picked on (FR-096). */
    public List<TileKey> getEntrySignals(TileKey station)
    {
        return owner.store.isStation(station) ? owner.store.getEntrySignals(station) : new ArrayList<TileKey>();
    }

    /** Replaces every signal guarding the way into a station (FR-096); empty or null unpairs. */
    public void setEntrySignals(TileKey station, List<TileKey> signals)
    {
        owner.store.setEntrySignals(station, signals);
        owner.touched();
    }

    /** @return every square switched out of service (`active` FALSE), empty when none is */
    public Set<TileKey> shutTiles()
    {
        // FALSE.equals: absent, or not a boolean, means in service
        return new LinkedHashSet<>(
            owner.tilesWhere((key, point) -> Boolean.FALSE.equals(point.opt("active"))));
    }
    /**
     * Which accessories protect each station, by name: the running layout commands accessories by name, the store keeps
     * addresses (FR-326), on the diagram or not.  A guard with no address is left out.
     */
    public Map<TileKey, List<String>> protectingSignalNames()
    {
        return signalNames(stationsOnly(owner.store.getGuards(false)));
    }

    /** @return the entry-guard pairings (FR-096) as station square to accessory names */
    public Map<TileKey, List<String>> entrySignalNames()
    {
        return signalNames(stationsOnly(owner.store.getGuards(true)));
    }

    /** Pairings as station square to accessory names, each once, leaving out guards with no address. */
    private Map<TileKey, List<String>> signalNames(Map<TileKey, List<GuardSignal>> pairings)
    {
        Map<TileKey, List<String>> out = new LinkedHashMap<>();
        pairings.forEach((station, guards) ->
        {
            List<String> names = guards.stream().filter(guard -> guard.address > 0).map(GuardSignal::accessoryName)
                .collect(Collectors.toList());
            if (!names.isEmpty()) out.put(station, names);
        });
        return out;
    }

    /**
     * Only the entries about squares that are stations now: a demoted station keeps its settings for when it is
     * promoted (OB-291), and the build, checks and editor read through this.
     */
    <V> Map<TileKey, V> stationsOnly(Map<TileKey, V> bySquare)
    {
        Map<TileKey, V> out = new LinkedHashMap<>();

        for (Map.Entry<TileKey, V> entry : bySquare.entrySet())
        {
            if (entry.getKey() != null && owner.store.isStation(entry.getKey())) out.put(entry.getKey(), entry.getValue());
        }

        return out;
    }

    /** Stations with no protecting signal at all: ordinary, listed rather than warned about. */
    Set<TileKey> stationsWithNoSignal()
    {
        Set<TileKey> out = new LinkedHashSet<>();

        if (owner.graph == null) return out;

        for (TileKey tile : owner.graph.getTiles().keySet())
        {
            if (!owner.store.isStation(tile)) continue;

            if (owner.store.getGuards(tile, false).isEmpty()) out.add(tile);
        }

        return out;
    }

    /**
     * Squares whose recorded facing no copy can hold: the build falls back to `startableCopy` and the train quietly
     * turns.  Reported, not corrected: only the operator knows which way it points.
     */
    Map<TileKey, Boolean> facingsThatCannotBeHeld()
    {
        Map<TileKey, Boolean> out = new LinkedHashMap<>();

        Map<String, Object[]> railway = owner.railwayTrains();

        for (Map.Entry<TileKey, String> placed : owner.placedLocomotives().entrySet())
        {
            // A record the last run outran is no train there: the railway wins (OB-183)
            Object[] there = railway.get(placed.getValue());

            if (there != null && !placed.getKey().equals(there[0])) continue;

            // On the same square, its facing on the railway: a run can turn it and bring it back
            Side recorded = there != null && there[1] != null ? (Side) there[1] : owner.trains().getFacing(placed.getKey());

            if (recorded == null) continue;

            List<Side> offered = owner.trains().facingChoices(placed.getKey());

            if (offered.isEmpty() || offered.contains(recorded)) continue;

            // Not excused for having turned: a turning copy's facing is an arrival side `facingChoices` offers
            // (OB-145).  True along a double curve's road without the contact, where only moving it helps (OB-611).
            out.put(placed.getKey(), TilePorts.passesTheSensor(owner.graph.getTiles().get(placed.getKey()), recorded));
        }

        return out;
    }

    /** Stations with a guard known by its square alone that carries no accessory with an address, so nothing is thrown. */
    Set<TileKey> signalsThatAreGone()
    {
        Set<TileKey> out = new LinkedHashSet<>();
        if (owner.graph == null) return out;
        // Any of them, not all: one gone signal leaves one approach unprotected.  Not a station on an excluded page: the
        // graph lacks it.
        eachStationGuard((station, guard) ->
        {
            if (guard.address <= 0 && !owner.store.getExcludedPages().contains(station.getPage())) out.add(station);
        });
        return out;
    }

    /** INFO per station with guards on no page (FR-326), their names the sentence's `{1}`: kept and still thrown. */
    List<AutonomyChecks.Finding> guardsNotOnTheDiagram()
    {
        Map<TileKey, String> names = new LinkedHashMap<>();
        eachStationGuard((station, guard) ->
        {
            if (guard.address <= 0 || !squaresOf(guard).isEmpty()) return;
            names.merge(station, guard.accessoryName(), (was, name) -> was + ", " + name);
        });
        List<AutonomyChecks.Finding> out = new ArrayList<>();
        names.forEach((station, said) -> out.add(new AutonomyChecks.Finding(AutonomyChecks.Severity.INFO,
            AutonomyChecks.GUARD_NOT_ON_THE_DIAGRAM, said, station)));
        return out;
    }

    /** Every guard of every station, exit then entry (FR-096), with its station. */
    private void eachStationGuard(java.util.function.BiConsumer<TileKey, GuardSignal> each)
    {
        for (boolean entry : new boolean[] {false, true})
        {
            stationsOnly(owner.store.getGuards(entry)).forEach((station, guards) -> guards.forEach(g -> each.accept(station, g)));
        }
    }

    /** The stations whose exit or entry guards hold this guard's address. */
    public Set<TileKey> stationsGuardedBy(GuardSignal signal)
    {
        Set<TileKey> out = new LinkedHashSet<>();
        eachStationGuard((station, guard) ->
        {
            if (guard.sameDecoder(signal)) out.add(station);
        });
        return out;
    }

    /** Stations whose entry guard is also their exit guard: the setters refuse it, a hand-written file need not. */
    Map<TileKey, Map<TileKey, String>> guardsOnBothLists()
    {
        Map<TileKey, Map<TileKey, String>> out = new LinkedHashMap<>();

        if (owner.graph == null) return out;

        Map<TileKey, List<GuardSignal>> exits = stationsOnly(owner.store.getGuards(false));

        for (Map.Entry<TileKey, List<GuardSignal>> entry : stationsOnly(owner.store.getGuards(true)).entrySet())
        {
            if (owner.store.getExcludedPages().contains(entry.getKey().getPage()) || !exits.containsKey(entry.getKey())) continue;

            for (GuardSignal guard : entry.getValue())
            {
                TileKey signal = guard.square != null ? guard.square : squaresOf(guard).stream().findFirst().orElse(null);
                if (signal != null && exits.get(entry.getKey()).stream().anyMatch(guard::sameDecoder))
                {
                    out.computeIfAbsent(entry.getKey(), k -> new LinkedHashMap<>()).put(signal, guard.address > 0
                        ? guard.accessoryName() : signalName(signal));
                }
            }
        }

        return out;
    }

    /** The guard notices, station square to the names of its guards, one map per notice. */
    static final class GuardNotices
    {
        /** Entry guards no route into their station commands. */
        final Map<TileKey, Map<TileKey, String>> entryOffTheWayIn = new LinkedHashMap<>();

        /** Exit guards no route commands at all. */
        final Map<TileKey, Map<TileKey, String>> exitOnNoRoute = new LinkedHashMap<>();

        /** Exit guards routes to other stations command. */
        final Map<TileKey, Map<TileKey, String>> exitCrossed = new LinkedHashMap<>();

        /** Exit guards a route into their station commands. */
        final Map<TileKey, Map<TileKey, String>> exitOnTheWayIn = new LinkedHashMap<>();
    }

    /**
     * Which routes command each guard, read off the BUILT railway, whose edges know each copy's facing and accessories.
     * Noticed: an entry guard no way in commands; an exit guard no route commands, one only other stations' routes
     * command, and one a way in commands.  None with no build.
     */
    GuardNotices guardNotices(JSONObject built, Map<String, TileKey> named)
    {
        GuardNotices out = new GuardNotices();

        if (owner.graph == null || built == null || named == null || !built.has("points") || !built.has("edges")) return out;

        Map<String, Boolean> stops = new HashMap<>();

        JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            JSONObject point = points.getJSONObject(i);

            stops.put(point.getString("name"), point.optBoolean("station", false));
        }

        JSONArray edges = built.getJSONArray("edges");

        String[] from = new String[edges.length()];
        String[] to = new String[edges.length()];
        List<Set<String>> commands = new ArrayList<>();

        for (int i = 0; i < edges.length(); i++)
        {
            JSONObject edge = edges.getJSONObject(i);

            from[i] = edge.getString("start");
            to[i] = edge.getString("end");

            Set<String> accessories = new HashSet<>();

            JSONArray said = edge.optJSONArray("commands");

            for (int j = 0; said != null && j < said.length(); j++) accessories.add(said.getJSONObject(j).getString("acc"));

            commands.add(accessories);
        }

        Set<TileKey> stations = new LinkedHashSet<>(owner.store.getGuards(true).keySet());
        stations.addAll(owner.store.getGuards(false).keySet());

        for (TileKey station : stations)
        {
            if (owner.store.getExcludedPages().contains(station.getPage())) continue;

            if (!owner.store.isStation(station)) continue;

            Set<Integer> in = waysAt(station, true, from, to, named, stops);
            Set<Integer> outOf = waysAt(station, false, from, to, named, stops);

            // A station no route reaches or leaves is cut off, which its own check says
            if (in.isEmpty() && outOf.isEmpty()) continue;

            // By address, at one square carrying it (FR-326); a guard on no page is said on its own
            for (GuardSignal guard : owner.store.getGuards(station, true))
            {
                TileKey signal = onTheBuild(guard);
                if (signal == null) continue;
                if (!commandedBy(accessoryOf(signal), in, commands))
                {
                    out.entryOffTheWayIn.computeIfAbsent(station, k -> new LinkedHashMap<>()).put(signal, signalName(signal));
                }
            }

            for (GuardSignal guard : owner.store.getGuards(station, false))
            {
                TileKey signal = onTheBuild(guard);
                if (signal == null) continue;
                String accessory = accessoryOf(signal);

                // Elsewhere: not a way in or out, nor over the station (unsettable under a standing train)
                Set<Integer> elsewhere = new HashSet<>();

                for (int i = 0; i < commands.size(); i++)
                {
                    if (!in.contains(i) && !outOf.contains(i) && !station.equals(named.get(from[i]))
                        && !station.equals(named.get(to[i]))) elsewhere.add(i);
                }

                // On a way in (OB-361), except where that way starts at a station this signal is the exit guard of
                Set<Integer> comingIn = new HashSet<>();

                for (Integer i : in)
                {
                    TileKey leaving = named.get(from[i]);

                    if (leaving == null || !owner.store.isStation(leaving)
                        || owner.store.getGuards(leaving, false).stream().noneMatch(guard::sameDecoder)) comingIn.add(i);
                }

                // No route at all is noticed only off the station's own track, where it shows occupancy; a station
                // taking arrivals from both sides has an exit guard at each end that arrivals from the other end pass
                // (so an arriving route alone still counts as a way in unless a way out commands the guard too)
                Map<TileKey, Map<TileKey, String>> notice = (owner.stations().unbarredArrivalSides(station).size() < 2
                    || !commandedBy(accessory, outOf, commands)) && commandedBy(accessory, comingIn, commands) ? out.exitOnTheWayIn
                    : commandedBy(accessory, elsewhere, commands) ? out.exitCrossed
                    : !commandedBy(accessory, outOf, commands) && !onItsOwnTrack(station, guard) ? out.exitOnNoRoute
                    : null;

                if (notice != null) notice.computeIfAbsent(station, k -> new LinkedHashMap<>()).put(signal, signalName(signal));
            }
        }

        return out;
    }

    /**
     * The built edges on a station's ways in (back from its stopping copies, `in` true) or out (on from any copy),
     * through every point a train passes to the first stop; `stops` says whether a train stops at each copy.
     */
    private static Set<Integer> waysAt(TileKey station, boolean in, String[] from, String[] to,
        Map<String, TileKey> named, Map<String, Boolean> stops)
    {
        Set<Integer> found = new HashSet<>();
        Deque<String> toVisit = new ArrayDeque<>();
        Set<String> seen = new HashSet<>();

        for (Map.Entry<String, TileKey> copy : named.entrySet())
        {
            if (!station.equals(copy.getValue())) continue;

            if (in && !Boolean.TRUE.equals(stops.get(copy.getKey()))) continue;

            if (seen.add(copy.getKey())) toVisit.add(copy.getKey());
        }

        while (!toVisit.isEmpty())
        {
            String at = toVisit.poll();

            for (int i = 0; i < from.length; i++)
            {
                if (!at.equals(in ? to[i] : from[i])) continue;

                found.add(i);

                String next = in ? from[i] : to[i];

                if (!Boolean.TRUE.equals(stops.get(next)) && seen.add(next)) toVisit.add(next);
            }
        }

        return found;
    }

    /** Whether any square of a guard is on a station's own reduced edges, its room past the sensor included. */
    private boolean onItsOwnTrack(TileKey station, GuardSignal guard)
    {
        if (owner.reducer == null) return false;
        List<TileKey> squares = squaresOf(guard);

        for (GraphReducer.ReducedEdge edge : owner.reducer.getEdges())
        {
            if (!station.equals(edge.getStart()) && !station.equals(edge.getEnd())) continue;

            for (GraphReducer.TileStep step : edge.getPath()) if (squares.contains(step.getTile())) return true;
        }

        return false;
    }

    private static boolean commandedBy(String accessory, Set<Integer> edges, List<Set<String>> commands)
    {
        if (accessory == null) return false;

        for (Integer edge : edges) if (commands.get(edge).contains(accessory)) return true;

        return false;
    }

    /** The square in the build a guard was picked on, else the first carrying its address, or null. */
    private TileKey onTheBuild(GuardSignal guard)
    {
        List<TileKey> squares = squaresOf(guard);
        if (squares.remove(guard.square)) squares.add(0, guard.square);
        return squares.stream().filter(owner.graph.getTiles()::containsKey).findFirst().orElse(null);
    }

    /** The accessory a signal's square carries, or null: routes command accessories by name. */
    private String accessoryOf(TileKey signal)
    {
        LayoutDiagramComponent component = owner.graph == null ? null : owner.graph.getTiles().get(signal);

        return component == null || component.getAccessory() == null ? null : component.getAccessory().getName();
    }

    /** A signal's name as the diagram knows it, or its square's */
    private String signalName(TileKey signal)
    {
        LayoutDiagramComponent component = owner.graph == null ? null : owner.graph.getTiles().get(signal);

        if (component != null && component.getAccessory() != null) return component.getAccessory().getName();

        return String.valueOf(signal);
    }
}
