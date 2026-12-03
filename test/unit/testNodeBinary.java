package unit;

import static org.testng.Assert.*;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.base.NodeAnd;
import org.traincontrol.base.NodeBinary;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.NodeOr;
import org.traincontrol.base.NodeRouteCommand;
import org.traincontrol.base.RouteCommand;

/**
 * `NodeBinary` on its own (FR-277): the AND and OR route conditions share its equality, hash and JSON.  Its integration
 * test is `core.testLoadData.testEveryConditionInEveryFixtureComesBackWhole`.
 */
public class testNodeBinary
{
    private static NodeExpression sensor(int address, boolean occupied)
    {
        return new NodeRouteCommand(RouteCommand.RouteCommandFeedback(address, occupied));
    }

    /**
     * Each kind writes its own JSON type and reads back equal, children in place.
     *
     * MUTATION: write a fixed "NodeAnd" type in `NodeBinary.toJSON`, or swap left and right there, and this fails.
     */
    @Test
    public void testAndAndOrComeBackFromTheirJson() throws Exception
    {
        NodeBinary and = new NodeAnd(sensor(1, true), sensor(2, false));
        NodeBinary or = new NodeOr(sensor(3, true), and);

        for (NodeBinary node : new NodeBinary[] {and, or})
        {
            JSONObject json = node.toJSON();

            assertEquals(json.getString("type"), node.getClass().getSimpleName(), "the type NodeExpression.fromJSON reads");

            NodeExpression back = NodeExpression.fromJSON(json);

            assertEquals(back, node, "read back from " + json);
            assertEquals(back.hashCode(), node.hashCode(), "equal trees hash alike");
            assertEquals(((NodeBinary) back).getLeft(), node.getLeft(), "the left child stays on the left");
        }
    }

    /**
     * An AND and an OR over the same children are different conditions, and the order of the children counts.
     *
     * MUTATION: compare with `instanceof NodeBinary` instead of the class in `NodeBinary.equals`, or drop the right child
     * from it, and this fails.
     */
    @Test
    public void testEqualityTellsTheOperatorAndBothChildren()
    {
        NodeExpression a = sensor(1, true), b = sensor(2, true), c = sensor(3, true);

        assertEquals(new NodeAnd(a, b), new NodeAnd(sensor(1, true), sensor(2, true)));
        assertNotEquals(new NodeAnd(a, b), new NodeOr(a, b), "AND is not OR");
        assertNotEquals(new NodeAnd(a, b), new NodeAnd(a, c), "the right child counts");
        assertNotEquals(new NodeOr(a, b), new NodeOr(c, b), "the left child counts");
        assertNotEquals(new NodeAnd(a, b), null);
    }
}
