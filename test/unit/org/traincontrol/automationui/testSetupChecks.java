package org.traincontrol.automationui;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import support.Components;
import static org.testng.Assert.*;

/**
 * `SetupChecks` on its own (FR-343): one page with a station at the end of a short line and a loose square of track.
 * The editor's and the window's doors are in `core.testTheEditorWarnsOfARailwayThatCannotWork` and
 * `regression.testErrorsStopTheSetupRunning`.
 */
public class testSetupChecks
{
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws Exception
    {
        session = aSession();
    }

    /** The page above, with each extra square along its top row. */
    private static AutonomySession aSession(componentType... extras) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("only", 8, 5, null, null);

        // x, y and the sensor's two addresses (0: plain track)
        for (int[] at : new int[][] { { 2, 2, 3, 9 }, { 3, 2, 0, 0 }, { 4, 2, 7, 13 }, { 6, 4, 0, 0 } })
        {
            page.addComponent(at[2] > 0 ? componentType.FEEDBACK : componentType.STRAIGHT, at[0], at[1], 0, 0, at[2],
                at[3], accessoryDecoderType.MM2, null);
        }

        for (int i = 0; i < extras.length; i++)
        {
            page.addComponent(extras[i], 2 * i, 0, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        }

        page.setPageId("2");

        File folder = Files.createTempDirectory("fr343c").toFile();
        folder.deleteOnExit();

        AutonomySession opened = new AutonomySession(folder);
        opened.open(Collections.singletonList(page));
        opened.initialize("Checks");
        opened.stations().setStation(new TileKey("only", 4, 2), true);
        opened.rebuild();

        return opened;
    }

    /**
     * On the event thread the findings are worked out once and kept until something they read changes (OB-459).
     *
     * MUTATION: have `check()` call `checkAfresh()` every time, and this fails.
     */
    @Test
    public void testTheFindingsAreKeptAcrossCalls() throws Exception
    {
        List<AutonomyChecks.Finding> first = Components.onTheEventThread(() -> session.checks().check());
        List<AutonomyChecks.Finding> again = Components.onTheEventThread(() -> session.checks().check());

        assertFalse(first.isEmpty(), "precondition: a station at the end of a line it may not turn on has no finding");
        assertEquals(again.size(), first.size(), "the kept findings are not the findings worked out");

        for (int i = 0; i < first.size(); i++) assertSame(again.get(i), first.get(i), "a finding was worked out again");
    }

    /**
     * Each caller gets its own list: emptying one leaves the kept findings whole.
     *
     * MUTATION: have `check()` return `findingsKept` itself, and this fails.
     */
    @Test
    public void testEachCallerGetsItsOwnList() throws Exception
    {
        int found = Components.onTheEventThread(() ->
        {
            session.checks().check().clear();

            return session.checks().check().size();
        });

        assertTrue(found > 0, "emptying a caller's list emptied the findings the session keeps");
    }

    /**
     * The error count is the ERROR findings, and the setup cannot run while there is one.
     *
     * MUTATION: have `errorCount` count every finding, whatever its severity, and this fails.
     */
    @Test
    public void testTheErrorCountIsTheErrorFindings() throws Exception
    {
        int errors = 0, others = 0;

        for (AutonomyChecks.Finding finding : session.checks().check())
        {
            if (finding.getSeverity() == AutonomyChecks.Severity.ERROR) errors++;
            else others++;
        }

        assertTrue(errors > 0 && others > 0, "precondition: the page has " + errors + " errors and " + others + " others");
        assertEquals(session.checks().errorCount(), errors, "the error count is not the ERROR findings");
        assertTrue(session.checks().hasErrors(), "a setup with an error may run");
    }

    /**
     * Track that reaches no station is told apart from track that does (OB-353).
     *
     * MUTATION: have `reachesNoStation` answer false for every square, and this fails.
     */
    @Test
    public void testLooseTrackReachesNoStation()
    {
        assertTrue(session.checks().reachesNoStation(new TileKey("only", 6, 4)), "the loose square reaches a station");
        assertFalse(session.checks().reachesNoStation(new TileKey("only", 3, 2)), "the line to the station reaches none");
        assertFalse(session.checks().reachesNoStation(null), "no square reaches no station");
    }

    /**
     * The blocking problems are the graph's blocking ones only: scissors refuse the build, a turntable only warns.
     *
     * MUTATION: have `hasBlockingProblems` answer false, or `blockingProblemCount` count the warnings, and this fails.
     */
    @Test
    public void testOnlyTheBlockingProblemsAreCounted() throws Exception
    {
        assertFalse(session.checks().hasBlockingProblems(), "a page with nothing refused has a blocking problem");
        assertEquals(session.checks().blockingProblemCount(), 0, "a page with nothing refused counts a blocking problem");

        AutonomySession refused = aSession(componentType.CUSTOM_SCISSORS, componentType.CUSTOM_SCISSORS,
            componentType.TURNTABLE);
        int blocking = 0, warnings = 0;

        for (TileGraph.Problem problem : refused.getGraph().getProblems())
        {
            if (problem.isBlocking()) blocking++;
            else warnings++;
        }

        assertTrue(blocking > 0 && warnings > 0 && blocking != warnings,
            "precondition: " + blocking + " blocking problems and " + warnings + " warnings");
        assertTrue(refused.checks().hasBlockingProblems(), "scissors do not refuse the build");
        assertEquals(refused.checks().blockingProblemCount(), blocking, "the count is not the blocking problems");
    }

    /**
     * The findings are listed the worst first, those of one severity in the order they were found.
     *
     * MUTATION: reverse the order in `AutonomyChecks.bySeverity`, and this fails.
     */
    @Test
    public void testTheWorstFindingComesFirst()
    {
        List<AutonomyChecks.Finding> findings = new java.util.ArrayList<>();
        AutonomyChecks.Severity[] found = {AutonomyChecks.Severity.NOTICE, AutonomyChecks.Severity.WARNING,
            AutonomyChecks.Severity.ERROR, AutonomyChecks.Severity.WARNING};
        for (int i = 0; i < found.length; i++) findings.add(new AutonomyChecks.Finding(found[i], "key" + i, "", null));

        AutonomyChecks.bySeverity(findings);

        StringBuilder order = new StringBuilder();
        for (AutonomyChecks.Finding each : findings) order.append(each.getMessageKey()).append(' ');
        assertEquals(order.toString(), "key2 key1 key3 key0 ", "the error, the two warnings as found, the notice");
    }
}
