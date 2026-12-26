package org.traincontrol.gui.widgets;

import com.formdev.flatlaf.util.SystemInfo;
import java.awt.Image;
import java.net.URL;
import java.util.List;
import java.util.Properties;
import static org.testng.Assert.*;
import org.testng.annotations.Test;

/**
 * `ApplicationLook` on its own: the interface scale it states for a display, and the window icon's sizes.  Its
 * integration tests are `regression.testEveryWindowWearsTheIcon` and
 * `regression.testEveryWindowWearsTheApplicationsLook`.
 */
public class testApplicationLook
{
    /**
     * The interface scale is the display's dots per inch over 96, or 1 where the display reports none; `UI_SCALE` is
     * empty, so the display decides.
     *
     * MUTATION: divide by 100 rather than `REFERENCE_DPI`, and 120 dpi is no longer 1.25.
     */
    @Test
    public void testTheScaleIsTheDisplays()
    {
        assertEquals(ApplicationLook.UI_SCALE, "", "the override is set, so no display decides the scale");
        assertEquals(ApplicationLook.uiScaleFor(96, false, true), "1.0");
        assertEquals(ApplicationLook.uiScaleFor(120, false, true), "1.25");
        assertEquals(ApplicationLook.uiScaleFor(144, false, false), "1.5");
        assertEquals(ApplicationLook.uiScaleFor(0, false, true), "1.0", "a display that reports no dpi was scaled");
    }

    /**
     * On Java 8 the scale is the display's, as before; on Windows, where Java 9 and later scale the window themselves,
     * it is 1, so 125% is drawn at 125% and not at about 156%.  On a Mac or Linux the dpi is not the display's scale,
     * so Java 9 and later keep 3.1.0's dpi / 96 there.
     *
     * MUTATION: `!javaScales` for `!(javaScales && windows)` in `ApplicationLook.uiScaleFor`, and a Mac's scale
     * changes.
     */
    @Test(timeOut = 60000)
    public void testTheWindowIsScaledOnceOnEveryJava()
    {
        int[] dpis = {96, 120, 144, 0};
        String[] display = {"1.0", "1.25", "1.5", "1.0"};

        for (int i = 0; i < dpis.length; i++)
        {
            assertEquals(ApplicationLook.uiScaleFor(dpis[i], false, true), display[i], "Java 8's scale at " + dpis[i] + " dpi");
            assertEquals(ApplicationLook.uiScaleFor(dpis[i], false, false), display[i], "Java 8's scale off Windows");
            assertEquals(ApplicationLook.uiScaleFor(dpis[i], true, false), display[i],
                "off Windows, Java 9 and later no longer get 3.1.0's scale at " + dpis[i] + " dpi");
            assertEquals(ApplicationLook.uiScaleFor(dpis[i], true, true), "1.0",
                "where Java scales the window itself, the application adds a scale of its own at " + dpis[i] + " dpi");
        }
    }

    /**
     * On Java 8 a display above 125% is left to Windows to enlarge; 100% and 125% stay as they were, and so does every
     * display on Java 9 and later, on a Mac and on Linux (OB-793).
     *
     * MUTATION: `>=` for `>` in `ApplicationLook.letWindowsEnlarge`, and 125% is enlarged, so soft.
     */
    @Test
    public void testWindowsEnlargesWhatTheWindowCannot()
    {
        Properties was = (Properties) System.getProperties().clone();
        String left = SystemInfo.isWindows && !SystemInfo.isJava_9_orLater ? "false" : null;

        try
        {
            for (int dpi : new int[] {96, 120, 144, 168, 192})
            {
                System.setProperty("tc.dpi", String.valueOf(dpi));
                System.clearProperty("sun.java2d.dpiaware");

                ApplicationLook.letWindowsEnlarge();

                assertEquals(System.getProperty("sun.java2d.dpiaware"), dpi > 120 ? left : null, "at " + dpi + " dpi");
            }

            System.setProperty("sun.java2d.dpiaware", "true");
            ApplicationLook.letWindowsEnlarge();

            assertEquals(System.getProperty("sun.java2d.dpiaware"), "true", "the command line's answer was replaced");
        }
        finally
        {
            System.setProperties(was);
        }
    }

    /**
     * The window icon comes at every size a title bar or taskbar picks from, each that size, all from the one picture.
     *
     * MUTATION: in `windowIcons`, keep the 256-pixel art for every size, and a title bar shrinks it jagged.
     */
    @Test
    public void testTheIconComesAtEverySize()
    {
        URL art = ApplicationLook.class.getResource("/org/traincontrol/gui/resources/locicon.png");

        assertNotNull(art, "precondition: the icon's picture is missing");

        List<Image> icons = ApplicationLook.windowIcons(art);

        assertEquals(icons.size(), ApplicationLook.WINDOW_ICON_SIZES.length, "a size is missing");

        for (int i = 0; i < icons.size(); i++)
        {
            int size = ApplicationLook.WINDOW_ICON_SIZES[i];

            assertEquals(icons.get(i).getWidth(null), size, "the icon for " + size + " pixels is the wrong width");
            assertEquals(icons.get(i).getHeight(null), size, "the icon for " + size + " pixels is the wrong height");
        }
    }
}
