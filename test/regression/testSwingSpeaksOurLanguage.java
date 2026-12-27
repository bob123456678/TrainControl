package regression;

import java.awt.Container;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import javax.swing.Icon;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JTable;
import javax.swing.UIManager;
import javax.swing.filechooser.FileSystemView;
import javax.swing.table.TableColumnModel;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;
import support.Components;
import support.Display;
import support.Reflect;
import support.SourceOf;
import support.Trees;

/**
 * Swing's own words - a popup's title and buttons, the file chooser's buttons - are in TrainControl's language
 * (OB-318).  They are put from TrainControl's bundles as the look and feel is installed.
 *
 * @author Adam
 */
public class testSwingSpeaksOurLanguage
{
    private static final String NEEDED = "a look and feel needs a display";

    /** Swing's word to TrainControl's message key, for the words every popup and file chooser shows. */
    private static final String[][] SHOWN = {
        {"OptionPane.messageDialogTitle", "swing.optionPane.messageTitle"},
        {"OptionPane.inputDialogTitle", "swing.optionPane.inputTitle"},
        {"OptionPane.okButtonText", "ui.ok"},
        {"OptionPane.cancelButtonText", "ui.cancel"},
        {"OptionPane.yesButtonText", "ui.yes"},
        {"OptionPane.noButtonText", "ui.no"},
        {"FileChooser.openButtonText", "swing.fileChooser.open"},
        {"FileChooser.saveButtonText", "swing.fileChooser.save"},
        {"FileChooser.cancelButtonText", "ui.cancel"},
        {"FileChooser.lookInLabelText", "swing.fileChooser.lookIn"},
        {"FileChooser.fileNameLabelText", "swing.fileChooser.fileName"},
        {"FileChooser.filesOfTypeLabelText", "swing.fileChooser.filesOfType"}};

    /** And the words a file chooser shows only when it makes or renames a folder, with the name it gives a new one. */
    private static final String[][] RARER = {
        {"FileChooser.win32.newFolder", "swing.fileChooser.newFolderName"},
        {"FileChooser.win32.newFolder.subsequent", "swing.fileChooser.newFolderNameNext"},
        {"FileChooser.other.newFolder", "swing.fileChooser.newFolderName"},
        {"FileChooser.other.newFolder.subsequent", "swing.fileChooser.newFolderNameNext"},
        {"FileChooser.newFolderErrorText", "swing.fileChooser.newFolderError"},
        {"FileChooser.newFolderParentDoesntExistTitleText", "swing.fileChooser.newFolderNoParentTitle"},
        {"FileChooser.newFolderParentDoesntExistText", "swing.fileChooser.newFolderNoParent"},
        {"FileChooser.renameErrorTitleText", "swing.fileChooser.renameErrorTitle"},
        {"FileChooser.renameErrorText", "swing.fileChooser.renameError"},
        {"FileChooser.renameErrorFileExistsText", "swing.fileChooser.renameErrorExists"}};

    /**
     * The popups' Yes, No, OK and Cancel are built as the look and feel is installed, in the start-up language: a first
     * popup shown in German does not leave German buttons on every later popup.  It runs first in its class, before
     * any popup; in a JVM that has shown one already it proves nothing.
     *
     * MUTATION: drop the use of `WrappingOptionPaneUI.YES_NO_OPTS` at the top of `installLookAndFeel`, and this fails.
     */
    @Test
    public void testAFirstPopupInGermanLeavesThePopupsButtonsInOurLanguage() throws Exception
    {
        installTheLook();

        Locale was = I18n.getLocale();
        String yes = I18n.t("ui.yes");

        try
        {
            I18n.setLocale(Locale.GERMAN);

            assertNotEquals(I18n.t("ui.yes"), yes, "precondition: German's Yes is the one on show");

            Components.run(() -> new JOptionPane("A first popup").getUI());
        }
        finally
        {
            I18n.setLocale(was);
        }

        assertEquals(WrappingOptionPaneUI.YES_NO_OPTS[0], I18n.t("ui.yes"), "the popups' Yes is the first popup's");
        assertEquals(WrappingOptionPaneUI.OK_CANCEL_OPTS[1], I18n.t("ui.cancel"), "the popups' Cancel is the first"
            + " popup's");
    }

    /**
     * In Danish, which Swing has no words for, a popup and a file chooser say TrainControl's Danish whatever language the
     * computer's is.
     *
     * MUTATION: leave any of these words to Swing, and this fails.
     */
    @Test
    public void testAPopupSpeaksDanishWhereSwingCannot() throws Exception
    {
        installTheLook();

        inDanish(() ->
        {
            assertEquals(I18n.t("swing.optionPane.inputTitle"), "Indtastning", "precondition: the Danish messages are not"
                + " the ones on show");

            assertTheWordsAreOurs(SHOWN, "OB-318");
        });
    }

    /**
     * The words are put as the look and feel is installed: a word whose English Swing says otherwise - the file chooser's
     * Open tooltip - is TrainControl's after the install.
     *
     * MUTATION: install the look and feel without putting the words, and this fails.
     */
    @Test
    public void testTheInstallPutsTheWords() throws Exception
    {
        installTheLook();

        assertNotEquals(I18n.t("swing.fileChooser.openTip"), "Open selected file", "precondition: TrainControl's words"
            + " for the tooltip are Swing's, so this cannot tell whose are on show");

        assertEquals(UIManager.getString("FileChooser.openButtonToolTipText", I18n.getLocale()),
            I18n.t("swing.fileChooser.openTip"), "after the look and feel is installed, the file chooser's Open tooltip is"
            + " Swing's own (OB-318)");
    }

    /**
     * The words a file chooser shows only when it makes or renames a folder are TrainControl's too: the name a
     * new folder is given, "New Folder" and "New Folder (2)", and the new-folder and rename errors - which Swing has in
     * English only, in a Danish, Dutch or Polish window.  The patterns Swing fills in keep their place for the number and
     * the name.
     *
     * MUTATION: leave any of these words to Swing, and this fails.
     */
    @Test
    public void testTheChoosersRarerWordsAreOurs() throws Exception
    {
        installTheLook();

        inDanish(() ->
        {
            assertTheWordsAreOurs(RARER, "RSA37-C3");

            assertEquals(MessageFormat.format(UIManager.getString("FileChooser.win32.newFolder.subsequent"), "2"),
                "Ny mappe (2)", "a second new folder is not numbered");

            assertEquals(MessageFormat.format(UIManager.getString("FileChooser.renameErrorFileExistsText"),
                "spor.json").indexOf("spor.json"), 0, "the rename error does not name the file");
        });
    }

    /**
     * Every file chooser TrainControl makes takes its Look In list from the shell's answer asked once ahead of time,
     * not asked again as it is built and at every change of folder (OB-323).  And the list is still the shell's ("we
     * don't want to sacrifice UX").  Asked of Swing's own test, `FilePane.usesShellFolder`, of the list, and of the
     * source, which makes every chooser a `QuickFileChooser`.
     *
     * MUTATION: let the chooser ask the shell itself again, leave the shell's places out of its list, or make one
     * chooser a plain JFileChooser, and this fails.
     */
    @Test
    public void testEveryFileChooserSkipsTheShellsFolders() throws Exception
    {
        installTheLook();

        JFileChooser made = Components.onTheEventThread(QuickFileChooser::new);

        Method usesShellFolder = Class.forName("sun.swing.FilePane").getMethod("usesShellFolder", JFileChooser.class);

        assertEquals(usesShellFolder.invoke(null, made), Boolean.FALSE, "TrainControl's file chooser asks the shell for"
            + " its Look In list itself, which costs a second or more each time it is built or changes folder (OB-323)");

        Object shell = Class.forName("sun.awt.shell.ShellFolder").getMethod("get", String.class)
            .invoke(null, "fileChooserComboBoxFolders");

        if (!(shell instanceof File[]))
        {
            throw new SkipException("the shell gives no Look In list here, so there is nothing to compare it with");
        }

        final File here = new File("src").getAbsoluteFile();

        List<String> listed = Components.onTheEventThread(() ->
        {
            JFileChooser chooser = new QuickFileChooser(here.getPath());

            JComboBox<?> lookIn = lookInOf(chooser);

            List<String> names = new ArrayList<>();

            for (int i = 0; lookIn != null && i < lookIn.getItemCount(); i++)
            {
                names.add(chooser.getFileSystemView().getSystemDisplayName((File) lookIn.getItemAt(i)));
            }

            return names;
        });

        List<String> missing = new ArrayList<>();

        for (File place : (File[]) shell)
        {
            String name = FileSystemView.getFileSystemView().getSystemDisplayName(place);

            if (!listed.contains(name)) missing.add(name);
        }

        assertEquals(missing.toString(), "[]", "the chooser's Look In list leaves out places Windows gives (OB-323): "
            + listed);

        assertTrue(listed.contains(here.getName()), "the chooser's Look In list does not name the folder it is in: "
            + listed);

        Pattern plain = Pattern.compile("new\\s+(?:javax\\.swing\\.)?JFileChooser\\s*\\(");

        List<String> found = new ArrayList<>();

        for (Map.Entry<String, String> file : SourceOf.textsUnder("src", ".java").entrySet())
        {
            if (file.getKey().endsWith("/QuickFileChooser.java")) continue;

            if (plain.matcher(file.getValue()).find()) found.add(SourceOf.nameOf(file.getKey()));
        }

        assertEquals(found.toString(), "[]", "a file chooser made as a plain JFileChooser lists Windows' shell folders"
            + " (OB-323): " + found);
    }

    /**
     * A shortcut to a folder opens the folder, in a TrainControl file chooser as in Swing's own: its view of the
     * files is not the shell's, so Swing does not follow shortcuts for it, and the chooser was left "in" the shortcut,
     * still listing the folder before, with an InternalError on the event thread.
     *
     * MUTATION: set the folder as given, without following a shortcut, and this fails.
     */
    @Test
    public void testAShortcutToAFolderOpensTheFolder() throws Exception
    {
        Display.needed(NEEDED);

        Path base = Files.createTempDirectory("tc-shortcut");

        try
        {
            Path target = Files.createDirectory(base.resolve("target"));
            Path link = base.resolve("to target.lnk");

            Process made = new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command",
                "$s = (New-Object -ComObject WScript.Shell).CreateShortcut('" + link.toString().replace("'", "''") + "');"
                + " $s.TargetPath = '" + target.toString().replace("'", "''") + "'; $s.Save()")
                .redirectErrorStream(true).start();

            made.waitFor(60, TimeUnit.SECONDS);

            if (!Files.isRegularFile(link)) throw new SkipException("no Windows shortcut could be made here");

            ApplicationLook.installLookAndFeel();

            File landed = Components.onTheEventThread(() ->
            {
                JFileChooser chooser = new QuickFileChooser(base.toString());

                chooser.setCurrentDirectory(link.toFile());

                return chooser.getCurrentDirectory();
            });

            assertEquals(new File(landed.getPath()).getCanonicalFile(), target.toFile().getCanonicalFile(), "a"
                + " shortcut to a folder did not open the folder in TrainControl's file chooser (RSA38-B2)");
        }
        finally
        {
            Trees.delete(base.toFile());
        }
    }

    /**
     * The details view shows the shell's columns for the shell's values, as Swing's own chooser does: the
     * chooser's folder was a plain one, so its details view had Swing's three headings - name, size, modified - over the
     * shell's values, the item type under "Modified" and no dates.
     *
     * MUTATION: leave the chooser's folder a plain one, and this fails.
     */
    @Test
    public void testTheDetailsViewHasTheShellsColumns() throws Exception
    {
        installTheLook();

        final String here = new File("src").getAbsolutePath();

        List<String> quick = Components.onTheEventThread(() -> detailsHeadings(new QuickFileChooser(here)));
        List<String> swing = Components.onTheEventThread(() -> detailsHeadings(new JFileChooser(here)));

        assertFalse(swing.isEmpty(), "precondition: Swing's own chooser shows no details view here");

        assertEquals(quick, swing, "TrainControl's file chooser's details view does not have the columns Swing's own has"
            + " (RSA38-C1)");
    }

    /**
     * The shell is asked for the Look In list once at a time and not again while the drives are the same: a
     * chooser opened while the window's own ask was under way asked again beside it, and every chooser that closed asked
     * again - a second each, which the next chooser waited behind.
     *
     * MUTATION: let a chooser ask beside an ask under way, or ask again with the drives the same, and this fails.
     */
    @Test
    public void testTheShellIsAskedOnceAtATime() throws Exception
    {
        installTheLook();

        // AS THE WINDOW OPENS: nothing asked yet - any ask of the choosers before this one finished first
        waitForTheAskUnderWay();

        Reflect.set(QuickFileChooser.class, null, "places", null);

        int before = asked();

        // THE WINDOW'S OWN ASK, and a chooser at once, while it is under way - and two more after
        QuickFileChooser.askTheShellAhead();

        for (int i = 0; i < 3; i++) openAChooser();

        int asks = asked() - before;

        assertEquals(asks, 1, "the shell was asked for the Look In list " + asks + " times for one"
            + " ask ahead and three choosers, with the drives the same (RSA38-C2)");
    }

    /**
     * The Look In list is asked of the shell again when a Desktop folder has changed, as well as when a drive has:
     * most of it is the Desktop's own folders, and a folder made on it was not followed while the drives stayed the same.
     * A folder of the test's own stands in for the Desktop, so the real one is never touched.
     *
     * MUTATION: ask again only when a drive comes or goes, and this fails.
     */
    @Test
    public void testTheLookInListFollowsTheDesktop() throws Exception
    {
        installTheLook();

        Object were = Reflect.get(QuickFileChooser.class, null, "desktops");

        // AND THE REAL DESKTOP IS FOUND, which the stand-in below takes the place of
        List<?> real = Reflect.call(QuickFileChooser.class, null, "theDesktops");

        assertFalse(real.isEmpty(), "TrainControl's file chooser finds no Desktop folder to follow (RSA40-C4)");

        for (Object desktop : real)
        {
            assertTrue(((File) desktop).isDirectory(), "a Desktop found is no folder: " + desktop);
        }

        Path standIn = Files.createTempDirectory("tc-desktop");

        try
        {
            waitForTheAskUnderWay();

            Reflect.set(QuickFileChooser.class, null, "desktops", Collections.singletonList(standIn.toFile()));

            QuickFileChooser.askTheShellAhead();

            waitForTheAskUnderWay();

            int before = asked();

            openAChooser();

            assertEquals(asked() - before, 0, "precondition:"
                + " the shell was asked again with nothing changed");

            Files.write(standIn.resolve("saved.txt"), new byte[] {1});

            standIn.toFile().setLastModified(standIn.toFile().lastModified() + 10000);

            openAChooser();

            assertEquals(asked() - before, 0, "a file saved on"
                + " the Desktop had the shell asked again for a list that holds only folders (RSA40-C3)");

            Files.createDirectory(standIn.resolve("made"));

            openAChooser();

            assertEquals(asked() - before, 1, "a folder made on"
                + " the Desktop did not have the shell asked again for the Look In list (RSA39-C1)");
        }
        finally
        {
            Reflect.set(QuickFileChooser.class, null, "desktops", were);

            Trees.delete(standIn.toFile());
        }
    }

    /**
     * The shell's icon for a file is asked for once and kept (MT-692's note: *"before the selector opens, the UI briefly
     * freezes"*): every chooser asked the shell for each item's icon on the event thread as it first painted.
     *
     * MUTATION: ask the shell for the icon every time, and this fails.
     */
    @Test
    public void testTheShellsIconsAreKept() throws Exception
    {
        installTheLook();

        final File file = new File("build.xml").getAbsoluteFile();

        Icon first = iconInANewChooser(file);
        Icon second = iconInANewChooser(file);

        assertNotNull(first, "precondition: the shell gives " + file + " no icon");

        assertTrue(first == second, "a second chooser asked the shell again for an icon the first was given (MT-692's"
            + " note)");
    }

    /** The headings of a chooser's details view, switched to it. */
    private static List<String> detailsHeadings(JFileChooser chooser)
    {
        List<String> out = new ArrayList<>();

        Container pane = Components.inside(chooser, Container.class,
            each -> each.getClass().getName().equals("sun.swing.FilePane"));

        if (pane == null) return out;

        try
        {
            pane.getClass().getMethod("setViewType", int.class).invoke(pane, 1);
        }
        catch (ReflectiveOperationException e)
        {
            return out;
        }

        JTable table = Components.inside(pane, JTable.class);

        if (table == null) return out;

        TableColumnModel columns = table.getColumnModel();

        for (int i = 0; i < columns.getColumnCount(); i++) out.add(String.valueOf(columns.getColumn(i).getHeaderValue()));

        return out;
    }

    /** A chooser's Look In list: the combo box whose items are folders. */
    private static JComboBox<?> lookInOf(JFileChooser chooser)
    {
        return Components.inside(chooser, JComboBox.class,
            each -> each.getItemCount() > 0 && each.getItemAt(0) instanceof File);
    }

    /** Builds a file chooser and reads its Look In list, as opening one does. */
    private static void openAChooser()
    {
        Components.run(() -> lookInOf(new QuickFileChooser()));
    }

    /** The shell's icon for a file, asked of a chooser of its own. */
    private static Icon iconInANewChooser(File file)
    {
        return Components.onTheEventThread(() -> new QuickFileChooser().getFileSystemView().getSystemIcon(file));
    }

    /** How often the choosers have asked the shell for the Look In list. */
    private static int asked() throws Exception
    {
        return ((AtomicInteger) Reflect.get(QuickFileChooser.class, null, "asked")).get();
    }

    /** Waits up to a minute for the choosers' last ask of the shell to end; there may be none yet. */
    private static void waitForTheAskUnderWay() throws Exception
    {
        Future<?> asking = (Future<?>) Reflect.get(QuickFileChooser.class, null, "asking");

        if (asking != null) asking.get(60, TimeUnit.SECONDS);
    }

    private static void installTheLook() throws Exception
    {
        Display.needed(NEEDED);

        ApplicationLook.installLookAndFeel();
    }

    /** Runs a claim with Swing speaking our Danish, and puts the language back. */
    private static void inDanish(Components.Action claim) throws Exception
    {
        Locale was = I18n.getLocale();

        try
        {
            I18n.setLocale(new Locale("da"));

            speak();

            claim.run();
        }
        finally
        {
            I18n.setLocale(was);

            speak();
        }
    }

    /** ApplicationLook.swingSpeaksOurLanguage, which is the window's. */
    private static void speak()
    {
        Reflect.call(ApplicationLook.class, null, "swingSpeaksOurLanguage");
    }

    /** Each of Swing's words is our Danish one, asked in English as a popup on an English computer asks. */
    private static void assertTheWordsAreOurs(String[][] words, String finding)
    {
        for (String[] word : words)
        {
            assertEquals(UIManager.getString(word[0], Locale.ENGLISH), I18n.t(word[1]), word[0] + " is Swing's own"
                + " word rather than TrainControl's Danish (" + finding + ")");
        }
    }
}
