package org.traincontrol.gui.util;

import java.awt.Component;
import javax.swing.JOptionPane;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/** What an accessory click or a door that sends a train asks first: the power, with its yes, and an autonomy run. */
public final class TrackPower
{
    /** The answers of `ask` that go on; any other is a no. */
    public static final int TURN_ON = 0, WITHOUT = 1;

    private TrackPower()
    {
    }

    /** Asks to turn the power on; `without` also offers to go on without it. */
    public static int ask(Component asked, Component main, String message, boolean without)
    {
        String on = I18n.t("layout.ui.optionTurnPowerOnAndProceed");
        Object[] options = without ? new Object[] {on, I18n.t("layout.ui.optionProceed"), I18n.t("ui.cancel")}
            : new Object[] {on, I18n.t("ui.cancel")};
        int answer = Dialogs.option(asked, main, message, I18n.t("layout.ui.dialogPleaseConfirm"),
            JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, options, on);
        return answer == TURN_ON || without && answer == WITHOUT ? answer : JOptionPane.CLOSED_OPTION;
    }

    /** Asks before an accessory is switched by hand during a run: one that protects an occupied platform, else one on a route. */
    public static boolean askDuringARun(Component asked, Component main, boolean protecting)
    {
        Object[] options = {I18n.t("ui.ok"), I18n.t("ui.cancel")};

        // Escape and the close box are a no
        return Dialogs.option(asked, main, I18n.t(protecting ? "layout.ui.confirmAccessoryProtecting"
            : "layout.ui.confirmAccessoryActiveRoute"), I18n.t("layout.ui.dialogPleaseConfirm"),
            JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, options, options[0]) == 0;
    }

    /** Turns the power on, off the event thread; whether the station confirmed it in time. */
    public static boolean turnOn(ViewListener model)
    {
        boolean on = false;
        model.go();
        try
        {
            // Bounded: a station that is off never answers
            on = model.waitForPowerState(true, MarklinControlStation.POWER_STATE_TIMEOUT);
            // The power might take some time to come on
            if (model.getNetworkCommState()) Thread.sleep(1000);
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
        return on;
    }

    /** The same for an accessory, switched either way; the log names it, as it drops a repeated line. */
    public static void turnOnToSwitch(ViewListener model, int address)
    {
        if (!model.getNetworkCommState()) model.go();
        else if (!turnOn(model)) model.logf("layout.warnPowerNotConfirmed", address);
    }
}
