package org.traincontrol.gui.widgets;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
/**
 * The lamp, Adam's design 44 (FR-232): a mast on the left with a gooseneck into a long head reaching right, gray glass
 * under the head, yellow when lit with four rays below it.  Coordinates are fractions of the square, mirrored.
 */
final class LampArt implements TileArt.Family
{
    /** The glass off, and the light: today's lamp yellow, for the glass and the rays. */
    private static final Color GLASS = new Color(0x999999), LIGHT = new Color(0xffff00);
    private static final double TILT = Math.toRadians(10), NECK_X = 0.71, NECK_Y = 0.20, LENGTH = 0.60, CAP = 0.07;
    /** The glass under the head, in the head's own frame: its near end, top, length and height. */
    private static final double GLASS_X = 0.03 - LENGTH, GLASS_Y = 0.025, GLASS_W = 0.52, GLASS_H = 0.17;
    @Override
    public boolean draws(String kind)
    {
        return kind.equals("lamp");
    }
    @Override
    public void draw(TilePen p, String kind, int state)
    {
        int s = p.s;
        boolean lit = state == 1;
        AffineTransform square = new AffineTransform(-s, 0, 0, s, s, 0), head = new AffineTransform(square);
        head.translate(NECK_X, NECK_Y);
        head.rotate(TILT);
        Shape glass = head.createTransformedShape(new RoundRectangle2D.Double(GLASS_X, GLASS_Y, GLASS_W, GLASS_H, 0.06,
            0.06));
        p.g.setColor(lit ? LIGHT : GLASS);
        p.g.fill(glass);
        p.g.setColor(Color.BLACK);
        p.g.setStroke(new BasicStroke((float) Math.max(1.5, s / 24.0), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        p.g.draw(glass);
        p.g.fill(head.createTransformedShape(new RoundRectangle2D.Double(-LENGTH, -CAP / 2, LENGTH + 0.03, CAP, CAP,
            CAP)));
        double mx = NECK_X + 0.11 * Math.cos(TILT), my = NECK_Y + 0.11 * Math.sin(TILT);
        Path2D.Double mast = new Path2D.Double();
        mast.moveTo(mx, 0.55);
        mast.lineTo(mx, my + 0.12);
        mast.quadTo(mx, my, NECK_X, NECK_Y);
        p.g.setStroke(new BasicStroke((float) Math.max(2, s * 0.07), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        p.g.draw(square.createTransformedShape(mast));
        Path2D.Double foot = new Path2D.Double();
        foot.moveTo(mx - 0.055, 0.885);
        foot.lineTo(mx + 0.055, 0.885);
        foot.lineTo(mx + 0.04, 0.50);
        foot.lineTo(mx - 0.04, 0.50);
        foot.closePath();
        p.g.fill(square.createTransformedShape(foot));
        p.g.fill(square.createTransformedShape(new Ellipse2D.Double(mx - 0.13, 0.83, 0.26, 0.10)));
        if (!lit) return;
        p.g.setColor(LIGHT);
        p.g.setStroke(new BasicStroke((float) Math.max(2.2, 0.05 * s), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (int i = 0; i < 4; i++) // along the glass at its eighths, a gap below it, fanned out from the middle
        {
            double x = GLASS_X + GLASS_W * (i + 0.5) / 4, y = GLASS_Y + GLASS_H + 0.07;
            double angle = Math.toRadians(105 - 10 * i);
            p.g.draw(head.createTransformedShape(new Line2D.Double(x, y, x + 0.14 * Math.cos(angle), y + 0.14
                * Math.sin(angle))));
        }
    }
}
