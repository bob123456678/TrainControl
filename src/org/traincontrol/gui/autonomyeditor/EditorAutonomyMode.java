package org.traincontrol.gui.autonomyeditor;

import java.awt.Container;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.util.I18n;

/**
 * The track editor's autonomy mode: the tools wired to their editor, and what a click, the pointer and a resize do
 * there.  The editor mounts the tools and asks them through `LayoutEditor.AutonomyMode`.
 */
final class EditorAutonomyMode
{
    /** The findings list's rows where the window has room, and where it is short (OB-399). */
    private static final int FINDINGS_ROWS_TALL = 7;
    private static final int FINDINGS_ROWS_SHORT = 5;

    final AutonomyEditorPanel panel;
    private final LayoutEditor.Main parent;
    private final LayoutEditor editor;
    private final LayoutEditor.ModeHost host;

    <W extends AutonomyEditorPanel.Main & LayoutEditor.Main> EditorAutonomyMode(W window,
        LayoutEditor editor, LayoutEditor.ModeHost host, AutonomySession session, String page,
        String findingFilter)
    {
        this.parent = window;
        this.editor = editor;
        this.host = host;

        panel = new AutonomyEditorPanel(session, page, () ->
        {
            host.refreshAutonomyAnnotations();

            // The main window draws the same setup and must be told of each edit.
            parent.refreshStaticAutonomyLayer();
        });

        panel.setMainWindow(window);
        panel.setBanner(new AutonomyBanner());

        // The filter box's text stays across a page change (FR-073).
        panel.setFindingFilter(findingFilter);

        // Where the railway is, so the arrived-from menu and `setFacingAndMove` work here as on the track diagram; the
        // panel needs it for Why Not Moving?, a question the setup cannot answer.
        panel.setRunningLayoutSource(
            () -> parent == null || parent.getModel() == null
                ? null : parent.getModel().getAutoLayoutIfLoaded());

        // Asked on every use: a load replaces the Layout wholesale.
        panel.setLayoutSource(() -> parent.getModel().getAutoLayoutIfLoaded());

        // A caption is tile art, so the grid is rebuilt, the annotations laid back on top.
        panel.setOnDiagramChanged(() ->
        {
            host.refreshGrid();

            SwingUtilities.invokeLater(() -> host.refreshAutonomyAnnotations());
        });

        // And the light door (OB-185): only the arrows re-set, no flashing rebuild.
        panel.setOnAnnotationsChanged(() -> host.refreshAutonomyAnnotations());
        panel.setOnShowAboveTheNotice(host::showAboveTheNotice);
        panel.setOnReveal(new Consumer<
            TileGraph.TileKey>()
        {
            @Override
            public void accept(TileGraph.TileKey tile)
            {
                editor.reveal(tile);
            }
        });

        // A finding on another page: close and reopen there; every edit is already in the shared session.
        panel.setOnJumpToPage(new Consumer<
            TileGraph.TileKey>()
        {
            @Override
            public void accept(TileGraph.TileKey tile)
            {
                host.reopenInAutonomyEditor(() -> parent.openAutonomyEditor(tile));
            }
        });

        // And the finding's other squares, outlined there as here; it asks first, as a link does
        panel.setOnJumpToNotice((at, named) ->
        {
            if (!host.settleUnsavedWork()) return;

            host.reopenInAutonomyEditor(() -> parent.openAutonomyEditor(at, named));
        });

        // A link's other end: the same close-and-reopen, but it asks first, as the user chose to leave.
        panel.setOnJumpToLink(new Consumer<
            TileGraph.TileKey>()
        {
            @Override
            public void accept(TileGraph.TileKey tile)
            {
                editor.jumpToSquare(tile);
            }
        });

        panel.setLocomotiveNames(new java.util.function.Supplier<List<String>>()
        {
            @Override
            public List<String> get()
            {
                return parent.getModel() == null ? new ArrayList<String>() : parent.getModel().getLocList();
            }
        });
    }

    /**
     * The station on a square, from the session, for the autonomy editor's tooltip; null for no tooltip.
     * @param label the square under the pointer
     * @return the station's name, or null
     */
    private String stationNameOn(LayoutLabel label)
    {
        if (label == null || this.parent == null) return null;

        TileGraph.TileKey square = host.squareOf(label);

        // The palette.
        if (square == null) return null;

        return this.parent.autonomyStationNameAt(square);
    }

    /**
     * What the square under the pointer says in autonomy mode: its station, and a hand with one short line where a
     * click changes directions, by the panel's own rule (FR-112).
     * @param label the square under the pointer
     */
    void showWhatAClickDoes(LayoutLabel label)
    {
        String name = stationNameOn(label);

        TileGraph.TileKey square = host.squareOf(label);

        boolean turns = square != null && panel.clickChangesDirections(square);

        label.setCursor(turns ? HandPointer.cursor() : null);

        // The line only until a square has been clicked (MT-697); the hand stays
        String says = turns && !host.squareClicked() ? I18n.t("autosetup.ui.tooltipClickToChangeDirections") : null;

        label.setToolTipText(name == null ? says : says == null ? name
            : "<html>" + escaped(name) + "<br>" + escaped(says) + "</html>");
    }

    /** Text as HTML shows it literally. */
    private static String escaped(String text)
    {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** A click in autonomy mode configures the track: the right button opens the square's menu. */
    void receiveClick(MouseEvent e, LayoutLabel label)
    {
        // A train clicked is its station (OB-354)
        LayoutLabel train = SwingUtilities.isRightMouseButton(e) ? null : editor.trainClicked(e);

        TileGraph.TileKey tile = host.squareOf(train != null ? train : label);

        if (tile == null) return;

        // Right-click opens the menu and must not run the tool too.
        if (SwingUtilities.isRightMouseButton(e))
        {
            panel.tileRightClicked(tile, host.componentAt(tile),
                label, e.getX(), e.getY());
        }
        else
        {
            // Any square clicked (MT-697)
            host.clickedASquare();

            panel.tileClicked(tile, host.componentAt(tile), e.isShiftDown());
        }
    }

    /**
     * Shows the findings at 7 rows, or 5 when the content is under its minimum height plus the two rows' worth: the
     * diagram never has less room at 7 rows than at the smallest window with 5.  Asked again at every resize.
     */
    void sizeTheFindings()
    {
        Container content = editor.getContentPane();

        int tall = content.getMinimumSize().height
            + (FINDINGS_ROWS_TALL - FINDINGS_ROWS_SHORT) * panel.getFindingRowHeight();

        panel.setFindingRows(content.getHeight() >= tall ? FINDINGS_ROWS_TALL : FINDINGS_ROWS_SHORT);
    }
}
