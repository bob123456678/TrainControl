package org.traincontrol.gui.layouteditor;

import java.awt.Component;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.DefaultComboBoxModel;
import javax.swing.GroupLayout;
import javax.swing.JCheckBox;
import javax.swing.JOptionPane;
import javax.swing.JSpinner;
import javax.swing.Timer;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Route;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

public class LayoutEditorAddressPopup extends javax.swing.JPanel
{
    private final LayoutEditor.Main tcui;
    private final LayoutDiagramComponent lc;

    /** The page this square is on, so a link cannot be offered it.  May be null. */
    private final String onPage;

    /**
     * Creates new form LayourEditorAddressPopup
     */
    public LayoutEditorAddressPopup(LayoutDiagramComponent lc, LayoutEditor.Main tcui)
    {
        this(lc, tcui, null);
    }

    /**
     * Creates new form LayourEditorAddressPopup, told which page the square is on.
     *
     * @param lc the square being edited
     * @param tcui the window
     * @param onPage the name of the page this square is on, so a link is not offered it; null to offer every page
     */
    public LayoutEditorAddressPopup(LayoutDiagramComponent lc, LayoutEditor.Main tcui, String onPage)
    {
        initComponents();

        this.tcui = tcui;
        this.lc = lc;
        this.onPage = onPage;
        
        this.mm2Radio.setVisible(false);
        this.dccRadio.setVisible(false);
        this.mm2Radio.setSelected(false);
        this.dccRadio.setSelected(false);
        this.addressSelector.setVisible(false);

        if (lc.isLink())
        {
            this.helpLabel.setText(
                I18n.t("layout.ui.helpSelectPageLink")
            );

            // Every page but this one (Adam: "make sure links can only go to other pages, not themselves."): an arrow
            // to the page it is drawn on looks like a way somewhere and is not.  The combo's own index is then not the
            // page's index, so the selection is mapped through the page NAME in both directions below.
            this.addressSelector.setModel(
                new DefaultComboBoxModel<>(this.pagesThatCanBeLinkedTo().toArray(new String[0]))
            );
            this.addressSelector.setVisible(true);
            this.address.setVisible(false);
        }
        else if (lc.isRoute())
        {
            this.helpLabel.setText(
                I18n.t("layout.ui.helpSelectRouteTrigger")
            );

            List<String> numberedRoutes = tcui.getModel()
                .getRouteList()
                .stream()
                .map(this.tcui.getModel()::getRoute)
                .map(this::addRouteId)
                .collect(Collectors.toList());

            if (numberedRoutes.isEmpty())
            {
                this.addressSelector.setEnabled(false);
            }
            else
            {
                this.addressSelector.setModel(
                    new DefaultComboBoxModel<>(
                        numberedRoutes.toArray(new String[0])
                    )
                );
            }

            this.addressSelector.setVisible(true);
            this.address.setVisible(false);
        }
        else if (lc.isAccessory())
        {
            this.helpLabel.setText(
                I18n.t("layout.ui.helpAccessoryAddressRange")
            );

            if (lc.isUncoupler())
            {
                this.helpLabel.setText(
                    "<html>" + this.helpLabel.getText() + "<br>" +
                    I18n.t("layout.ui.helpUncouplerNote") + "</html>"
                );
            }

            if (lc.getProtocol() == Accessory.accessoryDecoderType.MM2)
            {
                this.mm2Radio.setSelected(true);
            }
            else
            {
                this.dccRadio.setSelected(true);
            }

            this.mm2Radio.setVisible(true);
            this.dccRadio.setVisible(true);
        }
        else if (lc.isFeedback())
        {
            this.helpLabel.setText(
                I18n.t("layout.ui.helpFeedbackS88")
            );
        }
        else
        {
            this.helpLabel.setVisible(false);
        }
        // Arrows, and the Up and Down keys, step the address within what the square takes (FR-333)
        if (lc.isAccessory() || lc.isFeedback())
        {
            JSpinner arrows = UiStyle.arrows(this.address, this.address::getText, this::step, String::valueOf);
            int plain = this.address.getInsets().left;
            ((GroupLayout) super.getLayout()).replace(this.address, arrows);
            arrows.setEditor(this.address);
            // The number starts as far in as in a plain box (OB-585), as in the other boxes with arrows
            this.address.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, plain - arrows.getInsets().left, 0,
                0));
        }
    }

    public void setAddress(String addr)
    {
        if (this.address.isVisible())
        {
            address.setText(addr);
        }
        else if (this.addressSelector.isVisible())
        {
            if (lc.isRoute())
            {
                Route route = tcui.getModel().getRoute(Integer.parseInt(addr));

                // A route that is gone shows as such, as a link's page does (OB-644)
                if (route == null) this.addressSelector.insertItemAt(NO_PAGE, 0);

                this.addressSelector.setSelectedItem(route == null ? NO_PAGE : addRouteId(route));
            }
            else if (lc.isLink())
            {
                // The page the link goes to, by name: two pages may share an ID.  A link to nothing shows as such,
                // rather than leaving the combo on whatever happened to be first.
                String page = lc.getLinkPageName();

                if (page != null && !page.equals(onPage)) this.addressSelector.setSelectedItem(page);
                else this.addressSelector.setSelectedItem(NO_PAGE);
            }
            else
            {
                if (this.addressSelector.getItemCount() > Integer.parseInt(addr) - 1)
                {
                    this.addressSelector.setSelectedIndex(Integer.parseInt(addr) - 1);
                }
            }
        }
    }
    
    /**
     * Used to add/extract the route ID from a string containing the route name
     */
    private String addRouteId(Route r)
    {
        if (r == null) return "";
        
        return r.getId() + ". " + r.getName();
    }
    
    private String extractRouteId(String input)
    {
        if (input == null || input.isEmpty())
        {
            return "0";
        }

        return input.split("\\.")[0].trim();
    }
    
    public String getAddress()
    {
        if (this.address.isVisible())
        {
            return address.getText();
        }
        else
        {
            if (lc.isRoute() && this.addressSelector.getSelectedItem() != null)
            {
                // The square as it was
                if (NO_PAGE.equals(addressSelector.getSelectedItem())) return Integer.toString(lc.getLogicalAddress());

                return extractRouteId(this.addressSelector.getSelectedItem().toString());
            }
            else if (lc.isLink())
            {
                // Back to the page's ID plus one, since that is what a link goes by - see the combo model above.  Nothing selected leaves the square as it was.
                Object chosen = this.addressSelector.getSelectedItem();

                if (chosen == null) return Integer.toString(lc.getLogicalAddress());

                // "No page" is zero, which is what getLogicalAddress reports for a link holding -1; the caller turns it
                // back into -1 rather than pushing it through setLogicalAddress, which refuses a negative.  Compared BY
                // REFERENCE: `equals` would read a page named exactly the localized label as "(none)" and set its arrow
                // to -1, and the combo holds this very object (`pagesThatCanBeLinkedTo` puts it in).
                if (chosen == NO_PAGE) return "0";

                return Integer.toString(tcui.getModel().getPageIdOf(chosen.toString()) + 1);
            }
            else
            {
                return Integer.toString(this.addressSelector.getSelectedIndex() + 1);
            }
        }
    }
    
    /** @return the page a link is aimed at here, by name, or null for no page; nothing selected keeps its page */
    public String getLinkedPage()
    {
        Object chosen = this.addressSelector.getSelectedItem();

        if (chosen == null) return lc.getLinkPageName();

        // By reference, as in getAddress
        return chosen == NO_PAGE ? null : chosen.toString();
    }

    /**
     * Every page a link on this square may point at - which is every page except the one it is on.
     *
     * @return the page names, in the order the window shows them
     */
    private List<String> pagesThatCanBeLinkedTo()
    {
        List<String> out = new java.util.ArrayList<>();

        // "No page" first, and it is a real choice: an arrow whose page was deleted carries -1, so that it resolves to
        // nothing and the operator re-aims it.  It also gives a way to BREAK a link on purpose.
        out.add(NO_PAGE);

        for (String page : tcui.getModel().getLayoutList())
        {
            if (onPage != null && onPage.equals(page)) continue;

            out.add(page);
        }

        return out;
    }

    /**
     * The combo entry that means a link points at no page, or that a square's route is gone.  A link's is compared BY
     * REFERENCE, so a page cannot collide with it by being called "(none)": the combo is given this very object.
     */
    private static final String NO_PAGE = I18n.t("autosetup.ui.labelNone");

    public Accessory.accessoryDecoderType getProtocol()
    {
        if (this.mm2Radio.isSelected())
        {
            return Accessory.accessoryDecoderType.MM2;
        }
        else if (this.dccRadio.isSelected())
        {
            return Accessory.accessoryDecoderType.DCC;
        }
        else
        {
            return null;
        }
    }

    public JCheckBox getGreenButton()
    {
        return greenButton;
    }

    /** Shows this window over `over` until it is canceled, or OK'd on an address the square takes; true for OK. */
    boolean ask(Component over)
    {
        while (JOptionPane.showOptionDialog(over, this, I18n.t("layout.ui.editAddress"), JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.PLAIN_MESSAGE, null, WrappingOptionPaneUI.OK_CANCEL_OPTS,
            WrappingOptionPaneUI.OK_CANCEL_OPTS[0]) == JOptionPane.OK_OPTION)
        {
            String why = refusal();
            if (why == null) return true;
            // The same window comes back with what was typed, so the address can be put right
            JOptionPane.showMessageDialog(over, why, I18n.t("layout.ui.editAddress"), JOptionPane.WARNING_MESSAGE);
        }
        return false;
    }

    /** Why the square cannot take the address typed, or null when it can or the box is not shown. */
    private String refusal()
    {
        if (!this.address.isVisible()) return null;
        Integer typed = typed();
        if (typed == null) return I18n.t("layout.ui.addressNotANumber");
        String why = refusalOf(typed);
        return why == null || !lc.isAccessory() ? why
            : I18n.f("layout.ui.addressOutOfRange", typed, getProtocol().name(), highest());
    }

    /** What setting this address on the square would say against it, or null when it would take it. */
    private String refusalOf(int at)
    {
        try
        {
            new LayoutDiagramComponent(lc).setLogicalAddress(at, getProtocol(), false);
            return null;
        }
        catch (Exception refused)
        {
            return refused.getMessage();
        }
    }

    /** The highest address the square takes in the protocol picked; a sensor's s88 contact travels in two bytes. */
    private int highest()
    {
        if (lc.isFeedback()) return 0xFFFF;
        int top = 1;
        while (refusalOf(top + 1) == null) top++;
        return top;
    }

    /** Where an arrow steps from the number typed (none counts as 0): at most the highest, null under 1. */
    private Integer step(int by)
    {
        Integer typed = typed();
        int to = Math.min((typed == null ? 0 : typed) + by, highest());
        return to >= 1 ? to : null;
    }

    /** The number in the box, or null when it holds none. */
    private Integer typed()
    {
        try
        {
            return Integer.parseInt(this.address.getText());
        }
        catch (NumberFormatException notANumber)
        {
            return null;
        }
    }
  
    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        buttonGroup1 = new javax.swing.ButtonGroup();
        address = new javax.swing.JTextField();
        greenButton = new javax.swing.JCheckBox();
        helpLabel = new javax.swing.JLabel();
        mm2Radio = new javax.swing.JRadioButton();
        dccRadio = new javax.swing.JRadioButton();
        addressSelector = new javax.swing.JComboBox<>();

        address.addAncestorListener(new javax.swing.event.AncestorListener() {
            public void ancestorMoved(javax.swing.event.AncestorEvent evt) {
            }
            public void ancestorAdded(javax.swing.event.AncestorEvent evt) {
                addressAncestorAdded(evt);
            }
            public void ancestorRemoved(javax.swing.event.AncestorEvent evt) {
            }
        });
        address.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyReleased(java.awt.event.KeyEvent evt) {
                addressKeyReleased(evt);
            }
        });

        java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("org/traincontrol/resources/messages"); // NOI18N
        greenButton.setText(bundle.getString("layout.ui.controlledByGreenBtn")); // NOI18N

        helpLabel.setText("help text...");

        buttonGroup1.add(mm2Radio);
        mm2Radio.setText("MM2");

        buttonGroup1.add(dccRadio);
        dccRadio.setText("DCC");

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(greenButton, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addComponent(address)
                    .addGroup(layout.createSequentialGroup()
                        .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                            .addComponent(helpLabel)
                            .addGroup(layout.createSequentialGroup()
                                .addComponent(mm2Radio)
                                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                .addComponent(dccRadio)))
                        .addGap(0, 0, Short.MAX_VALUE))
                    .addComponent(addressSelector, 0, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(helpLabel)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(address, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(greenButton)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(mm2Radio)
                    .addComponent(dccRadio))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(addressSelector, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void addressKeyReleased(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_addressKeyReleased
        TypedText.validateInt(evt, false);
        TypedText.limitLength(evt, 5);
    }//GEN-LAST:event_addressKeyReleased

    private void addressAncestorAdded(javax.swing.event.AncestorEvent evt) {//GEN-FIRST:event_addressAncestorAdded
        // This will be triggered when the JTextField is added to a container
        Timer focusTimer = new Timer(50, e -> address.requestFocusInWindow());
        focusTimer.setRepeats(false); // Ensure the timer only fires once
        focusTimer.start();
    }//GEN-LAST:event_addressAncestorAdded

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTextField address;
    private javax.swing.JComboBox<String> addressSelector;
    private javax.swing.ButtonGroup buttonGroup1;
    private javax.swing.JRadioButton dccRadio;
    private javax.swing.JCheckBox greenButton;
    private javax.swing.JLabel helpLabel;
    private javax.swing.JRadioButton mm2Radio;
    // End of variables declaration//GEN-END:variables
}
