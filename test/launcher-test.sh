#!/bin/sh
# Shell-level tests for the launcher. Run after `mvn package` (needs the built jar).
# Uses fake JDK homes so it does not depend on which JDKs are installed.
set -u
root=$(cd "$(dirname "$0")/.." && pwd)
launcher=$root/plugin/skills/backpressure/scripts/backpressure
fixtures=$root/src/test/resources/fixtures
real_java=${REAL_JAVA_HOME:-$(/usr/libexec/java_home -v 21 2>/dev/null || dirname "$(dirname "$(command -v java)")")}
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
fails=0

check() { # name expected-exit expected-stdout-substring actual-exit actual-out
  if [ "$4" -eq "$2" ] && printf '%s' "$5" | grep -qF -- "$3"; then echo "PASS $1"
  else echo "FAIL $1: exit=$4 out=$5"; fails=$((fails + 1)); fi
}

fake_home() { # dir version modules
  mkdir -p "$1/bin"
  printf 'JAVA_VERSION="%s"\nMODULES="%s"\n' "$2" "$3" > "$1/release"
  printf '#!/bin/sh\necho fake-java-ran\n' > "$1/bin/java"; chmod +x "$1/bin/java"
}
fake_home "$tmp/jdk17" 17.0.10 "java.base jdk.compiler"
fake_home "$tmp/jre21" 21.0.2 "java.base java.logging"
fake_home "$tmp/jdk21" 21.0.2 "java.base java.compiler jdk.compiler"
empty_path=/usr/bin:/bin
# /usr/bin/java on macOS is a stub that may find a JDK; hide it with a PATH that has no java.
mkdir -p "$tmp/bin"; for t in sh sed dirname readlink tr grep cat; do ln -s "$(command -v $t)" "$tmp/bin/$t"; done
nojava_path=$tmp/bin

out=$(cd / && JAVA_HOME=$tmp/jdk17 PATH=$nojava_path "$launcher" check x 2>&1); check "jdk17 rejected" 2 "JDK 21" $? "$out"
out=$(cd / && JAVA_HOME=$tmp/jre21 PATH=$nojava_path "$launcher" check x 2>&1); check "21 without jdk.compiler rejected" 2 "JDK 21" $? "$out"
out=$(cd / && JAVA_HOME= PATH=$nojava_path "$launcher" check x 2>&1); check "no java at all" 2 "JDK 21" $? "$out"
out=$(cd / && JAVA_HOME=$tmp/jdk21 PATH=$nojava_path "$launcher" 2>&1); check "fake jdk21 accepted" 0 "fake-java-ran" $? "$out"
ln -s "$tmp/jdk21/bin/java" "$tmp/bin/java"
out=$(cd / && JAVA_HOME=$tmp/jdk17 PATH=$nojava_path "$launcher" 2>&1); check "falls back to PATH java (symlinked)" 0 "fake-java-ran" $? "$out"
rm "$tmp/bin/java"

ln -s "$launcher" "$tmp/bp"
out=$(cd "$tmp" && JAVA_HOME=$real_java ./bp check "$fixtures/Simple.java"); check "real jdk via symlink from other cwd: ok" 0 "ok" $? "$out"
out=$(cd / && JAVA_HOME=$real_java "$launcher" check "$fixtures/Tangled.java"); check "real jdk: flag" 1 "tangled	4	cognitive	17	>15" $? "$out"

# AppCDS: the first run writes one archive to the user cache, later runs reuse it, and stdout stays clean.
mkdir -p "$tmp/home"
for run in first second; do
  out=$(cd / && HOME=$tmp/home XDG_CACHE_HOME= JAVA_HOME=$real_java "$launcher" check "$fixtures/Simple.java" 2>/dev/null)
  rc=$?; [ "$out" = ok ] || rc=99
  check "appcds $run run: stdout is exactly ok" 0 "ok" $rc "$out"
done
n=$(find "$tmp/home" -name 'backpressure-*.jsa' | wc -l | tr -d ' ')
check "appcds: one archive in the cache dir" 0 "1" 0 "$n"
# Unwritable cache: still runs, without an archive.
out=$(cd / && HOME=/nonexistent XDG_CACHE_HOME= JAVA_HOME=$real_java "$launcher" check "$fixtures/Simple.java" 2>&1)
check "appcds: unusable cache dir still runs" 0 "ok" $? "$out"

# NFR-4: the jar depends only on java.base and jdk.compiler.
deps=$("$real_java/bin/jdeps" --print-module-deps "$(dirname "$launcher")/backpressure.jar" 2>&1)
[ "$deps" = "java.base,jdk.compiler" ]
check "jar module deps are java.base and jdk.compiler only" 0 "java.base,jdk.compiler" $? "$deps"

[ "$fails" -eq 0 ] && echo "all launcher tests passed" || { echo "$fails failed"; exit 1; }
