package org.traincontrol.gui.widgets;

import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Font;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.TimeUnit;
import javax.swing.ImageIcon;
import javax.swing.UIManager;
import org.traincontrol.gui.util.FallbackFonts;
import org.traincontrol.util.I18n;
import org.traincontrol.util.ImageUtil;

/**
 * The application's look and feel, and its icon on every window.
 */
public final class ApplicationLook
{
    private ApplicationLook()
    {
    }

    /** The dots per inch an unscaled display has: 120 dpi is a scale of 1.25 and 144 dpi 1.5. */
    private static final int REFERENCE_DPI = 96;

    /**
     * The interface scale, or empty to take it from the display (`dpi / 96`): FlatLaf's own answer depends on what
     * touched AWT first.  "1.25" forces the larger interface, "1" the smaller, on top of Java 9's own scale.
     */
    public static final String UI_SCALE = "";

    /** Whether the menu bar is drawn INSIDE the window title bar, FlatLaf-style; false gives the plain bar. */
    public static final boolean MENUS_IN_THE_TITLE_BAR = true;

    /** The smallest menu font: the window's main text is 14, and FlatLaf's own menu font is 12 at a scale of 1. */
    public static final int MENU_FONT_MIN = 14;

    /** UI_SCALE, else dpi / 96 (a Mac's points too), or 1 with no dpi or where Java 9 scales on Windows (FR-236). */
    static String uiScaleFor(int dpi, boolean javaScales, boolean windows)
    {
        return !UI_SCALE.isEmpty() ? UI_SCALE
            : String.valueOf(dpi > 0 && !(javaScales && windows) ? dpi / (double) REFERENCE_DPI : 1.0);
    }

    /** 125%, the most the main window's fixed sizes hold (OB-793). */
    private static final int SHARP_DPI = 120;

    /**
     * On Java 8, leaves a display above 125% to Windows, which enlarges every window by one factor; later Javas do so
     * themselves.  Before AWT starts, which settles it for the run; an answer on the command line stands.
     */
    public static void letWindowsEnlarge()
    {
        if (!SystemInfo.isWindows || SystemInfo.isJava_9_orLater || System.getProperty("sun.java2d.dpiaware") != null)
            return;
        if (Integer.getInteger("tc.dpi", windowsDpi()) > SHARP_DPI) System.setProperty("sun.java2d.dpiaware", "false");
    }

    static boolean windowsEnlarges()
    {
        return "false".equals(System.getProperty("sun.java2d.dpiaware"));
    }

    /** The display's dots per inch from the registry, as the Toolkit would start AWT; 0 if unknown. */
    static int windowsDpi()
    {
        try
        {
            Process reg = new ProcessBuilder(System.getenv("SystemRoot") + "\\System32\\reg.exe", "query",
                "HKCU\\Control Panel\\Desktop\\WindowMetrics", "/v", "AppliedDPI").redirectErrorStream(true).start();
            // The start waits for this answer
            if (!reg.waitFor(2, TimeUnit.SECONDS)) reg.destroyForcibly();
            try (Scanner said = new Scanner(reg.getInputStream(), "US-ASCII"))
            {
                String dpi = said.findWithinHorizon("0x\\p{XDigit}+", 0);
                return dpi == null ? 0 : Integer.decode(dpi);
            }
        }
        catch (IOException | NumberFormatException | InterruptedException unknown)
        {
            return 0;
        }
    }

    /**
     * Installs the application's look and feel, idempotently.  A method because `MarklinControlStation.init` with
     * `showUI` false (the test suite) builds no window, and every dialog a test opened would be drawn in Metal.
     */
    public static void installLookAndFeel()
    {
        // A real use, which `.class` is not: builds the popups' Yes/No and OK/Cancel now, in the start-up language.
        java.util.Objects.requireNonNull(WrappingOptionPaneUI.YES_NO_OPTS);

        // Already installed is done: re-installing mid-session would replace the UIManager defaults under open windows.
        if (UIManager.getLookAndFeel() instanceof FlatLightLaf) return;

        // A headless JVM has no screen and the query below throws there; this also keeps a static initializer safe.
        if (java.awt.GraphicsEnvironment.isHeadless()) return;

        // Asked of the display: FlatLaf caches one scale per process, and its own answer depends on what ran first.
        // "tc.dpi" is the tests' way to a display of another scale.
        int dpi = Integer.getInteger("tc.dpi", Toolkit.getDefaultToolkit().getScreenResolution());

        // A system property, not a UI default, because FlatLaf reads it while installing; UI_SCALE overrides.
        System.setProperty("flatlaf.uiScale", uiScaleFor(dpi, com.formdev.flatlaf.util.UIScale.isSystemScalingEnabled(),
            SystemInfo.isWindows));

        // BEFORE setup(): FlatLaf reads these when it installs itself, and the window decorations are decided once.
        if (!MENUS_IN_THE_TITLE_BAR)
        {
            System.setProperty("flatlaf.useWindowDecorations", "false");
            System.setProperty("flatlaf.menuBarEmbedded", "false");
        }

        FlatLightLaf.setup();
        UIManager.put("OptionPaneUI", org.traincontrol.gui.widgets.WrappingOptionPaneUI.class.getName());
        FallbackFonts.install();
        //FlatIntelliJLaf.setup();

        // Also as a UI default: a re-installed look and feel consults this key, not the system properties above.
        UIManager.put("TitlePane.menuBarEmbedded", MENUS_IN_THE_TITLE_BAR);

        // Makes tabs narrower
        UIManager.put("TabbedPane.tabWidthMode", "compact");
        UIManager.put("TabbedPane.tabInsets", new Insets(8, 8, 8, 8));

        enlargeTheMenus();

        // After setup(): installing a look and feel resets its defaults (OB-318).
        swingSpeaksOurLanguage();
    }

    /** Swing's own words (popups, file chooser) from our bundles (OB-318); developer defaults outrank the theme's. */
    static void swingSpeaksOurLanguage()
    {
        String[][] words =
        {
            {"OptionPane.messageDialogTitle", "swing.optionPane.messageTitle"},
            {"OptionPane.inputDialogTitle", "swing.optionPane.inputTitle"},
            {"OptionPane.titleText", "swing.optionPane.selectTitle"},
            {"FileChooser.openButtonText", "swing.fileChooser.open"},
            {"FileChooser.saveButtonText", "swing.fileChooser.save"},
            {"FileChooser.updateButtonText", "swing.fileChooser.update"},
            {"FileChooser.helpButtonText", "swing.fileChooser.help"},
            {"FileChooser.openDialogTitleText", "swing.fileChooser.openTitle"},
            {"FileChooser.saveDialogTitleText", "swing.fileChooser.saveTitle"},
            {"FileChooser.lookInLabelText", "swing.fileChooser.lookIn"},
            {"FileChooser.saveInLabelText", "swing.fileChooser.saveIn"},
            {"FileChooser.fileNameLabelText", "swing.fileChooser.fileName"},
            {"FileChooser.folderNameLabelText", "swing.fileChooser.folderName"},
            {"FileChooser.filesOfTypeLabelText", "swing.fileChooser.filesOfType"},
            {"FileChooser.acceptAllFileFilterText", "swing.fileChooser.allFiles"},
            {"FileChooser.upFolderToolTipText", "swing.fileChooser.upFolder"},
            {"FileChooser.homeFolderToolTipText", "swing.fileChooser.homeFolder"},
            {"FileChooser.newFolderToolTipText", "swing.fileChooser.newFolderTip"},
            {"FileChooser.listViewButtonToolTipText", "swing.fileChooser.listTip"},
            {"FileChooser.detailsViewButtonToolTipText", "swing.fileChooser.detailsTip"},
            {"FileChooser.openButtonToolTipText", "swing.fileChooser.openTip"},
            {"FileChooser.saveButtonToolTipText", "swing.fileChooser.saveTip"},
            {"FileChooser.cancelButtonToolTipText", "swing.fileChooser.cancelTip"},
            {"FileChooser.directoryOpenButtonText", "swing.fileChooser.openFolder"},
            {"FileChooser.directoryOpenButtonToolTipText", "swing.fileChooser.openFolderTip"},
            {"FileChooser.fileNameHeaderText", "swing.fileChooser.nameHeader"},
            {"FileChooser.fileSizeHeaderText", "swing.fileChooser.sizeHeader"},
            {"FileChooser.fileTypeHeaderText", "swing.fileChooser.typeHeader"},
            {"FileChooser.fileDateHeaderText", "swing.fileChooser.dateHeader"},
            {"FileChooser.fileAttrHeaderText", "swing.fileChooser.attributesHeader"},
            {"FileChooser.viewMenuLabelText", "swing.fileChooser.view"},
            {"FileChooser.refreshActionLabelText", "swing.fileChooser.refresh"},
            {"FileChooser.newFolderActionLabelText", "swing.fileChooser.newFolder"},
            {"FileChooser.listViewActionLabelText", "swing.fileChooser.list"},
            {"FileChooser.detailsViewActionLabelText", "swing.fileChooser.details"},
            // Words shown only when a folder is made or renamed; the first chooser made reads the two names once.
            {"FileChooser.win32.newFolder", "swing.fileChooser.newFolderName"},
            {"FileChooser.win32.newFolder.subsequent", "swing.fileChooser.newFolderNameNext"},
            {"FileChooser.other.newFolder", "swing.fileChooser.newFolderName"},
            {"FileChooser.other.newFolder.subsequent", "swing.fileChooser.newFolderNameNext"},
            {"FileChooser.newFolderErrorText", "swing.fileChooser.newFolderError"},
            {"FileChooser.newFolderParentDoesntExistTitleText", "swing.fileChooser.newFolderNoParentTitle"},
            {"FileChooser.newFolderParentDoesntExistText", "swing.fileChooser.newFolderNoParent"},
            {"FileChooser.renameErrorTitleText", "swing.fileChooser.renameErrorTitle"},
            {"FileChooser.renameErrorText", "swing.fileChooser.renameError"},
            {"FileChooser.renameErrorFileExistsText", "swing.fileChooser.renameErrorExists"}
        };

        // Swing has none of its own in Czech, Danish, Dutch or Polish.
        for (String[] word : words) UIManager.put(word[0], I18n.t(word[1]));

        UIManager.put("OptionPane.okButtonText", I18n.t("ui.ok"));
        UIManager.put("OptionPane.cancelButtonText", I18n.t("ui.cancel"));
        UIManager.put("OptionPane.yesButtonText", I18n.t("ui.yes"));
        UIManager.put("OptionPane.noButtonText", I18n.t("ui.no"));
        UIManager.put("FileChooser.cancelButtonText", I18n.t("ui.cancel"));
    }

    /** Raises every menu class's font to `MENU_FONT_MIN`; a larger one (15 at a scale of 1.25) stays. */
    private static void enlargeTheMenus()
    {
        String[] keys =
        {
            "Menu.font", "MenuBar.font", "MenuItem.font",
            "CheckBoxMenuItem.font", "RadioButtonMenuItem.font", "PopupMenu.font",
            "Menu.acceleratorFont", "MenuItem.acceleratorFont", "CheckBoxMenuItem.acceleratorFont",
            "RadioButtonMenuItem.acceleratorFont"
        };

        for (String key : keys)
        {
            Font was = UIManager.getFont(key);

            if (was != null && was.getSize() < MENU_FONT_MIN)
            {
                UIManager.put(key, new javax.swing.plaf.FontUIResource(was.deriveFont((float) MENU_FONT_MIN)));
            }
        }
    }

    /** The window icon's sizes, in pixels: the title bar and taskbar at each Windows scale pick the nearest. */
    static final int[] WINDOW_ICON_SIZES = {16, 20, 24, 32, 40, 48, 64, 256};
    private static List<Image> windowIcons;

    /** The window icon at each size, area-averaged once from the 256-pixel art: a title bar shrinks it jagged. */
    static synchronized List<Image> windowIcons(URL icon)
    {
        if (windowIcons != null) return windowIcons;
        Image art = new ImageIcon(icon).getImage();
        windowIcons = new ArrayList<>();
        for (int size : WINDOW_ICON_SIZES)
        {
            windowIcons.add(size == art.getWidth(null) ? art : ImageUtil.toTransparentBufferedImage(
                new ImageIcon(art.getScaledInstance(size, size, Image.SCALE_SMOOTH)).getImage()));
        }
        return windowIcons;
    }

    /**
     * Puts the application's icon on a window (OB-124); a dialog does not reliably inherit its owner's icon.  On Java 9
     * and later it is the list of sizes; Java 8 keeps the one picture, drawn as ever.
     */
    public static void applyWindowIcon(Window window)
    {
        if (window == null) return;
        try
        {
            URL icon = ApplicationLook.class.getResource("/org/traincontrol/gui/resources/locicon.png");
            if (icon == null) return;
            if (System.getProperty("java.specification.version").indexOf('.') < 0)
            {
                window.setIconImages(windowIcons(icon));
            }
            else
            {
                window.setIconImage(Toolkit.getDefaultToolkit().getImage(icon));
            }
        }
        catch (RuntimeException e)
        {
            // Cosmetic: a missing icon must not stop the window opening.
        }
    }
}
