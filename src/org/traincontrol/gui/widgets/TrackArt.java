package org.traincontrol.gui.widgets;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.Rectangle;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
/** The plain track kinds, which have no state, drawn as today's art (FR-232); coordinates in units are the 60 art's. */
final class TrackArt implements TileArt.Family
{
    private static final Set<String> KINDS = new HashSet<>(Arrays.asList("straight", "curve", "curve_parallel", "cross",
        "overpass", "tunnel", "end", "decouple", "link", "empty", "text"));
    private static final Color PORTAL = new Color(0xeeeeee), LINK = new Color(0x787878);
    @Override
    public boolean draws(String kind)
    {
        return KINDS.contains(kind);
    }
    @Override
    public void draw(TilePen p, String kind, int state)
    {
        switch (kind)
        {
            case "straight": p.rails("WE"); p.dashes("WE"); break;
            case "curve": p.rails("SE"); p.dashes("SE"); break;
            case "curve_parallel": p.rails("SE", "NW"); p.dashes("SE", "NW"); break;
            case "cross": p.rails("WE", "NS"); p.dashes("WE", "NS"); break;
            case "overpass": overpass(p); break;
            case "tunnel": tunnel(p); break;
            case "end": p.endBar(); p.rail("NS", 0, p.top + p.e); break;
            case "decouple": decouple(p); break;
            case "link": link(p); break;
            default: break; // empty and text are blank: the grid writes a text square's words
        }
    }
    /** The lower rail stops short of the upper with a gap each side, and a bracket over each gap. */
    private static void overpass(TilePen p)
    {
        int gap = p.at(2);
        Area below = new Area(new Rectangle(0, 0, p.s, p.top - gap));
        below.add(new Area(new Rectangle(0, p.top + p.h + gap, p.s, p.s)));
        Shape clip = p.g.getClip();
        p.g.clip(below);
        p.rails("NS");
        p.dash(p.at(4), p.s - p.at(4), "NS");
        p.g.setClip(clip);
        p.rails("WE");
        p.dashes("WE");
        p.g.setColor(Color.BLACK);
        boolean thin = p.u(3) < 2; // a crisp 1 px line on a pixel row, as the 30 art
        p.g.setStroke(new BasicStroke(thin ? 1 : (float) p.u(3), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (int side : new int[] {0, 60})
        {
            double sign = side == 0 ? 1 : -1, y = p.u(side + sign * 18.5), dy = thin ? Math.floor(y) + 0.5 - y : 0;
            Path2D.Double bracket = new Path2D.Double();
            bracket.moveTo(p.u(12.25), p.u(side + sign * 13.25) + dy);
            bracket.lineTo(p.u(17.5), y + dy);
            bracket.lineTo(p.u(42.5), y + dy);
            bracket.lineTo(p.u(47.75), p.u(side + sign * 13.25) + dy);
            p.g.draw(bracket);
        }
    }
    /** A portal with a roof and a round mouth, the rail running out of it to the south. */
    private static void tunnel(TilePen p)
    {
        p.g.setColor(Color.BLACK);
        p.g.fillRect(p.at(12), p.at(6), p.s - 2 * p.at(12), p.at(10) - p.at(6));
        p.g.fillRect(p.at(13), p.at(10), p.s - 2 * p.at(13), p.at(36) - p.at(10));
        p.g.setColor(PORTAL);
        p.g.fillRect(p.at(15), p.at(11), p.s - 2 * p.at(15), p.at(34) - p.at(11));
        p.g.setColor(Color.BLACK);
        p.g.fillRect(p.top, p.at(23), p.h, p.at(36) - p.at(23));
        p.g.fill(new Ellipse2D.Double(p.top, p.u(23) - p.h / 2.0, p.h, p.h));
        p.rail("NS", p.at(36), p.s);
        p.dash(p.x0 + p.at(12), p.x1 + 1 + p.at(12), "NS");
    }
    /** A straight with a raised step on its north side, edged like the rail. */
    private static void decouple(TilePen p)
    {
        int step = p.at(4), low = p.top + p.e, high = p.top - step;
        double x = p.u(9.3), foot = x - step - p.e, in = p.e * Math.sqrt(2), slant = in - p.e;
        p.rails("WE");
        p.fill(TilePen.EDGE, foot, low, x, high, p.s - x, high, p.s - foot, low);
        p.fill(Color.BLACK, foot + in, low, x + slant, high + p.e, p.s - x - slant, high + p.e, p.s - foot - in, low);
        p.dashes("WE");
    }
    /** An open box with an arrow running into it from the west: the way to another page. */
    private static void link(TilePen p)
    {
        int left = p.at(6), wall = p.at(2), side = p.s - wall;
        p.g.setColor(LINK);
        p.g.fillRect(left, 0, p.s - left, wall);
        p.g.fillRect(left, side, p.s - left, wall);
        p.g.fillRect(side, 0, wall, p.s);
        p.g.fillRect(left, 0, wall, p.at(18));
        p.g.fillRect(left, p.at(42), wall, p.s - p.at(42));
        p.rail("WE", 0, p.at(16));
        p.arrow(Color.BLACK, p.at(16), p.s / 2.0, p.u(54), p.s / 2.0, p.s / 2.0 - p.at(14));
    }
}
