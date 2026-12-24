package regression;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JFileChooser;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutMenus;
import org.traincontrol.gui.locomotive.LocomotiveStats;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.Reflect;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;

/**
 * An export saved under a name Windows cannot hold ("counts 12:30") says so and keeps its Save window up with what was
 * typed, at every door that saves one file (OB-648).
 */
public class testAnExportUnderANameWindowsCannotHold
{
    private static final long WAIT = 20000;

    private static support.SettingsFixture fixture;
    private static TrainControlUI ui;
    private static File folder;
    private static String folderWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        if (File.separatorChar != '\\') throw new SkipException("only Windows refuses these names");

        folderWas = Preference.LAST_USED_FOLDER.text();
        fixture = support.SettingsFixture.open();
        ui = fixture.ui;
        folder = Files.createTempDirectory("tc-export-names").toFile();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            support.SettingsFixture.tearDown(fixture);

            if (folder != null) folder.delete();
        }
        finally
        {
            if (folderWas == null) Preference.node().remove(Preference.LAST_USED_FOLDER.key);
            else Preference.node().put(Preference.LAST_USED_FOLDER.key, folderWas);
        }
    }

    /** What the door is called, and the file it saves under a good name; null for the picture, which opens its folder. */
    @DataProvider
    public Object[][] doors()
    {
        return new Object[][] {
            {"exportActuationsButton", "counts.csv"}, {"exportLogMenuItem", "log.txt"},
            {"exportRoutesMenuItem", "routes.json"}, {"exportLocsToCSVMenuItem", "locomotives.csv"},
            {"statistics", "stats.csv"}, {"configuration", "configuration.json"}, {"picture", null}
        };
    }

    /**
     * The name with a colon (a bar for the picture: a file "plan 12" and its folder would open if it were taken), then a good one: one message, the Save window still up with the name, nothing written, then the file.
     *
     * MUTATION: leave out `QuickFileChooser.approveSelection`, and every door loses its Save window without a file.
     */
    @Test(dataProvider = "doors", timeOut = 120000)
    public void testTheSaveWindowSaysSoAndAsksAgain(String door, String good) throws Exception
    {
        final String bad = good == null ? "plan a|b.png" : "at 12:30 " + good;
        final AbstractButton button = button(door);

        try (Answering answering = Answering.start(m -> m.equals(I18n.t("layout.ui.promptDiagramSizeChoice"))
            ? Answering.type(I18n.t("layout.ui.small")) : Answering.pressAt(0)).choosing(new File(folder, bad)))
        {
            press(button);

            final int questions = good == null ? 2 : 1;

            assertTrue(answering.awaitAsked(questions, WAIT), door + " said nothing of the name: " + answering.asked());
            Components.settle();

            final JFileChooser chooser = chooserShowing();

            assertNotNull(chooser, door + " did not ask again after: " + answering.asked());
            assertEquals(answering.asked().subList(questions - 1, answering.asked().size()),
                Collections.singletonList(I18n.f("ui.errorFileNameNotAllowed", bad)), door + " said something else");
            assertEquals(Arrays.asList(folder.list()), Collections.emptyList(), door + " wrote a file");

            final JTextField name = Components.find(chooser, JTextField.class, f -> f.getText().contains(bad));

            assertNotNull(name, door + " dropped the name typed");

            if (good == null)
            {
                SwingUtilities.invokeAndWait(chooser::cancelSelection);

                return;
            }

            SwingUtilities.invokeAndWait(() -> name.setText(new File(folder, good).getPath()));
            SwingUtilities.invokeLater(() -> chooser.getUI().getDefaultButton(chooser).doClick());

            assertTrue(Components.waitFor(() -> new File(folder, good).length() > 0, WAIT), door + " did not save under "
                + good);
            assertTrue(Components.waitFor(() -> chooserShowing() == null, WAIT), door + " kept its Save window up");
            assertTrue(button == null || Components.waitFor(() -> Components.onTheEventThread(button::isEnabled), WAIT),
                door + "'s button stayed gray");
        }
        finally
        {
            while (chooserShowing() != null) SwingUtilities.invokeAndWait(chooserShowing()::cancelSelection);

            if (good != null) new File(folder, good).delete();
        }
    }

    /**
     * A name with ? or *, which Swing takes for a pattern to list by, and one it reads as a file on another drive are
     * refused as the others are: one message, the Save window up with the name and its type, nothing written (OB-653).
     *
     * MUTATION: take `setFileFilter` out of `QuickFileChooser`, or the test out of its `createFileObject`.
     */
    @Test(timeOut = 120000)
    public void testANameSwingReadsAsSomethingElseIsRefusedToo() throws Exception
    {
        try (Answering answering = Answering.start(m -> Answering.pressAt(0)).choosing(new File(folder, "a|b.csv")))
        {
            press(button("exportActuationsButton"));
            assertTrue(answering.awaitAsked(1, WAIT), "precondition: no Save window");
            Components.settle();

            final JFileChooser chooser = chooserShowing();
            final JTextField name = Components.find(chooser, JTextField.class, f -> f.getText().contains("a|b.csv"));
            final javax.swing.filechooser.FileFilter type = chooser.getFileFilter();

            for (String bad : new String[] {"what?", "all*.csv", "b:c.csv"})
            {
                final int before = answering.asked().size();

                SwingUtilities.invokeAndWait(() -> name.setText(bad));
                SwingUtilities.invokeLater(() -> chooser.getUI().getDefaultButton(chooser).doClick());

                assertTrue(answering.awaitAsked(before + 1, WAIT), bad + " was not refused");
                Components.settle();

                assertEquals(answering.asked().get(before), I18n.f("ui.errorFileNameNotAllowed", bad), "what was said");
                assertEquals(name.getText(), bad, "the name typed was dropped");
                assertEquals(chooser.getFileFilter(), type, bad + " changed the type of file listed");
                assertTrue(chooserShowing() == chooser, bad + " closed the Save window");
                assertEquals(Arrays.asList(folder.list()), Collections.emptyList(), bad + " wrote a file");
            }
        }
        finally
        {
            while (chooserShowing() != null) SwingUtilities.invokeAndWait(chooserShowing()::cancelSelection);
        }
    }

    /**
     * A name typed without its extension gets it, and a file already there under that name is asked about: No keeps the
     * file and the Save window, Yes replaces it (OB-653).
     *
     * MUTATION: in `QuickFileChooser.approveSelection`, take out the loop over the types, or the question.
     */
    @Test(dataProvider = "doors", timeOut = 120000)
    public void testAFileAlreadyThereIsAskedAbout(String door, String good) throws Exception
    {
        final File there = new File(folder, good == null ? "plan.png" : good);
        final String question = I18n.f("ui.confirmReplaceFile", there.getName());
        final AtomicInteger times = new AtomicInteger();

        Files.write(there.toPath(), new byte[] {'o', 'l', 'd'});

        try (Answering answering = Answering.start(m -> m.equals(I18n.t("layout.ui.promptDiagramSizeChoice"))
            ? Answering.type(I18n.t("layout.ui.small")) : m.equals(question)
            ? Answering.press(I18n.t(times.getAndIncrement() == 0 ? "ui.no" : "ui.yes")) : Answering.pressAt(0))
            .choosing(new File(folder, there.getName().replaceFirst("[.][a-z]+$", ""))))
        {
            press(button(door));

            assertTrue(Components.waitFor(() -> answering.asked().contains(question), WAIT), door + " did not ask: "
                + answering.asked());
            Components.settle();

            assertEquals(answering.questions().get(answering.asked().indexOf(question)).startsOn, I18n.t("ui.no"));
            assertEquals(new String(Files.readAllBytes(there.toPath())), "old", door + " replaced the file on No");
            assertEquals(folder.list().length, 1, door + " wrote another file");

            final JFileChooser chooser = chooserShowing();

            assertNotNull(chooser, door + " closed its Save window on No");

            // The picture's door opens its folder once it has saved
            if (good == null) return;

            SwingUtilities.invokeLater(() -> chooser.getUI().getDefaultButton(chooser).doClick());

            assertTrue(Components.waitFor(() -> there.length() > 3, WAIT), door + " did not replace the file on Yes");
            assertTrue(Components.waitFor(() -> chooserShowing() == null, WAIT), door + " kept its Save window up");
        }
        finally
        {
            while (chooserShowing() != null) SwingUtilities.invokeAndWait(chooserShowing()::cancelSelection);

            there.delete();
        }
    }

    private static void press(AbstractButton button)
    {
        SwingUtilities.invokeLater(() ->
        {
            if (button != null) button.doClick();
            else ui.getAutonomyViewerPanel().exportConfiguration();
        });
    }

    private static AbstractButton button(String door) throws Exception
    {
        if (door.equals("configuration")) return null;

        if (door.equals("picture"))
        {
            return (AbstractButton) Reflect.get(LayoutMenus.class, ui.layoutMenus(), "exportDiagramItem");
        }

        return (AbstractButton) (door.equals("statistics") ? Reflect.get(LocomotiveStats.class, Components.onTheEventThread(
            () -> Components.find(ui, LocomotiveStats.class, s -> true)), "exportData")
            : Reflect.get(TrainControlUI.class, ui, door));
    }

    private static JFileChooser chooserShowing()
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Window w : java.awt.Window.getWindows())
            {
                JFileChooser chooser = w.isShowing() ? Components.find(w, JFileChooser.class, c -> true) : null;

                if (chooser != null) return chooser;
            }

            return null;
        });
    }
}
