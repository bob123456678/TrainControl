package ui;

import java.awt.peer.ComponentPeer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.Logger;
import javax.swing.JFrame;
import javax.swing.JPanel;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.DeviceTile;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.marklin.MarklinControlStation;
import support.Components;
import support.LogTap;
import support.MainWindow;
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

    /**
     * Closing every page window redraws the devices' squares once, after the last one has gone (OB-822); one window
     * closed on its own does so as before.
     *
     * MUTATION: in `TrainControlUI.forgetClosedWindows`, leave out the test of `closingPageWindows`; or in
     * `closePageWindows`, the call after the last.
     */
    @Test(timeOut = 120000)
    public void testSeveralPageWindowsCloseWithOneRedraw() throws Exception
    {
        final AtomicInteger redraws = new AtomicInteger();

        for (LayoutDiagramComponent each : model.getLayout(PAGE).getAll())
        {
            if (each.getFeedback() == null) continue;

            each.getFeedback().addTile(new DeviceTile()
            {
                @Override
                public void updateImage(boolean highlight)
                {
                    redraws.incrementAndGet();
                }

                @Override
                public boolean isParentVisible()
                {
                    return true;
                }

                @Override
                public boolean replaces(DeviceTile older)
                {
                    return false;
                }
            });

            break;
        }

        final List<LayoutPopupWindow> open = MainWindow.part(ui, "popups");

        Components.run(() ->
        {
            for (int size : new int[] {30, 60, 30, 30}) Reflect.call(TrainControlUI.class, ui, "showLayoutPopup", PAGE, size);
        });
        assertTrue(Components.waitFor(() -> open.size() == 4, PATIENCE_MS), "precondition: open windows: " + open.size());
        Components.settle();

        final int[] after = new int[2];

        Components.run(() ->
        {
            redraws.set(0);
            open.get(0).dispose();
            after[0] = redraws.getAndSet(0);

            Reflect.call(TrainControlUI.class, ui, "closeThePageWindows", false);
            after[1] = redraws.get();
        });

        assertEquals(after[0], 1, "redraws of a sensor's squares as one page window closed");
        assertEquals(after[1], 1, "redraws of a sensor's squares as the other three closed together");
        assertTrue(open.isEmpty(), "closed page windows are still held: " + open.size());
    }

    /**
     * A tile whose picture changes keeps the hand it has and does not set it again, which has Windows look up the
     * pointer (OB-820).
     *
     * MUTATION: in `LayoutLabel.setImageOnEDT`, set the pointer whatever the tile has, and this fails.
     */
    @Test(timeOut = 120000)
    public void testATileThatChangesPictureKeepsItsPointer() throws Exception
    {
        final AtomicInteger lookups = new AtomicInteger();
        final LayoutDiagramComponent signal = model.getLayout(PAGE).getAll().stream()
            .filter(each -> each.isSwitch() || each.isSignal()).findFirst().orElseThrow(AssertionError::new);
        final LayoutLabel[] tile = new LayoutLabel[1];
        final JFrame frame = Components.onTheEventThread(() ->
        {
            // Java 8 asks the window it is drawn on for each lookup
            JFrame asked = new JFrame()
            {
                @Override
                @SuppressWarnings("deprecation")
                public ComponentPeer getPeer()
                {
                    for (StackTraceElement caller : new Throwable().getStackTrace())
                    {
                        if (caller.getMethodName().equals("updateCursorImmediately")) lookups.incrementAndGet();
                    }

                    return super.getPeer();
                }
            };

            tile[0] = new LayoutLabel(signal, asked, 30, ui, false);
            asked.add(tile[0]);
            asked.pack();

            return asked;
        });

        try
        {
            assertTrue(Components.waitFor(() -> Components.onTheEventThread(() -> tile[0].isCursorSet()), PATIENCE_MS),
                "the tile has no pointer of its own");
            assertTrue(HandPointer.isHand(tile[0].getCursor()), "the tile does not invite a click");

            Components.run(() -> tile[0].setCursor(HandPointer.cursor()));

            if (lookups.getAndSet(0) == 0) throw new SkipException("this Java does not ask the window");

            final int drawn = LayoutLabel.COUNT_APPLIED.get();

            Components.run(() -> tile[0].updateImage(true));
            assertTrue(Components.waitFor(() -> LayoutLabel.COUNT_APPLIED.get() > drawn, PATIENCE_MS), "precondition: the"
                + " tile was not drawn again");
            Components.settle();

            assertEquals(lookups.get(), 0, "lookups of the pointer for a new picture");
            assertTrue(HandPointer.isHand(tile[0].getCursor()), "the tile lost its hand");
        }
        finally
        {
            Components.run(frame::dispose);
        }
    }
}
