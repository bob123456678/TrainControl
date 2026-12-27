package support;

import java.util.Locale;
import java.util.concurrent.Callable;

/**
 * The Turkish language setting the locale claims run under.  Not a test.
 */
public final class Fixtures
{
    private Fixtures()
    {
    }

    /** Runs a check with the default locale set to Turkish, where a capital I lowercases to a dotless one. */
    public static void underTurkish(Callable<Object> check) throws Exception
    {
        Locale before = Locale.getDefault();

        try
        {
            Locale.setDefault(new Locale("tr", "TR"));
            check.call();
        }
        finally
        {
            Locale.setDefault(before);
        }
    }
}
