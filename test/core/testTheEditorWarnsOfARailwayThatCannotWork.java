package core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import support.AutonomySessionFixture;
import support.Diagrams;
import support.Reflect;
import support.SetupPages;
import support.SourceOf;

/**
 * The editor's findings: a sensor address shared, an arrival that is trapped, a station nothing reaches, a
 * terminus with two ways in.
 *
 * The session and layout folder every claim starts from are built by `AutonomySessionFixture`.
 *
 * @author Adam
 */
public class testTheEditorWarnsOfARailwayThatCannotWork extends AutonomySessionFixture
{

    /**
     * A sensor address on two squares of one page is said once, naming both squares, as a WARNING (FR-139).
     *
     * MUTATION: leave the check out of the setup check, or leave one of the two squares out of its places, and this
     * fails.
     */
    @Test
    public void testASensorAddressOnTwoSquaresIsSaidOnce() throws Exception
    {
        session.open(Arrays.asList(SetupPages.run(null), twoSensorPage("second", "2", 40)));
        session.initialize("FR139 shared");

        org.traincontrol.automationui.AutonomyChecks.Finding shared = sharedAddressFinding();

        assertNotNull(shared, "address 40 is on two squares of one page, and the setup check does not say so");

        assertEquals(shared.getSeverity(), org.traincontrol.automationui.AutonomyChecks.Severity.WARNING,
            "a shared sensor address is not a WARNING: " + shared);

        assertEquals(new LinkedHashSet<>(shared.getRelated()),
            new LinkedHashSet<>(Arrays.asList(new TileKey("second", 1, 1), new TileKey("second", 3, 1))),
            "the places are not the two squares that carry address 40: " + shared.getRelated());
    }

    /**
     * A sensor address two pages share is OB-150's ERROR alone - the later page repeats the earlier one's sensors - and
     * the shared-address warning does not say it again (FR-139).
     *
     * MUTATION: count the squares of a page OB-150 reports, and this fails.
     */
    @Test
    public void testASharedAddressThatOB150ReportsIsNotSaidAgain() throws Exception
    {
        session.open(Arrays.asList(SetupPages.run(null), sensorPage("second", "2", 11)));
        session.initialize("FR139 OB150");

        boolean repeated = false;

        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            repeated |= org.traincontrol.automationui.AutonomyChecks.DUPLICATE_SENSOR_PAGE.equals(finding.getMessageKey());
        }

        assertTrue(repeated, "precondition: address 11 on a square of each of two pages is not OB-150's ERROR");

        assertNull(sharedAddressFinding(), "a share OB-150 already reports is said a second time");
    }

    /**
     * A page autonomy does not use is not one of the places a sensor address is shared between (FR-139).  The control
     * is the same two squares with both pages in.
     *
     * MUTATION: read the excluded pages out of the sensor check, or leave the excluded page in its places, and this
     * fails.
     */
    @Test
    public void testAnExcludedPageDoesNotShareItsSensorAddress() throws Exception
    {
        session.open(Arrays.asList(SetupPages.run(null), twoSensorPage("second", "2", 40)));
        session.initialize("FR139 excluded");

        assertNotNull(sharedAddressFinding(), "precondition: the page's two squares are not reported before it is left out");

        session.setPageExcluded("second", true);

        assertNull(sharedAddressFinding(), "a sensor on a page left out of autonomy is still said to share its address");
    }

    /**
     * A sensor with no address is not a shared address, however many squares have none (FR-139): an address of zero or
     * less is no address.
     *
     * MUTATION: count a sensor whose address is 0 or -1 as an address, and this fails.
     */
    @Test
    public void testASensorWithNoAddressIsNotShared() throws Exception
    {
        LayoutDiagram unaddressed = new LayoutDiagram("second", 6, 4, null, null);

        unaddressed.addComponent(componentType.FEEDBACK, 1, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        Diagrams.feedback(unaddressed, 3, 1, -1, -1);
        unaddressed.setPageId("2");

        session.open(Arrays.asList(SetupPages.run(null), unaddressed));
        session.initialize("FR139 none");

        assertNull(sharedAddressFinding(), "two sensors with no address are said to share one");
    }

    /**
     * A square that builds into two copies is one place and is not said to share its address with itself (FR-139).
     * Precondition: the middle square builds into more than one Point.
     *
     * MUTATION: count each copy of a square as a place, and this fails.
     */
    @Test
    public void testASquareThatBuildsIntoCopiesIsNotSharedWithItself() throws Exception
    {
        threeStationsInARow("FR139 copies");

        TileKey middle = onMain(3, 1);

        int copies = 0;

        org.json.JSONArray points = new org.json.JSONObject(session.buildConfiguration()).getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            if (middle.toString().equals(points.getJSONObject(i).optString("square"))) copies++;
        }

        assertTrue(copies > 1, "precondition: the middle square builds into " + copies + " Point, so the claim below is"
            + " about nothing");

        assertNull(sharedAddressFinding(), "a square that builds into " + copies + " copies is said to share its address"
            + " with itself");
    }

    /**
     * An arrow on an s88 square, as May depart or an older version's setup leaves it, raises no error (Adam: "have may
     * depart just control the arrows on the station", OB-472).
     *
     * MUTATION: have the setup check raise an ERROR for an s88 square that does not run both ways, and this fails.
     */
    @Test
    public void testAnArrowOnAnS88SquareIsNoError() throws Exception
    {
        session.open(Arrays.asList(SetupPages.run(null)));
        session.initialize("OB472 arrow");

        TileKey sensor = onMain(1, 1);

        session.getStore().setTileDirection(sensor, session.directions().getRoutes(sensor).keySet().iterator().next(),
            Direction.TOWARD_A);
        session.rebuild();

        assertEquals(errorsSaid(), new ArrayList<>(), "an arrow on an s88 square is an error");
    }

    /**
     * Two s88 squares joined with no track between them, by their sides or through a pair of links, are said once
     * each as INFO naming both; a straight between two s88 squares is track, and nothing is said (OB-472).
     *
     * MUTATION: leave the check out of the setup check, or stop the walk at a link, and this fails.
     */
    @Test
    public void testTwoS88SquaresWithNoTrackBetweenAreSaidOnce() throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, null, null);

        Diagrams.row(page, 1, 1, "FFSF", 5, 6, 7);
        Diagrams.row(page, 1, 2, "F", 8);
        Diagrams.row(page, 5, 2, "F", 9);

        // A link's stub faces west unturned, east turned twice
        for (int x : new int[] {2, 4})
        {
            Diagrams.put(page, componentType.LINK, x, 2, x - 2, 0, 0);
        }

        session.open(Arrays.asList(page));
        session.initialize("OB472 touching");
        session.pairPortals(new TileKey("main", 2, 2), new TileKey("main", 4, 2));

        List<List<TileKey>> said = session.checks().check().stream()
            .filter(each -> org.traincontrol.automationui.AutonomyChecks.SENSORS_TOUCHING.equals(each.getMessageKey()))
            .peek(finding -> assertEquals(finding.getSeverity() + " " + finding.getSubject(), "INFO "
                + session.stations().describeTile(finding.getRelated().get(1)), "not INFO naming the second square: " + finding))
            .map(org.traincontrol.automationui.AutonomyChecks.Finding::getRelated)
            .collect(java.util.stream.Collectors.toList());

        assertEquals(said, Arrays.asList(
            Arrays.asList(new TileKey("main", 1, 1), new TileKey("main", 2, 1)),
            Arrays.asList(new TileKey("main", 1, 2), new TileKey("main", 5, 2))),
            "not the two pairs with no track between them, once each");
    }

    /**
     * Test a Path ends a run at a stop-only station and never runs through one (FR-111), as the railway refuses it.
     *
     * MUTATION: drop `stopOnlyTiles()` from `AutonomySession.testPath`, and this fails.
     */
    @Test
    public void testTestAPathStopsAtAStopOnlyStation() throws Exception
    {
        openWithStations(rowOfSquares("FSFSFSF"));

        TileKey from = new TileKey("main", 3, 1), stopOnly = new TileKey("main", 5, 1), past = new TileKey("main", 7, 1);

        assertNotNull(session.testPath(from, past), "precondition: no path to the station past the next");

        session.stations().setStopsAndRunsThrough(stopOnly, true, false);

        assertNull(session.testPath(from, past), "Test a Path runs through a stop-only station");
        assertNotNull(session.testPath(from, stopOnly), "Test a Path does not end a run at a stop-only station");
        assertNotNull(session.testPath(stopOnly, past), "Test a Path does not start a run at a stop-only station");
    }

    /** Opens one page as a new setup with every s88 square a station. */
    private void openWithStations(LayoutDiagram page) throws IOException
    {
        session.open(Arrays.asList(page));
        session.initialize("stations");

        for (TileKey each : new ArrayList<>(session.getReducer().getPoints().keySet())) session.stations().setStation(each, true);
    }

    /** A 10 by 4 page with one row of squares eastward from (1,1), as `Diagrams.row` draws them. */
    private static LayoutDiagram rowOfSquares(String squares) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 10, 4, null, null);

        Diagrams.row(page, 1, 1, squares, 5, 6, 7, 8);
        page.setPageId("1");

        return page;
    }

    /** The setup check's errors that name an s88 square, as the editor words them. */
    private List<String> errorsSaid()
    {
        List<String> said = new ArrayList<>();

        for (Object[] row : org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel.findingRows(session.checks().check(), session.stations()::describeTile)
            .get(org.traincontrol.automationui.AutonomyChecks.Severity.ERROR))
        {
            if (String.valueOf(row[1]).contains(" s88 ")) said.add(String.valueOf(row[1]));
        }

        return said;
    }

    /** The setup check's shared-sensor-address finding, or null (FR-139). */
    private org.traincontrol.automationui.AutonomyChecks.Finding sharedAddressFinding()
    {
        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (org.traincontrol.automationui.AutonomyChecks.SENSOR_ADDRESS_SHARED.equals(finding.getMessageKey()))
            {
                return finding;
            }
        }

        return null;
    }

    /** A page of its own with two sensors, at (1,1) and (3,1), both carrying `address`, and a straight between (FR-139). */
    private LayoutDiagram twoSensorPage(String name, String id, int address) throws IOException
    {
        LayoutDiagram page = sensorPage(name, id, address);

        Diagrams.feedback(page, 3, 1, address, address);

        return page;
    }

    /** A page of its own with one sensor at (1,1) carrying `address`, and a straight beside it (FR-139). */
    private LayoutDiagram sensorPage(String name, String id, int address) throws IOException
    {
        LayoutDiagram page = new LayoutDiagram(name, 6, 4, null, null);

        Diagrams.feedback(page, 1, 1, address, address);
        Diagrams.straight(page, 2, 1);
        page.setPageId(id);

        return page;
    }

    /**
     * check reports it as an error (refusals that make sense are errors, smaller issues warnings).
     *
     * MUTATION: report it as a warning, and this fails.
     */
    @Test
    public void testADirectionUnderAPlacedTrainIsSetAndReportedAsAnError() throws Exception
    {
        threeStationsInARow("R34 facing");

        TileKey beta = onMain(3, 1);

        session.stations().setPointName(new TileKey("main", 1, 1), "Alpha");
        session.stations().setPointName(beta, "Beta");
        session.stations().setPointName(new TileKey("main", 5, 1), "Gamma");

        session.trains().placeLocomotive(beta, "R34 facing train");
        session.trains().setFacing(beta, org.traincontrol.automationui.TilePorts.Side.W);
        session.rebuild();

        // ONE WAY EAST EITHER SIDE OF IT: no copy of Beta faces west
        session.directions().setDirection(new LinkedHashSet<>(Arrays.asList(new TileKey("main", 2, 1), new TileKey("main", 4, 1))),
            Direction.TOWARD_A);

        assertEquals(session.getStore().getTileDirection(new TileKey("main", 2, 1), new RouteId(0, 0)), Direction.TOWARD_A,
            "a direction under a placed train was not set (Adam, 2026-10-01: warnings or errors over refusals)");

        assertTrue(findingAt(org.traincontrol.automationui.AutonomyChecks.FACING_IMPOSSIBLE,
            org.traincontrol.automationui.AutonomyChecks.Severity.ERROR, beta), "a placed train left facing a way its"
            + " station no longer has is not reported as an error: " + session.checks().check());

        assertEquals(session.trains().getLocomotiveNameAt(beta), "R34 facing train", "the train left its square in the setup");
    }

    /**
     * A placed train facing track that runs only towards it is a warning - set, not refused - and the track closed
     * instead is not, nothing arriving by it.
     *
     * MUTATION: leave the warning out, and this fails.
     */
    @Test
    public void testATrainFacingTrackRunningTowardsItIsAWarning() throws Exception
    {
        threeStationsInARow("R34 towards");

        TileKey beta = onMain(3, 1);
        TileKey west = onMain(2, 1);

        session.stations().setPointName(new TileKey("main", 1, 1), "Alpha");
        session.stations().setPointName(beta, "Beta");
        session.stations().setPointName(new TileKey("main", 5, 1), "Gamma");

        session.trains().placeLocomotive(beta, "R34 towards train");
        session.trains().setFacing(beta, org.traincontrol.automationui.TilePorts.Side.W);
        session.rebuild();

        session.directions().setRunDirection(west, new RouteId(0, 0), Direction.TOWARD_A);

        assertTrue(findingAt(org.traincontrol.automationui.AutonomyChecks.TRAIN_FACES_TRACK_TOWARDS_IT,
            org.traincontrol.automationui.AutonomyChecks.Severity.WARNING, beta), "a placed train facing track that runs"
            + " only towards it is not a warning: " + session.checks().check());

        // CLOSED INSTEAD: nothing arrives by that side
        session.directions().setRunDirection(west, new RouteId(0, 0), Direction.NONE);

        assertFalse(findingAt(org.traincontrol.automationui.AutonomyChecks.TRAIN_FACES_TRACK_TOWARDS_IT,
            org.traincontrol.automationui.AutonomyChecks.Severity.WARNING, beta), "track closed ahead of a train was"
            + " reported as running towards it: " + session.checks().check());
    }

    /**
     * A trapped arrival is named by the side it comes in by, and the advice offers to close arrivals from that side, as
     * well as opening the way ahead or letting trains change direction there (OB-201).
     *
     * MUTATION: name the point instead of the side, or every way in rather than the trapped one, and this fails.
     */
    @Test
    public void testATrappedArrivalNamesTheSideItComesFrom() throws Exception
    {
        threeStationsInARow("OB-201");

        // TRAINS TURN AROUND AT BOTH ENDS, so a train reaches 3,1 from either side (OB-361)
        turnTrainsRoundAtBothEnds();

        TileKey beta = onMain(3, 1);

        // EAST OF BETA, ONE WAY TOWARDS IT: a train arriving from the west cannot go on, one from the east can
        session.directions().setDirection(new TileKey("main", 4, 1), new RouteId(0, 0), Direction.TOWARD_B);
        session.rebuild();

        org.traincontrol.automationui.AutonomyChecks.Finding trapped = null;

        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (org.traincontrol.automationui.AutonomyChecks.ARRIVAL_TRAPPED.equals(finding.getMessageKey())
                && beta.equals(finding.getTile()))
            {
                trapped = finding;
            }
        }

        assertNotNull(trapped, "precondition: a train arriving at 3,1 from the west is not reported trapped: "
            + session.checks().check());

        String west = org.traincontrol.util.I18n.t("autosetup.ui.sideW");

        assertEquals(trapped.getSubject(), west, "the trapped arrival is not named by the side it comes in by (OB-201)");

        String said = org.traincontrol.util.I18n.f(trapped.getMessageKey(), "3,1", trapped.getSubject());

        assertTrue(said.split(java.util.regex.Pattern.quote(west), -1).length - 1 >= 2, "the advice does not offer to"
            + " close arrivals from the side the train comes in by (OB-201): " + said);
    }

    /**
     * Closing arrivals from the side a trapped arrival comes in by clears the warning: the first of the three ways out
     * the warning offers (OB-201).
     *
     * MUTATION: count a closed side's copy as trapped again, and this fails.
     */
    @Test
    public void testClosingTheTrappedSideClearsTheWarning() throws Exception
    {
        threeStationsInARow("RSA37-B1");

        turnTrainsRoundAtBothEnds();

        TileKey beta = onMain(3, 1);

        session.directions().setDirection(new TileKey("main", 4, 1), new RouteId(0, 0), Direction.TOWARD_B);
        session.rebuild();

        org.traincontrol.automationui.AutonomyChecks.Finding before = trappedAt(beta);

        assertNotNull(before, "precondition: a train arriving at 3,1 from the west is not reported trapped: "
            + session.checks().check());

        assertEquals(before.getMessageKey(), org.traincontrol.automationui.AutonomyChecks.ARRIVAL_TRAPPED, "precondition:"
            + " the warning does not offer to close arrivals from the west, where the arrivals menu can");

        // THE ADVICE TAKEN, as the arrivals menu takes it
        session.stations().setBarredArrivals(beta, new LinkedHashSet<>(Arrays.asList(Side.W)));
        session.rebuild();

        assertNull(trappedAt(beta), "closing arrivals from the side the warning names left the warning in place, still"
            + " telling the operator to close them (RSA37-B1): " + session.checks().check());
    }

    /**
     * The trapped-arrival warning offers to close arrivals only where the arrivals menu can do it: not at a station
     * trapped from every way in.  There it offers the other two ways out and names the side once.  A plain point is not
     * told at all: no train is sent there (OB-361).
     *
     * MUTATION: offer closing arrivals everywhere, or nowhere, or tell a plain point, and this fails.
     */
    @Test
    public void testClosingArrivalsIsOfferedOnlyWhereTheMenuCanDoIt() throws Exception
    {
        threeStationsInARow("RSA37-B1 offered");

        turnTrainsRoundAtBothEnds();

        TileKey beta = onMain(3, 1);

        TileKey west = onMain(2, 1);

        TileKey east = onMain(4, 1);

        // ONE WAY TOWARDS BETA FROM BOTH SIDES: trapped from the east and the west, and closing both would leave no way in
        session.directions().setDirection(west, new RouteId(0, 0), Direction.TOWARD_A);
        session.directions().setDirection(east, new RouteId(0, 0), Direction.TOWARD_B);
        session.rebuild();

        org.traincontrol.automationui.AutonomyChecks.Finding both = trappedAt(beta);

        assertNotNull(both, "precondition: 3,1, one way towards it from both sides, is not reported trapped: "
            + session.checks().check());

        assertTrue(both.getSubject().contains(org.traincontrol.util.I18n.t("autosetup.ui.sideE"))
            && both.getSubject().contains(org.traincontrol.util.I18n.t("autosetup.ui.sideW")), "precondition: 3,1 is not"
            + " trapped from both its sides: " + both.getSubject());

        assertEquals(both.getMessageKey(), org.traincontrol.automationui.AutonomyChecks.ARRIVAL_TRAPPED_NO_CLOSING, "a"
            + " station trapped from every way in is told to close arrivals from all of them, which the arrivals menu"
            + " refuses (RSA37-B1)");

        // ONE SIDE CLOSED: the other still trapped, and now the last way in
        session.stations().setBarredArrivals(beta, new LinkedHashSet<>(Arrays.asList(Side.W)));
        session.rebuild();

        org.traincontrol.automationui.AutonomyChecks.Finding last = trappedAt(beta);

        assertNotNull(last, "precondition: closing the west left nothing trapped from the east: " + session.checks().check());

        assertEquals(last.getSubject(), org.traincontrol.util.I18n.t("autosetup.ui.sideE"), "the side closed is still"
            + " named as trapped");

        assertEquals(last.getMessageKey(), org.traincontrol.automationui.AutonomyChecks.ARRIVAL_TRAPPED_NO_CLOSING, "a"
            + " station is told to close arrivals from its last open way in, which the arrivals menu refuses (RSA37-B1)");

        // AND THE WORDS: the side named once, as where the train comes from, and no more
        String side = org.traincontrol.util.I18n.t("autosetup.ui.sideE");

        String said = org.traincontrol.util.I18n.f(last.getMessageKey(), "3,1", last.getSubject());

        assertEquals(said.split(java.util.regex.Pattern.quote(side), -1).length - 1, 1, "the advice without closing"
            + " arrivals names the side other than as where the train comes from: " + said);

        // A PLAIN POINT, trapped from the west, where trains from 1,1 arrive: nothing is sent there, so nothing is said
        session.stations().setBarredArrivals(beta, new LinkedHashSet<Side>());
        session.directions().setDirection(west, new RouteId(0, 0), Direction.BOTH);
        session.stations().setStation(beta, false);
        session.rebuild();

        assertTrue(hasACopyWithNoWayOut(beta), "precondition: the plain point 3,1 has no copy a train cannot leave");

        assertNull(trappedAt(beta), "a plain point is said to trap a train, and no train is sent there (OB-361): "
            + session.checks().check());
    }

    /**
     * An arrival no train can make is not said to be trapped (OB-361).
     *
     * MUTATION: say it for a copy no train reaches, and this fails.
     */
    @Test
    public void testAnArrivalNoTrainMakesIsNotTrapped() throws Exception
    {
        threeStationsInARow("OB-361 unreached");

        turnTrainsRoundAtBothEnds();

        TileKey beta = onMain(3, 1);

        session.directions().setDirection(new TileKey("main", 4, 1), new RouteId(0, 0), Direction.TOWARD_B);
        session.rebuild();

        assertNotNull(trappedAt(beta), "precondition: a train arriving at 3,1 from the west is not reported trapped: "
            + session.checks().check());

        // AND NOW NO TRAIN ARRIVES FROM THE WEST: trains reaching 1,1, the end of the line, no longer turn around there
        session.stations().setPointProperty(new TileKey("main", 1, 1), "mustReverse", null);
        session.rebuild();

        assertTrue(hasACopyWithNoWayOut(beta), "precondition: 3,1 no longer has a copy a train cannot leave, so nothing"
            + " below is about one no train reaches");

        assertNull(trappedAt(beta), "an arrival at 3,1 from the west, which no train can make, is said to be trapped"
            + " (OB-361): " + session.checks().check());
    }

    /** Whether the built railway has a copy of this square that no edge leaves. */
    private boolean hasACopyWithNoWayOut(TileKey square) throws Exception
    {
        org.json.JSONObject built = new org.json.JSONObject(session.buildConfiguration());

        Set<String> leaving = new LinkedHashSet<>();

        org.json.JSONArray edges = built.getJSONArray("edges");

        for (int i = 0; i < edges.length(); i++) leaving.add(edges.getJSONObject(i).getString("start"));

        org.json.JSONArray points = built.getJSONArray("points");

        for (int i = 0; i < points.length(); i++)
        {
            org.json.JSONObject point = points.getJSONObject(i);

            if (square.toString().equals(point.optString("square")) && !leaving.contains(point.getString("name"))) return true;
        }

        return false;
    }

    /** The setup check's trapped-arrival finding at this square, whichever advice it gives, or null. */
    private org.traincontrol.automationui.AutonomyChecks.Finding trappedAt(TileKey at)
    {
        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (org.traincontrol.automationui.AutonomyChecks.isArrivalTrapped(finding.getMessageKey())
                && at.equals(finding.getTile()))
            {
                return finding;
            }
        }

        return null;
    }

    /**
     * A station at the end of a line that trains may not turn at is an error - a train sent there could never leave -
     * and marking that trains must change direction there clears it.
     *
     * MUTATION: leave the error out, and this fails.
     */
    @Test
    public void testAStationAtTheEndOfALineIsAnError() throws Exception
    {
        threeStationsInARow("R34 end");

        TileKey alpha = onMain(1, 1);

        session.stations().setPointName(alpha, "Alpha");
        session.stations().setPointName(new TileKey("main", 3, 1), "Beta");
        session.stations().setPointName(new TileKey("main", 5, 1), "Gamma");
        session.rebuild();

        assertTrue(findingAt(org.traincontrol.automationui.AutonomyChecks.STATION_AT_THE_END_OF_A_LINE,
            org.traincontrol.automationui.AutonomyChecks.Severity.ERROR, alpha), "a station at the end of a line, trains"
            + " not turning there, is not an error: " + session.checks().check());

        assertFalse(findingAt(org.traincontrol.automationui.AutonomyChecks.STATION_AT_THE_END_OF_A_LINE,
            org.traincontrol.automationui.AutonomyChecks.Severity.ERROR, new TileKey("main", 3, 1)), "a through station"
            + " was reported at the end of a line");

        // ONE FINDING AND ONE PIECE OF ADVICE: not the error and the warning that trains cannot turn there
        assertNull(trappedAt(alpha), "a station at the end of a line is reported twice, an error and a warning, with"
            + " advice that disagrees: " + session.checks().check());

        // NOR THE WARNING THAT IT REACHES NOTHING, which the error already says (MUTATION: drop the two keys from the
        // end-of-line removal in `AutonomySession.checkAfresh`)
        assertEquals(findingsAbout(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING, alpha)
            + findingsAbout(org.traincontrol.automationui.AutonomyChecks.TERMINUS_STRANDED, alpha), 0,
            "a station at the end of a line is also said to reach nothing, which its error already says: " + session.checks().check());

        // TRAINS MUST CHANGE DIRECTION THERE
        session.stations().setPointProperty(alpha, "mustReverse", Boolean.TRUE);
        session.rebuild();

        assertFalse(findingAt(org.traincontrol.automationui.AutonomyChecks.STATION_AT_THE_END_OF_A_LINE,
            org.traincontrol.automationui.AutonomyChecks.Severity.ERROR, alpha), "a station at the end of a line trains"
            + " must turn at is still an error: " + session.checks().check());
    }

    /** Trains must change direction at both ends of `threeStationsInARow`, so each sets off back along the line. */
    private void turnTrainsRoundAtBothEnds()
    {
        session.stations().setPointProperty(new TileKey("main", 1, 1), "mustReverse", Boolean.TRUE);
        session.stations().setPointProperty(new TileKey("main", 5, 1), "mustReverse", Boolean.TRUE);
        session.rebuild();
    }

    /** Whether the setup check has a finding of this kind and severity at this square. */
    private boolean findingAt(String messageKey, org.traincontrol.automationui.AutonomyChecks.Severity severity, TileKey at)
    {
        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (messageKey.equals(finding.getMessageKey()) && finding.getSeverity() == severity
                && at.equals(finding.getTile()))
            {
                return true;
            }
        }

        return false;
    }

    /**
     * Every clashing sensor is reported, and a page that clashes still poisons nothing (MT-223): "repeat" clashes on
     * TWO sensors and must produce two findings, and "third" shares a sensor only "repeat" holds and must produce none.
     */
    @Test
    public void testEveryClashingSensorIsReportedAndOnlyTheRepeatingPageIs() throws Exception
    {
        LayoutDiagram first = new LayoutDiagram("main", 8, 4, null, null);

        Diagrams.feedback(first, 1, 1, 5, 11);
        Diagrams.feedback(first, 3, 1, 6, 12);

        first.setPageId("1");
        first.checkBounds();

        // a zoomed copy: it repeats BOTH of main's sensors, and carries one of its own
        LayoutDiagram repeat = new LayoutDiagram("repeat", 8, 4, null, null);

        Diagrams.feedback(repeat, 1, 1, 5, 11);
        Diagrams.feedback(repeat, 3, 1, 6, 12);
        Diagrams.feedback(repeat, 5, 1, 7, 13);

        repeat.setPageId("2");
        repeat.checkBounds();

        // and a page sharing only the sensor that "repeat" alone holds
        LayoutDiagram third = new LayoutDiagram("third", 8, 4, null, null);

        Diagrams.feedback(third, 1, 1, 7, 13);

        third.setPageId("3");
        third.checkBounds();

        session.open(Arrays.asList(first, repeat, third));
        session.initialize("Default");

        java.util.List<String> clashes = new java.util.ArrayList<>();

        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (org.traincontrol.automationui.AutonomyChecks.DUPLICATE_SENSOR_PAGE.equals(
                finding.getMessageKey()))
            {
                clashes.add(finding.getSubject() + " @ " + finding.getTile());
            }
        }

        assertEquals(clashes.size(), 2,
            "both of the repeated sensors have to be reported - a page that duplicates forty of them "
            + "is forty things to fix, and reporting one leaves the other thirty-nine invisible "
            + "(MT-223).  Found: " + clashes);

        for (String clash : clashes)
        {
            assertTrue(clash.contains("repeat"),
                "the finding must name and point at the REPEATING page, not the one that had the "
                + "sensor first: " + clash);
        }

        // and the page that only shares what "repeat" alone brought is innocent
        for (String clash : clashes)
        {
            assertFalse(clash.contains("third"),
                "a page sharing a sensor that only the REPEATING page holds was reported, so that "
                + "page is still feeding what it holds into the seen set (LE2-B8): " + clash);
        }
    }

    /**
     * The editor warns about an arrival a train could never leave, and one nothing could reach.  A square is emitted as
     * one Point per side a train can arrive by and the copies do not share their edges, so a square can be reachable
     * while one of its arrivals is a trap.  The fixture is a square healthy from one side and stuck from the other.
     *
     * Which of TOWARD_A and TOWARD_B points which way is the tile's business, so both are applied and exactly one must
     * trap the arrival; the trapping direction is put back before the last assertion.  The no-way-in half cannot be
     * provoked by a diagram, so it is injected into the built graph.
     *
     * MUTATION: asking `reducer.getPoints()` - the squares - rather than the built graph finds neither.
     */
    @Test
    public void testTheEditorWarnsAboutACopyWithNoWayOutOrIn() throws Exception
    {
        LayoutDiagram page = SetupPages.deadEndRun(null);

        session.open(Arrays.asList(page));

        activeConfiguration("Copies");

        TileKey near = onMain(1, 1);
        TileKey middle = onMain(4, 1);
        TileKey stub = onMain(7, 1);

        namedStationInSession(near, "NearEnd");

        namedStationInSession(middle, "Middle");

        namedStationInSession(stub, "FarEnd");

        // Both ends may turn: an unmarked dead end traps its arrivals, and the fixture would start with two.
        session.stations().setPointFlag(near, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setPointFlag(stub, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        assertTrue(session.checks().destinationCopiesWithNoWayOut().isEmpty(),
            "an ordinary two-way run reports a station a train cannot leave: "
            + session.checks().destinationCopiesWithNoWayOut());

        assertTrue(session.checks().destinationCopiesWithNoWayIn().isEmpty(),
            "an ordinary two-way run reports a station nothing can reach: "
            + session.checks().destinationCopiesWithNoWayIn());

        // THE NO-WAY-IN HALF, BY INJECTION (FR-136).  No diagram provokes it, so the built graph the check reads is
        // handed one with every way into a copy of the middle station cut: the copy has to be named, and only that one.
        org.json.JSONObject injected = new org.json.JSONObject(session.buildConfigurationForInspection());

        String cutCopy = null;

        for (Object o : injected.getJSONArray("points"))
        {
            org.json.JSONObject point = (org.json.JSONObject) o;

            if (point.optBoolean("station", false) && point.getString("name").startsWith("Middle"))
            {
                cutCopy = point.getString("name");

                break;
            }
        }

        assertNotNull(cutCopy, "the middle station built to no copy, so there is none to cut the ways into");

        java.lang.reflect.Method noWayIn = Reflect.method(org.traincontrol.automationui.SetupChecks.class,
            "destinationCopiesWithNoWayIn", org.json.JSONObject.class, java.util.Map.class);

        assertTrue(((java.util.Map<?, ?>) noWayIn.invoke(session.checks(), injected, null)).isEmpty(),
            "control: the intact graph reports a copy nothing can reach");

        org.json.JSONArray kept = new org.json.JSONArray();

        int cut = 0;

        for (Object o : injected.getJSONArray("edges"))
        {
            org.json.JSONObject edge = (org.json.JSONObject) o;

            if (cutCopy.equals(edge.getString("end")))
            {
                cut++;

                continue;
            }

            kept.put(edge);
        }

        assertTrue(cut > 0, "control: nothing led into " + cutCopy + ", so there was no way in to cut");

        injected.put("edges", kept);

        java.util.Map<?, ?> unreachable = (java.util.Map<?, ?>) noWayIn.invoke(session.checks(), injected, null);

        assertEquals(unreachable.get(middle), cutCopy,
            "a copy of a healthy station with every way into it cut was not reported: " + unreachable);

        assertEquals(unreachable.size(), 1, "the copy nothing can reach was reported with others: " + unreachable);

        // ONE WAY ALONG THE FAR SECTION ONLY, so the middle station keeps its healthy arrival.
        Set<TileKey> far = new LinkedHashSet<>();

        for (int x = 5; x <= 7; x++)
        {
            far.add(new TileKey("main", x, 1));
        }

        session.directions().setDirection(far, Direction.TOWARD_A);
        session.rebuild();

        String outA = String.valueOf(session.checks().destinationCopiesWithNoWayOut());
        String inA = String.valueOf(session.checks().destinationCopiesWithNoWayIn());

        session.directions().setDirection(far, Direction.TOWARD_B);
        session.rebuild();

        String outB = String.valueOf(session.checks().destinationCopiesWithNoWayOut());
        String inB = String.valueOf(session.checks().destinationCopiesWithNoWayIn());

        assertTrue(outA.contains("Middle") || outB.contains("Middle"),
            "barring the far section one way leaves the middle station an arrival with no track out "
            + "of it, and nothing said so.  A train sent there can never leave, and autonomy may send "
            + "one.  Out: " + outA + " then " + outB);

        // AND THE FAR END IS NOT REPORTED: its only arrival is stuck, so it is a stuck SQUARE, which
        // checkStationUnreachable and checkStationReachesNothing already warn about.
        assertFalse(inA.contains("FarEnd") || inB.contains("FarEnd"),
            "a square whose every arrival is stuck was reported per-copy as well, which is the same "
            + "complaint the square-level checks already make.  In: " + inA + " then " + inB);

        assertTrue(outA.contains("Middle") != outB.contains("Middle"),
            "the same arrival was reported as trapped whichever way the far section was barred, so "
            + "the check is not reading the direction at all.  Out: " + outA + " then " + outB);

        // THE TRAPPING DIRECTION, PUT BACK FIRST: `subjectsOf` asks `check()` about the CURRENT state, which is
        // whatever the last `setDirection` set, and which of the two traps the arrival is the tile's business.
        session.directions().setDirection(far, outA.contains("Middle") ? Direction.TOWARD_A : Direction.TOWARD_B);
        session.rebuild();

        assertFalse(subjectsOf(org.traincontrol.automationui.AutonomyChecks.COPY_NO_WAY_OUT).isEmpty(),
            "the session knows about the trapped arrival but the editor never reports it");
    }

    /**
     * A square healthy while one of its arrivals gets the train nowhere: a station at each end and a plain sensor
     * beyond, a dead end.  From the west you can only carry on into it, and turning there leads back past Middle's other
     * copy, which no route passes (`testNoRoutePassesAnotherCopyOfTheTrainsOwnSquare`).  The control is the same
     * railway with the dead end a station: nothing is reported.
     *
     * MUTATION: counting any Point the train can get to, rather than only a STATION, makes this pass with the railway
     * unchanged.
     *
     * The walk's refusal to count a station on the SAME square needs a loop this run lacks: defensive, not
     * demonstrated.
     */
    @Test
    public void testTheEditorWarnsAboutACopyThatReachesNoOtherStation() throws Exception
    {
        LayoutDiagram page = SetupPages.deadEndRun(null);

        session.open(Arrays.asList(page));

        activeConfiguration("Reaches");

        TileKey near = onMain(1, 1);
        TileKey middle = onMain(4, 1);
        TileKey stub = onMain(7, 1);

        namedStationInSession(near, "NearEnd");

        namedStationInSession(middle, "Middle");

        session.stations().setPointFlag(near, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setPointFlag(stub, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setStation(stub, true);

        session.rebuild();

        assertTrue(session.checks().destinationCopiesReachingNoStation().isEmpty(),
            "with the stub a station, every arrival gets somewhere - and "
            + "this reported one that does not: " + session.checks().destinationCopiesReachingNoStation());

        // NOW THE STUB IS NO STATION, which is the whole change: the train gets there and still has nowhere it may stop,
        // the control for reporting on STATIONS rather than Points.
        session.stations().setStation(stub, false);

        session.rebuild();

        java.util.Map<TileKey, String> stranded = session.checks().destinationCopiesReachingNoStation();

        assertFalse(stranded.isEmpty(),
            "a station whose eastward arrival can only carry on into a dead end nothing may turn at "
            + "reaches no other station, and nothing said so.  This is the shape Adam asked for: a "
            + "way in, a way out, and nowhere to go.  Copies: " + stranded
            + "  no way out: " + session.checks().destinationCopiesWithNoWayOut());

        assertTrue(String.valueOf(stranded).contains("Middle"),
            "the station that reaches nothing is Middle, and this named something else: " + stranded);

        // AND NOT THE STUB, which is not a station and is nobody's destination.
        assertFalse(String.valueOf(stranded).contains("7,1"),
            "plain track was reported as a station that reaches nothing: " + stranded);

        // AND THE SQUARE-LEVEL CHECK IS SILENT, which is the reason this one exists.  If it fired
        // here, this check would be a second way of saying something the editor already says.
        assertFalse(subjectsOf(
            org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING).contains("Middle"),
            "the square-level check already reports Middle, so a copy-level check adds nothing here "
            + "and the fixture is not the shape it was meant to be");

        assertFalse(subjectsOf(
            org.traincontrol.automationui.AutonomyChecks.COPY_REACHES_NOTHING).isEmpty(),
            "the session knows the arrival gets nowhere but the editor never reports it");
    }

    /**
     * A square trains turn around at, from which no station can be reached, is reported (OB-113).  The second half
     * gives the pocket a station, which stops the notice, so the check is not one that lists every reversing point.
     *
     * MUTATION: dropping the `!reachesAStation` condition fails the second half; removing the call to
     * `checkReversingGoesSomewhere` fails the first.
     */
    @Test
    public void testAReversingPointThatLeadsNowhereIsReported() throws Exception
    {
        LayoutDiagram page = SetupPages.run(pageFileUrl());

        // A second run of track, not joined to the first.  The station is over on the original one.
        Diagrams.feedback(page, 1, 3, 7, 13);
        Diagrams.straight(page, 2, 3);
        Diagrams.straight(page, 3, 3);
        Diagrams.feedback(page, 4, 3, 8, 14);

        session.open(Arrays.asList(page));

        TileKey station = onMain(1, 1);
        TileKey farEnd = onMain(1, 3);
        TileKey reversing = onMain(4, 3);

        namedStation(station, "Bahnhof");
        session.stations().setPointName(farEnd, "Siding End");
        session.stations().setPointName(reversing, "Turnback");

        // Reversing is a property of the ACTIVE configuration, and setPointProperty returns quietly
        // when there is none - so without these two lines the flag below does nothing at all.
        activeConfiguration("Reversing");

        session.stations().setPointFlag(reversing, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        // Precondition: a fixture that never set the flag looks like a check that did not fire.
        assertTrue(session.stations().mayTurnTiles().contains(reversing)
            || session.stations().mandatoryTurnTiles().contains(reversing),
            "precondition: the square is not actually one where trains change direction");

        if (!hasFinding(org.traincontrol.automationui.AutonomyChecks.REVERSING_LEADS_NOWHERE))
        {
            // Said with the whole list, because a check that did not fire and a check that fired about
            // some other square look identical from a boolean.
            StringBuilder saw = new StringBuilder();

            for (org.traincontrol.automationui.AutonomyChecks.Finding f : session.checks().check())
            {
                saw.append("\n  ").append(f.getMessageKey()).append(" ").append(f.getSubject());
            }

            fail("a square trains turn around at, with no station reachable from it, was not reported. "
                + "Turning around somewhere a train can never get to a station from is the shape of "
                + "OB-113 - a route that does not exist and nothing on the diagram saying why. "
                + "Findings were:" + saw);
        }

        // The control: give that pocket of track a station, and the notice has to go.  This is the half
        // that separates the check from one that simply lists every reversing point on the railway.
        session.getStore().setStation(farEnd, true);

        session.rebuild();

        assertFalse(hasFinding(org.traincontrol.automationui.AutonomyChecks.REVERSING_LEADS_NOWHERE),
            "the notice stayed after a station appeared within reach of the reversing square, so it is "
            + "reporting reversing points rather than reversing points that lead nowhere - which is how "
            + "a findings list stops being read");
    }

    /**
     * A pocket whose only station is one autonomy may never choose still leads nowhere: the runtime's
     * `Layout.isSendableDestination` requires `!isReversing() && isAutoDestination()`.  Only the square-level clauses
     * are checked.  The fixture is the one above with one flag moved.
     *
     * MUTATION: counting a station regardless of `isAutoDestination` fails the second half; counting nothing at all
     * fails the first.
     */
    @Test
    public void testAPocketWhoseOnlyStationIsAParkingBerthStillLeadsNowhere() throws Exception
    {
        LayoutDiagram page = SetupPages.run(pageFileUrl());

        Diagrams.feedback(page, 1, 3, 7, 13);
        Diagrams.straight(page, 2, 3);
        Diagrams.straight(page, 3, 3);
        Diagrams.feedback(page, 4, 3, 8, 14);

        session.open(Arrays.asList(page));

        TileKey station = onMain(1, 1);
        TileKey farEnd = onMain(1, 3);
        TileKey reversing = onMain(4, 3);

        namedStation(station, "Bahnhof");
        session.stations().setPointName(farEnd, "Siding End");
        session.stations().setPointName(reversing, "Turnback");

        activeConfiguration("Reversing");

        session.stations().setPointFlag(reversing, AutonomyBuilder.CAN_REVERSE, true);

        // The pocket gets its station, which is what silences the notice above.
        session.getStore().setStation(farEnd, true);

        session.rebuild();

        assertTrue(session.stations().mayTurnTiles().contains(reversing)
            || session.stations().mandatoryTurnTiles().contains(reversing),
            "precondition: the square is not actually one where trains change direction");

        assertFalse(hasFinding(org.traincontrol.automationui.AutonomyChecks.REVERSING_LEADS_NOWHERE),
            "precondition: an ordinary station in the pocket must silence the notice, or the second "
            + "half below proves nothing");

        // AND NOW IT IS A BERTH AUTONOMY MAY NEVER CHOOSE.
        session.stations().setAutoDestination(farEnd, false);

        session.rebuild();

        assertFalse(session.stations().isAutoDestination(farEnd),
            "the fixture did not take: the station is still one autonomy may choose");

        assertTrue(hasFinding(org.traincontrol.automationui.AutonomyChecks.REVERSING_LEADS_NOWHERE),
            "the only station reachable from that reversing point is one autonomy will never choose, "
            + "so a train sent there turns around and is still nowhere - which is exactly what this "
            + "notice is for, and the editor counted it as somewhere to go (V36-C4)");

        // AND THE SEVERITY IS THE ONE HE ASKED FOR.
        for (org.traincontrol.automationui.AutonomyChecks.Finding f : session.checks().check())
        {
            if (!org.traincontrol.automationui.AutonomyChecks.REVERSING_LEADS_NOWHERE
                .equals(f.getMessageKey())) continue;

            assertEquals(f.getSeverity(),
                org.traincontrol.automationui.AutonomyChecks.Severity.NOTICE,
                "Adam asked for a notice, and tightening the rule is only safe because it is one");
        }
    }
    /**
     * What a square is called: what somebody named it, then the sensor address printed beside it, then where it is.
     * The rule lives in the session so the diagram's right-click menu (OB-112) and the editor ask the same one.
     *
     * MUTATION: dropping the feedback branch fails the second assertion; returning the coordinates always fails all
     * three.
     */
    @Test
    public void testASquareIsNamedByWhatIsKnownAboutIt() throws Exception
    {
        LayoutDiagram page = openedPageOnDisk();

        TileKey named = onMain(1, 1);
        TileKey sensor = onMain(4, 1);
        TileKey plain = onMain(2, 1);

        session.stations().setPointName(named, "  Bahnhof  ");

        assertEquals(session.stations().describeTile(named), "Bahnhof",
            "a square somebody named is called that - trimmed, because the name is going into a menu "
            + "heading and the padding a text field leaves behind is not part of it");

        String sensorName = session.stations().describeTile(sensor);

        assertTrue(sensorName.startsWith("s88 "),
            "an unnamed sensor square is known by the address printed on the diagram next to it, "
            + "which is the only thing about it the user can already see. Got: " + sensorName);

        assertEquals(session.stations().describeTile(plain), "2,1",
            "a square with neither a name nor a sensor has only where it is");
    }

    /**
     * "May change direction here" is judged by where a train can GO, not by what arrives (OB-123).  Both halves are in
     * one test because `hasFinding` asks by message key and not by square: the far end, also set reversing, is the
     * control.
     *
     * MUTATION: putting `arrivalSides(tile).size() < 2` back reports the middle square and fails.
     */
    @Test
    public void testMayTurnIsJudgedByWhereATrainCanGo() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("OB123");

        TileKey middle = onMain(3, 1);
        TileKey east = onMain(5, 1);
        TileKey west = onMain(1, 1);

        session.stations().setPointName(middle, "LowerBack");
        session.stations().setPointName(west, "Stub");

        session.stations().setPointFlag(middle, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setPointFlag(west, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        // Precondition: with track running both ways the middle is not the case under test at all.
        assertEquals(session.stations().arrivalSides(middle).size(), 2,
            "precondition: the middle square does not have two arrivals to begin with, so making it "
            + "one-way below proves nothing");

        // Trains may run only eastward over the second half.
        assertTrue(session.directions().setOneWayRun(middle, east) > 0,
            "precondition: the run east could not be made one-way, so the shape this test is about "
            + "was never built");

        session.rebuild();

        assertEquals(session.stations().arrivalSides(middle).size(), 1,
            "precondition: the middle square still has two arrival sides after the run was made "
            + "one-way, so this is not the one-in-two-out case Adam described");

        java.util.List<String> reported = subjectsOf(
            org.traincontrol.automationui.AutonomyChecks.MAY_TURN_ON_DEAD_END);

        // THE CASE. One way in, and still somewhere to carry on to.
        assertFalse(reported.contains("LowerBack"),
            "the square a train can enter from one side and leave by either was reported as a place "
            + "where \"every train turns around anyway\" - it can carry on east, which is the whole "
            + "of OB-123. Reported: " + reported);

        // THE CONTROL, which is what stops this passing by the check having been switched off.
        assertTrue(reported.contains("Stub"),
            "the end of the line - one way in, and the only way out is back the way you came - is no "
            + "longer reported, so the check has stopped saying anything rather than saying the right "
            + "thing. Reported: " + reported);
    }

    /**
     * Two ways in and one way out is still a real choice, for the train that came the other way: a departure count
     * would call the setting pointless.
     *
     * MUTATION: `return departures.size() < 2` in place of the per-arrival answer fails this.
     */
    @Test
    public void testTwoWaysInAndOneOutIsStillAChoice() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("OB123b");

        TileKey middle = onMain(3, 1);
        TileKey west = onMain(1, 1);

        session.stations().setPointName(middle, "LowerBack");

        session.stations().setPointFlag(middle, AutonomyBuilder.CAN_REVERSE, true);

        // Trains may run only EASTWARD over the western half, so the middle square can be arrived at
        // from the west but not departed to it.
        assertTrue(session.directions().setOneWayRun(west, middle) > 0,
            "precondition: the western run could not be made one-way");

        session.rebuild();

        assertEquals(session.stations().arrivalSides(middle).size(), 2,
            "precondition: the middle square no longer has two arrivals, so this is not the "
            + "two-in-one-out case this test is about");

        java.util.List<String> reported = subjectsOf(
            org.traincontrol.automationui.AutonomyChecks.MAY_TURN_ON_DEAD_END);

        assertFalse(reported.contains("LowerBack"),
            "a square with two ways in and one way out was called a place where every train turns "
            + "round anyway. The western half runs one way EASTWARD, so the train that arrived from "
            + "the west can carry on east; only the one that came from the east is forced to turn - "
            + "it cannot go back west. Reported: " + reported);
    }

    /**
     * The findings walk the railway a TRAIN can use, red arrows included (OB-120): bars only ever REMOVE runs.  Both
     * halves are asserted together: without the bar the station is fine, with it the station is stranded.
     *
     * MUTATION: let `AutonomyBuilder.arrivalAllowed` ignore the bars, and this fails: the findings follow the build.
     */
    @Test
    public void testTheFindingsObeyTheRedArrows() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("OB120");

        TileKey west = onMain(1, 1);
        TileKey east = onMain(5, 1);

        namedStationInSession(west, "WestEnd");

        namedStationInSession(east, "EastEnd");

        // Trains turn around at the west end, or a train standing there faces the buffers and is sent nowhere
        session.stations().setPointFlag(west, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        // A railway where the two stations can reach each other is the control: without it, a finding
        // that fires for some unrelated reason would look like the bar working.
        assertFalse(subjectsOf(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING)
            .contains("WestEnd"),
            "precondition: the west end already reaches nothing before anything was barred, so this "
            + "fixture cannot show what barring does");

        // Now shut the only way into the east end.
        java.util.List<org.traincontrol.automationui.TilePorts.Side> ways =
            session.stations().arrivalSides(east);

        assertFalse(ways.isEmpty(), "precondition: the east end has no arrival sides to bar");

        session.stations().setBarredArrivals(east, new java.util.LinkedHashSet<>(ways));

        session.rebuild();

        java.util.List<String> stranded =
            subjectsOf(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING);

        java.util.List<String> terminus =
            subjectsOf(org.traincontrol.automationui.AutonomyChecks.TERMINUS_STRANDED);

        assertTrue(stranded.contains("WestEnd") || terminus.contains("WestEnd"),
            "the west end can now reach no station a train may actually enter - every way into the "
            + "east end is barred - and nothing said so. The findings are walking runs the railway "
            + "refuses, which is the half of OB-120 that never reached its call sites. Reported: "
            + stranded + " / " + terminus);
    }

    /**
     * A compulsory turn that reaches nothing is named as a terminus: `AutonomyChecks.isTerminus` must not rely on the
     * authored "terminus" key or on "no reduced edge leaves the tile".
     */
    @Test
    public void testAStrandedCompulsoryTurnIsNamedAsATerminus() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        activeConfiguration("AMG");

        TileKey west = onMain(1, 1);
        TileKey east = onMain(5, 1);

        namedStationInSession(west, "WestEnd");

        namedStationInSession(east, "EastEnd");

        session.stations().setPointFlag(west, AutonomyBuilder.MUST_REVERSE, true);

        session.stations().setBarredArrivals(east, new java.util.LinkedHashSet<>(session.stations().arrivalSides(east)));

        session.rebuild();

        assertTrue(session.stations().mandatoryTurnTiles().contains(west), "precondition: the west end is not a compulsory turn");

        java.util.List<String> stranded =
            subjectsOf(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING);

        java.util.List<String> terminus =
            subjectsOf(org.traincontrol.automationui.AutonomyChecks.TERMINUS_STRANDED);

        assertTrue(stranded.contains("WestEnd") || terminus.contains("WestEnd"),
            "precondition: the west end reaches nothing and neither finding names it: " + stranded + " / " + terminus);

        assertTrue(terminus.contains("WestEnd"),
            "the west end is a compulsory turn that reaches no station, and the check named it as a station that reaches"
            + " nothing rather than as a terminus a train would be stranded at (AMG-C1)");
    }

    /**
     * The findings ask the build where trains can get to, and work none of it out themselves (OB-120): a walk over the
     * reduction's edges would be a second answer that can drift from the railway's.
     *
     * MUTATION: call `reducer.findPath` (or any reducer walk) from `AutonomyChecks`, and this fails.
     */
    @Test
    public void testTheFindingsAskTheBuildWhereTrainsCanGo() throws Exception
    {
        String checks = SourceOf.fileDeclaring("public class AutonomyChecks");

        assertFalse(checks.contains("findPath(") || checks.contains("reachableTiles("),
            "the findings walk the reduction again, re-applying the turn sets, the red arrows and the closures by hand,"
            + " instead of reading the reach the build gives them (BuiltReach)");

        assertTrue(checks.contains("checkReversingGoesSomewhere(reducer, mayTurn, mustTurn, reach,")
            && checks.contains("checkStations(reducer, termini, mustTurn, closed, reach)"),
            "the two reachability checks are no longer both given the build's reach");
    }

    /**
     * A station whose one copy cannot leave by a side the track goes reaches nothing, as the railway has it: Middle is
     * reached from the east only and a train there faces west, a dead end.  A walk starting facing every way would find
     * EastEnd; the railway is right.
     *
     * MUTATION: start the square's walk from every way out of the square rather than from its copies, and this fails.
     */
    @Test
    public void testAStationWhoseOnlyCopyCannotLeaveThatWayReachesNothing() throws Exception
    {
        session.open(Arrays.asList(SetupPages.twoEndedStation(pageFileUrl())));
        session.initialize("OneCopy");

        TileKey west = onMain(1, 1);
        TileKey middle = onMain(3, 1);
        TileKey east = onMain(5, 1);

        namedStationInSession(middle, "Middle");
        namedStationInSession(east, "EastEnd");
        session.stations().setPointFlag(east, AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        assertFalse(strandedNames().contains("Middle"),
            "precondition: with track both ways Middle already reaches no station: " + strandedNames());

        assertTrue(session.directions().setOneWayRun(middle, west) > 0, "precondition: the run west of Middle could not be made one-way");
        session.rebuild();

        assertEquals(session.stations().arrivalSides(middle), Arrays.asList(Side.E),
            "precondition: Middle is not reached from the east only, so it is not the one-copy shape");

        assertTrue(strandedNames().contains("Middle"),
            "Middle's one copy faces west, into a dead end, and no train there can face east: the railway routes it"
                + " nowhere, and the editor did not say so: " + strandedNames());
    }

    /**
     * A copy trains may not stop at does not hide a station copy that reaches nothing: Middle refuses arrivals from the
     * east, so the copy a train sent there stands on faces east into a dead end.  A square-level answer would call
     * Middle fine.
     *
     * MUTATION: let `BuiltReach.bySquare` start from every copy of a station rather than from its station copies, and
     * this fails.
     */
    @Test
    public void testABarredCopyDoesNotHideAStrandedStation() throws Exception
    {
        session.open(Arrays.asList(SetupPages.twoEndedStation(pageFileUrl())));
        session.initialize("Barred");

        TileKey west = onMain(1, 1);
        TileKey middle = onMain(3, 1);

        namedStationInSession(west, "WestEnd");
        session.stations().setPointFlag(west, AutonomyBuilder.CAN_REVERSE, true);
        namedStationInSession(middle, "Middle");
        session.rebuild();

        assertFalse(strandedNames().contains("Middle"),
            "precondition: unbarred, Middle already reaches no station: " + strandedNames());

        session.stations().setBarredArrivals(middle, new LinkedHashSet<>(Arrays.asList(Side.E)));
        session.rebuild();

        assertEquals(session.stations().getBarredArrivals(middle), new LinkedHashSet<>(Arrays.asList(Side.E)),
            "precondition: Middle does not refuse arrivals from the east");

        assertTrue(strandedNames().contains("Middle"),
            "a train sent to Middle arrives from the west and can only carry on into a dead end, and the editor said"
                + " nothing, because the copy trains may not stop at reaches WestEnd: " + strandedNames());
    }

    /** The stations said to reach nothing, either way of saying it. */
    private List<String> strandedNames()
    {
        List<String> out = new ArrayList<>(subjectsOf(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING));

        out.addAll(subjectsOf(org.traincontrol.automationui.AutonomyChecks.TERMINUS_STRANDED));

        return out;
    }

    /**
     * A station set to No - Nothing Can Pass is said to be, once - not reported as unreachable (FR-101).
     *
     * MUTATION: let the reachability sentences report a closed station again, or leave out the new one, and this fails.
     */
    @Test
    public void testAStationNothingCanPassIsSaidToBeClosed() throws Exception
    {
        session.open(Arrays.asList(platformWithTwoApproaches()));
        session.initialize("Closed");

        TileKey platform = onMain(5, 1);
        TileKey other = onMain(1, 1);

        session.stations().setStation(platform, true);
        session.stations().setStation(other, true);
        session.stations().setStation(new TileKey("main", 7, 1), true);
        session.rebuild();

        String unreachable = org.traincontrol.automationui.AutonomyChecks.STATION_UNREACHABLE;
        String closed = "autosetup.ui.checkStationClosed";

        assertEquals(findingsAbout(unreachable, platform), 0, "precondition: in service, the platform is already"
            + " reported as one no train can reach");

        session.stations().setPointProperty(platform, "active", Boolean.FALSE);
        session.rebuild();

        assertEquals(findingsAbout(closed, platform), 1, "a station set to No - Nothing Can Pass is not said to be -"
            + " Adam, FR-101: \"say that is marked for nothing to be able to pass, user to validate if intentional\"");

        assertEquals(findingsAbout(unreachable, platform)
            + findingsAbout(org.traincontrol.automationui.AutonomyChecks.STATION_REACHES_NOTHING, platform)
            + findingsAbout(org.traincontrol.automationui.AutonomyChecks.TERMINUS_STRANDED, platform), 0,
            "a station set to No - Nothing Can Pass is still reported as one no train can reach or leave, with advice"
            + " about the directions");
    }

    /**
     * Each per-square check says one finding on each square it is handed, with that square's words, and nothing for no
     * map.  A reversal missing one square's length asks for a number, a run of them says how many, an unset count reads
     * as one.
     *
     * MUTATION: give any of these findings no square, or the run's message to one square, and this fails.
     */
    @Test
    public void testEachPerSquareCheckSaysOneFindingOnEachSquare() throws Exception
    {
        TileKey a = new TileKey("main", 1, 1);
        TileKey b = new TileKey("main", 2, 2);
        TileKey c = new TileKey("main", 3, 3);
        java.util.Map<TileKey, Integer> counts = new java.util.LinkedHashMap<>();
        java.util.Map<TileKey, String> texts = new java.util.LinkedHashMap<>();

        counts.put(a, 1);
        counts.put(b, 3);
        counts.put(c, null);
        texts.put(a, "x");
        texts.put(b, "y");

        Class<?> reducer = org.traincontrol.automationui.GraphReducer.class;
        String w = "WARNING ";

        assertEquals(findings("checkReversalsWithoutLength", new Class<?>[] {reducer, java.util.Map.class}, null,
            counts), Arrays.asList(w + "autosetup.ui.checkReversalNeedsLength " + a + " " + a + " 1",
            w + "autosetup.ui.checkReversalNeedsLengthRun " + b + " " + b + " 3",
            w + "autosetup.ui.checkReversalNeedsLength " + c + " " + c + " 1"));
        assertEquals(findings("checkTermini", new Class<?>[] {reducer, java.util.Map.class}, null,
            java.util.Collections.singletonMap(b, 2)), Arrays.asList("ERROR autosetup.ui.checkTerminusTwoWaysIn " + b
            + " " + b + " 2"));
        assertEquals(findings("checkBadCopies", new Class<?>[] {java.util.Map.class, String.class}, texts, "k"),
            Arrays.asList(w + "k x " + a + " 0", w + "k y " + b + " 0"));
        assertEquals(findings("checkCoveredCaptions", new Class<?>[] {reducer, java.util.Map.class}, null,
            java.util.Collections.singletonMap(a, c)),
            Arrays.asList(w + "autosetup.ui.checkCaptionCovered " + c + " " + a + " 0"));
        assertEquals(findings("checkRepeatedSensorPages", new Class<?>[] {java.util.Map.class}, texts),
            Arrays.asList("ERROR autosetup.ui.checkDuplicateSensorPage x " + a + " 0",
                "ERROR autosetup.ui.checkDuplicateSensorPage y " + b + " 0"));
        assertEquals(findings("checkBadCopies", new Class<?>[] {java.util.Map.class, String.class}, null, "k"),
            new ArrayList<String>(), "no map, no findings");
    }

    /** What a private check of `AutonomyChecks` finds, a line a finding: severity, key, subject, square, count. */
    private static List<String> findings(String check, Class<?>[] types, Object... args) throws Exception
    {
        List<String> out = new ArrayList<>();

        for (Object each : (List<?>) Reflect.method(org.traincontrol.automationui.AutonomyChecks.class, check, types)
            .invoke(null, args))
        {
            org.traincontrol.automationui.AutonomyChecks.Finding finding =
                (org.traincontrol.automationui.AutonomyChecks.Finding) each;

            out.add(finding.getSeverity() + " " + finding.getMessageKey() + " " + finding.getSubject() + " "
                + finding.getTile() + " " + finding.getCount());
        }

        return out;
    }

    /**
     * A station every train must turn around at may have only one way in (MT-361).  An ERROR is asserted, since
     * `errorCount() > 0` refuses to start autonomy.  The three remedies the message names all clear it: bar one way in,
     * change the square to "may turn around", or stop calling it a station.
     *
     * MUTATIONS: dropping the `isStation` test reports the reversing point; dropping the barred-arrival test leaves the
     * first remedy unable to clear it; using `isTurnAround` instead of `mandatoryTurnTiles` reports the may-turn
     * square.
     */
    @Test
    public void testATerminusWithTwoWaysInIsAnError() throws Exception
    {
        session.open(Arrays.asList(SetupPages.twoEndedStation(pageFileUrl())));
        session.initialize("Termini");

        TileKey middle = onMain(3, 1);

        session.stations().setStation(middle, true);
        session.stations().setPointProperty(middle, "mustReverse", Boolean.TRUE);
        session.rebuild();

        assertTrue(session.stations().isMustTurnAround(middle),
            "the fixture did not take: " + middle + " has to be a square every train must turn at");

        assertTrue(session.getStore().isStation(middle),
            "the fixture did not take: " + middle + " has to be a station");

        assertEquals(session.lengths().terminiWithTwoWaysIn().get(middle), Integer.valueOf(2),
            "the middle sensor of this page has track on both sides, so two sides reach it - and the"
            + " rule counted " + session.lengths().terminiWithTwoWaysIn().get(middle) + ".  Without two this test"
            + " is about a fixture that cannot show the fault: " + session.lengths().terminiWithTwoWaysIn());

        assertTrue(hasFinding(org.traincontrol.automationui.AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN),
            "a station where every train must turn around has track reaching it from both sides and"
            + " nothing objected. It is two termini, each sending its trains back the way they came,"
            + " and the track out of the far side is never used (Adam, MT-361)");

        // AN ERROR, NOT A WARNING: only an error refuses to start autonomy.
        assertEquals(severityOf(org.traincontrol.automationui.AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN),
            org.traincontrol.automationui.AutonomyChecks.Severity.ERROR,
            "the finding is not an ERROR, so autonomy still starts on a railway carrying it - which is"
            + " exactly what Adam asked to stop: \"make this be an autonomy ERROR that the user has to"
            + " fix\"");

        assertTrue(session.checks().errorCount() > 0,
            "the finding is an error and `errorCount()` does not count it, so every door that asks that"
            + " question - the Start button, the refusal - would still offer to run this setup");

        // REMEDY ONE: bar one way in with the arrows.
        session.stations().setBarredArrivals(middle,
            java.util.Collections.singleton(org.traincontrol.automationui.TilePorts.Side.W));
        session.rebuild();

        assertFalse(hasFinding(org.traincontrol.automationui.AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN),
            "one way in is barred, so this square has one way in - and the error the message tells the"
            + " operator to fix that way is still there, which would leave them nothing to do");

        // REMEDY TWO: let trains run through it instead.
        session.stations().setBarredArrivals(middle, java.util.Collections.<org.traincontrol.automationui.TilePorts.Side>emptySet());
        session.stations().setPointProperty(middle, "mustReverse", Boolean.FALSE);
        session.stations().setPointProperty(middle, "canReverse", Boolean.TRUE);
        session.rebuild();

        assertFalse(hasFinding(org.traincontrol.automationui.AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN),
            "a station where trains MAY turn around is reported as a terminus with two ways in. That is"
            + " the ordinary station a train can either run through or reverse in, which is what \"may\""
            + " is for - and the rule has taken the operator's choice away");

        // REMEDY THREE, and the square this rule must leave alone: a must-turn square that is not a
        // station is a reversing point, and two ways into one of those is a mid-layout turn-round.
        session.stations().setPointProperty(middle, "canReverse", Boolean.FALSE);
        session.stations().setPointProperty(middle, "mustReverse", Boolean.TRUE);
        session.stations().setStation(middle, false);
        session.rebuild();

        assertFalse(session.getStore().isStation(middle),
            "the fixture did not take: the square has to stop being a station for this claim");

        assertFalse(hasFinding(org.traincontrol.automationui.AutonomyChecks.TERMINUS_WITH_TWO_WAYS_IN),
            "a square that turns every train round and is NOT a station is reported as a terminus. It is"
            + " emitted as a plain reversing point, and a reversing point with track on both sides is an"
            + " ordinary mid-layout turn-round - `core.testNonReversibleTrains` is built on one");
    }

    /** The severity of the first finding carrying this key, or null. */
    private org.traincontrol.automationui.AutonomyChecks.Severity severityOf(String messageKey)
    {
        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (finding.getMessageKey().equals(messageKey)) return finding.getSeverity();
        }

        return null;
    }

    /**
     * A station shut from every direction is reported - as INFORMATION (MT-078).  The editor will not let anybody tick
     * the last way in, so this is for the ways round it; a bar is advisory, so an ERROR would block the whole setup
     * over a station the operator can still use.
     */
    @Test
    public void testAStationWithEveryWayInBarredIsReported() throws Exception
    {
        LayoutDiagram page = SetupPages.twoEndedStation(pageFileUrl());

        session.open(Arrays.asList(page));

        TileKey station = onMain(3, 1);

        namedStationInSession(station, "Bahnhof");

        session.stations().setBarredArrivals(station,
            new java.util.LinkedHashSet<>(session.stations().arrivalSides(station)));

        assertTrue(session.directions().shutStations().containsKey(station),
            "a station no train can reach is not being noticed");

        boolean reported = false;

        for (org.traincontrol.automationui.AutonomyChecks.Finding finding : session.checks().check())
        {
            if (org.traincontrol.automationui.AutonomyChecks.NO_ARRIVALS_LEFT
                .equals(finding.getMessageKey()))
            {
                reported = true;

                assertEquals(finding.getSeverity(),
                    org.traincontrol.automationui.AutonomyChecks.Severity.INFO,
                    "a station with every way in barred is still reachable by hand, so reporting it "
                    + "as an ERROR stops the whole setup running over something the operator can "
                    + "still use (MT-078)");
            }
        }

        assertTrue(reported,
            "nothing told the user autonomy will no longer send a train to their station");
    }
    /**
     * And the CHECKS are actually given it (OB-120), which is a separate question: asked of the findings themselves,
     * since a test of the rule alone could not fail.
     *
     * MUTATION: hand `barredArrivals()` to `AutonomyChecks.run` again and the second assertion fails.
     */
    @Test
    public void testClosingASquareCutsOffWhatIsBeyondIt() throws Exception
    {
        session.open(Arrays.asList(SetupPages.deadEndRun(null)));

        activeConfiguration("CutOff");

        final TileKey near = onMain(1, 1);
        final TileKey middle = onMain(4, 1);
        final TileKey far = onMain(7, 1);

        session.stations().setStation(near, true);
        session.stations().setStation(far, true);

        // Trains turn around at the near end, or a train standing there faces the buffers and is sent nowhere
        session.stations().setPointFlag(near, AutonomyBuilder.CAN_REVERSE, true);

        session.rebuild();

        // THE CONTROL: with everything in service the far station is reachable, so the assertion
        // below cannot be satisfied by a railway that was broken to begin with.
        assertFalse(unreachable(session.checks().check()).contains(far),
            "control: the far station is already unreachable with every square in service, so this "
            + "fixture cannot show what closing one does.  Findings: " + session.checks().check());

        session.stations().setPointProperty(middle, "active", Boolean.FALSE);

        session.rebuild();

        assertTrue(unreachable(session.checks().check()).contains(far),
            "the middle of the run was switched out of service and the station beyond it is still "
            + "reported as reachable.  The runtime blocks every path through a closed square - "
            + "manual routes included - and the cross on the diagram says so, but the checks walked "
            + "straight through it (V31-C3).  Findings: " + session.checks().check());

        // The closed square is not a destination either: in manual mode inactive endpoints and intermediates are
        // refused, just not inactive start points.  The START is exempt by construction, so it is not tested here.
        session.stations().setStation(middle, true);

        session.rebuild();

        // SAID IN ITS OWN WORDS (FR-101): the closed station is named as closed rather than as unreachable, which it
        // also is.
        assertEquals(findingsAbout(org.traincontrol.automationui.AutonomyChecks.STATION_CLOSED, middle), 1,
            "a station switched out of service is still offered as somewhere to send a train.  "
            + "Inactive means nothing can pass - the runtime refuses it as a destination at every "
            + "door now, so offering it is a destination the railway will refuse.  Findings: "
            + session.checks().check());
    }

    /** The tiles carrying an unreachable-station finding in these findings. */
    private static java.util.Set<TileKey> unreachable(
        java.util.List<org.traincontrol.automationui.AutonomyChecks.Finding> findings)
    {
        java.util.Set<TileKey> out = new java.util.LinkedHashSet<>();

        for (org.traincontrol.automationui.AutonomyChecks.Finding f : findings)
        {
            if (org.traincontrol.automationui.AutonomyChecks.STATION_UNREACHABLE.equals(f.getMessageKey()))
            {
                out.add(f.getTile());
            }
        }

        return out;
    }
}
