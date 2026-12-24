#!/bin/sh
#
# A builder's check before reporting (FR-288): the window-free guards and SpotBugs in one call.
#
#     TC_SCRATCH=<C:/ dir> sh docs/tools/precheck.sh
#
# Run once from the worktree root at the final commit.  One PASS or FAIL line per guard class and one for SpotBugs;
# exit 0 only when all pass.  The merge check still runs everything (gates.sh: affected guards, fit, updater, layouts).
#
# Each class below only reads files under src, test, docs/tools or resources and opens no window, so it takes no
# slotrun (desktop) slot and shows nothing on screen; one.sh takes its usual one test slot, as any run does:
#   testEveryTestIsInTheBattery       reads build.xml, serial-lane.txt and the test sources
#   testNoNewCopies                   duplicate code in src and test, by text
#   testCommentsStayLean              comment share and size pins, by text
#   testBlankLinesStayLean            blank-line pins in src, by text
#   testTestSleepsOnlyGoDown          the sleep ratchet over test sources
#   testJavadocsAreAttached           javadoc placement in src, by text
#   testEveryDialogHasARealParent     dialog calls in src, by text
#   testEveryMessageKeyIsAskedFor     every bundle key is used in src, by text
#   testEveryScenarioIsUsedAndSaysSo  test/layouts folders against the tests that name them, by text
#   testEditorSurfaceRules            source rules (paint never creates an accessory, ...) by text; only static calls
#   core.testMessageBundles           the 10 bundles hold the same keys and escapes (properties files only)
#   core.testMessagesStayShort        bundle value lengths
#   core.testTranslationsKeepTheirShape  translations keep placeholders, tags, terms; no key name shown as text (bundles, src)
#   regression.testASlowStationCannotHangTheWindow  network reads set timeouts; window calls onto station reads listed (src)
# A guard that opens a window (ui.* classes) is not here; the merge check runs it.

set -u

S="${TC_SCRATCH:-}"
TOOLS="$(cd "$(dirname "$0")" && pwd)"

if [ -z "$S" ] || [ ! -d "$S" ] || [ ! -f build.xml ]
then
    echo "usage: TC_SCRATCH=<dir> sh docs/tools/precheck.sh   (from the worktree root)" >&2
    exit 2
fi

OUT="$S/precheck"
mkdir -p "$OUT"
CLASSES="regression.testEveryTestIsInTheBattery regression.testNoNewCopies regression.testCommentsStayLean
regression.testBlankLinesStayLean regression.testTestSleepsOnlyGoDown regression.testJavadocsAreAttached
regression.testEveryDialogHasARealParent regression.testEveryMessageKeyIsAskedFor
regression.testEveryScenarioIsUsedAndSaysSo regression.testEditorSurfaceRules
core.testMessageBundles core.testMessagesStayShort core.testTranslationsKeepTheirShape
regression.testASlowStationCannotHangTheWindow"

started=$(date +%s)
failed=0

# SpotBugs compiles into $S/spotbugs and one.sh into $S/build, so the two run side by side
TC_SCRATCH="$S" bash "$TOOLS/spotbugs.sh" > "$OUT/spotbugs.log" 2>&1 &
sb=$!

TC_SCRATCH="$S" sh "$TOOLS/one.sh" $CLASSES > "$OUT/guards.log" 2>&1
one=$?

wait "$sb"
sbs=$?

for c in $CLASSES
do
    # the lines between this class's "--- " header and the next
    block=$(awk -v h="--- $c" '$0 == h {on = 1; next} /^--- / {on = 0} /classes above/ {on = 0} on' "$OUT/guards.log")

    if echo "$block" | grep -q '^Total tests run.*Failures: 0, Skips: 0' && ! echo "$block" | grep -qE '\*\*\*|FAILED|Assertion'
    then
        echo "PASS $c"
    else
        echo "FAIL $c: $(echo "$block" | grep -m1 -E 'Assertion|\*\*\*|FAILED|Total tests run' | cut -c1-200)"
        failed=1
    fi
done

if [ "$sbs" = 0 ]; then echo "PASS spotbugs  $(grep -m1 'findings' "$OUT/spotbugs.log")"
else echo "FAIL spotbugs  $(grep -v '^ *$' "$OUT/spotbugs.log" | tail -3 | tr '\n' ' ')"; failed=1; fi

# one.sh's own status, for a compile failure or a refusal that left no class block
if [ "$one" != 0 ] && [ "$failed" = 0 ]; then echo "FAIL one.sh exited $one; see $OUT/guards.log"; failed=1; fi

echo "precheck $( [ $failed = 0 ] && echo PASS || echo FAIL ), $(( $(date +%s) - started )) s; logs in $OUT"
exit $failed
