package org.traincontrol.gui.app;

import java.awt.Component;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.traincontrol.gui.TrainControlUI;
import static org.traincontrol.marklin.MarklinControlStation.RAW_VERSION;
import org.traincontrol.util.I18n;
import org.traincontrol.util.SelfUpdate;
import org.traincontrol.util.Util;

/**
 * Help > Download Update (FR-125): the question, the download with its progress on the menu item, and for Download &
 * Update the check, the data backup and the exit the updater takes over from.
 *
 * What the window owns stays there: the refusal (`whyThisUpdateMustWait`) and the exit (`closeNowForTheUpdate`).
 */
public final class UpdateFlow
{
    private final TrainControlUI ui;

    public static String LATEST_VERSION = "";
    public static String LATEST_DOWNLOAD_URL = "";

    // The release download's size and digest, where given, so Download & Update can reject one cut short (FR-125)
    public static long LATEST_DOWNLOAD_SIZE = -1;
    public static String LATEST_DOWNLOAD_DIGEST = null;

    // Download & Update from its question to the exit (FR-125): armed by `closeForTheUpdate`, disarmed whatever the
    // exit does, taken by `WindowClosed`.
    public final SelfUpdate.HandOver updateHandOver = new SelfUpdate.HandOver();

    public enum UpdateChoice
    {
        CANCEL, DOWNLOAD, DOWNLOAD_AND_UPDATE
    }

    public static volatile java.util.function.BiFunction<Object[], Object, Integer> updateQuestionForTests;

    /** Sets `updateQuestionForTests`: the index pressed, -1 for the window closed, null for the real question. */
    public static void updateQuestionForTests(java.util.function.BiFunction<Object[], Object, Integer> hook)
    {
        updateQuestionForTests = hook;
    }

    public UpdateFlow(TrainControlUI ui)
    {
        this.ui = ui;
    }

    /**
     * The update question: Download, Download & Update and Cancel; without a jar to replace (`canInstall` false),
     * Download and Cancel (FR-125).  Download is the default either way: Download & Update closes TrainControl, and a
     * reflex Enter must not do that.
     */
    public static UpdateChoice askAboutTheUpdate(Component parent, String latest, String running, boolean canInstall)
    {
        final String download = I18n.t("ui.update.download");
        final String install = I18n.t("ui.update.downloadAndUpdate");

        final Object[] choices = canInstall
            ? new Object[] {download, install, I18n.t("ui.cancel")}
            : new Object[] {download, I18n.t("ui.cancel")};

        // Download, never Download & Update: the default is what a reflex Enter does
        final Object initial = download;

        final java.util.function.BiFunction<Object[], Object, Integer> hook = updateQuestionForTests;

        final int chose = hook != null ? hook.apply(choices.clone(), initial) : JOptionPane.showOptionDialog(parent,
            I18n.f("ui.update.available", latest, running)
                + (canInstall ? "\n\n" + I18n.t("ui.update.explainInstall") : ""),
            I18n.t("ui.main.downloadUpdate"),
            JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, initial);

        if (chose == 0) return UpdateChoice.DOWNLOAD;

        if (canInstall && chose == 1) return UpdateChoice.DOWNLOAD_AND_UPDATE;

        return UpdateChoice.CANCEL;
    }

    /**
     * Help > Download Update: asks what to do with the new version, then does it (FR-125).  Download & Update is
     * offered only when TrainControl runs from a jar it can replace; otherwise the question offers Download alone.
     */
    public void offerTheUpdate()
    {
        final File jar = SelfUpdate.runningJar(TrainControlUI.class);

        final UpdateChoice chose = askAboutTheUpdate(this.ui, LATEST_VERSION, RAW_VERSION, jar != null);

        if (chose == UpdateChoice.DOWNLOAD) downloadTheUpdate(jar, false);
        else if (chose == UpdateChoice.DOWNLOAD_AND_UPDATE) downloadTheUpdate(jar, true);
    }

    /**
     * Downloads the new version with its progress on the menu item; then Download says where it is, and Download &
     * Update installs it (FR-125).  One Download & Update at a time: a second, while one is under way, is refused
     * rather than stacked.
     *
     * @param jar the running jar, or null
     * @param install whether to update as well
     */
    private void downloadTheUpdate(final File jar, final boolean install)
    {
        if (install)
        {
            if (!this.updateHandOver.begin())
            {
                JOptionPane.showMessageDialog(this.ui, I18n.t("ui.update.alreadyUnderWay"));

                return;
            }

            final String wait = this.ui.whyThisUpdateMustWait();

            if (wait != null)
            {
                this.updateHandOver.end();

                JOptionPane.showMessageDialog(this.ui, wait);

                return;
            }
        }

        // Without this, a second click would skip the in-progress download and report the partial file as complete
        this.ui.downloadUpdateMenuItem().setEnabled(false);
        this.ui.getModel().logf("ui.infoDownloadingUpdate");

        new Thread(() ->
        {
            // Whether the update reached closeForTheUpdate, which ends it itself
            boolean handedOver = false;

            try
            {
                final File f = SelfUpdate.downloadTarget(jar, LATEST_VERSION);

                try
                {
                    // A file of that name that is not the whole release, an earlier download cut short, is fetched
                    // again rather than installed.  Download alone keeps whatever is there.
                    if (install && f.exists()
                        && SelfUpdate.whyNotAWholeJar(f, LATEST_DOWNLOAD_SIZE, LATEST_DOWNLOAD_DIGEST) != null)
                    {
                        Files.delete(f.toPath());
                    }

                    if (!f.exists())
                    {
                        Util.downloadFile(LATEST_DOWNLOAD_URL, f, percent ->
                        {
                            SwingUtilities.invokeLater(() ->
                            {
                                this.ui.downloadUpdateMenuItem().setText(percent < 0
                                    ? I18n.t("ui.infoDownloadingUpdate")
                                    : I18n.f("ui.infoDownloadingUpdatePercent", percent)
                                );
                            });
                        });
                    }
                }
                catch (Exception e)
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        JOptionPane.showMessageDialog(
                            this.ui,
                            I18n.t("ui.errorDownloadingUpdateFile")
                        );
                    });

                    this.ui.getModel().logf("ui.errorDownloadingUpdateFile");

                    if (this.ui.getModel().isDebug()) this.ui.getModel().log(e);

                    return;
                }

                if (install)
                {
                    handedOver = installTheDownload(jar, f);

                    return;
                }

                SwingUtilities.invokeLater(() ->
                {
                    JOptionPane.showMessageDialog(this.ui,
                        I18n.f("ui.infoDownloadedUpdateReplaceExistingJar", f.getAbsolutePath()));

                    this.ui.showFileExplorer(new File(f.getAbsoluteFile().toString()).getParentFile());
                });
            }
            // ANYTHING ELSE, an Error included, is said rather than left to end this thread in silence (FR-125): a
            // download that never reports looks like one still going, and an update that never reports, like one that
            // never started.
            catch (RuntimeException | Error e)
            {
                final String why = String.valueOf(e);

                this.ui.getModel().logf("ui.update.errorFailed", why);

                SwingUtilities.invokeLater(() ->
                    JOptionPane.showMessageDialog(this.ui, I18n.f("ui.update.errorFailed", why)));
            }
            finally
            {
                if (install && !handedOver) this.updateHandOver.end();

                SwingUtilities.invokeLater(() ->
                {
                    this.ui.downloadUpdateMenuItem().setText(I18n.t("ui.main.downloadUpdate"));
                    this.ui.downloadUpdateMenuItem().setEnabled(true);
                });
            }
        }).start();
    }

    /**
     * Download & Update, once the file is here (FR-125): checks it is a whole jar, takes the data backup, then closes
     * TrainControl for the updater.  On the download's worker thread, until the exit, which is the event thread's.
     * Each failure stops here and leaves everything as it was: the old jar is not touched until TrainControl has
     * closed.
     *
     * @param jar the running jar
     * @param download the downloaded file, beside it
     * @return true when the exit was asked for, which then ends the update itself
     */
    private boolean installTheDownload(final File jar, final File download)
    {
        final String broken = SelfUpdate.whyNotAWholeJar(download, LATEST_DOWNLOAD_SIZE, LATEST_DOWNLOAD_DIGEST);

        if (broken != null)
        {
            this.ui.getModel().logf("ui.update.errorNotWhole", broken);

            SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(this.ui, I18n.f("ui.update.errorNotWhole", broken)));

            return false;
        }

        // What it is doing now: the backup takes a while, and the item would otherwise still read "Downloading 100%"
        SwingUtilities.invokeLater(() -> this.ui.downloadUpdateMenuItem().setText(I18n.t("ui.update.backingUp")));

        // The application's own data backup, and the update goes no further without it.  Incomplete counts as failed: a
        // part of a backup is not what makes an update safe to try.  An Error out of it is a failed backup too.
        BackupAction.BackupOutcome backup;

        String why;

        try
        {
            // Just before the backup, so a run stopped during the download is in it too
            final String[] folded = new String[1];

            SwingUtilities.invokeAndWait(() -> folded[0] = BackupAction.foldTheStoppedRun(this.ui));

            backup = this.ui.backupData().after(folded[0]);

            why = backup.isComplete() ? null
                : backup.unsaved.isEmpty() ? I18n.t("ui.main.titleBackupData") : String.join(", ", backup.unsaved);
        }
        catch (InterruptedException | InvocationTargetException | RuntimeException | Error e)
        {
            backup = null;

            why = String.valueOf(e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e);
        }

        if (why != null)
        {
            final String said = why;

            this.ui.getModel().logf("ui.update.errorBackup", said);

            SwingUtilities.invokeLater(() ->
                JOptionPane.showMessageDialog(this.ui, I18n.f("ui.update.errorBackup", said)));

            return false;
        }

        this.ui.getModel().logf("ui.infoBackupCompleteSavedTo", backup.archive.getAbsolutePath());

        SwingUtilities.invokeLater(() -> closeForTheUpdate(jar, download));

        return true;
    }

    /** `TrainControlUI.whenNoModalDialog`'s body. */
    public static boolean whenNoModalDialog(final Runnable then, final java.util.function.BooleanSupplier dialogShowing,
        int pollMs)
    {
        if (!dialogShowing.getAsBoolean())
        {
            then.run();

            return true;
        }

        final Timer later = new Timer(pollMs, null);

        later.addActionListener(e ->
        {
            if (dialogShowing.getAsBoolean()) return;

            later.stop();

            then.run();
        });

        later.start();

        return false;
    }

    /**
     * The last step of Download & Update (FR-125): once no modal dialog is open, leaves through the application's own
     * exit.  The update stays under way while it waits, so a second is still refused.
     *
     * @param jar the running jar
     * @param download the checked download
     */
    private void closeForTheUpdate(final File jar, final File download)
    {
        whenNoModalDialog(() -> this.ui.closeNowForTheUpdate(jar, download), TrainControlUI::aModalDialogIsShowing, 500);
    }
}
