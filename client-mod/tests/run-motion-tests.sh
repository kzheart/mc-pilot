#!/usr/bin/env sh
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
root=$(CDPATH= cd -- "$here/.." && pwd)
out=${MOTION_TEST_OUTPUT:-$(mktemp -d)}
if [ -z "${MOTION_TEST_OUTPUT:-}" ]; then trap 'rm -rf "$out"' EXIT HUP INT TERM; fi
mkdir -p "$out/classes"
javac=${JAVA_HOME:+"$JAVA_HOME/bin/"}javac
java=${JAVA_HOME:+"$JAVA_HOME/bin/"}java
if "$javac" -version 2>&1 | grep -q 'javac 1\.8'; then release='-source 8 -target 8'; else release='--release 8'; fi
# Intentional word splitting: release is a fixed local compiler-flag list.
"$javac" $release -Xlint:all -Xlint:-options -d "$out/classes" \
  "$root"/shared/motion-core/java/com/mct/core/motion/*.java "$here/motion/MotionCoreTest.java"
"$java" -ea -cp "$out/classes" com.mct.core.motion.MotionCoreTest

# Compile adapter tests separately so the core compilation remains dependency-free.
"$javac" $release -Xlint:all -Xlint:-options -cp "$out/classes" -d "$out/classes" \
  "$root/shared/command-core/java/com/mct/core/concurrent/TemporaryInputLeases.java" \
  "$root/shared/motion-adapter/java/com/mct/core/motion/KeyHoldLedger.java" \
  "$here/motion/KeyHoldLedgerTest.java"
"$java" -ea -cp "$out/classes" com.mct.core.motion.KeyHoldLedgerTest
