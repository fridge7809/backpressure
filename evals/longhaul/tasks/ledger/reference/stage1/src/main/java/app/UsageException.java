package app;

/** Malformed command line: exit code 2. */
final class UsageException extends RuntimeException {
    UsageException(String message) { super(message); }
}
