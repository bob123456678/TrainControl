package org.traincontrol.gui.widgets;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
/** The feedback sensors as today's art (FR-232): a ring on the track, yellow with red arrows when occupied; 60ths. */
final class SensorArt implements TileArt.Family
{
    private static final Color OCCUPIED = new Color(0xffff00), ARROW = new Color(0xe60000);
    @Override
    public boolean draws(String kind)
    {
        return kind.startsWith("s88"); // s88, s88_curve, s88_double_curve
    }
    @Override
    public void draw(TilePen p, String kind, int state)
    {
        boolean straight = kind.equals("s88"), small = p.s <= 30, big = p.s > 60; // the 30 and 120 sets differ
        if (straight) p.rails("WE");
        else if (kind.equals("s88_curve")) p.rails("SE");
        else p.rails("SE", "NW");
        if (straight) p.dashes("WE");
        else p.chordDash("SE", p.u(big ? 30.2 : 31.45)); // longer than a curve's: its ends show beside the ring
        if (kind.equals("s88_double_curve")) p.dashes("NW");
        double c = p.u(straight ? 30 : 45); // on the straight's middle, or the south-east chord's
        for (int side = -1; side <= 1 && !straight && !small; side += 2) // a dark line across the dash beside the ring
        {
            double d = side * p.u(13.4) / Math.sqrt(2), w = p.hin / Math.sqrt(8) + 1;
            Line2D across = new Line2D.Double(c + d - w, c - d - w, c + d + w, c - d + w);
            float t = (float) (big ? p.u(0.8) : 0.6);
            p.solid(Color.BLACK, new BasicStroke(t, BasicStroke.CAP_BUTT, 0).createStrokedShape(across), false);
        }
        p.disc(Color.BLACK, c, c, small ? (straight ? 6.85 : 6.2) : p.u(straight ? 12.75 : 12.5));
        double in = straight ? 9.04 : state == 0 && !big ? 9.3 : 9.4;
        p.disc(state == 1 ? OCCUPIED : Color.WHITE, c, c, small ? (straight ? 4.8 : 4.7) : p.u(in));
        if (state == 1) arrows(p, kind);
    }
    /** An active sensor's arrows in at its ring: from north and south on the straight, north and west on a curve. */
    static void arrows(TilePen p, String kind)
    {
        if (kind.equals("s88"))
        {
            arrow(p, 'N', 30, 8.5);
            arrow(p, 'S', 30, 8.5);
        }
        else if (kind.startsWith("s88_"))
        {
            double base = p.s <= 30 ? 10.75 : 12.5; // the 30 art's curve arrows are shorter
            arrow(p, 'N', 45, base);
            arrow(p, 'W', 45, base);
        }
    }
    /** An arrow in from edge {@code from} at {@code across}: a shaft on whole pixels (soft on a middle), a head. */
    private static void arrow(TilePen p, char from, double across, double base)
    {
        double c = p.u(across), w = Math.round(p.u(4)), top = Math.round(p.u(2)) * 60.0 / p.s;
        double left = 2 * c % 2 == 1 && w % 2 == 0 ? c - w / 2 : Math.floor(c - w / 2), x0 = left * 60 / p.s;
        double x1 = (left + w) * 60 / p.s, mid = (x0 + x1) / 2;
        Area arrow = new Area(TilePen.polygon(at(p, from, x0, top, x1, top, x1, base + 1, x0, base + 1)));
        double[] head = at(p, from, mid, base, mid, base + 7.3);
        arrow.add(new Area(TilePen.head(head[0], head[1], head[2], head[3], p.u(5.2))));
        p.solid(ARROW, arrow, false);
    }
    /** Points given as (across, in from edge {@code from}) in units, as x, y pixels. */
    private static double[] at(TilePen p, char from, double... units)
    {
        double[] xy = new double[units.length];
        for (int i = 0; i < units.length; i += 2)
        {
            double across = p.u(units[i]), in = p.u(units[i + 1]);
            xy[i] = from == 'W' ? in : across;
            xy[i + 1] = from == 'W' ? across : from == 'S' ? p.s - in : in;
        }
        return xy;
    }
}
