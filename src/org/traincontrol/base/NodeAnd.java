package org.traincontrol.base;

import org.json.JSONObject;
import org.traincontrol.model.ViewListener;

/**
 * This class represents a boolean expression for route conditions
 */
public class NodeAnd extends NodeBinary
{
    private static final long serialVersionUID = 1L;

    private final NodeExpression left;
    private final NodeExpression right;

    public NodeAnd(NodeExpression left, NodeExpression right)
    {
        this.left = left;
        this.right = right;
    }

    public NodeExpression getLeft()
    {
        return left;
    }

    public NodeExpression getRight()
    {
        return right;
    }

    @Override
    public boolean evaluate(ViewListener network)
    {
        return left.evaluate(network) && right.evaluate(network);
    }

    public static NodeAnd fromJSON(JSONObject jsonObject)
    {
        NodeExpression left = NodeExpression.fromJSON(jsonObject.getJSONObject("left"));
        NodeExpression right = NodeExpression.fromJSON(jsonObject.getJSONObject("right"));

        return new NodeAnd(left, right);
    }
}
