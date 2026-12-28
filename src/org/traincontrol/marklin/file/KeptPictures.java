package org.traincontrol.marklin.file;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.traincontrol.util.Util;

/**
 * The station's pictures kept on this PC (FR-369).  A copy is found by the picture's path, so a station at another
 * address has it too, and its file's name is a hash of that path.  A folder that cannot be used is one without copies.
 */
final class KeptPictures
{
    /** Beside the data files, and in no backup: the station has them. */
    private static final String FOLDER = "tc_station_pictures";

    /** The most bytes the folder holds; the copies confirmed longest ago go first. */
    private static final long LIMIT = 50L * 1024 * 1024;

    /** The copy of the picture at `url`, or null; one that is not whole is removed. */
    static CS2File.Body read(String url)
    {
        File file = of(url);

        if (!file.isFile()) return null;

        try
        {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(file.toPath())));
            int sum = in.readInt();
            String tag = in.readUTF(), date = in.readUTF();
            byte[] bytes = new byte[in.available()];

            in.readFully(bytes);
            if (Arrays.hashCode(bytes) == sum) return new CS2File.Body(bytes, bytes.length, tag, date);
        }
        catch (IOException e)
        {
            // Not whole, as below
        }

        file.delete();
        return null;
    }

    /** Whether the copy was written. */
    static synchronized boolean keep(String url, CS2File.Body picture)
    {
        try
        {
            File file = of(url), folder = file.getParentFile();

            Files.createDirectories(folder.toPath());
            Util.writeAtomically(file, to ->
            {
                DataOutputStream out = new DataOutputStream(to);

                out.writeInt(Arrays.hashCode(picture.bytes));
                out.writeUTF(picture.tag);
                out.writeUTF(picture.date);
                out.write(picture.bytes);
            });

            // Each date read once: another copy may be confirmed meanwhile
            Map<File, Long> dates = new HashMap<>();
            for (File each : folder.listFiles()) dates.put(each, each.lastModified());

            List<File> newestFirst = new ArrayList<>(dates.keySet());
            long size = 0;

            newestFirst.sort(Comparator.comparing(dates::get, Comparator.reverseOrder()));
            for (File each : newestFirst) if ((size += each.length()) > LIMIT) each.delete();

            return true;
        }
        catch (IOException | RuntimeException e)
        {
            return false;
        }
    }

    /** The copy's file, there or not. */
    static File of(String url)
    {
        return new File(Util.dataPath(FOLDER), UUID.nameUUIDFromBytes(url.replaceFirst("https?://[^/]*", "")
            .getBytes(StandardCharsets.UTF_8)).toString());
    }
}
