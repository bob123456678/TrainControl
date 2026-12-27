package org.traincontrol.gui.app;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.ObjectInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;
import org.traincontrol.gui.layout.LayoutFileActions;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * File &gt; Restore from Backup (FR-124): puts back what `BackupAction` wrote.  The archive is read whole and checked
 * before anything is written, the user is shown what each part replaces, and a full backup of the data as it is now is
 * taken first, named as taken before a restore, so the restore can be undone by restoring that file.
 *
 * Nothing is reloaded in place, so TrainControl closes without the exit's saves once anything is written.
 */
public final class RestoreAction
{
    /** Ends the name of the backup taken before a restore. */
    public static final String BEFORE_RESTORE_SUFFIX = "-before-restore.zip";

    /** What a restore asks of the main window. */
    public interface Main extends BackupAction.Main
    {
        void askAboutHeldFiles();
        BackupAction.BackupOutcome backupData(boolean askAboutTheStationLayout);
        void captureRunningLayout();
        boolean closeTheEditors();
        void dispose();
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source);
        boolean refuseWhileASyncRuns();
        void saveIfTheSessionEnds(boolean saves);
    }
    private final Main ui;

    public RestoreAction(Main ui)
    {
        this.ui = ui;
    }

    /** Asks for an archive, shows what it holds, and restores it on Restore.  The event thread; run gates asked first. */
    public void restoreFromBackup()
    {
        // Its restore sets the layout folder: not while a sync runs, as the other layout doors (MT-996)
        if (this.ui.refuseWhileASyncRuns()) return;

        final String title = I18n.t("ui.main.titleRestoreData");

        JFileChooser fc = new QuickFileChooser(new File(Util.getBackupPath("x")).getAbsoluteFile().getParent());

        fc.setDialogTitle(title);
        fc.setAcceptAllFileFilterUsed(false);
        fc.setFileFilter(new FileNameExtensionFilter(I18n.t("ui.zipFile"), "zip"));

        if (fc.showOpenDialog(this.ui.frame()) != JFileChooser.APPROVE_OPTION) return;

        final File chosen = fc.getSelectedFile();

        final Archive archive;

        try
        {
            archive = Archive.read(chosen, this.ui.getModel());
        }
        catch (Refused refused)
        {
            JOptionPane.showMessageDialog(this.ui.frame(), refused.getMessage(), title, JOptionPane.ERROR_MESSAGE);

            return;
        }

        final File layoutTo = archive.layoutName == null ? null
            : layoutDestination(archive, this.ui.localLayoutPath());

        Object[] choices = {I18n.t("ui.restoreButton"), I18n.t("ui.cancel")};

        if (JOptionPane.showOptionDialog(this.ui.frame(),
            I18n.f("ui.confirmRestore", chosen.getName(), archive.parts(layoutTo)), title,
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[1]) != 0) return;

        // A route can start while the question is up; the exit's question about unsaved windows, as this ends in one
        if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame()) || !this.ui.closeTheEditors()) return;

        // Where a stopped run left the trains, into the setup before the backup taken first and the exit without saves
        this.ui.captureRunningLayout();
        // And what was kept for want of a file that can be written, which the exit below would drop (OB-777)
        this.ui.askAboutHeldFiles();

        final String[] said = new String[1];

        // Whether anything was written, and whether all of it was
        final boolean[] wrote = new boolean[2];

        // Nor may the end of the Windows session save over it; the backup saves first
        this.ui.saveIfTheSessionEnds(false);

        BusyDialog.run(this.ui.frame(), I18n.t("ui.busyRestoring"), () ->
        {
            BackupAction.BackupOutcome shadow = this.ui.backupData(false);

            if (!shadow.isComplete())
            {
                said[0] = I18n.f("ui.errorRestoreNoShadowBackup", String.join(", ", shadow.unsaved));

                return;
            }

            File named = new File(shadow.archive.getPath().replaceFirst("\\.zip$", BEFORE_RESTORE_SUFFIX));

            File kept = shadow.archive.renameTo(named) ? named : shadow.archive;

            recordTheLayoutFolder(kept);

            wrote[0] = true;

            try
            {
                archive.writeLayout(layoutTo);

                if (layoutTo != null) LayoutFileActions.layoutFolderIs(layoutTo.getPath());

                archive.writeData();

                said[0] = I18n.f("ui.infoRestoreComplete", chosen.getName(), kept.getName());

                wrote[1] = true;
            }
            catch (IOException | RuntimeException e)
            {
                said[0] = I18n.f("ui.errorRestoreStopped", String.valueOf(e), kept.getName());
            }

            if (this.ui.getModel() != null) this.ui.getModel().log(said[0]);
        },
        () ->
        {
            if (!wrote[0]) this.ui.saveIfTheSessionEnds(true);

            JOptionPane.showMessageDialog(this.ui.frame(), said[0], title,
                wrote[1] ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.ERROR_MESSAGE);

            if (wrote[0]) closeWithoutSaving();
        });
    }

    /** Names the open layout's folder in the backup taken before a restore, so restoring that file goes back to it. */
    private void recordTheLayoutFolder(File shadow)
    {
        String open = this.ui.localLayoutPath();

        if (open == null || open.isEmpty()) return;

        try (FileSystem zip = FileSystems.newFileSystem(shadow.toPath(), (ClassLoader) null))
        {
            Files.write(zip.getPath(Archive.LAYOUT_FOLDER), new File(open).getAbsolutePath()
                .getBytes(StandardCharsets.UTF_8));
        }
        catch (IOException | RuntimeException e)
        {
            // Without it the file restores as any other backup does
            if (this.ui.getModel() != null) this.ui.getModel().log(String.valueOf(e));
        }
    }

    /** Ends the program without `WindowClosed`'s saves, which would write the state from before the restore. */
    private void closeWithoutSaving()
    {
        this.ui.dispose();

        System.exit(0);
    }

    /**
     * Where an archived layout goes: the open layout when it has the archived name; else the folder a backup taken
     * before a restore names, while it holds exactly the archived layout; else a folder of that name beside the data
     * files, else, when that already holds a layout, a new one beside it.  Only the open layout's files are changed,
     * and the backup taken first holds them.  A File &gt; Backup archive keeps the folder's name, not its place.
     */
    private static File layoutDestination(Archive archive, String open)
    {
        String name = archive.layoutName;

        if (open != null && !open.isEmpty())
        {
            File current = new File(open).getAbsoluteFile();

            if (current.equals(new File(current.getParentFile(), name))) return current;
        }

        if (archive.layoutFolder != null)
        {
            File left = new File(archive.layoutFolder).getAbsoluteFile();

            if (left.getName().equals(name) && archive.isHeldBy(new File(left, Archive.CONFIG))) return left;
        }

        File beside = new File(Util.dataPath(name)).getAbsoluteFile();

        for (int n = 2; new File(beside, "config").exists(); n++)
        {
            beside = new File(Util.dataPath(name + "-restored" + (n == 2 ? "" : "-" + n))).getAbsoluteFile();
        }

        return beside;
    }

    /** Why an archive will not be restored, in words for the user. */
    static final class Refused extends Exception
    {
        Refused(String message)
        {
            super(message);
        }
    }

    /** An archive's parts, read and checked; mirrors what `BackupAction.writeTheBackup` puts in. */
    static final class Archive
    {
        static final String CONFIG = "config";

        /** In a backup taken before a restore only: the folder its layout was in. */
        static final String LAYOUT_FOLDER = "before-restore-layout-folder.txt";

        byte[] locomotives;
        byte[] windowState;
        byte[] autonomyFile;
        String layoutName;
        String layoutFolder;

        /** Under the layout's `config`, and under the icon folder, by their path there. */
        final Map<String, byte[]> layout = new TreeMap<>();
        final Map<String, byte[]> icons = new TreeMap<>();

        /** What is in the archive and not put back: the Central Station's copy, and anything this version does not know. */
        final Set<String> left = new TreeSet<>();

        static Archive read(File zip, ViewListener model) throws Refused
        {
            Archive read = new Archive();

            String notABackup = I18n.f("ui.errorRestoreNotABackup", zip.getName());

            try (ZipFile file = new ZipFile(zip))
            {
                for (ZipEntry entry : Collections.list(file.entries()))
                {
                    if (entry.isDirectory()) continue;

                    try (InputStream in = file.getInputStream(entry))
                    {
                        if (!read.take(entry.getName(), bytesOf(in))) throw new Refused(notABackup);
                    }
                }
            }
            catch (IOException | RuntimeException unreadable)
            {
                throw new Refused(notABackup);
            }

            if (read.locomotives == null && read.windowState == null) throw new Refused(notABackup);

            if (read.locomotives != null && !readsAsALocomotiveDatabase(read.locomotives, model))
            {
                throw unreadable(zip, MarklinControlStation.DATA_FILE_NAME);
            }

            if (read.windowState != null && !readsAsAList(read.windowState, ObjectInputStream::new))
            {
                throw unreadable(zip, BackupAction.DATA_FILE_NAME);
            }

            if (read.layoutName != null && !read.layout.containsKey("gleisbild.cs2"))
            {
                throw unreadable(zip, read.layoutName + "/" + CONFIG + "/gleisbild.cs2");
            }

            return read;
        }

        private static byte[] bytesOf(InputStream in) throws IOException
        {
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            byte[] buffer = new byte[8192];

            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);

            return out.toByteArray();
        }

        private static Refused unreadable(File zip, String part)
        {
            return new Refused(I18n.f("ui.errorRestoreUnreadable", zip.getName(), part));
        }

        /** Files one entry; false for a name that is no backup's (one leaving its folder, or a second layout). */
        private boolean take(String name, byte[] content)
        {
            String[] at = name.split("/", -1);

            for (String step : at)
            {
                if (step.isEmpty() || ".".equals(step) || "..".equals(step) || step.contains("\\") || step.contains(":"))
                {
                    return false;
                }
            }

            String rest = at.length > 1 ? name.substring(at[0].length() + 1) : "";

            if (at.length == 1 && MarklinControlStation.DATA_FILE_NAME.equals(name)) locomotives = content;
            else if (at.length == 1 && BackupAction.DATA_FILE_NAME.equals(name)) windowState = content;
            else if (at.length == 1 && BackupAction.AUTONOMY_FILE_NAME.equals(name)) autonomyFile = content;
            else if (at.length == 1 && LAYOUT_FOLDER.equals(name)) layoutFolder = new String(content, StandardCharsets.UTF_8);
            else if (at.length == 1 && "routes.json".equals(name))
            {
                // The routes are in the locomotive database too; this export is for Import Routes
            }
            else if (at.length > 1 && Util.LOC_ICON_FOLDER.equals(at[0])) icons.put(rest, content);
            else if ("central-station-layout".equals(at[0])) left.add(at[0]);
            else if (at.length > 2 && CONFIG.equals(at[1]))
            {
                if (layoutName != null && !layoutName.equals(at[0])) return false;

                layoutName = at[0];

                layout.put(rest.substring(CONFIG.length() + 1), content);
            }
            else left.add(at[0]);

            return true;
        }

        /** Through the station's own reader, which knows the older formats, without loading it or touching its mark. */
        private static boolean readsAsALocomotiveDatabase(byte[] content, ViewListener model)
        {
            return model instanceof MarklinControlStation
                && readsAsAList(content, ((MarklinControlStation) model)::databaseReader);
        }

        private interface Reader
        {
            ObjectInputStream open(InputStream in) throws IOException;
        }

        private static boolean readsAsAList(byte[] content, Reader reader)
        {
            try (ObjectInputStream in = reader.open(new ByteArrayInputStream(content)))
            {
                return in.readObject() instanceof List;
            }
            catch (IOException | ClassNotFoundException | RuntimeException e)
            {
                return false;
            }
        }

        /**
         * Whether `config` holds exactly the archived layout's files, byte for byte, and no link below it; a `config`
         * that is itself a link is followed, as `writeLayout` writes through it.
         */
        boolean isHeldBy(File config)
        {
            Map<String, byte[]> found = new TreeMap<>();

            Path root = config.toPath();

            try (java.util.stream.Stream<Path> walk = Files.walk(root, java.nio.file.FileVisitOption.FOLLOW_LINKS))
            {
                for (Path file : (Iterable<Path>) walk::iterator)
                {
                    if (!file.equals(root) && Util.isLink(file.toFile())) return false;

                    if (!Files.isDirectory(file)) found.put(root.relativize(file).toString().replace('\\', '/'),
                        Files.readAllBytes(file));
                }
            }
            catch (IOException | RuntimeException e)
            {
                return false;
            }

            if (!found.keySet().equals(layout.keySet())) return false;

            for (Map.Entry<String, byte[]> file : layout.entrySet())
            {
                if (!Arrays.equals(file.getValue(), found.get(file.getKey()))) return false;
            }

            return true;
        }

        /** The confirmation's list: each part and what it replaces. */
        String parts(File layoutTo)
        {
            List<String> lines = new ArrayList<>();

            if (locomotives != null) lines.add(I18n.t("ui.restorePartLocomotives"));
            if (windowState != null) lines.add(I18n.t("ui.restorePartWindowState"));
            if (!icons.isEmpty()) lines.add(I18n.t("ui.restorePartIcons"));
            if (autonomyFile != null) lines.add(I18n.t("ui.restorePartAutonomyFile"));
            if (layoutName != null) lines.add(I18n.f("ui.restorePartLayout", layoutName, layoutTo.getPath()));

            StringBuilder said = new StringBuilder();

            for (String line : lines) said.append("• ").append(line).append('\n');

            if (!left.isEmpty()) said.append('\n').append(I18n.f("ui.restoreNotRestored", String.join(", ", left)));

            List<String> kept = new ArrayList<>();

            for (Map.Entry<String, byte[]> file : layout.entrySet())
            {
                if (layoutTo != null && keepsWhatIsThere(new File(new File(layoutTo, CONFIG), file.getKey()), file.getValue()))
                {
                    kept.add(file.getKey());
                }
            }

            for (Map.Entry<String, byte[]> icon : icons.entrySet())
            {
                if (keepsWhatIsThere(new File(Util.locIconFolder().getAbsoluteFile(), icon.getKey()), icon.getValue()))
                {
                    kept.add(icon.getKey());
                }
            }

            if (autonomyFile != null && keepsWhatIsThere(new File(BackupAction.AUTONOMY_FILE_NAME), autonomyFile))
            {
                kept.add(BackupAction.AUTONOMY_FILE_NAME);
            }

            if (!kept.isEmpty()) said.append('\n').append(I18n.f("ui.restoreKeptAsNow", String.join(", ", kept)));

            return said.toString().trim();
        }

        /**
         * An empty entry is a file an older backup could not read (it began the entry before reading): it never empties
         * a file that has content.
         */
        private static boolean keepsWhatIsThere(File file, byte[] content)
        {
            return content.length == 0 && file.length() > 0;
        }

        /**
         * The layout's `config` emptied and written again, so a file added since the backup does not stay; a `config`
         * that is itself a link is written through.
         */
        void writeLayout(File to) throws IOException
        {
            if (layoutName == null) return;

            File config = new File(to, CONFIG);

            Map<String, byte[]> writing = new TreeMap<>(layout);

            for (Map.Entry<String, byte[]> file : writing.entrySet())
            {
                File now = new File(config, file.getKey());

                if (keepsWhatIsThere(now, file.getValue())) file.setValue(Files.readAllBytes(now.toPath()));
            }

            if (config.isDirectory() && Util.isLink(config))
            {
                File[] children = config.listFiles();

                if (children == null) throw new IOException(config.getPath());

                for (File child : children)
                {
                    if (!Util.deleteTree(child, 0)) throw new IOException(child.getPath());
                }
            }
            else if (config.exists() && !Util.deleteTree(config, 0)) throw new IOException(config.getPath());

            for (Map.Entry<String, byte[]> file : writing.entrySet()) write(new File(config, file.getKey()), file.getValue());
        }

        /** Where `BackupAction` took each from; icons are added to the folder, as other locomotives may use the rest. */
        void writeData() throws IOException
        {
            if (locomotives != null) atomically(Util.dataPath(MarklinControlStation.DATA_FILE_NAME), locomotives);
            if (windowState != null) atomically(Util.dataPath(BackupAction.DATA_FILE_NAME), windowState);
            if (autonomyFile != null && !keepsWhatIsThere(new File(BackupAction.AUTONOMY_FILE_NAME), autonomyFile))
            {
                atomically(BackupAction.AUTONOMY_FILE_NAME, autonomyFile);
            }

            File iconFolder = Util.locIconFolder().getAbsoluteFile();

            for (Map.Entry<String, byte[]> icon : icons.entrySet())
            {
                File file = new File(iconFolder, icon.getKey());

                if (!keepsWhatIsThere(file, icon.getValue())) write(file, icon.getValue());
            }
        }

        private static void atomically(String path, byte[] content) throws IOException
        {
            Util.writeAtomically(new File(path), out -> out.write(content));
        }

        private static void write(File file, byte[] content) throws IOException
        {
            File parent = file.getAbsoluteFile().getParentFile();

            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException(parent.getPath());

            Files.write(file.toPath(), content);
        }
    }
}
