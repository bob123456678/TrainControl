package unit;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.testng.Assert.assertEquals;
import org.testng.annotations.Test;
import org.traincontrol.gui.util.TrackPower;
import org.traincontrol.model.ViewListener;

/**
 * `TrackPower.turnOn` and `turnOnToSwitch` over a station that only notes what it is asked.  The questions, `ask` and
 * `askDuringARun`, are claimed at their doors: `ui.testStartingWithThePowerOff`, `ui.testADiagramClickAsksFirst`,
 * `ui.testDrivingFromTheKeyboard` and `ui.testTheKeyboardAsksDuringAnAutonomyRun`.
 */
public class testTrackPower
{
    private static final String WAIT = "wait for true at most 2000";

    /**
     * The power is sent on, then waited for within the limit; the answer is whether the station confirmed it.
     *
     * MUTATION: answer true whatever `waitForPowerState` says, or wait before `go`.
     */
    @Test
    public void testTurnOnAnswersWhetherTheStationConfirmed()
    {
        for (boolean confirms : new boolean[] {true, false})
        {
            List<String> asked = new ArrayList<>();

            assertEquals(TrackPower.turnOn(station(asked, false, confirms)), confirms, "the answer");
            assertEquals(asked, Arrays.asList("go", WAIT));
        }
    }

    /**
     * For an accessory: with no station on the network only the power is sent; with one it is waited for, and one that
     * does not confirm is logged with the accessory's address.
     *
     * MUTATION: wait without a network, log a confirmed power, or leave the address out.
     */
    @Test
    public void testForAnAccessoryAnUnconfirmedPowerIsLogged()
    {
        List<String> asked = new ArrayList<>();

        TrackPower.turnOnToSwitch(station(asked, false, false), 12);
        assertEquals(asked, Collections.singletonList("go"), "without a network");

        asked.clear();
        TrackPower.turnOnToSwitch(station(asked, true, true), 12);
        assertEquals(asked, Arrays.asList("go", WAIT), "confirmed");

        asked.clear();
        TrackPower.turnOnToSwitch(station(asked, true, false), 12);
        assertEquals(asked, Arrays.asList("go", WAIT, "layout.warnPowerNotConfirmed 12"), "not confirmed");
    }

    /** A station that notes the power commands, the waits and the log lines, and confirms the power or not. */
    private static ViewListener station(List<String> asked, boolean network, boolean confirms)
    {
        return (ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(), new Class<?>[] {ViewListener.class},
            (proxy, method, with) ->
        {
            switch (method.getName())
            {
                case "go": asked.add("go"); return null;
                case "waitForPowerState": asked.add("wait for " + with[0] + " at most " + with[1]); return confirms;
                case "getNetworkCommState": return network;
                case "logf": asked.add(with[0] + " " + ((Object[]) with[1])[0]); return null;
                default: throw new AssertionError("not asked before: " + method);
            }
        });
    }
}
