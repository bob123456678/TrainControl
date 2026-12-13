package org.traincontrol.gui.util;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.lang.reflect.Field;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;

/**
 * `SystemClipboard` on its own, with a clipboard of the test's own in the door so the desktop's is never written.  Its
 * integration tests are `core.testClickingANoticeCopiesItsText` and the drag claims of `ui.testTheKeyboardDrag`.
 */
public class testSystemClipboard
{
    /** Puts `clipboard` in the door, as support.OwnClipboard does for the window tests; null gives the desktop's back. */
    private static Clipboard own(Clipboard clipboard) throws ReflectiveOperationException
    {
        Field field = SystemClipboard.class.getDeclaredField("clipboard");
        field.setAccessible(true);
        field.set(null, clipboard);

        return clipboard;
    }

    @AfterMethod(alwaysRun = true)
    public void giveBack() throws ReflectiveOperationException
    {
        own(null);
    }

    /**
     * The door puts the text on the clipboard it holds exactly as given, spaces and all, and reports no failure.
     *
     * MUTATION: put `text.trim()` in the door's `StringSelection` and the spaces are lost.
     */
    @Test
    public void testACopyLandsAsGiven() throws Exception
    {
        Clipboard own = own(new Clipboard("the test's own"));

        assertNull(SystemClipboard.copyToClipboard("  BR 86 "), "a copy to a free clipboard reported a failure");
        assertEquals(own.getData(DataFlavor.stringFlavor), "  BR 86 ", "the copy did not land as given");
    }

    /**
     * A clipboard another program holds open throws `IllegalStateException` on a write; the door hands that exception
     * back for its caller to log instead of throwing it into a drag or a click.
     *
     * MUTATION: make the door's catch `throw e;` instead of `return e;` and the busy clipboard's exception escapes.
     */
    @Test
    public void testABusyClipboardComesBackAsTheReturnedException() throws Exception
    {
        final IllegalStateException busy = new IllegalStateException("held by another program");

        own(new Clipboard("busy")
        {
            @Override
            public synchronized void setContents(Transferable contents, ClipboardOwner owner)
            {
                throw busy;
            }
        });

        assertSame(SystemClipboard.copyToClipboard("BR 86"), busy, "the busy clipboard's exception did not come back");
    }
}
