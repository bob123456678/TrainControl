package regression;

import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JMenuItem;
import javax.swing.JTabbedPane;
import javax.swing.event.ChangeListener;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.MainWindow;
import support.Menus;
import support.Questions;
import support.SandboxedWindow;

/**
 * Autonomy > Manage > Delete asks which configuration, and is offered while none is loaded (OB-319).  Here nothing is
 * loaded - as after the refusal of a configuration whose setup cannot be used - and the configuration deleted is not
 * the one the store names as active.
 *
 * On a copy of the frozen railway, because a delete removes a file.
 *
 * @author Adam
 */
public class testDeleteAsksWhichConfiguration
{
    /** The configuration made to be deleted. */
    private static final String SPARE = "OB-319 spare";

    /**
     * With nothing loaded, Delete is offered; it asks which configuration, offering every one; and it deletes the one
     * chosen and no other (OB-319).
     *
     * MUTATION: gray Delete while nothing is loaded, or delete the configuration in use without asking, and this fails.
     */
    @Test
    public void testANotLoadedConfigurationCanBeChosenAndDeleted() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            // NOTHING LOADED, as after a configuration whose setup would not load
            assertTrue(Components.onTheEventThread(() -> ui.autonomyLifecycle().unloadAutonomy()),
                "precondition: autonomy could not be unloaded");

            assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");

            AutonomySession session = ui.getAutonomySession();

            assertNotNull(session, "precondition: the window has no autonomy session for the railway");

            String kept = session.getStore().getActiveConfiguration();

            assertNotNull(kept, "precondition: the frozen railway has no configuration");

            session.getStore().configurationFiles().createConfiguration(SPARE, kept);
            session.getStore().save();

            // THE MENU OFFERS DELETE
            JMenuItem delete = Menus.find(MainWindow.openMenu(ui, "autosetup.ui.menuAutonomy"),
                I18n.t("autosetup.ui.menuDeleteConfiguration"));

            assertNotNull(delete, "the Autonomy menu has no Delete");

            assertTrue(delete.isEnabled(), "with nothing loaded, Delete is greyed, so a configuration that cannot be"
                + " loaded cannot be deleted (OB-319)");

            // IT ASKS WHICH: the spare is chosen, and anything else asked gets its first button
            String which = I18n.t("autosetup.ui.promptWhichConfigurationToDelete");

            List<List<Object>> offered = Collections.synchronizedList(new ArrayList<>());

            try (Answering answering = Answering.start(message -> which.equals(message) ? Answering.type(SPARE) : null)
                .looking(question ->
                {
                    Object[] choices = Questions.pane(question).getSelectionValues();

                    if (choices != null) offered.add(Arrays.asList(choices));
                }))
            {
                Components.press(delete);

                Components.waitFor(() -> !session.getStore().getConfigurationNames().contains(SPARE), 60000);

                Components.settle();

                assertEquals(offered.size(), 1, "Delete did not ask once which configuration: " + answering.asked());

                assertTrue(offered.get(0).containsAll(Arrays.asList(kept, SPARE)), "Delete's question does not offer both"
                    + " configurations: " + offered.get(0));

                assertFalse(session.getStore().getConfigurationNames().contains(SPARE), "the configuration chosen was not"
                    + " deleted (OB-319): " + answering.asked());
            }

            assertTrue(session.getStore().getConfigurationNames().contains(kept), "Delete deleted " + kept + ", which was"
                + " not the one chosen");
        });
    }

    /**
     * With nothing loaded, New Configuration copies the one last in use without its trains, station settings included.
     *
     * MUTATION: in `AutonomyConfigurationsPanel.selected`, answer the configuration loaded, and the new one is empty.
     */
    @Test
    public void testANewConfigurationWithNothingLoadedCopiesTheOneLastInUse() throws Exception
    {
        SandboxedWindow.with("live-snapshot", ui ->
        {
            assertTrue(Components.onTheEventThread(() -> ui.autonomyLifecycle().unloadAutonomy()),
                "precondition: autonomy could not be unloaded");
            assertNull(ui.getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");

            AutonomySession session = ui.getAutonomySession();
            String made = "New by menu";
            String prompt = I18n.t("autosetup.ui.promptConfigurationName");

            session.getStore().configurationFiles().createConfiguration(SPARE, session.getStore().getActiveConfiguration(),
                false);

            String wanted = session.getStore().getConfiguration(SPARE).toString().replace(SPARE, made);

            assertTrue(wanted.length() > 1000, "precondition: the frozen railway's configuration has no settings: " + wanted);

            try (Answering answering = Answering.start(asked -> prompt.equals(asked) ? Answering.type(made) : null))
            {
                Components.press(Menus.find(MainWindow.openMenu(ui, "autosetup.ui.menuAutonomy"),
                    I18n.t("autosetup.ui.menuNewConfiguration")));
                Components.waitFor(() -> session.getStore().getConfigurationNames().contains(made), 60000);
                Components.settle();

                assertTrue(session.getStore().getConfigurationNames().contains(made), "New Configuration made none: "
                    + answering.asked());
            }

            assertEquals(session.getStore().getConfiguration(made).toString(), wanted,
                "the new configuration is not a copy of the one last in use");
        });
    }

    /**
     * A load that fails after the railway was replaced leaves the store on the configuration the railway now runs
     * (OB-510): the setup the captions read and the next start resumes is the one running.
     *
     * MUTATION: put the store back after every failure in `AutonomyConfigurationsPanel.loadPrepared`, and this fails.
     */
    @Test
    public void testALoadFailingAfterItsRailwayLeavesTheStoreOnIt() throws Exception
    {
        aLoadFailingAfterItsRailway("KeyboardTab");
    }

    /**
     * A load that fails after the parse but before the window has done the rest (the Auto tabs, the monitor) leaves the
     * window's record on the configuration the railway runs (OB-510): exit captures the trains into that one.
     *
     * MUTATION: in `TrainControlUI.autonomyLoadedFromDiagram`, set `activeDiagramConfiguration` after
     * `refreshAutonomyFindings` again, and the record stays on the configuration left.
     */
    @Test
    public void testALoadFailingBeforeTheTabsLeavesTheWindowsRecordOnIt() throws Exception
    {
        aLoadFailingAfterItsRailway("locCommandPanels");
    }

    /**
     * Loads a copy of the running configuration on the frozen railway with a failure thrown once as the load first
     * changes the window's tab pane `tabs` (its selection or its tabs), and claims the window and the store name the copy.
     */
    private static void aLoadFailingAfterItsRailway(String tabs) throws Exception
    {
        final String spare = "OB-510 spare";

        SandboxedWindow.with("live-snapshot", ui ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final String running = ui.getActiveDiagramConfiguration();

            assertNotNull(running, "precondition: nothing is loaded on the frozen railway");

            session.getStore().configurationFiles().createConfiguration(spare, running);
            session.getStore().save();

            final Object before = ui.getModel().getAutoLayoutIfLoaded();

            assertTrue(failsAsItChanges(MainWindow.part(ui, tabs), () -> ui.getAutonomyViewerPanel().load(spare, false)),
                "precondition: the load never changed " + tabs + ", so nothing failed");

            assertNotSame(ui.getModel().getAutoLayoutIfLoaded(), before, "precondition: the railway was not replaced");
            assertEquals(ui.getActiveDiagramConfiguration(), spare, "a load that failed after its railway was built"
                + " left the window's record on " + running + " while the railway runs " + spare + " (OB-510)");

            assertEquals(session.getStore().getActiveConfiguration(), spare, "a load that failed after its railway was"
                + " built put the store back on " + running + " while the railway runs " + spare + ": the captions read"
                + " the other configuration's setup and the next start resumes it (OB-510)");
        });
    }

    /**
     * Runs `load` with an exception thrown out of the first change it makes to this tab pane, standing for any failure
     * in what follows the parse; whether it was thrown.
     */
    private static boolean failsAsItChanges(JTabbedPane tabs, Components.Action load)
    {
        final AtomicBoolean armed = new AtomicBoolean();

        final Runnable fail = () ->
        {
            if (armed.getAndSet(false)) throw new IllegalStateException("OB-510 probe: a failure after the parse");
        };
        final ChangeListener selected = e -> fail.run();
        final ContainerAdapter changed = new ContainerAdapter()
        {
            @Override
            public void componentRemoved(ContainerEvent e)
            {
                fail.run();
            }

            @Override
            public void componentAdded(ContainerEvent e)
            {
                fail.run();
            }
        };

        Components.run(() ->
        {
            tabs.setSelectedIndex(0);
            tabs.addChangeListener(selected);
            tabs.addContainerListener(changed);
            armed.set(true);
        });

        try
        {
            Components.run(load);
        }
        finally
        {
            Components.run(() ->
            {
                tabs.removeChangeListener(selected);
                tabs.removeContainerListener(changed);
            });
        }

        return !armed.get();
    }
}
