package core;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import org.traincontrol.marklin.file.CS2File;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import static org.traincontrol.base.Accessory.accessoryDecoderType.DCC;
import static org.traincontrol.base.Accessory.accessoryDecoderType.MM2;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import support.Reflect;
import support.Trees;

/**
 * Compares CS2 and CS3 route parsing
 */
public class testParseCS2Layout
{   
    // Test files stored locally
    private final String cs2_layout = getClass().getResource("/layout").toURI().toString();
    private final String cs2_mags = getClass().getResource("/layout/config/magnetartikel.cs2").toURI().toString();

    public MarklinControlStation model;
    public List<LayoutDiagram> layouts;
    public List<LayoutDiagram> layouts_nomags;

    public List<MarklinAccessory> accs;
    public List<MarklinAccessory> manualAccs;

    public CS2File parser;
            
    public testParseCS2Layout() throws Exception
    {
        model = support.TestStation.simulated(); 

        parser = new CS2File(cs2_layout, model);
                 
        parser.setLayoutDataLoc(cs2_layout);

        // Parse accessories with built-in logic
        accs = parser.getMagList(true);
        
        // Prase accessories manually
        manualAccs = parser.parseMags(
            CS2File.parseFile(CS2File.fetchURL(cs2_mags))
        );
        
        // Parse routes with and without the accessory database file
        layouts = parser.parseLayout(accs);
        
        layouts_nomags = parser.parseLayout(new LinkedList<>());
    }
    
    /**
     * A block name the station capitalized is still a block: `CS2File.parseFile` must match block names without regard
     * to case like `readLayoutIndexIds`, or the parser returns zero pages and zero failures.
     *
     * MUTATION: narrow the block-name arm in `parseFile` back to `^[a-z]+$` and the parser's count
     * falls to zero while the index reader still says two.
     */
    @Test
    public void testACapitalisedBlockNameIsStillABlock() throws Exception
    {
        java.io.File folder = java.nio.file.Files.createTempDirectory("tc-capital").toFile();

        try
        {
            java.io.File config = new java.io.File(folder, "config");

            assertTrue(config.mkdirs(), "precondition: the config folder has to be made");

            // SEITE, capitalized, which is what this test is about - and `Version` with its capital V,
            // which is how the shipped export really spells it.
            String index = "[gleisbild]\n"
                + "Version\n .major=1\n"
                + "Seite\n .id=7\n .name=Page One\n"
                + "Seite\n .id=9\n .name=Page Two\n";

            java.nio.file.Files.write(new java.io.File(config, "gleisbild.cs2").toPath(),
                index.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            // THE INDEX READER, which is case-insensitive.
            java.util.Map<String, Integer> ids =
                org.traincontrol.base.LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath());

            assertEquals(ids.size(), 2,
                "the index reader no longer finds a capitalised page block, so this test cannot tell "
                + "the two readers apart: " + ids);

            // AND THE PAGE PARSER, asked about the same bytes.
            java.util.List<java.util.Map<String, String>> blocks =
                org.traincontrol.marklin.file.CS2File.parseFile(
                    new java.io.BufferedReader(new java.io.FileReader(
                        new java.io.File(config, "gleisbild.cs2"))));

            int pages = 0;

            for (java.util.Map<String, String> block : blocks)
            {
                if ("seite".equals(block.get("_type"))) pages++;
            }

            assertEquals(pages, ids.size(),
                "the page parser found " + pages + " page blocks where the index reader found "
                + ids.size() + ".  The station writes `Seite` with a capital S, and a parser that "
                + "matches only lower case returns zero pages AND zero failures - so nothing throws, "
                + "the revert-to-the-station guard stays silent, and the operator gets an empty "
                + "diagram with no message and the layout override kept (T10-C6)");

            // AND THE TYPE IS STORED LOWER-CASED, which is what lets twelve call sites go on asking
            // `"seite".equals(...)` without knowing the station shouted.
            for (java.util.Map<String, String> block : blocks)
            {
                String type = block.get("_type");

                assertTrue(type == null || type.equals(type.toLowerCase()),
                    "a block type reached a reader with its original capitals (" + type + "), so "
                    + "every `\"seite\".equals(_type)` in the codebase answers false for it");
            }
        }
        finally
        {
            Trees.delete(folder);
        }
    }

    /**
     * A page edit keeps the parts of the index TrainControl does not model (the shipped export carries
     * `zuletztBenutzt`), and `readLayoutIndexIds` must not read that block's `.name=` line as a page at position 0.
     *
     * MUTATION: remove the `readLayoutIndexExtras` loop from `writeLayoutIndex` and the first
     * assertion fails; remove the `inPage` guard from the id reader and the third does.
     */
    @Test
    public void testAPageEditKeepsWhatTheStationWroteInTheIndex() throws Exception
    {
        java.io.File folder = java.nio.file.Files.createTempDirectory("tc-index").toFile();

        try
        {
            java.io.File config = new java.io.File(folder, "config");

            assertTrue(config.mkdirs(), "precondition: the config folder has to be made");

        // The shipped export's shape.  `.id=` does NOT start at 1, and the block names a page NOT in the list below, or
        // the buggy reader's position 0 would be overwritten by the real page and the assertion would prove nothing.
            String original = "[gleisbild]\n"
                // CAPITAL V, as the shipped `sample_layout/config/gleisbild.cs2` spells it.  Spelled the way the WRITER
                // spells it, the block is matched, skipped and regenerated, so a case-sensitive match looks correct.
                + "Version\n .major=1\n"
                + "zuletztBenutzt\n .name=Retired Page\n"
                + "groesse\n"
                + "seite\n .id=7\n .name=Page One\n"
                + "seite\n .id=9\n .name=Page Two\n";

            java.io.File index = new java.io.File(config, "gleisbild.cs2");

            java.nio.file.Files.write(index.toPath(),
                original.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            // THE CONTROL, asked before anything is written: the ids are read as the file states
            // them, and the station's block is not among the pages.
            java.util.Map<String, Integer> read =
                org.traincontrol.base.LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath());

            assertEquals(read.get("Page One"), Integer.valueOf(7),
                "precondition: the first page's stated id must be read, or nothing below is about "
                + "ids at all");

            assertEquals(read.get("Page Two"), Integer.valueOf(9),
                "precondition: the second page's stated id must be read too");

            assertNull(read.get("Retired Page"),
                "the last-used-page block carries a `.name=` of its own, and the reader called every "
                + "`.name=` in the file a page - so the station's memory of a page that no longer "
                + "exists entered the id map at position 0.  A real page later given that name then "
                + "resolves to id 0, and every setting keyed by its id attaches to the wrong track "
                + "(AC2-C1).  Map was: " + read);

            // A page edit: the same two pages, written back.
            org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder.getAbsolutePath(),
                java.util.Arrays.asList("Page One", "Page Two"));

            String after = new String(java.nio.file.Files.readAllBytes(index.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);

            assertTrue(after.contains("zuletztBenutzt"),
                "writing the index deleted the station's own block.  The page exporter keeps what it "
                + "does not model and the index did not, so a layout downloaded from a Central "
                + "Station comes back changed after the first rename (AC2-C1).  File was:\n" + after);

            assertTrue(after.contains(".name=Retired Page"),
                "the block survived but its contents did not: " + after);

            // AND EXACTLY ONCE, which is the failure the other direction: a block both carried over
            // and regenerated leaves the file with two of it.
            assertEquals(after.split("zuletztBenutzt", -1).length - 1, 1,
                "the block appears more than once - carried over AND regenerated:\n" + after);

            // AND THE MODELED HEADER TOO: the assertion above is on a block that is genuinely unmodeled, so it can only
            // catch a duplicate of something the writer never emits.  The case that matters is `version`, regenerated
            // by the writer AND carried over by the reader, which matched case-sensitively while the file says
            // `Version`.
            int versions = 0;

            for (String line : after.split("\n"))
            {
                if (line.trim().equalsIgnoreCase("version")) versions++;
            }

            assertEquals(versions, 1,
                "the index now carries " + versions + " version blocks.  A fix for a finding about "
                + "deleting part of a user's file must not write a duplicate into it instead "
                + "(VLD-B2).  File was:\n" + after);

            // The ids still stand, so the preservation did not cost what the writer is actually for.
            java.util.Map<String, Integer> back =
                org.traincontrol.base.LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath());

            assertEquals(back.get("Page One"), Integer.valueOf(7), "the first page's id changed");
            assertEquals(back.get("Page Two"), Integer.valueOf(9), "the second page's id changed");
        }
        finally
        {
            Trees.delete(folder);
        }
    }
    /**
     * The page id from gleisbild.cs2 reaches the parsed layout.  Autonomy stores its setup against it (a name is what
     * a user renames); nothing else reads it, so nothing else would notice if parsing stopped carrying it.
     */
    @Test
    public void testPageIdIsParsed()
    {
        assertEquals(layouts.size(), 1);
        assertEquals(layouts.get(0).getPageId(), "1",
            "the id in gleisbild.cs2 should reach the layout");
    }

    /**
     * Reading the index must not change which pages come back, or in what order: one entry per page, in file order,
     * duplicates and all.
     */
    @Test
    public void testEveryPageInTheIndexComesBackInFileOrder() throws Exception
    {
        List<String> fromIndex = new ArrayList<>();

        for (Map<String, String> entry : CS2File.parseFile(CS2File.fetchURL(
            CS2File.getLayoutMasterURL(cs2_layout))))
        {
            if ("seite".equals(entry.get("_type")) && entry.get("name") != null)
            {
                fromIndex.add(entry.get("name"));
            }
        }

        assertEquals(layouts.size(), fromIndex.size(),
            "one layout per page in the index, including any sharing a name");

        for (int i = 0; i < fromIndex.size(); i++)
        {
            assertEquals(layouts.get(i).getName(), fromIndex.get(i),
                "page " + i + " should keep its position in the file");
        }
    }

    /**
     * The page list a user sees is sorted, and stays sorted.  Driven against three names added to the model's layout
     * database in scrambled order (a HashMap), not against `getLayoutList()` alone, which is trivially sorted at 0 or 1
     * pages and comes from a machine preference.
     */
    @Test
    public void testTheLayoutListIsStillSortedLexicographically() throws Exception
    {
        java.lang.reflect.Field field = Reflect.field(MarklinControlStation.class, "layoutDB");

        @SuppressWarnings("unchecked")
        org.traincontrol.base.RemoteDeviceCollection<LayoutDiagram, String> layoutDB =
            (org.traincontrol.base.RemoteDeviceCollection<LayoutDiagram, String>) field.get(model);

        // Deliberately out of both insertion order and alphabetical order.
        String[] scrambled = {"TSTC13_Zulu", "TSTC13_Alpha", "TSTC13_Mike"};

        try
        {
            for (String name : scrambled)
            {
                layoutDB.add(new LayoutDiagram(name, 1, 1, "test://" + name, model), name, name);
            }

            List<String> shown = model.getLayoutList();

            assertFalse(shown.isEmpty(),
                "the layout list must not be empty - three known pages were just added to it");

            int alpha = shown.indexOf("TSTC13_Alpha");
            int mike = shown.indexOf("TSTC13_Mike");
            int zulu = shown.indexOf("TSTC13_Zulu");

            assertTrue(alpha >= 0 && mike >= 0 && zulu >= 0,
                "all three known layout names must come back from getLayoutList(): " + shown);

            assertTrue(alpha < mike && mike < zulu,
                "three names added in scrambled order (Zulu, Alpha, Mike) must come back sorted "
                + "(Alpha, Mike, Zulu) - they did not: " + shown);

            List<String> sorted = new ArrayList<>(shown);
            java.util.Collections.sort(sorted);

            assertEquals(shown, sorted, "the layout selector should list pages in lexicographic order");
        }
        finally
        {
            for (String name : scrambled)
            {
                layoutDB.delete(name);
            }
        }
    }

    /**
     * A parsed layout still writes back out as valid CS2 text: carrying the page id (which lives in the index file)
     * must leave a page export unchanged, and a diagram edit saves through this path.
     */
    @Test
    public void testAParsedLayoutStillExportsAsCS2Text() throws Exception
    {
        String exported = layouts.get(0).exportToCS2TextFormat();

        assertNotNull(exported);
        assertTrue(exported.contains("[gleisbildseite]"),
            "an exported page should carry the CS2 header: "
                + exported.substring(0, Math.min(200, exported.length())));

        // every component that went in comes back out
        int elements = 0;
        int index = exported.indexOf("element");

        while (index >= 0)
        {
            elements++;
            index = exported.indexOf("element", index + 1);
        }

        assertEquals(elements, layouts.get(0).getAll().size(),
            "every tile should be written back");
    }

    /**
     * A `.zielartikel` that is not a plain number is absent: the link keeps its page ID whatever `.artikel` is, and
     * one with spaces round it is read as the number it holds.
     *
     * MUTATION: read `.zielartikel` with `artikelNumber` again (0 for a non-number, no trim), and this fails.
     */
    @Test
    public void testASavedLinkNumberThatIsNotANumberIsAbsent() throws Exception
    {
        String[][] cases = {
            {"2", "abc", "5"}, {"0", "abc", "5"}, {"2", "", "5"}, {"1", " 1", "5"}, {"2", " 1", null}, {"2", "1", null},
            {"2", null, "5"}
        };

        for (String[] each : cases)
        {
            LayoutDiagramComponent link = new LayoutDiagramComponent(LayoutDiagramComponent.componentType.LINK, 0, 0, 0, 0,
                Integer.parseInt(each[0]), Integer.parseInt(each[0]), MM2);

            link.setLinkPageIdFromFile("5", each[1]);

            assertEquals(link.getLinkPageId(), each[2] == null ? null : Integer.valueOf(each[2]),
                "`.artikel` " + each[0] + " with `.zielartikel` '" + each[1] + "'");
        }
    }

    /**
     * Checks the number of layout pages
     */
    @Test
    public void testNumLayouts()
    {           
        assertEquals(1, layouts.size());
        assertEquals(1, layouts_nomags.size());
    }
    
    /**
     * Verify that the DCC accessories were detected as such
     */
    @Test
    public void testDCCAcc()
    {           
        int valid = 0;
        
        for (LayoutDiagram l : layouts)
        {
            for (LayoutDiagramComponent c : l.getAll())
            {
                if (c.getAddress() == 65)
                {
                    assertEquals(c.getProtocol(), DCC);
                    valid++;
                }
                
                if (c.getAddress() == 67)
                {
                    assertEquals(c.getProtocol(), DCC);
                    valid++;
                }
                
                if (c.getAddress() == 68)
                {
                    assertEquals(c.getProtocol(), DCC);
                    valid++;
                }
                
                if (c.getAddress() == 21)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
                
                if (c.getAddress() == 54)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
            }
        }
        
        assertEquals(5, valid);
    }
    
    @Test
    public void testDCCAccNoMags()
    {           
        int valid = 0;
        
        for (LayoutDiagram l : layouts_nomags)
        {
            for (LayoutDiagramComponent c : l.getAll())
            {
                if (c.getAddress() == 65)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
                
                if (c.getAddress() == 67)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
                
                if (c.getAddress() == 68)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
                
                if (c.getAddress() == 21)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
                
                if (c.getAddress() == 54)
                {
                    assertEquals(c.getProtocol(), MM2);
                    valid++;
                }
            }
        }
        
        assertEquals(5, valid);
    }
    
    @Test
    public void testAccDB()
    {
        assertEquals(accs, manualAccs);
        assertEquals(accs.size(), 127);
    }
   
     
    @BeforeClass
    public static void setUpClass() throws Exception
    {
        
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception
    {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception
    {
    }

    /**
     * Importing a three-way never records both of its drives as thrown.
     *
     * A three-way is two solenoid drives, and they have exactly three combinations the turnout can
     * hold: straight with both released, left with the first thrown, right with the second - the cycle
     * execSwitching walks.  The importer seeded the first drive from state != 1, which makes state 2
     * both drives thrown.  That is none of the three, and the sample layout shipped with this
     * repository contains it: element 0x203 of "1 - Main.cs2" is a dreiwegweiche with zustand=2.
     */
    @Test
    public void testAThreeWayNeverImportsWithBothDrivesThrown() throws Exception
    {
        for (int state = 0; state <= 2; state++)
        {
            LayoutDiagramComponent c = new LayoutDiagramComponent(
                LayoutDiagramComponent.componentType.SWITCH_THREE, 0, 0, 0, state, 36, 36, MM2);

            assertFalse(c.getPrimaryDriveState() && c.getSecondaryDriveState(),
                "state " + state + " records both drives thrown, which is not a position a three-way has");
        }

        // state 2 is "right": the second drive over, the first released
        LayoutDiagramComponent right = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_THREE, 0, 0, 0, 2, 36, 36, MM2);

        assertFalse(right.getPrimaryDriveState(), "the first drive is released at right");
        assertTrue(right.getSecondaryDriveState(), "and the second is the one thrown");

        // the other two, unchanged
        LayoutDiagramComponent left = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_THREE, 0, 0, 0, 0, 36, 36, MM2);

        assertTrue(left.getPrimaryDriveState(), "state 0 is left");
        assertFalse(left.getSecondaryDriveState());

        LayoutDiagramComponent straight = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_THREE, 0, 0, 0, 1, 36, 36, MM2);

        assertFalse(straight.getPrimaryDriveState(), "state 1 is straight - both released");
        assertFalse(straight.getSecondaryDriveState());
    }

    /**
     * An ordinary turnout is untouched by the above: it has one drive and state 0 means thrown.
     */
    @Test
    public void testAnOrdinaryTurnoutStillSeedsFromStateOne() throws Exception
    {
        LayoutDiagramComponent thrown = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_LEFT, 0, 0, 0, 0, 10, 10, MM2);

        LayoutDiagramComponent released = new LayoutDiagramComponent(
            LayoutDiagramComponent.componentType.SWITCH_LEFT, 0, 0, 0, 1, 10, 10, MM2);

        assertTrue(thrown.getPrimaryDriveState());
        assertFalse(released.getPrimaryDriveState());
    }

    /**
     * A page name carrying a path separator must not decide where the file is written.
     *
     * downloadCS2Layout writes each page to new File(layoutsDir, layoutName + ".cs2") with layoutName
     * taken verbatim from the fetched index.  The REMOTE url is built through sanitizeURL for exactly
     * this reason; the local write is not guarded at all.  A page named "Sub/Page" - which a Central
     * Station will happily fetch, because the separator is legal in a url path - resolves locally to a
     * subdirectory that does not exist in the destination, so Files.newBufferedWriter throws and the
     * download stops half done, leaving a partial layout folder the next sync reads as authoritative.
     *
     * The fixture uses a separator rather than a Windows-illegal character on purpose: the source file
     * has to EXIST for the fetch to succeed, so "Yard / West" cannot be reproduced end to end - the
     * same constraint that makes the defect possible.  A separator reproduces the identical unguarded
     * join with filenames that are legal on both sides.
     *
     * The accessory file at the end of downloadCS2Layout is fetched from http://IP/... regardless of
     * the data path, so it cannot succeed against a local fixture.  That step runs strictly AFTER the
     * page loop, so the assertions below are unaffected; the throw is caught and identified rather
     * than swallowed, so a failure in the page loop cannot hide inside it.
     */
    @Test
    public void testAPageNameCarryingAPathSeparatorStaysInsideTheLayoutFolder() throws Exception
    {
        String source = getClass().getResource("/layout_subpage").toURI().toString();

        CS2File downloader = new CS2File(source, model);

        downloader.setLayoutDataLoc(source);

        Path destination = Files.createTempDirectory("tc-rsc2");

        try
        {
            try
            {
                downloader.downloadCS2Layout(destination.toFile());
            }
            catch (Exception e)
            {
                // Expected: the accessory file is fetched over http and there is no station here.
                // Anything thrown from the page loop instead would surface as a failed assertion
                // below, which is the point of asserting on the files rather than on this call.
                assertTrue(String.valueOf(e).contains("magnetartikel")
                        || String.valueOf(e).toLowerCase().contains("http")
                        || e instanceof java.net.MalformedURLException
                        || e instanceof java.net.UnknownHostException,
                    "the only tolerated failure is the accessory fetch: " + e);
            }

            File pages = new File(new File(destination.toFile(), "config"), "gleisbilder");

            assertTrue(new File(pages, "Main.cs2").exists(),
                "precondition: the ordinary page must download - it is listed before the awkward one, "
                    + "so if this is missing the run failed before reaching the case under test");

            // Fix-shape agnostic: sanitizing the name to a flat file and creating the subdirectory are
            // both acceptable, and both keep every written page inside the layouts folder.
            List<String> written = new ArrayList<>();

            if (pages.exists())
            {
                java.nio.file.Files.walk(pages.toPath())
                    .filter(java.nio.file.Files::isRegularFile)
                    .forEach(p -> written.add(pages.toPath().relativize(p).toString()));
            }

            assertEquals(written.size(), 2,
                "both pages must be written, and both inside the layouts folder - found: " + written);

            File strayDir = new File(destination.toFile(), "config");

            for (File stray : strayDir.listFiles())
            {
                assertTrue(stray.isDirectory() || "gleisbild.cs2".equals(stray.getName())
                        || "magnetartikel.cs2".equals(stray.getName()),
                    "nothing may be written into config/ except the index and the accessory file, "
                        + "but found " + stray.getName());
            }
        }
        finally
        {
            java.nio.file.Files.walk(destination)
                .sorted(java.util.Comparator.reverseOrder())
                .map(Path::toFile)
                .forEach(File::delete);
        }
    }

    /**
     * A component TrainControl has never heard of survives being saved: an element the parser cannot map must be
     * carried over when the page is regenerated.
     */
    @Test
    public void testAnUnrecognisedElementSurvivesASave() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=gerade\n"
            + " .artikel=-1\n"
            + "element\n"
            + " .id=0x202\n"
            + " .typ=weltraumbahnhof\n"
            + " .artikel=7\n"
            + " .drehung=2\n";

        String written = roundTrip(original);

        assertTrue(written.contains("weltraumbahnhof"),
            "an element this program cannot model is still the user's, and must come back:\n" + written);

        assertTrue(written.contains("0x202"), "and at the square it was on:\n" + written);
        assertTrue(written.contains(".artikel=7"), "with what it said about itself:\n" + written);
        assertTrue(written.contains(".drehung=2"), "all of it:\n" + written);

        // and the ordinary component is still there too, which is what says the export still works
        assertTrue(written.contains("gerade"), "the modelled component is still written:\n" + written);
    }

    /**
     * The `page=` line at the top of a page file survives a save: it is none of the three line shapes
     * `parseFileContents` knows, and must still reach `addUnmodelledBlock` or `addUnmodelledElement`.  The rule: *"what
     * TrainControl does not understand it is not entitled to throw away"*.
     *
     * MUTATION: delete the fourth arm of `parseFileContents`, or the `bareKeys` loop in
     * `exportToCS2TextFormat`, and the first assertion fails.
     */
    @Test
    public void testTheHeaderKeyOfAPageSurvivesASave() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "page=1\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=gerade\n"
            + " .artikel=-1\n";

        String written = roundTrip(original);

        assertTrue(written.contains("page=1"),
            "the line every genuine Central Station page export opens with was deleted by saving the "
            + "page (X8-A1).  File was:\n" + written);

        // AND EXACTLY ONCE - the other direction, a line both carried over and regenerated.
        assertEquals(written.split("page=1", -1).length - 1, 1,
            "the header key appears more than once:\n" + written);

        // AND WHERE THE FILE HAS IT: before the first block, which is where a station writes it.
        int header = written.indexOf("[gleisbildseite]");
        int key = written.indexOf("page=1");
        int firstBlock = written.indexOf("version");

        assertTrue(header >= 0 && key > header && firstBlock > key,
            "the key came back but not between the header and the first block, so the file is no "
            + "longer in the shape the station wrote it in:\n" + written);

        // And the ordinary content still works, which is what says the export is not simply broken.
        assertTrue(written.contains("gerade"), "the modelled component is still written:\n" + written);
    }

    /**
     * A page file that is nothing but a header and its key does not lose the key: the keys are held until a block
     * opens, so a file with no block must flush them at the end.
     *
     * MUTATION: delete the flush in `parseFileContents`'s final pass and this fails while the test
     * above still passes.
     */
    @Test
    public void testAPageWithNoBlocksStillKeepsItsHeaderKey() throws Exception
    {
        String written = roundTrip("[gleisbildseite]\npage=4\n");

        assertTrue(written.contains("page=4"),
            "a page whose header key is followed by no block lost it, because the collector is only "
            + "emptied when a block opens (X8-A1).  File was:\n" + written);
    }

    /**
     * What the station wrote INSIDE a page's own block (`.xoffset`, `.yoffset`) survives a page edit.
     *
     * MUTATION: remove either `appendPageExtras` call from `writeLayoutIndex` and this fails.
     */
    @Test
    public void testAPageEditKeepsWhatTheStationWroteInsideThePage() throws Exception
    {
        java.io.File folder = java.nio.file.Files.createTempDirectory("tc-index").toFile();

        try
        {
            java.io.File config = new java.io.File(folder, "config");

            assertTrue(config.mkdirs(), "precondition: the config folder has to be made");

            // Only the SECOND page carries the offsets, so a writer that emitted them for every page
            // would fail this as surely as one that emitted them for none.
            String original = "[gleisbild]\n"
                + "version\n .major=1\n"
                + "groesse\n"
                + "seite\n .id=7\n .name=Page One\n"
                + "seite\n .id=9\n .name=Page Two\n .xoffset=3\n .yoffset=11\n";

            java.io.File index = new java.io.File(config, "gleisbild.cs2");

            java.nio.file.Files.write(index.toPath(),
                original.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder.getAbsolutePath(),
                java.util.Arrays.asList("Page One", "Page Two"));

            String after = new String(java.nio.file.Files.readAllBytes(index.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);

            assertTrue(after.contains(".xoffset=3") && after.contains(".yoffset=11"),
                "writing the index deleted what the station wrote inside the page.  `seite` was "
                + "declared modelled, which is true of the two keys the writer emits and not of the "
                + "block (X8-B2).  File was:\n" + after);

            // ON THE RIGHT PAGE, which is the whole reason they are kept by id.
            int pageTwo = after.indexOf(".name=Page Two");
            int offset = after.indexOf(".xoffset=3");

            assertTrue(pageTwo >= 0 && offset > pageTwo,
                "the offsets came back attached to the wrong page:\n" + after);

            // AND NOT ON THE OTHER ONE.
            assertEquals(after.split("\\.xoffset", -1).length - 1, 1,
                "the offset was written for more than one page:\n" + after);

            // The ids still stand.
            java.util.Map<String, Integer> back =
                org.traincontrol.base.LayoutDiagram.readLayoutIndexIds(folder.getAbsolutePath());

            assertEquals(back.get("Page One"), Integer.valueOf(7), "the first page's id changed");
            assertEquals(back.get("Page Two"), Integer.valueOf(9), "the second page's id changed");
        }
        finally
        {
            Trees.delete(folder);
        }
    }

    /**
     * Each page keeps the unmodeled keys the file states for it, even when two pages claim one id.
     * `readLayoutIndexPageExtras` is keyed by page NAME, since `writeLayoutIndex` reissues the LATER page's id.  Both
     * shapes: Alpha/Beta is the synthetic pair, Gamma/Delta the shape in the repository's `Oles kreds` export (the
     * first page states no id at all).
     *
     * MUTATION: key the map by `pageIdOrPosition(idText, position)` again and the first case puts Beta's
     * offsets on Alpha; add the withdrawal back and the second case loses Gamma's entirely.
     */
    @Test
    public void testEachPageKeepsItsOwnUnmodelledKeys() throws Exception
    {
        // The synthetic pair: both pages state id 1, and only the LATER one carries offsets.
        assertKeysStayWithTheirPage(
            "seite\n .id=1\n .name=Alpha\n"
            + "seite\n .id=1\n .name=Beta\n .xoffset=42\n .yoffset=43\n",
            java.util.Arrays.asList("Alpha", "Beta"), "Beta", "Alpha", ".xoffset=42");

        // The shape `Oles kreds` actually has: the FIRST page carries the offsets and states no id, and
        // the page after it states the id that page's position resolves to.
        assertKeysStayWithTheirPage(
            "seite\n .name=Gamma\n .xoffset=1\n .yoffset=3\n"
            + "seite\n .id=1\n .name=Delta\n",
            java.util.Arrays.asList("Gamma", "Delta"), "Gamma", "Delta", ".xoffset=1");
    }

    /** A change to the layout index of a folder, given the folder's path. */
    private interface IndexRewrite
    {
        void on(String folder) throws Exception;
    }

    /** Puts the text in a new folder's index, runs the rewrite on the folder, and returns the index file then. */
    private static String theIndexAfter(String index, IndexRewrite rewrite) throws Exception
    {
        java.io.File folder = java.nio.file.Files.createTempDirectory("tc-index").toFile();

        try
        {
            java.io.File config = new java.io.File(folder, "config");

            assertTrue(config.mkdirs(), "precondition: the config folder has to be made");

            java.nio.file.Files.write(new java.io.File(config, "gleisbild.cs2").toPath(),
                index.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            rewrite.on(folder.getAbsolutePath());

            return new String(
                java.nio.file.Files.readAllBytes(new java.io.File(config, "gleisbild.cs2").toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
        }
        finally
        {
            Trees.delete(folder);
        }
    }

    /**
     * Writes an index holding the given `seite` blocks, then asserts the named key came back under
     * `keeper` and not under `other`.
     *
     * @param pages the seite blocks, verbatim
     * @param order the page list handed to the writer, which is name-sorted in production
     * @param keeper the page the file states the key for
     * @param other the page that must not inherit it
     * @param key the line to look for
     */
    private static void assertKeysStayWithTheirPage(String pages, java.util.List<String> order,
        String keeper, String other, String key) throws Exception
    {
        String after = theIndexAfter(
            "[gleisbild]\nversion\n .major=1\ngroesse\n" + pages,
            folder -> org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder, order));

        int at = after.indexOf(key);

        assertTrue(at >= 0,
            key + " is gone from the file entirely.  The page it belongs to states it, and these "
            + "are the lines this writer does not model - a scroll position the station set, or the "
            + "next key a firmware adds (N8-B1).  File was:\n" + after);

        int keeperAt = after.indexOf(".name=" + keeper);
        int otherAt = after.indexOf(".name=" + other);

        assertTrue(keeperAt >= 0 && otherAt >= 0,
            "precondition: both pages have to be written:\n" + after);

        // The key belongs to whichever block it falls inside, which is the block whose name is the
        // closest one above it.
        assertTrue(at > keeperAt && (otherAt < keeperAt || at < otherAt),
            key + " came back under " + other + " rather than under " + keeper + ", which is the "
            + "page the file states it for.  File was:\n" + after);
    }

    /**
     * The control: ONE page claiming an id still keeps its keys.  Withdrawing on a collision must not withdraw on every
     * page, as a guard written as "an id that has been seen" would.
     */
    @Test
    public void testOnePageClaimingAnIdStillKeepsItsKeys() throws Exception
    {
        String after = theIndexAfter(
            "[gleisbild]\nversion\n .major=1\ngroesse\n"
                + "seite\n .id=1\n .name=Alpha\n"
                + "seite\n .id=2\n .name=Beta\n .xoffset=42\n",
            folder -> org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder,
                java.util.Arrays.asList("Alpha", "Beta")));

        int beta = after.indexOf(".name=Beta");
        int offset = after.indexOf(".xoffset=42");

        assertTrue(beta >= 0 && offset > beta,
            "control: two pages with DIFFERENT ids lost the one page's keys, so the collision guard "
            + "is refusing everything:\n" + after);
    }

    /**
     * A page with NO id keeps what the station wrote inside its block: an absent id is ZERO (Adam), as
     * `pageIdOrPosition` and `readLayoutIndexIds` say.
     *
     * MUTATION: make `readLayoutIndexPageExtras` skip a page whose `.id` is absent and this fails
     * while the two tests above pass.
     */
    @Test
    public void testAPageWithNoIdKeepsWhatTheStationWroteInsideIt() throws Exception
    {
        // The shape of the shipped export: the last-used-page block, then a first page with no id.
        String after = theIndexAfter(
            "[gleisbild]\nversion\n .major=1\ngroesse\n"
                + "zuletztBenutzt\n .name=Page One\n"
                + "seite\n .name=Page One\n .xoffset=1\n .yoffset=3\n"
                + "seite\n .id=2\n .name=Page Two\n",
            folder -> org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder,
                java.util.Arrays.asList("Page One", "Page Two")));

        assertTrue(after.contains(".xoffset=1") && after.contains(".yoffset=3"),
            "the page with no stated id lost what the station wrote inside it.  An absent id is "
            + "the page's position, which is what every other reader of this file does with it "
            + "(X8-B2).  File was:\n" + after);

        // AND ON THE RIGHT PAGE.
        int pageOne = after.indexOf(".name=Page One");
        int pageTwo = after.indexOf(".name=Page Two");
        int offset = after.indexOf(".xoffset=1");

        assertTrue(pageOne >= 0 && offset > pageOne && (pageTwo < 0 || offset < pageTwo),
            "the offsets came back attached to the wrong page:\n" + after);
    }

    /**
     * A renamed page keeps what the station wrote inside its block: the writer holds a name the index has never seen.
     *
     * MUTATION: key `readLayoutIndexPageExtras` by name and this fails while the test above passes.
     */
    @Test
    public void testARenamedPageKeepsWhatTheStationWroteInsideIt() throws Exception
    {
        String after = theIndexAfter(
            "[gleisbild]\nversion\n .major=1\ngroesse\n"
                + "seite\n .id=7\n .name=Page One\n .xoffset=5\n",
            folder ->
            {
                java.util.Map<String, String> renamed = new java.util.HashMap<>();
                renamed.put("Page One", "Page Renamed");
                org.traincontrol.base.LayoutDiagram.writeLayoutIndex(folder,
                    java.util.Arrays.asList("Page Renamed"), renamed, 0, null);
            });

        assertTrue(after.contains(".name=Page Renamed"),
            "precondition: the rename has to have happened:\n" + after);

        assertTrue(after.contains(".xoffset=5"),
            "renaming a page deleted what the station wrote inside its block.  The extras are "
            + "carried by id precisely because a rename is when the name is not usable (X8-B2).  "
            + "File was:\n" + after);
    }

    /**
     * A key on a component the model DOES understand, but has no field for, survives too (the same loss one level
     * down).
     */
    @Test
    public void testAnUnknownKeyOnAKnownComponentSurvivesASave() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=gerade\n"
            + " .artikel=-1\n"
            + " .sonderfarbe=blau\n";

        String written = roundTrip(original);

        assertTrue(written.contains("sonderfarbe"),
            "a key this program does not read is still a key it may not delete:\n" + written);

        assertTrue(written.contains("blau"), "with its value:\n" + written);
    }

    /**
     * Writes a page, parses it the way the application does, exports it again, and hands back what was
     * written.  Nothing is asserted here - each test says what it expects to survive.
     */
    private String roundTrip(String contents) throws Exception
    {
        return parsePage(contents).exportToCS2TextFormat();
    }

    /**
     * Parses one fixture page exactly as the program parses a real layout, separate from roundTrip because a corrupt
     * save is only visible on the way back IN.
     */
    private LayoutDiagram parsePage(String contents) throws Exception
    {
        File folder = Files.createTempDirectory("tc-layout").toFile();

        File config = new File(folder, "config");
        File pages = new File(config, "gleisbilder");

        assertTrue(pages.mkdirs(), "could not create " + pages);

        Files.write(new File(pages, "Test.cs2").toPath(), contents.getBytes(StandardCharsets.UTF_8));

        // The index lives beside the gleisbilder folder, not inside it - config/gleisbild.cs2 is what
        // getLayoutMasterURL asks for, and the pages are config/gleisbilder/<name>.cs2.
        Files.write(new File(config, "gleisbild.cs2").toPath(),
            ("[gleisbild]\nversion\n .major=1\ngroesse\nseite\n .id=1\n .name=Test\n")
                .getBytes(StandardCharsets.UTF_8));

        String url = "file:///" + folder.getAbsolutePath().replace('\\', '/') + "/";

        org.traincontrol.marklin.file.CS2File parser =
            new org.traincontrol.marklin.file.CS2File(url, null);

        parser.setLayoutDataLoc(url);

        List<LayoutDiagram> parsed =
            parser.parseLayout(new java.util.LinkedList<org.traincontrol.marklin.MarklinAccessory>());

        assertFalse(parsed.isEmpty(), "the fixture page did not parse");

        return parsed.get(0);
    }

    /**
     * The one component of a single-element fixture, found without assuming how an id maps to a square.
     */
    private LayoutDiagramComponent onlyComponent(LayoutDiagram page)
    {
        List<LayoutDiagramComponent> all = new ArrayList<>();

        for (LayoutDiagramComponent component : page.getAll())
        {
            if (component != null) all.add(component);
        }

        assertEquals(all.size(), 1, "the fixture should hold exactly one element");

        return all.get(0);
    }

    /**
     * A signal keeps the exact type and rotation the file gave it: fifteen signal words all become SIGNAL, and a
     * semaphore's "_f_" quarter-turn correction must not be baked into the file on every save.
     */
    @Test
    public void testASignalKeepsItsExactTypeAndRotation() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=signal_f_hp01\n"
            + " .drehung=1\n"
            + " .artikel=12\n";

        String written = roundTrip(original);

        assertTrue(written.contains("signal_f_hp01"),
            "the file said which kind of signal, and only the file knows:\n" + written);

        assertTrue(written.contains(".drehung=1"),
            "the rotation must come back as it went in, or it creeps a quarter every save:\n" + written);
    }

    /**
     * An element carrying a CS2 array comes back as an array, not as one line with braces in it.
     */
    @Test
    public void testAnArrayInAnUnmodelledElementKeepsItsShape() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x202\n"
            + " .typ=weltraumbahnhof\n"
            + " .artikel=7\n"
            + " .plan\n"
            + " ..gleis=3\n"
            + " ..bahnsteig=b\n";

        String written = roundTrip(original);

        assertTrue(written.contains(" ..gleis=3"),
            "an array entry has to come back as an array entry:\n" + written);

        assertTrue(written.contains(" ..bahnsteig=b"), "both of them:\n" + written);

        assertFalse(written.contains("{gleis"),
            "and not as the brace form the parser folds them into:\n" + written);
    }

    /**
     * A semaphore the file gave no rotation at all still means the same thing after a save (the export wrote
     * orientation 3 under the "_f_" word that applies the correction a second time).  Asserted on the re-parsed
     * orientation, since the number is only correct relative to the word beside it.
     */
    @Test
    public void testASemaphoreWithNoRotationDoesNotDriftOnSave() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=signal_f_hp01\n"
            + " .artikel=12\n";

        int meant = onlyComponent(parsePage(original)).getOrientation();

        String written = parsePage(original).exportToCS2TextFormat();

        assertEquals(onlyComponent(parsePage(written)).getOrientation(), meant,
            "saving turned the signal a quarter:\n" + written);
    }

    /**
     * A semaphore the user turns in the editor comes back turned the way they left it: the correction must not be
     * applied a second time on the next load.
     */
    @Test
    public void testATurnedSemaphoreComesBackTurnedTheSameWay() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=signal_f_hp01\n"
            + " .drehung=1\n"
            + " .artikel=12\n";

        LayoutDiagram page = parsePage(original);

        onlyComponent(page).setOrientation(2);

        String written = page.exportToCS2TextFormat();

        assertEquals(onlyComponent(parsePage(written)).getOrientation(), 2,
            "the signal was left at 2 and did not come back at 2:\n" + written);
    }

    /**
     * A copied component writes the same file text as the one it was copied from: the copy constructor must carry the
     * type word, rotation and unmodeled keys, since the editor's undo snapshots through it (deepCopyLayout).
     */
    @Test
    public void testACopiedComponentStillKnowsWhatTheFileSaid() throws Exception
    {
        String original =
            "[gleisbildseite]\n"
            + "version\n"
            + " .major=1\n"
            + "element\n"
            + " .id=0x101\n"
            + " .typ=signal_f_hp01\n"
            + " .drehung=1\n"
            + " .artikel=12\n"
            + " .weltraumbahnhof=42\n";

        LayoutDiagramComponent parsed = onlyComponent(parsePage(original));

        LayoutDiagramComponent copy = new LayoutDiagramComponent(parsed);

        assertEquals(copy.exportToCS2TextFormat(), parsed.exportToCS2TextFormat(),
            "a copy of a component does not write what the original wrote, so copying it loses "
                + "whatever the file said that this program cannot model");
    }

    /**
     * Renaming a page to the same letters in different case keeps the page: on Windows and macOS "Main" and "MAIN" are
     * one file, so the delete of the old file must not remove the only copy.  Counting files is meaningful on both
     * kinds of filesystem; exactly one page survives, with content.
     */
    @Test
    public void testACaseOnlyRenameDoesNotDeleteThePage() throws Exception
    {
        File folder = Files.createTempDirectory("tc-rename").toFile();

        File config = new File(folder, "config");
        File pages = new File(config, "gleisbilder");

        assertTrue(pages.mkdirs(), "could not create " + pages);

        Files.write(new File(pages, "Main.cs2").toPath(),
            ("[gleisbildseite]\nversion\n .major=1\nelement\n .id=0x101\n .typ=weiche\n .artikel=8\n")
                .getBytes(StandardCharsets.UTF_8));

        Files.write(new File(config, "gleisbild.cs2").toPath(),
            ("[gleisbild]\nversion\n .major=1\ngroesse\nseite\n .id=1\n .name=Main\n")
                .getBytes(StandardCharsets.UTF_8));

        String url = "file:///" + folder.getAbsolutePath().replace('\\', '/') + "/";

        CS2File parser = new CS2File(url, null);
        parser.setLayoutDataLoc(url);

        List<LayoutDiagram> parsed = parser.parseLayout(new LinkedList<MarklinAccessory>());

        assertFalse(parsed.isEmpty(), "the fixture page did not parse");

        parsed.get(0).saveChanges("MAIN", false);

        // PAGES, not files.  A page is found by the name the index gives it, so anything in this
        // folder that is not a .cs2 - the backup saveChanges keeps of a file it is about to rewrite -
        // is not a page and cannot become one.
        File[] left = pages.listFiles((dir, name) -> name.endsWith(".cs2"));

        assertEquals(left.length, 1,
            "a case-only rename should leave exactly one page: " + java.util.Arrays.toString(left));

        String kept = new String(Files.readAllBytes(left[0].toPath()), StandardCharsets.UTF_8);

        assertTrue(kept.contains("weiche"),
            "the surviving file is not the page that was renamed:\n" + kept);
    }

    /**
     * A null layout path names no layout, so writing its index writes nothing: Java 8 would make `null\config` in the
     * working folder, and Java 9 and later throw.
     *
     * MUTATION: leave out `writeLayoutIndex`' null check, and this fails.
     */
    @Test
    public void testANullLayoutPathWritesNoIndex() throws Exception
    {
        File stray = new File("null");

        assertFalse(stray.exists(), "precondition: no folder called null in the working folder");

        try
        {
            LayoutDiagram.writeLayoutIndex(null, new ArrayList<String>(java.util.Arrays.asList("A")), null, 0, null);

            assertFalse(stray.exists(), "a null layout path wrote an index under a folder called null");
        }
        finally
        {
            new File(stray, "config/gleisbild.cs2").delete();
            new File(stray, "config").delete();
            stray.delete();
        }
    }

    /**
     * A null layout path has no extra index blocks: on Java 9 and later `Paths.get` refuses the null.
     *
     * MUTATION: leave out `readLayoutIndexExtras`' null check, and this throws on Java 9 and later.
     */
    @Test
    public void testANullLayoutPathHasNoIndexExtras()
    {
        assertTrue(LayoutDiagram.readLayoutIndexExtras(null).isEmpty(), "a null layout path found index extras");
    }

    /**
     * The custom kinds find their icon files under a Turkish locale, where "I" lowercases to a dotless "i".
     *
     * MUTATION: lowercase with the default locale in `LayoutDiagramComponent.getTypeName`, and this fails.
     */
    @Test
    public void testTheCustomIconNamesAreTheSameUnderATurkishLocale() throws Exception
    {
        java.util.Locale before = java.util.Locale.getDefault();

        try
        {
            java.util.Locale.setDefault(new java.util.Locale("tr", "TR"));

            for (LayoutDiagramComponent.componentType type : LayoutDiagramComponent.componentType.values())
            {
                String name = new LayoutDiagramComponent(type, 0, 0, 0, 0, 0, 0, MM2).getTypeName();
                assertFalse(name.contains("ı"), type + " got " + name);
            }

            assertEquals(new LayoutDiagramComponent(LayoutDiagramComponent.componentType.CUSTOM_PERM_RIGHT, 0, 0, 0, 0, 0, 0, MM2)
                .getTypeName(), "custom_perm_right");
        }
        finally
        {
            java.util.Locale.setDefault(before);
        }
    }

    /**
     * Every component type keeps its icon file, its display name and its file word, and every word a CS2 or CS3 file
     * uses reads back as the same type: the turnouts as their permanent kind when they have no address.
     *
     * MUTATION: give CURVE the icon "bogen", drop "lampe_gn" from the lamp's words, or skip the permanent fallback for
     * SWITCH_Y, and this fails.
     */
    @Test
    public void testEveryComponentTypeKeepsItsNamesAndFileWords() throws Exception
    {
        // type, icon file ("-" for none), display key, file word
        String names = "STRAIGHT straight layout.straightTrack gerade, CURVE curve layout.curvedTrack bogen, "
            + "DOUBLE_CURVE curve_parallel layout.parallelTrack doppelbogen, SIGNAL signal layout.signal signal, "
            + "END end layout.bumper prellbock, SWITCH_Y switch_y layout.ySwitch yweiche, "
            + "SWITCH_LEFT switch_left layout.leftSwitch linksweiche, SWITCH_RIGHT switch_right layout.rightSwitch rechtsweiche, "
            + "SWITCH_THREE threeway layout.threeWaySwitch dreiwegweiche, "
            + "SWITCH_CROSSING crossswitch layout.doubleSlipSwitch dkweiche, OVERPASS overpass layout.overpass unterfuehrung, "
            + "CROSSING cross layout.crossing kreuzung, FEEDBACK s88 layout.s88Feedback s88kontakt, "
            + "FEEDBACK_CURVE s88_curve layout.s88FeedbackCurved s88bogen, "
            + "FEEDBACK_DOUBLE_CURVE s88_double_curve layout.s88FeedbackParallel s88doppelbogen, "
            + "UNCOUPLER decouple layout.uncoupler entkuppler, TUNNEL tunnel layout.tunnel tunnel, "
            + "TURNTABLE turntable layout.turntable drehscheibe, LAMP lamp layout.lampAccessory lampe, "
            + "ROUTE route layout.routeShortcut fahrstrasse, LINK link layout.pageLink pfeil, "
            + "CUSTOM_PERM_LEFT custom_perm_left layout.leftSwitchStatic custom_perm_left, "
            + "CUSTOM_PERM_RIGHT custom_perm_right layout.rightSwitchStatic custom_perm_right, "
            + "CUSTOM_PERM_Y custom_perm_y layout.ySwitchStatic custom_perm_y, "
            + "CUSTOM_PERM_THREEWAY custom_perm_threeway layout.threeWaySwitchStatic custom_perm_threeway, "
            + "CUSTOM_PERM_SCISSORS custom_perm_scissors layout.scissorSwitchStatic custom_perm_scissors, "
            + "CUSTOM_SCISSORS custom_scissors layout.scissorSwitch hosentraeger, TEXT - layout.textLabel text";

        assertEquals(names.split(", ").length, LayoutDiagramComponent.componentType.values().length, "a type is missing here");

        for (String row : names.split(", "))
        {
            String[] f = row.split(" ");
            LayoutDiagramComponent.componentType type = LayoutDiagramComponent.componentType.valueOf(f[0]);
            LayoutDiagramComponent tile = new LayoutDiagramComponent(type, 0, 0, 0, 0, 0, 0, MM2);

            assertEquals(tile.getTypeName(), f[1].equals("-") ? "" : f[1], f[0] + "'s icon file");
            assertEquals(tile.getUserFriendlyTypeName(), org.traincontrol.util.I18n.t(f[2]), f[0] + "'s display name");
            assertEquals(LayoutDiagramComponent.getTypeString(type), f[3], f[0] + "'s file word");
        }

        // words / type with an address / type without one
        String words = "entkuppler entkuppler_1/UNCOUPLER/UNCOUPLER; prellbock/END/END; s88kontakt/FEEDBACK/FEEDBACK; "
            + "s88bogen/FEEDBACK_CURVE/FEEDBACK_CURVE; s88doppelbogen/FEEDBACK_DOUBLE_CURVE/FEEDBACK_DOUBLE_CURVE; "
            + "gerade/STRAIGHT/STRAIGHT; signal signal_sh01 signal_hp02 signal_hp012 signal_hp012s signal_p_hp012 "
            + "signal_f_hp01 signal_f_hp012 signal_f_hp02 signal_f_hp012s std_rot_gruen_0 std_rot_gruen_1 std_rot "
            + "k84_einfach sonstige_gbs standard/SIGNAL/SIGNAL; doppelbogen/DOUBLE_CURVE/DOUBLE_CURVE; bogen/CURVE/CURVE; "
            + "tunnel/TUNNEL/TUNNEL; kreuzung/CROSSING/CROSSING; unterfuehrung/OVERPASS/OVERPASS; "
            + "dkweiche dkweiche_2 andreaskreuz/SWITCH_CROSSING/SWITCH_CROSSING; drehscheibe/TURNTABLE/TURNTABLE; "
            + "lampe lampe_rt lampe_bl lampe_gn lampe_ge bahnschranke/LAMP/LAMP; fahrstrasse/ROUTE/ROUTE; text/TEXT/TEXT; "
            + "pfeil/LINK/LINK; linksweiche dkw3_li dkw3_li_2/SWITCH_LEFT/CUSTOM_PERM_LEFT; "
            + "custom_perm_left/CUSTOM_PERM_LEFT/CUSTOM_PERM_LEFT; rechtsweiche dkw3_re dkw3_re_2/SWITCH_RIGHT/CUSTOM_PERM_RIGHT; "
            + "custom_perm_right/CUSTOM_PERM_RIGHT/CUSTOM_PERM_RIGHT; yweiche/SWITCH_Y/CUSTOM_PERM_Y; "
            + "custom_perm_y/CUSTOM_PERM_Y/CUSTOM_PERM_Y; dreiwegweiche/SWITCH_THREE/CUSTOM_PERM_THREEWAY; "
            + "custom_perm_threeway/CUSTOM_PERM_THREEWAY/CUSTOM_PERM_THREEWAY; "
            + "hosentraeger custom_scissors/CUSTOM_SCISSORS/CUSTOM_PERM_SCISSORS; "
            + "custom_perm_scissors/CUSTOM_PERM_SCISSORS/CUSTOM_PERM_SCISSORS";

        java.lang.reflect.Method read = Reflect.method(CS2File.class, "getComponentType", String.class, int.class);

        for (String row : words.split("; "))
        {
            String[] f = row.split("/");

            for (String word : f[0].split(" "))
            {
                assertEquals(read.invoke(parser, word, 1), LayoutDiagramComponent.componentType.valueOf(f[1]), word);
                assertEquals(read.invoke(parser, word, 0), LayoutDiagramComponent.componentType.valueOf(f[2]), word);
                assertEquals(read.invoke(parser, word, -1), LayoutDiagramComponent.componentType.valueOf(f[2]), word);
            }
        }

        for (String unknown : new String[] {"Gerade", "weiche", "", "custom_perm_text"})
        {
            assertNull(read.invoke(parser, unknown, 1), "an unknown word is no type: " + unknown);
        }
    }
}
