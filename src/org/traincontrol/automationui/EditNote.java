package org.traincontrol.automationui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.json.JSONObject;
import org.traincontrol.util.Util;
import static org.traincontrol.automationui.AutonomyCompanionStore.VERSION;

/** The pre-edit note. */
public final class EditNote
{
    private final AutonomyCompanionStore owner;

    EditNote(AutonomyCompanionStore owner)
    {
        this.owner = owner;
    }

    /** A route's new id into the note; false when its rewrite failed, for the caller to say. */
    public boolean routeRenumberedInTheNote(int from, int to)
    {
        return rewroteTheNote(note -> SetupRepairs.renumberRouteInSetup(note, from, to));
    }

    private final java.util.concurrent.atomic.AtomicBoolean noteRepairFailed =
        new java.util.concurrent.atomic.AtomicBoolean();

    /** Whether a rewrite failed since last asked (which clears it): a revert would restore a stale name or id. */
    public boolean didTheNoteRepairFail()
    {
        return noteRepairFailed.getAndSet(false);
    }

    /** Follows a locomotive's new name into the note, so a crash revert keeps it. */
    void repairTheUnfinishedEditNote(String from, String to)
    {
        if (from == null || from.equals(to)) return;

        rewriteTheUnfinishedEditNote(note -> { SetupRepairs.repairLocomotiveInSetup(note, from, to); return true; });
    }

    /** A locomotive's saved value over its copies in the note. */
    public void updateRecordInTheUnfinishedEditNote(String locomotive, String key, Object value)
    {
        rewriteTheUnfinishedEditNote(note -> SetupRepairs.updateRecordInSetup(note, locomotive, key, value));
    }

    /** Changes a configuration's settings in the note, for one the main window saved at once: not the editor's work. */
    void changeSettingsInTheUnfinishedEditNote(String configuration, Consumer<JSONObject> change)
    {
        rewriteTheUnfinishedEditNote(note ->
        {
            JSONObject copy = note.getJSONObject("configurations").optJSONObject(configuration);
            if (copy != null) change.accept(AutonomySession.storedGlobals(copy));
            return copy != null;
        });
    }

    void rewriteTheUnfinishedEditNote(Predicate<JSONObject> change)
    {
        if (!rewroteTheNote(change)) noteRepairFailed.set(true);
    }

    /** Applies a change to the note, if one reads, writing it back when the change says so. */
    private boolean rewroteTheNote(Predicate<JSONObject> change)
    {
        if (!beforeEditFile().isFile()) return true;

        JSONObject note = unfinishedEdit();

        if (note == null || !change.test(note)) return true;

        // Before any stream opens: the in-place write truncates
        byte[] bytes;

        try
        {
            bytes = note.toString(2).getBytes(StandardCharsets.UTF_8);
        }
        catch (RuntimeException couldNotSerialise)
        {
            return false;
        }

        try
        {
            Util.writeAtomically(beforeEditFile(), out -> out.write(bytes));

            return true;
        }
        catch (IOException staged)
        {
            // In place only when a OneDrive lock refuses the staged move
        }

        try (FileOutputStream out = new FileOutputStream(beforeEditFile()))
        {
            out.write(bytes);
            return true;
        }
        catch (IOException | RuntimeException couldNotWrite)
        {
            // A half-written note fails `unfinishedEdit`'s shape check.
            return false;
        }
    }

    /** The note's file (OB-108), there only during an edit. */
    File beforeEditFile()
    {
        return new File(owner.folder(), "setup-before-edit.json");
    }

    /** The setup before an edit, put back at the next start if a dying process left it; true if it reached disk. */
    public boolean rememberBeforeEdit(JSONObject was)
    {
        if (!owner.isUsable() || was == null) return false;

        try
        {
            owner.folder().mkdirs();

            owner.writeJson(beforeEditFile(), was);

            return true;
        }
        catch (IOException couldNotWrite)
        {
            // A safety net that cannot be written is no reason to refuse the edit
            return false;
        }
    }

    /** Forgets the note when an edit ended properly (Save, or a Cancel that put the setup back). */
    public boolean forgetBeforeEdit()
    {
        return forgetTheNote() == Note.GONE;
    }

    /** What is left: nothing, a copy of the setup, the old note. */
    public enum Note { GONE, REWRITTEN, STALE }

    /** `forgetBeforeEdit`, saying which outcome. */
    public Note forgetTheNote()
    {
        File was = beforeEditFile();
        // What a cut-off save left goes too
        Util.sweepStaleStaging(was.getParentFile());
        if (!was.isFile() || was.delete()) return Note.GONE;
        // Left, it would undo the saved work: rewritten in place, as writeAtomically's move needs the failed DELETE
        try (FileOutputStream out = new FileOutputStream(was))
        {
            out.write(owner.snapshotSetup().toString(2).getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        catch (IOException | RuntimeException norThat)
        {
            return Note.STALE;
        }

        return Note.REWRITTEN;
    }

    /** Whether a note is on disk, usable or not: `unfinishedEdit` answers null for both. */
    public boolean hasUnfinishedEditNote()
    {
        return beforeEditFile().isFile();
    }

    /** The setup before an edit that never ended; null when the last one closed properly. */
    public JSONObject unfinishedEdit()
    {
        File was = beforeEditFile();

        if (!was.isFile()) return null;

        JSONObject note;

        try
        {
            note = new JSONObject(new String(Files.readAllBytes(was.toPath()),
                StandardCharsets.UTF_8));
        }
        catch (IOException | RuntimeException unreadable)
        {
            return null;
        }

        // load()'s checks (a note may be `{}` or version 99): refused and KEPT for a newer build
        if (!(note.opt("shared") instanceof JSONObject)
            || !(note.opt("configurations") instanceof JSONObject)
            || note.getJSONObject("shared").optInt("version", VERSION) > VERSION)
        {
            return null;
        }

        return note;
    }
}
