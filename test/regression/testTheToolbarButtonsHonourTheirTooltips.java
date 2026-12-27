package regression;

import java.awt.Dimension;
import java.awt.event.ActionEvent;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.swing.JMenuItem;
import javax.swing.JToolTip;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.I18n;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.ProgramConstants;
import support.SandboxedWindow;
import support.TestStation;

/**
 * The four arrow buttons do what their own tooltips say a Control or Alt click does.
 *
 * `ui.main.tooltip.switchDir` says "(+Control to force reverse)" and `incrSpeed` "(+Control to fine-tune, +Alt for 2x
 * increment)".  Driven at the listeners with events that carry the modifiers (`doClick()` cannot carry a mask, and a
 * `KeyEvent` would go to the key handler); the keyboard's own arms pass `null` for the plain case, so `null` is tested
 * too.  Each claim has its own window, built but not displayed, since `display()` takes the keyboard away from whatever
 * the operator is doing.
 *
 * @author Adam
 */
public class testTheToolbarButtonsHonourTheirTooltips
{
    /** How long to wait for a locomotive to answer; every door here hands the work to a thread. */
    private static final int PATIENCE = 4000;

    /**
     * How long to let the thread a door starts run before believing what the locomotive says: a check taken at once
     * reads the state the previous press left, which is how a force-reverse test could pass against a toggle.
     */
    private static final int SETTLE = 500;

    private static final int STEP = ProgramConstants.integer(TrainControlUI.class, "SPEED_STEP");

    private SandboxedWindow window;

    private TrainControlUI ui;

    /** On the throttle, and built rather than borrowed: the model's database is Adam's own. */
    private MarklinLocomotive loc;

    /** How many direction commands have been sent since it was last zeroed. */
    private final AtomicInteger directions = new AtomicInteger();

    @BeforeMethod
    public void open() throws Exception
    {
        Display.needed("the buttons are on the window");

        window = new SandboxedWindow();
        window.hold(LayoutSandbox.open());

        MarklinControlStation model = TestStation.simulated();

        ui = window.openWindow(model);
        loc = new MarklinLocomotive(model, 80, MarklinLocomotive.decoderType.MM2, "Tooltip Test Loc");

        model.setSentMessageObserver(sent ->
        {
            if (sent.getCommand() != null && sent.getCommand() == CS2Message.CMD_LOCO_DIRECTION) directions.incrementAndGet();
        });

        assertEquals(loc.getSpeed(), 0, "precondition: a new locomotive is not at a stand");
    }

    @AfterMethod(alwaysRun = true)
    public void close() throws Exception
    {
        if (window != null) window.close();
    }

    /**
     * Control on Switch Direction forces a direction instead of toggling one.  Twice in each direction: a force that
     * has something to do and one that has nothing to do, which is the half a toggle gets wrong.
     */
    @Test
    public void testControlOnADirectionButtonForcesThatDirection() throws Exception
    {
        loc.setDirection(Locomotive.locDirection.DIR_FORWARD);

        press("LeftArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(awaitDirection(false),
            "Control plus the reverse button left the locomotive going forward; the tooltip on that"
            + " button says it forces reverse");

        // And again, with nothing to do: a toggle would send it forward here.  Waited for by the command, not by a
        // clock, because the state it should leave (still reversed) is the one the press before it left.
        directions.set(0);

        press("LeftArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(Components.waitFor(() -> directions.get() > 0, PATIENCE),
            "Control plus the reverse button sent no direction command at all, so nothing here says"
            + " whether it forces or toggles");

        assertTrue(awaitDirection(false),
            "Control plus the reverse button TOGGLED a locomotive that was already reversed; the"
            + " tooltip says force, and a force is not a toggle");

        press("RightArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(awaitDirection(true),
            "Control plus the forward button did not send the locomotive forward");

        press("RightArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(awaitDirection(true),
            "Control plus the forward button toggled a locomotive that was already going forward");
    }

    /** A plain click on either direction button still toggles, as it always has. */
    @Test
    public void testAPlainClickOnADirectionButtonStillToggles() throws Exception
    {
        loc.setDirection(Locomotive.locDirection.DIR_FORWARD);

        press("LeftArrowLetterButtonPressed", 0);

        assertTrue(awaitDirection(false), "a plain click no longer toggles the direction");

        press("LeftArrowLetterButtonPressed", 0);

        assertTrue(awaitDirection(true), "a plain click no longer toggles the direction back");

        // And the keyboard's own call, which hands over no event at all.
        press("RightArrowLetterButtonPressed", null);

        assertTrue(awaitDirection(false),
            "the keyboard's plain arrow, which calls this with a null event, stopped toggling");
    }

    /**
     * Alt doubles the step and Control fine-tunes it, on both speed buttons: `SPEED_STEP * 2` for Alt and `1` for
     * Control, as the key handler has it.
     */
    @Test
    public void testTheSpeedButtonsReadAltAndControl() throws Exception
    {
        assertTrue(awaitSpeed(0), "precondition: the locomotive did not start at a stand");

        press("UpArrowLetterButtonPressed", ActionEvent.ALT_MASK);

        assertTrue(awaitSpeed(STEP * 2),
            "Alt plus Increase Speed moved " + loc.getSpeed() + " instead of " + STEP * 2 + "; the tooltip on that button promises a 2x"
            + " increment, and the keyboard's Alt+Up has always given one");

        press("DownArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(awaitSpeed(STEP * 2 - 1),
            "Control plus Decrease Speed moved to " + loc.getSpeed() + " rather than one step"
            + " down; the tooltip promises fine-tuning");

        press("UpArrowLetterButtonPressed", ActionEvent.CTRL_MASK);

        assertTrue(awaitSpeed(STEP * 2),
            "Control plus Increase Speed did not move by one");

        press("DownArrowLetterButtonPressed", ActionEvent.ALT_MASK);

        assertTrue(awaitSpeed(0), "Alt plus Decrease Speed did not take two steps off");
    }

    /** A plain click, and the keyboard's null event, still move one ordinary step. */
    @Test
    public void testAPlainClickOnASpeedButtonStillMovesOneStep() throws Exception
    {
        press("UpArrowLetterButtonPressed", 0);

        assertTrue(awaitSpeed(STEP),
            "a plain click on Increase Speed no longer moves one step");

        press("DownArrowLetterButtonPressed", null);

        assertTrue(awaitSpeed(0),
            "the keyboard's plain Down, which calls this with a null event, no longer moves one step");
    }

    /** Presses one of the four buttons with the given modifier mask, or null for the keyboard's own plain call. */
    private void press(String button, Integer modifiers)
    {
        final ActionEvent event = modifiers == null ? null
            : new ActionEvent(ui, ActionEvent.ACTION_PERFORMED, "pressed", modifiers);

        // The throttle is set in the same turn as the press: start-up puts the locomotive it remembers back on the
        // throttle some time after the window is wired
        Components.run(() ->
        {
            MainWindow.setActiveLocomotive(ui, loc);
            MainWindow.call(ui, button, event);
        });
    }

    private boolean awaitSpeed(int speed) throws Exception
    {
        return awaitOnceStarted(() -> loc.getSpeed() == speed);
    }

    private boolean awaitDirection(boolean forward) throws Exception
    {
        return awaitOnceStarted(() -> loc.goingForward() == forward);
    }

    /** Waits for what the locomotive says, once the thread the press started has had its time to run. */
    private static boolean awaitOnceStarted(BooleanSupplier says) throws Exception
    {
        Thread.sleep(SETTLE);

        return Components.waitFor(says, PATIENCE);
    }

    /**
     * A short tooltip on the Layouts menu is exactly as wide as its text, and a long one still wraps (OB-358).  The
     * reference is the same sentence shown plain: a tooltip that holds it on one line is that size.
     */
    @Test
    public void testAShortLayoutTooltipIsAsWideAsItsText() throws Exception
    {
        // The item shown: the Manage Pages menu behind it is hidden
        JMenuItem create = ui.layoutMenus().managePagesItem();

        assertTrue(create != null && create.getText().equals(I18n.t("ui.main.toolbar.managePages")),
            "precondition: the item found is not Manage Pages");

        String sentence = I18n.t("ui.main.toolbar.tooltip.modifyLayout");

        assertEquals(tooltipSize(create.getToolTipText()).width, tooltipSize(sentence).width,
            "the tooltip on Manage Pages is drawn " + tooltipSize(create.getToolTipText()).width
            + "px wide for a sentence that is " + tooltipSize(sentence).width + "px on one line, so the"
            + " box has room to spare at its end: " + create.getToolTipText());

        // The other side: a long one still wraps, so it is taller than one line.
        String long1 = "Creates a blank track diagram that you can edit visually, with every track, signal and"
            + " switch placed where you put it and nothing else.";

        String wrapped = TooltipText.wrappedIfLong(long1);

        assertTrue(tooltipSize(wrapped).height > tooltipSize(long1).height,
            "a long tooltip did not wrap at all, so it runs off the edge of the display: " + wrapped);
    }

    /** The size Swing lays a tooltip with this text out at. */
    private static Dimension tooltipSize(String text)
    {
        JToolTip tip = new JToolTip();

        tip.setTipText(text);

        return tip.getPreferredSize();
    }
}
