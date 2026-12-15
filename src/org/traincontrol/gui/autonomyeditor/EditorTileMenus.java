package org.traincontrol.gui.autonomyeditor;

import java.util.Map;
import java.util.ArrayList;
import java.util.List;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.TileGraph.Direction;
import org.traincontrol.automationui.TileGraph.RouteId;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.ControlHints;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.autonomy.ArrivalSidePrompt;
import javax.swing.ButtonGroup;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;

/**
 * The autonomy editor's right-click menus for a square: the tile menu, the text-square menu, and the items about a
 * standing train the track diagram's own menu carries too (FR-136).
 *
 * The panel keeps every field and every method something outside these menus calls; this reads and writes them through
 * `editor`.
 */
final class EditorTileMenus
{
    private final AutonomyEditorPanel editor;

    /** A square's facing question: the train it is about, what is offered, what is ticked. */
    static final class FacingFacts
    {
        final String standing;
        final List<TilePorts.Side> facings;
        final TilePorts.Side recorded;

        FacingFacts(String standing, List<TilePorts.Side> facings,
            TilePorts.Side recorded)
        {
            this.standing = standing;
            this.facings = facings;
            this.recorded = recorded;
        }

        /**
         * Nothing ticked where no facing is known; a square holding one facing knows it, the only copy being where the
         * train stands.
         */
        boolean isTicked(TilePorts.Side facing)
        {
            return facing == current();
        }

        /** The facing the train has: the recorded one, else the only one offered, else null. */
        TilePorts.Side current()
        {
            return recorded != null ? recorded : facings.size() == 1 ? facings.get(0) : null;
        }
    }

    /** A square's arrived-from question: the sides offered, the side recorded, one recorded the track has not. */
    static final class ArrivedFacts
    {
        final List<String> sides;
        final String recorded;
        final String recordedButGone;

        ArrivedFacts(List<String> sides, String recorded, String recordedButGone)
        {
            this.sides = sides;
            this.recorded = recorded;
            this.recordedButGone = recordedButGone;
        }
    }

    /** A square's tail question: the roads offered, and the one recorded. */
    static final class TailFacts
    {
        final List<TailCrossedPrompt.Choice> choices;
        final TailCrossedPrompt.Choice ticked;

        TailFacts(List<TailCrossedPrompt.Choice> choices, TailCrossedPrompt.Choice ticked)
        {
            this.choices = choices;
            this.ticked = ticked;
        }
    }

    EditorTileMenus(AutonomyEditorPanel editor)
    {
        this.editor = editor;
    }

    /**
     * The same menu, built and handed back rather than shown, so the main window's own right-click menu carries the
     * same one and the two places cannot drift.
     *
     * @param tile which square
     * @param component what is drawn there, or null to read it off the page
     * @return the menu, or null where this square has nothing to offer
     */
    JPopupMenu buildTileMenu(TileKey tile, LayoutDiagramComponent component)
    {
        if (tile == null || editor.session == null || editor.session.getGraph() == null) return null;

        if (component == null) component = editor.componentAt(tile);

        // Right-clicking abandons whatever gesture was in progress: a half-finished path test left armed would swallow
        // the next ordinary click after the menu closes.
        editor.cancelPendingGesture();

        // A text square carries no track, but a station can be WRITTEN on it, and that must not need another editor.
        LayoutDiagramComponent onPage = editor.componentAt(tile);

        // The page has to be one the session knows, or "no component here" would mean "I could not find the page"
        // and every square on it would offer to become a station label.
        if (editor.pageOf(tile) != null && (onPage == null || onPage.isText())) return buildTextMenu(tile, onPage);

        // Nothing on an ignored square is the user's to set, so it says so rather than offering a menu of no-ops.  EXCEPT BULK
        // TOOLS, which are not about this square: on a page excluded from autonomy every square is ignored, and Clear All
        // Home Locomotives would be unreachable though its subject is not that page.
        if (editor.session.ignores(tile))
        {
            editor.say(editor.hint, I18n.t("autosetup.ui.infoTileIgnored"));

            JPopupMenu only = new JPopupMenu();

            // AND TAKING A CAPTION OFF, which the setup check names wherever it sits - on a page left out of
            // autonomy too (OB-341).
            if (!editor.menuOnly && editor.session.captions().getCaptionTarget(tile) != null)
            {
                editor.menuTarget = tile;

                addCaptionItems(only, tile, onPage, "", editor.session.captions().getCaptionTarget(tile), true);
                only.addSeparator();
            }

            only.add(editor.bulk.bulkTools());

            return only;
        }

        // Right-clicking anywhere in a run opens the run's own menu: the grayed tiles hand the question to the tile that
        // answers it.  A new local rather than the parameter, which the lambdas below capture and so must stay
        // effectively final.
        final TileKey target = editor.annotations.leaderOf(tile);

        // Remembered so every item on this menu can flash what it changed without being told twice.
        editor.menuTarget = target;

        // AND ITS PAIR, when this square is joined to another one on this page (FR-056): Go to the partner is right when the
        // partner is on another page and wrong on this one, where jumping moves the view away from the square asked about.
        editor.highlightPartnerOf(target);

        editor.rememberIfStation(target);

        JPopupMenu menu = new JPopupMenu();

        editor.title(menu, editor.menuHeading(target, component));

        if (isPoint(target))
        {
            final boolean isStation = editor.session.getStore().isStation(target);
            final String standing = editor.locomotiveAt(target);

            // The square's window, right under its name whether or not a train stands here (OB-437), every setting of
            // the square being in it (FR-111), which a key opens too.
            JMenuItem settings = settingsItem(target);

            if (!editor.menuOnly) ControlHints.showShortcut(settings, LayoutEditor.SETTINGS_KEY);

            menu.add(settings);

            menu.addSeparator();

            // PUTTING a train down is only at a station; TAKING one off is not, as a square can stop being one under it.
            // The train's own items, then the hand doors, each group behind a divider (FR-182), as on the track diagram.
            if (!editor.menuOnly)
            {
                // Whether it runs (FR-117): read off the train and written to it and the setup together; only at rest.
                if (standing != null && (editor.parentWindow() == null || !editor.parentWindow().aRunHoldsTheSetup()))
                {
                    menu.add(editor.toggle(I18n.f("autolayout.ui.menuLocomotiveActive", standing),
                        "autolayout.ui.hintLocomotiveActive",
                        !editor.bulk.isPaused(standing, editor.session.fold().getPausedLocomotives()),
                        on -> editor.setActive(standing, on)));
                }

                // Which way round the train is standing, and where its tail lies (OB-039).
                if (isStation) addFacingItems(menu, target);

                menu.addSeparator();

                JMenuItem train = trainItem(target);

                // Change Train at... first, Place a Locomotive Here... last; an empty group's divider goes in tidy()
                boolean placesOne = trainStanding(target) == null;

                if (train != null && !placesOne) menu.add(train);

                JMenuItem placeSelected = placeSelectedItem(target, trainStanding(target));

                if (placeSelected != null) menu.add(placeSelected);

                if (standing != null) menu.add(removeItem(target, standing));

                // Beside Place <selected> Here, it says it is for any other, as on the track diagram
                if (train != null && placesOne && placeSelected != null)
                {
                    train.setText(I18n.t("autosetup.ui.menuPlaceAnotherHere"));
                }

                if (train != null && placesOne) menu.add(train);

                menu.addSeparator();
            }
        }

        // Everything about where trains may run, under one heading: each item is a different sentence about the same
        // subject.
        JMenu connections = new JMenu(I18n.t("autosetup.ui.menuConnections"));

        // Headed, because there are four kinds of thing in here once a square has several arms
        editor.title(connections, I18n.t("autosetup.ui.menuDepartHeading"));

        Map<RouteId, TilePorts.Route> routes = editor.session.directions().getRoutes(target);

        // A link has no direction of its own, by decision: the track either side governs which way trains may run.  Its
        // one route is a stub (the same side twice), so offering the four answers would be a setting that silently does
        // nothing.  Pinned by testALinkIsNotOfferedADirection (see TileGraph.PORTAL_ROUTE); one-way cross-page running
        // needs the jump itself to carry a direction (backlog).
        if (editor.session.directions().canCarryDirection(target))
        {
            boolean many = routes.size() > 1;

            // Every arm, tickable, all visible together.  A click steps through four common answers and cannot reach the
            // rest; these are the arrows themselves, one box each, so any combination is one look and one tick - and on a
            // switch they are the whole of its settings (OB-351).
            if (many)
            {
                final List<TilePorts.Side> arms = EditorClicks.armsOf(routes);

                int mask = editor.clicks.armMask(target, routes, arms);

                editor.title(connections, I18n.t("autosetup.ui.menuArmsHeading"));

                for (int i = 0; i < arms.size(); i++)
                {
                    final TilePorts.Side arm = arms.get(i);

                    connections.add(editor.toggle(I18n.f("autosetup.ui.menuArm", AutonomyEditorPanel.compass(arm)),
                        "autosetup.ui.hintArms", (mask & (1 << i)) != 0,
                        on -> editor.clicks.setArm(target, arm, on)));
                }

                connections.addSeparator();
            }

            // NO ROAD OF ITS OWN WHERE ROADS SHARE AN ARM (OB-351; Adam: *"into spur should simply require S to be green, and out of
            // spur should require W to be green.  Align it so that the arrows tell the full story."*): on a switch a road's own
            // submenu could shut its spur's way out at the toe while the main line's arrow stayed green, a closure the diagram does
            // not show.  A crossing's or double curve's roads end at arms of their own, so each road's submenu stays.
            boolean byArmsOnly = many && editor.session.getGraph().sharesAnArm(target);

            for (Map.Entry<RouteId, TilePorts.Route> entry : routes.entrySet())
            {
                TilePorts.Route route = entry.getValue();

                if (byArmsOnly) break;

                // A switch's branches each get their own submenu; a plain target puts its four answers straight on the menu.
                if (many)
                {
                    // no font set: submenus inherit the look and feel's, as the editor's own do
                    JMenu branch = new JMenu(
                        I18n.f("autosetup.ui.menuBranch",
                            AutonomyEditorPanel.compass(route.getA()), AutonomyEditorPanel.compass(route.getB())));

                    for (JMenuItem option : editor.annotations.directionItems(target, entry.getKey(), route))
                    {
                        branch.add(option);
                    }

                    connections.add(branch);
                }
                else
                {
                    for (JMenuItem option : editor.annotations.directionItems(target, entry.getKey(), route))
                    {
                        connections.add(option);
                    }
                }
            }

            if (many)
            {
                JMenu all = new JMenu(I18n.t("autosetup.ui.menuAllBranches"));

                all.add(editor.item(I18n.t("autosetup.ui.menuRouteBoth"),
                    () -> editor.setAllBranches(target, Direction.BOTH)));
                all.add(editor.item(I18n.t("autosetup.ui.menuRouteNone"),
                    () -> editor.setAllBranches(target, Direction.NONE)));

                connections.add(all);
            }
        }

        // No "Make a One-Way Run from Here" item (OB-006): everything else on this menu names ONE square and acts on it,
        // while a one-way run waits for a second click, which is a mode, and a mode advertised from a menu that closes the
        // moment you pick it shows the user nothing.  It is a button beside Test and Why.

        // Only when there is something under the heading: everything here sits inside canCarryDirection(target), false for
        // a portal, so a link or tunnel would get a grayed heading alone (OB-032).  A sensor's is in its window.
        if (!isPoint(target) && editor.hasItemsBesidesTitle(connections)) menu.add(connections);

        // A link's own settings, on the menu ITSELF rather than inside the departures submenu.  A link is a jump to
        // another page, not track with directions, and the three things anybody does to one (use it or not, pair it,
        // unpair it) are the whole reason to right-click it.
        if (component != null && (component.isLink()
            || component.getType() == LayoutDiagramComponent.componentType.TUNNEL))
        {
            menu.addSeparator();

            // No heading of its own (OB-054): the menu is already titled with what the square IS, "Page Link".  Autonomy can be told
            // to leave a link alone entirely: a diagram can carry one that belongs to the drawing rather than the railway, and
            // refusing to build until it is paired would insist on something the user decided against.
            menu.add(editor.toggle(I18n.t("autosetup.ui.menuUseLink"),
                "autosetup.ui.hintUseLink",
                !editor.session.getStore().isPortalDisabled(target),
                on ->
                {
                    editor.session.directions().setPortalDisabled(target, !on);

                    // A shut link is a missing edge in the running graph, so the railway has to be told.  This
                    // writer is not inside a door, which is why it pushes no undo point.
                    editor.setupChanged();
                }));

            menu.add(editor.item(I18n.t("autosetup.ui.menuPairLink"), () -> editor.pairFromList(target)));

            final TileKey partner = editor.session.getStore().getPortalPartner(target);

            if (partner != null)
            {
                // The other end: a pairing is the one thing on this menu ABOUT somewhere else, usually on another page,
                // which the drawing cannot show.
                menu.add(editor.item(I18n.f("autosetup.ui.menuGoToLinkPartner", editor.linkLabel(partner)),
                    () -> editor.goToLink(partner)));

                // The railway has to be told, because this item REMOVES an edge: `session.unpairPortal` rebuilds only the
                // editor's own graph, so on the track-diagram door, which saves at once, the unpair would reach disk while
                // autonomy went on routing through it.
                menu.add(editor.item(I18n.t("autosetup.ui.menuUnpairLink"),
                    () ->
                    {
                        editor.session.unpairPortal(target);

                        editor.setupChanged();
                    }));
            }

            // And a rule under the group: above it is about the link as a link, below it about the SQUARE, the same items
            // any other square gets.
            menu.addSeparator();
        }

        // Naming a link, on the menu itself rather than inside Connections: a link is FOUND by its name (an unnamed one shows in
        // the pairing list as a coordinate pair nobody recognizes), so it is the first thing done to a new link; what it is
        // CALLED is not a connection.
        if (component != null && (component.isLink()
            || component.getType() == LayoutDiagramComponent.componentType.TUNNEL))
        {
            menu.add(editor.item(I18n.t("autosetup.ui.menuSetName"), () -> editor.prompts.promptLinkName(target)));
        }

        // On the square's own menu (OB-013): a length belongs to any square, not only a station.  Offered where
        // `offersALength` says and bound to the square it names (FR-066): Control+E and this item ask the same
        // question, so there is one.
        if (editor.offersALength(tile))
        {
            JMenuItem lengthItem = editor.item(I18n.t("autosetup.ui.menuSetLength"),
                () -> editor.applyLength(editor.squareTheLengthWouldGoOn(tile)));

            // OB-214: the item shows Control+E, where Control+E does it
            if (!editor.menuOnly) ControlHints.showShortcut(lengthItem, LayoutEditor.LENGTH_KEY);

            menu.add(lengthItem);
        }

        // A station name can go on almost any square, not only a text square: the label is drawn beside the tile.
        // Allowed on curves and dead ends (OB-042, OB-044); refused only on clickable elements (switches, signals),
        // where a caption would put text over a control.  The CLICKED square, not the run leader: a name belongs where
        // it was put.  Editor only: they write text onto the DIAGRAM, and the deep menu is reached by right-clicking
        // the diagram itself.
        final LayoutDiagramComponent here = editor.componentAt(tile);

        if (editor.mayCarryACaption(here) && !editor.menuOnly)
        {
            menu.addSeparator();

            String text = here == null || here.getLabel() == null ? "" : here.getLabel();

            addCaptionItems(menu, tile, here, text, editor.session.captions().getCaptionTarget(tile), false);
        }
        else if (!editor.menuOnly && editor.session.captions().getCaptionTarget(tile) != null)
        {
            // A caption sits on this square all the same (a switch or signal built where one was already shown, or a
            // setup edited by hand) and the setup check names it (OB-341), so it has to be possible to take it off here.
            menu.addSeparator();

            addCaptionItems(menu, tile, here, "", editor.session.captions().getCaptionTarget(tile), true);
        }

        // Bulk tools last (MT-257): they are about the WHOLE SETUP rather than this square, so they sit at the bottom
        // behind a divider.  The separator is added unconditionally and `tidy` decides whether it survives, so this cannot
        // leave a stray line above the submenu.
        menu.addSeparator();

        menu.add(editor.bulk.bulkTools());

        AutonomyEditorPanel.tidy(menu);

        return menu;
    }

    /** Station Settings..., for a square's menu on either surface. */
    JMenuItem settingsItem(final TileKey target)
    {
        JMenuItem item = new JMenuItem(I18n.t("autosetup.ui.menuStationSettings"));

        item.addActionListener(e -> editor.openStationSettings(target));

        return item;
    }

    /**
     * Place Bramley, for the locomotive selected on the main window; null where none is selected, it already stands
     * here (on the railway, as the Train at item reads it), the square is no station, or a run holds the setup (MT-914).
     */
    private JMenuItem placeSelectedItem(final TileKey target, String standing)
    {
        AutonomyEditorPanel.Main main = editor.parentWindow();

        org.traincontrol.base.Locomotive selected = main == null ? null : main.getActiveLoc();

        if (selected == null || selected.getName().equals(standing) || !editor.session.getStore().isStation(target)
            || main.aRunHoldsTheSetup())
        {
            return null;
        }

        final String name = selected.getName();

        JMenuItem item = editor.item(I18n.f("layout.ui.menuPlaceLocomotive", name),
            () -> editor.placeLocomotive(target, name));

        ControlHints.showShortcut(item, LayoutEditor.PASTE_KEY);

        return item;
    }

    /** Remove {0}, for the train standing on the square. */
    private JMenuItem removeItem(final TileKey target, String standing)
    {
        JMenuItem item = editor.item(I18n.f("layout.ui.menuRemoveLocomotive", standing),
            () -> editor.removeLocomotive(target));

        ControlHints.showShortcut(item, LayoutEditor.DELETE_KEY);

        return item;
    }

    /**
     * Control+V or Delete over a square (FR-200): a click on the Place {selected} or Remove item its menu offers, so the
     * key acts only where the item would, and not while a pick waits for a click, as a drag; while a run holds the
     * setup it says so on the strip instead.
     */
    void clickByKey(TileKey tile, boolean place)
    {
        final TileKey target = editor.annotations.leaderOf(tile);

        if (editor.menuOnly || editor.session.ignores(tile) || editor.heldByARun() || editor.pickOrReturnInProgress()
            || editor.tailPickFor() != null
            || !isPoint(target)) return;

        String standing = editor.locomotiveAt(target);

        JMenuItem item = place ? placeSelectedItem(target, trainStanding(target))
            : standing == null ? null : removeItem(target, standing);

        if (item == null) return;

        editor.menuTarget = target;

        item.doClick(0);
    }

    private boolean isPoint(TileKey target)
    {
        return editor.session.getReducer() != null && editor.session.getReducer().getPoints().containsKey(target);
    }

    /** Change Train at Bramley..., or Place a Locomotive Here... on an empty station; null on an empty non-station. */
    JMenuItem trainItem(final TileKey target)
    {
        final String standing = trainStanding(target);

        if (standing == null && !editor.session.getStore().isStation(target)) return null;

        JMenuItem item = new JMenuItem(standing == null ? I18n.t("autosetup.ui.menuPlaceHere")
            : I18n.f("autosetup.ui.menuChangeTrainAt", editor.describeTile(target)));

        item.addActionListener(e -> editor.openTrainTab(target));

        return item;
    }

    /** The text-square menu, built and handed back.  See buildTileMenu. */
    private JPopupMenu buildTextMenu(final TileKey tile,
        final LayoutDiagramComponent component)
    {
        editor.menuTarget = tile;

        JPopupMenu menu = new JPopupMenu();

        String label = component == null || component.getLabel() == null ? "" : component.getLabel();

        // What the square is showing: a station's caption, the user's own text, or nothing.  The caption is an autonomy
        // object drawn here, not text on the diagram, so it is asked for rather than read off the label.
        TileKey captioned = editor.session.captions().getCaptionTarget(tile);

        editor.title(menu, captioned != null ? editor.describeTile(captioned)
            : label.trim().isEmpty() ? I18n.t("autosetup.ui.titleEmptyText") : label);

        // Offered on a blank square too: writing a station name on a blank square is how a diagram with no text squares gets its
        // first one.  And offered over somebody's own text, asking instead of refusing, naming the text it would replace: a refusal
        // left a state with no way out; a question is a way out, a disabled item is not.
        addCaptionItems(menu, tile, component, label, captioned, false);

        // And bulk tools, as every square of track ends with (MT-474): they are about the whole setup rather than the
        // square under the pointer, so they go at the bottom behind a divider, as `buildTileMenu` places them (MT-257).
        menu.addSeparator();

        menu.add(editor.bulk.bulkTools());

        AutonomyEditorPanel.tidy(menu);

        return menu;
    }

    /**
     * "Show Station Here..." and its clear, added to whichever menu is being built (shared so the two menus cannot
     * drift).
     *
     * @param label whatever text the square already carries
     * @param captioned the station this square is already showing, or null
     * @param stopOnly only the item that stops showing it, for a square that may not be given a caption but has one
     * (OB-341)
     */
    private void addCaptionItems(JPopupMenu menu, final TileKey tile,
        final LayoutDiagramComponent component, String label, TileKey captioned, boolean stopOnly)
    {
        boolean mine = label.trim().isEmpty() || captioned != null;

        // Both items NAME the station when there is one (FR-014): a caption draws the station's OCCUPANT, and an empty station
        // draws as ---, so a square captioning a station with no train says nothing about which station it
        // is.  Here because both menus build their caption items through this method.
        String showing = captioned == null ? null : editor.describeTile(captioned);

        // The name is NOT repeated here (MT-162): the item below already reads "Stop Showing <name>".  A station square
        // is offered no choice (`promptStationLabel` captions it with itself); the item is grayed only when it would
        // change nothing, because the square already shows itself.
        boolean showsItself = editor.session.getStore().isStation(tile) && tile.equals(captioned);

        boolean aStationSquare = editor.session.getStore().isStation(tile);

        // Not on a square that may not carry one: it can only be taken off there (OB-341)
        if (!stopOnly)
        {
            JMenuItem name = editor.item(
                showsItself ? I18n.t("autosetup.ui.menuStationShowsItself")
                    : showing == null || aStationSquare ? I18n.t("autosetup.ui.menuShowStationHere")
                    : I18n.t("autosetup.ui.menuShowStationHereNamed"),
                () -> editor.promptStationLabel(tile, component));

            // Grayed, with the reason, on a square the running diagram does not draw
            boolean inTheDrawnArea = editor.session.captions().isInTheDrawnArea(tile);

            name.setEnabled(!showsItself && inTheDrawnArea);

            // Its key (FR-086) in the editor only: the main window builds this menu with `setMenuOnly`, where Control+N
            // is the notes key.
            if (!editor.menuOnly) ControlHints.showShortcut(name, LayoutEditor.STATION_KEY);

            // The only place on this menu that says a caption is a live readout of another square, not a name plate
            name.setToolTipText(!inTheDrawnArea && !showsItself ? TooltipText.wrapped(I18n.t("autosetup.ui.captionOutsideTheDrawnArea"))
                : TooltipText.wrapped(
                showsItself ? I18n.t("autosetup.ui.tooltipStationShowsItself")
                    : !mine ? I18n.t("autosetup.ui.tooltipTextInTheWay")
                    : I18n.t("autosetup.ui.tooltipShowStationHere")));

            menu.add(name);
        }

        if (captioned != null)
        {
            // Naming what is about to be cleared matters here: this item is destructive, and "Clear This Square" on a
            // square reading [---] asks the user to confirm removing something they cannot identify.
            menu.add(editor.item(I18n.f("autosetup.ui.menuClearStationHereNamed", showing),
                () -> editor.applyCaption(tile, null)));
        }
    }

    /** What the arrived-from question offers here, or null when no train stands here on the running railway. */
    ArrivedFacts arrivedFacts(final TileKey target)
    {
        if (target == null || editor.locomotiveAt(target) == null) return null;

        Layout running = editor.runningLayout == null ? null : editor.runningLayout.get();

        if (running == null) return null;

        Point point = editor.pointOnTheLayout(running, target);

        if (point == null) return null;

        // A train has to be standing there on the RUNNING railway: the offer above asks the SETUP, and
        // `pointOnTheLayout` falls back to any copy, so a square the setup assigns a train while the running layout has
        // not placed one would write a side onto an unoccupied Point, which `Point.toJSON` declines to save.  While the
        // running layout is held the item is absent rather than grayed; otherwise `setupChanged`'s rebuild catches the
        // placement up.
        if (point.getCurrentLocomotive() == null) return null;

        // THE BUILD'S SIDES, which the model reads as well (OB-182): the entry side travels in the configuration, and
        // `StandingTrains.entrySideOf` is what both the arrival write and the tail walk consult, so offering it here stores a
        // value they can match.
        List<String> sides = new ArrayList<>(
            // UNBARRED (OB-204): this records where a train CAME FROM, which a side nothing may arrive by is not.
            ArrivalSidePrompt.sidesOf(editor.session.stations().unbarredArrivalSides(target)));

        final String recorded = editor.session.getArrivedFrom(target);

        // A recorded side the track does not have is shown, not offered: the radios are ticked by
        // `side.equals(recorded)`, so one not in the list would tick NOTHING and read as "no tail recorded" for a
        // square that has one.  Unlike the facing menu (OB-177) it is not added to the list, as such a side can never
        // match the geometry: it appears once, ticked, DISABLED.  "Not offered here" rather than "not on the track": a
        // split square has several copies' sides.
        final String recordedButGone = recorded != null && !sides.contains(recorded) ? recorded : null;

        if (sides.isEmpty() && recordedButGone == null) return null;

        return new ArrivedFacts(sides, recorded, recordedButGone);
    }

    /**
     * Where the tail of the train standing here lies, the "arrived from" side, as a list of sides; the station menu
     * offers it where one click cannot (`changeArrivedFromItem`).
     * @return the menu, or null when no train is standing here
     */
    JMenu buildArrivedFromMenu(final TileKey target)
    {
        ArrivedFacts facts = arrivedFacts(target);

        if (facts == null) return null;

        final List<String> sides = facts.sides;
        final String recorded = facts.recorded;
        final String recordedButGone = facts.recordedButGone;

        JMenu menu = new JMenu(changeArrivedFromLabel(recorded));

        menu.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintArrivedFrom")));

        ButtonGroup group = new ButtonGroup();

        for (final String side : sides)
        {
            menu.add(editor.radio(group, ArrivalSidePrompt.labelFor(side),
                "autosetup.ui.hintArrivedFrom",
                side.equals(recorded),
                () -> setArrivedFrom(target, side)));
        }

        if (recordedButGone != null)
        {
            JRadioButtonMenuItem gone = new JRadioButtonMenuItem(
                I18n.f("autosetup.ui.arrivedFromNotOnTrack",
                    ArrivalSidePrompt.labelFor(recordedButGone)), true);

            // Not in the group, and not enabled: it is a statement about the square, not a choice.
            gone.setEnabled(false);

            gone.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintArrivedFromNotOnTrack")));

            menu.add(gone);
        }

        // NO WAY TO CLEAR THE SIDE, by Adam's ruling: **"clearing should not be possible, only setting."**  Every side the
        // geometry offers is above, so correcting a wrong answer means picking the right one, and clearing only switched the tail
        // blocking off.  The automatic clear stays in Point.setLocomotive: a new occupant did not arrive the way the old one did.
        return menu;
    }

    /** Records the side the train standing here came in by. */
    void setArrivedFrom(TileKey target, String side)
    {
        final String recorded = editor.session.getArrivedFrom(target);

        editor.session.setArrivedFrom(target, side);

        // A road back describes one side: a changed side forgets it, here and on the railway below.
        if (!side.equals(recorded)) editor.session.trains().setArrivedAlong(target, null);

        // SAVED AND SHOWN, like every other door that writes a point property.
        editor.setupChanged();

        // The running layout too: what blocks track is the Point, so a diagram changed over an old railway value is a defect.
        Layout now = editor.runningLayout == null ? null : editor.runningLayout.get();

        if (now != null)
        {
            Point on = editor.pointOnTheLayout(now, target);

            if (on != null) on.setArrivedFrom(side);

            if (on != null && !side.equals(recorded)) on.setArrivedAlong(null);
        }
    }

    /**
     * The train the railway has standing here, and only then the setup's: after a run the setup names the pre-run occupant
     * (behaviour/editing-while-running.md 6a), so a click would turn neither.  `setFacingAndMove` turns the one named.
     */
    String trainStanding(final TileKey target)
    {
        if (target == null) return null;

        Layout showing = editor.runningLayout == null ? null : editor.runningLayout.get();

        String onTheRailway = editor.session == null ? null : editor.session.trains().trainOnTheRailway(target, showing);

        return onTheRailway != null ? onTheRailway : editor.locomotiveAt(target);
    }

    /** The one door of a facing chosen by hand, from the menu or Station Settings' Train tab. */
    void chooseFacing(final TileKey target, final TilePorts.Side facing)
    {
        editor.session.setFacingAndMove(target, facing);

        editor.setupChanged();
    }

    /** What the facing question offers here, or null unless a locomotive is standing there. */
    FacingFacts facingFacts(final TileKey target)
    {
        final String standing = trainStanding(target);

        if (standing == null) return null;

        // One way out: the train can only leave that way, so it is ticked, as the caption and icon point (OB-510)
        final TilePorts.Side only = editor.session.getStationIndex().onlyWayOutAt(target);
        if (only != null) return new FacingFacts(standing, java.util.Collections.singletonList(only), only);

        Layout showing = editor.runningLayout == null ? null : editor.runningLayout.get();
        final List<TilePorts.Side> facings = new ArrayList<>(editor.session.trains().facingChoices(target));

        // WHAT THE RAILWAY SAYS, and only then what the file says (OB-181): the station label reads which COPY of the square the
        // train stands on, which on a split square IS its direction, while the stored facing is written only when somebody places
        // a train by hand.  The file is the fallback: an empty square has no train whose direction this could be.
        TilePorts.Side facingOnTheRailway = editor.session.trains().facingOnTheRailway(target, showing);

        // NOT ONE THE TRACK DOES NOT RUN (OB-348), which the caption does not show and the icon cannot be drawn along
        final TilePorts.Side recorded =
            facingOnTheRailway != null ? facingOnTheRailway : editor.session.trains().recordedFacingAlongTheTrack(target);

        // And whatever is actually recorded, even when this square cannot hold it (OB-177): the radios are ticked by
        // `facing == recorded`, so one not among the offered would tick NOTHING, reading as "no facing" for a train
        // that has one (`facingsThatCannotBeHeld` reports it).  It gets an entry rather than a silent correction: which
        // is wrong, the record or the track, is not this menu's to decide.  Not where no track leads out (OB-348).
        if (recorded != null && !facings.isEmpty() && !facings.contains(recorded)) facings.add(recorded);

        return new FacingFacts(standing, facings, recorded);
    }

    /**
     * The station menu's items about the train standing here (FR-181): Change Direction, Change Arrived From and, where
     * there is a choice, how far back the tail reaches.  Built once, here, for both surfaces (OB-348).
     * @return whether a locomotive stands here, so anything was added
     */
    boolean addFacingItems(JPopupMenu menu, final TileKey target)
    {
        final FacingFacts facts = facingFacts(target);

        if (facts == null) return false;

        JMenuItem direction = changeDirectionItem(target, facts);

        if (direction != null) menu.add(direction);

        // Where no track leads out, the grayed item's reason is all there is to say (OB-347).
        if (facts.facings.isEmpty()) return true;

        JMenuItem arrived = changeArrivedFromItem(target);

        if (arrived != null) menu.add(arrived);

        JMenu tail = tailCrossedMenu(target, facts.standing);

        if (tail != null) menu.add(tail);

        return true;
    }

    /**
     * One click to the other facing; grayed with its reason where there is none to turn to (OB-347), left off the track
     * diagram's menu where the track allows one facing, and the radios where there is no single other.  A facing has
     * to be one the BUILD can hold.
     */
    private JMenuItem changeDirectionItem(final TileKey target, final FacingFacts facts)
    {
        final List<TilePorts.Side> facings = facts.facings;

        final TilePorts.Side now = facts.current();

        String label = now == null ? I18n.t("autosetup.ui.menuChangeDirectionUnknown")
            : I18n.f("autosetup.ui.menuChangeDirection", AutonomyEditorPanel.menuSide(now.name()));

        if (facings.size() == 1 && editor.menuOnly) return null;

        if (facings.size() <= 1)
        {
            return grayed(label, facings.isEmpty() ? "autosetup.ui.hintFacingNoWayOut" : "autosetup.ui.hintFacingOnlyOne");
        }

        if (now != null && facings.size() == 2)
        {
            final TilePorts.Side other = facings.get(facings.get(0) == now ? 1 : 0);

            // The railway too, not only the setup: `setFacingAndMove` stands the train on the copy facing the new way.
            return editor.radio(null, label, "autosetup.ui.hintFacing", false, () -> chooseFacing(target, other));
        }

        JMenu list = new JMenu(label);

        list.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintFacing")));

        ButtonGroup group = new ButtonGroup();

        for (final TilePorts.Side facing : facings)
        {
            list.add(editor.radio(group, I18n.t("autosetup.ui.facing" + facing.name()), "autosetup.ui.hintFacing",
                facts.isTicked(facing), () -> chooseFacing(target, facing)));
        }

        return list;
    }

    /**
     * One click to the other side where the square has two and one is recorded; otherwise the list of sides, which also
     * states a recorded side the track has not.  A side is set, never cleared.
     * @return the item, or null when no train stands here on the railway, or on the track diagram's menu where the track
     * has one side
     */
    private JMenuItem changeArrivedFromItem(final TileKey target)
    {
        ArrivedFacts facts = arrivedFacts(target);

        if (facts == null) return null;

        final String recorded = facts.recorded;

        if (recorded != null && facts.sides.contains(recorded))
        {
            String label = changeArrivedFromLabel(recorded);

            if (facts.sides.size() == 1) return editor.menuOnly ? null : grayed(label, "autosetup.ui.hintArrivedFromOnlyOne");

            if (facts.sides.size() == 2)
            {
                final String other = facts.sides.get(recorded.equals(facts.sides.get(0)) ? 1 : 0);

                return editor.radio(null, label, "autosetup.ui.hintArrivedFrom", false, () -> setArrivedFrom(target, other));
            }
        }

        return buildArrivedFromMenu(target);
    }

    /** "Change Arrived From (currently East)", or without the side where none is recorded. */
    private static String changeArrivedFromLabel(String recorded)
    {
        return recorded == null ? I18n.t("autosetup.ui.menuChangeArrivedFromUnknown")
            : I18n.f("autosetup.ui.menuChangeArrivedFrom", AutonomyEditorPanel.menuSide(recorded));
    }

    /** A grayed item whose tooltip says why, which FR-168's setting leaves on. */
    private static JMenuItem grayed(String label, String reasonKey)
    {
        JMenuItem item = new JMenuItem(label);

        item.setEnabled(false);
        item.setToolTipText(TooltipText.wrapped(I18n.t(reasonKey)));

        return item;
    }

    /** The tail question here, or null where it does not matter (`TailCrossedPrompt.wouldAsk`). */
    TailFacts tailFacts(final TileKey target)
    {
        return tailFacts(target, new String[1]);
    }

    /** The same, putting why there is no question, in words, in `why[0]` where there is none (OB-429). */
    TailFacts tailFacts(final TileKey target, final String[] why)
    {
        Layout running = editor.runningLayout == null ? null : editor.runningLayout.get();

        Point point = running == null ? null : editor.pointOnTheLayout(running, target);

        if (point == null || point.getCurrentLocomotive() == null)
        {
            why[0] = I18n.t("autosetup.ui.flyTailNoRailway");

            return null;
        }

        String side = point.getArrivedFrom() != null ? point.getArrivedFrom() : editor.session.getArrivedFrom(target);

        Integer length = point.getCurrentLocomotive().getTrainLength();

        if (side == null) why[0] = I18n.t("autosetup.ui.flyTailNoSide");
        else if (length == null || length <= 0)
        {
            why[0] = I18n.f("autosetup.ui.flyTailNoLength", point.getCurrentLocomotive().getName());
        }
        else if (!TailCrossedPrompt.wouldAsk(running, point, side, length))
        {
            why[0] = I18n.t("autosetup.ui.flyTailOneRoad");
        }

        if (why[0] != null) return null;

        List<TailCrossedPrompt.Choice> choices =
            TailCrossedPrompt.choicesFor(running, point, side, length, editor.session.stations()::baseNameOf);

        return new TailFacts(choices, TailCrossedPrompt.recordedChoice(choices, point.getArrivedAlong()));
    }

    /**
     * "{loc}'s Tail Reaches Back To...", the farthest sensor the tail crossed, only where `TailCrossedPrompt.wouldAsk`
     * finds two roads back (MT-477).
     * @return the submenu, or null where there is no choice
     */
    private JMenu tailCrossedMenu(final TileKey target, String standing)
    {
        TailFacts facts = tailFacts(target);

        if (facts == null) return null;

        TailCrossedPrompt.Choice ticked = facts.ticked;

        JMenu menu = new JMenu(I18n.f("autosetup.ui.menuTailCrossedGroup", standing));

        menu.setToolTipText(TooltipText.wrapped(I18n.t("autosetup.ui.hintTailCrossed")));

        ButtonGroup group = new ButtonGroup();

        for (final TailCrossedPrompt.Choice choice : facts.choices)
        {
            menu.add(editor.radio(group, choice.getLabel(), "autosetup.ui.hintTailCrossed", choice == ticked,
                () -> editor.recordTailRoad(target, choice.getRoad())));
        }

        menu.add(editor.radio(group, I18n.t("autosetup.ui.tailCrossedNotKnown"), "autosetup.ui.hintTailCrossed",
            ticked == null, () -> editor.recordTailRoad(target, null)));

        // From the track diagram the editor opens on the station for the click (`handedToTheEditor`)
        if (editor.menuOnly || editor.page != null)
        {
            menu.add(editor.item(I18n.t("autosetup.ui.menuPickTailCrossed"), () -> editor.armTailPick(target)));
        }

        return menu;
    }
}
