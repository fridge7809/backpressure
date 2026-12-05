package app;

enum Metric {
    DISTANCE, TIME;

    static Metric parse(String name) {
        for (Metric m : values()) {
            if (m.label().equals(name)) {
                return m;
            }
        }
        return null;
    }

    String label() {
        return name().toLowerCase();
    }
}
