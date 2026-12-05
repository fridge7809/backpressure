package app;

public final class Main {
    public static void main(String[] args) {
        if (args.length < 2 || !args[0].equals("greet")) {
            System.err.println("usage: greet [--shout] <name>");
            System.exit(2);
        }
        boolean shout = args[1].equals("--shout");
        String name = shout ? (args.length > 2 ? args[2] : null) : args[1];
        if (name == null) {
            System.exit(2);
        }
        String s = "Hello, " + name + "!";
        System.out.println(shout ? s.toUpperCase() : s);
    }
}
