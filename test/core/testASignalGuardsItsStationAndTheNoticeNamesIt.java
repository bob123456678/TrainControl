package core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryType;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.marklin.MarklinAccessory;
import support.AutonomyPanel;
import support.AutonomySessionFixture;
import support.Components;
import support.Diagrams;
import support.DiskState;
import support.Narrowed;
import support.Reflect;
import support.SetupPages;

/**
 * A station's signals and entry guards are kept, built and checked, and clicking a notice or a finding shows where it
 * is.  A topic class split from the former `testAutonomyDiagramSession` (FR-136 Phase 3); the session and layout
 * folder every claim starts from are built by `AutonomySessionFixture`.
 *
 * @author Adam
 */
public class testASignalGuardsItsStationAndTheNoticeNamesIt extends AutonomySessionFixture
{
    /** The check that names an entry guard no train coming in runs over. */
    private static final String OFF_THE_WAY_IN = "autosetup.ui.checkGuardOffTheWayIn";

    /**
     * A station's protecting signal survives a save, and is not read while the square is not a station - it is kept for
     * when it is one again (`testADemotedStationHasItsSettingsBackWhenItIsAStationAgain`).
     */
    @Test
    public void testAProtectingSignalIsKeptAndForgottenWithTheStation() throws Exception
    {
        openedPageOnDisk();

        TileKey station = stationAt(1, 1);
        TileKey signal = onMain(2, 1);

        session.guards().setProtectingSignal(station, signal);

        assertEquals(session.guards().getProtectingSignal(station), signal);

        session.save();

        AutonomySession reopened = reopenedOn(SetupPages.run(pageFileUrl()));

        assertEquals(reopened.guards().getProtectingSignal(station), signal,
            "the pairing did not survive the file");

        // and a square that stops being a station is not somewhere trains are held out of
        reopened.stations().setStation(station, false);

        assertNull(reopened.guards().getProtectingSignal(station),
            "a plain point kept a signal protecting it");
    }

    /**
     * A station may be guarded by more than one signal, and every one of them survives the file: the second signal
     * has to come back, and the first has to still be first.
     */
    @Test
    public void testAStationKeepsEverySignalGuardingIt() throws Exception
    {
        openedPageOnDisk();

        TileKey station = stationAt(1, 1);
        TileKey north = onMain(2, 1);
        TileKey south = onMain(3, 1);

        session.guards().setProtectingSignals(station, Arrays.asList(north, south));

        session.save();

        AutonomySession reopened = reopenedOn(SetupPages.run(pageFileUrl()));

        assertEquals(reopened.guards().getProtectingSignals(station), Arrays.asList(north, south),
            "the second signal did not survive the file");

        // and the singular call, which older code uses, still answers
        assertEquals(reopened.guards().getProtectingSignal(station), north);
    }

    /**
     * A setup written before 3.0.0 holds one signal as a bare string, and still reads: it is read as a list of one, and
     * the file gains an array only when a second signal is paired and saved.
     */
    @Test
    public void testASetupFromBeforeThisFeatureStillReads() throws Exception
    {
        // Keyed by page ID, as the file has always stored a square
        aSetupThatSays("{\"stations\": [\"1:1,1\"], \"stationSignals\": {\"1:1,1\": \"1:2,1\"}}");

        openedPageOnDisk();

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 1);

        assertEquals(session.guards().getProtectingSignals(station), Arrays.asList(signal),
            "a pairing written as a bare string was not read at all, which would silently unprotect "
            + "every platform on an existing railway");
    }

    /**
     * A guard signal on an excluded page still guards its station, by address, and is not reported gone (FR-326): only
     * addresses matter, so the run still throws it whichever pages are in the build.
     *
     * MUTATION: have `signalNames` leave out a guard none of whose squares is in the build.
     */
    @Test
    public void testASignalOnAnExcludedPageStillGuardsByAddress() throws Exception
    {
        LayoutDiagram elsewhere = new LayoutDiagram("second", 6, 4, null, null);

        // A real signal: the check asks whether the tile resolves to an accessory, so a feedback tile would prove
        // nothing.
        elsewhere.addComponent(componentType.SIGNAL, 1, 1, 0, 0, 31, 0, accessoryDecoderType.MM2, null);
        Diagrams.feedback(elsewhere, 2, 1, 10, 21);

        // Wired, as parsing a real layout does: without an accessory the signal reports gone on any page, and the
        // precondition below would pass for the wrong reason.
        wire(elsewhere, 1, 1, 31);

        elsewhere.setPageId("2");

        session.open(Arrays.asList(SetupPages.run(pageFileUrl()), elsewhere));

        TileKey station = onMain(1, 1);
        TileKey signal = onSecond(1, 1);

        session.stations().setStation(station, true);
        session.guards().setProtectingSignal(station, signal);
        session.rebuild();

        assertFalse(hasFinding(AutonomyChecks.SIGNAL_GONE),
            "precondition: with both pages in play this pairing resolves, so a warning here would be "
            + "about something else");

        // The page the signal is on goes out of service; the station is still in play.
        session.setPageExcluded("second", true);
        session.rebuild();

        assertEquals(session.guards().protectingSignalNames().get(station), Arrays.asList("Signal 31"),
            "the guard on a switched-off page is no longer commanded by its address");
        assertFalse(hasFinding(AutonomyChecks.SIGNAL_GONE),
            "a guard still commanded by its address is reported gone");
    }

    /**
     * One signal is still written as a bare string, so an older TrainControl reading the layout finds what it expects.
     */
    @Test
    public void testOneSignalIsStillWrittenAsAString() throws Exception
    {
        openedPageOnDisk();

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignal(station, onMain(2, 1));

        session.save();

        JSONObject written = DiskState.json(setupFile());

        Object one = written.getJSONObject("stationSignals").get("1:1,1");

        assertTrue(one instanceof String,
            "one signal was written as " + one.getClass().getSimpleName()
            + ", which the version before this one cannot read");

        // and two are written as an array
        session.guards().setProtectingSignals(station,
            Arrays.asList(onMain(2, 1), onMain(3, 1)));

        session.save();

        JSONObject again = DiskState.json(setupFile());

        assertTrue(again.getJSONObject("stationSignals").get("1:1,1") instanceof JSONArray,
            "two signals were not written as a list");
    }

    /** Every signal guarding a station reaches the built configuration: the join that would quietly drop the second. */
    @Test
    public void testEverySignalReachesTheBuiltConfiguration() throws Exception
    {
        session.open(Arrays.asList(pageWithTwoSignals()));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignals(station,
            Arrays.asList(onMain(2, 1), onMain(3, 1)));

        assertEquals(session.guards().protectingSignalNames().get(station).size(), 2,
            "one of the two signals was lost on the way to the accessory names");

        boolean seen = false;

        for (JSONObject point : pointsOf(loadedFrom(session)))
        {
            if (!point.has("protectingSignal")) continue;

            seen = true;

            assertTrue(point.get("protectingSignal") instanceof JSONArray,
                "the built configuration carries one signal where two were paired, so the platform "
                + "runs unprotected on one of its approaches");

            assertEquals(point.getJSONArray("protectingSignal").length(), 2);
        }

        assertTrue(seen, "nothing in the built configuration mentions a protecting signal at all");
    }

    /**
     * A station's entry guard survives a save, is kept apart from its protecting signals, and is not read while the
     * square is not a station (FR-096, kept for when it is one again).
     */
    @Test
    public void testAnEntryGuardIsKeptApartAndForgottenWithTheStation() throws Exception
    {
        openedPageOnDisk();

        TileKey station = stationAt(1, 1);
        TileKey north = onMain(2, 1);
        TileKey south = onMain(3, 1);

        session.guards().setEntrySignals(station, Arrays.asList(north, south));

        session.save();

        AutonomySession reopened = reopenedOn(SetupPages.run(pageFileUrl()));

        assertEquals(reopened.guards().getEntrySignals(station), Arrays.asList(north, south), "the entry guard did not survive the file");

        assertTrue(reopened.guards().getProtectingSignals(station).isEmpty(),
            "the entry guard came back as protecting signals - two lists thrown at different moments");

        reopened.stations().setStation(station, false);

        assertTrue(reopened.guards().getEntrySignals(station).isEmpty(), "a plain point kept an entry guard");
    }

    /** Every entry-guard signal reaches the built configuration, under its own key (FR-096). */
    @Test
    public void testEveryEntryGuardSignalReachesTheBuiltConfiguration() throws Exception
    {
        session.open(Arrays.asList(pageWithTwoSignals()));

        TileKey station = stationAt(1, 1);

        session.guards().setEntrySignals(station, Arrays.asList(onMain(2, 1), onMain(3, 1)));

        assertEquals(session.guards().entrySignalNames().get(station).size(), 2,
            "one of the two entry-guard signals was lost on the way to the accessory names");

        boolean seen = false;

        for (JSONObject point : pointsOf(loadedFrom(session)))
        {
            assertFalse(point.has("protectingSignal"), "the entry guard was emitted as a protecting signal");

            if (!point.has("entrySignal")) continue;

            seen = true;

            assertEquals(point.getJSONArray("entrySignal").length(), 2, "the built configuration lost an entry-guard signal");
        }

        assertTrue(seen, "nothing in the built configuration carries an entry guard");
    }

    /**
     * A station's entry guard is never its exit guard, whichever is set first: one signal on both lists is thrown red
     * on arrival and then set by the platform's occupancy.
     *
     * MUTATION: let the setters take a signal the other list holds, and this fails.
     */
    @Test
    public void testAStationsEntryGuardIsNeverItsExitGuard() throws Exception
    {
        session.open(Arrays.asList(pageWithTwoSignals()));

        TileKey station = stationAt(1, 1);
        TileKey first = onMain(2, 1);
        TileKey second = onMain(3, 1);

        session.guards().setProtectingSignals(station, Arrays.asList(first));
        session.guards().setEntrySignals(station, Arrays.asList(first, second));

        assertEquals(session.guards().getEntrySignals(station), Arrays.asList(second), "the station's exit guard was paired as"
            + " its entry guard too (AUT-C2)");

        session.guards().setProtectingSignals(station, Arrays.asList(first, second));

        assertEquals(session.guards().getProtectingSignals(station), Arrays.asList(first), "the station's entry guard was paired"
            + " as its exit guard too (AUT-C2)");
    }

    /**
     * A file that carries one signal on both lists anyway is warned about (loading does not go through the setters).
     *
     * MUTATION: drop the check, and this fails.
     */
    @Test
    public void testAGuardOnBothListsIsWarnedAbout() throws Exception
    {
        session.open(Arrays.asList(pageWithTwoSignals()));

        TileKey station = stationAt(1, 1);
        TileKey signal = onMain(2, 1);

        session.guards().setProtectingSignals(station, Arrays.asList(signal));

        // As a loaded file has it, past the setter.
        @SuppressWarnings("unchecked")
        Map<TileKey, List<Object>> entrySignals =
            (Map<TileKey, List<Object>>) Reflect.get(AutonomyCompanionStore.class, session.getStore(), "entrySignals");

        entrySignals.put(station, new ArrayList<>(session.guards().getGuards(station, false)));

        List<AutonomyChecks.Finding> warnings = findingsOf("autosetup.ui.checkGuardIsBoth");

        for (AutonomyChecks.Finding finding : warnings)
        {
            assertEquals(finding.getSeverity(), AutonomyChecks.Severity.WARNING,
                "a signal guarding both ways into and out of one station is not a warning");
        }

        assertFalse(warnings.isEmpty(), "a setup with one signal as a station's entry guard and its exit guard"
            + " is not warned about (AUT-C2)");
    }

    /**
     * A guard no way into its station passes is noticed, and one on the approach is not.
     *
     * MUTATION: call every guard on the way in, and the first half fails; call none, and the second does.
     */
    @Test
    public void testAGuardOffTheWayInIsNoticed() throws Exception
    {
        openTheGuardedLine(pageWithAGuardOffTheLine());

        TileKey station = onMain(1, 1);

        int errorsBefore = session.checks().errorCount();
        boolean brokenBefore = session.checks().hasErrors();

        session.guards().setEntrySignals(station, Arrays.asList(onMain(2, 3)));

        assertTrue(hasFinding(OFF_THE_WAY_IN), "an entry guard on track no train reaching the station runs over"
            + " is not noticed (AUT-C2)");

        // and the signal's square, which a click on the notice outlines (MT-505)
        assertEquals(squaresTheGuardNoticeNames(), Arrays.asList(onMain(2, 3)), "the notice does not"
            + " carry the square of the signal it is about, so a click on it can show only the station (MT-505)");

        // A notice, not an error (MT-505): the setup still saves and runs.
        for (AutonomyChecks.Finding finding : findingsOf(OFF_THE_WAY_IN))
        {
            assertEquals(finding.getSeverity(), AutonomyChecks.Severity.NOTICE, "a guard"
                + " off the way in is graded " + finding.getSeverity() + ", not a notice (MT-505)");
        }

        assertEquals(session.checks().errorCount(), errorsBefore, "an entry guard off the way in added an error, so the setup no"
            + " longer runs (MT-505)");

        assertEquals(session.checks().hasErrors(), brokenBefore, "an entry guard off the way in stops the setup running (MT-505)");

        session.guards().setEntrySignals(station, Arrays.asList(onMain(2, 1)));

        assertFalse(hasFinding(OFF_THE_WAY_IN), "an entry guard on the station's own approach is noticed as"
            + " off the way in");

        session.guards().setEntrySignals(station, null);
        session.guards().setProtectingSignals(station, Arrays.asList(onMain(2, 3)));

        assertTrue(noticesAnExitGuardOffTheWay(), "an exit guard on track no train reaching or leaving the station"
            + " runs over is not noticed (AUT-C2, RSA41-C2)");
    }

    /**
     * An exit guard on its station's way in - a home signal - is named for the entry guard.  As an entry guard the
     * same signal is right, and gets nothing.
     *
     * MUTATION: let a route into the station count as the way out, and this fails.
     */
    @Test
    public void testAnExitGuardOnTheWayInIsNamedForTheEntryGuard() throws Exception
    {
        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 1);

        // One way, from the far station to this one: the signal is on its way in and on no way out
        oneWay(onMain(4, 1), station, pageWithAGuardOffTheLine());

        session.guards().setProtectingSignals(station, Arrays.asList(signal));

        assertTrue(hasFinding("autosetup.ui.checkExitGuardOnTheWayIn"), "an exit guard on the station's way in is"
            + " not named for the entry guard, where the arriving route turns it green (RSA42-C1)");

        session.guards().setProtectingSignals(station, null);
        session.guards().setEntrySignals(station, Arrays.asList(signal));

        assertFalse(hasFinding(OFF_THE_WAY_IN), "an entry guard on the way in - where it belongs - is noticed");
    }

    /**
     * A station taking arrivals from both sides has an exit guard at each end, which arrivals from the other end pass:
     * neither is named for the entry guard (twoside).
     *
     * MUTATION: raise the notice whatever sides the station takes arrivals from, and this fails.
     */
    @Test
    public void testATwoSidedStationsExitGuardsAreNotNamedForTheEntryGuard() throws Exception
    {
        // The guarded line, its far station now in the middle with a signal and a station beyond it
        TileKey station = aTwoSidedStation();
        session.guards().setProtectingSignals(station, Arrays.asList(onMain(3, 1), onMain(5, 1)));

        assertEquals(session.stations().arrivalSides(station).size(), 2, "precondition: the station takes arrivals from both sides");

        assertFalse(hasFinding("autosetup.ui.checkExitGuardOnTheWayIn"), "a station taking arrivals from both"
            + " sides, a signal at each end its exit guard, is told the signal an arrival passes belongs to the entry guard");
    }

    /** The guarded line's far station made a middle one, with a signal and a station beyond it: this station takes arrivals from both sides. */
    private TileKey aTwoSidedStation() throws IOException
    {
        LayoutDiagram page = pageWithTwoSignals();

        Diagrams.put(page, componentType.SIGNAL, 5, 1, 0, 23, 0);
        Diagrams.feedback(page, 6, 1, 7, 13);
        wire(page, 5, 1, 23);

        TileKey station = onMain(4, 1);

        openTheGuardedLine(page);
        session.stations().setStation(onMain(6, 1), true);
        session.stations().setPointFlag(onMain(6, 1), AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        return station;
    }

    /**
     * A station taking arrivals from both sides but sending trains to one side only, its exit guard on the side only
     * arrivals use: a way in commands it, so it is named for the entry guard, and "no route passes it" is untrue.
     *
     * MUTATION: let a two-sided station's guard fall through the way-in test whatever commands it, and this fails.
     */
    @Test
    public void testATwoSidedStationsExitGuardOnTheArrivalOnlySideIsNotSaidToHaveNoRoute() throws Exception
    {
        TileKey station = aTwoSidedStation();

        // The left-hand neighbor reaches the station, and nothing leaves toward it
        session.stations().setStation(onMain(1, 1), true);
        assertTrue(session.directions().setOneWayRun(onMain(1, 1), station) > 0, "precondition: the line could not be made one way");
        session.rebuild();
        session.guards().setProtectingSignals(station, Arrays.asList(onMain(2, 1)));

        assertEquals(session.stations().arrivalSides(station).size(), 2, "precondition: the station takes arrivals from both sides");
        assertFalse(hasFinding("autosetup.ui.checkExitGuardOffTheWay"), "a guard only an arriving route commands is"
            + " said to have no route passing it");
        assertTrue(hasFinding("autosetup.ui.checkExitGuardOnTheWayIn"), "the guard is not named for the entry guard");
    }

    /**
     * An exit guard on its station's way out is not noticed; an entry guard there still is.
     *
     * An exit guard is noticed only where no way into or out of its station passes it; an entry guard, which turns red
     * behind an arriving train, still where no way in does.
     *
     * MUTATION: ask an exit guard of the ways in only, and the first half fails; count a way out for an entry guard
     * too, and the second does.
     */
    @Test
    public void testAnExitGuardOnTheWayOutIsNotNoticed() throws Exception
    {
        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 1);

        // One way, from the station to the far one: the signal is on its way out and on no way in
        oneWay(station, onMain(4, 1), pageWithAGuardOffTheLine());

        session.guards().setProtectingSignals(station, Arrays.asList(signal));

        assertFalse(hasFinding(OFF_THE_WAY_IN) || noticesAnExitGuardOffTheWay(), "an exit guard on the"
            + " station's way out - its exit signal - is noticed as misplaced (RSA41-C3)");

        session.guards().setProtectingSignals(station, null);
        session.guards().setEntrySignals(station, Arrays.asList(signal));

        assertTrue(hasFinding(OFF_THE_WAY_IN), "an entry guard on the way out alone, which no train arriving"
            + " passes, is no longer noticed");
    }

    /** These pages opened, with stations at both squares and the line between them one way. */
    private void oneWay(TileKey from, TileKey to, LayoutDiagram... pages) throws IOException
    {
        session.open(Arrays.asList(pages));
        session.stations().setStation(from, true);
        session.stations().setStation(to, true);

        assertTrue(session.directions().setOneWayRun(from, to) > 0, "precondition: the line could not be made one way");

        session.rebuild();
    }

    /** The guarded line and these pages opened, the station's entry guard the signal on the other line at 2,3. */
    private void aStationGuardedOffItsLine(LayoutDiagram... others) throws IOException
    {
        List<LayoutDiagram> pages = new ArrayList<>(Arrays.asList(others));

        pages.add(0, pageWithAGuardOffTheLine());

        openTheGuardedLine(pages.toArray(new LayoutDiagram[0]));

        session.guards().setEntrySignals(onMain(1, 1), Arrays.asList(onMain(2, 3)));
    }

    /**
     * Clicking a guard notice outlines the signal as well as the station (MT-505).
     *
     * MUTATION: outline only the finding's own square, and this fails.
     */
    @Test
    public void testClickingAGuardNoticeOutlinesItsSignal() throws Exception
    {
        aStationGuardedOffItsLine();

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 3);

        AutonomyEditorPanel panel = anEditorOn("main");

        clickTheGuardNotice(panel);

        assertTrue(panel.isOutlined(signal), "a click on the guard notice did not outline the signal it"
            + " is about (MT-505)");

        assertTrue(panel.isOutlined(station), "a click on the guard notice no longer outlines the"
            + " station");
    }

    /**
     * A click on a guard notice outlines its squares without making them the bulk selection, so a length set
     * afterwards on another square goes to that square.
     *
     * MUTATION: outline the notice's squares by selecting them, and this fails.
     */
    @Test
    public void testAGuardNoticeClickedSelectsNothing() throws Exception
    {
        aStationGuardedOffItsLine();

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 3);
        TileKey elsewhere = onMain(4, 1);

        AutonomyEditorPanel panel = anEditorOn("main");

        clickTheGuardNotice(panel);

        assertTrue(panel.getSelection().isEmpty(), "a click on the guard notice made its squares the bulk selection,"
            + " which the next length is written to (RLV9-C3): " + panel.getSelection());

        int stationWas = session.getStore().getTileLength(station);
        int signalWas = session.getStore().getTileLength(signal);

        Components.run(() -> panel.applyLengthAnswer(elsewhere, 9));

        assertEquals(session.getStore().getTileLength(elsewhere), 9, "a length set on " + elsewhere + " after a click on"
            + " the guard notice was not written there (RLV9-C3)");

        assertEquals(session.getStore().getTileLength(station), stationWas, "a length set on " + elsewhere + " after a"
            + " click on the guard notice was written to its station (RLV9-C3)");

        assertEquals(session.getStore().getTileLength(signal), signalWas, "a length set on " + elsewhere + " after a"
            + " click on the guard notice was written to its signal (RLV9-C3)");
    }

    /**
     * A clicked notice's outline goes with the next click on the diagram; left standing it reads as a selection
     * nothing is in.
     *
     * MUTATION: leave the outline after a click on the diagram, and this fails.
     */
    @Test
    public void testAClickOnTheDiagramTakesANoticesOutlineAway() throws Exception
    {
        aStationGuardedOffItsLine();

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 3);

        AutonomyEditorPanel panel = anEditorOn("main");

        clickTheGuardNotice(panel);

        assertTrue(panel.isOutlined(signal), "precondition: the notice's signal is not outlined");

        // An empty square, which a click changes nothing on
        Components.run(() -> panel.tileClicked(onMain(6, 2), null, false));

        assertFalse(panel.isOutlined(signal) || panel.isOutlined(station), "a click on the diagram left the guard"
            + " notice's squares outlined (RLV10-C5)");
    }

    /**
     * A guard notice about a station on another page takes its signal with it to that page (the jump handed on only
     * the station).  Read by reflection, as the claim came first.
     *
     * MUTATION: jump with the station only, and this fails.
     */
    @Test
    public void testAGuardNoticeOnAnotherPageTakesItsSignalWithIt() throws Exception
    {
        aStationGuardedOffItsLine(aSecondPage());

        TileKey station = onMain(1, 1);
        TileKey signal = onMain(2, 3);

        AutonomyEditorPanel panel = anEditorOn("far");

        final List<Object> handed = new ArrayList<>();

        panel.setOnJumpToNotice((at, related) ->
        {
            handed.add(at);
            handed.addAll(related);
        });

        clickTheGuardNotice(panel);

        assertTrue(handed.contains(station), "a click on a guard notice about another page did not go to its station: "
            + handed);

        assertTrue(handed.contains(signal), "a click on a guard notice about another page did not take its signal with"
            + " it (RLV9-C5): " + handed);
    }

    /**
     * Every finding with a square is shown the strong way when clicked - flashed and outlined - not only one that names
     * squares beside its own (OB-352).
     *
     * MUTATION: outline only a finding that names other squares, and this fails.
     */
    @Test
    public void testAFindingAtTheEndOfALineIsOutlinedWhenClicked() throws Exception
    {
        threeStationsInARow("OB-352");

        TileKey alpha = onMain(1, 1);

        session.rebuild();

        AutonomyEditorPanel panel = anEditorOn("main");

        final List<TileKey> revealed = new ArrayList<>();

        panel.setOnReveal(revealed::add);

        clickTheFinding(panel, "is at the end of a line", alpha);

        assertTrue(panel.isOutlined(alpha), "a click on \"is at the end of a line\" did not outline its square, as a click"
            + " on \"is shown more than once\" outlines its squares (OB-352)");

        assertEquals(revealed, Arrays.asList(alpha), "a click on \"is at the end of a line\" no longer flashes its square");

        assertTrue(panel.getSelection().isEmpty(), "a click on a finding made its square the bulk selection (RLV9-C3): "
            + panel.getSelection());
    }

    /**
     * A finding about another page that names nothing beside its own square goes there by the same door as one that
     * does, so the editor opened there outlines it too (OB-352).
     *
     * MUTATION: send it through the plain page jump, and this fails.
     */
    @Test
    public void testAFindingOnAnotherPageIsOutlinedThere() throws Exception
    {
        threeStationsInARow("OB-352 far");

        TileKey alpha = onMain(1, 1);

        session.rebuild();

        AutonomyEditorPanel panel = anEditorOn("far");

        final List<Object> outlined = new ArrayList<>();
        final List<Object> plain = new ArrayList<>();

        panel.setOnJumpToNotice((at, related) -> outlined.add(at));
        panel.setOnJumpToPage(plain::add);

        clickTheFinding(panel, "is at the end of a line", alpha);

        assertEquals(outlined, Arrays.asList(alpha), "a click on \"is at the end of a line\" about another page did not go"
            + " there to be outlined (OB-352); the plain page jump had " + plain);
    }

    /** Selects the notice that says this about this square in the editor's list, as a click on it does. */
    private static void clickTheFinding(AutonomyEditorPanel panel, String says, TileKey at) throws Exception
    {
        List<String> notices = AutonomyPanel.findings(panel);
        List<TileKey> tiles = AutonomyPanel.part(panel, "findingTiles");

        int row = 0;

        while (row < notices.size() && !(notices.get(row).contains(says) && at.equals(tiles.get(row)))) row++;

        assertTrue(row < notices.size(), "precondition: the editor's list has no \"" + says + "\" about " + at);

        clickTheNotice(panel, row);
    }

    /**
     * A guard's square deleted, by the track editor (exit) or found gone at a save (entry), keeps the guard by its
     * address (FR-326): the run still throws it, the file keeps it, nothing reports it dropped, and the check says it
     * is not on the diagram as information, never as a warning.
     *
     * MUTATION: `clearGoneSquares` dropping the guard instead of clearing its square.
     */
    @Test
    public void testAGuardWhoseSquareIsDeletedIsKeptByAddress() throws Exception
    {
        TileKey station = bothGuarded();

        session.forgetTiles(Arrays.asList(onMain(2, 1)));
        session.save();

        AutonomySession reopened = reopenedOn(pageWithoutSignals());

        AutonomyCompanionStore.Reconciliation report = reopened.save();

        assertTrue(report.getDroppedTileProperties().isEmpty(),
            "a guard kept by its address was reported as dropped: " + report.getDroppedTileProperties());

        AutonomySession third = reopenedOn(pageWithoutSignals());

        assertEquals(third.guards().protectingSignalNames().get(station), Arrays.asList("Signal 21"),
            "the exit guard whose square was deleted is gone from the run, or did not survive the file");
        assertEquals(third.guards().entrySignalNames().get(station), Arrays.asList("Signal 22"),
            "the entry guard whose square was deleted is gone from the run, or did not survive the file");

        String built = third.buildConfiguration();

        assertTrue(built.contains("\"Signal 21\"") && built.contains("\"Signal 22\""),
            "the built configuration the run reads does not name both guards: " + built);

        session = third;

        assertFalse(hasFinding(AutonomyChecks.SIGNAL_GONE),
            "a guard kept by its address is warned about as gone");
        assertEquals(findingsAbout("autosetup.ui.checkGuardNotOnTheDiagram", station), 1,
            "nothing says the station's guards are not on the diagram");
    }

    /**
     * A signal drawn later on a guard's deleted square does not become the guard (FR-326): the guard keeps its own
     * address, and the new signal's square is not shown as the guard's.
     *
     * MUTATION: `GuardMapKept.forget` leaving the square on the guard.
     */
    @Test
    public void testASignalDrawnOnADeletedGuardsSquareIsNotTheGuard() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();

        session.open(Arrays.asList(page));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignal(station, onMain(2, 1));
        session.forgetTiles(Arrays.asList(onMain(2, 1)));

        Diagrams.put(page, componentType.SIGNAL, 2, 1, 0, 50, 0);
        wire(page, 2, 1, 50);
        session.rebuild();

        assertEquals(session.guards().protectingSignalNames().get(station), Arrays.asList("Signal 21"),
            "the guard did not keep its own address once a new signal was drawn on its old square");
        assertFalse(session.guards().getProtectingSignals(station).contains(onMain(2, 1)),
            "the new signal's square is shown as the guard's");
    }

    /**
     * One address on two squares and on a second page: every square is the guard's, and the run names it once
     * (FR-326).
     *
     * MUTATION: `SetupGuards.squaresOf` returning only the square the guard was picked on.
     */
    @Test
    public void testOneAddressOnSeveralSquaresIsShownEverywhereAndThrownOnce() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();

        Diagrams.put(page, componentType.SIGNAL, 3, 1, 0, 21, 0);
        wire(page, 3, 1, 21);

        session.open(Arrays.asList(page, farWith(21)));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignals(station, Arrays.asList(onMain(2, 1), onMain(3, 1)));

        assertEquals(session.guards().squaresOfAll(session.guards().getGuards(station, false)),
            Arrays.asList(onMain(2, 1), onMain(3, 1), new TileKey("far", 2, 1)),
            "not every square carrying the guard's address is shown as the guard");
        assertEquals(session.guards().protectingSignalNames().get(station), Arrays.asList("Signal 21"),
            "one address on several squares is sent more than once");
    }

    /**
     * MM2 88 and DCC 88 both on the diagram: a guard picked on the DCC one stays DCC through the file and in the run,
     * also once its square is gone (FR-326).
     *
     * MUTATION: `GuardMapKept.write` leaving the protocol out.
     */
    @Test
    public void testADccGuardStaysDcc() throws Exception
    {
        LayoutDiagram page = SetupPages.run(pageFileUrl());

        page.addComponent(componentType.SIGNAL, 2, 1, 0, 0, 88, 0, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.SIGNAL, 3, 1, 0, 0, 88, 0, accessoryDecoderType.DCC, null);
        wire(page, 2, 1, 88);
        page.getComponent(3, 1).setAccessory(new MarklinAccessory(null, 88,
            accessoryType.SIGNAL, accessoryDecoderType.DCC, "Signal 88 DCC", false, 0));

        session.open(Arrays.asList(page));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignal(station, onMain(3, 1));
        session.save();

        AutonomySession reopened = reopenedOn(pageWithoutSignals());
        reopened.save();

        assertEquals(reopened.guards().protectingSignalNames().get(station), Arrays.asList("Signal 88 DCC"),
            "the DCC guard is not DCC after the file, with its square gone");
    }

    /**
     * An old setup, squares only, loads with every guard's address filled in from its square, and the next save writes
     * it (FR-326).
     *
     * MUTATION: `setSignalLookup` not filling in guards that have no address.
     */
    @Test
    public void testAnOldSetupGainsItsGuardsAddresses() throws Exception
    {
        aSetupThatSays("{\"stations\": [\"1:1,1\"], \"stationSignals\": {\"1:1,1\": \"1:2,1\"}}");

        session.open(Arrays.asList(pageWithTwoSignals()));
        session.save();

        JSONObject written = DiskState.json(setupFile());
        String shared = written.has("shared") ? written.get("shared").toString() : written.toString();

        assertTrue(shared.contains("\"stationSignalAddresses\"") && shared.contains("\"address\":21"),
            "the old setup's guard was not given its address: " + shared);
        assertTrue(shared.contains("\"stationSignals\":{\"1:1,1\":\"1:2,1\"}"),
            "the square list older builds read changed shape: " + shared);
    }

    /**
     * A square list an older build changed no longer matches the squares recorded with the addresses: the older build's
     * list is taken, its addresses read from the diagram (FR-326).
     *
     * MUTATION: `GuardMapKept.read` taking the recorded guards whatever the square list says, or leaving out the
     * guards on no square.
     */
    @Test
    public void testAnOlderBuildsChangedGuardsAreTaken() throws Exception
    {
        aSetupThatSays("{\"stations\": [\"1:1,1\"], \"stationSignals\": {\"1:1,1\": \"1:3,1\"}, \"stationSignalAddresses\": "
            + "{\"1:1,1\": [{\"address\": 21, \"protocol\": \"MM2\", \"square\": \"1:2,1\"}, {\"address\": 99}]}}");

        session.open(Arrays.asList(pageWithTwoSignals()));

        assertEquals(session.guards().protectingSignalNames().get(onMain(1, 1)), Arrays.asList("Signal 22", "Signal 99"),
            "the guard an older build changed was not taken, or the guard on no square, which it cannot see, was lost");
    }

    /**
     * A square an older build gave another address and protocol gives its guard both at load (D382), as an edit here does.
     *
     * MUTATION: `setSignalLookup` reading only the guards with no address.
     */
    @Test
    public void testASquareAnOlderBuildReaddressedGivesItsGuardTheNewAddress() throws Exception
    {
        aSetupThatSays("{\"stations\": [\"1:1,1\"], \"stationSignals\": {\"1:1,1\": \"1:2,1\"}, \"stationSignalAddresses\": "
            + "{\"1:1,1\": [{\"address\": 77, \"protocol\": \"DCC\", \"square\": \"1:2,1\"}]}}");

        session.open(Arrays.asList(pageWithTwoSignals()));

        assertEquals(session.guards().protectingSignalNames().get(onMain(1, 1)), Arrays.asList("Signal 21"),
            "the guard kept the address or protocol its square no longer carries");
    }

    /**
     * A guard signal's address and protocol edited: the guard follows (FR-326), through the session's
     * `signalReaddressed`.  The track editor's own call is `ui.testTheTrackEditorByHand.testAGuardFollowsItsAddressEdit`.
     *
     * MUTATION: `readdressSignal` leaving the guard as it was.
     */
    @Test
    public void testAGuardFollowsItsSignalsNewAddress() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();

        session.open(Arrays.asList(page));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignal(station, onMain(2, 1));

        page.getComponent(2, 1).setLogicalAddress(77, accessoryDecoderType.DCC, false);
        page.getComponent(2, 1).setProtocol(accessoryDecoderType.DCC);
        session.guards().signalReaddressed(onMain(2, 1), 77, accessoryDecoderType.DCC);

        assertEquals(session.guards().protectingSignalNames().get(station), Arrays.asList("Signal 77 DCC"),
            "the guard did not follow its signal's new address");
    }

    /**
     * A guard notice names the square the guard was picked on, though another page carries its address first (FR-326).
     *
     * MUTATION: `onTheBuild` taking the first square carrying the address.
     */
    @Test
    public void testAGuardNoticeNamesTheSquareItWasPickedOn() throws Exception
    {
        openTheGuardedLine(farWith(23), pageWithAGuardOffTheLine());

        session.guards().setEntrySignals(onMain(1, 1), Arrays.asList(onMain(2, 3)));

        assertEquals(squaresTheGuardNoticeNames(), Arrays.asList(onMain(2, 3)),
            "the guard notice names another square carrying the address, not the one picked");
    }

    /**
     * An exit guard picked on another page, whose address is also on its station's own track, is not noticed: by
     * address it is on its own track (FR-326, "either it's on the path or it isn't").
     *
     * MUTATION: `onItsOwnTrack` asking only the square the notice names.
     */
    @Test
    public void testAnExitGuardWhoseAddressIsOnItsOwnTrackIsNotNoticed() throws Exception
    {
        TileKey station = onMain(1, 1);
        TileKey far = onMain(4, 1);

        // One way in, from a station 2,1 is the exit guard of: no route commands 2,1 for this station
        oneWay(far, station, pageWithAGuardOffTheLine(), farWith(21));
        session.guards().setProtectingSignals(far, Arrays.asList(onMain(2, 1)));
        session.guards().setProtectingSignals(station, Arrays.asList(onMain(2, 1)));

        assertFalse(noticesAnExitGuardOffTheWay(), "precondition: an exit guard on its station's own track is"
            + " noticed");

        session.guards().setProtectingSignals(station, Arrays.asList(new TileKey("far", 2, 1)));

        assertFalse(noticesAnExitGuardOffTheWay(), "an exit guard whose address is on its station's own track is"
            + " noticed, because it was picked on another page");
    }

    /** Deleting a station still drops its guards (FR-326): kept by address, but only while the station is. */
    @Test
    public void testDeletingAStationDropsItsGuards() throws Exception
    {
        TileKey station = bothGuarded();

        session.forgetTiles(Arrays.asList(station, onMain(2, 1), onMain(3, 1)));
        session.stations().setStation(station, true);

        assertNull(session.guards().protectingSignalNames().get(station), "a deleted station kept its exit guard");
        assertNull(session.guards().entrySignalNames().get(station), "a deleted station kept its entry guard");
    }

    /** The station at 1,1 of `pageWithTwoSignals`, opened, with 2,1 its exit guard and 3,1 its entry guard. */
    private TileKey bothGuarded() throws Exception
    {
        session.open(Arrays.asList(pageWithTwoSignals()));

        TileKey station = stationAt(1, 1);

        session.guards().setProtectingSignal(station, onMain(2, 1));
        session.guards().setEntrySignals(station, Arrays.asList(onMain(3, 1)));

        return station;
    }

    /** Writes a setup file with this in it, as an older version left it. */
    private void aSetupThatSays(String json) throws IOException
    {
        File folder = setupFile().getParentFile();

        assertTrue(folder.mkdirs() || folder.isDirectory(), "could not create " + folder);

        Files.write(setupFile().toPath(), json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * `pageWithTwoSignals` with both signals deleted, and a sensor west of the station so it is still on track: the
     * reduction leaves out a sensor nothing connects to, and with it the guards the built configuration would carry.
     */
    private LayoutDiagram pageWithoutSignals() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, pageFileUrl(), null);

        Diagrams.feedback(page, 0, 1, 7, 13);
        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.feedback(page, 4, 1, 6, 12);
        page.setPageId("1");

        return page;
    }

    /** A second page, "far", with one sensor on it. */
    private LayoutDiagram aSecondPage() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("far", 4, 2, urlOf(anEmptyPageFile("far")), null);

        Diagrams.feedback(page, 1, 1, 9, 15);

        page.setPageId("2");

        return page;
    }

    /** `aSecondPage` with a signal of this address at 2,1. */
    private LayoutDiagram farWith(int address) throws IOException
    {
        LayoutDiagram far = aSecondPage();

        Diagrams.put(far, componentType.SIGNAL, 2, 1, 0, address, 0);
        wire(far, 2, 1, address);

        return far;
    }

    /** The squares the notice about an entry guard off the way in carries, or null without one. */
    private List<TileKey> squaresTheGuardNoticeNames()
    {
        AutonomyChecks.Finding notice = findingFor(OFF_THE_WAY_IN);

        return notice == null ? null : new ArrayList<>(notice.getRelated());
    }

    /** Whether the check gives any of the exit guard's three notices. */
    private boolean noticesAnExitGuardOffTheWay()
    {
        return hasFinding("autosetup.ui.checkExitGuardOffTheWay") || hasFinding("autosetup.ui.checkExitGuardCrossed")
            || hasFinding("autosetup.ui.checkExitGuardOnTheWayIn");
    }

    /**
     * An exported setup with a guard on no square (by its address alone) imports into a layout that knows its page
     * numbers, and the guard comes with it by address (FR-326).
     *
     * MUTATION: in `SetupBundles.squareIntoMine`, drop the null check and the import throws.
     */
    @Test
    public void testAnExportWithAGuardOnNoSquareImports() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();
        session.open(Arrays.asList(page));

        JSONObject bundle = exportedWithAGuard(page, false, source -> source.guards().typedGuard(99, null));
        assertTrue(bundle.toString().contains("\"address\":99"), "precondition: the export lacks the guard: " + bundle);

        session.imports().importBundle("Adam 1", bundle);

        assertEquals(session.guards().protectingSignalNames().get(onMain(1, 1)), Arrays.asList("Signal 99"),
            "the imported guard on no square is not there");
    }

    /**
     * An import fills only gaps: a station guarded here by an address on no square keeps exactly its guards, and does
     * not gain the file's guard on a square beside them (FR-326).
     *
     * MUTATION: in `SetupBundles.mergeBundle`, drop the `guardedHere` test and the file's square is added.
     */
    @Test
    public void testAnImportKeepsAStationsGuardsAsTheyWere() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();
        session.open(Arrays.asList(page));
        TileKey station = ashby(session);
        assertNull(session.guards().addGuard(station, false, session.guards().typedGuard(99, null)), "precondition");
        String mineBefore = guardsOf(session, station);
        JSONObject bundle = exportedWithAGuard(page, false, source -> source.guards().guardAt(onMain(2, 1)));

        session.imports().importBundle("Adam 1", bundle);

        String mineAfter = guardsOf(session, station);
        assertEquals(mineAfter, mineBefore, "the import changed a working station's guards; names now "
            + session.guards().protectingSignalNames().get(station) + "; bundle " + bundle);
    }

    /**
     * An import that fills a station's entry guards drops one whose decoder is already its exit guard here, typed on
     * no square: one decoder never guards a station both ways (FR-326).
     *
     * MUTATION: in `SetupBundles.mergeBundle`, skip the `setGuards` loop after `readShared` and the signal is
     * on both lists.
     */
    @Test
    public void testAnImportNeverPutsOneDecoderOnBothLists() throws Exception
    {
        LayoutDiagram page = pageWithTwoSignals();
        session.open(Arrays.asList(page));
        GuardSignal there = session.guards().guardAt(onMain(2, 1));
        assertNotNull(there, "precondition: 2,1 holds a signal");
        TileKey station = ashby(session);
        assertNull(session.guards().addGuard(station, false, Narrowed.at(there, null)), "precondition");

        session.imports().importBundle("Adam 1", exportedWithAGuard(page, true, source -> source.guards().guardAt(onMain(2, 1))));

        assertEquals(session.guards().getGuards(station, false).size(), 1,
            "the exit guard here was not kept: " + guardsOf(session, station));
        assertTrue(session.guards().getGuards(station, true).stream().noneMatch(each -> Narrowed.sameDecoder(there, each)),
            "the import put the exit guard's decoder on the entry list too: " + guardsOf(session, station));
    }

    /** Ashby, the station at 1,1, guarded one way by `guard` in a setup of its own, exported as "Adam 1". */
    private JSONObject exportedWithAGuard(LayoutDiagram page, boolean entry,
        Function<AutonomySession, GuardSignal> guard) throws Exception
    {
        return exportedElsewhere("Adam 1", source ->
        {
            assertNull(source.guards().addGuard(ashby(source), entry, guard.apply(source)), "precondition: the file's guard");
            source.getStore().configurationFiles().createConfiguration("Adam 1", null);
            source.save();
        }, page);
    }

    /** The square at 1,1, made station Ashby. */
    private static TileKey ashby(AutonomySession on)
    {
        TileKey station = onMain(1, 1);
        on.getStore().setStation(station, true);
        on.stations().setPointName(station, "Ashby");
        return station;
    }

    /** A station's exit and entry guards, each as its label and square. */
    private static String guardsOf(AutonomySession session, TileKey station)
    {
        List<String> out = new ArrayList<>();
        for (boolean entry : new boolean[] {false, true})
        {
            for (GuardSignal guard : session.guards().getGuards(station, entry))
            {
                out.add((entry ? "entry " : "exit ") + guard.label() + "@" + guard.square);
            }
        }
        return out.toString();
    }
}
