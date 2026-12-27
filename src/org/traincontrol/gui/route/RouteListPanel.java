package org.traincontrol.gui.route;

import java.awt.HeadlessException;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Route;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.util.CoalescedWorker;
import org.traincontrol.gui.util.RouteConflict;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.DetailsArea;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * The route list on the Routes tab: running a route (its play button, a click on its row, and every other door, which
 * all come through `executeRoute`), asking about its conflict, holding its button gray while it runs, editing and
 * duplicating one, arming or disarming them in bulk, finding one by name and showing it, and refreshing the list.
 *
 * The list's cell renderer is the window's, handed in as `renderers`; the hover handlers stay there too.
 */
public final class RouteListPanel
{
    /** What the list asks of the main window (FR-259). */
    public interface Main extends org.traincontrol.gui.util.FeatureMain
    {
        javax.swing.JFileChooser getFileChooser(int type, String extension);
        void redrawRouteSquaresOrRebuild(LayoutDiagram before);
        void repaintLoc();
        LayoutDiagram shownDiagram();
        int syncAfterAnEdit();
        void updateAutoRouteList();
        void windowAlwaysOnTopAsChosen();
        void setAlwaysOnTop(boolean alwaysOnTop);
        /** The route editor while it shows, else null. */
        RouteEditorWindow routeEditorOpen();
        /** Builds the one route editor; `name` null is a new route. */
        RouteEditorWindow openRouteEditor(String name, Route route);
    }

    /** The Routes tab's controls, drawn by the window's form and handed over once (D445). */
    public static final class Controls
    {
        final javax.swing.JTable RouteList;
        final javax.swing.JPanel RoutePanel;
        final javax.swing.JTabbedPane KeyboardTab;
        final javax.swing.JMenuItem importRoutesMenuItem;
        final javax.swing.JButton BulkEnable, BulkDisable;

        public Controls(javax.swing.JTable RouteList, javax.swing.JPanel RoutePanel,
            javax.swing.JTabbedPane KeyboardTab, javax.swing.JMenuItem importRoutesMenuItem,
            javax.swing.JButton BulkEnable, javax.swing.JButton BulkDisable)
        {
            this.RouteList = RouteList;
            this.RoutePanel = RoutePanel;
            this.KeyboardTab = KeyboardTab;
            this.importRoutesMenuItem = importRoutesMenuItem;
            this.BulkEnable = BulkEnable;
            this.BulkDisable = BulkDisable;
        }
    }

    private final Main ui;
    private final Controls controls;
    /** A new cell renderer for each column of the list. */
    private final java.util.function.Supplier<? extends javax.swing.table.TableCellRenderer> renderers;

    /** Routes whose play button is a spinner (FR-043), by name as the table is rebuilt; route threads write, the EDT reads. */
    private final java.util.Set<String> routesExecuting =
        java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** When each running route was marked, so the debug line can say how long it lasted. */
    private final java.util.Map<String, Long> startedRunningAt =
        new java.util.concurrent.ConcurrentHashMap<>();

    /** The route Find Route last landed on, highlighted until something else happens (FR-044); a name, as rows move. */
    private String foundRoute;

    /** How long a pressed play button stays gray at least, in milliseconds, yet short enough not to gate firing routes. */
    private static final int ROUTE_MINIMUM_VISIBLE_MS = 600;

    // How many columns to show in the route UI
    private static final int ROUTE_UI_COLS = 3;

    /** The play button's click target: a strip the full height of the row, reserved by the renderer (OB-146). */
    public static final int ROUTE_PLAY_STRIP = 30;

    public RouteListPanel(Main ui, Controls controls,
        java.util.function.Supplier<? extends javax.swing.table.TableCellRenderer> renderers)
    {
        this.ui = ui;
        this.controls = controls;
        this.renderers = renderers;
    }

    /** Whether the route's play button is a spinner now. */
    public boolean isRouteExecuting(String name)
    {
        return routesExecuting.contains(name);
    }

    /** Whether Find Route last landed on this route. */
    public boolean isFoundRoute(String name)
    {
        return name.equals(foundRoute);
    }

    /**
     * Where the play button sits inside a cell; one answer for the renderer that draws it and the click that hits it,
     * so they cannot drift.
     */
    public static java.awt.Rectangle routePlayButtonBox(java.awt.Rectangle cell)
    {
        return new java.awt.Rectangle(cell.x + cell.width - ROUTE_PLAY_STRIP, cell.y,
            ROUTE_PLAY_STRIP, cell.height);
    }

    /**
     * Every route this text could mean, best first: an exact name comes back alone, otherwise the routes whose names
     * contain the text, in model order (MT-218).  Ambiguity is asked about, not guessed or refused.  Empty when nothing
     * matches.
     */
    public static List<String> routesMatchingIn(List<String> names, String wanted)
    {
        List<String> found = new ArrayList<>();

        if (names == null || wanted == null || wanted.trim().isEmpty()) return found;

        // Exact first, and alone: offering a choice would ask somebody to confirm a name they typed in full.
        for (String name : names)
        {
            if (name.equalsIgnoreCase(wanted))
            {
                found.add(name);

                return found;
            }
        }

        for (String name : names)
        {
            if (name.toLowerCase().contains(wanted.toLowerCase())) found.add(name);
        }

        return found;
    }

    /**
     * Runs the named route, unless it is already running.
     */
    public void executeRoute(String route)
    {
        // The same answer at all three doors (the OB-057/OB-090 shape).  A debounce, not a lock: `execRoute` returns
        // once it has spawned the route thread, so the name is cleared 600 ms later.  Logged rather than silent: the
        // operator confirmed a dialog and is owed a reason.
        if (route != null && this.routesExecuting.contains(route))
        {
            this.ui.getModel().log(I18n.f("route.ui.infoAlreadyRunning", route));

            return;
        }

        // Marked before the thread starts, so the spinner is up by the time the pointer leaves the button (FR-043).
        // Every door that runs a route comes through here, including the right-click menu's own Execute (Adam:
        // "executing the route from there should also start the spinner.").
        routeStarted(route);

        new Thread(() ->
        {
            runAndTimeTheRoute(route, () ->
            {
                // Asked here rather than inside the model, which has no business showing a dialog, and before the run,
                // so the answer is about the route the operator picked.  Every route the station holds is a
                // MarklinRoute, the only kind that knows the autonomy graph (the model is held as a ViewListener typed
                // to the base Route).
                Route found = this.ui.getModel().getRoute(route);

                MarklinRoute picked = found instanceof MarklinRoute ? (MarklinRoute) found : null;

                // Asked once, and the answer decides how it runs (A3): a conflict checked here and again inside, one
                // that cleared between, comes back as "yes, override" and runs the route with every guard off.  Only
                // the operator's own yes overrides anything.
                if (picked != null)
                {
                    RouteConflict answer = askAboutRouteConflict(picked, this.ui.frame(), null);

                    if (answer == RouteConflict.OVERRIDE)
                    {
                        picked.execRouteOverridingConflicts();

                        refreshRouteList();

                        return;
                    }

                    // Said out loud, as the midway door says it (MT-247): the operator confirmed a dialog and is owed a
                    // reason.  A REFUSED here happens before the route starts, so not one command goes out, whereas the
                    // midway question is answered inside `MarklinRoute.execRoute`'s command loop, so every earlier
                    // command stands (behaviour/routes.md section 7a carries both halves).
                    if (answer == RouteConflict.REFUSED)
                    {
                        this.ui.getModel().logf("route.cancelledByOperator", picked.getName());
                    }

                    if (answer == RouteConflict.REFUSED)
                    {
                        refreshRouteList();

                        return;
                    }
                }

                // Nothing to confirm: run it the ordinary way, guarded, so a conflict appearing while it
                // runs still stops and asks.
                this.ui.getModel().execRoute(route);
                refreshRouteList();
            });
        }).start();
    }

    /**
     * The three ways out of executeRoute's thread, wrapped so all of them are timed: a try/finally around the body
     * would miss the two early returns (an overridden conflict and a refused one) and measure the happy path only.  It
     * puts the button back on the last line of the finally, through `releaseTheRoutePlayButton`, which holds the gray
     * for a minimum time.
     */
    private void runAndTimeTheRoute(String route, Runnable work)
    {
        long began = System.currentTimeMillis();

        try
        {
            work.run();
        }
        finally
        {
            // What this measures is the dialog and the spawn, not the route: `work.run()` ends at
            // `model.execRoute(route)`, which starts a thread, so this returns milliseconds later whatever the route is
            // still doing.
            if (this.ui.getModel() != null && this.ui.getModel().isDebug())
            {
                this.ui.getModel().log("Route " + route + " finished executing in "
                    + (System.currentTimeMillis() - began) + "ms");
            }

            releaseTheRoutePlayButton(route);
        }
    }

    /** `known` is the accessory and reason key when the caller already has them; null to ask the route itself. */
    public RouteConflict askAboutRouteConflict(MarklinRoute route, java.awt.Component over, String[] known)
    {
        if (route == null) return RouteConflict.REFUSED;

        String[] why = known != null ? known : route.conflictingAccessoryAndReason();
        String conflict = why == null ? null : why[0];

        // No conflict any more is its own answer (autonomy releases accessories from its own threads, so it can clear
        // after the caller's check): false would silently do nothing, true would run the route with every conflict
        // check off.
        if (conflict == null) return RouteConflict.NOTHING_TO_CONFIRM;

        Object[] options = { I18n.t("ui.ok"), I18n.t("ui.cancel") };
        final int[] choice = {JOptionPane.CLOSED_OPTION};

        // The reason the route gave: `heldReason` tells a turnout on a locked path from a signal protecting a platform
        // with a train PARKED at it, and the dialog must not ask about a moving train in both cases.
        String reason = why == null ? null : why[1];

        // A platform only RESERVED is asked about as that: a locked path holds its destination for a train still on its
        // way.
        String question = "route.refusedSignalProtectingOccupiedPlatform".equals(reason)
            ? "layout.ui.confirmRouteProtectingSignal"
            : "route.refusedSignalProtectingReservedPlatform".equals(reason)
                ? "layout.ui.confirmRouteProtectingReservedSignal" : "layout.ui.confirmRouteActiveRoute";

        Runnable ask = () -> choice[0] = JOptionPane.showOptionDialog(
            over == null || !over.isShowing() ? this.ui.frame() : over,
            I18n.f(question, route.getName(), conflict),
            I18n.t("layout.ui.dialogPleaseConfirm"),
            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);

        try
        {
            if (SwingUtilities.isEventDispatchThread()) ask.run();
            else SwingUtilities.invokeAndWait(ask);
        }
        catch (InterruptedException | java.lang.reflect.InvocationTargetException couldNotAsk)
        {
            this.ui.getModel().log(couldNotAsk);

            return RouteConflict.REFUSED;
        }

        // Only an explicit OK; Escape and the close box mean no.
        return choice[0] == 0 ? RouteConflict.OVERRIDE : RouteConflict.REFUSED;
    }

    /** Marks a route as running (`route` is its name) and starts the animation. */
    void routeStarted(String route)
    {
        if (route == null) return;

        this.routesExecuting.add(route);
        this.startedRunningAt.put(route, System.currentTimeMillis());

        // Said in debug: "nothing happens visually" cannot be told from "too quick to see" without a measurement.
        if (this.ui.getModel() != null && this.ui.getModel().isDebug())
        {
            this.ui.getModel().log("Route " + route + " marked as running");
        }

        // A rebuild rather than a repaint (MT-217): refreshRouteList replaces the table's model, so every cell redraws.
        SwingUtilities.invokeLater(() -> refreshRouteList());
    }

    /** The button comes back once the gray has been on screen long enough, not when the route ends. */
    void releaseTheRoutePlayButton(String route)
    {
        if (route == null) return;

        // The later of the route's end and the gray having been on screen long enough.  A floor rather than a fixed
        // hold, which would be wrong if execution ever became synchronous; today `execRoute` returns at once, so the
        // floor is nearly the whole wait.
        Long since = this.startedRunningAt.get(route);
        long showFor = since == null ? 0
            : ROUTE_MINIMUM_VISIBLE_MS - (System.currentTimeMillis() - since);

        if (showFor > 0)
        {
            SwingUtilities.invokeLater(() ->
            {
                javax.swing.Timer rest = new javax.swing.Timer((int) showFor,
                    e -> clearRunningRoute(route));

                rest.setRepeats(false);
                rest.start();
            });

            return;
        }

        clearRunningRoute(route);
    }

    private void clearRunningRoute(String route)
    {
        this.routesExecuting.remove(route);

        Long began = this.startedRunningAt.remove(route);

        if (this.ui.getModel() != null && this.ui.getModel().isDebug())
        {
            this.ui.getModel().log("Route " + route + " no longer running"
                + (began == null ? "" : " after " + (System.currentTimeMillis() - began) + "ms"));
        }

        SwingUtilities.invokeLater(() -> refreshRouteList());
    }

    /**
     * Puts every play button back; called by a database sync, an import and a completed route edit, not by
     * `refreshRouteList`, which a route finishing also reaches, so the first route to complete would wipe the spinner
     * off every other running one.
     */
    public void resetRouteSpinners()
    {
        this.routesExecuting.clear();
        this.startedRunningAt.clear();
    }

    /**
     * Opens the named route in the route editor, also while the layout editor is open.
     */
    public void editRoute(String routeName)
    {
        new Thread(() ->
        {
            // Looked up once: testing one lookup and dereferencing a second let a route deleted between the two throw
            // on a worker.
            Route asked = routeName == null ? null : this.ui.getModel().getRoute(routeName);

            if (asked != null) openEditor(routeName, asked, I18n.f("route.ui.dialogEditRouteWithId", routeName,
                asked.getId()));
        }).start();
    }

    /** Add Route and Routes &gt; New Route...: the route editor on a new route, offered the first free "Route n". */
    public void addRoute()
    {
        new Thread(() ->
        {
            String proposedName = I18n.t("route.ui.route") + " %s";
            int i = 1;

            while (this.ui.getModel().getRoute(String.format(proposedName, i)) != null) i++;

            openEditor(String.format(proposedName, i), null, I18n.t("route.ui.dialogAddNewRoute"));
        }).start();
    }

    /** The route editor's one opener, on the EDT where a JFrame is built; `route` null is a new one, offered `name`. */
    private void openEditor(String name, Route route, String title)
    {
        SwingUtilities.invokeLater(() ->
        {
            // One at a time, asked right before constructing: asked on a worker, two quick clicks opened two
            RouteEditorWindow open = this.ui.routeEditorOpen();

            if (open != null)
            {
                JOptionPane.showMessageDialog(this.ui.frame(), I18n.t("route.ui.errorOnlyOneRouteEditorAllowed"));

                open.requestFocus();
                open.toFront();

                return;
            }

            // The route itself, not its name to look up again: its read-only behavior is testable without a station.
            RouteEditorWindow editor = this.ui.openRouteEditor(route == null ? null : name, route);

            // Offered, not imposed: ordinary text in the box; Save refuses an empty name.
            if (route == null) editor.proposeName(name);

            // Not over a locked route's own title: a Central Station route opens grayed and its title says why.
            if (!editor.isLocked()) editor.setTitle(title);
            editor.setVisible(true);
        });
    }

    /**
     * Makes a copy of the named route.
     */
    public void duplicateRoute(String routeName)
    {
        new Thread(()->
        {  
            if (routeName != null)
            {
                Route currentRoute = this.ui.getModel().getRoute(routeName);

                if (currentRoute != null && currentRoute instanceof Route)
                {
                    String proposedName = currentRoute.getName() + " (" + I18n.t("route.ui.copy") + " ";

                    int i = 1;

                    while (this.ui.getModel().getRoute(proposedName + i + ")") != null) i++;

                    final LayoutDiagram before = this.ui.shownDiagram();

                    this.ui.getModel().newRoute(proposedName + i + ")", currentRoute.getRoute(), 
                            currentRoute.getS88(), currentRoute.getTriggerType(), false, currentRoute.getConditions()); 

                    // The list first, and again after the sync: the copy exists the moment newRoute returns, and the
                    // sync is a network round trip that can throw off the event thread (a station not answering ended
                    // this worker before the refresh ran).
                    refreshRouteList();

                    try
                    {
                        // Ensure route changes are synced
                        this.ui.syncAfterAnEdit();
                    }
                    finally
                    {
                        // Whatever the station said, the copy is real and the list has to show it
                        this.ui.redrawRouteSquaresOrRebuild(before);

                        refreshRouteList();
                    }
                }  
            }
        }).start();
    }

    /**
     * Asks for a search string, then enables or disables every route whose name matches.
     */
    public void BulkEnableOrDisable(boolean enable)
    {
        // The question is asked on the event thread: a modal JOptionPane raised inside `new Thread(...)` pumps events
        // from a thread Swing does not expect and can come up behind the window or not at all.  The thread below stays
        // for what it was really for, a write per route and one station sync.
        String searchString = JOptionPane.showInputDialog(
            this.ui.frame(),
            I18n.f(
                "route.ui.promptEnterSearchStringWithS88State",
                enable ? I18n.t("ui.stateEnabled") : I18n.t("ui.stateDisabled")
            ),
            "*"
        );

        // Cancel returns null, which is not the same as an empty search: `!"".equals(null)` is true, so the loop ran and
        // getName().contains(null) threw on a worker, skipping the sync and refresh that follow it.
        if (searchString == null || "".equals(searchString)) return;

        enableOrDisableMatching(searchString, enable);
    }

    /** Sets automatic execution for each route whose name contains `search` ("*" for all), past the prompt (MT-467). */
    public void enableOrDisableMatching(String search, boolean enable)
    {
        new Thread(()->
        {
            // Whether the station has heard of any of them (OB-155): one sync per batch, none when every route was
            // allocated here.
            boolean anyOnTheStation = false;
            LayoutDiagram before = this.ui.shownDiagram();

            for (String routeName : this.ui.getModel().getRouteList())
            {
                Route r = this.ui.getModel().getRoute(routeName);

                // The list is a copy but the lookup is not, and a sync's re-read of a station route briefly removes an
                // id: a name from a list may not be a route.
                if (r == null) continue;

                if (r.hasS88() || r.isEnabled())
                {
                    if (r.getName().contains(search) || "*".equals(search))
                    {
                         // Read before the write, which replaces the route object; the lock, not the id, says whether
                         // the station carried it.
                         if (r.isLocked()) anyOnTheStation = true;

                         // The same write enableOrDisableRoute uses, so the two cannot drift; the guards around it stay
                         // separate because this loop syncs once per batch, not once per route.
                         writeRouteEnabledState(r, enable);
                    }
                }
            }

            if (anyOnTheStation) this.ui.syncAfterAnEdit();

            this.ui.redrawRouteSquaresOrRebuild(before);
            refreshRouteList();
        }).start();
    }

    /** The one route-enabled write both callers make, so it cannot drift; guards and syncs stay with the callers. */
    void writeRouteEnabledState(Route r, boolean enable)
    {
        this.ui.getModel().editRoute(r.getName(), r.getName(), r.getRoute(), r.getS88(), r.getTriggerType(), enable,
                r.getConditions());
    }

    /** `deleteRoute`'s body. */
    void deleteRoute(String routeName)
    {
        Route route = this.ui.getModel().getRoute(routeName);
        
        if (route != null)
        {            
            // Counted before the delete, as afterwards nothing is left to count: deleting a route removes the other
            // routes' commands that run it, and the question says how many routes call it.
            int calledBy = this.ui.getModel().routesCalling(route.getName()).size();

            int dialogResult = JOptionPane.showOptionDialog(
                this.controls.RoutePanel,
                calledBy > 0
                    ? I18n.f("route.ui.confirmDeleteRouteWithCallers", route.getName(), calledBy)
                    : I18n.f("route.ui.confirmDeleteRoute", route.getName()),
                I18n.t("route.ui.dialogDeleteRoute"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                // Default to No: Enter should not delete a route by accident.
                WrappingOptionPaneUI.YES_NO_OPTS[1]
            );
            
            if (dialogResult == JOptionPane.YES_OPTION)
            {
                // Read before the delete, the only moment the lock exists (OB-155).  The lock, not the id, says whether
                // the station carried the route; see enableOrDisableRoute.
                boolean wasLocal = !route.isLocked();

                LayoutDiagram before = this.ui.shownDiagram();

                // Not the model's `deleteRoute`, which `editRoute` uses to delete and re-add and which keeps callers:
                // this takes the route out of every route that runs it.
                this.ui.getModel().deleteRouteAndItsCalls(route.getName());
                refreshRouteList();

                // Only when the station could have known the route: one with no lock never came from the station, so a
                // sync (the whole database, behind a modal spinner) can bring back nothing about it.
                if (!wasLocal) this.ui.syncAfterAnEdit();

                // Again after the sync, as `duplicateRoute` does: the sync re-adds routes, so the table would point at
                // replaced instances.
                if (!wasLocal) refreshRouteList();

                this.ui.redrawRouteSquaresOrRebuild(before);
                this.ui.repaintLoc();
            }
        }
    }

    /** Prompts for a new route ID; the model refuses one already taken, and a non-numeric answer is said as such. */
    void changeRouteId(String routeName)
    {        
        try
        {
            Route currentRoute = this.ui.getModel().getRoute(routeName);
            
            if (currentRoute != null)
            {
                String input = JOptionPane.showInputDialog(
                    this.ui.frame(),
                    I18n.t("route.ui.promptEnterNewRouteId"),
                    currentRoute.getId()
                );

                if (input != null)
                {
                    int newId = Integer.parseInt(input);

                    if (newId != currentRoute.getId())
                    {
                        if (newId < 1) throw new NumberFormatException();

                        LayoutDiagram before = this.ui.shownDiagram();

                        if (!this.ui.getModel().changeRouteId(routeName, newId))
                        {
                            JOptionPane.showMessageDialog(
                                this.ui.frame(),
                                I18n.t("route.ui.errorDuplicateRouteId")
                            );
                        }

                        // Both ends, because either could be the station's (OB-155): the old route's lock says whether
                        // it carried the route, the new id's range whether it could have issued the id.
                        if (!org.traincontrol.marklin.MarklinControlStation.isLocalRouteId(newId)
                            || currentRoute.isLocked())
                        {
                            this.ui.syncAfterAnEdit();
                        }

                        this.ui.redrawRouteSquaresOrRebuild(before);
                        refreshRouteList();
                    }
                }
            }
        }
        catch (HeadlessException | NumberFormatException e)
        {
            JOptionPane.showMessageDialog(
                this.ui.frame(),
                I18n.t("route.ui.errorIdMustBePositiveInteger")
            );
        }
    }

    /** `getRouteAtCursor`'s body. */
    public Route getRouteAtCursor(MouseEvent evt)
    {
        try
        {
            javax.swing.JTable list = this.controls.RouteList;

            return (Route) list.getValueAt(list.rowAtPoint(evt.getPoint()), list.columnAtPoint(evt.getPoint()));
        }
        catch (RuntimeException e)
        {
            return null;
        }  
    }

    /** `enableOrDisableRoute`'s body. */
    void enableOrDisableRoute(String routeName, boolean enable)
    {
        new Thread(() ->
        {
            Route r = this.ui.getModel().getRoute(routeName);

            // A name from a list is not a route: `editRoute` and a sync's re-read of a station route both delete and
            // re-add, so a route can be absent between choosing the name and this lookup, and on a worker with no
            // handler that fails silently.
            if (r == null) return;

            // Only enabling needs an s88, which is what lets a route FIRE itself; a route enabled with no s88 (Bulk's
            // filter allows it) must still be disableable from its own right-click item.
            if (!enable || r.hasS88())
            {
                // Sync only when the station carried the route (OB-155): the write below is a delete-and-re-add in the
                // LOCAL database and tells the station nothing, so for any other route the round trip (the whole
                // database, behind a modal spinner) brings back nothing.  The route's LOCK says it (only the sync's
                // import sets it), the id does not: most of Adam's own routes predate `isLocalRouteId`'s cutover.  Read
                // before the write, which replaces the route object.
                final boolean stationCarriedIt = r.isLocked();
                final LayoutDiagram before = this.ui.shownDiagram();

                writeRouteEnabledState(r, enable);

                if (stationCarriedIt) this.ui.syncAfterAnEdit();

                this.ui.redrawRouteSquaresOrRebuild(before);

                refreshRouteList();
            }
            else
            {
                javax.swing.SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                    this.ui.frame(),
                    I18n.f("route.ui.errorS88RequiredForAutoFire", r.getName())
                ));
            }
        }).start();
    }

    /**
     * A click on the route list: the play button runs its route, and a row asks first - or, with the power off, the
     * whole cell opens the route's editor and asks nothing (FR-140, FR-164).  `RouteListMouseClicked`'s
     * body.
     */
    public void RouteListMouseClicked(MouseEvent evt)
    {
        // Three answers, one for each way of clicking a route (FR-043, MT-217; Adam: "if play button is hit, route
        // executes without confirming.  If route is left-clicked elsewhere, pop up the confirmation first.  If
        // right-clicked, then show the right click menu."): the confirmation was removed when a left click anywhere ran
        // the route, and having to aim, which only the button asks, makes it unnecessary.
        clearFoundRoute();

        Route route = getRouteAtCursor(evt);

        if (route == null) return;

        if (!SwingUtilities.isLeftMouseButton(evt))
        {
            // The right-click menu is RouteContextMenu's own business - it listens for the popup
            // trigger on press and release, which is where a platform decides what a right click is.
            return;
        }

        // WITH THE POWER OFF, THE CELL OPENS THE ROUTE'S EDITOR (FR-140): nothing could run, so the click is taken as
        // wanting to see or change the route.  The button, drawn as a wrench then, does the same (FR-164); the
        // right-click menu's Execute Route still runs it.
        if (routeListEditsRoutes())
        {
            editRoute(route.getName());

            return;
        }

        if (isOverTheRoutePlayButton(evt))
        {
            // Disabled means disabled (MT-217): a grayed button that still fired would start the same route twice.
            // The guard sits in executeRoute, the one funnel every door goes through (OB-090).
            executeRoute(route.getName());

            return;
        }

        // We need to set this in case there are popup windows
        this.ui.setAlwaysOnTop(true);

        int dialogResult = JOptionPane.showOptionDialog(
            this.controls.RoutePanel,
            I18n.f("route.ui.confirmExecuteRouteWithId", route.getName(),
                this.ui.getModel().getRouteId(route.getName())),
            I18n.t("route.ui.dialogExecution"),
            JOptionPane.YES_NO_OPTION,
            JOptionPane.PLAIN_MESSAGE,
            null,
            WrappingOptionPaneUI.YES_NO_OPTS,
            WrappingOptionPaneUI.YES_NO_OPTS[0] // default selection
        );

        if (dialogResult == JOptionPane.YES_OPTION) executeRoute(route.getName());

        // Revert preference
        this.ui.windowAlwaysOnTopAsChosen();
    }

    /** Whether the route list opens a route's editor rather than running it: the power is off (FR-140, FR-164). */
    public boolean routeListEditsRoutes()
    {
        return this.ui.getModel() != null && !this.ui.getModel().getPowerState();
    }

    /**
     * Whether a click landed on a cell's play button rather than on the cell.  The button's box is worked out from the
     * cell's own rectangle, as the renderer paints it at the right-hand end, not from anything the renderer remembers:
     * it is one component reused for every cell, so it would answer for whichever cell was painted last.
     */
    public boolean isOverTheRoutePlayButton(MouseEvent evt)
    {
        int row = this.controls.RouteList.rowAtPoint(evt.getPoint());
        int column = this.controls.RouteList.columnAtPoint(evt.getPoint());

        if (row < 0 || column < 0) return false;

        // An empty cell has no button: the last row is padded out to three columns with nulls.
        if (this.controls.RouteList.getValueAt(row, column) == null) return false;

        Rectangle cell = this.controls.RouteList.getCellRect(row, column, true);

        Rectangle button = routePlayButtonBox(cell);

        return button.contains(evt.getPoint());
    }

    /**
     * Asks for a route by name and goes to it (FR-044): matched case-insensitively, and on a unique CONTAINS when
     * nothing matches exactly; ambiguity is never resolved by guessing (MT-218 asks).
     */
    public void findRoute()
    {
        String asked = JOptionPane.showInputDialog(this.ui.frame(), I18n.t("route.ui.promptFindRoute"),
            I18n.t("route.ui.menuFindRoute"), JOptionPane.PLAIN_MESSAGE);

        // Cancel returns null, not an empty search, and neither is worth a "no such route" complaint about an
        // unanswered question.
        if (asked == null || asked.trim().isEmpty()) return;

        String wanted = asked.trim();

        List<String> matches = routesMatchingIn(this.ui.getModel().getRouteList(), wanted);

        if (matches.isEmpty())
        {
            JOptionPane.showMessageDialog(this.ui.frame(), I18n.f("route.ui.errorNoSuchRoute", wanted));

            return;
        }

        String found = matches.get(0);

        // More than one: ask, rather than guess or refuse (MT-218).
        if (matches.size() > 1)
        {
            found = (String) JOptionPane.showInputDialog(this.ui.frame(),
                I18n.t("route.ui.promptWhichRoute"), I18n.t("route.ui.menuFindRoute"),
                JOptionPane.PLAIN_MESSAGE, null, matches.toArray(), matches.get(0));

            // Canceled, which is not the same as choosing the first one.
            if (found == null) return;
        }

        showRouteInTheList(found);
    }

    /** Brings the route list up, scrolls to a route (`name`, as the model spells it) and highlights it. */
    void showRouteInTheList(String name)
    {
        this.foundRoute = name;

        // Found by identity, not by index: the designer's ordering is not a contract.
        int routesAt = this.controls.KeyboardTab.indexOfComponent(this.controls.RoutePanel);

        if (routesAt >= 0) this.controls.KeyboardTab.setSelectedIndex(routesAt);

        javax.swing.JTable table = this.controls.RouteList;

        for (int row = 0; row < table.getRowCount(); row++)
        {
            for (int column = 0; column < table.getColumnCount(); column++)
            {
                Object at = table.getValueAt(row, column);

                if (!(at instanceof Route) || !name.equals(((Route) at).getName())) continue;

                table.scrollRectToVisible(table.getCellRect(row, column, true));
                table.repaint();

                return;
            }
        }

        // In the model but not in the table (mid-rebuild, or filtered out): the highlight is set, so the next repaint
        // shows it.
        table.repaint();
    }

    /** Forgets the found route, so the highlight does not outlive the question it answered. */
    public void clearFoundRoute()
    {
        if (this.foundRoute == null) return;

        this.foundRoute = null;
        this.controls.RouteList.repaint();
    }

    /**
     * Rebuilds the route list from the model.
     */
    public void refreshRouteList()
    {
        // singlePass, not invokeLater: joins a pass already running rather than asking for another.
        CoalescedWorker.singlePass(() ->
        {
            DefaultTableModel tableModel = new DefaultTableModel()
            {
                @Override
                public boolean isCellEditable(int row, int column)
                {
                    return false;
                }
            };

            tableModel.setColumnCount(ROUTE_UI_COLS);

            Object[] items = new Object[ROUTE_UI_COLS];

            List<String> names = this.ui.getModel().getRouteList();

            if (Preference.ROUTES_BY_NAME.flag())
            {
                Collections.sort(names);
            }
            
            // Collect the objects to store in the grid - no more strings
            List<Route> routes = names.stream().map(this.ui.getModel()::getRoute).collect(Collectors.toList());

            int i = 0;
            while (!routes.isEmpty())
            {
                items[i++] = routes.get(0);
                routes.remove(0);

                if (i == ROUTE_UI_COLS || routes.isEmpty())
                {
                    i = 0;

                    tableModel.addRow(items);

                    items = new Object[ROUTE_UI_COLS];
                }
            }

            this.controls.RouteList.setModel(tableModel);
            this.controls.RouteList.setShowGrid(false);  

            for (int j = 0; j < ROUTE_UI_COLS; j++)
            {
                this.controls.RouteList.getColumnModel().getColumn(j).setCellRenderer(this.renderers.get());
            }

            // Grayed, each says why
            boolean any = !names.isEmpty();
            this.controls.BulkEnable.setEnabled(any);
            this.controls.BulkEnable.setToolTipText(I18n.t(any ? "ui.main.tooltip.bulkEnable" : "route.ui.tooltipNoRoutes"));
            this.controls.BulkDisable.setEnabled(any);
            this.controls.BulkDisable.setToolTipText(I18n.t(any ? "ui.main.tooltip.bulkDisable" : "route.ui.tooltipNoRoutes"));

            // Update autonomy route list
            this.ui.updateAutoRouteList();

            // this.RouteList.setToolTipText("Left click route to execute, right click to edit");
        });
    }

    /** Routes &gt; Import Routes: the file, the replace and re-arm questions, then the import under BusyDialog. */
    public void importRoutes()
    {
        // The chooser stays on the event thread (OB-137): a modal JFileChooser shown from another thread is painted
        // from two threads at once.  The slow half (parsing, the Central Station sync) runs off it under BusyDialog.
        JFileChooser fc = this.ui.getFileChooser(JFileChooser.OPEN_DIALOG, "json");

        if (fc.showOpenDialog(this.ui.frame()) != JFileChooser.APPROVE_OPTION) return;

        final File chosen = fc.getSelectedFile();

        // Every route there is goes (`importRoutes`), so it asks first, saying how many; No is the default.
        int existing = this.ui.getModel().getRouteList().size();

        String replaces = existing == 1 ? I18n.t("route.ui.confirmReplaceTheOneRoute")
            : I18n.f("route.ui.confirmReplaceAllRoutes", existing);

        if (existing > 0 && JOptionPane.showOptionDialog(this.ui.frame(), replaces,
            I18n.t("route.ui.titleImportRoutes"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1])
            != JOptionPane.YES_OPTION) return;

        // Held rather than thrown: the work half must not raise a dialog.
        final Exception[] failed = new Exception[1];
        final int[] added = new int[1];
        final int[] rearmed = new int[1];

        // Read and asked about here, before anything is replaced: routes saved armed come back armed only if the user
        // says so.  A file this cannot read is reported by the import below.
        String read = null;

        try
        {
            read = new String(Files.readAllBytes(Paths.get(chosen.getPath())), StandardCharsets.UTF_8);
        }
        catch (Exception unreadable)
        {
            failed[0] = unreadable;
        }

        final String json = read;

        final List<String> savedArmed = json == null
            ? Collections.<String>emptyList() : this.ui.getModel().routesSavedArmed(json);

        // No is the default: an import that starts nothing cannot surprise anybody.  Routes by name (MT-496), in a
        // Details list under the question.
        final boolean arm = !savedArmed.isEmpty() && JOptionPane.showOptionDialog(this.ui.frame(),
            DetailsArea.message(I18n.f("route.ui.confirmRearmImported", savedArmed.size()), savedArmed),
            I18n.t("route.ui.confirmRearmImportedTitle"),
            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, WrappingOptionPaneUI.YES_NO_OPTS,
            WrappingOptionPaneUI.YES_NO_OPTS[1])
            == JOptionPane.YES_OPTION;

        final LayoutDiagram before = this.ui.shownDiagram();

        this.controls.importRoutesMenuItem.setEnabled(false);

        BusyDialog.run(this.ui.frame(), I18n.t("ui.busySyncingWithCS"),
            () ->
            {
                if (failed[0] != null) return;

                try
                {
                    added[0] = this.ui.getModel().importRoutes(json, arm);

                    // Counted from what the import armed, as the log counts it (MT-497): a route with no sensor is not
                    // armed.
                    for (String name : savedArmed)
                    {
                        Route imported = this.ui.getModel().getRoute(name);

                        if (arm && imported != null && imported.isEnabled()) rearmed[0]++;
                    }

                    Preference.node().put(Preference.LAST_USED_FOLDER.key, chosen.getParent());

                    this.ui.syncAfterAnEdit();
                }
                catch (Exception e)
                {
                    failed[0] = e;
                }
            },
            () ->
            {
                this.controls.importRoutesMenuItem.setEnabled(true);

                if (failed[0] != null)
                {
                    JOptionPane.showMessageDialog(this.ui.frame(),
                        I18n.t("route.ui.errorFailedToImportRoutesCheckLog"));

                    this.ui.getModel().logf("route.errorImportFailedWithMessage", failed[0].getMessage());

                    this.ui.getModel().log(failed[0]);

                    return;
                }

                this.ui.redrawRouteSquaresOrRebuild(before);
                this.ui.repaintLoc();

                resetRouteSpinners();
                refreshRouteList();

                // The routes arrive off and the door says so, or, asked, the ones saved armed come back armed.  A route
                // with an emergency stop among other commands is split into a stop-only route, named too.
                List<String> split = new ArrayList<>();

                for (String[] pair : this.ui.getModel().getRoutesSplitByLastImport()) split.add(pair[0]);

                String notice = rearmed[0] > 0
                    ? I18n.f(MarklinControlStation.IMPORTED_ROUTES_REARMED, added[0],
                        rearmed[0])
                    : I18n.f(MarklinControlStation.IMPORTED_ROUTES_NOTICE, added[0],
                        I18n.t("ui.main.bulkEnable"), I18n.t("route.ui.menuEnableAutoExecution"));

                JOptionPane.showMessageDialog(this.ui.frame(), split.isEmpty() ? notice
                    : DetailsArea.message(notice + "\n\n" + I18n.t("route.ui.infoImportSplitStopRoutes"), split));
            });
    }
}
