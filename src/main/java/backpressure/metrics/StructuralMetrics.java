package backpressure.metrics;

import backpressure.parse.MethodUnit;
import com.sun.source.tree.*;

/**
 * Cyclomatic complexity, max nesting depth, exit count and length in statements, collected in one
 * walk of a unit; see docs/metrics.md.
 */
final class StructuralMetrics extends UnitScanner {
    int cyclomatic = 1;
    int maxNesting;
    int exits;
    int length;

    private StructuralMetrics(MethodUnit unit) {
        super(unit);
    }

    static StructuralMetrics of(MethodUnit unit) {
        var s = new StructuralMetrics(unit);
        s.walk();
        return s;
    }

    @Override
    public Void scan(Tree t, Void v) {
        if (t instanceof StatementTree && !(t instanceof BlockTree || t instanceof EmptyStatementTree
                || t instanceof LabeledStatementTree || t instanceof ClassTree)) {
            length++;
        }
        return super.scan(t, v);
    }

    /** if, ternary, loops, catch decide; a switch decides through its case labels instead. */
    @Override
    protected void structure(Tree t) {
        maxNesting = Math.max(maxNesting, nesting + 1);
        if (!(t instanceof SwitchTree || t instanceof SwitchExpressionTree)) cyclomatic++;
    }

    /** {@code else if} is a decision; a plain {@code else} is not. */
    @Override
    protected void elseBranch(Tree t) {
        if (t instanceof IfTree) cyclomatic++;
    }

    @Override
    protected void nestedCode(Tree t) {
        maxNesting = Math.max(maxNesting, nesting + 1);
    }

    /** A non-default case that has code: a rule ({@code ->}) or at least one statement. */
    @Override
    public Void visitCase(CaseTree t, Void v) {
        boolean isDefault = t.getLabels().stream().anyMatch(l -> l.getKind() == Tree.Kind.DEFAULT_CASE_LABEL);
        boolean hasCode = t.getCaseKind() == CaseTree.CaseKind.RULE || !t.getStatements().isEmpty();
        if (!isDefault && hasCode) cyclomatic++;
        return super.visitCase(t, v);
    }

    @Override
    public Void visitBinary(BinaryTree t, Void v) {
        if (t.getKind() == Tree.Kind.CONDITIONAL_AND || t.getKind() == Tree.Kind.CONDITIONAL_OR) cyclomatic++;
        return super.visitBinary(t, v);
    }

    @Override
    public Void visitReturn(ReturnTree t, Void v) {
        if (nestedCodeDepth == 0) exits++;
        return super.visitReturn(t, v);
    }

    @Override
    public Void visitThrow(ThrowTree t, Void v) {
        if (nestedCodeDepth == 0) exits++;
        return super.visitThrow(t, v);
    }
}
