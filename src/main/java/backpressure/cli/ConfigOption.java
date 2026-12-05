package backpressure.cli;

import backpressure.config.Config;
import backpressure.config.ConfigException;
import java.nio.file.Path;
import java.util.Optional;

/** The {@code --config <file>} option shared by check and calibrate, and loading the layered config it names. */
final class ConfigOption {
    static final String FLAG = "--config";

    private ConfigOption() {}

    /** The value after {@code --config} at {@code args[i]}. */
    static String value(String[] args, int i) throws UsageException {
        if (i + 1 == args.length) throw new UsageException("--config needs a file\n" + Main.USAGE);
        return args[i + 1];
    }

    /** Loads the config layers; a bad config file is a usage error (exit 2). */
    static Config load(Optional<String> config, Path cwd, Optional<Path> gitDir, Optional<Path> home) throws UsageException {
        try {
            return Config.load(config.map(cwd::resolve), gitDir, home);
        } catch (ConfigException e) {
            throw new UsageException(e.getMessage());
        }
    }
}
