package ui;

import java.awt.Frame;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import support.Answering;
import support.Components;
import support.EditorWindow;
import support.Keys;
import support.MainWindow;
import support.Mouse;
import support.PageWindow;
import support.Railway;
import support.Settle;

/**
 * Show Addresses (D200) with an editor open: the main window's redraws leave the page the editor edits to the editor's
 * own Addresses box, while the menu still reaches every page and its windows, and the page takes the menu's setting
 * again once the editor closes.  On a copy of the frozen railway, the menu's Show Addresses off between claims.
 */
public class testShowAddressesWithAnEditorOpen
{
    private static final String PAGE = "1 - Main";
    private static final String LENGTHS_PREF = "autonomyEditorLengths";
    private static final String OTHER_PAGE = "2 - Bottom";

    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static boolean lastEditorWasAutonomy;
    private static boolean lengthsWereShown;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = Railway.open("live-snapshot");
        model = railway.model;
        ui = railway.ui;
        lastEditorWasAutonomy = TrainControlUI.getPrefs().getBoolean(Preference.EDIT_OPENS_AUTONOMY.key, false);
        lengthsWereShown = TrainControlUI.getPrefs().getBoolean(LENGTHS_PREF, false);
        Components.settle();
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        try
        {
            TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, lastEditorWasAutonomy);
            // Show Lengths too, which a claim ticks: the next class in the run reads it
            TrainControlUI.getPrefs().putBoolean(LENGTHS_PREF, lengthsWereShown);
        }
        finally
        {
            if (railway != null) railway.close();
        }
    }

    @BeforeMethod
    public void showTheMainPage() throws Exception
    {
        Components.select(pages(), PAGE);
        Settle.theDiagram(ui);
        assertFalse(Components.onTheEventThread(menu()::isSelected), "precondition: the menu's Show Addresses is on");
    }

    /** An editor left open is canceled, page windows closed, and the menu's Show Addresses put back off. */
    @AfterMethod(alwaysRun = true)
    public void putItBack() throws Exception
    {
        EditorWindow.cancel(editorOpen());

        Components.waitFor(() -> editButton().isEnabled(), 30000);
        Components.run(() ->
        {
            for (Frame frame : Frame.getFrames()) if (frame instanceof LayoutPopupWindow) frame.dispose();
        });

        if (Components.onTheEventThread(menu()::isSelected)) Components.press(menu());

        Settle.theDiagram(ui);
        Components.settle();
    }

    /**
     * The track editor's box ticked with the menu off, another page picked in the main window, then a square turned:
     * the editor still draws the addresses, and the next click on the box takes them off and unticks it.
     *
     * MUTATION: in `TrainControlUI.ensureShowLayoutPreference`, drop `page != editing`, and the turn draws no
     * addresses.
     */
    @Test(timeOut = 200000)
    public void testAPagePickedInTheMainWindowLeavesTheEditorsBoxAlone() throws Exception
    {
        LayoutEditor editor = theEditorTheEditButtonOpens(false);
        JCheckBox box = EditorWindow.addressesBox(editor);

        assertFalse(Components.onTheEventThread(box::isSelected), "precondition: the editor's box is ticked already");
        Components.press(box);
        Components.settle();

        int shown = addresses(editor);

        assertTrue(Components.onTheEventThread(box::isSelected) && shown > 0,
            "precondition: ticking the box showed no addresses (" + shown + ")");

        pickTheOtherPage();

        // Any edit draws the editor's diagram again
        LayoutLabel straight = Components.find(editor, LayoutLabel.class, l -> l.getComponent() != null
            && l.getComponent().getType() == LayoutDiagramComponent.componentType.STRAIGHT);

        Mouse.enter(straight);
        Keys.press(editor, KeyEvent.VK_R, InputEvent.CTRL_DOWN_MASK);

        assertTrue(Components.onTheEventThread(box::isSelected), "the page pick unticked the editor's box");
        assertEquals(addresses(editor), shown, "the editor's Addresses box is still ticked but its diagram lost its"
            + " addresses after a page was picked in the main window and a square turned");

        Components.press(box);
        Components.settle();

        assertFalse(Components.onTheEventThread(box::isSelected), "a click on the ticked box left it ticked");
        assertEquals(addresses(editor), 0, "a click that unticked the box left the addresses on the diagram");
    }

    /**
     * The menu's Show Addresses ticked while the track editor is open and the main window shows another page still
     * reaches the page window of the page being edited.
     *
     * MUTATION: in `TrainControlUI.ensureShowLayoutPreference`, spare the editor's page whatever `spareTheEditorsPage`
     * says, and the window shows no addresses.
     */
    @Test(timeOut = 200000)
    public void testTheMenuReachesTheWindowOfThePageBeingEdited() throws Exception
    {
        LayoutPopupWindow window = PageWindow.open(ui);

        Components.settle();
        assertEquals(addresses(window), 0, "precondition: the page window shows addresses with the menu off");

        theEditorTheEditButtonOpens(false);
        pickTheOtherPage();
        assertTrue(Components.onTheEventThread(menu()::isEnabled), "precondition: the menu item is grayed out with an"
            + " editor open");
        Components.press(menu());
        Settle.theDiagram(ui);
        Components.settle();
        Components.drain(10);

        assertTrue(addresses(window) > 0, "the menu's Show Addresses was ticked while the track editor was open, and"
            + " the page window of the page being edited shows no addresses");
    }

    /**
     * Addresses on and text off in the track editor are gone once it closes with nothing changed, from a page window
     * opened meanwhile too (OB-828).
     *
     * MUTATION: in `EditorWindows.closedAsOpened`, leave out `updatePopups`; in `LayoutEditor.closeUnread`, leave out
     * `setEditHideText`.
     */
    @Test(timeOut = 200000)
    public void testTheTrackEditorsViewGoesWithIt() throws Exception
    {
        LayoutEditor editor = theEditorTheEditButtonOpens(false);

        Components.press(EditorWindow.addressesBox(editor));
        Components.run(editor::hideTextLabels);
        Components.settle();

        LayoutPopupWindow window = PageWindow.open(ui);

        Components.settle();
        assertTrue(addresses(window) > 0, "precondition: the page window shows no addresses");
        assertTrue(model.getLayout(PAGE).getEditHideText(), "precondition: the text is not hidden");

        EditorWindow.cancel(editor);
        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "Edit did not come back");
        Settle.theDiagram(ui);
        Components.settle();

        assertEquals(addresses(window), 0, "the page window keeps the editor's addresses");
        assertFalse(model.getLayout(PAGE).getEditHideText(), "the track editor would open with its text hidden");
    }

    /**
     * The autonomy editor with its lengths shown, which turns its page's addresses off, and the menu's Show Addresses
     * on: a page picked in the main window leaves the editor's page without addresses, and once the editor closes the
     * page and its windows, old and new, show them again.
     *
     * MUTATION: leave out `ensureShowLayoutPreference(true)` in `TrainControlUI.repaintLayout`, and the page keeps its
     * addresses off after the editor closes.
     */
    @Test(timeOut = 200000)
    public void testThePageTakesTheMenusAddressesAgainAfterTheAutonomyEditor() throws Exception
    {
        Components.press(menu());
        Settle.theDiagram(ui);
        Components.settle();

        LayoutPopupWindow window = PageWindow.open(ui);

        Components.settle();

        int shown = addresses(window);

        assertTrue(shown > 0, "precondition: the page window shows no addresses with the menu on");

        LayoutEditor editor = theEditorTheEditButtonOpens(true);

        if (!Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor).getShowLengths().isSelected()))
        {
            Components.press(AutonomyEditorPanel.of(editor).getShowLengths());
            Components.settle();
        }

        assertFalse(model.getLayout(PAGE).getShowAddress(), "precondition: showing lengths left the page's addresses"
            + " on");

        pickTheOtherPage();
        assertFalse(model.getLayout(PAGE).getShowAddress(), "a page picked in the main window drew the autonomy"
            + " editor's page with addresses over its lengths");

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
        {
            Components.press(Components.withText(editor, I18n.t("ui.cancel")));
            assertTrue(Components.waitFor(() -> !editor.isDisplayable(), 10000), "Cancel did not close the editor");
        }

        Settle.theDiagram(ui);
        Components.settle();
        Components.drain(10);

        assertTrue(model.getLayout(PAGE).getShowAddress(), "the page the autonomy editor showed lengths on is left"
            + " without addresses after it closed, the menu's Show Addresses on");
        assertEquals(addresses(window), shown, "the page window open throughout lost its addresses");

        Components.select(pages(), PAGE);
        Settle.theDiagram(ui);

        LayoutPopupWindow fresh = PageWindow.open(ui);

        Components.settle();
        assertEquals(addresses(fresh), shown, "a page window opened after the autonomy editor closed shows no"
            + " addresses");
    }

    /** The editor the Edit button opens on the page shown, the autonomy editor or the track editor as asked. */
    private static LayoutEditor theEditorTheEditButtonOpens(boolean autonomy) throws Exception
    {
        TrainControlUI.getPrefs().putBoolean(Preference.EDIT_OPENS_AUTONOMY.key, autonomy);
        assertTrue(Components.waitFor(() -> editButton().isEnabled(), 30000), "the Edit button never came back");
        Components.press(editButton());
        assertTrue(Components.waitFor(() -> editorOpen() != null && (autonomy
            ? editorOpen().isAutonomyMode() && AutonomyEditorPanel.of(editorOpen()) != null
            : Components.find(editorOpen(), LayoutLabel.class, l -> l.getComponent() != null) != null), 30000),
            "the Edit button opened no editor");
        Components.settle();

        LayoutEditor editor = editorOpen();

        assertEquals(editor.isAutonomyMode(), autonomy, "the Edit button opened the other editor");

        return editor;
    }

    /**
     * A link has no accessory address: with Show Addresses on, a page window draws an address on every clickable
     * square but its links, which showed their target page's name.
     *
     * MUTATION: in `LayoutGrid`, drop `!c.isLink()` from the address labels' condition, and the links get one.
     */
    @Test(timeOut = 200000)
    public void testALinkShowsNoAddress() throws Exception
    {
        LayoutPopupWindow window = PageWindow.open(ui);

        Components.settle();
        Components.press(menu());
        Settle.theDiagram(ui);
        Components.settle();
        Components.drain(10);

        int links = Components.onTheEventThread(() -> Components.all(window, LayoutLabel.class, each ->
            each.getComponent() != null && each.getComponent().isLink() && each.getComponent().isClickable()).size());
        int others = Components.onTheEventThread(() -> Components.all(window, LayoutLabel.class, each ->
            each.getComponent() != null && !each.getComponent().isLink() && !each.getComponent().isText()
            && each.getComponent().isClickable()).size());

        assertTrue(links > 0 && others > 0, "precondition: the page has " + links + " links and " + others
            + " other squares to address");
        assertEquals(addresses(window), others, "the page window's addresses are not one for each square but a link");
    }

    private static void pickTheOtherPage() throws Exception
    {
        assertTrue(Components.onTheEventThread(pages()::isEnabled), "precondition: the page list is grayed out with an"
            + " editor open");
        Components.select(pages(), OTHER_PAGE);
        Settle.theDiagram(ui);
        Components.settle();
    }

    private static int addresses(Window window)
    {
        return Components.all(window, AddressLabel.class, each -> each.isShowing()).size();
    }

    private static JComboBox<?> pages()
    {
        return MainWindow.part(ui, "LayoutList");
    }

    private static AbstractButton menu()
    {
        return MainWindow.part(ui, "menuItemShowLayoutAddresses");
    }

    private static AbstractButton editButton()
    {
        return Components.withText(ui, I18n.t("ui.main.editLayout"));
    }

    /** The editor open, or null. */
    private static LayoutEditor editorOpen()
    {
        List<LayoutEditor> open = EditorWindow.editors();

        return open.isEmpty() ? null : open.get(0);
    }
}
