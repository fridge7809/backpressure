package app;

/** The input files are invalid; the message explains why. */
final class InputException extends RuntimeException {
    InputException(String message) {
        super(message);
    }
}
