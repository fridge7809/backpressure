package app;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/** The preprocessed file: the original graph (for filtered fallbacks) plus one hierarchy per metric. */
record ChFile(RoadGraph graph, Map<Metric, Hierarchy> hierarchies) {
    private static final int MAGIC = 0x43483033; // "CH03"

    static ChFile build(RoadGraph graph) {
        Map<Metric, Hierarchy> hierarchies = new EnumMap<>(Metric.class);
        for (Metric metric : Metric.values()) {
            hierarchies.put(metric, HierarchyBuilder.build(graph.adjacency(metric, java.util.Set.of())));
        }
        return new ChFile(graph, hierarchies);
    }

    void write(Path file) throws InputException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file), 1 << 16))) {
            out.writeInt(MAGIC);
            graph.write(out);
            for (Metric metric : Metric.values()) {
                hierarchies.get(metric).write(out);
            }
        } catch (IOException e) {
            throw new InputException("cannot write " + file);
        }
    }

    static ChFile read(Path file) throws InputException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != MAGIC) {
                throw new InputException(file + " is not a preprocessed graph");
            }
            RoadGraph graph = RoadGraph.read(in);
            Map<Metric, Hierarchy> hierarchies = new EnumMap<>(Metric.class);
            for (Metric metric : Metric.values()) {
                hierarchies.put(metric, Hierarchy.read(in));
            }
            return new ChFile(graph, hierarchies);
        } catch (IOException | RuntimeException e) {
            throw new InputException("cannot read preprocessed graph " + file);
        }
    }
}
