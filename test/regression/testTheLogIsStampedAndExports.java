package regression;

import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.app.LogPanel;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.Packets;
import support.Questions;
import support.Railway;
import support.SandboxedWindow;

/**
 * The main window's log starts each entry with the time it was logged at, and File > Export Log saves the log as it
 * shows (FR-051).  Driven as the operator drives it: the line logged, the menu item pressed, the file chosen.
 */
public class testTheLogIsStampedAndExports
{
    private static final DateTimeFormatter HMS = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** The entry in the log, its stamp the first group. */
    private static Matcher stamped(String text, String entry)
    {
        return Pattern.compile("(?m)^(\\d\\d:\\d\\d:\\d\\d) " + Pattern.quote(entry) + "$").matcher(text);
    }

    /**
     * A logged line starts with the time it was logged at, however late the window shows it.
     *
     * MUTATION: in `LogPanel.log`, the stamp is read inside the event-thread task instead of before it, or the
     * message goes in without it, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheStampIsWhenItWasLoggedNotWhenItWasShown() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            final String[] around = Components.withTheEventThreadHeld(() -> null, () ->
            {
                String before = HMS.format(LocalTime.now());

                ui.log("FR051 late");

                String after = HMS.format(LocalTime.now());

                // The event thread stays held until the clock has moved past the logging's second, then shows the line
                long loggedBy = System.currentTimeMillis();

                assertTrue(Components.waitFor(() -> System.currentTimeMillis() >= loggedBy + 2200, 30000),
                    "precondition: the clock did not move on");

                return new String[] {before, after};
            });

            Matcher line = stamped(MainWindow.logText(ui), "FR051 late");

            assertTrue(line.find(), "the late line has no stamp");

            assertTrue(line.group(1).equals(around[0]) || line.group(1).equals(around[1]),
                "the stamp " + line.group(1) + " is when the line was shown, not when it was logged (" + around[0] + ")");
        });
    }

    /**
     * MUTATION: every line of a multi-line entry gets its own stamp, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAnEntryOfSeveralLinesHasOneStampOnItsFirstLine() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            ui.log("FR051 first\nFR051 second\nFR051 third");

            String text = MainWindow.logText(ui);

            assertTrue(Pattern.compile("(?m)^\\d\\d:\\d\\d:\\d\\d FR051 first$").matcher(text).find(),
                "the first line of the entry has no stamp");

            assertTrue(text.contains("\nFR051 second\nFR051 third\n"),
                "the later lines of the entry are not plain: " + text.substring(0, Math.min(300, text.length())));

            assertFalse(Pattern.compile("(?m)^\\d\\d:\\d\\d:\\d\\d FR051 (second|third)").matcher(text).find(),
                "a later line of the entry carries a stamp");
        });
    }

    /**
     * In the Log tab a warning shows the yellow triangle beside its line, an error the red one and a notice none,
     * however it reached the log: the window, the model, a key the model logs, an exception, a task's uncaught error
     * (FR-190).  The text keeps
     * no mark, and Export Log saves exactly it.
     *
     * MUTATION: in `MarklinControlStation.logf`, `Level.INFO` for `I18n.levelOf(key)`; or in its `log(Exception)`
     * or `THREAD_ERRORS`, `Level.INFO` for `Level.SEVERE`; or `TrainControlUI.log(String, Level)` passes `Level.INFO`;
     * or its `log(String)` passes `Level.SEVERE`; or in `powerOffOverload`'s, `databaseBadDataFile`'s or `MarklinRoute.setDelay`'s
     * `logf`, drop the level.
     */
    @Test(timeOut = 180000)
    public void testWarningsAndErrorsShowTheirTriangles() throws Exception
    {
        // The window its station logs to, as the application builds it
        try (Railway railway = Railway.open("live-snapshot"))
        {
            final TrainControlUI ui = railway.ui;
            final MarklinControlStation model = railway.model;

            IllegalStateException failure = new IllegalStateException("FR190 uncaught");
            String[] entries = {"FR190 notice", "FR190 model notice", I18n.f("layout.warnPowerNotConfirmed", "FR190"),
                I18n.f("ui.errorSavingUiState", "FR190"), "FR190 exception",
                I18n.f("error.uncaughtInThread", "fr190-task", failure), I18n.f("log.powerOffOverload", 3),
                I18n.t("log.databaseBadDataFile"), I18n.f("route.keyNotFound", 999)};

            ui.log(entries[0]);
            model.log(entries[1]);
            model.logf("layout.warnPowerNotConfirmed", "FR190");
            model.logf("ui.errorSavingUiState", "FR190");
            model.log(new Exception(entries[4]));
            MarklinControlStation.THREAD_ERRORS.uncaughtException(new Thread("fr190-task"), failure);

            // A station's own failure lines pass their level by hand: a short circuit (warning, on the station's
            // thread) and a data file that is not a database (error)
            model.receiveMessage(Packets.overload(3));

            // And a route asked to delay a command it does not have (error)
            new MarklinRoute(model, "FR190 route", 0).setDelay(999, 1);

            File notADatabase = File.createTempFile("fr190", ".data");

            try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(notADatabase)))
            {
                out.writeObject("not a list");
            }

            model.restoreState(notADatabase.getPath());
            assertTrue(notADatabase.delete(), "the scratch file stayed");
            model.restoreState(notADatabase.getPath());

            assertTrue(Components.waitFor(() -> MainWindow.logText(ui).contains(entries[6]), 5000),
                "the short circuit was not logged");

            String shown = MainWindow.logText(ui);

            for (String entry : entries) assertTrue(stamped(shown, entry).find(), "not shown plain: " + entry);

            assertEquals(Components.onTheEventThread(() -> marks(ui, shown, entries)), "--YRRRYRR",
                "the marks beside notice, model notice, warning, error, exception, uncaught error, short circuit, bad data file, missing route command");

            exportedAsShown(ui, shown, new File(temporaryFolder(), "marked-log.txt"));
        }
    }

    /**
     * An uncaught error on a thread of any kind is in the log once, not again for each like it that follows within a
     * second, and an error that drawing the log brings with each line does not go round for ever (OB-792).
     *
     * MUTATION: in `MarklinControlStation.THREAD_ERRORS`, log whether it comes again or not, or go by the kind alone.
     */
    @Test(timeOut = 180000)
    public void testAnUncaughtErrorIsLoggedOnceNotForEver() throws Exception
    {
        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();

        try (Railway railway = Railway.open("live-snapshot"))
        {
            Thread.setDefaultUncaughtExceptionHandler(MarklinControlStation.THREAD_ERRORS);

            for (int i = 0; i < 100; i++)
            {
                final int nth = i;
                Thread worker = new Thread(() -> { throw new UnsupportedOperationException("OB792 worker " + nth); });

                worker.start();
                worker.join();
            }

            assertTrue(Components.waitFor(() -> MainWindow.logText(railway.ui).contains("OB792 worker 0"), 5000),
                "a background thread's error is not in the log");
            Components.settle();
            assertFalse(MainWindow.logText(railway.ui).contains("OB792 worker 99"), "a hundred of one error are logged");

            Thread elsewhere = new Thread(() -> { throw new UnsupportedOperationException("OB792 elsewhere"); });

            elsewhere.start();
            assertTrue(Components.waitFor(() -> MainWindow.logText(railway.ui).contains("OB792 elsewhere"), 5000),
                "the same kind of error from another place, right after, is not in the log");

            final java.util.concurrent.atomic.AtomicInteger drawn = new java.util.concurrent.atomic.AtomicInteger();
            final JTextArea area = Components.all(MainWindow.log(railway.ui), JTextArea.class, null).get(0);
            final DocumentListener broken = new DocumentListener()
            {
                @Override
                public void insertUpdate(DocumentEvent e)
                {
                    throw new IllegalStateException("OB792 drawing " + drawn.incrementAndGet());
                }

                @Override
                public void removeUpdate(DocumentEvent e)
                {
                }

                @Override
                public void changedUpdate(DocumentEvent e)
                {
                }
            };

            SwingUtilities.invokeAndWait(() -> area.getDocument().addDocumentListener(broken));
            railway.ui.log("OB792 a line");

            // The time an endless round would take to pass any count
            Components.waitFor(() -> drawn.get() > 100, 1500);
            SwingUtilities.invokeAndWait(() -> area.getDocument().removeDocumentListener(broken));
            assertTrue(drawn.get() > 0 && drawn.get() <= 5, drawn + " errors from drawing the log, each bringing the next");
        }
        finally
        {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    /**
     * A normal simulated start shows no triangle on a line it is expected to print: a simulation's first sync fails by
     * design.  The data-driven "Failed to load image" and the simulation-mode warning keep theirs (FR-190).
     *
     * MUTATION: in `MarklinControlStation`, `unlessSimulating` returns its argument, and this fails.
     */
    @Test(timeOut = 180000)
    public void testASimulatedStartShowsNoTriangleOnItsOwnLines() throws Exception
    {
        try (Railway railway = Railway.open("live-snapshot"))
        {
            final TrainControlUI ui = railway.ui;

            String shown = MainWindow.logText(ui);
            List<String> entries = new ArrayList<>();
            Matcher line = Pattern.compile("(?m)^\\d\\d:\\d\\d:\\d\\d (.*)$").matcher(shown);

            while (line.find()) entries.add(line.group(1));

            String marks = Components.onTheEventThread(() -> marks(ui, shown, entries.toArray(new String[0])));
            StringBuilder marked = new StringBuilder();

            for (int i = 0; i < entries.size(); i++)
            {
                String entry = entries.get(i);

                if (marks.charAt(i) != '-' && !entry.startsWith("Failed to load image")
                    && !entry.equals(I18n.t("autolayout.warningSimulationModeEnabled"))) marked.append(marks.charAt(i)).append(' ').append(entry).append('|');
            }

            assertEquals(marked.toString(), "", "start-up lines that show a triangle");
        }
    }

    /**
     * The mark painted beside each entry's line in the shown Log tab: Y for the yellow triangle, R for the red, - for
     * none; event thread.
     */
    private static String marks(TrainControlUI ui, String shown, String[] entries) throws Exception
    {
        LogPanel log = MainWindow.log(ui);

        Components.select(log);
        ui.validate();

        JTextArea area = Components.find(log, JTextArea.class, null);
        Component gutter = ((JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, area)).getRowHeader().getView();
        StringBuilder said = new StringBuilder();

        for (String entry : entries)
        {
            Matcher at = stamped(shown, entry);
            at.find();

            Rectangle line = area.modelToView(at.start());
            BufferedImage band = new BufferedImage(gutter.getWidth(), line.height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = band.createGraphics();

            g.translate(0, -line.y);
            g.setClip(0, line.y, gutter.getWidth(), line.height);
            gutter.paint(g);
            g.dispose();

            char mark = '-';

            for (int x = 0; x < band.getWidth(); x++)
            {
                for (int y = 0; y < band.getHeight(); y++)
                {
                    int rgb = band.getRGB(x, y) & 0xffffff;

                    // The triangles' fills
                    if (rgb == 0xfabe28) mark = 'Y';
                    if (rgb == 0xd22323) mark = 'R';
                }
            }

            said.append(mark);
        }

        return said.toString();
    }

    /** Cancels the save chooser that has come back after a failed write. */
    private static boolean cancelTheChooserThatCameBack()
    {
        final boolean[] came = new boolean[1];

        return Components.waitFor(() ->
        {
            Questions.inTheQuestion(JFileChooser.class, null, chooser ->
            {
                came[0] = true;
                chooser.cancelSelection();
            });

            return came[0];
        }, 30000);
    }

    /** File > Export Log. */
    private static JMenuItem exportLog(TrainControlUI ui)
    {
        return MainWindow.menuItem(ui, "ui.main.toolbar.file", "ui.main.toolbar.exportLog");
    }

    private static File temporaryFolder() throws Exception
    {
        File folder = Files.createTempDirectory("tc-logexport").toFile();

        folder.deleteOnExit();

        return folder;
    }

    /**
     * MUTATION: `LogExport` saves something other than `logText()` (the text without its stamps, say), or leaves the
     * line separators as LF, or writes no file, and this fails.
     */
    @Test(timeOut = 180000)
    public void testExportLogWritesExactlyTheShownTextToTheChosenFile() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            ui.log("FR051 export one");
            ui.log("FR051 export two\nFR051 export tail");

            final File file = new File(temporaryFolder(), "chosen-log.txt");
            final List<String> asked = exportedAsShown(ui, MainWindow.logText(ui), file);

            assertTrue(MainWindow.logText(ui).contains(I18n.f("ui.infoLogSaved", file.getAbsolutePath())),
                "the log does not say where it was saved");

            assertTrue(asked.isEmpty(), "a message came up on a good save: " + asked);
        });
    }

    /**
     * Presses File > Export Log, chooses this new file, and checks it holds `shown`; the file is gone again after it.  What
     * was asked besides.
     */
    private static List<String> exportedAsShown(TrainControlUI ui, String shown, File file) throws Exception
    {
        try (Answering answering = Answering.start(message -> null).choosing(file))
        {
            Components.press(exportLog(ui));

            assertTrue(Components.waitFor(file::isFile, 60000), "no file was written where the chooser was told to save");

            Components.settle();

            assertEquals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8),
                shown.replace("\n", System.lineSeparator()), "the file is not the log as it showed");

            return answering.asked();
        }
        finally
        {
            file.delete();
        }
    }

    /** What the door said when the chooser was told to save to `target`, which it cannot write. */
    private static String saidWhenWritingFails(TrainControlUI ui, File target) throws Exception
    {
        // A file already there is asked about first (OB-653)
        final int said = target.isFile() ? 2 : 1;

        try (Answering answering = Answering.start(message -> message.equals(I18n.f("ui.confirmReplaceFile",
            target.getName())) ? Answering.press(I18n.t("ui.yes")) : null).choosing(target))
        {
            Components.press(exportLog(ui));

            assertTrue(answering.awaitAsked(said, 60000), "a failed write said nothing: " + answering.asked());

            assertTrue(cancelTheChooserThatCameBack(), "the chooser did not come back for another place");

            Components.settle();

            assertEquals(answering.asked().size(), said, "the failed write was not said once: " + answering.asked());

            return answering.asked().get(said - 1);
        }
    }

    /** The message names the file and gives `reason`, which is more than the path. */
    private static void assertSaysWhy(String said, File target, String reason)
    {
        assertTrue(said.contains(target.getAbsolutePath()), "the message does not name the file: " + said);

        assertTrue(said.contains(reason), "the message gives no plain reason (" + reason + "): " + said);

        assertEquals(said.indexOf(target.getAbsolutePath()), said.lastIndexOf(target.getAbsolutePath()),
            "the message names the file twice: " + said);
    }

    /**
     * MUTATION: `LogExport` swallows the write error, or says `e.getMessage()` (which is only the path for a
     * missing folder), and this fails.
     */
    @Test(timeOut = 180000)
    public void testAMissingFolderIsSaidPlainly() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            File missing = new File(new File(temporaryFolder(), "no-such-folder"), "log.txt");

            assertSaysWhy(saidWhenWritingFails(ui, missing), missing, I18n.t("ui.reasonFolderMissing"));

            assertFalse(missing.exists(), "a file appeared");
        });
    }

    /**
     * MUTATION: as above; for a file the user may not write, `e.getMessage()` is only the path.
     */
    @Test(timeOut = 180000)
    public void testAFileThatMayNotBeWrittenIsSaidPlainly() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            File locked = new File(temporaryFolder(), "locked-log.txt");

            Files.write(locked.toPath(), new byte[] {1});

            assertTrue(locked.setReadOnly(), "precondition: the file cannot be made read-only");

            try
            {
                assertSaysWhy(saidWhenWritingFails(ui, locked), locked, I18n.t("ui.reasonNoPermission"));

                assertEquals(Files.readAllBytes(locked.toPath()).length, 1, "the locked file was changed");
            }
            finally
            {
                locked.setWritable(true);
                locked.delete();
            }
        });
    }

    /**
     * MUTATION: the item is moved out of the File menu or given a tooltip, and this fails.
     */
    @Test(timeOut = 180000)
    public void testExportLogIsInTheFileMenuWithNoTooltip() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            JMenuItem item = MainWindow.part(ui, "exportLogMenuItem");

            assertEquals(((JMenu) ((JPopupMenu) item.getParent()).getInvoker()).getText(), I18n.t("ui.main.toolbar.file"),
                "Export Log is not in the File menu");

            assertEquals(item.getText(), I18n.t("ui.main.toolbar.exportLog"));

            assertNull(item.getToolTipText(), "Export Log has a tooltip");
        });
    }

    /**
     * The File menu reads in four groups with one separator between them, none doubled or at an end (FR-051).
     * MUTATION: `mountRestoreFromBackup` stops calling `arrangeFileMenu`, and Restore lands after Exit.
     */
    @Test(timeOut = 180000)
    public void testTheFileMenuReadsInFourGroups() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            Component[] parts = MainWindow.menu(ui, "ui.main.toolbar.file").getMenuComponents();

            StringBuilder read = new StringBuilder();

            for (Component part : parts)
            {
                read.append(part instanceof JMenuItem ? ((JMenuItem) part).getText() : "---").append('|');
            }

            String[][] groups = {
                {"ui.main.toolbar.changeIP"},
                {"ui.main.toolbar.backupData", "ui.main.toolbar.restoreData"},
                {"ui.main.toolbar.exportLog"},
                {"ui.main.toolbar.exit"}};

            StringBuilder want = new StringBuilder();

            for (int g = 0; g < groups.length; g++)
            {
                if (g > 0) want.append("---|");

                for (String key : groups[g]) want.append(I18n.t(key)).append('|');
            }

            assertEquals(read.toString(), want.toString(), "the File menu is not the four groups, top to bottom");
        });
    }

    /**
     * The Log tab's three boxes hide and show a type of line in the real window (FR-257): unticking `Info` hides a
     * notice and not a warning, and ticking it brings the notice back below the warning logged after it.
     *
     * MUTATION: `LogPanel.shows` answers true, or the boxes are not added to the tab, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheLogTabBoxesHideAType() throws Exception
    {
        try (Railway railway = Railway.open("live-snapshot"))
        {
            final TrainControlUI ui = railway.ui;

            AbstractButton info = Components.withText(MainWindow.log(ui), I18n.t("ui.log.showInfo"));

            assertNotNull(info, "the Log tab has no Info box");

            ui.log("FR257 notice");
            assertTrue(stamped(MainWindow.logText(ui), "FR257 notice").find(), "the notice is not shown to begin with");

            Components.run(info::doClick);
            ui.getModel().logf("layout.warnPowerNotConfirmed", "FR257");

            String warned = I18n.f("layout.warnPowerNotConfirmed", "FR257");

            assertTrue(Components.waitFor(() -> stamped(MainWindow.logText(ui), warned).find(), 5000),
                "the warning is not shown with Info unticked");

            String hidden = MainWindow.logText(ui);

            assertFalse(stamped(hidden, "FR257 notice").find(), "the notice shows with Info unticked");

            Components.run(info::doClick);

            assertTrue(stamped(MainWindow.logText(ui), "FR257 notice").find(), "the notice did not come back");
        }
    }

    /**
     * The Log tab's search box in the real window (FR-285): typing shows only the lines holding the text, case
     * ignored; a matching line arrives as it is logged; Export Log saves just what shows; clearing it shows all again.
     *
     * MUTATION: the search box is not added to the tab, or `LogPanel.shows(Entry)` ignores the search, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheLogSearchFiltersWhatShowsAndIsExported() throws Exception
    {
        try (Railway railway = Railway.open("live-snapshot"))
        {
            final TrainControlUI ui = railway.ui;

            JTextField search = Components.find(MainWindow.log(ui), JTextField.class, null);

            assertNotNull(search, "the search box is not on the tab");

            ui.log("FR285 Alpha one");
            ui.log("FR285 beta");
            MainWindow.logText(ui);
            Components.run(() -> search.setText("fr285 ALPHA"));
            ui.log("FR285 alpha two");
            ui.log("FR285 beta two");

            String shown = MainWindow.logText(ui);

            assertTrue(stamped(shown, "FR285 Alpha one").find() && stamped(shown, "FR285 alpha two").find(),
                "a line holding the search text does not show: " + shown);
            assertEquals(shown.split("\n").length, 2, "lines without the search text show: " + shown);

            exportedAsShown(ui, shown, new File(temporaryFolder(), "searched-log.txt"));

            Components.run(() -> search.setText(""));

            assertTrue(stamped(MainWindow.logText(ui), "FR285 beta two").find(), "clearing the search does not show every line");
        }
    }
}
