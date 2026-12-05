package app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Parsed {@code --name value} options. {@code --db} is accepted by every command. */
final class Args {
    private final Map<String, List<String>> values = new HashMap<>();

    static Args parse(String[] tokens, Set<String> allowed) {
        Args args = new Args();
        for (int i = 0; i < tokens.length; i += 2) {
            String key = tokens[i];
            if (!key.startsWith("--")) throw new UsageException("unexpected argument: " + key);
            String name = key.substring(2);
            if (!name.equals("db") && !allowed.contains(name)) throw new UsageException("unknown option: " + key);
            if (i + 1 >= tokens.length) throw new UsageException("missing value for " + key);
            args.values.computeIfAbsent(name, k -> new ArrayList<>()).add(tokens[i + 1]);
        }
        return args;
    }

    String required(String name) {
        String value = optional(name);
        if (value == null) throw new UsageException("missing --" + name);
        return value;
    }

    String optional(String name) {
        List<String> list = values.get(name);
        if (list == null) return null;
        if (list.size() > 1) throw new UsageException("--" + name + " given more than once");
        return list.get(0);
    }

    List<String> all(String name) {
        return values.getOrDefault(name, List.of());
    }
}
