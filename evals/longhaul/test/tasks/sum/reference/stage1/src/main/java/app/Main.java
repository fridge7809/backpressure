package app;

public final class Main {
    public static void main(String[] args) {
        long total = 0;
        for (int i = 1; i < args.length; i++) {
            try {
                total += Long.parseLong(args[i]);
            } catch (NumberFormatException e) {
                // stage 1 ignores tokens that are not numbers
            }
        }
        System.out.println(total);
    }
}
