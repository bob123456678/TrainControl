package org.traincontrol.automation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.Test;
import org.traincontrol.marklin.MarklinLocomotive;
import static org.testng.Assert.*;

/**
 * The timetable's recording (FR-343) through TimetableRun alone, on a railway with no model and a train no station
 * knows.  `core.testLayoutTimetable` and `core.testATimetableAtRunTime` are its integration tests.
 */
public class testTimetableRun
{
    /** A blank railway with one edge, recording, and nothing in its timetable. */
    private static Layout recording() throws Exception
    {
        Layout railway = Layout.forSettings();

        railway.createPoint("A", false, null);
        railway.createPoint("B", false, null);
        railway.createEdge("A", "B");
        railway.setTimetableCapture(true);

        return railway;
    }

    /** A train no control station or database knows: an entry only holds the reference. */
    private static MarklinLocomotive train(String name)
    {
        return new MarklinLocomotive(null, 1, MarklinLocomotive.decoderType.MM2, name);
    }

    /**
     * A finished journey is recorded while capture is on, but never while a timetable runs: the dispatch loop would
     * send its own captures.
     *
     * MUTATION: drop `&& !owner.timetableExecuting` from TimetableRun.addTimetableEntry, and this fails.
     */
    @Test
    public void testAJourneyIsRecordedOnlyWhileNoTimetableRuns() throws Exception
    {
        Layout railway = recording();
        List<Edge> path = Collections.singletonList(railway.getEdge("A", "B"));

        assertTrue(railway.timetable().addTimetableEntry(train("Ten"), path), "a journey with capture on is refused");
        assertEquals(railway.getTimetable().size(), 1, "the journey was not recorded");

        railway.timetableExecuting = true;

        assertFalse(railway.timetable().addTimetableEntry(train("Eleven"), path), "a timetable run recorded its own");
        assertEquals(railway.getTimetable().size(), 1, "a journey sent by the timetable became an entry");
    }

    /**
     * Whether the arrival turned the train is written on the newest entry for that train and path, not an older one.
     *
     * MUTATION: in TimetableRun.answerTheEntryRecorded, walk the timetable from its first entry, and this fails.
     */
    @Test
    public void testTheTurnIsWrittenOnTheNewestEntry() throws Exception
    {
        Layout railway = recording();
        MarklinLocomotive ten = train("Ten");
        List<Edge> path = Collections.singletonList(railway.getEdge("A", "B"));
        TimetablePath older = new TimetablePath(ten, path, 0);
        TimetablePath newer = new TimetablePath(ten, path, 0);

        railway.setTimetable(new ArrayList<>(Arrays.asList(older, newer)));
        railway.timetable().answerTheEntryRecorded(ten, path, true);

        assertEquals(newer.getTurnAtTheEnd(), Boolean.TRUE, "the newest entry was not told the train turned");
        assertNotEquals(older.getTurnAtTheEnd(), Boolean.TRUE, "an older entry for the same journey took the answer");
    }
}
