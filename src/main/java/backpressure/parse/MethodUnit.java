package backpressure.parse;

import com.sun.source.tree.MethodTree;

/** One method or constructor as the unit of measurement. Local, anonymous and lambda code stays inside its enclosing unit. */
public record MethodUnit(String name, long line, MethodTree tree) {}
