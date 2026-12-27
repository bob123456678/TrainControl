package unit;

import java.awt.event.KeyEvent;
import javax.swing.JTextField;
import javax.swing.text.AbstractDocument;
import javax.swing.text.BadLocationException;
import javax.swing.text.Document;
import org.traincontrol.gui.util.TypedText;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `TypedText` on its own: digits-only fields, the train length box's document and `showAsIs` past it, and the key
 * checks of the number and name boxes.  Its integration tests are `ui.testStationSettingsWindow`'s length box claims
 * (MT-1178) and `ui.testTheLocomotiveSettingsWindow.testTheAddressBoxFiltersAndCapsWhatIsTyped`.
 */
public class testTypedText
{
    /** Types `text` at the end, one letter at a time, as keys would; what the document then holds. */
    private static String typed(Document document, String text) throws BadLocationException
    {
        for (char c : text.toCharArray()) document.insertString(document.getLength(), String.valueOf(c), null);
        return document.getText(0, document.getLength());
    }

    /** Pastes `text` at the end in one piece; what the document then holds. */
    private static String pasted(Document document, String text) throws BadLocationException
    {
        document.insertString(document.getLength(), text, null);
        return document.getText(0, document.getLength());
    }

    /** What a box holding `text` holds after a key is let go in it, `check` run as its key listener. */
    private static String afterAKey(String text, java.util.function.Consumer<KeyEvent> check)
    {
        JTextField box = new JTextField(text);
        check.accept(new KeyEvent(box, KeyEvent.KEY_RELEASED, 0, 0, KeyEvent.VK_A, 'a'));
        return box.getText();
    }

    /**
     * A digits-only field takes digits and nothing else, up to its limit, a replaced selection counted out; with no
     * limit any number; a paste over the limit is refused whole; the text it starts with is not filtered.
     *
     * MUTATION: in `digitsOnlyField`'s `fits`, drop the `after <= maxDigits` test, and the fifth digit is taken.
     */
    @Test
    public void testADigitsOnlyFieldTakesDigitsUpToItsLimit() throws Exception
    {
        JTextField year = TypedText.digitsOnlyField(null, 10, 4);

        assertEquals(typed(year.getDocument(), "19a8x5"), "1985");
        assertEquals(typed(year.getDocument(), "7"), "1985", "a fifth digit was taken");

        ((AbstractDocument) year.getDocument()).replace(0, 4, "2001", null);
        assertEquals(year.getText(), "2001", "four digits over the four selected were refused");

        JTextField three = TypedText.digitsOnlyField(null, 8, 3);
        assertEquals(pasted(three.getDocument(), "1234"), "", "a paste over the limit was not refused whole");

        JTextField unlimited = TypedText.digitsOnlyField("12", 6, 0);
        assertEquals(pasted(unlimited.getDocument(), "34567890"), "1234567890", "a field with no limit refused digits");
        assertEquals(pasted(unlimited.getDocument(), "1 2"), "1234567890", "a paste with a space was taken");

        assertEquals(TypedText.digitsOnlyField("abc", 4, 2).getText(), "abc", "the text it starts with was filtered");
    }

    /**
     * A train length box takes at most 5 digits, a paste that would pass 5 refused whole (MT-1178), or the word in any
     * case, in the language or in English, typed whole or letter by letter; nothing mixed, and no letters at all in a
     * box with no word.
     *
     * MUTATION: in `digitsOnlyDocument`, drop the 5-digit cap, and the sixth digit is taken.
     */
    @Test
    public void testALengthBoxTakesFiveDigitsOrTheWord() throws Exception
    {
        assertEquals(typed(TypedText.digitsOnlyDocument("Beliebig", "Any"), "123456"), "12345");

        Document twoDigits = TypedText.digitsOnlyDocument(null, null);
        typed(twoDigits, "12");
        assertEquals(pasted(twoDigits, "3456"), "12", "a paste past 5 digits was not refused whole");

        assertEquals(typed(TypedText.digitsOnlyDocument("Beliebig", "Any"), "bEL"), "bEL", "the word was refused");
        assertEquals(typed(TypedText.digitsOnlyDocument("Beliebig", "Any"), "aNyx"), "aNy",
            "the English word was refused, or taken with more after it");
        assertEquals(typed(TypedText.digitsOnlyDocument("Beliebig", "Any"), "1a"), "1", "digits and letters were mixed");
        assertEquals(typed(TypedText.digitsOnlyDocument(null, null), "Any"), "", "a box with no word took letters");
    }

    /**
     * `showAsIs` writes what the store holds, a length the box would not take typed included, and the box filters
     * typing again straight after.
     *
     * MUTATION: in `showAsIs`, leave out `asIs = true`, and a stored 123456 shows empty.
     */
    @Test
    public void testShowAsIsGoesPastTheFilterOnce() throws Exception
    {
        JTextField box = new JTextField(TypedText.digitsOnlyDocument(null, null), null, 5);

        TypedText.showAsIs(box, "123456");
        assertEquals(box.getText(), "123456");

        TypedText.showAsIs(box, "-5");
        assertEquals(box.getText(), "-5");

        box.setText("");
        assertEquals(typed(box.getDocument(), "12a3456"), "12345", "the filter did not come back after showAsIs");
    }

    /**
     * A key let go in a number box takes back what is not a digit, or for a hex box not a hex digit or x, and a minus
     * sign.
     *
     * MUTATION: in `validateInt`, leave out the hex letters, and a hex address loses its A to F.
     */
    @Test
    public void testAKeyLeavesOnlyWhatTheBoxTakes()
    {
        assertEquals(afterAKey("12g-ab!", e -> TypedText.validateInt(e, false)), "12");
        assertEquals(afterAKey("0x1Fg", e -> TypedText.validateInt(e, true)), "0x1F");
        assertEquals(afterAKey("-12", e -> TypedText.validateInt(e, false)), "12", "a minus sign was kept");
        assertEquals(afterAKey("123", e -> TypedText.validateInt(e, false)), "123", "a number was changed");
    }

    /**
     * A key let go in a box with a length cuts it to that length, keeping its start, from one character over on; a text
     * at the length or shorter is left alone.
     *
     * MUTATION: in `limitLength`, cut only past `maxLength + 1`, and a text one over its length is kept.
     */
    @Test
    public void testABoxIsCutToItsLength()
    {
        assertEquals(afterAKey("1234567", e -> TypedText.limitLength(e, 6)), "123456", "one over the length was kept");
        assertEquals(afterAKey("123456789", e -> TypedText.limitLength(e, 6)), "123456");
        assertEquals(afterAKey("123456", e -> TypedText.limitLength(e, 6)), "123456", "a text at the length was cut");
        assertEquals(afterAKey("12", e -> TypedText.limitLength(e, 6)), "12", "a short text was changed");
    }
}
