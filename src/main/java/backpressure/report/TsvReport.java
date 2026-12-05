package backpressure.report;

import java.io.PrintStream;
import java.util.List;

/**
 * Default output: {@code ok} when nothing to report, else a header row plus one tab-separated row per finding. The
 * {@code change} column is {@code before→after} for a modified method and the bare value for a new one. Skipped and
 * note rows leave method and line empty, put {@code skipped}/{@code note} in the metric column and the text in the
 * change column. A fragmentation row puts {@code fragmentation} in the metric column and {@code <n> helpers} in the
 * change column. Under {@code --all}, a row whose rule did not fire shows the rule in parentheses: {@code (>15)}.
 */
public final class TsvReport {
    static final String HEADER = "file\tmethod\tline\tmetric\tchange\trule";

    private TsvReport() {}

    public static void write(List<Finding> findings, PrintStream out) {
        if (findings.isEmpty()) {
            out.print("ok\n");
            return;
        }
        var sb = new StringBuilder(HEADER).append('\n');
        for (var f : findings) {
            switch (f) {
                case Finding.Flag x -> sb.append(String.join("\t", x.file(), x.method(), Long.toString(x.line()),
                        x.metric().key, (x.before().isPresent() ? x.before().getAsInt() + "→" : "") + x.after(),
                        x.fired() ? x.rule() : "(" + x.rule() + ")"));
                case Finding.Fragmentation x -> sb.append(String.join("\t", x.file(), x.method(), Long.toString(x.line()),
                        Finding.Fragmentation.METRIC, x.helpers() + " helpers", x.rule()));
                case Finding.Skipped s -> sb.append(String.join("\t", s.file(), "", "", "skipped", clean(s.reason()), ""));
                case Finding.Note n -> sb.append(String.join("\t", n.file(), "", "", "note", clean(n.text()), ""));
            }
            sb.append('\n');
        }
        out.print(sb);
    }

    private static String clean(String s) {
        return s.replaceAll("[\t\r\n]+", " ");
    }
}
