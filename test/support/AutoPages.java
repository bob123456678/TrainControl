package support;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;

/** The squares the autonomy diagram tests draw their pages with, and the graph they read off them: MM2, no text. */
public final class AutoPages
{
    private AutoPages()
    {
    }

    public static LayoutDiagram page(String name, int sx, int sy)
    {
        return new LayoutDiagram(name, sx, sy, null, null);
    }

    /** A square of this type and orientation with no address. */
    public static void add(LayoutDiagram page, componentType type, int x, int y, int orientation) throws IOException
    {
        add(page, type, x, y, orientation, 0);
    }

    /** A square of this type and orientation whose address and raw address are both this one. */
    public static void add(LayoutDiagram page, componentType type, int x, int y, int orientation, int address)
        throws IOException
    {
        page.addComponent(type, x, y, orientation, 0, address, address, accessoryDecoderType.MM2, null);
    }

    public static void straight(LayoutDiagram page, int x, int y) throws IOException
    {
        add(page, componentType.STRAIGHT, x, y, 0);
    }

    /**
     * A feedback tile lying east-west.  The address is the RAW one, as in the CS2 file; the logical address is
     * deliberately different (CS2File halves it), so a Point built from the wrong one shows up at once.
     */
    public static void feedback(LayoutDiagram page, int x, int y, int rawAddress) throws IOException
    {
        Diagrams.feedback(page, x, y, rawAddress / 2, rawAddress);
    }

    /**
     * A feedback tile lying north-south.  Orientation matters as much here as on the diagram: a horizontal sensor above
     * a vertical switch has no port facing it and does not connect.
     */
    public static void feedbackNS(LayoutDiagram page, int x, int y, int rawAddress) throws IOException
    {
        page.addComponent(componentType.FEEDBACK, x, y, 1, 0, rawAddress / 2, rawAddress,
            accessoryDecoderType.MM2, null);
    }

    /** The track graph of these pages, none of them left out. */
    public static TileGraph graph(LayoutDiagram... pages)
    {
        return new TileGraph(new ArrayList<>(Arrays.asList(pages)), Collections.<String>emptySet());
    }

    public static TileKey key(String page, int x, int y)
    {
        return new TileKey(page, x, y);
    }
}
