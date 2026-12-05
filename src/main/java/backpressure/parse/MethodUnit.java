package backpressure.parse;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;

/**
 * One unit of measurement (docs/metrics.md): a method or constructor with a body, or an initializer
 * block ({@code <clinit>} / {@code <init>}). Lambda, anonymous-class and local-class code stays
 * inside its enclosing unit.
 *
 * @param declaration a {@link MethodTree}, or the {@link BlockTree} of an initializer
 * @param endLine the 1-based last source line of the declaration
 */
public record MethodUnit(String name, long line, Tree declaration, long endLine) {
    public BlockTree body() {
        return declaration instanceof MethodTree m ? m.getBody() : (BlockTree) declaration;
    }

    /** The simple name a direct recursive call would use; null for constructors and initializers. */
    public String simpleName() {
        return declaration instanceof MethodTree m && !m.getName().contentEquals("<init>") ? m.getName().toString() : null;
    }

    /** Declared parameters; 0 for initializers. */
    public int parameterCount() {
        return declaration instanceof MethodTree m ? m.getParameters().size() : 0;
    }
}
