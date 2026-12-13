package org.traincontrol.gui.util;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.ClipboardOwner;
import java.awt.datatransfer.Transferable;
import static org.testng.Assert.*;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.Test;
import support.OwnClipboard;

/**
 * `SystemClipboard` on its own, with a clipboard of the test's own in the door so the desktop's is never written.  Its
 * integration tests are `core.testClickingANoticeCopiesItsText` and the drag claims of `ui.testTheKeyboardDrag`.
 */
public class testSystemClipboard
{
    @AfterMethod(alwaysRun = true)
    public void giveBack() throws ReflectiveOperationException
    {
        OwnClipboard.giveBack();
    }

    /**
     * The door puts the text on the clipboard it holds exactly as given, spaces and all, and reports no failure.
     *
     * MUTATION: put `text.trim()` in the door's `StringSelection` and the spaces are lost.
     */
    @Test
    public void testACopyLandsAsGiven() throws Exception
    {
        Clipboard own = OwnClipboard.take();

        assertNull(SystemClipboard.copyToClipboard("  BR 86 "), "a copy to a free clipboard reported a failure");
        assertEquals(OwnClipboard.text(own), "  BR 86 ", "the copy did not land as given");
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

        OwnClipboard.take(new Clipboard("busy")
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
