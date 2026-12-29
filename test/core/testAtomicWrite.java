package core;

import java.io.File;
import org.traincontrol.gui.app.BackupAction;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.util.Util;
import support.Components;
import support.DiskState;

/**
 * Tests Util.writeAtomically - the guarantee that a failed write cannot destroy what was there before.
 *
 * Three files carry the operator's accumulated work and are written exactly once per session, in the
 * window-close handler: the locomotive database, the UI state, and autonomy.json.  All three used to be
 * opened for writing directly, which empties the target immediately - so from the first byte until the
 * last was flushed the only copy of the data was incomplete.  Dying in that window did not leave the
 * database stale, it left it destroyed, and silently: an unreadable database reads as a first launch,
 * and the next Central Station sync repopulates the locomotive list, so the customizations look
 * mislaid rather than lost.
 *
 * A real crash cannot be staged in a unit test, so these provoke the same window the other way, with a
 * write that throws part way through.  The observable property is identical and is the one that
 * matters: after a write that did not complete, the previous contents are still there.
 *
 * To see these fail, replace writeAtomically's body with a direct write to the target - which is what
 * the three writers did before.
 */
public class testAtomicWrite
{
    private static final String BEFORE = "the previous contents, which must survive";

    private Path dir;
    private File target;

    @BeforeMethod
    public void setUp() throws Exception
    {
        dir = Files.createTempDirectory("tc-atomic");
        target = new File(dir.toFile(), "state.dat");

        Files.write(target.toPath(), BEFORE.getBytes(StandardCharsets.UTF_8));
    }

    @AfterMethod
    public void tearDown() throws Exception
    {
        Files.walk(dir)
            .sorted(java.util.Comparator.reverseOrder())
            .map(Path::toFile)
            .forEach(File::delete);
    }

    private String contents() throws Exception
    {
        return DiskState.text(target);
    }

    /**
     * A wrapper that throws in its constructor does not leak the stream underneath it.  `restoreState` opened the
     * database as `new ObjectInputStream(new FileInputStream(file))` in one try-with-resources; the constructor THROWS
     * on a corrupt header, so nothing is closed and the `FileInputStream` stays open.  Then the
     * keep-aside-and-write-fresh recovery fails, because `writeAtomically` ends by moving a file over this one, and
     * Windows will not replace a file a `FileInputStream` holds open: the corrupt file stays, and each run adds another
     * copy to `tc_backup`.
     *
     * Tested directly (a wrapper that throws mid-construction, then the same `writeAtomically`) rather than through
     * `restoreState`, which would need a corrupt `LocDB.data` in the operator's own working directory.
     *
     * MUTATION: put the stream back inside the wrapper's argument list - one resource instead of two
     * - and the write fails with "being used by another process".
     */
    @Test
    public void testAThrowingWrapperDoesNotHoldTheFileOpen() throws Exception
    {
        final java.io.File folder = java.nio.file.Files.createTempDirectory("tc-leak").toFile();

        try
        {
            final java.io.File target = new java.io.File(folder, "LocDB.data");

            // Not a serialized stream, so ObjectInputStream throws while reading the header - which is
            // exactly what a corrupt database does.
            java.nio.file.Files.write(target.toPath(),
                "this is not a serialized object stream".getBytes("UTF-8"));

            boolean threw = false;

            // THE SHAPE THE FIX INTRODUCED: the stream in its own resource, so it closes even though
            // the wrapper never came into existence.
            try (java.io.FileInputStream in = new java.io.FileInputStream(target);
                java.io.ObjectInputStream obj = new java.io.ObjectInputStream(in))
            {
                obj.readObject();
            }
            catch (java.io.IOException expected)
            {
                threw = true;
            }

            assertTrue(threw,
                "precondition: reading a corrupt file has to fail, or nothing below is about the "
                + "failure path at all");

            // AND THE CONSEQUENCE, through the very method the recovery uses.  A leaked handle does
            // not announce itself; what it does is stop this.
            org.traincontrol.util.Util.writeAtomically(target,
                out -> out.write("recovered".getBytes("UTF-8")));

            assertEquals(new String(java.nio.file.Files.readAllBytes(target.toPath()), "UTF-8"),
                "recovered",
                "the file could not be replaced after a failed read.  That is the leaked handle: the "
                + "keep-aside-and-write-fresh recovery ends in a move over the file, Windows "
                + "will not replace a file somebody has open, and the session's database changes are "
                + "lost with one log line while the corrupt file stays put for the next run (AC3-B1)");

            // AND NO STAGING FILE LEFT BESIDE IT, which the same probe found.
            assertEquals(folder.list((at, name) -> name.endsWith(Util.PARTIAL_DOWNLOAD_SUFFIX)).length, 0,
                "the staging file was left behind beside the target");
        }
        finally
        {
            for (java.io.File f : folder.listFiles()) f.delete();

            folder.delete();
        }
    }
    /**
     * The ordinary case: a write that completes replaces the file.
     *
     * First, so that a helper which never wrote anything at all could not pass the failure tests below
     * by doing nothing.
     */
    @Test
    public void testACompletedWriteReplacesTheFile() throws Exception
    {
        Util.writeAtomically(target, out -> out.write("new contents".getBytes(StandardCharsets.UTF_8)));

        assertEquals(contents(), "new contents", "a completed write must land");
    }

    /**
     * Small writes are collected: a database written object by object goes to the disk in blocks (OB-843).
     *
     * MUTATION: in `Util.writeAtomically`, hand the body the file's own stream, and the first byte is on the disk at once.
     */
    @Test
    public void testSmallWritesAreCollected() throws Exception
    {
        final long[] onDisk = {-1};

        Util.writeAtomically(target, out ->
        {
            out.write('n');
            onDisk[0] = dir.toFile().listFiles((folder, name) -> name.startsWith("state.dat.tmp"))[0].length();
        });

        assertEquals(onDisk[0], 0, "bytes on the disk after a write of one");
        assertEquals(contents(), "n", "the file once written");
    }

    /**
     * A write that throws part way leaves the previous file untouched.
     */
    @Test
    public void testAFailedWriteLeavesThePreviousFileIntact() throws Exception
    {
        try
        {
            Util.writeAtomically(target, out ->
            {
                // Enough to have reached the disk had the target been opened directly
                out.write(new byte[64 * 1024]);
                out.flush();

                throw new IOException("interrupted part way, as a dying process would be");
            });

            fail("the failure must be reported to the caller, not swallowed");
        }
        catch (IOException expected)
        {
            // The point of the test is what is on disk afterwards
        }

        assertEquals(contents(), BEFORE,
            "a write that did not complete destroyed the previous contents - which for the locomotive "
                + "database is the operator's entire accumulated customization, lost silently");
    }

    /**
     * The same guarantee for the shape the locomotive database and the UI state actually use: an object
     * stream over the file, with serialization failing mid-stream.
     */
    @Test
    public void testAFailedObjectSerializationLeavesThePreviousFileIntact() throws Exception
    {
        List<Object> payload = Arrays.asList("a harmless first element", new Unserializable());

        try
        {
            Util.writeAtomically(target, out ->
            {
                try (ObjectOutputStream objects = new ObjectOutputStream(out))
                {
                    objects.writeObject(payload);
                }
            });

            fail("serialization of an unserializable member must fail");
        }
        catch (IOException | RuntimeException expected)
        {
            // As above - the assertion that matters is on disk
        }

        assertEquals(contents(), BEFORE,
            "a serialization failure part way through the list destroyed the previous database");
    }

    /**
     * The staging file must not be left behind, or it accumulates beside every file this protects.
     */
    @Test
    public void testAFailedWriteLeavesNoStagingFileBehind() throws Exception
    {
        try
        {
            Util.writeAtomically(target, out ->
            {
                throw new IOException("failed immediately");
            });

            fail("the failure must be reported");
        }
        catch (IOException expected)
        {
        }

        assertEquals(dir.toFile().list((at, name) -> name.endsWith(Util.PARTIAL_DOWNLOAD_SUFFIX)), new String[0],
            "the staging file must be cleaned up");
    }

    /**
     * Writing a file that does not exist yet is the first-run case, and must simply create it.
     */
    @Test
    public void testWritingANewFileWorks() throws Exception
    {
        File fresh = new File(dir.toFile(), "brand-new.dat");

        Util.writeAtomically(fresh, out -> out.write("created".getBytes(StandardCharsets.UTF_8)));

        assertEquals(DiskState.text(fresh), "created");
    }

    /**
     * Not serializable, so writeObject throws once the stream reaches it - after the header and the
     * first element are already in the stream, which is the mid-write case.
     */
    private static final class Unserializable implements Serializable
    {
        @SuppressWarnings("unused")
        private final Object trouble = new Object();
    }

    /**
     * The backup archive holds the whole layout folder, not a file from it (FR-015): what this pins is that the pieces
     * which are only meaningful together are in the same archive, under paths that say where they came from.
     */
    @Test
    public void testTheBackupArchiveHoldsEveryPieceOfTheState() throws Exception
    {
        File config = new File(dir.toFile(), "config");
        File pages = new File(config, "gleisbilder");
        File autonomy = new File(config, "autonomy");

        assertTrue(pages.mkdirs() && autonomy.mkdirs(), "could not build the fixture");

        Files.write(new File(dir.toFile(), "UIState.data").toPath(),
            "ui".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir.toFile(), "LocDB.data").toPath(),
            "locs".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(config, "gleisbild.cs2").toPath(),
            "index".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(pages, "1 - Main.cs2").toPath(),
            "page".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(autonomy, "setup.json").toPath(),
            "{}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(autonomy, "configuration-Only.json").toPath(),
            "{}".getBytes(StandardCharsets.UTF_8));

        java.util.Map<String, File> state = new java.util.LinkedHashMap<>();

        state.put("UIState.data", new File(dir.toFile(), "UIState.data"));
        state.put("LocDB.data", new File(dir.toFile(), "LocDB.data"));
        state.put("config", config);

        // and one that is not there, which is ordinary - a layout held on the Central Station has no
        // local config, and a first run has no UI state
        state.put("NotThere.data", new File(dir.toFile(), "NotThere.data"));

        File zip = new File(dir.toFile(), "backup.zip");

        List<String> failed = org.traincontrol.util.Util.zipInto(zip, state);

        assertEquals(failed, new java.util.ArrayList<String>(),
            "the archive reported failures: " + failed);

        assertTrue(zip.isFile() && zip.length() > 0, "no archive was written");

        java.util.Set<String> entries = new java.util.LinkedHashSet<>();

        try (java.util.zip.ZipFile read = new java.util.zip.ZipFile(zip))
        {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> all = read.entries();

            while (all.hasMoreElements()) entries.add(all.nextElement().getName());
        }

        assertTrue(entries.contains("UIState.data"), "the UI state is not in the backup: " + entries);
        assertTrue(entries.contains("LocDB.data"),
            "the locomotive database is not in the backup: " + entries);
        assertTrue(entries.contains("config/gleisbild.cs2"),
            "the page index is not in the backup - without it the autonomy setup's page ids mean "
            + "nothing, which is the whole reason this is one archive: " + entries);
        assertTrue(entries.contains("config/gleisbilder/1 - Main.cs2"),
            "the track diagram pages are not in the backup: " + entries);
        assertTrue(entries.contains("config/autonomy/setup.json"),
            "the autonomy setup is not in the backup: " + entries);
        assertTrue(entries.contains("config/autonomy/configuration-Only.json"),
            "the configurations are not in the backup: " + entries);

        assertFalse(entries.contains("NotThere.data"),
            "a source that does not exist was added as an empty entry rather than skipped");
    }

    /**
     * A file the backup cannot read (a sync client holding a lock on it) is named and left out, not stored as an empty
     * entry that a restore would write over the real file.
     *
     * MUTATION: in `Util.addToZip`, begin the entry before reading the file, and an empty entry is left.
     */
    @Test
    public void testAFileThatWillNotReadLeavesNoEmptyEntry() throws Exception
    {
        File locked = new File(dir.toFile(), "setup.json");

        Files.write(locked.toPath(), "{}".getBytes(StandardCharsets.UTF_8));

        java.util.Map<String, File> state = new java.util.LinkedHashMap<>();

        state.put("state.dat", target);
        state.put("setup.json", locked);

        File zip = new File(dir.toFile(), "backup.zip");

        List<String> failed;

        try (java.io.RandomAccessFile file = new java.io.RandomAccessFile(locked, "rw");
            java.nio.channels.FileLock lock = file.getChannel().lock())
        {
            failed = Util.zipInto(zip, state);
        }

        assertEquals(failed.size(), 1, "the locked file was not named as left out: " + failed);
        assertTrue(failed.get(0).startsWith("setup.json"), "the wrong file was named: " + failed);

        assertEquals(entriesOf(zip), Arrays.asList("state.dat"), "the file that could not be read is in the archive"
            + " as an empty entry, which a restore writes over the real file");
    }

    /**
     * The file another program holds is named, after the wait, and nothing about it is changed by the asking (OB-777); one
     * that is free or missing is not, and one let go meanwhile is not.  Only Windows keeps a file so.
     *
     * MUTATION: leave `renameTo` out of `Util.notReplaceable`, and a held file is free; ask once, and the one let go is
     * named; open the file sharing nothing instead, and one whose reader lets others replace it is named.
     */
    @Test
    public void testAHeldFileIsNamedAndNotTouched() throws Exception
    {
        File free = new File(dir.toFile(), "free.json"), missing = new File(dir.toFile(), "missing.json");
        Files.write(free.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        List<File> files = Arrays.asList(missing, free, target);
        Object written = Files.getLastModifiedTime(target.toPath());
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");

        assertNull(Util.notReplaceable(files, 0), "a free file is held");

        for (String mode : new String[] {"r", "rw"})
        {
            try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(target, mode))
            {
                long asked = System.nanoTime();
                File named = Util.notReplaceable(files, 300);
                long took = (System.nanoTime() - asked) / 1_000_000;

                assertEquals(named, windows ? target : null, "the held file");
                assertTrue(!windows || took >= 300 && took < 2000, "the answer took " + took + " ms");
            }
        }

        // A channel's reader lets others replace the file, and the write goes past it
        try (java.nio.channels.FileChannel reader = java.nio.channels.FileChannel.open(target.toPath(),
            java.nio.file.StandardOpenOption.READ))
        {
            assertNull(Util.notReplaceable(files, 0), "a file its reader lets others replace");
        }

        java.io.FileInputStream brief = new java.io.FileInputStream(target);
        Thread asker = Thread.currentThread();
        Thread letsGo = new Thread(() ->
        {
            try
            {
                // Once the question is waiting
                Components.waitFor(() -> Arrays.toString(asker.getStackTrace()).contains("notReplaceable")
                    && asker.getState() == Thread.State.TIMED_WAITING, 5000);
                brief.close();
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        });
        letsGo.start();
        assertNull(Util.notReplaceable(files, 10000), "a file let go within the wait is held");
        letsGo.join();

        assertEquals(contents(), BEFORE, "asking changed the file");
        assertEquals(Files.getLastModifiedTime(target.toPath()), written, "asking touched the file");
        assertEquals(dir.toFile().list().length, 2, "asking left a file behind");
    }

    /**
     * A move into place that fails leaves the old file, tells the caller and leaves nothing beside it (OB-800).  Staged
     * by a reader of the staging file, as a virus scanner is, which only Windows minds.
     *
     * MUTATION: move with REPLACE_EXISTING in `Util.writeAtomically`, or leave out the move back in
     * `Util.replaceInSteps`, and the old file is gone.
     */
    @Test
    public void testAFailedMoveLeavesTheOldFile() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return;

        java.io.FileInputStream[] scanner = new java.io.FileInputStream[1];

        try
        {
            Util.writeAtomically(target, out ->
            {
                out.write("new".getBytes(StandardCharsets.UTF_8));
                scanner[0] = new java.io.FileInputStream(dir.toFile().listFiles((at, name) -> name.endsWith(".part"))[0]);
            });
            fail("the refused move was not reported");
        }
        catch (IOException expected)
        {
        }
        finally
        {
            scanner[0].close();
        }

        assertTrue(target.exists(), "the save that failed deleted the file it was to replace");
        assertEquals(contents(), BEFORE, "the old file");
        assertFalse(Arrays.toString(dir.toFile().list()).contains(".old"), "the old file was left under another name");
    }

    /**
     * A file open in a reader that lets others replace it (another Java program, a browser) is saved, with nothing left
     * beside it; a write-protected one is refused, open or not, and the message names the file alone (OB-800).
     *
     * MUTATION: drop the call of `Util.replaceInSteps`, and the open file is not saved; its `canWrite`, and the
     * write-protected one is replaced; its `held` catch, and the message names a `.part.old` file.
     */
    @Test
    public void testAFileItsReaderLetsGoIsSavedAndAProtectedOneIsNot() throws Exception
    {
        try (java.nio.channels.FileChannel reader = java.nio.channels.FileChannel.open(target.toPath(),
            java.nio.file.StandardOpenOption.READ))
        {
            Util.writeAtomically(target, out -> out.write("new".getBytes(StandardCharsets.UTF_8)));
        }

        assertEquals(contents(), "new", "the save past a sharing reader");
        assertEquals(dir.toFile().list(), new String[] {target.getName()}, "what the save left");

        if (!System.getProperty("os.name", "").startsWith("Windows")) return;

        assertTrue(target.setWritable(false), "precondition: the file could not be made read-only");

        try
        {
            assertEquals(whyNotSaved(target), target.getPath(), "the refusal of a write-protected file");
        }
        finally
        {
            target.setWritable(true);
        }

        try (java.io.FileInputStream held = new java.io.FileInputStream(target))
        {
            String said = whyNotSaved(target);
            assertTrue(said.startsWith(target.getPath() + ": ") && !said.contains(".part"), said);
        }

        assertEquals(contents(), "new", "a refused save changed the file");
    }

    /** What the refused save of this file says. */
    private static String whyNotSaved(File file)
    {
        try
        {
            Util.writeAtomically(file, out -> out.write("refused".getBytes(StandardCharsets.UTF_8)));
        }
        catch (IOException refused)
        {
            return refused.getMessage();
        }

        throw new AssertionError("the save was not refused");
    }

    /**
     * On a network folder a save past a reader that shares the file reaches it, where the file used to vanish when the
     * reader closed (OB-800).  Skipped where this computer's own share does not answer.
     *
     * MUTATION: move with REPLACE_EXISTING in `Util.writeAtomically`, and the file is gone.
     */
    @Test
    public void testASaveOnANetworkFolderKeepsTheFile() throws Exception
    {
        File share = new File("\\\\localhost\\" + target.getAbsolutePath().replaceFirst(":", "\\$"));

        if (File.separatorChar != '\\' || !share.isFile())
        {
            throw new org.testng.SkipException("no network path to " + target + " here: not tested");
        }

        IOException refused = null;

        try (java.nio.channels.FileChannel reader = java.nio.channels.FileChannel.open(share.toPath(),
            java.nio.file.StandardOpenOption.READ))
        {
            Util.writeAtomically(share, out -> out.write("new".getBytes(StandardCharsets.UTF_8)));
        }
        catch (IOException e)
        {
            refused = e;
        }

        assertTrue(target.exists(), "the save deleted the file: " + refused);
        assertNull(refused, "the save past a sharing reader");
        assertEquals(contents(), "new", "the saved file");
        assertEquals(dir.toFile().list(), new String[] {target.getName()}, "what the save left");
    }

    /**
     * A write-protected file is named at once, as waiting does not cure it (OB-777).
     *
     * MUTATION: leave `canWrite` out of the `while` of `Util.notReplaceable`, and it is free.
     */
    @Test
    public void testAReadOnlyFileIsNamedAtOnce() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) return;

        assertTrue(target.setWritable(false), "precondition: the file could not be made read-only");

        try
        {
            long asked = System.nanoTime();
            assertEquals(Util.notReplaceable(Arrays.asList(target), 10000), target, "a read-only file");
            assertTrue((System.nanoTime() - asked) / 1_000_000 < 5000, "a read-only file was waited for");
        }
        finally
        {
            target.setWritable(true);
        }
    }

    /**
     * An archive is written under another name and moved to its own once whole, so a backup cut off part way (the
     * program closed under it) leaves no file that looks like a backup.  Watched from inside the write: the source's
     * `exists()` asks whether anything is under the archive's name yet.
     *
     * MUTATION: in `Util.zipInto`, write the zip straight to its name, and the name exists while it is written.
     */
    @Test
    public void testAnArchiveHasItsNameOnlyOnceWhole() throws Exception
    {
        File zip = new File(dir.toFile(), "backup.zip");

        boolean[] namedWhileWriting = {false};

        File watched = new File(target.getPath())
        {
            @Override
            public boolean isFile()
            {
                namedWhileWriting[0] |= zip.exists();

                return super.isFile();
            }

            @Override
            public boolean isDirectory()
            {
                namedWhileWriting[0] |= zip.exists();

                return super.isDirectory();
            }
        };

        java.util.Map<String, File> state = new java.util.LinkedHashMap<>();

        state.put("state.dat", watched);

        assertEquals(Util.zipInto(zip, state), new java.util.ArrayList<String>(), "the archive reported failures");

        assertFalse(namedWhileWriting[0], "the archive was under its own name while it was still being written, so a"
            + " backup cut off part way looks like a whole one");

        assertEquals(entriesOf(zip), Arrays.asList("state.dat"), "the archive is not whole once written");
    }

    /**
     * The staged write forces its bytes to disk before it moves them over the target: renamed first, a power cut can
     * leave the target empty with the old file already gone.  Read, not run: a power cut cannot be staged.
     *
     * MUTATION: drop the `force(true)` from `Util.writeAtomically`, and this fails.
     */
    @Test
    public void testTheStagedWriteReachesTheDiskBeforeTheMove() throws Exception
    {
        String body = support.SourceOf.withoutComments(support.SourceOf.body(
            "public static void writeAtomically(File target, StreamWriter body)"));

        int forced = Math.max(body.indexOf("getFD().sync()"), body.indexOf(".force(true)"));

        assertTrue(forced >= 0 && forced < body.indexOf("Files.move("), "the staged file is moved over the target"
            + " without first being forced to disk");
    }

    /**
     * Two writes of one file at once (the exit's save and a backup's first save) each get a staging file of their own:
     * sharing one, the second's move fails on the first's open handle, or moves the first's half-written file into
     * place.  Staged by a second write from inside the first; both succeed, the last to finish wins, whole.
     *
     * MUTATION: in `Util.writeAtomically`, stage at `target + ".part"` again, and the inner write fails.
     */
    @Test
    public void testTwoWritesOfOneFileAtOnceDoNotShareAStagingFile() throws Exception
    {
        Util.writeAtomically(target, out ->
        {
            out.write("outer, ".getBytes(StandardCharsets.UTF_8));

            Util.writeAtomically(target, inner -> inner.write("inner".getBytes(StandardCharsets.UTF_8)));

            assertEquals(DiskState.text(target), "inner",
                "the overlapping write did not reach the file");

            out.write("whole".getBytes(StandardCharsets.UTF_8));
        });

        assertEquals(contents(), "outer, whole", "the write that finished last is not the file, whole");
    }

    /**
     * A write cut off by a kill leaves its staging file, which no later write reuses: the next write of the same target
     * deletes one older than a minute.  A fresh one, which may be a write under way, and another file's are kept.
     *
     * MUTATION: drop the `sweepStaleStaging` call from `Util.writeAtomically`, and the killed write's file stays.
     */
    @Test
    public void testTheNextWriteSweepsAKilledWritesStagingFile() throws Exception
    {
        File killed = staged("state.dat.tmp123.part", true);
        File fresh = staged("state.dat.tmp456.part", false);
        File another = staged("other.dat.tmp789.part", true);
        File named = staged("state.dat.tmpX1.part", true);

        Util.writeAtomically(target, out -> out.write("new".getBytes(StandardCharsets.UTF_8)));

        assertFalse(killed.exists(), "the staging file a killed write left is still there");
        assertTrue(fresh.exists(), "a staging file under a minute old, which may be a write under way, was deleted");
        assertTrue(another.exists(), "another file's staging file was deleted");
        assertTrue(named.exists(), "a file not named as a staging file was deleted");
        assertEquals(contents(), "new", "the write itself did not reach the file");
    }

    /**
     * What a kill between the two moves of a save leaves, at the next sweep (OB-811): the file is back with the newest
     * contents there are; a file that is there is never touched; and what is not needed goes once a minute old.  Old
     * contents alone are a finished save's that a scanner held: a file deleted on purpose since then stays deleted.
     *
     * MUTATION: in `Util.sweepStaleStaging`, go by each file's own time, or put every `.old` last; drop `putBack`, or its test that the target is gone, or either of
     * its tests for the pair.
     */
    @Test
    public void testAFileAKilledSaveTookAwayIsPutBack() throws Exception
    {
        // The old contents aside, the new ones not yet in place
        leave(0, "state.dat.tmp1.part.old", "old", 50);
        leave(0, "state.dat.tmp1.part", "new", 40);
        assertSwept("new", "state.dat");

        // The replaced file from a computer whose clock is ahead
        leave(0, "state.dat.tmp1.part.old", "old", -50);
        leave(0, "state.dat.tmp1.part", "new", 40);
        Util.sweepStaleStaging(dir.toFile());
        assertEquals(contents(), "new", "the file a killed save took away, stamped in the future");
        assertTrue(new File(dir.toFile(), "state.dat.tmp1.part.old").delete(), "a file from the future is not a minute old");

        // Replaced, then deleted on purpose
        leave(0, "state.dat.tmp2.part.old", "old", 50);
        // And a save killed before its moves, perhaps half written
        leave(0, "state.dat.tmp4.part", "ha", 50);
        Util.sweepStaleStaging(dir.toFile());
        assertEquals(Arrays.asList(dir.toFile().list()), Arrays.asList("state.dat.tmp2.part.old"), "a file deleted on purpose");

        // Two killed saves, the newest contents held open by another program: the ones they replaced are the newest left
        leave(0, "state.dat.tmp7.part.old", "oldest", 60);
        leave(0, "state.dat.tmp7.part", "older", 50);
        leave(0, "state.dat.tmp8.part.old", "between", 50);
        leave(0, "state.dat.tmp8.part", "newer", 40);
        try (java.io.FileInputStream held = new java.io.FileInputStream(new File(dir.toFile(), "state.dat.tmp8.part")))
        {
            Util.sweepStaleStaging(dir.toFile());
        }
        assertSwept("between", "state.dat");

        // Two killed saves
        leave(0, "state.dat.tmp3.part.old", "oldest", 60);
        leave(0, "state.dat.tmp3.part", "older", 50);
        leave(0, "state.dat.tmp4.part.old", "older", 50);
        leave(0, "state.dat.tmp4.part", "newer", 40);
        assertSwept("newer", "state.dat");

        // A save since then
        leave(1, "state.dat.tmp5.part.old", "old", 50);
        leave(1, "state.dat.tmp6.part.old", "left just now", 0);
        assertSwept("newer", "state.dat", "state.dat.tmp6.part.old");

        // The next save's own sweep: it fails, and the file is there all the same
        leave(0, "state.dat.tmp6.part", "left just now", 0);
        whyNotSavedBecause("no disk");
        assertEquals(contents(), "left just now", "a save that failed over a killed one");
    }

    /**
     * A save between its two moves, this program's or another TrainControl's, is not disturbed: its file is absent for an
     * instant and is not put back under it, or the save would fail (OB-811).
     *
     * MUTATION: in `Util.sweepStaleStaging`, drop the `stagingInProgress` check; in `Util.putBack`, drop the wait.
     */
    @Test
    public void testASaveBetweenItsTwoMovesIsNotDisturbed() throws Exception
    {
        Util.writeAtomically(target, out ->
        {
            File mine = dir.toFile().listFiles((at, name) -> name.endsWith(Util.PARTIAL_DOWNLOAD_SUFFIX))[0];
            File aside = new File(mine.getPath() + ".old");

            Files.move(target.toPath(), aside.toPath());
            Util.sweepStaleStaging(dir.toFile());

            assertFalse(target.exists(), "the save under way had its file put back under it");
            assertTrue(aside.delete(), "the old contents are not where the save left them");
            out.write("saved".getBytes(StandardCharsets.UTF_8));
        });
        assertEquals(contents(), "saved");

        // Another program's: only its files say so.  Again where this machine was too slow to finish within the wait
        boolean undisturbed = false;

        for (int turn = 10; turn < 20 && !undisturbed; turn++)
        {
            leave(0, "state.dat.tmp" + turn + ".part.old", "saved", 0);
            leave(1, "state.dat.tmp" + turn + ".part", "theirs", 0);

            Thread sweeping = new Thread(() -> Util.sweepStaleStaging(dir.toFile()));

            sweeping.start();
            support.Components.waitFor(() -> sweeping.getState() == Thread.State.TIMED_WAITING || !sweeping.isAlive(), 5000);

            try
            {
                Files.move(new File(dir.toFile(), "state.dat.tmp" + turn + ".part").toPath(), target.toPath());
                undisturbed = true;
            }
            catch (IOException takenFirst)
            {
                // The sweep was faster
            }

            sweeping.join();
            assertEquals(contents(), "theirs");
        }

        assertTrue(undisturbed, "the sweep took another program's file from under it every time");
    }

    /** Leaves a file with these contents, so old; `keep` 0 takes the target away first. */
    private void leave(int keep, String name, String contents, int minutes) throws IOException
    {
        if (keep == 0) Files.deleteIfExists(target.toPath());

        File left = new File(dir.toFile(), name);

        Files.write(left.toPath(), contents.getBytes(StandardCharsets.UTF_8));
        assertTrue(left.setLastModified(System.currentTimeMillis() - minutes * 60_000L), "cannot age " + left);
    }

    /** Sweeps twice, as a later one takes what this one leaves, and says what the file and the folder hold. */
    private void assertSwept(String holds, String... files) throws Exception
    {
        Util.sweepStaleStaging(dir.toFile());
        Util.sweepStaleStaging(dir.toFile());

        assertTrue(target.exists(), "the file a killed save took away is still missing: " + Arrays.asList(dir.toFile().list()));
        assertEquals(contents(), holds, "the file a killed save took away");
        assertEquals(new java.util.TreeSet<>(Arrays.asList(dir.toFile().list())), new java.util.TreeSet<>(Arrays.asList(files)));
    }

    /** A save of the target that fails before it writes anything. */
    private void whyNotSavedBecause(String reason)
    {
        try
        {
            Util.writeAtomically(target, out ->
            {
                throw new IOException(reason);
            });

            fail("the save went through");
        }
        catch (IOException expected)
        {
            assertEquals(expected.getMessage(), reason);
        }
    }

    /**
     * A write under way keeps its staging file however old it is: a second write of the same target, started inside
     * the first after the first's file has aged, leaves it alone, and both finish.  The body closes its stream, so the
     * file is not held open (an open file cannot be deleted on Windows).
     *
     * MUTATION: in `Util.sweepStaleStaging`, drop the `stagingInProgress` check, and the outer write fails.
     */
    @Test
    public void testAWriteUnderWayKeepsItsStagingFileHoweverOld() throws Exception
    {
        Util.writeAtomically(target, out ->
        {
            out.write("outer".getBytes(StandardCharsets.UTF_8));
            out.close();

            for (File mine : dir.toFile().listFiles((at, name) -> name.endsWith(Util.PARTIAL_DOWNLOAD_SUFFIX)))
            {
                mine.setLastModified(System.currentTimeMillis() - 3_600_000);
            }

            Util.writeAtomically(target, inner -> inner.write("inner".getBytes(StandardCharsets.UTF_8)));
        });

        assertEquals(contents(), "outer", "the write under way lost its staging file to the second write's sweep");
    }

    /**
     * A backup cut off by a kill leaves its archive's staging file, which no later write meets (each archive has a name
     * of its own): the next backup sweeps the backup folder of every staging file a minute old, the data files' too,
     * and keeps a fresh one.
     *
     * MUTATION: drop the `sweepStaleStaging` call from `Util.zipInto`, and the killed backup's file stays.
     */
    @Test
    public void testTheNextBackupSweepsAKilledBackupsStagingFile() throws Exception
    {
        assertTrue(new File(dir.toFile(), Util.BACKUP_FOLDER).mkdir(), "could not build the fixture");

        File killed = staged(Util.BACKUP_FOLDER + "/backup2026-11-14_10-00-00-TrainControl.zip.tmp123.part", true);
        File data = staged(Util.BACKUP_FOLDER + "/backup2026-11-14_10-00-00LocDB.data.tmp45.part", true);
        File fresh = staged(Util.BACKUP_FOLDER + "/backup2026-11-14_10-01-00-TrainControl.zip.tmp678.part", false);

        File archive = new File(dir.toFile(), Util.BACKUP_FOLDER + "/backup2026-11-14_10-02-00-TrainControl.zip");

        assertEquals(Util.zipInto(archive, java.util.Collections.singletonMap("state.dat", target)), new java.util.ArrayList<String>(),
            "the backup could not add its file");

        assertFalse(killed.exists(), "the staging file a killed backup left is still there");
        assertFalse(data.exists(), "the staging file a killed backup of a data file left is still there");
        assertTrue(fresh.exists(), "a staging file under a minute old, which may be a backup under way, was deleted");
        assertTrue(archive.isFile(), "the backup itself was not written");
    }

    /** A file in the test's folder, an hour old when `old`. */
    private File staged(String name, boolean old) throws IOException
    {
        File f = new File(dir.toFile(), name);

        Files.write(f.toPath(), "left".getBytes(StandardCharsets.UTF_8));

        if (old) assertTrue(f.setLastModified(System.currentTimeMillis() - 3_600_000), "cannot age " + f);

        return f;
    }

    /**
     * A drive that refuses to force the staged file to disk still gets the file, and says so in the log once, not at
     * every save: refused, every save would fail, and the exit would ask Retry for ever.  The refusal is staged by
     * making the staging file read-only from inside the write, so the forcing handle cannot be opened.
     *
     * MUTATION: in `Util.writeAtomically`, drop the catch around the force, and the save fails.
     */
    @Test
    public void testADriveThatRefusesTheForceStillGetsTheFile() throws Exception
    {
        List<String> logged = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());

        java.util.logging.Handler tap = support.LogTap.everyMessageInto(logged);
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(Util.class.getName());

        log.addHandler(tap);

        try
        {
            for (String content : new String[] {"first", "second"})
            {
                Util.writeAtomically(target, out ->
                {
                    out.write(content.getBytes(StandardCharsets.UTF_8));

                    for (File staging : dir.toFile().listFiles((folder, name) -> name.endsWith(".part")))
                    {
                        assertTrue(staging.setReadOnly(), "could not stage the refusal");
                    }
                });

                assertEquals(contents(), content, "the save did not reach the file where the force was refused");

                assertTrue(target.setWritable(true), "could not undo the fixture");
            }
        }
        finally
        {
            log.removeHandler(tap);

            target.setWritable(true);
        }

        // Once in this JVM, which no other claim refuses in
        assertEquals(logged.size(), 1, "the refusal was not logged once: " + logged);
    }

    /**
     * Restoring an archive whose entry is empty (an older backup stored a file it could not read that way) keeps the
     * file there now when it has content, says so in the question, and restores the rest.
     *
     * MUTATION: make `RestoreAction.Archive.keepsWhatIsThere` answer false, and the setup is emptied.
     */
    @Test
    public void testARestoreNeverEmptiesAFileWithAnEmptyEntry() throws Exception
    {
        java.io.ByteArrayOutputStream windowState = new java.io.ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(windowState))
        {
            out.writeObject(new java.util.ArrayList<Object>());
        }

        File zip = new File(dir.toFile(), "old-backup.zip");

        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zip)))
        {
            String[][] entries = {{"UIState.data", null}, {"Yard/config/gleisbild.cs2", "index from the backup"},
                {"Yard/config/autonomy/setup.json", ""}};

            for (String[] entry : entries)
            {
                out.putNextEntry(new java.util.zip.ZipEntry(entry[0]));
                out.write(entry[1] == null ? windowState.toByteArray() : entry[1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }

        File yard = new File(dir.toFile(), "Yard");
        File setup = new File(yard, "config/autonomy/setup.json");

        assertTrue(setup.getParentFile().mkdirs(), "could not build the fixture");
        Files.write(setup.toPath(), "{\"the setup\": \"now\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(yard, "config/gleisbild.cs2").toPath(), "index now".getBytes(StandardCharsets.UTF_8));

        Class<?> archiveClass = Class.forName("org.traincontrol.gui.app.RestoreAction$Archive");

        Object archive = support.Reflect.method(archiveClass, "read", File.class,
            org.traincontrol.model.ViewListener.class).invoke(null, zip, null);

        String question = (String) support.Reflect.method(archiveClass, "parts", File.class).invoke(archive, yard);

        support.Reflect.method(archiveClass, "writeLayout", File.class).invoke(archive, yard);

        assertEquals(DiskState.text(setup), "{\"the setup\": \"now\"}",
            "the restore wrote the backup's empty setup.json over the setup there now");

        assertEquals(DiskState.text(new File(yard, "config/gleisbild.cs2")), "index from the backup", "the rest of the layout was not restored");

        assertTrue(question.contains(org.traincontrol.util.I18n.f("ui.restoreKeptAsNow", "autonomy/setup.json")),
            "the question does not say the empty file is kept as it is now: " + question);
    }

    /**
     * The same for `autonomy.json`, the legacy file a setup is imported from (OB-254): an empty entry keeps the file
     * there now and the question says so.  Only the autonomy part is written; the window state the archive needs to
     * read is taken out first, so the run's own is not touched.
     *
     * MUTATION: in `RestoreAction.Archive.writeData`, write `autonomyFile` without asking `keepsWhatIsThere`.
     */
    @Test
    public void testARestoreNeverEmptiesTheAutonomyFileWithAnEmptyEntry() throws Exception
    {
        java.io.ByteArrayOutputStream windowState = new java.io.ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(windowState))
        {
            out.writeObject(new java.util.ArrayList<Object>());
        }

        File zip = new File(dir.toFile(), "old-backup.zip");

        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zip)))
        {
            out.putNextEntry(new java.util.zip.ZipEntry("UIState.data"));
            out.write(windowState.toByteArray());
            out.closeEntry();
            out.putNextEntry(new java.util.zip.ZipEntry("autonomy.json"));
            out.closeEntry();
        }

        File legacy = new File(BackupAction.AUTONOMY_FILE_NAME).getAbsoluteFile();
        byte[] was = legacy.exists() ? Files.readAllBytes(legacy.toPath()) : null;

        try
        {
            Files.write(legacy.toPath(), "{\"the legacy setup\": \"now\"}".getBytes(StandardCharsets.UTF_8));

            Class<?> archiveClass = Class.forName("org.traincontrol.gui.app.RestoreAction$Archive");

            Object archive = support.Reflect.method(archiveClass, "read", File.class,
                org.traincontrol.model.ViewListener.class).invoke(null, zip, null);

            support.Reflect.set(archiveClass, archive, "windowState", null);

            String question = (String) support.Reflect.method(archiveClass, "parts", File.class)
                .invoke(archive, (Object) null);

            support.Reflect.method(archiveClass, "writeData").invoke(archive);

            assertEquals(DiskState.text(legacy),
                "{\"the legacy setup\": \"now\"}", "the restore wrote the backup's empty autonomy.json over the file");

            assertTrue(question.contains(org.traincontrol.util.I18n.f("ui.restoreKeptAsNow", "autonomy.json")),
                "the question does not say autonomy.json is kept as it is now: " + question);
        }
        finally
        {
            if (was == null) Files.deleteIfExists(legacy.toPath());
            else Files.write(legacy.toPath(), was);
        }
    }

    private static final String RESTORE = "org.traincontrol.gui.app.RestoreAction";

    /** Skips where the run has no data folder of its own: these claims write icons and layouts into it. */
    private static void needsTheRunsOwnDataFolder()
    {
        if (System.getProperty(Util.DATA_DIR_PROPERTY, "").trim().isEmpty())
        {
            throw new org.testng.SkipException("Not run here: this writes into the data folder, so it runs only where the"
                + " run has its own (one.sh, battery.sh)");
        }
    }

    /** A zip of the entries given, a readable window state first unless one is among them. */
    private File zipOf(String name, java.util.Map<String, byte[]> entries) throws Exception
    {
        java.io.ByteArrayOutputStream state = new java.io.ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(state))
        {
            out.writeObject(new java.util.ArrayList<Object>());
        }

        java.util.Map<String, byte[]> all = new java.util.LinkedHashMap<>();

        all.put("UIState.data", state.toByteArray());
        all.putAll(entries);

        File zip = new File(dir.toFile(), name);

        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(zip)))
        {
            for (java.util.Map.Entry<String, byte[]> entry : all.entrySet())
            {
                out.putNextEntry(new java.util.zip.ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }

        return zip;
    }

    /** What `Archive.read` refuses `zip` with, or null when it reads. */
    private static String refusalOf(File zip) throws Exception
    {
        Class<?> archiveClass = Class.forName(RESTORE + "$Archive");

        try
        {
            support.Reflect.method(archiveClass, "read", File.class, org.traincontrol.model.ViewListener.class)
                .invoke(null, zip, null);

            return null;
        }
        catch (java.lang.reflect.InvocationTargetException refused)
        {
            return refused.getCause().getMessage();
        }
    }

    /** The archive `zipOf` made, read. */
    private static Object read(File zip) throws Exception
    {
        return support.Reflect.method(Class.forName(RESTORE + "$Archive"), "read", File.class,
            org.traincontrol.model.ViewListener.class).invoke(null, zip, null);
    }

    /**
     * A backup whose window state will not read is refused, naming it, before anything is asked or written.
     *
     * MUTATION: in `RestoreAction.Archive.read`, skip the window state's check, and the broken file is offered.
     */
    @Test
    public void testABackupWithAnUnreadableWindowStateIsRefusedNamingIt() throws Exception
    {
        File zip = zipOf("bad-state.zip", java.util.Collections.singletonMap("UIState.data",
            "not a state".getBytes(StandardCharsets.UTF_8)));

        assertEquals(refusalOf(zip), org.traincontrol.util.I18n.f("ui.errorRestoreUnreadable", "bad-state.zip",
            "UIState.data"), "the unreadable window state was not refused with its name");
    }

    /**
     * A layout folder in a backup without its track index (`gleisbild.cs2`) is refused naming the index: the pages mean
     * nothing without it.
     *
     * MUTATION: in `RestoreAction.Archive.read`, skip the check for `gleisbild.cs2`, and the layout is offered.
     */
    @Test
    public void testABackupWithALayoutButNoTrackIndexIsRefusedNamingIt() throws Exception
    {
        File zip = zipOf("no-index.zip", java.util.Collections.singletonMap("Yard/config/other.cs2", new byte[] {1}));

        assertEquals(refusalOf(zip), org.traincontrol.util.I18n.f("ui.errorRestoreUnreadable", "no-index.zip",
            "Yard/config/gleisbild.cs2"), "the layout without its index was not refused with the index's name");
    }

    /**
     * Restoring a layout beside one that already holds a layout goes to a new folder, never over the one there: the
     * first free `-restored` name, and a different one again when that is taken too.
     *
     * MUTATION: in `RestoreAction.layoutDestination`, never move on from the folder beside the data files, and the
     * restore goes over the layout there.
     */
    @Test
    public void testALayoutRestoredBesideAnExistingOneGoesToANewFolder() throws Exception
    {
        needsTheRunsOwnDataFolder();

        File taken = new File(Util.dataPath("FR-296 Yard")).getAbsoluteFile();
        File second = new File(Util.dataPath("FR-296 Yard-restored")).getAbsoluteFile();

        assertFalse(taken.exists() || second.exists(), "precondition: the run's data folder already has FR-296 Yard");

        Object archive = read(zipOf("yard.zip", java.util.Collections.singletonMap("FR-296 Yard/config/gleisbild.cs2",
            new byte[] {1})));

        java.lang.reflect.Method where = support.Reflect.method(Class.forName(RESTORE), "layoutDestination",
            Class.forName(RESTORE + "$Archive"), String.class);

        try
        {
            assertTrue(new File(taken, "config").mkdirs(), "could not build the fixture");

            File first = (File) where.invoke(null, archive, null);

            assertEquals(first, second, "the layout was not put in a folder of its own beside the one there");

            assertTrue(new File(second, "config").mkdirs(), "could not build the fixture");

            File next = (File) where.invoke(null, archive, null);

            assertFalse(next.equals(taken) || next.equals(second) || new File(next, "config").exists(), "the layout was"
                + " put over one already there: " + next);
        }
        finally
        {
            Util.deleteTree(taken, 0);
            Util.deleteTree(second, 0);
            Util.deleteTree(new File(Util.dataPath("FR-296 Yard-restored-3")), 0);
        }
    }

    /**
     * Restoring icons adds them to the icon folder without overwriting: one that is empty in the backup leaves the icon
     * there, one the backup lacks stays, and one it holds is written.
     *
     * MUTATION: in `RestoreAction.Archive.writeData`, write every icon without asking `keepsWhatIsThere`, and the empty
     * entry empties the icon there.
     */
    @Test
    public void testIconsAreRestoredWithoutOverwritingWhatIsThere() throws Exception
    {
        needsTheRunsOwnDataFolder();

        File icons = Util.locIconFolder().getAbsoluteFile();
        File mine = new File(icons, "FR-296 mine.png");
        File other = new File(icons, "FR-296 other.png");
        File added = new File(icons, "FR-296 added.png");

        boolean hadFolder = icons.isDirectory();

        assertTrue(hadFolder || icons.mkdirs(), "could not build the fixture");

        try
        {
            Files.write(mine.toPath(), "kept".getBytes(StandardCharsets.UTF_8));
            Files.write(other.toPath(), "other".getBytes(StandardCharsets.UTF_8));

            java.util.Map<String, byte[]> entries = new java.util.LinkedHashMap<>();

            entries.put("tc_loc_icons/FR-296 mine.png", new byte[0]);
            entries.put("tc_loc_icons/FR-296 added.png", "new".getBytes(StandardCharsets.UTF_8));

            Object archive = read(zipOf("icons.zip", entries));

            Class<?> archiveClass = Class.forName(RESTORE + "$Archive");

            support.Reflect.set(archiveClass, archive, "windowState", null);

            support.Reflect.method(archiveClass, "writeData").invoke(archive);

            assertEquals(DiskState.text(mine), "kept", "an empty icon in"
                + " the backup emptied the icon there");
            assertEquals(DiskState.text(other), "other", "an icon the"
                + " backup lacks was changed");
            assertEquals(DiskState.text(added), "new", "an icon the"
                + " backup holds was not restored");
        }
        finally
        {
            Files.deleteIfExists(mine.toPath());
            Files.deleteIfExists(other.toPath());
            Files.deleteIfExists(added.toPath());

            if (!hadFolder) Files.deleteIfExists(icons.toPath());
        }
    }

    /**
     * The question before a restore says which icons it keeps as they are now.
     *
     * MUTATION: in `RestoreAction.Archive.parts`, leave an icon out of the kept list, and the question does not name it.
     */
    @Test
    public void testTheQuestionNamesTheIconsKeptAsTheyAreNow() throws Exception
    {
        needsTheRunsOwnDataFolder();

        File icons = Util.locIconFolder().getAbsoluteFile();
        File mine = new File(icons, "FR-296 mine.png");

        boolean hadFolder = icons.isDirectory();

        assertTrue(hadFolder || icons.mkdirs(), "could not build the fixture");

        try
        {
            Files.write(mine.toPath(), "kept".getBytes(StandardCharsets.UTF_8));

            Object archive = read(zipOf("icons.zip", java.util.Collections.singletonMap("tc_loc_icons/FR-296 mine.png",
                new byte[0])));

            String question = (String) support.Reflect.method(Class.forName(RESTORE + "$Archive"), "parts", File.class)
                .invoke(archive, (Object) null);

            assertTrue(question.contains(org.traincontrol.util.I18n.f("ui.restoreKeptAsNow", "FR-296 mine.png")), "the"
                + " question does not say the empty icon is kept as it is now: " + question);
        }
        finally
        {
            Files.deleteIfExists(mine.toPath());

            if (!hadFolder) Files.deleteIfExists(icons.toPath());
        }
    }

    /** The entry names of a zip, in order. */
    private static List<String> entriesOf(File zip) throws Exception
    {
        try (java.util.zip.ZipFile read = new java.util.zip.ZipFile(zip))
        {
            return read.stream().map(java.util.zip.ZipEntry::getName).collect(java.util.stream.Collectors.toList());
        }
    }
}
