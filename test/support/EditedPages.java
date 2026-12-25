package support;

import java.io.File;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.BeforeMethod;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;

/**
 * A test with a window of its own per claim over a fresh sandboxed copy of the five-page test layout, and the layout
 * editor opened on a page, watched, and its unsaved work made.
 */
public abstract class EditedPages extends PageWindowTest
{
    @BeforeMethod
    public void openTheWindow() throws Exception
    {
        startTheWindow(5);
    }

    /** An editor window, with what has been done to the window itself. */
    protected final class Watched
    {
        public final LayoutEditor window;
        public final AtomicInteger closedOrHidden = new AtomicInteger();

        public Watched(LayoutEditor window)
        {
            this.window = window;

            window.addWindowListener(new java.awt.event.WindowAdapter()
            {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }

                @Override
                public void windowClosed(java.awt.event.WindowEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }
            });

            window.addComponentListener(new java.awt.event.ComponentAdapter()
            {
                @Override
                public void componentHidden(java.awt.event.ComponentEvent e)
                {
                    closedOrHidden.incrementAndGet();
                }
            });
        }

        /** The page this window shows, from its title, or null when it is not showing. */
        public String page()
        {
            for (String page : model.getLayoutList())
            {
                if (shows(page)) return page;
            }

            return null;
        }

        public boolean shows(String page)
        {
            return window.isShowing() && (window.getTitle().startsWith(I18n.f("app.ui.windowLayoutEditorTitle", page))
                || window.getTitle().startsWith(I18n.f("autosetup.ui.windowTitle", page)));
        }

        /** The window was never closed, hidden or replaced. */
        public void wasNeverClosed()
        {
            assertEquals(closedOrHidden.get(), 0, "the editor window was closed or hidden: " + titles());

            assertTrue(window.isShowing(), "the editor window is gone: " + titles());

            assertEquals(editors().size(), 1, "more than one editor is open: " + titles());
        }

        /** The same window, on the same page, with its unsaved turn still there. */
        public void isAsItWas(String page) throws Exception
        {
            wasNeverClosed();

            assertTrue(shows(page), "the editor is not on " + page + ": " + titles());

            assertTrue(Components.onTheEventThread(window::canUndo), "the editor's unsaved work is gone");
        }
    }

    /** Opens the editor on this page in the mode wanted, without remembering the mode, and waits for it. */
    protected Watched editPage(final String page, final boolean autonomy) throws Exception
    {
        showInTheMainWindow(page);

        SwingUtilities.invokeAndWait(() -> ui.openLayoutEditor(page, autonomy, null));

        assertTrue(Components.waitFor(() -> editorOn(page) != null, 15000), "the editor did not open on " + page + ": "
            + titles());

        Components.settle();

        return new Watched(editorOn(page));
    }

    protected void showInTheMainWindow(final String page)
    {
        javax.swing.JComboBox<?> box = pageList();

        Components.select(box, page);

        assertTrue(Components.waitFor(() -> page.equals(String.valueOf(box.getSelectedItem())), 5000),
            "precondition: the page list would not show " + page);

        Components.settle();
    }

    /** The main window's page list. */
    protected javax.swing.JComboBox<?> pageList()
    {
        final String first = model.getLayoutList().get(0);

        javax.swing.JComboBox<?> box = Components.find(ui, javax.swing.JComboBox.class, b ->
        {
            for (int i = 0; i < b.getItemCount(); i++)
            {
                if (first.equals(String.valueOf(b.getItemAt(i)))) return true;
            }

            return false;
        });

        assertNotNull(box, "the window has no page list");

        return box;
    }

    /** Turns a track square, so the editor has unsaved work; returns its x, y and new orientation. */
    protected static int[] turnASquare(Watched editor) throws Exception
    {
        LayoutLabel square = Components.find(editor.window, LayoutLabel.class,
            l -> l.getComponent() != null && !l.getComponent().isText());

        assertNotNull(square, "precondition: the page has no track square to turn");

        final org.traincontrol.base.LayoutDiagramComponent tile = square.getComponent();

        final int was = tile.getOrientation();

        SwingUtilities.invokeAndWait(() -> editor.window.rotate(square));

        assertTrue(Components.onTheEventThread(editor.window::canUndo), "precondition: the turn left nothing unsaved");

        final int now = Components.onTheEventThread(() -> square.getComponent().getOrientation());

        assertTrue(now != was, "precondition: the turn did not change the square's orientation");

        return new int[] {tile.getX(), tile.getY(), now};
    }

    protected static List<LayoutEditor> editors()
    {
        return support.EditorWindow.editors();
    }

    protected static List<String> titles()
    {
        return support.EditorWindow.titles();
    }

    /** The editor that is showing this page, or null. */
    protected static LayoutEditor editorOn(String page)
    {
        return support.EditorWindow.editorOn(page);
    }

    protected File pageFile(String page)
    {
        return new File(sandbox.getFolder(), "config/gleisbilder/" + page + ".cs2");
    }
}
