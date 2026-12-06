package core;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.util.JarUpdater;
import org.traincontrol.util.SelfUpdate;
import support.Settle;

/**
 * One-click updates swap the jar safely, or not at all (FR-125).  `JarUpdater` runs once TrainControl has closed; the
 * application's half is `SelfUpdate`.
 *
 * Nothing here starts TrainControl or the updater, ends this JVM or touches a real jar: every jar is built in a
 * temporary folder, the updater's renames and launcher are handed in, and the lock TrainControl holds is held by this
 * test (except the claims that start one plain JVM, `support.HoldsALock`, to hold it).
 *
 * MUTATIONS, each seen red: `backupName` not looking for a free name (the swap claim); `swap` not moving the backup
 * back when the second rename fails (the rollback claim); `waitForTheStart` reading an ended process as started, or
 * ignoring the marker, or `update` rolling back on no word (the started-marker claims); `rollBack` leaving no
 * note, or a note that says put back when the old jar is not (the ended and half-undone claims); `waitForLock`
 * returning true at once (the lock, timeout, copy and process claims); `whyNotAWholeJar` skipping the jar check (the
 * truncated and HTML claim); `startUpdater` putting the jar itself on the updater's classpath, or handing on the jar's
 * folder for TrainControl's working directory (the copy claim); `startUpdater` not waiting to hear from the updater,
 * or keeping the lock when it does not (the updater-did-not-start claim); `HandOver.exitWith` disarming only after a
 * normal return, or `begin` allowing a second, or `startUpdater` letting go of a lock already held (the one-at-a-time
 * claim); `Request.parse` dropping the Java options (the command-line claim); `downloadTarget` returning the running
 * jar's own name (the download claim).  FR-303 added the error-path claims (a damaged command line, a log or marker
 * that cannot be written, interrupted waits, a failed or unstartable swap, a held or lost exit lock, a damaged note):
 * each seen red by making its catch or check throw or do nothing.
 */
public class testTheUpdaterSwapsTheJar
{
    /** What the new version does when the updater starts it. */
    private enum NewVersion
    {
        SAYS_STARTED_AND_RUNS, SAYS_STARTED_AND_ENDS, ENDS_SILENTLY, RUNS_SILENTLY
    }

    private File folder;
    private File jar;
    private File download;
    private JarUpdater.Log log;

    @BeforeMethod
    public void setUp() throws Exception
    {
        folder = Files.createTempDirectory("tc-fr125 ").toFile();

        jar = new File(folder, "TrainControl.jar");
        download = new File(folder, "TrainControl_v3_0_2.jar");

        write(jar, "old");
        write(download, "new");

        log = new JarUpdater.Log(new File(folder, JarUpdater.LOG_NAME));
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        SelfUpdate.releaseTheExitLockForTests();
        SelfUpdate.rememberArguments(new String[0]);

        if (folder != null && folder.exists())
        {
            Files.walk(folder.toPath())
                .sorted(java.util.Comparator.reverseOrder())
                .map(Path::toFile)
                .forEach(File::delete);
        }
    }

    /**
     * The old jar is kept under a versioned name, never over a file already there, and the new one takes the old one's
     * exact name so a shortcut to it keeps working.  Adam: "take a backup" means the old jar kept, renamed, so the
     * update can be undone by hand.
     */
    @Test
    public void testTheSwapKeepsTheOldJarAndTakesItsName() throws Exception
    {
        File earlier = new File(folder, "TrainControl_v3_0_1_old.jar");

        write(earlier, "an earlier update's backup");

        File backup = JarUpdater.swap(jar, download, "3.0.1", rename(), 1, 0, log);

        assertEquals(read(jar), "new", "the new version is not under the old jar's name, so a shortcut to "
            + jar.getName() + " no longer starts the version just installed");

        assertEquals(backup.getName(), "TrainControl_v3_0_1_old_2.jar", "the old jar was not kept under the next free"
            + " versioned name");

        assertEquals(read(backup), "old", "the kept copy is not the old version");

        assertEquals(read(earlier), "an earlier update's backup", "an existing file was overwritten by the backup:"
            + " the update must never overwrite, only add a number");

        assertFalse(download.exists(), "the download is still there beside the installed copy");

        // And a jar already named for its version, which is what Download saves, is not named for it twice
        assertEquals(JarUpdater.backupName(new File(folder, "TrainControl_v3_0_0.jar"), "3.0.0").getName(),
            "TrainControl_v3_0_0_old.jar");
    }

    /**
     * When the new jar cannot be moved into place, the old one goes back where it was and nothing is lost, and the
     * old version is the one started.
     */
    @Test
    public void testAFailedMovePutsTheOldJarBack() throws Exception
    {
        // The rename aside works; the move of the new jar into the old one's name fails, as a held file would
        final JarUpdater.Mover failsTheSecond = failsTheCall(2, "refused by the test");

        List<String> started = new ArrayList<>();

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000,
            launching(started, new ArrayList<>(), new ArrayList<>(), NewVersion.RUNS_SILENTLY), failsTheSecond, log,
            null);

        assertEquals(outcome, JarUpdater.Outcome.ROLLED_BACK);

        assertEquals(read(jar), "old", "the move failed and the old jar was not put back under its own name, so"
            + " TrainControl has no jar to start");

        assertEquals(read(download), "new", "the download was lost");

        assertEquals(backups(), Collections.emptyList(), "a backup copy was left behind although the old jar went"
            + " back into place");

        assertEquals(started, Collections.singletonList("old"), "after a failed update the old version must be"
            + " started again, and only it");

        assertTrue(read(log.getFile()).contains("The update failed"), "the failure is not in " + JarUpdater.LOG_NAME);
    }

    /**
     * The new version has started when it says so - by writing the marker it is told of outside its command line -
     * and that holds when it then ends at once, as it does when its IP question is canceled: an exit code of 1 is
     * not a failed start.
     */
    @Test
    public void testTheMarkerMeansStarted() throws Exception
    {
        for (NewVersion behaviour : new NewVersion[] {NewVersion.SAYS_STARTED_AND_RUNS, NewVersion.SAYS_STARTED_AND_ENDS})
        {
            tearDown();
            setUp();

            List<String> started = new ArrayList<>();
            List<List<String>> commands = new ArrayList<>();
            List<File> markers = new ArrayList<>();

            JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000,
                launching(started, commands, markers, behaviour), rename(), log, null);

            assertEquals(outcome, JarUpdater.Outcome.UPDATED, behaviour + ": a version that said it had started was"
                + " not kept");

            assertEquals(started, Collections.singletonList("new"), behaviour + ": the old version was started too");
            assertEquals(read(jar), "new");

            assertNotNull(markers.get(0), "the new version was not told where to say it had started");

            for (String part : commands.get(0))
            {
                assertFalse(part.contains(JarUpdater.STARTED_NAME), "the started marker travels on the command line,"
                    + " where the Java options carry it into every later restart: " + part);
            }

            assertFalse(new File(folder, JarUpdater.ROLLBACK_NOTE_NAME).exists(), "a rollback note after an update"
                + " that started");

            assertFalse(new File(folder, JarUpdater.LOCK_NAME).exists(), "the lock file was left beside the jar");
        }
    }

    /**
     * A new version that ends before saying it has started is taken back out, whatever its exit code: the old jar
     * returns to its name and is started, without a marker, and a note is left for it to say so once.
     */
    @Test
    public void testAnExitBeforeTheMarkerRollsBack() throws Exception
    {
        List<String> started = new ArrayList<>();
        List<File> markers = new ArrayList<>();

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000,
            launching(started, new ArrayList<>(), markers, NewVersion.ENDS_SILENTLY), rename(), log, null);

        assertEquals(outcome, JarUpdater.Outcome.ROLLED_BACK);

        assertEquals(started, Arrays.asList("new", "old"), "the new version ended without starting and the old one"
            + " was not put back and started");

        assertNull(markers.get(1), "the old version was started with a marker of its own to write");

        assertEquals(read(jar), "old");
        assertEquals(read(download), "new", "the failed download should be back under its own name");

        assertEquals(SelfUpdate.takeRollbackNote(folder), new String[] {"3.0.2", "3.0.1", null}, "the old version is"
            + " not told the update was put back, so it starts as though nothing happened");

        assertNull(SelfUpdate.takeRollbackNote(folder), "the note is said again at the next start");
    }

    /**
     * When putting the old jar back stops half way (the new one cannot be moved off its name, as a just-ended JVM or a
     * virus scanner holding it would cause), the old version is started from its kept copy and its note says which file
     * that is (FR-125).
     */
    @Test
    public void testAHalfDoneUndoDoesNotSayPutBack() throws Exception
    {
        // Aside, then in; the undo's first move, the new jar back to its download name, fails
        final JarUpdater.Mover failsTheThird = failsTheCall(3, "held by the test");

        List<String> started = new ArrayList<>();
        List<List<String>> commands = new ArrayList<>();

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000,
            launching(started, commands, new ArrayList<>(), NewVersion.ENDS_SILENTLY), failsTheThird, log, null);

        assertEquals(outcome, JarUpdater.Outcome.ROLLED_BACK);

        assertEquals(started, Arrays.asList("new", "old"), "the old version was not started from its kept copy");

        File kept = new File(folder, "TrainControl_v3_0_1_old.jar");

        assertEquals(jarIn(commands.get(1)).getAbsoluteFile(), kept.getAbsoluteFile());

        String[] note = SelfUpdate.takeRollbackNote(folder);

        assertNotNull(note, "the old version is not told what happened");

        assertEquals(note[2], kept.getName(), "the old version is told it was put back while the jar's own name still"
            + " holds the version that did not start");
    }

    /**
     * A new version older than the started marker (3.0.0, as in MT-737) is kept once it runs, even when the user closes
     * it at once: it cannot say it started, so its exit is no sign of a failed start.  Adam: "after the newly updated
     * app opens, is used by the user, and is closed, the old version is put back".
     */
    @Test
    public void testAVersionOlderThanTheMarkerIsKeptWhenClosed() throws Exception
    {
        List<String> started = new ArrayList<>();

        JarUpdater.Request older = new JarUpdater.Request(jar, download, new File(folder, JarUpdater.LOCK_NAME),
            new File(folder, JarUpdater.RUNNING_NAME), "2.9.9", "3.0.0", new File(folder, "working"),
            "C:/the/same/javaw.exe", "Updating TrainControl...", Collections.singletonList("-Duser.language=de"),
            Arrays.asList("192.168.1.5", "debug"));

        JarUpdater.Outcome outcome = JarUpdater.update(older, 5000, 10, 1, 0, 5000,
            launching(started, new ArrayList<>(), new ArrayList<>(), NewVersion.ENDS_SILENTLY), rename(), log, null);

        assertEquals(outcome, JarUpdater.Outcome.UNCONFIRMED, "a 3.0.0 the user closed was taken for a failed start");
        assertEquals(started, Collections.singletonList("new"), "the old version was put back and started");
        assertEquals(read(jar), "new");
        assertFalse(new File(folder, JarUpdater.ROLLBACK_NOTE_NAME).exists(), "a note says the update failed");

        assertTrue(JarUpdater.marksItsStart("3.0.1") && JarUpdater.marksItsStart("3.0.2")
            && JarUpdater.marksItsStart("3.1") && JarUpdater.marksItsStart("4.0.0") && JarUpdater.marksItsStart("?"),
            "a version that writes the marker is not waited for");
        assertFalse(JarUpdater.marksItsStart("3.0.0") || JarUpdater.marksItsStart("2.9.9")
            || JarUpdater.marksItsStart("2.10.4"), "a version older than the marker is waited for");
    }

    /**
     * A new version still running that has said nothing by the cap is kept, and the log says so; nothing is put back.
     */
    @Test
    public void testNoWordByTheCapKeepsTheNewJar() throws Exception
    {
        List<String> started = new ArrayList<>();

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 300,
            launching(started, new ArrayList<>(), new ArrayList<>(), NewVersion.RUNS_SILENTLY), rename(), log, null);

        assertEquals(outcome, JarUpdater.Outcome.UNCONFIRMED);
        assertEquals(read(jar), "new", "a running version that had not said it started was taken out");
        assertEquals(started, Collections.singletonList("new"));
        assertFalse(new File(folder, JarUpdater.ROLLBACK_NOTE_NAME).exists());
        assertTrue(read(log.getFile()).contains("so it was kept"), "the log does not say the new version was kept"
            + " unconfirmed");
    }

    /**
     * The updater waits while TrainControl holds its lock, changes nothing meanwhile, and swaps and starts the new
     * version once the lock is let go - with the same Java, options, arguments and working directory - and leaves no
     * lock file behind.
     */
    @Test
    public void testTheUpdaterWaitsForTheLock() throws Exception
    {
        final List<String> started = Collections.synchronizedList(new ArrayList<>());
        final List<List<String>> commands = Collections.synchronizedList(new ArrayList<>());
        final List<File> folders = Collections.synchronizedList(new ArrayList<>());
        final AtomicReference<JarUpdater.Outcome> outcome = new AtomicReference<>();

        final JarUpdater.Request request = request();

        Thread updater;

        try (RandomAccessFile file = new RandomAccessFile(request.lock, "rw");
            FileChannel channel = file.getChannel())
        {
            FileLock held = channel.lock();

            updater = new Thread(() -> outcome.set(JarUpdater.update(request, 30000, 20, 1, 0, 5000,
                (command, where, marker) ->
                {
                    commands.add(command);
                    folders.add(where);
                    started.add(read(jarIn(command)));

                    JarUpdater.writeMarker(marker);

                    return () -> true;
                }, rename(), log, null)));

            updater.start();

            Thread.sleep(1000);

            assertTrue(updater.isAlive(), "the updater did not wait for TrainControl to let go of its lock");
            assertEquals(read(jar), "old", "the jar was changed while TrainControl still held its lock");
            assertTrue(started.isEmpty(), "something was started while TrainControl was still running");

            held.release();
        }

        updater.join(10000);

        assertFalse(updater.isAlive(), "the updater did not finish once the lock was let go");

        assertEquals(outcome.get(), JarUpdater.Outcome.UPDATED);
        assertEquals(read(jar), "new");
        assertEquals(started, Collections.singletonList("new"));

        assertEquals(commands.get(0), Arrays.asList("C:/the/same/javaw.exe", "-Duser.language=de", "-jar",
            jar.getAbsolutePath(), "192.168.1.5", "debug"), "the new version was not started the way TrainControl was");

        assertEquals(folders.get(0), new File(folder, "working").getAbsoluteFile(), "the new version was not started"
            + " in the working directory TrainControl had, which is where its data is read from");
    }

    /**
     * When TrainControl never lets go, the updater gives up after its timeout with nothing changed and nothing
     * started, and says why in the log.
     */
    @Test
    public void testTheUpdaterGivesUpWithNothingChanged() throws Exception
    {
        List<String> started = new ArrayList<>();

        JarUpdater.Request request = request();

        JarUpdater.Outcome outcome;

        try (RandomAccessFile file = new RandomAccessFile(request.lock, "rw");
            FileChannel channel = file.getChannel())
        {
            FileLock held = channel.lock();

            outcome = JarUpdater.update(request, 300, 20, 1, 0, 5000,
                launching(started, new ArrayList<>(), new ArrayList<>(), NewVersion.SAYS_STARTED_AND_RUNS), rename(),
                log, null);

            held.release();
        }

        assertEquals(outcome, JarUpdater.Outcome.GAVE_UP);
        assertEquals(read(jar), "old", "the jar was changed although TrainControl never closed");
        assertEquals(read(download), "new");
        assertEquals(backups(), Collections.emptyList(), "a backup was made although nothing was updated");
        assertTrue(started.isEmpty(), "something was started although TrainControl never closed: a second copy");
        assertTrue(read(log.getFile()).contains("did not close"), "the log does not say why nothing happened");
    }

    /**
     * Across a real process boundary: a lock held by another JVM reads as held, and as free once that JVM has ended
     * without letting go - which is how TrainControl's exit releases it.
     */
    @Test
    public void testALockHeldByAnotherProcessIsSeen() throws Exception
    {
        File lock = new File(folder, JarUpdater.LOCK_NAME);
        File stop = new File(folder, "stop");

        Process other = holdingTheLockInAnotherJvm(lock, stop);

        try
        {
            assertFalse(JarUpdater.waitForLock(lock, 500, 50), "a lock another process holds read as free, so the"
                + " updater would swap the jar under a running TrainControl");

            write(stop, "stop");

            assertTrue(other.waitFor(20, TimeUnit.SECONDS), "precondition: the other JVM did not end");

            assertTrue(JarUpdater.waitForLock(lock, 5000, 50), "the lock still read as held after the process holding"
                + " it ended");
        }
        finally
        {
            if (other.isAlive()) other.destroyForcibly();
        }
    }

    /** The request survives the command line it travels on, spaces and all. */
    @Test
    public void testTheRequestSurvivesTheCommandLine()
    {
        JarUpdater.Request sent = request();

        JarUpdater.Request got = JarUpdater.Request.parse(sent.toArguments().toArray(new String[0]));

        assertEquals(got.jar, sent.jar);
        assertEquals(got.newJar, sent.newJar);
        assertEquals(got.lock, sent.lock);
        assertEquals(got.running, sent.running);
        assertEquals(got.oldVersion, "3.0.1");
        assertEquals(got.newVersion, "3.0.2");
        assertEquals(got.workingDirectory, sent.workingDirectory);
        assertEquals(got.java, sent.java);
        assertEquals(got.windowText, "Updating TrainControl...");
        assertEquals(got.javaOptions, sent.javaOptions);
        assertEquals(got.arguments, sent.arguments);
    }

    /**
     * A download cut short, or a web page saved in the jar's place, is refused before anything is replaced; a whole
     * jar passes, and so does its size and checksum from the release.
     */
    @Test
    public void testTheJarCheckRefusesACutDownloadOrAPage() throws Exception
    {
        File whole = new File(folder, "whole.jar");

        buildJar(whole, "TrainControl");

        long size = whole.length();
        String digest = "sha256:" + sha256(whole);

        assertNull(SelfUpdate.whyNotAWholeJar(whole, -1, null), "a whole jar was refused");
        assertNull(SelfUpdate.whyNotAWholeJar(whole, size, digest), "a whole jar with the release's size and"
            + " checksum was refused");

        // Cut short: the first two thirds, which is what a dropped connection leaves
        File cut = new File(folder, "cut.jar");
        byte[] bytes = Files.readAllBytes(whole.toPath());
        Files.write(cut.toPath(), Arrays.copyOf(bytes, bytes.length * 2 / 3));

        assertNotNull(SelfUpdate.whyNotAWholeJar(cut, -1, null), "a download cut short passed the jar check");
        assertNotNull(SelfUpdate.whyNotAWholeJar(cut, size, null), "a download cut short passed the size check");

        File page = new File(folder, "page.jar");
        write(page, "<!DOCTYPE html><html><body>Not Found</body></html>");

        assertNotNull(SelfUpdate.whyNotAWholeJar(page, -1, null), "an HTML page saved as the jar passed the check");

        File noMain = new File(folder, "nomain.jar");
        buildJar(noMain, null);

        assertNotNull(SelfUpdate.whyNotAWholeJar(noMain, -1, null), "a jar with no Main-Class passed the check");

        assertNotNull(SelfUpdate.whyNotAWholeJar(whole, size + 1, null), "a size that differs from the release's"
            + " passed");
        assertNotNull(SelfUpdate.whyNotAWholeJar(whole, size, "sha256:" + sha256(page)), "a checksum that differs"
            + " from the release's passed");
    }

    /**
     * The updater runs from a copy of the jar beside it, never the jar it replaces (a running jar is locked on Windows),
     * with the Java this JVM runs on, once it has said it is running - and the exit lock is held from then on.
     */
    @Test
    public void testTheUpdaterRunsFromACopyWithTheSameJava() throws Exception
    {
        buildJar(jar, "TrainControl");

        SelfUpdate.rememberArguments(new String[] {"192.168.1.5", "debug"});

        final List<List<String>> asked = new ArrayList<>();

        SelfUpdate.startUpdater(jar, download, "3.0.1", "3.0.2", "Updating TrainControl...", (command, where) ->
        {
            asked.add(command);

            return sayingItRuns(command);
        }, 5000);

        assertEquals(asked.size(), 1, "the updater was not started");

        List<String> command = asked.get(0);

        assertEquals(command.get(0), SelfUpdate.javaExecutable());
        assertTrue(command.get(0).startsWith(new File(System.getProperty("java.home")).getPath()),
            "the updater is not run by the Java TrainControl runs on: " + command.get(0));

        assertEquals(command.get(1), "-cp");

        File copy = new File(command.get(2));

        assertNotEquals(copy.getAbsoluteFile(), jar.getAbsoluteFile(), "the updater runs from the jar it replaces,"
            + " which Windows keeps locked while it runs");
        assertEquals(copy.getParentFile().getAbsoluteFile(), folder.getAbsoluteFile(), "the updater's copy is not"
            + " beside the jar, whose folder is the one known to be writable");
        assertTrue(Arrays.equals(Files.readAllBytes(copy.toPath()), Files.readAllBytes(jar.toPath())),
            "the updater's copy is not a copy of the jar");

        assertEquals(command.get(3), JarUpdater.class.getName());

        JarUpdater.Request request = JarUpdater.Request.parse(
            command.subList(4, command.size()).toArray(new String[0]));

        assertEquals(request.jar, jar.getAbsoluteFile());
        assertEquals(request.newJar, download.getAbsoluteFile());
        assertEquals(request.newVersion, "3.0.2");
        assertEquals(request.arguments, Arrays.asList("192.168.1.5", "debug"), "the new version would start"
            + " without TrainControl's own arguments");
        assertEquals(request.lock.getParentFile(), folder.getAbsoluteFile());

        assertEquals(request.workingDirectory, new File(System.getProperty("user.dir")).getAbsoluteFile(), "the new"
            + " version would start somewhere other than TrainControl's working directory, which is where its data is"
            + " read from");

        assertTrue(SelfUpdate.isHoldingTheExitLock(), "the exit lock is not held, so the updater would not wait");
        assertFalse(JarUpdater.waitForLock(request.lock, 0, 10), "the updater could take the lock while"
            + " TrainControl is still running");
    }

    /**
     * An updater that does not say it is running keeps TrainControl open: the exit is refused, the lock let go and
     * removed, the copy deleted - whether it ended at once or sat silent past the wait, which also ends it.
     */
    @Test
    public void testAnUpdaterThatDoesNotStartKeepsTrainControlOpen() throws Exception
    {
        buildJar(jar, "TrainControl");

        final List<List<String>> asked = new ArrayList<>();
        final boolean[] stopped = {false};

        for (final boolean endsAtOnce : new boolean[] {true, false})
        {
            stopped[0] = false;

            try
            {
                SelfUpdate.startUpdater(jar, download, "3.0.1", "3.0.2", "Updating TrainControl...", (command, where) ->
                {
                    asked.add(command);

                    return new SelfUpdate.Updater()
                    {
                        @Override
                        public boolean isAlive()
                        {
                            return !endsAtOnce && !stopped[0];
                        }

                        @Override
                        public void stop()
                        {
                            stopped[0] = true;
                        }
                    };
                }, 300);

                fail("an updater that never said it was running was taken as started, and TrainControl would close for"
                    + " an update that never happens");
            }
            catch (java.io.IOException expected)
            {
                // TrainControl stays open
            }

            assertFalse(SelfUpdate.isHoldingTheExitLock(), "the exit lock is still held after the updater failed to"
                + " start, so a later update would wait on it");
            assertFalse(new File(folder, JarUpdater.LOCK_NAME).exists(), "the lock file was left beside the jar");
            assertFalse(new File(asked.get(asked.size() - 1).get(2)).exists(), "the updater's copy was left behind");

            if (!endsAtOnce)
            {
                assertTrue(stopped[0], "an updater that sat silent past the wait was left running, to take the lock"
                    + " later and swap the jar under a TrainControl that stayed open");
            }
        }
    }

    /**
     * One update at a time, and an exit that does not happen leaves none armed: a second Download & Update is refused
     * while one is under way; an exit that throws or is canceled disarms the update; and a second `startUpdater`
     * while the lock is held is refused rather than letting go of the first one's lock.
     */
    @Test
    public void testOneUpdateAtATime() throws Exception
    {
        SelfUpdate.HandOver handOver = new SelfUpdate.HandOver();

        SelfUpdate.Pending pending = new SelfUpdate.Pending(jar, download, "3.0.2");

        assertTrue(handOver.begin());
        assertFalse(handOver.begin(), "a second update was started while one was under way: two would be stacked");

        try
        {
            handOver.exitWith(pending, () ->
            {
                throw new IllegalStateException("the exit threw, as the test makes it");
            });

            fail("precondition: the exit's exception was swallowed");
        }
        catch (IllegalStateException expected)
        {
            // as the test made it
        }

        assertNull(handOver.take(), "an exit that threw left the update armed, so a later ordinary exit would start"
            + " the updater");
        assertTrue(handOver.begin(), "an exit that threw left an update under way for good");

        assertTrue(handOver.exitWith(pending, () -> { }), "an exit that came back without taking the update did not"
            + " read as cancelled");
        assertNull(handOver.take(), "a cancelled exit left the update armed");

        assertTrue(handOver.begin());
        assertFalse(handOver.exitWith(pending, () -> assertSame(handOver.take(), pending)), "an exit that took the"
            + " update read as cancelled");

        // And the lock itself: held once, refused the second time, still held
        buildJar(jar, "TrainControl");

        SelfUpdate.startUpdater(jar, download, "3.0.1", "3.0.2", "Updating TrainControl...",
            (command, where) -> sayingItRuns(command), 5000);

        final int[] second = {0};

        try
        {
            startUpdater(counting(second));

            fail("a second updater was started while the first one's lock was held");
        }
        catch (java.io.IOException expected)
        {
            // refused, not stacked
        }

        assertEquals(second[0], 0, "a second updater was started");
        assertTrue(SelfUpdate.isHoldingTheExitLock(), "the refused second update let go of the first one's lock, so"
            + " the first updater would swap the jar under a running TrainControl");
        assertFalse(JarUpdater.waitForLock(new File(folder, JarUpdater.LOCK_NAME), 0, 10));
    }

    /** The download goes beside the jar, and never over the jar itself. */
    @Test
    public void testTheDownloadGoesBesideTheJar()
    {
        assertEquals(SelfUpdate.downloadTarget(jar, "3.0.2"), new File(folder, "TrainControl_v3_0_2.jar"));

        assertEquals(SelfUpdate.downloadTarget(null, "3.0.2"), new File("TrainControl_v3_0_2.jar"), "with no jar the"
            + " download goes to the working directory, as it always has");

        File named = new File(folder, "TrainControl_v3_0_2.jar");

        assertEquals(SelfUpdate.downloadTarget(named, "3.0.2"), new File(folder, "TrainControl_v3_0_2_new.jar"),
            "a running jar already named for the new version would be downloaded over");
    }

    /** Starts one plain JVM that holds `lock` until `stop` appears, and returns once it says it does. */
    private Process holdingTheLockInAnotherJvm(File lock, File stop) throws Exception
    {
        File ready = new File(folder, "ready");
        File said = new File(folder, "other.log");

        String classes = new File(support.HoldsALock.class.getProtectionDomain().getCodeSource().getLocation().toURI())
            .getPath();

        String java = new File(new File(System.getProperty("java.home"), "bin"),
            File.separatorChar == '\\' ? "java.exe" : "java").getPath();

        Process other = new ProcessBuilder(java, "-cp", classes, "support.HoldsALock", lock.getPath(), ready.getPath(),
            stop.getPath()).redirectErrorStream(true).redirectOutput(said).start();

        Settle.until(() -> !(!ready.isFile() && other.isAlive()), 20000);

        assertTrue(ready.isFile(), "precondition: the other JVM did not take the lock: " + read(said));

        return other;
    }

    /** `SelfUpdate.startUpdater` for the claim's jar and download, with the starter given. */
    private void startUpdater(SelfUpdate.ProcessStarter starter) throws java.io.IOException
    {
        SelfUpdate.startUpdater(jar, download, "3.0.1", "3.0.2", "Updating TrainControl...", starter, 5000);
    }

    /** A starter that counts its starts and has the updater say it runs. */
    private static SelfUpdate.ProcessStarter counting(final int[] starts)
    {
        return (command, where) ->
        {
            starts[0]++;

            return sayingItRuns(command);
        };
    }

    /** A command line the updater did not write is refused, not guessed at: too few arguments, or a count that does not fit. */
    @Test
    public void testADamagedCommandLineIsRefused()
    {
        List<String> good = request().toArguments();

        assertEquals(good.get(9), "1", "precondition: the option count is not where the claim looks");

        List<String[]> damaged = new ArrayList<>();

        damaged.add(null);
        damaged.add(good.subList(0, 9).toArray(new String[0]));

        for (String count : new String[] {"9", "-1"})
        {
            List<String> bad = new ArrayList<>(good);

            bad.set(9, count);

            damaged.add(bad.toArray(new String[0]));
        }

        for (String[] args : damaged)
        {
            try
            {
                JarUpdater.Request.parse(args);

                fail("a damaged command line was taken for a request: " + Arrays.toString(args));
            }
            catch (IllegalArgumentException expected)
            {
                // refused, which `main` reports and ends on
            }
        }
    }

    /** A log that cannot be written (a folder in its place) does not stop the update, and its lines still reach stderr. */
    @Test
    public void testAnUnwritableLogDoesNotStopTheUpdate() throws Exception
    {
        java.io.PrintStream was = System.err;
        java.io.ByteArrayOutputStream err = new java.io.ByteArrayOutputStream();

        System.setErr(new java.io.PrintStream(err, true));

        JarUpdater.Outcome outcome;

        try
        {
            outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000, launching(new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>(), NewVersion.SAYS_STARTED_AND_RUNS), rename(),
                new JarUpdater.Log(folder), null);
        }
        finally
        {
            System.setErr(was);
        }

        assertEquals(outcome, JarUpdater.Outcome.UPDATED, "a log that could not be written stopped the update");
        assertEquals(read(jar), "new");
        assertTrue(err.toString("UTF-8").contains("TrainControl has closed"), "the line that could not be logged was lost");
    }

    /** A new version that cannot even be started is taken back out: the old jar returns, is started, and says so once. */
    @Test
    public void testANewVersionThatCannotBeStartedIsTakenBackOut() throws Exception
    {
        final List<String> started = new ArrayList<>();

        JarUpdater.Launcher refusesTheFirst = (command, where, marker) ->
        {
            started.add(read(jarIn(command)));

            if (started.size() == 1) throw new java.io.IOException("no Java here");

            return () -> true;
        };

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000, refusesTheFirst, rename(), log,
            null);

        assertEquals(outcome, JarUpdater.Outcome.ROLLED_BACK);
        assertEquals(started, Arrays.asList("new", "old"), "the old version was not started after the new one failed");
        assertEquals(read(jar), "old", "the new jar was left under the old one's name");
        assertEquals(read(download), "new", "the download was lost");
        assertEquals(backups(), Collections.emptyList(), "a backup was left though the old jar went back");
        assertEquals(SelfUpdate.takeRollbackNote(folder), new String[] {"3.0.2", "3.0.1", null});
        assertTrue(read(log.getFile()).contains("could not be started: no Java here"));
    }

    /** A rollback that cannot leave its note or start the old version still ends, and the log says what failed. */
    @Test
    public void testARollbackThatCannotLeaveANoteOrStartTheOldVersionSaysSo() throws Exception
    {
        assertTrue(download.delete(), "precondition");
        assertTrue(new File(folder, JarUpdater.ROLLBACK_NOTE_NAME).mkdir(), "precondition: a folder in the note's place");

        final int[] launched = {0};

        JarUpdater.Outcome outcome = JarUpdater.update(request(), 5000, 10, 1, 0, 5000, (command, where, marker) ->
        {
            throw new java.io.IOException("not even the old one");
        }, rename(), log, () -> launched[0]++);

        assertEquals(outcome, JarUpdater.Outcome.ROLLED_BACK);
        assertEquals(launched[0], 1, "the window was not told it was over");

        String said = read(log.getFile());

        assertTrue(said.contains("Could not leave a note for the old version"), said);
        assertTrue(said.contains("Could not start the old version either: not even the old one"), said);
    }

    /** An interrupted wait stops at once, whatever its cap: the start, the lock, and the pause between rename tries. */
    @Test
    public void testAnInterruptedWaitStopsAtOnce() throws Exception
    {
        long begun = System.nanoTime();

        try
        {
            Thread.currentThread().interrupt();

            assertEquals(JarUpdater.waitForTheStart(new File(folder, "never"), () -> true, 20000, 10000),
                JarUpdater.Start.NO_WORD);

            assertTrue(Thread.interrupted(), "the interrupt was swallowed");

            File lock = new File(folder, JarUpdater.LOCK_NAME);

            try (RandomAccessFile held = new RandomAccessFile(lock, "rw"); FileLock taken = held.getChannel().lock())
            {
                Thread.currentThread().interrupt();

                assertFalse(JarUpdater.waitForLock(lock, 20000, 10000), "an interrupted wait for a held lock said it was free");
            }

            assertTrue(Thread.interrupted(), "the interrupt was swallowed");

            final int[] tries = {0};

            Thread.currentThread().interrupt();

            try
            {
                JarUpdater.swap(jar, download, "3.0.1", (from, to) ->
                {
                    tries[0]++;

                    throw new java.io.IOException("held by the test");
                }, 5, 20000, log);

                fail("a swap whose renames all failed said it worked");
            }
            catch (JarUpdater.SwapFailed expected)
            {
                assertEquals(tries[0], 1, "an interrupted swap went on trying the rename");
            }

            assertTrue(Thread.interrupted(), "the interrupt was swallowed");
        }
        finally
        {
            Thread.interrupted();
        }

        assertTrue(System.nanoTime() - begun < 10_000_000_000L, "an interrupted wait kept waiting out its cap");
    }

    /** A first rename that fails leaves the old jar where it was, and the failure says so. */
    @Test
    public void testAFailedRenameAsideLeavesTheOldJarWhereItWas() throws Exception
    {
        try
        {
            JarUpdater.swap(jar, download, "3.0.1", failsTheCall(1, "held by the test"), 1, 0, log);

            fail("a swap whose first rename failed said it worked");
        }
        catch (JarUpdater.SwapFailed e)
        {
            assertEquals(e.oldIsAt, jar, "the old jar is said to be somewhere else");
            assertTrue(e.getMessage().contains("held by the test"), e.getMessage());
        }

        assertEquals(read(jar), "old");
        assertEquals(read(download), "new");
        assertEquals(backups(), Collections.emptyList());
    }

    /** When the old jar cannot be put back either, the failure names the file it is in, for the user to rename. */
    @Test
    public void testAnOldJarThatCannotBePutBackIsNamed() throws Exception
    {
        final int[] calls = {0};

        try
        {
            JarUpdater.swap(jar, download, "3.0.1", (from, to) ->
            {
                if (++calls[0] > 1) throw new java.io.IOException("held by the test");

                Files.move(from, to);
            }, 1, 0, log);

            fail("a swap whose renames failed said it worked");
        }
        catch (JarUpdater.SwapFailed e)
        {
            assertEquals(e.oldIsAt, new File(folder, "TrainControl_v3_0_1_old.jar"));
        }

        assertTrue(read(log.getFile()).contains("COULD NOT put the old version back"));
        assertFalse(jar.exists(), "precondition: the jar is at its backup name");
    }

    /** A marker that cannot be written, in a folder that is not there, does not stop the version that tried. */
    @Test
    public void testAMarkerThatCannotBeWrittenDoesNotStopTheStart()
    {
        File marker = new File(folder, "nowhere" + File.separator + JarUpdater.RUNNING_NAME);

        JarUpdater.writeMarker(marker);
        SelfUpdate.reportStarted(marker.getPath());

        assertFalse(marker.exists());
    }

    /** A location that is not a file on disk (a web address) is no jar to replace. */
    @Test
    public void testALocationThatIsNotAFileIsNoJar() throws Exception
    {
        assertNull(SelfUpdate.jarAt(new java.net.URL("http://example.com/TrainControl.jar")));
    }

    /** Where Java will not say where the program came from, there is no jar, and nothing throws. */
    @Test
    public void testAJavaThatWillNotSayWhereTheProgramIsFromHasNoJar()
    {
        SecurityManager before = System.getSecurityManager();

        System.setSecurityManager(new SecurityManager()
        {
            @Override
            public void checkPermission(java.security.Permission permission)
            {
                if ("getProtectionDomain".equals(permission.getName())) throw new SecurityException("by the test");
            }

            @Override
            public void checkPermission(java.security.Permission permission, Object context)
            {
                checkPermission(permission);
            }
        });

        try
        {
            assertNull(SelfUpdate.runningJar(SelfUpdate.class));
        }
        finally
        {
            System.setSecurityManager(before);
        }
    }

    /**
     * A download that cannot be read to check its digest is not a whole jar (on Windows a locked stretch; elsewhere it
     * reads, and the wrong digest says so).
     */
    @Test
    public void testADownloadThatCannotBeReadIsNotWhole() throws Exception
    {
        buildJar(download, "TrainControl");

        String wrong = "sha256:" + new String(new char[64]).replace('\0', '0');
        boolean readable;

        // A stretch in the middle of an entry: the digest reads all of it, the jar check only the ends and the manifest
        try (RandomAccessFile held = new RandomAccessFile(download, "rw");
            FileLock taken = held.getChannel().lock(40000, 100, false))
        {
            try
            {
                Files.readAllBytes(download.toPath());

                readable = true;
            }
            catch (java.io.IOException locked)
            {
                readable = false;
            }

            assertEquals(SelfUpdate.whyNotAWholeJar(download, 0, wrong), org.traincontrol.util.I18n.t(readable
                ? "ui.update.notWholeChecksum" : "ui.update.notWholeNotAJar"));
        }
    }

    /** An exit interrupted while it waits for the updater stays open, ends the updater, and keeps the interrupt. */
    @Test
    public void testAnInterruptedExitWaitKeepsTrainControlOpen() throws Exception
    {
        buildJar(jar, "TrainControl");

        final boolean[] stopped = {false};
        long begun = System.nanoTime();

        try
        {
            SelfUpdate.startUpdater(jar, download, "3.0.1", "3.0.2", "Updating TrainControl...", (command, where) ->
            {
                Thread.currentThread().interrupt();

                return new SelfUpdate.Updater()
                {
                    @Override
                    public boolean isAlive()
                    {
                        return !stopped[0];
                    }

                    @Override
                    public void stop()
                    {
                        stopped[0] = true;
                    }
                };
            }, 20000);

            fail("an exit interrupted before the updater spoke was taken as started");
        }
        catch (java.io.IOException expected)
        {
            // TrainControl stays open
        }
        finally
        {
            assertTrue(Thread.interrupted(), "the interrupt was swallowed");
        }

        assertTrue(stopped[0], "the updater was left running");
        assertFalse(SelfUpdate.isHoldingTheExitLock());
        assertTrue(System.nanoTime() - begun < 10_000_000_000L, "the interrupt did not end the wait");
    }

    /** A rollback note that cannot be read is still said once, with question marks for what is lost, then removed. */
    @Test
    public void testADamagedRollbackNoteIsStillSaidOnce() throws Exception
    {
        File note = new File(folder, JarUpdater.ROLLBACK_NOTE_NAME);

        Files.write(note.toPath(), new byte[] {'t', 'o', '=', (byte) 0xC3, (byte) 0x28, '\n'});

        assertEquals(SelfUpdate.takeRollbackNote(folder), new String[] {"?", "?", null});
        assertFalse(note.exists(), "the damaged note would be said at every start");
        assertNull(SelfUpdate.takeRollbackNote(folder));
    }

    /** A lock another program holds refuses the update before the updater starts, and frees it once that program ends. */
    @Test
    public void testAnExitLockAnotherProgramHoldsRefusesTheUpdate() throws Exception
    {
        buildJar(jar, "TrainControl");

        File lock = new File(folder, JarUpdater.LOCK_NAME);
        File stop = new File(folder, "stop");

        Process other = holdingTheLockInAnotherJvm(lock, stop);

        try
        {
            final int[] starts = {0};

            try
            {
                startUpdater(counting(starts));

                fail("an update started while another program held the exit lock");
            }
            catch (java.io.IOException expected)
            {
                assertTrue(expected.getMessage().contains("held by another program"), expected.getMessage());
            }

            assertEquals(starts[0], 0, "the updater was started without the lock");
            assertFalse(SelfUpdate.isHoldingTheExitLock());

            write(stop, "stop");

            assertTrue(other.waitFor(20, TimeUnit.SECONDS), "precondition: the other JVM did not end");

            startUpdater(counting(new int[1]));

            assertTrue(SelfUpdate.isHoldingTheExitLock(), "the refusal left the update unable to start again");
        }
        finally
        {
            if (other.isAlive()) other.destroyForcibly();
        }
    }

    /** A lock this JVM already holds under another handle refuses the update and leaves no handle open on the file. */
    @Test
    public void testAnExitLockAlreadyHeldHereRefusesTheUpdateAndClosesTheFile() throws Exception
    {
        buildJar(jar, "TrainControl");

        File lock = new File(folder, JarUpdater.LOCK_NAME);
        final int[] starts = {0};

        try (RandomAccessFile held = new RandomAccessFile(lock, "rw"); FileLock taken = held.getChannel().lock())
        {
            try
            {
                startUpdater(counting(starts));

                fail("an update started while the lock was held");
            }
            catch (java.io.IOException | RuntimeException expected)
            {
                // refused
            }
        }

        assertEquals(starts[0], 0);
        assertFalse(SelfUpdate.isHoldingTheExitLock());
        assertTrue(lock.delete(), "the refused update left the lock file open");
    }

    /** An exit lock whose channel is already gone is let go of all the same: the file is removed and a new update can start. */
    @Test
    public void testALostExitLockIsLetGoOfAllTheSame() throws Exception
    {
        buildJar(jar, "TrainControl");

        startUpdater(counting(new int[1]));

        java.lang.reflect.Field channel = SelfUpdate.class.getDeclaredField("exitChannel");

        channel.setAccessible(true);

        ((FileChannel) channel.get(null)).close();

        SelfUpdate.releaseTheExitLockForTests();

        assertFalse(new File(folder, JarUpdater.LOCK_NAME).exists(), "the lock file was left beside the jar");

        startUpdater(counting(new int[1]));

        assertTrue(SelfUpdate.isHoldingTheExitLock(), "a lost lock left the next update refused");
    }

    private JarUpdater.Request request()
    {
        return new JarUpdater.Request(jar, download, new File(folder, JarUpdater.LOCK_NAME),
            new File(folder, JarUpdater.RUNNING_NAME), "3.0.1", "3.0.2", new File(folder, "working"),
            "C:/the/same/javaw.exe", "Updating TrainControl...", Collections.singletonList("-Duser.language=de"),
            Arrays.asList("192.168.1.5", "debug"));
    }

    /**
     * A launcher that records what the jar it was asked to start held, its command and its marker; the first start
     * (the new version, unless the swap failed) behaves as asked, and any later one keeps running.
     */
    private static JarUpdater.Launcher launching(final List<String> started, final List<List<String>> commands,
        final List<File> markers, final NewVersion behaviour)
    {
        return (command, where, marker) ->
        {
            started.add(read(jarIn(command)));
            commands.add(command);
            markers.add(marker);

            if (started.size() > 1) return () -> true;

            switch (behaviour)
            {
                case SAYS_STARTED_AND_RUNS:
                    JarUpdater.writeMarker(marker);

                    return () -> true;

                case SAYS_STARTED_AND_ENDS:
                    JarUpdater.writeMarker(marker);

                    return () -> false;

                case ENDS_SILENTLY:
                    return () -> false;

                default:
                    return () -> true;
            }
        };
    }

    /** An updater that writes its running marker, as `JarUpdater.main` does first of all, and keeps running. */
    private static SelfUpdate.Updater sayingItRuns(List<String> command)
    {
        JarUpdater.writeMarker(JarUpdater.Request.parse(command.subList(4, command.size()).toArray(new String[0]))
            .running);

        return new SelfUpdate.Updater()
        {
            @Override
            public boolean isAlive()
            {
                return true;
            }

            @Override
            public void stop()
            {
                // nothing to stop
            }
        };
    }

    private static File jarIn(List<String> command)
    {
        return new File(command.get(command.indexOf("-jar") + 1));
    }

    private static JarUpdater.Mover rename()
    {
        return (from, to) -> Files.move(from, to);
    }

    private List<String> backups()
    {
        List<String> out = new ArrayList<>();

        for (String name : folder.list())
        {
            if (name.contains("_old")) out.add(name);
        }

        return out;
    }

    private static void buildJar(File file, String mainClass) throws Exception
    {
        Manifest manifest = new Manifest();

        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");

        if (mainClass != null) manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, mainClass);

        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(file), manifest))
        {
            for (int i = 0; i < 20; i++)
            {
                out.putNextEntry(new JarEntry("org/example/Part" + i + ".class"));

                byte[] filler = new byte[4096];

                new java.util.Random(i).nextBytes(filler);

                out.write(filler);
                out.closeEntry();
            }
        }
    }

    private static String sha256(File file) throws Exception
    {
        StringBuilder hex = new StringBuilder();

        for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath())))
        {
            hex.append(String.format("%02x", b & 0xff));
        }

        return hex.toString();
    }

    private static void write(File file, String text) throws java.io.IOException
    {
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(File file)
    {
        try
        {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        }
        catch (java.io.IOException e)
        {
            return "<" + e + ">";
        }
    }

    /** A mover that moves files, except that its nth call throws with the message. */
    private static JarUpdater.Mover failsTheCall(final int nth, final String message)
    {
        return new JarUpdater.Mover()
        {
            private int calls;

            @Override
            public void move(Path from, Path to) throws java.io.IOException
            {
                if (++calls == nth) throw new java.io.IOException(message);

                Files.move(from, to);
            }
        };
    }
}
