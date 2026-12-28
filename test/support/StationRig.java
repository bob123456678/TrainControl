package support;

import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;

/**
 * A model syncing with a stand-in station, set up and taken down in one place: the station answers as the function
 * says, the model starts from an empty data folder and a sandboxed layout folder, and the log is kept.  The station
 * address is the stand-in's until the rig is closed.
 *
 * @author Adam
 */
public final class StationRig implements AutoCloseable
{
    public final StandInStation station;

    public final MarklinControlStation model;

    private final LayoutSandbox sandbox;

    private final String dataDir = System.getProperty(Util.DATA_DIR_PROPERTY);

    private final String addressWas = TestStationAddress.get();

    private final Runnable layoutsWere = layoutsOpenedNow();

    private final List<String> logged = Collections.synchronizedList(new ArrayList<>());

    private final Handler tap = LogTap.messagesInto(logged);

    /**
     * @param root a folder of the test's own, to hold the data folder
     * @param answer the stand-in's answers, as StandInStation takes them
     */
    public StationRig(File root, BiFunction<String, Integer, byte[]> answer) throws Exception
    {
        this(root, answer, false);
    }

    /** The same, with the application's own window when `window` is true (it needs a display). */
    public StationRig(File root, BiFunction<String, Integer, byte[]> answer, boolean window) throws Exception
    {
        this(root, answer, window, false);
    }

    /** The same; with `atStartUp` true the start-up's own sync goes to the stand-in too, as an application's does. */
    public StationRig(File root, BiFunction<String, Integer, byte[]> answer, boolean window, boolean atStartUp)
        throws Exception
    {
        this(root, answer, window, atStartUp, null);
    }

    /** The same over a copy of `railway`, a layout folder the window reads its autonomy railway from (null: none). */
    public StationRig(File root, BiFunction<String, Integer, byte[]> answer, boolean window, boolean atStartUp,
        File railway) throws Exception
    {
        this(root, new StandInStation(answer), window, atStartUp, railway);
    }

    /** The same with a stand-in made before, which the rig closes: one that already holds or drops its answers. */
    public StationRig(File root, StandInStation standIn, boolean window, boolean atStartUp, File railway) throws Exception
    {
        MarklinControlStation started = null;
        LayoutSandbox opened = null;

        try
        {
            System.setProperty(Util.DATA_DIR_PROPERTY, Files.createDirectories(new File(root, "data").toPath()).toString());
            opened = LayoutSandbox.open(railway != null ? railway : new File(root, "none"));
            if (railway == null) TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
            if (atStartUp) TestStationAddress.set(standIn.address());

            started = window ? TestStation.simulatedWithWindow() : TestStation.simulated();

            // Out of debug, as a user connected to a station is; a simulation starts in it (FR-267)
            started.debug(false);

            // A message counted, so no window warns 15 s on that the station is silent: that modal warning, posted into
            // a later claim, holds the sync whose spinner it opened over until someone answers it (OB-508)
            Reflect.field(MarklinControlStation.class, "numMessagesProcessed").setInt(started, 1);
        }
        catch (Exception | Error e)
        {
            this.station = standIn;
            this.model = started;
            this.sandbox = opened;
            close();
            throw e;
        }

        this.station = standIn;
        this.model = started;
        this.sandbox = opened;
        Logger.getLogger(MarklinControlStation.class.getName()).addHandler(this.tap);
        TestStationAddress.set(standIn.address());
    }

    /** The rig's window; null without one. */
    public TrainControlUI ui()
    {
        return (TrainControlUI) this.model.getGUI();
    }

    /**
     * Runs the claim on the rig's window once its start-up sync has ended, and closes the rig.  Whatever the claim
     * does, the station first answers again, any sync ends and the windows go, so nothing shows in the next claim.
     */
    public void onItsWindow(OnTheWindow claim) throws Exception
    {
        final TrainControlUI ui = ui();

        try (StationRig closing = this)
        {
            assertNotNull(ui, "precondition: the rig has no window");

            try
            {
                assertTrue(Settle.syncEnded(ui), "precondition: the window's start-up sync never ended");

                claim.run(this, ui);
            }
            finally
            {
                this.station.dropping = null;
                this.station.release();
                Settle.syncEnded(ui);
                closeThePageWindows();
                Components.run(ui::dispose);
            }
        }
    }

    /** On the wire as a user connected to a station is, which a simulation is not. */
    public void connectAsAUser()
    {
        simulating(this.model, false);

        this.model.setNetworkCommState(true);
    }

    /** Whether the model is a simulation, whose failed syncs are said nowhere, or a user's, connected to a station. */
    public static void simulating(MarklinControlStation model, boolean on)
    {
        try
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", on);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(missing);
        }
    }

    /** Layouts &gt; Switch to Central Station Layout. */
    public static JMenuItem switchItem(TrainControlUI ui)
    {
        return MainWindow.part(ui, "switchCSLayoutMenuItem");
    }

    /** Runs a menu item's own handler, on the event thread: the station's items are grayed in a simulation. */
    public static void fire(JMenuItem item)
    {
        for (ActionListener listener : item.getActionListeners())
        {
            listener.actionPerformed(new ActionEvent(item, ActionEvent.ACTION_PERFORMED, item.getActionCommand()));
        }
    }

    /** Clicks that item though it is grayed, as it is in a simulation. */
    public static void clickTheSwitch(TrainControlUI ui)
    {
        Components.run(() ->
        {
            switchItem(ui).setEnabled(true);
            switchItem(ui).doClick();
        });
    }

    /** The next sync fails before it asks the station anything; debug stays on, which the caller ends. */
    public void failTheNextSync() throws Exception
    {
        this.model.debug(true);

        ((AtomicInteger) Reflect.get(MarklinControlStation.class, this.model,
            "failFirstSyncsLeft")).set(1);
    }

    /** Which train stands where, as "station=train"; none without a railway. */
    public static List<String> standing(Layout railway)
    {
        List<String> trains = new ArrayList<>();

        if (railway == null) return trains;

        for (Point point : railway.getPoints())
        {
            if (point.getCurrentLocomotive() != null)
                trains.add(point.getName() + "=" + point.getCurrentLocomotive().getName());
        }

        return trains;
    }

    /** The pages the main window's page box lists. */
    public static List<String> pagesListed(TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            JComboBox<?> box = MainWindow.part(ui, "LayoutList");
            List<String> pages = new ArrayList<>();

            for (int i = 0; i < box.getItemCount(); i++) pages.add(String.valueOf(box.getItemAt(i)));

            return pages;
        });
    }

    /** The pages of the page windows showing. */
    public static List<String> pageWindows()
    {
        return Components.onTheEventThread(() ->
        {
            List<String> pages = new ArrayList<>();

            for (Window window : Window.getWindows())
            {
                if (window instanceof LayoutPopupWindow && window.isShowing())
                    pages.add(((LayoutPopupWindow) window).getLayoutTitle());
            }

            return pages;
        });
    }

    /**
     * Everything a switch of the layout changes: the layout in use, its preferences and Recent Layouts, the pages, the
     * page box, the page windows, the Autonomy menu as it opens, and the autonomy session.
     */
    public static String everythingAbout(TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder s = new StringBuilder("in use: " + (ui.isRemoteLayout() ? "station" : ui.localLayoutPath()));

            for (String key : new String[] {TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, Preference.RECENT_LAYOUTS.key,
                TrainControlUI.LAST_LOCAL_LAYOUT_PREF})
            {
                s.append("\n").append(key).append(": ").append(TrainControlUI.getPrefs().get(key, null));
            }

            JMenu autonomy = MainWindow.menu(ui, "autosetup.ui.menuAutonomy");

            return s.append("\npages: ").append(ui.getModel().getLayoutList())
                .append("\npage box: ").append(pagesListed(ui))
                .append("\npage windows: ").append(String.join(" ", pageWindows()))
                .append("\nAutonomy menu: ").append(MainWindow.autonomyBody(ui))
                .append(" ").append(autonomy.isEnabled()).append(" ").append(autonomy.getToolTipText())
                .append("\nsession: ").append(System.identityHashCode(ui.getAutonomySession()))
                .append(" ").append(System.identityHashCode(ui.getModel().getAutoLayoutIfLoaded())).toString();
        });
    }

    /** Layouts &gt; Open Layout, choosing `folder`; gives back what was asked. */
    public static List<String> openLayout(TrainControlUI ui, File folder)
    {
        JMenuItem door = MainWindow.menuItem(ui, "ui.main.toolbar.layouts", "ui.main.toolbar.openLayout");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)).choosing(folder))
        {
            Components.run(() -> fire(door));
            answering.awaitAsked(1, 60000);
            Components.settle();

            return answering.asked();
        }
    }

    /** What the opened layouts' preferences are now; run, it puts them back so, unset ones too. */
    public static Runnable layoutsOpenedNow()
    {
        final Preferences prefs = TrainControlUI.getPrefs();
        final String recent = prefs.get(Preference.RECENT_LAYOUTS.key, null);
        final String lastLocal = prefs.get(TrainControlUI.LAST_LOCAL_LAYOUT_PREF, null);

        return () ->
        {
            putBack(Preference.RECENT_LAYOUTS.key, recent);
            putBack(TrainControlUI.LAST_LOCAL_LAYOUT_PREF, lastLocal);
        };
    }

    private static void putBack(String key, String was)
    {
        if (was == null) TrainControlUI.getPrefs().remove(key);
        else TrainControlUI.getPrefs().put(key, was);
    }

    /** An empty page index, and one of text that names no page. */
    public static final String[] INDEXES_WITH_NO_PAGE = {"", "not a page index\r\nat all\r\n"};

    /** A new folder whose `config/gleisbild.cs2` holds `index` and nothing else. */
    public static File folderWithTheIndex(String index) throws IOException
    {
        File folder = Files.createTempDirectory("tc-index-no-page").toFile();
        File config = new File(folder, "config");

        assertTrue(config.mkdirs(), "precondition: cannot make " + config);
        Files.write(new File(config, "gleisbild.cs2").toPath(), index.getBytes(StandardCharsets.UTF_8));

        return folder;
    }

    /** While open, the sync's read of `folder` finds its page index gone, as if the folder changed after its check. */
    public static AutoCloseable indexGoneWhenTheSyncReads(File folder)
    {
        final String reading = I18n.f("layout.loadingStaticFiles", "");

        return whenTheModelLogs(said -> said.startsWith(reading) && new File(said.substring(reading.length()))
            .getAbsoluteFile().equals(folder.getAbsoluteFile()), () -> new File(folder,
                "config/gleisbild.cs2").delete());
    }

    /** While open, `act` runs as the model logs a message such as this, on the thread that logs it. */
    public static AutoCloseable whenTheModelLogs(Predicate<String> message, Runnable act)
    {
        final Logger log = Logger.getLogger(MarklinControlStation.class.getName());

        final Handler hook = new Handler()
        {
            @Override
            public void publish(LogRecord record)
            {
                if (record != null && record.getMessage() != null && message.test(record.getMessage())) act.run();
            }

            @Override
            public void flush()
            {
            }

            @Override
            public void close()
            {
            }
        };

        log.addHandler(hook);

        return () -> log.removeHandler(hook);
    }

    /** Closes every page window. */
    public static void closeThePageWindows()
    {
        Components.run(() ->
        {
            for (Window window : Window.getWindows()) if (window instanceof LayoutPopupWindow) window.dispose();
        });
    }

    /** The busy window on screen now, or null. */
    public static BusyDialog busyWindow()
    {
        return busyWindows().stream().findFirst().orElse(null);
    }

    /** Every busy window on screen now: work that opens a layout has one over another. */
    public static List<BusyDialog> busyWindows()
    {
        List<BusyDialog> showing = new ArrayList<>();

        for (Window window : Window.getWindows())
        {
            if (window instanceof BusyDialog && window.isShowing()) showing.add((BusyDialog) window);
        }

        return showing;
    }

    /** Points the layout preference at a folder ("" for the station's own). */
    public static void layoutFolder(String path)
    {
        TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, path);
    }

    /**
     * The requests of the station's everyday work, each step with what it gave back and the requests it sent: a sync,
     * a resync, the check for renamed locomotives, the layout download, a sync from an emptied railway, then the sync,
     * the check and the download again with the layout read from a local folder.
     *
     * @param scratch a folder for the downloads
     * @param local a copy of the station's layout files to read the layout from
     */
    public String scenario(File scratch, File local) throws Exception
    {
        StringBuilder out = new StringBuilder();

        out.append(sync("sync")).append(sync("resync")).append(renames("rename proposals"));
        out.append(this.station.recorded("download", () -> download(new File(scratch, "first"))));
        out.append(this.station.recorded("sync from an emptied railway", () ->
        {
            this.model.clearLayouts();
            return this.model.syncWithCS2();
        }));

        layoutFolder(local.getAbsolutePath());
        out.append(sync("sync with a local folder")).append(renames("rename proposals with a local folder"));
        out.append(this.station.recorded("download with a local folder", () -> download(new File(scratch, "second"))));
        return out.toString();
    }

    private String sync(String title) throws Exception
    {
        return this.station.recorded(title, () -> this.model.syncWithCS2());
    }

    private String renames(String title) throws Exception
    {
        return this.station.recorded(title, () -> this.model.getRenameProposals(true).getProposals().size());
    }

    /** The names of the files a download wrote into the folder's config, sorted. */
    private Object download(File to) throws Exception
    {
        this.model.downloadLayout(to);
        String[] names = new File(to, "config").list();
        Arrays.sort(names);
        return Arrays.toString(names);
    }

    /** What the model logged since the rig opened or the last call, less the lines that vary between runs. */
    public List<String> takeLog()
    {
        List<String> out = new ArrayList<>();

        synchronized (this.logged)
        {
            for (String line : this.logged)
            {
                // Timings vary, and the listener's start is logged by its own thread, in no fixed order with the sync
                if (line != null && !line.matches("(?s).*\\d+ ?ms\\b.*") && !line.startsWith("CAN listener running"))
                {
                    out.add(line);
                }
            }

            this.logged.clear();
        }

        return out;
    }

    @Override
    public void close()
    {
        Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(this.tap);
        TestStationAddress.set(this.addressWas);

        // Stopped while the data folder is still this rig's, so whatever the model saves stays there
        StandInStation.tearDown(this.station, this.model, null);
        this.layoutsWere.run();

        if (this.dataDir == null)
        {
            System.clearProperty(Util.DATA_DIR_PROPERTY);
        }
        else
        {
            System.setProperty(Util.DATA_DIR_PROPERTY, this.dataDir);
        }

        // After that, so this rig's folder keeps its pictures for the next start on it
        if (this.sandbox != null) this.sandbox.close();
    }

    /** What a claim does with a window on this station. */
    public interface OnTheWindow
    {
        void run(StationRig rig, TrainControlUI ui) throws Exception;
    }
}
