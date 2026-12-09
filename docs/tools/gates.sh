#!/bin/sh
#
# The automatic gates for a merge to dev (RELEASE.md section 2), one PASS or FAIL line each.
#
#     TC_SCRATCH=<C:/ dir> sh docs/tools/gates.sh <base> [--layouts | --full]
#
# Builders: run `sh docs/tools/precheck.sh` before reporting; it runs the window-free guards and SpotBugs without a window.
#
# Run from the project root, as one background command; each run waits for its own test slot.  <base> is what the
# branch is merged onto (dev).  The gates, in order:
#
#   guards    the standing guard classes plus `affected.py --guards <base>`, through one.sh, at most 15 a run
#   spotbugs  no SpotBugs finding beyond docs/tools/spotbugs-baseline.txt (spotbugs.sh, about a minute)
#   fit       ui.testEveryLanguageFits: every window in every language; it opens windows, so it takes a window slot
#   updater   core.testTheLastReleaseUpdatesToThisBuild: the last release's updater finds, takes and starts the jar
#             `ant clean package-for-store` builds from HEAD in a scratch copy, as a release is built (commit first)
#   layouts   old-setups.sh --no-live against the last release tag: what both builds read from the test setups; only
#             with --layouts (2 trips a setup, over 20 minutes: once a batch) or --full (the routine 6, before a release)
#
# The last release tag is the highest v<n>_<n>... (no beta, none of the 1.x tags without an underscore).  Nothing here
# reads cs2_sample_layout, Adam's live railway.  TC_GATES="spotbugs fit" runs only the gates it names.
# A gate not run prints SKIPPED.  Exit 0 only when every gate run passed; the logs are under $TC_SCRATCH/gates.

set -u

S="${TC_SCRATCH:-}"
BASE="${1:-}"
TOOLS="$(cd "$(dirname "$0")" && pwd)"
ANT="${TC_ANT:-C:/Program Files/NetBeans-18/netbeans/extide/ant}"
JAVA8="${TC_JAVA:-/c/Program Files/Java/jdk1.8.0_361/bin/java}"

if [ -z "$S" ] || [ ! -d "$S" ] || [ -z "$BASE" ] || [ ! -f build.xml ]
then
    echo "usage: TC_SCRATCH=<dir> sh docs/tools/gates.sh <base> [--layouts | --full]" >&2
    exit 2
fi

# affected.py reads an unknown base as no change at all
if ! git rev-parse --quiet --verify "$BASE^{commit}" > /dev/null
then
    echo "gates: $BASE is not a commit" >&2
    exit 2
fi

GATES="guards spotbugs fit updater"
TRIPS=2

case "${2:-}" in
    --layouts) GATES="$GATES layouts";;
    --full) GATES="$GATES layouts"; TRIPS=6;;
esac

GATES="${TC_GATES:-$GATES}"
LOGS="$S/gates"
mkdir -p "$LOGS"

TC_LAST_RELEASE="$(git tag --list 'v*' | grep -E '^v[0-9]+(_[0-9]+)+[a-z]?$' | sort -t_ -k1.2,1n -k2,2n -k3,3n -k4,4n | tail -1)"
export TC_LAST_RELEASE

if [ -z "$TC_LAST_RELEASE" ]; then echo "gates: no release tag found" >&2; exit 2; fi

STANDING="regression.testEveryTestIsInTheBattery regression.testNoNewCopies regression.testCommentsStayLean
regression.testTestSleepsOnlyGoDown regression.testJavadocsAreAttached core.testMessageBundles
regression.testEveryMessageKeyIsAskedFor regression.testEveryScenarioIsUsedAndSaysSo regression.testBlankLinesStayLean
regression.testEveryDialogHasARealParent core.testTranslationsKeepTheirShape regression.testASlowStationCannotHangTheWindow"

RESULTS=""
failed=0

# say <gate> <status> <detail>
say()
{
    if [ "$2" = 0 ]; then line="PASS $1"; else line="FAIL $1"; failed=1; fi
    RESULTS="$RESULTS$line  $3
"
    echo "$line  $3"
}

run_classes()
{
    TC_SCRATCH="$S" sh "$TOOLS/one.sh" "$@"
}

for gate in $GATES
do
    log="$LOGS/$gate.log"
    : > "$log"

    case "$gate" in
        guards)
            # Without affected.py's classes the gate would pass on the standing ones alone, so its failure fails it
            if ! py -3 "$TOOLS/affected.py" "$BASE" --guards > "$LOGS/affected.txt" 2> "$LOGS/affected.err"
            then
                say guards 1 "affected.py failed: $(grep -v '^ *$' "$LOGS/affected.err" | tail -1)"
                continue
            fi

            # The fit test is its own gate below, so it is not run twice
            classes="$(printf '%s\n' $STANDING $(cat "$LOGS/affected.txt") | tr -d '\r' | grep -v '^ui.testEveryLanguageFits$' \
                | sort -u)"
            status=0
            set -- $classes
            while [ $# -gt 0 ]
            do
                chunk=""
                n=0
                while [ $# -gt 0 ] && [ $n -lt 15 ]; do chunk="$chunk $1"; n=$((n + 1)); shift; done
                run_classes $chunk >> "$log" 2>&1 || status=1
            done
            say guards $status "$(echo $classes | wc -w) classes; $(grep -c '^Total tests run' "$log") reported"
            ;;
        spotbugs)
            TC_SCRATCH="$S" bash "$TOOLS/spotbugs.sh" > "$log" 2>&1
            status=$?
            say spotbugs $status "$(grep -m1 'findings' "$log")"
            ;;
        fit)
            run_classes ui.testEveryLanguageFits > "$log" 2>&1
            status=$?
            say fit $status "$(grep -m1 '^Total tests run' "$log")"
            ;;
        updater)
            # HEAD's tree less the live railway, built as a release is; ANT names Apache Ant's folder.  Without
            # nbproject/private, as a release's detached worktree is: it holds NetBeans' own settings (the IDE's
            # user.properties.file, javac.debug, which build-impl.xml defaults to true), and the build needs none of it
            store="$LOGS/store-build"
            rm -rf "$store"
            mkdir -p "$store"

            if ! git archive HEAD -- . ':(exclude)cs2_sample_layout' | tar -x -C "$store" \
                || ! (cd "$store" && JAVA_HOME="${TC_JAVA_HOME:-C:/Program Files/Java/jdk1.8.0_361}" "$JAVA8" \
                    -Dant.home="$ANT" -cp "$ANT/lib/ant-launcher.jar" org.apache.tools.ant.launch.Launcher -noinput \
                    clean package-for-store) > "$log" 2>&1
            then
                say updater 1 "ant clean package-for-store failed; see $log"
                continue
            fi

            TC_UPDATE_JAR="$store/store/TrainControl.jar" run_classes core.testTheLastReleaseUpdatesToThisBuild \
                >> "$log" 2>&1
            status=$?
            dirty=""
            [ -n "$(git status --porcelain -- src build.xml nbproject)" ] && dirty="; HEAD's jar, src has uncommitted changes"
            say updater $status "$TC_LAST_RELEASE took the store jar of HEAD $(git rev-parse --short HEAD); \
$(grep -m1 '^Total tests run' "$log")$dirty"
            ;;
        layouts)
            started=$(date +%s)
            TC_OLD_SETUPS_TRIPS=$TRIPS TC_SCRATCH="$S" sh "$TOOLS/old-setups.sh" --no-live "$TC_LAST_RELEASE" > "$log" 2>&1
            status=$?
            say layouts $status "against $TC_LAST_RELEASE, $TRIPS trips, $(( ($(date +%s) - started) / 60 )) min; \
$(grep -m1 '^files compared' "$log")"
            ;;
        *)
            say "$gate" 1 "no such gate"
            ;;
    esac
done

# A gate not run says so, so four PASS lines never read as the whole set
for gate in guards spotbugs fit updater layouts
do
    case " $GATES " in *" $gate "*) continue;; esac

    why="not in TC_GATES"
    [ -z "${TC_GATES:-}" ] && why="only with --layouts or --full"
    RESULTS="${RESULTS}SKIPPED $gate  $why
"
done

echo ""
echo "gates against $BASE (last release $TC_LAST_RELEASE):"
printf '%s' "$RESULTS"

exit $failed
