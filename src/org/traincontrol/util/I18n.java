package org.traincontrol.util;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.logging.Level;

/**
 * Centralized internationalization helper.
 * 
 * Usage:
 *   I18n.t("error.invalidLogin");
 *   I18n.f("log.userLogin", username);
 */
public final class I18n
{
    private static final String BUNDLE_NAME = "org.traincontrol.resources.messages";
    private static ResourceBundle bundle =
            ResourceBundle.getBundle(BUNDLE_NAME, Locale.getDefault());

    // Prevent instantiation
    private I18n() {}

    /**
     * Switch the current locale at run time.
     * Example: I18n.setLocale(new Locale("de", "DE"));
     */
    public static void setLocale(Locale locale)
    {
        bundle = ResourceBundle.getBundle(BUNDLE_NAME, locale);
    }

    /** The locale of the messages on show. */
    public static Locale getLocale()
    {
        return bundle.getLocale();
    }

    /**
     * Which form of a counted noun the messages on show take for a number: "One", "Few", or "" for the plural - appended
     * to a key, as `countWarnings` has `countWarningsOne` and `countWarningsFew` beside it.  French takes the
     * singular for 0 as well; Polish a form of its own for 2 to 4 and 22 to 24, not 12 to 14; Czech for 2 to 4 only;
     * the rest the singular for 1 only.
     *
     * @param n the number counted
     * @return the key's ending
     */
    public static String countForm(long n)
    {
        String language = bundle.getLocale().getLanguage();

        if ("fr".equals(language)) return n == 0 || n == 1 ? "One" : "";
        if ("cs".equals(language)) return n == 1 ? "One" : n >= 2 && n <= 4 ? "Few" : "";

        if ("pl".equals(language))
        {
            if (n == 1) return "One";

            long last = n % 10, lastTwo = n % 100;

            return last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14) ? "Few" : "";
        }

        return n == 1 ? "One" : "";
    }

    /**
     * Fetch a plain string by key.
     */
    public static String t(String key)
    {
        return bundle.getString(key);
    }

    /** Words in a list the way a sentence has it: "a", "a and b", "a, b and c". */
    public static String andJoined(java.util.List<String> words)
    {
        if (words.size() < 2) return words.isEmpty() ? "" : words.get(0);
        return String.join(", ", words.subList(0, words.size() - 1)) + " " + t("route.ui.joinAnd") + " "
            + words.get(words.size() - 1);
    }

    /** A key's text in the root (English) bundle, whatever language is on show. */
    public static String root(String key)
    {
        return ResourceBundle.getBundle(BUNDLE_NAME, Locale.ROOT).getString(key);
    }

    /**
     * Fetch a formatted string with placeholders.
     * Example: messages.properties -> log.userLogin=User {0} logged in.  Usage: I18n.f("log.userLogin", username);
     *
     * Whole numbers are passed through as text, not numbers: MessageFormat sends a bare {0} to the locale's
     * NumberFormat, which groups (a feedback UID of 1001 rendered as "1,001"), and none of the identifiers and counts
     * this application formats are grouped anywhere else in the UI.  Only integral types; a float or double still goes
     * to NumberFormat.
     *
     * Relies on no message asking for a format of its own ({0,number} handed a String throws);
     * testMessageBundles.testNoPlaceholderAsksForItsOwnFormat holds that line.
     */
    public static String f(String key, Object... args)
    {
        Object[] asText = new Object[args.length];

        for (int i = 0; i < args.length; i++)
        {
            boolean whole = args[i] instanceof Integer || args[i] instanceof Long
                         || args[i] instanceof Short   || args[i] instanceof Byte;

            asText[i] = whole ? args[i].toString() : args[i];
        }

        return MessageFormat.format(bundle.getString(key), asText);
    }

    /** A key's level: SEVERE when its last part starts "error" or "fatalError", WARNING when "warn", else INFO. */
    public static Level levelOf(String key)
    {
        String name = key.substring(key.lastIndexOf('.') + 1);
        if (name.startsWith("error") || name.startsWith("fatalError")) return Level.SEVERE;
        return name.startsWith("warn") ? Level.WARNING : Level.INFO;
    }
}
