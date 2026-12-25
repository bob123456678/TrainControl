package core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.ConfigurationFiles;
import org.traincontrol.automationui.SetupRepairs;
import org.traincontrol.automationui.PageIndex;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;

/**
 * The autonomy setup files: the human decisions the diagram cannot say, and how a diagram change leaves them.
 * No hardware, no UI: a temporary folder and files.
 *
 * @author Adam
 */
public class testAutonomyDiagramStore
{
    private File layout;
    private AutonomyCompanionStore store;

    @BeforeMethod
    public void setUp() throws IOException
    {
        layout = Files.createTempDirectory("tc-autonomy-store").toFile();
        store = new AutonomyCompanionStore(layout);
    }

    @AfterMethod
    public void tearDown()
    {
        delete(layout);
    }

    /**
     * A layout nobody has set autonomy up on loads as empty rather than failing.  That is the state every
     * layout starts in, so it cannot be an error.
     */
    @Test
    public void testALayoutWithNoSetupLoadsEmpty() throws IOException
    {
        assertTrue(store.isUsable());
        assertFalse(store.exists());

        store.load();

        assertTrue(store.getConfigurationNames().isEmpty());
        assertNull(store.getActiveConfiguration());
    }

    /**
     * A direction belongs to one route across a square, and which route survives being written down.
     * `tileDirections` is keyed by a square AND a route; the routes here differ in both numbers, on ONE square.
     *
     * MUTATIONS, both fail this test: swapping `route[0]` and `route[1]` in `readDirectionMap`; and
     * keying by the square alone.
     */
    @Test
    public void testTwoRoutesAcrossOneSquareKeepTheirOwnDirections() throws IOException
    {
        TileKey crossing = new TileKey("1 - Main", 6, 6);

        // Deliberately asymmetric, and deliberately each other's mirror.
        RouteId straight = new RouteId(1, 3);
        RouteId turning = new RouteId(3, 1);

        store.setTileDirection(crossing, straight, Direction.TOWARD_A);
        store.setTileDirection(crossing, turning, Direction.TOWARD_B);

        assertEquals(store.getTileDirection(crossing, straight), Direction.TOWARD_A,
            "the two routes are sharing one entry before anything has even been written - the key is "
            + "not distinguishing them at all");

        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(reloaded.getTileDirection(crossing, straight), Direction.TOWARD_A,
            "the direction of route 1,3 came back wrong - the route half of the key did not survive "
            + "being written down and read back");

        assertEquals(reloaded.getTileDirection(crossing, turning), Direction.TOWARD_B,
            "the direction of route 3,1 came back wrong.  It is route 1,3 reversed, so a reader that "
            + "swaps the two numbers answers this one with the other one's direction");

        // And a route that was never given a direction still has none, so the two above are not
        // simply the same answer handed to everybody.
        assertNull(reloaded.getTileDirection(crossing, new RouteId(2, 2)),
            "a route nobody set a direction for has one, so the key is answering more broadly than it "
            + "should");
    }

    /**
     * Autonomy needs somewhere to put its files, and a layout read from the Central Station has no folder
     * until it is downloaded.  The store says so rather than pretending to save, in words, as the log shows them.
     *
     * MUTATION: in `AutonomyCompanionStore.save`, throw `ERROR_NOT_LOCAL` untranslated.
     */
    @Test
    public void testALayoutWithNoFolderCannotHoldASetup()
    {
        AutonomyCompanionStore nowhere = new AutonomyCompanionStore(null);

        assertFalse(nowhere.isUsable());
        assertFalse(nowhere.exists());

        try
        {
            nowhere.save();
            fail("saving without a layout folder should fail rather than silently do nothing");
        }
        catch (IOException expected)
        {
            // and it names the reason, with its remedy, the download
            assertTrue(expected.getMessage().equals(org.traincontrol.util.I18n.t(AutonomyCompanionStore.ERROR_NOT_LOCAL)),
                expected.getMessage());
        }
    }

    /**
     * A deliberate 0 is kept, survives a save and a load, and reads as no length (OB-274): `getTileLength` answers 0
     * for both, and only `isTileLengthAnswered` tells them apart.
     */
    @Test
    public void testADeliberateZeroIsKeptAndReadsAsNoLength() throws IOException
    {
        TileKey answered = new TileKey("1 - Main", 6, 7);
        TileKey untouched = new TileKey("1 - Main", 7, 7);

        store.answerTileLengthZero(answered);

        assertTrue(store.isTileLengthAnswered(answered), "the deliberate 0 was not recorded");
        assertFalse(store.isTileLengthAnswered(untouched), "a square nobody answered reads as answered");
        assertEquals(store.getTileLength(answered), 0, "a deliberate 0 reads as a length");
        assertFalse(store.measuresAnyTrack(), "a deliberate 0 makes the railway read as measured");
        assertTrue(store.tilesWithALength().isEmpty(), "a deliberate 0 is counted as a length");

        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertTrue(reloaded.isTileLengthAnswered(answered), "the deliberate 0 did not survive a save and a load");
        assertEquals(reloaded.getTileLength(answered), 0);

        reloaded.setTileLength(answered, 0);

        assertFalse(reloaded.isTileLengthAnswered(answered),
            "writing 0 through setTileLength no longer clears the square - the single door's 0 has changed meaning");

        store.setTileLength(untouched, 3);
        store.answerTileLengthZero(untouched);

        assertEquals(store.getTileLength(untouched), 3, "answering 0 overwrote a length already measured");
    }

    /**
     * Everything a person decided survives a round trip.  This is the whole job of the class.
     */
    @Test
    public void testEveryAuthoredDecisionSurvivesARoundTrip() throws IOException
    {
        TileKey station = new TileKey("1 - Main", 4, 7);
        TileKey plain = new TileKey("1 - Main", 5, 7);
        TileKey linkA = new TileKey("1 - Main", 9, 1);
        TileKey linkB = new TileKey("2 - Bottom", 2, 3);

        store.setPointName(station, "Track 14 entrance");
        store.setStation(station, true);
        store.setTileLength(plain, 42);
        store.setTileDirection(plain, new RouteId(0, 0), Direction.TOWARD_A);
        store.setLinkName(linkA, "to the yard");
        store.pairPortals(linkA, linkB);
        store.setPageExcluded("4 - Combined", true);
        store.configurationFiles().createConfiguration("Evening", null);
        store.setActiveConfiguration("Evening");

        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(reloaded.getPointName(station), "Track 14 entrance");
        assertTrue(reloaded.isStation(station));
        assertEquals(reloaded.getTileLength(plain), 42);
        assertEquals(reloaded.getTileDirection(plain, new RouteId(0, 0)), Direction.TOWARD_A);
        assertEquals(reloaded.getLinkName(linkA), "to the yard");
        assertEquals(reloaded.getPortalPartner(linkA), linkB);
        assertEquals(reloaded.getPortalPartner(linkB), linkA, "a pairing is mutual");
        assertTrue(reloaded.getExcludedPages().contains("4 - Combined"));
        assertEquals(reloaded.getActiveConfiguration(), "Evening");
    }

    /**
     * A default is never written as though it were a choice: storing a zero length would add noise to the file and make
     * a later change of default look like a decision somebody made.
     */
    @Test
    public void testDefaultsAreNotStored() throws IOException
    {
        TileKey tile = new TileKey("1 - Main", 3, 3);

        store.setTileLength(tile, 5);
        store.setTileLength(tile, 0);
        store.setTileDirection(tile, new RouteId(0, 0), Direction.NONE);
        store.setTileDirection(tile, new RouteId(0, 0), null);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        String written = new String(Files.readAllBytes(
            new File(layout, "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8);

        assertFalse(written.contains("1 - Main:3,3"),
            "a tile back at its default should leave nothing behind:\n" + written);
    }

    /**
     * Duplicating a configuration takes everything, because a configuration exists to differ in where the
     * locomotives are - starting blank would mean re-entering every decision that has nothing to do with
     * that.
     */
    @Test
    public void testDuplicatingAConfigurationTakesEverything() throws IOException
    {
        store.configurationFiles().createConfiguration("Morning", null);
        store.getConfiguration("Morning").put("placements", new org.json.JSONObject().put("Loc1", "A"));
        store.getConfiguration("Morning").put("globals", new org.json.JSONObject().put("minDelay", 7));

        store.configurationFiles().createConfiguration("Evening", "Morning");

        assertEquals(store.getConfiguration("Evening").getJSONObject("globals").getInt("minDelay"), 7);
        assertEquals(store.getConfiguration("Evening").getJSONObject("placements").getString("Loc1"), "A");

        // and it is a copy, not a shared reference - editing one must not edit the other
        store.getConfiguration("Evening").getJSONObject("globals").put("minDelay", 1);

        assertEquals(store.getConfiguration("Morning").getJSONObject("globals").getInt("minDelay"), 7,
            "duplicating must copy, not alias");
    }

    /**
     * Deleting the configuration that is running leaves another one running (the empty case is
     * testTheLastConfigurationMayBeDeleted).
     */
    @Test
    public void testDeletingTheRunningConfigurationLeavesAnotherRunning() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.configurationFiles().createConfiguration("Second", "Only");

        store.setActiveConfiguration("Only");
        store.configurationFiles().deleteConfiguration("Only");

        assertEquals(store.getConfigurationNames().size(), 1);
        assertEquals(store.getActiveConfiguration(), "Second",
            "deleting the active configuration should leave another one active");
    }

    /**
     * A configuration file that cannot be parsed leaves the loaded setup exactly as it was, and the failure arrives as
     * an IOException, which is what every caller of load catches.
     */
    @Test
    public void testACorruptConfigurationChangesNothing() throws IOException
    {
        store.configurationFiles().createConfiguration("Morning", null);
        store.configurationFiles().createConfiguration("Evening", null);
        store.setActiveConfiguration("Morning");
        store.setStation(new TileKey("main", 2, 3), true);
        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(reloaded.getConfigurationNames().size(), 2, "precondition: both were written");

        // One of them is now unreadable
        File broken = new File(new File(layout, "config" + File.separator + "autonomy"),
            "configuration-Evening.json");

        assertTrue(broken.isFile(), "precondition: the file this test corrupts must exist");

        Files.write(broken.toPath(), "{ not json at all".getBytes(StandardCharsets.UTF_8));

        try
        {
            reloaded.load();

            fail("a corrupt configuration must not load quietly");
        }
        catch (IOException expected)
        {
            assertTrue(String.valueOf(expected.getMessage()).contains("Evening"),
                "the message must name the file, or the user cannot act on it: "
                    + expected.getMessage());
        }

        // and the store is untouched - not emptied, and not half refilled
        assertEquals(reloaded.getConfigurationNames().size(), 2,
            "a failed load emptied the store it was supposed to leave alone");

        assertEquals(reloaded.getActiveConfiguration(), "Morning");

        assertTrue(reloaded.isStation(new TileKey("main", 2, 3)),
            "the shared settings went with it");
    }

    /**
     * Renaming a configuration does not leave the old file behind, which would come back as a duplicate
     * on the next load.
     */
    @Test
    public void testRenamingAConfigurationDoesNotLeaveTheOldFile() throws IOException
    {
        store.configurationFiles().createConfiguration("Morning", null);
        store.setActiveConfiguration("Morning");
        store.save();

        store.configurationFiles().renameConfiguration("Morning", "Evening");
        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(reloaded.getConfigurationNames().size(), 1);
        assertEquals(reloaded.getConfigurationNames().get(0), "Evening");
        assertEquals(reloaded.getActiveConfiguration(), "Evening");
    }

    /**
     * Discarding an edit takes a signal pairing with it: load() must empty the station signals too.  The file holds NO
     * signal for that station, because a changed entry was overwritten by the read and looked fine.
     */
    @Test
    public void testDiscardingAnEditForgetsASignalPairedSinceTheLoad() throws IOException
    {
        TileKey station = new TileKey("1 - Main", 4, 7);
        TileKey signal = new TileKey("1 - Main", 5, 7);

        store.pages().setPageIds(onePage());
        store.setStation(station, true);
        store.save();

        // paired, and never saved
        store.setProtectingSignal(station, signal);

        // which is what discarding does
        store.load();

        assertTrue(store.getProtectingSignals(station).isEmpty(),
            "a signal paired after the load survived the discard, and the next save would write it "
            + "to disk - the railway would then hold trains at a platform on a pairing the user had "
            + "thrown away");
    }

    /**
     * A rename whose save then fails leaves the configuration somewhere: the old file is deleted only by the save
     * that writes the new one.  Simulated by not saving.
     */
    @Test
    public void testARenameThatIsNeverSavedStillLeavesTheConfigurationOnDisk() throws IOException
    {
        store.configurationFiles().createConfiguration("Morning", null);
        store.setActiveConfiguration("Morning");
        store.save();

        store.configurationFiles().renameConfiguration("Morning", "Evening");

        // no save: this is the window a failing save leaves open

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(reloaded.getConfigurationNames().size(), 1,
            "the configuration is on disk under neither name, so a rename followed by a failed save "
            + "destroyed it");

        assertEquals(reloaded.getConfigurationNames().get(0), "Evening",
            "the file did not travel with the name");
    }

    /**
     * Two names that would be written to one file are refused: the sanitizing is many to one, and the next load
     * rebuilds the list from the folder.
     */
    @Test
    public void testTwoNamesCannotShareOneFile() throws IOException
    {
        store.configurationFiles().createConfiguration("Night: Yard", null);

        try
        {
            store.configurationFiles().createConfiguration("Night_ Yard", null);

            fail("a second configuration was created over the first one's file, which destroys it on "
                + "the next save with nothing said");
        }
        catch (IOException expected)
        {
            // right
        }

        // and the same door, reached by renaming
        store.configurationFiles().createConfiguration("Depot", null);

        try
        {
            store.configurationFiles().renameConfiguration("Depot", "Night_ Yard");

            fail("a rename put two configurations in one file");
        }
        catch (IOException expected)
        {
            // right
        }

        assertEquals(store.getConfigurationNames().size(), 2,
            "a refused rename changed the store anyway");
    }

    /**
     * A name that would share another configuration's file is refused as that, naming the other, not as a name
     * already in use (Night: Yard cannot be a file name).  The exact name already taken is still a name in use.
     *
     * MUTATION: have the doors throw `ERROR_NAME_IN_USE` for a shared file again, and this fails.
     *
     * @throws IOException creating the configurations
     */
    @Test
    public void testANameSharingAFileIsRefusedAsThat() throws IOException
    {
        store.configurationFiles().createConfiguration("Night: Yard", null);

        store.configurationFiles().createConfiguration("Depot", null);

        // THE IMPORT DOOR, where the finding was read, and the other two
        for (String door : new String[] {"import", "create", "rename"})
        {
            try
            {
                if ("import".equals(door)) store.configurationFiles().importConfiguration("Night_ Yard", new org.json.JSONObject());
                else if ("create".equals(door)) store.configurationFiles().createConfiguration("Night_ Yard", null);
                else store.configurationFiles().renameConfiguration("Depot", "Night_ Yard");

                fail("the " + door + " door put two configurations in one file");
            }
            catch (ConfigurationFiles.NameSharesAFile refused)
            {
                assertEquals(refused.getMessage(), AutonomyCompanionStore.ERROR_NAME_SHARES_A_FILE);

                assertEquals(refused.getSharedWith(), "Night: Yard", "the " + door + " door's refusal does not name the"
                    + " configuration whose file it is");
            }
            catch (IOException refused)
            {
                fail("the " + door + " door refused a name that shares a file as " + refused.getMessage() + ", and the"
                    + " window then says a configuration called Night_ Yard exists - one that does not (VD17-C6)");
            }
        }

        // AND THE EXACT NAME TAKEN IS STILL A NAME IN USE
        try
        {
            store.configurationFiles().createConfiguration("Night: Yard", null);

            fail("a second configuration of one name was created");
        }
        catch (IOException refused)
        {
            assertEquals(refused.getMessage(), AutonomyCompanionStore.ERROR_NAME_IN_USE,
                "the exact name taken is no longer refused as a name in use");
        }

        assertEquals(store.getConfigurationNames().size(), 2, "a refused name changed the store anyway");
    }

    /**
     * An import that cannot be read leaves the setup exactly as it was: the shared half must not be emptied BEFORE
     * the merged object is parsed.
     */
    @Test
    public void testAnUnreadableImportChangesNothing() throws Exception
    {
        TileKey station = new TileKey("1 - Main", 4, 7);
        TileKey other = new TileKey("1 - Main", 9, 9);

        store.pages().setPageIds(onePage());
        store.setStation(station, true);
        store.setPointName(station, "Bottom Main");
        store.setPointName(other, "Second Point");
        store.configurationFiles().createConfiguration("Mine", null);

        org.json.JSONObject bundle = store.bundles().exportBundle("Mine");

        org.json.JSONObject names = bundle.getJSONObject("shared").getJSONObject("pointNames");

        assertFalse(names.keySet().isEmpty(),
            "precondition: the exported bundle names no points, so there is no key to corrupt");

        // Whichever key the export wrote "other" under, found by its value rather than assumed from the stored-key
        // format: the export translates keys through page ids.
        String otherKey = null;

        for (String k : names.keySet())
        {
            if ("Second Point".equals(names.getString(k)))
            {
                otherKey = k;
                break;
            }
        }

        assertNotNull(otherKey, "precondition: the second point's name is in the export under some key");

        // Remove it locally so the merge below has a gap to fill.  An export imported straight back FILLS NOTHING:
        // every incoming key is already present, and `importBundle`'s merge rule skips each before `readShared` is
        // reached, so a malformed bundle would never be read far enough to notice.
        store.setPointName(other, null);

        // A number where the reader demands a string, under the key the gap will be filled from: `readSquareMap` reads
        // it with `getString`, so it is refused by the type-strict accessor rather than skipped ahead of it.
        names.put(otherKey, 12345);

        boolean threw = false;

        try
        {
            store.bundles().importBundle("Theirs", bundle);
        }
        catch (RuntimeException expected)
        {
            threw = true;
        }

        // MUTATION this catches: change readShared to use opt* accessors instead of the type-strict ones, so the
        // malformed value is coerced instead of rejected.  Nothing throws, and every assertion below would fail.
        assertTrue(threw, "a bundle with a genuinely unreadable entry must be refused, not imported "
            + "silently");

        assertEquals(store.getPointName(station), "Bottom Main",
            "a refused import emptied the setup it was refused by");

        assertTrue(store.isStation(station), "the station went with it");

        assertNull(store.getPointName(other),
            "a refused import must not have half-applied the merge it was refused by");

        assertFalse(store.getConfigurationNames().contains("Theirs"),
            "a refused import must not leave its configuration behind");
    }

    /**
     * A page rename costs nothing, because entries are stored against the page id rather than its name.
     */
    @Test
    public void testRenamingAPageCostsNothingBecauseIdsAreStored() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Old Name", "2");

        store.pages().setPageIds(before);

        TileKey tile = new TileKey("Old Name", 4, 7);

        store.setPointName(tile, "Yard throat");
        store.setStation(tile, true);
        store.setTileLength(tile, 12);
        store.setTileDirection(tile, new RouteId(0, 0), Direction.TOWARD_B);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        // the same page, renamed: same id, new name
        java.util.Map<String, String> after = pageIds("New Name", "2");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        TileKey renamed = new TileKey("New Name", 4, 7);

        assertEquals(reloaded.getPointName(renamed), "Yard throat");
        assertTrue(reloaded.isStation(renamed));
        assertEquals(reloaded.getTileLength(renamed), 12);
        assertEquals(reloaded.getTileDirection(renamed, new RouteId(0, 0)), Direction.TOWARD_B);

        assertTrue(reloaded.pages().getPageIdConflicts().isEmpty(), "a rename is not a conflict");
    }

    /**
     * A page renamed outside TrainControl is still a page that is loaded: `pagesNotLoaded` must follow the id too.
     *
     * MUTATION: delete `if (nowCalled != null && loaded.contains(nowCalled)) continue;` from `pagesNotLoaded`, and this
     * fails.
     *
     * @throws IOException from the temporary folder
     */
    @Test
    public void testAPageRenamedElsewhereIsNotMissing() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Old Name", "2");

        store.pages().setPageIds(before);
        store.setPointName(new TileKey("Old Name", 4, 7), "Yard throat");
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        // the same page, renamed somewhere else: same id, new name
        java.util.Map<String, String> after = pageIds("New Name", "2");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertEquals(reloaded.getPointName(new TileKey("New Name", 4, 7)), "Yard throat",
            "precondition: the renamed page did not keep its settings, so this is not the rename case");

        assertEquals(reloaded.pages().pagesNotLoaded(after.keySet()), java.util.Collections.<String>emptyList(),
            "a page renamed outside TrainControl is loaded and on the screen, and the setup reports it as a page it "
            + "cannot see - so no save tidies the setup while that layout is open, and every save warns about a page "
            + "that is there (GSE-C2)");
    }

    /**
     * A page RENUMBERED, whose page did not load, is still reported as not loaded: the id is believed only where
     * `resolvePage` believes it (MT-135).
     *
     * MUTATION: ask `pageIdToName.get(written.getKey())` in `pagesNotLoaded` instead of
     * `resolvePage(written.getKey())`, and this fails.
     *
     * @throws IOException from the temporary folder
     */
    @Test
    public void testARenumberedPageThatDidNotLoadIsStillMissing() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Yard", "2");

        store.pages().setPageIds(before);
        store.setPointName(new TileKey("Yard", 1, 1), "Yard throat");
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        java.util.Map<String, String> after = pageIds("Main Line", "2", "Yard", "3");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertFalse(reloaded.pages().getPageIdConflicts().isEmpty(), "precondition: the renumber was not read as one");

        assertEquals(reloaded.pages().pagesNotLoaded(java.util.Collections.singletonList("Main Line")),
            java.util.Collections.singletonList("Yard"),
            "Yard did not load, and the setup no longer says so because another page holds its old number - the save "
            + "would tidy against a picture without Yard and drop its settings (GSE-C2, FV3-A1, MT-135)");
    }

    /**
     * A page RENUMBERED is reported rather than adopted: the name each id had is recorded, and a mismatch is surfaced,
     * so a page of settings never silently reattaches to the WRONG page.
     */
    @Test
    public void testAPageRenumberIsReportedRatherThanAdopted() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Yard", "2");

        store.pages().setPageIds(before);
        store.setPointName(new TileKey("Yard", 1, 1), "Yard throat");
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        // id 2 now belongs to a different page - and crucially "Yard" is STILL THERE, under another id.
        // That is what separates a renumber from a rename: after a rename the old name is simply gone.
        java.util.Map<String, String> after = pageIds("Main Line", "2", "Yard", "3");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertFalse(reloaded.pages().getPageIdConflicts().isEmpty(),
            "an id belonging to a different page must be reported");
        assertEquals(reloaded.pages().getPageIdConflicts().get("Yard"), "Main Line");
    }

    /**
     * An import refused for its name keeps a page renumber reported, so a save still declines to tidy (MT-135).
     *
     * MUTATION: in `SetupBundles.importBundle`, drop the `putAll` that puts `pageIdConflicts` back and the
     * renumber is forgotten.
     */
    @Test
    public void testARefusedImportKeepsThePageRenumberReported() throws IOException
    {
        store.pages().setPageIds(pageIds("Yard", "2"));
        store.setPointName(new TileKey("Yard", 1, 1), "Yard throat");
        store.configurationFiles().createConfiguration("Default", null);
        store.save();
        AutonomyCompanionStore reloaded = reloadedUnder(pageIds("Main Line", "2", "Yard", "3"));
        reloaded.configurationFiles().createConfiguration("Night: Yard", null);
        assertTrue(reloaded.pages().isPageNumberingSuspect(), "precondition: the renumber was read");

        org.json.JSONObject file = new org.json.JSONObject().put("configuration", new org.json.JSONObject())
            .put("shared", new org.json.JSONObject().put("names", new org.json.JSONObject()));
        try
        {
            reloaded.bundles().importBundle("Night_ Yard", file);
            fail("precondition: the import was not refused");
        }
        catch (ConfigurationFiles.NameSharesAFile refused)
        {
            // The refusal under test
        }

        assertTrue(reloaded.pages().isPageNumberingSuspect(),
            "a refused import forgot the page renumber: the warning goes and the next save prunes");
    }

    /**
     * A renumbered page's settings follow the PAGE, not the number.  The test above pins that a renumber is REPORTED;
     * this pins where the settings go: `fromStored` must not resolve every stored id through the current index, or a
     * page of settings is handed to whatever track holds that number now (MT-135).
     */
    @Test
    public void testARenumberedPagesSettingsFollowTheNameNotTheNumber() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Yard", "2");

        store.pages().setPageIds(before);

        TileKey tile = new TileKey("Yard", 1, 1);

        store.setPointName(tile, "Yard throat");
        store.setStation(tile, true);
        store.setTileLength(tile, 9);
        store.setTileDirection(tile, new RouteId(0, 0), Direction.TOWARD_B);
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        // "Yard" is still here, under a different id - a renumber, not a rename
        java.util.Map<String, String> after = pageIds("Main Line", "2", "Yard", "3");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertEquals(reloaded.getPointName(tile), "Yard throat",
            "the settings of a renumbered page did not follow it - they were read through whatever "
            + "page holds that id now, which is how a rename came to delete every station on a page");
        assertTrue(reloaded.isStation(tile), "the station did not follow the page");
        assertEquals(reloaded.getTileLength(tile), 9, "the length did not follow the page");
        assertEquals(reloaded.getTileDirection(tile, new RouteId(0, 0)), Direction.TOWARD_B,
            "the direction did not follow the page");

        assertNull(reloaded.getPointName(new TileKey("Main Line", 1, 1)),
            "another page was given this page's settings, which is worse than losing them because "
            + "nothing looks wrong");
        assertFalse(reloaded.isStation(new TileKey("Main Line", 1, 1)),
            "another page was given this page's station");
    }

    /**
     * And an excluded page stays excluded across a renumber, or autonomy would route trains over track nobody meant.
     */
    @Test
    public void testAnExcludedPageStaysExcludedAcrossARenumber() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Yard", "2", "Main Line", "3");

        store.pages().setPageIds(before);
        store.setPageExcluded("Yard", true);
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        // the two pages swap numbers
        java.util.Map<String, String> after = pageIds("Main Line", "2", "Yard", "3");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertTrue(reloaded.getExcludedPages().contains("Yard"),
            "the excluded page rejoined autonomy because its exclusion was read by number");
        assertFalse(reloaded.getExcludedPages().contains("Main Line"),
            "a page nobody excluded was excluded instead");
    }

    /**
     * A page rename must carry everything on that page with it (names, lengths, directions, pairings).
     */
    @Test
    public void testRenamingAPageCarriesEverythingOnIt() throws IOException
    {
        TileKey before = new TileKey("Old Name", 4, 7);
        TileKey partner = new TileKey("2 - Bottom", 1, 1);

        store.setPointName(before, "Yard throat");
        store.setStation(before, true);
        store.setTileLength(before, 12);
        store.setTileDirection(before, new RouteId(0, 0), Direction.TOWARD_B);
        store.setLinkName(before, "yard link");
        store.pairPortals(before, partner);
        store.setPageExcluded("Old Name", true);
        store.setBarredArrivals(before,
            new java.util.LinkedHashSet<>(java.util.Arrays.asList(TilePorts.Side.N)));
        store.setPortalDisabled(before, true);

        // A caption is the awkward one: it is keyed by the square the text sits on and POINTS at the
        // square of the station, so a rename has to move both halves.
        TileKey plaque = new TileKey("Old Name", 4, 8);

        store.setCaption(plaque, before);

        store.renamePage("Old Name", "New Name");

        TileKey after = new TileKey("New Name", 4, 7);

        assertEquals(store.getPointName(after), "Yard throat");
        assertTrue(store.isStation(after));
        assertEquals(store.getTileLength(after), 12);
        assertEquals(store.getTileDirection(after, new RouteId(0, 0)), Direction.TOWARD_B);
        assertEquals(store.getLinkName(after), "yard link");
        assertTrue(store.getExcludedPages().contains("New Name"));

        // both ends of the pairing follow, including the one recorded on the other page
        assertEquals(store.getPortalPartner(after), partner);
        assertEquals(store.getPortalPartner(partner), after,
            "the partner records the renamed page too");

        assertEquals(store.getBarredArrivals(after),
            new java.util.LinkedHashSet<>(java.util.Arrays.asList(TilePorts.Side.N)));

        assertTrue(store.isPortalDisabled(after),
            "a link switched off came back on, silently, and only on the renamed page");

        TileKey renamedPlaque = new TileKey("New Name", 4, 8);

        assertEquals(store.getCaptionTarget(renamedPlaque), after,
            "the caption has to move AND to point at the station's new key - pointing at the old one "
            + "is a caption the next save deletes as unreconcilable");

        // and nothing is left under the old name
        assertNull(store.getPointName(before));
        assertFalse(store.getExcludedPages().contains("Old Name"));
        assertNull(store.getCaptionTarget(plaque));
        assertFalse(store.isPortalDisabled(before));
    }

    /**
     * A deleted tile takes its length and direction with it.  Those belong to the tile, nothing else in
     * the setup referred to them, and a deleted tile starts over.
     */
    @Test
    public void testADeletedTileTakesItsLengthAndDirection() throws IOException
    {
        TileKey kept = new TileKey("1 - Main", 1, 1);
        TileKey removed = new TileKey("1 - Main", 9, 9);

        store.setTileLength(kept, 3);
        store.setTileLength(removed, 8);
        store.setTileDirection(removed, new RouteId(0, 0), Direction.NONE);

        AutonomyCompanionStore.Reconciliation report = store.reconcile(only(kept));

        assertEquals(store.getTileLength(kept), 3, "a tile still on the diagram keeps everything");
        assertEquals(store.getTileLength(removed), 0);
        assertNull(store.getTileDirection(removed, new RouteId(0, 0)));

        assertEquals(report.getDroppedTileProperties().size(), 2, "both are reported, not just removed");

        // AND THE OPERATOR IS TOLD.
        //
        // `isClean()` counts this list, so the dialog has to be built from it too: otherwise a save whose only casualty
        // was lengths and directions would show nothing at all.  What is asserted is the WORDS, because the dialog
        // itself cannot be driven from a battery.
        assertTrue(report.getForgottenNames().isEmpty() && report.getNamesStillReferenced().isEmpty(),
            "precondition: this reconciliation must have dropped ONLY tile properties, or the text "
            + "below could be produced by one of the other two lists");

        String said = org.traincontrol.gui.autonomy.AutonomyReport.describe(report);

        assertFalse(said.isEmpty(),
            "a save that dropped track lengths and directions says nothing at all - isClean() counts "
            + "them, so the dialog is reached, and then there is nothing in it to show");

        assertTrue(said.contains(org.traincontrol.util.I18n.t("autosetup.ui.infoTilePropertiesDropped")),
            "the text does not carry the sentence that explains what was dropped: " + said);
    }

    /**
     * Switching a paired link off switches its partner off too (OB-041): a doorway closed at one end and open at the
     * other is a route that exists one way and not the other.  The same reasoning as OB-031.
     */
    @Test
    public void testSwitchingAPairedLinkOffSwitchesItsPartnerOff() throws IOException
    {
        TileKey here = new TileKey("1 - Main", 2, 2);
        TileKey there = new TileKey("2 - Yard", 5, 5);
        TileKey lonely = new TileKey("1 - Main", 8, 8);

        store.pairPortals(here, there);

        store.setPortalDisabled(here, true);

        assertTrue(store.isPortalDisabled(here), "the end that was switched off is off");

        assertTrue(store.isPortalDisabled(there),
            "the far end of the pair is still switched on. The doorway is now open one way and shut "
            + "the other, which is a route no train can be told about (OB-041)");

        // And back on again, from the other end, because a rule that only closes is half a rule
        store.setPortalDisabled(there, false);

        assertFalse(store.isPortalDisabled(there), "the end that was switched on is on");

        assertFalse(store.isPortalDisabled(here),
            "switching a pair back on from one end left the other end off");

        // An unpaired link is nobody else's business
        store.setPortalDisabled(lonely, true);

        assertTrue(store.isPortalDisabled(lonely));
        assertFalse(store.isPortalDisabled(here), "an unpaired link took an unrelated one with it");
    }

    /**
     * A deleted tile takes its link name and its switched-off flag too: both are remembered BY SQUARE, so a link later
     * drawn there would inherit them.
     */
    @Test
    public void testADeletedTileTakesItsLinkNameAndItsDisabledFlag() throws IOException
    {
        TileKey kept = new TileKey("1 - Main", 1, 1);
        TileKey removed = new TileKey("1 - Main", 9, 9);

        store.setLinkName(kept, "To the yard");
        store.setLinkName(removed, "To nowhere");
        store.setPortalDisabled(removed, true);

        AutonomyCompanionStore.Reconciliation report = store.reconcile(only(kept));

        assertEquals(store.getLinkName(kept), "To the yard", "a tile still on the diagram keeps its name");

        assertNull(store.getLinkName(removed),
            "the name of a link whose square has been deleted is still in the store. The next link "
            + "drawn there inherits it (DD-A1)");

        assertFalse(store.isPortalDisabled(removed),
            "a square with no tile on it is still remembered as a switched-off link. The next link "
            + "drawn there arrives already disabled, and nothing says why (DD-A1)");

        assertTrue(report.getDroppedTileProperties().size() >= 2,
            "both were dropped without being reported. A diagram edit that quietly took a link name "
            + "should be visible rather than discovered later - which is the rule every other "
            + "collection in reconcile already follows");
    }

    /**
     * A name whose tile is gone, that nothing refers to, is forgotten - but said out loud, so a diagram
     * edit that quietly cost a page of names is visible rather than discovered later.
     */
    @Test
    public void testAnUnreferencedNameIsForgottenButReported() throws IOException
    {
        TileKey kept = new TileKey("1 - Main", 1, 1);
        TileKey removed = new TileKey("1 - Main", 9, 9);

        store.configurationFiles().createConfiguration("Evening", null);
        store.setPointName(removed, "Was a station once");
        store.setStation(removed, true);

        AutonomyCompanionStore.Reconciliation report = store.reconcile(only(kept));

        assertNull(store.getPointName(removed), "nothing referred to it, so it goes");
        assertFalse(store.isStation(removed));

        assertEquals(report.getForgottenNames().size(), 1);
        assertTrue(report.getForgottenNames().get(0).contains("Was a station once"));
        assertTrue(report.getNamesStillReferenced().isEmpty());
    }

    /**
     * A deleted tile takes what every configuration keeps of it, not only the one that runs (OB-764).
     *
     * MUTATION: in `AutonomyCompanionStore.reconcile`, leave the configurations' points.
     */
    @Test
    public void testADeletedTileTakesItsSettingsInEveryConfiguration() throws IOException
    {
        for (String name : new String[] {"Day", "Evening"})
        {
            store.configurationFiles().createConfiguration(name, null);
            store.getConfiguration(name).put("points", new org.json.JSONObject().put("1 - Main:1,1",
                new org.json.JSONObject().put("parking", true)).put("1 - Main:9,9", new org.json.JSONObject().put("maxTrainLength", 4)));
        }

        store.reconcile(only(new TileKey("1 - Main", 1, 1)));

        for (String name : new String[] {"Day", "Evening"}) assertEquals(store.getConfiguration(name).getJSONObject("points").keySet(),
            java.util.Collections.singleton("1 - Main:1,1"), name);
    }

    /**
     * A name whose tile is gone but which a timetable still uses is KEPT, and named (reported for a person to
     * resolve), rather than dropped.
     */
    @Test
    public void testAReferencedNameSurvivesAndIsReported() throws IOException
    {
        TileKey kept = new TileKey("1 - Main", 1, 1);
        TileKey removed = new TileKey("1 - Main", 9, 9);

        store.setPointName(removed, "Yard throat");

        store.configurationFiles().createConfiguration("Evening", null);
        store.getConfiguration("Evening").put("timetable",
            new org.json.JSONArray().put(new org.json.JSONObject().put("point", "Yard throat")));

        AutonomyCompanionStore.Reconciliation report = store.reconcile(only(kept));

        assertEquals(store.getPointName(removed), "Yard throat", "something still refers to it");

        assertTrue(report.getForgottenNames().isEmpty());
        assertEquals(report.getNamesStillReferenced().size(), 1);
        assertEquals(report.getNamesStillReferenced().get("Yard throat").get(0), "Evening",
            "the report says WHICH configuration still refers to it");
    }

    /**
     * A pairing with only one end left is worse than no pairing: a train could cross and be unable to
     * return.  So a portal whose partner has gone is released, and reported.
     */
    @Test
    public void testAPairingLosingOneEndIsReleased() throws IOException
    {
        TileKey kept = new TileKey("1 - Main", 1, 1);
        TileKey removed = new TileKey("2 - Bottom", 9, 9);

        store.pairPortals(kept, removed);

        AutonomyCompanionStore.Reconciliation report = store.reconcile(only(kept));

        assertNull(store.getPortalPartner(kept), "half a pairing is released, not left dangling");
        assertFalse(report.getDroppedTileProperties().isEmpty());
    }

    /**
     * A diagram that has not changed reconciles to nothing at all.
     */
    @Test
    public void testAnUnchangedDiagramReconcilesCleanly() throws IOException
    {
        TileKey tile = new TileKey("1 - Main", 1, 1);

        store.setTileLength(tile, 4);
        store.setPointName(tile, "Platform 1");

        assertTrue(store.reconcile(only(tile)).isClean());
        assertEquals(store.getTileLength(tile), 4);
        assertEquals(store.getPointName(tile), "Platform 1");
    }

    /**
     * A file from a newer TrainControl is refused rather than read partially.  Reading what it recognizes
     * and dropping the rest would lose the user's work on the next save.
     */
    @Test
    public void testAFileFromANewerVersionIsRefused() throws IOException
    {
        File folder = new File(layout, "config/autonomy");
        folder.mkdirs();

        Files.write(new File(folder, "setup.json").toPath(),
            "{\"version\": 99, \"pointNames\": {}}".getBytes(StandardCharsets.UTF_8));

        try
        {
            store.load();
            fail("a newer schema should be refused");
        }
        catch (IOException expected)
        {
            assertTrue(expected.getMessage().contains("autosetup"), expected.getMessage());
        }
    }

    /**
     * Fields this version does not know are kept, so a layout opened in an older TrainControl and saved
     * again does not come back stripped.
     */
    @Test
    public void testUnknownFieldsSurviveARoundTrip() throws IOException
    {
        File folder = new File(layout, "config/autonomy");
        folder.mkdirs();

        Files.write(new File(folder, "setup.json").toPath(),
            "{\"version\": 1, \"somethingNewer\": {\"a\": 1}}".getBytes(StandardCharsets.UTF_8));

        store.load();
        store.configurationFiles().createConfiguration("Default", null);
        store.save();

        String written = new String(Files.readAllBytes(
            new File(folder, "setup.json").toPath()), StandardCharsets.UTF_8);

        assertTrue(written.contains("somethingNewer"),
            "a field from a newer version must not be dropped:\n" + written);
    }

    /** A page index in the order given: each page's name, then its id. */
    private static java.util.Map<String, String> pageIds(String... nameThenId)
    {
        java.util.Map<String, String> ids = new java.util.LinkedHashMap<>();

        for (int i = 0; i < nameThenId.length; i += 2) ids.put(nameThenId[i], nameThenId[i + 1]);

        return ids;
    }

    /** A second store on the same folder, loaded under a page index. */
    private AutonomyCompanionStore reloadedUnder(java.util.Map<String, String> ids) throws IOException
    {
        AutonomyCompanionStore reloaded = new AutonomyCompanionStore(layout);
        reloaded.pages().setPageIds(ids);
        reloaded.load();

        return reloaded;
    }

    /** A second store on the same folder, loaded. */
    private AutonomyCompanionStore reloadedStore() throws IOException
    {
        AutonomyCompanionStore reloaded = new AutonomyCompanionStore(layout);
        reloaded.load();

        return reloaded;
    }

    private Set<TileKey> only(TileKey... tiles)
    {
        Set<TileKey> out = new LinkedHashSet<>();

        for (TileKey tile : tiles)
        {
            out.add(tile);
        }

        return out;
    }

    private void delete(File file)
    {
        File[] children = file.listFiles();

        if (children != null)
        {
            for (File child : children)
            {
                delete(child);
            }
        }

        file.delete();
    }

    /**
     * A setup that cannot be read leaves the one in memory alone: load() must not empty the store before opening the
     * file, or "exit without saving" would leave a blank store one Save away from a blank disk.
     */
    @Test
    public void testAFailedLoadKeepsWhatWasAlreadyThere() throws Exception
    {
        File folder = Files.createTempDirectory("tc-setup").toFile();

        org.traincontrol.automationui.AutonomyCompanionStore store =
            new org.traincontrol.automationui.AutonomyCompanionStore(folder);

        store.setPointName(new TileKey("main", 2, 2), "Bahnhof");
        store.save();

        // and now the file goes bad under it, as a sync or a crashed write would leave it
        File setup = new File(folder, "config/autonomy/setup.json");

        assertTrue(setup.isFile(), "the store did not write " + setup);

        Files.write(setup.toPath(), "{ this is not json".getBytes(StandardCharsets.UTF_8));

        try
        {
            store.load();

            fail("a setup file that is not JSON has to be reported, not accepted");
        }
        catch (IOException expected)
        {
            // which is the point: it throws
        }

        assertEquals(store.getPointName(new TileKey("main", 2, 2)), "Bahnhof",
            "a load that failed must leave the setup exactly as it was");
    }

    /**
     * A square-keyed entry whose value will not read is dropped whole, and a list keeps the members that read: a pair
     * pointing nowhere goes, a list loses only its bad member, and a list with nothing left goes too.  A bad key whose
     * value is no string still fails the pair reader, as it always did, and the list reader skips it.
     *
     * MUTATION: store a list whose members all failed, or a pair whose value failed, or read a pair's value only where
     * its key parses, and this fails.
     */
    @Test
    public void testAnEntryThatWillNotReadIsDroppedAndAListKeepsWhatReads() throws Exception
    {
        org.json.JSONObject root = new org.json.JSONObject()
            .put("pairs", new org.json.JSONObject().put("main:1,1", "nowhere").put("main:2,2", "main:3,3"))
            .put("lists", new org.json.JSONObject().put("main:1,1", new org.json.JSONArray().put("nowhere").put("main:3,3"))
                .put("main:2,2", new org.json.JSONArray().put("nowhere")).put("main:4,4", "main:5,5"));
        org.json.JSONObject corrupt = new org.json.JSONObject().put("pairs", new org.json.JSONObject().put("nowhere", 7))
            .put("lists", new org.json.JSONObject().put("nowhere", 7));

        java.util.Map<TileKey, TileKey> pairs = new java.util.LinkedHashMap<>();
        java.util.Map<TileKey, java.util.List<TileKey>> lists = new java.util.LinkedHashMap<>();
        java.lang.reflect.Method pairReader = support.Reflect.method(PageIndex.class, "readSquarePairMap",
            org.json.JSONObject.class, String.class, java.util.Map.class);
        java.lang.reflect.Method listReader = support.Reflect.method(PageIndex.class, "readSquareListMap",
            org.json.JSONObject.class, String.class, java.util.Map.class);

        pairReader.invoke(store.pages(), root, "pairs", pairs);
        listReader.invoke(store.pages(), root, "lists", lists);
        listReader.invoke(store.pages(), corrupt, "lists", lists);

        assertThrows(java.lang.reflect.InvocationTargetException.class,
            () -> pairReader.invoke(store.pages(), corrupt, "pairs", new java.util.HashMap<>()));

        assertEquals(pairs, java.util.Collections.singletonMap(new TileKey("main", 2, 2), new TileKey("main", 3, 3)),
            "a pair whose value is no square must go, and the good one stay");

        java.util.Map<TileKey, java.util.List<TileKey>> expected = new java.util.LinkedHashMap<>();
        expected.put(new TileKey("main", 1, 1), java.util.Collections.singletonList(new TileKey("main", 3, 3)));
        expected.put(new TileKey("main", 4, 4), java.util.Collections.singletonList(new TileKey("main", 5, 5)));

        assertEquals(lists, expected, "a list keeps its readable members, a single square reads as a list of one, and a"
            + " list with none left goes");
    }

    // captions

    /**
     * A caption survives being written out and read back, including the page being renamed.
     */
    @Test
    public void testACaptionSurvivesASaveAndLoad() throws IOException
    {
        TileKey caption = new TileKey("main", 4, 5);
        TileKey station = new TileKey("main", 4, 4);

        store.setCaption(caption, station);
        store.save();

        AutonomyCompanionStore reopened = new AutonomyCompanionStore(layout);
        reopened.load();

        assertEquals(reopened.getCaptionTarget(caption), station,
            "a caption is part of the setup, so it has to come back with it");

        assertTrue(reopened.captionsFor(station).contains(caption),
            "and the station can find what is showing its name");
    }

    /**
     * A caption made after a LOAD survives the next save: leave "captions" off the list of fields this version knows
     * and the stale copy read at load is written back over it.
     */
    @Test
    public void testACaptionMadeAfterALoadSurvivesTheNextSave() throws IOException
    {
        TileKey caption = new TileKey("main", 4, 5);
        TileKey station = new TileKey("main", 4, 4);

        // a setup that already exists, so the next store has something to read
        store.setPointName(station, "Bahnhof");
        store.save();

        AutonomyCompanionStore second = new AutonomyCompanionStore(layout);
        second.load();

        second.setCaption(caption, station);
        second.save();

        AutonomyCompanionStore third = new AutonomyCompanionStore(layout);
        third.load();

        assertEquals(third.getCaptionTarget(caption), station,
            "a caption made after a load must still be on disk after the save that followed it");
    }

    /**
     * One square holds one caption, and one station may be captioned in several places.  The editor never makes
     * several (OB-256); the setup check reports a station whose name is drawn twice on one page as an ERROR (OB-341).
     */
    @Test
    public void testASquareHoldsOneCaptionAndAStationMayHaveSeveral()
    {
        TileKey station = new TileKey("main", 4, 4);
        TileKey other = new TileKey("main", 8, 8);

        TileKey west = new TileKey("main", 3, 5);
        TileKey east = new TileKey("main", 5, 5);

        store.setCaption(west, station);
        store.setCaption(east, station);

        assertEquals(store.captionsFor(station).size(), 2, "both ends of the platform name it");

        // and a second caption on one square replaces the first rather than joining it
        store.setCaption(west, other);

        assertEquals(store.getCaptionTarget(west), other);
        assertEquals(store.captionsFor(station).size(), 1);
    }

    /**
     * A caption goes when either end of it does, its own square or the sensor it is about.
     */
    @Test
    public void testReconcileDropsACaptionWhenEitherEndIsGone()
    {
        TileKey caption = new TileKey("main", 4, 5);
        TileKey station = new TileKey("main", 4, 4);

        store.setCaption(caption, station);

        // Asserted before reconciling, so that the two assertNulls below cannot pass by the caption
        // never having existed - which is how a test of an absence quietly stops testing anything.
        assertEquals(store.getCaptionTarget(caption), station, "the fixture did not set the caption");

        // the sensor is deleted from the diagram, its caption square is not
        store.reconcile(new LinkedHashSet<>(java.util.Arrays.asList(caption)));

        assertNull(store.getCaptionTarget(caption),
            "a caption about track that is gone is a caption about nothing");

        store.setCaption(caption, station);

        // And now the other way round - which is DELIBERATELY not symmetric.
        //
        // The sensor stays and the square the text sat on is emptied.  The caption stays: it is allowed to sit on blank
        // space, the most readable place for one, so "no component on that square" cannot mean "no caption".
        store.reconcile(new LinkedHashSet<>(java.util.Arrays.asList(station)));

        assertEquals(store.getCaptionTarget(caption), station,
            "a caption on a square with nothing on it is where captions are supposed to go");

        // And the page going takes it, because then neither end is anywhere
        store.reconcile(new LinkedHashSet<TileKey>());

        assertNull(store.getCaptionTarget(caption),
            "a caption whose page has gone is about nothing at all");
    }

    // getting back out

    /**
     * The last configuration may be deleted: refusing would make setting autonomy up a one-way door.
     */
    @Test
    public void testTheLastConfigurationMayBeDeleted() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");
        store.save();

        store.configurationFiles().deleteConfiguration("Only");

        assertTrue(store.getConfigurationNames().isEmpty(), "the last one should have gone");
        assertNull(store.getActiveConfiguration(), "and nothing is active any more");

        store.save();

        AutonomyCompanionStore reopened = new AutonomyCompanionStore(layout);
        reopened.load();

        assertTrue(reopened.getConfigurationNames().isEmpty(),
            "and it stays gone, rather than coming back on the next load");
    }

    /**
     * Deleting one of several still leaves a sensible active configuration.
     */
    @Test
    public void testDeletingTheActiveConfigurationPromotesAnother() throws IOException
    {
        store.configurationFiles().createConfiguration("Morning", null);
        store.configurationFiles().createConfiguration("Evening", null);
        store.setActiveConfiguration("Morning");

        store.configurationFiles().deleteConfiguration("Morning");

        assertEquals(store.getConfigurationNames().size(), 1);
        assertEquals(store.getActiveConfiguration(), "Evening",
            "with one left, that is the one running");
    }

    /**
     * A configuration renamed away and back rewrites its file whole, so the repairs a failed save left that file
     * lacking go: the next read does not do them again over what was written.
     *
     * MUTATION: in `ConfigurationFiles.renameConfiguration`, leave out removing the files' repairs from the record, and this
     * fails.
     */
    @Test
    public void testARenamedConfigurationsFileLacksNothing() throws IOException
    {
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();
        store.repairs().shareLacking(record);
        store.configurationFiles().createConfiguration("Main", null);
        place(store.getConfiguration("Main"), "1:4,4", "Kept");
        store.save();

        // As a failed save of a deletion of Kept and a rename onto it leaves the file
        store.repairs().lacks(record, java.util.Arrays.asList("Main"), "Kept", null);
        store.repairs().lacks(record, java.util.Arrays.asList("Main"), "Was", "Kept");
        store.configurationFiles().renameConfiguration("Main", "Tmp");
        store.configurationFiles().renameConfiguration("Tmp", "Main");
        store.load();

        assertTrue(store.getConfiguration("Main").toString().contains("\"Kept\""), "the read did the repairs again"
            + " over the written file: " + store.getConfiguration("Main"));
    }

    /**
     * A deleted configuration takes the repairs its file lacked with it: a file of that name brought back, as a sync
     * client can, is read as it was written.
     *
     * MUTATION: in `ConfigurationFiles.deleteConfiguration`, leave out removing the file's repairs from the record, and this
     * fails.
     */
    @Test
    public void testADeletedConfigurationsFileLacksNothing() throws IOException
    {
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();
        File file = new File(layout, "config/autonomy/configuration-Other.json");
        store.repairs().shareLacking(record);
        store.configurationFiles().createConfiguration("Main", null);
        store.configurationFiles().createConfiguration("Other", null);
        place(store.getConfiguration("Other"), "1:4,4", "Kept");
        store.save();
        assertTrue(file.isFile(), "precondition: the configuration is not kept in " + file);

        byte[] written = Files.readAllBytes(file.toPath());
        store.repairs().lacks(record, java.util.Arrays.asList("Other"), "Kept", null);
        store.configurationFiles().deleteConfiguration("Other");
        Files.write(file.toPath(), written);
        store.load();

        assertTrue(store.getConfiguration("Other").toString().contains("\"Kept\""), "the read did a deleted file's"
            + " repair over the file brought back: " + store.getConfiguration("Other"));
    }

    /**
     * What a layout folder held at the start owes (FR-261): a rename until it reads, when a folder with no setup owes
     * nothing and one with a setup has it written.
     *
     * MUTATION: in `SetupRepairs.repairOnDisk`, keep the folder's record when it reads with no setup; and this
     * fails.
     */
    @Test
    public void testAHeldFoldersRenameIsOwedUntilItReads() throws Exception
    {
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();
        store.repairs().lacksAll(record, "Was", "Kept");
        assertTrue(new File(layout, "config/gleisbilder").mkdirs(), "the layout's pages folder was not made");
        assertFalse(SetupRepairs.saveOnDisk(layout, record), "a folder with no setup was written");
        assertFalse(owes(record), "a folder with no setup still owes the rename");

        store.configurationFiles().createConfiguration("Main", null);
        place(store.getConfiguration("Main"), "1:4,4", "Was");
        store.save();
        store.repairs().lacksAll(record, "Was", "Kept");
        assertTrue(SetupRepairs.saveOnDisk(layout, record), "the setup was not written");
        String main = new String(Files.readAllBytes(new File(layout, "config/autonomy/configuration-Main.json")
            .toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(main.contains("\"Kept\"") && !main.contains("\"Was\""), "the setup lacks the rename: " + main);
        assertFalse(owes(record), "the write left the rename owed");
    }

    /**
     * A full save leaves no file of its folder lacking a rename, and Delete Everything leaves nothing the folder owes
     * (FR-261): a later Retry would otherwise name a file that is gone.
     *
     * MUTATION: in `AutonomyCompanionStore.save` and `ConfigurationFiles.deleteEverything`, leave out `lacksNothing`; and this
     * fails.
     */
    @Test
    public void testNoFileIsLeftLackingOnceTheFolderIsWrittenOrEmptied() throws Exception
    {
        SetupRepairs.Lacking record = new SetupRepairs.Lacking();
        store.repairs().shareLacking(record);
        store.configurationFiles().createConfiguration("Main", null);
        store.save();

        store.repairs().lacks(record, java.util.Arrays.asList("Gone"), "Was", "Kept");
        store.save();
        assertFalse(owes(record), "a full save left a file that is no configuration lacking");

        store.repairs().lacks(record, java.util.Arrays.asList("Main"), "Was", "Kept");
        store.repairs().lacksAll(record, "Old", "New");
        store.configurationFiles().deleteEverything();
        assertFalse(owes(record), "Delete Everything left the folder owing renames");
    }

    /** Whether `record` still holds a repair some file or folder lacks. */
    private static boolean owes(SetupRepairs.Lacking record) throws Exception
    {
        for (String map : new String[] {"files", "folders"})
        {
            if (!((java.util.Map<?, ?>) support.Reflect.get(SetupRepairs.Lacking.class, record, map)).isEmpty())
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Deleting everything removes the files and the decisions, and leaves the track diagram alone.
     */
    @Test
    public void testDeletingEverythingRemovesTheFilesAndTheDecisions() throws IOException
    {
        TileKey station = new TileKey("main", 4, 4);

        store.setPointName(station, "Bahnhof");
        store.setStation(station, true);
        store.setCaption(new TileKey("main", 4, 5), station);
        store.configurationFiles().createConfiguration("Morning", null);
        store.configurationFiles().createConfiguration("Evening", null);
        store.save();

        File setup = new File(layout, "config/autonomy/setup.json");

        assertTrue(setup.isFile(), "the fixture did not write " + setup);

        store.configurationFiles().deleteEverything();

        assertFalse(setup.isFile(), "the setup file should be gone");
        assertTrue(store.getConfigurationNames().isEmpty());
        assertNull(store.getPointName(station), "and every decision with it");
        assertFalse(store.isStation(station));
        assertNull(store.getCaptionTarget(new TileKey("main", 4, 5)));

        // and a store opened on the same layout afterwards finds nothing, rather than a half-deleted
        // setup that loads
        AutonomyCompanionStore reopened = new AutonomyCompanionStore(layout);

        assertFalse(reopened.exists(), "there should be no setup left to find");

        reopened.load();

        assertTrue(reopened.getConfigurationNames().isEmpty());
        assertNull(reopened.getPointName(station));

        // the layout folder itself is untouched: autonomy has no business deleting somebody's diagram
        assertTrue(layout.isDirectory(), "the layout folder is not autonomy to remove");
    }

    /**
     * The one page these export tests use, under a fixed id so a second store agrees about it.
     */
    private java.util.Map<String, String> onePage()
    {
        java.util.Map<String, String> ids = new java.util.LinkedHashMap<>();

        ids.put("1 - Main", "1");

        return ids;
    }

    /**
     * An exported configuration carries the station names and station flags it refers to, asserted through a real
     * import into an empty store (a bundle with the right fields that the importer ignored would pass on keys alone).
     */
    @Test
    public void testAnExportCarriesTheNamesTheConfigurationRefersTo() throws Exception
    {
        store.pages().setPageIds(onePage());

        TileKey platform = new TileKey("1 - Main", 4, 7);

        store.setStation(platform, true);
        store.setPointName(platform, "Hauptbahnhof");
        store.setTileLength(platform, 240);

        store.configurationFiles().createConfiguration("Adam 1", null);

        org.json.JSONObject bundle = store.bundles().exportBundle("Adam 1");

        assertNotNull(bundle, "there was no such configuration to export");

        File second = Files.createTempDirectory("tc-autonomy-store-2").toFile();

        try
        {
            // A different setup entirely: the same track, nothing filled in yet
            AutonomyCompanionStore fresh = new AutonomyCompanionStore(second);
            fresh.pages().setPageIds(onePage());

            int filled = fresh.bundles().importBundle("Adam 1", new org.json.JSONObject(bundle.toString()));

            assertTrue(filled > 0, "the import filled nothing in, so the file carried nothing to fill");

            assertEquals(fresh.getPointName(platform), "Hauptbahnhof",
                "the station name did not travel with the configuration that refers to it");

            assertTrue(fresh.isStation(platform),
                "the square is not a station here, so the configuration refers to a point that is not one");

            assertEquals(fresh.getTileLength(platform), 240, "the length did not travel");

            assertTrue(fresh.getConfigurationNames().contains("Adam 1"),
                "the configuration itself did not arrive");
        }
        finally
        {
            delete(second);
        }
    }

    /**
     * Importing fills gaps and never overwrites a name this setup already has.
     */
    @Test
    public void testImportingFillsGapsAndOverwritesNothing() throws Exception
    {
        TileKey shared = new TileKey("1 - Main", 4, 7);
        TileKey onlyTheirs = new TileKey("1 - Main", 5, 7);

        store.pages().setPageIds(onePage());

        store.setStation(shared, true);
        store.setPointName(shared, "Their name for it");

        store.setStation(onlyTheirs, true);
        store.setPointName(onlyTheirs, "Only they have this");

        store.configurationFiles().createConfiguration("Adam 1", null);

        org.json.JSONObject bundle = store.bundles().exportBundle("Adam 1");

        File second = Files.createTempDirectory("tc-autonomy-store-2").toFile();

        try
        {
            AutonomyCompanionStore local = new AutonomyCompanionStore(second);
            local.pages().setPageIds(onePage());

            local.setStation(shared, true);
            local.setPointName(shared, "My name for it");

            local.bundles().importBundle("Adam 1", new org.json.JSONObject(bundle.toString()));

            assertEquals(local.getPointName(shared), "My name for it",
                "importing renamed a station this setup had already named");

            assertEquals(local.getPointName(onlyTheirs), "Only they have this",
                "importing did not fill in the name this setup was missing");
        }
        finally
        {
            delete(second);
        }
    }

    /**
     * A file written before exporting carried the shared half still imports.
     */
    @Test
    public void testABareConfigurationFileStillImports() throws Exception
    {
        store.pages().setPageIds(onePage());
        store.configurationFiles().createConfiguration("Old Export", null);

        // The old format: the configuration object on its own, with no shared half beside it
        org.json.JSONObject bare =
            new org.json.JSONObject(store.getConfiguration("Old Export").toString());

        File second = Files.createTempDirectory("tc-autonomy-store-2").toFile();

        try
        {
            AutonomyCompanionStore fresh = new AutonomyCompanionStore(second);
            fresh.pages().setPageIds(onePage());

            int filled = fresh.bundles().importBundle("Old Export", bare);

            assertEquals(filled, 0, "a bare configuration has no shared half, so nothing can be filled");

            assertTrue(fresh.getConfigurationNames().contains("Old Export"),
                "the configuration from an older export did not arrive");
        }
        finally
        {
            delete(second);
        }
    }

    /**
     * A caption survives being written to disk and read back under the page's id: captions alone go through
     * translateTileMap and untranslateTileMap.
     */
    @Test
    public void testACaptionResolvesAfterAReloadUnderPageIds() throws IOException
    {
        java.util.Map<String, String> ids = pageIds("1 - Main", "1");

        store.pages().setPageIds(ids);

        TileKey station = new TileKey("1 - Main", 4, 7);
        TileKey where = new TileKey("1 - Main", 5, 7);

        store.setStation(station, true);
        store.setPointName(station, "Hauptbahnhof");
        store.setCaption(where, station);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        AutonomyCompanionStore reloaded = reloadedUnder(ids);

        assertEquals(reloaded.getCaptionTarget(where), station,
            "the caption does not resolve by page name after a reload, so the diagram has nothing to "
                + "draw even though the file plainly holds it");

        assertEquals(reloaded.captionsFor(station), java.util.Collections.singleton(where),
            "the station cannot find its own caption after a reload");
    }

    /**
     * And a caption placed on the station's own square, which is what an import leaves.
     */
    @Test
    public void testACaptionOnItsOwnStationResolvesAfterAReload() throws IOException
    {
        java.util.Map<String, String> ids = pageIds("1 - Main", "1");

        store.pages().setPageIds(ids);

        TileKey station = new TileKey("1 - Main", 4, 7);

        store.setStation(station, true);
        store.setPointName(station, "Hauptbahnhof");
        store.setCaption(station, station);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        AutonomyCompanionStore reloaded = reloadedUnder(ids);

        assertEquals(reloaded.getCaptionTarget(station), station,
            "a station captioned on its own square does not resolve after a reload");
    }

    /**
     * A page's EXCLUSION survives a rename too, because it is stored by id.  `renamePage` has no production caller:
     * every real rename is an EXTERNAL one, which is what this test performs.
     */
    @Test
    public void testAnExcludedPageIsStillExcludedAfterItIsRenamed() throws IOException
    {
        java.util.Map<String, String> before = pageIds("Scenery", "3", "Old Name", "2");

        store.pages().setPageIds(before);

        store.setPageExcluded("Old Name", true);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        java.util.Map<String, String> after = pageIds("Scenery", "3", "New Name", "2");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertTrue(reloaded.getExcludedPages().contains("New Name"),
            "the renamed page is no longer excluded, so it has silently rejoined autonomy - and on the "
            + "layout this setting exists for that puts two Points on one sensor (UR-7)");

        assertFalse(reloaded.getExcludedPages().contains("Old Name"),
            "the old name is still in the set. Nothing prunes it, so it stays there for ever, and a "
            + "page later given that name would be excluded for a reason nobody can find");
    }

    /**
     * And a page the index has never heard of keeps its name, so nothing is lost by translating.
     */
    @Test
    public void testAnExcludedPageWithNoIdKeepsItsName() throws IOException
    {
        java.util.Map<String, String> known = pageIds("Known", "2");

        store.pages().setPageIds(known);

        store.setPageExcluded("Not in the index", true);
        store.configurationFiles().createConfiguration("Default", null);

        store.save();

        AutonomyCompanionStore reloaded = reloadedUnder(known);

        assertTrue(reloaded.getExcludedPages().contains("Not in the index"),
            "a page with no id in the index lost its exclusion. Files written before this change hold "
            + "NAMES, and a page added since the index was read has no id yet - both have to survive");
    }

    /**
     * Renaming a locomotive repairs EVERY configuration, not only the running one: a stale name invalidates the WHOLE
     * layout in `parseAuto`.
     */
    @Test
    public void testRenamingALocomotiveRepairsEveryConfiguration() throws IOException
    {
        store.configurationFiles().createConfiguration("Running", null);
        store.configurationFiles().createConfiguration("Put away", null);
        store.setActiveConfiguration("Running");

        place(store.getConfiguration("Running"), "1:4,4", "Old Name");
        place(store.getConfiguration("Put away"), "1:9,2", "Old Name");

        store.repairs().locomotiveRenamed("Old Name", "New Name");

        for (String which : new String[]{"Running", "Put away"})
        {
            org.json.JSONObject point = store.getConfiguration(which).getJSONObject("points")
                .getJSONObject("Running".equals(which) ? "1:4,4" : "1:9,2");

            assertEquals(point.getJSONObject("loc").getString("name"), "New Name",
                which + ": the placement still names the old locomotive. parseAuto refuses a name it "
                + "cannot find and invalidates the WHOLE configuration, so this stops the railway "
                + "working the next time this configuration is chosen (UR-9)");

            assertEquals(point.getString("home"), "New Name",
                which + ": the home assignment still names the old locomotive");

            assertEquals(point.getJSONArray("excludedLocs").getString(0), "New Name",
                which + ": the exclusion still names the old locomotive, so the station it was kept "
                + "out of now accepts it under its new name");
        }
    }

    /**
     * And deleting one takes it out of every configuration rather than leaving a name nothing resolves.
     */
    @Test
    public void testDeletingALocomotiveClearsItFromEveryConfiguration() throws IOException
    {
        store.configurationFiles().createConfiguration("Running", null);
        store.configurationFiles().createConfiguration("Put away", null);
        store.setActiveConfiguration("Running");

        place(store.getConfiguration("Running"), "1:4,4", "Gone");
        place(store.getConfiguration("Put away"), "1:9,2", "Gone");

        store.repairs().locomotiveDeleted("Gone");

        for (String which : new String[]{"Running", "Put away"})
        {
            org.json.JSONObject point = store.getConfiguration(which).getJSONObject("points")
                .getJSONObject("Running".equals(which) ? "1:4,4" : "1:9,2");

            assertFalse(point.has("loc"),
                which + ": a deleted locomotive is still placed. The name resolves to nothing, and "
                + "parseAuto answers that by invalidating the whole configuration (UR-9)");

            assertFalse(point.has("home"), which + ": the home assignment still names it");

            assertEquals(point.getJSONArray("excludedLocs").length(), 0,
                which + ": the exclusion still names it");
        }
    }

    /**
     * And a locomotive that shares nothing but a prefix is left alone.
     */
    @Test
    public void testRepairingOneLocomotiveDoesNotTouchAnother() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        place(store.getConfiguration("Only"), "1:4,4", "BR 01");
        place(store.getConfiguration("Only"), "1:5,4", "BR 011");

        store.repairs().locomotiveRenamed("BR 01", "Renamed");

        assertEquals(store.getConfiguration("Only").getJSONObject("points")
            .getJSONObject("1:5,4").getJSONObject("loc").getString("name"), "BR 011",
            "a locomotive whose name merely begins with the renamed one was renamed too");
    }

    /**
     * A placement, a home and an exclusion on one square, as the builder writes them.
     */
    private void place(org.json.JSONObject configuration, String key, String loc)
    {
        if (!configuration.has("points")) configuration.put("points", new org.json.JSONObject());

        configuration.getJSONObject("points").put(key, new org.json.JSONObject()
            .put("loc", new org.json.JSONObject().put("name", loc))
            .put("home", loc)
            .put("excludedLocs", new org.json.JSONArray().put(loc)));
    }

    /**
     * Importing a bundle from a layout numbered differently puts each setting on the page it names (the import
     * translates page ids by page name); a rename is still not a conflict.
     */
    @Test
    public void testImportingABundleFromARenumberedLayoutLandsOnTheRightPages() throws IOException
    {
        java.util.Map<String, String> theirs = pageIds("Yard", "2");

        AutonomyCompanionStore exporter =
            new AutonomyCompanionStore(java.nio.file.Files.createTempDirectory("tc-export").toFile());

        exporter.pages().setPageIds(theirs);
        exporter.configurationFiles().createConfiguration("Theirs", null);
        exporter.setPointName(new TileKey("Yard", 3, 3), "Their siding");

        org.json.JSONObject bundle = exporter.bundles().exportBundle("Theirs");

        assertNotNull(bundle, "nothing was exported, so nothing below tests anything");

        // Here, id 2 is a different page - and the page THEY called Yard is my id 3.  That is a
        // renumber: adopting their keys would put their siding on my "Main".
        java.util.Map<String, String> mine = pageIds("Main", "2", "Yard", "3");

        store.pages().setPageIds(mine);
        store.setPointName(new TileKey("Main", 1, 1), "Mine");

        store.bundles().importBundle("Imported", bundle);

        // WHERE THINGS LANDED, not whether a conflict was reported: their id 2 must not overwrite my record of id 2,
        // which would read my own Main back as Yard.
        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine",
            "importing from a layout that calls id 2 Yard moved MY Main's settings: my id 2 was re-read"
            + " through their name for it (TDR-A1, UR-10)");

        assertEquals(store.getPointName(new TileKey("Yard", 3, 3)), "Their siding",
            "their Yard's siding did not land on my Yard, which carries a different id here (TDR-A1)");
    }

    /**
     * An import that fails leaves nothing behind, the configuration included, which would refer to points the rollback
     * has taken away.
     */
    @Test
    public void testAFailedImportLeavesNoConfigurationBehind() throws IOException
    {
        store.setPointName(new TileKey("Main", 1, 1), "Mine");
        store.configurationFiles().createConfiguration("Kept", null);

        org.json.JSONObject bundle = new org.json.JSONObject();

        bundle.put(AutonomyCompanionStore.EXPORT_CONFIGURATION,
            new org.json.JSONObject().put("name", "Theirs"));

        // A point name that is a NUMBER.  readShared's accessors are type-strict and throw on it -
        // which is the case the rollback exists for.
        bundle.put(AutonomyCompanionStore.EXPORT_SHARED, new org.json.JSONObject()
            .put("pointNames", new org.json.JSONObject().put("1:7,7", 5)));

        try
        {
            store.bundles().importBundle("Broken", bundle);
        }
        catch (RuntimeException expected)
        {
            // the panel reports this as "import unreadable"
        }

        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine",
            "the shared half was not put back, which is what the rollback is for");

        assertFalse(store.getConfigurationNames().contains("Broken"),
            "the failed import left its configuration behind. Its placements, homes and exclusions "
            + "refer to points the rollback has just taken away, and it is offered in the list like "
            + "any other (UR-10)");
    }

    /**
     * An import that fails anywhere, here at the shared half's page record after the configuration went in, leaves the
     * setup as it was: a new name is not left behind, and a configuration it would replace keeps what it held.
     *
     * MUTATION: in `SetupBundles.importBundle`, return `mergeBundle` without the rollback and the
     * configuration is left half imported.
     */
    @Test
    public void testAnImportThatFailsAnywhereLeavesTheConfigurationsAsTheyWere() throws IOException
    {
        store.setPointName(new TileKey("Main", 1, 1), "Mine");
        store.configurationFiles().createConfiguration("Kept", null);
        store.configurationFiles().createConfiguration("Theirs", null);

        for (String name : new String[] {"Theirs", "Broken"})
        {
            org.json.JSONObject before = store.snapshotSetup();
            org.json.JSONObject bundle = new org.json.JSONObject();
            bundle.put(AutonomyCompanionStore.EXPORT_CONFIGURATION,
                new org.json.JSONObject().put("name", "Incoming").put("note", "the file's"));
            bundle.put(AutonomyCompanionStore.EXPORT_SHARED, new org.json.JSONObject()
            {
                @Override
                public org.json.JSONObject optJSONObject(String key)
                {
                    throw new IllegalStateException("a failure forced inside the import");
                }
            });

            try
            {
                store.bundles().importBundle(name, bundle);
                fail("the forced failure did not happen, so nothing below tests anything");
            }
            catch (IllegalStateException expected)
            {
                // the panel reports this as "import unreadable"
            }

            assertTrue(before.similar(store.snapshotSetup()), "the failed import as " + name + " changed the setup: "
                + before + " became " + store.snapshotSetup());
        }
    }

    /**
     * A station that was never named goes when its tile does: `stations` is pruned by square, else redrawing a sensor
     * there makes it a station again and `checkNames` raises UNNAMED_STATION about a square the user cannot see.
     */
    @Test
    public void testAnUnnamedStationGoesWhenItsTileDoes()
    {
        TileKey unnamed = new TileKey("1 - Main", 3, 3);
        TileKey named = new TileKey("1 - Main", 4, 3);

        // A station with no name whose tile IS still there: without it this test pins only one direction, and a rule
        // that deleted every unnamed station would strip a designation off live track and stay green.
        TileKey unnamedButPresent = new TileKey("1 - Main", 5, 3);

        store.setStation(unnamed, true);

        store.setStation(unnamedButPresent, true);

        store.setStation(named, true);
        store.setPointName(named, "Still here");

        AutonomyCompanionStore.Reconciliation report = store.reconcile(
            new java.util.LinkedHashSet<>(java.util.Arrays.asList(named, unnamedButPresent)));

        assertFalse(store.isStation(unnamed),
            "an unnamed station outlived its tile. It sits in setup.json for good, so a sensor drawn "
            + "at those coordinates later is silently a station - and checkNames raises a blocking "
            + "UNNAMED_STATION finding about a square nobody can see (UR-12)");

        assertTrue(store.isStation(named), "the station whose tile is still there was dropped");

        assertTrue(store.isStation(unnamedButPresent),
            "a station whose tile is STILL THERE was dropped because it has no name. The rule is "
            + "about squares the track no longer has, and an unnamed station is an ordinary thing - "
            + "setStation asks for no name. Deleting it strips a designation off live track, and "
            + "silently: nothing tells the operator the square stopped being a station (CR-C3)");

        assertFalse(report.getDroppedTileProperties().isEmpty(),
            "the square was dropped without saying so. A diagram edit that quietly costs a station "
            + "should be visible rather than discovered later - which is the rule the links next to "
            + "it already follow");
    }

    /**
     * A protecting signal's square goes when the SIGNAL's tile does, not only the station's, else any accessory tile
     * later drawn there would be a guard nobody paired; the guard itself is kept by its address (FR-326).
     *
     * MUTATION: have `reconcile` leave a deleted guard's square on it, or drop the guard, and this fails.
     */
    @Test
    public void testAGuardsSquareGoesWhenTheSignalsTileDoesAndItsAddressStays()
    {
        support.Narrowed.setSignalLookup(store,
            square -> new AutonomyCompanionStore.GuardSignal(square.getX() * 10, null, square));

        TileKey station = new TileKey("1 - Main", 6, 6);
        TileKey stays = new TileKey("1 - Main", 7, 6);
        TileKey deleted = new TileKey("1 - Main", 8, 6);

        store.setStation(station, true);
        store.setPointName(station, "Guarded");
        store.setProtectingSignals(station, java.util.Arrays.asList(stays, deleted));

        store.reconcile(new java.util.LinkedHashSet<>(java.util.Arrays.asList(station, stays)));

        assertEquals(store.getProtectingSignals(station), java.util.Arrays.asList(stays),
            "the pairing with the deleted signal survived. Draw anything with an address at those "
            + "coordinates later and autonomy throws an accessory nobody paired (UR-13)");
        assertEquals(support.Narrowed.getGuards(store, station, false).size(), 2, "the guard whose square went was dropped, not kept by address");
        assertEquals(support.Narrowed.getGuards(store, station, false).get(1).address, 80, "the guard kept lost its address");
        assertNull(support.Narrowed.getGuards(store, station, false).get(1).square, "the guard kept still names the deleted square");
    }

    /**
     * An entry guard's square goes when its signal's tile does, and the guard is kept by address, as a protecting
     * one is (FR-096, FR-326).
     *
     * MUTATION: have `reconcile` clear the exit guards' squares only, and this fails.
     */
    @Test
    public void testAnEntryGuardsSquareGoesWhenTheSignalsTileDoesAndItsAddressStays()
    {
        support.Narrowed.setSignalLookup(store,
            square -> new AutonomyCompanionStore.GuardSignal(square.getX() * 10, null, square));

        TileKey station = new TileKey("1 - Main", 6, 10);
        TileKey stays = new TileKey("1 - Main", 7, 10);
        TileKey deleted = new TileKey("1 - Main", 8, 10);

        store.setStation(station, true);
        store.setPointName(station, "Entry guarded");
        store.setEntrySignals(station, java.util.Arrays.asList(stays, deleted));

        store.reconcile(new java.util.LinkedHashSet<>(java.util.Arrays.asList(station, stays)));

        assertEquals(store.getEntrySignals(station), java.util.Arrays.asList(stays),
            "the entry-guard pairing with the deleted signal survived - autonomy would throw an accessory nobody paired");
        assertEquals(support.Narrowed.getGuards(store, station, true).size(), 2, "the entry guard whose square went was not kept by address");
    }

    /**
     * And a station whose only signal went, known by its square alone (no address), stops being paired at all: with
     * neither square nor address there is nothing to throw (FR-326).  Reported, as before FR-326.
     *
     * MUTATION: drop `reconcile`'s report of a guard known by its square alone.
     */
    @Test
    public void testAStationWhoseOnlySignalWentIsNoLongerPaired()
    {
        TileKey station = new TileKey("1 - Main", 6, 8);
        TileKey deleted = new TileKey("1 - Main", 7, 8);

        store.setStation(station, true);
        store.setPointName(station, "Was guarded");
        store.setProtectingSignals(station, java.util.Arrays.asList(deleted));
        store.setEntrySignals(station, java.util.Arrays.asList(new TileKey("1 - Main", 5, 8)));

        java.util.List<String> dropped = store.reconcile(new java.util.LinkedHashSet<>(java.util.Arrays.asList(station)))
            .getDroppedTileProperties();

        assertTrue(store.getProtectingSignals(station).isEmpty(),
            "the station is still recorded as protected by a signal that no longer exists");
        assertEquals(dropped, java.util.Arrays.asList("entry guard signal at 1 - Main:5,8", "protecting signal at " + deleted),
            "a guard known by its square alone went with it unreported, as it was reported before FR-326");
    }

    /**
     * A load that fails on the CONTENT leaves the setup exactly as it was, like one that fails on the file:
     * `readShared` runs after `clear()` and can throw with the store already empty.
     */
    @Test
    public void testALoadThatFailsOnATypeLeavesTheSetupAlone() throws IOException
    {
        store.setPointName(new TileKey("1 - Main", 2, 2), "Still here");
        store.setStation(new TileKey("1 - Main", 2, 2), true);
        store.configurationFiles().createConfiguration("Mine", null);
        store.save();

        // A point name that is a NUMBER, which the strict accessors refuse - written straight into the
        // file, as a hand edit would leave it.
        java.io.File file = new java.io.File(new java.io.File(layout, "config/autonomy"), "setup.json");

        org.json.JSONObject root = new org.json.JSONObject(new String(
            java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8));

        root.getJSONObject("pointNames").put("1:9,9", 7);

        java.nio.file.Files.write(file.toPath(),
            root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));

        AutonomyCompanionStore reopened = new AutonomyCompanionStore(layout);

        reopened.setPointName(new TileKey("1 - Main", 5, 5), "What was there before");

        try
        {
            reopened.load();
        }
        catch (RuntimeException | IOException expected)
        {
            // the caller reports this as "the setup could not be read"
        }

        assertEquals(reopened.getPointName(new TileKey("1 - Main", 5, 5)), "What was there before",
            "a load that failed on the CONTENT emptied the store, which is what the same method's "
            + "comment promises it no longer does. The caller is left with a live blank store, one "
            + "press of Save away from writing that over setup.json (UR-14)");
    }

    /**
     * A failed import that was REPLACING a configuration puts the old one back, as load() does with snapshotSetup.
     */
    @Test
    public void testAFailedImportPutsBackTheConfigurationItWasReplacing() throws IOException
    {
        store.setPointName(new TileKey("Main", 1, 1), "Mine");
        store.configurationFiles().createConfiguration("Ours", null);

        store.getConfiguration("Ours").put("points", new org.json.JSONObject()
            .put("1:4,4", new org.json.JSONObject().put("home", "BR 218")));

        org.json.JSONObject bundle = new org.json.JSONObject();

        bundle.put(AutonomyCompanionStore.EXPORT_CONFIGURATION,
            new org.json.JSONObject().put("name", "Theirs"));

        // A point name that is a NUMBER, which readShared's strict accessors refuse
        bundle.put(AutonomyCompanionStore.EXPORT_SHARED, new org.json.JSONObject()
            .put("pointNames", new org.json.JSONObject().put("1:7,7", 5)));

        try
        {
            store.bundles().importBundle("Ours", bundle);
        }
        catch (RuntimeException expected)
        {
            // the panel reports this as "import unreadable"
        }

        assertTrue(store.getConfigurationNames().contains("Ours"),
            "the configuration the import was replacing is gone. Importing over a name consents to "
            + "being replaced by a GOOD file, not to losing the configuration to a bad one (UR-10)");

        assertEquals(store.getConfiguration("Ours").getJSONObject("points")
            .getJSONObject("1:4,4").optString("home", null), "BR 218",
            "the name survived but the configuration behind it is the imported one, so the user's own "
            + "placements, homes and exclusions are gone");

        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine",
            "the shared half was not put back, which is what the rollback is for");
    }

    /**
     * A locomotive renamed while an editor is open is repaired in the snapshot Cancel would put back, rather than
     * refused.
     */
    @Test
    public void testARenameReachesTheSnapshotACancelPutsBack() throws IOException
    {
        store.configurationFiles().createConfiguration("Running", null);
        store.setActiveConfiguration("Running");

        place(store.getConfiguration("Running"), "1:4,4", "Old Name");

        // What the editor takes when it opens
        org.json.JSONObject asOpened = store.snapshotSetup();

        store.repairs().locomotiveRenamed("Old Name", "New Name");

        SetupRepairs.repairLocomotiveInSetup(asOpened, "Old Name", "New Name");

        // What Cancel does
        store.restoreSetup(asOpened);

        org.json.JSONObject point = store.getConfiguration("Running")
            .getJSONObject("points").getJSONObject("1:4,4");

        assertEquals(point.getJSONObject("loc").getString("name"), "New Name",
            "cancelling the editor put the old locomotive name back. It is not in the database any "
            + "more, and parseAuto answers a name it cannot find by invalidating the whole layout - so "
            + "the rename armed that, to go off whenever somebody cancelled");

        assertEquals(point.getString("home"), "New Name",
            "the home assignment in the restored snapshot still names the old locomotive");

        assertEquals(point.getJSONArray("excludedLocs").getString(0), "New Name",
            "the exclusion in the restored snapshot still names the old locomotive");
    }

    /**
     * And a deletion clears it from the snapshot rather than leaving a name nothing resolves.
     */
    @Test
    public void testADeletionReachesTheSnapshotToo() throws IOException
    {
        store.configurationFiles().createConfiguration("Running", null);
        store.setActiveConfiguration("Running");

        place(store.getConfiguration("Running"), "1:4,4", "Gone");

        org.json.JSONObject asOpened = store.snapshotSetup();

        store.repairs().locomotiveDeleted("Gone");

        SetupRepairs.repairLocomotiveInSetup(asOpened, "Gone", null);

        store.restoreSetup(asOpened);

        org.json.JSONObject point = store.getConfiguration("Running")
            .getJSONObject("points").getJSONObject("1:4,4");

        assertFalse(point.has("loc"),
            "cancelling put back a placement for a locomotive that has been deleted");

        assertFalse(point.has("home"), "cancelling put back a home for a deleted locomotive");

        assertEquals(point.getJSONArray("excludedLocs").length(), 0,
            "cancelling put back an exclusion naming a deleted locomotive");
    }

    /**
     * A rename reaches a PAGE snapshot too, what the editor's undo stack holds: Ctrl+Z restores one and SAVES.
     */
    @Test
    public void testARenameReachesAPageSnapshotTheUndoStackHolds() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        place(store.getConfiguration("Only"), "1:4,4", "Old Name");

        // What the editor pushes onto its undo stack for every edit
        java.util.Map<String, Object> pushed = store.snapshotPage("1");

        store.repairs().locomotiveRenamed("Old Name", "New Name");

        SetupRepairs.repairLocomotiveInPageSnapshot(pushed, "Old Name", "New Name");

        // What Ctrl+Z does
        store.restorePage("1", pushed);

        org.json.JSONObject point = store.getConfiguration("Only")
            .getJSONObject("points").getJSONObject("1:4,4");

        assertEquals(point.getJSONObject("loc").getString("name"), "New Name",
            "undoing an edit put the old locomotive name back, and restoring a page SAVES - so this "
            + "is on disk, and a configuration naming a locomotive that is not in the database "
            + "invalidates the whole layout");

        assertEquals(point.getString("home"), "New Name",
            "the home assignment in the restored page still names the old locomotive");

        assertEquals(point.getJSONArray("excludedLocs").getString(0), "New Name",
            "the exclusion in the restored page still names the old locomotive");
    }

    /**
     * Undo re-opens a link whose two halves are on different pages: `disabledLinks` is paired across pages like
     * `PairMapKept`.  Both directions are asserted, because a fix that simply cleared the set would pass the first.
     *
     * MUTATION: constructing `disabledLinks` as an unpaired `SquareSetKept` fails this.
     */
    @Test
    public void testUndoReopensALinkWhoseHalvesAreOnDifferentPages() throws IOException
    {
        TileKey here = new TileKey("1", 10, 9);
        TileKey there = new TileKey("5", 15, 5);

        store.pairPortals(here, there);

        // AND A SECOND LINK, ON PAGES THIS RESTORE IS NOT ABOUT.
        //
        // Without it the test passes against a putPairedMembersBack that simply empties the set, because the snapshot
        // of page 1 was empty: a member that must SURVIVE is the only thing that tells "put back nothing" from "put
        // back what was there".
        TileKey farA = new TileKey("3", 2, 2);
        TileKey farB = new TileKey("4", 7, 7);

        store.pairPortals(farA, farB);
        store.setPortalDisabled(farA, true);

        assertFalse(store.isPortalDisabled(here), "precondition: the link starts open");

        assertTrue(store.isPortalDisabled(farA), "precondition: the unrelated link starts shut");

        // What the editor pushes before the gesture.
        java.util.Map<String, Object> pushed = store.snapshotPage("1");

        store.setPortalDisabled(here, true);

        assertTrue(store.isPortalDisabled(here) && store.isPortalDisabled(there),
            "precondition: shutting a link shuts both ends of it");

        // Ctrl+Z.
        store.restorePage("1", pushed);

        assertFalse(store.isPortalDisabled(here),
            "undo did not re-open the link.  The snapshot of page 1 was taken before the link was "
            + "shut and captured nothing, because the set kind only ever looked at members ON the "
            + "page - so the undo dropped the near half and left the far one, and "
            + "isPortalDisabled answers through the partner (SVN-B8)");

        assertFalse(store.isPortalDisabled(there),
            "the far half is still in disabledLinks on its own, so disabledLinks reaches disk with "
            + "one end of a pair in it - the shape TileGraph.portalClosed says has no migration");

        assertTrue(store.isPortalDisabled(farA) && store.isPortalDisabled(farB),
            "restoring page 1 re-opened a link on pages 3 and 4, which that snapshot says nothing "
            + "about.  A restore that empties the set instead of replacing this page’s part of it "
            + "passes every other assertion here, because the snapshot was empty - this is the one "
            + "that tells the two apart (VD9-B5)");
    }

    /**
     * A rename reaches a setup that nothing has open (OB-062): a locomotive rename has to reach the database, the setup
     * in memory and the setup on disk, even with no session built.
     */
    @Test
    public void testARenameReachesASetupNothingHasOpen() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        place(store.getConfiguration("Only"), "1:4,4", "Old Name");

        store.save();

        assertTrue(SetupRepairs.repairLocomotiveOnDisk(layout, "Old Name", "New Name", null),
            "the setup on disk was not found, so nothing below tests anything");

        AutonomyCompanionStore reloaded = reloadedStore();

        org.json.JSONObject point = reloaded.getConfiguration("Only")
            .getJSONObject("points").getJSONObject("1:4,4");

        assertEquals(point.getJSONObject("loc").getString("name"), "New Name",
            "the placement still names the old locomotive. Choosing this configuration invalidates "
            + "the whole layout, and nothing about the message says a rename caused it");

        assertEquals(point.getString("home"), "New Name",
            "the home assignment still names the old locomotive");

        assertEquals(point.getJSONArray("excludedLocs").getString(0), "New Name",
            "the exclusion still names the old locomotive");
    }

    /**
     * A repair of a setup nothing has open that cannot write a configuration names the ones it left as they were on
     * disk: those from the first write that failed on, or every one when a read failed.
     *
     * MUTATION: in `repairOnDisk`, name `getUnwritten()` alone, or leave `unwritten.remove` out of `save`, and this
     * fails.
     */
    @Test
    public void testARepairThatCannotWriteNamesTheConfigurationsItLeft() throws Exception
    {
        for (String name : new String[] {"Day", "Night"})
        {
            store.configurationFiles().createConfiguration(name, null);
            place(store.getConfiguration(name), "1:4,4", "Old Name");
        }

        store.setActiveConfiguration("Day");
        store.save();

        File night = new File(layout, "config/autonomy/configuration-Night.json");
        byte[] before = Files.readAllBytes(night.toPath());
        java.util.List<String> left = null;

        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(night, "r"))
        {
            SetupRepairs.repairLocomotiveOnDisk(layout, "Old Name", "New Name", null);
        }
        catch (AutonomyCompanionStore.NotWritten e)
        {
            left = e.configurations;
        }

        assertEquals(left, java.util.Arrays.asList("Night"), "a write held at Night did not name Night alone");
        assertEquals(Files.readAllBytes(night.toPath()), before, "the held configuration was written");

        left = null;

        try (java.io.RandomAccessFile held = new java.io.RandomAccessFile(night, "rw");
            java.nio.channels.FileLock lock = held.getChannel().lock())
        {
            SetupRepairs.repairLocomotiveOnDisk(layout, "Old Name", "New Name", null);
        }
        catch (AutonomyCompanionStore.NotWritten e)
        {
            left = e.configurations;
        }

        assertEquals(left, java.util.Arrays.asList("Day", "Night"), "a read that failed did not name every"
            + " configuration");
    }

    /**
     * And a delete reaches it the same way.
     */
    @Test
    public void testADeleteReachesASetupNothingHasOpen() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        place(store.getConfiguration("Only"), "1:4,4", "Going");

        store.save();

        assertTrue(SetupRepairs.repairLocomotiveOnDisk(layout, "Going", null, null),
            "the setup on disk was not found, so nothing below tests anything");

        AutonomyCompanionStore reloaded = reloadedStore();

        org.json.JSONObject point = reloaded.getConfiguration("Only")
            .getJSONObject("points").getJSONObject("1:4,4");

        assertFalse(point.has("loc") && point.getJSONObject("loc").has("name")
            && "Going".equals(point.getJSONObject("loc").getString("name")),
            "a deleted locomotive is still placed here");
    }

    /**
     * A layout that has never had a setup does not acquire one: the file repair must not create autonomy out of
     * nothing.
     */
    @Test
    public void testRepairingALayoutWithNoSetupCreatesNothing() throws IOException
    {
        File bare = Files.createTempDirectory("tc-no-setup").toFile();
        assertTrue(new File(bare, "config/gleisbilder").mkdirs(), "the layout's pages folder was not made");

        try
        {
            assertFalse(SetupRepairs.repairLocomotiveOnDisk(bare, "Old Name", "New Name", null),
                "a layout with no setup reported that it had repaired one");

            assertFalse(new File(bare, "config/autonomy").exists(),
                "renaming a locomotive created an autonomy setup on a layout that never had one");
        }
        finally
        {
            delete(bare);
        }
    }

    /**
     * Repairing on disk changes the locomotive and nothing else, the page record above all: the "pages" record is the
     * only evidence a page renumber happened, and saving an empty map would blank it.
     */
    @Test
    public void testRepairingOnDiskChangesOnlyTheLocomotive() throws IOException
    {
        store.pages().setPageIds(twoPages());

        TileKey square = new TileKey("Main", 4, 4);

        store.setPointName(square, "Platform");
        store.setStation(square, true);
        store.setTileLength(square, 11);
        store.setPageExcluded("Yard", true);

        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");
        place(store.getConfiguration("Only"), "1:4,4", "Old Name");

        store.save();

        String before = new String(Files.readAllBytes(new File(layout, "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8);

        assertTrue(before.contains("\"Main\""),
            "the fixture never recorded its page names, so nothing below tests anything: " + before);

        assertTrue(SetupRepairs.repairLocomotiveOnDisk(layout, "Old Name", "New Name", null));

        AutonomyCompanionStore reloaded = reloadedUnder(twoPages());

        assertEquals(reloaded.getPointName(square), "Platform",
            "repairing a locomotive lost the point names");
        assertTrue(reloaded.isStation(square), "repairing a locomotive lost the stations");
        assertEquals(reloaded.getTileLength(square), 11, "repairing a locomotive lost the lengths");
        assertTrue(reloaded.getExcludedPages().contains("Yard"),
            "repairing a locomotive lost the excluded pages");

        String after = new String(Files.readAllBytes(new File(layout, "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8);

        assertTrue(after.contains("\"Main\"") && after.contains("\"Yard\""),
            "the page record was blanked by a LOCOMOTIVE rename. It is the only evidence a renumber "
            + "ever happened - readShared tells a rename from a renumber by it, and pageOf resolves "
            + "every stored id through it - so the detection is now disarmed for this whole setup: "
            + after);
    }

    /**
     * One of everything on two pages, saved: Main 4,4 a named station with a length, a direction, a protecting signal at
     * 5,4, a caption at 4,5 and a block on Yard 1,1, a doorway at 6,6 paired with Yard 2,2, Yard excluded, and a
     * placement in the active configuration.  Answers Yard 1,1, the station Main 4,4 blocks on.
     */
    private TileKey oneOfEverythingOnTwoPagesSaved() throws IOException
    {
        store.pages().setPageIds(twoPages());

        TileKey moving = new TileKey("Main", 4, 4);
        TileKey signal = new TileKey("Main", 5, 4);
        TileKey plaque = new TileKey("Main", 4, 5);
        TileKey doorway = new TileKey("Main", 6, 6);
        TileKey elsewhere = new TileKey("Yard", 1, 1);
        TileKey farDoor = new TileKey("Yard", 2, 2);

        store.setPointName(moving, "Platform One");
        store.setStation(moving, true);
        store.setTileLength(moving, 14);
        store.setTileDirection(moving, new RouteId(0, 0), Direction.TOWARD_B);
        store.setProtectingSignals(moving, java.util.Arrays.asList(signal));
        store.setCaption(plaque, moving);
        store.setBlockingPoints(moving, java.util.Arrays.asList(elsewhere));
        store.pairPortals(doorway, farDoor);

        store.setPointName(elsewhere, "Yard Throat");
        store.setStation(elsewhere, true);
        store.setTileLength(elsewhere, 3);

        store.setPageExcluded("Yard", true);
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");
        place(store.getConfiguration("Only"), "Main:4,4", "BR 232");
        store.save();

        return elsewhere;
    }

    /**
     * Two pages, by the numbering a file would have been written under.
     */
    private java.util.Map<String, String> twoPages()
    {
        java.util.Map<String, String> pages = new java.util.LinkedHashMap<>();

        pages.put("Main", "1");
        pages.put("Yard", "2");

        return pages;
    }

    /**
     * A page rename survives a save and a load, and takes nothing else with it.  Adam's shape for this: "as long as
     * names change in the objects, and reads/writes of the saved state restore the exact data, then we should be
     * good... a mutation, a check, a save, a load, and verification that the mutation is still there (while rest
     * staying the same)."  The fixture carries one of everything on TWO pages.
     */
    @Test
    public void testARenamedPageSurvivesASaveAndLoad() throws IOException
    {
        TileKey elsewhere = oneOfEverythingOnTwoPagesSaved();

        // the mutation
        store.renamePage("Main", "Mainline");

        TileKey renamed = new TileKey("Mainline", 4, 4);
        TileKey renamedPlaque = new TileKey("Mainline", 4, 5);
        TileKey renamedDoor = new TileKey("Mainline", 6, 6);

        // the check, in memory
        assertEverythingIsWhereItShouldBe(store, renamed, renamedPlaque, renamedDoor, elsewhere,
            "in memory, immediately after the rename");

        // the save, and the load
        java.util.Map<String, String> after = pageIds("Mainline", "1", "Yard", "2");

        store.pages().setPageIds(after);
        store.save();

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        // and the check again
        assertEverythingIsWhereItShouldBe(reloaded, renamed, renamedPlaque, renamedDoor, elsewhere,
            "after a save and a load - so the rename was right in memory and wrong on disk, which is "
            + "every page-rename defect this week");

        assertNull(reloaded.getPointName(new TileKey("Main", 4, 4)),
            "the old page name still carries the setup, so the rename left a copy behind");
    }

    /**
     * The same, through the door used when nothing has the setup open: `renamePageOnDisk` reads the file twice on
     * purpose (the first read yields ID-form keys); delete the second read and this fails.
     */
    @Test
    public void testARenamedPageSurvivesTheOnDiskDoor() throws IOException
    {
        TileKey elsewhere = oneOfEverythingOnTwoPagesSaved();

        // the mutation, by the door the window uses when no session is open
        assertTrue(SetupRepairs.renamePageOnDisk(layout, "Main", "Mainline"),
            "the setup on disk was not found, so nothing below tests anything");

        java.util.Map<String, String> after = pageIds("Mainline", "1", "Yard", "2");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertEverythingIsWhereItShouldBe(reloaded,
            new TileKey("Mainline", 4, 4), new TileKey("Mainline", 4, 5),
            new TileKey("Mainline", 6, 6), elsewhere,
            "after renaming through the on-disk door");
    }

    /**
     * Everything the fixture above put in, asserted where it should now be - and the other page
     * asserted just as hard, because "the rest staying the same" is half the rule.
     */
    private void assertEverythingIsWhereItShouldBe(AutonomyCompanionStore check, TileKey renamed,
        TileKey plaque, TileKey doorway, TileKey elsewhere, String when)
    {
        assertEquals(check.getPointName(renamed), "Platform One", "the name, " + when);
        assertTrue(check.isStation(renamed), "the station flag, " + when);
        assertEquals(check.getTileLength(renamed), 14, "the length, " + when);
        assertEquals(check.getTileDirection(renamed, new RouteId(0, 0)), Direction.TOWARD_B,
            "the direction, " + when);

        assertEquals(check.getCaptionTarget(plaque), renamed,
            "the caption points at the station it is about, " + when);

        assertEquals(check.getPortalPartner(doorway), new TileKey("Yard", 2, 2),
            "the portal's far end, " + when);

        assertFalse(check.getProtectingSignals(renamed).isEmpty(),
            "the protecting signal, " + when);

        assertFalse(check.getBlockingPoints(renamed).isEmpty(),
            "the blocking point, " + when);

        // and the page nobody touched
        assertEquals(check.getPointName(elsewhere), "Yard Throat", "the OTHER page's name, " + when);
        assertTrue(check.isStation(elsewhere), "the OTHER page's station, " + when);
        assertEquals(check.getTileLength(elsewhere), 3, "the OTHER page's length, " + when);
        assertTrue(check.getExcludedPages().contains("Yard"),
            "the OTHER page is still excluded, " + when);

        assertTrue(check.getConfiguration("Only").getJSONObject("points").has("Mainline:4,4"),
            "the configuration's placement followed the rename, " + when);
    }

    /**
     * Deleting a page through the on-disk door forgets BOTH halves of the setup: the shared half is keyed by ID and
     * configurations by NAME, so the second read in repairOnDisk is needed.
     */
    @Test
    public void testADeletedPageIsForgottenThroughTheOnDiskDoor() throws IOException
    {
        store.pages().setPageIds(twoPages());

        TileKey going = new TileKey("Yard", 1, 1);
        TileKey staying = new TileKey("Main", 4, 4);

        store.setPointName(going, "Yard Throat");
        store.setStation(going, true);
        store.setTileLength(going, 8);
        store.setTileDirection(going, new RouteId(0, 0), Direction.TOWARD_A);

        store.setPointName(staying, "Platform One");
        store.setStation(staying, true);

        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");
        place(store.getConfiguration("Only"), "Yard:1,1", "BR 232");
        place(store.getConfiguration("Only"), "Main:4,4", "MY 1106");

        store.save();

        assertTrue(SetupRepairs.deletePageOnDisk(layout, "Yard"),
            "the setup on disk was not found, so nothing below tests anything");

        // reloaded under the numbering that survives the delete
        java.util.Map<String, String> after = pageIds("Main", "1");

        AutonomyCompanionStore reloaded = reloadedUnder(after);

        assertFalse(reloaded.getConfiguration("Only").getJSONObject("points").has("Yard:1,1"),
            "the deleted page is still placed in the configuration");

        // the SHARED half - the part one read leaves behind
        String written = new String(java.nio.file.Files.readAllBytes(
            new File(layout, "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8);

        assertFalse(written.contains("Yard Throat"),
            "the deleted page's station name is still in setup.json, keyed to an id that has been "
            + "retired. The configurations were cleaned and the shared half was not, which is what "
            + "happens when the keys are still in ID form and deletePage asks isOnPage by NAME: "
            + written);

        assertTrue(written.contains("Platform One"),
            "deleting one page took the other page's setup with it: " + written);
    }

    /**
     * A locomotive rename reaches the captured timetable, and survives a save and a load (OB-069): it rides in
     * "globals", not in "points".
     */
    @Test
    public void testARenameReachesTheCapturedTimetable() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        timetable(store.getConfiguration("Only"), "Old Name", "Other Loco");

        store.save();

        // the mutation
        store.repairs().locomotiveRenamed("Old Name", "New Name");

        assertEquals(legOf(store, 0), "New Name", "in memory, the renamed leg");
        assertEquals(legOf(store, 1), "Other Loco", "in memory, the leg that was not renamed");

        // save, load, and check again
        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        assertEquals(legOf(reloaded, 0), "New Name",
            "the timetable leg still names the old locomotive after a save and a load. The loader "
            + "cannot resolve it, so that leg is dropped on every load - and the next capture writes "
            + "the loss back permanently");

        assertEquals(legOf(reloaded, 1), "Other Loco",
            "renaming one locomotive changed another's timetable leg");
    }

    /**
     * And deleting one takes its legs with it, rather than leaving the loader to drop them for ever.
     */
    @Test
    public void testADeleteRemovesThatLocomotivesTimetableLegs() throws IOException
    {
        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");

        timetable(store.getConfiguration("Only"), "Going", "Staying");

        store.save();

        store.repairs().locomotiveDeleted("Going");

        store.save();

        AutonomyCompanionStore reloaded = reloadedStore();

        org.json.JSONArray legs = reloaded.getConfiguration("Only")
            .getJSONObject("globals").getJSONArray("timetable");

        assertEquals(legs.length(), 1, "the deleted locomotive still has a timetable leg: " + legs);
        assertEquals(legs.getJSONObject(0).getString("loc"), "Staying",
            "deleting one locomotive took another's leg with it");
    }

    /**
     * Two timetable legs, one per locomotive, in the place a captured timetable actually lives.
     */
    private void timetable(org.json.JSONObject configuration, String first, String second)
    {
        org.json.JSONArray legs = new org.json.JSONArray();

        for (String loc : new String[] {first, second})
        {
            legs.put(new org.json.JSONObject()
                .put("loc", loc)
                .put("path", new org.json.JSONArray())
                .put("executionTime", 0)
                .put("secondsToNext", 0));
        }

        if (!configuration.has("globals")) configuration.put("globals", new org.json.JSONObject());

        configuration.getJSONObject("globals").put("timetable", legs);
    }

    private String legOf(AutonomyCompanionStore from, int at)
    {
        return from.getConfiguration("Only").getJSONObject("globals")
            .getJSONArray("timetable").getJSONObject(at).getString("loc");
    }

    /**
     * A page whose NAME contains a colon keeps its own setup (OB-071): `toStored` and `fromStored` split a key on the
     * LAST colon, as `parseTileKey`, `isOnPage` and `rekeyOne` do.
     */
    @Test
    public void testAPageNameContainingAColonKeepsItsOwnSetup() throws IOException
    {
        java.util.Map<String, String> pages = new java.util.LinkedHashMap<>();

        pages.put("Yard", "1");
        pages.put("Yard: Upper", "2");

        store.pages().setPageIds(pages);

        TileKey plain = new TileKey("Yard", 3, 3);
        TileKey colon = new TileKey("Yard: Upper", 3, 3);

        store.setPointName(plain, "Down Sidings");
        store.setStation(plain, true);

        store.setPointName(colon, "Upper Sidings");
        store.setStation(colon, true);
        store.setTileLength(colon, 21);

        store.configurationFiles().createConfiguration("Only", null);
        store.setActiveConfiguration("Only");
        store.save();

        AutonomyCompanionStore reloaded = new AutonomyCompanionStore(layout);

        reloaded.pages().setPageIds(pages);
        reloaded.load();

        assertEquals(reloaded.getPointName(colon), "Upper Sidings",
            "the colon in the page name was read as the end of the page, so this square was stored "
            + "under the OTHER page's id - and renaming that page, which nobody was touching, would "
            + "take this one's whole setup with it");

        assertEquals(reloaded.getTileLength(colon), 21, "the length went to the wrong page");
        assertTrue(reloaded.isStation(colon), "the station went to the wrong page");

        assertEquals(reloaded.getPointName(plain), "Down Sidings",
            "the page whose name has no colon lost its own setup");

        // and the two are genuinely distinct on disk
        String written = new String(java.nio.file.Files.readAllBytes(
            new File(layout, "config/autonomy/setup.json").toPath()), StandardCharsets.UTF_8);

        assertTrue(written.contains("\"2:3,3\""),
            "the square on \"Yard: Upper\" was not stored under that page's own id (2): " + written);
    }

    /**
     * A rename reaches every configuration's list of paused trains, and a deletion takes the train off it.
     *
     * MUTATION: leave the paused list out of the rename's repair, and this fails.
     *
     * @throws IOException from the store
     */
    @Test
    public void testARenameReachesThePausedTrains() throws IOException
    {
        store.configurationFiles().createConfiguration("Running", null);
        store.configurationFiles().createConfiguration("Other", null);
        store.setActiveConfiguration("Running");

        org.json.JSONObject other = store.getConfiguration("Other");

        if (!other.has("globals")) other.put("globals", new org.json.JSONObject());

        other.getJSONObject("globals").put(org.traincontrol.automation.Layout.PAUSED_LOCOMOTIVES,
            new org.json.JSONArray(java.util.Arrays.asList("Another", "Old Name")));

        store.repairs().locomotiveRenamed("Old Name", "New Name");

        org.json.JSONArray paused = store.getConfiguration("Other").getJSONObject("globals")
            .getJSONArray(org.traincontrol.automation.Layout.PAUSED_LOCOMOTIVES);

        java.util.List<Object> names = paused.toList();

        assertTrue(names.contains("New Name") && !names.contains("Old Name"), "a rename did not reach the paused trains of a"
            + " configuration not loaded: " + names + " - the renamed train runs there again (RSA60-C2)");

        store.repairs().locomotiveDeleted("Another");
        store.repairs().locomotiveDeleted("New Name");

        org.json.JSONObject globals = store.getConfiguration("Other").getJSONObject("globals");

        assertFalse(globals.has(org.traincontrol.automation.Layout.PAUSED_LOCOMOTIVES), "trains deleted are still listed as"
            + " paused: " + globals.opt(org.traincontrol.automation.Layout.PAUSED_LOCOMOTIVES) + " - a new train given one"
            + " of their names would start paused");
    }
}
