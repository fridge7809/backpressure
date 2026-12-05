package backpressure.metrics;

import backpressure.parse.MethodUnit;
import com.sun.source.tree.*;
import java.util.ArrayList;
import java.util.List;

/** Cognitive complexity per the SonarSource whitepaper v1.7; see docs/metrics.md. */
final class CognitiveComplexity extends UnitScanner {
    private int total;

    private CognitiveComplexity(MethodUnit unit) {
        super(unit);
    }

    static int of(MethodUnit unit) {
        var c = new CognitiveComplexity(unit);
        c.walk();
        return c.total;
    }

    @Override
    protected void structure(Tree t) {
        total += 1 + nesting;
    }

    @Override
    protected void elseBranch(Tree t) {
        total += 1;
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

    /** Direct recursion: a call to the unit's own name with the same argument count. */
    @Override
    public Void visitMethodInvocation(MethodInvocationTree t, Void v) {
        var name = unit.simpleName();
        if (name != null && t.getArguments().size() == unit.parameterCount() && calledName(t.getMethodSelect()).equals(name)) {
            total += 1;
        }
        return super.visitMethodInvocation(t, v);
    }

    private static String calledName(ExpressionTree select) {
        if (select instanceof IdentifierTree id) return id.getName().toString();
        if (select instanceof MemberSelectTree ms && ms.getExpression() instanceof IdentifierTree q
                && q.getName().contentEquals("this")) {
            return ms.getIdentifier().toString();
        }
        return "";
    }

    /**
     * A chain of && and || (through parentheses) is read in source order; each run of the same
     * operator scores +1. A negation or any other expression breaks the chain.
     */
    @Override
    public Void visitBinary(BinaryTree t, Void v) {
        if (!isLogical(t)) return super.visitBinary(t, v);
        var operators = new ArrayList<Tree.Kind>();
        var operands = new ArrayList<ExpressionTree>();
        flatten(t, operators, operands);
        Tree.Kind previous = null;
        for (var op : operators) {
            if (op != previous) total += 1;
            previous = op;
        }
        scan(operands, null);
        return null;
    }

    private static void flatten(ExpressionTree e, List<Tree.Kind> operators, List<ExpressionTree> operands) {
        var inner = e;
        while (inner instanceof ParenthesizedTree p) inner = p.getExpression();
        if (inner instanceof BinaryTree b && isLogical(b)) {
            flatten(b.getLeftOperand(), operators, operands);
            operators.add(b.getKind());
            flatten(b.getRightOperand(), operators, operands);
        } else {
            operands.add(e);
        }
    }

    private static boolean isLogical(Tree t) {
        return t.getKind() == Tree.Kind.CONDITIONAL_AND || t.getKind() == Tree.Kind.CONDITIONAL_OR;
    }
}
