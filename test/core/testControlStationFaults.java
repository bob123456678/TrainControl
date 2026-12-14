package core;

import org.traincontrol.util.Preference;
import org.traincontrol.gui.TrainControlUI;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.marklin.udp.CS2Message;
import support.Reflect;
import support.SourceOf;
import static org.traincontrol.marklin.MarklinControlStation.init;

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

        model = init(null, true, false, false, true);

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

        // The echo is handled on the message processor, so poll rather than assume
        long deadline = System.currentTimeMillis() + 5000;

        while (model.getTimeSinceLastPing() > 0 && System.currentTimeMillis() < deadline)
        {
            Thread.sleep(20);
        }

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
        java.io.File missing = java.io.File.createTempFile("tc-absent", ".data");
        assertTrue(missing.delete(), "the point of this one is that the file is not there");

        model.restoreState(missing.getAbsolutePath());

        assertFalse(model.isDatabaseLoadFailed(),
            "a database that is not there is a first launch, and there is nothing to lose - "
            + "treating it as a failure would warn about data nobody has");

        java.io.File corrupt = java.io.File.createTempFile("tc-corrupt", ".data");

        try (java.io.FileOutputStream out = new java.io.FileOutputStream(corrupt))
        {
            out.write("this is not an object stream".getBytes("UTF-8"));
        }

        model.restoreState(corrupt.getAbsolutePath());

        assertTrue(model.isDatabaseLoadFailed(),
            "a database file that is THERE and will not read is not a first launch.  Read as one, "
            + "the empty database it leaves behind gets saved over the real thing on the way out, "
            + "and every locomotive customization is gone with no undo");

        corrupt.delete();

        // Put the shared model back: the flag is process-global and a leftover would keep a needless copy.
        model.restoreState(missing.getAbsolutePath());

        assertFalse(model.isDatabaseLoadFailed(), "the flag should not outlive this test");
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
        java.io.File corrupt = java.io.File.createTempFile("tc-corrupt", ".data");
        java.io.File missing = java.io.File.createTempFile("tc-absent", ".data");

        assertTrue(missing.delete(), "the reset below needs a file that is not there");

        try
        {
            java.nio.file.Files.write(corrupt.toPath(), "this is not an object stream".getBytes("UTF-8"));

            model.restoreState(corrupt.getAbsolutePath());

            assertTrue(model.isDatabaseLoadFailed(), "precondition: the corrupt file read as a good database");

            org.traincontrol.util.Util.writeAtomically(corrupt, out -> out.write("recovered".getBytes("UTF-8")));

            assertEquals(new String(java.nio.file.Files.readAllBytes(corrupt.toPath()), "UTF-8"), "recovered",
                "the corrupt database was not replaced");
        }
        finally
        {
            corrupt.delete();

            // The mark is state on the model every test here shares
            model.restoreState(missing.getAbsolutePath());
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
        java.io.File stranger = java.io.File.createTempFile("tc-not-a-list", ".data");

        java.io.File missing = java.io.File.createTempFile("tc-absent", ".data");

        assertTrue(missing.delete(), "the reset below needs a file that is not there");

        try
        {
            try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(
                new java.io.FileOutputStream(stranger)))
            {
                out.writeObject("a perfectly good object, and not a locomotive database");
            }

            java.util.List<?> restored = model.restoreState(stranger.getAbsolutePath());

            assertTrue(restored.isEmpty(), "precondition: a file holding no locomotives restored some");

            assertTrue(model.isDatabaseLoadFailed(), "a database file that is THERE and holds something other than a"
                + " locomotive list was taken as a good load.  The application runs with an empty database, and the"
                + " save on the way out writes that over the file with no copy kept - every locomotive customization"
                + " gone (GSP-C1)");
        }
        finally
        {
            stranger.delete();

            // The mark is state on the model every test here shares
            model.restoreState(missing.getAbsolutePath());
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

        layout.timetable().setTimetableSequential(true);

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
        java.util.Map<String, String> record = new java.util.HashMap<>();

        record.put("_type", "lokomotive");
        record.put("name", "TC_MFX_NO_ADDRESS");
        record.put("typ", "mfx");

        // No "adresse" at all, which is the case the fallback exists for
        record.put("uid", "0x4005");

        java.util.List<java.util.Map<String, String>> records = new java.util.LinkedList<>();
        records.add(record);

        java.util.List<MarklinLocomotive> parsed =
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
        java.io.File live = runsOwnFile(MarklinControlStation.DATA_FILE_NAME);

        byte[] was = live.exists() ? java.nio.file.Files.readAllBytes(live.toPath()) : null;

        byte[] unreadable = truncatedObjectStream();

        java.io.File backups = new java.io.File(org.traincontrol.util.Util.dataPath(org.traincontrol.util.Util.BACKUP_FOLDER));
        boolean hadBackups = backups.isDirectory();
        java.util.Set<String> before = names(backups);
        java.util.List<java.io.File> blockers = new java.util.ArrayList<>();

        try
        {
            java.nio.file.Files.write(live.toPath(), unreadable);

            model.restoreState(live.getPath());

            assertTrue(model.isDatabaseLoadFailed(), "precondition: the truncated file read as a first launch");

            blockTheCopy(MarklinControlStation.DATA_FILE_NAME, blockers);

            model.saveState(false);

            assertEquals(java.nio.file.Files.readAllBytes(live.toPath()), unreadable, "the unreadable locomotive database"
                + " could not be copied aside, and the save replaced it anyway - no copy kept anywhere, and every"
                + " locomotive's functions, icons, notes and statistics gone (BPV-C7, RLD-B1)");

            unblock(blockers);

            model.saveState(false);

            assertEquals(keptCopies(backups, before, unreadable), 1, "the save after the copy became possible did not"
                + " keep the unreadable file");

            assertFalse(java.util.Arrays.equals(java.nio.file.Files.readAllBytes(live.toPath()), unreadable), "once the"
                + " unreadable file was kept, the save must go ahead - refusing for ever would lose whatever the session"
                + " did");
        }
        finally
        {
            unblock(blockers);

            putBack(live, was);

            forgetNew(backups, before, hadBackups);

            // The mark is state on the model every test here shares
            java.io.File missing = java.io.File.createTempFile("tc-absent", ".data");

            missing.delete();

            model.restoreState(missing.getAbsolutePath());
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
        java.io.File live = runsOwnFile("UIState.data");

        // The save ends by writing the diagram windows' titles into the preferences, where it remembers window
        // positions: a run's own preference node, never the real one.
        if (System.getProperty(org.traincontrol.util.Util.PREFERENCES_PROPERTY) == null)
        {
            throw new org.testng.SkipException("Not run here: saving the UI state can write the preferences, so this runs"
                + " only where the run has its own (one.sh, battery.sh)");
        }

        org.traincontrol.gui.TrainControlUI ui = windowless();

        set(ui, "model", java.lang.reflect.Proxy.newProxyInstance(org.traincontrol.model.ViewListener.class.getClassLoader(),
            new Class<?>[]{ org.traincontrol.model.ViewListener.class }, (proxy, method, args) ->
            {
                return doesNothing(method);
            }));
        set(ui, "buttonMapping", new java.util.HashMap<Integer, javax.swing.JButton>());
        set(ui, "pageNames", new java.util.HashMap<Integer, String>());

        java.util.List<java.util.HashMap<javax.swing.JButton, org.traincontrol.base.Locomotive>> pages
            = new java.util.ArrayList<>();

        pages.add(new java.util.HashMap<>());

        set(ui, "locMapping", pages);
        set(ui, "popups", new java.util.ArrayList<>());
        set(ui, "autonomyLifecycle", new org.traincontrol.gui.autonomy.AutonomyLifecycle(ui, null));

        byte[] was = live.exists() ? java.nio.file.Files.readAllBytes(live.toPath()) : null;

        byte[] unreadable = truncatedObjectStream();

        java.io.File backups = new java.io.File(org.traincontrol.util.Util.dataPath(org.traincontrol.util.Util.BACKUP_FOLDER));
        boolean hadBackups = backups.isDirectory();
        java.util.Set<String> before = names(backups);
        java.util.List<java.io.File> blockers = new java.util.ArrayList<>();

        try
        {
            java.nio.file.Files.write(live.toPath(), unreadable);

            Reflect.call(TrainControlUI.class, ui, "restoreState");

            blockTheCopy("UIState.data", blockers);

            Reflect.<String>call(TrainControlUI.class, ui, "saveState", false);

            assertEquals(java.nio.file.Files.readAllBytes(live.toPath()), unreadable, "the unreadable UI state file could"
                + " not be copied aside, and the save replaced it anyway - no copy kept anywhere, and every key mapping"
                + " and page name gone (BPV-C7, RLD-B1)");

            unblock(blockers);

            Reflect.<String>call(TrainControlUI.class, ui, "saveState", false);

            assertEquals(keptCopies(backups, before, unreadable), 1, "the save after the copy became possible did not"
                + " keep the unreadable file");

            assertFalse(java.util.Arrays.equals(java.nio.file.Files.readAllBytes(live.toPath()), unreadable), "once the"
                + " unreadable file was kept, the save must go ahead - refusing for ever would lose whatever the session"
                + " did");
        }
        finally
        {
            unblock(blockers);

            putBack(live, was);

            forgetNew(backups, before, hadBackups);
        }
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
        java.io.File live = runsOwnFile(MarklinControlStation.DATA_FILE_NAME);

        byte[] was = live.exists() ? java.nio.file.Files.readAllBytes(live.toPath()) : null;

        try
        {
            if (was == null) java.nio.file.Files.write(live.toPath(), new byte[]{ 1 });

            byte[] before = java.nio.file.Files.readAllBytes(live.toPath());

            String why;

            try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(live, "r"))
            {
                why = model.saveState(false);
            }

            assertEquals(java.nio.file.Files.readAllBytes(live.toPath()), before, "precondition: the held file was"
                + " written after all");

            assertNotNull(why, "the save of a held locomotive database said nothing, so the exit closes and the"
                + " session's locomotive changes are lost unseen");

            assertNull(model.saveState(false), "the save of a free locomotive database said it failed");
        }
        finally
        {
            putBack(live, was);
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
        backingUp(model, true, (ui, menu) ->
        {
            Object outcome;

            try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(runsOwnFile(
                MarklinControlStation.DATA_FILE_NAME), "r"))
            {
                outcome = outcomeOf(ui);
            }

            java.util.List<String> unsaved = unsavedOf(outcome);

            assertFalse((Boolean) Reflect.method(outcome.getClass(), "isComplete").invoke(outcome), "a backup taken while"
                + " the locomotive database could not be saved called itself complete, and holds the database from the"
                + " last exit: " + unsaved);

            String said = org.traincontrol.util.I18n.f("ui.backupHasItAsLastSaved", MarklinControlStation.DATA_FILE_NAME,
                "\n");

            String lead = said.substring(0, said.indexOf('\n'));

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
        final int[] syncs = {0};
        final int[] exits = {0};
        final java.util.List<String> asked = new java.util.ArrayList<>();
        final String[] reason = {null};

        int result = MarklinControlStation.syncUntilConnected(
            () ->
            {
                syncs[0]++;

                if (syncs[0] < 3)
                {
                    reason[0] = "attempt " + syncs[0] + " failed";

                    return -1;
                }

                reason[0] = null;

                return 4;
            },
            () -> reason[0],
            error ->
            {
                asked.add(error);

                return true;
            },
            () -> exits[0]++);

        assertEquals(asked, java.util.Arrays.asList("attempt 1 failed", "attempt 2 failed"),
            "each failure must be asked about once, with the reason that failure gave");
        assertEquals(syncs[0], 3, "the sync must be made again after each Resync, until it works");
        assertEquals(exits[0], 0, "nobody chose Exit, so nothing may exit");
        assertTrue(result >= 0, "the third sync worked, so the start must end connected: the constructor turns"
            + " communication on for a result that is not negative");
    }

    /**
     * Choosing Exit exits, once, and syncs no more (OB-338): on the first failure, and after one Resync has failed too.
     *
     * MUTATION: sync again after Exit, or never call the exit, and this fails.
     */
    @Test
    public void testChoosingExitExitsOnceAndSyncsNoMore()
    {
        final int[] syncs = {0};
        final int[] exits = {0};
        final java.util.List<String> asked = new java.util.ArrayList<>();

        int result = MarklinControlStation.syncUntilConnected(
            () ->
            {
                syncs[0]++;

                return -1;
            },
            () -> "the station said no",
            error ->
            {
                asked.add(error);

                return false;
            },
            () -> exits[0]++);

        assertEquals(exits[0], 1, "Exit on the first failure must exit, once");
        assertEquals(syncs[0], 1, "and not sync again once the user has chosen to leave");
        assertEquals(asked.size(), 1, "nor ask again");
        assertTrue(result < 0, "an exit is not a connection");

        syncs[0] = 0;
        exits[0] = 0;
        asked.clear();

        final java.util.Iterator<Boolean> answers = java.util.Arrays.asList(true, false).iterator();

        result = MarklinControlStation.syncUntilConnected(
            () ->
            {
                syncs[0]++;

                return -1;
            },
            () -> "still no",
            error ->
            {
                asked.add(error);

                return answers.next();
            },
            () -> exits[0]++);

        assertEquals(syncs[0], 2, "one Resync is one more sync, and the Exit after it is no more");
        assertEquals(asked.size(), 2, "two failures, two questions");
        assertEquals(exits[0], 1, "and the Exit exits once");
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
        for (int worked : new int[]{0, 7})
        {
            final int[] syncs = {0};
            final int[] asks = {0};
            final int[] exits = {0};

            int result = MarklinControlStation.syncUntilConnected(
                () ->
                {
                    syncs[0]++;

                    return worked;
                },
                () -> null,
                error ->
                {
                    asks[0]++;

                    return true;
                },
                () -> exits[0]++);

            assertEquals(result, worked, "the sync's own result must come back unchanged");
            assertEquals(syncs[0], 1, "a sync that worked is not repeated");
            assertEquals(asks[0], 0, "a sync that worked leaves nothing to ask (result " + worked + ")");
            assertEquals(exits[0], 0, "and nothing to exit");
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
        final java.util.List<String> viewAsked = new java.util.ArrayList<>();
        final boolean[] viewAnswer = {true};
        org.traincontrol.model.View view = recordingView(viewAsked, viewAnswer);

        java.util.function.Predicate<String> noStation = MarklinControlStation.resyncAsker(null, false, view);
        java.util.function.Predicate<String> blankStation = MarklinControlStation.resyncAsker("  ", false, view);
        java.util.function.Predicate<String> simulated = MarklinControlStation.resyncAsker("192.168.1.5", true, view);
        java.util.function.Predicate<String> noWindow = MarklinControlStation.resyncAsker("192.168.1.5", false, null);

        assertNull(noStation, "no address is no station to reach");
        assertNull(blankStation, "and a blank one is no address");
        assertNull(simulated, "a simulation has no station, so a sync that fails there is the expected result");
        assertNull(noWindow, "with no window there is nobody to ask");

        for (java.util.function.Predicate<String> asker : java.util.Arrays.asList(noStation, blankStation, simulated, noWindow))
        {
            final int[] syncs = {0};
            final int[] exits = {0};

            int result = MarklinControlStation.syncUntilConnected(
                () ->
                {
                    syncs[0]++;

                    return -1;
                },
                () -> "unreachable", asker, () -> exits[0]++);

            assertEquals(syncs[0], 1, "with nobody to ask, the one sync is all there is");
            assertEquals(exits[0], 0, "and a failure then is not an exit: the application starts without the station");
            assertTrue(result < 0, "and reports that it did not connect");
        }

        assertTrue(viewAsked.isEmpty(), "the window must not have been asked in any of those cases");

        java.util.function.Predicate<String> asker = MarklinControlStation.resyncAsker("192.168.1.5", false, view);

        assertNotNull(asker, "with a station, a window and a real start, there is somebody to ask");
        assertTrue(asker.test("connection refused"), "the window's answer to resync must come back as true");

        viewAnswer[0] = false;

        assertFalse(asker.test("timed out"), "and its answer to exit as false");
        assertEquals(viewAsked, java.util.Arrays.asList("connection refused", "timed out"),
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
        String was = support.TestStationAddress.get();

        // The sync replaces the model's file parser, which every test here shares: put back as it was, with the address
        java.lang.reflect.Field parser = Reflect.field(MarklinControlStation.class, "fileParser");
        Object parserWas = parser.get(model);

        try
        {
            support.TestStationAddress.set("127.0.0.1:1");

            assertTrue(model.syncWithCS2() < 0, "a station that refuses every connection cannot be synced with");

            String reason = model.getLastSyncError();

            assertNotNull(reason, "the failure's reason must be kept");
            assertFalse(reason.trim().isEmpty(), "and must say something");
        }
        finally
        {
            support.TestStationAddress.set(was);

            parser.set(model, parserWas);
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
        String was = support.TestStationAddress.get();
        boolean wasDebug = model.isDebug();

        final String switchName = "traincontrol.failFirstSyncs";

        // The sync replaces the model's file parser, which every test here shares: put back as it was, with the address
        java.lang.reflect.Field parser = Reflect.field(MarklinControlStation.class, "fileParser");
        Object parserWas = parser.get(model);

        try
        {
            support.TestStationAddress.set(support.TestStationAddress.NOWHERE);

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
                "the third sync must go on to the station, not fail for the switch again: " + model.getLastSyncError());

            System.setProperty(switchName, "2");
            model.debug(true);
            model.debug(false);

            model.syncWithCS2();

            assertFalse(String.valueOf(model.getLastSyncError()).contains(switchName),
                "with debug off the switch must be ignored, but the sync said: " + model.getLastSyncError());
        }
        finally
        {
            System.clearProperty(switchName);

            // Re-armed from the cleared property, so no count is left over in the shared station
            model.debug(true);

            model.debug(wasDebug);

            support.TestStationAddress.set(was);

            parser.set(model, parserWas);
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

        java.util.regex.Matcher builds = java.util.regex.Pattern.compile("new MarklinControlStation\\(([^;]*)\\);")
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
        java.util.prefs.Preferences root = org.traincontrol.gui.TrainControlUI.getPrefs();

        if (!root.absolutePath().startsWith("/" + org.traincontrol.util.Util.ISOLATED_PREFERENCES_ROOT + "/"))
        {
            throw new org.testng.SkipException("Not run here: this writes preferences, so it runs only where the run has"
                + " its own (one.sh, battery.sh)");
        }

        java.util.prefs.Preferences scratch = root.node("exitUnconnected");
        java.util.prefs.Preferences gone = root.node("exitUnconnectedRemoved");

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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new org.testng.SkipException("the popup needs a display");

        support.LayoutSandbox sandbox = null;
        final org.traincontrol.gui.TrainControlUI[] made = new org.traincontrol.gui.TrainControlUI[1];

        try
        {
            sandbox = support.LayoutSandbox.open();

            javax.swing.SwingUtilities.invokeAndWait(() -> made[0] = new org.traincontrol.gui.TrainControlUI());

            assertTrue(askAndAnswer(made[0], "ui.startupSyncResync"), "Resync must come back as an answer to sync again");
            assertFalse(askAndAnswer(made[0], "ui.main.toolbar.exit"), "Exit must come back as an answer to leave");
            assertFalse(askAndAnswer(made[0], null), "the close box must come back as an answer to leave");
        }
        finally
        {
            // Whatever a failed claim left standing, then the window
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window instanceof javax.swing.JDialog && window.isShowing()
                        && org.traincontrol.util.I18n.t("ui.startupSyncFailedTitle").equals(((javax.swing.JDialog) window).getTitle()))
                    {
                        window.dispose();
                    }
                }

                if (made[0] != null)
                {
                    Reflect.call(TrainControlUI.class, made[0], "stopDrivingTrainsFromTheWholeWindow");
                    made[0].dispose();
                }
            });

            if (sandbox != null) sandbox.close();
        }
    }

    /** Asks through the window's `offerResync` from a worker thread and answers the popup; a null button closes it. */
    private static boolean askAndAnswer(org.traincontrol.gui.TrainControlUI ui, String button) throws Exception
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

        String title = org.traincontrol.util.I18n.t("ui.startupSyncFailedTitle");
        javax.swing.JDialog dialog = null;

        for (long giveUp = System.currentTimeMillis() + 10000; dialog == null && System.currentTimeMillis() < giveUp; )
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing() && title.equals(((javax.swing.JDialog) window).getTitle()))
                {
                    dialog = (javax.swing.JDialog) window;
                }
            }

            if (dialog == null) Thread.sleep(50);
        }

        assertNotNull(dialog, "no popup titled \"" + title + "\" appeared");

        final javax.swing.JDialog popup = dialog;

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            assertSame(popup.getOwner(), ui, "the popup must stand over the window, or it can be hidden behind it");
            assertTrue(popup.isAlwaysOnTop(), "and be on top, or the splash and other windows can cover it");
            assertTrue(labelsOf(popup).stream().anyMatch(text -> text.contains(reason)),
                "the popup must say what went wrong: " + labelsOf(popup));

            if (button == null)
            {
                popup.dispatchEvent(new java.awt.event.WindowEvent(popup, java.awt.event.WindowEvent.WINDOW_CLOSING));

                return;
            }

            javax.swing.AbstractButton pressed = buttonLabelled(popup, org.traincontrol.util.I18n.t(button));

            assertNotNull(pressed, "the popup has no button labelled " + org.traincontrol.util.I18n.t(button));

            pressed.doClick();
        });

        worker.join(10000);

        assertFalse(worker.isAlive(), "offerResync did not return once the popup was answered");
        assertNull(failed[0], "offerResync failed: " + failed[0]);
        assertNotNull(answer[0], "offerResync gave no answer");

        return answer[0];
    }

    /** The button in a window with exactly this label, or null. */
    private static javax.swing.AbstractButton buttonLabelled(java.awt.Container container, String label)
    {
        for (java.awt.Component child : container.getComponents())
        {
            if (child instanceof javax.swing.AbstractButton && label.equals(((javax.swing.AbstractButton) child).getText()))
            {
                return (javax.swing.AbstractButton) child;
            }

            if (child instanceof java.awt.Container)
            {
                javax.swing.AbstractButton found = buttonLabelled((java.awt.Container) child, label);

                if (found != null) return found;
            }
        }

        return null;
    }

    /** Every label's text in a window, in the order they are found. */
    private static java.util.List<String> labelsOf(java.awt.Container container)
    {
        java.util.List<String> texts = new java.util.ArrayList<>();

        for (java.awt.Component child : container.getComponents())
        {
            if (child instanceof javax.swing.JLabel) texts.add(((javax.swing.JLabel) child).getText());

            if (child instanceof java.awt.Container) texts.addAll(labelsOf((java.awt.Container) child));
        }

        return texts;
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
        java.lang.reflect.Field window = Reflect.field(MarklinControlStation.class, nanosConstant);

        return window.getLong(null) / 1000000L;
    }

    /** What a proxy that does nothing answers to `method`: false, zero, or null. */
    private static Object doesNothing(java.lang.reflect.Method method)
    {
        Class<?> type = method.getReturnType();

        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;

        return null;
    }

    /** A view that records what it is asked to resync about and answers as told; every other call does nothing. */
    private static org.traincontrol.model.View recordingView(java.util.List<String> asked, boolean[] answer)
    {
        return (org.traincontrol.model.View) java.lang.reflect.Proxy.newProxyInstance(
            org.traincontrol.model.View.class.getClassLoader(), new Class<?>[]{ org.traincontrol.model.View.class },
            (proxy, method, args) ->
            {
                if (method.getName().equals("offerResync"))
                {
                    asked.add((String) args[0]);

                    return answer[0];
                }

                return doesNothing(method);
            });
    }

    /** The run's own copy of a data file, or a skip where the run has none: these tests write the file. */
    private static java.io.File runsOwnFile(String name)
    {
        if (System.getProperty(org.traincontrol.util.Util.DATA_DIR_PROPERTY) == null)
        {
            throw new org.testng.SkipException("Not run here: this writes " + name + ", so it runs only where the run has"
                + " its own copy of the data (one.sh, battery.sh)");
        }

        return new java.io.File(org.traincontrol.util.Util.dataPath(name));
    }

    /** A file that stops part way through its first object, as an interrupted copy or sync leaves one. */
    private static byte[] truncatedObjectStream()
    {
        return new byte[]{ (byte) 0xAC, (byte) 0xED, 0x00, 0x05, 0x73, 0x72 };
    }

    /** The names of the files in a folder, or none if it does not exist. */
    private static java.util.Set<String> names(java.io.File folder)
    {
        java.util.Set<String> out = new java.util.HashSet<>();

        String[] list = folder.list();

        if (list != null) out.addAll(java.util.Arrays.asList(list));

        return out;
    }

    /** How many files in the folder, other than those listed before, hold exactly these bytes. */
    private static int keptCopies(java.io.File folder, java.util.Set<String> before, byte[] content) throws Exception
    {
        int kept = 0;

        for (String name : names(folder))
        {
            if (before.contains(name)) continue;

            java.io.File file = new java.io.File(folder, name);

            if (file.isFile() && java.util.Arrays.equals(java.nio.file.Files.readAllBytes(file.toPath()), content)) kept++;
        }

        return kept;
    }

    /**
     * Makes only the copy of an unreadable file fail for the next minute: a folder, with a file in it, at every name
     * the copy could be given.  Undone by unblock.
     */
    private static void blockTheCopy(String fileName, java.util.List<java.io.File> made) throws Exception
    {
        // The middle of each second from the one before this to a minute after: a name is to the second, and a time
        // exactly on the minute would be written without its seconds
        long now = System.currentTimeMillis();
        long first = now - now % 1000 - 1000 + 500;

        for (long t = first; t <= now + 60000; t += 1000)
        {
            java.io.File folder = new java.io.File(org.traincontrol.util.Util.getBackupPath(
                org.traincontrol.util.Util.unreadableCopyName(t, fileName)));

            if (folder.exists()) continue;

            assertTrue(folder.mkdirs(), "the fixture could not make " + folder);
            made.add(folder);

            java.io.File inside = new java.io.File(folder, "blocker");
            java.nio.file.Files.write(inside.toPath(), new byte[]{ 1 });
            made.add(inside);
        }
    }

    /** Removes what blockTheCopy made, innermost first. */
    private static void unblock(java.util.List<java.io.File> made) throws Exception
    {
        for (int i = made.size() - 1; i >= 0; i--)
        {
            java.nio.file.Files.deleteIfExists(made.get(i).toPath());
        }

        made.clear();
    }

    /** The run's copy of a data file back as it was, or gone where there was none. */
    private static void putBack(java.io.File live, byte[] was) throws Exception
    {
        if (was == null) java.nio.file.Files.deleteIfExists(live.toPath());
        else java.nio.file.Files.write(live.toPath(), was);
    }

    /** Every file the test left in the backup folder removed, and the folder too where it was not there before. */
    private static void forgetNew(java.io.File backups, java.util.Set<String> before, boolean hadBackups) throws Exception
    {
        for (String name : names(backups))
        {
            if (!before.contains(name)) java.nio.file.Files.deleteIfExists(new java.io.File(backups, name).toPath());
        }

        if (!hadBackups) java.nio.file.Files.deleteIfExists(backups.toPath());
    }

    /** What a claim does with a window allocated without its constructor, backing up in the run's own data folder. */
    private interface Backing
    {
        void run(org.traincontrol.gui.TrainControlUI ui, javax.swing.JMenuItem menu) throws Exception;
    }

    /**
     * A station that answers a backup's questions: saves fine, exports `routes` (or throws when it is null), says
     * whether it is in debug, and records every log line.
     */
    private static Object backupStation(String routes, boolean debug, java.util.List<String> logged)
    {
        return java.lang.reflect.Proxy.newProxyInstance(org.traincontrol.model.ViewListener.class.getClassLoader(),
            new Class<?>[]{ org.traincontrol.model.ViewListener.class }, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "exportRoutes":
                        if (routes == null) throw new Exception("routes are locked");

                        return routes;
                    case "isDebug":
                        return debug;
                    case "log":
                        logged.add(String.valueOf(args[0]));

                        return null;
                    default:
                        return doesNothing(method);
                }
            });
    }

    /**
     * Runs `body` on a window with just what a backup reads (`pages` false leaves the page names out, so the window's
     * own save throws), the run's database present, and puts the run's files and backup folder back after.
     */
    private static void backingUp(Object station, boolean pages, Backing body) throws Exception
    {
        java.io.File live = runsOwnFile(MarklinControlStation.DATA_FILE_NAME);
        java.io.File windowState = runsOwnFile("UIState.data");

        if (System.getProperty(org.traincontrol.util.Util.PREFERENCES_PROPERTY) == null)
        {
            throw new org.testng.SkipException("Not run here: saving the UI state can write the preferences, so this runs"
                + " only where the run has its own (one.sh, battery.sh)");
        }

        org.traincontrol.gui.TrainControlUI ui = windowless();

        set(ui, "model", station);
        set(ui, "buttonMapping", new java.util.HashMap<Integer, javax.swing.JButton>());
        if (pages) set(ui, "pageNames", new java.util.HashMap<Integer, String>());
        set(ui, "locMapping", new java.util.ArrayList<>(java.util.Collections.singletonList(
            new java.util.HashMap<javax.swing.JButton, org.traincontrol.base.Locomotive>())));
        set(ui, "popups", new java.util.ArrayList<>());

        javax.swing.JMenuItem menu = new javax.swing.JMenuItem();

        set(ui, "backupDataMenuItem", menu);

        byte[] was = live.exists() ? java.nio.file.Files.readAllBytes(live.toPath()) : null;
        byte[] windowStateWas = windowState.exists() ? java.nio.file.Files.readAllBytes(windowState.toPath()) : null;

        java.io.File backups = new java.io.File(org.traincontrol.util.Util.dataPath(org.traincontrol.util.Util.BACKUP_FOLDER));
        boolean hadBackups = backups.isDirectory();
        java.util.Set<String> before = names(backups);

        try
        {
            if (was == null) java.nio.file.Files.write(live.toPath(), new byte[]{ 1 });

            body.run(ui, menu);
        }
        finally
        {
            putBack(live, was);
            putBack(windowState, windowStateWas);

            forgetNew(backups, before, hadBackups);
        }
    }

    private static Object outcomeOf(org.traincontrol.gui.TrainControlUI ui) throws Exception
    {
        return new org.traincontrol.gui.app.BackupAction(ui, (javax.swing.JMenuItem) Reflect.get(
            org.traincontrol.gui.TrainControlUI.class, ui, "backupDataMenuItem")).writeTheBackup(false);
    }

    /** What a backup could not save. */
    @SuppressWarnings("unchecked")
    private static java.util.List<String> unsavedOf(Object outcome) throws Exception
    {
        return (java.util.List<String>) Reflect.get(outcome.getClass(), outcome, "unsaved");
    }

    /** The archive a backup wrote, or null. */
    private static java.io.File archiveOf(Object outcome) throws Exception
    {
        return (java.io.File) Reflect.get(outcome.getClass(), outcome, "archive");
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
        java.io.File temp = new java.io.File(System.getProperty("java.io.tmpdir"));

        java.util.Set<String> tempBefore = names(temp);

        backingUp(backupStation(null, false, new java.util.ArrayList<>()), true, (ui, menu) ->
        {
            Object outcome = outcomeOf(ui);

            java.io.File archive = archiveOf(outcome);

            assertNotNull(archive, "the rest of the archive was not written");

            java.util.List<String> unsaved = unsavedOf(outcome);

            assertTrue(unsaved.stream().anyMatch(part -> part.startsWith("routes.json: ")), "the backup does not name the"
                + " routes as not saved: " + unsaved);

            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(archive))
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
        backingUp(backupStation("{}", false, new java.util.ArrayList<>()), false, (ui, menu) ->
        {
            Object outcome = outcomeOf(ui);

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
        java.util.List<String> logged = new java.util.ArrayList<>();

        backingUp(backupStation("{}", true, logged), false, (ui, menu) -> outcomeOf(ui));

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
        java.util.List<String> logged = new java.util.ArrayList<>();

        org.traincontrol.gui.TrainControlUI ui = windowless();

        set(ui, "model", backupStation("{}", false, logged));

        String said = org.traincontrol.gui.app.BackupAction.foldTheStoppedRun(ui);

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
        java.util.List<String> logged = new java.util.ArrayList<>();

        org.traincontrol.gui.TrainControlUI ui = windowless();

        set(ui, "model", backupStation("{}", false, logged));

        java.lang.reflect.Method ask = Reflect.method(org.traincontrol.gui.app.BackupAction.class,
            "askOnEventThread", String.class);

        assertEquals(ask.invoke(new org.traincontrol.gui.app.BackupAction(ui, null), "Fetch the layout?"), false,
            "a question that could not be asked was taken as yes");
        assertEquals(logged.size(), 1, "why it could not be asked was not logged: " + logged);
    }

    /** A main window with no constructor run, for a test of a method that reads only the fields it is given. */
    private static org.traincontrol.gui.TrainControlUI windowless() throws Exception
    {
        // Reached reflectively so that the compiler does not warn about the internal class
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        return (org.traincontrol.gui.TrainControlUI) unsafeClass.getMethod("allocateInstance", Class.class)
            .invoke(Reflect.get(unsafeClass, null, "theUnsafe"), org.traincontrol.gui.TrainControlUI.class);
    }

    private static void set(Object target, String name, Object value) throws Exception
    {
        Reflect.set(org.traincontrol.gui.TrainControlUI.class, target, name, value);
    }

    /**
     * A failed sync names what went wrong in one plain sentence by the kind of failure, never the exception, a URL or a
     * byte count: no answer from a port nothing listens on, then each other kind from the shape the JDK gives it.
     *
     * MUTATION: return `failure.toString()` from `MarklinControlStation.describe`, or send one kind to another kind's
     * sentence, and this fails.
     */
    @Test
    public void testAFailedSyncSaysWhatWentWrongInPlainWords() throws Exception
    {
        String was = support.TestStationAddress.get();
        java.lang.reflect.Field parser = Reflect.field(MarklinControlStation.class, "fileParser");
        Object parserWas = parser.get(model);

        try
        {
            support.TestStationAddress.set("127.0.0.1:1");
            assertTrue(model.syncWithCS2() < 0);
            assertEquals(model.getLastSyncError(), org.traincontrol.util.I18n.t("sync.failedNoAnswer"));
        }
        finally
        {
            support.TestStationAddress.set(was);
            parser.set(model, parserWas);
        }

        java.lang.reflect.Method describe = MarklinControlStation.class.getDeclaredMethod("describe", Exception.class);
        describe.setAccessible(true);

        java.lang.reflect.Constructor<?> cutOff = CS2File.CutOffException.class.getDeclaredConstructor(String.class,
            String.class);
        cutOff.setAccessible(true);

        Object[][] cases =
        {
            { new java.net.SocketException("Unexpected end of file from server"), "sync.failedInterrupted", new String[0] },
            { new java.net.SocketTimeoutException("Read timed out"), "sync.failedInterrupted", new String[0] },
            { new java.net.SocketTimeoutException("connect timed out"), "sync.failedNoAnswer", new String[0] },
            { new java.net.UnknownHostException("cs3"), "sync.failedNoAnswer", new String[0] },
            { cutOff.newInstance("http://10.0.0.5/config/magnetartikel.cs2", "stopped after 0 of 13044 bytes"),
                "sync.failedCutOff", new String[] { "magnetartikel.cs2" } },
            { new java.io.IOException("Server returned HTTP response code: 403 for URL: http://10.0.0.5/config/geraet.vrs"),
                "sync.failedRefused", new String[] { "geraet.vrs", "403" } },
            { new java.io.FileNotFoundException("http://10.0.0.5/config/lokomotive.cs2"), "sync.failedMissing",
                new String[] { "lokomotive.cs2" } },
            { new org.json.JSONException("Expected a ',' or '}'"), "sync.failedUnreadable", new String[0] },
        };

        for (Object[] c : cases)
        {
            String said = (String) describe.invoke(null, c[0]);
            String[] args = (String[]) c[2];

            assertEquals(said, args.length == 0 ? org.traincontrol.util.I18n.t((String) c[1])
                : org.traincontrol.util.I18n.f((String) c[1], (Object[]) args), "for " + c[0]);
            assertFalse(said.contains("Exception") || said.contains("http") || said.contains("bytes"), "plain: " + said);
        }
    }
}
