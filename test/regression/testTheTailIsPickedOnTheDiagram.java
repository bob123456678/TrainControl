package regression;

import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import org.json.JSONArray;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Edge;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import static org.traincontrol.automation.StandingTrains.namesOfRoad;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Components;
import support.CoveredMarks;
import support.Display;
import support.EditorWindow;
import support.FastSimulation;
import support.FrozenEditor;
import support.FrozenWindowTest;
import support.LogTap;
import support.MainWindow;
import support.Menus;
import support.Mouse;
import support.PopupShape;
import support.Questions;
import support.Reflect;
import support.RunningRoute;
import support.SourceOf;
import support.StandingTrain;
import support.StationDoors;

/**
 * The tail question is put on the diagram: the sensors are lit, and a click on one answers it (FR-100).
 *
 * On the frozen railway (OB-111): a five-unit train at Tunnel from the north has reached TunnelPre on the one rail and
 * 12,7 on the other, both on 1 - Main.  The question is asked off the event thread so the test can click.
 *
 * MUTATION: ask with the list again, and the click answers nothing.
 *
 * @author Adam
 */
public class testTheTailIsPickedOnTheDiagram extends FrozenWindowTest
{
    /** The copy of Tunnel a train from the north stands on. */
    private static final String TUNNEL = "Tunnel (southbound)";

    /** The trains the claim made, deleted after it, and how many the class has made: a deleted one may still be in the setup. */
    private static final List<Locomotive> made = new ArrayList<>();
    private static int trainsMade;

    /** The length 75 407 DB had, where the claim made it five units long. */
    private static Integer hisLengthWas;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("clicking the diagram needs a display");

        LogTap.listen();

        use(FrozenEditor.window("live-snapshot"), "precondition: the window has no autonomy setup");

        settleTheTiles();
    }

    /** No question, window or train of a claim is left for the next. */
    @AfterMethod(alwaysRun = true)
    public void leaveNothingWaiting() throws Exception
    {
        endTheClaim();
    }

    private static void endTheClaim() throws Exception
    {
        cancelTheQuestion();

        MainWindow.answerThePlacement(null, null, null);

        Questions.closeAll();

        if (editor != null)
        {
            MainWindow.set(ui, "openEditor", null);

            FrozenEditor.dispose(editor);

            editor = null;
        }

        if (hisLengthWas != null)
        {
            model.getLocByName("75 407 DB").setTrainLength(hisLengthWas);

            takeOff(model.getLocByName("75 407 DB"));

            hisLengthWas = null;
        }

        if (tunnel() != null)
        {
            tunnel().setLocomotive(null);
            tunnel().setArrivedFrom(null);
            tunnel().setArrivedAlong(null);
        }

        for (Locomotive train : made) model.deleteLoc(train.getName());

        made.clear();
    }

    private static void takeOff(Locomotive train)
    {
        Components.run(() ->
        {
            Point at = model.getAutoLayout().getLocomotiveLocation(train);

            if (at != null) model.getAutoLayout().moveLocomotive(null, at.getName(), false);
        });
    }

    // ---------------------------------------------------------------- on the diagram, or as the list

    /**
     * The list, not the diagram, where a choice's sensor is on another page or is not drawn (FR-100): a square nobody
     * can see cannot be clicked.
     *
     * MUTATION: drop either half of `putsTheQuestionOnTheDiagram`, and this fails.
     */
    @Test
    public void testAChoiceOnAnotherPageOrNotDrawnKeepsTheList()
    {
        TileKey train = new TileKey("1 - Main", 5, 5);
        TileKey near = new TileKey("1 - Main", 2, 2);
        TileKey far = new TileKey("2 - Bottom", 3, 3);

        assertTrue(TailCrossedPrompt.putsTheQuestionOnTheDiagram(train, java.util.Arrays.asList(near,
            new TileKey("1 - Main", 7, 5)), square -> true), "precondition: two sensors on the train's own page, both"
            + " drawn, are not put on the diagram");

        assertFalse(TailCrossedPrompt.putsTheQuestionOnTheDiagram(train, java.util.Arrays.asList(near, far),
            square -> true), "a question with one of its sensors on another page was put on the diagram - Adam, FR-100:"
            + " \"only show the list if there are options on another page\"");

        assertFalse(TailCrossedPrompt.putsTheQuestionOnTheDiagram(train, java.util.Arrays.asList(near,
            new TileKey("1 - Main", 7, 5)), square -> !square.equals(near)), "a question with a sensor that is drawn"
            + " nowhere was put on the diagram, where it cannot be clicked");
    }

    @Test
    public void testAClickOnALitSensorAnswersTheQuestion() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        Future<TailCrossedPrompt.Answer> asked = ask(q);

        awaitTheLight(q);

        Mouse.click(q.label);

        TailCrossedPrompt.Answer answer = answerTo(asked);

        assertNotNull(answer, "TunnelPre's tile was clicked on the diagram and the tail question is still waiting - it was not"
            + " put on the diagram.  Adam, FR-100: \"highlight possible squares on the diagram and ask the user to click one\"");

        assertTrue(answer.wasAnswered(), "the click on TunnelPre was taken as no answer");

        assertEquals(answer.getRoad(), q.tunnelPre.getRoad(), "the click on TunnelPre recorded another road");
    }

    /**
     * A double-click on a lit sensor answers the question and does not then flip the sensor (which an armed route
     * would act on).
     *
     * MUTATION: let the second click of a double-click reach the sensor, and this fails.
     */
    @Test
    public void testADoubleClickAnswersAndDoesNotFlipTheSensor() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        String sensor = q.tunnelPre.getFarthest().getS88();

        boolean before = model.getFeedbackState(sensor);

        Future<TailCrossedPrompt.Answer> asked = ask(q);

        awaitTheLight(q);

        try
        {
            // THE QUESTION IS ON THE DIAGRAM: TunnelPre lit (MT-574).
            assertTrue(q.label.isFlashOutstanding(), "precondition: TunnelPre is not lit while the tail question waits,"
                + " so the lights going out below would say nothing");

            doubleClick(q.label);

            TailCrossedPrompt.Answer answer = asked.get(10, TimeUnit.SECONDS);

            assertTrue(answer.wasAnswered(), "precondition: the click on TunnelPre did not answer the question");

            // THE TAIL BACK TO TUNNELPRE (MT-574): the road the placement draws the tail along.
            assertEquals(answer.getRoad(), q.tunnelPre.getRoad(), "the double-click on TunnelPre recorded another road, so"
                + " the tail is drawn somewhere else (MT-574)");

            Components.drain(4);

            // AND THE LIGHTS GO OUT (MT-574).
            assertFalse(q.label.isFlashOutstanding(), "TunnelPre is still lit after the double-click answered the tail"
                + " question (MT-574)");

            assertEquals(model.getFeedbackState(sensor), before, "the second click of a double-click on TunnelPre, the"
                + " sensor that answered the tail question, flipped the sensor - a faked occupancy change (TDU-B3)");

            // AND ONLY THAT DOUBLE-CLICK: a later one on the same sensor, with nothing asked, flips it and flips
            // it back, as a double-click on a sensor always has - the guard is put down once its double-click is over.
            doubleClick(q.label);

            Components.drain(4);

            assertEquals(model.getFeedbackState(sensor), before, "a later double-click on TunnelPre, with no question"
                + " waiting, flipped it once and not back - the answering click's guard was never put down, and the"
                + " sensor is left showing a change nobody made (TDU2-C1)");
        }
        finally
        {
            model.setFeedbackState(sensor, before);
        }
    }

    private static void doubleClick(LayoutLabel label)
    {
        Mouse.click(label, MouseEvent.BUTTON1, 2, 0);
    }

    /**
     * A click on a square that is not one of the lit sensors does not answer the question, and lights the sensors
     * again to say where to click.
     *
     * MUTATION: drop the `DiagramHighlights.hold` call that ends `TailCrossedPrompt.DiagramPick.clicked`, and this
     * fails.
     */
    @Test
    public void testAClickAwayFromTheLitSensorsLightsThemAgain() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        LayoutLabel elsewhere = aSquareNotOffered();

        Future<TailCrossedPrompt.Answer> asked = ask(q);

        awaitTheLight(q);

        assertTrue(q.label.isFlashOutstanding(), "precondition: TunnelPre is not lit while the tail question waits");

        Components.run(q.label::endFlash);

        assertFalse(q.label.isFlashOutstanding(), "precondition: the light did not go out");

        Mouse.click(elsewhere);

        Components.drain(4);

        assertFalse(asked.isDone(), "a click away from the lit sensors answered the question");

        assertTrue(q.label.isFlashOutstanding(), "a click away from the lit sensors did not light them again");

        Mouse.click(q.label);

        assertTrue(asked.get(10, TimeUnit.SECONDS).wasAnswered(), "the click on TunnelPre did not answer afterwards");
    }

    /** A point's square drawn on the diagram that the question at Tunnel does not offer. */
    private static LayoutLabel aSquareNotOffered()
    {
        Set<LayoutLabel> lit = new HashSet<>();

        for (TailCrossedPrompt.Choice choice : choicesAtTunnel())
        {
            lit.addAll(ui.getDiagramTileRegistry().labelsFor(setup().getStationIndex().squareOf(choice.getFarthest())));
        }

        for (TileKey square : setup().getReducer().getPoints().keySet())
        {
            for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(square))
            {
                if (!lit.contains(label)) return label;
            }
        }

        throw new AssertionError("precondition: no square on the diagram is away from the lit ones");
    }

    /**
     * Asked on the event thread, as every placement door asks it, the question waits in a secondary loop and a click
     * answers it; the other claims ask off the event thread, which is the latch branch.
     *
     * MUTATION: leave the secondary loop without exiting it on the answer, and this fails.
     */
    @Test
    public void testAQuestionAskedOnTheEventThreadIsAnsweredByAClick() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        FutureTask<TailCrossedPrompt.Answer> asked = new FutureTask<>(q::ask);

        SwingUtilities.invokeLater(asked);

        awaitTheLight(q);

        Mouse.click(q.label);

        TailCrossedPrompt.Answer answer = answerTo(asked);

        assertNotNull(answer, "asked on the event thread, the tail question was not answered by a click on TunnelPre"
            + " - the secondary loop did not hand the answer back");

        assertTrue(answer.wasAnswered(), "the click on TunnelPre was taken as no answer");

        assertEquals(answer.getRoad(), q.tunnelPre.getRoad(), "the click on TunnelPre recorded another road");
    }

    /**
     * With an editor open the question is the list, not the main window's diagram: the editor's squares are lit too
     * and do not take the click.
     *
     * MUTATION: put the question on the diagram with an editor open, and this fails.
     */
    @Test
    public void testWithAnEditorOpenTheQuestionIsTheList() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        openAnEditor();

        ask(q);

        awaitTheQuestion();

        assertNull(armed(), "with an editor open the tail question was put on the main window's diagram, which"
            + " the editor's squares do not answer (TDU-C1)");
    }

    /**
     * The tail question offers Cancel and no "Not known", on the diagram and as the list (Adam: "drop not known, keep
     * cancel").  Cancel is no answer in both, so a train keeps whatever road it had.
     *
     * MUTATION: put Not known back on either, and this fails.
     */
    @Test
    public void testTheQuestionOffersCancelAndNoNotKnown() throws Exception
    {
        final TunnelQuestion q = tunnelQuestion();

        final String notKnown = I18n.t("autosetup.ui.tailCrossedNotKnown");
        final String cancel = I18n.t("ui.cancel");

        // ON THE DIAGRAM
        Future<TailCrossedPrompt.Answer> asked = ask(q);

        JDialog prompt = awaitTheQuestion();

        List<String> buttons = Components.all(prompt.getContentPane(), JButton.class, null).stream().map(JButton::getText)
            .collect(Collectors.toList());

        AbstractButton cancelButton = Components.withText(prompt.getContentPane(), cancel);

        assertFalse(buttons.contains(notKnown), "the tail question on the diagram still offers \"" + notKnown + "\": "
            + buttons + " - Adam: \"drop not known, keep cancel\"");

        assertNotNull(cancelButton, "the tail question on the diagram offers no Cancel: " + buttons);

        Components.run(cancelButton::doClick);

        assertFalse(asked.get(10, TimeUnit.SECONDS).wasAnswered(), "Cancel on the diagram was taken as an answer");

        // AS THE LIST, with an editor open
        openAnEditor();

        Future<TailCrossedPrompt.Answer> listed = ask(q);

        JOptionPane list = awaitTheList();

        List<String> options = Arrays.stream(list.getOptions()).map(String::valueOf).collect(Collectors.toList());

        assertFalse(options.contains(notKnown), "the tail question as the list still offers \"" + notKnown + "\": "
            + options);

        assertTrue(options.contains(cancel), "the tail question as the list offers no Cancel: " + options);

        Components.run(() -> list.setValue(cancel));

        assertFalse(listed.get(10, TimeUnit.SECONDS).wasAnswered(), "Cancel on the list was taken as an answer");
    }

    /**
     * The tail question as the list, with an editor open, is no wider than about 640 px: its sentence wraps, where its
     * HTML had no width and the question was over 1,000 px wide.
     *
     * MUTATION: take the width off the question's HTML, and this fails.
     */
    @Test
    public void testTheListQuestionFitsTheScreen() throws Exception
    {
        TunnelQuestion q = tunnelQuestion();

        openAnEditor();

        Future<TailCrossedPrompt.Answer> listed = ask(q);

        JOptionPane list = awaitTheList();

        PopupShape shown = PopupShape.of(list);

        Components.run(() -> list.setValue(I18n.t("ui.cancel")));

        listed.get(10, TimeUnit.SECONDS);

        assertTrue(shown.sentence.startsWith(I18n.t("autolayout.ui.askTailCrossed").split("\\{0\\}")[0].trim()),
            "precondition: this is not the tail question: " + shown);

        assertTrue(shown.width <= PopupShape.MAX_WIDTH, "the tail question is " + shown.width + " px wide: " + shown);
    }

    // ---------------------------------------------------------------- answered late

    /**
     * A tail question answered after the square has changed writes nothing onto whatever stands there by then (FR-100):
     * Cancel must not write the first train's (empty) road over a second train's driven one.
     *
     * MUTATION: write the answer without asking whether the placement still stands, and this fails.
     */
    @Test
    public void testALateAnswerDoesNotWriteOverAnotherTrain() throws Exception
    {
        Locomotive first = aTrain("TDU2-A1 first");
        Locomotive second = aTrain("TDU2-A1 second");

        final List<Edge> driven = tunnelQuestion().tunnelPre.getRoad();

        cancelLate(first, () ->
        {
            // WHILE IT WAITS: train B on the same copy, with the road it drove in by - TunnelPre's.
            putAtTunnel(second, driven);

            assertEquals(tunnel().getArrivedAlong(), driven, "precondition: the second train's road did not take");
        });

        assertEquals(tunnel().getArrivedAlong(), driven, "the first train's tail question, answered after a second"
            + " train came to Tunnel on the same copy, wrote over the second train's road - its tail then stops at the"
            + " switch and another train can be routed into it (TDU2-A1)");
    }

    /**
     * While the tail question waits, the setup on disk already has the train where it was put (OB-305), so a crash in
     * the wait loses nothing.
     *
     * MUTATION: save only after the answer again, and this fails.
     */
    @Test
    public void testThePlacementIsOnDiskWhileTheQuestionWaits() throws Exception
    {
        final String name = "OB-305 train";

        cancelLate(aTrain(name), () -> assertNotNull(onDisk(name), "while the tail question waits, the setup on disk does"
            + " not have " + name + " where the paste put it - a crash now would start the next session without it (OB-305): "
            + fileOfTheSetup()));
    }

    /**
     * Another configuration loaded in the wait, holding the same train on the same copy: the answer follows the train,
     * into the configuration loaded now and onto the railway running (Adam: *"Follow the train."*).
     *
     * MUTATION: ask whether the configuration is the one the question was asked in, and this fails.
     */
    @Test
    public void testAnAnswerFollowsTheTrainIntoAnotherConfiguration() throws Exception
    {
        final Locomotive train = aTrain("TDU4-C1 train");

        final AutonomySession session = setup();
        final String was = session.getStore().getActiveConfiguration();
        final String copy = "TDU4-C1 copy";

        try
        {
            List<Edge> clicked = clickLate(train, () ->
            {
                // A COPY OF THE CONFIGURATION AS IT STANDS - the train at Tunnel, from the north, no road - and loaded.
                session.getStore().configurationFiles().createConfiguration(copy, was);

                load(copy);

                Components.drain(4);

                assertEquals(setup().getStore().getActiveConfiguration(), copy, "precondition: the copy was not loaded");

                assertTrue(tunnel() != null && tunnel().getCurrentLocomotive() == train && "N".equals(tunnel().getArrivedFrom())
                    && tunnel().getArrivedAlong() == null, "precondition: the copy does not hold the same train on Tunnel from"
                    + " the north with no road");
            });

            assertNotNull(setup().trains().getArrivedAlong(square("Tunnel")), "the answer was dropped when another"
                + " configuration was loaded in the wait, though the train stands there as it did (TDD5-C1: \"Follow the"
                + " train.\")");

            assertEquals(namesOfRoad(tunnel().getArrivedAlong()), namesOfRoad(clicked), "the running railway's copy"
                + " does not hold the road the operator gave, so the track beyond the switch is free under the tail"
                + " (TDD5-C1)");
        }
        finally
        {
            // The train off first, so that the load finds none to bring along
            endTheClaim();

            load(was);

            setup().getStore().configurationFiles().deleteConfiguration(copy);
        }
    }

    /**
     * The setup replaced in the wait - what closing the track-diagram editor does: the answer is not written, the new
     * railway's copy keeps no road, and the old setup is not saved over the new one's file.
     *
     * MUTATION: write where the session is not the window's any more, or save it, and this fails.
     */
    @Test
    public void testAnAnswerAfterTheSetupIsReplacedIsNotWritten() throws Exception
    {
        final AutonomySession before = setup();
        final long[] saved = new long[1];

        clickLate(aTrain("TDU4-C2 train"), () ->
        {
            readTheSetupAgain();

            Components.drain(4);

            assertTrue(setup() != before, "precondition: the setup was not replaced");

            saved[0] = fileOfTheSetup().lastModified();

            // A file's time is only told apart from one a second later
            Thread.sleep(1100);
        });

        assertNull(tunnel().getArrivedAlong(), "an answer given after the setup was replaced was written to the"
            + " new railway's copy, through a setup nothing reads (TDU4-C4)");

        assertEquals(fileOfTheSetup().lastModified(), saved[0], "the setup replaced in the wait was saved over the new one's"
            + " file, with the reconciling save the reset avoids (TDU4-C2)");
    }

    /**
     * The facing is written before the question, so an answer dropped in the wait does not take it with it.
     *
     * MUTATION: write the facing with the road, after the question, and this fails.
     */
    @Test
    public void testTheFacingIsWrittenBeforeTheQuestion() throws Exception
    {
        setup().trains().setFacing(square("Tunnel"), null);

        // TAKEN OFF IN THE WAIT: the answer is dropped.
        cancelLate(aTrain("TDU4-C4 facing"), () -> model.getAutoLayout().moveLocomotive(null, TUNNEL, true));

        assertNotNull(setup().trains().getFacing(square("Tunnel")), "a paste whose tail answer was dropped recorded no"
            + " facing - it waited for the answer, which only the road should (TDU3-C1)");
    }

    /**
     * A dropped ANSWER is logged, naming the train and the square; a Cancel of a question made stale is not.
     *
     * MUTATION: log every dropped reply, or none, and this fails.
     */
    @Test
    public void testOnlyADroppedAnswerIsLogged() throws Exception
    {
        Locomotive train = aTrain("TDU4-C3 log");

        String dropped = answerDropped(train);

        // CANCELED: nothing to say.
        cancelLate(train, () -> tunnel().setArrivedFrom("S"));

        assertFalse(LogTap.logged().contains(dropped), "a Cancel of a question made stale in the wait was logged as an"
            + " answer not recorded (TDU4-C3)");

        takeOff(train);

        // ANSWERED: said, naming the square as the diagram does.
        clickLate(train, () -> tunnel().setArrivedFrom("S"));

        String logged = LogTap.logged();

        assertTrue(logged.contains(dropped), "an answer dropped because the train was turned in the wait was not"
            + " logged, naming the train and Tunnel (TDU4-C3): " + logged.substring(0, Math.min(400, logged.length()))
            + " - looked for: " + dropped);
    }

    /**
     * The configuration renamed in the wait (the railway not rebuilt) keeps the answer: the same setup under a new
     * name.
     *
     * MUTATION: ask for anything beyond the session - the configuration's name, the railway running - and this fails
     * (the answer follows the train).
     */
    @Test
    public void testARenameInTheWaitKeepsTheAnswer() throws Exception
    {
        final AutonomyCompanionStore store = setup().getStore();
        final String was = store.getActiveConfiguration();
        final String renamed = was + " TDU5-C1";

        try
        {
            List<Edge> clicked = clickLate(aTrain("TDU5-C1 train"), () ->
            {
                store.configurationFiles().renameConfiguration(was, renamed);

                assertEquals(store.getActiveConfiguration(), renamed, "precondition: the rename did not take");
            });

            assertEquals(namesOfRoad(tunnel().getArrivedAlong()), namesOfRoad(clicked), "the answer was dropped after"
                + " the configuration was only renamed in the wait - the railway was not rebuilt, and the train's tail now"
                + " stops at the switch (TDU5-C1)");
        }
        finally
        {
            if (renamed.equals(store.getActiveConfiguration())) store.configurationFiles().renameConfiguration(renamed, was);
        }
    }

    /**
     * An answer given after the running railway was rebuilt reaches the railway: the door must ask the running
     * railway's copy, not the one it placed the train on, or the railway's own Tunnel never gets the road.
     *
     * MUTATION: ask the copy the door placed the train on, or the railway it held before the question, rather than the
     * running railway's, and this fails.
     */
    @Test
    public void testAnAnswerAfterARebuildReachesTheRailway() throws Exception
    {
        final Locomotive train = aTrain("TDU3-B1 train");
        final Point before = tunnel();

        List<Edge> clicked = clickLate(train, () ->
        {
            // WHAT A SETUP CHANGE FROM THE DIAGRAM POSTS.
            Components.run(() -> ui.rebuildRunningLayoutFromSetup());

            Components.drain(4);

            assertTrue(tunnel() != null && tunnel() != before, "precondition: the rebuild did not build a new Tunnel copy");

            assertTrue(tunnel().getCurrentLocomotive() == train, "precondition: the rebuild did not put the train back"
                + " on Tunnel");
        });

        assertEquals(namesOfRoad(tunnel().getArrivedAlong()), namesOfRoad(clicked), "TunnelPre was clicked after"
            + " the railway was rebuilt, and the railway's Tunnel copy did not get the road - the train's tail stops at"
            + " the switch and another train can be routed into it (TDU3-B1)");

        // AND IN THE NEW RAILWAY'S OWN EDGES: the answer's road is the old railway's, whose edges end at
        // copies nothing runs on any more.
        assertMadeOfTheRailwayNow(tunnel().getArrivedAlong(), "the road written after a rebuild is made of the old railway's"
            + " edges, not the running railway's (TDU4-C4): ");
    }

    private static void assertMadeOfTheRailwayNow(List<Edge> road, String failure)
    {
        for (Edge edge : road) assertTrue(model.getAutoLayout().getEdge(edge.getName()) == edge, failure + edge.getName());
    }

    /**
     * The same train on the copy, from the same side, with a road it did not have when the question was asked: a late
     * Cancel leaves that road (the road condition alone).
     *
     * MUTATION: drop the road from `placementStillStands`, and this fails.
     */
    @Test
    public void testALateAnswerLeavesTheRoadARunBroughtTheSameTrainBy() throws Exception
    {
        final String[] driven = new String[1];

        cancelLate(aTrain("TDD3-C7 road"), () ->
        {
            // THE ROAD ALONE: the same train, the same side, and the road a run drove it back in by.
            tunnel().setArrivedAlong(tunnelQuestion().tunnelPre.getRoad());

            driven[0] = namesOfRoad(tunnel().getArrivedAlong());
        });

        assertEquals(namesOfRoad(tunnel().getArrivedAlong()), driven[0], "a late Cancel wrote over the road a run"
            + " brought the same train back by - its tail stops at the switch (TDD3-C7)");
    }

    /**
     * Another train put on the copy by hand, with no road, the same side: a late click on TunnelPre does not give it
     * the first train's road (the train condition alone).
     *
     * MUTATION: drop the train from `placementStillStands`, and this fails.
     */
    @Test
    public void testALateAnswerDoesNotGiveAnotherTrainItsRoad() throws Exception
    {
        Locomotive first = aTrain("TDD3-C7 first");
        Locomotive second = aTrain("TDD3-C7 second");

        clickLate(first, () -> putAtTunnel(second, null));

        assertNull(tunnel().getArrivedAlong(), "the first train's late answer gave the second train, put on the"
            + " copy by hand, the first train's road (TDD3-C7)");
    }

    /**
     * The same train, turned in the wait: a late click on TunnelPre - a road for a train that came in from the north -
     * is not written for a train now recorded from the south (the side condition alone).
     *
     * MUTATION: drop the side from `placementStillStands`, and this fails.
     */
    @Test
    public void testALateAnswerIsNotWrittenForTheOtherSide() throws Exception
    {
        clickLate(aTrain("TDD3-C7 side"), () -> tunnel().setArrivedFrom("S"));

        assertNull(tunnel().getArrivedAlong(), "a late click on TunnelPre was written for a train recorded"
            + " since as having come in from the other side (TDD3-C7)");
    }

    /**
     * A tail answer given after the placement changed is written where the train now stands, or not at all (MT-576),
     * driven by the gestures its steps make.  (a) While it waits, a setting on another station is changed from the
     * right-click, which rebuilds the railway, and TunnelPre is clicked: the new railway's Tunnel gets the road.
     * (b) The train is taken off Tunnel with its right-click Remove: the question ends, and nothing is written or logged
     * (OB-636).
     *
     * MUTATION: write the answer to the copy the paste placed the train on, or write it after the train was taken off,
     * and this fails.
     */
    @Test
    public void testTheLateAnswersOfMT576ByTheirGestures() throws Exception
    {
        final Locomotive train = hisTrainFiveUnitsLong();

        final TileKey tunnel = square("Tunnel");
        final TileKey other = square("BottomMainB");

        // STEP 1: a length of 5, standing on BottomMainB, then cut and pasted at Tunnel from the north.
        standAloneOn(other, train);

        Future<?> pasted = cutAndPasteAtTunnel(other);

        // (a) STEP 2: a setting on another station, from the diagram's right-click - BottomMainB's "Can Be Chosen in
        // Full Autonomy" - which rebuilds the railway.
        final Point before = tunnel();

        flipAutoDestination(other);

        assertTrue(Components.waitFor(() -> tunnel() != null && tunnel() != before, 20000), "precondition: changing"
            + " BottomMainB's setting from the diagram did not rebuild the railway, so the answer is not late in the way the"
            + " steps make it");

        assertTrue(tunnel().getCurrentLocomotive() == train, "precondition: the rebuild did not put 75 407 DB back on"
            + " Tunnel");

        // STEP 3: TunnelPre clicked.
        clickTunnelPre();

        awaitThePasteDone(pasted);

        assertEquals(namesOfRoad(tunnel().getArrivedAlong()), namesOfRoad(tunnelQuestion().tunnelPre.getRoad()), "TunnelPre was"
            + " clicked after a setting was changed from the diagram, and the railway's Tunnel did not get the road to TunnelPre"
            + " - the grey behind Tunnel stops short (MT-576 step 3)");

        assertMadeOfTheRailwayNow(tunnel().getArrivedAlong(), "the road written after the rebuild is made of the old railway's"
            + " rails (MT-576 step 3): ");

        // STEP 4: the setting put back.
        flipAutoDestination(other);

        // (b) STEP 5: pasted at Tunnel from the north again, the question waiting.
        Future<?> again = cutAndPasteAtTunnel(tunnel);

        int from = LogTap.logged().length();

        // STEP 6: taken off Tunnel with its right-click Remove.
        removeFromTheDiagram(tunnel, train);

        awaitThePasteDone(again);

        assertTrue(tunnel().getCurrentLocomotive() == null, "precondition: 75 407 DB is still on Tunnel after Remove");

        List<Edge> road = tunnel().getArrivedAlong();

        assertTrue(road == null || road.isEmpty(), "a road was written behind Tunnel after 75 407 DB was taken off"
            + " while its tail question waited (MT-576): " + (road == null ? "none" : namesOfRoad(road)));

        assertFalse(loggedSince(from).contains(answerDropped(train)), "the log says an answer was not recorded, and nobody"
            + " gave one: the question ended with its train (OB-636)");
    }

    /**
     * An answer given after an editor was opened in the wait is not written into the setup, and the log says why: the
     * editor's Cancel would silently take the road back out.  His 75 407 DB, a train of length 5 pasted at Tunnel from
     * the north; the autonomy editor opened as Autonomy > Edit Autonomy opens it; TunnelPre clicked.
     *
     * MUTATION: write the late answer whatever opened in the wait, and this fails.
     */
    @Test
    public void testAnAnswerAfterAnEditorOpenedIsNotWritten() throws Exception
    {
        final Locomotive train = hisTrainFiveUnitsLong();

        final TileKey tunnel = square("Tunnel");
        final TileKey other = square("BottomMainB");

        standAloneOn(other, train);

        Future<?> pasted = cutAndPasteAtTunnel(other);

        String roadBefore = setup().trains().getArrivedAlong(tunnel);

        // THE EDITOR, OPENED WHILE THE QUESTION WAITS.
        Window opened = openTheAutonomyEditor(tunnel.getPage());

        try
        {
            Components.drain(6);

            int from = LogTap.logged().length();

            clickTunnelPre();

            awaitThePasteDone(pasted);

            assertEquals(setup().trains().getArrivedAlong(tunnel), roadBefore, "TunnelPre, clicked after an editor"
                + " was opened in the wait, was written into the setup the editor holds a copy of - its Cancel would take it"
                + " back out (RLU-C9)");

            String dropped = I18n.f("autolayout.ui.logTailAnswerDroppedEditorOpened", train.getName(), "Tunnel");

            assertTrue(loggedSince(from).contains(dropped), "the log does not say the answer was not recorded"
                + " because an editor was opened while the question waited (RLU-C9): " + loggedSince(from));
        }
        finally
        {
            EditorWindow.closeAnsweringYes(ui, opened);
        }
    }

    // ---------------------------------------------------------------- the doors, read from source

    /**
     * The paste door reads every part of its landing before the question is asked: a second Control+V in the wait
     * writes the same fields for its own train.  Asked of the source, since the wait cannot be held open.
     *
     * MUTATION: read any of them after the question again, and this fails.
     */
    @Test
    public void testThePasteReadsItsLandingBeforeTheQuestionIsAsked() throws Exception
    {
        String body = SourceOf.withoutComments(SourceOf.declaration(PASTE_DOOR));

        int asked = body.indexOf(RECORDS);

        assertTrue(asked > 0, "precondition: the paste door no longer asks the tail question");

        String after = body.substring(asked);

        for (String field : new String[] {"tailAtTheLanding", "roadBeforeTheLanding", "squareBeforeTheLanding",
            "sideBeforeTheLanding", "facingAtTheLanding", "facingChosenAtTheLanding"})
        {
            assertFalse(after.contains(field), "the paste door reads " + field + " after the tail question, which a second"
                + " paste made while the question waits overwrites (TDU-B2)");
        }
    }

    /** The paste door: the window's method that remembers where a pasted train was put. */
    private static final String PASTE_DOOR = "private void rememberPlacement(";

    /** The door that puts a train down and asks the tail question: the diagram's one placement (FR-331). */
    private static final String[] PLACEMENT_DOORS = {PASTE_DOOR};

    /** What each door does once its train is down: the tail's side, the save, the question and its answer. */
    private static final String RECORD_TAIL = "static boolean recordTheTail(";

    /** A door's call of it. */
    private static final String RECORDS = "TailCrossedPrompt.recordTheTail(";

    /** Asserts that every placement door goes through `recordTheTail`, and answers its source. */
    private static String recordTheTail()
    {
        for (String door : PLACEMENT_DOORS)
        {
            assertTrue(SourceOf.declaration(door).contains(RECORDS), door + " no longer records the tail through"
                + " TailCrossedPrompt.recordTheTail, so it keeps its own copy of the late-answer rules");
        }

        return SourceOf.declaration(RECORD_TAIL);
    }

    /**
     * The right-click door keeps every late-answer rule the paste door is claimed for above: the facing written before
     * the question, the save skipped for a setup let go, only an answer logged, the square named as the diagram names
     * it, and a write only where the answer goes somewhere.  Read from source.
     *
     * MUTATION: undo any of the five at the door, and this fails naming it.
     */
    @Test
    public void testTheOtherDoorsKeepTheLateAnswerRules() throws Exception
    {
        String[][] doors = {
            {PASTE_DOOR, "session.trains().setFacing(tile,", "if (!setupStands) return;"}};

        // At each door: the facing before the question, and the door's own save guarded.
        for (String[] door : doors)
        {
            String source = SourceOf.declaration(door[0]);

            int asked = source.indexOf(RECORDS);

            assertTrue(asked > 0, "precondition: " + door[0] + " no longer asks the tail question");

            int facing = source.indexOf(door[1]);

            assertTrue(facing > 0 && facing < asked, door[0] + " writes the facing after the tail question, where a"
                + " dropped answer takes it with it (TDU3-C1)");

            int save = source.indexOf("session.save()", asked);
            int guard = source.lastIndexOf(door[2], save);

            assertTrue(save > 0 && guard > asked, door[0] + " saves a setup the window let go in the wait (TDU4-C2)");
        }

        // And in the helper both go through, the rest.
        String source = recordTheTail();

        int asked = source.indexOf("askAfterPlacement(");

        assertTrue(asked > 0, "precondition: " + RECORD_TAIL + " no longer asks the tail question");

        // THE WRITE WAITS ON WHERE THE ANSWER GOES: nothing is written where it goes nowhere.
        int where = source.indexOf("whereTheAnswerGoes(", asked);
        int write = source.indexOf("setArrivedAlong(", where);

        String between = where > 0 && write > where ? source.substring(where, write) : "";

        assertTrue(between.contains("landing != null)") || between.contains("answersTo != null)"), RECORD_TAIL
            + " writes the tail question's answer without asking where it goes (TDU2-A1)");

        int noted = source.indexOf("noteADroppedAnswer(", asked);
        int answered = source.lastIndexOf("wasAnswered()", noted);

        assertTrue(noted > 0 && answered > asked, RECORD_TAIL + " logs a dropped reply that carried no answer (TDU4-C3)");

        String call = source.substring(noted, source.indexOf(";", noted));

        assertTrue(call.contains("baseNameOf("), RECORD_TAIL + " names the copy, not the square, when it logs a dropped"
            + " answer (TDU4-C3): " + call);

        // AND AN EDITOR OPENED IN THE WAIT LETS THE SETUP GO TOO.
        int stands = source.indexOf("setupStands =", asked);

        String rule = stands > 0 ? source.substring(stands, source.indexOf(";", stands)) : "";

        assertTrue(rule.contains("anEditorOpenedInTheWait()"), RECORD_TAIL + " writes a late answer into a setup that an"
            + " editor opened in the wait holds a copy of (RLU-C9): " + rule);
    }

    // ---------------------------------------------------------------- what ends the question, and what does not

    /**
     * The question goes with the window it hangs off: Station Settings, closed, or closed by the autonomy editor.
     *
     * MUTATION: drop `isShowing` from `DiagramPick.stillAsks`, and this fails.
     */
    @Test
    public void testTheQuestionGoesWithItsWindow() throws Exception
    {
        assertEndsIt("closing Station Settings", Door.STATION_SETTINGS, (tunnel, train) -> StationDoors.close(
            StationDoors.showing(StationSettingsWindow.class)));

        final Window[] opened = new Window[1];

        try
        {
            assertEndsIt("opening the autonomy editor", Door.STATION_SETTINGS, (tunnel, train) ->
                opened[0] = openTheAutonomyEditor(tunnel.getPage()));
        }
        finally
        {
            final Window closing = opened[0];

            if (closing != null)
            {
                SwingUtilities.invokeLater(() -> closing.dispatchEvent(new WindowEvent(closing, WindowEvent.WINDOW_CLOSING)));

                assertTrue(Components.waitFor(() -> !closing.isShowing(), 15000), "the editor did not close");
            }
        }
    }

    /**
     * The question goes with its train, whichever door takes it off the square: Remove on the right-click, a program's
     * move, or its deletion, after which the running railway may still name it.
     *
     * MUTATION: drop the square or `getLocByName` from `DiagramPick.stillAsks`, and this fails.
     */
    @Test
    public void testTheQuestionGoesWithItsTrain() throws Exception
    {
        assertEndsIt("Remove on the right-click", Door.CONTROL_V, (tunnel, train) -> removeFromTheDiagram(tunnel, train));

        assertEndsIt("a program's move", Door.CONTROL_V, (tunnel, train) -> moveToBottomMainB(train));

        assertEndsIt("deleting the train", Door.CONTROL_V, (tunnel, train) -> model.deleteLoc(train.getName()));
    }

    private static void moveToBottomMainB(Locomotive train)
    {
        moveTo(square("BottomMainB"), train);
    }

    /**
     * The click and the placement right after the train goes are not the question's: neither waits for the watch.
     *
     * MUTATION: drop `stillAsks` from `takesTheClick` or from `DiagramPick.of`, and this fails.
     */
    @Test
    public void testTheQuestionOfATrainThatWentTakesNothing() throws Exception
    {
        whileItWaits(Door.CONTROL_V, (tunnel, train) ->
        {
            final LayoutLabel label = tunnelQuestion().label;

            boolean taken = Components.onTheEventThread(() ->
            {
                moveToBottomMainB(train);

                return TailCrossedPrompt.takesTheClick(label, 1);
            });

            assertFalse(taken, "a click on the diagram went to the question of a train that is gone (OB-636)");
        });

        whileItWaits(Door.CONTROL_V, (tunnel, train) ->
        {
            final TunnelQuestion next = tunnelQuestion();
            final Object first = armed();

            Components.run(() ->
            {
                moveToBottomMainB(train);

                SwingUtilities.invokeLater(next::ask);
            });

            assertTrue(Components.waitFor(() -> armed() != null && armed() != first, 5000), "the next train's question was not"
                + " put on the diagram, for the question of a train that is gone (OB-636)");
        });
    }

    /**
     * The question goes with its setup: another configuration without the train loaded, the setup read again, as closing
     * the track diagram editor does, or Stop Using Autonomy.  Another configuration that holds the train keeps it
     * (testAnAnswerFollowsTheTrainIntoAnotherConfiguration).
     *
     * MUTATION: drop the session from `DiagramPick.stillAsks`, and this fails.
     */
    @Test
    public void testTheQuestionGoesWithItsSetup() throws Exception
    {
        final String was = setup().getStore().getActiveConfiguration();
        final String without = "OB-636 without the train";

        setup().getStore().configurationFiles().createConfiguration(without, was);

        try
        {
            assertEndsIt("loading another configuration", Door.CONTROL_V, (tunnel, train) ->
                Components.run(() -> ui.getAutonomyViewerPanel().load(without, true)));

            load(was);

            assertEndsIt("reading the setup again", Door.CONTROL_V, (tunnel, train) -> readTheSetupAgain());

            assertEndsIt("Stop Using Autonomy", Door.CONTROL_V, (tunnel, train) -> SwingUtilities.invokeLater(() ->
                ui.autonomyLifecycle().unloadAutonomy()));
        }
        finally
        {
            load(was);

            setup().getStore().configurationFiles().deleteConfiguration(without);
        }
    }

    /**
     * Renaming the train, or the station, ends nothing.
     *
     * MUTATION: compare the names the question was asked with in `DiagramPick.stillAsks`, and this fails.
     */
    @Test
    public void testARenameKeepsTheQuestion() throws Exception
    {
        whileItWaits(Door.CONTROL_V, (tunnel, train) ->
        {
            final Object asked = armed();

            name(tunnel, "Tunnel Two");

            try
            {
                assertFalse(Components.waitFor(() -> armed() != asked, 1000), "renaming the station ended the"
                    + " tail question");
            }
            finally
            {
                name(tunnel, "Tunnel");
            }

            assertTrue(model.renameLoc(train.getName(), train.getName() + " renamed"), "precondition: the train was not"
                + " renamed");

            assertFalse(Components.waitFor(() -> armed() != asked, 1000), "renaming the train ended its tail question");
        });
    }

    /**
     * The train sent off while Station Settings' question waits: the question ends by itself, and no edit is reported as
     * not applied, since nobody made one.
     *
     * MUTATION: drop `isAutonomyBusy` from `AutonomyEditorPanel.askWhereTheTailIsOnceBuilt`, and this fails.
     */
    @Test
    public void testARunThatEndsTheQuestionReportsNoEdit() throws Exception
    {
        whileItWaits(Door.STATION_SETTINGS, (tunnel, train) ->
        {
            final Layout railway = model.getAutoLayout();
            final int from = LogTap.logged().length();

            final List<Edge> path = railway.getPossiblePaths(train, false).stream().min(Comparator.comparing(List::size))
                .orElse(null);

            assertNotNull(path, "precondition: the train at Tunnel has nowhere to go");

            train.setPreferredSpeed(50);

            final boolean inTheTrip;

            try (FastSimulation fast = FastSimulation.unpace(railway))
            {
                Future<?> trip = inTheBackground(() -> railway.executePath(path, train, 50, null));

                assertTrue(Components.waitFor(() -> armed() == null, 60000), "the question outlived the trip");

                inTheTrip = ui.isAutonomyBusy();

                Components.waitFor(trip::isDone, 90000);
            }

            assertTrue(inTheTrip, "precondition: the question ended after the trip, not in it");

            assertFalse(loggedSince(from).contains(I18n.t("autosetup.log.setupEditNotApplied")),
                "a trip that ended the tail question logged a setup edit nobody made");
            assertFalse(ui.autonomyLifecycle().run().setupEditDeclined(), "a trip that ended the tail question left a setup"
                + " edit marked as not applied");

            Components.run(() -> ui.captureRunningLayout(true));

            final TileKey stands = setup().getStationIndex().squareOf(railway.getLocomotiveLocation(train));

            assertEquals(setup().trains().getLocomotiveNameAt(stands), train.getName(), "the setup does not"
                + " have the train where the trip left it");

            // Off the railway and the setup again, for the next claim
            removeFromTheDiagram(stands, train);
        });
    }

    /**
     * The question ends as its Cancel does after `what`: no window, no road written, nothing logged, and the next click
     * on TunnelPre is the sensor's.
     */
    private static void assertEndsIt(String what, Door placedBy, InTheWait inTheWait) throws Exception
    {
        whileItWaits(placedBy, (tunnel, train) ->
        {
            final TunnelQuestion q = tunnelQuestion();
            final String sensor = q.tunnelPre.getFarthest().getS88();
            final boolean before = model.getFeedbackState(sensor);
            final int from = LogTap.logged().length();

            inTheWait.run(tunnel, train);

            try
            {
                assertTrue(Components.waitFor(() -> tailQuestion() == null, 5000), what + " left the tail"
                    + " question's window up (OB-636)");

                assertTrue(Components.waitFor(() -> armed() == null, 5000), what + " left the tail question waiting with"
                    + " nothing to answer it in (OB-636)");

                Mouse.click(onTheMainWindow(q.square));

                assertEquals(model.getFeedbackState(sensor), !before, "after " + what + " a click on TunnelPre did not"
                    + " reach the sensor (OB-636)");

                assertFalse(loggedSince(from).contains(answerDropped(train)), what + " logged an answer nobody gave");

                Point now = model.getAutoLayoutIfLoaded() == null ? null : model.getAutoLayoutIfLoaded().getPoint(TUNNEL);

                assertTrue(now == null || now.getArrivedAlong() == null, what + " wrote a road nobody chose");
            }
            finally
            {
                model.setFeedbackState(sensor, before);
            }
        });
    }

    // ---------------------------------------------------------------- renamed in the wait (OB-668)

    /**
     * The train's own station renamed in the wait, once or twice, keeps the answer.
     *
     * MUTATION: ask the railway running for the old name in `whereTheAnswerGoes`, and this fails.
     */
    @Test
    public void testItsStationRenamedInTheWaitKeepsTheAnswer() throws Exception
    {
        final Set<TileKey> marked = assertRecordedAfter("nothing", Door.CONTROL_V, (tunnel, train) -> { });

        assertEquals(assertRecordedAfter("renaming the train's station in its own window", Door.STATION_SETTINGS,
            (tunnel, train) -> StationDoors.typeAndEnter(StationDoors.showing(StationSettingsWindow.class), "station.name",
                "Tunnel Two")), marked);

        assertEquals(assertRecordedAfter("renaming the station twice", Door.CONTROL_V, (tunnel, train) ->
        {
            rename(tunnel, "Tunnel Two");
            rename(tunnel, "Tunnel Three");
        }), marked);

        // And the train itself, its new name told to the window as in the program
        assertEquals(assertRecordedAfter("renaming the train", Door.STATION_SETTINGS, (tunnel, train) ->
        {
            Reflect.set(MarklinControlStation.class, model, "view", ui);

            try
            {
                Components.run(() -> model.renameLoc(train.getName(), train.getName() + " renamed"));
            }
            finally
            {
                Reflect.set(MarklinControlStation.class, model, "view", null);
            }
        }), marked);
    }

    /**
     * And so does a square of the road behind it: alone, with the train's station, or exchanging names with it.
     *
     * MUTATION: write the answer's road by its old names in `recordTheTail`, and this fails.
     */
    @Test
    public void testARoadRenamedInTheWaitKeepsTheAnswer() throws Exception
    {
        final Set<TileKey> marked = assertRecordedAfter("nothing", Door.CONTROL_V, (tunnel, train) -> { });

        final TileKey pre = tunnelQuestion().square;

        assertEquals(assertRecordedAfter("renaming TunnelPre", Door.CONTROL_V, (tunnel, train) ->
            rename(pre, "Before It")), marked);

        assertEquals(assertRecordedAfter("renaming both", Door.CONTROL_V, (tunnel, train) ->
        {
            rename(pre, "Before It");
            rename(tunnel, "Tunnel Two");
        }), marked);

        assertEquals(assertRecordedAfter("exchanging the two names", Door.CONTROL_V, (tunnel, train) ->
        {
            rename(tunnel, "Between");
            rename(pre, "Tunnel");
            rename(tunnel, "TunnelPre");
        }), marked);
    }

    /**
     * A route running while Station Settings' question is answered holds nothing back: the road reaches the disk.
     *
     * MUTATION: ask `aRunHoldsTheSetup` in `AutonomyEditorPanel.askWhereTheTailIsOnceBuilt`, and this fails.
     */
    @Test
    public void testAnAnswerWhileARouteRunsIsSaved() throws Exception
    {
        try
        {
            assertRecordedAfter("a route running", Door.STATION_SETTINGS, (tunnel, train) -> RunningRoute.aRouteRuns(ui, true));
        }
        finally
        {
            RunningRoute.aRouteRuns(ui, false);

            model.deleteRoute(RunningRoute.PROBE);
        }
    }

    /**
     * TunnelPre's click after `renamed` puts the tail where it does with nothing renamed: on the railway, on disk and in
     * the squares the diagram marks since the click, which it returns.
     */
    private static Set<TileKey> assertRecordedAfter(String what, Door placedBy, InTheWait renamed) throws Exception
    {
        final Set<TileKey> marked = new HashSet<>();

        // An earlier claim's load may still say which deleted train it left out, over this claim's picker
        Questions.closeAll();

        whileItWaits(placedBy, (tunnel, train) ->
        {
            final TunnelQuestion q = tunnelQuestion();
            final Object asked = armed();
            final int from = LogTap.logged().length();

            try
            {
                renamed.run(tunnel, train);

                CoveredMarks.settle(ui);

                final Set<TileKey> waiting = new HashSet<>(ui.washedSquares());

                Mouse.click(onTheMainWindow(q.square));

                assertTrue(Components.waitFor(() -> armed() == null, 5000), "the click did not answer the question");

                // MUTATION: in `TailCrossedPrompt.finish`, take out `watch.stop()`, and each question leaves a timer going
                assertFalse(((Timer) Reflect.get(asked.getClass(), asked, "watch")).isRunning(),
                    "the answered question goes on watching");

                Components.waitFor(() -> roadBehind(train) != null, 5000);

                assertNotNull(roadBehind(train), what + " while the tail question waited lost its answer (OB-668): "
                    + loggedSince(from));

                assertEquals(squaresOf(roadBehind(train)), squaresOf(q.tunnelPre.getRoad()), what + " recorded another road"
                    + " than the one clicked");

                assertTrue(Components.waitFor(() -> namesOfRoad(roadBehind(train)).equals(roadOnDisk(train)), 5000), what
                    + " left another road on disk: " + roadOnDisk(train) + ", not " + namesOfRoad(roadBehind(train)));

                CoveredMarks.settle(ui);

                marked.addAll(ui.washedSquares());
                marked.removeAll(waiting);

                assertFalse(marked.isEmpty(), what + " left the diagram as it was before the click");
            }
            finally
            {
                cancelTheQuestion();

                name(tunnel, "OB-668 to put back");
                name(q.square, "TunnelPre");
                name(tunnel, "Tunnel");
            }
        });

        return marked;
    }

    /** The squares a road runs over, which a rename leaves alone. */
    private static List<String> squaresOf(List<Edge> road)
    {
        return road.stream().map(rail -> rail.getStart().getSquare() + " > " + rail.getEnd().getSquare())
            .collect(Collectors.toList());
    }

    /**
     * Every copy of every square is found under its new name, turning copies too, with names exchanged; a copy whose
     * square is gone, or has none facing its way, or two, is not.
     *
     * MUTATION: drop the square, the facing, the turning or the count from `nameNow`, or `roadNow` from `whereTheAnswerGoes`, and
     * this fails.
     */
    @Test
    public void testEveryCopyIsFoundUnderItsNewName() throws Exception
    {
        final Layout before = model.getAutoLayout();
        final TileKey rampDown = square("RampDown");
        final TileKey tunnel = square("Tunnel");

        try
        {
            name(tunnel, "OB-668 between");
            name(rampDown, "Tunnel");
            name(tunnel, "RampDown");

            int turning = 0;

            for (Point was : before.getPoints())
            {
                String wanted = was.getName().startsWith("RampDown") ? was.getName().replace("RampDown", "Tunnel")
                    : was.getName().startsWith("Tunnel (") ? was.getName().replace("Tunnel", "RampDown") : was.getName();

                assertEquals(nameNow(was), wanted, was.getName());

                if (!wanted.equals(was.getName()) && was.getName().contains("reverse")) turning++;
            }

            assertTrue(turning > 0, "precondition: neither RampDown nor Tunnel has a turning copy");

            Point gone = before.getPoint(TUNNEL);

            assertTheSameRoadUnderItsNewNames(gone, before.getIncomingEdges(gone).iterator().next());

            assertNotFoundWhereNoCopyIsIt(gone);
        }
        finally
        {
            name(tunnel, "OB-668 between");
            name(rampDown, "RampDown");
            name(tunnel, "Tunnel");
        }
    }

    /** A road the train had as it was asked is the same road under its new names. */
    private static void assertTheSameRoadUnderItsNewNames(Point gone, Edge had)
    {
        final Locomotive train = aTrain("OB-668 train");
        final Point now = model.getAutoLayout().getPoint("RampDown (southbound)");

        gone.setLocomotive(train);
        now.setLocomotive(train);
        now.setArrivedAlong(Collections.singletonList(model.getAutoLayout().getEdge(nameNow(had.getStart()), now.getName())));

        assertEquals(TailCrossedPrompt.whereTheAnswerGoes(model.getAutoLayout(), gone, train, null,
            Collections.singletonList(had), true), now, "the road the train had was taken for another");

        gone.setLocomotive(null);
        now.setLocomotive(null);
        now.setArrivedAlong(null);
    }

    private static void assertNotFoundWhereNoCopyIsIt(Point gone)
    {
        final String square = gone.getSquare();
        final String facing = gone.getCopyFacing();

        try
        {
            gone.setCopyFacing("a way no copy faces");
            assertNull(nameNow(gone), "a copy facing another way was taken for it");

            gone.setCopyFacing(facing);
            gone.setSquare("a square that is gone");
            assertNull(nameNow(gone), "a copy of another square was taken for it");

            gone.setSquare(square);
            model.getAutoLayout().getPoint("RampDown (northbound)").setCopyFacing(facing);
            assertNull(nameNow(gone), "one of two copies it may be was taken for it");
        }
        finally
        {
            gone.setSquare(square);
            gone.setCopyFacing(facing);
        }
    }

    /** What the railway running calls this copy of an earlier one, or null. */
    private static String nameNow(Point was)
    {
        return Reflect.call(TailCrossedPrompt.class, null, "nameNow", model.getAutoLayout(), was);
    }

    /**
     * What really changed in the wait still drops the answer, and says so, with the station renamed too: the train turned
     * round, or the square the answer names no longer on the railway.
     *
     * MUTATION: drop the side from `placementStillStands`, or `road.contains(null)` from `recordTheTail`, and this fails.
     */
    @Test
    public void testAChangeBesideTheRenameStillDropsTheAnswer() throws Exception
    {
        assertDroppedAfter("turning the train", (tunnel, train) ->
            model.getAutoLayout().getLocomotiveLocation(train).setArrivedFrom("S"));

        assertDroppedAfter("a rail gone", (tunnel, train) ->
        {
            Point at = model.getAutoLayout().getLocomotiveLocation(train);

            for (Edge rail : new ArrayList<>(model.getAutoLayout().getIncomingEdges(at)))
            {
                model.getAutoLayout().deleteEdge(rail.getStart().getName(), rail.getEnd().getName());
            }
        });
    }

    private static void assertDroppedAfter(String what, InTheWait change) throws Exception
    {
        whileItWaits(Door.CONTROL_V, (tunnel, train) ->
        {
            final LayoutLabel label = tunnelQuestion().label;
            final int from = LogTap.logged().length();

            try
            {
                rename(tunnel, "Tunnel Two");

                change.run(tunnel, train);

                Mouse.click(label);

                final String said = I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "").substring(0, 20);

                assertTrue(Components.waitFor(() -> loggedSince(from).contains(said) && armed() == null, 5000), what
                    + " did not say the answer was not recorded: " + loggedSince(from));

                assertNull(roadBehind(train), what + " recorded the answer");
                assertNull(setup().trains().getArrivedAlong(tunnel), what + " wrote the answer into the setup");
            }
            finally
            {
                cancelTheQuestion();

                name(tunnel, "Tunnel");
            }
        });
    }

    // ---------------------------------------------------------------- the question at Tunnel

    /** The question about a five-unit train at Tunnel from the north, and TunnelPre in it: its road, its square, its tile. */
    private static final class TunnelQuestion
    {
        Layout layout;
        Point tunnel;
        TailCrossedPrompt.Choice tunnelPre;
        TileKey square;
        LayoutLabel label;

        /** Asks it over the main window, and waits for the answer. */
        TailCrossedPrompt.Answer ask()
        {
            return TailCrossedPrompt.askAfterPlacement(layout, tunnel, "N", 5, "FR-100 train", ui, null);
        }
    }

    /** That question on the railway running now. */
    private static TunnelQuestion tunnelQuestion()
    {
        TunnelQuestion q = new TunnelQuestion();

        q.layout = model.getAutoLayout();
        q.tunnel = tunnel();

        assertNotNull(q.tunnel, "precondition: no Tunnel (southbound)");

        q.tunnelPre = choicesAtTunnel().stream().filter(choice -> choice.getFarthest().getName().startsWith("TunnelPre"))
            .findFirst().orElse(null);

        assertTrue(q.tunnelPre != null && choicesAtTunnel().size() > 1, "precondition: a five-unit train at Tunnel from the"
            + " north is not offered TunnelPre and something else");

        q.square = setup().getStationIndex().squareOf(q.tunnelPre.getFarthest());
        q.label = onTheMainWindow(q.square);

        return q;
    }

    private static List<TailCrossedPrompt.Choice> choicesAtTunnel()
    {
        return TailCrossedPrompt.choicesFor(model.getAutoLayout(), tunnel(), "N", 5, null);
    }

    /** The square's label on the main window's diagram, not an editor's, which does not take the click. */
    private static LayoutLabel onTheMainWindow(TileKey square)
    {
        for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(square))
        {
            if (SwingUtilities.getWindowAncestor(label) == ui) return label;
        }

        throw new AssertionError("precondition: " + square + " is not drawn on the main window's diagram");
    }

    /** Asks the question off the event thread, which leaves this one to answer it. */
    private static Future<TailCrossedPrompt.Answer> ask(TunnelQuestion q)
    {
        return inTheBackground(q::ask);
    }

    private static <T> Future<T> inTheBackground(Callable<T> work)
    {
        FutureTask<T> task = new FutureTask<>(work);

        Thread thread = new Thread(task, "asks-the-tail-question");

        thread.setDaemon(true);
        thread.start();

        return task;
    }

    /** The answer, or null when the question still waits after ten seconds. */
    private static TailCrossedPrompt.Answer answerTo(Future<TailCrossedPrompt.Answer> asked) throws Exception
    {
        return Components.waitFor(asked::isDone, 10000) ? asked.get() : null;
    }

    /** Waits ten seconds at most for TunnelPre to be lit; the claim says what it means when it is not. */
    private static void awaitTheLight(TunnelQuestion q)
    {
        Components.waitFor(q.label::isFlashOutstanding, 10000);
    }

    /** The question waiting on the diagram, or null. */
    private static Object armed()
    {
        return Components.onTheEventThread(() -> Reflect.get(TailCrossedPrompt.class, null, "armed"));
    }

    /** The question's window, on the diagram or as the list, or null. */
    private static JDialog tailQuestion()
    {
        return Questions.titled(I18n.t("autolayout.ui.askArrivalSideTitle"));
    }

    private static JDialog awaitTheQuestion() throws Exception
    {
        assertTrue(Components.waitFor(() -> tailQuestion() != null, 15000), "the tail question did not come up");

        Components.drain(1);

        return tailQuestion();
    }

    private static JOptionPane awaitTheList() throws Exception
    {
        JOptionPane list = Questions.pane(awaitTheQuestion());

        assertNotNull(list, "precondition: the tail question as the list has no option pane");

        return list;
    }

    /** Presses Cancel on the window a question waiting on the diagram leaves up, if one waits. */
    private static void cancelTheQuestion()
    {
        Components.run(() ->
        {
            JDialog question = tailQuestion();

            AbstractButton cancel = question == null ? null : Components.withText(question, I18n.t("ui.cancel"));

            if (cancel != null) cancel.doClick();
        });
    }

    private static void clickTunnelPre()
    {
        Mouse.click(tunnelQuestion().label);
    }

    // ---------------------------------------------------------------- a train put at Tunnel, and its question

    /** What happens while the tail question about a train at Tunnel waits. */
    private interface InTheWait
    {
        void run(TileKey tunnel, Locomotive train) throws Exception;
    }

    /** How a train is put at Tunnel: pasted on the diagram, or in Station Settings' Train tab. */
    private enum Door
    {
        CONTROL_V, STATION_SETTINGS
    }

    /** Runs `inTheWait` with the question about a five-unit train just put at Tunnel from the north waiting on the diagram. */
    private static void whileItWaits(Door placedBy, InTheWait inTheWait) throws Exception
    {
        final Locomotive train = aTrain("OB-636 train " + trainsMade);
        final TileKey tunnel = square("Tunnel");
        final TileKey other = square("BottomMainB");

        try
        {
            standAloneOn(other, train);

            if (placedBy == Door.STATION_SETTINGS)
            {
                MainWindow.answerThePlacement("N", Side.S, null);

                StationDoors.pickTrain(stationSettings(tunnel), train.getName());

                assertTrue(Components.waitFor(() -> tailQuestion() != null, 15000), "precondition: placing the"
                    + " train in Station Settings asked no tail question on the diagram");
            }
            else cutAndPasteAtTunnel(other);

            assertNotNull(armed(), "precondition: no tail question waits on the diagram");

            inTheWait.run(tunnel, train);
        }
        finally
        {
            endTheClaim();
        }
    }

    /** Pastes the train at Tunnel, runs `meanwhile` with its question waiting, then clicks TunnelPre; the road clicked. */
    private static List<Edge> clickLate(Locomotive train, Components.Action meanwhile) throws Exception
    {
        final TunnelQuestion q = tunnelQuestion();
        final String sensor = q.tunnelPre.getFarthest().getS88();
        final boolean occupied = model.getFeedbackState(sensor);

        Future<?> pasted = pasteAtTunnel(train);

        meanwhile.run();

        clickTunnelPre();

        awaitThePasteDone(pasted);

        // A click after the question ended was the sensor's own
        model.setFeedbackState(sensor, occupied);

        return q.tunnelPre.getRoad();
    }

    /** Pastes the train at Tunnel, runs `meanwhile` with its question waiting, then cancels the question. */
    private static void cancelLate(Locomotive train, Components.Action meanwhile) throws Exception
    {
        Future<?> pasted = pasteAtTunnel(train);

        meanwhile.run();

        cancelTheQuestion();

        awaitThePasteDone(pasted);
    }

    /** Control+X over the train's square, then Control+V over Tunnel; done when the paste door returns. */
    private static Future<?> cutAndPasteAtTunnel(TileKey from) throws Exception
    {
        assertEquals(MainWindow.keyOver(ui, from, KeyEvent.VK_X, true), Boolean.TRUE, "Control+X over the train was not"
            + " taken");

        // FACING SOUTH, the way a train that came in from the north faces.
        MainWindow.setCutFacing(ui, Side.S);

        return paste();
    }

    /** The same with a train that stands nowhere, on the clipboard as a cut leaves it. */
    private static Future<?> pasteAtTunnel(Locomotive train)
    {
        MainWindow.setCutTrain(ui, train, Side.S);

        return paste();
    }

    /** Control+V over Tunnel, the train facing south so it arrives from the north, until its tail question waits. */
    private static Future<?> paste()
    {
        MainWindow.answerThePlacement("N", Side.S, null);

        Future<?> pasted = inTheBackground(() -> MainWindow.keyOver(ui, square("Tunnel"), KeyEvent.VK_V, true));

        Components.waitFor(() -> armed() != null || pasted.isDone(), 15000);

        assertNotNull(armed(), "precondition: the paste at Tunnel from the north left no tail question waiting on"
            + " the diagram (returned: " + pasted.isDone() + ")");

        return pasted;
    }

    private static void awaitThePasteDone(Future<?> pasted) throws Exception
    {
        assertTrue(Components.waitFor(pasted::isDone, 15000), "the paste door did not return after its question was"
            + " answered");

        Components.drain(6);
    }

    /** Takes every train off the railway and stands this one there, on the railway alone, as a hand drive leaves it. */
    private static void standAloneOn(TileKey square, Locomotive train)
    {
        Components.run(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) model.getAutoLayout().moveLocomotive(null, point.getName(), false);
            }

            moveTo(square, train);
        });
    }

    /** Moves the train, on the railway alone, to the first copy of the square a train may stand on. */
    private static void moveTo(TileKey square, Locomotive train)
    {
        String copy = setup().getStationIndex().pointNamesAt(square).stream().filter(name -> model.getAutoLayout()
            .getPoint(name) != null && model.getAutoLayout().getPoint(name).isDestination()).findFirst().orElse(null);

        assertTrue(copy != null && model.getAutoLayout().moveLocomotive(train.getName(), copy, false), "precondition: "
            + train.getName() + " could not be stood on " + square);
    }

    /** Puts a train at Tunnel from the north by the railway alone, as a run leaves it, with the road it drove in by. */
    private static void putAtTunnel(Locomotive train, List<Edge> road)
    {
        assertTrue(model.getAutoLayout().moveLocomotive(train.getName(), TUNNEL, false), "precondition: the second"
            + " train could not be put at Tunnel");

        tunnel().setArrivedFrom("N");
        tunnel().setArrivedAlong(road);
    }

    /** A new train five units long, deleted after the claim. */
    private static Locomotive aTrain(String name)
    {
        Locomotive train = model.newMM2Locomotive(name, 2303 + trainsMade++);

        train.setTrainLength(5);

        made.add(train);

        return train;
    }

    /** 75 407 DB, the train the MT steps use, five units long until the claim ends. */
    private static Locomotive hisTrainFiveUnitsLong()
    {
        Locomotive train = model.getLocByName("75 407 DB");

        assertNotNull(train, "precondition: this data has no 75 407 DB, the train the steps use");

        hisLengthWas = train.getTrainLength();

        train.setTrainLength(5);

        return train;
    }

    // ---------------------------------------------------------------- the setup and the railway

    /** The window's setup now: a claim may have it read again, which leaves `session` behind. */
    private static AutonomySession setup()
    {
        return ui.getAutonomySession();
    }

    private static TileKey square(String name)
    {
        return StandingTrain.squareNamed(setup(), name);
    }

    /** Tunnel's southbound copy on the railway running now, or null. */
    private static Point tunnel()
    {
        return model.getAutoLayout().getPoint(TUNNEL);
    }

    /** The road behind this train on the railway running now, or null. */
    private static List<Edge> roadBehind(Locomotive train)
    {
        Point at = model.getAutoLayout().getLocomotiveLocation(train);

        return at == null ? null : at.getArrivedAlong();
    }

    private static void load(String configuration)
    {
        Components.run(() -> ui.getAutonomyViewerPanel().load(configuration, false));
    }

    /** What closing the track diagram editor does: the setup let go and read from disk. */
    private static void readTheSetupAgain()
    {
        final String active = setup().getStore().getActiveConfiguration();

        Components.run(() ->
        {
            ui.autonomyLifecycle().resetAutonomySession();
            ui.getAutonomyViewerPanel().load(active, false);
        });
    }

    /** Names a station, and rebuilds the railway under the new name. */
    private static void name(TileKey square, String name)
    {
        Components.run(() ->
        {
            setup().stations().setPointName(square, name);
            ui.rebuildRunningLayoutFromSetup(true, null);
        });
    }

    private static File fileOfTheSetup()
    {
        AutonomyCompanionStore store = setup().getStore();

        return Reflect.call(AutonomyCompanionStore.class, store, "configurationFile", store.getActiveConfiguration());
    }

    /** The place the setup on disk puts this train at, or null; null too while the file is being written. */
    private static JSONObject onDisk(String train)
    {
        try
        {
            return placeOf(new JSONObject(new String(Files.readAllBytes(fileOfTheSetup().toPath()), StandardCharsets.UTF_8)),
                train);
        }
        catch (java.io.IOException | org.json.JSONException beingWritten)
        {
            return null;
        }
    }

    /**
     * The place a configuration as written puts this train at, whose "loc" names it, or null.
     *
     * @param json the configuration, or any part of it
     * @param train the train's name
     */
    private static JSONObject placeOf(Object json, String train)
    {
        List<Object> parts = new ArrayList<>();

        if (json instanceof JSONObject)
        {
            JSONObject object = (JSONObject) json;
            JSONObject loc = object.optJSONObject("loc");

            if (loc != null && train.equals(loc.optString("name", null))) return object;

            for (String key : object.keySet()) parts.add(object.opt(key));
        }
        else if (json instanceof JSONArray)
        {
            for (Object each : (JSONArray) json) parts.add(each);
        }

        for (Object part : parts)
        {
            JSONObject place = placeOf(part, train);

            if (place != null) return place;
        }

        return null;
    }

    /** The road the setup on disk has for this train, or null. */
    private static String roadOnDisk(Locomotive train)
    {
        JSONObject place = onDisk(train.getName());

        return place == null || place.isNull("arrivedAlong") ? null : place.get("arrivedAlong").toString();
    }

    // ---------------------------------------------------------------- the windows

    /** A track diagram editor the window takes for open, so that the question comes as the list. */
    private static void openAnEditor()
    {
        editor = Components.onTheEventThread(() ->
        {
            LayoutEditor opened = new LayoutEditor(model.getLayout("1 - Main"), 30, ui, 0);

            opened.pack();

            return opened;
        });

        MainWindow.set(ui, "openEditor", editor);

        assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the window does not know the editor is open");
    }

    /** Opens the autonomy editor on this page as Autonomy > Edit Autonomy does, once it shows. */
    private static Window openTheAutonomyEditor(String page)
    {
        SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(page));

        assertTrue(Components.waitFor(() -> ui.openLayoutEditorWindow() != null && ui.openLayoutEditorWindow().isShowing(),
            60000), "precondition: the autonomy editor did not open while the question waited");

        return ui.openLayoutEditorWindow();
    }

    /** The diagram's Station Settings on this square, as its right-click opens it. */
    private static StationSettingsWindow stationSettings(TileKey square) throws Exception
    {
        Components.run(Menus.item(StationDoors.diagramMenu(ui, square), I18n.t("autosetup.ui.menuStationSettings"))::doClick);

        return StationDoors.showing(StationSettingsWindow.class);
    }

    /** Types a name into the square's Station Settings, opened from the diagram's right-click, and closes them. */
    private static void rename(TileKey square, String name) throws Exception
    {
        StationSettingsWindow window = stationSettings(square);

        StationDoors.typeAndEnter(window, "station.name", name);
        StationDoors.close(window);

        assertEquals(setup().getStore().getPointName(square), name, "precondition: not renamed");
    }

    /** "Can Be Chosen in Full Autonomy" in the square's Station Settings, flipped. */
    private static void flipAutoDestination(TileKey square) throws Exception
    {
        StationSettingsWindow window = stationSettings(square);

        StationDoors.press(window, "station.fullAutonomy");
        StationDoors.close(window);

        Components.drain(6);
    }

    /** The train's right-click Remove, on the diagram. */
    private static void removeFromTheDiagram(TileKey square, Locomotive train) throws Exception
    {
        Components.press(Menus.item(StationDoors.diagramMenu(ui, square), I18n.f("layout.ui.menuRemoveLocomotive",
            train.getName())));

        Components.waitFor(() -> model.getAutoLayout().getLocomotiveLocation(train) == null, 10000);
    }

    /** What the log says of an answer given at Tunnel and not recorded. */
    private static String answerDropped(Locomotive train)
    {
        return I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "Tunnel");
    }

    /** What the program has logged since its log was this long. */
    private static String loggedSince(int length)
    {
        try
        {
            return LogTap.logged().substring(length);
        }
        catch (Exception interrupted)
        {
            throw new IllegalStateException(interrupted);
        }
    }
}
