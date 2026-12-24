package regression;

import java.awt.Component;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPopupMenu;
import javax.swing.JSlider;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.autonomy.AutonomyConfigurationsPanel;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.AutonomyMenu;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.Components.Action;
import support.EditorWindow;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.ProgramConstants;
import support.Reflect;
import support.RunningRoute;
import support.SandboxedWindow;
import support.StationDoors;

/**
 * No setup edit is made while a route runs with autonomy idle, at any door that refuses one while autonomy is busy
 * (Adam: "There should be no setup edit possible during a run").  One question, `ViewListener.somethingIsRunning`
 * (FR-129), and each door keeps its own way of refusing.  On the live snapshot's window, with a route marked running as
 * `MarklinRoute.execRoute` marks it, so nothing is sent; each door is asked again at rest, where it does not refuse.
 *
 * @author Adam
 */
public class testNoSetupEditWhileARouteRuns
{
    /** The sentence a door that named only autonomy now shows while something else runs. */
    private static final String ANY_RUN = "ui.main.tooltip.placeAtHomesWhileRunning";

    /** What a door that edits the setup refuses with, autonomy or a route alike. */
    private static final String NO_EDITS = "ui.main.errorNoEditsWhileRunning";

    /** What a door that must wait for the run (a load, Unload, Export) refuses with. */
    private static final String WAIT = "autolayout.ui.errorWaitForActiveLocomotivesToStop";

    /**
     * The track diagram's right-click menu leaves out Place, Remove, the Facing menu and Autonomy Setup while a route
     * runs, and offers them at rest - Start Autonomy, Is Active and Edit Locomotive, which are not setup edits, both times.
     * Is Active then pauses the train alone, as its Auto tab card's button does, and the setup stays as it was (FR-187).
     *
     * MUTATION: ask `isAutonomyBusy` alone for any of them again, or leave Is Active off while a run holds the setup,
     * and this fails naming it.
     */
    @Test
    public void testTheDiagramsMenuOffersNoSetupEditWhileARouteRuns() throws Exception
    {
        onTheWindow(ui ->
        {
            final Point standing = aStandingTrain(ui);
            final TileKey square = ui.getAutonomySession().getStationIndex().squareOf(standing.getName());
            final String train = standing.getCurrentLocomotive().getName();
            final String active = makeAnotherTrainActive(ui, train);

            final JPopupMenu facing = new JPopupMenu();

            Components.run(() -> ui.addAutonomyFacingItems(facing, square));

            Map<String, String> setupItems = new LinkedHashMap<>();

            setupItems.put("Place", I18n.f("layout.ui.menuPlaceLocomotive", active));
            setupItems.put("Remove", I18n.f("layout.ui.menuRemoveLocomotive", train));
            // Segment Length and the rest of the setup, one level down
            setupItems.put("Autonomy Setup", I18n.t("autosetup.ui.menuAutonomySetup"));

            // Change Direction and the other items about the train (FR-181)
            for (int i = 0; i < facing.getComponentCount(); i++)
            {
                setupItems.put("Facing " + i, ((JMenuItem) facing.getComponent(i)).getText());
            }

            String start = I18n.t("autolayout.ui.menuSimulateAutonomy");

            List<String> rest = texts(diagramMenu(ui, square, standing));

            for (Map.Entry<String, String> item : setupItems.entrySet())
            {
                assertTrue(rest.contains(item.getValue()), "precondition: the right-click menu on " + square + " has no "
                    + item.getKey() + " at rest: " + rest);
            }

            assertTrue(rest.contains(start), "precondition: the right-click menu offers no Start Autonomy at rest: " + rest);

            final List<String> running = new ArrayList<>();

            final String before = ui.getAutonomySession().edits().snapshotSetup().toString();

            whileARouteRuns(ui, () ->
            {
                JPopupMenu menu = diagramMenu(ui, square, standing);

                running.addAll(texts(menu));

                // Is Active pauses the train alone while a route runs, as its Auto tab card does (FR-187)
                JMenuItem tick = Menus.find(menu, I18n.f("autolayout.ui.menuLocomotiveActive", train));

                assertNotNull(tick, "no Is Active while a route runs: " + running);

                Components.run(tick::doClick);

                Components.drain(2);
            });

            try
            {
                assertTrue(standing.getCurrentLocomotive().isAutonomyPaused(), "unticking Is Active while a route runs"
                    + " did not pause the train");

                assertEquals(ui.getAutonomySession().edits().snapshotSetup().toString(), before, "Is Active while a route runs"
                    + " edited the setup");
            }
            finally
            {
                standing.getCurrentLocomotive().setAutonomyPaused(false);
            }

            for (Map.Entry<String, String> item : setupItems.entrySet())
            {
                assertFalse(running.contains(item.getValue()), "the right-click menu on " + square + " offers "
                    + item.getKey() + " while a route runs - Adam: \"There should be no setup edit possible during a"
                    + " run\": " + running);
            }

            assertTrue(running.contains(start), "the right-click menu left out Start Autonomy while a route runs, which is"
                + " not a setup edit: " + running);

            // What a route leaves on the menu is no edit of the setup: the window, read-only
            assertTrue(running.contains(I18n.t("autosetup.ui.menuStationSettings")), "no read-only Station Settings while a"
                + " route runs: " + running);

            // And Edit Locomotive, whose Save refuses the setup's part during a run (Adam: "there should always be an
            // edit loc")
            assertTrue(running.contains(I18n.f("autolayout.ui.menuEditLocomotive", train)), "no Edit Locomotive while a"
                + " route runs: " + running);
        });
    }

    /**
     * Items the diagram offered at rest refuse when clicked once a route runs, and say why - Place, Remove, and a setup
     * item - and the setup item works at rest.
     *
     * MUTATION: take the refusal out of `DiagramTrainKeys.place` or `takeOff`, or let the setup gate ask autonomy alone,
     * and this fails naming it.
     */
    @Test
    public void testItemsOfferedAtRestRefuseOnceARouteRuns() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Point standing = aStandingTrain(ui);
            final TileKey square = session.getStationIndex().squareOf(standing.getName());
            final String train = standing.getCurrentLocomotive().getName();
            final String active = makeAnotherTrainActive(ui, train);

            final JPopupMenu diagram = diagramMenu(ui, square, standing);
            final JPopupMenu[] deep = new JPopupMenu[1];

            final JMenuItem place = Menus.find(diagram, I18n.f("layout.ui.menuPlaceLocomotive", active));
            final JMenuItem remove = Menus.find(diagram, I18n.f("layout.ui.menuRemoveLocomotive", train));

            assertTrue(place != null && remove != null, "precondition: the menu on " + square + " lacks Place or Remove");

            // A SETUP CONTROL THAT IS LIVE AT REST: whether autonomy may choose a station, on the first with its window
            TileKey other = null;

            List<TileKey> stations = new ArrayList<>();

            for (TileKey key : session.getStore().getNamedTiles())
            {
                if (session.getStore().isStation(key)) stations.add(key);
            }

            stations.sort(java.util.Comparator.comparing(TileKey::toString));

            for (TileKey candidate : stations)
            {
                Components.run(() -> deep[0] = ui.buildAutonomyTileMenu(candidate));

                if (other == null && deep[0] != null) other = candidate;
            }

            assertNotNull(other, "precondition: no station has Station Settings");

            final TileKey chosen = other;

            Components.run(() -> Components.withText(ui.buildAutonomyTileMenu(chosen),
                I18n.t("autosetup.ui.menuStationSettings")).doClick());

            final StationSettingsWindow settings =
                StationDoors.showing(StationSettingsWindow.class);

            assertNotNull(settings, "precondition: Station Settings did not open");

            final AbstractButton choose = StationDoors.part(settings, "station.fullAutonomy",
                AbstractButton.class);

            final Layout railway = ui.getModel().getAutoLayout();
            final org.traincontrol.base.Locomotive placing = ui.getModel().getLocByName(active);
            final Point wasAt = railway.getLocomotiveLocation(placing);
            final String setupBefore = session.stations().isAutoDestination(chosen) + " " + setupOf(session, chosen);
            final String refusal = I18n.t(NO_EDITS);

            heard.start();

            whileARouteRuns(ui, () ->
            {
                Object[][] clicks = {{"Place", place}, {"Remove", remove}};

                for (Object[] click : clicks)
                {
                    final JMenuItem item = (JMenuItem) click[1];

                    List<String> said = heard.by(item::doClick);

                    assertTrue(said.contains(refusal), click[0] + ", offered at rest and clicked while a route runs, did"
                        + " not say why it did nothing: " + said);
                }

                // A window opened at rest, in the second before it notices the route
                List<String> said = heard.by(() -> StationDoors.fireThoughGrayed(choose));

                assertTrue(said.contains(refusal), "Station Settings' control, offered at rest and"
                    + " pressed while a route runs, did not say why it did nothing: " + said);

                assertEquals(railway.getLocomotiveLocation(placing), wasAt, "Place, clicked while a route runs, moved "
                    + active);

                assertEquals(railway.getLocomotiveLocation(standing.getCurrentLocomotive() == null
                    ? ui.getModel().getLocByName(train) : standing.getCurrentLocomotive()), standing, "Remove, clicked"
                    + " while a route runs, took " + train + " off " + square);

                assertEquals(session.stations().isAutoDestination(chosen) + " " + setupOf(session, chosen), setupBefore, "a setup"
                    + " item, clicked while a route runs, wrote the setup of " + chosen);
            });

            // AT REST, the control does what it says
            Components.run(settings::toFront);

            assertTrue(Components.waitFor(() -> choose.isEnabled(), 5000), "the control stayed gray after the route");

            List<String> said = heard.by(choose::doClick);

            assertFalse(said.contains(refusal), "a setup item refused at rest: " + said);

            assertNotEquals(session.stations().isAutoDestination(chosen) + " " + setupOf(session, chosen), setupBefore,
                "precondition: the setup item wrote nothing at rest, so its refusal while a route runs shows nothing");
        });
    }

    /**
     * Delete, Control+X and Control+V over a station on the diagram move nothing while a route runs, and say why in the
     * dialog the right-click Remove shows (FR-331); at rest Delete takes the train off.
     *
     * MUTATION: let the diagram's keys ask `isAutonomyBusy` alone again, or refuse by a log line again, and this fails.
     */
    @Test
    public void testTheDiagramsKeysWaitForARoute() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final Point standing = aStandingTrain(ui);
            final TileKey square = ui.getAutonomySession().getStationIndex().squareOf(standing.getName());
            final org.traincontrol.base.Locomotive train = standing.getCurrentLocomotive();
            final Layout railway = ui.getModel().getAutoLayout();

            heard.start();

            whileARouteRuns(ui, () ->
            {
                Object[][] keys = {{"Delete", KeyEvent.VK_DELETE, false},
                    {"Control+X", KeyEvent.VK_X, true}, {"Control+V", KeyEvent.VK_V, true}};

                for (Object[] key : keys)
                {
                    final Object[] taken = new Object[1];

                    List<String> said = heard.during(() -> taken[0] = MainWindow.keyOver(ui, square, (Integer) key[1],
                        (Boolean) key[2]));

                    assertEquals(taken[0], Boolean.TRUE, "precondition: " + key[0] + " over " + square + " was not taken");

                    assertEquals(railway.getLocomotiveLocation(train), standing, key[0] + " over " + square + " moved "
                        + train.getName() + " while a route runs");

                    assertTrue(said.contains(I18n.t(NO_EDITS)), key[0] + " over " + square
                        + ", refused while a route runs, did not say why in a dialog: " + said);
                }
            });

            MainWindow.keyOver(ui, square, KeyEvent.VK_DELETE, false);

            Components.drain(6);

            assertNull(railway.getLocomotiveLocation(train), "precondition: Delete over " + square + " left "
                + train.getName() + " there at rest");
        });
    }

    /**
     * Neither editor opens while a route runs - the Edit door says why, and Open Full Editor is grayed with it - and the
     * track editor's Autonomy tab and its Save refuse; at rest the autonomy editor may open and the tab is live.
     *
     * MUTATION: let `whyAutonomyEditorCannotOpen`, `openLayoutEditor`, the editor's mode tab or its Save ask autonomy
     * alone again, and this fails naming it.
     */
    @Test
    public void testTheEditorsWaitForARoute() throws Exception
    {
        final LayoutEditor[] editor = new LayoutEditor[1];

        pressingDoors((ui, heard) ->
        {
            final String refusal = I18n.t(NO_EDITS);
            final LayoutDiagram page = ui.getModel().getLayout("1 - Main");

            assertNotNull(page, "precondition: no page 1 - Main");

            assertNull(ui.editorWindows().whyAutonomyEditorCannotOpen(), "precondition: the autonomy editor may not open at rest");

            assertTrue(modeTab(ui, page, editor).isEnabled(), "precondition: the track editor's Autonomy tab is greyed"
                + " at rest");

            closeTheProbe(editor);

            heard.start();

            whileARouteRuns(ui, () ->
            {
                assertEquals(ui.editorWindows().whyAutonomyEditorCannotOpen(), NO_EDITS, "the autonomy"
                    + " editor may open while a route runs, and Open Full Editor is live");

                for (final Boolean autonomy : new Boolean[] {Boolean.TRUE, Boolean.FALSE})
                {
                    List<String> said = heard.by(() -> ui.openLayoutEditor(null, autonomy, null));

                    assertFalse(ui.editorWindows().isLayoutEditorOpen(), "the " + (autonomy ? "autonomy" : "track") + " editor opened"
                        + " while a route runs");

                    assertTrue(said.contains(refusal), "the Edit door for the "
                        + (autonomy ? "autonomy" : "track") + " editor did not say why it stays shut while a route runs: "
                        + said);
                }

                AbstractButton tab = modeTab(ui, page, editor);

                assertFalse(tab.isEnabled(), "the track editor's Autonomy tab is live while a route runs");

                assertTrue(String.valueOf(tab.getToolTipText()).contains(I18n.t(NO_EDITS)), "the track editor's Autonomy tab,"
                    + " greyed while a route runs, does not say why: " + tab.getToolTipText());

                List<String> said = heard.by(() -> pressSave(editor[0]));

                assertTrue(said.contains(refusal), "the track editor's Save did not refuse while a"
                    + " route runs: " + said);
            });
        }, ui -> closeTheProbe(editor));
    }

    /**
     * The Autonomy and Layout menus gray what changes the setup or the diagram while a route runs, saying a route is one
     * reason, and give it back at rest.
     *
     * MUTATION: let either menu's guard ask autonomy alone again, and this fails.
     */
    @Test
    public void testTheMenusAreGreyedWhileARouteRuns() throws Exception
    {
        String[] layoutItems = {"chooseLocalDataFolderMenuItem", "modifyLocalLayoutMenu"};

        String[] autonomyItems = {I18n.t("autosetup.ui.btnManage"), I18n.t("autosetup.ui.btnExcludePage")};

        onTheWindow(ui ->
        {
            String why = I18n.t(NO_EDITS);

            Map<String, JMenuItem> autonomyAtRest = autonomyMenuItems(ui);
            Map<String, Object[]> layoutAtRest = layoutMenuAsOpened(ui, layoutItems);

            for (String name : autonomyItems)
            {
                assertTrue(autonomyAtRest.get(name) != null && autonomyAtRest.get(name).isEnabled(), "precondition: "
                    + name + " is greyed or missing on the Autonomy menu at rest");
            }

            for (String name : layoutItems)
            {
                assertTrue((Boolean) layoutAtRest.get(name)[0], "precondition: " + name + " is greyed at rest");
            }

            whileARouteRuns(ui, () ->
            {
                Map<String, JMenuItem> autonomy = autonomyMenuItems(ui);

                for (String name : autonomyItems)
                {
                    assertFalse(autonomy.get(name).isEnabled(), name + " is live on the Autonomy menu while a route runs");

                    assertTrue(String.valueOf(autonomy.get(name).getToolTipText()).contains(why), name + ", greyed"
                        + " while a route runs, does not say a route is why: " + autonomy.get(name).getToolTipText());
                }

                Map<String, Object[]> layout = layoutMenuAsOpened(ui, layoutItems);

                for (String name : layoutItems)
                {
                    assertFalse((Boolean) layout.get(name)[0], name + " is live on the Layout menu while a route runs");

                    assertTrue(String.valueOf(layout.get(name)[1]).contains(why), name + ", greyed while a route runs,"
                        + " does not say a route is why: " + layout.get(name)[1]);
                }
            });

            Map<String, JMenuItem> autonomyAfter = autonomyMenuItems(ui);
            Map<String, Object[]> layoutAfter = layoutMenuAsOpened(ui, layoutItems);

            for (String name : autonomyItems)
            {
                assertTrue(autonomyAfter.get(name).isEnabled(), name + " stayed greyed once the route stopped");
            }

            for (String name : layoutItems)
            {
                assertEquals(layoutAfter.get(name)[0], layoutAtRest.get(name)[0], name + " did not come back once the"
                    + " route stopped");

                assertEquals(layoutAfter.get(name)[1], layoutAtRest.get(name)[1], name + " kept the run's tooltip once"
                    + " the route stopped");
            }
        });
    }

    /**
     * A control grayed because a run holds the setup says, as its tooltip, the sentence its own door gives when driven
     * (Adam: "make tooltips match"): the track editor's Autonomy tab, the timetable's right-click menu, the Layout and
     * Autonomy menus, and the Auto tab's settings.
     *
     * MUTATION: give any of them another sentence again (a key of its own in place of
     * `RunGates.whyARunHoldingTheSetupRefuses`, or the wait sentence on a setting), and this fails naming the control.
     */
    @Test
    public void testAGreyedControlSaysWhatItsDoorSays() throws Exception
    {
        final Heard heard = new Heard();
        final LayoutEditor[] editor = new LayoutEditor[1];

        // THE POWER ON, so Execute Timetable's press reaches its own refusal
        SandboxedWindow.onAPoweredWindow(ui ->
        {
            final LayoutDiagram page = ui.getModel().getLayout("1 - Main");
            final AutonomyConfigurationsPanel panel = ui.getAutonomyViewerPanel();
            final String edits = I18n.t(NO_EDITS);

            assertNotNull(page, "precondition: no page 1 - Main");

            Map<String, JMenuItem> atRest = autonomyMenuItems(ui);

            final JMenuItem tick = ((JMenu) atRest.get(I18n.t("autosetup.ui.btnExcludePage"))).getItem(0);
            final JMenuItem editPage = ((JMenu) atRest.get(I18n.t("autosetup.ui.menuEditAutonomy"))).getItem(0);

            heard.start();

            for (final boolean autonomy : new boolean[] {true, false})
            {
                final String state = autonomy ? "autonomy busy" : "a route running";

                whileSomethingRuns(ui, autonomy, () ->
                {
                    if (autonomy) refreshWhatWaits(ui);

                    // THE TRACK EDITOR'S AUTONOMY TAB, whose door is the editor's Save
                    AbstractButton tab = modeTab(ui, page, editor);

                    assertFalse(tab.isEnabled(), "the track editor's Autonomy tab is live with " + state);

                    saysWhatItsDoorSays(heard, "the track editor's Autonomy tab, with " + state, tab.getToolTipText(),
                        () -> pressSave(editor[0]));

                    closeTheProbe(editor);

                    List<JMenuItem> timetable = timetableMenuItems(ui);

                    List<Action> timetableDoors = new ArrayList<>();

                    timetableDoors.add(() -> ui.timetableTab().updateTimetableDelay(null));
                    timetableDoors.add(() -> ui.timetableTab().deleteTimetableEntry(null));
                    timetableDoors.add(ui.timetableTab()::restartTimetable);
                    timetableDoors.add(ui.timetableTab()::clearTimetable);

                    assertEquals(timetable.size(), timetableDoors.size(), "the timetable's menu changed its items");

                    for (int i = 0; i < timetable.size(); i++)
                    {
                        assertFalse(timetable.get(i).isEnabled(), timetable.get(i).getText() + " is live with " + state);

                        saysWhatItsDoorSays(heard, "the timetable's " + timetable.get(i).getText() + ", with " + state,
                            timetable.get(i).getToolTipText(), timetableDoors.get(i));
                    }

                    Map<String, Action> layoutDoors = new LinkedHashMap<>();

                    layoutDoors.put("chooseLocalDataFolderMenuItem", () -> MainWindow.press(ui, "chooseLocalDataFolderMenuItemActionPerformed"));
                    layoutDoors.put("modifyLocalLayoutMenu", () -> renameThroughTheFile(ui, "renamed"));
                    layoutDoors.put("initializeLocalLayoutMenuItem", () -> MainWindow.press(ui, "initializeLocalLayoutMenuItemActionPerformed"));
                    layoutDoors.put("switchCSLayoutMenuItem", () -> MainWindow.press(ui, "switchCSLayoutMenuItemActionPerformed"));

                    Map<String, Object[]> layout = layoutMenuAsOpened(ui, layoutDoors.keySet().toArray(new String[0])
                        );

                    for (Map.Entry<String, Action> door : layoutDoors.entrySet())
                    {
                        assertFalse((Boolean) layout.get(door.getKey())[0], door.getKey() + " is live with " + state);

                        saysWhatItsDoorSays(heard, "the Layout menu's " + door.getKey() + ", with " + state,
                            layout.get(door.getKey())[1], door.getValue());
                    }

                    // Download Central Station Layout has no refusal of its own: it says what the rest of the menu says
                    assertTrue(String.valueOf(layoutMenuAsOpened(ui, new String[] {"downloadCSLayoutMenuItem"})
                        .get("downloadCSLayoutMenuItem")[1]).contains(edits), "the Layout menu's Download Central Station"
                        + " Layout, with " + state + ", does not say what the rest of the menu says");

                    Map<String, JMenuItem> autonomyMenu = autonomyMenuItems(ui);

                    Map<String, Action> autonomyDoors = new LinkedHashMap<>();

                    autonomyDoors.put(I18n.t("autosetup.ui.btnManage"), panel::rename);
                    autonomyDoors.put(I18n.t("autosetup.ui.btnExcludePage"), tick::doClick);
                    autonomyDoors.put(I18n.t("autosetup.ui.menuEditAutonomy"), editPage::doClick);

                    for (Map.Entry<String, Action> door : autonomyDoors.entrySet())
                    {
                        JMenuItem item = autonomyMenu.get(door.getKey());

                        assertFalse(item.isEnabled(), door.getKey() + " is live on the Autonomy menu with " + state);

                        saysWhatItsDoorSays(heard, "the Autonomy menu's " + door.getKey() + ", with " + state,
                            item.getToolTipText(), door.getValue());
                    }

                    // THE AUTO TAB'S SETTINGS, grayed only while autonomy is busy: each setting refuses as an edit, and
                    // Execute Timetable, which sends trains, says to wait
                    if (autonomy)
                    {
                        for (String name : new String[] {"minDelay", "maxDelay", "maxLocInactiveSeconds", "defaultLocSpeed",
                            "preArrivalSpeedReduction", "maxActiveTrains", "maximumLatency", "atomicRoutes",
                            "turnOffFunctionsOnArrival", "turnOnFunctionsOnDeparture", "toggleSpecifiedRoutes",
                            "autoRouteList", "algorithmType", "timetableCapture", "executeTimetable"})
                        {
                            javax.swing.JComponent control = MainWindow.control(ui, name);

                            assertFalse(control.isEnabled(), "the Auto tab's " + name + " is live with " + state);

                            Action door;

                            if ("algorithmType".equals(name))
                            {
                                door = () ->
                                {
                                    JComboBox<?> rules = (JComboBox<?>) control;

                                    rules.setSelectedIndex((rules.getSelectedIndex() + 1) % rules.getItemCount());
                                };
                            }
                            else if ("timetableCapture".equals(name) || "executeTimetable".equals(name))
                            {
                                door = () -> MainWindow.press(ui, name + "ActionPerformed");
                            }
                            else
                            {
                                door = () -> MainWindow.call(ui, name + "MouseReleased", (Object) null);
                            }

                            saysWhatItsDoorSays(heard, "the Auto tab's " + name + ", with " + state,
                                control.getToolTipText(), door);

                            refreshWhatWaits(ui);
                        }
                    }
                });

                if (autonomy) refreshWhatWaits(ui);
            }
        }, ui ->
        {
            heard.stop();

            closeTheProbe(editor);

            takeTheProbeAway(ui);
        });
    }

    /** The window's `refreshWhatWaitsForTheTrains`, on the event thread. */
    private static void refreshWhatWaits(final TrainControlUI ui) throws Exception
    {
        Components.run(() -> ui.refreshWhatWaitsForTheTrains());
    }

    /** Drives a grayed control's door and asserts its tooltip holds the one sentence the door said. */
    private static void saysWhatItsDoorSays(Heard heard, String control, Object tooltip, Action door)
        throws Exception
    {
        List<String> said = heard.by(door);

        assertEquals(said.size(), 1, control + ", driven through its door, did not refuse with one sentence: " + said);

        assertTrue(String.valueOf(tooltip).contains(said.get(0)), control + " is greyed with a tooltip that is not what"
            + " its door says.  Tooltip: " + tooltip + "  Door: " + said.get(0));
    }

    /**
     * The configuration doors (Import, Delete Everything, a page ticked out, the page doors) refuse while a route runs,
     * saying why before anything is asked, and none of them changes the setup or the pages (OB-370); at rest they ask
     * their own questions.  Each says "Edits are not allowed while autonomy or routes are running."
     *
     * MUTATION: let any of them ask autonomy alone again, and this fails naming it; so does
     * `RunGates.refuseWhileARunHoldsTheSetup` giving a door another sentence.
     */
    @Test
    public void testTheSetupAndPageDoorsWaitForARoute() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final AutonomyConfigurationsPanel panel = ui.getAutonomyViewerPanel();
            final String refusal = I18n.t(NO_EDITS);
            final String anyRun = I18n.t(ANY_RUN);
            final String noEdits = I18n.t(NO_EDITS);

            JMenuItem pages = autonomyMenuItems(ui).get(I18n.t("autosetup.ui.btnExcludePage"));

            assertTrue(pages instanceof JMenu && ((JMenu) pages).getItemCount() > 0,
                "precondition: the Autonomy menu has no page to tick");

            final JMenuItem tick = ((JMenu) pages).getItem(0);

            Map<String, Object[]> doors = new LinkedHashMap<>();

            doors.put("Autonomy: newConfiguration", new Object[] {refusal, (Action) panel::newConfiguration});
            doors.put("Autonomy: saveAs", new Object[] {refusal, (Action) panel::saveAs});
            doors.put("Autonomy: rename", new Object[] {refusal, (Action) panel::rename});
            doors.put("Autonomy: initialize", new Object[] {refusal, (Action) panel::initialize});
            doors.put("Autonomy: delete", new Object[] {refusal, (Action) panel::delete});
            doors.put("Autonomy: Import", new Object[] {noEdits, (Action) panel::importConfiguration});
            doors.put("Autonomy: Delete Everything", new Object[] {refusal, (Action) () -> deleteEverything(ui)});
            doors.put("Autonomy: a page's tick", new Object[] {refusal, (Action) tick::doClick});
            // The Layouts menu's items, clicked in the menu as opened at rest: during a run it grays them.
            final JMenu layouts = MainWindow.menu(ui, "ui.main.toolbar.layouts");

            // Duplicate, Combine and Delete sit in the Manage Pages submenu FR-146 hid, so these clicks reach no door
            // a user has; the editor's own page items are claimed in ui.testTheLayoutEditorManagesPages.
            for (String item : LAYOUT_ITEMS)
            {
                final JMenuItem door = Menus.find(layouts, I18n.t(item));

                assertNotNull(door, "precondition: the Layouts menu has no " + I18n.t(item));

                doors.put("Layout: " + I18n.t(item), new Object[] {noEdits, (Action) () ->
                {
                    MenuSelectionManager.defaultManager().clearSelectedPath();

                    door.doClick(0);
                }});
            }

            // Rename by its door: its item, like Add Blank Page's, asks the new name before it refuses.
            doors.put("Layout: Rename Page", new Object[] {noEdits, (Action) () -> renameThroughTheFile(ui, "renamed while a route runs")});

            // By its door: the item is live only while a Central Station is connected, and no test connects one.
            doors.put("Layout: Switch to the Central Station's Layout", new Object[] {noEdits, (Action) () -> MainWindow.press(ui, "switchCSLayoutMenuItemActionPerformed")});

            Mouse.click(layouts);
            Mouse.closeMenus();

            final String configurations = String.valueOf(session.getStore().getConfigurationNames()) + " "
                + session.getStore().getActiveConfiguration() + " " + session.getStore().getExcludedPages();

            final List<String> pagesBefore = new ArrayList<>(ui.getModel().getLayoutList());

            heard.start();

            whileARouteRuns(ui, () ->
            {
                for (Map.Entry<String, Object[]> door : doors.entrySet())
                {
                    List<String> said = heard.by((Action) door.getValue()[1]);

                    assertEquals(said, Collections.singletonList((String) door.getValue()[0]), door.getKey()
                        + " did not refuse, before asking anything, while a route runs - Adam: \"There should be no"
                        + " setup edit possible during a run\"");
                }

                assertEquals(String.valueOf(session.getStore().getConfigurationNames()) + " "
                    + session.getStore().getActiveConfiguration() + " " + session.getStore().getExcludedPages(),
                    configurations, "a door changed the configurations or the pages autonomy uses while a route runs");

                assertEquals(new ArrayList<>(ui.getModel().getLayoutList()), pagesBefore, "a page door changed the pages"
                    + " while a route runs");
            });

            // AT REST, the doors that only ask first ask - answered No or Cancel by the answering thread
            for (String name : new String[] {"Autonomy: saveAs", "Autonomy: rename", "Layout: "
                + I18n.t("ui.main.toolbar.deleteCurrentPage")})
            {
                List<String> said = heard.by((Action) doors.get(name)[1]);

                assertFalse(said.contains(refusal) || said.contains(anyRun) || said.contains(noEdits), name + " refused at"
                    + " rest: " + said);

                assertFalse(said.isEmpty(), "precondition: " + name + " asked nothing at rest");
            }
        });
    }

    /**
     * The autonomy editor's gestures write nothing once a route runs, and say why on the message strip: an arrow click,
     * the One-Way tool's two clicks, the shortcuts over a square (Control+H, S, E, N and B), dragging a station's
     * label, and the page's Leave Out box.  The editor is opened at rest, as the Edit door allows.
     *
     * MUTATION: take `heldByARun` out of `tileClicked`, of one of the five shortcuts, of `moveCaption` or of
     * `setPageExcluded`, and this fails naming the gesture.
     */
    @Test
    public void testTheEditorsGesturesWaitForARoute() throws Exception
    {
        final LayoutEditor[] editor = new LayoutEditor[1];

        pressingDoors((ui, heard) ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final LayoutDiagram page = ui.getModel().getLayout("1 - Main");
            final String refusal = I18n.t(NO_EDITS);

            assertNotNull(page, "precondition: no page 1 - Main");

            Components.run(() ->
            {
                editor[0] = new LayoutEditor(page, 30, ui, 0);

                editor[0].render();

                editor[0].setAutonomyMode(session);
            });

            Components.drain(6);

            final AutonomyEditorPanel panel = AutonomyEditorPanel.of(editor[0]);

            assertNotNull(panel, "precondition: the editor did not open in autonomy mode");

            final TileKey[] run = aRunThroughOneSquare(session, page.getName());
            final TileKey square = run[1];

            final TileKey station = aStationOn(session, page.getName());
            final TileKey[] drag = aLabelThatMoves(session, panel, page);

            final JSONObject before = session.edits().snapshotSetup();

            final AbstractButton oneWay = AutonomyPanel.part(panel, "oneWayButton");
            final AbstractButton exclude = AutonomyPanel.part(panel, "excludePage");

            heard.start();

            whileARouteRuns(ui, () ->
            {
                String said = saidBy(panel, () -> panel.tileClicked(square, page.getComponent(square.getX(), square.getY()),
                    false));

                assertTrue(session.edits().snapshotSetup().similar(before), "a left click on " + square + " in the autonomy editor"
                    + " changed the setup while a route runs");

                assertTrue(said.contains(refusal), "the arrow click, while a route runs, did not say why on the message"
                    + " strip: " + said);

                // THE ONE-WAY TOOL'S TWO CLICKS, its question answered with the first way round
                Components.run(() -> oneWay.doClick());

                heard.pickFirstOption(true);

                for (final TileKey end : new TileKey[] {run[0], run[2]})
                {
                    said = saidBy(panel, () -> panel.tileClicked(end, page.getComponent(end.getX(), end.getY()), false));
                }

                heard.pickFirstOption(false);

                assertTrue(session.edits().snapshotSetup().similar(before), "the One-Way tool, used in the autonomy editor while a"
                    + " route runs, changed the setup");

                assertTrue(said.contains(refusal), "the One-Way tool, while a route runs, did not say why on the message"
                    + " strip: " + said);

                Map<String, Action> keys = new LinkedHashMap<>();

                keys.put("Control+H", () -> panel.promptHomeFor(station));
                keys.put("Control+S", () -> panel.promptNameFor(station));
                keys.put("Control+E", () -> panel.promptLengthFor(station));
                keys.put("Control+N", () -> panel.showStationNameFor(station));
                keys.put("Control+B", () -> panel.promptMaxTrainLengthFor(station));

                for (Map.Entry<String, Action> key : keys.entrySet())
                {
                    said = saidBy(panel, key.getValue());

                    assertTrue(said.contains(refusal), key.getKey() + " over " + station + ", while a route runs, did not"
                        + " say why on the message strip: " + said);

                    assertTrue(session.edits().snapshotSetup().similar(before), key.getKey() + " over " + station + " changed the"
                        + " setup while a route runs");
                }

                final boolean[] moved = new boolean[1];

                said = saidBy(panel, () -> moved[0] = panel.moveCaption(drag[0], drag[1],
                    page.getComponent(drag[1].getX(), drag[1].getY())));

                assertFalse(moved[0], "a station's label was dragged to another square while a route runs");

                assertTrue(said.contains(refusal), "dragging a label, while a route runs, did not say why on the message"
                    + " strip: " + said);

                assertTrue(session.edits().snapshotSetup().similar(before), "dragging a label changed the setup while a route runs");

                said = saidBy(panel, exclude::doClick);

                assertTrue(said.contains(refusal), "the Leave This Page Out box, while a route runs, did not say why on the"
                    + " message strip: " + said);

                assertFalse(exclude.isSelected(), "the Leave This Page"
                    + " Out box stays ticked though the setup was not changed");

                assertTrue(session.edits().snapshotSetup().similar(before), "the Leave This Page Out box changed the setup while a"
                    + " route runs");
            });

            // AT REST the arrow click writes, so its refusal above hides something
            Components.run(() -> oneWay.doClick());

            Components.run(() -> panel.tileClicked(square, page.getComponent(square.getX(), square.getY()),
                false));

            Components.drain(6);

            assertFalse(session.edits().snapshotSetup().similar(before), "precondition: the arrow click wrote nothing at rest, so"
                + " its refusal while a route runs shows nothing");

            final boolean[] movedAtRest = new boolean[1];

            Components.run(() -> movedAtRest[0] = panel.moveCaption(drag[0], drag[1],
                page.getComponent(drag[1].getX(), drag[1].getY())));

            assertTrue(movedAtRest[0], "precondition: the label would not move at rest, so its refusal while a route runs"
                + " shows nothing");
        }, ui -> closeTheProbe(editor));
    }

    /** What the editor's message strip says after a gesture, cleared to a dash first so only its words are read. */
    private static String saidBy(final AutonomyEditorPanel panel, final Action gesture)
        throws Exception
    {
        final JLabel hint = AutonomyPanel.part(panel, "hint");

        Components.run(() ->
        {
            AutonomyPanel.call(panel, "say", hint, "-");

            gesture.run();
        });

        Components.drain(6);

        final Object strip = AutonomyPanel.part(panel, "messageBanner");

        return hint.getText() + (strip == null ? "" : " | " + Reflect.get(strip.getClass(), strip, "saying"));
    }

    /** A station of the setup on a page. */
    private static TileKey aStationOn(AutonomySession session, String page)
    {
        List<TileKey> stations = new ArrayList<>();

        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (page.equals(key.getPage()) && session.getStore().isStation(key)) stations.add(key);
        }

        stations.sort(java.util.Comparator.comparing(TileKey::toString));

        if (stations.isEmpty()) throw new AssertionError("no station on " + page);

        return stations.get(0);
    }

    /** A station's label square and a square the editor's own rule lets it be dragged to, in that order. */
    private static TileKey[] aLabelThatMoves(AutonomySession session, AutonomyEditorPanel panel,
        LayoutDiagram page)
    {
        List<TileKey> tiles = new ArrayList<>(session.getGraph().getTiles().keySet());

        tiles.sort(java.util.Comparator.comparing(TileKey::toString));

        for (TileKey from : tiles)
        {
            if (!page.getName().equals(from.getPage()) || session.captions().getCaptionTarget(from) == null) continue;

            for (TileKey to : tiles)
            {
                if (page.getName().equals(to.getPage()) && !to.equals(from)
                    && panel.canDropCaption(from, to, page.getComponent(to.getX(), to.getY())))
                {
                    return new TileKey[] {from, to};
                }
            }
        }

        throw new AssertionError("no station label on " + page.getName() + " that may be dragged anywhere");
    }

    /**
     * Three squares in a row of plain track, the middle with one road, drawn so that a one-way run between the outer
     * two changes the middle.
     *
     * @return the squares, outer, middle, outer
     */
    private static TileKey[] aRunThroughOneSquare(AutonomySession session, String page)
    {
        List<TileKey> squares = new ArrayList<>();

        for (TileKey tile : session.getGraph().getTiles().keySet())
        {
            if (page.equals(tile.getPage())) squares.add(tile);
        }

        squares.sort(java.util.Comparator.comparing(TileKey::toString));

        for (TileKey a : squares)
        {
            for (TileKey b : squares)
            {
                if (Math.abs(a.getX() - b.getX()) + Math.abs(a.getY() - b.getY()) != 2) continue;

                List<TileKey> path = session.getGraph().findUndirectedPath(a, b);

                if (path == null || path.size() != 3) continue;

                TileKey middle = path.get(1);

                if (session.directions().getRoutes(middle).size() != 1 || !session.directions().canCarryDirection(middle)) continue;

                JSONObject was = session.edits().snapshotSetup();

                int changed = session.directions().setOneWayRun(a, b);

                boolean wrote = !session.edits().snapshotSetup().similar(was);

                session.edits().restoreSetup(was);

                if (changed > 0 && wrote) return new TileKey[] {a, middle, b};
            }
        }

        throw new AssertionError("no run of three plain squares on " + page);
    }

    /**
     * Edit doors of five files refuse a run with the one edit sentence, during autonomy and during a route alike, and
     * Export, which must wait, with the one wait sentence (OB-370); a door with a sentence of its own fails here,
     * naming it.
     *
     * MUTATION: give any one of these doors its own sentence back (a key of its own in place of
     * `RunGates.refuseWhileARunHoldsTheSetup`), and this fails.
     */
    @Test
    public void testDoorsOfDifferentFilesRefuseWithOneSentence() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final AutonomyConfigurationsPanel panel = ui.getAutonomyViewerPanel();
            final JSlider trains = MainWindow.part(ui, "maxActiveTrains");
            final int trainsWas = ui.getModel().getAutoLayout().getMaxActiveTrains();

            Map<String, Action> edits = new LinkedHashMap<>();

            edits.put("AutonomyConfigurationsPanel: Rename", panel::rename);
            edits.put("AutonomyConfigurationsPanel: Import", panel::importConfiguration);
            edits.put("AutonomyMenu: Delete Everything", () -> deleteEverything(ui));
            edits.put("TimetableTab: Clear Timetable", ui.timetableTab()::clearTimetable);
            edits.put("AutonomySettingsTab: Activate Routes", () -> MainWindow.call(ui, "toggleSpecifiedRoutesMouseReleased", (Object) null));
            edits.put("TrainControlUI: Timetable Capture", () -> MainWindow.press(ui, "timetableCaptureActionPerformed"));
            edits.put("TrainControlUI: the trains-at-once slider", () ->
            {
                trains.setValue(trainsWas == trains.getMaximum() ? trainsWas - 1 : trainsWas + 1);

                MainWindow.call(ui, "maxActiveTrainsMouseReleased", (Object) null);
            });

            heard.start();

            for (String run : new String[] {"autonomy", "a route"})
            {
                whileSomethingRuns(ui, run.equals("autonomy"), () ->
                {
                    Map<String, List<String>> said = new LinkedHashMap<>();

                    for (Map.Entry<String, Action> door : edits.entrySet())
                    {
                        said.put(door.getKey(), heard.by(door.getValue()));
                    }

                    for (Map.Entry<String, List<String>> door : said.entrySet())
                    {
                        assertEquals(door.getValue(), Collections.singletonList(I18n.t(NO_EDITS)), door.getKey()
                            + ", an edit, was refused while " + run + " runs with another sentence than the edit doors"
                            + " of the other files: " + said);
                    }

                    assertEquals(heard.by(panel::exportConfiguration), Collections.singletonList(I18n.t(WAIT)), "Export, a door that"
                        + " must wait, did not say so while " + run + " runs");
                });
            }

            assertEquals(ui.getModel().getAutoLayout().getMaxActiveTrains(), trainsWas, "the trains-at-once slider wrote"
                + " the setup while a run held it");
        });
    }

    /**
     * The Auto tab's settings, the route activations, the timetable's doors and a train's direction change leave the
     * setup alone while a route runs with autonomy idle, and say why with the edit sentence (Adam: *"There should be no
     * setup edit possible during a run"*; of a route: *"yes, refuse"*).  The timetable's right-click menu grays its items
     * with the sentence that names a route.
     *
     * MUTATION: ask `isAutonomyBusy` alone again in any of them, and this fails naming it.
     */
    @Test
    public void testTheAutoTabAndTheTimetableWaitForARoute() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final AutonomySession session = ui.getAutonomySession();
            final Layout railway = ui.getModel().getAutoLayout();
            final String anyRun = I18n.t(ANY_RUN);
            final String noEdits = I18n.t(NO_EDITS);

            final JSlider trains = MainWindow.part(ui, "maxActiveTrains");

            final int trainsWas = railway.getMaxActiveTrains();
            final boolean routesWas = railway.isActivateRoutes();
            final boolean captureWas = railway.isTimetableCapture();
            final List<Integer> activationsWas = new ArrayList<>(railway.getActivateRouteIDs());
            final org.traincontrol.automation.Layout.PathPreference ruleWas = railway.getPathPreference();

            Map<String, Action> doors = new LinkedHashMap<>();

            doors.put("the trains-at-once slider", () ->
            {
                trains.setValue(trainsWas == trains.getMaximum() ? trainsWas - 1 : trainsWas + 1);

                MainWindow.call(ui, "maxActiveTrainsMouseReleased", (Object) null);
            });

            doors.put("the routing rule", () ->
            {
                JComboBox<?> rules = MainWindow.part(ui, "algorithmType");

                rules.setSelectedIndex((rules.getSelectedIndex() + 1) % rules.getItemCount());
            });

            doors.put("the specified routes box", () -> MainWindow.call(ui, "toggleSpecifiedRoutesMouseReleased", (Object) null));

            doors.put("the route list", () ->
            {
                JList<?> list = MainWindow.part(ui, "autoRouteList");

                if (list.getModel().getSize() > 0) list.setSelectedIndex(0);

                MainWindow.call(ui, "autoRouteListMouseReleased", (Object) null);
            });

            doors.put("the timetable capture box", () -> MainWindow.press(ui, "timetableCaptureActionPerformed"));

            doors.put("Clear Timetable", ui.timetableTab()::clearTimetable);
            doors.put("Restart Timetable", ui.timetableTab()::restartTimetable);
            doors.put("Delete Entry", () -> ui.timetableTab().deleteTimetableEntry(null));
            doors.put("Change Delay", () -> ui.timetableTab().updateTimetableDelay(null));

            heard.start();

            whileARouteRuns(ui, () ->
            {
                for (Map.Entry<String, Action> door : doors.entrySet())
                {
                    List<String> said = heard.by(door.getValue());

                    assertEquals(said, Collections.singletonList(noEdits), door.getKey() + " did not refuse, before asking"
                        + " anything, with the edit sentence, while a route runs");
                }

                assertEquals(railway.getMaxActiveTrains(), trainsWas, "the trains-at-once slider wrote the setup while a"
                    + " route runs");

                assertEquals(railway.getPathPreference(), ruleWas, "the routing rule changed while a route runs");

                assertEquals(railway.isActivateRoutes(), routesWas, "the specified routes box wrote the setup while a route"
                    + " runs");

                assertEquals(railway.getActivateRouteIDs(), activationsWas, "the route list wrote the setup while a route"
                    + " runs");

                assertEquals(railway.isTimetableCapture(), captureWas, "the capture box wrote the setup while a route runs");

                for (JMenuItem item : timetableMenuItems(ui))
                {
                    assertFalse(item.isEnabled(), item.getText() + " is live in the timetable's menu while a route runs");

                    assertEquals(item.getToolTipText(), noEdits, item.getText() + " is greyed in the timetable's menu"
                        + " without saying a route is why");
                }

                // A TRAIN TURNED AROUND BY HAND is not followed into the setup
                Point standing = aTrainOnASquareWithTwoFacings(ui, session);

                final JSONObject before = session.edits().snapshotSetup();
                final String train = standing.getCurrentLocomotive().getName();

                final Object followed = Components.onTheEventThread(() -> MainWindow.call(ui, "followTheTurn", train));

                assertNull(followed, "a train turned around by hand was followed into the setup while a route runs");

                assertTrue(session.edits().snapshotSetup().similar(before), "a train turned around by hand changed the setup while a"
                    + " route runs");
            });

            for (JMenuItem item : timetableMenuItems(ui))
            {
                assertTrue(item.isEnabled(), item.getText() + " is greyed in the timetable's menu at rest");
            }

            // AND THE TURN IS FOLLOWED at rest, so its refusal above hides something
            final JSONObject unturned = session.edits().snapshotSetup();
            final String trainTurned = aTrainOnASquareWithTwoFacings(ui, session).getCurrentLocomotive().getName();
            final Object turned = Components.onTheEventThread(() -> MainWindow.call(ui, "followTheTurn", trainTurned));

            assertNotNull(turned, "precondition: a turn was not followed at rest, so its refusal while a route runs shows"
                + " nothing");

            assertFalse(session.edits().snapshotSetup().similar(unturned), "precondition: following a turn wrote nothing at rest");
        });
    }

    /**
     * Every door a user loads a configuration through, and Export, refuse while a route runs with autonomy idle, saying
     * why before anything is asked: the railway is the same object afterwards and nothing was exported; at rest each
     * goes ahead.  While autonomy itself is busy the loads keep their offer to stop the trains.  Unload is refused the
     * same way.
     *
     * MUTATION: send the enable button, `loadByRequest` or the banner to `load` directly, or have Export ask
     * `isAutonomyBusy` alone, and this fails naming the door.
     */
    @Test
    public void testTheLoadAndExportDoorsWaitForARoute() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            final MarklinControlStation model = (MarklinControlStation) ui.getModel();
            final AutonomyConfigurationsPanel panel = ui.getAutonomyViewerPanel();
            final String anyRun = I18n.t(WAIT);
            final String active = ui.getAutonomySession().getStore().getActiveConfiguration();

            assertNotNull(active, "precondition: the live snapshot has no configuration to load");

            final JButton enable = (JButton) Reflect.get(AutonomyConfigurationsPanel.class, panel, "enable");

            heard.start();

            Map<String, Action> doors = new LinkedHashMap<>();

            doors.put("Autonomy: the enable button", enable::doClick);
            doors.put("Autonomy: the list", () -> panel.loadByRequest(active));
            doors.put("Autonomy: Export", panel::exportConfiguration);

            final Action unload = () -> ui.autonomyLifecycle().unloadAutonomy();
            final Object railway = model.getAutoLayoutIfLoaded();

            assertNotNull(railway, "precondition: no railway is loaded");

            whileARouteRuns(ui, () ->
            {
                for (Map.Entry<String, Action> door : doors.entrySet())
                {
                    List<String> said = heard.by(door.getValue());

                    assertEquals(said, Collections.singletonList(anyRun), door.getKey()
                        + " did not refuse, before asking anything, while a route runs - Adam: \"There should be no setup"
                        + " edit possible during a run\"");

                    assertTrue(model.getAutoLayoutIfLoaded() == railway, door.getKey() + " replaced the railway while a"
                        + " route runs");

                    assertTrue(model.getRoute(RunningRoute.PROBE).isExecuting(), door.getKey() + " stopped the route");
                }
            });

            // WHILE AUTONOMY ITSELF IS BUSY the loads keep their offer to stop the trains (declined here, so nothing is
            // replaced), and Export refuses with the wait sentence as it does while a route runs
            whileAutonomyIsBusy(ui, () ->
            {
                assertTrue(ui.isAutonomyLoaded(), "precondition: autonomy is not loaded");

                String offer = I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives");

                for (String door : new String[] {"Autonomy: the enable button", "Autonomy: the list"})
                {
                    List<String> said = heard.by(doors.get(door));

                    assertEquals(said, Collections.singletonList(offer), door + " did not make its offer"
                        + " to stop the trains while autonomy is busy, as it did before routes were refused");

                    assertTrue(model.getAutoLayoutIfLoaded() == railway, door + " replaced the railway though the offer"
                        + " was declined");
                }

                // YES, with a route running (or begun while the question was up): the stop is autonomy's and the load would
                // go ahead under the route, so it is refused after the answer, with the railway as it was
                heard.pickFirstOption(true);

                whileARouteRuns(ui, () ->
                {
                    for (String door : new String[] {"Autonomy: the enable button", "Autonomy: the list", "Unload"})
                    {
                        List<String> said = heard.by(door.equals("Unload") ? unload : doors.get(door));

                        assertEquals(said.size(), 2, door + " went ahead"
                            + " under a route that was running when the offer to stop the trains was answered Yes: " + said);
                        assertEquals(said.get(0), offer, door + " did not ask first");
                        assertNamesTheRoute(said.subList(1, 2), door);

                        assertTrue(ui.isAutonomyLoaded() && model.getAutoLayoutIfLoaded() == railway, door + " replaced the"
                            + " railway under a running route");

                        assertTrue(model.getRoute(RunningRoute.PROBE).isExecuting(), door + " stopped the route");
                    }
                });

                heard.pickFirstOption(false);

                List<String> said = heard.by(doors.get("Autonomy: Export"));

                assertEquals(said, Collections.singletonList(I18n.t(WAIT)),
                    "Export did not refuse with the wait sentence while autonomy is busy");
            });

            // UNLOAD, the Autonomy menu's other way of replacing the railway: refused while a route runs, offered the same
            // stop while autonomy is busy, and the railway stays either way (done at rest below, before the banner's)
            whileARouteRuns(ui, () ->
            {
                List<String> said = heard.by(unload);

                assertEquals(said, Collections.singletonList(anyRun), "Unload did not refuse, before"
                    + " asking anything, while a route runs");

                assertTrue(ui.isAutonomyLoaded() && model.getAutoLayoutIfLoaded() == railway, "Unload cleared the railway"
                    + " while a route runs");
            });

            whileAutonomyIsBusy(ui, () ->
            {
                List<String> said = heard.by(unload);

                assertEquals(said, Collections.singletonList(
                    I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives")), "Unload did not make its offer to"
                    + " stop the trains while autonomy is busy");

                assertTrue(ui.isAutonomyLoaded() && model.getAutoLayoutIfLoaded() == railway, "Unload cleared the railway"
                    + " though the offer was declined");
            });

            for (Map.Entry<String, Action> door : doors.entrySet())
            {
                List<String> said = heard.by(door.getValue());

                assertFalse(said.contains(anyRun), door.getKey() + " refused at rest: " + said);

                if (door.getKey().endsWith("Export"))
                {
                    assertTrue(said.toString().contains("chooser: "), "Export did not ask where to write at rest: " + said);
                }
            }

            assertNotNull(model.getAutoLayoutIfLoaded(), "a load at rest left no railway");

            Components.run(() ->
            {
                assertTrue(ui.autonomyLifecycle().unloadAutonomy(), "precondition: autonomy would not unload at rest");

                ui.autonomyLifecycle().refreshAutonomyPrompt();
            });

            Components.drain(6);

            final JButton banner = ((AutonomyBanner) Reflect.get(AutonomyLifecycle.class, ui.autonomyLifecycle(),
                "autonomyDiagramBanner")).getActionButton();

            assertTrue(banner.isShowing() || banner.getParent() != null, "precondition: the banner has no button");
            assertFalse(ui.isAutonomyLoaded(), "precondition: autonomy is still loaded");

            whileARouteRuns(ui, () ->
            {
                List<String> said = heard.by(banner::doClick);

                assertEquals(said, Collections.singletonList(anyRun), "the banner's Load this"
                    + " configuration did not refuse, before asking anything, while a route runs");

                assertFalse(ui.isAutonomyLoaded(), "the banner loaded a configuration while a route runs");
                assertTrue(model.getRoute(RunningRoute.PROBE).isExecuting(), "the banner stopped the route");
            });

            List<String> said = heard.by(banner::doClick);

            assertFalse(said.contains(anyRun), "the banner refused at rest");
            assertTrue(ui.isAutonomyLoaded(), "the banner did not load the configuration at rest");
        });
    }

    /**
     * No run starts while a route runs: Start, Execute Timetable, Return Home's run and a train sent by hand each refuse
     * through the one gate (`whyNoTrainMayBeSent`), saying a route is running, before anything is grayed or sent, so a
     * turn held for the route (`turnsHeldByARoute`) never meets a run that began under it (Adam: *"prevent starting
     * autonomy etc if a route is still running"*).  At rest the gate does not say it.
     *
     * MUTATION: take the route question out of `whyNoTrainMayBeSent`, and this fails naming the door.
     */
    @Test
    public void testNoRunStartsWhileARouteRuns() throws Exception
    {
        pressingDoors((ui, heard) ->
        {
            Map<String, Action> doors = new LinkedHashMap<>();

            doors.put("Start Autonomy", () -> MainWindow.press(ui, "startAutonomyActionPerformed"));
            doors.put("Execute Timetable", () -> MainWindow.press(ui, "executeTimetableActionPerformed"));
            doors.put("Return Home's run", () -> ui.requestReturnToHome());
            doors.put("a train sent by hand", () ->
            {
                List<org.traincontrol.automation.Edge> path = new ArrayList<>();

                path.add(null);

                ui.sendATrainByHand(ui.getModel().getAutoLayout(), path, aStandingTrain(ui).getCurrentLocomotive());
            });

            assertFalse(whyNoTrainMayBeSent(ui, true).contains(RunningRoute.PROBE),
                "precondition: the gate names a route at rest (Start)");
            assertFalse(whyNoTrainMayBeSent(ui, false).contains(RunningRoute.PROBE),
                "precondition: the gate names a route at rest");

            heard.start();

            whileARouteRuns(ui, () ->
            {
                for (Map.Entry<String, Action> door : doors.entrySet())
                {
                    List<String> said = heard.by(door.getValue());

                    assertNamesTheRoute(said, door.getKey());

                    assertFalse(ui.getModel().isAutonomyRunning(), door.getKey() + " started autonomy under a route");
                    assertEquals(MainWindow.<AtomicInteger>part(ui, "handSendsUnderWay").get(), 0,
                        door.getKey() + " counted a hand send under a route");

                    assertTrue(MainWindow.control(ui, "executeTimetable").isEnabled(), door.getKey()
                        + " left Execute Timetable greyed though it sent nothing");
                }
            });
        });
    }

    /**
     * A route that begins after the press and before the dispatch still stops the run: the last-moment question every
     * run door asks (`refusedForAnEditorOnItsWay`) refuses, and answers no at rest.  Execute Timetable is run end to
     * end with the route begun in the same event before its posted body asks again.
     *
     * MUTATION: take the route question out of `refusedForAnEditorOnItsWay`, and this fails.
     */
    @Test
    public void testARouteBegunAfterThePressStopsTheRun() throws Exception
    {
        final Heard heard = new Heard();

        // A TIMETABLE WHOSE TRAIN IS AT ITS START (FR-136), so Execute Timetable gets as far as the question: his own
        // timetable and where his trains stand are working state
        SandboxedWindow.with("live-snapshot", sandbox -> sandbox.withNoTrains().standing(new TileKey("1 - Main", 13, 9),
            "EN57-947", "W", "S").withATimetableOf("EN57-947", "BottomInner (northbound)", "1 - Main 12,7",
            "Tunnel (southbound)", "BottomMainBCPre (eastbound)", "BottomMainB (eastbound)"), ui ->
        {
            final boolean[] refused = new boolean[1];

            final Action ask = () -> refused[0] = MainWindow.<Boolean>call(ui, "refusedForAnEditorOnItsWay");

            heard.start();

            Components.run(ask);

            assertFalse(refused[0], "precondition: the last-moment question refuses at rest");

            whileARouteRuns(ui, () ->
            {
                List<String> said = heard.by(ask);

                assertTrue(refused[0], "the last-moment question let a run through under a route");
                assertNamesTheRoute(said, "the last-moment question");
            });

            final JButton execute = MainWindow.part(ui, "executeTimetable");

            List<String> said = heard.by(() ->
            {
                MainWindow.press(ui, "executeTimetableActionPerformed");

                RunningRoute.aRouteRuns(ui, true);
            });

            try
            {
                assertNamesTheRoute(said, "Execute Timetable, the route begun after its press,");

                assertTrue(execute.isEnabled(), "Execute Timetable was not given back after the refusal");
                assertFalse(ui.getModel().isAutonomyRunning(), "a run began under the route");
            }
            finally
            {
                RunningRoute.aRouteRuns(ui, false);
            }
        }, ui ->
        {
            heard.stop();

            takeTheProbeAway(ui);
        });
    }

    /**
     * What a door says while the probe route runs: one dialog, naming the route and wrapped to a width (MT-760).
     */
    private static void assertNamesTheRoute(List<String> said, String door)
    {
        assertEquals(said.size(), 1, door + " did not refuse while a route runs, saying so once: " + said);

        assertTrue(said.get(0).contains(RunningRoute.PROBE), door + " refused under a running route without naming it.  Adam, MT-760:"
            + " \"name the route(s) in the popup window.\"  It said: " + said.get(0));

        assertTrue(said.get(0).startsWith("<html") && said.get(0).contains("width"), door + " did not wrap its sentence"
            + " to a width: " + said.get(0));
    }

    /**
     * The refusal names the first few routes and says how many more, shortens a long name, and wraps at a fixed width,
     * so a railway of running routes does not make a dialog as big as the screen (MT-760).
     *
     * MUTATION: name every route, or leave a name whole, or take the width out, and this fails.
     */
    @Test
    public void testTheRefusalNamesFewRoutesAndStaysSmall()
    {
        String one = TrainControlUI.routeRunningRefusal(Collections.singletonList("Yard Bypass"));

        assertTrue(one.contains("Yard Bypass"), "one running route is not named: " + one);
        assertFalse(one.contains(I18n.f("autolayout.ui.routeNamesAndMore", "", 1).trim()), "one route is said to have more: " + one);

        List<String> many = new ArrayList<>();

        // As many routes as the refusal names, and seven more: the program's own count, not a copy of it
        int named = ProgramConstants.integer(TrainControlUI.class, "ROUTES_NAMED");

        for (int i = 1; i <= named + 7; i++) many.add("Route number " + i);

        String ten = TrainControlUI.routeRunningRefusal(many);

        List<String> first = new ArrayList<>(many.subList(0, named));

        assertTrue(ten.contains("Route number 1") && ten.contains("Route number " + named),
            "the first routes are not named: " + ten);
        assertFalse(ten.contains("Route number " + (named + 1)),
            "more than the first few are named, so the dialog grows with the routes: " + ten);
        assertTrue(ten.contains(I18n.f("autolayout.ui.routeNamesAndMore", String.join(", ", first), 7)),
            "the rest are not counted: " + ten);

        StringBuilder long200 = new StringBuilder();

        while (long200.length() < 200) long200.append("a very long route name ");

        String longName = TrainControlUI.routeRunningRefusal(Collections.singletonList(long200.toString()));

        assertFalse(longName.contains(long200.toString()), "a long name is shown whole, so it can make the dialog wide");
        assertTrue(longName.length() < 400, "a long name makes a long message: " + longName.length());

        // The wrap is at the refusal's own width: the program's, named
        assertTrue(one.contains("width: " + ProgramConstants.integer(TrainControlUI.class, "ROUTE_REFUSAL_WIDTH")
            + "px"), "the sentence is not wrapped at a fixed width: " + one);

        assertTrue(TrainControlUI.routeRunningRefusal(Collections.singletonList("A<B")).contains("A&lt;B"),
            "a name with markup in it is not escaped");
    }

    /** A train standing on a square with two facings it may take, as a hand-turned train is followed on. */
    private static Point aTrainOnASquareWithTwoFacings(TrainControlUI ui, AutonomySession session)
    {
        for (Point point : ui.getModel().getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() == null) continue;

            TileKey square = session.getStationIndex().squareOf(point.getName());

            if (square != null && session.trains().facingChoices(square).size() == 2) return point;
        }

        throw new AssertionError("no train stands on a square with two facings");
    }

    /** The items of the timetable's right-click menu, built now. */
    private static List<JMenuItem> timetableMenuItems(final TrainControlUI ui) throws Exception
    {
        final List<JMenuItem> out = new ArrayList<>();

        final Class<?> menuClass = Class.forName("org.traincontrol.gui.autonomy.TimetableContextMenu$RightClickMenu");

        final java.lang.reflect.Constructor<?> make = menuClass.getDeclaredConstructor(
            org.traincontrol.gui.autonomy.TimetableContextMenu.class, org.traincontrol.gui.autonomy.TimetableTab.Main.class,
            java.awt.event.MouseEvent.class);

        make.setAccessible(true);

        Components.run(() ->
        {
            JPopupMenu menu = (JPopupMenu) make.newInstance(
                new org.traincontrol.gui.autonomy.TimetableContextMenu(ui), ui, null);

            for (Component child : menu.getComponents())
            {
                if (child instanceof JMenuItem) out.add((JMenuItem) child);
            }
        });

        return out;
    }

    /** A claim on the live snapshot's window; the probe route is gone before the window closes. */
    private static void onTheWindow(SandboxedWindow.OnTheWindow claim) throws Exception
    {
        SandboxedWindow.with("live-snapshot", claim, ui -> takeTheProbeAway(ui));
    }

    /** What a claim does with the window and with what its doors say. */
    private interface PressingDoors
    {
        void run(TrainControlUI ui, Heard heard) throws Exception;
    }

    /** A claim that presses doors, every question closed as it is asked once it calls `heard.start`. */
    private static void pressingDoors(PressingDoors claim) throws Exception
    {
        pressingDoors(claim, ui -> { });
    }

    /** The same, with the claim's own cleanup. */
    private static void pressingDoors(PressingDoors claim, SandboxedWindow.OnTheWindow cleanup) throws Exception
    {
        final Heard heard = new Heard();

        SandboxedWindow.with("live-snapshot", ui -> claim.run(ui, heard), ui ->
        {
            heard.stop();

            cleanup.run(ui);

            takeTheProbeAway(ui);
        });
    }

    private static void takeTheProbeAway(TrainControlUI ui)
    {
        if (ui == null || ui.getModel().getRoute(RunningRoute.PROBE) == null) return;

        ui.getModel().getRoute(RunningRoute.PROBE).stopExecuting();

        ui.getModel().deleteRoute(RunningRoute.PROBE);
    }

    /** Asks this while the probe route runs with autonomy idle. */
    private static void whileARouteRuns(TrainControlUI ui, Action asking) throws Exception
    {
        RunningRoute.aRouteRuns(ui, true);

        try
        {
            asking.run();
        }
        finally
        {
            RunningRoute.aRouteRuns(ui, false);
        }
    }

    /** Asks this while autonomy is busy without moving a train, as the staging flow is. */
    private static void whileAutonomyIsBusy(TrainControlUI ui, Action asking) throws Exception
    {
        Reflect.setRun(ui, "stagingFlowActive", true);

        try
        {
            asking.run();
        }
        finally
        {
            Reflect.setRun(ui, "stagingFlowActive", false);
        }
    }

    /** The one or the other. */
    private static void whileSomethingRuns(TrainControlUI ui, boolean autonomy, Action asking) throws Exception
    {
        if (autonomy) whileAutonomyIsBusy(ui, asking);
        else whileARouteRuns(ui, asking);
    }

    /** The gate every run door asks: why no train may be sent, Start asking or a hand send. */
    private static String whyNoTrainMayBeSent(TrainControlUI ui, boolean starting)
    {
        return String.valueOf(MainWindow.<Object>call(ui, "whyNoTrainMayBeSent", starting));
    }

    /** The Autonomy menu's Delete Everything, which FR-129's gate refuses before it asks. */
    private static void deleteEverything(TrainControlUI ui)
    {
        Reflect.call(AutonomyMenu.class, null, "deleteEverything", ui, ui.getAutonomySession());
    }

    /** The track editor's Save, as its button runs it. */
    private static void pressSave(LayoutEditor editor)
    {
        EditorWindow.call(editor, "saveButtonActionPerformed", (Object) null);
    }

    /** A train standing on a station of his railway. */
    private static Point aStandingTrain(TrainControlUI ui)
    {
        AutonomySession session = ui.getAutonomySession();

        for (Point point : ui.getModel().getAutoLayout().getPoints())
        {
            if (point.getCurrentLocomotive() != null && point.isDestination()
                && session.getStationIndex().squareOf(point.getName()) != null
                && session.getStore().isStation(session.getStationIndex().squareOf(point.getName())))
            {
                return point;
            }
        }

        throw new AssertionError("no train stands on a station of the snapshot");
    }

    /** Makes a train other than this one the active locomotive, as the window makes one; its name. */
    private static String makeAnotherTrainActive(TrainControlUI ui, String notThis) throws Exception
    {
        if (ui.getActiveLoc() != null && !notThis.equals(ui.getActiveLoc().getName())) return ui.getActiveLoc().getName();

        String other = null;

        for (String name : ui.getModel().getLocList())
        {
            if (other == null && !name.equals(notThis)) other = name;
        }

        assertNotNull(other, "precondition: the snapshot has one train");

        // NOT TWICE: mapping the active train to its button again takes it off
        ui.mapLocToCurrentButton(other);

        final String chosen = other;

        Components.waitFor(() -> ui.getActiveLoc() != null && chosen.equals(ui.getActiveLoc().getName()), 10000);

        Components.drain(6);

        assertTrue(ui.getActiveLoc() != null && other.equals(ui.getActiveLoc().getName()), "precondition: " + other
            + " could not be made the active locomotive");

        return other;
    }

    /** What the setup says of a square: its record in the configuration in use. */
    private static String setupOf(AutonomySession session, TileKey square)
    {
        JSONObject points = session.getStore().getConfiguration(session.getStore().getActiveConfiguration())
            .optJSONObject("points");

        return String.valueOf(points == null ? null : points.opt(square.toString()));
    }

    /** The track diagram's right-click menu on this square, as a right-click builds it. */
    private static JPopupMenu diagramMenu(final TrainControlUI ui, final TileKey square, Point standing)
        throws Exception
    {
        return StationDoors.diagramMenu(ui, square, standing);
    }

    /** The text of every item at the top of a menu. */
    private static List<String> texts(java.awt.Container menu)
    {
        List<String> out = new ArrayList<>();

        for (Component part : menu.getComponents())
        {
            if (part instanceof JMenuItem) out.add(((JMenuItem) part).getText());
        }

        return out;
    }

    /** The track editor's Autonomy tab, in an unshown track editor built now on this page; the last one is disposed. */
    private static AbstractButton modeTab(final TrainControlUI ui,
        final LayoutDiagram page, final LayoutEditor[] editor) throws Exception
    {
        closeTheProbe(editor);

        // ITS SIDEBAR, which `render` mounts - without showing the window or taking the diagram for editing
        Components.run(() ->
        {
            editor[0] = new LayoutEditor(page, 30, ui, 0);

            EditorWindow.call(editor[0], "mountSidebar");
        });

        return EditorWindow.part(editor[0], "autonomyModeButton");
    }

    /** Disposes the track editor `modeTab` built, if there is one: an editor window counts as an open editor. */
    private static void closeTheProbe(final LayoutEditor[] editor) throws Exception
    {
        if (editor[0] == null) return;

        final LayoutEditor closing = editor[0];

        editor[0] = null;

        Components.run(closing::dispose);

        Components.drain(6);
    }

    /** The Autonomy menu's items by text, opened as the operator opens it. */
    private static Map<String, JMenuItem> autonomyMenuItems(final TrainControlUI ui) throws Exception
    {
        final JMenu autonomy = MainWindow.menu(ui, "autosetup.ui.menuAutonomy");

        final Map<String, JMenuItem> items = new LinkedHashMap<>();

        Components.run(() ->
        {
            autonomy.setSelected(true);

            try
            {
                for (Component part : autonomy.getMenuComponents())
                {
                    if (part instanceof JMenuItem) items.put(((JMenuItem) part).getText(), (JMenuItem) part);
                }
            }
            finally
            {
                autonomy.setSelected(false);
            }
        });

        return items;
    }

    /** The Layout menu opened as the operator opens it: of each item named, whether it is live and its tooltip. */
    private static Map<String, Object[]> layoutMenuAsOpened(final TrainControlUI ui, String[] names) throws Exception
    {
        final JMenu layout = MainWindow.part(ui, "layoutMenu");

        Components.run(() ->
        {
            layout.setSelected(true);
            layout.setSelected(false);
        });

        Components.drain(6);

        Map<String, Object[]> out = new LinkedHashMap<>();

        for (String name : names)
        {
            JMenuItem item = MainWindow.part(ui, name);

            assertNotNull(item, "precondition: the window has no " + name);

            out.put(name, new Object[] {item.isEnabled(), item.getToolTipText()});
        }

        return out;
    }

    /** The page's rename, as the window's page menu calls it outside any editor. */
    private static void renameThroughTheFile(TrainControlUI ui, String name)
    {
        ui.layoutFileActions().duplicateOrRenameCurrentLayout(name, true, false, false, null);
    }

    /** The Layouts menu items whose doors refuse a run with the edit sentence before they ask anything (OB-370). */
    private static final String[] LAYOUT_ITEMS =
    {
        "ui.main.toolbar.openLayout", "ui.main.toolbar.createLayout", "ui.main.toolbar.duplicateCurrentPage",
        "layout.ui.menuCombineLinkedPages", "ui.main.toolbar.deleteCurrentPage"
    };

    /** What doors said: every question closed as it is asked - No, Cancel, or the file chooser's Cancel - and kept. */
    private static final class Heard
    {
        private final List<String> said = Collections.synchronizedList(new ArrayList<String>());

        private final AtomicBoolean going = new AtomicBoolean();

        private volatile boolean first;

        private Thread thread;

        /** Whether a question with answers to choose from is answered with the first, rather than closed. */
        void pickFirstOption(boolean on)
        {
            first = on;
        }

        void start()
        {
            going.set(true);

            thread = new Thread(() ->
            {
                java.util.Set<Object> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

                support.DialogWatch.until(going::get, 25, dialog ->
                {
                    final JOptionPane pane = Components.inside(dialog.getContentPane(), JOptionPane.class);

                    if (pane != null && handled.add(pane))
                    {
                        said.add(String.valueOf(pane.getMessage()));

                        final Object[] options = pane.getOptions();

                        final Object answer = first && options != null && options.length > 0 ? options[0]
                            : Integer.valueOf(JOptionPane.CLOSED_OPTION);

                        SwingUtilities.invokeLater(() -> pane.setValue(answer));
                    }

                    final JFileChooser chooser = Components.inside(dialog.getContentPane(),
                        JFileChooser.class);

                    if (chooser != null && handled.add(chooser))
                    {
                        said.add("chooser: " + dialog.getTitle());

                        SwingUtilities.invokeLater(chooser::cancelSelection);
                    }
                });
            }, "closing every question");

            thread.setDaemon(true);
            thread.start();
        }

        /** Waits for the event thread, and for every question on screen to have been seen and closed. */
        private void quiet()
        {
            Components.settle();

            Components.waitFor(() -> Components.onTheEventThread(() -> java.util.Arrays.stream(java.awt.Window.getWindows())
                .noneMatch(window -> window instanceof JDialog && window.isShowing()
                    && (Components.inside(((JDialog) window).getContentPane(), JOptionPane.class) != null
                    || Components.inside(((JDialog) window).getContentPane(),
                    JFileChooser.class) != null))), 5000);
        }

        /** Presses a door on the event thread; what was asked. */
        List<String> by(Action door) throws Exception
        {
            return during(() -> Components.run(door));
        }

        /**
         * What was asked while this ran, on the calling thread: every question on screen seen and closed, then a short
         * wait for one a worker thread posts late.
         */
        List<String> during(Action work) throws Exception
        {
            quiet();

            final int from = said.size();

            work.run();

            Components.drain(6);

            quiet();

            Thread.sleep(150);

            quiet();

            synchronized (said)
            {
                return new ArrayList<>(said.subList(from, said.size()));
            }
        }

        void stop() throws Exception
        {
            going.set(false);

            if (thread != null) thread.join(1000);
        }
    }
}
