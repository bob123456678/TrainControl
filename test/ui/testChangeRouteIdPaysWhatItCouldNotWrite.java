package ui;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.Reflect;

/**
 * What Change Route ID could not write: said once, naming the file, logged, and paid at the next read, save or exit
 * (OB-579).
 */
public class testChangeRouteIdPaysWhatItCouldNotWrite extends support.ChangeRouteIdWindow
{
    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        opened(AskingWindows.openRailway("live-snapshot", null));
    }

    /**
     * Change Route ID with a page file that cannot be written says so once, naming the file, which keeps the old id
     * (OB-579).
     *
     * MUTATION: leave out `notWritten.add` in `MarklinControlStation.changeRouteId`'s page loop, and this fails.
     */
    @Test
    public void testChangeRouteIdSaysThePageFileItCouldNotWrite() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();
        List<String> asked = renumberedWithThePageReadOnly(id, to);

        assertTrue(asked.size() == 2 && asked.get(1).contains(I18n.f("route.ui.idNotWritten", to))
            && asked.get(1).contains(PAGE + ".cs2"), "Change Route ID did not say once that the page kept " + id
            + ": " + asked);
        assertTrue(textOf(page.toPath()).contains(".artikel=" + id + "\r\n"), "precondition: the page was written");
    }

    /**
     * The notice names a page file that kept the old id by its path, as it names the setup's folder, not by its URL
     * (OB-579).
     *
     * MUTATION: return the URL as it is from `MarklinControlStation.pathOf`, and this fails.
     */
    @Test
    public void testThePageFileItCouldNotWriteIsNamedByItsPath() throws Exception
    {
        List<String> asked = renumberedWithThePageReadOnly(aRoutedSquareId(), aFreeLocalRouteId());

        assertEquals(asked.size(), 2, "precondition: Change Route ID did not say the page kept the old id: " + asked);

        String[] lines = asked.get(1).split("\n");
        List<String> details = Arrays.asList(lines).subList(1, lines.length);

        assertTrue(details.stream().noneMatch(line -> line.contains("file:")), "a URL in the details: " + details);
        assertEquals(details, Collections.singletonList(mainPage().getPath()), "the page is not named by its path");
    }

    private File mainPage()
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/" + PAGE + ".cs2");
    }

    /** Change Route ID from `id` to `to` through the route list while the main page's file is read-only; the asked. */
    private List<String> renumberedWithThePageReadOnly(int id, int to) throws Exception
    {
        File page = mainPage();

        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            return renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
        }
        finally
        {
            page.setWritable(true);
        }
    }

    /**
     * Change Route ID with a setup file that cannot be written says so once, naming the setup's folder (OB-579).
     *
     * MUTATION: return no file from the catch of `AutonomyLifecycle.repairAutonomyRoute`, and this fails.
     */
    @Test
    public void testChangeRouteIdSaysTheSetupItCouldNotWrite() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File setup = new File(ui.localLayoutPath(), "config/autonomy");
        File configuration = new File(setup, "configuration-Main.json");
        List<String> asked;

        activate(id);
        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            asked = renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
        }
        finally
        {
            configuration.setWritable(true);
        }

        assertTrue(asked.size() == 2 && asked.get(1).contains(I18n.f("route.ui.idNotWritten", to))
            && asked.get(1).contains(setup.getPath()), "Change Route ID did not say once that the setup kept " + id
            + ": " + asked);
        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup was written");
    }

    /**
     * With the autonomy editor open, Change Route ID that cannot rewrite the pre-edit note logs so, naming the route
     * ids.  An earlier, unrelated rewrite that missed is logged as one at the next Change Route ID, which rewrites the
     * note and logs no route miss of its own (OB-579).
     *
     * MUTATION: leave out the note check in `AutonomyLifecycle.repairAutonomyRoute` or log the locomotive key there,
     * say an earlier miss as the route's, or leave the earlier miss unsaid, and this fails.
     */
    @Test
    public void testChangeRouteIdLogsOnlyItsOwnMissedNoteRewrite() throws Exception
    {
        int id = aRoutedSquareId();

        activate(id);
        openTheEditor(true);

        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId(), last[] = { 0 };
        Object store = ui.getAutonomySession().getStore();
        // The writer of a locomotive's saved value, of a turn and of a held folder's debt, with a change that applies
        java.lang.reflect.Method rewrite = Reflect.method(store.getClass(), "rewriteTheUnfinishedEditNote",
            java.util.function.Predicate.class);
        List<String> said = loggedWithTheNoteReadOnly(() ->
        {
            renumber(name, to);
            return Components.onTheEventThread(() -> rewrite.invoke(store,
                (java.util.function.Predicate<?>) n -> true));
        }, () ->
        {
            renumber(name, last[0] = aFreeLocalRouteId());
            return null;
        });

        said.retainAll(Arrays.asList(I18n.f("autosetup.log.noteRepairFailed"),
            I18n.f("autosetup.log.noteRenewalFailed"), I18n.f("autosetup.log.noteRouteRepairFailed", id, to),
            I18n.f("autosetup.log.noteRouteRepairFailed", to, last[0])));
        assertEquals(said, Arrays.asList(I18n.f("autosetup.log.noteRouteRepairFailed", id, to),
            I18n.f("autosetup.log.noteRenewalFailed")), "each missed rewrite was not logged once, as its own");
    }

    /**
     * With the autonomy editor open, a locomotive rename that cannot rewrite the pre-edit note logs so once: a later
     * one that rewrites it logs nothing (OB-579).
     *
     * MUTATION: let `didTheNoteRepairFail` keep its flag, or leave out its check in `AutonomyLifecycle`'s rename
     * repair, and this fails.
     */
    @Test
    public void testARenameThatCannotRewriteThePreEditNoteLogsItOnce() throws Exception
    {
        openTheEditor(true);

        String loc = model.getLocList().get(0), renamed = loc + " OB-579";
        List<String> said = loggedWithTheNoteReadOnly(
            () -> Components.onTheEventThread(() -> model.renameLoc(loc, renamed)),
            () -> Components.onTheEventThread(() -> model.renameLoc(renamed, loc)));

        said.retainAll(Collections.singletonList(I18n.f("autosetup.log.noteRepairFailed")));
        assertEquals(said.size(), 1, "the rename's missed note rewrite was not logged once");
    }

    /**
     * Change Route ID that writes every file asks nothing more (OB-579).
     *
     * MUTATION: drop `!notWritten.isEmpty()` in `MarklinControlStation.changeRouteId`, and this fails.
     */
    @Test
    public void testChangeRouteIdThatWritesEveryFileSaysNothing() throws Exception
    {
        int id = aRoutedSquareId();

        activate(id);

        assertEquals(renumber(model.getRoute(id).getName(), aFreeLocalRouteId(), 2, 3000).size(), 1,
            "Change Route ID said more than its question");
    }

    /**
     * Two renumbers while held, with an unloaded page held open as the folder reads: one notice names the page with
     * the route's id now, and the page takes it once let go (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, take the route's id now from the first renumber left
     * only; and this fails.
     */
    @Test
    public void testAHeldChainWithAPageHeldOpenSaysTheIdNow() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();
        int last = to + 1;
        List<String> asked;

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to) && model.changeRouteId(name, last));
        try (java.io.RandomAccessFile holding = new java.io.RandomAccessFile(heldPage().toFile(), "r"))
        {
            asked = askedAsItReads(2, 5000);
        }
        askedAsItReads(1, 3000);

        assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", last)),
            "the read did not say once that the page kept " + id + ", not " + last + ": " + asked);
        assertTrue(textOf(heldPage()).contains(".artikel=" + last + "\r\n"), "the page: " + textOf(heldPage()));
    }

    /**
     * Two pages held open as the folder reads, one owing a chain's first renumber and its second, the other only the
     * second: one notice names both with the route's id now (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, key the notices by the id each page still has as well
     * as the id now; and this fails.
     */
    @Test
    public void testTwoPagesOfOneChainGetOneNotice() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        java.nio.file.Path second = heldPage().resolveSibling("OB579 held two.cs2");

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));
        java.nio.file.Files.write(second, aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();
        int last = to + 1;
        List<String> asked;

        whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
        try (java.io.RandomAccessFile holdingOne = new java.io.RandomAccessFile(heldPage().toFile(), "r"))
        {
            assertEquals(askedAsItReads(1, PATIENCE_MS).size(), 1, "precondition: the first read said once");
            assertTrue(textOf(second).contains(".artikel=" + to + "\r\n"), "precondition: the second page was paid");
            whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, last));
            try (java.io.RandomAccessFile holdingTwo = new java.io.RandomAccessFile(second.toFile(), "r"))
            {
                asked = askedAsItReads(2, 5000);
            }
        }
        askedAsItReads(1, 3000);

        assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", last))
            && asked.get(0).contains(heldPage().toFile().getPath()) && asked.get(0).contains(second.toFile().getPath()),
            "the read did not say once that both pages kept their ids: " + asked);
    }

    /**
     * A setup nothing had open that could not take Change Route ID through the route list stays owed it: the setup
     * built since activates the new id, and its next save writes it (OB-579).
     *
     * MUTATION: leave out `store.lacks` in `AutonomyLifecycle.repairAutonomyRoute`'s catch, and this fails.
     */
    @Test
    public void testASetupNothingHadOpenTakesTheNewIdAtItsNextSave() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        Components.onTheEventThread(() ->
        {
            Reflect.set(org.traincontrol.gui.autonomy.AutonomyRun.class, support.Reflect.run(ui), "autonomySession", null);
            return null;
        });
        renumberedWithTheSetupReadOnly(id, to);

        assertEquals(savedAgain(), Collections.singletonList(to), "the setup's next save did not write " + to);
    }

    /**
     * A page file that could not take Change Route ID stays owed it: read again still read-only, the page shows the new
     * id, and the first read that can write the file writes it (OB-579).
     *
     * MUTATION: leave out `showTheRenumbersOwed` in `MarklinControlStation.syncLayoutsFromConfiguredSource`, and this
     * fails.
     */
    @Test
    public void testAPageThatKeptTheOldIdTakesItAtTheNextRead() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
            assertEquals(squaresOf(id), Collections.<String>emptyList(), "the page read again shows the old id");
        }
        finally
        {
            page.setWritable(true);
        }

        askedAsItReads(1, 3000);

        assertTrue(textOf(page.toPath()).contains(".artikel=" + to + "\r\n"), "the read did not write the page");
    }

    /**
     * A square a read renumbers in memory, its page still read-only, runs the route now at that id, so a click on it
     * works (OB-579).
     *
     * MUTATION: leave out `rebindRouteTiles` in `MarklinControlStation.showTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testASquareRenumberedAsItsPageReadsRunsItsRoute() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            askedAsItReads(1, PATIENCE_MS);
        }
        finally
        {
            page.setWritable(true);
        }

        List<String> squares = squaresOf(to);

        assertTrue(!squares.isEmpty() && squares.stream().noneMatch(each -> each.endsWith(" without its route")),
            "the squares read again at " + to + ": " + squares);
    }

    /**
     * Two Change Route IDs while a page file cannot be written leave it owed both, in order: the read that can write it
     * ends it at the last id (OB-579).
     *
     * MUTATION: leave out the loop that adds a renumber to the debts already open in
     * `MarklinControlStation.changeRouteId`, and this fails.
     */
    @Test
    public void testAChainOfRenumbersAPageMissedEndsAtTheLastId() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        int to = aFreeLocalRouteId();
        File page = mainPage();

        renumberedWithThePageReadOnly(id, to);
        assertTrue(page.setReadOnly(), "precondition: the page file could not be made read-only");
        try
        {
            renumber(name, to + 1, 2, 3000);
        }
        finally
        {
            page.setWritable(true);
        }
        askedAsItReads(1, 3000);

        assertTrue(textOf(page.toPath()).contains(".artikel=" + (to + 1) + "\r\n"),
            "the page: " + textOf(page.toPath()));
    }

    /**
     * A page saved after it missed Change Route ID holds the new id, so a read does not renumber it again: a square a
     * new route at the freed id drew in that save keeps it (OB-579).
     *
     * MUTATION: leave out the `owedSince` comparison in `MarklinControlStation.payTheRenumbersOwed`, and this fails.
     */
    @Test
    public void testAPageSavedSinceIsNotRenumberedAgain() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        java.nio.file.Path page = mainPage().toPath();

        renumberedWithThePageReadOnly(id, to);
        model.getLayout(PAGE).saveChanges(null, false);
        aListedRoute("OB-579 newcomer", id, 43);

        // Its square, as that save would have written it
        java.nio.file.attribute.FileTime saved = java.nio.file.Files.getLastModifiedTime(page);
        java.nio.file.Files.write(page, aPageWithASquareAt(id), java.nio.file.StandardOpenOption.APPEND);
        java.nio.file.Files.setLastModifiedTime(page, saved);
        askedAsItReads(1, 3000);

        assertTrue(textOf(page).endsWith(".artikel=" + id + "\r\n"), "the read moved the new route's square");
    }

    /**
     * A setup the open session could not save at Change Route ID stays owed it, so a setup built again takes it; a save
     * that writes the file pays the debt, so a setup built after that does not take it again (OB-579).
     *
     * MUTATION: leave out both `lacking.files.remove` and `lacksNothing(false)` in `AutonomyCompanionStore.save`, and
     * this fails (either alone clears the debt).
     */
    @Test
    public void testASetupSavedSinceIsNotRenumberedAgain() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();

        activate(id);
        renumberedWithTheSetupReadOnly(id, to);

        assertEquals(savedAgain(), Collections.singletonList(to), "a setup built again did not take " + to);
        assertEquals(savedAgain(), Collections.singletonList(to), "a setup built after the save took the debt again");
    }

    /**
     * At exit, a page and a setup still owed a route's new id are written again, and while they cannot be, the exit's
     * Retry question lists them; Retry once they can writes them (OB-579).
     *
     * MUTATION: leave out `writeRouteRenumbersOwed` in `AutonomyLifecycle.writeRenamesBeforeExit`, and this fails.
     */
    @Test
    public void testFilesStillOwedARouteIdAtExitAreAskedAbout() throws Exception
    {
        int id = aRoutedSquareId();
        int to = aFreeLocalRouteId();
        File page = mainPage();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");
        List<Answering.Question> asked = leftReadOnlyThenRetriedAtExit(id, to, null);

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitCloseThenRetry")) && asked.get(0).message.contains(page.getPath()) && asked.get(0).message.contains(configuration.getPath()),
            "the exit did not ask once, naming the page and the setup: " + asked);
        assertTrue(textOf(page.toPath()).contains(".artikel=" + to + "\r\n"), "Retry did not write the page");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Retry did not write the setup");
    }

    /**
     * A rename and a route id both left at exit in files that are held are advised once: the route ids' sentence, then
     * the renames' with its advice (OB-579).
     *
     * MUTATION: in `AutonomyLifecycle.writeRenamesBeforeExit`, give the route ids their advice whatever is left; and
     * this fails.
     */
    @Test
    public void testRenamesAndRouteIdsLeftAtExitAreAdvisedOnce() throws Exception
    {
        List<Answering.Question> asked = leftReadOnlyThenRetriedAtExit(aRoutedSquareId(), aFreeLocalRouteId(),
            "OB-579 renamed");

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitRenamesNotWritten")), "the exit did not advise once: " + messagesOf(asked));
    }

    /**
     * Change Route ID from `id` to `to` with the main page and the setup's file read-only, with `renamed` (when not
     * null) left unwritten in the setup too; then the exit, answered Retry once they are writable.  What it asked.
     */
    private List<Answering.Question> leftReadOnlyThenRetriedAtExit(int id, int to, String renamed) throws Exception
    {
        File page = mainPage();
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        activate(id);
        assertTrue(page.setReadOnly() && configuration.setReadOnly(), "precondition: the files are not read-only");
        try
        {
            renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS);
            if (renamed != null) ui.getAutonomySession().getStore().lacks(lacking(),
                Collections.singletonList("Main"), "OB-579 was", renamed);

            return atExit(message ->
            {
                page.setWritable(true);
                configuration.setWritable(true);
                return Answering.press(I18n.t("ui.exitSaveRetry"));
            });
        }
        finally
        {
            page.setWritable(true);
            configuration.setWritable(true);
        }
    }

    /**
     * A held folder gone at exit is asked about, its pages' folder and its setup named as a folder that cannot be
     * found; Exit Anyway logs each (OB-579).
     *
     * MUTATION: in `MarklinControlStation.payTheRenumbersOwed`, skip a held folder out of reach in silence; and this
     * fails.
     */
    @Test
    public void testAHeldFolderOutOfReachAtExitIsAskedAboutAndLogged() throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        String path = ui.localLayoutPath();
        File pages = new File(path, "config/gleisbilder"), setup = new File(path, "config/autonomy");
        File layout = new File(path), away = new File(path + "-away");
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        List<Answering.Question> asked;

        activate(id);

        int to = aFreeLocalRouteId();

        assertTrue(layout.renameTo(away), "precondition: the folder could not be taken away");
        try (AutoCloseable tap = logInto(logged))
        {
            whileHeld(path, () -> model.changeRouteId(name, to));
            asked = atExit(message -> Answering.press(I18n.t("ui.exitAnyway")));
        }
        finally
        {
            if (away.exists()) assertTrue(away.renameTo(layout), "the folder could not be put back");
        }

        assertTrue(asked.size() == 1 && asked.get(0).message.startsWith(I18n.t("route.ui.exitIdsNotWritten") + "  "
            + I18n.t("ui.exitFolderGoneThenRetry")) && asked.get(0).message.contains(pages.getPath())
            && asked.get(0).message.contains(setup.getPath()), "the exit did not ask once, as gone: " + messagesOf(asked));
        assertTrue(logged.contains(I18n.f("route.log.idsDroppedAtExit", pages.getPath()))
            && logged.contains(I18n.f("route.log.idsDroppedAtExit", setup.getPath())), "Exit Anyway did not log them: "
            + logged);
    }

    /**
     * A held folder whose `config` is gone at exit has its setup named in the question too, and Retry once `config`
     * is back writes the new id to the setup as well as the page (OB-579).
     *
     * MUTATION: in `AutonomyCompanionStore.repairOnDisk`, take a layout folder that is there for one with no setup
     * (`store.isUsable()`); and this fails.
     */
    @Test
    public void testAHeldFolderWithItsConfigGoneAtExitIsRetriedWithItsSetup() throws Exception
    {
        int id = aRoutedSquareId();
        String path = ui.localLayoutPath(), name = model.getRoute(id).getName();
        File config = new File(path, "config"), away = new File(path, "config-away");
        List<Answering.Question> asked;

        activate(id);
        java.nio.file.Files.write(heldPage(), aPageWithASquareAt(id));

        int to = aFreeLocalRouteId();

        assertTrue(config.renameTo(away), "precondition: the folder could not be taken out of reach");
        try
        {
            whileHeld(path, () -> model.changeRouteId(name, to));
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", path);
            asked = atExit(message ->
            {
                if (!away.renameTo(config)) return Answering.press(I18n.t("ui.exitAnyway"));
                return Answering.press(I18n.t("ui.exitSaveRetry"));
            });
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "layoutFolderHeld", null);
            if (away.exists()) assertTrue(away.renameTo(config), "the folder could not be put back");
        }

        assertTrue(asked.size() == 1 && asked.get(0).message.contains(new File(path, "config/autonomy").getPath()),
            "the exit did not ask once, naming the setup: " + messagesOf(asked));
        assertTrue(textOf(heldPage()).contains(".artikel=" + to + "\r\n"), "Retry did not write the page");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "Retry did not write the setup");
    }

    /**
     * The note a crash left with the editor open, put back as the setup is built after a held folder reads, takes the
     * held renumber too: memory and disk keep the new id (OB-579).
     *
     * MUTATION: leave out the note's rewrite in `AutonomyCompanionStore.load()`, and this fails.
     */
    @Test
    public void testACrashNotePutBackAfterAHeldRenumberKeepsTheNewId() throws Exception
    {
        crashNotePutBackKeepsTheNewId(true);
    }

    /**
     * The same with the folder not held: the renumber rewrites the note, which is put back with the new id once
     * (OB-579).
     *
     * MUTATION: leave out the note's rewrite in `AutonomyCompanionStore.routeRenumbered`, and this fails.
     */
    @Test
    public void testACrashNotePutBackAfterARenumberKeepsTheNewId() throws Exception
    {
        crashNotePutBackKeepsTheNewId(false);
    }

    /** A pre-edit note on disk, Change Route ID with no setup built (`held` or not), the folder read, a setup built. */
    private void crashNotePutBackKeepsTheNewId(boolean held) throws Exception
    {
        int id = aRoutedSquareId();
        String name = model.getRoute(id).getName();
        File note = new File(ui.localLayoutPath(), "config/autonomy/setup-before-edit.json");

        activate(id);
        assertTrue(Components.onTheEventThread(() -> ui.getAutonomySession().getStore()
            .rememberBeforeEdit(ui.getAutonomySession().getStore().snapshotSetup())), "precondition: the note");

        int to = aFreeLocalRouteId();

        try
        {
            if (held) whileHeld(ui.localLayoutPath(), () -> model.changeRouteId(name, to));
            else Components.onTheEventThread(() ->
            {
                Reflect.set(org.traincontrol.gui.autonomy.AutonomyRun.class, support.Reflect.run(ui), "autonomySession", null);
                return model.changeRouteId(name, to);
            });
            askedAsItReads(1, 3000);
            Components.onTheEventThread(() ->
            {
                Reflect.set(org.traincontrol.gui.autonomy.AutonomyRun.class, support.Reflect.run(ui), "autonomySession", null);
                return null;
            });

            assertEquals(activatedInTheSession(), Collections.singletonList(to), "the setup built since");
            assertFalse(note.isFile(), "precondition: the note was not put back");
            assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup on disk");
        }
        finally
        {
            note.delete();
        }
    }

    /**
     * The log while `readOnly` runs with the open autonomy editor's pre-edit note read-only, then `writable` with it
     * writable again; neither may answer false.
     */
    private List<String> loggedWithTheNoteReadOnly(java.util.concurrent.Callable<Object> readOnly,
        java.util.concurrent.Callable<Object> writable) throws Exception
    {
        List<String> logged = Collections.synchronizedList(new ArrayList<>());
        File note = new File(ui.localLayoutPath(), "config/autonomy/setup-before-edit.json");

        assertTrue(note.isFile() && note.setReadOnly(), "precondition: no pre-edit note to make read-only");
        try (AutoCloseable tap = logInto(logged))
        {
            assertNotEquals(readOnly.call(), Boolean.FALSE, "precondition: the first step was refused");
            Components.settle();
            assertTrue(note.setWritable(true), "precondition: the note could not be made writable");
            // Another line between, as the log drops a repeat of its last line
            model.log("the note is writable again");
            assertNotEquals(writable.call(), Boolean.FALSE, "precondition: the second step was refused");
            Components.settle();
        }
        finally
        {
            note.setWritable(true);
        }
        return new ArrayList<>(logged);
    }

    /** The model's log read into `into` until closed. */
    private static AutoCloseable logInto(List<String> into)
    {
        java.util.logging.Handler tap = support.LogTap.messagesInto(into);
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());

        log.addHandler(tap);

        return () -> log.removeHandler(tap);
    }

    private static List<String> messagesOf(List<Answering.Question> asked)
    {
        List<String> out = new ArrayList<>();
        for (Answering.Question q : asked) out.add(q.message);
        return out;
    }

    /** The exit with the database saved; its questions, each answered by `rule`. */
    private List<Answering.Question> atExit(java.util.function.Function<String, Answering.Answer> rule)
        throws Exception
    {
        java.lang.reflect.Method exit = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "writeRenamesBeforeExit", java.awt.Component.class, boolean.class);

        try (Answering answering = Answering.start(rule))
        {
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    exit.invoke(ui.autonomyLifecycle(), ui, true);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });
            AskingWindows.awaitAnswered();
            Components.settle();

            return answering.questions();
        }
    }

    /** The window's record of what its setups' files lack. */
    private org.traincontrol.automationui.AutonomyCompanionStore.Lacking lacking() throws Exception
    {
        return (org.traincontrol.automationui.AutonomyCompanionStore.Lacking) Reflect.get(
            org.traincontrol.gui.autonomy.AutonomyLifecycle.class, ui.autonomyLifecycle(), "lacking");
    }

    /** Change Route ID from `id` to `to` through the route list while the setup's file is read-only, said once. */
    private void renumberedWithTheSetupReadOnly(int id, int to) throws Exception
    {
        File configuration = new File(ui.localLayoutPath(), "config/autonomy/configuration-Main.json");

        assertTrue(configuration.setReadOnly(), "precondition: the setup file could not be made read-only");
        try
        {
            assertEquals(renumber(model.getRoute(id).getName(), to, 2, PATIENCE_MS).size(), 2,
                "precondition: Change Route ID did not say the setup kept " + id);
        }
        finally
        {
            configuration.setWritable(true);
        }
        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup was written");
    }
}
