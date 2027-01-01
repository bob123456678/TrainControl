package org.traincontrol.base;

import org.traincontrol.model.ViewListener;
import java.io.Serializable; 
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.traincontrol.util.I18n;

/**
 * This class represents a boolean expression for route conditions
 */
public abstract class NodeExpression implements Serializable 
{
    private static final long serialVersionUID = 1L;
    
    abstract public boolean evaluate(ViewListener network);
    
    public static NodeExpression fromList(List<RouteCommand> commands)
    {
        if (commands == null || commands.isEmpty())
        {
            return null;
        }

        // Start with the first command
        NodeExpression expression = new NodeRouteCommand(commands.get(0));

        // Combine with AND operation if there are more commands
        for (int i = 1; i < commands.size(); i++)
        {
            expression = new NodeAnd(expression, new NodeRouteCommand(commands.get(i)));
        }

        return expression;
    }
    
    public static List<RouteCommand> toList(NodeExpression expression)
    {
        List<RouteCommand> commands = new ArrayList<>();
        collectCommandsHelper(expression, commands);
        return commands;
    }

    private static void collectCommandsHelper(NodeExpression node, List<RouteCommand> commands)
    {
        if (node instanceof NodeRouteCommand)
        {
            commands.add(((NodeRouteCommand) node).getRouteCommand());
        }
        else if (node instanceof NodeBinary)
        {
            collectCommandsHelper(((NodeBinary) node).getLeft(), commands);
            collectCommandsHelper(((NodeBinary) node).getRight(), commands);
        }
        else if (node instanceof NodeGroup)
        {
            for (NodeExpression expr : ((NodeGroup) node).getExpressions())
            {
                collectCommandsHelper(expr, commands);
            }
        }
    }
    
    public abstract JSONObject toJSON() throws Exception;

    /**
     * Wraps every bare cross-operator LEFT child in a group, recursively, or the text of the condition, "a AND b OR c",
     * would not say how it nests.  Such children come from hand-written structural JSON and from the locomotive database,
     * which restores serialized trees.  Idempotent, and null-safe because routes without conditions carry null.
     */
    public static NodeExpression normalize(NodeExpression expr)
    {
        if (expr instanceof NodeBinary)
        {
            NodeExpression left = normalize(((NodeBinary) expr).getLeft());
            NodeExpression right = normalize(((NodeBinary) expr).getRight());

            if (left instanceof NodeBinary && left.getClass() != expr.getClass())
            {
                left = new NodeGroup(java.util.Arrays.asList(left));
            }

            return expr instanceof NodeAnd ? new NodeAnd(left, right) : new NodeOr(left, right);
        }
        else if (expr instanceof NodeGroup)
        {
            List<NodeExpression> normalized = new ArrayList<>();

            for (NodeExpression child : ((NodeGroup) expr).getExpressions()) normalized.add(normalize(child));

            return new NodeGroup(normalized);
        }

        return expr;
    }

    public static NodeExpression fromJSON(JSONObject jsonObject)
    {
        String type = jsonObject.getString("type");
        switch (type)
        {
            case "NodeRouteCommand":
                return NodeRouteCommand.fromJSON(jsonObject);
            case "NodeAnd":
                // Hand-written JSON can hold a bare left child: see normalize
                return normalize(NodeAnd.fromJSON(jsonObject));
            case "NodeGroup":
                return normalize(NodeGroup.fromJSON(jsonObject));
            case "NodeOr":
                return normalize(NodeOr.fromJSON(jsonObject));
            default:
                throw new IllegalArgumentException(
                    I18n.f("error.unknownNodeExpressionType", type)
                );
        }
    }
    
    /**
     * Converts this expression to text, as the route editor shows a condition it does not edit
     */
    public static String toTextRepresentation(NodeExpression expression, ViewListener network)
    {
        StringBuilder sb = new StringBuilder();
        toTextRepresentationHelper(expression, sb, network);
        return sb.toString().replaceAll("\n+", "\n").replaceAll("\n[ ]+AND", "\nAND").replaceAll("\n[ ]+OR", "\nOR").replaceAll("\n\\)", ")").trim(); // Remove empty lines and trailing newline
    }

    private static void toTextRepresentationHelper(NodeExpression node, StringBuilder sb, ViewListener network)
    {
        if (node instanceof NodeRouteCommand)
        {
            RouteCommand command = ((NodeRouteCommand) node).getRouteCommand();
            
            // We need to make this check to prevent invalid lookups of S88 addresses
            Accessory acc = null;

            if (command.isAccessory() && network != null)
            {
                // Resolved by name, which carries the command's own protocol (getAccessoryType() is "Switch" or
                // "Signal", not a decoder type).  Unlike getAccessoryByAddress it does not invent an accessory when the
                // address is unused.  Either type resolves, since they are one decoder.
                acc = network.getAccessoryByName(
                    Accessory.accessoryTypeToPrettyString(Accessory.accessoryType.SWITCH) + " "
                    + command.getAddress()
                    + Accessory.getProtocolStringForName(command.getProtocol().toString()));
            }
            
            sb.append(command.toLine(acc)).append("\n");
        }
        else if (node instanceof NodeAnd)
        {
            toTextRepresentationHelper(((NodeAnd) node).getLeft(), sb, network);
            sb.append("\nAND\n");
            toTextRepresentationHelper(((NodeAnd) node).getRight(), sb, network);
        }
        else if (node instanceof NodeOr)
        {
            toTextRepresentationHelper(((NodeOr) node).getLeft(), sb, network);
            sb.append("\nOR\n");
            toTextRepresentationHelper(((NodeOr) node).getRight(), sb, network);
        }
        else if (node instanceof NodeGroup)
        {
            // The closing bracket belongs to the group, not to its last child: appended from inside the loop, a group
            // with no children would never write it, and every later bracket would be read against the wrong opener.
            sb.append("(");

            for (NodeExpression child : ((NodeGroup) node).getExpressions())
            {
                toTextRepresentationHelper(child, sb, network);
            }

            sb.append(")");
        }
    }
}
