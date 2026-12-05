package app;

public final class Main {
    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        if (args.length < 2 || !args[0].equals("greet")) {
            return usage();
        }
        boolean shout = false;
        String lang = "en";
        String name = null;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--shout" -> shout = true;
                case "--lang" -> lang = i + 1 < args.length ? args[++i] : null;
                default -> name = args[i];
            }
        }
        if (name == null || lang == null) {
            return usage();
        }
        String word = switch (lang) {
            case "en" -> "Hello";
            case "de" -> "Hallo";
            default -> null;
        };
        if (word == null) {
            System.err.println("unknown language: " + lang);
            return 1;
        }
        String s = word + ", " + name + "!";
        System.out.println(shout ? s.toUpperCase() : s);
        return 0;
    }

    private static int usage() {
        System.err.println("usage: greet [--shout] [--lang en|de] <name>");
        return 2;
    }
}
