package regression;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import support.DiskState;
import support.SourceOf;

/**
 * Every door from a user-interface class onto the railway's monitor is written down here (OB-192): `Layout`'s
 * `synchronized` methods take the one monitor a driving thread holds for a whole dispatch, so a call from the event
 * thread freezes the window.
 *
 * An INVENTORY, not a proof: every call from a user-interface class to one of these methods must appear in the list
 * below, saying `OFF THE EVENT THREAD` with the thread named, or `ON THE EVENT THREAD` with the reason
 * (`testEveryAllowanceSaysWhichThreadItIsOn` holds that shape).  `testTheDiagramRefreshDoesNotWaitOnTheRailway`
 * MEASURES the two doors that matter most.
 *
 * MUTATION: put `layout.getPossiblePaths(locomotive, true)` back in
 * `DiagramAutonomyContextMenu`'s constructor, or `isChoosableByAutonomy` back in
 * `TrainControlUI.captionIsActive`, and `testEveryDoorOntoTheRailwaysMonitorIsWrittenDown` fails.
 *
 * @author Adam
 */
public class testNothingOnTheEventThreadTakesTheRailwaysMonitor
{
    /** The railway, whose monitor this is about. */
    private static final String LAYOUT = "public class Layout\n";

    /** Its parts: locks, journeys, timetable run and run control, whose `synchronized (owner)` takes the same monitor. */
    private static final String[] ITS_PARTS = {"public final class PathLocks\n", "public final class Journeys\n",
        "public final class TimetableRun\n", "public final class RunControl\n"};

    /**
     * The packages that draw the application: `gui` is where the event thread lives, and `automationui` is included
     * because the window asks the session constantly and from the event thread.
     */
    private static final String[] SURFACES =
    {
        "src/org/traincontrol/gui/",
        "src/org/traincontrol/automationui/"
    };

    /**
     * Methods that are not themselves `synchronized` but reach one, so a call to them is a door too (OB-192).  The
     * scanner reads `synchronized` METHOD DECLARATIONS, so it cannot see a `synchronized (this)` block or a call; this
     * list cannot be derived from the source (it would need a call graph), so it grows by hand.
     */
    private static final String[] REACHES_THE_MONITOR =
    {
        "triageReturnToHome",

        // Reached through isPathClear and configureAndLockPath, and held for a whole dispatch.
        "executePath", "executeTimetable", "runLocomotives",

        // Reached through executePath: a hand send, marked as one for the cap on trains out
        "executePathByHand",

        // `synchronized (this)` blocks, which the declaration scanner above cannot see.
        "configureAndLockPath", "getPathValidationFailureCount", "hasShownPathValidationAlert",

        // Reached through putTheTrainsBack and moveLocomotive, on the railway that is running
        "standTheTrainsBack",

        // Reads the railway with toJSON, for a fold
        "settingsAtRest"
    };

    /** Classes whose constructor reaches the monitor, so `new X(` is a door too, kept by hand as the list above. */
    private static final String[] CONSTRUCTED_ON_THE_MONITOR =
    {
        // Asks both tiers of `explainDestinationsGrouped` and `explainCannotStart` (FR-221)
        "DestinationTable"
    };

    /**
     * Every door, and what makes it acceptable.  Keyed `File.java#member`; the value must begin `OFF THE EVENT THREAD:
     * ` or `ON THE EVENT THREAD: `.
     */
    private static final Map<String, String> ALLOWED = new LinkedHashMap<>();

    static
    {
        // ------------------------------------------------------------ off the event thread

        // ------------------------------------------------------- the five dispatch doors
        // These reach the monitor through `isPathClear` and `configureAndLockPath`; `executePath` holds it for a whole
        // dispatch, across a CONFIGURE_SLEEP per accessory of the path: on the event thread that is OB-192 exactly.
        ALLOWED.put("TrainControlUI.java#sendATrainByHand",
            "OFF THE EVENT THREAD: the one door both hand doors send through (2026-09-29) dispatches the run on"
            + " a `new Thread`, and a refusal is put back on the event thread with invokeLater.");

        ALLOWED.put("TimetableTab.java#deleteTimetableEntry",
            "OFF THE EVENT THREAD: the confirmed row is removed under the lock on a `new Thread` (OB-260), and the"
            + " timetable repainted through invokeLater.");

        ALLOWED.put("TimetableTab.java#clearTimetable",
            "OFF THE EVENT THREAD: the confirmed clear empties the list under the lock on a `new Thread` (RSA48-C1),"
            + " and the configuration's copy and the repaint are put back on the event thread with invokeLater.");

        ALLOWED.put("TrainControlUI.java#executeTimetableActionPerformed",
            "OFF THE EVENT THREAD: the button disables itself on the event thread and then runs the"
            + " timetable on a `new Thread`, re-enabling through invokeLater.");

        ALLOWED.put("TrainControlUI.java#startAutonomyActionPerformed",
            "OFF THE EVENT THREAD: `runLocomotives` is dispatched on a `new Thread`, which is why the"
            + " Return Home button is disabled directly rather than through refreshReturnHomeButton.");

        ALLOWED.put("AutonomyLocomotiveStatus.java#findPaths",
            "OFF THE EVENT THREAD: AutonomyRenderer, submitted by repaintAutoLocList; its own javadoc"
            + " says why the search happens there");

        ALLOWED.put("DestinationTable.java#DestinationTable",
            "OFF THE EVENT THREAD: the constructor asks both tiers, so each `new DestinationTable` is a door of its own,"
            + " listed under its caller below");

        ALLOWED.put("AutonomyLocomotiveStatus.java#destinationTable",
            "OFF THE EVENT THREAD: called by whyNotReport, on the `new Thread` showWhyNot starts before it opens the"
            + " window, and by whyNotToolTip, on the one explainOnHover starts (OB-079 - hovering that label during a"
            + " dispatch used to freeze the whole window)");

        ALLOWED.put("EditorWhy.java#composeWhy",
            "OFF THE EVENT THREAD: WhyRenderer, whose answer is painted in an invokeLater (D3-C1, Adam 2026-09-09:"
            + " \"I would rather take it off EDT\")");

        ALLOWED.put("DiagramAutonomyContextMenu.java#gatherPathOptions",
            "OFF THE EVENT THREAD: the worker showFor starts before it builds the menu, which is the"
            + " whole reason that method exists");

        ALLOWED.put("CaptionVisibility.java#workOutCaptionVisibility",
            "OFF THE EVENT THREAD: CoveredTrackRenderer, and the answer is painted by an invokeLater");

        ALLOWED.put("ReturnHomeController.java#workOutReturnHomeTriage",
            "OFF THE EVENT THREAD: ReturnHomeTriageRenderer, and the answer is painted by an"
            + " invokeLater");

        ALLOWED.put("ReturnHomeController.java#requestReturnToHome",
            "OFF THE EVENT THREAD: asked at the end of a staging run from inside the `new Thread` this"
            + " method has already started - the same thread that has been blocking on executeTimetable");

        ALLOWED.put("TimetableTab.java#repaintTimetable",
            "OFF THE EVENT THREAD: this method bounces itself onto a thread when it finds itself on the"
            + " event thread, and takes the monitor only after that");

        ALLOWED.put("CoveredSquares.java#routesCoveredByStandingTrains",
            "OFF THE EVENT THREAD: reached only from CoveredTrackView.workOutCoveredTrack, on"
            + " CoveredTrackRenderer");

        ALLOWED.put("AutonomyLocomotiveStatus.java#whatTheOperatorMayChoose",
            "OFF THE EVENT THREAD: reached only through withoutGoingNowhere from findPaths, on AutonomyRenderer;"
            + " the card never searches on the event thread (OB-572)");

        ALLOWED.put("ReturnHomeController.java#namesWithHomes",
            "OFF THE EVENT THREAD: called only from inside the Return Home worker thread, where the plan itself was"
            + " made (OB-206)");

        // THE GRAY'S OWN ANSWER (OB-208).  Adam: *"orange shows where the train is, gray shows what's blocked"*, so the
        // railway is asked by `routesBlockedByStandingTrains`, on the same worker, for the places it claims (OB-280).
        ALLOWED.put("CoveredSquares.java#routesBlockedByStandingTrains",
            "OFF THE EVENT THREAD: reached only from CoveredTrackView.workOutCoveredTrack, on"
            + " CoveredTrackRenderer - the covered set's sibling, asked in the same pass");

        ALLOWED.put("CoveredSquares.java#drawTheTrainsThatCoverNoEdge",
            "OFF THE EVENT THREAD: private, and called only from routesCoveredByStandingTrains above, on"
            + " CoveredTrackRenderer (OB-290)");

        // ------------------------------------------------------------ on the event thread, and why

        ALLOWED.put("AutonomyConfigurationsPanel.java#importLegacyGraph",
            "ON THE EVENT THREAD: an old file imported into the configuration in use captures the running layout into"
            + " it first, only while isAutonomyBusy() is false, so nothing is holding the monitor (RLU2-C2, RLD3-C1)");

        ALLOWED.put("DiagramTrainKeys.java#place",
            "ON THE EVENT THREAD (D3-C4): placing a train from the diagram's menu or keys is a change of state the"
            + " operator has just confirmed, and the repaint that follows must not run before it");

        ALLOWED.put("DiagramTrainKeys.java#takeOff",
            "ON THE EVENT THREAD (D3-C4): one train off a square by menu or key, refused while a run holds the setup");

        ALLOWED.put("RunningLayoutSync.java#putTheTrainsBack",
            "ON THE EVENT THREAD: a setup rebuild puts every placement back into the layout it has just"
            + " built, and that layout is not the one anything else holds yet; the track editor's discard puts"
            + " them back on the running railway, listed at EditorUndoPoint.java#undoAutonomyEdits");

        ALLOWED.put("EditorUndoPoint.java#undoAutonomyEdits",
            "ON THE EVENT THREAD: Cancel or a discard in the open track editor stands the trains back on the running"
            + " railway.  No run, hand send or staging flow can hold the monitor while an editor is open; a search"
            + " worker may, so the window can wait for one search, and none of those workers waits on the event"
            + " thread while it holds the monitor");

        ALLOWED.put("RunningLayoutSync.java#noteTheRailwaysSettingsAsBuilt",
            "ON THE EVENT THREAD: reading the railway just built, at the end of its load, before anything runs on it"
            + " (RSA20-B1)");

        ALLOWED.put("RunningLayoutSync.java#rebuildRunningLayoutFromSetup",
            "ON THE EVENT THREAD: reading the railway's settings at rest, before the rebuild a setup gesture asked for -"
            + " refused while autonomy is busy, as the rebuild is (RSA20-B1)");

        ALLOWED.put("TrainControlUI.java#settingsAtRest",
            "OFF THE EVENT THREAD: a script's thread, reading the railway for AutonomySetup's fold before a global is"
            + " read or written (FR-327); only the result goes to the event thread.  On it: the rebuild, listed at"
            + " RunningLayoutSync.java#rebuildRunningLayoutFromSetup, and a script there only while autonomy is not"
            + " busy, so the window can wait for one search, as at EditorUndoPoint.java#undoAutonomyEdits");

        ALLOWED.put("WindowSetupHost.java#foldTheRailway",
            "OFF THE EVENT THREAD: the caller of the fold listed at TrainControlUI.java#settingsAtRest; its early"
            + " return keeps it off a busy event thread");

        ALLOWED.put("RunningLayoutSync.java#recordTheTrainsNotPutBack",
            "ON THE EVENT THREAD: the put-back's own step (RSA17-A1), over the layout the rebuild has just built and"
            + " nothing else holds yet, as putTheTrainsBack");

        ALLOWED.put("LocomotiveActions.java#deleteLoc",
            "ON THE EVENT THREAD: a locomotive leaving the database, from a confirmed dialog");

        ALLOWED.put("RunningLayoutSync.java#captureRunningLayout",
            "ON THE EVENT THREAD: capturing the running layout into the setup, on an explicit gesture");

        ALLOWED.put("RouteEditorWindow.java#copied",
            "ON THE EVENT THREAD: accepted, as no monitor is taken - a route command's own toJSON and fromJSON, which"
            + " share a name with Layout's, for Duplicate in the route editor (FR-162)");
    }

    /** Each call from a user-interface class to a door onto the monitor, as {`File.java#member`, the line it is on}. */
    private static List<String[]> callsOntoTheMonitor()
    {
        List<String> doors = new ArrayList<>();

        for (String door : doorsOntoTheMonitor()) doors.add("\\.\\s*" + door + "\\s*\\(");
        for (String built : CONSTRUCTED_ON_THE_MONITOR) doors.add("\\bnew\\s+" + built + "\\s*\\(");

        List<String[]> found = new ArrayList<>();

        for (Map.Entry<String, String> source : surfaceSources().entrySet())
        {
            String code = source.getValue();

            for (String door : doors)
            {
                Matcher calls = Pattern.compile(door).matcher(code);

                while (calls.find())
                {
                    found.add(new String[] {SourceOf.nameOf(source.getKey()) + "#"
                        + SourceOf.memberAround(code, calls.start()), SourceOf.lineAround(code, calls.start())});
                }
            }
        }

        return found;
    }

    /** Every call from a user-interface class to a method that takes the railway's monitor is listed. */
    @Test
    public void testEveryDoorOntoTheRailwaysMonitorIsWrittenDown()
    {
        List<String> unlisted = new ArrayList<>();

        for (String[] call : callsOntoTheMonitor())
        {
            if (!ALLOWED.containsKey(call[0])) unlisted.add(call[0] + "\n        " + call[1]);
        }

        assertTrue(unlisted.isEmpty(),
            "a user interface class calls a method that takes the railway's monitor, and this test does"
            + " not know which thread it is on:\n\n    " + String.join("\n    ", unlisted)
            + "\n\nEvery `synchronized` method of `Layout` takes the monitor a dispatch holds across a"
            + " CONFIGURE_SLEEP per accessory of a path, and that `AutonomyLocomotiveStatus.findPaths`"
            + " holds for a search of the whole graph with nothing running at all.  On the event"
            + " thread, waiting for it is OB-192: no repaints, no controls, and the trains still"
            + " running.\n\nMove the question to a worker and paint the answer when it lands -"
            + " `refreshCoveredTrack` and `refreshCaptionVisibility` are the shape - or, if this call"
            + " really is safe, add its `File.java#member` to ALLOWED in this test saying which thread"
            + " it is on and why");
    }

    /**
     * The guard knows what it is guarding: the parsed list is checked against names read out of `Layout.java` by eye,
     * since a scanner that silently matches nothing reports clean about everything.
     */
    @Test
    public void testTheGuardCanStillFindTheSynchronizedMethods()
    {
        Set<String> guarded = doorsOntoTheMonitor();

        assertTrue(guarded.size() >= 20,
            "only " + guarded.size() + " methods that take the railway's monitor were found in "
            + "Layout, where there were twenty-four when this was written.  The declarations are"
            + " written some way this no longer reads, and a guard that finds nothing passes"
            + " everything: " + guarded);

        for (String named : new String[]{ "getPossiblePaths", "isChoosableByAutonomy",
            "isOfferableToOperator", "edgesCoveredByStandingTrains", "getHomeStations",
            "moveLocomotive", "explainDestinations" })
        {
            assertTrue(guarded.contains(named),
                "`Layout." + named + "` is no longer read as taking the railway's monitor.  Either it"
                + " has stopped being `synchronized` - in which case take it out of this list - or the"
                + " pattern above has stopped matching how it is declared, and every call to it is now"
                + " invisible to this test");
        }

        assertTrue(guarded.contains("triageReturnToHome"),
            "`triageReturnToHome` is not being guarded.  It is not itself `synchronized` - it reaches"
            + " `getHomeStations`, which is - so it comes from REACHES_THE_MONITOR rather than from the"
            + " source, and it is the one door the deleted narrow tripwire existed for");
    }

    /**
     * Nothing is allowed without saying which thread it is on: a line that says only "fine" is the silent exemption
     * this class is written against.
     */
    @Test
    public void testEveryAllowanceSaysWhichThreadItIsOn()
    {
        for (Map.Entry<String, String> each : ALLOWED.entrySet())
        {
            assertTrue(each.getValue().startsWith("OFF THE EVENT THREAD")
                || each.getValue().startsWith("ON THE EVENT THREAD"),
                each.getKey() + " is allowed to take the railway's monitor without saying which thread"
                + " it does it on.  Begin the reason `OFF THE EVENT THREAD: ` and name the thread, or"
                + " `ON THE EVENT THREAD: ` and say why that is accepted here");
        }
    }

    /**
     * Every allowance is still a door: a member that stops calling the railway leaves its line behind, which then
     * licenses whatever is written into that member next.
     */
    @Test
    public void testEveryAllowanceIsStillADoor()
    {
        Set<String> found = new LinkedHashSet<>();

        for (String[] call : callsOntoTheMonitor()) found.add(call[0]);

        List<String> stale = new ArrayList<>();

        for (String key : ALLOWED.keySet())
        {
            if (!found.contains(key)) stale.add(key);
        }

        assertTrue(stale.isEmpty(),
            "these are allowed to take the railway's monitor and no longer do: " + stale
            + ".  Take them out.  A permission left behind for a member that has stopped calling the"
            + " railway is a permission for whatever is written into that member next, which is the"
            + " door this whole class exists to close");
    }

    /**
     * No block on the trains' lock asks the railway for its monitor: a running train takes that lock at every sensor,
     * and would wait there for as long as another train's switches take (OB-778).
     *
     * MUTATION: in any block on `activeLocomotives`, call `owner.getHomeStations()` or take `synchronized (owner)`.
     */
    @Test
    public void testNoBlockOnTheTrainsLockTakesTheMonitor()
    {
        Pattern taken = Pattern.compile("synchronized\\s*\\(\\s*(?:owner|this)\\s*\\)|\\b(?:"
            + String.join("|", doorsOntoTheMonitor()) + ")\\s*\\(");
        List<String> parts = new ArrayList<>(Arrays.asList(ITS_PARTS)), nested = new ArrayList<>();
        parts.add(LAYOUT);
        int blocks = 0;

        for (String part : parts)
        {
            String code = SourceOf.codeOf(part);
            Matcher block = Pattern.compile("synchronized\\s*\\(\\s*(?:owner|this)\\.activeLocomotives\\s*\\)").matcher(code);

            for (; block.find(); blocks++)
            {
                int open = code.indexOf('{', block.end());
                Matcher asked = taken.matcher(code.substring(open, SourceOf.closing(code, open)));

                while (asked.find()) nested.add(SourceOf.memberAround(code, block.start()) + ": " + asked.group());
            }
        }

        assertTrue(blocks >= 9, "only " + blocks + " blocks on the trains' lock were found; there were nine");
        assertTrue(nested.isEmpty(), "the railway's monitor is asked for with the trains' lock held: " + nested);
    }

    /**
     * The narrow tripwire this generalizes is gone: two guards for one rule come to disagree.
     */
    @Test
    public void testTheOneMethodTripwireHasNotComeBack() throws Exception
    {
        File was = new File("test/regression/testTheDiagramRefreshDoesNotWaitOnTheRailway.java");

        assertTrue(was.isFile(), was + " is gone, and it holds the two MEASURED doors - the ones with a"
            + " monitor actually held.  This class is the census; that one is the proof, and neither"
            + " replaces the other");

        String code = DiskState.text(was);

        assertTrue(!code.contains("testNothingOnTheEventThreadAsksWhetherAnythingIsAwayFromHome"),
            "the one-method tripwire is back beside this class.  It greps for `triageReturnToHome`"
            + " alone, which is one of the names in REACHES_THE_MONITOR here - so it now pins an"
            + " instance of a rule this file pins whole, and two guards for one rule drift apart");
    }

    // ---------------------------------------------------------------- reading the source

    /**
     * The methods whose call takes the railway's monitor: the `synchronized` ones of `Layout`, read out of its source,
     * plus the handful that reach one.
     */
    private static Set<String> doorsOntoTheMonitor()
    {
        Set<String> out = new LinkedHashSet<>();

        // A DECLARATION, never a `synchronized (x)` block: the modifier may come before or after the access one, and a
        // return type and a name follow it, which a block's parenthesis cannot be.
        Pattern declared = Pattern.compile(
            "(?m)^[ \\t]*(?:(?:public|private|protected|static|final|abstract)[ \\t]+)*"
            + "synchronized[ \\t]+(?:(?:public|private|protected|static|final)[ \\t]+)*"
            + "[\\w<>\\[\\],\\.\\? \\t]+?[ \\t]+(\\w+)[ \\t]*\\(");

        for (Matcher own = declared.matcher(SourceOf.codeOf(LAYOUT)); own.find(); ) out.add(own.group(1));

        out.addAll(Arrays.asList(REACHES_THE_MONITOR));

        // The members of Layout's parts that take the railway's monitor, as a block on `owner` or as a declaration.
        for (String part : ITS_PARTS)
        {
            String code = SourceOf.codeOf(part);

            Matcher owned = Pattern.compile("synchronized\\s*\\(\\s*owner\\s*\\)").matcher(code);

            while (owned.find()) out.add(SourceOf.memberAround(code, owned.start()));

            for (Matcher own = declared.matcher(code); own.find(); ) out.add(own.group(1));
        }

        return out;
    }

    /** The code of each source file of the packages that draw the application, by its path. */
    private static Map<String, String> surfaceSources()
    {
        Map<String, String> out = new LinkedHashMap<>(SourceOf.code());

        out.keySet().removeIf(path -> Arrays.stream(SURFACES).noneMatch(path::startsWith));

        assertTrue(out.size() > 40,
            "only " + out.size() + " user interface sources were found, which is far fewer than this"
            + " application has - the folders above have moved and this is scanning almost nothing");

        return out;
    }
}
