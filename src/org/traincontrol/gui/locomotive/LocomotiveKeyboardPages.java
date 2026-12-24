package org.traincontrol.gui.locomotive;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JPanel;
import javax.swing.JOptionPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;
import javax.swing.plaf.basic.BasicHTML;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.util.Dialogs;
import org.traincontrol.gui.util.TooltipText;
import org.traincontrol.gui.widgets.TabIcons;
import org.traincontrol.gui.widgets.WrappingOptionPaneUI;
import org.traincontrol.model.ViewListener;
import org.traincontrol.util.I18n;
import org.traincontrol.util.ImageUtil;
import org.traincontrol.util.Preference;

/** The locomotive keyboard's pages: their names and how the tabs and label word them, clearing one, the tab badge. */
public final class LocomotiveKeyboardPages
{
    /** The fewest pages: next/previous, the tab strip and copying between pages mean nothing with one. */
    public static final int MIN_LOC_MAPPINGS = 2;

    /** The most pages that may be ADDED; not applied when LOADING (see `addLocMappingPage`). */
    public static final int MAX_LOC_MAPPINGS = 50;

    // Maximum page name length
    public static final Integer MAX_PAGE_NAME_LENGTH = 40;
    public static final Integer MAX_PAGE_NAME_LENGTH_TAB = 14;
    public static final Integer MAX_PAGE_NAME_LENGTH_TOP = 12;

    /** FlatLightLaf's accent blue, written down because the UIManager key has changed name between FlatLaf releases. */
    static final Color PAGE_BADGE_BLUE = new Color(0x26, 0x75, 0xBF);

    private static final Font PAGE_BADGE_FONT =
        org.traincontrol.gui.util.FallbackFonts.replacement(new Font("Segoe UI", Font.BOLD, 10));

    /** What the pages read and change of the main window. */
    public interface Keyboard
    {
        /** How many pages there are. */
        int getNumLocMappings();
        /** The page showing, from 1. */
        int getLocMappingNumber();
        /** The page showing: each key's locomotive or null. */
        Map<JButton, Locomotive> currentLocMapping();
        /** Page `number`, from 1: each key's locomotive or null. */
        Map<JButton, Locomotive> locMapping(int number);
        /** The pages' names by number. */
        Map<Integer, String> pageNames();
        /** The locomotive the keyboard drives, or null. */
        Locomotive getActiveLoc();
        /** Lets go of the locomotive the keyboard drives. */
        void releaseActiveLoc();
        /** These pages, which the page menu acts on. */
        LocomotiveKeyboardPages locMappingPages();
        /** The frame the page dialogs hang off. */
        java.awt.Frame frame();
        /** Redraws the active locomotive's controls. */
        void repaintLoc(boolean force, List<Locomotive> updatedLocs);
        /** Redraws the keys. */
        void repaintMappings();
        /** Whether another page may be added. */
        boolean canAddLocMappingPage();
        /** Adds an empty page at the end and stores the new count. */
        void appendPage();
        /** Takes page `number` out and stores the new count. */
        void removePage(int number);
        /** Puts page `from` in place `to`, by `numberAfter`. */
        void movePage(int from, int to);
        /** Shows page `number`, its tab, label and arrows. */
        void switchLocMapping(int number);
        /** The keys of the keyboard, in the order they lie on it. */
        Set<JButton> keyButtons();
        /** The railway's model: the locomotives by name. */
        ViewListener getModel();
        /** The keys, on any page, that hold `l`. */
        List<String> getAllLocButtonMappings(Locomotive l);
        /** Shows the locomotive on the Q key, the first. */
        void showQKey();
        /** Makes page `to` a copy of page `from`. */
        void replacePage(int to, int from);
        /** Shows the locomotive of the current key again when the key is on the page showing. */
        void redisplayCurrentKey();
    }

    /** The window's page controls, drawn by its form and handed over once (D445). */
    public static final class Controls
    {
        /** The page label by the arrows. */
        final JLabel LocMappingNumberLabel;
        final JTabbedPane locKeyTabs;
        /** The menu holding the page items. */
        final JMenu locomotiveControlMenu;
        /** "Show Page Tabs", which "Show Page Numbers" follows. */
        final JCheckBoxMenuItem showPageTabsPreference;
        public Controls(JLabel LocMappingNumberLabel, JTabbedPane locKeyTabs, JMenu locomotiveControlMenu,
            JCheckBoxMenuItem showPageTabsPreference)
        {
            this.LocMappingNumberLabel = LocMappingNumberLabel;
            this.locKeyTabs = locKeyTabs;
            this.locomotiveControlMenu = locomotiveControlMenu;
            this.showPageTabsPreference = showPageTabsPreference;
        }
    }

    private final Keyboard ui;
    private final Controls controls;

    /**
     * Recalculates the appropriate height of a tabbed pane based on the height of its tabs
     */
    public static final void adjustTabbedPaneHeight(JTabbedPane tabbedPane)
    {
        int maxTabHeight = 0;

        for (int i = 0; i < tabbedPane.getTabCount(); i++)
        {
            Rectangle bounds = tabbedPane.getBoundsAt(i);
            if (bounds != null)
            {
                maxTabHeight = Math.max(maxTabHeight, bounds.height);
            }
        }

        // Add padding or trim if needed
        int desiredHeight = maxTabHeight + 2; // adjust as needed

        Dimension currentSize = tabbedPane.getPreferredSize();
        tabbedPane.setPreferredSize(new Dimension(currentSize.width, desiredHeight));
        tabbedPane.revalidate();
    }

    /** The page on the page clipboard, or null. */
    private Integer pageToCopy = null;
    /** "Show Page Numbers"; null until `installShowPageNumbersMenuItem` builds it. */
    private JCheckBoxMenuItem numbersItem;

    public LocomotiveKeyboardPages(Keyboard ui, Controls controls)
    {
        this.ui = ui;
        this.controls = controls;
        KeyboardPageDrag.enable(this, controls.locKeyTabs);
    }

    /** The number of page `page` once page `from` is in place `to`: what everything kept by page number follows. */
    public static int numberAfter(int page, int from, int to)
    {
        if (page == from) return to;
        if (from < page && page <= to) return page - 1;
        return to <= page && page < from ? page + 1 : page;
    }

    /** Whether page `from` may go to place `to`: another place there is. */
    boolean canMovePage(int from, int to)
    {
        return from != to && Math.min(from, to) >= 1 && Math.max(from, to) <= ui.getNumLocMappings();
    }

    /** Moves page `from` to place `to` with its name (FR-351), or nothing; the page showing stays the page showing. */
    void movePage(int from, int to)
    {
        if (!canMovePage(from, to)) return;

        int showing = numberAfter(ui.getLocMappingNumber(), from, to);
        renumber(from, to);
        ui.movePage(from, to);
        ui.switchLocMapping(showing);
        retitlePages();
    }

    /** The names and the copied page follow; `pageNames`' negative keys stay. */
    private void renumber(int from, int to)
    {
        Map<Integer, String> names = ui.pageNames(), were = new HashMap<>(names);
        names.clear();
        were.forEach((page, name) -> names.put(numberAfter(page, from, to), name));

        if (pageCopied()) this.pageToCopy = numberAfter(this.pageToCopy, from, to);
    }

    /** Whether the page showing could be deleted: only an EMPTY one (later pages shift up), above the minimum. */
    public boolean canDeleteCurrentPage()
    {
        return ui.getNumLocMappings() > MIN_LOC_MAPPINGS && isEmpty(ui.getLocMappingNumber());
    }

    /** Whether no locomotive is on page `number`: clearing a page nulls the values but keeps the keys. */
    private boolean isEmpty(int number)
    {
        return ui.locMapping(number).values().stream().allMatch(java.util.Objects::isNull);
    }

    /**
     * Adds a page at the end (the digit keys reach pages by number) and goes to it.  Capped here only: loading may
     * grow the count past MAX_LOC_MAPPINGS.  Refusals are asked over `over`.
     */
    public void addLocMappingPage(Component over)
    {
        // Refused here too, not only grayed in the menu.
        if (!ui.canAddLocMappingPage())
        {
            JOptionPane.showMessageDialog(over, I18n.f("page.ui.errorTooManyPages", MAX_LOC_MAPPINGS));
            return;
        }

        ui.appendPage();
        controls.locKeyTabs.add(getLocMappingPageTabTitle(ui.getNumLocMappings()), new JPanel());
        adjustTabbedPaneHeight(controls.locKeyTabs);

        ui.switchLocMapping(ui.getNumLocMappings());
        ui.repaintMappings();
    }

    /** Deletes the empty page showing, above the minimum; later names move up.  Refusals are asked over `over`. */
    public void deleteCurrentLocMappingPage(Component over)
    {
        int count = ui.getNumLocMappings();

        if (!canDeleteCurrentPage())
        {
            JOptionPane.showMessageDialog(over, count <= MIN_LOC_MAPPINGS
                ? I18n.f("page.ui.errorNeedAtLeast", MIN_LOC_MAPPINGS)
                : I18n.t("page.ui.errorPageNotEmpty"));
            return;
        }

        // To the end, and off it; the copied page follows or is gone (OB-646)
        int going = ui.getLocMappingNumber();
        renumber(going, count);
        ui.pageNames().remove(count);
        if (pageCopied() && this.pageToCopy == count) this.pageToCopy = null;
        ui.removePage(going);

        controls.locKeyTabs.remove(count - 1);
        retitlePages();
        adjustTabbedPaneHeight(controls.locKeyTabs);

        ui.switchLocMapping(Math.min(going, count - 1));
        ui.repaintMappings();
    }

    /** Puts the page showing on the page clipboard. */
    public void copyCurrentPage()
    {
        this.pageToCopy = ui.getLocMappingNumber();
    }

    /** Whether anything is on the page clipboard. */
    public boolean pageCopied()
    {
        return this.pageToCopy != null;
    }

    /** Replaces the page showing with the copied one once the user says Yes over `over`; not on the copied page. */
    public void pasteCopiedPage(Component over)
    {
        if (pageCopied() && ui.getLocMappingNumber() != this.pageToCopy)
        {
            int dialogResult = JOptionPane.showOptionDialog(
                over,
                I18n.f("page.ui.confirmReplaceMappings", getPageName(ui.getLocMappingNumber(), false),
                    getPageName(this.pageToCopy, false)),
                I18n.t("page.ui.dialogPasteMappings"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                // Default to No: this replaces a page of mappings
                WrappingOptionPaneUI.YES_NO_OPTS[1]
            );
            if (dialogResult == JOptionPane.YES_OPTION) pasteConfirmed();
        }
    }

    /** The Yes of the paste question: copies the copied page onto the page showing and empties the clipboard. */
    void pasteConfirmed()
    {
        ui.replacePage(ui.getLocMappingNumber(), this.pageToCopy);
        this.pageToCopy = null;
        ui.repaintMappings();
        ui.redisplayCurrentKey();
    }

    /** Fills the free keys of the page showing with the locomotives mapped nowhere, A to Z; event thread, later. */
    public void mapUnassignedLocomotives()
    {
        SwingUtilities.invokeLater(() ->
        {
            for (JButton key : ui.keyButtons())
            {
                // Is the key free?
                if (ui.currentLocMapping().get(key) == null
                    || ui.getModel().getLocByName(ui.currentLocMapping().get(key).getName()) == null)
                {
                    List<String> locs = ui.getModel().getLocList();
                    Collections.sort(locs);
                    for (String s : locs)
                    {
                        Locomotive l = ui.getModel().getLocByName(s);
                        // Is the locomotive mapped anywhere?
                        if (l != null && ui.getAllLocButtonMappings(l).isEmpty())
                        {
                            ui.currentLocMapping().put(key, l);
                            break;
                        }
                    }
                }
            }

            ui.repaintMappings();
        });
    }

    /** Whether Map to Page may fill page `number`: an empty one at once, else once the user says Yes over `over`. */
    boolean mayMapTo(int number, Component over)
    {
        // Default to No, as Paste Mappings: this replaces a page of mappings
        return isEmpty(number) || Dialogs.option(over, ui.frame(),
            I18n.f("page.ui.confirmMapToPage", getPageName(number, false)), I18n.t("page.ui.dialogMapLocomotives"),
            JOptionPane.YES_NO_OPTION, JOptionPane.PLAIN_MESSAGE, WrappingOptionPaneUI.YES_NO_OPTS,
            WrappingOptionPaneUI.YES_NO_OPTS[1]) == JOptionPane.YES_OPTION;
    }

    /** Clears page `pageNumber`, puts `locs` on its keys in keyboard order, skipping nulls; shows the Q key. */
    public void mapLocomotivesToPage(int pageNumber, List<Locomotive> locs)
    {
        SwingUtilities.invokeLater(() ->
        {
            ui.switchLocMapping(pageNumber);
            doClearCurrentPage();
            Iterator<Locomotive> iterator = locs.iterator();

            for (JButton key : ui.keyButtons())
            {
                if (!iterator.hasNext()) break;
                Locomotive l = iterator.next();
                if (l != null && ui.currentLocMapping().get(key) == null) ui.currentLocMapping().put(key, l);
            }

            ui.repaintMappings();
            ui.showQKey();
        });
    }

    /** A page tab's caption by `CurrentKeyRow.pageWords` (FR-128); the name cut to MAX_PAGE_NAME_LENGTH_TAB. */
    public String getLocMappingPageTabTitle(int tabNumber)
    {
        String title = CurrentKeyRow.pageWords(tabNumber, getPageName(tabNumber, true), pageNumbersShown(),
            name -> name.length() > MAX_PAGE_NAME_LENGTH_TAB
                ? name.substring(0, MAX_PAGE_NAME_LENGTH_TAB) : name);

        // An invisible mark first, as a tab has no other way to show a name such as `<html>Big` as it is (OB-651)
        return BasicHTML.isHTMLString(title) ? "\u200E" + title : title;
    }

    /** Sets the name of the currently active mapping page. */
    void setPageName(String name)
    {
        if (name == null || "".equals(name.trim())) ui.pageNames().remove(ui.getLocMappingNumber());
        else ui.pageNames().put(ui.getLocMappingNumber(), name.trim());
        controls.LocMappingNumberLabel.setText(getPageLabelText(ui.getLocMappingNumber()));
        ui.repaintLoc(true, null);
    }

    /** Puts "Show Page Numbers" after the page-tabs item (FR-128); a click re-words the tabs, label and name line. */
    public JCheckBoxMenuItem installShowPageNumbersMenuItem()
    {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(I18n.t("ui.main.toolbar.showPageNumbers"));
        item.setToolTipText(TooltipText.wrappedIfLong(I18n.t("ui.main.toolbar.tooltip.showPageNumbers")));
        item.addActionListener(event ->
        {
            Preference.node().putBoolean(Preference.PAGE_NUMBERS.key, item.isSelected());
            // Tabs and label are worded only when a page is named or chosen; the name line's render sees the change.
            retitlePages();
            ui.repaintLoc(false, null);
        });

        JMenu menu = controls.locomotiveControlMenu;
        int at = menu.getMenuComponentCount();
        for (int i = 0; i < menu.getMenuComponentCount(); i++)
        {
            if (menu.getMenuComponent(i) == controls.showPageTabsPreference)
            {
                at = i + 1;
                break;
            }
        }
        numbersItem = item;
        menu.insert(item, at);
        return item;
    }

    /** Whether page numbers go before page names ("Show Page Numbers", FR-128); false before the item exists. */
    public boolean pageNumbersShown()
    {
        return numbersItem != null && numbersItem.isSelected();
    }

    /** Re-words every page tab, and the label unless it is empty, as the setting now has it (FR-128); event thread. */
    void retitlePages()
    {
        JTabbedPane tabs = controls.locKeyTabs;
        for (int at = 0; at < tabs.getTabCount(); at++)
        {
            tabs.setTitleAt(at, getLocMappingPageTabTitle(at + 1));
        }

        if (!controls.LocMappingNumberLabel.getText().isEmpty())
        {
            controls.LocMappingNumberLabel.setText(getPageLabelText(ui.getLocMappingNumber()));
        }
    }

    /** A page's name as typed (`raw`, empty for none), or for menus and dialogs: "Page 5 (Example)" or "Page 5". */
    public String getPageName(int mappingNumber, boolean raw)
    {
        if (ui.pageNames().containsKey(mappingNumber))
        {
            String name = ui.pageNames().get(mappingNumber);
            if (!raw)
            {
                if (name.length() > MAX_PAGE_NAME_LENGTH_TOP)
                {
                    name = name.substring(0, MAX_PAGE_NAME_LENGTH_TOP) + "...";
                }
                name = I18n.f("page.ui.plainPageName", mappingNumber, name);
            }
            return name;
        }
        return raw ? "" : I18n.f("page.ui.pageNo", mappingNumber);
    }

    /** The page label by the arrows, by `CurrentKeyRow.pageWords` (FR-128); the name cut to MAX_PAGE_NAME_LENGTH. */
    public String getPageLabelText(int mappingNumber)
    {
        return CurrentKeyRow.pageWords(mappingNumber, getPageName(mappingNumber, true), pageNumbersShown(),
            name -> name.length() > MAX_PAGE_NAME_LENGTH
                ? name.substring(0, MAX_PAGE_NAME_LENGTH) : name);
    }

    /** The page names, without the two sentinels `saveState` stores in `pageNames` under negative keys. */
    Set<String> namesOfPages()
    {
        Set<String> names = new HashSet<>();
        for (Map.Entry<Integer, String> page : ui.pageNames().entrySet())
        {
            if (page.getKey() == null || page.getKey() < 1) continue;
            if (page.getValue() != null) names.add(page.getValue().trim());
        }
        return names;
    }

    /** Asks over `over` for the current page's name. */
    public void renameCurrentPage(Component over)
    {
        int page = ui.getLocMappingNumber();
        String input = JOptionPane.showInputDialog(over, I18n.f("page.ui.promptEnterPageName", page),
            getPageName(page, true));

        if (input != null)
        {
            input = input.trim();
            if (namesOfPages().contains(input) && !input.equals(getPageName(page, true).trim()))
            {
                JOptionPane.showMessageDialog(over, I18n.t("page.ui.errorDuplicatePageName"));
            }
            else
            {
                setPageName(input);
            }
        }
    }

    /** Empties the current page once the user says Yes over `over`. */
    public void clearCurrentPage(Component over)
    {
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            int dialogResult = JOptionPane.showOptionDialog(
                over,
                I18n.f("page.ui.confirmClearKeyMappings", ui.getLocMappingNumber()),
                I18n.t("page.ui.dialogResetKeyboardMappings"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.PLAIN_MESSAGE,
                null,
                WrappingOptionPaneUI.YES_NO_OPTS,
                // Default to No: a page's whole set of key mappings is destructive to lose to a stray Enter.
                WrappingOptionPaneUI.YES_NO_OPTS[1]
            );
            if (dialogResult == JOptionPane.YES_OPTION) doClearCurrentPage();
        });
    }

    /** Resets the mappings on the current page without asking. */
    void doClearCurrentPage()
    {
        // Lets the active locomotive go only if it is on this page, not one chosen on another.
        Map<JButton, Locomotive> page = ui.currentLocMapping();
        if (ui.getActiveLoc() != null && page.containsValue(ui.getActiveLoc())) ui.releaseActiveLoc();

        for (JButton key : page.keySet())
        {
            page.put(key, null);
        }
        ui.repaintMappings();
        ui.repaintLoc(false, null);
    }

    /** The page number as a blue badge centered on a COPY of the shared tab icon; none for page 1. */
    public static BufferedImage withPageBadge(BufferedImage icon, int page)
    {
        if (icon == null || page <= 1) return icon;
        String text = Integer.toString(page);
        BufferedImage out = new BufferedImage(icon.getWidth(), icon.getHeight(), BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D g = out.createGraphics();
        ImageUtil.antialias(g);
        g.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
            java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(icon, 0, 0, null);

        // Laid out at the tab icon's size, then scaled to the picture's, which a sharp copy makes larger
        double scale = (double) icon.getHeight() / TabIcons.TAB_ICON_CONTROL.getIconHeight();
        g.scale(scale, scale);
        g.setFont(PAGE_BADGE_FONT);

        // Centered on the digits' ink: font metrics' leading and side bearings put them a pixel off
        java.awt.font.GlyphVector glyphs = g.getFont().createGlyphVector(g.getFontRenderContext(), text);
        java.awt.geom.Rectangle2D ink = glyphs.getVisualBounds();

        int tall = 13;
        int wide = Math.max(tall, (int) Math.ceil(ink.getWidth()) + 7);
        // Clamped at zero: an icon narrower than its badge would start off the left edge.
        int x = Math.max(0, (TabIcons.TAB_ICON_CONTROL.getIconWidth() - wide) / 2);
        int y = Math.max(0, (TabIcons.TAB_ICON_CONTROL.getIconHeight() - tall) / 2);

        g.setColor(PAGE_BADGE_BLUE);
        g.fillRoundRect(x, y, wide, tall, tall, tall);
        g.setColor(Color.WHITE);
        g.drawString(text,
            (float) (x + (wide - ink.getWidth()) / 2 - ink.getX()),
            (float) (y + (tall - ink.getHeight()) / 2 - ink.getY()));
        g.dispose();
        return out;
    }
}
