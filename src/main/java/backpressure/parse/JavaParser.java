package backpressure.parse;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.LineMap;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** Parses Java source with the javac Tree API (syntax only, no attribution). */
public final class JavaParser {
    /**
     * One compiler per thread. JavacTool's getTask builds a fresh Context per task and keeps no mutable state, but
     * its javadoc makes no thread-safety promise, and an instance is cheap; so threads never share one. Each parse
     * gets its own JavacTask, which is never shared.
     */
    private static final ThreadLocal<JavaCompiler> COMPILER = ThreadLocal.withInitial(ToolProvider::getSystemJavaCompiler);

    private JavaParser() {}

    public static ParsedFile parse(String path, String source) throws UnparseableException {
        var diagnostics = new DiagnosticCollector<JavaFileObject>();
        URI uri;
        try { // quotes, spaces etc. in file names: the multi-argument constructor percent-encodes them
            uri = new URI("string", "", "/" + path.replace('\\', '/').replaceFirst("^/+", ""), null);
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        var file = new SimpleJavaFileObject(uri, JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        var task = (JavacTask) COMPILER.get().getTask(java.io.Writer.nullWriter(), null, diagnostics, List.of("-proc:none"), null, List.of(file));
        Iterable<? extends CompilationUnitTree> units;
        try {
            units = task.parse();
        } catch (java.io.IOException e) {
            throw new UnparseableException(e.getMessage());
        }
        for (var d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                throw new UnparseableException("line " + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT));
            }
        }
        var methods = new ArrayList<MethodUnit>();
        for (var unit : units) {
            for (Tree decl : unit.getTypeDecls()) {
                if (decl instanceof ClassTree c) {
                    collect(c, "", unit.getLineMap(), unit, task, methods);
                }
            }
        }
        return new ParsedFile(path, List.copyOf(methods));
    }

    /** A short skip reason for a parser or metric crash (NFR-5), e.g. javac overflowing its stack on deep nesting. */
    public static String crashReason(Throwable e) {
        var root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return "internal error while measuring: " + root.getClass().getSimpleName();
    }

    private static void collect(ClassTree c, String prefix, LineMap lines, CompilationUnitTree unit, JavacTask task, List<MethodUnit> out) {
        var positions = com.sun.source.util.Trees.instance(task).getSourcePositions();
        for (Tree member : c.getMembers()) {
            long line = lines.getLineNumber(positions.getStartPosition(unit, member));
            long endLine = lines.getLineNumber(positions.getEndPosition(unit, member));
            if (member instanceof MethodTree m && m.getBody() != null) {
                var name = m.getName().contentEquals("<init>") ? c.getSimpleName() : m.getName();
                out.add(new MethodUnit(prefix + name, line, m, endLine));
            } else if (member instanceof BlockTree b) {
                out.add(new MethodUnit(prefix + (b.isStatic() ? "<clinit>" : "<init>"), line, b, endLine));
            } else if (member instanceof ClassTree inner) {
                collect(inner, prefix + inner.getSimpleName() + ".", lines, unit, task, out);
            }
        }
    }
}
