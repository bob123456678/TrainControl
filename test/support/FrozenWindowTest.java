package support;

import javax.swing.SwingUtilities;
import org.testng.Assert;
import org.testng.IHookCallBack;
import org.testng.IHookable;
import org.testng.ITestResult;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * The start and end of a test class over the main window on a frozen railway: the class's `@BeforeClass` calls
 * `use(FrozenEditor.window("live-snapshot"), why)`, and what it opened is closed after its last claim.  Not a test.
 */
public abstract class FrozenWindowTest implements IHookable
{
    /** The class whose setup ran last: the fields below are one set for all the classes of a JVM. */
    private static Class<?> holder;

    protected static FrozenEditor frozen;
    protected static LayoutSandbox sandbox;
    protected static MarklinControlStation model;
    protected static TrainControlUI ui;
    protected static AutonomySession session;

    /** The editor a class keeps open across its claims, if any: disposed before the window. */
    protected static LayoutEditor editor;

    /** Before the class's own setup, so that one whose window never opens finds nothing of the class before it. */
    @BeforeClass
    public void takeTheFields()
    {
        holder = getClass();
        frozen = null;
        sandbox = null;
        model = null;
        ui = null;
        session = null;
        editor = null;
    }

    /** Runs a claim, unless another class took the window since this one's setup, as before one with a priority. */
    @Override
    public void run(IHookCallBack claim, ITestResult result)
    {
        Assert.assertEquals(holder, getClass(), "another class of this JVM took the window since this class's setup, so"
            + " the claim would run on a closed window that is not its own (does it have a priority?)");

        claim.runTestMethod(result);
    }

    /** Takes this window for the class; its session is null on a railway with no autonomy setup. */
    protected static void use(FrozenEditor opened)
    {
        frozen = opened;
        sandbox = opened.sandbox;
        model = opened.model;
        ui = opened.ui;
        session = opened.session;
        editor = null;
    }

    /** The same for a class that needs the autonomy setup: an AssertionError saying `why` when there is none. */
    protected static void use(FrozenEditor opened, String why)
    {
        use(opened);

        opened.sessionOrFail(why);
    }

    /** The setup's active configuration loaded, as on Adam's railway: a gesture rebuilds the railway only then. */
    protected static void loadTheConfiguration() throws Exception
    {
        if (ui.getActiveDiagramConfiguration() == null)
        {
            String active = session.getStore().getActiveConfiguration();

            SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(active, false));
        }

        // The refresh a load posts, and the window's own at its start
        Components.drain(8);

        Assert.assertNotNull(ui.getActiveDiagramConfiguration(), "precondition: no configuration is loaded");
    }

    /** Waits for the tiles' pictures, then for the work the window and an editor post behind them. */
    protected static void settleTheTiles() throws Exception
    {
        java.util.concurrent.CountDownLatch settled = new java.util.concurrent.CountDownLatch(1);

        ui.whenTilesSettled(settled::countDown);

        settled.await(30, java.util.concurrent.TimeUnit.SECONDS);

        Components.drain(4);
    }

    /** A square beside this one that is inside the page, carries nothing, and has no caption on it, or null. */
    protected static TileKey freeNeighbor(LayoutDiagram page, TileKey tile)
    {
        int[][] around = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

        for (int[] step : around)
        {
            int x = tile.getX() + step[0];
            int y = tile.getY() + step[1];

            if (x < page.getMinx() || x > page.getMaxx()) continue;
            if (y < page.getMiny() || y > page.getMaxy()) continue;

            if (page.getComponent(x, y) != null) continue;

            TileKey at = new TileKey(tile.getPage(), x, y);

            if (session.captions().getCaptionTarget(at) != null) continue;

            return at;
        }

        return null;
    }

    @AfterClass(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        Teardown.close(sandbox, model, editor, ui);
    }
}
