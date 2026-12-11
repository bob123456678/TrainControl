package org.traincontrol.gui.layout;

import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.JPanel;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.PositionAwareJFrame;
import org.traincontrol.util.I18n;

/**
 * Popup representing a track diagram
 * @author Adam
 */
public class LayoutPopupWindow extends PositionAwareJFrame
{
    private final TrainControlUI parent;
    private final int size;
    private LayoutDiagram layout;
    
    /**
     * Popup window showing train layouts
     * @param l reference to the layout
     * @param size size of each tile, in pixels
     */
    public LayoutPopupWindow(LayoutDiagram l, int size, TrainControlUI ui)
    {
        // Window positions are saved under the key users already have (FR-241)
        super("LayoutPopupUI");
        initComponents();
        ApplicationLook.applyWindowIcon(this);
        
        this.ExtLayoutPanel.setLayout(new FlowLayout());
        this.parent = ui;
        this.size = size;
        this.layout = l;
    }

    // The grid on screen now, so that the next one can tell it to stop, and whether it was drawn with the addresses and
    // the page's text then: the track editor turns and moves the page object itself, so it no longer says what was drawn
    private LayoutGrid grid;
    private boolean drawnWithAddresses;
    private String drawnText;
    
    /**
     * Draws the page into the window.
     *
     * @param fit whether to size the window to the page and keep where it stands, false for a redraw of the captions
     * alone (OB-341)
     */
    private void drawGrid(boolean fit)
    {
        // The grid being replaced is told to stop first: a LayoutGrid keeps two Swing timers (show the diagram when its
        // tiles have decoded, put up a spinner if slow) that go on firing after the panel is emptied, dropping a
        // spinner into the page the NEW grid just drew.  Every place that builds a grid over an existing panel does
        // this.
        if (this.grid != null) this.grid.discard();

        // Not emptied here, the grid does it at the right moment: emptying the panel before the build leaves it blank
        // for the whole of it (the image decoding), which is the flicker.

        LayoutGrid grid = new LayoutGrid(this.layout, size,
            this.ExtLayoutPanel, 
            this,
            true, parent);
        
        this.grid = grid;
        this.drawnWithAddresses = this.layout.getShowAddress();
        this.drawnText = TrainControlUI.textOf(this.layout);

        // Half a square at a time on both axes, as the main window's diagram (MT-726, MT-727)
        LayoutGrid.scrollHalfASquareAtATime(this.jScrollPane1, size);

        setTitle(titleWith(this.parent.getWindowTitleString()));

        // A caption redraw is not a new page: the window stays as the operator left it and what is remembered for it is
        // theirs; packing it to its natural size and saving that would undo a size they had chosen (OB-341).
        if (fit)
        {
            // Scale the popup according to the size of the layout
            this.setPreferredSize(new Dimension(grid.maxWidth + 100, grid.maxHeight + 100));
            pack();

            // Remember window location for different layouts and sizes
            this.setWindowIndex(this.layout.getName()+ "_" + this.getLayoutSize());

            // Only load location once
            if (!this.isLoaded())
            {
                loadWindowBounds();
            }

            saveWindowBounds();
        }
    }

    /** The squares on screen paired with a page read again's that draws the same (FR-216), else null. */
    private Map<LayoutDiagramComponent, LayoutDiagramComponent> sameSquares(LayoutDiagram page)
    {
        if (this.grid == null || page == null || !page.getName().equals(this.layout.getName())
            || page.getShowAddress() != this.drawnWithAddresses || this.drawnText == null
            || !this.drawnText.equals(TrainControlUI.textOf(page))
            || !this.grid.captionsAreAsBuilt()) return null;

        List<LayoutDiagramComponent> was = this.layout.getAll(), now = page.getAll();
        Map<LayoutDiagramComponent, LayoutDiagramComponent> same = new IdentityHashMap<>();
        for (int i = 0; was.size() == now.size() && i < was.size(); i++)
        {
            LayoutDiagramComponent a = was.get(i), b = now.get(i);
            if (a.getX() != b.getX() || a.getY() != b.getY()
                || !Objects.equals(a.getLinkPageName(), b.getLinkPageName())) return null;
            same.put(a, b);
        }
        return was.size() == now.size() ? same : null;
    }
    
    /**
     * Whether the setup still gives every square of the grid on screen the caption it was drawn with (OB-341); false
     * for a window not drawn yet.
     */
    public boolean captionsAreAsBuilt()
    {
        return this.grid != null && this.grid.captionsAreAsBuilt();
    }

    /** The grid on screen, or null before the first drawing. */
    public LayoutGrid grid()
    {
        return this.grid;
    }

    /**
     * Whether the model holds this window's page as a new object, found as `pageNow` finds it: a sync from a local
     * folder reads every page again, a page renamed there too.
     */
    public boolean showsAPageReadAgain()
    {
        LayoutDiagram now = pageNow();

        return now != null && now != this.layout;
    }

    /** Whether the model has this window's page no longer (OB-466). */
    public boolean showsAPageThatIsGone()
    {
        return pageNow() == null;
    }

    /** This window's page as the model holds it now, by name, else by page ID (a rename keeps it); null once gone. */
    private LayoutDiagram pageNow()
    {
        LayoutDiagram byName = this.parent.getModel().getLayout(this.layout.getName());

        if (byName != null || this.layout.getPageId() == null) return byName;

        for (String name : this.parent.getModel().getLayoutList())
        {
            LayoutDiagram page = this.parent.getModel().getLayout(name);

            if (page != null && this.layout.getPageId().equals(page.getPageId())) return page;
        }

        return null;
    }

    /** Closes the window for good, its grid stopped first. */
    public void close()
    {
        if (this.grid != null) this.grid.discard();

        setVisible(false);
        dispose();
    }

    public String getLayoutTitle()
    {
        return this.layout.getName();
    }

    /**
     * The window's title: the page's name, the loaded autonomy configuration in brackets when there is one (FR-127),
     * then the locomotive text.
     *
     * @param locomotive what follows the page: the active locomotive's text, or ""
     * @return the title
     */
    public String titleWith(String locomotive)
    {
        String configuration = this.parent.getActiveDiagramConfiguration();

        return (configuration == null ? getLayoutTitle()
            : I18n.f("app.ui.windowPopupTitleConfiguration", getLayoutTitle(), configuration)) + locomotive;
    }

    /**
     * Sets the title again, for a configuration loaded, switched, renamed or unloaded while the window is open (FR-127).
     * Event thread only.
     */
    public void refreshTitle()
    {
        setTitle(titleWith(this.parent.getWindowTitleString()));
    }
    
    /** Draws the page, sized to it; `TrainControlUI.showLayoutPopup` shows the window once it has its captions. */
    public void render()
    {
        this.setAlwaysOnTop(parent.isAlwaysOnTop());
        drawGrid(true);
        // Hide the window on close so that LayoutLabels know they can be deleted
        addWindowListener(new WindowAdapter()
        {
            @Override
            public void windowClosing(WindowEvent e)
            {
                e.getComponent().setVisible(false);
            }
        });
    }
    
    /**
     * Draws the page again after an edit, sized to it again only when its size changed: a size chosen stays.  A page
     * that draws as the one on screen keeps its grid (FR-216).
     */
    public void refreshDiagram()
    {
        LayoutDiagram now = pageNow();

        this.goToLayoutPage(shownPlace(), now != null
            && (now.getSx() != this.layout.getSx() || now.getSy() != this.layout.getSy()), true);
    }

    /**
     * This window's page in the shown list, found as `pageNow` finds it, or -1 once it is gone: a place saved earlier
     * is stale once pages have moved, and an arrow's number is a place in another list.
     */
    private int shownPlace()
    {
        LayoutDiagram now = pageNow();

        return now == null ? -1 : this.parent.getModel().getLayoutList().indexOf(now.getName());
    }

    /**
     * Draws the page again for the captions on it alone, keeping the window's size and place and saving nothing
     * (OB-341); a page that draws as the one on screen keeps its grid.
     */
    public void refreshCaptions()
    {
        this.goToLayoutPage(shownPlace(), false, true);
    }
    
    /**
     * Updates the layout page
     * @param index the page's place in the list the window shows
     */
    public void goToLayoutPage(int index)
    {
        this.goToLayoutPage(index, true, false);
    }

    /**
     * Goes to the page a link tile leads to, found by the page ID it carries (FR-175); a link to nothing clicks to
     * nothing, and one to a page that is gone says so in the log.
     */
    public void followLink(org.traincontrol.base.LayoutDiagramComponent link)
    {
        String page = link.getLinkPageName();

        if (page == null)
        {
            if (link.linksToAPageThatIsGone()) this.parent.getModel().logf("layout.ui.errorLinkedPageGone", link.getLinkPageId());

            return;
        }

        this.goToLayoutPage(this.parent.getModel().getLayoutList().indexOf(page), true, false);
    }

    /**
     * Updates the layout page.
     *
     * @param index the page
     * @param fit whether to size the window to it, as `drawGrid` says
     * @param keepTheSame whether a page with the `sameSquares` keeps the grid, held as the page shown (a page read
     * again is redrawn) and its title set
     */
    private void goToLayoutPage(int index, boolean fit, boolean keepTheSame)
    {
        javax.swing.SwingUtilities.invokeLater( () -> 
        {
            int page = index + 1;

            if (index < this.parent.getModel().getLayoutList().size() && index >= 0)
            {
                LayoutDiagram shown = this.parent.getModel().getLayout(
                    this.parent.getModel().getLayoutList().get(index));

                // A reread may have removed the page since the list was read
                if (shown == null)
                {
                    this.parent.getModel().logf("layout.ui.logPopupLayoutPageNotExist", page);
                    return;
                }

                Map<LayoutDiagramComponent, LayoutDiagramComponent> same = keepTheSame ? sameSquares(shown) : null;
                boolean kept = same != null && this.grid.keep(same);
                this.layout = shown;

                if (kept)
                {
                    refreshTitle();
                }
                else
                {
                    this.parent.getModel().logf("layout.ui.logPopupLayoutUpdate", page);
                    drawGrid(fit);
                    // Update auto layout station labels on the track diagram
                    this.parent.updateVisiblePoints();
                }

                this.repaint();
            }
            else
            {
                this.parent.getModel().logf("layout.ui.logPopupLayoutPageNotExist", page);
            }
        });
    }
    
    public int getLayoutSize()
    {
        return this.size;
    }

    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jScrollPane1 = new javax.swing.JScrollPane();
        ExtLayoutPanel = new javax.swing.JPanel();

        setIconImage(Toolkit.getDefaultToolkit().getImage(TrainControlUI.class.getResource("resources/locicon.png")));
        setMinimumSize(new java.awt.Dimension(150, 150));
        addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyPressed(java.awt.event.KeyEvent evt) {
                formKeyPressed(evt);
            }
        });

        ExtLayoutPanel.setBackground(new java.awt.Color(255, 255, 255));
        ExtLayoutPanel.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                ExtLayoutPanelMouseClicked(evt);
            }
        });

        javax.swing.GroupLayout ExtLayoutPanelLayout = new javax.swing.GroupLayout(ExtLayoutPanel);
        ExtLayoutPanel.setLayout(ExtLayoutPanelLayout);
        ExtLayoutPanelLayout.setHorizontalGroup(
            ExtLayoutPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 368, Short.MAX_VALUE)
        );
        ExtLayoutPanelLayout.setVerticalGroup(
            ExtLayoutPanelLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 266, Short.MAX_VALUE)
        );

        jScrollPane1.setViewportView(ExtLayoutPanel);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jScrollPane1)
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jScrollPane1)
                .addContainerGap())
        );

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void formKeyPressed(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_formKeyPressed
        parent.childWindowKeyEvent(evt);
    }//GEN-LAST:event_formKeyPressed

    private void ExtLayoutPanelMouseClicked(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_ExtLayoutPanelMouseClicked
        if (evt.getButton() == MouseEvent.BUTTON3)
        {
            // Same as the main window: the menu carries the setup now, so it is offered whether or not
            // a layout has been built yet
            DiagramAutonomyContextMenu.showFor(parent, null, null,
                evt.getComponent(), evt.getX(), evt.getY());
        }
    }//GEN-LAST:event_ExtLayoutPanelMouseClicked

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JPanel ExtLayoutPanel;
    private javax.swing.JScrollPane jScrollPane1;
    // End of variables declaration//GEN-END:variables
}
