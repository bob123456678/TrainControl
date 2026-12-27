package regression;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.LayoutPageEdit;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.Display;
import static support.LayoutSandbox.pagesIn;
import support.LayoutSandbox;
import support.MainWindow;
import support.Reflect;
import support.SourceOf;
import support.Teardown;
import support.TestStation;
import support.Trees;

/**
 * What a run did is folded into the setup BEFORE the editor snapshots it, not after (OB-144).
 *
 * Adam, filed as critical: "from current config, run EN57-203 from BottomSecondary to BottomMainC.
 * Then, switch to track diagram page 2, click edit and save. EN57-203 is now back at BottomSecondary."
 *
 * **This is the rename-path loss again, through a different door.** The rename door was fixed by an ORDER - capture
 * the running layout into the setup before the gesture that rekeys it - and the editor door was never
 * given the same treatment. The mechanism is identical and so is the consequence:
 *
 * 1. A run moves a locomotive. Where it ended up lives in `Point.currentLoc` and nowhere else;
 *    `captureFromLayout` is the only thing that folds it into the setup, and stopping autonomy is not
 *    one of its callers.
 * 2. The editor opens and snapshots the setup - which still says where the train started.
 * 3. Save writes that snapshot's descendant back to `configuration-&lt;name&gt;.json`.
 * 4. Closing calls `rebuildRunningLayoutFromSetup`, which loads with `captureRunningState` false and
 *    regenerates every placement from the file.
 * 5. `Layout.fromJSON` reads `loc` and calls `setLocomotive`. The train is back where it started.
 *
 * Step 4's comment is where the reasoning went wrong: "the setup is the newer of the two by
 * definition". It is newer than the setup WAS. It is older than the running layout, and that is the
 * comparison that decides whether a train teleports.
 *
 * **Why this is worse than losing a setting.** Occupancy is derived from placements - `isOccupied` is
 * `currentLoc != null` and `isPathClear` never consults the s88 - so after the teleport the model
 * believes a block is free that has a train standing in it, and Start can route another one into it.
 *
 * **What this test can and cannot do.** It cannot press Save; that lives in a window. So it performs
 * the same five steps in the same order and shows that the ORDER is the whole difference:
 * capture-then-edit keeps the run, edit-without-capturing loses it. Both orders in one test, because
 * either alone is a statement about one arrangement - together they say the difference is the order
 * and nothing else. `testTheWindowCapturesBeforeItOpensTheEditor` then checks that the window actually
 * asks for the first one, which is a separate claim from the rule being right.
 *
 * **The rename door.** A rename triggers the diagram-edit capture, and the session refuses a capture while its pages
 * are stale: run, stop, rename a page, and every placement the run produced is discarded on every page.  Its fix is
 * the same ORDER (capture while the naming and the store still agree, and let `renamePage` carry the captured entries
 * across), proved the same way, and `testTheWindowCallsThemInThatOrder` checks that the window follows it.
 */
public class testARunSurvivesADiagramEdit
{
    private static MarklinControlStation model;

    private static LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // BEFORE the model, not after it (OB-111).
        //
        // `init` reads the machine-global layout preference and loads whatever it names, which on
        // Adam's machine is his real railway. This class did not have it on its first run and the
        // ratchet in testSwitchingToACentralStationLayout caught it as the 57th such class - which is
        // the guard doing exactly its job, and the reason the answer is a sandbox rather than a bigger
        // number. The fixture this test actually reads is a temp copy of test/test_layout made below; the
        // sandbox is about what `init` opens behind it.
        sandbox = LayoutSandbox.open();

        model = TestStation.simulated();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (model != null) model.clearAutoLayout();

        Teardown.close(sandbox, model);
    }

    /**
     * Capturing before the editor opens keeps what the run did; not capturing loses it.
     */
    @Test
    public void testTheOrderOfTheCaptureDecidesWhetherTheRunSurvives() throws Exception
    {
        assertEquals(runThenEdit(true), "kept",
            "capturing BEFORE the editor snapshots the setup lost the run's placement anyway, so the "
            + "fix for OB-144 does not work: opening the setup editor after a run and pressing Save "
            + "still puts every train back where it started");

        assertEquals(runThenEdit(false), "lost",
            "NOT capturing kept the run's placement, which would mean this test is not reproducing "
            + "OB-144 at all - and then the assertion above proves nothing.  Either something else "
            + "now folds the running layout into the setup, or the fixture stopped modelling a run");
    }

    /**
     * Capturing before a page rename keeps what the run did; capturing afterwards loses it. Both orders in one test on
     * purpose: together they say the difference is the order and nothing else.
     */
    @Test
    public void testTheOrderOfTheCaptureAroundARenameDecidesWhetherTheRunSurvives() throws Exception
    {
        assertEquals(runThenRename(true), "kept",
            "capturing BEFORE the rename lost what the run did anyway, so the fix for DW-A1 does not "
            + "work and a rename after a run still discards every placement it produced");

        assertEquals(runThenRename(false), "lost",
            "capturing AFTER the rename kept the run's placement, which would mean this test is not "
            + "reproducing DW-A1 at all - and then the assertion above proves nothing.  Either the "
            + "refusal has gone, or the fixture stopped modelling a run");
    }

    /**
     * The window itself calls `captureRunningLayout()` before it renames the page. The test above drives both orders
     * itself, so it says nothing about which order `TrainControlUI` asks for; this reads
     * `duplicateOrRenameCurrentLayout`, bounded to the method's own body, and checks the one line whose position is the
     * whole fix. Both terms are proved present before they are compared, since an absent term's index is -1, less than
     * every real one.
     *
     * MUTATION this catches: move `captureRunningLayout();` below the `renameOrDuplicate(...)` call. Both substrings
     * are still present, so only the ordering assertion goes red; delete either line instead and the presence asserts
     * catch it.
     */
    @Test
    public void testTheWindowCallsThemInThatOrder() throws Exception
    {
        String body = SourceOf.declaration("    public void duplicateOrRenameCurrentLayout(");

        int captured = body.indexOf("captureRunningLayout();");
        int renamed = body.indexOf("renameOrDuplicate(");

        assertTrue(captured >= 0,
            "captureRunningLayout() is no longer called from duplicateOrRenameCurrentLayout - DW-A1 is "
            + "back, because nothing folds the run's placements into the configuration before the "
            + "rename rekeys it");

        assertTrue(renamed >= 0,
            "renameOrDuplicate( is no longer called from duplicateOrRenameCurrentLayout - the scan "
            + "needs updating for whatever replaced it");

        assertTrue(captured < renamed,
            "captureRunningLayout() no longer runs before renameOrDuplicate() in the window - which is "
            + "exactly DW-A1: the store is rekeyed by the rename before the run's placements are "
            + "folded in, and they are discarded on every page, not only the one being renamed");
    }

    /**
     * The window captures the running layout before it constructs the editor.
     *
     * The test above proves the RULE. It drives both orders itself, so it says nothing about which one
     * `TrainControlUI` asks for - and the editor takes its undo point inside its own constructor, so
     * "before the editor is constructed" is the last moment the capture can happen at all.
     *
     * Bounded to `openLayoutEditor`'s body. Both terms are proved present before they are compared,
     * because an absent term's index is -1, which is less than every real one and would make a
     * reversed call pass silently - the vacuous-ordering-scan failure.
     *
     * MUTATION this catches: move the `foldWhatChanged();` call, which calls `captureRunningLayout()`, below
     * `new LayoutEditor(`. Both substrings are still present, so only the ordering assertion goes red. Deleting either line
     * instead is what the presence assertions catch.
     */
    @Test
    public void testTheWindowCapturesBeforeItOpensTheEditor() throws Exception
    {
        // The private overload with the outline parameter is the one that does the work; the shorter ones delegate to it.
        // Anchored on its first two lines, through the `remember,` the window's private overload ends on: the rest of a
        // wrapped signature is a formatting decision.
        String body = SourceOf.declaration("private void openLayoutEditor(String page, Boolean autonomy,"
            + "\n        final TileGraph.TileKey reveal, boolean remember,");

        int captured = body.indexOf("foldWhatChanged();");
        int opened = body.indexOf("new LayoutEditor(");

        assertTrue(captured >= 0 && SourceOf.declaration("private void foldWhatChanged(").contains("captureRunningLayout();"),
            "captureRunningLayout() is no longer called from openLayoutEditor - OB-144 is back, "
            + "because nothing folds the run's placements into the setup before the editor snapshots "
            + "it, and Save then writes the pre-run placements back over them");

        assertTrue(opened >= 0,
            "new LayoutEditor( is no longer constructed in openLayoutEditor - the scan needs updating "
            + "for whatever replaced it");

        assertTrue(captured < opened,
            "captureRunningLayout() no longer runs before the editor is constructed - which is exactly "
            + "OB-144: the editor takes its undo point in its own constructor, so a capture after that "
            + "is too late, and every train goes back to where it stood before the run");
    }

    // What aRun leaves for the gesture that follows it.
    private File folder;
    private List<LayoutDiagram> pages;
    private AutonomySession session;
    private String active;
    private Layout layout;
    private String movedName;
    private String destination;

    /**
     * A working copy loaded into the running layout and a run modeled in the only part of it that matters here: a
     * train ends up somewhere it did not start, and the layout is stopped.
     */
    private void aRun(String prefix, String stoppedBefore) throws Exception
    {
        folder = aWorkingCopy(prefix);
        pages = pagesIn(model, folder);

        session = new AutonomySession(folder);
        session.open(pages);

        active = session.getStore().getActiveConfiguration();

        assertNotNull(active, "the sample setup has no active configuration");

        // The running layout, as loading a configuration builds it.
        model.parseAuto(session.buildConfiguration());

        layout = model.getAutoLayout();

        assertNotNull(layout, "the configuration did not build");

        // Moving the locomotive between two Points is what a completed path leaves behind.
        Point from = occupiedPoint(layout);

        assertNotNull(from, "no locomotive is placed in this configuration, so no run can be modelled");

        Point to = emptyPoint(layout);

        assertNotNull(to, "every point is occupied, so there is nowhere for a train to have gone");

        movedName = from.getCurrentLocomotive().getName();
        destination = to.getName();
        to.setLocomotive(leave(from));

        assertFalse(layout.isRunning(), "the fixture must be stopped before " + stoppedBefore);
    }

    /**
     * A run, a stop, an editor opened and saved - with or without the capture that precedes it.
     *
     * @param captureFirst true to fold the run in before the editor snapshots, as the window now does
     * @return "kept" if the run's placement survived the rebuild, "lost" otherwise
     */
    private String runThenEdit(boolean captureFirst) throws Exception
    {
        aRun("tc-run-edit", "an editor may open");

        // THE CAPTURE, or its absence.  This is the whole variable.
        if (captureFirst)
        {
            session.fold().captureFromLayout(layout.toJSON(), active);
            session.saveWithoutReconciling();
        }

        // THE EDITOR OPENING.  Its constructor snapshots the setup for Cancel to restore; whatever the
        // setup says at this instant is what Save will eventually write.
        JSONObject asOpened = session.edits().snapshotSetup();

        assertNotNull(asOpened, "the editor's undo point is empty, so this is not modelling an open");

        // THE SAVE, with no edit made at all - which is enough, and is what Adam did.
        session.save();

        // THE CLOSE, which is rebuildRunningLayoutFromSetup: load without capturing, and regenerate
        // every placement from the file.
        model.parseAuto(session.buildConfiguration());

        Layout rebuilt = model.getAutoLayout();
        assertNotNull(rebuilt, "the configuration did not rebuild after the save");

        return destination.equals(nameOf(whereItStands(rebuilt, movedName))) ? "kept" : "lost";
    }

    /**
     * A run, a stop, and a rename, with the capture on whichever side of the rename is asked for; "kept" if the run's
     * placement survived into the reloaded setup, "lost" otherwise.
     */
    private String runThenRename(boolean captureFirst) throws Exception
    {
        aRun("tc-run-rename", "a rename is allowed");

        String page = aPageWithSettings(session, pages);
        String renamed = page + " Renamed";

        // THE GESTURE, with the capture on one side of it or the other.
        if (captureFirst)
        {
            session.fold().captureFromLayout(layout.toJSON(), active);
            session.saveWithoutReconciling();
        }

        LayoutPageEdit.renameOrDuplicate(namesOf(pages), diagram(pages, page),
            folder.getAbsolutePath(), page, renamed, true, false, false, session, model);

        if (!captureFirst)
        {
            session.fold().captureFromLayout(layout.toJSON(), active);
        }

        session.saveWithoutReconciling();

        // THE LOAD, as a restart would give.
        AutonomySession after = new AutonomySession(folder);

        after.open(pagesIn(model, folder));

        // Did the train end up where the run left it?
        for (Map.Entry<String, String> placed : placements(after).entrySet())
        {
            if (!movedName.equals(placed.getValue())) continue;

            String at = after.stations().pointNameForTile(AutonomyCompanionStore.parseTileKey(placed.getKey()));

            if (destination.equals(at)) return "kept";
        }

        return "lost";
    }

    /**
     * The window's own capture method actually captures, and refuses while trains are moving: `runThenEdit` tests the
     * RULE and `testTheWindowCapturesBeforeItOpensTheEditor` reads the source, but nothing ran `captureRunningLayout`
     * itself.  Both directions, since either alone is satisfiable by a broken method; the "not while running" rule
     * exists because a snapshot of a moving railway is stale when it lands.  Driven by reflection: the doors that call
     * it are dialogs, and this is a claim about the method they share.
     *
     * MUTATION this catches: deleting the `captureFromLayout` call fails the first assertion; deleting
     * `|| this.model.getAutoLayout().isRunning()` from the guard fails the second.
     */
    @Test
    public void testTheWindowsCaptureActuallyCapturesAndStopsWhenTrainsMove() throws Exception
    {
        Display.needed("captureRunningLayout is a method on the window");

        aRun("tc-run-edit", "the window's capture");

        final TrainControlUI ui = Components.onTheEventThread(() -> new TrainControlUI());

        try
        {
            // THE MODEL TOO, which the guard reads first: a bare window has none (setViewListener wires it), and the
            // field is what captureRunningLayout asks, so it is what this sets.
            MainWindow.set(ui, "model", model);
            Reflect.setRun(ui, "autonomySession", session);
            Reflect.setRun(ui, "activeDiagramConfiguration", active);

            AutonomyLifecycle.Main capture = ui;

            capture.captureRunningLayout();

            assertEquals(whereItIsAfterARebuild(), destination,
                "the window's capture did not fold the run into the setup, so the next rebuild puts "
                + "the train back where it started - which is OB-144, through the method every door "
                + "that fixes it calls");

            // and NOT while the railway is moving.  Re-read the layout: whereItIsAfterARebuild calls parseAuto, which
            // REPLACES the Layout object, so a flag set on the old one is invisible to the window and the assertion
            // would pass whatever the guard does.
            Layout current = model.getAutoLayout();

            assertNotNull(current, "the rebuild left no layout");

            Point at = whereItStands(current, movedName);

            assertNotNull(at, "the rebuilt layout has the locomotive nowhere");

            assertEquals(at.getName(), destination,
                "precondition: the rebuild should have it where the capture put it");

            Point moveTo = emptyPoint(current);

            assertNotNull(moveTo, "nowhere left to model a second move");

            String second = moveTo.getName();

            assertNotEquals(second, destination, "the second move has to go somewhere new");

            moveTo.setLocomotive(leave(at));

            setRunning(current, true);

            try
            {
                capture.captureRunningLayout();
            }
            finally
            {
                setRunning(current, false);
            }

            assertEquals(whereItIsAfterARebuild(), destination,
                "the capture ran while autonomy was going.  A snapshot of a moving railway is a "
                + "snapshot of a state that is not true by the time it lands, which is why the guard "
                + "is there");
        }
        finally
        {
            Components.run(ui::dispose);
        }
    }

    /** Where the setup says the train is, asked as the editor's close asks it, by a rebuild: the point's name, or null. */
    private String whereItIsAfterARebuild() throws Exception
    {
        model.parseAuto(session.buildConfiguration());

        Layout rebuilt = model.getAutoLayout();

        assertNotNull(rebuilt, "the configuration did not rebuild");

        return nameOf(whereItStands(rebuilt, movedName));
    }

    /** Turns the layout's running flag, which has no setter: the dispatch loop sets it. */
    private static void setRunning(Layout layout, boolean running) throws Exception
    {
        Reflect.set(Layout.class, layout, "running", running);
    }

    // the running layout

    /** The point this train stands on, or null. */
    private static Point whereItStands(Layout layout, String train)
    {
        for (Point point : layout.getPoints())
        {
            if (point.getCurrentLocomotive() != null && train.equals(point.getCurrentLocomotive().getName())) return point;
        }

        return null;
    }

    private static String nameOf(Point point)
    {
        return point == null ? null : point.getName();
    }

    /** Takes the train off this point, as a path that has moved on does; the train. */
    private static Locomotive leave(Point point)
    {
        Locomotive leaving = point.getCurrentLocomotive();

        point.setLocomotive(null);

        return leaving;
    }

    private static Point occupiedPoint(
        Layout layout)
    {
        for (Point point : layout.getPoints())
        {
            if (point.isOccupied() && point.getCurrentLocomotive() != null) return point;
        }

        return null;
    }

    private static Point emptyPoint(
        Layout layout)
    {
        for (Point point : layout.getPoints())
        {
            if (point.isDestination() && !point.isOccupied()) return point;
        }

        return null;
    }

    // the setup

    private static Map<String, String> placements(AutonomySession session)
    {
        Map<String, String> out = new LinkedHashMap<>();

        String active = session.getStore().getActiveConfiguration();

        if (active == null) return out;

        JSONObject configuration = session.getStore().getConfiguration(active);

        if (configuration == null || !configuration.has("points")) return out;

        JSONObject points = configuration.getJSONObject("points");

        for (String key : points.keySet())
        {
            JSONObject extras = points.optJSONObject(key);

            if (extras == null) continue;

            JSONObject standing = extras.optJSONObject("loc");

            if (standing == null) continue;

            if (!standing.optString("name", "").trim().isEmpty())
            {
                out.put(key, standing.optString("name"));
            }
        }

        return out;
    }

    private static String aPageWithSettings(AutonomySession session, List<LayoutDiagram> pages)
    {
        String best = null;
        int most = 0;

        for (LayoutDiagram diagram : pages)
        {
            int count = 0;

            for (String key : placements(session).keySet())
            {
                if (key.startsWith(diagram.getName() + ":")) count++;
            }

            if (count > most)
            {
                most = count;
                best = diagram.getName();
            }
        }

        assertNotNull(best, "no page carries a placement");

        return best;
    }

    private static List<String> namesOf(List<LayoutDiagram> pages)
    {
        List<String> names = new ArrayList<>();

        for (LayoutDiagram one : pages) names.add(one.getName());

        return names;
    }

    private static LayoutDiagram diagram(List<LayoutDiagram> pages, String name)
    {
        for (LayoutDiagram one : pages)
        {
            if (name.equals(one.getName())) return one;
        }

        fail("no page called " + name);

        return null;
    }

    // the fixture

    private static File aWorkingCopy(String prefix) throws Exception
    {
        File from = new File(System.getProperty("user.dir"), "test/test_layout");

        assertTrue(from.isDirectory(), "sample layout not found");

        File temp = File.createTempFile(prefix, "");

        assertTrue(temp.delete(), "making room for a directory of the same name");

        Trees.copyForTheRun(from, temp);

        temp.deleteOnExit();

        return temp;
    }
}
