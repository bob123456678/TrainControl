package org.traincontrol.gui.autonomyeditor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.gui.autonomy.AutonomyBanner;
import org.traincontrol.gui.layouteditor.LayoutEditor;

/**
 * The track editor's autonomy mode: the tools wired to their editor, which mounts them and asks them through
 * `LayoutEditor.AutonomyMode`.
 */
final class EditorAutonomyMode
{
    final AutonomyEditorPanel panel;
    private final LayoutEditor.Main parent;
    private final LayoutEditor editor;
    private final LayoutEditor.ModeHost host;

    <W extends AutonomyEditorPanel.Main & LayoutEditor.Main> EditorAutonomyMode(W window, LayoutEditor editor,
        LayoutEditor.ModeHost host, AutonomySession session, String page, String findingFilter)
    {
        this.parent = window;
        this.editor = editor;
        this.host = host;

        panel = new AutonomyEditorPanel(session, page, () ->
        {
            editor.refreshAutonomyAnnotations();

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

        if (session != null)
        {
            session.setRunningLayoutSource(
                () -> parent == null || parent.getModel() == null
                    ? null : parent.getModel().getAutoLayoutIfLoaded());
        }

        // Asked on every use: a load replaces the Layout wholesale.
        panel.setLayoutSource(() -> parent.getModel().getAutoLayoutIfLoaded());

        // A caption is tile art, so the grid is rebuilt, the annotations laid back on top.
        panel.setOnDiagramChanged(() ->
        {
            host.refreshGrid();

            SwingUtilities.invokeLater(() -> editor.refreshAutonomyAnnotations());
        });

        // And the light door (OB-185): only the arrows re-set, no flashing rebuild.
        panel.setOnAnnotationsChanged(() -> editor.refreshAutonomyAnnotations());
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
}
