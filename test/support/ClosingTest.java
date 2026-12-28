package support;

import java.util.ArrayDeque;
import java.util.Deque;
import org.testng.annotations.AfterClass;

/** A test class whose sandbox, scenario or railway is closed after its last claim, whatever its own clean-up did. */
public abstract class ClosingTest
{
    /** Of this class alone: classes that share a JVM close only their own. */
    private final Deque<AutoCloseable> opened = new ArrayDeque<>();

    /** Keeps this to close after the class's last claim, the last kept first. */
    protected <T extends AutoCloseable> T closing(T toClose)
    {
        opened.push(toClose);

        return toClose;
    }

    /** The same for a sandbox. */
    protected LayoutSandbox closing(LayoutSandbox sandbox)
    {
        opened.push(sandbox::close);

        return sandbox;
    }

    /** Runs after the class's own @AfterClass methods, which TestNG calls first. */
    @AfterClass(alwaysRun = true)
    public void closeWhatWasOpened() throws Exception
    {
        if (opened.isEmpty()) return;

        try
        {
            opened.pop().close();
        }
        finally
        {
            closeWhatWasOpened();
        }
    }
}
