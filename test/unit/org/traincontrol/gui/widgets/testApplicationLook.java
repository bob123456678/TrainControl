package org.traincontrol.gui.widgets;

import java.awt.Image;
import java.net.URL;
import java.util.List;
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
     * Java 9 and later scale the window on Windows themselves, so the look and feel adds nothing there (FR-236);
     * elsewhere the dpi is not the display's scale, so dpi / 96 stays.
     *
     * MUTATION: `!javaScales` for `!(javaScales && windows)` in `uiScaleFor`, and a Mac's scale changes.
     */
    @Test
    public void testJavasOwnScalingOnWindowsIsNotDoubled()
    {
        assertEquals(ApplicationLook.uiScaleFor(144, true, true), "1.0", "Java's own scale was scaled again");
        assertEquals(ApplicationLook.uiScaleFor(144, true, false), "1.5", "a scale away from Windows was dropped");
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
