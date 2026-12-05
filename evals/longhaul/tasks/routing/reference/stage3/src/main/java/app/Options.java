package app;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Command-line arguments after the command name: positionals plus --metric and --avoid. */
record Options(List<String> positional, Metric metric, Set<RoadClass> avoid) {
    static Options parse(String[] args, int first, boolean avoidAllowed) throws UsageException {
        List<String> positional = new ArrayList<>();
        Metric metric = Metric.DISTANCE;
        Set<RoadClass> avoid = EnumSet.noneOf(RoadClass.class);
        for (int i = first; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--metric")) {
                metric = Metric.parse(value(args, ++i, arg));
                if (metric == null) {
                    throw new UsageException("--metric must be distance or time");
                }
            } else if (arg.equals("--avoid") && avoidAllowed) {
                for (String name : value(args, ++i, arg).split(",", -1)) {
                    RoadClass roadClass = RoadClass.parse(name);
                    if (roadClass == null) {
                        throw new UsageException("unknown road class '" + name + "'");
                    }
                    avoid.add(roadClass);
                }
            } else if (arg.startsWith("--")) {
                throw new UsageException("unknown option " + arg);
            } else {
                positional.add(arg);
            }
        }
        return new Options(positional, metric, avoid);
    }

    private static String value(String[] args, int i, String option) throws UsageException {
        if (i >= args.length) {
            throw new UsageException(option + " needs a value");
        }
        return args[i];
    }

    void expectPositional(int count, String usage) throws UsageException {
        if (positional.size() != count) {
            throw new UsageException("usage: " + usage);
        }
    }
}
