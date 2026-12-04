package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.JOptionPane;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.util.I18n;

/**
 * The autonomy editor's pairing of a station with its signals: the exit guard that is red while the platform is
 * claimed and the entry guard that is red when a train arrives to stay (FR-096), added from the drop-down under Station
 * Settings' pencil by clicking one on the diagram or by address, and removed one at a time there (FR-283).
 */
final class EditorSignals
{
    private final AutonomyEditorPanel editor;

    EditorSignals(AutonomyEditorPanel editor)
    {
        this.editor = editor;
    }

    /**
     * @param guard which list
     * @param station the station's square
     * @return the signals on it
     */
    List<TileKey> signalsOf(AutonomyEditorPanel.Guard guard, TileKey station)
    {
        return guard == AutonomyEditorPanel.Guard.ENTRY ? editor.session.getEntrySignals(station) : editor.session.getProtectingSignals(station);
    }

    /**
     * Hands the next click to this guard's list (FR-283); Station Settings steps aside until the pick ends, its outline of
     * the paired signals kept (MT-956).  The track diagram has no grid to click on: the editor opens at the square instead.
     */
    void armGuardPick(AutonomyEditorPanel.Guard guard, TileKey station)
    {
        if (editor.needsTheGrid(station)) return;

        editor.signalFor = station;
        editor.signalForGuard = guard;
        editor.waitFor(I18n.f(guard.click, editor.describeTile(station)));
        editor.refresh();
    }

    /**
     * Finds signals by the addresses written on them and adds them.  The LOGICAL address, the number the user sees
     * everywhere, taken off the diagram component (the control station subtracts one to reach the accessory).  SEVERAL
     * at once, separated by commas or spaces; every address that resolves is added and the rest are reported together
     * at the end, since stopping at the first would throw away the good ones typed after it.
     *
     * @param station the station's square
     */
    void pairSignalsByAddress(AutonomyEditorPanel.Guard guard, TileKey station)
    {
        String typed = JOptionPane.showInputDialog(editor.owner(),
            I18n.t("autosetup.ui.promptSignalAddress"), I18n.t(guard.title),
            JOptionPane.PLAIN_MESSAGE);

        if (typed == null) return;

        List<String> notNumbers = new ArrayList<>();
        List<String> notFound = new ArrayList<>();
        List<TileKey> found = new ArrayList<>();

        for (String piece : typed.split("[,;\\s]+"))
        {
            if (piece.trim().isEmpty()) continue;

            int wanted;

            try
            {
                wanted = Integer.parseInt(piece.trim());
            }
            catch (NumberFormatException e)
            {
                notNumbers.add(piece.trim());
                continue;
            }

            TileKey at = signalAtAddress(wanted);

            if (at == null) notFound.add(String.valueOf(wanted));
            else if (!found.contains(at)) found.add(at);
        }

        // A SIGNAL FOUND AND REFUSED is said with the addresses that found nothing (MT-505).
        List<String> refused = new ArrayList<>();

        for (TileKey one : found)
        {
            String why = addGuardSignal(guard, station, one, false);

            if (why != null) refused.add(why);
        }

        if (!found.isEmpty()) editor.refresh();

        // Said once, however many went wrong, and after the good ones have been taken: a dialog per bad address would be
        // a row of them to dismiss before seeing whether anything worked.
        if (!notNumbers.isEmpty() || !notFound.isEmpty() || !refused.isEmpty())
        {
            StringBuilder trouble = new StringBuilder();

            if (!notNumbers.isEmpty())
            {
                trouble.append(I18n.f("autosetup.ui.errorSignalAddressNotANumber",
                    joined(notNumbers)));
            }

            if (!notFound.isEmpty())
            {
                if (trouble.length() > 0) trouble.append("\n");

                trouble.append(I18n.f("autosetup.ui.errorNoSignalAtAddress", joined(notFound)));
            }

            for (String why : refused)
            {
                if (trouble.length() > 0) trouble.append("\n");

                trouble.append(why);
            }

            JOptionPane.showMessageDialog(editor.owner(), trouble.toString());
        }
    }

    /**
     * @param wanted a logical address
     * @return the square of a signal carrying it, or null
     */
    private TileKey signalAtAddress(int wanted)
    {
        if (editor.session.getGraph() == null) return null;

        for (Map.Entry<TileKey, LayoutDiagramComponent> entry
            : editor.session.getGraph().getTiles().entrySet())
        {
            if (!editor.isPairableSignal(entry.getValue())) continue;

            if (entry.getValue().getAddress() == wanted) return entry.getKey();
        }

        return null;
    }

    /**
     * Adds one signal to a station's protection, and says so in words.  A refusal is RETURNED rather than said, so the
     * caller can say it where it will be seen (MT-505).
     *
     * @param station the station's square
     * @param signal the signal's square
     * @param redraw whether to repaint now - false while several are being added at once
     * @return why the signal was refused, or null when it was added
     */
    String addGuardSignal(AutonomyEditorPanel.Guard guard, TileKey station, TileKey signal, boolean redraw)
    {
        List<TileKey> paired = new ArrayList<>(signalsOf(guard, station));

        if (paired.contains(signal)) return I18n.f("autosetup.ui.signalAlreadyPaired", editor.addressOf(signal));

        // NOT THE STATION'S OTHER GUARD (*"make sure the entry guard can never be the same as the exit guard"*).
        // The store refuses it as well; this is where the operator is told why.
        if (signalsOf(guard == AutonomyEditorPanel.Guard.ENTRY ? AutonomyEditorPanel.Guard.EXIT : AutonomyEditorPanel.Guard.ENTRY, station).contains(signal))
        {
            return I18n.f(guard == AutonomyEditorPanel.Guard.ENTRY ? "autosetup.ui.signalIsTheExitGuard"
                : "autosetup.ui.signalIsTheEntryGuard", editor.addressOf(signal), editor.describeTile(station));
        }

        paired.add(signal);

        if (guard == AutonomyEditorPanel.Guard.ENTRY) editor.session.setEntrySignals(station, paired);
        else editor.session.setProtectingSignals(station, paired);

        editor.say(editor.hint, I18n.f(paired.size() == 1 ? guard.set : guard.added,
            editor.describeTile(station), editor.describeTile(signal)));

        if (redraw) editor.refresh();

        // The running layout is what throws a protecting signal.
        editor.setupChanged();

        return null;
    }

    /**
     * Takes one signal out of a station's protection, and says so in words.
     *
     * @param station the station's square
     * @param signal the signal's square
     */
    void removeGuardSignal(AutonomyEditorPanel.Guard guard, TileKey station, TileKey signal)
    {
        List<TileKey> paired = new ArrayList<>(signalsOf(guard, station));

        if (!paired.remove(signal)) return;

        if (guard == AutonomyEditorPanel.Guard.ENTRY) editor.session.setEntrySignals(station, paired);
        else editor.session.setProtectingSignals(station, paired);

        editor.say(editor.hint, paired.isEmpty()
            ? I18n.f(guard.cleared, editor.describeTile(station))
            : I18n.f(guard.removed, editor.describeTile(signal), editor.describeTile(station)));

        editor.refresh();

        // The running layout is what throws a protecting signal.
        editor.setupChanged();
    }

    /**
     * @param signals squares carrying signals
     * @return their addresses, for a menu label
     */
    String signalAddresses(List<TileKey> signals)
    {
        List<String> out = new ArrayList<>();

        for (TileKey one : signals) out.add(editor.addressOf(one));

        return joined(out);
    }

    private static String joined(List<String> pieces)
    {
        StringBuilder out = new StringBuilder();

        for (String piece : pieces)
        {
            if (out.length() > 0) out.append(", ");

            out.append(piece);
        }

        return out.toString();
    }
}
