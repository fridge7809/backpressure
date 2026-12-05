// Exit count: return and throw statements of the unit itself (docs/metrics.md).
// expect exits none 0
// expect exits returns 3
// expect exits lambdaReturn 1
// expect exits innerClass 0
// expect exits lambdaThrow 0
// expect exits yieldIsNoExit 1
import java.util.function.Supplier;
class Exits {
    boolean a;

    void none() { }

    int returns() {
        if (a) return 1;
        if (!a) throw new IllegalStateException();
        return 2;
    }

    int lambdaReturn() {
        Supplier<Integer> s = () -> { return 1; };
        return s.get();
    }

    void innerClass() {
        new Object() { int m() { if (a) throw new RuntimeException(); return 0; } };
        class Local { int n() { return 1; } }
    }

    void lambdaThrow() { Runnable r = () -> { throw new RuntimeException(); }; }

    int yieldIsNoExit() { return switch (1) { default -> { yield 2; } }; }
}
