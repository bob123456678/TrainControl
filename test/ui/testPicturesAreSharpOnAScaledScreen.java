package ui;

import com.formdev.flatlaf.FlatLaf;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.io.File;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileOverlay;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.StationCaption;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveFunctionsTab;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotivePlaceholder;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.gui.widgets.TabIcons;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.ImageUtil;
import org.traincontrol.util.SharpIcon;
import support.Components;
import support.Display;
import support.EditorWindow;
import support.LayoutSandbox;
import support.MainWindow;
import support.Pixels;
import support.ProgramConstants;
import support.Reflect;
import support.SandboxedWindow;
import support.TestStation;

/**
 * On a scaled screen (Java 9 and later at a Windows scale above 100%) the diagram's squares, the tab icons and the
 * locomotive and function pictures are drawn at the screen's real pixels from finer art, not stretched (MT-1053); at
 * scale 1, and so on Java 8, exactly as before.  Painted through a scaled Graphics2D, so no scaled screen is needed.
 */
public class testPicturesAreSharpOnAScaledScreen
{
    private static final int MEDIUM = ProgramConstants.integer(TrainControlUI.class, "MEDIUM_TILE_SIZE");

    private static final SandboxedWindow held = new SandboxedWindow();
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("a diagram square needs the window's picture loader");

        // Before the model: MarklinControlStation.init reads the layout preference too (OB-111)
        held.hold(LayoutSandbox.open());
        model = TestStation.simulatedInDebug();
        ui = held.openWindow(model);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            if (model != null) model.stop();
        }
        finally
        {
            held.close();
        }
    }

    /**
     * A Large square at twice the scale is the 120-pixel art and a Small one the 60-pixel art, pixel for pixel, turned
     * as the square is turned; not the square's own picture stretched.
     *
     * MUTATION: in `LayoutLabel.setImageOnEDT`, put back `ICONS.computeIfAbsent(img, ImageIcon::new)`.
     */
    @Test
    public void testASquareIsDrawnFromTheFinerArt() throws Exception
    {
        for (componentType kind : new componentType[] {componentType.STRAIGHT, componentType.SWITCH_LEFT,
            componentType.CURVE, componentType.SIGNAL})
        {
            for (int size : new int[] {30, 60})
            {
                for (int turn = 0; turn < 2; turn++)
                {
                    Icon square = square(kind, turn, size);
                    String name = new LayoutDiagramComponent(kind, 0, 0, 0, 0, 0, 0,
                        Accessory.accessoryDecoderType.MM2).getTypeName();
                    String file = size == 60 ? "icons120/" + name + ".png" : "icons60/" + name + ".gif";
                    BufferedImage art = turned(onClear(ImageIO.read(
                        TrainControlUI.class.getResource("resources/" + file))), turn);

                    assertEquals(differing(painted(square, 2), art), 0, kind + " at " + size + ", turned " + turn
                        + ", at twice the scale is not the art for twice its size");
                }
            }
        }
    }

    /**
     * At 125% a column of squares running down the page meets with no light line between them, at Small (squares 37.5
     * screen pixels apart) and at Large (75 pixels across, an odd number, so turning about a whole pixel shifts it).
     *
     * MUTATION: in `LayoutDiagramComponent.getImage`, turn about `getWidth(null)/2`; in `SharpIcon.paintIcon`, round
     * the edges with `Math.round` (red on Java 21, whose clip the edges follow), or round a tile's art down.
     */
    @Test
    public void testSquaresSideBySideMeet() throws Exception
    {
        for (int size : new int[] {30, 60})
        {
            BufferedImage column = run(square(componentType.STRAIGHT, 1, size), true, 1.25);
            List<Integer> light = new ArrayList<>();

            for (int y = 0; y < column.getHeight(); y++)
            {
                if ((column.getRGB(column.getWidth() / 2, y) & 0xff) > 200) light.add(y);
            }

            assertTrue(light.isEmpty(), "squares " + size + " across at 125% leave light rows in the track: " + light);
        }
    }

    /**
     * At 125% and 175% a run of straights, across the page and down it, draws the same track on either side of every
     * joint, though its squares cover a screen pixel more or less by where they lie: no edge lighter in every other
     * square.
     *
     * MUTATION: in `SharpIcon.paintIcon`, make a tile's art the pixels it covers (`width` by `height`).
     */
    @Test
    public void testARunOfStraightsLinesUp() throws Exception
    {
        for (double scale : new double[] {1.25, 1.75})
        {
            for (int size : new int[] {30, 46, 60})
            {
                for (int turn = 0; turn < 4; turn++)
                {
                    BufferedImage run = run(square(componentType.STRAIGHT, turn, size), turn % 2 == 1, scale);

                    for (int i = 1; i < 4; i++)
                    {
                        int joint = (int) Math.ceil(scale * size * i - 0.5);
                        List<Integer> differ = new ArrayList<>();

                        for (int across = 0; across < (int) (size * scale); across++)
                        {
                            if (turn % 2 == 1 ? run.getRGB(across, joint - 1) != run.getRGB(across, joint)
                                : run.getRGB(joint - 1, across) != run.getRGB(joint, across)) differ.add(across);
                        }

                        assertTrue(differ.isEmpty(), "straights " + size + " across, turned " + turn + ", at "
                            + scale + " differ across joint " + i + " at " + differ);
                    }
                }
            }
        }
    }

    /**
     * A diagram caption (text with a halo) is as wide as its text lays out at any common scale and text smoothing, so
     * Swing, which measures in the scaled Graphics' metrics, never shortens it to "Yard 1..." (OB-504).
     *
     * MUTATION: in `StationCaption.getPreferredSize`, drop the `was.width +=` line for a caption that is not a pill.
     */
    @Test
    public void testACaptionIsNeverShortenedOnAScaledScreen()
    {
        String[][] fonts = {{"Segoe UI Symbol", "10"}, {"Dialog", "11"}, {"Segoe UI", "10"}, {"Dialog", "12"}};
        Object[] smoothing = {RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            RenderingHints.VALUE_TEXT_ANTIALIAS_OFF, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB};
        StringBuilder shortened = new StringBuilder();

        for (String[] font : fonts)
        {
            for (String text : new String[] {"Yard 1030", "West Yard", "Yard 1", "Station 12", "Platform 4B", "Hbf"})
            {
                StationCaption caption = new StationCaption();

                caption.setHalo(true);
                caption.setFont(new Font(font[0], Font.PLAIN, Integer.parseInt(font[1])));
                caption.setText(text);
                caption.setSize(caption.getPreferredSize());

                for (double scale : new double[] {1, 1.25, 1.5, 1.75, 2, 2.25})
                {
                    for (Object how : smoothing)
                    {
                        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();

                        g.scale(scale, scale);
                        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, how);

                        Insets in = caption.getInsets();
                        String shown = SwingUtilities.layoutCompoundLabel(caption,
                            g.getFontMetrics(caption.getFont()), text, null, 0, 0, 0, 11,
                            new Rectangle(in.left, in.top, caption.getWidth() - in.left - in.right,
                                caption.getHeight() - in.top - in.bottom),
                            new Rectangle(), new Rectangle(), 0);

                        if (!text.equals(shown)) shortened.append(' ').append(font[0]).append(font[1]).append(" '")
                            .append(text).append("' at ").append(scale).append(" as '").append(shown).append("'");

                        g.dispose();
                    }
                }
            }
        }

        assertEquals(shortened.toString(), "", "captions shortened by Swing:");
    }

    /** Four of `square` in a row, or a column if `down`, on white at `scale`, each clipped as Swing paints a square. */
    private static BufferedImage run(Icon square, boolean down, double scale)
    {
        int size = square.getIconWidth(), along = (int) (4 * size * scale), across = (int) (size * scale);
        return Pixels.on(Color.WHITE, down ? across : along, down ? along : across, g ->
        {
            g.scale(scale, scale);

            for (int i = 0; i < 4; i++)
            {
                Graphics each = down ? g.create(0, i * size, size, size) : g.create(i * size, 0, size, size);

                square.paintIcon(null, each, 0, 0);
                each.dispose();
            }
        });
    }

    /**
     * A tab icon at twice the scale is its 512-pixel art area-averaged to 60 pixels, not its 30-pixel picture
     * stretched.
     *
     * MUTATION: in `TabIcons.getTabIcon`, return `new ImageIcon(scaledImage)`.
     */
    @Test
    public void testATabIconIsDrawnFromItsLargeArt()
    {
        Image art = new ImageIcon(TrainControlUI.class.getResource("resources/tabs/loc.png")).getImage();

        // Made into a picture of its own once, then drawn
        assertEquals(differing(painted(TabIcons.TAB_ICON_CONTROL, 2),
            onClear(onClear(art.getScaledInstance(60, 60, Image.SCALE_SMOOTH)))), 0,
            "the locomotive tab's icon at twice the scale is not its art made 60 pixels across");
    }

    /**
     * At scale 1 every one of these paints exactly what a plain ImageIcon of its picture paints, so Java 8 and an
     * unscaled screen see what they saw before; a function icon is the picture `getLocImage` makes, as before.
     *
     * MUTATION: in `SharpIcon.paintIcon`, draw the sharp copy at a scale of 1 too (`>= 1`).
     */
    @Test
    public void testAtScaleOneNothingChanges() throws Exception
    {
        String function = TrainControlUI.class.getResource("resources/functions/FktIcon_a_ge_01.png").toString();
        Image picture = locImage(function, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH);

        assertSame(ui.getLocIcon(function, LocomotiveFunctionsTab.BUTTON_ICON_WIDTH).getImage(), picture,
            "the function icon's picture is not the one getLocImage makes");

        // As a scaled screen keeps it, with its 48-pixel original
        Icon functionIcon = new SharpIcon(picture, ImageIO.read(new URL(function)));

        Icon[] icons = {square(componentType.SWITCH_LEFT, 1, 30), square(componentType.CURVE, 3, 60),
            square(componentType.SIGNAL, 2, MEDIUM),
            (Icon) ProgramConstants.get(TrainControlUI.class, "TAB_ICON_LAYOUT"),
            functionIcon, LocomotivePlaceholder.icon(LocomotiveIconActions.LOC_ICON_WIDTH)};

        for (Icon icon : icons)
        {
            assertEquals(differing(painted(icon, 1), painted(new ImageIcon(((ImageIcon) icon).getImage()), 1)), 0,
                icon.getIconWidth() + "-pixel " + icon.getClass().getSimpleName() + " at scale 1 is not what it was");
        }
    }

    /**
     * At scale 1 the pictures are the ones the code before D191 made, built here the old way: a square's at Small,
     * Medium and Large in each turn, the locomotive tab's page badge, and a locomotive button's picture with the black
     * shadow of its name.
     *
     * MUTATION: move the button's first shadow (`Math.round(2 * scale)`) or the badge (`x`) one pixel right.
     */
    @Test
    public void testAtScaleOneThePicturesAreTheOldOnes() throws Exception
    {
        for (int size : new int[] {30, MEDIUM, 60})
        {
            for (int turn = 0; turn < 4; turn++)
            {
                for (componentType kind : new componentType[] {componentType.CURVE, componentType.SWITCH_LEFT})
                {
                    String name = new LayoutDiagramComponent(kind, 0, 0, 0, 0, 0, 0,
                        Accessory.accessoryDecoderType.MM2).getTypeName();

                    assertEquals(differing(onClear(((ImageIcon) square(kind, turn, size)).getImage()),
                        onClear(oldSquare(name, size, turn))), 0, kind + " at " + size + ", turned " + turn);
                }
            }
        }

        JTabbedPane tabs = MainWindow.part(ui, "KeyboardTab");

        Components.run(() -> ui.switchLocMapping(3));
        assertEquals(differing(onClear(((ImageIcon) tabs.getIconAt(0)).getImage()), oldBadge("3")), 0,
            "the locomotive tab's badge for page 3");
        Components.run(() -> ui.switchLocMapping(1));

        // A real keyboard button showing a locomotive with a picture
        File file = new File(System.getProperty("java.io.tmpdir"), "d191-button.png");
        BufferedImage photo = Pixels.on(null, 300, 116, g ->
        {
            g.setColor(new Color(60, 120, 60));
            g.fillRect(20, 20, 260, 76);
        });

        ImageIO.write(photo, "png", file);

        String url = file.toURI().toURL().toString();
        Locomotive loc = model.getLocomotives().get(0);
        Map<JButton, Locomotive> keys = ui.currentLocMapping();
        JButton button = keys.keySet().iterator().next();
        Locomotive had = keys.get(button);
        String urlWas = loc.getImageURL(), textWas = button.getText();

        try
        {
            loc.setImageURL(url);
            keys.put(button, loc);
            Components.run(() -> button.setText("BR 218"));
            Components.run(() -> MainWindow.call(ui, "repaintIcon", button, loc, 1));

            assertTrue(Components.waitFor(() -> button.getIcon() instanceof ImageIcon, 10000),
                "the button never showed its picture");

            BufferedImage old = (BufferedImage) locImage(url, 66);
            BufferedImage shadow = ImageUtil.generateImageWithText("BR 218", Color.BLACK, button.getFont(),
                old.getWidth(), old.getHeight(), 2, 1);
            BufferedImage shadow2 = ImageUtil.generateImageWithText("BR 218", Color.BLACK, button.getFont(),
                old.getWidth(), old.getHeight(), 1, -1);

            assertEquals(differing(onClear(((ImageIcon) button.getIcon()).getImage()),
                onClear(ImageUtil.mergeImages(ImageUtil.mergeImages(old, shadow), shadow2))), 0,
                "the locomotive button's picture with its name's shadow");
        }
        finally
        {
            keys.put(button, had);
            loc.setImageURL(urlWas);
            Components.run(() -> button.setText(textWas));
        }
    }

    /** The picture the window makes of the one at an address, at this width. */
    private static Image locImage(String url, int width)
    {
        return MainWindow.call(ui, "getLocImage", url, width);
    }

    /** A square's picture as before D191: the 30 or 60 art, scaled smoothly, turned about a whole pixel. */
    private static BufferedImage oldSquare(String name, int size, int turn) throws Exception
    {
        BufferedImage art = ImageIO.read(TrainControlUI.class.getResource(
            "resources/icons" + (size <= 30 ? 30 : 60) + "/" + name + ".gif"));
        Image img = size == art.getWidth() ? art : art.getScaledInstance(size, size, Image.SCALE_SMOOTH);

        if (turn == 0) return onClear(img);

        AffineTransform t = new AffineTransform();

        t.rotate(Math.toRadians((4 - turn) * 90), size / 2, size / 2);

        return new AffineTransformOp(t, AffineTransformOp.TYPE_BILINEAR).filter(
            LayoutDiagramComponent.toBufferedImage(new ImageIcon(img).getImage()), null);
    }

    /** The locomotive tab's icon with a page badge, as before D191. */
    private static BufferedImage oldBadge(String text)
    {
        BufferedImage out = onClear(((ImageIcon) TabIcons.TAB_ICON_CONTROL).getImage());
        Graphics2D g = out.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font("Segoe UI", Font.BOLD, 10));

        Rectangle2D ink = g.getFont().createGlyphVector(g.getFontRenderContext(), text).getVisualBounds();
        int tall = 13, wide = Math.max(tall, (int) Math.ceil(ink.getWidth()) + 7);
        int x = Math.max(0, (out.getWidth() - wide) / 2), y = Math.max(0, (out.getHeight() - tall) / 2);

        g.setColor(new Color(0x26, 0x75, 0xBF));
        g.fillRoundRect(x, y, wide, tall, tall, tall);
        g.setColor(Color.WHITE);
        g.drawString(text, (float) (x + (wide - ink.getWidth()) / 2 - ink.getX()),
            (float) (y + (tall - ink.getHeight()) / 2 - ink.getY()));
        g.dispose();

        return out;
    }

    /**
     * For a scaled screen a big locomotive picture's original is kept as a copy of its own no wider and no taller than
     * 888 pixels, never as a picture that still holds the full-size one; a tall, narrow one too.
     *
     * MUTATION: in `TrainControlUI.keptOriginal`, keep `img.getScaledInstance(...)` itself; or bound the width only.
     */
    @Test
    public void testABigPictureIsKeptOnlyAsASmallCopy() throws Exception
    {
        Image kept = keptOriginal(ImageIO.read(new URL(bigPicture())), 1.25);

        assertTrue(kept instanceof BufferedImage && kept.getWidth(null) <= 3 * LocomotiveIconActions.LOC_ICON_WIDTH,
            "kept as a " + kept.getClass().getSimpleName() + " " + kept.getWidth(null) + " wide");

        Image tall = keptOriginal(new BufferedImage(800, 6000, BufferedImage.TYPE_INT_ARGB), 1.25);

        assertTrue(tall.getHeight(null) <= 3 * LocomotiveIconActions.LOC_ICON_WIDTH, "kept " + tall.getHeight(null) + " tall");
    }

    /**
     * At scale 1 (Java 8, or a screen at 100%) no original is kept, so memory is as before: showing a big picture where
     * the application shows one leaves nothing under its address in the image cache.
     *
     * MUTATION: in `TrainControlUI.keptOriginal`, drop the `scale <= 1` return.
     */
    @Test
    public void testNothingIsKeptAtScaleOne() throws Exception
    {
        String url = bigPicture();

        assertNull(keptOriginal(ImageIO.read(new URL(url)), 1), "an original kept at scale 1");

        // As the selector, the locomotive panel and a keyboard button ask for it, where the screen is not scaled
        ui.getLocIcon(url, 142);
        ui.getLocIcon(url, LocomotiveIconActions.LOC_ICON_WIDTH, LocomotiveIconActions.LOC_ICON_HEIGHT);
        ui.getLocIcon(url, 66);

        if (SharpIcon.screenScale(ui) <= 1)
        {
            assertNull(LayoutLabel.imageCache().get(url), "the original is kept under its address");
        }
    }

    /** The address of a 2000-pixel-wide picture written for these claims. */
    private static String bigPicture() throws Exception
    {
        File file = new File(System.getProperty("java.io.tmpdir"), "d191-big.png");
        BufferedImage big = Pixels.on(null, 2000, 1500, g ->
        {
            g.setColor(Color.ORANGE);
            g.fillOval(200, 200, 1600, 1100);
        });

        ImageIO.write(big, "png", file);

        return file.toURI().toURL().toString();
    }

    /** What `TrainControlUI.keptOriginal` keeps of `original` for a screen at `scale`. */
    private static Image keptOriginal(Image original, double scale)
    {
        return Reflect.call(TrainControlUI.class, null, "keptOriginal", original, scale);
    }

    /**
     * A picture whose original is smaller than the screen's size for it is drawn from the original smoothly
     * (bilinear), not area-averaged, which magnifies in blocks.
     *
     * MUTATION: in `SharpIcon(Image, Image)`, area-average whatever the sizes.
     */
    @Test
    public void testASmallOriginalIsEnlargedSmoothly()
    {
        BufferedImage small = new BufferedImage(40, 16, BufferedImage.TYPE_INT_ARGB);

        for (int x = 0; x < 40; x++)
        {
            for (int y = 0; y < 16; y++) small.setRGB(x, y, (x + y) % 2 == 0 ? 0xff000000 : 0xffffffff);
        }

        Icon icon = new SharpIcon(ImageUtil.getScaledImage(small, 34, 14), small);

        assertEquals(differing(painted(icon, 2), onClear(ImageUtil.getScaledImage(small, 68, 28))), 0,
            "a 40-pixel original drawn 68 pixels across is not the bilinear enlargement");
    }

    /**
     * The (i) mark at 125% and 200% is drawn from art made at the screen's pixels: the picture `InfoMark` makes for
     * that size, its white dot and stem mirror symmetric with the stem exactly in the middle (an odd width on an odd
     * size), not the 14-pixel picture stretched, which doubles some rows and columns and sits off center.
     *
     * MUTATION: in `InfoMark.load`, return `new ImageIcon(out)` again.
     */
    @Test
    public void testTheInfoMarkIsDrawnAtTheScreensPixels() throws Exception
    {
        for (double scale : new double[] {1.25, 2})
        {
            int size = (int) (14 * scale);
            BufferedImage drawn = painted(InfoMark.icon(), scale).getSubimage(0, 0, size, size);

            assertEquals(differing(drawn, onClear(Reflect.<Image>call(InfoMark.class, null, "art", size, size))), 0,
                "the mark at " + scale + " is not the art made " + size + " pixels across");

            for (int y = 0; y < size; y++)
            {
                for (int x = 0; x < size; x++)
                {
                    assertEquals(isWhite(drawn, x, y), isWhite(drawn, size - 1 - x, y),
                        "the mark at " + scale + " is not mirror symmetric at " + x + "," + y);
                }
            }

            int stem = Pixels.count(drawn.getSubimage(0, size * 8 / 14, size, 1), argb -> argb == 0xffffffff);

            assertEquals(stem % 2, size % 2, "the stem at " + scale + " is " + stem + " wide on " + size);
            assertTrue(stem >= 2 * size / 14 - 1 && stem <= 2 * size / 14 + 1, "the stem at " + scale + " is " + stem);
        }
    }

    /**
     * At scale 1 the mark is the GIF with its dark disk turned gray, pixel for pixel, as before.
     *
     * MUTATION: in `SharpIcon.paintIcon`, draw the sharp copy at a scale of 1 too (`>= 1`).
     */
    @Test
    public void testTheInfoMarkAtScaleOneIsTheGif() throws Exception
    {
        BufferedImage gif = ImageIO.read(TrainControlUI.class.getResource("resources/info.gif"));
        BufferedImage gray = new BufferedImage(gif.getWidth(), gif.getHeight(), BufferedImage.TYPE_INT_ARGB);

        for (int x = 0; x < gif.getWidth(); x++)
        {
            for (int y = 0; y < gif.getHeight(); y++)
            {
                int p = gif.getRGB(x, y);

                gray.setRGB(x, y, (p & 0xff) < 128 ? (p & 0xff000000) | 0xCCCCCC : p);
            }
        }

        assertEquals(differing(painted(InfoMark.icon(), 1), onClear(gray)), 0, "the mark at scale 1");
        assertEquals(differing(painted(new ImageIcon(InfoMark.icon().getImage()), 1), onClear(gray)), 0, "its picture");
    }

    /**
     * The window icon is the 256-pixel art and smooth-scaled copies of it at each size in the list, made once, not the
     * one big picture a title bar shrinks without smoothing; and the four windows whose designer code sets the single
     * picture ask for the list too.  On Java 8 it stays the one picture.
     *
     * MUTATION: in `ApplicationLook.applyWindowIcon`, call `setIconImage` of the one picture on every Java.
     */
    @Test
    public void testTheWindowIconIsAListOfSmoothSizes() throws Exception
    {
        URL url = TrainControlUI.class.getResource("resources/locicon.png");
        BufferedImage art = ImageIO.read(url);
        boolean java8 = System.getProperty("java.specification.version").indexOf('.') >= 0;
        List<Image> icons = Components.onTheEventThread(ui::getIconImages);

        // Every window that sets the picture in designer code asks for the list in its own
        for (String file : new String[] {"gui/TrainControlUI", "gui/layout/LayoutPopupWindow", "gui/layouteditor/LayoutEditor",
            "gui/locomotive/LocomotiveSelector"})
        {
            String body = new String(Files.readAllBytes(Paths.get("src/org/traincontrol/"
                + file + ".java")), StandardCharsets.UTF_8);

            assertTrue(body.replaceAll("(?s)//GEN-BEGIN:initComponents.*?//GEN-END:initComponents", "")
                .contains("applyWindowIcon(this)"), file + " never asks for the list");
        }

        if (java8)
        {
            assertEquals(icons.size(), 1, "Java 8 keeps the one picture");

            return;
        }

        int[] sizes = {16, 20, 24, 32, 40, 48, 64, 256};

        assertEquals(icons.size(), sizes.length, "the icon list");

        for (int i = 0; i < sizes.length; i++)
        {
            assertEquals(icons.get(i).getWidth(null), sizes[i], "the icon at index " + i);

            BufferedImage smooth = sizes[i] == 256 ? art : onClear(ImageUtil.toTransparentBufferedImage(new ImageIcon(
                art.getScaledInstance(sizes[i], sizes[i], Image.SCALE_AREA_AVERAGING)).getImage()));

            assertTrue(differing(onClear(icons.get(i)), smooth) <= sizes[i] * sizes[i] / 20,
                "the " + sizes[i] + " icon is not smooth-scaled from the art");
        }
    }

    /**
     * A disabled SharpIcon is FlatLaf's disabled picture of the 1x picture at scale 1, and at 1.25 the same gray
     * treatment of the art made at the real size, not the grayed small picture stretched.
     *
     * MUTATION: in `SharpIcon`, take out `implements FlatLaf.DisabledIconProvider`.
     */
    @Test
    public void testADisabledSharpIconIsDrawnAtTheScreensPixels() throws Exception
    {
        FlatLaf laf = (FlatLaf) UIManager.getLookAndFeel();
        SharpIcon.Art art = (w, h) ->
        {
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);

            for (int x = 0; x < w; x++)
            {
                for (int y = 0; y < h; y++) out.setRGB(x, y, 0xff000000 | (x * 255 / w) << 16 | (y * 255 / h) << 8 | 0x80);
            }

            return out;
        };
        Icon icon = new SharpIcon(art.at(20, 20), art);
        Icon disabled = laf.getDisabledIcon(null, icon);

        assertEquals(differing(painted(disabled, 1), painted(laf.getDisabledIcon(null, new ImageIcon(
            ((ImageIcon) icon).getImage())), 1)), 0, "at scale 1 it is not FlatLaf's picture of today");
        assertTrue(differing(painted(disabled, 1), painted(icon, 1)) > 0, "the disabled icon is not grayed");

        int size = (int) Math.ceil(20 * 1.25 - 0.5);
        BufferedImage expected = onClear(((ImageIcon) laf.getDisabledIcon(null, new ImageIcon(art.at(size, size))))
            .getImage());

        assertEquals(differing(painted(disabled, 1.25).getSubimage(0, 0, size, size), expected), 0,
            "at 1.25 it is not the gray of the art made " + size + " pixels across");
    }

    /**
     * What the layout editor carries at 200% is drawn at the screen's pixels, not its 1x picture stretched (FR-243): a
     * group of squares is the squares as the diagram draws them, pixel for pixel; a station's caption and a train's
     * name have detail finer than their 1x pixels.
     *
     * MUTATION: in `SharpIcon.painted`, return `new SharpIcon(painting(width, height, 1, paint), (w, h) -> null)`.
     */
    @Test
    public void testWhatTheEditorCarriesIsDrawnAtTheScreensPixels() throws Exception
    {
        LayoutDiagram page = model.getLayout(model.getLayoutList().get(0));
        LayoutEditor editor = Components.onTheEventThread(() -> new LayoutEditor(page, 30, ui, 0));

        try
        {
            Components.run(editor::render);

            // `render` builds the grid in an invokeLater
            Components.drain(5);

            LayoutGrid grid = EditorWindow.part(editor, "grid");
            Point at = firstSquareOf(grid);

            assertNotNull(at, "precondition: the first page has no squares");
            Components.run(() -> editor.getSelection().addRectangle(at.x, at.y, at.x + 2, at.y + 1));
            assertTrue(Components.waitFor(() -> grid.getValueAt(at.x, at.y).getIcon() instanceof ImageIcon,
                10000), "precondition: the first square never got its picture");

            Icon group = EditorWindow.call(editor, "selectionPreview");
            BufferedImage expected = Pixels.on(null, 180, 120, g ->
            {
                g.scale(2, 2);

                for (int x = 0; x < 3; x++)
                {
                    for (int y = 0; y < 2; y++)
                    {
                        LayoutLabel square = grid.getValueAt(at.x + x, at.y + y);

                        if (square != null && square.getIcon() != null)
                        {
                            square.getIcon().paintIcon(square, g, 30 * x, 30 * y);
                        }
                    }
                }
            });

            assertEquals(differing(painted(group, 2), expected), 0, "the group carried at 200% is not its squares");

            StationCaption caption = new StationCaption();

            caption.setPill(true);
            caption.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, 13));
            caption.setForeground(Color.WHITE);
            caption.setText("Ostbahnhof");
            caption.setTileGeometry(60, 0, 0, StationCaption.captionOffset(60, caption.lineHeight()));
            caption.setSize(caption.getPreferredSize());

            Components.run(() ->
                Reflect.call(LayoutGrid.class, null, "pickUp", caption, caption, new Point(5, 5), editor));

            Object drag = EditorWindow.part(editor, "trainDrag");
            Object name = Reflect.call(drag.getClass(), drag, "picture", "Re 460");

            assertTrue(finer(EditorWindow.<JLabel>part(editor, "captionGhost").getIcon()) > 0,
                "the caption carried at 200% is its 1x picture stretched");
            assertTrue(finer(name instanceof Icon ? (Icon) name : new ImageIcon((Image) name)) > 0,
                "the train's name carried at 200% is its 1x picture stretched");
        }
        finally
        {
            Components.run(editor::dispose);
        }
    }

    /** Where the first square with a picture is, column by column; null when there is none. */
    private static Point firstSquareOf(LayoutGrid grid)
    {
        for (int x = 0; x < 200; x++)
        {
            for (int y = 0; y < 200; y++)
            {
                LayoutLabel square = grid.getValueAt(x, y);

                if (square == null || square.getComponent() == null || square.getComponent().isText()) continue;

                return new Point(x, y);
            }
        }

        return null;
    }

    /**
     * A running train's locomotive at 200% is its 64-pixel art shrunk smoothly: no pixel more than 64 levels from the
     * same drawing made 8 times finer and averaged, where nearest-neighbor shrinking is 96 and more off (FR-243).
     *
     * MUTATION: in `TileOverlay.paintTrain`, drop the bilinear hint for a scaled screen.
     */
    @Test
    public void testTheRunningTrainIsSmoothOnAScaledScreen()
    {
        TileOverlay train = new TileOverlay(TileOverlay.State.ACTIVE, true, true, Collections.singletonList(
            new TileOverlay.Segment(TilePorts.Side.W, TilePorts.Side.E, TileOverlay.State.ACTIVE)));
        BufferedImage drawn = trainAt(train, 2), fine = trainAt(train, 16);
        int worst = 0;

        for (int y = 0; y < drawn.getHeight(); y++)
        {
            for (int x = 0; x < drawn.getWidth(); x++)
            {
                for (int shift = 0; shift <= 16; shift += 8)
                {
                    int sum = 0;

                    for (int i = 0; i < 64; i++) sum += (fine.getRGB(8 * x + i % 8, 8 * y + i / 8) >> shift) & 0xff;
                    worst = Math.max(worst, Math.abs(((drawn.getRGB(x, y) >> shift) & 0xff) - sum / 64));
                }
            }
        }

        assertTrue(worst <= 64, "the locomotive at 200% is " + worst + " levels off its smooth drawing");
    }

    /**
     * At 125% a drawn picture whose right and bottom edges are clear (a tab icon, a function icon, the placeholder
     * locomotive) is one picture wherever it lies, as the (i) mark is (OB-501): not 37 pixels here and 38 there, which
     * changes its lines (FR-243).
     *
     * MUTATION: in `SharpIcon(Image, Art)`, set `fit` to COVER again.
     */
    @Test
    public void testADrawnPictureIsOnePictureAnywhere() throws Exception
    {
        URL function = TrainControlUI.class.getResource("resources/functions/FktIcon_a_ge_01.png");
        Icon[] icons = {TabIcons.TAB_ICON_CONTROL, LocomotivePlaceholder.icon(142), new SharpIcon(
            locImage(function.toString(), LocomotiveFunctionsTab.BUTTON_ICON_WIDTH), ImageIO.read(function))};

        for (Icon icon : icons)
        {
            int w = (int) (icon.getIconWidth() * 1.25), h = (int) (icon.getIconHeight() * 1.25);
            BufferedImage at0 = paintedAt(icon, 1.25, 0).getSubimage(0, 0, w, h);

            for (int x = 1; x < 4; x++)
            {
                assertEquals(differing(paintedAt(icon, 1.25, x).getSubimage((int) Math.ceil(1.25 * x - 0.5), 0, w, h),
                    at0), 0, icon.getIconWidth() + "-pixel " + icon + " at 125% differs at x " + x);
            }
        }
    }

    /**
     * A picture that reaches its right and bottom edges, as a photograph does, still fills every pixel it covers at
     * 125%: drawn one size anywhere it would leave a pale line there.
     *
     * MUTATION: in `SharpIcon(Image, Art)`, set `fit` to WHOLE always.
     */
    @Test
    public void testAPhotographStillFillsItsPixels()
    {
        BufferedImage photo = Pixels.on(Color.BLACK, 198, 75, g ->
        {
            g.setPaint(new GradientPaint(0, 0, Color.DARK_GRAY, 198, 75, Color.BLUE));
            g.fillRect(0, 0, 198, 75);
        });

        Icon icon = new SharpIcon(photo.getScaledInstance(66, 25, Image.SCALE_SMOOTH), photo);

        for (int x = 0; x < 4; x++)
        {
            BufferedImage drawn = paintedAt(icon, 1.25, x);
            int right = (int) Math.ceil(1.25 * (x + 66) - 0.5) - 1, bottom = (int) Math.ceil(1.25 * 25 - 0.5) - 1;

            assertTrue(drawn.getRGB(right, bottom / 2) >>> 24 == 255 && drawn.getRGB(right - 5, bottom) >>> 24 == 255,
                "at x " + x + " the photograph at 125% leaves its last column or row bare");
        }
    }

    /**
     * An address at 125% to 200% is painted inside its label, last digit and halo too: set out in the metrics its size
     * was measured in, not the scaled screen's wider ones, which Swing's clip cut off (OB-503).
     *
     * MUTATION: in `AddressLabel.paintComponent`, build the `TextLayout` with `g2.getFontRenderContext()` again.
     */
    @Test
    public void testAnAddressIsPaintedInsideItsLabel() throws Exception
    {
        for (int size : new int[] {10, 13})
        {
            for (String[] lines : new String[][] {{"1030"}, {"1008"}, {"2013"}, {"203"}, {"1030", "dcc"}})
            {
                for (double scale : new double[] {1.25, 1.5, 1.75, 2})
                {
                    String outside = Components.onTheEventThread(() ->
                    {
                        AddressLabel address = new AddressLabel();

                        // As LayoutGrid makes one, in a third of a 30 or 40 pixel square
                        address.setFont(new Font("Segoe UI", Font.PLAIN, size));
                        address.setForeground(Color.RED);
                        address.setLines(lines);
                        address.setSize(address.getPreferredSize());
                        return paintedOutside(address, scale);                    });

                    assertNull(outside, String.join("/", lines) + " in size " + size + " at " + scale
                        + " is painted outside its label, where Swing cuts it off");
                }
            }
        }
    }

    /** The icon painted at `scale` at `x` onto a clear picture reaching past it. */
    private static BufferedImage paintedAt(Icon icon, double scale, int x)
    {
        return Pixels.on(null, (int) Math.ceil((icon.getIconWidth() + x) * scale) + 1,
            (int) Math.ceil(icon.getIconHeight() * scale) + 1, g ->
        {
            g.scale(scale, scale);
            icon.paintIcon(null, g, x, 0);
        });
    }

    /** How many 2 x 2 blocks of the icon painted at 200% are not one color: none where its 1x picture is stretched. */
    private static int finer(Icon icon)
    {
        BufferedImage at2 = painted(icon, 2);
        int finer = 0;

        for (int y = 0; y + 1 < at2.getHeight(); y += 2)
        {
            for (int x = 0; x + 1 < at2.getWidth(); x += 2)
            {
                int p = at2.getRGB(x, y);

                if (p != at2.getRGB(x + 1, y) || p != at2.getRGB(x, y + 1) || p != at2.getRGB(x + 1, y + 1)) finer++;
            }
        }

        return finer;
    }

    /** A train running east on a 30-pixel square, painted at `scale` over light gray. */
    private static BufferedImage trainAt(TileOverlay train, double scale)
    {
        int side = (int) (60 * scale);

        return Pixels.on(new Color(235, 235, 235), side, side, g ->
        {
            g.scale(scale, scale);
            g.translate(15, 15);
            train.paintTrain(g, 30, 30, null);
        });
    }

    /** Where `c`, painted unclipped at `scale`, reaches past its bounds' pixels, or null where it does not. */
    private static String paintedOutside(JComponent c, double scale)
    {
        int margin = 20;
        BufferedImage out = Pixels.on(null, (int) Math.ceil(c.getWidth() * scale) + 2 * margin,
            (int) Math.ceil(c.getHeight() * scale) + 2 * margin, g ->
        {
            g.translate(margin, margin);
            g.scale(scale, scale);
            Reflect.call(JComponent.class, c, "paintComponent", g);
        });
        Rectangle bounds = new Rectangle(margin, margin, out.getWidth() - 2 * margin, out.getHeight() - 2 * margin);
        Rectangle drawn = Pixels.bounds(out, argb -> argb >>> 24 != 0);

        return drawn == null || bounds.contains(drawn) ? null : drawn + ", past " + bounds;
    }

    private static boolean isWhite(BufferedImage image, int x, int y)
    {
        return (image.getRGB(x, y) & 0xffffffff) == 0xffffffff;
    }

    /** The icon a square of this kind shows at `size`, turned `turn` quarters, once its picture has arrived. */
    private static Icon square(componentType kind, int turn, int size) throws Exception
    {
        LayoutDiagramComponent c = new LayoutDiagramComponent(kind, 0, 0, turn, 0, 0, 0,
            Accessory.accessoryDecoderType.MM2);
        LayoutLabel label = Components.onTheEventThread(() -> new LayoutLabel(c, new JPanel(), size, ui, false));

        // The picture is decoded off the event thread and applied on it, over a blank stand-in
        assertTrue(Components.waitFor(() -> label.getIcon() instanceof ImageIcon, 10000),
            kind + " at " + size + " never got its picture");

        return label.getIcon();
    }

    /** The icon painted at `scale` onto a clear picture of its size at that scale. */
    private static BufferedImage painted(Icon icon, double scale)
    {
        int width = (int) Math.round(icon.getIconWidth() * scale);
        int height = (int) Math.round(icon.getIconHeight() * scale);

        return Pixels.on(null, width, height, g ->
        {
            g.scale(scale, scale);
            icon.paintIcon(null, g, 0, 0);
        });
    }

    /** The picture drawn onto a clear one of its size, as an icon draws it. */
    private static BufferedImage onClear(Image picture)
    {
        return Pixels.of(new ImageIcon(picture));
    }

    /** The picture turned as `LayoutDiagramComponent.getImage` turns a square: a quarter to the left per turn. */
    private static BufferedImage turned(BufferedImage art, int turn)
    {
        BufferedImage out = art;

        for (int i = 0; i < turn; i++)
        {
            BufferedImage was = out;

            out = new BufferedImage(was.getHeight(), was.getWidth(), BufferedImage.TYPE_INT_ARGB);

            for (int x = 0; x < out.getWidth(); x++)
            {
                for (int y = 0; y < out.getHeight(); y++) out.setRGB(x, y, was.getRGB(was.getWidth() - 1 - y, x));
            }
        }

        return out;
    }

    /** How many pixels differ; every pixel when the sizes do. */
    private static int differing(BufferedImage a, BufferedImage b)
    {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return a.getWidth() * a.getHeight();

        return Pixels.differing(a, b);
    }
}
