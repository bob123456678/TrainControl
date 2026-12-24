package regression;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.SourceOf;

/**
 * A javadoc block immediately followed by another javadoc block documents nothing.
 *
 * In Java only the LAST doc comment before a declaration attaches, so when an insertion lands between a javadoc and
 * the thing it was written for, the older one silently becomes prose in the middle of a file and the member it
 * described is left with no documentation at all.  Nothing warns about it.
 *
 * **In a codebase where the comment IS the safety mechanism, a comment attached to the wrong member is the same kind
 * of defect as a guard on the wrong branch.**
 *
 * None stands in src or test, and a new one fails the build with its file named.
 *
 * @author Adam
 */
public class testJavadocsAreAttached
{
    /**
     * No javadoc in `src/` sits away from its method; one that does fails this.
     */
    private static final int ALLOWED = 0;

    /**
     * WHICH files carry the orphans, not just how many.
     *
     * A bare total can absorb a repair and a new orphan landing in a different file in the same round. Pinning
     * the per-file breakdown means a swap fails and names both files: the one that improved and the one that
     * regressed.
     */
    private static final String[] ORPHANS_BY_FILE = {};

    /** The same two pins for `test/`, apart from `src/` so a fix in one cannot pay for a new orphan in the other. */
    private static final int TEST_ALLOWED = 0;

    private static final String[] TEST_ORPHANS_BY_FILE = {};

    @Test
    public void testNoNewOrphanedJavadocs()
    {
        assertOrphansPinned("src", ALLOWED, ORPHANS_BY_FILE, "ALLOWED", "ORPHANS_BY_FILE");
    }

    /** A claim's javadoc left above another, as a method put in under it leaves it, documents no claim. */
    @Test
    public void testNoNewOrphanedJavadocsInTheTests()
    {
        assertOrphansPinned("test", TEST_ALLOWED, TEST_ORPHANS_BY_FILE, "TEST_ALLOWED", "TEST_ORPHANS_BY_FILE");
    }

    /** The orphans under `tree` against their pins: no more in all, none fewer unbanked, and in the same files. */
    private void assertOrphansPinned(String tree, int allowed, String[] byFile, String allowedName, String listName)
    {
        int found = 0;

        List<String> worst = new ArrayList<>();

        for (Map.Entry<String, String> file : SourceOf.textsUnder(tree, ".java").entrySet())
        {
            int here = orphansIn(file.getValue());

            found += here;

            if (here > 0) worst.add(file.getKey() + " (" + here + ")");
        }

        assertTrue(found <= allowed,
            "there are now " + found + " javadoc blocks that document nothing, up from " + allowed
            + ". A javadoc immediately followed by another javadoc attaches to nothing, so whatever it "
            + "was written for is now undocumented and the text sits in the middle of the file looking "
            + "like it still applies. Files: " + worst);

        // And banked when they go, so the number cannot quietly drift back up to where it was
        assertEquals(found, allowed,
            found + " orphaned javadocs remain, fewer than the " + allowed + " recorded. Lower "
            + allowedName + " to " + found + " so the improvement is kept.");

        // The total alone can absorb a repair in one file and a new orphan in another; WHICH files carry them is
        // pinned too, so a swap fails and names both.
        List<String> sortedWorst = new ArrayList<>(worst);
        Collections.sort(sortedWorst);

        List<String> pinned = new ArrayList<>(Arrays.asList(byFile));
        Collections.sort(pinned);

        assertEquals(sortedWorst, pinned,
            "the per-file breakdown of orphaned javadocs has changed even though the total may not "
            + "have. If a file was genuinely fixed, remove its line from " + listName + " and lower "
            + allowedName + "; if a new file appeared, that file has a fresh orphan that the total alone "
            + "would hide behind an unrelated fix elsewhere.");
    }

    /**
     * Doc blocks with nothing but whitespace between the end of one and the start of the next.
     *
     * Only whitespace: anything else - a field, a method, an annotation - means the first block has a
     * declaration to attach to and is doing its job.
     */
    private int orphansIn(String source)
    {
        int found = 0;

        for (int at = source.indexOf("/**"); at >= 0; at = source.indexOf("/**", at + 3))
        {
            int ends = source.indexOf("*/", at + 3);

            if (ends < 0) break;

            int next = source.indexOf("/**", ends + 2);

            if (next < 0) break;

            if (source.substring(ends + 2, next).trim().isEmpty()) found++;
        }

        return found;
    }
}
