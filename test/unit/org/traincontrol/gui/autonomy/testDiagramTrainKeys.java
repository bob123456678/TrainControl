package org.traincontrol.gui.autonomy;

import java.lang.reflect.Field;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Locomotive;
import org.traincontrol.marklin.MarklinLocomotive;

/**
 * `DiagramTrainKeys` on its own: what deleting a locomotive does to Control+X's clipboard, and the directions it keeps.
 * Its integration claims are `regression.testTheRefusalsAreAskedAtTheDoors`, `regression.testTheTailIsPickedOnTheDiagram`
 * and `ui.testADirectionChangeIsNotSwallowed`.
 */
public class testDiagramTrainKeys
{
    private static final Locomotive CUT = new MarklinLocomotive(null, 3141, Locomotive.decoderType.MM2, "Keys cut");

    private static final Locomotive OTHER = new MarklinLocomotive(null, 3142, Locomotive.decoderType.MM2, "Keys other");

    private static Object get(DiagramTrainKeys keys, String name) throws Exception
    {
        Field field = DiagramTrainKeys.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(keys);
    }

    private static void set(DiagramTrainKeys keys, String name, Object value) throws Exception
    {
        Field field = DiagramTrainKeys.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(keys, value);
    }

    /**
     * Deleting the cut train empties the clipboard, its point and its heading together; deleting another keeps all three.
     *
     * MUTATION: leave `cutFacing = null` out of `forgetCut`, and a later cut of another train inherits the heading.
     */
    @Test
    public void testDeletingTheCutTrainEmptiesTheClipboard() throws Exception
    {
        DiagramTrainKeys keys = new DiagramTrainKeys(null);

        set(keys, "cutLocomotive", CUT);
        set(keys, "cutFrom", "Station A");
        set(keys, "cutFacing", TilePorts.Side.W);

        keys.forgetCut(OTHER);

        assertSame(get(keys, "cutLocomotive"), CUT, "deleting another locomotive emptied the clipboard");
        assertEquals(get(keys, "cutFrom"), "Station A");
        assertEquals(get(keys, "cutFacing"), TilePorts.Side.W);

        keys.forgetCut(CUT);

        assertNull(get(keys, "cutLocomotive"), "a deleted locomotive is still on the clipboard");
        assertNull(get(keys, "cutFrom"), "the deleted train's point is still on the clipboard");
        assertNull(get(keys, "cutFacing"), "the deleted train's heading is still on the clipboard");
    }

    /**
     * The window's direction listener and the keys keep one map, so a direction the keys write is the one it reads.
     *
     * MUTATION: `lastSeenDirection()` returns a copy, and a rename's carried direction is lost.
     */
    @Test
    public void testTheDirectionsAreOneMap() throws Exception
    {
        DiagramTrainKeys keys = new DiagramTrainKeys(null);

        keys.lastSeenDirection().put("Keys cut", true);

        assertEquals(keys.lastSeenDirection().get("Keys cut"), Boolean.TRUE, "a direction written was not kept");
        assertSame(keys.lastSeenDirection(), get(keys, "lastSeenDirection"));
    }

    /**
     * The station's direction listener writes the map while the event thread reads it, so it stays concurrent.
     *
     * MUTATION: make `lastSeenDirection` a `HashMap`.
     */
    @Test
    public void testTheDirectionsAreAConcurrentMap()
    {
        assertTrue(new DiagramTrainKeys(null).lastSeenDirection() instanceof java.util.concurrent.ConcurrentMap,
            "the directions are written from the station's thread and read on the event thread, in a map that is not concurrent");
    }
}
