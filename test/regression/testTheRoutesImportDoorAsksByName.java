package regression;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.swing.JMenuItem;
import org.json.JSONObject;
import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertNotNull;
import static org.testng.Assert.assertTrue;
import org.testng.SkipException;
import org.testng.annotations.Test;
import org.traincontrol.base.Route;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;
import support.Answering;
import support.Components;
import support.Display;
import support.LayoutSandbox;
import support.MainWindow;
import support.Narrowed;
import support.PopupShape;
import support.Questions;
import support.SandboxedWindow;

/**
 * Routes > Import, driven as Adam drives it: the file chooser answered with an export of his routes, the question about
 * automatic firing answered No (MT-496) or Yes (MT-497), and what the door then says and leaves armed read.
 *
 * The file is `exportRoutes()`.
 * An import deletes every route in the data it runs on, so this runs only where the run has its own copy of the data
 * (one.sh, battery.sh), as `core.testAnImportSaysItsRoutesAreOff` does.
 *
 * @author Adam
 */
public class testTheRoutesImportDoorAsksByName
{
    /** Leaves every route there is for the import to replace. */
    private static final int EVERY_ROUTE = -1;

    /** What the file chooser is answered with. */
    private enum Picked
    {
        THE_FILE, NOTHING, A_MISSING_FILE, A_FILE_THAT_DOES_NOT_PARSE
    }

    /**
     * Answered No: the question named the routes saved with automatic firing on and started on No, the message says
     * every route came in with it off, and none has it on (MT-496).
     *
     * MUTATION: leave the names out of the question's Details list, start it on Yes, or arm on No, and this fails.
     */
    @Test
    public void testAnsweredNoEveryRouteArrivesOff() throws Exception
    {
        Imported run = importHisRoutes(false, null);

        assertEquals(run.initial, Questions.NO, "the question does not start on No (MT-496)");

        // THE COUNT IN THE SENTENCE, THE NAMES IN THE DETAILS LIST UNDER IT
        assertEquals(run.questionShape.sentence, I18n.f("route.ui.confirmRearmImported", run.savedArmed.size()),
            "the question does not count the routes saved with automatic firing on: " + run.questionShape);

        assertEquals(run.questionShape.details, run.savedArmed, "the question does not name the routes saved with"
            + " automatic firing on (MT-496): " + run.questionShape);

        for (String name : run.armedBefore)
        {
            assertTrue(run.savedArmed.contains(name), "precondition: " + name + ", armed before the export, is not saved"
                + " armed in the file: " + run.savedArmed);
        }

        assertEquals(run.said, Collections.singletonList(I18n.f(MarklinControlStation.IMPORTED_ROUTES_NOTICE,
            run.routesBefore.size(), I18n.t("ui.main.bulkEnable"), I18n.t("route.ui.menuEnableAutoExecution"))),
            "answered No, the door does not say the routes came in with automatic firing off (MT-496)");

        assertEquals(run.routesAfter, run.routesBefore, "the import did not bring back the routes it was given");

        assertEquals(run.armedAfter, Collections.emptySet(), "answered No, routes arrived with automatic firing on"
            + " (MT-496)");
    }

    /**
     * Answered Yes: the message says automatic firing is on again for the routes saved with it on, and exactly those
     * have it (MT-497).
     *
     * MUTATION: arm none, arm every route, or say another count, and this fails.
     */
    @Test
    public void testAnsweredYesTheSavedArmedRoutesAreArmedAgain() throws Exception
    {
        Imported run = importHisRoutes(true, null);

        assertEquals(run.said, Collections.singletonList(I18n.f(MarklinControlStation.IMPORTED_ROUTES_REARMED,
            run.routesBefore.size(), run.armedBefore.size())), "answered Yes, the door does not say automatic firing is"
            + " on again for the routes saved with it on (MT-497)");

        assertEquals(run.routesAfter, run.routesBefore, "the import did not bring back the routes it was given");

        assertEquals(run.armedAfter, run.armedBefore, "answered Yes, the routes with automatic firing on are not exactly the"
            + " ones armed before the export (MT-497)");
    }

    /**
     * A route saved armed that has no sensor to watch is not armed by Yes (the model arms only a route with one), and
     * the door neither counts it as armed again nor names it in the question: it counted N from the file while the
     * model counted the routes it armed.
     *
     * MUTATION: count from the file again, or name every route saved armed, and this fails.
     */
    @Test
    public void testASavedArmedRouteWithNoSensorIsNotCountedAsArmed() throws Exception
    {
        final String[] noSensor = new String[1];

        Imported run = importHisRoutes(true, file ->
        {
            JSONObject route = firstRoute(file, each -> !each.has("s88") && !each.optBoolean("auto", false),
                "every route in this data has a sensor, so none can be saved armed without one");

            route.put("auto", true);

            noSensor[0] = route.getString("name");
        });

        assertNotNull(noSensor[0], "precondition: no route with no sensor was saved armed in the file");

        // THE QUESTION ON SCREEN, not the model's list: the names in its Details list.
        List<String> listed = run.questionShape.details;

        assertFalse(listed.contains(noSensor[0]), "the question names " + noSensor[0]
            + ", saved armed with no sensor, among the routes Yes turns automatic firing on for - and Yes does not"
            + " (RLU-C2): " + run.question);

        assertEquals(listed, run.savedArmed, "the question does not name exactly the"
            + " routes the import arms: " + run.question);

        assertEquals(run.armedAfter, run.armedBefore, "answered Yes, a route saved armed with no sensor was armed, or a"
            + " route with one was not");

        assertEquals(run.said, Collections.singletonList(I18n.f(MarklinControlStation.IMPORTED_ROUTES_REARMED,
            run.routesBefore.size(), run.armedBefore.size())), "the door counts a route it could not arm as armed again");
    }

    /**
     * A route whose name has a letter outside ASCII comes back by the name it was exported with: Export writes UTF-8
     * and the door read it in the machine's character set (a code page on Java 8 under Windows), so a non-ASCII
     * locomotive command was skipped when the route fired.  On a UTF-8 JVM the two agree and this is skipped rather
     * than passed.
     *
     * MUTATION: read the file without a character set, and this fails.
     */
    @Test
    public void testARouteNamedOutsideAsciiComesBackByItsName() throws Exception
    {
        if (StandardCharsets.UTF_8.equals(Charset.defaultCharset()))
        {
            throw new SkipException("this JVM reads UTF-8 by default, so a file read without a character set comes back"
                + " right and this cannot tell the two apart");
        }

        final String[] renamed = new String[2];

        Imported run = importHisRoutes(true, file ->
        {
            JSONObject route = firstRoute(file, each -> each.optBoolean("auto", false),
                "precondition: no route is saved armed in the file");

            // A letter a code page reads as two
            renamed[0] = route.getString("name");
            renamed[1] = renamed[0] + " S\u00fcd";

            route.put("name", renamed[1]);
        });

        assertTrue(run.savedArmed.contains(renamed[1]), "precondition: the file does not hold the renamed route");

        Set<String> expected = new TreeSet<>(run.routesBefore);

        expected.remove(renamed[0]);
        expected.add(renamed[1]);

        assertEquals(run.routesAfter, expected, "Routes > Import did not bring the route back as \"" + renamed[1] + "\":"
            + " the file is UTF-8, and a letter outside ASCII read in another character set comes back as other letters"
            + " (RLU-A1)");
    }

    /**
     * The notice naming the routes an import split fits the screen too: short paragraphs over the names in a Details
     * list, in a popup no wider than about 640 px.  The file carries one route that mixes an emergency stop with other
     * commands, which the import splits.
     *
     * MUTATION: put the split routes back into the notice's text, and this fails.
     */
    @Test
    public void testTheLineNamingTheRoutesItSplitFitsTheScreen() throws Exception
    {
        Imported run = importHisRoutes(false, file ->
        {
            // One route with commands, copied with an emergency stop among them
            JSONObject mixed = new JSONObject(firstRoute(file, each -> each.optJSONArray("commands") != null
                && each.optJSONArray("commands").length() > 0, "precondition: no route in the file has a command")
                .toString());

            mixed.put("name", "RL5 a route that mixes a stop with its other commands");
            mixed.put("id", 99977);
            mixed.put("auto", false);
            mixed.getJSONArray("commands").put(new JSONObject().put("type", "TYPE_STOP").put("state", new JSONObject()));

            file.getJSONArray("routes").put(mixed);
        });

        String opening = words(I18n.t("route.ui.infoImportSplitStopRoutes"));

        PopupShape told = null;

        for (PopupShape shown : run.saidShapes)
        {
            if (words(shown.sentence).contains(opening)) told = shown;
        }

        assertNotNull(told, "the import did not say it split a route, in one sentence over a list: " + run.said);

        // THE NAMES IN THE DETAILS LIST, and each paragraph above it one short sentence
        assertTrue(told.details.contains("RL5 a route that mixes a stop with its other commands"), "the route the import"
            + " split is not in the Details list under the notice: " + told);

        for (String paragraph : told.sentence.split("\n\n"))
        {
            assertTrue(PopupShape.words(paragraph) <= 30, "a paragraph above the list is "
                + PopupShape.words(paragraph) + " words long: " + told);
        }

        assertTrue(told.width <= PopupShape.MAX_WIDTH, "the notice naming the routes the import split is "
            + told.width + " px wide, so the dialog is as wide as that list (RLU5-C4): " + told);
    }

    /**
     * The question fits the screen however many routes it names: one short sentence with their count, the names in a
     * scrolling Details list under it, in a popup no wider than about 640 px.  Here every route with a sensor is saved
     * armed, which made a question of over 200 words.
     *
     * MUTATION: put the names back into the question's text, and this fails.
     */
    @Test
    public void testAQuestionNamingManyRoutesFitsTheScreen() throws Exception
    {
        Imported run = importHisRoutes(false, file ->
        {
            for (Object route : file.getJSONArray("routes"))
            {
                if (((JSONObject) route).has("s88")) ((JSONObject) route).put("auto", true);
            }
        });

        assertTrue(String.join(", ", run.savedArmed).length() > 200, "precondition: the routes saved armed make a list of"
            + " only " + String.join(", ", run.savedArmed).length() + " characters, which fits on one line anyway");

        // ONE SHORT SENTENCE, THE NAMES UNDER IT IN A DETAILS LIST, AND A DIALOG THAT FITS
        assertEquals(run.questionShape.sentence, I18n.f("route.ui.confirmRearmImported", run.savedArmed.size()),
            "the question is not its sentence with the count: " + run.questionShape);

        assertEquals(run.questionShape.details, run.savedArmed, "the Details list does not name the routes saved armed: "
            + run.questionShape);

        assertTrue(run.questionShape.width <= PopupShape.MAX_WIDTH, "the question is " + run.questionShape.width
            + " px wide, as wide as its list of routes, and can run off the screen (RLU-C3): " + run.questionShape);
    }

    /**
     * Once the file is picked, Import asks "This replaces all N routes. Continue?" with the count of routes there are,
     * starting on No; No leaves every route as it was, armed or not, and asks and says nothing more.
     *
     * MUTATION: drop the question from `RouteListPanel.importRoutes`, start it on Yes, or go on after No, and this
     * fails.
     */
    @Test
    public void testNoToTheReplaceQuestionLeavesEveryRoute() throws Exception
    {
        Imported run = importHisRoutes(true, null, false, EVERY_ROUTE, Picked.THE_FILE);

        assertEquals(run.replaceAsked, Collections.singletonList(replacing(run.routesBefore.size())),
            "Import did not ask once whether to replace the routes, counting them (D51)");

        assertEquals(run.replaceStartsOn, Questions.NO, "the question about replacing every route does not start on No");

        assertEquals(run.routesAfter, run.routesBefore, "answered No, the routes changed");

        assertEquals(run.armedAfter, run.armedBefore, "answered No, which routes fire automatically changed");

        assertEquals(run.question, null, "answered No, Import went on to ask about automatic firing");

        assertEquals(run.said, Collections.emptyList(), "answered No, Import went on and said: " + run.said);
    }

    /**
     * Backing out of the file chooser starts nothing: no question, no message, every route as it was.
     *
     * MUTATION: take the return after the chooser out of `RouteListPanel.importRoutes`, and this fails.
     */
    @Test
    public void testBackingOutOfTheChooserChangesNothing() throws Exception
    {
        Imported run = importHisRoutes(true, null, true, EVERY_ROUTE, Picked.NOTHING);

        assertEquals(run.replaceAsked, Collections.emptyList(), "backed out of the chooser, Import asked about replacing");
        assertEquals(run.question, null, "backed out of the chooser, Import asked about automatic firing");
        assertEquals(run.said, Collections.emptyList(), "backed out of the chooser, Import said: " + run.said);
        assertEquals(run.routesAfter, run.routesBefore, "backed out of the chooser, the routes changed");
        assertTrue(run.menuItemEnabled, "backed out of the chooser, Routes > Import was left off");
    }

    /**
     * A file that cannot be read says so in one message and leaves the routes alone, with the menu item back on.
     *
     * MUTATION: drop the failure message from `RouteListPanel.importRoutes`, or leave the item off, and this fails.
     */
    @Test
    public void testAFileThatCannotBeReadSaysSoAndKeepsTheRoutes() throws Exception
    {
        Imported run = importHisRoutes(true, null, true, EVERY_ROUTE, Picked.A_MISSING_FILE);

        assertEquals(run.said, Collections.singletonList(I18n.t("route.ui.errorFailedToImportRoutesCheckLog")),
            "an unreadable file was not reported as one failed import");
        assertEquals(run.question, null, "an unreadable file went on to ask about automatic firing");
        assertEquals(run.routesAfter, run.routesBefore, "an unreadable file changed the routes");
        assertTrue(run.menuItemEnabled, "after a failed import Routes > Import was left off");
    }

    /**
     * A file that reads but is not a routes export fails inside the import: one failure message over the main window,
     * every route kept, the menu item back on.
     *
     * MUTATION: empty the catch around `importRoutes` in `RouteListPanel.importRoutes`, and this fails.
     */
    @Test
    public void testAFileTheImportCannotParseSaysSoAndKeepsTheRoutes() throws Exception
    {
        Imported run = importHisRoutes(true, null, true, EVERY_ROUTE,
            Picked.A_FILE_THAT_DOES_NOT_PARSE);

        assertEquals(run.said, Collections.singletonList(I18n.t("route.ui.errorFailedToImportRoutesCheckLog")),
            "a file the import cannot parse was not reported as one failed import");
        assertEquals(run.routesAfter, run.routesBefore, "a file the import cannot parse changed the routes");
        assertTrue(run.menuItemEnabled, "after a failed import Routes > Import was left off");
        assertEquals(run.saidOver, "TrainControlUI", "the failure message was not asked over the main window");
    }

    /**
     * A successful import remembers the folder of its file for the next chooser.
     *
     * MUTATION: drop the `LAST_USED_FOLDER` put from `RouteListPanel.importRoutes`, and this fails.
     */
    @Test
    public void testAnImportRemembersTheFolderOfItsFile() throws Exception
    {
        Imported run = importHisRoutes(false, null);

        assertEquals(run.lastFolder, run.fileFolder,
            "an import did not remember the folder of the file it read");
    }

    /**
     * With no routes there is nothing to replace, so Import does not ask, and the file's routes arrive.
     *
     * MUTATION: ask whatever the count, and this fails.
     */
    @Test
    public void testWithNoRoutesTheReplaceQuestionIsNotAsked() throws Exception
    {
        Imported run = importHisRoutes(true, null, true, 0, Picked.THE_FILE);

        assertEquals(run.replaceAsked, Collections.emptyList(), "with no routes, Import asked whether to replace them");

        assertEquals(run.routesAfter, run.routesBefore, "the import did not bring back the routes it was given");
    }

    /**
     * With one route the question says so in the singular, and with three it counts them, each in the language's own
     * grammar; titled with the menu item's words, Import Routes.  Answered Yes, the file's routes arrive.
     *
     * MUTATION: ask "This replaces all 1 routes", or title the question Confirm, and this fails.
     */
    @Test
    public void testTheReplaceQuestionCountsOneRouteAndThree() throws Exception
    {
        for (int keep : new int[] {1, 3})
        {
            Imported run = importHisRoutes(true, null, true, keep, Picked.THE_FILE);

            assertEquals(run.replaceAsked, Collections.singletonList(replacing(keep)), "with " + keep + " route(s),"
                + " Import's question does not read as it should");

            assertEquals(run.replaceTitle, I18n.t("route.ui.titleImportRoutes"), "the question is not titled Import"
                + " Routes");

            assertEquals(run.routesAfter, run.routesBefore, "answered Yes, the file's routes did not arrive");
        }

        assertEquals(replacing(1), I18n.t("route.ui.confirmReplaceTheOneRoute"), "precondition: one route is not the"
            + " singular sentence");
    }

    /** The question Import asks with this many routes, as the bundle says it. */
    private static String replacing(int routes)
    {
        return routes == 1 ? I18n.t("route.ui.confirmReplaceTheOneRoute")
            : I18n.f("route.ui.confirmReplaceAllRoutes", routes);
    }

    /** A popup's text: its sentence, then each line of its Details list. */
    private static String textOf(PopupShape shown)
    {
        return shown.details.isEmpty() ? shown.sentence : shown.sentence + "\n" + String.join("\n", shown.details);
    }

    /** A sentence as its words, whatever lines they are on. */
    private static String words(String text)
    {
        return text.replaceAll("\\s+", " ").trim();
    }

    // ---------------------------------------------------------------- the door

    /** What one import through the door did: the routes before and after, what it asked, and what it said. */
    private static final class Imported
    {
        Set<String> routesBefore, routesAfter;
        Set<String> armedBefore, armedAfter;

        /** The routes the file says automatic firing was on for, as the model reads it. */
        List<String> savedArmed;

        /** The question about replacing every route, each time it was asked. */
        final List<String> replaceAsked = new ArrayList<>();
        String replaceStartsOn;
        String replaceTitle;

        /** The question about automatic firing, or null while it was not asked. */
        String question;
        PopupShape questionShape;
        String initial;

        final List<String> said = new ArrayList<>();
        final List<PopupShape> saidShapes = new ArrayList<>();
        String saidOver;

        boolean menuItemEnabled;
        String lastFolder;
        String fileFolder;

        /** Files one popup under what it is. */
        void asked(Answering.Question asked, PopupShape shape, String replaceQuestion)
        {
            if (asked.message.equals(replaceQuestion))
            {
                this.replaceAsked.add(asked.message);
                this.replaceStartsOn = asked.startsOn;
                this.replaceTitle = asked.title;
            }
            else if (asksAboutFiring(asked))
            {
                this.question = textOf(shape);
                this.questionShape = shape;
                this.initial = asked.startsOn;
            }
            else
            {
                this.said.add(textOf(shape));
                this.saidShapes.add(shape);
                this.saidOver = asked.owner == null ? null : asked.owner.getClass().getSimpleName();
            }
        }
    }

    /** A change made to the exported file before it is imported, as a person editing it would make it. */
    private interface Edit
    {
        void to(JSONObject file) throws Exception;
    }

    /** The first route of the file that is `which`; fails with `none` when there is none. */
    private static JSONObject firstRoute(JSONObject file, Predicate<JSONObject> which, String none) throws Exception
    {
        for (Object route : file.getJSONArray("routes"))
        {
            if (which.test((JSONObject) route)) return (JSONObject) route;
        }

        throw new AssertionError(none);
    }

    /**
     * Arms a route with a sensor where none is armed (MT-496 and MT-497 step 1), exports, and imports the file through
     * Routes > Import over every route there is, answering the question about automatic firing with `yes`.
     */
    private static Imported importHisRoutes(boolean yes, Edit edit) throws Exception
    {
        Imported run = importHisRoutes(yes, edit, true, EVERY_ROUTE, Picked.THE_FILE);

        assertEquals(run.replaceAsked, Collections.singletonList(replacing(run.routesBefore.size())),
            "Import did not ask once whether to replace the routes, counting them (D51)");

        return run;
    }

    /**
     * The same, answering the question about replacing every route with `replace`, over the first `keep` routes alone
     * (or `EVERY_ROUTE`), the file chooser answered with `picked`.
     */
    private static Imported importHisRoutes(boolean yes, Edit edit, boolean replace, int keep, Picked picked)
        throws Exception
    {
        Display.needed("the window needs a display");

        if (System.getProperty(Util.DATA_DIR_PROPERTY) == null)
        {
            throw new SkipException("an import deletes every route in LocDB.data, so this runs only where the run has its"
                + " own copy of the data (one.sh, battery.sh)");
        }

        final SandboxedWindow sandboxed = new SandboxedWindow();

        final File file = File.createTempFile("tc-routes-export", ".json");

        try
        {
            sandboxed.hold(LayoutSandbox.open());

            final TrainControlUI ui = sandboxed.hold(SandboxedWindow.openSettled());

            final MarklinControlStation model = (MarklinControlStation) ui.getModel();

            assertFalse(model.getRouteList().isEmpty(), "precondition: this data has no routes to export");

            Imported run = new Imported();

            if (armed(model).isEmpty()) armOne(ui, model);

            run.routesBefore = new TreeSet<>(model.getRouteList());
            run.armedBefore = armed(model);

            assertFalse(run.armedBefore.isEmpty(), "precondition: no route has automatic firing on to export");

            JSONObject exported = new JSONObject(model.exportRoutes());

            if (edit != null) edit.to(exported);

            boolean parses = picked != Picked.A_FILE_THAT_DOES_NOT_PARSE;

            String json = parses ? exported.toString() : "{\"routes\": [{\"name\": ";

            Files.write(file.toPath(), json.getBytes(StandardCharsets.UTF_8));

            TrainControlUI.getPrefs().put(TrainControlUI.LAST_USED_FOLDER, System.getProperty("user.home"));

            run.savedArmed = parses ? model.routesSavedArmed(json) : Collections.<String>emptyList();

            if (keep != EVERY_ROUTE) deleteAllBut(model, keep);

            importThroughTheDoor(ui, run, yes, replace, picked, file);

            run.routesAfter = new TreeSet<>(model.getRouteList());
            run.armedAfter = armed(model);

            return run;
        }
        finally
        {
            sandboxed.close();

            if (!file.delete()) file.deleteOnExit();
        }
    }

    /** Presses Routes > Import, answers what it asks, and keeps in `run` what it asked and said. */
    private static void importThroughTheDoor(TrainControlUI ui, Imported run, boolean yes, boolean replace, Picked picked,
        File file) throws Exception
    {
        final String replaceQuestion = replacing(ui.getModel().getRouteList().size());
        final String armQuestion = I18n.f("route.ui.confirmRearmImported", run.savedArmed.size());

        final JMenuItem importRoutes = MainWindow.menuItem(ui, "ui.main.toolbar.routes",
            "ui.main.toolbar.tooltip.import");

        try (Answering answering = Answering.start(message ->
            message.equals(replaceQuestion) ? Answering.press(replace ? Questions.YES : Questions.NO)
                : message.startsWith(armQuestion) ? Answering.press(yes ? Questions.YES : Questions.NO) : null))
        {
            if (picked != Picked.NOTHING) answering.choosing(picked == Picked.A_MISSING_FILE
                ? new File(file.getPath() + ".gone") : file);

            Components.press(importRoutes);

            final BooleanSupplier said = () -> answering.questions().stream().anyMatch(asked ->
                !asked.message.equals(replaceQuestion) && !asksAboutFiring(asked));

            // DONE WHEN THE DOOR HAS SAID WHAT IT DID, or has been answered No, or nothing, to go on with
            Components.waitFor(() -> said.getAsBoolean() || !replace && !answering.asked().isEmpty()
                || picked == Picked.NOTHING && !answering.choosers().isEmpty(), 180000);

            // Answered No or backed out: give it the moment in which a door that went on anyway would have said so
            if (!replace || picked == Picked.NOTHING) Components.waitFor(said, 2000);

            Components.settle();

            assertTrue(!answering.choosers().isEmpty(), "precondition: Routes > Import never showed the file chooser");

            for (int i = 0; i < answering.questions().size(); i++)
            {
                run.asked(answering.questions().get(i), answering.shapes().get(i), replaceQuestion);
            }
        }

        run.menuItemEnabled = importRoutes.isEnabled();
        run.fileFolder = file.getParent();
        run.lastFolder = TrainControlUI.getPrefs().get(TrainControlUI.LAST_USED_FOLDER, null);

        if (replace && picked == Picked.THE_FILE)
        {
            assertNotNull(run.question, "Routes > Import never asked about automatic firing, over a file with"
                + " routes saved with it on");
        }
    }

    /** Whether this is Import's question about turning automatic firing back on. */
    private static boolean asksAboutFiring(Answering.Question asked)
    {
        return I18n.t("route.ui.confirmRearmImportedTitle").equals(asked.title);
    }

    /** Turns automatic firing on for one route with a sensor, as its right-click menu does, and waits until it is. */
    private static void armOne(TrainControlUI ui, MarklinControlStation model)
    {
        String withASensor = null;

        for (String name : model.getRouteList())
        {
            if (model.getRoute(name).hasS88()) withASensor = name;
        }

        assertNotNull(withASensor, "precondition: no route in this data has a sensor condition to arm");

        final String arming = withASensor;

        Components.run(() -> Narrowed.enableOrDisableRoute(ui.routeListPanel(), arming, true));

        Components.waitFor(() -> armed(model).contains(arming), 10000);
    }

    /** Deletes every route but the first `keep`. */
    private static void deleteAllBut(MarklinControlStation model, int keep)
    {
        List<String> names = new ArrayList<>(model.getRouteList());

        assertTrue(names.size() > keep, "precondition: this data has only " + names.size() + " routes");

        for (String name : names.subList(keep, names.size())) model.deleteRoute(name);

        Components.waitFor(() -> model.getRouteList().size() == keep, 30000);

        assertEquals(model.getRouteList().size(), keep, "precondition: the routes could not be deleted");
    }

    private static Set<String> armed(MarklinControlStation model)
    {
        Set<String> out = new TreeSet<>();

        for (String name : model.getRouteList())
        {
            Route route = model.getRoute(name);

            if (route != null && route.isEnabled()) out.add(name);
        }

        return out;
    }
}
