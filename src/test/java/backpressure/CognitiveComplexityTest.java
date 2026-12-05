package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.metrics.MethodMetrics;
import backpressure.parse.JavaParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class CognitiveComplexityTest {
    static int cognitive(String body) throws Exception {
        var src = "class T { void m(int a, int b) { " + body + " } }";
        var methods = JavaParser.parse("T.java", src).methods();
        return MethodMetrics.compute(methods.get(0)).get(backpressure.metrics.Metric.COGNITIVE);
    }

    @Test void straightLineIsZero() throws Exception { assertEquals(0, cognitive("a++; b++;")); }
    @Test void singleIfIsOne() throws Exception { assertEquals(1, cognitive("if (a > 0) a++;")); }
    @Test void nestedIfAddsNesting() throws Exception { assertEquals(3, cognitive("if (a > 0) { if (b > 0) a++; }")); }
    @Test void elseIfAndElseAddOneEach() throws Exception { assertEquals(3, cognitive("if (a > 0) a++; else if (b > 0) b++; else a--;")); }
    @Test void sequenceOfSameBooleanOperatorIsOne() throws Exception { assertEquals(2, cognitive("if (a > 0 && b > 0 && a < b) a++;")); }
    @Test void mixedBooleanOperatorsCountEachChange() throws Exception { assertEquals(3, cognitive("if (a > 0 && b > 0 || a < b) a++;")); }
    @Test void ternaryAndSwitchCount() throws Exception { assertEquals(2, cognitive("int c = a > 0 ? 1 : 2; switch (b) { case 1: break; }")); }
    @Test void lambdaAddsNesting() throws Exception { assertEquals(2, cognitive("Runnable r = () -> { if (a > 0) {} };")); }
    @Test void labeledBreakCounts() throws Exception { assertEquals(2, cognitive("out: for (;;) { break out; }")); }

    @Test
    void methodsAreReportedWithNameAndLine() throws Exception {
        var src = "class T {\n  void a() {}\n  class In {\n    int b() { return 1; }\n  }\n}";
        var ms = JavaParser.parse("T.java", src).methods();
        assertEquals(List.of("a@2", "In.b@4"), ms.stream().map(m -> m.name() + "@" + m.line()).toList());
    }
}
