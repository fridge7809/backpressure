package backpressure.scope;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Runs the git CLI in one directory. Non-zero exits become {@link ScopeException} with git's first stderr line. */
final class Git {
    record Result(int exit, byte[] out, String err) {
        String text() {
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    private final Path dir;

    Git(Path dir) {
        this.dir = dir;
    }

    String run(String... args) throws ScopeException {
        return runWithInput(null, args).text();
    }

    Result runWithInput(byte[] stdin, String... args) throws ScopeException {
        var r = tryRun(stdin, args);
        if (r.exit() != 0) {
            var first = r.err().lines().findFirst().orElse("exit " + r.exit()).replaceFirst("^(fatal|error): ", "");
            throw new ScopeException("git " + args[0] + ": " + first);
        }
        return r;
    }

    Result tryRun(byte[] stdin, String... args) throws ScopeException {
        var cmd = new ArrayList<String>(List.of("git", "-c", "core.quotePath=false"));
        cmd.addAll(List.of(args));
        try {
            var p = new ProcessBuilder(cmd).directory(dir.toFile()).start();
            var errBuf = new ByteArrayOutputStream();
            var errThread = Thread.ofVirtual().start(() -> drain(p.getErrorStream(), errBuf));
            if (stdin != null) {
                var writer = Thread.ofVirtual().start(() -> {
                    try (var in = p.getOutputStream()) {
                        in.write(stdin);
                    } catch (IOException ignored) {
                        // git exited early; its exit code reports why
                    }
                });
                var out = p.getInputStream().readAllBytes();
                writer.join();
                return finish(p, out, errThread, errBuf);
            }
            p.getOutputStream().close();
            var out = p.getInputStream().readAllBytes();
            return finish(p, out, errThread, errBuf);
        } catch (IOException e) {
            throw new ScopeException("cannot run git: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ScopeException("interrupted running git");
        }
    }

    private static Result finish(Process p, byte[] out, Thread errThread, ByteArrayOutputStream errBuf) throws InterruptedException {
        int exit = p.waitFor();
        errThread.join();
        return new Result(exit, out, errBuf.toString(StandardCharsets.UTF_8));
    }

    private static void drain(InputStream in, ByteArrayOutputStream into) {
        try (in) {
            in.transferTo(into);
        } catch (IOException ignored) {
            // stderr is diagnostic only
        }
    }
}
