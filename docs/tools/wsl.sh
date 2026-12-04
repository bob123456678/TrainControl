#!/bin/bash
#
# Runs test classes on Linux (WSL Ubuntu) under Xvfb, off the Windows desktop and its two window slots.
#
#     sh docs/tools/wsl.sh pkg.Class [label:pkg.Class.m1,pkg.Class.m2] ...      (Git Bash, from the worktree root)
#
# It copies the worktree into ~/tc/<worktree folder> in the Linux file system (rsync: no build output, no git folder;
# cs2_sample_layout comes from `git archive HEAD`, LocDB.data from test/LocDB3_0_0.data, never a checkout's live
# ones), compiles there with Java 8, and runs each class in its own JVM under xvfb-run, TC_LANES (4) at once, each lane
# with its own Xvfb display, data folder, preference node and temp folder.  TC_JAVA=21 runs them on Java 21.
# It prints one.sh's "--- class" and TestNG lines, keeps one.sh's guards (a JVM that outlives its summary by
# TC_HANG_GRACE s or runs TC_CLASS_CAP s is HUNG, a configuration failure or saved data left changed fails, a skip or
# an empty run is not a pass, a method asked for must have run, a write to cs2_sample_layout fails the run), and exits
# 1 on a failure, 2 when only skips.
#
# Only classes in docs/tools/linux-ok.txt run (measured the same on both systems); TC_FORCE=1 runs others.  Fit and
# screenshot claims, focus and clipboard classes stay on Windows.
set -u

TOOLS="$(cd "$(dirname "$0")" && pwd)"

# --selftest: a class off the list is refused, a listed one runs green, a misspelled method fails the run
if [ "${1:-}" = --selftest ]
then
    TC_FORCE= sh "$0" ui.zzNotOnTheList > /dev/null; refused=$?
    out=$(sh "$0" ui.testTheWaitMarkIsAnHourglass "testTheWaitMarkIsAnHourglass:ui.testTheWaitMarkIsAnHourglass.zzNoSuch" 2>&1)
    st=$?
    echo "$out" | grep -E "^---|Total tests|\*\*\*"

    if [ $refused = 2 ] && [ $st = 1 ] && echo "$out" | grep -q "Total tests run: 16, Failures: 0, Skips: 0" \
        && echo "$out" | grep -q "DID NOT RUN EVERY METHOD ASKED FOR"
    then
        echo "wsl.sh selftest: PASS"; exit 0
    fi

    echo "wsl.sh selftest: FAIL (refused $refused, run $st)"; exit 1
fi

if [ "${1:-}" != --inside ]
then
    [ -f build.xml ] && [ $# -gt 0 ] || { echo "usage: sh docs/tools/wsl.sh pkg.Class [label:pkg.Class.m,...] ..." >&2; exit 2; }

    refused=""
    for T in "$@"
    do
        c="$T"
        case "$T" in *:*) c=$(echo "${T#*:}" | cut -d, -f1 | sed 's/\.[^.]*$//');; esac
        tr -d '\r' < "$TOOLS/linux-ok.txt" | grep -qxF "$c" || refused="$refused $c"
    done

    if [ -n "$refused" ] && [ -z "${TC_FORCE:-}" ]
    then
        echo "*** not on docs/tools/linux-ok.txt, so not run (TC_FORCE=1 runs them):$refused ***"
        exit 2
    fi

    NAME=$(basename "$(pwd)")
    SRC="/mnt/$(cygpath -m "$(pwd)" | sed 's|^\(.\):|\L\1|')"

    MSYS_NO_PATHCONV=1 wsl.exe -d Ubuntu -- bash -c "mkdir -p ~/tc/$NAME && rm -rf ~/tc/$NAME/cs2_sample_layout"
    git archive HEAD cs2_sample_layout | MSYS_NO_PATHCONV=1 wsl.exe -d Ubuntu -- bash -c "tar -x -C ~/tc/$NAME"

    J=8; [ "${TC_JAVA:-}" = 21 ] && J=21

    MSYS_NO_PATHCONV=1 wsl.exe -d Ubuntu -- env TC_JAVA="$J" TC_LANES="${TC_LANES:-4}" \
        TC_HANG_GRACE="${TC_HANG_GRACE:-120}" TC_CLASS_CAP="${TC_CLASS_CAP:-3600}" \
        bash "$SRC/docs/tools/wsl.sh" --inside "$SRC" "$NAME" "$@"
    exit $?
fi

# ---- inside Linux ----
SRC="$2"
W=~/tc/"$3"
shift 3
started=$(date +%s)

rsync -a --delete --exclude=/build/ --exclude=/dist/ --exclude=/.git --exclude=/cs2_sample_layout/ \
    --exclude=/LocDB.data --exclude=/UIState.data --exclude=/nbproject/private/ "$SRC/" "$W/" || exit 2
cp "$W/test/LocDB3_0_0.data" "$W/LocDB.data"
cd "$W" || exit 2

fingerprint()
{
    find cs2_sample_layout -type f -print0 | sort -z | while IFS= read -r -d "" f
    do
        printf '%s %s\n' "$(tr -d '\r' < "$f" | md5sum | cut -d' ' -f1)" "$f"
    done
}

live_before=$(fingerprint)

JDK8=/usr/lib/jvm/java-8-openjdk-amd64
JAVA=$JDK8/bin/java JAVA_FLAGS="" TC_JAVA21=/usr/lib/jvm/java-21-openjdk-amd64/bin/java
. docs/tools/java21.sh

CP=$(sed -n 's/^CP="\(.*\)"$/\1/p' docs/tools/one.sh | head -1 | tr ';' ':')
RUN="$W/build/wsl-run-$$"
BUILD="$W/build/wsl-classes"
rm -rf "$W"/build/wsl-run-* "$BUILD"
mkdir -p "$RUN/claims" "$BUILD"

find src test -name "*.java" > "$RUN/files.txt"

if ! "$JDK8/bin/javac" -nowarn -encoding UTF-8 -d "$BUILD" -cp "$CP" @"$RUN/files.txt" 2> "$RUN/javac.log"
then
    echo "*** THE WORKING TREE DOES NOT COMPILE - nothing was run ***"
    grep -i error "$RUN/javac.log" | head -20
    exit 2
fi

echo "(copied and compiled in $(( $(date +%s) - started )) s; Java $TC_JAVA, $TC_LANES lanes)"

printf '%s\n' "$@" > "$RUN/queue"
total=$#

run_lane()
{
    local k=$1 id="wsl-$$-lane$k" i=1 T TARGS out jvm summarised hung st
    local state="$RUN/state-$k"

    mkdir -p "$state/tmp"
    cp LocDB.data "$state/"

    while [ "$i" -le "$total" ]
    do
        if ( set -C; : > "$RUN/claims/$i" ) 2>/dev/null
        then
            T=$(sed -n "${i}p" "$RUN/queue")
            out="$RUN/out-$i"

            case "$T" in *:*) TARGS="-methods ${T#*:}";; *) TARGS="-testclass $T";; esac

            xvfb-run -n $((90 + k)) -s "-screen 0 1920x1080x24" "$JAVA" -Dtraincontrol.anyReceivePort=true -Xmx768m \
                -XX:+ExitOnOutOfMemoryError $JAVA_FLAGS -Dtraincontrol.dataDir="$state" -Dtraincontrol.preferences="$id" \
                -Djava.io.tmpdir="$state/tmp/" -Dtraincontrol.batteryRun="$id" -cp "$BUILD:$CP" org.testng.TestNG \
                -listener support.NoUpdateCheck,support.WindowsNotOnTop,support.DialogWatchdog,support.DataFolderWatch \
                $TARGS -d "$out.d" > "$out.txt" 2>&1 &
            jvm=$!
            summarised=""
            hung=""
            st=$(date +%s)

            while kill -0 "$jvm" 2>/dev/null
            do
                sleep 1
                now=$(date +%s)
                if [ -z "$summarised" ] && grep -q "Total tests run" "$out.txt"; then summarised=$now; fi
                if [ -n "$summarised" ] && [ $((now - summarised)) -ge "$TC_HANG_GRACE" ]; then hung="its JVM did not exit $TC_HANG_GRACE s after its summary"; fi
                if [ $((now - st)) -ge "$TC_CLASS_CAP" ]; then hung="its JVM was still running after $TC_CLASS_CAP s"; fi
                if [ -n "$hung" ]; then break; fi
            done

            if [ -n "$hung" ]; then echo "$hung" > "$out.hung"; fi

            # this lane's JVMs, whatever the class left behind; xvfb-run then takes its display down
            pkill -9 -f -- "^$JAVA .*-Dtraincontrol.batteryRun=$id " 2>/dev/null
            wait "$jvm" 2>/dev/null
            echo $(( $(date +%s) - st )) > "$out.secs"
        fi

        i=$((i + 1))
    done

    rm -rf ~/.java/.userPrefs/traincontrol-test-runs/"$id"
}

k=1
pids=""
while [ "$k" -le "$TC_LANES" ]; do run_lane "$k" & pids="$pids $!"; k=$((k + 1)); done
wait $pids

BAD=0
SKIPPED=0
i=1

for T in "$@"
do
    out="$RUN/out-$i"
    i=$((i + 1))
    echo "--- $T"

    if [ -f "$out.hung" ]
    then
        echo "*** $T HUNG - $(cat "$out.hung"); this lane's JVMs were ended ***"
        BAD=$((BAD + 1)); continue
    fi

    grep -E "Total tests run|Configuration Failures|FAILED|java.lang.Assertion|at regression|at core" "$out.txt"

    if ! grep -q "Total tests run" "$out.txt"
    then
        if grep -q "UNANSWERED DIALOG" "$out.txt"; then grep -m1 "UNANSWERED DIALOG" "$out.txt"
        elif grep -q OutOfMemoryError "$out.txt"; then echo "*** $T RAN OUT OF MEMORY ***"
        else echo "*** $T PRINTED NO SUMMARY - it did not run.  Last lines:"; tail -5 "$out.txt" | sed 's/^/    /'
        fi
        BAD=$((BAD + 1)); continue
    fi

    summary=$(grep 'Total tests run' "$out.txt" | tail -1)
    config=$(grep 'Configuration Failures' "$out.txt" | tail -1)

    if [ -n "$config" ] && ! echo "$config" | grep -q "Configuration Failures: 0"
    then
        echo "*** $T HAD A CONFIGURATION FAILURE - a @Before or @After threw ***"
        BAD=$((BAD + 1)); continue
    fi

    if grep -aq 'SAVED DATA LEFT CHANGED' "$out.txt"
    then
        grep -a -m1 'SAVED DATA LEFT CHANGED' "$out.txt"
        BAD=$((BAD + 1)); continue
    fi

    case "$T" in
        *:*)
            missing=""
            for m in $(echo "${T#*:}" | tr ',' ' ')
            do
                grep -F "signature=\"${m##*.}(" "$out.d/testng-results.xml" 2>/dev/null | grep -qF "instance:${m%.*}@" \
                    || missing="$missing $m"
            done
            if [ -n "$missing" ]; then echo "*** $T DID NOT RUN EVERY METHOD ASKED FOR - no result for:$missing ***"; BAD=$((BAD + 1)); continue; fi
            ;;
    esac

    if ! echo "$summary" | grep -q "Failures: 0"; then BAD=$((BAD + 1))
    elif echo "$summary" | grep -q "Total tests run: 0"; then echo "*** $T RAN NOTHING - $summary"; SKIPPED=$((SKIPPED + 1))
    elif ! echo "$summary" | grep -q "Skips: 0"; then echo "*** $T SKIPPED TESTS - $summary"; SKIPPED=$((SKIPPED + 1))
    fi
done

echo "(wall $(( $(date +%s) - started )) s; class seconds: $(cat "$RUN"/out-*.secs 2>/dev/null | awk '{ s += $1 } END { print s }'))"

if [ "$live_before" != "$(fingerprint)" ]
then
    echo "*** THESE TESTS WROTE TO cs2_sample_layout (the copy in $W, from git) - a test that writes there is a defect ***"
    exit 1
fi

if [ "$BAD" -gt 0 ]; then echo ""; echo "*** $BAD of the classes above did not come back clean ***"; exit 1; fi
if [ "$SKIPPED" -gt 0 ]; then echo ""; echo "*** $SKIPPED of the classes above tested nothing - no failures, but not a pass ***"; exit 2; fi
exit 0
