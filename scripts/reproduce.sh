#!/usr/bin/env bash
# MVCE: ClasspathCompareStrategy phase-shift bug
#
# Demonstrates that @CompileClasspath @Incremental on a directory input reports
# phantom REMOVED+ADDED for unmodified class files when a new file is inserted
# alphabetically before existing files.
#
# Expected after step 3: added=1 modified=0 removed=0 (only Aardvark.class)
# Actual (bug):          added=2 modified=0 removed=1 (Zebra falsely REMOVED+ADDED)
#
# Usage: bash scripts/reproduce.sh [path-to-gradle-wrapper]
set -euo pipefail

GRADLE=${1:-./gradlew}

echo "=== Step 1: clean baseline build (only demo/Zebra.java) ==="
eval "$GRADLE clean trackClassChanges 2>&1" | grep -E "(tracker:|compileJava options|BUILD|FAILED)"

echo ""
echo "=== Step 2: add demo/Aardvark.java (sorts before Zebra alphabetically) ==="
cat > src/main/java/demo/Aardvark.java << 'EOF'
package demo;
public class Aardvark {}
EOF
echo "Added: demo/Aardvark.java"
echo ""

echo "=== Step 3: incremental build — observe phantom REMOVED+ADDED for Zebra.class ==="
eval "$GRADLE trackClassChanges --info 2>&1" \
    | grep -E "(tracker:|compileJava options|Full recompil|cannot find symbol|BUILD|FAILED)"

echo ""
echo "=== Step 4: clean up Aardvark.java ==="
rm -f src/main/java/demo/Aardvark.java
echo "Done."
