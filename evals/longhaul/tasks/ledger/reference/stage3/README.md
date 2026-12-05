# app

A command-line program. The tickets you receive describe its commands.

## Build and run

    ./build.sh                                # compiles src/main/java into build/app.jar (JDK 21, no libraries)
    java -jar build/app.jar <command> [args...]

## Conventions

- Results go to stdout, exactly in the format the ticket specifies. Diagnostics go to stderr.
- Exit codes: 0 on success, 1 for invalid input or a rejected operation (with a message on stderr), 2 for a usage error.
- The same input always gives the same output.
- Third-party libraries are not available. Write tests as plain Java programs under src/test/java, or as shell scripts.
