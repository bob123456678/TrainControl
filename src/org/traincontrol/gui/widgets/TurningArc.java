package org.traincontrol.gui.widgets;

import java.awt.Component;
import org.traincontrol.util.ImageUtil;

/** A three-quarter circle that turns a step each frame (FR-077). */
public final class TurningArc implements javax.swing.Icon
{
    /** How often whoever shows one advances it, so the marks turn at one rate. */
    public static final int FRAME_MS = 60;

    private final int size;
    private final java.awt.Color color;
    private int angle;

    public TurningArc(int size)
    {
        this(size, new java.awt.Color(90, 90, 90));
    }

    public TurningArc(int size, java.awt.Color color)
    {
        this.size = size;
        this.color = color;
    }

    public void advance()
    {
        this.angle = (this.angle + 330) % 360;
    }

    @Override
    public void paintIcon(Component c, java.awt.Graphics g, int x, int y)
    {
        java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();

        try
        {
            // About the arc's own center, exact coordinates and pure strokes, inset by half the stroke so no frame
            // is clipped (MT-650): whole-pixel `drawArc` made the ring step as it turned.
            ImageUtil.smooth(g2);

            float stroke = Math.max(2f, size / 6f);
            g2.setStroke(new java.awt.BasicStroke(stroke,
                java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            g2.setColor(color);

            double inset = stroke / 2.0 + 0.5;
            g2.draw(new java.awt.geom.Arc2D.Double(x + inset, y + inset, size - 2 * inset, size - 2 * inset,
                angle, 270, java.awt.geom.Arc2D.OPEN));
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
}
