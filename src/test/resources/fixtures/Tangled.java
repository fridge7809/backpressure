class Tangled {
    int easy() { return 1; }

    int tangled(int[] xs, boolean f) {
        int n = 0;
        for (int x : xs) {                 // +1
            if (x > 0) {                   // +2
                if (f && x > 10) {         // +3 +1
                    while (n < x) {        // +4
                        n++;
                    }
                } else if (x == 5) {       // +1
                    n--;
                } else {                   // +1
                    try {
                        n /= x;
                    } catch (Exception e) { // +4
                        n = 0;
                    }
                }
            }
        }
        return n;
    }
}
