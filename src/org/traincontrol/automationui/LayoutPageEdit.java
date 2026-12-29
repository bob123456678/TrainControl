package org.traincontrol.automationui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.Util;

/**
 * Renaming, duplicating and blanking a layout page, as one operation that can be run without a window.
 *
 * This owns the sequence (what happens once the answer is yes); the window still owns the refusals and dialogs.  A test
 * must run this same function rather than supply its own order (MT-135).
 */
public class LayoutPageEdit
{
    /** Not instantiable: this is a sequence, not a thing. */
    private LayoutPageEdit()
    {
    }

    /**
     * The floor `writeLayoutIndex` must not issue a fresh page id at or below.  The index hands a retired id out
     * again after one write: harmless for a DELETED page, not for a page whose FILE was merely absent, whose settings
     * are still in the setup under its old number.  The setup remembers, so it is asked; zero when there is no session.
     *
     * @return the highest page id the autonomy setup has ever recorded, or 0
     */
    public static int pageIdFloor(AutonomySession session)
    {
        try
        {
            return session == null ? 0 : session.getStore().pages().highestPageIdSeen();
        }
        catch (RuntimeException e)
        {
            // A floor is a safety margin; failing to work one out must not stop the index being written.
            return 0;
        }
    }

    /**
     * The page whose file a page of this name would be written to, other than `except`, or null.  A page lives in
     * `sanitizeFilename(name) + ".cs2"`, and names differing only in case or in a character a file name cannot hold
     * come to one file, so every door that names a page asks this.
     *
     * @param except the page being renamed, which may keep its own file under another case, or null
     * @return the other page already using that file, or null
     */
    public static String pageUsingTheFileOf(List<String> layoutList, String name, String except)
    {
        if (layoutList == null || name == null) return null;

        String wanted = Util.sanitizeFilename(name);

        for (String page : layoutList)
        {
            if (page == null || page.equals(except)) continue;

            if (Util.sanitizeFilename(page).equalsIgnoreCase(wanted)) return page;
        }

        return null;
    }

    /**
     * The first of New Page 1, New Page 2 and on, in the user's language, that no page has and whose file no page uses
     * (`pageUsingTheFileOf`): Add Blank Page's suggested name.  Plain letters, as the name box keeps only those
     * (`TrainControlUI.validateLayoutName`).
     */
    public static String unusedNewPageName(List<String> layoutList)
    {
        for (int x = 1; ; x++)
        {
            String name = org.traincontrol.util.I18n.f("layout.ui.newPageName", x);

            if (pageUsingTheFileOf(layoutList, name, null) == null) return name;
        }
    }

    /**
     * Renames, duplicates or blanks a page, carrying its id and its autonomy setup with it.  The caller has already
     * decided that this may happen (no editor open, no trains running, the layout local, the new name not taken).
     *
     * Handed the pages rather than asked for them: `saveChanges` writes where the DIAGRAM came from, not where the
     * path points, so taking the list and the diagram makes a mismatch unrepresentable.
     *
     * When it throws, the setup, the arrows, the page list and every page's file are as they were (OB-616); a first
     * `.bak` may stay, and so may a new file that would not go, which the message names.
     *
     * @param layoutList the page names in the order they are to appear - MUTATED, as the caller's own live list
     * @param page the diagram being renamed, which is also where the file is written
     * @param layoutPath the layout folder, which must be the one `page` was parsed from
     * @param currentLayout the page as it is named now
     * @param newLayoutName what it is to be called
     * @param rename true to rename the page rather than add one
     * @param duplicate true to leave the original in place and write a copy
     * @param blank true to empty the page before writing it
     * @param session the autonomy session ALREADY BUILT, or null if none is
     * @param log where to report a setup that could not be written, or null
     * @throws Exception if the page file or the page list cannot be written
     */
    public static void renameOrDuplicate(List<String> layoutList, LayoutDiagram page,
        String layoutPath, String currentLayout, String newLayoutName, boolean rename,
        boolean duplicate, boolean blank, AutonomySession session, ViewListener log) throws Exception
    {
        renameOrDuplicate(layoutList, page, layoutPath, currentLayout, newLayoutName, rename,
            duplicate, blank, session, log, null);
    }

    /**
     * The same, told which absent pages the operator has said are coming back (FR-018); callers without one retire an
     * absent page's id.
     */
    public static void renameOrDuplicate(List<String> layoutList, LayoutDiagram page,
        String layoutPath, String currentLayout, String newLayoutName, boolean rename,
        boolean duplicate, boolean blank, AutonomySession session, ViewListener log,
        java.util.Collection<String> keepAbsent) throws Exception
    {
        // Where it sits keeps the file in the order the user sees.  The autonomy setup is keyed by page ID on disk,
        // so ids that shift would reattach the whole setup to the wrong pages (MT-135).
        int renamedAt = rename ? layoutList.indexOf(currentLayout) : -1;

        if (rename) layoutList.remove(currentLayout);

        // Back in its own slot so the page keeps its id; a duplicate or new page goes at the end.  This is above the
        // write because the arrows must be re-aimed first and that needs the final list.
        if (renamedAt >= 0 && renamedAt <= layoutList.size())
        {
            layoutList.add(renamedAt, newLayoutName);
        }
        else
        {
            layoutList.add(newLayoutName);
        }

        // Told what was renamed, so the page keeps its ID under the new name and the arrows pointing AT it follow.
        // Ids are read back from the index by NAME; without this a rename would orphan the setup.
        Map<String, String> renamed = new LinkedHashMap<>();

        if (rename) renamed.put(currentLayout, newLayoutName);

        // Arrows are re-aimed BEFORE any page is written: a link tile holds the destination's place in the
        // name-sorted page list, and re-aiming upstream of every write fixes Add Page, Duplicate and Rename at once.
        List<LayoutDiagram> pages = loadedPages(log);

        Map<LayoutDiagramComponent, Integer> aims = new java.util.IdentityHashMap<>();
        for (LayoutDiagram each : pages)
        {
            for (LayoutDiagramComponent tile : each.getAll()) if (tile.isLink()) aims.put(tile, tile.getRawAddress());
        }

        List<LayoutDiagram> changed = LayoutDiagram.repointLinksForNewOrder(pages, layoutList, renamed);

        // A blank page is written from an empty one: the page it was added from may still be open after a failure
        LayoutDiagram written = blank
            ? new LayoutDiagram(newLayoutName, page.getSx(), page.getSy(), page.getUrl(), null) : page;
        try
        {
            written.saveChanges(newLayoutName, duplicate, layoutPath, () -> LayoutDiagram.writeLayoutIndex(layoutPath,
                layoutList, renamed, pageIdFloor(session), keepAbsent));
        }
        catch (Exception nothingChanged)
        {
            aims.forEach((tile, aim) ->
            {
                if (tile.getRawAddress() != aim) tile.setLinkedPageIndex(aim);
            });
            throw nothingChanged;
        }

        // The other pages the re-aim changed, and no more: rewriting an unchanged page would make a `.bak` on OneDrive
        // for nothing.
        for (LayoutDiagram moved : changed)
        {
            // Written above under its new name; its old file has gone.
            if (rename && moved == page) continue;
            try
            {
                moved.saveChanges(null, false);
            }
            catch (Exception cannotSave)
            {
                // The arrows are right in memory either way; refusing would leave the gesture half done.
                if (log != null) log.log(cannotSave);
            }
        }

        // The autonomy setup keys everything by PAGE NAME (OB-049): rekey it before the caller rebuilds the session
        // from the renamed pages, or the next reconcile treats every square of the page as deleted.
        if (rename)
        {
            // Only written to a setup that is already there.  The session is handed in ALREADY BUILT because
            // getAutonomySession() builds one on demand and save() writes setup.json unconditionally.
            if (session != null)
            {
                // In memory always: right either way, and a carry reads it.
                session.renamePage(currentLayout, newLayoutName);

                // The session's pages still describe the old names; mark them stale rather than leave each reader to
                // notice (one that did not wrote placements under the old name, MT-135).  See `markPagesStale`.
            }

            try
            {
                if (session == null)
                {
                    // No session: rewrite the file itself, which writes nothing unless the setup is already there.
                    SetupRepairs.renamePageOnDisk(new java.io.File(layoutPath), currentLayout, newLayoutName);
                }
                else if (session.exists())
                {
                    // WITHOUT reconciling, like its twin in the delete path: save() would prune against pages that
                    // still carry the OLD name and drop every setting on the renamed page (MT-135).
                    session.saveWithoutReconciling();
                }
            }
            catch (java.io.IOException e)
            {
                // The rekey stands in memory, where the caller keeps it for the next read (`SetupRepairs.keepUnsaved`);
                // failing to write it must not stop the rename.
                if (log != null) log.log(e);
            }
        }
    }

    /** Every page of the layout as objects, in the layout's order; empty when there is no model (nothing to re-aim). */
    public static List<LayoutDiagram> loadedPages(ViewListener model)
    {
        List<LayoutDiagram> pages = new java.util.ArrayList<>();

        if (model == null) return pages;

        for (String name : model.getLayoutList())
        {
            LayoutDiagram each = model.getLayout(name);

            if (each != null) pages.add(each);
        }

        return pages;
    }
}
