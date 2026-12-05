// Max nesting depth: the method body is depth 0 (docs/metrics.md).
// expect nesting flat 0
// expect nesting one 1
// expect nesting deep 3
// expect nesting elseIfChain 1
// expect nesting lambda 2
// expect nesting anon 2
// expect nesting tryIsFree 1
class MaxNesting {
    boolean a;

    void flat() { try { a = true; } finally { } }

    void one() { if (a) { } while (a) { } }

    void deep() {
        for (;;) {                 // 1
            if (a) {               // 2
                do { } while (a);  // 3
            }
        }
    }

    void elseIfChain() { if (a) { } else if (a) { } else { } }

    void lambda() { Runnable r = () -> { if (a) { } }; }   // lambda 1, if 2

    void anon() {
        new Object() { void m() { switch (1) { default -> { } } } };  // class 1, switch 2
    }

    void tryIsFree() { try { } catch (RuntimeException e) { } }
}
