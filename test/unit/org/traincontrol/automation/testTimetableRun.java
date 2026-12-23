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
     * An entry's delay is the time since the entry before it set off, and none where that one has not run since Restart
     * Timetable or a Graceful Stop, as its time is 0 (OB-638), or ran before TrainControl was started (OB-676).
     *
     * MUTATION: in TimetableRun.addTimetableEntry, take the gap after every entry.  Or: after every one that has run.
     */
    @Test
    public void testNoDelayIsRecordedAfterAnEntryThatHasNotRun() throws Exception
    {
        Layout railway = recording();
        List<Edge> path = Collections.singletonList(railway.getEdge("A", "B"));

        railway.timetable().addTimetableEntry(train("Ten"), path);
        railway.getTimetable().get(0).setExecutionTime(System.currentTimeMillis() - 300);
        railway.timetable().addTimetableEntry(train("Eleven"), path);

        long gap = railway.getTimetable().get(1).getSecondsToNext();

        assertTrue(gap >= 300 && gap < 60000, "the time since the entry before it was not recorded: " + gap);

        railway.getTimetable().get(1).setExecutionTime(System.currentTimeMillis() - 100 * 24 * 3600 * 1000L);
        railway.timetable().addTimetableEntry(train("Eleven"), path);

        assertEquals(railway.getTimetable().get(2).getSecondsToNext(), 0, "a delay counted from an earlier session's run");

        railway.resetTimetable();
        railway.timetable().addTimetableEntry(train("Twelve"), path);

        assertEquals(railway.getTimetable().get(3).getSecondsToNext(), 0, "a delay counted from an entry that has not run");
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
