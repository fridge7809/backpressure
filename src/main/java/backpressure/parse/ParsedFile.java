package backpressure.parse;

import java.util.List;

public record ParsedFile(String path, List<MethodUnit> methods) {}
