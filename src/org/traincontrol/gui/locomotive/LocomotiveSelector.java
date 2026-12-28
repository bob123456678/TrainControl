package org.traincontrol.gui.locomotive;

import org.traincontrol.base.Locomotive;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Toolkit;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.function.BooleanSupplier;
import javax.swing.JCheckBox;
import javax.swing.JPanel;
import org.traincontrol.gui.util.CoalescedWorker;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.marklin.file.StationPictures;
import org.traincontrol.model.ViewListener;

/**
 *
 * @author Adam
 */
public final class LocomotiveSelector extends javax.swing.JFrame
{
    // The application's look and feel, before this class can be instantiated.  A static block, not the constructor:
    // JFrame's constructor creates the root pane before any constructor body here, so a look and feel installed later
    // leaves a cold-built window (a test's) with Metal's title bar instead of FlatLaf's.  Headless-guarded: a static
    // initializer that throws leaves the class unusable.
    static
    {
        if (!java.awt.GraphicsEnvironment.isHeadless()) ApplicationLook.installLookAndFeel();
    }

    /** What the locomotive database, its tiles and their menu reach of the main window. */
    public interface Main extends LocomotiveMenuItems.Main, org.traincontrol.gui.util.FeatureMain
    {
        void childWindowKeyEvent(KeyEvent evt);
        void doSync(Component c);
        boolean isAlwaysOnTop();
        boolean openAddLocomotive();
        List<String> getAllLocButtonMappings(Locomotive l);
        void loadPicture(StationPictures.Turn turn, String url, int size, int maxHeight, BooleanSupplier still, Runnable work);
        javax.swing.ImageIcon getLocIcon(String url, int size) throws java.io.IOException;
        Integer getKeyForCurrentButton();
        LocomotiveSelector getLocSelector();
        void itemsPressFromWindow(Component menu, java.awt.Window from);
        void mapLocToCurrentButton(String s);
    }

    private final ViewListener model;
    private final Main parent;

    /** Another object for each list built, so the pictures of the one before are no longer loaded. */
    volatile Object list;
    
    // The padding beween locomotive buttons
    private static final int PADDING = 6;
    
    // How quickly we scroll through the window
    private static final int SCROLL_SPEED = 25;
        
    /**
     * Creates new form LocomotiveSelector
     */
    public LocomotiveSelector(ViewListener model, Main ui)
    {
        this.model = model;
        this.parent = ui;

        initComponents();
        ApplicationLook.applyWindowIcon(this);
    }
    
    /**
     * Gets the assignment checkbox
     */
    public JCheckBox getClickToAssign()
    {
        return this.clickToAssign;
    }
    
    /**
     * Returns the list of locomotives
     */
    public JPanel getMainLocList()
    {
        return MainLocList;
    }
    
    /**
     * Returns the main UI
     */
    public Main getUI()
    {
        return parent;
    }
    
    public void init()
    {
        // For some reason, the color set in the form gets ignored
        getContentPane().setBackground(new Color(238,238,238));
        
        pack();
        
        refreshLocSelectorList();
        
        this.LocFilterBox.requestFocus();
    }

    public synchronized void refreshLocSelectorList()
    {
        // singlePass, not invokeLater: see CoalescedWorker.singlePass.
        CoalescedWorker.singlePass(() -> 
        {
            this.MainLocList.removeAll();
            this.list = new Object();

            this.MainLocList.setLayout(new FlowLayout(FlowLayout.LEFT, PADDING, PADDING));

            List<Locomotive> locs = this.model.getLocomotives();
            locs.sort((Locomotive l1, Locomotive l2) ->
            {
                return l1.getName().compareTo(l2.getName());
            });
            
            for (Locomotive l : locs)
            {
                LocomotiveSelectorItem loc = new LocomotiveSelectorItem(l, this);

                this.MainLocList.add(loc);
                loc.setVisible(true);
            }

            // this.LocFilterBox.setText("");
            filterLocList();     
        });
    }
    
    synchronized private void filterLocList()
    {
        // singlePass, not invokeLater, the other half of the refresh: otherwise a refresh was two events, and with a
        // filter typed (the box is not cleared) the intermediate pass flashed the whole roster.
        CoalescedWorker.singlePass(() ->
        {
            String filter = this.LocFilterBox.getText().toLowerCase();
        
            for (Component b : this.MainLocList.getComponents())
            {
                LocomotiveSelectorItem bb = (LocomotiveSelectorItem) b;
                if ("".equals(filter) || bb.getText().toLowerCase().contains(filter) || bb.getAddr().toLowerCase().contains(filter))
                {
                    b.setVisible(true);
                }
                else
                {
                    b.setVisible(false);
                }
            }

            updateScrollArea();
        });
    }
    
    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        locListLabel = new javax.swing.JLabel();
        LocFilterBox = new javax.swing.JTextField();
        renameLabel = new javax.swing.JLabel();
        LocScroller = new javax.swing.JScrollPane();
        MainLocList = new javax.swing.JPanel();
        SyncWithCS = new javax.swing.JButton();
        closeOnLocSel = new javax.swing.JCheckBox();
        addLocomotive = new javax.swing.JButton();
        clickToAssign = new javax.swing.JCheckBox();

        java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("org/traincontrol/resources/messages"); // NOI18N
        setTitle(bundle.getString("app.ui.locomotiveSelector")); // NOI18N
        setAutoRequestFocus(false);
        setBackground(new java.awt.Color(238, 238, 238));
        setForeground(new java.awt.Color(238, 238, 238));
        setIconImage(Toolkit.getDefaultToolkit().getImage(
            LocomotiveSelector.class.getResource("/org/traincontrol/gui/resources/locicon.png")));
        setMaximumSize(new java.awt.Dimension(4000, 4000));
        setMinimumSize(new java.awt.Dimension(730, 630));
        addFocusListener(new java.awt.event.FocusAdapter() {
            public void focusGained(java.awt.event.FocusEvent evt) {
                formFocusGained(evt);
            }
        });
        addComponentListener(new java.awt.event.ComponentAdapter() {
            public void componentResized(java.awt.event.ComponentEvent evt) {
                formComponentResized(evt);
            }
            public void componentShown(java.awt.event.ComponentEvent evt) {
                formComponentShown(evt);
            }
        });
        addWindowStateListener(new java.awt.event.WindowStateListener() {
            public void windowStateChanged(java.awt.event.WindowEvent evt) {
                formWindowStateChanged(evt);
            }
        });
        addWindowFocusListener(new java.awt.event.WindowFocusListener() {
            public void windowGainedFocus(java.awt.event.WindowEvent evt) {
                formWindowGainedFocus(evt);
            }
            public void windowLostFocus(java.awt.event.WindowEvent evt) {
            }
        });
        addWindowListener(new java.awt.event.WindowAdapter() {
            public void windowActivated(java.awt.event.WindowEvent evt) {
                formWindowActivated(evt);
            }
            public void windowClosing(java.awt.event.WindowEvent evt) {
                formWindowClosing(evt);
            }
        });
        addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyPressed(java.awt.event.KeyEvent evt) {
                formKeyPressed(evt);
            }
        });

        locListLabel.setFont(new java.awt.Font("Segoe UI Semibold", 0, 13)); // NOI18N
        locListLabel.setForeground(new java.awt.Color(0, 0, 155));
        locListLabel.setText(bundle.getString("loc.ui.assignToActiveButton")); // NOI18N

        LocFilterBox.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        LocFilterBox.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyReleased(java.awt.event.KeyEvent evt) {
                LocFilterBoxKeyReleased(evt);
            }
            public void keyTyped(java.awt.event.KeyEvent evt) {
                LocFilterBoxKeyTyped(evt);
            }
        });

        renameLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        renameLabel.setForeground(new java.awt.Color(0, 0, 155));
        renameLabel.setText(bundle.getString("loc.ui.filterList")); // NOI18N

        LocScroller.setHorizontalScrollBar(null);
        LocScroller.setMaximumSize(null);
        LocScroller.setMinimumSize(new java.awt.Dimension(670, 500));
        LocScroller.setPreferredSize(new java.awt.Dimension(670, 1000));

        MainLocList.setBackground(new java.awt.Color(238, 238, 238));
        MainLocList.setMaximumSize(null);
        MainLocList.setMinimumSize(new java.awt.Dimension(670, 600));
        MainLocList.setPreferredSize(new java.awt.Dimension(670, 600));
        MainLocList.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyPressed(java.awt.event.KeyEvent evt) {
                MainLocListKeyPressed(evt);
            }
        });

        javax.swing.GroupLayout MainLocListLayout = new javax.swing.GroupLayout(MainLocList);
        MainLocList.setLayout(MainLocListLayout);
        MainLocListLayout.setHorizontalGroup(
            MainLocListLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 742, Short.MAX_VALUE)
        );
        MainLocListLayout.setVerticalGroup(
            MainLocListLayout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGap(0, 600, Short.MAX_VALUE)
        );

        LocScroller.setViewportView(MainLocList);

        SyncWithCS.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        SyncWithCS.setText(bundle.getString("loc.ui.syncWithCSDatabase")); // NOI18N
        SyncWithCS.setFocusable(false);
        SyncWithCS.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                SyncWithCSActionPerformed(evt);
            }
        });

        closeOnLocSel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        closeOnLocSel.setSelected(true);
        closeOnLocSel.setText(bundle.getString("loc.ui.closeOnAssignment")); // NOI18N
        closeOnLocSel.setFocusPainted(false);

        addLocomotive.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        addLocomotive.setText(bundle.getString("loc.ui.addLocomotive")); // NOI18N
        addLocomotive.setFocusable(false);
        addLocomotive.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                addLocomotiveActionPerformed(evt);
            }
        });

        clickToAssign.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        clickToAssign.setSelected(true);
        clickToAssign.setText(bundle.getString("loc.ui.clickToAssign")); // NOI18N
        clickToAssign.setToolTipText(bundle.getString("loc.ui.tooltip.clickToAssignHelp")); // NOI18N
        clickToAssign.setFocusPainted(false);

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(LocScroller, javax.swing.GroupLayout.DEFAULT_SIZE, 770, Short.MAX_VALUE)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(locListLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(clickToAssign)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(closeOnLocSel))
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(renameLabel)
                        .addGap(15, 15, 15)
                        .addComponent(LocFilterBox, javax.swing.GroupLayout.PREFERRED_SIZE, 232, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(addLocomotive)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(SyncWithCS)))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(javax.swing.GroupLayout.Alignment.TRAILING, layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(locListLabel)
                    .addComponent(closeOnLocSel)
                    .addComponent(clickToAssign))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(LocScroller, javax.swing.GroupLayout.DEFAULT_SIZE, 575, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(LocFilterBox, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(renameLabel)
                    .addComponent(SyncWithCS)
                    .addComponent(addLocomotive))
                .addContainerGap())
        );

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void formKeyPressed(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_formKeyPressed
        if (evt.getKeyCode() == KeyEvent.VK_ESCAPE)
        {
            this.setVisible(false);
        }
        else
        {
            parent.childWindowKeyEvent(evt);
        }
    }//GEN-LAST:event_formKeyPressed

    private void MainLocListKeyPressed(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_MainLocListKeyPressed
        if (evt.getKeyCode() == KeyEvent.VK_ESCAPE)
        {
            this.setVisible(false);
        }
        else
        {
            parent.childWindowKeyEvent(evt);
        }
    }//GEN-LAST:event_MainLocListKeyPressed

    private void LocFilterBoxKeyReleased(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_LocFilterBoxKeyReleased
        
        boolean controlPressed = (evt.getModifiers() & KeyEvent.CTRL_MASK) != 0 || (evt.getModifiers() & KeyEvent.CTRL_DOWN_MASK) != 0;

        if (evt.getKeyCode() == KeyEvent.VK_ESCAPE)
        {
            this.setVisible(false);
        }
        // Show add locomotive window, or quick find window
        else if (controlPressed && (evt.getKeyCode() == KeyEvent.VK_D || evt.getKeyCode() == KeyEvent.VK_F))
        {
            parent.childWindowKeyEvent(evt);
        }
        else
        {
            filterLocList();
        }
    }//GEN-LAST:event_LocFilterBoxKeyReleased

    private void LocFilterBoxKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_LocFilterBoxKeyTyped
        // getKeyCode() is VK_UNDEFINED for every KEY_TYPED event, so Escape cannot be handled here: it is handled for
        // this window by LocFilterBoxKeyReleased, formKeyPressed and MainLocListKeyPressed.
        filterLocList();
    }//GEN-LAST:event_LocFilterBoxKeyTyped

    private void formComponentResized(java.awt.event.ComponentEvent evt) {//GEN-FIRST:event_formComponentResized
        updateScrollArea();
    }//GEN-LAST:event_formComponentResized

    private void SyncWithCSActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_SyncWithCSActionPerformed
        this.parent.doSync(this);
        this.LocFilterBox.setText("");
    }//GEN-LAST:event_SyncWithCSActionPerformed

    private void formComponentShown(java.awt.event.ComponentEvent evt) {//GEN-FIRST:event_formComponentShown
        updateScrollArea();
    }//GEN-LAST:event_formComponentShown

    private void formWindowStateChanged(java.awt.event.WindowEvent evt) {//GEN-FIRST:event_formWindowStateChanged
        updateScrollArea();
    }//GEN-LAST:event_formWindowStateChanged

    private void formFocusGained(java.awt.event.FocusEvent evt) {//GEN-FIRST:event_formFocusGained
        updateScrollArea();
    }//GEN-LAST:event_formFocusGained

    private void addLocomotiveActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_addLocomotiveActionPerformed
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            this.parent.openAddLocomotive();

            // this.toBack();
            // this.parent.showTab("Tools");
        });
    }//GEN-LAST:event_addLocomotiveActionPerformed

    private void formWindowActivated(java.awt.event.WindowEvent evt) {//GEN-FIRST:event_formWindowActivated
        this.LocFilterBox.requestFocus();
    }//GEN-LAST:event_formWindowActivated

    private void formWindowGainedFocus(java.awt.event.WindowEvent evt) {//GEN-FIRST:event_formWindowGainedFocus
        this.setAlwaysOnTop(parent.isAlwaysOnTop());
    }//GEN-LAST:event_formWindowGainedFocus

    private void formWindowClosing(java.awt.event.WindowEvent evt) {//GEN-FIRST:event_formWindowClosing
        this.LocFilterBox.setText("");
        filterLocList();
    }//GEN-LAST:event_formWindowClosing

    public boolean doCloseWindow()
    {
        return this.closeOnLocSel.isSelected();
    }
    
    public synchronized void updateScrollArea()
    {
        try
        {
            if (this.MainLocList.getComponentCount() > 0 && this.MainLocList.getComponent(0).getWidth() > 0)
            {            
                Integer cols = (this.LocScroller.getWidth() + PADDING) / this.MainLocList.getComponent(0).getWidth();
                
                Integer itemH = this.MainLocList.getComponent(0).getHeight();
                Integer totalItems = 0;
                
                for (Component c: this.MainLocList.getComponents())
                {
                    if (c.isVisible())
                    {
                        totalItems += 1;
                    }
                }
                
                Integer rows = (int) Math.ceil((double) totalItems / (double) cols) ;

                this.MainLocList.setPreferredSize(new Dimension(this.getWidth(), ( rows * ( itemH + PADDING) ) + (int) (itemH * 1.5) ));
                     
                // This determines the scolling speed
                if (this.LocScroller.getVerticalScrollBar() != null)
                {
                    this.LocScroller.getVerticalScrollBar().setUnitIncrement(SCROLL_SPEED);
                    this.LocScroller.repaint();
                }
            }  
            
            refreshToolTips();
            this.MainLocList.revalidate();
            this.MainLocList.repaint();
        }
        catch (Exception e)
        {
            // System.out.println(e.toString());
        }
    }
    
    /**
     * Updates all tooltips to reflect new key mappings
     */
    public void refreshToolTips()
    {
        // Update all tooltips
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            for (Component c: this.MainLocList.getComponents())
            {
                ((LocomotiveSelectorItem) c).refreshToolTip();
            }
        });
    }

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTextField LocFilterBox;
    private javax.swing.JScrollPane LocScroller;
    private javax.swing.JPanel MainLocList;
    private javax.swing.JButton SyncWithCS;
    private javax.swing.JButton addLocomotive;
    private javax.swing.JCheckBox clickToAssign;
    private javax.swing.JCheckBox closeOnLocSel;
    private javax.swing.JLabel locListLabel;
    private javax.swing.JLabel renameLabel;
    // End of variables declaration//GEN-END:variables
}
