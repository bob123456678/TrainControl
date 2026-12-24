package org.traincontrol.gui.autonomy;

import java.awt.event.MouseEvent;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.TimetablePath;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.Conversion;
import org.traincontrol.util.I18n;

/**
 * The Timetable tab: repainting the table from the railway, how an entry's stations are named in it, and the entry
 * menu's doors - delete an entry, change its delay, restart the timetable and clear it - each refused while a run
 * holds the setup.
 */
public final class TimetableTab
{
    /** What the tab and its entry menu ask of the main window; documented where `TrainControlUI` implements it. */
    public interface Main
    {
        boolean aRunHoldsTheSetup();
        org.traincontrol.model.ViewListener getModel();
        org.traincontrol.automationui.AutonomySession autonomySession();
        java.util.concurrent.ExecutorService autonomyRenderer();
        java.awt.Frame frame();
        String getActiveDiagramConfiguration();
        Object getTimetableEntryAtCursor(java.awt.event.MouseEvent evt);
        int getTimetableIndexAtCursor(java.awt.event.MouseEvent evt);
        void prepareTimetableColumns();
        boolean refuseWhileARunHoldsTheSetup(java.awt.Component source);
        void repaintAutoLocListLite();
        String stationLabel(org.traincontrol.automation.Point point);
        String timetableSignature(List<TimetablePath> timeTable);
        TimetableTab timetableTab();
    }

    /** The timetable and its capture toggle, drawn by the window's form. */
    public static final class Controls
    {
        final javax.swing.JTable timetable;
        final javax.swing.JToggleButton timetableCapture;

        public Controls(javax.swing.JTable timetable, javax.swing.JToggleButton timetableCapture)
        {
            this.timetable = timetable;
            this.timetableCapture = timetableCapture;
        }
    }

    private final Main ui;
    private final Controls controls;

    /** The timetable as last drawn, so an unchanged one is not drawn again; event thread only. */
    private String lastTimetableState = "";

    public TimetableTab(Main ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
    }

    /**
     * Where a timetable entry starts or ends, as the timetable shows it: by the name it was written with where the railway cannot run it,
     * so an entry through a page left out of autonomy is listed like any other.
     */
    public String timetableStop(TimetablePath path, boolean start)
    {
        if (path.isRunnable()) return this.ui.stationLabel(start ? path.getStart() : path.getEnd());

        String name = start ? path.getStartName() : path.getEndName();

        AutonomySession session = this.ui.autonomySession();

        String base = session == null || name == null ? null : session.stations().baseNameOf(name);

        return base == null ? String.valueOf(name) : base;
    }

    public void repaintTimetable()
    {
        // Not on the EDT: getTimetableSnapshot holds the Layout monitor, which configureAndLockPath holds across its
        // per-command sleeps (half a second to two seconds a path, because locking a path has to be atomic), so taken
        // on the EDT the UI freezes for the length of someone else's switch-throwing.  The panels' worker pays that
        // wait instead, where contention for this monitor is already the design (activeLocomotives -> Layout is the
        // order the completion block establishes).  The UI callers' busy guard does not make the monitor free: three
        // hold a modal dialog between the check and the snapshot, and a dispatch started meanwhile takes it.  The
        // callers still marshal their own work through the invokeLater below.
        if (SwingUtilities.isEventDispatchThread())
        {
            this.ui.autonomyRenderer().submit(this::repaintTimetable);
            return;
        }

        // Asked, not built: every milestone's refresh runs this, and after Unload it built an empty railway
        final Layout shown = this.ui.getModel().getAutoLayoutIfLoaded();

        final List<TimetablePath> timeTable =
            shown == null ? java.util.Collections.<TimetablePath>emptyList() : shown.getTimetableSnapshot();

        SwingUtilities.invokeLater(() ->
        {
            this.ui.prepareTimetableColumns();

            // Update the data
            this.controls.timetableCapture.setSelected(shown != null && shown.isTimetableCapture());
            
            // Do nothing if what the table shows has not changed (MT-149): keyed on the text of the rows, since a
            // locomotive hashes by identity (so renaming one cannot move it out of the consists and run lists that hold
            // it) and `timeTable.hashCode()` would miss a rename.  One string per repaint of a list tens of entries
            // long.
            String showing = this.ui.timetableSignature(timeTable);

            if (showing.equals(this.lastTimetableState)) return;

            this.lastTimetableState = showing;
            
            DefaultTableModel tableModel = (DefaultTableModel) this.controls.timetable.getModel();
            tableModel.setRowCount(0);
                        
            for (TimetablePath path : timeTable)
            {
                Object[] data = {tableModel.getRowCount() + 1, path.getLoc().getName(),
                timetableStop(path, true), timetableStop(path, false),
                path.isExecuted() ? Conversion.convertSecondsToDatetime(path.getExecutionTime())
                    : I18n.f("timetable.ui.pendingStart", String.valueOf(path.getSecondsToNext() / 1000))};

                tableModel.addRow(data);
            }
        });
    }

    public void clearTimetable()
    {
        SwingUtilities.invokeLater(() -> 
        {
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;

            int dialogResult = JOptionPane.showOptionDialog(
                this.ui.frame(),
                I18n.t("timetable.ui.confirmRemoveAllEntries"),
                I18n.t("ui.dialogConfirmDeletion"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                // Default to No - this clears the whole timetable, not one entry.
                WrappingOptionPaneUI.YES_NO_OPTS[1]
            );

            // Anything but Yes: this wipes the whole captured timetable with no undo.
            if (dialogResult != JOptionPane.YES_OPTION) return;

            // ASKED AGAIN AFTER THE QUESTION, as Delete Entry asks (OB-260): it can stay open as long as the
            // operator likes, and a run may have started meanwhile
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;

            final Layout layout = this.ui.getModel().getAutoLayout();

            // UNDER THE RAILWAY'S LOCK, which capture appends under from locomotive threads - so off this thread, as every
            // door onto that lock from the window is (OB-192)
            new Thread(() ->
            {
                layout.emptyTimetable();

                SwingUtilities.invokeLater(() ->
                {
                    // AND THE TIMETABLE THE CONFIGURATION KEEPS, at once: left to the next fold, a Clear pressed
                    // while a page was out came back with the page
                    AutonomySession keeping = this.ui.autonomySession();

                    if (keeping != null && this.ui.getActiveDiagramConfiguration() != null)
                    {
                        try
                        {
                            keeping.fold().clearTheTimetable();
                        }
                        catch (java.io.IOException e)
                        {
                            this.ui.getModel().log(e);
                        }
                    }

                    this.repaintTimetable();
                    this.ui.repaintAutoLocListLite();
                });
            }, "Timetable clear").start();
        });
    }

    public void deleteTimetableEntry(MouseEvent evt)
    {
        try
        {
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;
            
            int index = this.ui.getTimetableIndexAtCursor(evt);
            
            if (index >= 0)
            {
                // THE ENTRY SHOWN, so the one removed is it or none (OB-260)
                final Object shown = this.ui.getTimetableEntryAtCursor(evt);

                int dialogResult = JOptionPane.showOptionDialog(
                    this.ui.frame(),
                    I18n.f(
                        "timetable.ui.confirmRemoveEntryContinue",
                        index + 1,
                        shown
                    ),
                    I18n.t("timetable.ui.dialogConfirmDeletion"),
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.PLAIN_MESSAGE,
                    null,
                    WrappingOptionPaneUI.YES_NO_OPTS,
                    // Index 1 is No, so Enter on this confirmation does not delete the entry, which has no undo.
                    WrappingOptionPaneUI.YES_NO_OPTS[1] // default selection = "No"
                );

                // Anything but Yes.
                if (dialogResult != JOptionPane.YES_OPTION) return;

                // ASKED AGAIN AFTER THE QUESTION (OB-260): it can stay open as long as the operator likes, and a run may
                // have started meanwhile
                if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;

                if (!(shown instanceof TimetablePath)) return;

                final Layout layout = this.ui.getModel().getAutoLayout();
                final int row = index;

                // UNDER THE RAILWAY'S LOCK, which capture appends under from locomotive threads - so off this thread, as
                // every door onto that lock from the window is (OB-192)
                new Thread(() ->
                {
                    layout.removeTimetableEntry(row, (TimetablePath) shown);

                    SwingUtilities.invokeLater(this::repaintTimetable);
                }, "Timetable entry removal").start();
            }
        }
        catch (Exception e)
        {
            this.ui.getModel().log(e);

            JOptionPane.showMessageDialog(this.ui.frame(), I18n.f("error.generic", e.getMessage()));
        }    
    }

    public void updateTimetableDelay(MouseEvent evt)
    {
        try
        {
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;
            
            TimetablePath ttp = (TimetablePath) this.ui.getTimetableEntryAtCursor(evt);

            if (ttp != null)
            {
                String input = JOptionPane.showInputDialog(
                    this.ui.frame(),
                    I18n.t("timetable.ui.enterDelaySecondsBeforeRouteExecutes"),
                    (int) (ttp.getSecondsToNext() / 1000.0)
                );

                if (input != null)
                {
                    // ASKED AGAIN AFTER THE QUESTION, as the other timetable doors ask: it can stay open as
                    // long as the operator likes, and a run started meanwhile may be waiting on this entry's delay
                    if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;

                    if (!input.trim().matches("[0-9]{1,6}"))
                    {
                        Dialogs.option(null, this.ui.frame(), I18n.f("timetable.ui.errorDelayOutOfRange", "999999"),
                            I18n.t("timetable.ui.menuChangeDelay"), JOptionPane.DEFAULT_OPTION,
                            JOptionPane.INFORMATION_MESSAGE, null, null);
                        return;
                    }

                    ttp.setSecondsToNext(Long.parseLong(input.trim()) * 1000);
                    this.repaintTimetable();
                } 
            }
        }
        catch (Exception e)
        {
            this.ui.getModel().log(e);

            JOptionPane.showMessageDialog(this.ui.frame(), I18n.f("error.generic", e.getMessage()));
        }
    }

    /**
     * Restarts timetable execution from the top
     */
    public void restartTimetable()
    {
        SwingUtilities.invokeLater(() -> 
        {
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;
            
            // Check if a reset will do anything: no entry has run
            List<TimetablePath> entries = this.ui.getModel().getAutoLayout().getTimetable();
            if (!entries.isEmpty() && entries.stream().noneMatch(TimetablePath::isExecuted))
            {
                JOptionPane.showMessageDialog(
                    this.ui.frame(),
                    I18n.t("timetable.ui.infoTimetableAlreadyReset")
                );
                return;
            }

            int dialogResult = JOptionPane.showOptionDialog(
                this.ui.frame(),
                I18n.t("timetable.ui.confirmRestartMarkEntriesUnvisited"),
                I18n.t("timetable.ui.dialogConfirmRestart"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                WrappingOptionPaneUI.YES_NO_OPTS[0]
            );

            // Anything but Yes.
            if (dialogResult != JOptionPane.YES_OPTION) return;

            // ASKED AGAIN AFTER THE QUESTION: a reset under a timetable started meanwhile would set back the
            // execution times its loop waits on
            if (this.ui.refuseWhileARunHoldsTheSetup(this.ui.frame())) return;

            this.ui.getModel().getAutoLayout().resetTimetable();
            this.repaintTimetable();
        });
    }
}
