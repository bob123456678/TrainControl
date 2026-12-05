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
        p.solid(aspect, new Rectangle2D.Double(p.u(15), bar, p.u(30), p.hin), false);
        Area head = new Area(new RoundRectangle2D.Double(p.u(12), p.u(2), p.u(36), p.u(18), p.u(18), p.u(18)));
        head.add(new Area(new Rectangle2D.Double(p.u(56), p.u(2), p.u(4), p.u(18))));
        head.add(new Area(new Rectangle2D.Double(p.u(47), p.u(10), p.u(9), p.u(4))));
        p.solid(Color.BLACK, head, false);
        p.disc(aspect, p.u(aspect == RED ? 21 : 39), p.u(11), p.u(7.3));
    }
    /** An S stroke broken in the middle between two open boxes; lit, it is yellow inside a thin black line. */
    private static void route(TilePen p, boolean lit)
    {
        Path2D.Double s = new Path2D.Double();
        s.moveTo(p.u(48.25), p.u(21));
        s.curveTo(p.u(16.1), p.u(21.5), p.u(46.4), p.u(44.1), p.u(11.95), p.u(43.25));
        boolean small = lit && p.s <= 30; // today's lit 30 has a wider S and a narrower, higher gap
        double w = small ? 8.6 : 8, top = small ? 28.2 : 28.7, gap = small ? 3.8 : 5.2;
        p.solid(Color.BLACK, broken(p, s, 0, w, top, gap), false);
        if (lit) p.solid(LIT, broken(p, s, small ? 0.45 : Math.max(p.u(0.575), 0.7), w, top, gap), false);
        for (double[] box : new double[][] {{48, 13.8}, {2, 36.8}})
        {
            Area open = new Area(new Rectangle2D.Double(p.u(box[0]), p.u(box[1]), p.u(10), p.u(13.2)));
            open.subtract(new Area(new Rectangle2D.Double(p.u(box[0] + 3), p.u(box[1] + 3.2), p.u(4), p.u(7))));
            p.solid(Color.BLACK, open, false);
        }
    }
    /** The S {@code w} units wide less {@code in} px each side, ending flat in the boxes' walls, broken by a band. */
    private static Shape broken(TilePen p, Path2D s, double in, double w, double top, double gap)
    {
        Area stroke = new Area(new BasicStroke((float) (p.u(w) - 2 * in), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
            .createStrokedShape(s));
        stroke.subtract(new Area(new Rectangle2D.Double(0, p.u(top) - in, p.s, p.u(gap) + 2 * in)));
        return stroke;
    }
    /** A pit on a black disc with a bridge across it, eight spokes out to the edges and corners. */
    private static void turntable(TilePen p)
    {
        double s = p.s, d = Math.min(p.u(6.2), Math.floor(p.u(6.2)) + 0.6), c = s / 2; // edges lighter than the dash
        p.rails("WE", "NS");
        p.solid(Color.BLACK, TilePen.polygon(0, 0, d, 0, s, s - d, s, s, s - d, s, 0, d), false);
        p.solid(Color.BLACK, TilePen.polygon(s, 0, s, d, d, s, 0, s, 0, s - d, s - d, 0), false);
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
