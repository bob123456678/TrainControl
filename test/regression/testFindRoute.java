package regression;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.testng.Assert.*;
import org.testng.annotations.Test;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.route.RouteListPanel;
import support.SourceOf;

/**
 * Find Route lands on the route the user meant, or says it cannot (FR-044).  The jumping, scrolling and highlight are
 * for MT-218 (they need a window and an eye); what is here is the half that decides WHICH route, which has no
 * appearance at all.
 */
public class testFindRoute
{
    private static final List<String> ROUTES = Arrays.asList(
        "Yard", "Yard Bypass", "Main Line", "Depot Entry", "depot exit");

    /** A name typed in full finds that route, whatever the case. */
    @Test
    public void testAnExactNameIsFound()
    {
        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "Main Line"), Arrays.asList("Main Line"),
            "a route named exactly was not found");

        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "main line"), Arrays.asList("Main Line"),
            "matching is case sensitive, so a route has to be typed the way it was spelt - which is "
            + "not what somebody looking for it knows");

        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "DEPOT EXIT"), Arrays.asList("depot exit"),
            "the stored name's own case was not matched against");
    }

    /** A fragment that fits one route finds that route alone. */
    @Test
    public void testAFragmentFindsTheOneRouteItFits()
    {
        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "Bypass"), Arrays.asList("Yard Bypass"),
            "a fragment matching exactly one route did not find it");

        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "Main"), Arrays.asList("Main Line"),
            "a fragment matching exactly one route did not find it");
    }

    /** Nothing to match against answers no match rather than throwing. */
    @Test
    public void testNothingMatchingIsNotAnError()
    {
        assertTrue(RouteListPanel.routesMatchingIn(Collections.<String>emptyList(), "Yard").isEmpty(),
            "searching a layout with no routes threw or matched something");

        assertTrue(RouteListPanel.routesMatchingIn(null, "Yard").isEmpty(),
            "a null list should be no match rather than an exception - the route list is rebuilt "
            + "constantly and this is called from a menu");

        assertTrue(RouteListPanel.routesMatchingIn(ROUTES, null).isEmpty(),
            "a null search should be no match rather than an exception");
    }

    /**
     * Several candidates come back as several, so the user can be asked (MT-218). The alternatives to asking are
     * refusing and guessing.
     */
    @Test
    public void testEveryCandidateComesBackWhenThereIsMoreThanOne()
    {
        List<String> both = RouteListPanel.routesMatchingIn(ROUTES, "depot");

        assertEquals(both.size(), 2,
            "a fragment fitting two routes came back as " + both + " - Find Route cannot offer a "
            + "choice it has not been given");

        assertTrue(both.contains("Depot Entry") && both.contains("depot exit"),
            "the candidates are not the two routes the fragment fits: " + both);
    }

    /**
     * An exact name comes back ALONE, so nobody is asked to confirm what they typed in full: "Yard" fits "Yard" and
     * "Yard Bypass".
     *
     * MUTATION: drop the early return from the exact-match loop in routesMatchingIn and this fails.
     */
    @Test
    public void testAnExactNameComesBackAlone()
    {
        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "Yard"), Arrays.asList("Yard"),
            "typing a route's full name offered a choice, because that name is also part of another "
            + "route's name - so the most definite thing a user can do is answered with a question");

        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "sidings").size(), 0,
            "a name no route carries produced candidates");

        assertEquals(RouteListPanel.routesMatchingIn(ROUTES, "  ").size(), 0,
            "a blank search produced candidates - every route contains the empty string, so without "
            + "this the whole list would be offered to somebody who typed nothing");
    }

    /**
     * The menu item exists, is mounted by hand, and is not declared inside a generated block: a field declared inside a
     * GEN-BEGIN block is deleted the next time the designer regenerates from the form (as cropOverlay was), and the
     * whole feature would go with it unnoticed.
     */
    @Test
    public void testTheMenuItemIsMountedByHand() throws Exception
    {
        SourceOf.declaration("private void mountFindRoute()");

        assertTrue(SourceOf.allCode().contains("mountFindRoute();"),
            "mountFindRoute is never called, so the menu item is built and never mounted");

        // The file holding the field is the point: the question is where in it the field stands.
        String ui = SourceOf.fileDeclaring("    private JMenuItem findRouteMenuItem;");

        int declared = ui.indexOf("    private JMenuItem findRouteMenuItem;");

        assertTrue(declared > 0, "findRouteMenuItem is no longer declared where this test can see it");

        // AutonomyLifecycle holds it and has no form; a file with a generated variables block must declare it above
        int variables = ui.indexOf("// Variables declaration - do not modify");

        assertTrue(variables < 0 || declared < variables,
            "findRouteMenuItem is declared inside the generated variables block. The NetBeans designer "
            + "deletes anything there that is not one of its own components the next time the form is "
            + "regenerated - which is how cropOverlay disappeared twice - and Find Route would go with "
            + "it silently");
    }
}
