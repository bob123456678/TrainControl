package org.traincontrol.gui.layouteditor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONObject;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.EditNote;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SetupRepairs;
import org.traincontrol.automationui.TileGraph;
import org.traincontrol.automationui.TilePorts;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.util.I18n;

/** The track editor's undo point (MT-406): the setup and the trains as the window opened or last saved, both modes. */
final class EditorUndoPoint
{
    /** How many trains the discard question names before "and N more". */
    private static final int TRAINS_NAMED = 5;

    private final LayoutEditor.Main parent;

    /** Saves the setup after a turn is put back, as the editor's gestures do. */
    private final Consumer<AutonomySession> remember;

    /** The setup as this window opened, for Cancel; null with no session, cleared once the edits are kept. */
    private JSONObject autonomyAsOpened;

    /** The page the window shows. */
    private final Supplier<LayoutDiagram> page;

    /** The page as `autonomyAsOpened` was taken: what a Cancel's rebuild must see, long before it is read again (OB-678). */
    LayoutEditorUndo.Step pageAsOpened;

    /** Where each train stood on the railway at the point, by locomotive so a rename keeps it. */
    private final Map<Locomotive, String[]> railwayAsOpened = new java.util.IdentityHashMap<>();

    /** The session's `turnsSoFar` as the picture was taken: a discard keeps the turns made since. */
    private Map<Object, Integer> turnsAsOpened;

    /** The facing choices where each train stood as the picture was taken: the build a discard restores. */
    private Map<TileGraph.TileKey, List<TilePorts.Side>> choicesAsOpened = java.util.Collections.emptyMap();

    /** Each pictured place turned round, by that build (`turnedRound`). */
    private final Map<Locomotive, String[]> turnedAsOpened = new java.util.IdentityHashMap<>();

    /** The session the disk undo note was written through, so the window's dispose can give it back. */
    private AutonomySession autonomySessionForTheNote;

    EditorUndoPoint(LayoutEditor.Main parent, Supplier<LayoutDiagram> page, Consumer<AutonomySession> remember)
    {
        this.parent = parent;
        this.page = page;
        this.remember = remember;
    }

    /** Takes the point in memory (Cancel) and on disk (OB-108, a restart), always together; null for no session. */
    void takeTheUndoPoint(AutonomySession live)
    {
        this.autonomyAsOpened = live == null ? null : live.edits().snapshotSetup();

        this.pageAsOpened = live == null ? null
            : new LayoutEditorUndo.Step(this.page.get(), ex -> parent.getModel().log(ex));

        this.autonomySessionForTheNote = live;

        if (live != null && !live.edits().beginEditSession() && live.getStore().editNote().hasUnfinishedEditNote()
            && live.getStore().editNote().forgetTheNote() == EditNote.Note.STALE)
        {
            parent.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.noteRenewalFailed");
        }

        pictureTheRailway(live);
    }

    /** Drops the setup snapshot once the edits are kept, so nothing puts back what was just saved. */
    void forget()
    {
        this.autonomyAsOpened = null;
    }

    /** Gives the disk note back, from the window's dispose; a left note would revert saved work at the next build. */
    void giveTheNoteBack()
    {
        if (this.autonomySessionForTheNote == null) return;

        // Said when it fails (a sync client can win the delete); the note left is harmless.
        if (!this.autonomySessionForTheNote.edits().endEditSession() && parent.getModel() != null)
        {
            parent.getModel().logf(java.util.logging.Level.WARNING, "autosetup.log.editSessionNotCleared");
        }

        this.autonomySessionForTheNote = null;
    }

    /** Follows a route's new id into the snapshot Cancel puts back (OB-577). */
    void routeRenumbered(int from, int to)
    {
        SetupRepairs.renumberRouteInSetup(this.autonomyAsOpened, from, to);
    }

    /** Follows a locomotive's rename, or its deletion with a null `to`, into the snapshot Cancel puts back. */
    void locomotiveRenamed(String from, String to)
    {
        SetupRepairs.repairLocomotiveInSetup(this.autonomyAsOpened, from, to);
    }

    /** Puts a value saved for a locomotive into the snapshot Cancel puts back: the train's, not the window's work. */
    void recordUpdated(String locomotive, String key, Object value)
    {
        SetupRepairs.updateRecordInSetup(this.autonomyAsOpened, locomotive, key, value);
    }

    /** Takes `railwayAsOpened` and `turnsAsOpened` again. */
    private void pictureTheRailway(AutonomySession live)
    {
        this.turnsAsOpened = live == null ? null : live.trains().turnsSoFar();

        this.choicesAsOpened = live == null ? java.util.Collections.emptyMap() : live.trains().choicesWhereTrainsStand();

        this.railwayAsOpened.clear();
        this.turnedAsOpened.clear();

        for (Map.Entry<String, String[]> each : railwayNow().entrySet())
        {
            Locomotive loc = parent.getModel().getLocByName(each.getKey());

            if (loc != null) this.railwayAsOpened.put(loc, each.getValue());

            if (loc != null && live != null) this.turnedAsOpened.put(loc, turnedRound(each.getValue(), live));
        }
    }

    /** Where the railway has each train now, by name (the window's `whereTheTrainsAre`). */
    private Map<String, String[]> railwayNow()
    {
        return parent == null ? new java.util.LinkedHashMap<>() : parent.whereTheTrainsAre();
    }

    /** The picture by each train's name now, a deleted one out, null for one new since; turns kept if asked. */
    private Map<String, String[]> railwayAsPictured(boolean keepingTheTurns)
    {
        Map<String, String[]> back = new java.util.TreeMap<>();
        Set<String> turned = keepingTheTurns ? trainsTurnedSince(parent.getAutonomySession())
            : java.util.Collections.<String>emptySet();

        for (String now : railwayNow().keySet()) back.put(now, null);

        for (Map.Entry<Locomotive, String[]> each : this.railwayAsOpened.entrySet())
        {
            String name = each.getKey().getName();

            if (parent.getModel().getLocByName(name) != each.getKey()) continue;

            back.put(name, turned.contains(name) ? this.turnedAsOpened.getOrDefault(each.getKey(), each.getValue())
                : each.getValue());
        }

        return back;
    }

    /** The trains turned an odd number of times since the picture, by name (`SetupTrains.turnedSince`). */
    private Set<String> trainsTurnedSince(AutonomySession autonomy)
    {
        return autonomy == null ? java.util.Collections.<String>emptySet() : autonomy.trains().turnedSince(this.turnsAsOpened);
    }

    /** A pictured place on the copy of its square facing the other way, or as pictured where the square has none. */
    private String[] turnedRound(String[] was, AutonomySession autonomy)
    {
        TilePorts.Side facing = null;

        for (TilePorts.Side side : TilePorts.Side.values()) if (side.name().equals(was[4])) facing = side;

        TileGraph.TileKey square = was[3] == null ? null : AutonomyCompanionStore.parseTileKey(was[3]);
        TilePorts.Side other = autonomy.trains().theOtherFacing(square, facing);
        Point copy = other == null ? null
            : autonomy.trains().copyFacing(square, other, parent.getModel().getAutoLayoutIfLoaded());

        if (copy == null) return was;

        String[] turned = was.clone();

        turned[0] = copy.getName();
        turned[4] = other.name();

        return turned;
    }

    /** The setup as this window opened it, each train turned since turned there too, by the build as pictured. */
    private JSONObject asOpenedKeepingTheTurns(AutonomySession autonomy)
    {
        return autonomy.trains().withTheseTrainsTurned(this.autonomyAsOpened, trainsTurnedSince(autonomy), this.choicesAsOpened);
    }

    /** The question, with a sentence naming the trains a discard moves; word for word where there are none. */
    String withTheTrainsMovingBack(String question)
    {
        Map<String, String[]> now = railwayNow();
        List<String> moving = new ArrayList<>();

        for (Map.Entry<String, String[]> was : railwayAsPictured(true).entrySet())
        {
            // Not a train deleted meanwhile
            if (parent.getModel().getLocByName(was.getKey()) != null
                && !java.util.Objects.equals(placeOf(was.getValue()), placeOf(now.get(was.getKey()))))
            {
                moving.add(was.getKey());
            }
        }

        if (moving.isEmpty()) return question;

        String names = WrappingOptionPaneUI.names(moving.subList(0, Math.min(TRAINS_NAMED, moving.size())));

        if (moving.size() > TRAINS_NAMED)
        {
            names = I18n.f("autolayout.ui.routeNamesAndMore", names, moving.size() - TRAINS_NAMED);
        }

        return question + "\n\n" + I18n.f("autosetup.ui.trainsGoBackOnDiscard", names);
    }

    /** A place `whereTheTrainsAre` read, by squares rather than Point names, which a station's rename changes. */
    private static List<Object> placeOf(String[] at)
    {
        if (at == null) return null;

        Set<String> road = new java.util.TreeSet<>();
        JSONObject squares = at[5] == null ? new JSONObject() : new JSONObject(at[5]);

        for (String point : squares.keySet()) road.add(String.valueOf(squares.get(point)));

        return java.util.Arrays.asList(at[3] == null ? at[0] : at[3], at[4], at[1], road);
    }

    /** Whether the setup changed since the point (MT-406): gestures save and clear the flag, so compare too. */
    boolean setupChangedSince()
    {
        AutonomySession autonomy = parent.getAutonomySession();

        return this.autonomyAsOpened != null && autonomy != null
            && (autonomy.edits().aGestureOvertookTheRailwaysPause()
                || !asOpenedKeepingTheTurns(autonomy).similar(autonomy.edits().snapshotSetup()));
    }

    /** Puts the setup and the trains back as pictured, turns kept (MT-406); null, or why not; `withoutAPoint` else. */
    String discardAutonomyWork(Supplier<String> withoutAPoint)
    {
        AutonomySession autonomy = parent.getAutonomySession();

        String failed;

        Map<String, String[]> standingBefore = railwayAsPictured(false);
        Set<String> turned = trainsTurnedSince(autonomy);

        if (this.autonomyAsOpened == null || autonomy == null) failed = withoutAPoint.get();
        else if (!autonomy.edits().restoreSetup(this.autonomyAsOpened)) failed = I18n.t("autosetup.log.restoreFailedAfterCancel");
        else failed = null;

        // At once, or a fold would write the discarded edit back
        if (failed == null && autonomy != null)
        {
            Object before = parent.getModel().getAutoLayoutIfLoaded();

            parent.rebuildRunningLayoutFromSetup(standingBefore);

            org.traincontrol.automation.Layout rebuilt = parent.getModel().getAutoLayoutIfLoaded();

            turnAgain(autonomy, turned, rebuilt != before ? rebuilt : null);
        }

        return failed;
    }

    /** Cancel: the setup back as pictured, each train turned since kept turned and stood so on the railway. */
    void undoAutonomyEdits()
    {
        if (this.autonomyAsOpened == null) return;

        AutonomySession autonomy = parent.getAutonomySession();
        Map<String, String[]> standing = railwayAsPictured(true);

        // The track first: the restore's rebuild fits the setup to the page and saves it (OB-678)
        try
        {
            this.pageAsOpened.putOn(this.page.get());
        }
        catch (IOException ex)
        {
            parent.getModel().log(ex);
        }

        if (autonomy != null && !autonomy.edits().restoreSetup(asOpenedKeepingTheTurns(autonomy)) && parent.getModel() != null)
        {
            parent.getModel().logf(java.util.logging.Level.SEVERE, "autosetup.log.restoreFailedAfterCancel");
        }
        else if (autonomy != null)
        {
            parent.standTheTrainsBack(standing);
        }

        this.autonomyAsOpened = null;
    }

    /** Turns each train turned since the picture where the restored setup and railway have it, and saves. */
    private void turnAgain(AutonomySession autonomy, Set<String> trains,
        org.traincontrol.automation.Layout railway)
    {
        if (trains.isEmpty()) return;

        for (String train : trains) autonomy.trains().flipFacing(train, railway);

        remember.accept(autonomy);

        parent.autonomySetupChanged();
    }
}
