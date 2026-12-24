package ui;

import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.layout.StationCaption;
import support.SourceOf;

/**
 * FR-035, and the arrow that moves to the other side of the label.  The arrow rule is pure (a string and a glyph), so
 * it is driven directly.  A drag cannot be performed without a window, a railway and a mouse, so what is checked is
 * the part that can be wrong unnoticed: WHAT the gesture is attached to, and whether the mark drawn during the drag
 * asks the same question the drop will.
 *
 * @author Adam
 */
public class testStationLabelDrag
{
    /**
     * A south or west arrow leads the name; north and east follow it.  A rotated caption reads bottom to top, so the
     * START of the string is the BOTTOM of the pill, where a downward arrow belongs.
     *
     * MUTATION: having `arrowLeads` answer for north and east instead puts every arrow on the wrong
     * side and fails both halves.
     */
    @Test
    public void testTheArrowLeadsWhenItPointsBackwards()
    {
        assertTrue(StationCaption.arrowLeads(StationCaption.ARROW_S),
            "a south arrow follows the name, so it points away from the label it belongs to");

        assertTrue(StationCaption.arrowLeads(StationCaption.ARROW_W),
            "a west arrow follows the name, so it points off across whatever is drawn to the right");

        assertFalse(StationCaption.arrowLeads(StationCaption.ARROW_N), "a north arrow should follow");
        assertFalse(StationCaption.arrowLeads(StationCaption.ARROW_E), "an east arrow should follow");

        assertEquals(StationCaption.withArrow("Bahnhof", StationCaption.ARROW_N),
            "Bahnhof " + StationCaption.ARROW_N, "a north arrow is not after the name");

        assertEquals(StationCaption.withArrow("Bahnhof", StationCaption.ARROW_S),
            StationCaption.ARROW_S + " Bahnhof", "a south arrow is not before the name");

        // The arrow is carried with a leading space by the callers, which must not double up.
        assertEquals(StationCaption.withArrow("Bahnhof", " " + StationCaption.ARROW_W),
            StationCaption.ARROW_W + " Bahnhof",
            "the space the caller carries the arrow with came through as a second space");

        assertEquals(StationCaption.withArrow("Bahnhof", ""), "Bahnhof",
            "a station with no known facing gained a space it did not ask for");

        assertEquals(StationCaption.withArrow("Bahnhof", null), "Bahnhof",
            "a null arrow was not treated as no arrow");
    }

    /**
     * A Czech or Polish name is drawn on the diagram with its own letters, and its arrows, not as empty boxes: two names a
     * letter apart look different, east looks different from west, flat and on end, and the whole pill has its room.  A
     * name without such letters keeps the label font, also on a caption that had one.
     *
     * MUTATION: have `StationCaption.fitting` return `given`, and \u0158 and \u010c are the same box; drop the pointers
     * from `drawnText`, and the flat arrows are; measure `getText` in `getPreferredSize`, and the pill is narrower.
     */
    @Test
    public void testACaptionDrawsCzechAndPolishLetters()
    {
        for (boolean onEnd : new boolean[] {false, true})
        {
            StationCaption caption = new StationCaption();
            caption.setPill(true);
            caption.setBackground(StationCaption.PILL);
            caption.setForeground(java.awt.Color.WHITE);
            caption.setFont(new java.awt.Font(StationCaption.LABEL_FONT, java.awt.Font.PLAIN, 1).deriveFont(24.3f));
            caption.setRotated(onEnd);

            for (String[] pair : new String[][] {{"\u0158", "\u010c"}, {"\u016f", "\u011b"}, {"\u0142", "\u017c"},
                {"\u010c\u00e1slav " + StationCaption.ARROW_E, "\u010c\u00e1slav " + StationCaption.ARROW_W},
                {"\u010c\u00e1slav " + StationCaption.ARROW_N, "\u010c\u00e1slav " + StationCaption.ARROW_S}})
            {
                assertFalse(java.util.Arrays.equals(drawn(caption, pair[0]), drawn(caption, pair[1])), pair[0] + " and "
                    + pair[1] + " are drawn the same" + (onEnd ? " on end" : "") + ", as empty boxes");

                assertEquals(caption.getFont().getSize2D(), 24.3f, "the size changed for " + pair[1]);
            }

            drawn(caption, "Bahnhof " + StationCaption.ARROW_E);
            assertEquals(caption.getFont().getName(), StationCaption.LABEL_FONT, "a plain name lost the label font");
        }

        // As wide as with the pointer written out: the box in the matched arrow's place is narrower, and squeezed the pill
        int[] wide = new int[2];
        for (int i = 0; i < 2; i++)
        {
            StationCaption caption = new StationCaption();
            caption.setPill(true);
            caption.setFont(new java.awt.Font("Segoe UI", java.awt.Font.PLAIN, 24));
            drawn(caption, "\u010c\u00e1slav " + (i == 0 ? "\u25B6" : "\u25BA"));
            wide[i] = caption.getPreferredSize().width;
        }
        assertEquals(wide[0], wide[1], "the pill has no room for its arrow");
    }

    /**
     * Every font the source names draws the Czech letters, small and capital, in each style, as it is drawn here: the
     * labels on the diagram, the key pictures and the exported pictures take theirs from these.  `Segoe UI Symbol` has not
     * got them, so a caption changes to Segoe UI for such a name (the claim above).
     *
     * MUTATION: name a font without them, `new Font("Wingdings", Font.PLAIN, 12)`, anywhere in src, and this fails.
     */
    @Test
    public void testEveryFontTheSourceNamesDrawsTheCzechLetters()
    {
        String small = "\u00e1\u010d\u010f\u00e9\u011b\u00ed\u0148\u00f3\u0159\u0161\u0165\u00fa\u016f\u00fd\u017e";
        String letters = small + small.toUpperCase(java.util.Locale.ROOT) + "\u201e\u201c";
        java.util.regex.Matcher named = java.util.regex.Pattern.compile("(?:\\bFont\\(|_FONT = )\"([^\"]+)\"").matcher(SourceOf.allCode());
        java.util.Set<String> families = new java.util.TreeSet<>(), without = new java.util.TreeSet<>();

        while (named.find()) families.add(named.group(1));

        assertTrue(families.contains("Segoe UI") && families.contains("Segoe UI Symbol") && families.contains("Monospaced"),
            "precondition: the fonts the source names were not found: " + families);

        families.remove("Segoe UI Symbol");

        for (String family : families)
        {
            for (int style = java.awt.Font.PLAIN; style <= (java.awt.Font.BOLD | java.awt.Font.ITALIC); style++)
            {
                java.awt.Font drawn = org.traincontrol.gui.util.FallbackFonts.replacement(new java.awt.Font(family, style, 12));
                int at = drawn.canDisplayUpTo(letters);

                if (at >= 0) without.add(family + " has no " + letters.charAt(at));
            }
        }

        assertTrue(without.isEmpty(), "a font the program draws with has no Czech letters: " + without);
    }

    /** The caption's pixels with this text on it, at the size it asks for, which must hold its whole pill. */
    private static int[] drawn(StationCaption caption, String text)
    {
        caption.setText(text);
        caption.setTileGeometry(60, 0, 0, 0);

        java.awt.Dimension size = caption.getPreferredSize();
        caption.setBounds(0, 0, size.width, size.height);

        java.awt.Rectangle pill = caption.drawnBounds();
        assertTrue(new java.awt.Rectangle(size).contains(pill), text + ": the pill " + pill + " is cut off at " + size);

        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(200, 200, java.awt.image.BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = image.createGraphics();
        caption.paint(g);
        g.dispose();

        return image.getRGB(0, 0, 200, 200, null, 0, 200);
    }

    /**
     * Both places that join a name to an arrow go through the one rule: the caption showing one train, and the crowded
     * caption showing two.  Joining with `+` in different files would be two spellings of one rule, which is two rules.
     *
     * MUTATION: putting `cut + arrow` back in LayoutGrid fails this.
     */
    @Test
    public void testBothCaptionsJoinTheArrowTheSameWay() throws Exception
    {
        assertTrue(SourceOf.occurrences("StationCaption.withArrow(cut, arrow)") >= 1,
            "the single caption joins its arrow with something other than the shared rule, so which "
            + "side the arrow goes on is now decided in two places");

        assertTrue(SourceOf.occurrences("StationCaption.withArrow(")
                > SourceOf.occurrences("StationCaption.withArrow(cut, arrow)"),
            "the crowded caption - two trains on one platform - joins its arrows its own way, so a "
            + "south-facing train has its arrow in front when it is alone and behind when it is not");
    }

    /**
     * The drag is attached to station captions in the autonomy editor, and to nothing else.
     *
     * Adam: "do not make tiles or anything else movable." The ADDRESS label added further down the same method must
     * not become draggable by being caught in the same net.
     *
     * MUTATION: dropping `captioned != null` from the guard, or attaching the gesture at the second
     * add, fails this.
     */
    @Test
    public void testOnlyEditorCaptionsCanBeDragged() throws Exception
    {
        String grid = SourceOf.allCode();

        assertTrue(grid.contains("if (autonomyEditor && captioned != null"),
            "the drag is no longer limited to captions in the autonomy editor - either the running "
            + "diagram's labels have become draggable, or the user's own writing has");

        // TWO handles, named: "have it fire on the label or the tile".  Counted AND named, since a bare count would be
        // raised by somebody who attached the gesture to the wrong thing (the sensor's ADDRESS label below).
        assertTrue(grid.contains("dragCaption(text, text,"),
            "the label itself is no longer a handle, so a caption cannot be picked up by the pill");

        assertTrue(grid.contains("dragCaption(text, grid[x][y],"),
            "the square under the caption is no longer a handle - which is the whole of the second "
            + "half of FR-035, since a pill is too small a target to find");

        int attached = SourceOf.occurrences("dragCaption(");

        // The definition, and those two calls.
        assertEquals(attached, 3,
            "dragCaption appears " + attached + " times rather than a definition and the two handles "
            + "named above - the gesture has been attached to something else, and the label added "
            + "just after the caption is the sensor's address");
    }

    /**
     * What the drag mark says and what the drop does are one question (OB-057, OB-090): the mark asks `canDropCaption`,
     * and `canDropCaption` and `moveCaption` both ask `refuseCaptionDrop`.
     *
     * MUTATION: having the mark answer `over != null` fails the first assertion; giving moveCaption
     * its own copy of the checks fails the count.
     *
     * CANNOT SEE: a mark that still CALLS canDropCaption inside a neutered expression passes (a source scan reads
     * names, not meaning); only driving a real drag would.
     */
    @Test
    public void testTheDragMarkAsksTheDropItsOwnQuestion() throws Exception
    {
        String panel = SourceOf.allCode();

        assertTrue(SourceOf.declaration("private static void dragCaption(").contains("canDropCaption("),
            "the square marked under the pointer is chosen by something other than the rule that "
            + "will decide the drop, so a square can be shown as a target and then refuse");

        int asks = SourceOf.occurrences("refuseCaptionDrop(from, to, onTarget)");

        assertEquals(asks, 2,
            "the refusal rule is consulted " + asks + " times rather than by both canDropCaption and "
            + "moveCaption - one of them has its own copy of the checks, and the two will disagree");

        // And every refusal says something, except the one that has nothing to say.
        assertTrue(panel.contains("autosetup.ui.errorDropOffDiagram")
            && panel.contains("autosetup.ui.errorDropOnControl")
            && panel.contains("autosetup.ui.errorDropOccupied"),
            "a drop can now be refused without saying why, which is indistinguishable from the "
            + "window having failed to notice the drag at all");
    }

    /**
     * The picture taken of a dragged label is the PILL, not the component around it (a caption's cell runs to the
     * bottom of the diagram).
     *
     * Adam: "snapshot the label so users can see it is being moved (make it follow the cursor while held down)."
     *
     * MUTATION: having `drawnBounds` return the component's own bounds fails the crop assertion - the
     * ink lands in a corner instead of the middle.
     */
    @Test
    public void testTheDragPictureIsCroppedToThePill() throws Exception
    {
        StationCaption pill = new StationCaption();

        pill.setPill(true);
        pill.setFont(new java.awt.Font(StationCaption.LABEL_FONT, java.awt.Font.PLAIN, 20));
        pill.setBackground(StationCaption.PILL);
        pill.setForeground(java.awt.Color.WHITE);
        pill.setText("Ostbahnhof");

        // Placed the way the grid places one: pushed down its square by a top inset.
        pill.setTileGeometry(60, 0, 0, StationCaption.captionOffset(60, pill.lineHeight()));

        java.awt.Dimension size = pill.getPreferredSize();

        pill.setBounds(0, 0, size.width, size.height);

        java.awt.Rectangle drawn = pill.drawnBounds();

        assertNotNull(drawn, "a caption with text on it reports nothing drawn, so there is no picture "
            + "to pick up");

        assertTrue(drawn.y > 0,
            "the drawn pill starts at the top of its component, so the offset that places it on its "
            + "square has been lost - and a crop taken from here would be of the wrong part");

        assertTrue(drawn.height < size.height,
            "the pill is as tall as its whole component, so cropping to it saves nothing and the "
            + "ghost would carry the empty room the caption is placed with");

        java.awt.image.BufferedImage shot = new java.awt.image.BufferedImage(
            drawn.width, drawn.height, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = shot.createGraphics();

        g.translate(-drawn.x, -drawn.y);

        pill.paint(g);

        g.dispose();

        int middle = shot.getRGB(shot.getWidth() / 2, shot.getHeight() / 2);

        assertTrue(((middle >>> 24) & 0xFF) > 0,
            "the middle of the picture the drag carries is transparent, so what follows the cursor is "
            + "an empty rectangle rather than the label");
    }

    /**
     * The picked-up label is always put back down: a release arrives whether or not a drag started or the drop is
     * accepted, so no floating copy may stay on the drag layer.
     *
     * MUTATION: moving `hideCaptionGhost` below the early return fails this.  Anchored on `boolean moved =
     * dragging[0];` since `hideCaptionGhost()` appears twice in the method.
     */
    @Test
    public void testThePickedUpLabelIsAlwaysPutDown() throws Exception
    {
        String drag = SourceOf.declaration("private static void dragCaption(");

        String released = SourceOf.declarationIn(drag, "public void mouseReleased(MouseEvent e)");

        int movedRead = released.indexOf("boolean moved = dragging[0];");

        assertTrue(movedRead >= 0, "cannot find where the method reads whether a drag actually "
            + "happened - has it been renamed or restructured?");

        int down = released.indexOf("hideCaptionGhost()", movedRead);
        int leaves = released.indexOf("if (!moved", movedRead);

        // Proved present, and past the wrong-button branch's own pairing, before they are ordered.
        assertTrue(down > movedRead, "the floating copy of the label is never removed after a "
            + "real drag ends, so it stays on the window after the drag ends");

        assertTrue(leaves > movedRead, "the early-out that skips committing a move which never "
            + "happened is gone, so every release now tries to commit one");

        assertTrue(down < leaves,
            "the label is put down after the handler can already have returned, so a click that was "
            + "not a drag, or a drop that was refused, leaves a copy of the caption stuck over the "
            + "diagram");
    }

    /**
     * Only the LEFT button picks a station label up: a right-press on a captioned square that wandered past DRAG_SLOP
     * must open the properties menu, not move the label (and `mouseClicked` must still fire).  The click path in the
     * same adapter already made the distinction.
     *
     * MUTATION: dropping the button test lets any press begin a drag and fails this.
     */
    @Test
    public void testOnlyTheLeftButtonPicksALabelUp() throws Exception
    {
        String drag = SourceOf.declaration("private static void dragCaption(");

        String pressed = SourceOf.declarationIn(drag, "public void mousePressed(MouseEvent e)");

        assertTrue(pressed.contains("isLeftMouseButton"),
            "any mouse button now starts a station-label drag, so a right-press that wanders a few "
            + "pixels moves the label and swallows the menu that was being asked for");

        // "dragging[0] = false" occurs TWICE in this method (the wrong-button branch and the ordinary path), so
        // searching the whole body would pass on the second alone; scoped to just the wrong-button branch.
        String wrongButton = SourceOf.declarationIn(pressed,
            "if (!javax.swing.SwingUtilities.isLeftMouseButton(e) || MenuClosingClick.drops(e) || editor.hasAutonomyPanel()");

        assertTrue(wrongButton.contains("dragging[0] = false"),
            "a press of the wrong button clears the start point but leaves the drag armed, so the "
            + "ghost freezes and the eventual release still commits a move");

        // AND THE RELEASE, which is where the move is committed: a right-release part way through a left-drag must not
        // still drop the label.
        String released = SourceOf.declarationIn(drag, "public void mouseReleased(MouseEvent e)");

        assertTrue(released.contains("isLeftMouseButton"),
            "the release commits a caption move whatever button was let go, so pressing another "
            + "button mid-drag - which is how a person cancels - drops the label instead");
    }

    /**
     * A label cannot be dropped on the grid's spacers, which are not squares: a spacer carries no component, so the
     * mark would show GREEN and the label then vanish.  Read rather than run: reaching `tileUnder` needs a built grid,
     * a window and a drag.
     *
     * MUTATION: removing the spacer check from tileUnder fails this.
     */
    @Test
    public void testTheGridsSpacersAreNotDropTargets() throws Exception
    {
        String under = SourceOf.declaration("private static LayoutLabel tileUnder(");

        assertTrue(under.contains("isSpacer()"),
            "the search for the tile under the pointer no longer skips the grid's spacers, so a "
            + "station label dropped on the strip along the bottom or the right edge is accepted - "
            + "the drop mark even shows green - and then stored against a square the diagram never "
            + "draws, where it vanishes");
    }

}
