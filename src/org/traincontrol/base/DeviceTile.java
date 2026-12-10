package org.traincontrol.base;

/** A device's picture on screen, redrawn when the device changes. */
public interface DeviceTile
{
    /** Redraws from the device's state, on any thread. */
    void updateImage(boolean highlight);

    /** False drops it from the device on its next update. */
    boolean isParentVisible();

    /** Whether this tile, arriving, replaces `older`: same square, same window, `older` no longer displayable. */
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
}
