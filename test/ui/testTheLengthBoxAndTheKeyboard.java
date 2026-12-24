package ui;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import javax.swing.AbstractButton;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.StationDoors;

/**
 * Station Settings' length box and the keyboard (FR-234): its focus ring, a field still being typed in, Control+Enter
 * (FR-200), and a refused length that stops a hand-over to the editor (OB-571).  They ask which component has the keyboard, which belongs to the whole desktop, so the class runs in the
 * serial lane.
 *
 * @author Adam
 */
public class testTheLengthBoxAndTheKeyboard
{
    private static support.FrozenEditor frozen;
    private static LayoutEditor editor;
    private static StationSettingsWindow window;
    private static TileKey station;

    /** One window on a plain named station, for every claim: only the last, which closes it, writes the draft. */
    @BeforeClass
    public static void openTheWindow() throws Exception
    {
        frozen = support.FrozenEditor.open();
        editor = frozen.editorOn("1 - Main");

        AutonomySession session = frozen.session;
        station = Components.onTheEventThread(() -> session.getReducer().getPoints().keySet().stream()
            .filter(each -> "1 - Main".equals(each.getPage()) && session.getStore().isStation(each)
                && !session.stations().isTurnAround(each) && session.getStore().getPointName(each) != null)
            .findFirst().orElseThrow(() -> new AssertionError("precondition: no plain named station")));

        window = StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)), station);
    }

    @AfterClass(alwaysRun = true)
    public static void closeTheWindow() throws Exception
    {
        try
        {
            if (window != null) StationDoors.close(window);

            support.FrozenEditor.dispose(editor);
        }
        finally
        {
            if (frozen != null) frozen.close();
        }
    }

    /**
     * The length box wears FlatLaf's focus ring while its field has the keyboard, and not while Name has it: FlatLaf
     * rings a spinner only for its own kind of editor.
     *
     * MUTATION: drop the "JComponent.focusOwner" client property in `StationSettingsForm.lengthArrows`, and this
     * fails.
     */
    @Test(timeOut = 120000)
    public void testTheLengthBoxRingsWhileItHasTheKeyboard() throws Exception
    {
        JSpinner box = StationDoors.part(window, "station.maxLengthArrows", JSpinner.class);

        giveTheKeyboard("station.maxLength");

        assertTrue(Components.onTheEventThread(() -> com.formdev.flatlaf.ui.FlatSpinnerUI.isPermanentFocusOwner(box)),
            "the length box wears no focus ring while its field has the keyboard");

        giveTheKeyboard("station.name");

        assertFalse(Components.onTheEventThread(() -> com.formdev.flatlaf.ui.FlatSpinnerUI.isPermanentFocusOwner(box)),
            "the length box wears the focus ring while Name has the keyboard");
    }

    /**
     * A press away from a field still being typed in applies it but leaves its text as typed, a trailing space too, so
     * the typing goes on where it was; Enter then shows it as stored.
     *
     * MUTATION: have `StationSettingsWindow.commit` put the stored text back whatever holds the keyboard, and the press
     * away trims the name being typed.
     */
    @Test(timeOut = 120000)
    public void testAPressAwayLeavesANameBeingTyped() throws Exception
    {
        JTextField name = giveTheKeyboard("station.name");
        String stored = Components.onTheEventThread(name::getText);

        Components.onTheEventThread(() -> { name.setText(stored + " "); return null; });

        support.Mouse.press(Components.find(window.getContentPane(), javax.swing.JLabel.class,
            l -> I18n.t("autosetup.ui.stationMatrixHeading").equals(l.getText())), java.awt.event.MouseEvent.BUTTON1);
        StationDoors.current(window);

        assertTrue(Components.onTheEventThread(name::isFocusOwner), "precondition: the press took the keyboard from Name");
        assertEquals(Components.onTheEventThread(name::getText), stored + " ", "a press away trimmed the name being typed");

        Components.onTheEventThread(() -> { name.postActionEvent(); return null; });
        StationDoors.current(window);

        assertEquals(Components.onTheEventThread(name::getText), stored, "Enter did not show the name as stored");
    }

    /**
     * Control+Enter in the length box is Done Editing (FR-200): the length typed, with no Enter of its own, is applied
     * and the window closes.
     *
     * MUTATION: drop the Control+Enter binding from `StationWindowBase`, and nothing is applied.
     */
    @Test(timeOut = 120000, priority = 1)
    public void testControlEnterIsDoneEditing() throws Exception
    {
        JTextField length = giveTheKeyboard("station.maxLength");

        Components.onTheEventThread(() -> { length.setText("43"); return null; });

        support.Keys.chord(length, java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.CTRL_DOWN_MASK);

        assertEquals(Double.parseDouble(String.valueOf(frozen.session.stations().getPointProperty(station, "maxTrainLength"))), 43.0,
            "Control+Enter did not apply the length typed");

        assertFalse(Components.onTheEventThread(window::isShowing), "Control+Enter left the window open");

        window = null;
    }

    /**
     * The length box takes digits only, typed or pasted, at most 5 of them, and still shows Any (OB-575, MT-1178): "-5" typed
     * is 5.
     *
     * MUTATION: build `StationSettingsWindow.maxLength` without `TypedText.digitsOnlyDocument`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheLengthBoxTakesDigitsOnly() throws Exception
    {
        JTextField length = StationDoors.part(window, "station.maxLength", JTextField.class);
        String was = Components.onTheEventThread(length::getText);

        Components.onTheEventThread(() ->
        {
            length.selectAll();
            for (char c : "-5".toCharArray())
            {
                length.dispatchEvent(new java.awt.event.KeyEvent(length, java.awt.event.KeyEvent.KEY_TYPED,
                    System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, c));
            }
            return null;
        });

        assertEquals(Components.onTheEventThread(length::getText), "5", "the length box took a typed minus");

        Components.onTheEventThread(() -> { length.selectAll(); length.replaceSelection("-7a"); return null; });

        assertEquals(Components.onTheEventThread(length::getText), "5", "the length box took a pasted minus or letter");

        Components.onTheEventThread(() -> { length.setText("12345"); length.replaceSelection("6"); return null; });

        assertEquals(Components.onTheEventThread(length::getText), "12345", "the length box took a sixth digit");

        for (String[] mixed : new String[][] { { "Any", "8" }, { "An", "1" }, { "12", "\u0664" } })
        {
            Components.onTheEventThread(() ->
            {
                length.setText(mixed[0]);
                length.replaceSelection(mixed[1]);
                return null;
            });

            assertEquals(Components.onTheEventThread(length::getText), mixed[0], "the length box took the mixed text " + mixed[0] + mixed[1]);
        }

        Components.onTheEventThread(() -> { length.setText(I18n.t("autosetup.ui.stationLengthAny")); return null; });

        assertEquals(Components.onTheEventThread(length::getText), I18n.t("autosetup.ui.stationLengthAny"),
            "the length box no longer shows Any");

        Components.onTheEventThread(() -> { length.setText(was); return null; });
    }

    /**
     * The Control+B Maximum Train Length prompt takes digits and Any only (MT-1178, D395): a "-" or a
     * letter typed into it is not taken, so no "not a number" message follows, and a number is stored, and Any clears it.
     *
     * MUTATION: ask `EditorPrompts.promptNumber` with a plain `JOptionPane.showInputDialog` again, and a typed "-5" or
     * "abc" is taken and refused by a second box.
     */
    @Test(timeOut = 120000)
    public void testTheMaximumPromptTakesDigitsOnly() throws Exception
    {
        org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
        Object was = frozen.session.stations().getPointProperty(station, "maxTrainLength");

        for (String[] typed : new String[][] { { "-5", null }, { "abc", null }, { "37", "37" }, { "Any", "null" } })
        {
            try (Answering answering = Answering.start(message -> Answering.type(typed[0])))
            {
                Components.onTheEventThread(() -> { panel.promptMaxTrainLengthFor(station); return null; });

                assertEquals(answering.asked().size(), 1, "\"" + typed[0] + "\" was taken by the prompt, and refused after: "
                    + answering.asked());
            }

            if (typed[1] != null)
            {
                assertEquals(String.valueOf(frozen.session.stations().getPointProperty(station, "maxTrainLength")), typed[1],
                    "\"" + typed[0] + "\" was not stored");
            }
        }

        frozen.session.stations().setPointProperty(station, "maxTrainLength", was);
    }

    /**
     * The Control+B question starts on the stored length as it is, one over 5 digits too, and OK keeps it; Cancel
     * stores nothing typed and says nothing.
     *
     * MUTATION: have `EditorPrompts.promptNumber` write its first text with `setText`, show `unset` whatever is stored,
     * or store on Cancel, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheMaximumPromptStartsOnTheStoredLength() throws Exception
    {
        org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel panel = Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor));
        Object was = frozen.session.stations().getPointProperty(station, "maxTrainLength");
        String[] shown = new String[1];

        try
        {
            frozen.session.stations().setPointProperty(station, "maxTrainLength", 123456);

            try (Answering answering = Answering.start(message -> Answering.pressAt(0))
                .looking(dialog -> shown[0] = Components.find(dialog, JTextField.class, f -> true).getText()))
            {
                Components.onTheEventThread(() -> { panel.promptMaxTrainLengthFor(station); return null; });

                assertEquals(answering.asked().size(), 1, "OK on the length shown was refused: " + answering.asked());
            }

            assertEquals(shown[0], "123456", "the question did not start on the stored length");
            assertEquals(String.valueOf(frozen.session.stations().getPointProperty(station, "maxTrainLength")), "123456",
                "OK on the length shown did not keep it");

            try (Answering answering = Answering.start(message -> Answering.pressAt(1))
                .looking(dialog -> Components.find(dialog, JTextField.class, f -> true).setText("80")))
            {
                Components.onTheEventThread(() -> { panel.promptMaxTrainLengthFor(station); return null; });

                assertEquals(answering.asked().size(), 1, "Cancel was followed by another question: " + answering.asked());
            }

            assertEquals(String.valueOf(frozen.session.stations().getPointProperty(station, "maxTrainLength")), "123456",
                "Cancel stored what was typed");
        }
        finally
        {
            frozen.session.stations().setPointProperty(station, "maxTrainLength", was);
        }
    }

    /**
     * From the track diagram, a guard pencil pressed while the length box shows a refused value does not hand over to the
     * editor: no editor, no "Close the editor first" box, and the value stays to be corrected, keyboard in the box or not.
     *
     * MUTATION: drop the `refusesAValue` stop from `AutonomyEditorPanel.handedToTheEditor`, and this fails.
     */
    @Test(timeOut = 180000, priority = 2)
    public void testARefusedLengthStopsAGuardPencilsHandOver() throws Exception
    {
        aRefusedLengthStopsTheHandOver("station.exitGuardChange", true);
        aRefusedLengthStopsTheHandOver("station.exitGuardChange", false);
    }

    /**
     * The same for `Pick on the Diagram...` in the Closed while occupied list.
     *
     * MUTATION: drop the `refusesAValue` stop from `AutonomyEditorPanel.handedToTheEditor`, and this fails.
     */
    @Test(timeOut = 180000, priority = 2)
    public void testARefusedLengthStopsPickOnTheDiagramsHandOver() throws Exception
    {
        aRefusedLengthStopsTheHandOver("station.unavailableChoose", true);
        aRefusedLengthStopsTheHandOver("station.unavailableChoose", false);
    }

    /** Station Settings from the track diagram, a refused length typed and Enter, then the pencil pressed. */
    private static void aRefusedLengthStopsTheHandOver(String pencil, boolean withTheKeyboard) throws Exception
    {
        final TrainControlUI ui = frozen.ui;
        final String how = pencil + (withTheKeyboard ? " with the keyboard in the length box" : "");
        final String editorOpen = I18n.t("autosetup.ui.menuEditorOpen");

        if (window != null) StationDoors.close(window);
        support.FrozenEditor.dispose(editor);
        editor = null;
        // A bare dispose does not give Edit back as closing an editor does
        javax.swing.SwingUtilities.invokeAndWait(() -> ui.editorWindows().setEditLayoutEnabled(true));
        Components.onTheEventThread(() ->
        {
            Components.withText(ui.buildAutonomyTileMenu(station), I18n.t("autosetup.ui.menuStationSettings")).doClick();
            return null;
        });
        window = StationDoors.showing(StationSettingsWindow.class);
        StationDoors.current(window);

        try (Answering answering = Answering.start(message -> message.contains(editorOpen) ? Answering.pressAt(0)
            : Answering.press(I18n.t("autosetup.ui.optionPickBlockerOnDiagram"))))
        {
            if (withTheKeyboard) giveTheKeyboard("station.maxLength");
            StationDoors.unfilter(window, "station.maxLength");
            StationDoors.typeAndEnter(window, "station.maxLength", "99999999999");
            Components.press(StationDoors.part(window, pencil, AbstractButton.class));
            // Time for the editor's posted build and the hand-over's callback, had it gone ahead
            Components.waitFor(() -> Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()), 3000);
            Components.settle();

            assertFalse(answering.asked().stream().anyMatch(each -> each.contains(editorOpen)), how + " showed " + answering.asked());
            assertFalse(Components.onTheEventThread(() -> ui.editorWindows().isLayoutEditorOpen()), how + " opened the editor");
            assertNull(StationDoors.guardWindow(), how + " opened the guard window");
            assertTrue(Components.onTheEventThread(window::isDisplayable), how + " closed the window");
            assertEquals(Components.onTheEventThread(() -> StationDoors.part(window, "station.maxLength", JTextField.class).getText()),
                "99999999999", how + " lost the refused value");
        }
        finally
        {
            support.AskingWindows.closeEveryDialog();
            support.FrozenEditor.dispose((LayoutEditor) support.Reflect.get(TrainControlUI.class, ui, "openEditor"));
            if (window != null) StationDoors.close(window);
            window = null;
            frozen.putBack();
        }
    }

    /** Hands a named field the keyboard, the window brought to the front for it; the field. */
    private static JTextField giveTheKeyboard(String fieldName)
    {
        JTextField field = StationDoors.part(window, fieldName, JTextField.class);

        Components.onTheEventThread(() -> { window.toFront(); field.requestFocus(); return null; });

        assertTrue(Components.waitFor(() -> Components.onTheEventThread(field::isFocusOwner), 10000),
            "precondition: " + fieldName + " never took the keyboard");

        Components.settle();

        return field;
    }
}
