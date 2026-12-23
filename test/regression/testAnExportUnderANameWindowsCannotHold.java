package regression;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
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
            SwingUtilities.invokeLater(() ->
            {
                if (button != null) button.doClick();
                else ui.getAutonomyViewerPanel().exportConfiguration();
            });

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
