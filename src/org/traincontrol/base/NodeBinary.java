package org.traincontrol.base;

import java.util.Objects;
import java.util.function.BiFunction;
import org.json.JSONObject;

/**
 * A route condition joining two others: NodeAnd or NodeOr.  The children stay fields of those classes, since the
 * locomotive database is Java-serialized: fields moved up here would read back as null from every file saved before.
 */
public abstract class NodeBinary extends NodeExpression
{
    private static final long serialVersionUID = 1L;

    public abstract NodeExpression getLeft();

    public abstract NodeExpression getRight();

    @Override
    public boolean equals(Object obj)
    {
        if (this == obj) return true;

        if (obj == null || getClass() != obj.getClass()) return false;

        NodeBinary that = (NodeBinary) obj;

        return Objects.equals(getLeft(), that.getLeft()) && Objects.equals(getRight(), that.getRight());
    }

    @Override
    public int hashCode()
    {
        return 31 * Objects.hashCode(getLeft()) + Objects.hashCode(getRight());
    }

    /** The JSON "type" is the class's simple name, the name `NodeExpression.fromJSON` reads. */
    @Override
    public JSONObject toJSON() throws Exception
    {
        JSONObject jsonObject = new JSONObject();
        jsonObject.put("type", getClass().getSimpleName());
        jsonObject.put("left", getLeft().toJSON());
        jsonObject.put("right", getRight().toJSON());
        return jsonObject;
    }

    /** Reads the "left" and "right" conditions of `json` and joins them with `make`, as toJSON wrote them. */
    static <T extends NodeBinary> T joined(JSONObject json, BiFunction<NodeExpression, NodeExpression, T> make)
    {
        return make.apply(NodeExpression.fromJSON(json.getJSONObject("left")),
            NodeExpression.fromJSON(json.getJSONObject("right")));
    }
}
