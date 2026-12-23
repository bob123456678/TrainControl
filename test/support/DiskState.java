package support;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.JSONObject;
import static org.testng.Assert.assertNotNull;

/** What is on disk under a layout's folder or in a backup, for a claim to compare before and after. */
public final class DiskState
{
    private DiskState()
    {
    }

    /** Every file in a folder, by its path there, with a digest of its bytes. */
    public static Map<String, String> fingerprint(File folder) throws Exception
    {
        Map<String, String> files = new TreeMap<>();

        java.nio.file.Path root = folder.toPath();

        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");

        java.util.List<java.nio.file.Path> found = new java.util.ArrayList<>();

        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(root))
        {
            walk.filter(Files::isRegularFile).forEach(found::add);
        }

        for (java.nio.file.Path file : found)
        {
            files.put(root.relativize(file).toString().replace('\\', '/'),
                java.util.Base64.getEncoder().encodeToString(digest.digest(Files.readAllBytes(file))));
        }

        return files;
    }

    /** Everything the setup keeps on disk under the sandbox, by file. */
    public static Map<String, String> setup(File sandbox) throws Exception
    {
        Map<String, String> out = new TreeMap<>();

        java.nio.file.Path root = new File(sandbox, "config" + File.separator + "autonomy").toPath();

        try (java.util.stream.Stream<java.nio.file.Path> walk = Files.walk(root))
        {
            for (java.nio.file.Path file : (Iterable<java.nio.file.Path>) walk.filter(Files::isRegularFile)::iterator)
            {
                out.put(root.relativize(file).toString(),
                    text(file.toFile()));
            }
        }

        return out;
    }

    /** A file's text, in UTF-8. */
    public static String text(File file) throws IOException
    {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /** A file's JSON object. */
    public static JSONObject json(File file) throws IOException
    {
        return new JSONObject(text(file));
    }

    /** Every file in a zip, by its path there, with its bytes. */
    public static Map<String, byte[]> entriesOf(File archive) throws Exception
    {
        Map<String, byte[]> held = new TreeMap<>();

        try (ZipFile zip = new ZipFile(archive))
        {
            for (ZipEntry entry : Collections.list(zip.entries()))
            {
                if (!entry.isDirectory()) held.put(entry.getName(), toBytes(zip.getInputStream(entry)));
            }
        }

        return held;
    }

    /** Everything a stream holds; it is closed. */
    public static byte[] toBytes(java.io.InputStream in) throws Exception
    {
        try (java.io.InputStream from = in)
        {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();

            byte[] buffer = new byte[8192];

            for (int n; (n = from.read(buffer)) > 0; ) out.write(buffer, 0, n);

            return out.toByteArray();
        }
    }

    /** The train an archive's setup names on the square `StandingTrain.leaveATrainWhereARunWould` answered, or null. */
    public static String trainOn(Map<String, byte[]> archive, String layout, String[] where)
    {
        String setup = layout + "/config/autonomy/configuration-" + where[0] + ".json";

        assertNotNull(archive.get(setup), "the archive has no " + setup + ": " + archive.keySet());

        JSONObject points = new JSONObject(new String(archive.get(setup), StandardCharsets.UTF_8))
            .getJSONObject("points");

        JSONObject loc = points.optJSONObject(where[1]) == null ? null
            : points.getJSONObject(where[1]).optJSONObject("loc");

        return loc == null ? null : loc.optString("name");
    }
}
