package org.traincontrol.gui;

import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.base.Locomotive;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/** The autonomy setup's answers with the window open (FR-327): its run gate, its session, its event thread. */
final class WindowSetupHost implements AutonomySetup.Window
{
    /** What the host asks of the main window. */
    interface Main extends RunGates.Main
    {
        String whyEditingHoldsARun();
        String whyNonAtomicRoutesAreRefused();
        boolean isAutonomyBusy();
        String settingsAtRest(Object railway);
        void foldTheRailwaysSettings(Object railway, String settings);
        void rebuildRunningLayoutFromSetup(boolean sayIfDeclined, Set<String> placementsJustEdited);
        void captureRunningLayout();
        String getActiveDiagramConfiguration();
        void autonomySetupRenamed(String from, String to);
        void autonomySetupDeleted();
        void configurationsChanged();
        boolean loadConfiguration(String name);
        void repaintLayout();
        void pressIsActive(AutonomySession setup, Locomotive train, boolean active);
        AutonomySession autonomySession();
        String whyTheSetupCannotBeRead();
    }

    private final Main ui;
    private final ViewListener station;

    WindowSetupHost(Main ui, ViewListener station)
    {
        this.ui = ui;
        this.station = station;
    }

    @Override
    public String whyAnEditHoldsTheSetup()
    {
        return ui.whyEditingHoldsARun();
    }

    @Override
    public boolean running()
    {
        return ui.aRunHoldsTheSetup();
    }

    @Override
    public String whyNonAtomicRoutesAreRefused()
    {
        return ui.whyNonAtomicRoutesAreRefused();
    }

    @Override
    public boolean isLocomotive(String name)
    {
        return station.getLocByName(name) != null;
    }

    @Override
    public boolean simulating()
    {
        Layout railway = station.getAutoLayoutIfLoaded();
        return railway != null && railway.isSimulate();
    }

    @Override
    public void foldTheRailway()
    {
        // The railway is read on this thread; never on a busy event thread, where the saved settings stand (OB-192)
        if (ui.anEditorIsOpenOrOnItsWay() || SwingUtilities.isEventDispatchThread() && ui.isAutonomyBusy()) return;
        Layout railway = station.getAutoLayoutIfLoaded();
        String settings = ui.settingsAtRest(railway);
        withTheWindow(window -> window.foldTheRailwaysSettings(railway, settings));
    }

    @Override
    public void saved(Set<String> placementsEdited)
    {
        withTheWindow(window -> window.rebuildRunningLayoutFromSetup(false, placementsEdited));
    }

    @Override
    public ViewListener model()
    {
        return station;
    }

    @Override
    public void captureRunningLayout()
    {
        ui.captureRunningLayout();
    }

    @Override
    public String runningConfiguration()
    {
        return ui.getActiveDiagramConfiguration();
    }

    @Override
    public void configurationRenamed(String from, String to)
    {
        ui.autonomySetupRenamed(from, to);
    }

    @Override
    public void configurationDeleted()
    {
        ui.autonomySetupDeleted();
    }

    @Override
    public void configurationsChanged()
    {
        ui.configurationsChanged();
    }

    @Override
    public boolean load(String name, boolean imported)
    {
        if (!ui.loadConfiguration(name)) return false;
        if (imported) SwingUtilities.invokeLater(ui::repaintLayout);
        return true;
    }

    /** The window's Is Active door. */
    @Override
    public void setActive(AutonomySession s, String locomotive, boolean active)
    {
        ui.pressIsActive(s, station.getLocByName(locomotive), active);
    }

    /** On the event thread, where the window reads the session. */
    @Override
    public <T> T write(Supplier<T> task)
    {
        try
        {
            return Startup.onTheEventThread(task);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Override
    public AutonomySession session()
    {
        AutonomySession now = ui.autonomySession();
        return now != null ? now : write(() ->
        {
            AutonomySession built = ui.getAutonomySession();
            if (built == null) throw new IllegalStateException(ui.whyTheSetupCannotBeRead() != null
                ? ui.whyTheSetupCannotBeRead() : I18n.t("autosetup.ui.errorNoSetupToEdit"));
            return built;
        });
    }

    /** Runs `task` on the event thread with the window. */
    private void withTheWindow(Consumer<Main> task)
    {
        try
        {
            Startup.onTheEventThread(() ->
            {
                task.accept(ui);
                return null;
            });
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}
