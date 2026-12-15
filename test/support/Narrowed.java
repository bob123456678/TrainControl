package support;

import java.awt.Graphics2D;
import java.awt.event.MouseEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.function.Function;
import org.traincontrol.automation.Edge;
import org.traincontrol.automationui.AutonomyCompanionStore;
import org.traincontrol.automationui.AutonomyCompanionStore.GuardSignal;
import org.traincontrol.automationui.AutonomySession;
import org.traincontrol.automationui.SetupStations;
import org.traincontrol.automationui.SetupGuards;
import org.traincontrol.automationui.TileGraph.TileKey;
import org.traincontrol.base.Locomotive;
import org.traincontrol.gui.route.RouteListPanel;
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

    public static void setGuards(AutonomySession session, TileKey station, boolean entry, List<?> guards)
    {
        call(SetupGuards.class, session.guards(), "setGuards", new Class<?>[] {TileKey.class, boolean.class, List.class},
            station, entry, guards);
    }

    public static boolean sameDecoder(GuardSignal one, GuardSignal other)
    {
        return call(GuardSignal.class, one, "sameDecoder", new Class<?>[] {GuardSignal.class}, other);
    }

    public static GuardSignal at(GuardSignal guard, TileKey to)
    {
        return call(GuardSignal.class, guard, "at", new Class<?>[] {TileKey.class}, to);
    }

    public static String accessoryName(GuardSignal guard)
    {
        return call(GuardSignal.class, guard, "accessoryName", new Class<?>[0]);
    }

    public static List<GuardSignal> getGuards(AutonomyCompanionStore store, TileKey station, boolean entry)
    {
        return call(AutonomyCompanionStore.class, store, "getGuards", new Class<?>[] {TileKey.class, boolean.class},
            station, entry);
    }

    public static void setSignalLookup(AutonomyCompanionStore store, Function<TileKey, GuardSignal> lookup)
    {
        call(AutonomyCompanionStore.class, store, "setSignalLookup", new Class<?>[] {Function.class}, lookup);
    }

    public static String whyNotThisNumber(String key, int value)
    {
        return call(SetupStations.class, null, "whyNotThisNumber", new Class<?>[] {String.class, int.class}, key, value);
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

    private static Class<?> trainArt()
    {
        try
        {
            return Class.forName("org.traincontrol.gui.widgets.TrainArt");
        }
        catch (ClassNotFoundException e)
        {
            throw new IllegalStateException(e);
        }
    }

    public static void trainPaint(Graphics2D g, double x, double y, double side, double halo, boolean paused)
    {
        call(trainArt(), null, "paint", new Class<?>[] {Graphics2D.class, double.class, double.class, double.class,
            double.class, boolean.class}, g, x, y, side, halo, paused);
    }
}
