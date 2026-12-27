package org.traincontrol.gui.autonomy;

import java.lang.reflect.Field;
import java.util.Collections;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;

/**
 * `CaptionVisibility` on its own: which captions the last answer shows, and the worker it shares with the covered
 * marks.  Its integration claim is `regression.testAPendingTurnSurvivesTheRebuild`.
 */
public class testCaptionVisibility
{
    private static final TileKey BARRED = new TileKey("P", 1, 1), OPEN = new TileKey("P", 2, 1);

    /**
     * Before any answer every caption shows; after one, only the squares autonomy cannot choose are hidden.
     *
     * MUTATION: `shows` answers `hidden != null && !hidden.contains(station)`, and every caption hides at start-up.
     */
    @Test
    public void testOnlyTheAnswersSquaresAreHidden() throws Exception
    {
        CaptionVisibility captions = new CaptionVisibility(null, new CoveredTrackView(null));

        assertTrue(captions.shows(BARRED), "a caption hid before any answer");

        Field answer = CaptionVisibility.class.getDeclaredField("captionsAutonomyCannotChoose");
        answer.setAccessible(true);
        answer.set(captions, Collections.singleton(BARRED));

        assertFalse(captions.shows(BARRED), "a square autonomy cannot choose kept its caption");
        assertTrue(captions.shows(OPEN), "a square autonomy can choose lost its caption");
    }

    /**
     * The captions are worked out on the covered marks' own thread, not a pool of their own (one worker, as before).
     *
     * MUTATION: give `CaptionVisibility` its own `CoalescedWorker.daemon("CoveredTrackRenderer")`.
     */
    @Test
    public void testTheCaptionsShareTheCoveredMarksWorker() throws Exception
    {
        CoveredTrackView covered = new CoveredTrackView(null);

        CaptionVisibility captions = new CaptionVisibility(null, covered);

        Field pool = CaptionVisibility.class.getDeclaredField("CoveredTrackRenderer");
        pool.setAccessible(true);

        assertSame(pool.get(captions), covered.CoveredTrackRenderer, "the captions have a worker of their own");

        covered.pool().shutdown();
    }
}
