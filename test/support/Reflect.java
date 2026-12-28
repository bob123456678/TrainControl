package support;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * A declared member of the program, whatever its visibility, for a test to read, write or call.  `get` and `set` fail
 * the claim when the field is not there, naming it, and `call` throws unchecked, for a lambda; the others throw exactly
 * what the `getDeclaredField` / `getDeclaredMethod` and `setAccessible(true)` they stand for throw.
 */
public final class Reflect
{
    private Reflect()
    {
    }

    /** The field `owner` declares, made accessible. */
    public static Field field(Class<?> owner, String name) throws NoSuchFieldException
    {
        Field field = owner.getDeclaredField(name);

        field.setAccessible(true);

        return field;
    }

    /** The value of the field `owner` declares, on `target` (null for a static field). */
    public static Object get(Class<?> owner, Object target, String name)
    {
        try
        {
            return field(owner, name).get(target);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(owner.getSimpleName() + " has no " + name + ": " + missing, missing);
        }
    }

    /** The autonomy run's state the window holds, whose flags tests set and read by name. */
    public static org.traincontrol.gui.autonomy.AutonomyRun run(org.traincontrol.gui.TrainControlUI ui)
    {
        return ui.autonomyLifecycle().run();
    }

    /** A field of the window's `AutonomyRun`, by name. */
    public static Object getRun(org.traincontrol.gui.TrainControlUI ui, String name)
        throws NoSuchFieldException, IllegalAccessException
    {
        return runField(name).get(ui);
    }

    /** Sets a field of the window's `AutonomyRun`, by name. */
    public static void setRun(org.traincontrol.gui.TrainControlUI ui, String name, Object value)
        throws NoSuchFieldException, IllegalAccessException
    {
        runField(name).set(ui, value);
    }

    /** A field of `AutonomyRun`, read and written through the window that holds the run. */
    public static RunField runField(String name) throws NoSuchFieldException
    {
        return new RunField(field(org.traincontrol.gui.autonomy.AutonomyRun.class, name));
    }

    /** `Field`'s accessors, on the run of the window handed in. */
    public static final class RunField
    {
        private final Field field;

        private RunField(Field field)
        {
            this.field = field;
        }

        public Object get(org.traincontrol.gui.TrainControlUI ui) throws IllegalAccessException
        {
            return field.get(run(ui));
        }

        public boolean getBoolean(org.traincontrol.gui.TrainControlUI ui) throws IllegalAccessException
        {
            return field.getBoolean(run(ui));
        }

        public void set(org.traincontrol.gui.TrainControlUI ui, Object value) throws IllegalAccessException
        {
            field.set(run(ui), value);
        }

        public void setBoolean(org.traincontrol.gui.TrainControlUI ui, boolean value) throws IllegalAccessException
        {
            field.setBoolean(run(ui), value);
        }
    }

    /** The track diagram's live setup panel (`LiveSetupMenus`), or null while none is built. */
    public static org.traincontrol.gui.autonomyeditor.AutonomyEditorPanel liveSetupPanel(
        org.traincontrol.gui.TrainControlUI ui) throws ReflectiveOperationException
    {
        return ((org.traincontrol.gui.autonomyeditor.LiveSetupMenus) get(org.traincontrol.gui.TrainControlUI.class, ui,
            "liveSetupMenus")).panel();
    }

    /** Sets the field `owner` declares, on `target` (null for a static field). */
    public static void set(Class<?> owner, Object target, String name, Object value)
    {
        try
        {
            field(owner, name).set(target, value);
        }
        catch (ReflectiveOperationException missing)
        {
            throw new AssertionError(owner.getSimpleName() + " has no " + name + ": " + missing, missing);
        }
    }

    /** The method `owner` declares with these parameter types, made accessible. */
    public static Method method(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException
    {
        Method method = owner.getDeclaredMethod(name, parameters);

        method.setAccessible(true);

        return method;
    }

    /**
     * Calls the one method `owner` declares with this name and as many parameters as `args`, on `target` (null for a
     * static one), where a lambda cannot throw.  A missing or ambiguous name is an error; what the method throws passes
     * through unwrapped.
     */
    @SuppressWarnings("unchecked")
    public static <T> T call(Class<?> owner, Object target, String name, Object... args)
    {
        Method found = null;

        for (Method each : owner.getDeclaredMethods())
        {
            if (!each.getName().equals(name) || each.getParameterCount() != args.length || each.isSynthetic()) continue;
            if (found != null) throw new AssertionError(owner.getName() + "." + name + " has two overloads of that size");

            found = each;
        }

        if (found == null) throw new AssertionError(owner.getName() + "." + name + " is not there to be called");

        found.setAccessible(true);

        try
        {
            return (T) found.invoke(target, args);
        }
        catch (java.lang.reflect.InvocationTargetException e)
        {
            throw Reflect.<RuntimeException>unchecked(e.getCause());
        }
        catch (IllegalAccessException e)
        {
            throw new AssertionError(e);
        }
    }

    /** Throws `thrown` as it is, checked or not. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> E unchecked(Throwable thrown) throws E
    {
        throw (E) thrown;
    }

    /** Posts `owner`'s handler `name(ActionEvent)` on `target` to the event thread with no event, as its press runs it. */
    public static void pressLater(Class<?> owner, Object target, String name)
    {
        javax.swing.SwingUtilities.invokeLater(press(owner, target, name));
    }

    /** That press, to run on the event thread. */
    public static Runnable press(Class<?> owner, Object target, String name)
    {
        return () ->
        {
            try
            {
                method(owner, name, java.awt.event.ActionEvent.class).invoke(target, (Object) null);
            }
            catch (ReflectiveOperationException e)
            {
                throw new AssertionError(e);
            }
        };
    }

    /**
     * Sets the static field `owner` declares, final or not, through Unsafe: Java 12 and later refuse every reflective
     * way to write a static final.  Code that read a final as a constant at compile time keeps the old value.
     */
    public static void setStatic(Class<?> owner, String name, Object value) throws ReflectiveOperationException
    {
        Field field = field(owner, name);
        Object unsafe = unsafe();
        Class<?> type = unsafe.getClass();

        field.get(null);

        Object base = type.getMethod("staticFieldBase", Field.class).invoke(unsafe, field);
        Object offset = type.getMethod("staticFieldOffset", Field.class).invoke(unsafe, field);

        if (field.getType().isPrimitive())
        {
            throw new IllegalArgumentException("setStatic writes only reference fields, not " + field);
        }

        type.getMethod("putObjectVolatile", Object.class, long.class, Object.class).invoke(unsafe, base, offset, value);
    }

    /** An instance of `type` allocated without running a constructor: a window that is never built or shown. */
    public static <T> T unconstructed(Class<T> type) throws ReflectiveOperationException
    {
        Object unsafe = unsafe();

        return type.cast(unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, type));
    }

    /** sun.misc.Unsafe, reached reflectively so the compiler does not warn about it. */
    private static Object unsafe() throws ReflectiveOperationException
    {
        return field(Class.forName("sun.misc.Unsafe"), "theUnsafe").get(null);
    }
}
