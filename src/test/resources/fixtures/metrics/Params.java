// Parameter count: declared parameters; 0 for initializers (docs/metrics.md).
// expect params none 0
// expect params three 3
// expect params varargs 2
// expect params Params 1
// expect params <init> 0
// expect params Point.Point 2
// expect params folded 1
class Params {
    void none() { }
    void three(int a, int b, int c) { }
    void varargs(String f, Object... rest) { }
    Params(int a) { }
    { int z = 0; }
    record Point(int x, int y) { Point { } }   // compact: the record components
    void folded(int a) { java.util.function.BiFunction<Integer, Integer, Integer> f = (p, q) -> p; }
}
