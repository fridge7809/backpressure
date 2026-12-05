package backpressure.report;

import java.io.PrintStream;
import java.util.List;

/** Default output: `ok` when nothing to report, else a header row plus one tab-separated row per finding. */
public final class TsvReport {
    static final String HEADER = "file\tmethod\tline\tmetric\tafter\tthreshold";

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
                        x.metric(), Integer.toString(x.after()), Integer.toString(x.threshold())));
                case Finding.Skipped s -> sb.append(String.join("\t", s.file(), "", "", "skipped", clean(s.reason()), ""));
            }
            sb.append('\n');
        }
        out.print(sb);
    }

    private static String clean(String s) {
        return s.replaceAll("[\t\r\n]+", " ");
    }
}
