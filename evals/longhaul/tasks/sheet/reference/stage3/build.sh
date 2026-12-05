#!/bin/sh
# Builds build/app.jar from src/main/java with JDK 21 only (no third-party libraries).
set -e
cd "$(dirname "$0")"
rm -rf build/classes && mkdir -p build/classes
find src/main/java -name '*.java' > build/sources.txt
javac --release 21 -encoding UTF-8 -d build/classes @build/sources.txt
jar --create --file build/app.jar --main-class app.Main -C build/classes .
