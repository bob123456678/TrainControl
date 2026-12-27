package org.traincontrol.automationui;

import java.util.Collections;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import static org.testng.Assert.*;

/**
 * `SetupCaptions` on its own (FR-343).  Captions on the diagram, migrated, dragged and covered, are claimed in
 * `core.testACaptionStaysWithItsSquare` and `ui.testStationLabelDrag`.
 */
public class testSetupCaptions
{
    private static final TileKey STATION = new TileKey("only", 1, 2);

    /**
     * A station shows its name once per page: a second caption on the same page moves it there.
     *
     * MUTATION: in `setCaption`, skip `clearCaptions`, and this fails.
     */
    @Test
    public void testAStationIsCaptionedOncePerPage() throws Exception
    {
        AutonomySession session = testSetupDirections.aRunOfThree();
        TileKey first = new TileKey("only", 1, 3);
        TileKey second = new TileKey("only", 2, 3);

        session.captions().setCaption(first, STATION);
        session.captions().setCaption(second, STATION);

        assertEquals(session.captions().captionsFor(STATION), Collections.singleton(second));
        assertNull(session.captions().getCaptionTarget(first), "the first caption still names the station");
    }

    /**
     * A caption is moved with its square and forgotten with it, and the station then lacks one again.
     *
     * MUTATION: make `lacksACaption` ask only whether the square is a station, and this fails.
     */
    @Test
    public void testACaptionMovesAndIsForgotten() throws Exception
    {
        AutonomySession session = testSetupDirections.aRunOfThree();
        TileKey from = new TileKey("only", 1, 3);
        TileKey to = new TileKey("only", 2, 3);

        assertTrue(session.captions().lacksACaption(STATION), "precondition: the station already has a caption");

        session.captions().setCaption(from, STATION);

        assertFalse(session.captions().lacksACaption(STATION), "a captioned station lacks a caption");
        assertTrue(session.captions().moveCaption(from, to), "the caption did not move");
        assertNull(session.captions().getCaptionTarget(from));
        assertEquals(session.captions().getCaptionTarget(to), STATION);
        assertTrue(session.captions().forgetCaptionsAt(to), "the caption was not forgotten with its square");
        assertTrue(session.captions().lacksACaption(STATION), "the station still counts a forgotten caption");
    }
}
