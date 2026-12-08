package support;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * A declared member of the program, whatever its visibility, for a test to read, write or call.  Each throws exactly
 * what the `getDeclaredField` / `getDeclaredMethod` and `setAccessible(true)` it stands for throw, so a caller's catch
 * keeps its meaning.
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
        throws NoSuchFieldException, IllegalAccessException
    {
        return field(owner, name).get(target);
    }

    /** Sets the field `owner` declares, on `target` (null for a static field). */
    public static void set(Class<?> owner, Object target, String name, Object value)
        throws NoSuchFieldException, IllegalAccessException
    {
        field(owner, name).set(target, value);
    }

    /** The method `owner` declares with these parameter types, made accessible. */
    public static Method method(Class<?> owner, String name, Class<?>... parameters) throws NoSuchMethodException
    {
        Method method = owner.getDeclaredMethod(name, parameters);

        method.setAccessible(true);

        return method;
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
