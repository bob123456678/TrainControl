package org.traincontrol.automationui;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

/**
 * `PageIndex` on its own, over a bare store with no folder: page ids, keys as stored, and what is held for an absent
 * page.  Its integration claims are `regression.testPageIdsAreDurable` and
 * `core.testAnImportKeepsOnlyThisLayoutsPages`.
 */
public class testPageIndex
{
    private AutonomyCompanionStore store;

    private PageIndex pages;

    @BeforeMethod
    public void freshStore()
    {
        store = new AutonomyCompanionStore(null);
        pages = store.pages();
    }

    private static Map<String, String> ids(String... nameThenId)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (int i = 0; i < nameThenId.length; i += 2) out.put(nameThenId[i], nameThenId[i + 1]);

        return out;
    }

    /**
     * A key goes to disk under its page's id and comes back under its name; a page the index does not know passes
     * as it is, and a page name holding a colon splits on the LAST one (OB-071).
     *
     * MUTATION: in `PageIndex.toStored`, split on `key.indexOf(':')`, and the colon page is not translated.
     */
    @Test
    public void testAKeyIsStoredByIdAndReadBackByName()
    {
        pages.setPageIds(ids("Main", "1", "Yard: Upper", "5"));

        assertEquals(pages.toStored("Main:2,3"), "1:2,3");
        assertEquals(pages.toStored("Yard: Upper:1,2"), "5:1,2");
        assertEquals(pages.toStored("Other:1,1"), "Other:1,1", "a page added since the index was read keeps its name");
        assertEquals(pages.fromStored("1:2,3"), "Main:2,3");
        assertEquals(pages.fromStored("5:1,2"), "Yard: Upper:1,2");
    }

    /**
     * No new page may reuse a retired id (OB-067): the highest id counts the ids the file recorded as well as the live
     * ones, and a page id that is not a number is passed over.
     *
     * MUTATION: in `PageIndex.highestPageIdSeen`, walk only `owner.pageIdToName.keySet()`, and the retired 7 is missed.
     */
    @Test
    public void testTheHighestIdCountsRetiredPages()
    {
        pages.setPageIds(ids("A", "3", "B", "x"));
        store.pageNamesWhenWritten.put("7", "Gone");

        assertEquals(pages.highestPageIdSeen(), 7);
        assertFalse(pages.isPageNumberingSuspect());

        store.pageIdConflicts.put("Yard", "Main Line");

        assertTrue(pages.isPageNumberingSuspect(), "a renumber is outstanding");
        assertThrows(UnsupportedOperationException.class, () -> pages.getPageIdConflicts().clear());
    }

    /**
     * A page renamed outside TrainControl keeps its id, so it is loaded under its new name (MT-135); a page that is
     * really gone is named as the file knew it.
     *
     * MUTATION: in `PageIndex.pagesNotLoaded`, delete `if (nowCalled != null && loaded.contains(nowCalled)) continue;`.
     */
    @Test
    public void testARenamedPageIsNotMissing()
    {
        store.pageNamesWhenWritten.put("1", "Old");
        store.pageNamesWhenWritten.put("2", "Away");
        pages.setPageIds(ids("New", "1"));

        assertEquals(pages.pagesNotLoaded(Collections.singletonList("New")), Collections.singletonList("Away"));
        assertTrue(pages.pagesNotLoaded(null).isEmpty());
    }

    /**
     * Forgetting a page drops what is held for it by id, keeps what another page holds, and forgets its name; a page
     * merely CALLED "5" is not page id 5 (OB-092).
     *
     * MUTATION: in `PageIndex.forgetHeldPages`, add `was.getValue()` (the name) to `parts`, and nothing is dropped.
     */
    @Test
    public void testForgettingAPageDropsOnlyWhatItHeld()
    {
        store.pageNamesWhenWritten.put("5", "Ghost");
        store.pageNamesWhenWritten.put("6", "Stay");
        store.heldForAbsentPages.put("pointNames", new JSONObject().put("5:1,1", "a").put("6:1,1", "b"));
        store.heldForAbsentPages.put("stations", new JSONArray().put("5:2,2").put("6:2,2"));
        store.heldForAbsentPages.put("excludedPages", new JSONArray().put("5"));

        assertEquals(pages.forgetHeldPages(Collections.singletonList("5")), 0, "no page is called 5");
        assertEquals(pages.forgetHeldPages(Collections.singletonList("Ghost")), 3);

        assertEquals(((JSONObject) store.heldForAbsentPages.get("pointNames")).keySet(),
            Collections.singleton("6:1,1"));
        assertEquals(((JSONArray) store.heldForAbsentPages.get("stations")).toList(), Arrays.asList("6:2,2"));
        assertFalse(store.heldForAbsentPages.containsKey("excludedPages"), "an emptied field goes");
        assertFalse(store.pageNamesWhenWritten.containsValue("Ghost"));
    }

    /**
     * Reading holds back every entry that names an absent page, by key or by value, on a copy; a page added since
     * the index was read is here.  Writing puts the held entries back, never over a live one.
     *
     * MUTATION: in `PageIndex.mergeHeld`, drop `if (!into.has(key))`, and the held entry overwrites the live one; or
     * negate `seen.add(..)`, and the held station is not put back.
     */
    @Test
    public void testAnAbsentPagesEntriesAreHeldAndMergedBack()
    {
        store.pageNamesWhenWritten.put("1", "Main");
        store.pageNamesWhenWritten.put("2", "Away");
        pages.setPageIds(ids("Main", "1"));

        JSONObject file = new JSONObject()
            .put("pointNames", new JSONObject().put("1:1,1", "here").put("2:1,1", "away").put("New:1,1", "added"))
            .put("portals", new JSONObject().put("1:2,2", "2:3,3"))
            .put("stations", new JSONArray().put("1:4,4").put("2:4,4"));

        JSONObject read = pages.withoutAbsentPages(file);

        assertEquals(read.getJSONObject("pointNames").keySet(), new LinkedHashSet<>(Arrays.asList("1:1,1", "New:1,1")));
        assertEquals(read.getJSONObject("portals").length(), 0, "a value on an absent page holds its entry back");
        assertEquals(read.getJSONArray("stations").toList(), Arrays.asList("1:4,4"));
        assertEquals(file.getJSONObject("pointNames").length(), 3, "the file's object is not changed");

        JSONObject written = new JSONObject().put("pointNames", new JSONObject().put("2:1,1", "live"));

        pages.mergeHeld(written, "pointNames");

        assertEquals(written.getJSONObject("pointNames").getString("2:1,1"), "live", "a returned page wins");

        JSONObject list = new JSONObject().put("stations", new JSONArray().put("1:4,4"));

        pages.mergeHeld(list, "stations");

        assertEquals(list.getJSONArray("stations").toList(), Arrays.asList("1:4,4", "2:4,4"),
            "a held station comes back once");
    }

    /**
     * Before any page id is known (the on-disk repair's first read), nothing is held: the object read is the file's.
     *
     * MUTATION: in `PageIndex.withoutAbsentPages`, delete `if (owner.pageIdToName.isEmpty()) return root;`.
     */
    @Test
    public void testNothingIsHeldBeforeThePagesAreKnown()
    {
        JSONObject file = new JSONObject().put("stations", new JSONArray().put("9:1,1"));

        store.pageNamesWhenWritten.put("9", "Elsewhere");

        assertSame(pages.withoutAbsentPages(file), file);
    }

    /**
     * Excluded pages are named by id only where the file recorded that id (OB-092): a bare page name that looks like
     * a number stays a name.
     *
     * MUTATION: in `PageIndex.untranslatePages`, always add `pageOf(stored)`, and the page called "7" becomes "Seven".
     */
    @Test
    public void testAnExcludedPageIsReadByIdOnlyWhereTheFileSaidSo()
    {
        pages.setPageIds(ids("Five", "5", "Seven", "7"));
        store.pageNamesWhenWritten.put("5", "Five");

        Set<String> excluded = new LinkedHashSet<>(Arrays.asList("5", "7"));

        pages.untranslatePages(excluded);

        assertEquals(excluded, new LinkedHashSet<>(Arrays.asList("Five", "7")));
        assertEquals(pages.translatePages(excluded), new LinkedHashSet<>(Arrays.asList("5", "7")));
    }
}
