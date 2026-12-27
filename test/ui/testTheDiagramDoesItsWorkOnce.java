package ui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JPanel;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.LogTap;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.WindowPerClaimTest;

/** The track diagram does its work once where once is enough: counted, never timed. */
public class testTheDiagramDoesItsWorkOnce extends WindowPerClaimTest
{
    private static final String PAGE = "1 - Main";

    @BeforeMethod
    public void open() throws Exception
    {
        use(Railway.open("live-snapshot"));

        assertTrue(Components.waitFor(() -> ui.getAutonomySession() != null, 30000), "precondition: there is no setup");
        Components.settle();
    }

    /**
     * A setup that cannot be read is read a fixed few times for a page and not once for every square (OB-818), and is
     * read once it can be: the next drawing has its captions.
     *
     * MUTATION: in `StationCaptionText.autonomyCaptions`, ask for the session inside the lookup, and it is read for
     * every square; keep a null session for later drawings, and the captions stay away.
     */
    @Test(timeOut = 120000)
    public void testASetupThatCannotBeReadIsNotReadForEverySquare() throws Exception
    {
        final Path setup = sandbox.getFolder().toPath().resolve("config/autonomy/setup.json");
        final byte[] good = Files.readAllBytes(setup);
        final LayoutDiagram page = model.getLayout(PAGE);
        final List<String> said = Collections.synchronizedList(new ArrayList<>());
        final Handler tap = LogTap.messagesInto(said);
        final Logger log = Logger.getLogger(MarklinControlStation.class.getName());
        final int[] reads = new int[2];

        // In one event, so nothing else asks for the setup in between
        Components.run(() ->
        {
            Files.write(setup, new byte[] {'{'});
            Reflect.setRun(ui, "autonomySession", null);
            log.addHandler(tap);

            try
            {
                LayoutGrid grid = Rendered.grid(page, 30, new JPanel(), null, ui);

                reads[0] = said.size();
                assertEquals(captionsOf(grid), 0, "precondition: the damaged setup was read");
                assertTrue(grid.captionsAreAsBuilt(), "precondition: the grid's captions are not as built");
                reads[1] = said.size() - reads[0];
            }
            finally
            {
                log.removeHandler(tap);
                Files.write(setup, good);
            }

            assertTrue(captionsOf(Rendered.grid(page, 30, new JPanel(), null, ui)) > 0, "the setup can be read again and"
                + " the page has no captions");
        });

        // One for whether the page is left out of autonomy, one for its captions; a read may log two lines
        assertTrue(reads[0] > 0 && reads[0] <= 4, reads[0] + " log lines for drawing one page: " + said.get(0));
        assertTrue(reads[1] > 0 && reads[1] <= 4, reads[1] + " log lines for comparing one page's captions");
    }

    private static int captionsOf(LayoutGrid grid) throws Exception
    {
        Map<?, ?> captions = (Map<?, ?>) Reflect.get(LayoutGrid.class, grid, "captionsAsBuilt");

        return (int) captions.values().stream().filter(java.util.Objects::nonNull).count();
    }
}
