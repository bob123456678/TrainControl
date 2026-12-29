package org.traincontrol.gui.layouteditor;

import java.awt.Font;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Route;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu on the track editor
 * @author Adam
 */
final class LayoutEditorContextMenu extends JPopupMenu
{        
    /**
     * The editor this menu belongs to, and the parent of every message it shows: by the time an item runs the menu has
     * left its window, so a message parented on the menu opened beneath an editor that takes Always on Top.
     */
    private final LayoutEditor owner;

    /** What an item does; a failure is said over the editor. */
    private interface Action
    {
        void run() throws Exception;
    }

    /** `action`, its failure said over the editor. */
    private Runnable guarded(Action action)
    {
        return () ->
        {
            try
            {
                action.run();
            }
            catch (Exception e)
            {
                JOptionPane.showMessageDialog(this.owner, e.getMessage());
            }
        };
    }

    /** An item doing `action`, showing the key the editor's key handler acts on for it, display only. */
    private JMenuItem keyed(String text, javax.swing.KeyStroke key, Action action)
    {
        JMenuItem item = UiStyle.item(text, guarded(action));

        ControlHints.showShortcut(item, key);

        return item;
    }

    public LayoutEditorContextMenu(LayoutEditor edit, LayoutEditor.Main ui, LayoutLabel label, LayoutDiagramComponent component)
    {        
        this.owner = edit;

        JMenuItem menuItem;
        
        // Show the name of the component
        if (component != null)
        {
            JMenuItem titleItem = new JMenuItem(component.getUserFriendlyTypeName());
            titleItem.setEnabled(false);
            titleItem.setFont(titleItem.getFont().deriveFont(Font.BOLD));
            add(titleItem);
            addSeparator();
        }
        
        // Paste, singular, by design: a row or column variant would fill to the edge of the diagram, and a mis-aimed
        // one would write over a whole row of track.
        menuItem = keyed(I18n.t("ui.paste"), LayoutEditor.PASTE_KEY, () ->
        {
            // A group on the clipboard wins: it is the more recent and the more deliberate thing the user did
            if (edit.hasGroupClipboard())
            {
                edit.pasteSelection(edit.getGridX(label), edit.getGridY(label));
            }
            else
            {
                edit.executeTool(label);
            }
        });
        menuItem.setEnabled(edit.hasToolFlag() || edit.hasGroupClipboard());
        add(menuItem);

        // What can be done to a group of squares, shown whether or not anything is picked: this is also where a user
        // finds out that picking is possible.
        {
            JMenu selectionMenu = new JMenu(
                I18n.f("layout.ui.menuSelection", edit.getSelection().size()));

            // Naming a row is exact and takes one click, where a box across sixty squares is a small ordeal.
            JMenuItem wholeRow = UiStyle.item(I18n.t("layout.ui.menuSelectRow"),
                () -> edit.selectRow(edit.getGridY(label)));
            selectionMenu.add(wholeRow);

            JMenuItem wholeColumn = UiStyle.item(I18n.t("layout.ui.menuSelectColumn"),
                () -> edit.selectColumn(edit.getGridX(label)));
            selectionMenu.add(wholeColumn);

            selectionMenu.add(UiStyle.item(I18n.t("layout.ui.menuSelectAll"), edit.selectionOps::selectAll));

            // And the way out, beside the three ways in: Escape does it too, but this menu is where a user who has
            // picked twenty squares by mistake comes looking.
            JMenuItem deselect = UiStyle.item(I18n.t("layout.ui.menuDeselectAll"), edit::clearSelection);
            deselect.setToolTipText(I18n.t("layout.ui.tooltipDeselect"));
            deselect.setEnabled(!edit.getSelection().isEmpty());
            selectionMenu.add(deselect);

            // Only reachable on a grid square - the palette has no row to speak of
            boolean onDiagram = edit.getGridX(label) >= 0 && edit.getGridY(label) >= 0;

            wholeRow.setEnabled(onDiagram);
            wholeColumn.setEnabled(onDiagram);

            selectionMenu.addSeparator();

            boolean anyPicked = !edit.getSelection().isEmpty();

            JMenuItem copySelected = keyed(I18n.t("ui.copy"), LayoutEditor.COPY_KEY, edit::copySelection);
            copySelected.setEnabled(anyPicked);
            selectionMenu.add(copySelected);

            // Cut: moving a run of track otherwise meant copying, pasting and deleting the originals, and the last step
            // is the one that gets forgotten and leaves a duplicate railway behind.
            JMenuItem cutSelected = keyed(I18n.t("ui.cut"), LayoutEditor.CUT_KEY, edit::cutSelection);
            cutSelected.setEnabled(anyPicked);
            selectionMenu.add(cutSelected);

            JMenuItem fillSelected = UiStyle.item(I18n.t("layout.ui.menuFillSelection"), edit::fillSelection);
            fillSelected.setEnabled(anyPicked && edit.hasToolFlag());
            selectionMenu.add(fillSelected);

            JMenuItem rotateSelected = keyed(I18n.t("ui.rotate"), LayoutEditor.ROTATE_KEY, edit::rotateSelection);
            rotateSelected.setEnabled(anyPicked);
            selectionMenu.add(rotateSelected);

            JMenuItem deleteSelected = keyed(I18n.t("ui.delete"), LayoutEditor.DELETE_KEY, edit::deleteSelection);
            deleteSelected.setEnabled(anyPicked);
            selectionMenu.add(deleteSelected);

            add(selectionMenu);

            // At the top level, not inside the submenu above: it is the way INTO picking, so it has to be where
            // somebody trying to make a selection will look.  A drag that begins on a tile moves that tile, so this
            // asks for one box and leaves no mode running.
            JMenuItem oneBox = UiStyle.item(I18n.t("layout.ui.menuSelectByDragging"), edit::selectOnce);
            ControlHints.showShortcut(oneBox, LayoutEditor.SELECT_BY_DRAGGING_KEY);
            oneBox.setToolTipText(I18n.t("layout.ui.tooltipSelectByDragging"));
            add(oneBox);
        }
        
        menuItem = keyed(I18n.t("ui.undo"), LayoutEditor.UNDO_KEY, edit::undo);
        menuItem.setEnabled(edit.canUndo());
        add(menuItem);

        menuItem = keyed(I18n.t("ui.redo"), LayoutEditor.REDO_KEY, edit::redo);
        menuItem.setEnabled(edit.undoOps.canRedo());
        add(menuItem);
        
        if (component != null)
        {
            addSeparator();
            
            add(keyed(I18n.t("ui.cut"), LayoutEditor.CUT_KEY, () -> edit.initCopy(label, null, true)));
            add(keyed(I18n.t("ui.copy"), LayoutEditor.COPY_KEY, () -> edit.initCopy(label, null, false)));
            
            // Text can't be rotated
            if (!component.isText()
                // These elements are symmetrical
                && component.getNumOrientations() > 1
            )
            {
                add(keyed(I18n.t("ui.rotate"), LayoutEditor.ROTATE_KEY, () -> edit.rotate(label)));
            }

            if (component.isClickable())
            {
                addSeparator();
                
                String protocol = "";
    
                if (component.getProtocol() != null)
                {
                    protocol = Accessory.getProtocolStringForName(component.getProtocol().toString());
                }
                
                String addressLabel = I18n.t("layout.ui.address"); // component.getUserFriendlyTypeName() + " Address";
                
                if (component.isLink())
                {
                    addressLabel = I18n.t("layout.ui.addressLabelLinkedPage");
                }
                else if (component.isRoute())
                {
                    addressLabel = I18n.t("layout.ui.addressLabelRouteId");
                }
                else if (component.isFeedback())
                {
                    addressLabel = I18n.t("layout.ui.addressLabelFeedbackAddress");
                }

                add(keyed(I18n.f("layout.ui.menuEditAddressLabel", addressLabel,
                    component.isLink() ? linkLabel(component) : String.valueOf(component.getLogicalAddress()), protocol),
                    LayoutEditor.ADDRESS_KEY, () -> edit.editAddress(label)));
                
                // Shortcut to edit routes
                if (component.isRoute())
                {
                    // Get the route by address, otherwise it will not change as we edit
                    Route route = ui.getModel().getRoute(component.getAddress());
                    
                    if (route != null)
                    {         
                        menuItem = UiStyle.item(I18n.t("layout.ui.openInRouteEditor"),
                            () -> javax.swing.SwingUtilities.invokeLater(
                                () -> ui.pressFromWindow(edit, () -> ui.editRoute(route.getName()))));
                        menuItem.setToolTipText(
                            I18n.f("layout.ui.tooltip.shortcutEditRoute", route.getName())
                        );                        
                        add(menuItem);
                    }
                }
            }  

            addSeparator();

            add(keyed(I18n.t("layout.ui.editTextLabel"), LayoutEditor.TEXT_KEY, () -> edit.editText(label)));
            
            // Station labels are placed in the autonomy editor, where the stations are decided.

            addSeparator();
            
            add(keyed(I18n.t("ui.delete"), LayoutEditor.DELETE_KEY, () -> edit.delete(label)));
        }
        
        addSeparator();
        
        JMenu diagramSubmenu = new JMenu(
            I18n.t("layout.ui.menuDiagram")
        ); // Create the submenu

        // "+" adds a column on the right and a row at the bottom; "-" takes the same two away, with every square still
        // where it was.  NOT a row at the top: that moves every tile down, and everything autonomy knows about a page
        // is keyed by SQUARE - see LayoutEditor.growEdges.
        //
        // The four "shift the whole diagram" items below each insert a row or a column at the hovered square and push
        // everything past it along.
        menuItem = keyed(I18n.f("layout.ui.menuIncreaseSize", edit.getMarklinLayout().getSx(),
            edit.getMarklinLayout().getSy()), LayoutEditor.GROW_KEY, edit::growEdges);

        // growEdges() itself refuses at MAX_SIZE with layout.ui.errorMaxSizeExceeded, so the item must not stay live at
        // the ceiling printing "(60 x 30)": this mirrors the editor's own predicate, as Shift Down and Shift Right do,
        // and swaps the tooltip to the reason.
        boolean canGrow = edit.roomToGrow(1, 1);
        menuItem.setEnabled(canGrow);
        if (!canGrow) menuItem.setToolTipText(I18n.f("layout.ui.errorMaxSizeExceeded", LayoutGrid.MAX_SIZE));
        diagramSubmenu.add(menuItem);

        menuItem = UiStyle.item(I18n.t("layout.ui.menuDecreaseSize"), guarded(edit::shrinkEdges));

        // Matches shrinkEdges()'s own check, with the sentence it shows when refused as the tooltip, so a grayed item
        // gives its reason as the rest of this menu does.
        boolean canShrink = edit.getMarklinLayout().edgesAreEmpty();
        menuItem.setEnabled(canShrink);
        menuItem.setToolTipText(canShrink ? null : I18n.t("layout.ui.errorEdgesNotEmpty"));
        diagramSubmenu.add(menuItem);

        diagramSubmenu.addSeparator();

        // In the order somebody reaches for them: down and right make room, up and left take it back.
        addShift(diagramSubmenu, "layout.ui.shiftDown", "layout.ui.tooltip.shiftDiagramDown",
            () -> edit.shiftDown(), edit.canShiftDown());

        addShift(diagramSubmenu, "layout.ui.shiftRight", "layout.ui.tooltip.shiftDiagramRight",
            () -> edit.shiftRight(), edit.canShiftRight());

        // Grayed where they would refuse, with the reason - the same treatment Shrink gets above, and
        // asking the editor's own predicate rather than restating it here.
        addShift(diagramSubmenu, "layout.ui.shiftUp", "layout.ui.tooltip.shiftDiagramUp",
            () -> edit.shiftUp(), edit.reshapeOps.canShiftUp());

        addShift(diagramSubmenu, "layout.ui.shiftLeft", "layout.ui.tooltip.shiftDiagramLeft",
            () -> edit.shiftLeft(), edit.reshapeOps.canShiftLeft());

        diagramSubmenu.addSeparator();
        
        diagramSubmenu.add(UiStyle.item(I18n.t("layout.ui.clearDiagram"), guarded(edit::clear)));

        add(diagramSubmenu);

        // Show Coordinates is not here: it follows the grid (OB-179), see `LayoutGrid.coordinatesVisible`.
    }

    /** What the Edit Linked Page item shows: the page's name, or why there is none. */
    private static String linkLabel(LayoutDiagramComponent link)
    {
        if (link.getLinkPageName() != null) return link.getLinkPageName();

        return link.linksToAPageThatIsGone() ? I18n.t("layout.linkPageGone") : I18n.t("autosetup.ui.labelNone");
    }

    /** One of the four shift items, written once: they differ only in their words and the method they call. */
    private void addShift(JMenu into, String label, String tooltip, Action action, boolean enabled)
    {
        JMenuItem item = UiStyle.item(I18n.t(label), guarded(action));

        // Disabled, say why - the pattern this menu follows.  Enabled, the item's own
        // tooltip describes what it does.
        item.setEnabled(enabled);
        item.setToolTipText(enabled ? I18n.t(tooltip) : I18n.t("layout.ui.errorShiftAtEdge"));

        into.add(item);
    }
}
   