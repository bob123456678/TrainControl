package org.traincontrol.base;

/** A picture of a device on screen, redrawn when the device changes; the device drops it once it is off screen. */
public interface DeviceTile
{
    /** Redraws from the device's state; any thread (the tile moves its Swing work to the event thread). */
    void updateImage(boolean highlight);

    /** Whether its window still shows it; false drops it from the device on the next update. */
    boolean isParentVisible();

    /** Whether this tile, arriving, replaces `older`: the same square in the same window, `older` no longer displayable. */
    boolean replaces(DeviceTile older);

    /**
     * Drops from `registered` the tiles `arriving` replaces; nothing else can on the main window, whose parent is always
     * visible.  Where it cannot tell, it keeps the tile (a missed prune is a slow leak, a wrong one a dead tile).
     */
    static void forgetReplaced(java.util.Collection<? extends DeviceTile> registered, DeviceTile arriving)
    {
        if (registered == null || arriving == null) return;

        for (java.util.Iterator<? extends DeviceTile> i = registered.iterator(); i.hasNext();)
        {
            DeviceTile existing = i.next();

            if (existing != arriving && arriving.replaces(existing)) i.remove();
        }
    }
}
