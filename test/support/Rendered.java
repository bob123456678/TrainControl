package support;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.DiagramTileRegistry;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;

/**
 * A page of the track diagram, held open, so a test can look at what is actually drawn (OB-180).  Held open is the
 * whole design: `DiagramExport.render` constructs a FRESH grid every call, and a fresh label always computes its wash
 * correctly, while the defect only exists for a label already on screen and never told to redraw.  `snapshot()` paints
 * the same grid again.  Not an editor: the grid is built with a null master, so the viewer's rules apply.  Needs a
 * display: callers skip when `GraphicsEnvironment.isHeadless()`.
 *
 * @author Adam
 */
public final class Rendered
{
    /** The tile size to draw at - the native one, so nothing is scaled and no pixel is invented. */
    public static final int TILE = 30;

    private final JPanel host;

    private final LayoutGrid grid;

    private final TrainControlUI ui;

    private Rendered(JPanel host, LayoutGrid grid, TrainControlUI ui)
    {
        this.host = host;
        this.grid = grid;
        this.ui = ui;
    }

    /**
     * Builds one page's grid and keeps it.
     *
     * @param ui the window, which the tiles ask about covered track and about images
     */
    public static Rendered open(final LayoutDiagram page, final TrainControlUI ui) throws Exception
    {
        final JPanel host = new JPanel();

        Components.run(() -> host.setBackground(Color.WHITE));

        return new Rendered(host, grid(page, TILE, host, null, ui), ui);
    }

    /**
     * Builds one page's grid into a panel at its own natural size, as a page's own window does.
     *
     * @param master the editor it is drawn in, or null for a viewer's grid
     */
    public static LayoutGrid grid(LayoutDiagram page, int size, JPanel panel, Container master, TrainControlUI ui)
    {
        return Components.onTheEventThread(() -> new LayoutGrid(page, size, panel, master, true, ui));
    }

    /**
     * The panel the grid was built into, for a test that looks at what the grid put there.
     */
    public JPanel host()
    {
        return host;
    }

    /**
     * Paints the grid as it stands now.  The tiles decode their images on a worker, so this waits for them to settle
     * first, or the first snapshot is a picture of a grid that has not finished arriving.
     */
    public BufferedImage snapshot() throws Exception
    {
        settle();

        return Components.onTheEventThread(() ->
        {
            Dimension preferred = host.getPreferredSize();

            int width = Math.max(preferred.width, grid.maxWidth);
            int height = Math.max(preferred.height, grid.maxHeight);

            if (width < 1) width = 1;
            if (height < 1) height = 1;

            host.setSize(width, height);

            layoutEverything(host);

            return onWhite(host, width, height);
        });
    }

    /**
     * `c` painted on white into a new image: `paint`, not `printAll` or `paintAll`, which begin with an isShowing()
     * check and do nothing for a component that is not on screen.  Call it on the event thread.
     */
    public static BufferedImage onWhite(Component c, int width, int height)
    {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        try
        {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            c.paint(g);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /**
     * Waits for the tile images to finish decoding, and for the event queue to catch up.
     */
    public void settle() throws Exception
    {
        if (ui != null) tilesSettled(ui);

        // One more turn, so label updates posted by the last decode have been applied.
        Components.drain(1);
    }

    /** Waits until no tile image is being decoded, once everything posted before is done; whether so in 30 seconds. */
    public static boolean tilesSettled(TrainControlUI ui) throws Exception
    {
        return tilesSettled(ui, 30000);
    }

    /** The same, with a patience of its own. */
    public static boolean tilesSettled(TrainControlUI ui, long millis) throws Exception
    {
        final CountDownLatch settled = new CountDownLatch(1);

        SwingUtilities.invokeLater(() -> ui.whenTilesSettled(settled::countDown));

        return settled.await(millis, TimeUnit.MILLISECONDS);
    }

    /** The page the main window's Layout tab shows now, as the container its squares are in; null when it shows none. */
    public static Container shownPage(TrainControlUI ui)
    {
        final JPanel around = MainWindow.part(ui, "InnerLayoutPanel");

        return Components.onTheEventThread(() ->
            around.getComponentCount() == 0 ? null : (Container) around.getComponent(0));
    }

    /** The pages the main window keeps drawn, as they are now, by "<page> <size>". */
    public static Map<String, JPanel> cachedPages(TrainControlUI ui)
    {
        return Components.onTheEventThread(() -> new HashMap<>(MainWindow.<Map<String, JPanel>>part(ui, "layoutCache")));
    }

    /** Whether the diagram has been told something moved on the railway and has not looked yet. */
    public static boolean owesALook(TrainControlUI ui)
    {
        Object driver = ui.getDiagramMonitorDriver();
        Object monitor = field(driver.getClass(), driver, "monitor");

        return Rendered.<AtomicBoolean>field(monitor.getClass(), monitor, "dirty").get();
    }

    /** Every tile the window's registry knows, in whichever window it is drawn. */
    public static List<LayoutLabel> registered(TrainControlUI ui)
    {
        return Components.onTheEventThread(() ->
        {
            List<LayoutLabel> out = new ArrayList<>();

            Rendered.<Map<TileKey, Collection<LayoutLabel>>>field(DiagramTileRegistry.class, ui.getDiagramTileRegistry(),
                "tiles").values().forEach(out::addAll);

            return out;
        });
    }

    /** What the setup last had the window mark on each square. */
    public static Map<TileKey, TileAnnotation> marks(TrainControlUI ui)
    {
        return new HashMap<>(Rendered.<Map<TileKey, TileAnnotation>>field(DiagramTileRegistry.class,
            ui.getDiagramTileRegistry(), "lastAnnotated"));
    }

    /** What the setup has this tile mark, or null. */
    public static TileAnnotation annotation(LayoutLabel tile)
    {
        return field(LayoutLabel.class, tile, "autonomyAnnotation");
    }

    /** What the running railway has this tile show, or null. */
    public static TileOverlay overlay(LayoutLabel tile)
    {
        return field(LayoutLabel.class, tile, "autonomyOverlay");
    }

    @SuppressWarnings("unchecked")
    private static <T> T field(Class<?> owner, Object target, String name)
    {
        try
        {
            return (T) Reflect.get(owner, target, name);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError("precondition: " + owner.getSimpleName() + " has no " + name + ": " + missing, missing);
        }
    }

    /**
     * The square at a grid position, as its own image: asking about one tile rather than the page makes a rendered
     * assertion readable ("the square behind the train got darker" rather than "4% of the page changed").
     *
     * @return the tile, or null when it falls outside the image
     */
    public static BufferedImage tile(BufferedImage page, int x, int y)
    {
        if (page == null) return null;

        int left = x * TILE;
        int top = y * TILE;

        if (left < 0 || top < 0 || left + TILE > page.getWidth() || top + TILE > page.getHeight())
        {
            return null;
        }

        return page.getSubimage(left, top, TILE, TILE);
    }

    /**
     * How dark a tile is, averaged over its pixels.  The covered wash is a translucent gray, so a covered square is
     * uniformly DARKER than the same square uncovered; mean brightness says that in one number and does not depend on
     * which pixels the track happens to occupy.
     *
     * @return 0 (black) to 255 (white), or -1 for a null image
     */
    public static double brightness(BufferedImage tile)
    {
        if (tile == null) return -1;

        double total = 0;

        for (int x = 0; x < tile.getWidth(); x++)
        {
            for (int y = 0; y < tile.getHeight(); y++)
            {
                int rgb = tile.getRGB(x, y);

                total += ((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF);
            }
        }

        return total / (tile.getWidth() * tile.getHeight() * 3.0);
    }

    /**
     * Whether two images are pixel-for-pixel the same: false when either is null or they differ.
     */
    public static boolean same(BufferedImage a, BufferedImage b)
    {
        if (a == null || b == null) return false;

        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;

        for (int x = 0; x < a.getWidth(); x++)
        {
            for (int y = 0; y < a.getHeight(); y++)
            {
                if (a.getRGB(x, y) != b.getRGB(x, y)) return false;
            }
        }

        return true;
    }

    /**
     * Writes an image out, for looking at when an assertion fails.
     */
    public static void save(BufferedImage image, File to)
    {
        try
        {
            if (image == null || to == null) return;

            if (to.getParentFile() != null) to.getParentFile().mkdirs();

            ImageIO.write(image, "png", to);
        }
        catch (IOException cannotSave)
        {
            // The assertion is the point; the picture is a courtesy.
        }
    }

    /**
     * Whether this tile is drawing the mark that says a train is lying across it (MT-309), asked by painting the tile.
     * By hue rather than against `DiagramColours.TRAIN_SEE_THROUGH`, which would agree with any value it was changed to.
     */
    public static boolean showsTheTrainMark(final Component tile) throws Exception
    {
        if (tile == null) return false;

        int width = tile.getWidth() > 0 ? tile.getWidth() : TILE;
        int height = tile.getHeight() > 0 ? tile.getHeight() : TILE;

        return hasTheTrainMark(Pixels.on(Color.WHITE, tile, width, height));
    }

    /**
     * Whether a pixel is the train's orange - by its HUE, an orange between 12 and 40 degrees, as saturated as a third
     * and as bright as 110 of 255.  The line is see-through (Adam: "can we change to the see through tail line"): over
     * black track it is a dark orange, rgb(140,56,0), and over white a pale one, rgb(255,171,115), which fixed
     * thresholds counted neither.  Red (0 degrees), the destination's yellow (47) and the grays fall outside it.  One
     * rule for every test that asks, so they cannot come to disagree about what orange is.
     */
    public static boolean isTrainOrange(int rgb)
    {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        int max = Math.max(r, Math.max(g, b));
        int min = Math.min(r, Math.min(g, b));

        if (max != r || max < 110 || max - min < max / 3.0) return false;

        double hue = 60.0 * (g - b) / (max - min);

        return hue >= 12 && hue <= 40;
    }

    /**
     * The same question asked of a picture that has already been taken (MT-309), so a test working from a whole-page
     * snapshot asks the same thing as one painting a single label.
     */
    public static boolean hasTheTrainMark(BufferedImage image)
    {
        if (image == null) return false;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                if (isTrainOrange(image.getRGB(x, y))) return true;
            }
        }

        return false;
    }

    /** Gives a tile built without a window the square of a diagram it draws; its picture is not decoded. */
    public static void setSquare(LayoutLabel tile, LayoutDiagramComponent square)
    {
        try
        {
            Reflect.set(LayoutLabel.class, tile, "component", square);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError("a tile keeps no component: " + missing, missing);
        }
    }

    /** How wide the program draws a train's icon on a tile this size. */
    public static int trainIconOn(int size)
    {
        return Reflect.call(TileOverlay.class, null, "iconSide", size, size);
    }

    /** How wide the program draws a train's dot on a tile this size. */
    public static int trainDotOn(int size)
    {
        return Reflect.call(TileOverlay.class, null, "dotDiameter", size, size);
    }

    private static void layoutEverything(Container container)
    {
        container.doLayout();

        for (Component child : container.getComponents())
        {
            if (child instanceof Container) layoutEverything((Container) child);
        }
    }
}
