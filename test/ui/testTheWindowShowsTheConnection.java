package ui;

import support.MainWindow;
import support.ProgramConstants;
import java.awt.Dimension;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.marklin.udp.NetworkProxy;
import support.Components;
import support.Display;
import support.Reflect;
import support.TcpStation;

/**
 * The main window shows the state of the connection to the Central Station: the keyboard tab's line names the station
 * and "(UDP)" once a CS3's TCP connection has been given up for UDP; in the lower right a dot and the latency while it
 * answers, a red triangle with words while it is not answering or not connected, or a yellow one throughout a simulation.
 */
public class testTheWindowShowsTheConnection
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static NetworkProxy proxy;

    /** The triangle as the window was built, in a simulation: its icon drawn, its tooltip, and whether it shows. */
    private static java.awt.image.BufferedImage simulatedIcon;
    private static String simulatedTip;
    private static boolean simulatedShown;
    private static String simulatedLine;
    private static String simulatedText;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("the latency and Power OFF are on the main window");

        sandbox = support.LayoutSandbox.open(support.Scenario.folderFor("single-switch"));
        model = support.TestStation.simulatedWithWindowInDebug();
        ui = (TrainControlUI) model.getGUI();
        proxy = (NetworkProxy) Reflect.get(MarklinControlStation.class, model, "NetworkInterface");

        JLabel triangle = MainWindow.part(ui, "connectionMark");

        Components.onTheEventThread(() ->
        {
            simulatedIcon = drawnIcon(triangle);
            simulatedTip = triangle.getToolTipText();
            simulatedText = triangle.getText();
            simulatedShown = triangle.isVisible();
            simulatedLine = ((JLabel) MainWindow.part(ui, "latencyLabel")).getText();
            return null;
        });

        // The other claims are about a real station, which is not a simulation: the window asks the model which it is
        Reflect.set(MarklinControlStation.class, model, "simulation", false);
        answered();
    }

    /**
     * In a simulation there is no Central Station to answer: the triangle shows from the start, yellow, with the words
     * Simulation Mode, and its tooltip says TrainControl is simulating (FR-267).
     *
     * MUTATION: pass `simulated` rather than `!simulated` to `RowIcons.warning` in `TrainControlUI.markTheConnection`, or
     * drop the simulation's words, and this fails.
     */
    @Test
    public void testASimulationShowsTheYellowTriangleFromTheStart() throws Exception
    {
        assertTrue(simulatedShown, "no triangle in a simulation");
        assertEquals(simulatedText, org.traincontrol.util.I18n.t("ui.main.simulationMode"), "the words in a simulation");
        assertEquals(simulatedTip, org.traincontrol.util.I18n.t("ui.main.tooltip.simulation"),
            "the triangle does not say TrainControl is simulating");
        assertEquals(triangleColor(simulatedIcon), "yellow", "the simulation's triangle");
    }

    /** "red" or "yellow" for a 16 px triangle drawn all of one of them, else its counts of each. */
    private static String triangleColor(java.awt.image.BufferedImage drawn)
    {
        int red = 0, amber = 0;

        for (int argb : drawn.getRGB(0, 0, 16, 16, null, 0, 16))
        {
            if ((argb >>> 24) < 255) continue;

            if (amber(argb)) amber++;
            if (((argb >> 16) & 255) > 180 && ((argb >> 8) & 255) < 80 && (argb & 255) < 80) red++;
        }

        return red > 40 && amber == 0 ? "red" : amber > 40 && red == 0 ? "yellow" : red + " red, " + amber + " amber";
    }

    /** The corner's triangle as it is drawn now, by `triangleColor`. */
    private static String triangleColor()
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");

        return Components.onTheEventThread(() -> triangleColor(drawnIcon(mark)));
    }

    /** The label's 16 px icon drawn alone; on the event thread. */
    private static java.awt.image.BufferedImage drawnIcon(JLabel label)
    {
        java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = drawn.createGraphics();

        label.getIcon().paintIcon(label, g, 0, 0);
        g.dispose();
        return drawn;
    }

    /** Where the label's painter puts its icon beside `text`, in the label; on the event thread. */
    private static java.awt.Rectangle iconIn(JLabel label, String text)
    {
        java.awt.Rectangle icon = new java.awt.Rectangle();

        SwingUtilities.layoutCompoundLabel(label, label.getFontMetrics(label.getFont()), text, label.getIcon(),
            label.getVerticalAlignment(), label.getHorizontalAlignment(), label.getVerticalTextPosition(),
            label.getHorizontalTextPosition(), new java.awt.Rectangle(label.getSize()), icon, new java.awt.Rectangle(),
            label.getIconTextGap());
        return icon;
    }

    /** The corner's icon: "Dot", "TurningArc" (the spinner) or "triangle" (`RowIcons.warning`). */
    private static String iconKind()
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");
        String name = Components.onTheEventThread(() -> mark.getIcon().getClass().getSimpleName());

        return name.isEmpty() ? "triangle" : name;
    }

    /** Shows or hides the window, as the operator would. */
    private static void shown(boolean visible)
    {
        Components.onTheEventThread(() ->
        {
            ui.setVisible(visible);
            return null;
        });
    }

    /** The tooltip while the station is not answering, naming the ping interval. */
    private static String notAnsweringTip()
    {
        return org.traincontrol.util.I18n.f("ui.main.tooltip.stationNotAnswering", ProgramConstants.integer(TrainControlUI.class, "PING_INTERVAL") / 1000);
    }

    /**
     * While a connected station is not answering the spinner turns, its timer running only then and only on screen:
     * not while the station answers, not with the window hidden, and not once the station answers again; the tooltip
     * names how often TrainControl tries (FR-267).
     *
     * MUTATION: start `spin` whatever the corner shows, or leave the interval out of the tooltip, in
     * `TrainControlUI.markTheConnection`, and this fails.
     */
    @Test
    public void testTheSpinnerTurnsOnlyWhileReconnecting() throws Exception
    {
        javax.swing.Timer spin = (javax.swing.Timer) Reflect.get(TrainControlUI.class, ui, "spin");
        model.setNetworkCommState(true);

        try
        {
            shown(true);
            pill(12);
            assertFalse(spin.isRunning(), "the spinner's timer runs while the station answers");

            notAnswering(true);
            assertEquals(iconKind(), "TurningArc", "no spinner while not answering");
            assertTrue(spin.isRunning(), "the spinner does not turn while not answering");
            assertEquals(mark()[1], "Connection lost. TrainControl retries every " + ProgramConstants.integer(TrainControlUI.class, "PING_INTERVAL") / 1000
                + " seconds; Power OFF still uses any working connection.", "the tooltip while not answering");

            shown(false);
            SwingUtilities.invokeAndWait(() -> { });
            assertFalse(spin.isRunning(), "the spinner's timer runs with the window hidden");
            shown(true);
            SwingUtilities.invokeAndWait(() -> { });
            assertTrue(spin.isRunning(), "the spinner did not turn again once the window showed");

            notAnswering(false);
            assertFalse(spin.isRunning(), "the spinner's timer runs after the station answered");
        }
        finally
        {
            notAnswering(false);
            shown(false);
            disconnect();
        }
    }

    /**
     * Nor does it turn while the window is minimized, which still counts as showing: it stops when the window is
     * minimized while reconnecting and turns again once the window is restored (FR-267).
     *
     * MUTATION: drop the minimized check from `TrainControlUI.spinWhileShown`, or its window state listener, and this
     * fails.
     */
    @Test
    public void testTheSpinnerStopsWhileTheWindowIsMinimized() throws Exception
    {
        javax.swing.Timer spin = (javax.swing.Timer) Reflect.get(TrainControlUI.class, ui, "spin");
        model.setNetworkCommState(true);

        try
        {
            shown(true);
            notAnswering(true);
            assertTrue(spin.isRunning(), "precondition: the spinner turns while not answering");

            SwingUtilities.invokeAndWait(() -> ui.setExtendedState(java.awt.Frame.ICONIFIED));
            assertTrue(support.Settle.until(() -> !spin.isRunning(), 5000), "the spinner turns with the window minimized");

            SwingUtilities.invokeAndWait(() -> ui.setExtendedState(java.awt.Frame.NORMAL));
            assertTrue(support.Settle.until(spin::isRunning, 5000), "the spinner did not turn again once restored");
        }
        finally
        {
            SwingUtilities.invokeAndWait(() -> ui.setExtendedState(java.awt.Frame.NORMAL));
            notAnswering(false);
            shown(false);
            disconnect();
        }
    }

    /** The words beside the corner's triangle, or null while it shows the latency's dot (or nothing). */
    private static String words()
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");

        return Components.onTheEventThread(() -> mark.isVisible() && mark.getIcon() != null
            && !mark.getIcon().getClass().getSimpleName().equals("Dot") ? mark.getText() : null);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (sandbox != null) sandbox.close();
    }

    /** A ping answered in 12 ms, as the window shows it once the event thread has run. */
    private static void answered() throws Exception
    {
        ui.updateLatency(12);
        SwingUtilities.invokeAndWait(() -> { });
    }

    private static String latency() throws Exception
    {
        JLabel label = MainWindow.part(ui, "latencyLabel");

        answered();

        return Components.onTheEventThread(label::getText);
    }

    /**
     * The station line names the protocol in use, then the station's address: TCP while a CS3 is on TCP, UDP once that
     * connection is given up, and UDP for a CS2, which uses nothing else; none in a simulation with no station.  Once
     * given up, the corner says it is reconnecting until the station answers over UDP (OB-625).
     *
     * MUTATION: name UDP in `TrainControlUI.nameTheStation` whatever the model's transport is, and this fails.  And: in
     * `NetworkProxy.isNotAnswering`, take out `this.unheard`.
     */
    @Test(timeOut = 60000)
    public void testTheLatencyNamesTheProtocolInUse() throws Exception
    {
        assertFalse(latency().endsWith("P)"), "a simulation with no station named a protocol: " + latency());

        TcpStation station = new TcpStation();

        try
        {
            model.setNetworkCommState(true);
            assertTrue(latency().endsWith(via("UDP")), "a CS2, which uses UDP, was not said to: " + latency());

            proxy.connectOverTcp(station.port());
            assertTrue(latency().endsWith(via("TCP")), "a CS3 on TCP was not said to be: " + latency());

            station.close();
            assertTrue(Components.waitFor(() -> tcpGivenUp(), 30000), "precondition: the closed connection was kept");
            assertTrue(latency().endsWith(via("UDP")), "a CS3 whose TCP connection was given up was not said to be on UDP: "
                + latency());
            assertNotNull(words(), "the corner does not say reconnecting though the station has not answered over UDP");

            // An answer to a ping, not the Central Station's own, whose serial number a later claim waits for
            byte[] answer = new CS2Message(CS2Message.CAN_CMD_PING, 0x4711, true, new byte[] {0, 0, 0, 0, 0, 0, 0, 1})
                .getRawMessage();

            try (java.net.DatagramSocket out = new java.net.DatagramSocket())
            {
                out.send(new java.net.DatagramPacket(answer, answer.length, java.net.InetAddress.getByName("127.0.0.1"),
                    ((java.net.DatagramSocket) Reflect.get(NetworkProxy.class, proxy, "socket")).getLocalPort()));
            }

            assertTrue(Components.waitFor(() -> !model.isReplacingConnection(), 10000), "the answer was not heard");
            answered();
            assertNull(words(), "the corner still says reconnecting though the station answered over UDP");
        }
        finally
        {
            station.close();
            model.setNetworkCommState(false);
            Reflect.set(NetworkProxy.class, proxy, "tcpPort", 0);
        }
    }

    /** The line's parentheses with the station's address: "(UDP, 127.0.0.1)" (FR-292). */
    private static String via(String protocol)
    {
        return "(" + protocol + ", " + model.getIP() + ")";
    }

    /** The corner mark laid out: {text (null when hidden), tooltip, width, color at its icon's middle, preferred width}. */
    private static Object[] mark()
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");

        return Components.onTheEventThread(() ->
        {
            ui.validate();

            java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(Math.max(1, mark.getWidth()),
                Math.max(1, mark.getHeight()), java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = drawn.createGraphics();

            mark.paint(g);
            g.dispose();

            java.awt.Rectangle icon = iconIn(mark, mark.getText());
            int middle = mark.isVisible() && icon.width > 0 ? drawn.getRGB(icon.x + icon.width / 2, icon.y + icon.height / 2) : 0;

            return new Object[] {mark.isVisible() ? mark.getText() : null, mark.getToolTipText(), mark.getWidth(),
                color(middle), mark.getPreferredSize().width};
        });
    }

    /** The corner mark after an answer in `ms`. */
    private static Object[] pill(double ms) throws Exception
    {
        ui.updateLatency(ms);
        SwingUtilities.invokeAndWait(() -> { });

        return mark();
    }

    /** "green", "yellow", "red" or "gray" for a pixel of the dot's colors (FR-267), else its hex. */
    private static String color(int argb)
    {
        int rgb = argb & 0xffffff;

        if ((argb >>> 24) < 255) return Integer.toHexString(argb);

        return rgb == 0x28a745 ? "green" : rgb == 0xf0be00 ? "yellow" : rgb == 0xdc2828 ? "red" : rgb == 0xa0a0a0 ? "gray"
            : Integer.toHexString(argb);
    }

    /** Ends a claim that connected: no station, and the window told so. */
    private static void disconnect() throws Exception
    {
        model.setNetworkCommState(false);
        answered();
    }

    /**
     * While a station answers, the corner shows a dot and the latest latency in plain gray text: the dot green to
     * PING_ORANGE (100 ms), yellow to PING_RED (300 ms), red past it; the raw figure up to ten seconds, then ">10 s"
     * (FR-267, OB-527).
     *
     * MUTATION: color the dot green whatever the latency in `TrainControlUI.markTheConnection`, or show ">1 s" past
     * 999 ms in `TrainControlUI.latencyFigure`, and this fails.
     */
    @Test
    public void testTheDotShowsTheLatencyInItsBandsColor() throws Exception
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");
        model.setNetworkCommState(true);

        try
        {
            double[] ms = {12, 100, 180, 300, 420, 1500, 4500, 10000, 12000};
            String[] figures = {"12 ms", "100 ms", "180 ms", "300 ms", "420 ms", "1500 ms", "4500 ms", "10000 ms", ">10 s"};
            String[] bands = {"green", "green", "yellow", "yellow", "red", "red", "red", "red", "red"};

            for (int i = 0; i < ms.length; i++)
            {
                Object[] shown = pill(ms[i]);

                assertEquals(shown[0], figures[i], "the figure at " + ms[i] + " ms");
                assertEquals(shown[3], bands[i], "the dot's color at " + ms[i] + " ms");
                assertEquals(Components.onTheEventThread(() -> new Object[] {mark.getForeground(), mark.getFont().isPlain()}),
                    new Object[] {java.awt.Color.GRAY.darker(), true}, "the figure's color and font at " + ms[i] + " ms");
            }
        }
        finally
        {
            disconnect();
        }
    }

    /**
     * Before the station's first answer the dot is gray with "...", and says it is waiting; the first answer colors it.
     *
     * MUTATION: show the dot only once `lastLatency` is known in `TrainControlUI.markTheConnection`, and this fails.
     */
    @Test
    public void testTheDotIsGrayUntilTheFirstAnswer() throws Exception
    {
        model.setNetworkCommState(true);

        try
        {
            Reflect.set(TrainControlUI.class, ui, "lastLatency", null);
            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    Reflect.method(TrainControlUI.class, "markTheConnection", boolean.class).invoke(ui, false);
                }
                catch (ReflectiveOperationException e)
                {
                    throw new IllegalStateException(e);
                }
            });

            Object[] shown = mark();

            assertEquals(shown[0], "...", "the figure while connecting");
            assertEquals(shown[1], org.traincontrol.util.I18n.t("ui.main.tooltip.connecting"), "the tooltip while connecting");
            assertEquals(shown[3], "gray", "the dot's color while connecting");
            assertEquals(pill(12)[3], "green", "the first answer did not color the dot");
        }
        finally
        {
            disconnect();
        }
    }

    /**
     * A station that stops answering while connected shows the red spinner and Reconnecting... in the dot's place, and
     * the dot comes back with the next answer; a simulation shows the yellow triangle and Simulation Mode; started
     * normally with no station, the red triangle and Not Connected (FR-267).
     *
     * MUTATION: let the dot stand while the station is not answering, or show nothing with no station, in
     * `TrainControlUI.markTheConnection`, and this fails.
     */
    @Test
    public void testTheTrianglesSayWhatIsWrong() throws Exception
    {
        model.setNetworkCommState(true);

        try
        {
            assertEquals(pill(12)[0], "12 ms", "precondition: the dot shows");

            notAnswering(true);
            assertEquals(words(), org.traincontrol.util.I18n.t("ui.main.reconnecting"), "not answering");
            assertEquals(iconKind(), "TurningArc", "not answering: no spinner");
            assertEquals(mark()[1], notAnsweringTip());

            notAnswering(false);
            assertEquals(pill(12)[0], "12 ms", "the dot did not come back with the answer");
            assertNull(words(), "a triangle stayed with the answer");

            Reflect.set(MarklinControlStation.class, model, "simulation", true);
            answered();
            assertEquals(words(), org.traincontrol.util.I18n.t("ui.main.simulationMode"), "simulation");
            assertEquals(triangleColor(), "yellow", "simulation");
            assertEquals(mark()[1], org.traincontrol.util.I18n.t("ui.main.tooltip.simulation"));

            Reflect.set(MarklinControlStation.class, model, "simulation", false);
            disconnect();
            assertEquals(words(), org.traincontrol.util.I18n.t("ui.main.notConnected"), "no station");
            assertEquals(iconKind(), "triangle", "no station: no triangle");
            assertEquals(triangleColor(), "red", "no station");
            assertEquals(mark()[1], org.traincontrol.util.I18n.t("ui.labelNotConnectedToCentralStation"));
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", false);
            notAnswering(false);
            disconnect();
        }
    }

    /**
     * The dot and figure keep one width whatever figure they show, wide enough for "10000 ms"; the tooltip names the
     * station, the protocol and the latency (FR-242, FR-267).
     *
     * MUTATION: size the mark to its text (drop `TrainControlUI.ConnectionMark.getPreferredSize`), and this fails.
     */
    @Test
    public void testTheDotKeepsItsWidthAndNamesTheStation() throws Exception
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");

        model.setNetworkCommState(true);

        try
        {
            java.util.Set<String> widths = new java.util.TreeSet<>();

            for (double ms : new double[] {12, 180, 420, 999, 1500, 4500, 10000, 12000})
            {
                widths.add(pill(ms)[2] + "/" + mark()[4]);
            }

            int text = Components.onTheEventThread(() -> mark.getFontMetrics(mark.getFont()).stringWidth("10000 ms"));

            assertEquals(widths.size(), 1, "the mark changed width: " + widths);
            assertTrue((Integer) pill(999)[2] > text, "the mark is narrower than 10000 ms: " + widths + ", text " + text);
            System.out.println("FR-267 mark width/preferred at this scale: " + widths + ", height " + mark.getHeight());

            assertEquals(pill(12)[1], org.traincontrol.util.I18n.f("ui.main.tooltip.connection", "2", "UDP", "12"));
            Reflect.set(MarklinControlStation.class, model, "isCS3", true);

            String tip = (String) pill(12)[1];

            assertEquals(tip, org.traincontrol.util.I18n.f("ui.main.tooltip.connection", "3", "UDP", "12"));
            assertTrue(tip.contains("3") && tip.contains("UDP") && tip.contains("12 ms"), "the tooltip: " + tip);
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "isCS3", false);
            disconnect();
        }
    }

    /**
     * At the main window's narrowest, with a locomotive's two function tabs, the widest figure and each triangle's words
     * fit right of the last tab and inside the panel, in every language (FR-242, FR-267).
     *
     * MUTATION: pad the mark by `UIScale.scale(200)` in `TrainControlUI.ConnectionMark.getPreferredSize`, or give
     * the words a bold font, and this fails.
     */
    @Test
    public void testTheMarkFitsBesideTheTabsAtTheNarrowestWindowInEveryLanguage() throws Exception
    {
        JLabel mark = MainWindow.part(ui, "connectionMark");
        javax.swing.JTabbedPane tabs = MainWindow.part(ui, "FunctionTabs");
        org.traincontrol.marklin.MarklinLocomotive two = model.newMFXLocomotive("PillTwo", 4003);
        Dimension was = Components.onTheEventThread(ui::getSize);

        model.setNetworkCommState(true);

        try
        {
            show(two);
            Components.onTheEventThread(() -> { ui.setSize(ui.getMinimumSize()); ui.validate(); return null; });
            assertEquals((int) Components.onTheEventThread(tabs::getTabCount), 2, "precondition: two tabs");

            java.util.Map<String, java.util.List<String>> misfits = support.LanguageFit.everyLanguage(language ->
            {
                java.util.List<String> out = new java.util.ArrayList<>();

                out.addAll(fits(language, mark, tabs, pill(10000)[0], "10000 ms"));
                notAnswering(true);
                out.addAll(fits(language, mark, tabs, words(), org.traincontrol.util.I18n.t("ui.main.reconnecting")));
                notAnswering(false);
                Reflect.set(MarklinControlStation.class, model, "simulation", true);
                answered();
                out.addAll(fits(language, mark, tabs, words(), org.traincontrol.util.I18n.t("ui.main.simulationMode")));
                Reflect.set(MarklinControlStation.class, model, "simulation", false);
                disconnect();
                out.addAll(fits(language, mark, tabs, words(), org.traincontrol.util.I18n.t("ui.main.notConnected")));
                model.setNetworkCommState(true);
                return out;
            });

            for (java.util.List<String> found : misfits.values()) assertTrue(found.isEmpty(), "misfits: " + misfits);
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", false);
            notAnswering(false);
            disconnect();
            Components.onTheEventThread(() -> { ui.setSize(was); ui.validate(); return null; });
            show(null);
            model.deleteLoc("PillTwo");
        }
    }

    /** What does not fit of the mark showing `shown` (it should show `expected`), right of the last tab and in the panel. */
    private static java.util.List<String> fits(String language, JLabel mark, javax.swing.JTabbedPane tabs, Object shown,
        String expected)
    {
        return Components.onTheEventThread(() ->
        {
            ui.validate();

            java.awt.Container panel = panel();
            java.awt.Rectangle at = SwingUtilities.convertRectangle(mark.getParent(), mark.getBounds(), panel);
            java.awt.Rectangle strip = SwingUtilities.convertRectangle(tabs, tabs.getBoundsAt(tabs.getTabCount() - 1), panel);
            java.util.List<String> out = new java.util.ArrayList<>();

            System.out.println("FR-267 " + language + " at the narrowest window: room "
                + (panel.getWidth() - strip.x - strip.width) + ", \"" + shown + "\" " + at.width + " wide");

            if (!expected.equals(shown)) out.add(language + ": shows " + shown + ", not " + expected);
            if (at.x < strip.x + strip.width) out.add(language + ": " + shown + " overlaps the last tab: " + at);
            if (!new java.awt.Rectangle(panel.getSize()).contains(at)) out.add(language + ": " + shown + " is outside: " + at);
            return out;
        });
    }

    /**
     * The keyboard tab's line names the station as "Central Station 3 v2.6.1 (TCP, 192.168.1.50)", with no serial
     * number (it goes to the log), leaving out a part not known with its space; v is the leading dotted number of what
     * a CS3 says; "not connected" with no station, and empty in a simulation (FR-242, FR-248, FR-267).
     *
     * MUTATION: put the serial number back into the line in `TrainControlUI.nameTheStation`, and this fails.
     */
    @Test
    public void testTheLineNamesTheStation() throws Exception
    {
        assertEquals(simulatedLine, "", "the line in a simulation");
        assertEquals(latency(), org.traincontrol.util.I18n.t("ui.labelNotConnectedToCentralStation"), "the line unconnected");

        model.setNetworkCommState(true);

        try
        {
            Object[][] cases = {{false, null, "99999", "Central Station 2 " + via("UDP")},
                {true, "2.6.1 (Build 3)", "1234", "Central Station 3 v2.6.1 " + via("UDP")},
                {true, "v2.6", null, "Central Station 3 v2.6 " + via("UDP")},
                {true, null, null, "Central Station 3 " + via("UDP")}};

            for (Object[] c : cases)
            {
                Reflect.set(MarklinControlStation.class, model, "isCS3", c[0]);
                Reflect.set(MarklinControlStation.class, model, "stationFirmware", c[1]);
                Reflect.set(MarklinControlStation.class, model, "stationSerial", c[2]);
                assertEquals(latency(), c[3], "the line for " + java.util.Arrays.toString(c));
            }
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "isCS3", false);
            Reflect.set(MarklinControlStation.class, model, "stationFirmware", null);
            Reflect.set(MarklinControlStation.class, model, "stationSerial", null);
            disconnect();
        }
    }

    /**
     * The line gives the station's address after the protocol, as the model knows it, and an address not known or empty
     * leaves the line without it (FR-292).
     *
     * MUTATION: drop the address from the protocol part in `TrainControlUI.nameTheStation`, or add it when empty, and
     * this fails.
     */
    @Test
    public void testTheLineShowsTheStationsAddress() throws Exception
    {
        Object real = Reflect.get(TrainControlUI.class, ui, "model");
        String[] address = {null};
        Object answers = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[] {org.traincontrol.model.ViewListener.class}, (p, method, args) ->
            "getIP".equals(method.getName()) ? address[0] : method.invoke(real, args));

        model.setNetworkCommState(true);

        try
        {
            assertFalse(model.getIP().isEmpty(), "precondition: the model knows the station's address");
            assertEquals(latency(), "Central Station 2 (UDP, " + model.getIP() + ")", "the line with the address");

            Reflect.set(TrainControlUI.class, ui, "model", answers);
            assertEquals(latency(), "Central Station 2 (UDP)", "the line with no address known");

            address[0] = "";
            assertEquals(latency(), "Central Station 2 (UDP)", "the line with an empty address");

            address[0] = "192.168.100.200";
            assertEquals(latency(), "Central Station 2 (UDP, 192.168.100.200)", "the line with another address");
        }
        finally
        {
            Reflect.set(TrainControlUI.class, ui, "model", real);
            disconnect();
        }
    }

    /** Three answers, a different log line after each, as the model drops a line repeating the one before it. */
    private static void answerThrice() throws Exception
    {
        for (int i = 0; i < 3; i++)
        {
            answered();
            model.log("after " + i);
        }
    }

    /**
     * The serial number is logged once a connection, not on every answer, and again after a reconnect (FR-248).
     *
     * The model drops a line repeating the one before it, so other lines stand between the answers.
     *
     * MUTATION: drop the `serialLogged` test in `TrainControlUI.nameTheStation` (log on every answer), or drop the
     * log call, and this fails.
     */
    @Test
    public void testTheSerialNumberIsLoggedOncePerConnection() throws Exception
    {
        java.util.List<String> log = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger(MarklinControlStation.class.getName());
        java.util.logging.Handler tap = support.LogTap.messagesInto(log);
        String line = org.traincontrol.util.I18n.f("log.stationSerial", "99999");

        logger.addHandler(tap);
        Reflect.set(MarklinControlStation.class, model, "stationSerial", "99999");

        try
        {
            model.setNetworkCommState(true);
            answerThrice();

            assertEquals(log.stream().filter(l -> l.contains("99999")).count(), 1L, "three answers, one connection: " + log);

            disconnect();
            model.setNetworkCommState(true);
            answerThrice();

            assertEquals(log.stream().filter(l -> l.contains("99999")).count(), 2L, "a reconnect logs it again: " + log);

            // A serial from the ping reply: every line that carries it, one
            Reflect.set(MarklinControlStation.class, model, "stationSerial", null);
            pingReply(0x43, 0x53, 0x38, 0x12);
            assertTrue(Components.waitFor(() -> uid() != 0, 10000), "precondition: the reply was recorded");
            answerThrice();

            assertEquals(log.stream().filter(l -> l.contains("777")).count(), 1L, "the ping reply's serial: " + log);
        }
        finally
        {
            logger.removeHandler(tap);
            Reflect.set(MarklinControlStation.class, model, "stationSerial", null);
            Reflect.set(MarklinControlStation.class, model, "UID", 0);
            Reflect.set(MarklinControlStation.class, model, "serialNumber", 0);
            disconnect();
        }
    }

    /**
     * With no serial number from a file, the one the station's ping reply gives (UID 0x43533812 from device type 0x0000
     * is 777) is the station's, and logged; a file's comes first; a type 0x0000 reply from a UID that is not a Central
     * Station's (a booster, or a CS3, whose track processor's UID starts 0x6373) gives none (FR-242, FR-248).
     *
     * MUTATION: drop `(this.UID >>> 16) == 0x4353` from `MarklinControlStation.getStationSerial`, and this fails.
     */
    @Test(timeOut = 60000)
    public void testThePingRepliesSerialNumberReachesTheLine() throws Exception
    {
        model.setNetworkCommState(true);

        try
        {
            Object[][] cases = {{new int[] {0x47, 0x42, 0x00, 0x2a}, false, null, null},
                {new int[] {0x63, 0x73, 0x04, 0xd2}, true, null, null},
                {new int[] {0x43, 0x53, 0x38, 0x12}, false, "999", "999"},
                {new int[] {0x43, 0x53, 0x38, 0x12}, false, null, "777"}};

            for (Object[] c : cases)
            {
                Reflect.set(MarklinControlStation.class, model, "UID", 0);
                Reflect.set(MarklinControlStation.class, model, "serialNumber", 0);
                Reflect.set(MarklinControlStation.class, model, "isCS3", c[1]);
                Reflect.set(MarklinControlStation.class, model, "stationSerial", c[2]);
                pingReply((int[]) c[0]);
                assertTrue(Components.waitFor(() -> uid() != 0, 10000), "precondition: the reply was recorded");
                assertEquals(model.getStationSerial(), c[3], "the serial after a ping reply from "
                    + java.util.Arrays.toString((int[]) c[0]) + ", file serial " + c[2]);
            }
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "isCS3", false);
            Reflect.set(MarklinControlStation.class, model, "UID", 0);
            Reflect.set(MarklinControlStation.class, model, "serialNumber", 0);
            Reflect.set(MarklinControlStation.class, model, "stationSerial", null);
            disconnect();
        }
    }

    /** A ping reply of device type 0x0000 from the UID of these four bytes, as the station sends it. */
    private static void pingReply(int... uid)
    {
        model.receiveMessage(new org.traincontrol.marklin.udp.CS2Message(org.traincontrol.marklin.udp.CS2Message.CAN_CMD_PING,
            0, true, new byte[] {(byte) uid[0], (byte) uid[1], (byte) uid[2], (byte) uid[3], 0x04, 0x02, 0x00, 0x00}));
    }

    private static int uid()
    {
        try
        {
            return (Integer) Reflect.get(MarklinControlStation.class, model, "UID");
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /** Whether the proxy has no TCP connection and is replacing none. */
    private static boolean tcpGivenUp()
    {
        try
        {
            return Reflect.get(NetworkProxy.class, proxy, "tcp") == null && !proxy.isReplacing();
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The warning triangle shows, with a tooltip saying why, while the connection is being replaced,
     * while a frame has gone unanswered over a second, and while the pings go unanswered; it is gone again once the
     * station answers, and the button has its text and size back.
     *
     * MUTATION: never show the triangle in `TrainControlUI.markTheConnection`, and this fails.
     */
    @Test
    public void testStopWearsTheTriangleWhileTheStationIsNotAnswering() throws Exception
    {
        JButton stop = MainWindow.part(ui, "PowerOff");
        String text = Components.onTheEventThread(stop::getText);
        Dimension size = Components.onTheEventThread(stop::getSize);

        model.setNetworkCommState(true);
        answered();
        assertNull(words(), "precondition: the triangle shows while the station answers");

        Reflect.set(NetworkProxy.class, proxy, "replacing", true);

        try
        {
            answered();
            assertNotNull(words(), "no triangle while the connection is replaced");
            assertEquals(mark()[1], notAnsweringTip(),
                "the triangle does not say why");
        }
        finally
        {
            Reflect.set(NetworkProxy.class, proxy, "replacing", false);
        }

        answered();
        assertNull(words(), "the triangle stayed once the connection was back and answering");

        // A frame written 2 s ago on a live connection, nothing heard since
        long now = System.nanoTime();
        Reflect.set(NetworkProxy.class, proxy, "tcp", new java.net.Socket());
        Reflect.set(NetworkProxy.class, proxy, "lastHeardAt", now - 3000000000L);
        Reflect.set(NetworkProxy.class, proxy, "firstUnansweredAt", now - 2000000000L);

        try
        {
            answered();
            assertNotNull(words(), "no triangle while a frame has gone unanswered over a second");
        }
        finally
        {
            Reflect.set(NetworkProxy.class, proxy, "tcp", null);
            Reflect.set(NetworkProxy.class, proxy, "firstUnansweredAt", 0L);
        }

        answered();
        assertNull(words(), "the triangle stayed once the frame was answered");

        // The pings unanswered for 10 s, as the 5 s watch finds them
        Reflect.set(MarklinControlStation.class, model, "pingOutstandingSince", System.nanoTime() - 10000000000L);

        try
        {
            Reflect.method(TrainControlUI.class, "watchTheConnection").invoke(ui);
            SwingUtilities.invokeAndWait(() -> { });
            assertNotNull(words(), "no triangle while the pings go unanswered");
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "pingOutstandingSince", 0L);
        }

        answered();
        assertNull(words(), "the triangle stayed once the pings were answered");
        disconnect();
        assertEquals(stop.getToolTipText(), "Escape", "Power OFF's tooltip changed");
        assertEquals(Components.onTheEventThread(stop::getText), text, "Power OFF's text changed");
        Components.onTheEventThread(() -> { ui.validate(); return null; });
        assertEquals(Components.onTheEventThread(stop::getSize), size, "Power OFF did not get its size back");
    }

    /**
     * The yellow triangle is drawn true at 1x: the mark is mirror-even about the triangle's middle, and a row of amber
     * parts its dot from the base.
     *
     * MUTATION: take the `VALUE_STROKE_PURE` hint out of `RowIcons.warning`, or put the dot back on the base, and this
     * fails.
     */
    @Test
    public void testTheTrianglesMarkIsCenteredAndSitsOnTheTextLine() throws Exception
    {
        JButton stop = MainWindow.part(ui, "PowerOff");
        JLabel shown = MainWindow.part(ui, "connectionMark");

        Reflect.set(MarklinControlStation.class, model, "simulation", true);
        notAnswering(false);

        try
        {
            Components.onTheEventThread(() ->
            {
                java.awt.Container row = ui.getContentPane();

                java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(row.getWidth(), row.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D g = drawn.createGraphics();

                // The words aside: where the label's painter measures them to the pixel is its own, and this is the icon
                String words = shown.getText();

                shown.setText(null);
                row.paint(g);
                g.dispose();

                java.awt.Rectangle icon = iconIn(shown, null);

                shown.setText(words);

                icon = SwingUtilities.convertRectangle(shown, icon, row);

                int back = drawn.getRGB(icon.x, icon.y);

                // The mark: near-black inside the triangle
                int[] mark = inkBox(drawn, icon, rgb -> ((rgb >> 16) & 255) < 100 && ((rgb >> 8) & 255) < 100);

                // The icon's middle: its outline's antialiasing need not fall evenly on the two sides at 1x
                double middle = icon.x + (icon.width - 1) / 2.0;

                assertEquals((mark[0] + mark[2]) / 2.0, middle, 0.01, "the mark is not on the triangle's middle: mark"
                    + " columns " + mark[0] + ".." + mark[2] + ", icon " + icon.x + ".." + (icon.x + icon.width - 1));

                for (int y = icon.y; y < icon.y + icon.height; y++)
                {
                    for (int x = icon.x; x < icon.x + icon.width; x++)
                    {
                        int mirror = (int) Math.round(2 * middle - x);

                        assertEquals(dark(drawn.getRGB(x, y)), dark(drawn.getRGB(mirror, y)), "the mark is not mirror-even:"
                            + " row " + (y - icon.y) + ", columns " + (x - icon.x) + " and " + (mirror - icon.x));
                    }
                }

                // Below the dot, before the base's edge, a row of the triangle's amber
                int column = (int) Math.floor(middle);

                assertTrue(amber(drawn.getRGB(column, mark[3] + 1)), "the dot sits on the base, with no amber between");

                return null;
            });
        }
        finally
        {
            Reflect.set(MarklinControlStation.class, model, "simulation", false);
            notAnswering(false);
        }
    }

    /** The triangle shown or taken down, as a connection being replaced does, and the row laid out. */
    private static void notAnswering(boolean not) throws Exception
    {
        Reflect.set(NetworkProxy.class, proxy, "replacing", not);

        answered();

        Components.onTheEventThread(() -> { ui.validate(); return null; });
    }

    /** The window's locomotive panel, which holds Power OFF and the function tabs. */
    private static java.awt.Container panel()
    {
        return MainWindow.part(ui, "LocFunctionsPanel");
    }

    /** Where every part of the panel but the triangle is, as one text, in the panel's coordinates. */
    private static String others(boolean withTabs)
    {
        return Components.onTheEventThread(() ->
        {
            java.awt.Container panel = panel();
            StringBuilder out = new StringBuilder("panel " + panel.getSize());

            for (String name : new String[] {"PowerOff", "OnButton", "CurrentKeyLabel", "ActiveLocLabel", "Backward",
                "Forward", "SpeedSlider", "locIcon", "FunctionTabs"})
            {
                java.awt.Component c = MainWindow.part(ui, name);

                if (name.equals("FunctionTabs") && !withTabs) continue;

                out.append("\n  ").append(name).append(' ').append(SwingUtilities.convertRectangle(c.getParent(),
                    c.getBounds(), panel));
            }

            return out.toString();
        });
    }

    /** Where Power OFF, Power ON and the two labels above the locomotive's rows are, in the panel's coordinates. */
    private static String top()
    {
        StringBuilder out = new StringBuilder();

        for (String name : new String[] {"PowerOff", "OnButton", "CurrentKeyLabel", "ActiveLocLabel"})
        {
            java.awt.Component c = MainWindow.part(ui, name);

            out.append(name).append(' ').append(SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), panel()))
                .append(';');
        }

        return out.toString();
    }

    /** Makes `loc` (null for none) the active locomotive and lets the window draw it, then lays the window out. */
    private static void show(org.traincontrol.base.Locomotive loc) throws Exception
    {
        Reflect.set(TrainControlUI.class, ui, "activeLoc", loc);
        SwingUtilities.invokeAndWait(() -> ui.repaintLoc(true, null));
        Components.waitForTheLocRender(ui);
        Components.onTheEventThread(() -> { ui.validate(); return null; });
    }

    /**
     * The triangle stands in the lower right of the locomotive panel, in the empty end of the function tabs' strip
     * (Adam on MT-1073: "can it actually go in the lower-right of the app, where there is negative space from the
     * function tabbed pane?"): right of the last tab and inside the panel, centered on the strip within a pixel, shown
     * in a simulation with no locomotive too, where it stands exactly as with one. Nothing else moves with the triangle,
     * and with no locomotive Power OFF, Power ON and the two labels above the rows stand as with one. Versus dev only
     * the picture's empty label moves then (it holds no icon or text and draws nothing), since the rows hidden with
     * no locomotive keep their room.
     *
     * MUTATION: put the triangle in a panel with Power OFF again, leave it out
     * of the holder `installConnectionMark` puts around the function tabs, or drop its `setHonorsVisibility` calls, and
     * this fails.
     */
    @Test
    public void testTheTriangleStandsInTheLowerRightPastTheFunctionTabs() throws Exception
    {
        JLabel triangle = MainWindow.part(ui, "connectionMark");
        javax.swing.JTabbedPane tabs = MainWindow.part(ui, "FunctionTabs");
        org.traincontrol.marklin.MarklinLocomotive one = model.newMM2Locomotive("TriangleOne", 4001);
        org.traincontrol.marklin.MarklinLocomotive two = model.newMFXLocomotive("TriangleTwo", 4002);

        java.awt.Rectangle[] first = new java.awt.Rectangle[1];
        String[] firstTop = new String[1];

        model.setNetworkCommState(true);

        try
        {
            for (org.traincontrol.base.Locomotive loc : new org.traincontrol.base.Locomotive[] {one, null, two})
            {
                show(loc);

                String what = loc == null ? "no locomotive" : loc.getName();
                boolean tabsShown = Components.onTheEventThread(tabs::isVisible);

                assertEquals(tabsShown, loc != null, "precondition: tabs shown with " + what);

                // In a simulation the triangle shows with no help from the connection
                Reflect.set(MarklinControlStation.class, model, "simulation", true);
                notAnswering(false);
                assertNotNull(words(), what + ": no triangle in a simulation");

                String without = others(tabsShown);

                // And a station that is not answering shows it, too: nothing moves
                Reflect.set(MarklinControlStation.class, model, "simulation", false);

                try
                {
                    notAnswering(false);
                    assertNull(words(), what + ": triangle while answering");
                    assertEquals(others(tabsShown), without, what + ": a part moved when the triangle went");
                    notAnswering(true);
                    assertNotNull(words(), what + ": no triangle, not answering");
                    assertEquals(others(tabsShown), without, what + ": a part moved when the triangle came");
                }
                finally
                {
                    Reflect.set(MarklinControlStation.class, model, "simulation", false);
                    notAnswering(false);
                }

                Components.onTheEventThread(() ->
                {
                    java.awt.Container panel = panel();
                    java.awt.Rectangle at = SwingUtilities.convertRectangle(triangle.getParent(), triangle.getBounds(), panel);
                    java.awt.Rectangle strip = SwingUtilities.convertRectangle(tabs, tabs.getBoundsAt(tabs.getTabCount() - 1),
                        panel);

                    assertTrue(loc == null || tabs.getTabCount() == (loc == two ? 2 : 1), what + ": tabs: " + tabs.getTabCount());
                    assertTrue(at.width > 0 && at.height > 0, what + ": the triangle has no size");
                    assertTrue(new java.awt.Rectangle(panel.getSize()).contains(at), what + ": the triangle is outside the panel");
                    assertTrue(at.x >= strip.x + strip.width, what + ": the triangle is not right of the last tab: " + at
                        + " tab " + strip);
                    assertTrue(at.x > panel.getWidth() / 2, what + ": the triangle is not on the right: " + at);
                    if (first[0] == null) first[0] = at;

                    JLabel icon = MainWindow.part(ui, "locIcon");

                    // The picture's label is empty with no locomotive: it draws nothing, and its tools need a locomotive
                    assertTrue(loc != null || (icon.getIcon() == null && icon.getText().isEmpty() && !icon.isOpaque()),
                        what + ": the picture's label draws something");
                    assertEquals(top(), loc == null ? firstTop[0] : (firstTop[0] = top()), what + ": a part above moved");
                    assertEquals(at, first[0], what + ": the triangle is not where it is with a locomotive");
                    assertEquals(at.y + at.height / 2.0, strip.y + strip.height / 2.0, 1.0, what + ": not centered on the strip");
                    return null;
                });
            }
        }
        finally
        {
            disconnect();
            show(null);
            model.deleteLoc("TriangleOne");
            model.deleteLoc("TriangleTwo");
        }
    }

    /** {left, top, right, bottom} of the pixels in `in` that pass; fails where none do. */
    private static int[] inkBox(java.awt.image.BufferedImage drawn, java.awt.Rectangle in,
        java.util.function.IntPredicate ink)
    {
        int[] out = {Integer.MAX_VALUE, Integer.MAX_VALUE, -1, -1};

        for (int y = in.y; y < in.y + in.height; y++)
        {
            for (int x = in.x; x < in.x + in.width; x++)
            {
                if (!ink.test(drawn.getRGB(x, y))) continue;

                out[0] = Math.min(out[0], x);
                out[1] = Math.min(out[1], y);
                out[2] = Math.max(out[2], x);
                out[3] = Math.max(out[3], y);
            }
        }

        assertTrue(out[2] >= 0, "nothing drawn in " + in);

        return out;
    }

    private static int distance(int one, int other)
    {
        int out = 0;

        for (int shift = 0; shift <= 16; shift += 8) out = Math.max(out, Math.abs(((one >> shift) & 255) - ((other >> shift) & 255)));

        return out;
    }

    private static boolean dark(int rgb)
    {
        return ((rgb >> 16) & 255) < 100 && ((rgb >> 8) & 255) < 100;
    }

    private static boolean amber(int rgb)
    {
        return ((rgb >> 16) & 255) > 220 && ((rgb >> 8) & 255) > 150 && (rgb & 255) < 120;
    }
}
