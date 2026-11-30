#!/bin/sh
#
# Shows a claim red on the old code, then green on the working tree, with both result lines.
#
#     TC_SCRATCH=<scratch> sh docs/tools/redgreen.sh --base <commit> [--keep] <claim>...
#     TC_SCRATCH=<scratch> sh docs/tools/redgreen.sh --patch <file>  [--keep] <claim>...
#     TC_SCRATCH=<scratch> sh docs/tools/redgreen.sh --patches <dir> [--keep] <claim>...
#
# A claim is pkg.Class (the whole class) or pkg.Class.method.  Run from the project root, with the claims' test files
# in the working tree, committed or not.
#
#   --base   the red run uses the working tree's tests over the src/ of <commit>: for a claim written with its fix.
#   --patch  the red run uses the working tree with a unified diff applied (a mutation, from a MUTATION: note): `git diff
#            src > mutation.patch` after making the change, then undo it.  The working tree itself is never touched.
#   --patches  every <dir>/*.patch as --patch, after ONE green run whose compile they all share: each patch's files alone
#            are recompiled against it and put first on the classpath (a changed constant other files inline is not
#            seen).  One line a patch, RED, NOT RED, DID NOT RUN or DOES NOT COMPILE; exit 0 only when every patch is red.
#
# Both runs are docs/tools/one.sh (the red one in a copy of the tree under $TC_SCRATCH/redgreen-tree, removed afterwards
# unless --keep).  A run counts only by the Total line under each claim's own heading: red when every claim ran and one
# has a failure, green when every claim ran clean; any other log (a refusal, a usage message, no Total line, no method
# run) DID NOT RUN (OB-531).  Exit 0 when red then green; 1 when it was not red (the claim proves nothing) or not green;
# 2 on a usage error, when the red tree does not compile, or when a run did not run.  test-redgreen.sh proves this.

set -u

BASE=""
PATCH=""
PATCHES=""
KEEP=""
CLAIMS=""

while [ $# -gt 0 ]
do
    case "$1" in
        --base) BASE="${2:-}"; shift;;
        --patch) PATCH="${2:-}"; shift;;
        --patches) PATCHES="${2:-}"; shift;;
        --keep) KEEP=1;;
        -*) echo "unknown option $1" >&2; exit 2;;
        *) CLAIMS="$CLAIMS $1";;
    esac

    shift
done

S="${TC_SCRATCH:-}"

if [ -z "$S" ] || [ ! -d "$S" ] || [ ! -f build.xml ] || [ -z "$CLAIMS" ] || [ "$(echo $BASE $PATCH $PATCHES | wc -w)" != 1 ] \
    || { [ -n "$PATCH" ] && [ ! -f "$PATCH" ]; } || { [ -n "$PATCHES" ] && [ ! -d "$PATCHES" ]; }
then
    echo "usage: TC_SCRATCH=<dir> sh docs/tools/redgreen.sh (--base <commit> | --patch <file> | --patches <dir>) [--keep] pkg.Class[.method]..." >&2
    exit 2
fi

W="$(pwd)"
TOOLS="$(cd "$(dirname "$0")" && pwd)"
TREE="$S/redgreen-tree"
RED_S="$S/redgreen-red"

[ -n "$PATCH" ] && PATCH="$(cd "$(dirname "$PATCH")" && pwd)/$(basename "$PATCH")"

# One.sh takes pkg.Class, or label:pkg.Class.method for one method.  A claim names a method when the segment before
# its last is a test class (testX); unit classes in package folders (org.traincontrol.gui.testX) have more dots.
ARGS=""

for c in $CLAIMS
do
    cls="${c%.*}"
    case "${cls##*.}" in
        test*) ARGS="$ARGS ${cls##*.}:$c";;
        *) ARGS="$ARGS $c";;
    esac
done

# RED, GREEN or NONE for a one.sh log: NONE unless every claim has a Total line under its own heading with a test run.
verdict()
{
    awk -v want="$ARGS" '
        BEGIN { n = split(want, w, " "); for (i = 1; i <= n; i++) got[w[i]] = "NONE" }
        /^--- / { cur = substr($0, 5); next }
        /^Total tests run: [0-9]+, Failures: [0-9]+, Skips: [0-9]+/ && (cur in got) {
            split($0, f, /[^0-9]+/)
            got[cur] = f[3] + 0 > 0 ? "RED" : (f[2] + 0 > f[4] + 0 ? "GREEN" : "NONE")
        }
        END { v = "GREEN"; for (c in got) { if (got[c] == "NONE") { print "NONE"; exit } if (got[c] == "RED") v = "RED" }
              print v }' "$1"
}

# Says which run did not run, with the end of its log, and exits 2.
did_not_run()
{
    echo "redgreen: $1 RUN DID NOT RUN - no Total line with a test run for every claim; the end of its log:"
    tail -8 "$2" | sed "s/^/    /"
    exit 2
}

if [ -n "$PATCHES" ]
then
    BUILD="$S/redgreen-build"
    CP=$(sed -n 's/^CP="\(.*\)"$/\1/p' "$TOOLS/one.sh" | head -1)
    rm -rf "$BUILD" "$RED_S"
    mkdir -p "$RED_S"

    TC_BUILD="$BUILD" TC_SCRATCH="$S" bash "$TOOLS/one.sh" $ARGS > "$S/redgreen-green.txt" 2>&1
    GREEN_STATUS=$?

    echo "GREEN (the working tree):"
    grep -E '^(---|Total tests run|Configuration Failures: [1-9]|\*\*\*)' "$S/redgreen-green.txt" | sed "s/^/    /"
    [ -f "$BUILD/.compiled" ] || { echo "redgreen: the working tree does not compile"; exit 2; }
    [ "$(verdict "$S/redgreen-green.txt")" = NONE ] && did_not_run GREEN "$S/redgreen-green.txt"

    red=0; notred=0; broken=0; none=0

    for P in "$(cd "$PATCHES" && pwd)"/*.patch
    do
        M="$RED_S/mut"
        rm -rf "$M"; mkdir -p "$M/classes"
        FILES=$(sed -n 's|^+++ b/||p' "$P" | tr -d '\r')

        for f in $FILES; do mkdir -p "$M/$(dirname "$f")"; cp "$f" "$M/$f"; done

        if ! (cd "$M" && git apply --ignore-whitespace "$P" 2>/dev/null) \
            || ! "${TC_JAVAC:-/c/Program Files/Java/jdk1.8.0_361/bin/javac}" -nowarn -encoding UTF-8 -implicit:none \
                -d "$M/classes" -cp "$BUILD;$CP" $(for f in $FILES; do echo "$M/$f"; done) > "$M/javac.log" 2>&1
        then
            echo "  DOES NOT COMPILE  $(basename "$P")"; broken=$((broken+1)); continue
        fi

        TC_BUILD="$BUILD" TC_CP_FIRST="$(cygpath -m "$M/classes")" TC_SCRATCH="$RED_S" bash "$TOOLS/one.sh" $ARGS \
            > "$RED_S/run.txt" 2>&1
        first=$(grep -m1 -E 'Total tests run: [0-9]+, Failures: [1-9]' "$RED_S/run.txt")

        case "$(verdict "$RED_S/run.txt")" in
            RED) echo "  RED               $(basename "$P")  ($first)"; red=$((red+1));;
            GREEN) echo "  NOT RED           $(basename "$P")"; notred=$((notred+1));;
            *) echo "  DID NOT RUN       $(basename "$P")  ($(tail -1 "$RED_S/run.txt"))"; none=$((none+1));;
        esac
    done

    [ -z "$KEEP" ] && rm -rf "$BUILD" "$RED_S/mut"
    echo "redgreen --patches: $red red, $notred NOT RED, $none DID NOT RUN, $broken did not compile; green exit $GREEN_STATUS"
    [ "$GREEN_STATUS" -eq 0 ] && [ "$notred" -eq 0 ] && [ "$none" -eq 0 ] && [ "$broken" -eq 0 ]
    exit $?
fi

rm -rf "$TREE" "$RED_S"
mkdir -p "$TREE" "$RED_S"

# The tree the red run uses: HEAD's files, the working tree's tests, and the src/ the mode asks for.
git archive HEAD | tar -x -C "$TREE" || exit 2

rm -rf "$TREE/test" "$TREE/src"
cp -r test "$TREE/test"
cp build.xml "$TREE/build.xml"

[ -f LocDB.data ] && cp LocDB.data "$TREE/LocDB.data"

if [ -n "$BASE" ]
then
    git archive "$BASE" src | tar -x -C "$TREE" || exit 2
    WHAT="src/ of $BASE"
else
    cp -r src "$TREE/src"
    (cd "$TREE" && git apply --ignore-whitespace "$PATCH") || { echo "the patch does not apply to the working tree" >&2; exit 2; }
    WHAT="$(basename "$PATCH") applied"
fi

(cd "$TREE" && TC_SCRATCH="$RED_S" bash "$TOOLS/one.sh" $ARGS) > "$S/redgreen-red.txt" 2>&1

TC_SCRATCH="$S" bash "$TOOLS/one.sh" $ARGS > "$S/redgreen-green.txt" 2>&1
GREEN_STATUS=$?

show()
{
    grep -E '^(---|Total tests run|Configuration Failures: [1-9]|\*\*\*)' "$1" | sed "s/^/    /"
}

echo "RED (the working tree's tests on $WHAT):"
show "$S/redgreen-red.txt"

# cat, not a redirect: a redirect does not expand the glob in sh, and is ambiguous in bash for more than one report
FIRST=$(cat "$RED_S"/oneout/junitreports/TEST-*.xml 2>/dev/null | tr '\n' ' ' | grep -o '<failure[^>]*' | head -1 | cut -c1-300)

[ -n "$FIRST" ] && echo "    first failure: $FIRST"

echo "GREEN (the working tree):"
show "$S/redgreen-green.txt"

[ -z "$KEEP" ] && rm -rf "$TREE"

if grep -q "DOES NOT COMPILE" "$S/redgreen-red.txt"
then
    echo "redgreen: the red tree does not compile (the claim needs the new code to build); use --patch with a mutation instead"

    exit 2
fi

RED=$(verdict "$S/redgreen-red.txt")
GREEN=$(verdict "$S/redgreen-green.txt")

[ "$RED" = NONE ] && did_not_run RED "$S/redgreen-red.txt"
[ "$GREEN" = NONE ] && did_not_run GREEN "$S/redgreen-green.txt"

if [ "$RED" = GREEN ]
then
    echo "redgreen: NOT RED - the claim passed without the change, so it proves nothing"

    exit 1
fi

if [ "$GREEN" != GREEN ] || [ "$GREEN_STATUS" -ne 0 ]
then
    echo "redgreen: red, but NOT GREEN on the working tree"

    exit 1
fi

echo "redgreen: red without the change, green with it"
