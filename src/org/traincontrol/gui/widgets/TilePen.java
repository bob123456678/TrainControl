package org.traincontrol.gui.widgets;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Comparator;
/** The parts every square is drawn from (FR-232), sized for s pixels; a road joins two ports of N, E, S and W. */
final class TilePen
{
    /** Where the 30-pixel art's gray differs from the larger sets', the lighter one at every size (D303). */
    static final Color EDGE = new Color(0x666666), DASH = new Color(0x999999);
    /** A switch's unset road, the same at every size. */
    static final Color UNSET = new Color(0xcccccc);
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
    /** Whole roads, rails and dashes, the chords' dashes under the straights as well. */
    void roads(String... roads)
    {
        for (boolean straights : new boolean[] {false, true})
        {
            String[] these = Arrays.stream(roads).filter(road -> straight(road) == straights).toArray(String[]::new);
            rails(these);
            dashes(these);
        }
    }
    /** A switch's unset roads: each a plain band as wide as the rail, no edge lines and no dash. */
    void unset(String... roads)
    {
        for (String road : roads) if (straight(road)) span(road, 0, s, top, h, UNSET);
        g.setColor(UNSET);
        for (String road : roads) if (!straight(road)) g.fill(chord(road));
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
    /** Today's 45-degree band between two ports, as wide as a rail on the edges and a hair wider, as the art. */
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
    /** Dashes from {@code from} to {@code to} on straights, outlined from 46 px, else end caps; chords' are fixed. */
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
            chordDash(road, s * 0.42);
        }
    }
    /** A chord's dash, {@code len} pixels long on its middle, as wide as a straight's, with no outline. */
    void chordDash(String road, double len)
    {
        Point2D a = port(road.charAt(0)), b = port(road.charAt(1));
        double w = hin / Math.sqrt(2), d = a.distance(b);
        double dx = (b.getX() - a.getX()) / d * len / 2, dy = (b.getY() - a.getY()) / d * len / 2;
        double wx = -dy / len * w, wy = dx / len * w;
        double cx = (a.getX() + b.getX()) / 2, cy = (a.getY() + b.getY()) / 2;
        g.setColor(DASH);
        g.fill(polygon(new Point2D.Double(cx - dx - wx, cy - dy - wy),
            new Point2D.Double(cx + dx - wx, cy + dy - wy), new Point2D.Double(cx + dx + wx, cy + dy + wy),
            new Point2D.Double(cx - dx + wx, cy - dy + wy)));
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
        g.setColor(color);
        g.fill(head(baseX, baseY, tipX, tipY, half));
    }
    static Shape head(double baseX, double baseY, double tipX, double tipY, double half)
    {
        double d = Math.hypot(tipX - baseX, tipY - baseY);
        double nx = (baseY - tipY) / d * half, ny = (tipX - baseX) / d * half;
        return polygon(baseX + nx, baseY + ny, tipX, tipY, baseX - nx, baseY - ny);
    }
    /** A filled polygon, its corners in pixels, x then y. */
    void fill(Color color, double... xy)
    {
        g.setColor(color);
        g.fill(polygon(xy));
    }
    static Shape polygon(double... xy)
    {
        Point2D[] corners = new Point2D[xy.length / 2];
        for (int i = 0; i < corners.length; i++) corners[i] = new Point2D.Double(xy[2 * i], xy[2 * i + 1]);
        return polygon(corners);
    }
    /** A filled circle, its center and radius in pixels; black or white from 46 px with {@link #solid}'s levels. */
    void disc(Color color, double cx, double cy, double r)
    {
        boolean gray = color.equals(Color.BLACK) || color.equals(Color.WHITE);
        solid(color, new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r), gray && s >= 46);
    }
    /**
     * Fills a shape in pixels, each pixel as much as its 16 x 16 grid of points inside, the same on every Java; with
     * {@code levels} it snaps to 0, 0.4, 0.6 or 1: a black or white edge on white or black takes the dash grays.
     */
    void solid(Color color, Shape shape, boolean levels)
    {
        Rectangle r = shape.getBounds().intersection(new Rectangle(s, s));
        if (r.isEmpty()) return;
        BufferedImage grid = new BufferedImage(16 * r.width, 16 * r.height, BufferedImage.TYPE_BYTE_BINARY);
        Graphics2D m = grid.createGraphics();
        m.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        m.scale(16, 16);
        m.translate(-r.x, -r.y);
        m.fill(shape);
        m.dispose();
        for (int y = 0; y < r.height; y++)
        {
            for (int x = 0; x < r.width; x++)
            {
                double a = 0;
                for (int i = 0; i < 256; i++) a += grid.getRaster().getSample(16 * x + i % 16, 16 * y + i / 16, 0);
                a /= 256;
                if (levels) a = a < 0.2 ? 0 : a < 0.5 ? 0.4 : a < 0.8 ? 0.6 : 1;
                if (a == 0) continue;
                g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), (int) Math.round(255 * a)));
                g.fillRect(r.x + x, r.y + y, 1, 1);
            }
        }
    }
}
