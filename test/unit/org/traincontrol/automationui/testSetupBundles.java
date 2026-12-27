package org.traincontrol.automationui;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import static org.testng.Assert.*;

/**
 * `SetupBundles` on its own, over two bare stores with no folder: exporting a configuration with its track decisions,
 * and importing one into this layout's pages.  Its integration claims are `core.testAnImportKeepsOnlyThisLayoutsPages`
 * and `regression.testDataSafetyRoundTrips`.
 */
public class testSetupBundles
{
    private AutonomyCompanionStore store;

    @BeforeMethod
    public void setUp()
    {
        store = new AutonomyCompanionStore(null);
        store.pages().setPageIds(ids("Main"));
        store.setPointName(new TileKey("Main", 1, 1), "Mine");
    }

    /** Page names numbered 1, 2, ... in the order given. */
    private static Map<String, String> ids(String... names)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (String name : names) out.put(name, String.valueOf(out.size() + 1));

        return out;
    }

    /** An export of configuration "Theirs" from a layout with the given pages, naming each square given. */
    private JSONObject exported(Map<String, String> pages, Object... squareThenName) throws IOException
    {
        AutonomyCompanionStore source = new AutonomyCompanionStore(null);

        source.pages().setPageIds(pages);

        for (int i = 0; i < squareThenName.length; i += 2) source.setPointName((TileKey) squareThenName[i],
            (String) squareThenName[i + 1]);

        source.configurationFiles().createConfiguration("Theirs", null);

        return source.bundles().exportBundle("Theirs");
    }

    /**
     * An export carries the configuration as a copy, with the track decisions under their stored keys; a name with no
     * configuration exports nothing.
     *
     * MUTATION: in `SetupBundles.exportBundle`, put `configuration` itself instead of its copy, and the edit to the
     * bundle reaches the store.
     */
    @Test
    public void testAnExportIsACopyWithTheTrackDecisions() throws IOException
    {
        store.configurationFiles().createConfiguration("Evening", null);

        assertNull(store.bundles().exportBundle("Nope"));

        JSONObject bundle = store.bundles().exportBundle("Evening");

        assertTrue(bundle.has("version"));
        assertEquals(bundle.getJSONObject(AutonomyCompanionStore.EXPORT_SHARED).getJSONObject("pointNames")
            .getString("1:1,1"), "Mine");

        bundle.getJSONObject(AutonomyCompanionStore.EXPORT_CONFIGURATION).put("probe", true);

        assertFalse(store.getConfiguration("Evening").has("probe"), "the bundle shares the store's configuration");
    }

    /**
     * An import fills only gaps: a square this layout already named keeps its name, a new one comes across.
     *
     * MUTATION: in `SetupBundles.mergeBundle`, drop the `mine.has(inner)` test, and "Mine" is overwritten.
     */
    @Test
    public void testAnImportFillsOnlyTheGaps() throws IOException
    {
        JSONObject bundle = exported(ids("Main"), new TileKey("Main", 1, 1), "Theirs", new TileKey("Main", 2, 2),
            "New");

        int filled = store.bundles().importBundle("Theirs", bundle);

        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine");
        assertEquals(store.getPointName(new TileKey("Main", 2, 2)), "New");
        assertEquals(filled, 1);
        assertTrue(store.getConfigurationNames().contains("Theirs"));
    }

    /**
     * Their page ids are mapped to mine by name: a square on their "Main" (id 2) lands on my "Main" (id 1), and their
     * "Yard" (id 1), which this layout lacks, is left out and reported, not put on my id 1.
     *
     * MUTATION: in `SetupBundles.squareIntoMine`, return `stored` as it is, and their Yard square lands on my Main.
     */
    @Test
    public void testTheirPagesAreMappedToMineByName() throws IOException
    {
        JSONObject bundle = exported(ids("Yard", "Main"), new TileKey("Main", 4, 4), "Theirs On Main",
            new TileKey("Yard", 3, 3), "On Yard");

        store.bundles().importBundle("Theirs", bundle);

        assertEquals(store.getPointName(new TileKey("Main", 4, 4)), "Theirs On Main");
        assertNull(store.getPointName(new TileKey("Main", 3, 3)), "their Yard square landed on my Main");
        assertEquals(store.bundles().getPagesLeftOutOfLastImport(), Collections.singletonList("Yard"));
    }

    /**
     * The pages left out are those of the LAST import, and the list handed out cannot change the store's.
     *
     * MUTATION: in `SetupBundles.mergeBundle`, drop `pagesLeftOutOfLastImport.clear()`, and "Yard" is still reported.
     */
    @Test
    public void testALaterImportForgetsThePagesTheLastOneLeftOut() throws IOException
    {
        store.bundles().importBundle("Theirs", exported(ids("Yard", "Main"), new TileKey("Yard", 3, 3),
            "On Yard"));

        assertThrows(UnsupportedOperationException.class, () -> store.bundles().getPagesLeftOutOfLastImport().clear());

        store.bundles().importBundle("Again", exported(ids("Main"), new TileKey("Main", 5, 5), "Fifth"));

        assertEquals(store.bundles().getPagesLeftOutOfLastImport(), Collections.emptyList());
    }

    /**
     * An import that fails puts the setup back as it was, the renumber warning included, which the snapshot does not
     * hold.
     *
     * MUTATION: in `SetupBundles.importBundle`, drop the `putAll` that puts `pageIdConflicts` back, and the warning
     * is lost.
     */
    @Test
    public void testAFailedImportPutsTheSetupAndTheRenumberWarningBack() throws IOException
    {
        store.pageIdConflicts.put("Yard", "Main Line");

        JSONObject bundle = new JSONObject();

        bundle.put(AutonomyCompanionStore.EXPORT_CONFIGURATION, new JSONObject().put("name", "Broken"));
        // A point name that is a number: readShared throws on it
        bundle.put(AutonomyCompanionStore.EXPORT_SHARED, new JSONObject().put("pointNames",
            new JSONObject().put("1:7,7", 5)));

        assertThrows(RuntimeException.class, () -> store.bundles().importBundle("Broken", bundle));

        assertFalse(store.getConfigurationNames().contains("Broken"));
        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine");
        assertEquals(store.pageIdConflicts, Collections.singletonMap("Yard", "Main Line"));
    }

    /**
     * The bare older form, a configuration with no shared half, comes in as a configuration and fills nothing.
     *
     * MUTATION: in `SetupBundles.mergeBundle`, drop the bare form's `return 0`, and the import throws.
     */
    @Test
    public void testTheBareOlderFormIsAConfigurationOnly() throws IOException
    {
        assertEquals(store.bundles().importBundle("Old", new JSONObject().put("name", "Old")), 0);

        assertTrue(store.getConfigurationNames().contains("Old"));
        assertEquals(store.getPointName(new TileKey("Main", 1, 1)), "Mine");
    }
}
