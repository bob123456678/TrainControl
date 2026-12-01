package support;

/** The edges of a hand-written autonomy graph, in the single-quoted JSON the staging tests write their railways in. */
public final class AutoGraphs
{
    private AutoGraphs()
    {
    }

    /** One edge, from one point to another. */
    public static String edge(String from, String to)
    {
        return "{'start': '" + from + "', 'end': '" + to + "'}";
    }

    /** For each pair of names in turn, the edge each way, the first to the second first; comma separated. */
    public static String twoWay(String... ends)
    {
        StringBuilder out = new StringBuilder();

        for (int i = 0; i < ends.length; i += 2)
        {
            out.append(i == 0 ? "" : ",").append(edge(ends[i], ends[i + 1])).append(",")
                .append(edge(ends[i + 1], ends[i]));
        }

        return out.toString();
    }
}
