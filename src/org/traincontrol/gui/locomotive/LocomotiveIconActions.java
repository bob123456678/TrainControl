package org.traincontrol.gui.locomotive;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.widgets.BusyDialog;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.marklin.file.StationPictures;
import org.traincontrol.util.I18n;
import org.traincontrol.util.ImageUtil;
import org.traincontrol.util.Util;

/**
 * Locomotive icons of this computer's: choosing one, cropping it (FR-022), re-cropping it from the picture it was cut
 * from, cropping the Central Station's picture, and deleting the crops nothing points at any more.
 */
public final class LocomotiveIconActions
{
    /** What the icon actions ask of the main window, which is also their dialogs' parent (FR-259). */
    public interface Main extends org.traincontrol.gui.util.FeatureMain
    {
        org.traincontrol.gui.locomotive.LocomotiveSelector getLocSelector();
        void clearLocIcon(Locomotive l);
        void repaintLoc(boolean force, java.util.List<Locomotive> updatedLocs);
        void repaintMappings(java.util.List<Locomotive> forceUpdateLoc, boolean updateIcon);
    }
    private final Main ui;

    /** Whether a Central Station picture is being fetched; a press meanwhile does nothing.  Event thread only. */
    private boolean fetchingAPicture;

    // Width of locomotive images
    public static final Integer LOC_ICON_WIDTH = 296;

    // Max height of locomotive images
    public static final Integer LOC_ICON_HEIGHT = 114;

    /** Names a crop's note (FR-032); not a picture extension, or the note would list as an image. */
    public static final String CROP_SOURCE_SUFFIX = ".source";

    /** Starts a crop note's second line (OB-125); a note with anything else there is ignored. */
    public static final String CROP_VIEW_PREFIX = "view=";

    /** The icon folder's subfolder of Central Station pictures to crop from (FR-104). */
    public static final String CENTRAL_STATION_PICTURES = "central-station";

    /** Whether Locomotive Settings offers the crop mark: any icon but the placeholder (FR-104). */
    public static boolean offersACrop(Locomotive l)
    {
        return l != null && l.getImageURL() != null && !l.getImageURL().isEmpty();
    }

    /** The file a stored image URL names, or null; `new File(url)` would keep the scheme. */
    public static File fileOf(String url)
    {
        if (url == null) return null;

        try
        {
            URI uri = new URI(url);

            if (!"file".equalsIgnoreCase(uri.getScheme())) return null;

            return new File(uri);
        }
        catch (URISyntaxException | IllegalArgumentException notAFileUrl)
        {
            return null;
        }
    }

    public LocomotiveIconActions(Main ui)
    {
        this.ui = ui;
    }

    /**
     * A mark drawn over the picture: each subclass draws it twice, a white underlay (pass 0) then the dark ink (pass 1),
     * so it reads on any photograph.
     */
    public abstract static class Mark implements javax.swing.Icon
    {
        static final int SIZE = 15;

        @Override
        public int getIconWidth()
        {
            return SIZE;
        }

        @Override
        public int getIconHeight()
        {
            return SIZE;
        }

        @Override
        public void paintIcon(Component host, java.awt.Graphics g, int x, int y)
        {
            Graphics2D g2 = (Graphics2D) g.create();

            // Drawn where the coordinates say, so the wrench's two ends come out alike
            if (pure()) ImageUtil.smooth(g2);
            else ImageUtil.antialias(g2);

            for (int pass = 0; pass < 2; pass++)
            {
                g2.setColor(pass == 0 ? new Color(255, 255, 255, 200) : new Color(51, 51, 51));
                g2.setStroke(new BasicStroke(pass == 0 ? 3.4f : 1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

                draw(g2, x, y, pass);
            }

            g2.dispose();
        }

        /** Whether strokes are pure; the crop mark's are not. */
        boolean pure()
        {
            return true;
        }

        abstract void draw(Graphics2D g2, int x, int y, int pass);
    }

    /**
     * The revert, drawn as the wrench is: a circular arrow, most of a ring with a solid head where it ends, wider than
     * the ring is thick and pointing the way the ring runs, so it reads as an arrow (MT-591).
     */
    static final class RevertMark extends Mark
    {
        @Override
        void draw(Graphics2D g2, int x, int y, int pass)
        {
            double middle = SIZE / 2.0;
            double radius = 4.5;

            // The ring, open at the top right, turning anticlockwise
            g2.draw(new Arc2D.Double(x + middle - radius, y + middle - radius, radius * 2, radius * 2,
                60, 270, Arc2D.OPEN));

            // THE HEAD: its outline in the underlay's pass, so it reads on any picture, and filled in the ink's
            Shape head = java.awt.geom.AffineTransform.getTranslateInstance(x, y).createTransformedShape(head());

            if (pass == 0) g2.draw(head);
            else g2.fill(head);
        }

        /**
         * The solid head at the end of the ring, in the icon's own coordinates: a triangle whose base straddles the
         * ring's end and whose tip points the way the ring runs there.
         */
        static Shape head()
        {
            double middle = SIZE / 2.0;
            double radius = 4.5;

            double endX = middle + radius * Math.cos(Math.toRadians(330));
            double endY = middle - radius * Math.sin(Math.toRadians(330));

            // The way the ring runs at its end, and across it
            double runX = Math.sin(Math.toRadians(330)) * -1;
            double runY = Math.cos(Math.toRadians(330)) * -1;
            double acrossX = -runY;
            double acrossY = runX;

            double reach = 3.4;
            double half = 2.6;

            Path2D.Double head = new Path2D.Double();

            head.moveTo(endX + runX * reach, endY + runY * reach);
            head.lineTo(endX + acrossX * half, endY + acrossY * half);
            head.lineTo(endX - acrossX * half, endY - acrossY * half);
            head.closePath();

            return head;
        }
    }

    /**
     * The wrench itself, drawn rather than loaded: a handle corner to corner with an open jaw at each end, dark over a
     * white underlay so it reads on any photograph (MT-591).  Turned half round about the middle of the square, hence
     * the half-pixel coordinates.
     */
    public static final class WrenchMark extends Mark
    {
        @Override
        void draw(Graphics2D g2, int x, int y, int pass)
        {
            double middle = SIZE / 2.0;
            double reach = 4.0;
            double jaw = 2.6;

            // The handle, between the two jaws
            g2.draw(new java.awt.geom.Line2D.Double(x + middle - reach + jaw * 0.7, y + middle + reach - jaw * 0.7,
                x + middle + reach - jaw * 0.7, y + middle - reach + jaw * 0.7));

            // The jaws: a ring at each end, open away from the handle - top right, and bottom left
            g2.draw(new Arc2D.Double(x + middle + reach - jaw, y + middle - reach - jaw, jaw * 2,
                jaw * 2, 95, 260, Arc2D.OPEN));

            g2.draw(new Arc2D.Double(x + middle - reach - jaw, y + middle + reach - jaw, jaw * 2,
                jaw * 2, 275, 260, Arc2D.OPEN));
        }
    }

    /**
     * The crop mark itself, drawn rather than loaded: two overlapping right angles in eleven pixels of two lines, a
     * white line laid under the dark one so it reads on any photograph.
     */
    static final class CropMark extends Mark
    {
        private static final int INSET = 4;

        @Override
        boolean pure()
        {
            return false;
        }

        @Override
        void draw(Graphics2D g2, int x, int y, int pass)
        {
            int near = INSET;
            int far = SIZE - INSET;

            // The top-left angle, and the bottom-right one, each overshooting the other's corner -
            // which is what makes the pair read as crop marks rather than as a box.
            g2.drawLine(x + near, y + 1, x + near, y + far);
            g2.drawLine(x + 1, y + near, x + far, y + near);

            g2.drawLine(x + far, y + near, x + far, y + SIZE - 1);
            g2.drawLine(x + near, y + far, x + SIZE - 1, y + far);
        }
    }

    /** Lets the user choose a local picture for a locomotive. */
    public void setLocIcon(Locomotive l, MouseEvent evt)
    {
        Component source = evt != null ? (Component) evt.getSource() : this.ui.frame();
        
        SwingUtilities.invokeLater(() -> 
        {
            String currentPath = null;

            if (l.getLocalImageURL() != null)
            {
                // Through a URI, because that is what the value IS: `new File(String)` on a "file:/..." URI never
                // exists.  Not opened in tc_loc_icons, where a cropped icon lives: the chooser starts where the current
                // icon is only when that is somewhere else.
                File currentIcon = fileOf(l.getLocalImageURL());

                if (currentIcon != null && currentIcon.exists()
                    && !Util.isLocIconFile(l.getLocalImageURL()))
                {
                    currentPath = currentIcon.getParent();
                }

                this.ui.getModel().logf(
                    "loc.ui.infoCurrentIconForLocomotiveIsUrl",
                    l.getName(),
                    l.getLocalImageURL()
                );
            }
            
            JFileChooser fc = new QuickFileChooser(
                currentPath != null ? currentPath : Preference.LAST_USED_ICON_FOLDER.text()
            );

            fc.setFileSelectionMode(JFileChooser.FILES_ONLY);
            fc.setFileFilter(QuickFileChooser.imageFilter());

            fc.setAcceptAllFileFilterUsed(false);

            // FR-022.  The offer lives in the chooser, beside the files, where the user decides whether the whole
            // picture will fit.
            final JCheckBox crop = new JCheckBox(I18n.t("loc.ui.cropCheckbox"),
                Preference.CROP_ICON.flag());

            crop.setToolTipText(I18n.t("loc.ui.tooltip.cropCheckbox"));

            // SOUTH, under the file name: the chooser's CENTER is the whole browser, and a bare `fc.add(row)` replaced it
            JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            row.setBorder(BorderFactory.createEmptyBorder(0, 2, 4, 2));
            row.add(crop);

            // Clear Icon (FR-142): the menu's own clear, then the chooser closes with nothing chosen.  Disabled, not
            // hidden, when there is no icon of this computer's to clear.
            final JButton clear = new JButton(I18n.t("loc.ui.menuClearLocalLocomotiveIcon"));

            clear.setFont(new Font("Segoe UI", Font.BOLD, 12));
            clear.setEnabled(l.getLocalImageURL() != null);
            clear.addActionListener(event ->
            {
                this.ui.clearLocIcon(l);
                fc.cancelSelection();
            });

            row.add(javax.swing.Box.createHorizontalStrut(16));
            row.add(clear);

            fc.add(row, java.awt.BorderLayout.SOUTH);

            int i = fc.showOpenDialog(source);

            if (i == JFileChooser.APPROVE_OPTION)
            {
                File f = fc.getSelectedFile();

                Preference.node().putBoolean(Preference.CROP_ICON.key, crop.isSelected());

                // The file the user picked, unless cropping produced a file of our own.  Assigned before the crop is
                // attempted so every way the crop can fail falls back to it.
                String chosenURL = Paths.get(f.getAbsolutePath()).toUri().toString();

                // Readable at all, whether or not it is going to be cropped: the guard must not live inside the branch
                // below, or an unticked Crop with a CMYK JPEG points the locomotive at a file that renders as nothing
                // and deletes the crop it had.
                if (!pictureCanBeRead(f, source)) return;

                if (crop.isSelected())
                {
                    // Cancel is not a failure: cropLocIcon returns null for both "the user pressed Cancel" and "the
                    // picture could not be read".  Two answers, not one.
                    boolean[] cancelled = {false, false};

                    String cropped = cropLocIcon(source, l, f, cancelled, null);

                    // Nothing is assigned and nothing is deleted: the locomotive keeps the icon it had.
                    if (cancelled[0]) return;

                    // Nor when the picture could not be read at all: the fallback below is right when only the crop
                    // failed; here it would point the locomotive at a file that renders as nothing.  `recropLocIcon`
                    // refuses this case too.
                    if (cancelled[1]) return;

                    if (cropped != null) chosenURL = cropped;
                }

                // The crop this icon is replacing, if it was one of ours.  Read before the assignment and deleted after
                // it, so a failure in between cannot leave the locomotive pointing at a removed file.
                String superseded = l.getLocalImageURL();

                l.setLocalImageURL(chosenURL);
                Preference.node().put(Preference.LAST_USED_ICON_FOLDER.key, f.getParent());

                if (!chosenURL.equals(superseded) && Util.isLocIconFile(superseded)) deleteLocIconFile(superseded);

                this.ui.repaintLoc(true, null);
                this.ui.repaintMappings(Collections.singletonList(l), true);
                this.ui.getLocSelector().refreshLocSelectorList();
            }
        });
    }

    /**
     * Whether a picture the user picked can actually be displayed, complaining if it cannot.  The file chooser filters
     * on the NAME, so a `.png` that is really something else, a CMYK JPEG or a cloud-backed file not on this machine
     * get past it.  Asked before anything is assigned or deleted, because deleting the crop being replaced cannot be
     * undone.
     *
     * @param chosen the picture the user picked, opened for reading and nothing else
     * @param parent the component to complain on
     * @return whether it read as an image
     */
    private boolean pictureCanBeRead(File chosen, Component parent)
    {
        try
        {
            // ImageIO answers null rather than throwing for a file no reader claims, so both.
            if (ImageIO.read(chosen) != null) return true;
        }
        catch (IOException | RuntimeException failed)
        {
            this.ui.getModel().log(failed);
        }

        this.ui.getModel().logf("ui.errorFailedToLoadImage", chosen.getAbsolutePath());

        JOptionPane.showMessageDialog(parent,
            I18n.f("loc.ui.errorPictureCouldNotBeRead", chosen.getName()));

        return false;
    }

    /**
     * The array the crop dialog opens on and writes what the user settled on back into: SIX NUMBERS, the last the
     * crop's width in the photograph's own pixels (OB-257).  An older note's five are copied in; NaN where nothing was
     * held.
     */
    private static double[] viewToOpenOn(double[] opening)
    {
        double[] view = { Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN };

        if (opening != null) System.arraycopy(opening, 0, view, 0, Math.min(opening.length, view.length));

        return view;
    }

    /**
     * Runs the crop dialog over a picture the user has just picked, and stores what comes back as a locomotive icon of
     * our own (FR-022).  The user's file is opened for READING only; the crop goes in the application's own folder, as
     * PNG regardless of the source, since JPEG would flatten the transparency to black.  A canceled dialog sets
     * `cancelled` and is NOT a failure.
     */
    private String cropLocIcon(Component parent, Locomotive l, File chosen, boolean[] cancelled,
        double[] opening)
    {
        // One array, in and out: what to open on, and afterwards what the user settled on (OB-125); allocated here when
        // the caller has nothing to open on.
        double[] view = viewToOpenOn(opening);

        BufferedImage picture;

        try
        {
            picture = ImageIO.read(chosen);
        }
        catch (IOException | RuntimeException e)
        {
            this.ui.getModel().log(e);
            picture = null;
        }

        if (picture == null)
        {
            // ImageIO returns null rather than throwing for a file no reader claims, e.g. a .png that is really
            // something else.
            this.ui.getModel().logf("ui.errorFailedToLoadImage", chosen.getAbsolutePath());

            // And said out loud, because the caller must not fall back to this file: falling back is right when only
            // the crop failed.
            if (cancelled != null) cancelled[1] = true;

            JOptionPane.showMessageDialog(parent,
                I18n.f("loc.ui.errorPictureCouldNotBeRead", chosen.getName()));

            return null;
        }

        BufferedImage cropped = LocomotiveIconCropDialog.crop(parent, picture, LOC_ICON_WIDTH,
            LOC_ICON_HEIGHT, view);

        // The dialog returns null only when the user said no (Cancel, Escape, or the close box), unlike the failures
        // above, which DO fall back to the picked file.
        if (cropped == null)
        {
            if (cancelled != null) cancelled[0] = true;

            return null;
        }

        // A fresh name every time: getLocImage caches by URL, so a reused name would show the OLD crop until restart.
        // The caller deletes the superseded file.
        String name = Util.sanitizeFilename(l.getName()) + "_" + System.currentTimeMillis() + ".png";

        File target = Util.getLocIconFile(name);

        if (target == null)
        {
            this.ui.getModel().logf("loc.ui.errorCropCouldNotBeSaved", Util.LOC_ICON_FOLDER);

            return null;
        }

        try
        {
            // The RETURN VALUE, which ImageIO answers false with when no writer claims the format: ignored, a
            // zero-byte file would be moved into place and the crop it replaced deleted.
            Util.writeAtomically(target, out ->
            {
                if (!ImageIO.write(cropped, "png", out))
                {
                    throw new IOException("no writer claimed PNG for " + target.getAbsolutePath());
                }
            });
        }
        catch (IOException | RuntimeException e)
        {
            this.ui.getModel().logf("loc.ui.errorCropCouldNotBeSaved", target.getAbsolutePath());
            this.ui.getModel().log(e);

            return null;
        }

        // Not when the picture cropped was itself one of our crops: a crop with no note re-crops from the crop itself,
        // and a note would name a crop the caller deletes; no note beats a wrong one.
        if (!Util.isLocIconFile(chosen.toPath().toUri().toString())) rememberCropSource(target, chosen, view);

        return target.toPath().toUri().toString();
    }

    /** Notes a crop's source picture. */
    public void rememberCropSource(File crop, File source)
    {
        rememberCropSource(crop, source, null);
    }

    /** Also notes the view the crop was taken at (OB-125); null notes only the source. */
    public void rememberCropSource(File crop, File source, double[] view)
    {
        final String body = source.getAbsolutePath()
            + (LocomotiveIconCropDialog.CropPanel.viewIsUsable(view)
                ? "\n" + CROP_VIEW_PREFIX + view[0] + "," + view[1] + "," + view[2] + ","
                    + view[3] + "," + view[4]
                    + (view.length >= 6 && view[5] > 0 && !Double.isInfinite(view[5]) ? "," + view[5] : "")
                : "");

        try
        {
            Util.writeAtomically(new File(crop.getAbsolutePath() + CROP_SOURCE_SUFFIX),
                out -> out.write(body.getBytes(StandardCharsets.UTF_8)));
        }
        catch (IOException | RuntimeException e)
        {
            // Untidy, not broken.  Re-cropping will use the crop itself.
        }
    }

    /** A crop's noted view, or null. */
    public double[] cropViewOf(String url)
    {
        String line = cropNoteLine(url, CROP_VIEW_PREFIX);

        if (line == null) return null;

        String[] parts = line.split(",");

        // FIVE, as notes were written before OB-257, or SIX with the crop's width in the photograph
        if (parts.length != 5 && parts.length != 6) return null;

        double[] view = new double[parts.length];

        try
        {
            for (int i = 0; i < parts.length; i++) view[i] = Double.parseDouble(parts[i].trim());
        }
        catch (NumberFormatException notANumber)
        {
            return null;
        }

        return LocomotiveIconCropDialog.CropPanel.viewIsUsable(view) ? view : null;
    }

    /**
     * A line of a crop's note that begins with a given prefix, with the prefix taken off.
     *
     * @param url the icon currently set on the locomotive
     * @param prefix what the line starts with
     * @return the rest of that line, or null when there is no note or no such line
     */
    private String cropNoteLine(String url, String prefix)
    {
        if (!Util.isLocIconFile(url)) return null;

        File crop = fileOf(url);

        if (crop == null) return null;

        File note = new File(crop.getAbsolutePath() + CROP_SOURCE_SUFFIX);

        if (!note.exists()) return null;

        try
        {
            for (String line : new String(Files.readAllBytes(note.toPath()),
                StandardCharsets.UTF_8).split("\n"))
            {
                if (line.trim().startsWith(prefix)) return line.trim().substring(prefix.length());
            }
        }
        catch (IOException | RuntimeException unreadable)
        {
            return null;
        }

        return null;
    }

    /** A crop's noted source picture, or null. */
    public File cropSourceOf(String url)
    {
        File note = cropSourceNoteOf(url);

        // The photograph may have been moved, renamed or deleted since: it is the user's file.
        return note != null && note.isFile() ? note : null;
    }

    /**
     * What a crop's note SAYS, whether or not the file it names is there right now: `cropSourceOf` answers null for
     * both "no note" and "the note names a photograph I cannot see at the moment" (an unplugged drive, a OneDrive
     * folder not yet online); a re-crop must keep the two apart, or it throws away the only record of where the
     * photograph was.
     *
     * @param url the icon currently set on the locomotive
     * @return the file the note names, existing or not, or null when there is no note to read
     */
    private File cropSourceNoteOf(String url)
    {
        if (!Util.isLocIconFile(url)) return null;

        File crop = fileOf(url);

        if (crop == null) return null;

        File note = new File(crop.getAbsolutePath() + CROP_SOURCE_SUFFIX);

        if (!note.exists()) return null;

        try
        {
            // The first line: a note may carry a view on a second one (OB-125), and trimming the whole file would hand
            // back both as a filename.
            String body = new String(Files.readAllBytes(note.toPath()), StandardCharsets.UTF_8);

            String path = body.split("\n")[0].trim();

            return path.isEmpty() ? null : new File(path);
        }
        catch (IOException | RuntimeException e)
        {
            return null;
        }
    }

    /** Re-crops a locomotive's icon from its source. */
    public void recropLocIcon(Locomotive l, Component parent)
    {
        SwingUtilities.invokeLater(() ->
        {
            // THE CENTRAL STATION'S PICTURE, where there is none of this computer's (FR-104)
            if (l != null && l.getLocalImageURL() == null && offersACrop(l))
            {
                cropTheCentralStationPicture(l, parent);

                return;
            }

            if (l == null || l.getLocalImageURL() == null) return;

            File source = cropSourceOf(l.getLocalImageURL());

            boolean fromOriginal = source != null;

            // What the note SAID, kept even when the file it names is not there today: cropping the crop must not
            // forget where the photograph was, so the icon is still pannable when the drive comes back.
            File remembered = fromOriginal ? null : cropSourceNoteOf(l.getLocalImageURL());

            if (source == null) source = fileOf(l.getLocalImageURL());

            if (source == null || !source.isFile())
            {
                this.ui.getModel().logf("ui.errorFailedToLoadImage", String.valueOf(l.getLocalImageURL()));

                return;
            }

            // Two slots, as the other call site: `cancelled[1]` must be in bounds for the next reader.
            boolean[] cancelled = {false, false};

            // Only when working from the photograph the view was measured over (OB-125): the fallback crops the crop
            // itself, where these coordinates describe a different picture.
            String cropped = cropLocIcon(parent, l, source, cancelled,
                fromOriginal ? cropViewOf(l.getLocalImageURL()) : null);

            if (cancelled[0] || cropped == null) return;

            String superseded = l.getLocalImageURL();

            l.setLocalImageURL(cropped);

            // The old note wins over the one just written, which names the crop this was cut from rather than the
            // photograph behind it.  No view goes with it: it would open the next re-crop of the original at
            // coordinates measured on something else (OB-125).
            if (remembered != null)
            {
                File fresh = fileOf(cropped);

                if (fresh != null) rememberCropSource(fresh, remembered);
            }

            if (!cropped.equals(superseded) && Util.isLocIconFile(superseded)) deleteLocIconFile(superseded);

            // Told, because the difference is invisible: re-cropping a crop cannot pan back out to anything the
            // previous crop threw away.  The message does not claim to know WHY there was no original.
            this.ui.getModel().logf(fromOriginal ? "loc.ui.infoRecroppedFromOriginal"
                : "loc.ui.infoRecroppedFromCrop", l.getName());

            this.ui.repaintLoc(true, null);
            this.ui.repaintMappings(Collections.singletonList(l), true);
            this.ui.getLocSelector().refreshLocSelectorList();
        });
    }

    /**
     * Crops a locomotive's Central Station picture into an icon of this computer's (FR-104).  The picture is fetched
     * beside the busy sign, one fetch at a time (OB-597), which its Cancel or closing `parent` gives up, and kept outside
     * the crops proper (`Util.isLocIconFile`), so replacing a crop does not delete it.
     */
    private void cropTheCentralStationPicture(Locomotive l, Component parent)
    {
        final String url = l.getImageURL();
        final File[] kept = {null};
        final Locomotive shown = parent instanceof LocomotiveSettingsWindow
            ? ((LocomotiveSettingsWindow) parent).getLocomotive() : null;

        if (fetchingAPicture) return;
        fetchingAPicture = true;

        final FutureTask<BufferedImage> picture = new FutureTask<>(() -> StationPictures.read(url));

        BusyDialog.runBeside(LocomotiveIconCropDialog.ownerOf(parent), I18n.t("ui.busySyncingWithCS"),
            () -> picture.cancel(false), () -> !picture.isDone(),
            () -> kept[0] = keepTheCentralStationPicture(l, picture), () ->
            {
                fetchingAPicture = false;

                if (picture.isCancelled()) return;

                // Locomotive Settings has gone on to another locomotive, or closed
                if (shown != null && ((LocomotiveSettingsWindow) parent).getLocomotive() != shown) return;

                if (kept[0] == null)
                {
                    this.ui.getModel().logf("ui.errorFailedToLoadImage", String.valueOf(url));
                    JOptionPane.showMessageDialog(parent, I18n.t("loc.ui.errorStationPictureUnread"),
                        I18n.t("loc.ui.cropTitle"), JOptionPane.ERROR_MESSAGE);

                    return;
                }

                // STILL THE STATION'S: an icon of this computer's set while the picture was fetched is not replaced
                if (l.getLocalImageURL() != null) return;

                // Two slots, as the other call sites
                boolean[] cancelled = {false, false};

                String cropped = cropLocIcon(parent, l, kept[0], cancelled, null);

                if (cancelled[0] || cropped == null) return;

                l.setLocalImageURL(cropped);

                this.ui.getModel().logf("loc.ui.infoCroppedFromCentralStation", l.getName());

                this.ui.repaintLoc(true, null);
                this.ui.repaintMappings(Collections.singletonList(l), true);
                this.ui.getLocSelector().refreshLocSelectorList();
            });
    }

    /**
     * The Central Station's picture of a locomotive, written into the icon folder's own folder for them (FR-104), or
     * null where it could not be read or written, which is logged, or was given up.
     */
    private File keepTheCentralStationPicture(Locomotive l, FutureTask<BufferedImage> read)
    {
        // On a thread of its own, as a read that waits for the station cannot be stopped, only left
        Thread reading = new Thread(read, "Central Station picture");
        reading.setDaemon(true);
        reading.start();

        try
        {
            BufferedImage picture = read.get();

            if (picture == null) return null;

            File folder = new File(Util.locIconFolder(), CENTRAL_STATION_PICTURES);

            if (!folder.isDirectory() && !folder.mkdirs()) return null;

            File target = new File(folder, Util.sanitizeFilename(l.getName()) + ".png");

            // PNG, and the return value asked, for the reasons `cropLocIcon` gives
            Util.writeAtomically(target, out ->
            {
                if (!ImageIO.write(picture, "png", out))
                {
                    throw new IOException("no writer claimed PNG for " + target.getAbsolutePath());
                }
            });

            return target;
        }
        catch (CancellationException givenUp)
        {
            return null;
        }
        catch (IOException | ExecutionException | InterruptedException | RuntimeException e)
        {
            this.ui.getModel().log(e);

            return null;
        }
    }

    /**
     * Removes a cropped icon file that nothing points at any more.  Only ever called for a URL {@link
     * Util#isLocIconFile} has vouched for, so it cannot reach the user's own pictures.  Failure is ignored on purpose:
     * telling the user about a stale file mid-way through setting an icon that worked would be worse.
     *
     * @param url the URL of the file to remove
     */
    public void deleteLocIconFile(String url)
    {
        try
        {
            File file = new File(new java.net.URI(url));

            // The note about where it came from goes with it (FR-032), or nothing would ever remove it.
            new File(file.getAbsolutePath() + CROP_SOURCE_SUFFIX).delete();

            file.delete();
        }
        catch (URISyntaxException | RuntimeException e)
        {
            // Nothing worth saying; RuntimeException covers the IllegalArgumentException a URL that is not a file URL
            // produces.
        }
    }
}
