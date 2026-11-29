#!/bin/bash
#
# Self-test of redgreen.sh's verdicts (OB-531) and of wait-for-slot.sh keeping TC_SCRATCH through a wait.
#
# Usage:   bash docs/tools/test-redgreen.sh [<redgreen.sh to test>]
#
# Runs no test class: the redgreen.sh under test is copied into a temp folder beside a fake one.sh that prints the log
# each scene names (RG_RED for the red run, RG_GREEN for the green one), and runs in a small git repository of its own.
# A red run that printed only a usage message once counted as red.  About 40 s (one 30 s slot wait).  Exits 0 when
# every check passes, 1 otherwise.

set -u

HERE="$(cd "$(dirname "$0")" && pwd)"
RG="${1:-$HERE/redgreen.sh}"
T="$(mktemp -d)"
FAILS=0

trap 'rm -rf "$T"' EXIT

mkdir -p "$T/tools" "$T/repo/src" "$T/repo/test" "$T/s" "$T/p"
cp "$RG" "$T/tools/redgreen.sh"

cat > "$T/tools/one.sh" <<'FAKE'
#!/bin/bash
# The red run is the one in redgreen-tree (--patch) or with TC_CP_FIRST (--patches)
case "$(pwd)" in */redgreen-tree) mode="$RG_RED";; *) mode="${TC_CP_FIRST:+$RG_RED}"; mode="${mode:-$RG_GREEN}";; esac
[ -n "${TC_BUILD:-}" ] && mkdir -p "$TC_BUILD" && touch "$TC_BUILD/.compiled"
case "$mode" in
    usage) echo "TC_SCRATCH must name a scratch directory." >&2; exit 2;;
    zero) for t; do echo "--- $t"; echo "Total tests run: 0, Failures: 0, Skips: 0"; done; exit 2;;
    other) echo "--- core.testOther"; echo "Total tests run: 1, Failures: 1, Skips: 0"; exit 1;;
    fail) for t; do echo "--- $t"; echo "Total tests run: 1, Failures: 1, Skips: 0"; done; exit 1;;
    pass) for t; do echo "--- $t"; echo "Total tests run: 1, Failures: 0, Skips: 0"; done; exit 0;;
esac
FAKE

cd "$T/repo" || exit 1
printf 'a\n' > src/A.java; printf 't\n' > test/t; printf '<project/>\n' > build.xml
git init -q && git config core.autocrlf false && git add -A && git -c user.email=t@t -c user.name=t commit -qm t
printf 'b\n' > src/A.java; git diff src > "$T/p/m.patch"; git diff src > "$T/m.patch"; git checkout -q -- src

# check <name> <expected exit> <expected text> <mode flag> <patch> RG_RED RG_GREEN
check()
{
    out=$(RG_RED="$6" RG_GREEN="$7" TC_JAVAC=true TC_SCRATCH="$T/s" bash "$T/tools/redgreen.sh" "$4" "$5" \
        core.testX.testY 2>&1)
    rc=$?

    if [ "$rc" = "$2" ] && printf '%s' "$out" | grep -qF "$3"
    then
        echo "PASS  $1"
    else
        echo "FAIL  $1 (exit $rc, wanted $2 and \"$3\"):"; printf '%s\n' "$out" | tail -4 | sed 's/^/      /'
        FAILS=$((FAILS+1))
    fi
}

check "a red run that printed only a usage message is not red" 2 "RED RUN DID NOT RUN" --patch "$T/m.patch" usage pass
check "a red run whose method ran nothing is not red" 2 "RED RUN DID NOT RUN" --patch "$T/m.patch" zero pass
check "a failure under another class's heading is not red" 2 "RED RUN DID NOT RUN" --patch "$T/m.patch" other pass
check "a green run that did not run is not green" 2 "GREEN RUN DID NOT RUN" --patch "$T/m.patch" fail usage
check "a clean red run is NOT RED" 1 "NOT RED" --patch "$T/m.patch" pass pass
check "red, but a failing green run is NOT GREEN" 1 "NOT GREEN" --patch "$T/m.patch" fail fail
check "red then green" 0 "red without the change, green with it" --patch "$T/m.patch" fail pass
check "--patches: a usage message is DID NOT RUN" 1 "DID NOT RUN       m.patch" --patches "$T/p" usage pass
check "--patches: a green run that did not run" 2 "GREEN RUN DID NOT RUN" --patches "$T/p" fail usage
check "--patches: a clean red run is NOT RED" 1 "0 red, 1 NOT RED" --patches "$T/p" pass pass
check "--patches: red" 0 "1 red, 0 NOT RED, 0 DID NOT RUN" --patches "$T/p" fail pass

# wait-for-slot.sh: a scratch directory removed while the run waited is there again for the retry
cat > "$T/waiter.sh" <<FAKE
. "$HERE/wait-for-slot.sh"
[ -d "\$TC_SCRATCH" ] || { echo "TC_SCRATCH must name a scratch directory."; exit 2; }
[ -f "$T/refused" ] && { echo "ran"; exit 0; }
touch "$T/refused"; rm -rf "\$TC_SCRATCH"; echo "nothing was run"; exit 2
FAKE
mkdir -p "$T/ws"
out=$(TC_SCRATCH="$T/ws" bash "$T/waiter.sh" 2>&1)
case "$out" in
    *ran*) echo "PASS  a scratch directory removed during a slot wait is made again";;
    *) echo "FAIL  a scratch directory removed during a slot wait is made again: $out"; FAILS=$((FAILS+1));;
esac

[ "$FAILS" = 0 ] && echo "test-redgreen: all checks pass" || echo "test-redgreen: $FAILS FAILED"
[ "$FAILS" = 0 ]
