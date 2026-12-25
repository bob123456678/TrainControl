package support;

import java.awt.Component;
import java.awt.Container;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.assertTrue;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.util.I18n;

/** The Autonomy menu's Import, pressed and answered as the operator answers it, and what it said. */
public final class SetupImport
{
    private SetupImport()
    {
    }

    /**
     * Presses Import on the Autonomy menu's panel and answers everything it asks: the file, the name, Yes to the
     * question about a configuration of that name, and OK to every message.  Returns the message texts, in order.
     */
    public static List<String> importFromTheMenu(TrainControlUI ui, File file, String name) throws Exception
    {
        return importFromTheMenu(ui, file, name, Collections.<String>emptySet());
    }

    /** The same, answering No where the question is one of these. */
    public static List<String> importFromTheMenu(TrainControlUI ui, File file, String name, Set<String> no)
        throws Exception
    {
        return importFromTheMenu(ui, file, name, no, null);
    }

    /** The same, with the height of each message's window put in `heights`, in the order of what it said (OB-349). */
    public static List<String> importFromTheMenu(TrainControlUI ui, File file, String name, List<Integer> heights)
        throws Exception
    {
        return importFromTheMenu(ui, file, name, Collections.<String>emptySet(), heights);
    }

    private static List<String> importFromTheMenu(TrainControlUI ui, File file, String name, Set<String> no,
        List<Integer> heights) throws Exception
    {
        Answerer answerer = pressImport(ui, file, name, no);

        if (heights != null) heights.addAll(answerer.heights);

        assertTrue(answerer.chose, "precondition: the import never showed the file chooser");
        assertTrue(answerer.named, "precondition: the import never asked for the configuration's name");

        return new ArrayList<>(answerer.said);
    }

    /** Presses Import and answers whatever it asks, as above, where it may refuse before it asks anything. */
    public static Answerer pressImport(TrainControlUI ui, File file, String name, Set<String> no) throws Exception
    {
        Answerer answerer = new Answerer(file.getAbsoluteFile(), name, no);

        Thread answering = new Thread(answerer, "import door answerer");

        answering.setDaemon(true);
        answering.start();

        final CountDownLatch done = new CountDownLatch(1);

        try
        {
            SwingUtilities.invokeLater(() ->
            {
                try
                {
                    ui.getAutonomyViewerPanel().importConfiguration();
                }
                finally
                {
                    done.countDown();
                }
            });

            assertTrue(done.await(180, TimeUnit.SECONDS), "the import did not finish; showing: " + answerer.said);

            for (int turn = 0; turn < 6; turn++) SwingUtilities.invokeAndWait(() -> { });

            return answerer;
        }
        finally
        {
            answerer.running = false;

            answering.join(5000);
        }
    }

    /** Answers the import's dialogs as they appear. */
    public static final class Answerer implements Runnable
    {
        private final File file;
        private final String name;
        private final Set<String> no;
        public final List<String> said = Collections.synchronizedList(new ArrayList<>());
        public final List<Integer> heights = Collections.synchronizedList(new ArrayList<>());
        public final List<PopupShape> shapes = Collections.synchronizedList(new ArrayList<>());
        private final Set<Object> handled = Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        private volatile boolean running = true;
        public volatile boolean chose = false;
        private volatile boolean named = false;

        Answerer(File file, String name, Set<String> no)
        {
            this.file = file;
            this.name = name;
            this.no = no;
        }

        @Override
        public void run()
        {
            // Told to stop while asleep: the next import's dialogs are not this one's to answer (OB-323).
            DialogWatch.untilStillGoing(() -> running, 150, dialog ->
            {
                Container content = dialog.getContentPane();

                final JFileChooser chooser = Components.inside(content, JFileChooser.class);

                if (chooser != null)
                {
                    if (!handled.add(chooser)) return;

                    chose = true;

                    SwingUtilities.invokeLater(() ->
                    {
                        chooser.setSelectedFile(file);
                        chooser.approveSelection();
                    });

                    return;
                }

                final JOptionPane pane = Components.inside(content, JOptionPane.class);

                if (pane == null || !handled.add(pane)) return;

                final String text = textOf(pane.getMessage());

                if (I18n.t("autosetup.ui.promptImportName").equals(text))
                {
                    named = true;

                    SwingUtilities.invokeLater(() ->
                    {
                        pane.setInputValue(name);
                        pane.setValue(Integer.valueOf(JOptionPane.OK_OPTION));
                    });

                    return;
                }

                said.add(text);
                heights.add(dialog.getHeight());
                shapes.add(PopupShape.of(pane));

                final Object[] options = pane.getOptions();

                final int answer = no.contains(text) ? 1 : 0;

                SwingUtilities.invokeLater(() -> pane.setValue(options != null && options.length > answer
                    ? options[answer] : Integer.valueOf(JOptionPane.OK_OPTION)));
            });
        }
    }

    /**
     * What a message says: its text or, for a panel message (OB-349), each label and list line in it, one to a line.
     */
    public static String textOf(Object message)
    {
        if (!(message instanceof Component)) return String.valueOf(message);

        StringBuilder text = new StringBuilder();

        textOf((Component) message, text);

        return text.toString();
    }

    private static void textOf(Component component, StringBuilder text)
    {
        if (component instanceof javax.swing.JLabel)
        {
            text.append(String.valueOf(((javax.swing.JLabel) component).getText()).replaceAll("<[^>]*>", "")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")).append('\n');
        }

        // A Details area (DetailsArea) and the sentence above it are text areas
        if (component instanceof javax.swing.text.JTextComponent)
        {
            text.append(((javax.swing.text.JTextComponent) component).getText()).append('\n');
        }

        if (component instanceof javax.swing.JList)
        {
            javax.swing.ListModel<?> lines = ((javax.swing.JList<?>) component).getModel();

            for (int at = 0; at < lines.getSize(); at++) text.append(lines.getElementAt(at)).append('\n');
        }

        if (component instanceof Container)
        {
            for (Component child : ((Container) component).getComponents()) textOf(child, text);
        }
    }
}
