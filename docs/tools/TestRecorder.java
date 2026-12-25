import java.awt.Component;
import java.awt.Image;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Array;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jdk.internal.org.objectweb.asm.ClassReader;
import jdk.internal.org.objectweb.asm.ClassWriter;
import jdk.internal.org.objectweb.asm.Opcodes;
import jdk.internal.org.objectweb.asm.Type;
import jdk.internal.org.objectweb.asm.tree.AbstractInsnNode;
import jdk.internal.org.objectweb.asm.tree.ClassNode;
import jdk.internal.org.objectweb.asm.tree.FrameNode;
import jdk.internal.org.objectweb.asm.tree.InsnList;
import jdk.internal.org.objectweb.asm.tree.InsnNode;
import jdk.internal.org.objectweb.asm.tree.IntInsnNode;
import jdk.internal.org.objectweb.asm.tree.JumpInsnNode;
import jdk.internal.org.objectweb.asm.tree.LabelNode;
import jdk.internal.org.objectweb.asm.tree.LdcInsnNode;
import jdk.internal.org.objectweb.asm.tree.LineNumberNode;
import jdk.internal.org.objectweb.asm.tree.MethodInsnNode;
import jdk.internal.org.objectweb.asm.tree.MethodNode;
import jdk.internal.org.objectweb.asm.tree.TryCatchBlockNode;
import jdk.internal.org.objectweb.asm.tree.TypeInsnNode;
import jdk.internal.org.objectweb.asm.tree.VarInsnNode;
import org.testng.IExecutionListener;
import org.testng.IInvokedMethod;
import org.testng.IInvokedMethodListener;
import org.testng.ITestContext;
import org.testng.ITestListener;
import org.testng.ITestNGMethod;
import org.testng.ITestResult;
import org.testng.SkipException;

/**
 * Records every assertion a test JVM runs, with its values, for docs/tools/recordings.py to compare: what record.sh
 * attaches as a java agent (argument: the file to write).  Java 8 only, for the bytecode library inside its rt.jar.
 *
 * Two things are rewritten as they load, and no source: each public method of org.testng.Assert notes its call, and each
 * test class notes the raw checks it passes (`if (bad) throw new AssertionError(...)`, `fail(...)`), called guards here.
 *
 * The file, a line each, tab-separated: `D id text` an assertion or guard; `T class claim status why assertions guards`,
 * the assertions in order as ids with `*n` for n in a row; `E` once the run ended by itself.
 */
public class TestRecorder implements IInvokedMethodListener, ITestListener, IExecutionListener
{
    private static final String ME = "TestRecorder";
    private static final int LONGEST = 1500;

    private static final Object LOCK = new Object();
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private static Writer out;

    // An assertion's text as written, and the same with what differs from run to run taken out
    private static final Map<String, Integer> RAW = new HashMap<>();
    private static final Map<String, Integer> IDS = new HashMap<>();

    private static Bucket current;
    private static String lastClass = "?";
    private static boolean started;
    private static final Map<String, Bucket> AROUND = new LinkedHashMap<>();
    private static final Set<ITestResult> WRITTEN = Collections.newSetFromMap(new IdentityHashMap<>());

    /** What one claim, or the code around the claims, has run. */
    private static final class Bucket
    {
        final StringBuilder ids = new StringBuilder();
        final Set<Integer> guards = new LinkedHashSet<>();
        int last = -1;
        int times;
        String status = "PASS";
        String why = "";

        void add(int id)
        {
            if (id != last) { flush(); last = id; }

            times++;
        }

        void flush()
        {
            if (times > 0) ids.append(ids.length() > 0 ? " " : "").append(last).append(times > 1 ? "*" + times : "");

            times = 0;
        }
    }

    // ------------------------------------------------------------------------------------------ the classes, as they load

    public static void premain(String file, Instrumentation in) throws IOException
    {
        new File(file).getAbsoluteFile().getParentFile().mkdirs();
        out = new BufferedWriter(new OutputStreamWriter(Files.newOutputStream(new File(file).toPath()), StandardCharsets.UTF_8));

        in.addTransformer(new ClassFileTransformer()
        {
            @Override
            public byte[] transform(ClassLoader l, String name, Class<?> c, ProtectionDomain p, byte[] bytes)
            {
                try
                {
                    if (l == null || name == null) return null;
                    if (name.equals("org/testng/Assert")) return wrapAssert(bytes);

                    return hasChecks(bytes) && isTest(name) ? noteGuards(bytes) : null;
                }
                catch (Throwable t)
                {
                    // A record with a hole in it must not look like a whole one
                    System.out.println("*** RECORDER FAILED on " + name + ": " + t);
                    write("X\t" + name + "\t" + escape(String.valueOf(t)));

                    return null;
                }
            }
        });
    }

    private static boolean isTest(String name)
    {
        String top = name.replaceAll("\\$.*", "") + ".java";

        return new File("test", top).exists() || new File("test/unit", top).exists();
    }

    private static boolean hasChecks(byte[] b)
    {
        String text = new String(b, StandardCharsets.ISO_8859_1);

        return text.contains("java/lang/AssertionError") || text.contains("java/lang/IllegalStateException")
            || text.contains("org/testng/Assert");
    }

    private static ClassNode read(byte[] bytes)
    {
        ClassNode c = new ClassNode();

        new ClassReader(bytes).accept(c, ClassReader.EXPAND_FRAMES);

        return c;
    }

    private static byte[] written(ClassNode c)
    {
        ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);

        c.accept(w);

        return w.toByteArray();
    }

    /** Puts a method of the same name in front of each public assertion: note the call, run it, note how it ended. */
    @SuppressWarnings("unchecked")
    private static byte[] wrapAssert(byte[] bytes)
    {
        ClassNode c = read(bytes);
        List<MethodNode> added = new ArrayList<>();

        for (MethodNode m : (List<MethodNode>) c.methods)
        {
            if ((m.access & Opcodes.ACC_PUBLIC) == 0 || (m.access & Opcodes.ACC_STATIC) == 0
                || !m.name.matches("(assert|fail|expect).*")) continue;

            MethodNode w = new MethodNode(m.access, m.name, m.desc, m.signature, null);
            Type[] args = Type.getArgumentTypes(m.desc);
            InsnList i = w.instructions;

            i.add(new LdcInsnNode(m.name));
            i.add(new LdcInsnNode(m.desc));
            i.add(new IntInsnNode(Opcodes.BIPUSH, args.length));
            i.add(new TypeInsnNode(Opcodes.ANEWARRAY, "java/lang/Object"));

            List<Object> locals = new ArrayList<>();
            InsnList load = new InsnList();
            int slot = 0;

            for (int a = 0; a < args.length; a++)
            {
                Type t = args[a];

                i.add(new InsnNode(Opcodes.DUP));
                i.add(new IntInsnNode(Opcodes.BIPUSH, a));
                i.add(new VarInsnNode(t.getOpcode(Opcodes.ILOAD), slot));

                String box = t.getSort() == Type.BOOLEAN ? "Boolean" : t.getSort() == Type.CHAR ? "Character"
                    : t.getSort() == Type.BYTE ? "Byte" : t.getSort() == Type.SHORT ? "Short" : t.getSort() == Type.INT ? "Integer"
                    : t.getSort() == Type.LONG ? "Long" : t.getSort() == Type.FLOAT ? "Float" : t.getSort() == Type.DOUBLE ? "Double" : null;

                if (box != null) i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/" + box, "valueOf",
                    "(" + t.getDescriptor() + ")Ljava/lang/" + box + ";", false));

                i.add(new InsnNode(Opcodes.AASTORE));

                load.add(new VarInsnNode(t.getOpcode(Opcodes.ILOAD), slot));
                locals.add(box == null ? t.getInternalName() : box.equals("Long") ? Opcodes.LONG : box.equals("Float") ? Opcodes.FLOAT
                    : box.equals("Double") ? Opcodes.DOUBLE : Opcodes.INTEGER);
                slot += t.getSize();
            }

            i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ME, "enter", "(Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)V", false));

            LabelNode from = new LabelNode();
            LabelNode to = new LabelNode();
            LabelNode thrown = new LabelNode();

            i.add(from);
            i.add(load);
            i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, c.name, m.name + "$run", m.desc, false));
            i.add(to);
            i.add(new InsnNode(Opcodes.ACONST_NULL));
            i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ME, "leave", "(Ljava/lang/Throwable;)V", false));
            i.add(new InsnNode(Type.getReturnType(m.desc).getOpcode(Opcodes.IRETURN)));
            i.add(thrown);
            i.add(new FrameNode(Opcodes.F_NEW, locals.size(), locals.toArray(), 1, new Object[] { "java/lang/Throwable" }));
            i.add(new InsnNode(Opcodes.DUP));
            i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ME, "leave", "(Ljava/lang/Throwable;)V", false));
            i.add(new InsnNode(Opcodes.ATHROW));

            w.tryCatchBlocks.add(new TryCatchBlockNode(from, to, thrown, null));

            m.name += "$run";
            added.add(w);
        }

        c.methods.addAll(added);

        return written(c);
    }

    /** Notes each raw check where the test goes on past it: a check that only throws is invisible while it holds. */
    @SuppressWarnings("unchecked")
    private static byte[] noteGuards(byte[] bytes)
    {
        ClassNode c = read(bytes);

        for (MethodNode m : (List<MethodNode>) c.methods)
        {
            for (AbstractInsnNode n : m.instructions.toArray())
            {
                boolean raw = n.getOpcode() == Opcodes.NEW && ((TypeInsnNode) n).desc.matches("java/lang/(AssertionError|IllegalStateException)");
                boolean fail = n.getOpcode() == Opcodes.INVOKESTATIC && ((MethodInsnNode) n).owner.equals("org/testng/Assert")
                    && ((MethodInsnNode) n).name.equals("fail");

                if (raw || fail) noteGuard(m, n, raw);
            }
        }

        return written(c);
    }

    @SuppressWarnings("unchecked")
    private static void noteGuard(MethodNode m, AbstractInsnNode site, boolean raw)
    {
        String said = raw ? saidAfter(site) : saidBefore(site);

        if (said == null || rethrown(m, site)) return;

        AbstractInsnNode jump = site.getPrevious();

        // The try whose exception is expected: x(); fail("nothing was thrown"), passed in its catch
        for (TryCatchBlockNode t : (List<TryCatchBlockNode>) m.tryCatchBlocks)
        {
            if (t.type == null || t.type.equals("java/lang/Throwable") || at(m, t.start) > at(m, site) || at(m, t.end) <= at(m, site)) continue;

            boolean straight = true;

            for (AbstractInsnNode n = t.start; n != site; n = n.getNext())
            {
                if (n instanceof JumpInsnNode && at(m, ((JumpInsnNode) n).label) > at(m, site)) straight = false;
            }

            if (straight)
            {
                AbstractInsnNode after = t.handler;

                while (after.getNext() instanceof FrameNode || after.getNext() instanceof LineNumberNode || after.getNext() instanceof LabelNode)
                    after = after.getNext();

                m.instructions.insert(after, noted(said));

                return;
            }
        }

        while (jump != null && !(jump instanceof JumpInsnNode && at(m, ((JumpInsnNode) jump).label) > at(m, site))) jump = jump.getPrevious();

        if (jump == null)
        {
            // The last line of a wait: passed by returning before it
            for (AbstractInsnNode n : m.instructions.toArray())
            {
                if (n == site) return;

                if (n.getOpcode() >= Opcodes.IRETURN && n.getOpcode() <= Opcodes.RETURN) m.instructions.insertBefore(n, noted(said));
            }

            return;
        }

        // Every way past it in the same condition (a && b, a || b) jumps to the same place
        LabelNode past = ((JumpInsnNode) jump).label;
        LabelNode note = new LabelNode();
        FrameNode frame = frameAt(past);

        if (frame == null) return;

        for (AbstractInsnNode n = jump; n != null; n = n.getPrevious())
        {
            if (n instanceof JumpInsnNode && ((JumpInsnNode) n).label == past) ((JumpInsnNode) n).label = note;

            if (n.getOpcode() == Opcodes.ATHROW || n.getOpcode() >= Opcodes.ISTORE && n.getOpcode() <= Opcodes.POP2
                || n.getOpcode() == Opcodes.INVOKESTATIC && ((MethodInsnNode) n).desc.endsWith(")V")) break;
        }

        m.instructions.add(note);
        m.instructions.add(new FrameNode(Opcodes.F_NEW, frame.local.size(), frame.local.toArray(), frame.stack.size(), frame.stack.toArray()));
        m.instructions.add(noted(said));
        m.instructions.add(new JumpInsnNode(Opcodes.GOTO, past));
    }

    /** Whether the site only words an exception it caught: with no wrapper the exception fails the test by itself. */
    @SuppressWarnings("unchecked")
    private static boolean rethrown(MethodNode m, AbstractInsnNode site)
    {
        for (AbstractInsnNode n = site; n != null && !(n instanceof JumpInsnNode); n = n.getPrevious())
        {
            for (TryCatchBlockNode t : (List<TryCatchBlockNode>) m.tryCatchBlocks) if (t.handler == n) return true;
        }

        return false;
    }

    private static int at(MethodNode m, AbstractInsnNode n)
    {
        return m.instructions.indexOf(n);
    }

    private static FrameNode frameAt(AbstractInsnNode n)
    {
        while (n != null && n.getOpcode() < 0)
        {
            if (n instanceof FrameNode) return (FrameNode) n;

            n = n.getNext();
        }

        return null;
    }

    private static InsnList noted(String said)
    {
        InsnList i = new InsnList();

        i.add(new LdcInsnNode(said));
        i.add(new MethodInsnNode(Opcodes.INVOKESTATIC, ME, "guard", "(Ljava/lang/String;)V", false));

        return i;
    }

    /** The fixed text of `throw new X(text)`, or null where the exception is made and not thrown. */
    private static String saidAfter(AbstractInsnNode site)
    {
        StringBuilder said = new StringBuilder("throw ");

        for (AbstractInsnNode n = site; n != null; n = n.getNext())
        {
            if (n instanceof LdcInsnNode && ((LdcInsnNode) n).cst instanceof String) said.append(((LdcInsnNode) n).cst);

            if (n.getOpcode() == Opcodes.ATHROW) return cut(said.toString());

            if (n instanceof JumpInsnNode || n.getOpcode() >= Opcodes.IRETURN && n.getOpcode() <= Opcodes.RETURN) return null;
        }

        return null;
    }

    private static String saidBefore(AbstractInsnNode site)
    {
        String said = "";

        for (AbstractInsnNode n = site.getPrevious(); n != null; n = n.getPrevious())
        {
            if (n instanceof LdcInsnNode && ((LdcInsnNode) n).cst instanceof String) said = ((LdcInsnNode) n).cst + said;

            if (n instanceof JumpInsnNode || n instanceof FrameNode || n.getOpcode() == Opcodes.ATHROW
                || n.getOpcode() >= Opcodes.ISTORE && n.getOpcode() <= Opcodes.POP2
                || n instanceof MethodInsnNode && ((MethodInsnNode) n).desc.endsWith(")V") && !((MethodInsnNode) n).name.equals("<init>")) break;
        }

        return cut("fail " + said);
    }

    // --------------------------------------------------------------------------------------------- what the classes call

    public static void enter(String kind, String desc, Object[] args)
    {
        if (DEPTH.get()[0]++ > 0) return;

        int operands = kind.equals("fail") ? 0 : kind.matches("assert(True|False|Null|NotNull)") ? 1 : 2;

        StringBuilder text = new StringBuilder(kind);

        for (int a = 0; a < args.length; a++)
        {
            boolean message = a >= operands && desc.contains("Ljava/lang/String;") && args[a] instanceof String;
            String shown = shown(args[a], 0);

            text.append(message ? "  says=" : kind.contains("hrows") ? "  " : operands == 0 ? "  with=" : a == 0 ? "  got=" : a == 1 ? "  wanted=" : "  within=")
                .append(message ? TIME_SAID.matcher(shown).replaceAll("# ms") : shown);
        }

        note(text.toString(), false);
    }

    public static void leave(Throwable t)
    {
        if (--DEPTH.get()[0] == 0 && t != null) note("  that one THREW " + shown(t, 0), false);
    }

    public static void guard(String said)
    {
        note(said, true);
    }

    private static void note(String raw, boolean guard)
    {
        synchronized (LOCK)
        {
            Integer id = RAW.get(raw);

            if (id == null)
            {
                String text = cut(normal(raw));

                id = IDS.get(text);

                if (id == null)
                {
                    IDS.put(text, id = IDS.size());
                    write("D\t" + id + "\t" + escape(text));
                }

                if (RAW.size() > 20000) RAW.clear();
                if (raw.length() < 4000) RAW.put(raw, id);
            }

            Bucket b = current == null ? around(lastClass, started ? "(between)" : "(setup)") : current;

            if (guard) b.guards.add(id);
            else b.add(id);
        }
    }

    // ------------------------------------------------------------------------------------------------- a value, as text

    private static String shown(Object o, int deep)
    {
        try
        {
            if (o == null) return "null";
            if (o instanceof CharSequence) return "\"" + o + "\"";
            if (o instanceof Number || o instanceof Boolean || o instanceof Character) return o.toString();
            if (o instanceof Enum) return ((Enum<?>) o).name();
            if (o instanceof Class) return ((Class<?>) o).getSimpleName();
            if (o instanceof Throwable) return o.getClass().getSimpleName() + ": " + ((Throwable) o).getMessage();
            if (o instanceof Component) return o.getClass().getSimpleName() + "(" + ((Component) o).getName() + ")";
            if (o instanceof Image || o instanceof Thread) return o.getClass().getSimpleName();
            if (deep > 6) return "..";

            if (o.getClass().isArray()) return many(asList(o), deep, "[", "]");

            boolean java = o.getClass().getName().startsWith("java.util.");

            if (o instanceof Collection && java)
            {
                List<Object> all = new ArrayList<>((Collection<?>) o);

                return many(all, deep, o instanceof Set ? "{" : "[", unordered(o) ? "}~" : o instanceof Set ? "}" : "]");
            }

            if (o instanceof Map && java)
            {
                List<Object> all = new ArrayList<>();

                for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet())
                    all.add(new StringBuilder(shown(e.getKey(), deep + 1)).append('=').append(shown(e.getValue(), deep + 1)));

                return many(all, deep, "{", unordered(o) ? "}~" : "}");
            }

            // Only where a class says something of itself: Object's own text is an address
            if (o.getClass().getMethod("toString").getDeclaringClass() == Object.class) return o.getClass().getSimpleName() + "@";

            return o.getClass().getName().startsWith("java") ? o.getClass().getSimpleName() + " " + o : o.getClass().getSimpleName() + "(" + o + ")";
        }
        catch (Throwable t)
        {
            return o.getClass().getSimpleName() + " unreadable";
        }
    }

    private static List<Object> asList(Object array)
    {
        if (array instanceof Object[]) return Arrays.asList((Object[]) array);

        List<Object> all = new ArrayList<>();

        for (int i = 0; i < Array.getLength(array); i++) all.add(Array.get(array, i));

        return all;
    }

    private static boolean unordered(Object o)
    {
        String name = o.getClass().getName();

        return name.contains("HashSet") && !name.contains("Linked") || name.contains("HashMap") && !name.contains("Linked");
    }

    private static String many(List<Object> all, int deep, String open, String close)
    {
        List<String> each = new ArrayList<>();

        for (Object x : all) each.add(x instanceof StringBuilder ? x.toString() : shown(x, deep + 1));

        if (close.endsWith("~")) Collections.sort(each);

        return (all.size() > 20 ? all.size() + ":" : "") + open + String.join(", ", each) + close.replace("~", "");
    }

    // ------------------------------------------------------------------------- what differs from one run to the next

    private static final Pattern TIME_SAID = Pattern.compile("\\b\\d+(\\.\\d+)? ?(ms|milliseconds)\\b");

    private static final Map<Pattern, String> VARIES = new LinkedHashMap<>();

    static
    {
        folder(System.getProperty("java.io.tmpdir"), "<tmp>");
        folder(System.getProperty("traincontrol.dataDir"), "<data>");
        folder(System.getProperty("user.dir"), "<root>");
        folder(System.getenv("TEMP"), "<tmp>");
        folder(System.getProperty("user.home"), "<home>");

        VARIES.put(Pattern.compile("(<tmp>[\\\\/]+[^\\\\/\"',;)\\]]*?)-?\\d{4,}"), "$1#");
        VARIES.put(Pattern.compile("(one|battery)-\\d+(-lane\\d+)?"), "<run>");
        VARIES.put(Pattern.compile("\\$\\$Lambda\\$\\d+/\\d+"), "\\$\\$Lambda");
        VARIES.put(Pattern.compile("@[0-9a-f]{5,8}\\b"), "@");
        VARIES.put(Pattern.compile("(?<=[A-Za-z_])\\$\\d+\\b"), "\\$");
        VARIES.put(Pattern.compile("(localhost|\\d+\\.\\d+\\.\\d+\\.\\d+):(?!15730|15731)\\d{4,5}\\b"), "$1:<port>");
        VARIES.put(Pattern.compile("\\b20[2-9]\\d-\\d\\d-\\d\\d[T _]\\d\\d[:.-]\\d\\d([:.-]\\d\\d)?([.,]\\d+)?"), "<time>");
        VARIES.put(Pattern.compile("\\b(1[6-9]\\d{11}|\\d{14,16})\\b"), "<time>");
        VARIES.put(Pattern.compile("\\b(Thread-|pool-|thread-)\\d+"), "$1#");
    }

    private static void folder(String path, String name)
    {
        if (path == null) return;

        Set<String> forms = new LinkedHashSet<>();

        try { forms.add(new File(path).getCanonicalPath()); } catch (IOException e) { /* the path as given does */ }

        forms.add(new File(path).getPath());

        for (String f : forms)
        {
            // Either slash, doubled or not (JSON), any case
            VARIES.put(Pattern.compile(Matcher.quoteReplacement(f).replaceAll("([^A-Za-z0-9\\\\/])", "\\\\$1").replaceAll("[\\\\/]+(?=[A-Za-z0-9])", "[\\\\\\\\/]+")
                .replaceAll("[\\\\/]+$", ""), Pattern.CASE_INSENSITIVE), name);
        }
    }

    private static String normal(String s)
    {
        for (Map.Entry<Pattern, String> e : VARIES.entrySet()) s = e.getKey().matcher(s).replaceAll(e.getValue());

        return s;
    }

    /** A long text by its start and a hash of all of it. */
    private static String cut(String s)
    {
        if (s.length() <= LONGEST) return s;

        try
        {
            byte[] h = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));

            return s.substring(0, LONGEST - 200) + " ..." + s.length() + " characters, " + String.format("%02x%02x%02x%02x%02x", h[0], h[1], h[2], h[3], h[4]);
        }
        catch (java.security.GeneralSecurityException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static String escape(String s)
    {
        return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static void write(String line)
    {
        synchronized (LOCK)
        {
            try { out.write(line + "\n"); } catch (IOException e) { throw new IllegalStateException(e); }
        }
    }

    // --------------------------------------------------------------------------------------- the claims, as TestNG goes

    private static Bucket around(String cls, String where)
    {
        return AROUND.computeIfAbsent(cls + "\t" + where, k -> new Bucket());
    }

    private static String classOf(ITestNGMethod m)
    {
        return m.getTestClass().getRealClass().getName();
    }

    @Override
    public void beforeInvocation(IInvokedMethod m, ITestResult r)
    {
        synchronized (LOCK)
        {
            ITestNGMethod t = m.getTestMethod();

            // What ran before any claim or setup was the class's own loading
            Bucket loading = AROUND.remove("?\t(setup)");

            lastClass = classOf(t);

            if (loading != null) AROUND.put(lastClass + "\t(setup)", loading);

            if (m.isTestMethod())
            {
                current = new Bucket();
                started = true;
            }
            else
            {
                current = around(lastClass, t.isBeforeMethodConfiguration() || t.isAfterMethodConfiguration() ? "(each)"
                    : t.isBeforeClassConfiguration() || t.isBeforeTestConfiguration() || t.isBeforeSuiteConfiguration()
                    || t.isBeforeGroupsConfiguration() ? "(setup)" : "(teardown)");
            }
        }
    }

    @Override
    public void afterInvocation(IInvokedMethod m, ITestResult r)
    {
        synchronized (LOCK)
        {
            Bucket b = current;

            current = null;

            if (b == null) return;

            if (m.isTestMethod()) claim(r, b);
            else ended(r, b);
        }
    }

    private static void ended(ITestResult r, Bucket b)
    {
        Throwable t = r.getThrowable();

        if (t instanceof SkipException || r.getStatus() == ITestResult.SKIP) b.status = "SKIP";
        else if (t != null || r.getStatus() == ITestResult.FAILURE) b.status = "FAIL";

        if (t != null && !b.status.equals("PASS")) b.why = cut(normal(shown(t, 0)));
    }

    private static void claim(ITestResult r, Bucket b)
    {
        if (!WRITTEN.add(r)) return;

        ended(r, b);

        StringBuilder key = new StringBuilder(r.getMethod().getMethodName());

        if (r.getParameters().length > 0) key.append(normal(shown(r.getParameters(), 0)));

        line(classOf(r.getMethod()), cut(key.toString()), b);
    }

    private static void line(String cls, String key, Bucket b)
    {
        b.flush();

        StringBuilder guards = new StringBuilder();

        for (int g : b.guards) guards.append(guards.length() > 0 ? " " : "").append(g);

        write("T\t" + cls + "\t" + escape(key) + "\t" + b.status + "\t" + escape(b.why) + "\t" + b.ids + "\t" + guards);

        try { out.flush(); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    /** A claim skipped before it began (its setup failed) is told only here. */
    @Override
    public void onTestSkipped(ITestResult r)
    {
        synchronized (LOCK)
        {
            if (!WRITTEN.contains(r))
            {
                r.setStatus(ITestResult.SKIP);
                claim(r, new Bucket());
            }
        }
    }

    @Override
    public void onExecutionFinish()
    {
        synchronized (LOCK)
        {
            for (Map.Entry<String, Bucket> e : AROUND.entrySet())
            {
                String[] k = e.getKey().split("\t");

                line(k[0], k[1], e.getValue());
            }

            write("E");

            try { out.flush(); } catch (IOException e) { throw new IllegalStateException(e); }
        }
    }

    @Override
    public void onExecutionStart() { }

    @Override
    public void onTestStart(ITestResult r) { }

    @Override
    public void onTestSuccess(ITestResult r) { }

    @Override
    public void onTestFailure(ITestResult r) { }

    @Override
    public void onTestFailedButWithinSuccessPercentage(ITestResult r) { }

    @Override
    public void onStart(ITestContext c) { }

    @Override
    public void onFinish(ITestContext c) { }
}
