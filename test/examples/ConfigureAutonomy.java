package examples;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.traincontrol.automationui.AutonomySetup;
import org.traincontrol.automationui.StationPreset;
import org.traincontrol.marklin.MarklinControlStation;

/**
 * Changes the autonomy setup the editor uses: a station's settings, two of the Autonomy tab's settings, a station's
 * name, a page and the editor's bulk tools, then saves; then copies, renames, exports, imports, chooses and deletes
 * configurations.
 *
 * The station names are the ones the autonomy editor shows for your layout; "BottomMainC" is a station of the sample
 * layout the examples test runs on.  The setup is read from the local layout folder the station loaded its pages from.
 */
public final class ConfigureAutonomy
{
    private ConfigureAutonomy()
    {
    }

    /**
     * Sets a few settings, saves, and reads them back from a fresh copy of the setup.
     *
     * @param station an open station whose pages came from a local layout folder with an autonomy setup
     * @return one line per thing it did
     */
    public static List<String> run(MarklinControlStation station) throws Exception
    {
        List<String> said = new ArrayList<>();

        AutonomySetup setup = station.getAutonomySetup();
        said.add("stations: " + setup.getStationNames().size());

        // One station: trains stop and turn here, at most 30 long, slowed to 80% on the way in
        AutonomySetup.Station platform = setup.station("BottomMainC");
        platform.setPreset(StationPreset.TERMINUS);
        platform.setMaxTrainLength(30);
        platform.setSpeedPercent(80);

        // Two settings of the Autonomy tab
        setup.setDefaultLocSpeed(40);
        setup.setPrioritizeAfterMinutes(5);

        // A bad value is refused with the editor's own message, and nothing is written
        try
        {
            platform.setMaxTrainLength(-1);
        }
        catch (IllegalArgumentException refused)
        {
            said.add("refused: " + refused.getMessage());
        }

        setup.save();

        // Read again from the folder: what was saved is there
        AutonomySetup again = station.getAutonomySetup();
        AutonomySetup.Station saved = again.station("BottomMainC");
        said.add("BottomMainC: " + saved.getPreset() + ", max length " + saved.getMaxTrainLength() + ", speed "
            + saved.getSpeedPercent() + "%");
        said.add("default speed " + again.getDefaultLocSpeed() + ", prioritize after " + again.getPrioritizeAfterMinutes()
            + " minutes");

        // A station renamed as the editor's Name row does: its caption follows, and the old name is gone
        AutonomySetup.Station renamed = again.station("BottomMainB");
        renamed.setName("Bottom Main B");
        said.add("renamed: " + renamed.getName() + ", caption shown: " + renamed.hasCaption());

        // A page autonomy leaves alone, then on again
        String page = again.getPageNames().get(0);
        again.setPageEnabled(page, false);
        said.add("first page in use: " + again.isPageEnabled(page));
        again.setPageEnabled(page, true);

        // One of the editor's bulk tools: every station's maximum train length off
        said.add("maximum lengths cleared: " + again.clearEveryMaxTrainLength() + ", BottomMainC now "
            + again.station("BottomMainC").getMaxTrainLength());

        // The name off the diagram, then back where the editor would draw it
        AutonomySetup.Station shown = again.station("BottomMainC");
        int removed = shown.removeCaptions();
        shown.showCaption();
        said.add("captions removed: " + removed + ", shown again: " + shown.hasCaption());

        // The other bulk tools, each saying how many it changed
        said.add("opened both ways: " + again.allowEveryPath() + ", homes cleared: " + again.clearEveryHome()
            + ", homes from placed trains: " + again.homeEveryPlacedTrain() + ", lengths cleared: "
            + again.clearEveryTrackLength());
        again.save();

        // The Autonomy tab's configurations: each step is saved at once.  With no window running one, a copy is the
        // one in use until it is deleted.
        again.saveConfigurationAs("Weekend");
        again.renameConfiguration("Weekend", "Sunday");
        File file = File.createTempFile("Sunday", ".json");
        again.exportConfiguration("Sunday", file);
        said.add("in use: " + again.getActiveConfiguration() + ", exported: " + (file.length() > 0));
        again.newConfiguration("Blank");
        said.add("new, in use: " + again.getActiveConfiguration() + ", trains on it: " + again.clearEveryPlacement());
        again.deleteConfiguration("Blank");
        again.deleteConfiguration("Sunday");

        // The file read back in under another name, which nothing running makes the one in use; then every train off
        // it, as Clear All Locomotives does; then the first one chosen again and the import deleted
        again.importConfiguration("Monday", file);
        said.add("imported, in use: " + again.getActiveConfiguration() + ", trains taken off: "
            + again.clearEveryPlacement());
        again.save();
        again.setActiveConfiguration("Main");
        again.deleteConfiguration("Monday");
        said.add("configurations: " + again.getConfigurationNames() + ", in use: " + again.getActiveConfiguration());
        file.delete();

        return said;
    }

    public static void main(String[] args) throws Exception
    {
        for (String line : run(SimulatedStation.open())) System.out.println(line);

        System.exit(0);
    }
}
