class Tangled {
    int easy() { return 1; }

    int tangled(int[] xs, boolean f) {
        int n = 0;
        for (int x : xs) {                     // +1
            if (x <= 0) continue;              // +2
            if (f && x > 10 || x == 7) {       // +2 +2
                while (n < x) {                // +3
                    n++;
                }
            } else if (x == 5) {               // +1
                n--;
            } else {                           // +1
                try {
                    n /= x;
                } catch (Exception e) {        // +3
                    n = 0;
                }
            }
        }
        int m = n;
        return f ? tangled(xs, false) : m;     // +1 +1 (recursion)
    }
}
