package support;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.prefs.Preferences;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.Util;

/**
 * A throwaway copy of the fixture layout, with the window pointed at it (OB-111).
 *
 * Pointing the saved layout preference at a COPY rather than at `test/test_layout` keeps the real window, which writes
 * as well as reads, off the tracked fixture.
 *
 * Usage, in @BeforeClass and @AfterClass:
 *
 *     sandbox = LayoutSandbox.open();      // and construct the window AFTER this
 *     sandbox.close();
 *
 * @author Adam
 */
public final class LayoutSandbox implements AutoCloseable
{
    private final Preferences prefs = TrainControlUI.getPrefs();

    private final String was;

    private final Path folder;

    private LayoutSandbox(Path folder, String was)
    {
        this.folder = folder;
        this.was = was;
    }

    /**
     * Copies the fixture layout somewhere temporary and points the window's layout preference at it.
     *
     * @return the sandbox, to be closed when the class is done with it
     * @throws IOException if the fixture cannot be copied
     */
    public static LayoutSandbox open() throws IOException
    {
        return open(new File("test/test_layout"));
    }

    /**
     * The same, over a named folder, for a test that needs a particular railway, such as the operator's own: it is
     * COPIED, as the fixture is, so the original is only ever read.
     *
     * @param fixture the folder to copy; a missing one gives an empty sandbox, as with the fixture
     * @return the sandbox, to be closed when the class is done with it
     * @throws IOException if the folder cannot be copied
     */
    public static LayoutSandbox open(File fixture) throws IOException
    {

        Path to = Files.createTempDirectory("tc-sandbox-layout");

        if (fixture.isDirectory()) copy(fixture.toPath(), to);

        Preferences prefs = TrainControlUI.getPrefs();

        // Anything a killed JVM left behind is put back first: `close()` runs only if the JVM lives, and a leaked
        // preference naming a sandbox would be read by the APPLICATION too.
        repairALeakedPreference(prefs);

        String was = prefs.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

        // WRITTEN BEFORE the preference is changed, so a kill between the two lines leaves a true marker.
        rememberForRepair(was);

        prefs.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, to.toFile().getAbsolutePath());

        // For an ordinary exit that skips close() the hook is enough; the marker above covers a forced kill.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> putBack(prefs, was)));

        // Nobody is watching, which the window has no other way to know: a modal dialog (the new-track-diagram prompt)
        // stops an automated run.  Set here because every test that stands a window up calls this.
        Reflect.call(TrainControlUI.class, null, "setUnattended", true);

        return new LayoutSandbox(to, was);
    }

    /**
     * Puts the preference back to what it WAS, including unset: a test that leaves a path behind changes which layout
     * the application opens next time.
     */
    @Override
    public void close()
    {
        // Put back first, so an exception below cannot leave the application believing nobody is there.
        Reflect.call(TrainControlUI.class, null, "setUnattended", false);

        putBack(prefs, was);

        forgetTheRepairMarker();

        // Copies the program keeps of a stand-in's pictures (FR-369), not one class's to leave to the next
        if (SavedData.isolated()) Util.deleteTree(new File(Util.dataPath("tc_station_pictures")), 0);
    }

    /**
     * Puts the preference back to what it was, including back to unset: one place for `close`, the shutdown hook and
     * the repair after a killed JVM.
     *
     * @param was the value to restore, empty or null for "there was none"
     */
    private static void putBack(Preferences prefs, String was)
    {
        if (was == null || was.isEmpty())
        {
            prefs.remove(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF);
        }
        else
        {
            prefs.put(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, was);
        }
    }

    /**
     * Where the previous value is written down, so a killed JVM can be cleaned up after: in the temp directory, since
     * it is machine state and a file in the tree would be committed by somebody.
     */
    private static java.io.File repairMarker()
    {
        return new java.io.File(System.getProperty("java.io.tmpdir"), "tc-sandbox-layout-pref.marker");
    }

    /**
     * Writes down what the preference was, for a JVM that does not get to run `close`.  A marker that already exists is
     * NOT overwritten: the first holds the operator's real value.
     *
     * @param was the value before this sandbox took the preference
     */
    private static void rememberForRepair(String was)
    {
        try
        {
            if (repairMarker().exists()) return;

            java.nio.file.Files.write(repairMarker().toPath(),
                (was == null ? "" : was).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        catch (IOException cannotWrite)
        {
            // A sandbox that cannot write its marker still works; it just cannot be cleaned up after
            // a kill, which is where this started.
        }
    }

    /**
     * Removes the marker, once the preference is genuinely back.
     */
    private static void forgetTheRepairMarker()
    {
        try
        {
            java.nio.file.Files.deleteIfExists(repairMarker().toPath());
        }
        catch (IOException cannotDelete)
        {
        }
    }

    /**
     * Puts the preference back if a previous JVM was killed before it could: the marker's presence IS the diagnosis.
     * Acted on before this sandbox records its own value, or the repair would record the leaked path as the operator's.
     */
    private static void repairALeakedPreference(Preferences prefs)
    {
        try
        {
            if (!repairMarker().exists()) return;

            String was = DiskState.text(repairMarker());

            String now = prefs.get(TrainControlUI.LAYOUT_OVERRIDE_PATH_PREF, "");

            // Only if the preference is still pointing at a sandbox.  If somebody has since set it
            // deliberately, theirs wins and the marker is simply stale.
            if (now.contains("tc-sandbox-layout"))
            {
                putBack(prefs, was);

                System.out.println("LayoutSandbox: put the layout preference back to \"" + was
                    + "\" - a previous run was killed before it could");
            }

            forgetTheRepairMarker();
        }
        catch (IOException cannotRead)
        {
        }
    }

    /**
     * Parses through this parser and WIRES what came back, as `syncLayouts` does: parsing alone leaves every switch and
     * signal with a null accessory, so `TileGraph` refuses to trace through it (see `wiredPages`).
     *
     * @param model the control station whose accessory, feedback and route databases to wire against
     * @param parser the parser, already pointed at a layout folder
     * @return the pages, wired
     */
    public static java.util.List<org.traincontrol.base.LayoutDiagram> wired(
        org.traincontrol.marklin.MarklinControlStation model,
        org.traincontrol.marklin.file.CS2File parser) throws Exception
    {
        java.util.List<org.traincontrol.base.LayoutDiagram> pages = parser.parseLayout(
            new java.util.LinkedList<org.traincontrol.marklin.MarklinAccessory>());

        for (org.traincontrol.base.LayoutDiagram page : pages)
        {
            model.wireComponents(page, null);
        }

        return pages;
    }

    /** The pages of the layout in this folder, parsed by a parser of their own and {@link #wired} to this model. */
    public static java.util.List<org.traincontrol.base.LayoutDiagram> pagesIn(
        org.traincontrol.marklin.MarklinControlStation model, File folder) throws Exception
    {
        String path = "file:///" + folder.getAbsolutePath().replace(File.separatorChar, '/') + "/";

        org.traincontrol.marklin.file.CS2File parser = new org.traincontrol.marklin.file.CS2File(path, model);
        parser.setLayoutDataLoc(path);

        return wired(model, parser);
    }

    /**
     * The pages the MODEL parsed, wired to their accessories: `MarklinControlStation.syncLayouts` attaches them AFTER
     * the parse, and a second `CS2File` parser bypasses it (null accessories, `errorTileHasNoAddress`, railway in
     * pieces).
     *
     * @param model the control station, already built with this sandbox open
     * @return its pages, in its own order
     */
    public static java.util.List<org.traincontrol.base.LayoutDiagram> wiredPages(
        org.traincontrol.marklin.MarklinControlStation model)
    {
        java.util.List<org.traincontrol.base.LayoutDiagram> pages = new java.util.ArrayList<>();

        if (model == null) return pages;

        for (String name : model.getLayoutList())
        {
            org.traincontrol.base.LayoutDiagram page = model.getLayout(name);

            if (page != null) pages.add(page);
        }

        return pages;
    }

    /**
     * The session's railway built into the model with no train standing on it, so whatever a test draws is its own
     * train; an AssertionError when the setup does not build.
     */
    public static org.traincontrol.automation.Layout builtWithNoTrains(
        org.traincontrol.marklin.MarklinControlStation model, org.traincontrol.automationui.AutonomySession session)
        throws Exception
    {
        model.parseAuto(session.buildConfiguration());

        org.traincontrol.automation.Layout built = model.getAutoLayout();

        if (built == null) throw new AssertionError("the snapshot did not build");

        for (org.traincontrol.automation.Point point : built.getPoints())
        {
            if (point.getCurrentLocomotive() != null) built.moveLocomotive(null, point.getName(), true);
        }

        return built;
    }

    /** The places the runtime says this locomotive's tail lies over. */
    public static java.util.Set<String> claimedBy(org.traincontrol.automation.Layout railway,
        org.traincontrol.base.Locomotive train)
    {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();

        for (java.util.Map.Entry<String, org.traincontrol.base.Locomotive> claim
            : railway.placesCoveredByStandingTrains().entrySet())
        {
            if (claim.getValue() == train) out.add(claim.getKey());
        }

        return out;
    }

    /**
     * Where the copy lives, for a test that wants to look at what was written.
     */
    public File getFolder()
    {
        return folder.toFile();
    }

    /**
     * Does nothing: a simulation simulates by itself and a file's "simulate" is not read (FR-267).  Kept for the tests
     * that open their sandbox through it.
     *
     * @return this sandbox, so the call can sit on the line that opens it
     */
    public LayoutSandbox simulated()
    {
        return this;
    }

    /**
     * Takes the retired "simulate" off this copy's configurations: the railway no longer writes it (FR-267), so a
     * snapshot taken before the first capture would hold a key the capture drops.
     *
     * @return this sandbox
     * @throws IOException if a configuration cannot be read or written
     */
    public LayoutSandbox withoutTheRetiredSimulate() throws IOException
    {
        for (Path file : configurations())
        {
            org.json.JSONObject configuration = readJson(file);
            org.json.JSONObject globals = configuration.optJSONObject("globals");

            if (globals != null && globals.remove("simulate") != null) writeJson(file, configuration);
        }

        return this;
    }

    /**
     * Takes every train, home and timetable entry off this copy's autonomy configurations (FR-136): where trains stand
     * is working state, not the railway (`test/layouts/live-snapshot/README.md`, "Not invariants"); a test that needs a
     * train standing calls this, then `standing`.
     *
     * @return this sandbox
     * @throws IOException if a configuration cannot be read or written
     */
    public LayoutSandbox withNoTrains() throws IOException
    {
        for (Path file : configurations())
        {
            org.json.JSONObject configuration = readJson(file);

            org.json.JSONObject points = configuration.optJSONObject("points");

            if (points != null)
            {
                for (String key : points.keySet())
                {
                    org.json.JSONObject point = points.optJSONObject(key);

                    if (point == null) continue;

                    for (String property : new String[] {"loc", "facing", "arrivedFrom", "arrivedAlong", "home",
                        "homeFacing"})
                    {
                        point.remove(property);
                    }
                }
            }

            org.json.JSONObject globals = configuration.optJSONObject("globals");

            if (globals != null && globals.has("timetable")) globals.put("timetable", new org.json.JSONArray());

            writeJson(file, configuration);
        }

        return this;
    }

    /**
     * Stands a named train on a square of this copy's autonomy configurations.
     *
     * @param square the square, as the configuration keys it
     * @param locomotive the train's name, which the database must hold or the load leaves it out (OB-349)
     * @param facing the way it faces, N, E, S or W
     * @param arrivedFrom the side it came in from, or null for not known
     * @return this sandbox
     * @throws IOException if a configuration cannot be read or written
     */
    public LayoutSandbox standing(org.traincontrol.automationui.TileGraph.TileKey square, String locomotive, String facing,
        String arrivedFrom) throws IOException
    {
        for (Path file : configurations())
        {
            org.json.JSONObject configuration = readJson(file);

            org.json.JSONObject points = configuration.optJSONObject("points");

            if (points == null) configuration.put("points", points = new org.json.JSONObject());

            org.json.JSONObject point = points.optJSONObject(square.toString());

            if (point == null) points.put(square.toString(), point = new org.json.JSONObject());

            point.put("loc", new org.json.JSONObject().put("name", locomotive));
            point.put("facing", facing);

            if (arrivedFrom == null) point.remove("arrivedFrom");
            else point.put("arrivedFrom", arrivedFrom);

            writeJson(file, configuration);
        }

        return this;
    }

    /**
     * Makes this copy's timetable one entry: a train's run over the named points, in order.
     *
     * @param locomotive the train's name
     * @param points the Points the run passes, as the running railway names them, first to last
     * @return this sandbox
     * @throws IOException if a configuration cannot be read or written
     */
    public LayoutSandbox withATimetableOf(String locomotive, String... points) throws IOException
    {
        org.json.JSONArray path = new org.json.JSONArray();

        for (int i = 1; i < points.length; i++)
        {
            path.put(new org.json.JSONObject().put("start", points[i - 1]).put("end", points[i]));
        }

        org.json.JSONObject entry = new org.json.JSONObject().put("executionTime", 0L).put("secondsToNext", 0)
            .put("loc", locomotive).put("path", path);

        for (Path file : configurations())
        {
            org.json.JSONObject configuration = readJson(file);

            org.json.JSONObject globals = configuration.optJSONObject("globals");

            if (globals == null) configuration.put("globals", globals = new org.json.JSONObject());

            globals.put("timetable", new org.json.JSONArray().put(entry));

            writeJson(file, configuration);
        }

        return this;
    }

    /**
     * The autonomy configurations in this copy, one file each; none when it has no setup.
     */
    private java.util.List<Path> configurations() throws IOException
    {
        java.util.List<Path> out = new java.util.ArrayList<>();

        Path autonomy = folder.resolve("config").resolve("autonomy");

        if (!Files.isDirectory(autonomy)) return out;

        try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(autonomy, "configuration-*.json"))
        {
            for (Path file : files) out.add(file);
        }

        return out;
    }

    private static org.json.JSONObject readJson(Path file) throws IOException
    {
        return new org.json.JSONObject(new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void writeJson(Path file, org.json.JSONObject json) throws IOException
    {
        Files.write(file, json.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void copy(final Path from, final Path to) throws IOException
    {
        Files.walkFileTree(from, new SimpleFileVisitor<Path>()
        {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
            throws IOException
            {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));

                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException
            {
                Files.copy(file, to.resolve(from.relativize(file).toString()),
                    StandardCopyOption.REPLACE_EXISTING);

                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** The setup in this folder, opened on these pages as the application opens it: a session of its own. */
    public static org.traincontrol.automationui.AutonomySession sessionOn(File folder,
        java.util.List<org.traincontrol.base.LayoutDiagram> pages) throws IOException
    {
        org.traincontrol.automationui.AutonomySession session = new org.traincontrol.automationui.AutonomySession(folder);

        session.open(pages);

        return session;
    }
}
