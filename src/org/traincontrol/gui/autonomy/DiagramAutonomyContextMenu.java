package org.traincontrol.gui.autonomy;

import java.util.List;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.TurningArc;
import org.traincontrol.util.I18n;

/**
 * This class represents a right-click menu on the track diagram, to control autonomy
 * @author Adam
 */
public final class DiagramAutonomyContextMenu extends JPopupMenu
{    
    /** What the diagram's autonomy menu asks of the main window; each member is documented where `TrainControlUI` implements it. */
    public interface Main extends ReturnHomeMenuItem.Main, org.traincontrol.gui.util.FeatureMain.WithSetup
    {
        boolean addAutonomyFacingItems(JPopupMenu menu, org.traincontrol.automationui.TileGraph.TileKey tile);
        boolean anEditorIsOpenOrOnItsWay();
        AutonomyOverlayToggle autonomyOverlayToggle();
        org.traincontrol.automationui.AutonomySession autonomySession();
        JPopupMenu buildAutonomyTileMenu(org.traincontrol.automationui.TileGraph.TileKey tile);
        boolean canStartAutonomy();
        DiagramTrainKeys diagramLocGestures();
        java.awt.Window dialogParent();
        void editRoute(String name);
        Locomotive getActiveLoc();
        boolean isAutonomyLoaded();
        void itemsPressFromWindow(java.awt.Component menu, java.awt.Window from);
        void jumpToAutonomyLocTab();
        boolean mayBeSentByHandNow(org.traincontrol.automation.Layout railway, Locomotive train);
        void openAutonomyEditor(org.traincontrol.automationui.TileGraph.TileKey where);
        void openLocomotiveAutonomySettings(Locomotive l);
        void pressIsActive(org.traincontrol.automationui.AutonomySession setup, Locomotive train, boolean active);
        void requestStartAutonomy() throws Exception;
        void requestStopAutonomy() throws Exception;
        void sendATrainByHand(org.traincontrol.automation.Layout railway, List<Edge> path, Locomotive train);
        void showOpenEditor();
        String squareHeading(org.traincontrol.automationui.TileGraph.TileKey tile);
        JMenuItem stationSettingsItem(org.traincontrol.automationui.TileGraph.TileKey tile);
        StationCaptionText stationCaptions();
        void stationWindowsFollow(org.traincontrol.automationui.TileGraph.TileKey tile);
        JMenuItem trainWindowItem(org.traincontrol.automationui.TileGraph.TileKey tile);
        String whyAutonomyEditorCannotOpen();
        String[] whyStartAndAHandSendAreRefused();
    }
    /** Its tooltips wrapped where a line will not hold them, as it is shown (FR-112) - whatever set them. */
    @Override
    public void show(java.awt.Component invoker, int x, int y)
    {
        TooltipText.wrapTheTooltips(this);
        from = javax.swing.SwingUtilities.getWindowAncestor(invoker);
        ui.itemsPressFromWindow(this, from);
        if (looking != null) makeRoomForTheAnswer();
        super.show(invoker, x, y);
        if (looking != null) turnWhileLooking();
    }

    public static final int MAX_PATHS = 12;

    /**
     * How long the menu waits for its destinations, in ms (FR-355): with the railway free a search takes a fraction of
     * it, so the menu opens complete, and a click answered within about 200 ms still feels answered at once.
     */
    private static final int SHOWN_AFTER_MS = 150;

    /** Turns at the end of the looking line, where the arrow comes; painted, as an icon would push every item's text aside. */
    private static final TurningArc ARC = new TurningArc(14);
    /** What it takes there, in pixels. */
    private static final int ARC_ROOM = 22;

    /** Stands for the answer while the railway still looks for it. */
    private static final PathOptions LOOKING = new PathOptions(null, null, null, null);
    /** One search at a time, and behind it only the newest: one waiting for the railway's monitor can't be stopped (FR-355). */
    private static final java.util.concurrent.ThreadPoolExecutor SEARCHES = searches();

    private static java.util.concurrent.ThreadPoolExecutor searches()
    {
        java.util.concurrent.ThreadPoolExecutor pool = new java.util.concurrent.ThreadPoolExecutor(1, 1, 10,
            java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.ArrayBlockingQueue<>(1), search ->
            {
                Thread worker = new Thread(search, "DiagramAutonomyContextMenu options");
                worker.setDaemon(true);
                worker.setUncaughtExceptionHandler(org.traincontrol.marklin.MarklinControlStation.THREAD_ERRORS);
                return worker;
            }, new java.util.concurrent.ThreadPoolExecutor.DiscardOldestPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /** The last right-click still waiting for its answer, on the event thread; an answer to any other is dropped. */
    private static javax.swing.Timer asked;

    /** The line shown while the railway looks for this train's destinations; null once it has answered. */
    private JMenuItem looking;
    /** Takes that line's place once there are destinations: only then has the line an arrow. */
    private javax.swing.JMenu sendTo;
    private Locomotive lookingFor;
    private java.awt.Window from;

    /** Kept so the actions built below can reach them when they fire, after the constructor has returned. */
    private final Main ui;

    private final org.traincontrol.automationui.TileGraph.TileKey station;

    /**
     * The square the pointer was over, station or not: a RUNNING layout's answers (where this train may go) are about a
     * station, the setup's (become a station, which way trains run, how long) about the square.
     */
    private final org.traincontrol.automationui.TileGraph.TileKey here;

    private final org.traincontrol.automationui.AutonomySession session;
    
    /**
     * Builds this menu for a square and shows it, if it has anything to say.  The one way in (the constructor is
     * private), so the show-only-if-non-empty check cannot be missing at one call site: an empty menu is a gray box.
     *
     * @param ui the application
     * @param station the sensor the caption is about, or null for the diagram-wide menu
     * @param here the square that was clicked, or null where the click was not on one
     * @param at the component the click landed on
     * @param x where in it
     * @param y where in it
     */
    public static void showFor(Main ui, org.traincontrol.automationui.TileGraph.TileKey station, org.traincontrol.automationui.TileGraph.TileKey here,
        final java.awt.Component at, final int x, final int y)
    {
        // A square's menu only with a setup loaded (OB-307), but a route square's own item always (D434), and only that
        // with Autonomy Controls unticked (FR-336); the diagram's own menu (no square) still opens, offering the setup.
        final org.traincontrol.base.LayoutDiagramComponent square = at instanceof LayoutLabel
            ? ((LayoutLabel) at).getComponent() : null;
        final boolean route = square != null && square.isRoute();
        final boolean routeOnly = (station != null || here != null) && (ui == null || !ui.isAutonomyLoaded()
            || route && ui.autonomyOverlayToggle() != null && !ui.autonomyOverlayToggle().isOverlayShown());

        if (routeOnly && (ui == null || !route)) return;
        if (ui != null && !routeOnly) ui.stationWindowsFollow(here != null ? here : station);

        // The railway is asked off the event thread (OB-192): `getPossiblePaths` is `synchronized` on the
        // `Layout`, and a dispatch holds that monitor across a `CONFIGURE_SLEEP` per accessory.  The square is resolved
        // here, on the event thread, as `getAutonomyPointForTile` goes through the LAZY `getAutonomySession()`; only
        // the Point, a value, crosses to the worker.
        final Point standing = !routeOnly && ui != null && ui.getModel() != null && ui.getModel().hasAutoLayout()
            ? ui.stationCaptions().getAutonomyPointForTile(station != null ? station : here) : null;

        final java.util.function.Function<PathOptions, DiagramAutonomyContextMenu> open = options ->
        {
            DiagramAutonomyContextMenu menu = routeOnly ? new DiagramAutonomyContextMenu(ui, square)
                : new DiagramAutonomyContextMenu(ui, station, here, options);
            menu.addRouteItem(square);
            // An empty menu is not worth showing.
            if (menu.getComponentCount() > 0)
            {
                // After the count, deliberately: a heading is not an item, and putting one on first would turn
                // "nothing to offer here" into a gray box with a station name in it.
                menu.headline();
                // Still on screen: `JPopupMenu.show` throws on a component taken off screen.
                if (at.isShowing()) menu.show(at, x, y);
            }
            return menu;
        };

        if (asked != null) asked.stop();
        asked = null;
        final org.traincontrol.automation.Layout railway = standing == null ? null : ui.getModel().getAutoLayoutIfLoaded();
        final Locomotive train = standing == null ? null : standing.getCurrentLocomotive();

        // No destinations to look for: no wait
        if (railway == null || train == null || !ui.mayBeSentByHandNow(railway, train))
        {
            javax.swing.SwingUtilities.invokeLater(() -> open.apply(null));
            return;
        }

        final DiagramAutonomyContextMenu[] menu = new DiagramAutonomyContextMenu[1];
        final javax.swing.Timer wait = new javax.swing.Timer(SHOWN_AFTER_MS, event -> menu[0] = open.apply(LOOKING));
        wait.setRepeats(false);
        asked = wait;
        SEARCHES.execute(() ->
        {
            final PathOptions[] options = new PathOptions[1];
            try
            {
                options[0] = gatherPathOptions(ui, standing);
            }
            finally
            {
                javax.swing.SwingUtilities.invokeLater(() ->
                {
                    if (asked != wait) return;
                    wait.stop();
                    asked = null;
                    if (options[0] != null) options[0].sortAsRead(ui.getAutonomySession());
                    if (menu[0] == null) open.apply(options[0]);
                    else menu[0].fillIn(options[0]);
                });
            }
        });
        wait.start();
    }

    /** What the paths section needs from the railway, gathered off the event thread: answers, not questions. */
    static final class PathOptions
    {
        /** The train these paths belong to, so the menu can tell the answer is about the train it is now drawing. */
        final Locomotive locomotive;

        /** Offerable, and a square autonomy would choose: the top-level list. */
        final List<List<Edge>> shown;

        /** Offerable, but never chosen by autonomy: More Destinations. */
        final List<List<Edge>> other;

        // No count of everything the search returned (OB-205): comparing against it made the "..." appear whenever
        // anything was filtered.  See `theListWasCutShort`.

        /**
         * The railway these paths were found on, which the destination sends on: a replaced railway refuses at its
         * fence.
         */
        final org.traincontrol.automation.Layout railway;

        private PathOptions(org.traincontrol.automation.Layout railway, Locomotive locomotive, List<List<Edge>> shown,
            List<List<Edge>> other)
        {
            this.railway = railway;
            this.locomotive = locomotive;
            this.shown = shown;
            this.other = other;
        }

        /**
         * By the name shown, as read (OB-450: ParkingTrack4 before ParkingTrack10), the rule Why not Moving? sorts by.
         * On the event thread, which owns the setup's station index.
         */
        void sortAsRead(org.traincontrol.automationui.AutonomySession setup)
        {
            java.util.Comparator<List<Edge>> asRead = java.util.Comparator.comparing(
                (List<Edge> path) -> stationName(setup, path.get(path.size() - 1).getEnd()),
                org.traincontrol.util.Util::compareAsRead).thenComparing(Edge::pathToString);

            shown.sort(asRead);
            other.sort(asRead);
        }
    }

    /**
     * Whether the menu offers the "..." at the foot of the list: only when there were more destinations than fitted
     * (FR-058), counting only those this menu could have shown (OB-205).
     */
    static boolean theListWasCutShort(int offered, int shown, int inMoreDestinations)
    {
        return offered > shown + inMoreDestinations;
    }

    /**
     * Asks the railway everything the paths section needs, on the caller's thread.  MUST NOT BE CALLED ON THE EVENT
     * THREAD (`showFor` arranges that): every call in here is `synchronized` on the `Layout`.  Answers null wherever
     * there is nothing to list.
     */
    private static PathOptions gatherPathOptions(Main ui, Point current)
    {
        // The constructor's first gates, so a gather never takes the railway's monitor for
        // a menu that will not draw it.
        if (ui == null || current == null || ui.anEditorIsOpenOrOnItsWay()) return null;

        // ASKED ONCE, NOT BUILT: this runs on a worker, and Unload can clear the model between asking whether
        // there is a railway and asking for it
        final org.traincontrol.automation.Layout running = ui.getModel() == null ? null
            : ui.getModel().getAutoLayoutIfLoaded();

        if (running == null) return null;

        Locomotive locomotive = current.getCurrentLocomotive();

        // Per train, as its Auto tab card: another train sent by hand does not hide this one's (FR-187)
        if (locomotive == null || !ui.mayBeSentByHandNow(running, locomotive)) return null;

        List<List<Edge>> paths = withoutGoingNowhere(ui, running.getPossiblePaths(locomotive, true));

        // Switched-off squares are only in the autonomy tab; filtered rather than grayed.
        List<List<Edge>> shownPaths = new java.util.ArrayList<>();

        // Squares autonomy would never choose go in their own submenu, More Destinations (FR-058), asked through
        // `isChoosableByAutonomy`.
        List<List<Edge>> otherPaths = new java.util.ArrayList<>();

        for (List<Edge> path : paths)
        {
            Point end = path.get(path.size() - 1).getEnd();

            // Off this menu altogether (switched off, or excluded for this train), not counted towards the ellipsis.
            if (!running.isOfferableToOperator(end, locomotive)) continue;

            // Asked of the square, not of this train (which `isOfferableToOperator` has covered).
            if (running.isChoosableByAutonomy(end))
            {
                shownPaths.add(path);
            }
            else
            {
                otherPaths.add(path);
            }
        }

        return new PathOptions(running, locomotive, shownPaths, otherPaths);
    }

    /**
     * Puts the clicked square's name on top of every square's menu, grayed and bold like the editor's (OB-112), with
     * Station Settings... right under it where offered (MT-957); plain track is headed with its kind (OB-451).
     * Inserted, as the menu is already built.
     */
    private void headline()
    {
        org.traincontrol.automationui.TileGraph.TileKey subject = station != null ? station : here;

        if (headingText == null && (subject == null || session == null)) return;

        JMenuItem heading = new JMenuItem(headingText != null ? headingText : ui.squareHeading(subject));

        heading.setEnabled(false);
        heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD));

        boolean settingsFirst = getComponent(0) instanceof JMenuItem
            && I18n.t("autosetup.ui.menuStationSettings").equals(((JMenuItem) getComponent(0)).getText());

        insert(heading, 0);

        if (!settingsFirst) insert(new JPopupMenu.Separator(), 1);
    }

    /** The heading when set: the station's name over a station, or a route-only menu's square kind (D434). */
    private String headingText;

    /**
     * `station` is the sensor the caption is about, or null for the diagram-wide menu: a square rather than a name,
     * since a station is several Points and none is called what the caption says.  `here` is the square that was
     * clicked, or null where the click was not on one.  `options` is what `showFor` gathered off the event thread, or
     * null where there is nothing to list, or LOOKING.  NOTHING IN THIS CONSTRUCTOR MAY ASK THE RAILWAY ITSELF (see
     * `showFor`).
     */
    private DiagramAutonomyContextMenu(Main ui,
        org.traincontrol.automationui.TileGraph.TileKey station,
        org.traincontrol.automationui.TileGraph.TileKey here,
        PathOptions options)
    {
        this.ui = ui;
        this.station = station;
        this.here = here;
        this.session = ui.getAutonomySession();

        JMenuItem menuItem;

        // Nothing here while an editor has the diagram: it holds its own unsaved copy of the setup, so anything done
        // from this menu would be overwritten.  Says so, and offers the way there.
        if (ui.anEditorIsOpenOrOnItsWay())
        {
            menuItem = new JMenuItem(I18n.t("autosetup.ui.menuEditorIsOpen"));
            menuItem.setEnabled(false);
            add(menuItem);

            add(AutonomyMenu.goToOpenEditorItem(ui::showOpenEditor));

            return;
        }

        final boolean ready = ui.getModel().hasAutoLayout();

        // Start versus Graceful Stop asks isAutonomyBusy(), as every item in this branch does: isAutoRunning() clears the
        // instant Graceful Stop is pressed while trains coast, so Stop stays offered and Start does not appear.
        final boolean busy = ready && ui.isAutonomyBusy();

        final boolean held = ui.aRunHoldsTheSetup();

        // Found from the SQUARE, not the station, which is null on a pass-through Point (MT-069).
        final Point current = ready ? ui.stationCaptions().getAutonomyPointForTile(station != null ? station : here) : null;

        // A destination, or anywhere a train stands: a copy barred as a non-destination can hold one placed by hand.
        final boolean stationHere = current != null && (current.isDestination() || current.getCurrentLocomotive() != null);

        final Locomotive locomotive = stationHere ? current.getCurrentLocomotive() : null;

        // The STATION's name, not the copy's (FR-182).
        if (stationHere) headingText = stationName(current);

        // The clicked square's items first, autonomy as a whole last; headline() puts the name on top.
        JMenuItem settings = ui.stationSettingsItem(here);

        if (settings != null) add(settings);

        addSeparator();

        // Is Active tops the train's own items (FR-182)
        if (locomotive != null) addActive(locomotive);

        if (here != null && !held) ui.addAutonomyFacingItems(this, here);

        addSeparator();

        if (stationHere) addDestinations(locomotive, options);

        addSeparator();

        addHandDoors(current, locomotive, stationHere, busy, held);

        addSeparator();

        addSetupMenu();

        addSeparator();

        if (ready && !busy)
        {
            menuItem = new JMenuItem(ui.getModel().isSimulation() ? I18n.t("autolayout.ui.menuSimulateAutonomy")
                : I18n.t("autolayout.ui.menuStartAutonomy"));

            ControlHints.showShortcut(menuItem, ui.shortcutKeys("start autonomous operation"));

            // Grayed when it could not start (OB-050): canStartAutonomy asks the predicate the guard asks.  Asked once:
            // each answer reads the whole setup and railway on the event thread.
            boolean canStart = ui.canStartAutonomy();

            // Both sentences from one reading: Start's tooltip and the Return Home item's.
            String[] why = canStart ? null : ui.whyStartAndAHandSendAreRefused();

            menuItem.setEnabled(canStart);

            // Which of the four reasons it is, through the one rule (MT-263).
            if (!canStart) menuItem.setToolTipText(TooltipText.wrapped(why[0]));

            menuItem.addActionListener(event ->
            {
                try
                {
                    ui.requestStartAutonomy();
                }
                catch (Exception e)
                {
                    JOptionPane.showMessageDialog(ui.dialogParent(), e.getMessage());
                }
            });

            add(menuItem);

            // The hand doors' sentence, from the same reading
            String broken = why == null ? null : why[1];

            ReturnHomeMenuItem.addReturnHomeItem(this, ui, broken);
        }
        else if (ready)
        {
            menuItem = new JMenuItem(I18n.t("autolayout.ui.menuStopAutonomyGracefully"));

            ControlHints.showShortcut(menuItem, ui.shortcutKeys("stop autonomy gracefully"));
            menuItem.addActionListener(event ->
            {
                try
                {
                    ui.requestStopAutonomy();
                }
                catch (Exception e)
                {
                    JOptionPane.showMessageDialog(ui.dialogParent(), e.getMessage());
                }
            });

            add(menuItem);
        }

        tidy(this);
    }

    /** A route square's menu with no setup loaded (D434) or the overlay off: its kind; `showFor` adds its route. */
    private DiagramAutonomyContextMenu(Main ui, org.traincontrol.base.LayoutDiagramComponent square)
    {
        this.ui = ui;
        this.station = null;
        this.here = null;
        this.session = null;
        this.headingText = square.getUserFriendlyTypeName();
    }

    /** A route square's Edit Route (FR-336), the Routes tab's own, on top; grayed with why where no route has its ID. */
    private void addRouteItem(org.traincontrol.base.LayoutDiagramComponent square)
    {
        if (square == null || !square.isRoute()) return;

        // By ID: an edit replaces the Route the square was drawn with
        final org.traincontrol.base.Route route = ui.getModel().getRoute(square.getAddress());
        JMenuItem edit = new JMenuItem(I18n.t(route != null && route.isLocked() ? "route.ui.menuViewRouteDetails"
            : "route.ui.menuEditRoute"));
        edit.setEnabled(route != null);
        if (route == null) edit.setToolTipText(I18n.f("layout.ui.tooltipNoRouteWithId", "" + square.getAddress()));
        else edit.addActionListener(event -> ui.editRoute(route.getName()));
        if (getComponentCount() > 0) insert(new JPopupMenu.Separator(), 0);
        insert(edit, 0);
    }

    /** No divider first, last or twice in a row: each group above adds its own, empty or not. */
    private static void tidy(JPopupMenu menu)
    {
        for (int at = menu.getComponentCount() - 1; at >= 0; at--)
        {
            boolean divider = menu.getComponent(at) instanceof javax.swing.JSeparator;

            if (divider && (at == 0 || at == menu.getComponentCount() - 1
                || menu.getComponent(at - 1) instanceof javax.swing.JSeparator)) menu.remove(at);
        }
    }

    /**
     * Change Train at... first, Place <active> Here, Remove, Place Another Locomotive Here... last, then Edit
     * <name>..., never grouped with the autonomy items (FR-182).
     */
    private void addHandDoors(final Point current, Locomotive locomotive, boolean stationHere, boolean busy, boolean held)
    {
        // Station Settings' Train tab; while autonomy runs, only over a train (FR-111).
        JMenuItem trainWindow = here == null || locomotive == null && (stationHere ? busy : held) ? null
            : ui.trainWindowItem(here);

        boolean placesOne = trainWindow != null && I18n.t("autosetup.ui.menuPlaceHere").equals(trainWindow.getText());

        // With "Show autonomy" off no station comes with the click: the square clicked, where it is one (D419).
        final org.traincontrol.automationui.TileGraph.TileKey square = station == null && here != null && session != null
            && session.getStore().isStation(here) ? here : station;

        if (trainWindow != null && !placesOne) add(trainWindow);

        // Place a different locomotive here, FACING a chosen way: a square is several Points, one per arrival side, so
        // the copy must be picked.  Offered only on a destination (OB-284), the active one directly (FR-048).
        boolean placesTheActive = stationHere && ui.getActiveLoc() != null && current.isDestination() && !held
            && !ui.getActiveLoc().equals(locomotive);

        if (placesTheActive)
        {
            // The active one at the click, keeping its heading, through the diagram's one placement (FR-331)
            add(UiStyle.item(I18n.f("layout.ui.menuPlaceLocomotive", ui.getActiveLoc().getName()),
                () -> ui.diagramLocGestures().place(ui.getActiveLoc(), square, current, true)));
        }

        // Left out while a route runs.  Turning it is Change Direction (MT-086).
        if (stationHere && current.getCurrentLocomotive() != null && !held)
        {
            // As Delete takes it off (FR-331); a method, so this constructor asks the railway nothing.
            add(UiStyle.item(I18n.f("layout.ui.menuRemoveLocomotive", current.getCurrentLocomotive().getName()),
                () -> ui.diagramLocGestures().takeOff(current, square, false, true)));
        }

        if (placesOne)
        {
            // Beside Place <active> Here, it says it is for any other.
            if (placesTheActive) trainWindow.setText(I18n.t("autosetup.ui.menuPlaceAnotherHere"));

            add(trainWindow);
        }

        if (locomotive != null) add(editLocomotiveItem(locomotive));
    }

    /** "Send <name> To:" over any train (MT-922, MT-1230): its destinations, that it has none, or that they are looked for. */
    private void addDestinations(Locomotive locomotive, PathOptions options)
    {
        if (locomotive == null) return;

        add(grayed(new JMenuItem(I18n.f("autolayout.ui.menuSendTo", locomotive.getName()))));

        if (options == LOOKING)
        {
            lookingFor = locomotive;
            sendTo = new javax.swing.JMenu(I18n.t("autolayout.ui.menuDestinations"));
            looking = grayed(new JMenuItem(I18n.t("autolayout.ui.menuLooking"))
            {
                @Override
                protected void paintComponent(java.awt.Graphics g)
                {
                    super.paintComponent(g);
                    if (this == looking) ARC.paintIcon(this, g, getWidth() - ARC_ROOM, (getHeight() - ARC.getIconHeight()) / 2);
                }
            });
            add(looking);
        }
        else if (offersAny(locomotive, options)) listDestinations(this, locomotive, options);
        else add(grayed(new JMenuItem(I18n.t("autolayout.ui.menuNoDestinations"))));
    }

    private static JMenuItem grayed(JMenuItem item)
    {
        item.setEnabled(false);
        return item;
    }

    /** Until the answer comes or the menu closes. */
    private void turnWhileLooking()
    {
        new javax.swing.Timer(TurningArc.FRAME_MS, event ->
        {
            if (looking == null || !isVisible())
            {
                ((javax.swing.Timer) event.getSource()).stop();
                return;
            }
            ARC.advance();
            looking.repaint();
        }).start();
    }

    /** Whether there is a destination in the answer, and it is about the train standing here now. */
    private static boolean offersAny(Locomotive locomotive, PathOptions options)
    {
        return locomotive != null && options != null && locomotive.equals(options.locomotive)
            && !(options.shown.isEmpty() && options.other.isEmpty());
    }

    /** The looking line with room for its mark and all it may come to say, as the open menu does not grow (FR-355). */
    private void makeRoomForTheAnswer()
    {
        java.awt.Dimension size = looking.getPreferredSize();
        String says = looking.getText();
        looking.setText(I18n.t("autolayout.ui.menuNoDestinations"));
        size.width = Math.max(size.width, looking.getPreferredSize().width) + ARC_ROOM;
        looking.setText(says);
        looking.setPreferredSize(size);
        sendTo.setPreferredSize(size);
    }

    /** The answer, on the open menu: a submenu, as listed in place it would push another item under the pointer (FR-355). */
    private void fillIn(PathOptions options)
    {
        if (looking == null || !isVisible()) return;

        // Another railway by now: nothing found on the old one can be sent
        boolean any = offersAny(lookingFor, options) && options.railway == ui.getModel().getAutoLayoutIfLoaded();
        JMenuItem looked = looking;
        looking = null;
        if (!any)
        {
            looked.setText(I18n.t("autolayout.ui.menuNoDestinations"));
            looked.repaint();
            return;
        }

        listDestinations(sendTo.getPopupMenu(), lookingFor, options);
        TooltipText.wrapTheTooltips(sendTo);
        ui.itemsPressFromWindow(sendTo, from);
        int line = getComponentIndex(looked);
        remove(line);
        add(sendTo, line);
        validate();
        repaint();

        // A submenu opens as the pointer comes, and one resting on the line has come already
        javax.swing.MenuSelectionManager menus = javax.swing.MenuSelectionManager.defaultManager();
        if (java.util.Arrays.asList(menus.getSelectedPath()).contains(looked))
        {
            menus.setSelectedPath(new javax.swing.MenuElement[] {this, sendTo, sendTo.getPopupMenu()});
        }
    }

    private void listDestinations(JPopupMenu into, Locomotive locomotive, PathOptions options)
    {
        // Counted rather than measured off the menu, which also holds other items.
        int shown = 0;

        for (List<Edge> path : options.shown)
        {
            into.add(destinationItem(ui, options.railway, path, locomotive));

            // The way through whenever there were more destinations than fitted (FR-058), decided here alone
            if (++shown >= Math.min(MAX_PATHS, options.shown.size())
                && theListWasCutShort(options.shown.size() + options.other.size(), shown, options.other.size()))
            {
                into.add(UiStyle.item("...", () -> ui.jumpToAutonomyLocTab()));
                break;
            }
        }

        // More Destinations (FR-058): everything valid but not automatic, such as a reversing point or a square marked
        // as no automatic destination.  Uncapped: Swing gives an over-tall JMenu no scroller.
        if (!options.other.isEmpty())
        {
            javax.swing.JMenu more = new javax.swing.JMenu(I18n.t("autolayout.ui.menuMoreDestinations"));

            for (List<Edge> path : options.other) more.add(destinationItem(ui, options.railway, path, locomotive));

            into.add(more);
        }
    }

    /** The Is Active tick (FR-117), as the train's Auto tab card has it. */
    private void addActive(final Locomotive train)
    {
        final javax.swing.JCheckBoxMenuItem active = new javax.swing.JCheckBoxMenuItem(
            I18n.f("autolayout.ui.menuLocomotiveActive", train.getName()), !train.isAutonomyPaused());

        active.setToolTipText(I18n.t("autolayout.ui.hintLocomotiveActive"));
        active.addActionListener(event -> ui.pressIsActive(session, train, active.isSelected()));

        add(active);
    }

    /**
     * The standing train's own settings (FR-048), on every menu over a train (Adam: "there should always be an edit
     * loc"); during a run the window opens locked.
     */
    private JMenuItem editLocomotiveItem(final Locomotive standing)
    {
        return UiStyle.item(I18n.f("autolayout.ui.menuEditLocomotive", standing.getName()),
            () -> ui.openLocomotiveAutonomySettings(standing));
    }

    /**
     * Autonomy Setup >, at the foot of every square's menu: what the editor's menu offers on this square, borrowed
     * from the panel that builds it so the two never drift, then Bulk Tools and the full editor.  Not while a run holds
     * the setup.
     */
    private void addSetupMenu()
    {
        if (here == null || ui.aRunHoldsTheSetup()) return;

        JPopupMenu built = ui.buildAutonomyTileMenu(here);

        if (built == null || built.getComponentCount() == 0) return;

        javax.swing.JMenu setup = new javax.swing.JMenu(I18n.t("autosetup.ui.menuAutonomySetup"));

        // getComponents hands back a copy, so moving each out from under the popup does not walk the array being read.
        for (java.awt.Component part : built.getComponents())
        {
            // The editor's heading and Station Settings are on this menu already (OB-451)
            if (setup.getMenuComponentCount() == 0 && (part instanceof javax.swing.JSeparator || !part.isEnabled())
                || part instanceof JMenuItem
                && I18n.t("autosetup.ui.menuStationSettings").equals(((JMenuItem) part).getText())) continue;

            setup.add(part);
        }

        setup.addSeparator();
        setup.add(openFullEditorItem());

        tidy(setup.getPopupMenu());

        add(setup);
    }

    /**
     * FR-026: the way out to the full editor, live exactly when pressing it would work and giving the window's own
     * refusal reason when it is not.
     */
    private JMenuItem openFullEditorItem()
    {
        String refusal = ui.whyAutonomyEditorCannotOpen();

        // On the square that was clicked, so the editor comes up on the right page with that tile found and flashing.
        JMenuItem openEditor = UiStyle.item(I18n.t("autosetup.ui.menuOpenFullEditor"), () -> ui.openAutonomyEditor(here));

        if (refusal != null)
        {
            openEditor.setEnabled(false);
            openEditor.setToolTipText(I18n.t(refusal));
        }

        return openEditor;
    }

    /**
     * Drops the paths that end where the train already is.  A square is several Points, so a train at BottomMainB must
     * not be offered BottomMainB, the copy facing the other way.  Filtered here rather than in the layout, which cannot
     * tell: only the setup knows that two Points built from one square are one place.
     */
    private static List<List<Edge>> withoutGoingNowhere(Main ui, List<List<Edge>> paths)
    {
        org.traincontrol.automationui.AutonomySession session = ui.autonomySession();

        return session == null ? paths : session.getStationIndex().distinctDestinations(paths);
    }

    /**
     * What to call a Point when a person is reading it: the station name, not the built graph's per-copy name.  Falls
     * back to the Point's own name when the setup cannot be asked.
     */
    private String stationName(Point point)
    {
        return stationName(session, point);
    }

    private static String stationName(org.traincontrol.automationui.AutonomySession session, Point point)
    {
        return session == null ? (point == null ? "" : point.getName())
            : session.getStationIndex().describe(point);
    }

    /**
     * One "-> somewhere" item, dispatching this locomotive along this path; shared by the top-level list and `More
     * Destinations` (FR-058), so the checks and the dispatch cannot fall out of step.
     */
    private JMenuItem destinationItem(Main ui, org.traincontrol.automation.Layout railway, List<Edge> path,
        Locomotive locomotive)
    {
        // Through the one door both hand doors send through (whether a train may be sent at all, and the dispatch); its
        // messages belong to the main window.
        return UiStyle.item("-> " + stationName(path.get(path.size() - 1).getEnd()),
            () -> ui.sendATrainByHand(railway, path, locomotive));
    }
}
