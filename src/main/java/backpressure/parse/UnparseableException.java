package backpressure.parse;

/** The source has syntax errors; callers report the file as skipped. */
public final class UnparseableException extends Exception {
    public UnparseableException(String reason) {
        super(reason);
    }
}
