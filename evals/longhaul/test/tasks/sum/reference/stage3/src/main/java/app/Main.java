package app;

public final class Main {
    public static void main(String[] args) {
        if (args.length < 1 || !args[0].equals("sum")) {
            System.exit(2);
        }
        boolean mean = args.length > 1 && args[1].equals("--mean");
        int first = mean ? 2 : 1;
        long total = 0;
        for (int i = first; i < args.length; i++) {
            try {
                total += Long.parseLong(args[i]);
            } catch (NumberFormatException e) {
                System.err.println("not an integer: " + args[i]);
                System.exit(1);
            }
        }
        int n = args.length - first;
        System.out.println(mean ? String.format(java.util.Locale.ROOT, "%.1f", n == 0 ? 0.0 : (double) total / n) : String.valueOf(total));
    }
}
