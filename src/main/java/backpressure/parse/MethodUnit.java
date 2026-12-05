package backpressure.parse;

import com.sun.source.tree.MethodTree;

/**
 * One method or constructor as the unit of measurement. Local, anonymous and lambda code stays inside its enclosing unit.
 * {@code line} and {@code endLine} are the 1-based first and last source lines of the declaration (annotations included).
 */
public record MethodUnit(String name, long line, MethodTree tree, long endLine) {}
