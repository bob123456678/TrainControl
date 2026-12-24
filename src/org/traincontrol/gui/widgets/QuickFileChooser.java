package org.traincontrol.gui.widgets;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Icon;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileFilter;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.filechooser.FileSystemView;
import javax.swing.plaf.basic.BasicFileChooserUI;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.util.I18n;

/**
 * A file chooser whose Look In list is asked of Windows once, ahead of time, rather than every time (OB-323): *"we
 * don't want to sacrifice UX"*.  The list is the shell's own answer, asked off the event thread as the window opens
 * and kept until a drive comes or goes or a Desktop folder changes.
 *
 * Every chooser in TrainControl is one of these - `testSwingSpeaksOurLanguage` looks.
 *
 * @author Adam
 */
public class QuickFileChooser extends javax.swing.JFileChooser
{
    /** The shell's own view of the files, which every chooser used. */
    private static final FileSystemView SHELL = FileSystemView.getFileSystemView();

    /** The Look In list's folders, as the shell last gave them, or null before it has. */
    private static volatile File[] places = null;

    /** What said the shell's answer could change - `landmarks` - when the shell was asked for `places`. */
    private static volatile List<Object> landmarksThen = null;

    /** The Desktop folders, whose own children are most of the list - found by the first ask. */
    private static volatile List<File> desktops = Collections.emptyList();

    /** The ask under way, or the last one; asked at most once at a time. */
    private static FutureTask<File[]> asking = null;

    /** How many times the shell has been asked, for the claims. */
    private static final AtomicInteger asked = new AtomicInteger();

    /** A chooser at the user's default folder. */
    public QuickFileChooser()
    {
        super(new Places());
    }

    /**
     * A chooser at a folder.
     *
     * @param currentDirectoryPath the folder, or null for the user's default
     */
    public QuickFileChooser(String currentDirectoryPath)
    {
        super(currentDirectoryPath, new Places());
    }

    /** The file types every image chooser offers. */
    public static FileNameExtensionFilter imageFilter()
    {
        return new FileNameExtensionFilter("JPEG, PNG, GIF, BMP " + I18n.t("ui.images"),
                "jpg", "png", "gif", "jpeg", "jpe", "bmp");
    }

    /**
     * The folder as the shell's own, and a shortcut's target in place of the shortcut, as Swing does for a chooser on
     * the shell's view (this one is not on it).  Followed, a shortcut to a folder opens it instead of throwing on the
     * event thread, and the shell's folder gives the details view the shell's columns.
     *
     * @param dir the folder
     */
    @Override
    public void setCurrentDirectory(File dir)
    {
        super.setCurrentDirectory(theShellsFolder(dir));
    }

    /**
     * A Save under a name Windows cannot hold says so and leaves the chooser up, whichever export opened it (OB-648).  A
     * name without the offered type's extension gets it, and a file already there is asked about first (OB-653).
     */
    @Override
    public void approveSelection()
    {
        if (getDialogType() == SAVE_DIALOG && getSelectedFile() != null)
        {
            try
            {
                getSelectedFile().toPath();
            }
            catch (InvalidPathException e)
            {
                refuseTheName(getSelectedFile().getName());
                return;
            }

            for (FileFilter type : getChoosableFileFilters())
            {
                if (type instanceof FileNameExtensionFilter && !type.accept(getSelectedFile())) setSelectedFile(new File(
                    getSelectedFile().getPath() + "." + ((FileNameExtensionFilter) type).getExtensions()[0]));
            }

            if (getSelectedFile().isFile() && Dialogs.option(this, this,
                I18n.f("ui.confirmReplaceFile", getSelectedFile().getName()), getUI().getDialogTitle(this),
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, WrappingOptionPaneUI.YES_NO_OPTS,
                WrappingOptionPaneUI.YES_NO_OPTS[1]) != 0) return;
        }

        super.approveSelection();
    }

    /** The type shown before Swing cleared it to list by a pattern. */
    private FileFilter typeShown;

    /** Swing lists by a typed ? or * instead of saving: at a Save that name is refused as the others are (OB-653). */
    @Override
    public void setFileFilter(FileFilter filter)
    {
        boolean pattern = getDialogType() == SAVE_DIALOG && filter != null
            && filter.getClass().getSimpleName().equals("GlobFilter");

        if (filter == null) typeShown = getFileFilter();

        super.setFileFilter(pattern ? typeShown : filter);

        if (pattern) refuseTheName(((BasicFileChooserUI) getUI()).getFileName());
    }

    private void refuseTheName(String name)
    {
        Dialogs.option(this, this, I18n.f("ui.errorFileNameNotAllowed", name), getUI().getDialogTitle(this),
            JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, null);
    }

    /**
     * Asks the shell for the Look In list off the event thread, unless it is being asked already - as the window opens, so
     * the first chooser has it.
     */
    public static void askTheShellAhead()
    {
        theAsk();
    }

    /**
     * The same, and the icons of what is in these folders too (MT-692), so a chooser opening in one paints from the
     * kept icons.
     *
     * @param folders the folders the choosers open in; any that is no folder is passed over
     */
    public static void askTheShellAhead(File... folders)
    {
        theAsk();

        if (folders == null || folders.length == 0) return;

        Thread icons = new Thread(() ->
        {
            for (File folder : folders)
            {
                if (folder == null || !folder.isDirectory()) continue;

                try
                {
                    File[] inside = SHELL.getFiles(folder, true);

                    for (int i = 0; inside != null && i < inside.length && i < ICONS_AHEAD; i++)
                    {
                        Places.iconOf(inside[i]);
                    }
                }
                catch (RuntimeException e)
                {
                    // a folder the shell will not list is simply not fetched ahead
                }
            }
        }, "file chooser icons");

        icons.setDaemon(true);
        icons.start();
    }

    /** How many items of a folder have their icons fetched ahead - a long folder's first screenful and more. */
    private static final int ICONS_AHEAD = 400;

    /**
     * The ask under way, or one started now.
     *
     * @return what it will answer
     */
    private static FutureTask<File[]> theAsk()
    {
        synchronized (QuickFileChooser.class)
        {
            if (asking != null && !asking.isDone()) return asking;

            final FutureTask<File[]> ask = new FutureTask<>(() ->
            {
                if (desktops.isEmpty()) desktops = theDesktops();

                List<Object> now = landmarks();

                File[] found = theShellsPlaces();

                if (found != null)
                {
                    places = found;
                    landmarksThen = now;
                }

                return found;
            });

            asking = ask;

            Thread thread = new Thread(ask, "file chooser places");

            thread.setDaemon(true);
            thread.start();

            return ask;
        }
    }

    /**
     * The Look In list's folders: the shell's last answer while its landmarks are as they were then, and otherwise the ask
     * under way or one asked now, waited for - once, and never two at a time.
     *
     * @return the folders, or null where the shell gives none
     */
    private static File[] thePlaces()
    {
        File[] known = places;

        if (known != null && landmarks().equals(landmarksThen)) return known;

        try
        {
            File[] got = theAsk().get();

            return got != null ? got : known;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();

            return known;
        }
        catch (java.util.concurrent.ExecutionException e)
        {
            return known;
        }
    }

    /**
     * What says the shell's answer may have changed, each read without asking the shell: the drives, and the names of
     * the folders on each Desktop (most of the list).  Its folders, not when it last changed: a file saved to the
     * Desktop changes that, and the list holds no files.
     *
     * @return the drives, then the names of each Desktop's folders
     */
    private static List<Object> landmarks()
    {
        List<Object> out = new ArrayList<>();

        out.add(drives());

        for (File desktop : desktops)
        {
            File[] folders = desktop.listFiles(File::isDirectory);

            Set<String> names = new java.util.TreeSet<>();

            if (folders != null) for (File folder : folders) names.add(folder.getName());

            out.add(names);
        }

        return out;
    }

    /**
     * The Desktop folders: the user's, as the shell names it, and the one every user shares.
     *
     * @return those there are
     */
    private static List<File> theDesktops()
    {
        List<File> out = new ArrayList<>();

        try
        {
            File home = SHELL.getHomeDirectory();

            if (home != null && new File(home.getPath()).isDirectory()) out.add(new File(home.getPath()));
        }
        catch (RuntimeException e)
        {
            // none named
        }

        String shared = System.getenv("PUBLIC");

        if (shared != null && new File(shared, "Desktop").isDirectory()) out.add(new File(shared, "Desktop"));

        return out;
    }

    /** The drives there are now - a list of letters, which asks the shell nothing. */
    private static Set<File> drives()
    {
        File[] roots = File.listRoots();

        return roots == null ? new HashSet<File>() : new HashSet<>(Arrays.asList(roots));
    }

    /**
     * The Look In list's folders as the shell gives them - what Swing asked for itself - or null where it gives none.
     * Through reflection, as everything of `sun.awt.shell` here: it is not on the compiler's public list, and Java 9 and
     * later allow it only to a jar whose manifest exports it, as build.xml's does (FR-236).
     */
    private static File[] theShellsPlaces()
    {
        asked.incrementAndGet();

        try
        {
            Object got = Class.forName("sun.awt.shell.ShellFolder").getMethod("get", String.class)
                .invoke(null, "fileChooserComboBoxFolders");

            return got instanceof File[] && ((File[]) got).length > 0 ? (File[]) got : null;
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e)
        {
            return null;
        }
    }

    /**
     * A folder as the shell's own, following a shortcut to where it leads - or the folder as it was, where the shell
     * cannot say.
     *
     * @param dir a folder, or null
     * @return the shell's folder, or a shortcut's target
     */
    private static File theShellsFolder(File dir)
    {
        if (dir == null) return null;

        try
        {
            Class<?> shell = Class.forName("sun.awt.shell.ShellFolder");

            Object folder = shell.getMethod("getShellFolder", File.class).invoke(null, dir);

            if (Boolean.TRUE.equals(shell.getMethod("isLink").invoke(folder)))
            {
                Object to = shell.getMethod("getLinkLocation").invoke(folder);

                if (to instanceof File) folder = shell.getMethod("getShellFolder", File.class).invoke(null, to);
            }

            return folder instanceof File ? (File) folder : dir;
        }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e)
        {
            return dir;
        }
    }

    /**
     * The shell's view of the files, with the Look In list's folders among its roots - where Swing looks for them when it
     * is not to ask the shell itself.  Which folder is a root for going up is still the shell's answer.
     */
    static final class Places extends FileSystemView
    {
        @Override
        public File[] getRoots()
        {
            File[] known = thePlaces();

            return known != null ? known.clone() : SHELL.getRoots();
        }

        @Override
        public boolean isRoot(File f)
        {
            return SHELL.isRoot(f);
        }

        @Override
        public File createNewFolder(File containingDir) throws IOException
        {
            return SHELL.createNewFolder(containingDir);
        }

        @Override
        public Boolean isTraversable(File f)
        {
            return SHELL.isTraversable(f);
        }

        @Override
        public String getSystemDisplayName(File f)
        {
            return SHELL.getSystemDisplayName(f);
        }

        @Override
        public String getSystemTypeDescription(File f)
        {
            return SHELL.getSystemTypeDescription(f);
        }

        @Override
        public Icon getSystemIcon(File f)
        {
            return iconOf(f);
        }

        /**
         * The icon the shell gives a file, kept once given (MT-692).
         *
         * @param f a file or folder, or null
         * @return its icon, or null
         */
        static Icon iconOf(File f)
        {
            if (f == null) return null;

            String key = f.getPath();

            Icon known = ICONS.get(key);

            if (known != null) return known;

            Icon given = SHELL.getSystemIcon(f);

            if (given != null) ICONS.put(key, given);

            return given;
        }

        /** The icons the shell has given, by path - the most recently used few thousand. */
        private static final Map<String, Icon> ICONS = Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, Icon>(512, 0.75f, true)
            {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Icon> eldest)
                {
                    return size() > 4000;
                }
            });

        @Override
        public boolean isParent(File folder, File file)
        {
            return SHELL.isParent(folder, file);
        }

        @Override
        public File getChild(File parent, String fileName)
        {
            return SHELL.getChild(parent, fileName);
        }

        @Override
        public boolean isFileSystem(File f)
        {
            return SHELL.isFileSystem(f);
        }

        @Override
        public boolean isHiddenFile(File f)
        {
            return SHELL.isHiddenFile(f);
        }

        @Override
        public boolean isFileSystemRoot(File dir)
        {
            return SHELL.isFileSystemRoot(dir);
        }

        @Override
        public boolean isDrive(File dir)
        {
            return SHELL.isDrive(dir);
        }

        @Override
        public boolean isFloppyDrive(File dir)
        {
            return SHELL.isFloppyDrive(dir);
        }

        @Override
        public boolean isComputerNode(File dir)
        {
            return SHELL.isComputerNode(dir);
        }

        @Override
        public File getHomeDirectory()
        {
            return SHELL.getHomeDirectory();
        }

        @Override
        public File getDefaultDirectory()
        {
            return SHELL.getDefaultDirectory();
        }

        @Override
        public File createFileObject(File dir, String filename)
        {
            return SHELL.createFileObject(dir, filename);
        }

        @Override
        public File createFileObject(String path)
        {
            File file = SHELL.createFileObject(path);

            // "b:c.csv" is a name Windows cannot hold, not a new file on drive B as the shell has it (OB-653)
            return path.matches("[A-Za-z]:[^\\\\/].*") && !file.exists() ? new File(path) : file;
        }

        @Override
        public File[] getFiles(File dir, boolean useFileHiding)
        {
            return SHELL.getFiles(dir, useFileHiding);
        }

        @Override
        public File getParentDirectory(File dir)
        {
            return SHELL.getParentDirectory(dir);
        }
    }
}
