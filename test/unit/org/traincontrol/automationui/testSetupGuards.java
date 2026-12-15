package org.traincontrol.automationui;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import org.traincontrol.marklin.MarklinAccessory;
import static org.testng.Assert.*;

/**
 * `SetupGuards` on its own (FR-343): one page with a station at the end of a short line and a signal at address 20
 * beside it.  The editor's doors are in `core.testASignalGuardsItsStationAndTheNoticeNamesIt` and
 * `core.testAutonomySetupThroughTheStation`.
 */
public class testSetupGuards
{
    private static final TileKey STATION = new TileKey("only", 4, 2);

    private static final TileKey SIGNAL = new TileKey("only", 6, 2);

    private LayoutDiagram page;

    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws Exception
    {
        page = new LayoutDiagram("only", 8, 5, null, null);

        // type, x, y and the two addresses (0: none)
        Object[][] squares = { { componentType.FEEDBACK, 2, 2, 3, 9 }, { componentType.STRAIGHT, 3, 2, 0, 0 },
            { componentType.FEEDBACK, 4, 2, 7, 13 }, { componentType.SIGNAL, 6, 2, 20, 0 },
            { componentType.SIGNAL, 6, 4, 0, 0 }, { componentType.LAMP, 2, 4, 30, 0 } };

        for (Object[] at : squares)
        {
            page.addComponent((componentType) at[0], (Integer) at[1], (Integer) at[2], 0, 0, (Integer) at[3],
                (Integer) at[4], accessoryDecoderType.MM2, null);
        }

        // The accessory a control station links to a square drawn at an address: the signal at 20 and the lamp at 30
        for (int[] at : new int[][] { { 6, 2, 20 }, { 2, 4, 30 } })
        {
            page.getComponent(at[0], at[1]).setAccessory(new MarklinAccessory(null, at[2], Accessory.accessoryType.SIGNAL,
                accessoryDecoderType.MM2, "Signal " + at[2], false, 0));
        }

        page.setPageId("2");

        File folder = Files.createTempDirectory("fr343g").toFile();
        folder.deleteOnExit();

        session = new AutonomySession(folder);
        session.open(Collections.singletonList(page));
        session.initialize("Guards");
        session.stations().setStation(STATION, true);
        session.rebuild();
    }

    /**
     * A typed address is the signal drawn with it, found wherever it is on the diagram (FR-326).
     *
     * MUTATION: have `typedGuard` return the bare address and never the signal on the diagram, and this fails.
     */
    @Test
    public void testATypedAddressIsTheSignalOnTheDiagram()
    {
        GuardSignal typed = session.guards().typedGuard(20, null);

        assertEquals(typed.square, SIGNAL, "the typed address is not the signal drawn with it");
        assertEquals(typed.protocol, accessoryDecoderType.MM2, "the typed address did not take the signal's protocol");
        assertEquals(session.guards().squaresOf(typed), Collections.singletonList(SIGNAL), "the guard's squares");
        assertTrue(session.guards().guardAt(SIGNAL).sameDecoder(typed), "the signal's square is not the typed guard");
        assertNull(session.guards().guardAt(new TileKey("only", 6, 4)), "a signal with no address is a guard");
    }

    /**
     * With no protocol typed, a typed address takes that of the one signal carrying it, DCC as well as MM2 (FR-326).
     *
     * MUTATION: have `typedGuard` pick by MM2, the default, where only one signal carries the address, and this fails.
     */
    @Test
    public void testATypedAddressTakesTheProtocolOfItsOneSignal()
    {
        page.getComponent(6, 2).setProtocol(accessoryDecoderType.DCC);
        page.getComponent(6, 2).setAccessory(new MarklinAccessory(null, 20, Accessory.accessoryType.SIGNAL,
            accessoryDecoderType.DCC, "Signal 20 DCC", false, 0));

        GuardSignal typed = session.guards().typedGuard(20, null);

        assertEquals(typed.square, SIGNAL, "the typed address is not the DCC signal drawn with it");
        assertEquals(typed.protocol, accessoryDecoderType.DCC, "the typed address did not take the DCC signal's protocol");
    }

    /**
     * A guard is on one list of a station: added to the exit list, the entry list refuses it, and it is not added twice.
     *
     * MUTATION: in `addGuard`, skip the refusal of the station's other guard, and this fails.
     */
    @Test
    public void testAGuardIsOnOneListOfAStation()
    {
        GuardSignal guard = session.guards().typedGuard(20, null);

        assertNull(session.guards().addGuard(STATION, false, guard), "the exit guard was refused");
        assertEquals(session.guards().getProtectingSignals(STATION), Collections.singletonList(SIGNAL), "exit guards");
        assertEquals(session.guards().stationsGuardedBy(guard), Collections.singleton(STATION), "guarded stations");

        assertNotNull(session.guards().addGuard(STATION, true, guard), "the exit guard was made the entry guard too");
        assertTrue(session.guards().getEntrySignals(STATION).isEmpty(), "the refused entry guard was listed");
        assertNotNull(session.guards().addGuard(STATION, false, guard), "the exit guard was added twice");
        assertEquals(session.guards().getGuards(STATION, false).size(), 1, "the exit list");
    }

    /**
     * Taking a guard off says whether one was on the list.
     *
     * MUTATION: have `removeGuard` answer true where no guard was on the list, and this fails.
     */
    @Test
    public void testTakingAGuardOffSaysWhetherOneWasThere()
    {
        GuardSignal guard = session.guards().typedGuard(20, null);

        assertFalse(session.guards().removeGuard(STATION, false, guard), "a guard came off an empty list");

        session.guards().addGuard(STATION, false, guard);

        assertTrue(session.guards().removeGuard(STATION, false, guard), "the listed guard did not come off");
        assertTrue(session.guards().getGuards(STATION, false).isEmpty(), "the guard is still listed");
    }

    /**
     * Only a signal with an address can guard a station: not a signal without one, not a lamp, and not track.
     *
     * MUTATION: have `isPairableSignal` accept any accessory, whatever its type, and this fails.
     */
    @Test
    public void testOnlyASignalWithAnAddressIsPairable()
    {
        assertTrue(SetupGuards.isPairableSignal(page.getComponent(6, 2)), "the signal at address 20 cannot guard");
        assertFalse(SetupGuards.isPairableSignal(page.getComponent(6, 4)), "a signal with no address can guard");
        assertFalse(SetupGuards.isPairableSignal(page.getComponent(2, 4)), "a lamp at address 30 can guard");
        assertFalse(SetupGuards.isPairableSignal(page.getComponent(4, 2)), "a sensor can guard");
        assertFalse(SetupGuards.isPairableSignal(null), "an empty square can guard");
    }
}
