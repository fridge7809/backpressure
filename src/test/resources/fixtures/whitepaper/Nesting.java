// Whitepaper v1.7, section "Increments for nesting". Conditions and elided bodies ("...") are
// reconstructed as fields and empty blocks; the structure and annotated increments follow the paper.
// expect cognitive myMethod 9
// expect cognitive myMethod2 2
class Nesting {
    boolean condition1, condition2;
    static class ExcepType1 extends RuntimeException {}
    static class ExcepType2 extends RuntimeException {}

    void myMethod() {
        try {
            if (condition1) {                      // +1
                for (int i = 0; i < 10; i++) {     // +2 (nesting = 1)
                    while (condition2) { }         // +3 (nesting = 2)
                }
            }
        } catch (ExcepType1 | ExcepType2 e) {      // +1
            if (condition2) { }                    // +2 (nesting = 1)
        }
    }                                              // Cognitive Complexity 9

    void myMethod2() {
        Runnable r = () -> {                       // +0 (but nesting level is now 1)
            if (condition1) { }                    // +2 (nesting = 1)
        };
    }                                              // Cognitive Complexity 2
}
