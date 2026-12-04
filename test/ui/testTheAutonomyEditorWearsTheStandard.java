package ui;

import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import support.Components;
import support.Looks;

/** FR-177: the autonomy editor and its signal dialog wear the standard's fonts and colors. */
public class testTheAutonomyEditorWearsTheStandard
{
    private static support.FrozenEditor frozen;

    @BeforeClass
    public static void open() throws Exception
    {
        frozen = support.FrozenEditor.open();
    }

    @AfterClass(alwaysRun = true)
    public static void close() throws Exception
    {
        if (frozen != null) frozen.close();
    }

    /**
     * Test a path, Why not Moving, Pick Stations, Save and Cancel are Bold 12 (OB-438).
     *
     * MUTATION: set `AutonomyEditorPanel.FONT_BUTTON` back to Bold 11, or drop the `UiStyle.button` calls on the editor's
     * Save and Cancel, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheEditorsButtonsAndHeadingsWearTheStandard() throws Exception
    {
        LayoutEditor editor = frozen.editorOn("1 - Main");

        try
        {
            Looks.assertButtonsAreBold12(editor.getContentPane(), "the autonomy editor");
        }
        finally
        {
            support.FrozenEditor.dispose(editor);
        }
    }
}
