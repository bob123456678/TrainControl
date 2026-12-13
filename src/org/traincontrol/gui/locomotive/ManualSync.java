package org.traincontrol.gui.locomotive;

import java.awt.Component;
import java.awt.Window;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RenameProposals;
import org.traincontrol.gui.locomotive.SyncDifferencesWindow.Answer;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotiveCsv;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/** The pressed Sync (FR-249): reads the station, asks in the Sync table, applies the answers, syncs and says so. */
public final class ManualSync
{
    /** What the answers need of the main window: the railway, a run, the rename. */
    public interface Main
    {
        /** The railway the answers change. */
        ViewListener getModel();
        /** Whether a run refuses the renames now, said over c. */
        boolean refuseWhileAutonomyRunning(Component c);
        /** Renames r's locomotive to the station's name over c (`renamed`); the outcome's log key. */
        String renameAsTheStation(Component c, RenameProposals.Row r);
        /** Whether the autonomy setup can take the renames now, asked over c with Retry; false rejects the sync. */
        boolean setupTakesLocomotiveEdits(Component c, boolean sync);
        /** Forgets the setup's unrepaired trains before the answers rename any. */
        void forgetUnrepaired();
        /** Says over c what the sync did, and what its renames left for the autonomy setup. */
        void sayAfterRenames(Component c, String said, List<String> lines, String title, int type);
        /** Runs the sync under the window's running flag; the sync itself, the flag held. */
        int holdingTheSync(java.util.function.IntSupplier sync);
        int syncHolding();
        boolean refuseALinkOrSyncWhileEditorOpen(Component source);
        boolean refuseWhileARouteDrivesIt(Component source, String name);
        /** The operations a rename goes through, and the Locomotive Settings window while one is open. */
        LocomotiveActions locomotiveActions();
        LocomotiveSettingsWindow locomotiveSettings();
        java.awt.Frame frame();
        /** The layout's folder, or null for the Central Station's layout. */
        String localLayoutPath();
    }

    private final Main ui;
    private final ViewListener model;
    /** askAndApply's answer when the table was canceled. */
    private static final int[] CANCELED = {};
    /** The locomotive whose row alone the table asks about, or null for every row. */
    private Locomotive only;

    public ManualSync(Main ui)
    {
        this.ui = ui;
        this.model = ui.getModel();
    }

    /**
     * Says on c, under the Sync's title, what the sync added and answers not zero; a warning if anything went unread.
     */
    public void saySynced(Component c, int synced, int... answers)
    {
        String folder = model.getLayoutFolderUnread();
        boolean partial = model.wasLastSyncPartial();
        String text = syncSummary(synced - model.getLastSyncRoutes(), model.getLastSyncRoutes(), partial, folder,
            ui.localLayoutPath(), answers);
        SwingUtilities.invokeLater(() -> ui.sayAfterRenames(c, text, java.util.Collections.emptyList(),
            I18n.t("sync.ui.title"),
            partial || folder != null ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE));
    }

    /**
     * A sync's closing message: the locomotives and routes it added, then of the table's answers (renamed, re-addressed,
     * kept, ignored, waiting, by hand) and the pages changed in `folder` (null: on the station) those not zero, the
     * partial read's sentence and the unread layout folder's; with none of these, that all matches.
     */
    public static String syncSummary(int locomotives, int routes, boolean partial, String folderUnread, String folder,
        int... answers)
    {
        List<String> added = new ArrayList<>(), said = new ArrayList<>();
        if (locomotives > 0) added.add(I18n.f(locomotives == 1 ? "ui.infoSyncLocomotiveAdded"
            : "ui.infoSyncLocomotivesAdded", locomotives));
        if (routes > 0) added.add(I18n.f(routes == 1 ? "ui.infoSyncRouteAdded" : "ui.infoSyncRoutesAdded", routes));
        String[] kinds = {"ui.infoSyncRenamed", "ui.infoSyncMoved", "ui.infoSyncKept", "ui.infoSyncIgnored",
            "ui.infoSyncWaiting", "ui.infoSyncByHand", folder == null ? "ui.infoSyncPages" : "ui.infoSyncPagesInFolder"};
        for (int i = 0; i < answers.length; i++) if (answers[i] > 0) said.add(I18n.f(kinds[i], answers[i], folder));
        if (!partial && folderUnread == null && added.isEmpty() && said.isEmpty())
            return I18n.t("ui.infoSyncNothingDiffers");
        List<String> parts = new ArrayList<>(Arrays.asList(I18n.t("ui.infoSyncComplete")));
        if (!added.isEmpty()) parts.add(String.join("\n", added));
        if (!said.isEmpty()) parts.add(String.join("\n", said));
        if (partial) parts.add(I18n.t("ui.infoSyncPartial"));
        if (folderUnread != null) parts.add(I18n.f("layout.ui.errorFolderUnreadLayoutKept", folderUnread));
        return String.join("\n\n", parts);
    }

    /** " *" on the Locomotives menu and its Sync item while something is unsettled, its tooltip saying what. */
    public static void mark(ViewListener model, JMenu menu, JMenuItem sync)
    {
        int n = model == null ? 0 : model.getUnsettledCount();
        menu.setText(I18n.t("ui.main.toolbar.locomotives") + (n != 0 ? " *" : ""));
        sync.setText(I18n.t("ui.main.toolbar.syncDBWithCS") + (n != 0 ? " *" : ""));
        if (n != 0 && sync.getToolTipText() == null) sync.setToolTipText(n < 0 ? I18n.t("sync.ui.markImported")
            : n == 1 ? I18n.t("sync.ui.markOne") : I18n.f("sync.ui.markMany", n));
    }

    /** An import that changed an existing locomotive's address marks the menu until the next sync works it out. */
    static void imported(ViewListener model, Runnable greyWhatARunRefuses, MarklinLocomotiveCsv.Result result)
    {
        if (result.readdressed.isEmpty() && result.renamed.isEmpty()) return;
        model.setUnsettledCount(-1);
        greyWhatARunRefuses.run();
    }

    /** Asks the table about l's row alone (Locomotive Settings' Sync); the rest get an automatic sync's treatment. */
    public ManualSync asking(Locomotive l)
    {
        this.only = l;
        return this;
    }

    /**
     * The pressed Sync (FR-249): read, table, answers and sync under one hold of the flag; SYNC_REFUSED when canceled.
     */
    public int pressedSync(Component c, int[] answered)
    {
        return ui.holdingTheSync(() ->
        {
            List<RenameProposals.Row> taken = new ArrayList<>();
            try
            {
                int[] n = askAndApply(c, taken);
                if (n == CANCELED)
                {
                    model.logf("loc.syncCanceled");
                    return MarklinControlStation.SYNC_REFUSED;
                }
                Map<String, String> pages = pages();
                int synced = ui.refuseALinkOrSyncWhileEditorOpen(null) ? MarklinControlStation.SYNC_REFUSED
                    : ui.syncHolding();
                if (synced >= 0) answered[6] = changed(pages, pages());
                final LocomotiveSettingsWindow open = ui.locomotiveSettings();
                if (open != null) SwingUtilities.invokeLater(open::followTheSync);
                if (n.length == 0 || synced < 0) return synced;
                int moved = (int) taken.stream().filter(r -> r.loco.getAddress() == r.stationAddress).count();
                System.arraycopy(new int[] {n[1], moved, n[2], n[3], n[4] + taken.size() - moved, n[5]}, 0, answered,
                    0, 6);
                return synced + n[0];
            }
            finally
            {
                // A station's address this Sync was told to use is for this sync alone
                for (RenameProposals.Row r : taken) r.loco.setTakenStationAddress(null);
            }
        });
    }

    /** The layout's page names by page ID (by name where it has none). */
    private Map<String, String> pages()
    {
        Map<String, String> out = new HashMap<>();
        for (String name : model.getLayoutList())
        {
            LayoutDiagram page = model.getLayout(name);
            out.put(page != null && page.getPageId() != null ? page.getPageId() : name, name);
        }
        return out;
    }

    /** The pages added, removed or renamed from `before` to `after`. */
    private static int changed(Map<String, String> before, Map<String, String> after)
    {
        Set<String> ids = new HashSet<>(before.keySet());
        ids.addAll(after.keySet());
        return (int) ids.stream().filter(id -> !Objects.equals(before.get(id), after.get(id))).count();
    }

    /**
     * Reads, asks over c and applies, re-addressed rows into `taken`: apply's counts, none unconnected, or CANCELED.
     */
    private int[] askAndApply(Component c, List<RenameProposals.Row> taken)
    {
        if (!model.getNetworkCommState()) return new int[0];
        try
        {
            RenameProposals asked = readBehindTheSpinner(c, true);
            // Each row's locomotive by its name as asked, so one renamed or replaced meanwhile is left
            Map<Locomotive, String> names = new HashMap<>();
            for (RenameProposals.Row r : asked.getRows()) names.put(r.loco, r.loco.getName());
            Window asking = c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
            List<Map<RenameProposals.Row, Answer>> answers = new ArrayList<>();
            // Over the window that asked, or this one once that is gone
            SwingUtilities.invokeAndWait(() -> answers.add(SyncDifferencesWindow.ask(asking != null
                && asking.isShowing() ? asking : ui.frame(), asked, only)));
            Map<RenameProposals.Row, Answer> a = answers.get(0);
            if (a == null) return CANCELED;
            if (asked.getRows().isEmpty() && !asked.hasRefusals()) model.logf("loc.ui.infoNoLocomotivesToRename");
            // Read again once anything was answered, so a row the station changed meanwhile is left; unread, the
            // locomotives alone are checked
            RenameProposals again = a.values().stream().anyMatch(x -> x != Answer.ASK)
                ? readBehindTheSpinner(c, false) : null;
            RenameProposals current = again != null ? again : asked;
            List<int[]> n = new ArrayList<>();
            SwingUtilities.invokeAndWait(() -> n.add(apply(ui, only, c, asked, current, a, names, taken)));
            return n.get(0);
        }
        catch (java.util.concurrent.CancellationException e)
        {
            return CANCELED;
        }
        catch (Exception e)
        {
            // Answers applied before a throw stay, and the sync still runs
            model.log(e);
            return new int[0];
        }
    }

    /** The station's rename proposals, read behind the spinner over c's window; quietly, null if unread, unless `log`. */
    private RenameProposals readBehindTheSpinner(Component c, boolean log) throws Exception
    {
        BusyDialog.Closer busy = BusyDialog.showUntilClosed(c instanceof Window ? (Window) c
            : SwingUtilities.getWindowAncestor(c), I18n.t("ui.busySyncingWithCS"), model::cancelSync,
            model::isSyncWaiting, I18n.t("ui.busyCancelTip"));
        try
        {
            return model.getRenameProposals(log);
        }
        finally
        {
            // Posted before the questions, so it is down before they come up
            busy.close();
        }
    }

    /**
     * Applies the answers over c, renames first, and leaves a row changed since asked; the counts pressedSync reads.
     */
    static int[] apply(Main ui, Locomotive only, Component c, RenameProposals asked, RenameProposals now,
        Map<RenameProposals.Row, Answer> answers, Map<Locomotive, String> names, List<RenameProposals.Row> taken)
    {
        ViewListener model = ui.getModel();
        // Renames the autonomy setup cannot take reject the whole sync, before anything is taken (OB-537)
        if (answers.containsValue(Answer.RENAME) && !ui.setupTakesLocomotiveEdits(c, true)) return CANCELED;
        ui.forgetUnrepaired();
        // A Keep the station no longer offers is forgotten, so nothing is left to hold back a later offer; on a partial
        // read, one with no row is kept, as its record may be what did not read
        Map<Locomotive, RenameProposals.Row> differing = new HashMap<>(), current = new HashMap<>();
        for (RenameProposals.Row r : asked.getRows()) differing.put(r.loco, r);
        for (RenameProposals.Row r : now.getRows()) current.put(r.loco, r);
        for (Locomotive l : model.getLocomotives())
        {
            RenameProposals.Row r = differing.get(l);
            if (r == null && asked.partial) continue;
            String kept = l.getDeclinedStationName();
            if (kept != null && (r == null || !kept.equals(r.stationName))) l.setDeclinedStationName(null);
            else if (kept != null && !l.isSyncIgnored()) model.logf("loc.renameKeptAsAnswered", l.getName(), kept);
            if (r == null || !Objects.equals(r.stationAddress, l.getDeclinedStationAddress()))
                l.setDeclinedStationAddress(null);
        }
        // A run begun since the read refuses every rename, said once
        boolean running = answers.containsValue(Answer.RENAME) && ui.refuseWhileAutonomyRunning(c);
        List<String> order = new ArrayList<>();
        for (String[] p : asked.getProposals()) order.add(p[0]);
        List<RenameProposals.Row> rows = new ArrayList<>(answers.keySet());
        rows.sort(Comparator.comparingInt(r -> answers.get(r) == Answer.RENAME ? order.indexOf(names.get(r.loco))
            : answers.get(r) == Answer.BOTH ? order.size() : order.size() + 1));
        // Each locomotive still under its name as asked, so one an earlier answer below takes it from is said so
        Set<Locomotive> unchanged = new HashSet<>();
        for (RenameProposals.Row r : rows)
            if (model.getLocByName(names.get(r.loco)) == r.loco) unchanged.add(r.loco);
        int[] n = {0, 0, 0, 0, 0, (int) asked.getRows().stream().filter(r -> r.byHand && (only == null
            || r.loco == only)).count()};
        for (RenameProposals.Row r : rows)
        {
            Answer a = answers.get(r);
            String name = names.get(r.loco);
            RenameProposals.Row f = current.get(r.loco);
            boolean gone = model.getLocByName(name) != r.loco;
            if (a != Answer.IGNORE) r.loco.setSyncIgnored(false);
            if (a != Answer.ASK && gone && unchanged.contains(r.loco))
            {
                model.logf("loc.syncRowAnsweredAway", name);
                continue;
            }
            if (a == Answer.ASK || gone || f == null || !Objects.equals(f.stationName, r.stationName)
                || !Objects.equals(f.stationAddress, r.stationAddress))
            {
                model.logf(a == Answer.ASK ? "loc.syncLeftToAsk" : "loc.syncRowChanged", name);
                n[4]++;
                continue;
            }
            switch (a)
            {
                case KEEP:
                    if (r.asksName()) model.logf(keptAfterNo(r.loco, r.stationName), name, r.stationName);
                    else r.loco.setDeclinedStationAddress(r.stationAddress);
                    n[2]++;
                    break;
                case IGNORE:
                    r.loco.setSyncIgnored(true);
                    model.logf("loc.syncIgnored", name);
                    n[3]++;
                    break;
                case BOTH:
                    // Its name kept, so the two at one address are not offered as a rename next time
                    boolean added = model.addStationLocomotive(f.station) != null;
                    if (added) r.loco.setDeclinedStationName(r.stationName);
                    n[added ? 0 : 4]++;
                    break;
                case ADDRESS:
                    r.loco.setDeclinedStationAddress(null);
                    r.loco.setTakenStationAddress(r.stationAddress);
                    taken.add(r);
                    break;
                default:
                    String why = running ? I18n.f("loc.renameNotApplied", name, r.stationName) : f.whyNot(true);
                    String outcome = why != null ? null : ui.renameAsTheStation(c, r);
                    if (why != null) model.log(why);
                    else model.logf(outcome, name, r.stationName);
                    n["loc.renameApplied".equals(outcome) ? 1 : "loc.renameKept".equals(outcome) ? 2 : 4]++;
            }
        }
        return n;
    }

    /** Renames r's locomotive to the station's name, through the delete question for a name held here; the log key. */
    public static String renamed(Main ui, Component c, RenameProposals.Row r)
    {
        ViewListener model = ui.getModel();
        String currentName = r.loco.getName(), newName = r.stationName;
        Locomotive l = r.loco;
        // Like the other doors into `renameLoc`, asked of both names just before it: a route may have begun meanwhile
        if (ui.refuseWhileARouteDrivesIt(c, currentName)
            || ui.refuseWhileARouteDrivesIt(c, newName)) return "loc.renameNotApplied";
        if (model.getLocByName(newName) != null) ui.locomotiveActions().deleteLocBecause(
            I18n.f("loc.ui.confirmRenameOntoLocomotive", currentName, newName), newName, c);
        if (model.getLocByName(newName) != null)
        {
            // Only a No to the delete question is kept, never a refusal the user could not answer
            int answer = ui.locomotiveActions().answered;
            return answer == JOptionPane.NO_OPTION ? keptAfterNo(l, newName)
                : answer == JOptionPane.CLOSED_OPTION ? "loc.renameClosed" : "loc.renameNotApplied";
        }
        model.renameLoc(currentName, newName);
        l.setDeclinedStationName(null);
        ui.locomotiveActions().refreshAfterEdit(java.util.Collections.singletonList(l));
        return "loc.renameApplied";
    }

    /** A rename answered No, kept on the locomotive so the same offer is not asked again; its log line's key. */
    private static String keptAfterNo(Locomotive l, String newName)
    {
        l.setDeclinedStationName(newName);
        return "loc.renameKept";
    }
}
