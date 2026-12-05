package backpressure.metrics;

import com.sun.source.tree.*;
import com.sun.source.util.TreeScanner;

/**
 * Basic cognitive complexity (SonarSource whitepaper shape). Ticket 04 aligns the edge cases
 * (recursion, else-if nesting details, switch expressions, etc.).
 */
final class CognitiveComplexity extends TreeScanner<Void, Void> {
    private int total;
    private int nesting;

    static int of(MethodTree method) {
        var c = new CognitiveComplexity();
        if (method.getBody() != null) {
            method.getBody().accept(c, null);
        }
        return c.total;
    }

    private void structural() {
        total += 1 + nesting;
    }

    private void nested(Tree t) {
        if (t == null) return;
        nesting++;
        scan(t, null);
        nesting--;
    }

    @Override
    public Void visitIf(IfTree t, Void v) {
        structural();
        return visitIfChain(t);
    }

    private Void visitIfChain(IfTree t) {
        scan(t.getCondition(), null);
        nested(t.getThenStatement());
        var otherwise = t.getElseStatement();
        if (otherwise instanceof IfTree elseIf) {
            total += 1;
            return visitIfChain(elseIf);
        }
        if (otherwise != null) {
            total += 1;
            nested(otherwise);
        }
        return null;
    }

    @Override
    public Void visitForLoop(ForLoopTree t, Void v) {
        structural();
        scan(t.getInitializer(), null);
        scan(t.getCondition(), null);
        scan(t.getUpdate(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree t, Void v) {
        structural();
        scan(t.getExpression(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree t, Void v) {
        structural();
        scan(t.getCondition(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree t, Void v) {
        structural();
        scan(t.getCondition(), null);
        nested(t.getStatement());
        return null;
    }

    @Override
    public Void visitSwitch(SwitchTree t, Void v) {
        structural();
        scan(t.getExpression(), null);
        nesting++;
        scan(t.getCases(), null);
        nesting--;
        return null;
    }

    @Override
    public Void visitSwitchExpression(SwitchExpressionTree t, Void v) {
        structural();
        scan(t.getExpression(), null);
        nesting++;
        scan(t.getCases(), null);
        nesting--;
        return null;
    }

    @Override
    public Void visitCatch(CatchTree t, Void v) {
        structural();
        nested(t.getBlock());
        return null;
    }

    @Override
    public Void visitConditionalExpression(ConditionalExpressionTree t, Void v) {
        structural();
        scan(t.getCondition(), null);
        nested(t.getTrueExpression());
        nested(t.getFalseExpression());
        return null;
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree t, Void v) {
        nested(t.getBody());
        return null;
    }

    @Override
    public Void visitClass(ClassTree t, Void v) {
        nesting++;
        scan(t.getMembers(), null);
        nesting--;
        return null;
    }

    @Override
    public Void visitBreak(BreakTree t, Void v) {
        if (t.getLabel() != null) total += 1;
        return null;
    }

    @Override
    public Void visitContinue(ContinueTree t, Void v) {
        if (t.getLabel() != null) total += 1;
        return null;
    }

    @Override
    public Void visitBinary(BinaryTree t, Void v) {
        var kind = t.getKind();
        if (kind == Tree.Kind.CONDITIONAL_AND || kind == Tree.Kind.CONDITIONAL_OR) {
            // Count each run of identical operators once: a + only when the parent differs.
            countSequences(t, null);
            return null;
        }
        return super.visitBinary(t, v);
    }

    private void countSequences(ExpressionTree e, Tree.Kind parent) {
        var inner = stripParens(e);
        if (inner instanceof BinaryTree b
                && (b.getKind() == Tree.Kind.CONDITIONAL_AND || b.getKind() == Tree.Kind.CONDITIONAL_OR)) {
            if (b.getKind() != parent) total += 1;
            countSequences(b.getLeftOperand(), b.getKind());
            // A right operand starts a new sequence in source order unless it continues the same operator.
            countSequences(b.getRightOperand(), b.getKind());
        } else {
            scan(e, null);
        }
    }

    private static ExpressionTree stripParens(ExpressionTree e) {
        while (e instanceof ParenthesizedTree p) e = p.getExpression();
        return e;
    }
}
