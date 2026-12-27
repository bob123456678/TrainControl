package support;

import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;

/**
 * A new shown window for each claim: the class's `@BeforeMethod` calls `use(Railway.open(...))`, and what the claim left
 * open is closed after it, with the editor it opened and the route it added as {@link #ROUTE}.  Not a test.
 */
public abstract class WindowPerClaimTest
{
    protected static final String ROUTE = "OB-324 route";

    protected static final long PATIENCE_MS = 20000;

    protected Railway railway;
    protected LayoutSandbox sandbox;
    protected MarklinControlStation model;
    protected TrainControlUI ui;
    protected LayoutEditor editor;

    /** Takes this window for the claim. */
    protected void use(Railway opened)
    {
        railway = opened;
        sandbox = opened.sandbox;
        model = opened.model;
        ui = opened.ui;
    }

    /** What a class lets go of before anything closes; nothing here. */
    protected void beforeClosing() throws Exception
    {
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheWindow() throws Exception
    {
        try
        {
            beforeClosing();

            Questions.closeAll();

            if (model != null && model.getRoute(ROUTE) != null) model.deleteRoute(ROUTE);
        }
        finally
        {
            final Railway closing = railway;

            railway = null;
            sandbox = null;
            model = null;
            ui = null;
            editor = null;

            if (closing != null) closing.close();
        }
    }

    /** Adds a route with this ID unless there is one. */
    protected void giveARoute(int id)
    {
        if (model.getRoute(id) != null) return;

        List<RouteCommand> commands = new ArrayList<>();

        commands.add(RouteCommand.RouteCommandAccessory(39, Accessory.accessoryDecoderType.MM2, true));

        assertTrue(model.newRoute(ROUTE, id, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null),
            "precondition: the route was not added");
    }
}
