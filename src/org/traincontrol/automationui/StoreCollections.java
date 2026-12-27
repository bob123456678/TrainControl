package org.traincontrol.automationui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.json.JSONArray;
import org.json.JSONObject;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.DirectionKey;
import org.traincontrol.automationui.TileGraph.SquareKeyed;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import static org.traincontrol.automationui.AutonomyCompanionStore.clearing;
import static org.traincontrol.automationui.AutonomyCompanionStore.distinct;
import static org.traincontrol.automationui.AutonomyCompanionStore.eachGuard;
import static org.traincontrol.automationui.AutonomyCompanionStore.parseTileKey;
import static org.traincontrol.automationui.PageIndex.readStringSet;
import static org.traincontrol.automationui.AutonomyCompanionStore.squaresOf;

/**
 * The store's kept collections, one class per shape (OB-025); `testStoreCollectionsAreHandledEverywhere` checks them.
 */
final class StoreCollections
{
    private StoreCollections()
    {
    }

    /** One collection the store keeps, with its bookkeeping; `reconcile` and `applyTo` stay written by hand. */
    abstract static class Kept
    {
        /** The name this collection has in the file, which is not always its name in the code. */
        final String json;
        final AutonomyCompanionStore owner;

        Kept(AutonomyCompanionStore owner, String json)
        {
            this.owner = owner;
            this.json = json;
        }

        abstract void clear();

        /** Writes it into the shared file's root object, translated to stored keys. */
        abstract void write(JSONObject root);

        /** Reads it back out, translating as it goes. */
        abstract void read(JSONObject root);

        /** Follows a page rename, on both halves of a collection that names squares twice. */
        abstract void renamePage(String from, String to);

        /** Follows squares being dragged somewhere else. */
        abstract void move(Map<TileKey, TileKey> byKey);

        /**
         * Drops what is about gone squares and what POINTS at them; true if anything went, as four callers then save.
         */
        abstract boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving);

        /** Everything on one page, in a form restore can put back. */
        abstract Object snapshotOf(String page);

        /** Puts one page back as snapshotOf found it. */
        abstract void restoreTo(String page, Object snapshot);

        /** Adds every square on this page that this collection names, as a key OR a value. */
        abstract void squaresOn(String page, Set<TileKey> into);
    }

    interface Reader<C>
    {
        void read(JSONObject root, String field, C into);
    }

    /** A map keyed by squares, written through `stored` and read through `reader`. */
    static class MapKept<K extends SquareKeyed<K>, V> extends Kept
    {
        final Map<K, V> map;
        private final Function<Map<K, V>, Map<String, ?>> stored;
        private final Reader<Map<K, V>> reader;

        MapKept(AutonomyCompanionStore owner, String json, Map<K, V> map, Function<Map<K, V>, Map<String, ?>> stored,
            Reader<Map<K, V>> reader)
        {
            super(owner, json);
            this.map = map;
            this.stored = stored;
            this.reader = reader;
        }

        @Override void clear() { map.clear(); }

        @Override void write(JSONObject root) { root.put(json, new JSONObject(stored.apply(map))); }

        @Override void read(JSONObject root) { reader.read(root, json, map); }

        /** Rewrites the squares the values name; most values name none. */
        void followValues(UnaryOperator<TileKey> to) { }

        @Override void renamePage(String from, String to)
        {
            followValues(square -> SquareMaps.rekeyOne(square, from, to));
            SquareMaps.rekey(map, from, to);
        }

        @Override void move(Map<TileKey, TileKey> byKey)
        {
            followValues(square ->
            {
                TileKey moved = byKey.get(square);

                return moved == null ? square : moved;
            });
            SquareMaps.moveKeys(map, byKey);
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (TileKey key : squares) any |= map.remove(key) != null;

            return any;
        }

        @Override Object snapshotOf(String page) { return SquareMaps.onPage(map, page); }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            SquareMaps.putBack(map, page, (Map<K, V>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            for (K key : new ArrayList<>(map.keySet()))
            {
                TileKey bare = key == null ? null : key.square();

                if (SquareMaps.isOnPage(bare, page)) into.add(bare);
            }
        }
    }

    /** A square AND a route across it, to the way the track faces on it; ask the key its square (FR-013). */
    static class DirectionMapKept extends MapKept<DirectionKey, String>
    {
        DirectionMapKept(AutonomyCompanionStore owner, String json, Map<DirectionKey, String> map)
        {
            super(owner, json, map, owner.pages()::translateKeys, owner.pages()::readDirectionMap);
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (Iterator<DirectionKey> keys = map.keySet().iterator(); keys.hasNext();)
            {
                if (squares.contains(keys.next().square()))
                {
                    keys.remove();
                    any = true;
                }
            }

            return any;
        }
    }

    /** A square to a square (a portal to its far end, a caption to its station); both follow renames and moves. */
    static class PairMapKept extends MapKept<TileKey, TileKey>
    {
        /** Whether a landing square keeps its entry when the arriving tile is what it points at: captions only. */
        final boolean spareArriving;

        PairMapKept(AutonomyCompanionStore owner, String json, Map<TileKey, TileKey> map, boolean spareArriving)
        {
            super(owner, json, map, owner.pages()::translateTileMap, owner.pages()::readSquarePairMap);
            this.spareArriving = spareArriving;
        }

        @Override void followValues(UnaryOperator<TileKey> to) { map.replaceAll((key, value) -> to.apply(value)); }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = false;

            for (TileKey key : squares)
            {
                if (spareArriving)
                {
                    TileKey names = map.get(key);

                    if (names != null && arriving != null && key.equals(arriving.get(names))) continue;
                }

                any |= map.remove(key) != null;
            }

            // And anything pointing AT a gone square; no arriving exception, as a vacated square is never in this set.
            for (Iterator<Map.Entry<TileKey, TileKey>> pairs = map.entrySet().iterator();
                pairs.hasNext();)
            {
                if (squares.contains(pairs.next().getValue()))
                {
                    pairs.remove();
                    any = true;
                }
            }

            return any;
        }

        // BOTH ends: a portal's two halves are normally on different pages.
        @Override Object snapshotOf(String page) { return SquareMaps.onPageEitherEnd(map, page); }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            SquareMaps.putBackEitherEnd(map, page, (Map<TileKey, TileKey>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);
            SquareMaps.addOnPage(map.values(), page, into);
        }
    }

    /** A square to a list of squares (signals protecting a station, squares holding it back); snapshots copy lists. */
    static class ListMapKept extends MapKept<TileKey, List<TileKey>>
    {
        ListMapKept(AutonomyCompanionStore owner, String json, Map<TileKey, List<TileKey>> map)
        {
            super(owner, json, map, owner.pages()::translateTileListMap, owner.pages()::readSquareListMap);
        }

        @Override void followValues(UnaryOperator<TileKey> to)
        {
            map.replaceAll((key, squares) -> squares.stream().map(to).collect(Collectors.toCollection(ArrayList::new)));
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            boolean any = super.forget(squares, arriving);

            // A pointer at track that has been built over is one nothing can satisfy or clear.
            return SquareMaps.dropPointers(map, squares::contains, gone -> { }) | any;
        }

        // BOTH ends: a station's protecting signal and a blocking point are routinely on another page.
        @Override Object snapshotOf(String page)
        {
            return SquareMaps.copyLists(SquareMaps.onPageEitherEnd(map, page, true));
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            SquareMaps.putBackEitherEnd(map, page, SquareMaps.copyLists((Map<TileKey, List<TileKey>>) snapshot), true);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);

            for (List<TileKey> pointed : new ArrayList<>(map.values()))
            {
                for (TileKey one : pointed) if (SquareMaps.isOnPage(one, page)) into.add(one);
            }
        }
    }

    /** Guards (FR-326): square lists for older builds under `json`; address, protocol and square under `addresses`. */
    static class GuardMapKept extends MapKept<TileKey, List<GuardSignal>>
    {
        final String addresses;

        GuardMapKept(AutonomyCompanionStore owner, String json, String addresses, Map<TileKey, List<GuardSignal>> map)
        {
            super(owner, json, map, null, null);
            this.addresses = addresses;
        }

        @Override void write(JSONObject root)
        {
            root.put(json, new JSONObject(owner.pages().translateTileListMap(squaresOf(map))));
            JSONObject out = new JSONObject();
            map.forEach((station, guards) -> out.put(owner.pages().toStored(station.toString()),
                new JSONArray(guards.stream()
                    .map(guard -> new JSONObject().put("address", guard.address > 0 ? (Object) guard.address : null)
                        .put("protocol", guard.address > 0 ? guard.protocol.name() : null)
                        .put("square", guard.square == null ? null : owner.pages().toStored(guard.square.toString())))
                    .collect(Collectors.toList()))));
            root.put(addresses, out);
        }

        @Override void read(JSONObject root)
        {
            Map<TileKey, List<TileKey>> lists = new LinkedHashMap<>();
            Map<TileKey, List<GuardSignal>> recorded = new LinkedHashMap<>();
            JSONObject object = root.optJSONObject(addresses);
            owner.pages().readSquareListMap(root, json, lists);
            for (String key : object == null ? Collections.<String>emptySet() : object.keySet())
            {
                TileKey station = parseTileKey(owner.pages().fromStored(key));
                JSONArray guards = object.optJSONArray(key);
                if (station == null || guards == null) continue;
                List<GuardSignal> read = new ArrayList<>();
                for (int at = 0; at < guards.length(); at++)
                {
                    JSONObject one = guards.optJSONObject(at);
                    String square = one == null ? null : one.optString("square", null);
                    if (one != null) read.add(new GuardSignal(one.optInt("address", 0), Accessory
                        .determineAccessoryDecoderType(one.optString("protocol", null)), square == null ? null
                        : parseTileKey(owner.pages().fromStored(square))));
                }
                recorded.put(station, read);
            }
            Set<TileKey> stations = new LinkedHashSet<>(lists.keySet());
            stations.addAll(recorded.keySet());
            for (TileKey station : stations)
            {
                List<TileKey> squares = lists.getOrDefault(station, Collections.<TileKey>emptyList());
                List<GuardSignal> guards = recorded.get(station);
                // Unrecorded (an older setup) or changed by an older build: the square list, plus the guards on no square
                if (guards == null || !squaresOf(guards).equals(squares))
                {
                    List<GuardSignal> rebuilt = owner.guardsAt(squares);
                    if (guards != null) guards.stream().filter(guard -> guard.square == null).forEach(rebuilt::add);
                    guards = rebuilt;
                }
                if (!distinct(guards).isEmpty()) map.put(station, distinct(guards));
            }
        }

        @Override void followValues(UnaryOperator<TileKey> to)
        {
            map.replaceAll((key, guards) -> guards.stream().map(guard -> guard.square == null ? guard
                : guard.at(to.apply(guard.square))).collect(Collectors.toCollection(ArrayList::new)));
        }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            return super.forget(squares, arriving) | eachGuard(map, clearing(squares::contains));
        }

        // BOTH ends, as `ListMapKept`: a guard is routinely on another page.  Lists are replaced, never changed in place.
        @Override Object snapshotOf(String page)
        {
            Map<TileKey, List<GuardSignal>> out = new LinkedHashMap<>(map);
            out.entrySet().removeIf(entry -> !SquareMaps.mentionsPage(entry.getKey(), squaresOf(entry.getValue()),
                page));
            return out;
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            map.entrySet().removeIf(entry -> SquareMaps.mentionsPage(entry.getKey(), squaresOf(entry.getValue()),
                page));
            if (snapshot != null) map.putAll((Map<TileKey, List<GuardSignal>>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            super.squaresOn(page, into);
            map.values().forEach(guards -> squaresOf(guards).stream().filter(one -> SquareMaps.isOnPage(one, page))
                .forEach(into::add));
        }
    }

    /** A set the store keeps; subclasses say what its members are. */
    abstract static class SetKept<T> extends Kept
    {
        final Set<T> set;

        SetKept(AutonomyCompanionStore owner, String json, Set<T> set)
        {
            super(owner, json);
            this.set = set;
        }

        @Override void clear() { set.clear(); }
    }

    /** A plain set of squares: which are stations, which links are switched off. */
    static class SquareSetKept extends SetKept<TileKey>
    {
        /** Whether the members are paired across pages, which only `disabledLinks` is. */
        final boolean paired;

        SquareSetKept(AutonomyCompanionStore owner, String json, Set<TileKey> set)
        {
            this(owner, json, set, false);
        }

        SquareSetKept(AutonomyCompanionStore owner, String json, Set<TileKey> set, boolean paired)
        {
            super(owner, json, set);
            this.paired = paired;
        }

        @Override void write(JSONObject root) { root.put(json, new JSONArray(owner.pages().translateSet(set))); }

        @Override void read(JSONObject root) { owner.pages().readSquareSet(root, json, set); }

        @Override void renamePage(String from, String to)
        {
            Set<TileKey> renamed = new LinkedHashSet<>();

            for (TileKey key : set) renamed.add(SquareMaps.rekeyOne(key, from, to));

            set.clear();
            set.addAll(renamed);
        }

        @Override void move(Map<TileKey, TileKey> byKey) { SquareMaps.moveMembers(set, byKey); }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving)
        {
            return set.removeAll(squares);
        }

        @Override Object snapshotOf(String page)
        {
            return paired ? owner.membersOnPageEitherEnd(set, page) : SquareMaps.membersOnPage(set, page);
        }

        @Override @SuppressWarnings("unchecked")
        void restoreTo(String page, Object snapshot)
        {
            if (paired) owner.putPairedMembersBack(set, page, (Set<TileKey>) snapshot);

            else SquareMaps.putMembersBack(set, page, (Set<TileKey>) snapshot);
        }

        @Override void squaresOn(String page, Set<TileKey> into)
        {
            SquareMaps.addOnPage(set, page, into);
        }
    }

    /**
     * A set of whole PAGES (which autonomy ignores): square-level sites do nothing here, by decision; written by id.
     */
    static class PageSetKept extends SetKept<String>
    {
        PageSetKept(AutonomyCompanionStore owner, String json, Set<String> set) { super(owner, json, set); }

        @Override void write(JSONObject root) { root.put(json, new JSONArray(owner.pages().translatePages(set))); }

        @Override void read(JSONObject root)
        {
            // Read raw and translated afterwards: it holds page names, not squares.
            readStringSet(root, json, set);
            owner.pages().untranslatePages(set);
        }

        @Override void renamePage(String from, String to)
        {
            if (set.remove(from)) set.add(to);
        }

        @Override void move(Map<TileKey, TileKey> byKey) { }

        @Override boolean forget(Set<TileKey> squares, Map<TileKey, TileKey> arriving) { return false; }

        @Override Object snapshotOf(String page) { return null; }

        @Override void restoreTo(String page, Object snapshot) { }

        @Override void squaresOn(String page, Set<TileKey> into) { }
    }
}
