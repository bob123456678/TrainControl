package ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.DefaultKeyboardFocusManager;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.Frame;
import java.awt.geom.AffineTransform;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.Insets;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.DefaultListSelectionModel;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.text.AbstractDocument;
import javax.swing.text.JTextComponent;
import javax.swing.UIManager;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.CommandRow;
import org.traincontrol.base.ConditionOutline;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.NodeAnd;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.NodeGroup;
import org.traincontrol.base.NodeOr;
import org.traincontrol.base.NodeRouteCommand;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.base.ThreeWaySwitch;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Contrast;
import support.Display;
import support.Keys;
import support.LanguageFit;
import support.LayoutSandbox;
import support.Mouse;
import static support.RouteEditing.*;
import support.RouteEditing;
import support.SourceOf;
import support.Teardown;
import support.TestStation;

/**
 * A row that looks right and means nothing: an accessory row turned into a locomotive command used to build, save and
 * do nothing when run.  Changing the kind clears the row, and Save checks each row against the layout; both are tested
 * here.
 */
public class testRouteEditorValidation
{
    /**
     * A manual route saves with the sensor field left blank (OB-178); Adam: "just treat this as 0."  The save and the
     * check share one reader.  The field is digits-only, so `enteredS88`'s -1 branch is unreachable from the UI and
     * not asserted.
     *
     * MUTATION: make `enteredS88` return -1 for an empty field and the first assertion fails; drop
     * the auto-fire rule and the second does.
     */
    @Test
    public void testAManualRouteNeedsNoSensor() throws Exception
    {
        editing(frame ->
        {
            // The field is digits-only and drops anything else typed, so the filter is taken off: what is set is what
            // the editor reads.
            Components.run(() -> ((AbstractDocument) sensorField(frame).getDocument()).setDocumentFilter(null));

            final List<String> blank = problemsWith(frame, false, "");

            // THE OTHER HALF, which must keep refusing: a route that fires ITSELF has nothing to fire it without a
            // sensor.
            final List<String> automatic = problemsWith(frame, true, "");

            // A SPACE, not letters: the field is digits-only, so "east" cannot be typed.  Whitespace alone must read as
            // none.
            final List<String> rubbish = problemsWith(frame, false, "   ");

            // WHAT AN EXPLICIT 0 IS REFUSED FOR, which is all a blank field is (Adam: "just treat this as 0")
            final List<String> zero = problemsWith(frame, false, "0");

            // AND A SENSOR THE EDITOR CANNOT READ, so the refusal looked for below is seen to be there when it is earned
            final List<String> letters = problemsWith(frame, false, "east");

            final String notANumber = I18n.t("route.ui.frameS88NotANumber");

            assertTrue(letters.contains(notANumber),
                "precondition: a sensor field the editor cannot read is not refused with " + notANumber
                + ", so the claims below look for a message that is never said.  Problems: " + letters);

            assertFalse(blank.contains(notANumber),
                "a manual route with the sensor field left blank was refused as not-a-number.  Blank is "
                + "the answer a manual route gives - the field only means anything with auto-fire on "
                + "(OB-178).  Problems: " + blank);

            assertEquals(blank, zero,
                "a manual route with the sensor field left blank is refused for something a sensor of 0 is not.  "
                + "Blank is treated as 0 (OB-178).  Blank: " + blank + "; 0: " + zero);

            assertTrue(automatic.size() > blank.size(),
                "auto-fire with no sensor was accepted.  That route can never fire itself, and saved it "
                + "sits in the list marked automatic doing nothing: " + automatic);

            assertFalse(rubbish.contains(notANumber),
                "a sensor field holding only spaces was refused as not-a-number.  It is trimmed and it "
                + "is empty, which is the same answer a cleared field gives: " + rubbish);

            assertEquals(rubbish, blank,
                "a sensor field holding only spaces is refused for something a cleared field is not: " + rubbish
                + " against " + blank);
        });
    }

    /** What Save would refuse with Fire Automatically set so and this in the sensor field. */
    private static List<String> problemsWith(RouteEditorWindow frame, boolean automatic, String sensor)
    {
        return Components.onTheEventThread(() ->
        {
            frame.setAutoFireForTest(automatic);
            frame.setS88TextForTest(sensor);

            return new ArrayList<>(frame.problemsForTest());
        });
    }

    /** Changing the kind does not leave the old target behind, tested through the table model whose row got saved. */
    @Test
    public void testChangingTheKindClearsTheRow() throws Exception
    {
        editing(frame ->
        {
            append(frame, turned(3));
            Components.run(() -> frame.setCommandKindForTest(0, CommandRow.Kind.LOCOMOTIVE_SPEED));

            CommandRow row = frame.commandRowForTest(0);

            assertEquals(row.getKind(), CommandRow.Kind.LOCOMOTIVE_SPEED, "the kind did not change");

            assertEquals(row.getTarget(), "",
                "the accessory's address stayed behind as the locomotive's NAME, which is how a route "
                + "ends up commanding a locomotive called 3");
        });
    }

    /**
     * The route editor asks about a LOGICAL address, not `MAX_MM2_ADDRESS` (raw, counted from zero).  A shape check:
     * the editors here have no parent window, so `problemsWith` returns before any per-row rule.  The rule itself is
     * asserted by `core.testAccessory.testTheTopLogicalAddressOfEachProtocolIsValid`.
     *
     * MUTATION: put `Accessory.isValidAddress(address, speaks)` back in `addressProblem` and this fails.
     */
    @Test
    public void testTheAddressCheckAsksTheLogicalRule() throws Exception
    {
        String body = SourceOf.declaration("private void addressProblem(");

        assertTrue(body.contains("Accessory.isValidLogicalAddress("),
            "the route editor no longer asks the logical-address rule. Accessory's maxima are RAW and "
            + "say so; asking them with the number the operator typed refuses the last address of each "
            + "protocol - 320 on MM2, 2048 on DCC - which the diagram editor accepts, and Adam would "
            + "rather have no check than one that refuses something legal (S14-C1)");

        assertFalse(body.contains("Accessory.isValidAddress("),
            "the route editor asks the RAW rule as well as the logical one. Two rules over one number "
            + "is how these two editors came to disagree in the first place");
    }

    /** A three-way row starts with the pause its two motors need. */
    @Test
    public void testAThreeWayRowStartsWithItsPause() throws Exception
    {
        editing(frame ->
        {
            append(frame, turned(3));
            Components.run(() -> frame.setCommandKindForTest(0, CommandRow.Kind.THREE_WAY));

            assertEquals(frame.commandRowForTest(0).getDelay(), ThreeWaySwitch.SETTLE,
                "a three-way with no pause sends its second motor while the first is still moving");
        });
    }

    /** A three-way row is saved as the two commands it stands for, in order. */
    @Test
    public void testAThreeWayIsSavedAsBothOfItsCommands() throws Exception
    {
        editing(frame ->
        {
            append(frame, RouteCommand.RouteCommandAccessory(1, Accessory.accessoryDecoderType.MM2, false));

            Components.run(() ->
            {
                frame.setCommandKindForTest(0, CommandRow.Kind.THREE_WAY);
                frame.setCommandTargetForTest(0, "1");
                frame.setCommandSettingForTest(0, ThreeWaySwitch.wordFor(ThreeWaySwitch.Position.LEFT));
            });

            List<RouteCommand> saved = frame.commandsAsSaved();

            assertEquals(saved.size(), 2, "one row, two motors - a three-way saved as one command is "
                + "half a point");

            assertEquals(saved.get(0).getAddress(), 2,
                "left settles the SECOND address first; sending them the other way round drives the "
                + "point through the position in between on its way");

            assertFalse(saved.get(0).getSetting(), "and settles it straight");

            assertEquals(saved.get(0).getDelay(), ThreeWaySwitch.SETTLE, "with the pause on the first");

            assertEquals(saved.get(1).getAddress(), 1, "then turns the first");

            assertTrue(saved.get(1).getSetting());
        });
    }

    /**
     * The two messages that refuse a name say what is refused: a comma, and only a comma, since brackets are allowed
     * (Adam: "bracketed loc names should just be allowed").  Read from the English bundle.
     *
     * MUTATION: put "or a bracket" back in either and this fails.
     */
    @Test
    public void testTheNameRulesSayOnlyWhatIsRefused() throws Exception
    {
        Properties english = englishBundle();

        for (String key : new String[] {"route.ui.frameNameNotUsable", "loc.ui.errorLocomotiveNameUnusable"})
        {
            String said = english.getProperty(key);

            assertNotNull(said, "precondition: the bundle has no " + key);

            assertTrue(said.contains("comma"), key + " no longer says a comma is refused: " + said);

            assertFalse(said.toLowerCase().contains("bracket"), key + " says a name cannot hold a bracket, which"
                + " `RouteCommand.isNameUsable` allows (Adam, 2026-09-04): " + said);
        }

        assertTrue(RouteCommand.isNameUsable("SBB 460 (2)")
            && !RouteCommand.isNameUsable("A, B"), "control: the rule itself has changed");
    }

    /**
     * With Fire Automatically off, the conditions say under themselves, in red, that they are only checked when it is
     * on; ticking it takes the warning away, and a route with no conditions has none.
     *
     * MUTATION: show the reading alone whatever the tick, or leave the warning up once it is ticked, and this fails.
     */
    @Test
    public void testConditionsSayTheyAreUncheckedWithoutAutomaticFire() throws Exception
    {
        editing(frame ->
        {
            assertFalse(warns(frame, false), "a route with no conditions warns about its conditions");

            setRows(frame, flat(RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, true)));

            assertTrue(warns(frame, false), "with Fire Automatically off, the conditions do not say they are only checked"
                + " when it is on: " + frame.readsAsForTest());

            assertFalse(warns(frame, true), "with Fire Automatically ticked, the conditions still say they are not"
                + " checked");

            assertTrue(warns(frame, false), "unticking Fire Automatically again did not bring the warning back");
        });
    }

    /** Whether the conditions say nothing asks them, once Fire Automatically is set so. */
    private static boolean warns(RouteEditorWindow frame, boolean automatic)
    {
        return Components.onTheEventThread(() ->
        {
            frame.setAutoFireForTest(automatic);

            return frame.warnsTheConditionsAreUnaskedForTest();
        });
    }

    /** Shows the window with these conditions; their table. */
    private static JTable showRows(RouteEditorWindow frame, List<ConditionOutline.Row> rows)
    {
        setRows(frame, rows);
        show(frame);

        return conditionTable(frame);
    }

    /** The same with an outline written as `levels` prints one. */
    private static JTable showRows(RouteEditorWindow frame, String levels)
    {
        return showRows(frame, fromLevels(levels));
    }

    private static void setRows(RouteEditorWindow frame, List<ConditionOutline.Row> rows)
    {
        Components.run(() -> frame.setConditionRowsForTest(rows));
    }

    private static void setRows(RouteEditorWindow frame, String levels)
    {
        setRows(frame, fromLevels(levels));
    }

    /** What the outline flags in red, by line. */
    private static Collection<Integer> problems(RouteEditorWindow frame)
    {
        return ConditionOutline.problems(frame.conditionRowsForTest());
    }

    private static Properties englishBundle() throws Exception
    {
        return bundle("");
    }

    /** One language's message bundle, read from the source folder: "" for English, "_de" for German. */
    private static Properties bundle(String suffix) throws Exception
    {
        Properties out = new Properties();

        try (InputStream in = new FileInputStream("src/org/traincontrol/resources/messages" + suffix
            + ".properties"))
        {
            out.load(in);
        }

        return out;
    }

    private static void needsADisplay()
    {
        Display.needed("the route editor is a window - this needs a display");
    }
    /**
     * Deleting an unrelated condition does not turn a leading "or" into "and": `(A or B) and C` minus `C` is still
     * `(A or B)`, a group one level in, not `A and B` with nothing in red.
     *
     * MUTATION: in `ConditionOutline.removed`, put the first row of the result at depth 0, and the OR reads as AND.
     */
    @Test
    public void testDeletingAConditionDoesNotChangeTheGroupAboveIt() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, " 1:1 1OR 1:2 0AND 0:3");

            // THE PRECONDITION: it really does mean `(A or B) and C` before the edit.
            assertTrue(reads(frame).equals("And(Group(Or(x,x)),x)"),
                "the fixture does not start as an OR group inside an AND, so the assertion below "
                + "pass against an outline that never had one: " + reads(frame));

            // The LAST condition, which has nothing to do with the group.
            Components.run(() -> frame.deleteConditionForTest(4));

            assertTrue(reads(frame).contains("Or("),
                "deleting an unrelated condition turned the group's OR into an AND.  tidy() forced "
                + "row 0 flat, and a condition beginning with a bracketed group legitimately starts "
                + "one level in - so the outline read back as `A and B`, nothing was flagged, and "
                + "Save would write a route that fires at times nobody asked for (FR3-B1).  Now: "
                + reads(frame));
        });
    }

    /**
     * Deleting the FIRST condition of a group takes the group's own word, not the outer one: deleting the `2` of
     * `1 or (2 and 3)` must not remove the `or`.  The word that belongs to a row is the adjacent joiner at the SAME
     * depth.
     *
     * MUTATION: in `ConditionOutline.removed`, call `cutOut` on the group holding the piece rather than the piece,
     * and the 3 goes with it.
     */
    @Test
    public void testDeletingTheFirstConditionOfAGroupKeepsTheOuterWord() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, " 0:1 0OR 1:2 1AND 1:3");

            // THE EXACT SHAPE, because `startsWith("Or(")` is satisfied by a FLAT outline and the claim below is about
            // depth.
            assertEquals(reads(frame), "Or(x,Group(And(x,x)))",
                "the fixture is not an OR in front of a bracketed group, so nothing below is about one: "
                + reads(frame));

            // THE FIRST CONDITION OF THE GROUP, which is row 2.
            Components.run(() -> frame.deleteConditionForTest(2));

            // AND THE EXACT SHAPE AFTER IT: a startsWith check passes for an outline swept down to one condition, or
            // emptied.
            assertEquals(reads(frame), "Or(x,Group(x))",
                "deleting the first condition of the group did not leave `1 or (3)`.  The word that"
                + " belongs to a row is the joiner at its own depth; taking the OUTER one turns this"
                + " into an AND, and taking the whole following term deletes a condition nobody asked"
                + " to lose.  Now: " + reads(frame));

            assertEquals(frame.conditionRowsForTest().size(), 3,
                "the outline should hold three lines - the two conditions and the word between them -"
                + " and holds " + frame.conditionRowsForTest().size() + ": "
                + frame.conditionRowsForTest());

            // AND STILL SAVEABLE: the word the old branch left joined nothing and Save refused.  The CONDITION
            // complaint only, since this fixture has no name or command.
            assertFalse(frame.problemsForTest().contains(I18n.t("route.ui.frameLogicDisagrees")),
                "the outline left by deleting one condition disagrees with itself, so Save refuses the"
                + " route and the only way out is Discard: " + frame.problemsForTest());
        });
    }

    /**
     * FR-068 (MT-320): a nested group that is not the first term can be built, with Group Selected: four "or"
     * conditions become `3 or (4 and (1 or 2))`, each step through the button and the caption.
     *
     * MUTATION: in `ConditionOutline.run`, refuse a run that does not start at its group's first item (`from > 0`),
     * and Group Selected is grayed for 4, 1 and 2.
     */
    @Test
    public void testANestedGroupThatIsNotTheFirstTermCanBeBuilt() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, flat(3, "OR", 4, "OR", 1, "OR", 2));

            selectLines(table, 2, 6);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 1, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), " 0:3 0OR 1:4 1AND 1:1 1AND 1:2",
                "Group Selected on 4, 1 and 2 of '3 or 4 or 1 or 2', then All on its caption, should nest them under"
                + " 'and'");

            selectLines(table, 4, 6);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 2, "route.ui.conditionCaptionAny");

            assertTrue(problems(frame).isEmpty(),
                "the grouped outline is flagged: " + depths(frame));

            assertEquals(reads(frame), "Or(x,Group(And(x,Group(Or(x,x)))))",
                "the outline built by grouping does not mean \"3 or (4 and (1 or 2))\". Depths: "
                + depths(frame) + ", meaning: " + reads(frame) + ". FR-068 asks whether a bracket that is not the"
                + " first term can be built at all");
        });
    }

    /**
     * A condition that starts with a group can be built, with Group Selected: "2 and 3 and 1 and 4" becomes
     * "(2 or 3) and (1 or 4)", each new group's rule chosen on its caption.
     *
     * MUTATION: in `ConditionOutline.run`, refuse a run that starts at the group's first item (`from > 0`), and the
     * first grouping does nothing.
     */
    @Test
    public void testAConditionThatStartsWithAGroupCanBeBuilt() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, flat(2, "AND", 3, "AND", 1, "AND", 4));

            selectLines(table, 0, 2);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 1, "route.ui.conditionCaptionAny");

            selectLines(table, 4, 6);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 2, "route.ui.conditionCaptionAny");

            assertTrue(problems(frame).isEmpty(),
                "the grouped outline is flagged: " + depths(frame));

            assertEquals(reads(frame), "And(Group(Or(x,x)),Group(Or(x,x)))",
                "(2 or 3) and (1 or 4) could not be built - the first condition cannot go in a group, so a"
                + " condition cannot start with one. Adam, 2026-09-14: \"the first condition for some reason"
                + " cannot be indented for proper grouping\". Depths:" + depths(frame));
        });
    }

    /**
     * A joining word indented on its own is shown in red, not read as nothing; Save refuses it until its neighbors are
     * indented too.
     */
    @Test
    public void testAWordIndentedAloneIsFlagged() throws Exception
    {
        editing(frame ->
        {
            // 2 or 3 with the OR alone one level in, as a stored route can have it.
            final List<ConditionOutline.Row> typed = flat(2, "OR", 3);

            typed.set(1, typed.get(1).atDepth(1));

            setRows(frame, typed);

            assertEquals(depths(frame), " 0? 1OR 0?",
                "precondition: indenting the OR on its own did not put it one level in, so there is no stranded word"
                + " to flag. Depths:" + depths(frame));

            assertTrue(problems(frame).contains(1),
                "the OR indented past the conditions either side of it is not flagged - so it is read as nothing and"
                + " \"2 or 3\" is saved as \"2 and 3\" with nothing in red. Adam, 2026-09-14: \"the first or is read"
                + " as an and here\". Depths:" + depths(frame));
        });
    }

    /**
     * "Reads as" says the joining words in bold and the settings in the color of what they do, colored by the WORD
     * because the same true/false means "on" for a sensor and "turn" for a switch.
     */
    @Test
    public void testReadsAsBoldsTheWordsAndColoursTheSettings() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, flat(RouteCommand.RouteCommandFeedback(2, false), "OR",
                RouteCommand.RouteCommandFeedback(3, true)));

            final String text = readsAs(frame);

            String or = I18n.t("route.ui.joinOr");

            assertTrue(text.contains("<b>" + or + "</b>"),
                "the joining word is not bold in \"Reads as\": " + text);

            assertTrue(text.contains("color=\"" + RouteEditorWindow.READS_STOP_COLOUR + "\">off</font>"),
                "\"off\" is not red in \"Reads as\": " + text);

            assertTrue(text.contains("color=\"" + RouteEditorWindow.READS_GO_COLOUR + "\">on</font>"),
                "\"on\" is not green in \"Reads as\": " + text);
        });
    }

    /**
     * Choosing the kind a condition line already is leaves it alone: the table reset a line to its kind's starting
     * address on every commit of the Kind cell.  A switch and a sensor are used since without a layout every accessory
     * reads as a switch.
     */
    @Test
    public void testChoosingTheKindALineAlreadyIsKeepsIt() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, flat(turned(40), "AND", 5));

            final String[] before = { shown(frame, 0), shown(frame, 2) };

            Components.run(() ->
            {
                frame.setConditionKindForTest(0, CommandRow.Kind.ACCESSORY);
                frame.setConditionKindForTest(2, CommandRow.Kind.FEEDBACK);
            });

            assertEquals(shown(frame, 0), before[0],
                "choosing Switch on a Switch 40 line changed it - the Kind drop-down reset the line to its kind's"
                + " starting address. Adam, 2026-09-14: 'if I click on Kind -> Signal and exit out, it snaps back to"
                + " Switch 1'");

            assertEquals(shown(frame, 2), before[1],
                "choosing Sensor on a sensor 5 line changed it - the same reset, on a kind that has no layout question");
        });
    }

    /** Switch and Signal are one command, so moving a line between them keeps its address. */
    @Test
    public void testSwitchingBetweenSwitchAndSignalKeepsTheAddress() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, flat(turned(40)));

            final String before = shown(frame, 0);

            Components.run(() -> frame.setConditionKindForTest(0, CommandRow.Kind.SIGNAL));

            assertEquals(shown(frame, 0), before,
                "choosing Signal on a Switch 40 turn line lost its address or its setting - Switch and Signal are"
                + " stored as the same accessory command, so the line should still be address 40, set the same way");
        });
    }

    /**
     * A group whose words disagree, as an older route can arrive, has a red caption with a warning triangle whose
     * tooltip says which of the two things is wrong.  The caption is read
     * as the table PAINTS it, and one label paints every caption, so a group that is fine must carry neither.
     *
     * MUTATION: in `ConditionTable.captionFor`, set the icon whatever the problem, and the second group wears the
     * triangle.
     */
    @Test
    public void testARedWordCarriesAWarningThatSaysWhy() throws Exception
    {
        editing(frame ->
        {
            // (2 or 3 and 4) and (5 or 6): the AND on line 3 differs from the OR already joining its group.
            setRows(frame, " 1:2 1OR 1:3 1AND 1:4 0AND 1:5 1OR 1:6");

            // Each caption is read the moment it is painted: one label paints them all.  The flagged one goes first so
            // the second read is where a stale warning shows.
            final Painted mixedOne = painted(frame, 3);
            final Painted fine = painted(frame, 7);

            assertTrue(mixedOne.icon != null, "the group mixing 'or' and 'and' has no warning triangle on its caption -"
                + " painted '" + mixedOne.text + "'; the outline says "
                + ConditionOutline.whatIsWrong(frame.conditionRowsForTest()) + ". Depths:" + depths(frame));

            assertTrue(String.valueOf(mixedOne.tooltip).contains(I18n.t("route.ui.conditionWordDisagrees")),
                "the mixed group's caption tooltip does not say that its words disagree: " + mixedOne.tooltip);

            assertNull(fine.icon, "the (5 or 6) group is not flagged and wears the triangle of the caption painted before it");
            assertNull(fine.tooltip, "the (5 or 6) group is not flagged and wears a tooltip (MT-868: none on a"
                + " caption that is not flagged)");

            // 2 or 3 with the OR alone indented, as a stored route can have it: it joins nothing.
            final List<ConditionOutline.Row> stranded = flat(2, "OR", 3);

            stranded.set(1, stranded.get(1).atDepth(1));

            setRows(frame, stranded);

            final Painted alone = painted(frame, 1);

            assertTrue(alone.icon != null, "the group holding the stranded OR has no warning triangle. Depths:" + depths(frame));

            assertTrue(String.valueOf(alone.tooltip).contains(I18n.t("route.ui.conditionWordJoinsNothing")),
                "the stranded OR's caption tooltip does not say that it joins nothing: " + alone.tooltip + ". Depths:"
                + depths(frame));
        });
    }

    private static Painted painted(RouteEditorWindow frame, int row)
    {
        return Components.onTheEventThread(() -> new Painted(frame.conditionCellForTest(row)));
    }

    private static Painted paintedSetting(RouteEditorWindow frame, int row)
    {
        return Components.onTheEventThread(() -> new Painted(frame.conditionCellForTest(row, CONDITION_SETTING)));
    }

    private static Painted paintedCommand(RouteEditorWindow frame, int row, int column)
    {
        return Components.onTheEventThread(() -> new Painted((JLabel) frame.commandCellForTest(row, column)));
    }

    /** What one painted cell showed, copied out before the renderer's shared label paints the next one. */
    private static final class Painted
    {
        final Icon icon;
        final String tooltip;
        final String text;
        final Color ink;
        final Color fill;

        Painted(JLabel label)
        {
            icon = label.getIcon();
            tooltip = label.getToolTipText();
            text = label.getText();
            ink = label.getForeground();
            fill = label.getBackground();
        }
    }

    /**
     * FR-144: "1 or 2 or 3 and 4", arriving mixed, becomes "(1 or 2 or 3) and 4" by Group Selected on the first three,
     * keeping the word that joined them.  Alt+Up and Alt+Down move 4 past the whole group; Ungroup never makes a
     * mixed level.
     *
     * MUTATION: in `ConditionOutline.grouped`, join the wrapped items by the parent's word (`group.getWord()`), and the
     * group joins by "and".
     * MUTATION: drop the group branch of `ConditionOutline.moved`, and 4 trades places with 3 inside the group.
     */
    @Test
    public void testSeveralConditionsIndentAtOnceAndOneMovesPastTheGroup() throws Exception
    {
        editing(frame ->
        {
            showRows(frame, flat(1, "OR", 2, "OR", 3, "AND", 4));

            assertFalse(problems(frame).isEmpty(),
                "precondition: 'or' and 'and' side by side at one level should be flagged");

            final JTable table = conditionTable(frame);

            selectLines(table, 0, 4);
            press(frame, "route.ui.menuGroupSelected");

            assertEquals(levels(frame), " 1:1 1OR 1:2 1OR 1:3 0AND 0:4",
                "the three selected conditions go one level in, joined by 'or', the 'and' stays");

            assertTrue(problems(frame).isEmpty(),
                "(1 or 2 or 3) and 4 is flagged: " + levels(frame));

            clickCondition(table, 6, NOTHING_TO_EDIT, 0);
            Keys.press(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 0:4 0AND 1:1 1OR 1:2 1OR 1:3",
                "Alt+Up moved 4 up past the whole group, with the 'and' between them and every level kept");

            Keys.press(table, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 1:1 1OR 1:2 1OR 1:3 0AND 0:4", "and Alt+Down moved it back down past it");

            clickCondition(table, 2, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:1 0AND 0:2 0AND 0:3 0AND 0:4",
                "Ungroup lifts the three into the outer level, joined by its 'and'");
        });
    }

    /**
     * OB-379: "(a and b and c) or (d and e and f)", Add Condition with f selected adds g at the end of the second
     * group, and Alt+Up pressed four times gives "(a and b and c and g) or (d and e and f)" with g still
     * selected; Alt+Down takes it back.
     *
     * MUTATION: drop the edge branch of `ConditionOutline.plan`, and g is swapped with c.
     */
    @Test
    public void testAConditionAddedAtTheEndMovesUpIntoTheGroupAbove() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26");

            clickCondition(table, 10, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuAddCondition");

            assertEquals(levels(frame), " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26 1AND 1:1",
                "precondition: Add Condition with f selected adds g (sensor 1) at the end of the second group");

            for (int press = 1; press <= 4; press++)
            {
                Keys.press(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);
            }

            assertEquals(levels(frame), " 1:21 1AND 1:22 1AND 1:23 1AND 1:1 0OR 1:24 1AND 1:25 1AND 1:26",
                "four presses of Alt+Up on g should give (a and b and c and g) or (d and e and f)");

            assertEquals(selectedLine(table), 6, "g is no longer the selected line after the move");

            Keys.press(table, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 1:21 1AND 1:22 1AND 1:23 0OR 1:1 1AND 1:24 1AND 1:25 1AND 1:26",
                "Alt+Down on g takes it back to the front of the second group");
        });
    }

    /**
     * FR-147: a right-click on a condition offers Insert Condition Above and Below and the condition's own actions,
     * each enabled exactly where it does something; Insert joins a new condition by the line's level word and selects
     * it; below the lines it offers Add Condition.
     *
     * MUTATION: in `ConditionOutline.inserted`, join the new condition with `Joiner.AND` always, and "21 or 22 and 1"
     * is flagged.
     * MUTATION: in `offerRowMenu`, add Duplicate before `table.addOwnItems(menu)`, and it sits above Group Selected.
     */
    @Test
    public void testARightClickInsertsAConditionAndOffersTheLinesActions() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 1:21 1OR 1:22 0AND 0:23");

            JPopupMenu menu = rightClickBelow(table);

            assertNotNull(menu, "a right-click below the lines opened no menu");
            assertEquals(offered(menu), "+route.ui.menuAddCondition", "the menu below the lines");

            Mouse.choose(item(menu, "route.ui.menuAddCondition"));

            assertEquals(levels(frame), " 1:21 1OR 1:22 0AND 0:23 0AND 0:1", "Add Condition adds one at the end");
            assertEquals(selectedLine(table), 6, "and selects it");

            menu = rightClickCell(table, 2, NOTHING_TO_EDIT);

            assertNotNull(menu, "a right-click on condition 22 opened no menu");

            assertEquals(offered(menu), "+route.ui.menuInsertConditionAbove +route.ui.menuInsertConditionBelow"
                + " | +route.ui.menuMoveUp -route.ui.menuMoveDown -route.ui.menuGroupSelected +route.ui.menuUngroup"
                + " +route.ui.menuSplitHere | +route.ui.menuDuplicate | +ui.delete", "the menu on 22 in (21 or 22) and 23"
                + " and 1, enabled (+) or not (-), its dividers as |");

            assertEquals(selectedLine(table), 2, "the line right-clicked is the one selected");

            Mouse.choose(item(menu, "route.ui.menuInsertConditionBelow"));

            assertEquals(levels(frame), " 1:21 1OR 1:22 1OR 1:1 0AND 0:23 0AND 0:1",
                "Insert Condition Below puts sensor 1 under 22, in its group and joined by its 'or'");
            assertEquals(selectedLine(table), 4, "and the new condition is selected");

            menu = rightClickCell(table, 4, DELETE_MARK);

            assertNotNull(menu, "a right-click on the trash opened no menu");
            assertEquals(levels(frame), " 1:21 1OR 1:22 1OR 1:1 0AND 0:23 0AND 0:1",
                "a right-click on the trash worked the trash");

            Mouse.choose(item(menu, "route.ui.menuInsertConditionAbove"));

            assertEquals(levels(frame), " 1:21 1OR 1:22 1OR 1:1 1OR 1:1 0AND 0:23 0AND 0:1",
                "Insert Condition Above puts one above, in the same group");
            assertEquals(selectedLine(table), 4, "and selects it");
        });
    }

    /**
     * OB-396: Add Condition puts a new condition at the end of the innermost group holding the selection, joined by
     * that group's word; with nothing selected, or from the menu below the lines, at the end of the outermost.
     *
     * MUTATION: in `ConditionTable.addRow`, add to `top` whatever is selected, and the condition added with 22
     * selected lands after the group.
     */
    @Test
    public void testAddConditionJoinsWithTheLevelsWord() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0OR 0:22");

            JPopupMenu menu = rightClickBelow(table);

            assertNotNull(menu, "a right-click below the lines opened no menu");

            Mouse.choose(item(menu, "route.ui.menuAddCondition"));

            assertEquals(levels(frame), " 0:21 0OR 0:22 0OR 0:1", "Add Condition after \"21 or 22\" joins with its"
                + " level's 'or'");

            setRows(frame, " 0:21 0AND 1:22 1OR 1:23");

            clickCondition(table, 2, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuAddCondition");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 1:23 1OR 1:1", "Add Condition with 22 selected, in"
                + " \"21 and (22 or 23)\", joins the group with its 'or'");
            assertEquals(selectedLine(table), 6, "and selects the new condition");

            setRows(frame, " 0:21 0AND 1:22 1OR 1:23");

            press(frame, "route.ui.menuAddCondition");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 1:23 0AND 0:1", "Add Condition with nothing selected"
                + " joins the outermost level with its 'and'");

            assertTrue(problems(frame).isEmpty(),
                "the outline Add Condition made is flagged: "
                + problems(frame));
        });
    }

    /**
     * A capture into the conditions joins with the last condition's level word, as Add Condition does.
     *
     * MUTATION: in `appendCommand`, join a captured condition with `Joiner.AND` always, and the outline is flagged.
     */
    @Test
    public void testACaptureIntoTheConditionsJoinsWithTheLevelsWord() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, " 0:21 0OR 0:22");
            Components.run(() -> frame.setCapturingIntoConditions(true));
            append(frame, turned(23));

            assertTrue(levels(frame).startsWith(" 0:21 0OR 0:22 0OR 0:"), "a capture after \"21 or 22\" does not join"
                + " with its level's 'or': " + levels(frame));

            assertTrue(problems(frame).isEmpty(),
                "the outline the capture made is flagged: "
                + problems(frame));
        });
    }

    /**
     * FR-147: what an edit changed: after Alt+Up, Group Selected, Ungroup or Add Condition, the conditions it
     * moved or made are selected and bold in "Reads as".
     *
     * MUTATION: in `describe`, drop the bold round a chosen condition, and no condition is bold.
     */
    @Test
    public void testTheReadingShowsTheConditionAnEditChanged() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, flat(21, "AND", 22, "AND", 23));

            clickCondition(table, 4, NOTHING_TO_EDIT, 0);
            Keys.press(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 0:21 0AND 0:23 0AND 0:22", "precondition: 23 moved up");
            assertEquals(selectedLine(table), 2, "23 is selected after its move");
            assertEquals(bold(frame), "[s88 #23]", "after the move, Reads as: " + frame.readsAsForTest());

            selectLines(table, 2, 4);
            press(frame, "route.ui.menuGroupSelected");

            assertEquals(levels(frame), " 0:21 0AND 1:23 1AND 1:22", "precondition: 23 and 22 grouped");
            assertEquals(bold(frame), "[s88 #23, s88 #22]", "after Group Selected, Reads as: " + frame.readsAsForTest());

            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:21 0AND 0:23 0AND 0:22", "precondition: the group taken apart");
            assertEquals(bold(frame), "[s88 #23, s88 #22]", "after Ungroup, Reads as: " + frame.readsAsForTest());

            press(frame, "route.ui.menuAddCondition");

            assertEquals(selectedLine(table), 6, "the condition Add Condition made is selected");
            assertEquals(bold(frame), "[s88 #1]", "after Add Condition, Reads as: " + frame.readsAsForTest());
        });
    }

    /**
     * FR-147: deleting a condition standing before a group with the group's word after it, as a stored route can
     * have it, takes the "and" that now joins nothing, not the "or": "(21 and 22) or (24 and 25)" is left.
     *
     * MUTATION: in `ConditionOutline.removed`, drop the branch for a condition before a group whose first line is a
     * word, and the "or" goes.
     */
    @Test
    public void testDeletingAnOutdentedConditionKeepsTheWordBetweenTheGroups() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 1:21 1AND 1:22 0OR 0:1 1AND 1:24 1AND 1:25");

            rightClickAndChoose(table, 4, "ui.delete");

            assertEquals(levels(frame), " 1:21 1AND 1:22 0OR 1:24 1AND 1:25",
                "deleting it should leave (21 and 22) or (24 and 25); Reads as: " + plainReading(frame));

            assertTrue(problems(frame).isEmpty(),
                "the outline the delete left is flagged: "
                + problems(frame));
        });
    }

    /**
     * OB-382: Delete from the right-click menu inside a selection of several conditions removes every one of them,
     * with the words between them, and selects the line now where the first one was; outside the selection, and from
     * a line's own trash mark, it removes that one condition.
     *
     * MUTATION: in `offerRowMenu`, have Delete call `table.removeAt(row)`, and only the line clicked goes.
     */
    @Test
    public void testDeleteFromTheMenuRemovesEverySelectedLine() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0OR 0:22 0OR 0:23 0OR 0:24");

            selectLines(table, 2, 4);
            rightClickAndChoose(table, 4, "ui.delete");

            assertEquals(levels(frame), " 0:21 0OR 0:24",
                "Delete inside the selection 22 and 23 should remove both, and the word between them");
            assertEquals(selectedRows(table), "[2]", "the line now where 22 was is selected");

            setRows(frame, " 1:21 1OR 1:22 0AND 0:23 0AND 0:24");

            selectLines(table, 0, 2);
            rightClickAndChoose(table, 0, "ui.delete");

            assertEquals(levels(frame), " 0:23 0AND 0:24",
                "deleting the whole group (21 or 22) should leave 23 and 24; Reads as: " + plainReading(frame));

            setRows(frame, " 0:21 0OR 0:22 0OR 0:23 0OR 0:24");

            selectLines(table, 0, 2);
            rightClickAndChoose(table, 4, "ui.delete");

            assertEquals(levels(frame), " 0:21 0OR 0:22 0OR 0:24",
                "Delete on a line outside the selection removes that line alone");

            selectLines(table, 0, 2);
            clickCondition(table, 4, DELETE_MARK, 0);

            assertEquals(levels(frame), " 0:21 0OR 0:22",
                "a line's own trash mark removes that line alone, whatever was selected");
        });
    }

    /**
     * OB-382: a delete changes no word but those of the conditions it takes, and a delete outside a group whose first
     * item is a group keeps that group's word.
     *
     * MUTATION: in `ConditionOutline.removed`, take each piece out of `top` with `top.elements.remove`, and 22 and 24
     * are left in place.
     * MUTATION: in `ConditionTable.removeRows`, flatten every row deeper than the row above plus one, and "(1 or 2)"
     * reads "1 and 2".
     */
    @Test
    public void testDeletingASelectionAcrossAGroupBoundaryLeavesAValidOutline() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 1:21 1AND 1:22 0OR 1:24 1AND 1:25");

            selectLines(table, 2, 4);
            rightClickAndChoose(table, 2, "ui.delete");

            assertEquals(levels(frame), " 1:21 0OR 1:25",
                "deleting 22 and 24 should leave (21) or (25); Reads as: " + plainReading(frame));
            assertTrue(problems(frame).isEmpty(),
                "the outline the delete left is flagged: " + levels(frame));

            setRows(frame, " 1:21 1OR 1:22 0AND 1:23 1OR 1:24");

            selectLines(table, 2, 4);
            Keys.press(table, KeyEvent.VK_DELETE);

            assertEquals(levels(frame), " 1:21 0AND 1:24",
                "the Delete key on 22 and 23 should leave (21) and (24); Reads as: " + plainReading(frame));

            setRows(frame, " 0:21 0OR 1:22 1AND 1:23");

            selectLines(table, 0, 2);
            rightClickAndChoose(table, 2, "ui.delete");

            assertEquals(levels(frame), " 1:23",
                "deleting 21 and 22 of 21 or (22 and 23) should leave 23; Reads as: " + plainReading(frame));

            setRows(frame, " 0:3 0OR 2:1 2OR 2:2 1AND 1:4");

            clickCondition(table, 6, DELETE_MARK, 0);

            assertEquals(levels(frame), " 0:3 0OR 2:1 2OR 2:2",
                "the trash on 4 of 3 or ((1 or 2) and 4) should leave 3 or ((1 or 2)); Reads as: "
                + plainReading(frame));
            assertTrue(problems(frame).isEmpty(),
                "the outline the trash left is flagged: " + levels(frame));
        });
    }

    /**
     * FR-147: Insert Condition Above and Below, from a right-click, put one new condition next to the line clicked, at
     * its depth and joined by its level's word, change nothing else, and select it, bold in "Reads as"; flat lists,
     * nested groups and one condition.
     *
     * MUTATION: in `ConditionOutline.wordOfTheLevel`, drop the walk back to the group's first line, and Below joins
     * "and".
     */
    @Test
    public void testInsertConditionPutsOneNextToTheLineClicked() throws Exception
    {
        final String flatAnd = " 0:21 0AND 0:22 0AND 0:23";
        final String flatOr = " 0:21 0OR 0:22 0OR 0:23";
        final String twoGroups = " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26";

        // start, line, Above or Below, the outline after, the selected line after, how Reads as reads after
        final Object[][] cases = {
            {flatAnd, 0, "Above", " 0:1 0AND 0:21 0AND 0:22 0AND 0:23", 0, "#1 and #21 and #22 and #23"},
            {flatAnd, 2, "Above", " 0:21 0AND 0:1 0AND 0:22 0AND 0:23", 2, "#21 and #1 and #22 and #23"},
            {flatAnd, 4, "Below", " 0:21 0AND 0:22 0AND 0:23 0AND 0:1", 6, "#21 and #22 and #23 and #1"},
            {flatOr, 0, "Above", " 0:1 0OR 0:21 0OR 0:22 0OR 0:23", 0, "#1 or #21 or #22 or #23"},
            {flatOr, 2, "Below", " 0:21 0OR 0:22 0OR 0:1 0OR 0:23", 4, "#21 or #22 or #1 or #23"},
            {twoGroups, 0, "Above", " 1:1 1AND 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26", 0,
                "(#1 and #21 and #22 and #23) or (#24 and #25 and #26)"},
            {twoGroups, 0, "Below", " 1:21 1AND 1:1 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26", 2,
                "(#21 and #1 and #22 and #23) or (#24 and #25 and #26)"},
            {twoGroups, 4, "Above", " 1:21 1AND 1:22 1AND 1:1 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26", 4,
                "(#21 and #22 and #1 and #23) or (#24 and #25 and #26)"},
            {twoGroups, 4, "Below", " 1:21 1AND 1:22 1AND 1:23 1AND 1:1 0OR 1:24 1AND 1:25 1AND 1:26", 6,
                "(#21 and #22 and #23 and #1) or (#24 and #25 and #26)"},
            {twoGroups, 6, "Above", " 1:21 1AND 1:22 1AND 1:23 0OR 1:1 1AND 1:24 1AND 1:25 1AND 1:26", 6,
                "(#21 and #22 and #23) or (#1 and #24 and #25 and #26)"},
            {twoGroups, 6, "Below", " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:1 1AND 1:25 1AND 1:26", 8,
                "(#21 and #22 and #23) or (#24 and #1 and #25 and #26)"},
            {twoGroups, 10, "Above", " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:1 1AND 1:26", 10,
                "(#21 and #22 and #23) or (#24 and #25 and #1 and #26)"},
            {twoGroups, 10, "Below", " 1:21 1AND 1:22 1AND 1:23 0OR 1:24 1AND 1:25 1AND 1:26 1AND 1:1", 12,
                "(#21 and #22 and #23) or (#24 and #25 and #26 and #1)"},
            {" 0:21 0AND 1:22 1OR 1:23 1OR 1:24 0AND 0:25", 2, "Above",
                " 0:21 0AND 1:1 1OR 1:22 1OR 1:23 1OR 1:24 0AND 0:25", 2, "#21 and (#1 or #22 or #23 or #24) and #25"},
            {" 0:21 0AND 1:22 1OR 1:23 1OR 1:24 0AND 0:25", 6, "Below",
                " 0:21 0AND 1:22 1OR 1:23 1OR 1:24 1OR 1:1 0AND 0:25", 8, "#21 and (#22 or #23 or #24 or #1) and #25"},
            {" 1:21 1OR 2:22 2AND 2:23 0AND 0:24", 2, "Above", " 1:21 1OR 2:1 2AND 2:22 2AND 2:23 0AND 0:24", 2,
                "(#21 or (#1 and #22 and #23)) and #24"},
            {" 1:21 1OR 2:22 2AND 2:23 0AND 0:24", 4, "Below", " 1:21 1OR 2:22 2AND 2:23 2AND 2:1 0AND 0:24", 6,
                "(#21 or (#22 and #23 and #1)) and #24"},
            {" 0:21", 0, "Above", " 0:1 0AND 0:21", 0, "#1 and #21"},
            {" 0:21", 0, "Below", " 0:21 0AND 0:1", 2, "#21 and #1"},
        };

        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21");

            for (Object[] c : cases)
            {
                setRows(frame, (String) c[0]);

                String did = "Insert Condition " + c[2] + " on line " + c[1] + " of" + c[0];

                rightClickAndChoose(table, (Integer) c[1], "route.ui.menuInsertCondition" + c[2]);

                assertEquals(levels(frame), c[3], did);
                assertEquals(selectedLine(table), c[4], did + ": the new condition is not the selected line");
                assertEquals(bold(frame), "[s88 #1]", did + ": Reads as " + frame.readsAsForTest());
                assertEquals(readsLike(frame), c[5], did + ": Reads as " + plainReading(frame));
                assertTrue(problems(frame).isEmpty(), did + " left a red word: " + levels(frame));
            }
        });
    }

    /**
     * FR-150: a group's word shows on its caption, so a right-click on a caption offers Add Condition into that
     * group, joined by its word: on "(21 and 22) or (24 and 25)", each caption's group gains one at its end.
     *
     * MUTATION: in `ConditionTable.chooseOffARow`, clear the selection on a caption as below the lines, and every
     * case adds to the outermost group.
     */
    @Test
    public void testInsertOnAWordLineJoinsByThatWord() throws Exception
    {
        final String twoGroups = " 1:21 1AND 1:22 0OR 1:24 1AND 1:25";

        // which caption, top to bottom; the outline after
        final Object[][] cases = {
            {0, " 1:21 1AND 1:22 0OR 1:24 1AND 1:25 0OR 0:1"},
            {1, " 1:21 1AND 1:22 1AND 1:1 0OR 1:24 1AND 1:25"},
            {2, " 1:21 1AND 1:22 0OR 1:24 1AND 1:25 1AND 1:1"},
        };

        editing(frame ->
        {
            final JTable table = showRows(frame, twoGroups);

            for (Object[] c : cases)
            {
                setRows(frame, twoGroups);

                int caption = captionLines(table).get((Integer) c[0]);
                Rectangle line = Components.onTheEventThread(() -> table.getCellRect(caption, 3, true));
                JPopupMenu menu = Mouse.rightClickAt(table,
                    new Point(line.x + line.width / 2, line.y + line.height / 2), 5000);

                assertNotNull(menu, "a right-click on caption " + c[0] + " opened no menu");
                assertEquals(offered(menu), "+route.ui.menuAddCondition", "the menu on caption " + c[0]);

                Mouse.choose(item(menu, "route.ui.menuAddCondition"));

                assertEquals(levels(frame), c[1], "Add Condition from caption " + c[0] + " of" + twoGroups);
                assertEquals(bold(frame), "[s88 #1]", "the new condition is not the selected one");
                assertTrue(problems(frame).isEmpty(),
                    "Add Condition from caption " + c[0] + " left a red word: " + levels(frame));
            }
        });
    }

    /**
     * FR-151: after Insert Condition Above or Below, Add Condition from the menu or the button, Alt+Up, Alt+Down or
     * Move Down, the keyboard is on the new or moved line's address cell, so a digit starts editing it as after one
     * click; the action itself opens no editor.
     *
     * MUTATION: in `ConditionTable.pick`, select the row alone with `setRowSelectionInterval`, and a digit edits
     * nothing.
     */
    @Test
    public void testANewOrMovedConditionIsReadyToTypeInto() throws Exception
    {
        final String three = " 0:21 0AND 0:22 0AND 0:23";
        editing(frame ->
        {
            final JTable table = showRows(frame, three);
            final JTextField elsewhere = Components.find(frame, JTextField.class,
                f -> f.isEditable() && f.isShowing());

            assertNotNull(elsewhere, "the route editor has no field to put the keyboard in");

            clickCondition(table, 2, ADDRESS, 0);

            assertEquals(digitEdits(frame, table), "line 2 column " + ADDRESS,
                "precondition: one click on line 2's address and a digit do not edit it, so the fixture's keyboard"
                + " does not reach the table");

            final Doing insert = did -> rightClickAndChoose(table, 2, "route.ui.menuInsertCondition" + did.split(" ")[2]);

            // What is done, how, and the outline row that then holds the condition it made or moved
            final Object[][] cases = {
                {"Insert Condition Above on line 2", insert, 2},
                {"Insert Condition Below on line 2", insert, 4},
                {"Add Condition below the lines", (Doing) did -> Mouse.choose(item(rightClickBelow(table),
                    "route.ui.menuAddCondition")), 6},
                {"the Add Condition button", (Doing) did -> press(frame, "route.ui.menuAddCondition"), 6},
                {"Alt+Up on line 4", (Doing) did -> altArrow(table, 4, KeyEvent.VK_UP), 2},
                {"Alt+Down on line 0", (Doing) did -> altArrow(table, 0, KeyEvent.VK_DOWN), 2},
                {"Move Down on line 2", (Doing) did -> rightClickAndChoose(table, 2, "route.ui.menuMoveDown"), 4},
            };

            for (Object[] c : cases)
            {
                String did = (String) c[0];
                int line = (Integer) c[2];

                setRows(frame, three);
                Components.run(() -> elsewhere.requestFocusInWindow());
                Components.settle();
                assertSame(Keys.focusOwnerOf(frame), elsewhere, "precondition: the keyboard is in a field");

                ((Doing) c[1]).run(did);

                assertEquals(selectedLine(table), line, did + " did not select the line: " + levels(frame));
                assertFalse(Components.onTheEventThread(table::isEditing), did + " opened an editor by itself");
                assertEquals(digitEdits(frame, table), "line " + line + " column " + ADDRESS,
                    "after " + did + " a digit does not edit the line's address: " + levels(frame));
            }
        });
    }

    private interface Doing
    {
        void run(String did) throws Exception;
    }

    /**
     * FR-151: a digit typed on a line's address replaces what the cell held, as in a spreadsheet; a double-click opens
     * the cell to change part of it.
     *
     * MUTATION: in `ConditionTable.editCellAt`, drop the `selectAll`, and the new condition becomes sensor 17.
     */
    @Test
    public void testTypingOnAnAddressReplacesIt() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            rightClickAndChoose(table, 2, "route.ui.menuInsertConditionBelow");

            asIfFocused(frame, owner -> typeADigit(owner, '7'));
            commit(table);

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:7 0AND 0:23",
                "7 typed on the new condition did not make it sensor 7");
            assertEquals(bold(frame), "[s88 #7]", "Reads as " + frame.readsAsForTest());

            clickCondition(table, 0, ADDRESS, 0, 2);

            final Component field = Components.onTheEventThread(() -> table.getEditorComponent());

            assertNotNull(field, "a double-click on line 0's address did not open it");

            typeADigit(field, '7');
            commit(table);

            assertEquals(levels(frame), " 0:217 0AND 0:22 0AND 0:7 0AND 0:23",
                "7 typed after a double-click on sensor 21 did not add to it");
        });
    }

    private static void typeADigit(final Component on, final char digit)
    {
        Components.run(() ->
        {
            long now = System.currentTimeMillis();

            on.dispatchEvent(new KeyEvent(on, KeyEvent.KEY_PRESSED, now, 0,
                KeyEvent.VK_0 + digit - '0', digit));
            on.dispatchEvent(new KeyEvent(on, KeyEvent.KEY_TYPED, now, 0,
                KeyEvent.VK_UNDEFINED, digit));
            on.dispatchEvent(new KeyEvent(on, KeyEvent.KEY_RELEASED, now + 1, 0,
                KeyEvent.VK_0 + digit - '0', digit));
        });

        Components.settle();
    }

    private static void commit(final JTable table)
    {
        Components.onTheEventThread(() -> table.isEditing() && table.getCellEditor().stopCellEditing());
    }

    /** Presses 7 where the window sends the keyboard and says which cell it began editing, then cancels the edit. */
    private static String digitEdits(final RouteEditorWindow frame, final JTable table)
    {
        asIfFocused(frame, owner -> Keys.press(owner, KeyEvent.VK_7));

        return Components.onTheEventThread(() ->
        {
            String out = table.isEditing()
                ? "line " + rowOf(table, table.getEditingRow()) + " column " + table.getEditingColumn()
                : "nothing";

            if (table.isEditing()) table.getCellEditor().cancelCellEditing();

            return out;
        });
    }

    /** Keys go where the window sends the keyboard; it answers as focus owner, as a test window rarely is one. */
    private static void asIfFocused(final RouteEditorWindow frame,
        final Consumer<Component> keys)
    {
        asIfFocusedOn(Keys.focusOwnerOf(frame), keys);
    }

    /** Keys go to this component, which answers as focus owner. */
    private static void asIfFocusedOn(final Component owner,
        final Consumer<Component> keys)
    {
        KeyboardFocusManager real = KeyboardFocusManager.getCurrentKeyboardFocusManager();

        KeyboardFocusManager.setCurrentKeyboardFocusManager(new DefaultKeyboardFocusManager()
        {
            @Override
            public Component getFocusOwner()
            {
                return owner;
            }
        });

        try
        {
            keys.accept(owner);
        }
        finally
        {
            KeyboardFocusManager.setCurrentKeyboardFocusManager(real);
        }
    }

    /**
     * On a screen with less room than the window asks for, it stands clear of the taskbar with Save and Cancel whole and
     * both tables still showing; where it fits, its size and place are left alone (OB-673).  On a narrow one the fields of
     * the top line that do not fit beside the others stand under them.
     *
     * MUTATION: drop the `setMinimumSize`, the `setSize` or the `setLocation` from `RouteEditorWindow.stayOn`, its
     * `taskbar.top` or `taskbar.left`, or its call from the constructor; or `getPreferredSize` from `TopLine`.
     */
    @Test
    public void testTheWindowStaysClearOfTheTaskbar() throws Exception
    {
        editing(frame ->
        {
            final Insets taskbar = new Insets(0, 0, 48, 0);
            final Rectangle roomy = new Rectangle(0, 0, 3000, 2000);

            final Rectangle opened = Components.onTheEventThread(() ->
            {
                frame.setLocation(20, 20);
                Rectangle was = frame.getBounds();
                stayOn(frame, roomy, taskbar);
                assertEquals(frame.getBounds(), was, "a window that fits was moved or resized");
                return was;
            });

            assertTrue(opened.height > 624, "precondition: the window is no taller than the small screen's room: " + opened);

            Components.run(() -> frame.setVisible(true));

            for (int[] size : new int[][] {{1366, 720}, {1366, 672}, {1024, 720}})
            {
                final int wide = size[0], screen = size[1];

                Components.run(() ->
                {
                    frame.setLocation(20, 200);
                    stayOn(frame, new Rectangle(0, 0, wide, screen), taskbar);
                    frame.validate();
                });

                Components.settle();

                Components.run(() ->
                {
                    Rectangle now = frame.getBounds();

                    assertTrue(now.x >= 0 && now.x + now.width <= wide, "the window is wider than the screen: " + now);
                    assertTrue(now.y >= 0 && now.y + now.height <= screen - 48, "the window reaches behind the taskbar of a "
                        + screen + " pixel screen: " + now);

                    for (String key : new String[] {"route.ui.frameSave", "route.ui.frameCancel"})
                    {
                        Component button = Components.withText(frame, I18n.t(key));
                        Rectangle at = SwingUtilities.convertRectangle(button.getParent(),
                            button.getBounds(), frame);

                        assertTrue(at.height >= button.getPreferredSize().height && at.y + at.height
                            <= now.height - frame.getInsets().bottom, key + " is cut off: " + at + " in " + now);
                    }

                    Container top = nameField(frame).getParent();

                    for (Component field : top.getComponents())
                    {
                        assertTrue(field.getX() + field.getWidth() <= top.getWidth() && field.getY() + field.getHeight()
                            <= top.getHeight(), "a field of the top line is cut off: " + field + " in " + top.getSize());
                    }

                    for (JTable table : new JTable[] {conditionTable(frame),
                        commandTable(frame)})
                    {
                        int room = SwingUtilities.getAncestorOfClass(JViewport.class, table).getHeight();

                        assertTrue(room >= table.getRowHeight(), "a table shows no whole row: " + room);
                    }
                });
            }

            // The taskbar at the top, at the left, and a screen lower than the least height
            for (Rectangle usable : new Rectangle[] {new Rectangle(0, 40, 1366, 680),
                new Rectangle(62, 0, 1304, 720), new Rectangle(0, 0, 1366, 352)})
            {
                Components.run(() ->
                {
                    frame.setLocation(0, 0);
                    stayOn(frame, new Rectangle(0, 0, 1366, usable.y + usable.height),
                        new Insets(usable.y, usable.x, 0, 0));
                    assertTrue(usable.contains(frame.getBounds()), frame.getBounds() + " is not inside " + usable);
                });
            }
        });

        final Rectangle small = new Rectangle(0, 0, 1366, 0);
        final RouteEditorWindow.Main main = overAMainWindowOn(small);

        Components.run(() ->
        {
            RouteEditorWindow asked = new RouteEditorWindow(null, null);
            small.height = asked.getHeight() - 40;
            asked.dispose();

            RouteEditorWindow built = new RouteEditorWindow(main, null, null);

            try
            {
                assertTrue(small.contains(built.getBounds()), "the window opened off its screen: " + built.getBounds()
                    + " on " + small);
            }
            finally
            {
                built.dispose();
            }
        });
    }

    /** A main window with no railway whose screen is `screen`: all the route editor asks of it as it opens. */
    private static RouteEditorWindow.Main overAMainWindowOn(Rectangle screen) throws Exception
    {
        final GraphicsConfiguration real = GraphicsEnvironment.getLocalGraphicsEnvironment()
            .getDefaultScreenDevice().getDefaultConfiguration();

        final GraphicsConfiguration there = new GraphicsConfiguration()
        {
            @Override
            public GraphicsDevice getDevice() { return real.getDevice(); }
            @Override
            public ColorModel getColorModel() { return real.getColorModel(); }
            @Override
            public ColorModel getColorModel(int transparency) { return real.getColorModel(transparency); }
            @Override
            public AffineTransform getDefaultTransform() { return real.getDefaultTransform(); }
            @Override
            public AffineTransform getNormalizingTransform() { return real.getNormalizingTransform(); }
            @Override
            public Rectangle getBounds() { return screen; }
        };

        final Frame frame = Components.onTheEventThread(() -> new Frame()
        {
            @Override
            public GraphicsConfiguration getGraphicsConfiguration() { return there; }
        });

        return (RouteEditorWindow.Main) Proxy.newProxyInstance(testRouteEditorValidation.class.getClassLoader(),
            new Class<?>[] {RouteEditorWindow.Main.class}, (proxy, method, args) -> "frame".equals(method.getName()) ? frame
            : method.getReturnType() == boolean.class ? false : null);
    }

    /**
     * FR-152: a taller window gives its extra height to the conditions; the commands keep the height they have packed.
     *
     * MUTATION: in `build`, lay the middle panel out with a plain `new GridLayout(2, 1, 0, 8)`, and the extra is
     * halved.
     */
    @Test
    public void testATallerWindowGivesTheConditionsTheRoom() throws Exception
    {
        editing(frame ->
        {
            show(frame);

            Components.settle();

            final JTable conditions = conditionTable(frame);
            final JTable commands = commandTable(frame);

            final Container room = SwingUtilities.getAncestorOfClass(JViewport.class,
                conditions);

            final int[] packed = Components.onTheEventThread(() -> new int[]{frame.getHeight(),
                commands.getParent().getHeight(), room.getHeight(),
                section(commands, conditions).getHeight(), section(conditions, commands).getHeight()});

            assertEquals(packed[3], packed[4], "at the packed size the two sections are not as tall as each other");

            // As tall as the screen allows, as maximizing does: Windows keeps a window within the screen's height.
            final int spare = Components.onTheEventThread(() ->
                frame.getGraphicsConfiguration().getBounds().height - frame.getHeight());

            assertTrue(spare >= 150, "precondition: the screen has no room for a taller window: " + spare);

            Components.run(() ->
            {
                frame.setSize(frame.getWidth(), frame.getHeight() + spare);
                frame.validate();
            });

            Components.settle();

            final int[] tall = Components.onTheEventThread(() -> new int[]{frame.getHeight(),
                commands.getParent().getHeight(), room.getHeight()});

            int grown = tall[0] - packed[0];

            assertTrue(grown >= 150, "precondition: the window did not grow: " + grown);
            assertTrue(tall[2] - packed[2] >= grown * 9 / 10, "the window grew by " + grown
                + " pixels and the conditions by only " + (tall[2] - packed[2]));
            assertTrue(tall[1] - packed[1] <= grown / 20, "the window grew by " + grown + " pixels and the commands by "
                + (tall[1] - packed[1]));
        });
    }

    /**
     * OB-396: the handle of each line the last edit changed carries an amber mark on its left, which stays until the
     * next edit.  Move Down on the first of "21 and 22 and 23" marks the two conditions that traded places, never the
     * 23, still a second and a half later; Add Condition then marks only the new one.
     *
     * MUTATION: in `ConditionTable.showChanges`, drop the `changed.add`, and no handle is marked.
     */
    @Test
    public void testAnEditShowsWhichLinesItChanged() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            assertEquals(marked(table), "[]", "precondition: a route as loaded has no line marked");

            rightClickAndChoose(table, 0, "route.ui.menuMoveDown");

            assertEquals(levels(frame), " 0:22 0AND 0:21 0AND 0:23", "precondition: Move Down on 21 swaps it with 22");
            assertEquals(marked(table), "[0, 2]", "just after Move Down the handles of 22 and 21 are not both marked");

            Thread.sleep(1500);

            assertEquals(marked(table), "[0, 2]", "1.5 seconds after Move Down the marks are gone, before any edit");

            press(frame, "route.ui.menuAddCondition");

            assertEquals(marked(table), "[6]", "after Add Condition only the new condition's handle is marked");
        });
    }

    /** The amber of the mark on a changed line's handle. */
    private static final Color AMBER = new Color(0xE0, 0xA5, 0x26);

    /** The outline rows whose handle cell, painted, shows the amber mark down its left edge. */
    private static String marked(final JTable table)
    {
        return Components.onTheEventThread(() ->
        {
            List<Integer> out = new ArrayList<>();

            for (int line = 0; line < table.getRowCount(); line++)
            {
                Component cell = table.prepareRenderer(table.getCellRenderer(line, HANDLE), line, HANDLE);
                Rectangle box = table.getCellRect(line, HANDLE, true);
                BufferedImage image = new BufferedImage(box.width, box.height,
                    BufferedImage.TYPE_INT_RGB);

                cell.setBounds(0, 0, box.width, box.height);
                cell.paint(image.getGraphics());

                if (new Color(image.getRGB(1, box.height / 2)).equals(AMBER)) out.add(rowOf(table, line));
            }

            return out.toString();
        });
    }

    /**
     * FR-147: a right-click inside a selection of several conditions keeps the selection (Insert Below then selects
     * the new line alone); outside it, it picks the line clicked.
     *
     * MUTATION: in `offerRowMenu`, always select the line clicked, and the selection of two is lost.
     */
    @Test
    public void testInsertFromAWordLineOrASelection() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23 0AND 0:24");

            selectLines(table, 2, 4);

            JPopupMenu menu = rightClickCell(table, 4, NOTHING_TO_EDIT);

            assertNotNull(menu, "a right-click inside the selection opened no menu");
            assertEquals(selectedRows(table), "[2, 4]", "a right-click inside a selection of several lines changed it");

            Mouse.choose(item(menu, "route.ui.menuInsertConditionBelow"));

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 0:1 0AND 0:24",
                "Insert Condition Below from inside the selection puts one under the line clicked");
            assertEquals(selectedRows(table), "[6]", "the new condition alone is selected");

            selectLines(table, 2, 4);

            rightClickAndChoose(table, 0, "route.ui.menuInsertConditionAbove");

            assertEquals(levels(frame), " 0:1 0AND 0:21 0AND 0:22 0AND 0:23 0AND 0:1 0AND 0:24",
                "Insert Condition Above on a line outside the selection puts one above that line");
            assertEquals(selectedLine(table), 0, "and selects it");
        });
    }

    /**
     * FR-147: an inserted condition is unsaved work: Cancel asks first, and the saved route keeps its conditions.
     *
     * MUTATION: in `stateSignature`, leave out the condition rows, and Cancel closes without asking.
     */
    @Test
    public void testAnInsertedConditionIsTypedIntoAndCancelKeepsTheSavedRoute() throws Exception
    {
        final MarklinRoute route = new MarklinRoute(null, "Saved", 4243, commands(80), 0,
            Route.s88Triggers.CLEAR_THEN_OCCUPIED, true,
            ConditionOutline.toExpression(fromLevels(" 1:21 1AND 1:22 0OR 0:23")));

        editing(route, frame ->
        {
            show(frame);

            final JTable table = conditionTable(frame);

            assertEquals(levels(frame), " 1:21 1AND 1:22 0OR 0:23", "precondition: the saved route's conditions");
            assertFalse(frame.hasUnsavedWork(), "precondition: the route opens with nothing unsaved");

            rightClickAndChoose(table, 0, "route.ui.menuInsertConditionBelow");

            clickCondition(table, 2, ADDRESS, 0, 2);

            Components.run(() ->
            {
                if (!(table.getEditorComponent() instanceof JTextField)) return;

                ((JTextField) table.getEditorComponent()).setText("7");
                table.getCellEditor().stopCellEditing();
            });

            assertEquals(levels(frame), " 1:21 1AND 1:7 1AND 1:22 0OR 0:23",
                "a double-click on the new condition's address and typing 7 did not make it sensor 7");
            assertEquals(bold(frame), "[s88 #7]", "Reads as " + frame.readsAsForTest());

            final AbstractButton cancel = Components.withText(frame, I18n.t("route.ui.frameCancel"));

            assertNotNull(cancel, "the route editor has no Cancel button");

            try (Answering answering = Answering.start(asked -> Answering.pressAt(0)))
            {
                Components.press(cancel);

                assertTrue(answering.awaitAsked(1, 10000), "Cancel after an insert closed without asking");

                Components.settle();
            }

            assertFalse(Components.onTheEventThread(frame::isDisplayable),
                "answering Yes to Cancel's question left the window open");
            assertEquals(levelsOf(ConditionOutline.of(route.getConditions())),
                " 1:21 1AND 1:22 0OR 0:23", "Cancel changed the saved route's conditions");
        });
    }

    /** "Reads as" cut to brackets, sensors and joining words, in English: "(#21 and #1) or #23". */
    private static String readsLike(RouteEditorWindow frame)
    {
        String and = I18n.t("route.ui.joinAnd");
        String or = I18n.t("route.ui.joinOr");
        String reading = plainReading(frame);

        reading = reading.substring(reading.indexOf("s88 #") < 0 ? reading.length()
            : Math.max(0, reading.lastIndexOf(':', reading.indexOf("s88 #")) + 1));

        Matcher part = Pattern.compile("\\(|\\)|#\\d+|(?<![\\w#])("
            + Pattern.quote(and) + "|" + Pattern.quote(or) + ")(?!\\w)")
            .matcher(reading);

        StringBuilder out = new StringBuilder();

        while (part.find())
        {
            String token = part.group().equals(and) ? "and" : part.group().equals(or) ? "or" : part.group();

            boolean tight = token.equals(")") || out.length() == 0 || out.charAt(out.length() - 1) == '(';

            out.append(tight ? "" : " ").append(token);
        }

        return out.toString();
    }

    private static String readsAs(RouteEditorWindow frame)
    {
        return Components.onTheEventThread(frame::readsAsForTest);
    }

    private static String plainReading(RouteEditorWindow frame)
    {
        return readsAs(frame).replaceAll("<[^>]*>", "")
            .replaceAll("\\s+", " ").trim();
    }

    /** The outline row of the selected line, or -1: the table shows no line for a joining word. */
    private static int selectedLine(final JTable table)
    {
        return Components.onTheEventThread(() -> rowOf(table, table.getSelectedRow()));
    }

    /** The outline rows of the selected conditions, as "[2, 4]". */
    private static String selectedRows(final JTable table)
    {
        return Components.onTheEventThread(() ->
        {
            List<Integer> out = new ArrayList<>();

            for (int line : table.getSelectedRows())
            {
                int row = rowOf(table, line);

                if (row >= 0) out.add(row);
            }

            return out.toString();
        });
    }

    private static void altArrow(final JTable table, int row, int arrow) throws Exception
    {
        final int line = screen(table, row);

        Components.run(() -> table.setRowSelectionInterval(line, line));

        Keys.press(table, arrow, InputEvent.ALT_DOWN_MASK);
    }

    /** The bold parts of "Reads as" other than the joining words, each cut to its sensor: "[s88 #23]". */
    private static String bold(RouteEditorWindow frame)
    {
        List<String> out = new ArrayList<>();
        Matcher bold = Pattern.compile("<b>(.*?)</b>").matcher(
            readsAs(frame));

        while (bold.find())
        {
            String text = bold.group(1).replaceAll("<[^>]*>", "").trim();

            if (text.equals(I18n.t("route.ui.joinAnd")) || text.equals(I18n.t("route.ui.joinOr"))) continue;

            Matcher sensor = Pattern.compile("s88 #\\d+").matcher(text);

            out.add(sensor.find() ? sensor.group() : text);
        }

        return out.toString();
    }

    /** An outline written as `levels` prints one: " 1:21 1AND 0:4", each condition on a sensor that is on. */
    private static List<ConditionOutline.Row> fromLevels(String levels)
    {
        List<ConditionOutline.Row> out = new ArrayList<>();

        for (String part : levels.trim().split(" "))
        {
            int depth = part.charAt(0) - '0';

            out.add(part.charAt(1) == ':'
                ? ConditionOutline.Row.condition(depth, feedback(Integer.parseInt(part.substring(2))))
                : ConditionOutline.Row.joining(depth,
                    ConditionOutline.Joiner.valueOf(part.substring(1))));
        }

        return out;
    }

    /**
     * OB-367: a setting is shown in the user's language, in the cell and in "Reads as", and stored as the word the
     * route file holds.
     *
     * MUTATION: in `greyWhatCannotBeEdited`, drop the `settingLabel` line, and the cells read "off" and "turn".
     */
    @Test
    public void testTheSettingsAreShownInTheUsersLanguage() throws Exception
    {
        editingInGerman(frame ->
        {
            aSwitchTurned(frame);

            Components.run(() -> frame.setAutoFireForTest(true));
            setRows(frame, flat(RouteCommand.RouteCommandFeedback(5, false), "OR", 6));

            String readsAs = readsAs(frame);

            assertEquals(Components.onTheEventThread(() -> frame.conditionCellForTest(0, 3).getText()), "aus",
                "the condition's setting cell in German");
            assertEquals(Components.onTheEventThread(() -> ((JLabel) frame.commandCellForTest(0, COMMAND_SETTING)).getText()),
                "abzweigend", "the command's setting cell in German");
            assertTrue(readsAs.contains(">aus<") && readsAs.contains(">ein<"), "Reads as, in German: " + readsAs);

            assertEquals(shown(frame, 0), "FEEDBACK 5 off", "stored as before");
            assertEquals(frame.commandRowForTest(0).getSetting(), "turn", "stored as before");
        });
    }

    /** Makes the first command switch 12, turned. */
    private static void aSwitchTurned(RouteEditorWindow frame)
    {
        Components.run(() ->
        {
            if (frame.commandRowCountForTest() == 0) frame.addCommandRowForTest();

            frame.setCommandKindForTest(0, CommandRow.Kind.ACCESSORY);
            frame.setCommandTargetForTest(0, "12");
            frame.setCommandSettingForTest(0, "turn");
        });
    }

    /**
     * OB-487: a new command starts with the address 0, so its address cell visibly has a value, and Save refuses 0 as
     * an address (the refusal itself is testBuildingARouteByHand's).
     *
     * MUTATION: in `CommandTable.addRow`, start the row with "" instead of "0", and the new row's address is empty.
     */
    @Test
    public void testANewCommandStartsAtAddressZero() throws Exception
    {
        editing(frame ->
        {
            Components.run(frame::addCommandRowForTest);

            int added = frame.commandRowCountForTest() - 1;

            assertEquals(frame.commandRowForTest(added).getTarget(), "0", "a new command's address");
        });
    }

    /**
     * OB-487: on an unselected switch row, the Number cell (which a switch does not use) reads --- in the disabled gray
     * on the fill of the cell beside it, and can be read.
     *
     * MUTATION: in `greyWhatCannotBeEdited`, drop the `unused` test, and the cell is empty and muted.
     */
    @Test
    public void testAnUnusedCellSaysSoInGray() throws Exception
    {
        editing(frame ->
        {
            Components.run(frame::addCommandRowForTest);
            Components.run(commandTable(frame)::clearSelection);

            final int row = frame.commandRowCountForTest() - 1;
            final Painted address = paintedCommand(frame, row, COMMAND_TARGET);
            final Painted number = paintedCommand(frame, row, COMMAND_TARGET + 1);

            assertEquals(number.text, "---", "the unused Number cell");

            Color gray = UIManager.getColor("Label.disabledForeground");

            assertEquals(number.ink, gray == null ? Color.GRAY : gray, "the unused cell is not in the disabled gray");
            assertEquals(number.fill, address.fill, "the unused cell's fill differs from the Address cell's");
            assertTrue(Contrast.between(number.ink, number.fill) >= 3.0, "the unused cell's text " + number.ink + " on "
                + number.fill + " cannot be read");
        });
    }

    /**
     * OB-487: on a selected switch row, as painted, the Number cell's --- keeps the row's own selection fill and is
     * dimmer than the Address text beside it, yet at least 3:1 on the fill, under the focused and the unfocused
     * selection colors.
     *
     * MUTATION: in `greyWhatCannotBeEdited`, put the `mutedSelection` fill back on an unused cell and the fill differs;
     * drop `out.setEnabled(true)` and the disabled label paints #808080, 1.94:1 on the focused blue.
     */
    @Test
    public void testAnUnusedCellOnASelectedRowIsDimmedAsPainted() throws Exception
    {
        editing(frame ->
        {
            Components.run(frame::addCommandRowForTest);
            show(frame);

            final JTable table = commandTable(frame);
            final int row = frame.commandRowCountForTest() - 1;
            final Color[][] pairs = {{new Color(0x2675BF), Color.WHITE}, {new Color(0xD3D3D3), Color.BLACK}};

            for (Color[] pair : pairs)
            {
                Components.run(() ->
                {
                    table.setSelectionBackground(pair[0]);
                    table.setSelectionForeground(pair[1]);
                    table.setRowSelectionInterval(row, row);
                });

                final BufferedImage image = Components.onTheEventThread(() -> pictureOf(table));
                final Rectangle address = Components.onTheEventThread(() -> table.getCellRect(row, COMMAND_TARGET, false));
                final Rectangle number = Components.onTheEventThread(() -> table.getCellRect(row, COMMAND_TARGET + 1, false));

                assertEquals(fillOf(image, address), pair[0], "the Address cell is not painted in the selection fill");
                assertEquals(fillOf(image, number), pair[0], "the unused cell is not painted in the row's selection fill");

                double text = contrastIn(image, address);
                double dashes = contrastIn(image, number);

                assertTrue(dashes >= 3.0, "the --- is " + dashes + ":1 on the selection " + pair[0]);
                assertTrue(dashes < text, "the --- is not dimmer than the row's text: " + dashes + " against " + text);
            }
        });
    }

    /** The table as it paints itself; on the event thread. */
    private static BufferedImage pictureOf(JTable table)
    {
        BufferedImage image = new BufferedImage(table.getWidth(), table.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();

        table.paint(g);
        g.dispose();

        return image;
    }

    /** The color a cell is filled with, read near its top right corner. */
    private static Color fillOf(BufferedImage image, Rectangle cell)
    {
        return new Color(image.getRGB(cell.x + cell.width - 3, cell.y + 2));
    }

    /** The best contrast any pixel inside a cell has with its fill. */
    private static double contrastIn(BufferedImage image, Rectangle cell)
    {
        double best = 1;

        for (int x = cell.x + 1; x < cell.x + cell.width - 1; x++)
        {
            for (int y = cell.y + 1; y < cell.y + cell.height - 1; y++)
            {
                best = Math.max(best, Contrast.between(new Color(image.getRGB(x, y)), fillOf(image, cell)));
            }
        }

        return best;
    }

    /**
     * OB-487: a double-click on a cell holding the starting 0 selects it, so typing 12 gives 12 and not 012.
     *
     * MUTATION: in `HandledTable.editCellAt`, drop the `"0".equals(field.getText())` test, and the cell holds 012.
     */
    @Test
    public void testADoubleClickOnTheStartingZeroSelectsIt() throws Exception
    {
        assertTwelveTypedIsTwelve(table -> new MouseEvent(table, MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 2, false),
            "the address after typing 12 into a double-clicked 0");
    }

    /** An edit of a new command's address begun by `start` and typed over with 12 leaves 12. */
    private static void assertTwelveTypedIsTwelve(Function<JTable, InputEvent> start, String message) throws Exception
    {
        editing(frame ->
        {
            Components.run(frame::addCommandRowForTest);

            final JTable table = commandTable(frame);
            final int row = frame.commandRowCountForTest() - 1;

            Components.run(() ->
            {
                table.editCellAt(row, COMMAND_TARGET, start.apply(table));
                ((JTextComponent) table.getEditorComponent()).replaceSelection("12");
                table.getCellEditor().stopCellEditing();
            });

            assertEquals(frame.commandRowForTest(row).getTarget(), "12", message);
        });
    }

    /**
     * OB-487: typing into a new row's address replaces the starting 0, so 12 gives 12 and not 012.
     *
     * MUTATION: move `editCellAt` back to `ConditionTable`, and the cell holds 012.
     */
    @Test
    public void testTypingAnAddressReplacesTheStartingZero() throws Exception
    {
        assertTwelveTypedIsTwelve(table -> new KeyEvent(table, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_1, '1'),
            "the address after typing 12 over the starting 0");
    }

    /**
     * OB-367: a command's setting dropdown offers the words in the user's language and still holds the stored words.
     *
     * MUTATION: in `chooseSetting`, drop the `setRenderer` call, and the dropdown offers "straight" and "turn".
     */
    @Test
    public void testTheSettingDropdownSpeaksTheUsersLanguage() throws Exception
    {
        editingInGerman(frame ->
        {
            aSwitchTurned(frame);
            show(frame);

            final JTable table = commandTable(frame);
            final List<String> offered = new ArrayList<>();
            final List<Object> held = new ArrayList<>();

            clickCell(table, 0, COMMAND_SETTING, 0, 1);

            Components.run(() ->
            {
                if (!(table.getEditorComponent() instanceof JComboBox)) return;

                @SuppressWarnings("unchecked")
                JComboBox<Object> box = (JComboBox<Object>) table.getEditorComponent();

                for (int i = 0; i < box.getItemCount(); i++)
                {
                    held.add(box.getItemAt(i));

                    offered.add(((JLabel) box.getRenderer().getListCellRendererComponent(new JList<>(), box.getItemAt(i), i,
                        false, false)).getText());
                }

                table.getCellEditor().cancelCellEditing();
            });

            assertEquals(held, Arrays.asList("straight", "turn"), "a click on the setting cell opened no"
                + " dropdown of the stored words");
            assertEquals(offered, Arrays.asList("gerade", "abzweigend"), "the dropdown in German");
        });
    }

    /**
     * OB-367: a direction condition reads in the user's language in "Reads as".
     *
     * MUTATION: in `shortly`, give the direction its stored word, and Reads as says "backward".
     */
    @Test
    public void testADirectionReadsInTheUsersLanguage() throws Exception
    {
        editingInGerman(frame ->
        {
            setRows(frame, flat(5, "AND", RouteCommand.RouteCommandLocomotiveDirection("Example train",
                Locomotive.locDirection.DIR_BACKWARD)));

            assertTrue(readsAs(frame).contains("Example train r\u00fcckw\u00e4rts"), "Reads as, in German: "
                + readsAs(frame));
        });
    }

    /** The condition table's address, trash and copy mark. */
    private static final int ADDRESS = 2;
    private static final int DELETE_MARK = 5;
    private static final int CONDITION_COPY = 6;

    /** Clicks the first outline row's line and Shift-clicks the last's, where a press neither edits nor moves. */
    private static void selectLines(JTable table, int first, int last) throws Exception
    {
        clickCondition(table, first, NOTHING_TO_EDIT, 0);
        clickCondition(table, last, NOTHING_TO_EDIT, InputEvent.SHIFT_DOWN_MASK);
    }

    private static void clickCondition(JTable table, int row, int column, int modifiers) throws Exception
    {
        clickCell(table, screen(table, row), column, modifiers, 1);
    }

    private static void clickCondition(JTable table, int row, int column, int modifiers, int count)
        throws Exception
    {
        clickCell(table, screen(table, row), column, modifiers, count);
    }

    /** Each line as depth and sensor, or depth and word: " 1:1 1OR 0:4". */
    private static String levels(RouteEditorWindow frame)
    {
        return levelsOf(frame.conditionRowsForTest());
    }

    private static String levelsOf(List<ConditionOutline.Row> rows)
    {
        StringBuilder out = new StringBuilder();

        for (ConditionOutline.Row row : rows)
        {
            out.append(" ").append(row.getDepth()).append(row.isJoiner() ? String.valueOf(row.getJoiner())
                : ":" + CommandRow.of(row.getCommand()).getTarget());
        }

        return out.toString();
    }

    /** A condition line's address and setting as stored, read the way the table reads them. */
    private static String shown(RouteEditorWindow frame, int line)
    {
        CommandRow row = CommandRow.of(frame.conditionRowsForTest().get(line).getCommand());

        return row.getKind() + " " + row.getTarget() + " " + row.getSetting();
    }

    /** Conditions joined by the given words at the outermost level, as the plus types them: a number is a sensor. */
    private static List<ConditionOutline.Row> flat(Object... parts)
    {
        List<ConditionOutline.Row> out = new ArrayList<>();

        for (Object part : parts)
        {
            out.add(part instanceof String
                ? ConditionOutline.Row.joining(0, ConditionOutline.Joiner.valueOf((String) part))
                : ConditionOutline.Row.condition(0, part instanceof Integer ? feedback((Integer) part)
                    : (RouteCommand) part));
        }

        return out;
    }

    private static String depths(RouteEditorWindow frame)
    {
        StringBuilder out = new StringBuilder();

        for (ConditionOutline.Row row : frame.conditionRowsForTest())
        {
            out.append(" ").append(row.getDepth())
               .append(row.isJoiner() ? String.valueOf(row.getJoiner()) : "?");
        }

        return out.toString();
    }

    /**
     * The SHAPE of the expression the outline means - "And(Or(x,x),x)"; the top node's class alone cannot tell `(A or
     * B) and C` from its defect.
     */
    private static String reads(RouteEditorWindow frame)
    {
        return shape(heldBy(frame));
    }

    /** One expression as a bracketed shape, so two trees can be compared by reading. */
    private static String shape(NodeExpression node)
    {
        if (node == null) return "(nothing)";

        if (node instanceof NodeAnd)
        {
            return "And(" + shape(((NodeAnd) node).getLeft()) + ","
                + shape(((NodeAnd) node).getRight()) + ")";
        }

        if (node instanceof NodeOr)
        {
            return "Or(" + shape(((NodeOr) node).getLeft()) + ","
                + shape(((NodeOr) node).getRight()) + ")";
        }

        if (node instanceof NodeGroup)
        {
            StringBuilder out = new StringBuilder("Group(");

            for (NodeExpression inside
                : ((NodeGroup) node).getExpressions())
            {
                out.append(shape(inside));
            }

            return out.append(")").toString();
        }

        return "x";
    }

    /**
     * The two train-at-a-sensor kinds say they are autonomy's, and the reading says which way round each is (FR-141);
     * Adam: Prefix with "Autonomy: " if so.  The labels are read from the English bundle.
     *
     * MUTATION: read a not-at command as AUTO_LOCOMOTIVE in `CommandRow.of` and the reading says "at" for both lines.
     */
    @Test
    public void testTheTrainAtASensorKindsSayAutonomyAndWhichWayRound() throws Exception
    {
        Properties english = englishBundle();

        assertEquals(english.getProperty("route.kind." + CommandRow.Kind.AUTO_LOCOMOTIVE.name()),
            "Autonomy: Train At A Sensor", "the at kind does not say it is autonomy's");

        assertEquals(english.getProperty("route.kind." + CommandRow.Kind.AUTO_LOCOMOTIVE_NOT_AT.name()),
            "Autonomy: Train Not At A Sensor", "the not-at kind does not say it is autonomy's, or not which way round");

        assertEquals(english.getProperty("route.reads.trainNotAt"), "{0} not at s88 #{1}",
            "the reading of a not-at line does not say not");

        editing(frame ->
        {
            setRows(frame, flat(RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, true), "AND",
                RouteCommand.RouteCommandAutoLocomotive("BR 212", 22, false)));

            final String text = readsAs(frame);

            assertTrue(text.contains(I18n.f("route.reads.trainAt", "BR 218", "21")),
                "\"Reads as\" does not say the first train is at its sensor: " + text);

            assertTrue(text.contains(I18n.f("route.reads.trainNotAt", "BR 212", "22")),
                "\"Reads as\" does not say the second train is NOT at its sensor: " + text);

            assertFalse(text.contains(I18n.f("route.reads.trainAt", "BR 212", "22")),
                "\"Reads as\" says the not-at train is at its sensor: " + text);

            final String kind = painted(frame, 2).text;

            assertEquals(kind, CommandRow.labelFor(CommandRow.Kind.AUTO_LOCOMOTIVE_NOT_AT),
                "the not-at line's Kind cell does not show the not-at kind");
        });
    }

    /**
     * Choosing Not At on an At line, or the other way, keeps its train and its sensor (FR-141): one condition asked
     * either way round, as Switch and Signal keep their address.
     *
     * MUTATION: drop the at-or-not-at arm in the condition table's `setValueAt` and the kind does not change.
     */
    @Test
    public void testSwitchingBetweenAtAndNotAtKeepsTheTrainAndTheSensor() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, flat(RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, true)));

            Components.run(() ->
                frame.setConditionKindForTest(0, CommandRow.Kind.AUTO_LOCOMOTIVE_NOT_AT));

            assertEquals(frame.conditionRowsForTest().get(0).getCommand(),
                RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, false),
                "choosing Not At did not make the same train and sensor a not-at condition");

            Components.run(() ->
                frame.setConditionKindForTest(0, CommandRow.Kind.AUTO_LOCOMOTIVE));

            assertEquals(frame.conditionRowsForTest().get(0).getCommand(),
                RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, true),
                "choosing At again did not turn it back");
        });
    }

    /**
     * A train-at-a-sensor line's setting says it is the sensor's address (FR-141): the cell paints it as one with a
     * tooltip, on both kinds; a sensor line's own setting is left as it was.
     *
     * MUTATION: have `ConditionTable.shownAs` hand back the value as it is and the first assertion fails.
     */
    @Test
    public void testATrainAtASensorsSettingSaysItIsTheSensorAddress() throws Exception
    {
        Properties english = englishBundle();

        assertEquals(english.getProperty("route.ui.frameSensorAddress"), "Sensor address: {0}",
            "the setting of a train-at-a-sensor line does not say it is the sensor address");

        editing(frame ->
        {
            setRows(frame, flat(RouteCommand.RouteCommandAutoLocomotive("BR 218", 21, true), "AND",
                RouteCommand.RouteCommandAutoLocomotive("BR 212", 1022, false), "AND", 5));

            final Painted at = paintedSetting(frame, 0);
            final Painted notAt = paintedSetting(frame, 2);
            final Painted sensor = paintedSetting(frame, 4);

            assertEquals(at.text, I18n.f("route.ui.frameSensorAddress", "21"),
                "the at line's setting is a bare number, not a sensor address");

            assertEquals(at.tooltip, I18n.t("route.ui.frameSensorAddressTip"),
                "the at line's setting has no tooltip saying what it is");

            assertEquals(notAt.text, I18n.f("route.ui.frameSensorAddress", "1022"),
                "the not-at line's setting is a bare number, not a sensor address");

            assertEquals(notAt.tooltip, I18n.t("route.ui.frameSensorAddressTip"),
                "the not-at line's setting has no tooltip saying what it is");

            assertEquals(sensor.text, "on", "a sensor line's own setting changed");

            assertNull(sensor.tooltip, "a sensor line's setting wears the train line's tooltip");

            assertEquals(frame.conditionRowsForTest().get(0).getCommand().getAddress(), 21,
                "painting the address changed the condition");
        });
    }

    /**
     * OB-396: only the Kind text indents with its group's depth; Name/Address starts at one x, and its text at one
     * inset, at every depth.
     *
     * MUTATION: in the Kind renderer, drop `level * INSET_LEFT`, and the kinds no longer indent.
     */
    @Test
    public void testOnlyTheKindIndentsAndTheOtherColumnsAlign() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 2:23 2AND 2:24");

            final int[][] seen = Components.onTheEventThread(() ->
            {
                int[][] out = new int[3][3];

                for (int at = 0; at < 3; at++)
                {
                    int line = screen(table, at * 2);

                    out[at][0] = ((JComponent) table.prepareRenderer(table.getCellRenderer(line, 1), line, 1))
                        .getInsets().left;
                    out[at][1] = table.getCellRect(line, ADDRESS, true).x;
                    out[at][2] = ((JComponent) table.prepareRenderer(table.getCellRenderer(line, ADDRESS),
                        line, ADDRESS)).getInsets().left;
                }

                return out;
            });

            assertTrue(seen[0][0] < seen[1][0] && seen[1][0] < seen[2][0], "the Kind text of depths 0, 1 and 2 starts"
                + " at insets " + seen[0][0] + ", " + seen[1][0] + ", " + seen[2][0] + ", not further in at each depth");

            for (int at = 1; at < 3; at++)
            {
                assertEquals(seen[at][1], seen[0][1], "Name/Address of the depth " + at + " condition starts at another x");
                assertEquals(seen[at][2], seen[0][2], "Name/Address text of the depth " + at + " condition is indented");
            }
        });
    }

    /**
     * OB-396: on a locked route, where the cells are still the 242 gray, a condition's gray Protocol cell stops inside its
     * group's outline at every depth, and nothing is painted between the innermost outline and the table's right edge.
     *
     * MUTATION: in `ConditionTable.prepareRenderer`, drop the matte border, and the gray runs out past the outline.
     */
    @Test
    public void testTheGrayOfALockedRouteStaysInsideTheOutline() throws Exception
    {
        editing(lockedWithOneCommand(), frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 2:23 2AND 2:24");

            final String wrong = Components.onTheEventThread(() ->
            {
                table.clearSelection();

                BufferedImage image = pictureOf(table);

                int gray = new Color(242, 242, 242).getRGB();
                Rectangle protocol = table.getCellRect(0, 4, true);
                int right = protocol.x + protocol.width;

                for (int at = 0; at < 4; at++)
                {
                    int line = screen(table, at * 2);
                    Rectangle cell = table.getCellRect(line, 4, true);
                    int edge = outlineRight(table, Math.min(at, 2));
                    int y = cell.y + cell.height / 2;

                    // MT-868: nor down through the gap under a line where a group ends, its bottom edge drawn there.
                    for (int below = cell.y + cell.height; below < cell.y + table.getRowHeight(line); below++)
                    {
                        if (image.getRGB(edge - 4, below) == gray)
                        {
                            return "the depth " + Math.min(at, 2) + " Protocol cell of condition " + at
                                + " is gray at y=" + below + ", under its content, which ends at "
                                + (cell.y + cell.height);
                        }
                    }

                    if (image.getRGB(edge - 4, y) != gray)
                    {
                        return "the depth " + at + " Protocol cell is not gray inside its outline";
                    }

                    for (int x = edge + 1; x < right; x++)
                    {
                        if (image.getRGB(x, y) == gray)
                        {
                            return "the depth " + at + " Protocol cell is gray at x=" + x + ", past its"
                                + " outline at " + edge;
                        }
                    }
                }

                return null;
            });

            assertNull(wrong, wrong);
        });
    }

    /** A locked route with one command: its cells are all the gray of what cannot be changed. */
    private static Route lockedWithOneCommand()
    {
        MarklinRoute route = new MarklinRoute(null, "Imported", 4242, commands(80), 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false, null);

        route.setLocked(true);

        return route;
    }

    /**
     * OB-396: a selected condition is painted in the selection's colors from Kind to Protocol only, never on its
     * handle or trash, and a caption line in the selection is never painted as selected.
     *
     * MUTATION: in `HandledTable.isCellSelected`, drop `column != HANDLE && !isMark(column) &&`, and the handle is
     * blue.
     */
    @Test
    public void testTheSelectionCoversKindToProtocolOnly() throws Exception
    {
        editing(frame ->
        {
            List<ConditionOutline.Row> outline = fromLevels(" 0:21 0AND 1:22 1OR 1:23");

            // The condition under test is a switch, which has a Protocol; the last one is a sensor, which has none
            outline.set(2, ConditionOutline.Row.condition(1,
                turned(22)));

            final JTable table = showRows(frame, outline);
            final int line = screen(table, 2);
            final int caption = captionLines(table).get(1);

            final String painted = Components.onTheEventThread(() ->
            {
                table.setRowSelectionInterval(caption, line);

                StringBuilder out = new StringBuilder();

                for (int column = 0; column < table.getColumnCount(); column++)
                {
                    Color ground = table.prepareRenderer(table.getCellRenderer(line, column), line, column)
                        .getBackground();
                    Color above = table.prepareRenderer(table.getCellRenderer(caption, column), caption, column)
                        .getBackground();

                    out.append(ground.equals(table.getSelectionBackground()) ? "S" : "-")
                       .append(above.equals(table.getSelectionBackground()) ? "S" : "-").append(' ');
                }

                return out.toString().trim();
            });

            assertEquals(painted, "-- S- S- S- S- -- --", "each column of the selected condition and of the caption"
                + " above it: S where painted as selected, from the handle to the copy mark");

            // A sensor has no Protocol: that cell reads --- on the selection fill, dimmed (OB-487)
            final int sensor = screen(table, 4);

            final String sensorRow = Components.onTheEventThread(() ->
            {
                table.setRowSelectionInterval(sensor, sensor);

                return table.prepareRenderer(table.getCellRenderer(sensor, 4), sensor, 4).getBackground()
                    .equals(table.getSelectionBackground()) ? "S" : "-";
            });

            assertEquals(sensorRow, "S", "a sensor condition's unused Protocol cell is not painted as selected");
        });
    }

    /**
     * OB-396: no line shows a joining word; each group's caption names its word, the outer "At least one must be
     * true" and the nested "All of these must be true".
     *
     * MUTATION: in `ConditionTable.captionText`, always answer `route.ui.conditionCaptionAll`, and the outer caption is
     * wrong.
     */
    @Test
    public void testNoWordHasALineAndEachCaptionNamesItsGroupsWord() throws Exception
    {
        editing(frame ->
        {
            setRows(frame, " 0:21 0OR 1:22 1AND 1:23");

            final JTable table = conditionTable(frame);

            final String shown = Components.onTheEventThread(() ->
            {
                StringBuilder out = new StringBuilder();

                for (int line = 0; line < table.getRowCount(); line++)
                {
                    out.append(" [").append(table.getValueAt(line, 1)).append(']');
                }

                return out.toString();
            });

            assertEquals(captionLines(table).size(), 2, "two groups should have two captions: " + shown);
            assertEquals((int) Components.onTheEventThread(() -> table.getRowCount()), 5,
                "the table should hold two captions and three conditions, no line for a word: " + shown);
            assertFalse(shown.contains("[" + I18n.t("route.ui.joinOr") + "]")
                || shown.contains("[" + I18n.t("route.ui.joinAnd") + "]"), "a word has a line of its own: " + shown);

            assertEquals(painted(frame, 1).text, I18n.t("route.ui.conditionCaptionAny"), "the outer group's caption");
            assertEquals(painted(frame, 3).text, I18n.t("route.ui.conditionCaptionAll"), "the nested group's caption");
        });
    }

    /**
     * OB-396: clicking a caption offers the two rules, and choosing one changes every word at that group's level and
     * no other; a group that arrived mixed is settled by it; a group of one condition keeps the choice for the next
     * condition Add Condition puts in it.
     *
     * MUTATION: in `ConditionTable.reword`, pass `ConditionOutline.Joiner.AND` for the word, and choosing "At least
     * one" changes nothing.
     */
    @Test
    public void testChoosingACaptionsRuleChangesEveryWordAtItsLevel() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 1:23 0AND 0:24");

            chooseRule(table, 0, "route.ui.conditionCaptionAny");

            assertEquals(levels(frame), " 0:21 0OR 1:22 1OR 1:23 0OR 0:24",
                "choosing At least one on the outer caption should make both of its words 'or', the nested one kept");

            setRows(frame, " 0:21 0OR 0:22 0AND 0:23");

            chooseRule(table, 0, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23", "choosing All on a mixed group");
            assertTrue(problems(frame).isEmpty(),
                "a mixed group is still flagged after its rule was chosen: " + levels(frame));

            setRows(frame, " 0:21");

            chooseRule(table, 0, "route.ui.conditionCaptionAny");

            assertEquals(captionText(table, 0), I18n.t("route.ui.conditionCaptionAny"),
                "the caption of a group of one condition did not take the rule chosen for it");

            Components.run(table::clearSelection);

            press(frame, "route.ui.menuAddCondition");

            assertEquals(levels(frame), " 0:21 0OR 0:1",
                "the rule chosen for a group of one condition is not the word the next one joins by");
        });
    }

    /**
     * FR-161: Undo takes back each edit to the conditions in turn and Redo makes them again; a new edit after an Undo
     * leaves nothing to redo, a loaded route has nothing to undo, and the buttons are grayed when idle.
     *
     * MUTATION: in `ConditionTable.showChanges`, drop the `remember(before)` call, and Undo has nothing to take back.
     * MUTATION: in `History.step`, drop the push of `now` onto the other side, and Redo has nothing to make again.
     * MUTATION: in the conditions' `setValueAt`, drop the return for a line built as it was, and Undo is offered.
     */
    @Test
    public void testUndoAndRedoWalkThroughEveryEdit() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");
            final List<String> seen = new ArrayList<>();

            assertFalse(enabled(frame, "route.ui.menuUndo"), "Undo is offered on a route just loaded");
            assertFalse(enabled(frame, "route.ui.menuRedo"), "Redo is offered on a route just loaded");

            Components.run(() ->
                table.getModel().setValueAt("21", screen(table, 0), ADDRESS));

            assertFalse(enabled(frame, "route.ui.menuUndo"), "an address committed as it was is an edit to undo");

            seen.add(levels(frame));

            selectLines(table, 2, 4);
            press(frame, "route.ui.menuGroupSelected");
            seen.add(levels(frame));

            Components.run(() ->
                table.getModel().setValueAt("31", screen(table, 0), ADDRESS));
            seen.add(levels(frame));

            clickCondition(table, 0, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuAddCondition");
            seen.add(levels(frame));

            Components.run(() -> frame.deleteConditionForTest(0));
            seen.add(levels(frame));

            clickCondition(table, 0, NOTHING_TO_EDIT, 0);
            Keys.press(table, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);
            seen.add(levels(frame));

            for (int at = 1; at < seen.size(); at++)
            {
                assertNotEquals(seen.get(at), seen.get(at - 1), "edit " + at + " changed nothing: " + seen);
            }

            assertTrue(enabled(frame, "route.ui.menuUndo"), "Undo is grayed after " + (seen.size() - 1) + " edits");

            walk(seen, true, "outline", () -> levels(frame), key -> press(frame, key), table);

            assertFalse(enabled(frame, "route.ui.menuUndo"), "Undo is offered with every edit taken back");
            assertTrue(enabled(frame, "route.ui.menuRedo"), "Redo is grayed with every edit taken back");

            walk(seen, false, "outline", () -> levels(frame), key -> press(frame, key), table);

            assertFalse(enabled(frame, "route.ui.menuRedo"), "Redo is offered with every edit made again");

            ctrl(table, KeyEvent.VK_Z);
            ctrl(table, KeyEvent.VK_Z);

            assertTrue(enabled(frame, "route.ui.menuRedo"), "Redo is grayed after two Undos");

            press(frame, "route.ui.menuAddCondition");

            assertFalse(enabled(frame, "route.ui.menuRedo"), "Redo is offered after a new edit");
            assertTrue(enabled(frame, "route.ui.menuUndo"), "Undo is grayed after a new edit");

            setRows(frame, " 0:21 0AND 0:22");

            assertFalse(enabled(frame, "route.ui.menuUndo"), "Undo is offered on a route just loaded after edits");
        });
    }

    /**
     * Undo back through every edit `seen` holds, or Redo forward through them: by the button on even steps and the key
     * on odd ones, each step leaving the state `seen` holds before (or after) that edit.
     */
    private static void walk(List<String> seen, boolean back, String what,
        Supplier<String> state, Consumer<String> button, JTable table)
        throws Exception
    {
        for (int step = 0; step < seen.size() - 1; step++)
        {
            int at = back ? seen.size() - 2 - step : step + 1;

            if (at % 2 == 0) button.accept(back ? "route.ui.menuUndo" : "route.ui.menuRedo");
            else ctrl(table, back ? KeyEvent.VK_Z : KeyEvent.VK_Y);

            assertEquals(state.get(), seen.get(at), back ? "Undo back to the " + what + " before edit " + (at + 1)
                : "Redo of edit " + at);
        }
    }

    /** Ctrl and a letter, pressed on the table as the keyboard sends it: see `support.Keys.chord`. */
    private static void ctrl(final JTable table, final int letter) throws Exception
    {
        Keys.chord(table, letter, InputEvent.CTRL_DOWN_MASK);
    }

    /**
     * MT-868: the trash inside a selection of several deletes them all as one edit; outside it deletes that line alone,
     * and with Shift or Ctrl held only selects.  The Delete key deletes the selection, but not while a cell is edited.
     *
     * MUTATION: in `HandledTable.changeSelection`, drop `|| isMark(column)`, and the press selects its line alone,
     * so the trash on 22 deletes 22 only.
     * MUTATION: in `HandledTable.deleteSelected`, return at once, and the Delete key deletes nothing.
     * MUTATION: in `actOnRowMarks`, drop the Shift-or-Ctrl return, and a Shift press on the trash deletes the range.
     */
    @Test
    public void testTheTrashAndTheDeleteKeyTakeTheWholeSelection() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23 0AND 0:24");

            selectLines(table, 0, 2);
            clickCondition(table, 2, DELETE_MARK, 0);

            assertEquals(levels(frame), " 0:23 0AND 0:24", "the trash on 22, with 21 and 22 selected");

            press(frame, "route.ui.menuUndo");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 0:24", "one Undo after the trash");

            selectLines(table, 0, 2);
            clickCondition(table, 6, DELETE_MARK, 0);

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23", "the trash on 24, outside the selection");

            selectLines(table, 0, 0);
            clickCondition(table, 4, DELETE_MARK, InputEvent.SHIFT_DOWN_MASK);
            clickCondition(table, 4, DELETE_MARK, InputEvent.CTRL_DOWN_MASK);

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23", "the trash pressed with Shift, then Ctrl");

            selectLines(table, 2, 4);
            Keys.press(table, KeyEvent.VK_DELETE);

            assertEquals(levels(frame), " 0:21", "the Delete key, with 22 and 23 selected");

            setRows(frame, " 0:21 0AND 0:22");

            selectLines(table, 0, 2);
            Components.run(() -> table.editCellAt(screen(table, 0), ADDRESS));
            Keys.press(table, KeyEvent.VK_DELETE);

            assertEquals(levels(frame), " 0:21 0AND 0:22", "the Delete key while an address is being edited");
        });
    }

    /**
     * MT-868: Ungroup lifts every nested group a selected condition is in, as one edit; a group inside another one
     * selected stays a group.
     *
     * MUTATION: in `ConditionOutline.ungroupables`, return only the first group, and of two sibling groups only the
     * first is lifted.
     * MUTATION: in `ConditionOutline.ungroupables`, add every touched group, and lifting an outer group picked by its
     * caption lifts its inner group too.
     */
    @Test
    public void testUngroupLiftsEveryGroupTheSelectionTouches() throws Exception
    {
        editing(frame ->
        {
            final String twoGroups = " 0:21 0AND 1:22 1OR 1:23 0AND 1:24 1OR 1:25";

            final JTable table = showRows(frame, twoGroups);

            selectLines(table, 2, 6);
            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 0:24 0AND 0:25",
                "Ungroup with 22, 23 and 24 selected, in two groups");

            press(frame, "route.ui.menuUndo");

            assertEquals(levels(frame), twoGroups, "one Undo after Ungroup of two groups");

            selectLines(table, 0, 4);
            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 1:24 1OR 1:25",
                "Ungroup with 21, 22 and 23 selected: 21 is in no group to lift");

            setRows(frame, " 0:21 0AND 1:22 1OR 2:23 2AND 2:24");

            selectLines(table, 2, 6);
            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 1:23 1AND 1:24",
                "Ungroup with all of (22 or (23 and 24)) selected keeps (23 and 24) a group");
        });
    }

    /**
     * MT-868: the row of actions under the conditions sits at the foot of their frame, so adding or deleting a condition
     * leaves it where it was.
     *
     * MUTATION: in `footed`, add `foot` to `framed` at `BorderLayout.NORTH`, and the row is not at the frame's foot.
     */
    @Test
    public void testTheActionsStayAtTheFootOfTheFrame() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22");
            final AbstractButton add = notOnTheCommands(frame, "route.ui.menuAddCondition");
            final Callable<int[]> where = footOf(frame, table, add);

            final int[] two = Components.onTheEventThread(where);

            assertEquals(two[1], two[2], "with two conditions, the row of actions does not end at the frame's foot");

            press(frame, "route.ui.menuAddCondition");
            press(frame, "route.ui.menuAddCondition");
            press(frame, "route.ui.menuAddCondition");

            final int[] five = Components.onTheEventThread(where);

            assertEquals(five[0], two[0], "Add Condition moved when three conditions were added");

            Components.run(() -> frame.deleteConditionForTest(0));

            assertEquals(Components.onTheEventThread(where)[0], two[0],
                "Add Condition moved when a condition was deleted");
        });
    }

    /**
     * OB-396: a new condition added to a complex one, then moved to the top: Alt+Up takes it past the group whole
     * rather than into it, the meaning the same at every step, and no further.
     *
     * MUTATION: in `ConditionOutline.plan`, skip the group-beside branch (`if (false)`), and 1 does not move past the
     * group as a whole.
     */
    @Test
    public void testANewConditionAddedToAComplexOneMovesToTheTop() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26");
            final NodeExpression meant = both(both(both(on(21),
                either(either(on(22), both(on(23), on(24))), on(25))), on(26)), on(1));

            press(frame, "route.ui.menuAddCondition");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26 0AND 0:1",
                "Add Condition with nothing selected");
            assertEquivalent(heldBy(frame), meant, null, "after Add Condition");

            final String[] steps = {
                " 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:1 0AND 0:26",
                " 0:21 0AND 0:1 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26",
                " 0:1 0AND 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26",
                " 0:1 0AND 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26"};

            for (int at = 0; at < steps.length; at++)
            {
                Keys.chord(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

                assertEquals(levels(frame), steps[at], "Alt+Up " + (at + 1) + " on the new condition");
                assertEquivalent(heldBy(frame), meant, null, "after Alt+Up " + (at + 1));
            }

            press(frame, "route.ui.menuUndo");
            press(frame, "route.ui.menuUndo");
            press(frame, "route.ui.menuUndo");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 2:23 2AND 2:24 1OR 1:25 0AND 0:26 0AND 0:1",
                "three Undos after the moves");

            final int top = Components.onTheEventThread(() ->
                table.getCellRect(screen(table, 0), 1, true).y + 2);

            // Alone: a press on a handle inside a selection of several drags them all.
            clickCondition(table, 12, NOTHING_TO_EDIT, 0);
            drag(table, 12, new Point(8, top));

            assertEquals(levels(frame), steps[2], "the new condition dragged to the gap above 21");
            assertEquivalent(heldBy(frame), meant, null, "after the drag");
        });
    }

    /**
     * OB-396: "a or b or c or d" made "(a and b) or (c and d)", both ways the editor offers; both give the same outline
     * and the same truth table, and Undo walks the second way back to where it began.
     *
     * MUTATION: in `ConditionOutline.split`, join the two parts by `word` rather than `opposite(word)`, and Split Here
     * gives "(a and b) and (c and d)".
     */
    @Test
    public void testAOrBOrCOrDBecomesTwoAndGroups() throws Exception
    {
        editing(frame ->
        {
            final String anyOfFour = " 0:21 0OR 0:22 0OR 0:23 0OR 0:24";
            final String pairs = " 1:21 1AND 1:22 0OR 1:23 1AND 1:24";
            final NodeExpression meant = either(both(on(21), on(22)), both(on(23), on(24)));

            final JTable table = showRows(frame, anyOfFour);

            selectLines(table, 0, 2);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 1, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), " 1:21 1AND 1:22 0OR 0:23 0OR 0:24", "a and b grouped, then made 'all'");

            selectLines(table, 4, 6);
            press(frame, "route.ui.menuGroupSelected");
            chooseRule(table, 2, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), pairs, "c and d grouped, then made 'all'");
            assertEquivalent(heldBy(frame), meant, null, "by Group Selected and the captions");

            setRows(frame, anyOfFour);

            chooseRule(table, 0, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 0:24", "the outer caption made 'all'");

            clickCondition(table, 4, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuSplitHere");

            assertEquals(levels(frame), pairs, "Split Here at c");
            assertEquivalent(heldBy(frame), meant, null, "by the outer caption and Split Here");

            press(frame, "route.ui.menuUndo");
            press(frame, "route.ui.menuUndo");

            assertEquals(levels(frame), anyOfFour, "two Undos after the caption and Split Here");
        });
    }

    /**
     * MT-868: Alt+Down and Alt+Up move every selected condition, together, and they stay selected; where the first
     * has nowhere to go, none moves.  A whole group selected moves past its neighbor as one, as a drag moves it, and
     * does not merge into it.
     *
     * MUTATION: in `ConditionTable.shiftChosen`, move only `chosen.first()`, and Alt+Down on 21 and 22 moves 21 alone.
     * MUTATION: in `ConditionOutline.movedTogether`, drop the return through `movedByPieces`, and the group (23 or 24)
     * merges into (21 or 22).
     */
    @Test
    public void testAltUpAndDownMoveTheWholeSelection() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23 0AND 0:24");

            selectLines(table, 0, 2);
            Keys.press(table, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 0:23 0AND 0:21 0AND 0:22 0AND 0:24", "Alt+Down on 21 and 22");
            assertEquals(selectedRows(table), "[2, 4]", "21 and 22 stay selected");

            Keys.press(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);
            Keys.press(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23 0AND 0:24",
                "Alt+Up twice on 21 and 22: back, then nowhere to go");
            assertEquals(selectedRows(table), "[0, 2]", "21 and 22 stay selected at the top");

            setRows(frame, " 1:21 1OR 1:22 0AND 1:23 1OR 1:24");

            selectLines(table, 4, 6);
            Keys.chord(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 1:23 1OR 1:24 0AND 1:21 1OR 1:22",
                "Alt+Up on the whole group (23 or 24) should move it past (21 or 22), not into it; Reads as: "
                + plainReading(frame));

            Keys.chord(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);

            assertEquals(levels(frame), " 1:23 1OR 1:24 0AND 1:21 1OR 1:22", "and at the top it goes nowhere");
        });
    }

    /**
     * OB-396: Group Selected wraps two or more conditions that are a run of one group, and not all of it, in a group
     * with the rule they already had (same truth table); grayed for one condition or a whole group.  Ctrl+G does it.
     *
     * MUTATION: in `ConditionOutline.run`, drop `|| to - from + 1 == items.size()`, and Group Selected is offered on
     * a whole group.
     * MUTATION: in `ConditionOutline.grouped`, join the wrapped items by `opposite(word)`, and "21 and (22 or 23)"
     * no longer means "21 and 22 and 23".
     */
    @Test
    public void testGroupSelectedKeepsTheMeaning() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            assertFalse(enabled(frame, "route.ui.menuGroupSelected"), "Group Selected is offered with nothing selected");

            clickCondition(table, 2, NOTHING_TO_EDIT, 0);

            assertFalse(enabled(frame, "route.ui.menuGroupSelected"), "Group Selected is offered for one condition");

            selectLines(table, 0, 4);

            assertFalse(enabled(frame, "route.ui.menuGroupSelected"), "Group Selected is offered for the whole group");

            NodeExpression before =
                heldBy(frame);

            selectLines(table, 2, 4);
            press(frame, "route.ui.menuGroupSelected");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1AND 1:23", "Group Selected on 22 and 23 of an 'and' group");
            assertEquals(selectedRows(table), "[2, 4]", "the grouped conditions stay selected");
            assertEquals(captionText(table, 1), I18n.t("route.ui.conditionCaptionAll"),
                "the new group's caption names its parent's rule");
            assertEquivalent(heldBy(frame), before,
                null, "Group Selected on 22 and 23 of 21 and 22 and 23");

            setRows(frame, " 0:21 0OR 0:22 0OR 0:23");

            final NodeExpression either =
                heldBy(frame);

            selectLines(table, 0, 2);
            Keys.press(table, KeyEvent.VK_G, InputEvent.CTRL_DOWN_MASK);

            assertEquals(levels(frame), " 1:21 1OR 1:22 0OR 0:23", "Ctrl+G on 21 and 22 of an 'or' group");
            assertEquals(captionText(table, 1), I18n.t("route.ui.conditionCaptionAny"),
                "the new group's caption names its parent's rule");
            assertEquivalent(heldBy(frame), either,
                null, "Ctrl+G on 21 and 22 of 21 or 22 or 23");

            chooseRule(table, 1, "route.ui.conditionCaptionAll");

            assertEquals(levels(frame), " 1:21 1AND 1:22 0OR 0:23", "only the caption makes it an 'and' group");
        });
    }

    /**
     * OB-396: Ungroup lifts the innermost group holding the selection into its parent, its conditions joined by the
     * parent's word; at the outermost level it is grayed.  Ctrl+Shift+G does the same.
     *
     * MUTATION: in `ConditionTable.ungroupSelected`, pass `lifted.getWord()` for the word, and the outline comes out
     * mixed.
     */
    @Test
    public void testUngroupLiftsIntoTheParentWithItsWord() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0OR 1:22 1AND 2:23 2OR 2:24 1AND 1:25");

            clickCondition(table, 0, NOTHING_TO_EDIT, 0);

            assertFalse(enabled(frame, "route.ui.menuUngroup"), "Ungroup is offered at the outermost level");

            clickCondition(table, 6, NOTHING_TO_EDIT, 0);
            press(frame, "route.ui.menuUngroup");

            assertEquals(levels(frame), " 0:21 0OR 1:22 1AND 1:23 1AND 1:24 1AND 1:25",
                "Ungroup on 24 should lift (23 or 24) into its 'and' group");
            assertEquals(selectedRows(table), "[4, 6]", "the lifted conditions are selected");

            Keys.press(table, KeyEvent.VK_G,
                InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);

            assertEquals(levels(frame), " 0:21 0OR 0:22 0OR 0:23 0OR 0:24 0OR 0:25",
                "Ctrl+Shift+G should lift the 'and' group into the outer 'or'");
            assertTrue(problems(frame).isEmpty(),
                "Ungroup left a mixed level: " + levels(frame));
        });
    }

    /**
     * OB-396: a condition dragged by its handle into a nested group's outline joins that group, taking its word; at a
     * gap that ends groups at several depths, the pointer's x picks which: at the handle the outermost, over the
     * nested outline's columns the nested group.
     *
     * MUTATION: in `ConditionTable.dropInto`, pass `ConditionOutline.Joiner.AND` for the word, and the drop into the
     * 'or' group makes it mixed.
     */
    @Test
    public void testADragIntoANestedGroupTakesItsWord() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 1:23 0AND 0:24");

            Rectangle under23 = Components.onTheEventThread(() ->
                table.getCellRect(screen(table, 4), ADDRESS, true));

            drag(table, 6, new Point(under23.x + 10, under23.y + 3));

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 1:24 1OR 1:23",
                "24 dragged above 23 should join the 'or' group, joined by 'or'");
            assertEquals(selectedRows(table), "[4]", "the dragged condition stays selected");

            setRows(frame, " 0:21 0AND 1:22 1OR 1:23");

            final Rectangle last = Components.onTheEventThread(() ->
                table.getCellRect(table.getRowCount() - 1, ADDRESS, true));

            drag(table, 0, new Point(8, last.y + last.height - 2));

            assertEquals(levels(frame), " 1:22 1OR 1:23 0AND 0:21",
                "21 dropped below the last line at the handle should land at the end of the outer group");

            setRows(frame, " 0:21 0AND 1:22 1OR 1:23");

            drag(table, 0, new Point(last.x + 10, last.y + last.height - 2));

            assertEquals(levels(frame), " 1:22 1OR 1:23 1OR 1:21",
                "21 dropped below the last line over the nested outline should land at the end of the nested group");
        });
    }

    /**
     * OB-396: a press on a handle inside a selection of several keeps them for a drag, which takes them all; let go
     * without a drag, it was a click, and the line is selected alone, so a Shift-click then reaches from it.
     *
     * MUTATION: in `HandledTable.released`, drop the `changeSelection` of the clicked line, and the click leaves all
     * three selected.
     */
    @Test
    public void testAClickOnAHandleInASelectionSelectsItsLineAlone() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            clickCondition(table, 0, HANDLE, 0);
            clickCondition(table, 4, HANDLE, InputEvent.SHIFT_DOWN_MASK);

            assertEquals(selectedRows(table), "[0, 2, 4]", "precondition: Shift-click selects 21 to 23");

            clickCondition(table, 2, HANDLE, 0);

            assertEquals(selectedRows(table), "[2]", "a click on 22's handle should select 22 alone");

            clickCondition(table, 4, HANDLE, InputEvent.SHIFT_DOWN_MASK);

            assertEquals(selectedRows(table), "[2, 4]", "Shift-click on 23 should reach from 22");

            final Rectangle last = Components.onTheEventThread(() ->
                table.getCellRect(table.getRowCount() - 1, ADDRESS, true));

            clickCondition(table, 0, HANDLE, 0);
            clickCondition(table, 2, HANDLE, InputEvent.SHIFT_DOWN_MASK);
            drag(table, 2, new Point(8, last.y + last.height - 2));

            assertEquals(levels(frame), " 0:23 0AND 0:21 0AND 0:22", "a drag from 22 inside the selection takes 21 too");
        });
    }

    /**
     * FR-162: the commands have the conditions' handles: a grip at the left of every row, no arrows; selection painted
     * on the row's cells only; a drag from a selected row moves every selected row, from outside moves its own; the
     * trash in a selection deletes it.
     *
     * MUTATION: in `CommandTable.chosenRows`, answer only `getSelectedRow()`, and the drag from 12 in the selection of
     * 12 and 13 moves 12 alone.
     */
    @Test
    public void testCommandsMoveByTheirHandles() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showCommands(frame, 11, 12, 13, 14);

            final JLabel handle = Components.onTheEventThread(() ->
                (JLabel) frame.commandCellForTest(0, HANDLE));

            assertNotNull(handle.getIcon(), "a command row has no grip in its handle");
            assertEquals(handle.getToolTipText(), I18n.t("route.ui.tooltipCommandHandle"), "the command handle's tooltip");

            selectLines(table, 1, 2);

            // Per column of a selected row: + where it holds a mark of the selection, an arrow's name where it holds one.
            String painted = Components.onTheEventThread(() ->
            {
                StringBuilder out = new StringBuilder();

                for (int column = 0; column < table.getColumnCount(); column++)
                {
                    Object value = table.getValueAt(1, column);
                    boolean arrow = RouteEditorWindow.markMoveUp().equals(value)
                        || RouteEditorWindow.markMoveDown().equals(value);

                    out.append(arrow ? value : table.isCellSelected(1, column) ? "+" : "-");
                }

                return out.toString();
            });

            assertEquals(painted, "-+++++++--", "a selected command is painted from # to Delay, never on the handle, the"
                + " trash or the copy mark, and has no arrows");

            final Rectangle last = Components.onTheEventThread(() -> table.getCellRect(3, 1, true));

            drag(table, 1, new Point(60, last.y + last.height - 2));

            assertEquals(state(frame, table), " 11 14 12 13 [2, 3]", "12 and 13, dragged from 12's handle below 14,"
                + " should land there and stay selected");

            drag(table, 0, new Point(60, last.y + 3));

            assertEquals(state(frame, table), " 14 12 11 13 [2]", "11, outside the selection, dragged above 13, should"
                + " land there alone and be selected");

            selectLines(table, 0, 1);
            clickCell(table, 1, COMMAND_TRASH, 0, 1);

            assertEquals(targets(frame), " 11 13", "the trash on 12 in the selection of 14 and 12 should delete both");
        });
    }

    /**
     * FR-162: Duplicate in the commands' menu copies every selected command directly below the last of them, as one
     * run in their order, and selects the copies; so does the copy mark on a row in the selection, and on a row
     * outside it the mark copies that row alone, directly under it.
     *
     * MUTATION: in `CommandTable.isMark`, answer `column == DELETE` alone, and the copy mark on 12 selects 12 alone, so
     * only it is copied.
     */
    @Test
    public void testDuplicateCopiesTheSelectedCommands() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showCommands(frame, 11, 12, 13, 14);

            selectLines(table, 0, 1);
            clickCondition(table, 3, NOTHING_TO_EDIT, InputEvent.CTRL_DOWN_MASK);

            assertEquals(selectedRows(table), "[0, 1, 3]", "precondition: Ctrl-click adds 14 to 11 and 12");

            rightClickAndChoose(table, 3, "route.ui.menuDuplicate");

            assertEquals(state(frame, table), " 11 12 13 14 11 12 14 [4, 5, 6]", "Duplicate on 11, 12 and 14 should"
                + " copy them below 14, in their order, and select the copies");

            clickCell(table, 5, COMMAND_COPY, 0, 1);

            assertEquals(state(frame, table), " 11 12 13 14 11 12 14 11 12 14 [7, 8, 9]", "the copy mark on 12 in the"
                + " selection should copy the selection below it");

            clickCell(table, 0, COMMAND_COPY, 0, 1);

            assertEquals(state(frame, table), " 11 11 12 13 14 11 12 14 11 12 14 [1]", "the copy mark on 11, outside"
                + " the selection, should copy 11 alone, under it");
        });
    }

    /**
     * FR-162: a right-click on a command offers Insert Command Above and Below, Move Up, Move Down, Duplicate and
     * Delete, each enabled exactly where it does something; Insert puts a new command beside the row and selects it,
     * and the moves take the selection together and leave it selected.  Below the rows it offers Add Command.
     *
     * MUTATION: in `CommandTable.canShiftChosen`, answer `!locked && !chosen.isEmpty()`, and Move Up is offered on the
     * first command.
     * MUTATION: in `offerRowMenu`, drop the divider after Duplicate, and Duplicate shares Delete's.
     */
    @Test
    public void testTheCommandMenuOffersWhatEachRowCanDo() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showCommands(frame, 11, 12, 13);

            JPopupMenu menu = rightClickBelow(table);

            assertNotNull(menu, "a right-click below the commands opened no menu");
            assertEquals(offered(menu), "+route.ui.menuAddCommand", "the menu below the commands");

            Mouse.choose(item(menu, "route.ui.menuAddCommand"));

            assertEquals(targets(frame), " 11 12 13 0", "Add Command adds one at the end");

            String first = offered(rightClickCell(table, 0, NOTHING_TO_EDIT));

            Mouse.closeMenus();

            menu = rightClickCell(table, 3, NOTHING_TO_EDIT);

            assertEquals(first + " / " + offered(menu), "+route.ui.menuInsertCommandAbove"
                + " +route.ui.menuInsertCommandBelow | -route.ui.menuMoveUp +route.ui.menuMoveDown | +route.ui.menuDuplicate"
                + " | +ui.delete / +route.ui.menuInsertCommandAbove +route.ui.menuInsertCommandBelow | +route.ui.menuMoveUp"
                + " -route.ui.menuMoveDown | +route.ui.menuDuplicate | +ui.delete", "the menus on the first command and the"
                + " last, enabled (+) or not (-), their dividers as |");

            Mouse.choose(item(menu, "ui.delete"));
            rightClickAndChoose(table, 1, "route.ui.menuInsertCommandAbove");

            assertEquals(state(frame, table), " 11 0 12 13 [1]", "Delete takes the command right-clicked; Insert"
                + " Command Above puts a new command above 12, selected");

            rightClickAndChoose(table, 2, "route.ui.menuInsertCommandBelow");
            clickCondition(table, 1, NOTHING_TO_EDIT, InputEvent.CTRL_DOWN_MASK);

            assertEquals(state(frame, table), " 11 0 12 0 13 [1, 3]", "Insert Command Below puts a new command under"
                + " 12, selected");

            rightClickAndChoose(table, 3, "ui.delete");
            selectLines(table, 1, 2);
            rightClickAndChoose(table, 2, "route.ui.menuMoveUp");

            assertEquals(state(frame, table), " 12 13 11 [0, 1]", "Delete inside the selection takes both new"
                + " commands; Move Up on 12 and 13 moves both above 11, still selected");

            menu = rightClickCell(table, 1, NOTHING_TO_EDIT);

            assertTrue(offered(menu).contains("-route.ui.menuMoveUp"), "Move Up is offered with the selection at the top: "
                + offered(menu));

            Mouse.choose(item(menu, "route.ui.menuMoveDown"));

            assertEquals(state(frame, table), " 11 12 13 [1, 2]", "Move Down on 12 and 13 should move both below 11");
        });
    }

    /**
     * FR-162: Duplicate in the conditions' menu copies the selected conditions directly below the last of them, in
     * that one's group and joined by its word, selects the copies, and Undo takes them back.  A whole group selected is
     * copied as a group, as a move takes it whole.
     *
     * MUTATION: in `ConditionOutline.duplicated`, add the copies at the end of `into`, and 21 and 22 copied land after
     * 23.
     */
    @Test
    public void testDuplicateCopiesTheSelectedConditions() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21");

            assertEquals(duplicated(frame, table, " 0:21 0AND 0:22 0AND 0:23", 0, 2) + selectedRows(table),
                " 0:21 0AND 0:22 0AND 0:21 0AND 0:22 0AND 0:23[4, 6]", "Duplicate on 21 and 22 should copy both below"
                + " 22, in order, and select the copies");

            ctrl(table, KeyEvent.VK_Z);

            assertEquals(levels(frame), " 0:21 0AND 0:22 0AND 0:23", "Undo takes the copies back");
            assertEquals(duplicated(frame, table, " 1:21 1OR 1:22 0AND 0:23", 0, 2),
                " 1:21 1OR 1:22 0AND 1:21 1OR 1:22 0AND 0:23", "the whole group (21 or 22) should be copied as a group,"
                + " below it");
            assertEquals(duplicated(frame, table, " 0:21 0AND 1:22 1OR 1:23", 2, 2), " 0:21 0AND 1:22 1OR 1:22 1OR 1:23",
                "22 should be copied into its 'or' group, under it, joined by 'or'");
        });
    }

    /**
     * FR-163: on the commands, as on the conditions, Alt+Down and Alt+Up move every selected command one place and leave
     * them selected, and none moves past the end; the Delete key removes every selected command, but not while a cell
     * is being edited, where Delete is the cell's own.
     *
     * MUTATION: in `HandledTable.listen`, drop the `alt DOWN` binding, and Alt+Down moves no command.
     * MUTATION: in `HandledTable.deleteSelected`, return at once, and the Delete key removes no command.
     */
    @Test
    public void testAltArrowsAndTheDeleteKeyActOnTheSelectedCommands() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showCommands(frame, 11, 12, 13, 14);

            selectLines(table, 1, 2);
            Keys.chord(table, KeyEvent.VK_DOWN, InputEvent.ALT_DOWN_MASK);

            assertEquals(state(frame, table), " 11 14 12 13 [2, 3]", "Alt+Down with 12 and 13 selected");

            for (int up = 0; up < 3; up++)
            {
                Keys.chord(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);
            }

            assertEquals(state(frame, table), " 12 13 11 14 [0, 1]", "Alt+Up three times: twice to the top, and"
                + " the third moves nothing");

            selectLines(table, 1, 2);
            Keys.press(table, KeyEvent.VK_DELETE);

            assertEquals(state(frame, table), " 12 14 [1]", "the Delete key with 13 and 11 selected");

            Components.run(() -> table.editCellAt(0, COMMAND_TARGET));
            Keys.press(table, KeyEvent.VK_DELETE);

            assertEquals(targets(frame), " 12 14", "the Delete key while a target is being edited");
        });
    }

    /**
     * The application's exit asks about a value typed into a cell and not yet entered, as Cancel does: answered No, the
     * exit stops.
     *
     * MUTATION: in `maySettleBeforeExit`, drop `commitOpenEdits()`, and the exit goes ahead.
     */
    @Test
    public void testTheExitAsksAboutAValueTypedAndNotEntered() throws Exception
    {
        editing(route(11, 12), frame ->
        {
            final JTable table = showCommands(frame);

            RouteEditing.typeWithoutEnter(table, 0, COMMAND_TARGET, "14");

            assertTrue(Components.onTheEventThread(table::isEditing), "precondition: the cell is still edited");

            RouteEditorWindow.discardAnswerForTest = Boolean.FALSE;

            try
            {
                assertFalse(Components.onTheEventThread(frame::maySettleBeforeExit), "the exit went ahead over"
                    + " 14 typed into a target and not entered");
            }
            finally
            {
                RouteEditorWindow.discardAnswerForTest = null;
            }

            assertEquals(targets(frame), " 14 12", "the typed target, once the exit has asked");
        });
    }

    /**
     * FR-163: in a cell edit begun from the table, as typing begins one, the table keeps the keyboard, and the Delete
     * key is the edit's: it takes the character after the caret, and no command.
     *
     * MUTATION: in `HandledTable.listen`, drop the Delete action's `isEnabled`, and 123 is committed whole.
     */
    @Test
    public void testTheDeleteKeyInAnEditBegunFromTheTableDeletesACharacter() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showCommands(frame, 11, 12);

            selectLines(table, 0, 0);
            Components.run(() ->
            {
                table.editCellAt(0, COMMAND_TARGET);

                JTextComponent field = (JTextComponent) table.getEditorComponent();

                field.setText("123");
                field.setCaretPosition(1);
            });

            asIfFocusedOn(table, owner -> Keys.press(owner, KeyEvent.VK_DELETE));
            commit(table);

            assertEquals(targets(frame), " 13 12", "the Delete key with the caret after the 1 of 123");
        });
    }

    /**
     * FR-163: Undo takes back each edit to the commands in turn (capture, typed target, add, insert, drag, moves,
     * Duplicate, copy mark, trash, Delete) and Redo makes them again.  A route opened or a target committed as it was
     * leaves nothing to undo; each table undoes its own edits only, the last hundred kept.
     *
     * MUTATION: in `CommandTable.noteEdit`, drop `history.remember(shown)`, and Undo has nothing to take back.
     * MUTATION: in `Entry.sameAs`, answer false, and a target committed as it was is offered to undo.
     * MUTATION: in `History.remember`, drop the `removeLast` past a hundred, and a hundred Undos leave one more.
     */
    @Test
    public void testUndoAndRedoWalkThroughEveryCommandEdit() throws Exception
    {
        editing(route(11, 12, 13), frame ->
        {
            final JTable table = showCommands(frame);
            final List<String> seen = new ArrayList<>();

            assertEquals(undoAndRedo(frame), "-Undo -Redo", "a route just opened");

            target(table, 0, "11");

            assertEquals(undoAndRedo(frame), "-Undo -Redo", "a target committed as it was");

            seen.add(targets(frame));

            append(frame, turned(16));
            seen.add(targets(frame));

            target(table, 0, "15");
            seen.add(targets(frame));

            pressOnTheCommands(frame, "route.ui.menuAddCommand");
            seen.add(targets(frame));

            rightClickAndChoose(table, 1, "route.ui.menuInsertCommandBelow");
            seen.add(targets(frame));

            final Rectangle last = Components.onTheEventThread(() -> table.getCellRect(5, 1, true));

            drag(table, 0, new Point(60, last.y + last.height - 2));
            seen.add(targets(frame));

            rightClickAndChoose(table, 5, "route.ui.menuMoveUp");
            seen.add(targets(frame));

            Keys.chord(table, KeyEvent.VK_UP, InputEvent.ALT_DOWN_MASK);
            seen.add(targets(frame));

            rightClickAndChoose(table, 0, "route.ui.menuDuplicate");
            seen.add(targets(frame));

            clickCell(table, 3, COMMAND_COPY, 0, 1);
            seen.add(targets(frame));

            clickCell(table, 0, COMMAND_TRASH, 0, 1);
            seen.add(targets(frame));

            rightClickAndChoose(table, 1, "ui.delete");
            seen.add(targets(frame));

            selectLines(table, 1, 1);
            Keys.press(table, KeyEvent.VK_DELETE);
            seen.add(targets(frame));

            for (int at = 1; at < seen.size(); at++)
            {
                assertNotEquals(seen.get(at), seen.get(at - 1), "edit " + at + " changed nothing: " + seen);
            }

            walk(seen, true, "commands", () -> targets(frame), key -> pressOnTheCommands(frame, key), table);

            assertEquals(undoAndRedo(frame), "-Undo +Redo", "every edit taken back");

            walk(seen, false, "commands", () -> targets(frame), key -> pressOnTheCommands(frame, key), table);

            ctrl(table, KeyEvent.VK_Z);
            target(table, 0, "17");

            assertEquals(undoAndRedo(frame), "+Undo -Redo", "a new edit after an Undo");

            final JTable conditions = conditionTable(frame);

            press(frame, "route.ui.menuAddCondition");
            ctrl(table, KeyEvent.VK_Z);

            assertEquals(targets(frame) + " " + frame.conditionCount(), seen.get(seen.size() - 2) + " 1",
                "Ctrl+Z on the commands, after a command edit and then a condition added, takes back the command edit");

            ctrl(conditions, KeyEvent.VK_Z);

            assertEquals(targets(frame) + " " + frame.conditionCount(), seen.get(seen.size() - 2) + " 0",
                "Ctrl+Z on the conditions takes back the condition only");

            for (int edit = 1; edit <= 101; edit++) target(table, 0, String.valueOf(100 + edit));

            for (int undo = 0; undo < 100; undo++) pressOnTheCommands(frame, "route.ui.menuUndo");

            assertEquals(frame.commandRowForTest(0).getTarget() + " " + undoAndRedo(frame), "101 -Undo +Redo",
                "a hundred Undos after 101 edits: back to the first, the edit before it no longer kept");
        });
    }

    /**
     * One condition reads as itself in "Reads as"; with none, the heading's line is only as tall as the heading, so the
     * table sits under it.
     *
     * MUTATION: in `readingOfTheConditions`, blank the reading below two conditions, and one condition reads as
     * nothing; in `HeadingLine.getPreferredSize`, count the reading's height while it is hidden, and the gap is back.
     */
    @Test
    public void testOneConditionReadsAsItselfAndNoneLeavesNoGap() throws Exception
    {
        editing(frame ->
        {
            final JLabel reads = readingLabel(frame);

            // The heading's line and, first in it, the heading itself
            int[] heights = Components.onTheEventThread(() -> new int[] {
                reads.getParent().getPreferredSize().height,
                reads.getParent().getComponent(0).getPreferredSize().height});

            assertFalse(Components.onTheEventThread(reads::isVisible), "with no conditions, the blank reading"
                + " still takes a line");

            assertEquals(heights[0], heights[1], "with no conditions, the heading's line is " + heights[0]
                + " pixels tall and the heading " + heights[1] + ": the table does not sit right under the heading");

            setRows(frame, flat(RouteCommand.RouteCommandFeedback(5, true)));

            assertTrue(Components.onTheEventThread(reads::isVisible), "one condition hides the reading");

            assertTrue(frame.readsAsForTest().contains("s88 #5"), "one condition does not read as itself: "
                + frame.readsAsForTest());

            show(frame);

            selectLines(conditionTable(frame), 0, 0);
            Keys.press(conditionTable(frame), KeyEvent.VK_DELETE);

            assertEquals(levels(frame), "", "precondition: the Delete key took the last condition");
            assertFalse(Components.onTheEventThread(reads::isVisible), "deleting the last condition left the"
                + " blank reading taking a line");
        });

        // A saved route with none opens with no gap either
        editing(route(11), frame ->
        {
            JLabel reads = readingLabel(frame);

            assertFalse(Components.onTheEventThread(reads::isVisible), "a saved route with no conditions"
                + " opens with the blank reading taking a line");
        });
    }

    /**
     * No checkbox in the editor takes the keyboard: Fire Automatically and Capture are clicked, not typed into.
     *
     * MUTATION: drop `enabledBox.setFocusable(false)`, and Fire Automatically takes the focus.
     */
    @Test
    public void testNoCheckBoxTakesTheKeyboard() throws Exception
    {
        editing(frame ->
        {
            List<JCheckBox> boxes = Components.all(frame, JCheckBox.class,
                null);

            assertTrue(boxes.size() >= 2, "precondition: the editor has no Fire Automatically and Capture to ask");

            List<JCheckBox> focusable = Components.all(frame,
                JCheckBox.class, JCheckBox::isFocusable);

            assertTrue(focusable.isEmpty(), "these checkboxes take the keyboard: " + focusable.stream()
                .map(JCheckBox::getText).collect(Collectors.toList()));
        });
    }

    /**
     * FR-163: under the commands, inside their frame and above Capture, a row of Add Command, a divider, Undo and Redo,
     * looking as the conditions' row does (the same icons, words, font and flat style); it stays put as commands are
     * added; Undo and Redo are grayed when there is nothing to undo or redo, and the tooltips name Ctrl+Z and Ctrl+Y.
     *
     * MUTATION: in `footed`, add `foot` to `framed` at `BorderLayout.NORTH`, and the row is not at the frame's foot.
     */
    @Test
    public void testTheCommandsActionsSitAtTheFootOfTheirFrame() throws Exception
    {
        editing(route(11, 12), frame ->
        {
            final JTable table = showCommands(frame);
            final AbstractButton add = commandButton(frame, "route.ui.menuAddCommand");
            final AbstractButton undo = commandButton(frame, "route.ui.menuUndo");
            final AbstractButton redo = commandButton(frame, "route.ui.menuRedo");
            final AbstractButton capture = commandButton(frame, "route.ui.frameCapture");

            String row = Components.onTheEventThread(() ->
            {
                StringBuilder out = new StringBuilder();

                for (Component part : add.getParent().getComponents())
                {
                    out.append(out.length() == 0 ? "" : " ")
                        .append(part instanceof AbstractButton ? ((AbstractButton) part).getText()
                        : "|");
                }

                return out.toString();
            });

            assertEquals(row, I18n.t("route.ui.menuAddCommand") + " | " + I18n.t("route.ui.menuUndo") + " "
                + I18n.t("route.ui.menuRedo"), "the row under the commands");
            assertEquals(lookOf(add) + " / " + lookOf(undo) + " / " + lookOf(redo),
                lookOf(notOnTheCommands(frame, "route.ui.menuAddCondition")) + " / "
                + lookOf(notOnTheCommands(frame, "route.ui.menuUndo")) + " / "
                + lookOf(notOnTheCommands(frame, "route.ui.menuRedo")), "the commands' row should look as the"
                + " conditions' does");
            assertEquals(undoAndRedo(frame), "-Undo -Redo", "nothing to undo or redo on a route just opened");

            String tips = Components.onTheEventThread(() -> add.getToolTipText() + " / "
                + undo.getToolTipText() + " / " + redo.getToolTipText());

            assertEquals(tips, I18n.t("route.ui.tooltipAddCommand") + " / " + I18n.t("route.ui.tooltipUndoCommands")
                + " / " + I18n.t("route.ui.tooltipRedo"), "the tooltips");
            assertTrue(tips.contains("Ctrl+Z") && tips.contains("Ctrl+Y"), "the tooltips name the keys: " + tips);

            final int[] two = Components.onTheEventThread(footOf(frame, table, add));
            final int below = Components.onTheEventThread(() ->
                SwingUtilities.convertPoint(capture, 0, 0, frame.getRootPane()).y);

            assertEquals(two[1], two[2], "with two commands, the row does not end at the foot of their frame");
            assertTrue(two[3] <= below, "the row ends at " + two[3] + ", below Capture at " + below);

            for (int more = 0; more < 3; more++) pressOnTheCommands(frame, "route.ui.menuAddCommand");

            assertEquals(targets(frame), " 11 12 0 0 0", "Add Command adds a command at the end");
            assertEquals(Components.onTheEventThread(footOf(frame, table, add))[0], two[0],
                "Add Command moved when three commands were added");
            assertTrue(frame.offersToAddCommands(), "the commands no longer offer Add Command");
            assertEquals(undoAndRedo(frame), "+Undo -Redo", "after a command was added");
        });
    }

    /**
     * Where a section's row of actions is, through one of its buttons: the button's top in the window, the row's bottom
     * and the bottom inside the frame round the table, and the row's bottom in the window.
     */
    private static Callable<int[]> footOf(final RouteEditorWindow frame,
        final JTable table, final AbstractButton button)
    {
        return () ->
        {
            Container framed = SwingUtilities.getAncestorOfClass(JScrollPane.class,
                table).getParent();
            Container row = button.getParent();

            return new int[]{SwingUtilities.convertPoint(button, 0, 0, frame.getRootPane()).y,
                SwingUtilities.convertPoint(row, 0, row.getHeight(), framed).y,
                framed.getHeight() - framed.getInsets().bottom,
                SwingUtilities.convertPoint(row, 0, row.getHeight(), frame.getRootPane()).y};
        };
    }

    /**
     * FR-163: a condition's line ends in the trash and then the copy mark, as a command's row does; the copy mark on a
     * condition outside the selection copies it alone, directly below it in its group, and on one in the selection
     * copies the selection as Duplicate does; Undo takes a copy back.
     *
     * MUTATION: in `duplicateRow`, return unless `table == commands`, and the copy mark on a condition copies nothing.
     */
    @Test
    public void testTheCopyMarkOnAConditionCopiesItOrTheSelection() throws Exception
    {
        editing(frame ->
        {
            final JTable commands = showCommands(frame, 11);

            final JTable table = showRows(frame, " 0:21 0AND 1:22 1OR 1:23");
            final int line = screen(table, 2);

            String marks = Components.onTheEventThread(() ->
            {
                StringBuilder out = new StringBuilder();

                for (JTable each : new JTable[]{commands, table})
                {
                    int row = each == table ? line : 0;
                    int columns = each.getColumnCount();

                    for (int column = columns - 2; column < columns; column++)
                    {
                        JLabel cell = (JLabel) each.prepareRenderer(
                            each.getCellRenderer(row, column), row, column);

                        out.append(" ").append(each.getValueAt(row, column)).append(cell.getIcon() != null ? "+" : "-");
                    }
                }

                return out.toString();
            });

            String trash = RouteEditorWindow.markDelete();
            String copy = RouteEditorWindow.markCopy();

            assertEquals(marks, " " + trash + "+ " + copy + "+ " + trash + "+ " + copy + "+", "the last two columns of"
                + " a command, then of a condition: the mark, + where it draws an icon");

            selectLines(table, 0, 0);
            clickCondition(table, 2, CONDITION_COPY, 0);

            assertEquals(levels(frame) + selectedRows(table), " 0:21 0AND 1:22 1OR 1:22 1OR 1:23[4]", "the copy mark on"
                + " 22, outside the selection of 21: 22 copied under it, in its 'or' group, and selected");

            ctrl(table, KeyEvent.VK_Z);

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 1:23", "Undo takes the copy back");

            setRows(frame, " 0:21 0AND 0:22 0AND 0:23");
            selectLines(table, 0, 2);
            clickCondition(table, 0, CONDITION_COPY, 0);

            assertEquals(levels(frame) + selectedRows(table), " 0:21 0AND 0:22 0AND 0:21 0AND 0:22 0AND 0:23[4, 6]",
                "the copy mark on 21 with 21 and 22 selected copies both below 22, and selects the copies");
        });
    }

    /**
     * FR-163: the route editor's Help names the commands' keys in every language, as it names the conditions': Alt with
     * the arrows, and the Undo and Redo keys the conditions' tooltips name; the commands' Undo tooltip names the same
     * key, and their handle's tooltip the Alt arrows.
     *
     * MUTATION: in messages_de.properties, drop the paragraph about the commands' keys from `route.ui.frameHelp`, and
     * the German Help names none.
     */
    @Test
    public void testTheHelpNamesTheCommandsKeys() throws Exception
    {
        StringBuilder missing = new StringBuilder();

        for (String language : new String[]{"", "_da", "_de", "_es", "_fr", "_it", "_nl", "_pl"})
        {
            Properties words = bundle(language);
            String undo = keyIn(words.getProperty("route.ui.tooltipUndo"));
            String redo = keyIn(words.getProperty("route.ui.tooltipRedo"));

            // The commands' part: from the first heading (a paragraph in capitals) to the next.
            String commands = "";
            int headings = 0;

            for (String paragraph : words.getProperty("route.ui.frameHelp").split("\n\n"))
            {
                if (paragraph.equals(paragraph.toUpperCase(Locale.ROOT)) && !paragraph.isEmpty()) headings++;
                else if (headings == 1) commands += paragraph;
            }

            String[][] asked = {{"Help", commands, "Alt+"}, {"Help", commands, undo}, {"Help", commands, redo},
                {"Undo tooltip", words.getProperty("route.ui.tooltipUndoCommands"), undo},
                {"handle tooltip", words.getProperty("route.ui.tooltipCommandHandle"), "Alt+"}};

            for (String[] ask : asked)
            {
                if (!ask[1].contains(ask[2])) missing.append(" messages").append(language).append(": ").append(ask[0])
                    .append(" lacks ").append(ask[2]).append(";");
            }
        }

        assertEquals(missing.toString(), "", "the commands' keys, named where the conditions' are");
    }

    /** The key a tooltip names in its closing brackets: "Ctrl+Z" from "Takes back ... (Ctrl+Z)." */
    private static String keyIn(String tooltip)
    {
        Matcher key = Pattern.compile("\\(([^()]+)\\)\\.?$").matcher(tooltip);

        assertTrue(key.find(), "no key in brackets at the end of " + tooltip);

        return key.group(1);
    }

    /** A saved route with a switch command at each of these addresses. */
    private static Route route(int... addresses)
    {
        return new MarklinRoute(null, "Opened", 4243, commands(addresses), 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            null);
    }

    private static List<RouteCommand> commands(int... addresses)
    {
        List<RouteCommand> out = new ArrayList<>();

        for (int address : addresses) out.add(turned(address));

        return out;
    }

    /** The command that turns the switch at an address. */
    private static RouteCommand turned(int address)
    {
        return RouteCommand.RouteCommandAccessory(address, Accessory.accessoryDecoderType.MM2, true);
    }

    private static void target(final JTable table, final int row, final String typed) throws Exception
    {
        Components.run(() -> table.getModel().setValueAt(typed, row, COMMAND_TARGET));
    }

    /** The commands' Undo and Redo, each + when it can be pressed and - when grayed: "+Undo -Redo". */
    private static String undoAndRedo(final RouteEditorWindow frame)
    {
        AbstractButton undo = commandButton(frame, "route.ui.menuUndo");
        AbstractButton redo = commandButton(frame, "route.ui.menuRedo");

        return Components.onTheEventThread(() -> (undo.isEnabled() ? "+" : "-") + "Undo "
            + (redo.isEnabled() ? "+" : "-") + "Redo");
    }

    /** What a flat button looks like: its words' font, its style, its icons' size, and whether it takes the keyboard. */
    private static String lookOf(final AbstractButton button)
    {
        return Components.onTheEventThread(() -> button.getFont() + " "
            + button.getClientProperty("JButton.buttonType") + " " + button.getIcon().getIconWidth() + "x"
            + button.getIcon().getIconHeight() + " grayed " + (button.getDisabledIcon() != null) + " focusable "
            + button.isFocusable());
    }

    /** An outline, these outline rows selected, Duplicate chosen on the last: the outline it leaves. */
    private static String duplicated(RouteEditorWindow frame, JTable table,
        String outline, int first, int last) throws Exception
    {
        setRows(frame, outline);
        selectLines(table, first, last);
        rightClickAndChoose(table, last, "route.ui.menuDuplicate");

        return levels(frame);
    }

    /** The claim in a new route's editor, disposed of after it whatever happens. */
    private static void editing(OnTheEditor claim) throws Exception
    {
        editing(null, claim);
    }

    /** The same on a route, opened as a double-click on it opens it; null for a new one. */
    private static void editing(Route route, OnTheEditor claim) throws Exception
    {
        needsADisplay();

        with(() -> new RouteEditorWindow(null, route == null ? null : route.getName(), route), claim);
    }

    /** The same with the program speaking German from after the editor opened until the claim is over. */
    private static void editingInGerman(OnTheEditor claim) throws Exception
    {
        editing(frame ->
        {
            final Locale was = I18n.getLocale();

            Components.run(() -> I18n.setLocale(Locale.GERMAN));

            try
            {
                claim.run(frame);
            }
            finally
            {
                I18n.setLocale(was);
            }
        });
    }

    /** The claim in a new editor in every language, the locale put back after. */
    private static void editingInEveryLanguage(InALanguage claim) throws Exception
    {
        final Locale was = Locale.getDefault();

        try
        {
            for (String language : LanguageFit.BUNDLED)
            {
                LanguageFit.speak(language);

                editing(frame -> claim.run(language, frame));
            }
        }
        finally
        {
            LanguageFit.speak(was);
        }
    }

    /** Sizes the window down as far as it goes, and lets it lay itself out. */
    private static void narrowed(RouteEditorWindow frame)
    {
        Components.run(() ->
        {
            frame.setSize(200, frame.getHeight());
            frame.validate();
        });

        Components.settle();
    }

    private interface InALanguage
    {
        void run(String language, RouteEditorWindow frame) throws Exception;
    }

    /** Shows the window with accessory commands at these addresses after what it holds; its command table. */
    private static JTable showCommands(RouteEditorWindow frame, int... addresses)
    {
        append(frame, commands(addresses).toArray(new RouteCommand[0]));
        show(frame);

        return commandTable(frame);
    }

    /** Each command's target in order, " 11 12" , a new one's as "_". */
    private static String targets(RouteEditorWindow frame)
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder out = new StringBuilder();

            for (int row = 0; row < frame.commandRowCountForTest(); row++)
            {
                String target = frame.commandRowForTest(row).getTarget();

                out.append(" ").append(target == null || target.isEmpty() ? "_" : target);
            }

            return out.toString();
        });
    }

    /** The commands' targets and the selected rows: " 11 12 [1]". */
    private static String state(RouteEditorWindow frame, JTable table)
    {
        return targets(frame) + " " + selectedRows(table);
    }

    private static boolean enabled(final RouteEditorWindow frame, String key)
    {
        AbstractButton button = notOnTheCommands(frame, key);

        assertNotNull(button, "the route editor has no button " + key);

        return Components.onTheEventThread(button::isEnabled);
    }

    /**
     * OB-396: in every language, packed and at the narrowest width: the heading at the left in full, the notice at the
     * section's right on its line or the line under, never over the heading; the reading on its own line above the
     * table.
     *
     * MUTATION: in `HeadingLine.doLayout`, set the notice at x 0 rather than `width - note.width`, and it is not at
     * the section's right.
     */
    @Test
    public void testTheNoticeSitsOnTheHeadingsLineAndTheReadingUnderThem() throws Exception
    {
        final List<String> wrapped = new ArrayList<>();

        editingInEveryLanguage((language, frame) ->
        {
            Components.run(() -> frame.setAutoFireForTest(false));
            showRows(frame, " 0:21 0OR 0:22");
            Components.settle();

            boolean apart = headingLine(frame, language + " at the packed width");

            if (language.equals("en")) assertFalse(apart, "in English at the packed width the notice wrapped");

            narrowed(frame);

            if (headingLine(frame, language + " at the narrowest, " + frame.getWidth() + " wide")) wrapped.add(language);

            if (!language.equals("en")) return;

            final JLabel notice = noticeLabel(frame);

            // Word by word until it cannot share the line with the heading, yet fits the line alone
            Components.run(() ->
            {
                String[] words = notice.getText().split(" ");
                int line = notice.getParent().getWidth();
                int beside = line - Components.find(frame, JLabel.class,
                    l -> I18n.t("route.ui.frameConditions").equals(l.getText())).getPreferredSize().width / 2;

                for (int word = 0; notice.getPreferredSize().width < beside; word++)
                {
                    notice.setText(notice.getText() + " " + words[word % words.length]);
                }

                frame.validate();
            });

            Components.settle();

            assertTrue(headingLine(frame, "a notice too long to share the line, at the narrowest"),
                "a notice too long to share the line did not wrap under the heading");
        });

        System.out.println("OB-396: the notice wraps under the heading at the narrowest in " + wrapped);
    }

    /**
     * Checks the heading's line of the conditions in one window.
     *
     * @return whether the notice stands under the heading rather than beside it
     */
    private static boolean headingLine(final RouteEditorWindow frame, final String where)
        throws Exception
    {
        final JTable table = conditionTable(frame);
        final JLabel reading = Components.find(frame, JLabel.class,
            l -> l.getText() != null && l.getText().equals(frame.readsAsForTest()) && l.isShowing());
        final JLabel notice = noticeLabel(frame);
        final JLabel heading = Components.find(frame, JLabel.class,
            l -> I18n.t("route.ui.frameConditions").equals(l.getText()) && l.isShowing());

        assertNotNull(reading, where + ": the reading is not showing");
        assertTrue(Components.onTheEventThread(notice::isShowing), where
            + ": the notice is not showing with Fire Automatically off");
        assertNotNull(heading, where + ": the conditions' heading is not showing");
        assertSame(notice.getParent(), heading.getParent(), where + ": the notice is not on the heading's line");

        final boolean apart = Components.onTheEventThread(() ->
            Math.abs(heading.getBounds().getCenterY() - notice.getBounds().getCenterY()) > 3);

        String problem = Components.onTheEventThread(() ->
        {
            Container line = heading.getParent();
            Rectangle head = heading.getBounds();
            Rectangle note = notice.getBounds();
            Rectangle read = SwingUtilities.convertRectangle(reading.getParent(),
                reading.getBounds(), line);
            JScrollPane scroll = (JScrollPane) SwingUtilities
                .getAncestorOfClass(JScrollPane.class, table);
            int tableTop = SwingUtilities.convertPoint(scroll, 0, 0, line).y;

            if (head.x != 0) return "the heading starts at " + head.x;
            if (head.width < heading.getPreferredSize().width) return "the heading is cut to " + head.width;
            if (head.intersects(note)) return "the notice " + note + " lies over the heading " + head;
            if (Math.abs(note.x + note.width - line.getWidth()) > 1) return "the notice ends at " + (note.x + note.width)
                + ", not at the section's right " + line.getWidth();
            if (apart && note.y < head.y + head.height) return "the notice is neither beside nor under the heading";
            if (read.y < Math.max(head.y + head.height, note.y + note.height)) return "the reading is not under them";
            if (read.y + read.height > tableTop) return "the reading runs into the table";

            return null;
        });

        assertNull(problem, where + ": " + problem);

        return apart;
    }

    /**
     * OB-396: in every language the window cannot be made narrower than its top line: sized down to 200 pixels, Name,
     * Fire Automatically, S88 and Trigger stand on one line inside it and the Trigger dropdown keeps the width its
     * longest choice asks for.
     *
     * MUTATION: in the constructor, drop `setMinimumSize`, and the window sized down cuts the dropdown off.
     */
    @Test
    public void testTheWindowIsNeverNarrowerThanItsTopLine() throws Exception
    {
        editingInEveryLanguage((language, frame) ->
        {
            show(frame);
            narrowed(frame);

            final JComboBox<?> trigger = triggerBox(frame);
            final JTextField name = nameField(frame);

            String problem = Components.onTheEventThread(() ->
            {
                Container line = trigger.getParent();
                Rectangle at = trigger.getBounds();
                int asks = trigger.getPreferredSize().width;

                if (!trigger.isShowing()) return "the dropdown is not showing";
                if (at.width < asks) return "the dropdown is " + at.width + " wide where it asks " + asks;
                if (at.x + at.width > line.getWidth()) return "the dropdown runs past the line's end";
                if (Math.abs(at.getCenterY() - name.getBounds().getCenterY()) > 2) return "the dropdown is not on the name's line";

                return null;
            });

            assertNull(problem, language + ", the window " + frame.getWidth() + " wide: " + problem);
        });
    }

    /**
     * MT-869: at the window's minimum height each table's viewport shows a whole row (the layout's own minimum shows
     * less), the minimum fits a 768-pixel screen, and the drag handle is 20% wider than its old 30 pixels in both.
     *
     * MUTATION: in the constructor, set the minimum height to `getMinimumSize().height` again, and the viewports show
     * part of a row; in `HandledTable.handleColumn`, set the three widths back to 30, and the handle claim fails.
     */
    @Test
    public void testTheWindowHasARowMoreInEachTableAndAWiderHandle() throws Exception
    {
        editing(frame ->
        {
            final JTable[] tables = {commandTable(frame), conditionTable(frame)};

            int[] seen = Components.onTheEventThread(() ->
            {
                int least = frame.getMinimumSize().height;
                int[] atMinimum = viewportsAt(frame, least, tables);

                frame.setMinimumSize(null);

                int[] atLayout = viewportsAt(frame, frame.getMinimumSize().height, tables);

                return new int[]{tables[0].getRowHeight(), atMinimum[0], atMinimum[1], atLayout[0], atLayout[1], least};
            });

            assertTrue(seen[1] >= seen[0] && seen[2] >= seen[0], "at the minimum height the tables show " + seen[1] + " and "
                + seen[2] + " pixels, under a " + seen[0] + "-pixel row");
            assertTrue(seen[3] < seen[0] || seen[4] < seen[0], "precondition: the layout's own minimum already shows a row in"
                + " each table: " + seen[3] + " and " + seen[4]);
            assertTrue(seen[5] <= 768, "the minimum height " + seen[5] + " does not fit a 768-pixel screen");

            for (JTable each : tables)
            {
                assertEquals((int) Components.onTheEventThread(()
                    -> each.getColumnModel().getColumn(HANDLE).getMaxWidth()), 36, "a handle column is not 20% wider than 30");
            }
        });
    }

    /** The visible height of each table's viewport with the window laid out at a height and its minimum width. */
    private static int[] viewportsAt(JFrame frame, int height, JTable[] tables)
    {
        frame.setSize(frame.getMinimumSize().width, height);
        frame.validate();

        int[] out = new int[tables.length];

        for (int i = 0; i < out.length; i++)
        {
            out[i] = SwingUtilities.getAncestorOfClass(JViewport.class, tables[i]).getHeight();
        }

        return out;
    }

    /**
     * OB-396: Split Here cuts the selected condition's group just above it, the two parts joined by the other rule,
     * each by truth table against an expression written here.  Grayed with nothing selected, with two, and on a group's
     * first condition; the button, Ctrl+Shift+S and the right-click menu do it.
     *
     * MUTATION: in `ConditionOutline.split`, join the two parts by `word` rather than `other`, and "21 and 22 and 23"
     * split at 23 still means "21 and 22 and 23".
     */
    @Test
    public void testSplitHereCutsTheGroupAboveTheCondition() throws Exception
    {
        editing(frame ->
        {
            final JTable table = showRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            assertFalse(enabled(frame, "route.ui.menuSplitHere"), "Split Here is offered with nothing selected");

            clickCondition(table, 0, HANDLE, 0);

            assertFalse(enabled(frame, "route.ui.menuSplitHere"), "Split Here is offered on the group's first condition");

            clickCondition(table, 2, HANDLE, 0);
            clickCondition(table, 4, HANDLE, InputEvent.SHIFT_DOWN_MASK);

            assertFalse(enabled(frame, "route.ui.menuSplitHere"), "Split Here is offered for two conditions");

            clickCondition(table, 4, HANDLE, 0);
            press(frame, "route.ui.menuSplitHere");

            assertEquals(levels(frame), " 1:21 1AND 1:22 0OR 0:23", "Split Here at 23 of 21 and 22 and 23");
            assertEquivalent(heldBy(frame), either(both(on(21), on(22)), on(23)), null, "21 and 22 and 23 split at 23");
            assertEquals(selectedRows(table), "[4]", "23 stays selected");

            setRows(frame, " 0:21 0AND 0:22 0AND 0:23");

            clickCondition(table, 2, HANDLE, 0);
            Keys.press(table, KeyEvent.VK_S,
                InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK);

            assertEquals(levels(frame), " 0:21 0OR 1:22 1AND 1:23", "Ctrl+Shift+S at 22 of 21 and 22 and 23");
            assertEquivalent(heldBy(frame), either(on(21), both(on(22), on(23))), null, "21 and 22 and 23 split at 22");

            setRows(frame, " 0:21 0OR 1:22 1AND 1:23 1AND 1:24");

            clickCondition(table, 2, HANDLE, 0);

            assertFalse(enabled(frame, "route.ui.menuSplitHere"), "Split Here is offered on a nested group's first");

            rightClickAndChoose(table, 6, "route.ui.menuSplitHere");

            assertEquals(levels(frame), " 0:21 0OR 1:22 1AND 1:23 0OR 0:24",
                "Split Here at 24 of 21 or (22 and 23 and 24) gives the 'or' its two parts");
            assertEquivalent(heldBy(frame), either(on(21), either(both(on(22), on(23)), on(24))), null,
                "21 or (22 and 23 and 24) split at 24");

            setRows(frame, " 0:21 0AND 1:22 1AND 1:23 1AND 1:24");

            clickCondition(table, 4, HANDLE, 0);
            press(frame, "route.ui.menuSplitHere");

            assertEquals(levels(frame), " 0:21 0AND 1:22 1OR 2:23 2AND 2:24",
                "Split Here at 23 of 21 and (22 and 23 and 24) keeps the group, with 'or'");
            assertEquivalent(heldBy(frame), both(on(21), either(on(22), both(on(23), on(24)))), null,
                "21 and (22 and 23 and 24) split at 23");
            assertTrue(problems(frame).isEmpty(),
                "Split Here left a mixed group: " + levels(frame));
        });
    }

    private static NodeExpression heldBy(RouteEditorWindow frame)
    {
        return ConditionOutline.toExpression(frame.conditionRowsForTest());
    }

    private static NodeExpression on(int sensor)
    {
        return new NodeRouteCommand(feedback(sensor));
    }

    private static NodeExpression both(NodeExpression left,
        NodeExpression right)
    {
        return new NodeAnd(left, right);
    }

    private static NodeExpression either(NodeExpression left,
        NodeExpression right)
    {
        return new NodeOr(left, right);
    }

    /** Locomotives and routes the practical claim adds to the model, and takes away again. */
    private static final String PRACTICAL = "OB396 practical ";

    /**
     * OB-396: every kind of condition, alone and in nine shapes up to four levels deep, is stored in a route and
     * opened in the real editor, each checked against the shape written here by hand; the deeper shapes then take
     * edits through the gestures, and every shape ends with Save and a reopen.
     *
     * MUTATION: in `ConditionOutline.grouped`, join the wrapped items by `opposite(word)`, and Group Selected on F5off
     * and S12 in shape 2 captions the new group "At least one" inside the outer "all".
     */
    @Test
    public void testPracticalConditionSetsLoadEditSaveAndReopen() throws Exception
    {
        needsADisplay();

        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;

        try
        {
            sandbox = LayoutSandbox.open();
            model = TestStation.simulatedWithWindowInDebug();
            model.setNetworkCommState(false);

            final TrainControlUI ui = (TrainControlUI) model.getGUI();

            assertNotNull(ui, "the model has no window, so Save would have nowhere to write");

            Components.settle();

            final String x = PRACTICAL + "X";
            final String y = PRACTICAL + "Y";

            assertNotNull(model.newMM2Locomotive(x, 65), "the locomotive " + x + " could not be added");
            assertNotNull(model.newMM2Locomotive(y, 66), "the locomotive " + y + " could not be added");

            final Map<String, RouteCommand> terms = practicalTerms(model, x, y);

            for (String single : new String[] {"X21n", "Y22", "F5off", "F1on", "S12", "S7turn", "G30"})
            {
                practicalShape(ui, terms, "1 " + single, single);
            }

            practicalShape(ui, terms, "2", "X21n & F5off & S12 & G30 & Y22",
                edit("Group Selected on F5off and S12", f -> f.select("F5off", "S12").press("route.ui.menuGroupSelected"),
                    "X21n & (F5off & S12) & G30 & Y22"),
                edit("At least one on the new group's caption", f -> f.rule(1, "route.ui.conditionCaptionAny"),
                    "X21n & (F5off | S12) & G30 & Y22"),
                edit("At least one on the outer caption", f -> f.rule(0, "route.ui.conditionCaptionAny"),
                    "X21n | (F5off | S12) | G30 | Y22"),
                edit("Y22 dragged to the end of the nested group", f -> f.drag("Y22", f.gapBefore("G30"), true),
                    "X21n | (F5off | S12 | Y22) | G30"),
                edit("Alt+Up on G30, past the group", f -> f.alt("G30", KeyEvent.VK_UP),
                    "X21n | G30 | (F5off | S12 | Y22)"),
                edit("Ungroup with S12 selected", f -> f.select("S12", "S12").press("route.ui.menuUngroup"),
                    "X21n | G30 | F5off | S12 | Y22"),
                edit("Delete G30", f -> f.delete("G30"), "X21n | F5off | S12 | Y22"));

            practicalShape(ui, terms, "3", "X21n & (F3off | F4off)");
            practicalShape(ui, terms, "4", "(A21 | B21) & S7turn");

            practicalShape(ui, terms, "5", "F1on & (F2off | (S3turn & R4))",
                edit("At least one on the innermost caption", f -> f.rule(2, "route.ui.conditionCaptionAny"),
                    "F1on & (F2off | (S3turn | R4))"),
                edit("Ungroup with S3turn selected", f -> f.select("S3turn", "S3turn").press("route.ui.menuUngroup"),
                    "F1on & (F2off | S3turn | R4)"),
                edit("Group Selected on F2off and S3turn", f -> f.select("F2off", "S3turn")
                    .press("route.ui.menuGroupSelected"), "F1on & ((F2off | S3turn) | R4)"),
                edit("All on the new group's caption", f -> f.rule(2, "route.ui.conditionCaptionAll"),
                    "F1on & ((F2off & S3turn) | R4)"),
                edit("Add Condition with R4 selected, set to X not at 21", f -> f.select("R4", "R4")
                    .add(CommandRow.Kind.AUTO_LOCOMOTIVE_NOT_AT, x, "21"), "F1on & ((F2off & S3turn) | R4 | X21n)"),
                edit("Alt+Up on X21n", f -> f.alt("X21n", KeyEvent.VK_UP),
                    "F1on & ((F2off & S3turn) | X21n | R4)"),
                edit("Alt+Up on X21n, past the group", f -> f.alt("X21n", KeyEvent.VK_UP),
                    "F1on & (X21n | (F2off & S3turn) | R4)"),
                edit("Alt+Up on X21n at its group's edge, with no group across it", f -> f.alt("X21n",
                    KeyEvent.VK_UP), "F1on & (X21n | (F2off & S3turn) | R4)"),
                edit("R4 dragged out to the end of the outer group", f -> f.drag("R4", f.gapAtEnd(), false),
                    "F1on & (X21n | (F2off & S3turn)) & R4"),
                edit("R4 dragged into the innermost group", f -> f.drag("R4", f.gapBefore("S3turn"), true),
                    "F1on & (X21n | (F2off & R4 & S3turn))"),
                edit("Delete S3turn", f -> f.delete("S3turn"), "F1on & (X21n | (F2off & R4))"));

            practicalShape(ui, terms, "6", "((F1on & F2on) | (F3on & F4on)) & X9n",
                edit("Alt+Down on F2on, across into the next group", f -> f.alt("F2on",
                    KeyEvent.VK_DOWN), "((F1on) | (F2on & F3on & F4on)) & X9n"),
                edit("Alt+Up on F2on, back across", f -> f.alt("F2on", KeyEvent.VK_UP),
                    "((F1on & F2on) | (F3on & F4on)) & X9n"),
                edit("All on the middle caption", f -> f.rule(1, "route.ui.conditionCaptionAll"),
                    "((F1on & F2on) & (F3on & F4on)) & X9n"),
                edit("Ungroup with F3on selected", f -> f.select("F3on", "F3on").press("route.ui.menuUngroup"),
                    "((F1on & F2on) & F3on & F4on) & X9n"),
                edit("Group Selected on F3on and F4on", f -> f.select("F3on", "F4on")
                    .press("route.ui.menuGroupSelected"), "((F1on & F2on) & (F3on & F4on)) & X9n"),
                edit("At least one on the new group's caption", f -> f.rule(3, "route.ui.conditionCaptionAny"),
                    "((F1on & F2on) & (F3on | F4on)) & X9n"),
                edit("X9n dragged to the end of the innermost first group", f -> f.drag("X9n",
                    f.gapBeforeTheCaptionOf("F3on"), true), "(F1on & F2on & X9n) & (F3on | F4on)"),
                edit("Delete F1on", f -> f.delete("F1on"), "(F2on & X9n) & (F3on | F4on)"),
                edit("Add Condition with F3on selected, set to sensor 8", f -> f.select("F3on", "F3on")
                    .add(CommandRow.Kind.FEEDBACK, "8", null), "(F2on & X9n) & (F3on | F4on | F8on)"));

            practicalShape(ui, terms, "7", "F1on | (F2on & (F3on | (S5straight & X6n)))",
                edit("At least one on the deepest caption", f -> f.rule(3, "route.ui.conditionCaptionAny"),
                    "F1on | (F2on & (F3on | (S5straight | X6n)))"),
                edit("Ungroup with X6n selected", f -> f.select("X6n", "X6n").press("route.ui.menuUngroup"),
                    "F1on | (F2on & (F3on | S5straight | X6n))"),
                edit("Alt+Down on F2on, past the group", f -> f.alt("F2on", KeyEvent.VK_DOWN),
                    "F1on | ((F3on | S5straight | X6n) & F2on)"),
                edit("F1on dragged into the deepest group", f -> f.drag("F1on", f.gapBefore("S5straight"), true),
                    "(F3on | F1on | S5straight | X6n) & F2on"),
                edit("Group Selected on F1on and S5straight", f -> f.select("F1on", "S5straight")
                    .press("route.ui.menuGroupSelected"), "(F3on | (F1on | S5straight) | X6n) & F2on"),
                edit("All on the new group's caption", f -> f.rule(2, "route.ui.conditionCaptionAll"),
                    "(F3on | (F1on & S5straight) | X6n) & F2on"),
                edit("Delete S5straight", f -> f.delete("S5straight"), "(F3on | (F1on) | X6n) & F2on"),
                edit("Add Condition with F1on selected, set to Y at 22", f -> f.select("F1on", "F1on")
                    .add(CommandRow.Kind.AUTO_LOCOMOTIVE, y, "22"), "(F3on | (F1on & Y22) | X6n) & F2on"));

            practicalShape(ui, terms, "8", "X21n & X22n & X23n & F9on");

            practicalShape(ui, terms, "10", "X21n & F5off & S12",
                edit("Group Selected on F5off and S12, kept as a group of the same rule", f -> f.select("F5off", "S12")
                    .press("route.ui.menuGroupSelected"), "X21n & (F5off & S12)"));

            practicalShape(ui, terms, "11", "X21n & F5off & S12 & G30",
                edit("Split Here at S12", f -> f.select("S12", "S12").press("route.ui.menuSplitHere"),
                    "(X21n & F5off) | (S12 & G30)"),
                edit("Split Here at F5off, inside a nested group", f -> f.select("F5off", "F5off")
                    .press("route.ui.menuSplitHere"), "X21n | F5off | (S12 & G30)"));
            practicalShape(ui, terms, "9", "F1on | F2on | (F3on & F4on) | (S12 & (A21 | B21))");
        }
        finally
        {
            Teardown.close(sandbox, model, model == null ? null : (TrainControlUI) model.getGUI());
        }
    }

    /** The conditions the practical shapes are written with, by the names they are written by. */
    private static Map<String, RouteCommand> practicalTerms(MarklinControlStation model, String x, String y)
    {
        final Map<String, RouteCommand> terms = new LinkedHashMap<>();

        for (int sensor : new int[]{21, 22, 23, 9, 6})
        {
            terms.put("X" + sensor + "n", RouteCommand.RouteCommandAutoLocomotive(x, sensor, false));
        }

        terms.put("Y22", RouteCommand.RouteCommandAutoLocomotive(y, 22, true));
        terms.put("A21", RouteCommand.RouteCommandAutoLocomotive(x, 21, true));
        terms.put("B21", RouteCommand.RouteCommandAutoLocomotive(y, 21, true));
        terms.put("S12", practicalSwitch(model, 12, Accessory.accessoryDecoderType.MM2, false));
        terms.put("S7turn", practicalSwitch(model, 7, Accessory.accessoryDecoderType.DCC, true));
        terms.put("S3turn", practicalSwitch(model, 3, Accessory.accessoryDecoderType.MM2, true));
        terms.put("S5straight", practicalSwitch(model, 5, Accessory.accessoryDecoderType.MM2, false));
        terms.put("G30", practicalSignal(model, false));
        terms.put("R4", practicalSignal(model, true));

        for (int sensor = 1; sensor <= 9; sensor++)
        {
            terms.put("F" + sensor + "on", RouteCommand.RouteCommandFeedback(sensor, true));
            terms.put("F" + sensor + "off", RouteCommand.RouteCommandFeedback(sensor, false));
        }

        return terms;
    }

    /** A switch near this address, where the layout has no signal, so the condition is shown as a switch. */
    private static RouteCommand practicalSwitch(MarklinControlStation model, int preferred,
        Accessory.accessoryDecoderType protocol, boolean turned)
    {
        return RouteCommand.RouteCommandAccessory(switchAt(model, preferred), protocol, turned);
    }

    /** The layout's first signal, on any protocol. */
    private static RouteCommand practicalSignal(MarklinControlStation model, boolean red)
    {
        for (int address = 1; address <= 320; address++)
        {
            for (Accessory.accessoryDecoderType protocol : Accessory.accessoryDecoderType.values())
            {
                Accessory at = model.getAccessoryByAddressIfPresent(address, protocol);

                if (at != null && at.isSignal()) return RouteCommand.RouteCommandAccessory(address, at.getDecoderType(), red);
            }
        }

        throw new AssertionError("precondition: the fixture layout has no signal, so no condition can be shown as one");
    }

    /** What a step of the practical claim does with the editor. */
    private interface Step
    {
        void on(Practical editor) throws Exception;
    }

    /** One edit of the practical claim: its name, how a user does it, and the shape it leaves. */
    private static final class Edit
    {
        final String did;
        final Step step;
        final String leaves;

        private Edit(String did, Step step, String leaves)
        {
            this.did = did;
            this.step = step;
            this.leaves = leaves;
        }
    }

    private static Edit edit(String did, Step step, String leaves)
    {
        return new Edit(did, step, leaves);
    }

    /**
     * One shape: stored in a route, opened, checked; each edit done and checked; saved, and the saved route checked;
     * reopened and checked again.
     */
    private static void practicalShape(TrainControlUI ui, Map<String, RouteCommand> terms, String shape, String written,
        Edit... edits) throws Exception
    {
        final String name = PRACTICAL + shape;
        final Spec loaded = Spec.of(written);
        final Spec last = edits.length == 0 ? loaded : Spec.of(edits[edits.length - 1].leaves);

        assertTrue(ui.getModel().newRoute(name, commands(80), 0, Route.s88Triggers.CLEAR_THEN_OCCUPIED, false,
            loaded.node(terms)), "precondition: the route for shape " + shape + " was not made");
        assertEquivalent(ui.getModel().getRoute(name).getConditions(), loaded.node(terms), terms,
            "precondition: the model did not store shape " + shape + " as written");

        practically(ui, name, terms, editor ->
        {
            editor.check(loaded, "shape " + shape + " (" + written + ") as opened");

            for (Edit edit : edits)
            {
                edit.step.on(editor);
                editor.check(Spec.of(edit.leaves), "shape " + shape + " after " + edit.did);
            }

            editor.save();
        });

        assertEquivalent(ui.getModel().getRoute(name).getConditions(), last.node(terms), terms,
            "shape " + shape + ": what Save wrote back to the route");

        practically(ui, name, terms, editor -> editor.check(last, "shape " + shape + " reopened after Save"));
    }

    /** Opens the editor on a stored route, as a double-click on it does, for one step. */
    private static void practically(TrainControlUI ui, String name, Map<String, RouteCommand> terms, Step step)
        throws Exception
    {
        with(() -> new RouteEditorWindow(ui, name), frame ->
        {
            show(frame);
            Components.settle();

            step.on(new Practical(frame, terms));
        });
    }

    /** A route editor on one practical shape, and the gestures the steps use. */
    private static final class Practical
    {
        final RouteEditorWindow frame;
        final JTable table;
        final Map<String, RouteCommand> terms;

        private Practical(RouteEditorWindow frame, Map<String, RouteCommand> terms)
        {
            this.frame = frame;
            this.table = conditionTable(frame);
            this.terms = terms;
        }

        int row(String term)
        {
            String key = key(terms.get(term));
            int found = -1;

            for (int at = 0; at < frame.conditionRowsForTest().size(); at++)
            {
                ConditionOutline.Row line = frame.conditionRowsForTest().get(at);

                if (!line.isJoiner() && key(line.getCommand()).equals(key))
                {
                    assertEquals(found, -1, term + " stands twice in the outline: " + names(this));

                    found = at;
                }
            }

            assertTrue(found >= 0, term + " is not in the outline: " + names(this));

            return found;
        }

        /** Clicks the first term's handle and Shift-clicks the last's: a click on a handle selects and moves nothing. */
        Practical select(String first, String last) throws Exception
        {
            selectLine(table, screen(table, row(first)));
            extendTo(table, screen(table, row(last)));

            return this;
        }

        void press(String key)
        {
            RouteEditing.press(frame, key);
        }

        void rule(int caption, String key) throws Exception
        {
            chooseRule(table, caption, key);
        }

        void alt(String term, int arrow) throws Exception
        {
            altArrow(table, row(term), arrow);
        }

        /** Selects a term alone, then Delete from its menu, which acts on the whole selection. */
        void delete(String term) throws Exception
        {
            select(term, term);
            rightClickAndChoose(table, row(term), "ui.delete");
        }

        int gapBefore(String term)
        {
            int line = screen(table, row(term));

            return Components.onTheEventThread(() -> table.getCellRect(line, 1, true).y + 2);
        }

        int gapBeforeTheCaptionOf(String term)
        {
            int line = screen(table, row(term)) - 1;

            assertTrue(captionLines(table).contains(line),
                "precondition: " + term + " does not open a group");

            return Components.onTheEventThread(() -> table.getCellRect(line, 1, true).y + 2);
        }

        int gapAtEnd()
        {
            return Components.onTheEventThread(() ->
            {
                Rectangle last = table.getCellRect(table.getRowCount() - 1, 1, true);

                return last.y + last.height - 2;
            });
        }

        /** Drags a term alone by its handle to a gap, the pointer over the nested outlines or at the handles. */
        void drag(String term, int y, boolean deep) throws Exception
        {
            int x = deep ? Components.onTheEventThread(() -> table.getCellRect(0, ADDRESS, true).x + 10) : 8;

            // Alone: a press on a handle inside a selection of several drags them all.
            select(term, term);

            RouteEditing.drag(table, row(term), new Point(x, y));
        }

        /** Add Condition, then the new condition's kind, address and setting set as their cells set them. */
        void add(CommandRow.Kind kind, String target, String setting) throws Exception
        {
            press("route.ui.menuAddCondition");

            final int row = selectedLine(table);

            assertTrue(row >= 0, "Add Condition selected no condition");

            Components.run(() ->
            {
                frame.setConditionKindForTest(row, kind);

                int line = screen(table, row);

                table.getModel().setValueAt(target, line, ADDRESS);
                if (setting != null) table.getModel().setValueAt(setting, line, CONDITION_SETTING);
            });
        }

        void save()
        {
            assertEquals(Components.onTheEventThread(() -> frame.problemsForTest()).toString(), "[]",
                "Save would refuse the route");

            RouteEditing.press(frame, "route.ui.frameSave");

            assertTrue(Components.waitFor(() -> !Components.onTheEventThread(frame::isDisplayable),
                10000), "Save did not close the editor");
        }

        /**
         * What the editor holds and shows, against a shape written by hand: its captions, the expression and the
         * reading, nothing flagged, the conditions, and the outlines drawn round each condition.
         */
        void check(Spec expected, String did)
        {
            List<ConditionOutline.Row> rows = frame.conditionRowsForTest();

            List<Boolean> words = new ArrayList<>();

            expected.captions(words);

            List<Integer> captions = captionLines(table);
            int conditions = 0;

            for (ConditionOutline.Row line : rows) if (!line.isJoiner()) conditions++;

            assertEquals(captions.size(), words.size(), did + ": one caption per group: " + names(this));
            assertEquals((int) Components.onTheEventThread(() -> table.getRowCount()), captions.size()
                + conditions, did + ": a line other than a caption or a condition: " + names(this));

            for (int at = 0; at < words.size(); at++)
            {
                if (words.get(at) == null) continue;

                assertEquals(captionText(table, at), I18n.t(words.get(at) ? "route.ui.conditionCaptionAny"
                    : "route.ui.conditionCaptionAll"), did + ": caption " + at + ": " + names(this));
            }

            assertEquivalent(ConditionOutline.toExpression(rows), expected.node(terms), terms,
                did + ": the outline the editor holds, " + names(this));

            assertEquals(skeleton(readsAs(frame)),
                expected.terms().isEmpty() ? "" : expected.skeleton(), did + ": the reading's brackets and words");

            assertTrue(ConditionOutline.problems(rows).isEmpty(), did + ": flagged: "
                + names(this));

            List<String> held = new ArrayList<>(names(this));
            List<String> meant = new ArrayList<>(expected.terms());

            Collections.sort(held);
            Collections.sort(meant);

            assertEquals(held, meant, did + ": the conditions");

            Map<String, Integer> depth = new HashMap<>();

            expected.depths(1, depth);

            for (String term : expected.terms())
            {
                assertEquals(outlinesRound(table, screen(table, row(term))), (int) depth.get(term),
                    did + ": the outlines drawn round " + term);
            }
        }
    }

    private static List<String> names(Practical editor)
    {
        List<String> out = new ArrayList<>();

        for (ConditionOutline.Row line : editor.frame.conditionRowsForTest())
        {
            if (line.isJoiner()) continue;

            String found = "?" + key(line.getCommand());

            for (Map.Entry<String, RouteCommand> each : editor.terms.entrySet())
            {
                if (key(each.getValue()).equals(key(line.getCommand()))) found = each.getKey();
            }

            out.add(found);
        }

        return out;
    }

    private static String key(RouteCommand command)
    {
        return command.toLine(null).trim();
    }

    /**
     * How many group outlines are drawn round a condition line: the outline's color crossed, left to right, through
     * the middle of its Kind cell up to the text, in the table as painted.
     */
    private static int outlinesRound(final JTable table, final int line)
    {
        return Components.onTheEventThread(() ->
        {
            // Painted unselected: the edge of a selected line's fill blends into colors near the outline's.
            ListSelectionModel selection = table.getSelectionModel();
            int[] selected = table.getSelectedRows();
            int anchor = selection.getAnchorSelectionIndex();
            int lead = selection.getLeadSelectionIndex();

            selection.clearSelection();

            BufferedImage image = pictureOf(table);

            for (int each : selected) selection.addSelectionInterval(each, each);

            selection.setAnchorSelectionIndex(anchor);
            if (selection instanceof DefaultListSelectionModel) ((DefaultListSelectionModel) selection).moveLeadSelectionIndex(lead);

            Rectangle kind = table.getCellRect(line, 1, true);
            int y = kind.y + kind.height / 2;
            int crossed = 0;
            boolean on = false;

            for (int x = kind.x; x < kind.x + 80 && x < image.getWidth(); x++)
            {
                Color seen = new Color(image.getRGB(x, y));
                boolean outline = Math.abs(seen.getRed() - 0x9D) <= 30 && Math.abs(seen.getGreen() - 0xB8) <= 30
                    && Math.abs(seen.getBlue() - 0xD9) <= 30;

                if (outline && !on) crossed++;

                on = outline;
            }

            return crossed;
        });
    }

    /** The reading as brackets and words, each condition an x: "x and (x or x)". */
    private static String skeleton(String reading)
    {
        String and = I18n.t("route.ui.joinAnd");
        String or = I18n.t("route.ui.joinOr");
        String marked = reading.replace("<b>" + and + "</b>", " \u0001 ").replace("<b>" + or + "</b>", " \u0002 ")
            .replaceAll("<[^>]*>", "");
        int colon = marked.indexOf(':');

        if (colon >= 0) marked = marked.substring(colon + 1);

        StringBuilder out = new StringBuilder();
        boolean inTerm = false;

        for (char c : marked.toCharArray())
        {
            String token = c == '(' ? "(" : c == ')' ? ")" : c == '\u0001' ? and : c == '\u0002' ? or : null;

            if (token != null)
            {
                inTerm = false;
                out.append(token.equals(")") || out.length() == 0 || out.charAt(out.length() - 1) == '(' ? "" : " ")
                    .append(token);
            }
            else if (!Character.isWhitespace(c) && !inTerm)
            {
                inTerm = true;
                out.append(out.length() == 0 || out.charAt(out.length() - 1) == '(' ? "" : " ").append('x');
            }
        }

        return out.toString().trim();
    }

    /** Two expressions over the same conditions agree for every combination of the conditions being true. */
    private static void assertEquivalent(NodeExpression held,
        NodeExpression meant, Map<String, RouteCommand> terms, String what)
    {
        List<String> keys = new ArrayList<>();

        collect(held, keys);
        collect(meant, keys);

        assertTrue(keys.size() <= 12, what + ": too many conditions for a truth table: " + keys);

        for (int truth = 0; truth < 1 << keys.size(); truth++)
        {
            Set<String> on = new HashSet<>();

            for (int at = 0; at < keys.size(); at++) if ((truth >> at & 1) != 0) on.add(keys.get(at));

            if (truthOf(held, on) != truthOf(meant, on))
            {
                fail(what + " is not equivalent to what was meant: with " + on + " true it reads " + truthOf(held, on)
                    + ", meant " + truthOf(meant, on) + ".  Held: " + shape(held));
            }
        }
    }

    private static void collect(NodeExpression node, List<String> into)
    {
        if (node instanceof NodeRouteCommand)
        {
            String key = key(((NodeRouteCommand) node).getRouteCommand());

            if (!into.contains(key)) into.add(key);
        }
        else if (node instanceof NodeAnd)
        {
            collect(((NodeAnd) node).getLeft(), into);
            collect(((NodeAnd) node).getRight(), into);
        }
        else if (node instanceof NodeOr)
        {
            collect(((NodeOr) node).getLeft(), into);
            collect(((NodeOr) node).getRight(), into);
        }
        else if (node instanceof NodeGroup)
        {
            for (NodeExpression inside : ((NodeGroup) node).getExpressions())
            {
                collect(inside, into);
            }
        }
    }

    /** An expression's truth with these conditions true and the rest false; a group holds when all of it does. */
    private static boolean truthOf(NodeExpression node, Set<String> on)
    {
        if (node == null) return true;

        if (node instanceof NodeRouteCommand)
        {
            return on.contains(key(((NodeRouteCommand) node).getRouteCommand()));
        }

        if (node instanceof NodeAnd)
        {
            return truthOf(((NodeAnd) node).getLeft(), on)
                && truthOf(((NodeAnd) node).getRight(), on);
        }

        if (node instanceof NodeOr)
        {
            return truthOf(((NodeOr) node).getLeft(), on)
                || truthOf(((NodeOr) node).getRight(), on);
        }

        for (NodeExpression inside : ((NodeGroup) node).getExpressions())
        {
            if (!truthOf(inside, on)) return false;
        }

        return true;
    }

    /**
     * A condition written by hand: "X21n & (F3off | F4off)", a term the name of a condition, `&` and `|` the words,
     * brackets a group.  A level takes one word; "(F1on)" is a group of one.
     */
    private static final class Spec
    {
        final String term;
        final List<Spec> items = new ArrayList<>();
        Boolean or;

        private Spec(String term)
        {
            this.term = term;
        }

        static Spec of(String text)
        {
            List<String> tokens = new ArrayList<>();
            Matcher token = Pattern.compile("[()&|]|[A-Za-z0-9]+").matcher(text);

            while (token.find()) tokens.add(token.group());

            int[] at = {0};
            Spec out = level(tokens, at);

            assertEquals(at[0], tokens.size(), "a hand-written shape has an unmatched bracket: " + text);

            return out;
        }

        private static Spec level(List<String> tokens, int[] at)
        {
            Spec group = new Spec(null);

            while (at[0] < tokens.size() && !tokens.get(at[0]).equals(")"))
            {
                String next = tokens.get(at[0]++);

                if (next.equals("&") || next.equals("|"))
                {
                    boolean or = next.equals("|");

                    assertTrue(group.or == null || group.or == or, "a hand-written level mixes its words");

                    group.or = or;
                }
                else if (next.equals("("))
                {
                    group.items.add(level(tokens, at));
                    at[0]++;
                }
                else
                {
                    group.items.add(new Spec(next));
                }
            }

            return group;
        }

        /** The expression as a stored route holds it: a bracket is a NodeGroup round the words inside it. */
        NodeExpression node(Map<String, RouteCommand> terms)
        {
            return node(terms, false);
        }

        private NodeExpression node(Map<String, RouteCommand> terms, boolean bracket)
        {
            if (term != null)
            {
                assertNotNull(terms.get(term), "no condition is called " + term);

                return new NodeRouteCommand(terms.get(term));
            }

            NodeExpression out = null;

            for (Spec item : items)
            {
                NodeExpression next = item.node(terms, true);

                out = out == null ? next : Boolean.TRUE.equals(or) ? new NodeOr(out, next)
                    : new NodeAnd(out, next);
            }

            return bracket ? new NodeGroup(new ArrayList<>(
                Collections.singletonList(out))) : out;
        }

        /** Each group's word, outermost first and in order; null for a group of one, which has none to show. */
        void captions(List<Boolean> into)
        {
            if (term != null) return;

            into.add(items.size() < 2 ? null : or);

            for (Spec item : items) item.captions(into);
        }

        List<String> terms()
        {
            List<String> out = new ArrayList<>();

            if (term != null) out.add(term);

            for (Spec item : items) out.addAll(item.terms());

            return out;
        }

        /** How many groups stand round each term, the outermost included. */
        void depths(int depth, Map<String, Integer> into)
        {
            for (Spec item : items)
            {
                if (item.term != null) into.put(item.term, depth);
                else item.depths(depth + 1, into);
            }
        }

        /** As the reading writes it: each condition an x, each nested group in brackets. */
        String skeleton()
        {
            StringBuilder out = new StringBuilder();

            for (Spec item : items)
            {
                if (out.length() > 0) out.append(' ').append(I18n.t(Boolean.TRUE.equals(or) ? "route.ui.joinOr"
                    : "route.ui.joinAnd")).append(' ');

                out.append(item.term != null ? "x" : "(" + item.skeleton() + ")");
            }

            return out.toString();
        }
    }

    /** A feedback condition on one sensor. */
    private static RouteCommand feedback(int address)
    {
        return RouteCommand.RouteCommandFeedback(address, true);
    }

    /**
     * The window's Help button explains how its two halves fit together, in a dialog titled Help.
     *
     * MUTATION: empty `RouteEditorWindow.showHelp`, and this fails.
     */
    @Test
    public void testTheHelpButtonOpensTheHelp() throws Exception
    {
        editing(frame ->
        {
            show(frame);

            try (Answering answering = Answering.start(asked -> Answering.pressAt(0)))
            {
                Components.press(Components.withText(frame, I18n.t("ui.help")));

                assertTrue(answering.awaitAsked(1, 10000), "the Help button opened no dialog");

                assertEquals(answering.questions().get(0).title, I18n.t("ui.help"),
                    "the Help button opened another dialog");
            }
        });
    }
}
