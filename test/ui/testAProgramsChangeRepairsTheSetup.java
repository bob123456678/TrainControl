package ui;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.AskingWindows;
import support.Components;
import support.Reflect;
import support.TestStation;

/**
 * A program's rename, deletion or route id change, on its own thread with the window open, repairs the autonomy setup
 * on the event thread, which alone edits it, and never waits for that thread (OB-614).
 */
public class testAProgramsChangeRepairsTheSetup extends support.ChangeRouteIdWindow
{
    /** A train the snapshot's setup gives a home and a timetable entry. */
    private static final String TRAIN = "EN57-947";
    private static final String RENAMED = "OB-614 renamed";
    private static final String AGAIN = "OB-614 again";

    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        opened(AskingWindows.openRailway("live-snapshot", null));
        assertNotNull(model.getLocByName(TRAIN), "precondition: the database has no " + TRAIN);
        assertNotNull(Components.onTheEventThread(ui::getAutonomySession), "precondition: no setup is open");
        assertTrue(setupNames(TRAIN) && onDisk().contains(TRAIN), "precondition: the setup does not name " + TRAIN);
    }

    /**
     * A program that renames a locomotive while it holds the railway's monitor, which the event thread is waiting for,
     * gets its answer at once; the event thread then repairs the setup, in memory and on disk.  The direction last seen
     * follows at once, for the station's thread, and a turn a route holds with the repair.
     *
     * MUTATION: in `TrainControlUI.repairTheSetup`, make the repairs on the calling thread, or post them with
     * `invokeAndWait`; or move `lastSeenDirection` into the repair; and this fails.
     */
    @Test(timeOut = 120000)
    @SuppressWarnings("unchecked")
    public void testAProgramsRenameIsRepairedOnTheEventThread() throws Exception
    {
        Map<String, Boolean> seen = ui.diagramLocGestures().lastSeenDirection();
        Set<String> turns = (Set<String>) Reflect.get(TrainControlUI.class, ui, "turnsHeldByARoute");
        seen.put(TRAIN, true);
        turns.add(TRAIN);

        aProgramHolding(model.getAutoLayout(), () ->
        {
            assertTrue(model.renameLoc(TRAIN, RENAMED), "the rename was refused");
            assertTrue(setupNames(TRAIN) && !setupNames(RENAMED), "the setup was repaired on the program's thread");
            assertTrue(seen.containsKey(RENAMED) && !seen.containsKey(TRAIN), "the direction seen waited: " + seen);
            return null;
        });

        assertTrue(setupNames(RENAMED) && !setupNames(TRAIN), "the setup open does not follow the rename");
        assertTrue(onDisk().contains(RENAMED) && !onDisk().contains(TRAIN), "the setup on disk: " + onDisk());
        assertEquals(turns, Collections.singleton(RENAMED), "the turns a route holds");
    }

    /**
     * The same for a deletion by a program that holds the lock a layout read takes.
     *
     * MUTATION: in `TrainControlUI.repairTheSetup`, make the repairs on the calling thread, or post them with
     * `invokeAndWait`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAProgramsDeletionIsRepairedOnTheEventThread() throws Exception
    {
        aProgramHolding(Reflect.get(MarklinControlStation.class, model, "layoutRefreshLock"), () ->
        {
            assertTrue(model.deleteLoc(TRAIN), "the deletion was refused");
            assertTrue(setupNames(TRAIN), "the setup was repaired on the program's thread");
            return null;
        });

        assertFalse(setupNames(TRAIN) || onDisk().contains(TRAIN), "the setup still names the deleted locomotive");
    }

    /**
     * The same for a route's new id.
     *
     * MUTATION: in `TrainControlUI.repairTheSetup`, make the repairs on the calling thread, or post them with
     * `invokeAndWait`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAProgramsRouteIdChangeIsRepairedOnTheEventThread() throws Exception
    {
        int id = aRoutedSquareId(), to = aFreeLocalRouteId();
        activate(id);

        aProgramHolding(model.getAutoLayout(), () ->
        {
            assertTrue(model.changeRouteId(model.getRoute(id).getName(), to), "the new id was refused");
            assertEquals(idsIn(ui.autonomySession().getStore().getConfiguration("Main")),
                Collections.singletonList(id), "the setup was repaired on the program's thread");
            return null;
        });

        assertEquals(activatedInTheSession(), Collections.singletonList(to), "the setup open");
        assertEquals(activatedOnDisk(), Collections.singletonList(to), "the setup on disk");
    }

    /**
     * A program's route id change whose setup cannot be written is said once, naming the setup's folder.
     *
     * MUTATION: in `TrainControlUI.routeRenumbered`, leave out the posted repair's `routeIdNotWritten`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAProgramsRouteIdChangeThatCouldNotBeSavedIsSaid() throws Exception
    {
        int id = aRoutedSquareId(), to = aFreeLocalRouteId();
        activate(id);

        assertTrue(configuration().setReadOnly(), "precondition: the setup file could not be made read-only");
        try (Answering answering = Answering.start(message -> null))
        {
            whileTheEventThreadIsHeld(() -> model.changeRouteId(model.getRoute(id).getName(), to), null);
            answering.awaitAsked(2, 3000);
            List<String> asked = answering.asked();

            assertTrue(asked.size() == 1 && asked.get(0).contains(I18n.f("route.ui.idNotWritten", to))
                && asked.get(0).contains(configuration().getParent()), "not said once that the setup kept " + id + ": "
                + asked);
        }
        finally
        {
            configuration().setWritable(true);
        }

        assertEquals(activatedOnDisk(), Collections.singletonList(id), "precondition: the setup was written");
    }

    /**
     * Changes keep their order whoever makes them: a program's rename, then another by the event running meanwhile; and
     * a program's deletion, a new locomotive of that name, and its home set through the setup.
     *
     * MUTATION: in `TrainControlUI.repairTheSetup`, make the event thread's own repair before those asked, or post the
     * others from a posted turn, and this fails.
     */
    @Test(timeOut = 120000)
    public void testChangesInARowKeepTheirOrder() throws Exception
    {
        whileTheEventThreadIsHeld(() -> model.renameLoc(TRAIN, RENAMED), () -> model.renameLoc(RENAMED, AGAIN));

        assertTrue(setupNames(AGAIN) && !setupNames(RENAMED) && !setupNames(TRAIN), "the renames were not followed in order");

        final AutonomySetup setup = model.getAutonomySetup();
        final String station = homeOf(setup, AGAIN);
        final AutonomySetup.Station home = setup.station(station);
        final Thread program = Thread.currentThread();
        // The event thread held until the program waits for it, at the first call on the setup
        SwingUtilities.invokeLater(() -> Components.waitFor(() -> program.getState() == Thread.State.WAITING, PATIENCE_MS));
        assertTrue(model.deleteLoc(AGAIN) && model.newMM2Locomotive(AGAIN, 61) != null, "the deletion was refused");
        home.setHome(AGAIN);
        setup.save();
        Components.settle();

        assertEquals(homeOf(setup, AGAIN), station, "the new locomotive lost its home to the old one's deletion");
        assertTrue(onDisk().contains(AGAIN), "the setup on disk: " + onDisk());
    }

    /**
     * With no setup open, a program's rename just before the layout folder is another one repairs the folder it was made
     * in.
     *
     * MUTATION: in `TrainControlUI.repairTheSetup`, ask `localLayoutPath` inside the repair, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAProgramsRenameStaysWithTheFolderItWasMadeIn() throws Exception
    {
        Components.onTheEventThread(() ->
        {
            Reflect.setRun(ui, "autonomySession", null);
            return null;
        });
        String was = TrainControlUI.getPrefs().get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");
        try
        {
            whileTheEventThreadIsHeld(() ->
            {
                boolean renamed = model.renameLoc(TRAIN, RENAMED);
                TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF,
                    new File(sandbox.getFolder(), "elsewhere").getPath());
                return renamed;
            }, null);
        }
        finally
        {
            TrainControlUI.getPrefs().put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, was);
        }

        assertTrue(onDisk().contains(RENAMED) && !onDisk().contains(TRAIN), "the setup on disk: " + onDisk());
    }

    /**
     * A program that exits right after its rename leaves the setup repaired, whether the event thread had not begun the
     * repair or was writing it.
     *
     * MUTATION: leave out the shutdown hook in `TrainControlUI`, or `synchronized` in `makeTheRepairsAsked`, and this
     * fails.
     */
    @Test(timeOut = 180000)
    public void testAProgramsRenameSurvivesItsExit() throws Exception
    {
        for (String[] step : new String[][] {{TRAIN, RENAMED, "held"}, {TRAIN, AGAIN, "writing"}})
        {
            byte[] before = java.nio.file.Files.readAllBytes(configuration().toPath());
            List<String> command = new ArrayList<>();
            command.add(new File(System.getProperty("java.home"), "bin/java").getPath());
            // This run's own data folder, preferences and temporary folder
            for (String flag : ManagementFactory.getRuntimeMXBean().getInputArguments())
            {
                if (flag.startsWith("-Dtraincontrol.") || flag.startsWith("-Djava.io.tmpdir=")) command.add(flag);
            }
            command.addAll(Arrays.asList("-cp", System.getProperty("java.class.path"), Exiting.class.getName()));
            command.addAll(Arrays.asList(step));

            File said = new File(sandbox.getFolder(), "exiting.log");
            Process program = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(said).start();
            boolean ended = program.waitFor(80, TimeUnit.SECONDS);
            if (!ended) program.destroyForcibly();

            assertTrue(ended && program.exitValue() == Exiting.RENAMED_IT, "precondition: the program did not rename: "
                + textOf(said.toPath()));
            assertTrue(onDisk().contains(step[1]) && !onDisk().contains(step[0]), "the exit (event thread " + step[2]
                + ") lost the rename: " + onDisk());

            java.nio.file.Files.write(configuration().toPath(), before);
        }
    }

    /** The program of the claim above: opens the window on this run's layout, renames, and exits. */
    public static final class Exiting
    {
        static final int RENAMED_IT = 61;

        public static void main(String[] args) throws Exception
        {
            Reflect.call(TrainControlUI.class, null, "setUnattended", true);
            MarklinControlStation station = TestStation.simulatedWithWindowInDebug();
            TrainControlUI window = (TrainControlUI) station.getGUI();
            Components.settle();
            Components.onTheEventThread(window::getAutonomySession);

            boolean writing = args[2].equals("writing");
            CountDownLatch busy = new CountDownLatch(1);
            // A value whose writing lasts until the exit waits for it, so the exit comes while the file is being written
            Object slow = new Object()
            {
                @Override
                public String toString()
                {
                    busy.countDown();
                    Components.waitFor(() -> Thread.getAllStackTraces().entrySet().stream().anyMatch(t ->
                        t.getKey().getState() == Thread.State.BLOCKED && Arrays.stream(t.getValue()).anyMatch(f ->
                            f.getMethodName().equals("makeTheRepairsAsked"))), PATIENCE_MS);
                    return "slow";
                }
            };
            if (writing) window.autonomySession().getStore().getConfiguration("Main").put("OB-614", slow);
            else
            {
                SwingUtilities.invokeLater(() ->
                {
                    busy.countDown();
                    try
                    {
                        new CountDownLatch(1).await();
                    }
                    catch (InterruptedException e)
                    {
                        Thread.currentThread().interrupt();
                    }
                });
                busy.await();
            }

            boolean renamed = station.renameLoc(args[0], args[1]);
            busy.await();
            System.exit(renamed ? RENAMED_IT : 1);
        }
    }

    /** The station whose home is this locomotive. */
    private static String homeOf(AutonomySetup setup, String locomotive)
    {
        for (String name : setup.getStationNames())
        {
            if (locomotive.equals(setup.station(name).getHome())) return name;
        }
        throw new AssertionError(locomotive + " has no home");
    }

    /** Whether the open setup names this locomotive; asked with the event thread stopped or settled. */
    private boolean setupNames(String locomotive)
    {
        return ui.autonomySession().getStore().getConfiguration("Main").toString().contains(locomotive);
    }

    private File configuration()
    {
        return new File(sandbox.getFolder(), "config/autonomy/configuration-Main.json");
    }

    private String onDisk() throws Exception
    {
        return textOf(configuration().toPath());
    }

    /**
     * Runs `change` on a program's thread that holds `lock` while the event thread waits for it, and fails if that does
     * not return within 5 seconds of the event thread's wait; then lets the event thread finish.
     */
    private static void aProgramHolding(Object lock, Callable<?> change) throws Exception
    {
        final AtomicReference<Thread> events = new AtomicReference<>();
        final CountDownLatch waiting = new CountDownLatch(1);
        final AtomicReference<Throwable> failed = new AtomicReference<>();
        final Thread program = new Thread(() ->
        {
            synchronized (lock)
            {
                try
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        events.set(Thread.currentThread());
                        synchronized (lock)
                        {
                            events.set(null);
                        }
                    });
                    if (!Components.waitFor(() -> events.get() != null
                        && events.get().getState() == Thread.State.BLOCKED, PATIENCE_MS))
                        throw new AssertionError("precondition: the event thread does not wait for the lock");
                    waiting.countDown();
                    change.call();
                }
                catch (Throwable e)
                {
                    failed.set(e);
                }
            }
        }, "a program");

        program.setDaemon(true);
        program.start();
        waiting.await(PATIENCE_MS, TimeUnit.MILLISECONDS);
        program.join(5000);
        boolean hung = program.isAlive();
        // Lets a call that waits for the event thread go, so the window can close
        if (hung) program.interrupt();
        program.join(PATIENCE_MS);

        assertFalse(hung, "the change waited for the event thread, which waits for the program's lock");
        if (failed.get() != null) throw new AssertionError(failed.get().getMessage(), failed.get());
        Components.settle();
    }

    /** Runs `change` on this thread with the event thread held in one event, then `inTheEvent` (or null) in that event. */
    private static void whileTheEventThreadIsHeld(Callable<Boolean> change, Callable<Boolean> inTheEvent) throws Exception
    {
        final CountDownLatch held = new CountDownLatch(1), let = new CountDownLatch(1);
        final AtomicReference<Object> then = new AtomicReference<>(true);

        SwingUtilities.invokeLater(() ->
        {
            held.countDown();
            try
            {
                let.await(60, TimeUnit.SECONDS);
                if (inTheEvent != null) then.set(inTheEvent.call());
            }
            catch (Exception e)
            {
                then.set(e);
            }
        });
        try
        {
            assertTrue(held.await(PATIENCE_MS, TimeUnit.MILLISECONDS), "precondition: the event thread was not held");
            assertTrue(change.call(), "the change was refused");
        }
        finally
        {
            let.countDown();
        }
        Components.settle();
        assertEquals(then.get(), true, "the change in the event");
    }
}
