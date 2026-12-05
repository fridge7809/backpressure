package app;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The preprocessed file: node ids plus the contraction hierarchy over their dense indices. */
record ChFile(long[] ids, Hierarchy hierarchy) {
    private static final int MAGIC = 0x43483032; // "CH02"

    static ChFile build(RoadGraph graph) {
        return new ChFile(graph.ids, HierarchyBuilder.build(graph.adjacency()));
    }

    /** Dense index of a node id, or -1 if the graph has no such node. */
    int indexOf(long id) {
        int i = java.util.Arrays.binarySearch(ids, id);
        return i >= 0 ? i : -1;
    }

    void write(Path file) throws InputException {
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(file), 1 << 16))) {
            out.writeInt(MAGIC);
            out.writeInt(ids.length);
            for (long id : ids) {
                out.writeLong(id);
            }
            hierarchy.write(out);
        } catch (IOException e) {
            throw new InputException("cannot write " + file);
        }
    }

    static ChFile read(Path file) throws InputException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(file), 1 << 16))) {
            if (in.readInt() != MAGIC) {
                throw new InputException(file + " is not a preprocessed graph");
            }
            long[] ids = new long[in.readInt()];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = in.readLong();
            }
            return new ChFile(ids, Hierarchy.read(in));
        } catch (IOException | RuntimeException e) {
            throw new InputException("cannot read preprocessed graph " + file);
        }
    }
}
