package backpressure.config;

import backpressure.metrics.Metric;
import backpressure.rules.Rule;
import backpressure.rules.Rules;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.PatternSyntaxException;

/**
 * Layered {@link Properties} config (FR-6, docs/config.md). Layers, highest first: {@code --config}, the repo-local
 * {@code <git-dir>/backpressure.properties}, {@code ~/.config/backpressure/backpressure.properties}, and the shipped
 * defaults resource. Layers merge per key; unknown keys are errors.
 *
 * <p>Keys: {@code <metric>.<field>} with field {@code threshold|deadband|floor|enabled}; {@code fragmentation.helpers}
 * and {@code fragmentation.maxCognitive}; {@code path.<glob>.<metric>.<field>} and {@code path.<glob>.exclude}.
 */
public final class Config implements Rules {
    public static final String FILE_NAME = "backpressure.properties";
    /** The path for a file outside any repo: no path override applies to it. */
    public static final String NO_REPO_PATH = "";
    public static final String FRAGMENTATION_HELPERS = "fragmentation.helpers";
    public static final String FRAGMENTATION_MAX_COGNITIVE = "fragmentation.maxCognitive";
    private static final String PATH = "path.";
    private static final String EXCLUDE = "exclude";
    private static final List<String> RULE_FIELDS = List.of("threshold", "deadband", "floor", "enabled");

    /** One {@code path.<glob>.*} group. {@code settings} maps {@code <metric>.<field>} or {@code exclude} to a value. */
    private record PathOverride(String glob, PathMatcher matcher, Map<String, String> settings) {}

    private final Map<String, String> global;
    private final List<PathOverride> overrides; // most specific first

    private Config(Map<String, String> merged) {
        global = new HashMap<>();
        var byGlob = new TreeMap<String, Map<String, String>>();
        merged.forEach((k, v) -> {
            var key = Key.parse(k);
            if (key.glob() == null) global.put(key.setting(), v);
            else byGlob.computeIfAbsent(key.glob(), g -> new HashMap<>()).put(key.setting(), v);
        });
        var fs = FileSystems.getDefault();
        overrides = byGlob.entrySet().stream()
                .map(e -> new PathOverride(e.getKey(), fs.getPathMatcher("glob:" + e.getKey()), e.getValue()))
                .sorted(Comparator.comparingInt((PathOverride o) -> -o.glob().length()).thenComparing(PathOverride::glob))
                .toList();
    }

    /** The shipped defaults alone. */
    public static Config shipped() {
        try {
            return new Config(parse("shipped defaults", shippedText()));
        } catch (ConfigException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @param explicit {@code --config}; must exist
     * @param gitDir the repo's git dir, when in a repo
     * @param home the home directory; empty skips the machine-wide file (tests and embedding)
     */
    public static Config load(Optional<Path> explicit, Optional<Path> gitDir, Optional<Path> home) throws ConfigException {
        var merged = new TreeMap<>(parse("shipped defaults", shippedText()));
        var machine = home.map(h -> h.resolve(".config/backpressure").resolve(FILE_NAME));
        for (var layer : List.of(machine, gitDir.map(Config::repoLocalFile))) {
            if (layer.isPresent() && Files.isRegularFile(layer.get())) merged.putAll(parseFile(layer.get()));
        }
        if (explicit.isPresent()) merged.putAll(parseFile(explicit.get()));
        return new Config(merged);
    }

    /** The repo-local layer: where {@code calibrate} writes. */
    public static Path repoLocalFile(Path gitDir) {
        return gitDir.resolve(FILE_NAME);
    }

    /**
     * Sets {@code <metric>.threshold} for each entry in {@code file}, keeping every other key, and writes the keys
     * sorted. Creates the file and its parent directories when missing.
     */
    public static void writeThresholds(Path file, Map<Metric, Integer> thresholds) throws ConfigException {
        var entries = new TreeMap<String, String>();
        if (Files.isRegularFile(file)) entries.putAll(parseFile(file));
        thresholds.forEach((m, t) -> entries.put(m.key + ".threshold", Integer.toString(t)));
        var out = new StringBuilder("# backpressure config (docs/config.md)\n");
        entries.forEach((k, v) -> out.append(escape(k, v)));
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, out);
        } catch (IOException e) {
            throw new ConfigException("cannot write " + file + ": " + e.getMessage());
        }
    }

    @Override
    public Rule ruleFor(String repoPath, Metric metric) {
        var matching = matching(repoPath);
        int threshold = Integer.parseInt(lookup(matching, metric.key + ".threshold").orElseThrow());
        int deadBand = Integer.parseInt(lookup(matching, metric.key + ".deadband").orElseThrow());
        int floor = lookup(matching, metric.key + ".floor").map(Integer::parseInt).orElse(Rule.defaultFloor(threshold));
        boolean enabled = lookup(matching, metric.key + ".enabled").map(Boolean::parseBoolean).orElse(true);
        return new Rule(threshold, deadBand, floor, enabled);
    }

    /** An excluded path is not analyzed at all. */
    public boolean excluded(String repoPath) {
        return matching(repoPath).stream().map(o -> o.settings().get(EXCLUDE)).filter(v -> v != null)
                .findFirst().map(Boolean::parseBoolean).orElse(false);
    }

    /** N: the minimum count of new single-use private helpers under one caller that flags (ticket 07). */
    public int fragmentationHelpers() {
        return Integer.parseInt(global.get(FRAGMENTATION_HELPERS));
    }

    /** k: the maximum cognitive complexity of a helper that counts toward N (ticket 07). */
    public int fragmentationMaxCognitive() {
        return Integer.parseInt(global.get(FRAGMENTATION_MAX_COGNITIVE));
    }

    private List<PathOverride> matching(String repoPath) {
        if (repoPath.isEmpty()) return List.of();
        var p = Path.of(repoPath);
        return overrides.stream().filter(o -> o.matcher().matches(p)).toList();
    }

    /** The most specific matching glob that sets {@code setting}, else the global value. */
    private Optional<String> lookup(List<PathOverride> matching, String setting) {
        for (var o : matching) {
            var v = o.settings().get(setting);
            if (v != null) return Optional.of(v);
        }
        return Optional.ofNullable(global.get(setting));
    }

    /** A validated key: {@code glob} is null for a global key; {@code setting} is {@code <metric>.<field>}, etc. */
    private record Key(String glob, String setting) {
        static Key parse(String key) {
            if (!key.startsWith(PATH)) return new Key(null, key);
            var rest = key.substring(PATH.length());
            if (rest.endsWith("." + EXCLUDE)) return new Key(rest.substring(0, rest.length() - EXCLUDE.length() - 1), EXCLUDE);
            int field = rest.lastIndexOf('.');
            int metric = field < 0 ? -1 : rest.lastIndexOf('.', field - 1);
            if (metric <= 0) return new Key(rest, "");
            return new Key(rest.substring(0, metric), rest.substring(metric + 1));
        }
    }

    private static Map<String, String> parseFile(Path file) throws ConfigException {
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException e) {
            throw new ConfigException("cannot read config " + file + ": " + e.getMessage());
        }
        return parse(file.toString(), text);
    }

    private static Map<String, String> parse(String source, String text) throws ConfigException {
        var props = new Properties();
        try {
            props.load(new StringReader(text));
        } catch (IOException | IllegalArgumentException e) {
            throw new ConfigException("bad config " + source + ": " + e.getMessage());
        }
        var out = new TreeMap<String, String>();
        for (var name : props.stringPropertyNames()) {
            var value = props.getProperty(name).strip();
            var problem = validate(name, value);
            if (problem != null) throw new ConfigException("bad config " + source + ": " + name + "=" + value + ": " + problem);
            out.put(name, value);
        }
        return out;
    }

    /** @return why the entry is invalid, or null */
    private static String validate(String name, String value) {
        if (name.equals(FRAGMENTATION_HELPERS) || name.equals(FRAGMENTATION_MAX_COGNITIVE)) {
            return integer(value, name.equals(FRAGMENTATION_HELPERS) ? 1 : 0);
        }
        var key = Key.parse(name);
        if (key.glob() != null) {
            if (key.glob().isEmpty()) return "empty glob";
            try {
                FileSystems.getDefault().getPathMatcher("glob:" + key.glob());
            } catch (PatternSyntaxException e) {
                return "bad glob: " + e.getDescription();
            }
            if (key.setting().equals(EXCLUDE)) return bool(value);
        }
        int dot = key.setting().indexOf('.');
        if (dot < 0) return "unknown key";
        var metric = key.setting().substring(0, dot);
        var field = key.setting().substring(dot + 1);
        if (java.util.Arrays.stream(Metric.values()).noneMatch(m -> m.key.equals(metric))) return "unknown metric " + metric;
        if (!RULE_FIELDS.contains(field)) return "unknown field " + field + " (expected one of " + RULE_FIELDS + ")";
        return field.equals("enabled") ? bool(value) : integer(value, 0);
    }

    private static String integer(String value, int min) {
        try {
            return Integer.parseInt(value) >= min ? null : "must be at least " + min;
        } catch (NumberFormatException e) {
            return "not an integer";
        }
    }

    private static String bool(String value) {
        return value.equals("true") || value.equals("false") ? null : "expected true or false";
    }

    private static String escape(String key, String value) {
        var one = new Properties();
        one.setProperty(key, value);
        var w = new StringWriter();
        try {
            one.store(w, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return w.toString().lines().filter(l -> !l.startsWith("#")).findFirst().orElseThrow() + "\n";
    }

    private static String shippedText() {
        try (InputStream in = Config.class.getResourceAsStream("defaults.properties")) {
            if (in == null) throw new IllegalStateException("shipped defaults missing from the jar");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
