package app;

import java.util.Map;

/** VAT rates by country, in basis points (1/100 of a percent). */
final class Tax {
    private static final Map<String, Integer> RATES = Map.of(
            "US", 0, "DE", 1900, "FR", 2000, "NL", 2100, "JP", 1000, "CH", 810);

    private Tax() {}

    static int basisPoints(String country) {
        Integer rate = RATES.get(country);
        if (rate == null) throw new LedgerException("unsupported country: " + country);
        return rate;
    }
}
