package app;

/** Invalid value or an operation the domain rejects: exit code 1. */
final class LedgerException extends RuntimeException {
    LedgerException(String message) { super(message); }
}
