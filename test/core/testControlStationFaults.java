package core;

import java.awt.event.WindowEvent;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import org.json.JSONException;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.BackupAction;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.model.View;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;
import support.Components;
import support.Display;
import support.MainWindow;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.SavedData;
import support.SourceOf;
import support.TestStation;
import support.TestStationAddress;

/**
 * Faults found below the interface, each of which takes a railway that is running well and stops it, or quietly
 * destroys something, with nobody doing anything wrong.
 */
public class testControlStationFaults
{
    private static MarklinControlStation model;
    private static boolean wasSimulating;
    private static boolean wasLogging;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        wasSimulating = MarklinControlStation.DEBUG_SIMULATE_PACKETS;
        wasLogging = MarklinControlStation.DEBUG_LOG_NETWORK;

        model = TestStation.simulatedInDebug();

        model.setNetworkCommState(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        // Both are process-global, so leaving either set would change how every later class in the
        // same JVM sees its own traffic
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = wasSimulating;
        MarklinControlStation.DEBUG_LOG_NETWORK = wasLogging;
    }

    /**
     * A system frame too short to carry a sub command is not read as a stop: the guard tested `data.length` (always
     * eight) rather than the `length` that says how many were filled, so an unwritten fifth byte, zero, read as STOP.
     */
    @Test
    public void testAShortSystemFrameIsNotAStop()
    {
        assertEquals(new CS2Message(systemFrame(4)).getSubCommand(), -1,
            "a system frame declaring four payload bytes has no sub command byte, so there is no "
            + "answer to give - and the answer it gave was zero, which is CMD_SYSSUB_STOP: a frame "
            + "that says nothing read as an order to cut the power");
    }

    /** And a real stop is still a stop: the fix for the false positive must not suppress true ones. */
    @Test
    public void testARealStopIsStillReadAsAStop()
    {
        byte[] stop = systemFrame(5);
        stop[9] = (byte) CS2Message.CMD_SYSSUB_STOP;

        assertEquals(new CS2Message(stop).getSubCommand(), CS2Message.CMD_SYSSUB_STOP,
            "a five byte system frame carrying the stop sub command must still read as a stop");

        byte[] go = systemFrame(5);
        go[9] = (byte) CS2Message.CMD_SYSSUB_GO;

        assertEquals(new CS2Message(go).getSubCommand(), CS2Message.CMD_SYSSUB_GO,
            "and a go must still read as a go");
    }

    /**
     * The keepalive resumes after a ping goes unanswered: a ping in flight silenced the next one and only a RESPONSE
     * cleared the mark, so one dropped packet stopped the keepalive for the session.  Staged rather than mocked,
     * because the fault is the sequence: a ping with nothing answering, a wait past the retry, then the echo.
     */
    @Test
    public void testTheKeepaliveResumesAfterAnUnansweredPing() throws Exception
    {
        // A lost response, not a missing station: the ping is transmitted and no reply arrives.
        MarklinControlStation.DEBUG_SIMULATE_PACKETS = false;
        MarklinControlStation.DEBUG_LOG_NETWORK = true;

        // The retry window is the railway's own, asked: a wait of a tenth of a second past it, and an outage reading at
        // least as long as the window.
        long retryMs = millisOf("PING_RETRY_NS");

        model.sendPing(true);

        Thread.sleep(retryMs + 100);

        assertTrue(model.getTimeSinceLastPing() >= retryMs,
            "with no answer, the time since the last ping must keep growing - that reading is what "
            + "the lost-connection warning is made of");

        // A retry, still unanswered, then the same reading again: the outage clock and the in-flight clock are
        // separate, and reading the retry instead would make an hours-long outage look like a moment.
        model.sendPing(false);

        assertTrue(model.getTimeSinceLastPing() >= retryMs,
            "the retry reset the outage clock, so the connection reads as healthy for five seconds "
            + "out of every five while the station says nothing at all");

        // Past the retry window again: the retry reset the in-flight clock, so asking at once would be refused.
        Thread.sleep(retryMs + 100);

        MarklinControlStation.DEBUG_SIMULATE_PACKETS = true;

        model.sendPing(false);

        // The echo is handled on the message processor
        Components.waitFor(() -> model.getTimeSinceLastPing() <= 0, 5000);

        assertEquals(model.getTimeSinceLastPing(), 0,
            "no second ping was ever sent, so nothing could answer it.  One lost packet has ended "
            + "the keepalive for the session: the connection reads as lost for ever, and under "
            + "autonomy the latency cutoff keeps taking the power off every five seconds");
    }

    /**
     * Clearing a point's priority leaves it with no priority, rather than null: the dialog sends null for an emptied
     * box, and unboxing it killed the locomotive's dispatch thread and broke every save.  Zero already means none.
     */
    @Test
    public void testClearingAPriorityDoesNotPoisonThePoint() throws Exception
    {
        // Not a destination (only those need an s88): priority is asked of every point the search considers.
        Point p = new Point("cleared priority", false, null);

        p.setPriority(5);
        p.setPriority(null);

        assertEquals(p.getPriority(), 0,
            "an emptied priority box means no priority, and no priority is zero");

        assertNotNull(p.toJSON(), "a point with a cleared priority must still be saveable");

        Point other = new Point("other", false, null);

        assertEquals(p.getPriority() == other.getPriority(), true,
            "two points with no priority compare equal, which is what the path comparator asks - and "
            + "asking it was what threw");
    }

    /**
     * A database file that exists and will not read is told apart from one that is not there: a silent load failure
     * left an EMPTY database that the exit save wrote over the real file, while treating a first launch as a failed
     * load would keep a copy of a file that never existed.
     */
    @Test
    public void testAnUnreadableDatabaseIsToldApartFromAbsentOne() throws Exception
    {
        aFirstLaunch();

        assertFalse(model.isDatabaseLoadFailed(),
            "a database that is not there is a first launch, and there is nothing to lose - "
            + "treating it as a failure would warn about data nobody has");

        File corrupt = fileHolding("this is not an object stream".getBytes(StandardCharsets.UTF_8));

        model.restoreState(corrupt.getAbsolutePath());

        assertTrue(model.isDatabaseLoadFailed(),
            "a database file that is THERE and will not read is not a first launch.  Read as one, "
            + "the empty database it leaves behind gets saved over the real thing on the way out, "
            + "and every locomotive customization is gone with no undo");

        corrupt.delete();
        aFirstLaunch();

        assertFalse(model.isDatabaseLoadFailed(), "the flag should not outlive this test");
    }

    /** The shared model reads a database file that is not there, which also takes an unreadable one's mark off it. */
    private static void aFirstLaunch() throws Exception
    {
        File missing = File.createTempFile("tc-absent", ".data");

        assertTrue(missing.delete(), "precondition: the file must not be there");

        model.restoreState(missing.getAbsolutePath());
    }

    private static File fileHolding(byte[] content) throws Exception
    {
        File file = File.createTempFile("tc-corrupt", ".data");

        Files.write(file.toPath(), content);

        return file;
    }

    /**
     * A database file with a corrupt header is closed once `restoreState` gives up on it, so the recovery can replace
     * it: on Windows `Util.writeAtomically` cannot move a file over one somebody has open.
     *
     * MUTATION: fold `restoreState`'s two streams into one resource (`new CustomObjectInputStream(new
     * BufferedInputStream(new FileInputStream(dataFile)))`), and this fails.
     */
    @Test
    public void testACorruptDatabaseIsLeftClosedForItsReplacement() throws Exception
    {
        File corrupt = fileHolding("this is not an object stream".getBytes(StandardCharsets.UTF_8));

        try
        {
            model.restoreState(corrupt.getAbsolutePath());

            assertTrue(model.isDatabaseLoadFailed(), "precondition: the corrupt file read as a good database");

            Util.writeAtomically(corrupt, out -> out.write("recovered".getBytes("UTF-8")));

            assertEquals(new String(Files.readAllBytes(corrupt.toPath()), "UTF-8"), "recovered",
                "the corrupt database was not replaced");
        }
        finally
        {
            corrupt.delete();
            aFirstLaunch();
        }
    }

    /**
     * A database file that reads, and holds something other than a locomotive list, is unreadable too, or the exit
     * save writes an empty database over it.  Written to a temporary file this test owns.
     *
     * MUTATION: drop `this.databaseLoadFailed = true;` from `restoreState`'s branch for an object that is not a List,
     * and this fails.
     */
    @Test
    public void testADatabaseFileHoldingSomethingElseIsUnreadable() throws Exception
    {
        File stranger = File.createTempFile("tc-not-a-list", ".data");

        try
        {
            try (ObjectOutputStream out = new ObjectOutputStream(
                new FileOutputStream(stranger)))
            {
                out.writeObject("a perfectly good object, and not a locomotive database");
            }

            List<?> restored = model.restoreState(stranger.getAbsolutePath());

            assertTrue(restored.isEmpty(), "precondition: a file holding no locomotives restored some");

            assertTrue(model.isDatabaseLoadFailed(), "a database file that is THERE and holds something other than a"
                + " locomotive list was taken as a good load.  The application runs with an empty database, and the"
                + " save on the way out writes that over the file with no copy kept - every locomotive customization"
                + " gone (GSP-C1)");
        }
        finally
        {
            stranger.delete();
            aFirstLaunch();
        }
    }

    /**
     * A timetable that has to run one entry at a time still does after being saved and loaded: the flag was written
     * into the plan and not the file, so a reloaded return-home plan lost it.  A fold no longer writes a plan; this
     * keeps working for a file an older fold wrote.
     */
    @Test
    public void testAStagingPlanIsStillSequentialAfterASaveAndLoad() throws Exception
    {
        Layout layout = Layout.fromJSON(minimalLayout(), model);

        assertTrue(layout.isValid(), "the fixture itself has to load: " + layout.getInvalidReason());

        layout.setTimetableSequential(true);

        Layout reloaded = Layout.fromJSON(layout.toJSON(), model);

        assertTrue(reloaded.isTimetableSequential(),
            "the timetable came back as an ordinary one, so its entries will be dispatched as soon "
            + "as the previous entry STARTS rather than arrives - which is the contention this flag "
            + "was added to prevent");
    }

    /** And an ordinary timetable is not turned into a sequential one by the same round trip. */
    @Test
    public void testAnOrdinaryTimetableStaysParallel() throws Exception
    {
        Layout layout = Layout.fromJSON(minimalLayout(), model);

        Layout reloaded = Layout.fromJSON(layout.toJSON(), model);

        assertFalse(reloaded.isTimetableSequential(),
            "an ordinary layout came back sequential, so every timetable would wait for each entry "
            + "to arrive before starting the next");
    }

    /**
     * An MFX locomotive whose file gives no address gets a real address, not its UID: the importer falls back to the
     * UID, and the DCC branch subtracted the decoder type's base back while the MFX branch never did.
     */
    @Test
    public void testAnMfxLocomotiveWithNoAddressGetsARealOne() throws Exception
    {
        Map<String, String> record = new HashMap<>();

        record.put("_type", "lokomotive");
        record.put("name", "TC_MFX_NO_ADDRESS");
        record.put("typ", "mfx");

        // No "adresse" at all, which is the case the fallback exists for
        record.put("uid", "0x4005");

        List<Map<String, String>> records = new LinkedList<>();
        records.add(record);

        List<MarklinLocomotive> parsed =
            new CS2File("localhost:8080", model).parseLocomotives(records);

        assertEquals(parsed.size(), 1, "the record should have produced one locomotive");

        MarklinLocomotive loc = parsed.get(0);

        assertEquals(loc.getAddress(), 5,
            "the UID was used as the address without the MFX base being taken back off, so this "
            + "locomotive addresses a decoder that cannot exist - and nothing downstream will "
            + "notice, because only setAddress validates and an import does not go through it");
    }

    /**
     * Two identical commands far enough apart are two commands, not one and an echo: the echo drop had no time bound.
     */
    @Test
    public void testAnIdenticalCommandLaterIsNotADuplicate() throws Exception
    {
        int before = model.getNumMessagesProcessed();

        model.receiveMessage(accessoryPacket());
        model.receiveMessage(accessoryPacket());

        assertEquals(model.getNumMessagesProcessed(), before + 1,
            "the back-to-back repeat is the station saying the same thing twice, and only one of "
            + "them is news");

        // Past the window a double-send could possibly span
        Thread.sleep(millisOf("DUPLICATE_WINDOW_NS") + 150);

        model.receiveMessage(accessoryPacket());

        assertEquals(model.getNumMessagesProcessed(), before + 2,
            "an identical command a moment later was dropped as an echo.  It is a second real "
            + "command - the same accessory told to go to the same place again - and dropping it "
            + "leaves whatever waits on the actuation waiting");
    }

    /** One accessory command, built fresh each time so two are equal without being the same object. */
    private static CS2Message accessoryPacket()
    {
        return new CS2Message(CS2Message.CMD_ACC_SWITCH, new byte[]{0x00, 0x00, 0x30, 0x40, 0x01, 0x01});
    }

    /** The smallest layout fromJSON accepts: two points and the edge between them (an EMPTY layout is invalid). */
    private static String minimalLayout()
    {
        return "{"
            + "\"points\": ["
            + "  {\"name\":\"TT_a\",\"station\":true,\"s88\":180},"
            + "  {\"name\":\"TT_b\",\"station\":true,\"s88\":181}"
            + "],"
            + "\"edges\": ["
            + "  {\"start\":\"TT_a\",\"end\":\"TT_b\",\"length\":1}"
            + "],"
            + "\"minDelay\":1,\"maxDelay\":2,\"defaultLocSpeed\":35}";
    }

    /** A raw thirteen byte CAN system frame whose declared payload length and buffer disagree, as off the network. */
    private static byte[] systemFrame(int payloadLength)
    {
        byte[] raw = new byte[CS2Message.MESSAGE_LENGTH];

        // Priority 0, command CMD_SYSTEM (0x00), response bit clear (the system branch ignores it).
        raw[0] = 0;
        raw[1] = 0;

        raw[2] = 0x47;
        raw[3] = 0x11;

        raw[4] = (byte) payloadLength;

        raw[5] = 0;
        raw[6] = 0;
        raw[7] = 0;
        raw[8] = 0;

        return raw;
    }
    /**
     * A locomotive database that will not read is not saved over while its copy cannot be kept.  The copy alone is made
     * to fail by a folder at every name it could be given in the next minute; it writes the database file, so it runs
     * only where the run has its own copy (one.sh, battery.sh).
     *
     * MUTATION: clear the mark before the copy, or save on after a failed copy, and this fails.
     */
    @Test
    public void testAnUnreadableDatabaseIsNotSavedOverWhileItsCopyCannotBeKept() throws Exception
    {
        try
        {
            assertNotSavedOverWhileItsCopyCannotBeKept(MarklinControlStation.DATA_FILE_NAME, live ->
            {
                model.restoreState(live.getPath());
                assertTrue(model.isDatabaseLoadFailed(), "precondition: the truncated file read as a first launch");
            }, () -> model.saveState(false), "the unreadable locomotive database"
                + " could not be copied aside, and the save replaced it anyway - no copy kept anywhere, and every"
                + " locomotive's functions, icons, notes and statistics gone (BPV-C7, RLD-B1)");
        }
        finally
        {
            aFirstLaunch();
        }
    }

    /** What reads a data file, as the start does. */
    private interface Reading
    {
        void read(File dataFile) throws Exception;
    }

    private static void assertNotSavedOverWhileItsCopyCannotBeKept(String dataFile, Reading start, Components.Action save,
        String savedOver) throws Exception
    {
        // A file that stops part way through its first object, as an interrupted copy or sync leaves one
        final byte[] unreadable = {(byte) 0xAC, (byte) 0xED, 0x00, 0x05, 0x73, 0x72};
        final File live = runsOwnFile(dataFile);
        final Set<String> before = names(BACKUPS);
        final List<File> blockers = new ArrayList<>();
        final SavedData found = SavedData.take();

        try
        {
            Files.write(live.toPath(), unreadable);
            start.read(live);

            blockTheCopy(dataFile, blockers);
            save.run();

            assertEquals(Files.readAllBytes(live.toPath()), unreadable, savedOver);

            unblock(blockers);
            save.run();

            assertEquals(keptCopies(before, unreadable), 1, "the save after the copy became possible did not"
                + " keep the unreadable file");
            assertFalse(Arrays.equals(Files.readAllBytes(live.toPath()), unreadable), "once the"
                + " unreadable file was kept, the save must go ahead - refusing for ever would lose whatever the session"
                + " did");
        }
        finally
        {
            unblock(blockers);
            found.putBack();
        }
    }

    /**
     * A UI state file that will not read is not saved over while its copy cannot be kept: the same order fault as the
     * database's, on a window allocated without its constructor.
     *
     * MUTATION: clear the mark before the copy, or save on after a failed copy, and this fails.
     */
    @Test
    public void testAnUnreadableUiStateIsNotSavedOverWhileItsCopyCannotBeKept() throws Exception
    {
        needsPreferencesOfItsOwn();

        TrainControlUI ui = aWindowToSave(recording(ViewListener.class, call -> null), true);

        MainWindow.set(ui, "autonomyLifecycle", new AutonomyLifecycle(ui, null));

        assertNotSavedOverWhileItsCopyCannotBeKept(BackupAction.DATA_FILE_NAME, live -> MainWindow.call(ui, "restoreState"),
            () -> MainWindow.<String>call(ui, "saveState", false), "the unreadable UI state file could"
            + " not be copied aside, and the save replaced it anyway - no copy kept anywhere, and every key mapping"
            + " and page name gone (BPV-C7, RLD-B1)");
    }

    /**
     * A locomotive database another program holds open is not saved, and the save says why, for the exit and the
     * backup to tell the user; once it is free, the save goes ahead and says nothing.
     *
     * MUTATION: in `MarklinControlStation.saveState`, return null from the catch around the write, and this fails.
     */
    @Test
    public void testAHeldDatabaseSaysWhyItWasNotSaved() throws Exception
    {
        File live = runsOwnFile(MarklinControlStation.DATA_FILE_NAME);
        SavedData found = SavedData.take();

        try
        {
            if (!live.exists()) Files.write(live.toPath(), new byte[] {1});

            byte[] before = Files.readAllBytes(live.toPath());

            String why;

            try (RandomAccessFile holding = new RandomAccessFile(live, "r"))
            {
                why = model.saveState(false);
            }

            assertEquals(Files.readAllBytes(live.toPath()), before, "precondition: the held file was"
                + " written after all");

            assertNotNull(why, "the save of a held locomotive database said nothing, so the exit closes and the"
                + " session's locomotive changes are lost unseen");

            assertNull(model.saveState(false), "the save of a free locomotive database said it failed");
        }
        finally
        {
            found.putBack();
        }
    }

    /**
     * A start after a save was killed between its two moves finds the locomotives, the window's state and the layout
     * they were saved as, not an empty program that the next exit would save over them (OB-811).
     *
     * MUTATION: drop either `Util.sweepStaleStaging` call of `MarklinControlStation`.
     */
    @Test
    public void testAStartFindsTheFilesAKilledSaveTookAway() throws Exception
    {
        File locomotives = runsOwnFile(MarklinControlStation.DATA_FILE_NAME), window = runsOwnFile(BackupAction.DATA_FILE_NAME);
        SavedData found = SavedData.take();
        support.LayoutSandbox sandbox = null;

        try
        {
            // Inside the try (OB-111)
            sandbox = support.LayoutSandbox.open();

            final String name = "OB811 kept";
            File config = new File(sandbox.getFolder(), "config");
            File[] saved = {locomotives, window, new File(config, "gleisbild.cs2"), new File(config, "gleisbilder/1 - Main.cs2"),
                new File(config, "autonomy/setup.json")};

            model.newMM2Locomotive(name, 71);
            assertNull(model.saveState(false), "precondition: the database was not saved");
            model.deleteLoc(name);
            if (!window.exists()) Files.write(window.toPath(), new byte[] {1});

            for (File file : saved)
            {
                Files.copy(file.toPath(), new File(file.getPath() + ".tmp811.part").toPath());
                Files.move(file.toPath(), new File(file.getPath() + ".tmp811.part.old").toPath());
            }

            MarklinControlStation started = TestStation.simulated();

            for (File file : saved) assertTrue(file.isFile(), "the start did not find " + file);
            assertNotNull(started.getLocByName(name), "the start lost the locomotives saved before");
            assertEquals(started.getLayoutList().size(), 5, "the pages it reads: " + started.getLayoutList());
            assertFalse(started.getLayout("1 - Main").isUnreadable(), "the page is blank");
        }
        finally
        {
            if (sandbox != null) sandbox.close();
            found.putBack();
            for (File file : new File[] {locomotives, window}) new File(file.getPath() + ".tmp811.part.old").delete();
        }
    }

    /**
     * A backup taken while the locomotive database will not save does not call itself complete: it names the file and
     * says the archive holds it as last saved.  An update and a restore stop on an incomplete backup, so neither goes
     * ahead on an archive missing this session's database.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, ignore what `getModel().saveState(false)` answers, and the backup
     * reports itself complete.
     */
    @Test
    public void testABackupAfterAFailedSaveSaysItHoldsTheFileAsLastSaved() throws Exception
    {
        backingUp(model, true, (backup, menu) ->
        {
            Object outcome;

            try (RandomAccessFile holding = new RandomAccessFile(runsOwnFile(
                MarklinControlStation.DATA_FILE_NAME), "r"))
            {
                outcome = backup.writeTheBackup(false);
            }

            List<String> unsaved = unsavedOf(outcome);

            assertFalse(Reflect.<Boolean>call(outcome.getClass(), outcome, "isComplete"), "a backup taken while"
                + " the locomotive database could not be saved called itself complete, and holds the database from the"
                + " last exit: " + unsaved);

            String lead = Questions.before(I18n.f("ui.backupHasItAsLastSaved", MarklinControlStation.DATA_FILE_NAME, "\n"),
                "\n");

            assertTrue(unsaved.stream().anyMatch(part -> part.startsWith(lead)), "the backup does not say it holds the"
                + " locomotive database as last saved: " + unsaved);
        });
    }

    /**
     * A first sync that fails is asked about until it works (OB-338): staged with a sync that fails twice, two
     * questions each carrying its own reason, three syncs, no exit, and a connection result.
     *
     * MUTATION: sync only once, or ask with the first failure's reason both times, and this fails.
     */
    @Test
    public void testAFirstSyncThatFailsTwiceIsAskedAboutTwiceThenConnects()
    {
        FirstSyncs start = new FirstSyncs();
        int result = start.connect(start.answering(true, true), -1, -1, 4);

        assertEquals(start.asked, Arrays.asList("attempt 1 failed", "attempt 2 failed"),
            "each failure must be asked about once, with the reason that failure gave");
        assertEquals(start.syncs, 3, "the sync must be made again after each Resync, until it works");
        assertEquals(start.exits, 0, "nobody chose Exit, so nothing may exit");
        assertTrue(result >= 0, "the third sync worked, so the start must end connected: the constructor turns"
            + " communication on for a result that is not negative");
    }

    /** The first syncs of a start, staged: how each ends, how the user answers its question, and what came of it. */
    private static final class FirstSyncs
    {
        int syncs, exits;
        final List<String> asked = new ArrayList<>();

        /** The syncs end with these results in turn; a negative one has failed, its reason naming the attempt. */
        int connect(Predicate<String> asker, int... results)
        {
            return MarklinControlStation.syncUntilConnected(() -> results[syncs++],
                () -> results[syncs - 1] < 0 ? "attempt " + syncs + " failed" : null, asker, () -> exits++);
        }

        /** The user, answering each question in turn: true for Resync, false for Exit. */
        Predicate<String> answering(Boolean... answers)
        {
            return error ->
            {
                asked.add(error);

                return answers[asked.size() - 1];
            };
        }
    }

    /**
     * Choosing Exit exits, once, and syncs no more (OB-338): on the first failure, and after one Resync has failed too.
     *
     * MUTATION: sync again after Exit, or never call the exit, and this fails.
     */
    @Test
    public void testChoosingExitExitsOnceAndSyncsNoMore()
    {
        FirstSyncs left = new FirstSyncs();
        int result = left.connect(left.answering(false), -1, -1);

        assertEquals(left.exits, 1, "Exit on the first failure must exit, once");
        assertEquals(left.syncs, 1, "and not sync again once the user has chosen to leave");
        assertEquals(left.asked.size(), 1, "nor ask again");
        assertTrue(result < 0, "an exit is not a connection");

        FirstSyncs later = new FirstSyncs();

        result = later.connect(later.answering(true, false), -1, -1, -1);

        assertEquals(later.syncs, 2, "one Resync is one more sync, and the Exit after it is no more");
        assertEquals(later.asked.size(), 2, "two failures, two questions");
        assertEquals(later.exits, 1, "and the Exit exits once");
        assertTrue(result < 0, "still not a connection");
    }

    /**
     * A first sync that works asks nothing (OB-338); zero is a success, so it is tried as well as a positive count.
     *
     * MUTATION: ask when the result is zero, or ask before the first sync, and this fails.
     */
    @Test
    public void testAFirstSyncThatWorksAsksNothing()
    {
        for (int worked : new int[] {0, 7})
        {
            FirstSyncs start = new FirstSyncs();
            int result = start.connect(start.answering(true), worked);

            assertEquals(result, worked, "the sync's own result must come back unchanged");
            assertEquals(start.syncs, 1, "a sync that worked is not repeated");
            assertEquals(start.asked.size(), 0, "a sync that worked leaves nothing to ask (result " + worked + ")");
            assertEquals(start.exits, 0, "and nothing to exit");
        }
    }

    /**
     * Nothing is asked without a station to reach, a window to ask in, or in a simulation (OB-338): each its own case
     * with the other two present; the control is the full case, which asks.
     *
     * MUTATION: ask in a simulation, or without a window, or without an address, and this fails.
     */
    @Test
    public void testNothingIsAskedWithoutAStationAWindowOrInASimulation()
    {
        final List<String> viewAsked = new ArrayList<>();
        final boolean[] viewAnswer = {true};
        View view = recording(View.class, call ->
        {
            if (!call.startsWith("offerResync ")) return null;

            viewAsked.add(call.substring("offerResync ".length()));

            return viewAnswer[0];
        });

        Predicate<String> noStation = MarklinControlStation.resyncAsker(null, false, view);
        Predicate<String> blankStation = MarklinControlStation.resyncAsker("  ", false, view);
        Predicate<String> simulated = MarklinControlStation.resyncAsker("192.168.1.5", true, view);
        Predicate<String> noWindow = MarklinControlStation.resyncAsker("192.168.1.5", false, null);

        assertNull(noStation, "no address is no station to reach");
        assertNull(blankStation, "and a blank one is no address");
        assertNull(simulated, "a simulation has no station, so a sync that fails there is the expected result");
        assertNull(noWindow, "with no window there is nobody to ask");

        for (Predicate<String> asker : Arrays.asList(noStation, blankStation, simulated, noWindow))
        {
            FirstSyncs start = new FirstSyncs();
            int result = start.connect(asker, -1, -1);

            assertEquals(start.syncs, 1, "with nobody to ask, the one sync is all there is");
            assertEquals(start.exits, 0,
                "and a failure then is not an exit: the application starts without the station");
            assertTrue(result < 0, "and reports that it did not connect");
        }

        assertTrue(viewAsked.isEmpty(), "the window must not have been asked in any of those cases");

        Predicate<String> asker = MarklinControlStation.resyncAsker("192.168.1.5", false, view);

        assertNotNull(asker, "with a station, a window and a real start, there is somebody to ask");
        assertTrue(asker.test("connection refused"), "the window's answer to resync must come back as true");

        viewAnswer[0] = false;

        assertFalse(asker.test("timed out"), "and its answer to exit as false");
        assertEquals(viewAsked, Arrays.asList("connection refused", "timed out"),
            "the window must be given the reason, as it was");
    }

    /**
     * A failed sync keeps its reason where the start-up can read it (OB-338), pointed at a port nothing listens on.
     *
     * MUTATION: leave the field unset in the catch, and this fails.
     */
    @Test
    public void testAFailedSyncKeepsItsReason() throws Exception
    {
        withTheStationAt(NOBODY, () ->
        {
            assertTrue(model.syncWithCS2() < 0, "a station that refuses every connection cannot be synced with");

            String reason = model.getLastSyncError();

            assertNotNull(reason, "the failure's reason must be kept");
            assertFalse(reason.trim().isEmpty(), "and must say something");
        });
    }

    /** An address where nothing listens. */
    private static final String NOBODY = "127.0.0.1:1";

    /** The address, and the file parser a sync replaces, are the shared model's: put back as they were. */
    private static void withTheStationAt(String address, Components.Action claim) throws Exception
    {
        String was = TestStationAddress.get();
        Object parserWas = Reflect.get(MarklinControlStation.class, model, "fileParser");

        try
        {
            TestStationAddress.set(address);
            claim.run();
        }
        finally
        {
            TestStationAddress.set(was);
            Reflect.set(MarklinControlStation.class, model, "fileParser", parserWas);
        }
    }

    /**
     * The traincontrol.failFirstSyncs switch fails the first N syncs, in debug mode only (OB-338).  It is read as debug
     * mode is entered, so the claim arms it the same way; with debug off it is ignored though armed.
     *
     * MUTATION: fail in every mode, fail other than N times, or leave the switch's name out of the reason, and this
     * fails.
     */
    @Test
    public void testTheFailFirstSyncsSwitchFailsTheFirstNSyncsInDebugModeOnly() throws Exception
    {
        boolean wasDebug = model.isDebug();
        final String switchName = "traincontrol.failFirstSyncs";

        try
        {
            withTheStationAt(TestStationAddress.NOWHERE, () ->
            {
                System.setProperty(switchName, "2");
                model.debug(true);

                for (int sync = 1; sync <= 2; sync++)
                {
                    assertTrue(model.syncWithCS2() < 0, "sync " + sync + " must fail while the switch holds");
                    assertTrue(String.valueOf(model.getLastSyncError()).contains(switchName),
                        "sync " + sync + " must say the switch failed it, but said: " + model.getLastSyncError());
                }

                model.syncWithCS2();
                assertFalse(String.valueOf(model.getLastSyncError()).contains(switchName),
                    "the third sync must go on to the station, not fail for the switch again: "
                    + model.getLastSyncError());

                System.setProperty(switchName, "2");
                model.debug(true);
                model.debug(false);
                model.syncWithCS2();
                assertFalse(String.valueOf(model.getLastSyncError()).contains(switchName),
                    "with debug off the switch must be ignored, but the sync said: " + model.getLastSyncError());
            });
        }
        finally
        {
            System.clearProperty(switchName);

            // Re-armed from the cleared property, so no count is left over in the shared station
            model.debug(true);
            model.debug(wasDebug);
        }
    }

    /**
     * A simulation never forgets the saved Central Station address (OB-339), asked of the rule `init` applies, over the
     * starts that matter and the one that cannot happen.
     *
     * MUTATION: forget whenever communication is off, simulation or not, and this fails.
     */
    @Test
    public void testASimulationNeverForgetsTheSavedAddress()
    {
        assertFalse(MarklinControlStation.forgetsTheAddress(true, false), "a simulation never connects, and must not forget"
            + " the address saved for the real station");
        assertFalse(MarklinControlStation.forgetsTheAddress(true, true), "and a simulation that somehow reads as connected"
            + " does not either");
        assertTrue(MarklinControlStation.forgetsTheAddress(false, false), "a real start that did not connect forgets the"
            + " address, so that the next start asks for one");
        assertFalse(MarklinControlStation.forgetsTheAddress(false, true), "a real start that connected keeps it");
    }

    /**
     * The first sync of a start goes through the question, and the start says whether it is a simulation (OB-338).  The
     * constructor binds the network and the exit ends the process, so its text is read, with the comments out.
     *
     * MUTATION: put the restore path back to `if (syncWithCS2() >= 0)`, or pass anything but `simulate` from `init`,
     * and this fails.
     */
    @Test
    public void testTheFirstSyncOfAStartGoesThroughTheQuestion() throws Exception
    {
        // The whole program, flat: no code anywhere syncs once and takes the result as it comes, and every station built
        // is told whether it is a simulation
        String code = codeOf(SourceOf.allCode());

        String restore = codeOf(SourceOf.declaration("public MarklinControlStation(NetworkProxy network, View view,"
            + " boolean autoPowerOn, boolean debug, boolean simulate)"));

        int to = restore.indexOf("this.logf(\"log.csDataImported\"");

        assertTrue(to > 0, "precondition: the constructor's restore path was not found in the source");

        restore = restore.substring(0, to);

        assertFalse(code.contains("if (syncWithCS2()"), "the restore path syncs once and takes the result as it comes,"
            + " so a failed first sync is never asked about");
        assertTrue(restore.contains("syncUntilConnected(this::syncWithCS2, this::getLastSyncError, asker,"),
            "the restore path does not sync through the question, with the reason of the sync that just failed");
        assertTrue(restore.contains("asker, MarklinControlStation::exitUnconnected)"),
            "an Exit answer is not wired to the exit that forgets the saved address");
        assertTrue(restore.contains("asker = resyncAsker(this.cs2Address(), simulate,"),
            "who is asked is not decided from the station's address and whether this is a simulation");

        Matcher builds = Pattern.compile("new MarklinControlStation\\(([^;]*)\\);")
            .matcher(code);
        int found = 0;

        while (builds.find())
        {
            found++;

            assertTrue(builds.group(1).endsWith(", simulate"), "a station is built without being told whether it is a"
                + " simulation, so a simulation would ask about its sync: new MarklinControlStation(" + builds.group(1) + ")");
        }

        assertTrue(found > 0, "precondition: init's construction of the station was not found in the source");

        assertTrue(code.contains("if (forgetsTheAddress(simulate, model.getNetworkCommState())) {"
            + " Preference.node().remove(Preference.CENTRAL_STATION_IP.key); }"),
            "init does not decide whether to forget the saved address by the rule above (OB-339)");
    }

    /**
     * Exit forgets the saved address, then ends the application, once each (OB-338): on a throwaway node with an exit
     * that only counts.  The address must be gone before the exit runs, and the exit must run even when the preferences
     * refuse the removal.
     *
     * MUTATION: drop the `remove`, drop the `exit.run()`, run it before the `remove`, or take the `try` off the
     * `remove`, and this fails.
     */
    @Test
    public void testExitForgetsTheSavedAddressAndEnds() throws Exception
    {
        // Under the run's own preferences only, never the operator's: the node the runner made for this JVM
        Preferences root = TrainControlUI.getPrefs();

        if (!root.absolutePath().startsWith("/" + Util.ISOLATED_PREFERENCES_ROOT + "/"))
        {
            throw new SkipException("Not run here: this writes preferences, so it runs only where the run has"
                + " its own (one.sh, battery.sh)");
        }

        Preferences scratch = root.node("exitUnconnected");
        Preferences gone = root.node("exitUnconnectedRemoved");

        final String key = Preference.CENTRAL_STATION_IP.key;

        try
        {
            scratch.put(key, "192.168.0.99");
            scratch.put("exitUnconnectedOther", "kept");

            final int[] exits = { 0 };
            final String[] addressWhenItEnded = { "not run" };

            MarklinControlStation.exitUnconnected(scratch, () ->
            {
                exits[0]++;
                addressWhenItEnded[0] = scratch.get(key, null);
            });

            assertNull(scratch.get(key, null), "Exit leaves the saved address in place, so the next start asks the same"
                + " question about the same address");
            assertEquals(exits[0], 1, "Exit must end the application exactly once");
            assertNull(addressWhenItEnded[0], "the address is forgotten after the application has ended, which means"
                + " never");
            assertEquals(scratch.get("exitUnconnectedOther", null), "kept", "Exit forgets the address and nothing else");

            gone.removeNode();

            exits[0] = 0;

            MarklinControlStation.exitUnconnected(gone, () -> exits[0]++);

            assertEquals(exits[0], 1, "preferences that refuse the removal must not stop Exit from ending the"
                + " application");
        }
        finally
        {
            try
            {
                scratch.removeNode();
            }
            catch (IllegalStateException alreadyGone)
            {
                // A broken Exit removed it; the claim's own failure says so
            }

            try
            {
                gone.removeNode();
            }
            catch (IllegalStateException alreadyGone)
            {
                // The claim removed it
            }

            root.flush();
        }
    }

    /**
     * The Exit the dialog reaches is the one that forgets the real address and ends with code 1 (OB-338); the text is
     * read, with the comments out.
     *
     * MUTATION: wire the constructor to anything but `exitUnconnected`, or pass another node, another code or another
     * exit in the no-argument method, and this fails.
     */
    @Test
    public void testExitUnconnectedForgetsTheRealAddressAndEndsWithCodeOne() throws Exception
    {
        String code = codeOf(SourceOf.allCode());

        assertTrue(code.contains("asker, MarklinControlStation::exitUnconnected)"),
            "an Exit answer is not wired to the method that forgets the saved address");
        assertTrue(code.contains("private static void exitUnconnected() {"
            + " exitUnconnected(Preference.node(), () -> System.exit(1)); }"),
            "the method an Exit answer reaches does not forget the address in the operator's preferences and end with"
            + " code 1");
    }

    /**
     * The popup answers by its buttons: Resync resyncs, and Exit or the close box leave (OB-338).  Calls the real
     * `offerResync` from a non-event thread, and also reads what it says and that it stands over the window.
     *
     * MUTATION: map any of the three answers the other way in `offerResync`, and this fails.
     */
    @Test
    public void testTheResyncPopupAnswersByItsButtons() throws Exception
    {
        Display.needed("the popup is a window");

        final TrainControlUI ui = SandboxedWindow.build();

        try
        {
            assertTrue(askAndAnswer(ui, "ui.startupSyncResync"), "Resync must come back as an answer to sync again");
            assertFalse(askAndAnswer(ui, "ui.main.toolbar.exit"), "Exit must come back as an answer to leave");
            assertFalse(askAndAnswer(ui, null), "the close box must come back as an answer to leave");
        }
        finally
        {
            Questions.closeAll();
            Components.run(() ->
            {
                MainWindow.call(ui, "stopDrivingTrainsFromTheWholeWindow");
                ui.dispose();
            });
        }
    }

    /** Asks through the window's `offerResync` from a worker thread and answers the popup; a null button closes it. */
    private static boolean askAndAnswer(TrainControlUI ui, String button) throws Exception
    {
        final String reason = "SocketTimeoutException: connect timed out";
        final Boolean[] answer = new Boolean[1];
        final Throwable[] failed = new Throwable[1];

        Thread worker = new Thread(() ->
        {
            try
            {
                answer[0] = ui.offerResync(reason);
            }
            catch (Throwable t)
            {
                failed[0] = t;
            }
        }, "resync-asker");

        worker.setDaemon(true);
        worker.start();

        String title = I18n.t("ui.startupSyncFailedTitle");
        JDialog popup = Questions.awaitTitled(title, null, "no popup titled \"" + title + "\" appeared");

        Components.settle();

        List<String> says = new ArrayList<>();

        for (JLabel label : Components.all(popup, JLabel.class, null)) says.add(label.getText());

        assertSame(popup.getOwner(), ui, "the popup must stand over the window, or it can be hidden behind it");
        assertTrue(popup.isAlwaysOnTop(), "and be on top, or the splash and other windows can cover it");
        assertTrue(says.stream().anyMatch(text -> String.valueOf(text).contains(reason)),
            "the popup must say what went wrong: " + says);

        if (button == null)
        {
            Components.run(() -> popup.dispatchEvent(new WindowEvent(popup, WindowEvent.WINDOW_CLOSING)));
        }
        else
        {
            AbstractButton pressed = Components.withText(popup, I18n.t(button));

            assertNotNull(pressed, "the popup has no button labelled " + I18n.t(button));
            Components.press(pressed);
        }

        worker.join(10000);

        assertFalse(worker.isAlive(), "offerResync did not return once the popup was answered");
        assertNull(failed[0], "offerResync failed: " + failed[0]);
        assertNotNull(answer[0], "offerResync gave no answer");

        return answer[0];
    }

    /** Source as code: the comments taken out and every run of white space made one space. */
    private static String codeOf(String text)
    {
        return SourceOf.withoutComments(text).replaceAll("\\s+", " ");
    }

    /**
     * A private nanosecond window of the station, as milliseconds, read by reflection so a claim waits for the
     * station's own rule instead of a number of its own.
     */
    private static long millisOf(String nanosConstant) throws Exception
    {
        return (Long) Reflect.get(MarklinControlStation.class, null, nanosConstant) / 1000000L;
    }

    /** What a call of a stand-in does: given its name and first argument, what it answers, null for nothing. */
    private interface Answers
    {
        Object to(String call) throws Exception;
    }

    /** A stand-in of this type that answers as told; a call answered null does nothing. */
    private static <T> T recording(Class<T> type, Answers answers)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
        {
            Object answer = answers.to(method.getName() + (args == null ? "" : " " + args[0]));

            if (answer != null || method.getReturnType() == void.class) return answer;
            if (method.getReturnType() == boolean.class) return false;
            if (method.getReturnType() == int.class) return 0;
            if (method.getReturnType() == long.class) return 0L;

            return method.getReturnType() == double.class ? 0.0 : null;
        }));
    }

    /** The run's own copy of a data file, or a skip where the run has none: these tests write the file. */
    private static File runsOwnFile(String name)
    {
        if (System.getProperty(Util.DATA_DIR_PROPERTY) == null)
        {
            throw new SkipException("Not run here: this writes " + name + ", so it runs only where the run has"
                + " its own copy of the data (one.sh, battery.sh)");
        }

        return new File(Util.dataPath(name));
    }

    /** Saving the UI state writes the diagram windows' titles into the preferences: a run's own node, never the real one. */
    private static void needsPreferencesOfItsOwn()
    {
        if (System.getProperty(Util.PREFERENCES_PROPERTY) == null)
        {
            throw new SkipException("Not run here: saving the UI state can write the preferences, so this runs"
                + " only where the run has its own (one.sh, battery.sh)");
        }
    }

    /** The run's own backup folder. */
    private static final File BACKUPS = new File(Util.dataPath(Util.BACKUP_FOLDER));

    /** The names of the files in a folder, or none if it does not exist. */
    private static Set<String> names(File folder)
    {
        Set<String> out = new HashSet<>();

        String[] list = folder.list();

        if (list != null) out.addAll(Arrays.asList(list));

        return out;
    }

    /** How many backups, other than those listed before, hold exactly these bytes. */
    private static int keptCopies(Set<String> before, byte[] content) throws Exception
    {
        int kept = 0;

        for (String name : names(BACKUPS))
        {
            if (before.contains(name)) continue;

            File file = new File(BACKUPS, name);

            if (file.isFile() && Arrays.equals(Files.readAllBytes(file.toPath()), content)) kept++;
        }

        return kept;
    }

    /**
     * Makes only the copy of an unreadable file fail for the next minute: a folder, with a file in it, at every name
     * the copy could be given.  Undone by unblock.
     */
    private static void blockTheCopy(String fileName, List<File> made) throws Exception
    {
        // The middle of each second from the one before this to a minute after: a name is to the second, and a time
        // exactly on the minute would be written without its seconds
        long now = System.currentTimeMillis();
        long first = now - now % 1000 - 1000 + 500;

        for (long t = first; t <= now + 60000; t += 1000)
        {
            File folder = new File(Util.getBackupPath(
                Util.unreadableCopyName(t, fileName)));

            if (folder.exists()) continue;

            assertTrue(folder.mkdirs(), "the fixture could not make " + folder);
            made.add(folder);

            File inside = new File(folder, "blocker");
            Files.write(inside.toPath(), new byte[]{ 1 });
            made.add(inside);
        }
    }

    /** Removes what blockTheCopy made, innermost first. */
    private static void unblock(List<File> made) throws Exception
    {
        for (int i = made.size() - 1; i >= 0; i--)
        {
            Files.deleteIfExists(made.get(i).toPath());
        }

        made.clear();
    }

    /** What a claim does with the backup of a window with just what a backup reads, and with its menu item. */
    private interface Backing
    {
        void run(BackupAction backup, JMenuItem menu) throws Exception;
    }

    /**
     * A station that answers a backup's questions: saves fine, exports `routes` (or throws when it is null), says
     * whether it is in debug, and records every log line.
     */
    private static Object backupStation(String routes, boolean debug, List<String> logged)
    {
        return recording(ViewListener.class, call ->
        {
            if (call.startsWith("exportRoutes") && routes == null) throw new Exception("routes are locked");
            if (call.startsWith("exportRoutes")) return routes;
            if (call.startsWith("isDebug")) return debug;
            if (call.startsWith("log ")) logged.add(call.substring("log ".length()));

            return null;
        });
    }

    /** A main window with no constructor run, with just what its save reads; without `pages` the save throws. */
    private static TrainControlUI aWindowToSave(Object station, boolean pages) throws Exception
    {
        TrainControlUI ui = aWindowOf(station);

        MainWindow.set(ui, "buttonMapping", new HashMap<Integer, JButton>());
        if (pages) MainWindow.set(ui, "pageNames", new HashMap<Integer, String>());
        MainWindow.set(ui, "locMapping", new ArrayList<>(Collections.singletonList(new HashMap<JButton, Locomotive>())));
        MainWindow.set(ui, "popups", new ArrayList<>());

        return ui;
    }

    private static TrainControlUI aWindowOf(Object station) throws Exception
    {
        TrainControlUI ui = Reflect.unconstructed(TrainControlUI.class);

        MainWindow.set(ui, "model", station);

        return ui;
    }

    /**
     * Runs `body` on a window with just what a backup reads (`pages` false leaves the page names out, so the window's
     * own save throws), the run's database present, and puts the run's files and backup folder back after.
     */
    private static void backingUp(Object station, boolean pages, Backing body) throws Exception
    {
        File live = runsOwnFile(MarklinControlStation.DATA_FILE_NAME);

        needsPreferencesOfItsOwn();

        SavedData found = SavedData.take();
        JMenuItem menu = new JMenuItem();

        try
        {
            if (!live.exists()) Files.write(live.toPath(), new byte[] {1});

            body.run(new BackupAction(aWindowToSave(station, pages), menu), menu);
        }
        finally
        {
            found.putBack();
        }
    }

    /** What a backup could not save. */
    @SuppressWarnings("unchecked")
    private static List<String> unsavedOf(Object outcome) throws Exception
    {
        return (List<String>) Reflect.get(outcome.getClass(), outcome, "unsaved");
    }

    /** The archive a backup wrote, or null. */
    private static File archiveOf(Object outcome) throws Exception
    {
        return (File) Reflect.get(outcome.getClass(), outcome, "archive");
    }

    /**
     * A backup whose routes cannot be exported still writes the rest of the archive, and says so: `routes.json` is
     * named among what could not be saved, the archive has the database and no routes, and no temporary copy of the
     * routes is left in the temporary folder.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, leave `unsaved.add("routes.json: " + routes)` out of the catch, and the
     * backup says nothing about the routes.
     */
    @Test
    public void testABackupWhoseRoutesCannotBeExportedStillWritesTheRestAndSaysSo() throws Exception
    {
        File temp = new File(System.getProperty("java.io.tmpdir"));

        Set<String> tempBefore = names(temp);

        backingUp(backupStation(null, false, new ArrayList<>()), true, (backup, menu) ->
        {
            Object outcome = backup.writeTheBackup(false);

            File archive = archiveOf(outcome);

            assertNotNull(archive, "the rest of the archive was not written");

            List<String> unsaved = unsavedOf(outcome);

            assertTrue(unsaved.stream().anyMatch(part -> part.startsWith("routes.json: ")), "the backup does not name the"
                + " routes as not saved: " + unsaved);

            try (ZipFile zip = new ZipFile(archive))
            {
                assertNotNull(zip.getEntry(MarklinControlStation.DATA_FILE_NAME), "the archive lacks the database");
                assertNull(zip.getEntry("routes.json"), "the archive holds routes that were never exported");
            }
        });

        for (String name : names(temp))
        {
            assertFalse(!tempBefore.contains(name) && name.startsWith("tc-routes"), "a temporary copy of the routes was"
                + " left behind: " + name);
        }
    }

    /**
     * A backup that throws part way (here the window's own save, with no page names) is not lost: the failure is listed
     * as not saved, no archive is reported, and File &gt; Backup is given back to the user.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, catch only `IllegalStateException` instead of `RuntimeException`, and
     * the failure escapes the backup.
     */
    @Test
    public void testABackupThatThrowsIsListedAsUnsavedAndGivesTheMenuBack() throws Exception
    {
        backingUp(backupStation("{}", false, new ArrayList<>()), false, (backup, menu) ->
        {
            Object outcome = backup.writeTheBackup(false);

            assertNull(archiveOf(outcome), "an archive was reported for a backup that threw");

            assertEquals(unsavedOf(outcome).size(), 1, "the failure is not listed once: " + unsavedOf(outcome));
            assertTrue(unsavedOf(outcome).toString().contains("NullPointerException"), "the failure is not named: "
                + unsavedOf(outcome));

            assertTrue(menu.isEnabled(), "File > Backup stayed grayed after the failed backup");
        });
    }

    /**
     * In debug the same failure is also written to the log, for whoever is looking into it.
     *
     * MUTATION: in `BackupAction.writeTheBackup`, drop the `isDebug()` log call, and nothing is logged.
     */
    @Test
    public void testABackupThatThrowsIsLoggedInDebug() throws Exception
    {
        List<String> logged = new ArrayList<>();

        backingUp(backupStation("{}", true, logged), false, (backup, menu) -> backup.writeTheBackup(false));

        assertTrue(logged.stream().anyMatch(line -> line.contains("NullPointerException")), "the failure is not in the"
            + " debug log: " + logged);
    }

    /**
     * A fold of the stopped run that throws is named for the backup to list as not saved, and logged, rather than
     * stopping the backup.
     *
     * MUTATION: in `BackupAction.foldTheStoppedRun`, leave out the `catch (RuntimeException e)`, and the throw
     * reaches the menu.
     */
    @Test
    public void testAFoldThatThrowsIsNamedForTheBackupAndLogged() throws Exception
    {
        List<String> logged = new ArrayList<>();

        String said = BackupAction.foldTheStoppedRun(aWindowOf(backupStation("{}", false, logged)));

        assertNotNull(said, "a fold that could not run was not named");
        assertEquals(logged.size(), 1, "the failed fold was not logged once: " + logged);
    }

    /**
     * A question a backup cannot put on screen (here the dialog cannot open) is answered no: the Central Station's
     * layout, a network fetch of every page, is never fetched unasked, and the reason is logged.
     *
     * MUTATION: in `BackupAction.askOnEventThread`, set the answer to yes in the `InvocationTargetException` catch, and
     * the unasked question counts as yes.
     */
    @Test(timeOut = 60000)
    public void testAQuestionThatCannotBeAskedIsNo() throws Exception
    {
        List<String> logged = new ArrayList<>();

        BackupAction backup = new BackupAction(aWindowOf(backupStation("{}", false, logged)), null);

        assertEquals(Reflect.<Boolean>call(BackupAction.class, backup, "askOnEventThread", "Fetch the layout?"),
            Boolean.FALSE, "a question that could not be asked was taken as yes");
        assertEquals(logged.size(), 1, "why it could not be asked was not logged: " + logged);
    }

    /**
     * A failed sync's reason is that sentence for its failure: no answer, from a port nothing listens on.
     *
     * MUTATION: as below.
     */
    @Test
    public void testASyncNobodyAnswersSaysSoInPlainWords() throws Exception
    {
        withTheStationAt(NOBODY, () ->
        {
            assertTrue(model.syncWithCS2() < 0);
            assertEquals(model.getLastSyncError(), I18n.t("sync.failedNoAnswer"));
        });
    }

    /** What went wrong, in the shape the JDK gives it, the sentence for it, and what the sentence names. */
    @DataProvider
    public Object[][] failures() throws Exception
    {
        Constructor<CS2File.CutOffException> cutOff = CS2File.CutOffException.class.getDeclaredConstructor(String.class,
            String.class);

        cutOff.setAccessible(true);

        return new Object[][]
        {
            {"the answer ended early", new SocketException("Unexpected end of file from server"), "sync.failedInterrupted",
                new Object[0]},
            {"the answer stopped coming", new SocketTimeoutException("Read timed out"), "sync.failedInterrupted",
                new Object[0]},
            {"nobody answered", new SocketTimeoutException("connect timed out"), "sync.failedNoAnswer", new Object[0]},
            {"no such name", new UnknownHostException("cs3"), "sync.failedNoAnswer", new Object[0]},
            {"a file cut off", cutOff.newInstance("http://10.0.0.5/config/magnetartikel.cs2",
                "stopped after 0 of 13044 bytes"),
                "sync.failedCutOff", new Object[] {"magnetartikel.cs2"}},
            {"a file refused", new IOException("Server returned HTTP response code: 403 for URL: "
                + "http://10.0.0.5/config/geraet.vrs"), "sync.failedRefused", new Object[] {"geraet.vrs", "403"}},
            {"a file missing", new FileNotFoundException("http://10.0.0.5/config/lokomotive.cs2"), "sync.failedMissing",
                new Object[] {"lokomotive.cs2"}},
            {"a file that does not read", new JSONException("Expected a ',' or '}'"), "sync.failedUnreadable", new Object[0]},
        };
    }

    /**
     * Each kind of failure is said in one plain sentence, never the exception, a URL or a byte count.
     *
     * MUTATION: return `failure.toString()` from `MarklinControlStation.describe`, or send one kind to another kind's
     * sentence, and this fails.
     */
    @Test(dataProvider = "failures")
    public void testAFailedSyncSaysWhatWentWrongInPlainWords(String failure, Exception thrown, String sentence, Object[] named)
    {
        String said = Reflect.call(MarklinControlStation.class, null, "describe", thrown);

        assertEquals(said, named.length == 0 ? I18n.t(sentence) : I18n.f(sentence, named), "for " + thrown);
        assertFalse(said.contains("Exception") || said.contains("http") || said.contains("bytes"), "plain: " + said);
    }
}
