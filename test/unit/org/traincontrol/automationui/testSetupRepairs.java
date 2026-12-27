package org.traincontrol.automationui;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import static org.testng.Assert.*;

/**
 * `SetupRepairs` on its own: a locomotive or route carried into a store's configurations, on disk too, and the record
 * of what files still lack.  Its integration claims are `regression.testLocomotiveIdentityPropagates`,
 * `ui.testChangeRouteIdPaysWhatItCouldNotWrite` and the on-disk repairs of `core.testAutonomyDiagramStore`.
 */
public class testSetupRepairs
{
    /** A configuration naming `loc` in a placement, a home, an exclusion, the timetable and the paused list. */
    private static JSONObject naming(String loc, int... routes)
    {
        JSONObject point = new JSONObject().put("loc", new JSONObject().put("name", loc)).put("home", loc)
            .put("facing", "E").put("arrivedFrom", "N").put("arrivedAlong", new JSONObject()).put("homeFacing", "W")
            .put("excludedLocs", new JSONArray().put(loc).put("Other"));
        JSONObject globals = new JSONObject().put("timetable", new JSONArray().put(new JSONObject().put("loc", loc)))
            .put(Layout.PAUSED_LOCOMOTIVES, new JSONArray().put(loc)).put("activateRouteIDs", new JSONArray(routes));

        return new JSONObject().put("points", new JSONObject().put("1:1,1", point)).put("globals", globals);
    }

    /**
     * A rename reaches every holder in every configuration, inactive too; a delete takes the name out of each.
     *
     * MUTATION: in `SetupRepairs.repairLocomotiveInPoints`, leave out the home, and this fails.
     */
    @Test
    public void testARenameReachesEveryHolderAndADeleteRemovesIt()
    {
        AutonomyCompanionStore store = new AutonomyCompanionStore(null);
        store.configurations.put("Main", naming("Old"));
        store.configurations.put("Spare", naming("Old"));

        store.repairs().locomotiveRenamed("Old", "New");

        for (JSONObject c : store.configurations.values())
        {
            JSONObject point = c.getJSONObject("points").getJSONObject("1:1,1");
            assertEquals(point.getJSONObject("loc").getString("name"), "New");
            assertEquals(point.getString("home"), "New");
            assertEquals(point.getString("facing") + point.getString("arrivedFrom") + point.getString("homeFacing"), "ENW");
            assertEquals(point.getJSONArray("excludedLocs").toList(), Arrays.asList("New", "Other"));
            assertEquals(c.getJSONObject("globals").getJSONArray("timetable").getJSONObject(0).getString("loc"), "New");
            assertEquals(c.getJSONObject("globals").getJSONArray(Layout.PAUSED_LOCOMOTIVES).toList(),
                Collections.singletonList("New"));
        }

        store.repairs().locomotiveDeleted("New");

        JSONObject c = store.configurations.get("Spare");
        JSONObject point = c.getJSONObject("points").getJSONObject("1:1,1");
        // With where it faced and came from (OB-682): the square's lists alone are left
        assertEquals(point.keySet(), Collections.singleton("excludedLocs"));
        assertEquals(point.getJSONArray("excludedLocs").toList(), Collections.singletonList("Other"));
        assertEquals(c.getJSONObject("globals").getJSONArray("timetable").length(), 0);
        assertFalse(c.getJSONObject("globals").has(Layout.PAUSED_LOCOMOTIVES));
    }

    /**
     * A route's new id replaces the old one in each activation list, and an entry already naming the new id goes; the
     * answer says whether any configuration named the route.
     *
     * MUTATION: in `SetupRepairs.renumberRouteIn`, keep an entry naming `to`, and this fails.
     */
    @Test
    public void testARenumberFollowsTheRouteAndDropsTheStaleId()
    {
        AutonomyCompanionStore store = new AutonomyCompanionStore(null);
        store.configurations.put("Main", naming("A", 3, 7, 5));

        assertTrue(store.repairs().routeRenumbered(3, 5));
        assertEquals(store.configurations.get("Main").getJSONObject("globals").getJSONArray("activateRouteIDs").toList(),
            Arrays.asList(5, 7));
        assertFalse(store.repairs().routeRenumbered(9, 10));
    }

    /**
     * A value saved for a locomotive replaces its copies only where the record names it and already holds the key;
     * null removes it.
     *
     * MUTATION: in `SetupRepairs.updateRecordInPoints`, drop `!stored.has(key)`, and this fails.
     */
    @Test
    public void testARecordIsUpdatedOnlyWhereItHoldsTheKey()
    {
        JSONObject points = naming("A").getJSONObject("points");
        points.getJSONObject("1:1,1").getJSONObject("loc").put("speed", 40);

        assertTrue(SetupRepairs.updateRecordInPoints(points, "A", "speed", 55));
        assertFalse(SetupRepairs.updateRecordInPoints(points, "A", "speed", 55), "an equal value changed the record");
        assertFalse(SetupRepairs.updateRecordInPoints(points, "A", "facing", "left"), "a key the record lacks was added");
        assertFalse(SetupRepairs.updateRecordInPoints(points, "B", "speed", 1), "another locomotive's record changed");
        assertEquals(points.getJSONObject("1:1,1").getJSONObject("loc").getInt("speed"), 55);
        assertTrue(SetupRepairs.updateRecordInPoints(points, "A", "speed", null));
        assertFalse(points.getJSONObject("1:1,1").getJSONObject("loc").has("speed"));
    }

    /**
     * What a record says files lack: a configuration's repair is asked back by name, a route's new id is listed as a
     * route, and a rename is offered by file with its new name.
     *
     * MUTATION: in `SetupRepairs.routesLacking`, test `r.length > 1`, and this fails.
     */
    @Test
    public void testTheRecordSaysWhatEachFileLacks()
    {
        File layout = new File("no-such-layout");
        AutonomyCompanionStore store = new AutonomyCompanionStore(layout);
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();

        store.repairs().lacks(record, Collections.singletonList("Main"), "Old", "New");
        store.repairs().lacks(record, Collections.singletonList("Night"), 3, 4);

        assertEquals(store.repairs().lacking(record, Arrays.asList("Main", "Spare")), Collections.singletonList("Main"));
        assertEquals(SetupRepairs.routesLacking(record).size(), 1);
        assertTrue(SetupRepairs.routesLacking(record).get(0).endsWith("configuration-Night.json"));
        assertEquals(SetupRepairs.renamesLacking(record, names -> String.join(",", names)).values(),
            Collections.singletonList("New"));
        assertEquals(SetupRepairs.layoutsLacking(record), Collections.singleton(layout));
    }

    /**
     * On disk: a setup nothing has open takes the rename and is written back; a layout that never had a setup is left
     * without one.
     *
     * MUTATION: in `SetupRepairs.repairOnDisk`, leave out `what.apply(store)`, and this fails.
     */
    @Test
    public void testARepairOnDiskRewritesASetupAndCreatesNone() throws Exception
    {
        File layout = Files.createTempDirectory("setuprepairs").toFile();
        File bare = Files.createTempDirectory("setuprepairs").toFile();

        try
        {
            AutonomyCompanionStore store = new AutonomyCompanionStore(layout);
            store.configurations.put("Main", naming("Old"));
            store.save();

            assertTrue(SetupRepairs.repairLocomotiveOnDisk(layout, "Old", "New", null));

            AutonomyCompanionStore read = new AutonomyCompanionStore(layout);
            read.load();
            assertEquals(read.getConfiguration("Main").getJSONObject("globals").getJSONArray("timetable")
                .getJSONObject(0).getString("loc"), "New");

            assertTrue(new File(bare, "config").mkdir());
            assertFalse(SetupRepairs.repairLocomotiveOnDisk(bare, "Old", "New", null));
            assertFalse(new File(bare, "config/autonomy").exists(), "a setup was created for a layout with none");
        }
        finally
        {
            delete(layout, bare);
        }
    }

    private static void delete(File... roots) throws Exception
    {
        for (File root : roots)
        {
            try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(root.toPath()))
            {
                walk.sorted(Collections.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private static AutonomyCompanionStore sharing(SetupRepairs.Lacking record, File layout)
    {
        AutonomyCompanionStore store = new AutonomyCompanionStore(layout);
        store.repairs().shareLacking(record);

        return store;
    }

    /**
     * What a page edit's save could not write is read in the files' place, by every store of the window's record, until a
     * write of each file; a renamed or deleted configuration takes its own with it (OB-777).
     *
     * MUTATION: in `ConfigurationFiles.renameConfiguration` or `deleteConfiguration`, leave out `unsaved.remove`; in
     * `keepUnsaved`, keep without asking `stoppedPartway`, or leave `activeConfiguration` out, and the first
     * configuration is the one in use; and this fails.
     */
    @Test
    public void testWhatAPageEditCouldNotWriteIsReadUntilItIsWritten() throws Exception
    {
        File layout = Files.createTempDirectory("setuprepairs").toFile();
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();

        try
        {
            AutonomyCompanionStore store = sharing(record, layout);
            store.configurations.put("Main", naming("Old"));
            store.configurations.put("Night", naming("Old"));
            store.setActiveConfiguration("Main");
            store.save();
            store.setActiveConfiguration("Night");
            store.repairs().keepUnsaved();
            assertFalse(store.repairs().hasUnsaved(), "a save that wrote everything left something kept");

            store.repairs().locomotiveRenamed("Old", "New");
            store.setLinkName(new TileGraph.TileKey("Yard", 1, 1), "Kept");
            store.stoppedPartway = true;
            store.repairs().keepUnsaved();
            assertEquals(SetupRepairs.layoutsLacking(record), Collections.singleton(layout));
            assertEquals(store.repairs().lacking(record, Arrays.asList("Main", "Spare")),
                Collections.singletonList("Main"), "a rename's own message takes a file kept whole for one written");

            AutonomyCompanionStore read = sharing(record, layout);
            read.load();
            assertEquals(read.snapshotSetup().toString(), store.snapshotSetup().toString(), "what the next read takes");
            assertTrue(read.getConfiguration("Main").toString().contains("New"), "the read took the file");
            assertEquals(read.getActiveConfiguration(), "Night", "the configuration in use");

            read.configurationFiles().renameConfiguration("Main", "Day");
            read.configurationFiles().deleteConfiguration("Night");
            assertEquals(SetupRepairs.unsavedFiles(record), Collections.singletonList(read.setupFile()),
                "a configuration written, renamed or deleted is still kept");

            read.save();
            assertFalse(read.repairs().hasUnsaved(), "the save left something kept");
        }
        finally
        {
            delete(layout);
        }
    }

    /**
     * A first setup whose folder cannot be made is a setup all the same: the next read takes it, and once the folder can
     * be made it is written (OB-817).
     *
     * MUTATION: in `AutonomyCompanionStore.exists`, ask for the file alone, or in `load`, skip a folder that is not there.
     */
    @Test
    public void testAFirstSetupThatCouldNotBeWrittenIsReadUntilItIs() throws Exception
    {
        File layout = Files.createTempDirectory("setuprepairs").toFile();
        File blocked = new File(layout, "config/autonomy");
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();

        try
        {
            assertTrue(blocked.getParentFile().mkdir() && blocked.createNewFile(), "precondition: nothing is in the way");

            AutonomyCompanionStore store = sharing(record, layout);
            store.configurations.put("Main", naming("Kept"));
            store.setActiveConfiguration("Main");
            org.testng.Assert.assertThrows(java.io.IOException.class, store::save);
            store.repairs().keepUnsaved();

            AutonomyCompanionStore read = sharing(record, layout);
            read.load();
            assertTrue(read.exists(), "no setup, though one is kept");
            assertTrue(String.valueOf(read.getConfiguration("Main")).contains("Kept"), "what the next read takes");
            assertEquals(read.getActiveConfiguration(), "Main", "the configuration in use");

            assertTrue(blocked.delete(), "precondition: the folder can still not be made");
            assertTrue(SetupRepairs.saveOnDisk(layout, record), "nothing was written");
            assertFalse(read.repairs().hasUnsaved(), "something is still kept");

            AutonomyCompanionStore after = new AutonomyCompanionStore(layout);
            after.load();
            assertTrue(String.valueOf(after.getConfiguration("Main")).contains("Kept"), "what the files say");
        }
        finally
        {
            delete(layout);
        }
    }

    /**
     * What is kept is let go when a file it is kept for was written by others: the next read takes the files, and the
     * folder is named once (OB-777).  Touched alone, a file changes nothing; nor does one that is gone.
     *
     * MUTATION: leave `letTheirFilesWin` out of `AutonomyCompanionStore.load`, and the read takes what was kept; leave
     * `known.put` out of `writeJson`, and what is kept goes though nobody else wrote.
     */
    @Test
    public void testFilesWrittenByOthersWinOverWhatWasKept() throws Exception
    {
        File layout = Files.createTempDirectory("setuprepairs").toFile();
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();

        try
        {
            AutonomyCompanionStore store = sharing(record, layout);
            store.configurations.put("Main", naming("Old"));
            store.save();
            store.repairs().locomotiveRenamed("Old", "Kept");
            store.stoppedPartway = true;
            store.repairs().keepUnsaved();

            File file = store.configurationFile("Main");
            assertTrue(file.setLastModified(file.lastModified() + 60000), "precondition: the file could not be touched");
            assertTrue(store.setupFile().isFile(), "precondition: no setup file");
            AutonomyCompanionStore read = sharing(record, layout);
            read.load();
            assertTrue(read.getConfiguration("Main").toString().contains("Kept"), "a file only touched won");

            Files.write(file.toPath(), naming("Theirs").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            read.load();
            assertTrue(read.getConfiguration("Main").toString().contains("Theirs"), "what was kept won");
            assertFalse(read.repairs().hasUnsaved(), "something is still kept over their files");
            assertEquals(SetupRepairs.nextOvertaken(record), layout);
            assertNull(SetupRepairs.nextOvertaken(record), "named twice");
        }
        finally
        {
            delete(layout);
        }
    }

    /**
     * What is kept for a file only read, never written, stands at the next read, also while another program lets nobody
     * read that file (OB-777).
     *
     * MUTATION: leave `known.put` out of `AutonomyCompanionStore.read`, and what is kept goes; let the IOException out of
     * `letTheirFilesWin`, and the setup cannot be read.
     */
    @Test
    public void testWhatIsKeptForAFileNobodyMayReadStands() throws Exception
    {
        File layout = Files.createTempDirectory("setuprepairs").toFile();
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();

        try
        {
            AutonomyCompanionStore before = sharing(new SetupRepairs.Lacking(), layout);
            before.configurations.put("Main", naming("Old"));
            before.save();

            AutonomyCompanionStore store = sharing(record, layout);
            store.load();
            store.repairs().locomotiveRenamed("Old", "Kept");
            store.stoppedPartway = true;
            store.repairs().keepUnsaved();

            AutonomyCompanionStore read = sharing(record, layout);
            read.load();
            assertTrue(read.getConfiguration("Main").toString().contains("Kept"), "a file nobody wrote won");

            // Only Windows lets a program keep others from reading
            if (!System.getProperty("os.name", "").startsWith("Windows")) return;

            try (java.nio.channels.FileChannel held = java.nio.channels.FileChannel.open(store.configurationFile("Main").toPath(),
                java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_READ))
            {
                read.load();
                assertTrue(read.getConfiguration("Main").toString().contains("Kept"), "a file nobody may read won");
            }
        }
        finally
        {
            delete(layout);
        }
    }

    /**
     * Timetable entries an older build set aside come back after the entry each followed, first when it followed none,
     * and the list goes.
     *
     * MUTATION: in `SetupRepairs.bringBackTheEntriesSetAside`, put an entry that followed none last, and this fails.
     */
    @Test
    public void testEntriesSetAsideComeBackInPlace()
    {
        JSONObject first = new JSONObject().put("loc", "A").put("path", new JSONArray());
        JSONObject second = new JSONObject().put("loc", "B").put("path", new JSONArray());
        JSONObject configuration = new JSONObject().put("globals", new JSONObject().put("timetable",
            new JSONArray().put(first).put(second)));
        configuration.put(AutonomyCompanionStore.ENTRIES_SET_ASIDE, new JSONArray()
            .put(new JSONObject().put("entry", new JSONObject().put("loc", "C")).put("after", first))
            .put(new JSONObject().put("entry", new JSONObject().put("loc", "D"))));

        SetupRepairs.bringBackTheEntriesSetAside(configuration);

        JSONArray table = AutonomySession.storedGlobals(configuration).getJSONArray("timetable");
        StringBuilder order = new StringBuilder();
        for (int i = 0; i < table.length(); i++) order.append(table.getJSONObject(i).getString("loc"));
        assertEquals(order.toString(), "DACB");
        assertFalse(configuration.has(AutonomyCompanionStore.ENTRIES_SET_ASIDE));
    }
}
