package ui;

import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JToggleButton;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.locomotive.LocomotiveSelector;
import org.traincontrol.gui.locomotive.LocomotiveSelectorItem;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.file.StationPictures;
import org.traincontrol.util.Util;
import support.Components;
import support.Display;
import support.LogTap;
import support.MainWindow;
import support.Reflect;
import support.SettingsWindow;
import support.StandInStation;
import support.StationRig;
import support.TcpStation;

/**
 * The station is asked for no picture while its data is read or the connection to it is being made (FR-368): every
 * claim holds the stand-in station, or the start itself at a line of its log, and reads what the station was asked.
 */
public class testPicturesWaitForTheProgramsData
{
    private static final long WAIT = 20000;

    /** How long a picture that should wait is given to be asked for all the same; what proves the wait is the order. */
    private static final long CHANCE = 2000;

    private static final String CS3_PICTURES = "/app/assets/lok/", CS2_PICTURES = "/icons/", CS2_FUNCTIONS = "/fcticons/";

    @BeforeClass
    public static void needsADisplay()
    {
        Display.needed("the main window needs a display");
    }

    @DataProvider
    public Object[][] reads()
    {
        BiFunction<String, Integer, byte[]> cs3 = withPictures(StandInStation.cs3("260", null)),
            cs2 = withPictures(StandInStation.cs2());
        Read sync = model -> assertTrue(model.syncWithCS2() >= 0, "precondition: the Sync failed"),
            names = model -> model.getRenameProposals(true), layout = MarklinControlStation::refreshLayouts;

        return new Object[][] {{"a CS3's Sync", cs3, "/app/api/automatics", sync},
            {"a CS2's Sync", cs2, "/config/fahrstrassen.cs2", sync},
            {"the names a pressed Sync asks about", cs2, "/config/lokomotive.cs2", names},
            {"the layout alone", cs2, "/config/gleisbild.cs2", layout}};
    }

    private interface Read
    {
        void of(MarklinControlStation model) throws Exception;
    }

    /**
     * A picture asked for while the station's data is read is asked of it only after the last file.
     *
     * MUTATION: leave `StationPictures.hold()` and `release()` out of `CS2File.startSync` and `endSync`, of
     * `MarklinControlStation.firstAnswer`, or of `refreshLayouts`.
     */
    @Test(dataProvider = "reads")
    public void testNoPictureIsAskedForWhileDataIsRead(String what, BiFunction<String, Integer, byte[]> answer, String held,
        Read read) throws Exception
    {
        AtomicBoolean released = new AtomicBoolean();
        List<String> asked = Collections.synchronizedList(new ArrayList<>());

        // The picture lies on a second station, as the held one answers nothing else meanwhile
        try (StationRig rig = new StationRig(folder(), answer); StandInStation pictures = new StandInStation((path, n) ->
        {
            asked.add(released.get() + ", after " + rig.station.log().size() + " files");
            return png();
        }))
        {
            rig.station.sync(rig.model);
            rig.station.forget();
            rig.station.hold(held);

            FutureTask<Object> reading = started(() ->
            {
                read.of(rig.model);
                return null;
            });
            assertTrue(rig.station.awaitHeld(), "precondition: " + what + " never asked for " + held);

            FutureTask<BufferedImage> picture = started(() -> StationPictures.read("http://" + pictures.address() + "/a.png"));
            Components.waitFor(() -> !asked.isEmpty(), CHANCE);
            released.set(true);
            rig.station.release();

            reading.get(WAIT, TimeUnit.MILLISECONDS);
            assertNotNull(picture.get(WAIT, TimeUnit.MILLISECONDS), "the picture never came");
            assertEquals(asked, Collections.singletonList("true, after " + rig.station.log().size() + " files"),
                "whether the station had answered " + what + " when the picture was asked for");
        }
    }

    @DataProvider
    public Object[][] tcp()
    {
        return new Object[][] {{true, "network.tcpConnected"}, {false, "network.tcpUnavailable"}};
    }

    /**
     * The window of a CS3 shows, and TCP is tried, before the station is asked for the first picture, whether it takes
     * the connection or not.
     *
     * MUTATION: in `MarklinControlStation.init`, leave out `StationPictures.hold()` and `release()`, or release before
     * `setModel`.
     */
    @Test(dataProvider = "tcp")
    public void testACS3IsAskedForPicturesOnceTheConnectionIsMade(boolean taken, String end) throws Exception
    {
        try (TcpStation tcp = new TcpStation().answering(true))
        {
            TcpStation.forSimulations(taken ? tcp.port() : TcpStation.closedPort("127.0.0.1"), () ->
            {
                StandInStation station = new StandInStation(withPictures(StandInStation.cs3("260", null)));
                AtLines lines = new AtLines(() -> Components.waitFor(() -> asked(station, CS3_PICTURES) > 0, CHANCE),
                    "ui.rendering", end);

                try (StationRig rig = new StationRig(folder(), station, true, true, null))
                {
                    lines.close();
                    assertEquals(lines.said, Arrays.asList("ui.rendering false", end + " false"),
                        "whether a picture was asked of the station by each line of the start");

                    rig.onItsWindow((r, ui) -> assertTrue(Components.waitFor(() -> asked(station, CS3_PICTURES) > 0, WAIT),
                        "no picture was ever asked for: " + station.asked()));
                }
                finally
                {
                    lines.close();
                }

                return null;
            });
        }
    }

    /**
     * A CS2's start does not wait: its pictures are asked for before the start is through, and before the limit.
     *
     * MUTATION: in `MarklinControlStation.init`, hold the pictures whatever `confirms` says.
     */
    @Test
    public void testACS2IsAskedForItsPicturesAtOnce() throws Exception
    {
        StandInStation station = new StandInStation(withPictures(StandInStation.cs2()));

        try (AtLines lines = new AtLines(() -> Components.waitFor(() -> asked(station, CS2_PICTURES) > 0, WAIT / 2), "ui.rendering");
            StationRig rig = new StationRig(folder(), station, true, true, null))
        {
            assertEquals(lines.said, Collections.singletonList("ui.rendering true"), "whether the pictures came at once");
            rig.onItsWindow((r, ui) -> { });
        }
    }

    /**
     * Nor does a simulation's.
     *
     * MUTATION: as above.
     */
    @Test
    public void testASimulationDoesNotWait() throws Exception
    {
        try (StandInStation other = new StandInStation(withPictures((path, n) -> null));
            AtLines lines = new AtLines(() -> StationPictures.read("http://" + other.address() + "/icons/a.png") != null, "ui.rendering"))
        {
            long start = System.nanoTime();

            try (StationRig rig = new StationRig(folder(), withPictures(StandInStation.cs2()), true))
            {
                rig.onItsWindow((r, ui) -> { });
            }

            assertEquals(lines.said, Collections.singletonList("ui.rendering true"), "whether the picture came");
            assertTrue(lines.tookMs < 10000, "the picture waited " + lines.tookMs + " ms of a start of "
                + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
        }
    }

    /**
     * During a Sync a key shows a picture of this computer's, and one fetched before, while the station's own waits with
     * others in front of it, and the window answers.  Once the Sync ends that comes too: the driven locomotive's and its
     * key's before the locomotive database's, and none for a key that has another locomotive by then.
     *
     * MUTATION: in `StationPictures.load`, always take the station's line; in `repaintIcon` or `renderActiveLoc`,
     * load with `Turn.DATABASE`; in `repaintIcon`, leave out the first test of `pictureAsked`; in `renderActiveLoc`,
     * leave the picture of the locomotive before, or always take it away.
     */
    @Test
    public void testAKeyShowsWhatIsHereDuringASync() throws Exception
    {
        File own = File.createTempFile("tc-own", ".png");
        Files.write(own.toPath(), png());

        try (StationRig opened = new StationRig(folder(), withPictures(StandInStation.cs3("260", null)), true, true))
        {
            opened.onItsWindow((rig, ui) ->
            {
                // In the database's order, so the last of them has the most pictures of the list in front of it
                java.util.Set<String> seen = new java.util.HashSet<>();
                List<Locomotive> trains = pictured(rig).stream().filter(l -> seen.add(l.getImageURL())).collect(Collectors.toList());
                assertTrue(trains.size() > 5, "precondition: too few pictures at the station: " + trains.size());

                Locomotive here = trains.get(0), before = trains.get(1), waits = trains.get(trains.size() - 1), leaves = trains.get(trains.size() - 2);
                JButton s = MainWindow.key(ui, KeyEvent.VK_S), d = MainWindow.key(ui, KeyEvent.VK_D), f = MainWindow.key(ui, KeyEvent.VK_F);

                // What the start fetched is gone again, so the station's own have to come from it
                MainWindow.awaitTheKeysPictures(ui);
                Util.deleteTree(new File(Util.dataPath("tc_station_pictures")), 0);
                LayoutLabel.imageCache().keySet().removeIf(k -> k.startsWith("http"));

                here.setLocalImageURL(own.toURI().toString());
                put(ui, d, before);
                assertTrue(Components.waitFor(() -> d.getIcon() != null, WAIT), "precondition: D shows no picture");

                rig.station.hold("/app/api/automatics");
                FutureTask<Integer> sync = started(rig.model::syncWithCS2);
                assertTrue(rig.station.awaitHeld(), "precondition: the Sync is not under way");

                rig.station.forget();
                ui.getLocSelector().refreshLocSelectorList();
                Components.settle();

                // Before S, whose picture then says that D was drawn again too
                Components.run(() -> ui.repaintMappings(Collections.singletonList(before), true));
                put(ui, f, leaves);
                put(ui, f, waits);
                Components.run(f::doClick);
                assertTrue(Components.waitFor(() -> !Components.<Boolean>onTheEventThread(() ->
                    MainWindow.part(ui, "locRenderInFlight")), WAIT), "precondition: the driven locomotive is not drawn");
                assertNull(Components.onTheEventThread(() -> MainWindow.drivenPicture(ui).getIcon()),
                    "the driven locomotive has the picture of the one before");
                put(ui, s, here);

                assertTrue(Components.waitFor(() -> s.getIcon() != null && d.getIcon() != null, WAIT / 4),
                    "a picture on this PC waited: " + s.getIcon() + ", " + d.getIcon());
                assertNull(Components.onTheEventThread(f::getIcon), "the station's picture came during the Sync");
                assertFalse(sync.isDone(), "precondition: the Sync ended by itself");

                rig.station.release();
                assertTrue(sync.get(WAIT, TimeUnit.MILLISECONDS) >= 0, "precondition: the Sync failed");
                assertTrue(Components.waitFor(() -> f.getIcon() != null && rig.station.requests(pathOf(leaves)) > 0, WAIT),
                    "the station's pictures never came: F shows " + f.getIcon() + ", asked " + rig.station.log());

                List<String> pictures = rig.station.log().stream().filter(p -> p.startsWith(CS3_PICTURES)).collect(Collectors.toList());
                // Three are fetched at a time, so one of the list may be under way with the two
                assertEquals(Collections.frequency(pictures.subList(0, 3), pathOf(waits)), 2, "the first pictures asked for, of " + pictures);
                assertEquals(rig.station.requests(pathOf(leaves)), 1, "requests for a picture only the database shows now");

                // Where the next picture is on this PC the one before stays until it comes
                JLabel driven = MainWindow.drivenPicture(ui);
                assertTrue(Components.waitFor(() -> driven.getIcon() != null, WAIT), "the driven locomotive's picture never came");
                List<Object> shown = Collections.synchronizedList(new java.util.ArrayList<>());
                driven.addPropertyChangeListener("icon", e -> shown.add(String.valueOf(e.getNewValue())));
                Components.run(d::doClick);
                assertTrue(Components.waitFor(() -> !shown.isEmpty(), WAIT), "the next picture never came");
                assertFalse(shown.contains("null"), "the throttle went blank: " + shown);
            });
        }
        finally
        {
            Files.deleteIfExists(own.toPath());
        }
    }

    /**
     * At the second start the driven locomotive, its key and another, the locomotive database and Locomotive Settings have their
     * pictures while the data is still read and the station, at another address, is asked for none.  Then it is asked
     * once for each, and the one it has changed is changed in all five, with nothing pressed (FR-369): no place is blank
     * meanwhile, the database stays where it was scrolled to and keeps its open menu, and the function tab its choice.
     *
     * MUTATION: in `TrainControlUI.getLocImageMaxHeight`, read past `KeptPictures`; in `showsPicture`, leave out
     * any line of what is drawn, or that on the memory, or draw the list with `refreshLocSelectorList`; in `repaintIcon`,
     * always call `noImageButton`.
     */
    @Test
    public void testTheSecondStartShowsThePicturesOfTheFirst() throws Exception
    {
        File root = folder();
        List<String> paths = new ArrayList<>();

        try (StationRig first = new StationRig(root, withPictures(StandInStation.cs3("260", null)), true, true))
        {
            first.onItsWindow((rig, ui) ->
            {
                for (Locomotive train : pictured(rig)) if (!paths.contains(pathOf(train))) paths.add(pathOf(train));

                assertTrue(paths.size() > 5, "precondition: too few pictures at the station: " + paths);
                ui.getLocSelector().refreshLocSelectorList();
                assertTrue(Components.waitFor(() -> paths.stream().allMatch(p -> rig.station.requests(p) > 0), WAIT),
                    "precondition: not every picture was fetched: " + rig.station.log());
                MainWindow.awaitTheKeysPictures(ui);
            });
        }

        BiFunction<String, Integer, byte[]> data = withPictures(StandInStation.cs3("260", null));
        String changed = paths.get(0);
        StandInStation station = new StandInStation((path, n) -> path.equals(changed) ? StandInStation.png(60) : data.apply(path, n));
        AtomicBoolean read = new AtomicBoolean();

        StationPictures.hold();

        try (StationRig second = new StationRig(root, station, true, true, null))
        {
            second.onItsWindow((rig, ui) ->
            {
                Locomotive train = pictured(rig).stream().filter(l -> pathOf(l).equals(changed)).findFirst().get();
                JButton key = MainWindow.key(ui, KeyEvent.VK_S), other = MainWindow.key(ui, KeyEvent.VK_D);

                put(ui, key, train);
                put(ui, other, train);
                Components.run(key::doClick);
                ui.getLocSelector().refreshLocSelectorList();
                assertTrue(SettingsWindow.open(ui, train, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "precondition: no settings");
                SettingsWindow.awaited();

                List<JLabel> places = Arrays.asList(MainWindow.drivenPicture(ui), SettingsWindow.part("settings.picture", JLabel.class),
                    inTheDatabase(ui, train));
                java.util.function.Supplier<List<Integer>> sizes = () -> Components.onTheEventThread(() ->
                    java.util.stream.Stream.concat(places.stream().map(JLabel::getIcon), java.util.stream.Stream.of(key.getIcon(), other.getIcon()))
                        .map(icon -> icon == null ? 0 : 1000 * icon.getIconWidth() + icon.getIconHeight()).collect(Collectors.toList()));

                assertTrue(Components.waitFor(() -> !sizes.get().contains(0), WAIT / 2), "pictures while the data is read: " + sizes.get());
                List<Integer> were = sizes.get();
                List<String> blanks = Collections.synchronizedList(new ArrayList<>());
                JPopupMenu menu = new JPopupMenu();
                JScrollBar scroll = ((JScrollPane) Reflect.get(LocomotiveSelector.class, ui.getLocSelector(), "LocScroller")).getVerticalScrollBar();
                JTabbedPane functions = MainWindow.part(ui, "FunctionTabs");

                Components.run(() ->
                {
                    for (javax.swing.JComponent place : Arrays.asList(places.get(0), places.get(1), places.get(2), key, other))
                        place.addPropertyChangeListener("icon", e -> { if (e.getNewValue() == null) blanks.add(place.toString()); });

                    ui.getLocSelector().setVisible(true);
                    menu.add("open");
                });
                Components.settle();
                Components.run(() ->
                {
                    scroll.setValue(30);
                    functions.setSelectedIndex(1);
                    menu.show(places.get(2), 5, 5);
                });
                List<Integer> stood = Components.onTheEventThread(() -> Arrays.asList(scroll.getValue(), functions.getSelectedIndex()));
                assertTrue(menu.isVisible() && stood.equals(Arrays.asList(30, 1)), "precondition: " + menu.isVisible() + ", " + stood);
                assertEquals(asked(rig.station, CS3_PICTURES), 0L, "pictures asked of the station while the data is read");

                StationPictures.release();
                read.set(true);
                assertTrue(Components.waitFor(() -> java.util.stream.IntStream.range(0, 5).noneMatch(i -> sizes.get().get(i).equals(were.get(i))),
                    WAIT), "the changed picture is not in every place: " + were + ", then " + sizes.get());
                Components.settle();
                assertEquals(blanks, Collections.emptyList(), "places blank on the way");
                assertEquals(Components.onTheEventThread(() -> Arrays.asList(scroll.getValue(), functions.getSelectedIndex())), stood,
                    "where the database was scrolled to, and the function tab");
                assertTrue(menu.isVisible() && inTheDatabase(ui, train) == places.get(2), "the database was built anew");
                Components.run(() ->
                {
                    menu.setVisible(false);
                    ui.getLocSelector().setVisible(false);
                });
                assertTrue(Components.waitFor(() -> paths.stream().allMatch(p -> rig.station.requests(p) > 0), WAIT),
                    "not every picture was asked about: " + rig.station.log());
                ui.getLocSelector().refreshLocSelectorList();
                MainWindow.awaitTheKeysPictures(ui);
                for (String path : paths) assertEquals(rig.station.requests(path), 1, "requests for " + path);
                SettingsWindow.closeIfOpen();
            });
        }
        finally
        {
            if (!read.get()) StationPictures.release();
        }
    }

    /**
     * A function's icon is a CS2's own: one that failed comes by itself while its locomotive is driven (FR-369).
     *
     * MUTATION: in `TrainControlUI.showsPicture`, leave out the question to the function buttons, or draw only `trains`.
     */
    @Test
    public void testAFunctionsIconThatFailedComesByItself() throws Exception
    {
        BiFunction<String, Integer, byte[]> data = withPictures(StandInStation.cs2());
        StandInStation station = new StandInStation((path, n) -> path.startsWith(CS2_FUNCTIONS) ? png() : data.apply(path, n));

        station.dropping = CS2_FUNCTIONS;

        try (StationRig opened = new StationRig(folder(), station, true, true, null))
        {
            opened.onItsWindow((rig, ui) ->
            {
                Locomotive train = rig.model.getLocomotives().stream().findFirst().get();
                JButton key = MainWindow.key(ui, KeyEvent.VK_S);
                java.util.Map<Integer, JToggleButton> functions = MainWindow.part(ui, "rFunctionMapping");

                // A simulation shows the icons of the program itself, so this one is named as a CS2's is
                train.setLocalFunctionImageURL(0, "http://" + station.address() + CS2_FUNCTIONS + "FktIcon_a_we_01.png");
                put(ui, key, train);
                Components.run(key::doClick);
                assertTrue(Components.waitFor(() -> asked(station, CS2_FUNCTIONS) > 0, WAIT), "precondition: no icon was asked for");
                Components.settle();
                assertNull(Components.onTheEventThread(functions.get(0)::getIcon), "precondition: the icon came");

                station.dropping = null;
                assertTrue(Components.waitFor(() -> Components.onTheEventThread(functions.get(0)::getIcon) != null, WAIT),
                    "the icon never came: " + station.log());
            });
        }
    }

    /** The locomotives with a picture at the station, in the database's order. */
    private static List<Locomotive> pictured(StationRig rig)
    {
        return rig.model.getLocomotives().stream().filter(l -> l.getImageURL() != null && l.getImageURL().startsWith("http"))
            .sorted(java.util.Comparator.comparing(Locomotive::getName)).collect(Collectors.toList());
    }

    /** Where the locomotive database shows this locomotive's picture. */
    private static JLabel inTheDatabase(TrainControlUI ui, Locomotive train)
    {
        return Components.onTheEventThread(() ->
        {
            for (java.awt.Component each : ((JPanel) Reflect.get(LocomotiveSelector.class, ui.getLocSelector(), "MainLocList")).getComponents())
            {
                if (Reflect.get(LocomotiveSelectorItem.class, each, "loc") == train)
                    return (JLabel) Reflect.get(LocomotiveSelectorItem.class, each, "locIcon");
            }

            throw new AssertionError(train + " is not in the database");
        });
    }

    private static void put(TrainControlUI ui, JButton key, Locomotive train)
    {
        Components.run(() -> MainWindow.keyPages(ui).get(ui.getLocMappingNumber() - 1).put(key, train));
        ui.repaintMappings();
        Components.settle();
    }

    private static String pathOf(Locomotive train)
    {
        return java.net.URI.create(train.getImageURL()).getPath();
    }

    /** How many requests for a path starting so the station has had. */
    private static long asked(StandInStation station, String path)
    {
        return station.log().stream().filter(p -> p.startsWith(path)).count();
    }

    /** The station's own answers, and a picture wherever a picture lies. */
    private static BiFunction<String, Integer, byte[]> withPictures(BiFunction<String, Integer, byte[]> data)
    {
        byte[] picture = png();

        return (path, n) -> path.startsWith(CS3_PICTURES) || path.startsWith(CS2_PICTURES) ? picture : data.apply(path, n);
    }

    private static byte[] png()
    {
        return StandInStation.png(120);
    }

    private static File folder() throws IOException
    {
        return Files.createTempDirectory("tc-pictures").toFile();
    }

    private static <T> FutureTask<T> started(java.util.concurrent.Callable<T> work)
    {
        FutureTask<T> task = new FutureTask<>(work);
        Thread thread = new Thread(task, "pictures test");
        thread.setDaemon(true);
        thread.start();
        return task;
    }

    /** Stops the program at each of these lines of its log until `there` has answered, and keeps each answer. */
    private static final class AtLines extends Handler implements AutoCloseable
    {
        final List<String> said = Collections.synchronizedList(new ArrayList<>());

        volatile long tookMs;

        private final java.util.concurrent.Callable<Boolean> there;

        private final List<String> keys;

        AtLines(java.util.concurrent.Callable<Boolean> there, String... keys)
        {
            this.there = there;
            this.keys = Arrays.asList(keys);
            Logger.getLogger(MarklinControlStation.class.getName()).addHandler(this);
        }

        @Override
        public void publish(LogRecord record)
        {
            for (String key : this.keys)
            {
                if (record == null || record.getMessage() == null || !LogTap.says(record.getMessage(), key)) continue;

                long start = System.nanoTime();

                try
                {
                    this.said.add(key + " " + this.there.call());
                }
                catch (Exception e)
                {
                    this.said.add(key + " " + e);
                }

                this.tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            }
        }

        @Override
        public void flush()
        {
        }

        @Override
        public void close()
        {
            Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(this);
        }
    }
}
