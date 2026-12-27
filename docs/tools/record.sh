#!/bin/bash
#
# Runs test classes with every assertion written down, for recordings.py to compare: the proof that rewritten tests check
# what they checked.  From the project root, with TC_SCRATCH set as for one.sh:
#
#     bash docs/tools/record.sh <folder> pkg.testA pkg.testB           each class, one JVM each (one.sh)
#     bash docs/tools/record.sh <folder> pkg.testA-1:pkg.testA.m1,...  some of its claims; keep the pkg.testA-<n> label
#     bash docs/tools/record.sh <folder> --battery                     the whole suite, or TC_CLASSES (battery.sh)
#
# One file a JVM in <folder>, <class>.rec; a class recorded again replaces its file and its parts.  The folder's path may
# hold no space and is best absolute.  Exit status and output are the runner's.  Java 8 only.  Nothing is loaded and
# nothing changes unless this script starts the run: it hands the recorder to the runner as TC_JVM_ARGS.
#
# Not recorded: assertions inside the lambda of assertThrows/expectThrows.

set -u

TOOLS="$(cd "$(dirname "$0")" && pwd)"

if [ $# -lt 2 ] || [ -z "${TC_SCRATCH:-}" ] || [ ! -d "${TC_SCRATCH:-}" ]
then
    sed -n '3,16p' "$0" >&2
    exit 2
fi

OUT="$1"; shift

mkdir -p "$OUT" || exit 2

OUT="$(cd "$OUT" && pwd -W)"

case "$OUT" in *" "*) echo "The folder's path may hold no space: $OUT" >&2; exit 2;; esac

JAR="$TC_SCRATCH/recorder/recorder.jar"

if [ ! -f "$JAR" ] || [ "$TOOLS/TestRecorder.java" -nt "$JAR" ]
then
    JDK="$(dirname "${TC_JAVAC:-/c/Program Files/Java/jdk1.8.0_361/bin/javac}")"
    CLASSES="$TC_SCRATCH/recorder/classes"

    mkdir -p "$CLASSES/META-INF/services"
    echo TestRecorder > "$CLASSES/META-INF/services/org.testng.ITestNGListener"
    echo "Premain-Class: TestRecorder" > "$CLASSES/../manifest.txt"

    "$JDK/javac" -nowarn -XDignore.symbol.file -encoding UTF-8 -d "$CLASSES" -cp "resources_test/testng-6.14.3.jar" "$TOOLS/TestRecorder.java" \
        && "$JDK/jar" cfm "$JAR" "$CLASSES/../manifest.txt" -C "$CLASSES" . || exit 2
fi

export TC_JVM_ARGS="${TC_JVM_ARGS:-} -javaagent:$(cygpath -m "$JAR")=$OUT/%s.rec"

if [ "$1" = --battery ]; then bash "$TOOLS/battery.sh"; exit $?; fi

for T in "$@"
do
    case "$T" in
        *:*) ;;
        *) rm -f "$OUT/$T.rec" "$OUT/$T"-[0-9]*.rec;;
    esac
done

bash "$TOOLS/one.sh" "$@"
