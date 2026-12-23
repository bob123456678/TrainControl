package ui;

import java.awt.Cursor;
import java.awt.event.MouseEvent;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTabbedPane;
import javax.swing.JTextPane;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.Point;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.util.HandPointer;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.Mouse;
import support.Narrowed;
import support.Reflect;
import support.Settle;

/**
 * The Auto tab's answer to "why is this train not moving": a card whose train has no available path says so, an (i)
 * mark and a hand cursor invite the user to ask, hovering the second line gives the reasons as a tooltip, and clicking
 * it opens the whole list in a window (FR-017).  Each claim stands trains on the single-switch railway in a sandbox,
 * refreshes the tab as the window does, and reads the card, its tooltip and the window the click opens.
 *
 * The answer is a table of stations, each saying whether the train can go there now, by hand only or not right now,
 * and why (FR-221), as the editor's Why Not Moving? says it.  Autonomy's own refusals to start it (paused,
 * switched-off start) reach a card only when it has not been redrawn since the run began.
 */
public class testTheAutoTabSaysWhyATrainWaits
{
    private static final String PAGE = "1 - Junction";

    /** A train that cannot reverse, stood on the main platform, and the one that stands in its way. */
    private static final String MOVER = "Mover Train";
    private static final String BLOCKER = "Blocker Train";

    private static final int PLATFORM_X = 7, PLATFORM_Y = 3, APPROACH_X = 3, APPROACH_Y = 3, BRANCH_X = 6, BRANCH_Y = 2;

    private static final long PATIENCE_MS = 30000;

    private static support.LayoutSandbox sandbox;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static int nextAddress;

    // ---------------------------------------------------------------- the claims

    /**
     * A non-reversible train on a platform whose only way out is blocked has no available path: the card says so with
     * the (i) mark and a hand cursor, and hovering the line gives the table of stations, each once, none it can go to
     * right now, with the reason a hand-driven send meets there (the occupant, the terminus it could not leave).
     *
     * MUTATION: in `destinationTable`, file each copy under its Point's own name (`point` for its `stationName`), and
     * the square's two copies are listed apart, as "Approach (eastbound)" and "Approach (westbound)".
     */
    @Test
    public void testHoveringTheLineListsEachStationsReason() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = aMoverBlockedAtTheApproach();

            JLabel line = secondLine(refreshedUntilNoPaths(mover));

            assertNotNull(line.getIcon(), "a train with nowhere to go has no (i) mark on its second line");

            Mouse.enter(line);

            assertTrue(HandPointer.isHand(line.getCursor()), "the pointer does not invite a click");

            String tip = tooltipAfterHover(line);

            assertTrue(tip != null && tip.startsWith("<html>") && tip.endsWith("</html>"), "the tooltip is not a table: "
                + tip);

            assertRows(tip, new String[][] {
                {"Approach", I18n.f("autolayout.why.occupied", BLOCKER)},
                {"BranchPlatform", I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc", MOVER)},
                {"WestEnd", I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc", MOVER)}});
        });
    }

    /**
     * A pointer that stops on the line before the reasons are worked out still gets them as a tooltip, without moving
     * again; a redraw of the card gives them back to it, but does not show the tooltip a second time (OB-620).  So does
     * a full redraw, which shrinks the line to a space while the card searches (OB-621).
     *
     * MUTATION: in `workOutWhy`, leave out `mouseMoved(resting)`, and no tooltip shows; in `updateState`, leave out
     * `pointerOnTheLine()`, and the redraw takes the reasons away; leave out `tipOwed = false`, and it shows twice; in
     * `updateState`, leave out `validate()`, and the full redraw takes the reasons away.
     */
    @Test
    public void testAPointerThatStopsOnTheLineGetsTheReasons() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            AutonomyLocomotiveStatus card = refreshedUntilNoPaths(aMoverBlockedAtTheApproach());

            final JLabel line = Components.onTheEventThread(() -> aLineThePointerRestsOn(card));

            // The look and feel shows tooltips only in the focused window, and a test's may not have the focus
            javax.swing.UIManager.put("ToolTipManager.enableToolTipMode", "allWindows");

            try
            {
                // In one event, so the answer comes after the last move
                SwingUtilities.invokeAndWait(() ->
                {
                    for (int id : new int[] {MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_MOVED})
                    {
                        line.dispatchEvent(new MouseEvent(line, id, System.currentTimeMillis(), 0, 3, 3, 0, false));
                    }
                });

                assertTrue(Components.waitFor(Mouse::aTooltipShows, PATIENCE_MS), "a pointer that stopped on the line"
                    + " before the reasons were there never gets them");

                // The tooltip goes, as when its time is up
                SwingUtilities.invokeAndWait(() -> javax.swing.ToolTipManager.sharedInstance().mousePressed(null));

                ui.repaintAutoLocListLite();
                Settle.theCards(ui);

                assertTrue(Components.waitFor(() -> line.getToolTipText() != null, PATIENCE_MS), "a redraw takes the"
                    + " reasons from a pointer resting on the line");

                ui.repaintAutoLocListFull();
                Settle.theCards(ui);

                assertSame(secondLine(card(card.getLocomotive())), line, "precondition: the full redraw made a new card");
                assertTrue(Components.waitFor(() -> line.getToolTipText() != null, PATIENCE_MS), "a full redraw takes the"
                    + " reasons from a pointer resting on the line");

                // The event that sets the text starts the wait, so it runs by now if it was started
                assertFalse(theTooltipWaits(), "a redraw shows the tooltip again to a pointer that has had it");
            }
            finally
            {
                javax.swing.UIManager.put("ToolTipManager.enableToolTipMode", null);
            }
        });
    }

    /**
     * A click before the reasons are worked out opens their window, and the answer that then comes to the hover does not
     * lay the tooltip over it (OB-620).
     *
     * MUTATION: in `mouseClicked`, leave out `tipOwed = false`, and the tooltip's wait starts with the window open.
     */
    @Test
    public void testAClickBeforeTheReasonsBringsNoTooltipOverTheWindow() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            AutonomyLocomotiveStatus card = refreshedUntilNoPaths(aMoverBlockedAtTheApproach());

            final JLabel line = Components.onTheEventThread(() -> aLineThePointerRestsOn(card));
            final Boolean[] waiting = new Boolean[1];

            try (Answering answering = Answering.start(message ->
            {
                Components.waitFor(() -> line.getToolTipText() != null, PATIENCE_MS);

                if (line.getToolTipText() != null) waiting[0] = theTooltipWaits();

                return Answering.pressAt(0);
            }))
            {
                // Held as a train being sent holds it, so the window is up before either answer
                Components.withTheMonitorHeld(railway(), () ->
                {
                    SwingUtilities.invokeLater(() ->
                    {
                        for (int id : new int[] {MouseEvent.MOUSE_ENTERED, MouseEvent.MOUSE_CLICKED})
                        {
                            line.dispatchEvent(new MouseEvent(line, id, System.currentTimeMillis(), 0, 3, 3, 1, false));
                        }
                    });

                    return answering.awaitAsked(1, PATIENCE_MS);
                });

                assertTrue(Components.waitFor(() -> waiting[0] != null, PATIENCE_MS), "the hover's answer never came");
            }

            assertFalse(waiting[0], "the tooltip comes up over the window the click opened");
        });
    }

    /**
     * The click opens a window titled for the train, saying where it stands and then the table of every station, in
     * name order, none it can go to right now, each with its own reason: not accepting this train, occupied, switched
     * off.
     *
     * MUTATION: in `whyNotReport`, return before the table, and this fails.
     */
    @Test
    public void testClickingTheLineOpensTheWholeList() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = aMoverAndABlockerAtTheBranch();

            railway().getPoint("WestEnd").setActive(false);

            for (String copy : new String[] {"Approach (eastbound)", "Approach (westbound)"})
            {
                railway().getPoint(copy).setExcludedLocs(new HashSet<>(Arrays.asList(mover)));
            }

            AutonomyLocomotiveStatus card = refreshedUntilNoPaths(mover);

            String[] window = clickAndRead(secondLine(card));

            assertEquals(window[0], I18n.f("autolayout.ui.whyTitle", MOVER), "the window is not titled for the train");

            assertTrue(window[1].startsWith(I18n.f("autolayout.ui.whyStanding", MOVER, "MainPlatform")), "the window does"
                + " not first say where the train stands: " + window[1]);

            String[][] expected = {
                {"Approach", I18n.f("autolayout.why.excluded", MOVER)},
                {"BranchPlatform", I18n.f("autolayout.why.occupied", BLOCKER)},
                {"WestEnd", I18n.t("autolayout.why.inactive")}};

            for (String[] row : expected)
            {
                assertTrue(window[1].contains(row[0]) && window[1].contains(row[1]), "the window does not show " + row[0]
                    + " and its reason: " + window[1]);
            }

            assertRows((String) said(card, "whyNotReport"), expected);
        });
    }

    /**
     * A station the train can be sent to by one copy is shown as one it can go to, in the window and the tooltip,
     * though its other copy is refused.
     *
     * MUTATION: in `DestinationTable.file`, let the last copy filed stand whatever its answer, and Approach is shown
     * with its refused copy's.
     */
    @Test
    public void testAStationItCanBeSentToIsNotListed() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = aMoverAndABlockerAtTheBranch();

            // Westbound it can go; eastbound Approach is an intermediate terminus.
            java.util.Map<String, String> reasons = railway().explainDestinations(mover, true);

            assertTrue(reasons.containsKey("Approach (westbound)") && reasons.get("Approach (westbound)") == null
                && reasons.get("Approach (eastbound)") != null,
                "precondition: Approach is not reachable by one copy and refused by the other: " + reasons);

            // The card is built once its search lands; read before then, there is no card to ask
            AutonomyLocomotiveStatus card = refreshedUntil(mover, I18n.t("autolayout.ui.doubleClickExecute"));

            String window = (String) said(card, "whyNotReport");
            String tooltip = (String) said(card, "whyNotToolTip");

            assertTrue(window.contains("BranchPlatform"), "precondition: the window lists no refused station: " + window);

            for (String said : new String[] {window, tooltip})
            {
                java.util.List<String> refused = support.DestinationRows.answering(said, "autolayout.ui.whyNotRightNow");

                assertTrue(support.DestinationRows.of(said).stream().anyMatch(row -> row[0].equals("Approach")),
                    "Approach is not shown at all: " + said);

                assertFalse(refused.contains("Approach"), "Approach is shown as a station it cannot be sent to, and it"
                    + " can: " + said);
            }
        });
    }

    /**
     * Paths found off the event thread for a train that has since left its square are not offered: the card lists no
     * path to double-click and says the train is not on the graph.
     *
     * MUTATION: in `updateState`, keep a late answer (`this.paths = answer == null ? ... : answer`), and its paths are
     * listed under a train that stands nowhere.
     */
    @Test
    public void testPathsForATrainThatHasLeftAreNotOffered() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            final Locomotive mover = train(MOVER, true);

            stand(MOVER, PLATFORM_X, PLATFORM_Y);

            final List<List<org.traincontrol.automation.Edge>> late = railway().getPossiblePaths(mover, true);

            assertFalse(late.isEmpty(), "precondition: the train has no path to be late with");

            // The card the answer was asked for, before the train leaves.
            final AutonomyLocomotiveStatus card = refreshedUntil(mover, I18n.t("autolayout.ui.doubleClickExecute"));

            SwingUtilities.invokeAndWait(() -> railway().moveLocomotive(null,
                railway().getLocomotiveLocation(mover).getName(), true));

            SwingUtilities.invokeAndWait(() -> Narrowed.updateState(card, mover, late));

            Field list = Reflect.field(AutonomyLocomotiveStatus.class, "locAvailPaths");

            assertEquals(((javax.swing.JList<?>) list.get(card)).getModel().getSize(), 0,
                "paths that arrived after the train left its square are offered to double-click");

            assertEquals(secondLine(card).getText(), I18n.t("autolayout.ui.locNotOnGraph"),
                "the card does not say the train is off the graph");
        });
    }

    /**
     * A card built before its search lands does not say its train has nowhere to go: no "No available paths" and no
     * (i) for a train that has paths, until the answer says so.  Its second line keeps its height meanwhile, so the tab
     * does not jump when the answer lands.
     *
     * MUTATION: in `updateState`, take the deferred build's "no answer yet" for "no paths" (`noPathsNow = true` and
     * the "No available paths" text), and the new card says it with the (i); leave the line empty while it waits, and
     * the heights differ.
     */
    @Test
    public void testACardWaitingForItsSearchDoesNotSayItHasNoPaths() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            final Locomotive mover = train(MOVER, true);

            stand(MOVER, PLATFORM_X, PLATFORM_Y);

            assertFalse(railway().getPossiblePaths(mover, true).isEmpty(), "precondition: the train has nowhere to go");

            final AutonomyLocomotiveStatus[] card = new AutonomyLocomotiveStatus[1];
            final javax.swing.JScrollPane scroll = (javax.swing.JScrollPane) Reflect.get(TrainControlUI.class, ui, "autoLocScroll");

            SwingUtilities.invokeAndWait(() -> card[0] = new AutonomyLocomotiveStatus(mover, ui, scroll));

            assertNotEquals(secondLine(card[0]).getText(), I18n.t("autolayout.ui.noAvailPaths"),
                "a card waiting for its search says the train has no available paths, and it has some");

            assertNull(secondLine(card[0]).getIcon(), "a card waiting for its search offers a reason to hover for");

            final List<List<org.traincontrol.automation.Edge>> paths = railway().getPossiblePaths(mover, true);

            final int[] height = new int[2];

            SwingUtilities.invokeAndWait(() ->
            {
                try
                {
                    height[0] = secondLine(card[0]).getPreferredSize().height;

                    Narrowed.updateState(card[0], mover, paths);

                    height[1] = secondLine(card[0]).getPreferredSize().height;
                }
                catch (Exception failed)
                {
                    throw new RuntimeException(failed);
                }
            });

            assertEquals(height[0], height[1], "a card waiting for its search is a line shorter than once it lands, so"
                + " the tab jumps");
        });
    }

    /** What a card's private answer method says, asked on the event thread as the card asks it. */
    private static Object said(final AutonomyLocomotiveStatus card, String method) throws Exception
    {
        final java.lang.reflect.Method asked = Reflect.method(AutonomyLocomotiveStatus.class, method);

        final Object[] out = new Object[1];

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            try
            {
                out[0] = asked.invoke(card);
            }
            catch (ReflectiveOperationException failed)
            {
                throw new RuntimeException(failed);
            }
        });

        return out[0];
    }

    /**
     * The window shows the answer as a table (FR-221): its column headings, and each station's answer and reason on the
     * station's own line, to its right, with none of the table's mark-up showing.
     *
     * MUTATION: in `showWhyNot`, drop `area.setContentType("text/html")`, and the mark-up shows as text.
     */
    @Test
    public void testTheWindowShowsATableOfStations() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = aMoverBlockedAtTheApproach();

            AutonomyLocomotiveStatus card = refreshedUntilNoPaths(mover);

            final java.awt.Rectangle[] at = new java.awt.Rectangle[3];

            String[] window = clickAndRead(secondLine(card), pane ->
            {
                String text = pane.getDocument().getText(0, pane.getDocument().getLength());
                int station = text.indexOf("BranchPlatform");

                at[0] = pane.modelToView(station);
                at[1] = pane.modelToView(text.indexOf(I18n.t("autolayout.ui.whyNotRightNow"), station));
                at[2] = pane.modelToView(text.indexOf(I18n.f("autolayout.errorTerminusNotAllowedForNonReversibleLoc",
                    MOVER), station));
            });

            assertFalse(window[1].contains("<t"), "the window shows the table's mark-up: " + window[1]);

            for (String heading : new String[] {"autolayout.ui.whyColumnStation", "autolayout.ui.whyColumnStatus",
                "autolayout.ui.whyColumnReason"})
            {
                assertTrue(window[1].contains(I18n.t(heading)), "the window's table has no " + heading + " column: "
                    + window[1]);
            }

            assertTrue(Math.abs(at[1].y - at[0].y) <= 3 && Math.abs(at[2].y - at[0].y) <= 3, "BranchPlatform's answer"
                + " and reason are not on its line: " + Arrays.toString(at));

            assertTrue(at[0].x < at[1].x && at[1].x < at[2].x, "BranchPlatform, its answer and its reason are not in"
                + " columns: " + Arrays.toString(at));
        });
    }

    /**
     * A train with a way to go has nothing to explain: its line asks to double-click a path, carries no mark and the
     * ordinary pointer, hovering it gives no tooltip, and clicking it opens no window.
     *
     * MUTATION: in the label's `mouseClicked`, open the window whatever `noPathsNow` says, and the click opens one.
     */
    @Test
    public void testATrainWithAWayToGoHasNothingToExplain() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = train(MOVER, false);

            stand(MOVER, PLATFORM_X, PLATFORM_Y);

            AutonomyLocomotiveStatus card = refreshedUntil(mover, I18n.t("autolayout.ui.doubleClickExecute"));

            assertSaysNothing(secondLine(card));
        });
    }

    /**
     * A train that is on the list but not on the track diagram is told apart from one with nowhere to go: its card says it
     * is not placed, and there is nothing to explain.
     *
     * MUTATION: set `noPathsNow` in the not-on-the-graph branch too, and the card gets a mark and a tooltip.
     */
    @Test
    public void testATrainNotOnTheDiagramHasNothingToExplain() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive nowhere = train(MOVER, false);

            SwingUtilities.invokeAndWait(() -> railway().getLocomotivesToRun().add(nowhere));

            AutonomyLocomotiveStatus card = refreshedUntil(nowhere, I18n.t("autolayout.ui.locNotOnGraph"));

            assertSaysNothing(secondLine(card));
        });
    }

    /**
     * When the way clears, the explanation goes with it: after the blocker leaves and the tab is redrawn, the line asks for
     * a double-click again, the mark is gone, the tooltip the hover had given is gone, and a click opens nothing.
     *
     * MUTATION: drop `this.locDest.setToolTipText(null)` from `updateState`, and the old reasons stay on the line.
     */
    @Test
    public void testTheExplanationGoesWhenTheWayClears() throws Exception
    {
        onTheRailway("single-switch", () ->
        {
            Locomotive mover = aMoverBlockedAtTheApproach();

            JLabel line = secondLine(refreshedUntilNoPaths(mover));

            assertNotNull(tooltipAfterHover(line), "precondition: hovering a stuck train gives no reasons");

            SwingUtilities.invokeAndWait(() -> railway().moveLocomotive(null,
                railway().getLocomotiveLocation(model.getLocByName(BLOCKER)).getName(), true));

            AutonomyLocomotiveStatus card = redrawnUntil(mover, I18n.t("autolayout.ui.doubleClickExecute"), true);

            assertSame(secondLine(card), line, "precondition: the redraw built the card again, so the old line is gone");

            assertNull(line.getToolTipText(), "the old reasons are still on the line, before the pointer moves");

            assertSaysNothing(line);
        });
    }

    /**
     * Starting autonomy turns the card to "No active path." and takes the explanation away: the mark, the tooltip and
     * the window are for a train standing by, not for one the run is handling.
     *
     * MUTATION: drop `this.noPathsNow = false` from `updateState`, and the started run's card still explains.
     */
    @Test
    public void testWhileAutonomyRunsTheCardOffersNoExplanation() throws Exception
    {
        needsADisplay();

        Layout layout = null;

        try
        {
            // The frozen railway: the small one's setup has errors, which Start refuses
            open("live-snapshot");

            Locomotive mover = aTrainWithNowhereToGo();

            layout = railway();

            JLabel line = secondLine(refreshedUntilNoPaths(mover));

            assertNotNull(tooltipAfterHover(line), "precondition: hovering a stuck train gives no reasons");

            Settle.simulate(layout);

            // The window enables Start once the setup is loaded, which can follow the railway; `doClick` on a grayed button
            // does nothing (OB-388).
            final JButton start = startButton();

            assertTrue(Settle.until(start::isEnabled, PATIENCE_MS),
                "Start never became enabled, so there was nothing to press");

            Components.press(start);

            final Layout started = layout;

            assertTrue(Settle.until(started::isAutoRunning, PATIENCE_MS), "autonomy did not start");

            AutonomyLocomotiveStatus card = redrawnUntil(mover, I18n.t("autolayout.ui.noActivePath"), true);

            assertSame(secondLine(card), line, "precondition: the redraw built the card again, so the old line is gone");

            assertNull(line.getToolTipText(), "the reasons are still on the line, before the pointer moves");

            assertSaysNothing(line);
        }
        finally
        {
            if (layout != null && layout.isAutoRunning()) Settle.gracefully(layout, Settle.PATIENCE_MS);

            close();
        }
    }

    /**
     * A card that was not redrawn when autonomy started says autonomy's refusal over its table: a paused train is
     * "paused", and no station is one it can go to now.
     *
     * MUTATION: in `DestinationTable.html`, leave out autonomy's refusal to start, or return right after it with no
     * rows, and this fails.
     */
    @Test
    public void testACardNotRedrawnSinceStartSaysThePauseInTheTooltip() throws Exception
    {
        onAStuckCardThenAutonomyStarts((layout, mover, line) ->
        {
            startBehindTheCardsBack(layout, mover);

            String tip = tooltipAfterHover(line);

            assertNotNull(tip, "the card gave no reason while autonomy ran");

            assertTrue(tip.startsWith("<html"), "the reason is not wrapped as a tooltip: " + tip);

            assertTrue(tip.contains(I18n.f("autolayout.ui.whyAutonomyWillNotStart", I18n.t("autolayout.why.paused"))),
                "the tooltip does not say autonomy will not start the train, as it is paused: " + tip);

            // Rows first: with no table at all, "no station can go now" would hold for nothing.
            assertFalse(support.DestinationRows.of(tip).isEmpty(), "the tooltip has no destination rows: " + tip);

            assertTrue(support.DestinationRows.answering(tip, "autolayout.ui.whyCanGoNow").isEmpty(), "the tooltip"
                + " says a paused train can go somewhere now: " + tip);
        });
    }

    /**
     * The same card, clicked, opens a window that says where the train stands and then the one reason, with no list of
     * stations under it: a train that is switched off at its own station is told so.
     *
     * MUTATION: in `whyNotReport`, drop the `return` after the `explainCannotStart` answer, and the list follows it.
     */
    @Test
    public void testACardNotRedrawnSinceStartSaysTheSwitchedOffStationInTheWindow() throws Exception
    {
        onAStuckCardThenAutonomyStarts((layout, mover, line) ->
        {
            SwingUtilities.invokeAndWait(() -> railway().getLocomotiveLocation(mover).setActive(false));

            startBehindTheCardsBack(layout, null);

            String[] window = clickAndRead(line);

            assertTrue(window[1].startsWith(I18n.f("autolayout.ui.whyStanding", MOVER, "MainPlatform"))
                && window[1].endsWith(I18n.f("autolayout.why.startInactive", "MainPlatform")),
                "the window does not say why autonomy will not start the train: " + window[1]);

            assertFalse(window[1].contains(I18n.t("autolayout.ui.whyColumnStation")), "a table follows the reason the"
                + " train cannot start: " + window[1]);
        });
    }

    /**
     * On a big railway the tooltip stops at twelve stations and says there are more, while the window lists them all:
     * every station but the one the train stands on is switched off.
     *
     * MUTATION: let the tooltip show thirteen (`table.html(13)`), and it lists one more than the twelve.
     */
    @Test
    public void testATallListIsCutShortInTheTooltipAndWholeInTheWindow() throws Exception
    {
        onTheRailway("live-snapshot", () ->
        {
            Locomotive mover = aTrainWithNowhereToGo();

            JLabel line = secondLine(refreshedUntilNoPaths(mover));

            String tip = tooltipAfterHover(line);

            assertNotNull(tip, "hovering a train with no station to go to gave nothing");

            assertTrue(tip.endsWith("<tr><td colspan=3>...</td></tr></table></html>"), "the tooltip does not say there are"
                + " more stations: " + tip);

            assertEquals(support.DestinationRows.of(tip).size(), 12, "the tooltip does not stop at twelve stations: "
                + tip);

            AutonomyLocomotiveStatus card = refreshedUntilNoPaths(mover);

            java.util.List<String[]> all = support.DestinationRows.of((String) said(card, "whyNotReport"));

            assertTrue(all.size() > 12, "precondition: the frozen railway has no thirteenth station to cut: " + all.size());

            String shown = clickAndRead(line)[1];

            for (String[] row : all)
            {
                assertTrue(shown.contains(row[0].replace("&amp;", "&").replace("&lt;", "<")), "the window leaves out "
                    + row[0] + ": " + shown);
            }
        });
    }

    // ---------------------------------------------------------------- what the user sees

    /** The line carries no mark, the ordinary pointer, no tooltip however long the pointer stays, and opens nothing. */
    private static void assertSaysNothing(JLabel line) throws Exception
    {
        assertNull(line.getIcon(), "the line carries a mark although there is nothing to explain");

        Mouse.enter(line);

        assertEquals(line.getCursor().getType(), Cursor.DEFAULT_CURSOR, "the pointer invites a click that explains nothing");

        assertNull(tooltipAfterHover(line, 3000), "the line gives reasons although there is nothing to explain");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Mouse.click(line);

            assertFalse(answering.awaitAsked(1, 1500), "the click opened a window although there is nothing to explain: "
                + answering.asked());
        }
    }

    /**
     * What hovering the line gives, which arrives a moment after the pointer: worked out off the event thread under the
     * railway's monitor, which a big railway's searches hold for seconds.
     */
    private static String tooltipAfterHover(JLabel line) throws Exception
    {
        return tooltipAfterHover(line, PATIENCE_MS);
    }

    /** The same, giving up after `patience`: null when nothing comes by then. */
    private static String tooltipAfterHover(JLabel line, long patience) throws Exception
    {
        Mouse.exit(line);
        Mouse.enter(line);

        Components.waitFor(() -> line.getToolTipText() != null, patience);

        return line.getToolTipText();
    }

    /** The answer's table holds these stations, in this order, none it can go to now, each with its reason first. */
    private static void assertRows(String said, String[][] expected)
    {
        java.util.List<String[]> rows = support.DestinationRows.of(said);

        List<String> names = new ArrayList<>();

        for (String[] row : rows) names.add(row[0]);

        List<String> wanted = new ArrayList<>();

        for (String[] row : expected) wanted.add(row[0]);

        assertEquals(names, wanted, "the table does not give each station once, in name order: " + said);

        for (int i = 0; i < expected.length; i++)
        {
            assertEquals(rows.get(i)[1], I18n.t("autolayout.ui.whyNotRightNow"), expected[i][0] + " is not one it cannot"
                + " go to right now: " + said);

            assertTrue(rows.get(i)[2].startsWith(expected[i][1].replace("&", "&amp;").replace("<", "&lt;")), expected[i][0]
                + " does not give its reason, " + expected[i][1] + ": " + said);
        }
    }

    private interface Reading
    {
        void read(JTextPane pane) throws Exception;
    }

    /** Clicks the line and returns the window's title and its text once the answer has arrived. */
    private static String[] clickAndRead(JLabel line) throws Exception
    {
        return clickAndRead(line, pane -> { });
    }

    /**
     * Clicks the line, waits for the window to fill in (it opens saying nothing and fills when the answer arrives),
     * lets the reading look at it, and presses its OK.
     */
    private static String[] clickAndRead(JLabel line, final Reading reading) throws Exception
    {
        final String[] shown = new String[2];

        final Exception[] failed = new Exception[1];

        try (Answering answering = Answering.start(message ->
        {
            for (java.awt.Window window : java.awt.Window.getWindows())
            {
                if (!(window instanceof JDialog) || !window.isShowing()) continue;

                JTextPane pane = Components.find(window, JTextPane.class, null);

                if (pane == null) continue;

                // The document's text, not `getText`, which is the HTML round an empty body
                Components.waitFor(() -> Components.onTheEventThread(() -> !pane.getDocument()
                    .getText(0, pane.getDocument().getLength()).trim().isEmpty()), PATIENCE_MS);

                try
                {
                    shown[0] = ((JDialog) window).getTitle();
                    shown[1] = Components.onTheEventThread(() -> pane.getDocument().getText(0, pane.getDocument().getLength()))
                        .trim();

                    Components.onTheEventThread(() ->
                    {
                        reading.read(pane);

                        return null;
                    });
                }
                catch (Exception e)
                {
                    failed[0] = e;
                }
            }

            return Answering.pressAt(0);
        }))
        {
            Mouse.click(line);

            assertTrue(answering.awaitAsked(1, PATIENCE_MS), "the click opened no window");

            Components.waitFor(() -> shown[1] != null || failed[0] != null, PATIENCE_MS);
        }

        if (failed[0] != null) throw failed[0];

        assertNotNull(shown[1], "the window had no text pane");

        return shown;
    }

    // ---------------------------------------------------------------- the railway

    /**
     * A train that can reverse, on BottomMainB of the frozen railway, with every other station switched off, so its card
     * has nowhere to send it and a long list of reasons.
     */
    private static Locomotive aTrainWithNowhereToGo() throws Exception
    {
        final Locomotive mover = train(MOVER, true);

        TileKey square = null;

        for (TileKey key : session.getStore().getNamedTiles())
        {
            if ("BottomMainB".equals(session.getStore().getPointName(key))) square = key;
        }

        assertNotNull(square, "precondition: the frozen railway has no BottomMainB");

        stand(MOVER, square);

        SwingUtilities.invokeAndWait(() ->
        {
            Point at = railway().getLocomotiveLocation(mover);

            for (Point point : railway().getPoints())
            {
                if (point.isDestination() && !point.isSamePlaceAs(at)) point.setActive(false);
            }
        });

        return mover;
    }

    private static void needsADisplay()
    {
        if (java.awt.GraphicsEnvironment.isHeadless()) throw new SkipException("the Auto tab is a window");
    }

    /** What a claim does on the open railway. */
    private interface OnTheRailway
    {
        void run() throws Exception;
    }

    /** Skips without a display; otherwise opens the scenario's railway, runs the claim on it, and closes it. */
    private static void onTheRailway(String scenario, OnTheRailway claim) throws Exception
    {
        needsADisplay();

        try
        {
            open(scenario);

            claim.run();
        }
        finally
        {
            close();
        }
    }

    /** What a claim does with the railway, the train that cannot move and its card's second line. */
    private interface OnAStuckCard
    {
        void run(Layout layout, Locomotive mover, JLabel line) throws Exception;
    }

    /**
     * Opens the single-switch railway with the mover stuck behind the blocker, hands the claim the card's second line,
     * and stops any autonomy the claim started before closing.
     */
    private static void onAStuckCardThenAutonomyStarts(OnAStuckCard claim) throws Exception
    {
        needsADisplay();

        Layout layout = null;

        try
        {
            open("single-switch");

            Locomotive mover = aMoverBlockedAtTheApproach();

            layout = railway();

            JLabel line = secondLine(refreshedUntilNoPaths(mover));

            claim.run(layout, mover, line);
        }
        finally
        {
            if (layout != null) Settle.gracefully(layout, Settle.PATIENCE_MS);

            close();
        }
    }

    /** A train that cannot reverse on the main platform, and the blocker on the approach, which it cannot pass. */
    private static Locomotive aMoverBlockedAtTheApproach() throws Exception
    {
        Locomotive mover = train(MOVER, false);

        train(BLOCKER, false);

        stand(MOVER, PLATFORM_X, PLATFORM_Y);
        stand(BLOCKER, APPROACH_X, APPROACH_Y);

        return mover;
    }

    /** A train that can reverse on the main platform, and a blocker on the branch platform. */
    private static Locomotive aMoverAndABlockerAtTheBranch() throws Exception
    {
        Locomotive mover = train(MOVER, true);

        train(BLOCKER, true);

        stand(MOVER, PLATFORM_X, PLATFORM_Y);
        stand(BLOCKER, BRANCH_X, BRANCH_Y);

        return mover;
    }

    /** The sandboxed railway, with its own window, in simulation and with no Central Station. */
    private static void open(String scenario) throws Exception
    {
        // Inside a try, so a failure part way through puts the layout preference back (OB-111).
        try
        {
            sandbox = support.LayoutSandbox.open(support.Scenario.folderFor(scenario));

            if ("live-snapshot".equals(scenario)) sandbox.withNoTrains();

            model = support.TestStation.simulatedWithWindowInDebug();

            model.setNetworkCommState(false);

            ui = (TrainControlUI) model.getGUI();

            assertNotNull(ui, "there is no window");

            assertTrue(Components.waitFor(() -> ui.getAutonomySession() != null && model.getAutoLayoutIfLoaded() != null,
                PATIENCE_MS), "the window built no railway");

            session = ui.getAutonomySession();

            nextAddress = 3401;
        }
        catch (Throwable failed)
        {
            close();

            throw failed;
        }
    }

    private static void close() throws Exception
    {
        try
        {
            if (ui != null)
            {
                final TrainControlUI closing = ui;

                SwingUtilities.invokeAndWait(() -> closing.dispose());
            }

            if (model != null) model.stop();
        }
        finally
        {
            ui = null;
            model = null;
            session = null;

            if (sandbox != null) sandbox.close();

            sandbox = null;
        }
    }

    private static Layout railway()
    {
        return model.getAutoLayout();
    }

    /** A train made for the claim, in memory only; reversible where the claim wants termini to accept it. */
    private static Locomotive train(String name, boolean reversible)
    {
        Locomotive made = model.newMM2Locomotive(name, nextAddress++);

        made.setReversible(reversible);

        return made;
    }

    private static void stand(String name, int x, int y) throws Exception
    {
        stand(name, new TileKey(PAGE, x, y));
    }

    private static void stand(final String name, final TileKey tile) throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            for (String copy : session.stations().facingsFor(tile).keySet())
            {
                if (railway().getPoint(copy) != null && railway().getLocomotiveLocation(model.getLocByName(name)) == null)
                {
                    railway().moveLocomotive(name, copy, false);
                }
            }

            session.trains().placeLocomotive(tile, name);
        });

        assertNotNull(railway().getLocomotiveLocation(model.getLocByName(name)), "precondition: " + name + " could not be stood"
            + " on " + tile);
    }

    /**
     * Autonomy begun without the window being told, as a card sees it in the moment before its redraw: the run goes, the
     * card does not.  A paused train (when one is given) is the reason the run will not move it.
     */
    private static void startBehindTheCardsBack(Layout layout, Locomotive paused) throws Exception
    {
        if (paused != null) paused.setAutonomyPaused(true);

        layout.runLocomotives();

        assertTrue(layout.isAutoRunning(), "precondition: autonomy did not start");
    }

    private static JButton startButton() throws Exception
    {
        return (JButton) Reflect.get(TrainControlUI.class, ui, "startAutonomy");
    }

    // ---------------------------------------------------------------- the Auto tab

    /** Rebuilds the tab's cards, as a placement does, and waits until the train's new card says this. */
    private static AutonomyLocomotiveStatus refreshedUntil(Locomotive who, String second) throws Exception
    {
        return redrawnUntil(who, second, false);
    }

    /**
     * Redraws the tab and waits until the train's card says this.  A redraw "from outside" (a train arriving, a run
     * starting) updates the cards that are there, so the line the user is pointing at is the same label afterwards.
     */
    private static AutonomyLocomotiveStatus redrawnUntil(Locomotive who, String second, boolean external) throws Exception
    {
        SwingUtilities.invokeAndWait(() -> ui.repaintAutoLocList(external));

        assertTrue(Components.waitFor(() ->
        {
            AutonomyLocomotiveStatus card = card(who);

            try
            {
                return card != null && second.equals(secondLine(card).getText());
            }
            catch (Exception e)
            {
                throw new IllegalStateException(e);
            }
        }, PATIENCE_MS), "the card of " + who.getName() + " never said \"" + second + "\"; it says \"" + saying(who) + "\"");

        // The text can come from a redraw asked for earlier, with this one still to land (OB-620)
        Settle.theCards(ui);

        return card(who);
    }

    private static AutonomyLocomotiveStatus refreshedUntilNoPaths(Locomotive who) throws Exception
    {
        return refreshedUntil(who, I18n.t("autolayout.ui.noAvailPaths"));
    }

    private static String saying(Locomotive who)
    {
        try
        {
            AutonomyLocomotiveStatus card = card(who);

            return card == null ? "(no card)" : secondLine(card).getText();
        }
        catch (Exception e)
        {
            return e.toString();
        }
    }

    /** The train's card on the Auto tab as drawn now: the tab is rebuilt by a redraw, so it is looked for each time. */
    private static AutonomyLocomotiveStatus card(Locomotive who)
    {
        List<AutonomyLocomotiveStatus> all = Components.all(ui.getContentPane(), AutonomyLocomotiveStatus.class,
            c -> who.equals(c.getLocomotive()));

        return all.isEmpty() ? null : all.get(0);
    }

    /** Whether Swing is waiting to show a tooltip. */
    private static boolean theTooltipWaits()
    {
        return Components.onTheEventThread(() -> ((javax.swing.Timer) Reflect.get(javax.swing.ToolTipManager.class,
            javax.swing.ToolTipManager.sharedInstance(), "enterTimer")).isRunning());
    }

    /** The card's second line exchanged for one that says the pointer is on it, on the tab brought to the front. */
    private static JLabel aLineThePointerRestsOn(AutonomyLocomotiveStatus card) throws Exception
    {
        JLabel was = secondLine(card);
        JLabel line = new JLabel(was.getText(), was.getIcon(), JLabel.LEADING)
        {
            @Override
            public java.awt.Point getMousePosition()
            {
                // Resting along the line, so a line that shrinks leaves it, as AWT has it
                return contains(40, 3) ? new java.awt.Point(40, 3) : null;
            }
        };

        ((javax.swing.GroupLayout) card.getLayout()).replace(was, line);
        Reflect.set(AutonomyLocomotiveStatus.class, card, "locDest", line);
        Reflect.method(AutonomyLocomotiveStatus.class, "explainOnHover").invoke(card);

        for (java.awt.Component each = card; each.getParent() != null; each = each.getParent())
        {
            if (each.getParent() instanceof JTabbedPane) ((JTabbedPane) each.getParent()).setSelectedComponent(each);
        }

        card.validate();
        assertNotNull(line.getMousePosition(), "precondition: the line is too short for the pointer: " + line.getBounds());

        return line;
    }

    /** The card's second line, the one the user hovers and clicks. */
    private static JLabel secondLine(AutonomyLocomotiveStatus card) throws Exception
    {
        return (JLabel) Reflect.get(AutonomyLocomotiveStatus.class, card, "locDest");
    }
}
