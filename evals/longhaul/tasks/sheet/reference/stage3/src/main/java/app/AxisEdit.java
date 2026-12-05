package app;

/** A row or column insertion or deletion, described by how it moves a span [first, last] of positions on its axis. */
@FunctionalInterface
interface AxisEdit {
    /** The span's new bounds, or null when the span is deleted or pushed past the sheet's limit. */
    int[] apply(int first, int last);

    /** Inserts a position before {@code at}: spans at or after it move, spans across it grow. */
    static AxisEdit insert(int at, int limit) {
        return (first, last) -> {
            int newLast = at <= last ? last + 1 : last;
            if (newLast > limit) return null;
            return new int[] {at <= first ? first + 1 : first, newLast};
        };
    }

    /** Deletes position {@code at}: spans after it move back, spans across it shrink, a span of just it vanishes. */
    static AxisEdit delete(int at) {
        return (first, last) -> {
            if (at < first) return new int[] {first - 1, last - 1};
            if (at > last) return new int[] {first, last};
            return first == last ? null : new int[] {first, last - 1};
        };
    }
}
