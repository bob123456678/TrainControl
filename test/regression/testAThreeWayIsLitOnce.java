package regression;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import javax.swing.ImageIcon;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.ImageUtil;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.Pixels;
import support.Questions;
import support.Reflect;
import support.Rendered;
import support.RouteEditing;
import support.Scenario;
import support.Teardown;
import support.TestStation;

/**
 * Highlight on Diagram lights a three-way once, as commanded, where a route commands one of its decoders and checks the
 * other (OB-286): a square both commanded and checked is drawn as commanded, the stronger statement.
 *
 * MUTATION: have `DiagramHighlights.highlightAccessories` light the checked accessories without leaving out the
 * squares already commanded, and this fails.
 *
 * @author Adam
 */
public class testAThreeWayIsLitOnce
{
    private static final String ROUTE = "OB-286 route";

    /**
     * The three-way ends the highlight in the commanded color.
     */
    @Test
    public void testAThreeWayCommandedAndCheckedIsLitAsCommanded() throws Exception
    {
        Display.needed("the highlight is a drawing, and drawing needs a display");

        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;
        TrainControlUI window = null;
        RouteEditorWindow editor = null;

        try
        {
            sandbox = LayoutSandbox.open(Scenario.folderFor("live-snapshot"));

            // showUI, because the registry of labels is filled by the grid the window mounts.
            model = TestStation.simulatedWithWindowInDebug();
            model.setNetworkCommState(false);
            window = (TrainControlUI) model.getGUI();

            final TrainControlUI ui = window;

            assertNotNull(ui, "precondition: there is no window");

            Components.drain(6);

            // A THREE-WAY ON 1 - MAIN, and the label it is drawn as.
            String page = "1 - Main";
            LayoutDiagramComponent threeWay = aThreeWayOn(model.getLayout(page).getAll());

            assertNotNull(threeWay, "precondition: the frozen railway's 1 - Main has no three-way");

            final TileKey square = new TileKey(page, threeWay.getX(), threeWay.getY());

            List<LayoutLabel> labels = new ArrayList<>(ui.getDiagramTileRegistry().labelsFor(square));

            assertFalse(labels.isEmpty(), "precondition: no label is registered for the three-way at " + square);

            final LayoutLabel label = labels.get(0);

            Components.run(label::endFlash);

            Components.drain(3);

            final ImageIcon plain = (ImageIcon) label.getIcon();

            final int first = threeWay.getLogicalAddress();
            final Accessory.accessoryDecoderType protocol = threeWay.getProtocol() == null
                ? Accessory.accessoryDecoderType.MM2 : threeWay.getProtocol();

            assertTrue(threeWay.answersToAccessoryAddress(first + 1, protocol), "precondition: the three-way does not"
                + " answer to its second decoder");

            // THE ROUTE: commands the first decoder, and checks the second.
            List<RouteCommand> commands = new ArrayList<>();

            commands.add(RouteCommand.RouteCommandAccessory(first, protocol, true));

            model.newRoute(ROUTE, commands, 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

            final MarklinRoute route = model.getRoute(ROUTE);
            final RouteEditorWindow open = editor = Components.onTheEventThread(() ->
                new RouteEditorWindow(ui, ROUTE, route));

            RouteEditing.setConditionRows(open, Arrays.asList(ConditionOutline.Row.condition(0,
                RouteCommand.RouteCommandAccessory(first + 1, protocol, true))));

            SwingUtilities.invokeLater(() -> Reflect.call(RouteEditorWindow.class, open, "highlightOnDiagram"));

            Components.drain(3);

            assertTrue(label.isFlashOutstanding(), "precondition: the three-way was not lit at all");

            BufferedImage now = Pixels.of(label.getIcon());

            assertTrue(Rendered.same(now, highlighted(plain, ImageUtil.HIGHLIGHT)),
                "a three-way whose first decoder the route commands and whose second it checks was not left in the"
                + " commanded colour"
                + (Rendered.same(now, highlighted(plain, ImageUtil.HIGHLIGHT_CONDITION))
                    ? " - it was washed as checked over the top (OB-286)" : ""));
        }
        finally
        {
            try
            {
                Questions.closeAll();

                if (model != null) model.deleteRoute(ROUTE);
            }
            finally
            {
                Teardown.close(sandbox, model, editor, window);
            }
        }
    }

    private static LayoutDiagramComponent aThreeWayOn(Collection<LayoutDiagramComponent> page)
    {
        for (LayoutDiagramComponent tile : page)
        {
            if (tile != null && tile.getType() == LayoutDiagramComponent.componentType.SWITCH_THREE
                && tile.getLogicalAddress() > 0) return tile;
        }

        return null;
    }

    /** What a tile with this picture draws once lit in this color. */
    private static BufferedImage highlighted(ImageIcon plain, Color color)
    {
        return Pixels.of(ImageUtil.addHighlightOverlay(plain, color));
    }
}
