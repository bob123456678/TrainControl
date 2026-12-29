package org.traincontrol.gui.route;

import java.awt.Color;
import java.awt.Font;
import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.base.Route;
import org.traincontrol.gui.util.PopupMenuTrigger;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any route entry is right-clicked
 * @author Adam
 */
public class RouteContextMenu extends PopupMenuTrigger
{    
    /** What the menu asks of the main window: the route list, whose actions it offers (FR-259). */
    public interface Main
    {
        RouteListPanel routeListPanel();
    }
    private final Main ui;
    
    public RouteContextMenu(Main ui)
    {
        this.ui = ui;
    }
    
    @Override
    protected void showPopup(MouseEvent e)
    {
        openFor(ui, e);
    }

    /**
     * Opens this menu wherever the pointer is, for a click that was not a popup trigger (FR-043).  Adam: "make all
     * other left or clicks on the table cells open the right-click menu."  A click not over a route opens nothing.
     *
     * @param ui the main window
     * @param e the click
     */
    public static void openFor(Main ui, MouseEvent e)
    {
        RouteListPanel routes = ui.routeListPanel();
        if (routes.getRouteAtCursor(e) != null)
        {
            RouteContextMenu owner = new RouteContextMenu(ui);

            RightClickMenu menu = owner.new RightClickMenu(routes, e);

            menu.show(e.getComponent(), e.getX(), e.getY());
        }
    }
    
    final class RightClickMenu extends JPopupMenu
    {
        JMenuItem menuItem;

        /** The header: the row's own route, which a sync or an edit may have just taken from the model (OB-534). */
        public String getRouteTooltip(Route route)
        {
            return route.getName() + " (" + I18n.t("route.ui.id") + ": " + route.getId() + ")";
        }
        
        public RightClickMenu(RouteListPanel routes, MouseEvent e)
        {       
            Route route = routes.getRouteAtCursor(e);

            if (route != null)
            {
                String routeName = route.getName();

                // The header names the route, grayed and bold, over a divider (FR-164)
                menuItem = new JMenuItem(getRouteTooltip(route));
                menuItem.setEnabled(false);
                menuItem.setFont(menuItem.getFont().deriveFont(Font.BOLD));
                add(menuItem);
                addSeparator();

                add(UiStyle.item(I18n.t("route.ui.menuExecute"),
                    () -> routes.executeRoute(routeName)));
                addSeparator();

                add(UiStyle.item(I18n.t(route.isLocked() ? "route.ui.menuViewRouteDetails" : "route.ui.menuEditRoute"),
                    () -> routes.editRoute(routeName)));

                add(UiStyle.item(I18n.t("route.ui.menuDuplicateRoute"),
                    () -> routes.duplicateRoute(routeName)));

                // The predicate `BulkEnableOrDisable` uses: offering DISABLE on an enabled route always works, ENABLE
                // needs a sensor.
                if (route.hasS88() || route.isEnabled())
                {
                    addSeparator();

                    if (!route.isEnabled())
                    {
                        add(UiStyle.item(I18n.t("route.ui.menuEnableAutoExecution"),
                            () -> routes.enableOrDisableRoute(routeName, true)));
                    }
                    else
                    {
                        add(UiStyle.item(I18n.t("route.ui.menuDisableAutoExecution"),
                            () -> routes.enableOrDisableRoute(routeName, false)));
                    }
                }

                if (!route.isLocked())
                {
                    addSeparator();

                    add(UiStyle.item(I18n.t("route.ui.menuChangeRouteId"),
                        () -> routes.changeRouteId(routeName)));

                    menuItem = add(UiStyle.item(I18n.t("route.ui.menuDeleteRoute"), () -> routes.deleteRoute(routeName)));
                    menuItem.setForeground(Color.RED);
                }
            }
        }
    }
}
   