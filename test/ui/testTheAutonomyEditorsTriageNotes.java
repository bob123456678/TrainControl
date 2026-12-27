package ui;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.ListModel;
import javax.swing.SwingUtilities;
import javax.swing.border.TitledBorder;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotEquals;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.testng.SkipException;
import org.json.JSONObject;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileAnnotation;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.util.I18n;
import support.AutonomyPanel;
import support.Components;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.Keys;
import support.LayoutSandbox;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.Pixels;
import support.Questions;
import support.Reflect;
import support.StandingTrain;
import support.StationDoors;

/**
 * The owner's notes from testing the autonomy editor (MT-889, MT-890, OB-436, OB-437, OB-438, MT-948, OB-441,
 * MT-956, MT-961), each pressed on the frozen railway as a user presses it.
 */
public class testTheAutonomyEditorsTriageNotes extends FrozenWindowTest
{
    private static final String PAGE = "1 - Main";

    /** The snapshot's excluded pages (2, 3 and 4), put back after every claim. */
    private static Set<String> asLoaded;

    private AutonomyEditorPanel panel;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        use(FrozenEditor.open());

        asLoaded = new LinkedHashSet<>(excluded());
    }

    @BeforeMethod
    public void openTheEditor() throws Exception
    {
        frozen.putBack();

        openAnEditor();

        Components.run(() -> editor.setBounds(60, 40, 1500, 900));
    }

    private void openAnEditor()
    {
        editor = frozen.editorOn(PAGE);
        panel = Components.onTheEventThread(() -> AutonomyPanel.in(editor));
    }

    @AfterMethod(alwaysRun = true)
    public void closeTheEditor() throws Exception
    {
        Questions.closeAll();

        FrozenEditor.dispose(editor);

        editor = null;

        excluded().clear();
        excluded().addAll(asLoaded);
    }

    // ------------------------------------------------------------------------------------------------ MT-889

    /**
     * The filter's clear X sits inside the text field and shows only while there is text.
     *
     * MUTATION: add the clear button to the row beside the field instead of giving it to the field as its trailing
     * component, or drop its `setVisible`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheFilterCrossIsInsideTheBox() throws Exception
    {
        JTextField field = filterBox();
        JButton cross = Components.inside(field, JButton.class);

        assertNotNull(cross, "the clear X is not inside the filter field");
        assertFalse(Components.onTheEventThread(cross::isVisible), "the X shows with nothing to clear");

        Components.run(() -> field.setText("a"));

        assertTrue(Components.onTheEventThread(cross::isVisible), "the X is not shown beside typed text");

        layOut();

        int right = Components.onTheEventThread(() -> SwingUtilities.convertPoint(cross, cross.getWidth(), 0, field).x);

        assertTrue(right <= field.getWidth(), "the X ends past the field's right end");

        Components.run(cross::doClick);

        assertEquals(field.getText(), "", "the X did not clear the box");
    }

    // ------------------------------------------------------------------------------------------------ FR-217

    private JTextField filterBox()
    {
        return Components.inside(panel.getFindingsBox(), JTextField.class);
    }

    /** Whether the box paints anything its caption adds: its picture with the caption differs from one without. */
    private static boolean showsACaption(JTextField field)
    {
        return Components.onTheEventThread(() ->
        {
            Object caption = field.getClientProperty("JTextField.placeholderText");

            BufferedImage with = paint(field);

            field.putClientProperty("JTextField.placeholderText", null);

            BufferedImage without = paint(field);

            field.putClientProperty("JTextField.placeholderText", caption);

            return Pixels.differing(with, without) > 0;
        });
    }

    private static BufferedImage paint(JTextField field)
    {
        return Pixels.on(Color.BLACK, Math.max(1, field.getWidth()), Math.max(1, field.getHeight()), field::paint);
    }

    /**
     * An empty filter box shows "Filter" as a caption that is not its text, there is no Filter: label, and the list
     * is unfiltered.
     *
     * MUTATION: put "Filter" into the box as its text, drop the placeholder property, or bring the label back, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testAnEmptyFilterBoxShowsTheCaptionAndFiltersNothing() throws Exception
    {
        JTextField field = filterBox();

        layOut();

        assertEquals(Components.onTheEventThread(field::getText), "", "the box's text");
        assertEquals(Components.onTheEventThread(() -> field.getClientProperty("JTextField.placeholderText")),
            I18n.t("autosetup.ui.captionFilterFindings"), "the caption");
        assertTrue(showsACaption(field), "the empty box paints no caption");
        assertEquals(Components.onTheEventThread(() -> field.getAccessibleContext().getAccessibleName()),
            I18n.t("autosetup.ui.captionFilterFindings"), "the box's accessible name");

        assertNull(Components.inside(panel.getFindingsBox(), javax.swing.JLabel.class), "a Filter: label is still there");

        assertTrue(AutonomyPanel.findings(panel).size() > 2, "precondition: the check found nothing to list");
        assertEquals(panel.getFindingFilter(), "", "the text the filter reads");
    }

    /**
     * Typing hides the caption and filters; emptying the box brings the caption and the whole list back.
     *
     * MUTATION: keep the caption over typed text, or take it away once the box has been typed in, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTypingHidesTheCaptionAndEmptyingBringsItBack() throws Exception
    {
        JTextField field = filterBox();

        layOut();

        List<String> all = AutonomyPanel.findings(panel);

        Components.run(() -> field.setText("zzzzqqq"));

        assertFalse(showsACaption(field), "the caption is still painted over typed text");
        assertEquals(panel.getFindingFilter(), "zzzzqqq", "the text read is not what was typed");
        assertTrue(AutonomyPanel.findings(panel).size() < all.size(), "typing did not filter the list");

        Components.run(() -> field.setText(""));

        assertTrue(showsACaption(field), "the caption did not come back when the box was emptied");
        assertEquals(panel.getFindingFilter(), "", "the text read after emptying");
        assertEquals(AutonomyPanel.findings(panel), all, "emptying the box did not bring the whole list back");
    }

    /**
     * The box sits under the list and over the warning bar, with the list's left and right edges.
     *
     * MUTATION: put the box back over the list, or give its row a side inset, and this fails.
     */
    @Test(timeOut = 120000)
    public void testTheFilterBoxIsBelowTheListAboveTheBarAndAlignedToTheList() throws Exception
    {
        JTextField field = filterBox();

        layOut();

        Component list = panel.getFindingsPanel();
        Component bar = panel.getBanner();

        assertTrue(top(field) >= top(list) + Components.onTheEventThread(list::getHeight),
            "the box is not below the list");
        assertTrue(top(field) + Components.onTheEventThread(field::getHeight) <= top(bar),
            "the box is not above the warning bar");
        assertEquals(left(field), left(list), "the box's left edge is not the list's");
        assertEquals(left(field) + Components.onTheEventThread(field::getWidth),
            left(list) + Components.onTheEventThread(list::getWidth), "the box's right edge is not the list's");
    }

    /**
     * The filter box sits inside the Things to look at frame, with the list: the frame's titled border is on the panel
     * that holds both, and the box lies within the frame's padding (MT-1034, Adam: "inside the \"things to look at\"
     * frame").
     *
     * MUTATION: put the titled border back on the list's scroll pane, and the box is outside the frame.
     */
    @Test(timeOut = 120000)
    public void testTheFilterBoxIsInsideTheThingsToLookAtFrame() throws Exception
    {
        JTextField field = filterBox();

        layOut();

        JComponent frame = panel.getFindingsBox();

        assertTrue(Components.onTheEventThread(() -> frame.getBorder() instanceof TitledBorder),
            "the frame holding the list does not carry the Things to look at title");
        assertTrue(Components.onTheEventThread(() -> SwingUtilities.isDescendingFrom(panel.getFindingsPanel(), frame)),
            "the list is not inside the frame");

        Rectangle inner = Components.onTheEventThread(() ->
        {
            Insets in = frame.getInsets();

            return new Rectangle(in.left, in.top, frame.getWidth() - in.left - in.right,
                frame.getHeight() - in.top - in.bottom);
        });
        Rectangle box = Components.onTheEventThread(() ->
            SwingUtilities.convertRectangle(field.getParent(), field.getBounds(), frame));

        assertTrue(inner.contains(box), "the filter box " + box + " is not inside the frame's padding " + inner);
    }

    // ------------------------------------------------------------------------------------------------ MT-890

    /**
     * A one-page list is eight rows tall by default, and a blue Station Tools heading with a heading's air above and
     * below sits between Why Not Moving? and Bulk Edit....
     *
     * MUTATION: set `LayoutEditor.SIDEBAR_ROWS_AT_LEAST` back to 6, drop the heading, or put it under the button, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testThePageListIsEightRowsAndStationToolsHeadsBulkEdit() throws Exception
    {
        assertEquals(LayoutEditor.SIDEBAR_ROWS_AT_LEAST, 8, "the page list's default rows");

        layOut();

        JLabel heading = Components.find(panel, JLabel.class, l -> I18n.t("autosetup.ui.headingStationTools").equals(l.getText()));
        AbstractButton bulk = StationDoors.part(panel, "autonomy.pickStations", AbstractButton.class);

        assertNotNull(heading, "no Station Tools heading");
        assertEquals(I18n.t("autosetup.ui.headingStationTools"), "Station Tools");
        assertEquals(heading.getForeground(), UiStyle.BLUE, "Station Tools is not a blue heading");
        assertEquals(heading.getFont(), UiStyle.LABEL_FONT);

        Insets air = heading.getInsets();

        assertEquals(air.top, LayoutEditor.HEADING_GAP + 6, "the air above the heading");
        assertEquals(air.bottom, LayoutEditor.HEADING_GAP, "the air below the heading");

        int headingY = Components.onTheEventThread(() -> SwingUtilities.convertPoint(heading, 0, 0, panel).y);
        int bulkY = Components.onTheEventThread(() -> SwingUtilities.convertPoint(bulk, 0, 0, panel).y);
        int whyBottom = Components.onTheEventThread(() ->
        {
            Component why = Components.withText(panel, I18n.t("autosetup.ui.toolWhy"));

            return why == null ? Integer.MAX_VALUE : SwingUtilities.convertPoint(why, 0, why.getHeight(), panel).y;
        });

        assertTrue(headingY < bulkY, "Station Tools is not above Bulk Edit...");
        assertTrue(headingY + heading.getHeight() <= bulkY, "Station Tools overlaps Bulk Edit...");
        assertTrue(whyBottom <= headingY, "Station Tools is not under Why Not Moving?");
    }

    // ------------------------------------------------------------------------------------------------ OB-438

    /**
     * The column is headed Check Paths in every language, Test a Path and Why Not Moving? stand in it with no radios
     * under them (FR-221; D172's Auto Path and Manual Path are retired, their words gone from every language), and the
     * buttons share the left edge of Bulk Edit... below.
     *
     * MUTATION: put `autosetup.ui.titleCap` back to Debugging Tools, or put a radio back under Why Not Moving?, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testPathDebuggingHasNoPathTypeAndItsButtonsAreAligned() throws Exception
    {
        assertEquals(I18n.t("autosetup.ui.titleCap"), "Check Paths");

        // Each language's heading before D172: none may come back.  Nor may the retired radios' words.
        String[] old = {"da|Debug-v\u00e6rkt\u00f8jer", "de|Debugging-Werkzeuge", "es|Herramientas de depuraci\u00f3n",
            "fr|Outils de d\u00e9bogage", "it|Strumenti di debug", "nl|Debughulpmiddelen", "pl|Narz\u0119dzia debugowania"};

        for (String each : old)
        {
            String[] language = each.split("\\|");

            ResourceBundle bundle = ResourceBundle.getBundle("org.traincontrol.resources.messages",
                new Locale(language[0]));

            String now = bundle.getString("autosetup.ui.titleCap");

            assertNotEquals(now, language[1], language[0] + " autosetup.ui.titleCap is still the old " + now);
            assertFalse(now.toLowerCase().contains("autonom"), language[0] + " still calls the column Autonomy Tools: "
                + now);

            for (String retired : new String[] {"autosetup.ui.pathTypeAuto", "autosetup.ui.pathTypeManual",
                "autosetup.ui.tooltipPathType"})
            {
                assertFalse(bundle.containsKey(retired), language[0] + " still has " + retired + " (FR-221)");
            }
        }

        layOut();

        Component why = Components.withText(panel, I18n.t("autosetup.ui.toolWhy"));
        Component test = Components.withText(panel, I18n.t("autosetup.ui.toolTest"));

        assertNull(Components.find(panel, JRadioButton.class, null), "a radio is still in the column (FR-221)");

        int edge = left(test);

        assertEquals(left(why), edge, "Why Not Moving? is not flush with Test a Path");
        assertEquals(left(StationDoors.part(panel, "autonomy.pickStations", Component.class)), edge,
            "Bulk Edit... is not flush with Test a Path");

        assertTrue(top(why) - (top(test) + Components.onTheEventThread(test::getHeight)) < 10,
            "something stands between Test a Path and Why Not Moving?");
    }

    // ------------------------------------------------------------------------------------------------ OB-437

    /**
     * Station Settings is the first item under the station's name, whether or not a train stands there; the train's
     * items come after it behind a divider.
     *
     * MUTATION: put the Settings item back after the Active and facing items in `EditorTileMenus.buildTileMenu`, and
     * this fails on the station with a train.
     */
    @Test(timeOut = 120000)
    public void testStationSettingsIsRightUnderTheNameWithOrWithoutATrain() throws Exception
    {
        List<TileKey> stations = stations();
        TileKey empty = stations.get(stations.size() - 1);
        TileKey occupied = stations.get(0);

        String train = StandingTrain.standingNowhere(model, session);

        StandingTrain.standOn(model, session, train, occupied);

        for (TileKey at : new TileKey[] {empty, occupied})
        {
            JPopupMenu menu = Components.onTheEventThread(() ->
                panel.buildTileMenu(at, session.getGraph().getTiles().get(at)));

            List<Component> parts = Arrays.asList(menu.getComponents());

            assertTrue(parts.get(0) instanceof AbstractButton || parts.get(0) instanceof JLabel
                || parts.get(0) instanceof JMenuItem, "the menu starts with something unexpected");

            assertTrue(parts.get(1) instanceof JSeparator, "the name is not followed by its divider");
            assertEquals(((JMenuItem) parts.get(2)).getText(), I18n.t("autosetup.ui.menuStationSettings"),
                "Station Settings is not the first item under the name at " + at + " (train " + (at == occupied) + ")");
            assertTrue(parts.get(3) instanceof JSeparator, "Settings is not followed by a divider");
        }
    }

    // ------------------------------------------------------------------------------------------------ OB-436

    /**
     * The guard rows are labeled Exit guard signal and Entry guard signal; a press anywhere in the window that takes no
     * typing applies the Maximum train length and the table's hover follows at once (FR-226); a blank field with several
     * stations picked writes nothing.
     *
     * MUTATION: put the labels back to Exit guard and Entry guard, drop `StationSettingsWindow.pressAway`, or have a
     * blank several-stations field write 0, and this fails.
     */
    @Test(timeOut = 180000)
    public void testGuardLabelsAndClickingAwayAppliesTheLength() throws Exception
    {
        TileKey square = stations().get(0);

        StationSettingsWindow window = StationDoors.open(panel, square);

        assertEquals(I18n.t("autosetup.ui.stationExitGuard"), "Exit guard signal");
        assertEquals(I18n.t("autosetup.ui.stationEntryGuard"), "Entry guard signal");
        assertNotNull(Components.find(window.getContentPane(), JLabel.class, l -> l.getText() != null && "Exit guard signal".equals(UiStyle.withoutColon(l.getText()))),
            "the window has no Exit guard signal label");
        assertNotNull(Components.find(window.getContentPane(), JLabel.class, l -> l.getText() != null && "Entry guard signal".equals(UiStyle.withoutColon(l.getText()))),
            "the window has no Entry guard signal label");

        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        // Asked again each time: the table is built again with each answer
        Supplier<String> line = () -> Components.onTheEventThread(() ->
            StationDoors.part(window, "station.cell.SENT_HERE.auto", JComponent.class).getToolTipText() + " / "
            + StationDoors.part(window, "station.cell.SENT_HERE.hand", JComponent.class).getToolTipText());

        Components.run(() -> field.setText("37"));

        assertFalse(line.get().contains("37"), "typing alone updated the hover");

        JLabel anywhere = Components.find(window.getContentPane(), JLabel.class,
            l -> I18n.t("autosetup.ui.stationMatrixHeading").equals(l.getText()));

        Mouse.press(anywhere, MouseEvent.BUTTON1);

        StationDoors.current(window);

        assertEquals(maxLength(square), 37, "the click away did not apply the length");
        assertTrue(line.get().contains("37"), "the hover did not follow: " + line.get());

        StationDoors.close(window);

        // Several stations differing on the length show a blank field; a press away writes nothing to either
        List<TileKey> two = stations().subList(0, 2);

        Components.run(() ->
        {
            session.stations().setPointProperty(two.get(0), "maxTrainLength", 11);
            session.stations().setPointProperty(two.get(1), "maxTrainLength", 12);
        });

        StationSettingsWindow several = StationDoors.pickTogether(panel, two);
        JTextField blank = StationDoors.part(several, "station.maxLength", JTextField.class);

        assertEquals(Components.onTheEventThread(blank::getText), "", "precondition: the differing length is not blank");

        Mouse.press(StationDoors.part(several, "station.several", JLabel.class), MouseEvent.BUTTON1);

        StationDoors.current(several);

        assertEquals(String.valueOf(session.stations().getPointProperty(two.get(0), "maxTrainLength")), "11", "a blank field wrote the first");
        assertEquals(String.valueOf(session.stations().getPointProperty(two.get(1), "maxTrainLength")), "12", "a blank field wrote the second");
    }

    /**
     * A refused Maximum train length keeps its text, and a press away from it still does what it presses, the first and
     * every later one: the refusal rebuilds nothing under the press.
     *
     * MUTATION: have `StationSettingsWindow.commit` call `actOnEach` with `putBack` true, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARefusedLengthLosesNoPressAwayFromIt() throws Exception
    {
        ArrivalBox pick = new ArrivalBox(false);
        TileKey at = pick.square;
        String side = pick.side;
        StationSettingsWindow window = pick.window;
        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        StationDoors.unfilter(window, "station.maxLength");
        Components.run(() -> field.setText("99999999999"));

        for (int press = 1; press <= 2; press++)
        {
            boolean barred = barred(at, side);

            pressAndRelease(window, "station.arrive." + side);

            StationDoors.current(window);

            assertEquals(barred(at, side), !barred, "press " + press + " on the arrive-from box was lost");
        }

        assertEquals(Components.onTheEventThread(field::getText), "99999999999", "the refused length lost its text");
    }

    /**
     * A length that is taken applies on the press away from it, and the press still does what it presses: an
     * arrive-from box toggles, and a May depart list opens without an error.  The window updates its boxes and lists in
     * place, so none is rebuilt under the pointer.
     *
     * MUTATION: have `StationSettingsForm.fillArrivals` rebuild its boxes on every reload, and the box does not toggle;
     * have `fillDepart` rebuild its lists on every reload, and the list does not open.
     */
    @Test(timeOut = 180000)
    public void testATakenLengthLosesNoPressAwayFromIt() throws Exception
    {
        ArrivalBox pick = new ArrivalBox(true);
        TileKey at = pick.square;
        String side = pick.side;
        StationSettingsWindow window = pick.window;
        JTextField field = StationDoors.part(window, "station.maxLength", JTextField.class);

        boolean barred = barred(at, side);

        Components.run(() -> field.setText("300"));

        pressAndRelease(window, "station.arrive." + side);

        StationDoors.current(window);

        assertEquals(maxLength(at), 300, "the press away did not apply the length");
        assertEquals(barred(at, side), !barred, "the press on the arrive-from box was lost");

        // A press on May depart opens its list
        Components.run(() -> field.setText("301"));

        List<Throwable> thrown = new CopyOnWriteArrayList<>();
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();

        Thread.setDefaultUncaughtExceptionHandler((t, e) -> thrown.add(e));

        try
        {
            Mouse.press(departs(window), MouseEvent.BUTTON1);
            Components.settle();

            assertTrue(thrown.isEmpty(), "the press on May depart threw " + thrown);
            assertTrue(Components.onTheEventThread(() -> departs(window).isPopupVisible()),
                "the press on May depart did not open its list");
        }
        finally
        {
            Thread.setDefaultUncaughtExceptionHandler(before);
            Mouse.release(departs(window), MouseEvent.BUTTON1);
            Components.run(() -> departs(window).hidePopup());
        }

        assertEquals(maxLength(at), 301, "the press on May depart did not apply the length");
    }

    /** The first list of the row May depart, looked up again each time as a reload may build it anew. */
    private static JComboBox<?> departs(StationSettingsWindow window)
    {
        return StationDoors.part(window, "station.depart.0", JComboBox.class);
    }

    /** Station Settings open on the first station with an arrival side to shut, and a live May depart list if asked. */
    private final class ArrivalBox
    {
        TileKey square;
        StationSettingsWindow window;
        String side;

        ArrivalBox(boolean depart)
        {
            for (TileKey each : stations())
            {
                window = StationDoors.open(panel, each);

                JCheckBox box = Components.find(window, JCheckBox.class,
                    b -> b.getName() != null && b.getName().startsWith("station.arrive.") && b.isEnabled());

                if (box == null || depart && !StationDoors.live(window, "station.depart.0")) continue;

                square = each;
                side = box.getName().substring("station.arrive.".length());

                return;
            }

            throw new AssertionError("precondition: no station has an arrival side to shut"
                + (depart ? " and a May depart list" : ""));
        }
    }

    private static int maxLength(TileKey station)
    {
        return ((Number) session.stations().getPointProperty(station, "maxTrainLength")).intValue();
    }

    /** Whether the station bars arrivals from the side. */
    private boolean barred(TileKey at, String side)
    {
        return Components.onTheEventThread(() -> session.stations().getBarredArrivals(at).contains(org.traincontrol.automationui.TilePorts.Side.valueOf(side)));
    }

    /**
     * A press on a named control, then its release on the control of that name at the pointer by then: AWT forgets a
     * press target removed from the window, so a control rebuilt under the press gets a release it never saw pressed.
     */
    private static void pressAndRelease(Component window, String name)
    {
        Mouse.press(StationDoors.part(window, name, Component.class), MouseEvent.BUTTON1);
        Components.settle();
        Mouse.release(StationDoors.part(window, name, Component.class), MouseEvent.BUTTON1);
    }

    /**
     * Bulk Edit shows the Settings tab, whichever tab one station's window was left on (FR-195).
     *
     * MUTATION: drop the `showTab(false)` in `AutonomyEditorPanel.pickStation`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testBulkEditShowsTheSettingsTab() throws Exception
    {
        TileKey station = stations().get(0);

        StationDoors.openTrain(panel, station);

        assertTrue(StationDoors.showsTheTrainTab(StationDoors.showing(StationSettingsWindow.class)), "precondition: the Train tab is not shown");

        StationSettingsWindow window = StationDoors.pickTogether(panel, Collections.singletonList(station));

        assertFalse(StationDoors.showsTheTrainTab(window), "Bulk Edit left the Train tab showing");
    }

    // ------------------------------------------------------------------------------------------------ MT-948

    /**
     * A guard pick waiting for a click on the diagram ends when Station Settings closes, by any route: a click on a
     * signal afterward neither pairs it nor brings the guard window back.  Not by Escape there, as the window is hidden
     * meanwhile (MT-956), whose claim takes the ways out in the editor.
     *
     * MUTATION: drop the `endGuardPick` call in `StationWindows.closed`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testClosingStationSettingsEndsAGuardPickWaitingForAClick() throws Exception
    {
        for (String route : new String[] {"close box", "Close button", "editor closes"})
        {
            TileKey station = stations().get(0);
            StationSettingsWindow window = StationDoors.open(panel, station);

            awaitAClickFor("guard", window);

            assertTrue(Components.onTheEventThread(panel::isFocusedOnSignals), route + ": precondition: no click is awaited");

            int before = exitGuards(station).size();

            closeBy(route, window);

            Components.settle();

            assertFalse(Components.onTheEventThread(panel::isFocusedOnSignals), route + ": the pick is still awaiting its click");

            if (route.equals("editor closes"))
            {
                openAnEditor();
            }

            TileKey signal = aSignal();

            clickLater(signal);

            Components.settle();
            Thread.sleep(300);

            assertNull(StationDoors.guardWindow(), route + ": the guard window came back after Station Settings closed");
            assertEquals(exitGuards(station).size(), before, route + ": the click paired a signal");

            Questions.closeAll();
        }
    }

    /**
     * The guard window itself closes with Station Settings, held by two things: it hangs off it, and
     * `StationWindows.closed` calls `closeTheGuardWindow`.
     *
     * MUTATION: no single fault turns this red.  Drop that call and in `EditorSignals.askAboutSignals` hang the window
     * off the editor, and this fails.
     */
    @Test(timeOut = 180000)
    public void testClosingStationSettingsClosesTheOpenGuardWindow() throws Exception
    {
        TileKey station = stations().get(0);
        StationSettingsWindow window = StationDoors.open(panel, station);

        StationDoors.openGuardWindow(window, "station.entryGuardChange");

        closeBy("close box", window);

        assertTrue(Components.waitFor(() -> StationDoors.guardWindow() == null, 10000), "the guard window stayed open");
    }

    /**
     * Station Settings first opens off the diagram (MT-948): right of the editor where the screen has room, else inside
     * the editor's right edge from its right-hand column's top; on the screen; and it stays where the user put it when
     * another station is opened.
     *
     * MUTATION: put `AutonomyEditorPanel.besideOwner` back in `StationWindowBase.aim`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testStationSettingsOpensBesideTheDiagram() throws Exception
    {
        Rectangle screen = Components.onTheEventThread(() -> AutonomyEditorPanel.screenOf(editor));

        StationSettingsWindow window = StationDoors.open(panel, stations().get(0));
        Dimension size = Components.onTheEventThread(window::getSize);

        StationDoors.close(window);

        // Room on the right, where the screen holds both at the editor's least width (Java 21 at 125%: 1536 px does not)
        Rectangle roomy = new Rectangle(screen.x, screen.y, screen.width - size.width - 40, 700);
        boolean wide = Components.onTheEventThread(() -> editor.getMinimumSize().width) <= roomy.width;

        Rectangle at = wide ? boundsOfAFreshWindow(roomy) : null;

        if (wide)
        {
            assertEquals(at.x, roomy.x + roomy.width, "Station Settings is not right of the editor: " + at + ", editor " + roomy);
            assertEquals(at.y, roomy.y, "Station Settings is not level with the editor's top: " + at);
        }

        // No room: over the right-hand column, inside the editor's right edge
        Rectangle full = new Rectangle(screen.x, screen.y, screen.width, screen.height);

        at = boundsOfAFreshWindow(full);

        int column = Components.onTheEventThread(() -> SwingUtilities.convertPoint(panel, 0, 0, editor).y) + full.y;

        assertEquals(at.x + at.width, full.x + full.width, "Station Settings does not end at the editor's right edge: " + at);
        assertEquals(at.y, Math.min(column, screen.y + screen.height - at.height), "Station Settings is not at the column's top: " + at);
        assertTrue(screen.contains(at), "Station Settings is off the screen: " + at + " on " + screen);

        // Moved by the user, it stays there for the next station
        StationSettingsWindow open = StationDoors.showing(StationSettingsWindow.class);

        Components.run(() -> open.setLocation(screen.x + 30, screen.y + 30));

        StationDoors.open(panel, stations().get(1));

        assertEquals(Components.onTheEventThread(open::getLocation), new Point(screen.x + 30, screen.y + 30),
            "Station Settings moved when another station was opened in it");

        if (!wide) throw new SkipException("no room right of the editor on " + screen + ": that half was not proved");
    }

    /**
     * The guard window and the Closed while occupied window open centered over Station Settings, whole on the screen and
     * hanging off it, which stays up behind; Closed while occupied's Pick on the Diagram... hides both, and the window comes
     * back there after the click (FR-283).
     *
     * MUTATION: have `EditorSignals.place` put the guard window under Station Settings again, or have
     * `EditorPrompts.askOver` parent the window on `editor.owner()` alone, and this fails.
     */
    @Test(timeOut = 180000)
    public void testEachWindowOpensOverStationSettings() throws Exception
    {
        Rectangle screen = Components.onTheEventThread(() -> AutonomyEditorPanel.screenOf(editor));
        TileKey station = stations().get(0);
        TileKey other = aStationNotHolding(station);
        List<TileKey> held = Components.onTheEventThread(() -> new ArrayList<>(session.getStore().getBlockingPoints(station)));
        StationSettingsWindow window = StationDoors.open(panel, station);

        Components.run(() -> window.setLocation(screen.x + 40, screen.y + 20));

        JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");

        assertOver(guard, window, screen, "the guard window");
        Components.run(guard::dispose);

        try
        {
            String title = I18n.t("autosetup.ui.menuBlockedByPointsTitle");

            Components.press(StationDoors.part(window, "station.unavailableChoose", AbstractButton.class));

            JDialog list = windowTitled(title, null);

            assertOver(list, window, screen, "the Closed while occupied window");
            Components.run(() -> Components.withText(list, I18n.t("autosetup.ui.optionPickBlockerOnDiagram")).doClick());
            Components.settle();

            assertFalse(Components.onTheEventThread(window::isShowing), "Station Settings stayed up for the pick");

            clickLater(other);

            assertOver(windowTitled(title, list), window, screen, "the Closed while occupied window back after the pick");
        }
        finally
        {
            Questions.closeAll();
            Components.run(() -> session.getStore().setBlockingPoints(station, held));
        }
    }

    /** Centered over Station Settings within 3 px, whole on the screen, hanging off it, and it up behind. */
    private static void assertOver(JDialog dialog, StationSettingsWindow settings, Rectangle screen, String what)
    {
        Rectangle over = Components.onTheEventThread(dialog::getBounds);
        Rectangle under = Components.onTheEventThread(settings::getBounds);

        assertTrue(Math.abs(over.getCenterX() - under.getCenterX()) <= 3 && Math.abs(over.getCenterY() - under.getCenterY()) <= 3,
            what + " is not centered over Station Settings: " + over + " over " + under);
        assertTrue(screen.contains(over), what + " is off the screen: " + over + " on " + screen);
        assertTrue(Components.onTheEventThread(dialog::getOwner) == settings, what + " does not hang off Station Settings");
        assertTrue(Components.onTheEventThread(settings::isShowing), what + ": Station Settings is not up behind it");
    }

    /** The window with this title, other than `notThisOne`, waited for. */
    private static JDialog windowTitled(String title, JDialog notThisOne)
    {
        return Questions.awaitTitled(title, notThisOne, "no window titled " + title + " opened");
    }

    private static TileKey aStationNotHolding(TileKey station)
    {
        return Components.onTheEventThread(() -> stations().stream().filter(k -> !k.equals(station)
            && !session.getStore().getBlockingPoints(station).contains(k)).findFirst().get());
    }

    /**
     * The guard window is no wider than its buttons, at most `GUARD_WIDTH` and its border, its sentence wrapping; each
     * row has a red X at its right end, Remove as its tooltip and a hand over it, which removes that signal; Remove
     * Selected is gone (MT-948).
     *
     * MUTATION: drop the `remove.accept` in `EditorSignals.RemovableList`'s click, or its `setCursor`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheGuardWindowIsNarrowAndEachRowHasARemovingX() throws Exception
    {
        TileKey station = stations().get(0);
        List<TileKey> signals = signals(2);

        Components.run(() -> session.guards().setProtectingSignals(station, signals));

        StationSettingsWindow window = StationDoors.open(panel, station);
        JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");

        int width = Components.onTheEventThread(guard::getWidth);

        assertTrue(width <= 480, "the guard window is " + width + " pixels wide");
        assertNull(Components.withText(guard, "Remove Selected"), "Remove Selected is still there");

        JList<?> list = signalList(guard);
        Point cross = firstX(list);

        assertEquals(hoverAt(list, cross), I18n.t("autosetup.ui.optionRemoveSignal"), "the X's tooltip");
        assertNull(hoverAt(list, new Point(8, cross.y)), "the row's text has the X's tooltip");

        // A hand over the X, the usual pointer over the text
        for (Point at : new Point[] {cross, new Point(8, cross.y)})
        {
            boolean shown = Components.onTheEventThread(() ->
            {
                list.dispatchEvent(moved(list, at));

                return HandPointer.isHand(list.getCursor());
            });

            assertEquals(shown, at == cross, "the pointer over " + (at == cross ? "the X" : "the text"));
        }

        clickAt(list, cross, MouseEvent.BUTTON1, 1);

        assertTrue(Components.waitFor(() -> exitGuards(station)
            .equals(signals.subList(1, 2)), 10000), "the X did not remove its row's signal: "
            + exitGuards(station));
        assertEquals((int) Components.onTheEventThread(() -> list.getModel().getSize()), 1, "the list did not follow");
    }

    /**
     * A double click on the first row's X removes that signal alone, not the next row's that comes up under the second
     * click; a right click on an X removes nothing; Delete and Backspace remove the row chosen.
     *
     * MUTATION: have `RemovableList` take any button and any click count on an X, and the right click takes one; drop
     * its Delete binding, and the keys take one too few.
     */
    @Test(timeOut = 180000)
    public void testTheXTakesOneSignalPerClickAndTheKeysTakeTheChosenOne() throws Exception
    {
        TileKey station = stations().get(0);
        List<TileKey> signals = signals(4);

        assertEquals(signals.size(), 4, "precondition: the page has four signals");

        Components.run(() -> session.guards().setProtectingSignals(station, signals));

        StationSettingsWindow window = StationDoors.open(panel, station);
        JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");
        JList<?> list = signalList(guard);
        Point cross = firstX(list);

        // A right click
        clickAt(list, cross, MouseEvent.BUTTON3, 1);

        assertEquals(exitGuards(station), signals, "a right click removed a signal");

        // A double click
        clickAt(list, cross, MouseEvent.BUTTON1, 1);
        clickAt(list, cross, MouseEvent.BUTTON1, 2);

        assertEquals(exitGuards(station), signals.subList(1, 4),
            "a double click on the first X did not remove that signal alone");

        // The keys, on the row chosen
        int[] keys = {KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE};

        for (int k = 0; k < keys.length; k++)
        {
            final int chosen = k;

            Components.run(() -> list.setSelectedIndex(1 - chosen));

            Keys.press(list, keys[k]);
        }

        // Delete on the second row (the third signal), then Backspace on the first (the second)
        assertEquals(exitGuards(station), signals.subList(3, 4),
            "Delete and Backspace did not each remove the row chosen");
    }

    /** The guard window's list of signals. */
    private static JList<?> signalList(JDialog guard)
    {
        return Components.inside(guard, JList.class);
    }

    /** The rows of the guard window's list, top to bottom. */
    private static List<String> rowsOf(JDialog guard)
    {
        return Components.onTheEventThread(() ->
        {
            ListModel<?> signals = signalList(guard).getModel();
            List<String> out = new ArrayList<>();

            for (int i = 0; i < signals.getSize(); i++) out.add(String.valueOf(signals.getElementAt(i)));

            return out;
        });
    }

    /** The middle of the red X at the right end of the list's first row. */
    private static Point firstX(JList<?> list)
    {
        return Components.onTheEventThread(() ->
        {
            Rectangle row = list.getCellBounds(0, 0);

            return new Point(row.x + row.width - 10, row.y + row.height / 2);
        });
    }

    /** The tooltip the list shows with the pointer there. */
    private static String hoverAt(JList<?> list, Point at)
    {
        return Components.onTheEventThread(() -> list.getToolTipText(moved(list, at)));
    }

    /** The pointer moved to this point, no button down. */
    private static MouseEvent moved(Component on, Point at)
    {
        return new MouseEvent(on, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, at.x, at.y, 1,
            false, MouseEvent.NOBUTTON);
    }

    /** Press, release and click with a button, as the n-th click of a run, dispatched where AWT would send them. */
    private static void clickAt(Component on, Point at, int button, int count)
    {
        int down = button == MouseEvent.BUTTON3 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK;

        for (int kind : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED,
            MouseEvent.MOUSE_CLICKED})
        {
            Components.run(() ->
            {
                on.dispatchEvent(new MouseEvent(on, kind, System.currentTimeMillis(),
                    kind == MouseEvent.MOUSE_PRESSED ? down : 0, at.x, at.y, count, button == MouseEvent.BUTTON3
                    && kind == MouseEvent.MOUSE_PRESSED, button));
            });
        }
    }

    // ------------------------------------------------------------------------------------------------ OB-441

    /**
     * Where a setting leaves a train at the station unable to leave, the setup check's own sentence stands in red under
     * the picture, and goes when the setting is put right: TopR1ParkLong, at the end of its line, made a plain station
     * and then a terminus again.
     *
     * MUTATION: pass null for `stuck` to `StationMatrixPanel.show` in `StationSettingsWindow.askTheRailway`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAStationTrainsCannotLeaveSaysSoUnderThePicture() throws Exception
    {
        TileKey square = StandingTrain.squareNamed(session, "TopR1ParkLong");
        StationSettingsWindow window = StationDoors.open(panel, square);
        JLabel problem = StationDoors.part(window, "station.matrixProblem", JLabel.class);

        StationDoors.press(window, "station.preset.STATION");
        StationDoors.current(window);

        String said = I18n.f("autosetup.ui.checkStationAtTheEndOfALine", Components.onTheEventThread(() -> session.stations().describeTile(square)))
            .replaceAll("\\s+", " ");

        assertTrue(Components.onTheEventThread(problem::isVisible), "no warning under the picture for a station trains cannot leave");
        assertTrue(StationDoors.said(window, "station.matrixProblem").contains(said), "the warning is not the setup check's: "
            + StationDoors.said(window, "station.matrixProblem"));

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        assertFalse(Components.onTheEventThread(problem::isVisible), "the warning stayed once trains could leave");
    }

    /**
     * The picture draws a way in only where the track diagram does (OB-494): on every arrival side of a station barring
     * one, TopR1ParkLong with its west barred here, and none on a square that is no station.
     *
     * MUTATION: put back `session.stations().arrivalSides(showing)` as the test in `StationPicture.stationMarks`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testThePictureDrawsTheEditorsWaysIn() throws Exception
    {
        TileKey plain = Components.onTheEventThread(() ->
        {
            for (TileKey k : session.getReducer().getPoints().keySet())
            {
                if (PAGE.equals(k.getPage()) && !session.getStore().isStation(k) && !session.stations().arrivalSides(k).isEmpty()) return k;
            }

            return null;
        });

        assertNotNull(plain, "precondition: no plain sensor with ways in on " + PAGE);

        TileKey park = StandingTrain.squareNamed(session, "TopR1ParkLong");

        Components.run(() -> session.stations().setBarredArrivals(park, EnumSet.of(org.traincontrol.automationui.TilePorts.Side.W)));

        for (TileKey square : new TileKey[] {plain, park})
        {
            StationSettingsWindow window = StationDoors.open(panel, square);

            Set<String> drawn = new TreeSet<>();

            for (String mark : Components.onTheEventThread(window::pictureStateForTest))
            {
                if (mark.startsWith("IN.")) drawn.add(mark.substring(3, 4));
            }

            Set<String> editors = new TreeSet<>();

            for (TileAnnotation.Arrival arrival : Components.onTheEventThread(() -> session.directions().arrivalMarks(square)))
            {
                editors.add(arrival.getSide().name());
            }

            assertEquals(drawn, editors, "the picture's ways in at " + square + " are not the track diagram's");

            if (square != plain) assertFalse(drawn.isEmpty(), "precondition: no way in drawn at " + square);
        }
    }

    // ------------------------------------------------------------------------------------------------ MT-956

    /**
     * Station Settings stays up behind the guard window, steps aside only while a click on the diagram is awaited, and
     * comes back where it was with the guard window, showing the signal picked; Done, Escape or the close box then
     * leave it where it was (MT-956, FR-283), at the width it was given, the pick's notice in full.
     *
     * MUTATION: have `StationWindowBase.stepAside` leave the window showing (drop its `setVisible`), or drop
     * `isVisible()` from `StationWindowBase.sayOnTheStrip`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testStationSettingsStepsAsideWhileItsGuardsArePicked() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey signal = anUnpairedSignal(station);

        for (String route : new String[] {"Done", "Escape", "close box"})
        {
            StationSettingsWindow window = StationDoors.open(panel, station);
            Point where = Components.onTheEventThread(window::getLocation);
            int width = Components.onTheEventThread(() ->
            {
                window.setSize(window.getWidth() + 160, window.getHeight());
                return window.getWidth();
            });
            String before = StationDoors.said(window, "station.exitGuard");

            JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");

            assertTrue(Components.onTheEventThread(window::isShowing), route + ": Station Settings is not up behind the guard window");

            if (route.equals("Done"))
            {
                pressByClick(guard);

                assertFalse(Components.onTheEventThread(window::isShowing), route + ": Station Settings came back while a click"
                    + " on a signal is awaited");

                clickLater(signal);

                guard = guardWindowBack();

                assertTrue(Components.onTheEventThread(window::isShowing), route + ": Station Settings did not come back with the guard window");
            }

            final JDialog shown = guard;

            switch (route)
            {
                case "Done":
                    Components.run(() -> Components.withText(shown, I18n.t("autosetup.ui.optionSignalsDone")).doClick());
                    break;
                case "Escape":
                    Keys.press(shown.getRootPane(), KeyEvent.VK_ESCAPE);
                    break;
                default:
                    pressTheCloseBox(shown);
            }

            assertTrue(Components.waitFor(() -> Components.onTheEventThread(window::isShowing), 10000),
                route + ": Station Settings went when the guard window closed");
            assertEquals(Components.onTheEventThread(window::getLocation), where, route + ": Station Settings came back elsewhere");
            assertEquals(Components.onTheEventThread(window::getWidth), Integer.valueOf(width), route + ": the width given");

            if (route.equals("Done"))
            {
                assertTrue(exitGuards(station).contains(signal),
                    "precondition: the click did not pair the signal");
                assertFalse(StationDoors.said(window, "station.strip").isEmpty(), "the pick's notice is not on the strip");
                assertTrue(Components.onTheEventThread(() -> window.getHeight() >= window.getPreferredSize().height),
                    "the strip's notice is cut");
                StationDoors.current(window);
                assertFalse(StationDoors.said(window, "station.exitGuard").equals(before),
                    "Station Settings came back without the guard picked: " + before);
            }

            StationDoors.close(window);
        }
    }

    /**
     * While a click is awaited for a guard or for Closed while occupied, Escape in the editor or a right-click on another
     * station ends it and brings Station Settings back where it was, with the pick's window over it as a pick does and
     * no menu (OB-562); opening another station's settings brings that station back, with no window.  The setup is
     * unchanged.
     *
     * MUTATION: drop the `askAgainOnceDone` call in `AutonomyEditorPanel.putToolsDown`, or the early return before the
     * menu in `tileRightClicked`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testEveryWayOutOfThePickBringsStationSettingsBack() throws Exception
    {
        Rectangle screen = Components.onTheEventThread(() -> AutonomyEditorPanel.screenOf(editor));
        TileKey station = stations().get(0);
        TileKey other = stations().get(1);
        List<TileKey> held = Components.onTheEventThread(() -> new ArrayList<>(session.getStore().getBlockingPoints(station)));
        List<TileKey> guards = exitGuards(station);

        for (String pick : PICKS)
        {
            String title = titleOf(pick);

            for (String route : new String[] {"Escape in the editor", "right-click on another", "another station"})
            {
                String at = pick + ", " + route;
                StationSettingsWindow window = StationDoors.open(panel, station);

                Components.run(() -> window.setLocation(window.getX() - 37, window.getY() + 23));

                Point where = Components.onTheEventThread(window::getLocation);

                JDialog asked = awaitAClickFor(pick, window);

                assertFalse(Components.onTheEventThread(window::isShowing), at + ": precondition: Station Settings shows");

                try
                {
                    if (route.startsWith("Escape")) Keys.press(editor, KeyEvent.VK_ESCAPE);
                    else if (route.startsWith("right")) assertNull(Mouse.rightClick(MainWindow.awaitTileIn(ui, editor, other), 1500),
                        at + ": the right-click that ended the pick opened a menu");
                    else StationDoors.open(panel, other);

                    Components.drain(8);

                    if (route.startsWith("another")) assertFalse(Questions.titled(title) != null, at + ": a window came back");
                    else assertOver(windowTitled(title, asked), window, screen, at + ": the window back");

                    assertNull(Components.popupShowing(), at + ": a menu is open");
                    assertEquals(Components.onTheEventThread(window::getLocation), where, at + ": Station Settings came back elsewhere");
                    assertEquals(Components.onTheEventThread(window::squareForTest), route.startsWith("another") ? other : station,
                        at + ": Station Settings is not about the station asked about");
                }
                finally
                {
                    Questions.closeAll();
                }

                assertFalse(Components.onTheEventThread(panel::isFocusedOnSignals), at + ": the click is still awaited");
                assertEquals(Components.onTheEventThread(() -> session.getStore().getBlockingPoints(station)), held, at + ": Closed while occupied changed");
                assertEquals(exitGuards(station), guards, at + ": the guards changed");
            }
        }
    }

    /**
     * No click between a guard or Closed while occupied pick's end by a right-click and its window's return edits
     * (fix315k): a left click on a square a click turns, 300 ms later (the guard flow validator clicked at 150 ms) or
     * queued in the same turn, changes no direction, in memory or saved, and a right-click then opens no menu.
     *
     * MUTATION: drop `pickReturning` from `tileClicked`'s first line, and this fails; from `tileRightClicked`'s, and its
     * menu check fails.
     */
    @Test(timeOut = 240000)
    public void testNoClickAsAPickEndsTurnsAnArrow() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey track = aSquareAClickTurns();
        LayoutDiagramComponent part = Components.onTheEventThread(() -> session.getGraph().getTiles().get(track));
        Map<String, Object> before = directions(session);

        for (String pick : PICKS)
        {
            String title = titleOf(pick);

            for (String when : new String[] {"300 ms later", "queued in the same turn"})
            {
                String at = pick + ", a click " + when;
                StationSettingsWindow window = StationDoors.open(panel, station);
                JPopupMenu menu = null;

                awaitAClickFor(pick, window);

                try
                {
                    if (when.startsWith("queued")) Components.run(() ->
                    {
                        panel.tileRightClicked(track, part, editor, 1, 1);
                        panel.tileClicked(track, part, false);
                    });
                    else
                    {
                        Component square = MainWindow.awaitTileIn(ui, editor, track);

                        // The right-click waits 300 ms for a menu that never opens, so the click comes after that
                        Mouse.rightClick(square, 300);
                        Mouse.click(square);
                        menu = Mouse.rightClick(square, 1000);
                    }

                    Components.drain(8);
                    assertTrue(Questions.titled(title) != null, at + ": precondition: the window came back");
                }
                finally
                {
                    Questions.closeAll();
                    Components.settle();
                }

                assertEquals(directions(session), before, at + ": a direction changed");
                assertNull(menu, at + ": a right-click opened a menu");
            }
        }

        // Saved as the editor's Save writes, then read back; not the button, which also stands every train on the railway
        assertTrue(Components.onTheEventThread(panel::save), "precondition: the setup did not save");

        AutonomySession saved = new AutonomySession(sandbox.getFolder());

        saved.open(LayoutSandbox.wiredPages(model));
        assertEquals(directions(saved), before, "a direction changed in the saved setup");
    }

    /**
     * A pick ended by a right-click brings no window back once Station Settings, back on screen for that moment, has
     * closed by its close box or with the editor (fix315k); a click afterward edits as before.
     *
     * MUTATION: in `askAgainOnceDone`, reopen without asking `openOn` again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testNoPickWindowComesBackOverAClosedStationSettings() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey track = aSquareAClickTurns();
        LayoutDiagramComponent part = Components.onTheEventThread(() -> session.getGraph().getTiles().get(track));

        for (String pick : PICKS)
        {
            String title = titleOf(pick);

            for (String route : new String[] {"close box", "editor closed"})
            {
                String at = pick + ", " + route;

                if (editor == null) openTheEditor();

                StationSettingsWindow window = StationDoors.open(panel, station);

                awaitAClickFor(pick, window);

                // Closed in the same turn, as a click on its close box or the editor's Cancel queued before the window's return
                boolean shown = Components.onTheEventThread(() ->
                {
                    panel.tileRightClicked(track, part, editor, 1, 1);
                    boolean was = window.isShowing();

                    if (route.equals("close box")) pressTheCloseBox(window);
                    else editor.dispose();

                    return was;
                });

                assertTrue(shown, at + ": precondition: Station Settings is on screen as the pick ends");

                if (!route.equals("close box"))
                {
                    FrozenEditor.dispose(editor);
                    editor = null;
                }

                Components.drain(8);

                try
                {
                    assertFalse(Questions.titled(title) != null, at + ": the window came back");
                }
                finally
                {
                    Questions.closeAll();
                }

                if (editor == null) continue;

                Map<String, Object> was = directions(session);

                Components.run(() -> panel.tileClicked(track, part, false));

                assertNotEquals(directions(session), was, at + ": a click afterward edits nothing");

                frozen.putBack();
            }
        }
    }

    /**
     * A guard on another page, as one typed by address may be, names that page in its row (D364); one on the station's
     * own page names its square there and counts its copies on other pages (D376).
     *
     * MUTATION: in `EditorSignals.whereIs`, always answer the square alone, and this fails.
     */
    @Test(timeOut = 120000)
    public void testAGuardOnAnotherPageNamesItsPage() throws Exception
    {
        // Its copies are on pages the snapshot excludes, which a row leaves out (MT-1156)
        excluded().clear();
        TileKey station = stations().get(0);
        TileKey here = signals(1000).stream().filter(k -> carrying(drawnAt(k), PAGE) == 1).findFirst().orElse(null);
        TileKey there = aSignalOnAnotherPage();
        long more = carrying(drawnAt(here), null) - 1;

        assertNotNull(there, "precondition: no signal with an address on another page");
        Components.run(() -> session.guards().setProtectingSignals(station, Arrays.asList(here, there)));

        List<String> rows = guardRows(station);

        int address = drawnAt(here).getAddress();
        assertEquals(rows, Arrays.asList(more == 0 ? row(here, session.stations().describeTile(here))
            : I18n.f("autosetup.ui.signalListEntryMore" + I18n.countForm(more), address, session.stations().describeTile(here), more),
            row(there, I18n.f("autosetup.ui.signalOnPage", session.stations().describeTile(there), there.getPage()))), "the guard rows");
    }

    /**
     * A guard drawn on several pages reads its squares on the station's page, then a count of the rest; hovering the
     * count lists every square page by page, and the diagram outlines them all (D376).
     *
     * MUTATION: have `EditorSignals.describe` name every page's squares in the row, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAGuardOnSeveralPagesNamesItsOwnPageAndCountsTheRest() throws Exception
    {
        // Its copies are on pages the snapshot excludes, which a row leaves out (MT-1156)
        excluded().clear();
        TileKey station = stations().get(0);
        TileKey signal = mostCopied();
        List<TileKey> all = Components.onTheEventThread(() -> session.guards().squaresOf(session.guards().guardAt(signal)));
        Map<String, List<String>> pages = new LinkedHashMap<>();
        pages.put(PAGE, new ArrayList<>());
        for (TileKey one : all) pages.computeIfAbsent(one.getPage(), p -> new ArrayList<>()).add(session.stations().describeTile(one));
        long more = all.size() - pages.get(PAGE).size();
        StringBuilder byPage = new StringBuilder("<html>");
        pages.forEach((page, on) -> byPage.append(byPage.length() > 6 ? "<br>" : "").append(page).append(": ").append(I18n.andJoined(on)));

        assertTrue(more > 0, "precondition: the signal is on no other page");
        Components.run(() -> session.guards().setProtectingSignals(station, Collections.singletonList(signal)));

        StationSettingsWindow window = StationDoors.open(panel, station);
        JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");
        JList<?> list = signalList(guard);
        Rectangle cell = Components.onTheEventThread(() -> list.getCellBounds(0, 0));
        int y = cell.y + cell.height / 2;

        assertEquals(rowsOf(guard).get(0),
            I18n.f("autosetup.ui.signalListEntryMore" + I18n.countForm(more), drawnAt(signal).getAddress(),
            I18n.andJoined(pages.get(PAGE)), more), "the guard's row");
        assertEquals(hoverAt(list, new Point(cell.x + cell.width - 40, y)), byPage.toString(), "hovering the count");
        assertNull(hoverAt(list, new Point(8, y)), "the squares named have a hover list");
        for (TileKey one : all)
        {
            assertTrue(Components.onTheEventThread(() -> panel.isOutlined(one)), one + " is not outlined as the guard's");
        }
    }

    /**
     * A guard's row names and counts only squares on pages in autonomy (Adam: "only name pages with active autonomy
     * (i.e. not excluded)"); one only on excluded pages reads as not on the diagram (MT-1156).
     *
     * MUTATION: drop the `removeIf` over the excluded pages in `EditorSignals.describe`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAGuardRowLeavesOutPagesExcludedFromAutonomy() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey signal = mostCopied();
        TileKey there = aSignalOnAnotherPage();
        List<TileKey> all = Components.onTheEventThread(() -> session.guards().squaresOf(session.guards().guardAt(signal)));
        Set<String> left = new LinkedHashSet<>();
        List<String> here = new ArrayList<>();
        for (TileKey one : all)
        {
            if (PAGE.equals(one.getPage())) here.add(session.stations().describeTile(one));
            else left.add(one.getPage());
        }

        assertNotNull(there, "precondition: no signal with an address on another page");
        assertFalse(left.isEmpty(), "precondition: the signal is on no other page");
        left.add(there.getPage());
        Components.run(() ->
        {
            session.guards().setProtectingSignals(station, Arrays.asList(signal, there));
            excluded().addAll(left);
        });

        assertEquals(guardRows(station), Arrays.asList(row(signal, I18n.andJoined(here)),
            I18n.f("autosetup.ui.signalListEntryOffDiagram", drawnAt(there).getAddress())), "the guard rows");
    }

    /** The store's excluded pages, changed in place: un-excluding through the store marks a page kept despite repeats. */
    @SuppressWarnings("unchecked")
    private static Set<String> excluded() throws Exception
    {
        return (Set<String>) Reflect.get(AutonomyCompanionStore.class, session.getStore(), "excludedPages");
    }

    /** The signal on the most squares, two or more on this page: Signal 81 on the live layout. */
    private static TileKey mostCopied()
    {
        return signals(1000).stream().filter(k -> carrying(drawnAt(k), PAGE) > 1)
            .max(Comparator.comparingLong(k -> carrying(drawnAt(k), null)))
            .orElseThrow(() -> new AssertionError("precondition: no signal is on two squares of " + PAGE));
    }

    /** The rows of the station's Exit Guard Signal window, opened from its Station Settings. */
    private List<String> guardRows(TileKey station) throws Exception
    {
        return rowsOf(StationDoors.openGuardWindow(StationDoors.open(panel, station), "station.exitGuardChange"));
    }

    private static String row(TileKey signal, String where)
    {
        return I18n.f("autosetup.ui.signalListEntry", drawnAt(signal).getAddress(), where);
    }

    /** A signal with an address on another page, the only square carrying it. */
    private static TileKey aSignalOnAnotherPage()
    {
        return Components.onTheEventThread(() ->
        {
            for (LayoutDiagram page : session.getPages())
            {
                for (LayoutDiagramComponent one : PAGE.equals(page.getName())
                    ? Collections.<LayoutDiagramComponent>emptyList() : page.getAll())
                {
                    if (one.isSignal() && one.getAddress() > 0 && carrying(one, null) == 1)
                    {
                        return new TileKey(page.getName(), one.getX(), one.getY());
                    }
                }
            }
            return null;
        });
    }

    /** Every square's stored direction, in the setup's own words. */
    private static Map<String, Object> directions(AutonomySession of)
    {
        return Components.onTheEventThread(() ->
        {
            JSONObject shared = of.edits().snapshotSetup().optJSONObject("shared");
            JSONObject all = shared == null ? null : shared.optJSONObject("tileDirections");

            return all == null ? new TreeMap<>() : new TreeMap<>(all.toMap());
        });
    }

    /** A square on the page that a plain click turns. */
    private TileKey aSquareAClickTurns()
    {
        return Components.onTheEventThread(() ->
        {
            for (TileKey k : session.getGraph().getTiles().keySet())
            {
                if (PAGE.equals(k.getPage()) && panel.clickChangesDirections(k)) return k;
            }

            return null;
        });
    }

    /** What a click on the diagram picks for Station Settings. */
    private static final String[] PICKS = {"guard", "Closed while occupied"};

    /** The title of the window a pick is started from, and comes back to. */
    private static String titleOf(String pick)
    {
        return I18n.t(pick.equals("guard") ? "autosetup.ui.menuPairSignal" : "autosetup.ui.menuBlockedByPointsTitle");
    }

    /** Starts one of the {@link #PICKS} from Station Settings, as its window's Pick on the Diagram does; that window. */
    private JDialog awaitAClickFor(String pick, StationSettingsWindow window)
    {
        boolean guard = pick.equals("guard");

        if (!guard) Components.press(StationDoors.part(window, "station.unavailableChoose", AbstractButton.class));

        JDialog asked = guard ? StationDoors.openGuardWindow(window, "station.exitGuardChange") : windowTitled(titleOf(pick), null);

        Components.run(() -> Components.withText(asked, I18n.t(guard ? "autosetup.ui.optionClickSignal"
            : "autosetup.ui.optionPickBlockerOnDiagram")).doClick());
        Components.settle();

        return asked;
    }

    /**
     * A Closed while occupied pick ends with Station Settings too: a right-click afterward opens its menu, and Escape brings
     * no checklist back.
     *
     * MUTATION: in `AutonomyEditorPanel.endGuardPick`, end only a guard pick, and this fails.
     */
    @Test(timeOut = 180000)
    public void testClosingStationSettingsEndsAnUnavailableWhilePick() throws Exception
    {
        String title = I18n.t("autosetup.ui.menuBlockedByPointsTitle");

        // Escape last: with nothing armed it closes the editor
        for (String then : new String[] {"right-click", "Escape"})
        {
            StationSettingsWindow window = StationDoors.open(panel, stations().get(0));

            awaitAClickFor("Closed while occupied", window);
            closeBy("close box", window);
            Components.settle();

            try
            {
                if (then.equals("Escape")) Keys.press(editor, KeyEvent.VK_ESCAPE);
                else
                {
                    JPopupMenu menu = Mouse.rightClick(MainWindow.awaitTileIn(ui, editor, stations().get(1)), 5000);

                    assertNotNull(menu, "the right-click after Station Settings closed opened no menu");
                    Components.run(() -> menu.setVisible(false));
                }

                Components.drain(8);

                assertFalse(Questions.titled(title) != null, then + ": the checklist came back after Station Settings closed");
            }
            finally
            {
                Questions.closeAll();
            }
        }
    }

    /**
     * Station Settings opens once at the size and place it keeps, by the right-click menu and by the Train tab's door
     * (OB-563): it showed before the railway's answer drew the matrix, and grew when that landed.
     *
     * MUTATION: drop the blank `show` from the `StationMatrixPanel` constructor, and this fails.
     */
    @Test(timeOut = 180000)
    public void testStationSettingsOpensOnceAtItsSize() throws Exception
    {
        for (String door : new String[] {"right-click menu", "Train tab"})
        {
            Questions.closeAll();

            TileKey station = stations().get(door.startsWith("right") ? 0 : 1);
            List<Rectangle> seen = Collections.synchronizedList(new ArrayList<>());

            // Every size and place it has while showing, from the moment it shows
            AWTEventListener watch = e ->
            {
                Rectangle now = ((Component) e.getSource()).getBounds();

                if (e.getSource() instanceof StationSettingsWindow && ((Component) e.getSource()).isShowing()
                    && (seen.isEmpty() || !seen.get(seen.size() - 1).equals(now))) seen.add(now);
            };

            Toolkit.getDefaultToolkit().addAWTEventListener(watch, AWTEvent.COMPONENT_EVENT_MASK);

            try
            {
                if (door.startsWith("right"))
                {
                    JPopupMenu menu = Mouse.rightClick(MainWindow.awaitTileIn(ui, editor, station), 5000);

                    assertNotNull(menu, "precondition: the right-click opened no menu");
                    Mouse.choose(Menus.find(menu, I18n.t("autosetup.ui.menuStationSettings")));
                }
                else StationDoors.openTrain(panel, station);

                assertTrue(Components.waitFor(() -> StationDoors.showing(StationSettingsWindow.class) != null, 10000), door + ": nothing opened");
                StationDoors.current(StationDoors.showing(StationSettingsWindow.class));
                Components.drain(8);
            }
            finally
            {
                Toolkit.getDefaultToolkit().removeAWTEventListener(watch);
            }

            assertEquals(seen.size(), 1, door + ": Station Settings changed its size or place after it showed: " + seen);
        }
    }

    /**
     * Across a whole pick by a click on the diagram, Station Settings changes its visibility twice: away at Click It on
     * the Diagram, and back with the guard window once the click lands; Done changes nothing.
     *
     * MUTATION: drop the `signalFor` term from `StationWindows.followTheGuardPick`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testStationSettingsStaysAwayThroughTheWholeClickPick() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey signal = anUnpairedSignal(station);
        StationSettingsWindow window = StationDoors.open(panel, station);

        final List<String> seen = Collections.synchronizedList(new ArrayList<>());

        final ComponentAdapter watch = new ComponentAdapter()
        {
            @Override
            public void componentShown(ComponentEvent e)
            {
                seen.add("shown");
            }

            @Override
            public void componentHidden(ComponentEvent e)
            {
                seen.add("hidden");
            }
        };

        Components.run(() -> window.addComponentListener(watch));

        try
        {
            pressByClick(StationDoors.openGuardWindow(window, "station.exitGuardChange"));

            clickLater(signal);

            JDialog guard = guardWindowBack();

            assertTrue(Components.onTheEventThread(window::isShowing), "Station Settings did not come back with the guard window");

            Components.run(() -> Components.withText(guard, I18n.t("autosetup.ui.optionSignalsDone")).doClick());

            Components.settle();

            assertTrue(exitGuards(station).contains(signal),
                "precondition: the click did not pair the signal");
            assertEquals(new ArrayList<>(seen), Arrays.asList("hidden", "shown"),
                "Station Settings was shown during the pick");
        }
        finally
        {
            Components.run(() -> window.removeComponentListener(watch));
        }
    }

    /**
     * A guard whose address no square carries any more reads "not on the diagram" in the guard window, and is still
     * commanded (FR-326): the window looks a guard up by its address, not by the square it was picked on.
     *
     * MUTATION: have `EditorSignals.describe` name the square the guard was picked on, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAGuardOnNoSquareReadsNotOnTheDiagram() throws Exception
    {
        TileKey station = stations().get(0);
        TileKey signal = signals(1).get(0);
        LayoutDiagramComponent drawn = drawnAt(signal);
        Accessory.accessoryDecoderType was = drawn.getProtocol();
        int address = drawn.getAddress();
        // Every signal on this page is drawn on another page too, so the guard takes an address no square carries
        int fresh = Components.onTheEventThread(() -> IntStream.rangeClosed(1, 250).filter(a -> session.getPages()
            .stream().flatMap(p -> p.getAll().stream()).noneMatch(c -> c.isAccessory() && c.getAddress() == a)).findFirst().getAsInt());
        String label = fresh + Accessory.getProtocolStringForName(was.name());

        try
        {
            Components.run(() -> drawn.setLogicalAddress(fresh, was, false));
            Components.run(() -> session.guards().setProtectingSignals(station, Collections.singletonList(signal)));

            assertEquals(exitGuards(station), Collections.singletonList(signal),
                "precondition: the signal is not the station's exit guard");

            // The signal takes its own address back behind the setup's back, so no square carries the guard's any more
            Components.run(() -> drawn.setLogicalAddress(address, was, false));

            StationSettingsWindow window = StationDoors.open(panel, station);
            JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");

            assertEquals(rowsOf(guard).get(0),
                I18n.f("autosetup.ui.signalListEntryOffDiagram", label), "the guard's row");
            assertEquals(Components.onTheEventThread(() -> session.guards().protectingSignalNames().get(station)),
                Collections.singletonList("Signal " + label), "the guard on no square is not commanded");
        }
        finally
        {
            Components.run(() -> drawn.setLogicalAddress(address, was, false));
        }
    }

    /**
     * While a guard is picked on the diagram a signal with no address is gray, as a click cannot take it, and one with
     * an address is in color; the guard window's (i) says a signal needs an address (FR-326).
     *
     * MUTATION: drop the `InfoMark` from the guard window's buttons, and this fails.
     */
    @Test(timeOut = 180000)
    public void testASignalWithNoAddressIsGrayWhilePickingAndTheWindowSaysWhy() throws Exception
    {
        TileKey station = stations().get(0);
        List<TileKey> two = signals(2);
        LayoutDiagramComponent bare = drawnAt(two.get(0));
        Accessory accessory = bare.getAccessory();
        String why = TooltipText.wrapped(I18n.t("autosetup.ui.signalNeedsAnAddress"));

        StationSettingsWindow window = StationDoors.open(panel, station);
        JDialog guard = StationDoors.openGuardWindow(window, "station.exitGuardChange");

        assertFalse(Components.onTheEventThread(() -> Components.all(guard, JLabel.class, l -> why.equals(l.getToolTipText())))
            .isEmpty(), "the guard window has no (i) saying a signal needs an address");

        try
        {
            // A signal whose address was never set carries no accessory
            Components.run(() -> bare.setAccessory(null));

            pressByClick(guard);

            assertTrue(Components.onTheEventThread(() -> panel.annotationFor(two.get(0)).isInGray()),
                "a signal with no address is in color while picking, as if a click could take it");
            assertFalse(Components.onTheEventThread(() -> panel.annotationFor(two.get(1)).isInGray()),
                "precondition: a signal with an address is gray while picking");
        }
        finally
        {
            Components.run(() -> bare.setAccessory(accessory));
        }
    }

    /** The component drawn on a square of the main page, as the editor reads it. */
    private static LayoutDiagramComponent drawnAt(TileKey square)
    {
        return Components.onTheEventThread(() -> session.getPages().stream().filter(p -> p.getName().equals(square.getPage()))
            .findFirst().get().getComponent(square.getX(), square.getY()));
    }

    /** How many accessories on this page, or on any for null, carry this one's address and protocol. */
    private static long carrying(LayoutDiagramComponent drawn, String page)
    {
        return Components.onTheEventThread(() -> session.getPages().stream()
            .filter(p -> page == null || p.getName().equals(page)).flatMap(p -> p.getAll().stream())
            .filter(c -> c.isAccessory() && c.getAddress() == drawn.getAddress() && c.getProtocol() == drawn.getProtocol()).count());
    }

    /** A click on a square, posted: the window it brings back holds the event thread until it closes. */
    private void clickLater(TileKey square)
    {
        SwingUtilities.invokeLater(() -> panel.tileClicked(square, session.getGraph().getTiles().get(square), false));
    }

    private static JDialog guardWindowBack()
    {
        JDialog guard = StationDoors.awaitGuardWindow();

        assertNotNull(guard, "the guard window did not come back");

        return guard;
    }

    /** Presses the guard window's Click It on the Diagram, which hands the next click to the diagram. */
    private void pressByClick(JDialog guard)
    {
        Components.run(() -> Components.withText(guard, I18n.t("autosetup.ui.optionClickSignal")).doClick());

        Components.settle();

        assertTrue(Components.onTheEventThread(panel::isFocusedOnSignals), "precondition: no click on a signal is awaited");
    }

    /** The signals of the station's exit guard, as they are now. */
    private static List<TileKey> exitGuards(TileKey station)
    {
        return Components.onTheEventThread(() -> new ArrayList<>(session.guards().getProtectingSignals(station)));
    }

    /** A signal on the page that is neither of the station's guards, so a click pairs it without a refusal. */
    private static TileKey anUnpairedSignal(TileKey station)
    {
        return Components.onTheEventThread(() ->
        {
            for (Map.Entry<TileKey, LayoutDiagramComponent> each : session.getGraph().getTiles().entrySet())
            {
                TileKey k = each.getKey();

                if (each.getValue().isSignal() && PAGE.equals(k.getPage()) && !session.guards().getProtectingSignals(station).contains(k)
                    && !session.guards().getEntrySignals(station).contains(k)) return k;
            }

            throw new AssertionError("precondition: no unpaired signal on " + PAGE);
        });
    }

    // ------------------------------------------------------------------------------------------------ MT-961

    /**
     * The notices stand under the picture (Adam: "'only trains up to 4 long are sent here' plus other notices should be
     * below the 'on the track diagram' area"): TopR1ParkLong made a plain station that takes trains up to 4 long.  What
     * a cell cannot say is its hover now (FR-226), so the can't-leave warning is the one notice.
     *
     * MUTATION: put `problem` back under the table in `StationMatrixPanel` rather than in `notices`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheNoticesStandUnderThePicture() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, StandingTrain.squareNamed(session, "TopR1ParkLong"));

        StationDoors.press(window, "station.preset.STATION");
        StationDoors.typeAndEnter(window, "station.maxLength", "4");
        StationDoors.current(window);

        Component picture = StationDoors.part(window, "station.picture", Component.class);
        Component problem = StationDoors.part(window, "station.matrixProblem", Component.class);

        assertTrue(Components.onTheEventThread(problem::isVisible), "precondition: no can't-leave warning for a station");

        assertTrue(top(problem) >= top(picture) + Components.onTheEventThread(picture::getHeight),
            "the can't-leave warning is not under the picture");
    }

    /**
     * Station Settings keeps its height as the notices under the picture come and go while TopR1ParkLong is edited (Adam:
     * "that way, the height of the window doesn't change"): room is kept for them when there are none.
     *
     * MUTATION: drop the room kept in `StationMatrixPanel.notices`' preferred size, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheWindowKeepsItsHeightAsTheNoticesComeAndGo() throws Exception
    {
        StationSettingsWindow window = StationDoors.open(panel, StandingTrain.squareNamed(session, "TopR1ParkLong"));
        JLabel problem = StationDoors.part(window, "station.matrixProblem", JLabel.class);

        StationDoors.press(window, "station.preset.TERMINUS");
        StationDoors.current(window);

        assertFalse(Components.onTheEventThread(problem::isVisible), "precondition: a warning for the terminus");

        int height = Components.onTheEventThread(window::getHeight);

        String[] steps = {"station.preset.STATION", "station.maxLength", "station.preset.TERMINUS"};

        for (String step : steps)
        {
            if (step.equals("station.maxLength")) StationDoors.typeAndEnter(window, step, "4");
            else StationDoors.press(window, step);

            StationDoors.current(window);

            assertEquals((int) Components.onTheEventThread(window::getHeight), height, "the window's height changed at " + step
                + ", which shows: " + StationDoors.said(window, "station.matrixProblem"));

            if (step.equals("station.preset.STATION"))
            {
                assertTrue(Components.onTheEventThread(problem::isVisible), "precondition: no warning came for a station");
            }
        }

        assertFalse(Components.onTheEventThread(problem::isVisible), "precondition: the warning did not go");
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** Station Settings' bounds as it first opens over an editor with these bounds. */
    private Rectangle boundsOfAFreshWindow(Rectangle bounds) throws Exception
    {
        Questions.closeAll();

        Components.run(() ->
        {
            editor.setBounds(bounds);
            editor.validate();
        });

        StationSettingsWindow window = StationDoors.open(panel, stations().get(0));

        return Components.onTheEventThread(window::getBounds);
    }

    private static List<TileKey> signals(int count)
    {
        return Components.onTheEventThread(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (Map.Entry<TileKey, LayoutDiagramComponent> each : session.getGraph().getTiles().entrySet())
            {
                if (out.size() < count && each.getValue().getType() == org.traincontrol.base.LayoutDiagramComponent.componentType.SIGNAL
                    && each.getValue().getAccessory() != null && PAGE.equals(each.getKey().getPage())) out.add(each.getKey());
            }

            return out;
        });
    }

    private void closeBy(String route, StationSettingsWindow window) throws Exception
    {
        switch (route)
        {
            case "close box":
                pressTheCloseBox(window);
                break;
            case "Close button":
                StationDoors.close(window);
                break;
            default:
                FrozenEditor.dispose(editor);
        }
    }

    private static void pressTheCloseBox(Window window)
    {
        Components.run(() -> window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING)));
    }

    private static TileKey aSignal()
    {
        return Components.onTheEventThread(() ->
        {
            for (Map.Entry<TileKey, LayoutDiagramComponent> each : session.getGraph().getTiles().entrySet())
            {
                if (each.getValue().isSignal() && PAGE.equals(each.getKey().getPage())) return each.getKey();
            }

            return null;
        });
    }

    private static List<TileKey> stations()
    {
        return Components.onTheEventThread(() ->
        {
            List<TileKey> out = new ArrayList<>();

            for (TileKey k : session.getReducer().getPoints().keySet())
            {
                if (session.getStore().isStation(k) && PAGE.equals(k.getPage())) out.add(k);
            }

            return out;
        });
    }

    private void layOut()
    {
        Components.run(() ->
        {
            editor.getContentPane().setSize(1500, 870);
            layoutAll(editor.getContentPane());
        });
    }

    private static int left(Component c)
    {
        return Components.onTheEventThread(() -> SwingUtilities.convertPoint(c, 0, 0, SwingUtilities.getRootPane(c)).x);
    }

    private static int top(Component c)
    {
        return Components.onTheEventThread(() -> SwingUtilities.convertPoint(c, 0, 0, SwingUtilities.getRootPane(c)).y);
    }

    private static void layoutAll(Component c)
    {
        if (c instanceof Container)
        {
            c.doLayout();

            for (Component k : ((Container) c).getComponents()) layoutAll(k);
        }
    }
}
