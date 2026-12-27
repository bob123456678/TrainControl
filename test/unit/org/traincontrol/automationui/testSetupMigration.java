package org.traincontrol.automationui;

import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import static org.testng.Assert.*;

/**
 * `SetupMigration` on its own (FR-343), on a page no file stands behind.  The pages it rewrites and the arrows it
 * brings are claimed in `core.testACaptionStaysWithItsSquare` and `core.testTheArrowsTellTheWholeStory`.
 */
public class testSetupMigration
{
    private static final TileKey STATION = new TileKey("only", 1, 2);

    private static final TileKey LABEL = new TileKey("only", 2, 3);

    /** testSetupDirections' run, its station at 1,2 named Alpha, and an old "Point:Alpha" label put at 2,3. */
    private static AutonomySession aLabelledRun() throws Exception
    {
        AutonomySession session = testSetupDirections.aRunOfThree();

        session.stations().setPointName(STATION, "Alpha");
        session.save();
        session.pages.get(0).addComponent(componentType.TEXT, LABEL.getX(), LABEL.getY(), 0, 0, 0, 0,
            accessoryDecoderType.MM2, AutonomySession.STATION_LABEL_PREFIX + "Alpha");

        return session;
    }

    /**
     * An old label becomes the station's caption; the page cannot be written, so that is a failure, not a count.
     *
     * MUTATION: in `migrateStationLabels`, add the page to `migratedPages` before writing it, and this fails.
     */
    @Test
    public void testAPageThatCannotBeWrittenIsAFailureNotACount() throws Exception
    {
        AutonomySession session = aLabelledRun();
        java.util.List<LayoutDiagram> page = session.pages;

        session.open(page);

        assertEquals(session.captions().getCaptionTarget(LABEL), STATION, "the label did not become a caption");
        assertEquals(session.migration().getMigrationFailures().size(), 1, "" + session.migration().getMigrationFailures());
        assertTrue(session.migration().getMigratedPages().isEmpty(), "" + session.migration().getMigratedPages());
        assertEquals(session.migration().getMigratedCaptions(), 0);
    }

    /**
     * The label is taken off the page, so the next open on the same session finds nothing and says nothing.
     *
     * MUTATION: in `migrateStationLabels`, leave the label on the page, and this fails.
     */
    @Test
    public void testASecondOpenSaysNothingAgain() throws Exception
    {
        AutonomySession session = aLabelledRun();
        java.util.List<LayoutDiagram> page = session.pages;

        session.open(page);
        session.open(page);

        assertEquals(page.get(0).getComponent(LABEL.getX(), LABEL.getY()).getLabel(), "", "the old label is still drawn");
        assertTrue(session.migration().getMigrationFailures().isEmpty(), "" + session.migration().getMigrationFailures());
        assertTrue(session.migration().takeSquaresBroughtToTheirArrows().isEmpty(), "a plain run was brought to arrows");
    }
}
