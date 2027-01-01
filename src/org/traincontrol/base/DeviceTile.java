package org.traincontrol.base;

/** A device's picture on screen. */
public interface DeviceTile
{
    /** Redraws from the device's state; any thread (the tile moves its Swing work to the event thread). */
    void updateImage(boolean highlight);

    /** False once its window is closed: the device drops it on its next update. */
    boolean isParentVisible();

    /** Whether this tile, arriving, replaces `older` (same square and window, `older` no longer displayable). */
    boolean replaces(DeviceTile older);

    /** Drops what `arriving` replaces; a tile it cannot place stays. */
    static void forgetReplaced(java.util.Collection<? extends DeviceTile> registered, DeviceTile arriving)
    {
        if (registered == null || arriving == null) return;
        for (java.util.Iterator<? extends DeviceTile> i = registered.iterator(); i.hasNext();)
        {
            DeviceTile existing = i.next();
            if (existing != arriving && arriving.replaces(existing)) i.remove();
        }
    }

    /** Redraws a device's tiles and drops those whose window is closed.  No thread of its own: it would widen races. */
    static void updateAll(java.util.Collection<? extends DeviceTile> registered, boolean highlight)
    {
        for (java.util.Iterator<? extends DeviceTile> i = registered.iterator(); i.hasNext();)
        {
            DeviceTile tile = i.next();
            tile.updateImage(highlight);
            if (!tile.isParentVisible()) i.remove();
        }
    }
}
