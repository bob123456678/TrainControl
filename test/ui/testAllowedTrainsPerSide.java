package ui;

import java.util.Collections;
import java.util.List;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.StationDoors;

/**
 * Allowed trains per arrival side in Station Settings (FR-260, FR-263), on `single-switch`'s Approach: the one row, or
 * with Different per side ticked a row per side under each heading, the user's St31Apost rule set from the window and
 * routed as `core.testTrainsBySide` routes it, and lists set back to agree saving as before.
 */
public class testAllowedTrainsPerSide
{
    private static final String PAGE = "1 - Junction";
    private static final String Q = "Grid Q";
    private static final String MX = "Grid MX 26";

    private static support.FrozenEditor frozen;
    private static AutonomySession session;
    private static TileKey approach;

    private LayoutEditor editor;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        frozen = support.FrozenEditor.window("single-switch");
        session = frozen.sessionOrFail("single-switch has no autonomy setup");
        approach = support.AskingWindows.stationNamed(session, "Approach");

        if (frozen.model.getLocByName(Q) == null) frozen.model.newMFXLocomotive(Q, 3131);
        if (frozen.model.getLocByName(MX) == null) frozen.model.newMFXLocomotive(MX, 3132);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (frozen == null) return;

        try
        {
            for (String name : new String[] {Q, MX}) if (frozen.model.getLocByName(name) != null) frozen.model.deleteLoc(name);
        }
        finally
        {
            frozen.close();
        }
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        if (frozen == null) throw new SkipException("the class did not set up");

        frozen.putBack();
        editor = frozen.editorOn(PAGE);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        try
        {
            support.AskingWindows.closeEveryDialog();
        }
        finally
        {
            support.FrozenEditor.dispose(editor);
        }
    }

    /**
     * A square whose lists agree opens with Different per side unticked; ticking it writes nothing, hides the row's radios
     * and pencil for the line set per side, and shows a row per side under each heading, the stop rows reading the one
     * list and the run-through rows All.  Editing one row writes only that side and kind.  The next station opens
     * unticked, and a square whose lists differ opens ticked.
     *
     * MUTATION: have `showWhich` show the rows per side unticked, or `fillSides` put the run-through rows under the first
     * heading, or `sideRow` refill each row as Stop, or drop the `perSideAsked` reset from `aimAt`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTickingShowsTwoRowsUnderEachHeadingAndWritesNothing() throws Exception
    {
        on(() -> session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(Q)));

        String before = setup();
        StationSettingsWindow window = opened();

        assertTrue(showing(window, "station.whichWhite") && StationDoors.on(window, "station.whichWhite"),
            "a square whose lists agree does not show its one list on the row");
        assertTrue(showing(window, "station.whichPerSide"), "Different per side is not offered");
        assertFalse(StationDoors.on(window, "station.whichPerSide"), "a square whose lists agree opens ticked");
        assertFalse(showing(window, "station.which.W.stop"), "a square whose lists agree shows rows per side");

        StationDoors.press(window, "station.whichPerSide");

        assertEquals(setup(), before, "ticking Different per side wrote");
        assertFalse(showing(window, "station.whichWhite") || showing(window, "station.whichChoose"),
            "the row's radios or pencil still show, set per side");
        assertTrue(showing(window, "station.whichSides"), "the row does not say it is set per side");
        assertTrue(Components.onTheEventThread(() -> window.flyoverForTest("which")).contains(I18n.t("autosetup.ui.flyWhichBySide")),
            "the row's (i) does not explain the lists per side");

        int stops = top(window, "station.stops");
        int through = top(window, "station.runsThrough");
        int advanced = top(window, "station.advanced");

        for (String side : new String[] {"W", "E"})
        {
            int stop = top(window, "station.which." + side + ".stop");
            int pass = top(window, "station.which." + side + ".through");

            assertTrue(stops < stop && stop < through, "the stop row from " + side + " is not under Trains can stop here");
            assertTrue(through < pass && pass < advanced, "the run-through row from " + side
                + " is not under Trains can pass through");
            assertEquals(StationDoors.text(window, "station.which." + side + ".stop.label"),
                I18n.f("autosetup.ui.stationWhichFrom", I18n.t("autosetup.ui.side" + side)), "the row's label");
            assertEquals(StationDoors.text(window, "station.which." + side + ".stop.names"), Q,
                "a stop row does not start on the one list");
            assertEquals(shown(window, "station.which." + side + ".through"), I18n.t("autosetup.ui.stationWhichAll"),
                "a station's run-through row does not start on All");
        }

        StationDoors.pickAndAnswer(window, "station.which.E.through", I18n.t("autosetup.ui.stationWhichWhite"),
            message -> StationDoors.choosing(MX));

        on(() ->
        {
            for (Side side : new Side[] {Side.W, Side.E})
            {
                assertEquals(session.stations().getWhichTrains(approach, side, false), WhichTrains.WHITELIST, side + " Stop changed");
                assertEquals(session.stations().getTrainList(approach, side, false), Collections.singletonList(Q), side + " Stop's list");
            }

            assertEquals(session.stations().getWhichTrains(approach, Side.W, true), WhichTrains.ALL, "the west's Run through changed");
            assertEquals(session.stations().getWhichTrains(approach, Side.E, true), WhichTrains.WHITELIST, "the east's Run through");
            assertEquals(session.stations().getTrainList(approach, Side.E, true), Collections.singletonList(MX), "the east's list");
        });

        StationSettingsWindow other = StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)),
            support.AskingWindows.stationNamed(session, "MainPlatform"));

        assertFalse(StationDoors.on(other, "station.whichPerSide"), "ticked for Approach, the next station opened ticked");

        StationDoors.close(other);

        StationSettingsWindow differing = opened();

        assertTrue(StationDoors.on(differing, "station.whichPerSide"), "a square whose lists differ opens unticked");
        assertEquals(StationDoors.text(differing, "station.which.E.through.names"), MX, "a row does not show its list");
    }

    /**
     * Unticking Different per side while the lists agree goes back to the one row without a question.  While they
     * differ it asks, hung off the window and starting on No: No keeps the lists and the box; Yes stores one list of All
     * exactly as a square never set has it, and unticks.
     *
     * MUTATION: have `pressPerSide` untick without asking, or ask whatever the lists, or the line's reset in `StationSettingsForm.build`
     * keep the lists per side, the one list or the box ticked, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUntickingGoesBackAtOnceOrAsksFirst() throws Exception
    {
        assertTrue(Components.onTheEventThread(() -> !session.stations().hasTrainsBySide(approach)
            && session.stations().getWhichTrains(approach) == WhichTrains.ALL && session.stations().getTrainList(approach).isEmpty()),
            "precondition: Approach has a list as the fixture opens");

        String never = setupRead();
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");

        assertEquals(StationDoors.press(window, "station.whichPerSide", message -> Answering.pressAt(0)),
            Collections.emptyList(), "unticking lists that agree asked");
        assertFalse(StationDoors.on(window, "station.whichPerSide"), "unticking lists that agree left the box ticked");
        assertTrue(showing(window, "station.whichAll") && StationDoors.on(window, "station.whichAll"),
            "unticking did not go back to the one row");
        assertFalse(showing(window, "station.which.W.stop"), "the rows per side still show unticked");

        on(() ->
        {
            session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(Q));
            session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(MX));
        });

        window = opened();

        String differ = setup();
        java.lang.reflect.Method named = support.Reflect.method(AutonomyEditorPanel.class, "describeTile", TileKey.class);
        AutonomyEditorPanel panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
        String asks = I18n.f("autosetup.ui.stationWhichOneList", Components.onTheEventThread(() -> named.invoke(panel, approach)),
            I18n.t("autosetup.ui.stationWhichAll"));
        Answering.Question asked = testStationSettingsWindow.resetAnswered(window, "station.whichPerSide", I18n.t("ui.no"));

        assertEquals(asked.message, asks, "unticking asks otherwise");
        assertEquals(asked.startsOn, I18n.t("ui.no"), "unticking does not start on No");
        assertTrue(asked.owner == window, "the question does not hang off the window");
        assertEquals(setup(), differ, "No changed the lists");
        assertTrue(StationDoors.on(window, "station.whichPerSide"), "No unticked the box");
        assertTrue(showing(window, "station.which.E.through"), "No hid the rows per side");

        testStationSettingsWindow.resetAnswered(window, "station.whichPerSide", I18n.t("ui.yes"));

        assertEquals(setupRead(), never, "Yes did not store what a square never set has");
        assertFalse(StationDoors.on(window, "station.whichPerSide"), "Yes left the box ticked");
        assertFalse(showing(window, "station.which.E.through"), "Yes left the rows per side");
    }

    /**
     * The stop rows gray with Trains can stop here, the run-through rows with Trains can pass through: label, choice,
     * pencil and names alike.  Every row holds a list, so each pencil is live while its heading is ticked.
     *
     * MUTATION: have `fill` give both kinds of row the stop section's state, or `sideRow` leave its label live, give its
     * pencil `which != WhichTrains.ALL` alone, or leave its names live, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheRowsGrayWithTheirHeadings() throws Exception
    {
        StationSettingsWindow window = listedEverywhere();

        assertTrue(StationDoors.on(window, "station.whichPerSide"), "precondition: lists per side opened unticked");
        assertTrue(allLive(window, ".stop", true) && allLive(window, ".through", true), "precondition: a row is gray");

        StationDoors.press(window, "station.stops");

        assertTrue(allLive(window, ".stop", false), "a stop row takes clicks with Trains can stop here off");
        assertTrue(allLive(window, ".through", true), "a run-through row grayed with Trains can stop here");

        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.runsThrough");

        assertTrue(allLive(window, ".through", false), "a run-through row takes clicks with Trains can pass through off");
        assertTrue(allLive(window, ".stop", true), "a stop row grayed with Trains can pass through");
    }

    /**
     * Unticking a side under May arrive from grays its stop row, label and choice saying why, and keeps its lists; its
     * run-through row stays live, as autonomy still applies it, as do the other side's rows; ticking it again brings the
     * stop row back (FR-291).
     *
     * MUTATION: drop `&& !shut` or `!through &&` from `sideRow`'s refill, or set no tooltip there, and this fails.
     */
    @Test(timeOut = 120000)
    public void testASideTrainsCannotArriveFromGraysItsRows() throws Exception
    {
        StationSettingsWindow window = listedEverywhere();
        String lists = grid();
        String why = TooltipText.wrapped(I18n.f("autosetup.ui.stationWhichSideShut", I18n.t("autosetup.ui.sideW"),
            I18n.t("autosetup.ui.menuArrivalsGroup")));

        assertTrue(allLive(window, ".stop", true) && allLive(window, ".through", true), "precondition: a row is gray");

        StationDoors.press(window, "station.arrive.W");

        assertTrue(Components.onTheEventThread(() -> session.stations().getBarredArrivals(approach).contains(Side.W)),
            "precondition: unticking the west did not bar it");
        assertTrue(rowLive(window, "W", ".stop", false), "the stop row of a side trains cannot arrive from takes clicks");
        assertTrue(rowLive(window, "W", ".through", true), "a barred side's run-through row, which still applies, grayed");
        assertTrue(rowsLive(window, "E", true), "a row of a side trains arrive from grayed");
        assertEquals(grid(), lists, "graying a side's rows changed its lists");
        assertEquals(shown(window, "station.which.W.stop"), I18n.t("autosetup.ui.stationWhichBlack"),
            "a grayed row does not show its list");

        for (String part : new String[] {".stop.label", ".stop", ".through.label", ".through"})
        {
            assertEquals(tip(window, "station.which.W" + part), part.startsWith(".stop") ? why : null,
                part + " of the west says the wrong thing about being gray");
            assertEquals(tip(window, "station.which.E" + part), null, part + " of the east says it is gray");
        }

        StationDoors.press(window, "station.arrive.W");

        assertTrue(rowsLive(window, "W", true), "a side allowed again keeps its rows gray");
        assertEquals(tip(window, "station.which.W.stop.label"), null, "a side allowed again still says why it is gray");
    }

    /** Approach's one list and each run-through row on a list, so every row's pencil is live; the window open. */
    private StationSettingsWindow listedEverywhere() throws Exception
    {
        on(() ->
        {
            session.stations().setWhichTrains(approach, WhichTrains.BLACKLIST, Collections.singletonList(Q));
            for (Side side : new Side[] {Side.W, Side.E})
            {
                session.stations().setWhichTrains(approach, side, true, WhichTrains.BLACKLIST, Collections.singletonList(MX));
            }
        });

        StationSettingsWindow window = opened();

        return window;
    }

    /** Whether both rows of this side are live as wanted. */
    private static boolean rowsLive(StationSettingsWindow window, String side, boolean wanted)
    {
        return rowLive(window, side, ".stop", wanted) && rowLive(window, side, ".through", wanted);
    }

    private static String tip(StationSettingsWindow window, String name)
    {
        return Components.onTheEventThread(() -> Components.named(window, name, JComponent.class).getToolTipText());
    }

    /**
     * On a square never set, the line's X with Yes writes nothing, not even an empty entry for the square, leaves the
     * setup as clean or dirty as it was, and unticks.
     *
     * MUTATION: have the line's reset in `StationSettingsForm.build` clear the lists per side and set All whatever is set, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testTheLinesXOnASquareNeverSetWritesNothing() throws Exception
    {
        assertTrue(Components.onTheEventThread(() -> !session.edits().snapshotSetup().toString().contains("\"" + approach.getPage()
            + ":" + approach.getX() + "," + approach.getY() + "\"")), "precondition: Approach has an entry in the setup");

        String never = setup();
        boolean dirty = Components.onTheEventThread(session::isDirty);
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");
        testStationSettingsWindow.resetAnswered(window, "station.whichSidesReset", I18n.t("ui.yes"));

        assertEquals(setup(), never, "the line's X on a square never set wrote to the setup");
        assertEquals((boolean) Components.onTheEventThread(session::isDirty), dirty,
            "the line's X changed whether the setup is dirty");
        assertFalse(StationDoors.on(window, "station.whichPerSide"), "the line's X left the box ticked");
    }

    /**
     * A station trains reach from one side only shows one row under each heading.
     *
     * MUTATION: have `fillSides` build a row for every side of the square, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAOneSidedStationShowsOneRowPerHeading() throws Exception
    {
        TileKey end = Components.onTheEventThread(() -> session.getStore().getNamedTiles().stream()
            .filter(each -> PAGE.equals(each.getPage()) && session.getStore().isStation(each)
                && session.stations().arrivalSides(each).size() == 1).findFirst().orElse(null));

        assertTrue(end != null, "precondition: no station on " + PAGE + " is reached from one side only");

        StationSettingsWindow window = StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)), end);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });
        StationDoors.current(window);
        StationDoors.press(window, "station.whichPerSide");

        for (String kind : new String[] {".stop", ".through"})
        {
            int rows = 0;

            for (Side side : Side.values()) if (showing(window, "station.which." + side.name() + kind)) rows++;

            assertEquals(rows, 1, "a station reached from one side shows " + rows + " " + kind + " rows");
        }
    }

    /** Each heading, then the labels of the rows under it, by name or by bundle key, Advanced open and set per side. */
    private static final String[][] HEADED = {
        {"station.stops", "autosetup.ui.menuAutoDestination", "autosetup.ui.stationMaxLength", "autosetup.ui.menuArrivalsGroup",
            "autosetup.ui.stationExitGuard", "autosetup.ui.stationEntryGuard", "autosetup.ui.stationHome",
            "station.which.W.stop.label", "station.which.E.stop.label"},
        {"station.runsThrough", "station.which.W.through.label", "station.which.E.through.label"},
        {"station.advanced", "autosetup.ui.stationPriority", "autosetup.ui.stationSpeed", "autosetup.ui.stationWhich",
            "autosetup.ui.stationUnavailable"}};

    /**
     * Every row under a heading sits in from the heading's left edge by one step, the same under each heading; the rows
     * above the headings do not (FR-256).
     *
     * MUTATION: drop `indent` from `rowOf` or `sideRow`, or indent every row, and this fails.
     */
    @Test(timeOut = 120000)
    public void testEachHeadingsRowsSitOneStepIn() throws Exception
    {
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");

        int step = bounds(window, "autosetup.ui.menuAutoDestination").x - bounds(window, "station.stops").x;

        // At least StationWindowBase.PAD, the window's margin, so the step reads as one
        assertTrue(step >= 10, "the rows under Trains can stop here sit in by " + step + " px, under the margin's 10");

        for (String[] heading : HEADED)
        {
            for (int i = 1; i < heading.length; i++)
            {
                assertEquals(bounds(window, heading[i]).x - bounds(window, heading[0]).x, step,
                    heading[i] + " does not sit in from " + heading[0] + " by the step");
            }
        }

        for (String above : new String[] {"autosetup.ui.stationName", "autosetup.ui.stationTurning", "autosetup.ui.stationDepart"})
        {
            assertEquals(bounds(window, above).x, bounds(window, "station.stops").x, above + " above the headings sits in");
        }
    }

    /**
     * A hairline in the look and feel's separator color sits between each heading with rows and its rows, across the
     * whole form (FR-256).
     *
     * MUTATION: drop `hairline` from `section`, or its `fill`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAHairlineSitsUnderEachHeadingWithRows() throws Exception
    {
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");

        java.awt.Rectangle form = bounds(window, "station.form");

        for (String[] heading : HEADED)
        {
            java.awt.Rectangle line = bounds(window, heading[0] + "Line");

            assertTrue(bounds(window, heading[0]).getMaxY() <= line.y, "the hairline is not under " + heading[0]);

            for (int i = 1; i < heading.length; i++)
            {
                assertTrue(line.getMaxY() <= bounds(window, heading[i]).y, "the hairline is not over " + heading[i]);
            }

            assertEquals(line.x, form.x, heading[0] + "'s hairline does not start at the form's left edge");
            assertEquals(line.width, form.width, heading[0] + "'s hairline does not span the form");
            assertEquals(Components.onTheEventThread(() -> Components.named(window, heading[0] + "Line",
                java.awt.Component.class).getForeground()), javax.swing.UIManager.getColor("Separator.foreground"),
                heading[0] + "'s hairline is not in the separator color");
        }
    }

    /**
     * A heading with no rows under it has no hairline: Trains can pass through until Different per side is ticked and
     * again once it is unticked, and Advanced folded (FR-256).
     *
     * MUTATION: show `throughLine` whatever `showWhich` is told, or keep the hairline out of Advanced's rows, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testAHeadingWithNoRowsHasNoHairline() throws Exception
    {
        StationSettingsWindow window = opened();

        assertFalse(showing(window, "station.runsThroughLine"), "Trains can pass through has a hairline and no rows");

        StationDoors.press(window, "station.whichPerSide");

        assertTrue(showing(window, "station.runsThroughLine"), "Trains can pass through has rows per side and no hairline");

        StationDoors.press(window, "station.whichPerSide");

        assertFalse(showing(window, "station.runsThroughLine"), "unticked, Trains can pass through keeps its hairline");
        assertTrue(showing(window, "station.advancedLine"), "open, Advanced has no hairline");

        StationDoors.press(window, "station.advanced");

        assertFalse(showing(window, "station.advancedLine"), "folded, Advanced keeps its hairline");
    }

    /**
     * Every row under a heading wears an (i) with something to say, on its line right of its label: the rows per side
     * too, as every other row of their headings does (UI-standards).
     *
     * MUTATION: pass `sideRow`'s mark to `formRow` as null again, or leave it out of `sideRows`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testEveryRowUnderAHeadingWearsAnInfoMark() throws Exception
    {
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");

        List<javax.swing.JLabel> marks = Components.all(window, javax.swing.JLabel.class,
            l -> l.getIcon() == org.traincontrol.gui.widgets.InfoMark.icon() && l.isShowing());
        List<String> bare = new java.util.ArrayList<>();

        for (String[] heading : HEADED)
        {
            for (int i = 1; i < heading.length; i++)
            {
                java.awt.Rectangle label = bounds(window, heading[i]);

                if (Components.onTheEventThread(() -> marks.stream().noneMatch(mark ->
                {
                    java.awt.Rectangle at = javax.swing.SwingUtilities.convertRectangle(mark.getParent(), mark.getBounds(), window);

                    return at.x >= label.getMaxX() && at.getCenterY() >= label.y && at.getCenterY() <= label.getMaxY()
                        && mark.getToolTipText() != null && !mark.getToolTipText().isEmpty();
                }))) bare.add(heading[i]);
            }
        }

        assertTrue(bare.isEmpty(), "rows with no (i), or one that says nothing: " + bare);

        // Unticked, the rows per side go with their marks: no (i) is left on a line of its own
        StationDoors.press(window, "station.whichPerSide");

        assertEquals((long) Components.onTheEventThread(() ->
        {
            java.awt.Container form = Components.named(window, "station.form", java.awt.Container.class);
            java.awt.GridBagLayout grid = (java.awt.GridBagLayout) form.getLayout();
            List<java.awt.Component> parts = java.util.Arrays.asList(form.getComponents());

            return parts.stream().filter(mark -> mark.isVisible() && marks.contains(mark) && parts.stream().noneMatch(other ->
                other != mark && other.isVisible() && grid.getConstraints(other).gridy == grid.getConstraints(mark).gridy))
                .count();
        }), 0L, "(i) marks left alone on their lines once unticked");
    }

    /** A part's bounds in the window: a showing label by its bundle key, or a part by its name. */
    private static java.awt.Rectangle bounds(StationSettingsWindow window, String keyOrName)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Component part = keyOrName.startsWith("station.")
                ? Components.named(window, keyOrName, java.awt.Component.class)
                : Components.find(window, javax.swing.JLabel.class, l -> l.isShowing() && I18n.t(keyOrName).equals(l.getText()));

            assertTrue(part != null && part.isShowing(), keyOrName + " does not show");

            return javax.swing.SwingUtilities.convertRectangle(part.getParent(), part.getBounds(), window);
        });
    }

    /** Whether every row of this kind (".stop" or ".through") is live as wanted: its label, choice, pencil and names. */
    private static boolean allLive(StationSettingsWindow window, String kind, boolean wanted)
    {
        return rowLive(window, "W", kind, wanted) && rowLive(window, "E", kind, wanted);
    }

    private static boolean rowLive(StationSettingsWindow window, String side, String kind, boolean wanted)
    {
        for (String part : new String[] {".label", "", ".choose", ".names"})
        {
            if (StationDoors.live(window, "station.which." + side + kind + part) != wanted) return false;
        }

        return true;
    }

    /** Where a named part's top edge is in the window. */
    private static int top(StationSettingsWindow window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Component part = Components.named(window, name, java.awt.Component.class);

            return javax.swing.SwingUtilities.convertPoint(part.getParent(), part.getLocation(), window).y;
        });
    }

    /**
     * The user's St31Apost rule set from the window: Changing direction May, Per side..., then from the west a whitelist
     * of nobody to stop, from the east only Q to stop and only MX 26 to run through.  The setup holds the grid, and the
     * railway built from it lets Q run west to east but only MX 26 east to west.  With Q at home there, a Stop cell
     * keeping Q out asks about the home, as the one list does; a Run through cell, whose list or choice keeps Q out, asks
     * nothing.
     *
     * MUTATION: have `pressCell` prompt for the square's one list (a null side), and this fails; drop `!through` from
     * `EditorPrompts.promptTrainList` or from `AutonomyEditorPanel.setWhichTrains`, and Run through asks about the home.
     */
    @Test(timeOut = 180000)
    public void testTheSt31RuleSetFromTheWindowRoutes() throws Exception
    {
        on(() -> session.stations().setPointProperty(approach, "home", Q));

        StationSettingsWindow window = opened();
        String white = I18n.t("autosetup.ui.stationWhichWhite");

        StationDoors.press(window, "station.turnMay");
        StationDoors.press(window, "station.whichPerSide");

        assertEquals(StationDoors.pickAndAnswer(window, "station.which.W.stop", white, message -> StationDoors.choosing()).size(),
            2, "a Stop cell keeping Q out did not ask about its home");
        StationDoors.pickAndAnswer(window, "station.which.E.stop", white, message -> StationDoors.choosing(Q));
        assertEquals(StationDoors.pickAndAnswer(window, "station.which.E.through", white, message -> StationDoors.choosing(MX))
            .size(), 1, "a Run through cell's list asked about the home");
        StationDoors.pick(window, "station.which.E.through", I18n.t("autosetup.ui.stationWhichAll"));
        assertEquals(StationDoors.pickAndAnswer(window, "station.which.E.through", white, message -> Answering.pressAt(0)),
            Collections.emptyList(), "a Run through cell's choice asked about the home");

        on(() ->
        {
            assertEquals(session.stations().getTrainList(approach, Side.W, false), Collections.emptyList(), "from the west somebody stops");
            assertEquals(session.stations().getWhichTrains(approach, Side.W, false), WhichTrains.WHITELIST, "from the west all may stop");
            assertEquals(session.stations().getTrainList(approach, Side.E, false), Collections.singletonList(Q), "from the east, Stop");
            assertEquals(session.stations().getTrainList(approach, Side.E, true), Collections.singletonList(MX), "from the east, Run through");
            assertEquals(session.stations().getWhichTrains(approach, Side.W, true), WhichTrains.ALL, "from the west, Run through");
        });

        assertTrue(StationDoors.on(window, "station.whichPerSide"), "the box unticked while the lists differ");

        Layout railway = built();
        assertTrue(overApproach(railway, Q, "WestEnd", "MainPlatform"), "Q may not run west to east over Approach");
        assertTrue(overApproach(railway, MX, "MainPlatform", "WestEnd"), "MX 26 may not run east to west over Approach");
        assertFalse(overApproach(railway, Q, "MainPlatform", "WestEnd"),
            "Q runs east to west over Approach, whose Run through from the east names only MX 26");
    }

    /**
     * Lists per side set back to agree save as before them, key for key: only the one list's keys.  The rows stay while
     * the box is ticked; unticked, the one row reads the one list.
     *
     * MUTATION: have `SetupStations.storeGrid` keep the grid when its cells agree, or have `fill` untick the box once
     * the lists agree, and this fails.
     */
    @Test(timeOut = 120000)
    public void testCellsSetBackToAgreeFoldTheGridAndSaveAsBefore() throws Exception
    {
        on(() -> session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(Q)));

        String before = setup();
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");
        StationDoors.pickAndAnswer(window, "station.which.E.through", I18n.t("autosetup.ui.stationWhichWhite"),
            message -> StationDoors.choosing(MX));

        assertTrue(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(approach)), "precondition: no grid was written");

        StationDoors.pick(window, "station.which.E.through", I18n.t("autosetup.ui.stationWhichAll"));

        assertFalse(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(approach)), "cells that agree kept the grid");
        assertEquals(setup(), before, "cells set back to agree saved differently");
        assertTrue(StationDoors.on(window, "station.whichPerSide") && showing(window, "station.which.E.through"),
            "the rows per side went under a press");

        StationDoors.press(window, "station.whichPerSide");

        assertTrue(showing(window, "station.whichWhite") && StationDoors.on(window, "station.whichWhite"),
            "the row does not read the one list");
    }

    /**
     * A square that is not a station heeds only Run through: its Stop cells gray and its (i) says so, while a Run through
     * cell's pencil sets that cell's list.
     *
     * MUTATION: have `whichCell` count every cell as heeded, or drop the track line from `StationFlyovers.whichBySide`,
     * or have the pencil ask for the one list (a null side), and this fails.
     */
    @Test(timeOut = 120000)
    public void testANonStationGraysItsStopCellsAndThePencilSetsItsCell() throws Exception
    {
        on(() ->
        {
            session.stations().setStopsAndRunsThrough(approach, false, true);
            session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(MX));
        });

        StationSettingsWindow window = opened();

        assertFalse(StationDoors.live(window, "station.which.E.stop"), "a non-station's Stop cell can be set");
        assertTrue(StationDoors.live(window, "station.which.E.through"), "a non-station's Run through cell cannot be set");
        assertTrue(Components.onTheEventThread(() -> window.flyoverForTest("which"))
            .contains(I18n.t("autosetup.ui.flyWhichBySideTrack")), "the (i) does not say only Run through applies");

        StationDoors.press(window, "station.which.E.through.choose", message -> StationDoors.choosing(Q, MX));

        on(() -> assertEquals(new java.util.HashSet<>(session.stations().getTrainList(approach, Side.E, true)),
            new java.util.HashSet<>(java.util.Arrays.asList(Q, MX)), "the pencil did not set the cell's list"));
        on(() -> assertEquals(session.stations().getWhichTrains(approach, Side.W, true), WhichTrains.ALL, "the pencil set another cell"));
    }

    /**
     * Every Stop cell set one by one to the same list, a list unlike the square's old one, folds the grid into the one
     * row, the old keys hold the new list only, and the railway built from them lets Q stop and refuses MX 26.
     *
     * MUTATION: drop the `LIST_KEYS` loop for a uniform grid from `SetupStations.storeGrid`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testEveryStopCellSetToOneListSavesThatListInTheOldKeys() throws Exception
    {
        on(() -> session.stations().setWhichTrains(approach, WhichTrains.WHITELIST, Collections.singletonList(MX)));

        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.whichPerSide");
        StationDoors.press(window, "station.which.W.stop.choose", message -> StationDoors.choosing(Q));

        assertTrue(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(approach)), "precondition: one cell made no grid");

        StationDoors.press(window, "station.which.E.stop.choose", message -> StationDoors.choosing(Q));

        assertFoldedTo(window, Q);
        assertTrue(StationDoors.on(window, "station.whichWhite"), "the row does not read the cells' choice");

        Layout railway = built();
        assertTrue(stopsAtApproach(railway, Q), "Q may not stop at Approach");
        assertFalse(stopsAtApproach(railway, MX), "MX 26 stops at Approach, whose cells name only Q");
    }

    /**
     * A kind change leaves the grid as it is, so ticking Trains can stop here off and on again loses no cell: the Stop
     * cells and the Run through restriction come back as they were.
     *
     * MUTATION: store `gridOf` again at the end of `SetupStations.setStopsAndRunsThrough`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testChangingTheKindLeavesTheGridAlone() throws Exception
    {
        on(() ->
        {
            session.stations().setWhichTrains(approach, Side.W, true, WhichTrains.WHITELIST, Collections.singletonList(MX));
            session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(MX));
            session.stations().setWhichTrains(approach, Side.E, false, WhichTrains.WHITELIST, Collections.singletonList(Q));
        });

        String before = grid();
        StationSettingsWindow window = opened();

        StationDoors.press(window, "station.stops");
        StationDoors.press(window, "station.stops");

        assertEquals(grid(), before,
            "unticking and reticking Trains can stop here changed the grid");
    }

    /**
     * The editor's undo shows in Station Settings open on the square (OB-533): a row per side set to All goes back to
     * its list, its names with it.
     *
     * MUTATION: drop `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUndoOfACellShowsInItsRow() throws Exception
    {
        StationSettingsWindow window = editedThenUndone(SET_TO_ALL);

        assertEquals(shown(window, CELL), I18n.t("autosetup.ui.stationWhichWhite"),
            "the row does not read the undone kind");
        assertEquals(StationDoors.text(window, CELL + ".names"), MX, "the row does not name the undone list's trains");
    }

    /**
     * And undoing Different per side unticked with Yes ticks it again over the lists per side it brought back.
     *
     * MUTATION: drop `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testUndoOfAnUntickShowsTheRowsPerSide() throws Exception
    {
        StationSettingsWindow window = editedThenUndone(UNTICK);

        assertTrue(StationDoors.on(window, "station.whichPerSide"), "the undo left Different per side unticked");
        assertTrue(showing(window, CELL), "the undo left the rows per side hidden");
        assertEquals(StationDoors.text(window, CELL + ".names"), MX, "the row does not name the undone list's trains");
    }

    /**
     * The redo shows too: the cell's All, the lists agreeing again, on the one row.
     *
     * MUTATION: drop `setupPutBack` from `LayoutEditorUndo.show`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testRedoOfACellShowsInTheWindow() throws Exception
    {
        StationSettingsWindow window = editedThenUndone(SET_TO_ALL);

        redone(window);

        assertTrue(showing(window, "station.whichAll") && StationDoors.on(window, "station.whichAll"),
            "the window does not read the redone list");
    }

    /**
     * And the redo of the untick unticks the box and hides the rows per side, though the undo had ticked it.
     *
     * MUTATION: drop the `perSideAsked` reset from `AutonomyEditorPanel.setupPutBack`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testRedoOfAnUntickHidesTheRowsPerSide() throws Exception
    {
        StationSettingsWindow window = editedThenUndone(UNTICK);

        redone(window);

        assertFalse(StationDoors.on(window, "station.whichPerSide"), "the redo left Different per side ticked");
        assertFalse(showing(window, CELL), "the redo left the rows per side showing");
    }

    private static final String CELL = "station.which.E.through";

    private static final Edit SET_TO_ALL = each -> StationDoors.pick(each, CELL,
        I18n.t("autosetup.ui.stationWhichAll"));
    private static final Edit UNTICK = each -> testStationSettingsWindow.resetAnswered(each, "station.whichPerSide",
        I18n.t("ui.yes"));

    private interface Edit
    {
        void on(StationSettingsWindow window) throws Exception;
    }

    /** Approach's east run-through row on a list, the window open; an undo point, the edit, then the editor's undo. */
    private StationSettingsWindow editedThenUndone(Edit edit) throws Exception
    {
        on(() -> session.stations().setWhichTrains(approach, Side.E, true, WhichTrains.WHITELIST, Collections.singletonList(MX)));

        StationSettingsWindow window = opened();
        java.lang.reflect.Method snapshot = support.Reflect.method(LayoutEditor.class, "snapshotLayout");

        Components.onTheEventThread(() -> snapshot.invoke(editor));
        edit.on(window);

        assertFalse(Components.onTheEventThread(() -> session.stations().hasTrainsBySide(approach)),
            "precondition: the edit kept the lists per side");

        Components.onTheEventThread(() -> { editor.undo(); return null; });
        Components.settle();
        StationDoors.current(window);

        return window;
    }

    /** Read again as a press would, so only the redo can change it, then the editor's redo. */
    private void redone(StationSettingsWindow window) throws Exception
    {
        assertTrue(StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)), approach) == window
            && StationDoors.on(window, "station.whichPerSide"), "precondition: the undo did not tick the box");

        Components.onTheEventThread(() -> { editor.redo(); return null; });
        Components.settle();
        StationDoors.current(window);
    }

    private String grid()
    {
        String[] out = new String[1];
        on(() -> out[0] = String.valueOf(session.stations().getPointProperty(approach, Point.TRAINS_BY_SIDE)));

        return out[0];
    }

    /** The grid is gone and the one list, in the old keys, is this train alone. */
    private void assertFoldedTo(StationSettingsWindow window, String train)
    {
        on(() ->
        {
            assertFalse(session.stations().hasTrainsBySide(approach), "cells that agree kept the grid");
            assertEquals(session.stations().getTrainList(approach), Collections.singletonList(train), "the one list is not the cells'");
            assertEquals(session.stations().getPointProperty(approach, "excludedLocs").toString(), "[\"" + train + "\"]", "the old keys");
        });
    }

    /** The railway the setup builds, which must be valid. */
    private static Layout built()
    {
        Layout railway = Layout.fromJSON(Components.onTheEventThread(session::buildConfiguration), frozen.model);

        assertTrue(railway.isValid(), "the setup does not build: " + Layout.getLastError());

        return railway;
    }

    /** Whether the built railway lets this train stop on any copy of Approach. */
    private static boolean stopsAtApproach(Layout railway, String train)
    {
        Locomotive loc = frozen.model.getLocByName(train);

        return session.getStationIndex().pointNamesAt(approach).stream().anyMatch(name -> !railway.getPoint(name).excludes(loc));
    }

    /** Whether this train, standing at `from`, has a trip to `to` over Approach. */
    private static boolean overApproach(Layout railway, String train, String from, String to)
    {
        Locomotive loc = frozen.model.getLocByName(train);
        List<String> copies = session.getStationIndex().pointNamesAt(approach);

        for (Point each : railway.getPoints()) if (each.getCurrentLocomotive() != null) each.setLocomotive(null);

        railway.getPoint(from).setLocomotive(loc);

        for (List<Edge> path : railway.getPossiblePaths(loc, false))
        {
            boolean over = path.stream().anyMatch(e -> copies.contains(e.getEnd().getName()));

            if (over && to.equals(path.get(path.size() - 1).getEnd().getName())) return true;
        }

        return false;
    }

    private StationSettingsWindow opened() throws Exception
    {
        AutonomyEditorPanel panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
        StationSettingsWindow window = StationDoors.open(panel, approach);

        Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });

        StationDoors.current(window);

        return window;
    }

    private static void on(Runnable change)
    {
        Components.onTheEventThread(() -> { change.run(); return null; });
    }

    /** The setup with a point holding nothing dropped: the build reads it as a square never set. */
    private static String setupRead()
    {
        return Components.onTheEventThread(() ->
        {
            org.json.JSONObject setup = new org.json.JSONObject(session.edits().snapshotSetup().toString());
            org.json.JSONObject all = setup.getJSONObject("configurations");

            for (String each : all.keySet())
            {
                org.json.JSONObject points = all.getJSONObject(each).getJSONObject("points");

                for (String name : new java.util.ArrayList<>(points.keySet())) if (points.getJSONObject(name).length() == 0) points.remove(name);
            }

            return setup.toString();
        });
    }

    private static String setup()
    {
        return Components.onTheEventThread(() -> session.edits().snapshotSetup().toString());
    }

    private static Object shown(java.awt.Component window, String name)
    {
        JComboBox<?> list = StationDoors.part(window, name, JComboBox.class);

        return Components.onTheEventThread(list::getSelectedItem);
    }

    private static boolean showing(java.awt.Component window, String name)
    {
        return Components.onTheEventThread(() ->
        {
            JComponent part = Components.named(window, name, JComponent.class);

            return part != null && part.isShowing();
        });
    }
}
