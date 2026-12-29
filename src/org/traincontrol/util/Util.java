package org.traincontrol.util;

import java.awt.Desktop;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.lang.reflect.Field;
import java.net.URL;
import java.net.URLConnection;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;
import org.json.JSONObject;

/**
 * Helper functions
 */
public class Util
{
    /** An empty JSONObject that keeps its keys in insertion order (the library's own map is unordered). */
    public static JSONObject orderedJSON() throws NoSuchFieldException, IllegalAccessException
    {
        JSONObject jsonObj = new JSONObject();
        Field map = jsonObj.getClass().getDeclaredField("map");
        map.setAccessible(true);
        map.set(jsonObj, new LinkedHashMap<>());
        map.setAccessible(false);
        return jsonObj;
    }

    /**
     * Opens a URL in a browser
     */
    public static boolean openUrl(String url)
    {
        if(Desktop.isDesktopSupported())
        {
            Desktop desktop = Desktop.getDesktop();

            try
            {
                desktop.browse(new URI(url));
            }
            catch (IOException | URISyntaxException e) {return false;}
        }
        else
        {
            Runtime runtime = Runtime.getRuntime();

            try
            {
                runtime.exec("xdg-open " + url);
            }
            catch (IOException e) {return false;}
        }  
        
        return true;
    }
    
    /**
     * Extension of the temporary file used while a download is in progress
     */
    public static final String PARTIAL_DOWNLOAD_SUFFIX = ".part";

    /**
     * Folder (relative to the working directory) that timestamped backup files are written to.
     */
    public static final String BACKUP_FOLDER = "tc_backup";

    /** The name prefix of a data file's backup, made when the file would not read and is about to be written over. */
    public static final String UNREADABLE_BACKUP_PREFIX = "unreadable";

    /**
     * Where cropped locomotive icons are written (FR-022): beside the application's data, never over the user's photo.
     */
    public static final String LOC_ICON_FOLDER = "tc_loc_icons";

    /** The system property a test run names its own data folder with; see `dataPath`. */
    public static final String DATA_DIR_PROPERTY = "traincontrol.dataDir";

    /** The system property a test run names its own preference node with; see `preferencesFor`. */
    public static final String PREFERENCES_PROPERTY = "traincontrol.preferences";

    /** Where a test run's own preference nodes live, one per run, under the user root. */
    public static final String ISOLATED_PREFERENCES_ROOT = "traincontrol-test-runs";

    /**
     * Where one of the application's data files is: the working directory, unless a test run named a folder of its own
     * in `traincontrol.dataDir`.
     */
    public static String dataPath(String name)
    {
        String folder = System.getProperty(DATA_DIR_PROPERTY);

        if (folder == null || folder.trim().isEmpty()) return name;

        return new File(folder.trim(), name).getPath();
    }

    /**
     * The preference node for a class's package: the user node, unless a test run named a node of its own in
     * `traincontrol.preferences`.  That node starts empty, so a run is the same on any machine and the user's settings
     * never reach it.
     */
    public static java.util.prefs.Preferences preferencesFor(Class<?> owner)
    {
        return preferencesFor(owner, System.getProperty(PREFERENCES_PROPERTY));
    }

    /** {@link #preferencesFor(Class)} for a run of this name, null or blank for none. */
    public static java.util.prefs.Preferences preferencesFor(Class<?> owner, String run)
    {
        return preferencesFor(owner.getPackage().getName(), run);
    }

    /** {@link #preferencesFor(Class, String)} for a package by name, for code that must not compile against it. */
    public static java.util.prefs.Preferences preferencesFor(String packageName, String run)
    {
        String node = packageName.replace('.', '/');

        if (run == null || run.trim().isEmpty()) return java.util.prefs.Preferences.userRoot().node("/" + node);

        return java.util.prefs.Preferences.userRoot().node(ISOLATED_PREFERENCES_ROOT + "/" + run.trim() + "/" + node);
    }

    /**
     * Returns the path a backup file should be written to.  Backups go into a dedicated subfolder
     * ({@link #BACKUP_FOLDER}), which is created if it does not exist.  If the folder cannot be
     * created, the original file name is returned so the backup falls back to the current directory.
     * @param fileName the intended backup file name
     * @return the path to write the backup to
     */
    public static String getBackupPath(String fileName)
    {
        File dir = new File(dataPath(BACKUP_FOLDER));

        if (dir.isDirectory() || dir.mkdirs()) return new File(dir, fileName).getPath();

        // Folder unavailable - fall back to the current directory
        return fileName;
    }

    /**
     * The name an unreadable data file is kept under, beside the backups: {@link #UNREADABLE_BACKUP_PREFIX}, the time
     * to the second (made safe for a file name), then the file's own name.
     */
    public static String unreadableCopyName(long timeMillis, String fileName)
    {
        return UNREADABLE_BACKUP_PREFIX + Conversion.convertSecondsToDatetime(timeMillis).replace(':', '-')
            .replace(' ', '_') + fileName;
    }

    /**
     * Copies a data file that would not read aside, under {@link #unreadableCopyName}, before a save writes over it.
     *
     * @param fileName the data file's own name
     * @return the copy, or null when there is no file to keep
     * @throws IOException when the copy could not be made
     */
    public static File keepUnreadableCopy(String fileName) throws IOException
    {
        File existing = new File(dataPath(fileName));

        if (!existing.exists()) return null;

        File kept = new File(getBackupPath(unreadableCopyName(System.currentTimeMillis(), fileName)));

        Files.copy(existing.toPath(), kept.toPath(), StandardCopyOption.REPLACE_EXISTING);

        return kept;
    }

    /** The folder cropped locomotive icons live in: beside the data files, so a test run's stays its own. */
    public static File locIconFolder()
    {
        return new File(dataPath(LOC_ICON_FOLDER));
    }

    /**
     * Returns the file a cropped locomotive icon should be written to, creating {@link #LOC_ICON_FOLDER} if needed.
     * Unlike getBackupPath there is no fall back to the working directory: an icon among the data files would never be
     * cleaned up.
     *
     * @param fileName the intended file name, already sanitized
     * @return the file to write to, or null if the folder could not be created
     */
    public static File getLocIconFile(String fileName)
    {
        File dir = locIconFolder();

        if (dir.isDirectory() || dir.mkdirs()) return new File(dir, fileName);

        return null;
    }

    /**
     * Whether a URL points at a file this application wrote into {@link #LOC_ICON_FOLDER}: the question that decides
     * whether an icon file may be deleted; everything outside it is the user's own picture.
     *
     * @param url the locomotive's local image URL, may be null
     * @return true only if the URL resolves to a file inside the icon folder
     */
    public static boolean isLocIconFile(String url)
    {
        if (url == null) return false;

        try
        {
            File file = new File(new URI(url));

            File dir = locIconFolder().getCanonicalFile();

            // Canonical, and the parent: a name that walks out of the folder ("..") cannot pass.
            File parent = file.getCanonicalFile().getParentFile();

            return parent != null && parent.equals(dir);
        }
        catch (URISyntaxException | IllegalArgumentException | IOException e)
        {
            // Not a file URL, or unreadable: anything not positively ours is the user's.
            return false;
        }
    }

    /**
     * Removes a file, or a folder and everything under it.  A link (symbolic or junction) is removed itself, never what
     * it points at; it goes no more than 32 folders down.  Never throws: a caller tidying up must not fail over it.
     *
     * @param file what to remove
     * @param depth how deep `file` is in the tree being removed; 0 for its root
     * @return whether everything asked for is gone
     */
    public static boolean deleteTree(File file, int depth)
    {
        if (file == null || depth > 32) return false;

        try
        {
            if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return false;

            if (file.isDirectory() && !isLink(file))
            {
                File[] children = file.listFiles();

                if (children != null)
                {
                    for (File child : children) deleteTree(child, depth + 1);
                }
            }

            return file.delete();
        }
        catch (RuntimeException e)
        {
            return false;
        }
    }

    /**
     * Whether a path is a symbolic link or a Windows junction, which `File.isDirectory` answers true for; true too for
     * a path whose kind cannot be read.
     *
     * @param file the path
     * @return true for a link
     */
    public static boolean isLink(File file)
    {
        try
        {
            java.nio.file.attribute.BasicFileAttributes kind = Files.readAttributes(file.toPath(),
                java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);

            return kind.isSymbolicLink() || kind.isOther();
        }
        catch (IOException | RuntimeException e)
        {
            return true;
        }
    }

    /**
     * For tests: told what `showInFileManager` would do ("open <folder>" or "select <file>"); null for the real one.
     */
    private static volatile java.util.function.Consumer<String> fileManagerForTests;

    /**
     * @param recorder what `showInFileManager` tells instead of starting a file manager, or null for the real one
     */
    public static void fileManagerForTests(java.util.function.Consumer<String> recorder)
    {
        fileManagerForTests = recorder;
    }

    /**
     * Opens the operating system's file manager on the folder a file is in (FR-019): the folder itself, not the file
     * selected in it (OB-311).  Never throws.
     *
     * @param file the file whose folder to open, or null to open the folder given
     * @param folder the folder to fall back to
     */
    public static void showInFileManager(File file, String folder)
    {
        try
        {
            File open = file != null && file.isFile() ? file.getAbsoluteFile().getParentFile()
                : (folder == null ? null : new File(folder).getAbsoluteFile());

            if (open == null || !open.isDirectory()) return;

            if (fileManagerForTests != null)
            {
                fileManagerForTests.accept("open " + open.getAbsolutePath());

                return;
            }

            if (java.awt.Desktop.isDesktopSupported()) java.awt.Desktop.getDesktop().open(open);
        }
        catch (java.io.IOException | RuntimeException e)
        {
            // Silent beyond the log: the backup succeeded, and a second dialog would be noise.
        }
    }

    /**
     * Writes a set of files and folders into one zip (FR-015), one archive because the autonomy setup is keyed by page
     * id.  A source that does not exist is skipped, not an error.
     *
     * @param zip where to write
     * @param sources entry name inside the archive -> file or folder on disk
     * @return what could not be added, empty when everything was
     */
    public static List<String> zipInto(File zip, java.util.Map<String, File> sources)
    {
        List<String> failed = new ArrayList<>();

        if (zip == null || sources == null) return failed;

        File parent = zip.getAbsoluteFile().getParentFile();

        if (parent != null) parent.mkdirs();

        // Each archive has a name of its own, so writeAtomically's sweep never meets a killed backup's staging file;
        // the backup folder, ours alone, is swept of every one
        if (parent != null && BACKUP_FOLDER.equals(parent.getName())) sweepStaleStaging(parent);

        // Staged, so a backup cut off part way leaves nothing under the archive's name
        try
        {
            writeAtomically(zip, staged ->
            {
                try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(staged))
                {
                    for (java.util.Map.Entry<String, File> source : sources.entrySet())
                    {
                        if (source.getValue() == null || !source.getValue().exists()) continue;

                        addToZip(out, source.getValue(), source.getKey(), failed, 0);
                    }
                }
            });
        }
        catch (IOException | RuntimeException e)
        {
            failed.add(zip.getName() + ": " + e);
        }

        return failed;
    }

    /** One file, or one folder and everything under it; `depth` guards against a symlink loop. */
    private static void addToZip(java.util.zip.ZipOutputStream out, File source, String name,
        List<String> failed, int depth)
    {
        if (depth > 32) return;

        try
        {
            if (source.isDirectory())
            {
                File[] children = source.listFiles();

                if (children == null) return;

                for (File child : children) addToZip(out, child, name + "/" + child.getName(), failed, depth + 1);

                return;
            }

            // Read before the entry is begun, so a file that will not read leaves no empty entry
            byte[] content = java.nio.file.Files.readAllBytes(source.toPath());

            out.putNextEntry(new java.util.zip.ZipEntry(name));
            out.write(content);
            out.closeEntry();
        }
        catch (IOException | RuntimeException e)
        {
            // Named individually: a file held open by a sync client is the everyday case.
            failed.add(name + ": " + e);
        }
    }

    // Timeouts for downloads.  The read timeout applies to each individual read, so a stalled transfer
    // fails instead of leaving the download running indefinitely.
    private static final int DOWNLOAD_CONNECT_TIMEOUT_MS = 5000;
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 15000;

    /**
     * Receives the stream that writeAtomically is staging into.  A plain Consumer cannot be used
     * because everything worth writing this way throws IOException.
     */
    @FunctionalInterface
    public interface StreamWriter
    {
        void write(OutputStream out) throws IOException;
    }

    /**
     * Makes a page name safe to use as a local filename: a path separator or forbidden character could land the write
     * outside the layouts folder.  Applied on both sides on purpose (the local read locates a page by the name in the
     * index).  Here, not on CS2File, because LayoutDiagram in base must not reach into the Marklin package; only
     * unusable characters are replaced, so existing local layouts load as before.
     *
     * @param name the page name
     * @return the name with anything unusable replaced by an underscore
     */
    public static String sanitizeFilename(String name)
    {
        if (name == null) return null;

        return name.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1F]", "_");
    }

    /** Whether a drive's refusal to force a staged file to disk was logged; once a session is enough. */
    private static final java.util.concurrent.atomic.AtomicBoolean forceRefusalLogged =
        new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Writes a file without ever leaving the target truncated: the content is staged in a sibling file and moved into
     * place only once complete; a failed write or move deletes the staging file and leaves the previous contents.
     *
     * @param target the file to end up with
     * @param body writes the content to the stream it is given; need not close it
     */
    public static void writeAtomically(File target, StreamWriter body) throws IOException
    {
        File folder = target.getAbsoluteFile().getParentFile();

        sweepStaleStaging(folder, java.util.regex.Pattern.quote(target.getName()));

        // A name of its own, so two writes of one file at once cannot share it
        File staging = File.createTempFile(target.getName() + ".tmp", PARTIAL_DOWNLOAD_SUFFIX, folder);

        stagingInProgress.add(staging);

        try
        {
            // Buffered: a database went out in 29,000 writes, too slow for the session's end on a busy computer (OB-843)
            try (OutputStream out = new java.io.BufferedOutputStream(new FileOutputStream(staging)))
            {
                body.write(out);

                out.flush();
            }

            // On disk before the move, or a power cut can leave the target empty.  A handle of its own, as the body may
            // close the stream.  A drive that refuses (a network share, a OneDrive placeholder) still gets the file.
            try (java.nio.channels.FileChannel written = java.nio.channels.FileChannel.open(staging.toPath(),
                java.nio.file.StandardOpenOption.WRITE))
            {
                written.force(true);
            }
            catch (IOException refused)
            {
                if (!forceRefusalLogged.getAndSet(true))
                {
                    java.util.logging.Logger.getLogger(Util.class.getName()).log(java.util.logging.Level.WARNING,
                        "Saved files cannot be forced to disk here; saving without", refused);
                }
            }
        }
        catch (IOException | RuntimeException e)
        {
            // The half-written staging file is worthless and would otherwise accumulate beside the
            // target.  The target itself has not been touched, which is the point of all this.
            staging.delete();

            stagingInProgress.remove(staging);

            throw e;
        }

        // The staging file goes either way, so a failed move (a target held open on Windows) leaves no `.part` beside a
        // corrupt target; nothing reads it.
        try
        {
            try
            {
                Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            }
            catch (IOException refused)
            {
                replaceInSteps(staging, target);
            }
        }
        catch (IOException moveFailed)
        {
            try
            {
                staging.delete();
            }
            catch (RuntimeException cannotTidy)
            {
                // Nothing: the move's failure is what the caller needs to hear about.
            }

            throw moveFailed;
        }
        finally
        {
            stagingInProgress.remove(staging);
        }
    }

    /** Replaces a file whose reader shares it, which Windows refuses in one step (OB-800). */
    private static void replaceInSteps(File staging, File target) throws IOException
    {
        // Not by REPLACE_EXISTING: it deletes the target, which is gone if the move then fails.  A kill midway leaves the
        // old contents in `.part.old`, which `putBack` returns.
        boolean replaces = target.exists();
        File old = new File(staging.getPath() + ".old");

        if (replaces)
        {
            // Refused as before, though it could be renamed
            if (!target.isFile() || !target.canWrite()) throw new java.nio.file.AccessDeniedException(target.getPath());

            try
            {
                Files.move(target.toPath(), old.toPath());
            }
            catch (java.nio.file.FileSystemException held)
            {
                // The user reads this message: the file's own name only
                throw new java.nio.file.FileSystemException(target.getPath(), null, held.getReason());
            }
        }

        try
        {
            Files.move(staging.toPath(), target.toPath());
        }
        catch (IOException failed)
        {
            // Another save was first: its file stays
            if (!target.exists())
            {
                if (replaces) Files.move(old.toPath(), target.toPath());
            }
            else if (!old.delete()) old.deleteOnExit();

            throw failed;
        }

        if (replaces && !old.delete()) old.deleteOnExit();
    }

    /**
     * The first of these files that cannot be replaced now, asked again for `waitMs` unless it is write-protected; null
     * when all can (OB-777).  Only Windows keeps an open or write-protected file from being replaced, and there a
     * rename to its own name fails while one is held and changes nothing, no time stamp either, while it is not.
     */
    public static File notReplaceable(Iterable<File> files, long waitMs)
    {
        final long until = System.nanoTime() + waitMs * 1_000_000;
        for (File file : files)
        {
            while (File.separatorChar == '\\' && file.exists() && !(file.canWrite() && file.renameTo(file)))
            {
                if (!file.canWrite() || System.nanoTime() - until >= 0) return file;
                try
                {
                    Thread.sleep(50);
                }
                catch (InterruptedException stop)
                {
                    Thread.currentThread().interrupt();
                    return file;
                }
            }
        }
        return null;
    }

    /** The staging files of the writes under way, which a sweep leaves alone however old. */
    private static final Set<File> stagingInProgress = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** How old a staging file no write owns must be before the next write of its target takes it as a killed write's. */
    private static final long STALE_STAGING_MS = 60_000;

    /** Sweeps a folder of what killed writes left, before its files are read: `sweepStaleStaging`, for every target. */
    public static void sweepStaleStaging(File folder)
    {
        sweepStaleStaging(folder, ".*");
    }

    /**
     * Clears what killed writes left for targets matching the pattern `target`, and no write owns: a file one took away
     * and did not replace is put back, the newest contents first (OB-811), and the rest is deleted once a minute old.
     */
    private static void sweepStaleStaging(File folder, String target)
    {
        File[] left = folder.listFiles((at, name) -> name.matches(target + "\\.tmp\\d+\\.part(\\.old)?"));

        if (left == null) return;

        // By the new contents' time, and those first: the replaced file's own may be from another clock
        java.util.Arrays.sort(left, java.util.Comparator.comparingLong((File one) ->
            new File(one.getPath().replaceFirst("\\.old$", "")).lastModified()).reversed().thenComparing(File::getName));

        for (File one : left)
        {
            if (stagingInProgress.stream().anyMatch(mine -> one.getName().startsWith(mine.getName()))) continue;

            // Litter, not data: retried at the next write
            if (!putBack(one) && System.currentTimeMillis() - one.lastModified() > STALE_STAGING_MS) one.delete();
        }
    }

    /** Gives a killed `replaceInSteps`'s file its name again, if the target is gone; whether the sweep leaves it alone. */
    private static boolean putBack(File left)
    {
        String staging = left.getPath().replaceFirst("\\.old$", "");
        File target = new File(staging.replaceFirst("\\.tmp\\d+\\.part$", ""));

        // Both are there after a kill between the moves, the new contents whole.  Old ones alone were replaced, but could
        // not be deleted, and their target was then deleted on purpose: they stay, in case it was not.
        if (target.exists() || !new File(staging + ".old").exists()) return false;
        if (!new File(staging).exists()) return true;

        try
        {
            // Another TrainControl may be between its two moves just now
            Thread.sleep(200);

            Files.move(left.toPath(), target.toPath());

            return true;
        }
        catch (IOException stays)
        {
            // Kept for a later sweep while the file is missing
            return !target.exists();
        }
        catch (InterruptedException stop)
        {
            Thread.currentThread().interrupt();

            return true;
        }
    }

    /**
     * Downloads a file from a URL
     * @throws IOException
     */
    public static void downloadFile(String fileURL, File saveOutputFile) throws IOException
    {
        downloadFile(fileURL, saveOutputFile, null);
    }

    /**
     * Downloads a file from a URL, reporting progress as it goes.
     * The output file is written under a temporary name and only renamed once complete,
     * so that an interrupted download never looks like a finished one.
     * @param progress - receives the percentage downloaded, or -1 if the size is unknown
     * @throws IOException
     */
    public static void downloadFile(String fileURL, File saveOutputFile, IntConsumer progress) throws IOException
    {
        URL url = new URL(fileURL);
        URLConnection connection = url.openConnection();

        connection.setConnectTimeout(DOWNLOAD_CONNECT_TIMEOUT_MS);
        connection.setReadTimeout(DOWNLOAD_READ_TIMEOUT_MS);

        // GitHub answers 406 to a release download that does not accept a binary file
        connection.setRequestProperty("Accept", "application/octet-stream");

        File partialFile = new File(saveOutputFile.getAbsolutePath() + PARTIAL_DOWNLOAD_SUFFIX);

        long totalBytes = connection.getContentLengthLong();
        long readBytes = 0;

        // Starts out of range, so that the first read always reports, even when the size is unknown
        int lastPercent = -2;

        try (InputStream inputStream = new BufferedInputStream(connection.getInputStream());
             FileOutputStream outputStream = new FileOutputStream(partialFile.getAbsolutePath()))
        {
            byte[] buffer = new byte[8192];
            int bytesRead;

            while ((bytesRead = inputStream.read(buffer)) != -1)
            {
                outputStream.write(buffer, 0, bytesRead);
                readBytes += bytesRead;

                if (progress != null)
                {
                    // Capped, in case the server under-reports the content length
                    int percent = totalBytes > 0 ? (int) Math.min(100, readBytes * 100 / totalBytes) : -1;

                    // Only report changes, so that we don't flood the caller
                    if (percent != lastPercent)
                    {
                        lastPercent = percent;
                        progress.accept(percent);
                    }
                }
            }
        }
        catch (IOException e)
        {
            partialFile.delete();

            throw e;
        }

        Files.move(partialFile.toPath(), saveOutputFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
    
    /**
     * Parses the release version from getLatestReleaseInfo (i.e. TrainControl v2.3.0 -> 2.3.0), found by the number
     * rather than by the letter: a name with no "v" or another "v" must not throw or return a piece of the name.
     *
     * @return the version, or null when the name carries no number
     */
    public static String parseReleaseVersion(JSONObject gitHubReleaseInfo)
    {
        String name = gitHubReleaseInfo.getString("name");

        // The number after the "v" first (the first number outright gives "2026" for "TrainControl 2026 Edition
        // v3.0.0"); the "v" must be a left boundary and the longest anchored match wins, so "CS3 v2.6 compatibility -
        // TrainControl v3.0.0" does not report 2.6.
        java.util.regex.Matcher tagged = java.util.regex.Pattern
            .compile("(?<![A-Za-z0-9])[vV]([0-9]+(?:[.][0-9]+)*)").matcher(name);

        String anchored = null;

        while (tagged.find())
        {
            if (anchored == null || tagged.group(1).length() > anchored.length()) anchored = tagged.group(1);
        }

        if (anchored != null) return anchored;

        // No "v" at all: the longest version-shaped number wins over a stray year or build number.
        java.util.regex.Matcher version =
            java.util.regex.Pattern.compile("[0-9]+(?:[.][0-9]+)*").matcher(name);

        // Null rather than a guess.
        String best = null;

        while (version.find())
        {
            if (best == null || version.group().length() > best.length()) best = version.group();
        }

        return best;
    }
    
    /**
     * Parses the release download URL from getLatestReleaseInfo
     */
    public static String parseDownloadURL(JSONObject gitHubReleaseInfo)
    {
        return gitHubReleaseInfo.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
    }
    
    /** The size in bytes of the release download, or -1 where the release gives none (FR-125). */
    public static long parseDownloadSize(JSONObject gitHubReleaseInfo)
    {
        return gitHubReleaseInfo.getJSONArray("assets").getJSONObject(0).optLong("size", -1);
    }

    /** The release download's digest, `sha256:<hex>`, or null where the release gives none (FR-125). */
    public static String parseDownloadDigest(JSONObject gitHubReleaseInfo)
    {
        String digest = gitHubReleaseInfo.getJSONArray("assets").getJSONObject(0).optString("digest", "");

        return digest.trim().isEmpty() ? null : digest.trim();
    }
    
    /**
     * Parses the release page URL from getLatestReleaseInfo
     */
    public static String parseReleaseURL(JSONObject gitHubReleaseInfo)
    {
        return gitHubReleaseInfo.getString("html_url");
    }
    
    /**
     * Escapes data for a CSV
     */
    public static String escapeCsv(String input)
    {
        if (input == null) return "";

        boolean needsQuotes = input.contains(",") || input.contains("\"") || input.contains("\n");
        String escaped = input.replace("\"", "\"\"");

        if (needsQuotes)
        {
            return "\"" + escaped + "\"";
        }
        else
        {
            return escaped;
        }
    }

    /**
     * Names in the order a person reads them (MT-865): by their letters (`byLetters`), a run of digits by its value
     * (ParkingTrack4 before ParkingTrack10); names that read the same fall back to plain order, so only equal names tie.
     *
     * @param a one name
     * @param b the other
     * @return negative, zero or positive, as Comparator
     */
    public static int compareAsRead(String a, String b)
    {
        String p = plain(a);
        String q = plain(b);
        int i = 0;
        int j = 0;

        while (i < p.length() && j < q.length())
        {
            char x = p.charAt(i);
            char y = q.charAt(j);

            if (Character.isDigit(x) && Character.isDigit(y))
            {
                int endA = i;
                int endB = j;

                while (endA < p.length() && Character.isDigit(p.charAt(endA))) endA++;
                while (endB < q.length() && Character.isDigit(q.charAt(endB))) endB++;

                // Leading zeros aside, the longer run is the larger number; equal lengths compare digit by digit
                String m = p.substring(i, endA).replaceFirst("^0+(?=.)", "");
                String n = q.substring(j, endB).replaceFirst("^0+(?=.)", "");

                int byValue = m.length() != n.length() ? m.length() - n.length() : m.compareTo(n);

                if (byValue != 0) return byValue;

                i = endA;
                j = endB;
                continue;
            }

            if (x != y) return Character.compare(x, y);

            i++;
            j++;
        }

        int byLength = (p.length() - i) - (q.length() - j);

        return byLength != 0 ? byLength : a.compareTo(b);
    }

    /**
     * Names by their letters, the same on every machine.  Both are put in lower case, lose the accents Unicode splits
     * off ("\u00d6lberg" among the O's), and have \u00df, \u00e6, \u0153, \u00fe, \u00f0, \u0111, \u00f8 and \u0142 written as
     * ss, ae, oe, th, d, d, o and l ("Stra\u00dfe" beside "Strasse"); then they compare character by character, so a
     * space comes before any letter ("Main Yard" before "Mainline").  Callers break the ties.
     *
     * @param a one name
     * @param b the other
     * @return negative, zero or positive, as Comparator
     */
    public static int byLetters(String a, String b)
    {
        return plain(a).compareTo(plain(b));
    }

    /** Lower case for comparing with a fixed word: Locale.ROOT, with the Turkish dotted and dotless I read as I. */
    public static String foldCase(String text)
    {
        return text.replace('\u0130', 'I').replace('\u0131', 'i').toLowerCase(Locale.ROOT);
    }

    private static String plain(String name)
    {
        return Normalizer.normalize(name.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .replace("\u00df", "ss").replace("\u00e6", "ae").replace("\u0153", "oe").replace("\u00fe", "th")
            .replace("\u00f0", "d").replace("\u0111", "d").replace("\u00f8", "o").replace("\u0142", "l");
    }
}
