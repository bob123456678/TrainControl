package org.traincontrol.automationui;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import static org.testng.Assert.*;

/**
 * `AutonomySession.changesSoFar` (FR-345): every edit the autonomy editor makes moves it, so a gesture whose door forgot
 * to say so is still announced; a load, a save, a fold of the railway or a turn it made does not, so nothing is
 * announced that nobody edited.
 */
public class testTheSetupCountsItsEdits
{
    private static final TileKey WEST = new TileKey("only", 3, 1), MIDDLE = new TileKey("only", 5, 1),
        EAST = new TileKey("only", 7, 1), LINK = new TileKey("only", 1, 4), OTHER_LINK = new TileKey("only", 5, 4),
        CURVE = new TileKey("only", 3, 6);

    /** Something done to the setup. */
    private interface Door
    {
        void press() throws Exception;
    }

    private AutonomySession session;
    private final Map<String, Door> doors = new LinkedHashMap<>();

    /** A line of plain track and four sensors, the middle two stations; two links, and a double curve with a sensor. */
    @BeforeMethod
    public void setUp() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("only", 11, 9, null, null);

        for (int x = 1; x <= 9; x++)
        {
            boolean sensor = x == 1 || x == 3 || x == 7 || x == 9;

            put(page, sensor ? componentType.FEEDBACK : componentType.STRAIGHT, new TileKey("only", x, 1), sensor ? x : 0);
        }
        put(page, componentType.LINK, LINK, 0);
        put(page, componentType.LINK, OTHER_LINK, 0);
        put(page, componentType.FEEDBACK_DOUBLE_CURVE, CURVE, 11);
        page.setPageId("1");

        session = new AutonomySession(Files.createTempDirectory("fr345").toFile());
        session.open(Collections.singletonList(page));
        session.initialize("Edits");

        for (TileKey station : new TileKey[] {WEST, EAST, CURVE}) session.stations().setStation(station, true);

        session.stations().setPointName(WEST, "West");
        session.stations().setPointName(EAST, "East");
        session.save();
        doors.clear();
    }

    private static void put(LayoutDiagram page, componentType type, TileKey at, int sensor) throws Exception
    {
        page.addComponent(type, at.getX(), at.getY(), 0, 0, sensor, sensor == 0 ? 0 : sensor + 7,
            accessoryDecoderType.MM2, null);
    }

    /** Presses each door in turn: those after which the count stood as it did (`moved`), or had moved. */
    private List<String> pressed(boolean moved) throws Exception
    {
        List<String> out = new ArrayList<>();

        for (Map.Entry<String, Door> door : doors.entrySet())
        {
            long before = session.changesSoFar();

            door.getValue().press();

            if (session.changesSoFar() == before == moved) out.add(door.getKey());
        }

        return out;
    }

    /**
     * A setting written beside unsaved work leaves the setup marked unsaved only while an editor's edit is open, whose
     * Cancel can still undo it (OB-656); with none open the write saved it all.
     *
     * MUTATION: in `AutonomySession.saveWithoutReconciling`, `dirty = unsaved`.
     */
    @Test
    public void testAWriteBesideUnsavedWorkStaysUnsavedOnlyInAnEdit() throws Exception
    {
        for (boolean editing : new boolean[] {false, true})
        {
            if (editing) session.edits().beginEditSession();

            session.stations().setPointNumber(WEST, "priority", editing ? 4 : 3, 0);
            assertTrue(session.isDirty(), "precondition: an edit is unsaved");

            session.fold().setGlobal("timetable", new org.json.JSONArray());

            assertEquals(session.isDirty(), editing, "marked unsaved, editing " + editing);
        }
    }

    /**
     * Every method the editor writes a station with moves the count, those returning a refusal included.
     *
     * MUTATION: in `AutonomySession.writePointProperty`, drop `changes.incrementAndGet()`, and this fails.
     */
    @Test
    public void testEveryStationSettingIsCounted() throws Exception
    {
        SetupStations stations = session.stations();
        SetupTrains trains = session.trains();

        doors.put("setAutoDestination", () -> stations.setAutoDestination(WEST, false));
        doors.put("setTurning", () -> stations.setTurning(WEST, true, false));
        doors.put("setPointNumber", () -> assertNull(stations.setPointNumber(WEST, "priority", 3, 0)));
        doors.put("setSpeedPercent", () -> assertNull(stations.setSpeedPercent(WEST, 50)));
        doors.put("setWhichTrains", () -> stations.setWhichTrains(WEST, WhichTrains.BLACKLIST, Arrays.asList("ICE")));
        doors.put("setWhichTrains by side",
            () -> stations.setWhichTrains(WEST, Side.E, false, WhichTrains.WHITELIST, Arrays.asList("ICE")));
        doors.put("setPointProperty", () -> stations.setPointProperty(WEST, "active", false));
        doors.put("assignMaxTrainLength", () -> assertTrue(session.lengths().assignMaxTrainLength(WEST, 4)));
        doors.put("placeLocomotive", () -> trains.placeLocomotive(WEST, "ICE"));
        doors.put("setFacing", () -> trains.setFacing(WEST, Side.E));
        doors.put("setFacingAndMove", () -> session.setFacingAndMove(WEST, Side.W));
        doors.put("setArrivedFrom", () -> session.setArrivedFrom(WEST, "W"));
        doors.put("setArrivedAlong", () -> trains.setArrivedAlong(WEST, "[[\"a\",\"b\"]]"));
        doors.put("homeEveryPlacedTrain", () -> assertEquals(trains.homeEveryPlacedTrain(), 1));
        doors.put("setHome", () -> trains.setHome(EAST, "ICE"));
        doors.put("placeEveryTrainAtHome", () -> assertFalse(trains.placeEveryTrainAtHome(null).isEmpty()));
        doors.put("clearEveryHome", () -> assertEquals(trains.clearEveryHome(), 1));
        doors.put("clearEveryPlacement", () -> assertEquals(trains.clearEveryPlacement(), 1));

        assertEquals(pressed(true), Collections.emptyList(), "the editor writes these and the setup counts no edit");
    }

    /**
     * Every method the editor writes the track with, and the station settings kept beside the graph, moves the count.
     *
     * MUTATION: in `AutonomySession.touched`, drop `changes.incrementAndGet()`, and this fails; so it does with `owner.touched()` out of
     * `SetupStations.setBlockingPoints`.
     */
    @Test
    public void testEveryEditOfTheTrackIsCounted() throws Exception
    {
        SetupStations stations = session.stations();
        SetupDirections directions = session.directions();
        SetupLengths lengths = session.lengths();
        SetupGuards guards = session.guards();
        TileKey leader = directions.runLeaders().values().iterator().next();
        RouteId road = directions.getRoutes(leader).keySet().iterator().next();
        GuardSignal guard = guards.typedGuard(88, null);

        doors.put("assignStretchLength", () -> assertTrue(lengths.assignStretchLength(lengths.stretchesNeedingALength().get(0), 6)));
        doors.put("clearEveryTileLength", () -> assertTrue(lengths.clearEveryTileLength() > 0));
        doors.put("assignSwitchLength", () -> assertTrue(lengths.assignSwitchLength(Arrays.asList(MIDDLE), 2)));
        doors.put("setTileLengths", () -> lengths.setTileLengths(Collections.singletonMap(MIDDLE, 3)));
        doors.put("answerTileLengthsZero", () -> lengths.answerTileLengthsZero(Arrays.asList(MIDDLE)));
        doors.put("setBlockingPoints", () -> stations.setBlockingPoints(WEST, Arrays.asList(EAST)));
        doors.put("setPointName", () -> stations.setPointName(WEST, "Ashby"));
        doors.put("setStopsAndRunsThrough", () -> stations.setStopsAndRunsThrough(WEST, true, false));
        doors.put("applyPreset", () -> stations.applyPreset(WEST, StationPreset.PARKING));
        doors.put("setArrivalAllowed", () -> stations.setArrivalAllowed(WEST, Side.E, false));
        doors.put("placeCaption", () -> assertNull(session.captions().placeCaption(WEST)));
        doors.put("setCaption", () -> session.captions().setCaption(new TileKey("only", 6, 6), EAST));
        doors.put("moveCaption", () -> assertTrue(session.captions().moveCaption(new TileKey("only", 6, 6),
            new TileKey("only", 6, 7))));
        doors.put("setRunDirection", () -> assertTrue(directions.setRunDirection(leader, road, Direction.TOWARD_A) > 0));
        doors.put("allowEveryPath", () -> assertTrue(directions.allowEveryPath() > 0));
        doors.put("setOneWayRun", () -> assertTrue(directions.setOneWayRun(WEST, EAST) > 0));
        doors.put("setDirection", () -> directions.setDirection(Collections.singleton(leader), Direction.NONE));
        doors.put("setDirections", () -> directions.setDirections(leader, Collections.singletonMap(road, Direction.BOTH)));
        doors.put("setPortalDisabled", () -> directions.setPortalDisabled(LINK, true));
        doors.put("setLinkName", () -> session.setLinkName(LINK, "Yard"));
        doors.put("pairPortals", () -> session.pairPortals(LINK, OTHER_LINK));
        doors.put("unpairPortal", () -> session.unpairPortal(LINK));
        doors.put("addGuard", () -> assertNull(guards.addGuard(WEST, false, guard)));
        doors.put("removeGuard", () -> assertTrue(guards.removeGuard(WEST, false, guard)));
        doors.put("setProtectingSignals", () -> guards.setProtectingSignals(WEST, Arrays.asList(MIDDLE)));
        doors.put("setEntrySignals", () -> guards.setEntrySignals(WEST, Arrays.asList(MIDDLE)));
        doors.put("setPageExcluded", () -> session.setPageExcluded("only", true));

        assertEquals(pressed(true), Collections.emptyList(), "the editor writes these and the setup counts no edit");
    }

    /**
     * Reading, saving, undoing and the railway's own writes are no edits, though most change the setup.
     *
     * MUTATION: in `AutonomySession.save`, leave the count where `forgetArrivalsThatNoLongerExist` took it, and this
     * fails; so it does with `changes.incrementAndGet()` in `noteEdited` or in `rebuild`.
     */
    @Test
    public void testWhatNobodyEditedIsNotCounted() throws Exception
    {
        SetupRepairs repairs = session.getStore().repairs();
        SetupTrains trains = session.trains();

        trains.placeLocomotive(WEST, "ICE");
        trains.setHome(EAST, "BR 103");

        // A side of the curve's other road, which a save drops (OB-609)
        JSONObject rows = new JSONObject();

        for (Side side : Side.values())
        {
            rows.put(side.name(), new JSONObject().put(Point.STOP, new JSONObject()).put(Point.THROUGH, new JSONObject()));
        }

        session.stations().setPointProperty(CURVE, Point.TRAINS_BY_SIDE, rows);

        JSONObject picture = session.edits().snapshotSetup();
        String railway = session.buildConfiguration();

        doors.put("save, dropping the curve's other road", () ->
        {
            session.save();
            assertFalse(rows.similar(session.stations().getPointProperty(CURVE, Point.TRAINS_BY_SIDE)), "precondition: kept");
        });
        doors.put("rebuild", () -> session.rebuild());
        doors.put("captureFromLayout", () -> session.fold().captureFromLayout(railway));
        doors.put("captureWhatTheRailwayOwns",
            () -> session.fold().captureWhatTheRailwayOwns(railway, "Edits", new JSONObject().put("pace", 1)));
        doors.put("captureTheRailwaysSettings", () -> session.fold().captureTheRailwaysSettings("{\"pace\": 4}", "Edits",
            new JSONObject().put("pace", 1)));
        doors.put("setLocomotivePaused", () -> assertTrue(session.fold().setLocomotivePaused("ICE", true)));
        doors.put("setGlobal", () -> assertTrue(session.fold().setGlobal("pace", 3)));
        doors.put("updateStoredRecord", () -> session.stations().updateStoredRecord("ICE", "trainLength", 4));
        doors.put("locomotiveRenamed", () -> repairs.locomotiveRenamed("ICE", "ICE 3"));
        doors.put("forgetLocomotivesNotIn",
            () -> assertFalse(trains.forgetLocomotivesNotIn("Edits", Collections.singleton("BR 103")).isEmpty()));
        doors.put("locomotiveDeleted", () -> repairs.locomotiveDeleted("BR 103"));
        doors.put("routeRenumbered", () -> repairs.routeRenumbered(1, 2));
        doors.put("restoreSetup", () -> assertTrue(session.edits().restoreSetup(picture)));
        doors.put("discardEdits", () -> session.discardEdits());
        doors.put("open, bringing an old label", () ->
        {
            List<LayoutDiagram> pages = session.getPages();

            pages.get(0).addComponent(componentType.TEXT, 6, 6, 0, 0, 0, 0, accessoryDecoderType.MM2,
                AutonomySession.STATION_LABEL_PREFIX + "West");
            session.open(pages);
            assertEquals(session.captions().getCaptionTarget(new TileKey("only", 6, 6)), WEST, "precondition: no migration");
        });
        doors.put("renamePage", () -> session.renamePage("only", "main"));
        doors.put("deletePage", () -> session.deletePage("main"));

        assertEquals(pressed(false), Collections.emptyList(), "nobody edited the setup, and an edit was counted");
    }

    /**
     * A turn the railway made is written and no edit: it lands under a question a door of the editor may have open.
     *
     * MUTATION: in `SetupTrains.recordTheTurn`, leave the count where the write took it, and this fails.
     */
    @Test
    public void testATurnTheRailwayMadeIsNotCounted() throws Exception
    {
        SetupTrains trains = session.trains();

        trains.placeLocomotive(EAST, "BR 103");
        trains.setFacing(EAST, Side.E);

        Point turnedAt = new Point(session.stations().facingsFor(EAST).keySet().iterator().next(), true, "7");

        turnedAt.setLocomotive(new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "BR 103"));
        turnedAt.setArrivedFrom("W");

        doors.put("faceTheWayItCameIn", () -> assertEquals(trains.faceTheWayItCameIn("BR 103", turnedAt, null), EAST));

        assertEquals(pressed(false), Collections.emptyList(), "a turn the railway made counts as an edit");
        assertEquals(trains.getFacing(EAST), Side.W, "precondition: the railway's turn was not written");
    }
}
