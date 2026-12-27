package regression;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Collections;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileAnnotation;
import support.Pixels;

/**
 * A square whose only annotation is "a train is standing here" is not a blank square (FR-005): `isBlank()` must count
 * `occupied`, or the star is never painted.
 *
 * @author Adam
 */
public class testTrainMarkIsNotBlank
{
    /** The whole bug. */
    @Test
    public void testATrainIsWorthDrawing()
    {
        TileAnnotation nothing = plain();

        assertTrue(nothing.isBlank(),
            "an annotation with nothing on it should be blank - if this fails the test below proves "
            + "nothing, because everything is unblank");

        assertFalse(plain().withTrain().isBlank(),
            "a square with a train on it and nothing else was treated as blank, so paint() returned "
            + "before it could draw the train mark");
    }

    /**
     * And withTrain is what the editor actually calls: it returns `this`, so a call site that discards the return value
     * keeps working.
     */
    @Test
    public void testWithTrainMarksTheAnnotationItWasCalledOn()
    {
        TileAnnotation annotation = plain();

        TileAnnotation returned = annotation.withTrain();

        assertSame(returned, annotation,
            "withTrain returns a copy now, so the editor - which discards the return value - has "
            + "stopped marking trains at all");

        assertFalse(annotation.isBlank(), "the annotation it was called on was not marked");
    }

    /**
     * A train and a badge together are still not blank, and neither is a train on an ignored square: `ignored` returns
     * early in paint() before the train mark, deliberately, but the annotation must not be called blank or the graying
     * is lost.
     */
    @Test
    public void testTheOtherCombinationsAreStillDrawn()
    {
        assertFalse(plain().withTrain().isBlank(), "a train");

        TileAnnotation ignored = new TileAnnotation(
            Collections.<TileAnnotation.Mark>emptyList(), -1, false, null, true);

        assertFalse(ignored.isBlank(), "an ignored square is drawn - it is greyed and hatched");

        assertFalse(ignored.withTrain().isBlank(), "an ignored square with a train is still drawn");
    }

    /**
     * A tool's mark on a square (FR-159) is drawn when it is all there is, and each mark is told apart from the
     * others and from none, as `LayoutLabel` asks `equals` whether a redraw is needed.
     *
     * MUTATION: leave `toolMark` out of `TileAnnotation.isBlank`, or out of `equals`, and this fails.
     */
    @Test
    public void testAToolMarkIsDrawn()
    {
        for (TileAnnotation.ToolMark mark : TileAnnotation.ToolMark.values())
        {
            TileAnnotation marked = plain().markedByATool(mark);

            assertFalse(marked.isBlank(), "a square marked " + mark + " and nothing else was treated as blank");

            assertNotEquals(marked, plain(), "a square marked " + mark + " equals an unmarked one, so it is never"
                + " redrawn");

            for (TileAnnotation.ToolMark other : TileAnnotation.ToolMark.values())
            {
                if (other != mark)
                {
                    assertNotEquals(marked, plain().markedByATool(other), mark + " equals " + other);
                }
            }

            int inked = Pixels.count(painted(mark), rgb -> (rgb & 0xFFFFFF) != 0xFFFFFF);

            assertTrue(inked > 0, "a square marked " + mark + " painted nothing");
        }
    }

    /**
     * What a tool can click is outlined in the selection's orange at its edge, thicker than a selection, with no wash,
     * and the square clicked turns blue (OB-395).
     *
     * MUTATION: draw CLICKABLE with the blue frame or the selection's 2-pixel outline in
     * `TileAnnotation.paintToolBorder`, give it a wash in `paintToolFill`, or give PICKED no blue in `markColour`, and
     * this fails.
     */
    @Test
    public void testTheClickableSquaresAreOrangeAndTheClickedOneBlue()
    {
        BufferedImage clickable = painted(TileAnnotation.ToolMark.CLICKABLE);

        assertEquals(clickable.getRGB(1, 15) & 0xFFFFFF, 0xFF8C00, "a square that can be clicked is not outlined in"
            + " orange at its edge");

        assertEquals(clickable.getRGB(2, 15) & 0xFFFFFF, 0xFF8C00,
            "the orange outline is no thicker than a selection's");

        assertEquals(clickable.getRGB(15, 15) & 0xFFFFFF, 0xFFFFFF, "a square that can be clicked is washed over");

        Color middle = new Color(painted(TileAnnotation.ToolMark.PICKED).getRGB(15, 15));

        assertTrue(middle.getBlue() > middle.getRed() + 20, "the square clicked is not washed in blue: " + middle);
    }

    /** A 30-pixel white square painted with nothing but this mark. */
    private BufferedImage painted(TileAnnotation.ToolMark mark)
    {
        return Pixels.on(Color.WHITE, 30, 30, g -> plain().markedByATool(mark).paint(g, 30, 30));
    }

    /** An annotation with nothing on it at all. */
    private TileAnnotation plain()
    {
        return new TileAnnotation(Collections.<TileAnnotation.Mark>emptyList(), -1, false);
    }
}
