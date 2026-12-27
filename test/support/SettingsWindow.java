package support;

import java.awt.Component;
import java.awt.Window;
import java.util.List;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPopupMenu;
import javax.swing.JTabbedPane;
import javax.swing.Timer;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveSelectorContextMenu;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.util.I18n;

/**
 * The Locomotive Settings window as a test finds it: the one on screen, its parts by name, and the doors that open it.
 * Not a test.
 */
public final class SettingsWindow
{
    private SettingsWindow()
    {
    }

    /** The Locomotive Settings window on screen, or null. */
    public static LocomotiveSettingsWindow showing()
    {
        return Components.onTheEventThread(() ->
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof LocomotiveSettingsWindow && w.isShowing()) return (LocomotiveSettingsWindow) w;
            }

            return null;
        });
    }

    /** Waits for the window to be on screen and finished loading its icons. */
    public static LocomotiveSettingsWindow awaited() throws Exception
    {
        LocomotiveSettingsWindow[] found = new LocomotiveSettingsWindow[1];

        if (!Components.waitFor(() -> (found[0] = showing()) != null, 8000)) return null;

        Components.settle();
        Components.settle();

        return found[0];
    }

    /** A part of the window by the name the program gave it. */
    public static <T extends Component> T part(String name, Class<T> type)
    {
        LocomotiveSettingsWindow w = showing();

        return w == null ? null : Components.named(w.getContentPane(), name, type);
    }

    /** The window's Save button. */
    public static JButton save()
    {
        return part("settings.save", JButton.class);
    }

    /** The window's Cancel button. */
    public static JButton cancel()
    {
        return part("settings.cancel", JButton.class);
    }

    /** Whether the window's Save can be pressed. */
    public static boolean saveIsLit()
    {
        return Components.onTheEventThread(save()::isEnabled);
    }

    /** Whether the strip that says why the window is locked is up. */
    public static boolean stripShows()
    {
        return Components.onTheEventThread(part("settings.strip", JLabel.class)::isVisible);
    }

    /** What that strip says. */
    public static String stripSays()
    {
        return Components.onTheEventThread(part("settings.strip", JLabel.class)::getText);
    }

    /** Whether the window has closed within `millis`. */
    public static boolean closes(long millis)
    {
        return Components.waitFor(() -> showing() == null, millis);
    }

    /** Has the window look at its locomotive and the railway now, as its once-a-second watch does. */
    public static void lookNow()
    {
        LocomotiveSettingsWindow window = showing();

        Components.run(window::refresh);
    }

    /** Stops that watch, so the window changes only as a claim has it told. */
    public static void stopTheWatch()
    {
        Timer watch = watch();

        Components.run(watch::stop);
    }

    /** One tick of that watch, stopped or not. */
    public static void tick()
    {
        Timer watch = watch();

        Components.run(() -> watch.getActionListeners()[0].actionPerformed(null));
    }

    private static Timer watch()
    {
        try
        {
            return (Timer) Reflect.get(LocomotiveSettingsWindow.class, showing(), "watch");
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError("the window's watch is not there: " + missing, missing);
        }
    }

    /** Presses Save; what it asked, each question answered with its first button. */
    public static List<String> askedAtSave()
    {
        return asked(() -> Components.press(save()));
    }

    /** Calls what the window's Save does, whatever its gray; what was said, answered with its first button. */
    public static List<String> saveThoughGray()
    {
        LocomotiveSettingsWindow window = showing();

        return asked(() -> Components.run(() -> Reflect.call(LocomotiveSettingsWindow.class, window, "save")));
    }

    /** The tab on show, by its place in the order Locomotive, Functions, Notes, Multi-Unit. */
    public static int tabShowing()
    {
        return Components.onTheEventThread(() -> showing().tabsForTest().getSelectedIndex());
    }

    /** Opens the window through the program's own door, as a menu item does. */
    public static boolean open(TrainControlUI ui, Locomotive loc, LocomotiveSettingsWindow.Tab tab, Integer function)
    {
        boolean opened = Components.onTheEventThread(() -> ui.openLocomotiveSettings(loc, tab, function));

        Components.settle();

        return opened;
    }

    /** Customizes a function, then resets every function through the window's Reset, answered Yes, and saves. */
    public static void resetTheFunctions(TrainControlUI ui, Locomotive loc) throws Exception
    {
        loc.setFunctionType(3, 9, Locomotive.FUNCTION_TOGGLE);

        if (!open(ui, loc, LocomotiveSettingsWindow.Tab.FUNCTIONS, null)) throw new AssertionError("Settings did not open");

        awaited();
        resetAll(I18n.t("ui.yes"));
        press(save());
    }

    /** Closes the window as Cancel does, if it is open. */
    public static void closeIfOpen()
    {
        Components.run(() ->
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof LocomotiveSettingsWindow) w.dispose();
            }
        });

        Components.settle();
    }

    /** Presses a button of the window and lets what it does finish. */
    public static void press(AbstractButton button)
    {
        Components.press(button);
        Components.settle();
    }

    /** Presses Cancel and answers Discard when it asks about typing not saved: Cancel that throws the typing away. */
    public static void cancelDiscarding()
    {
        LocomotiveSettingsWindow.unsavedAnswerForTest = 1;

        try
        {
            press(cancel());
        }
        finally
        {
            LocomotiveSettingsWindow.unsavedAnswerForTest = null;
        }
    }

    /** Selects a tab of the window, as a click on it does. */
    public static void selectTab(int index)
    {
        Components.run(() ->
        {
            JTabbedPane tabs = showing().tabsForTest();

            tabs.setSelectedIndex(index);
        });
    }

    /** Whether any window of this program is showing with this title. */
    public static boolean titled(String title)
    {
        return Components.onTheEventThread(() ->
        {
            for (Window w : Window.getWindows())
            {
                if (w instanceof JFrame && w.isShowing() && title.equals(((JFrame) w).getTitle())) return true;
            }

            return false;
        });
    }

    /** Types into a text field of the window. */
    public static void type(String name, String value)
    {
        Components.run(() ->
        {
            javax.swing.JComboBox<?> box = part(name, javax.swing.JComboBox.class);

            if (box != null) ((javax.swing.text.JTextComponent) box.getEditor().getEditorComponent()).setText(value);
            else part(name, javax.swing.JTextField.class).setText(value);
        });
    }

    /** What a text field of the window says. */
    public static String text(String name)
    {
        return Components.onTheEventThread(() -> part(name, javax.swing.JTextField.class).getText());
    }

    /** A right-click on a door of the active locomotive, then this item of the locomotive menu it opens (FR-281). */
    public static void fromTheLocomotiveMenu(Component door, String item)
    {
        Components.select(door);

        javax.swing.JPopupMenu menu = Mouse.rightClick(door, 8000);

        if (menu == null) throw new AssertionError("a right click on " + door.getClass().getSimpleName() + " opened no menu");

        AbstractButton found = Components.withText(menu, item);

        if (found == null) throw new AssertionError("the locomotive menu has no \"" + item + "\"");

        Mouse.choose((javax.swing.JMenuItem) found);
    }

    /** A right-click on a key's button, and the menu it opens. */
    public static javax.swing.JPopupMenu rightClickKey(javax.swing.JButton key)
    {
        Components.select(key);

        return Mouse.rightClick(key, 8000);
    }

    /** Does something that says one thing, answers it with the first button, and gives what was said. */
    public static java.util.List<String> asked(Runnable doThis)
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            doThis.run();

            if (!answering.awaitAsked(1, 8000)) throw new AssertionError("nothing was said");

            Components.settle();

            return answering.asked();
        }
    }

    /** A picture of one color in a folder. */
    public static java.io.File picture(java.io.File folder, String name, java.awt.Color color) throws Exception
    {
        java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(40, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB);

        java.awt.Graphics2D g = drawn.createGraphics();

        g.setColor(color);
        g.fillRect(0, 0, 40, 40);
        g.dispose();

        java.io.File file = new java.io.File(folder, name);

        if (!javax.imageio.ImageIO.write(drawn, "png", file)) throw new AssertionError("the picture was not written");

        return file;
    }

    /** Starts editing a cell of the Functions table and gives a part of its editor. */
    public static <T extends Component> T inEditor(int row, int column, String name, Class<T> type)
    {
        javax.swing.JTable table = part("functions.table", javax.swing.JTable.class);

        Components.run(() -> table.editCellAt(row, column));

        Component editor = Components.onTheEventThread(table::getEditorComponent);

        if (editor == null) throw new AssertionError("the cell did not start editing");

        return name == null ? type.cast(editor) : Components.named(editor, name, type);
    }

    /** Picks a standard icon in a row's dropdown. */
    public static void pickIcon(int row, int icon)
    {
        javax.swing.JComboBox<?> combo = inEditor(row, 1, "functions.iconCombo", javax.swing.JComboBox.class);

        Components.run(() -> combo.setSelectedIndex(icon));

        Components.settle();
    }

    /** Picks a behavior in a row's cell: the editor ends itself on the pick. */
    public static void pickBehavior(int row, int behavior)
    {
        javax.swing.JComboBox<?> combo = inEditor(row, 2, null, javax.swing.JComboBox.class);

        Components.run(() -> combo.setSelectedIndex(behavior));

        Components.settle();
    }

    /** Presses a row's wrench and picks this picture in the chooser it opens. */
    public static void pickAnImage(int row, java.io.File picture)
    {
        javax.swing.JButton wrench = inEditor(row, 1, "functions.wrench", javax.swing.JButton.class);

        try (Answering answering = Answering.start(message -> null).choosing(picture))
        {
            Components.press(wrench);

            // Until the chooser is answered: its first opening is slow, more so on Java 21
            Components.waitFor(() -> !answering.choosers().isEmpty(), 10000);
        }

        Components.settle();
    }

    /** Ticks the locomotive of this name on the Multi-Unit tab. */
    public static void tickMember(String name)
    {
        java.util.List<javax.swing.JCheckBox> boxes = Components.all(showing().getContentPane(), javax.swing.JCheckBox.class,
            b -> name.equals(b.getToolTipText()));

        if (boxes.size() != 1) throw new AssertionError("the Multi-Unit tab does not list " + name);

        Components.run(() -> boxes.get(0).doClick(0));
    }

    /** Presses Reset All Customizations and answers its question with this button; gives what was asked. */
    public static java.util.List<String> resetAll(String button)
    {
        try (Answering answering = Answering.start(message -> Answering.press(button)))
        {
            Components.press(part("functions.resetAll", javax.swing.JButton.class));

            if (!answering.awaitAsked(1, 8000)) throw new AssertionError("Reset asked nothing");

            Components.settle();

            return answering.asked();
        }
    }

    /**
     * What a window opened locked must show: the strip up with this sentence, typing kept, Save gray.  The window is
     * closed again.
     */
    public static void assertLocked(String where, String strip)
    {
        javax.swing.JLabel up = part("settings.strip", javax.swing.JLabel.class);

        if (!Components.onTheEventThread(up::isVisible)) throw new AssertionError(where + " opened without the strip");

        if (!strip.equals(Components.onTheEventThread(up::getText))) throw new AssertionError(where + " has the wrong strip");

        type("settings.name", "typed while locked");

        if (!"typed while locked".equals(text("settings.name"))) throw new AssertionError(where + " did not keep the typing");

        if (Components.onTheEventThread(save()::isEnabled)) throw new AssertionError("Save is lit in the window locked from " + where);

        closeIfOpen();
    }

    /** The locomotive database's right-click menu for this locomotive's tile. */
    public static JPopupMenu tileMenu(TrainControlUI ui, Locomotive loc)
    {
        return Components.onTheEventThread(() -> new LocomotiveSelectorContextMenu(ui, null, loc));
    }

    /** Chooses Locomotive Settings in the locomotive database's menu for this locomotive, and lets it finish. */
    public static void openFromTheTile(TrainControlUI ui, Locomotive loc) throws Exception
    {
        AbstractButton settings = Components.withText(tileMenu(ui, loc), I18n.t("loc.ui.menuLocomotiveSettings"));

        Components.run(() -> settings.doClick(0));

        Components.settle();
    }

    /** The title the window should wear for a locomotive. */
    public static String titleFor(String locomotive)
    {
        return I18n.f("loc.ui.settingsTitle", locomotive);
    }

    /** How far right of the Decoder Type dropdown's right edge the Address (i) ends, in pixels (0 when they line up). */
    public static int addressHintOverhang()
    {
        java.awt.Container pane = showing().getContentPane();
        javax.swing.JLabel hint = part("settings.addressHint", javax.swing.JLabel.class);
        javax.swing.JComboBox<?> decoder = part("settings.decoder", javax.swing.JComboBox.class);

        return Components.onTheEventThread(() -> javax.swing.SwingUtilities.convertRectangle(hint.getParent(),
            hint.getBounds(), pane).x + hint.getWidth() - javax.swing.SwingUtilities.convertRectangle(decoder.getParent(),
            decoder.getBounds(), pane).x - decoder.getWidth());
    }

    /** Where a part of the window is, in the window's own coordinates. */
    public static java.awt.Rectangle boundsOf(Component part)
    {
        return Components.onTheEventThread(() -> javax.swing.SwingUtilities.convertRectangle(part.getParent(),
            part.getBounds(), showing().getContentPane()));
    }

    /** Renames a locomotive as the Locomotive Settings window's Save does, answering nothing it asks. */
    public static void renameInSettings(TrainControlUI ui, Locomotive train, String name)
        throws Exception
    {
        final Object actions = ui.locomotiveActions();

        final java.lang.reflect.Method write = Reflect.method(actions.getClass(), "writeNameAndAddress",
            Component.class, Locomotive.class, String.class, String.class,
            Locomotive.decoderType.class, java.util.function.BooleanSupplier.class);

        try (Answering answering = Answering.start(message -> null))
        {
            final Object[] done = new Object[1];

            Components.run(() -> done[0] = write.invoke(actions, ui, train, name, "",
                train.getDecoderType(), (java.util.function.BooleanSupplier) () -> true));

            org.testng.Assert.assertEquals(done[0], Boolean.TRUE, "the rename to " + name + " was refused: " + answering.asked());
        }

        Components.drain(2);
    }
}
