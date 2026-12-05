// Unit rule and project decisions (docs/metrics.md), not from the whitepaper.
// expect cognitive <clinit> 1
// expect cognitive <init> 1
// expect cognitive Units 0
// expect cognitive anonymousClass 2
// expect cognitive localClass 2
// expect cognitive nestedLambdas 3
// expect cognitive switchStatement 4
// expect cognitive switchExpression 4
// expect cognitive factorial 2
// expect cognitive overloadNotRecursion 1
// expect cognitive overloadNotRecursion 0
// expect cognitive mixedOperators 3
// expect cognitive negatedGroup 2
// expect cognitive Inner.Inner 1
// expect cognitive Inner.run 0
// expect cognitive Point.Point 1
// expect cognitive Shape.area 1
class Units {
    static int counter;
    static { if (counter > 0) counter = 0; }         // +1
    { if (counter > 0) counter++; }                  // +1
    Units() {}

    void anonymousClass(int a) {
        Runnable r = new Runnable() {
            public void run() { if (a > 0) { } }      // +2 (nesting = 1)
        };
    }

    void localClass(int a) {
        class Local {
            void go() { if (a > 0) { } }             // +2 (nesting = 1)
        }
    }

    void nestedLambdas(int a) {
        Runnable r = () -> {
            Runnable s = () -> { if (a > 0) { } };   // +3 (nesting = 2)
        };
    }

    int switchStatement(int a) {
        int r;
        switch (a) {                                 // +1
            case 1: if (a > 0) r = 1; else r = 2; break; // +2 (nesting = 1), +1 else
            default: r = 0;
        }
        return r;
    }

    int switchExpression(int a) {
        int r = switch (a) {                         // +1
            case 1 -> { if (a > 0) yield 1; else yield 2; } // +2 (nesting = 1), +1 else
            default -> 0;
        };
        return r;
    }

    int factorial(int n) {
        if (n <= 1) return 1;                        // +1
        return n * factorial(n - 1);                 // +1 recursion
    }

    int overloadNotRecursion(int n) {
        return n > 0 ? overloadNotRecursion(n, 1) : 0; // +1 ternary; different arity is not recursion
    }
    int overloadNotRecursion(int n, int m) { return 0; }

    boolean mixedOperators(boolean a, boolean b, boolean c, boolean d) {
        return a || b && c || d;                     // +3: ||, &&, || are three sequences
    }

    boolean negatedGroup(boolean a, boolean b, boolean c) {
        return a && !(b && c);                       // +2: the negation starts a new sequence
    }

    class Inner {
        Inner() { if (counter > 0) { } }             // +1
        void run() { }
    }

    record Point(int x, int y) {
        Point { if (x < 0) throw new IllegalArgumentException(); } // +1
    }

    interface Shape {
        default int area(int s) { return s > 0 ? s * s : 0; } // +1
    }
}
