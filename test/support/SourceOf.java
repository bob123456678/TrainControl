package support;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The program's source, as text, for the tests that read it - found by what a declaration says, never by which file
 * holds it (FR-136).  A declaration is looked for in every `.java` file under `src/`, must be there exactly once, and
 * a negative claim asks {@link #allCode()}.
 *
 * The rules every method shares:
 * <ul>
 * <li>Line endings are `\n`, whatever the file uses: a line break is not part of any rule.</li>
 * <li>A signature is matched in the code only, so a comment that quotes it is not a second declaration; the text
 * handed back is the source as written, comments included.</li>
 * <li>A class name matches with or without its package: `javax.swing.JMenuItem radio(` and `JMenuItem radio(` are the
 * same text, so an import added or removed later does not break a claim.  Offsets still point into the source as
 * written.</li>
 * <li>A miss or a second match fails the calling claim with an {@link AssertionError} naming the signature and, for a
 * second match, every file and line.</li>
 * </ul>
 *
 * Tests run from the project root, as every runner here does, so `src/` is relative to it.
 */
public final class SourceOf
{
    private static final File SRC = new File("src");

    /** Each `.java` file under `src/`, by its path from the project root with `/` separators, in path order. */
    private static Map<String, String> files;

    /** The same files with their comments blanked, offset for offset. */
    private static Map<String, String> code;

    private static String all;

    private static String allCode;

    private SourceOf()
    {
    }

    /**
     * The declaration that starts with this signature (enough of it to name it once, e.g.
     * `"private void checkAutoLayoutLatency("`), from its first character to the brace that closes its body (or the `;`
     * that ends a field or an abstract method), wherever it is under `src/`.
     */
    public static String declaration(String signature)
    {
        Found found = find(signature);

        return found.text.substring(found.at, endOf(found.code, found.at));
    }

    /**
     * What is between the braces of the declaration that starts with this signature: its body without the signature, so
     * a claim about what the body calls cannot be met by the declaration's own name.
     */
    public static String body(String signature)
    {
        Found found = find(signature);

        int end = endOf(found.code, found.at);

        int open = openingOf(found.code, found.at);

        if (open < 0 || open >= end)
        {
            throw new AssertionError("`" + signature + "` in " + found.path + " has no body: it ends at a `;`");
        }

        return found.text.substring(open + 1, end - 1);
    }

    /**
     * The whole text of the one file that declares this signature, for a claim that compares places in the file holding
     * it; a claim about one declaration asks {@link #declaration} instead.
     */
    public static String fileDeclaring(String signature)
    {
        return find(signature).text;
    }

    /**
     * The declaration that starts with this signature in text a claim already holds, by the same rules as {@link
     * #declaration}.
     */
    public static String declarationIn(String text, String signature)
    {
        text = text.replace("\r\n", "\n");

        String stripped = withoutComments(text);

        List<Integer> at = occurrencesIn(stripped, signature.replace("\r\n", "\n"));

        if (at.size() != 1)
        {
            throw new AssertionError("`" + signature + "` is in the code of the text given " + at.size()
                + " times, not once");
        }

        return text.substring(at.get(0), endOf(stripped, at.get(0)));
    }

    /**
     * Every `.java` file under `src/`, comments and all, for a claim that something is said nowhere in the program;
     * usually {@link #allCode()} is wanted.
     */
    public static synchronized String all()
    {
        if (all == null) all = String.join("\n", files().values());

        return all;
    }

    /** {@link #all()} with every comment blanked: for a claim that the program does something nowhere, or somewhere. */
    public static synchronized String allCode()
    {
        if (allCode == null) allCode = String.join("\n", code().values());

        return allCode;
    }

    /**
     * The code of every `.java` file under one folder of `src/`, subfolders included, comments blanked and joined as
     * {@link #allCode()} joins the whole program: for a claim about a layer rather than a class.  The folder is from
     * the project root, e.g. `"src/org/traincontrol/automation/"`; a missing trailing `/` is added, so `automation`
     * never takes in `automationui`.
     */
    public static String codeUnder(String folder)
    {
        String prefix = folder.replace('\\', '/');

        if (!prefix.endsWith("/")) prefix += "/";

        List<String> under = new ArrayList<>();

        for (Map.Entry<String, String> each : code().entrySet())
        {
            if (each.getKey().startsWith(prefix)) under.add(each.getValue());
        }

        if (under.isEmpty())
        {
            throw new AssertionError("there is no .java file under " + prefix + " - moved or renamed, so the claim"
                + " that reads it needs the new folder rather than passing over nothing");
        }

        return String.join("\n", under);
    }

    /** How many times this text is in the program's code (comments blanked), counted without overlaps. */
    public static int occurrences(String text)
    {
        return occurrencesIn(allCode(), text.replace("\r\n", "\n")).size();
    }

    /** The text with every comment blanked to spaces, keeping its line breaks, string literals and length. */
    public static String withoutComments(String source)
    {
        char[] out = source.toCharArray();

        int n = out.length;

        int i = 0;

        while (i < n)
        {
            char c = out[i];

            char next = i + 1 < n ? out[i + 1] : '\0';

            if (c == '"' || c == '\'')
            {
                i = pastLiteral(out, i);
            }
            else if (c == '/' && next == '/')
            {
                while (i < n && out[i] != '\n')
                {
                    if (out[i] != '\r') out[i] = ' ';

                    i++;
                }
            }
            else if (c == '/' && next == '*')
            {
                int end = source.indexOf("*/", i + 2);

                end = end < 0 ? n : end + 2;

                for (; i < end; i++)
                {
                    if (out[i] != '\n' && out[i] != '\r') out[i] = ' ';
                }
            }
            else
            {
                i++;
            }
        }

        return new String(out);
    }

    /**
     * The text without the packages of its class names (`java.util.List` reads `List`), for a claim matching literals
     * written without them.
     */
    public static String plain(String text)
    {
        return new Plain(text).text;
    }

    /** Where a signature was found: its file, that file's text and code, and the offset. */
    private static final class Found
    {
        final String path;

        final String text;

        final String code;

        final int at;

        Found(String path, String text, String code, int at)
        {
            this.path = path;
            this.text = text;
            this.code = code;
            this.at = at;
        }
    }

    private static Found find(String signature)
    {
        signature = signature.replace("\r\n", "\n");

        List<String> where = new ArrayList<>();

        Found found = null;

        // The one match with a body, where every other is a bodiless declaration: an interface's line (FR-259)
        List<Found> bodied = new ArrayList<>();

        int declared = 0;

        for (Map.Entry<String, String> each : code().entrySet())
        {
            for (int at : occurrencesIn(each.getValue(), signature))
            {
                String text = files().get(each.getKey());

                found = new Found(each.getKey(), text, each.getValue(), at);

                where.add(each.getKey() + ":" + lineOf(text, at));
                if (openingOf(found.code, at) >= 0) bodied.add(found);
                else if (declaresOnly(found.code, at)) declared++;
            }
        }

        if (where.size() > 1 && bodied.size() == 1 && declared == where.size() - 1) return bodied.get(0);

        if (where.isEmpty())
        {
            throw new AssertionError("`" + signature + "` is declared nowhere under src/ - renamed or removed, so the"
                + " claim that reads it needs its new name rather than deleting");
        }

        if (where.size() > 1)
        {
            throw new AssertionError("`" + signature + "` is in the code " + where.size() + " times, at " + where
                + " - give enough of the declaration to name one");
        }

        return found;
    }

    /** A qualified class name's package: `java.util.` of `java.util.List`, never part of what a claim matches. */
    private static final Pattern PACKAGE = Pattern.compile("(?<![\\w.$])(?:java|javax|org)(?:\\.[a-z][a-z0-9_]*)+\\.(?=[A-Z])");

    /** Text without its class-name packages, and for each of its characters where it was in the original. */
    private static final class Plain
    {
        final String text;

        final int[] from;

        Plain(String original)
        {
            StringBuilder out = new StringBuilder(original.length());

            int[] map = new int[original.length() + 1];

            Matcher m = PACKAGE.matcher(original);

            int at = 0;

            while (m.find())
            {
                for (; at < m.start(); at++)
                {
                    map[out.length()] = at;
                    out.append(original.charAt(at));
                }

                at = m.end();
            }

            for (; at < original.length(); at++)
            {
                map[out.length()] = at;
                out.append(original.charAt(at));
            }

            map[out.length()] = original.length();

            text = out.toString();
            from = map;
        }
    }

    private static final Map<String, Plain> PLAINS = new IdentityHashMap<>();

    private static synchronized Plain plainOf(String original)
    {
        return PLAINS.computeIfAbsent(original, Plain::new);
    }

    /** Offsets in `haystack` where `needle` starts, comparing both without their class-name packages. */
    private static List<Integer> occurrencesIn(String haystack, String needle)
    {
        List<Integer> at = new ArrayList<>();

        if (needle.isEmpty()) throw new IllegalArgumentException("an empty text is everywhere");

        Plain hay = plainOf(haystack);

        String want = new Plain(needle).text;

        for (int i = hay.text.indexOf(want); i >= 0; i = hay.text.indexOf(want, i + want.length()))
        {
            at.add(hay.from[i]);
        }

        return at;
    }

    /** The offset just past the declaration starting at `at`, in code whose comments are blanked. */
    private static int endOf(String code, int at)
    {
        int open = openingOf(code, at);

        if (open < 0)
        {
            int semicolon = firstAtDepthZero(code, at, '(', ')', ';');

            if (semicolon < 0) throw new AssertionError("the declaration at offset " + at + " never ends");

            return semicolon + 1;
        }

        int close = firstAtDepthZero(code, open, '{', '}', '}');

        if (close < 0) throw new AssertionError("the body of the declaration at offset " + at + " does not close");

        return close + 1;
    }

    /** Whether the line at `at` declares a method without calling anything: a type and a name before its `(`. */
    private static boolean declaresOnly(String code, int at)
    {
        int start = code.lastIndexOf('\n', at) + 1;

        int paren = code.indexOf('(', start);

        if (paren < 0) return false;

        String head = code.substring(start, paren).trim();

        return head.matches("(?:[\\w$<>\\[\\],?]+\\s+)+[\\w$]+") && !head.matches("(?:return|new|throw|else|case)\\b.*");
    }

    /** The declaration's opening brace, or -1 when a `;` ends it first. */
    private static int openingOf(String code, int at)
    {
        int brace = firstAtDepthZero(code, at, '(', ')', '{');

        int semicolon = firstAtDepthZero(code, at, '(', ')', ';');

        if (brace < 0) return -1;

        return semicolon >= 0 && semicolon < brace ? -1 : brace;
    }

    /** The first `wanted` from `at`, outside literals, where the `open`..`close` nesting is at zero or below. */
    private static int firstAtDepthZero(String code, int at, char open, char close, char wanted)
    {
        char[] chars = code.toCharArray();

        int depth = 0;

        for (int i = at; i < chars.length; )
        {
            char c = chars[i];

            if (c == '"' || c == '\'')
            {
                i = pastLiteral(chars, i);

                continue;
            }

            if (c == open) depth++;
            else if (c == close) depth--;
            if (c == wanted && depth <= 0) return i;

            i++;
        }

        return -1;
    }

    /** The offset just past the string or char literal opening at `at`. */
    private static int pastLiteral(char[] chars, int at)
    {
        char quote = chars[at];

        int i = at + 1;

        while (i < chars.length && chars[i] != quote && chars[i] != '\n')
        {
            if (chars[i] == '\\') i++;

            i++;
        }

        return Math.min(i + 1, chars.length);
    }

    private static int lineOf(String text, int at)
    {
        int line = 1;

        for (int i = 0; i < at; i++)
        {
            if (text.charAt(i) == '\n') line++;
        }

        return line;
    }

    private static synchronized Map<String, String> files()
    {
        if (files != null) return files;

        if (!SRC.isDirectory())
        {
            throw new AssertionError("cannot find " + SRC.getAbsolutePath() + " - a claim that reads the source runs"
                + " from the project root");
        }

        List<File> found = new ArrayList<>();

        collect(SRC, found);

        Map<String, String> read = new LinkedHashMap<>();

        List<String> paths = new ArrayList<>();

        Map<String, File> byPath = new LinkedHashMap<>();

        for (File each : found)
        {
            String path = "src/" + SRC.toURI().relativize(each.toURI()).getPath();

            paths.add(path);
            byPath.put(path, each);
        }

        Collections.sort(paths);

        for (String path : paths)
        {
            try
            {
                read.put(path, new String(Files.readAllBytes(byPath.get(path).toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n"));
            }
            catch (IOException e)
            {
                throw new AssertionError("cannot read " + path, e);
            }
        }

        files = Collections.unmodifiableMap(read);

        return files;
    }

    /** Each `.java` file under `src/` with its comments blanked, by its path from the project root, in path order. */
    public static synchronized Map<String, String> code()
    {
        if (code != null) return code;

        Map<String, String> stripped = new LinkedHashMap<>();

        for (Map.Entry<String, String> each : files().entrySet())
        {
            stripped.put(each.getKey(), withoutComments(each.getValue()));
        }

        code = Collections.unmodifiableMap(stripped);

        return code;
    }

    private static void collect(File folder, List<File> into)
    {
        File[] children = folder.listFiles();

        if (children == null) return;

        for (File child : children)
        {
            if (child.isDirectory()) collect(child, into);
            else if (child.getName().endsWith(".java")) into.add(child);
        }
    }

    /** Every file under a folder whose name ends so, in path order. */
    public static List<File> filesUnder(String folder, String ending) throws IOException
    {
        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(new File(folder).toPath()))
        {
            return walk.filter(file -> Files.isRegularFile(file) && file.getFileName().toString().endsWith(ending)).sorted()
                .map(java.nio.file.Path::toFile).collect(java.util.stream.Collectors.toList());
        }
    }
}
