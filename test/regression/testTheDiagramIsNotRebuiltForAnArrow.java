package regression;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import java.util.ArrayList;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.layout.LayoutLabel;

/**
 * MT-334 - changing one pathing arrow repaints the arrows, not every tile on the page (OB-185).  The panel's light
 * redraw door, `annotationsChanged`, re-sets the annotations on the labels already there; the four doors that change a
 * direction the ordinary way must use it instead of `setupChanged`, which runs `LayoutEditor.refreshGrid` and builds
 * every label again:
 *
 * - `cycle` - LEFT-CLICKING A PIECE OF TRACK;
 * - `applyArmMask` - clicking a switch, a crossing or a double curve, and the Open/Shut arm items;
 * - `setAllBranches` - "All branches: both ways / closed";
 * - `directionItem` - the per-route radio on the right-click menu.
 *
 * Asserted by identity: a rebuild replaces every `LayoutLabel` in the grid, an annotation refresh leaves them and
 * repaints only those whose annotation differs, so the tiles are collected before and after the click and compared as
 * objects.
 *
 * MUTATION: point any of the four doors back at `setupChanged()` and
 * `testClickingATrackTileKeepsTheTilesItDidNotChange` fails with every label replaced. Make
 * `annotationsChanged` do nothing at all and `testTheClickStillChangesTheArrow` fails.
 *
 * @author Adam
 */
public class testTheDiagramIsNotRebuiltForAnArrow extends support.FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** A piece of plain track with exactly one route through it - what `cycle` acts on. */
    private static TileKey track;

    private static RouteId route;

    /** The direction that square's run had before the click, and after it. */
    private static Direction before;
    private static Direction after;

    /** The tiles of the grid before the click and after it, as objects. */
    private static List<LayoutLabel> tilesBefore;
    private static List<LayoutLabel> tilesAfter;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // THE FROZEN COPY, NOT THE RAILWAY HE IS OPERATING (OB-111, `test/layouts/live-snapshot`): the SHAPE is what
        // this class is about; where his trains stand, how long they are and which side they came in by are not.
        use(support.FrozenEditor.window("live-snapshot"),
            "no autonomy configuration, so there are no arrows to change");

        final LayoutDiagram page = frozen.pageOrFail(PAGE);

        track = plainTrackOn(page);

        if (track == null) throw new AssertionError("no single-route track square on " + PAGE);

        route = session.directions().getRoutes(track).keySet().iterator().next();

        editor = frozen.render(page, true);

        settleTheTiles();

        tilesBefore = tilesOf(editor);

        before = session.getGraph().getDirection(track, route);

        // THE PRODUCTION DOOR: what LayoutEditor.receiveClickEvent calls when a square is left-clicked in autonomy
        // mode, with no tool selected.
        javax.swing.SwingUtilities.invokeAndWait(() ->
            AutonomyEditorPanel.of(editor).tileClicked(track, page.getComponent(track.getX(),
                track.getY()), false));

        settleTheTiles();

        after = session.getGraph().getDirection(track, route);

        tilesAfter = tilesOf(editor);
    }

    /**
     * The defect: the click left every tile on the page where it was.
     */
    @Test
    public void testClickingATrackTileKeepsTheTilesItDidNotChange()
    {
        assertFalse(tilesBefore.isEmpty(), "the editor drew no tiles at all");

        assertEquals(tilesAfter.size(), tilesBefore.size(),
            "the page has a different number of tiles after one arrow was changed");

        List<Integer> replaced = new ArrayList<>();

        for (int at = 0; at < tilesBefore.size(); at++)
        {
            if (tilesBefore.get(at) != tilesAfter.get(at)) replaced.add(at);
        }

        assertEquals(replaced.size(), 0,
            replaced.size() + " of the page's " + tilesBefore.size() + " tiles were destroyed and"
            + " built again by changing one arrow at " + track + ". That is the whole diagram being"
            + " redrawn, which is what Adam sees as the flicker - a direction restriction changes no"
            + " tile art at all");
    }

    /**
     * CONTROL - and the click did change the arrow, so the test above is not passing because nothing
     * happened.
     */
    @Test
    public void testTheClickStillChangesTheArrow()
    {
        assertNotEquals(after, before,
            "the direction of the run through " + track + " is still " + before + " after the click,"
            + " so nothing was asked of the redraw and the assertion about it says nothing");
    }

    /**
     * CONTROL - a change that really does alter the tile art still rebuilds the grid: the wrong fix is "never rebuild",
     * which would leave a caption drawn on a square it had been moved off, so its door has to stay heavy.
     */
    @Test(dependsOnMethods = {"testClickingATrackTileKeepsTheTilesItDidNotChange", "testTheClickStillChangesTheArrow"})
    public void testMovingACaptionStillRebuildsTheGrid() throws Exception
    {
        final LayoutDiagram page = model.getLayout(PAGE);

        TileKey from = null;
        TileKey to = null;

        for (java.util.Map.Entry<TileKey, TileKey> caption : session.captions().getCaptions().entrySet())
        {
            if (!PAGE.equals(caption.getKey().getPage())) continue;

            TileKey free = freeNeighbor(page, caption.getKey());

            if (free == null) continue;

            from = caption.getKey();
            to = free;

            break;
        }

        if (from == null) throw new AssertionError("no caption on " + PAGE + " with room beside it");

        List<LayoutLabel> was = tilesOf(editor);

        final TileKey moveFrom = from;
        final TileKey moveTo = to;

        final boolean[] moved = new boolean[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
            moved[0] = AutonomyEditorPanel.of(editor).moveCaption(moveFrom, moveTo,
                page.getComponent(moveTo.getX(), moveTo.getY())));

        assertTrue(moved[0], "the caption would not move, so this control tested nothing");

        settleTheTiles();

        List<LayoutLabel> now = tilesOf(editor);

        int kept = 0;

        for (LayoutLabel label : now)
        {
            if (was.contains(label)) kept++;
        }

        assertEquals(kept, 0,
            kept + " of the page's tiles survived a caption being moved. A caption is part of the tile"
            + " art, so its door has to stay the heavy one - otherwise the name is left drawn on the"
            + " square it was moved off");
    }

    // ---------------------------------------------------------------- the fixture

    /**
     * A square carrying one run of track and nothing autonomy ignores - what a left-click cycles.
     */
    private static TileKey plainTrackOn(LayoutDiagram page)
    {
        if (session.getGraph() == null) return null;

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (!PAGE.equals(tile.getPage())) continue;

            org.traincontrol.base.LayoutDiagramComponent here =
                page.getComponent(tile.getX(), tile.getY());

            if (here == null || here.isSwitch() || here.isSignal() || here.isFeedback()) continue;

            if (org.traincontrol.automationui.TilePorts.hasPortal(here.getType())) continue;

            if (session.directions().getRoutes(tile).size() != 1) continue;

            return tile;
        }

        return null;
    }

    /**
     * Every tile the editor is drawing, in the order the container holds them.  The spacers are left out: LayoutGrid
     * puts an empty label along its last row and column, on no square, and a rebuild replaces them like everything
     * else.
     */
    private static List<LayoutLabel> tilesOf(final LayoutEditor window)
    {
        return support.Components.all(window.getContentPane(), LayoutLabel.class, label -> !label.isSpacer());
    }
}
