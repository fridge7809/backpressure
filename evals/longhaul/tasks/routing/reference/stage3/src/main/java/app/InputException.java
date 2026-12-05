package app;

/** Invalid input or a rejected request: reported on stderr with exit code 1. */
final class InputException extends Exception {
    InputException(String message) {
        super(message);
    }
}
