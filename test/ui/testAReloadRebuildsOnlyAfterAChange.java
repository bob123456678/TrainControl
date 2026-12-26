package ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.swing.JMenuItem;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertSame;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Menus;
import support.Questions;
import support.Reflect;
import support.StandingTrain;
import support.StationDoors;

/**
 * An edit works the setup out once: the railway's reload and the save after it rebuild it again only where something a
 * rebuild reads changed since (OB-797), or the railway would run an old setup.
 */
public class testAReloadRebuildsOnlyAfterAChange extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";
    private static final String STATION = "TopMainR1";

    private TileKey station;

    /** The session's pages, counting the graphs its rebuild makes of them. */
    private static final class CountingPages extends ArrayList<LayoutDiagram>
    {
        int rebuilds;

        CountingPages(Collection<LayoutDiagram> pages)
        {
            super(pages);
        }

        @Override
        public Iterator<LayoutDiagram> iterator()
        {
            StackTraceElement[] from = new Throwable().getStackTrace();

            if (from[1].getClassName().equals(TileGraph.class.getName()) && from[2].getMethodName().equals("rebuild")
                && from[2].getClassName().equals(AutonomySession.class.getName())) rebuilds++;
            return super.iterator();
        }
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.open());
        loadTheConfiguration();
    }

    @BeforeMethod
    public void putTheSetupBack()
    {
        frozen.putBack();
        station = StandingTrain.squareNamed(session, STATION);
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        FrozenEditor.dispose(editor);
        editor = null;
        Questions.closeAll();
    }

    /** How often `edit`, and the reload it asks for, rebuilds the setup. */
    private static int rebuildsOf(Components.Action edit) throws Exception
    {
        CountingPages counting = new CountingPages(session.getPages());
        Object pages = Reflect.get(AutonomySession.class, session, "pages");
        Object railway = model.getAutoLayout();

        Reflect.field(AutonomySession.class, "pages").set(session, counting);
        try
        {
            edit.run();
            Components.settle();
        }
        finally
        {
            Reflect.field(AutonomySession.class, "pages").set(session, pages);
        }

        assertNotSame(model.getAutoLayout(), railway, "precondition: the edit did not reload the railway");
        return counting.rebuilds;
    }

    private static List<Point> pointsOf(TileKey square)
    {
        List<Point> out = new ArrayList<>();

        for (Point point : model.getAutoLayout().getPoints())
        {
            if (square.toString().equals(point.getSquare())) out.add(point);
        }

        assertFalse(out.isEmpty(), "precondition: the railway has no point at " + square);
        return out;
    }

    /**
     * A priority typed in Station Settings rebuilds the setup once, and the railway has it.
     *
     * MUTATION: in `AutonomySession.save`, call `rebuild` rather than `rebuildIfChanged`.
     */
    @Test(timeOut = 120000)
    public void testAPriorityTypedInStationSettingsRebuildsOnce() throws Exception
    {
        editor = frozen.editorOn(PAGE);

        StationSettingsWindow window = StationDoors.open(AutonomyPanel.in(editor), station);

        for (String priority : new String[] {"4", "7"})
        {
            assertEquals(rebuildsOf(() -> StationDoors.typeAndEnter(window, "station.priority", priority)), 1,
                "rebuilds of the setup for one priority typed");

            for (Point point : pointsOf(station)) assertEquals(point.getPriority(), Integer.parseInt(priority), point.getName());
        }

        StationDoors.close(window);
    }

    /**
     * So does an item of the autonomy editor's right-click menu.
     *
     * MUTATION: the same, or in `AutonomyConfigurationsPanel.loadPrepared`.
     */
    @Test(timeOut = 120000)
    public void testAMenuItemInTheAutonomyEditorRebuildsOnce() throws Exception
    {
        editor = frozen.editorOn(PAGE);

        JMenuItem item = Menus.item(Components.onTheEventThread(() -> AutonomyPanel.menuOn(AutonomyPanel.in(editor), station)),
            I18n.f("autosetup.ui.menuClearStationHereNamed", STATION));

        assertEquals(rebuildsOf(() -> Components.press(item)), 1, "rebuilds of the setup for one menu item");
        assertNull(session.captions().getCaptionTarget(station), "precondition: the item changed nothing");
    }

    /**
     * What changes between the rebuild and the reload, with no rebuild of its own, reaches the railway: a square renamed
     * straight in the setup, as an import does, a sensor's address changed on the diagram, and another configuration,
     * where a square is other points.
     *
     * MUTATION: in `AutonomySession.rebuildIfChanged`, never rebuild.
     */
    @Test(timeOut = 120000)
    public void testWhatChangesInBetweenReachesTheRailway() throws Exception
    {
        LayoutDiagramComponent sensor = model.getLayout(PAGE).getComponent(station.getX(), station.getY());
        int address = sensor.getLogicalAddress();
        accessoryDecoderType protocol = sensor.getProtocol();

        reloadAfter(() -> session.getStore().setPointName(station, "Renamed In Between"));
        for (Point point : pointsOf(station)) assertEquals(point.getName().indexOf("Renamed In Between"), 0, point.getName());

        try
        {
            reloadAfter(() -> sensor.setLogicalAddress(977, protocol, false));
            for (Point point : pointsOf(station)) assertEquals(point.getS88(), "977", point.getName());
        }
        finally
        {
            sensor.setLogicalAddress(address, protocol, false);
        }

        String running = ui.getActiveDiagramConfiguration();
        String other = "Turns there";
        TileKey turns = squareWithMorePointsWhereTrainsTurn();
        List<String> were = names(pointsOf(turns));

        session.getStore().configurationFiles().createConfiguration(other, running);
        session.getStore().getConfiguration(other).getJSONObject("points").getJSONObject(turns.toString())
            .put(AutonomyBuilder.CAN_REVERSE, true);

        try
        {
            Components.run(() ->
            {
                session.rebuild();
                ui.getAutonomyViewerPanel().load(other, false, false);
            });
            Components.settle();
            assertEquals(ui.getActiveDiagramConfiguration(), other, "precondition: the other configuration does not run");
            assertNotEquals(names(pointsOf(turns)), were, "precondition: a square trains turn on is the same points");
            assertEquals(new ArrayList<>(new TreeSet<>(session.getStationIndex().pointNamesAt(turns))),
                names(pointsOf(turns)), "the diagram's points for the square are not the railway's");
        }
        finally
        {
            Components.run(() -> ui.getAutonomyViewerPanel().load(running, false, false));
            session.getStore().configurationFiles().deleteConfiguration(other);
        }
    }

    /** A square that is other points once trains may turn on it, the setup left as it was. */
    private static TileKey squareWithMorePointsWhereTrainsTurn()
    {
        JSONObject setup = session.edits().snapshotSetup();

        return Components.onTheEventThread(() ->
        {
            try
            {
                for (TileKey square : session.getStationIndex().squares())
                {
                    List<String> names = session.getStationIndex().pointNamesAt(square);

                    session.stations().setPointProperty(square, AutonomyBuilder.CAN_REVERSE, true);
                    if (!names.equals(session.getStationIndex().pointNamesAt(square))) return square;
                }

                throw new AssertionError("precondition: no square is other points once trains may turn on it");
            }
            finally
            {
                session.edits().restoreSetup(setup);
                session.rebuild();
            }
        });
    }

    private static List<String> names(List<Point> points)
    {
        TreeSet<String> out = new TreeSet<>();

        for (Point point : points) out.add(point.getName());
        return new ArrayList<>(out);
    }

    /** The setup rebuilt, as by a door, then `change`, then the reload the door asked for. */
    private static void reloadAfter(Components.Action change)
    {
        Components.run(() ->
        {
            session.rebuild();
            change.run();
            ui.rebuildRunningLayoutFromSetup(false, null);
        });
        Components.settle();
    }

    /**
     * Each thing a rebuild reads, changed on its own, is rebuilt for; nothing changed is not.
     *
     * MUTATION: leave any of them out of `whatARebuildReads` (or of `whatTheSetupAndTheSquaresSay`), or the station index
     * out of `rebuildIfChanged`.
     */
    @Test(timeOut = 120000)
    public void testEachThingARebuildReadsIsRebuiltFor() throws Exception
    {
        LayoutDiagram page = model.getLayout(PAGE);
        LayoutDiagramComponent piece = page.getComponent(station.getX(), station.getY());
        LayoutDiagramComponent threeWay = threeWay();
        Accessory second = threeWay.getAccessory2();
        accessoryDecoderType protocol = piece.getProtocol();
        String label = piece.getLabel();
        Locale language = I18n.getLocale();
        @SuppressWarnings("unchecked")
        Set<TileKey> turned = (Set<TileKey>) Reflect.get(AutonomySession.class, session, "turned");
        Map<String, Components.Action> changes = new LinkedHashMap<>();

        changes.put("the setup", () -> session.getStore().setTileLength(station, session.getStore().getTileLength(station) + 1));
        changes.put("a placement", () -> session.getStore().getConfiguration(session.getStore().getActiveConfiguration())
            .getJSONObject("points").getJSONObject(station.toString()).put("loc", new JSONObject().put("name", "OB-797")));
        changes.put("no configuration in use", () -> session.getStore().setActiveConfiguration(null));
        changes.put("a piece in another's place", () -> page.addComponent(new LayoutDiagramComponent(piece), piece.getX(), piece.getY()));
        changes.put("a label", () -> piece.setLabel("OB-797"));
        changes.put("a protocol", () -> Reflect.set(LayoutDiagramComponent.class, piece, "protocol",
            protocol == accessoryDecoderType.DCC ? accessoryDecoderType.MM2 : accessoryDecoderType.DCC));
        changes.put("a three-way's second accessory", () -> threeWay.setAccessory2(null));
        changes.put("the language", () -> I18n.setLocale(Locale.GERMAN.equals(language) ? Locale.FRENCH : Locale.GERMAN));
        changes.put("a square turned", () -> turned.add(station));
        changes.put("the station index", () -> session.stations().setPointProperty(station, "priority",
            session.stations().getPointProperty(station, "priority")));

        for (Map.Entry<String, Components.Action> change : changes.entrySet())
        {
            JSONObject setup = session.edits().snapshotSetup();

            try
            {
                Components.run(() ->
                {
                    session.rebuild();
                    session.rebuild();

                    TileGraph graph = session.getGraph();

                    session.rebuildIfChanged();
                    assertSame(session.getGraph(), graph, "nothing changed was rebuilt, before " + change.getKey());
                    change.getValue().run();
                    session.rebuildIfChanged();
                    assertNotSame(session.getGraph(), graph, "not rebuilt for " + change.getKey());
                });
            }
            finally
            {
                Reflect.set(LayoutDiagramComponent.class, piece, "protocol", protocol);
                piece.setLabel(label);
                page.addComponent(piece, piece.getX(), piece.getY());
                threeWay.setAccessory2(second);
                I18n.setLocale(language);
                turned.clear();
                Components.run(() ->
                {
                    session.edits().restoreSetup(setup);
                    session.rebuild();
                });
            }
        }
    }

    private static LayoutDiagramComponent threeWay()
    {
        for (LayoutDiagram page : session.getPages())
        {
            for (LayoutDiagramComponent piece : page.getAll())
            {
                if (piece.isThreeWay() && piece.getAccessory2() != null) return piece;
            }
        }

        throw new AssertionError("precondition: the railway has no three-way switch");
    }
}
