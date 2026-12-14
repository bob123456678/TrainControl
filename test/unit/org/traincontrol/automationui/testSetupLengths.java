package org.traincontrol.automationui;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Accessory.accessoryDecoderType;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent.componentType;
import static org.testng.Assert.*;

/**
 * `SetupLengths` on its own (FR-343): a session over one page, a sensor, two plain squares and a station sensor.  The
 * editor's Mass Assign doors are in `core.testMassAssignLengths`.
 */
public class testSetupLengths
{
    private AutonomySession session;

    @BeforeMethod
    public void setUp() throws Exception
    {
        File folder = Files.createTempDirectory("fr343").toFile();
        folder.deleteOnExit();

        LayoutDiagram page = new LayoutDiagram("main", 9, 4, null, null);
        page.addComponent(componentType.FEEDBACK, 1, 1, 0, 0, 5, 11, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.STRAIGHT, 2, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.STRAIGHT, 3, 1, 0, 0, 0, 0, accessoryDecoderType.MM2, null);
        page.addComponent(componentType.FEEDBACK, 4, 1, 0, 0, 6, 12, accessoryDecoderType.MM2, null);
        page.setPageId("1");

        session = new AutonomySession(folder);
        session.open(Arrays.asList(page));
        session.initialize("Lengths");
        session.setStation(key(4, 1), true);
        session.rebuild();
    }

    private static TileKey key(int x, int y)
    {
        return new TileKey("main", x, y);
    }

    private SetupLengths.Stretch pieceHolding(TileKey tile)
    {
        for (SetupLengths.Stretch piece : session.lengths().stretchesNeedingALength())
        {
            if (piece.getTiles().contains(tile)) return piece;
        }

        return null;
    }

    private int lengthOf(SetupLengths.Stretch piece)
    {
        int total = 0;

        for (TileKey tile : piece.getTiles()) total += session.getStore().getTileLength(tile);

        return total;
    }

    /**
     * A piece's whole length is shared over its squares, every square within one of the rest, and the piece then no
     * longer needs a length.
     *
     * MUTATION: write the whole length on every square in `assignStretchLength` (`each = wholeLength`), and this fails.
     */
    @Test
    public void testAPiecesLengthIsSharedOverItsSquares()
    {
        SetupLengths.Stretch piece = pieceHolding(key(2, 1));

        assertNotNull(piece, "precondition: the plain track between the sensors is not a piece needing a length");

        assertTrue(session.lengths().assignStretchLength(piece, 5), "a piece adding up to nothing refused a length");
        assertEquals(lengthOf(piece), 5, "the piece's squares do not add up to the length given");
        assertNull(pieceHolding(key(2, 1)), "a measured piece is still listed as needing a length");
    }

    /**
     * A piece that already holds a length is not overwritten, and its squares keep what they had.
     *
     * MUTATION: drop `measuredIn(stretch) > 0` from `assignStretchLength`'s refusal, and this fails.
     */
    @Test
    public void testAMeasuredPieceIsNotOverwritten()
    {
        SetupLengths.Stretch piece = pieceHolding(key(2, 1));

        session.lengths().setTileLength(key(2, 1), 3);

        assertFalse(session.lengths().assignStretchLength(piece, 8), "a piece already measured took a new length");
        assertEquals(session.getStore().getTileLength(key(2, 1)), 3, "the square measured by hand lost its length");
    }

    /**
     * A station's maximum train length is given once, never as 0, and Clear takes it off again.
     *
     * MUTATION: let `assignMaxTrainLength` accept 0 (`length < 0`), and this fails.
     */
    @Test
    public void testAStationsMaximumIsGivenOnceAndNeverZero()
    {
        assertFalse(session.lengths().assignMaxTrainLength(key(4, 1), 0), "a maximum of 0 was taken");
        assertTrue(session.lengths().assignMaxTrainLength(key(4, 1), 3), "a station with no maximum refused one");
        assertFalse(session.lengths().assignMaxTrainLength(key(4, 1), 5), "a station's maximum was overwritten");

        assertEquals(session.lengths().tilesWithAMaxTrainLength(), Collections.singletonList(key(4, 1)));
        assertEquals(session.lengths().clearEveryMaxTrainLength(), 1, "Clear did not count the one maximum");
        assertTrue(session.lengths().tilesWithAMaxTrainLength().isEmpty(), "Clear left a maximum behind");
    }

    /**
     * The part writes its session's setup: lengths written through it are the session's, mark it edited, and Clear
     * forgets them all with a count.
     *
     * MUTATION: drop `owner.touched()` from `setTileLengths`, and this fails.
     */
    @Test
    public void testThePartWritesItsSessionsSetup() throws Exception
    {
        assertSame(session.lengths(), session.lengths(), "the session made a second lengths part");

        session.save();

        Map<TileKey, Integer> lengths = new java.util.HashMap<>();
        lengths.put(key(2, 1), 2);
        lengths.put(key(3, 1), 4);

        session.lengths().setTileLengths(lengths);

        assertTrue(session.isDirty(), "lengths written through the part did not mark the session edited");
        assertEquals(session.getStore().getTileLength(key(3, 1)), 4, "the session's store did not get the length");
        assertEquals(session.lengths().clearEveryTileLength(), 2, "Clear did not count the two lengths");
        assertTrue(session.lengths().tilesWithALength().isEmpty(), "Clear left a length behind");
    }
}
