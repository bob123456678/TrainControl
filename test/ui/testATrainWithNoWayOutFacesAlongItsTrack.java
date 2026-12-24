package ui;

import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LogTap;
import support.MainWindow;
import support.Menus;
import support.Settle;
import support.StationDoors;

/**
 * The locomotive on a square no track leads out of faces a way its track runs, not east (OB-348).  Run at
 * TunnelLeftPark on the frozen `live-snapshot`, both arrows of 8,7 below it red, through the real window's diagram
 * monitor.  The icon may guess but must lie along the track; a recorded facing the track does not run is shown by
 * none of the icon, the caption and Change Direction.  A train can also be put there (OB-350).
 *
 * MUTATION: take the setup's facing out of `DiagramMonitorDriver.recordedFacingsChanged` and the first claim fails;
 * return null from `SetupTrains.facingWhereNoCopySays` where nothing is recorded and the second does; ask the
 * facings only at a bind and the third does; let the caption read the record as it stands, or the menu add it, and the
 * fourth does.
 *
 * @author Adam
 */
public class testATrainWithNoWayOutFacesAlongItsTrack extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** TunnelLeftPark's square, and the square below it whose arrows are both made red. */
    private static final TileKey PLATFORM = new TileKey(PAGE, 8, 6);
    private static final TileKey BELOW = new TileKey(PAGE, 8, 7);

    private static final String OUR_TRAIN = "OB-348 icon probe";

    private static MarklinLocomotive train;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.window("live-snapshot"), "no autonomy configuration on the snapshot");

        loadTheConfiguration();

        TilePorts.Route track = theTrackAt(PLATFORM);

        assertTrue(track.touches(Side.N) && !track.touches(Side.E), "precondition: TunnelLeftPark does not run north to"
            + " south on this snapshot");

        train = model.newMM2Locomotive(OUR_TRAIN, 2398);

        assertNotNull(train, "could not create this class's train");
    }

    /** The setup as it opened and the railway built from it, this class's train off both, and no editor open. */
    @BeforeMethod
    public void putTheSetupBack() throws Exception
    {
        FrozenEditor.dispose(editor);

        editor = null;

        liftIt();

        frozen.putBack();
    }

    @AfterClass(alwaysRun = true)
    public void forgetTheTrain()
    {
        MainWindow.answerThePlacement(null, null, null);

        if (model != null) model.deleteLoc(OUR_TRAIN);
    }

    /** With the setup's facing south, as Adam's is, the locomotive faces south. */
    @Test
    public void testItFacesTheWayTheSetupRecords() throws Exception
    {
        standItThere(Side.S, false);

        assertEquals(look(null).getFacing(), Side.S, "the locomotive on TunnelLeftPark, which no track leads out of, does not"
            + " face the way the setup records and the caption shows - Adam, OB-348: \"the icon is rotated to the east,"
            + " even though the only allowed directions are n/s\"");
    }

    /** With nothing recorded, it still faces a way its track runs. */
    @Test
    public void testWithNothingRecordedItFacesAlongTheTrack() throws Exception
    {
        standItThere(null, false);

        TileOverlay shown = look(null);

        assertTrue(facesAlongTheTrack(shown), "the locomotive on TunnelLeftPark, with"
            + " no facing recorded and no track leading out, faces " + shown.getFacing() + " - drawn east, across track"
            + " that runs north and south (OB-348)");
    }

    /**
     * A facing written after the diagram was bound reaches the icon at the refresh every door ends with, with no
     * rebuild.
     */
    @Test
    public void testAFacingWrittenLaterReachesTheIcon() throws Exception
    {
        standItThere(Side.S, false);

        assertEquals(look(Side.S).getFacing(), Side.S, "precondition: the icon does not face the facing recorded");

        // As a door leaves it: the record written, then the refresh every door ends with - and no rebuild
        session.trains().setFacing(PLATFORM, null);

        Components.run(() -> ui.updateVisiblePoints());

        assertEquals(look(Side.N).getFacing(), Side.N, "the locomotive on TunnelLeftPark still faces the facing recorded"
            + " before a door cleared it, until some later rebuild turns it round (V348-C2)");
    }

    /**
     * A recorded facing the track does not run is shown by none of the three: the icon lies along the track, the
     * caption has no east arrow, and Change Direction is grayed.
     */
    @Test
    public void testAFacingTheTrackDoesNotRunIsShownNowhere() throws Exception
    {
        standItThere(Side.E, false);

        TileOverlay shown = look(Side.N);

        assertTrue(facesAlongTheTrack(shown), "the locomotive on TunnelLeftPark, with"
            + " east recorded on track that runs north and south, faces " + shown.getFacing() + " (OB-348)");

        List<String> captions = captionsNamingTheTrain();

        for (String caption : captions)
        {
            assertFalse(caption.contains(StationCaption.ARROW_E), "the caption on TunnelLeftPark points east, on track"
                + " that runs north and south, while the icon lies along it (V348-C1): " + caption);
        }

        assertFalse(captions.isEmpty(), "precondition: no caption on TunnelLeftPark names the train");

        assertFalse(changeDirectionAt(PLATFORM).getComponent(0).isEnabled(), "Change Direction on TunnelLeftPark, which no"
            + " track leads out of, is offered with east recorded, on track that runs north and south, while the icon lies"
            + " along it (V348-C1)");
    }

    /**
     * Where the railway does not hold the setup's train, a recorded facing the track does not run is ticked in the Is
     * Facing menu no more than the caption shows it, and once the railway is built from that setup (which cannot stand
     * the train) its icon lies along the track.
     *
     * MUTATION: let the menu read the record as it stands again (OB-177's tick) and this fails; draw a train on no
     * Point facing its record as it stands, and this fails at the icon.
     */
    @Test
    public void testOffTheTrackTheMenuAndTheCaptionAgreeWhereThereIsAWayOut() throws Exception
    {
        final TileKey tunnel = new TileKey(PAGE, 7, 7);

        assertFalse(session.trains().facingChoices(tunnel).isEmpty(), "precondition: Tunnel has no way out on this snapshot");

        assertFalse(theTrackAt(tunnel).touches(Side.E), "precondition: Tunnel's track runs east");

        // No copy of Tunnel faces east, so the railway cannot stand the train
        TileOverlay shown = recordItFacingEastAndLook(tunnel);

        assertTrue(facesAlongTheTrack(shown), "the locomotive at Tunnel, which the"
            + " railway cannot stand with east recorded, faces " + shown.getFacing() + " on track that runs north and"
            + " south - Adam: \"it must be N/S or a N/S track\" (V348C-C1)");

        final JPopupMenu menu = changeDirectionAt(tunnel);
        final String caption = Components.onTheEventThread(() -> ui.stationCaptions().autonomyCaptionTextAt(tunnel));

        assertTrue(caption == null || !caption.contains(StationCaption.ARROW_E), "precondition: the caption at"
            + " Tunnel points east, on track that runs north and south: " + caption);

        String east = I18n.t("autosetup.ui.facingE");
        String nowEast = I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide("E"));

        for (JMenuItem item : Components.all(menu, JMenuItem.class, null))
        {
            assertFalse(nowEast.equals(item.getText()) || item.isSelected() && east.equals(item.getText()), "Change"
                + " Direction at Tunnel says east, on track that runs north and south, where the caption shows no"
                + " arrow (V348B-C3)");
        }
    }

    /**
     * On a square nothing arrives at, with one way out, the caption's arrow is the icon's: that way out, though the
     * setup records the other way along the track (OB-510).
     *
     * MUTATION: let `StationCaptionText.facingArrowOf` read the setup's record before the only way out, and this fails.
     */
    @Test
    public void testWithOneWayOutTheCaptionPointsWhereTheIconDoes() throws Exception
    {
        // 8,7 one-way away from TunnelLeftPark: trains leave it south and none arrive
        standItThere(Side.N, true);

        assertTrue(session.getStationIndex().facingsAt(PLATFORM).isEmpty(), "precondition: TunnelLeftPark's copy"
            + " records a facing");

        Components.run(() -> ui.updateVisiblePoints());

        assertEquals(look(Side.S).getFacing(), Side.S, "precondition: the icon does not face the only way out");

        String captions = String.join("", captionsNamingTheTrain());

        assertTrue(captions.contains(OUR_TRAIN.substring(0, 3)), "precondition: no caption on"
            + " TunnelLeftPark names the train: " + captions);

        assertTrue(captions.contains(StationCaption.ARROW_S) && !captions.contains(
            StationCaption.ARROW_N), "the caption on TunnelLeftPark, whose only way out is south, points the way the"
            + " setup records while the icon faces south (OB-510): " + captions);
    }

    /**
     * On a square nothing arrives at, with one way out, Change Direction ticks that way out, where the caption and icon
     * point, though the setup records the other way along the track, and offers nothing else to pick (OB-510).
     *
     * MUTATION: drop the only way out from `EditorTileMenus.facingFacts`, and this fails.
     */
    @Test
    public void testWithOneWayOutChangeDirectionTicksIt() throws Exception
    {
        // 8,7 one-way away from TunnelLeftPark: trains leave it south and none arrive
        standItThere(Side.N, true);

        final JMenuItem change = (JMenuItem) changeDirectionAt(PLATFORM).getComponent(0);

        assertEquals(change.getText(), I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide("S")),
            "Change Direction on TunnelLeftPark, whose only way out is south, names another facing while the"
            + " caption and icon point south (OB-510)");

        assertFalse(change.isEnabled(), "Change Direction on TunnelLeftPark, which a train can leave only south,"
            + " offers a choice (OB-510)");
    }

    /** The same on every square of the snapshot that offers one facing, for every way its track does not run. */
    @Test
    public void testEverySquareWithOneWayOutGuessesIt()
    {
        int asked = 0;

        for (TileKey square : new ArrayList<>(session.getStationIndex().squares()))
        {
            List<Side> offered = session.trains().facingChoices(square);

            if (offered.size() != 1) continue;

            Set<Side> track = new HashSet<>();

            for (TilePorts.Route route : session.directions().getRoutes(square).values())
            {
                track.add(route.getA());
                track.add(route.getB());
            }

            for (Side off : Side.values())
            {
                if (track.contains(off)) continue;

                session.trains().setFacing(square, off);

                asked++;

                assertEquals(session.trains().facingWhereNoCopySays(square), offered.get(0), "a train recorded facing " + off
                    + " at " + square + ", whose track does not run that way and whose one way out is "
                    + offered.get(0) + ", is drawn facing elsewhere (V348D-C1)");
            }
        }

        assertTrue(asked > 0, "precondition: no square of the snapshot offers one facing");
    }

    /**
     * On a square with one way out, a train the railway cannot stand - its recorded facing off the track - faces that
     * way out, which Change Direction names.
     *
     * MUTATION: guess the track's first way before the facing the square offers, and this fails at TunnelRightPark,
     * whose one way out is south on track that runs from the north.
     */
    @Test
    public void testOffTheTrackWithOneWayOutItFacesThatWay() throws Exception
    {
        final TileKey square = new TileKey(PAGE, 10, 6);

        List<Side> offered = session.trains().facingChoices(square);

        assertEquals(offered.size(), 1, "TunnelRightPark does not offer one facing here: " + offered);

        assertFalse(theTrackAt(square).touches(Side.E), "precondition: TunnelRightPark's track runs east");

        final TileOverlay shown = recordItFacingEastAndLook(square);

        String said = ((JMenuItem) changeDirectionAt(square).getComponent(0)).getText();

        assertEquals(said, I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide(offered.get(0).name())),
            "precondition: Change Direction does not name TunnelRightPark's one way out");

        assertEquals(shown.getFacing(), offered.get(0), "the locomotive at TunnelRightPark, which the railway cannot"
            + " stand with east recorded, faces away from the one way out Change Direction names (V348D-C1)");
    }

    /**
     * On TunnelLeftPark with no way out, the diagram's Place is offered and stands the train where the editor's Place
     * does, with the same facing recorded (OB-350).
     *
     * MUTATION: gray the diagram's Place where no copy can leave again, and this fails.
     */
    @Test
    public void testTheDiagramsPlaceStandsItWhereTheEditorsDoes() throws Exception
    {
        final Placed byTheEditor = placedByTheEditor();

        closeItOff();

        placeByTheDiagram();

        assertPlacedWhereTheEditorDid(byTheEditor, "the track diagram's Place");
    }

    /**
     * And Control+V there stands it where the editor's Place does, with the same facing recorded (OB-350).
     *
     * MUTATION: refuse the paste where no copy can leave again, and this fails.
     */
    @Test
    public void testThePasteStandsItWhereTheEditorsPlaceDoes() throws Exception
    {
        final Placed byTheEditor = placedByTheEditor();

        closeItOff();

        makeItTheActiveTrain();

        final Object handled = MainWindow.keyOver(ui, PLATFORM, KeyEvent.VK_V, true);

        Components.drain(8);

        assertEquals(handled, Boolean.TRUE, "Control+V over TunnelLeftPark was not taken");

        assertPlacedWhereTheEditorDid(byTheEditor, "Control+V");
    }

    /**
     * And the diagram's Place there is saved: read back from disk, the setup stands the train on TunnelLeftPark, where
     * no copy gives a facing (OB-373).
     *
     * MUTATION: save only where a copy gives a facing (`facingChosen != null &&` before the save in `rememberPlacement`),
     * and this fails.
     */
    @Test
    public void testTheDiagramsPlaceThereIsSaved() throws Exception
    {
        closeItOff();

        // On disk without it, so only the click's own save can put it there
        session.save();

        assertNotEquals(placedOnDisk(), OUR_TRAIN, "precondition: the setup on disk already stands the train on"
            + " TunnelLeftPark");

        placeByTheDiagram();

        assertEquals(session.trains().getLocomotiveNameAt(PLATFORM), OUR_TRAIN, "precondition: the track diagram's Place did"
            + " not put the train on TunnelLeftPark in the setup");

        assertEquals(placedOnDisk(), OUR_TRAIN, "the track diagram's Place on TunnelLeftPark, where no copy gives a"
            + " facing, was not saved: the setup read back from disk does not stand the train there, so it is gone at"
            + " the next configuration load (OB-373)");
    }

    /**
     * And a save that fails there is logged with debug mode off, as the paste and the locomotive dialog log theirs
     * (OB-373).  A read-only setup file is the failure; read from the station's logger, which every log line passes.
     *
     * MUTATION: log the failure in `rememberPlacement` only in debug mode again, and this fails.
     */
    @Test
    public void testAFailedSaveOfTheDiagramsPlaceIsLogged() throws Exception
    {
        final boolean wasDebug = model.isDebug();

        final File setup = new File(sandbox.getFolder(), "config" + File.separator + "autonomy" + File.separator
            + "setup.json");

        try
        {
            closeItOff();

            assertTrue(setup.isFile(), "precondition: no setup file at " + setup);

            model.debug(false);

            // A file that cannot be written
            assertTrue(setup.setReadOnly(), "precondition: the setup file would not be made read-only");

            LogTap.listen();

            int before = LogTap.logged().length();

            placeByTheDiagram();

            String said = LogTap.logged().substring(before);

            assertTrue(said.contains(setup.getName()), "the track diagram's Place on TunnelLeftPark could not save the"
                + " setup, and with debug mode off the log does not say so, while the paste and the locomotive dialog"
                + " log a failed save (OB-373); the log reads: " + said);
        }
        finally
        {
            setup.setWritable(true);

            model.debug(wasDebug);
        }
    }

    /** Where a door left this class's train at TunnelLeftPark: the Point it stands on, and the facing recorded. */
    private static final class Placed
    {
        final String point = standingOn();
        final Side facing = session.trains().getFacing(PLATFORM);
    }

    /** The train stands on the Point the editor's Place chose, with its facing recorded; `how` names the door. */
    private static void assertPlacedWhereTheEditorDid(Placed byTheEditor, String how)
    {
        assertEquals(standingOn(), byTheEditor.point, how + " stood the train on another Point of TunnelLeftPark,"
            + " which no track leads out of, than the editor's Place does (OB-350)");

        assertEquals(session.trains().getFacing(PLATFORM), byTheEditor.facing, how + " recorded another facing on"
            + " TunnelLeftPark than the editor's Place does (OB-350)");
    }

    /** The train the setup on disk stands on TunnelLeftPark, read from the file as a configuration load reads it. */
    private static String placedOnDisk() throws Exception
    {
        AutonomySession read = new AutonomySession(sandbox.getFolder());

        read.getStore().load();

        assertNotNull(read.getStore().getActiveConfiguration(), "precondition: the setup on disk has no configuration");

        return read.trains().getLocomotiveNameAt(PLATFORM);
    }

    /**
     * Closes TunnelLeftPark off, puts this class's train there by the editor's Place and builds the railway from the
     * setup.
     */
    private static Placed placedByTheEditor() throws Exception
    {
        closeItOff();

        final AutonomyEditorPanel panel = new AutonomyEditorPanel(session, PAGE, () -> { });

        panel.setRunningLayoutSource(() -> model.getAutoLayout());
        panel.setLayoutSource(() -> model.getAutoLayout());
        panel.setLocomotiveNames(() -> model.getLocList());

        // The method the Train tab's choice and the right-click Place both call; posted, as it may ask
        SwingUtilities.invokeLater(() -> AutonomyPanel.call(panel, "placeLocomotive", PLATFORM, OUR_TRAIN));

        Settle.until(() -> OUR_TRAIN.equals(session.trains().getLocomotiveNameAt(PLATFORM)), 10000);

        assertEquals(session.trains().getLocomotiveNameAt(PLATFORM), OUR_TRAIN, "precondition: the editor's Place did not put the"
            + " train on TunnelLeftPark");

        buildTheRailway();

        assertNotNull(standingOn(), "precondition: the railway built from the editor's Place stands the train on no Point");

        return new Placed();
    }

    /**
     * Makes both arrows of 8,7 red, records TunnelLeftPark facing south, takes this class's train off the railway and
     * the setup, and builds the railway from the setup - so a door that records no facing is told apart from one that
     * leaves the record standing.
     */
    private static void closeItOff() throws Exception
    {
        liftIt();

        // The snapshot has a train there, in the setup and on the railway
        emptyTheRailwayAt(PLATFORM);

        session.trains().placeLocomotive(PLATFORM, null);

        closeOffTheWayOut(Side.S, false);

        assertNull(session.trains().getLocomotiveNameAt(PLATFORM), "precondition: the setup still places a train on"
            + " TunnelLeftPark");

        assertNull(standingOn(), "precondition: the train still stands on TunnelLeftPark");

        assertEquals(session.trains().getFacing(PLATFORM), Side.S, "precondition: the setup does not record TunnelLeftPark facing"
            + " south");

        List<Side> sides = session.stations().unbarredArrivalSides(PLATFORM);

        MainWindow.answerThePlacement(sides == null || sides.isEmpty() ? "N" : sides.get(0).name(), null,
            TailCrossedPrompt.DISMISSED);
    }

    /** Right-clicks TunnelLeftPark on the track diagram and chooses Place, with this class's train the active one. */
    private static void placeByTheDiagram() throws Exception
    {
        makeItTheActiveTrain();

        final JPopupMenu menu = StationDoors.diagramMenu(ui, PLATFORM);

        final String label = I18n.f("layout.ui.menuPlaceLocomotive", OUR_TRAIN);

        final JMenuItem place = Components.onTheEventThread(() -> Menus.find(menu, label));

        assertNotNull(place, "the right-click menu on TunnelLeftPark has no " + label + " item");

        assertTrue(place.isEnabled(), "the right-click menu on TunnelLeftPark, which no track leads out of, greys "
            + label + " while the editor's Place puts the train there - Adam, OB-350: \"they should be consistent, and"
            + " allowed.\" (" + place.getToolTipText() + ")");

        Components.press(place);

        Settle.until(() -> standingOn() != null, 10000);

        Components.drain(8);

        assertNotNull(standingOn(), "the right-click Place did not put the train on TunnelLeftPark");
    }

    /** Makes this class's train the active locomotive, as the window makes one. */
    private static void makeItTheActiveTrain()
    {
        // Not again: mapping the active train to its button a second time takes it off
        if (!isTheActiveTrain()) ui.mapLocToCurrentButton(OUR_TRAIN);

        assertTrue(Settle.until(() -> isTheActiveTrain(), 10000), "precondition: "
            + OUR_TRAIN + " could not be made the active locomotive");

        Components.settle();
    }

    private static boolean isTheActiveTrain()
    {
        return ui.getActiveLoc() != null && OUR_TRAIN.equals(ui.getActiveLoc().getName());
    }

    /** The Point of TunnelLeftPark this class's train stands on, or null. */
    private static String standingOn()
    {
        Point at = model.getAutoLayout().getLocomotiveLocation(train);

        return at != null && session.getStationIndex().pointNamesAt(PLATFORM).contains(at.getName()) ? at.getName() : null;
    }

    /** Takes this class's train off the railway, wherever it stands, and puts the questions' dialogs back. */
    private static void liftIt()
    {
        MainWindow.answerThePlacement(null, null, null);

        Components.run(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() == train) point.setLocomotive(null);
            }
        });
    }

    /** Takes whatever stands on a square off the railway, and leaves the setup as it is. */
    private static void emptyTheRailwayAt(TileKey square)
    {
        Components.run(() ->
        {
            for (String name : session.getStationIndex().pointNamesAt(square))
            {
                Point copy = model.getAutoLayout().getPoint(name);

                if (copy != null) copy.setLocomotive(null);
            }
        });
    }

    /** The one road of a square with a single track. */
    private static TilePorts.Route theTrackAt(TileKey square)
    {
        return session.directions().getRoutes(square).values().iterator().next();
    }

    /** Whether it faces a way the track of the squares used here runs, north to south. */
    private static boolean facesAlongTheTrack(TileOverlay shown)
    {
        return shown.getFacing() == Side.N || shown.getFacing() == Side.S;
    }

    /** The captions on TunnelLeftPark, on every page that shows it, that name this class's train. */
    private static List<String> captionsNamingTheTrain() throws Exception
    {
        Components.run(() -> ui.updateVisiblePoints());

        Components.drain(8);

        return Components.onTheEventThread(() ->
        {
            List<String> captions = new ArrayList<>();

            for (JLabel caption : ui.getLayoutStations(PLATFORM))
            {
                String text = caption.getText();

                if (text != null && text.contains(OUR_TRAIN.substring(0, 3))) captions.add(text);
            }

            return captions;
        });
    }

    /**
     * Stands this class's train on TunnelLeftPark with this facing recorded, the way out closed as `closeOffTheWayOut`
     * does, and starts the diagram.
     */
    private static void standItThere(Side recorded, boolean leaveSouth) throws Exception
    {
        closeOffTheWayOut(recorded, leaveSouth);

        assertEquals(session.trains().getFacing(PLATFORM), recorded, "precondition: the setup does not record the facing given");

        List<String> names = session.getStationIndex().pointNamesAt(PLATFORM);

        assertEquals(names.size(), 1, "precondition: TunnelLeftPark is not one Point: " + names);

        Point copy = model.getAutoLayout().getPoint(names.get(0));

        assertNotNull(copy, "precondition: the railway has no TunnelLeftPark");

        emptyTheRailwayAt(PLATFORM);

        copy.setLocomotive(train);

        MainWindow.showTheTrains(ui, session);
    }

    /** What the diagram shows on TunnelLeftPark once it shows the train, facing the way given, if any. */
    private static TileOverlay look(Side facing)
    {
        TileOverlay seen = MainWindow.awaitMark(ui, PLATFORM, mark -> mark != null && mark.hasTrain()
            && (facing == null || mark.getFacing() == facing));

        assertTrue(seen != null && seen.hasTrain() && seen.isParked(), "precondition: the diagram shows no train"
            + " standing on TunnelLeftPark: " + seen);

        return seen;
    }

    /**
     * Makes both arrows of 8,7 red (only the northward one where `leaveSouth`), records TunnelLeftPark facing the way
     * given, builds the railway from the setup and checks Change Direction offers no way out.
     */
    private static void closeOffTheWayOut(Side recorded, boolean leaveSouth) throws Exception
    {
        for (Map.Entry<RouteId, TilePorts.Route> road : session.directions().getRoutes(BELOW).entrySet())
        {
            session.directions().setDirection(BELOW, road.getKey(), !leaveSouth ? Direction.NONE
                : road.getValue().getA() == Side.N ? Direction.TOWARD_B : Direction.TOWARD_A);
        }

        session.trains().setFacing(PLATFORM, recorded);

        buildTheRailway();

        assertTrue(session.trains().facingChoices(PLATFORM).isEmpty(), "precondition: TunnelLeftPark still has a way out: "
            + session.trains().facingChoices(PLATFORM));
    }

    /** Builds the railway from the setup as it is now. */
    private static void buildTheRailway() throws Exception
    {
        Components.run(() -> ui.rebuildRunningLayoutFromSetup());

        Components.drain(8);
    }

    /**
     * Stands the train on a square in the setup alone, facing east, where no copy does, so the railway built from it
     * cannot stand it; what the diagram shows there once it shows a train.
     */
    private static TileOverlay recordItFacingEastAndLook(TileKey square) throws Exception
    {
        emptyTheRailwayAt(square);

        session.trains().placeLocomotive(square, OUR_TRAIN);
        session.trains().setFacing(square, Side.E);

        buildTheRailway();

        final String station = session.getStore().getPointName(square);

        assertTrue(session.trains().trainsOnNoPoint().containsKey(square), "precondition: the railway stands the train at "
            + station + " on a Point, so the diagram does not draw it as a train on no Point");

        MainWindow.showTheTrains(ui, session);

        TileOverlay shown = MainWindow.awaitMark(ui, square, mark -> mark != null && mark.hasTrain());

        assertTrue(shown != null && shown.hasTrain(), "precondition: the diagram shows no train at " + station + ": " + shown);

        return shown;
    }

    /** What Change Direction puts on a square's right-click menu in an editor on the page; the next claim closes it. */
    private static JPopupMenu changeDirectionAt(TileKey square) throws Exception
    {
        editor = frozen.render(model.getLayout(PAGE), true);

        Components.drain(8);

        final JPopupMenu menu = new JPopupMenu();

        Components.run(() -> AutonomyPanel.in(editor).addFacingItems(menu, square));

        assertTrue(menu.getComponentCount() > 0, "precondition: no Change Direction for the train at "
            + session.getStore().getPointName(square));

        return menu;
    }
}
