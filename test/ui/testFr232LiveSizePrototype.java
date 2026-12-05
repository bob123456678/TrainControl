package ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.LayoutGrid;
import org.traincontrol.gui.LayoutLabel;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.widgets.AddressLabel;
import org.traincontrol.gui.widgets.StationCaption;
import org.traincontrol.marklin.MarklinControlStation;
import support.Display;

/**
 * FR-232 prototype, never merged: measures whether today's one-component-per-square grid can follow a zoom slider
 * when the square size is changed in place (placeholder icons drawn in code, preferred sizes, layout, paint), against
 * today's full rebuild at a preset change.  Writes its numbers to TC_SCRATCH/fr232-proto-<java>.txt.
 */
public class testFr232LiveSizePrototype
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    private static final String PAGE = "4 - Combined";

    /** The window the slider would repaint: what a user sees of the diagram, not the whole 160 px page. */
    private static final int VIEW_W = 1600, VIEW_H = 900;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("painting the diagram needs a display");

        // LayoutSandbox copies the frozen railway to a temp folder; nothing reads the checked-in copy in place.
        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot"));
        model = support.TestStation.simulatedInDebug();

        AutonomySession session = new AutonomySession(sandbox.getFolder());
        session.open(support.LayoutSandbox.wiredPages(model));

        SwingUtilities.invokeAndWait(() -> ui = new TrainControlUI());
        ui.setViewListener(model, new java.util.concurrent.CountDownLatch(1));
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (ui != null) SwingUtilities.invokeAndWait(() -> ui.dispose());
        if (sandbox != null) sandbox.close();
    }

    private final StringBuilder out = new StringBuilder();

    private void line(String s)
    {
        out.append(s).append('\n');
        System.out.println("FR232 " + s);
    }

    @Test
    public void measure() throws Exception
    {
        LayoutDiagram page = model.getLayout(PAGE);
        page.setShowAddress(true);

        line("java " + System.getProperty("java.version") + "  screenScale "
            + org.traincontrol.util.SharpIcon.screenScale(ui) + "  page '" + PAGE + "' squares "
            + page.getAll().size() + " in " + (page.getMaxx() - page.getMinx() + 1) + "x"
            + (page.getMaxy() - page.getMiny() + 1) + "  view " + VIEW_W + "x" + VIEW_H);

        final JPanel host = new JPanel();
        host.setBackground(Color.WHITE);

        rebuilds(page, host);

        // The live grid: built once at 30 like the main window's Small, then resized in place.
        final LayoutGrid[] built = new LayoutGrid[1];
        SwingUtilities.invokeAndWait(() -> built[0] = new LayoutGrid(page, 30, host, null, true, ui));
        settle();

        final Live live = new Live(built[0].getContainer(), host);
        SwingUtilities.invokeAndWait(live::prepare);
        line("components in container: " + built[0].getContainer().getComponentCount() + " (labels "
            + live.labels.size() + ", captions " + live.captions.size() + ", addresses " + live.addresses.size()
            + ")");

        int[] sweep = sweep();

        // A: today's grid, placeholder vector icons (light: a line and a dot; heavy: about a dozen strokes)
        live.mode = Live.VECTOR;
        run("A-vector warmup", live, sweep, false, false);
        run("A-vector", live, sweep, true, true);
        heavy = true;
        run("A-vector-heavy", live, sweep, true, true);

        // Heavy art drawn once per kind, state and turn at each size, then blitted
        live.mode = Live.RASTER;
        run("A-raster-heavy warmup", live, sweep, false, false);
        run("A-raster-heavy", live, sweep, true, false);
        heavy = false;

        // A with today's 120 art scaled at paint time instead (no vector art yet)
        live.mode = Live.BITMAP;
        run("A-bitmap120 warmup", live, sweep, false, false);
        run("A-bitmap120", live, sweep, true, false);

        // Where A's paint goes: without the 124 address labels, then without any icon drawn either
        live.mode = Live.VECTOR;
        SwingUtilities.invokeAndWait(() -> live.addresses.forEach(a -> a.setVisible(false)));
        run("A-vector no-addresses", live, sweep, true, false);
        SwingUtilities.invokeAndWait(() -> live.captions.forEach(a -> a.setVisible(false)));
        live.mode = Live.NONE;
        run("A-no-icons no-addresses no-captions", live, sweep, true, false);
        SwingUtilities.invokeAndWait(() -> live.addresses.forEach(a -> a.setVisible(true)));
        run("A-no-icons addresses-only", live, sweep, true, false);
        SwingUtilities.invokeAndWait(() -> live.captions.forEach(a -> a.setVisible(true)));
        live.mode = Live.VECTOR;

        // A scaled screen (150%): the window is 1600x900 logical, 2400x1350 pixels
        scale = 1.5;
        heavy = true;
        live.mode = Live.VECTOR;
        run("A-vector-heavy@150%", live, sweep, true, false);
        live.mode = Live.RASTER;
        run("A-raster-heavy@150%", live, sweep, true, false);
        heavy = false;
        scale = 1;

        // B reference: one component painting every square, same placeholder, no captions or addresses
        OneComponent b = new OneComponent(page, host);
        runB("B-one-component warmup", b, sweep);
        runB("B-one-component", b, sweep);
        heavy = true;
        runB("B-one-component-heavy", b, sweep);
        heavy = false;

        write();
    }

    private static int[] sweep()
    {
        List<Integer> s = new ArrayList<>();
        for (int i = 20; i <= 160; i += 2) s.add(i);
        for (int i = 158; i >= 20; i -= 2) s.add(i);
        return s.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Today's preset change: a new LayoutGrid at the size, laid out and painted; cold (first) and warm. */
    private void rebuilds(LayoutDiagram page, JPanel host) throws Exception
    {
        int[] presets = {30, 46, 60};

        for (int round = 0; round < 4; round++)
        {
            for (int size : presets)
            {
                final long[] t = new long[4];
                final long wall0 = System.nanoTime();

                SwingUtilities.invokeAndWait(() ->
                {
                    t[0] = System.nanoTime();
                    new LayoutGrid(page, size, host, null, true, ui);
                    t[1] = System.nanoTime();
                });

                settle();
                final long settled = System.nanoTime();

                SwingUtilities.invokeAndWait(() ->
                {
                    long a = System.nanoTime();
                    layout(host);
                    t[2] = System.nanoTime() - a;
                    t[3] = paintView(host);
                });

                if (round == 3) save(viewImage, "rebuild-" + size);
                line(String.format("rebuild round %d size %d: construct %.1f ms, settle(wall incl. decode) %.1f ms,"
                    + " layout %.1f ms, viewPaint %.1f ms, EDT total %.1f ms", round, size, ms(t[1] - t[0]),
                    ms(settled - wall0), ms(t[2]), ms(t[3]), ms(t[1] - t[0] + t[2] + t[3])));
            }
        }
    }

    private void run(String name, Live live, int[] sweep, boolean record, boolean fullPaint) throws Exception
    {
        double[] lay = new double[sweep.length], view = new double[sweep.length], full = new double[sweep.length];
        StringBuilder raw = new StringBuilder();

        for (int i = 0; i < sweep.length; i++)
        {
            final int s = sweep[i];
            final long[] t = new long[3];

            SwingUtilities.invokeAndWait(() ->
            {
                long a = System.nanoTime();
                live.resize(s);
                layout(live.host);
                t[0] = System.nanoTime() - a;
                t[1] = paintView(live.host);
                t[2] = fullPaint ? paintFull(live.host) : 0;
            });

            lay[i] = ms(t[0]);
            view[i] = ms(t[1]);
            full[i] = ms(t[2]);
            if (record && (s == 20 || s == 60 || s == 160) && i <= sweep.length / 2) save(viewImage, name + "-" + s);
            raw.append(String.format("  %s s=%d layout=%.2f view=%.2f total=%.2f full=%.2f%n", name, s, lay[i],
                view[i], lay[i] + view[i], full[i]));
        }

        summarize(name, lay, view, full, fullPaint);
        if (record) out.append(raw);
    }

    private void runB(String name, OneComponent b, int[] sweep) throws Exception
    {
        double[] lay = new double[sweep.length], view = new double[sweep.length];

        for (int i = 0; i < sweep.length; i++)
        {
            final int s = sweep[i];
            final long[] t = new long[2];

            SwingUtilities.invokeAndWait(() ->
            {
                long a = System.nanoTime();
                b.size = s;
                b.revalidate();
                layout(b.host);
                t[0] = System.nanoTime() - a;
                t[1] = paintView(b.host);
            });

            lay[i] = ms(t[0]);
            view[i] = ms(t[1]);
        }

        summarize(name, lay, view, new double[sweep.length], false);
    }

    private void summarize(String name, double[] lay, double[] view, double[] full, boolean fullPaint)
    {
        double[] total = new double[lay.length];
        for (int i = 0; i < lay.length; i++) total[i] = lay[i] + view[i];

        line(String.format("%s (%d steps): layout med %.2f p95 %.2f | viewPaint med %.2f p95 %.2f | total med %.2f"
            + " p95 %.2f max %.2f%s", name, lay.length, pct(lay, 50), pct(lay, 95), pct(view, 50), pct(view, 95),
            pct(total, 50), pct(total, 95), pct(total, 100),
            fullPaint ? String.format(" | fullPaint med %.2f p95 %.2f", pct(full, 50), pct(full, 95)) : ""));

        // By size band, since paint grows with the square
        int[][] bands = {{20, 46}, {48, 80}, {82, 120}, {122, 160}};
        int[] sizes = sweep();
        StringBuilder b = new StringBuilder("   by size:");
        for (int[] band : bands)
        {
            List<Double> in = new ArrayList<>();
            for (int i = 0; i < sizes.length; i++) if (sizes[i] >= band[0] && sizes[i] <= band[1]) in.add(total[i]);
            double[] a = in.stream().mapToDouble(Double::doubleValue).toArray();
            b.append(String.format(" %d-%d med %.2f p95 %.2f;", band[0], band[1], pct(a, 50), pct(a, 95)));
        }
        line(b.toString());
    }

    private static double pct(double[] v, int p)
    {
        double[] s = v.clone();
        Arrays.sort(s);
        int i = (int) Math.ceil(p / 100.0 * s.length) - 1;
        return s[Math.max(0, Math.min(s.length - 1, i))];
    }

    private static double ms(long nanos)
    {
        return nanos / 1e6;
    }

    private static void layout(Container host)
    {
        // validate() does nothing without a peer, so the layout pass Swing would run is run by hand, as Rendered does
        Dimension d = host.getPreferredSize();
        host.setSize(d);
        layoutTree(host);
    }

    private static void layoutTree(Container c)
    {
        c.doLayout();
        for (Component k : c.getComponents()) if (k instanceof Container) layoutTree((Container) k);
    }

    private static BufferedImage viewImage, fullImage;

    static boolean heavy;
    static double scale = 1;

    private void save(BufferedImage image, String name) throws Exception
    {
        String dir = System.getenv("TC_SCRATCH");
        javax.imageio.ImageIO.write(image, "png", new File(dir == null ? System.getProperty("java.io.tmpdir") : dir,
            "fr232-" + System.getProperty("java.specification.version") + "-" + name.replace('@', '_')
            .replace('%', 'p') + ".png"));
    }

    /** Paints what a 1600x900 window would show of the top-left of the diagram, as a repaint clipped to it does. */
    private static long paintView(JComponent host)
    {
        int pw = (int) Math.round(VIEW_W * scale), ph = (int) Math.round(VIEW_H * scale);
        if (viewImage == null || viewImage.getWidth() != pw) viewImage = new BufferedImage(pw, ph,
            BufferedImage.TYPE_INT_RGB);
        long a = System.nanoTime();
        Graphics2D g = viewImage.createGraphics();
        try
        {
            g.scale(scale, scale);
            g.setClip(0, 0, VIEW_W, VIEW_H);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, VIEW_W, VIEW_H);
            host.paint(g);
        }
        finally
        {
            g.dispose();
        }
        return System.nanoTime() - a;
    }

    private static long paintFull(JComponent host)
    {
        int w = Math.max(1, host.getWidth()), h = Math.max(1, host.getHeight());
        if (fullImage == null || fullImage.getWidth() < w || fullImage.getHeight() < h)
        {
            fullImage = new BufferedImage(Math.max(w, 5300), Math.max(h, 2700), BufferedImage.TYPE_INT_RGB);
        }
        long a = System.nanoTime();
        Graphics2D g = fullImage.createGraphics();
        try
        {
            g.setClip(0, 0, w, h);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            host.paint(g);
        }
        finally
        {
            g.dispose();
        }
        return System.nanoTime() - a;
    }

    private void settle() throws Exception
    {
        final java.util.concurrent.CountDownLatch settled = new java.util.concurrent.CountDownLatch(1);
        ui.whenTilesSettled(settled::countDown);
        settled.await(30, java.util.concurrent.TimeUnit.SECONDS);
        SwingUtilities.invokeAndWait(() -> { });
    }

    private void write() throws Exception
    {
        String dir = System.getenv("TC_SCRATCH");
        File to = new File(dir == null ? System.getProperty("java.io.tmpdir") : dir,
            "fr232-proto-" + System.getProperty("java.specification.version") + ".txt");
        java.nio.file.Files.write(to.toPath(), out.toString().getBytes("UTF-8"));
        System.out.println("FR232 written " + to);
    }

    /** Draws a placeholder for one square in code: a rail through the middle and a dot for a device, as a stroke. */
    static void drawPlaceholder(Graphics2D g, LayoutDiagramComponent c, int x, int y, int s)
    {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(Color.DARK_GRAY);
        g.setStroke(new BasicStroke(Math.max(1f, s / 7f)));
        boolean across = c.getOrientation() % 2 == 0;
        double m = s / 2.0;
        g.draw(across ? new java.awt.geom.Line2D.Double(x, y + m, x + s, y + m)
            : new java.awt.geom.Line2D.Double(x + m, y, x + m, y + s));
        if (heavy)
        {
            // Sleepers, a second rail and an outline: about the strokes a real tile's art needs
            g.setStroke(new BasicStroke(Math.max(1f, s / 30f)));
            for (int i = 1; i <= 8; i++)
            {
                double q = s * i / 9.0, w = s / 5.0;
                g.draw(across ? new java.awt.geom.Line2D.Double(x + q, y + m - w, x + q, y + m + w)
                    : new java.awt.geom.Line2D.Double(x + m - w, y + q, x + m + w, y + q));
            }
            g.draw(new java.awt.geom.QuadCurve2D.Double(x, y + m, x + m, y + m, x + s, y + s));
            g.draw(new java.awt.geom.RoundRectangle2D.Double(x + 1, y + 1, s - 2, s - 2, s / 5.0, s / 5.0));
        }
        if (c.isSwitch() || c.isSignal())
        {
            g.setColor(Color.RED);
            double r = s / 6.0;
            g.fill(new java.awt.geom.Ellipse2D.Double(x + m - r, y + m - r, 2 * r, 2 * r));
        }
    }

    /** Resizes today's grid in place: every way around a final size that the prototype had to take. */
    private static final class Live
    {
        static final int VECTOR = 0, BITMAP = 1, RASTER = 2, NONE = 3;
        final Map<String, BufferedImage> raster = new HashMap<>();

        final JPanel container;
        final JPanel host;
        final List<LayoutLabel> labels = new ArrayList<>();
        final List<StationCaption> captions = new ArrayList<>();
        final List<AddressLabel> addresses = new ArrayList<>();
        final Map<StationCaption, float[]> captionAt30 = new HashMap<>();
        final Map<AddressLabel, Float> addressAt30 = new HashMap<>();
        final Map<String, Image> art120 = new HashMap<>();
        int size = 30;
        int mode = VECTOR;

        Live(JPanel container, JPanel host)
        {
            this.container = container;
            this.host = host;
        }

        void prepare()
        {
            for (Component k : container.getComponents())
            {
                if (k instanceof LayoutLabel) labels.add((LayoutLabel) k);
                else if (k instanceof StationCaption) captions.add((StationCaption) k);
                else if (k instanceof AddressLabel) addresses.add((AddressLabel) k);
            }

            for (StationCaption c : captions)
            {
                captionAt30.put(c, new float[]{c.getFont().getSize2D(), field(c, "backShift"), field(c, "upShift")});
            }
            for (AddressLabel a : addresses) addressAt30.put(a, a.getFont().getSize2D());

            for (LayoutLabel l : labels)
            {
                final LayoutDiagramComponent c = l.getComponent();
                if (c == null || c.isText()) continue;

                final String key;
                try
                {
                    String name = c.getImageName(120, false);
                    key = name + "_" + c.getOrientation();
                    if (!art120.containsKey(key)) art120.put(key,
                        LayoutDiagramComponent.getImage(name, 120, c.getOrientation()));
                }
                catch (java.io.IOException ex)
                {
                    throw new RuntimeException(ex);
                }

                // The real picture is replaced by one drawn at the live size, so no cache keyed by size is asked.
                l.setIcon(new Icon()
                {
                    @Override
                    public void paintIcon(Component on, Graphics g, int x, int y)
                    {
                        Graphics2D g2 = (Graphics2D) g.create();
                        try
                        {
                            if (mode == NONE) return;
                            if (mode == VECTOR) drawPlaceholder(g2, c, x, y, size);
                            else if (mode == RASTER)
                            {
                                // Drawn at the screen's pixels, then put down 1:1, as SharpIcon does today
                                int px = (int) Math.ceil(size * scale);
                                BufferedImage made = raster.computeIfAbsent(key, k ->
                                {
                                    BufferedImage r = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
                                    Graphics2D rg = r.createGraphics();
                                    drawPlaceholder(rg, c, 0, 0, px);
                                    rg.dispose();
                                    return r;
                                });
                                g2.drawImage(made, x, y, size, size, null);
                            }
                            else
                            {
                                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                                g2.drawImage(art120.get(key), x, y, size, size, null);
                            }
                        }
                        finally
                        {
                            g2.dispose();
                        }
                    }

                    @Override
                    public int getIconWidth()
                    {
                        return size;
                    }

                    @Override
                    public int getIconHeight()
                    {
                        return size;
                    }
                });
            }
        }

        private static int field(StationCaption c, String name)
        {
            try
            {
                java.lang.reflect.Field f = StationCaption.class.getDeclaredField(name);
                f.setAccessible(true);
                return f.getInt(c);
            }
            catch (ReflectiveOperationException ex)
            {
                throw new RuntimeException(ex);
            }
        }

        /** One slider step: every square, caption and address told the new size, then laid out by the caller. */
        void resize(int s)
        {
            size = s;
            raster.clear();
            Dimension square = new Dimension(s, s);

            // LayoutLabel.size is final and getPreferredSize falls back to it: a set preferred size is the only way past
            for (LayoutLabel l : labels) l.setPreferredSize(square);

            float k = s / 30f;
            for (StationCaption c : captions)
            {
                float[] at30 = captionAt30.get(c);
                c.setFont(c.getFont().deriveFont(at30[0] * k));
                c.setTileGeometry(s, Math.round(at30[1] * k), Math.round(at30[2] * k),
                    StationCaption.captionOffset(s, c.lineHeight()));
            }
            for (AddressLabel a : addresses) a.setFont(a.getFont().deriveFont(addressAt30.get(a) * k));

            // LayoutGrid.maxWidth/maxHeight are final; only the container's own maximum can follow
            container.setMaximumSize(null);
            container.invalidate();
        }
    }

    /** The B reference: one component for the whole page, painting each square's placeholder in a loop. */
    private static final class OneComponent extends JComponent
    {
        final JPanel host;
        final LayoutDiagram page;
        final List<LayoutDiagramComponent> all;
        int size = 30;

        OneComponent(LayoutDiagram page, JPanel host) throws Exception
        {
            this.page = page;
            this.all = new ArrayList<>(page.getAll());
            this.host = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
            this.host.setBackground(Color.WHITE);
            SwingUtilities.invokeAndWait(() -> this.host.add(this));
        }

        @Override
        public Dimension getPreferredSize()
        {
            return new Dimension((page.getMaxx() - page.getMinx() + 2) * size,
                (page.getMaxy() - page.getMiny() + 2) * size);
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            java.awt.Rectangle clip = g.getClipBounds();
            Graphics2D g2 = (Graphics2D) g.create();
            try
            {
                for (LayoutDiagramComponent c : all)
                {
                    if (c.isText()) continue;
                    int x = (c.getX() - page.getMinx()) * size, y = (c.getY() - page.getMiny()) * size;
                    if (clip != null && !clip.intersects(x, y, size, size)) continue;
                    drawPlaceholder(g2, c, x, y, size);
                }
                g2.setFont(new Font(StationCaption.LABEL_FONT, Font.PLAIN, Math.max(1, size / 2)));
            }
            finally
            {
                g2.dispose();
            }
        }
    }
}
