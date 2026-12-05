package ui;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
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

    /** The sensor and device families' rows, for sheet C. */
    private static final List<String[]> devices = new ArrayList<>();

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
        track.removeAll(devices);
        TileMatch.sheet(new File(folder, "A-track.png"), 'A', "Track", track);
        if (!switches.isEmpty()) TileMatch.sheet(new File(folder, "B-switches.png"), 'B', "Switches", switches);
        if (!devices.isEmpty()) TileMatch.sheet(new File(folder, "C-sensors.png"), 'C',
            "Sensors, signal, route, turntable", devices);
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

    /** The switch family's kinds (FR-232 1b). */
    @DataProvider
    public static Object[][] switchKinds()
    {
        return Arrays.stream(("switch_left switch_right switch_y threeway crossswitch custom_scissors custom_perm_left"
            + " custom_perm_right custom_perm_scissors custom_perm_threeway custom_perm_y").split(" "))
            .map(kind -> new Object[] {kind}).toArray(Object[][]::new);
    }

    /** As looksAsItDid, its rows going on a family's own sheet instead of the track sheet. */
    private static void looksAsItDidOn(List<String[]> sheet, String kind, int states) throws Exception
    {
        int from = track.size();

        try
        {
            looksAsItDid(kind, states);
        }
        finally
        {
            sheet.addAll(track.subList(from, track.size()));
        }
    }

    /**
     * Each switch kind looks as it did in each of its states, one run per kind; its rows go on the switch family's
     * sheet (B).
     *
     * MUTATION: in `SwitchArt.ROADS`, change one kind's roads (the left switch's states "SW" then "NS", the fixed Y
     * switch "NW NE", ...): that kind's run fails.
     */
    @Test(dataProvider = "switchKinds")
    public void testEachSwitchKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(switches, kind, kind.equals("threeway") ? 3 : kind.startsWith("custom_perm") ? 1 : 2);
    }

    /** The kinds of the 1c family a claim names (FR-232), one run each. */
    @DataProvider
    public static Object[][] familyKinds(Method claim)
    {
        String kinds = claim.getName().contains("Sensor") ? "s88 s88_curve s88_double_curve" : "signal route turntable";
        return Arrays.stream(kinds.split(" ")).map(kind -> new Object[] {kind}).toArray(Object[][]::new);
    }

    /**
     * Each sensor kind (SensorArt, FR-232 1c) looks as it did, free and occupied, one run per kind; sheet C.
     *
     * MUTATION: in `SensorArt.draw`, make the straight ring's inside 1 unit smaller (`8.04`) or leave out the dark line
     * across the curves' dash; or in `TilePen.disc`, give no disc the levels: that kind's run fails.
     */
    @Test(dataProvider = "familyKinds")
    public void testEachSensorKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(devices, kind, 2);
    }

    /**
     * The signal, the route and the turntable (DeviceArt, FR-232 1c) look as they did, one run per kind; sheet C.
     *
     * MUTATION: light the red lamp at the right end in `DeviceArt.signal`, draw the lit route at 30 as the larger ones
     * (`small = false`), or in `DeviceArt.turntable` leave out the pit or the spokes' clamp: that kind's run fails.
     */
    @Test(dataProvider = "familyKinds")
    public void testEachDeviceKindLooksAsItDid(String kind) throws Exception
    {
        looksAsItDidOn(devices, kind, kind.equals("turntable") ? 1 : 2);
    }
}
