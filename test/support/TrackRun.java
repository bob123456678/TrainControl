package support;

import java.util.List;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;

/** A run driven by hand: the test throws the sensors, the run waits for each in turn. */
public final class TrackRun
{
    private TrackRun()
    {
    }

    /** `executePath(path, loc, 20, null)` started on a daemon thread, which the caller interrupts when done. */
    public static Thread start(Layout layout, List<Edge> path, Locomotive loc, String name)
    {
        Thread run = new Thread(() -> layout.executePath(path, loc, 20, null), name);

        run.setDaemon(true);
        run.start();

        return run;
    }
}
