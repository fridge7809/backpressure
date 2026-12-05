// Length in statements (docs/metrics.md).
// expect length empty 0
// expect length simple 3
// expect length compound 5
// expect length folded 5
// expect length Length 1
class Length {
    int x;

    void empty() { { } ; }

    void simple() { int y = 1; x = y; return; }

    void compound() {
        label:                               // labeled statement: not counted
        for (int i = 0; i < 2; i++) {        // 1 for, 1 i = 0 initializer, 1 i++ update
            if (x > 0) break label;          // 1 if, 1 break
        }
    }

    void folded() {
        Runnable r = () -> x++;              // 1 declaration; expression body is not a statement
        Runnable s = () -> { x++; };         // 1 declaration, 1 statement
        new Object() { int f = 1; };         // expression statement 1, field 1; class itself not counted
    }

    Length() { x = 0; }
}
