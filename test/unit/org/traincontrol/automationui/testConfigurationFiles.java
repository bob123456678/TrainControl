package org.traincontrol.automationui;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.SkipException;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.util.I18n;
import static org.testng.Assert.*;

/**
 * `ConfigurationFiles` on its own, over a store in a scratch folder: what each operation leaves in memory and on disk, and
 * what it refuses.  Its integration claims are `core.testAutonomyDiagramStore`,
 * `regression.testDeleteAsksWhichConfiguration` and `regression.testCancelRestoresPlacements`.
 */
public class testConfigurationFiles
{
    /** A name whose file cannot be written, as on a full disk. */
    private static final String UNWRITABLE = "Unwritable";

    private File layout;
    private AutonomyCompanionStore store;
    private ConfigurationFiles files;

    @BeforeMethod
    public void setUp() throws Exception
    {
        layout = Files.createTempDirectory("configurationfiles").toFile();
        store = new AutonomyCompanionStore(layout)
        {
            @Override
            void writeJson(File target, JSONObject json) throws IOException
            {
                if (target.equals(configurationFile(UNWRITABLE))) throw new IOException("full");
                super.writeJson(target, json);
            }
        };
        files = store.configurationFiles();

        // "Main" and "Spare", both on disk, "Main" with a train and all it carries
        files.createConfiguration("Main", null);
        store.getConfiguration("Main").put("points", new JSONObject().put("1:1,1", new JSONObject()
                .put(AutonomyBuilder.LOCOMOTIVE, "ICE").put(AutonomyBuilder.FACING, "N").put("arrivedFrom", "S")
                .put("arrivedAlong", "1:1,2").put("maxTrainLength", 4)))
            .put("globals", new JSONObject().put("timetable", new JSONArray().put("entry"))
                .put(Layout.PAUSED_LOCOMOTIVES, new JSONArray().put("ICE")).put("minDelay", 7))
            .put(AutonomyCompanionStore.ENTRIES_SET_ASIDE, new JSONArray());
        files.createConfiguration("Spare", null);
        store.save();
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(layout.toPath()))
        {
            walk.sorted(Collections.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    /** The name the file of this configuration says it has, or null with no file. */
    private String nameOnDisk(String configuration) throws IOException
    {
        File file = store.configurationFile(configuration);

        return !file.isFile() ? null
            : new JSONObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)).getString("name");
    }

    /** The refusal an operation answers with; fails when it goes through. */
    private static IOException refusal(org.testng.Assert.ThrowingRunnable operation)
    {
        return expectThrows(IOException.class, operation);
    }

    /** A claim that holds a file undeletable says nothing true elsewhere: only Windows refuses to delete an open file. */
    private static void onlyWhereAnOpenFileStays()
    {
        if (!System.getProperty("os.name").startsWith("Windows")) throw new SkipException("only Windows keeps an open file");
    }

    /**
     * A sparing save leaves a file alone that holds what it would write, and writes one that another program changed or
     * removed since, or whose configuration changed (OB-828); any other save writes them all (OB-537).
     *
     * MUTATION: in `AutonomyCompanionStore.writeJson`, write always; or never ask `sparing`; or compare with the bytes last written instead of
     * the file's.
     */
    @Test
    public void testASparingSaveWritesOnlyWhatTheDiskLacks() throws IOException
    {
        File main = store.configurationFile("Main"), spare = store.configurationFile("Spare");
        String saved = new String(Files.readAllBytes(main.toPath()), StandardCharsets.UTF_8);
        File[] all = {store.setupFile(), main, spare};

        for (File file : all) assertTrue(file.setLastModified(1000000), "precondition: a file could not be dated");

        store.sparing = true;
        store.save();
        for (File file : all) assertEquals(file.lastModified(), 1000000, file.getName() + " was written again");

        // As long as before, so the length alone does not tell
        Files.write(main.toPath(), saved.replace("ICE", "TGV").getBytes(StandardCharsets.UTF_8));
        assertTrue(spare.delete());
        store.save();

        assertEquals(new String(Files.readAllBytes(main.toPath()), StandardCharsets.UTF_8), saved,
            "a file changed by another program was left so");
        assertEquals(nameOnDisk("Spare"), "Spare", "a file removed by another program was not written");
        assertEquals(store.setupFile().lastModified(), 1000000, "a file nobody changed was written");

        store.getConfiguration("Main").put("note", "new");
        store.save();
        assertTrue(new String(Files.readAllBytes(main.toPath()), StandardCharsets.UTF_8).contains("note"),
            "a change was not written");

        for (File file : all) assertTrue(file.setLastModified(1000000), "precondition: a file could not be dated");

        store.sparing = false;
        store.save();
        for (File file : all) assertTrue(file.lastModified() > 1000000, file.getName() + " was not written");
    }

    /**
     * A copy is a copy, with everything or without the trains, and the original keeps its own.
     *
     * MUTATION: in `ConfigurationFiles.createConfiguration`, copy `source` itself instead of its text, or leave out
     * `withoutTrains`; or in `withoutTrains` any one `remove`; and this fails.
     */
    @Test
    public void testACopyTakesEverythingOrLeavesTheTrains() throws IOException
    {
        files.createConfiguration("Whole", "Main");
        files.createConfiguration("Empty", "Main", false);

        JSONObject whole = new JSONObject(store.getConfiguration("Main").toString()).put("name", "Whole");
        assertTrue(store.getConfiguration("Whole").similar(whole), "the copy differs: " + store.getConfiguration("Whole"));

        assertTrue(store.getConfiguration("Empty").similar(new JSONObject().put("name", "Empty")
                .put("points", new JSONObject().put("1:1,1", new JSONObject().put("maxTrainLength", 4)))
                .put("globals", new JSONObject().put("minDelay", 7))),
            "a copy without the trains kept one, or lost a setting: " + store.getConfiguration("Empty"));
        assertTrue(store.getConfiguration("Main").similar(whole.put("name", "Main")), "the copy changed the original");
    }

    /**
     * Creating and importing make the first configuration the active one, and no later one.
     *
     * MUTATION: in `ConfigurationFiles.createConfiguration` or `importConfiguration`, leave out the last line, or its
     * null check, and this fails.
     */
    @Test
    public void testTheFirstConfigurationIsTheActiveOne() throws IOException
    {
        assertEquals(store.getActiveConfiguration(), "Main");

        files.deleteEverything();
        files.importConfiguration("Theirs", new JSONObject().put("name", "Old").put("kept", 1));
        files.importConfiguration("Others", new JSONObject());

        assertEquals(store.getActiveConfiguration(), "Theirs");
        assertTrue(store.getConfiguration("Theirs").similar(new JSONObject().put("name", "Theirs").put("kept", 1)));
    }

    /**
     * A replaced configuration is a full copy under its own name.
     *
     * MUTATION: in `ConfigurationFiles.replaceConfiguration`, leave out the name, or copy the object itself, and this
     * fails.
     */
    @Test
    public void testAReplacedConfigurationKeepsItsName()
    {
        files.replaceConfiguration("Spare", "Main");

        assertEquals(store.getConfiguration("Spare").getString("name"), "Spare");
        assertTrue(store.getConfiguration("Spare").has("points"));

        store.getConfiguration("Spare").remove("points");
        assertTrue(store.getConfiguration("Main").has("points"), "the two share one configuration");
        assertEquals(store.getConfiguration("Main").getString("name"), "Main");
    }

    /**
     * A name taken, and one that would be saved in another configuration's file, are refused at every door with nothing
     * changed, each said as what it is.
     *
     * MUTATION: in `ConfigurationFiles`, make `fileNameTaken` answer null, leave out `refuseASharedFile` at any door, or
     * either `ERROR_NAME_IN_USE` refusal, or give `nameRefused` one message for both; and this fails.
     */
    @Test
    public void testARefusedNameSaysWhy() throws IOException
    {
        files.createConfiguration("Night: Yard", null);

        for (IOException refused : Arrays.asList(refusal(() -> files.createConfiguration("Night_ Yard", null)),
            refusal(() -> files.importConfiguration("Night_ Yard", new JSONObject())),
            refusal(() -> files.renameConfiguration("Main", "Night_ Yard"))))
        {
            assertEquals(((ConfigurationFiles.NameSharesAFile) refused).getSharedWith(), "Night: Yard");
            assertEquals(ConfigurationFiles.nameRefused(refused, " Night_ Yard ", "else"),
                I18n.f("autosetup.ui.errorNameSharesAFile", "Night_ Yard", "Night: Yard"));
        }

        for (IOException refused : Arrays.asList(refusal(() -> files.createConfiguration("Spare", "Main")),
            refusal(() -> files.renameConfiguration("Main", "Spare"))))
        {
            assertEquals(ConfigurationFiles.nameRefused(refused, "Spare", "else"),
                I18n.f("autosetup.ui.errorNameInUse", "Spare"));
        }

        assertEquals(ConfigurationFiles.nameRefused(new IOException("full"), null, "else"), "else");
        assertEquals(store.getConfigurationNames(), Arrays.asList("Main", "Spare", "Night: Yard"));
        assertFalse(store.getConfiguration("Spare").has("points"));
        assertEquals(nameOnDisk("Main"), "Main");
    }

    /**
     * A name too long for a file is refused at every door with nothing changed (OB-651); the longest one taken is saved.
     *
     * MUTATION: in `ConfigurationFiles.refuseASharedFile`, leave out the length, or let 210 characters pass.
     */
    @Test
    public void testANameTooLongForAFileIsRefused() throws IOException
    {
        final String longest = String.join("", Collections.nCopies(200, "n"));

        for (IOException refused : Arrays.asList(refusal(() -> files.createConfiguration(longest + "n", null)),
            refusal(() -> files.importConfiguration(longest + "n", new JSONObject())),
            refusal(() -> files.renameConfiguration("Main", longest + "n"))))
        {
            assertEquals(ConfigurationFiles.nameRefused(refused, longest + "n", "else"),
                I18n.f("autosetup.ui.errorNameTooLong", 200));
        }

        assertEquals(store.getConfigurationNames(), Arrays.asList("Main", "Spare"));

        files.renameConfiguration("Main", longest);
        assertEquals(nameOnDisk(longest), longest);
    }

    /**
     * A rename takes the file and the active mark along, and may take a name that shares the file it already has.
     *
     * MUTATION: in `ConfigurationFiles.renameConfiguration`, leave out the move, the write or the active mark; or in
     * `fileNameTaken`, leave out `except`; and this fails.
     */
    @Test
    public void testARenameTakesTheFileAlong() throws IOException
    {
        files.renameConfiguration("Main", "Day: Yard");

        assertFalse(store.configurationFile("Main").exists(), "the old file was left behind");
        assertEquals(nameOnDisk("Day: Yard"), "Day: Yard");
        assertEquals(store.getActiveConfiguration(), "Day: Yard");

        files.renameConfiguration("Day: Yard", "Day_ Yard");
        files.renameConfiguration("Spare", "SPARE");
        files.renameConfiguration("Nowhere", "Anywhere");

        assertEquals(nameOnDisk("Day_ Yard"), "Day_ Yard");
        assertEquals(nameOnDisk("SPARE"), "SPARE");
        assertEquals(store.getConfigurationNames(), Arrays.asList("Day_ Yard", "SPARE"));

        // Never saved, so there is no file to take
        files.createConfiguration("New", null);
        files.renameConfiguration("New", "Newer");
        assertNull(nameOnDisk("Newer"), "a configuration never saved was written by its rename");
    }

    /**
     * A rename that fails after the file moved puts the file, the name and the active mark back.
     *
     * MUTATION: in `ConfigurationFiles.renameConfiguration`, leave out the move back, or any line after it, and this
     * fails.
     */
    @Test
    public void testARenameThatFailsHalfwayIsTakenBack() throws IOException
    {
        assertEquals(refusal(() -> files.renameConfiguration("Main", UNWRITABLE)).getMessage(),
            I18n.f("autosetup.ui.errorRenameConfigurationFailed", "Main"));

        assertEquals(nameOnDisk("Main"), "Main");
        assertFalse(store.configurationFile(UNWRITABLE).exists(), "the configuration is on disk twice, or under the new name");
        assertEquals(new java.util.TreeSet<>(store.getConfigurationNames()).toString(), "[Main, Spare]");
        assertEquals(store.getConfiguration("Main").getString("name"), "Main");
        assertEquals(store.getActiveConfiguration(), "Main");
    }

    /**
     * A deleted configuration's file goes with it, and another becomes the active one, until none is left.
     *
     * MUTATION: in `ConfigurationFiles.deleteConfiguration`, leave out the file's delete, or the block that hands the
     * active mark on; and this fails.
     */
    @Test
    public void testADeletedConfigurationHandsTheActiveMarkOn() throws IOException
    {
        files.deleteConfiguration("Nowhere");
        files.createConfiguration("Third", null);
        files.deleteConfiguration("Third");
        assertEquals(store.getActiveConfiguration(), "Main", "deleting another moved the active mark");

        files.deleteConfiguration("Main");
        assertFalse(store.configurationFile("Main").exists(), "the file outlived its configuration");
        assertEquals(store.getActiveConfiguration(), "Spare");

        files.deleteConfiguration("Spare");
        assertNull(store.getActiveConfiguration());
        assertTrue(store.getConfigurationNames().isEmpty());
    }

    /**
     * A configuration whose file will not go stays, as the next load would bring it back.
     *
     * MUTATION: in `ConfigurationFiles.deleteConfiguration`, leave out the refusal, and this fails.
     */
    @Test
    public void testAConfigurationWhoseFileStaysIsKept() throws IOException
    {
        onlyWhereAnOpenFileStays();

        try (RandomAccessFile held = new RandomAccessFile(store.configurationFile("Main"), "r"))
        {
            assertEquals(refusal(() -> files.deleteConfiguration("Main")).getMessage(),
                I18n.f("autosetup.ui.errorDeleteConfigurationFailed", "Main"));
        }

        assertEquals(store.getConfigurationNames(), Arrays.asList("Main", "Spare"));
        assertEquals(store.getActiveConfiguration(), "Main");
    }

    /**
     * Deleting everything takes the setup, every configuration, the pre-edit note and the empty folder, but no folder
     * with somebody's file in it.
     *
     * MUTATION: in `ConfigurationFiles.deleteEverything`, leave out any one delete, or `owner.clear()`, and this fails.
     */
    @Test
    public void testDeletingEverythingLeavesOnlyWhatIsNotTheSetups() throws IOException
    {
        File theirs = new File(store.folder(), "notes.txt");
        Files.write(theirs.toPath(), new byte[] {1});
        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));

        files.deleteEverything();

        assertEquals(Arrays.toString(store.folder().list()), "[notes.txt]");
        assertTrue(store.getConfigurationNames().isEmpty());
        assertNull(store.getActiveConfiguration());

        assertTrue(theirs.delete());
        files.deleteEverything();
        assertFalse(store.folder().exists(), "the setup's empty folder was left");
    }

    /**
     * Deleting everything names each file that would not go, having deleted the rest and cleared the memory.
     *
     * MUTATION: in `ConfigurationFiles.deleteEverything`, leave out either the configuration's, the setup's or the
     * note's `failed.add`, and this fails.
     */
    @Test
    public void testDeletingEverythingNamesWhatStayed() throws IOException
    {
        onlyWhereAnOpenFileStays();
        assertTrue(store.editNote().rememberBeforeEdit(store.snapshotSetup()));

        try (RandomAccessFile one = new RandomAccessFile(store.configurationFile("Main"), "r");
            RandomAccessFile two = new RandomAccessFile(store.setupFile(), "r");
            RandomAccessFile three = new RandomAccessFile(store.editNote().beforeEditFile(), "r"))
        {
            assertEquals(refusal(() -> files.deleteEverything()).getMessage(),
                "configuration-Main.json, setup.json, " + store.editNote().beforeEditFile().getName());
        }

        assertFalse(store.configurationFile("Spare").exists(), "one file that stayed kept the others");
        assertTrue(store.getConfigurationNames().isEmpty(), "what was deleted is still in memory");
    }
}
