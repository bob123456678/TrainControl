package org.traincontrol.gui.autonomyeditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import org.traincontrol.automationui.SetupLengths;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.util.I18n;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.StationIndex;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;

/** The autonomy editor's setup-wide actions: the Bulk Tools menu, its train-wide doors and its clear-all doors. */
final class EditorBulkTools
{
    private final AutonomyEditorPanel panel;

    EditorBulkTools(AutonomyEditorPanel panel)
    {
        this.panel = panel;
    }

    /** The setup-wide actions (MT-257), for the tile menu and an ignored square's menu; each grays on its own count. */
    JMenu bulkTools()
    {
        SetupLengths lengths = panel.session == null ? null : panel.session.lengths();
        JMenu bulk = new JMenu(I18n.t("autosetup.ui.menuBulkTools"));

        JMenuItem oneWayRun = null;
        JMenuItem nameEverythingItem = null;
        JMenuItem massAssign = null;
        JMenuItem massAssignMaximum = null;
        JMenuItem massAssignTrains = null;

        // One-Way Run and Name Everything in the autonomy editor only (OB-217): the track diagram's menus have no page.
        if (panel.page != null)
        {
            if (panel.oneWayButton != null)
            {
                oneWayRun = panel.item(I18n.t("autosetup.ui.toolOneWay"), () ->
                {
                    // Through the button's own action, which holds the arming rules.
                    if (!panel.oneWayButton.isSelected()) panel.oneWayButton.doClick();
                });

                oneWayRun.setToolTipText(panel.oneWayButton.getToolTipText());

                // Grayed on a page left out (OB-235, MT-528).
                if (panel.session != null && panel.session.getStore().getExcludedPages().contains(panel.page))
                {
                    oneWayRun.setEnabled(false);
                    oneWayRun.setToolTipText(
                        TooltipText.wrapped(I18n.t("autosetup.ui.infoPageLeftOutNothingToMeasure")));
                }
            }

            if (panel.nameAll != null)
            {
                nameEverythingItem = panel.item(I18n.t("autosetup.ui.btnNameEverything"), () -> panel.nameEverything());

                nameEverythingItem.setEnabled(panel.nameAll.isEnabled());
                nameEverythingItem.setToolTipText(panel.nameAll.getToolTipText());
            }

            // Mass Assign Lengths, grayed on the walk's own count
            int piecesToMeasure = lengths == null ? 0 : lengths.stretchesNeedingALengthOn(panel.page).size();
            int switchesToMeasure = lengths == null ? 0 : lengths.switchesNeedingALengthOn(panel.page).size();

            // And the squares two roads share
            int crossingsToMeasure = lengths == null ? 0 : lengths.sharedSquaresNeedingALengthOn(panel.page).size();

            boolean leftOut = panel.session != null && panel.session.getStore().getExcludedPages().contains(panel.page);

            massAssign = panel.item(I18n.t("autosetup.ui.menuMassAssignLengths"), () -> panel.massAssignment.massAssignLengths());

            massAssign.setEnabled(piecesToMeasure + switchesToMeasure + crossingsToMeasure > 0);

            // A page left out says so: its 0 would be vacuously true.
            massAssign.setToolTipText(TooltipText.wrapped(leftOut
                ? I18n.t("autosetup.ui.infoPageLeftOutNothingToMeasure")
                : piecesToMeasure + switchesToMeasure + crossingsToMeasure > 0
                    ? I18n.f("autosetup.ui.tooltipMassAssignLengths", piecesToMeasure, switchesToMeasure,
                        crossingsToMeasure)
                    : I18n.t("autosetup.ui.infoNothingToMeasure")));

            // Mass Assign Station Max Train Lengths, grayed on the walk's own count
            int stationsToLimit = lengths == null ? 0 : lengths.stationsWithoutAMaximumOn(panel.page).size();

            massAssignMaximum =
                panel.item(I18n.t("autosetup.ui.menuMassAssignMaxTrainLengths"),
                    () -> panel.massAssignment.massAssignMaxTrainLengths());

            massAssignMaximum.setEnabled(stationsToLimit > 0);

            massAssignMaximum.setToolTipText(TooltipText.wrapped(leftOut
                ? I18n.t("autosetup.ui.infoPageLeftOutNothingToMeasure")
                : stationsToLimit > 0
                    ? I18n.f("autosetup.ui.tooltipMassAssignMaxTrainLengths", stationsToLimit)
                    : I18n.t("autosetup.ui.infoEveryStationHasAMaximum")));

            // Mass Assign Train Lengths (FR-094), not a page's question
            int trainsToMeasure = panel.trainLengthDoor().trainsWithoutALength().size();

            // Never grayed, the count in its label (MT-533: *"This option should never be greyed out completely (show
            // the number of missing trains in parens)"*).
            massAssignTrains = panel.item(
                I18n.f("autosetup.ui.menuMassAssignTrainLengthsCounted", trainsToMeasure),
                () -> panel.massAssignment.massAssignTrainLengths());

            massAssignTrains.setName("massAssignTrainLengths");

            massAssignTrains.setToolTipText(TooltipText.wrapped(trainsToMeasure > 0
                ? I18n.f("autosetup.ui.tooltipMassAssignTrainLengths", trainsToMeasure)
                : panel.trainLengthDoor().trainLengths().isEmpty() ? I18n.t("autosetup.ui.infoNoTrainToMeasure")
                : I18n.t("autosetup.ui.infoEveryTrainHasALength")));
        }

        // The set the bulk home door writes
        int placed = panel.session == null ? 0 : panel.session.trains().placementsAutonomyWillWrite().size();
        int homed = panel.session == null ? 0 : panel.session.trains().tilesWithAHome().size();

        // The dialog's sentence in short (OB-194, FR-112), from the same builder.
        JMenuItem clearLocs = bulkItem("autolayout.ui.menuClearLocomotives", placed, () -> clearAllPlacements(),
            () -> clearLocomotivesTip(), "autosetup.ui.infoNoLocomotivesToClear");

        JMenuItem clearHomesItem = bulkItem("autolayout.ui.menuClearAllHomeLocomotives", homed, () -> clearAllHomes(),
            () -> I18n.t("autosetup.ui.tipClearAllHomeLocomotives"), "autosetup.ui.infoNoHomesToClear");

        // Clear All Track Lengths (FR-069)
        int measured = lengths == null ? 0 : lengths.tilesWithALength().size();

        JMenuItem clearLengths = bulkItem("autolayout.ui.menuClearAllTrackLengths", measured,
            () -> clearAllTileLengths(), () -> bulkClearCounted("autosetup.ui.tipClearAllTrackLengths", measured),
            "autosetup.ui.infoNoTrackLengthsToClear");

        int limited = lengths == null ? 0 : lengths.tilesWithAMaxTrainLength().size();

        JMenuItem clearMaxima = bulkItem("autolayout.ui.menuClearAllMaxTrainLengths", limited,
            () -> clearAllMaxTrainLengths(), () -> bulkClearCounted("autosetup.ui.tipClearAllMaxTrainLengths", limited),
            "autosetup.ui.infoNoMaxTrainLengthsToClear");

        // Allow Every Path (FR-108)
        int oneWay = panel.session == null ? 0 : panel.session.directions().routesNotOpenBothWays().size();

        JMenuItem allowAll = bulkItem("autolayout.ui.menuAllowEveryPath", oneWay, () -> allowEveryPath(),
            () -> bulkClearCounted("autosetup.ui.tipAllowEveryPath", oneWay), "autosetup.ui.infoNothingOneWay");

        // Home Every Train Where It Stands (FR-075), counted off `trainsWhereTheyStand`, as the door is.
        int standing = lengths == null ? 0 : lengths.trainsWhereTheyStand().size();

        JMenuItem homeHere = bulkItem("autolayout.ui.menuHomeEveryTrainWhereItStands", standing,
            () -> homeEveryPlacedTrain(), () -> I18n.f("autosetup.ui.tipHomeEveryTrainWhereItStands", standing),
            "autosetup.ui.infoNoLocomotivesToHome");

        // Place All at Their Homes (FR-115), counted off `homesToPlace`, as the door is.
        int homes = panel.session == null ? 0 : panel.session.trains().homesToPlace().size();

        JMenuItem placeHome = panel.item(
            I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes), () -> placeEveryTrainAtHome());

        // On the track diagram, refused while anything runs (FR-129)
        String placeRefused = panel.menuOnly && panel.parentWindow() != null
            ? panel.parentWindow().whyTheTrainsCannotBePlacedAtTheirHomes()
            : homes > 0 ? null : I18n.t("autosetup.ui.infoNoHomesToPlace");

        placeHome.setEnabled(placeRefused == null);
        placeHome.setToolTipText(TooltipText.wrapped(placeRefused == null
            ? I18n.f("autosetup.ui.tipPlaceEveryTrainAtHome", homes)
            : placeRefused));

        // Activate and Deactivate Every Train (FR-126), counted off what each walks: every paused train; every going
        // train standing.  Nothing to confirm, as each undoes the other.
        int pausedTrains = pausedTrains().size();
        int goingTrains = goingTrainsStanding().size();

        JMenuItem activateAll = bulkItem("autosetup.ui.menuActivateAllTrains", pausedTrains,
            () -> setEveryTrainActive(true), () -> I18n.f("autosetup.ui.tipActivateAllTrains", pausedTrains),
            "autosetup.ui.infoNoTrainsToActivate");

        JMenuItem deactivateAll = bulkItem("autosetup.ui.menuDeactivateAllTrains", goingTrains,
            () -> setEveryTrainActive(false), () -> I18n.f("autosetup.ui.tipDeactivateAllTrains", goingTrains),
            "autosetup.ui.infoNoTrainsToDeactivate");

        // Grouped by what they are for; a group the page leaves out has no divider of its own.
        addGroups(bulk,
            new JMenuItem[] {oneWayRun, nameEverythingItem, allowAll},
            new JMenuItem[] {massAssign, massAssignMaximum, massAssignTrains, clearLengths, clearMaxima},
            new JMenuItem[] {homeHere, placeHome, clearHomesItem, clearLocs},
            new JMenuItem[] {activateAll, deactivateAll});

        return bulk;
    }

    /** A bulk action's counted item, grayed with `noneKey` for its tip at 0. */
    private JMenuItem bulkItem(String labelKey, int count, Runnable action, Supplier<String> tip, String noneKey)
    {
        JMenuItem made = panel.item(I18n.f(labelKey, count), action);

        made.setEnabled(count > 0);
        made.setToolTipText(TooltipText.wrapped(count > 0 ? tip.get() : I18n.t(noneKey)));

        return made;
    }

    /** Adds each group's items, with a divider between one group and the next that has any. */
    private static void addGroups(JMenu menu, JMenuItem[]... groups)
    {
        boolean first = true;

        for (JMenuItem[] group : groups)
        {
            boolean any = false;

            for (JMenuItem each : group)
            {
                if (each == null) continue;

                if (!any && !first) menu.addSeparator();

                menu.add(each);

                any = true;
            }

            first &= !any;
        }
    }

    /** The trains standing on the layout, by name, once each (FR-126), as `trainsWhereTheyStand` has them. */
    private List<String> trainsStanding()
    {
        Set<String> names = new LinkedHashSet<>();

        if (panel.session != null)
        {
            for (String name : panel.session.lengths().trainsWhereTheyStand().values())
            {
                if (name != null && !name.trim().isEmpty()) names.add(name);
            }
        }

        return new ArrayList<>(names);
    }

    /** The model's train of this name, or null (FR-126). */
    Locomotive modelTrain(String name)
    {
        AutonomyEditorPanel.Main window = panel.parentWindow();
        return window == null || window.getModel() == null ? null : window.getModel().getLocByName(name);
    }

    /** Whether a train is paused (FR-126): the train's own flag where the model has it, else the list. */
    boolean isPaused(String name, Set<String> listed)
    {
        Locomotive train = modelTrain(name);
        return train != null ? train.isAutonomyPaused() : listed.contains(name);
    }

    /** Every paused train, on the layout or not (FR-126): what Activate All Trains sets going. */
    private List<String> pausedTrains()
    {
        Set<String> names = new TreeSet<>();

        AutonomyEditorPanel.Main window = panel.parentWindow();

        if (window != null && window.getModel() != null)
        {
            for (Locomotive train : window.getModel().getLocomotives())
            {
                if (train != null && train.getName() != null && train.isAutonomyPaused()) names.add(train.getName());
            }
        }

        if (panel.session != null)
        {
            for (String name : panel.session.fold().getPausedLocomotives())
            {
                if (modelTrain(name) == null) names.add(name);
            }
        }

        return new ArrayList<>(names);
    }

    /** Every going train standing on the layout (FR-126): what Deactivate All Trains pauses. */
    private List<String> goingTrainsStanding()
    {
        Set<String> listed = panel.session == null ? new HashSet<String>() : panel.session.fold().getPausedLocomotives();

        List<String> going = new ArrayList<>();

        for (String name : trainsStanding())
        {
            if (!isPaused(name, listed)) going.add(name);
        }

        return going;
    }

    /**
     * Activates every paused train or pauses every going one standing (FR-126), says how many, and tells the railway.
     */
    private void setEveryTrainActive(boolean active)
    {
        List<String> covered = active ? pausedTrains() : goingTrainsStanding();

        if (covered.isEmpty())
        {
            panel.say(panel.hint, I18n.t(active ? "autosetup.ui.infoNoTrainsToActivate" : "autosetup.ui.infoNoTrainsToDeactivate"));

            return;
        }

        Set<String> names = new LinkedHashSet<>(covered);

        // Trains already as asked go through the door too, so an outrun list entry does not stand: the rebuild would
        // pause them again (OB-343).
        if (active) names.addAll(panel.session.fold().getPausedLocomotives());
        else names.addAll(trainsStanding());

        AutonomyEditorPanel.Main window = panel.parentWindow();

        List<Locomotive> trains = new ArrayList<>();
        List<String> unknown = new ArrayList<>();

        for (String name : names)
        {
            Locomotive train = modelTrain(name);

            if (train != null) trains.add(train);
            else unknown.add(name);
        }

        try
        {
            if (window != null) window.setLocomotivesActive(panel.session, trains, active);

            if (!unknown.isEmpty()) panel.session.fold().setLocomotivesPaused(unknown, !active);
        }
        catch (IOException cannotSave)
        {
            throw new IllegalStateException(cannotSave.getMessage(), cannotSave);
        }

        panel.say(panel.hint, active ? I18n.f("autosetup.ui.infoTrainsActivated", covered.size())
            : I18n.f("autosetup.ui.infoTrainsDeactivated", covered.size()));

        panel.setupChanged();
    }

    /**
     * Makes every placed train's square its home, after confirming; the confirmation names what it overwrites (FR-075).
     */
    private void homeEveryPlacedTrain()
    {
        // Counted off the set the door walks, excluded pages skipped
        List<TileKey> placed = new ArrayList<>(panel.session.lengths().trainsWhereTheyStand().keySet());

        if (!confirmedBulk(placed.size(), "autosetup.ui.infoNoLocomotivesToHome",
            count -> I18n.f("autolayout.ui.confirmHomeEveryTrainWhereItStands", count),
            "autolayout.ui.menuHomeEveryTrainWhereItStands")) return;

        homesChangedInBulk(panel.session.trains().homeEveryPlacedTrain(), "autosetup.ui.infoTrainsHomed");

        // And the running layout, or Return Home offers the arrangement just replaced (as `clearAllHomes`).
        panel.setupChanged();
    }

    /**
     * Puts every homed train on its home and the rest off, after confirming, in the setup (FR-115); the rebuild hears.
     */
    private void placeEveryTrainAtHome()
    {
        // On the track diagram, as Return Home asks (FR-129): no banner, so said in the log
        final AutonomyEditorPanel.Main window = panel.menuOnly ? panel.parentWindow() : null;

        if (window != null)
        {
            placeEveryTrainAtHome("autolayout.ui.confirmPlaceEveryTrainAtHomeByHand",
                window::whyTheTrainsCannotBePlacedAtTheirHomes, said -> window.getModel().log(said));

            return;
        }

        placeEveryTrainAtHome("autolayout.ui.confirmPlaceEveryTrainAtHome", () -> null, text -> panel.say(panel.hint, text));
    }

    /**
     * The door behind Place All Trains at Their Homes, for this menu and for Return Home with no editor open (FR-129);
     * the caller's question is asked again after the confirmation.
     * @param confirmKey the bundle key of the confirmation text, which takes the homed count and the homeless count
     * @param refusedBecause why the placement is not allowed now, or null; asked after the confirmation
     * @param saying where the outcome is said
     */
    public void placeEveryTrainAtHome(String confirmKey, Supplier<String> refusedBecause,
        Consumer<String> saying)
    {
        Map<TileKey, String> homes = panel.session.trains().homesToPlace();

        if (homes.isEmpty())
        {
            saying.accept(I18n.t("autosetup.ui.infoNoHomesToPlace"));
            return;
        }

        Set<String> homed = new HashSet<>(homes.values());

        int homeless = 0;

        for (String standing : new LinkedHashSet<>(panel.session.lengths().trainsWhereTheyStand().values()))
        {
            if (standing != null && !homed.contains(standing)) homeless++;
        }

        if (JOptionPane.showOptionDialog(panel.owner(),
            I18n.f(confirmKey, homes.size(), homeless),
            I18n.f("autolayout.ui.menuPlaceEveryTrainAtHome", homes.size()),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) != JOptionPane.YES_OPTION)
        {
            return;
        }

        String refused = refusedBecause.get();

        if (refused != null)
        {
            JOptionPane.showMessageDialog(panel.owner(), refused);
            return;
        }

        Set<String> touched = panel.session.trains().placeEveryTrainAtHome(homeCopyFacings());

        saying.accept(I18n.f("autosetup.ui.infoTrainsPlacedAtHome", homes.size(), homeless));

        panel.placementChanged(touched);
    }

    /** Home square to the facing of its home copy on the running layout, for homes recorded without one (FR-115). */
    private Map<TileKey, TilePorts.Side> homeCopyFacings()
    {
        Map<TileKey, TilePorts.Side> out = new HashMap<>();

        Layout layout = panel.layoutSource == null ? null : panel.layoutSource.get();

        if (layout == null) return out;

        StationIndex index = panel.session.getStationIndex();

        for (org.traincontrol.automation.Point point : layout.getPoints())
        {
            if (point.getHomeLoc() == null) continue;

            TileKey square = index.squareOf(point);

            if (square == null) continue;

            TilePorts.Side facing = index.facingsAt(square).get(point.getName());

            if (facing != null) out.put(square, facing);
        }

        return out;
    }

    /** Opens every one-way and closed piece of track both ways, after a warning (FR-108). */
    private void allowEveryPath()
    {
        int shut = panel.session.directions().routesNotOpenBothWays().size();

        if (!confirmedBulk(shut, "autosetup.ui.infoNothingOneWay",
            count -> bulkClearCounted("autolayout.ui.confirmAllowEveryPath", count),
            "autolayout.ui.menuAllowEveryPath")) return;

        squaresChangedInBulk(panel.session.directions().allowEveryPath(), "autosetup.ui.infoEveryPathAllowed");

        // Directions build the running railway
        panel.setupChanged();
    }

    /** Forgets every length on every page after asking (FR-069); Cancel brings them back in the editor only. */
    private void clearAllTileLengths()
    {
        List<TileKey> measured = panel.session.lengths().tilesWithALength();

        if (!confirmedBulk(measured.size(), "autosetup.ui.infoNoTrackLengthsToClear",
            count -> bulkClearCounted("autolayout.ui.confirmClearAllTrackLengths", count),
            "autolayout.ui.menuClearAllTrackLengths")) return;

        squaresChangedInBulk(panel.session.lengths().clearEveryTileLength(), "autosetup.ui.infoTrackLengthsCleared");

        // The room rule asks the running layout.
        panel.setupChanged();
    }

    /** Clears the selection and says how many squares changed. */
    private void squaresChangedInBulk(int changed, String doneKey)
    {
        panel.selection.clear();

        panel.say(panel.hint, I18n.f(doneKey, changed));
    }

    /** Takes the maximum train length off every station, after asking. */
    private void clearAllMaxTrainLengths()
    {
        List<TileKey> limited = panel.session.lengths().tilesWithAMaxTrainLength();

        if (!confirmedBulk(limited.size(), "autosetup.ui.infoNoMaxTrainLengthsToClear",
            count -> bulkClearCounted("autolayout.ui.confirmClearAllMaxTrainLengths", count),
            "autolayout.ui.menuClearAllMaxTrainLengths")) return;

        int cleared = panel.session.lengths().clearEveryMaxTrainLength();

        panel.say(panel.hint, I18n.f("autosetup.ui.infoMaxTrainLengthsCleared", cleared));

        // The running layout's Points read the maximum, so it is told.
        panel.setupChanged();
    }

    /** Takes the home off every square, after confirming, through the session's bulk door; Cancel undoes it. */
    private void clearAllHomes()
    {
        List<TileKey> homed = panel.session.trains().tilesWithAHome();

        if (!confirmedBulk(homed.size(), "autosetup.ui.infoNoHomesToClear",
            count -> I18n.t("autolayout.ui.confirmClearAllHomeLocomotives"),
            "autolayout.ui.menuClearAllHomeLocomotives")) return;

        homesChangedInBulk(panel.session.trains().clearEveryHome(), "autosetup.ui.infoHomesCleared");

        // MT-246 in bulk: else Return Home sends trains to cleared homes.
        panel.setupChanged();
    }

    /** Says how many homes changed, and redraws. */
    private void homesChangedInBulk(int changed, String doneKey)
    {
        panel.say(panel.hint, I18n.f(doneKey, changed));

        panel.refresh();
    }

    /** `noneKey` in the hint at 0 (OB-057), else the bulk warning; true on Yes. */
    private boolean confirmedBulk(int count, String noneKey, IntFunction<String> question, String titleKey)
    {
        if (count == 0)
        {
            panel.say(panel.hint, I18n.t(noneKey));
            return false;
        }

        return JOptionPane.showOptionDialog(panel.owner(), question.apply(count), I18n.f(titleKey, count),
            JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) == JOptionPane.YES_OPTION;
    }

    /** A bulk clear's sentence on this surface (FR-112): its "AtOnce" sibling on the track diagram, saved at once. */
    private String bulkClearWarning(String key, int count)
    {
        return I18n.f(onThisSurface(key), count);
    }

    /** `bulkClearWarning` for a count before a noun, in the form it takes: "1 square", not "1 squares". */
    private String bulkClearCounted(String key, int count)
    {
        return I18n.f(onThisSurface(key) + I18n.countForm(count), count);
    }

    private String onThisSurface(String key)
    {
        return panel.page == null ? key + "AtOnce" : key;
    }

    /**
     * What the bulk clear says before it takes every locomotive off, naming them (OB-194).  In the editor Cancel puts
     * them back (OB-223); on the track diagram's menu they are saved at once
     * (`regression.testTheBulkClearSaysWhatCancelDoes`).
     * @return the warning, already translated
     */
    public String clearLocomotivesWarning()
    {
        if (panel.session == null) return I18n.t("autosetup.ui.infoNoLocomotivesToClear");

        // The set the clear walks, by locomotive (not square), sorted
        Set<String> locomotives = new TreeSet<>(panel.session.trains().placementsAutonomyWillWrite().values());
        String names = WrappingOptionPaneUI.names(locomotives);

        if (panel.page == null)
        {
            return I18n.f("autolayout.ui.confirmClearLocomotivesAtOnce", locomotives.size(), names);
        }

        return I18n.f("autolayout.ui.confirmClearLocomotives", locomotives.size(), names);
    }

    /**
     * The menu item's tooltip: `clearLocomotivesWarning` in short (FR-112), counting locomotives.
     * @return the tooltip, already translated
     */
    public String clearLocomotivesTip()
    {
        if (panel.session == null) return I18n.t("autosetup.ui.infoNoLocomotivesToClear");

        return bulkClearWarning("autosetup.ui.tipClearLocomotives",
            new TreeSet<>(panel.session.trains().placementsAutonomyWillWrite().values()).size());
    }

    /** Takes every locomotive off the setup (MT-257) through the per-square Remove door; Cancel puts them back. */
    private void clearAllPlacements()
    {
        // The set `clearEveryPlacement` walks, excluded pages skipped.
        List<TileKey> placed = new ArrayList<>(panel.session.trains().placementsAutonomyWillWrite().keySet());

        if (!confirmedBulk(placed.size(), "autosetup.ui.infoNoLocomotivesToClear",
            count -> clearLocomotivesWarning(), "autolayout.ui.menuClearLocomotives")) return;

        // The session's bulk door; the names read first, so the rebuild knows whose placements went.
        List<String> lifted = panel.placedLocomotives();

        int cleared = panel.session.trains().clearEveryPlacement();

        panel.say(panel.hint, I18n.f("autosetup.ui.infoLocomotivesCleared", cleared));

        panel.placementChanged(lifted);
    }
}
