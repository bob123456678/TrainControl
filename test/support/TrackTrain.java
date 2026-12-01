package support;

import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * A sandboxed simulated station and its first locomotive, whose train length is put back on close: the fixture of the
 * tail claims, which set the length to what each claim is about.
 */
public final class TrackTrain
{
    public final MarklinControlStation model;

    public final Locomotive loc;

    private final LayoutSandbox sandbox;

    private final Integer lengthWas;

    private TrackTrain(LayoutSandbox sandbox, MarklinControlStation model)
    {
        this.sandbox = sandbox;
        this.model = model;
        this.loc = model.getLocByName(model.getLocList().get(0));
        this.lengthWas = loc.getTrainLength();
    }

    /** The sandbox opens BEFORE the model: `init` reads the machine-global layout preference (OB-111). */
    public static TrackTrain open() throws Exception
    {
        LayoutSandbox sandbox = null;

        try
        {
            sandbox = LayoutSandbox.open();

            return new TrackTrain(sandbox, TestStation.simulated());
        }
        catch (Throwable failed)
        {
            if (sandbox != null) sandbox.close();

            throw failed;
        }
    }

    /** Puts the train length back, stops the model if asked, and closes the sandbox whatever those threw. */
    public void close(boolean stopTheModel)
    {
        try
        {
            loc.setTrainLength(lengthWas);

            if (stopTheModel) model.stop();
        }
        finally
        {
            sandbox.close();
        }
    }
}
