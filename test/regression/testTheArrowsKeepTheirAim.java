package regression;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import support.Trees;

/**
 * An arrow on the diagram points at the same page after the page list changes.  A link tile holds a POSITION in the
 * name-sorted page list (Adam: "let's make artikel be the sorted index of the page"), so adding, renaming,
 * duplicating, deleting or combining a page changes what every arrow means, and
 * `LayoutDiagram.writeIndexAndKeepLinksAimed` re-aims them.  Four of the five gestures hand over a list that is not
 * sorted, so it is driven at `writeIndexAndKeepLinksAimed` directly.
 */
public class testTheArrowsKeepTheirAim
{
    /**
     * Adding a page whose name sorts into the MIDDLE leaves every arrow on the same page (Combine Linked Pages' default
     * name sorts right after its source, so the caller's appended list differs from the sorted one).
     *
     * MUTATION: re-aim against `layoutList` as handed in, instead of a sorted copy, and this fails with
     * the arrow on "2 - Bottom".
     */
    @Test
    public void testAddingAPageInTheMiddleLeavesTheArrowsAimed() throws Exception
    {
        List<String> was = Arrays.asList("1 - Main", "2 - Bottom", "3 - Top Parking");

        // The caller APPENDS, which is what LayoutPageEdit and combineLinkedPages both do.
        List<String> now = new ArrayList<>(was);

        now.add("1 - Main and neighbors");

        Aimed aimed = repoint(was, now, null, 2);

        assertEquals(aimed.destination, "3 - Top Parking",
            "the arrow pointed at 3 - Top Parking and now points at " + aimed.destination
            + ".  A link holds a position in the NAME-SORTED list, and the list the caller passes is "
            + "appended rather than sorted (FV3-A2)");
    }

    /**
     * A renamed page keeps its arrows, even when the new name sorts somewhere else entirely.
     *
     * MUTATION: drop the rename substitution and the arrow goes to -1, because the old name is in
     * neither list.
     */
    @Test
    public void testARenamedPageKeepsItsArrows() throws Exception
    {
        List<String> was = Arrays.asList("1 - Main", "2 - Bottom", "3 - Top Parking");

        // LayoutPageEdit puts the new name back IN THE OLD SLOT, deliberately.
        List<String> now = Arrays.asList("1 - Main", "9 - Bottom", "3 - Top Parking");

        Map<String, String> renamed = new LinkedHashMap<>();

        renamed.put("2 - Bottom", "9 - Bottom");

        // The arrow points at 2 - Bottom, which is position 1 of the old sorted list.
        Aimed aimed = repoint(was, now, renamed, 1);

        assertEquals(aimed.destination, "9 - Bottom",
            "a renamed page is the same page under another name and its arrows should follow it; this "
            + "one now points at " + aimed.destination);
    }

    /**
     * An arrow whose page is deleted points at nothing, rather than at whatever took its place (Adam: "set the ID to
     * -1.  This shouldn't throw any errors, and simply resolve to nothing when clicked").
     */
    @Test
    public void testAnArrowToADeletedPagePointsAtNothing() throws Exception
    {
        List<String> was = Arrays.asList("1 - Main", "2 - Bottom", "3 - Top Parking");

        List<String> now = Arrays.asList("1 - Main", "3 - Top Parking");

        // Pointing at 2 - Bottom, which is about to go.
        Aimed aimed = repoint(was, now, null, 1);

        assertEquals(aimed.raw, -1,
            "the arrow pointed at a page that has been deleted and now points at " + aimed.destination
            + ", which is whatever slid into its place");

        assertTrue(aimed.tile.linksNowhere(), "and it reports itself as linking nowhere");
    }

    /** An arrow that already pointed at nothing is left alone. */
    @Test
    public void testAnArrowThatPointsNowhereIsNotDisturbed() throws Exception
    {
        List<String> was = Arrays.asList("1 - Main", "2 - Bottom");

        List<String> now = Arrays.asList("1 - Main", "2 - Bottom", "3 - Top Parking");

        Aimed aimed = repoint(was, now, null, -1);

        assertEquals(aimed.raw, -1, "a link to nothing became a link to " + aimed.destination);
    }

    /**
     * Add Page leaves the page it was invoked from aimed correctly, ON DISK: the tests above drive the rule, these the
     * gesture.  Asserted on the FILE (the in-memory correction is thrown away by the refresh).
     *
     * MUTATION: skip `page` in the loop that saves the changed pages whatever the gesture, and this fails with the
     * arrow still on 2.
     */
    @Test
    public void testAddingAPageCorrectsTheFileItWasInvokedFrom() throws Exception
    {
        assertArrowOnDiskAfterGesture("add", 3);
    }

    /**
     * Duplicate Page writes the COPY with corrected arrows: it is written from the source page and is not in the model
     * when a later re-aim runs.
     *
     * MUTATION: move the re-aim below `written.saveChanges(...)`, and this fails.
     */
    @Test
    public void testDuplicatingAPageCorrectsTheCopy() throws Exception
    {
        assertArrowOnDiskAfterGesture("duplicate", 3);
    }

    /**
     * A renamed page's own arrows are corrected in the file the rename writes: the re-aim skipped the renamed page on
     * the ground that the correction travels with the object, which is true of the OBJECT and false of the ORDER.
     *
     * MUTATION: as above.
     */
    @Test
    public void testARenamedPageKeepsItsOwnArrowsOnDisk() throws Exception
    {
        // 1 - Main is renamed, not 2 - Bottom: Bottom's arrow points at Main, which does not move, so that case would
        // pass with the re-aim deleted.  Main's own first arrow points at 3 - Top Parking, which moves from position 2
        // to 1.
        assertArrowOnDiskAfterGesture("rename", 1);
    }

    /** What an arrow ended up aimed at. */
    private static class Aimed
    {
        int raw;
        String destination;
        LayoutDiagramComponent tile;
    }

    /**
     * Builds a one-page layout carrying a single arrow, runs the real re-aim over it, and reports where the arrow
     * ended up.  Built by hand because what is under test is the ARITHMETIC between two page lists, and a fixture
     * would fix one of them.  `was` is the sorted list, `now` the caller's (deliberately unsorted), `pointsAt` indexes
     * into `was`.
     */
    private static Aimed repoint(List<String> was, List<String> now, Map<String, String> renamed,
        int pointsAt) throws Exception
    {
        File folder = java.nio.file.Files.createTempDirectory("tc-arrows").toFile();

        try
        {
            File config = new File(folder, "config");

            assertTrue(config.mkdirs(), "precondition: the config folder has to be made");

            List<LayoutDiagram> pages = new ArrayList<>();

            for (String name : was)
            {
                pages.add(new LayoutDiagram(name, 4, 4, null, null));
            }

            // The arrow goes on the FIRST page, and points where the caller said.
            LayoutDiagram main = pages.get(0);

            main.addComponent(LayoutDiagramComponent.componentType.LINK, 1, 1, 0, 0,
                Math.max(pointsAt, 0), pointsAt, null, null);

            LayoutDiagramComponent tile = main.getComponent(1, 1);

            tile.setLinkedPageIndex(pointsAt);

            assertEquals(tile.getRawAddress(), pointsAt, "precondition: the arrow starts where it says");

            LayoutDiagram.writeIndexAndKeepLinksAimed(folder.getAbsolutePath(), now, renamed, 0, null,
                pages);

            Aimed out = new Aimed();

            out.tile = tile;
            out.raw = tile.getRawAddress();

            // Resolved through the list a link's number actually indexes into, which is the sorted one.
            List<String> sorted = new ArrayList<>(now);

            java.util.Collections.sort(sorted);

            out.destination = out.raw >= 0 && out.raw < sorted.size() ? sorted.get(out.raw) : "(nothing)";

            return out;
        }
        finally
        {
            Trees.delete(folder);
        }
    }

    /**
     * Runs one real page gesture over a three-page layout and reports where the arrow points in the FILE afterwards.
     * The fixture is `live-snapshot`, whose `1 - Main` carries three arrows, the first aimed at `3 - Top Parking`,
     * position 2 of the five; adding a page that sorts second moves that destination to position 3.
     */
    private static void assertArrowOnDiskAfterGesture(String gesture, int expected) throws Exception
    {
        // OPENED INSIDE THE TRY: a sandbox takes the machine-global layout preference and gives it back in close(), so
        // anything that throws between the open and the try leaves it pointing at a folder under %TEMP%.
        support.LayoutSandbox sandbox = null;

        try
        {
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));

            org.traincontrol.marklin.MarklinControlStation model =
                support.TestStation.simulated();

            model.stop();

            String from = "1 - Main";

            String made = "rename".equals(gesture) ? "9 - Main" : "1 - Main and neighbors";

            String subject = from;

            java.util.List<String> layoutList = new ArrayList<>(model.getLayoutList());

            org.traincontrol.automationui.LayoutPageEdit.renameOrDuplicate(
                layoutList, model.getLayout(subject), sandbox.getFolder().getAbsolutePath(), subject, made,
                "rename".equals(gesture), !"rename".equals(gesture), "add".equals(gesture), null, model,
                null);

            // WHICH FILE HOLDS THE ANSWER IS DIFFERENT FOR EACH GESTURE.
            //   Add       the new page is blank, so the file that matters is the ORIGINAL.
            //   Duplicate the COPY, which is written from the source and was never corrected.
            //   Rename    the renamed page's own new file.
            String page = "add".equals(gesture) ? subject : made;

            assertEquals(arrowInFile(sandbox, page), expected,
                "after " + gesture + ", the arrow on " + page + " points at position "
                + arrowInFile(sandbox, page) + " in its FILE, where " + expected + " is correct.  The "
                + "in-memory correction is discarded by the refresh that follows every one of these "
                + "gestures, so only the file matters (T10-B1, T10-B2, T10-B3)");

            // A duplicate leaves TWO files that must agree: the copy and the page it was made from.
            if ("duplicate".equals(gesture))
            {
                assertEquals(arrowInFile(sandbox, subject), expected,
                    "the copy and the page it was made from disagree about where the same arrow goes");
            }
        }
        finally
        {
            if (sandbox != null) sandbox.close();
        }
    }

    /**
     * A page renamed, its spelling changed, duplicated or a blank one added while another program holds the page list,
     * or renamed while its own file is held, changes no file, arrow or setting; let go, the rename works and a restart
     * finds the page with its setup (OB-616).
     *
     * MUTATION: in `LayoutDiagram.saveChanges` drop the `putBack` of the new file, in `listThenDelete` that of the list,
     * or in `LayoutPageEdit` the arrows put back, and this fails.
     */
    @Test
    public void testAPageEditThatCannotWriteThePageListChangesNothing() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new org.testng.SkipException(
            "an open file refuses a write only on Windows");

        final support.SandboxedWindow opened = new support.SandboxedWindow();

        try (AutoCloseable closing = opened::close)
        {
            final support.LayoutSandbox sandbox =
                opened.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")));

            org.traincontrol.marklin.MarklinControlStation model = support.TestStation.simulated();

            model.stop();

            final String page = "1 - Main", renamed = "9 - Main";
            final File folder = sandbox.getFolder();
            final File index = new File(folder, "config/gleisbild.cs2");

            org.traincontrol.automationui.AutonomySession session =
                new org.traincontrol.automationui.AutonomySession(folder);

            session.open(pagesOf(model));

            final Map<String, String> before = support.PageWindowTest.fingerprint(folder);
            final List<Integer> aims = aimsOf(model);
            final String setup = session.getStore().snapshotSetup().toString();

            assertTrue(setup.contains(page), "precondition: the setup has nothing on "
                + page);

            for (String gesture : Arrays.asList("rename", "duplicate", "add"))
            {
                String why = refused(model, session, folder, page, renamed, gesture, index);

                assertTrue(why.contains("gleisbild.cs2"), gesture + " did not say which file was held: " + why);
                assertEquals(support.PageWindowTest.fingerprint(folder), before, gesture + " with the page list held"
                    + " changed the folder");
                assertEquals(aimsOf(model), aims, gesture + " with the page list held left arrows moved");
            }

            refused(model, session, folder, page, "1 - MAIN", "rename", index);

            // But for the copy kept the first time a page is rewritten
            Map<String, String> after = support.PageWindowTest.fingerprint(folder);
            after.keySet().removeIf(name -> name.endsWith(".bak") && !before.containsKey(name));

            assertEquals(after, before, "a new spelling with the page list held changed the folder");

            String why = refused(model, session, folder, page, renamed, "rename", pageFile(folder, page));

            assertTrue(why.contains(page + ".cs2"), "the refusal did not name the page's file: " + why);
            assertEquals(support.PageWindowTest.fingerprint(folder).get("config/gleisbild.cs2"),
                before.get("config/gleisbild.cs2"), "the page list was not put back");
            assertTrue(!pageFile(folder, renamed).exists(), "a refused rename left a copy of the page");
            assertEquals(aimsOf(model), aims, "a refused rename left arrows moved");
            assertEquals(session.getStore().snapshotSetup().toString(), setup, "a refused rename changed the setup");

            // LET GO
            gesture(model, session, folder, page, renamed, "rename");

            assertTrue(pageFile(folder, renamed).isFile() && !pageFile(folder, page).exists(), "the rename did not"
                + " move the page's file once it was let go");
            assertEquals(arrowInFile(sandbox, renamed), 1, "the arrow on the renamed page was moved twice");

            model.refreshLayouts();

            assertTrue(model.getLayoutList().contains(renamed) && !model.getLayoutList().contains(page)
                && !model.getLayout(renamed).isUnreadable(), "a restart does not find the renamed page: "
                + model.getLayoutList());

            org.traincontrol.automationui.AutonomySession restarted =
                new org.traincontrol.automationui.AutonomySession(folder);

            restarted.open(pagesOf(model));

            assertEquals(restarted.getStore().snapshotSetup().toString().length(),
                setup.length(), "the setup did not follow the page whole");
            assertTrue(!restarted.getStore().snapshotSetup().toString().contains(page), "the setup still names " + page);
        }
    }

    /**
     * What cannot be put back loses no page: a new file that will not go is named in the error, and a page list that
     * will not go back leaves the rename standing with its old file beside it.
     *
     * MUTATION: leave the second message out of `saveChanges`, or throw where `listThenDelete` returns, and this fails.
     */
    @Test
    public void testWhatCannotBePutBackLosesNoPage() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new org.testng.SkipException(
            "an open file refuses a write only on Windows");

        final String page = "1 - Main", renamed = "9 - Main";
        final List<java.io.Closeable> held = new ArrayList<>();
        final support.SandboxedWindow opened = new support.SandboxedWindow();

        try (AutoCloseable closing = opened::close)
        {
            final File folder = opened.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")))
                .getFolder();
            org.traincontrol.marklin.MarklinControlStation model = support.TestStation.simulated();

            final String list = support.PageWindowTest.fingerprint(folder).get("config/gleisbild.cs2");

            try
            {
                model.getLayout(page).saveChanges(renamed, false, folder.getAbsolutePath(), () ->
                {
                    held.add(new java.io.RandomAccessFile(pageFile(folder, renamed), "r"));

                    throw new java.io.IOException("the list is held");
                });

                org.testng.Assert.fail("a page list that was not written was no error");
            }
            catch (Exception said)
            {
                assertTrue(said.getMessage().contains("the list is held") && said.getMessage().contains(renamed
                    + ".cs2"), "the error does not name the file left over: " + said.getMessage());
            }
            finally
            {
                for (java.io.Closeable one : held) one.close();

                held.clear();
            }

            assertEquals(support.PageWindowTest.fingerprint(folder).get("config/gleisbild.cs2"), list,
                "the page list changed");
            assertTrue(pageFile(folder, page).isFile(), "the page listed has no file");

            List<String> names = new ArrayList<>(model.getLayoutList());

            names.set(names.indexOf(page), renamed);

            held.add(new java.io.RandomAccessFile(pageFile(folder, page), "r"));

            try
            {
                model.getLayout(page).saveChanges(renamed, false, folder.getAbsolutePath(), () ->
                {
                    LayoutDiagram.writeLayoutIndex(folder.getAbsolutePath(), names);

                    held.add(new java.io.RandomAccessFile(new File(folder, "config/gleisbild.cs2"), "r"));
                });
            }
            finally
            {
                for (java.io.Closeable one : held) one.close();
            }

            assertTrue(LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath()).containsKey(renamed)
                && pageFile(folder, renamed).isFile(), "the page listed has no file after the list would not go back");
            assertTrue(pageFile(folder, page).isFile(), "precondition: the old file was not held");
        }
    }

    /**
     * A page renamed to another spelling of its name has it, though a `.renaming` file of that spelling was left there;
     * that file may hold the only copy of a page, so it stays as it was.
     *
     * MUTATION: rename through a `.renaming` file in `LayoutDiagram.saveChanges`, as before, and this fails.
     */
    @Test
    public void testANewSpellingNeitherNeedsNorTakesALeftOverFile() throws Exception
    {
        final support.SandboxedWindow opened = new support.SandboxedWindow();

        try (AutoCloseable closing = opened::close)
        {
            final File folder = opened.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")))
                .getFolder();
            final org.traincontrol.marklin.MarklinControlStation model = support.TestStation.simulated();

            final File leftOver = new File(folder, "config/gleisbilder/1 - MAIN.cs2.renaming");

            java.nio.file.Files.write(leftOver.toPath(), new byte[] {1, 2, 3});

            gesture(model, null, folder, "1 - Main", "1 - MAIN", "rename");

            List<String> files = Arrays.asList(leftOver.getParentFile().list());

            assertTrue(files.contains("1 - MAIN.cs2") && !files.contains("1 - Main.cs2"), "the page's file is not"
                + " spelled as the page: " + files);
            assertTrue(LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath()).containsKey("1 - MAIN"),
                "the page list does not have the new spelling");
            assertEquals(java.nio.file.Files.readAllBytes(leftOver.toPath()), new byte[] {1, 2, 3},
                "the file left over was changed");
        }
    }

    /**
     * A page renamed to another spelling of its name while another program lets nobody read its file is refused, and
     * every file stays as it was: the two names are one file, so taking the old one away would take the page.
     *
     * MUTATION: ask `Files.exists(newFilePath)` in `LayoutDiagram.saveChanges`, false for such a file on Java 8, and
     * the page is gone with no error.
     */
    @Test
    public void testANewSpellingOfAPageNobodyMayReadKeepsThePage() throws Exception
    {
        if (!System.getProperty("os.name", "").startsWith("Windows")) throw new org.testng.SkipException(
            "a program keeps others from reading a file only on Windows");

        final support.SandboxedWindow opened = new support.SandboxedWindow();

        try (AutoCloseable closing = opened::close)
        {
            final File folder = opened.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")))
                .getFolder();
            final org.traincontrol.marklin.MarklinControlStation model = support.TestStation.simulated();
            final Map<String, String> before = support.PageWindowTest.fingerprint(folder);

            boolean refused = false;

            try (AutoCloseable held = java.nio.file.Files.newByteChannel(pageFile(folder, "1 - Main").toPath(),
                java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_READ))
            {
                gesture(model, null, folder, "1 - Main", "1 - MAIN", "rename");
            }
            catch (Exception heldBack)
            {
                refused = true;
            }

            assertEquals(support.PageWindowTest.fingerprint(folder), before, "the rename changed the folder");
            assertTrue(refused, "the rename did not say it had failed");
        }
    }

    /** Makes the gesture with `held` open in another program's place; what its error says. */
    private static String refused(org.traincontrol.marklin.MarklinControlStation model,
        org.traincontrol.automationui.AutonomySession session, File folder, String page, String made, String gesture,
        File held) throws Exception
    {
        try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(held, "r"))
        {
            gesture(model, session, folder, page, made, gesture);
        }
        catch (Exception refused)
        {
            return String.valueOf(refused.getMessage());
        }

        throw new AssertionError(gesture + " to " + made + " was no error with " + held.getName() + " held");
    }

    private static void gesture(org.traincontrol.marklin.MarklinControlStation model,
        org.traincontrol.automationui.AutonomySession session, File folder, String page, String made, String gesture)
        throws Exception
    {
        org.traincontrol.automationui.LayoutPageEdit.renameOrDuplicate(new ArrayList<>(model.getLayoutList()),
            model.getLayout(page), folder.getAbsolutePath(), page, made, "rename".equals(gesture),
            !"rename".equals(gesture), "add".equals(gesture), session, model, null);
    }

    private static File pageFile(File folder, String page)
    {
        return new File(folder, "config/gleisbilder/" + page + ".cs2");
    }

    private static List<LayoutDiagram> pagesOf(org.traincontrol.marklin.MarklinControlStation model)
    {
        List<LayoutDiagram> pages = new ArrayList<>();

        for (String name : model.getLayoutList()) pages.add(model.getLayout(name));

        return pages;
    }

    /** Where every arrow points, in memory. */
    private static List<Integer> aimsOf(org.traincontrol.marklin.MarklinControlStation model)
    {
        List<Integer> aims = new ArrayList<>();

        for (LayoutDiagram page : pagesOf(model))
        {
            for (LayoutDiagramComponent tile : page.getAll()) if (tile.isLink()) aims.add(tile.getRawAddress());
        }

        assertTrue(aims.size() > 2, "precondition: the layout has no arrows");

        return aims;
    }

    /** The `.artikel` of the first `pfeil` tile in a page's file. */
    private static int arrowInFile(support.LayoutSandbox sandbox, String page) throws Exception
    {
        File file = new File(new File(sandbox.getFolder(), "config/gleisbilder"), page + ".cs2");

        assertTrue(file.isFile(), "no file for " + page + " at " + file);

        String body = new String(java.nio.file.Files.readAllBytes(file.toPath()),
            java.nio.charset.StandardCharsets.UTF_8);

        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("\\.typ=pfeil[\\s\\S]*?\\.artikel=(-?\\d+)").matcher(body);

        assertTrue(m.find(), "no arrow tile in " + file);

        return Integer.parseInt(m.group(1));
    }
}
