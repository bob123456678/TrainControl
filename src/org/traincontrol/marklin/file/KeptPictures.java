package org.traincontrol.marklin.file;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.traincontrol.util.Util;

/**
 * The station's pictures kept on this PC (FR-369), each in a file named by a hash of its path, whatever the address.
 */
final class KeptPictures
{
    /** Beside the data files, and in no backup: the station has them. */
    private static final String FOLDER = "tc_station_pictures";

    /** The most bytes the folder holds; the copies confirmed longest ago go first. */
    private static final long LIMIT = 50L * 1024 * 1024;

    /** Copies that are not what the station has, where the folder let them neither be replaced nor go. */
    private static final Set<File> STALE = ConcurrentHashMap.newKeySet();

    /** The copy of the picture at `url`, or null; one that is not whole is removed. */
    static CS2File.Body read(String url)
    {
        File file = of(url);
        if (STALE.contains(file) || !file.isFile()) return null;

        try
        {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(Files.readAllBytes(file.toPath())));
            int sum = in.readInt();
            String version = in.readUTF();
            byte[] bytes = new byte[in.available()];
            in.readFully(bytes);
            if (Arrays.hashCode(bytes) == sum) return new CS2File.Body(bytes, bytes.length, version);
        }
        catch (IOException e)
        {
            // Not whole, as below
        }

        drop(url);
        return null;
    }

    static synchronized void keep(String url, CS2File.Body picture)
    {
        File file = of(url), folder = file.getParentFile();
        try
        {
            Files.createDirectories(folder.toPath());
            Util.writeAtomically(file, to ->
            {
                DataOutputStream out = new DataOutputStream(to);
                out.writeInt(Arrays.hashCode(picture.bytes));
                out.writeUTF(picture.version);
                out.write(picture.bytes);
            });

            File[] kept;
            do kept = folder.listFiles();
            while (Arrays.stream(kept).mapToLong(File::length).sum() > LIMIT
                && Collections.min(Arrays.asList(kept), Comparator.comparingLong(File::lastModified)).delete());
        }
        catch (IOException | RuntimeException e)
        {
            drop(url);
        }
    }

    static void drop(String url)
    {
        File file = of(url);
        if (!file.delete() && file.exists()) STALE.add(file);
    }

    /** The copy's file, there or not. */
    static File of(String url)
    {
        return new File(Util.dataPath(FOLDER), UUID.nameUUIDFromBytes(url.replaceFirst("https?://[^/]*", "")
            .getBytes(StandardCharsets.UTF_8)).toString());
    }
}
