package regression;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI.KeyShortcuts;
import support.SourceOf;

/**
 * Two windows, and no Control key doing two things in either of them (FR-066: Control+D was taken twice over; Adam
 * chose **E**).
 *
 * A source-shape guard that knows only the spellings the two files use, so `testItFoundTheHandlersItThinksItIsReading`
 * asserts a floor on how many it found.  It does NOT require the two windows to agree, only that neither has two
 * answers to one key.  The main window's table must keep filtering Control (OB-197,
 * `testTheFallThroughStillFiltersControl`), because everything printed about free keys rests on it.
 *
 * @author Adam
 */
public class testNoTwoShortcutsShareAKey
{
    /**
     * The layout and autonomy editor, where FR-066's Control+E lives: named by its window class, the key of the
     * allowances below.  Its shortcuts are read from its own key handlers, found by declaration wherever they are kept.
     */
    private static final String EDITOR = "LayoutEditor.java";

    /** The main window, named the same way. */
    private static final String MAIN = "TrainControlUI.java";

    /**
     * Each window's key handlers, so "the editor" means the editor's handlers (FR-136).  `formKeyPressed` is a name
     * more than one window gives its handler, so the editor's is asked of its class.
     */
    private static final Map<String, String[][]> HANDLERS = new LinkedHashMap<>();

    static
    {
        HANDLERS.put(EDITOR, new String[][] {
            {"public class LayoutEditor extends PositionAwareJFrame",
                "private void formKeyPressed(java.awt.event.KeyEvent evt)"},
            {null, "public void receiveKeyEvent(KeyEvent e, LayoutLabel label)"}});

        HANDLERS.put(MAIN, new String[][] {
            {null, "public static final class KeyShortcuts"},
            {null, "    public boolean locomotiveGestureOnDiagram("}});
    }

    /**
     * `evt.isControlDown() && evt.getKeyCode() == KeyEvent.VK_X`, and the same with `e.`: the Control half first, the
     * only order either file writes (the floor catches a spelling going unmatched).  Both names, because
     * `formKeyPressed` calls its argument `evt` and `receiveKeyEvent` calls it `e`.  Or `is(evt, CUT_KEY)`, a named key
     * the editor's right-click menus show too, in `LayoutEditor` or `AutonomyEditorPanel`: read as its letter.
     */
    private static final Pattern IN_THE_EDITOR = Pattern.compile(
        "\\be(?:vt)?\\.isControlDown\\(\\)\\s*&&\\s*e(?:vt)?\\.getKeyCode\\(\\)"
        + "\\s*==\\s*KeyEvent\\.VK_([A-Z0-9_]+)"
        + "|\\bis\\(\\s*e(?:vt)?\\s*,\\s*((?:AutonomyEditorPanel\\.)?[A-Z_]+_KEY)\\s*\\)");

    /** A named key's letter, as `VK_X` gives `X`; null for one without Control, which no claim here is about. */
    private static String controlKeyOf(String constant) throws ReflectiveOperationException
    {
        Class<?> holder = constant.startsWith("AutonomyEditorPanel.")
            ? org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel.class
            : org.traincontrol.gui.layouteditor.LayoutEditor.class;

        javax.swing.KeyStroke key = (javax.swing.KeyStroke) holder.getField(
            constant.substring(constant.indexOf('.') + 1)).get(null);

        if ((key.getModifiers() & InputEvent.CTRL_DOWN_MASK) == 0) return null;

        for (Field each : KeyEvent.class.getFields())
        {
            if (each.getName().startsWith("VK_") && each.getInt(null) == key.getKeyCode())
            {
                return each.getName().substring(3);
            }
        }

        throw new IllegalStateException(constant + " is no key KeyEvent names");
    }

    /**
     * `Held.CONTROL.on(KeyEvent.VK_X)` or `Held.CONTROL_ONLY.on(...)` in the table, `controlPressed && keyCode ==
     * KeyEvent.VK_X` in the gesture.
     */
    private static final Pattern IN_THE_MAIN_WINDOW = Pattern.compile(
        "(?:Held\\.CONTROL(?:_ONLY)?\\.on\\(|controlPressed\\s*&&\\s*keyCode\\s*==\\s*)KeyEvent\\.VK_([A-Z0-9_]+)");

    /**
     * The keys one file binds twice on purpose, as `File.java#KEY`; each is a claim somebody has to defend.  A second
     * binding is not automatically a collision: `TrainControlUI.locomotiveGestureOnDiagram` is asked FIRST and returns
     * true when it handled the key, and Delete is here because the diagram layer takes it WITHOUT Control and the
     * shortcut table WITH.
     */
    private static final Set<String> BOUND_TWICE_ON_PURPOSE = new LinkedHashSet<>(java.util.Arrays.asList(
        "TrainControlUI.java#X", "TrainControlUI.java#V", "TrainControlUI.java#DELETE",

        // `LayoutEditor.receiveKeyEvent` is a SECOND entry point, not a second branch: it has no caller today and
        // returns at once in autonomy mode.  The handler's other Control+V is autonomy mode's Place (FR-200), asked only
        // in that mode, above the track editor's paste.
        "LayoutEditor.java#V"));

    /**
     * How many Control shortcuts each file is known to bind: a floor rather than a count, so adding one is ordinary
     * while a regex that stopped matching fails.  Measured (22 in the editor, 15 in the main window) and set a little
     * below.
     */
    private static final int EDITOR_FLOOR = 20;

    private static final int MAIN_FLOOR = 14;

    /** No key does two things in the layout editor. */
    @Test
    public void testTheEditorHasOneAnswerPerKey() throws IOException
    {
        assertEquals(duplicatesIn(EDITOR, IN_THE_EDITOR), new TreeSet<String>(),
            "these Control shortcuts are bound twice in " + EDITOR + ": "
            + duplicatesIn(EDITOR, IN_THE_EDITOR) + ". Both branches test the same keycode in one"
            + " else-if chain, so the second is unreachable and the shortcut that stops working is"
            + " whichever was added last - silently");
    }

    /** And none does in the main window. */
    @Test
    public void testTheMainWindowHasOneAnswerPerKey() throws IOException
    {
        assertEquals(duplicatesIn(MAIN, IN_THE_MAIN_WINDOW), new TreeSet<String>(),
            "these Control shortcuts are bound twice in " + MAIN + ": "
            + duplicatesIn(MAIN, IN_THE_MAIN_WINDOW) + ". See the sibling test for why that is silent");
    }

    /**
     * The regexes still match the handlers they were written against: without it the two claims above pass by finding
     * nothing.
     */
    @Test
    public void testItFoundTheHandlersItThinksItIsReading() throws IOException
    {
        List<String> editor = keysIn(EDITOR, IN_THE_EDITOR);
        List<String> main = keysIn(MAIN, IN_THE_MAIN_WINDOW);

        assertTrue(editor.size() >= EDITOR_FLOOR,
            "only " + editor.size() + " Control shortcuts were found in " + EDITOR + " (" + editor
            + "), against the " + EDITOR_FLOOR + " this was written against. The spelling has changed"
            + " and the claims above are about almost nothing");

        assertTrue(main.size() >= MAIN_FLOOR,
            "only " + main.size() + " Control shortcuts were found in " + MAIN + " (" + main
            + "), against the " + MAIN_FLOOR + " this was written against");

        assertTrue(editor.contains("E"),
            "Control+E is not bound in " + EDITOR + " any more. It is FR-066, the shortcut Adam picked"
            + " himself for setting a square's length, and it found: " + editor);

        assertTrue(editor.contains("S"),
            "Control+S is not bound in " + EDITOR + " any more - MT-257 item 4, naming the square"
            + " under the pointer. Found: " + editor);
    }

    /**
     * What is still free in BOTH windows, printed rather than asserted, so the next "which key" is answered off a run
     * instead of a reading.
     */
    @Test
    public void testTheFreeKeysArePrinted() throws IOException
    {
        Set<String> inTheEditor = new LinkedHashSet<>(keysIn(EDITOR, IN_THE_EDITOR));

        Set<String> inTheMainWindow = new LinkedHashSet<>(keysIn(MAIN, IN_THE_MAIN_WINDOW));

        StringBuilder freeInTheEditor = new StringBuilder();

        StringBuilder unclaimed = new StringBuilder();

        for (char c = 'A'; c <= 'Z'; c++)
        {
            String key = String.valueOf(c);

            if (!inTheEditor.contains(key)) freeInTheEditor.append(" ").append(key);

            if (!inTheEditor.contains(key) && !inTheMainWindow.contains(key))
            {
                unclaimed.append(" ").append(key);
            }
        }

        System.out.println("### Control shortcuts");
        System.out.println("  bound in the layout/autonomy editor :" + new TreeSet<>(inTheEditor));
        System.out.println("  bound in the main window            :" + new TreeSet<>(inTheMainWindow));
        System.out.println("  free in the editor                  :" + freeInTheEditor);
        System.out.println("  free in BOTH                        :" + unclaimed);

        assertTrue(freeInTheEditor.length() > 0,
            "every letter of the alphabet is bound to a Control shortcut in the layout editor, which"
            + " is either a remarkable application or a regex matching things it should not: "
            + new TreeSet<>(inTheEditor));

        assertTrue(inTheEditor.size() < 26,
            "the editor binds " + inTheEditor.size() + " letters, which cannot be fewer than the 26"
            + " it would take to make the claim above impossible - so that claim is unfalsifiable"
            + " and this one says so");
    }

    /**
     * The main window's letter row takes a bare letter and not a Control chord (OB-197): without `Held.NOT_CONTROL`
     * Control plus every letter the rows above do not catch selected a locomotive button.  Everything said about free
     * keys rests on this row.
     */
    @Test
    public void testTheFallThroughStillFiltersControl() throws IOException
    {
        Map<Integer, Object> letters = new LinkedHashMap<>();

        for (int key = java.awt.event.KeyEvent.VK_A; key <= java.awt.event.KeyEvent.VK_Z; key++) letters.put(key, key);

        Set<String> bare = new TreeSet<>();

        for (int key : letters.keySet())
        {
            org.traincontrol.gui.TrainControlUI.KeyShortcuts.Row row =
                org.traincontrol.gui.TrainControlUI.KeyShortcuts.choose(key, java.awt.event.InputEvent.CTRL_MASK, letters);

            if (row != null && row.name().equals("show a letter's button")) bare.add(row.toString() + " on " + key);
        }

        assertEquals(bare, new TreeSet<String>(),
            "the main window's letter row no longer filters Control, so Control plus every letter no"
            + " named shortcut catches selects a locomotive button again - and the free-key list this"
            + " class prints is wrong about all of them. That is OB-197 coming back");
    }

    /** Every Control key bound in one window's key handlers, handler by handler, with repeats. */
    private List<String> keysIn(String window, Pattern how) throws IOException
    {
        List<String> out = new ArrayList<>();

        for (String[] handler : HANDLERS.get(window))
        {
            String text = handler[0] == null ? SourceOf.declaration(handler[1])
                : SourceOf.declarationIn(SourceOf.declaration(handler[0]), handler[1]);

            Matcher found = how.matcher(SourceOf.withoutComments(text));

            while (found.find())
            {
                String key;

                try
                {
                    key = found.group(1) != null ? found.group(1) : controlKeyOf(found.group(2));
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException("the editor names a key it does not have: " + found.group(2), e);
                }

                if (key != null) out.add(key);
            }
        }

        return out;
    }

    /**
     * Every allowance names a key that really is bound twice: an allowance whose case has gone is one nobody sees
     * expiring.
     */
    @Test
    public void testNoAllowanceHasOutlivedItsCase() throws IOException
    {
        Set<String> stale = new TreeSet<>(BOUND_TWICE_ON_PURPOSE);

        for (String key : keysIn(MAIN, IN_THE_MAIN_WINDOW))
        {
            stale.remove("TrainControlUI.java#" + key);
        }

        for (String key : keysIn(EDITOR, IN_THE_EDITOR))
        {
            stale.remove("LayoutEditor.java#" + key);
        }

        // Removed once per APPEARANCE, so a key bound once is still removed; one bound once has no second binding to
        // allow, which the count below catches.
        assertEquals(stale, new TreeSet<String>(),
            "these allowances name keys nothing binds any more: " + stale + ". An allowance that has"
            + " outlived its case admits the next real collision on that key without a word");

        for (String allowed : BOUND_TWICE_ON_PURPOSE)
        {
            String key = allowed.substring(allowed.indexOf('#') + 1);

            List<String> found = allowed.startsWith("TrainControlUI")
                ? keysIn(MAIN, IN_THE_MAIN_WINDOW) : keysIn(EDITOR, IN_THE_EDITOR);

            int times = 0;

            for (String each : found)
            {
                if (each.equals(key)) times++;
            }

            assertTrue(times > 1,
                allowed + " is allowed to be bound twice and is bound " + times + " time(s), so the"
                + " allowance is doing nothing and should go");
        }
    }

    /** The keys that appear more than once, sorted. */
    private Set<String> duplicatesIn(String window, Pattern how) throws IOException
    {
        Map<String, Integer> counted = new LinkedHashMap<>();

        for (String key : keysIn(window, how))
        {
            counted.put(key, counted.containsKey(key) ? counted.get(key) + 1 : 1);
        }

        Set<String> twice = new TreeSet<>();

        String file = window;

        for (Map.Entry<String, Integer> entry : counted.entrySet())
        {
            if (entry.getValue() <= 1) continue;

            if (BOUND_TWICE_ON_PURPOSE.contains(file + "#" + entry.getKey())) continue;

            twice.add(entry.getKey());
        }

        return twice;
    }

    /** Alt, Control and Shift in both their spellings: every combination is one modifiers value. */
    private static final int[] MODIFIER_BITS = {InputEvent.ALT_MASK, InputEvent.ALT_DOWN_MASK, InputEvent.CTRL_MASK,
        InputEvent.CTRL_DOWN_MASK, InputEvent.SHIFT_MASK, InputEvent.SHIFT_DOWN_MASK};

    /**
     * The main window's table lists every shortcut once: names unique and nonempty, every row chosen by some press (so
     * no row sits behind another that takes its keys), and each press's key named by its row's listing.  The listing is
     * printed, so "which keys are taken" is answered off a run.
     *
     * MUTATION: name the row "stop every train" "speed zero" too; add a row after "next function tab" that repeats its
     * keys; put "move onto the button" after a row that takes Control+B.  Each fails here.
     */
    @Test
    public void testTheTableListsEveryShortcutOnce() throws Exception
    {
        Set<String> names = new TreeSet<>();

        for (KeyShortcuts.Row row : KeyShortcuts.rows())
        {
            assertFalse(row.name().trim().isEmpty(), "a row has no name: " + row);
            assertTrue(names.add(row.name()), "two rows are called " + row.name());

            System.out.println("  " + row);
        }

        Map<Integer, Object> letters = new HashMap<>();

        for (int key = KeyEvent.VK_A; key <= KeyEvent.VK_Z; key++) letters.put(key, (char) key);

        Set<String> reached = new HashSet<>();

        for (int key : everyKeyCode())
        {
            for (int held = 0; held < 1 << MODIFIER_BITS.length; held++)
            {
                int modifiers = 0;

                for (int bit = 0; bit < MODIFIER_BITS.length; bit++)
                {
                    if ((held & 1 << bit) != 0) modifiers |= MODIFIER_BITS[bit];
                }

                KeyShortcuts.Row row = KeyShortcuts.choose(key, modifiers, letters);

                if (row == null) continue;

                reached.add(row.name());

                assertTrue(row.toString().contains(KeyEvent.getKeyText(key)) || letters.containsKey(key),
                    row + " took " + KeyEvent.getKeyText(key) + " and its listing does not say so");
            }
        }

        Set<String> never = new TreeSet<>(names);

        never.removeAll(reached);

        assertEquals(never, new TreeSet<String>(), "no press reaches these rows");
    }

    /**
     * The window's key handler is the lookup and what ran before the table, and nothing else.
     *
     * MUTATION: add `if (evt.getKeyCode() == KeyEvent.VK_PAUSE) stop();` to `LocControlPanelKeyPressed`, and this fails.
     */
    @Test
    public void testNoKeyHandlingRemainsInTheHandler()
    {
        String body = SourceOf.withoutComments(SourceOf.body("private void LocControlPanelKeyPressed("))
            .replaceAll("\\s+", "");

        assertEquals(body, "this.theKeyTheMapAlreadySaw=evt;"
            + "if(locomotiveGestureOnDiagram(evt.getKeyCode(),KeyShortcuts.controlPressed(evt.getModifiers())))return;"
            + "KeyShortcuts.Rowrow=KeyShortcuts.choose(evt.getKeyCode(),evt.getModifiers(),this.buttonMapping);"
            + "if(row!=null)row.run(this,evt);");
    }

    /** Every `VK_*` constant of `KeyEvent`, by reflection. */
    private static List<Integer> everyKeyCode() throws Exception
    {
        Set<Integer> codes = new TreeSet<>();

        for (Field field : KeyEvent.class.getFields())
        {
            if (field.getName().startsWith("VK_") && Modifier.isStatic(field.getModifiers())
                && field.getType() == int.class)
            {
                codes.add(field.getInt(null));
            }
        }

        assertTrue(codes.size() > 150, "only " + codes.size() + " key codes were found by reflection");

        return new ArrayList<>(codes);
    }
}
