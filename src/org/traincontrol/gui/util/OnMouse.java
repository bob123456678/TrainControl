package org.traincontrol.gui.util;

import java.awt.Container;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

/**
 * Mouse adapters that hear one event and hand it to a lambda, for listeners that override a single method.  Three, no
 * more: a fourth of the same shape is a copy testNoNewCopies counts.  And where the pointer is.
 */
public final class OnMouse
{
    private OnMouse()
    {
    }

    public static MouseAdapter clicked(Consumer<MouseEvent> then)
    {
        return new MouseAdapter() { @Override public void mouseClicked(MouseEvent e) { then.accept(e); } };
    }

    public static MouseAdapter pressed(Consumer<MouseEvent> then)
    {
        return new MouseAdapter() { @Override public void mousePressed(MouseEvent e) { then.accept(e); } };
    }

    public static MouseAdapter released(Consumer<MouseEvent> then)
    {
        return new MouseAdapter() { @Override public void mouseReleased(MouseEvent e) { then.accept(e); } };
    }

    /** Where the pointer is over this or what it holds, or null: also between two screens, where Java itself throws. */
    public static Point over(Container on)
    {
        return MouseInfo.getPointerInfo() == null ? null : on.getMousePosition(true);
    }
}
