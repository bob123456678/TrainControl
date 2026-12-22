package org.traincontrol.gui.autonomyeditor;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.TypedText;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/**
 * The autonomy editor's questions about a square that the tile menus and the keys ask: a number, which locomotives, a
 * length, a link's name, and which squares hold a station back (FR-136).  The panel keeps every one of these as a
 * one-line call to the method of the same name here, and every field: this reads and writes them through `editor`.
 */
final class EditorPrompts
{
    private final AutonomyEditorPanel editor;

    EditorPrompts(AutonomyEditorPanel editor)
    {
        this.editor = editor;
    }

    /** Asks for a number, storing nothing when it is left at the value that means "no setting". */
    void promptNumber(TileKey tile, String key, String promptKey, int unset)
    {
        Object current = editor.session.stations().getPointProperty(tile, key);

        // An input dialog whose field takes at most 5 digits or Any, so a "-" or a letter cannot be typed (MT-1178).
        // I18n.f, not t: two of these prompts name the point they are about, and I18n.t does no substitution.
        JOptionPane pane = new JOptionPane(I18n.f(promptKey, editor.describeTile(tile)), JOptionPane.QUESTION_MESSAGE,
            JOptionPane.OK_CANCEL_OPTION);
        pane.setWantsInput(true);
        JTextField field = fieldOf(pane);
        field.setDocument(TypedText.digitsOnlyDocument(I18n.t(ANY), I18n.root(ANY)));
        TypedText.showAsIs(field, current instanceof Number ? String.valueOf(current) : String.valueOf(unset));
        pane.selectInitialValue();
        JDialog dialog = pane.createDialog(editor.owner(), UIManager.getString("OptionPane.inputDialogTitle"));
        dialog.setVisible(true);
        dialog.dispose();
        if (!Integer.valueOf(JOptionPane.OK_OPTION).equals(pane.getValue())) return;

        String refused = applyNumber(tile, key, String.valueOf(pane.getInputValue()), unset);

        if (refused != null) JOptionPane.showMessageDialog(editor.owner(), refused);
    }

    /** The text field an input dialog made. */
    private static JTextField fieldOf(java.awt.Container parent)
    {
        for (java.awt.Component c : parent.getComponents())
        {
            if (c instanceof JTextField) return (JTextField) c;
            JTextField inside = c instanceof java.awt.Container ? fieldOf((java.awt.Container) c) : null;
            if (inside != null) return inside;
        }
        return null;
    }

    /**
     * Stores a typed number, nothing when it is the value that means "no setting".
     * @return why it was refused, with nothing written, or null
     */
    String applyNumber(TileKey tile, String key, String entered, int unset)
    {
        try
        {
            int value = Integer.parseInt(("maxTrainLength".equals(key) ? lengthTyped(entered) : entered).trim());

            // Refused before it is written, rather than by the layer that loads it.
            String refused = editor.session.stations().setPointNumber(tile, key, value, unset);

            if (refused != null) return refused;
        }
        catch (NumberFormatException e)
        {
            // About numbers, not about lengths: this is also used for a station's priority, where negatives are valid.
            // Nothing was written, so nothing to announce.
            return I18n.f("autosetup.ui.errorNotANumber", entered);
        }

        // Persisted, and the running layout told (MT-246).
        editor.setupChanged();

        return null;
    }

    /** The word a maximum train length of 0, no limit, shows as (FR-234). */
    static final String ANY = "autosetup.ui.stationLengthAny";

    static String lengthShown(int length)
    {
        return length == 0 ? I18n.t(ANY) : String.valueOf(length);
    }

    /** A typed length as a number reads it: Any, in any case and in English too, or a blank is 0. */
    static String lengthTyped(String typed)
    {
        String word = typed.trim();

        return word.isEmpty() || word.equalsIgnoreCase(I18n.t(ANY)) || word.equalsIgnoreCase(I18n.root(ANY))
            ? "0" : typed;
    }

    /**
     * Asks which squares hold this station back (FR-001), as a checklist of the other stations since more than one
     * place may hold it back.  Only NAMED points are offered: the restriction is written as lock edges pointing at the
     * watched square, and an unnamed square cannot be recognized in a list.
     */
    void promptBlockingPoints(TileKey station)
    {
        // Read FIRST, because what is already stored decides what has to be offered.
        List<TileKey> already = editor.session.getStore().getBlockingPoints(station);

        List<TileKey> choices = new ArrayList<>();

        for (TileKey tile : editor.session.getStore().getNamedTiles())
        {
            // Stations only (MT-376: "works, but exclude non-station points from the list entirely."): a caption
            // square, an approach guard or labeled track all carry a name, and this setting watches whether a place
            // trains stop is OCCUPIED.  Unless already stored: this dialog is the only way to edit `blockedPoints`, so
            // hiding a stored entry would delete it when somebody pressed OK.
            if (!editor.session.getStore().isStation(tile) && !already.contains(tile)) continue;

            // Not the station itself: standing there already decides whether it is free, so watching
            // itself would make it a station nothing can be sent to.
            if (tile.equals(station)) continue;

            // And not a square that IS this station by another name (OB-083): a caption points AT the station and
            // carries a name, so choosing it would hold the station back with itself.  This station's captions only: a
            // caption square is often real track (`mayCarryACaption` allows one on a feedback square, and importLegacy
            // captions every imported station WITH ITSELF).  Unless already stored: the filters are about what may be
            // CHOSEN, and hiding an earlier choice makes it permanent.
            if (station.equals(editor.session.captions().getCaptionTarget(tile)) && !already.contains(tile)) continue;

            choices.add(tile);
        }

        // And any stored entry the loop above never reached at all (a square that has since lost its name, or is the
        // station itself from before that was refused): visible, and therefore removable.
        for (TileKey held : already)
        {
            if (held != null && !choices.contains(held)) choices.add(held);
        }

        // Alphabetical, by what is actually shown (FR-074: "sort unavailable while occupied list alphabetically."), on
        // `describeTile`: an entry that has lost its name renders as its sensor or its coordinates.
        java.util.Collections.sort(choices, new java.util.Comparator<TileKey>()
        {
            @Override
            public int compare(TileKey a, TileKey b)
            {
                return String.CASE_INSENSITIVE_ORDER.compare(editor.describeTile(a), editor.describeTile(b));
            }
        });

        // Nothing to offer means nothing is stored: the loop above lists every stored entry.
        if (choices.isEmpty())
        {
            // Grayed, because there is nothing a click could find (MT-376: "if there are no stations on the diagram
            // yet, the 'choose on diagram' button should be greyed out to match the message"); shown rather than left
            // out, so the way in is learnt.
            JButton pickNow = AutonomyEditorPanel.nothingToPickButton();

            final JButton close = new JButton(UIManager.getString("OptionPane.cancelButtonText"));

            final JOptionPane pane = new JOptionPane(
                I18n.t("autosetup.ui.infoNoOtherPointsToBlockWith"),
                JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION, null,
                new Object[] { pickNow, close }, close);

            close.addActionListener(e -> pane.setValue(close));

            askOver(pane, station);
            return;
        }

        JPanel panel = new JPanel();

        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));

        // Wrapped, because the message names a station and ran off the side of a dialog sized for
        // check boxes (OB-083).
        panel.add(new javax.swing.JLabel(TooltipText.wrapped(
            I18n.f("autosetup.ui.promptBlockedByPoints", editor.describeTile(station)))));

        panel.add(javax.swing.Box.createVerticalStrut(LayoutEditor.HEADING_GAP));

        List<JCheckBox> boxes = new ArrayList<>();

        // Which of these autonomy would never choose (FR-074: "lightly grey out stations that can't be chosen in full
        // autonomy.").  Read once, outside the loop, because the rule walks the reduction;
        // `stationsAutonomyWillNotChoose` is the runtime's own rule, the same the diagram's captions ask.
        Set<TileKey> notChosen = editor.session.stations().stationsAutonomyWillNotChoose();

        for (TileKey tile : choices)
        {
            // describeTile, not getPointName: an entry that lost its name would render with no text at all;
            // testEditorSurfaceRules pins the caption rule here as there.
            JCheckBox box = new JCheckBox(editor.describeTile(tile), already.contains(tile));

            box.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);

            // Lightly (FR-074), so a foreground color rather than a disabled box: these squares are valid to block with
            // (a parking berth holding a platform back is what FR-001 exists for); the mark says what kind of square it
            // is.
            if (notChosen.contains(tile))
            {
                box.setForeground(AutonomyEditorPanel.NOT_CHOSEN_BY_AUTONOMY);

                box.setToolTipText(I18n.t("autosetup.ui.tooltipBlockerNotAutoDestination"));
            }

            boxes.add(box);
            panel.add(box);
        }

        // White behind the list, as every other list in the application is (OB-083).
        panel.setBackground(Color.WHITE);
        panel.setOpaque(true);

        for (JCheckBox box : boxes)
        {
            box.setBackground(Color.WHITE);
            box.setOpaque(true);
        }

        JScrollPane scroll = new JScrollPane(panel);

        scroll.getViewport().setBackground(Color.WHITE);
        scroll.setBackground(Color.WHITE);

        // A wheel notch moves a row and a bit rather than one pixel.
        scroll.getVerticalScrollBar().setUnitIncrement(AutonomyEditorPanel.BLOCKED_ROW_HEIGHT);
        scroll.getVerticalScrollBar().setBlockIncrement(AutonomyEditorPanel.BLOCKED_ROW_HEIGHT * 5);

        // 460 wide: the prompt names a station, and at 320 the name wrapped into three lines.
        scroll.setPreferredSize(new java.awt.Dimension(460,
            Math.min(360, 80 + choices.size() * AutonomyEditorPanel.BLOCKED_ROW_HEIGHT)));

        // Three answers, not two (FR-025: "the 'unavailable when occupied' dialog should allow users to select a s88
        // tile by clicking, similar to the signal guard popup."): the checklist stays the default button, and picking
        // on the diagram is faster for "that one, there".  OK and Cancel take their words from the look and feel.
        final String ok = UIManager.getString("OptionPane.okButtonText");
        final String cancel = UIManager.getString("OptionPane.cancelButtonText");
        final String pick = I18n.t("autosetup.ui.optionPickBlockerOnDiagram");

        Object[] answers = { ok, pick, cancel };

        JOptionPane pane = new JOptionPane(scroll, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION, null, answers, ok);

        askOver(pane, station);

        int chose = java.util.Arrays.asList(answers).indexOf(pane.getValue());

        // Anything that is not one of the two doing answers - Cancel, Escape, the close box - changes nothing; nor do
        // they once a run has begun while the list was open.
        if (chose != 0 && chose != 1 || editor.refusedWhileRunning(editor.stationWindows.openOn(station))) return;

        List<TileKey> chosen = new ArrayList<>();

        // Every stored entry is on the list above, so the boxes are the whole answer.
        for (int at = 0; at < boxes.size(); at++)
        {
            if (boxes.get(at).isSelected()) chosen.add(choices.get(at));
        }

        editor.session.stations().setBlockingPoints(station, chosen);

        // Pick on the diagram: the ticks above are applied FIRST, then the next click is waited for; arming without
        // applying would quietly undo the operator's work in this dialog.  From the track diagram the editor takes the
        // pick and shows first: the redraws below are posted past its build, its show and the pick it hands over.
        if (chose == 1 && editor.menuOnly)
        {
            // Said by those redraws, not by the gesture this ends
            editor.changesSaid.set(editor.session.changesSoFar());
            editor.armBlockerPick(station);
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() ->
                SwingUtilities.invokeLater(() -> editor.placementChanged(null))));
            return;
        }

        // The restriction is built into the configuration as lock edges, so the running layout has to
        // be regenerated for it to mean anything - the same seam every other setup edit uses.
        editor.placementChanged(null);
        if (chose == 1) editor.armBlockerPick(station);
    }

    /** The Unavailable while window, centered over Station Settings on this station where it is open (FR-283). */
    private void askOver(JOptionPane pane, TileKey station)
    {
        StationSettingsWindow settings = editor.stationWindows.openOn(station);
        javax.swing.JDialog dialog = pane.createDialog(settings != null ? settings : editor.owner(),
            I18n.t("autosetup.ui.menuBlockedByPointsTitle"));

        pane.selectInitialValue();
        dialog.setVisible(true);
        dialog.dispose();
    }

    /**
     * Asks which locomotives are on a square's one list (FR-111), or on one cell of its grid per side (FR-260), ticked in
     * the locomotive picker (OB-574) over the Station Settings that asked.  OK puts the list in force under `which`.
     *
     * @param tile the square
     * @param side the cell's side, or null for the one list
     * @param through the Run through cell, rather than Stop
     * @param which Blacklist or Whitelist
     * @return false where nothing changed: no locomotives, Cancel, or a home the operator would not break
     */
    boolean promptTrainList(TileKey tile, TilePorts.Side side, boolean through, AutonomySession.WhichTrains which)
    {
        List<String> names = editor.allLocomotives();

        if (names.isEmpty())
        {
            JOptionPane.showMessageDialog(editor.owner(), I18n.t("error.noLocs"));
            return false;
        }

        // The layout's trains first, then the rest; a name off the roster is not offered, and OK drops it
        List<String> placed = new ArrayList<>(editor.placedLocomotives());
        placed.retainAll(names);
        List<String> rest = new ArrayList<>(names);
        rest.removeAll(placed);
        List<String> chosen = new ArrayList<>(side == null ? editor.session.stations().getTrainList(tile)
            : editor.session.stations().getTrainList(tile, side, through));
        chosen.retainAll(names);

        // Titled by what the list does: the trains it keeps out, or the only ones it lets in
        boolean allowed = which == AutonomySession.WhichTrains.WHITELIST;
        String title = !editor.oneOfSeveral
            ? I18n.t(allowed ? "autosetup.ui.labelLocomotivesAllowed" : "autosetup.ui.labelLocomotiveExclusions")
            : I18n.f(allowed ? "autosetup.ui.labelLocomotivesAllowedAt" : "autosetup.ui.labelLocomotiveExclusionsAt",
                editor.describeTile(tile));

        List<String> ticked = new LocomotivePicker("trains", false).group(I18n.t("autosetup.ui.trainsForPlaced"), placed)
            .group(I18n.t("autosetup.ui.trainsForOthers"), rest).sortedAsRead().chosen(chosen).caretInFind()
            .askOver(editor.ownerWindow(), title);

        if (ticked == null || editor.refusedWhileRunning()) return false;

        // Stored in the roster's order, as before the picker
        List<String> picked = new ArrayList<>(names);
        picked.retainAll(ticked);

        if (!through && !homeMayBeBroken(tile, picked, which) || editor.refusedWhileRunning()) return false;

        if (side == null) editor.session.stations().setWhichTrains(tile, which, picked);
        else editor.session.stations().setWhichTrains(tile, side, through, which, picked);

        // Persisted, and the running layout told (MT-246).
        editor.setupChanged();

        return true;
    }

    /**
     * Excluding a locomotive from the station that is its home contradicts the home (OB-022): warned rather than refused,
     * as an operator may mean it.
     *
     * @return false where the operator would rather not
     */
    boolean homeMayBeBroken(TileKey tile, List<String> chosen,
        AutonomySession.WhichTrains which)
    {
        String broken = AutonomyEditorPanel.homeBrokenBy(editor.session.stations().getHome(tile), chosen,
            which == AutonomySession.WhichTrains.WHITELIST);

        return broken == null || JOptionPane.showOptionDialog(editor.owner(),
            I18n.f("autolayout.ui.confirmExcludingHome", broken, editor.describeTile(tile)),
            I18n.t("autosetup.ui.labelExcludedLocs"),
            JOptionPane.YES_NO_OPTION, JOptionPane.PLAIN_MESSAGE, null,
            WrappingOptionPaneUI.YES_NO_OPTS, WrappingOptionPaneUI.YES_NO_OPTS[1]) == JOptionPane.YES_OPTION;
    }

    /**
     * Sets the length of the square under the pointer (FR-066): Control+E, from `LayoutEditor`.  It asks the menu's
     * question (`offersALength`) and writes where the menu writes, so a run is never measured twice (MT-313).
     *
     * @param tile the square to measure, ignored when null
     */
    void promptLengthFor(TileKey tile)
    {
        if (!editor.keyActsOn(tile, editor::offersALength, "autosetup.ui.infoNothingToMeasureHere")) return;

        editor.applyLength(editor.squareTheLengthWouldGoOn(tile));
    }

    void promptLinkName(TileKey tile)
    {
        String current = editor.session.getStore().getLinkName(tile);

        String name = JOptionPane.showInputDialog(editor.owner(),
            I18n.t("autosetup.ui.promptLinkName"), current == null ? "" : current);

        if (name == null) return;

        editor.session.setLinkName(tile, name);

        // The running layout carries link names too.
        editor.setupChanged();
    }
}
