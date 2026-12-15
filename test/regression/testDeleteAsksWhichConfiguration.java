package regression;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.event.MenuListener;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNotSame;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;
import static regression.testTheImportDoorReadsAnOldFile.itemCalled;
import static regression.testTheImportDoorReadsAnOldFile.openTheWindow;
import support.Reflect;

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
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        final TrainControlUI[] ui = new TrainControlUI[1];

        final support.SandboxedWindow sandboxed = new support.SandboxedWindow();

        AtomicBoolean going = new AtomicBoolean(true);

        try
        {
            sandboxed.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")));

            ui[0] = sandboxed.hold(openTheWindow());

            // NOTHING LOADED, as after a configuration whose setup would not load
            final boolean[] unloaded = new boolean[1];

            SwingUtilities.invokeAndWait(() -> unloaded[0] = ui[0].autonomyLifecycle().unloadAutonomy());

            assertTrue(unloaded[0], "precondition: autonomy could not be unloaded");

            assertNull(ui[0].getActiveDiagramConfiguration(), "precondition: a configuration is still loaded");

            AutonomySession session = ui[0].getAutonomySession();

            assertNotNull(session, "precondition: the window has no autonomy session for the railway");

            String kept = session.getStore().getActiveConfiguration();

            assertNotNull(kept, "precondition: the frozen railway has no configuration");

            session.getStore().configurationFiles().createConfiguration(SPARE, kept);
            session.getStore().save();

            // THE MENU OFFERS DELETE
            final JMenu menu = theAutonomySlot(ui[0]);

            SwingUtilities.invokeAndWait(() ->
            {
                for (MenuListener listener : menu.getMenuListeners()) listener.menuSelected(null);
            });

            final JMenuItem delete = itemCalled(menu, I18n.t("autosetup.ui.menuDeleteConfiguration"));

            assertNotNull(delete, "the Autonomy menu has no Delete");

            assertTrue(delete.isEnabled(), "with nothing loaded, Delete is greyed, so a configuration that cannot be"
                + " loaded cannot be deleted (OB-319)");

            // IT ASKS WHICH
            final List<List<Object>> offered = Collections.synchronizedList(new ArrayList<List<Object>>());
            final List<String> asked = Collections.synchronizedList(new ArrayList<String>());

            answering(going, offered, asked);

            SwingUtilities.invokeLater(delete::doClick);

            for (long end = System.currentTimeMillis() + 60000; session.getStore().getConfigurationNames().contains(SPARE)
                && System.currentTimeMillis() < end; ) Thread.sleep(100);

            for (int turn = 0; turn < 6; turn++) SwingUtilities.invokeAndWait(() -> { });

            assertEquals(offered.size(), 1, "Delete did not ask once which configuration: " + asked);

            assertTrue(offered.get(0).containsAll(Arrays.asList(kept, SPARE)), "Delete's question does not offer both"
                + " configurations: " + offered.get(0));

            assertFalse(session.getStore().getConfigurationNames().contains(SPARE), "the configuration chosen was not"
                + " deleted (OB-319): " + asked);

            assertTrue(session.getStore().getConfigurationNames().contains(kept), "Delete deleted " + kept + ", which was"
                + " not the one chosen");
        }
        finally
        {
            going.set(false);

            sandboxed.close();
        }
    }

    /**
     * Answers every question until `going` is lowered: a choice from a list with the spare configuration, anything else
     * with its first button - and the choices offered and the words of each.
     */
    private static void answering(final AtomicBoolean going, final List<List<Object>> offered, final List<String> asked)
    {
        Thread answering = new Thread(() ->
        {
            java.util.Set<Object> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

            support.DialogWatch.until(going::get, 150, dialog ->
            {
                for (Component c : dialog.getContentPane().getComponents())
                {
                    if (!(c instanceof JOptionPane) || !handled.add(c)) continue;

                    final JOptionPane pane = (JOptionPane) c;

                    asked.add(String.valueOf(pane.getMessage()));

                    if (pane.getWantsInput() && pane.getSelectionValues() != null)
                    {
                        offered.add(new ArrayList<>(Arrays.asList(pane.getSelectionValues())));
                    }

                    SwingUtilities.invokeLater(() ->
                    {
                        if (pane.getWantsInput())
                        {
                            pane.setInputValue(SPARE);
                            pane.setValue(Integer.valueOf(JOptionPane.OK_OPTION));
                        }
                        else
                        {
                            Object[] options = pane.getOptions();

                            pane.setValue(options != null && options.length > 0 ? options[0]
                                : Integer.valueOf(JOptionPane.OK_OPTION));
                        }
                    });
                }
            });
        }, "delete door answerer");

        answering.setDaemon(true);
        answering.start();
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

        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the window needs a display");

        final TrainControlUI[] ui = new TrainControlUI[1];
        final support.SandboxedWindow sandboxed = new support.SandboxedWindow();
        final javax.swing.JTabbedPane[] pane = new javax.swing.JTabbedPane[1];
        final AtomicBoolean armed = new AtomicBoolean();

        // Stands for any failure in what follows the parse, after the railway has changed
        final Runnable fail = () ->
        {
            if (armed.getAndSet(false)) throw new IllegalStateException("OB-510 probe: a failure after the parse");
        };
        final javax.swing.event.ChangeListener selected = e -> fail.run();
        final java.awt.event.ContainerAdapter changed = new java.awt.event.ContainerAdapter()
        {
            @Override
            public void componentRemoved(java.awt.event.ContainerEvent e)
            {
                fail.run();
            }

            @Override
            public void componentAdded(java.awt.event.ContainerEvent e)
            {
                fail.run();
            }
        };

        try
        {
            sandboxed.hold(support.LayoutSandbox.open(support.Scenario.folderFor("live-snapshot")));

            ui[0] = sandboxed.hold(openTheWindow());

            final AutonomySession session = ui[0].getAutonomySession();
            final String running = ui[0].getActiveDiagramConfiguration();

            assertNotNull(running, "precondition: nothing is loaded on the frozen railway");

            session.getStore().configurationFiles().createConfiguration(spare, running);
            session.getStore().save();

            final Object before = ui[0].getModel().getAutoLayoutIfLoaded();

            pane[0] = (javax.swing.JTabbedPane) Reflect.get(TrainControlUI.class, ui[0], tabs);

            SwingUtilities.invokeAndWait(() ->
            {
                pane[0].setSelectedIndex(0);
                pane[0].addChangeListener(selected);
                pane[0].addContainerListener(changed);
                armed.set(true);
            });

            try
            {
                SwingUtilities.invokeAndWait(() -> ui[0].getAutonomyViewerPanel().load(spare, false));
            }
            finally
            {
                SwingUtilities.invokeAndWait(() ->
                {
                    pane[0].removeChangeListener(selected);
                    pane[0].removeContainerListener(changed);
                });
            }

            assertFalse(armed.get(), "precondition: the load never changed " + tabs + ", so nothing failed");
            assertNotSame(ui[0].getModel().getAutoLayoutIfLoaded(), before, "precondition: the railway was not replaced");
            assertEquals(ui[0].getActiveDiagramConfiguration(), spare, "a load that failed after its railway was built"
                + " left the window's record on " + running + " while the railway runs " + spare + " (OB-510)");

            assertEquals(session.getStore().getActiveConfiguration(), spare, "a load that failed after its railway was"
                + " built put the store back on " + running + " while the railway runs " + spare + ": the captions read"
                + " the other configuration's setup and the next start resumes it (OB-510)");
        }
        finally
        {
            sandboxed.close();
        }
    }

    /** Whatever stands in the menu bar's Autonomy slot. */
    private static JMenu theAutonomySlot(TrainControlUI ui) throws Exception
    {
        JMenuBar bar = (JMenuBar) Reflect.get(TrainControlUI.class, ui, "mainMenuBar");

        String heading = I18n.t("autosetup.ui.menuAutonomy");

        for (int i = 0; i < bar.getMenuCount(); i++)
        {
            JMenu menu = bar.getMenu(i);

            if (menu != null && heading.equals(menu.getText())) return menu;
        }

        throw new AssertionError("precondition: the menu bar has no Autonomy menu at all");
    }
}
