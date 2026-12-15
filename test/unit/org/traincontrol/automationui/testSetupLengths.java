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

        for (int x = 1; x <= 4; x++)
        {
            boolean sensor = x == 1 || x == 4;

            page.addComponent(sensor ? componentType.FEEDBACK : componentType.STRAIGHT, x, 1, 0, 0, sensor ? x + 4 : 0,
                sensor ? x + 10 : 0, accessoryDecoderType.MM2, null);
        }

        page.setPageId("1");

        session = new AutonomySession(folder);
        session.open(Arrays.asList(page));
        session.initialize("Lengths");
        session.stations().setStation(key(4, 1), true);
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
     * A deliberate 0 is an answer (OB-274): it marks the session edited and builds the setup again.
     *
     * MUTATION: drop `owner.touched()` after the 0 answer in `assignStretchLength`, and this fails.
     */
    @Test
    public void testAZeroAnswerMarksTheSessionEdited() throws Exception
    {
        SetupLengths.Stretch piece = pieceHolding(key(2, 1));

        session.save();

        assertFalse(session.isDirty(), "precondition: the session is still edited after a save");

        TileGraph before = session.getGraph();

        assertTrue(session.lengths().assignStretchLength(piece, 0), "a piece adding up to nothing refused a 0");
        assertTrue(session.isDirty(), "a 0 answer did not mark the session edited");
        assertNotSame(session.getGraph(), before, "a 0 answer did not build the setup again");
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
