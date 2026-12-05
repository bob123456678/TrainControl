package ui;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.Test;
import support.TileMatch;

/**
 * The squares TileArt draws look as today's pictures did (FR-232, D305), held against the pictures kept in
 * test/fixtures/tiles: in every state and turn at 30, 46, 60 and 120 pixels, the ink masks overlap by IoU 0.90 at 60
 * and 120 and 0.85 at 30 and 46, and each color class, today's colors ruled (D303), covers within 15% of today's area
 * with its centroid within 1 pixel, drawn in that color.  Writes every number and a contact sheet to TC_SCRATCH.
 */
public class testTilesLookAsTheyDid
{
    private static final List<String> numbers = new ArrayList<>();

    private static final List<String[]> track = new ArrayList<>();

    /** The switch family's rows, for its own contact sheet (B). */
    private static final List<String[]> switches = new ArrayList<>();

    private static void looksAsItDid(String kind, int states) throws Exception
    {
        List<String> misses = new ArrayList<>();

        for (int state = 0; state < states; state++)
        {
            track.add(new String[] {kind, String.valueOf(state)});

            for (int size : TileMatch.SIZES)
            {
                for (int turn = 0; turn < 4; turn++)
                {
                    TileMatch.Match m = TileMatch.match(kind, state, turn, size);
                    numbers.add(m.line());
                    misses.addAll(m.misses);
                }
            }
        }

        assertTrue(misses.isEmpty(), kind + " does not look as it did: " + misses);
    }

    @AfterClass(alwaysRun = true)
    public static void writeTheNumbersAndTheSheet() throws Exception
    {
        if (System.getenv("TC_SCRATCH") == null || track.isEmpty()) return;

        File folder = new File(System.getenv("TC_SCRATCH"), "fr232-tiles");
        folder.mkdirs();
        Files.write(new File(folder, "track-match.tsv").toPath(), numbers, StandardCharsets.UTF_8);
        track.removeAll(switches);
        TileMatch.sheet(new File(folder, "A-track.png"), 'A', "Track", track);
        if (!switches.isEmpty()) TileMatch.sheet(new File(folder, "B-switches.png"), 'B', "Switches", switches);
    }

    /** MUTATION: make the rail 2 px wider in `TilePen` (`h = ... + 2`). */
    @Test
    public void testTheStraightLooksAsItDid() throws Exception
    {
        looksAsItDid("straight", 1);
    }

    /** MUTATION: in `TileArt.turned`, turn the other way (`turns = orientation % 4`). */
    @Test
    public void testTheCurveLooksAsItDid() throws Exception
    {
        looksAsItDid("curve", 1);
    }

    /** MUTATION: make a chord's dash 0.30 of the square long instead of 0.42 in `TilePen.dash`. */
    @Test
    public void testTheDoubleCurveLooksAsItDid() throws Exception
    {
        looksAsItDid("curve_parallel", 1);
    }

    /** MUTATION: make the dash 2 px higher in `TilePen` (`hin = h / 2 + 2`). */
    @Test
    public void testTheCrossingLooksAsItDid() throws Exception
    {
        looksAsItDid("cross", 1);
    }

    /** MUTATION: leave out the brackets in `TrackArt.overpass`. */
    @Test
    public void testTheOverpassLooksAsItDid() throws Exception
    {
        looksAsItDid("overpass", 1);
    }

    /** MUTATION: leave out the portal's light gray inside in `TrackArt.tunnel`, or make it #d4d4d4. */
    @Test
    public void testTheTunnelLooksAsItDid() throws Exception
    {
        looksAsItDid("tunnel", 1);
    }

    /** MUTATION: make `TilePen.endBar` 2 px wider each side, or put a 6-unit #999999 square in its middle. */
    @Test
    public void testTheEndLooksAsItDid() throws Exception
    {
        looksAsItDid("end", 1);
    }

    /** MUTATION: leave out the raised step in `TrackArt.decouple`. */
    @Test
    public void testTheDecouplerLooksAsItDid() throws Exception
    {
        looksAsItDid("decouple", 1);
    }

    /** MUTATION: end the link's arrow at 44 units instead of 54 in `TrackArt.link`, or make its box #8c8c8c. */
    @Test
    public void testTheLinkLooksAsItDid() throws Exception
    {
        looksAsItDid("link", 1);
    }

    /** MUTATION: draw a straight for `empty` in `TrackArt.draw`. */
    @Test
    public void testTheEmptyAndTextSquaresStayBlank() throws Exception
    {
        looksAsItDid("empty", 1);
        looksAsItDid("text", 1);
    }

    /** As looksAsItDid, the rows going on the switch family's sheet. */
    private static void switchLooksAsItDid(String kind, int states) throws Exception
    {
        int from = track.size();

        try
        {
            looksAsItDid(kind, states);
        }
        finally
        {
            switches.addAll(track.subList(from, track.size()));
        }
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the left switch's states set "SW" then "NS". */
    @Test
    public void testTheLeftSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("switch_left", 2);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the right switch's turnout "NE". */
    @Test
    public void testTheRightSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("switch_right", 2);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the Y switch's states set "SE" then "SW". */
    @Test
    public void testTheYSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("switch_y", 2);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the three-way's states set "NS", "SE", "SW". */
    @Test
    public void testTheThreeWayLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("threeway", 3);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the double slip's active chords "NE SW". */
    @Test
    public void testTheDoubleSlipLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("crossswitch", 2);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the scissors' active chords "NW SW". */
    @Test
    public void testTheScissorsLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_scissors", 2);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the fixed left switch "NS NW". */
    @Test
    public void testTheFixedLeftSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_perm_left", 1);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the fixed right switch "NS NE". */
    @Test
    public void testTheFixedRightSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_perm_right", 1);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the fixed scissors "NS NW SW". */
    @Test
    public void testTheFixedScissorsLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_perm_scissors", 1);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the fixed three-way "NS SW" (no "SE"). */
    @Test
    public void testTheFixedThreeWayLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_perm_threeway", 1);
    }

    /** MUTATION: in `SwitchArt.ROADS`, make the fixed Y switch "NW NE". */
    @Test
    public void testTheFixedYSwitchLooksAsItDid() throws Exception
    {
        switchLooksAsItDid("custom_perm_y", 1);
    }
}
