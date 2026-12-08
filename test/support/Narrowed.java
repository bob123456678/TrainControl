package support;

import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import org.traincontrol.automation.Edge;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.RouteListPanel;
import org.traincontrol.gui.autonomy.AutonomyLocomotiveStatus;
import org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel;

/** Calls members that are not public, for tests outside their package. */
public final class Narrowed
{
    private Narrowed()
    {
    }

    @SuppressWarnings("unchecked")
    private static <T> T call(Class<?> owner, Object target, String name, Class<?>[] types, Object... args)
    {
        try
        {
            return (T) Reflect.method(owner, name, types).invoke(target, args);
        }
        catch (InvocationTargetException e)
        {
            if (e.getCause() instanceof RuntimeException) throw (RuntimeException) e.getCause();
            if (e.getCause() instanceof Error) throw (Error) e.getCause();
            throw new IllegalStateException(e.getCause());
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static Class<?> art(String name) throws ClassNotFoundException
    {
        return Class.forName("org.traincontrol.gui.widgets." + name);
    }

    private static Class<?> widgets(String name)
    {
        try
        {
            return art(name);
        }
        catch (ClassNotFoundException e)
        {
            throw new IllegalStateException(e);
        }
    }

    public static void setGuards(AutonomySession session, TileKey station, boolean entry, List<?> guards)
    {
        call(AutonomySession.class, session, "setGuards", new Class<?>[] {TileKey.class, boolean.class, List.class},
            station, entry, guards);
    }

    public static String whyNotThisNumber(String key, int value)
    {
        return call(AutonomySession.class, null, "whyNotThisNumber", new Class<?>[] {String.class, int.class}, key, value);
    }

    public static void deleteRoute(RouteListPanel panel, String name)
    {
        call(RouteListPanel.class, panel, "deleteRoute", new Class<?>[] {String.class}, name);
    }

    public static void changeRouteId(RouteListPanel panel, String name)
    {
        call(RouteListPanel.class, panel, "changeRouteId", new Class<?>[] {String.class}, name);
    }

    public static void enableOrDisableRoute(RouteListPanel panel, String name, boolean enable)
    {
        call(RouteListPanel.class, panel, "enableOrDisableRoute", new Class<?>[] {String.class, boolean.class}, name, enable);
    }

    public static <T> T getRouteAtCursor(RouteListPanel panel, MouseEvent event)
    {
        return call(RouteListPanel.class, panel, "getRouteAtCursor", new Class<?>[] {MouseEvent.class}, event);
    }

    public static void updateState(AutonomyLocomotiveStatus card, Locomotive loc, List<List<Edge>> found)
    {
        call(AutonomyLocomotiveStatus.class, card, "updateState", new Class<?>[] {Locomotive.class, List.class}, loc, found);
    }

    public static boolean awaitsAPick(AutonomyEditorPanel panel)
    {
        return call(AutonomyEditorPanel.class, panel, "awaitsAPick", new Class<?>[0]);
    }

    public static boolean tileDrawn(String kind)
    {
        return call(widgets("TileArt"), null, "drawn", new Class<?>[] {String.class}, kind);
    }

    public static boolean tilePaint(Graphics2D g, String kind, int state, int orientation, double x, double y, double size)
    {
        return call(widgets("TileArt"), null, "paint", new Class<?>[] {Graphics2D.class, String.class, int.class, int.class,
            double.class, double.class, double.class}, g, kind, state, orientation, x, y, size);
    }

    public static BufferedImage tileImage(String kind, int state, int orientation, int px)
    {
        return call(widgets("TileArt"), null, "image", new Class<?>[] {String.class, int.class, int.class, int.class},
            kind, state, orientation, px);
    }

    public static BufferedImage tileArrows(String kind, int orientation, int px)
    {
        return call(widgets("TileArt"), null, "arrows", new Class<?>[] {String.class, int.class, int.class}, kind,
            orientation, px);
    }

    public static void trainPaint(Graphics2D g, double x, double y, double side, double halo, boolean paused)
    {
        call(widgets("TrainArt"), null, "paint", new Class<?>[] {Graphics2D.class, double.class, double.class, double.class,
            double.class, boolean.class}, g, x, y, side, halo, paused);
    }
}
