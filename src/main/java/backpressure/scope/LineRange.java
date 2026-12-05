package backpressure.scope;

/** 1-based inclusive line range on the working-tree side of a diff. */
public record LineRange(long start, long end) {}
