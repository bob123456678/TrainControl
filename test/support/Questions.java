package support;

import java.awt.Component;
import java.awt.Window;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.testng.Assert;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;

/**
 * The dialogs on screen, found, waited for and read against what they should say (OB-324: a question hangs off the window
 * that asked it).  `Answering` answers them.
 */
public final class Questions
{
    private static final long PATIENCE_MS = 20000;

    /** For {@link #assertAsked}: a question whose message is no text to read, an array of parts. */
    public static final String ANY_MESSAGE = "(any)";

    /** The Yes and No of the program's own questions. */
    public static final String YES = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[0]);
    public static final String NO = String.valueOf(WrappingOptionPaneUI.YES_NO_OPTS[1]);

    private Questions()
    {
    }

    /** The dialog with this title showing now, or null. */
    public static JDialog titled(String title)
    {
        return first(dialog -> title.equals(dialog.getTitle()));
    }

    /** The dialog with this title, not `notThisOne`, once it shows; fails with `failure` after ten seconds. */
    public static JDialog awaitTitled(String title, JDialog notThisOne, String failure)
    {
        final JDialog[] found = new JDialog[1];

        Assert.assertTrue(Components.waitFor(() -> (found[0] = first(dialog -> dialog != notThisOne
            && title.equals(dialog.getTitle()))) != null, 10000), failure);

        return found[0];
    }

    /** Waits ten seconds until no dialog with this title shows; fails with `failure` when one stays. */
    public static void awaitGone(String title, String failure)
    {
        Assert.assertTrue(Components.waitFor(() -> titled(title) == null, 10000), failure);
    }

    /** The question in this dialog, or null when it holds none. */
    public static JOptionPane pane(JDialog dialog)
    {
        return Components.inside(dialog.getContentPane(), JOptionPane.class);
    }

    /** The question on screen, once there is one other than `notThisOne` (null: any); null when none comes in time. */
    public static JOptionPane awaitPane(JOptionPane notThisOne, long millis)
    {
        final JOptionPane[] found = new JOptionPane[1];

        Components.waitFor(() ->
        {
            JDialog dialog = first(each -> pane(each) != null && pane(each) != notThisOne);

            if (dialog != null) found[0] = pane(dialog);

            return found[0] != null;
        }, millis);

        return found[0];
    }

    // On the calling thread: a dialog a test waits for may hold the event thread
    private static JDialog first(Predicate<JDialog> which)
    {
        for (Window window : Window.getWindows())
        {
            if (window instanceof JDialog && window.isShowing() && which.test((JDialog) window)) return (JDialog) window;
        }

        return null;
    }

    /** The dialog on the screen, once there is one. */
    public static JDialog awaitADialog()
    {
        final JDialog[] question = new JDialog[1];

        Assert.assertTrue(Components.waitFor(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing()) question[0] = (JDialog) window;
            }

            return question[0] != null;
        }, PATIENCE_MS), "nothing was asked");

        return question[0];
    }

    /** Closes the window under the question it owns, as its close box does, and sees the question go with it. */
    public static void assertClosingTakesTheQuestion(final Window window)
    {
        final JDialog question = awaitADialog();

        Assert.assertSame(question.getOwner(), window, "the question is not that window's");

        SwingUtilities.invokeLater(() -> window.setVisible(false));

        Assert.assertTrue(Components.waitFor(() -> !question.isShowing(), PATIENCE_MS),
            "the question was left standing after its window closed");

        Components.settle();
    }

    /** Does this to each component of this kind in a dialog on the screen, as a person fills a form in. */
    public static <T extends Component> void inTheQuestion(Class<T> kind, Predicate<? super T> which,
        java.util.function.Consumer<T> what)
    {
        Components.run(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (!(window instanceof JDialog) || !window.isShowing()) continue;

                T found = Components.find(window, kind, which);

                if (found != null) what.accept(found);
            }
        });
    }

    /**
     * Reads a question against what it must be: over this window, which is on screen, saying and offering what it always
     * has.
     *
     * @param question as it stood
     * @param over the window that asked
     * @param title its title
     * @param message what it says
     * @param type its `JOptionPane` message type
     * @param startsOn the button it starts on, or null for a plain message
     * @param buttons its buttons
     */
    public static void assertAsked(Answering.Question question, Window over, String title, String message, int type,
        String startsOn, String... buttons)
    {
        Assert.assertSame(question.owner, over, "\"" + message + "\" hangs off "
            + (question.owner == null ? "nothing" : question.owner.getClass().getSimpleName()) + ", not the window that"
            + " asked, " + over.getClass().getSimpleName());

        Assert.assertNull(question.fault, "\"" + message + "\" stood where it cannot be answered");

        if (message != ANY_MESSAGE) Assert.assertEquals(question.message, message, "the question's words changed");
        Assert.assertEquals(question.title, title, "the title of \"" + message + "\" changed");
        Assert.assertEquals(question.type, type, "the message type of \"" + message + "\" changed");
        Assert.assertEquals(question.buttons, Arrays.asList(buttons), "the buttons of \"" + message + "\" changed");
        Assert.assertEquals(question.startsOn, startsOn, "\"" + message + "\" starts on another button");
    }

    /** A plain message, as `showMessageDialog` makes it, over this window. */
    public static void assertSaid(Answering.Question question, Window over, String message)
    {
        assertAsked(question, over, UIManager.getString("OptionPane.messageDialogTitle"), message,
            JOptionPane.INFORMATION_MESSAGE, null, UIManager.getString("OptionPane.okButtonText"));
    }

    /** The only question asked so far, once it has been. */
    public static Answering.Question onlyQuestion(Answering answering, String notAsked)
    {
        Assert.assertTrue(answering.awaitAsked(1, PATIENCE_MS), notAsked);

        final List<Answering.Question> questions = answering.questions();

        Assert.assertEquals(questions.size(), 1, "more than one question: " + answering.asked());

        return questions.get(0);
    }

    /**
     * Waits until the question answered has gone: the answer is posted, and a question still up when the next claim starts
     * answering would be taken for that claim's.
     */
    public static void awaitAnswered()
    {
        Assert.assertTrue(Components.waitFor(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing()
                    && Components.find(window, JOptionPane.class, each -> true) != null) return false;
            }

            return true;
        }, PATIENCE_MS), "a question was left standing");
    }

    /** Nothing left open for the next claim: a claim that fails with a question up leaves it modal on the screen. */
    public static void closeAll() throws Exception
    {
        Mouse.closeMenus();

        Components.run(() ->
        {
            for (Window window : Window.getWindows())
            {
                if (window instanceof JDialog && window.isShowing()) window.dispose();
            }
        });

        Components.settle();
    }

    /** The text of a sentence before a placeholder. */
    public static String before(String sentence, String placeholder)
    {
        return sentence.substring(0, sentence.indexOf(placeholder)).trim();
    }

    /** Presses this button of a question on the screen, which is gone when this returns. */
    public static void answer(JDialog question, String button)
    {
        Components.run(() ->
        {
            JOptionPane pane = pane(question);

            Assert.assertTrue(pane != null && Arrays.asList(pane.getOptions()).contains(button),
                "precondition: the question \"" + question.getTitle() + "\" has no button " + button);

            pane.setValue(button);
        });
    }

    /** The box a question on the screen has for a number or a name. */
    public static JTextField field(JDialog question)
    {
        JTextField field = Components.inside(question.getContentPane(), JTextField.class);

        Assert.assertNotNull(field, "precondition: the question \"" + question.getTitle() + "\" has no box to type in");

        return field;
    }

    /** What the labels of a question on the screen say, one after the other, without mark-up. */
    public static String words(JDialog question)
    {
        return Components.onTheEventThread(() -> Components.all(question.getContentPane(), JLabel.class, null).stream()
            .map(JLabel::getText).collect(Collectors.joining(" "))).replaceAll("<[^>]*>", "");
    }

    /** Every window on the screen by kind and title, for a failure to say what showed instead. */
    public static String onScreen()
    {
        return Arrays.stream(Window.getWindows()).filter(Window::isShowing).map(window -> window.getClass().getSimpleName()
            + (window instanceof JDialog ? " \"" + ((JDialog) window).getTitle() + "\"" : "")
            + (window instanceof JFrame ? " \"" + ((JFrame) window).getTitle() + "\"" : ""))
            .collect(Collectors.joining(", ", "[", "]"));
    }
}
