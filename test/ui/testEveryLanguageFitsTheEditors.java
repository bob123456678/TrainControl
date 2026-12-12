package ui;

import java.util.List;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.automation.Layout;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.layout.LayoutPopupWindow;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.route.RouteEditorWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.gui.locomotive.LocomotiveSelector;
import org.traincontrol.gui.locomotive.UsageChart;
import org.traincontrol.util.I18n;
import support.AskingWindows;
import support.Components;
import support.FrozenEditor;
import support.LanguageFit;
import support.Reflect;
import support.SettingsWindow;

/**
 * `testEveryLanguageFits` for the editors and the other windows the menus open, on the frozen railway: the track editor
 * and the autonomy editor (palette, side panel and its tabs), the route editor, the page's own window, the locomotive
 * selector and the usage chart.  Each is built in each language at the size it opens at and measured by
 * `support.LanguageFit`.
 *
 * MUTATION: give a button of the window a claim opens a fixed preferred width of 20 pixels, and that claim fails in every
 * language.
 */
public class testEveryLanguageFitsTheEditors
{
    private static final String PAGE = "1 - Main";

    private static final LanguageFit.Ledger LEDGER = new LanguageFit.Ledger();

    private static LanguageFit.Railway railway;

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        railway = LanguageFit.Railway.open("live-snapshot");
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
        if (railway != null) railway.close(LEDGER, "editors");
    }

    /** The track editor fits in every language. */
    @Test(timeOut = 240000)
    public void testTheTrackEditorFitsInEveryLanguage() throws Exception
    {
        LanguageFit.assertNothingClipped("track-editor", LanguageFit.everyLanguage(language ->
            LanguageFit.measureBuilt(LEDGER, "track-editor", language, () ->
            {
                LayoutEditor built = new LayoutEditor(railway.model.getLayout(PAGE), 30, railway.ui, 0);

                built.render();

                return built;
            }, 15, FrozenEditor::dispose)));
    }

    /** The autonomy editor, its side panel on every tab, fits in every language. */
    @Test(timeOut = 240000)
    public void testTheAutonomyEditorFitsInEveryLanguage() throws Exception
    {
        LanguageFit.assertNothingClipped("autonomy-editor", LanguageFit.everyLanguage(language ->
        {
            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                return LanguageFit.measureNow(LEDGER, "autonomy-editor", language, editor, 30);
            }
            finally
            {
                FrozenEditor.dispose(editor);
            }
        }));
    }

    /**
     * Exclude Page in a font a quarter larger than Segoe UI, as a machine without Segoe UI draws it wider: the sidebar
     * widens to it (FR-279: Linux cut it in German at the sidebar's fixed 150 px).
     *
     * MUTATION: give the sidebar its fixed `SIDEBAR_WIDTH` again, and German fails.
     */
    @Test(timeOut = 240000)
    public void testExcludePageFitsAWiderFont() throws Exception
    {
        LanguageFit.assertNothingClipped("exclude-page", LanguageFit.everyLanguage(language ->
        {
            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                return Components.onTheEventThread(() ->
                {
                    javax.swing.JCheckBox box = ((org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel)
                        Reflect.get(LayoutEditor.class, editor, "autonomyPanel")).getExcludePage();
                    java.awt.Font was = box.getFont();

                    box.setFont(new java.awt.Font(java.awt.Font.DIALOG, was.getStyle(), Math.round(was.getSize() * 1.25f)));
                    editor.validate();

                    assertTrue(box.isShowing() && box.getWidth() > 0, "Exclude Page is not laid out, so nothing was measured");

                    return LanguageFit.clips(box) ? java.util.Collections.singletonList("\"" + box.getText()
                        + "\" in a wider font needs " + LanguageFit.requiredWidth(box, box.getText()) + " px, has "
                        + box.getWidth()) : java.util.Collections.<String>emptyList();
                });
            }
            finally
            {
                FrozenEditor.dispose(editor);
            }
        }));
    }

    /**
     * The sidebar is as wide in Track Diagram as in Autonomy Setup with Page Settings in a font a quarter larger than
     * Segoe UI, so a mode switch never moves the diagram (FR-279: German on Linux, 150 px against 164).
     *
     * MUTATION: leave `pageSettingsRulers` out of the sidebar's width, and German fails.
     */
    @Test(timeOut = 240000)
    public void testTheSidebarKeepsItsWidthAcrossModes() throws Exception
    {
        LanguageFit.assertNothingClipped("sidebar-modes", LanguageFit.everyLanguage(language ->
        {
            LayoutEditor track = Components.onTheEventThread(() ->
            {
                LayoutEditor built = new LayoutEditor(railway.model.getLayout(PAGE), 30, railway.ui, 0);

                built.render();
                return built;
            });
            int trackWide, autonomyWide;

            try
            {
                Components.settle();
                trackWide = sidebarInAWiderFont(track);
            }
            finally
            {
                FrozenEditor.dispose(track);
            }

            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                autonomyWide = sidebarInAWiderFont(editor);
            }
            finally
            {
                FrozenEditor.dispose(editor);
            }

            return trackWide == autonomyWide ? java.util.Collections.<String>emptyList()
                : java.util.Collections.singletonList("the sidebar is " + trackWide + " px in Track Diagram, "
                    + autonomyWide + " px in Autonomy Setup");
        }));
    }

    /** The sidebar's width once Page Settings, shown and measured, has the wider Dialog font. */
    private static int sidebarInAWiderFont(LayoutEditor editor) throws Exception
    {
        return Components.onTheEventThread(() ->
        {
            List<java.awt.Component> settings = new java.util.ArrayList<>(java.util.Arrays.asList(
                (javax.swing.JComponent[]) Reflect.get(LayoutEditor.class, editor, "pageSettingsRulers")));

            settings.addAll(java.util.Arrays.asList(
                ((java.awt.Container) Reflect.get(LayoutEditor.class, editor, "pageSettings")).getComponents()));

            for (java.awt.Component c : settings)
                c.setFont(new java.awt.Font(java.awt.Font.DIALOG, c.getFont().getStyle(), Math.round(c.getFont().getSize() * 1.25f)));

            java.awt.Component sidebar = (java.awt.Component) Reflect.get(LayoutEditor.class, editor, "sidebar");

            sidebar.invalidate();
            editor.validate();
            assertTrue(sidebar.getWidth() > 0, "the sidebar is not laid out, so nothing was measured");
            return sidebar.getWidth();
        });
    }

    /** The route editor on one of the railway's routes fits in every language. */
    @Test(timeOut = 240000)
    public void testTheRouteEditorFitsInEveryLanguage() throws Exception
    {
        List<String> routes = railway.model.getRouteList();

        assertFalse(routes.isEmpty(), "precondition: the railway has no route to open");

        String name = routes.get(0);

        LanguageFit.assertNothingClipped("route-editor", LanguageFit.everyLanguage(language ->
            LanguageFit.measureBuilt(LEDGER, "route-editor", language, () -> shown(new RouteEditorWindow(railway.ui, name,
                railway.model.getRoute(name))), 15, LanguageFit::dispose)));
    }

    /**
     * The page's own window at the Layout tab's Small size fits in every language.  Built as `showLayoutPopup` builds
     * it (drawn, its captions written, then shown): the Small button looks its size up by its English name, which a
     * language changed after start-up misses.
     */
    @Test(timeOut = 240000)
    public void testThePageWindowFitsInEveryLanguage() throws Exception
    {
        @SuppressWarnings("unchecked")
        int small = ((Map<String, Integer>) Reflect.get(TrainControlUI.class, railway.ui, "layoutSizes"))
            .get(I18n.t("layout.ui.small"));

        LanguageFit.assertNothingClipped("page-window", LanguageFit.everyLanguage(language ->
            LanguageFit.measureBuilt(LEDGER, "page-window", language, () ->
            {
                LayoutPopupWindow built = new LayoutPopupWindow(railway.model.getLayout(PAGE), small, railway.ui);

                built.render();
                railway.ui.updateVisiblePoints();
                built.setVisible(true);

                return built;
            }, 0, AskingWindows::closeThePage)));
    }

    /** The locomotive selector and the usage chart fit in every language. */
    @Test(timeOut = 240000)
    public void testTheSelectorAndTheUsageChartFitInEveryLanguage() throws Exception
    {
        LanguageFit.assertNothingClipped("selector-and-chart", LanguageFit.everyLanguage(language ->
        {
            List<String> found = LanguageFit.measureBuilt(LEDGER, "selector", language, () ->
            {
                LocomotiveSelector built = shown(new LocomotiveSelector(railway.model, railway.ui));

                built.updateScrollArea();

                return built;
            }, 5, LanguageFit::dispose);

            found.addAll(LanguageFit.measureBuilt(LEDGER, "usage-chart", language, () -> shown(new UsageChart(railway.ui)), 5,
                LanguageFit::dispose));

            return found;
        }));
    }

    /**
     * The main window over the railway, a locomotive on show, fits on every tab, in the language it opened in: a window
     * keeps the text it was built with.
     *
     * MUTATION: have `renderActiveLoc` set `ActiveLocLabel` to the locomotive's name four times over, and this fails.
     */
    @Test(timeOut = 240000)
    public void testTheMainWindowWithALocomotiveFits() throws Exception
    {
        SettingsWindow.showOnKeyA(railway.ui, railway.model.getLocomotives().get(0));

        String language = I18n.getLocale().getLanguage().isEmpty() ? "en" : I18n.getLocale().getLanguage();

        // The Autonomy tab's cards fill their paths from a search off the event thread, each queuing work on the other
        for (int turn = 0; turn < 4; turn++)
        {
            Components.drain(1);
            railway.ui.autonomyRenderer().submit(() -> { }).get();
        }

        // The warnings line is built when the checks last ran, in the language then spoken: the claims before this one
        // left the last of them in it.  Rebuilt here, so the window is measured and drawn with its own language's text.
        Components.onTheEventThread(() ->
        {
            railway.ui.autonomyLifecycle().refreshAutonomyFindings();
            return null;
        });
        JLabel line = (JLabel) Reflect.get(org.traincontrol.gui.autonomy.AutonomyOverlayToggle.class,
            railway.ui.autonomyOverlayToggle(), "findings");

        assertTrue(line.getText().contains(I18n.f("autosetup.ui.countOnThisPage", 5)), "the warnings line reads \""
            + line.getText() + "\", not in " + language);

        LanguageFit.assertNothingClipped("main-window", java.util.Collections.singletonMap(language,
            LanguageFit.measureNow(LEDGER, "main-window", language, railway.ui, 30)));
    }

    /**
     * The Autonomy tab's locomotive cards fit each line they can show, with the mark it can carry, in every language
     * (OB-559): the main window at its least size, six trains three to a row, and seven, which bring a scroll bar.
     * `core.testMessageBundles.testALocomotiveCardsLineFitsTheCard` caps the same texts by length.
     *
     * MUTATION: put back the English "Locomotive is not placed on the track diagram.", and this fails in English.
     */
    @Test(timeOut = 240000)
    public void testTheLocomotiveCardsFitInEveryLanguage() throws Exception
    {
        Layout layout = railway.model.getAutoLayoutIfLoaded();
        List<Locomotive> was = new java.util.ArrayList<>(layout.getLocomotivesToRun());
        java.awt.Rectangle bounds = Components.onTheEventThread(() -> railway.ui.getBounds());
        JScrollPane scroll = (JScrollPane) Reflect.get(TrainControlUI.class, railway.ui, "autoLocScroll");
        Map<JTabbedPane, Integer> tabs = Components.onTheEventThread(() ->
        {
            Map<JTabbedPane, Integer> out = new java.util.HashMap<>();

            for (java.awt.Container c = scroll; c != null; c = c.getParent())
            {
                if (c instanceof JTabbedPane) out.put((JTabbedPane) c, ((JTabbedPane) c).getSelectedIndex());
            }

            return out;
        });

        try
        {
            Components.select(scroll);

            for (int trains : new int[] {6, 7})
            {
                List<Locomotive> run = new java.util.ArrayList<>(was);

                for (Locomotive more : railway.model.getLocomotives())
                {
                    if (run.size() < trains && !run.contains(more)) run.add(more);
                }

                layout.setLocomotivesToRun(run);

                LanguageFit.assertNothingClipped("locomotive-cards-" + trains, LanguageFit.everyLanguage(language ->
                    cardLinesCut(scroll, trains)));
            }
        }
        finally
        {
            layout.setLocomotivesToRun(was);

            Components.onTheEventThread(() ->
            {
                railway.ui.setBounds(bounds);
                tabs.forEach(JTabbedPane::setSelectedIndex);

                return null;
            });

            railway.ui.repaintAutoLocListFull();
            Components.settle();
        }
    }

    /** Each line a card can show, with the widest mark it can carry, against the card's room, the tab's own cards. */
    private static List<String> cardLinesCut(JScrollPane scroll, int trains) throws Exception
    {
        JPanel panel = (JPanel) Reflect.get(TrainControlUI.class, railway.ui, "autoLocPanel");

        railway.ui.repaintAutoLocListFull();

        assertTrue(Components.waitFor(() -> Components.all(panel, AutonomyLocomotiveStatus.class, c -> true).size()
            == trains, 10000), "precondition: the Autonomy tab did not show " + trains + " cards");

        Components.settle();

        return Components.onTheEventThread(() ->
        {
            railway.ui.setSize(railway.ui.getMinimumSize());
            railway.ui.validate();

            List<AutonomyLocomotiveStatus> cards = Components.all(panel, AutonomyLocomotiveStatus.class, c -> true);
            AutonomyLocomotiveStatus card = cards.get(0);

            assertEquals(cards.stream().filter(c -> c.getY() == card.getY()).count(), 3L,
                "precondition: the cards are not three to a row");
            assertTrue(trains < 7 || scroll.getVerticalScrollBar().isVisible(),
                "precondition: seven cards at the window's least size bring no scroll bar");

            JLabel line = (JLabel) Reflect.get(AutonomyLocomotiveStatus.class, card, "locDest");
            java.lang.reflect.Method mark = Reflect.method(AutonomyLocomotiveStatus.class, "markFor", boolean.class,
                boolean.class);
            List<String> found = new java.util.ArrayList<>();

            // Each key with the marks it can carry: the house where the train stands at its home, the (i) with a reason
            for (Object[] each : new Object[][] {{"autolayout.ui.locNotOnGraph", false, false},
                {"autolayout.ui.noActivePath", true, false}, {"autolayout.ui.doubleClickExecute", true, false},
                {"autolayout.ui.noAvailPaths", true, true}})
            {
                line.setText(I18n.t((String) each[0]));
                line.setIcon((Icon) mark.invoke(null, each[1], each[2]));
                card.validate();

                int room = card.getWidth() - card.getInsets().right - line.getX();
                int needs = LanguageFit.requiredWidth(line, line.getText());

                if (needs > room + LanguageFit.SLACK) found.add(trains + " cards: " + each[0] + " needs " + needs
                    + " px, has " + room + " px in a " + card.getWidth() + " px card: \"" + line.getText() + "\"");
            }

            return found;
        });
    }

    /** A window the caller shows, shown. */
    private static <T extends java.awt.Window> T shown(T window)
    {
        window.setVisible(true);

        return window;
    }
}
