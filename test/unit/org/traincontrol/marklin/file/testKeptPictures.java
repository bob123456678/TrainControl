package org.traincontrol.marklin.file;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.util.Util;

/**
 * `KeptPictures`' rules on their own (FR-369): what is kept, under which name, and what is thrown away.  When the
 * station is asked is in `testStationPictures`.
 */
public class testKeptPictures
{
    private static final String URL = "http://192.168.0.5/app/assets/lok/BR%20218.png?path=/home/a";

    private final String dataDir = System.getProperty(Util.DATA_DIR_PROPERTY);

    private File root;

    @BeforeMethod
    public void aFolderOfItsOwn() throws Exception
    {
        root = Files.createTempDirectory("tc-kept").toFile();
        System.setProperty(Util.DATA_DIR_PROPERTY, root.getPath());
    }

    @AfterMethod(alwaysRun = true)
    public void putTheFolderBack()
    {
        if (dataDir == null) System.clearProperty(Util.DATA_DIR_PROPERTY);
        else System.setProperty(Util.DATA_DIR_PROPERTY, dataDir);

        Util.deleteTree(root, 0);
    }

    /**
     * A copy comes back as it was kept, for the same path at any address and for no other path.
     *
     * MUTATION: in `KeptPictures.of`, hash the whole address, or only the part before the question mark.
     */
    @Test
    public void testACopyBelongsToItsPathAtAnyAddress()
    {
        assertTrue(KeptPictures.keep(URL, copy("a picture")), "the copy was not written");

        CS2File.Body moved = KeptPictures.read(URL.replace("192.168.0.5", "10.0.0.7:8080"));

        assertNotNull(moved, "the station's new address has no copy");
        assertEquals(Arrays.asList(moved.tag, moved.date, text(moved)), Arrays.asList("\"e\"", "", "a picture"));
        assertNull(KeptPictures.read(URL + "2"), "another path has this one's copy");
        assertNull(KeptPictures.read(URL.replace("218", "219")), "another picture has this one's copy");
    }

    /**
     * No path of the station's leads out of the folder, or cannot be kept.
     *
     * MUTATION: in `KeptPictures.of`, name the file by the path itself.
     */
    @Test
    public void testNoPathLeavesTheFolder() throws Exception
    {
        File folder = KeptPictures.of(URL).getParentFile();

        assertEquals(folder.getParentFile().getCanonicalFile(), root.getCanonicalFile(), "the folder is not in the data folder");
        assertFalse(folder.getName().equals(Util.LOC_ICON_FOLDER) || folder.getName().equals(Util.BACKUP_FOLDER),
            "the copies are among the user's icons or the backups");

        for (String path : new String[] {"/../../LocDB.data", "/..\\..\\LocDB.data", "/%2e%2e/%2e%2e/x", "/C:/Windows/x.png", "/con",
            "/a<b>|\"*?.png", "/\u00fc\u4e2d.png", "", "/", "/x.png?path=../../..", "/" + String.join("", java.util.Collections.nCopies(3000, "x"))})
        {
            assertEquals(KeptPictures.of("http://h" + path).getCanonicalFile().getParentFile(), folder.getCanonicalFile(), path);
            assertTrue(KeptPictures.keep("http://h" + path, copy(path)), "not kept: " + path);
            assertEquals(text(KeptPictures.read("http://h" + path)), path);
        }

        assertEquals(root.list(), new String[] {folder.getName()}, "what is in the data folder");
    }

    @DataProvider
    public Object[][] broken()
    {
        return new Object[][] {{"cut short", 20}, {"empty", 0}, {"changed", -1}};
    }

    /**
     * A copy that is not whole is no copy, and is gone.
     *
     * MUTATION: in `KeptPictures.read`, leave out the comparison of the sums, or the `delete`.
     */
    @Test(dataProvider = "broken")
    public void testACopyThatIsNotWholeIsThrownAway(String what, int length) throws Exception
    {
        KeptPictures.keep(URL, copy("a picture of some length"));

        File file = KeptPictures.of(URL);
        byte[] bytes = Files.readAllBytes(file.toPath());

        if (length < 0) bytes[bytes.length - 3]++;
        else bytes = Arrays.copyOf(bytes, length);

        Files.write(file.toPath(), bytes);

        assertNull(KeptPictures.read(URL), "a copy " + what + " was used");
        assertFalse(file.exists(), "a copy " + what + " was left");
    }

    /**
     * Over the limit the copies confirmed longest ago go, and no more than has to.
     *
     * MUTATION: in `KeptPictures.keep`, sort without `reverseOrder`, or leave out the loop.
     */
    @Test
    public void testTheOldestGoOnceTheFolderIsFull() throws Exception
    {
        KeptPictures.keep(URL, copy("the newest"));

        long now = System.currentTimeMillis();
        File[] old = new File[6];

        for (int i = 0; i < old.length; i++)
        {
            old[i] = KeptPictures.of("http://h/" + i);

            try (RandomAccessFile file = new RandomAccessFile(old[i], "rw"))
            {
                file.setLength(10L * 1024 * 1024);
            }

            // The second written is the oldest
            assertTrue(old[i].setLastModified(now - 3600000L * (i == 1 ? 100 : 50 - i)));
        }

        KeptPictures.keep("http://h/more", copy("one more"));

        StringBuilder left = new StringBuilder();
        for (File file : old) left.append(file.exists() ? 1 : 0);

        assertEquals(left.toString(), "001111", "which of the six copies of 10 MB are left");
        assertNotNull(KeptPictures.read(URL), "a new copy went before an old one");
        assertNotNull(KeptPictures.read("http://h/more"), "the copy just written went");
    }

    /**
     * Without a folder to write to nothing is kept and nothing thrown.
     *
     * MUTATION: in `KeptPictures.keep`, catch nothing.
     */
    @Test
    public void testAFolderThatCannotBeWritten() throws Exception
    {
        assertTrue(KeptPictures.of(URL).getParentFile().createNewFile(), "precondition: a file where the folder belongs");

        assertFalse(KeptPictures.keep(URL, copy("a picture")), "a copy was said to be kept");
        assertNull(KeptPictures.read(URL));
    }

    /**
     * Read while it is written, as by a second program on the folder, a copy is the one or the other, never a mix.
     *
     * MUTATION: in `KeptPictures.keep`, write the file in place.
     */
    @Test
    public void testACopyReadWhileItIsWrittenIsWhole() throws Exception
    {
        String one = String.join("", java.util.Collections.nCopies(60000, "1")), two = one.replace('1', '2');

        assertTrue(KeptPictures.keep(URL, copy(one)));

        FutureTask<Object> writing = new FutureTask<>(() ->
        {
            for (int i = 0; i < 60; i++) KeptPictures.keep(URL, copy(i % 2 == 0 ? two : one));
            return null;
        });
        new Thread(writing, "a second program").start();

        int read = 0;

        while (!writing.isDone())
        {
            CS2File.Body copy = KeptPictures.read(URL);

            // None for the moment in which Windows makes way for the new one
            if (copy == null) continue;

            assertTrue(text(copy).equals(one) || text(copy).equals(two), "a mix of the two");
            read++;
        }

        writing.get(30, TimeUnit.SECONDS);
        assertTrue(read > 0, "precondition: nothing was read meanwhile");
    }

    /**
     * A copy is kept also while others are confirmed, which changes their dates.
     *
     * MUTATION: in `KeptPictures.keep`, sort by `File::lastModified` itself.
     */
    @Test
    public void testACopyIsKeptWhileOthersAreConfirmed() throws Exception
    {
        for (int i = 0; i < 80; i++) assertTrue(KeptPictures.keep("http://h/" + i, copy("picture " + i)));

        FutureTask<Object> keeping = new FutureTask<>(() ->
        {
            for (int i = 0; i < 150; i++) assertTrue(KeptPictures.keep(URL, copy("picture " + i)), "not kept, at write " + i);
            return null;
        });
        new Thread(keeping, "keeping").start();

        java.util.Random any = new java.util.Random(369);
        while (!keeping.isDone())
            KeptPictures.of("http://h/" + any.nextInt(80)).setLastModified(System.currentTimeMillis() - any.nextInt(1000000));

        keeping.get(30, TimeUnit.SECONDS);
    }

    private static CS2File.Body copy(String picture)
    {
        return new CS2File.Body(picture.getBytes(StandardCharsets.UTF_8), -1, "\"e\"", null);
    }

    private static String text(CS2File.Body copy)
    {
        return new String(copy.bytes, StandardCharsets.UTF_8);
    }
}
