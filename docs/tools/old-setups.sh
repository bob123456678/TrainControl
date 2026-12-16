#!/bin/sh
#
# Proves old setups mean what they meant (FR-111): the same files, read by an older build and by this working tree.
#
#     TC_SCRATCH=<scratch> sh docs/tools/old-setups.sh [--no-live] <base-commit>   # side by side, and the comparison
#     TC_SCRATCH=<scratch> sh docs/tools/old-setups.sh --opens-in <commit>    # the new features, opened by an older build
#
# Run from the project root, as one background command; each one.sh waits for its own test slot.
#
# Side by side: a detached worktree of <base-commit> under $TC_SCRATCH gets a copy of support.SetupDump and
# core.testSetupDumpComparesBuilds; both builds dump every test layout, every autonomy format fixture and one read-only
# copy of cs2_sample_layout (not with --no-live, as agents and the gate in gates.sh run it); docs/tools/old-setups.py
# compares them file by file, says how many answers it compared and prints the first differences.  Exit 0 only when every
# file is the same, what each build writes on a load and save with no change among them, and at least one Return Home
# plan was compared.  A Return Home plan's moves are compared too when both builds plan by route work (OB-413); against
# an older build, 3.0.8 included, whose wall clock picks among plans run to run, they are printed and do not fail (see
# old-setups.py).
# The 3.0.8 build is the tag `v3_0_8`.  Later builders: also the commit your branch started from.  TC_KEEP=1 keeps the base
# worktree.
#
# TC_OLD_SETUPS_LOCOS, _ROUTES and _TRIPS size the sample.  Routine use is 6 trips a setup, over 10 minutes a build, so
# schedule it with whoever owns the test slots; TC_OLD_SETUPS_TRIPS=30 is the full sample, about 50 minutes a build.
# TC_OLD_SETUPS_ONLY=<part of a setup's name> dumps only the setups it names, and is the way to look again at one.
#
# --opens-in: the same worktree trick for core.testASetupFromANewerBuildOpens over test/layouts/saved-by-3-1-0, and for
# core.testAGuardSavedByAddressOpensInAnOlderBuild over saved-by-3-1-6, then the files that build saved are read back
# by this one.  The 3.0.8 build is the tag `v3_0_8` (it is only renumbered).

set -u

S="${TC_SCRATCH:-}"
LIVE=1

if [ "${1:-}" = "--no-live" ]
then
    LIVE=""
    unset TC_OLD_SETUPS_LIVE
    shift
fi
W="$(pwd)"
TOOLS="$(cd "$(dirname "$0")" && pwd)"

if [ -z "$S" ] || [ ! -d "$S" ] || [ ! -f build.xml ] || [ $# -lt 1 ]
then
    echo "usage: TC_SCRATCH=<dir> sh docs/tools/old-setups.sh ([--no-live] <base-commit> | --opens-in <commit>)" >&2
    exit 2
fi

TC_OLD_SETUPS_TRIPS="${TC_OLD_SETUPS_TRIPS:-6}"
export TC_OLD_SETUPS_TRIPS

OUT="$S/old-setups"
OTHER="$OUT/other-build"

mkdir -p "$OUT"

# The older build in a worktree of its own, its data folder and scratch set up by env.sh.
if [ "$1" = "--opens-in" ]
then
    COMMIT="$2"
else
    COMMIT="$1"
fi

# Without a locomotive database one build sees no trains, and every answer about a train reads as a difference.
if [ ! -f LocDB.data ]
then
    echo "old-setups: this worktree has no LocDB.data, so the comparison cannot mean anything; nothing was run.  Run: sh docs/tools/env.sh ." >&2
    exit 2
fi

git worktree remove --force "$OTHER" 2>/dev/null
git worktree add --detach "$OTHER" "$COMMIT" >/dev/null || exit 2

OTHER_SCRATCH="$(sh "$TOOLS/env.sh" "$OTHER" | sed -n 's/^TC_SCRATCH=//p')"

if [ ! -f "$OTHER/LocDB.data" ]
then
    echo "old-setups: the worktree of $COMMIT has no LocDB.data after env.sh; nothing was run." >&2
    exit 2
fi

copy_in()
{
    cp "test/$1" "$OTHER/test/$1" || exit 2
}

status=0

if [ "$1" = "--opens-in" ]
then
    copy_in support/Scenario.java

    # Each fixture with the class that opens it
    for pair in saved-by-3-1-0:testASetupFromANewerBuildOpens saved-by-3-1-6:testAGuardSavedByAddressOpensInAnOlderBuild
    do
        fixture="${pair%%:*}"
        claim="core.${pair#*:}"
        copy_in "core/${pair#*:}.java"

        rm -rf "$OTHER/test/layouts/$fixture" "$OUT/older-$fixture"
        cp -r "test/layouts/$fixture" "$OTHER/test/layouts/$fixture" || exit 2
        cp -r "test/layouts/$fixture" "$OUT/older-$fixture" || exit 2

        (cd "$OTHER" && TC_OLDER_SAVES_TO="$OUT/older-$fixture" TC_SCRATCH="$OTHER_SCRATCH" \
            sh docs/tools/one.sh "$claim") || status=1

        TC_OLDER_SAVED="$OUT/older-$fixture" TC_SCRATCH="$S" sh docs/tools/one.sh "$claim" || status=1
    done
else
    copy_in support/Scenario.java
    copy_in support/SetupDump.java
    copy_in core/testSetupDumpComparesBuilds.java

    # A build from before 3.1.8 has these methods on Layout and AutonomySession themselves (FR-343).
    if [ ! -f "$OTHER/src/org/traincontrol/automation/RunControl.java" ]
    then
        sed -i -E 's/\.(checks|journeys|standingTrains|explanations)\(\)\././g' "$OTHER/test/support/SetupDump.java"
    fi

    # One copy, so both read the same railway whatever the live one does meanwhile; LayoutSandbox copies it again.
    rm -rf "$OUT/base" "$OUT/new" "$OUT/live-copy"

    if [ -n "$LIVE" ]
    then
        cp -r cs2_sample_layout "$OUT/live-copy" || exit 2
        TC_OLD_SETUPS_LIVE="$OUT/live-copy"
        export TC_OLD_SETUPS_LIVE
    fi

    (cd "$OTHER" && TC_OLD_SETUPS_OUT="$OUT/base" TC_SCRATCH="$OTHER_SCRATCH" \
        sh docs/tools/one.sh core.testSetupDumpComparesBuilds) || status=1

    if [ ! -d "$OUT/base" ]
    then
        echo "old-setups: $COMMIT dumped nothing (does support.SetupDump compile there?), so there is nothing to compare." >&2
        exit 2
    fi

    TC_OLD_SETUPS_OUT="$OUT/new" TC_SCRATCH="$S" sh docs/tools/one.sh core.testSetupDumpComparesBuilds || status=1

    py -3 "$TOOLS/old-setups.py" "$OUT/base" "$OUT/new" || status=1
fi

[ -n "${TC_KEEP:-}" ] || git worktree remove --force "$OTHER"

exit $status
