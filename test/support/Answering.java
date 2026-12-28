package support;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import static org.testng.Assert.assertTrue;
import org.traincontrol.gui.TrainControlUI;

/**
 * Answers the program's real dialogs as the user would: it presses their buttons, types into their fields and picks a
 * file in their file choosers.  It also keeps what each question said.
 *
 * A thread watches the screen while it is open.  Every new `JOptionPane` gets the {@link Answer} the rule gives for its
 * message, and every new `JFileChooser` gets the file given to {@link #choosing(File)}, or Cancel.  Answers are
 * posted to the event thread, so a dialog shown inside a click's own handler is answered too.  Close it in a finally,
 * or with try-with-resources:
 *
 *     try (Answering answering = Answering.start(message -> Answering.press(I18n.t("ui.yes"))))
 *     {
 *         SwingUtilities.invokeLater(item::doClick);
 *         assertTrue(answering.awaitAsked(1, 10000));
 *     }
 */
public final class Answering implements AutoCloseable
{
    /** How often the screen is looked at, in milliseconds. */
    private static final long LOOK_EVERY_MS = 50;

    /**
     * One answer to one question: the button to press and, for a question that asks for text, what to type first.
     */
    public static final class Answer
    {
        final String button;
        final int index;
        final String typed;

        private Answer(String button, int index, String typed)
        {
            this.button = button;
            this.index = index;
            this.typed = typed;
        }
    }

    /**
     * @param buttonText the button's text, as the program wrote it (through I18n)
     * @return an answer that presses that button
     */
    public static Answer press(String buttonText)
    {
        return new Answer(buttonText, -1, null);
    }

    /**
     * @param index the button's place, counting from 0 in the order the dialog shows them
     * @return an answer that presses that button
     */
    public static Answer pressAt(int index)
    {
        return new Answer(null, index, null);
    }

    /**
     * Types into the question's text field, or picks the item that reads so in its list, then presses its first button
     * (OK).
     *
     * @param text what to type or pick
     * @return the answer
     */
    public static Answer type(String text)
    {
        return new Answer(null, 0, text);
    }

    /** One question as it stood on screen, read before it was answered. */
    public static final class Question
    {
        /** The window that owns the question's dialog, or null. */
        public final Window owner;

        /** What `FaultWatch.faultOf` found wrong with where the dialog stood, or null. */
        public final String fault;

        /** Whether the dialog stood above other programs. */
        public final boolean alwaysOnTop;

        /** Which windows the dialog blocked. */
        public final java.awt.Dialog.ModalityType modality;

        /** Whether its owner was minimized while it asked. */
        public final boolean ownerMinimized;

        /** The dialog's title. */
        public final String title;

        /** What it says, as `asked` keeps it. */
        public final String message;

        /** Its `JOptionPane` message type. */
        public final int type;

        /** Its buttons' text, in order. */
        public final List<String> buttons;

        /** The text of the button it starts on, or null for a question whose buttons are the look-and-feel's. */
        public final String startsOn;

        private Question(JDialog dialog, JOptionPane pane, String message)
        {
            this(dialog, message, pane == null ? -1 : pane.getMessageType(),
                pane == null ? Collections.<JButton>emptyList() : buttonsOf(pane),
                pane == null || pane.getInitialValue() == null ? null : String.valueOf(pane.getInitialValue()));
        }

        private Question(JDialog dialog, String message, int type, List<JButton> buttons, String startsOn)
        {
            this.owner = dialog.getOwner();
            this.fault = FaultWatch.faultOf(dialog);
            this.alwaysOnTop = dialog.isAlwaysOnTop();
            this.modality = dialog.getModalityType();
            this.ownerMinimized = this.owner instanceof java.awt.Frame
                && (((java.awt.Frame) this.owner).getExtendedState() & java.awt.Frame.ICONIFIED) != 0;
            this.title = dialog.getTitle();
            this.message = message;
            this.type = type;
            this.buttons = new ArrayList<>();

            for (JButton button : buttons) this.buttons.add(button.getText());

            this.startsOn = startsOn;
        }
    }

    private final List<Question> questions = Collections.synchronizedList(new ArrayList<>());
    private final List<Question> choosers = Collections.synchronizedList(new ArrayList<>());
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final List<PopupShape> shapes = Collections.synchronizedList(new ArrayList<>());
    private final AtomicBoolean going = new AtomicBoolean(true);
    private volatile Thread watching;
    private volatile File toChoose;
    private volatile java.util.function.Consumer<JDialog> look;

    private Answering()
    {
    }

    /**
     * Starts answering; `rule` is given each question's message and returns the answer to give (null presses the first
     * button).
     */
    public static Answering start(final Function<String, Answer> rule)
    {
        final Answering answering = new Answering();

        final Set<Object> handled = Collections.newSetFromMap(new IdentityHashMap<>());

        answering.watching = new Thread(() ->
        {
            while (answering.going.get())
            {
                for (Window window : Window.getWindows())
                {
                    if (!(window instanceof JDialog) || !window.isShowing()) continue;

                    Container content = ((JDialog) window).getContentPane();

                    JOptionPane pane = first(content, JOptionPane.class);

                    if (pane != null && handled.add(pane))
                    {
                        String message = textOf(pane.getMessage());

                        answering.questions.add(new Question((JDialog) window, pane, message));
                        answering.shapes.add(PopupShape.of(pane));
                        answering.asked.add(message);

                        if (answering.look != null) lookAt(answering.look, (JDialog) window);

                        answer(pane, rule.apply(message), answering.asked);
                    }

                    // The locomotive picker (OB-574) is a question too: its words, OK and Cancel
                    Component picker = null;

                    for (Component c : all(content)) if (StationDoors.PICKER.equals(c.getClass().getName())) picker = c;

                    if (picker != null && handled.add(picker))
                    {
                        List<JButton> buttons = pickerButtons(content);
                        String message = pickerSays(picker);

                        answering.questions.add(new Question((JDialog) window, message, JOptionPane.PLAIN_MESSAGE,
                            buttons, null));
                        answering.asked.add(message);

                        if (answering.look != null) lookAt(answering.look, (JDialog) window);

                        answer((JDialog) window, buttons, rule.apply(message), answering.asked);
                    }

                    JFileChooser chooser = first(content, JFileChooser.class);

                    if (chooser != null && handled.add(chooser))
                    {
                        answering.choosers.add(new Question((JDialog) window, null, ((JDialog) window).getTitle()));
                        choose(chooser, answering.toChoose);
                    }
                }

                try
                {
                    Thread.sleep(LOOK_EVERY_MS);
                }
                catch (InterruptedException stop)
                {
                    return;
                }
            }
        }, "answering");

        answering.watching.setDaemon(true);
        answering.watching.start();

        return answering;
    }

    /**
     * Picks this file in every file chooser from now on, and approves it; null cancels again. Without it, a chooser is
     * canceled.
     */
    public Answering choosing(File file)
    {
        this.toChoose = file;

        return this;
    }

    /**
     * Hands every question's dialog to `look` on the event thread, before it is answered; a look that throws is printed
     * and the question still answered, so the watcher never leaves a modal dialog standing.
     */
    public Answering looking(java.util.function.Consumer<JDialog> look)
    {
        this.look = look;

        return this;
    }

    private static void lookAt(java.util.function.Consumer<JDialog> look, JDialog dialog)
    {
        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> look.accept(dialog));
        }
        catch (Exception e)
        {
            e.printStackTrace();
        }
    }

    /**
     * @return every question's message so far, in the order asked
     */
    public List<String> asked()
    {
        synchronized (asked)
        {
            return new ArrayList<>(asked);
        }
    }

    /**
     * @return each question as it stood on screen, in the order asked
     */
    public List<Question> questions()
    {
        synchronized (questions)
        {
            return new ArrayList<>(questions);
        }
    }

    /** Each file chooser's dialog as it stood, read before it was answered: a {@link Question} with no buttons. */
    public List<Question> choosers()
    {
        synchronized (choosers)
        {
            return new ArrayList<>(choosers);
        }
    }

    /**
     * @return how each question looked on screen, in the order asked
     */
    public List<PopupShape> shapes()
    {
        synchronized (shapes)
        {
            return new ArrayList<>(shapes);
        }
    }

    /**
     * Waits until this many questions have been asked.
     *
     * @param count how many
     * @param millis how long to wait at most
     * @return whether that many were asked in time
     */
    public boolean awaitAsked(int count, long millis)
    {
        long until = System.currentTimeMillis() + millis;

        while (asked.size() < count && System.currentTimeMillis() < until)
        {
            try
            {
                Thread.sleep(LOOK_EVERY_MS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();

                return false;
            }
        }

        return asked.size() >= count;
    }

    /**
     * Stops answering, once the answers given have been taken: a question answered but still standing would be read as
     * the next `Answering`'s, and that one's own left without an answer.  A dialog still open afterwards stays open.
     */
    @Override
    public void close()
    {
        going.set(false);

        try
        {
            final boolean held = SwingUtilities.isEventDispatchThread();

            // A slow `looking` ends before its answer is posted; on the event thread the watcher may be waiting for us
            watching.join(held ? 1000 : 15000);

            if (held) return;

            // Behind every answer the watcher posted
            final CountDownLatch taken = new CountDownLatch(1);

            SwingUtilities.invokeLater(taken::countDown);
            taken.await(15, TimeUnit.SECONDS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** What a question says: its message, or the text of the parts, labels and fields it is built from. */
    private static String textOf(Object message)
    {
        if (message instanceof Object[])
        {
            return java.util.Arrays.stream((Object[]) message).map(Answering::textOf).filter(part -> !part.isEmpty())
                .collect(java.util.stream.Collectors.joining("\n"));
        }

        if (!(message instanceof Component)) return String.valueOf(message);

        StringBuilder said = new StringBuilder();

        for (Component c : all((Component) message))
        {
            String text = c instanceof javax.swing.JLabel ? ((javax.swing.JLabel) c).getText()
                : c instanceof JTextComponent ? ((JTextComponent) c).getText() : null;

            if (text != null && !text.isEmpty()) said.append(said.length() == 0 ? "" : "\n").append(text);
        }

        return said.toString();
    }

    /**
     * Gives the answer on the event thread.  An answer the dialog cannot take (no such button, nowhere to type) is
     * recorded in what was asked, starting "UNANSWERED: ", and the dialog is closed as its close box would.
     */
    private static void answer(final JOptionPane pane, final Answer answer, final List<String> asked)
    {
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                if (answer != null && answer.typed != null) typeInto(pane, answer.typed);

                pressed(pane, answer).doClick();
            }
            catch (RuntimeException cannot)
            {
                asked.add("UNANSWERED: " + cannot.getMessage());

                pane.setValue(JOptionPane.CLOSED_OPTION);
            }
        });
    }

    /** A picker's answer: the row named as typed pressed, then the button. */
    private static void answer(final JDialog dialog, final List<JButton> buttons, final Answer answer,
        final List<String> asked)
    {
        SwingUtilities.invokeLater(() ->
        {
            try
            {
                if (answer != null && answer.typed != null)
                {
                    AbstractButton row = null;
                    for (Component c : all(dialog.getContentPane()))
                    {
                        if (c instanceof AbstractButton && String.valueOf(c.getName()).endsWith(".train." + answer.typed))
                        {
                            row = (AbstractButton) c;
                        }
                    }
                    if (row == null) throw new IllegalStateException("the picker offers no \"" + answer.typed + "\"");
                    row.doClick();
                }
                pressed(buttons, answer, pickerSays(dialog.getContentPane())).doClick();
            }
            catch (RuntimeException cannot)
            {
                asked.add("UNANSWERED: " + cannot.getMessage());

                dialog.dispose();
            }
        });
    }

    /** The picker's words (its `.prompt` label), or none. */
    private static String pickerSays(Component picker)
    {
        for (Component c : all(picker))
        {
            if (c instanceof javax.swing.JLabel && String.valueOf(c.getName()).endsWith(".prompt"))
            {
                return ((javax.swing.JLabel) c).getText();
            }
        }
        return "";
    }

    /** The picker window's OK and Cancel, in that order. */
    private static List<JButton> pickerButtons(Component content)
    {
        List<JButton> out = new ArrayList<>();
        for (String end : new String[] {".ok", ".cancel"})
        {
            for (Component c : all(content))
            {
                if (c instanceof JButton && String.valueOf(c.getName()).endsWith(end)) out.add((JButton) c);
            }
        }
        return out;
    }

    /** The button an answer presses; one in the message, such as a link, only by its text. */
    private static AbstractButton pressed(JOptionPane pane, Answer answer)
    {
        List<JButton> buttons = buttonsOf(pane);

        if (answer != null && answer.button != null && buttons.stream().noneMatch(b -> answer.button.equals(b.getText())))
        {
            AbstractButton inTheMessage = Components.withText(pane, answer.button);

            if (inTheMessage != null) return inTheMessage;
        }

        return pressed(buttons, answer, textOf(pane.getMessage()));
    }

    private static AbstractButton pressed(List<JButton> buttons, Answer answer, String question)
    {

        if (answer != null && answer.button != null)
        {
            for (JButton b : buttons)
            {
                if (answer.button.equals(b.getText())) return b;
            }

            throw new IllegalStateException("no button says \"" + answer.button + "\" on the question \""
                + question + "\"");
        }

        int at = answer == null ? 0 : answer.index;

        if (at >= buttons.size())
        {
            throw new IllegalStateException("the question \"" + question + "\" has " + buttons.size()
                + " buttons, not " + (at + 1));
        }

        return buttons.get(at);
    }

    /** The question's input, or the first text field in its message, given the text. */
    private static void typeInto(JOptionPane pane, String text)
    {
        JComboBox<?> box = first(pane, JComboBox.class);
        JList<?> list = first(pane, JList.class);

        if (pane.getWantsInput() && pane.getSelectionValues() != null && (box != null || list != null))
        {
            for (Object value : pane.getSelectionValues())
            {
                if (!text.equals(String.valueOf(value))) continue;

                if (box != null) box.setSelectedItem(value);
                else list.setSelectedValue(value, true);

                return;
            }

            throw new IllegalStateException("the question offers no \"" + text + "\"");
        }

        JTextComponent field = first(pane, JTextComponent.class);

        if (field == null) throw new IllegalStateException("the question has nowhere to type");

        field.setText(text);
    }

    /** The dialog's own buttons, in order: not those in its message, nor a list's or a combo box's arrows. */
    private static List<JButton> buttonsOf(JOptionPane pane)
    {
        Object[] message = pane.getMessage() instanceof Object[] ? (Object[]) pane.getMessage()
            : new Object[] {pane.getMessage()};

        List<JButton> buttons = new ArrayList<>();

        for (Component c : all(pane))
        {
            if (!(c instanceof JButton)) continue;

            if (java.util.Arrays.stream(message).anyMatch(part -> part instanceof Component
                && SwingUtilities.isDescendingFrom(c, (Component) part))) continue;

            if (SwingUtilities.getAncestorOfClass(JComboBox.class, c) != null
                || SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, c) != null) continue;

            buttons.add((JButton) c);
        }

        return buttons;
    }

    private static void choose(final JFileChooser chooser, final File file)
    {
        SwingUtilities.invokeLater(() ->
        {
            if (file == null)
            {
                chooser.cancelSelection();

                return;
            }

            chooser.setSelectedFile(file);
            chooser.approveSelection();
        });
    }

    private static <T> T first(Component root, Class<T> type)
    {
        for (Component c : all(root))
        {
            if (type.isInstance(c)) return type.cast(c);
        }

        return null;
    }

    /** The component and everything inside it, depth first. */
    private static List<Component> all(Component root)
    {
        List<Component> found = new ArrayList<>();

        found.add(root);

        if (root instanceof Container)
        {
            for (Component child : ((Container) root).getComponents()) found.addAll(all(child));
        }

        return found;
    }

    public static List<String> answeringYes(Runnable onTheEventThread) throws Exception
    {
        final List<String> asked = Collections.synchronizedList(new ArrayList<>());
        final java.util.concurrent.atomic.AtomicBoolean going = new java.util.concurrent.atomic.AtomicBoolean(true);

        Thread answering = startAnsweringYes(asked, going);

        final CountDownLatch done = new CountDownLatch(1);

        try
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    onTheEventThread.run();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(180, TimeUnit.SECONDS), "the load did not finish; asked: " + asked);

            for (int turn = 0; turn < 6; turn++) SwingUtilities.invokeAndWait(() -> { });

            return new ArrayList<>(asked);
        }
        finally
        {
            going.set(false);

            answering.join(1000);
        }
    }

    public static Thread startAnsweringYes(final List<String> asked, final java.util.concurrent.atomic.AtomicBoolean going)
    {
        Thread answering = new Thread(() ->
        {
            Set<Object> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

            // Told to stop during the sleep, one more scan would answer the next door's dialog.
            DialogWatch.untilStillGoing(going::get, 150, dialog ->
            {
                final JOptionPane pane = Questions.pane(dialog);

                if (pane == null || !handled.add(pane)) return;

                asked.add(String.valueOf(pane.getMessage()));

                final Object[] options = pane.getOptions();

                SwingUtilities.invokeLater(() -> pane.setValue(options != null && options.length > 0
                    ? options[0] : Integer.valueOf(JOptionPane.OK_OPTION)));
            });
        }, "answering yes");

        answering.setDaemon(true);
        answering.start();

        return answering;
    }

    /** Answers yes to every dialog until `going` is lowered, the conditional routes' warning counted as shown. */
    public static List<String> answeringAll(TrainControlUI ui, java.util.concurrent.atomic.AtomicBoolean going)
    {
        final List<String> asked = Collections.synchronizedList(new ArrayList<>());

        MainWindow.set(ui, "conditionalRouteWarningShown", true);
        startAnsweringYes(asked, going);
        return asked;
    }

    /**
     * Closes every question and every file chooser until `going` is lowered: a question's words into `asked`, a
     * chooser canceled and its title into `choosers`.
     */
    public static void closingEveryQuestion(final List<String> asked, final List<String> choosers,
        final java.util.concurrent.atomic.AtomicBoolean going)
    {
        Thread answering = new Thread(() ->
        {
            java.util.Set<Object> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<>());

            DialogWatch.until(going::get, 150, dialog ->
            {
                for (Component c : dialog.getContentPane().getComponents())
                {
                    if (c instanceof javax.swing.JOptionPane && handled.add(c))
                    {
                        final javax.swing.JOptionPane pane = (javax.swing.JOptionPane) c;

                        asked.add(String.valueOf(pane.getMessage()));

                        SwingUtilities.invokeLater(() -> pane.setValue(Integer.valueOf(javax.swing.JOptionPane.NO_OPTION)));
                    }
                    else if (c instanceof javax.swing.JFileChooser && handled.add(c))
                    {
                        final javax.swing.JFileChooser chooser = (javax.swing.JFileChooser) c;

                        choosers.add(String.valueOf(dialog.getTitle()));

                        SwingUtilities.invokeLater(chooser::cancelSelection);
                    }
                }
            });
        }, "closing every question");

        answering.setDaemon(true);
        answering.start();
    }
}
