package org.traincontrol.gui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.TextAttribute;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.border.LineBorder;
import org.traincontrol.gui.util.UiStyle;
import org.traincontrol.gui.widgets.ApplicationLook;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.ChoiceTable;
import org.traincontrol.gui.widgets.InfoMark;
import org.traincontrol.model.StartUpScreen;
import org.traincontrol.model.View;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;

/** Start-up's Swing for the station: the look, the address question, the busy sign and the main window (D447). */
public final class Startup implements StartUpScreen
{
    /** Runs `task` on the event thread and waits; its result, or what it throws, comes back here (OB-444, OB-445). */
    static <T> T onTheEventThread(Supplier<T> task) throws InterruptedException
    {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) return task.get();

        final java.util.concurrent.atomic.AtomicReference<T> result = new java.util.concurrent.atomic.AtomicReference<>();

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> result.set(task.get()));
        }
        catch (java.lang.reflect.InvocationTargetException failed)
        {
            Throwable cause = failed.getCause();

            if (cause instanceof Error) throw (Error) cause;

            throw cause instanceof RuntimeException ? (RuntimeException) cause : new RuntimeException(cause);
        }

        return result.get();
    }

    @Override
    public void installLook() throws InterruptedException
    {
        onTheEventThread(() ->
        {
            ApplicationLook.installLookAndFeel();

            return null;
        });
    }

    @Override
    public View buildWindow() throws InterruptedException
    {
        // The constructor packs the window, so the rest of the build would race the layout a window event starts there
        return onTheEventThread(TrainControlUI::new);
    }

    @Override
    public void showConnecting(View window, String said)
    {
        // On the window itself, not a splash of its own (OB-170): a second always-on-top window spends the process's
        // single chance at the foreground, so the main window would arrive behind it.  On the event thread, waited for.
        final TrainControlUI showing = (TrainControlUI) window;
        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                // Back as the owner of windowless dialogs (OB-522), given up while the address is asked
                JOptionPane.setRootFrame(showing);
                showing.showConnecting(said);
            });
        }
        catch (InterruptedException interrupted)
        {
            Thread.currentThread().interrupt();
        }
        catch (java.lang.reflect.InvocationTargetException couldNotShow)
        {
            // Nothing here is worth failing a start-up over: the application works perfectly well without
            // the reassurance, and the alternative is refusing to start because it could not be drawn.
        }
    }

    @Override
    public void connectingFailed(View window, boolean asking)
    {
        ((TrainControlUI) window).connectingFailed();
        if (asking) JOptionPane.setRootFrame(null);
    }

    @Override
    public void tell(String said) throws InterruptedException
    {
        onTheEventThread(() ->
        {
            JDialog box = new JOptionPane(said, JOptionPane.INFORMATION_MESSAGE)
                .createDialog(null, javax.swing.UIManager.getString("OptionPane.messageDialogTitle"));

            // On top, as no shown window of ours can bring it back from behind another program's (OB-480)
            box.setAlwaysOnTop(true);
            box.setVisible(true);
            box.dispose();

            return null;
        });
    }

    @Override
    public <T> T whileTheSignSays(String message, Function<Consumer<String>, T> slow, AtomicBoolean canceled)
    {
        // No owner, as nothing else is on screen yet; the sign's closing is queued ahead of whatever start-up says next
        BusyDialog.Closer sign = BusyDialog.showUntilClosed(null, message, () -> canceled.compareAndSet(false, true),
            () -> !canceled.get(), I18n.t("ui.detectCancelTip"));

        try
        {
            return slow.apply(sign::say);
        }
        finally
        {
            sign.close();
        }
    }

    @Override
    public Map.Entry<Integer, String> askForTheAddress(String lastIP) throws InterruptedException
    {
        return onTheEventThread(() -> theAddress(lastIP));
    }

    /** The gray line under both questions for the address. */
    static JLabel whereTheAddressIs()
    {
        JLabel line = new JLabel(I18n.t("ui.hintCentralStationIp"));
        line.setForeground(new Color(110, 110, 110));
        return line;
    }

    private static Map.Entry<Integer, String> theAddress(String lastIP)
    {
        JTextField ipField = new JTextField();
        if (lastIP != null) ipField.setText(lastIP);

        Object[] options = {
            I18n.t("ui.ok"),
            I18n.t("ui.cancel"),
            I18n.t("ui.autoDetect")
        };

        Box underTheField = Box.createHorizontalBox();
        Object[] message = {
            I18n.t("ui.enterCentralStationIp"),
            whereTheAddressIs(),
            ipField,
            underTheField
        };

        JOptionPane optionPane = new JOptionPane(
            message,
            JOptionPane.PLAIN_MESSAGE,
            JOptionPane.DEFAULT_OPTION,
            null,
            options,
            options[0]
        );

        // About's look, underlined, and an outline while it has the focus; it closes the question as a button does
        JButton simulate = ChoiceTable.link(I18n.t("ui.linkTrySimulation"), () -> optionPane.setValue(3));
        simulate.setFont(UiStyle.TEXT_FONT.deriveFont(Collections.singletonMap(TextAttribute.UNDERLINE,
            TextAttribute.UNDERLINE_ON)));
        simulate.setForeground(new Color(0, 0, 115));
        simulate.setBorder(new LineBorder(simulate.getForeground())
        {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int width, int height)
            {
                if (c.hasFocus()) super.paintBorder(c, g, x, y, width, height);
            }
        });
        underTheField.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        underTheField.add(simulate);
        underTheField.add(Box.createHorizontalStrut(6));
        underTheField.add(InfoMark.label(I18n.t("ui.infoTrySimulation")));

        JDialog dialog = optionPane.createDialog(I18n.t("ui.ipAddressInputTitle"));
        // On top, so it is never left behind another program's window (OB-480)
        dialog.setAlwaysOnTop(true);

        // The application's own icon (OB-105): with no owner window Swing would give it the coffee cup.  Quietly, since
        // a missing icon must not stop the question (OB-124).
        try
        {
            ApplicationLook.applyWindowIcon(dialog);
        }
        catch (RuntimeException noIcon)
        {
            // Decoration only - see above.
        }

        // To ensure the text field is focused
        dialog.addWindowFocusListener(new WindowAdapter()
        {
            @Override
            public void windowGainedFocus(WindowEvent e)
            {
                ipField.requestFocusInWindow();
            }
        });

        dialog.setVisible(true);

        Object selectedValue = optionPane.getValue();
        int selectedOption = selectedValue instanceof Integer ? (Integer) selectedValue : JOptionPane.CLOSED_OPTION;
        for (int i = 0; i < options.length; i++)
        {
            if (options[i].equals(selectedValue))
            {
                selectedOption = i;
                break;
            }
        }

        return new java.util.AbstractMap.SimpleImmutableEntry<>(selectedOption, ipField.getText());
    }

    @Override
    public boolean wire(View window, ViewListener station) throws InterruptedException
    {
        final TrainControlUI theUI = (TrainControlUI) window;
        final CountDownLatch latch = new CountDownLatch(1);

        // Whether the window was built: invokeLater keeps what the posted lambda throws from the code around it.
        final java.util.concurrent.atomic.AtomicBoolean built =
            new java.util.concurrent.atomic.AtomicBoolean(false);

        javax.swing.SwingUtilities.invokeLater(() ->
        {
            try
            {
                // null, not the latch: the one release is the finally's, after `built` is set.
                theUI.setViewListener(station, null);

                built.set(true);
            }
            catch (Throwable ex)
            {
                station.logf("ui.errorInitializing");
                station.log(ex instanceof Exception ? (Exception) ex : new Exception(ex));

                try
                {
                    Thread.sleep(1000);
                } catch (InterruptedException ex1)
                {
                    Thread.currentThread().interrupt();
                }
            }
            finally
            {
                // Counted down whatever happened, a failed build too, or the untimed wait below hangs (OB-077).
                latch.countDown();

                // The notice stays: it is on the window, and hiding it here made the window close and reopen.
            }
        });

        // await() can throw too, so its catch takes the notice down.
        try
        {
            latch.await();
        }
        catch (InterruptedException interrupted)
        {
            // Only on the way out: on the ordinary path `display()` replaces the notice.
            theUI.connectingFailed();

            throw interrupted;
        }

        // A start-up that never built the window takes the notice down; on success `display()` replaces it.
        if (!built.get()) theUI.connectingFailed();

        return built.get();
    }

    @Override
    public void display(View window, Runnable shown)
    {
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            ((TrainControlUI) window).display();
            shown.run();
        });
    }
}
