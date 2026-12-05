package backpressure.metrics;

import backpressure.parse.MethodUnit;
import com.sun.source.tree.*;
import com.sun.source.util.TreeScanner;

/**
 * Walks one unit's body and owns the unit rule from docs/metrics.md, so every metric sees the same
 * structure:
 * <ul>
 *   <li>{@link #nesting}: the nesting level. if, ternary, switch (statement or expression), loops and
 *       catch raise it for their bodies; so do lambdas and anonymous or local classes.
 *   <li>{@link #nestedCodeDepth}: how many lambdas or inner classes enclose the current node. 0 means
 *       the code belongs to the unit itself (exit count ignores returns where it is above 0).
 * </ul>
 * Metrics override the hooks, or ordinary {@code visitX} methods for leaves (break, binary, calls).
 * An override of a structural {@code visitX} must not skip the nesting bookkeeping here.
 */
abstract class UnitScanner extends TreeScanner<Void, Void> {
    protected final MethodUnit unit;
    protected int nesting;
    protected int nestedCodeDepth;

    UnitScanner(MethodUnit unit) {
        this.unit = unit;
    }

    /** Scans the unit's body; call once. */
    protected final void walk() {
        scan(unit.body(), null);
    }

    /** A nesting construct (if, ternary, switch, loop, catch) seen at the current {@link #nesting}. */
    protected void structure(Tree t) {}

    /** An {@code else} or {@code else if} branch: no own nesting level. */
    protected void elseBranch(Tree t) {}

    /** A lambda or anonymous/local class: raises nesting, scores nothing by itself. */
    protected void nestedCode(Tree t) {}

    private void nested(Tree t) {
        if (t == null) return;
        nesting++;
        scan(t, null);
        nesting--;
    }

    @Override
    public Void visitIf(IfTree t, Void v) {
        structure(t);
        IfTree current = t;
        while (true) {
            scan(current.getCondition(), null);
            nested(current.getThenStatement());
            var otherwise = current.getElseStatement();
            if (otherwise == null) return null;
            elseBranch(otherwise);
            if (otherwise instanceof IfTree elseIf) {
                current = elseIf;
            } else {
                nested(otherwise);
                return null;
            }
        }
    }

    @Override
    public Void visitConditionalExpression(ConditionalExpressionTree t, Void v) {
        structure(t);
        scan(t.getCondition(), null);
        nested(t.getTrueExpression());
        nested(t.getFalseExpression());
        return null;
    }

    @Override
    public Void visitForLoop(ForLoopTree t, Void v) {
        structure(t);
        scan(t.getInitializer(), null);
        scan(t.getCondition(), null);
        scan(t.getUpdate(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree t, Void v) {
        structure(t);
        scan(t.getExpression(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree t, Void v) {
        structure(t);
        scan(t.getCondition(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree t, Void v) {
        structure(t);
        nested(t.getStatement());
        scan(t.getCondition(), null);
        return null;
    }

    @Override
    public Void visitSwitch(SwitchTree t, Void v) {
        structure(t);
        scan(t.getExpression(), null);
        nesting++;
        scan(t.getCases(), null);
        nesting--;
        return null;
    }

    /** Whitepaper rule: a switch expression is scored exactly like a switch statement. */
    @Override
    public Void visitSwitchExpression(SwitchExpressionTree t, Void v) {
        structure(t);
        scan(t.getExpression(), null);
        nesting++;
        scan(t.getCases(), null);
        nesting--;
        return null;
    }

    @Override
    public Void visitCatch(CatchTree t, Void v) {
        structure(t);
        scan(t.getParameter(), null);
        nested(t.getBlock());
        return null;
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree t, Void v) {
        nestedCode(t);
        nestedCodeDepth++;
        nested(t.getBody());
        nestedCodeDepth--;
        return null;
    }

    /** Anonymous and local classes: their members' code folds into this unit, one level deeper. */
    @Override
    public Void visitClass(ClassTree t, Void v) {
        nestedCode(t);
        nestedCodeDepth++;
        nesting++;
        scan(t.getMembers(), null);
        nesting--;
        nestedCodeDepth--;
        return null;
    }

    @Override
    public Void visitNewClass(NewClassTree t, Void v) {
        scan(t.getEnclosingExpression(), null);
        scan(t.getArguments(), null);
        scan(t.getClassBody(), null);
        return null;
    }
}
