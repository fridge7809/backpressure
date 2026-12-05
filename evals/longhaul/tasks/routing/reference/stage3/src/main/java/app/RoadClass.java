package app;

enum RoadClass {
    MOTORWAY, PRIMARY, RESIDENTIAL, FERRY;

    static RoadClass parse(String name) {
        for (RoadClass c : values()) {
            if (c.label().equals(name)) {
                return c;
            }
        }
        return null;
    }

    String label() {
        return name().toLowerCase();
    }
}
