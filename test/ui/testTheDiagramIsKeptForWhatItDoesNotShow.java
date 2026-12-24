package ui;

import java.awt.AWTEvent;
import org.traincontrol.util.Preference;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ContainerAdapter;
import java.awt.event.ContainerEvent;
import java.awt.event.ContainerListener;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.prefs.Preferences;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.LayoutDiagram;
import org.traincontrol.base.LayoutDiagramComponent;
import org.traincontrol.base.Locomotive;
import org.traincontrol.base.RemoteDeviceCollection;
import org.traincontrol.base.Route;
import org.traincontrol.base.RouteCommand;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layout.AddressLabel;
import org.traincontrol.gui.layout.DiagramMonitorDriver;
import org.traincontrol.gui.layout.LayoutGrid;
import org.traincontrol.gui.layout.LayoutLabel;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.marklin.MarklinAccessory;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinFeedback;
import org.traincontrol.marklin.MarklinRoute;
import org.traincontrol.util.I18n;
import support.Answering;
import support.Components;
import support.FaultWatch;
import support.LogTap;
import support.MainWindow;
import support.Mouse;
import support.Narrowed;
import support.PageWindow;
import support.Pixels;
import support.Questions;
import support.Railway;
import support.Reflect;
import support.Rendered;
import support.SettingsWindow;
import support.Settle;
import support.StandInStation;
import support.TestStationAddress;
import support.WireRecorder;

/**
 * The doors that change what the track diagram does not draw keep the diagram and every cached page: following a link,
 * and a route renumbered, disarmed or deleted, while the route squares follow in place; a locomotive renamed is renamed
 * on every caption, a page window's too; and a sync that reads the pages again, as Sync of one locomotive does from a
 * local folder, still redraws an edit made elsewhere (the owner's rule: renames and remote diagram changes must still
 * update).  A page window closes once its page is gone, follows its page through a rename, and keeps its size through
 * a page edit, and is drawn again only when its page changed; Pop Up All does the windows' shared work once.  On a
 * copy of the frozen railway, syncing with a stand-in station.
 */
public class testTheDiagramIsKeptForWhatItDoesNotShow
{
    private static Railway railway;
    private static MarklinControlStation model;
    private static TrainControlUI ui;
    private static AutonomySession session;
    private static StandInStation station;
    private static String addressWas;

    private static final String PAGE = "1 - Main";

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = Railway.open("live-snapshot");
        model = railway.model;
        ui = railway.ui;

        // A Central Station 2 with no routes file: a sync reads the pages from the folder, then fails before the routes
        station = new StandInStation((path, n) -> "/config/geraet.vrs".equals(path)
            ? "[geraet]\ngeraet\n .produkt=Central Station 2\n".getBytes(StandardCharsets.UTF_8) : null);

        addressWas = TestStationAddress.get();

        TestStationAddress.set(station.address());

        Components.settle();

        session = railway.session();

        assertNotNull(session, "no autonomy setup on this railway");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        TestStationAddress.set(addressWas);

        try
        {
            if (railway != null) railway.close();
        }
        finally
        {
            if (station != null) station.close();
        }
    }

    @BeforeMethod
    public void showTheMainPage() throws Exception
    {
        MainWindow.showPage(ui, PAGE);
    }

    /** Whatever page windows a claim left open. */
    @AfterMethod(alwaysRun = true)
    public void closeThePageWindows()
    {
        for (LayoutPopupWindow window : openedSince(Collections.emptySet())) Components.run(window::dispose);
    }

    /**
     * A link square shows its page from the cache, as picking the page does, and the page it left stays cached (no
     * second, fresh drawing that empties the cache of every other page).
     *
     * MUTATION: put back `this.repaintLayout()` after the selection in `TrainControlUI.followLink`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testFollowingALinkShowsItsPageFromTheCache() throws Exception
    {
        final LayoutLabel leading = squareWhere(Rendered.shownPage(ui), c -> c.isLink() && c.getLinkPageName() != null
            && !PAGE.equals(c.getLinkPageName()));

        assertNotNull(leading, "precondition: " + PAGE + " has no link square to another page");

        final LayoutDiagramComponent link = leading.getComponent();

        final String target = link.getLinkPageName();

        // Both pages drawn once, so both are cached
        MainWindow.showPage(ui, target);
        MainWindow.showPage(ui, PAGE);

        final Component left = Rendered.shownPage(ui);
        final JPanel cachedTarget = cached(target);

        assertNotNull(cachedTarget, "precondition: " + target + " is not cached after being shown");

        Components.run(() -> ui.followLink(link));

        Settle.theDiagram(ui);

        assertEquals(String.valueOf(MainWindow.<JComboBox<?>>part(ui, "LayoutList").getSelectedItem()), target,
            "the link did not go to " + target);

        assertSame(Rendered.shownPage(ui), cachedTarget, "the link drew " + target + " afresh instead"
            + " of showing it from the cache");

        assertSame(cached(PAGE), left, "following the link threw away the cached " + PAGE);
    }

    /**
     * A route renumbered keeps its square in place: the square follows it to its new id and still names it (OB-577),
     * and the diagram and the cached pages stay; renumbered back with a sync that reads the pages again, the diagram is
     * drawn afresh and the square names and starts it.
     *
     * MUTATION: leave out `grid.rebindRouteSquares()` in `TrainControlUI.redrawRouteSquaresOrRebuild`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARenumberedRouteKeepsItsSquareWithoutARebuild() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final int id = route.getId();
        final boolean wasLocked = route.isLocked();

        // A route made here, so the station is not asked
        final int free = aFreeRouteId();

        route.setLocked(false);

        try
        {
            final Kept kept = keptNow();

            renumber(route.getName(), free);

            assertEquals(route.getId(), free, "precondition: the route was not renumbered");

            kept.assertKept("renumbering " + route.getName());

            assertSame(square.getRoute(), route,
                "precondition: the model did not keep the square on the renumbered route");

            assertTrue(String.valueOf(tipOf(square)).contains(route.getName()), "the square of route " + id
                + " says " + tipOf(square) + " after the route became " + free);

            // Back, which the station could have issued, so it syncs, reading the pages again
            renumber(route.getName(), id);

            assertEquals(route.getId(), id, "precondition: the route was not renumbered back");

            assertNotSame(Rendered.shownPage(ui), kept.shown, "a sync that read the pages again did"
                + " not draw the diagram afresh");

            LayoutLabel now = labelOf(squareNow(square));
            String says = Components.onTheEventThread(() -> now.getToolTipText());

            assertTrue(String.valueOf(says).contains(route.getName()), "renumbered back, the square says " + says);

            assertTrue(tilesOf(route).contains(now), "renumbered back, the square does not show the route running");
        }
        finally
        {
            route.setLocked(wasLocked);

            if (route.getId() != id) model.changeRouteId(route.getName(), id);
        }
    }

    /** An id past those of a station's own routes and of every route here. */
    private static int aFreeRouteId()
    {
        int highest = 999;

        for (String each : model.getRouteList()) highest = Math.max(highest, model.getRouteId(each));

        return highest + 1;
    }

    // The routes list's own doors, past their prompts, waited out with the diagram they draw

    private static void renumber(String route, int id) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.type(Integer.toString(id))))
        {
            Components.run(() -> Narrowed.changeRouteId(ui.routeListPanel(), route));
        }

        Settle.theDiagram(ui);
    }

    private static void delete(String route) throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.press(Questions.YES)))
        {
            Components.run(() -> Narrowed.deleteRoute(ui.routeListPanel(), route));
        }

        Settle.theDiagram(ui);
    }

    /** Writes a route anew with these commands, as the route editor's Save does; whether the model took it. */
    private static boolean edit(String route, List<RouteCommand> commands, boolean enabled)
    {
        final Route now = model.getRoute(route);

        return model.editRoute(route, route, commands, now.getS88(), now.getTriggerType(), enabled, now.getConditions());
    }

    /** The commands without the last: an edit that changes what the route sends. */
    private static List<RouteCommand> shortened(List<RouteCommand> commands)
    {
        return new ArrayList<>(commands.subList(0, commands.size() - 1));
    }

    /** Makes a deleted route again, as it was. */
    private static void makeAgain(MarklinRoute route, int id)
    {
        model.newRoute(route.getName(), id, route.getRoute(), route.getS88(), route.getTriggerType(), route.isEnabled(),
            route.getConditions());
    }

    /**
     * Disarming a route made here writes it anew, and its square starts the new one and shows it running, with the
     * diagram and the cached pages kept.
     *
     * MUTATION: leave out `grid.rebindRouteSquares()` in `TrainControlUI.redrawRouteSquaresOrRebuild`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testADisarmedRouteKeepsItsSquareWithoutARebuild() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final boolean wasLocked = route.isLocked();
        final boolean wasEnabled = route.isEnabled();

        route.setLocked(false);

        try
        {
            final Kept kept = keptNow();
            final LayoutLabel label = labelOf(square);

            disarm(route);

            kept.assertKept("disarming " + route.getName());

            Route written = model.getRoute(route.getName());

            assertSame(square.getRoute(), written, "precondition: the model left the square on the old route");

            assertTrue(tilesOf((MarklinRoute) written).contains(label), "the square of " + route.getName()
                + " does not show the route written anew running");
        }
        finally
        {
            putBack(route.getName(), wasLocked, wasEnabled);
        }
    }

    /**
     * A page window's route square follows a route written anew as the main window's does, the window kept through an
     * editor's Cancel (FR-216): disarming a route made here, the window's square shows the new route running, without a
     * redraw of the window.
     *
     * MUTATION: leave the page windows out of the grids `TrainControlUI.redrawRouteSquaresOrRebuild` binds again, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testAPageWindowsRouteSquareFollowsARouteWrittenAnew() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final boolean wasLocked = route.isLocked();
        final boolean wasEnabled = route.isEnabled();
        final LayoutPopupWindow window = aKeptWindow();

        route.setLocked(false);

        try
        {
            final LayoutLabel inWindow = squareIn(window, square);

            disarm(route);

            Route written = model.getRoute(route.getName());

            assertTrue(Components.onTheEventThread(() -> SwingUtilities.isDescendingFrom(inWindow, window)),
                "precondition: disarming " + route.getName() + " redrew the page window");

            assertTrue(tilesOf((MarklinRoute) written).contains(inWindow), "the page window's square of "
                + route.getName() + " does not show the route written anew running");
        }
        finally
        {
            putBack(route.getName(), wasLocked, wasEnabled);
        }
    }

    /**
     * A route square on a page kept in the cache stays its route's while another page is shown and the route runs, so
     * shown again from the cache it shows the route's state (OB-463).
     *
     * MUTATION: in `MarklinRoute.updateTiles`, also drop a label that is not displayable, as a cached page's are, and
     * this fails.
     */
    @Test(timeOut = 120000)
    public void testACachedPagesRouteSquareStaysItsRoutesThroughARun() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final LayoutLabel label = labelOf(square);

        MainWindow.showPage(ui, "2 - Bottom");

        assertFalse(Components.onTheEventThread(label::isDisplayable), "precondition: " + PAGE + " is still on screen");

        // What a run does as it starts and as it ends
        route.updateTiles();

        MainWindow.showPage(ui, PAGE);

        assertSame(labelOf(square), label, "precondition: " + PAGE + " was not shown from the cache");

        assertTrue(tilesOf(route).contains(label), "the route square of " + route.getName() + " on " + PAGE
            + ", kept in the cache while another page was shown, no longer shows the route running after it ran");
    }

    /**
     * Deleting a route made here takes it off its square, which no longer names it, with the diagram and the cached
     * pages kept.
     *
     * MUTATION: leave out `grid.rebindRouteSquares()` in `TrainControlUI.redrawRouteSquaresOrRebuild`, and this fails.
     */
    @Test(timeOut = 120000)
    public void testADeletedRouteLeavesItsSquareWithoutARebuild() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final String name = route.getName();
        final int id = route.getId();
        final boolean wasLocked = route.isLocked();

        route.setLocked(false);

        try
        {
            final Kept kept = keptNow();

            delete(name);

            assertNull(model.getRoute(name), "precondition: the route was not deleted");

            kept.assertKept("deleting " + name);

            assertFalse(String.valueOf(tipOf(square)).contains(name), "the square of the deleted route " + name
                + " still says " + tipOf(square));
        }
        finally
        {
            if (model.getRoute(name) == null) makeAgain(route, id);

            ((MarklinRoute) model.getRoute(name)).setLocked(wasLocked);

            rebuildThePage();
        }
    }

    /**
     * A locomotive renamed in its settings is renamed on its station's caption in the main window and in the page's
     * own window, and stays renamed through Sync of that locomotive, which reads the pages again.
     *
     * MUTATION: in `TrainControlUI.redrawRouteSquaresOrRebuild`, return at once instead of rebuilding where the pages
     * were read again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARenamedLocomotiveIsRenamedOnEveryCaptionThroughASync() throws Exception
    {
        final TileKey at = aTrainStandingAlone();
        final Locomotive train = ui.stationCaptions().getAutonomyOccupantsForTile(at).get(0).getCurrentLocomotive();
        final String name = train.getName();
        final String renamed = "Zq" + name.substring(2);

        final LayoutPopupWindow window = PageWindow.open(ui);

        try
        {
            assertTrue(captionIn(ui, at).contains(name.substring(0, 3)), "precondition: the caption at " + at
                + " says " + captionIn(ui, at));

            assertTrue(captionIn(window, at).contains(name.substring(0, 3)), "precondition: the page window's caption"
                + " at " + at + " says " + captionIn(window, at));

            SettingsWindow.renameInSettings(ui, train, renamed);

            assertTrue(captionIn(ui, at).contains("Zq"), "the caption at " + at + " says " + captionIn(ui, at)
                + " after " + name + " was renamed " + renamed);

            assertTrue(captionIn(window, at).contains("Zq"), "the page window's caption at " + at + " says "
                + captionIn(window, at) + " after " + name + " was renamed " + renamed);

            final Component before = Rendered.shownPage(ui);

            syncTheLocomotive(train);

            assertNotSame(Rendered.shownPage(ui), before, "Sync of " + renamed + " read the pages again"
                + " and did not draw the diagram afresh");

            assertTrue(captionIn(ui, at).contains("Zq"), "after Sync of " + renamed + " the caption at " + at
                + " says " + captionIn(ui, at));
        }
        finally
        {
            SettingsWindow.renameInSettings(ui, train, name);
        }
    }

    /**
     * A page edited elsewhere is drawn as edited after Sync of one locomotive, which reads the pages again from the
     * folder, and drawn as it was once the edit is undone and synced again.
     *
     * MUTATION: in `TrainControlUI.redrawRouteSquaresOrRebuild`, return at once instead of rebuilding where the pages
     * were read again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAPageEditedElsewhereIsRedrawnAfterASync() throws Exception
    {
        assertTrue(drawsTheSquare(4, 1), "precondition: the diagram does not draw the square at 4,1");

        outAndBackElsewhere(
            train -> assertFalse(drawsTheSquare(4, 1), "the square taken out of " + PAGE + " elsewhere is still drawn"
                + " after Sync of " + train.getName()),
            train -> assertTrue(drawsTheSquare(4, 1), "the square put back into " + PAGE + " is not drawn after"
                + " another Sync"));
    }

    /**
     * A page window is redrawn too when a sync reads the pages again (OB-462): the square taken out of its page
     * elsewhere is gone from the window after Sync of one locomotive, and back after the next.
     *
     * MUTATION: leave out `refreshPopupsWhosePagesWereReadAgain()` in `TrainControlUI.repaintLayout`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testAPageWindowIsRedrawnAfterASync() throws Exception
    {
        final LayoutPopupWindow window = PageWindow.open(ui);

        assertTrue(drawsTheSquare(window, 4, 1), "precondition: the page window does not draw the square at 4,1");

        // The window's redraw is posted after the main window's
        outAndBackElsewhere(
            train -> assertTrue(Components.waitFor(() -> !drawsTheSquare(window, 4, 1), 20000), "the square taken"
                + " out of " + PAGE + " elsewhere is still drawn in the page's window after Sync of "
                + train.getName()),
            train -> assertTrue(Components.waitFor(() -> drawsTheSquare(window, 4, 1), 20000), "the square put"
                + " back into " + PAGE + " is not drawn in the page's window after another Sync"));
    }

    /**
     * A page window closes once a sync finds its page gone from the layout (OB-466), rather than going on showing a
     * page that is no longer there.  The page taken out is one autonomy leaves out, so the setup is not at stake.
     *
     * MUTATION: leave out `closePopupsWhosePagesAreGone()` in `TrainControlUI.refreshPopupsWhosePagesWereReadAgain`,
     * and the window stays open.
     */
    @Test(timeOut = 180000)
    public void testAPageWindowClosesWhenASyncFindsItsPageGone() throws Exception
    {
        final OutsideEdit edit = new OutsideEdit();

        try
        {
            edit.write(edit.text.replace(edit.entry, ""), null);

            syncTheLocomotive(edit.train);

            assertFalse(model.getLayoutList().contains(RENAMED_FROM), "precondition: the sync did not read the pages"
                + " again");

            assertTrue(Components.waitFor(() -> !edit.window.isShowing(), 20000), "the page window of " + RENAMED_FROM
                + " is still open after a sync found the page gone");
        }
        finally
        {
            edit.putBack();
        }
    }

    /**
     * A page window follows its page when the page is renamed in the folder, outside TrainControl, and synced: it shows
     * the page under its new name, found by its page ID.
     *
     * MUTATION: in `LayoutPopupWindow.showsAPageReadAgain`, look the page up by name alone, and the window keeps the old
     * page.
     */
    @Test(timeOut = 180000)
    public void testAPageWindowFollowsAPageRenamedOutside() throws Exception
    {
        final OutsideEdit edit = new OutsideEdit();

        try
        {
            edit.write(edit.text.replace(edit.entry, edit.entry.replace(RENAMED_FROM, RENAMED_TO)), RENAMED_TO);

            syncTheLocomotive(edit.train);

            assertTrue(model.getLayoutList().contains(RENAMED_TO), "precondition: the sync did not read the rename");

            final LayoutPopupWindow window = edit.window;

            assertTrue(Components.waitFor(() -> window.isShowing() && RENAMED_TO.equals(window.getLayoutTitle()),
                20000), "the page window does not show " + RENAMED_TO + " after the page was renamed outside and"
                + " synced; showing: " + window.isShowing() + ", page: " + window.getLayoutTitle());
        }
        finally
        {
            edit.putBack();
        }
    }

    /**
     * A page window on `RENAMED_FROM` (page ID 4), opened from the main window, which then goes back to a page that
     * stays; and the folder's index and page file, kept to be put back.
     */
    private final class OutsideEdit
    {
        final Path config = railway.sandbox.getFolder().toPath().resolve("config");
        final Path index = config.resolve("gleisbild.cs2");
        final Path page = config.resolve("gleisbilder/" + RENAMED_FROM + ".cs2");
        final Path moved = config.resolve("gleisbilder/" + RENAMED_TO + ".cs2");
        final byte[] indexWas;
        final byte[] pageWas;
        final String text;
        final String entry;
        final LayoutPopupWindow window;
        final Locomotive train = model.getLocByName(model.getLocList().get(0));

        OutsideEdit() throws Exception
        {
            indexWas = Files.readAllBytes(index);
            pageWas = Files.readAllBytes(page);
            text = new String(indexWas, StandardCharsets.UTF_8);

            final String eol = text.contains("\r\n") ? "\r\n" : "\n";

            entry = ("seite\r\n .id=4\r\n .name=" + RENAMED_FROM + "\r\n").replace("\r\n", eol);

            assertTrue(text.contains(entry), "precondition: the index has no entry for " + RENAMED_FROM);

            MainWindow.showPage(ui, RENAMED_FROM);

            window = PageWindow.open(ui);

            assertEquals(window.getLayoutTitle(), RENAMED_FROM, "precondition: the page window does not show "
                + RENAMED_FROM);

            showTheMainPage();
        }

        /** Writes the index, and moves the page's file to the name given, or deletes it for null. */
        void write(String newIndex, String pageNowNamed) throws Exception
        {
            Files.write(index, newIndex.getBytes(StandardCharsets.UTF_8));

            if (pageNowNamed == null) Files.delete(page);
            else Files.move(page, moved);
        }

        /** Puts the files back and syncs. */
        void putBack() throws Exception
        {
            Files.write(index, indexWas);
            Files.deleteIfExists(moved);
            Files.write(page, pageWas);

            syncTheLocomotive(train);
        }
    }

    /**
     * A page window follows its page through a rename (OB-466): it shows the renamed page, not whichever page sits at
     * a place it once had.  The window is restored as a start restores a remembered one, with the main window on
     * another page.
     *
     * MUTATION: in `LayoutPopupWindow.pageNow`, return the page found by name alone, and the window closes.
     */
    @Test(timeOut = 180000)
    public void testAPageWindowFollowsItsPageThroughARename() throws Exception
    {
        final Preferences prefs = TrainControlUI.getPrefs();
        final boolean rememberWas = prefs.getBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, false);
        final String key = Preference.PAGE_TITLES.key + "_" + aTileSize();

        prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, true);
        prefs.put(key, RENAMED_FROM);

        try
        {
            final Set<Window> before = windowsNow();

            Components.run(() -> MainWindow.call(ui, "restoreLayoutTitles"));

            final LayoutPopupWindow window = PageWindow.opened(before, "precondition: no page window was restored for "
                + RENAMED_FROM);

            assertEquals(window.getLayoutTitle(), RENAMED_FROM, "precondition: the restored window shows another page");

            renamePage(RENAMED_FROM, RENAMED_TO);

            assertTrue(Components.waitFor(() -> window.isShowing() && RENAMED_TO.equals(window.getLayoutTitle()),
                20000), "the page window does not show " + RENAMED_TO + " after its page was renamed; showing: "
                + window.isShowing() + ", page: " + window.getLayoutTitle());
        }
        finally
        {
            prefs.putBoolean(TrainControlUI.REMEMBER_WINDOW_LOCATION, rememberWas);
            prefs.remove(key);

            if (model.getLayoutList().contains(RENAMED_TO)) renamePage(RENAMED_TO, RENAMED_FROM);

            showTheMainPage();
        }
    }

    /**
     * A page edit that leaves a window's page the same size keeps the size the operator gave the window (OB-466): the
     * window is redrawn, not packed to its page again.
     *
     * MUTATION: in `LayoutPopupWindow.refreshDiagram`, pass true to `goToLayoutPage` again, and the window is packed.
     */
    @Test(timeOut = 180000)
    public void testAPageEditKeepsTheSizeOfAPageWindow() throws Exception
    {
        MainWindow.showPage(ui, RENAMED_FROM);

        final LayoutPopupWindow window = PageWindow.open(ui);

        try
        {
            final Dimension chosen = Components.onTheEventThread(() ->
                new Dimension(window.getWidth() + 60, window.getHeight() + 40));

            Components.run(() -> window.setSize(chosen));
            Components.settle();

            final LayoutGrid gridBefore = window.grid();

            renamePage(RENAMED_FROM, RENAMED_TO);

            assertTrue(Components.waitFor(() -> window.grid() != gridBefore, 20000), "precondition: the page edit did"
                + " not redraw the page window");

            Components.settle();

            assertEquals(Components.onTheEventThread(window::getSize), chosen, "a page edit that left the page's size"
                + " alone packed the page window to its page again");
        }
        finally
        {
            if (model.getLayoutList().contains(RENAMED_TO)) renamePage(RENAMED_TO, RENAMED_FROM);

            showTheMainPage();
        }
    }

    /**
     * Pop Up All draws every page's window, then shows them in the list's order and does their shared work once
     * (FR-216): one pass over the captions, one update of the window list and one drawing of the locomotive, for all
     * five pages.
     *
     * MUTATION: in `TrainControlUI.showLayoutPopup`, leave out the `return` for a window already asked for, and each
     * window does the shared work again.
     */
    @Test(timeOut = 180000)
    public void testPopUpAllDoesTheSharedWorkOnce() throws Exception
    {
        final AtomicInteger asks = new AtomicInteger();
        final AtomicInteger renders = new AtomicInteger();
        final Logged log = new Logged();
        final DiagramMonitorDriver driver = ui.getDiagramMonitorDriver();
        Components.settle();

        // The captions' pass (`updateVisiblePoints`) tells the driver once each time it runs, with a setup loaded
        MainWindow.set(ui, "diagramMonitorDriver", new DiagramMonitorDriver(ui, ui.getDiagramTileRegistry())
        {
            @Override
            public void recordedFacingsChanged()
            {
                asks.incrementAndGet();
                driver.recordedFacingsChanged();
            }
        });

        MainWindow.set(ui, "beforeARenderIsPosted", (Runnable) renders::incrementAndGet);

        try
        {
            final List<LayoutPopupWindow> windows = popUpAll();

            Components.settle();

            final String listed = I18n.f("layout.ui.infoCurrentlyActivePopups", "");
            final long updates = log.lines().stream().filter(line -> line.startsWith(listed)).count();

            assertEquals(asks.get(), 1, "Pop Up All of " + windows.size() + " pages went over the captions "
                + asks.get() + " times");
            assertEquals(updates, 1L, "Pop Up All updated the list of page windows " + updates + " times: " + log.lines());
            assertEquals(renders.get(), 1, "Pop Up All drew the locomotive " + renders.get() + " times");
        }
        finally
        {
            log.close();
            MainWindow.set(ui, "beforeARenderIsPosted", null);
            MainWindow.set(ui, "diagramMonitorDriver", driver);
        }
    }

    /** What the model logs from here on, until it is closed. */
    private static final class Logged implements AutoCloseable
    {
        private final List<String> lines = Collections.synchronizedList(new ArrayList<>());
        private final Handler tap = LogTap.messagesInto(lines);

        Logged()
        {
            log().addHandler(tap);
        }

        List<String> lines()
        {
            synchronized (lines)
            {
                return new ArrayList<>(lines);
            }
        }

        @Override
        public void close()
        {
            log().removeHandler(tap);
        }

        private static Logger log()
        {
            return Logger.getLogger(MarklinControlStation.class.getName());
        }
    }

    /**
     * The trains stay on the diagram and in the page windows through an editor hand-over that keeps the event thread
     * busy past a monitor tick after the setup is loaded again (OB-498), as one soon after the page windows open can:
     * the wipe of the old picture lands after a tick that found the picture unchanged.
     *
     * MUTATION: leave out the `markDirty()` in `DiagramMonitor.invalidate`, and every train icon is gone.
     */
    @Test(timeOut = 180000)
    public void testABusyHandOverKeepsTheTrainsOnTheDiagram() throws Exception
    {
        final List<LayoutPopupWindow> windows = popUpAll();
        final JButton edit = MainWindow.part(ui, "editLayoutButton");
        final AtomicBoolean held = new AtomicBoolean();
        // Held where the hand-over lights Edit Layout again, after the setup's reload, until a tick has looked
        final PropertyChangeListener busy = event ->
        {
            if (Boolean.TRUE.equals(event.getNewValue())) held.set(Components.waitFor(() -> !Rendered.owesALook(ui),
                5000));
        };

        try
        {
            final LayoutPopupWindow window = windows.stream().filter(each -> PAGE.equals(each.getLayoutTitle()))
                .findFirst().get();
            final int trains = trainsIn(window);

            assertTrue(trains > 0 && trainsIn(Rendered.shownPage(ui)) == trains, "precondition: " + PAGE + " shows " + trains
                + " trains in its window and " + trainsIn(Rendered.shownPage(ui)) + " on the diagram");

            edit.addPropertyChangeListener("enabled", busy);
            editingComplete();
            edit.removePropertyChangeListener("enabled", busy);

            assertTrue(held.get(), "precondition: the hand-over was not held until the monitor had looked");
            assertTrue(Settle.until(() -> trainsIn(window) == trains && trainsIn(Rendered.shownPage(ui)) == trains, 5000),
                "after the hand-over " + PAGE + "'s window shows " + trainsIn(window) + " of its " + trains
                + " trains, and the diagram " + trainsIn(Rendered.shownPage(ui)));
        }
        finally
        {
            edit.removePropertyChangeListener("enabled", busy);
        }
    }

    /** How many squares inside carry a train in what autonomy last told them, whether or not trains are shown. */
    private static int trainsIn(Container inside)
    {
        return inside == null ? 0 : Components.all(inside, LayoutLabel.class,
            each -> Rendered.overlay(each) != null && Rendered.overlay(each).hasTrain()).size();
    }

    /**
     * An edit to one page draws only that page's window again (FR-216): every other window keeps its grid and its
     * title, its squares registered again so the trains and marks still reach them.
     *
     * MUTATION: in `LayoutGrid.keep`, leave out the registry's `register`, and a kept window's squares are
     * registered nowhere.
     */
    @Test(timeOut = 180000)
    public void testAnEditDrawsOnlyThatPagesWindowAgain() throws Exception
    {
        final List<LayoutPopupWindow> windows = popUpAll();

        final Map<LayoutPopupWindow, LayoutGrid> grids = gridsOf(windows);
        final Map<LayoutPopupWindow, String> titles = new HashMap<>();

        for (LayoutPopupWindow window : windows) titles.put(window, Components.onTheEventThread(window::getTitle));

        outAndBackElsewhere(train -> editingComplete(), train ->
        {
            for (LayoutPopupWindow window : windows)
            {
                final String page = window.getLayoutTitle();

                if (PAGE.equals(page))
                {
                    assertNotSame(window.grid(), grids.get(window), "the window of the page edited was not drawn"
                        + " again");
                    assertFalse(drawsTheSquare(window, 4, 1), "the window of " + PAGE + " still draws the square"
                        + " taken out of it");

                    continue;
                }

                final LayoutGrid grid = window.grid();

                assertSame(grid, grids.get(window), "the edit to " + PAGE + " drew " + page + "'s window again");
                assertTrue(Components.onTheEventThread(grid::tilesAreStillRegistered), page + "'s window kept"
                    + " its grid but its squares are registered nowhere, so no train or mark reaches them");
                assertEquals(Components.onTheEventThread(window::getTitle), titles.get(window), page + "'s"
                    + " window changed its title");
            }
        }, train -> { });
    }

    /**
     * Show Addresses draws every page window again, with the addresses and then without (FR-216): the tick changes
     * how every page looks.
     *
     * MUTATION: in `LayoutPopupWindow.sameSquares`, compare the page's flag with that of the page the window holds rather
     * than the one it was drawn with, and the windows keep their old look.
     */
    @Test(timeOut = 180000)
    public void testShowAddressesDrawsEveryPageWindowAgain() throws Exception
    {
        final boolean was = addressesAreAsked();
        final List<LayoutPopupWindow> windows = popUpAll();

        try
        {
            for (boolean on : new boolean[] {!was, was})
            {
                askForAddresses(on);

                for (LayoutPopupWindow window : windows)
                {
                    if (!hasAddresses(window.getLayoutTitle())) continue;

                    assertTrue(Components.waitFor(() -> showsAddresses(window) == on, 20000), window.getLayoutTitle()
                        + "'s window " + (on ? "shows no addresses after Show Addresses was ticked"
                        : "still shows addresses after Show Addresses was unticked"));
                }
            }
        }
        finally
        {
            askForAddresses(was);
        }
    }

    private static JCheckBoxMenuItem showAddresses()
    {
        return MainWindow.part(ui, "menuItemShowLayoutAddresses");
    }

    private static boolean addressesAreAsked()
    {
        return showAddresses().isSelected();
    }

    /** Ticks or unticks Show Addresses, where it is not so already. */
    private static void askForAddresses(boolean on)
    {
        if (addressesAreAsked() != on) Components.run(showAddresses()::doClick);
    }

    /**
     * A page window drawn again at the same size by Show Addresses lays its squares out, on a page left out of autonomy
     * too, where no caption pass follows the redraw: else every square lies at one place and the page shows blank.
     *
     * MUTATION: in `LayoutGrid`'s constructor, leave out `parent.revalidate()` after the swap, and this fails.
     */
    @Test(timeOut = 180000)
    public void testARedrawnPageWindowLaysOutItsSquares() throws Exception
    {
        final boolean was = addressesAreAsked();
        final List<LayoutPopupWindow> windows = popUpAll();

        try
        {
            final List<LayoutPopupWindow> leftOut = new ArrayList<>();

            for (LayoutPopupWindow window : windows)
            {
                if (ui.isPageExcludedFromAutonomy(window.getLayoutTitle()) && hasAddresses(window.getLayoutTitle()))
                {
                    leftOut.add(window);
                }
            }

            assertFalse(leftOut.isEmpty(), "precondition: no page with addresses is left out of autonomy");

            askForAddresses(!was);

            for (LayoutPopupWindow window : leftOut)
            {
                assertTrue(Components.waitFor(() -> showsAddresses(window) != was, 20000), window.getLayoutTitle()
                    + "'s window was not drawn again after Show Addresses");

                final int[] laidOut = new int[2];

                assertTrue(Components.waitFor(() ->
                {
                    final List<LayoutLabel> squares = Components.all(window, LayoutLabel.class, null);
                    final Set<Point> places = new HashSet<>();

                    for (LayoutLabel square : squares) places.add(square.getLocation());

                    laidOut[0] = squares.size();
                    laidOut[1] = places.size();

                    return laidOut[0] > 1 && laidOut[1] == laidOut[0];
                }, 10000), window.getLayoutTitle() + "'s window drawn again lays its " + laidOut[0] + " squares at "
                    + laidOut[1] + " places");
            }
        }
        finally
        {
            askForAddresses(was);
        }
    }

    /**
     * A page renamed draws again its own window, under the new name, and each window whose arrows lead to it, which
     * then name it (FR-216); a window whose page does not lead there keeps its grid.
     *
     * MUTATION: in `LayoutPopupWindow.sameSquares`, leave out the linked page's name, and an arrow to the renamed page
     * still names the old one.
     */
    @Test(timeOut = 180000)
    public void testARenameDrawsTheWindowsThatLeadToThePageAgain() throws Exception
    {
        final String from = "2 - Bottom";
        final String to = "2 - Bottom renamed";
        final List<LayoutPopupWindow> windows = popUpAll();

        try
        {
            final Map<LayoutPopupWindow, LayoutGrid> grids = gridsOf(windows);
            final Map<LayoutPopupWindow, Boolean> leads = new HashMap<>();

            for (LayoutPopupWindow window : windows) leads.put(window, !arrowsIn(window, from).isEmpty());

            assertTrue(leads.containsValue(true) && leads.containsValue(false), "precondition: no window, or every"
                + " window, has an arrow to " + from + ": " + leads);

            renamePage(from, to);

            for (LayoutPopupWindow window : windows)
            {
                final String page = window.getLayoutTitle();

                if (to.equals(page)) continue;

                if (leads.get(window))
                {
                    assertTrue(Components.waitFor(() -> !arrowsIn(window, to).isEmpty() && arrowsIn(window, from)
                        .isEmpty(), 20000), page + "'s arrows still lead to " + from + " after it was renamed " + to);
                }
                else if (!from.equals(page))
                {
                    assertSame(window.grid(), grids.get(window), "renaming " + from + " drew " + page + "'s window"
                        + " again, though nothing leads there from it");
                }
            }

            assertTrue(windows.stream().anyMatch(window -> to.equals(window.getLayoutTitle())), "no window shows "
                + to + " after its page was renamed");
        }
        finally
        {
            if (model.getLayoutList().contains(to)) renamePage(to, from);

            showTheMainPage();
        }
    }

    /**
     * Moving a page leaves every page window on its own page with its grid, as no page changed (FR-216).
     *
     * MUTATION: in `LayoutPopupWindow.refreshDiagram`, pass false for keeping a page that draws the same, and every window
     * is drawn again.
     */
    @Test(timeOut = 180000)
    public void testMovingAPageKeepsEveryPageWindow() throws Exception
    {
        final List<String> order = new ArrayList<>(model.getLayoutList());
        final List<LayoutPopupWindow> windows = popUpAll();

        try
        {
            final Map<LayoutPopupWindow, LayoutGrid> grids = gridsOf(windows);
            final Map<LayoutPopupWindow, String> pages = new HashMap<>();

            for (LayoutPopupWindow window : windows) pages.put(window, window.getLayoutTitle());

            movePage(PAGE, 1);

            assertNotEquals(model.getLayoutList(), order, "precondition: the page did not move");

            for (LayoutPopupWindow window : windows)
            {
                assertEquals(window.getLayoutTitle(), pages.get(window), "a window left its page after a move");
                assertSame(window.grid(), grids.get(window), "moving " + PAGE + " drew " + pages.get(window)
                    + "'s window again");
            }
        }
        finally
        {
            if (!model.getLayoutList().equals(order)) movePage(PAGE, -1);

            showTheMainPage();
        }
    }

    /**
     * A page window kept through an editor's Cancel runs a route as the route editor's Save left it (FR-216): a click
     * on its route square sends what a click on the main window's sends, not the commands the route had.
     *
     * MUTATION: in `LayoutGrid.keep`, leave every square on its old component (no `bindTo`, no counterpart check), and
     * the click sends the route's old commands.
     */
    @Test(timeOut = 180000)
    public void testAKeptWindowRunsARouteAsEdited() throws Exception
    {
        final LayoutDiagramComponent square = aRouteSquareWhere(route -> route.getRoute().size() > 1);
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final String name = route.getName();
        final List<RouteCommand> commands = new ArrayList<>(route.getRoute());
        final boolean wasLocked = route.isLocked();
        final LayoutPopupWindow window = aKeptWindow();

        try
        {
            final int before = commandsOnAClick(labelOf(squareNow(square)));

            route.setLocked(false);

            // What the route editor's Save does
            assertTrue(edit(name, shortened(commands), route.isEnabled()), "precondition: " + name + " was not edited");

            rebuildThePage();

            final int edited = commandsOnAClick(labelOf(squareNow(square)));

            assertNotEquals(edited, before, "precondition: the edit to " + name + " did not change what it sends");
            assertEquals(commandsOnAClick(squareIn(window, square)), edited, "a click on the kept page window's square"
                + " of " + name + " did not send the route as edited");
        }
        finally
        {
            ((MarklinRoute) model.getRoute(name)).setLocked(false);

            restoreTheRoute(name, commands);

            ((MarklinRoute) model.getRoute(name)).setLocked(wasLocked);

            rebuildThePage();
        }
    }

    /**
     * A page window kept through an editor's Cancel keeps a route renumbered, whose square follows it (OB-577), and lets
     * go of one deleted (FR-216): its square names no route and a click on it sends nothing.
     *
     * MUTATION: in `LayoutGrid.keep`, leave every square on its old component (no `bindTo`, no counterpart check), and
     * the square still runs the route.
     */
    @Test(timeOut = 180000)
    public void testAKeptWindowKeepsARouteRenumberedAndLetsGoOfOneDeleted() throws Exception
    {
        final LayoutDiagramComponent square = aBoundRouteSquare();
        final MarklinRoute route = (MarklinRoute) square.getRoute();
        final String name = route.getName();
        final int id = route.getId();
        final boolean wasLocked = route.isLocked();
        final LayoutPopupWindow window = aKeptWindow();
        final int free = aFreeRouteId();

        route.setLocked(false);

        try
        {
            renumber(name, free);

            assertEquals(route.getId(), free, "precondition: " + name + " was not renumbered");
            assertSame(squareIn(window, square).getComponent().getRoute(), route, "the kept page window's square let go"
                + " of " + name + " after it was renumbered");
            assertTrue(commandsOnAClick(squareIn(window, square)) > 0, "a click on the kept page window's square did not"
                + " run " + name + " after it was renumbered");

            model.changeRouteId(name, id);

            delete(name);

            assertNull(model.getRoute(name), "precondition: " + name + " was not deleted");
            assertNull(squareIn(window, square).getComponent().getRoute(), "the kept page window's square still holds"
                + " " + name + " after it was deleted");
            assertEquals(commandsOnAClick(squareIn(window, square)), 0, "a click on the kept page window's square ran "
                + name + " after it was deleted");
        }
        finally
        {
            if (model.getRoute(name) == null) makeAgain(route, id);
            else if (model.getRouteId(name) != id) model.changeRouteId(name, id);

            ((MarklinRoute) model.getRoute(name)).setLocked(wasLocked);

            rebuildThePage();
        }
    }

    /**
     * A page window kept twice running still follows its devices (FR-216): its switch and signal squares are drawn
     * again when their accessory switches, and a click on a sensor square flips the sensor and draws it again.
     *
     * MUTATION: in `LayoutGrid.keep`, drop `bindTo`, and the window is drawn again rather than kept.  Dropping
     * `tieToItsDevices` there stays green: the devices outlive a read again and the kept squares stay on their lists.
     */
    @Test(timeOut = 180000)
    public void testAKeptWindowsSquaresStillFollowTheirDevices() throws Exception
    {
        final LayoutPopupWindow window = aKeptWindow();

        final LayoutGrid grid = window.grid();

        // The second keep starts from squares already rebound once
        editingComplete();
        assertSame(window.grid(), grid, "precondition: the second hand-over drew the page window again");

        final LayoutLabel aSwitch = squareWhere(window, c -> c.isSwitch() && !c.isThreeWay() && c.getAccessory() != null);
        final LayoutLabel aSignal = squareWhere(window, c -> c.isSignal() && c.getAccessory() != null);
        final LayoutLabel aSensor = squareWhere(window, c -> c.isFeedback() && c.getFeedback() != null);

        assertNotNull(aSwitch, "precondition: " + PAGE + " has no switch square");
        assertNotNull(aSignal, "precondition: " + PAGE + " has no signal square");
        assertNotNull(aSensor, "precondition: " + PAGE + " has no sensor square");

        for (LayoutLabel square : new LayoutLabel[] {aSwitch, aSignal})
        {
            final LayoutDiagramComponent c = square.getComponent();
            final MarklinAccessory device = (MarklinAccessory) c.getAccessory();

            assertSame(c, model.getLayout(PAGE).getComponent(c.getX(), c.getY()), "the kept " + c.getType()
                + " square is not bound to the page as the model holds it now");

            final int[] before = pixels(square);
            final boolean was = device.isSwitched();

            try
            {
                model.setAccessoryState(device.getAddress() + 1, device.getDecoderType(), !was);

                assertTrue(Components.waitFor(() -> !Arrays.equals(before, pixels(square)), PICTURE_MS),
                    "the kept window's " + c.getType() + " did not follow its accessory");
            }
            finally
            {
                model.setAccessoryState(device.getAddress() + 1, device.getDecoderType(), was);
                Components.settle();
            }
        }

        final MarklinFeedback sensor = (MarklinFeedback) aSensor.getComponent().getFeedback();
        final int[] before = pixels(aSensor);
        final boolean was = sensor.isSet();

        try
        {
            Mouse.click(aSensor);

            assertTrue(Components.waitFor(() -> sensor.isSet() != was, PICTURE_MS), "a click on the kept window's"
                + " sensor square did not flip the sensor");
            assertTrue(Components.waitFor(() -> !Arrays.equals(before, pixels(aSensor)), PICTURE_MS),
                "the kept window's sensor square did not follow its sensor");
        }
        finally
        {
            sensor.setState(was);
            sensor.updateTiles();
        }

        assertTrue(Components.waitFor(() -> Arrays.equals(before, pixels(aSensor)), PICTURE_MS),
            "the kept window's sensor square did not follow its sensor back");
    }

    /** How long a square's picture may take to land after its device changes: it is drawn after the event. */
    private static final long PICTURE_MS = 5000;

    /** The square as it paints now. */
    private static int[] pixels(final LayoutLabel l)
    {
        return Components.onTheEventThread(() -> Pixels.asPainted(l));
    }

    /**
     * A page window that cannot be drawn costs only itself (FR-216): asked for together with two others, as Pop Up All
     * asks, with its page gone by the time they are drawn, the other two still open, and a window asked for afterwards
     * opens too.  The gone page gets no window and the event thread throws nothing (OB-588).
     *
     * MUTATION: in `TrainControlUI.showLayoutPopup`, drop the `continue` after logging a page that is gone, and its
     * window is built on no page and throws; drop the log line, and the log does not say so.
     */
    @Test(timeOut = 180000)
    public void testAPageGoneBeforeItsWindowIsDrawnGetsNoWindow() throws Exception
    {
        final Set<Window> before = windowsNow();
        final Logged log = new Logged();

        try
        {
            askForWindowsOf(PAGE, "a page gone", RENAMED_FROM);

            assertTrue(Components.waitFor(() -> openedSince(before).size() == 2, 20000), "a window whose page was gone"
                + " stopped the others asked for with it; open: " + openedSince(before));

            Components.settle();
            List<String> thrown = FaultWatch.take();
            assertTrue(thrown.isEmpty(), "the event thread threw building a window whose page was gone: " + thrown);
            assertTrue(log.lines().contains(I18n.f("layout.ui.logPopupLayoutPageNotExist", "a page gone")), "the log did"
                + " not say the page asked for was gone: " + log.lines());

            askForWindowsOf(PAGE);

            assertTrue(Components.waitFor(() -> openedSince(before).size() == 3, 20000), "a window asked for after one"
                + " that could not be drawn did not open");
        }
        finally
        {
            log.close();
        }
    }

    /** Asks for these pages' windows in one turn of the event thread, as Pop Up All asks for every page's. */
    private static void askForWindowsOf(String... pages) throws Exception
    {
        final int size = aTileSize();

        Components.run(() ->
        {
            for (String page : pages) MainWindow.call(ui, "showLayoutPopup", page, size);
        });
    }

    /**
     * A page window that throws while it is drawn costs only itself (FR-216): asked for third among three, the other two
     * open, the event thread throws the failure once, and the page is put back out of the store afterwards.
     *
     * MUTATION: in `TrainControlUI.showLayoutPopup`, catch only `IllegalArgumentException` around the build, and the
     * first window that throws stops the windows asked for after it.
     */
    @Test(timeOut = 180000)
    public void testAWindowThatThrowsWhileDrawnCostsOnlyItself() throws Exception
    {
        final Set<Window> before = windowsNow();
        final RemoteDeviceCollection<LayoutDiagram, String> store = thePageStore();

        final String broken = "a page that cannot be drawn";

        store.add(new LayoutDiagram(broken, 1, 1, "", null)
        {
            @Override
            public boolean getEdit()
            {
                throw new IllegalStateException("cannot be drawn");
            }
        }, broken, broken);

        try
        {
            FaultWatch.take();
            askForWindowsOf(PAGE, RENAMED_FROM, broken);

            assertTrue(Components.waitFor(() -> openedSince(before).size() == 2, 20000), "a window that threw while"
                + " drawn stopped the others asked for with it; open: " + openedSince(before));

            Components.settle();
            FaultWatch.takeExpected("threw java.lang.IllegalStateException: cannot be drawn");
        }
        finally
        {
            store.delete(broken);
        }
    }

    /** Where the model holds its pages. */
    @SuppressWarnings("unchecked")
    private static RemoteDeviceCollection<LayoutDiagram, String> thePageStore() throws Exception
    {
        return (RemoteDeviceCollection<LayoutDiagram, String>) Reflect.get(MarklinControlStation.class, model, "layoutDB");
    }

    /**
     * A page arrow that meets a page a reread just removed does nothing (OB-603): the page list names the page, the
     * store no longer holds it, and the window stays as it was, the log says the page does not exist, and the event
     * thread throws nothing.
     *
     * MUTATION: in `LayoutPopupWindow.goToLayoutPage`, drop the `shown == null` guard, and the window is drawn on no
     * page and throws.
     */
    @Test(timeOut = 180000)
    public void testAnArrowMeetingAPageJustRemovedLeavesTheWindowAlone() throws Exception
    {
        final LayoutPopupWindow window = PageWindow.open(ui);
        final RemoteDeviceCollection<LayoutDiagram, String> store = thePageStore();
        final AtomicBoolean gone = new AtomicBoolean();
        final Logged log = new Logged();

        try
        {
            final String title = window.getLayoutTitle();
            final int place = model.getLayoutList().indexOf(title);

            assertTrue(place >= 0, "precondition: the window's page " + title + " is not in the page list");

            Reflect.set(MarklinControlStation.class, model, "layoutDB",
                new RemoteDeviceCollection<LayoutDiagram, String>()
            {
                @Override
                public synchronized LayoutDiagram getByName(String name)
                {
                    return gone.get() ? null : store.getByName(name);
                }

                @Override
                public synchronized List<String> getItemNames()
                {
                    return store.getItemNames();
                }
            });
            FaultWatch.take();
            gone.set(true);
            Components.run(() -> window.goToLayoutPage(place));
            Components.settle();

            List<String> thrown = FaultWatch.take();
            assertTrue(thrown.isEmpty(), "the event thread threw on a page that was gone: " + thrown);
            assertTrue(log.lines().contains(I18n.f("layout.ui.logPopupLayoutPageNotExist", place + 1)), "the log did not"
                + " say the page was gone: " + log.lines());
            assertEquals(window.getLayoutTitle(), title, "the window did not stay on its page");
        }
        finally
        {
            log.close();
            Reflect.set(MarklinControlStation.class, model, "layoutDB", store);
        }
    }

    /**
     * A square turned on a page draws that page's window again (FR-216): the same squares stand in the same places, but
     * the page reads differently.
     *
     * MUTATION: in `LayoutPopupWindow.sameSquares`, leave out `sameText`, and the window keeps its old drawing.
     */
    @Test(timeOut = 180000)
    public void testATurnedSquareDrawsItsWindowAgain() throws Exception
    {
        final LayoutPopupWindow window = PageWindow.open(ui);

        final LayoutGrid grid = window.grid();

        editedElsewhere(square -> square.replaceFirst("( \\.typ=gerade)(\\r?\\n)", "$1$2 .drehung=1$2"),
            train -> editingComplete(), train ->
            {
                assertNotSame(window.grid(), grid, "the page window kept its drawing of " + PAGE + " after a"
                    + " square on it was turned");

                assertEquals(squareAt(window, 4, 1).getComponent().getOrientation(), 1, "the page window does not"
                    + " draw the square turned");
            }, train -> { });
    }

    /**
     * A station renamed on a page draws that page's window again (FR-216): the page reads the same, but its captions do
     * not.
     *
     * MUTATION: in `LayoutPopupWindow.sameSquares`, leave out `captionsAreAsBuilt`, and the window keeps its old captions.
     */
    @Test(timeOut = 180000)
    public void testARenamedStationDrawsItsWindowAgain() throws Exception
    {
        // The setup now: a refresh earlier in the class replaces the one the class opened on
        final AutonomySession now = ui.getAutonomySession();
        TileKey station = null;

        for (TileKey each : now.captions().getLabelledStationTiles())
        {
            if (station == null && PAGE.equals(each.getPage()) && now.trains().getLocomotiveNameAt(each) == null
                && now.getStore().getPointName(each) != null) station = each;
        }

        assertNotNull(station, "precondition: " + PAGE + " has no named station with no train at it");

        final String name = now.getStore().getPointName(station);
        final LayoutPopupWindow window = PageWindow.open(ui);

        try
        {
            final LayoutGrid grid = window.grid();

            renameTheStation(now, station, name + " renamed");

            assertTrue(Components.waitFor(() -> window.grid() != grid, 20000), "the page window kept its captions"
                + " after the station " + name + " on " + PAGE + " was renamed");
        }
        finally
        {
            renameTheStation(now, station, name);

            Settle.theDiagram(ui);
        }
    }

    /** Renames a station in the setup, and tells the window as the editor does. */
    private static void renameTheStation(AutonomySession setup, TileKey station, String name)
    {
        Components.run(() ->
        {
            setup.stations().setPointName(station, name);
            ui.autonomySetupChanged();
        });
    }

    /**
     * A page window keeps its addresses through the doors that read the pages again, an editor's Cancel and a sync, on
     * a page the main window does not show; with Show Addresses unticked it shows none through them either.
     *
     * MUTATION: leave out `ensureShowLayoutPreference(true)` in `TrainControlUI.repaintLayout`, and the window loses
     * its addresses at the editor's Cancel.
     */
    @Test(timeOut = 180000)
    public void testAPageWindowKeepsItsAddressesThroughAReadAgain() throws Exception
    {
        final boolean was = addressesAreAsked();
        final Locomotive train = model.getLocByName(model.getLocList().get(0));

        MainWindow.showPage(ui, "2 - Bottom");

        final LayoutPopupWindow window = PageWindow.open(ui);

        showTheMainPage();

        try
        {
            for (boolean on : new boolean[] {true, false})
            {
                askForAddresses(on);

                assertTrue(Components.waitFor(() -> showsAddresses(window) == on, 20000), "precondition: the window"
                    + " of 2 - Bottom does not follow Show Addresses " + (on ? "ticked" : "unticked"));

                editingComplete();

                assertEquals(showsAddresses(window), on, "the window of 2 - Bottom " + (on ? "lost" : "took")
                    + " its addresses at an editor's Cancel, with Show Addresses " + (on ? "ticked" : "unticked"));

                syncTheLocomotive(train);

                assertEquals(showsAddresses(window), on, "the window of 2 - Bottom " + (on ? "lost" : "took")
                    + " its addresses at a sync, with Show Addresses " + (on ? "ticked" : "unticked"));
            }
        }
        finally
        {
            askForAddresses(was);
        }
    }

    // ---------------------------------------------------------------- the fixture

    // A page autonomy leaves out, so a rename does not put the setup at stake
    private static final String RENAMED_FROM = "5 - Test";
    private static final String RENAMED_TO = "5 - Test renamed";

    /** Renames a page through Layouts &gt; Rename's own door, past its prompt, and waits for the pages read again. */
    private static void renamePage(String from, String to) throws Exception
    {
        throughThePagesMenu(from, () -> model.getLayoutList().contains(to), "renamed " + to,
            "duplicateOrRenameCurrentLayout", to, true, false, false, null);
    }

    /** Shows a page, runs a door of the Layouts menu on it, its questions agreed to, and waits for the pages read again. */
    private static void throughThePagesMenu(String page, BooleanSupplier done, String outcome, String door, Object... args)
        throws Exception
    {
        MainWindow.showPage(ui, page);

        final Object actions = MainWindow.part(ui, "layoutFileActions");

        try (Answering answering = Answering.start(message -> Answering.pressAt(0)))
        {
            Components.run(() -> Reflect.call(actions.getClass(), actions, door, args));

            assertTrue(Components.waitFor(() -> done.getAsBoolean() && noPagesAreBeingRead(), 30000),
                "precondition: " + page + " was not " + outcome + "; asked: " + answering.asked());
        }

        Settle.theDiagram(ui);

        Components.settle();
    }

    private static boolean noPagesAreBeingRead()
    {
        return MainWindow.<AtomicInteger>part(ui, "refreshesUnderWay").get() == 0;
    }

    /** Presses the Layout tab's All button and waits for every page's window, which must open in the list's order. */
    private static List<LayoutPopupWindow> popUpAll() throws Exception
    {
        final List<LayoutPopupWindow> opened = Collections.synchronizedList(new ArrayList<>());
        final AWTEventListener listener = event ->
        {
            if (event.getID() == WindowEvent.WINDOW_OPENED && event.getSource() instanceof LayoutPopupWindow)
            {
                opened.add((LayoutPopupWindow) event.getSource());
            }
        };

        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_EVENT_MASK);

        try
        {
            Components.press(Components.named(ui, "popUpAllButton", JButton.class));

            assertTrue(Components.waitFor(() -> opened.size() == model.getLayoutList().size(), 30000), "Pop Up All"
                + " opened " + opened.size() + " windows for " + model.getLayoutList());

            Components.settle();
        }
        finally
        {
            Toolkit.getDefaultToolkit().removeAWTEventListener(listener);
        }

        final List<String> titles = new ArrayList<>();

        for (LayoutPopupWindow window : opened) titles.add(window.getLayoutTitle());

        assertEquals(titles, model.getLayoutList(), "Pop Up All opened the windows in another order");

        return new ArrayList<>(opened);
    }

    private static Map<LayoutPopupWindow, LayoutGrid> gridsOf(List<LayoutPopupWindow> windows)
    {
        final Map<LayoutPopupWindow, LayoutGrid> grids = new HashMap<>();

        for (LayoutPopupWindow window : windows) grids.put(window, window.grid());

        return grids;
    }

    /** The track editor's Save or Cancel: its hand-over reads every page again, waited out with the diagram. */
    private static void editingComplete() throws Exception
    {
        Components.run(ui::layoutEditingCompleteFromTheEditor);

        assertTrue(Components.waitFor(testTheDiagramIsKeptForWhatItDoesNotShow::noPagesAreBeingRead, 30000),
            "the pages were not read again");

        Settle.theDiagram(ui);
        Components.settle();
    }

    /** Moves a page through Layouts &gt; Move's own door, and waits for the pages read again. */
    private static void movePage(String page, int by) throws Exception
    {
        final List<String> before = new ArrayList<>(model.getLayoutList());

        throughThePagesMenu(page, () -> !model.getLayoutList().equals(before), "moved", "movePage", by, null);
    }

    /** Whether the model's page has a square that shows its address when Show Addresses is ticked. */
    private static boolean hasAddresses(String page)
    {
        return model.getLayout(page).getAll().stream().anyMatch(c -> !c.isText() && c.isClickable());
    }

    private static boolean showsAddresses(LayoutPopupWindow window)
    {
        return !Components.all(window, AddressLabel.class, null).isEmpty();
    }

    /** The arrows in a window that lead to this page. */
    private static List<LayoutLabel> arrowsIn(LayoutPopupWindow window, String page)
    {
        return Components.all(window, LayoutLabel.class, each -> each.getComponent() != null
            && page.equals(each.getComponent().getLinkPageName()));
    }

    /** The page shown in its own window, kept through the track editor's hand-over (its Save or Cancel). */
    private static LayoutPopupWindow aKeptWindow() throws Exception
    {
        final LayoutPopupWindow window = PageWindow.open(ui);
        final LayoutGrid grid = window.grid();

        editingComplete();

        assertSame(window.grid(), grid, "precondition: the hand-over drew the page window again");

        return window;
    }

    /** The label a page window draws where a square of its page is. */
    private static LayoutLabel squareIn(LayoutPopupWindow window, LayoutDiagramComponent square)
    {
        final LayoutLabel found = squareAt(window, square.getX(), square.getY());

        assertNotNull(found, "precondition: the page window draws nothing where " + square + " is");

        return found;
    }

    /** What a panel or window draws on this square of its page, or null. */
    private static LayoutLabel squareAt(Container in, int x, int y)
    {
        return squareWhere(in, c -> c.getX() == x && c.getY() == y);
    }

    /** The first square drawn there whose component passes, or null. */
    private static LayoutLabel squareWhere(Container in, Predicate<LayoutDiagramComponent> which)
    {
        return Components.find(in, LayoutLabel.class, each -> each.getComponent() != null && which.test(each.getComponent()));
    }

    /**
     * A door's own sync that reads the pages again is followed whichever door owed it: after a locomotive's picture is
     * cleared, or its functions are reset in Locomotive Settings, a route edit the station does not carry leaves the
     * square shown the model's, and a click on it runs the route as it is now.
     *
     * MUTATION: in `TrainControlUI.clearLocIcon`, call `syncAfterAnEdit` in place of `syncAndFollow`, and the square
     * runs the route as it was.
     */
    @Test(timeOut = 300000)
    public void testAnOwedSyncIsFollowedWhicheverLocomotiveDoorOwedIt() throws Exception
    {
        final LayoutDiagramComponent square = aRouteSquareWhere(route -> route.getRoute().size() > 1 && !route.isLocked());
        final String name = square.getRoute().getName();
        final List<RouteCommand> commands = new ArrayList<>(square.getRoute().getRoute());
        final Locomotive loc = model.getLocomotives().get(0);
        final int whole = commandsOnAClick(labelOf(square));

        try
        {
            for (String door : new String[] {"clearing a locomotive's picture", "resetting its functions"})
            {
                final Object page = model.getLayout(PAGE);

                if (door.startsWith("clearing")) ui.clearLocIcon(loc);
                else SettingsWindow.resetTheFunctions(ui, loc);

                try (Answering closed = closingTheSyncsFailure())
                {
                    assertTrue(Components.waitFor(() -> model.getLayout(PAGE) != page, 30000), "precondition: the sync"
                        + " after " + door + " did not read the pages again");
                    Components.settle();
                    Settle.theDiagram(ui);
                }

                shortenAndRedrawFrom(ui.shownDiagram(), name, commands);

                final LayoutDiagramComponent shown = squareNow(square);
                assertTrue(model.getLayout(PAGE).getAll().stream().anyMatch(c -> c == shown), "after " + door + " and a"
                    + " route edit, the square shown is not the model's");
                assertSame(shown.getRoute(), model.getRoute(name), "after " + door + " and a route edit, the square"
                    + " shown is not on the route as it is now");
                final int clicked = commandsOnAClick(labelOf(shown));
                rebuildThePage();
                final int edited = commandsOnAClick(labelOf(squareNow(square)));
                assertNotEquals(edited, whole, "precondition: the edit to " + name + " did not change what it sends");
                assertEquals(clicked, edited, "after " + door + " and a route edit, a click on " + name + " did not run"
                    + " the route as it is now");

                restoreTheRoute(name, commands);
                rebuildThePage();
            }
        }
        finally
        {
            restoreTheRoute(name, commands);
            SettingsWindow.closeIfOpen();
            rebuildThePage();
        }
    }

    /**
     * A route door whose own sync read the pages again draws the diagram once: the sync does not follow, so only the
     * door's redraw after it draws it.
     *
     * MUTATION: in `TrainControlUI.syncAfterAnEdit`, follow pages read again as `syncAndFollow` does, and the diagram
     * is drawn twice.
     */
    @Test(timeOut = 180000)
    public void testARouteDoorWhoseSyncReadThePagesAgainDrawsTheDiagramOnce() throws Exception
    {
        final JPanel inner = MainWindow.part(ui, "InnerLayoutPanel");
        final AtomicInteger drawn = new AtomicInteger();
        final ContainerListener counting = new ContainerAdapter()
        {
            @Override
            public void componentAdded(ContainerEvent e)
            {
                drawn.incrementAndGet();
            }
        };
        final Object page = model.getLayout(PAGE);

        Components.run(() -> inner.addContainerListener(counting));

        try (Answering closed = closingTheSyncsFailure())
        {
            rebuildThePage();
            final int once = drawn.getAndSet(0);

            // What a route door does off the event thread: its sync, then its redraw from the page shown before
            Thread door = new Thread(() ->
            {
                LayoutDiagram before = ui.shownDiagram();
                ui.syncAfterAnEdit();
                ui.redrawRouteSquaresOrRebuild(before);
            });
            door.start();
            door.join(60000);

            assertTrue(model.getLayout(PAGE) != page, "precondition: the sync did not read the pages again");
            Components.settle();
            Settle.theDiagram(ui);
            Components.settle();

            assertTrue(once > 0, "precondition: drawing the page added nothing to the diagram");
            assertEquals(drawn.get(), once, "the route door drew the diagram again after its sync's follow drew it");
        }
        finally
        {
            Components.run(() -> inner.removeContainerListener(counting));
            rebuildThePage();
        }
    }

    /**
     * Another door's owed sync, followed on its own thread between a route door's look at the page and its write, does
     * not spare the route door its redraw: the square shown lights with the route as it is now, and a click runs it.
     *
     * MUTATION: in `TrainControlUI.redrawRouteSquaresOrRebuild`, leave out `repaintLayout()` where the pages were read
     * again, and the square is left out of the edited route.
     */
    @Test(timeOut = 240000)
    public void testARouteDoorAfterAnotherDoorsFollowStillRunsTheRouteAsItIsNow() throws Exception
    {
        final LayoutDiagramComponent square = aRouteSquareWhere(route -> route.getRoute().size() > 1 && !route.isLocked());
        final String name = square.getRoute().getName();
        final List<RouteCommand> commands = new ArrayList<>(square.getRoute().getRoute());
        final Object page = model.getLayout(PAGE);

        try (Answering closed = closingTheSyncsFailure())
        {
            rebuildThePage();
            final int whole = commandsOnAClick(labelOf(squareNow(square)));
            final LayoutDiagram before = ui.shownDiagram();

            // Locomotive Settings' function reset runs its owed sync on its own thread, which reads the pages again
            Thread other = new Thread(ui::syncAndFollow);
            other.start();
            other.join(60000);
            assertTrue(model.getLayout(PAGE) != page, "precondition: the sync did not read the pages again");
            Components.settle();
            Settle.theDiagram(ui);

            // Then the route door writes a route the station does not carry and redraws from its `before`
            shortenAndRedrawFrom(before, name, commands);

            final LayoutLabel label = labelOf(squareNow(square));
            assertTrue(tilesOf(model.getRoute(name)).contains(label), "the route as it is now does not hold the square"
                + " shown (it would not light when run)");

            final int clicked = commandsOnAClick(label);
            rebuildThePage();
            final int edited = commandsOnAClick(labelOf(squareNow(square)));
            assertNotEquals(edited, whole, "precondition: the edit did not change what the route sends");
            assertEquals(clicked, edited, "a click on " + name + " ran the route as it was before the edit");
        }
        finally
        {
            restoreTheRoute(name, commands);
            rebuildThePage();
        }
    }

    /**
     * The follow after Clear Local Locomotive Icon's sync, on the event thread, does not spare a later redraw from an
     * older page: a route written in between still holds the square shown, so it lights when run.
     *
     * MUTATION: in `TrainControlUI.redrawRouteSquaresOrRebuild`, leave out `repaintLayout()` where the pages were read
     * again, and the square is left out of the edited route.
     */
    @Test(timeOut = 240000)
    public void testAFollowAfterClearingALocomotivesPictureDoesNotSpareALaterRedraw() throws Exception
    {
        final LayoutDiagramComponent square = aRouteSquareWhere(route -> route.getRoute().size() > 1 && !route.isLocked());
        final String name = square.getRoute().getName();
        final List<RouteCommand> commands = new ArrayList<>(square.getRoute().getRoute());
        final Object page = model.getLayout(PAGE);
        final Locomotive loc = model.getLocomotives().get(0);
        final String icon = loc.getLocalImageURL();

        try (Answering closed = closingTheSyncsFailure())
        {
            rebuildThePage();
            final LayoutDiagram before = ui.shownDiagram();

            // Clear Local Locomotive Icon: its owed sync and its follow run on the event thread
            ui.clearLocIcon(loc);
            assertTrue(Components.waitFor(() -> model.getLayout(PAGE) != page, 60000), "precondition: the sync did not"
                + " read the pages again");
            // Its follow comes after the sync, whose spinner lets the event thread run meanwhile
            final AtomicBoolean syncing = MainWindow.part(ui, "syncInFlight");
            assertTrue(Components.waitFor(() -> !syncing.get(), 60000), "precondition: the sync did not end");
            Components.settle();
            Settle.theDiagram(ui);

            // Then a route write and a redraw from an older `before` on the event thread, as syncLocomotiveFrom does
            shortenAndRedrawFrom(before, name, commands);

            final LayoutLabel label = labelOf(squareNow(square));
            assertTrue(tilesOf(model.getRoute(name)).contains(label), "the route as it is now does not hold the"
                + " square shown (it would not light when run)");
        }
        finally
        {
            loc.setLocalImageURL(icon);
            restoreTheRoute(name, commands);
            rebuildThePage();
        }
    }

    /** Closes what a sync says once it has read the pages: the stand-in station has no routes. */
    private static Answering closingTheSyncsFailure()
    {
        return Answering.start(message -> Answering.press(I18n.t("ui.syncFailedCloseButton")));
    }

    /** Route `name` without its last command, a write the station does not carry, then a redraw from `before`. */
    private static void shortenAndRedrawFrom(LayoutDiagram before, String name,
        List<RouteCommand> commands) throws Exception
    {
        assertTrue(edit(name, shortened(commands), model.getRoute(name).isEnabled()), "precondition: " + name
            + " was not edited");
        Components.run(() -> ui.redrawRouteSquaresOrRebuild(before));
        Components.settle();
        Settle.theDiagram(ui);
    }

    /** Route `name` with `commands` again, if it is still there. */
    private static void restoreTheRoute(String name, List<RouteCommand> commands)
    {
        final Route now = model.getRoute(name);
        if (now != null) edit(name, commands, now.isEnabled());
    }

    /** How many accessory commands a click on a square sends, the power question answered Proceed. */
    private static int commandsOnAClick(LayoutLabel square) throws Exception
    {
        final WireRecorder wire = WireRecorder.open();

        try (Answering answering = Answering.start(message -> Answering.press(I18n.t("layout.ui.optionProceed"))))
        {
            final int mark = wire.mark();
            final long[] heard = {System.currentTimeMillis(), -1};

            Mouse.click(square);

            // Done once no accessory command has come for two seconds: a route sends its commands a beat apart
            Components.waitFor(() ->
            {
                long now = wire.since(mark).stream().filter(line -> line.contains("Type: Accessory")).count();

                if (now != heard[1])
                {
                    heard[1] = now;
                    heard[0] = System.currentTimeMillis();
                }

                return System.currentTimeMillis() - heard[0] > 2000;
            }, 20000);

            return (int) heard[1];
        }
        finally
        {
            wire.close();
        }
    }

    /** The page windows showing that were not open when `before` was taken. */
    private static List<LayoutPopupWindow> openedSince(Set<Window> before)
    {
        final List<LayoutPopupWindow> opened = new ArrayList<>();

        for (Window window : Window.getWindows())
        {
            if (window instanceof LayoutPopupWindow && window.isShowing() && !before.contains(window))
            {
                opened.add((LayoutPopupWindow) window);
            }
        }

        return opened;
    }

    /** One of the window's tile sizes, under which a page window is remembered. */
    private static int aTileSize()
    {
        return MainWindow.<Map<String, Integer>>part(ui, "layoutSizes").values().iterator().next();
    }

    private static Set<Window> windowsNow()
    {
        return new HashSet<>(Arrays.asList(Window.getWindows()));
    }

    /** The diagram on screen and the cached pages, to say afterwards that a door kept them. */
    private static final class Kept
    {
        final Component shown;
        final Map<String, JPanel> cached;

        Kept(Component shown, Map<String, JPanel> cached)
        {
            this.shown = shown;
            this.cached = cached;
        }

        void assertKept(String door) throws Exception
        {
            assertSame(Rendered.shownPage(ui), shown, door + " drew the diagram afresh");

            Map<String, JPanel> now = Rendered.cachedPages(ui);

            for (Map.Entry<String, JPanel> page : cached.entrySet())
            {
                assertSame(now.get(page.getKey()), page.getValue(), door + " threw away the cached " + page.getKey());
            }
        }
    }

    /** The diagram shown and every page cached, after another page has been drawn so there is one to keep. */
    private static Kept keptNow() throws Exception
    {
        MainWindow.showPage(ui, "2 - Bottom");
        MainWindow.showPage(ui, PAGE);

        Map<String, JPanel> cached = Rendered.cachedPages(ui);

        assertTrue(cached.size() > 1, "precondition: no other page is cached: " + cached.keySet());

        return new Kept(Rendered.shownPage(ui), cached);
    }

    /** A route square on the page shown whose route the database has. */
    private static LayoutDiagramComponent aBoundRouteSquare() throws Exception
    {
        return aRouteSquareWhere(route -> true);
    }

    /** A route square on the page shown whose route the database has and passes `which`. */
    private static LayoutDiagramComponent aRouteSquareWhere(Predicate<MarklinRoute> which)
        throws Exception
    {
        LayoutLabel found = squareWhere(Rendered.shownPage(ui), c -> c.isRoute() && c.getRoute() instanceof MarklinRoute
            && which.test((MarklinRoute) c.getRoute()));

        assertNotNull(found, "precondition: no route square on " + PAGE + " has its route, one that will do");

        return found.getComponent();
    }

    /** The label drawing this component on the page shown, or null. */
    private static LayoutLabel labelOf(LayoutDiagramComponent c)
    {
        return squareWhere(Rendered.shownPage(ui), each -> each == c);
    }

    /** The component drawn now where this one was. */
    private static LayoutDiagramComponent squareNow(LayoutDiagramComponent was)
    {
        LayoutLabel now = squareAt(Rendered.shownPage(ui), was.getX(), was.getY());

        return now == null ? null : now.getComponent();
    }

    private static String tipOf(LayoutDiagramComponent c) throws Exception
    {
        LayoutLabel label = labelOf(c);

        assertNotNull(label, "precondition: the square is not on the diagram shown");

        return Components.onTheEventThread(() -> label.getToolTipText());
    }

    /** What a claim asks of the diagram, given the locomotive synced. */
    private interface Check
    {
        void check(Locomotive train) throws Exception;
    }

    /**
     * Takes the plain track square at 4,1 (id 0x104) out of the page's file, as an edit elsewhere, and syncs a
     * locomotive, which reads the pages again; asks `out`, then puts the square back, syncs again and asks `back`.
     */
    private static void outAndBackElsewhere(Check out, Check back) throws Exception
    {
        outAndBackElsewhere(testTheDiagramIsKeptForWhatItDoesNotShow::syncTheLocomotive, out, back);
    }

    /** As {@link #outAndBackElsewhere(Check, Check)}, with `door` reading the pages again after the edit. */
    private static void outAndBackElsewhere(Check door, Check out, Check back) throws Exception
    {
        editedElsewhere(square -> "", door, out, back);
    }

    /** As {@link #outAndBackElsewhere(Check, Check, Check)}, the plain track at 0x104 made what `edit` makes of it. */
    private static void editedElsewhere(UnaryOperator<String> edit, Check door, Check out,
        Check back) throws Exception
    {
        final Path file = railway.sandbox.getFolder().toPath().resolve("config/gleisbilder/" + PAGE + ".cs2");
        final byte[] asItWas = Files.readAllBytes(file);
        final String text = new String(asItWas, StandardCharsets.UTF_8);
        final String eol = text.contains("\r\n") ? "\r\n" : "\n";
        final String square = "element\r\n .id=0x104\r\n .typ=gerade\r\n .artikel=-1\r\n".replace("\r\n", eol);

        assertTrue(text.contains(square), "precondition: " + PAGE + " has no plain track at 0x104");

        final Locomotive train = model.getLocByName(model.getLocList().get(0));

        try
        {
            Files.write(file, text.replace(square, edit.apply(square)).getBytes(StandardCharsets.UTF_8));

            door.check(train);

            out.check(train);
        }
        finally
        {
            Files.write(file, asItWas);

            syncTheLocomotive(train);
        }

        back.check(train);
    }

    /** Whether the page shown draws something on this square. */
    private static boolean drawsTheSquare(int x, int y)
    {
        return drawsTheSquare(Rendered.shownPage(ui), x, y);
    }

    /** Whether a panel or window draws something on this square of its page. */
    private static boolean drawsTheSquare(Container in, int x, int y)
    {
        return squareAt(in, x, y) != null;
    }

    /** Disarms a route made here, which writes it anew, and waits for the diagram it draws. */
    private static void disarm(MarklinRoute route) throws Exception
    {
        Narrowed.enableOrDisableRoute(ui.routeListPanel(), route.getName(), false);

        assertTrue(Components.waitFor(() -> model.getRoute(route.getName()) != route, 20000),
            "precondition: disarming did not write the route anew");

        Settle.theDiagram(ui);
    }

    /** Puts a route back as it was, locked or not and armed or not, and draws the page afresh. */
    private static void putBack(String name, boolean wasLocked, boolean wasEnabled) throws Exception
    {
        MarklinRoute now = (MarklinRoute) model.getRoute(name);

        if (now != null)
        {
            now.setLocked(wasLocked);

            if (now.isEnabled() != wasEnabled) edit(name, now.getRoute(), wasEnabled);
        }

        rebuildThePage();
    }

    /** The labels a route redraws when it runs. */
    @SuppressWarnings("unchecked")
    private static Set<LayoutLabel> tilesOf(MarklinRoute route) throws Exception
    {
        return (Set<LayoutLabel>) Reflect.get(MarklinRoute.class, route, "tiles");
    }

    /**
     * Sync from the main window reads a page changed elsewhere, and the autonomy setup then describes the pages read,
     * not the ones it was opened on: the edit would otherwise reach the diagram and not the graph trains are sent over.
     *
     * MUTATION: leave out `followIfReadAgain(before)` in `TrainControlUI.doSync`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testTheSetupFollowsThePagesSyncReadsAgain() throws Exception
    {
        final Check follows = train -> assertTrue(theSetupHoldsThePagesNow(), "after Sync the autonomy setup still"
            + " describes the pages it was opened on");

        outAndBackElsewhere(train -> pressSync(), follows, follows);
    }

    /**
     * Sync of one locomotive, which reads the pages again from a local folder too, leaves the setup describing a page
     * changed elsewhere.
     *
     * MUTATION: leave out `followIfReadAgain(before)` in `TrainControlUI.redrawRouteSquaresOrRebuild`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testTheSetupFollowsThePagesALocomotiveSyncReadsAgain() throws Exception
    {
        final Check follows = train -> assertTrue(theSetupHoldsThePagesNow(), "after Sync of a locomotive the autonomy"
            + " setup still describes the pages it was opened on");

        outAndBackElsewhere(follows, follows);
    }

    /**
     * Pages read again unchanged leave the setup and its configuration alone: following them resets the session and
     * reloads the configuration, which a route toggle or a locomotive's Sync does not ask for.
     *
     * MUTATION: in `TrainControlUI.followThePagesIfChanged`, follow without asking `thePagesChanged()`, and this fails.
     */
    @Test(timeOut = 180000)
    public void testPagesReadAgainUnchangedKeepTheSetup() throws Exception
    {
        final Object before = Components.onTheEventThread(ui::getAutonomySession);
        final String active = Components.onTheEventThread(ui::getActiveDiagramConfiguration);

        syncTheLocomotive(model.getLocByName(model.getLocList().get(0)));

        Components.settle();

        assertSame(Components.onTheEventThread(ui::getAutonomySession), before, "a Sync that read the pages"
            + " again unchanged replaced the autonomy setup");

        assertEquals(Components.onTheEventThread(ui::getActiveDiagramConfiguration), active,
            "a Sync that read the pages again unchanged changed the configuration loaded");
    }

    /**
     * Sync of one locomotive during a run, with a page changed elsewhere, asks nothing and leaves the running
     * configuration and its setup alone; the follow is owed, and made once the run is over.
     *
     * MUTATION: in `TrainControlUI.followThePagesIfChanged`, follow without asking `aRunHoldsTheSetup()`, and this
     * fails.
     */
    @Test(timeOut = 240000)
    public void testALocomotiveSyncDuringARunLeavesTheRunAlone() throws Exception
    {
        duringARun(testTheDiagramIsKeptForWhatItDoesNotShow::syncTheLocomotive, false);
    }

    /**
     * The same, with an editor on its way as the run ends: the follow stays owed while the editor is coming, so the
     * setup is not reset under it, and is made once the editor has gone.
     *
     * MUTATION: in `TrainControlUI.followThePagesIfChanged`, leave out `|| anEditorIsOpenOrOnItsWay()`, and this fails.
     */
    @Test(timeOut = 240000)
    public void testAFollowARunHeldBackWaitsForAnEditor() throws Exception
    {
        duringARun(testTheDiagramIsKeptForWhatItDoesNotShow::syncTheLocomotive, true);
    }

    /**
     * Disarming a route the station carries during a run, with a page changed elsewhere, asks nothing and leaves the
     * running configuration and its setup alone; the follow is owed, and made once the run is over.
     *
     * MUTATION: in `TrainControlUI.followThePagesIfChanged`, follow without asking `aRunHoldsTheSetup()`, and this
     * fails.
     */
    @Test(timeOut = 240000)
    public void testAStationRouteDisarmedDuringARunLeavesTheRunAlone() throws Exception
    {
        final MarklinRoute route = (MarklinRoute) model.getRoute(model.getRouteList().get(0));
        final boolean wasLocked = route.isLocked();
        final boolean wasEnabled = route.isEnabled();

        try
        {
            // As a route the station carries, whose write syncs
            route.setLocked(true);

            duringARun(train ->
            {
                Narrowed.enableOrDisableRoute(ui.routeListPanel(), route.getName(), false);

                assertTrue(Components.waitFor(() -> model.getRoute(route.getName()) != route, 30000),
                    "precondition: disarming did not write the route anew");

                // The write comes before the sync it owes; the edit drawn says that sync and its redraw have run
                assertTrue(Components.waitFor(() -> Rendered.shownPage(ui) != null && !drawsTheSquare(4, 1), 60000),
                    "precondition: the sync after disarming did not read the page edited elsewhere");

                Settle.theDiagram(ui);
            }, false);
        }
        finally
        {
            putBack(route.getName(), wasLocked, wasEnabled);
        }
    }

    /**
     * A page changed elsewhere, then `door` while the railway reads as running: nothing is asked, the configuration
     * and the setup stay; once the run is over the setup follows the pages, with the configuration still loaded.
     * `anEditor`: an editor is on its way as the run ends, and the follow waits for it to go.
     */
    private static void duringARun(Check door, boolean anEditor) throws Exception
    {
        final String active = Components.onTheEventThread(ui::getActiveDiagramConfiguration);
        final Object before = Components.onTheEventThread(ui::getAutonomySession);
        final Layout running = model.getAutoLayout();
        final String stops = I18n.t("autolayout.ui.confirmReloadJsonStopsRunningLocomotives");

        assertNotNull(active, "precondition: no configuration is loaded");

        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            outAndBackElsewhere(train ->
            {
                Reflect.set(Layout.class, running, "running", true);

                door.check(train);
            }, train ->
            {
                Components.settle();

                assertFalse(answering.asked().contains(stops), "a door during a run asked to stop the trains: "
                    + answering.asked());

                assertEquals(Components.onTheEventThread(ui::getActiveDiagramConfiguration), active,
                    "a door during a run unloaded the configuration running");

                assertSame(Components.onTheEventThread(ui::getAutonomySession), before,
                    "a door during a run replaced the autonomy setup under the running railway");

                Reflect.set(Layout.class, running, "running", false);

                if (anEditor) MainWindow.set(ui, "editorOnItsWay", true);

                // What the end of a run calls
                ui.updateVisiblePoints();

                if (anEditor)
                {
                    Components.settle();

                    assertSame(Components.onTheEventThread(ui::getAutonomySession), before,
                        "the follow the run held back reset the autonomy setup under an editor on its way");

                    // The editor does not come after all
                    MainWindow.set(ui, "editorOnItsWay", false);
                    ui.editorGone();
                }

                assertTrue(Components.waitFor(testTheDiagramIsKeptForWhatItDoesNotShow::theSetupHoldsThePagesNow,
                    20000), "once the run was over the autonomy setup still described the pages from before the edit");

                assertEquals(Components.onTheEventThread(ui::getActiveDiagramConfiguration), active,
                    "following the pages once the run was over unloaded the configuration");
            }, train -> { });
        }
        finally
        {
            Reflect.set(Layout.class, running, "running", false);
            MainWindow.set(ui, "editorOnItsWay", false);
        }
    }

    /** Sync from the main window, whose failure after the pages (the stand-in has no routes) is closed. */
    private static void pressSync() throws Exception
    {
        try (Answering answering = Answering.start(message -> Answering.pressAt(1)))
        {
            SwingUtilities.invokeLater(() -> ui.doSync(ui));

            assertTrue(answering.awaitAsked(1, 60000), "Sync said nothing");

            Settle.theDiagram(ui);
        }
    }

    /** Whether the autonomy setup's pages are the objects the model holds now. */
    private static boolean theSetupHoldsThePagesNow()
    {
        return Components.onTheEventThread(() ->
        {
            AutonomySession now = ui.getAutonomySession();

            return now != null && !now.getPages().isEmpty()
                && now.getPages().stream().allMatch(page -> page == model.getLayout(page.getName()));
        });
    }

    /** Sync in Locomotive Settings, waited out with the diagram it draws. */
    private static void syncTheLocomotive(Locomotive train) throws Exception
    {
        final CountDownLatch done = new CountDownLatch(1);

        ui.syncLocomotiveFrom(train, null, done::countDown);

        assertTrue(done.await(60, TimeUnit.SECONDS), "Sync of " + train.getName() + " did not finish");

        Settle.theDiagram(ui);
    }

    /** A named, captioned station of the page shown with one train standing at it. */
    private static TileKey aTrainStandingAlone() throws Exception
    {
        final Container page = Rendered.shownPage(ui);

        for (TileKey square : session.getGraph().getTiles().keySet())
        {
            if (ui.stationCaptions().getAutonomyOccupantsForTile(square).size() != 1
                || session.getStore().getPointName(square) == null)
            {
                continue;
            }

            if (!captionIn(page, square).trim().isEmpty()) return square;
        }

        throw new AssertionError("precondition: no train stands alone at a named, captioned station on " + PAGE);
    }

    /** What the station's captions inside this window or panel say, together. */
    private static String captionIn(Container inside, TileKey square) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            StringBuilder said = new StringBuilder();

            for (JLabel label : ui.getLayoutStations(square))
            {
                if (SwingUtilities.isDescendingFrom(label, inside)) said.append(label.getText()).append(' ');
            }

            return said.toString();
        });
    }

    /** Draws the page shown afresh and waits for it. */
    private static void rebuildThePage() throws Exception
    {
        Components.run(ui::repaintLayout);

        Settle.theDiagram(ui);
    }

    /** The drawing of a page kept in the page cache at the size shown, or null. */
    private static JPanel cached(String page)
    {
        return Rendered.cachedPages(ui).get(page + " " + MainWindow.<JComboBox<?>>part(ui, "SizeList").getSelectedItem());
    }
}
