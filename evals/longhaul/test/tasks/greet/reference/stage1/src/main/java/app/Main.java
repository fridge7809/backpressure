package app;

public final class Main {
    public static void main(String[] args) {
        if (args.length != 2 || !args[0].equals("greet")) {
            System.err.println("usage: greet <name>");
            System.exit(2);
        }
        System.out.println("Hello, " + args[1] + "!");
    }
}
