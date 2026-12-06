package org.traincontrol.gui.widgets;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import org.traincontrol.base.LayoutDiagramComponent;
/**
 * A diagram square's picture drawn in code at any size and screen scale, looking as today's art (FR-232).  Kinds are
 * the icon files' names (LayoutDiagramComponent.getTypeName); each family of kinds is a class of its own, sharing
 * TilePen, and a kind no family draws yet is today's bitmap.
 */
public final class TileArt
{
    /** A family of kinds, drawn unturned on a pen sized for the square. */
    interface Family
    {
        boolean draws(String kind);
        void draw(TilePen pen, String kind, int state);
    }
    private static final Family[] FAMILIES = {new TrackArt(), new SwitchArt(), new SensorArt(), new DeviceArt(),
        new LampArt()};
    private static final String[] STATES = {"", "_active", "_active2"};
    private TileArt()
    {
    }
    private static Family family(String kind)
    {
        for (Family family : FAMILIES) if (family.draws(kind)) return family;
        return null;
    }
    /** Whether code draws {@code kind}; the rest are still today's bitmaps. */
    public static boolean drawn(String kind)
    {
        return family(kind) != null;
    }
    /**
     * Draws {@code kind} in {@code state} (0, active 1, a three-way's second 2), turned as a square of that
     * {@code orientation}, as the square at (x, y) of edge {@code size} in g's units, at g's device pixels; g's
     * transform is a scale and a move.
     *
     * @return false when nothing could be drawn: no family draws the kind and it has no picture
     */
    public static boolean paint(Graphics2D g, String kind, int state, int orientation, double x, double y, double size)
    {
        AffineTransform t = g.getTransform();
        int px = (int) Math.round(size * t.getScaleX());
        Graphics2D d = (Graphics2D) g.create();
        try
        {
            d.setTransform(AffineTransform.getTranslateInstance(Math.round(t.getTranslateX() + x * t.getScaleX()),
                Math.round(t.getTranslateY() + y * t.getScaleY())));
            Family family = family(kind);
            if (family == null)
            {
                d.drawImage(LayoutDiagramComponent.getImage(kind + STATES[state] + ".png", px, orientation), 0, 0, null);
                return true;
            }
            BufferedImage art = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D a = art.createGraphics();
            a.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            a.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            family.draw(new TilePen(a, px), kind, state);
            a.dispose();
            d.drawImage(turned(art, orientation), 0, 0, null);
            return true;
        }
        catch (IOException e)
        {
            return false;
        }
        finally
        {
            d.dispose();
        }
    }
    /** The square turned as the bitmaps are, (4 - orientation) quarter turns clockwise, pixel for pixel. */
    private static BufferedImage turned(BufferedImage art, int orientation)
    {
        int px = art.getWidth(), turns = (4 - orientation % 4) % 4;
        if (turns == 0) return art;
        BufferedImage out = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < px; y++)
        {
            for (int x = 0; x < px; x++)
            {
                int rgb = art.getRGB(x, y);
                if (turns == 1) out.setRGB(px - 1 - y, x, rgb);
                else if (turns == 2) out.setRGB(px - 1 - x, px - 1 - y, rgb);
                else out.setRGB(y, px - 1 - x, rgb);
            }
        }
        return out;
    }
    /** The picture alone, {@code px} pixels square on a clear background. */
    public static BufferedImage image(String kind, int state, int orientation, int px)
    {
        BufferedImage image = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        paint(g, kind, state, orientation, 0, 0, px);
        g.dispose();
        return image;
    }
    /** An active sensor's red arrows alone, turned as its square, for LayoutLabel to draw unfaded. */
    public static BufferedImage arrows(String kind, int orientation, int px)
    {
        BufferedImage art = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        Graphics2D a = art.createGraphics();
        a.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        SensorArt.arrows(new TilePen(a, px), kind);
        a.dispose();
        return turned(art, orientation);
    }
}
