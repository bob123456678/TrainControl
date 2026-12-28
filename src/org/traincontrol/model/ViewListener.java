package org.traincontrol.model;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.Feedback;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.Locomotive.decoderType;
import org.traincontrol.base.NodeExpression;
import org.traincontrol.base.RenameProposals;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Route;
import org.traincontrol.base.udp.CANMessage;

/**
 * Model functionality in the eyes of the GUI
 * @author Adam
 */
public interface ViewListener
{
    public void go();
    public void stop();
    public void showAutonomyAlert(String message);
    public List<String> getLocList();
    public List<String> getRouteList();
    public Locomotive getLocByName(String name);
    public Accessory getAccessoryByName(String name);
    /** @return why the database could not be written, or null when it was */
    public String saveState(boolean backup);
    public Locomotive newMM2Locomotive(String name, int address);
    public Locomotive newMFXLocomotive(String name, int address);
    public Locomotive newDCCLocomotive(String name, int address);
    public boolean deleteLoc(String name);
    public String getLocAddress(String name);
    public boolean renameLoc(String oldName, String newName);
    public void setAccessoryState(int address, Accessory.accessoryDecoderType decoderType, boolean state);
    public void execRoute(String name);
    public void deleteRoute(String name);

    /**
     * Every other route with a command that runs this one, by name - what the route delete door counts before
     * it asks.
     *
     * @param name the route
     * @return the routes that run it, empty when none does or there is no such route
     */
    public List<String> routesCalling(String name);

    /**
     * Deletes a route and takes every command that runs it out of every other route, logging each route that lost one
     * - the route delete door's delete.  `deleteRoute` leaves the other routes alone, because `editRoute`
     * deletes and re-adds through it.
     *
     * @param name the route
     * @return how many routes lost a command that ran it
     */
    public int deleteRouteAndItsCalls(String name);

    public boolean getAccessoryState(int address, Accessory.accessoryDecoderType decoderType);

    /**
     * The same state, WITHOUT registering an accessory that is not there: `getAccessoryState` creates a switch on a
     * miss, which is deliberate on a command path and wrong where one is only looking (a route condition, a keyboard
     * key).  The answer is identical (an absent accessory reads as not switched); only the side effect differs.
     *
     * @return whether the accessory is switched; false when there is no such accessory
     */
    public boolean getAccessoryStateIfPresent(int address, Accessory.accessoryDecoderType decoderType);
    public Accessory getAccessoryByAddress(int address, Accessory.accessoryDecoderType decoderType);

    /**
     * Returns the accessory at the given address, or null if none exists.  Unlike
     * getAccessoryByAddress, this never creates one - use it on display and read-only paths
     */
    public Accessory getAccessoryByAddressIfPresent(int address, Accessory.accessoryDecoderType decoderType);
    public boolean getPowerState();

    /**
     * The track power's epoch, as the Central Station has reported it: a number that moves at every
     * cut and every return, odd while the power is off - so one read says whether it is off now, and two, at a journey's
     * dispatch and once its route is set, whether it went off in between, even for a moment.
     *
     * @return the epoch
     */
    default int getPowerEpoch()
    {
        return getPowerState() ? 0 : 1;
    }
    public void allFunctionsOff();
    public void locFunctionsOff(Locomotive l);
    public void lightsOn(List<String> locomotives);
    public void log(String s);
    /** As {@link #log(String)}, at a level the log window marks (FR-190). */
    public default void log(String s, java.util.logging.Level level)
    {
        log(s);
    }
    public void log(Exception e);
    public void stopAllLocs();
    public int syncWithCS2();
    public boolean cancelSync();
    public boolean isSyncWaiting();
    public boolean wasLastSyncPartial();
    /** How many of the last sync's count are routes it added or replaced; the rest are locomotives. */
    public int getLastSyncRoutes();
    /** Locomotives the last sync left unsettled (FR-249); -1 after an import. */
    public int getUnsettledCount();
    public void setUnsettledCount(int count);
    public String getLastSyncError();
    /** The layout folder the last sync could not read, so the layout in use was kept; null when there was none. */
    public String getLayoutFolderUnread();
    /** The layout folder a start could not read; null once one is. */
    public String getLayoutFolderHeld();
    public List<String> getLayoutList();
    public List<String> getLayoutListByName();
    public String getPageNameForId(int id);
    public int getPageIdOf(String name);
    public void aimLink(org.traincontrol.base.LayoutDiagramComponent tile, String page);
    public LayoutDiagram getLayout(String name);
    public void syncLocomotive(String name);
    public boolean isFeedbackSet(String name);
    public boolean getFeedbackState(String name);
    public boolean setFeedbackState(String name, boolean state); // for simulation purposes
    public boolean isCS3();
    /** As the station states them, else null (FR-242). */
    public String getStationFirmware();
    public String getStationSerial();
    public String getCS3AppUrl();
    public String getIP();
    public boolean newRoute(String name, List<RouteCommand> route, int s88, Route.s88Triggers s88Trigger, boolean routeEnabled, NodeExpression conditions);
    public boolean editRoute(String name, String newName, List<RouteCommand> route, int s88, Route.s88Triggers s88Trigger, boolean routeEnabled, NodeExpression conditions);
    public Route getRoute(String name);
    public Route getRoute(int id);
    public int getRouteId(String name);
    public Map<Integer, Set<Locomotive>> getDuplicateLocAddresses();

    /**
     * Every locomotive address in use, mapped to the locomotives using it.
     */
    public Map<Integer, Set<Locomotive>> getLocAddresses();
    public void parseAuto(String s);
    public void applyAutonomyRouteActivations();
    public Layout getAutoLayout();

    /**
     * The auto layout if one is loaded, or null - never making one, as getAutoLayout does.  In one
     * step, so a clear cannot fall between asking and getting.
     * @return the layout, or null
     */
    public Layout getAutoLayoutIfLoaded();
    public boolean hasAutoLayout();
    default boolean autoLocomotiveConditionHolds(RouteCommand rc)
    {
        // ASKED ONCE, NOT BUILT: a route's conditions are asked on its own thread
        Layout layout = getAutoLayoutIfLoaded();

        if (layout == null)
        {
            return false;
        }

        // NEITHER FORM HOLDS WITHOUT A TRAIN AND A RECORD TO ASK (FR-141): no autonomy above, or no such locomotive here.
        // A name with no locomotive behind it is a mistake, and "not at" must not make a mistake true
        Locomotive loc = getLocByName(rc.getName());

        if (loc == null)
        {
            return false;
        }

        // NOT AT is the same question with the answer turned around
        return trainStandsAt(layout, loc, Integer.toString(rc.getAddress())) == rc.isAtSensor();
    }

    /**
     * Whether autonomy has this train at this sensor: its last milestone, or where it stands.
     */
    static boolean trainStandsAt(Layout layout, Locomotive loc, String s88)
    {
        // Lets the run record a train standing on the sensor it waits for (the gap in which a route fired by that
        // sensor asks); no wait for a sensor the train has not reached or one already recorded.
        layout.journeys().waitForTheRunToRecord(loc, 3000);

        // The last milestone reached, while the locomotive is running a path
        if (s88.equals(layout.getLatestMilestoneS88(loc))) return true;

        // Otherwise where the train is now (OB-250): the start of the road it was given until it reaches a sensor, and
        // wherever it stands once a path has completed.  Not "which Point holds the train": every Point of a locked
        // path holds it, and the first in hash order could be one the train had not reached.  A locomotive not on the
        // autonomy graph is nowhere, and so stands at no sensor
        Point location = layout.standingTrains().whereTheTrainIs(loc);

        return location != null && s88.equals(location.getS88());
    }

    /**
     * Forgets the automation graph, so that nothing is loaded.  Everything else here replaces a graph or creates one,
     * so without this a layout given a configuration could never be returned to having none.
     */
    public void clearAutoLayout();

    /**
     * Reloads the track diagrams only, without re-importing routes or locomotives
     */
    public void refreshLayouts();
    /**
     * The route now executing that drives this locomotive, or null.
     *
     * Asked by the doors that edit or delete a locomotive: a route part-way through its commands is about to send
     * this one a speed, and a route runs by hand or from an s88 with autonomy idle, so `isAutonomyRunning` does not
     * cover it.
     *
     * @param name the locomotive
     * @return the route, or null when no running route names it
     */
    public Route runningRouteDriving(String name);

    public boolean isAutonomyRunning();
    public boolean isDebug();
    Accessory newSignal(int address, Accessory.accessoryDecoderType decoderType, boolean state);
    Accessory newSwitch(int address, Accessory.accessoryDecoderType decoderType, boolean state);
    public boolean getNetworkCommState();

    /** Whether a lost connection to the station is not back, or its sensors not asked yet: no new route starts (OB-625). */
    public boolean isReplacingConnection();

    /** Asks a CS3 for these sensors' states, not one `awaited` by a journey, and waits up to `waitMs`. */
    public default void askSensors(java.util.Set<Integer> s88, java.util.function.Predicate<Integer> awaited, long waitMs)
    {
    }

    /** A train sets off over these: answers still due are dropped. */
    public default void dropSensorAnswers(java.util.Set<Integer> s88)
    {
    }

    /** How many replacements of that connection have begun: two reads tell whether one began and ended in between. */
    public int getReplacementEpoch();

    /** Waits until the sensor and power frames heard are read. */
    public default void awaitSensorsApplied()
    {
    }

    /** The protocol frames go by, "TCP" or "UDP", or null with no station. */
    public String getProtocol();

    /** Whether the station is not answering: a TCP frame unanswered over a second, or a lost connection not back. */
    public boolean isConnectionNotAnswering();

    /**
     * Whether this session is simulating rather than driving a real Central Station.
     */
    public boolean isSimulation();
    public int getNumMessagesProcessed();
    public boolean changeRouteId(String name, int newId);
    /** Writes every route renumber files still lack (OB-579), as at exit; the files that still lack one. */
    public List<String> writeRouteRenumbersOwed();
    public void clearLayouts();
    public String exportRoutes() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException, Exception;
    /**
     * Replaces every route with those in a route export, each arriving with its automatic firing off.
     *
     * @param json the export
     * @return how many routes were added
     */
    public int importRoutes(String json);

    /**
     * The same, turning automatic firing back on for the routes the file saved with it on, when the operator said so.
     *
     * @param json the export
     * @param armAsSaved whether a route saved armed arrives armed
     * @return how many routes were added
     */
    public int importRoutes(String json, boolean armAsSaved);

    /**
     * The routes a route export saved with their automatic firing on and a sensor to watch, by name -
     * the ones the import arms again when asked, and what its door asks about before anything is replaced.
     *
     * @param json the export
     * @return their names, empty when there are none or the file cannot be read
     */
    public List<String> routesSavedArmed(String json);

    /**
     * The routes the last import split because each put an emergency stop among other commands, each with the stop
     * route it now fires in the stop's place.
     *
     * @return pairs of route and stop route; empty when the last import split nothing
     */
    public List<String[]> getRoutesSplitByLastImport();
    public List<Locomotive> getLocomotives();
    public void changeLocAddress(String locName, int newAddress, decoderType newDecoderType) throws Exception;
    public void sendPing(boolean force);
    public long getTimeSinceLastPing();
    public TreeMap<String, Long> getDailyRuntimeStats(int days, long offset);
    public TreeMap<String, Integer> getDailyCountStats(int days, long offset);
    public int getTotalLocStats(int days, long offset);

    /**
     * Cumulative locomotive runtime over a span of calendar days.  Multi-units, and locomotives linked to others, are
     * left out as the Stats table leaves them out: their members record the same time.
     *
     * @param first the first day, inclusive
     * @param last the last day, inclusive; may be today or earlier
     * @return milliseconds, 0 when the span is empty
     */
    public long getRuntimeBetween(java.time.LocalDate first, java.time.LocalDate last);

    /**
     * How many different locomotives ran during a span of calendar days.
     *
     * @param first the first day, inclusive
     * @param last the last day, inclusive
     * @return the count, 0 when the span is empty
     */
    public int getLocsRunBetween(java.time.LocalDate first, java.time.LocalDate last);

    /**
     * What each locomotive that ran during a span of calendar days ran, counted as {@link #getRuntimeBetween} counts.
     *
     * @param first the first day, inclusive
     * @param last the last day, inclusive
     * @return each locomotive's name and milliseconds, the most run first and by name among equals; empty when none ran
     */
    public java.util.List<java.util.Map.Entry<String, Long>> getRuntimePerLocBetween(java.time.LocalDate first,
        java.time.LocalDate last);

    /**
     * @return the earliest day any locomotive ran, or null when none has
     */
    public java.time.LocalDate getEarliestRunDay();
    public Locomotive isLocLinkedToOthers(Locomotive l);
    public void waitForPowerState(boolean state) throws InterruptedException;

    /**
     * The same, with a deadline.
     *
     * @param state the state to wait for
     * @param timeoutMs how long to allow the Central Station to answer
     * @return whether the state was reached
     */
    public boolean waitForPowerState(boolean state, long timeoutMs) throws InterruptedException;
    public void downloadLayout(File path) throws Exception;
    public List<String[]> getLocomotivesToRenameFromImport() throws Exception;

    /** The rename check (FR-249); without `log`, quietly, a failed read giving null. */
    public RenameProposals getRenameProposals(boolean log) throws Exception;

    /** Adds the Central Station's locomotive here beside any at its address (FR-249); null when its name is taken. */
    public Locomotive addStationLocomotive(Locomotive station);
    public String exportLocsToCSV();

    /**
     * Every accessory's actuation count as CSV (FR-178): a header, then one row an accessory, by protocol and address.
     * @return the file's text
     */
    public String exportAccessoryActuationsToCSV();
    /** Sets every accessory's actuation count back to 0 (FR-289). */
    public void resetAccessoryActuations();
    public void logf(String key, Object... args);
    /** As {@link #logf(String, Object...)}, at a level the log window marks. */
    public default void logf(java.util.logging.Level level, String key, Object... args)
    {
        logf(key, args);
    }
    public Feedback newFeedback(int id, CANMessage message);
    /** Redraws every device's squares, dropping closed windows'. */
    public void updateDiagramTiles();

    /**
     * Whether autonomy, a timetable, a Return Home run or its planning, or a route is running (FR-129): the one
     * question an update and Return Home's place-at-home item both ask, so they cannot disagree.
     */
    public static boolean somethingIsRunning(ViewListener model, boolean returnHomePlanning)
    {
        return returnHomePlanning || (model != null && model.isAutonomyRunning()) || aRouteIsExecuting(model);
    }

    /** Whether any route is executing, autonomy and the rest aside (`model` may be null). */
    public static boolean aRouteIsExecuting(ViewListener model)
    {
        return !executingRouteNames(model).isEmpty();
    }

    /** The names of the executing routes in the model's order (MT-760); empty when none or `model` is null. */
    public static List<String> executingRouteNames(ViewListener model)
    {
        List<String> running = new java.util.ArrayList<>();

        if (model == null) return running;

        for (String name : model.getRouteList())
        {
            Route route = model.getRoute(name);

            if (route != null && route.isExecuting()) running.add(name);
        }

        return running;
    }
}
