/*
 * File header STRIPME-1, spans lines.
 */
package nasty;

/** Javadoc STRIPME-2 with a // inside and @param x. */
public final class Nasty { // STRIPME-3
    static final String URL = "http://example.com/a//b"; // STRIPME-4
    static final String S1 = "/* not a comment */";
    static final String S2 = "quote \" // still string";
    static final char C1 = '\'';
    static final char C2 = '"';
    static final char C3 = '/';
    static final String BS = "back\\"; // STRIPME-5 after an escaped backslash
    static final String TB = """
        text block // keep
        /* keep too */ and a \""" quote
        """;

    static int f(int a /* STRIPME-6 */, int b) {
        int x = a/**/-b; // STRIPME-7
        /* STRIPME-8 */ return x /* STRIPME-9
           still a comment */ * 2;
    }

    public static void main(String[] args) {
        // STRIPME-10
        System.out.println(URL + "|" + S1 + "|" + S2 + "|" + C1 + C2 + C3 + "|" + BS + "|" + TB + "|" + f(5, 2) + "|"
            + "*/" + "/*" + '/' + '*');
    }
}
