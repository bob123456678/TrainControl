package ui;

import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.plaf.basic.BasicHTML;
import javax.swing.text.View;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.testng.SkipException;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.util.I18n;
import support.Components;
import support.Diagrams;
import support.Questions;
import support.StationDoors;

/**
 * The Exit and Entry Guard Signal windows put their sentence on two lines rather than one wide one (MT-479): "the
 * editor window for entry/exit guards is much too wide.  make the sentence split over 2 lines so the window isn't too
 * wide."
 *
 * The real window, opened through the method the menu item calls, on a panel with a station of its own.  Two claims:
 * the entry window is narrower than its sentence on one line; and neither window is wider than its row of buttons
 * needs, its sentence wrapping instead (MT-948, which retired MT-479's two lines).
 *
 * MUTATION: wrap it at no width and the first claim fails; wrap it at half its sentence and the second does.
 *
 * @author Adam
 */
public class testTheGuardWindowIsNotTooWide
{
    private static final TileKey STATION = new TileKey("main", 5, 1);

    private File folder;
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws IOException
    {
        if (GraphicsEnvironment.isHeadless()) throw new SkipException("the guard window needs a display");

        folder = Files.createTempDirectory("tc-guard-window").toFile();
        session = new AutonomySession(folder);

        // 1,1 sensor - 2,1 - 3,1 - 4,1 - 5,1 sensor, the station.
        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);

        Diagrams.feedback(page, 1, 1, 5, 11);
        Diagrams.row(page, 2, 1, "SSS");
        Diagrams.feedback(page, 5, 1, 6, 12);

        page.setPageId("1");

        session.open(Arrays.asList(page));
        session.initialize("Guards");
        session.stations().setPointName(STATION, "A Platform With A Long Enough Name");
        session.stations().setStation(STATION, true);
        session.rebuild();
    }

    @AfterMethod(alwaysRun = true)
    public void tearDown() throws Exception
    {
        Questions.closeAll();

        if (folder != null)
        {
            Files.walk(folder.toPath()).sorted(Comparator.reverseOrder())
                .forEach(p -> p.toFile().delete());
        }
    }

    /** The entry guard's window is narrower than its sentence on one line. */
    @Test
    public void testTheEntryGuardWindowSplitsItsSentence() throws Exception
    {
        Measured window = open(true);

        assertTrue(window.width < window.sentenceOnOneLine, "the Entry Guard Signal window is " + window.width + " pixels"
            + " wide and its sentence is " + window.sentenceOnOneLine + " on one line - the window is as wide as the"
            + " sentence.  Adam, MT-479: \"make the sentence split over 2 lines so the window isn't too wide\"");
    }

    /** Neither window is wider than its row of buttons and its border; the sentence wraps instead. */
    @Test
    public void testNeitherWindowIsWiderThanItsButtons() throws Exception
    {
        for (boolean entry : new boolean[] {false, true})
        {
            Measured window = open(entry);

            assertTrue(window.width <= window.buttons + 60, "the " + title(entry) + " window is " + window.width
                + " pixels wide for " + window.buttons + " of buttons.  Adam, MT-948: \"make the 'exit guard signal' and"
                + " 'entry guard signal' windows narrower\"");
            assertTrue(window.sentenceHeight > window.lineHeight, "precondition: the sentence does not wrap");

            Questions.closeAll();
        }
    }

    /** What was read off an open guard window. */
    private static final class Measured
    {
        int width;
        int sentenceOnOneLine;
        int sentenceHeight;
        int lineHeight;
        int buttons;
    }

    private static String title(boolean entry)
    {
        return I18n.t(entry ? "autosetup.ui.menuPairEntrySignal" : "autosetup.ui.menuPairSignal");
    }

    /** Opens one guard's window as the square's menu item does, and measures it. */
    private Measured open(boolean entry)
    {
        StationDoors.askAboutSignals(StationDoors.inAWindow(session, "main"), entry, STATION);

        final JDialog open = Questions.awaitTitled(title(entry), null, "no " + title(entry) + " window opened");
        final Measured measured = new Measured();

        Components.run(() ->
        {
            JLabel heading = Components.inside(open.getContentPane(), JLabel.class);

            assertNotNull(heading, "precondition: the window has no heading");

            FontMetrics metrics = heading.getFontMetrics(heading.getFont());

            String shown = heading.getText().replaceAll("<[^>]*>", "").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").trim();

            measured.width = open.getWidth();
            measured.sentenceOnOneLine = metrics.stringWidth(shown);
            // The sentence as laid out at the width it wraps to - not the label's preferred height, which is kept at the
            // taller of the window's two sentences.
            View view = (View) heading.getClientProperty(BasicHTML.propertyKey);

            measured.sentenceHeight = view == null ? heading.getPreferredSize().height
                : (int) Math.ceil(view.getPreferredSpan(View.Y_AXIS));
            measured.lineHeight = metrics.getHeight();
            measured.buttons = Components.withText(open, I18n.t("autosetup.ui.optionSignalsDone")).getParent().getPreferredSize().width;
        });

        return measured;
    }
}
