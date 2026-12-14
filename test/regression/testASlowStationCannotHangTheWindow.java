package regression;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import support.SourceOf;

/**
 * A slow or silent Central Station cannot hang the window (FR-274): every read from the station or the network sets a
 * timeout, and every call from a user-interface class onto a station read is written down with the thread it runs on,
 * as `testNothingOnTheEventThreadTakesTheRailwaysMonitor` does for the railway's monitor.  An INVENTORY read from the
 * source, not a call graph: a read reached through a method this test does not name is not seen.
 *
 * MUTATION: drop `connection.setReadTimeout(...)` from `Util.downloadFile`, or call `CS2File.readPicture(url)` in any
 * `gui` method, and this fails naming it.
 */
public class testASlowStationCannotHangTheWindow
{
    private static final String[] SURFACES = {"src/org/traincontrol/gui/", "src/org/traincontrol/automationui/"};

    /** Window methods that reach a station read, so a call to one is a call onto the read; kept by hand. */
    private static final String[] REACHES_A_READ = {"getLocImage", "getLocImageMaxHeight", "getLocIcon",
        "keepTheCentralStationPicture", "readBehindTheSpinner"};

    /** The station and network reads a window can call, and the window's own methods that reach one. */
    private static final Pattern STATION_READ = Pattern.compile(
        "\\b(?:Util\\s*\\.\\s*downloadFile|UpdateFlow\\s*\\.\\s*getLatestReleaseInfo|CS2File\\s*\\.\\s*(?:fetchURL|fetchText|readPicture"
        + "|ping)|CSDetect\\s*\\.\\s*\\w+)\\s*\\("
        + "|\\b(?:model|getModel\\(\\))\\s*\\.\\s*(?:syncWithCS2|getRenameProposals|getLocomotivesToRenameFromImport"
        + "|syncLayouts|refreshLayouts)\\s*\\(|(?<![\\w])(" + String.join("|", REACHES_A_READ) + ")\\s*\\(");

    /** Every call onto a station read, keyed `File.java#member`; the value begins `OFF THE EVENT THREAD: ` or `ON ...`. */
    private static final Map<String, String> ALLOWED = entries(
        "TrainControlUI.java#checkForUpdate = OFF THE EVENT THREAD: its own thread",
        "TrainControlUI.java#syncHolding = OFF THE EVENT THREAD: BusyDialog.run's worker, or the caller's thread when"
            + " that is not the event thread",
        "TrainControlUI.java#repaintIcon = OFF THE EVENT THREAD: the ImageLoader executor",
        "TrainControlUI.java#layoutEditingComplete = OFF THE EVENT THREAD: its own refresh thread",
        "LayoutFileActions.java#combineOnAWorker = OFF THE EVENT THREAD: its worker",
        "TrainControlUI.java#renderActiveLoc = OFF THE EVENT THREAD: the ImageLoaderLoc executor",
        "UpdateFlow.java#downloadTheUpdate = OFF THE EVENT THREAD: its own thread",
        "UpdateFlow.java#getLatestReleaseInfo = OFF THE EVENT THREAD: its one caller, checkForUpdate's own thread",
        "LocomotiveIconActions.java#cropTheCentralStationPicture = OFF THE EVENT THREAD: BusyDialog.run's worker",
        "ManualSync.java#askAndApply = OFF THE EVENT THREAD: the pressed Sync's thread, since it answers through"
            + " invokeAndWait",
        "LocomotiveSelectorItem.java#LocomotiveSelectorItem = OFF THE EVENT THREAD: the image loader",
        "LocomotiveFunctionsTab.java#loadStandardIcons = OFF THE EVENT THREAD: ICON_LOADER",
        "LocomotiveFunctionsTab.java#pictureAt = OFF THE EVENT THREAD: the image loader",
        "LocomotiveSettingsWindow.java#typedAtOnce = OFF THE EVENT THREAD: the image loader, for the picture panel"
            + " (the scanner names the member above it)");

    /** A socket that only connects, to see whether a port answers, and reads nothing. */
    private static final Map<String, String> CONNECTS_ONLY = Collections.singletonMap("CSDetect.java#isPortOpen",
        "connects with a timeout to see whether VNC answers, and reads nothing");

    /** Reads that wait without a timeout on purpose, each saying why nothing is stuck behind it. */
    private static final Map<String, String> WAITS_BY_DESIGN = Collections.singletonMap("NetworkProxy.java#ReadMessages",
        "the listener thread waits for the station's datagrams all session; closing the socket ends the wait");

    /** Pictures read through ImageIO from something other than a station stream opened with timeouts. */
    private static final Map<String, String> LOCAL_PICTURES = new LinkedHashMap<>();

    static
    {
        LOCAL_PICTURES.put("TileOverlay.java#trainIcon", "a picture inside the jar");
        LOCAL_PICTURES.put("LayoutDiagramComponent.java#getImage", "a picture inside the jar");
        LOCAL_PICTURES.put("InfoMark.java#load", "a picture inside the jar");
        LOCAL_PICTURES.put("LocomotiveIconActions.java#pictureCanBeRead", "a file the user chose on this computer");
        LOCAL_PICTURES.put("LocomotiveIconActions.java#cropLocIcon", "a file the user chose on this computer");
    }

    /** Every call from a user-interface class onto a station read is written down with its thread. */
    @Test
    public void testEveryStationReadFromTheWindowIsWrittenDown()
    {
        List<String> unlisted = new ArrayList<>();

        for (Map.Entry<String, String> call : stationReads(SourceOf.code()).entrySet())
        {
            if (!ALLOWED.containsKey(call.getKey())) unlisted.add(call.getKey() + "\n        " + call.getValue());
        }

        assertTrue(unlisted.isEmpty(), "a window calls a Central Station or network read, and this test does not know"
            + " which thread it is on:\n\n    " + String.join("\n    ", unlisted) + "\n\nOn the event thread a slow"
            + " station freezes the window until its timeouts run out (OB-475).  Move the read to a worker or behind"
            + " BusyDialog.run, or add its `File.java#member` to ALLOWED saying which thread it is on");
    }

    /** Every allowance names its thread and is still a call onto a read, or it licenses whatever comes next. */
    @Test
    public void testEveryAllowanceIsCurrentAndSaysItsThread()
    {
        Set<String> calls = stationReads(SourceOf.code()).keySet();

        for (Map.Entry<String, String> each : ALLOWED.entrySet())
        {
            assertTrue(each.getValue().startsWith("OFF THE EVENT THREAD: ")
                || each.getValue().startsWith("ON THE EVENT THREAD: "), each.getKey() + " does not say its thread");
            assertTrue(calls.contains(each.getKey()), each.getKey() + " no longer calls a station read; take it out");
        }

        Set<String> exempt = untimedReads(SourceOf.code(), false).keySet();

        for (String key : allExemptions()) assertTrue(exempt.contains(key), key + " is exempt and no longer needs it");
    }

    /**
     * Every network read sets a timeout: a URL connection sets both, a socket connects with one and sets a read
     * timeout, a picture or stream from a URL goes through one of those, and the few that wait on purpose say why.
     */
    @Test
    public void testEveryNetworkReadHasATimeout()
    {
        List<String> found = new ArrayList<>();

        for (Map.Entry<String, String> each : untimedReads(SourceOf.code(), true).entrySet())
        {
            found.add(each.getKey() + " (line " + each.getValue() + ")");
        }

        assertTrue(found.isEmpty(), "a network read can wait forever on a silent station or server:\n    "
            + String.join("\n    ", found) + "\n\nSet connect and read timeouts (CS2File.openWithTimeouts), or, for a"
            + " read that waits on purpose, add it to the exemptions in this test saying why nothing is stuck behind it");
    }

    /** Both scanners find a defect planted in a stand-in source, and pass a clean one. */
    @Test
    public void testTheScannersCatchPlantedDefects()
    {
        Map<String, String> planted = new LinkedHashMap<>();

        planted.put("src/org/traincontrol/util/Plant.java", "class Plant\n{\n    static void fetch(String u) throws"
            + " Exception\n    {\n        new java.net.URL(u).openConnection().getInputStream();\n    }\n\n"
            + "    static void timed(String u) throws Exception\n    {\n        java.net.URLConnection c = new"
            + " java.net.URL(u).openConnection();\n        c.setConnectTimeout(1);\n        c.setReadTimeout(1);\n"
            + "    }\n\n    static void socket() throws Exception\n    {\n        new java.net.Socket(\"h\", 1)"
            + ".getInputStream().read();\n    }\n}\n");
        planted.put("src/org/traincontrol/gui/PlantWindow.java", "class PlantWindow\n{\n    void pressed()\n    {\n"
            + "        CS2File.readPicture(url);\n    }\n\n    ImageIcon getLocIcon(String url, int size);\n}\n");

        assertEquals(untimedReads(planted, true).keySet().toString(), "[Plant.java#fetch, Plant.java#socket]");

        String zero = "class Zero\n{\n    static void fetch(String u) throws Exception\n    {\n        java.net.URLConnection c ="
            + " new java.net.URL(u).openConnection();\n        c.setConnectTimeout(1);\n        c.setReadTimeout(0);\n    }\n}\n";

        assertEquals(untimedReads(Collections.singletonMap("src/org/traincontrol/util/Zero.java", zero), true).keySet()
            .toString(), "[Zero.java#fetch]", "a zero timeout waits forever");
        assertEquals(untimedReads(Collections.singletonMap("src/org/traincontrol/util/Zero.java", zero.replace("(0)",
            "(5)")), true).size(), 0);

        // An exemption whose read is now timed is stale
        String timed = "class NetworkProxy\n{\n    void ReadMessages(java.net.DatagramSocket s) throws Exception\n    {\n"
            + "        s.setSoTimeout(5);\n        s.receive(null);\n    }\n}\n";

        assertEquals(untimedReads(Collections.singletonMap("src/org/traincontrol/NetworkProxy.java", timed), false).size(),
            0, "an exempted read that gained a timeout still counts as needing its exemption");
        assertEquals(stationReads(planted).keySet().toString(), "[PlantWindow.java#pressed]");
    }

    /** Each call from a user-interface class onto a station read: `File.java#member` to the line it is on. */
    private static Map<String, String> stationReads(Map<String, String> code)
    {
        Map<String, String> found = new LinkedHashMap<>();

        for (Map.Entry<String, String> file : code.entrySet())
        {
            if (!file.getKey().startsWith(SURFACES[0]) && !file.getKey().startsWith(SURFACES[1])) continue;

            String text = file.getValue();
            Matcher call = STATION_READ.matcher(text);

            while (call.find())
            {
                String line = testNothingOnTheEventThreadTakesTheRailwaysMonitor.lineAround(text, call.start());
                String member = testNothingOnTheEventThreadTakesTheRailwaysMonitor.memberAround(text, call.start());
                String before = text.substring(text.lastIndexOf('\n', call.start()) + 1, call.start());

                // A declaration of a reaching method is not a call, and its own body is checked at its callers
                if (call.group(1) != null && before.matches("\\s*(?:(?:public|private|protected|static|final)\\s+)*"
                    + "[\\w<>\\[\\], .]+\\s+") && !before.contains("return") && !before.contains("=")) continue;
                if (call.group(1) != null && member.equals(call.group(1))) continue;
                if (java.util.Arrays.asList(REACHES_A_READ).contains(member)) continue;

                found.putIfAbsent(fileName(file.getKey()) + "#" + member, line);
            }
        }

        return found;
    }

    /**
     * The network reads with no timeout, as `File.java#member` to the line: with `exempting`, less the exemptions above;
     * without, only those an exemption names that is still untimed, so the exemptions can be checked for staleness.
     * A timeout of 0 waits forever and does not count.
     */
    private static Map<String, String> untimedReads(Map<String, String> code, boolean exempting)
    {
        Map<String, String> found = new LinkedHashMap<>();

        for (Map.Entry<String, String> file : code.entrySet())
        {
            String text = file.getValue();
            Matcher read = Pattern.compile("\\.openConnection\\s*\\(|\\bnew\\s+(?:java\\.net\\.)?Socket\\s*\\("
                + "|\\.receive\\s*\\(|\\.openStream\\s*\\(|ImageIO\\s*\\.\\s*read\\s*\\(").matcher(text);

            while (read.find())
            {
                String body = memberText(text, read.start());
                String key = fileName(file.getKey()) + "#"
                    + testNothingOnTheEventThreadTakesTheRailwaysMonitor.memberAround(text, read.start());
                String what = read.group();
                boolean timed;

                if (what.contains("openConnection")) timed = sets(body, "setConnectTimeout") && sets(body, "setReadTimeout");
                else if (what.contains("Socket")) timed = body.matches("(?s).*\\.connect\\s*\\([^;]*,.*")
                    && sets(body, "setSoTimeout");
                else if (what.contains("receive")) timed = sets(body, "setSoTimeout");
                else if (what.contains("openStream")) timed = testNothingOnTheEventThreadTakesTheRailwaysMonitor
                    .lineAround(text, read.start()).contains("getResource(");
                else timed = body.contains("openWithTimeouts(");

                if (!timed && exempting != allExemptions().contains(key))
                {
                    found.putIfAbsent(key, String.valueOf(text.substring(0, read.start()).chars().filter(c -> c == '\n').count() + 1));
                }
            }
        }

        return found;
    }

    /** Whether the code calls `setter` with something other than a bare 0, which waits forever. */
    private static boolean sets(String body, String setter)
    {
        return Pattern.compile("\\b" + setter + "\\s*\\(\\s*(?!0\\s*\\))").matcher(body).find();
    }

    private static Set<String> allExemptions()
    {
        Set<String> all = new LinkedHashSet<>(CONNECTS_ONLY.keySet());

        all.addAll(WAITS_BY_DESIGN.keySet());
        all.addAll(LOCAL_PICTURES.keySet());

        return all;
    }

    /** The text of the class member a position is inside, from its declaration to the next member's. */
    private static String memberText(String code, int at)
    {
        int from = code.lastIndexOf('\n', at) + 1;

        while (from > 0 && testNothingOnTheEventThreadTakesTheRailwaysMonitor.declaredName(lineFrom(code, from)) == null)
        {
            from = code.lastIndexOf('\n', from - 2) + 1;
        }

        int to = code.indexOf('\n', at) + 1;

        while (to > 0 && to < code.length()
            && testNothingOnTheEventThreadTakesTheRailwaysMonitor.declaredName(lineFrom(code, to)) == null)
        {
            to = code.indexOf('\n', to) + 1;
        }

        return code.substring(from, to <= 0 ? code.length() : to);
    }

    /** `key = value` lines as a map. */
    private static Map<String, String> entries(String... lines)
    {
        Map<String, String> out = new LinkedHashMap<>();

        for (String line : lines) out.put(line.substring(0, line.indexOf(" = ")), line.substring(line.indexOf(" = ") + 3));

        return out;
    }

    private static String lineFrom(String code, int from)
    {
        int end = code.indexOf('\n', from);

        return code.substring(from, end < 0 ? code.length() : end);
    }

    private static String fileName(String path)
    {
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
