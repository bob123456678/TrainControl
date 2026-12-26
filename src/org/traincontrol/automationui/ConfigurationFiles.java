package org.traincontrol.automationui;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;
import org.traincontrol.automation.Layout;
import org.traincontrol.util.I18n;
import static org.traincontrol.automationui.AutonomyCompanionStore.ENTRIES_SET_ASIDE;
import static org.traincontrol.automationui.AutonomyCompanionStore.ERROR_NAME_IN_USE;
import static org.traincontrol.automationui.AutonomyCompanionStore.ERROR_NAME_SHARES_A_FILE;
import static org.traincontrol.automationui.AutonomyCompanionStore.ERROR_NAME_TOO_LONG;

/** The store's configurations and their files: creating, replacing, importing, renaming and deleting them. */
public final class ConfigurationFiles
{
    /** The longest name a configuration may have: a file name holds 255 characters, with the store's own around it. */
    private static final int MAX_NAME = 200;

    private final AutonomyCompanionStore owner;

    ConfigurationFiles(AutonomyCompanionStore owner)
    {
        this.owner = owner;
    }

    /** The message for a refused configuration name (in use, saved in another's file, too long), else `otherwise`. */
    public static String nameRefused(Exception e, String name, String otherwise)
    {
        String typed = name == null ? "" : name.trim();

        if (e instanceof NameSharesAFile)
        {
            return I18n.f("autosetup.ui.errorNameSharesAFile", typed,
                ((NameSharesAFile) e).getSharedWith());
        }

        if (ERROR_NAME_TOO_LONG.equals(e.getMessage())) return I18n.f(ERROR_NAME_TOO_LONG, MAX_NAME);

        return ERROR_NAME_IN_USE.equals(e.getMessage())
            ? I18n.f("autosetup.ui.errorNameInUse", typed) : otherwise;
    }

    /**
     * A name refused because it would be saved in another configuration's file (sanitizing is many to one); the message
     * is a key, and the configuration that has the file travels beside it.
     */
    public static final class NameSharesAFile extends IOException
    {
        private static final long serialVersionUID = 1L;

        private final String sharedWith;

        public NameSharesAFile(String sharedWith)
        {
            super(ERROR_NAME_SHARES_A_FILE);

            this.sharedWith = sharedWith;
        }

        /** @return the configuration already saved in that file */
        public String getSharedWith()
        {
            return sharedWith;
        }
    }

    /** Creates a configuration, optionally as a copy of one (null copyFrom for empty); a copy takes everything. */
    public void createConfiguration(String name, String copyFrom) throws IOException
    {
        createConfiguration(name, copyFrom, true);
    }

    /** The same, choosing whether the copy takes where the trains stand and the timetable; a name in use is refused. */
    public void createConfiguration(String name, String copyFrom, boolean withTrains) throws IOException
    {
        // Duplicating onto an existing name would replace it silently.
        if (owner.configurations.containsKey(name)) throw new IOException(ERROR_NAME_IN_USE);

        refuseASharedFile(name, null);

        JSONObject source = copyFrom == null ? null : owner.configurations.get(copyFrom);

        JSONObject created = source == null
            ? new JSONObject()
            : new JSONObject(source.toString());

        created.put("name", name);

        if (source != null && !withTrains) withoutTrains(created);

        owner.configurations.put(name, created);

        if (owner.activeConfiguration == null) owner.activeConfiguration = name;
    }

    /** Replaces the saved configuration of this name with a full copy of another, in one step. */
    public void replaceConfiguration(String name, String copyFrom)
    {
        JSONObject copy = new JSONObject(owner.configurations.get(copyFrom).toString());
        copy.put("name", name);
        owner.configurations.put(name, copy);
    }

    /** Takes every train and the timetable out of a configuration, in place, with entries an older build set aside. */
    private static void withoutTrains(JSONObject configuration)
    {
        JSONObject points = configuration.optJSONObject("points");

        if (points != null)
        {
            for (String key : points.keySet())
            {
                JSONObject point = points.optJSONObject(key);

                if (point == null) continue;

                point.remove(AutonomyBuilder.LOCOMOTIVE);
                point.remove(AutonomyBuilder.FACING);
                point.remove("arrivedFrom");
                point.remove("arrivedAlong");
            }
        }

        JSONObject globals = configuration.optJSONObject("globals");

        if (globals != null)
        {
            globals.remove("timetable");
            globals.remove(Layout.PAUSED_LOCOMOTIVES);
        }

        configuration.remove(ENTRIES_SET_ASIDE);
    }

    /** Brings in a configuration from an exported file under this name, refused if it shares another's file. */
    public void importConfiguration(String name, JSONObject configuration) throws IOException
    {
        refuseASharedFile(name, null);

        JSONObject imported = new JSONObject(configuration.toString());

        imported.put("name", name);

        owner.configurations.put(name, imported);

        if (owner.activeConfiguration == null) owner.activeConfiguration = name;
    }

    public void renameConfiguration(String from, String to) throws IOException
    {
        // Refused, not overwritten: renaming A onto B would replace B and delete B's file.
        if (!from.equals(to) && owner.configurations.containsKey(to)) throw new IOException(ERROR_NAME_IN_USE);

        if (!from.equals(to)) refuseASharedFile(to, from);

        JSONObject configuration = owner.configurations.remove(from);

        if (configuration == null) return;

        configuration.put("name", to);
        owner.configurations.put(to, configuration);

        if (from.equals(owner.activeConfiguration)) owner.activeConfiguration = to;

        File old = owner.configurationFile(from);
        File now = owner.configurationFile(to);

        // MOVED and rewritten, not deleted first (it would be on disk nowhere, and load() scans the folder); the
        // rewrite makes the file agree with its name.  A failure is raised, so memory and disk agree.
        if (old.isFile())
        {
            try
            {
                // Only if there is somewhere to go (File.equals ignores case on Windows); the REWRITE still happens.
                if (!old.equals(now)) Files.move(old.toPath(), now.toPath(), StandardCopyOption.REPLACE_EXISTING);

                owner.writeJson(now, configuration);
                owner.lacking.files.remove(old);
                owner.lacking.unsaved.remove(old);
                owner.lacking.files.remove(now);
            }
            catch (IOException e)
            {
                // Back to where we were, on disk and in memory, or load() would find the configuration twice.
                if (now.isFile() && !old.isFile())
                {
                    try
                    {
                        Files.move(now.toPath(), old.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
                    catch (IOException hopeless)
                    {
                        // the data is still on disk under one name
                    }
                }

                owner.configurations.remove(to);
                owner.configurations.put(from, configuration);
                configuration.put("name", from);

                if (to.equals(owner.activeConfiguration)) owner.activeConfiguration = from;

                throw new IOException(I18n.f("autosetup.ui.errorRenameConfigurationFailed", from));
            }
        }
    }

    /** Deletes a configuration and its file, the last one too; refused when the file will not go. */
    public void deleteConfiguration(String name) throws IOException
    {
        if (!owner.configurations.containsKey(name)) return;

        // The FILE decides: load() scans the folder, so one held open by a sync client would return next session.
        File file = owner.configurationFile(name);

        if (file.isFile() && !file.delete())
        {
            // A sentence, because the caller shows this as the whole dialog.
            throw new IOException(I18n.f("autosetup.ui.errorDeleteConfigurationFailed", name));
        }

        owner.lacking.files.remove(file);
        owner.lacking.unsaved.remove(file);
        owner.configurations.remove(name);

        if (name.equals(owner.activeConfiguration))
        {
            // With none left nothing is active, as every layout starts.
            owner.activeConfiguration = owner.configurations.isEmpty()
                ? null : owner.configurations.keySet().iterator().next();
        }
    }

    /**
     * Removes the whole setup, every file and decision, captions too; the diagram is untouched.  Throws if a file
     * would not go, memory cleared either way.
     */
    public void deleteEverything() throws IOException
    {
        List<String> failed = new ArrayList<>();

        for (String name : new ArrayList<>(owner.configurations.keySet()))
        {
            File file = owner.configurationFile(name);

            if (file.isFile() && !file.delete()) failed.add(file.getName());
        }

        File setup = owner.setupFile();

        if (setup.isFile() && !setup.delete()) failed.add(setup.getName());

        // And the pre-edit note, or the next session build would restore the whole deleted setup from it.
        File note = owner.editNote().beforeEditFile();

        if (note.isFile() && !note.delete()) failed.add(note.getName());

        owner.clear();
        owner.lacksNothing(true);

        // Only if it is now empty: somebody may keep something else in it.
        File folder = owner.folder();

        String[] left = folder.list();

        if (folder.isDirectory() && left != null && left.length == 0) folder.delete();

        if (!failed.isEmpty()) throw new IOException(String.join(", ", failed));
    }

    /** The configuration but `except` that has this name's file ("Night: Yard", "Night_ Yard"), or null. */
    private String fileNameTaken(String name, String except)
    {
        File wanted = owner.configurationFile(name);

        for (String existing : owner.configurations.keySet())
        {
            if (existing.equals(name) || existing.equals(except)) continue;

            if (owner.configurationFile(existing).equals(wanted)) return existing;
        }

        return null;
    }

    /** Refuses a name too long for a file, or saved in another configuration's, naming it (`ERROR_NAME_IN_USE` would mislead). */
    private void refuseASharedFile(String name, String except) throws IOException
    {
        if (name.length() > MAX_NAME) throw new IOException(ERROR_NAME_TOO_LONG);

        String owner = fileNameTaken(name, except);

        if (owner != null) throw new NameSharesAFile(owner);
    }
}
