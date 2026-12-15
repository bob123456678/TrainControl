package core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automation.StandingRules;
import org.traincontrol.automation.StandingRules.Answer;
import org.traincontrol.automation.StandingRules.Cell;
import org.traincontrol.automation.StandingRules.Row;
import org.traincontrol.automationui.AutonomyBuilder;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.AutonomySession.WhichTrains;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.automationui.TilePorts.Side;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.I18n;
import static org.testng.Assert.*;

/**
 * What's allowed here for chosen locomotives (FR-325), on `single-switch`'s `Approach`: each Some trains is settled by
 * the trains' length, the train lists and reversing; Yes where every one may, No where none may, else Some trains naming
 * who may not.  The answers for any train are `testStandingRulesAnswerAsTheDoorsDo`'s.
 */
public class testStandingRulesForChosenTrains
{
    private static support.Scenario scenario;
    private static AutonomySession session;
    private static JSONObject pristine;
    private static TileKey approach;

    /** Short is 20 long, long 45, stuck 25 and cannot reverse: all three listed; stranger is on no list. */
    private static Locomotive shortOne, longOne, stuck, stranger;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        scenario = support.Scenario.openSimulated("single-switch");
        session = scenario.getSession();
        pristine = session.edits().snapshotSetup();
        approach = scenario.tile(3, 3);

        shortOne = scenario.newTrain("Chosen short", 3141);
        longOne = scenario.newTrain("Chosen long", 3142);
        stuck = scenario.newTrain("Chosen stuck", 3143);
        stranger = scenario.newTrain("Chosen stranger", 3144);

        shortOne.setTrainLength(20);
        longOne.setTrainLength(45);
        stuck.setTrainLength(25);
        stuck.setReversible(false);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass()
    {
        if (scenario != null) scenario.close();
    }

    /** Approach a station autonomy may end trips at, up to 30 long, with the three listed in this way. */
    private static Layout station(WhichTrains which, List<Locomotive> listed, boolean terminus) throws Exception
    {
        session.edits().restoreSetup(new JSONObject(pristine.toString()));

        session.stations().setStopsAndRunsThrough(approach, true, true);
        session.stations().setAutoDestination(approach, true);
        session.stations().setPointFlag(approach, AutonomyBuilder.MUST_REVERSE, terminus);
        session.stations().setPointProperty(approach, "maxTrainLength", 30);

        List<String> names = new ArrayList<>();

        for (Locomotive each : listed) names.add(each.getName());

        session.stations().setWhichTrains(approach, which, names);

        Layout railway = scenario.build();

        assertTrue(railway.isValid(), "the setup does not build: " + Layout.getLastError());

        return railway;
    }

    private static StandingRules rules(Layout railway, Locomotive... trains)
    {
        return railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach), Arrays.asList(trains));
    }

    /** The first side that Sent Here, Automatically, says Some trains on for any train. */
    private static String someSide(StandingRules general)
    {
        for (Map.Entry<String, Cell> each : general.cells(Row.SENT_HERE, false).entrySet())
        {
            if (each.getValue().getAnswer() == Answer.SOME) return each.getKey();
        }

        throw new AssertionError("no side of Approach says Some trains for a trip ending there");
    }

    private static Cell sentHere(StandingRules rules, String side)
    {
        return rules.cells(Row.SENT_HERE, false).get(side);
    }

    /**
     * Of two, one refused leaves one other that may, and the reason says so in the singular ("The other one may.").
     *
     * MUTATION: drop the `I18n.countForm` ending from `othersMay` in `LayoutStandingRules.settled`, and this fails.
     */
    @Test
    public void testOneOtherTrainIsWordedInTheSingular() throws Exception
    {
        Layout railway = station(WhichTrains.WHITELIST, Arrays.asList(shortOne, longOne), false);
        String side = someSide(railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach)));
        Cell mixed = sentHere(rules(railway, shortOne, longOne), side);

        assertEquals(mixed.getAnswer(), Answer.SOME, "one of two may stop: " + mixed.getWhy());
        assertEquals(mixed.getWhy(), I18n.f("autolayout.rules.trainTooLong", longOne.getName(), 45, 30) + "  "
            + I18n.t("autolayout.rules.othersMayOne"), "its reason");
    }

    /**
     * One train or several, at a station with a length limit and a whitelist: a short listed one may stop (Yes), a long
     * one or one off the list may not (No, saying why), and of several, one refused gives Some trains naming it and how
     * many may.  Cells that say Yes or No for any train say the same for these.
     *
     * MUTATION: drop the `settled` call from `LayoutStandingRules.limited`, and this fails.
     */
    @Test
    public void testSomeTrainsIsSettledForTheTrainsChosen() throws Exception
    {
        Layout railway = station(WhichTrains.WHITELIST, Arrays.asList(shortOne, longOne, stuck), false);

        StandingRules general = railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach));
        String side = someSide(general);

        Cell fits = sentHere(rules(railway, shortOne), side);

        assertEquals(fits.getAnswer(), Answer.YES, "the short listed train: " + fits.getWhy());
        assertEquals(fits.getWhy(), I18n.t("autolayout.rules.mayEndHere") + "  "
            + I18n.f("autolayout.rules.trainsMeetEveryLimit", shortOne.getName()), "its reason");

        Cell tooLong = sentHere(rules(railway, longOne), side);

        assertEquals(tooLong.getAnswer(), Answer.NO, "the long train: " + tooLong.getWhy());
        assertEquals(tooLong.getWhy(), I18n.f("autolayout.rules.trainTooLong", longOne.getName(), 45, 30), "its reason");

        Cell unlisted = sentHere(rules(railway, stranger), side);

        assertEquals(unlisted.getAnswer(), Answer.NO, "the train off the whitelist: " + unlisted.getWhy());
        assertEquals(unlisted.getWhy(), I18n.f("autolayout.rules.trainNotListed", stranger.getName()), "its reason");

        Cell mixed = sentHere(rules(railway, shortOne, longOne, stuck), side);

        assertEquals(mixed.getAnswer(), Answer.SOME, "two of three may stop: " + mixed.getWhy());
        assertEquals(mixed.getWhy(), I18n.f("autolayout.rules.trainTooLong", longOne.getName(), 45, 30) + "  "
            + I18n.f("autolayout.rules.othersMay", 2), "its reason");

        Cell none = sentHere(rules(railway, longOne, stranger), side);

        assertEquals(none.getAnswer(), Answer.NO, "neither may stop: " + none.getWhy());
        assertTrue(none.getWhy().contains(longOne.getName()) && none.getWhy().contains(stranger.getName()),
            "the reason names each: " + none.getWhy());

        StandingRules three = rules(railway, shortOne, longOne, stuck);

        for (Row row : Row.values())
        {
            for (boolean byHand : new boolean[] {false, true})
            {
                for (Map.Entry<String, Cell> each : general.cells(row, byHand).entrySet())
                {
                    if (each.getValue().getAnswer() == Answer.SOME) continue;

                    Cell chosen = three.cells(row, byHand).get(each.getKey());

                    assertEquals(chosen.getAnswer(), each.getValue().getAnswer(), row + " " + byHand + " " + each.getKey());
                    assertEquals(chosen.getWhy(), each.getValue().getWhy(), row + " " + byHand + " " + each.getKey());
                }
            }
        }
    }

    /**
     * A blacklist bars the trains it names, and a train both too long and listed hears both reasons.
     *
     * MUTATION: in `LayoutStandingRules.settled`, test the list with `rule.isOnly()` alone, and this fails.
     */
    @Test
    public void testABlacklistBarsTheTrainsItNames() throws Exception
    {
        Layout railway = station(WhichTrains.BLACKLIST, Collections.singletonList(longOne), false);

        String side = someSide(railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach)));

        Cell barred = sentHere(rules(railway, longOne), side);

        assertEquals(barred.getAnswer(), Answer.NO, "the blacklisted train: " + barred.getWhy());
        assertEquals(barred.getWhy(), I18n.f("autolayout.rules.trainTooLong", longOne.getName(), 45, 30) + "  "
            + I18n.f("autolayout.rules.trainListed", longOne.getName()), "its reasons");

        assertEquals(sentHere(rules(railway, stranger), side).getAnswer(), Answer.YES, "a train of no length, unlisted");
    }

    /**
     * At a terminus, where only a train that can reverse may turn, a train that cannot is told so and one that can may.
     *
     * MUTATION: in `LayoutStandingRules.settled`, skip the reversing test, and this fails.
     */
    @Test
    public void testOnlyATrainThatCanReverseTurnsAtATerminus() throws Exception
    {
        Layout railway = station(WhichTrains.WHITELIST, Arrays.asList(shortOne, longOne, stuck), true);

        StandingRules general = railway.explanations().standingRulesAt(session.getStationIndex().pointNamesAt(approach));
        StandingRules forStuck = rules(railway, stuck);
        StandingRules forShort = rules(railway, shortOne);

        int seen = 0;

        for (Row row : Row.values())
        {
            for (boolean byHand : new boolean[] {false, true})
            {
                for (Map.Entry<String, Cell> each : general.cells(row, byHand).entrySet())
                {
                    if (!each.getValue().getLimits().containsKey(StandingRules.Limit.REVERSING)) continue;

                    seen++;

                    String where = row + " " + byHand + " " + each.getKey();
                    Cell cannot = forStuck.cells(row, byHand).get(each.getKey());

                    assertEquals(cannot.getAnswer(), Answer.NO, where + ": " + cannot.getWhy());
                    assertTrue(cannot.getWhy().contains(I18n.f("autolayout.rules.trainCannotReverse", stuck.getName())),
                        where + ": " + cannot.getWhy());

                    assertEquals(forShort.cells(row, byHand).get(each.getKey()).getAnswer(), Answer.YES, where);
                }
            }
        }

        assertTrue(seen > 0, "no cell at the terminus is limited to a train that can reverse");
    }

    /**
     * On a station that differs by side, a train too long to stop is still answered Yes for Sent through here when its
     * through list allows it (the run checks only the list when running through), and No for Sent here for its length.
     *
     * MUTATION: drop the `some.getLimits().containsKey(Limit.LENGTH) &&` test in `LayoutStandingRules.settled`, and
     * this fails.
     */
    @Test
    public void testALongTrainRunsThroughAStationThatDiffersBySide() throws Exception
    {
        Layout railway = station(WhichTrains.ALL, Collections.<Locomotive>emptyList(), false);

        for (Side side : session.getStationIndex().arrivalSidesAt(approach))
        {
            session.stations().setWhichTrains(approach, side, false, WhichTrains.WHITELIST,
                Arrays.asList(shortOne.getName(), longOne.getName()));
            session.stations().setWhichTrains(approach, side, true, WhichTrains.WHITELIST, Collections.singletonList(longOne.getName()));
        }

        railway = scenario.build();

        assertTrue(railway.isValid(), "the setup does not build: " + Layout.getLastError());
        assertTrue(session.stations().hasTrainsBySide(approach), "precondition: the lists differ by side");

        StandingRules forLong = rules(railway, longOne);
        int seen = 0;

        for (Map.Entry<String, Cell> each : forLong.cells(Row.SENT_THROUGH, false).entrySet())
        {
            Cell through = each.getValue();
            Cell here = forLong.cells(Row.SENT_HERE, false).get(each.getKey());

            if (through.getAnswer() == Answer.NO && here.getAnswer() == Answer.NO) continue;

            seen++;

            assertEquals(through.getAnswer(), Answer.YES, each.getKey() + " through: " + through.getWhy());
            assertEquals(here.getAnswer(), Answer.NO, each.getKey() + " here: " + here.getWhy());
            assertTrue(here.getWhy().contains(I18n.f("autolayout.rules.trainTooLong", longOne.getName(), 45, 30)),
                each.getKey() + " here: " + here.getWhy());
        }

        assertTrue(seen > 0, "no side lets the long train through");
    }
}
