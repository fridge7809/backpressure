package backpressure.scope;

/** The diff scope can't be resolved (not a repo, bad ref, git missing): a tool error, exit 2. */
public final class ScopeException extends Exception {
    public ScopeException(String message) {
        super(message);
    }
}
