package core;

import examples.SimulatedStation;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.SetupGuards;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;

/**
 * `MarklinControlStation.getAutonomySetup()` without a window (FR-327): the setup is read from the layout folder the
 * pages came from, written through the editor's session and saved as the editor saves.  Also the coverage claim:
 * every row Station Settings shows and every setting the Autonomy tab writes has a facade getter and setter, or is on
 * an explicit list of what waits.  The window door is `ui.testAutonomySetupInTheApp`; the facade alone is
 * `org.traincontrol.automationui.testAutonomySetup`.
 */
public class testAutonomySetupThroughTheStation
{
    private static final String TRAIN = "FR327 train";

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation station;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        sandbox = null;

        try
        {
            sandbox = support.LayoutSandbox.open();
            station = support.TestStationAddress.withNoStation(() -> SimulatedStation.open());
            station.newMM2Locomotive(TRAIN, 61);
        }
        catch (Exception | Error e)
        {
            if (sandbox != null) sandbox.close();
            sandbox = null;
            throw e;
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (station != null) station.deleteLoc(TRAIN);
        if (sandbox != null) sandbox.close();
    }

    /**
     * A script sets station rows and globals and saves; a setup read again from the folder has them all.
     *
     * MUTATION: in `AutonomySetup.save`, skip `session.save()` and the reload reads the old values.
     */
    @Test
    public void testWritesSurviveASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");

        c.setMaxTrainLength(30);
        c.setPriority(3);
        c.setSpeedPercent(80);
        c.setHome(TRAIN);
        c.setMayChoose(false);
        setup.station("BottomMainB").setPreset(StationPreset.TERMINUS);
        setup.setDefaultLocSpeed(40);
        setup.setPrioritizeAfterMinutes(2);
        setup.save();

        AutonomySetup again = station.getAutonomySetup();
        AutonomySetup.Station read = again.station("bottommainc");

        assertEquals(read.getMaxTrainLength(), 30);
        assertEquals(read.getPriority(), 3);
        assertEquals(read.getSpeedPercent(), 80);
        assertEquals(read.getHome(), TRAIN);
        assertFalse(read.getMayChoose());
        assertEquals(again.station("BottomMainB").getPreset(), StationPreset.TERMINUS);
        assertEquals(again.getDefaultLocSpeed(), 40);
        assertEquals(again.getPrioritizeAfterMinutes(), 2);
    }

    /**
     * A locomotive the database lacks is refused by name, and an unknown station likewise.
     *
     * MUTATION: in `MarklinControlStation.StationHost.isLocomotive`, answer true and the unknown train is taken.
     */
    @Test
    public void testAnUnknownLocomotiveOrStationIsRefused() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();

        try
        {
            setup.station("BottomMainC").setHome("No such train");
            fail("an unknown locomotive was taken");
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.f("route.ui.frameNoSuchLocomotive", "No such train"));
        }

        try
        {
            setup.station("Ashby");
            fail("an unknown station was found");
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.f("autosetup.api.errorNoSuchStation", "Ashby"));
        }
    }

    /**
     * A bar on a side that is not one of the station's ways in is refused, as the editor offers no box for it.
     *
     * MUTATION: in `AutonomySetup.Station.setArrivalAllowed`, drop the ways-in refusal and the bar is refused as the
     * only way in.
     */
    @Test
    public void testABarOnASideThatIsNoWayInIsRefused() throws Exception
    {
        AutonomySetup.Station c = station.getAutonomySetup().station("BottomMainC");
        List<Side> ways = c.getArrivalSides();
        Side outside = null;

        for (Side side : Side.values()) if (!ways.contains(side)) outside = side;

        assertNotNull(outside, "precondition: BottomMainC has a side that is no way in");

        try
        {
            c.setArrivalAllowed(outside, false);
            fail("a bar on " + outside + " was taken; the ways in are " + ways);
        }
        catch (IllegalArgumentException e)
        {
            assertEquals(e.getMessage(), I18n.t("autosetup.ui.stationPicCannot"));
        }
    }

    /**
     * Guards added by address survive a save and a reload, the bare address as MM2 and the DCC one as DCC.
     *
     * MUTATION: in `SetupGuards.addGuard`, skip `setGuards` and the reload has neither guard.
     */
    @Test
    public void testAGuardSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();

        setup.station("BottomMainB").addExitGuard(1888);
        setup.station("BottomMainB").addEntryGuard(1889, Accessory.accessoryDecoderType.DCC);
        setup.save();

        AutonomySetup.Station read = station.getAutonomySetup().station("BottomMainB");

        assertTrue(read.getExitGuards().contains("1888"), "the exit guard after a reload: " + read.getExitGuards());
        assertTrue(read.getEntryGuards().contains("1889 DCC"), "the entry guard after a reload: " + read.getEntryGuards());
    }

    /**
     * A guard comes off by its address, once; Clear empties the other list.
     *
     * MUTATION: in `SetupGuards.removeGuard`, match the very guard (`g -> g == guard`) and the address finds none.
     */
    @Test
    public void testAGuardComesOffByItsAddress() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.addExitGuard(1777);
        b.addEntryGuard(1778);

        assertTrue(b.removeExitGuard(1777), "the guard on 1777 was not removed");
        assertFalse(b.removeExitGuard(1777), "a second removal found a guard");
        assertFalse(b.getExitGuards().contains("1777"), "the guard is still listed: " + b.getExitGuards());
        b.clearEntryGuards();
        assertTrue(b.getEntryGuards().isEmpty(), "Clear left " + b.getEntryGuards());
    }

    /**
     * A DCC guard on an address with no DCC signal drawn comes off by the bare address: the one listed is the one removed.
     *
     * MUTATION: in `AutonomySetup.Station.removeGuard`, always use `session.typedGuard(address, null)`; the bare address
     * reads MM2 and finds nothing.
     */
    @Test
    public void testADCCGuardComesOffByTheBareAddress() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.clearExitGuards();
        b.clearEntryGuards();
        b.addEntryGuard(1589, Accessory.accessoryDecoderType.DCC);

        assertTrue(b.removeEntryGuard(1589), "the DCC guard on 1589 was not removed by its address");
        assertTrue(b.getEntryGuards().isEmpty(), "the guard is still listed: " + b.getEntryGuards());
    }

    /**
     * An MM2 guard still comes off by the bare address after a DCC signal with that address is drawn.
     *
     * MUTATION: in `AutonomySetup.Station.removeGuard`, drop the `listed.size() == 1` choice for the drawn signal's
     * protocol only (`typedGuard(address, null)`); the drawn DCC signal makes the bare address read DCC.
     */
    @Test
    public void testAnMM2GuardComesOffByTheBareAddressWhenADCCSignalIsDrawn() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.clearExitGuards();
        b.clearEntryGuards();
        b.addExitGuard(1666);
        Runnable undraw = drawADCCSignal(1666);

        try
        {
            assertTrue(b.removeExitGuard(1666), "the MM2 guard on 1666 was not removed by its address");
            assertTrue(b.getExitGuards().isEmpty(), "the guard is still listed: " + b.getExitGuards());
        }
        finally
        {
            undraw.run();
        }
    }

    /**
     * With both protocols listed for an address, the bare remove takes the drawn signal's protocol, else MM2.
     *
     * MUTATION: in `AutonomySetup.Station.removeGuard`, take `listed.get(0)` whenever any is listed; the first added
     * (the MM2 one) goes where the DCC one was drawn.
     */
    @Test
    public void testTheBareRemoveWithBothProtocolsListedReadsTheDrawnProtocol() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.clearExitGuards();
        b.clearEntryGuards();
        b.addExitGuard(1603, Accessory.accessoryDecoderType.MM2);
        b.addExitGuard(1603, Accessory.accessoryDecoderType.DCC);
        b.addExitGuard(1604, Accessory.accessoryDecoderType.DCC);
        b.addExitGuard(1604, Accessory.accessoryDecoderType.MM2);
        Runnable undraw = drawADCCSignal(1603);

        try
        {
            assertTrue(b.removeExitGuard(1603), "the bare remove found nothing on 1603");
            assertTrue(b.removeExitGuard(1604), "the bare remove found nothing on 1604");
            assertEquals(b.getExitGuards(), Arrays.asList("1603", "1604 DCC"),
                "a DCC signal drawn at 1603 takes the DCC guard; with none drawn at 1604 the MM2 guard goes");
        }
        finally
        {
            undraw.run();
        }
    }

    /**
     * The protocol overloads add and remove one guard each, exit and entry, and leave the other protocol's guard.
     *
     * MUTATION: in `AutonomySetup.Station.addExitGuard(int, protocol)` pass null for the protocol, and likewise in each
     * of `addEntryGuard`, `removeExitGuard` and `removeEntryGuard`: each is red.
     */
    @Test
    public void testTheProtocolOverloadsAddAndRemoveTheGuardOfThatProtocol() throws Exception
    {
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");

        b.clearExitGuards();
        b.clearEntryGuards();
        b.addExitGuard(1611);
        b.addExitGuard(1611, Accessory.accessoryDecoderType.DCC);
        b.addEntryGuard(1612);
        b.addEntryGuard(1612, Accessory.accessoryDecoderType.DCC);
        assertEquals(b.getExitGuards(), Arrays.asList("1611", "1611 DCC"), "the exit guards added");
        assertEquals(b.getEntryGuards(), Arrays.asList("1612", "1612 DCC"), "the entry guards added");

        assertTrue(b.removeExitGuard(1611, Accessory.accessoryDecoderType.DCC), "the DCC exit guard was not removed");
        assertTrue(b.removeEntryGuard(1612, Accessory.accessoryDecoderType.DCC), "the DCC entry guard was not removed");
        assertEquals(b.getExitGuards(), Arrays.asList("1611"), "the exit guards left");
        assertEquals(b.getEntryGuards(), Arrays.asList("1612"), "the entry guards left");
        assertFalse(b.removeExitGuard(1611, Accessory.accessoryDecoderType.DCC), "a second DCC removal found a guard");
    }

    /** Draws the first signal as a DCC signal with this address; the returned call puts it back. */
    private static Runnable drawADCCSignal(int address) throws Exception
    {
        for (String page : station.getLayoutListByName())
        {
            for (LayoutDiagramComponent each : station.getLayout(page).getAll())
            {
                if (SetupGuards.isPairableSignal(each) && each.getAddress() > 0)
                {
                    int was = each.getAddress();
                    Accessory.accessoryDecoderType protocol = each.getProtocol();
                    each.setLogicalAddress(address, Accessory.accessoryDecoderType.DCC, false);
                    each.setProtocol(Accessory.accessoryDecoderType.DCC);
                    return () ->
                    {
                        try
                        {
                            each.setLogicalAddress(was, protocol, false);
                            each.setProtocol(protocol);
                        }
                        catch (Exception e)
                        {
                            throw new IllegalStateException(e);
                        }
                    };
                }
            }
        }

        throw new AssertionError("precondition: test_layout draws a signal");
    }

    /**
     * A guard on a switch's address is kept, and the guard window's warning is logged, as a script has no dialog (D381).
     *
     * MUTATION: in `AutonomySetup.Station.addGuard`, drop the log and no warning is logged.
     */
    @Test
    public void testAGuardOnASwitchsAddressIsKeptWithAWarning() throws Exception
    {
        LayoutDiagramComponent turnout = null;

        for (String page : station.getLayoutListByName())
        {
            for (LayoutDiagramComponent each : station.getLayout(page).getAll())
            {
                if (turnout == null && each.isSwitch() && each.getAddress() > 0) turnout = each;
            }
        }

        assertNotNull(turnout, "precondition: test_layout draws a switch");
        String label = new GuardSignal(turnout.getAddress(), turnout.getProtocol(), null).label();
        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");
        final LayoutDiagramComponent drawn = turnout;
        List<String> logged = loggedWhile(() -> b.addExitGuard(drawn.getAddress(), drawn.getProtocol()));

        assertTrue(b.getExitGuards().contains(label), "the guard on the switch was not kept: " + b.getExitGuards());
        assertTrue(logged.contains(I18n.f("autosetup.ui.warnGuardIsASwitch", label)), "no warning in " + logged);
    }

    /** What the station logs while this runs. */
    private static List<String> loggedWhile(Runnable action)
    {
        List<String> logged = new ArrayList<>();
        java.util.logging.Handler tap = support.LogTap.messagesInto(logged);
        java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).addHandler(tap);

        try
        {
            action.run();
        }
        finally
        {
            java.util.logging.Logger.getLogger(MarklinControlStation.class.getName()).removeHandler(tap);
        }

        return logged;
    }

    /**
     * A switch that is only in the accessory list, drawn on no page, is a guard with no warning (MT-1158).
     *
     * MUTATION: in `SetupGuards.isSwitchAddress`, answer true for a listed switch, and a warning is logged.
     */
    @Test
    public void testAListedSwitchDrawnNowhereIsNoWarning() throws Exception
    {
        int address = 987;
        Accessory.accessoryDecoderType mm2 = Accessory.accessoryDecoderType.MM2;

        station.getAccessoryState(address, mm2);

        assertTrue(station.getAccessoryByAddressIfPresent(address, mm2).isSwitch(), "precondition: no listed switch");

        AutonomySetup.Station b = station.getAutonomySetup().station("BottomMainB");
        String label = new GuardSignal(address, mm2, null).label();
        List<String> logged = loggedWhile(() -> b.addExitGuard(address, mm2));

        assertTrue(b.getExitGuards().contains(label), "the guard was not kept");
        assertFalse(logged.contains(I18n.f("autosetup.ui.warnGuardIsASwitch", label)), "a switch drawn nowhere was warned about: " + logged);
    }

    /**
     * A renamed station is found by its new name after a save and a reload, the old name is gone, and its caption
     * follows it, as captions point at the square.
     *
     * MUTATION: in `AutonomySession.setPointName`, skip `store.setPointName` and the new name is unknown.
     */
    @Test
    public void testARenameSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        boolean captioned = setup.station("BottomMainA").hasCaption();

        setup.station("BottomMainA").setName("Bottom Main A");
        setup.save();

        try
        {
            AutonomySetup again = station.getAutonomySetup();

            assertEquals(again.station("bottom main a").getName(), "Bottom Main A");
            assertFalse(again.getStationNames().contains("BottomMainA"), "the old name is still there");
            assertEquals(again.station("Bottom Main A").hasCaption(), captioned, "the caption did not follow the name");
        }
        finally
        {
            AutonomySetup back = station.getAutonomySetup();
            back.station("Bottom Main A").setName("BottomMainA");
            back.save();
        }
    }

    /**
     * A station's captions come off, and Show Caption puts one back where the editor would, kept by a save; a station
     * made by a script gets its caption as the editor's Station Settings box gives one.
     *
     * MUTATION: in `AutonomySetup.caption`, skip `placeCaption` and no caption comes back.
     */
    @Test
    public void testACaptionComesOffAndBack() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");

        assertTrue(c.hasCaption(), "precondition: test_layout shows BottomMainC's name");
        assertTrue(c.removeCaptions() > 0);
        assertFalse(c.hasCaption(), "a caption stayed");

        c.showCaption();
        assertTrue(c.hasCaption(), "Show Caption put none");
        c.removeCaptions();
        c.setStopsAndRunsThrough(true, true);
        assertTrue(c.hasCaption(), "a station set by a script has no caption, unlike the editor's");
        c.removeCaptions();
        c.setPreset(StationPreset.TERMINUS);
        assertTrue(c.hasCaption(), "a preset set by a script gives no caption, unlike the editor's");
        setup.save();

        assertTrue(station.getAutonomySetup().station("BottomMainC").hasCaption(), "the save lost the caption");
    }

    /**
     * A page the track diagram does not have is refused with the diagram's sentence, where it has others too.
     *
     * MUTATION: in `AutonomySetup.page`, invert the name test and the unknown page reads as enabled.
     */
    @Test
    public void testAnUnknownPageIsRefusedBesideRealOnes()
    {
        AutonomySetup setup = station.getAutonomySetup();
        assertFalse(setup.getPageNames().isEmpty(), "precondition: the sample layout has pages");

        try
        {
            setup.isPageEnabled("Nowhere");
            fail("an unknown page was read");
        }
        catch (IllegalArgumentException refused)
        {
            assertEquals(refused.getMessage(), I18n.f("layout.ui.errorLayoutPageDoesNotExist", "Nowhere"));
        }
    }

    /**
     * A page switched off is kept by a save, as the editor's Exclude This Page box keeps it.
     *
     * MUTATION: in `AutonomySetup.setPageEnabled`, pass `enabled` unturned and the page stays on.
     */
    @Test
    public void testAPageSwitchedOffSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String page = setup.getPageNames().get(0);

        assertTrue(setup.isPageEnabled(page), "precondition: the first page is on");
        setup.setPageEnabled(page, false);
        setup.save();

        try
        {
            assertFalse(station.getAutonomySetup().isPageEnabled(page), "the page came back on");
        }
        finally
        {
            AutonomySetup back = station.getAutonomySetup();
            back.setPageEnabled(page, true);
            back.save();
        }
    }

    /**
     * The bulk tools do what the editor's do: each count is what was there, and afterwards none is left.
     *
     * MUTATION: in `AutonomySetup.clearEveryHome`, call `clearEveryMaxTrainLength` and the home stays.
     */
    @Test
    public void testTheBulkToolsAreTheEditors() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");

        c.setMaxTrainLength(30);
        c.setHome(TRAIN);

        assertTrue(setup.clearEveryMaxTrainLength() >= 1);
        assertEquals(c.getMaxTrainLength(), 0, "a maximum stayed");
        assertTrue(setup.clearEveryHome() >= 1);
        assertNull(c.getHome(), "a home stayed");
        assertEquals(setup.clearEveryHome(), 0, "a second clear found homes");
        assertTrue(setup.allowEveryPath() >= 0);
        assertEquals(setup.allowEveryPath(), 0, "a second Allow Every Path opened more");
        setup.clearEveryTrackLength();
        assertEquals(setup.clearEveryTrackLength(), 0, "a second clear found lengths");
        assertTrue(setup.homeEveryPlacedTrain() >= 0);
    }

    /**
     * A configuration made, renamed and deleted through the setup is on disk at once, as the Autonomy tab's are: a setup
     * read again from the folder lists it, under its new name, then not at all.
     *
     * MUTATION: in `AutonomySetup.copyConfiguration`, skip `s.save()` and the reload lists no copy.
     */
    @Test
    public void testAConfigurationIsOnDiskAtOnce() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String inUse = setup.getActiveConfiguration();

        setup.saveConfigurationAs("API copy");

        try
        {
            assertTrue(station.getAutonomySetup().getConfigurationNames().contains("API copy"), "the copy is not saved");
            station.getAutonomySetup().renameConfiguration("API copy", "API night");
            assertTrue(station.getAutonomySetup().getConfigurationNames().contains("API night"), "the rename is not saved");
        }
        finally
        {
            AutonomySetup back = station.getAutonomySetup();
            for (String name : back.getConfigurationNames()) if (name.startsWith("API ")) back.deleteConfiguration(name);
        }

        AutonomySetup again = station.getAutonomySetup();

        assertFalse(again.getConfigurationNames().contains("API night"), "the delete is not saved");
        assertEquals(again.getActiveConfiguration(), inUse, "the configuration in use did not come back");
    }

    /**
     * An import and a choice of the configuration in use are on disk at once, as the Autonomy tab's are: a setup read
     * again from the folder lists the import as the one in use, then the one chosen after it.
     *
     * MUTATION: in `AutonomySetup.importConfiguration`, skip `setActiveConfiguration(toLoad)` and the import is not in
     * use.  MUTATION: in `AutonomySetup.setActiveConfiguration`, skip `s.save()` and the choice is gone on a reload.
     */
    @Test
    public void testAnImportAndAChoiceAreOnDiskAtOnce() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String inUse = setup.getActiveConfiguration();
        File file = File.createTempFile("fr327", ".json");
        file.deleteOnExit();
        setup.exportConfiguration(inUse, file);

        try
        {
            setup.importConfiguration("API import", file);
            AutonomySetup again = station.getAutonomySetup();
            assertTrue(again.getConfigurationNames().contains("API import"), "the import is not saved");
            assertEquals(again.getActiveConfiguration(), "API import", "the import is not the one in use");
            again.setActiveConfiguration(inUse);
            assertEquals(station.getAutonomySetup().getActiveConfiguration(), inUse, "the choice is not saved");
        }
        finally
        {
            chooseAndDrop(inUse, "API import");
        }
    }

    /** `inUse` chosen again on a setup read from the folder, and `name` deleted where it is listed. */
    private static void chooseAndDrop(String inUse, String name) throws Exception
    {
        AutonomySetup back = station.getAutonomySetup();
        back.setActiveConfiguration(inUse);
        if (back.getConfigurationNames().contains(name)) back.deleteConfiguration(name);
    }

    /**
     * Export first saves the program's unsaved changes, as `save` does: a setting, and then an Unavailable while
     * occupied list, each written alone and not saved, are on disk after an Export.
     *
     * MUTATION: in `AutonomySetup.putGlobal`, skip `s.touched()` and a setup read again has the old speed.
     * MUTATION: in `AutonomySetup.Station.setUnavailableWhileOccupied`, skip `s.touched()` and it has the old list.
     */
    @Test
    public void testAnExportSavesASettingAndAnUnavailableListFirst() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String inUse = setup.getActiveConfiguration();
        AutonomySetup.Station c = setup.station("BottomMainC");
        int speed = setup.getDefaultLocSpeed();
        List<String> was = c.getUnavailableWhileOccupied();
        List<String> wanted = new ArrayList<>(was);
        wanted.add("BottomCrossover");
        File file = File.createTempFile("fr327", ".json");
        file.deleteOnExit();

        try
        {
            setup.setDefaultLocSpeed(speed + 3);
            setup.exportConfiguration(inUse, file);
            assertEquals(station.getAutonomySetup().getDefaultLocSpeed(), speed + 3, "Export did not save the speed");

            c.setUnavailableWhileOccupied(wanted);
            setup.exportConfiguration(inUse, file);
            assertTrue(station.getAutonomySetup().station("BottomMainC").getUnavailableWhileOccupied()
                .contains("BottomCrossover"), "Export did not save the Unavailable while occupied list");
        }
        finally
        {
            setup.setDefaultLocSpeed(speed);
            c.setUnavailableWhileOccupied(was);
            setup.save();
        }
    }

    /**
     * An import from a railway with a page this one lacks says so in the log, as the tab says it in a dialog.
     *
     * MUTATION: in `AutonomySetup.importConfiguration`, invert `!notHere.isEmpty()` and nothing is said.
     */
    @Test
    public void testAnImportSaysWhichPagesItLeftOut() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String inUse = setup.getActiveConfiguration();
        File file = File.createTempFile("fr327", ".json");
        file.deleteOnExit();
        setup.exportConfiguration(inUse, file);
        org.json.JSONObject bundle = new org.json.JSONObject(new String(Files.readAllBytes(file.toPath()),
            StandardCharsets.UTF_8));
        bundle.getJSONObject("shared").getJSONObject("pages").put("99", "Nowhere Yard");
        Files.write(file.toPath(), bundle.toString().getBytes(StandardCharsets.UTF_8));

        try
        {
            List<String> logged = loggedWhile(() ->
            {
                try
                {
                    setup.importConfiguration("API yard", file);
                }
                catch (java.io.IOException e)
                {
                    throw new java.io.UncheckedIOException(e);
                }
            });
            assertTrue(logged.contains(I18n.f("autosetup.ui.warnImportPagesNotHere", "Nowhere Yard")),
                "the page left out is not said: " + logged);
        }
        finally
        {
            chooseAndDrop(inUse, "API yard");
        }
    }

    /**
     * Clear Locomotives through the setup takes every train off, and a save keeps it so: a setup read again finds none.
     *
     * MUTATION: in `AutonomySetup.clearEveryPlacement`, return 0 without clearing and the reload finds the trains.
     */
    @Test
    public void testClearLocomotivesSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        String inUse = setup.getActiveConfiguration();
        setup.saveConfigurationAs("API trains");

        try
        {
            assertEquals(setup.getActiveConfiguration(), "API trains", "precondition: the copy is in use");
            assertTrue(setup.clearEveryPlacement() >= 1, "precondition: the sample layout places trains");
            setup.save();
            assertEquals(station.getAutonomySetup().clearEveryPlacement(), 0, "a train came back on a reload");
        }
        finally
        {
            chooseAndDrop(inUse, "API trains");
        }
    }

    private static void refusedWith(String message, org.testng.Assert.ThrowingRunnable write)
    {
        assertEquals(expectThrows(IllegalArgumentException.class, write).getMessage(), message);
    }

    /**
     * A link is named by its square, as the editor's messages show one, and is named, switched off with its partner,
     * paired and unpaired as its right-click menu does; a save and a reload keep it all.  A square with no link, a
     * square that is not one, and a link paired with itself are refused.
     *
     * MUTATION: in `AutonomySetup.setLinkUsed`, pass `used` unturned and the link stays in use.
     */
    @Test
    public void testLinksSurviveASaveAndAReload() throws Exception
    {
        String main = "1 - Main 14,5", bottom = "2 - Bottom 10,9", spare = "1 - Main 0,0", other = "1 - Main 3,6";
        AutonomySetup setup = station.getAutonomySetup();
        assertTrue(setup.getLinks().containsAll(Arrays.asList(main, bottom, spare, other)), "links: " + setup.getLinks());
        assertEquals(setup.getLinkPartner(main), bottom, "precondition: the sample pairs these");

        try
        {
            setup.setLinkName(main, "To Bottom");
            setup.setLinkUsed(main, false);
            setup.pairLinks(spare, other);
            setup.save();

            AutonomySetup again = station.getAutonomySetup();
            assertEquals(again.getLinkName(" 1 - Main 14,5 "), "To Bottom");
            assertFalse(again.isLinkUsed(bottom), "the partner of a link switched off is in use");
            assertEquals(again.getLinkPartner(other), spare);
            assertTrue(again.isLinkUsed(spare) && again.isLinkUsed(other), "a pairing switches both on");
            again.unpairLink(spare);
            assertNull(again.getLinkPartner(other), "unpaired");

            refusedWith(I18n.f("autosetup.api.errorNotALink", "1 - Main 1,1"), () -> again.setLinkName("1 - Main 1,1", "X"));
            refusedWith(I18n.f("autosetup.api.errorNoSuchSquare", "Main"), () -> again.getLinkName("Main"));
            refusedWith(I18n.f("autosetup.api.errorLinksDoNotPair", spare, spare), () -> again.pairLinks(spare, spare));
        }
        finally
        {
            AutonomySetup back = station.getAutonomySetup();
            back.unpairLink(spare);
            back.setLinkName(main, null);
            back.setLinkUsed(main, true);
            back.setLinkUsed(spare, false);
            back.setLinkUsed(other, false);
            back.save();
        }
    }

    /**
     * A One-Way Run from the switch east of BottomMainC to the track west of it leaves the station only westward, as
     * the editor's tool does; its May depart sets it back both ways.  The same square twice, and an ignored first
     * square, are refused.
     *
     * MUTATION: in `AutonomySetup.setOneWayRun`, swap `start` and `end` and the station departs east only.
     */
    @Test
    public void testAOneWayRunAndMayDepartSurviveASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station c = setup.station("BottomMainC");
        assertEquals(c.getRoads(), Collections.singletonList(Arrays.asList(Side.E, Side.W)));

        try
        {
            assertTrue(setup.setOneWayRun("1 - Main 21,14", "1 - Main 17,14") > 0, "nothing changed");
            setup.save();
            assertEquals(station.getAutonomySetup().station("BottomMainC").getDepartToward(Side.W, Side.E),
                Collections.singletonList(Side.W));

            refusedWith(I18n.t("autosetup.ui.oneWaySameSquare"), () -> setup.setOneWayRun("1 - Main 19,14", "1 - Main 19,14"));
            refusedWith(I18n.t("autosetup.ui.infoTileIgnored"), () -> setup.setOneWayRun("1 - Main 30,30", "1 - Main 19,14"));
        }
        finally
        {
            c.setDepartToward(Side.E, Side.W, null);
            setup.save();
        }

        assertEquals(station.getAutonomySetup().station("BottomMainC").getDepartToward(Side.E, Side.W),
            Arrays.asList(Side.E, Side.W), "May depart did not open it both ways");
    }

    /**
     * May depart offers the window's choices only: a road whose track runs out one way is refused with the window's
     * reason, a road the station does not have or an end it does not have are refused, and so is a square that is no
     * station.
     *
     * MUTATION: in `AutonomySetup.Station.setDepartToward`, drop the forced-road refusal and the parking track opens.
     */
    @Test
    public void testMayDepartRefusesWhatTheWindowGrays()
    {
        AutonomySetup setup = station.getAutonomySetup();
        AutonomySetup.Station parking = setup.station("ParkingTrack10");
        assertEquals(parking.getDepartToward(Side.N, Side.S), Collections.singletonList(Side.S));

        refusedWith(I18n.f("autosetup.ui.flyDepartForced", I18n.t("autosetup.ui.sideN")),
            () -> parking.setDepartToward(Side.N, Side.S, null));
        refusedWith(I18n.t("autosetup.ui.stationPicCannot"),
            () -> setup.station("BottomMainC").setDepartToward(Side.N, Side.S, null));
        refusedWith(I18n.t("autosetup.ui.stationPicCannot"),
            () -> setup.station("BottomMainC").setDepartToward(Side.E, Side.W, Side.N));
        refusedWith(I18n.t("autolayout.rules.notAStation"),
            () -> setup.station("BottomMainAPre").setDepartToward(Side.E, Side.W, Side.E));
        assertEquals(parking.getDepartToward(Side.N, Side.S), Collections.singletonList(Side.S), "a refusal wrote");
    }

    /**
     * Mass Assign Lengths' steps on a page, as the editor walks them: a piece answered leaves the list, the switches
     * answered together leave it, and a save and a reload keep both; a length out of the editor's range is refused.
     *
     * MUTATION: in `AutonomySetup.Piece.setLength`, answer the switches with `sharedSquaresNeedingALengthOn` and they
     * stay on the list.
     */
    @Test
    public void testMassAssignLengthsSurvivesASaveAndAReload() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();
        List<AutonomySetup.Piece> pieces = setup.getPiecesNeedingALength("1 - Main");
        AutonomySetup.Piece first = pieces.get(0);
        AutonomySetup.Piece switches = pieces.stream().filter(p -> p.getKind() == AutonomySetup.PieceKind.SWITCHES)
            .findFirst().orElse(null);
        assertEquals(first.getKind(), AutonomySetup.PieceKind.TRACK);
        assertNotNull(switches, "precondition: the sample has switches with no length");
        assertEquals(first.getFrom() + " to " + first.getTo(), "1 - Main 2,1 to 1 - Main 1,1", "the sample's first piece");
        assertNull(switches.getFrom(), "the switches have an end");

        refusedWith(I18n.t("autosetup.api.errorLengthOutOfRange"), () -> first.setLength(1000));
        assertTrue(first.setLength(7), "the piece was not written");
        assertFalse(first.setLength(9), "a piece measured meanwhile was written again");
        assertTrue(switches.setLength(3), "the switches were not written");
        setup.save();

        List<String> left = new ArrayList<>();
        for (AutonomySetup.Piece piece : station.getAutonomySetup().getPiecesNeedingALength("1 - Main"))
            left.add(piece.getKind() + " " + piece.getSquares());
        assertFalse(left.contains("TRACK " + first.getSquares()), "the piece still needs a length");
        assertFalse(left.contains("SWITCHES " + switches.getSquares()), "the switches still need a length");
    }

    /**
     * Without a window, pausing a train pauses it and records it in the setup, saved at once; setting it going undoes
     * both.
     *
     * MUTATION: in `MarklinControlStation.StationHost.setActive`, record the setup alone without a window and the train
     * itself is not paused.
     */
    @Test
    public void testPausingATrainWithoutAWindowPausesItAndSavesIt() throws Exception
    {
        AutonomySetup setup = station.getAutonomySetup();

        try
        {
            setup.setLocomotiveActive(TRAIN, false);
            assertTrue(station.getAutonomySetup().getPausedLocomotives().contains(TRAIN), "not saved");
            assertTrue(station.getLocByName(TRAIN).isAutonomyPaused(), "the train goes on");
        }
        finally
        {
            setup.setLocomotiveActive(TRAIN, true);
        }

        assertFalse(station.getAutonomySetup().getPausedLocomotives().contains(TRAIN));
        assertFalse(station.getLocByName(TRAIN).isAutonomyPaused());
    }

    /** Each Station Settings row, by its label key or section mark, then the facade's getter and setter, and others. */
    private static final String[] ROWS = {
        "autosetup.ui.stationTurning getMayTurn setTurning",
        "stops getStops setStopsAndRunsThrough",
        "runsThrough getRunsThrough setStopsAndRunsThrough",
        "autosetup.ui.menuAutoDestination getMayChoose setMayChoose",
        "autosetup.ui.stationName getName setName",
        "autosetup.ui.stationMaxLength getMaxTrainLength setMaxTrainLength",
        "autosetup.ui.menuArrivalsGroup getBarredArrivals setArrivalAllowed",
        "autosetup.ui.stationHome getHome setHome",
        "autosetup.ui.stationPriority getPriority setPriority",
        "autosetup.ui.stationSpeed getSpeedPercent setSpeedPercent",
        "autosetup.ui.stationWhich getWhichTrains setAllowedTrains",
        "autosetup.ui.stationUnavailable getUnavailableWhileOccupied setUnavailableWhileOccupied",
        "autosetup.ui.stationDepart getRoads getDepartToward setDepartToward",
        "presets getPreset setPreset",
        "exitGuard getExitGuards addExitGuard removeExitGuard clearExitGuards",
        "entryGuard getEntryGuards addEntryGuard removeEntryGuard clearEntryGuards",
    };

    /** Rows that wait for a later step. */
    private static final Set<String> LATER = new LinkedHashSet<>();

    /** The Autonomy tab's settings that wait, by Layout setter. */
    private static final Set<String> LATER_ON_THE_TAB = new LinkedHashSet<>();

    /** What 3.1.7 adds, listed so it is visible rather than silently missing. */
    static final List<String> FOR_3_1_7 = Collections.emptyList();

    /** The editor's tools the facade has, beside the rows: captions, pages and the bulk tools. */
    private static final String[] TOOLS = {"Station hasCaption showCaption removeCaptions",
        "AutonomySetup getPageNames isPageEnabled setPageEnabled allowEveryPath clearEveryTrackLength "
            + "clearEveryMaxTrainLength clearEveryHome homeEveryPlacedTrain getConfigurationNames getActiveConfiguration "
            + "newConfiguration saveConfigurationAs renameConfiguration deleteConfiguration exportConfiguration "
            + "importConfiguration setActiveConfiguration clearEveryPlacement getPiecesNeedingALength getLinks getLinkName "
            + "setLinkName isLinkUsed setLinkUsed getLinkPartner pairLinks unpairLink setOneWayRun getPausedLocomotives "
            + "setLocomotiveActive"};

    private static Set<String> named(Class<?> type)
    {
        Set<String> names = new LinkedHashSet<>();
        for (Method method : type.getMethods()) names.add(method.getName());
        return names;
    }

    private static String source(String path) throws Exception
    {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    /**
     * Every row Station Settings builds (its `rowOf`, `typedRow`, `numberRow` labels, `guardRow` and `section` marks, and
     * the preset buttons) and every Layout setter the Autonomy tab calls has a facade getter and setter, or is on a list
     * of what waits.  A source walk of the two windows plus reflection on the facade, so a new row fails here.
     *
     * MUTATION: rename `AutonomySetup.Station.setPriority` and this fails naming the priority row.
     */
    @Test
    public void testEverySettingTheEditorShowsHasAGetterAndASetter() throws Exception
    {
        String window = source("src/org/traincontrol/gui/autonomyeditor/StationSettingsForm.java");
        Set<String> rows = new LinkedHashSet<>();
        Matcher labels = Pattern.compile("\\b(?:rowOf|typedRow|numberRow)\\(\"([\\w.]+)\"").matcher(window);
        while (labels.find()) rows.add(labels.group(1));
        Matcher marks = Pattern.compile("\\b(?:guardRow\\([^,]+,|section\\([^,]+, mark\\()\\s*\"(\\w+)\"").matcher(window);
        while (marks.find()) rows.add(marks.group(1));
        if (window.contains("StationPreset.values()")) rows.add("presets");

        assertTrue(rows.size() >= ROWS.length, "the walk found too few rows: " + rows);

        Map<String, String[]> pairs = new HashMap<>();
        for (String row : ROWS) pairs.put(row.split(" ")[0], row.split(" "));
        Set<String> station = named(AutonomySetup.Station.class);
        List<String> missing = new ArrayList<>();

        for (String row : rows)
        {
            if (LATER.contains(row)) continue;
            String[] pair = pairs.get(row);
            if (pair == null || !station.containsAll(Arrays.asList(pair).subList(1, pair.length))) missing.add(row);
        }

        String tab = source("src/org/traincontrol/gui/autonomy/AutonomySettingsTab.java");
        Set<String> facade = named(AutonomySetup.class);
        Matcher setters = Pattern.compile("(?:getAutoLayout\\(\\)\\s*\\.|-> auto\\.|Layout::)set(\\w+)\\b").matcher(tab);
        int seen = 0;

        while (setters.find())
        {
            seen++;
            String name = setters.group(1).equals("MaxLocInactiveSeconds") ? "PrioritizeAfterMinutes" : setters.group(1);
            if (LATER_ON_THE_TAB.contains(name)) continue;
            boolean read = facade.contains("get" + name) || facade.contains("is" + name);
            if (!read || !facade.contains("set" + name)) missing.add("Autonomy tab: " + setters.group(1));
        }

        assertTrue(seen >= 12, "the walk found too few Autonomy tab settings: " + seen);
        assertTrue(facade.contains("isSimulate"), "Simulate is shown on the tab, read only");
        for (String tool : TOOLS)
        {
            List<String> calls = new ArrayList<>(Arrays.asList(tool.split(" ")));
            calls.removeAll(named(calls.remove(0).equals("Station") ? AutonomySetup.Station.class : AutonomySetup.class));
            missing.addAll(calls);
        }

        assertTrue(missing.isEmpty(), "no facade getter and setter for " + missing + "; add one, or list it as waiting");
    }
}
