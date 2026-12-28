package ui;

import com.sun.net.httpserver.HttpServer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.Window;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Constructor;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.locomotive.LocomotiveIconActions;
import org.traincontrol.gui.locomotive.LocomotiveIconCropDialog;
import org.traincontrol.gui.locomotive.LocomotiveIconCropDialog.CropPanel;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Preference;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Pixels;
import support.Questions;
import support.Reflect;
import support.SandboxedWindow;
import support.SavedData;
import support.SettingsWindow;
import support.Settle;
import support.SourceOf;
import support.Teardown;
import support.TestStation;

/**
 * FR-032: a crop remembers the picture it was cut from, so it can be cropped again.
 *
 * Re-cropping the icon that is SET means cropping a crop, so panning could only go tighter; a note beside the crop
 * names the photograph it came from. Notes rot (the user may move, rename or delete the photograph), so most of this
 * checks the cases where the note is wrong.
 *
 * @author Adam
 */
public class testLocIconCrop
{
    /** The icon folder when this class makes it, removed after it: a later class may need the name free (OB-592). */
    private static File iconsMade;

    @BeforeClass
    public static void noteTheIconFolder()
    {
        if (!Util.locIconFolder().exists()) iconsMade = Util.locIconFolder();
    }

    @AfterClass(alwaysRun = true)
    public static void removeTheIconFolderItMade()
    {
        Util.deleteTree(iconsMade, 0);
    }

    /**
     * What is written beside a crop comes back, and what has gone does not.
     *
     * MUTATION: having `cropSourceOf` skip its `isFile` test - so a note naming a deleted photograph
     * is believed - fails the third case. Dropping the note in `deleteLocIconFile` fails the last.
     */
    @Test
    public void testACropRemembersWhereItCameFrom() throws Exception
    {
        TrainControlUI ui = SandboxedWindow.build();

        File folder = Files.createTempDirectory("fr032").toFile();

        folder.deleteOnExit();

        File crop = new File(folder, "crop.png");
        File source = new File(folder, "photograph.jpg");

        write(crop, "not really a png");
        write(source, "not really a jpeg");

        // A crop of OURS is the only kind that carries a note: `cropSourceOf` asks isLocIconFile first. A name of
        // its own, so no other run can collide with it.
        File ours = anIconFile("fr032_test_");

        try
        {
            // Inside the try, so a failure here is tidied up like everything else.
            assertNull(ui.locIconActions().cropSourceOf(crop.toPath().toUri().toString()),
                "a file outside the application's own icon folder came back with a source, which "
                + "would mean writing notes beside the user's own pictures");

            write(ours, "not really a png either");

            ui.locIconActions().rememberCropSource(ours, source);

            String url = ours.toPath().toUri().toString();

            assertEquals(ui.locIconActions().cropSourceOf(url), source,
                "what rememberCropSource wrote is not what cropSourceOf reads back, so re-cropping "
                + "would silently fall back to cropping the crop");

            // The photograph goes away, as the user's files may at any time.
            assertTrue(source.delete(), "could not delete the test photograph");

            assertNull(ui.locIconActions().cropSourceOf(url),
                "a note naming a photograph that is no longer there was believed. Re-cropping would "
                + "then try to read a file that does not exist rather than falling back to the crop");

            // And the note goes with the crop it belongs to.
            File note = new File(ours.getAbsolutePath() + ".source");

            write(source, "back again");
            ui.locIconActions().rememberCropSource(ours, source);

            assertTrue(note.exists(), "the note was not written at all");

            ui.locIconActions().deleteLocIconFile(url);

            assertFalse(note.exists(),
                "the crop was deleted and its note was left behind - a file in the application's own "
                + "folder that nothing points at and nothing would ever remove");

            // And that anybody calls any of it: the helper checks above pass with the feature unwired. Read rather
            // than run (private, on a frame, driven by a modal dialog); this catches the wiring being dropped.
            assertTrue(SourceOf.declaration("private String cropLocIcon(").contains("rememberCropSource("),
                "a crop is saved without noting where it came from, so re-cropping it can never pan "
                + "back out to anything the crop discarded");

            String recrop = SourceOf.declarationIn(SourceOf.fileDeclaring("final class LocomotiveIconActions"),
                "void recropLocIcon(");

            assertTrue(recrop.contains("cropSourceOf("),
                "re-crop no longer looks for the original picture, so it always crops the crop");

            assertTrue(recrop.contains("cropSourceNoteOf("),
                "re-crop no longer READS the note when the picture is missing");

            // And writes it back, the half that carries the path: checking only the read let an emptied write-back
            // pass with the data-loss defect restored.
            assertTrue(recrop.contains("rememberCropSource(fresh, remembered)"),
                "re-crop reads the old note and never writes it over the fresh one, so the fresh note "
                + "names the crop this was cut from and the path to the photograph is gone the moment "
                + "the old crop is deleted - which is the whole of the defect this exists to stop");

            // In that ORDER: written after the new crop exists, before the old one is deleted.
            assertTrue(recrop.indexOf("rememberCropSource(fresh, remembered)")
                    < recrop.indexOf("deleteLocIconFile("),
                "the old crop is deleted before its note is carried forward, so the note being copied "
                + "is read from a file that has already gone");

            assertTrue(recrop.contains("deleteLocIconFile("),
                "re-crop leaves the crop it replaced behind, so the icon folder grows by one file "
                + "every time the user adjusts a crop");
        }
        finally
        {
            new File(ours.getAbsolutePath() + ".source").delete();

            ours.delete();
            crop.delete();
            source.delete();
            folder.delete();

            Components.run(ui::dispose);
        }
    }

    /** A file for a crop in the application's icon folder, of a name no other run can have. */
    private static File anIconFile(String prefix)
    {
        File ours = Util.getLocIconFile(prefix + UUID.randomUUID() + ".png");

        if (ours == null) throw new SkipException("the icon folder could not be created here");

        return ours;
    }

    /** Writes a small file, since none of these are ever decoded as pictures. */
    private void write(File where, String what) throws Exception
    {
        Files.write(where.toPath(), what.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * An unreadable picture is refused whether or not Crop is ticked: the guard must not sit inside the `if
     * (crop.isSelected())` branch, or a CMYK JPEG or a `.png` that is really something else goes unread.
     *
     * MUTATION: moving the call back inside the crop branch fails this, and so does removing it.
     */
    @Test
    public void testAnUnreadablePictureIsRefusedWithoutCropping() throws Exception
    {
        String source = SourceOf.declarationIn(SourceOf.fileDeclaring("final class LocomotiveIconActions"),
            "void setLocIcon(Locomotive l, MouseEvent evt)");

        int asks = source.indexOf("if (readPicture(f, source) == null) return;");
        int ticked = source.indexOf("if (crop.isSelected())");

        // Both present before either is ordered: indexOf answers -1 for something absent, which would pass the ordering
        // if the guard were deleted.
        assertTrue(asks >= 0,
            "nothing asks whether the picked picture can be read, so a file that renders as nothing "
            + "is assigned to the locomotive and the crop it replaces is deleted");

        assertTrue(ticked >= 0,
            "the crop branch has moved or been renamed, so this check can no longer tell which side "
            + "of it the guard is on - look at setLocIcon before trusting anything here");

        assertTrue(asks < ticked,
            "the readability guard is inside the crop branch again, so it only runs when Crop is "
            + "ticked - untick it and the locomotive is pointed at an unreadable file and the crop it "
            + "had is deleted, which is the whole defect one checkbox away from where it was fixed");

        // And the note that recorded the bug is not left standing over the fixed code.
        assertFalse(SourceOf.all().contains("clear icon setting if load failed"),
            "the note describing this bug is still in setLocIcon - either it was never closed, or it "
            + "has been quoted back into a comment where the next reader will take it for an open one");
    }

    /**
     * The note carries the view, and an older note still reads as a path (OB-125): every note FR-032 wrote is a bare
     * path with no second line, so a reader that needs two lines would break re-cropping for the whole existing set.
     *
     * MUTATION: reading the note with `trim()` over the whole file rather than taking the first line fails the path
     * assertion, because the view line comes back as part of the filename.
     */
    @Test
    public void testACropRemembersTheViewItWasTakenAt() throws Exception
    {
        TrainControlUI ui = SandboxedWindow.build();

        File folder = Files.createTempDirectory("ob125").toFile();

        folder.deleteOnExit();

        File source = new File(folder, "photograph.jpg");

        write(source, "not really a jpeg");

        File ours = anIconFile("ob125_test_");

        try
        {
            write(ours, "not really a png");

            String url = ours.toPath().toUri().toString();

            // AN OLDER NOTE - a bare path, which is every note written before this.
            ui.locIconActions().rememberCropSource(ours, source);

            assertEquals(ui.locIconActions().cropSourceOf(url), source,
                "a note without a view no longer reads back as a path, so every crop made before "
                + "this change has lost the photograph behind it");

            assertNull(ui.locIconActions().cropViewOf(url),
                "a note with no view line answered with one anyway, so the panel would be opened on "
                + "numbers nobody wrote");

            // AND ONE WITH A VIEW.
            double[] view = { 250.5, 200.25, 0.4, 2.5, 0.7 };

            ui.locIconActions().rememberCropSource(ours, source, view);

            assertEquals(ui.locIconActions().cropSourceOf(url), source,
                "the path no longer reads back once a view is stored beside it - the whole file is "
                + "being taken for a filename, so re-crop would look for a photograph whose name has "
                + "the view appended to it");

            double[] read = ui.locIconActions().cropViewOf(url);

            assertNotNull(read, "the view was written and did not come back");

            for (int i = 0; i < 5; i++)
            {
                assertEquals(read[i], view[i], 1e-9,
                    "the view came back changed at position " + i + " - it was written as "
                    + view[i] + " and read as " + read[i]);
            }

            // AND WITH THE CROP'S WIDTH IN THE PHOTOGRAPH, the sixth number (OB-257): written, read back,
            // and in the array the crop dialog opens on and writes into
            double[] six = { 250.5, 200.25, 0.4, 2.5, 0.7, 812.5 };

            ui.locIconActions().rememberCropSource(ours, source, six);

            double[] readSix = ui.locIconActions().cropViewOf(url);

            assertNotNull(readSix, "a note with the crop's width was not read back as a view at all, so re-crop opens"
                + " on the covering crop (OB-257)");

            assertEquals(readSix.length, 6, "the crop's width did not come back with the view (OB-257)");

            for (int i = 0; i < 6; i++)
            {
                assertEquals(readSix[i], six[i], 1e-9, "the six-number view came back changed at position " + i);
            }

            double[] fromFive = Reflect.call(LocomotiveIconActions.class, null, "viewToOpenOn", (Object) view);

            assertEquals(fromFive.length, 6, "the crop dialog is given no slot for the crop's width, so a crop never"
                + " records it (OB-257)");

            assertEquals(fromFive[4], view[4], 1e-9, "an older note's five numbers are not what the dialog opens on");

            assertTrue(Double.isNaN(fromFive[5]), "an older note opens with a crop width nobody wrote");

            // A note that says something else on its second line is not a view.
            ui.locIconActions().rememberCropSource(ours, source);

            assertNull(ui.locIconActions().cropViewOf(url),
                "re-recording the source without a view left the OLD view in place, so the panel "
                + "would open on where a crop that no longer exists was taken");
        }
        finally
        {
            ui.locIconActions().deleteLocIconFile(ours.toPath().toUri().toString());

            Components.run(ui::dispose);
        }
    }

    /**
     * The panel opens on the view it is given, and on the covering crop when it is given none. Driven with no display;
     * `getScale` settles the opening view. The control matters more than the assertion: without it a `setView` that did
     * nothing would pass if the default were close.
     *
     * MUTATION: applying the view in `setView` rather than deferring it to `startAtCover` fails this, because the
     * opening view then lands on top of it.
     */
    @Test
    public void testTheCropPanelOpensOnARememberedView() throws Exception
    {
        BufferedImage picture = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);

        double[] wanted = { 250.5, 200.25, 0.4, 2.5, 0.7 };

        double[] got = viewOf(openedOn(picture, 600, 420, wanted), 5);

        // THE CONTROL: what the same panel does with no view to open on.
        double[] byDefault = viewOf(openedOn(picture, 600, 420, null), 5);

        boolean differs = false;

        for (int i = 0; i < 5; i++)
        {
            if (Math.abs(byDefault[i] - wanted[i]) > 1e-6) differs = true;
        }

        assertTrue(differs,
            "the view being asked for is the one the panel opens on anyway, so this test would pass "
            + "with setView doing nothing at all - pick a view that is not the default");

        for (int i = 0; i < 5; i++)
        {
            assertEquals(got[i], wanted[i], 1e-6,
                "the panel did not open on the remembered view at position " + i + ": asked for "
                + wanted[i] + ", opened on " + got[i] + " (the default there is " + byDefault[i]
                + "). Re-editing a crop therefore starts from the default framing again, which is "
                + "OB-125");
        }

        // An unusable view is ignored rather than believed.
        double[] fallback = viewOf(openedOn(picture, 600, 420, new double[] { 1, 2, Double.NaN, 4, 5 }), 5);

        for (int i = 0; i < 5; i++)
        {
            assertEquals(fallback[i], byDefault[i], 1e-6,
                "a view with a NaN in it was applied rather than ignored, so a half-written note "
                + "opens the panel on nothing at position " + i);
        }
    }

    /** A crop window's panel this size over a picture, opened on a view, or on the covering crop (null). */
    private static CropPanel openedOn(BufferedImage picture, int width, int height, double[] view)
    {
        CropPanel panel = new CropPanel(picture, 100, 50);

        panel.setSize(width, height);

        if (view != null) panel.setView(view);

        // Settles the opening view
        panel.getScale();

        return panel;
    }

    /** The first `numbers` of the numbers a panel's view is kept as. */
    private static double[] viewOf(CropPanel panel, int numbers)
    {
        double[] view = new double[numbers];

        panel.copyViewInto(view);

        return view;
    }

    /**
     * A remembered view crops the same part of the photograph in a dialog of another shape (OB-257): a sixth number
     * holds the crop's width in the photograph's own pixels, and the zoom is worked out from it.  The control: the same
     * view without the sixth number does crop differently there.
     *
     * MUTATION: open on the saved zoom alone again, and this fails.
     */
    @Test
    public void testARememberedViewCropsTheSameRectangleInAnotherShape() throws Exception
    {
        BufferedImage picture = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);

        CropPanel first = openedOn(picture, 600, 420, new double[] { 250.5, 200.25, 0.4, 2.5, 0.7 });

        Rectangle taken = first.sourceRect();

        double[] saved = viewOf(first, 6);

        // ANOTHER SHAPE OF DIALOG: tall rather than wide
        Rectangle reopened = openedOn(picture, 420, 640, saved).sourceRect();

        // THE CONTROL: the five numbers alone, in the same tall dialog
        Rectangle byZoom = openedOn(picture, 420, 640, Arrays.copyOf(saved, 5)).sourceRect();

        assertTrue(Math.abs(byZoom.width - taken.width) > 2, "precondition: the five numbers alone crop the"
            + " same width in the tall dialog, so this shape proves nothing: " + byZoom + " against " + taken);

        assertTrue(Math.abs(reopened.width - taken.width) <= 1 && Math.abs(reopened.height - taken.height) <= 1,
            "the remembered view crops " + reopened + " in a dialog of another shape, where it was taken as " + taken
            + " (OB-257)");

        assertTrue(Math.abs(reopened.getCenterX() - taken.getCenterX()) <= 1
            && Math.abs(reopened.getCenterY() - taken.getCenterY()) <= 1, "the remembered view is centred elsewhere in"
            + " the photograph: " + reopened + " against " + taken);
    }

    /**
     * The view is handed in only when the re-crop works from the photograph it was measured over: the fallback crops
     * the crop itself, where the same numbers point somewhere else, and the note it rewrites names the photograph, so
     * no view may be stored against it.
     */
    @Test
    public void testTheViewOnlyTravelsWithItsOwnPicture() throws Exception
    {
        String recrop = SourceOf.declarationIn(SourceOf.fileDeclaring("final class LocomotiveIconActions"),
                "void recropLocIcon(");

        assertTrue(recrop.contains("fromOriginal ? cropViewOf(l.getLocalImageURL()) : null)"),
            "re-crop no longer asks for the stored view, or asks for it whatever it is cropping - "
            + "either the editor opens on the default again, or it opens the crop at coordinates "
            + "measured on the photograph behind it");

        assertTrue(recrop.contains("rememberCropSource(fresh, remembered)"),
            "the fallback branch now stores a view against the note it rewrites - that note names "
            + "the photograph, and the view was measured over the crop, so the next re-crop of the "
            + "original would open somewhere arbitrary");

        assertTrue(SourceOf.declaration("private String cropLocIcon(")
            .contains("rememberCropSource(target, chosen, view)"),
            "the crop no longer records the view it was taken at, so nothing is ever stored and "
            + "re-editing always opens on the default");
    }

    /**
     * Pressing OK at full zoom-out does not allocate an image squared in the source: at `zoomFraction = 0` the
     * rectangle `contentOf` built was twice the source each way (~134 MB for 4032 x 3024), and the OutOfMemoryError
     * left OK doing nothing.  Asserted on the allocation, by reflection on `contentOf`.
     *
     * MUTATION: allocating `region.width x region.height` again fails the size assertion below.
     */
    @Test
    public void testTheCropAtFullZoomOutDoesNotAllocateTheSquareOfTheSource() throws Exception
    {
        final int OUT_WIDTH = 296;
        final int OUT_HEIGHT = 114;

        // Painted, so the composition can be asserted and not only its size: with two blocks of different colors "where
        // did it land" is answerable (swapping the scale and the offset gives identical dimensions).
        BufferedImage source = Pixels.on(Color.BLUE, 8000, 6000, g ->
        {
            g.setColor(Color.RED);
            g.fillRect(0, 0, 8000, 3000);
        });

        CropPanel panel = new CropPanel(source, OUT_WIDTH, OUT_HEIGHT);

        panel.setSize(600, 420);
        panel.setZoomFraction(0.0);

        Rectangle region = panel.sourceRect();

        // PRECONDITION: at the left end of the slider the frame hangs off the photograph both ways, so the getSubimage
        // branch is not the one taken.
        assertTrue(region.width > source.getWidth() && region.height > source.getHeight(),
            "the rectangle at full zoom-out no longer overhangs the source, so this test is not "
            + "exercising the branch it is about: " + region);

        BufferedImage cut = Reflect.call(CropPanel.class, panel, "contentOf", region);

        long asked = (long) cut.getWidth() * cut.getHeight() * 4L;
        long region_bytes = (long) region.width * region.height * 4L;

        assertTrue(cut.getWidth() <= OUT_WIDTH && cut.getHeight() <= OUT_HEIGHT,
            "the crop allocated " + cut.getWidth() + " x " + cut.getHeight() + " ("
            + (asked / (1024 * 1024)) + " MB) to produce a " + OUT_WIDTH + " x " + OUT_HEIGHT
            + " icon, from a rectangle of " + region.width + " x " + region.height + " ("
            + (region_bytes / (1024 * 1024)) + " MB).  That area is quadratic in the source and "
            + "independent of the dialog's size, so a large photograph runs the JVM out of memory "
            + "inside the OK listener on the EDT - and what the user sees is OK doing nothing "
            + "(IPR-B4)");

        // And the shape is kept: the caller fits the cut into the icon, so a bound that squashed the rectangle would
        // stretch the photograph.
        double wanted = (double) region.width / region.height;
        double got = (double) cut.getWidth() / cut.getHeight();

        assertTrue(Math.abs(wanted - got) / wanted < 0.02,
            "the bounded crop is a different shape from the rectangle it stands for (" + wanted
            + " against " + got + "), so the picture would be stretched into the icon");

        // AND THE WHOLE WAY THROUGH still gives the icon that was asked for.
        BufferedImage icon = panel.getCroppedImage();

        // Structural: every return path of getCroppedImage is CONSTRUCTED at the icon size, so these cannot fail; a
        // shape check, not evidence.
        assertEquals(icon.getWidth(), OUT_WIDTH, "the icon is the wrong width");
        assertEquals(icon.getHeight(), OUT_HEIGHT, "the icon is the wrong height");

        // And the picture landed where it should, the assertion that can fail: the frame is centered on the source, so
        // the middle of the cut is the middle of the photograph (red above, blue below).
        int middle = cut.getWidth() / 2;

        Color above = new Color(cut.getRGB(middle, cut.getHeight() / 2 - 1), true);
        Color below = new Color(cut.getRGB(middle, cut.getHeight() / 2 + 1), true);

        assertTrue(above.getRed() > above.getBlue(),
            "the top half of the crop is not the red half of the photograph, so the picture was not "
            + "composed where the frame is standing over it - the scale and the offset have come "
            + "apart (VD9-C5).  Found " + above);

        assertTrue(below.getBlue() > below.getRed(),
            "the bottom half of the crop is not the blue half of the photograph.  Found " + below);
    }

    /**
     * The picture's wrench sits in its upper left and says it opens the locomotive's menu (its clicks are claimed in
     * `testTheFunctionButtonMenu.testEveryDoorOpensTheSameMenu`); the main window's picture offers no crop or revert,
     * and the pointer over it is the plain one (FR-104, OB-443, FR-281).
     *
     * MUTATION: put a crop or revert mark back on the picture, or leave the hand on the picture, and this fails.
     */
    @Test
    public void testTheWrenchSaysItOpensTheMenuAndThePointerIsPlain() throws Exception
    {
        onAWindow((ui, model) ->
        {
            final JLabel picture = MainWindow.part(ui, "locIcon");

            assertEquals(picture.getCursor().getType(), Cursor.DEFAULT_CURSOR, "the pointer over the locomotive"
                + " picture is still a hand - Adam, FR-104: \"change the cover icon for the loc icon from the hand to"
                + " regular\"");

            final JLabel wrench = MainWindow.part(ui, "iconWrench");

            assertEquals(wrench.getToolTipText(), I18n.t("loc.ui.tooltip.openSettingsFromPicture"),
                "the wrench does not say that it opens the locomotive's menu");

            // THE UPPER LEFT, shown as a hover shows it, and laid out
            final Point at = Components.onTheEventThread(() ->
            {
                wrench.setVisible(true);
                picture.setSize(296, 116);
                picture.invalidate();
                picture.validate();

                return SwingUtilities.convertPoint(wrench, 0, 0, picture);
            });

            assertTrue(SwingUtilities.isDescendingFrom(wrench, picture), "the wrench is not on the picture");

            assertTrue(at.x < picture.getWidth() / 4 && at.y < picture.getHeight() / 4, "the wrench is not in the"
                + " picture's upper left - it is at " + at + " (FR-104)");

            // NO CROP OR REVERT ON THIS PICTURE: they are on the picture in Locomotive Settings (OB-443)
            for (JLabel mark : Components.all(picture, JLabel.class, l -> l.getIcon() != null))
            {
                String drawn = mark.getIcon().getClass().getSimpleName();

                assertFalse(drawn.contains("Crop") || drawn.contains("Revert"), "the main window's picture carries a "
                    + drawn + " (OB-443)");
            }
        });
    }

    /**
     * A picture from the Central Station can be cropped here (FR-104). The crop is kept as every crop is; the station's
     * picture is kept beside it to crop again from, never as one of the crops that replacing a crop deletes.
     *
     * MUTATION: crop nothing for a Central Station picture, or offer the mark only on a picture of this computer's, and
     * this fails.
     */
    @Test
    public void testACentralStationPictureCanBeCropped() throws Exception
    {
        onAWindow((ui, model) ->
        {
            // THE CENTRAL STATION'S PICTURE, as a URL the way the station's are
            File folder = Files.createTempDirectory("fr104").toFile();

            folder.deleteOnExit();

            File station = new File(folder, "BR 101.png");

            BufferedImage drawn = Pixels.on(null, 400, 160, g ->
            {
                g.setColor(Color.RED);
                g.fillRect(0, 0, 400, 80);
                g.setColor(Color.BLUE);
                g.fillRect(0, 80, 400, 80);
            });

            assertTrue(ImageIO.write(drawn, "png", station), "precondition: the picture was not written");

            station.deleteOnExit();

            final MarklinLocomotive loc = aLocomotive(model, 85, "FR-104 station picture");

            loc.setImageURL(station.toURI().toString());

            assertNull(loc.getLocalImageURL(), "precondition: the locomotive has a picture of this computer's already");

            // THE CROP MARK'S DOOR
            ui.locIconActions().recropLocIcon(loc, ui);

            final JDialog window = await(() -> Questions.titled(I18n.t("loc.ui.cropTitle")), 15000);

            assertNotNull(window, "no crop window opened for a Central Station picture (FR-104)");

            final AbstractButton ok = Components.withText(window, I18n.t("ui.ok"));

            assertNotNull(ok, "the crop window has no OK");

            Components.run(ok::doClick);

            Settle.until(() -> loc.getLocalImageURL() != null, 10000);

            final String crop = loc.getLocalImageURL();

            assertNotNull(crop, "OK on the crop of a Central Station picture set no icon (FR-104)");

            // THE STATION'S PICTURE KEPT TO CROP AGAIN FROM, outside the crops that are tidied away
            final File kept = ui.locIconActions().cropSourceOf(crop);

            try
            {
                assertTrue(Util.isLocIconFile(crop), "the crop is not kept among this computer's icons: " + crop);

                assertNotNull(kept, "the crop remembers no picture to crop again from, so a second crop could only go"
                    + " tighter");

                assertFalse(Util.isLocIconFile(kept.toURI().toString()), "the Central Station's picture"
                    + " is kept among the crops, where replacing the crop would delete it: " + kept);

                assertTrue(kept.getCanonicalPath().startsWith(Util.locIconFolder()
                    .getCanonicalPath()),
                    "the Central Station's picture is kept outside the application's icon folder: "
                    + kept);

                BufferedImage whole = ImageIO.read(kept);

                assertTrue(whole != null && whole.getWidth() == 400 && whole.getHeight() == 160,
                    "what is kept to crop again"
                    + " from is not the whole of the Central Station's picture");

                // AND THE MARK IS OFFERED OVER SUCH A PICTURE - and over no picture at all, nothing
                loc.setLocalImageURL(null);

                assertTrue(offersACrop(loc), "the crop mark is not offered over a Central Station picture"
                    + " (FR-104)");

                assertFalse(offersACrop(aLocomotive(model, 86, "FR-104 no picture")), "the crop mark is"
                    + " offered over a locomotive with no picture at all");
            }
            finally
            {
                ui.locIconActions().deleteLocIconFile(crop);

                if (kept != null) kept.delete();
            }
        });
    }

    /**
     * While the Central Station holds a picture back, the windows stay in use beside the busy sign (the stop keys:
     * `testTheKeyMapReachesTheWholeWindow.testAStopKeyWorksBesideABusySign`).  Its Cancel takes the sign down at once,
     * and closing Locomotive Settings, or its going on to another locomotive, gives the picture up too: nothing opens or
     * is said when it comes after all, and a canceled one is not kept (OB-812).
     *
     * MUTATION: run the fetch through `BusyDialog.run` again; drop `runBeside`'s `windowClosed`; offer no
     * cancel in `cropTheCentralStationPicture`, or drop its `isCancelled` or its `shown` test.
     */
    @Test
    public void testFetchingAPictureHoldsNoWindowAndCanBeCanceled() throws Exception
    {
        final Semaphore letGo = new Semaphore(0);
        final AtomicInteger asked = new AtomicInteger();
        final ExecutorService pool = Executors.newCachedThreadPool();
        final java.io.ByteArrayOutputStream picture = new java.io.ByteArrayOutputStream();

        ImageIO.write(new BufferedImage(400, 160, BufferedImage.TYPE_INT_RGB), "png", picture);

        final HttpServer station = aStation(pool, asked, () -> letGo.tryAcquire(60, TimeUnit.SECONDS), picture.toByteArray());

        try
        {
            onAWindow((ui, model) ->
            {
                final Locomotive loc = aLocomotive(model, 72, "OB-812 slow picture");
                final File kept = new File(new File(Util.locIconFolder(), LocomotiveIconActions.CENTRAL_STATION_PICTURES),
                    Util.sanitizeFilename(loc.getName()) + ".png");
                final String fetching = "Central Station picture", crop = I18n.t("loc.ui.cropTitle");

                try
                {
                    // On another locomotive, as its own watch would fetch the picture too
                    assertTrue(SettingsWindow.open(ui, aLocomotive(model, 73, "OB-812 no picture"),
                        LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the settings window did not open");

                    final LocomotiveSettingsWindow window = SettingsWindow.awaited();
                    // Another picture each time: one that came is kept, also after a Cancel, and not fetched again (FR-369)
                    final Runnable press = () ->
                    {
                        loc.setImageURL("http://127.0.0.1:" + station.getAddress().getPort() + "/ob812-" + asked.get() + ".png");
                        ui.locIconActions().recropLocIcon(loc, window);
                    };

                    SwingUtilities.invokeLater(press);

                    final BusyDialog sign = await(() -> busySign(), 10000);

                    assertNotNull(sign, "no busy sign while the picture is fetched");
                    assertFalse(sign.isModal(), "the sign holds every window, so no train can be stopped");
                    assertFalse(sign.isFocusableWindow(), "the sign can take the keyboard, and the stop keys with it");

                    // CANCEL, while the station still holds the picture back
                    assertTrue(Settle.until(() -> asked.get() == 1, 10000), "the crop mark did not fetch the picture");
                    Components.press(Components.withText(sign, I18n.t("ui.cancel")));
                    assertTrue(Components.waitFor(() -> busySign() == null, 5000), "Cancel did not take the sign down");

                    letGo.release();
                    assertTrue(Components.waitForThreadsNamed(fetching, 20000), "the picture never came");
                    Components.settle();
                    assertNull(Questions.titled(crop), "a canceled picture was opened or reported all the same");
                    assertFalse(kept.exists(), "a canceled picture was kept");

                    // THE WINDOW GOES ON TO ANOTHER LOCOMOTIVE
                    SwingUtilities.invokeLater(press);
                    assertTrue(Settle.until(() -> asked.get() == 2, 10000), "a press after a Cancel fetched nothing");
                    assertTrue(SettingsWindow.open(ui, aLocomotive(model, 74, "OB-812 another"),
                        LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the settings window did not open again");
                    assertSame(SettingsWindow.awaited(), window, "precondition: a second settings window");
                    letGo.release();
                    assertTrue(Components.waitFor(() -> busySign() == null, 20000), "the picture never came");
                    Components.settle();
                    assertNull(Questions.titled(crop), "the crop window opened over another locomotive's settings");

                    // CLOSING THE WINDOW THAT ASKED
                    SwingUtilities.invokeLater(press);
                    assertTrue(Settle.until(() -> asked.get() == 3, 10000), "a press after a picture given up fetched nothing");
                    assertNotNull(await(() -> busySign(), 10000), "no busy sign for the third fetch");
                    SettingsWindow.closeIfOpen();
                    assertTrue(Components.waitForThreadsNamed("BusyDialog worker", 5000), "the fetch holds the crop mark after its window"
                        + " was closed");

                    letGo.release();
                    assertTrue(Components.waitForThreadsNamed(fetching, 20000), "the picture never came");
                    Components.settle();
                    assertNull(Questions.titled(crop), "the crop window opened for a settings window that was closed");
                    assertNull(busySign(), "the busy sign stayed up");
                    assertNull(loc.getLocalImageURL(), "an icon was set");
                }
                finally
                {
                    letGo.release(5);
                    SettingsWindow.closeIfOpen();
                    kept.delete();
                }
            });
        }
        finally
        {
            letGo.release(5);
            station.stop(0);
            pool.shutdownNow();
        }
    }

    /**
     * Fetching the Central Station's picture shows the busy sign, a second press while it waits fetches nothing more,
     * and a failure is said in front of the window rather than only in the log, as an error in words with its remedy,
     * the URL left to the log (OB-597).
     *
     * MUTATION: drop the `fetchingAPicture` check, or never clear `fetchingAPicture`, fetch on a thread of its own again,
     * or only log the failure or say it over another window, or say it as a plain message naming the URL, and this
     * fails.
     */
    @Test
    public void testFetchingACentralStationPictureShowsTheBusySignOnce() throws Exception
    {
        // A STATION THAT HOLDS ITS ANSWER until let go, then has no such picture; a pool, so a second fetch is counted
        final CountDownLatch letGo = new CountDownLatch(1);
        final AtomicInteger asked = new AtomicInteger();
        final ExecutorService pool = Executors.newCachedThreadPool();
        final HttpServer station = aStation(pool, asked, () -> letGo.await(30, TimeUnit.SECONDS), null);

        try
        {
            onAWindow((ui, model) ->
            {
                try
                {
                    final String url = "http://127.0.0.1:" + station.getAddress().getPort() + "/ob597.png";
                    final String busy = I18n.t("ui.busySyncingWithCS");
                    final MarklinLocomotive loc = aLocomotive(model, 87, "OB-597 slow picture");

                    // PRESSED IN LOCOMOTIVE SETTINGS, open on a locomotive with no picture: on this one it would
                    // fetch it too
                    assertTrue(SettingsWindow.open(ui, aLocomotive(model, 88, "OB-597 no picture"),
                        LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the settings window did not open");

                    final LocomotiveSettingsWindow window = SettingsWindow.awaited();
                    final Runnable press = () -> ui.locIconActions().recropLocIcon(loc, window);

                    assertNotNull(window, "the settings window is not on screen");

                    loc.setImageURL(url);

                    // THE FIRST PRESS: the fetch waits on the station behind the busy sign, over the settings window
                    SwingUtilities.invokeLater(press);

                    assertTrue(Settle.until(() -> asked.get() == 1, 10000), "the crop mark did not fetch the picture");

                    assertTrue(Settle.until(() ->
                    {
                        List<String> says = Components.busySignsIfAnswering(2000);

                        return says != null && says.contains(busy);
                    }, 5000),
                    "no busy sign while the Central Station's picture is fetched, so the window looks idle (OB-597)");

                    assertSame(Components.onTheEventThread(() ->
                    {
                        for (Window w : Window.getWindows())
                        {
                            if (w instanceof BusyDialog && w.isShowing()) return w.getOwner();
                        }

                        return null;
                    }), window, "the busy sign is not over the settings window whose crop mark was pressed");

                    // THE SECOND PRESS while it waits; the busy sign answering means the press has run
                    SwingUtilities.invokeLater(press);

                    assertNotNull(Components.busySignsIfAnswering(5000), "the event thread stopped answering");

                    assertFalse(Settle.until(() -> asked.get() > 1, 2000),
                        "a second press started a second fetch of the"
                        + " picture while the first was still waiting (OB-597)");

                    // THE FAILURE, said in front of the window
                    letGo.countDown();

                    final String title = I18n.t("loc.ui.cropTitle");
                    final JDialog said = await(() -> Questions.titled(title), 20000);

                    assertNotNull(said,
                        "a picture the Central Station did not send is only logged, or said under no title of"
                        + " its own; the user is not told (OB-597)");

                    final JOptionPane message = Questions.pane(said);

                    assertEquals(message.getMessageType(), JOptionPane.ERROR_MESSAGE, "the failure is not said as"
                        + " an error");

                    assertEquals(message.getMessage(), I18n.t("loc.ui.errorStationPictureUnread"),
                        "the message is not the worded one with its remedy (a URL belongs in the log)");

                    assertSame(said.getOwner(), window,
                        "the failure is not said in front of the settings window that asked");

                    Components.run(said::dispose);

                    assertTrue(Components.busySignsIfAnswering(5000).isEmpty(),
                        "the busy sign stayed up after the fetch failed");

                    assertNull(loc.getLocalImageURL(), "a failed fetch set an icon");

                    // A LATER PRESS fetches again: the guard ends with the fetch
                    SwingUtilities.invokeLater(press);

                    assertTrue(Settle.until(() -> asked.get() == 2, 10000),
                        "a press after a failed fetch fetched nothing: the"
                        + " crop mark stays dead once a fetch has ended (OB-597)");

                    final JDialog again = await(() -> Questions.titled(title), 20000);

                    if (again != null) Components.run(again::dispose);
                }
                finally
                {
                    letGo.countDown();

                    SettingsWindow.closeIfOpen();
                }
            });
        }
        finally
        {
            letGo.countDown();

            station.stop(0);

            pool.shutdownNow();
        }
    }

    /**
     * A picture that cannot be read, picked with the wrench, is refused by name and leaves the locomotive's icon as it
     * was, in the locomotive and in the database once saved (FR-022). Crop is unticked, the case the guard once missed.
     *
     * MUTATION: take `readPicture` out of `setLocIcon`, and this fails.
     */
    @Test
    public void testAnUnreadablePictureLeavesTheIconAsItWas() throws Exception
    {
        // The locomotive database is saved, so only into a data folder of the run's own
        if (System.getProperty(Util.DATA_DIR_PROPERTY, "").trim().isEmpty())
        {
            throw new SkipException("this saves the locomotive database, and this run has no data folder of"
                + " its own (one.sh and battery.sh give it one)");
        }

        Preferences prefs = TrainControlUI.getPrefs();

        boolean cropWas = prefs.getBoolean(Preference.CROP_ICON.key, false);

        // The save below changes the run's data; the classes after this one in the lane read it
        SavedData found = SavedData.take();

        File folder = Files.createTempDirectory("p6icon").toFile();

        File good = new File(folder, "p6-good.png");
        File unreadable = new File(folder, "p6-unreadable-" + System.nanoTime() + ".png");

        try
        {
            onAWindow((ui, model) ->
            {
                ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", good);

                write(unreadable, "a png in name only");

                // Its own locomotive: the run's database is a copy of the worktree's, which may hold none
                final Locomotive loc = model.newDCCLocomotive("FR-022 unreadable", 8022);

                final String goodUrl = good.toPath().toUri().toString();

                loc.setLocalImageURL(goodUrl);

                MainWindow.set(ui, "activeLoc", loc);

                // CROP UNTICKED, as the chooser opens
                prefs.putBoolean(Preference.CROP_ICON.key, false);

                List<String> said;

                try (Answering answering = Answering.start(message -> null).choosing(unreadable))
                {
                    ui.locIconActions().setLocIcon(loc, null);

                    assertTrue(answering.awaitAsked(1, 10000), "an unreadable picture was taken without a word");

                    said = answering.asked();
                }

                assertEquals(said.get(0), I18n.f("loc.ui.errorPictureCouldNotBeRead",
                    unreadable.getName()), "the refusal does not name the picture");

                Components.drain(4);

                assertEquals(loc.getLocalImageURL(), goodUrl, "an unreadable picture replaced the locomotive's icon");

                model.saveState(false);

                String saved = new String(Files.readAllBytes(new File(Util.dataPath(
                    MarklinControlStation.DATA_FILE_NAME)).toPath()),
                    StandardCharsets.ISO_8859_1);

                assertTrue(saved.contains(good.getName()),
                    "precondition: the saved database does not hold the icon at all");

                assertFalse(saved.contains(unreadable.getName()), "the saved locomotive database names the unreadable"
                    + " picture");
            });
        }
        finally
        {
            prefs.putBoolean(Preference.CROP_ICON.key, cropWas);

            good.delete();
            unreadable.delete();
            folder.delete();

            found.putBack();
        }
    }

    /** What a claim does with its main window and the simulated station behind it. */
    private interface OnTheWindow
    {
        void run(TrainControlUI ui, MarklinControlStation model) throws Exception;
    }

    /** Runs a claim on a main window of its own over a simulated station in a sandbox, all closed after it. */
    private static void onAWindow(OnTheWindow claim) throws Exception
    {
        Display.needed("the window needs a display");

        LayoutSandbox sandbox = null;
        MarklinControlStation model = null;
        TrainControlUI ui = null;

        try
        {
            // OPENED INSIDE THE TRY (OB-111)
            sandbox = LayoutSandbox.open();
            model = TestStation.simulated();
            ui = Components.onTheEventThread(() -> new TrainControlUI());

            SandboxedWindow.wire(ui, model);

            // Start-up's posts land first: they set the active locomotive (the database's first, or none) over a
            // claim's
            Components.drain(4);

            claim.run(ui, model);
        }
        finally
        {
            Teardown.close(sandbox, model, ui);
        }
    }

    private static MarklinLocomotive aLocomotive(MarklinControlStation model, int address, String name)
    {
        return new MarklinLocomotive(model, address, MarklinLocomotive.decoderType.MM2, name);
    }

    /** What the window's picture tools go by: the power as the station last told it. */
    private static void setPower(MarklinControlStation model, boolean on) throws Exception
    {
        Reflect.set(MarklinControlStation.class, model, "powerState", on);
    }

    private static boolean offersACrop(Locomotive loc)
    {
        return Reflect.<Boolean>call(LocomotiveIconActions.class, null, "offersACrop", loc);
    }

    /** A station that counts what it is asked and answers once `held` returns: this picture, or that it has none. */
    private static HttpServer aStation(ExecutorService pool, AtomicInteger asked, Callable<?> held, byte[] picture) throws Exception
    {
        final HttpServer station = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        station.setExecutor(pool);
        station.createContext("/", exchange ->
        {
            asked.incrementAndGet();

            try
            {
                held.call();
            }
            catch (Exception e)
            {
                Thread.currentThread().interrupt();
            }

            exchange.sendResponseHeaders(picture == null ? 404 : 200, picture == null ? -1 : picture.length);
            if (picture != null) exchange.getResponseBody().write(picture);
            exchange.close();
        });
        station.start();

        return station;
    }

    /** The busy sign on screen, or null. */
    private static BusyDialog busySign()
    {
        return Components.onTheEventThread(() -> (BusyDialog) Arrays.stream(Window.getWindows())
            .filter(w -> w instanceof BusyDialog && w.isShowing()).findFirst().orElse(null));
    }

    /** One of the picture's marks, a private icon of `LocomotiveIconActions`. */
    private static Icon mark(String name) throws Exception
    {
        Constructor<?> made = Class.forName(LocomotiveIconActions.class.getName() + "$" + name)
            .getDeclaredConstructor();

        made.setAccessible(true);

        return (Icon) made.newInstance();
    }

    /** What this finds, once it finds something within the time; null when it does not. */
    private static <T> T await(Supplier<T> what, long millis)
    {
        final List<T> found = new ArrayList<>();

        Components.waitFor(() ->
        {
            T now = what.get();

            return now != null && found.add(now);
        }, millis);

        return found.isEmpty() ? null : found.get(0);
    }

    /** A file chooser showing in a window, or null. */
    private static JFileChooser chooserShowing()
    {
        for (Window window : Window.getWindows())
        {
            if (!(window instanceof JDialog) || !window.isShowing()) continue;

            JFileChooser found = Components.inside(((JDialog) window).getContentPane(), JFileChooser.class);

            if (found != null) return found;
        }

        return null;
    }

    /**
     * The wrench looks like a wrench from both ends (MT-591): a handle with an open jaw at each end, so turned half
     * round it is the same drawing.
     *
     * MUTATION: draw a jaw at one end only, and this fails.
     */
    @Test
    public void testTheWrenchHasAJawAtEachEnd() throws Exception
    {
        BufferedImage drawn = Pixels.of(mark("WrenchMark"));

        int w = drawn.getWidth();
        int h = drawn.getHeight();

        int ink = 0;
        int unmatched = 0;

        for (int x = 0; x < w; x++)
        {
            for (int y = 0; y < h; y++)
            {
                boolean here = (drawn.getRGB(x, y) >>> 24) > 100;
                boolean turned = (drawn.getRGB(w - 1 - x, h - 1 - y) >>> 24) > 100;

                if (here) ink++;
                if (here != turned) unmatched++;
            }
        }

        assertTrue(ink > 20, "precondition: the wrench draws almost nothing: " + ink + " pixels");

        assertTrue(unmatched <= ink / 10, "the wrench turned half round is not the same drawing - " + unmatched + " of "
            + ink + " pixels differ - so it has a jaw at one end only, and reads as a wine glass (MT-591)");
    }

    /**
     * Before the station has said, the picture's tools take the power as on only where start-up turned it on (OB-392),
     * whatever the Startup preference says since; once it has said, by what it said.
     *
     * MUTATION: take the model's power as known in `TrainControlUI.powerIsOn`, read the Startup preference there
     * instead of what start-up did, or leave out `powerHeard = true` in `updatePowerState`, and this fails.
     */
    @Test
    public void testTheIconToolsFollowTheStartUpPowerUntilTheStationSays() throws Exception
    {
        onAWindow((ui, model) ->
        {
            MainWindow.set(ui, "activeLoc", aLocomotive(model, 88, "RSA89 start-up"));

            final JRadioButtonMenuItem on = MainWindow.part(ui, "powerOnStartup");
            final JRadioButtonMenuItem unchanged = MainWindow.part(ui, "powerNoChangeStartup");
            final JRadioButtonMenuItem off = MainWindow.part(ui, "powerOffStartup");

            final JRadioButtonMenuItem was = on.isSelected() ? on : off.isSelected() ? off : unchanged;
            final boolean startedOn = MainWindow.<Boolean>part(ui, "poweredOnAtStartUp");

            Callable<Boolean> offered = () ->
            {
                Components.drain(4);

                return Components.onTheEventThread(ui::offersTheIconTools);
            };

            try
            {
                // AS AT START-UP, which left the power alone: the model's default, nothing heard, and the preference
                // changed to Power On since
                setPower(model, true);
                MainWindow.set(ui, "powerHeard", false);
                MainWindow.set(ui, "poweredOnAtStartUp", false);

                Components.run(() -> on.setSelected(true));

                assertTrue(offered.call(), "with start-up leaving the power alone and nothing heard, the picture's"
                    + " tools are hidden as if the power were known to be on, as the preference now says Power On");

                // Start-up that turned it on, the preference changed to leave it alone since
                MainWindow.set(ui, "poweredOnAtStartUp", true);

                Components.run(() -> unchanged.setSelected(true));

                assertFalse(offered.call(), "with start-up turning the power on, the picture's tools are offered,"
                    + " because the preference no longer says Power On");

                // And the station saying the power is on, start-up having left it alone
                MainWindow.set(ui, "poweredOnAtStartUp", false);

                ui.updatePowerState();

                assertFalse(offered.call(), "with the station saying the power is on, the picture's tools are offered");
            }
            finally
            {
                Components.run(() -> was.setSelected(true));

                MainWindow.set(ui, "powerHeard", true);
                MainWindow.set(ui, "poweredOnAtStartUp", startedOn);

                setPower(model, true);
            }
        });
    }

    /**
     * The picture's tools wait for the power to be off (MT-591; Change Icon... is claimed in
     * `testTheFunctionButtonMenu.testChangeIconWaitsForThePowerOff`); over a locomotive, whatever the power, the picture
     * says a right-click opens its menu (FR-281).
     *
     * MUTATION: offer the tools whatever the power, leave the tooltip when `renderActiveLoc` lets the locomotive go, or
     * leave the fit out of its no-picture branch (OB-517), and this fails.
     */
    @Test
    public void testTheIconToolsWaitForThePowerOff() throws Exception
    {
        onAWindow((ui, model) ->
        {
            final JLabel picture = MainWindow.part(ui, "locIcon");

            MainWindow.set(ui, "activeLoc", aLocomotive(model, 87, "MT-591 power"));

            // THE POWER ON, told as the station tells it
            setPower(model, true);

            ui.updatePowerState();

            Components.drain(4);

            final String menu = I18n.t("ui.main.tooltip.locIcon");

            assertFalse(ui.offersTheIconTools(), "the picture's tools are offered while the power is on (MT-591)");
            assertEquals(picture.getToolTipText(), menu, "with the power on the picture does not say it opens the menu");

            // AND OFF
            setPower(model, false);

            ui.updatePowerState();

            Components.drain(4);

            assertTrue(ui.offersTheIconTools(), "the picture's tools are not offered with the power off");
            assertEquals(picture.getToolTipText(), menu, "with the power off the picture does not say it opens the menu");

            // AND THE LOCOMOTIVE LET GO, with nothing left to right-click
            MainWindow.set(ui, "activeLoc", null);

            ui.repaintLoc();

            Components.waitForTheLocRender(ui);

            assertNull(picture.getToolTipText(), "with no locomotive, the picture still says to right-click it");

            // THE POWER TOLD BEFORE A LOCOMOTIVE WITH NO PICTURE IS SHOWN, and after (OB-517): no image load fits it
            Locomotive loc = model.getLocByName(model.getLocList().get(0));

            loc.setImageURL(null);
            loc.setLocalImageURL(null);

            setPower(model, true);

            for (boolean powerFirst : new boolean[] {true, false})
            {
                MainWindow.set(ui, "powerHeard", false);
                MainWindow.set(ui, "activeLoc", null);
                ui.repaintLoc(true, null);
                if (powerFirst) ui.updatePowerState();
                Components.waitForTheLocRender(ui);

                MainWindow.set(ui, "activeLoc", loc);
                ui.repaintLoc(true, null);
                Components.waitForTheLocRender(ui);
                if (!powerFirst) ui.updatePowerState();
                Components.drain(4);

                assertEquals(picture.getToolTipText(), menu,
                    "power told " + (powerFirst ? "before" : "after") + " the locomotive was shown: no tooltip");
            }
        });
    }

    /**
     * The icon chooser Locomotive Settings' wrench opens has a Clear Icon button that clears the locomotive's icon as Clear Local
     * Locomotive Icon does and closes the chooser, and it is disabled over a locomotive with no icon (FR-142).
     *
     * MUTATION: wire the button to nothing (or to `cancelSelection` alone), or leave it enabled over a locomotive with
     * no icon, and this fails.
     */
    @Test
    public void testTheIconChooserCanClearTheIcon() throws Exception
    {
        // A name of its own in the icon folder, which is the real one (see the first claim of this class)
        final File ours = anIconFile("fr142_test_");

        try
        {
            onAWindow((ui, model) ->
            {
                write(ours, "not really a png");

                final String label = I18n.t("loc.ui.menuClearLocalLocomotiveIcon");

                // A LOCOMOTIVE WITH AN ICON OF THIS COMPUTER'S: the button is there, enabled, and clears it
                final MarklinLocomotive iconed = aLocomotive(model, 85, "FR-142 with an icon");

                iconed.setLocalImageURL(ours.toPath().toUri().toString());

                ui.locIconActions().setLocIcon(iconed, null);

                JFileChooser chooser = await(testLocIconCrop::chooserShowing, 10000);

                assertNotNull(chooser, "Set Local Locomotive Icon opened no icon chooser");

                AbstractButton clear = Components.withText(chooser, label);

                assertNotNull(clear, "the icon chooser has no button labelled \"" + label + "\" (FR-142)");

                assertTrue(clear.isEnabled(), "the Clear Icon button is disabled over a locomotive that has an icon");

                Components.run(clear::doClick);

                Components.waitFor(() -> iconed.getLocalImageURL() == null && !ours.exists(), 10000);

                assertNull(iconed.getLocalImageURL(),
                    "the Clear Icon button did not clear the locomotive's icon (FR-142)");

                assertFalse(ours.exists(),
                    "the icon file the locomotive had was left behind, as clearing the icon does not"
                    + " (FR-142)");

                assertNull(await(testLocIconCrop::chooserShowing, 500), "the chooser was still open after Clear Icon");

                // A LOCOMOTIVE WITH NO ICON: nothing to clear, so the button is disabled
                final MarklinLocomotive bare = aLocomotive(model, 86, "FR-142 without an icon");

                ui.locIconActions().setLocIcon(bare, null);

                chooser = await(testLocIconCrop::chooserShowing, 10000);

                assertNotNull(chooser, "Set Local Locomotive Icon opened no chooser over the locomotive with no icon");

                clear = Components.withText(chooser, label);

                assertNotNull(clear, "the icon chooser has no Clear Icon button over a locomotive with no icon");

                assertFalse(clear.isEnabled(),
                    "the Clear Icon button is enabled over a locomotive with no icon to clear");

                Components.run(chooser::cancelSelection);
            });
        }
        finally
        {
            ours.delete();
        }
    }

    /**
     * The revert's arrowhead is a solid head, not two thin barbs (MT-591): the middle of the head is ink.
     *
     * MUTATION: draw no head, and this fails.
     */
    @Test
    public void testTheRevertHasASolidArrowhead() throws Exception
    {
        Icon revert = mark("RevertMark");

        Shape shape = Reflect.call(revert.getClass(), null, "head");

        Rectangle2D bounds = shape.getBounds2D();

        assertTrue(bounds.getWidth() >= 3 && bounds.getHeight() >= 3, "the arrowhead is too small to read as one: "
            + bounds);

        BufferedImage drawn = Pixels.of(revert);

        // THE MIDDLE OF THE HEAD, where two barbs leave a gap and a solid head is ink
        int x = (int) Math.floor(bounds.getCenterX());
        int y = (int) Math.floor(bounds.getCenterY());

        int argb = drawn.getRGB(x, y);

        assertTrue((argb >>> 24) > 200 && ((argb >> 16) & 0xFF) < 120, "the middle of the revert's arrowhead at " + x
            + "," + y + " is not dark ink, so the head is not solid - Adam: \"make the arrow at the end of the circle more"
            + " prominent\": " + Integer.toHexString(argb));
    }

    /**
     * The crop window is owned by the window it is given (MT-703): `crop` asked for the window AROUND its parent, and
     * the main window has none, so the modal crop window opened under an always-on-top main window.
     *
     * MUTATION: ask for the window around a window again, and this fails.
     */
    @Test
    public void testTheCropWindowIsOwnedByTheWindowItIsGiven() throws Exception
    {
        final JFrame frame = Components.onTheEventThread(() -> new JFrame());

        try
        {
            final JPanel inside = new JPanel();

            Components.run(() -> frame.add(inside));

            assertSame(ownerOf(frame), frame, "the crop window given a window is owned by none - the"
                + " window around it, which a window has not - so it opens under an always-on-top main window");

            assertSame(ownerOf(inside), frame, "the crop window given a panel is not owned by the"
                + " panel's window");
        }
        finally
        {
            Components.run(frame::dispose);
        }
    }

    private static Window ownerOf(Component parent)
    {
        return Reflect.call(LocomotiveIconCropDialog.class, null, "ownerOf", parent);
    }
}
