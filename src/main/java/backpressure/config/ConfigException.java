package backpressure.config;

/** A missing, unreadable, or malformed config file. The message is one line; the CLI exits 2. */
public final class ConfigException extends Exception {
    public ConfigException(String message) {
        super(message.replace('\n', ' '));
    }
}
