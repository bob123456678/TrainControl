import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.imageio.ImageIO;

/**
 * docs/tools/linuxvis.sh's comparison, run with Java 21 as a single file:
 * `java LinuxVis.java <windows dir> <linux dir> <baseline> <out dir> report|only|rebaseline|pairs`.  Pairs the component
 * trees support.LanguageFit wrote on each system, grades what differs (see linuxvis.sh), writes report.txt and a sheet
 * per A or B, and exits 1 on an A or B the baseline does not list, 2 when nothing pairs.
 */
public class LinuxVis
{
    static final int SLACK = 3;

    record Part(String path, String cls, Rectangle r, boolean shown, String family, String asked, int need, String icon,
        String text)
    {
        String simple()
        {
            return cls.substring(Math.max(cls.lastIndexOf('.'), cls.lastIndexOf('$')) + 1);
        }

        boolean clipped()
        {
            return need > r.width + SLACK;
        }

        boolean hasIcon()
        {
            return !icon.equals("-") && !icon.startsWith("-") && !icon.startsWith("0");
        }

        String iconName()
        {
            return icon.substring(icon.indexOf(':') + 1);
        }

        String label()
        {
            return simple() + (text.isEmpty() ? "" : " \"" + text + "\"") + " [" + path + "]";
        }
    }

    record Tree(int width, int height, Map<String, Part> parts)
    {
    }

    record Finding(String grade, String kind, String window, String path, String what, String shot, Rectangle onWindows,
        Rectangle onLinux)
    {
        String key()
        {
            return kind + "\t" + window + "\t" + path;
        }
    }

    public static void main(String[] args) throws Exception
    {
        File win = new File(args[0]), lin = new File(args[1]), baseline = new File(args[2]), out = new File(args[3]);
        String mode = args[4];
        Set<String> accepted = new LinkedHashSet<>();

        if (baseline.exists())
        {
            for (String line : Files.readAllLines(baseline.toPath()))
            {
                String[] f = line.split("\t");

                if (!line.startsWith("#") && f.length >= 3) accepted.add(f[0] + "\t" + f[1] + "\t" + f[2]);
            }
        }

        File[] listed = (mode.equals("only") ? lin : win).listFiles((d, n) -> n.endsWith(".tree.txt") && !n.startsWith("control"));
        Map<String, Finding> found = new LinkedHashMap<>();
        Map<String, String[]> moved = new TreeMap<>();
        List<String> unpaired = new ArrayList<>();
        int pairs = 0;

        java.util.Arrays.sort(listed == null ? new File[0] : listed);

        for (File one : listed == null ? new File[0] : listed)
        {
            File other = new File(mode.equals("only") ? win : lin, one.getName());

            if (!other.exists())
            {
                unpaired.add(one.getName());
                continue;
            }

            pairs++;
            String shot = one.getName().replace(".tree.txt", "");
            compare(shot, read(new File(win, one.getName())), read(new File(lin, one.getName())), found, moved);

            // "pairs": every pair side by side, for reading them all by eye
            if (mode.equals("pairs"))
            {
                new File(out, "pairs").mkdirs();
                sheet(new File(win, shot + ".png"), new File(lin, shot + ".png"), new Finding("", "pair", shot, "", "", shot,
                    null, null), "", new File(out, "pairs/" + shot + ".png"));
            }
        }

        int fits = fitLines(win, lin, found);

        out.mkdirs();
        File sheets = new File(out, mode.equals("only") ? "sheets-" + lin.getName() : "sheets");
        sheets.mkdirs();

        for (File old : sheets.listFiles()) old.delete();

        StringBuilder report = new StringBuilder(String.format("linuxvis: %d pairs of trees, %d lines in Linux's "
            + "fit lists, %d A or B (%d accepted by the baseline)%n%nletter  grade  window  what  [sheet]%n", pairs, fits, found.size(),
            found.keySet().stream().filter(accepted::contains).count()));
        int letter = 0, fresh = 0;

        for (Finding f : found.values())
        {
            boolean ok = accepted.contains(f.key());
            String name = ok ? "-" : badge(letter++);

            if (!ok)
            {
                fresh++;
                sheet(new File(win, f.shot + ".png"), new File(lin, f.shot + ".png"), f, name, new File(sheets, name + ".png"));
            }

            report.append(String.format("%-6s  %s  %s  %s: %s%s%n", name, f.grade, f.window, f.kind, f.what,
                ok ? "  (accepted)" : "  [" + new File(sheets, name + ".png").getName() + " of " + f.shot + "]"));
        }

        report.append(String.format("%nC (font metrics; never fail): per window, the components moved or resized, the "
            + "largest move, and where the tree first differs%n"));

        for (Map.Entry<String, String[]> e : moved.entrySet())
        {
            String[] n = e.getValue();

            report.append(String.format("   %-34s %4s moved, at most %s px: %s%s%n", e.getKey(), n[0], n[1], n[2],
                n[3].isEmpty() ? "" : "; " + n[3]));
        }

        for (String u : unpaired) report.append("UNPAIRED: ").append(u).append(System.lineSeparator());

        Files.write(new File(out, mode.equals("only") ? "report-" + lin.getName() + ".txt" : "report.txt").toPath(),
            report.toString().getBytes(StandardCharsets.UTF_8));
        System.out.print(report);

        if (mode.equals("rebaseline"))
        {
            StringBuilder base = new StringBuilder("# Accepted Linux differences (docs/tools/linuxvis.sh): kind, window, path, "
                + "then what it was.\n");

            for (Finding f : found.values()) base.append(f.key()).append("\t# ").append(f.grade).append(' ').append(f.what).append('\n');

            Files.write(baseline.toPath(), base.toString().getBytes(StandardCharsets.UTF_8));
            System.exit(0);
        }

        if (pairs == 0 || (!unpaired.isEmpty() && !mode.equals("only"))) System.exit(2);

        System.exit(fresh > 0 ? 1 : 0);
    }

    /**
     * The fit classes' own findings (`*-clipped.txt`, which also measure table headings, menus and tab titles): each line
     * Linux has and Windows does not, its pixel counts aside, is an A.  Returns how many lines Linux had.
     */
    static int fitLines(File win, File lin, Map<String, Finding> found) throws Exception
    {
        int lines = 0;
        File[] files = lin.listFiles((d, n) -> n.endsWith("-clipped.txt") || n.equals("clipped.txt"));

        for (File f : files == null ? new File[0] : files)
        {
            File other = new File(win, f.getName());
            List<String> onWindows = other.exists() ? Files.readAllLines(other.toPath(), StandardCharsets.UTF_8) : List.of();
            String language = "";

            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8))
            {
                // Entries sit under a "== <language>" heading; the totals after the first other line are not entries.
                if (line.startsWith("== ")) language = line.substring(3).split(" ")[0];
                else if (!line.startsWith("   ")) language = "";

                // A component's own text the trees already compare; these add headings, menus and tab titles.
                if (language.isEmpty() || !line.startsWith("   ") || line.startsWith("    ")
                    || line.trim().matches("(\\S+: )?J[A-Z]\\w*  text needs.*")) continue;

                String bare = line.replaceAll("\\d+px", "#px");
                String lang = language;

                lines++;

                if (onWindows.stream().anyMatch(w -> w.replaceAll("\\d+px", "#px").equals(bare))) continue;

                String window = (line.trim().contains(": ") && !line.trim().startsWith("JLabel")
                    ? line.trim().substring(0, line.trim().indexOf(": ")) : "window") + "-" + lang;
                String shot = new File(lin, window + ".png").exists() ? window : window + "-1";

                add(found, new Finding("A", "fit", window, bare.trim(),
                    line.trim() + " (" + f.getName() + ")", shot, null, null));
            }
        }

        return lines;
    }

    static Tree read(File file) throws Exception
    {
        List<String> lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        String[] head = lines.get(0).split("\t");
        Map<String, Part> parts = new LinkedHashMap<>();

        for (String line : lines.subList(1, lines.size()))
        {
            String[] f = line.split("\t", -1);
            String[] r = f[2].split(",");
            String[] font = f[4].split("\\|");

            parts.put(f[0], new Part(f[0], f[1], new Rectangle(Integer.parseInt(r[0]), Integer.parseInt(r[1]),
                Integer.parseInt(r[2]), Integer.parseInt(r[3])), f[3].equals("1"), font[0], font.length > 1 ? font[1] : "-",
                Integer.parseInt(f[5]), f[6], f.length > 7 ? f[7] : ""));
        }

        return new Tree(Integer.parseInt(head[1]), Integer.parseInt(head[2]), parts);
    }

    /** Same class at the same path on both systems, so the Windows part is the Linux part's counterpart; else null. */
    static Part twin(Tree w, Part p)
    {
        Part q = w.parts.get(p.path);

        return q != null && q.cls.equals(p.cls) && q.text.isEmpty() == p.text.isEmpty() ? q : null;
    }

    static void compare(String shot, Tree w, Tree l, Map<String, Finding> found, Map<String, String[]> notes)
    {
        String window = shot.replaceAll("-\\d+$", "");
        Part paneW = w.parts.get(""), paneL = l.parts.get("");

        // The content pane, not the frame: Xvfb has no window manager to draw a title bar and borders.
        if (paneL.r.width - paneW.r.width > Math.max(40, paneW.r.width / 10)
            || paneL.r.height - paneW.r.height > Math.max(40, paneW.r.height / 10))
        {
            add(found, new Finding("B", "size", window, "#window", "the window's content is " + paneL.r.width + "x"
                + paneL.r.height + " on Linux, " + paneW.r.width + "x" + paneW.r.height + " on Windows", shot, null, null));
        }

        List<Part> leavesL = new ArrayList<>();
        String[] note = notes.computeIfAbsent(window, k -> new String[] {"0", "0", "", ""});

        for (Part p : l.parts.values())
        {
            Part q = twin(w, p);

            // A tree of another shape is a wrap into more or fewer lines, or a component one system adds by design.
            if (q == null && note[3].isEmpty()) note[3] = "tree differs from " + p.label();

            if (!p.shown || p.simple().equals("LayoutLabel") || p.simple().equals("StationCaption")) continue;

            int d = q == null ? 0 : Math.max(Math.max(Math.abs(p.r.x - q.r.x), Math.abs(p.r.y - q.r.y)),
                Math.max(Math.abs(p.r.width - q.r.width), Math.abs(p.r.height - q.r.height)));

            if (d > 0) note[0] = String.valueOf(Integer.parseInt(note[0]) + 1);

            if (d > Integer.parseInt(note[1]))
            {
                note[1] = String.valueOf(d);
                note[2] = p.label();
            }

            boolean clippedOnWindows = q != null && q.need >= 0 && q.clipped();

            if (p.need >= 0 && p.clipped() && !clippedOnWindows)
            {
                add(found, new Finding("A", "clipped", window, p.path, p.label() + " needs " + p.need + " px, has "
                    + p.r.width + (q == null ? "" : " (Windows: " + q.need + " of " + q.r.width + ")"), shot,
                    q == null ? null : q.r, p.r));
            }

            Part edge = p.text.isEmpty() ? null : cutBy(l, p, paneL);

            if (edge != null && !(q != null && cutBy(w, q, paneW) != null))
            {
                add(found, new Finding("A", "cut", window, p.path, p.label() + " reaches past the edge of "
                    + (edge == paneL ? "the window" : edge.label()) + " (" + p.r.x + "," + p.r.y + " " + p.r.width + "x"
                    + p.r.height + " in " + edge.r.x + "," + edge.r.y + " " + edge.r.width + "x" + edge.r.height + ")", shot,
                    q == null ? null : q.r, p.r));
            }

            if (q != null && q.hasIcon() && p.hasIcon() && !q.iconName().equals(p.iconName()))
            {
                add(found, new Finding("B", "icon", window, p.path, p.label() + " shows " + p.iconName() + ", Windows "
                    + q.iconName(), shot, q.r, p.r));
            }

            if (q != null && q.hasIcon() && !p.hasIcon())
            {
                add(found, new Finding("B", "icon", window, p.path, p.label() + " has no icon (Windows: " + q.icon + ")",
                    shot, q.r, p.r));
            }

            if (q != null && !p.family.equals(q.family) && q.family.equalsIgnoreCase(q.asked) && p.asked.equals(q.asked))
            {
                add(found, new Finding("B", "font", window, "font:" + p.asked, "\"" + p.asked + "\" fell back to "
                    + p.family + ", e.g. " + p.label(), shot, q.r, p.r));
            }

            if (p.r.width > 0 && p.r.height > 0 && leaf(l, p.path)) leavesL.add(p);
        }

        for (int i = 0; i < leavesL.size(); i++)
        {
            Part a = leavesL.get(i), qa = twin(w, a);
            Rectangle ra = seen(l, a);

            for (int j = i + 1; j < leavesL.size(); j++)
            {
                Part b = leavesL.get(j), qb = twin(w, b);
                Rectangle both = ra.intersection(seen(l, b));

                if (both.width <= SLACK || both.height <= SLACK) continue;

                Rectangle onW = qa == null || qb == null ? new Rectangle() : seen(w, qa).intersection(seen(w, qb));

                if (onW.width > SLACK && onW.height > SLACK) continue;

                add(found, new Finding("A", "overlap", window, a.path + "|" + b.path, a.label() + " overlaps "
                    + b.label() + " by " + both.width + "x" + both.height + " px", shot, qa == null ? null : qa.r, both));
            }
        }
    }

    static void add(Map<String, Finding> found, Finding f)
    {
        found.putIfAbsent(f.key(), f);
    }

    /**
     * What cuts a component off: the first container above it that it reaches past (a tab's page past its tabbed pane),
     * or the window; null when it fits, or once a scroll viewport is above it.
     */
    static Part cutBy(Tree t, Part p, Part pane)
    {
        for (String at = p.path; at.contains("."); )
        {
            at = at.substring(0, at.lastIndexOf('.'));
            Part a = t.parts.get(at);

            if (a != null && a.simple().equals("JViewport")) return null;

            if (a != null && past(p.r, a.r)) return a;
        }

        return past(p.r, new Rectangle(0, 0, pane.r.width, pane.r.height)) ? pane : null;
    }

    static boolean past(Rectangle r, Rectangle in)
    {
        return r.x + r.width > in.x + in.width + SLACK || r.y + r.height > in.y + in.height + SLACK || r.x < in.x - SLACK
            || r.y < in.y - SLACK;
    }

    /** The nearest scroll viewport above a path, or null. */
    static Part viewport(Tree t, String path)
    {
        for (String at = path; at.contains("."); )
        {
            at = at.substring(0, at.lastIndexOf('.'));
            Part p = t.parts.get(at);

            if (p != null && p.simple().equals("JViewport")) return p;
        }

        return null;
    }

    /** What of a component can be seen: its bounds cut to every viewport above it. */
    static Rectangle seen(Tree t, Part p)
    {
        Rectangle r = new Rectangle(p.r);

        for (String at = p.path; at.contains("."); )
        {
            at = at.substring(0, at.lastIndexOf('.'));
            Part v = t.parts.get(at);

            if (v != null && v.simple().equals("JViewport")) r = r.intersection(v.r);
        }

        return r;
    }

    /** A shown component with no shown child and something of its own to show: text, an icon or an input. */
    static boolean leaf(Tree t, String path)
    {
        Part p = t.parts.get(path);

        for (Part c : t.parts.values())
        {
            if (c.path.startsWith(path + ".") && c.shown && c.path.lastIndexOf('.') == path.length()) return false;
        }

        return !p.text.isEmpty() || p.hasIcon() || p.cls.matches(".*\\.(JTextField|JComboBox|JSpinner|JCheckBox|JRadioButton|JSlider|JTextArea|JFormattedTextField)$");
    }

    static String badge(int n)
    {
        return n < 26 ? String.valueOf((char) ('A' + n)) : badge(n / 26 - 1) + (char) ('A' + n % 26);
    }

    /** Windows left, Linux right, the component outlined on both, a letter and the finding over them. */
    static void sheet(File winPng, File linPng, Finding f, String letter, File to) throws Exception
    {
        BufferedImage a = winPng.exists() ? ImageIO.read(winPng) : new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        BufferedImage b = linPng.exists() ? ImageIO.read(linPng) : new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        int top = 64;
        BufferedImage s = new BufferedImage(a.getWidth() + b.getWidth() + 30, Math.max(a.getHeight(), b.getHeight()) + top + 10,
            BufferedImage.TYPE_INT_RGB);
        Graphics2D g = s.createGraphics();

        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, s.getWidth(), s.getHeight());
        g.drawImage(a, 10, top, null);
        g.drawImage(b, a.getWidth() + 20, top, null);
        g.setColor(new Color(200, 30, 30));
        g.setStroke(new BasicStroke(3));

        if (f.onWindows != null) g.drawRect(10 + f.onWindows.x - 2, top + f.onWindows.y - 2, f.onWindows.width + 4, f.onWindows.height + 4);

        if (f.onLinux != null) g.drawRect(a.getWidth() + 20 + f.onLinux.x - 2, top + f.onLinux.y - 2, f.onLinux.width + 4, f.onLinux.height + 4);

        g.fillOval(8, 6, 40, 40);
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, letter.length() > 1 ? 16 : 22));
        g.drawString(letter, letter.length() > 1 ? 13 : 20, 34);
        g.setColor(Color.BLACK);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 13));
        g.drawString(f.grade + "  " + f.window + "  (" + f.shot + "): Windows left, Linux right", 58, 22);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        g.drawString(f.kind + ": " + (f.what.length() > 220 ? f.what.substring(0, 217) + "..." : f.what), 58, 42);
        g.dispose();
        ImageIO.write(s, "png", to);
    }
}
