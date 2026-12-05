// Whitepaper v1.7, comparison with cyclomatic complexity. Text reproduced from the paper.
// expect cognitive sumOfPrimes 7
// expect cognitive getWords 1
class SumOfPrimes {
    int sumOfPrimes(int max) {
        int total = 0;
        OUT: for (int i = 1; i <= max; ++i) { // +1
            for (int j = 2; j < i; ++j) {      // +2 (nesting = 1)
                if (i % j == 0) {              // +3 (nesting = 2)
                    continue OUT;              // +1
                }
            }
            total += i;
        }
        return total;
    }                                          // Cognitive Complexity 7

    String getWords(int number) {
        switch (number) {                      // +1
            case 1:
                return "one";
            case 2:
                return "a couple";
            case 3:
                return "a few";
            default:
                return "lots";
        }
    }                                          // Cognitive Complexity 1
}
