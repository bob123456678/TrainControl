package ui;

import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.swing.JPopupMenu;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import org.traincontrol.gui.locomotive.LocomotiveSettingsWindow;
import org.traincontrol.gui.TrainControlUI;
import org.traincontrol.gui.autonomyeditor.StationSettingsWindow;
import org.traincontrol.gui.layouteditor.LayoutEditor;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.util.I18n;
import support.AskingWindows;
import support.Components;
import support.FrozenEditor;
import support.LanguageFit;
import support.Reflect;
import support.SettingsWindow;
import support.StationDoors;

/**
 * `testEveryLanguageFits` for the two settings windows, filled from the frozen railway: Locomotive Settings on every tab
 * for a locomotive with functions and a multi-unit (and Add Locomotive), and Station Settings on both tabs with a train
 * on the station.  Each is built in each language at the size it opens at and measured by `support.LanguageFit`.
 *
 * MUTATION: give Done Editing in `StationWindowBase` a fixed preferred width of 20 pixels, and the Station Settings claim
 * fails in every language.
 */
public class testEveryLanguageFitsTheSettingsWindows
{
    private static final String PAGE = "1 - Main";
    private static final String TRAIN = "Fit train";
    private static final String MEMBER = "Fit member";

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
        try
        {
            SettingsWindow.closeIfOpen();

            for (String name : new String[] {TRAIN, MEMBER}) if (railway.model != null && railway.model.getLocByName(name) != null) railway.model.deleteLoc(name);
        }
        finally
        {
            if (railway != null) railway.close(LEDGER, "settings");
        }
    }

    /**
     * Locomotive Settings, every tab, and Add Locomotive fit in every language; the Functions table's headings and a
     * row's right-click menu are measured too, with the Danish Preset heading and In Preset item named.
     *
     * MUTATION: give the Functions table's Preset column a fixed width of 30 pixels, and this fails in every language.
     */
    @Test(timeOut = 240000)
    public void testLocomotiveSettingsFitsInEveryLanguage() throws Exception
    {
        MarklinLocomotive train = aMultiUnitWithFunctions();
        List<String> unseen = new ArrayList<>();

        Map<String, List<String>> clipped = LanguageFit.everyLanguage(language ->
        {
            assertTrue(SettingsWindow.open(railway.ui, train, LocomotiveSettingsWindow.Tab.LOCOMOTIVE, null), "the window did not open");

            LocomotiveSettingsWindow window = SettingsWindow.awaited();

            assertNotNull(window, "Locomotive Settings is not on screen");
            functionIconsLoaded();

            List<String> found = LanguageFit.measureNow(LEDGER, "loc-settings", language, window, 30);
            List<String> menu = Components.onTheEventThread(() -> LanguageFit.popupMenu(rowMenu(window),
                "of a function row", LanguageFit.menuCeiling(window), found));

            if ("da".equals(language))
            {
                if (!LEDGER.saw("loc-settings", language, I18n.t("loc.ui.settingsColumnPreset"))) unseen.add("da Preset heading");
                if (!menu.contains(I18n.t("loc.ui.settingsMenuInPreset"))) unseen.add("da In Preset item");
            }

            SettingsWindow.closeIfOpen();

            Components.press((javax.swing.AbstractButton) Reflect.get(TrainControlUI.class, railway.ui, "addLocomotiveMenuItem"));

            LocomotiveSettingsWindow adding = SettingsWindow.awaited();

            assertNotNull(adding, "Add Locomotive opened no window");

            found.addAll(LanguageFit.measureNow(LEDGER, "add-locomotive", language, adding, 5));

            SettingsWindow.closeIfOpen();

            return found;
        });

        assertTrue(unseen.isEmpty(), "named labels were never measured: " + unseen);

        LanguageFit.assertNothingClipped("loc-settings", clipped);
    }

    /**
     * Station Settings, its settings tab with the station row table and its train tab with a train on the station, fits
     * in every language, Advanced open with Allowed trains' row and with its grid per side; the German row headings,
     * the German and Polish Arrived, the Polish Presets and in every language Per side... and Run through are named.
     * Every pencil's X shows, a gap clear of its pencil and inside the window as it opens, its narrowest (FR-263).  No
     * drop-down is wider than its longest choice, and each pencil sits right after its setting (OB-555).
     *
     * MUTATION: see the class; for the X, take the gap out of `StationSettingsForm.withReset`; for the lists, give the
     * May depart lists `fill = HORIZONTAL` again in `fillDepart`; for the pencils, put a guard's pencil in the row's last
     * column again in `guardRow`; and this fails.
     */
    @Test(timeOut = 240000)
    public void testStationSettingsFitsInEveryLanguage() throws Exception
    {
        List<String> unseen = new ArrayList<>();
        List<String> crowded = new ArrayList<>();
        List<String> loose = new ArrayList<>();

        Map<String, List<String>> clipped = LanguageFit.everyLanguage(language ->
        {
            FrozenEditor.putBack(railway.ui, railway.session, railway.asOpened);

            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                TileKey station = aStationWithATrain();

                // A priority, so the Advanced heading wears its * (FR-226)
                Components.onTheEventThread(() ->
                {
                    railway.session.stations().setPointProperty(station, "priority", 5);
                    awayFromTheDefaults(station);
                    return null;
                });

                StationSettingsWindow window = StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)),
                    station);

                List<String> found = LanguageFit.measureNow(LEDGER, "station-settings", language, window, 20);

                // Advanced open, Allowed trains' row with Different per side, then ticked: its rows per side under each
                // heading, which never widen the form (FR-263)
                Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });
                found.addAll(LanguageFit.measureNow(LEDGER, "station-settings", language, window, 20));
                crowded.addAll(Components.onTheEventThread(() -> xsClear(window, language + " with the row")));
                loose.addAll(Components.onTheEventThread(() -> looseFits(window, language + " with the row")));
                StationDoors.press(window, "station.whichPerSide");
                found.addAll(LanguageFit.measureNow(LEDGER, "station-settings", language, window, 20));
                crowded.addAll(Components.onTheEventThread(() -> xsClear(window, language + " set per side")));
                loose.addAll(Components.onTheEventThread(() -> looseFits(window, language + " set per side")));
                crowded.addAll(Components.onTheEventThread(() ->
                {
                    java.awt.Component form = Components.named(window, "station.form", java.awt.Component.class);

                    return form.getPreferredSize().width > form.getWidth() ? Collections.singletonList(language
                        + ": the rows per side widen the form to " + form.getPreferredSize().width + " from " + form.getWidth())
                        : Collections.<String>emptyList();
                }));

                List<String> named = new ArrayList<>();

                if (!LEDGER.saw("station-settings", language, I18n.t("autosetup.ui.stationSectionAdvanced") + " *"))
                {
                    unseen.add(language + " the starred Advanced heading");
                }

                if ("de".equals(language))
                {
                    for (String key : new String[] {"autosetup.ui.stationRowSentHere", "autosetup.ui.stationRowSentThrough",
                        "autosetup.ui.stationRowSentFrom"}) named.add(key);
                }

                if ("de".equals(language) || "pl".equals(language)) named.add("autosetup.ui.trainArrived");

                for (String key : new String[] {"autosetup.ui.stationWhichPerSide", "autosetup.ui.stationWhichSetPerSide"}) named.add(key);
                if ("pl".equals(language)) named.add("autosetup.ui.stationPresets");

                for (String key : named)
                {
                    if (!LEDGER.saw("station-settings", language, I18n.t(key))) unseen.add(language + " " + key);
                }

                StationDoors.close(window);

                return found;
            }
            finally
            {
                FrozenEditor.dispose(editor);
            }
        });

        assertTrue(unseen.isEmpty(), "named labels were never measured: " + unseen);
        assertTrue(crowded.isEmpty(), "an X crowds its pencil or is cut off: " + crowded);
        assertTrue(loose.isEmpty(), "a list is wider than its choices or a pencil stands away from its setting: " + loose);

        LanguageFit.assertNothingClipped("station-settings", clipped);
    }

    /**
     * Station Settings dragged to its smallest height keeps the track diagram's picture whole in every language, its
     * bottom border and the station's arrows inside the window (French and English are the tallest).
     *
     * MUTATION: build `right` in `StationSettingsWindow`'s constructor as a plain `JPanel` again, and this fails.
     */
    @Test(timeOut = 180000)
    public void testStationSettingsKeepsItsPictureWholeAtItsSmallest() throws Exception
    {
        Map<String, List<String>> cut = LanguageFit.everyLanguage(language ->
        {
            FrozenEditor.putBack(railway.ui, railway.session, railway.asOpened);

            LayoutEditor editor = FrozenEditor.editorOn(railway.model, railway.ui, railway.session, PAGE);

            try
            {
                StationSettingsWindow window = StationDoors.open(Components.onTheEventThread(() -> AutonomyEditorPanel.of(editor)),
                    aStationWithATrain());
                List<String> said = new ArrayList<>();

                said.addAll(cutAtTheSmallest(window, language + " as opened"));
                // Advanced open, the window opens taller than its smallest, so the drag shrinks it
                Components.onTheEventThread(() -> { window.openAdvancedForTest(); return null; });
                said.addAll(cutAtTheSmallest(window, language + " with Advanced open"));

                StationDoors.close(window);

                return said;
            }
            finally
            {
                FrozenEditor.dispose(editor);
            }
        });

        assertEquals(LanguageFit.total(cut), 0, LanguageFit.report(cut).toString());
    }

    /** The window dragged to its smallest height: the picture's box cut, if it is, and how. */
    private static List<String> cutAtTheSmallest(StationSettingsWindow window, String state)
    {
        return Components.onTheEventThread(() ->
        {
            int opened = window.getHeight();

            window.setSize(window.getWidth(), window.getMinimumSize().height);
            window.validate();

            javax.swing.JComponent box = Components.named(window, "station.picture.ways", javax.swing.JComponent.class);
            java.awt.Rectangle seen = box.getVisibleRect();

            if (window.getHeight() != window.getMinimumSize().height)
            {
                return Collections.singletonList(state + ": precondition: " + window.getHeight() + " px high, not its smallest "
                    + window.getMinimumSize().height);
            }

            return seen.height < box.getHeight() || seen.width < box.getWidth() ? Collections.singletonList(state + ": at "
                + window.getHeight() + " px high (opened at " + opened + ") the picture shows " + seen.width + "x"
                + seen.height + " of its " + box.getWidth() + "x" + box.getHeight()) : Collections.<String>emptyList();
        });
    }

    /** Both guards, Closed while occupied and a blacklist of the shortest name set, so every pencil's X shows. */
    private static void awayFromTheDefaults(TileKey station)
    {
        List<TileKey> signals = new ArrayList<>();

        for (Map.Entry<TileKey, org.traincontrol.base.LayoutDiagramComponent> each : railway.session.getGraph().getTiles().entrySet())
        {
            if (each.getValue() != null && each.getValue().isSignal()) signals.add(each.getKey());
        }

        TileKey other = railway.session.getStore().getNamedTiles().stream()
            .filter(each -> !each.equals(station) && railway.session.getStore().isStation(each)).findFirst().get();

        railway.session.guards().setProtectingSignals(station, signals.subList(0, 1));
        railway.session.guards().setEntrySignals(station, signals.subList(1, 2));
        railway.session.getStore().setBlockingPoints(station, java.util.Collections.singletonList(other));
        railway.session.stations().setWhichTrains(station, org.traincontrol.automationui.AutonomySession.WhichTrains.BLACKLIST,
            java.util.Collections.singletonList(railway.model.getLocList().stream()
                .min(java.util.Comparator.comparingInt(String::length)).get()));
    }

    /** What is wrong with the Xs showing: fewer than four, one within 8 pixels of its pencil, or one cut off. */
    private static List<String> xsClear(StationSettingsWindow window, String where)
    {
        List<String> out = new ArrayList<>();
        java.awt.Container root = window.getContentPane();
        List<javax.swing.AbstractButton> xs = new ArrayList<>();

        everyX(root, xs);

        for (javax.swing.AbstractButton x : xs)
        {
            String name = x.getName();
            String pencilName = name.endsWith(".reset") ? name.replace(".reset", ".choose")
                : name.replace("GuardReset", "GuardChange").replace("Reset", "Choose");
            java.awt.Component pencil = Components.named(root, pencilName, java.awt.Component.class);

            // The line set per side has no pencil: its X keeps the gap after the line's words
            if (pencil == null) pencil = Components.named(root, name.replace("Reset", ""), java.awt.Component.class);
            java.awt.Rectangle at = javax.swing.SwingUtilities.convertRectangle(x.getParent(), x.getBounds(), root);
            java.awt.Rectangle pencilAt = javax.swing.SwingUtilities.convertRectangle(pencil.getParent(), pencil.getBounds(), root);
            int gap = at.x - (pencilAt.x + pencilAt.width);

            if (gap < 8 || at.y >= pencilAt.y + pencilAt.height || pencilAt.y >= at.y + at.height)
            {
                out.add(where + ": " + name + " is " + gap + " px after its pencil, at " + at + " beside " + pencilAt);
            }

            if (at.x + at.width > root.getWidth() || at.width < x.getPreferredSize().width)
            {
                out.add(where + ": " + name + " is cut off at " + at + " in a window " + root.getWidth() + " wide");
            }
        }

        if (xs.size() < 4) out.add(where + ": only " + xs.size() + " Xs show");

        return out;
    }

    /** What sits loose: a list wider than its longest choice, or a pencil not within 8 pixels after its setting. */
    private static List<String> looseFits(StationSettingsWindow window, String where)
    {
        List<String> out = new ArrayList<>();
        java.awt.Container root = window.getContentPane();

        for (javax.swing.JComboBox<?> list : Components.all(root, javax.swing.JComboBox.class, java.awt.Component::isShowing))
        {
            if (list.getWidth() > list.getPreferredSize().width)
            {
                out.add(where + ": " + list.getName() + " is " + list.getWidth() + " px wide for " + list.getPreferredSize().width);
            }
        }

        List<javax.swing.AbstractButton> pencils = Components.all(root, javax.swing.AbstractButton.class, each ->
            each.isShowing() && each.getName() != null && each.getName().matches("station\\..*(Change|Choose|\\.choose)"));

        for (javax.swing.AbstractButton pencil : pencils)
        {
            String name = pencil.getName();
            String settingName = "station.whichChoose".equals(name) ? "station.whichWhite"
                : name.replaceAll("(Change|Choose|\\.choose)$", "");
            java.awt.Component setting = Components.named(root, settingName, java.awt.Component.class);
            java.awt.Rectangle at = javax.swing.SwingUtilities.convertRectangle(pencil.getParent(), pencil.getBounds(), root);
            java.awt.Rectangle settingAt = javax.swing.SwingUtilities.convertRectangle(setting.getParent(), setting.getBounds(), root);
            // Where the setting's own words or choice end, not the room it is stretched across
            int gap = at.x - (settingAt.x + Math.min(settingAt.width, setting.getPreferredSize().width));

            if (gap < 0 || gap > 8 || at.y >= settingAt.y + settingAt.height || settingAt.y >= at.y + at.height)
            {
                out.add(where + ": " + name + " is " + gap + " px after " + settingName + ", at " + at + " beside " + settingAt);
            }
        }

        if (pencils.size() < 3) out.add(where + ": only " + pencils.size() + " pencils show");

        return out;
    }

    private static void everyX(java.awt.Container in, List<javax.swing.AbstractButton> into)
    {
        for (java.awt.Component each : in.getComponents())
        {
            String name = each.getName();

            if (each instanceof javax.swing.AbstractButton && each.isShowing() && name != null
                && (name.endsWith("Reset") || name.endsWith(".reset"))) into.add((javax.swing.AbstractButton) each);
            if (each instanceof java.awt.Container) everyX((java.awt.Container) each, into);
        }
    }

    /** A locomotive with named functions, made the head of a multi-unit through its own Multi-Unit tab. */
    private static MarklinLocomotive aMultiUnitWithFunctions() throws Exception
    {
        for (String name : new String[] {TRAIN, MEMBER}) if (railway.model.getLocByName(name) != null) railway.model.deleteLoc(name);

        MarklinLocomotive train = railway.model.newMFXLocomotive(TRAIN, 3611);

        railway.model.newMFXLocomotive(MEMBER, 3612);

        for (int f = 0; f < 6; f++) train.setFunctionType(f, f + 1, 0);

        SettingsWindow.power(railway.ui, railway.model, false);

        assertTrue(SettingsWindow.open(railway.ui, train, LocomotiveSettingsWindow.Tab.MULTI_UNIT, null), "the window did not open");
        assertNotNull(SettingsWindow.awaited(), "the window is not on screen");

        SettingsWindow.tickMember(MEMBER);
        SettingsWindow.press(SettingsWindow.save());

        assertTrue(Components.waitFor(() -> train.getLinkedLocomotiveNames().containsKey(MEMBER), 8000),
            "precondition: Save did not make " + MEMBER + " a member");

        SettingsWindow.closeIfOpen();

        return train;
    }

    /**
     * Waits for the Functions tab's icons, so its picture shows the tab as it stands once loaded: they come one by one
     * from one loader thread, in order, so a task queued now runs after them, and their hand-over follows it.
     */
    private static void functionIconsLoaded() throws Exception
    {
        ((java.util.concurrent.ExecutorService) Reflect.get(Class.forName("org.traincontrol.gui.locomotive.LocomotiveFunctionsTab"),
            null, "ICON_LOADER")).submit(() -> { }).get(20, java.util.concurrent.TimeUnit.SECONDS);
        Components.settle();
    }

    /** The Functions table's right-click menu for its first row, as a right-click builds it. */
    private static JPopupMenu rowMenu(LocomotiveSettingsWindow window) throws Exception
    {
        Class<?> tab = Class.forName("org.traincontrol.gui.locomotive.LocomotiveFunctionsTab");
        Object functions = Components.find(window.getContentPane(), java.awt.Component.class, tab::isInstance);

        assertNotNull(functions, "Locomotive Settings has no Functions tab");

        List<?> rows = (List<?>) Reflect.method(tab, "everyRow").invoke(functions);

        assertFalse(rows.isEmpty(), "precondition: the Functions table has no rows");

        Class<?> row = Class.forName("org.traincontrol.gui.locomotive.LocomotiveFunctionsTab$Row");

        return (JPopupMenu) Reflect.method(tab, "rowMenu", row).invoke(functions, rows.get(0));
    }

    /** A station on the page with the setup's own train standing on it. */
    private static TileKey aStationWithATrain()
    {
        return railway.session.lengths().trainsWhereTheyStand().keySet().stream()
            .filter(square -> PAGE.equals(square.getPage()) && railway.session.getStore().isStation(square)
                && railway.session.lengths().trainsWhereTheyStand().get(square).equals(railway.session.trains().getLocomotiveNameAt(square)))
            .findFirst().orElseThrow(() -> new AssertionError("precondition: no train stands on a station of " + PAGE));
    }
}
