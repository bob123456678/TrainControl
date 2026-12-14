package org.traincontrol.automation;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import static org.testng.Assert.*;

/**
 * Layout's configuration file (FR-343) through LayoutFile alone, on a fake model: what toJSON writes and in which
 * order, that fromJSON reads it back to the same file, how a broken file or setting is refused, and which trains
 * pausedNamesOf lists.  `core.testTheLoaderReadsEveryFileAsBefore` is its integration test: every autonomy file in
 * test/ read through the real station as before.
 */
public class testLayoutFile
{
    /** The settings a file must have, opening its object. */
    private static final String SETTINGS = "{'minDelay': 1, 'maxDelay': 2, 'defaultLocSpeed': 40, ";

    /** A model holding these trains and every feedback, answering nothing else. */
    private static ViewListener model(List<Locomotive> trains)
    {
        return (ViewListener) Proxy.newProxyInstance(ViewListener.class.getClassLoader(),
            new Class<?>[] {ViewListener.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "getLocomotives": return trains;
                    case "getLocByName":
                        for (Locomotive l : trains) if (l.getName().equals(args[0])) return l;
                        return null;
                    case "isFeedbackSet": return true;
                    default: break;
                }

                Class<?> type = method.getReturnType();

                if (type == boolean.class) return false;
                if (type == int.class) return 0;
                if (type == long.class) return 0L;
                if (type == double.class) return 0.0;

                return null;
            });
    }

    private static Locomotive train(String name, int address, boolean paused)
    {
        Locomotive l = new MarklinLocomotive(null, address, Locomotive.decoderType.MM2, name);

        l.setAutonomyPaused(paused);

        return l;
    }

    /** Two stations the layout's map holds South first, joined both ways, and a few settings away from the defaults. */
    private static Layout twoStations(ViewListener model) throws Exception
    {
        Layout layout = new Layout(model);

        layout.createPoint("North", true, "1");
        layout.createPoint("South", true, "2");
        layout.createEdge("North", "South");
        layout.createEdge("South", "North");
        layout.setMinDelay(3);
        layout.setMaxActiveTrains(2);

        return layout;
    }

    private static List<String> names(JSONArray list, String key)
    {
        List<String> out = new ArrayList<>();

        for (int i = 0; i < list.length(); i++) out.add(list.getJSONObject(i).getString(key));

        return out;
    }

    /**
     * The file lists points and edges by name, whatever order they were made in, so an unchanged layout is the same
     * file; and reading it back writes it again byte for byte.
     *
     * MUTATION: drop the `Collections.sort(pointList, ...)` in LayoutFile.toJSON, and the points come out in the map's
     * order.
     */
    @Test
    public void testAFileReadsBackToTheSameFile() throws Exception
    {
        ViewListener model = model(Collections.<Locomotive>emptyList());
        String written = LayoutFile.toJSON(twoStations(model), Collections.<Locomotive, Point>emptyMap());
        JSONObject file = new JSONObject(written);

        assertEquals(names(file.getJSONArray("points"), "name"), Arrays.asList("North", "South"),
            "the points are not listed by name, so the same layout can be written as two different files");
        assertEquals(file.getJSONArray("edges").length(), 2);
        assertEquals(file.getInt("minDelay"), 3);
        assertEquals(file.getInt("maxActiveTrains"), 2);
        assertFalse(file.has("timetableSequential"), "an unset sequential timetable is written");
        assertFalse(file.has(Layout.PAUSED_LOCOMOTIVES), "no train is paused, yet the file lists paused trains");

        Layout read = LayoutFile.fromJSON(written, model);

        assertTrue(read.isValid(), "the file just written is refused: " + read.getInvalidReason());
        assertEquals(LayoutFile.toJSON(read, Collections.<Locomotive, Point>emptyMap()), written,
            "reading a file back and writing it again changes it");
    }

    /**
     * A file that is not JSON gives an invalid layout with the parse error as its reason, not an exception; a setting
     * of the wrong type gives that setting's reason.
     *
     * MUTATION: drop the `layout.invalidate(invalid)` in ConfigurationFile.read, and the refused setting leaves the
     * layout valid.
     */
    @Test
    public void testABrokenFileIsRefusedWithItsReason()
    {
        ViewListener model = model(Collections.<Locomotive>emptyList());
        Layout notJson = LayoutFile.fromJSON("{ points: [", model);

        assertFalse(notJson.isValid(), "a file that is not JSON was taken");
        assertEquals(notJson.getInvalidReason(), I18n.f("autolayout.errorJsonParsing"));

        Layout badSetting = LayoutFile.fromJSON(SETTINGS + "'points': [], 'edges': [], 'maxActiveTrains': 'many'}",
            model);

        assertFalse(badSetting.isValid(), "a maximum of trains that is not a number was taken");
        assertEquals(badSetting.getInvalidReason(), I18n.f("autolayout.errorMaxActiveTrainsNotANumber"));
    }

    /**
     * A point's blockedBy may be one name or a list of them, and reads as a list either way.
     *
     * MUTATION: make oneOrMany ignore a bare string, and the single blocker is lost.
     */
    @Test
    public void testABlockerIsOneNameOrSeveral()
    {
        String file = SETTINGS + "'points': ["
            + "{'name': 'A', 'blockedBy': 'B'}, {'name': 'B', 'blockedBy': ['A', 'C']}, {'name': 'C'}], 'edges': []}";

        Layout layout = LayoutFile.fromJSON(file, model(Collections.<Locomotive>emptyList()));

        assertTrue(layout.isValid(), layout.getInvalidReason());
        assertEquals(layout.getPoint("A").getBlockedBy(), Collections.singletonList(layout.getPoint("B")));
        assertEquals(layout.getPoint("B").getBlockedBy(), Arrays.asList(layout.getPoint("A"), layout.getPoint("C")));
    }

    /**
     * The paused trains are listed by name and sorted, none for no model; toJSON writes them, and fromJSON pauses
     * exactly those it lists.
     *
     * MUTATION: drop the `Collections.sort(paused)` in pausedNamesOf, and the list comes out in the model's order.
     */
    @Test
    public void testThePausedTrainsAreListedByName() throws Exception
    {
        assertEquals(LayoutFile.pausedNamesOf(null), Collections.emptyList());

        Locomotive zulu = train("LF Zulu", 3301, true), mike = train("LF Mike", 3302, false);
        Locomotive alpha = train("LF Alpha", 3303, true);
        ViewListener model = model(Arrays.asList(zulu, mike, alpha));

        assertEquals(LayoutFile.pausedNamesOf(model), Arrays.asList("LF Alpha", "LF Zulu"));

        String written = LayoutFile.toJSON(twoStations(model), Collections.<Locomotive, Point>emptyMap());

        assertEquals(new JSONObject(written).getJSONArray(Layout.PAUSED_LOCOMOTIVES).toString(),
            "[\"LF Alpha\",\"LF Zulu\"]");

        zulu.setAutonomyPaused(false);
        mike.setAutonomyPaused(true);
        alpha.setAutonomyPaused(false);

        assertTrue(LayoutFile.fromJSON(written, model).isValid());
        assertTrue(zulu.isAutonomyPaused() && alpha.isAutonomyPaused() && !mike.isAutonomyPaused(),
            "reading the file did not pause exactly the trains it lists");
    }
}
