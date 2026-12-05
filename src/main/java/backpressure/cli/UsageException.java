package backpressure.cli;

/** Bad arguments or unreadable input: a tool error, exit 2. */
final class UsageException extends Exception {
    UsageException(String message) {
        super(message);
    }
}
