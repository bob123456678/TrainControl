package support;

import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.regex.Pattern;
import org.traincontrol.util.I18n;

/**
 * A log handler that keeps each record's message, for a test that reads what the program logged: {@link #during} and
 * {@link #on} listen at the model's log.  Any other handler here is added to its logger, and taken off, by the caller.
 */
public final class LogTap extends Handler implements AutoCloseable
{
    // Held here: java.util.logging keeps loggers only weakly, so a handler on one nothing else holds can be dropped
    private static final java.util.logging.Logger MODEL_LOG =
        java.util.logging.Logger.getLogger(org.traincontrol.marklin.MarklinControlStation.class.getName());

    private final List<String> into;

    private final boolean skipEmpty;

    /** With `failed`, the first message starting with this throws instead of being kept. */
    private String failAt;

    private java.util.concurrent.atomic.AtomicBoolean failed;

    private LogTap(List<String> into, boolean skipEmpty)
    {
        this.into = into;
        this.skipEmpty = skipEmpty;
    }

    /**
     * Throws at the first message starting with `prefix`, raising `failed`, so the code that logs it fails there; a
     * door's gate that logs is made to fail this way.
     */
    public static Handler failingAt(String prefix, java.util.concurrent.atomic.AtomicBoolean failed)
    {
        LogTap tap = new LogTap(new java.util.ArrayList<>(), true);
        tap.failAt = prefix;
        tap.failed = failed;
        return tap;
    }

    /** Adds every message but a null one, and nothing for a null record, to `into`. */
    public static Handler messagesInto(List<String> into)
    {
        return new LogTap(into, true);
    }

    /** Keeps every message the model logs, but a null one, in `into` until it is closed. */
    public static LogTap on(List<String> into)
    {
        LogTap tap = new LogTap(into, true);

        MODEL_LOG.addHandler(tap);

        return tap;
    }

    /** What the model logs while this runs. */
    public static List<String> during(Components.Action work) throws Exception
    {
        List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();

        try (LogTap tap = on(logged))
        {
            work.run();
        }

        return logged;
    }

    /** Adds every record's message to `into`, null included. */
    public static Handler everyMessageInto(List<String> into)
    {
        return new LogTap(into, false);
    }

    @Override
    public void publish(LogRecord record)
    {
        if (failAt != null && record != null && record.getMessage() != null && record.getMessage().startsWith(failAt)
            && failed.compareAndSet(false, true)) throw new IllegalStateException("failing at: " + failAt);

        if (!skipEmpty || record != null && record.getMessage() != null) into.add(record.getMessage());
    }

    @Override
    public void flush()
    {
    }

    /** Ends what {@link #on} began. */
    @Override
    public void close()
    {
        MODEL_LOG.removeHandler(this);
    }

    /** Whether a line is the message of `key`, whatever its arguments. */
    public static boolean says(String text, String key)
    {
        String[] parts = I18n.f(key, "\u0001", "\u0001", "\u0001", "\u0001").split("\u0001", -1);
        StringBuilder regex = new StringBuilder("(?s)");

        for (int i = 0; i < parts.length; i++) regex.append(i > 0 ? ".*" : "").append(Pattern.quote(parts[i]));

        return text.matches(regex.toString());
    }

    /** Keeps what the model logs from now on, for {@link #logged}; opening a window through `SandboxedWindow` does it. */
    public static void listen()
    {
        Kept.ENTRIES.size();
    }

    /** Everything the model has logged since the first {@link #listen}, once the event thread has caught up. */
    public static String logged() throws Exception
    {
        return String.join("", loggedEntries().stream().map(entry -> entry + "\n").toArray(String[]::new));
    }

    /** The same, entry by entry: the main window's log puts each on top whole. */
    public static List<String> loggedEntries() throws Exception
    {
        Components.drain(3);

        synchronized (Kept.ENTRIES)
        {
            return new java.util.ArrayList<>(Kept.ENTRIES);
        }
    }

    /** Listens from the moment it is loaded. */
    private static final class Kept
    {
        private static final List<String> ENTRIES = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

        static
        {
            MODEL_LOG.addHandler(everyMessageInto(ENTRIES));
        }
    }
}
