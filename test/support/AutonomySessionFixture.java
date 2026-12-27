package support;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.JList;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomyChecks;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryType;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.marklin.MarklinAccessory;

/**
 * The fixtures the autonomy session topic classes share (FR-136): a temporary layout folder and a fresh
 * `AutonomySession` over it, built before each claim and deleted after, and the pages and builders that more than one
 * topic builds on.
 *
 * @author Adam
 */
public abstract class AutonomySessionFixture
{
    protected File layout;
    protected AutonomySession session;

    @BeforeMethod
    public void setUp() throws Exception
    {
        // A click on a notice copies its text: never onto the desktop's clipboard
        OwnClipboard.take();

        layout = Files.createTempDirectory("tc-autonomy-session").toFile();
        session = new AutonomySession(layout);
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        try
        {
            Trees.delete(layout);
        }
        finally
        {
            OwnClipboard.giveBack();
        }
    }

    /** The pages the last `twoPagesOfThree` made, as `twoPagesWithATimetable` does. */
    protected LayoutDiagram[] twoPagesMade;

    /**
     * Two pages of three stations each, in a configuration of this name, and a timetable of one entry on each: its
     * legs.
     */
    protected String[][] twoPagesWithATimetable(String configuration) throws Exception
    {
        twoPagesOfThree("second", 90, configuration);
        theSixStations("Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta");

        JSONObject built = new JSONObject(session.buildConfiguration());

        String[] onMain = anEdgeBetween(built, "Beta", "Gamma");
        String[] onSecond = anEdgeBetween(built, "Epsilon", "Zeta");

        assertTrue(onMain != null && onSecond != null, "precondition: the two pages' edges are not built");

        session.fold().setGlobal("timetable", aTimetableOf(onMain, onSecond));

        return new String[][] {onMain, onSecond};
    }

    /**
     * The page `main` and one of this name opened in a configuration of this name, each with sensors at 1,1, 3,1 and 5,1
     * of one line: from this address on `main`, ten higher on the other.
     */
    protected void twoPagesOfThree(String secondPage, int address, String configuration) throws IOException
    {
        LayoutDiagram main = new LayoutDiagram("main", 7, 3, null, null);
        LayoutDiagram second = new LayoutDiagram(secondPage, 7, 3, null, null);

        Diagrams.row(main, 1, 1, "FSFSF", address, address + 1, address + 2);
        Diagrams.row(second, 1, 1, "FSFSF", address + 10, address + 11, address + 12);

        main.setPageId("1");
        second.setPageId("2");

        session.open(Arrays.asList(main, second));
        session.initialize(configuration);

        twoPagesMade = new LayoutDiagram[] {main, second};
    }

    /** The sensors of `twoPagesOfThree` made stations of these names, those of `main` first, west to east. */
    protected void theSixStations(String... names)
    {
        for (int i = 0; i < 6; i++)
        {
            namedStationInSession(new TileKey(twoPagesMade[i / 3].getName(), 1 + 2 * (i % 3), 1), names[i]);
        }
    }

    /**
     * What a load of this session's setup builds, as the running layout then writes it: its configuration, and every
     * entry of the stored timetable, one the railway cannot build kept as it was written.
     */
    protected static JSONObject loadedFrom(AutonomySession of)
    {
        return new JSONObject(of.buildConfiguration());
    }

    /** The points of a built configuration. */
    protected static List<JSONObject> pointsOf(JSONObject built)
    {
        return objectsIn(built.getJSONArray("points"));
    }

    /** The edges of a built configuration. */
    protected static List<JSONObject> edgesOf(JSONObject built)
    {
        return objectsIn(built.getJSONArray("edges"));
    }

    /** What a list of objects holds. */
    private static List<JSONObject> objectsIn(JSONArray array)
    {
        List<JSONObject> out = new ArrayList<>();

        for (Object each : array) out.add((JSONObject) each);

        return out;
    }

    /** The timetable the configuration in use stores. */
    protected static JSONArray storedTimetable(AutonomySession of)
    {
        return new JSONArray(String.valueOf(of.fold().getGlobal("timetable")));
    }

    /** What a load of the setup reads as its timetable: the stored one, after the build a load makes. */
    protected static JSONArray timetableAfterALoad(AutonomySession of)
    {
        of.buildConfiguration();

        return storedTimetable(of);
    }

    /** The first leg of each entry of the configuration's timetable, as "start -> end". */
    protected static List<String> legsOfTheTimetable(AutonomySession of)
    {
        List<String> out = new ArrayList<>();

        JSONArray table = storedTimetable(of);

        for (int i = 0; i < table.length(); i++)
        {
            JSONObject leg = table.getJSONObject(i).getJSONArray("path").getJSONObject(0);

            out.add(leg.getString("start") + " -> " + leg.getString("end"));
        }

        return out;
    }

    /** How many entries the configuration in use keeps in its timetable. */
    protected static int entriesKept(AutonomySession of)
    {
        return legsOfTheTimetable(of).size();
    }

    /** Stations at 1,1, 3,1 and 5,1 of one line, both ways, in a configuration of this name: its page. */
    protected LayoutDiagram threeStationsInARow(String configuration) throws Exception
    {
        LayoutDiagram page = new LayoutDiagram("main", 7, 3, null, null);

        Diagrams.row(page, 1, 1, "FSFSF", 64, 65, 66);
        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize(configuration);

        for (int x : new int[] {1, 3, 5}) session.stations().setStation(new TileKey("main", x, 1), true);

        return page;
    }

    /** Alpha, Beta and Gamma, west to east. */
    protected void nameTheThreeStations()
    {
        session.stations().setPointName(onMain(1, 1), "Alpha");
        session.stations().setPointName(onMain(3, 1), "Beta");
        session.stations().setPointName(onMain(5, 1), "Gamma");
    }

    /** The track either side of the middle station made one-way away from it, so nothing arrives there. */
    protected void oneWayAwayFromTheMiddle()
    {
        session.directions().setDirection(new TileKey("main", 2, 1), new RouteId(0, 0), Direction.TOWARD_B);
        session.directions().setDirection(new TileKey("main", 4, 1), new RouteId(0, 0), Direction.TOWARD_A);
        session.rebuild();
    }

    /** The first built edge from a Point of this base name to one of that. */
    protected static String[] anEdgeBetween(JSONObject built, String from, String to)
    {
        for (JSONObject e : edgesOf(built))
        {
            if (e.getString("start").startsWith(from) && e.getString("end").startsWith(to))
            {
                return new String[] {e.getString("start"), e.getString("end")};
            }
        }

        return null;
    }

    /** A captured timetable of one entry per leg, each one leg long, as the capture stores it. */
    protected static JSONArray aTimetableOf(String[]... legs)
    {
        JSONArray table = new JSONArray();

        for (String[] leg : legs)
        {
            table.put(new JSONObject().put("loc", "B1 train").put("executionTime", 1L).put("secondsToNext", 5L)
                .put("path", new JSONArray().put(new JSONObject().put("start", leg[0]).put("end", leg[1]))));
        }

        return table;
    }

    /** Every finding the setup gives now under this key. */
    protected List<AutonomyChecks.Finding> findingsOf(String messageKey)
    {
        return findingsOf(session, messageKey);
    }

    /** Every finding another session's setup gives now under this key. */
    protected static List<AutonomyChecks.Finding> findingsOf(AutonomySession of, String messageKey)
    {
        List<AutonomyChecks.Finding> found = new ArrayList<>();

        for (AutonomyChecks.Finding finding : of.checks().check())
        {
            if (finding.getMessageKey().equals(messageKey)) found.add(finding);
        }

        return found;
    }

    /** The squares a given check named, so a test can tell which one it fired about. */
    protected List<String> subjectsOf(String messageKey)
    {
        List<String> subjects = new ArrayList<>();

        for (AutonomyChecks.Finding finding : findingsOf(messageKey)) subjects.add(finding.getSubject());

        return subjects;
    }

    protected boolean hasFinding(String messageKey)
    {
        return !findingsOf(messageKey).isEmpty();
    }

    /** A page whose file really exists, so that "this was not written" is a claim that can be checked. */
    protected File pageFile;

    /** An empty `config/gleisbilder/main.cs2` written in the layout folder as `pageFile`: its file URL. */
    protected String pageFileUrl() throws IOException
    {
        pageFile = anEmptyPageFile("main");

        return urlOf(pageFile);
    }

    /** An empty `config/gleisbilder/<name>.cs2` written in the layout folder. */
    protected File anEmptyPageFile(String name) throws IOException
    {
        File pages = new File(layout, "config/gleisbilder");

        assertTrue(pages.mkdirs() || pages.isDirectory(), "could not create " + pages);

        File file = new File(pages, name + ".cs2");

        Files.write(file.toPath(), "[gleisbildseite]\nversion\n .major=1\n".getBytes(StandardCharsets.UTF_8));

        return file;
    }

    /** A file's URL as a page carries it. */
    protected static String urlOf(File file)
    {
        return "file:///" + file.getAbsolutePath().replace('\\', '/');
    }

    /** The file the setup is saved in. */
    protected File setupFile()
    {
        return new File(layout, "config/autonomy/setup.json");
    }

    /** What a second session finds in the layout folder, opened on these pages. */
    protected AutonomySession reopenedOn(LayoutDiagram... pages) throws IOException
    {
        AutonomySession reopened = new AutonomySession(layout);

        reopened.open(Arrays.asList(pages));

        return reopened;
    }

    /** These pages opened, and the setup initialized with a configuration of this name. */
    protected void initialized(String configuration, LayoutDiagram... pages) throws IOException
    {
        session.open(Arrays.asList(pages));
        session.initialize(configuration);
    }

    /** What `exportedElsewhere` makes in the other railway's setup. */
    protected interface SetupMade
    {
        void in(AutonomySession of) throws Exception;
    }

    /** The file this configuration is exported to by another railway of these pages, once `made` made it there. */
    protected static JSONObject exportedElsewhere(String configuration, SetupMade made, LayoutDiagram... pages)
        throws Exception
    {
        File folder = Files.createTempDirectory("tc-autonomy-export").toFile();

        try
        {
            AutonomySession source = new AutonomySession(folder);

            source.open(Arrays.asList(pages));
            made.in(source);

            return new JSONObject(source.getStore().bundles().exportBundle(configuration).toString());
        }
        finally
        {
            Trees.delete(folder);
        }
    }

    /** A legacy autonomy file of these points and nothing else. */
    protected static JSONObject legacyFileOf(JSONObject... points)
    {
        return new JSONObject().put("points", new JSONArray(Arrays.asList(points)));
    }

    /** A point of a legacy file, which the diagram knows by its sensor alone. */
    protected static JSONObject legacyPoint(String name, int s88)
    {
        return new JSONObject().put("name", name).put("s88", s88);
    }

    /** That point, a station. */
    protected static JSONObject legacyStation(String name, int s88)
    {
        return legacyPoint(name, s88).put("station", true);
    }

    /** A train as a file has it standing on a point. */
    protected static JSONObject aTrain(String name)
    {
        return new JSONObject().put("name", name);
    }

    /** `pageOnDisk`, opened in the session. */
    protected LayoutDiagram openedPageOnDisk() throws IOException
    {
        LayoutDiagram page = SetupPages.run(pageFileUrl());

        session.open(Arrays.asList(page));

        return page;
    }

    /** A configuration of this name, made and made the active one. */
    protected void activeConfiguration(String name) throws IOException
    {
        session.getStore().configurationFiles().createConfiguration(name, null);
        session.getStore().setActiveConfiguration(name);
    }

    /** A station through the store's door, and its name. */
    protected void namedStation(TileKey square, String name)
    {
        session.getStore().setStation(square, true);
        session.stations().setPointName(square, name);
    }

    /** A station through the session's door, and its name. */
    protected void namedStationInSession(TileKey square, String name)
    {
        session.stations().setStation(square, true);
        session.stations().setPointName(square, name);
    }

    /** The square (x, y) of `main` made a station through the session's door. */
    protected TileKey stationAt(int x, int y)
    {
        TileKey square = onMain(x, y);

        session.stations().setStation(square, true);

        return square;
    }

    /** A square of the page `main`. */
    protected static TileKey onMain(int x, int y)
    {
        return new TileKey("main", x, y);
    }

    /** A square of the page `second`. */
    protected static TileKey onSecond(int x, int y)
    {
        return new TileKey("second", x, y);
    }

    /** How many findings of this key the setup gives about this square. */
    protected int findingsAbout(String messageKey, TileKey square)
    {
        int seen = 0;

        for (AutonomyChecks.Finding finding : findingsOf(messageKey))
        {
            if (square.equals(finding.getTile())) seen++;
        }

        return seen;
    }

    /**
     * `platformBehindASwitch`, and track on past the platform to a second sensor: an approach from each side, one
     * barred.
     */
    protected LayoutDiagram platformWithTwoApproaches() throws IOException
    {
        LayoutDiagram page = platformBehindASwitch();

        Diagrams.straight(page, 6, 1);
        Diagrams.feedback(page, 7, 1, 8, 14);

        return page;
    }

    /** The first finding of this key the setup gives now, or null. */
    protected AutonomyChecks.Finding findingFor(String messageKey)
    {
        List<AutonomyChecks.Finding> found = findingsOf(messageKey);

        return found.isEmpty() ? null : found.get(0);
    }

    /**
     * A platform with a switch in its approach, Adam's example of a station whose track is finer than one number: "a
     * station of length 4 may have two segments of tracks on either side of a switch, of length 2."  The switch needs
     * an address wired onto it or autonomy will not route over it, and its branch needs somewhere to go to be a fork.
     */
    protected LayoutDiagram platformBehindASwitch() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.straight(page, 2, 1);
        Diagrams.put(page, componentType.SWITCH_LEFT, 3, 1, 3, 7, 7);
        Diagrams.straight(page, 4, 1);
        Diagrams.feedback(page, 5, 1, 6, 12);

        // The branch off the switch, lying north-south so that it has a port facing the switch at all.
        Diagrams.put(page, componentType.FEEDBACK, 3, 0, 1, 7, 13);

        wireASwitch(page, 3, 1, 7);

        page.setPageId("1");

        return page;
    }

    /** The finding among these that is about this station, or null. */
    protected static AutonomyChecks.Finding findingFor(
        List<AutonomyChecks.Finding> findings, TileKey station)
    {
        for (AutonomyChecks.Finding finding : findings)
        {
            if (station.equals(finding.getAbout())) return finding;
        }

        return null;
    }

    /** The autonomy editor's panel over the session, open on this page; built on the event thread, in no window. */
    protected AutonomyEditorPanel anEditorOn(final String page)
    {
        return Components.onTheEventThread(() -> new AutonomyEditorPanel(session, page, () -> { }));
    }

    /**
     * Answers the station menu over a square as the operator does (Yes, or No - Trains Can Only Pass Through) through
     * the editor's own `setUsage`, on the event thread.
     */
    protected static void answerTheStationMenu(final AutonomyEditorPanel panel, final TileKey square,
        final boolean station) throws Exception
    {
        Components.run(() -> AutonomyPanel.call(panel, "setUsage", square, station, true));
    }

    /** Wires the signal at (x, y) to an accessory at this address, as parsing a real layout does. */
    protected void wire(LayoutDiagram page, int x, int y, int address)
    {
        wired(page, x, y, accessoryType.SIGNAL, address, "Signal " + address);
    }

    /** Wires the switch at (x, y) to an accessory at this address. */
    protected void wireASwitch(LayoutDiagram page, int x, int y, int address)
    {
        wired(page, x, y, accessoryType.SWITCH, address, "Switch " + address);
    }

    private static void wired(LayoutDiagram page, int x, int y, accessoryType type, int address, String name)
    {
        page.getComponent(x, y).setAccessory(new MarklinAccessory(null, address, type, accessoryDecoderType.MM2, name, false, 0));
    }

    /** Selects the guard notice in the editor's list, as a click on it does. */
    protected static void clickTheGuardNotice(AutonomyEditorPanel panel) throws Exception
    {
        final List<String> notices = AutonomyPanel.findings(panel);

        int row = notices.size() - 1;

        while (row >= 0 && !notices.get(row).contains("but no way into")) row--;

        assertTrue(row >= 0, "precondition: the editor's list has no guard notice");

        clickTheNotice(panel, row);
    }

    /** Selects this line of the editor's list of notices, as a click on it does. */
    protected static void clickTheNotice(AutonomyEditorPanel panel, final int row) throws Exception
    {
        final JList<String> list = AutonomyPanel.findingsList(panel);

        Components.run(() -> list.setSelectedIndex(row));
        Components.drain(1);
    }

    /**
     * The guard line's pages opened as a railway: a station at each end of the two-signal line, and trains free to turn
     * at both, so it has routes (a station whose only approach is a sensor nothing reaches has none).
     */
    protected void openTheGuardedLine(LayoutDiagram... pages) throws IOException
    {
        session.open(Arrays.asList(pages));

        TileKey station = new TileKey("main", 1, 1);
        TileKey far = new TileKey("main", 4, 1);

        session.stations().setStation(station, true);
        session.stations().setStation(far, true);
        session.initialize("Guards");
        session.stations().setPointFlag(station, AutonomyBuilder.CAN_REVERSE, true);
        session.stations().setPointFlag(far, AutonomyBuilder.CAN_REVERSE, true);
        session.rebuild();

        assertFalse(session.checks().check().stream().anyMatch(f -> "autosetup.ui.checkStationAtTheEndOfALine".equals(f.getMessageKey())),
            "precondition: trains still may not turn at the line's ends, so the built railway has no route to read");
    }

    /** The two-signal line, and a second line beside it carrying a signal of its own. */
    protected LayoutDiagram pageWithAGuardOffTheLine() throws IOException
    {
        LayoutDiagram page = pageWithTwoSignals();

        Diagrams.feedback(page, 1, 3, 7, 13);
        Diagrams.put(page, componentType.SIGNAL, 2, 3, 0, 23, 0);
        Diagrams.feedback(page, 3, 3, 8, 14);

        wire(page, 2, 3, 23);

        return page;
    }

    protected LayoutDiagram pageWithTwoSignals() throws IOException
    {
        LayoutDiagram page = new LayoutDiagram("main", 8, 4, pageFileUrl(), null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.put(page, componentType.SIGNAL, 2, 1, 0, 21, 0);
        Diagrams.put(page, componentType.SIGNAL, 3, 1, 0, 22, 0);
        Diagrams.feedback(page, 4, 1, 6, 12);

        // Wired as parsing a real layout does; without an accessory the pairing is dropped on the way to the built
        // configuration.
        wire(page, 2, 1, 21);
        wire(page, 3, 1, 22);

        page.setPageId("1");

        return page;
    }
}
