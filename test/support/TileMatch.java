package support;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.traincontrol.gui.widgets.TileArt;

/**
 * Today's tile pictures, kept in test/fixtures/tiles, beside TileArt's drawing of the same square (FR-232): the ink
 * masks' IoU, and each color class's area and centroid with today's colors ruled (D303, D305); and a contact sheet of
 * the two side by side.  A pixel is ink of the class whose color it is nearest, white being no ink.  Not a test.
 */
public final class TileMatch
{
    public static final int[] SIZES = {30, 46, 60, 120};

    private static final String FOLDER = "test/fixtures/tiles/icons";

    private static final String[] STATES = {"", "_active", "_active2"};

    /** Today's colors that the one color rule changes: the 30 set's edge gray becomes the larger sets' (D303). */
    private static final int[][] RULED = {{0x333333, 0x666666}};

    private static final int WHITE = 0xffffff;

    /** Today's 46 is the 60 art scaled smooth: these kinds' classes at 46 are held against TileArt's 60 scaled so. */
    private static final List<String> SMOOTHED = Arrays.asList("tunnel", "end", "link", "s88", "s88_curve",
        "s88_double_curve", "turntable", "route");

    private TileMatch()
    {
    }

    /** The ink-mask IoU a square needs (D305). */
    public static double iouFloor(int size)
    {
        return size >= 60 ? 0.90 : 0.85;
    }

    /** The colors a kind is drawn in, ruled (D303): the classes its pixels are sorted into. */
    public static int[] palette(String kind)
    {
        switch (kind)
        {
            case "tunnel": return new int[] {0x000000, 0x666666, 0x999999, 0xeeeeee};
            case "link": return new int[] {0x000000, 0x666666, 0x787878};
            case "running_train": return new int[] {0x1a1c20};
            case "running_train_paused": return new int[] {0xa1a1a1};
            case "running_train_shape": return new int[] {0x000000};
            case "switch_left": case "switch_right": case "switch_y": case "threeway": case "crossswitch":
            case "custom_scissors": return new int[] {0x000000, 0x666666, 0x999999, 0xcccccc};
            case "s88": case "s88_curve": case "s88_double_curve":
                return new int[] {0x000000, 0x666666, 0x999999, 0xffff00, 0xe60000};
            case "signal": return new int[] {0x000000, 0x666666, 0x00ff00, 0xff0000};
            case "route": return new int[] {0x000000, 0xffff00};
            case "turntable": return new int[] {0x000000, 0x666666, 0x999999, 0xe6e6e6};
            default: return new int[] {0x000000, 0x666666, 0x999999};
        }
    }

    /** The picture file's name for a kind in a state. */
    public static String picture(String kind, int state)
    {
        return kind + STATES[state];
    }

    /** Today's picture of the square as LayoutDiagramComponent.getImage draws it (its set, scaled smooth, turned), on white. */
    public static BufferedImage today(String kind, int state, int orientation, int size) throws IOException
    {
        int set = size <= 30 ? 30 : size <= 60 ? 60 : 120;
        File file = new File(FOLDER + set + "/" + picture(kind, state) + (set == 120 ? ".png" : ".gif"));
        BufferedImage read = ImageIO.read(file);

        if (read == null) throw new IOException("cannot read " + file.getAbsolutePath());

        return asToday(read, set, orientation, size);
    }

    /** A picture of a set's size as getImage draws it at {@code size}: scaled smooth, turned, on white. */
    private static BufferedImage asToday(BufferedImage read, int set, int orientation, int size)
    {
        BufferedImage square = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = square.createGraphics();
        g.drawImage(size == set ? read : read.getScaledInstance(size, size, Image.SCALE_SMOOTH), 0, 0, null);
        g.dispose();

        if (orientation % 4 != 0)
        {
            AffineTransform t = new AffineTransform();
            t.rotate(Math.toRadians((4 - orientation % 4) * 90), size / 2.0, size / 2.0);
            square = new AffineTransformOp(t, AffineTransformOp.TYPE_BILINEAR).filter(square, null);
        }

        return onWhite(square, size);
    }

    /** TileArt's picture of the square, on white. */
    public static BufferedImage drawn(String kind, int state, int orientation, int size)
    {
        return onWhite(TileArt.image(kind, state, orientation, size), size);
    }

    private static BufferedImage onWhite(Image image, int size)
    {
        BufferedImage white = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = white.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, size, size);
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return white;
    }

    /** Each pixel's color, today's ruled to the one color rule (D303). */
    private static int[] colors(BufferedImage image, boolean ruled)
    {
        int size = image.getWidth();
        int[] out = new int[size * size];

        for (int i = 0; i < out.length; i++)
        {
            out[i] = image.getRGB(i % size, i / size) & WHITE;

            if (ruled) for (int[] rule : RULED) if (out[i] == rule[0]) out[i] = rule[1];
        }

        return out;
    }

    /** The index of the palette color nearest {@code rgb}, white being the last. */
    private static int nearest(int rgb, int[] palette)
    {
        int best = palette.length;

        for (int c = 0; c < palette.length; c++)
        {
            if (distance(rgb, palette[c]) < distance(rgb, best == palette.length ? WHITE : palette[best])) best = c;
        }

        return best;
    }

    private static double distance(int a, int b)
    {
        int dr = (a >> 16 & 255) - (b >> 16 & 255), dg = (a >> 8 & 255) - (b >> 8 & 255), db = (a & 255) - (b & 255);
        return Math.sqrt(dr * dr + dg * dg + db * db);
    }

    /** One square compared: the IoU, each class's areas and centroid shift, and what misses D305's bar. */
    public static final class Match
    {
        public final String kind;
        public final int state, orientation, size;
        public double iou;
        public final int[] palette, todayArea, drawnArea;
        public final double[] shift;
        public final List<String> misses = new ArrayList<>();

        public Match(String kind, int state, int orientation, int size)
        {
            this.kind = kind;
            this.state = state;
            this.orientation = orientation;
            this.size = size;
            palette = palette(kind);
            todayArea = new int[palette.length];
            drawnArea = new int[palette.length];
            shift = new double[palette.length];
        }

        /** Tab-separated: picture, turn, size, IoU, then per class color, today's area, drawn area, centroid shift. */
        public String line()
        {
            StringBuilder b = new StringBuilder(String.format("%s\t%d\t%d\t%.3f", picture(kind, state), orientation, size,
                iou));

            for (int c = 0; c < palette.length; c++)
            {
                b.append(String.format("\t%06x\t%d\t%d\t%.2f", palette[c], todayArea[c], drawnArea[c], shift[c]));
            }

            return b.toString();
        }
    }

    /** Per class, the color most of its pixels have exactly, or -1 if it has none. */
    private static int[] main(int[] rgb, int[] palette)
    {
        List<Map<Integer, Integer>> counts = new ArrayList<>();
        for (int c = 0; c <= palette.length; c++) counts.add(new HashMap<>());
        for (int each : rgb) counts.get(nearest(each, palette)).merge(each, 1, Integer::sum);
        int[] out = new int[palette.length];

        for (int c = 0; c < palette.length; c++)
        {
            out[c] = counts.get(c).entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse(-1);
        }

        return out;
    }

    /** Per class, white last: area and centroid x, y, each pixel in the class of the nearest color. */
    private static double[][] classes(int[] rgb, int size, int[] palette)
    {
        double[][] out = new double[palette.length + 1][3];

        for (int i = 0; i < rgb.length; i++)
        {
            double[] c = out[nearest(rgb[i], palette)];
            c[0]++;
            c[1] += i % size;
            c[2] += i / size;
        }

        for (double[] each : out) if (each[0] > 0) each[1] /= each[0];
        for (double[] each : out) if (each[0] > 0) each[2] /= each[0];
        return out;
    }

    /**
     * Compares one square: the ink masks' IoU at least {@code iouFloor}; each class within 15% of today's area with its
     * centroid within 1 px, unless both sides have it under 5% of today's ink (a fringe or a detail the IoU holds); and
     * a class whose pixels today are mostly its ruled color exactly (at 46, today's 60) drawn mostly in that color.
     */
    public static Match match(String kind, int state, int orientation, int size) throws IOException
    {
        BufferedImage drawn = drawn(kind, state, orientation, size);
        return compare(new Match(kind, state, orientation, size), today(kind, state, orientation, size), drawn,
            size == 46 && SMOOTHED.contains(kind) ? asToday(drawn(kind, state, 0, 60), 60, orientation, 46) : drawn,
            size == 46 ? today(kind, state, orientation, 60) : null);
    }

    /**
     * Compares two pictures of a square, each put on white, as {@code match} does: {@code held} is the drawn picture
     * whose classes are measured, {@code solid} today's whose main colors are held to, null for {@code today}.
     */
    public static Match compare(Match m, BufferedImage today, BufferedImage drawn, BufferedImage held,
        BufferedImage solid)
    {
        int size = m.size;
        int[] was = colors(onWhite(today, size), true);
        int[] now = colors(onWhite(drawn, size), false);
        int[] drawnColor = main(now, m.palette);
        int[] solidColor = main(solid == null ? was : colors(onWhite(solid, size), true), m.palette);
        int both = 0, either = 0, white = m.palette.length;

        for (int i = 0; i < was.length; i++)
        {
            boolean a = nearest(was[i], m.palette) != white, b = nearest(now[i], m.palette) != white;
            if (a && b) both++;
            if (a || b) either++;
        }

        m.iou = either == 0 ? 1 : (double) both / either;
        double[][] then = classes(was, size, m.palette), art = classes(colors(onWhite(held, size), false), size,
            m.palette);
        String where = picture(m.kind, m.state) + " turn " + m.orientation + " at " + size + ": ";

        if (m.iou < iouFloor(size)) m.misses.add(where + String.format("IoU %.3f", m.iou));

        for (int c = 0; c < white; c++)
        {
            int a = (int) then[c][0], b = (int) art[c][0];
            m.todayArea[c] = a;
            m.drawnArea[c] = b;
            m.shift[c] = a == 0 || b == 0 ? 0 : Math.hypot(then[c][1] - art[c][1], then[c][2] - art[c][2]);

            if (solidColor[c] == m.palette[c] && drawnColor[c] != solidColor[c])
            {
                m.misses.add(where + String.format("#%06x drawn mostly as #%06x", m.palette[c], drawnColor[c]));
            }

            if (a > 0 && b > 0 && Math.max(a, b) < 0.05 * (size * size - then[white][0])) continue;

            if (Math.abs(b - a) > 0.15 * a)
            {
                m.misses.add(where + String.format("#%06x covers %d px, today %d", m.palette[c], b, a));
            }

            if (m.shift[c] > 1) m.misses.add(where + String.format("#%06x moved %.2f px", m.palette[c], m.shift[c]));
        }

        return m;
    }

    /**
     * Writes a contact sheet for Adam: a row per picture, today's beside the drawn one at every size, then both at 60 in
     * the other three turns; a letter badge in the corner.
     */
    public static void sheet(File file, char letter, String title, List<String[]> rows) throws IOException
    {
        int label = 170, pad = 6, gap = 18, row = 120 + 2 * pad;
        int width = label + 2 * (30 + 46 + 60 + 120 + 3 * 60) + 8 * pad + 7 * gap, top = 60;
        BufferedImage sheet = new BufferedImage(width, top + rows.size() * row, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xdde3ee));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        g.setColor(new Color(0x1a3d8f));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
        g.drawString(title + ": today | drawn", 60, 22);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        String[] heads = {"30", "46", "60", "120", "60 turn 1", "60 turn 2", "60 turn 3"};
        int[] sizes = {30, 46, 60, 120, 60, 60, 60};

        for (int i = 0, x = label; i < heads.length; x += 2 * sizes[i] + pad + gap, i++) g.drawString(heads[i], x, top - 8);

        for (int r = 0; r < rows.size(); r++)
        {
            String kind = rows.get(r)[0];
            int state = Integer.parseInt(rows.get(r)[1]), y = top + r * row + pad;
            g.setColor(new Color(0x1a3d8f));
            g.drawString(picture(kind, state), 8, y + 60);

            for (int i = 0, x = label; i < sizes.length; x += 2 * sizes[i] + pad + gap, i++)
            {
                int turn = i < 4 ? 0 : i - 3;
                g.drawImage(today(kind, state, turn, sizes[i]), x, y, null);
                g.drawImage(drawn(kind, state, turn, sizes[i]), x + sizes[i] + pad, y, null);
            }
        }

        g.setColor(new Color(0x1a3d8f));
        g.fillOval(10, 6, 36, 36);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2));
        g.drawOval(10, 6, 36, 36);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.drawString(String.valueOf(letter), 21, 32);
        g.dispose();
        file.getParentFile().mkdirs();
        ImageIO.write(sheet, "png", file);
    }
}
