package regression;

import java.awt.Component;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.LayoutSandbox;
import support.MainWindow;
import support.Mouse;
import support.Questions;
import support.RouteMonitor;
import support.SettingsFixture;
import support.SettingsWindow;
import support.SourceOf;
import support.TestStation;

/**
 * A locomotive a running route drives is neither deleted nor renamed, and the refusal names the route (OB-287; Adam:
 * "make an automated test for this").  `core.testAdvancedRoutes` holds the half about the route finishing its
 * commands and the `runningRouteDriving` question; nothing asked whether the doors ask it.
 *
 * The doors a person uses are driven here on a real window, closing the dialogs the refusal and a wrongly open door
 * show.  The third door, the Central Station's name proposal, sits inside a loop over a modal list, so it is read.
 *
 * MUTATION: take the refusal out of either door, and the matching claim fails; leave the member list out of
 * `LocomotiveSettingsWindow.MultiUnitTab` while autonomy runs, and the Central Station list claim fails.
 *
 * @author Adam
 */
public class testARouteDrivenLocomotiveIsNotEdited
{
    private static final String LOC = "OB-287 loc";
    private static final String ROUTE = "OB-287 route";

    /** A second locomotive, for a multi-unit the route's locomotive is ticked into. */
    private static final String UNIT = "OB-287 unit";

    /** A Central Station multi-unit with the route's locomotive among its members. */
    private static final String CS_UNIT = "OB-287 CS unit";

    /**
     * The delete door and the Locomotive Settings window's Save each refuse, naming the route, and leave the
     * locomotive as it was; and the multi-unit tab (from the locomotive database's menu and the keyboard's, and asked
     * again at Save of a locomotive ticked into another's multi-unit).
     */
    @Test
    public void testBothDoorsRefuseWhileTheRouteRuns() throws Exception
    {
        final String refusal = I18n.f("loc.ui.errorLocomotiveDrivenByARunningRoute", LOC, ROUTE);
        SettingsFixture fixture = null;

        try
        {
            fixture = SettingsFixture.open();

            final MarklinControlStation model = fixture.model;
            final TrainControlUI ui = fixture.ui;
            final Locomotive loc = model.newMM2Locomotive(LOC, 63);

            aRouteRunsDriving(model, ROUTE, LOC, 20000);

            assertNotNull(model.runningRouteDriving(LOC), "precondition: the model does not say the running route drives"
                + " the locomotive, so no door has anything to ask");

            // THE DELETE DOOR.
            assertEquals(SettingsWindow.asked(() -> Components.run(() -> ui.locomotiveActions().deleteLoc(LOC, null))).get(0),
                refusal, "the delete door did not refuse a locomotive a running route drives, naming the route (OB-287, CS3-B1)");

            assertNotNull(model.getLocByName(LOC), "the delete door deleted a locomotive a running route drives");

            // THE EDIT DOOR, the Locomotive Settings window's Save, which renames and re-addresses.
            assertTrue(SettingsWindow.open(ui, loc, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null),
                "precondition: the window did not open on a locomotive a running route drives");

            SettingsWindow.type("settings.name", LOC + " renamed");

            assertEquals(SettingsWindow.askedAtSave().get(0), refusal, "Save did not refuse a rename of a locomotive a"
                + " running route drives, naming the route (OB-287, CS3-B1)");

            assertNotNull(model.getLocByName(LOC), "Save renamed a locomotive a running route drives");

            SettingsWindow.closeIfOpen();

            theMultiUnitDoorsRefuse(fixture, loc, refusal);
            aStationMultiUnitIsStillShown(fixture);
        }
        finally
        {
            if (fixture != null)
            {
                SettingsWindow.closeIfOpen();
                Questions.closeAll();
                endTheRoute(fixture.model, ROUTE);
            }

            SettingsFixture.tearDown(fixture, UNIT, CS_UNIT, LOC);
        }
    }

    /**
     * The multi-unit doors open the Locomotive Settings window on its Multi-Unit tab, and the refusal is asked once, at
     * Save (FR-048): of the driven locomotive, and of another whose multi-unit the driven one is ticked into.
     */
    private static void theMultiUnitDoorsRefuse(SettingsFixture fixture, Locomotive loc, String refusal) throws Exception
    {
        final TrainControlUI ui = fixture.ui;
        final Locomotive unit = fixture.model.newMM2Locomotive(UNIT, 64);

        // From the locomotive database's menu ...
        final JPopupMenu database = SettingsWindow.tileMenu(ui, loc);

        assertNull(multiUnitItemIn(database), "the locomotive database's menu still offers a multi-unit item of its own");
        assertNotNull(Components.withText(database, I18n.t("loc.ui.menuLocomotiveSettings")),
            "the locomotive database's menu offers no Locomotive Settings...");

        SettingsWindow.open(ui, loc, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null);

        assertEquals(askedAtSaveWith(UNIT), refusal, "Save, from the locomotive database's window, did not refuse a"
            + " locomotive a running route drives, naming the route (OB-287)");

        SettingsWindow.closeIfOpen();

        // ... and from the keyboard's menu, whose item opens the same window on the same tab
        final JMenuItem fromTheKeyboard = multiUnitItemIn(SettingsWindow.rightClickKey(MainWindow.showOnKeyA(ui, loc)));

        assertNotNull(fromTheKeyboard, "the keyboard's menu offers no multi-unit item");

        Mouse.choose(fromTheKeyboard);

        assertNotNull(SettingsWindow.awaited(), "the keyboard's multi-unit item opened no window");
        assertEquals(SettingsWindow.tabShowing(), 3, "the keyboard's multi-unit item did not open the Multi-Unit tab");

        assertEquals(askedAtSaveWith(UNIT), refusal, "Save, from the keyboard's window, did not refuse a locomotive a"
            + " running route drives, naming the route (OB-287)");

        SettingsWindow.closeIfOpen();

        // AND ASKED AGAIN AT OK: another locomotive's multi-unit, with the driven one ticked into it
        assertTrue(SettingsWindow.open(ui, unit, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null),
            "precondition: the window did not open on the multi-unit's own tab");

        assertEquals(askedAtSaveWith(LOC), refusal, "Save took in a locomotive a running route drives (OB-287)");

        SettingsWindow.closeIfOpen();

        assertFalse(unit.getLinkedLocomotiveNames().containsKey(LOC), "a locomotive a running route drives was made a"
            + " member of a multi-unit");
    }

    /**
     * A Central Station multi-unit's list, which changes nothing, is shown while the route drives a member: only the
     * window's Save asks.
     */
    private static void aStationMultiUnitIsStillShown(SettingsFixture fixture) throws Exception
    {
        final MarklinControlStation model = fixture.model;

        model.newMM2Locomotive(CS_UNIT, 65);
        model.changeLocAddress(CS_UNIT, 65, MarklinLocomotive.decoderType.MULTI_UNIT);

        final Locomotive centralStations = model.getLocByName(CS_UNIT);

        centralStations.setModelMultiUnitLocomotives(Collections.singletonMap(LOC, 1.0));

        final String said = openingSaysNothing(fixture.ui, centralStations);

        assertNull(said, "a Central Station multi-unit's list, which changes nothing, was refused while a route drives"
            + " a member (RSA30-C8): " + said);

        // AND WHILE AUTONOMY IS BUSY, when the window opens locked: the list is still shown, ticked and gray, with
        // the strip saying why.  Staging stands in for a run here, as the model counts it among them.
        model.getAutoLayout().setStagingInProgress(true);

        try
        {
            assertTrue(model.isAutonomyRunning(), "precondition: the model does not read autonomy as busy");

            assertTrue(SettingsWindow.open(fixture.ui, centralStations, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null),
                "the window did not open on a Central Station multi-unit while autonomy was busy");

            assertTrue(SettingsWindow.stripShows(), "no strip while autonomy was busy");

            List<JCheckBox> listed = Components.all(SettingsWindow.showing().getContentPane(), JCheckBox.class,
                b -> LOC.equals(b.getToolTipText()));

            assertEquals(listed.size(), 1, "a Central Station multi-unit's list was not shown while autonomy was busy");
            assertTrue(Components.onTheEventThread(listed.get(0)::isSelected), "the member is not ticked");
            assertFalse(SettingsWindow.saveIsLit(), "Save is lit on a Central Station multi-unit's read-only list");

            SettingsWindow.closeIfOpen();
        }
        finally
        {
            model.getAutoLayout().setStagingInProgress(false);
        }
    }

    /** Starts a route that drives this locomotive, one function command with a pause after it, and sees it run. */
    private static void aRouteRunsDriving(MarklinControlStation model, String route, String loc, int pause)
    {
        RouteCommand fires = RouteCommand.RouteCommandFunction(loc, 1, true);

        fires.setDelay(pause);

        model.newRoute(route, new ArrayList<>(Arrays.asList(fires)), 0, MarklinRoute.s88Triggers.CLEAR_THEN_OCCUPIED,
            false, null);

        new Thread(() -> model.execRoute(route)).start();

        assertTrue(Components.waitFor(() -> model.getRoute(route).isExecuting(), 5000), "precondition: the route never started");
    }

    /** Cuts the route's pause short, sees it end, and deletes it. */
    private static void endTheRoute(MarklinControlStation model, String route)
    {
        if (model.getRoute(route) == null) return;

        RouteMonitor.endTheRunningPauses();
        Components.waitFor(() -> !model.getRoute(route).isExecuting(), 30000);

        model.deleteRoute(route);
    }

    /**
     * The Central Station's name proposal asks it too, of both names, before it renames: the row's reason (FR-249)
     * covers the current name through whyLeftAsItIs and the proposed one directly, and Apply renames only without one.
     */
    @Test
    public void testTheNameProposalAsksItFirst() throws Exception
    {
        String source = SourceOf.declaration(
            "private RenameProposals differences(List<MarklinLocomotive> parsedLocs, boolean partial, boolean log)");

        int current = source.indexOf("now = whyLeftAsItIs(here)");
        int proposed = source.indexOf("this.runningRouteDriving(to)");

        boolean itself = SourceOf.declaration("private String whyLeftAsItIs(").contains("runningRouteDriving(here.getName())");

        assertTrue(current > 0 && proposed > 0 && itself, "the Central Station's name proposal does not ask about both names"
            + " (CS3-B1, SVB-C2)");

        String apply = SourceOf.declaration("static int[] apply(Main ui, Locomotive only, Component c, RenameProposals asked,");
        int asks = apply.indexOf("f.whyNot(true)");
        int renames = apply.indexOf("ui.renameAsTheStation(c, r)", asks);

        assertTrue(asks > 0 && renames > asks, "the name proposal renames before it asks (OB-287)");

        // And again of both names just before the rename, as a route may have begun since the second read
        String renamed = SourceOf.declaration("static String renamed(Main ui, Component c, RenameProposals.Row r)");
        int again = renamed.indexOf("ui.refuseWhileARouteDrivesIt(c, newName)");
        assertTrue(renamed.contains("ui.refuseWhileARouteDrivesIt(c, currentName)") && again > 0
            && renamed.indexOf("renameLoc(", again) > again, "the rename does not ask of both names just before it");
    }

    /** The locomotive and route of this claim. */
    private static final String SYNCED = "GSR-B2 loc";
    private static final String SYNCED_ROUTE = "GSR-B2 route";

    /**
     * A Central Station sync does not re-address a locomotive a running route drives (OB-287): a route sends its
     * commands by NAME with delays between them, so a sync landing part-way along would send the rest to a different
     * decoder.  The sync's address step is asked directly, since the whole sync needs a station on the network.
     *
     * MUTATION: drop the `runningRouteDriving` clause from `MarklinControlStation.whyLeftAsItIs`, and this fails.
     */
    @Test
    public void testASyncDoesNotReAddressALocomotiveARouteDrives() throws Exception
    {
        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;

        try
        {
            // OPENED INSIDE THE TRY (OB-111).
            sandbox = LayoutSandbox.open();

            model = TestStation.simulated();

            model.newMM2Locomotive(SYNCED, 66);

            aRouteRunsDriving(model, SYNCED_ROUTE, SYNCED, 10000);

            assertNotNull(model.runningRouteDriving(SYNCED), "precondition: the model does not say the running route"
                + " drives the locomotive, so there is nothing for the sync to wait for");

            assertFalse(model.isAutonomyRunning(), "precondition: autonomy is busy, so the sync would wait for it and"
                + " this would say nothing about the route");

            // THE CENTRAL STATION'S DESCRIPTION: the same locomotive and decoder, at another address
            MarklinLocomotive fromTheStation = new MarklinLocomotive(model, 67, MarklinLocomotive.decoderType.MM2, SYNCED);

            // As a pressed Sync told to use the station's address marks it (FR-246)
            model.getLocByName(SYNCED).setTakenStationAddress(67);

            model.adoptCentralStationAddress(fromTheStation, new ArrayList<>());

            assertEquals(model.getLocByName(SYNCED).getAddress(), 66, "a Central Station sync moved a locomotive a"
                + " running route drives to another address - the route's remaining commands go to whatever decoder"
                + " answers there, another train or none (GSR-B2)");
        }
        finally
        {
            if (model != null)
            {
                endTheRoute(model, SYNCED_ROUTE);
                model.deleteLoc(SYNCED);
                model.stop();
            }

            if (sandbox != null) sandbox.close();
        }
    }

    /** The open window's Multi-Unit tab: ticks a member and presses Save; the first thing said. */
    private static String askedAtSaveWith(String member) throws Exception
    {
        SettingsWindow.tickMember(member);

        return SettingsWindow.askedAtSave().get(0);
    }

    /**
     * Opens the window on a multi-unit's own tab and gives the first thing said, or null when nothing was.  The window
     * is closed again.
     */
    private static String openingSaysNothing(TrainControlUI ui, Locomotive unit) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            assertTrue(SettingsWindow.open(ui, unit, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null),
                "precondition: the window did not open on a Central Station multi-unit");

            assertEquals(SettingsWindow.tabShowing(), 3, "the window did not show the Multi-Unit tab");

            assertFalse(SettingsWindow.saveIsLit(), "Save is lit on a Central Station multi-unit's read-only list");

            String said = answering.asked().isEmpty() ? null : answering.asked().get(0);

            SettingsWindow.closeIfOpen();

            return said;
        }
    }

    /** The multi-unit item at a menu's own level (set, edit or view), or null. */
    private static JMenuItem multiUnitItemIn(JPopupMenu menu)
    {
        List<String> texts = Arrays.asList(I18n.t("loc.ui.menuSetAsMultiUnit"),
            I18n.t("loc.ui.menuEditMultiUnitLocomotives"), I18n.t("loc.ui.menuViewMultiUnitLocomotives"));

        for (Component part : menu.getComponents())
        {
            if (part instanceof JMenuItem && !(part instanceof JMenu) && texts.contains(((JMenuItem) part).getText()))
            {
                return (JMenuItem) part;
            }
        }

        return null;
    }
}
