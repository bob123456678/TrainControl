package org.traincontrol.gui.widgets;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.util.Arrays;
import java.util.Comparator;

/**
 * What every diagram square is drawn from (FR-232), measured from today's 60-pixel art and sized for one square of
 * {@code s} device pixels: rails, chords, center dashes, the end bar and arrowheads.  Ports are the midpoints of the
 * square's edges, N, E, S and W; a road joins two, as "WE" or "SE".  Units are sixtieths of the square.
 */
final class TilePen
{
    /** Where the 30-pixel art's gray differs from the larger sets', the lighter one at every size (D303). */
    static final Color EDGE = new Color(0x666666), DASH = new Color(0x999999);

    final Graphics2D g;

    /** The square, the rail's width and top, its edge lines, and the dash's height, first and last pixel. */
    final int s, h, top, e, hin, x0, x1;

    TilePen(Graphics2D g, int s)
    {
        this.g = g;
        this.s = s;
        int width = (int) Math.round(s * 8 / 30.0);
        h = (s - width) % 2 == 0 ? width : width + 1;
        top = (s - h) / 2;
        e = Math.max(1, s / 60);
        hin = h / 2;
        x0 = s / 4;
        x1 = s - s / 4 - 1;
    }

    /** {@code units} sixtieths of the square, in pixels. */
    double u(double units)
    {
        return units * s / 60;
    }

    /** {@code units} sixtieths of the square, to the nearest whole pixel. */
    int at(double units)
    {
        return (int) Math.round(u(units));
    }

    private static boolean straight(String road)
    {
        return road.equals("WE") || road.equals("NS");
    }

    /** Whole rails, chords under straights; a crossing rail covers the other's edge lines. */
    void rails(String... roads)
    {
        g.setColor(Color.BLACK);
        for (String road : roads) if (!straight(road)) g.fill(chord(road));
        for (String road : roads) if (straight(road)) span(road, 0, s, top, h, EDGE);
        for (String road : roads) if (straight(road)) span(road, 0, s, top + e, h - 2 * e, Color.BLACK);
    }

    /** A straight rail from {@code from} to {@code to} along it. */
    void rail(String road, int from, int to)
    {
        span(road, from, to, top, h, EDGE);
        span(road, from, to, top + e, h - 2 * e, Color.BLACK);
    }

    /** Fills {@code across} to {@code across + width} of a straight road, from {@code from} to {@code to} along it. */
    private void span(String road, int from, int to, int across, int width, Color color)
    {
        g.setColor(color);
        if (road.equals("WE")) g.fillRect(from, across, to - from, width);
        else g.fillRect(across, from, width, to - from);
    }

    private Point2D port(char p)
    {
        double c = s / 2.0;
        return p == 'N' ? new Point2D.Double(c, 0) : p == 'S' ? new Point2D.Double(c, s)
            : p == 'E' ? new Point2D.Double(s, c) : new Point2D.Double(0, c);
    }

    /** The two ends of a chord's cut through port {@code p}, {@code more} wider each side than the rail. */
    private Point2D[] cut(char p, double more)
    {
        double at = p == 'N' || p == 'W' ? 0 : s, a = top - more, b = top + h + more;
        return p == 'N' || p == 'S' ? new Point2D[] {new Point2D.Double(a, at), new Point2D.Double(b, at)}
            : new Point2D[] {new Point2D.Double(at, a), new Point2D.Double(at, b)};
    }

    /**
     * A chord between two ports: today's 45-degree band, cut as wide as a straight on each edge so the two meet, and a
     * seventh of a pixel wider each side so its antialiased edges come out as dark as the art's.
     */
    private Shape chord(String road)
    {
        Point2D[] corners = Arrays.copyOf(cut(road.charAt(0), 0.14), 4);
        System.arraycopy(cut(road.charAt(1), 0.14), 0, corners, 2, 2);
        double cx = Arrays.stream(corners).mapToDouble(Point2D::getX).average().getAsDouble();
        double cy = Arrays.stream(corners).mapToDouble(Point2D::getY).average().getAsDouble();
        Arrays.sort(corners, Comparator.comparingDouble(c -> Math.atan2(c.getY() - cy, c.getX() - cx)));
        return polygon(corners);
    }

    private static Shape polygon(Point2D... corners)
    {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(corners[0].getX(), corners[0].getY());
        for (int i = 1; i < corners.length; i++) path.lineTo(corners[i].getX(), corners[i].getY());
        path.closePath();
        return path;
    }

    /** Center dashes, half the rail high and half the square long. */
    void dashes(String... roads)
    {
        dash(x0, x1 + 1, roads);
    }

    /**
     * Center dashes from {@code from} to {@code to} along the straight roads, outlined where 4 pixels stay inside, below
     * that with end caps only, as the 30-pixel art; a chord's is 0.42 of the square long, its edges antialiased only.
     */
    void dash(int from, int to, String... roads)
    {
        int y = (s - hin) / 2;
        boolean outlined = hin - 2 * e >= 4;

        for (String road : roads) if (straight(road)) span(road, from, to, y, hin, EDGE);

        for (String road : roads)
        {
            if (straight(road))
            {
                span(road, from + e, to - e, outlined ? y + e : y, outlined ? hin - 2 * e : hin, DASH);
                continue;
            }

            Point2D a = port(road.charAt(0)), b = port(road.charAt(1));
            double len = s * 0.42, w = hin / Math.sqrt(2), d = a.distance(b);
            double dx = (b.getX() - a.getX()) / d * len / 2, dy = (b.getY() - a.getY()) / d * len / 2;
            double wx = -dy / len * w, wy = dx / len * w, cx = (a.getX() + b.getX()) / 2, cy = (a.getY() + b.getY()) / 2;
            g.setColor(DASH);
            g.fill(polygon(new Point2D.Double(cx - dx - wx, cy - dy - wy), new Point2D.Double(cx + dx - wx, cy + dy - wy),
                new Point2D.Double(cx + dx + wx, cy + dy + wy), new Point2D.Double(cx - dx + wx, cy - dy + wy)));
        }
    }

    /** The bar across a rail's end: the dash's length, the rail's width, edged like a rail. */
    void endBar()
    {
        g.setColor(EDGE);
        g.fillRect(x0, top, x1 + 1 - x0, h);
        g.setColor(Color.BLACK);
        g.fillRect(x0 + e, top + e, x1 + 1 - x0 - 2 * e, h - 2 * e);
    }

    /** A filled arrowhead in pixels: the middle of its base, its tip, and half its base's width. */
    void arrow(Color color, double baseX, double baseY, double tipX, double tipY, double half)
    {
        double d = Math.hypot(tipX - baseX, tipY - baseY), nx = (baseY - tipY) / d * half, ny = (tipX - baseX) / d * half;
        g.setColor(color);
        g.fill(polygon(new Point2D.Double(baseX + nx, baseY + ny), new Point2D.Double(tipX, tipY),
            new Point2D.Double(baseX - nx, baseY - ny)));
    }

    /** A filled polygon, its corners in pixels, x then y. */
    void fill(Color color, double... xy)
    {
        Point2D[] corners = new Point2D[xy.length / 2];
        for (int i = 0; i < corners.length; i++) corners[i] = new Point2D.Double(xy[2 * i], xy[2 * i + 1]);
        g.setColor(color);
        g.fill(polygon(corners));
    }
}
