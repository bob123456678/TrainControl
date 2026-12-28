package support;

import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * A test class over one scenario without a window: its @BeforeClass calls `use(Scenario.open(...))`, and the scenario is
 * closed after its last claim.
 */
public abstract class ScenarioTest extends ClosingTest
{
    // Not static: TestNG mixes the claims of classes in one JVM once one of them has a priority
    protected Scenario scenario;
    protected MarklinControlStation model;
    protected AutonomySession session;

    protected void use(Scenario opened)
    {
        scenario = closing(opened);
        model = opened.getModel();
        session = opened.getSession();
    }
}
