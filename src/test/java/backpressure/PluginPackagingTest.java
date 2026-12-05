package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Shape of the shipped plugin (FR-9, FR-12, D-6, D-10). Runs from the repo root (Maven basedir). */
class PluginPackagingTest {
    static final Path PLUGIN = Path.of("plugin");
    static final Path SKILL = PLUGIN.resolve("skills/backpressure/SKILL.md");

    /**
     * Digits the skill may contain: the documented `change` example, exit codes, and the JDK
     * prerequisite. Anything else with a digit (a threshold like `>15`, "cognitive 20", "5 helpers")
     * fails. Thresholds live only in config (D-6).
     */
    static final List<String> ALLOWED_NUMBERS = List.of("10→25", "exit 0", "Exit 1", "Exit 2", "JDK 21+");

    @Test
    void skillContainsNoThresholdNumbers() throws IOException {
        String text = Files.readString(SKILL);
        for (String allowed : ALLOWED_NUMBERS) text = text.replace(allowed, "");
        Matcher m = Pattern.compile(".{0,20}\\d.{0,20}").matcher(text);
        assertTrue(!m.find(), () -> "number in SKILL.md: \"" + m.group() + "\"");
    }

    @Test
    void skillCallsLauncherRelativeToSkillDirectory() throws IOException {
        String text = Files.readString(SKILL);
        assertTrue(text.contains("scripts/backpressure check"));
        assertTrue(Files.isExecutable(SKILL.resolveSibling("scripts/backpressure")));
    }

    @Test
    void pluginHasNoHooksAndNoBinDirectory() throws IOException {
        try (Stream<Path> paths = Files.walk(PLUGIN)) {
            List<Path> bad = paths.filter(p -> {
                        String name = p.getFileName().toString();
                        return (Files.isDirectory(p) && (name.equals("bin") || name.equals("hooks")))
                                || name.equals("hooks.json");
                    })
                    .toList();
            assertEquals(List.of(), bad);
        }
        for (String manifest : List.of(".claude-plugin/plugin.json", ".codex-plugin/plugin.json")) {
            String json = Files.readString(PLUGIN.resolve(manifest));
            assertTrue(!json.contains("\"hooks\""), manifest + " declares hooks");
        }
    }

    @Test
    void bothManifestsAgreeOnNameAndVersion() throws IOException {
        String claude = Files.readString(PLUGIN.resolve(".claude-plugin/plugin.json"));
        String codex = Files.readString(PLUGIN.resolve(".codex-plugin/plugin.json"));
        Pattern version = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");
        Matcher a = version.matcher(claude), b = version.matcher(codex);
        assertTrue(a.find() && b.find());
        assertEquals(a.group(1), b.group(1));
        assertTrue(Files.readString(Path.of(".agents/plugins/marketplace.json")).contains("\"./plugin\""));
        assertTrue(Files.readString(Path.of(".claude-plugin/marketplace.json")).contains("\"./plugin\""));
    }
}
