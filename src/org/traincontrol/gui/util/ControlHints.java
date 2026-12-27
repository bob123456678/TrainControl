package org.traincontrol.gui.util;

import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;
import org.traincontrol.util.I18n;

/** Keys shown on a menu item, and the tooltip a grayed control gives back. */
public final class ControlHints
{
    private ControlHints()
    {
    }

    /** What a door that edits says while a run holds the setup. */
    public static final String NO_EDITS_WHILE_RUNNING = "ui.main.errorNoEditsWhileRunning";

    /** The Control key as the tooltips in the bundles name it: German keyboards say Strg. */
    public static String control()
    {
        return "de".equals(I18n.getLocale().getLanguage()) ? "Strg" : "Ctrl";
    }

    /** Shows keys on a menu item, unbound: the window's keys act; Hide Hover Tooltips takes them off an open menu. */
    public static void showShortcut(JMenuItem item, KeyStroke keys)
    {
        item.setAccelerator(keys);

        // Ahead of the look and feel's accelerator binding, which would act a second time.
        item.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(keys, "none");

        item.setToolTipText(null);
    }

    private static final String TOOLTIP_AT_REST = "TrainControl.tooltipAtRest";

    /** Grays a control while trains run, saying why, or gives back only what it grayed, not Execute Timetable's. */
    public static void greyWhileTheTrainsRun(javax.swing.JComponent control, boolean busy, String why)
    {
        if (control == null) return;

        Object[] atRest = (Object[]) control.getClientProperty(TOOLTIP_AT_REST);

        if (busy)
        {
            if (atRest == null)
            {
                atRest = new Object[] {control.getToolTipText(), Boolean.FALSE};

                control.putClientProperty(TOOLTIP_AT_REST, atRest);
            }

            // Only what differs: this runs on every sensor event.
            if (!why.equals(control.getToolTipText())) control.setToolTipText(why);

            if (control.isEnabled())
            {
                atRest[1] = Boolean.TRUE;

                control.setEnabled(false);
            }
        }
        else if (atRest != null)
        {
            control.putClientProperty(TOOLTIP_AT_REST, null);
            control.setToolTipText((String) atRest[0]);

            if (Boolean.TRUE.equals(atRest[1])) control.setEnabled(true);
        }
    }

    /** Sets a control's tooltip, or the one it gets back once no longer grayed. */
    public static void setToolTipAtRest(javax.swing.JComponent control, String text)
    {
        Object[] atRest = (Object[]) control.getClientProperty(TOOLTIP_AT_REST);

        if (atRest != null) atRest[0] = text;
        else control.setToolTipText(text);
    }

    /** Whether a click, or null, landed on a grayed control, which still tells its listeners. */
    public static boolean onAGreyedControl(java.awt.event.MouseEvent evt)
    {
        return evt != null && evt.getComponent() != null && !evt.getComponent().isEnabled();
    }
}
