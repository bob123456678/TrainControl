package org.traincontrol.gui;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/**
 * `WindowSetupHost` with a fake window and a fake station: each answer of the setup's host is the window's, made where
 * the window wants it.  The integration test, with the real window, is
 * `ui.testAutonomySetupInTheApp.testTheStationsSetupIsTheWindowsOwn`.
 */
public class testWindowSetupHost
{
    private static final Locomotive TRAIN = new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "Host train");

    /** What the fakes answer, by method name; unset booleans are false. */
    private final Map<String, Object> answers = new HashMap<>();

    /** Each call to the fake window, with its arguments and whether it came on the event thread. */
    private final List<String> calls = Collections.synchronizedList(new ArrayList<>());

    private WindowSetupHost host;

    @BeforeMethod
    public void setUp()
    {
        answers.clear();
        calls.clear();
        host = new WindowSetupHost(fake(WindowSetupHost.Main.class, true), fake(ViewListener.class, false));
    }

    @SuppressWarnings("unchecked")
    private <T> T fake(Class<T> type, boolean recorded)
    {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) ->
        {
            if (recorded) calls.add(method.getName() + (args == null ? "" : Arrays.toString(args))
                + (SwingUtilities.isEventDispatchThread() ? " on the event thread" : ""));

            Object answer = answers.get(method.getName());
            return answer == null && method.getReturnType() == boolean.class ? false : answer;
        });
    }

    /** The window's calls, once the event thread has done what was posted to it. */
    private List<String> calls() throws Exception
    {
        SwingUtilities.invokeAndWait(() -> { });
        return new ArrayList<>(calls);
    }

    /**
     * The run gate, the Atomic Routes refusal and the configuration steps are the window's; the database and the railway
     * are the station's.
     *
     * MUTATION: in `whyAnEditHoldsTheSetup`, answer null, or in `isLocomotive`, answer true, and this fails.
     */
    @Test
    public void testEachAnswerIsTheWindowsOrTheStations() throws Exception
    {
        answers.put("whyEditingHoldsARun", "an editor");
        answers.put("aRunHoldsTheSetup", true);
        answers.put("whyNonAtomicRoutesAreRefused", "routes");
        answers.put("getActiveDiagramConfiguration", "Evening");

        assertEquals(host.whyAnEditHoldsTheSetup(), "an editor");
        assertTrue(host.running());
        assertEquals(host.whyNonAtomicRoutesAreRefused(), "routes");
        assertEquals(host.runningConfiguration(), "Evening");
        assertFalse(host.isLocomotive("Host train"), "a train the station does not have");
        assertFalse(host.simulating(), "simulating with no railway");

        answers.put("getLocByName", TRAIN);
        assertTrue(host.isLocomotive("Host train"));
        assertNotNull(host.model());

        host.captureRunningLayout();
        host.configurationRenamed("Evening", "Night");
        host.configurationDeleted();
        host.configurationsChanged();

        assertTrue(calls().containsAll(Arrays.asList("captureRunningLayout", "autonomySetupRenamed[Evening, Night]",
            "autonomySetupDeleted", "configurationsChanged")), calls().toString());
    }

    /**
     * A load is false where the window has no Autonomy tab; an imported one is repainted afterwards.
     *
     * MUTATION: in `load`, drop `if (imported)`, or answer true whatever `loadConfiguration` said, and this fails.
     */
    @Test
    public void testALoadIsTheTabsAndAnImportIsRepainted() throws Exception
    {
        assertFalse(host.load("Evening", true), "loaded without the tab");
        assertFalse(calls().contains("repaintLayout on the event thread"), "repainted a load that did not happen");

        answers.put("loadConfiguration", true);
        assertTrue(host.load("Evening", false));
        assertFalse(calls().contains("repaintLayout on the event thread"), "repainted a load that imported nothing");

        assertTrue(host.load("Evening", true));
        assertTrue(calls().contains("repaintLayout on the event thread"), "an imported load was not repainted");
    }

    /**
     * Writes, the fold, a save and Is Active reach the window on its event thread; Is Active with the station's train.
     *
     * MUTATION: in `write`, run `task.get()` here, or in `withTheWindow`, call `task` on this thread, and this fails.
     */
    @Test
    public void testTheWindowIsReachedOnItsEventThread() throws Exception
    {
        assertTrue(host.write(SwingUtilities::isEventDispatchThread), "a write ran off the event thread");

        Layout railway = Layout.forSettings();
        answers.put("getAutoLayoutIfLoaded", railway);
        answers.put("settingsAtRest", "at rest");
        answers.put("getLocByName", TRAIN);

        host.foldTheRailway();
        host.saved(new HashSet<>(Arrays.asList("Host train")));
        host.setActive(null, "Host train", true);

        assertEquals(calls(), Arrays.asList("anEditorIsOpenOrOnItsWay", "settingsAtRest[" + railway + "]",
            "foldTheRailwaysSettings[" + railway + ", at rest] on the event thread",
            "rebuildRunningLayoutFromSetup[false, [Host train]] on the event thread",
            "pressIsActive[null, " + TRAIN + ", true]"));
    }

    /**
     * No fold while an editor is open or on its way, nor on a busy event thread, where the saved settings stand (OB-192).
     *
     * MUTATION: in `foldTheRailway`, drop either condition of the early return, and this fails.
     */
    @Test
    public void testTheFoldWaitsForTheEditorAndABusyEventThread() throws Exception
    {
        answers.put("anEditorIsOpenOrOnItsWay", true);
        host.foldTheRailway();

        answers.put("anEditorIsOpenOrOnItsWay", false);
        answers.put("isAutonomyBusy", true);
        SwingUtilities.invokeAndWait(host::foldTheRailway);

        for (String call : calls()) assertFalse(call.startsWith("settingsAtRest"), "folded: " + calls());
    }

    /**
     * The session is the window's as it is; where it has none it is built on the event thread, and refused with the
     * window's reason, or the setup's own words where the window gives none.
     *
     * MUTATION: in `session`, build it on this thread, or drop the window's reason, and this fails.
     */
    @Test
    public void testTheSessionIsTheWindowsOrBuiltOnItsEventThread() throws Exception
    {
        AutonomySession shown = new AutonomySession(new File("none")), built = new AutonomySession(new File("none"));

        answers.put("autonomySession", shown);
        assertSame(host.session(), shown);

        answers.put("autonomySession", null);
        answers.put("getAutonomySession", built);
        assertSame(host.session(), built);
        assertTrue(calls().contains("getAutonomySession on the event thread"), calls().toString());

        answers.put("getAutonomySession", null);
        answers.put("whyTheSetupCannotBeRead", "unreadable");
        assertEquals(refusal(), "unreadable");

        answers.put("whyTheSetupCannotBeRead", null);
        assertEquals(refusal(), I18n.t("autosetup.ui.errorNoSetupToEdit"));
    }

    private String refusal()
    {
        try
        {
            host.session();
            return "no refusal";
        }
        catch (IllegalStateException refused)
        {
            return refused.getMessage();
        }
    }
}
