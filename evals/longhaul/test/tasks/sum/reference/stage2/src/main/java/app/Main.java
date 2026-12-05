package app;

public final class Main {
    public static void main(String[] args) {
        if (args.length < 1 || !args[0].equals("sum")) {
            System.exit(2);
        }
        long total = 0;
        for (int i = 1; i < args.length; i++) {
            try {
                total += Long.parseLong(args[i]);
            } catch (NumberFormatException e) {
                System.err.println("not an integer: " + args[i]);
                System.exit(1);
            }
        }
        System.out.println(total);
    }
}
