package fr232;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * FR-232 check-in: throwaway Java2D drawings of track squares (today's bitmaps beside simplified designs drawn in code).
 * Never merged.  Run: java fr232.TileProposals <icons dir> <layouts dir> <out dir> [overview | lamps | lampposts | european | photo | rays | signoff]
 */
public class TileProposals
{
    static File ICONS, LAYOUTS, OUT;
    static final int[] SIZES = {30, 46, 60, 120};
    static final Color EDGE30 = new Color(0x33, 0x33, 0x33), EDGE = new Color(0x66, 0x66, 0x66), BAR = new Color(0x99, 0x99, 0x99),
        UNSET = new Color(0xcc, 0xcc, 0xcc), THIN = new Color(0xa8, 0xa8, 0xa8), YELLOW = new Color(0xff, 0xff, 0x00),
        GREEN = new Color(0x00, 0xff, 0x00), RED = new Color(0xff, 0x00, 0x00), PIT = new Color(0xe6, 0xe6, 0xe6),
        LABEL = new Color(0x1a, 0x3d, 0x8f);

    public static void main(String[] a) throws Exception
    {
        ICONS = new File(a[0]); LAYOUTS = new File(a[1]); OUT = new File(a[2]); OUT.mkdirs();
        if (a.length > 3 && a[3].equals("overview")) { overview(); return; }
        if (a.length > 3 && a[3].equals("lamps")) { lamps(); return; }
        if (a.length > 3 && a[3].equals("lampposts")) { lampPosts(); return; }
        if (a.length > 3 && a[3].equals("european")) { europeanLamps(); return; }
        if (a.length > 3 && a[3].equals("photo")) { photoLamps(); return; }
        if (a.length > 3 && a[3].equals("rays")) { photoRays(); return; }
        if (a.length > 3 && a[3].equals("signoff")) { signOff(); return; }
        sameLook();
        proposals();
    }

    // ---------------------------------------------------------------- today's bitmaps, as LayoutDiagramComponent draws them

    static final Map<String, BufferedImage> SRC = new HashMap<>();

    static BufferedImage today(String name, int size, int orient) throws IOException
    {
        int set = size <= 30 ? 30 : size <= 60 ? 60 : 120;
        String key = set + "/" + name;
        BufferedImage src = SRC.get(key);
        if (src == null)
        {
            src = ImageIO.read(new File(ICONS, "icons" + set + "/" + name + (set == 120 ? ".png" : ".gif")));
            SRC.put(key, src);
        }
        Image img = src;
        if (size != set) img = src.getScaledInstance(size, size, Image.SCALE_SMOOTH);
        BufferedImage b = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics(); g.drawImage(img, 0, 0, null); g.dispose();
        if (orient > 0)
        {
            AffineTransform t = new AffineTransform();
            t.rotate(Math.toRadians((4 - orient) * 90), size / 2.0, size / 2.0);
            b = new AffineTransformOp(t, AffineTransformOp.TYPE_BILINEAR).filter(b, null);
        }
        return b;
    }

    // ---------------------------------------------------------------- geometry shared by every code-drawn square

    /** Today's measured rules: band 8/30 of the square, edge line 1 px per 60, center bar half the band, half the square long. */
    static final class Geo
    {
        final int s, h, top, e, hin, x0, x1;
        Geo(int s)
        {
            this.s = s;
            int hh = (int) Math.round(s * 8 / 30.0);
            if ((s - hh) % 2 != 0) hh++;
            h = hh; top = (s - h) / 2; e = Math.max(1, s / 60); hin = h / 2; x0 = s / 4; x1 = s - s / 4 - 1;
        }
        Color edge() { return s < 60 ? EDGE30 : EDGE; }
        Point2D port(char p)
        {
            double c = s / 2.0;
            switch (p) { case 'N': return new Point2D.Double(c, 0); case 'S': return new Point2D.Double(c, s);
                case 'E': return new Point2D.Double(s, c); default: return new Point2D.Double(0, c); }
        }
        /** The two ends of the band's cut where a road leaves the square through port p. */
        Point2D[] cut(char p)
        {
            switch (p)
            {
                case 'N': return new Point2D[]{new Point2D.Double(top, 0), new Point2D.Double(top + h, 0)};
                case 'S': return new Point2D[]{new Point2D.Double(top, s), new Point2D.Double(top + h, s)};
                case 'E': return new Point2D[]{new Point2D.Double(s, top), new Point2D.Double(s, top + h)};
                default: return new Point2D[]{new Point2D.Double(0, top), new Point2D.Double(0, top + h)};
            }
        }
        boolean straight(String r) { return r.equals("NS") || r.equals("WE"); }
        /** The road's band: a rectangle for a straight, today's 45-degree chord (footprint h on each edge) otherwise. */
        Shape band(String r)
        {
            if (r.equals("NS")) return new Rectangle(top, 0, h, s);
            if (r.equals("WE")) return new Rectangle(0, top, s, h);
            return hull(cut(r.charAt(0)), cut(r.charAt(1)));
        }
        double width(String r) { return straight(r) ? h : h / Math.sqrt(2); }
        Point2D mid(String r) { Point2D p = port(r.charAt(0)), q = port(r.charAt(1)); return new Point2D.Double((p.getX() + q.getX()) / 2, (p.getY() + q.getY()) / 2); }
        /** A rectangle w wide and len long centered on the road's middle, along the road. */
        Shape along(String r, double len, double w) { return along(port(r.charAt(0)), port(r.charAt(1)), 0.5, len, w); }
        Shape along(Point2D p, Point2D q, double at, double len, double w)
        {
            double dx = q.getX() - p.getX(), dy = q.getY() - p.getY(), l = Math.hypot(dx, dy);
            dx /= l; dy /= l;
            double cx = p.getX() + (q.getX() - p.getX()) * at, cy = p.getY() + (q.getY() - p.getY()) * at;
            double nx = -dy, ny = dx;
            Path2D.Double path = new Path2D.Double();
            path.moveTo(cx - dx * len / 2 - nx * w / 2, cy - dy * len / 2 - ny * w / 2);
            path.lineTo(cx + dx * len / 2 - nx * w / 2, cy + dy * len / 2 - ny * w / 2);
            path.lineTo(cx + dx * len / 2 + nx * w / 2, cy + dy * len / 2 + ny * w / 2);
            path.lineTo(cx - dx * len / 2 + nx * w / 2, cy - dy * len / 2 + ny * w / 2);
            path.closePath();
            return path;
        }
        /** The part of road r's band within f of its length from port p, cut square. */
        Shape stub(String r, char p, double f)
        {
            char q = r.charAt(0) == p ? r.charAt(1) : r.charAt(0);
            Point2D a = port(p), b = port(q);
            double len = a.distance(b);
            Area band = new Area(band(r));
            band.intersect(new Area(along(a, b, 0, 2 * f * len, 4 * s)));
            return band;
        }
        double roadLength(String r) { return port(r.charAt(0)).distance(port(r.charAt(1))); }
    }

    static Shape hull(Point2D[] a, Point2D[] b)
    {
        // A parallelogram: a[0], a[1] and b's two points in the order that keeps the outline simple
        Path2D.Double p = new Path2D.Double();
        Point2D[] q = a[1].distance(b[0]) + a[0].distance(b[1]) <= a[1].distance(b[1]) + a[0].distance(b[0]) ? b : new Point2D[]{b[1], b[0]};
        // Pick the order whose edges a1-q0 and q1-a0 do not cross
        Line2D l1 = new Line2D.Double(a[1], q[0]), l2 = new Line2D.Double(q[1], a[0]);
        if (l1.intersectsLine(l2)) q = new Point2D[]{q[1], q[0]};
        p.moveTo(a[0].getX(), a[0].getY()); p.lineTo(a[1].getX(), a[1].getY()); p.lineTo(q[0].getX(), q[0].getY()); p.lineTo(q[1].getX(), q[1].getY()); p.closePath();
        return p;
    }

    static BufferedImage canvas(int s, int orient, java.util.function.Consumer<Graphics2D> paint)
    {
        BufferedImage b = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        if (orient > 0) g.rotate(Math.toRadians((4 - orient) * 90), s / 2.0, s / 2.0);
        paint.accept(g);
        g.dispose();
        return b;
    }

    // ---------------------------------------------------------------- track painters

    enum Unset { TODAY, THIN, STUB }

    /** Today's track rules in code: unset roads under, straights over chords, bars last; unset roads drawn per style. */
    static void roads(Graphics2D g, Geo q, List<String> set, List<String> unset, Unset style, boolean bars)
    {
        for (String r : unset)
        {
            if (style == Unset.TODAY) { g.setColor(UNSET); g.fill(q.band(r)); }
            else if (style == Unset.THIN)
            {
                g.setColor(THIN);
                g.fill(q.along(r, q.roadLength(r) + 2, Math.max(2, Math.round(q.h / 4.0))));
            }
            else
            {
                g.setColor(UNSET);
                for (char p : r.toCharArray()) if (shares(p, set)) g.fill(q.stub(r, p, sharesBoth(r, set) ? 0.3 : 0.42));
            }
        }
        g.setColor(Color.BLACK);
        for (String r : set) if (!q.straight(r)) g.fill(q.band(r));
        for (String r : set) if (q.straight(r)) { g.setColor(q.edge()); g.fill(q.band(r)); }
        g.setColor(Color.BLACK);
        for (String r : set)
        {
            if (!q.straight(r)) continue;
            if (r.equals("WE")) g.fillRect(0, q.top + q.e, q.s, q.h - 2 * q.e); else g.fillRect(q.top + q.e, 0, q.h - 2 * q.e, q.s);
        }
        if (bars) for (String r : set) bar(g, q, r, BAR);
    }

    static boolean shares(char p, List<String> set) { for (String r : set) if (r.indexOf(p) >= 0) return true; return false; }
    static boolean sharesBoth(String r, List<String> set) { return shares(r.charAt(0), set) && shares(r.charAt(1), set); }

    /** Today's center bar: half the band wide, half the square long; outlined from 60 px, end caps only below. */
    static void bar(Graphics2D g, Geo q, String r, Color fill)
    {
        double w = q.straight(r) ? q.hin : q.hin / Math.sqrt(2) * WF, len = q.s * LF;
        if (q.straight(r))
        {
            // Whole pixels, as today's art: x0..x1 by hin
            Rectangle o = r.equals("WE") ? new Rectangle(q.x0, (q.s - q.hin) / 2, q.x1 - q.x0 + 1, q.hin) : new Rectangle((q.s - q.hin) / 2, q.x0, q.hin, q.x1 - q.x0 + 1);
            g.setColor(q.s < 60 ? EDGE30 : EDGE); g.fill(o);
            int e = q.e;
            g.setColor(fill);
            if (q.s < 60) { if (r.equals("WE")) g.fillRect(o.x + 1, o.y, o.width - 2, o.height); else g.fillRect(o.x, o.y + 1, o.width, o.height - 2); }
            else g.fillRect(o.x + e, o.y + e, o.width - 2 * e, o.height - 2 * e);
            return;
        }
        Shape s = q.along(r, len, w);
        g.setColor(fill); g.fill(s);
        if (q.s >= 60) { g.setColor(EDGE); g.setStroke(new BasicStroke(q.e)); g.draw(s); }
    }

    static double LF = Double.parseDouble(System.getProperty("lf", "0.44")), WF = Double.parseDouble(System.getProperty("wf", "1.0"));

    static List<String> L(String... r) { return Arrays.asList(r); }

    // ---------------------------------------------------------------- the kinds, each as (set roads, unset roads) by state

    /** Roads of a switch-like kind: [set..] / [unset..] for state 0, 1, 2. */
    static List<String>[] roadsOf(String kind, int state)
    {
        List<String> set, unset;
        switch (kind)
        {
            case "switch_left": set = state == 0 ? L("NS") : L("SW"); unset = state == 0 ? L("SW") : L("NS"); break;
            case "switch_right": set = state == 0 ? L("NS") : L("SE"); unset = state == 0 ? L("SE") : L("NS"); break;
            case "switch_y": set = state == 0 ? L("SW") : L("SE"); unset = state == 0 ? L("SE") : L("SW"); break;
            case "threeway": set = state == 0 ? L("NS") : state == 1 ? L("SW") : L("SE");
                unset = state == 0 ? L("SW", "SE") : state == 1 ? L("NS", "SE") : L("NS", "SW"); break;
            case "crossswitch": set = state == 0 ? L("NS", "WE") : L("NW", "SE"); unset = state == 0 ? L("NW", "SE") : L("NS", "WE"); break;
            case "custom_scissors": set = state == 0 ? L("NS") : L("NE", "SE"); unset = state == 0 ? L("NE", "SE") : L("NS"); break;
            default: throw new IllegalArgumentException(kind);
        }
        @SuppressWarnings("unchecked") List<String>[] out = new List[]{set, unset};
        return out;
    }

    static final Set<String> SWITCHES = new HashSet<>(L("switch_left", "switch_right", "switch_y", "threeway"));
    static final Set<String> SLIPS = new HashSet<>(L("crossswitch", "custom_scissors"));
    static final Set<String> SENSORS = new HashSet<>(L("s88", "s88_curve", "s88_double_curve"));

    /** A proposal: which kinds it redraws and how, by option 1 or 2. */
    interface Design { boolean covers(String kind); BufferedImage draw(String kind, int s, int state, int orient, int option); }

    static final Design SWITCH = new Design()
    {
        public boolean covers(String k) { return SWITCHES.contains(k); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            Geo q = new Geo(s); List<String>[] r = roadsOf(k, st);
            return canvas(s, o, g -> roads(g, q, r[0], r[1], opt == 0 ? Unset.TODAY : opt == 1 ? Unset.THIN : Unset.STUB, true));
        }
    };

    static final Design SLIP = new Design()
    {
        public boolean covers(String k) { return SLIPS.contains(k); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            Geo q = new Geo(s); List<String>[] r = roadsOf(k, st);
            return canvas(s, o, g -> roads(g, q, r[0], r[1], opt == 0 ? Unset.TODAY : opt == 1 ? Unset.THIN : Unset.STUB, true));
        }
    };

    static final Design SENSOR = new Design()
    {
        public boolean covers(String k) { return SENSORS.contains(k); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            Geo q = new Geo(s);
            List<String> rs = k.equals("s88") ? L("WE") : k.equals("s88_curve") ? L("SE") : L("SE", "NW");
            String on = rs.get(0);
            return canvas(s, o, g ->
            {
                roads(g, q, rs, L(), Unset.TODAY, false);
                for (String r : rs) if (!(opt == 1 && r.equals(on))) bar(g, q, r, BAR);
                Point2D m = q.mid(on);
                if (opt == 1)
                {
                    // One ring, the same size on every kind, centered on the track; occupied = yellow fill
                    double d = s * 13 / 30.0, t = Math.max(1.5, s / 15.0);
                    Ellipse2D c = new Ellipse2D.Double(m.getX() - d / 2, m.getY() - d / 2, d, d);
                    g.setColor(st == 1 ? YELLOW : Color.WHITE); g.fill(c);
                    g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) t)); g.draw(c);
                }
                else
                {
                    // No ring: the center bar is the sensor, white when free, yellow when occupied
                    Shape b = q.straight(on) ? new Rectangle(q.x0, (q.s - q.hin) / 2 - q.e, q.x1 - q.x0 + 1, q.hin + 2 * q.e)
                        : q.along(on, s / 2.0, q.hin / Math.sqrt(2) + q.e * 2);
                    g.setColor(st == 1 ? YELLOW : Color.WHITE); g.fill(b);
                }
            });
        }
    };

    static final Design SIGNAL = new Design()
    {
        public boolean covers(String k) { return k.equals("signal"); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            Geo q = new Geo(s); Color aspect = st == 1 ? RED : GREEN;
            return canvas(s, o, g ->
            {
                roads(g, q, L("WE"), L(), Unset.TODAY, false);
                if (opt == 1)
                {
                    bar(g, q, "WE", aspect);
                    double d = s * 9 / 30.0, t = Math.max(1.5, s / 20.0);
                    Ellipse2D c = new Ellipse2D.Double(s * 0.62 - d / 2, s * 0.19 - d / 2, d, d);
                    g.setColor(aspect); g.fill(c); g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) t)); g.draw(c);
                }
                else
                {
                    // Head only: one rounded body and one lamp, no post or arm; the rail keeps its gray bar
                    bar(g, q, "WE", BAR);
                    double hh = s * 9 / 30.0, w = s * 17 / 30.0, x = s * 0.2, y = s * 0.04;
                    g.setColor(Color.BLACK); g.fill(new RoundRectangle2D.Double(x, y, w, hh, hh, hh));
                    double d = hh * 0.78;
                    g.setColor(aspect); g.fill(new Ellipse2D.Double(x + w - hh / 2 - d / 2, y + hh / 2 - d / 2, d, d));
                }
            });
        }
    };

    static final Design LAMP_ROUTE = new Design()
    {
        public boolean covers(String k) { return k.equals("lamp") || k.equals("route"); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            return canvas(s, k.equals("lamp") ? 0 : o, g ->
            {
                float t = (float) Math.max(1.5, s / 15.0);
                if (k.equals("lamp"))
                {
                    double d = opt == 1 ? s * 0.42 : s * 0.56, c = s / 2.0;
                    Ellipse2D bulb = new Ellipse2D.Double(c - d / 2, c - d / 2, d, d);
                    g.setColor(st == 1 ? YELLOW : Color.BLACK); g.fill(bulb);
                    g.setColor(Color.BLACK); g.setStroke(new BasicStroke(t)); g.draw(bulb);
                    if (opt == 1)
                    {
                        g.setStroke(new BasicStroke(t * 1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                        g.setColor(st == 1 ? new Color(0xd0, 0xb0, 0x00) : Color.BLACK);
                        for (int i = 0; i < 8; i++)
                        {
                            double an = Math.PI / 4 * i, r0 = d / 2 + s * 0.08, r1 = d / 2 + s * 0.17;
                            g.draw(new Line2D.Double(c + Math.cos(an) * r0, c + Math.sin(an) * r0, c + Math.cos(an) * r1, c + Math.sin(an) * r1));
                        }
                    }
                    return;
                }
                // Route: two end boxes joined by one stroke (an S on option 1, straight on option 2); running = yellow
                double b = s * 0.2, x0 = s * 0.12, y0 = s * 0.62, x1 = s * 0.88, y1 = s * 0.38;
                Shape path = opt == 1 ? new CubicCurve2D.Double(x0 + b / 2, y0, s * 0.62, y0, s * 0.38, y1, x1 - b / 2, y1)
                    : new Line2D.Double(x0 + b / 2, y0, x1 - b / 2, y1);
                float w = (float) (s * 0.16);
                g.setColor(Color.BLACK); g.setStroke(new BasicStroke(w + 2 * Math.max(1, s / 30f), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)); g.draw(path);
                g.setColor(st == 1 ? YELLOW : Color.BLACK); g.setStroke(new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)); g.draw(path);
                for (double[] p : new double[][]{{x0, y0}, {x1, y1}})
                {
                    Rectangle2D box = new Rectangle2D.Double(p[0] - b / 2, p[1] - b / 2, b, b);
                    g.setColor(Color.WHITE); g.fill(box); g.setColor(Color.BLACK); g.setStroke(new BasicStroke(t)); g.draw(box);
                }
            });
        }
    };

    static final Design TURNTABLE = new Design()
    {
        public boolean covers(String k) { return k.equals("turntable"); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            Geo q = new Geo(s);
            return canvas(s, o, g ->
            {
                double d = opt == 1 ? s * 0.74 : s - Math.max(1, s / 30.0), c = s / 2.0, t = Math.max(1.5, s / 20.0);
                if (opt == 1) roads(g, q, L("NS", "WE"), L(), Unset.TODAY, false);
                Ellipse2D pit = new Ellipse2D.Double(c - d / 2, c - d / 2, d, d);
                g.setColor(PIT); g.fill(pit); g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) t)); g.draw(pit);
                Shape clip = g.getClip();
                g.clip(pit);
                g.setColor(Color.BLACK); g.fillRect(0, q.top, s, q.h);
                g.setClip(clip);
                bar(g, q, "WE", BAR);
            });
        }
    };

    // ---------------------------------------------------------------- item 4: today's look in code beside the bitmap

    static void sameLook() throws IOException
    {
        int[] sizes = {30, 60};
        String[] kinds = {"straight", "curve"};
        Sheet sh = new Sheet("A", "Same look drawn in code: straight and curve", 1100, 560);
        int y = 70;
        StringBuilder stats = new StringBuilder();
        for (String k : kinds)
        {
            int x = 20;
            for (int s : sizes)
            {
                BufferedImage bm = today(k, s, 0);
                Geo q = new Geo(s);
                BufferedImage code = canvas(s, 0, g -> { if (k.equals("straight")) roads(g, q, L("WE"), L(), Unset.TODAY, true); else roads(g, q, L("SE"), L(), Unset.TODAY, true); });
                int[] st = new int[3];
                BufferedImage diff = diff(bm, code, st);
                int z = s == 30 ? 4 : 2;
                sh.label(x, y - 8, k + " at " + s + " px (shown " + z + "x)");
                sh.tile(bm, x, y, z); sh.small(x, y + s * z + 14, "bitmap");
                sh.tile(code, x + s * z + 10, y, z); sh.small(x + s * z + 10, y + s * z + 14, "code");
                sh.tile(diff, x + 2 * (s * z + 10), y, z);
                sh.small(x + 2 * (s * z + 10), y + s * z + 14, "diff: " + st[0] + " of " + s * s + " px");
                sh.small(x + 2 * (s * z + 10), y + s * z + 28, st[1] + " by more than 32 levels");
                stats.append(String.format("%s %d: %d px differ (%d by >32 levels, max %d)%n", k, s, st[0], st[1], st[2]));
                // actual size, side by side
                sh.small(x, y + s * z + 34, "actual size: bitmap, code");
                sh.tile(bm, x, y + s * z + 40, 1); sh.tile(code, x + s + 6, y + s * z + 40, 1);
                x += 3 * (s * z + 10) + 20;
            }
            y += 250;
        }
        sh.small(20, 545, "Diff: white = same pixel; gray to red = how far apart (red = 128 or more levels).");
        sh.save("fr232-A-same-look.png");
        Files.write(new File(OUT, "same-look-stats.txt").toPath(), stats.toString().getBytes(StandardCharsets.US_ASCII));
        System.out.print(stats);
    }

    static BufferedImage diff(BufferedImage a, BufferedImage b, int[] st)
    {
        int s = a.getWidth();
        BufferedImage d = new BufferedImage(s, s, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++)
        {
            int p = flat(a.getRGB(x, y)), q = flat(b.getRGB(x, y)), m = 0;
            for (int sh = 0; sh < 24; sh += 8) m = Math.max(m, Math.abs(((p >> sh) & 255) - ((q >> sh) & 255)));
            if (m > 0) st[0]++;
            if (m > 32) st[1]++;
            st[2] = Math.max(st[2], m);
            int v = Math.min(255, m * 2);
            d.setRGB(x, y, m == 0 ? 0xffffff : m >= 128 ? 0xe00000 : (255 - v / 2) << 16 | (255 - v) << 8 | (255 - v));
        }
        return d;
    }

    static int flat(int argb)
    {
        int al = argb >>> 24, r = (argb >> 16) & 255, g = (argb >> 8) & 255, b = argb & 255;
        r = (r * al + 255 * (255 - al)) / 255; g = (g * al + 255 * (255 - al)) / 255; b = (b * al + 255 * (255 - al)) / 255;
        return r << 16 | g << 8 | b;
    }

    // ---------------------------------------------------------------- proposal sheets

    static final class Region { String file; int x0, y0, x1, y1; String note; Region(String f, int x0, int y0, int x1, int y1, String note) { file = f; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.note = note; } }

    static void proposals() throws IOException
    {
        Map<String, Region> R = regions();
        sheet("B", "Switches: left (right is its mirror), Y, three-way", SWITCH, new String[]{"switch_left", "switch_y", "threeway"},
            new String[]{"Today (bitmap)", "Option 1: unset road as a thin line", "Option 2: unset road as a short stub"}, R.get("B"), "fr232-B-switches.png");
        sheet("C", "Double slip and scissors", SLIP, new String[]{"crossswitch", "custom_scissors"},
            new String[]{"Today (bitmap)", "Option 1: unset roads as thin lines", "Option 2: unset roads as short stubs"}, R.get("C"), "fr232-C-slips.png");
        sheet("D", "Feedback sensors: straight, curve, double curve", SENSOR, new String[]{"s88", "s88_curve", "s88_double_curve"},
            new String[]{"Today (bitmap)", "Option 1: one ring, yellow when occupied", "Option 2: no ring, the center bar is the sensor"}, R.get("D"), "fr232-D-sensors.png");
        sheet("E", "Signal", SIGNAL, new String[]{"signal"},
            new String[]{"Today (bitmap)", "Option 1: one lamp and the colored bar", "Option 2: head without its post, gray rail bar"}, R.get("E"), "fr232-E-signal.png");
        sheet("F", "Lamp and route button", LAMP_ROUTE, new String[]{"lamp", "route"},
            new String[]{"Today (bitmap)", "Option 1: disc with rays; S-shaped route", "Option 2: plain disc; straight route"}, R.get("F"), "fr232-F-lamp-route.png");
        sheet("G", "Turntable", TURNTABLE, new String[]{"turntable"},
            new String[]{"Today (bitmap)", "Option 1: pit, bridge and four track ends", "Option 2: pit filling the square, bridge"}, R.get("G"), "fr232-G-turntable.png");
    }

    static int states(String k)
    {
        if (k.equals("threeway")) return 3;
        if (k.equals("turntable")) return 1;
        return 2;
    }

    static final String[] STATE_NAMES = {"normal", "active", "active2"};

    static void sheet(String letter, String title, Design d, String[] kinds, String[] rows, Region reg0, String file) throws IOException
    {
        int gap = 8, left = 250, rowH = 120 + 26;
        int sizesW = 0; for (int s : SIZES) sizesW += s + gap;
        int maxStates = 0; for (String k : kinds) maxStates = Math.max(maxStates, states(k));
        List<Region> regs = new ArrayList<>();
        if (reg0 != null) regs.add(reg0);
        Region extra = regions().get(letter + "2");
        if (extra != null) regs.add(extra);
        int ctxH = 0, W = left + maxStates * (sizesW + 30);
        for (Region g : regs)
        {
            int c = g.x1 - g.x0 + 1, rr = g.y1 - g.y0 + 1;
            ctxH += 40 + rr * 30 + 36 + rr * 60 + 36;
            W = Math.max(W, 20 + 3 * (c * 60 + 20));
        }
        Sheet sh = new Sheet(letter, title, W + 10, 70 + kinds.length * (24 + rows.length * rowH) + ctxH + 20);
        int y = 66;
        for (String k : kinds)
        {
            sh.label(20, y + 10, "Kind: " + k);
            int x = left;
            for (int st = 0; st < states(k) && states(k) > 1; st++, x += sizesW + 30) sh.label(x, y + 10, STATE_NAMES[st]);
            y += 18;
            for (int r = 0; r < rows.length; r++)
            {
                String[] lab = rows[r].split(": ");
                sh.small(20, y + 70, lab[0]);
                if (lab.length > 1) sh.small(20, y + 86, lab[1]);
                x = left;
                for (int st = 0; st < states(k); st++, x += sizesW + 30)
                {
                    int xx = x;
                    for (int s : SIZES)
                    {
                        BufferedImage im = r == 0 ? today(k + (st == 0 ? "" : st == 1 ? "_active" : "_active2"), s, 0) : d.draw(k, s, st, 0, r);
                        sh.tile(im, xx, y + (120 - s), 1);
                        sh.tiny(xx, y + 120 + 12, s + " px");
                        xx += s + gap;
                    }
                }
                y += rowH;
            }
            y += 6;
        }
        for (Region reg : regs)
        {
            List<Map<String, Object>> page = load(reg.file);
            int ctxCols = reg.x1 - reg.x0 + 1, ctxRows = reg.y1 - reg.y0 + 1;
            sh.label(20, y + 14, "Among neighbors: " + reg.note);
            y += 22;
            for (int s : new int[]{30, 60})
            {
                int x = 20;
                for (int r = 0; r < 3; r++)
                {
                    sh.small(x, y + 12, (r == 0 ? "Today" : "Option " + r) + ", " + s + " px");
                    sh.tile(context(page, reg, s, d, r), x, y + 18, 1);
                    x += ctxCols * (s == 30 ? 30 : 60) + 20;
                }
                y += 18 + ctxRows * s + 14;
            }
        }
        sh.crop(y + 10);
        sh.save(file);
    }

    // ---------------------------------------------------------------- layout pages

    static List<Map<String, Object>> load(String rel) throws IOException
    {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, String> cur = null;
        List<String> lines = Files.readAllLines(new File(LAYOUTS, rel).toPath(), StandardCharsets.ISO_8859_1);
        lines.add("element");
        for (String line : lines)
        {
            if (!line.startsWith(" ."))
            {
                if (cur != null && cur.containsKey("_el")) out.add(elementOf(cur));
                cur = new HashMap<>();
                if (line.trim().equals("element")) cur.put("_el", "1");
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0 && cur != null) cur.put(line.substring(2, eq), line.substring(eq + 1));
        }
        out.removeIf(Objects::isNull);
        return out;
    }

    static Map<String, Object> elementOf(Map<String, String> m)
    {
        int coord = m.get("id") == null ? 0 : Integer.parseInt(m.get("id").replace("0x", ""), 16);
        String typ = m.get("typ") == null ? (m.get("text") != null ? "text" : "unknown") : m.get("typ");
        int raw = 0;
        try { raw = Integer.parseInt(m.get("artikel")); } catch (Exception e) { }
        int addr = "fahrstrasse".equals(typ) ? raw : (raw % 2 == 0 ? raw / 2 : (raw - 1) / 2);
        int orient = m.get("drehung") == null ? 0 : Integer.parseInt(m.get("drehung"));
        if (typ.contains("_f_")) orient = Math.floorMod(orient - 1, 4);
        String kind = kindOf(typ, addr);
        if (kind == null) return null;
        Map<String, Object> e = new HashMap<>();
        e.put("x", coord % 256); e.put("y", (coord >> 8) % 256); e.put("kind", kind); e.put("o", orient);
        e.put("state", m.get("zustand") == null ? -1 : Integer.parseInt(m.get("zustand")));
        return e;
    }

    static String kindOf(String t, int addr)
    {
        if (t.startsWith("signal") || t.startsWith("std_rot") || t.equals("k84_einfach") || t.equals("sonstige_gbs") || t.equals("standard")) return "signal";
        if (t.startsWith("lampe") || t.equals("bahnschranke")) return "lamp";
        switch (t)
        {
            case "entkuppler": case "entkuppler_1": return "decouple";
            case "prellbock": return "end";
            case "s88kontakt": return "s88";
            case "s88bogen": return "s88_curve";
            case "s88doppelbogen": return "s88_double_curve";
            case "gerade": return "straight";
            case "doppelbogen": return "curve_parallel";
            case "bogen": return "curve";
            case "tunnel": return "tunnel";
            case "kreuzung": return "cross";
            case "unterfuehrung": return "overpass";
            case "dkweiche": case "dkweiche_2": case "andreaskreuz": return "crossswitch";
            case "drehscheibe": return "turntable";
            case "fahrstrasse": return "route";
            case "text": return "text";
            case "pfeil": return "link";
            case "linksweiche": case "dkw3_li_2": case "dkw3_li": return addr > 0 ? "switch_left" : "custom_perm_left";
            case "custom_perm_left": return "custom_perm_left";
            case "rechtsweiche": case "dkw3_re": case "dkw3_re_2": return addr > 0 ? "switch_right" : "custom_perm_right";
            case "custom_perm_right": return "custom_perm_right";
            case "yweiche": return addr > 0 ? "switch_y" : "custom_perm_y";
            case "custom_perm_y": return "custom_perm_y";
            case "dreiwegweiche": return addr > 0 ? "threeway" : "custom_perm_threeway";
            case "custom_perm_threeway": return "custom_perm_threeway";
            case "hosentraeger": case "custom_scissors": return addr > 0 ? "custom_scissors" : "custom_perm_scissors";
            case "custom_perm_scissors": return "custom_perm_scissors";
            default: return null;
        }
    }

    /** The state a context square is shown in: the file's .zustand where it has one, else every other square active. */
    static int stateFor(Map<String, Object> e)
    {
        String k = (String) e.get("kind");
        int st = (Integer) e.get("state"), x = (Integer) e.get("x"), y = (Integer) e.get("y");
        if (states(k) <= 1) return 0;
        if (st > 0) return Math.min(st, states(k) - 1);
        if (SLIPS.contains(k)) return 1;
        return (x + y) % 2 == 0 ? Math.min(1 + (x / 2) % 2, states(k) - 1) : 0;
    }

    static boolean hasActive(String k)
    {
        return SWITCHES.contains(k) || SLIPS.contains(k) || SENSORS.contains(k) || k.equals("signal") || k.equals("lamp") || k.equals("route");
    }

    static BufferedImage context(List<Map<String, Object>> page, Region r, int s, Design d, int option) throws IOException
    {
        int cols = r.x1 - r.x0 + 1, rows = r.y1 - r.y0 + 1;
        BufferedImage b = new BufferedImage(cols * s, rows * s, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = b.createGraphics();
        g.setColor(Color.WHITE); g.fillRect(0, 0, b.getWidth(), b.getHeight());
        for (Map<String, Object> e : page)
        {
            int x = (Integer) e.get("x"), y = (Integer) e.get("y");
            if (x < r.x0 || x > r.x1 || y < r.y0 || y > r.y1) continue;
            String k = (String) e.get("kind");
            if (k.equals("text")) continue;
            int o = (Integer) e.get("o"), st = hasActive(k) ? stateFor(e) : 0;
            if (k.equals("lamp") && FORCE_LAMP >= 0) st = FORCE_LAMP;
            BufferedImage im = option > 0 && d.covers(k) ? d.draw(k, s, st, o, option)
                : today(k + (st == 0 ? "" : st == 1 ? "_active" : "_active2"), s, o);
            g.drawImage(im, (x - r.x0) * s, (y - r.y0) * s, null);
        }
        g.dispose();
        return b;
    }

    static Map<String, Region> regions()
    {
        Map<String, Region> m = new HashMap<>();
        String p1 = "live-snapshot/config/gleisbilder/1 - Main.cs2", p3 = "live-snapshot/config/gleisbilder/3 - Top Parking.cs2",
            p4 = "live-snapshot/config/gleisbilder/4 - Combined.cs2", p5 = "live-snapshot/config/gleisbilder/5 - Test.cs2";
        String[] spec = System.getProperty("regions",
            "B,1,0,1,8,7,page 1 - Main, top left (three-way at 4/2 set right, three-way at 2/4, left and right switches);"
            + "C,3,2,2,8,6,page 3 - Top Parking, top left (double slip at 4/3);"
            + "C2,cs3-main-layout/config/gleisbilder/Main Layout.cs2,12,2,19,6,cs3-main-layout - Main Layout (scissors at 15/4 and 15/5, fixed ones at 17/4 and 17/5);"
            + "D,3,4,12,9,17,page 3 - Top Parking, bottom left (double curve at 5/16, curve at 5/17);"
            + "E,1,14,10,22,14,page 1 - Main, bottom right (signals at the station tracks);"
            + "F,1,5,3,12,10,page 1 - Main, middle (route buttons and the lamp at 9/10);"
            + "G,5,15,1,21,5,page 5 - Test, top (turntable at 18/3 among signals)").split(";");
        for (String sp : spec)
        {
            if (sp.trim().isEmpty()) continue;
            String[] f = sp.split(",");
            String file = f[1].equals("1") ? p1 : f[1].equals("3") ? p3 : f[1].equals("4") ? p4 : f[1].equals("5") ? p5 : f[1];
            m.put(f[0], new Region(file, Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4]), Integer.parseInt(f[5]), f[6]));
        }
        return m;
    }

    // ---------------------------------------------------------------- FR-232 D301: more lamp designs (sheet H)

    static final String[] LAMP_NAMES = {"", "Bulb with rays: close to today", "Bulb, rays only when lit", "Plain bulb, no rays",
        "Bulb outline, empty glass when off", "Lantern", "Lamp post with a head",
        "Short post, big head", "Straight post, round globe", "Straight post, lantern head", "Double-arm post, two globes",
        "Short post, light cone when lit", "Short post, head facing left",
        "Whip mast, flat dish", "Gooseneck post, enamel bell", "Bishop's crook, hanging lantern", "Paris lantern, ladder-bar post",
        "Modern LED, slim head on an arm", "Platform post, long tube light", "Canopy pendant, dish over a globe",
        "Car headlamp, beam when lit", "Yard floodlight, tall mast", "Wall bracket, hanging lantern",
        "Photo lamp, faithful (head tilted)", "Photo lamp, head level", "Photo lamp, short mast and big head",
        "Photo lamp, head facing right", "Photo lamp, no base disc", "Photo lamp, thick lower mast",
        "Photo lamp gray, short mast and big head (25)", "Photo lamp gray, thick lower mast (28)", "Photo lamp gray, slim head",
        "Photo lamp gray, rounded bowl glass", "Photo lamp gray, rays in two lengths", "Design 6 gray, with rays",
        "Bell lamp, today's 14 proportions", "Bell lamp, step 2: slimmer bell", "Bell lamp, step 3: taller post",
        "Bell lamp, step 4: station proportions",
        "Photo lamp gray, thick lower mast, facing right", "Bell lamp, taller mast", "Bell lamp, taller mast and smaller head",
        "Photo lamp facing right, 3 rays, head nearer the edge", "Photo lamp facing right, 4 rays, head nearer the edge",
        "Photo lamp facing right, 4 rays along the glass, fanned out", "Photo lamp facing right, 4 rays along the glass, straight down"};
    /** Lamp state forced in the layout strips (-1 = as stateFor). */
    static int FORCE_LAMP = -1;

    static double lampT(int s) { return Math.max(1.5, s / 24.0); }

    /** A bulb: round glass of radius R (fractions of s) centered at cx, cy, a tapered neck, a banded base and a tip. */
    static void bulb(Graphics2D g, int s, double cx, double cy, double R, Color glass, boolean outline)
    {
        double x = cx * s, y = cy * s, r = R * s;
        Area a = new Area(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
        Path2D.Double neck = new Path2D.Double();
        neck.moveTo(x - 0.9 * r, y + 0.42 * r); neck.lineTo(x + 0.9 * r, y + 0.42 * r);
        neck.lineTo(x + 0.46 * r, y + 1.3 * r); neck.lineTo(x - 0.46 * r, y + 1.3 * r); neck.closePath();
        a.add(new Area(neck));
        g.setColor(glass); g.fill(a);
        if (outline) { g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) lampT(s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(a); }
        g.setColor(Color.BLACK);
        g.fill(new Rectangle2D.Double(x - 0.48 * r, y + 1.3 * r, 0.96 * r, 0.62 * r));
        g.fill(new RoundRectangle2D.Double(x - 0.24 * r, y + 1.85 * r, 0.48 * r, 0.32 * r, 0.2 * r, 0.2 * r));
        g.setColor(Color.WHITE);
        g.fill(new Rectangle2D.Double(x - 0.48 * r, y + 1.58 * r, 0.96 * r, Math.max(1, s / 40.0)));
    }

    /** Five short rays fanned over the top of a glass centered at cx, cy: black when off, today's yellow outlined black when lit. */
    static void rays(Graphics2D g, int s, double cx, double cy, double r0, double r1, boolean lit)
    {
        double t = lampT(s);
        for (int pass = lit ? 0 : 1; pass < 2; pass++)
        {
            g.setColor(pass == 0 ? Color.BLACK : lit ? YELLOW : Color.BLACK);
            g.setStroke(new BasicStroke((float) (pass == 0 ? t * 2.4 : lit ? t * 1.1 : t * 1.4), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = -2; i <= 2; i++)
            {
                double an = Math.toRadians(-90 + 42 * i);
                g.draw(new Line2D.Double((cx + Math.cos(an) * r0) * s, (cy + Math.sin(an) * r0) * s, (cx + Math.cos(an) * r1) * s, (cy + Math.sin(an) * r1) * s));
            }
        }
    }

    static Shape poly(int s, double... p)
    {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(p[0] * s, p[1] * s);
        for (int i = 2; i < p.length; i += 2) path.lineTo(p[i] * s, p[i + 1] * s);
        path.closePath();
        return path;
    }

    static final Design LAMP = new Design()
    {
        public boolean covers(String k) { return k.equals("lamp"); }
        public BufferedImage draw(String k, int s, int st, int o, int opt)
        {
            boolean lit = st == 1;
            if (opt == 34) // design 6 with gray glass and no gap under the shade (drawn as -6), thin rays when lit
            {
                BufferedImage b = LAMP_PART == 1 ? new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB) : draw(k, s, st, o, -6);
                if (!lit || LAMP_PART == 2) return b;
                Graphics2D g = b.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                AffineTransform at = AffineTransform.getScaleInstance(s, s);
                thinRays(g, s, at, 0.67, 0.24, 0.16, 0.17, false, 0.07, 0.07, 30, 60, 90, 120, 150);
                g.dispose();
                return b;
            }
            return canvas(s, 0, g ->
            {
                float t = (float) lampT(s);
                switch (opt)
                {
                    case 1: // close to today: filled bulb with rays in both states
                        rays(g, s, 0.5, 0.45, 0.25, 0.36, lit);
                        bulb(g, s, 0.5, 0.45, 0.19, lit ? YELLOW : Color.BLACK, lit);
                        break;
                    case 2: // rays only when lit
                        if (lit) rays(g, s, 0.5, 0.45, 0.25, 0.36, true);
                        bulb(g, s, 0.5, 0.45, 0.19, lit ? YELLOW : Color.BLACK, lit);
                        break;
                    case 3: // plain bulb, as large as the square allows
                        bulb(g, s, 0.5, 0.33, 0.24, lit ? YELLOW : Color.BLACK, lit);
                        break;
                    case 4: // outline: empty glass when off
                        bulb(g, s, 0.5, 0.33, 0.24, lit ? YELLOW : Color.WHITE, true);
                        break;
                    case 5: // lantern: ring, roof, framed glass with a mullion, base
                    {
                        g.setColor(Color.BLACK); g.setStroke(new BasicStroke(t));
                        g.draw(new Ellipse2D.Double(0.455 * s, 0.04 * s, 0.09 * s, 0.08 * s));
                        g.fill(poly(s, 0.28, 0.24, 0.72, 0.24, 0.5, 0.11));
                        Shape glass = poly(s, 0.33, 0.24, 0.67, 0.24, 0.62, 0.72, 0.38, 0.72);
                        g.setColor(lit ? YELLOW : EDGE); g.fill(glass);
                        g.setColor(Color.BLACK); g.setStroke(new BasicStroke(t, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND)); g.draw(glass);
                        g.draw(new Line2D.Double(0.5 * s, 0.24 * s, 0.5 * s, 0.72 * s));
                        g.fill(poly(s, 0.33, 0.72, 0.67, 0.72, 0.62, 0.82, 0.38, 0.82));
                        g.fill(new Rectangle2D.Double(0.42 * s, 0.82 * s, 0.16 * s, 0.06 * s));
                        break;
                    }
                    case 12: // design 7 mirrored: head facing left
                        g.translate(s, 0); g.scale(-1, 1);
                    case 7: case 11: // short post, big head (11: a light cone under the head when lit)
                    {
                        if (opt == 11 && lit) { g.setColor(new Color(255, 255, 0, 110)); g.fill(poly(s, 0.40, 0.48, 0.86, 0.48, 0.99, 0.93, 0.34, 0.93)); }
                        g.setColor(Color.BLACK);
                        g.fill(new Rectangle2D.Double(0.10 * s, 0.86 * s, 0.28 * s, 0.07 * s));
                        g.setStroke(postStroke(s));
                        Path2D.Double post = new Path2D.Double();
                        post.moveTo(0.24 * s, 0.87 * s); post.lineTo(0.24 * s, 0.40 * s); post.quadTo(0.24 * s, 0.22 * s, 0.44 * s, 0.22 * s);
                        g.draw(post);
                        g.fill(new Arc2D.Double(0.30 * s, 0.07 * s, 0.66 * s, 0.30 * s, 0, 180, Arc2D.CHORD));
                        lampGlass(g, s, new Arc2D.Double(0.36 * s, -0.06 * s, 0.54 * s, 0.56 * s, 180, 180, Arc2D.CHORD), lit);
                        break;
                    }
                    case 8: // straight post with a round globe on top
                        postFoot(g, s, 0.32, 0.68, 0.55);
                        g.fill(new Rectangle2D.Double(0.41 * s, 0.52 * s, 0.18 * s, 0.08 * s));
                        lampGlass(g, s, new Ellipse2D.Double(0.26 * s, 0.06 * s, 0.48 * s, 0.48 * s), lit);
                        break;
                    case 9: // straight post with a lantern head: knob, roof, tapered glass, bottom
                        postFoot(g, s, 0.34, 0.66, 0.62);
                        g.fill(new Ellipse2D.Double(0.45 * s, 0.02 * s, 0.10 * s, 0.10 * s));
                        g.fill(poly(s, 0.24, 0.23, 0.76, 0.23, 0.5, 0.07));
                        g.fill(poly(s, 0.36, 0.55, 0.64, 0.55, 0.58, 0.64, 0.42, 0.64));
                        lampGlass(g, s, poly(s, 0.30, 0.23, 0.70, 0.23, 0.64, 0.55, 0.36, 0.55), lit);
                        break;
                    case 10: // double arm: post, a bow over the top and a globe hanging at each end
                    {
                        postFoot(g, s, 0.34, 0.66, 0.14);
                        g.fill(new Ellipse2D.Double(0.45 * s, 0.03 * s, 0.10 * s, 0.10 * s));
                        g.setStroke(new BasicStroke((float) Math.max(1.5, s * 0.05), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                        Path2D.Double bow = new Path2D.Double();
                        bow.moveTo(0.20 * s, 0.28 * s); bow.quadTo(0.20 * s, 0.15 * s, 0.5 * s, 0.15 * s); bow.quadTo(0.80 * s, 0.15 * s, 0.80 * s, 0.28 * s);
                        g.draw(bow);
                        for (double cx : new double[]{0.20, 0.80})
                        {
                            g.setColor(Color.BLACK); g.fill(new Rectangle2D.Double((cx - 0.06) * s, 0.25 * s, 0.12 * s, 0.05 * s));
                            lampGlass(g, s, new Ellipse2D.Double((cx - 0.16) * s, 0.29 * s, 0.32 * s, 0.32 * s), lit);
                        }
                        break;
                    }
                    case 23: case 24: case 25: case 26: case 27: case 28: case 29: case 30: case 31: case 32: case 33: case 39: case 42: case 43: case 44: case 45: // Adam's photo
                        photoLamp(g, s, opt, lit);
                        break;
                    case 35: case 36: case 37: case 38: case 40: case 41: // design 14 toward real proportions
                        bellLamp(g, s, opt, lit);
                        break;
                    case 13: // German/Dutch whip mast ("Peitschenmast") with a flat dish and a wide pan of glass
                        lampGlass(g, s, poly(s, 0.42, 0.20, 0.98, 0.20, 0.90, 0.40, 0.50, 0.40), lit);
                        shade(g, s, poly(s, 0.50, 0.10, 0.92, 0.10, 0.985, 0.20, 0.42, 0.20));
                        mast(g, s, 0.08, 0.36, u(s, 0.22, 0.87, 'L', 0.22, 0.50, 'C', 0.22, 0.20, 0.36, 0.15, 0.52, 0.15));
                        break;
                    case 14: // station gooseneck post with an enamel bell and the bulb under it
                        lampGlass(g, s, u(s, new Ellipse2D.Double(0.45, 0.33, 0.44, 0.38)), lit);
                        shade(g, s, u(s, 0.61, 0.15, 'L', 0.73, 0.15, 'Q', 0.76, 0.33, 0.99, 0.41, 'L', 0.35, 0.41, 'Q', 0.58, 0.33, 0.61, 0.15, 'Z'));
                        mast(g, s, 0.06, 0.32, u(s, 0.19, 0.87, 'L', 0.19, 0.28, 'C', 0.19, 0.0, 0.67, 0.0, 0.67, 0.16));
                        break;
                    case 15: // Bischofsstab: bishop's crook with a lantern hanging from the hook
                        lantern(g, s, 0.70, 0.31, lit);
                        mast(g, s, 0.10, 0.38, u(s, 0.24, 0.87, 'L', 0.24, 0.30, 'C', 0.24, 0.01, 0.70, 0.01, 0.70, 0.32));
                        break;
                    case 16: // Paris gas lantern (glass wider at the top) on a candelabra post with a ladder bar
                        lampGlass(g, s, poly(s, 0.29, 0.21, 0.71, 0.21, 0.61, 0.52, 0.39, 0.52), lit);
                        shade(g, s, poly(s, 0.22, 0.22, 0.78, 0.22, 0.63, 0.11, 0.37, 0.11));
                        shade(g, s, poly(s, 0.38, 0.51, 0.62, 0.51, 0.56, 0.58, 0.44, 0.58));
                        g.fill(u(s, new Ellipse2D.Double(0.45, 0.03, 0.10, 0.10)));
                        g.fill(poly(s, 0.38, 0.93, 0.62, 0.93, 0.56, 0.78, 0.44, 0.78));
                        g.setStroke(postStroke(s)); g.draw(u(s, 0.5, 0.80, 'L', 0.5, 0.57));
                        g.setStroke(armStroke(s)); g.draw(u(s, 0.34, 0.65, 'L', 0.66, 0.65));
                        for (double x : new double[]{0.34, 0.66}) g.fill(u(s, new Ellipse2D.Double(x - 0.04, 0.61, 0.08, 0.08)));
                        break;
                    case 17: // modern LED street light: slim head on a long arm, the glass panel under it
                        lampGlass(g, s, poly(s, 0.46, 0.215, 0.97, 0.215, 0.93, 0.355, 0.50, 0.355), lit);
                        shade(g, s, u(s, new RoundRectangle2D.Double(0.43, 0.13, 0.56, 0.09, 0.06, 0.06)));
                        mast(g, s, 0.06, 0.30, u(s, 0.18, 0.87, 'L', 0.18, 0.30, 'Q', 0.18, 0.175, 0.30, 0.175, 'L', 0.46, 0.175));
                        break;
                    case 18: // DB platform light: a long tube luminaire across a post
                        lampGlass(g, s, poly(s, 0.07, 0.27, 0.93, 0.27, 0.88, 0.41, 0.12, 0.41), lit);
                        shade(g, s, u(s, new RoundRectangle2D.Double(0.04, 0.19, 0.92, 0.09, 0.06, 0.06)));
                        mast(g, s, 0.36, 0.64, u(s, 0.5, 0.87, 'L', 0.5, 0.44));
                        g.fill(u(s, new Rectangle2D.Double(0.42, 0.41, 0.16, 0.05)));
                        break;
                    case 19: // station canopy pendant: canopy edge, rod, a dish shade over a big globe
                        lampGlass(g, s, u(s, new Ellipse2D.Double(0.30, 0.32, 0.40, 0.42)), lit);
                        shade(g, s, poly(s, 0.44, 0.24, 0.56, 0.24, 0.90, 0.42, 0.10, 0.42));
                        g.fill(u(s, new Rectangle2D.Double(0.06, 0.03, 0.88, 0.07)));
                        g.setStroke(armStroke(s)); g.draw(u(s, 0.5, 0.10, 'L', 0.5, 0.25));
                        break;
                    case 20: // car headlamp head-on on its bracket: chrome ring, round glass, dipped beam when lit
                    {
                        mast(g, s, 0.28, 0.52, u(s, 0.40, 0.87, 'L', 0.40, 0.80));
                        Area ring = new Area(u(s, new Ellipse2D.Double(0.07, 0.15, 0.66, 0.66)));
                        ring.subtract(new Area(u(s, new Ellipse2D.Double(0.13, 0.21, 0.54, 0.54))));
                        g.fill(ring);
                        lampGlass(g, s, u(s, new Ellipse2D.Double(0.165, 0.245, 0.47, 0.47)), lit);
                        if (lit)
                            for (int pass = 0; pass < 2; pass++)
                            {
                                g.setColor(pass == 0 ? Color.BLACK : YELLOW);
                                g.setStroke(new BasicStroke(pass == 0 ? t * 2.4f : t * 1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                                for (double y : new double[]{0.34, 0.48, 0.62}) g.draw(u(s, 0.80, y, 'L', 0.96, y + 0.05));
                            }
                        break;
                    }
                    case 21: // signal-box / yard floodlight: tall mast, a square lamp on a bracket, tilted to aim down
                    {
                        mast(g, s, 0.10, 0.38, u(s, 0.24, 0.87, 'L', 0.24, 0.08));
                        g.setStroke(armStroke(s)); g.draw(u(s, 0.24, 0.30, 'L', 0.50, 0.30));
                        AffineTransform keep = g.getTransform();
                        g.rotate(Math.toRadians(12), 0.68 * s, 0.32 * s);
                        g.fill(u(s, new RoundRectangle2D.Double(0.44, 0.14, 0.48, 0.38, 0.06, 0.06)));
                        g.fill(poly(s, 0.42, 0.17, 0.94, 0.17, 0.98, 0.08, 0.38, 0.08));
                        gapGlass(g, s, u(s, new Rectangle2D.Double(0.50, 0.20, 0.36, 0.26)), lit);
                        g.setTransform(keep);
                        break;
                    }
                    case 22: // station wall bracket: wall plate, arm with a brace, a lantern hanging from it
                        lantern(g, s, 0.68, 0.30, lit);
                        g.fill(u(s, new Rectangle2D.Double(0.04, 0.10, 0.10, 0.42)));
                        g.setStroke(armStroke(s)); g.draw(u(s, 0.14, 0.18, 'L', 0.68, 0.18, 'L', 0.68, 0.31));
                        g.setStroke(new BasicStroke((float) Math.max(1.5, s * 0.035), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                        g.draw(u(s, 0.14, 0.44, 'Q', 0.20, 0.20, 0.50, 0.18));
                        break;
                    default: // lamp post: foot, post, arched arm, a shade and the glass under it
                    {
                        g.setColor(Color.BLACK);
                        g.fill(new Rectangle2D.Double(0.18 * s, 0.86 * s, 0.24 * s, 0.07 * s));
                        g.setStroke(new BasicStroke((float) Math.max(2, s * 0.07), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
                        Path2D.Double post = new Path2D.Double();
                        post.moveTo(0.30 * s, 0.87 * s); post.lineTo(0.30 * s, 0.32 * s); post.quadTo(0.30 * s, 0.12 * s, 0.52 * s, 0.12 * s);
                        g.draw(post);
                        g.fill(new Arc2D.Double(0.44 * s, 0.06 * s, 0.46 * s, 0.36 * s, 0, 180, Arc2D.CHORD));
                        Shape glass = new Arc2D.Double(0.51 * s, (opt < 0 ? 0.07 : 0.10) * s, 0.32 * s, 0.34 * s, 180, 180, Arc2D.CHORD);
                        g.setColor(lit ? YELLOW : opt < 0 ? BAR : EDGE); g.fill(glass);
                        g.setColor(Color.BLACK); g.setStroke(new BasicStroke(t, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(glass);
                    }
                }
            });
        }
    };

    static Stroke postStroke(int s) { return new BasicStroke((float) Math.max(2, s * 0.07), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND); }

    /** Glass of a lamp post: black when off, today's yellow when lit, outlined black. */
    static void lampGlass(Graphics2D g, int s, Shape glass, boolean lit)
    {
        g.setColor(lit ? YELLOW : Color.BLACK); g.fill(glass);
        g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) lampT(s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(glass);
    }

    /** A foot from x0 to x1 and a straight centered post up to top (fractions of s); leaves the color black. */
    static void postFoot(Graphics2D g, int s, double x0, double x1, double top)
    {
        g.setColor(Color.BLACK);
        g.fill(new Rectangle2D.Double(x0 * s, 0.86 * s, (x1 - x0) * s, 0.07 * s));
        g.setStroke(postStroke(s));
        g.draw(new Line2D.Double(0.5 * s, 0.87 * s, 0.5 * s, top * s));
    }

    /** FR-232 D309 (sheet I): lamp post variants 7 to 12, each beside today's bulb and design 6. */
    static void lampPosts() throws IOException
    {
        int gap = 8, left = 190, rowH = 120 + 26, sizesW = 0;
        for (int sz : SIZES) sizesW += sz + gap;
        int groupW = 3 * sizesW + 2 * 16;
        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        String[] best = System.getProperty("best", "8,7").split(",");
        int cols = reg.x1 - reg.x0 + 1, rws = reg.y1 - reg.y0 + 1;
        int W = Math.max(left + 2 * groupW + 30 + 20, 20 + 4 * (cols * 60 + 20));
        Sheet sh = new Sheet("I", "Lamp post variants (D309); today's bulb and design 6 first in each block", W, 70 + 18 + 6 * rowH + 2 * (2 * (18 + rws * 30 + 18)) + 2 * (2 * (18 + rws * 60 + 18)) + 200);
        int y = 66;
        for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            sh.label(x, y + 10, (st == 0 ? "normal (off)" : "active (lit)") + ": today, design 6, then the variant; 30/46/60/120 each");
        y += 18;
        for (int d = 7; d <= 12; d++)
        {
            sh.label(20, y + 66, d + ".");
            String[] words = LAMP_NAMES[d].split(", ");
            sh.small(42, y + 66, words[0] + ",");
            sh.small(42, y + 82, words[1]);
            for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            {
                int xx = x;
                for (int pass = 0; pass < 3; pass++, xx += 16)
                    for (int sz : SIZES)
                    {
                        BufferedImage im = pass == 0 ? today(st == 0 ? "lamp" : "lamp_active", sz, 0) : LAMP.draw("lamp", sz, st, 0, pass == 1 ? 6 : d);
                        sh.tile(im, xx, y + (120 - sz), 1);
                        sh.tiny(xx, y + 132, sz == 30 ? (pass == 0 ? "today" : pass == 1 ? "6" : "" + d) : sz + " px");
                        xx += sz + gap;
                    }
            }
            y += rowH;
        }
        List<Map<String, Object>> page = load(reg.file);
        for (int s : new int[]{30, 60})
            for (int lit = 0; lit < 2; lit++)
            {
                FORCE_LAMP = lit;
                sh.label(20, y + 14, "Among neighbors at " + s + " px, lamp " + (lit == 0 ? "off" : "lit") + ": " + reg.note);
                y += 18;
                int x = 20;
                for (int r = 0; r < 4; r++)
                {
                    int opt = r == 0 ? 0 : r == 1 ? 6 : Integer.parseInt(best[r - 2].trim());
                    sh.small(x, y + 12, r == 0 ? "Today" : "Design " + opt + ": " + LAMP_NAMES[opt]);
                    sh.tile(context(page, reg, s, LAMP, opt), x, y + 18, 1);
                    x += cols * s + 20;
                }
                y += 18 + rws * s + 18;
            }
        FORCE_LAMP = -1;
        sh.crop(y + 10);
        sh.save("fr232-I-lamp-posts.png");
    }

    // ---------------------------------------------------------------- FR-232 D310: European lamps (sheets J and K)

    static Stroke armStroke(int s) { return new BasicStroke((float) Math.max(1.5, s * 0.05), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND); }

    /** A shape given in fractions of the square, scaled to s. */
    static Shape u(int s, Shape unit) { return AffineTransform.getScaleInstance(s, s).createTransformedShape(unit); }

    /** A path in fractions of s: x, y, then 'L' x y, 'Q' cx cy x y, 'C' c1x c1y c2x c2y x y, 'Z'. */
    static Shape u(int s, Object... p)
    {
        Path2D.Double path = new Path2D.Double();
        path.moveTo(n(p[0]) * s, n(p[1]) * s);
        for (int i = 2; i < p.length; )
        {
            char op = (Character) p[i++];
            if (op == 'L') { path.lineTo(n(p[i]) * s, n(p[i + 1]) * s); i += 2; }
            else if (op == 'Q') { path.quadTo(n(p[i]) * s, n(p[i + 1]) * s, n(p[i + 2]) * s, n(p[i + 3]) * s); i += 4; }
            else if (op == 'C') { path.curveTo(n(p[i]) * s, n(p[i + 1]) * s, n(p[i + 2]) * s, n(p[i + 3]) * s, n(p[i + 4]) * s, n(p[i + 5]) * s); i += 6; }
            else path.closePath();
        }
        return path;
    }

    static double n(Object o) { return ((Number) o).doubleValue(); }

    /** A black shade over the glass, with a thin white gap so off glass and shade stay two shapes. */
    static void shade(Graphics2D g, int s, Shape sh)
    {
        g.setColor(Color.WHITE); g.setStroke(new BasicStroke((float) (2 * lampT(s)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(sh);
        g.setColor(Color.BLACK); g.fill(sh);
    }

    /** Glass set inside a black frame, with a thin white gap around it. */
    static void gapGlass(Graphics2D g, int s, Shape glass, boolean lit)
    {
        g.setColor(Color.WHITE); g.setStroke(new BasicStroke((float) (3 * lampT(s)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(glass);
        lampGlass(g, s, glass, lit);
    }

    /** A foot from x0 to x1 and the mast or arm path, black. */
    static void mast(Graphics2D g, int s, double x0, double x1, Shape path)
    {
        g.setColor(Color.BLACK);
        g.fill(new Rectangle2D.Double(x0 * s, 0.86 * s, (x1 - x0) * s, 0.07 * s));
        g.setStroke(postStroke(s)); g.draw(path);
    }

    /** A hanging lantern centered at cx whose roof starts at top: roof, glass narrowing downward, bottom piece. */
    static void lantern(Graphics2D g, int s, double cx, double top, boolean lit)
    {
        lampGlass(g, s, poly(s, cx - 0.20, top + 0.09, cx + 0.20, top + 0.09, cx + 0.13, top + 0.41, cx - 0.13, top + 0.41), lit);
        shade(g, s, poly(s, cx - 0.25, top + 0.10, cx + 0.25, top + 0.10, cx + 0.09, top, cx - 0.09, top));
        shade(g, s, poly(s, cx - 0.13, top + 0.41, cx + 0.13, top + 0.41, cx + 0.05, top + 0.48, cx - 0.05, top + 0.48));
    }

    /** Pixels of today's yellow in the lit 30 px square. */
    static int litPixels(int d)
    {
        BufferedImage im = LAMP.draw("lamp", 30, 1, 0, d);
        int n = 0;
        for (int y = 0; y < 30; y++)
            for (int x = 0; x < 30; x++)
            {
                int c = im.getRGB(x, y);
                if ((c >>> 24) > 200 && ((c >> 16) & 255) > 200 && ((c >> 8) & 255) > 200 && (c & 255) < 100) n++;
            }
        return n;
    }

    /** FR-232 D310: European lamps 13 to 22 beside design 6 (sheet J), 30 px at 3x and page 1 Main strips (sheet K). */
    static void europeanLamps() throws IOException
    {
        int gap = 8, left = 210, rowH = 120 + 26, sizesW = 0, first = 13, last = 22;
        for (int sz : SIZES) sizesW += sz + gap;
        int groupW = 2 * sizesW + 16;
        Sheet sh = new Sheet("J", "European lamps (D310); design 6 first in each block", left + 2 * groupW + 30 + 20, 70 + 18 + (last - first + 1) * rowH + 40);
        int y = 66;
        for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            sh.label(x, y + 10, (st == 0 ? "normal (off)" : "active (lit)") + ": design 6, then the new design; 30/46/60/120 each");
        y += 18;
        int six = litPixels(6);
        for (int d = first; d <= last; d++)
        {
            String[] words = LAMP_NAMES[d].split(", ");
            sh.label(20, y + 50, d + ".");
            sh.small(46, y + 50, words[0] + ",");
            sh.small(46, y + 66, words[1]);
            sh.tiny(46, y + 86, "lit at 30 px: " + litPixels(d) + " yellow px (6: " + six + ")");
            for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            {
                int xx = x;
                for (int pass = 0; pass < 2; pass++, xx += 16)
                    for (int sz : SIZES)
                    {
                        sh.tile(LAMP.draw("lamp", sz, st, 0, pass == 0 ? 6 : d), xx, y + (120 - sz), 1);
                        sh.tiny(xx, y + 132, sz == 30 ? (pass == 0 ? "6" : "" + d) : sz + " px");
                        xx += sz + gap;
                    }
            }
            y += rowH;
        }
        sh.crop(y + 10);
        sh.save("fr232-J-european-lamps.png");

        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        String[] best = System.getProperty("best", "19,14,15").split(",");
        int cols = reg.x1 - reg.x0 + 1, rws = reg.y1 - reg.y0 + 1;
        Sheet k = new Sheet("K", "European lamps (D310): 30 px at 3x, and among neighbors on page 1 Main", 20 + 4 * (cols * 60 + 20), 3000);
        y = 66;
        k.label(20, y + 10, "Each design's 30 px square drawn 3x larger (nearest neighbor), off then lit");
        y += 20;
        for (int i = 0, x = 20, d = 6; d <= last; i++, d = d == 6 ? first : d + 1)
        {
            if (x + 184 > 20 + 6 * 208) { x = 20; y += 90 + 34; }
            k.small(x, y + 12, d == 6 ? "6 (today's pick)" : d + ". " + LAMP_NAMES[d].split(", ")[0]);
            for (int st = 0; st < 2; st++) k.tile(LAMP.draw("lamp", 30, st, 0, d), x + st * 94, y + 18, 3);
            x += 208;
        }
        y += 90 + 40;
        List<Map<String, Object>> page = load(reg.file);
        for (int s : new int[]{30, 60})
            for (int lit = 0; lit < 2; lit++)
            {
                FORCE_LAMP = lit;
                k.label(20, y + 14, "Among neighbors at " + s + " px, lamp " + (lit == 0 ? "off" : "lit") + ": " + reg.note);
                y += 18;
                int x = 20;
                for (int r = 0; r < 4; r++)
                {
                    int opt = r == 0 ? 6 : Integer.parseInt(best[r - 1].trim());
                    k.small(x, y + 12, "Design " + opt + ": " + (s == 30 ? LAMP_NAMES[opt].split(", ")[0] : LAMP_NAMES[opt]));
                    k.tile(context(page, reg, s, LAMP, opt), x, y + 18, 1);
                    x += cols * s + 20;
                }
                y += 18 + rws * s + 18;
            }
        FORCE_LAMP = -1;
        k.crop(y + 10);
        k.save("fr232-K-european-lamps-strips.png");
    }

    // ---------------------------------------------------------------- FR-232: a lamp modeled on Adam's photo (sheets L and M)

    /** What photoLamp draws: 0 everything, 1 the rays only (edge check), 2 everything but the rays. */
    static int LAMP_PART = 0;

    /** Variants 23 to 28: tilt (degrees), neck end x and y, head length, cap and glass height, then disc, thick lower mast, mirrored;
     *  rows with three more (29 on): gray glass and no gap, bowl glass, rays in two lengths. */
    static final double[][] PHOTO = {
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 0, 0},
        {0, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 0, 0},
        {5, 0.73, 0.34, 0.52, 0.09, 0.22, 1, 0, 0},
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 0, 1},
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 0, 0, 0},
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 1, 0},
        {5, 0.73, 0.34, 0.52, 0.09, 0.22, 1, 0, 0, 1, 0, 0},
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 1, 0, 1, 0, 0},
        {5, 0.73, 0.34, 0.52, 0.05, 0.25, 1, 0, 0, 1, 0, 0},
        {5, 0.73, 0.30, 0.52, 0.07, 0.24, 1, 0, 0, 1, 1, 0},
        {5, 0.73, 0.34, 0.52, 0.09, 0.22, 1, 0, 0, 1, 0, 1},
        {10, 0.71, 0.20, 0.48, 0.07, 0.17, 1, 1, 1, 1, 0, 0}, // 39: 30 mirrored
        {10, 0.71, 0.20, 0.60, 0.07, 0.17, 1, 1, 1, 1, 0, 0}, // 42, 43: 39 with a longer head
        {10, 0.71, 0.20, 0.60, 0.07, 0.17, 1, 1, 1, 1, 0, 0},
        {10, 0.71, 0.20, 0.60, 0.07, 0.17, 1, 1, 1, 1, 0, 0}, // 44, 45: 42's lamp with rays along the glass
        {10, 0.71, 0.20, 0.60, 0.07, 0.17, 1, 1, 1, 1, 0, 0}};

    /** The photo's lamp: base disc, mast, a gooseneck into a long flat head held at its end, the glass under it, rays when lit. */
    static void photoLamp(Graphics2D g, int s, int opt, boolean lit)
    {
        double[] p = PHOTO[opt == 39 ? 11 : opt >= 42 ? opt - 30 : opt - 23];
        double th = Math.toRadians(p[0]), ax = p[1], ay = p[2], L = p[3], ch = p[4], gh = p[5];
        if (p[8] == 1) { g.translate(s, 0); g.scale(-1, 1); }
        AffineTransform head = AffineTransform.getScaleInstance(s, s);
        head.translate(ax, ay); head.rotate(th);
        boolean gray = p.length > 9, bowl = gray && p[10] == 1, two = gray && p[11] == 1;
        double gx0 = -L + 0.03, gx1 = gray ? -0.05 : -0.09, gy0 = ch / 2 + (gray ? -0.01 : 0.025), w = gx1 - gx0;
        Shape glass = head.createTransformedShape(bowl ? new Arc2D.Double(gx0, gy0 - gh, w, 2 * gh, 180, 180, Arc2D.CHORD) : new RoundRectangle2D.Double(gx0, gy0, w, gh, 0.06, 0.06));
        if (LAMP_PART != 1)
        {
            double mx = ax + 0.11 * Math.cos(th), my = ay + 0.11 * Math.sin(th);
            Shape cap = head.createTransformedShape(new RoundRectangle2D.Double(-L, -ch / 2, L + 0.03, ch, ch, ch));
            if (gray) { grayGlass(g, s, glass, lit); g.fill(cap); }
            else { lampGlass(g, s, glass, lit); shade(g, s, cap); }
            g.setStroke(postStroke(s));
            g.draw(u(s, mx, p[7] == 1 ? 0.55 : 0.885, 'L', mx, my + 0.12, 'Q', mx, my, ax, ay));
            if (p[7] == 1) g.fill(poly(s, mx - 0.055, 0.885, mx + 0.055, 0.885, mx + 0.04, 0.50, mx - 0.04, 0.50));
            if (p[6] == 1) g.fill(u(s, new Ellipse2D.Double(mx - 0.13, 0.83, 0.26, 0.10)));
        }
        if (lit && LAMP_PART != 2 && opt >= 44) // D319: four plain rays spaced along the glass, fanned out (44) or straight down (45)
        {
            g.setColor(RAY); g.setStroke(new BasicStroke((float) Math.max(2.2, 0.05 * s), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            for (int i = 0; i < 4; i++)
            {
                double x = gx0 + w * (i + 0.5) / 4, y = gy0 + gh + 0.07, an = Math.toRadians(opt == 44 ? 105 - 10 * i : 90);
                g.draw(head.createTransformedShape(new Line2D.Double(x, y, x + 0.14 * Math.cos(an), y + 0.14 * Math.sin(an))));
            }
        }
        else if (lit && LAMP_PART != 2)
            // a box glass fans from the middle of its free end (every ray the same gap from the glass), measured from level, not the tilt
            thinRays(g, s, head, bowl ? gx0 + w / 2 : gx0 + gh / 2, bowl ? gy0 : gy0 + gh / 2, bowl ? w / 2 : gh / 2, bowl ? gh : gh / 2, !bowl, 0.08, two ? 0.045 : 0.08,
                java.util.Arrays.stream(opt == 42 ? new double[]{120, 90, 60} : opt == 43 ? new double[]{120, 100, 80, 60} : new double[]{180, 150, 120, 90, 60}).map(x -> x - p[0]).toArray());
    }

    /** D319's rays: a yellow a little deeper than today's, which fades into white without a black edge. */
    static final Color RAY = new Color(0xff, 0xcc, 0x00);

    /** Glass that is gray when off and today's yellow when lit, outlined black; leaves the color black. */
    static void grayGlass(Graphics2D g, int s, Shape glass, boolean lit)
    {
        g.setColor(lit ? YELLOW : BAR); g.fill(glass);
        g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) lampT(s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)); g.draw(glass);
    }

    /** Design 14 steps 35 to 38, then 40 and 41: post x, curve start y, arc top y, bell center x, bell top y, mouth half width, bell height, bulb width, bulb height. */
    static final double[][] BELL = {
        {0.19, 0.28, 0.00, 0.67, 0.15, 0.32, 0.26, 0.44, 0.38},
        {0.22, 0.26, 0.02, 0.66, 0.20, 0.25, 0.20, 0.44, 0.37},
        {0.24, 0.24, 0.03, 0.64, 0.24, 0.20, 0.16, 0.35, 0.26},
        {0.26, 0.22, 0.04, 0.62, 0.28, 0.16, 0.13, 0.28, 0.21},
        {0.28, 0.22, 0.03, 0.64, 0.20, 0.25, 0.17, 0.36, 0.25},
        {0.30, 0.20, 0.04, 0.62, 0.22, 0.21, 0.14, 0.30, 0.21}}; // 40, 41: taller mast against the light

    /** Gooseneck post, enamel bell and a gray bulb that turns yellow when lit; the neck runs into the bell; thin rays when lit. */
    static void bellLamp(Graphics2D g, int s, int opt, boolean lit)
    {
        double[] p = BELL[opt < 40 ? opt - 35 : opt - 36];
        double px = p[0], bx = p[3], bt = p[4], hw = p[5], bm = bt + p[6], ht = 0.19 * hw, bw = p[7], bh = p[8], by = bm - 0.25 * bh;
        if (LAMP_PART != 1)
        {
            grayGlass(g, s, u(s, new Ellipse2D.Double(bx - bw / 2, by, bw, bh)), lit);
            g.fill(u(s, bx - ht, bt, 'L', bx + ht, bt, 'Q', bx + 1.5 * ht, bt + 0.7 * p[6], bx + hw, bm, 'L', bx - hw, bm, 'Q', bx - 1.5 * ht, bt + 0.7 * p[6], bx - ht, bt, 'Z'));
            mast(g, s, px - 0.13, px + 0.13, u(s, px, 0.87, 'L', px, p[1], 'C', px, p[2], bx, p[2], bx, bt + 0.02));
        }
        if (lit && LAMP_PART != 2) thinRays(g, s, AffineTransform.getScaleInstance(s, s), bx, by + bh / 2, bw / 2, bh / 2, false, 0.07, 0.07,
            opt <= 36 ? new double[]{45, 75, 105, 135, 165} : new double[]{15, 52.5, 90, 127.5, 165});
    }

    /** Fewest pixels between the rays of the lit square and its edge (rays drawn alone). */
    static int rayClearance(int d, int s)
    {
        LAMP_PART = 1;
        BufferedImage im = LAMP.draw("lamp", s, 1, 0, d);
        LAMP_PART = 0;
        int m = s;
        for (int y = 0; y < s; y++)
            for (int x = 0; x < s; x++)
                if ((im.getRGB(x, y) >>> 24) > 16) m = Math.min(m, Math.min(Math.min(x, y), Math.min(s - 1 - x, s - 1 - y)));
        return m;
    }

    /** FR-232: the photo lamp's variants (sheet L), their 30 px at 3x and page 1 Main strips (sheet M). */
    static void photoLamps() throws IOException
    {
        Sheet l = new Sheet("L", "Lamp modeled on Adam's photo; designs 6 and 14 first in each block", 250 + 2 * photoGroupW() + 50, 1100);
        l.crop(photoRows(l, 66, 23, 24, 25, 26, 27, 28) + 10);
        l.save("fr232-L-photo-lamp.png");
        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        String[] best = System.getProperty("best", "25,28").split(",");
        Sheet m = new Sheet("M", "Lamp modeled on Adam's photo: 30 px at 3x, and among neighbors on page 1 Main", Math.max(20 + 8 * 208, 20 + 3 * (7 * 60 + 20)), 3000);
        m.crop(photoStrips(m, 66, reg, new int[]{6, 14, 23, 24, 25, 26, 27, 28}, new int[]{14, Integer.parseInt(best[0].trim()), Integer.parseInt(best[1].trim())}, 0, 1) + 10);
        m.save("fr232-M-photo-lamp-strips.png");
    }

    /** FR-232: gray glass, no gap and thin rays: photo lamp variants (sheet N) and design 14 steps (sheet O). */
    static void photoRays() throws IOException
    {
        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        int w = 250 + 2 * photoGroupW() + 50;
        String[] b = System.getProperty("best", "29,31").split(","), c = System.getProperty("best14", "36,37").split(",");
        Sheet n = new Sheet("N", "Photo lamp: gray glass when off, no gap at the neck, thin rays when lit; designs 6 and 14 first in each block", w, 3000);
        int y = photoRows(n, 66, 29, 30, 31, 32, 33, 34);
        n.crop(photoStrips(n, y, reg, new int[]{6, 14, 29, 30, 31, 32, 33, 34}, new int[]{34, Integer.parseInt(b[0].trim()), Integer.parseInt(b[1].trim())}, 0, 1) + 10);
        n.save("fr232-N-photo-lamp-gray.png");
        Sheet o = new Sheet("O", "Design 14 toward real proportions: gray bulb when off, no gap at the neck, thin rays when lit", w, 3000);
        y = photoRows(o, 66, 35, 36, 37, 38);
        o.crop(photoStrips(o, y, reg, new int[]{14, 35, 36, 37, 38}, new int[]{14, Integer.parseInt(c[0].trim()), Integer.parseInt(c[1].trim())}, 0, 1) + 10);
        o.save("fr232-O-bell-lamp-gray.png");
    }

    /** FR-232 D313/D314: sign-off sheets P (39, backups 40 and 41), Q (42 and 43) and R (44 and 45). */
    static void signOff() throws IOException
    {
        signSheet("P", "Lamp for sign-off: design 39 (design 30 facing right)", "fr232-P-lamp-signoff.png", new int[]{39}, 40, 41);
        signSheet("Q", "Lamp for sign-off: designs 42 and 43 (39 with 3 or 4 rays, the head nearer the edge)", "fr232-Q-lamp-signoff.png", new int[]{42, 43});
        signSheet("R", "Lamp for sign-off: designs 44 and 45 (42 with four plain rays along the glass)", "fr232-R-lamp-signoff.png", new int[]{44, 45});
    }

    /** One column per design: off and lit at 30 to 120 px, the 30 px square at 3x, page 1 Main at 30 and 60 px; backups below. */
    static void signSheet(String letter, String title, String file, int[] designs, int... backups) throws IOException
    {
        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        int rws = reg.y1 - reg.y0 + 1, col = (reg.x1 - reg.x0 + 1) * 60 + 30, y = 66;
        Sheet p = new Sheet(letter, title, 20 + Math.max(2, designs.length) * col + 10, 3000);
        for (int i = 0; i < designs.length; i++)
        {
            p.label(20 + i * col, y + 10, "Design " + designs[i] + ": " + LAMP_NAMES[designs[i]].split(", ", 2)[1]);
            p.tiny(20 + i * col, y + 26, signNote(designs[i], 30, 46, 60, 90, 120));
        }
        y += 32;
        for (int st = 0; st < 2; st++, y += 160)
            for (int i = 0; i < designs.length; i++)
            {
                int x = 20 + i * col;
                p.small(x, y + 12, (st == 0 ? "Off" : "Lit") + " at 30, 46, 60, 90 and 120 px");
                for (int sz : new int[]{30, 46, 60, 90, 120}) { p.tile(LAMP.draw("lamp", sz, st, 0, designs[i]), x, y + 18 + 120 - sz, 1); x += sz + 16; }
            }
        for (int i = 0; i < designs.length; i++)
        {
            p.small(20 + i * col, y + 12, "The 30 px square at 3x (nearest neighbor), off and lit");
            for (int st = 0; st < 2; st++) p.tile(LAMP.draw("lamp", 30, st, 0, designs[i]), 20 + i * col + st * 104, y + 18, 3);
        }
        y += 18 + 90 + 20;
        List<Map<String, Object>> page = load(reg.file);
        for (int s : new int[]{30, 60})
            for (int lit = 0; lit < 2; lit++, y += 18 + rws * s + 18)
            {
                FORCE_LAMP = lit;
                for (int i = 0; i < designs.length; i++)
                {
                    p.small(20 + i * col, y + 12, "Among neighbors at " + s + " px, lamp " + (lit == 0 ? "off" : "lit") + ": " + reg.note);
                    p.tile(context(page, reg, s, LAMP, designs[i]), 20 + i * col, y + 18, 1);
                }
            }
        FORCE_LAMP = -1;
        if (backups.length > 0) { p.label(20, y + 20, "Backup: design 14 with the new rules and a taller mast against the light (off, then lit; 30, 60, 120 px)"); y += 30; }
        for (int d : backups)
        {
            p.small(20, y + 14, d + ". " + LAMP_NAMES[d].split(", ", 2)[1] + ": " + signNote(d, 30, 60, 120));
            for (int st = 0, x = 20; st < 2; st++, x = 20 + col)
                for (int sz : new int[]{30, 60, 120}) { p.tile(LAMP.draw("lamp", sz, st, 0, d), x, y + 20 + 120 - sz, 1); x += sz + 16; }
            y += 150;
        }
        p.crop(y + 10);
        p.save(file);
    }

    /** Lit yellow at 30 px (glass and rays) and the rays' least distance from the edge over the sizes. */
    static String signNote(int d, int... sizes)
    {
        LAMP_PART = 2;
        int glass = litPixels(d);
        LAMP_PART = 0;
        int all = litPixels(d), edge = 999;
        for (int sz : sizes) edge = Math.min(edge, rayClearance(d, sz));
        System.out.println(d + ": " + all + " yellow px at 30 (glass " + glass + "), rays at least " + edge + " px from the edge");
        return "lit at 30 px " + all + " yellow px (glass " + glass + ", rays " + (all - glass) + "); rays at least " + edge + " px from the edge";
    }

    static int photoGroupW() { int w = 0; for (int sz : SIZES) w += sz + 8; return 3 * w + 2 * 16; }

    /** Rows of design 6, design 14 and each design at 30/46/60/120, off then lit, with its lit yellow count; returns the next y. */
    static int photoRows(Sheet sh, int y, int... designs)
    {
        int left = 250, groupW = photoGroupW();
        for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            sh.label(x, y + 10, (st == 0 ? "normal (off)" : "active (lit)") + ": design 6, design 14, then the variant; 30/46/60/120 each");
        y += 18;
        for (int d : designs)
        {
            String[] words = LAMP_NAMES[d].split(", ", 2);
            LAMP_PART = 2;
            int glass = litPixels(d);
            LAMP_PART = 0;
            int all = litPixels(d);
            for (int sz : SIZES) System.out.println(d + " at " + sz + ": rays clear the edge by " + rayClearance(d, sz) + " px");
            System.out.println(d + ": " + all + " yellow px at 30 (glass " + glass + ")");
            sh.label(20, y + 40, d + ".");
            sh.small(46, y + 40, words[0] + ",");
            sh.small(46, y + 56, words[1]);
            sh.tiny(46, y + 76, "lit at 30 px: " + all + " yellow px");
            sh.tiny(46, y + 90, "glass " + glass + ", rays " + (all - glass) + " (6: " + litPixels(6) + ", 14: " + litPixels(14) + ")");
            sh.tiny(46, y + 104, "rays " + rayClearance(d, 30) + " px from the edge at 30 px");
            for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            {
                int xx = x;
                for (int pass = 0; pass < 3; pass++, xx += 16)
                    for (int sz : SIZES)
                    {
                        sh.tile(LAMP.draw("lamp", sz, st, 0, pass == 0 ? 6 : pass == 1 ? 14 : d), xx, y + (120 - sz), 1);
                        sh.tiny(xx, y + 132, sz == 30 ? (pass == 0 ? "6" : pass == 1 ? "14" : "" + d) : sz + " px");
                        xx += sz + 8;
                    }
            }
            y += 146;
        }
        return y;
    }

    /** Each design's 30 px square at 3x (off, lit), then page 1 Main strips at 30 and 60 px in the given lamp states; returns the next y. */
    static int photoStrips(Sheet sh, int y, Region reg, int[] big, int[] strips, int... states) throws IOException
    {
        int cols = reg.x1 - reg.x0 + 1, rws = reg.y1 - reg.y0 + 1, x = 20;
        sh.label(20, y + 10, "Each design's 30 px square drawn 3x larger (nearest neighbor), off then lit");
        y += 20;
        for (int d : big)
        {
            sh.small(x, y + 12, d + ". " + (d < 23 ? LAMP_NAMES[d].split(", ")[0] : LAMP_NAMES[d].split(", ", 2)[1]));
            for (int st = 0; st < 2; st++) sh.tile(LAMP.draw("lamp", 30, st, 0, d), x + st * 94, y + 18, 3);
            x += 208;
        }
        y += 90 + 40;
        List<Map<String, Object>> page = load(reg.file);
        for (int s : new int[]{30, 60})
            for (int lit : states)
            {
                FORCE_LAMP = lit;
                sh.label(20, y + 14, "Among neighbors at " + s + " px, lamp " + (lit == 0 ? "off" : "lit") + ": " + reg.note);
                y += 18;
                x = 20;
                for (int opt : strips)
                {
                    sh.small(x, y + 12, "Design " + opt + (s == 30 ? "" : ": " + LAMP_NAMES[opt]));
                    sh.tile(context(page, reg, s, LAMP, opt), x, y + 18, 1);
                    x += cols * s + 20;
                }
                y += 18 + rws * s + 18;
            }
        FORCE_LAMP = -1;
        return y;
    }

    /** Thin tapered rays (yellow, thin black edge; lengths alternate len, len2) at the given angles around a glass of half sizes a, b at cx, cy, a gap beyond it. */
    static void thinRays(Graphics2D g, int s, AffineTransform at, double cx, double cy, double a, double b, boolean box, double len, double len2, double... deg)
    {
        double A = a + 0.07, B = b + 0.07, w1 = Math.max(1.6, 0.03 * s) / s, w0 = 0.35 * w1;
        List<Shape> rays = new ArrayList<>();
        for (int i = 0; i < deg.length; i++)
        {
            double d = deg[i], l = i % 2 == 0 ? len : len2, c = Math.cos(Math.toRadians(d)), n = Math.sin(Math.toRadians(d));
            double r = box ? Math.min(A / Math.max(1e-9, Math.abs(c)), B / Math.max(1e-9, Math.abs(n))) : 1 / Math.sqrt(c * c / (A * A) + n * n / (B * B));
            double x0 = cx + r * c, y0 = cy + r * n, x1 = x0 + l * c, y1 = y0 + l * n;
            rays.add(at.createTransformedShape(poly(1, x0 - n * w0 / 2, y0 + c * w0 / 2, x1 - n * w1 / 2, y1 + c * w1 / 2, x1 + n * w1 / 2, y1 - c * w1 / 2, x0 + n * w0 / 2, y0 - c * w0 / 2)));
        }
        g.setColor(Color.BLACK); g.setStroke(new BasicStroke((float) Math.max(0.8, s / 80.0), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (Shape r : rays) g.draw(r);
        g.setColor(YELLOW);
        for (Shape r : rays) g.fill(r);
    }

    static void lamps() throws IOException
    {
        int gap = 8, left = 230, rowH = 120 + 26, sizesW = 0;
        for (int sz : SIZES) sizesW += sz + gap;
        int groupW = 2 * sizesW + 16;
        Region reg = new Region("live-snapshot/config/gleisbilder/1 - Main.cs2", 6, 8, 12, 11, "page 1 - Main, the lamp at 9/10");
        String[] best = System.getProperty("best", "3,2").split(",");
        int cols = reg.x1 - reg.x0 + 1, rws = reg.y1 - reg.y0 + 1;
        int W = Math.max(left + 2 * (groupW + 30), 20 + 3 * (cols * 60 + 20));
        Sheet sh = new Sheet("H", "Lamp: more designs (D301); today's bitmap first in each row", W, 70 + 18 + 6 * rowH + 2 * (40 + 2 * (18 + rws * 30 + 14)) + 2 * rws * 60 + 200);
        int y = 66;
        for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            sh.label(x, y + 10, (st == 0 ? "normal (off)" : "active (lit)") + ": today 30/46/60/120, then the design");
        y += 18;
        for (int d = 1; d <= 6; d++)
        {
            sh.label(20, y + 66, d + ".");
            sh.small(38, y + 66, LAMP_NAMES[d].split(": ")[0]);
            if (LAMP_NAMES[d].contains(": ")) sh.small(38, y + 82, LAMP_NAMES[d].split(": ")[1]);
            for (int st = 0, x = left; st < 2; st++, x += groupW + 30)
            {
                int xx = x;
                for (int pass = 0; pass < 2; pass++, xx += 16)
                    for (int sz : SIZES)
                    {
                        BufferedImage im = pass == 0 ? today(st == 0 ? "lamp" : "lamp_active", sz, 0) : LAMP.draw("lamp", sz, st, 0, d);
                        sh.tile(im, xx, y + (120 - sz), 1);
                        sh.tiny(xx, y + 132, pass == 0 && sz == 30 ? "today" : sz + " px");
                        xx += sz + gap;
                    }
            }
            y += rowH;
        }
        List<Map<String, Object>> page = load(reg.file);
        for (int s : new int[]{30, 60})
            for (int lit = 0; lit < 2; lit++)
            {
                FORCE_LAMP = lit;
                sh.label(20, y + 14, "Among neighbors at " + s + " px, lamp " + (lit == 0 ? "off" : "lit") + ": " + reg.note);
                y += 18;
                int x = 20;
                for (int r = 0; r < 3; r++)
                {
                    int opt = r == 0 ? 0 : Integer.parseInt(best[r - 1].trim());
                    sh.small(x, y + 12, r == 0 ? "Today" : "Design " + opt + ": " + LAMP_NAMES[opt].split(": ")[0]);
                    sh.tile(context(page, reg, s, LAMP, opt), x, y + 18, 1);
                    x += cols * s + 20;
                }
                y += 18 + rws * s + 18;
            }
        FORCE_LAMP = -1;
        sh.crop(y + 10);
        sh.save("fr232-H-lamps.png");
    }

    // ---------------------------------------------------------------- overview (scratch: to pick the context windows)

    static void overview() throws IOException
    {
        for (File f : new File(LAYOUTS, "live-snapshot/config/gleisbilder").listFiles())
        {
            if (!f.getName().endsWith(".cs2")) continue;
            List<Map<String, Object>> page = load("live-snapshot/config/gleisbilder/" + f.getName());
            int mx = 0, my = 0;
            for (Map<String, Object> e : page) { mx = Math.max(mx, (Integer) e.get("x")); my = Math.max(my, (Integer) e.get("y")); }
            Region r = new Region("", 0, 0, mx, my, "");
            BufferedImage im = context(page, r, 30, SWITCH, 0);
            BufferedImage b = new BufferedImage(im.getWidth() + 30, im.getHeight() + 30, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = b.createGraphics(); g.setColor(Color.WHITE); g.fillRect(0, 0, b.getWidth(), b.getHeight());
            g.drawImage(im, 30, 30, null); g.setColor(Color.RED); g.setFont(new Font("SansSerif", Font.PLAIN, 10));
            for (int x = 0; x <= mx; x++) g.drawString("" + x, 30 + x * 30 + 8, 12);
            for (int y = 0; y <= my; y++) g.drawString("" + y, 4, 30 + y * 30 + 18);
            g.setColor(new Color(255, 0, 0, 40));
            for (int x = 0; x <= mx + 1; x++) g.drawLine(30 + x * 30, 30, 30 + x * 30, b.getHeight());
            for (int y = 0; y <= my + 1; y++) g.drawLine(30, 30 + y * 30, b.getWidth(), 30 + y * 30);
            ImageIO.write(b, "png", new File(OUT, "overview-" + f.getName().charAt(0) + ".png"));
        }
    }

    // ---------------------------------------------------------------- sheet canvas with a letter badge

    static final class Sheet
    {
        BufferedImage img; Graphics2D g; String name;
        Sheet(String letter, String title, int w, int h)
        {
            img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            g = img.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(new Color(0xf2, 0xf2, 0xf2)); g.fillRect(0, 0, w, h);
            g.setColor(new Color(200, 30, 30)); g.fillOval(8, 8, 36, 36);
            g.setColor(Color.WHITE); g.setFont(new Font("SansSerif", Font.BOLD, 22));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(letter, 26 - fm.stringWidth(letter) / 2, 34);
            g.setColor(LABEL); g.setFont(new Font("SansSerif", Font.BOLD, 18)); g.drawString(title, 56, 33);
        }
        void label(int x, int y, String t) { g.setColor(LABEL); g.setFont(new Font("SansSerif", Font.BOLD, 13)); g.drawString(t, x, y); }
        void small(int x, int y, String t) { g.setColor(Color.DARK_GRAY); g.setFont(new Font("SansSerif", Font.PLAIN, 12)); g.drawString(t, x, y); }
        void tiny(int x, int y, String t) { g.setColor(Color.GRAY); g.setFont(new Font("SansSerif", Font.PLAIN, 10)); g.drawString(t, x, y); }
        void tile(BufferedImage t, int x, int y, int z)
        {
            g.setColor(Color.WHITE); g.fillRect(x, y, t.getWidth() * z, t.getHeight() * z);
            Object hint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(t, x, y, t.getWidth() * z, t.getHeight() * z, null);
            g.setColor(new Color(0xd0, 0xd0, 0xd0)); g.drawRect(x - 1, y - 1, t.getWidth() * z + 1, t.getHeight() * z + 1);
        }
        void crop(int h) { if (h < img.getHeight()) img = img.getSubimage(0, 0, img.getWidth(), h); }
        void save(String file) throws IOException { ImageIO.write(img, "png", new File(OUT, file)); }
    }
}
