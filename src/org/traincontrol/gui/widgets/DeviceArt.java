package org.traincontrol.gui.widgets;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
/** The signal, the route button and the turntable as today's art (FR-232); units are the 60 art's. */
final class DeviceArt implements TileArt.Family
{
    private static final Color GREEN = new Color(0x00ff00), RED = new Color(0xff0000), LIT = new Color(0xffff00),
        PIT = new Color(0xe6e6e6);
    @Override
    public boolean draws(String kind)
    {
        return kind.equals("signal") || kind.equals("route") || kind.equals("turntable");
    }
    @Override
    public void draw(TilePen p, String kind, int state)
    {
        if (kind.equals("signal")) signal(p, state == 1 ? RED : GREEN);
        else if (kind.equals("route")) route(p, state == 1);
        else turntable(p);
    }
    /** A head on a post beside the track, lit at its right end (green) or left (red), over a bar of that color. */
    private static void signal(TilePen p, Color aspect)
    {
        int bar = (p.s - p.hin) / 2;
        p.rails("WE");
        p.g.setColor(aspect);
        p.g.fill(new Rectangle2D.Double(p.u(15), bar, p.u(30), p.hin));
        p.g.setColor(Color.BLACK);
        p.g.fill(new RoundRectangle2D.Double(p.u(12), p.u(2), p.u(36), p.u(18), p.u(18), p.u(18)));
        p.g.fill(new Rectangle2D.Double(p.u(56), p.u(2), p.u(4), p.u(18)));
        p.g.fill(new Rectangle2D.Double(p.u(47), p.u(10), p.u(9), p.u(4)));
        p.disc(aspect, p.u(aspect == RED ? 21 : 39), p.u(11), p.u(7.3));
    }
    /** An S stroke broken in the middle between two open boxes; lit, it is yellow inside a thin black line. */
    private static void route(TilePen p, boolean lit)
    {
        Path2D.Double s = new Path2D.Double();
        s.moveTo(p.u(48.25), p.u(21));
        s.curveTo(p.u(16.1), p.u(21.5), p.u(46.4), p.u(44.1), p.u(11.95), p.u(43.25));
        p.g.setColor(Color.BLACK);
        p.g.fill(broken(p, s, 0));
        if (lit)
        {
            p.g.setColor(LIT);
            p.g.fill(broken(p, s, Math.max(p.u(0.55), 0.7)));
        }
        p.g.setColor(Color.BLACK);
        for (double[] box : new double[][] {{48, 13.8}, {2, 36.8}})
        {
            Area open = new Area(new Rectangle2D.Double(p.u(box[0]), p.u(box[1]), p.u(10), p.u(13.2)));
            open.subtract(new Area(new Rectangle2D.Double(p.u(box[0] + 3), p.u(box[1] + 3.2), p.u(4), p.u(7))));
            p.g.fill(open);
        }
    }
    /** The S stroke {@code in} pixels thinner each side, broken by a band across its middle. */
    private static Shape broken(TilePen p, Path2D s, double in)
    {
        Area stroke = new Area(new BasicStroke((float) (p.u(8) - 2 * in)).createStrokedShape(s));
        stroke.subtract(new Area(new Rectangle2D.Double(0, p.u(28.7) - in, p.s, p.u(5.2) + 2 * in)));
        return stroke;
    }
    /** A pit on a black disc with a bridge across it, eight spokes out to the edges and corners. */
    private static void turntable(TilePen p)
    {
        double s = p.s, d = p.u(6.2), c = s / 2;
        p.rails("WE", "NS");
        p.fill(Color.BLACK, 0, 0, d, 0, s, s - d, s, s, s - d, s, 0, d);
        p.fill(Color.BLACK, s, 0, s, d, d, s, 0, s, 0, s - d, s - d, 0);
        p.disc(Color.BLACK, c, c, p.u(18.5));
        Shape clip = p.g.getClip();
        Area pit = new Area(new Rectangle2D.Double(0, 0, s, s));
        pit.subtract(new Area(new Rectangle2D.Double(0, p.top, s, p.h)));
        p.g.clip(pit);
        p.disc(PIT, c, c, p.u(18.5) - Math.max(p.u(2.6), 1.9)); // the ring at least 1.9 px wide, as the 30 art's
        p.g.setClip(clip);
        p.dash(p.at(18), p.at(42), "WE");
    }
}
