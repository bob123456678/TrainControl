package ui;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Function;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RenameProposals;
import org.traincontrol.gui.locomotive.ManualSync;
import org.traincontrol.gui.locomotive.SyncDifferencesWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.ChoiceTable;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.FrozenEditor;
import support.LanguageFit;
import support.Mouse;
import support.Reflect;
import support.SettingsWindow;
import support.StationDoors;
import support.SyncTable;

/**
 * `testEveryLanguageFits` for the program's popups and right-click menus, on the frozen railway.  Each popup is shown by
 * the program's own code in each language, measured by `support.LanguageFit` while it stands (its label and buttons,
 * and that it fits the screen), then answered; each right-click menu is held to the menu bar's rule.
 */
public class testEveryLanguageFitsThePopups
{
    private static final String PAGE = "1 - Main";

    private static final LanguageFit.Ledger LEDGER = new LanguageFit.Ledger();

    /** The widest line of a popup's text at 100%: `WrappingOptionPaneUI.CAP`, held here so the claim runs on old code. */
    private static final int CAP = 440;

    /** An 80-character Windows path with no spaces, wider than the cap on one line. */
    private static final String PATH = "C:\\Users\\Wilhelmina\\Documents\\TrainControl\\Modellbahn-Wohnzimmer\\MOBA_26-WM.json";

    private static LanguageFit.Railway railway;
    private static File files;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        org.traincontrol.gui.widgets.ApplicationLook.installLookAndFeel();
        railway = LanguageFit.Railway.open("live-snapshot");
        files = java.nio.file.Files.createTempDirectory("fit-popups").toFile();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            AskingWindows.closeEveryDialog();

            if (files != null)
            {
                for (File f : files.listFiles()) f.delete();

                files.delete();
            }
        }
        finally
        {
            if (railway != null) railway.close(LEDGER, "popups");
        }
    }

    /**
     * The rule reaches into a popup: a label fixed too narrow inside a question is found, one that fits is not.
     *
     * MUTATION: leave out the `lookAt` call in `Answering`'s watcher, and the first assertion fails.
     */
    @Test(timeOut = 60000)
    public void testThePopupRuleCanActuallyFail() throws Exception
    {
        assertFalse(questionHolding("Eine Konfigurationseinstellungsmoeglichkeit die viel zu lang ist").isEmpty(),
            "a 64-character label fixed at 80 pixels inside a question was called a fit, so the popups below are not "
            + "measured at all");

        assertTrue(questionHolding("OK").isEmpty(), "\"OK\" in 80 pixels was called clipped, so the rule refuses text "
            + "that fits");
    }

    /**
     * A popup answered late is gone once its `Answering` has closed: one still standing was taken for the next popup's
     * question, so Clear All's stayed unanswered and the Cancel behind it had nothing to discard.  The event thread is
     * held until the watcher ends, so the answer is posted and not yet taken as the close begins.
     *
     * Then a popup still being looked at as the close begins: its answer is waited for too.
     *
     * MUTATION: in `Answering.close`, leave out the wait on `taken`, and this fails; join for 1000 always, and the slow
     * look's popup is still standing.
     */
    @Test(timeOut = 60000)
    public void testAnAnsweredPopupIsGoneOnceItsAnsweringCloses() throws Exception
    {
        try (Answering answering = Answering.start(m ->
        {
            Thread watcher = Thread.currentThread();

            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    watcher.join(5000);
                }
                catch (InterruptedException e)
                {
                    Thread.currentThread().interrupt();
                }
            });

            return null;
        }))
        {
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, "late"));

            assertTrue(answering.awaitAsked(1, 15000), "the question was not shown");
        }

        noQuestionStands("answered late");

        Thread closing = Thread.currentThread();

        try (Answering answering = Answering.start(m -> null).looking(dialog ->
        {
            try
            {
                closing.join(1500);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        }))
        {
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(null, "slow"));

            assertTrue(answering.awaitAsked(1, 15000), "the question was not shown");
        }

        noQuestionStands("looked at slowly");
    }

    private static void noQuestionStands(String how)
    {
        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            assertFalse(window instanceof javax.swing.JDialog && window.isShowing(), "a question " + how + " was still "
                + "standing after its Answering closed, so the next popup would be taken for it");
        }
    }

    /**
     * A long message wraps at the cap, a long path included: several sentences and an 80-character path with no spaces
     * lay out no wider than the cap plus the pane's insets, keeping the message's own line break, while short text stays
     * one line and HTML is shown as given (FR-254).
     *
     * MUTATION: have `WrappingOptionPaneUI.addMessageComponents` pass the text on unwrapped, and the first assertion fails.
     */
    @Test(timeOut = 60000)
    public void testALongMessageWrapsAtTheCap()
    {
        String text = "Backup saved to the folder you chose, but some of the files could not be copied. Check that "
            + "nothing else has them open, and try again. The file that failed was " + PATH + "\nNothing else was changed.";
        String html = "<html>" + text.replace("\n", " ") + "</html>";

        Components.onTheEventThread(() ->
        {
            javax.swing.JOptionPane pane = new javax.swing.JOptionPane(text, javax.swing.JOptionPane.PLAIN_MESSAGE);
            java.awt.Insets insets = pane.getInsets();
            int cap = com.formdev.flatlaf.util.UIScale.scale(CAP);

            assertEquals(PATH.length(), 80, "precondition: the path is not 80 characters");
            assertTrue(pane.getFontMetrics(javax.swing.UIManager.getFont("Label.font")).stringWidth(PATH) > cap,
                "precondition: the path alone fits within the cap, so it proves nothing about breaking one");

            assertTrue(pane.getPreferredSize().width <= cap + insets.left + insets.right, "the popup is "
                + pane.getPreferredSize().width + " px wide, over the " + cap + " px cap and its insets: " + linesOf(pane));
            assertEquals(linesOf(pane).get(linesOf(pane).size() - 1), "Nothing else was changed.",
                "the message's own line break was not kept: " + linesOf(pane));
            assertEquals(String.join("", linesOf(pane)).replace(" ", ""), text.replace("\n", "").replace(" ", ""),
                "the wrapped lines do not hold the whole message: " + linesOf(pane));
            assertTrue(linesOf(pane).stream().anyMatch(l -> l.endsWith("\\")), "the long path was not broken after a "
                + "separator: " + linesOf(pane));
            java.awt.FontMetrics fm = pane.getFontMetrics(pane.getFont());
            assertEquals(org.traincontrol.gui.widgets.WrappingOptionPaneUI.wrap("😀😀", fm, 1),
                "😀\n😀", "an emoji was split, or a width under one character failed");
            assertFalse(java.util.Arrays.asList(org.traincontrol.gui.widgets.WrappingOptionPaneUI.wrap("  abcdefghij", fm,
                fm.stringWidth("abc")).split("\n", -1)).contains(""), "an indent made an empty line");

            assertEquals(linesOf(new javax.swing.JOptionPane("Saved.")), Collections.singletonList("Saved."),
                "a short message was not left on one line");
            assertEquals(linesOf(new javax.swing.JOptionPane(new javax.swing.JLabel(html))), Collections.singletonList(html),
                "an HTML message was not shown as given");

            return null;
        });
    }

    /**
     * The rule reaches a table's column headings, which no component of their own draws: a long heading over a narrow
     * column is found, a short one is not.
     *
     * MUTATION: leave `tables` out of `LanguageFit.measure`, and the first assertion fails.
     */
    @Test(timeOut = 60000)
    public void testTheTableRuleCanActuallyFail() throws Exception
    {
        assertFalse(tableHeaded("Eine Konfigurationseinstellungsmoeglichkeit").isEmpty(),
            "a long heading over a 100-pixel column was called a fit, so no table heading below is measured");

        assertTrue(tableHeaded("A").isEmpty(), "a one-letter heading was called clipped");
    }

    /**
     * The popups 3.1.0 added or changed, and those the menus open, fit in every language: the failed sync with Retry
     * and Close, About, the update question, the backup question, the restore refusal, the CSV nothing-to-import
     * message, the setup a rename could not update, the editor-open refusals, Clear All's question and the Cancel question that names the trains going back.
     * No line of their text, a failed sync's exception text and path included, is wider than the cap (FR-254).
     *
     * MUTATION: put a label of fixed preferred width 20 pixels into `AboutPanel`'s form, and this fails in every language.
     */
    @Test(timeOut = 300000)
    public void testThePopupsFitInEveryLanguage() throws Exception
    {
        File csv = new File(files, "nothing.csv");
        File notAnArchive = new File(files, "backup.zip");

        java.nio.file.Files.write(csv.toPath(), ("Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,"
            + "Start Year,End Year,RailwayName,Notes,LastRun\n").getBytes("UTF-8"));
        java.nio.file.Files.write(notAnArchive.toPath(), "not a zip".getBytes("UTF-8"));

        java.lang.reflect.Method syncRetry = Reflect.method(TrainControlUI.class, "offerSyncRetry", java.awt.Component.class,
            String.class, Runnable.class);
        java.lang.reflect.Method backupAsks = Reflect.method(org.traincontrol.gui.app.BackupAction.class,
            "askOnEventThread", String.class);
        java.lang.reflect.Method csvDoor = Reflect.method(Class.forName("org.traincontrol.gui.locomotive.LocomotiveCsvImport"), "open",
            Class.forName("org.traincontrol.gui.locomotive.LocomotiveCsvImport$Main"), java.awt.Component.class);
        java.lang.reflect.Method linkRefused = Reflect.method(org.traincontrol.gui.RunGates.class,
            "refuseALinkOrSyncWhileEditorOpen", org.traincontrol.gui.RunGates.Main.class, java.awt.Component.class);
        java.lang.reflect.Method clearAll = Reflect.method(Class.forName("org.traincontrol.gui.autonomyeditor.EditorBulkTools"),
            "clearAllPlacements");
        java.lang.reflect.Method cancel = Reflect.method(LayoutEditor.class, "confirmExit");
        java.lang.reflect.Method unrepaired = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class, "leftUnrepaired",
            String.class, String.class, List.class);
        java.lang.reflect.Method sayAfterRenames = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "sayAfterRenames", java.awt.Component.class, String.class, List.class, String.class);
        List<String> unnamed = new ArrayList<>();

        LanguageFit.assertNothingClipped("popups", LanguageFit.everyLanguage(language ->
        {
            List<String> found = new ArrayList<>();

            found.addAll(popup("popup-sync-failed", language, m -> Answering.pressAt(1), null,
                later(() -> syncRetry.invoke(railway.ui, railway.ui, null, (Runnable) () -> { })), null));
            found.addAll(popup("popup-sync-failed-exception", language, m -> Answering.pressAt(1), null,
                later(() -> syncRetry.invoke(railway.ui, railway.ui, "java.io.FileNotFoundException: " + PATH
                    + " (The process cannot access the file because it is being used by another process)",
                    (Runnable) () -> { })), null));
            found.addAll(popup("popup-about", language, m -> null, null, () ->
            {
                Components.press((javax.swing.AbstractButton) Reflect.get(TrainControlUI.class, railway.ui, "aboutMenuItem"));

                return null;
            }, null));
            found.addAll(popup("popup-update", language, m -> Answering.pressAt(0), null,
                later(() -> org.traincontrol.gui.app.UpdateFlow.askAboutTheUpdate(railway.ui, "9.9.9", "3.1.0", true)), null));
            found.addAll(popup("popup-backup", language, m -> Answering.pressAt(1), null,
                later(() -> backupAsks.invoke(new org.traincontrol.gui.app.BackupAction(railway.ui, null),
                    I18n.t("ui.askBackupIncludeCentralStationLayout"))), null));
            found.addAll(popup("popup-restore-refused", language, m -> null, notAnArchive,
                later(() -> { new org.traincontrol.gui.app.RestoreAction(railway.ui).restoreFromBackup(); return null; }), null));
            found.addAll(popup("popup-csv-nothing", language, m -> null, csv, later(() -> csvDoor.invoke(null, railway.ui, railway.ui)),
                null));
            found.addAll(popup("popup-rename-setup-not-updated", language, m -> Answering.pressAt(1), null, later(() ->
            {
                List<String> left = java.util.Arrays.asList("Main", "Weekend timetable");
                // The door says only files its record still lists as lacking the rename
                new org.traincontrol.automationui.AutonomyCompanionStore(new File(railway.ui.localLayoutPath())).repairs().lacks(
                    (org.traincontrol.automationui.SetupRepairs.Lacking) Reflect.get(
                    org.traincontrol.gui.autonomy.AutonomyLifecycle.class, railway.ui.autonomyLifecycle(), "lacking"), left,
                    "BR 103 137-6", "BR 103 137-6 Rheingold");
                unrepaired.invoke(railway.ui.autonomyLifecycle(), "BR 103 137-6", "BR 103 137-6 Rheingold", left);
                return sayAfterRenames.invoke(railway.ui.autonomyLifecycle(), railway.ui, null, Collections.emptyList(),
                    I18n.t("sync.ui.title"));
            }), null));
            FrozenEditor.putBack(railway.ui, railway.session, railway.asOpened);

            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                Object panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
                List<String> asked = new ArrayList<>();

                found.addAll(popup("popup-editor-open", language, m -> null, null,
                    later(() -> railway.ui.refuseWhileEditorOpen(railway.ui)), null));
                found.addAll(popup("popup-no-link-while-editing", language, m -> null, null,
                    later(() -> linkRefused.invoke(null, railway.ui, railway.ui)), null));
                found.addAll(popup("popup-clear-all", language, m -> Answering.press(AskingWindows.YES), null,
                    later(() -> clearAll.invoke(Reflect.get(org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.class, panel, "bulk"))), null));

                Components.settle();

                found.addAll(popup("popup-discard", language, m -> Answering.press(AskingWindows.YES), null,
                    later(() -> cancel.invoke(editor)), asked));

                assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 20000), "Cancel did not close the editor");

                String plain = I18n.t("autosetup.ui.confirmExitWithoutSaving");

                if (asked.isEmpty() || !asked.get(0).startsWith(plain) || asked.get(0).length() <= plain.length())
                {
                    unnamed.add(language + ": " + asked);
                }
            }
            finally
            {
                FrozenEditor.dispose(editor);
                FrozenEditor.putBack(railway.ui, railway.session, railway.asOpened);
            }

            return found;
        }));

        assertTrue(unnamed.isEmpty(), "the Cancel question named no train, so the question that names them was not "
            + "measured: " + unnamed);
    }

    /**
     * The autonomy setup's refusals and the exit's question fit in every language (OB-537): with OK alone, a damaged
     * configuration named by its long path at Save, a setup from a newer TrainControl at the Sync and a layout folder
     * that is gone at Save; with Retry, a held file at the Sync and a folder held since the start at Save; and the
     * exit's question about renames left unwritten, for a folder that is gone and for a held file.
     *
     * MUTATION: in English, make `loc.ui.editSetupNotWritten` and `sync.ui.setupNotWritten` HTML, which is not wrapped,
     * and `ui.exitAnyway` 400 characters long; and this fails for each popup.
     */
    @Test(timeOut = 300000)
    public void testTheSetupRefusalsAndTheExitQuestionFitInEveryLanguage() throws Exception
    {
        java.lang.reflect.Method writeRenamesBeforeExit = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "writeRenamesBeforeExit", java.awt.Component.class, boolean.class);
        File layout = new File(railway.ui.localLayoutPath());
        File away = new File(layout.getPath() + "-away");
        File setup = new File(layout, "config/autonomy/setup.json");
        File damaged = new File(layout, "config/autonomy/configuration-Weekend timetable with the Rheingold.json");
        File held = new File(layout, "config/autonomy/configuration-" + railway.session.getStore().getActiveConfiguration()
            + ".json");
        byte[] asSaved = java.nio.file.Files.readAllBytes(setup.toPath());
        List<String> unsaid = new ArrayList<>();

        assertTrue(held.isFile(), "precondition: no file for the active configuration: " + held);

        LanguageFit.assertNothingClipped("setup refusals", LanguageFit.everyLanguage(language ->
        {
            List<String> found = new ArrayList<>();

            List<String> exits = new ArrayList<>();
            found.addAll(popup("popup-exit-renames", language, m -> Answering.pressAt(1), null, later(() ->
            {
                // Only a layout folder out of reach, so the exit's retry writes nothing and asks
                forgetLacking();
                new org.traincontrol.automationui.AutonomyCompanionStore(new File(files, "Modellbahn-Wohnzimmer")).repairs().lacks(
                    lacking(), java.util.Arrays.asList("Main", "Weekend timetable"), "BR 103 137-6",
                    "BR 103 137-6 Rheingold");
                return writeRenamesBeforeExit.invoke(railway.ui.autonomyLifecycle(), railway.ui, true);
            }), exits));
            forgetLacking();

            try (AutoCloseable holding = holding(held))
            {
                found.addAll(popup("popup-exit-renames-held", language, m -> Answering.pressAt(1), null, later(() ->
                {
                    new org.traincontrol.automationui.AutonomyCompanionStore(layout).repairs().lacks(lacking(),
                        java.util.Arrays.asList(railway.session.getStore().getActiveConfiguration()), "BR 103 137-6",
                        "BR 103 137-6 Rheingold");
                    return writeRenamesBeforeExit.invoke(railway.ui.autonomyLifecycle(), railway.ui, true);
                }), exits));
            }
            finally
            {
                forgetLacking();
            }

            if (exits.size() != 2 || !exits.get(0).contains(I18n.t("ui.exitRenamesFolderGone"))
                || !exits.get(1).contains(I18n.t("ui.exitRenamesNotWritten")))
            {
                unsaid.add("the exit's questions in " + language + ": " + exits);
            }

            try
            {
                built(null);
                java.nio.file.Files.write(damaged.toPath(), "{ \"name\": \"Weekend timetable with the Rheingold\", "
                    .getBytes("UTF-8"));
                found.addAll(refusal("popup-setup-damaged", language, false, I18n.f("autosetup.ui.fixUnreadable",
                    damaged.getPath()), unsaid));
                assertTrue(damaged.delete(), "the damaged file could not be removed");
                // The damaged file's record would otherwise ride along into the next refusal
                forgetLacking();
                java.nio.file.Files.write(setup.toPath(), new org.json.JSONObject(new String(asSaved, "UTF-8"))
                    .put("version", 999).toString(2).getBytes("UTF-8"));
                found.addAll(refusal("popup-setup-newer", language, true, I18n.t("autosetup.ui.errorCompanionVersion"),
                    unsaid));
            }
            finally
            {
                damaged.delete();
                java.nio.file.Files.write(setup.toPath(), asSaved);
                built(railway.session);
                forgetLacking();
            }

            try (AutoCloseable holding = holding(held))
            {
                found.addAll(refusal("popup-setup-held", language, true, I18n.t("autosetup.ui.fixHeldFiles"), unsaid));
            }

            assertTrue(layout.renameTo(away), "precondition: the layout folder could not be taken away");

            try
            {
                found.addAll(refusal("popup-setup-gone", language, false, I18n.t("autosetup.ui.folderNotFound"), unsaid));
                // Held since the start: the read the refusal makes first finds it still away
                Reflect.set(org.traincontrol.marklin.MarklinControlStation.class, railway.model, "layoutFolderHeld",
                    railway.ui.localLayoutPath());
                found.addAll(refusal("popup-setup-held-folder", language, false, I18n.t("autosetup.ui.fixFolderHeld"),
                    unsaid));
            }
            finally
            {
                for (String field : new String[] {"layoutFolderHeld", "layoutFolderUnread"})
                {
                    Reflect.set(org.traincontrol.marklin.MarklinControlStation.class, railway.model, field, null);
                }
                assertTrue(away.renameTo(layout), "the layout folder could not be put back");
                forgetLacking();
            }

            return found;
        }));

        assertTrue(unsaid.isEmpty(), "a refusal did not say why, so another popup was measured: " + unsaid);
    }

    /**
     * Holds a setup file so no write of the setup gets through: open on Windows, where that refuses one; elsewhere an
     * open file does not, so its folder is made read-only, which refuses the same writes with the same popup.
     */
    private static AutoCloseable holding(File file) throws Exception
    {
        if (System.getProperty("os.name", "").startsWith("Windows")) return new java.io.RandomAccessFile(file, "r");
        File folder = file.getParentFile();
        AutoCloseable freed = () -> folder.setWritable(true);
        if (folder.setWritable(false) && !java.nio.file.Files.isWritable(folder.toPath())) return freed;
        freed.close();
        throw new AssertionError("precondition: the setup folder could not be made read-only: " + folder);
    }

    /**
     * Measures the refusal the setup check shows (worded for a sync when `sync`) and answers its last button; adds to
     * `unsaid` what it said unless it was one popup ending with `why`.
     */
    private static List<String> refusal(String window, String language, boolean sync, String why, List<String> unsaid)
        throws Exception
    {
        java.lang.reflect.Method takes = Reflect.method(org.traincontrol.gui.autonomy.AutonomyLifecycle.class,
            "setupTakesLocomotiveEdits", java.awt.Component.class, boolean.class);
        List<String> asked = new ArrayList<>();
        int last = why.equals(I18n.t("autosetup.ui.fixHeldFiles")) || why.equals(I18n.t("autosetup.ui.fixFolderHeld"))
            ? 1 : 0;
        List<String> found = popup(window, language, m -> Answering.pressAt(last), null, later(() -> takes.invoke(
            railway.ui.autonomyLifecycle(), railway.ui, sync)), asked);

        if (asked.size() != 1 || !asked.get(0).endsWith(why)) unsaid.add(window + " in " + language + ": " + asked);

        return found;
    }

    /** The record of what the setup's files still lack. */
    private static org.traincontrol.automationui.SetupRepairs.Lacking lacking() throws Exception
    {
        return (org.traincontrol.automationui.SetupRepairs.Lacking) Reflect.get(
            org.traincontrol.gui.autonomy.AutonomyLifecycle.class, railway.ui.autonomyLifecycle(), "lacking");
    }

    /** Empties that record, as a refusal or the exit's question can leave it. */
    private static void forgetLacking() throws Exception
    {
        for (String map : new String[] {"files", "folders"}) ((Map<?, ?>) Reflect.get(
            org.traincontrol.automationui.SetupRepairs.Lacking.class, lacking(), map)).clear();
    }

    /** Sets the setup built this run, null for none, as the check finds it. */
    private static void built(org.traincontrol.automationui.AutonomySession session)
    {
        Components.onTheEventThread(() ->
        {
            Reflect.setRun(railway.ui, "autonomySession", session);
            return null;
        });
    }

    /**
     * The manual Sync's table and its longer finishing message fit in every language: the linked headings, a by-hand
     * row, a grayed rename, an address that collides, and the counts the message adds (FR-249).
     *
     * MUTATION: in `ChoiceTable.link`, fix a heading's preferred size at 20 by 20 pixels, and this fails in every language.
     */
    @Test(timeOut = 300000)
    public void testTheSyncTableAndItsMessageFitInEveryLanguage() throws Exception
    {
        MarklinLocomotive asked = new MarklinLocomotive(railway.model, 23, Locomotive.decoderType.MM2, "BR 218");
        MarklinLocomotive holder = new MarklinLocomotive(railway.model, 24, Locomotive.decoderType.MM2, "BR 218 007");
        MarklinLocomotive other = new MarklinLocomotive(railway.model, 25, Locomotive.decoderType.MM2, "BR 103");
        MarklinLocomotive mover = new MarklinLocomotive(railway.model, 26, Locomotive.decoderType.MM2, "BR 218 old");
        Map<Integer, List<MarklinLocomotive>> held = new HashMap<>();
        for (MarklinLocomotive l : new MarklinLocomotive[] {asked, holder, other, mover})
            held.put(l.getIntUID(), Collections.singletonList(l));

        LanguageFit.assertNothingClipped("sync table", LanguageFit.everyLanguage(language ->
        {
            List<String> found = Collections.synchronizedList(new ArrayList<>());
            // By hand; a rename grayed; an address held here; a rename onto a held name, Apply picked, saying what it deletes
            List<RenameProposals.Row> rows = java.util.Arrays.asList(new RenameProposals.Row(asked, holder.getName(),
                25, null, null, holder, null, asked.getIntUID(), other.getIntUID()), new RenameProposals.Row(other,
                holder.getName(), null, I18n.f("sync.ui.whyListedTwice", other.getName(), holder.getName()), null,
                holder, null, other.getIntUID(), other.getIntUID()), new RenameProposals.Row(holder, null, 23, null,
                null, null, null, holder.getIntUID(), asked.getIntUID()), new RenameProposals.Row(mover, holder.getName(),
                null, null, null, holder, null, mover.getIntUID(), mover.getIntUID()));
            RenameProposals proposals = new RenameProposals(new ArrayList<>(), 0, rows, held, false);

            try (SyncTable table = SyncTable.canceling(t ->
            {
                int[] seen = {0};
                t.in(mover.getName(), "RENAME", javax.swing.AbstractButton.class).doClick();
                for (String each : LanguageFit.measurePopup(LEDGER, "popup-sync-table", language, t.dialog, seen))
                    found.add("popup-sync-table: " + each);
            }))
            {
                SwingUtilities.invokeLater(() -> SyncDifferencesWindow.ask(railway.ui, proposals, null));
                assertTrue(Components.waitFor(() -> !table.shown().isEmpty(), 15000), "the Sync table showed nothing in "
                    + language);
                Components.settle();
            }
            found.addAll(popup("popup-sync-done", language, m -> null, null, later(() ->
            {
                JOptionPane.showMessageDialog(railway.ui, ManualSync.syncSummary(12, 2, true,
                    "C:\\Users\\Railway\\Documents\\TrainControl\\Main Layout",
                    "C:\\Users\\Railway\\Documents\\TrainControl\\Main Layout", 3, 2, 4, 1, 5, 0, 2));
                return null;
            }), null));
            // The crop's Central Station picture unread, as `LocomotiveIconActions` says it
            found.addAll(popup("popup-crop-unread", language, m -> null, null, later(() ->
            {
                JOptionPane.showMessageDialog(railway.ui, I18n.t("loc.ui.errorStationPictureUnread"),
                    I18n.t("loc.ui.cropTitle"), JOptionPane.ERROR_MESSAGE);
                return null;
            }), null));
            return found;
        }));
    }

    /**
     * The CSV import's possible-duplicates table fits in every language: its headings, a row's gray "(can't apply)" and the
     * one a Merge or Replace puts on the row that wanted the same locomotive (FR-249).  Then again over a main window just
     * as wide as the popup was over the whole screen: the popup keeps that width and its table scrolls nothing sideways,
     * whatever the window's frame measures on this Java and scale.
     *
     * MUTATION: in `ChoiceTable.link`, fix a heading's preferred size at 20 by 20 pixels, and this fails in every language;
     * in `LocomotiveCsvImport`, take 18 more pixels off the room, and the table scrolls in the window as wide as the popup.
     */
    @Test(timeOut = 600000)
    public void testTheCsvDuplicatesTableFitsInEveryLanguage() throws Exception
    {
        Locomotive held = railway.model.getLocomotives().stream().filter(l -> !l.hasLinkedLocomotives()
            && l.getDecoderType() != Locomotive.decoderType.MULTI_UNIT).findFirst().get();
        // Ten columns, as each row has: with an eleventh in the heading every row is unreadable and no table shows
        String row = ",,{0},{1},0,0:00:00,0,0,,\n";
        File csv = new File(files, "duplicates.csv");

        java.nio.file.Files.write(csv.toPath(), ("Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,"
            + "Start Year,End Year,RailwayName,Notes\n" + "Fit first" + row + "Fit second" + row).replace("{0}",
            held.getDecoderType().name()).replace("{1}", String.valueOf(held.getAddress())).getBytes("UTF-8"));

        java.lang.reflect.Method csvDoor = Reflect.method(Class.forName("org.traincontrol.gui.locomotive.LocomotiveCsvImport"), "open",
            Class.forName("org.traincontrol.gui.locomotive.LocomotiveCsvImport$Main"), java.awt.Component.class);
        Callable<Object> door = later(() -> csvDoor.invoke(null, railway.ui, railway.ui));
        int screen = Components.onTheEventThread(() -> railway.ui.getGraphicsConfiguration().getBounds().width);

        LanguageFit.assertNothingClipped("csv duplicates", LanguageFit.everyLanguage(language ->
        {
            int[] natural = {0};
            List<String> found = Collections.synchronizedList(new ArrayList<>(atWidth(screen, () -> popup(
                "popup-csv-duplicates", language, m -> Answering.pressAt(1), csv, door, null, dialog ->
            {
                Components.all(dialog, javax.swing.AbstractButton.class, b -> "Fit first:REPLACE".equals(b.getName())
                    && b.isEnabled()).forEach(javax.swing.AbstractButton::doClick);
                if (!Components.all(dialog, ChoiceTable.class, t -> true).isEmpty()) natural[0] = dialog.getWidth();
            }))));
            assertTrue(natural[0] > 0, "precondition: the import showed no duplicates table in " + language);

            found.addAll(atWidth(natural[0], () -> popup("popup-csv-duplicates-exact", language, m -> Answering.pressAt(1),
                csv, door, null, dialog ->
            {
                if (dialog.getWidth() != natural[0]) found.add("popup-csv-duplicates-exact: the popup is "
                    + dialog.getWidth() + " px over a main window of " + natural[0] + " px, its width over the screen");
                for (ChoiceTable table : Components.all(dialog, ChoiceTable.class, t -> t.getHorizontalScrollBar().isVisible()))
                    found.add("popup-csv-duplicates-exact: the table scrolls sideways, " + table.getViewport().getWidth()
                        + " of its " + table.getViewport().getView().getWidth() + " px show, in a main window of "
                        + natural[0] + " px");
            })));
            return found;
        }));
    }

    /** Runs `work` with the main window shown `width` px wide (narrower than its least, if need be), then puts it back. */
    private static <T> T atWidth(int width, Callable<T> work) throws Exception
    {
        java.awt.Rectangle was = Components.onTheEventThread(() -> railway.ui.getBounds());
        java.awt.Dimension least = Components.onTheEventThread(() -> railway.ui.getMinimumSize());
        boolean shown = Components.onTheEventThread(() -> railway.ui.isVisible());
        try
        {
            Components.onTheEventThread(() ->
            {
                railway.ui.setMinimumSize(new java.awt.Dimension(300, 300));
                railway.ui.setSize(width, was.height);
                railway.ui.setVisible(true);
                return null;
            });
            assertEquals((int) Components.onTheEventThread(() -> railway.ui.getWidth()), width,
                "precondition: the main window did not take the width");
            return work.call();
        }
        finally
        {
            Components.onTheEventThread(() ->
            {
                railway.ui.setMinimumSize(least);
                railway.ui.setBounds(was);
                railway.ui.setVisible(shown);
                return null;
            });
        }
    }

    /**
     * The right-click menus 3.1.0 added or changed fit the menu bar's rule in every language: the diagram's menu over a
     * train and over an empty station, the locomotive key's menu and the locomotive menu (FR-281).
     *
     * MUTATION: give an item of `DiagramAutonomyContextMenu` a preferred width of 2000 pixels, and this fails.
     */
    @Test(timeOut = 240000)
    public void testTheRightClickMenusFitInEveryLanguage() throws Exception
    {
        FrozenEditor.putBack(railway.ui, railway.session, railway.asOpened);

        TileKey train = squareWhere(true);
        TileKey empty = squareWhere(false);
        org.traincontrol.base.Locomotive loc = railway.model.getLocByName(railway.session.lengths().trainsWhereTheyStand().get(train));
        javax.swing.JButton key = SettingsWindow.showOnKeyA(railway.ui, loc);
        int ceiling = Components.onTheEventThread(() -> LanguageFit.menuCeiling(railway.ui));

        LanguageFit.assertNothingClipped("right-click-menus", LanguageFit.everyLanguage(language ->
        {
            List<String> found = new ArrayList<>();

            for (TileKey square : new TileKey[] {train, empty})
            {
                JPopupMenu menu = StationDoors.diagramMenu(railway.ui, square);

                assertFalse(Components.onTheEventThread(() -> LanguageFit.popupMenu(menu, "of the diagram at " + square,
                    ceiling, found)).isEmpty(), "the diagram's menu at " + square + " says nothing");
            }

            JPopupMenu keyMenu = SettingsWindow.rightClickKey(key);

            try
            {
                assertNotNull(keyMenu, "the key's right-click menu did not open");
                assertFalse(Components.onTheEventThread(() -> LanguageFit.popupMenu(keyMenu, "of the locomotive key",
                    ceiling, found)).isEmpty(), "the key's menu says nothing");
            }
            finally
            {
                Mouse.closeMenus();
            }

            // The locomotive menu (FR-281), from the name
            JPopupMenu locMenu = Mouse.rightClick((java.awt.Component) support.Reflect.get(TrainControlUI.class, railway.ui,
                "ActiveLocLabel"), 8000);

            try
            {
                assertNotNull(locMenu, "the locomotive's right-click menu did not open");
                assertFalse(Components.onTheEventThread(() -> LanguageFit.popupMenu(locMenu, "of the locomotive", ceiling,
                    found)).isEmpty(), "the locomotive menu says nothing");
            }
            finally
            {
                Mouse.closeMenus();
            }

            return found;
        }));
    }

    /**
     * Shows the popup `door` makes, measures it as it stands and answers it by `rule` (picking `file` in a file chooser,
     * when given); returns what does not fit, and adds what it said to `asked` when given.
     */
    private static List<String> popup(String window, String language, Function<String, Answering.Answer> rule, File file,
        Callable<?> door, List<String> asked) throws Exception
    {
        return popup(window, language, rule, file, door, asked, d -> { });
    }

    /** The same, running `first` on the event thread as the popup appears, before it is measured. */
    private static List<String> popup(String window, String language, Function<String, Answering.Answer> rule, File file,
        Callable<?> door, List<String> asked, java.util.function.Consumer<javax.swing.JDialog> first) throws Exception
    {
        List<String> found = Collections.synchronizedList(new ArrayList<>());
        int[] count = {0};

        try (Answering answering = Answering.start(rule).choosing(file).looking(dialog ->
        {
            String id = window + (++count[0] > 1 ? "-" + count[0] : "");
            int[] seen = {0};

            first.accept(dialog);

            for (String each : LanguageFit.measurePopup(LEDGER, id, language, dialog, seen)) found.add(id + ": " + each);

            if (seen[0] == 0) found.add(id + ": nothing with text was measured, so the dialog was not laid out");

            int cap = com.formdev.flatlaf.util.UIScale.scale(CAP);

            for (javax.swing.JLabel line : Components.all(dialog, javax.swing.JLabel.class,
                l -> "OptionPane.label".equals(l.getName()) && l.getPreferredSize().width > cap))
            {
                found.add(id + ": \"" + line.getText() + "\" is " + line.getPreferredSize().width + " px, over the "
                    + cap + " px cap");
            }
        }))
        {
            door.call();

            assertTrue(answering.awaitAsked(1, 15000), window + " showed nothing in " + language);

            Components.settle();

            if (asked != null) asked.addAll(answering.asked());
        }

        assertEquals(count[0] > 0, true, window + " was asked but never measured");

        return found;
    }

    /** The lines a popup's text is laid out on, one label each. */
    private static List<String> linesOf(javax.swing.JOptionPane pane)
    {
        List<String> lines = new ArrayList<>();

        for (javax.swing.JLabel line : Components.all(pane, javax.swing.JLabel.class,
            l -> "OptionPane.label".equals(l.getName()))) lines.add(line.getText());

        return lines;
    }

    /** A door that does this on the event thread later, as a click does, so its modal dialog does not hold the caller. */
    private static Callable<Object> later(Callable<?> work)
    {
        return () ->
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    work.call();
                }
                catch (Exception e)
                {
                    throw new IllegalStateException(e);
                }
            });

            return null;
        };
    }

    /** What the rule finds in a question holding one label fixed at 80 pixels wide. */
    private static List<String> questionHolding(String text) throws Exception
    {
        javax.swing.JLabel label = new javax.swing.JLabel(text);

        label.setPreferredSize(new java.awt.Dimension(80, 20));

        List<String> found = Collections.synchronizedList(new ArrayList<>());

        try (Answering answering = Answering.start(m -> null).looking(dialog ->
            found.addAll(LanguageFit.measurePopup(null, "control", "en", dialog, new int[1]))))
        {
            SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(null, label));

            assertTrue(answering.awaitAsked(1, 15000), "the question was not shown");

            Components.settle();
        }

        return found;
    }

    /** What the rule finds in a window holding a one-column table 100 pixels wide under this heading. */
    private static List<String> tableHeaded(String heading)
    {
        return Components.onTheEventThread(() ->
        {
            javax.swing.JFrame frame = new javax.swing.JFrame();

            try
            {
                javax.swing.JTable table = new javax.swing.JTable(new Object[1][1], new Object[] {heading});

                table.setAutoResizeMode(javax.swing.JTable.AUTO_RESIZE_OFF);
                table.getColumnModel().getColumn(0).setPreferredWidth(100);
                table.getColumnModel().getColumn(0).setWidth(100);

                frame.getContentPane().add(new javax.swing.JScrollPane(table));
                frame.pack();
                frame.setSize(300, 200);
                frame.validate();

                return LanguageFit.measure(null, "control-table", "en", frame, new int[1]);
            }
            finally
            {
                frame.dispose();
            }
        });
    }

    /** A station on the page with the setup's own train on it, or an empty one. */
    private static TileKey squareWhere(boolean withATrain)
    {
        for (TileKey each : railway.session.getReducer().getPoints().keySet())
        {
            if (!PAGE.equals(each.getPage()) || !railway.session.getStore().isStation(each)) continue;

            String standing = railway.session.trains().getLocomotiveNameAt(each);

            if (withATrain ? standing != null && standing.equals(railway.session.lengths().trainsWhereTheyStand().get(each))
                : standing == null) return each;
        }

        throw new AssertionError("precondition: no station " + (withATrain ? "with" : "without") + " a train on " + PAGE);
    }
}
