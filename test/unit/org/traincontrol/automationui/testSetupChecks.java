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
        LayoutDiagram page = new LayoutDiagram("only", 8, 5, null, null);

        // x, y and the sensor's two addresses (0: plain track)
        for (int[] at : new int[][] { { 2, 2, 3, 9 }, { 3, 2, 0, 0 }, { 4, 2, 7, 13 }, { 6, 4, 0, 0 } })
        {
            page.addComponent(at[2] > 0 ? componentType.FEEDBACK : componentType.STRAIGHT, at[0], at[1], 0, 0, at[2],
                at[3], accessoryDecoderType.MM2, null);
        }

        page.setPageId("2");

        File folder = Files.createTempDirectory("fr343c").toFile();
        folder.deleteOnExit();

        session = new AutonomySession(folder);
        session.open(Collections.singletonList(page));
        session.initialize("Checks");
        session.setStation(new TileKey("only", 4, 2), true);
        session.rebuild();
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
}
