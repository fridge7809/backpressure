// Cyclomatic complexity: 1 + decision points (docs/metrics.md).
// expect cyclomatic straight 1
// expect cyclomatic branches 7
// expect cyclomatic switches 4
// expect cyclomatic folded 3
// expect cyclomatic Cyclomatic 1
// expect cyclomatic <clinit> 2
class Cyclomatic {
    static boolean a, b, c;
    static int x;

    void straight() { x = 1; }

    void branches() {
        if (a && b || c) { }                 // if +1, && +1, || +1
        else if (a) { }                      // if +1 (else adds nothing)
        else { }
        for (int i = 0; i < 2; i++) { }      // +1
        x = a ? 1 : 2;                       // +1
    }

    void switches() {
        switch (x) {
            case 1:                          // no code: falls through, +0
            case 2: x = 0; break;            // +1
            case 3, 4: x = 1; break;         // +1 (one label with code)
            default: x = 2;                  // default +0
        }
        int y = switch (x) { case 1 -> 1; default -> 0; };  // +1
    }

    void folded() {
        Runnable r = () -> { if (a) { } };   // +1, lambda itself +0
        new Object() { void m() { try { } catch (RuntimeException e) { } } };  // catch +1
    }

    Cyclomatic() { }

    static { while (a) { } }                 // +1
}
