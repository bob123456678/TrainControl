package support;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntPredicate;
import javax.swing.Icon;

/**
 * Takes a picture of a tile, an icon or anything painted, and counts and measures in it.  What counts as a color stays
 * with the test that asks (`support.Rendered.isTrainOrange` is the shared orange).
 */
public final class Pixels
{
    private Pixels()
    {
    }

    /** How many pixels pass the test. */
    public static int count(BufferedImage image, IntPredicate which)
    {
        int found = 0;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                if (which.test(image.getRGB(x, y))) found++;
            }
        }

        return found;
    }

    /** How many pixels of `a` differ from the same pixel of `b`, over `a`'s size. */
    public static int differing(BufferedImage a, BufferedImage b)
    {
        int found = 0;

        for (int x = 0; x < a.getWidth(); x++)
        {
            for (int y = 0; y < a.getHeight(); y++)
            {
                if (a.getRGB(x, y) != b.getRGB(x, y)) found++;
            }
        }

        return found;
    }

    /**
     * How many pixels carry anything but the picture's background, its commonest color.  A wash paints every pixel and
     * a fade moves only those that were not background, so "the whole tile is marked" is counted against these.
     */
    public static int drawn(BufferedImage image)
    {
        Map<Integer, Integer> seen = colors(image, rgb -> true);

        return image.getWidth() * image.getHeight() - seen.getOrDefault(commonest(seen), 0);
    }

    /** Each color passing the test and how many pixels carry it, in the order met column by column. */
    public static Map<Integer, Integer> colors(BufferedImage image, IntPredicate which)
    {
        Map<Integer, Integer> seen = new LinkedHashMap<>();

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                if (which.test(image.getRGB(x, y))) seen.merge(image.getRGB(x, y), 1, Integer::sum);
            }
        }

        return seen;
    }

    /** The color most pixels carry, the brighter red where two carry as many; 0 when there is none. */
    public static int commonest(Map<Integer, Integer> colors)
    {
        int commonest = 0;
        int most = 0;

        for (Map.Entry<Integer, Integer> each : colors.entrySet())
        {
            if (each.getValue() > most || each.getValue() == most && each.getKey() > commonest)
            {
                commonest = each.getKey();
                most = each.getValue();
            }
        }

        return commonest;
    }

    /** The smallest rectangle holding every pixel that passes the test; null when none does. */
    public static Rectangle bounds(BufferedImage image, IntPredicate which)
    {
        Rectangle bounds = null;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                if (!which.test(image.getRGB(x, y))) continue;

                Rectangle pixel = new Rectangle(x, y, 1, 1);

                bounds = bounds == null ? pixel : bounds.union(pixel);
            }
        }

        return bounds;
    }

    /** Whether each of two colors' red, green and blue are at most this many levels apart. */
    public static boolean within(int one, int other, int levels)
    {
        return Math.abs((one >> 16 & 0xFF) - (other >> 16 & 0xFF)) <= levels
            && Math.abs((one >> 8 & 0xFF) - (other >> 8 & 0xFF)) <= levels
            && Math.abs((one & 0xFF) - (other & 0xFF)) <= levels;
    }

    /** Brightest minus darkest pixel, by the mean of its three channels: its own contrast, whatever the theme. */
    public static int contrast(BufferedImage image)
    {
        int darkest = 255;
        int lightest = 0;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++)
            {
                int rgb = image.getRGB(x, y);

                int shade = (((rgb >> 16) & 0xFF) + ((rgb >> 8) & 0xFF) + (rgb & 0xFF)) / 3;

                darkest = Math.min(darkest, shade);
                lightest = Math.max(lightest, shade);
            }
        }

        return lightest - darkest;
    }

    /**
     * Paints one tile on its own, on white, sized `size` square, as the diagram paints it (`Rendered.onWhite`).  Runs
     * on the event thread and waits.
     */
    public static BufferedImage paint(final Component tile, final int size) throws Exception
    {
        return on(Color.WHITE, tile, size, size);
    }

    /** A component's pixels as it paints now at its own size; on the event thread. */
    public static int[] asPainted(Component c)
    {
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();

        c.paint(g);
        g.dispose();

        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    /** An icon that asks nothing of the component it stands on, at its own size on nothing. */
    public static BufferedImage of(Icon icon)
    {
        return on(null, icon.getIconWidth(), icon.getIconHeight(), g -> icon.paintIcon(null, g, 0, 0));
    }

    /** A picture painted on this background, or on none at all (null). */
    public static BufferedImage on(Color background, int width, int height, Consumer<Graphics2D> painting)
    {
        BufferedImage image = new BufferedImage(width, height,
            background == null ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        try
        {
            if (background != null)
            {
                g.setColor(background);
                g.fillRect(0, 0, width, height);
            }

            painting.accept(g);
        }
        finally
        {
            g.dispose();
        }

        return image;
    }

    /** A component painted so at this size, on the event thread, as {@link Rendered#onWhite} paints it on white. */
    public static BufferedImage on(Color background, Component what, int width, int height)
    {
        return Components.onTheEventThread(() ->
        {
            what.setSize(width, height);

            return on(background, width, height, what::paint);
        });
    }
}
