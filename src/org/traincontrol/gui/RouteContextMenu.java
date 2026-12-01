package org.traincontrol.gui;

import java.awt.Color;
import java.awt.Font;
import java.awt.event.MouseEvent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import org.traincontrol.base.Route;
import org.traincontrol.gui.widgets.PopupMenuTrigger;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu with various utility functions displayed when any route entry is right-clicked
 * @author Adam
 */
public class RouteContextMenu extends PopupMenuTrigger
{    
    private final RouteListPanel routes;
    
    public RouteContextMenu(RouteListPanel routes)
    {
        this.routes = routes;
    }
    
    @Override
    protected void showPopup(MouseEvent e)
    {
        openFor(routes, e);
    }

    /**
     * Opens this menu wherever the pointer is, for a click that was not a popup trigger (FR-043).  Adam: "make all
     * other left or clicks on the table cells open the right-click menu."  A click not over a route opens nothing.
     *
     * @param routes the route list
     * @param e the click
     */
    public static void openFor(RouteListPanel routes, MouseEvent e)
    {
        if (routes.getRouteAtCursor(e) != null)
        {
            RouteContextMenu owner = new RouteContextMenu(routes);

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

                menuItem = new JMenuItem(I18n.t("route.ui.menuExecute"));
                menuItem.addActionListener(event -> routes.executeRoute(routeName));
                add(menuItem);
                addSeparator();

                menuItem = new JMenuItem(
                    route.isLocked()
                        ? I18n.t("route.ui.menuViewRouteDetails")
                        : I18n.t("route.ui.menuEditRoute")
                );
                menuItem.addActionListener(event -> routes.editRoute(routeName));
                add(menuItem);

                menuItem = new JMenuItem(
                    I18n.t("route.ui.menuDuplicateRoute")
                );
                menuItem.addActionListener(event -> routes.duplicateRoute(routeName));
                add(menuItem);

                // The predicate `BulkEnableOrDisable` uses: offering DISABLE on an enabled route always works, ENABLE
                // needs a sensor.
                if (route.hasS88() || route.isEnabled())
                {
                    addSeparator();

                    if (!route.isEnabled())
                    {
                        menuItem = new JMenuItem(
                            I18n.t("route.ui.menuEnableAutoExecution")
                        );
                        menuItem.addActionListener(event -> routes.enableOrDisableRoute(routeName, true));
                        add(menuItem);
                    }
                    else
                    {
                        menuItem = new JMenuItem(
                            I18n.t("route.ui.menuDisableAutoExecution")
                        );
                        menuItem.addActionListener(event -> routes.enableOrDisableRoute(routeName, false));
                        add(menuItem);
                    }
                }

                if (!route.isLocked())
                {
                    addSeparator();

                    menuItem = new JMenuItem(
                        I18n.t("route.ui.menuChangeRouteId")
                    );
                    menuItem.addActionListener(event -> routes.changeRouteId(routeName));
                    add(menuItem);

                    menuItem = new JMenuItem(
                        I18n.t("route.ui.menuDeleteRoute")
                    );
                    menuItem.setForeground(Color.RED);
                    menuItem.addActionListener(event -> routes.deleteRoute(routeName));
                    add(menuItem);
                }
            }
        }
    }
}
   