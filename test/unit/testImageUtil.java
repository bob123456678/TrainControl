package unit;

import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.util.ImageUtil;

/**
 * `ImageUtil`'s centered pictures on their own (FR-277): the box and the text share one drawing setup.  The text's
 * integration test is `ui.testPicturesAreSharpOnAScaledScreen`.
 */
public class testImageUtil
{
    private static int opaque(BufferedImage image)
    {
        int count = 0;

        for (int x = 0; x < image.getWidth(); x++)
        {
            for (int y = 0; y < image.getHeight(); y++) if ((image.getRGB(x, y) >>> 24) != 0) count++;
        }

        return count;
    }

    /**
     * The box is solid over the text's place with the corners left clear, and the text alone inks less than its box.
     *
     * MUTATION: draw the text instead of the box when `rect` is set in `ImageUtil.generateCentered`, or leave out the
     * adjusts, and this fails.
     */
    @Test
    public void testTheBoxCoversTheTextsPlaceAndTheTextDoesNot()
    {
        Font font = new Font(Font.SANS_SERIF, Font.BOLD, 20);

        BufferedImage box = ImageUtil.generateImageWithRect("WWWW", Color.RED, font, 120, 60, 0, 0, 4, 2);
        BufferedImage text = ImageUtil.generateImageWithText("WWWW", Color.RED, font, 120, 60, 0, 0);
        BufferedImage plain = ImageUtil.generateImageWithRect("WWWW", Color.RED, font, 120, 60, 0, 0, 0, 0);

        assertEquals(box.getRGB(60, 30), Color.RED.getRGB(), "the middle of the box is solid");
        assertEquals(box.getRGB(0, 0) >>> 24, 0, "a corner stays transparent");
        assertTrue(opaque(text) > 0, "the text was drawn");
        assertTrue(opaque(text) < opaque(plain), "the text inks less than its box: " + opaque(text) + " vs "
            + opaque(plain));
        assertTrue(opaque(box) > opaque(plain), "the adjusts grow the box");
    }
}
