package org.traincontrol.gui.widgets;
import java.util.HashMap;
import java.util.Map;
/** The switches, double slip, scissors and their fixed custom_perm kinds, drawn as today's art (FR-232). */
final class SwitchArt implements TileArt.Family
{
    /** Per kind, the roads each state sets, space-separated; the other states' roads are unset. */
    private static final Map<String, String[]> ROADS = new HashMap<>();
    static
    {
        ROADS.put("switch_left", new String[] {"NS", "SW"});
        ROADS.put("switch_right", new String[] {"NS", "SE"});
        ROADS.put("switch_y", new String[] {"SW", "SE"});
        ROADS.put("threeway", new String[] {"NS", "SW", "SE"});
        ROADS.put("crossswitch", new String[] {"WE NS", "NW SE"});
        ROADS.put("custom_scissors", new String[] {"NS", "NE SE"});
        ROADS.put("custom_perm_left", new String[] {"NS SW"});
        ROADS.put("custom_perm_right", new String[] {"NS SE"});
        ROADS.put("custom_perm_y", new String[] {"SW SE"});
        ROADS.put("custom_perm_threeway", new String[] {"NS SW SE"});
        ROADS.put("custom_perm_scissors", new String[] {"NS NE SE"});
    }
    @Override
    public boolean draws(String kind)
    {
        return ROADS.containsKey(kind);
    }
    /** Unset roads under the set ones; a state the kind lacks draws its first, as a fixed kind ignores its state. */
    @Override
    public void draw(TilePen p, String kind, int state)
    {
        String[] states = ROADS.get(kind);
        int set = state < states.length ? state : 0;
        for (int i = 0; i < states.length; i++) if (i != set) p.unset(states[i].split(" "));
        p.roads(states[set].split(" "));
    }
}
