package org.traincontrol.automation;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.testng.annotations.Test;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import static org.testng.Assert.*;
import static org.traincontrol.base.Accessory.accessoryDecoderType.MM2;

/**
 * Layout's path locks and protecting signals (FR-343) through PathLocks alone, on a fake model: the order accessory
 * commands go out in, what a route preview notes without commanding anything, and when a signal's green needs asking.
 * `regression.testBothProtectingSignalsAreThrown` and `core.testAutonomyPathValidation` are its integration tests.
 */
public class testPathLocks
{
    /** A model holding these accessories by name, with no trains, answering nothing else. */
    private static ViewListener model(Map<String, Accessory> accessories)
    {
        return (ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "getAccessoryByName":
                        return accessories.get((String) args[0]);
                    case "isFeedbackSet":
                        return true;
                    default:
                        return defaultFor(method.getReturnType());
                }
            });
    }

    /** What a model answering nothing returns: zero, false or null. */
    private static Object defaultFor(Class<?> type)
    {
        return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
            : type == double.class ? (Object) 0.0 : null;
    }

    /** North, Middle and South joined one way, the first edge turning Switch 1, the second setting it straight. */
    private static Layout aLineAcrossOneSwitch(Map<String, Accessory> accessories) throws Exception
    {
        Layout layout = new Layout(model(accessories));

        layout.createPoint("North", true, "1");
        layout.createPoint("Middle", true, "2");
        layout.createPoint("South", true, "3");
        layout.createEdge("North", "Middle").addConfigCommand("Switch 1", Accessory.accessorySetting.TURN);
        layout.createEdge("Middle", "South").addConfigCommand("Switch 1", Accessory.accessorySetting.STRAIGHT);

        return layout;
    }

    /**
     * Releases go out before throws, by name within each, so a three-way turnout's second drive is never thrown first.
     *
     * MUTATION: swap the `1 : -1` in PathLocks.releasesBeforeThrows and this fails: throws come first.
     */
    @Test
    public void testReleasesGoOutBeforeThrows()
    {
        assertTrue(PathLocks.releasesBeforeThrows(false, true, "Z", "A") < 0, "a release goes before a throw");
        assertTrue(PathLocks.releasesBeforeThrows(true, false, "A", "Z") > 0, "a throw goes after a release");
        assertTrue(PathLocks.releasesBeforeThrows(true, true, "A", "Z") < 0, "two throws go by name");
        assertEquals(PathLocks.releasesBeforeThrows(false, false, "A", "A"), 0, "the same command is no order");
    }

    /**
     * A preview of a route that turns a switch and then sets it straight notes the conflict, and commands nothing.
     *
     * MUTATION: drop `preConfigure.configIsValid = false;` under "An opposite configuration" in PathLocks.configureEdge
     * and this fails: the route looks settable.  Or drop `preConfigure == null &&` from its stop check: so it does after a
     * stop (OB-805).
     */
    @Test
    public void testAPreviewNotesTwoSettingsOfOneSwitch() throws Exception
    {
        Map<String, Accessory> accessories = new HashMap<>();

        accessories.put("Switch 1", new MarklinAccessory(null, 1, Accessory.accessoryType.SWITCH, MM2, "Switch 1", false, 0));

        Layout layout = aLineAcrossOneSwitch(accessories);

        PathLocks.EdgeConfigurationState preview = layout.locks().new EdgeConfigurationState();

        assertTrue(layout.locks().configureEdge(layout.getEdge("North", "Middle"), preview), "the first edge previews");
        assertTrue(preview.configIsValid, "one setting of the switch is no conflict");

        layout.locks().configureEdge(layout.getEdge("Middle", "South"), preview);

        assertFalse(preview.configIsValid, "the second edge asks the switch the other way");
        assertEquals(preview.invalidConfigs.size(), 1, "the conflicting command is noted once: " + preview.invalidConfigs);
        assertFalse(accessories.get("Switch 1").isSwitched(), "a preview commands no accessory");

        layout.stopEveryTrainWhereItIs();
        PathLocks.EdgeConfigurationState later = layout.locks().new EdgeConfigurationState();
        for (Edge e : layout.getEdges()) layout.locks().configureEdge(e, later);
        assertFalse(later.configIsValid, "after a stop the conflict is no longer seen");
    }

    /**
     * A preview of an edge whose accessory the station does not have refuses that route, and leaves the railway valid.
     *
     * MUTATION: drop the `continue;` in PathLocks.configureEdge's preview branch for a missing accessory and this
     * fails: the whole railway is invalidated by a route only looked at.
     */
    @Test
    public void testAPreviewOfAMissingAccessoryRefusesOnlyTheRoute() throws Exception
    {
        Layout layout = aLineAcrossOneSwitch(new HashMap<>());

        PathLocks.EdgeConfigurationState preview = layout.locks().new EdgeConfigurationState();

        assertFalse(layout.locks().configureEdge(layout.getEdge("North", "Middle"), preview),
            "an edge commanding an accessory the station lacks cannot be set");
        assertFalse(preview.configIsValid, "the route is refused");
        assertNotNull(preview.errorMessage, "and says why");
        assertTrue(layout.isValid(), "a route only previewed leaves the railway valid: " + layout.getInvalidReason());
    }

    /**
     * A lock that fails before it takes any track, as the train is moved to the copy it sets off from, gives up the
     * train's trip: it can be sent again.
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, take out `else owner.journeys().endTrip(loc, mine)`.
     */
    @Test
    public void testALockThatFailsBeforeAnyTrackEndsTheTrip() throws Exception
    {
        Layout layout = aLineAcrossOneSwitch(new HashMap<>());
        Locomotive train = new MarklinLocomotive(null, 3, MarklinLocomotive.decoderType.MM2, "Train");
        IllegalStateException failure = new IllegalStateException("deliberate");
        Point stood = new Point("North turned", true, "1")
        {
            @Override
            public String getArrivedFrom()
            {
                throw failure;
            }
        };
        Trip trip = new Trip(java.util.Collections.singletonList(layout.createEdge("Middle", "North")), null);

        stood.reserve(train);

        try
        {
            layout.locks().configureAndLockPath(trip, train, stood, 0);
            fail("precondition: the lock did not fail");
        }
        catch (IllegalStateException thrown)
        {
            assertSame(thrown, failure, "precondition: the lock failed for another reason");
        }

        assertFalse(layout.runs().isAlreadyUnderway(train), "the train is still out on a trip that never began");
    }

    /**
     * The same when the look at the track fails, as for a program whose route names track that is not there: the train is
     * claimed by then (FR-372).
     *
     * MUTATION: in `PathLocks.configureAndLockPath`, start the `try` below the look again.
     */
    @Test
    public void testALookThatFailsEndsTheTrip() throws Exception
    {
        Layout layout = aLineAcrossOneSwitch(new HashMap<>());
        Locomotive train = new MarklinLocomotive(null, 3, MarklinLocomotive.decoderType.MM2, "Train");
        Trip trip = new Trip(java.util.Collections.singletonList(null), null);

        try
        {
            layout.locks().configureAndLockPath(trip, train, null, 0);
            fail("precondition: the look did not fail");
        }
        catch (NullPointerException thrown)
        {
            assertNotNull(thrown, "the program is told");
        }

        assertFalse(layout.runs().isAlreadyUnderway(train), "the train is still out on a trip that never began");
    }

    /**
     * Only a green command to a signal protecting an occupied platform takes protection off it.
     *
     * MUTATION: drop `commandingGreen &&` in PathLocks.clearsProtection and this fails: setting the signal red asks.
     */
    @Test
    public void testOnlyGreenOnAnOccupiedPlatformClearsProtection() throws Exception
    {
        Accessory signal = new MarklinAccessory(null, 5, Accessory.accessoryType.SIGNAL, MM2, "Signal 5", true, 0);
        Map<String, Accessory> accessories = new HashMap<>();

        accessories.put("Signal 5", signal);

        Layout layout = aLineAcrossOneSwitch(accessories);

        layout.getPoint("Middle").setProtectingSignal("Signal 5");

        assertFalse(layout.locks().clearsProtection(null, true), "no accessory protects nothing");
        assertFalse(layout.locks().clearsProtection(signal, true), "an empty platform has no protection to clear");

        Locomotive train = new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "Locks A");

        layout.getPoint("Middle").setLocomotive(train);

        assertTrue(layout.locks().protectsAnOccupiedSquare(signal), "the signal protects the occupied platform");
        assertTrue(layout.locks().clearsProtection(signal, true), "green would clear it");
        assertFalse(layout.locks().clearsProtection(signal, false), "red is the protective act");
    }
}
