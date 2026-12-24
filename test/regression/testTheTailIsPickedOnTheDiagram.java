package regression;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNull;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import static org.testng.Assert.fail;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLifecycle;
import org.traincontrol.gui.autonomy.TailCrossedPrompt;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.marklin.MarklinControlStation;
import static org.traincontrol.marklin.MarklinControlStation.init;
import support.Display;
import support.Reflect;
import support.Settle;
import support.SourceOf;
import static support.Components.itemNamed;
import org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu;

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
public class testTheTailIsPickedOnTheDiagram
{
    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        Display.needed("clicking the diagram needs a display");

        support.FrozenEditor frozen = support.FrozenEditor.window("live-snapshot");

        sandbox = frozen.sandbox;
        model = frozen.model;
        ui = frozen.ui;

        final java.util.concurrent.CountDownLatch settled = new java.util.concurrent.CountDownLatch(1);

        ui.whenTilesSettled(() -> settled.countDown());

        settled.await(30, TimeUnit.SECONDS);

        for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        TailCrossedPrompt.answerForTests(null);

        if (sandbox != null) sandbox.close();
    }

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
        TailCrossedPrompt.answerForTests(null);

        Layout layout = model.getAutoLayout();

        assertNotNull(layout, "precondition: the frozen railway built no autonomy layout");

        Point tunnel = layout.getPoint("Tunnel (southbound)");

        assertNotNull(tunnel, "precondition: no Tunnel (southbound)");

        List<TailCrossedPrompt.Choice> choices = TailCrossedPrompt.choicesFor(layout, tunnel, "N", 5, null);

        TailCrossedPrompt.Choice tunnelPre = null;

        for (TailCrossedPrompt.Choice choice : choices)
        {
            if (choice.getFarthest().getName().startsWith("TunnelPre")) tunnelPre = choice;
        }

        assertTrue(choices.size() > 1 && tunnelPre != null, "precondition: a five-unit train at Tunnel from the north is"
            + " not offered TunnelPre and something else");

        AutonomySession session = ui.getAutonomySession();

        assertNotNull(session, "precondition: the window has no autonomy setup");

        TileKey square = session.getStationIndex().squareOf(tunnelPre.getFarthest());

        assertNotNull(square, "precondition: TunnelPre has no square");

        final java.util.Set<LayoutLabel> labels = ui.getDiagramTileRegistry().labelsFor(square);

        assertFalse(labels.isEmpty(), "precondition: TunnelPre's square " + square + " is not drawn on the main diagram");

        final LayoutLabel label = labels.iterator().next();

        ExecutorService asker = Executors.newSingleThreadExecutor();

        try
        {
            Future<TailCrossedPrompt.Answer> asked = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(layout, tunnel, "N", 5, "FR-100 train", ui, null));

            Thread.sleep(2000);

            javax.swing.SwingUtilities.invokeAndWait(() -> label.dispatchEvent(new java.awt.event.MouseEvent(label,
                java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 10, 10, 1, false,
                java.awt.event.MouseEvent.BUTTON1)));

            TailCrossedPrompt.Answer answer;

            try
            {
                answer = asked.get(10, TimeUnit.SECONDS);
            }
            catch (TimeoutException unanswered)
            {
                fail("TunnelPre's tile was clicked on the diagram and the tail question is still waiting - it was not put"
                    + " on the diagram.  Adam, FR-100: \"highlight possible squares on the diagram and ask the user to"
                    + " click one\"");

                return;
            }

            assertTrue(answer.wasAnswered(), "the click on TunnelPre was taken as no answer");

            assertEquals(answer.getRoad(), tunnelPre.getRoad(), "the click on TunnelPre recorded another road");
        }
        finally
        {
            // WHATEVER WAS PUT UP IS TAKEN DOWN, so a failure here cannot leave a modal list holding the next class.
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window instanceof javax.swing.JDialog && window.isShowing()) window.dispose();
                }
            });

            asker.shutdownNow();
        }
    }

    /** The frozen railway's Tunnel question, and TunnelPre's choice and tile on the main diagram. */
    private static final class TunnelQuestion
    {
        Layout layout;
        Point tunnel;
        TailCrossedPrompt.Choice tunnelPre;
        LayoutLabel label;
    }

    private static TunnelQuestion tunnelQuestion()
    {
        TunnelQuestion q = new TunnelQuestion();

        q.layout = model.getAutoLayout();

        assertNotNull(q.layout, "precondition: the frozen railway built no autonomy layout");

        q.tunnel = q.layout.getPoint("Tunnel (southbound)");

        assertNotNull(q.tunnel, "precondition: no Tunnel (southbound)");

        for (TailCrossedPrompt.Choice choice : TailCrossedPrompt.choicesFor(q.layout, q.tunnel, "N", 5, null))
        {
            if (choice.getFarthest().getName().startsWith("TunnelPre")) q.tunnelPre = choice;
        }

        assertNotNull(q.tunnelPre, "precondition: a five-unit train at Tunnel from the north is not offered TunnelPre");

        TileKey square = ui.getAutonomySession().getStationIndex().squareOf(q.tunnelPre.getFarthest());

        java.util.Set<LayoutLabel> labels = ui.getDiagramTileRegistry().labelsFor(square);

        assertFalse(labels.isEmpty(), "precondition: TunnelPre's square is not drawn on the main diagram");

        q.label = labels.iterator().next();

        return q;
    }

    private static void click(LayoutLabel label, int count) throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() -> label.dispatchEvent(new java.awt.event.MouseEvent(label,
            java.awt.event.MouseEvent.MOUSE_CLICKED, System.currentTimeMillis(), 0, 10, 10, count, false,
            java.awt.event.MouseEvent.BUTTON1)));
    }

    /** Takes down whatever a question put up, so a failure cannot leave a dialog holding the next class. */
    private static void takeDownDialogs() throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing()) window.dispose();
            }
        });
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
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        String sensor = q.tunnelPre.getFarthest().getS88();

        boolean before = model.getFeedbackState(sensor);

        ExecutorService asker = Executors.newSingleThreadExecutor();

        try
        {
            Future<TailCrossedPrompt.Answer> asked = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "FR-100 train", ui, null));

            Thread.sleep(2000);

            // THE QUESTION IS ON THE DIAGRAM: TunnelPre lit (MT-574).
            assertTrue(q.label.isFlashOutstanding(), "precondition: TunnelPre is not lit while the tail question waits,"
                + " so the lights going out below would say nothing");

            click(q.label, 1);
            click(q.label, 2);

            TailCrossedPrompt.Answer answer = asked.get(10, TimeUnit.SECONDS);

            assertTrue(answer.wasAnswered(), "precondition: the click on TunnelPre did not answer the question");

            // THE TAIL BACK TO TUNNELPRE (MT-574): the road the placement draws the tail along.
            assertEquals(answer.getRoad(), q.tunnelPre.getRoad(), "the double-click on TunnelPre recorded another road, so"
                + " the tail is drawn somewhere else (MT-574)");

            for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

            // AND THE LIGHTS GO OUT (MT-574).
            assertFalse(q.label.isFlashOutstanding(), "TunnelPre is still lit after the double-click answered the tail"
                + " question (MT-574)");

            assertEquals(model.getFeedbackState(sensor), before, "the second click of a double-click on TunnelPre, the"
                + " sensor that answered the tail question, flipped the sensor - a faked occupancy change (TDU-B3)");

            // AND ONLY THAT DOUBLE-CLICK: a later one on the same sensor, with nothing asked, flips it and flips
            // it back, as a double-click on a sensor always has - the guard is put down once its double-click is over.
            click(q.label, 1);
            click(q.label, 2);

            for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

            assertEquals(model.getFeedbackState(sensor), before, "a later double-click on TunnelPre, with no question"
                + " waiting, flipped it once and not back - the answering click's guard was never put down, and the"
                + " sensor is left showing a change nobody made (TDU2-C1)");
        }
        finally
        {
            model.setFeedbackState(sensor, before);

            takeDownDialogs();

            asker.shutdownNow();
        }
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
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        java.util.Set<LayoutLabel> lit = new java.util.HashSet<>();

        for (TailCrossedPrompt.Choice choice : TailCrossedPrompt.choicesFor(q.layout, q.tunnel, "N", 5, null))
        {
            lit.addAll(ui.getDiagramTileRegistry().labelsFor(
                ui.getAutonomySession().getStationIndex().squareOf(choice.getFarthest())));
        }

        LayoutLabel away = null;

        for (TileKey square : ui.getAutonomySession().getReducer().getPoints().keySet())
        {
            for (LayoutLabel candidate : ui.getDiagramTileRegistry().labelsFor(square))
            {
                if (away == null && !lit.contains(candidate)) away = candidate;
            }
        }

        assertNotNull(away, "precondition: no square on the diagram is away from the lit ones");

        final LayoutLabel elsewhere = away;

        ExecutorService asker = Executors.newSingleThreadExecutor();

        try
        {
            Future<TailCrossedPrompt.Answer> asked = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "FR-100 train", ui, null));

            assertTrue(support.Components.waitFor(q.label::isFlashOutstanding, 10000),
                "precondition: TunnelPre is not lit while the tail question waits");

            javax.swing.SwingUtilities.invokeAndWait(q.label::endFlash);

            assertFalse(q.label.isFlashOutstanding(), "precondition: the light did not go out");

            click(elsewhere, 1);

            for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

            assertFalse(asked.isDone(), "a click away from the lit sensors answered the question");

            assertTrue(q.label.isFlashOutstanding(), "a click away from the lit sensors did not light them again");

            click(q.label, 1);

            assertTrue(asked.get(10, TimeUnit.SECONDS).wasAnswered(), "the click on TunnelPre did not answer afterwards");
        }
        finally
        {
            takeDownDialogs();

            asker.shutdownNow();
        }
    }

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
     * Asked on the event thread, as every placement door asks it, the question waits in a secondary loop and a click
     * answers it; the other claims ask off the event thread, which is the latch branch.
     *
     * MUTATION: leave the secondary loop without exiting it on the answer, and this fails.
     */
    @Test
    public void testAQuestionAskedOnTheEventThreadIsAnsweredByAClick() throws Exception
    {
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        final java.util.concurrent.atomic.AtomicReference<TailCrossedPrompt.Answer> got =
            new java.util.concurrent.atomic.AtomicReference<>();

        try
        {
            javax.swing.SwingUtilities.invokeLater(() -> got.set(TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel,
                "N", 5, "FR-100 train", ui, null)));

            Thread.sleep(2000);

            click(q.label, 1);

            Settle.until(() -> !(got.get() == null), 10000);

            assertNotNull(got.get(), "asked on the event thread, the tail question was not answered by a click on TunnelPre"
                + " - the secondary loop did not hand the answer back");

            assertTrue(got.get().wasAnswered(), "the click on TunnelPre was taken as no answer");

            assertEquals(got.get().getRoad(), q.tunnelPre.getRoad(), "the click on TunnelPre recorded another road");
        }
        finally
        {
            takeDownDialogs();
        }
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
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        final org.traincontrol.gui.layouteditor.LayoutEditor[] editor = new org.traincontrol.gui.layouteditor.LayoutEditor[1];

        java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");

        java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

        ExecutorService asker = Executors.newSingleThreadExecutor();

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                editor[0] = new org.traincontrol.gui.layouteditor.LayoutEditor(model.getLayout("1 - Main"), 30, ui, 0);
                editor[0].pack();
            });

            open.set(ui, editor[0]);

            assertTrue(ui.editorWindows().isLayoutEditorOpen(), "precondition: the window does not know the editor is open");

            asker.submit(() -> TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "FR-100 train", ui, null));

            Thread.sleep(2000);

            assertNull(armed.get(null), "with an editor open the tail question was put on the main window's diagram, which"
                + " the editor's squares do not answer (TDU-C1)");
        }
        finally
        {
            takeDownDialogs();

            // A question left waiting on the diagram is dismissed, so nothing holds the next class.
            if (armed.get(null) != null)
            {
                javax.swing.SwingUtilities.invokeAndWait(() -> { });

                TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

                java.awt.Window[] windows = java.awt.Window.getWindows();

                for (java.awt.Window window : windows)
                {
                    if (window instanceof javax.swing.JDialog && window.isShowing()) window.dispose();
                }

                TailCrossedPrompt.answerForTests(null);
            }

            open.set(ui, null);

            if (editor[0] != null) javax.swing.SwingUtilities.invokeAndWait(() -> editor[0].dispose());

            asker.shutdownNow();
        }
    }

    /**
     * A tail question answered after the square has changed writes nothing onto whatever stands there by then (FR-100):
     * Cancel must not write the first train's (empty) road over a second train's driven one.
     *
     * MUTATION: write the answer without asking whether the placement still stands, and this fails.
     */
    @Test
    public void testALateAnswerDoesNotWriteOverAnotherTrain() throws Exception
    {
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        org.traincontrol.base.Locomotive first = model.newMM2Locomotive("TDU2-A1 first", 2303);
        org.traincontrol.base.Locomotive second = model.newMM2Locomotive("TDU2-A1 second", 2304);

        final java.util.concurrent.atomic.AtomicBoolean returned = new java.util.concurrent.atomic.AtomicBoolean(false);

        try
        {
            first.setTrainLength(5);
            second.setTrainLength(5);

            // TRAIN A PUT DOWN AT TUNNEL, arriving from the north, as the paste door leaves it before it asks.
            assertTrue(q.layout.moveLocomotive(first.getName(), q.tunnel.getName(), false), "precondition: the first train"
                + " could not be put at Tunnel");

            q.tunnel.setArrivedFrom("N");

            final TileKey tile = ui.getAutonomySession().getStationIndex().squareOf(q.tunnel.getName());

            Reflect.set(org.traincontrol.gui.autonomy.DiagramTrainKeys.class, ui.diagramLocGestures(), "tailAtTheLanding", "N");

            // The paste door is DiagramTrainKeys', which the window holds
            final Object gestures = ((AutonomyLifecycle.Main) ui).diagramLocGestures();

            final java.lang.reflect.Method remember =
                Reflect.method(gestures.getClass(), "rememberPlacement", Point.class, TileKey.class, boolean.class);

            // THE PASTE DOOR, on the event thread as it runs: it asks, and the question waits on the diagram.
            javax.swing.SwingUtilities.invokeLater(() ->
            {
                try
                {
                    remember.invoke(gestures, q.tunnel, tile, false);
                }
                catch (Exception failed)
                {
                    throw new RuntimeException(failed);
                }
                finally
                {
                    returned.set(true);
                }
            });

            Thread.sleep(2000);

            java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

            assertNotNull(armed.get(null), "precondition: the paste door's tail question is not waiting on the diagram");

            // WHILE IT WAITS: train B on the same copy, with the road it drove in by - TunnelPre's.
            assertTrue(q.layout.moveLocomotive(second.getName(), q.tunnel.getName(), false), "precondition: the second"
                + " train could not be put at Tunnel");

            q.tunnel.setArrivedFrom("N");
            q.tunnel.setArrivedAlong(q.tunnelPre.getRoad());

            java.util.List<org.traincontrol.automation.Edge> driven = q.tunnel.getArrivedAlong();

            assertNotNull(driven, "precondition: the second train's road did not take");

            // CANCEL on the small window the question left up.
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (!(window instanceof javax.swing.JDialog) || !window.isShowing()) continue;

                    if (!org.traincontrol.util.I18n.t("autolayout.ui.askArrivalSideTitle").equals(
                        ((javax.swing.JDialog) window).getTitle())) continue;

                    javax.swing.JButton cancel = buttonNamed((java.awt.Container) window,
                        org.traincontrol.util.I18n.t("ui.cancel"));

                    if (cancel != null) cancel.doClick();
                }
            });

            Settle.until(() -> returned.get(), 10000);

            assertTrue(returned.get(), "precondition: the paste door did not return after Cancel");

            assertEquals(q.tunnel.getArrivedAlong(), driven, "the first train's tail question, answered after a second"
                + " train came to Tunnel on the same copy, wrote over the second train's road - its tail then stops at the"
                + " switch and another train can be routed into it (TDU2-A1)");
        }
        finally
        {
            takeDownDialogs();

            q.tunnel.setLocomotive(null);
            q.tunnel.setArrivedFrom(null);
            q.tunnel.setArrivedAlong(null);

            model.deleteLoc("TDU2-A1 first");
            model.deleteLoc("TDU2-A1 second");
        }
    }

    /**
     * Every placement door asks whether its placement still stands between the question and its writes; the paste door
     * is claimed above, the others here, of their source.
     *
     * MUTATION: write either door's answer without asking, and this fails naming it.
     */
    @Test
    public void testEveryPlacementDoorAsksWhetherItStillStands() throws Exception
    {
        // The three doors do this through the one helper, which recordTheTail() asserts.
        for (String file : new String[] {RECORD_TAIL})
        {
            String source = recordTheTail();

            int asked = source.indexOf("askAfterPlacement(");

            assertTrue(asked > 0, "precondition: " + file + " no longer asks the tail question");

            int checked = source.indexOf("whereTheAnswerGoes(", asked);
            int writes = source.indexOf("setArrivedAlong(", asked);

            assertTrue(writes > asked, "precondition: " + file + " no longer writes the answer's road");

            assertTrue(checked > asked && checked < writes, file + " writes the tail question's answer without asking"
                + " whether its placement still stands - a late answer goes over the train now there (TDU2-A1)");
        }
    }

    /**
     * Every placement door saves what it wrote before it asks the tail question, through the one helper (OB-305); the
     * paste door is claimed below, the others here, of their source.
     *
     * MUTATION: take the save out of any door, and this fails naming it.
     */
    @Test
    public void testEveryPlacementDoorSavesBeforeItAsks() throws Exception
    {
        final String newline = String.valueOf((char) 10);

        // The three doors do this through the one helper, which recordTheTail() asserts.
        for (String file : new String[] {RECORD_TAIL})
        {
            String source = recordTheTail();

            int asked = source.indexOf("askAfterPlacement(");

            assertTrue(asked > 0, "precondition: " + file + " no longer asks the tail question");

            int saved = source.lastIndexOf("TailCrossedPrompt.saveBeforeAsking(", asked);

            assertTrue(saved >= 0 && !source.substring(saved, asked).contains(newline + "    }" + newline), file
                + " asks the tail question without saving the placement first - a crash while it waits loses the"
                + " train's place (OB-305)");
        }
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

        org.traincontrol.base.Locomotive train = model.newMM2Locomotive(name, 2317);

        try
        {
            pasteAndAnswerLate(train, () ->
            {
                AutonomySession session = ui.getAutonomySession();

                java.lang.reflect.Method fileOf =
                    Reflect.method(session.getStore().getClass(), "configurationFile", String.class);

                java.io.File file = (java.io.File) fileOf.invoke(session.getStore(),
                    session.getStore().getActiveConfiguration());

                assertTrue(file.isFile() && placeOf(new org.json.JSONObject(new String(
                    java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8)), name) != null,
                    "while the tail question waits, the setup on disk does not have " + name + " where the paste put"
                    + " it - a crash now would start the next session without it (OB-305): " + file);

                return null;
            }, false);
        }
        finally
        {
            clearTunnel(name);
        }
    }

    /**
     * The place a configuration as written puts this train at, whose "loc" names it, or null.
     *
     * @param json the configuration, or any part of it
     * @param train the train's name
     */
    private static org.json.JSONObject placeOf(Object json, String train)
    {
        if (json instanceof org.json.JSONObject)
        {
            org.json.JSONObject object = (org.json.JSONObject) json;

            org.json.JSONObject loc = object.optJSONObject("loc");

            if (loc != null && train.equals(loc.optString("name", null))) return object;

            for (String key : object.keySet())
            {
                org.json.JSONObject place = placeOf(object.opt(key), train);

                if (place != null) return place;
            }
        }
        else if (json instanceof org.json.JSONArray)
        {
            for (Object each : (org.json.JSONArray) json)
            {
                org.json.JSONObject place = placeOf(each, train);

                if (place != null) return place;
            }
        }

        return null;
    }

    /** The button with this text, anywhere in the container. */
    private static javax.swing.JButton buttonNamed(java.awt.Container container, String text)
    {
        for (java.awt.Component child : container.getComponents())
        {
            if (child instanceof javax.swing.JButton && text.equals(((javax.swing.JButton) child).getText()))
            {
                return (javax.swing.JButton) child;
            }

            if (child instanceof java.awt.Container)
            {
                javax.swing.JButton found = buttonNamed((java.awt.Container) child, text);

                if (found != null) return found;
            }
        }

        return null;
    }

    /** What a late answer finds: the Tunnel copy the answer went to, and TunnelPre's road. */
    private static final class LateAnswer
    {
        Point tunnelNow;
        java.util.List<org.traincontrol.automation.Edge> tunnelPreRoad;
    }

    /**
     * The paste door asks for a five-unit train at Tunnel from the north; `meanwhile` runs while the question waits;
     * then TunnelPre is clicked (read again from the diagram) or the small window is canceled.
     *
     * @param train the train pasted
     * @param meanwhile what happens in the wait
     * @param click true to click TunnelPre, false to cancel
     * @return what the answer found
     */
    private LateAnswer pasteAndAnswerLate(org.traincontrol.base.Locomotive train, java.util.concurrent.Callable<Void> meanwhile,
        boolean click) throws Exception
    {
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        LateAnswer out = new LateAnswer();

        final String sensor = q.tunnelPre.getFarthest().getS88();
        final boolean occupied = model.getFeedbackState(sensor);

        out.tunnelPreRoad = q.tunnelPre.getRoad();

        train.setTrainLength(5);

        assertTrue(q.layout.moveLocomotive(train.getName(), q.tunnel.getName(), false), "precondition: the train could"
            + " not be put at Tunnel");

        q.tunnel.setArrivedFrom("N");

        final TileKey tile = ui.getAutonomySession().getStationIndex().squareOf(q.tunnel.getName());

        Reflect.set(org.traincontrol.gui.autonomy.DiagramTrainKeys.class, ui.diagramLocGestures(), "tailAtTheLanding", "N");

        // The paste door is DiagramTrainKeys', which the window holds
        final Object gestures = ((AutonomyLifecycle.Main) ui).diagramLocGestures();

        final java.lang.reflect.Method remember =
            Reflect.method(gestures.getClass(), "rememberPlacement", Point.class, TileKey.class, boolean.class);

        final java.util.concurrent.atomic.AtomicBoolean returned = new java.util.concurrent.atomic.AtomicBoolean(false);

        javax.swing.SwingUtilities.invokeLater(() ->
        {
            try
            {
                remember.invoke(gestures, q.tunnel, tile, false);
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
            finally
            {
                returned.set(true);
            }
        });

        Thread.sleep(2000);

        java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

        assertNotNull(armed.get(null), "precondition: the paste door's tail question is not waiting on the diagram");

        // WHATEVER HAPPENS IN THE WAIT, the question is put down and the door let go, so a failure here cannot leave it
        // waiting for the next claim's click.
        try
        {
            meanwhile.call();
        }
        catch (Throwable failed)
        {
            cancelTheQuestion();

            long giveUp = System.currentTimeMillis() + 10000;

            while (!returned.get() && System.currentTimeMillis() < giveUp) Thread.sleep(50);

            throw failed;
        }

        if (click)
        {
            TileKey square = ui.getAutonomySession().getStationIndex().squareOf(q.tunnelPre.getFarthest().getName());

            java.util.Set<LayoutLabel> labels = ui.getDiagramTileRegistry().labelsFor(square);

            assertFalse(labels.isEmpty(), "precondition: TunnelPre is not drawn after the wait");

            click(labels.iterator().next(), 1);
        }
        else
        {
            cancelTheQuestion();
        }

        Settle.until(() -> returned.get(), 10000);

        assertTrue(returned.get(), "precondition: the paste door did not return after the answer");

        // A click after the question ended was the sensor's own
        model.setFeedbackState(sensor, occupied);

        out.tunnelNow = model.getAutoLayout().getPoint(q.tunnel.getName());

        return out;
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
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU4-C1 train", 2312);

        final AutonomySession session = ui.getAutonomySession();
        final String was = session.getStore().getActiveConfiguration();
        final String copy = "TDU4-C1 copy";

        try
        {
            final TileKey[] tile = new TileKey[1];

            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                // A COPY OF THE CONFIGURATION AS IT STANDS - the train at Tunnel, from the north, no road - and loaded.
                session.getStore().configurationFiles().createConfiguration(copy, was);

                javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(copy, false));

                for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

                assertEquals(ui.getAutonomySession().getStore().getActiveConfiguration(), copy, "precondition: the copy"
                    + " was not loaded");

                Point now = model.getAutoLayout().getPoint("Tunnel (southbound)");

                assertTrue(now != null && now.getCurrentLocomotive() == train && "N".equals(now.getArrivedFrom())
                    && now.getArrivedAlong() == null, "precondition: the copy does not hold the same train on Tunnel from"
                    + " the north with no road");

                tile[0] = ui.getAutonomySession().getStationIndex().squareOf(now.getName());

                return null;
            }, true);

            assertNotNull(ui.getAutonomySession().trains().getArrivedAlong(tile[0]), "the answer was dropped when another"
                + " configuration was loaded in the wait, though the train stands there as it did (TDD5-C1: \"Follow the"
                + " train.\")");

            assertEquals(named(late.tunnelNow.getArrivedAlong()), named(late.tunnelPreRoad), "the running railway's copy"
                + " does not hold the road the operator gave, so the track beyond the switch is free under the tail"
                + " (TDD5-C1)");
        }
        finally
        {
            clearTunnel("TDU4-C1 train");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(was, false));

            try
            {
                ui.getAutonomySession().getStore().configurationFiles().deleteConfiguration(copy);
            }
            catch (Exception gone)
            {
            }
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
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU4-C2 train", 2313);

        final AutonomySession before = ui.getAutonomySession();
        final String active = before.getStore().getActiveConfiguration();
        final java.io.File[] file = new java.io.File[1];
        final long[] saved = new long[1];

        try
        {
            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                javax.swing.SwingUtilities.invokeAndWait(() ->
                {
                    ui.autonomyLifecycle().resetAutonomySession();
                    ui.getAutonomyViewerPanel().load(active, false);
                });

                for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

                assertTrue(ui.getAutonomySession() != before, "precondition: the setup was not replaced");

                java.lang.reflect.Method fileOf =
                    Reflect.method(before.getStore().getClass(), "configurationFile", String.class);

                file[0] = (java.io.File) fileOf.invoke(before.getStore(), active);
                saved[0] = file[0].lastModified();

                Thread.sleep(1100);

                return null;
            }, true);

            assertNull(late.tunnelNow.getArrivedAlong(), "an answer given after the setup was replaced was written to the"
                + " new railway's copy, through a setup nothing reads (TDU4-C4)");

            assertEquals(file[0].lastModified(), saved[0], "the setup replaced in the wait was saved over the new one's"
                + " file, with the reconciling save the reset avoids (TDU4-C2)");
        }
        finally
        {
            clearTunnel("TDU4-C2 train");
        }
    }

    /**
     * The facing is written before the question, so an answer dropped in the wait does not take it with it.
     *
     * MUTATION: write the facing with the road, after the question, and this fails.
     */
    @Test
    public void testTheFacingIsWrittenBeforeTheQuestion() throws Exception
    {
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU4-C4 facing", 2314);

        try
        {
            final TileKey tile = ui.getAutonomySession().getStationIndex().squareOf("Tunnel (southbound)");

            ui.getAutonomySession().trains().setFacing(tile, null);

            // A HEADING CHOSEN AT THE LANDING, as the paste door's own question leaves it.
            facingField().set(ui.diagramLocGestures(), org.traincontrol.automationui.TilePorts.Side.S);

            pasteAndAnswerLate(train, () ->
            {
                // TAKEN OFF IN THE WAIT: the answer is dropped.
                model.getAutoLayout().moveLocomotive(null, "Tunnel (southbound)", true);

                return null;
            }, false);

            assertNotNull(ui.getAutonomySession().trains().getFacing(tile), "a paste whose tail answer was dropped recorded no"
                + " facing - it waited for the answer, which only the road should (TDU3-C1)");
        }
        finally
        {
            facingField().set(ui.diagramLocGestures(), null);

            clearTunnel("TDU4-C4 facing");
        }
    }

    private static java.lang.reflect.Field facingField() throws Exception
    {
        java.lang.reflect.Field field = Reflect.field(org.traincontrol.gui.autonomy.DiagramTrainKeys.class, "facingChosenAtTheLanding");

        return field;
    }

    /**
     * A dropped ANSWER is logged, naming the train and the square; a Cancel of a question made stale is not.
     *
     * MUTATION: log every dropped reply, or none, and this fails.
     */
    @Test
    public void testOnlyADroppedAnswerIsLogged() throws Exception
    {
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU4-C3 log", 2315);

        try
        {
            String dropped = org.traincontrol.util.I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "Tunnel");

            String first = dropped.substring(0, Math.min(25, dropped.length()));

            // CANCELED: nothing to say.
            pasteAndAnswerLate(train, () ->
            {
                model.getAutoLayout().getPoint("Tunnel (southbound)").setArrivedFrom("S");

                return null;
            }, false);

            assertFalse(logged().contains(dropped), "a Cancel of a question made stale in the wait was logged as an"
                + " answer not recorded (TDU4-C3)");

            clearTunnel();

            // ANSWERED: said, naming the square as the diagram does.
            pasteAndAnswerLate(train, () ->
            {
                model.getAutoLayout().getPoint("Tunnel (southbound)").setArrivedFrom("S");

                return null;
            }, true);

            assertTrue(logged().contains(dropped), "an answer dropped because the train was turned in the wait was not"
                + " logged, naming the train and Tunnel (TDU4-C3): " + logged().substring(0, Math.min(400,
                    logged().length())) + " - looked for: " + first);
        }
        finally
        {
            clearTunnel("TDU4-C3 log");
        }
    }

    /** What the model has logged since the listener below was put on - every line the operator's log shows. */
    private static final StringBuilder LOGGED = new StringBuilder();

    /**
     * The model's logger, held here: java.util.logging keeps loggers only weakly, so a handler put on a logger nothing
     * else holds yet can be dropped by a garbage collection before the model's class loads.
     */
    private static final java.util.logging.Logger MODEL_LOG = java.util.logging.Logger.getLogger(org.traincontrol.marklin.MarklinControlStation.class.getName());

    static
    {
        MODEL_LOG.addHandler(
            new java.util.logging.Handler()
            {
                @Override
                public void publish(java.util.logging.LogRecord record)
                {
                    synchronized (LOGGED)
                    {
                        LOGGED.append(record.getMessage()).append('\n');
                    }
                }

                @Override
                public void flush()
                {
                }

                @Override
                public void close()
                {
                }
            });
    }

    /** The model's log, as the operator reads it. */
    private static String logged() throws Exception
    {
        for (int turn = 0; turn < 3; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

        synchronized (LOGGED)
        {
            return LOGGED.toString();
        }
    }

    /**
     * The right-click and locomotive-dialog doors ask the railway running when the answer comes back, not the one they
     * held before the question (read from source, as the pin above is).
     *
     * MUTATION: pass either door the railway it held before the question, and this fails naming it.
     */
    @Test
    public void testEveryDoorAsksTheRailwayRunningAtTheAnswer() throws Exception
    {
        // The three doors do this through the one helper, which recordTheTail() asserts.
        for (String file : new String[] {RECORD_TAIL})
        {
            String source = recordTheTail();

            int asked = source.indexOf("whereTheAnswerGoes(");

            assertTrue(asked > 0, "precondition: " + file + " no longer asks where the answer goes");

            String first = source.substring(asked, source.indexOf(",", asked));

            assertTrue(first.contains("runningNow("), file + " asks where the answer goes of a railway other than the one"
                + " running when it comes back (TDU4-C4): " + first);
        }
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
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU5-C1 train", 2316);

        final AutonomySession session = ui.getAutonomySession();
        final String was = session.getStore().getActiveConfiguration();
        final String renamed = was + " TDU5-C1";

        try
        {
            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                session.getStore().configurationFiles().renameConfiguration(was, renamed);

                assertEquals(session.getStore().getActiveConfiguration(), renamed, "precondition: the rename did not"
                    + " take");

                return null;
            }, true);

            assertEquals(named(late.tunnelNow.getArrivedAlong()), named(late.tunnelPreRoad), "the answer was dropped after"
                + " the configuration was only renamed in the wait - the railway was not rebuilt, and the train's tail now"
                + " stops at the switch (TDU5-C1)");
        }
        finally
        {
            clearTunnel("TDU5-C1 train");

            try
            {
                if (renamed.equals(session.getStore().getActiveConfiguration()))
                {
                    session.getStore().configurationFiles().renameConfiguration(renamed, was);
                }
            }
            catch (Exception back)
            {
            }
        }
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

    /** Cancel on the small window a waiting tail question leaves up. */
    private static void cancelTheQuestion() throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof javax.swing.JDialog) || !window.isShowing()) continue;

                if (!org.traincontrol.util.I18n.t("autolayout.ui.askArrivalSideTitle").equals(
                    ((javax.swing.JDialog) window).getTitle())) continue;

                javax.swing.JButton cancel = buttonNamed((java.awt.Container) window,
                    org.traincontrol.util.I18n.t("ui.cancel"));

                if (cancel != null) cancel.doClick();
            }
        });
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
        final org.traincontrol.base.Locomotive train = model.getLocByName("75 407 DB");

        assertNotNull(train, "precondition: this data has no 75 407 DB, the train the steps use");

        final Integer lengthWas = train.getTrainLength();

        AutonomySession session = ui.getAutonomySession();

        TileKey tunnel = session.getStationIndex().squareOf("Tunnel (southbound)");
        TileKey other = squareNamed(session, "BottomMainB");

        assertNotNull(tunnel, "precondition: no Tunnel square");
        assertNotNull(other, "precondition: no BottomMainB square");

        try
        {
            // STEP 1: a length of 5, standing on BottomMainB, then cut and pasted at Tunnel from the north.
            train.setTrainLength(5);

            standOn(train, other);

            final java.util.concurrent.atomic.AtomicBoolean pasted = pasteAtTunnelFromTheNorth(train, other, tunnel);

            // (a) STEP 2: a setting on another station, from the diagram's right-click - BottomMainB's "Can Be Chosen in
            // Full Autonomy" - which rebuilds the railway.
            Point before = model.getAutoLayout().getPoint("Tunnel (southbound)");

            flipAutoDestination(other);

            Point rebuilt = null;

            for (long end = System.currentTimeMillis() + 20000; System.currentTimeMillis() < end; )
            {
                rebuilt = model.getAutoLayout().getPoint("Tunnel (southbound)");

                if (rebuilt != null && rebuilt != before) break;

                Thread.sleep(100);
            }

            assertTrue(rebuilt != null && rebuilt != before, "precondition: changing BottomMainB's setting from the diagram"
                + " did not rebuild the railway, so the answer is not late in the way the steps make it");

            assertTrue(rebuilt.getCurrentLocomotive() == train, "precondition: the rebuild did not put 75 407 DB back on"
                + " Tunnel");

            // STEP 3: TunnelPre clicked.
            clickTunnelPre(session);

            awaitAnswered(pasted);

            Point tunnelNow = model.getAutoLayout().getPoint("Tunnel (southbound)");

            TailCrossedPrompt.Choice tunnelPre = null;

            for (TailCrossedPrompt.Choice choice : TailCrossedPrompt.choicesFor(model.getAutoLayout(), tunnelNow, "N", 5, null))
            {
                if (choice.getFarthest().getName().startsWith("TunnelPre")) tunnelPre = choice;
            }

            assertNotNull(tunnelPre, "precondition: the rebuilt railway offers a five-unit train at Tunnel no TunnelPre");

            assertEquals(named(tunnelNow.getArrivedAlong()), named(tunnelPre.getRoad()), "TunnelPre was clicked after a"
                + " setting was changed from the diagram, and the railway's Tunnel did not get the road to TunnelPre - the"
                + " grey behind Tunnel stops short (MT-576 step 3)");

            for (org.traincontrol.automation.Edge edge : tunnelNow.getArrivedAlong())
            {
                assertTrue(model.getAutoLayout().getEdge(edge.getName()) == edge, "the road written after the rebuild is"
                    + " made of the old railway's rails (MT-576 step 3): " + edge.getName());
            }

            // STEP 4: the setting put back.
            flipAutoDestination(other);

            for (int turn = 0; turn < 6; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

            // (b) STEP 5: pasted at Tunnel from the north again, the question waiting.
            final java.util.concurrent.atomic.AtomicBoolean again = pasteAtTunnelFromTheNorth(train, tunnel, tunnel);

            int from = logged().length();

            // STEP 6: taken off Tunnel with its right-click Remove.
            removeFromTheDiagram(tunnel, train);

            awaitAnswered(again);

            Point after = model.getAutoLayout().getPoint("Tunnel (southbound)");

            assertTrue(after.getCurrentLocomotive() == null, "precondition: 75 407 DB is still on Tunnel after Remove");

            List<org.traincontrol.automation.Edge> road = after.getArrivedAlong();

            assertTrue(road == null || road.isEmpty(), "a road was written behind Tunnel after 75 407 DB was taken off"
                + " while its tail question waited (MT-576): " + (road == null ? "none" : named(road)));

            String dropped = org.traincontrol.util.I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "Tunnel");

            assertFalse(logged().substring(from).contains(dropped), "the log says an answer was not recorded, and nobody"
                + " gave one: the question ended with its train (OB-636)");
        }
        finally
        {
            cancelTheQuestion();

            TailCrossedPrompt.answerForTests(null);
            org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(null);
            org.traincontrol.gui.autonomy.ArrivalSidePrompt.answerForTests(null);

            takeDownDialogs();

            train.setTrainLength(lengthWas);

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                Point at = model.getAutoLayout().getLocomotiveLocation(train);

                if (at != null) model.getAutoLayout().moveLocomotive(null, at.getName(), false);
            });

            clearTunnel();
        }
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
        final org.traincontrol.base.Locomotive train = model.getLocByName("75 407 DB");

        assertNotNull(train, "precondition: this data has no 75 407 DB, the train the steps use");

        final Integer lengthWas = train.getTrainLength();

        AutonomySession session = ui.getAutonomySession();

        TileKey tunnel = session.getStationIndex().squareOf("Tunnel (southbound)");
        TileKey other = squareNamed(session, "BottomMainB");

        assertNotNull(tunnel, "precondition: no Tunnel square");
        assertNotNull(other, "precondition: no BottomMainB square");

        java.awt.Window editor = null;

        try
        {
            train.setTrainLength(5);

            standOn(train, other);

            final java.util.concurrent.atomic.AtomicBoolean pasted = pasteAtTunnelFromTheNorth(train, other, tunnel);

            String roadBefore = ui.getAutonomySession().trains().getArrivedAlong(tunnel);

            // THE EDITOR, OPENED WHILE THE QUESTION WAITS.
            javax.swing.SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(tunnel.getPage()));

            for (long end = System.currentTimeMillis() + 60000; editor == null && System.currentTimeMillis() < end; )
            {
                Thread.sleep(100);

                for (java.awt.Window window : java.awt.Window.getWindows())
                {
                    if (window.isShowing() && "LayoutEditor".equals(window.getClass().getSimpleName())) editor = window;
                }
            }

            assertNotNull(editor, "precondition: the autonomy editor did not open while the question waited");

            for (int turn = 0; turn < 6; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

            int from = logged().length();

            // ON THE MAIN WINDOW'S DIAGRAM: the editor's own squares are lit too, and do not take the click.
            TileKey pre = tunnelPreSquare(session);

            LayoutLabel onTheMainWindow = null;

            for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(pre))
            {
                if (javax.swing.SwingUtilities.getWindowAncestor(label) == ui) onTheMainWindow = label;
            }

            assertNotNull(onTheMainWindow, "precondition: TunnelPre is not drawn on the main window's diagram");

            click(onTheMainWindow, 1);

            awaitAnswered(pasted);

            assertEquals(ui.getAutonomySession().trains().getArrivedAlong(tunnel), roadBefore, "TunnelPre, clicked after an editor"
                + " was opened in the wait, was written into the setup the editor holds a copy of - its Cancel would take it"
                + " back out (RLU-C9)");

            String dropped = org.traincontrol.util.I18n.f("autolayout.ui.logTailAnswerDroppedEditorOpened",
                train.getName(), "Tunnel");

            assertTrue(logged().substring(from).contains(dropped), "the log does not say the answer was not recorded"
                + " because an editor was opened while the question waited (RLU-C9): " + logged().substring(from));
        }
        finally
        {
            cancelTheQuestion();

            TailCrossedPrompt.answerForTests(null);
            org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(null);
            org.traincontrol.gui.autonomy.ArrivalSidePrompt.answerForTests(null);

            if (editor != null)
            {
                final java.awt.Window closing = editor;

                // LATER, NOT AND-WAIT: closing may ask whether to keep what was changed.
                javax.swing.SwingUtilities.invokeLater(() -> closing.dispatchEvent(
                    new java.awt.event.WindowEvent(closing, java.awt.event.WindowEvent.WINDOW_CLOSING)));

                for (long end = System.currentTimeMillis() + 10000; closing.isShowing()
                    && System.currentTimeMillis() < end; )
                {
                    Thread.sleep(100);

                    takeDownDialogs();
                }

                if (closing.isShowing()) javax.swing.SwingUtilities.invokeLater(closing::dispose);
            }

            takeDownDialogs();

            train.setTrainLength(lengthWas);

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                Point at = model.getAutoLayout().getLocomotiveLocation(train);

                if (at != null) model.getAutoLayout().moveLocomotive(null, at.getName(), false);
            });

            clearTunnel();
        }
    }

    /** The square the setup gives this name. */
    private static TileKey squareNamed(AutonomySession session, String name)
    {
        for (TileKey key : session.getStore().getNamedTiles())
        {
            if (name.equals(session.getStore().getPointName(key))) return key;
        }

        return null;
    }

    /** Stands the train on a copy of the square trains may stand on, as a hand drive leaves it. */
    private static void standOn(org.traincontrol.base.Locomotive train, TileKey square) throws Exception
    {
        AutonomySession session = ui.getAutonomySession();

        String copy = null;

        for (String name : session.getStationIndex().pointNamesAt(square))
        {
            Point point = model.getAutoLayout().getPoint(name);

            if (point != null && point.isDestination() && copy == null) copy = name;
        }

        assertNotNull(copy, "precondition: no copy of " + square + " a train may stand on");

        final String onto = copy;

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            for (Point point : model.getAutoLayout().getPoints())
            {
                if (point.getCurrentLocomotive() != null) model.getAutoLayout().moveLocomotive(null, point.getName(), false);
            }

            model.getAutoLayout().moveLocomotive(train.getName(), onto, false);
        });

        assertNotNull(model.getAutoLayout().getLocomotiveLocation(train), "precondition: the train could not be stood on "
            + square);
    }

    /**
     * Control+X over one square and Control+V over Tunnel, through the diagram's key door, facing south so it arrives
     * from the north; returns once the tail question waits on the diagram, with a flag set when the paste door returns.
     */
    private static java.util.concurrent.atomic.AtomicBoolean pasteAtTunnelFromTheNorth(
        org.traincontrol.base.Locomotive train, TileKey from, TileKey tunnel) throws Exception
    {
        final java.lang.reflect.Method door =
            Reflect.method(TrainControlUI.class, "locomotiveGestureOnDiagram", int.class, boolean.class);

        final Object[] cut = new Object[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                ui.diagramLocGestures().setHoveredDiagramTile(from.getPage(), from.getX(), from.getY());

                cut[0] = door.invoke(ui, java.awt.event.KeyEvent.VK_X, true);
            }
            catch (Exception refused)
            {
                cut[0] = refused;
            }
        });

        assertEquals(cut[0], Boolean.TRUE, "Control+X over the train was not taken");

        // FACING SOUTH, the way a train that came in from the north faces: what the cut remembered.
        Reflect.set(org.traincontrol.gui.autonomy.DiagramTrainKeys.class, ui.diagramLocGestures(), "cutFacing", org.traincontrol.automationui.TilePorts.Side.S);

        org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(org.traincontrol.automationui.TilePorts.Side.S);
        org.traincontrol.gui.autonomy.ArrivalSidePrompt.answerForTests("N");
        TailCrossedPrompt.answerForTests(null);

        final java.util.concurrent.atomic.AtomicBoolean returned = new java.util.concurrent.atomic.AtomicBoolean(false);

        // LATER, NOT AND-WAIT: the paste door waits for the answer, with the window live.
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            try
            {
                ui.diagramLocGestures().setHoveredDiagramTile(tunnel.getPage(), tunnel.getX(), tunnel.getY());

                door.invoke(ui, java.awt.event.KeyEvent.VK_V, true);
            }
            catch (Exception failed)
            {
                throw new RuntimeException(failed);
            }
            finally
            {
                returned.set(true);
            }
        });

        java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

        for (long end = System.currentTimeMillis() + 15000; armed.get(null) == null && !returned.get()
            && System.currentTimeMillis() < end; ) Thread.sleep(50);

        assertNotNull(armed.get(null), "precondition: the paste at Tunnel from the north left no tail question waiting on"
            + " the diagram (returned: " + returned.get() + ")");

        return returned;
    }

    /** The diagram's right-click on this square, as a right-click builds it. */
    private static javax.swing.JPopupMenu rightClickMenu(TileKey square) throws Exception
    {
        final Class<?> menuClass = Class.forName("org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu");

        final java.lang.reflect.Method gather =
            Reflect.method(menuClass, "gatherPathOptions", DiagramAutonomyContextMenu.Main.class, Point.class);

        final java.lang.reflect.Constructor<?> make = menuClass.getDeclaredConstructor(DiagramAutonomyContextMenu.Main.class,
            TileKey.class, TileKey.class, Class.forName("org.traincontrol.gui.autonomy.DiagramAutonomyContextMenu$PathOptions"));

        make.setAccessible(true);

        final Point[] standing = new Point[1];

        javax.swing.SwingUtilities.invokeAndWait(() -> standing[0] = ui.stationCaptions().getAutonomyPointForTile(square));

        final Object options = gather.invoke(null, ui, standing[0]);

        final javax.swing.JPopupMenu[] menu = new javax.swing.JPopupMenu[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                menu[0] = (javax.swing.JPopupMenu) make.newInstance(ui, square, square, options);
            }
            catch (ReflectiveOperationException failed)
            {
                throw new IllegalStateException(failed);
            }
        });

        return menu[0];
    }

    /** "Can Be Chosen in Full Autonomy" on the square's right-click, under its setup menu, flipped. */
    private static void flipAutoDestination(TileKey square) throws Exception
    {
        javax.swing.JPopupMenu menu = rightClickMenu(square);

        final javax.swing.JMenuItem item = itemNamed(menu, org.traincontrol.util.I18n.t("autosetup.ui.menuStationSettings"));

        assertNotNull(item, "the diagram's right-click on " + square + " has no Station Settings item");

        javax.swing.SwingUtilities.invokeAndWait(item::doClick);

        org.traincontrol.gui.autonomyeditor.StationSettingsWindow window =
            support.StationDoors.showing(org.traincontrol.gui.autonomyeditor.StationSettingsWindow.class);

        support.StationDoors.press(window, "station.fullAutonomy");

        support.StationDoors.close(window);

        for (int turn = 0; turn < 6; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    /** The train's right-click Remove, on the diagram. */
    private static void removeFromTheDiagram(TileKey square, org.traincontrol.base.Locomotive train) throws Exception
    {
        javax.swing.JPopupMenu menu = rightClickMenu(square);

        final javax.swing.JMenuItem item = itemNamed(menu, org.traincontrol.util.I18n.f("layout.ui.menuRemoveLocomotive",
            train.getName()));

        assertNotNull(item, "the diagram's right-click on Tunnel has no Remove " + train.getName());

        javax.swing.SwingUtilities.invokeLater(item::doClick);

        for (long end = System.currentTimeMillis() + 10000; model.getAutoLayout().getLocomotiveLocation(train) != null
            && System.currentTimeMillis() < end; ) Thread.sleep(50);
    }

    /** The square of the TunnelPre choice in the tail question asked at Tunnel (southbound), for a train of 5 from the north. */
    private static TileKey tunnelPreSquare(AutonomySession session)
    {
        TileKey square = null;

        for (TailCrossedPrompt.Choice choice : TailCrossedPrompt.choicesFor(model.getAutoLayout(),
            model.getAutoLayout().getPoint("Tunnel (southbound)"), "N", 5, null))
        {
            if (choice.getFarthest().getName().startsWith("TunnelPre")) square = session.getStationIndex().squareOf(
                choice.getFarthest());
        }

        assertNotNull(square, "precondition: no TunnelPre square to click");

        return square;
    }

    private static void clickTunnelPre(AutonomySession session) throws Exception
    {
        TileKey square = tunnelPreSquare(session);

        java.util.Set<LayoutLabel> labels = ui.getDiagramTileRegistry().labelsFor(square);

        assertFalse(labels.isEmpty(), "precondition: TunnelPre is not drawn on the diagram");

        click(labels.iterator().next(), 1);
    }

    private static void awaitAnswered(java.util.concurrent.atomic.AtomicBoolean returned) throws Exception
    {
        for (long end = System.currentTimeMillis() + 15000; !returned.get() && System.currentTimeMillis() < end; )
        {
            Thread.sleep(50);
        }

        assertTrue(returned.get(), "the paste door did not return after TunnelPre was clicked");

        for (int turn = 0; turn < 6; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });
    }

    /** The names a road is written by, for comparing roads of two builds of the railway. */
    private static String named(java.util.List<org.traincontrol.automation.Edge> road)
    {
        return org.traincontrol.automation.StandingTrains.namesOfRoad(road);
    }

    /** Takes a train off every copy and out of the setup, so the next claim starts from an empty Tunnel. */
    private static void clearTunnel(String... names) throws Exception
    {
        takeDownDialogs();

        Point tunnel = model.getAutoLayout().getPoint("Tunnel (southbound)");

        if (tunnel != null)
        {
            tunnel.setLocomotive(null);
            tunnel.setArrivedFrom(null);
            tunnel.setArrivedAlong(null);
        }

        for (String name : names) model.deleteLoc(name);
    }

    /**
     * An answer given after the running railway was rebuilt reaches the railway: the door must ask the running
     * railway's copy, not the one it placed the train on, or the railway's own Tunnel never gets the road.
     *
     * MUTATION: ask the copy the door placed the train on rather than the running railway's, and this fails.
     */
    @Test
    public void testAnAnswerAfterARebuildReachesTheRailway() throws Exception
    {
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDU3-B1 train", 2305);

        try
        {
            final Point before = model.getAutoLayout().getPoint("Tunnel (southbound)");

            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                // WHAT A SETUP CHANGE FROM THE DIAGRAM POSTS.
                javax.swing.SwingUtilities.invokeAndWait(() -> ui.rebuildRunningLayoutFromSetup());

                for (int turn = 0; turn < 4; turn++) javax.swing.SwingUtilities.invokeAndWait(() -> { });

                Point now = model.getAutoLayout().getPoint("Tunnel (southbound)");

                assertTrue(now != null && now != before, "precondition: the rebuild did not build a new Tunnel copy");

                assertTrue(now.getCurrentLocomotive() == train, "precondition: the rebuild did not put the train back"
                    + " on Tunnel");

                return null;
            }, true);

            assertEquals(named(late.tunnelNow.getArrivedAlong()), named(late.tunnelPreRoad), "TunnelPre was clicked after"
                + " the railway was rebuilt, and the railway's Tunnel copy did not get the road - the train's tail stops at"
                + " the switch and another train can be routed into it (TDU3-B1)");

            // AND IN THE NEW RAILWAY'S OWN EDGES: the answer's road is the old railway's, whose edges end at
            // copies nothing runs on any more.
            for (org.traincontrol.automation.Edge edge : late.tunnelNow.getArrivedAlong())
            {
                assertTrue(model.getAutoLayout().getEdge(edge.getName()) == edge, "the road written after a rebuild is"
                    + " made of the old railway's edges, not the running railway's (TDU4-C4): " + edge.getName());
            }
        }
        finally
        {
            clearTunnel("TDU3-B1 train");
        }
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
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDD3-C7 road", 2306);

        try
        {
            final String[] driven = new String[1];

            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                Point tunnel = model.getAutoLayout().getPoint("Tunnel (southbound)");

                // THE ROAD ALONE: the same train, the same side, and the road a run drove it back in by.
                tunnel.setArrivedAlong(tunnelQuestion().tunnelPre.getRoad());

                driven[0] = named(tunnel.getArrivedAlong());

                return null;
            }, false);

            assertEquals(named(late.tunnelNow.getArrivedAlong()), driven[0], "a late Cancel wrote over the road a run"
                + " brought the same train back by - its tail stops at the switch (TDD3-C7)");
        }
        finally
        {
            clearTunnel("TDD3-C7 road");
        }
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
        org.traincontrol.base.Locomotive first = model.newMM2Locomotive("TDD3-C7 first", 2307);
        org.traincontrol.base.Locomotive second = model.newMM2Locomotive("TDD3-C7 second", 2308);

        try
        {
            second.setTrainLength(5);

            LateAnswer late = pasteAndAnswerLate(first, () ->
            {
                Layout layout = model.getAutoLayout();
                Point tunnel = layout.getPoint("Tunnel (southbound)");

                assertTrue(layout.moveLocomotive(second.getName(), tunnel.getName(), false), "precondition: the second"
                    + " train could not be put at Tunnel");

                tunnel.setArrivedFrom("N");
                tunnel.setArrivedAlong(null);

                return null;
            }, true);

            assertNull(late.tunnelNow.getArrivedAlong(), "the first train's late answer gave the second train, put on the"
                + " copy by hand, the first train's road (TDD3-C7)");
        }
        finally
        {
            clearTunnel("TDD3-C7 first", "TDD3-C7 second");
        }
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
        org.traincontrol.base.Locomotive train = model.newMM2Locomotive("TDD3-C7 side", 2309);

        try
        {
            LateAnswer late = pasteAndAnswerLate(train, () ->
            {
                model.getAutoLayout().getPoint("Tunnel (southbound)").setArrivedFrom("S");

                return null;
            }, true);

            assertNull(late.tunnelNow.getArrivedAlong(), "a late click on TunnelPre was written for a train recorded"
                + " since as having come in from the other side (TDD3-C7)");
        }
        finally
        {
            clearTunnel("TDD3-C7 side");
        }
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
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        final String notKnown = org.traincontrol.util.I18n.t("autosetup.ui.tailCrossedNotKnown");
        final String cancel = org.traincontrol.util.I18n.t("ui.cancel");

        java.lang.reflect.Field armed = Reflect.field(TailCrossedPrompt.class, "armed");

        ExecutorService asker = Executors.newSingleThreadExecutor();

        final org.traincontrol.gui.layouteditor.LayoutEditor[] editor = new org.traincontrol.gui.layouteditor.LayoutEditor[1];

        java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");

        try
        {
            // ON THE DIAGRAM
            Future<TailCrossedPrompt.Answer> asked = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "OB tail train", ui, null));

            javax.swing.JDialog prompt = awaitTheQuestion();

            List<String> buttons = new java.util.ArrayList<>();

            javax.swing.JButton cancelButton = buttonsOf(prompt.getContentPane(), buttons, cancel);

            assertFalse(buttons.contains(notKnown), "the tail question on the diagram still offers \"" + notKnown + "\": "
                + buttons + " - Adam: \"drop not known, keep cancel\"");

            assertNotNull(cancelButton, "the tail question on the diagram offers no Cancel: " + buttons);

            javax.swing.SwingUtilities.invokeAndWait(cancelButton::doClick);

            assertFalse(asked.get(10, TimeUnit.SECONDS).wasAnswered(), "Cancel on the diagram was taken as an answer");

            // AS THE LIST, with an editor open
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                editor[0] = new org.traincontrol.gui.layouteditor.LayoutEditor(model.getLayout("1 - Main"), 30, ui, 0);
                editor[0].pack();
            });

            open.set(ui, editor[0]);

            Future<TailCrossedPrompt.Answer> listed = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "OB tail train", ui, null));

            javax.swing.JDialog list = awaitTheQuestion();

            final javax.swing.JOptionPane pane = findPane(list.getContentPane());

            assertNotNull(pane, "precondition: the tail question as the list has no option pane");

            List<String> options = new java.util.ArrayList<>();

            for (Object option : pane.getOptions()) options.add(String.valueOf(option));

            assertFalse(options.contains(notKnown), "the tail question as the list still offers \"" + notKnown + "\": "
                + options);

            assertTrue(options.contains(cancel), "the tail question as the list offers no Cancel: " + options);

            javax.swing.SwingUtilities.invokeAndWait(() -> pane.setValue(cancel));

            assertFalse(listed.get(10, TimeUnit.SECONDS).wasAnswered(), "Cancel on the list was taken as an answer");
        }
        finally
        {
            takeDownDialogs();

            // A question left waiting on the diagram is dismissed, so nothing holds the next class.
            if (armed.get(null) != null)
            {
                TailCrossedPrompt.answerForTests(TailCrossedPrompt.DISMISSED);

                takeDownDialogs();

                TailCrossedPrompt.answerForTests(null);
            }

            open.set(ui, null);

            if (editor[0] != null) javax.swing.SwingUtilities.invokeAndWait(() -> editor[0].dispose());

            asker.shutdownNow();
        }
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
        TailCrossedPrompt.answerForTests(null);

        final TunnelQuestion q = tunnelQuestion();

        ExecutorService asker = Executors.newSingleThreadExecutor();

        final org.traincontrol.gui.layouteditor.LayoutEditor[] editor = new org.traincontrol.gui.layouteditor.LayoutEditor[1];

        java.lang.reflect.Field open = Reflect.field(TrainControlUI.class, "openEditor");

        try
        {
            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                editor[0] = new org.traincontrol.gui.layouteditor.LayoutEditor(model.getLayout("1 - Main"), 30, ui, 0);
                editor[0].pack();
            });

            open.set(ui, editor[0]);

            Future<TailCrossedPrompt.Answer> listed = asker.submit(() ->
                TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5, "OB tail train", ui, null));

            final javax.swing.JOptionPane pane = findPane(awaitTheQuestion().getContentPane());

            assertNotNull(pane, "precondition: the tail question as the list has no option pane");

            support.PopupShape shown = support.PopupShape.of(pane);

            javax.swing.SwingUtilities.invokeAndWait(() -> pane.setValue(org.traincontrol.util.I18n.t("ui.cancel")));

            listed.get(10, TimeUnit.SECONDS);

            assertTrue(shown.sentence.startsWith(org.traincontrol.util.I18n.t("autolayout.ui.askTailCrossed")
                .split("\\{0\\}")[0].trim()), "precondition: this is not the tail question: " + shown);

            assertTrue(shown.width <= support.PopupShape.MAX_WIDTH, "the tail question is " + shown.width + " px wide: "
                + shown);
        }
        finally
        {
            takeDownDialogs();

            open.set(ui, null);

            if (editor[0] != null) javax.swing.SwingUtilities.invokeAndWait(() -> editor[0].dispose());

            asker.shutdownNow();
        }
    }

    /** The tail question once it is on screen, by its title. */
    private static javax.swing.JDialog awaitTheQuestion() throws Exception
    {
        String title = org.traincontrol.util.I18n.t("autolayout.ui.askArrivalSideTitle");

        for (long end = System.currentTimeMillis() + 15000; System.currentTimeMillis() < end; )
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (window instanceof javax.swing.JDialog && window.isShowing()
                    && title.equals(((javax.swing.JDialog) window).getTitle()))
                {
                    javax.swing.SwingUtilities.invokeAndWait(() -> { });

                    return (javax.swing.JDialog) window;
                }
            }

            Thread.sleep(100);
        }

        fail("the tail question did not come up");

        return null;
    }

    /** Every button's text in a container, and the one with the given text. */
    private static javax.swing.JButton buttonsOf(java.awt.Container in, List<String> texts, String wanted)
    {
        javax.swing.JButton found = null;

        for (java.awt.Component c : in.getComponents())
        {
            if (c instanceof javax.swing.JButton)
            {
                texts.add(((javax.swing.JButton) c).getText());

                if (wanted.equals(((javax.swing.JButton) c).getText())) found = (javax.swing.JButton) c;
            }

            if (c instanceof java.awt.Container)
            {
                javax.swing.JButton inner = buttonsOf((java.awt.Container) c, texts, wanted);

                if (inner != null) found = inner;
            }
        }

        return found;
    }

    private static javax.swing.JOptionPane findPane(java.awt.Container in)
    {
        return support.Components.inside(in, javax.swing.JOptionPane.class);
    }

    /** What happens while the tail question about a train at Tunnel waits. */
    private interface InTheWait
    {
        void run(TileKey tunnel, org.traincontrol.base.Locomotive train) throws Exception;
    }

    private static Object armed()
    {
        try
        {
            return Reflect.field(TailCrossedPrompt.class, "armed").get(null);
        }
        catch (ReflectiveOperationException unreadable)
        {
            throw new IllegalStateException(unreadable);
        }
    }

    /** The diagram's Station Settings on this square, as its right-click opens it. */
    private static org.traincontrol.gui.autonomyeditor.StationSettingsWindow stationSettings(TileKey square) throws Exception
    {
        final javax.swing.JMenuItem item = itemNamed(rightClickMenu(square), org.traincontrol.util.I18n.t("autosetup.ui.menuStationSettings"));

        javax.swing.SwingUtilities.invokeAndWait(item::doClick);

        return support.StationDoors.showing(org.traincontrol.gui.autonomyeditor.StationSettingsWindow.class);
    }

    /** One name per train asked about, as a deleted one may still be in the setup. */
    private static int trainsAskedAbout;

    /**
     * Asks about a train of 5 put at Tunnel from the north, by Control+V or in Station Settings' Train tab, and runs
     * `inTheWait` with the question waiting.
     */
    private static void whileItWaits(boolean inStationSettings, InTheWait inTheWait) throws Exception
    {
        final org.traincontrol.base.Locomotive train = model.newMM2Locomotive("OB-636 train "
            + ++trainsAskedAbout, 2321);
        final TileKey tunnel = ui.getAutonomySession().getStationIndex().squareOf("Tunnel (southbound)");
        final TileKey other = squareNamed(ui.getAutonomySession(), "BottomMainB");

        try
        {
            train.setTrainLength(5);

            standOn(train, other);

            if (inStationSettings)
            {
                org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(org.traincontrol.automationui.TilePorts.Side.S);
                org.traincontrol.gui.autonomy.ArrivalSidePrompt.answerForTests("N");
                TailCrossedPrompt.answerForTests(null);

                support.StationDoors.pickTrain(stationSettings(tunnel), train.getName());

                assertTrue(support.Components.waitFor(() -> tailQuestion() != null, 15000), "precondition: placing the"
                    + " train in Station Settings asked no tail question on the diagram");
            }
            else pasteAtTunnelFromTheNorth(train, other, tunnel);

            assertNotNull(armed(), "precondition: no tail question waits on the diagram");

            inTheWait.run(tunnel, train);
        }
        finally
        {
            cancelTheQuestion();

            org.traincontrol.gui.autonomy.FacingPrompt.answerForTests(null);
            org.traincontrol.gui.autonomy.ArrivalSidePrompt.answerForTests(null);

            takeDownDialogs();

            clearTunnel(train.getName());
        }
    }

    /** The small window of a tail question on the diagram, or null. */
    private static java.awt.Window tailQuestion()
    {
        for (java.awt.Window window : java.awt.Window.getWindows())
        {
            if (window.isShowing() && window instanceof javax.swing.JDialog && org.traincontrol.util.I18n.t(
                "autolayout.ui.askArrivalSideTitle").equals(((javax.swing.JDialog) window).getTitle())) return window;
        }

        return null;
    }

    /**
     * The question ends as its Cancel does after `door`: no window, no road written, nothing logged, and the next click
     * on TunnelPre is the sensor's.
     */
    private static void assertEndsIt(String door, boolean inStationSettings, InTheWait inTheWait) throws Exception
    {
        whileItWaits(inStationSettings, (tunnel, train) ->
        {
            final TileKey pre = tunnelPreSquare(ui.getAutonomySession());
            final String sensor = tunnelQuestion().tunnelPre.getFarthest().getS88();
            final boolean before = model.getFeedbackState(sensor);
            final int from = logged().length();

            inTheWait.run(tunnel, train);

            try
            {
                assertTrue(support.Components.waitFor(() -> tailQuestion() == null, 5000), door + " left the tail"
                    + " question's window up (OB-636)");

                assertTrue(support.Components.waitFor(() -> armed() == null, 5000), door + " left the tail question waiting with nothing to answer it in (OB-636)");

                click(onTheMainWindow(pre), 1);

                assertEquals(model.getFeedbackState(sensor), !before, "after " + door + " a click on TunnelPre did not"
                    + " reach the sensor (OB-636)");

                String said = org.traincontrol.util.I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "Tunnel");

                assertFalse(logged().substring(from).contains(said), door + " logged an answer nobody gave");

                Point now = model.getAutoLayoutIfLoaded() == null ? null : model.getAutoLayoutIfLoaded().getPoint(
                    "Tunnel (southbound)");

                assertTrue(now == null || now.getArrivedAlong() == null, door + " wrote a road nobody chose");
            }
            finally
            {
                model.setFeedbackState(sensor, before);
            }
        });
    }

    /** The square's label on the main window's diagram, not an editor's. */
    private static LayoutLabel onTheMainWindow(TileKey square)
    {
        for (LayoutLabel label : ui.getDiagramTileRegistry().labelsFor(square))
        {
            if (javax.swing.SwingUtilities.getWindowAncestor(label) == ui) return label;
        }

        throw new AssertionError("precondition: " + square + " is not drawn on the main window's diagram");
    }

    /**
     * The question goes with the window it hangs off: Station Settings, closed, or closed by the autonomy editor.
     *
     * MUTATION: drop `isShowing` from `DiagramPick.stillAsks`, and this fails.
     */
    @Test
    public void testTheQuestionGoesWithItsWindow() throws Exception
    {
        assertEndsIt("closing Station Settings", true, (tunnel, train) -> support.StationDoors.close(
            support.StationDoors.showing(org.traincontrol.gui.autonomyeditor.StationSettingsWindow.class)));

        final java.awt.Window[] editor = new java.awt.Window[1];

        try
        {
            assertEndsIt("opening the autonomy editor", true, (tunnel, train) ->
            {
                javax.swing.SwingUtilities.invokeLater(() -> ui.editorWindows().openAutonomyEditorOnPage(tunnel.getPage()));

                assertTrue(support.Components.waitFor(() -> (editor[0] = ui.openLayoutEditorWindow()) != null, 60000),
                    "precondition: the autonomy editor did not open while the question waited");
            });
        }
        finally
        {
            final java.awt.Window closing = editor[0];

            if (closing != null)
            {
                javax.swing.SwingUtilities.invokeLater(() -> closing.dispatchEvent(
                    new java.awt.event.WindowEvent(closing, java.awt.event.WindowEvent.WINDOW_CLOSING)));

                assertTrue(support.Components.waitFor(() -> !closing.isShowing(), 15000), "the editor did not close");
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
        assertEndsIt("Remove on the right-click", false, (tunnel, train) -> removeFromTheDiagram(tunnel, train));

        assertEndsIt("a program's move", false, (tunnel, train) -> moveToBottomMainB(train));

        assertEndsIt("deleting the train", false, (tunnel, train) -> model.deleteLoc(train.getName()));
    }

    private static void moveToBottomMainB(org.traincontrol.base.Locomotive train)
    {
        for (String name : ui.getAutonomySession().getStationIndex().pointNamesAt(squareNamed(ui.getAutonomySession(), "BottomMainB")))
        {
            if (!model.getAutoLayout().getPoint(name).isDestination()) continue;

            assertTrue(model.getAutoLayout().moveLocomotive(train.getName(), name, false), "precondition: not moved");

            return;
        }
    }

    /**
     * The click and the placement right after the train goes are not the question's: neither waits for the watch.
     *
     * MUTATION: drop `stillAsks` from `takesTheClick` or from `DiagramPick.of`, and this fails.
     */
    @Test
    public void testTheQuestionOfATrainThatWentTakesNothing() throws Exception
    {
        whileItWaits(false, (tunnel, train) ->
        {
            final LayoutLabel label = onTheMainWindow(tunnelPreSquare(ui.getAutonomySession()));
            final boolean[] taken = new boolean[1];

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                moveToBottomMainB(train);

                taken[0] = TailCrossedPrompt.takesTheClick(label, 1);
            });

            assertFalse(taken[0], "a click on the diagram went to the question of a train that is gone (OB-636)");
        });

        whileItWaits(false, (tunnel, train) ->
        {
            final TunnelQuestion q = tunnelQuestion();
            final Object first = armed();

            javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                moveToBottomMainB(train);

                javax.swing.SwingUtilities.invokeLater(() -> TailCrossedPrompt.askAfterPlacement(q.layout, q.tunnel, "N", 5,
                    "OB-636 next train", ui, null));
            });

            assertTrue(support.Components.waitFor(() -> armed() != null && armed() != first, 5000), "the next train's question was not put on the diagram, for the"
                + " question of a train that is gone (OB-636)");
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
        final String was = ui.getAutonomySession().getStore().getActiveConfiguration();
        final String without = "OB-636 without the train";

        ui.getAutonomySession().getStore().configurationFiles().createConfiguration(without, was);

        try
        {
            assertEndsIt("loading another configuration", false, (tunnel, train) ->
                javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(without, true)));

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(was, false));

            assertEndsIt("reading the setup again", false, (tunnel, train) -> javax.swing.SwingUtilities.invokeAndWait(() ->
            {
                ui.autonomyLifecycle().resetAutonomySession();
                ui.getAutonomyViewerPanel().load(was, false);
            }));

            assertEndsIt("Stop Using Autonomy", false, (tunnel, train) -> javax.swing.SwingUtilities.invokeLater(() ->
                ui.autonomyLifecycle().unloadAutonomy()));
        }
        finally
        {
            javax.swing.SwingUtilities.invokeAndWait(() -> ui.getAutonomyViewerPanel().load(was, false));

            ui.getAutonomySession().getStore().configurationFiles().deleteConfiguration(without);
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
        whileItWaits(false, (tunnel, train) ->
        {
            final Object asked = armed();

            nameTunnel(tunnel, "Tunnel Two");

            try
            {
                assertFalse(support.Components.waitFor(() -> armed() != asked, 1000), "renaming the station ended the"
                    + " tail question");
            }
            finally
            {
                nameTunnel(tunnel, "Tunnel");
            }

            assertTrue(model.renameLoc(train.getName(), train.getName() + " renamed"), "precondition: the train was not"
                + " renamed");

            assertFalse(support.Components.waitFor(() -> armed() != asked, 1000), "renaming the train ended its tail"
                + " question");
        });
    }

    private static void nameTunnel(TileKey tunnel, String name) throws Exception
    {
        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            ui.getAutonomySession().stations().setPointName(tunnel, name);
            ui.rebuildRunningLayoutFromSetup(true, null);
        });
    }

    /** The squares a road runs over, which a rename leaves alone. */
    private static List<String> squaresOf(List<org.traincontrol.automation.Edge> road)
    {
        List<String> squares = new java.util.ArrayList<>();

        for (org.traincontrol.automation.Edge rail : road) squares.add(rail.getStart().getSquare() + " > " + rail.getEnd().getSquare());

        return squares;
    }

    /** The road the setup on disk has for this train, or null. */
    private static String roadOnDisk(String train) throws Exception
    {
        final org.traincontrol.automationui.AutonomyCompanionStore store = ui.getAutonomySession().getStore();
        final java.io.File file = (java.io.File) Reflect.method(store.getClass(), "configurationFile", String.class).invoke(
            store, store.getActiveConfiguration());

        org.json.JSONObject place = placeOf(new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(
            file.toPath()), java.nio.charset.StandardCharsets.UTF_8)), train);

        return place == null || place.isNull("arrivedAlong") ? null : place.get("arrivedAlong").toString();
    }

    /** Types a name into the square's Station Settings, opened from the diagram's right-click, and closes them. */
    private static void rename(TileKey square, String name) throws Exception
    {
        org.traincontrol.gui.autonomyeditor.StationSettingsWindow window = stationSettings(square);

        support.StationDoors.typeAndEnter(window, "station.name", name);
        support.StationDoors.close(window);

        assertEquals(ui.getAutonomySession().getStore().getPointName(square), name, "precondition: not renamed");
    }

    /**
     * TunnelPre's click after `renamed` puts the tail where it does with nothing renamed: on the railway, on disk and in
     * the squares the diagram marks since the click, which it returns.
     */
    private static java.util.Set<TileKey> assertRecordedAfter(String what, boolean inStationSettings, InTheWait renamed)
        throws Exception
    {
        final java.util.Set<TileKey> marked = new java.util.HashSet<>();

        // An earlier claim's load may still say which deleted train it left out, over this claim's picker
        takeDownDialogs();

        whileItWaits(inStationSettings, (tunnel, train) ->
        {
            final TileKey pre = tunnelPreSquare(ui.getAutonomySession());
            final Object asked = armed();
            final List<String> clicked = squaresOf(tunnelQuestion().tunnelPre.getRoad());
            final int from = logged().length();

            try
            {
                renamed.run(tunnel, train);

                support.CoveredMarks.settle(ui);

                final java.util.Set<TileKey> waiting = new java.util.HashSet<>(ui.washedSquares());

                click(onTheMainWindow(pre), 1);

                assertTrue(support.Components.waitFor(() -> armed() == null, 5000), "the click did not answer the question");

                // MUTATION: in `TailCrossedPrompt.finish`, take out `watch.stop()`, and each question leaves a timer going
                assertFalse(((javax.swing.Timer) Reflect.get(asked.getClass(), asked, "watch")).isRunning(),
                    "the answered question goes on watching");

                support.Components.waitFor(() -> roadBehind(train) != null, 5000);

                assertNotNull(roadBehind(train), what + " while the tail question waited lost its answer (OB-668): "
                    + logged().substring(from));

                assertEquals(squaresOf(roadBehind(train)), clicked, what + " recorded another road than the one clicked");

                assertTrue(support.Components.waitFor(() ->
                {
                    try
                    {
                        return named(roadBehind(train)).equals(roadOnDisk(train.getName()));
                    }
                    catch (Exception beingWritten)
                    {
                        return false;
                    }
                }, 5000), what + " left another road on disk: " + roadOnDisk(train.getName()) + ", not " + named(roadBehind(train)));

                support.CoveredMarks.settle(ui);

                marked.addAll(ui.washedSquares());
                marked.removeAll(waiting);

                assertFalse(marked.isEmpty(), what + " left the diagram as it was before the click");
            }
            finally
            {
                cancelTheQuestion();

                nameTunnel(tunnel, "OB-668 to put back");
                nameTunnel(pre, "TunnelPre");
                nameTunnel(tunnel, "Tunnel");
            }
        });

        return marked;
    }

    /** The road behind this train on the railway running now, or null. */
    private static List<org.traincontrol.automation.Edge> roadBehind(org.traincontrol.base.Locomotive train)
    {
        Point at = model.getAutoLayout().getLocomotiveLocation(train);

        return at == null ? null : at.getArrivedAlong();
    }

    /**
     * The train's own station renamed in the wait, once or twice, keeps the answer.
     *
     * MUTATION: ask the railway running for the old name in `whereTheAnswerGoes`, and this fails.
     */
    @Test
    public void testItsStationRenamedInTheWaitKeepsTheAnswer() throws Exception
    {
        final java.util.Set<TileKey> marked = assertRecordedAfter("nothing", false, (tunnel, train) -> { });

        assertEquals(assertRecordedAfter("renaming the train's station in its own window", true, (tunnel, train) ->
            support.StationDoors.typeAndEnter(support.StationDoors.showing(
                org.traincontrol.gui.autonomyeditor.StationSettingsWindow.class), "station.name", "Tunnel Two")), marked);

        assertEquals(assertRecordedAfter("renaming the station twice", false, (tunnel, train) ->
        {
            rename(tunnel, "Tunnel Two");
            rename(tunnel, "Tunnel Three");
        }), marked);

        // And the train itself, its new name told to the window as in the program
        assertEquals(assertRecordedAfter("renaming the train", true, (tunnel, train) ->
        {
            Reflect.set(MarklinControlStation.class, model, "view", ui);

            try
            {
                javax.swing.SwingUtilities.invokeAndWait(() -> model.renameLoc(train.getName(), train.getName() + " renamed"));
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
        final java.util.Set<TileKey> marked = assertRecordedAfter("nothing", false, (tunnel, train) -> { });

        assertEquals(assertRecordedAfter("renaming TunnelPre", false, (tunnel, train) ->
            rename(tunnelPreSquare(ui.getAutonomySession()), "Before It")), marked);

        assertEquals(assertRecordedAfter("renaming both", false, (tunnel, train) ->
        {
            rename(tunnelPreSquare(ui.getAutonomySession()), "Before It");
            rename(tunnel, "Tunnel Two");
        }), marked);

        assertEquals(assertRecordedAfter("exchanging the two names", false, (tunnel, train) ->
        {
            final TileKey pre = tunnelPreSquare(ui.getAutonomySession());

            rename(tunnel, "Between");
            rename(pre, "Tunnel");
            rename(tunnel, "TunnelPre");
        }), marked);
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
        final AutonomySession session = ui.getAutonomySession();
        final Layout before = model.getAutoLayout();
        final TileKey rampDown = squareNamed(session, "RampDown");
        final TileKey tunnel = squareNamed(session, "Tunnel");
        final java.lang.reflect.Method nameNow = Reflect.method(TailCrossedPrompt.class, "nameNow", Layout.class, Point.class);

        int turning = 0;

        try
        {
            nameTunnel(tunnel, "OB-668 between");
            nameTunnel(rampDown, "Tunnel");
            nameTunnel(tunnel, "RampDown");

            for (Point was : before.getPoints())
            {
                String wanted = was.getName().startsWith("RampDown") ? was.getName().replace("RampDown", "Tunnel")
                    : was.getName().startsWith("Tunnel (") ? was.getName().replace("Tunnel", "RampDown") : was.getName();

                assertEquals(nameNow.invoke(null, model.getAutoLayout(), was), wanted, was.getName());

                if (!wanted.equals(was.getName()) && was.getName().contains("reverse")) turning++;
            }

            assertTrue(turning > 0, "precondition: neither RampDown nor Tunnel has a turning copy");

            Point gone = before.getPoint("Tunnel (southbound)");

            // A road the train had as it was asked is the same road under its new names
            final org.traincontrol.base.Locomotive train = model.newMM2Locomotive("OB-668 train", 2322);
            final Point now = model.getAutoLayout().getPoint("RampDown (southbound)");
            final org.traincontrol.automation.Edge had = before.getIncomingEdges(gone).iterator().next();

            gone.setLocomotive(train);
            now.setLocomotive(train);
            now.setArrivedAlong(java.util.Collections.singletonList(model.getAutoLayout().getEdge(
                (String) nameNow.invoke(null, model.getAutoLayout(), had.getStart()), now.getName())));

            assertEquals(TailCrossedPrompt.whereTheAnswerGoes(model.getAutoLayout(), gone, train, null,
                java.util.Collections.singletonList(had), true), now, "the road the train had was taken for another");

            model.deleteLoc(train.getName());
            gone.setLocomotive(null);
            now.setLocomotive(null);
            now.setArrivedAlong(null);

            final String square = gone.getSquare();
            final String facing = gone.getCopyFacing();

            try
            {
                gone.setCopyFacing("a way no copy faces");
                assertNull(nameNow.invoke(null, model.getAutoLayout(), gone), "a copy facing another way was taken for it");

                gone.setCopyFacing(facing);
                gone.setSquare("a square that is gone");
                assertNull(nameNow.invoke(null, model.getAutoLayout(), gone), "a copy of another square was taken for it");

                gone.setSquare(square);
                model.getAutoLayout().getPoint("RampDown (northbound)").setCopyFacing(facing);
                assertNull(nameNow.invoke(null, model.getAutoLayout(), gone), "one of two copies it may be was taken for it");
            }
            finally
            {
                gone.setSquare(square);
                gone.setCopyFacing(facing);
            }
        }
        finally
        {
            nameTunnel(tunnel, "OB-668 between");
            nameTunnel(rampDown, "RampDown");
            nameTunnel(tunnel, "Tunnel");
        }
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

            for (org.traincontrol.automation.Edge rail : new java.util.ArrayList<>(model.getAutoLayout().getIncomingEdges(at)))
            {
                model.getAutoLayout().deleteEdge(rail.getStart().getName(), rail.getEnd().getName());
            }
        });
    }

    private static void assertDroppedAfter(String what, InTheWait change) throws Exception
    {
        whileItWaits(false, (tunnel, train) ->
        {
            final LayoutLabel label = onTheMainWindow(tunnelPreSquare(ui.getAutonomySession()));
            final int from = logged().length();

            try
            {
                rename(tunnel, "Tunnel Two");

                change.run(tunnel, train);

                click(label, 1);

                final String said = org.traincontrol.util.I18n.f("autolayout.ui.logTailAnswerDropped", train.getName(), "");

                assertTrue(support.Components.waitFor(() ->
                {
                    synchronized (LOGGED)
                    {
                        return LOGGED.substring(from).contains(said.substring(0, 20)) && armed() == null;
                    }
                }, 5000), what + " did not say the answer was not recorded: " + logged().substring(from));

                assertNull(roadBehind(train), what + " recorded the answer");
                assertNull(ui.getAutonomySession().trains().getArrivedAlong(tunnel), what + " wrote the answer into the setup");
            }
            finally
            {
                cancelTheQuestion();

                nameTunnel(tunnel, "Tunnel");
            }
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
        whileItWaits(true, (tunnel, train) ->
        {
            final Layout railway = model.getAutoLayout();
            final int from = logged().length();

            List<org.traincontrol.automation.Edge> path = null;

            for (List<org.traincontrol.automation.Edge> each : railway.getPossiblePaths(train, false))
            {
                if (path == null || each.size() < path.size()) path = each;
            }

            assertNotNull(path, "precondition: the train at Tunnel has nowhere to go");

            final List<org.traincontrol.automation.Edge> go = path;

            train.setPreferredSpeed(50);

            final boolean inTheTrip;

            try (support.FastSimulation fast = support.FastSimulation.unpace(railway))
            {
                Thread run = new Thread(() -> railway.executePath(go, train, 50, null));

                run.start();

                assertTrue(support.Components.waitFor(() -> armed() == null, 60000), "the question outlived the trip");

                inTheTrip = ui.isAutonomyBusy();

                run.join(90000);
            }

            assertTrue(inTheTrip, "precondition: the question ended after the trip, not in it");

            assertFalse(logged().substring(from).contains(org.traincontrol.util.I18n.t("autosetup.log.setupEditNotApplied")),
                "a trip that ended the tail question logged a setup edit nobody made");
            assertFalse(ui.autonomyLifecycle().run().setupEditDeclined(), "a trip that ended the tail question left a setup"
                + " edit marked as not applied");

            javax.swing.SwingUtilities.invokeAndWait(() -> ui.captureRunningLayout(true));

            final TileKey stands = ui.getAutonomySession().getStationIndex().squareOf(railway.getLocomotiveLocation(train));

            assertEquals(ui.getAutonomySession().trains().getLocomotiveNameAt(stands), train.getName(), "the setup does not"
                + " have the train where the trip left it");

            // Off the railway and the setup again, for the next claim
            removeFromTheDiagram(stands, train);
        });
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
            assertRecordedAfter("a route running", true, (tunnel, train) -> testNoSetupEditWhileARouteRuns.aRouteRuns(ui, true));
        }
        finally
        {
            testNoSetupEditWhileARouteRuns.aRouteRuns(ui, false);

            model.deleteRoute(testNoSetupEditWhileARouteRuns.PROBE);
        }
    }
}
