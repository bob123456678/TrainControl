import java.awt.GraphicsEnvironment;
import static org.traincontrol.marklin.MarklinControlStation.init;

public class TrainControl
{        
    /**
     * Parses the command line arguments and initializes the GUI and client, printing an informative error if that
     * fails.
     *
     * Usage: TrainControl.java [IP [debug [simulate connection]]]
     *
     * @param args command line arguments
     */
    public static void main(String[] args)
    {            
        // Kept for an update, which starts the new version with the same arguments (FR-125).  An update waiting to hear
        // that this version started is told once its window is on screen (`SelfUpdate.reportStarted`, in `init`), not
        // here: a version that fails in its own start-up after this line has not started.
        org.traincontrol.util.SelfUpdate.rememberArguments(args);

        // An error nobody catches, on any thread, goes to the log as well as the console (OB-792)
        Thread.setDefaultUncaughtExceptionHandler(org.traincontrol.marklin.MarklinControlStation.THREAD_ERRORS);

        try
        {
            boolean simulate = (args.length >= 3);
            boolean debug = (args.length >= 2);
            String initIP = args.length >= 1 ? args[0] : null;
            
            if (GraphicsEnvironment.isHeadless())
            {
                throw new Exception("This program cannot be run standalone in headless mode.  See the readme for programmatic examples.");
            }

            init(initIP, simulate, true, false, debug);
        } 
        catch (Exception e)
        {
            failed(e);
        }
    }

    private static void failed(Exception e)
    {
        System.out.println("Error occurred: " + e.getMessage());

        try
        {
            if (!GraphicsEnvironment.isHeadless())
            {
                // A second copy holds the station's port ("Address already in use: Cannot bind"): said in plain
                // English, as the exception reads like a fault with nothing to be done.  The console keeps the trace.
                String said = isPortInUse(e)
                    ? org.traincontrol.util.I18n.t("error.alreadyRunning")
                    : org.traincontrol.util.I18n.f("error.startupFailed", e.getMessage());

                // Waited for, as the exit below must not come before it is read (OB-445), and on top (OB-480)
                org.traincontrol.marklin.MarklinControlStation.tellAtStartUp(said);
            }
        }
        catch (InterruptedException couldNotShow)
        {
            // The console has it.
        }
        finally
        {
            // Even when the box itself fails
            e.printStackTrace();
            System.exit(1);
        }
    }

    /**
     * Whether this failure is the port already being held.
     *
     * By type where the type says so, and by message where it does not: the bind happens inside the
     * network proxy's constructor and arrives here wrapped, so the BindException is sometimes the cause
     * rather than the exception itself, and sometimes only a sentence.
     *
     * @param failure what went wrong on startup
     * @return true when a second copy of TrainControl is the likely reason
     */
    private static boolean isPortInUse(Throwable failure)
    {
        for (Throwable at = failure; at != null; at = at.getCause())
        {
            if (at instanceof java.net.BindException) return true;

            String said = at.getMessage();

            if (said != null && org.traincontrol.util.Util.foldCase(said).contains("address already in use")) return true;

            if (at.getCause() == at) break;
        }

        return false;
    }
}