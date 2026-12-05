package org.traincontrol.gui.widgets;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
/**
 * The running train's marker, a locomotive facing east, drawn in code at any size and under any turn (FR-232, D307):
 * a dark body with a white cab window, edged in white, and a white halo round it (FR-130); gray when paused (FR-117).
 */
public final class TrainArt
{
    /** The body in 64ths of the marker: roof, cab, boiler, dome, chimney, frame and wheels; the window cut from it. */
    private static final Area BODY = body();
    private static final Shape WINDOW = new RoundRectangle2D.Double(14, 21, 12, 10, 2, 2);
    /** The body's color, and a paused train's: its black taken to mid gray. */
    static final Color DARK = new Color(0x1a1c20), PAUSED = new Color(0xa1a1a1);
    private TrainArt()
    {
    }
    private static Area body()
    {
        Area a = new Area(new RoundRectangle2D.Double(7, 14, 26, 5, 2, 2));
        a.add(new Area(new Rectangle2D.Double(10, 18, 20, 25)));
        Path2D.Double boiler = new Path2D.Double();
        boiler.moveTo(26, 23);
        boiler.lineTo(56, 23);
        boiler.quadTo(60, 23.5, 60, 28);
        boiler.lineTo(60, 34.5);
        boiler.quadTo(60, 36.5, 58, 37);
        boiler.lineTo(58, 43);
        boiler.lineTo(26, 43);
        boiler.closePath();
        a.add(new Area(boiler));
        a.add(new Area(new RoundRectangle2D.Double(37, 19, 7.5, 6, 2, 2)));
        a.add(new Area(new RoundRectangle2D.Double(49, 14, 8, 10, 2, 2)));
        a.add(new Area(new Rectangle2D.Double(13, 43, 33, 2)));
        for (double x : new double[] {21.5, 37.5}) a.add(new Area(new Ellipse2D.Double(x - 8, 36.8, 16, 16)));
        a.add(new Area(new Rectangle2D.Double(47, 43, 9, 3)));
        a.add(new Area(new Ellipse2D.Double(46.5, 41, 10, 10)));
        return a;
    }
    /**
     * Paints the marker in the square at (x, y) of edge {@code side}, in g's units under g's transform, with the halo
     * reaching {@code halo} past its white edge.
     */
    public static void paint(Graphics2D g, double x, double y, double side, double halo, boolean paused)
    {
        double u = side / 64;
        AffineTransform t = new AffineTransform(u, 0, 0, u, x, y);
        Shape body = t.createTransformedShape(BODY);
        Area white = new Area(new BasicStroke((float) (4 * u + 2 * halo), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            .createStrokedShape(body)), dark = new Area(body);
        white.add(dark);
        dark.subtract(new Area(t.createTransformedShape(WINDOW)));
        Graphics2D d = (Graphics2D) g.create();
        try
        {
            d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            d.setColor(Color.WHITE);
            d.fill(white);
            d.setColor(paused ? PAUSED : DARK);
            d.fill(dark);
        }
        finally
        {
            d.dispose();
        }
    }
}
