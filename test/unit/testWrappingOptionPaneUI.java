package unit;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import static support.Components.onTheEventThread;

/**
 * `WrappingOptionPaneUI` on its own (FR-254): where `wrap` breaks a popup's text, measured in a monospaced font so a
 * width is a count of letters, and the cap `createUI` wraps at.  `ui.testEveryLanguageFitsThePopups` is its
 * integration test, through the look and feel the application installs.
 */
public class testWrappingOptionPaneUI
{
    private static final FontMetrics MONO = new JLabel().getFontMetrics(new Font(Font.MONOSPACED, Font.PLAIN, 12));

    /** The width of this many letters, measured whole: Java 21 rounds a string's width, not each letter's. */
    private static int letters(int n)
    {
        assertEquals(MONO.stringWidth("abcdefghij"), MONO.stringWidth("mmmmmmmmmm"), "precondition: the font is not monospaced");
        return MONO.stringWidth(new String(new char[n]).replace('\0', 'm'));
    }

    /**
     * Text that fits is kept as given: a short line, a line exactly as wide as the cap, and the text's own line breaks,
     * a trailing one included, a Windows break read as one.
     *
     * MUTATION: in `wrap`, split without the `-1`, and the trailing line break is lost.
     */
    @Test
    public void testTextThatFitsIsKeptAsGiven()
    {
        assertEquals(WrappingOptionPaneUI.wrap("Saved.", MONO, letters(40)), "Saved.");
        assertEquals(WrappingOptionPaneUI.wrap("abcdefghij", MONO, letters(10)), "abcdefghij",
            "a line exactly as wide as the cap was broken");
        assertEquals(WrappingOptionPaneUI.wrap("First line\r\nSecond line\n", MONO, letters(20)),
            "First line\nSecond line\n", "the text's own line breaks were not kept");
    }

    /**
     * No line is wider than the cap, a word longer than the cap included, and every letter is kept.
     *
     * MUTATION: in `wrap`, measure the inner loop against `width + width / 4`, and lines pass the cap.
     */
    @Test
    public void testNoLineIsWiderThanTheCap()
    {
        String text = "The backup could not be copied because another program holds it open, so close that program"
            + " first. Pneumonoultramicroscopicsilicovolcanoconiosis";
        String wrapped = WrappingOptionPaneUI.wrap(text, MONO, letters(30));

        for (String line : wrapped.split("\n"))
        {
            assertTrue(MONO.stringWidth(line) <= letters(30), "\"" + line + "\" is wider than 30 letters: " + wrapped);
        }

        assertEquals(wrapped.replaceAll("\\s", ""), text.replaceAll("\\s", ""), "letters were lost: " + wrapped);
        assertTrue(wrapped.split("\n").length > 3, "control: the text was not broken: " + wrapped);
    }

    /**
     * A line breaks after the last space that fits, and the space is dropped, so no line ends or begins with one.
     *
     * MUTATION: in `wrap`, leave out `line.lastIndexOf(' ', end)` from the cut, and a word is cut in two; leave out
     * the `replaceAll(" +$", "")`, and a line ends with the spaces at the cut.
     */
    @Test
    public void testALineBreaksAfterASpace()
    {
        assertEquals(WrappingOptionPaneUI.wrap("alpha beta gamma delta", MONO, letters(14)), "alpha beta\ngamma delta");

        String wrapped = WrappingOptionPaneUI.wrap("alpha beta   gamma delta", MONO, letters(14));

        assertEquals(wrapped, "alpha beta\ngamma delta", "spaces doubled at the cut were not dropped");

        for (String line : wrapped.split("\n"))
        {
            assertFalse(line.startsWith(" ") || line.endsWith(" "), "\"" + line + "\" begins or ends with a space");
        }
    }

    /**
     * A supplementary character (an emoji) is never split between its two chars, wherever the cut falls.
     *
     * MUTATION: in `wrap`, leave out the surrogate step after the inner loop, and a line ends on half an emoji.
     */
    @Test
    public void testASurrogatePairIsNeverSplit()
    {
        String emoji = "\uD83D\uDE00";

        for (int lead = 0; lead < 12; lead++)
        {
            String text = "abcdefghijkl".substring(0, lead) + emoji + emoji + emoji + "xyz";
            String wrapped = WrappingOptionPaneUI.wrap(text, MONO, letters(10));

            assertEquals(wrapped.replace("\n", ""), text, "letters were lost: " + wrapped);

            for (String line : wrapped.split("\n"))
            {
                assertFalse(Character.isLowSurrogate(line.charAt(0))
                    || Character.isHighSurrogate(line.charAt(line.length() - 1)),
                    "an emoji was split, after " + lead + " letters: " + wrapped);
            }
        }
    }

    /**
     * A path with no spaces breaks after a separator, either kind, the separator kept at the end of its line.
     *
     * MUTATION: in `wrap`, drop the `+ 1` after the separators' `lastIndexOf`, and a line begins with the separator.
     */
    @Test
    public void testAPathBreaksAfterASeparator()
    {
        for (String path : new String[] {"C:\\Users\\someone\\Documents\\TrainControl\\backups\\layout.zip",
            "/home/someone/Documents/TrainControl/backups/layout.zip"})
        {
            String[] lines = WrappingOptionPaneUI.wrap(path, MONO, letters(20)).split("\n");

            assertTrue(lines.length > 2, "control: the path was not broken: " + String.join(" | ", lines));
            assertEquals(String.join("", lines), path, "the path's letters changed");

            for (int i = 0; i < lines.length - 1; i++)
            {
                assertTrue(lines[i].endsWith("\\") || lines[i].endsWith("/"), "line " + (i + 1) + " does not end with a"
                    + " separator: " + String.join(" | ", lines));
            }
        }
    }

    /**
     * A listed name stays whole on one line where its own space would have been the cut, in a popup and in a Details
     * box alike; a name wider than the line alone still breaks inside it, every letter kept.
     *
     * MUTATION: in `unbroken`, return the name as given, and "75 407 DB" is cut after "75" in both.
     */
    @Test
    public void testAListedNameIsNotBroken() throws Exception
    {
        String text = "Removes (2): " + WrappingOptionPaneUI.names(java.util.Arrays.asList("75 407 DB", "EN57-203"));

        assertEquals(WrappingOptionPaneUI.wrap(text, MONO, letters(18)).replace('\u00A0', ' '),
            "Removes (2):\n75 407 DB,\nEN57-203", "a listed name was broken at its own space");

        int[] rows = onTheEventThread(() ->
        {
            javax.swing.JTextArea area = new javax.swing.JTextArea(text);
            area.setLineWrap(true);
            area.setWrapStyleWord(true);
            area.setBorder(null);
            area.setFont(MONO.getFont());
            area.setSize(letters(18) + MONO.charWidth('m') / 2, Short.MAX_VALUE);
            int first = text.indexOf("75");
            return new int[] {javax.swing.text.Utilities.getRowStart(area, first),
                javax.swing.text.Utilities.getRowStart(area, first + "75 407 DB".length() - 1), first};
        });

        assertTrue(rows[0] == rows[1] && rows[0] == rows[2], "a Details box broke the listed name: its first letter's"
            + " row starts at " + rows[0] + ", its last's at " + rows[1] + ", the name at " + rows[2]);

        String[] lines = WrappingOptionPaneUI.wrap(WrappingOptionPaneUI.names(java.util.Collections.singletonList(
            "Grosse Dampflokomotive Baureihe 01")), MONO, letters(10)).split("\n");

        assertTrue(lines.length > 2, "control: a name wider than the line was not broken: " + String.join(" | ", lines));
        assertEquals(String.join("", lines).replace('\u00A0', ' '), "Grosse Dampflokomotive Baureihe 01",
            "a name wider than the line lost letters where it broke");
    }

    /**
     * A popup's cap grows with the interface scale: a long message wraps no wider than the cap at 100%, and at 150%
     * runs past it, up to one and a half times it.
     *
     * MUTATION: in `createUI`, wrap at `CAP` rather than `UIScale.scale(CAP)`, and at 150% the lines stop at 440 px.
     */
    @Test
    public void testTheCapGrowsWithTheScale() throws Exception
    {
        String text = "The layout was saved, but the copy in the backup folder could not be written because the disk"
            + " is full or the folder is read only, so free some room or choose another folder in the settings and"
            + " save the layout again before you close the program for the day.";
        int[] at100 = widestAndLines(text, "1.0"), at150 = widestAndLines(text, "1.5");
        int cap = WrappingOptionPaneUI.CAP;

        assertTrue(at100[1] > 1, "control: at 100% the message is one line, so nothing was wrapped");
        assertTrue(at100[0] <= cap, "at 100% a line is " + at100[0] + " px, over the " + cap + " px cap");
        assertTrue(at150[0] > cap && at150[0] <= cap * 3 / 2, "at 150% the widest line is " + at150[0]
            + " px, not between the " + cap + " px cap and one and a half times it");
    }

    /**
     * A message that starts a line with a name such as `<html>Big` shows it as it is, whole or in a list; a label the
     * application passes as HTML stays HTML (OB-651).
     *
     * MUTATION: in `createUI`, leave out `UiStyle.plain`, or drop `internallyCreated` beside it.
     */
    @Test
    public void testANameThatLooksLikeHtmlIsShownAsItIs()
    {
        List<String> drawn = onTheEventThread(() ->
        {
            Object[] message = {"<html>Big is moving.\n<html>Small", new JLabel("<html>Own")};
            JOptionPane pane = new JOptionPane(message, JOptionPane.PLAIN_MESSAGE);
            pane.setUI((javax.swing.plaf.OptionPaneUI) WrappingOptionPaneUI.createUI(pane));
            List<String> out = new ArrayList<>();
            for (JLabel each : support.Components.all(pane, JLabel.class, l -> l.getText() != null))
            {
                boolean html = each.getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey) != null;
                out.add((html ? "as HTML: " : "as it is: ") + each.getText());
            }
            return out;
        });

        assertEquals(drawn, java.util.Arrays.asList("as it is: <html>Big is moving.", "as it is: <html>Small",
            "as HTML: <html>Own"));
    }

    /** The widest line of text's popup at this interface scale and how many lines it has; the look is put back. */
    private static int[] widestAndLines(String text, String scale) throws Exception
    {
        String was = System.getProperty("flatlaf.uiScale");
        LookAndFeel look = UIManager.getLookAndFeel();

        try
        {
            return onTheEventThread(() ->
            {
                System.setProperty("flatlaf.uiScale", scale);
                com.formdev.flatlaf.FlatLightLaf.setup();
                JOptionPane pane = new JOptionPane(text, JOptionPane.PLAIN_MESSAGE);
                pane.setUI((javax.swing.plaf.OptionPaneUI) WrappingOptionPaneUI.createUI(pane));
                Font font = UIManager.getFont("OptionPane.messageFont");
                FontMetrics fm = pane.getFontMetrics(font != null ? font : UIManager.getFont("Label.font"));
                List<String> lines = new ArrayList<>();
                textOf(pane, lines);
                int widest = 0;
                for (String line : lines) widest = Math.max(widest, fm.stringWidth(line));
                return new int[] {widest, lines.size()};
            });
        }
        finally
        {
            onTheEventThread(() ->
            {
                if (was == null) System.clearProperty("flatlaf.uiScale");
                else System.setProperty("flatlaf.uiScale", was);
                UIManager.setLookAndFeel(look);
                return null;
            });
        }
    }

    /**
     * The text of a scrolling box (the route editor's help, a Details list) keeps the house inset from its border.
     *
     * MUTATION: in `DetailsArea.scrolling`, drop the `setBorder`, and the text touches the box (OB-515).
     */
    @Test
    public void testAScrollingBoxKeepsTheHouseInset()
    {
        javax.swing.JTextArea area = onTheEventThread(() ->
            (javax.swing.JTextArea) org.traincontrol.gui.widgets.DetailsArea.scrolling("Help more help", 20)
                .getViewport().getView());

        java.awt.Insets inset = area.getInsets();

        assertTrue(inset.left >= 6 && inset.right >= 6, "the text touches the box: " + inset);
    }

    /**
     * A Details list too long for its box shows whole lines under the box's top inset, so none is cut at its bottom.
     *
     * MUTATION: in `DetailsArea.scrolling`, leave `INSET` out of the viewport's height, and this fails.
     */
    @Test
    public void testADetailsBoxShowsWholeLines()
    {
        int[] box = onTheEventThread(() ->
        {
            List<String> lines = new ArrayList<>();

            for (int i = 0; i < 20; i++) lines.add("Entry " + i);

            javax.swing.JScrollPane scroll = support.Components.all(org.traincontrol.gui.widgets.DetailsArea.message(
                "Sentence", lines), javax.swing.JScrollPane.class, s -> true).get(0);
            java.awt.Component area = scroll.getViewport().getView();

            return new int[] { scroll.getViewport().getPreferredSize().height, area.getPreferredSize().height,
                ((javax.swing.JComponent) area).getInsets().top, area.getFontMetrics(area.getFont()).getHeight() };
        });

        assertTrue(box[0] < box[1], "precondition: the list fits its box, so nothing scrolls");
        assertEquals((box[0] - box[2]) % box[3], 0, "the box at " + box[0] + " px is not whole " + box[3]
            + " px lines under its " + box[2] + " px inset");
    }

    /**
     * A scrolling box looks like a text field: white inside, in a thin dark line, the text still off the line (MT-1094).
     *
     * MUTATION: in `DetailsArea.scrolling`, leave out the `setBorder` on the scroll pane or the white background, and
     * this fails.
     */
    @Test
    public void testAScrollingBoxIsWhiteInAThinDarkLine()
    {
        javax.swing.JScrollPane box = onTheEventThread(() ->
            org.traincontrol.gui.widgets.DetailsArea.scrolling("Help more help", 20));
        java.awt.Component area = box.getViewport().getView();

        assertTrue(area.isOpaque(), "the text area is see-through, so the box is not white");
        assertEquals(area.getBackground(), java.awt.Color.WHITE, "the text area is not white");
        assertEquals(box.getViewport().getBackground(), java.awt.Color.WHITE, "the space under a short text is not white");
        assertTrue(box.getBorder() instanceof javax.swing.border.LineBorder, "the box has no line: " + box.getBorder());

        javax.swing.border.LineBorder line = (javax.swing.border.LineBorder) box.getBorder();
        java.awt.Color c = line.getLineColor();

        assertEquals(line.getThickness(), 1, "the line is not thin");
        assertTrue(c.getRed() + c.getGreen() + c.getBlue() < 3 * 128, "the line is not dark: " + c);
    }

    /**
     * A copy out of a Details list, or the sentence over it, has plain spaces where the screen keeps a name whole with
     * no-break spaces, so the name pastes as itself into a name field or a filter.  Through the area's
     * handler, as Ctrl+C goes, into a clipboard of the test's own.
     *
     * MUTATION: in `DetailsArea.textArea`, leave out the `getSelectedText` override, and this fails.
     */
    @Test
    public void testACopyOutOfADetailsAreaHasPlainSpaces()
    {
        String name = WrappingOptionPaneUI.unbroken("75 407 DB");
        List<String[]> copies = onTheEventThread(() ->
        {
            List<String[]> out = new ArrayList<>();
            for (javax.swing.JTextArea area : support.Components.all(org.traincontrol.gui.widgets.DetailsArea.message(
                "Renamed " + name, java.util.Arrays.asList(name, name)), javax.swing.JTextArea.class, a -> true))
            {
                java.awt.datatransfer.Clipboard clipboard = new java.awt.datatransfer.Clipboard("test");
                area.selectAll();
                area.getTransferHandler().exportToClipboard(area, clipboard, javax.swing.TransferHandler.COPY);
                out.add(new String[] {area.getText(),
                    String.valueOf(clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor))});
            }
            return out;
        });

        assertEquals(copies.size(), 2, "precondition: not a sentence and a list");
        for (String[] copy : copies)
        {
            assertTrue(copy[0].contains(name), "precondition: the name is not kept whole on screen: " + copy[0]);
            assertEquals(copy[1], copy[0].replace('\u00A0', ' '), "a copy keeps the no-break spaces, so it pastes as"
                + " another name");
        }
    }

    /**
     * The selection itself has plain spaces: on Linux the caret puts it on the system selection, which a middle-click
     * pastes, without the TransferHandler (copyplain314-v1 B1).
     *
     * MUTATION: in `DetailsArea.textArea`, leave out the `getSelectedText` override, and this fails.
     */
    @Test
    public void testASelectionInADetailsAreaHasPlainSpaces()
    {
        String name = WrappingOptionPaneUI.unbroken("75 407 DB");
        String[] selected = onTheEventThread(() ->
        {
            javax.swing.JTextArea area = support.Components.all(org.traincontrol.gui.widgets.DetailsArea.message(
                "Renamed " + name, java.util.Collections.emptyList()), javax.swing.JTextArea.class, a -> true).get(0);
            area.selectAll();
            return new String[] {area.getText(), area.getSelectedText()};
        });

        assertTrue(selected[0].contains(name), "precondition: the name is not kept whole on screen: " + selected[0]);
        assertEquals(selected[1], "Renamed 75 407 DB", "the selection keeps the no-break spaces");
    }

    private static void textOf(Container c, List<String> lines)
    {
        for (Component child : c.getComponents())
        {
            if (child instanceof JLabel && ((JLabel) child).getText() != null && !((JLabel) child).getText().isEmpty())
            {
                lines.add(((JLabel) child).getText());
            }
            else if (child instanceof Container) textOf((Container) child, lines);
        }
    }
}
