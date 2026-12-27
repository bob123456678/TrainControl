package core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Locomotive.decoderType;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.MarklinLocomotiveCsv;
import org.traincontrol.marklin.MarklinLocomotiveCsv.Why;
import org.traincontrol.marklin.MarklinSimpleComponent;
import support.Reflect;

/**
 * Locomotives > Import from CSV (FR-049), at the model: the file `exportLocsToCSV` writes is read whole, and a locomotive
 * is added or merged from each row.  The door itself is `regression.testLocomotiveCsvImportDoor`.
 */
public class testLocomotiveCsvImport
{
    /** An export's text read with the window's name limit, as the Import door reads it. */
    static MarklinLocomotiveCsv read(String text)
    {
        return MarklinLocomotiveCsv.read(text, LocomotiveSettingsWindow.MAX_LOC_NAME_DATABASE);
    }

    /** The export before the LastRun column: still a file the import reads. */
    private static final String OLD = "Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,Start Year,End Year,RailwayName,Notes\n";

    /** The export as it is now: Adam asked for LastRun, the day that decides whether a file's runtime counts. */
    private static final String HEADER = "Name,ButtonMappings,DecoderType,Address,PreferredSpeed,TotalRuntime,Start Year,End Year,RailwayName,Notes,LastRun\n";

    private static MarklinControlStation model;

    private static final List<String> made = new ArrayList<>();

    private static support.LayoutSandbox sandbox;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        try
        {
            sandbox = support.LayoutSandbox.open();

            model = support.TestStation.simulated();
        }
        catch (Exception e)
        {
            if (sandbox != null) sandbox.close();

            throw e;
        }
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (model != null) for (String name : made) model.deleteLoc(name);

        if (sandbox != null) sandbox.close();
    }

    /** A locomotive as the file can say it. */
    private static final class Snap
    {
        final String name;
        final decoderType type;
        final int address;
        final int speed;
        final long runtime;
        final String lastRun;
        final int start;
        final int end;
        final String railway;
        final String notes;

        Snap(Locomotive l)
        {
            name = l.getName();
            type = l.getDecoderType();
            address = l.getAddress();
            speed = l.getPreferredSpeed();
            runtime = l.getTotalRuntime();
            lastRun = l.getLastRunDay();
            start = l.getStructuredNotes().getStartYear();
            end = l.getStructuredNotes().getEndYear();
            railway = l.getStructuredNotes().getRailway();
            notes = l.getStructuredNotes().getNotes();
        }

        @Override
        public String toString()
        {
            return name + "|" + type + "|" + address + "|" + speed + "|" + runtime + "|" + lastRun + "|" + start + "|" + end
                + "|" + railway + "|" + notes.replace("\n", "\\n").replace("\r", "\\r");
        }
    }

    private static MarklinLocomotive make(String name, decoderType type, int address)
    {
        made.add(name);

        return type == decoderType.MFX ? model.newMFXLocomotive(name, address)
            : type == decoderType.DCC ? model.newDCCLocomotive(name, address) : model.newMM2Locomotive(name, address);
    }

    private static Map<String, String> everyoneElse(Iterable<String> except)
    {
        Map<String, String> all = new HashMap<>();

        for (Locomotive l : model.getLocomotives()) all.put(l.getName(), new Snap(l).toString());

        for (String name : except) all.remove(name);

        return all;
    }

    /** The locomotives the file would re-address that have a speed. */
    private static List<String> moving(String text)
    {
        MarklinLocomotiveCsv csv = read(text);

        return csv.movingToReaddress(csv.plan(model), model);
    }

    private static MarklinLocomotiveCsv.Result importText(String text)
    {
        MarklinLocomotiveCsv csv = read(text);

        return csv.apply(model, csv.plan(model));
    }

    /**
     * An export comes back whole: locomotives deleted and imported again have every field they were exported with, awkward
     * notes and a quote in the name included, and their last run day; the locomotives that stayed are not changed.  A name
     * with a comma or a line break is not added again (routes re-parse names), and is counted with its reason.
     *
     * MUTATION: read a doubled quote as two quotes, end a row at a line feed inside quotes, split a quoted field at its
     * comma, or add a name with a comma, and this fails.
     */
    @Test
    public void testAnExportComesBackWhole()
    {
        String[] names = {"FR049 plain", "FR049 \"quoted\" name", "FR049 comma, name", "FR049 two\nlines"};
        decoderType[] types = {decoderType.MFX, decoderType.MM2, decoderType.DCC, decoderType.MFX};
        String[] notes = {"Notes, with a comma and \"quotes\"\nand a second line\n\nand a gap", "line one\r\nline two", "", "\"\""};

        for (int i = 0; i < names.length; i++)
        {
            MarklinLocomotive l = make(names[i], types[i], 10 + i * 7);

            l.setPreferredSpeed(i * 20);
            l.getHistoricalOperatingTime().put("2024-03-0" + (i + 1), (3725L + i * 100000L) * 1000);
            l.setStructuredNotes(1950 + i, i == 0 ? 0 : 1990 + i, i == 1 ? "Rail, \"Co\"" : "", notes[i]);
        }

        List<String> mine = Arrays.asList(names);
        Map<String, String> before = new HashMap<>();

        for (String name : names) before.put(name, new Snap(model.getLocByName(name)).toString());

        Map<String, String> others = everyoneElse(mine);

        String csv = model.exportLocsToCSV();

        for (String name : names) model.deleteLoc(name);

        MarklinLocomotiveCsv.Result result = importText(csv);

        assertEquals(result.added, 2, "the plain and the quoted name did not come back as new");

        for (String name : Arrays.asList(names[0], names[1]))
        {
            assertNotNull(model.getLocByName(name), name + " did not come back");
            assertEquals(new Snap(model.getLocByName(name)).toString(), before.get(name), "a field of " + name
                + " did not survive the export and import");
        }

        assertNull(model.getLocByName(names[2]), "a name with a comma was added, and no route can store it");
        assertNull(model.getLocByName(names[3]), "a name with a line break was added");
        assertEquals(result.skipped.get(importLine(csv, names[2])), Why.NAME, "the comma name is not skipped with its reason");

        assertEquals(everyoneElse(mine), others, "importing the export changed a locomotive that was already here");
    }

    /** The line of the row for this name in the export (the row starts with the escaped name). */
    private static int importLine(String csv, String name)
    {
        String escaped = org.traincontrol.util.Util.escapeCsv(name);
        int at = csv.indexOf("\n" + escaped + ",");

        assertTrue(at >= 0, "precondition: the export has no row for " + name);

        int line = 1;

        for (int i = 0; i <= at; i++) if (csv.charAt(i) == '\n') line++;

        return line;
    }

    /**
     * A name that is already here is merged however it is spelled: the rule against commas is for new names.
     *
     * MUTATION: ask the name rule before the lookup of an existing name, and this fails.
     */
    @Test
    public void testAnExistingNameWithACommaIsStillMerged()
    {
        String name = "FR049 old, name";
        MarklinLocomotive l = make(name, decoderType.MM2, 14);

        MarklinLocomotiveCsv.Result result = importText(OLD + "\"FR049 old, name\",,MM2,14,0,0:00:00,0,0,Rail,Note\n");

        assertEquals(result.merged, 1);
        assertTrue(result.skipped.isEmpty(), "the old name was skipped: " + result.skipped);
        assertEquals(l.getStructuredNotes().getRailway(), "Rail");
    }

    /** A file saved in `codePage` and read with that fallback is the locomotive that is here, not a new one. */
    private static void assertTheCodePageMatches(String codePage, String name, int address)
    {
        make(name, decoderType.MM2, address);
        int before = model.getLocomotives().size();

        byte[] ansi = (OLD + name + ",,MM2," + address + ",0,0:00:00,0,0,Rail,Note\n").getBytes(Charset.forName(codePage));

        MarklinLocomotiveCsv.Result result = importText(MarklinLocomotiveCsv.decode(ansi, Charset.forName(codePage)));

        assertEquals(result.merged, 1, "the file's " + name + " was not the locomotive that is here");
        assertEquals(result.added, 0, "the file added a locomotive for a name that is here");
        assertEquals(model.getLocomotives().size(), before);
        assertEquals(model.getLocByName(name).getStructuredNotes().getRailway(), "Rail");
    }

    /**
     * A file Excel saved in the Windows code page matches the locomotive it names: a name with a letter outside ASCII is
     * not read as junk and added beside it; a UTF-8 file is still read as UTF-8.
     *
     * MUTATION: decode every file as UTF-8 whatever it holds, and this fails.
     */
    @Test
    public void testAFileSavedInTheWindowsCodePageMatchesTheLocomotive() throws Exception
    {
        assertTheCodePageMatches("windows-1252", "FR049 Köf", 15);

        byte[] utf8 = (OLD + "FR049 Köf" + ",,MM2,15,0,0:00:00,0,0,Rail2,Note\n").getBytes("UTF-8");

        assertEquals(read(MarklinLocomotiveCsv.decode(utf8)).getRows().get(0).name, "FR049 Köf",
            "a UTF-8 file was not read as UTF-8");
    }

    /**
     * A Polish file Excel saved in Windows-1250 matches the locomotive it names when the machine's own code page is the
     * fallback: read as Windows-1252 the letters become others and a junk locomotive is added.
     *
     * MUTATION: read the fallback as Windows-1252 whatever it is given, and this fails.
     */
    @Test
    public void testAFileSavedInThePolishCodePageMatchesTheLocomotive()
    {
        assertTheCodePageMatches("windows-1250", "FR049 Łódź", 28);
    }

    /**
     * A new name is a plain locomotive: the file's decoder, address, preset speed and notes, and a button mapping in the
     * file is ignored.  With a last run day it takes the file's runtime on that day; with none it comes in with no runtime
     * and is counted.
     *
     * MUTATION: file the runtime under today, give a locomotive with no last run day the runtime, or read the address from
     * the wrong column, and this fails.
     */
    @Test
    public void testANewNameIsAddedWithTheFilesFieldsAndRuntimeOnItsLastRunDay()
    {
        String name = "FR049 new one";
        String bare = "FR049 new no day";
        made.add(name);
        made.add(bare);

        MarklinLocomotiveCsv.Result result = importText(HEADER
            + name + ",Page 2 Key 5;Page 3 Key 1,DCC,77,40,10:00:00,1962,1975,SNCF,Fast,2023-05-05\n"
            + bare + ",,MM2,5,0,4:00:00,0,0,,,\n");

        assertEquals(result.added, 2);
        assertEquals(result.addedWithoutRuntime, 1, "the locomotive that came in without a last run day was not counted");

        Locomotive l = model.getLocByName(name);

        assertNotNull(l, "the new name was not added");
        assertEquals(l.getDecoderType(), decoderType.DCC);
        assertEquals(l.getAddress(), 77);
        assertEquals(l.getPreferredSpeed(), 40);
        assertEquals(l.getStructuredNotes().getStartYear(), 1962);
        assertEquals(l.getStructuredNotes().getEndYear(), 1975);
        assertEquals(l.getStructuredNotes().getRailway(), "SNCF");
        assertEquals(l.getStructuredNotes().getNotes(), "Fast");
        assertEquals(l.getTotalRuntime(), 36000000L);
        assertEquals(l.getRuntimeOnDay("2023-05-05"), 36000000L, "the runtime is not on the file's last run day");
        assertEquals(l.getRuntimeToday(), 0L, "the file's runtime was filed under today");
        assertEquals(model.getLocByName(bare).getTotalRuntime(), 0L, "a locomotive with no last run day took the runtime");
    }

    /**
     * The file's runtime counts only when its last run day is later than this locomotive's: then the total is the larger of
     * the two and the difference is on that day, the other days untouched.  An earlier, equal, blank, missing or unreadable
     * day, or a file in the old format, leaves the runtime alone, and the same file twice changes nothing the second time.
     *
     * MUTATION: take the file's runtime whatever its day, add the two runtimes, or file the difference on another day, and
     * this fails.
     */
    @Test
    public void testALaterLastRunRaisesTheRuntimeAndNothingElseDoes()
    {
        String name = "FR049 runner";
        MarklinLocomotive l = make(name, decoderType.MFX, 31);

        l.getHistoricalOperatingTime().put("2024-01-01", 3600000L);
        l.getHistoricalOperatingTime().put("2024-01-02", 1800000L);

        Map<String, Long> days = new HashMap<>(l.getHistoricalOperatingTime());

        String same = "MFX,31,0,5:00:00,0,0,,";

        // NOT LATER: earlier, equal, blank, an unreadable day, one in the future, and the old format with no day at all
        for (String day : new String[] {"2023-12-31", "2024-01-02", "", "someday", "2999-01-01", "2024-1-5"})
        {
            importText(HEADER + name + ",," + same + "," + day + "\n");

            assertEquals(l.getTotalRuntime(), 5400000L, "a last run day of \"" + day + "\" changed the runtime");
            assertEquals(l.getHistoricalOperatingTime(), days, "a last run day of \"" + day + "\" changed the days");
        }

        importText(OLD + name + ",," + same + "\n");

        assertEquals(l.getTotalRuntime(), 5400000L, "a file in the old format changed the runtime");

        // LATER, BUT NOT MORE: the total is the larger of the two
        importText(HEADER + name + ",,MFX,31,0,1:00:00,0,0,,,2024-02-02\n");

        assertEquals(l.getTotalRuntime(), 5400000L, "a smaller runtime lowered the total");

        // LATER AND MORE: the difference is filed on the file's day
        importText(HEADER + name + ",,MFX,31,0,5:00:00,0,0,,,2024-03-03\n");

        assertEquals(l.getTotalRuntime(), 18000000L, "a later last run did not raise the runtime to the file's (or it was added on top)");
        assertEquals(l.getRuntimeOnDay("2024-01-01"), 3600000L);
        assertEquals(l.getRuntimeOnDay("2024-01-02"), 1800000L);
        assertEquals(l.getRuntimeOnDay("2024-03-03"), 18000000L - 5400000L, "the difference is not on the file's day");

        // THE SAME FILE AGAIN: its day is no longer later
        importText(HEADER + name + ",,MFX,31,0,5:00:00,0,0,,,2024-03-03\n");

        assertEquals(l.getTotalRuntime(), 18000000L, "importing the same file twice added its runtime twice");
    }

    /**
     * A locomotive that has never run takes the file's runtime: there is no last run day of its own to be later than.
     *
     * MUTATION: refuse the runtime when the locomotive has no last run day, and this fails.
     */
    @Test
    public void testALocomotiveThatNeverRanTakesTheFilesRuntime()
    {
        String name = "FR049 never ran";
        MarklinLocomotive l = make(name, decoderType.MM2, 16);

        assertNull(l.getLastRunDay(), "precondition: the locomotive has run");

        importText(HEADER + name + ",,MM2,16,0,2:00:00,0,0,,,2024-06-06\n");

        assertEquals(l.getTotalRuntime(), 7200000L, "a locomotive that never ran was refused the file's runtime");
        assertEquals(l.getRuntimeOnDay("2024-06-06"), 7200000L);
    }

    /**
     * A last run day that cannot be used (unreadable or in the future) is counted, for a merged row and for a new one, and
     * a new locomotive with no day at all is counted apart: the operator is told which, rather than "no date" for both.
     *
     * MUTATION: stop counting an unusable day, or count it as no day, and this fails.
     */
    @Test
    public void testAnUnusableLastRunDayIsCountedApartFromNoDay()
    {
        String old = "FR049 dated";
        make(old, decoderType.MM2, 17);
        made.add("FR049 dated new");
        made.add("FR049 undated new");

        MarklinLocomotiveCsv.Result result = importText(HEADER
            + old + ",,MM2,17,0,2:00:00,0,0,,,2999-01-01\n"
            + "FR049 dated new,,MM2,18,0,2:00:00,0,0,,,not a day\n"
            + "FR049 undated new,,MM2,19,0,2:00:00,0,0,,,\n");

        assertEquals(result.badLastRun, 2, "the unusable days are not counted");
        assertEquals(result.addedWithoutRuntime, 1, "the locomotive with no day is not counted apart");
        assertEquals(model.getLocByName(old).getTotalRuntime(), 0L);
    }

    /**
     * Minutes or seconds over 59, or an absurd number of hours, make a runtime unreadable: only the runtime is left alone
     * (a total that is too big can never come down), the rest of the row is used, and the row is counted.
     *
     * MUTATION: skip the row for its runtime, or stop checking minutes, seconds or hours, and this fails.
     */
    @Test
    public void testARuntimeThatCannotBeRightIsLeftAloneAndTheRowIsKept()
    {
        String name = "FR049 timed";
        MarklinLocomotive l = make(name, decoderType.MM2, 20);

        int bad = 0;

        for (String runtime : new String[] {"0:75:00", "1:00:61", "99999999:00:00", "xx"})
        {
            MarklinLocomotiveCsv.Result result = importText(HEADER + name + ",,MM2,20,0," + runtime + ",0,0,Rail" + bad + ",,2024-06-06\n");

            assertEquals(result.badRuntime, 1, "a runtime of " + runtime + " is not counted as unreadable");
            assertTrue(result.skipped.isEmpty(), "a runtime of " + runtime + " skipped the row");
            assertEquals(result.merged, 1);
            assertEquals(l.getTotalRuntime(), 0L, "a runtime of " + runtime + " was filed");

            bad++;
        }

        importText(HEADER + name + ",,DCC,21,0,0:75:00,0,0,,,2024-06-06\n");

        assertEquals(l.getAddress(), 21, "the address of a row with a bad runtime was not taken");
    }

    /**
     * An existing name takes the file's address and decoder, through the model's own door; a Multi-Unit row converts
     * nothing; an address the decoder cannot have is left and counted; the same file twice changes nothing the second time.
     *
     * MUTATION: leave the address alone, call setAddress instead of changeLocAddress, turn a row with the Multi-Unit
     * decoder into a change, or stop counting the address no decoder takes, and this fails.
     */
    @Test
    public void testAddressAndDecoderFollowTheFile()
    {
        String name = "FR049 moved";
        MarklinLocomotive l = make(name, decoderType.MFX, 33);

        l.setArrivalFunc(20);
        l.setDepartureFunc(10);

        assertEquals(l.getArrivalFunc(), Integer.valueOf(20), "precondition: an MFX locomotive has function 20");

        MarklinLocomotiveCsv.Result result = importText(OLD + name + ",,MM2,44,0,0:00:00,0,0,,\n");

        assertEquals(result.readdressed, Arrays.asList(name));
        assertEquals(l.getDecoderType(), decoderType.MM2);
        assertEquals(l.getAddress(), 44);
        assertEquals(model.getLocByName(name), l, "the locomotive was replaced rather than changed");
        assertNull(l.getArrivalFunc(), "an arrival function beyond the new decoder's functions was kept");
        assertNull(l.getDepartureFunc(), "a departure function beyond the new decoder's functions was kept");

        // THE SAME FILE AGAIN
        assertTrue(importText(OLD + name + ",,MM2,44,0,0:00:00,0,0,,\n").readdressed.isEmpty());

        // A MULTI-UNIT ROW
        assertTrue(importText(OLD + name + ",,Multi-Unit,55,0,0:00:00,0,0,,\n").readdressed.isEmpty());
        assertEquals(l.getDecoderType(), decoderType.MM2);
        assertEquals(l.getAddress(), 44, "a Multi-Unit row changed an existing locomotive");

        // AN ADDRESS NO DECODER OF THAT KIND TAKES
        MarklinLocomotiveCsv.Result refused = importText(OLD + name + ",,MM2,500,0,0:00:00,0,0,,\n");

        assertTrue(refused.readdressed.isEmpty());
        assertEquals(l.getAddress(), 44, "an address out of range was taken");
        assertEquals(refused.merged, 1, "the row was not merged");
        assertEquals(refused.addressInvalid, 1, "an address no decoder takes is not counted");
    }

    /**
     * A new Multi-Unit row, or a row for a locomotive linked into a multi-unit ("MU MFX"), in any language the program
     * speaks, is left out and counted apart with its reason: it would arrive as a plain locomotive with its links gone.  An
     * existing name with such a row is merged, keeps its decoder, and is counted with them.  Other text ("Steam") is
     * not a multi-unit, only unreadable.
     *
     * MUTATION: read any text as a multi-unit, a linked row as a plain one, or an existing row's decoder as nothing worth
     * counting, and this fails.
     */
    @Test
    public void testMultiUnitRowsAreLeftOutAndCounted()
    {
        String name = "FR049 head";
        MarklinLocomotive l = make(name, decoderType.MFX, 21);

        String german = java.util.ResourceBundle.getBundle("org.traincontrol.resources.messages", java.util.Locale.GERMAN)
            .getString("loc.multiUnit");

        MarklinLocomotiveCsv.Result result = importText(OLD
            + "FR049 mu one,,Multi-Unit,3,0,0:00:00,0,0,,\n"
            + "FR049 mu two,,MU MFX,22,0,0:00:00,0,0,,\n"
            + name + ",,MU MFX,99,0,0:00:00,0,0,Rail,\n"
            + "FR049 steam,,Steam,23,0,0:00:00,0,0,,\n"
            + "FR049 mu three,," + german + ",24,0,0:00:00,0,0,,\n");

        assertNull(model.getLocByName("FR049 mu one"));
        assertNull(model.getLocByName("FR049 mu two"), "a linked row arrived as a plain locomotive");
        assertNull(model.getLocByName("FR049 mu three"), "a German multi-unit row arrived as a plain locomotive");
        assertNull(model.getLocByName("FR049 steam"));
        assertEquals(result.leftOutMultiUnit, 4, "the new multi-unit rows and the existing locomotive's are not counted together");
        assertEquals(result.skipped.get(2), Why.MULTI_UNIT);
        assertEquals(result.skipped.get(3), Why.MULTI_UNIT);
        assertEquals(result.skipped.get(5), Why.UNREADABLE, "Steam was taken for a multi-unit");
        assertEquals(result.skipped.get(6), Why.MULTI_UNIT);
        assertEquals(result.merged, 1);
        assertEquals(l.getAddress(), 21, "a linked row changed an existing locomotive's address");
        assertEquals(l.getStructuredNotes().getRailway(), "Rail");
    }

    /**
     * Every word a version has written for a multi-unit is one, so a file outlives a change of the word (OB-653).
     *
     * MUTATION: in `MarklinLocomotiveCsv`, leave a word out of `MULTI_UNIT_LABELS` that no language uses now.
     */
    @Test
    public void testEveryWordAMultiUnitHasHadIsKnown()
    {
        String[] words = {"Multi_Unit", "Multi Unit", "Multi-Unit", "Multitraktion", "Mehrfachtraktion",
            "Tracci\u00f3n m\u00faltiple", "Unit\u00e9 multiple", "Trazione multipla", "Meervoudige tractie",
            "Trakcja wielokrotna", "Multipelkoppling"};
        StringBuilder rows = new StringBuilder(OLD);

        for (int i = 0; i < words.length; i++) rows.append("FR049 word ").append(i).append(",,").append(words[i])
            .append(",").append(3 + i).append(",0,0:00:00,0,0,,\n");

        MarklinLocomotiveCsv.Result result = importText(rows.toString());

        assertEquals(result.leftOutMultiUnit, words.length, "the words known; the rows left out: " + result.skipped);
    }

    /**
     * A name of the longest length rename allows is read; one longer is not.
     *
     * MUTATION: refuse the longest name, or accept a longer one, and this fails.
     */
    @Test
    public void testTheLongestNameRenameAllowsIsRead()
    {
        String longest = "FR049 xxxxxxxxxxxxxxxxxxxxxxxx";
        String tooLong = longest + "y";
        made.add(longest);

        MarklinLocomotiveCsv.Result result = importText(OLD + longest + ",,MM2,23,0,0:00:00,0,0,,\n" + tooLong
            + ",,MM2,24,0,0:00:00,0,0,,\n");

        assertEquals(longest.length(), 30);
        assertNotNull(model.getLocByName(longest), "a name of thirty letters was not read");
        assertNull(model.getLocByName(tooLong));
        assertEquals(result.skipped.get(3), Why.UNREADABLE);
    }

    /**
     * Excel on a European Windows saves with semicolons: the separator is taken from the header, and a field holding the
     * other separator stays whole in quotes.
     *
     * MUTATION: always split on commas, and this fails.
     */
    @Test
    public void testAFileWithSemicolonsIsRead()
    {
        String name = "FR049 semi";
        made.add(name);

        MarklinLocomotiveCsv.Result result = importText(OLD.replace(',', ';')
            + name + ";;MM2;25;0;1:00:00;0;0;Rail, with comma;\"Note; with semicolon\"\n");

        assertEquals(result.added, 1, "a semicolon file was not read");
        assertEquals(model.getLocByName(name).getStructuredNotes().getNotes(), "Note; with semicolon");
        assertEquals(model.getLocByName(name).getStructuredNotes().getRailway(), "Rail, with comma");
    }

    /**
     * Rows Excel pads a sheet with (only separators) are no rows and are not counted as skipped; a file with carriage
     * returns for line ends reads like any other.
     *
     * MUTATION: count a row of nothing but separators, or read a carriage return as part of a field, and this fails.
     */
    @Test
    public void testBlankRowsAndACarriageReturnFileAreRead()
    {
        String name = "FR049 padded";
        made.add(name);

        MarklinLocomotiveCsv.Result result = importText(OLD.replace(',', ';') + name + ";;MM2;26;0;0:00:00;0;0;;\n;;;;;;;;;\n;;;;;;;;;\n");

        assertEquals(result.added, 1);
        assertTrue(result.skipped.isEmpty(), "blank rows were counted: " + result.skipped);

        String old = "FR049 cr only";
        made.add(old);

        assertEquals(importText((OLD + old + ",,MM2,27,0,0:00:00,0,0,,\n").replace('\n', '\r')).added, 1,
            "a file with carriage returns for line ends was not read");
    }

    /**
     * What is set here stays; what is empty here is filled from the file.
     *
     * MUTATION: let the file win, or fill nothing, and this fails.
     */
    @Test
    public void testSetFieldsStayAndEmptyOnesFill()
    {
        String name = "FR049 half full";
        MarklinLocomotive l = make(name, decoderType.MM2, 5);

        l.setPreferredSpeed(33);
        l.setStructuredNotes(0, 1980, "Mine", "");

        importText(OLD + name + ",,MM2,5,70,0:00:00,1940,1990,Theirs,From the file\n");

        assertEquals(l.getPreferredSpeed(), 33, "a preset speed already set was replaced");
        assertEquals(l.getStructuredNotes().getEndYear(), 1980, "an end year already set was replaced");
        assertEquals(l.getStructuredNotes().getRailway(), "Mine", "a railway already set was replaced");
        assertEquals(l.getStructuredNotes().getStartYear(), 1940, "an empty start year was not filled");
        assertEquals(l.getStructuredNotes().getNotes(), "From the file", "empty notes were not filled");

        String bare = "FR049 bare";
        MarklinLocomotive b = make(bare, decoderType.MM2, 6);

        importText(OLD + bare + ",,MM2,6,70,0:00:00,0,0,,\n");

        assertEquals(b.getPreferredSpeed(), 70, "an empty preset speed was not filled");
    }

    /**
     * A train with a speed is never re-addressed: the plan names it with the power on, and with the power off too, since
     * the old decoder resumes on Go while the stop went to the new address.  A standing train is not named.
     *
     * MUTATION: ask no speed, or look at the power first, and this fails.
     */
    @Test
    public void testATrainWithASpeedIsNamedWhateverThePower() throws Exception
    {
        String name = "FR049 rolling";
        MarklinLocomotive l = make(name, decoderType.MM2, 36);

        MarklinLocomotiveCsv csv = read(OLD + name + ",,DCC,37,0,0:00:00,0,0,,\n");

        // The simulated station starts with the power on and does not echo a stop, so the power is set where the model keeps it.
        java.lang.reflect.Field power = Reflect.field(MarklinControlStation.class, "powerState");

        try
        {
            assertTrue(model.getPowerState(), "precondition: the power is on");
            assertTrue(csv.movingToReaddress(csv.plan(model), model).isEmpty(), "a standing train is named");

            l.setSpeed(30);
            l.waitForSpeedAtOrAbove(1);

            assertEquals(csv.movingToReaddress(csv.plan(model), model), Arrays.asList(name), "a moving train the file would re-address is not named");
            assertTrue(moving(OLD + name + ",,MM2,36,0,0:00:00,0,0,,\n").isEmpty(),
                "a moving train the file would not re-address is named");

            power.setBoolean(model, false);

            assertTrue(l.getSpeed() > 0, "precondition: the train still has its speed");
            assertEquals(csv.movingToReaddress(csv.plan(model), model), Arrays.asList(name), "a train stopped by the power with a speed set is not named");
        }
        finally
        {
            power.setBoolean(model, true);

            l.setSpeed(0);
            l.waitForSpeedBelow(1);
        }
    }

    /**
     * A member its moving head drives counts as having a speed even when its own is 0 (speed 1 times 0.5): the plan
     * names it and the import keeps its address, as Locomotive Settings refuses it.  Both ask
     * `Locomotive.hasSpeedAmong`.
     *
     * MUTATION: ask only the locomotive's own speed in `movingToReaddress` and `apply`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testAMemberOfAMovingHeadIsNamedAndKeepsItsAddress() throws Exception
    {
        MarklinLocomotive head = make("AVA3 head", decoderType.MM2, 44);
        MarklinLocomotive member = make("AVA3 member", decoderType.MM2, 45);

        Map<String, Double> link = new HashMap<>();

        link.put(member.getName(), 0.5);

        assertEquals(head.setLinkedLocomotives(link), 1, "precondition: the consist was not made");

        String file = OLD + member.getName() + ",,DCC,46,0,0:00:00,0,0,,\n";

        try
        {
            head.setSpeed(1);
            head.waitForSpeedAtOrAbove(1);

            assertEquals(member.getSpeed(), 0, "precondition: the member's own speed is 0");

            assertEquals(moving(file), Arrays.asList(member.getName()),
                "the import would re-address a member its moving head drives, which Locomotive Settings refuses");

            MarklinLocomotiveCsv.Result result = importText(file);

            assertEquals(member.getAddress(), 45, "the import re-addressed a member its moving head drives");
            assertEquals(result.kept.size(), 1);
            assertEquals(result.kept.get(0).why, MarklinLocomotiveCsv.Keep.MOVING);
        }
        finally
        {
            head.setSpeed(0);
            head.waitForSpeedBelow(1);
        }
    }

    /**
     * An import never breaks a multi-unit: a member given the address of its head keeps its address and is counted, and the
     * consist stays whole.
     *
     * MUTATION: let the file give a member its head's address, and this fails.
     */
    @Test
    public void testAMemberKeepsItsAddressWhenTheFileWouldBreakItsConsist()
    {
        MarklinLocomotive head = make("FR049 consist head", decoderType.MM2, 40);
        MarklinLocomotive member = make("FR049 consist member", decoderType.MM2, 41);

        Map<String, Double> link = new HashMap<>();

        link.put(member.getName(), 1.0);

        assertEquals(head.setLinkedLocomotives(link), 1, "precondition: the consist was not made");

        MarklinLocomotiveCsv.Result result = importText(OLD + member.getName() + ",,MM2,40,0,0:00:00,0,0,,\n");

        assertEquals(result.kept.size(), 1, "the address change that breaks a consist is not counted");
        assertEquals(result.kept.get(0).name, member.getName(), "the locomotive that keeps its address is not named");
        assertEquals(result.kept.get(0).why, MarklinLocomotiveCsv.Keep.CONSIST);
        assertEquals(member.getAddress(), 41, "a member was given its head's address");
        assertTrue(head.getLinkedLocomotiveNames().containsKey(member.getName()), "the consist lost its member");
    }

    /**
     * The addresses are decided once, each change judged against the addresses as the earlier ones leave them: when the
     * file moves a member of a consist away first, a train with a speed that is moved onto the freed address is in the
     * plan, and is named, not re-addressed unasked.
     *
     * MUTATION: judge every change against the addresses as they are now, and this fails.
     */
    @Test
    public void testAClashFreedByAnEarlierRowStillMeetsTheMovingCheck() throws Exception
    {
        MarklinLocomotive head = make("FR049 plan head", decoderType.MM2, 60);
        MarklinLocomotive first = make("FR049 plan first", decoderType.MM2, 61);
        MarklinLocomotive second = make("FR049 plan second", decoderType.MM2, 62);

        Map<String, Double> link = new HashMap<>();

        link.put(first.getName(), 1.0);
        link.put(second.getName(), 1.0);

        assertEquals(head.setLinkedLocomotives(link), 2, "precondition: the consist was not made");

        second.setSpeed(40);
        second.waitForSpeedAtOrAbove(1);

        try
        {
            MarklinLocomotiveCsv csv = read(OLD
                + first.getName() + ",,MM2,63,0,0:00:00,0,0,,\n"
                + second.getName() + ",,MM2,61,0,0:00:00,0,0,,\n");

            MarklinLocomotiveCsv.Plan plan = csv.plan(model);

            assertEquals(plan.moves.size(), 2, "the second change was judged against the addresses as they are now");
            assertEquals(csv.movingToReaddress(plan, model), Arrays.asList(second.getName()), "the moving train in the plan is not named");
        }
        finally
        {
            second.setSpeed(0);
            second.waitForSpeedBelow(1);
        }
    }

    /**
     * The plan names the locomotives that would end up sharing an address, so the question can: two new ones at an
     * address nobody here holds.  A new name at an address held here is a possible duplicate, asked in its own table
     * instead, so it names no shared address (FR-249).
     *
     * MUTATION: leave the possible duplicates among the shared, or the new locomotives out of the count, and this fails.
     */
    @Test
    public void testTheLocomotivesThatWouldShareAnAddressAreNamed()
    {
        make("FR049 sits on 50", decoderType.MM2, 50);
        made.addAll(Arrays.asList("FR049 arrives on 50", "FR249 pair a", "FR249 pair b"));

        MarklinLocomotiveCsv csv = read(OLD + "FR049 arrives on 50,,MM2,50,0,0:00:00,0,0,,\n"
            + "FR249 pair a,,DCC,2041,0,0:00:00,0,0,,\nFR249 pair b,,DCC,2041,0,0:00:00,0,0,,\n");

        List<List<String>> named = new ArrayList<>();

        for (MarklinLocomotiveCsv.Shared shared : csv.sharedAddresses(model, csv.plan(model))) named.add(shared.names);

        assertEquals(named, Arrays.asList(Arrays.asList("FR249 pair a", "FR249 pair b")),
            "the new locomotives sharing a free address are not named, or a possible duplicate is");
    }

    /**
     * A new name at an address held here is asked in the duplicates table, so a shared address names and counts only the
     * others: a locomotive the file moves onto that address, and the one already there (FR-249).
     *
     * MUTATION: leave the possible duplicates in `sharedAddresses`'s locomotives, and this fails.
     */
    @Test
    public void testAPossibleDuplicateIsNotNamedOnASharedAddress()
    {
        make("FR249 sits", decoderType.MFX, 15051);
        make("FR249 moves", decoderType.MFX, 15052);
        made.add("FR249 twin");

        MarklinLocomotiveCsv csv = read(OLD + "FR249 moves,,MFX,15051,0,0:00:00,0,0,,\n"
            + "FR249 twin,,MFX,15051,0,0:00:00,0,0,,\n");
        List<List<String>> named = new ArrayList<>();

        for (MarklinLocomotiveCsv.Shared shared : csv.sharedAddresses(model, csv.plan(model)))
        {
            List<String> names = new ArrayList<>(shared.names);

            java.util.Collections.sort(names);
            named.add(names);
        }

        assertEquals(named, Arrays.asList(Arrays.asList("FR249 moves", "FR249 sits")),
            "the shared address names or counts the possible duplicate");
    }

    /**
     * An answer that cannot be carried out is said: a Merge, Replace or Ignore on a row that is no longer a possible
     * duplicate adds the file's locomotive instead, and the result names it (FR-249).
     *
     * MUTATION: in `MarklinLocomotiveCsv.apply`, drop the row from `notRenamed` or `notLeftOut`, and this fails.
     */
    @Test
    public void testAnAnswerThatCannotBeCarriedOutIsSaid()
    {
        made.addAll(Arrays.asList("FR249 gone new", "FR249 gone old", "FR249 gone replace"));

        MarklinLocomotiveCsv csv = read(OLD + "FR249 gone new,,MFX,15061,0,0:00:00,0,0,,\n"
            + "FR249 gone old,,MFX,15062,0,0:00:00,0,0,,\nFR249 gone replace,,MFX,15063,0,0:00:00,0,0,,\n");
        MarklinLocomotiveCsv.Result result = answered(csv, "FR249 gone new", MarklinLocomotiveCsv.Choice.MERGE,
            "FR249 gone old", MarklinLocomotiveCsv.Choice.IGNORE, "FR249 gone replace", MarklinLocomotiveCsv.Choice.REPLACE);

        assertEquals(result.notRenamed.toString(), "{FR249 gone new=GONE, FR249 gone replace=GONE}",
            "a Merge or Replace with nothing to rename is not said");
        assertEquals(result.notLeftOut, Arrays.asList("FR249 gone old"), "an Ignore that added the row is not said");
        assertNotNull(model.getLocByName("FR249 gone new"), "the row was not added");
        assertNotNull(model.getLocByName("FR249 gone old"), "the row was not added");
        assertNotNull(model.getLocByName("FR249 gone replace"), "the row was not added");
    }

    /**
     * A row that cannot be read is skipped and its line is named; the rows around it still come in.  Lines count the
     * physical lines of the file, so a quoted note over several lines moves the next row down.  A last run day nobody can
     * read is no reason to skip a row.
     *
     * MUTATION: count rows rather than lines, stop at the first bad row, or skip a row for its last run day, and this fails.
     */
    @Test
    public void testRowsThatCannotBeReadAreSkippedAndNamed()
    {
        String ok1 = "FR049 ok one";
        String ok2 = "FR049 ok two";
        made.add(ok1);
        made.add(ok2);

        String csv = HEADER
            + ok1 + ",,MFX,41,0,0:00:00,0,0,,\"a\nb\nc\",\n"                          // line 2, to line 4
            + "FR049 bad address,,MFX,abc,0,0:00:00,0,0,,,\n"                         // line 5
            + "FR049 no such address,,MFX,0,0,0:00:00,0,0,,,\n"                       // line 6
            + "FR049 bad runtime,,MFX,42,0,xx,0,0,,,\n"                               // line 7, kept: only the runtime is bad
            + "FR049 short row,,MFX,43\n"                                             // line 8
            + "FR049 multi,,Multi-Unit,44,0,0:00:00,0,0,,,\n"                         // line 9
            + ",,MFX,45,0,0:00:00,0,0,,,\n"                                           // line 10
            + "FR049 speed,,MFX,46,101,0:00:00,0,0,,,\n"                              // line 11
            + ok1 + ",,MFX,47,0,0:00:00,0,0,,,\n"                                     // line 12 (the name twice)
            + "\n"                                                                    // line 13, blank: not a row
            + ok2 + ",,MM2,48,0,0:00:00,0,0,,,not a date\n"                           // line 14
            + "FR049 open quote,,MFX,49,0,0:00:00,0,0,,\"never closed\n";             // line 15 to the end

        MarklinLocomotiveCsv csv0 = read(csv);

        assertTrue(csv0.isLocomotiveFile());

        List<Integer> expected = Arrays.asList(5, 6, 8, 9, 10, 11, 12, 15);

        assertEquals(new ArrayList<>(csv0.skipped(model).keySet()), expected, "the lines the preview names are not the unusable ones");
        assertEquals(csv0.countNew(model), 3);

        int locsBefore = model.getLocomotives().size();

        MarklinLocomotiveCsv.Result result = csv0.apply(model, csv0.plan(model));

        made.add("FR049 bad runtime");

        assertEquals(new ArrayList<>(result.skipped.keySet()), expected, "the lines the result names are not the unusable ones");
        assertEquals(result.skipped.get(6), Why.ADDRESS);
        assertEquals(result.skipped.get(9), Why.MULTI_UNIT);
        assertEquals(result.added, 3);
        assertEquals(result.badRuntime, 1);
        assertEquals(model.getLocomotives().size(), locsBefore + 3, "a skipped row added a locomotive");
        assertNull(model.getLocByName("FR049 bad address"));
        assertNull(model.getLocByName("FR049 no such address"));
        assertNull(model.getLocByName("FR049 multi"));
        assertEquals(model.getLocByName(ok1).getAddress(), 41, "the second row of one name changed the first");
        assertEquals(model.getLocByName(ok1).getStructuredNotes().getNotes(), "a\nb\nc");
        assertEquals(model.getLocByName(ok2).getDecoderType(), decoderType.MM2);
    }

    /**
     * A file that is not a locomotive export is refused whole, and reading changes nothing.
     *
     * MUTATION: accept a file with no Name column, and this fails.
     */
    @Test
    public void testAFileThatIsNotAnExportIsRefused()
    {
        int locsBefore = model.getLocomotives().size();

        for (String text : new String[] {"", "\n\n", "{\"routes\": []}", "Address,Notes\n1,x\n", "\"Name,unclosed\n"})
        {
            MarklinLocomotiveCsv csv = read(text);

            assertFalse(csv.isLocomotiveFile(), "read as a locomotive file: " + text.replace("\n", "\\n"));
            assertTrue(csv.getRows().isEmpty());
        }

        assertEquals(model.getLocomotives().size(), locsBefore);
    }

    /**
     * A file saved with Windows line endings, or with a byte order mark, reads as the export does.
     *
     * MUTATION: keep the carriage return in the last field, and this fails.
     */
    @Test
    public void testWindowsLineEndingsAndAByteOrderMarkRead()
    {
        String name = "FR049 crlf";
        made.add(name);

        importText("\uFEFF" + OLD.replace("\n", "\r\n") + name + ",,MFX,52,10,0:01:00,1900,1910,GWR,Plain\r\n");

        Locomotive l = model.getLocByName(name);

        assertNotNull(l);
        assertEquals(l.getStructuredNotes().getNotes(), "Plain", "a carriage return stayed on the last field");
    }

    /**
     * A train that begins to move after the plan was made is not re-addressed, and its address stays held for the rows
     * after it: the next row does not land on it (it would put two locomotives on one address, or drop a consist link).
     *
     * MUTATION: leave out the speed check in `apply`, or the held address, and this fails.
     */
    @Test
    public void testATrainThatBeginsToMoveIsKeptAndItsAddressStaysHeld() throws Exception
    {
        MarklinLocomotive moving = make("FR049 late mover", decoderType.MM2, 30);
        MarklinLocomotive next = make("FR049 late next", decoderType.MM2, 32);

        MarklinLocomotiveCsv csv = read(OLD + moving.getName() + ",,DCC,31,0,0:00:00,0,0,,\n"
            + next.getName() + ",,MM2,30,0,0:00:00,0,0,,\n");

        MarklinLocomotiveCsv.Plan plan = csv.plan(model);

        assertEquals(plan.moves.size(), 2, "precondition: both changes are in the plan");

        moving.setSpeed(40);
        moving.waitForSpeedAtOrAbove(1);

        try
        {
            MarklinLocomotiveCsv.Result result = csv.apply(model, plan);

            assertEquals(moving.getAddress(), 30, "a train that began to move was re-addressed");
            assertEquals(next.getAddress(), 32, "the next row landed on the address a moving train still holds");
            assertEquals(result.kept.size(), 2);
            assertEquals(result.kept.get(0).why, MarklinLocomotiveCsv.Keep.MOVING);
            assertEquals(result.kept.get(1).why, MarklinLocomotiveCsv.Keep.HELD);
        }
        finally
        {
            moving.setSpeed(0);
            moving.waitForSpeedBelow(1);
        }
    }

    /**
     * Only rows really left out are counted as multi-unit rows left out: an existing name with "Steam", with no decoder,
     * with no decoder column, or with a linked label at the address it already has was merged and left nothing out.
     *
     * MUTATION: count every existing row that is not plain, and this fails.
     */
    @Test
    public void testOnlyRowsReallyLeftOutAreCounted()
    {
        make("FR049 left steam", decoderType.MFX, 24);
        make("FR049 left blank", decoderType.MFX, 25);
        make("FR049 left same", decoderType.MFX, 26);
        make("FR049 left other", decoderType.MFX, 27);
        make("FR049 left nocolumn", decoderType.MFX, 29);

        MarklinLocomotiveCsv.Result result = importText(OLD
            + "FR049 left steam,,Steam,24,0,0:00:00,0,0,,\n"
            + "FR049 left blank,,,25,0,0:00:00,0,0,,\n"
            + "FR049 left same,,MU MFX,26,0,0:00:00,0,0,,\n"
            + "FR049 left other,,MU MFX,99,0,0:00:00,0,0,,\n");

        assertEquals(result.merged, 4);
        assertEquals(result.leftOutMultiUnit, 1, "rows that left nothing out were counted");

        assertEquals(importText("Name,Address,Notes\nFR049 left nocolumn,29,Note\n").leftOutMultiUnit, 0,
            "a file with no decoder column left something out");
    }

    /**
     * After UTF-8 fails a file is read in the machine's own code page when that is a single-byte one, else in Windows-1252.
     *
     * MUTATION: always answer Windows-1252, and this fails.
     */
    @Test
    public void testTheMachinesCodePageIsTheFallbackWhenItIsSingleByte()
    {
        assertEquals(MarklinLocomotiveCsv.fallbackFor(Charset.forName("windows-1250")), Charset.forName("windows-1250"));
        assertEquals(MarklinLocomotiveCsv.fallbackFor(Charset.forName("UTF-8")), Charset.forName("windows-1252"));
        assertEquals(MarklinLocomotiveCsv.fallbackFor(Charset.forName("UTF-16")), Charset.forName("windows-1252"));
    }

    /**
     * The export's columns and the saved form of a locomotive are as they were, apart from the LastRun column Adam asked
     * for and the saved fields of a Sync answer (D171, FR-249): the header the importer reads, the saved record's version
     * and fields (a change there is a change to LocDB.data), and an imported locomotive saves and loads like any other.
     *
     * MUTATION: add a column to the export or a field to MarklinSimpleComponent, and this fails.
     */
    @Test
    public void testTheExportAndTheSavedFormAreUnchanged() throws Exception
    {
        assertTrue(model.exportLocsToCSV().startsWith(HEADER), "the export's header changed");

        ObjectStreamClass saved = ObjectStreamClass.lookup(MarklinSimpleComponent.class);

        assertEquals(saved.getSerialVersionUID(), -9111893030704758839L, "the saved record's version changed");

        List<String> fields = new ArrayList<>();

        for (ObjectStreamField f : saved.getFields()) fields.add(f.getName());

        assertEquals(new TreeSet<>(fields), new TreeSet<>(Arrays.asList("address", "arrivalFunction", "centralStationLinkedLocomotives",
            "conditions", "customFunctions", "declinedStationAddress", "declinedStationName", "departureFunction", "functionTriggerTypes", "functionTypes", "functions",
            "historicalOperatingTimeNew", "linkedLocomotives", "localFunctionImageURLs", "localImageURL", "name", "notes",
            "numActuations", "preferredFunctions", "preferredSpeed", "accessoryDecoderType", "reversible", "route",
            "routeEnabled", "s88", "s88TriggerType", "state", "syncIgnored", "trainLength", "type")), "the saved record's fields changed");

        String name = "FR049 saved";
        made.add(name);

        importText(HEADER + name + ",,MFX,61,20,2:00:00,1930,1940,LNER,Saved,2024-04-04\n");

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(bytes))
        {
            out.writeObject(new MarklinSimpleComponent(model.getLocByName(name)));
        }

        MarklinSimpleComponent back;

        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray())))
        {
            back = (MarklinSimpleComponent) in.readObject();
        }

        assertEquals(back.getName(), name);
        assertEquals(back.getAddress(), 61);
        assertEquals(back.getPreferredSpeed(), 20);
        assertEquals(back.getHistoricalOperatingTime().values().stream().mapToLong(Long::longValue).sum(), 7200000L);
        assertTrue(back.getLocNotes().contains("LNER"));
    }

    /** A multi-unit of the station whose member kept its own name here: the member is "named" by the station's name. */
    private static MarklinLocomotive[] aHeadWhoseMemberKeptItsName(String tag, int address) throws Exception
    {
        String station = tag + " station name";

        MarklinLocomotive head = make(tag + " head", decoderType.MM2, address);
        MarklinLocomotive member = make(tag + " member", decoderType.MM2, address + 1);
        MarklinLocomotive other = make(tag + " other", decoderType.MM2, address + 2);

        model.changeLocAddress(head.getName(), address, decoderType.MULTI_UNIT);

        Map<String, Double> names = new HashMap<>();

        names.put(station, 0.5);
        names.put(other.getName(), 1.0);

        head.setModelMultiUnitLocomotives(names);
        member.setDeclinedStationName(station);

        return new MarklinLocomotive[] { head, member, other };
    }

    /**
     * A member of a station multi-unit whose rename was answered No still counts as moving with its head, and the
     * import keeps its address.
     *
     * MUTATION: in `Locomotive.hasSpeedAmong`, look the member up in the head's names by `l.getName()` again.
     */
    @Test(timeOut = 60000)
    public void testAMemberWhoseRenameWasAnsweredNoIsMovingWithItsStationHead() throws Exception
    {
        MarklinLocomotive[] rig = aHeadWhoseMemberKeptItsName("SMU1", 60);
        MarklinLocomotive head = rig[0];
        MarklinLocomotive member = rig[1];

        try
        {
            head.setSpeed(1);
            head.waitForSpeedAtOrAbove(1);

            assertTrue(member.hasSpeedAmong(model.getLocomotives()),
                "Locomotive Settings does not see the member as moving with its head");
        }
        finally
        {
            head.setSpeed(0);
            head.waitForSpeedBelow(1);
        }
    }

    /**
     * The same member is a member to the import: given the address of the head's other member, it keeps its own.
     *
     * MUTATION: in `MarklinLocomotiveCsv.membersOf`, keep the station's names as they are instead of the names here.
     */
    @Test
    public void testAMemberWhoseRenameWasAnsweredNoKeepsItsAddressInTheImport() throws Exception
    {
        MarklinLocomotive[] rig = aHeadWhoseMemberKeptItsName("SMU2", 70);
        MarklinLocomotive member = rig[1];
        MarklinLocomotive other = rig[2];

        MarklinLocomotiveCsv.Result result = importText(OLD + member.getName() + ",,MM2," + other.getAddress()
            + ",0,0:00:00,0,0,,\n");

        assertEquals(result.kept.size(), 1, "the address change that breaks a consist is not counted");
        assertEquals(result.kept.get(0).why, MarklinLocomotiveCsv.Keep.CONSIST);
        assertEquals(member.getAddress(), 71, "a member was given the address of another of its station's members");
    }

    /**
     * A station multi-unit's member is the locomotive that holds its name here, not one that declined that name, in
     * either database order (the two swap roles): the member list, the moving guard and the import all pick the holder.
     *
     * MUTATION: in `Locomotive.stationMember`, take the first locomotive in the list that holds or declined the name.
     */
    @Test(timeOut = 60000)
    public void testANameHeldHereBeatsTheSameNameDeclined() throws Exception
    {
        MarklinLocomotive head = make("SMU3 head", decoderType.MM2, 74);
        MarklinLocomotive[] pair = { make("SMU3 one", decoderType.MM2, 75), make("SMU3 two", decoderType.MM2, 76) };
        MarklinLocomotive mate = make("SMU3 mate", decoderType.MM2, 77);
        List<String> wrong = new ArrayList<>();

        model.changeLocAddress(head.getName(), 74, decoderType.MULTI_UNIT);

        for (int i = 0; i < 2; i++)
        {
            MarklinLocomotive holder = pair[i];
            MarklinLocomotive decliner = pair[1 - i];
            int at = holder.getAddress();
            String order = holder.getName() + " holds the name " + decliner.getName() + " declined: ";
            Map<String, Double> names = new HashMap<>();

            names.put(holder.getName(), 0.5);
            names.put(mate.getName(), 1.0);
            head.setModelMultiUnitLocomotives(names);
            decliner.setDeclinedStationName(holder.getName());

            try
            {
                List<Locomotive> members = head.getModelMultiUnitLocomotives();

                if (!members.contains(holder) || members.contains(decliner))
                {
                    wrong.add(order + "the members " + members.stream().map(Locomotive::getName)
                        .collect(java.util.stream.Collectors.toList()));
                }

                head.setSpeed(1);
                head.waitForSpeedAtOrAbove(1);

                List<Boolean> moving = Arrays.asList(holder.hasSpeedAmong(model.getLocomotives()),
                    decliner.hasSpeedAmong(model.getLocomotives()));

                if (!moving.equals(Arrays.asList(true, false))) wrong.add(order + "moving with the head " + moving);

                head.setSpeed(0);
                head.waitForSpeedBelow(1);

                MarklinLocomotiveCsv.Result result = importText(OLD + holder.getName() + ",,MM2," + mate.getAddress()
                    + ",0,0:00:00,0,0,,\n");

                if (result.kept.size() != 1 || result.kept.get(0).why != MarklinLocomotiveCsv.Keep.CONSIST
                    || holder.getAddress() != at)
                {
                    wrong.add(order + "the import did not keep the holder off its mate's address, at " + holder.getAddress());
                }
            }
            finally
            {
                head.setSpeed(0);
                head.waitForSpeedBelow(1);
                decliner.setDeclinedStationName(null);

                if (holder.getAddress() != at) model.changeLocAddress(holder.getName(), at, decoderType.MM2);
            }
        }

        assertTrue(wrong.isEmpty(), "a declined name was taken over the same name held here: " + wrong);
    }

    /** Each possible duplicate of the file against the model now, as "row address > here, here: reason". */
    private static List<String> duplicates(MarklinLocomotiveCsv csv)
    {
        List<String> out = new ArrayList<>();

        for (MarklinLocomotiveCsv.Duplicate d : csv.duplicates(model, csv.plan(model)))
        {
            List<String> here = new ArrayList<>();

            for (Locomotive l : d.here) here.add(l.getName());

            out.add(d.row.name + " " + d.address + " > " + String.join(", ", here) + ": " + d.whyNotNew);
        }

        return out;
    }

    /** The file imported with each row named in `answers` answered as the choice after it. */
    private static MarklinLocomotiveCsv.Result answered(MarklinLocomotiveCsv csv, Object... answers)
    {
        Map<MarklinLocomotiveCsv.Row, MarklinLocomotiveCsv.Choice> choices = new HashMap<>();

        for (MarklinLocomotiveCsv.Row row : csv.getRows())
        {
            int at = Arrays.asList(answers).indexOf(row.name);

            if (at >= 0) choices.put(row, (MarklinLocomotiveCsv.Choice) answers[at + 1]);
        }

        return csv.apply(model, csv.plan(model), choices);
    }

    /**
     * A possible duplicate is a file row whose name is new here, at a decoder address (type and number) a locomotive
     * here holds once the file's own moves are made (FR-249): another decoder type, a name held here, or an address the
     * file moves its holder away from is none.
     *
     * MUTATION: in `MarklinLocomotiveCsv.duplicates`, judge the addresses before the plan's moves, and this fails.
     */
    @Test
    public void testANewNameAtAHeldDecoderAddressIsAPossibleDuplicate()
    {
        make("FR249 held", decoderType.MFX, 1501);
        make("FR249 merged", decoderType.MFX, 15002);
        make("FR249 moves away", decoderType.MFX, 15003);

        MarklinLocomotiveCsv csv = read(OLD + "FR249 twin,,MFX,1501,0,0:00:00,0,0,,\n"
            + "FR249 other type,,DCC,1501,0,0:00:00,0,0,,\nFR249 merged,,MFX,15002,0,0:00:00,0,0,,\n"
            + "FR249 moves away,,MFX,15004,0,0:00:00,0,0,,\nFR249 freed,,MFX,15003,0,0:00:00,0,0,,\n");

        assertEquals(duplicates(csv), Arrays.asList("FR249 twin MFX 1501 > FR249 held: null"),
            "the possible duplicates are not the new name at the held address alone");
    }

    /**
     * Each answer does what it says (FR-249): Keep Both adds the file's locomotive beside the one here, Ignore leaves it
     * out, and Merge renames the one here to the file's name and merges the row into it: the same locomotive, so it
     * keeps its functions, running time and its place in a multi-unit, and fills its empty details from the file.
     *
     * MUTATION: in `MarklinLocomotiveCsv.apply`, add a Merge row as Keep Both, and this fails.
     */
    @Test
    public void testEachAnswerToAPossibleDuplicateDoesWhatItSays()
    {
        MarklinLocomotive both = make("FR249 both here", decoderType.MFX, 15011);
        MarklinLocomotive old = make("FR249 old here", decoderType.MFX, 15012);
        MarklinLocomotive renamed = make("FR249 renamed here", decoderType.MFX, 15013);
        MarklinLocomotive head = make("FR249 head", decoderType.MFX, 15014);

        renamed.setFunctionType(3, 7, 0);
        renamed.raiseTotalRuntimeTo(3600000L, "2026-01-02");
        head.setLinkedLocomotives(java.util.Collections.singletonMap(renamed.getName(), 1.0));
        made.addAll(Arrays.asList("FR249 both", "FR249 old", "FR249 new"));

        assertTrue(head.hasLinkedLocomotives(), "precondition: the multi-unit was not made");

        int[] functions = renamed.getFunctionTypes().clone();
        MarklinLocomotiveCsv csv = read(HEADER + "FR249 both,,MFX,15011,0,0:00:00,0,0,,,\n"
            + "FR249 old,,MFX,15012,0,0:00:00,0,0,,,\nFR249 new,,MFX,15013,0,0:00:00,1950,0,DB,,\n");
        MarklinLocomotiveCsv.Result result = answered(csv, "FR249 old", MarklinLocomotiveCsv.Choice.IGNORE, "FR249 new",
            MarklinLocomotiveCsv.Choice.MERGE);

        assertNotNull(model.getLocByName("FR249 both"), "Keep Both did not add the file's locomotive");
        assertNull(model.getLocByName("FR249 old"), "Ignore added the file's locomotive");
        assertTrue(model.getLocByName("FR249 both here") == both, "Keep Both changed the locomotive here");
        assertTrue(model.getLocByName("FR249 old here") == old, "Ignore changed the locomotive here");
        assertTrue(model.getLocByName("FR249 new") == renamed, "Merge did not rename the locomotive here");
        assertNull(model.getLocByName("FR249 renamed here"), "Merge left the old name");
        assertTrue(Arrays.equals(renamed.getFunctionTypes(), functions), "Merge lost the functions");
        assertEquals(renamed.getTotalRuntime(), 3600000L, "Merge lost the running time");
        assertEquals(head.getLinkedLocomotiveNames().keySet(), new TreeSet<>(Arrays.asList("FR249 new")),
            "Merge took the locomotive out of its multi-unit");
        assertEquals(renamed.getStructuredNotes().getRailway(), "DB", "Merge did not merge the file's details");
        assertEquals(renamed.getAddress(), 15013);
        assertEquals(result.renamed, Arrays.asList("FR249 new"));
        assertEquals(result.added + " added, " + result.ignored + " ignored, " + result.merged + " merged",
            "1 added, 1 ignored, 1 merged");
    }

    /**
     * Replace renames the locomotive here to the file's name, as Merge does, but takes every detail from the file, its
     * functions as a new locomotive has them: it keeps only its running time and its place in a multi-unit (FR-249).
     *
     * MUTATION: in `MarklinLocomotiveCsv.apply`, leave out `clear` for a Replace row, and this fails.
     */
    @Test
    public void testReplaceTakesEveryDetailFromTheFile()
    {
        MarklinLocomotive here = make("FR249 replaced here", decoderType.MFX, 15015);
        MarklinLocomotive head = make("FR249 replace head", decoderType.MFX, 15016);

        here.setFunctionType(3, 7, 0);
        here.setLocalFunctionImageURL(3, "icon.png");
        here.setPreferredFunctions(new boolean[] {true, true});
        here.setDepartureFunc(2);
        here.setArrivalFunc(1);
        here.setReversible(true);
        here.setTrainLength(5);
        here.setLocalImageURL("picture.png");
        here.setPreferredSpeed(40);
        here.setStructuredNotes(1900, 1950, "DR", "kept here");
        here.raiseTotalRuntimeTo(3600000L, "2026-01-02");
        head.setLinkedLocomotives(java.util.Collections.singletonMap(here.getName(), 1.0));
        made.add("FR249 replaced");

        MarklinLocomotiveCsv.Result result = answered(read(HEADER
            + "FR249 replaced,,MFX,15015,25,0:00:00,1960,0,,,\n"), "FR249 replaced", MarklinLocomotiveCsv.Choice.REPLACE);

        assertTrue(model.getLocByName("FR249 replaced") == here, "Replace did not rename the locomotive here");
        assertEquals(here.getFunctionTypes(), new int[here.getNumF()], "Replace kept the function types");
        assertTrue(!here.isCustomFunctions() && here.getLocalFunctionImageURLs().isEmpty(), "Replace kept the icons");
        assertEquals(here.getPreferredFunctions(), new boolean[here.getNumF()], "Replace kept the function preset");
        assertEquals(here.getDepartureFunc() + " " + here.getArrivalFunc() + " " + here.isReversible() + " "
            + here.getTrainLength() + " " + here.getLocalImageURL(), "null null false 0 null",
            "Replace kept the locomotive's own settings");
        assertEquals(here.getPreferredSpeed() + " " + here.getStructuredNotes().getStartYear() + " "
            + here.getStructuredNotes().getEndYear() + " [" + here.getStructuredNotes().getRailway() + "] ["
            + here.getStructuredNotes().getNotes() + "]", "25 1960 0 [] []", "Replace did not take the file's details");
        assertEquals(here.getTotalRuntime(), 3600000L, "Replace lost the running time");
        assertEquals(head.getLinkedLocomotiveNames().keySet(), new TreeSet<>(Arrays.asList("FR249 replaced")),
            "Replace took the locomotive out of its multi-unit");
        assertEquals(result.renamed + " " + result.replaced + " replaced, " + result.merged + " merged",
            "[FR249 replaced] 1 replaced, 0 merged");
    }

    /**
     * Merge and Replace may not rename where several locomotives here share the address, where the file also lists the
     * one here, or where it is running, and say which; such an answer, or a second one for the same locomotive here, is
     * carried out as Keep Both (FR-249).
     *
     * MUTATION: in `MarklinLocomotiveCsv.apply`, let a second row's Merge rename the same locomotive, or carry out a
     * Replace as Keep Both, and this fails.
     */
    @Test
    public void testMergeAndReplaceSayWhyNotAndOnlyOneRowTakesALocomotive() throws Exception
    {
        make("FR249 s1", decoderType.MFX, 15021);
        make("FR249 s2", decoderType.MFX, 15021);
        make("FR249 listed", decoderType.MFX, 15022);
        MarklinLocomotive rolling = make("FR249 rolling", decoderType.MFX, 15023);
        MarklinLocomotive held = make("FR249 held once", decoderType.MFX, 15024);

        made.addAll(Arrays.asList("FR249 s new", "FR249 l new", "FR249 r new", "FR249 t1", "FR249 t2"));

        MarklinLocomotiveCsv csv = read(OLD + "FR249 s new,,MFX,15021,0,0:00:00,0,0,,\n"
            + "FR249 l new,,MFX,15022,0,0:00:00,0,0,,\nFR249 listed,,MFX,15022,0,0:00:00,0,0,,\n"
            + "FR249 r new,,MFX,15023,0,0:00:00,0,0,,\nFR249 t1,,MFX,15024,0,0:00:00,0,0,,\n"
            + "FR249 t2,,MFX,15024,0,0:00:00,0,0,,\n");
        MarklinLocomotiveCsv.Choice merge = MarklinLocomotiveCsv.Choice.MERGE, replace = MarklinLocomotiveCsv.Choice.REPLACE;

        try
        {
            rolling.setSpeed(30);
            rolling.waitForSpeedAtOrAbove(1);

            assertEquals(duplicates(csv), Arrays.asList("FR249 s new MFX 15021 > FR249 s1, FR249 s2: SEVERAL",
                "FR249 l new MFX 15022 > FR249 listed: LISTED", "FR249 r new MFX 15023 > FR249 rolling: RUNNING",
                "FR249 t1 MFX 15024 > FR249 held once: null", "FR249 t2 MFX 15024 > FR249 held once: null"));

            MarklinLocomotiveCsv.Result result = answered(csv, "FR249 s new", replace, "FR249 l new", merge,
                "FR249 r new", replace, "FR249 t1", merge, "FR249 t2", replace);

            assertEquals(result.renamed, Arrays.asList("FR249 t1"), "a Merge or Replace that may not was carried out");
            assertEquals(result.notRenamed.toString(), "{FR249 s new=SEVERAL, FR249 l new=LISTED, FR249 r new=RUNNING,"
                + " FR249 t2=TAKEN}", "a Merge or Replace that was not carried out does not say why");
            assertTrue(model.getLocByName("FR249 t1") == held, "the first row did not take the locomotive here");
            assertTrue(model.getLocByName("FR249 listed") != null && model.getLocByName("FR249 rolling") == rolling,
                "a locomotive here whose Merge or Replace may not was renamed");

            for (String added : new String[] {"FR249 s new", "FR249 l new", "FR249 r new", "FR249 t2"})
            {
                assertNotNull(model.getLocByName(added), added + " was not added as Keep Both");
            }
        }
        finally
        {
            rolling.setSpeed(0);
            rolling.waitForSpeedBelow(1);
        }
    }
}
