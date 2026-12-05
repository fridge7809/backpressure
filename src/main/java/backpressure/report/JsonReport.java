package backpressure.report;

import java.io.PrintStream;
import java.util.List;

/**
 * {@code --format json}: an array with one object per line and keys in a fixed order; {@code []} when nothing to
 * report.
 * <ul>
 *   <li>{@code {"kind":"flag","file","method","line","metric","before","after","rule","flagged"}}: {@code before} is
 *       null for a new method and
 *       for fragmentation, where {@code after} is the helper count; {@code flagged} is false only for {@code --all} rows whose rule did not fire.
 *   <li>{@code {"kind":"skipped","file","reason"}}
 *   <li>{@code {"kind":"note","file","text"}}
 * </ul>
 */
public final class JsonReport {
    private JsonReport() {}

    public static void write(List<Finding> findings, PrintStream out) {
        if (findings.isEmpty()) {
            out.print("[]\n");
            return;
        }
        var sb = new StringBuilder("[\n");
        for (int i = 0; i < findings.size(); i++) {
            switch (findings.get(i)) {
                case Finding.Flag x -> {
                    sb.append("{\"kind\":\"flag\",\"file\":");
                    str(sb, x.file()).append(",\"method\":");
                    str(sb, x.method()).append(",\"line\":").append(x.line()).append(",\"metric\":");
                    str(sb, x.metric().key).append(",\"before\":")
                            .append(x.before().isPresent() ? Integer.toString(x.before().getAsInt()) : "null")
                            .append(",\"after\":").append(x.after()).append(",\"rule\":");
                    str(sb, x.rule()).append(",\"flagged\":").append(x.fired()).append('}');
                }
                case Finding.Fragmentation x -> {
                    sb.append("{\"kind\":\"flag\",\"file\":");
                    str(sb, x.file()).append(",\"method\":");
                    str(sb, x.method()).append(",\"line\":").append(x.line()).append(",\"metric\":");
                    str(sb, Finding.Fragmentation.METRIC).append(",\"before\":null,\"after\":").append(x.helpers())
                            .append(",\"rule\":");
                    str(sb, x.rule()).append(",\"flagged\":true}");
                }
                case Finding.Skipped s -> {
                    sb.append("{\"kind\":\"skipped\",\"file\":");
                    str(sb, s.file()).append(",\"reason\":");
                    str(sb, s.reason()).append('}');
                }
                case Finding.Note n -> {
                    sb.append("{\"kind\":\"note\",\"file\":");
                    str(sb, n.file()).append(",\"text\":");
                    str(sb, n.text()).append('}');
                }
            }
            sb.append(i + 1 < findings.size() ? ",\n" : "\n");
        }
        out.print(sb.append("]\n"));
    }

    /** Appends {@code s} as a JSON string (RFC 8259): quote, backslash and control characters escaped. */
    static StringBuilder str(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.append('"');
    }
}
