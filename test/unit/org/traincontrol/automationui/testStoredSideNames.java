package org.traincontrol.automationui;

import java.lang.reflect.Method;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TilePorts.Side;
import static org.testng.Assert.*;

/**
 * A side read from the name a diagram stores for it (FR-298), `AutonomySession.sideNamed`, private, through reflection:
 * a station's facing in a saved setup.  `core.testAutonomyDiagramStore` and the setup tests are its integration tests.
 */
public class testStoredSideNames
{
    private static Side sideNamed(Object name) throws Exception
    {
        Method method = AutonomySession.class.getDeclaredMethod("sideNamed", Object.class);

        method.setAccessible(true);

        return (Side) method.invoke(null, name);
    }

    /**
     * A stored name gives its side, spaces round it ignored; no name, or one that is not a side, gives none rather than
     * an error, so an old or damaged setup opens with the facing left unset.
     *
     * MUTATION: in `sideNamed`, drop the `catch (IllegalArgumentException ...)` return (rethrow) and a name that is not
     * a side fails.
     */
    @Test
    public void testAStoredNameIsASideOrNone() throws Exception
    {
        assertSame(sideNamed("N"), Side.N);
        assertSame(sideNamed(" E "), Side.E);
        assertNull(sideNamed(null), "no name");
        assertNull(sideNamed("north"), "a name that is not a side");
        assertNull(sideNamed(""), "an empty name");
    }
}
