package app;

/** Malformed command line: reported on stderr with exit code 2. */
final class UsageException extends Exception {
    UsageException(String message) {
        super(message);
    }
}
