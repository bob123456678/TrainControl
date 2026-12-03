#!/bin/bash
#
# Linux against Windows: draws the windows the language fit classes draw on both systems and compares them (FR-279).
#
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh               (Git Bash, worktree root; 3 to 11 minutes)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --windows-fonts  (the same with Windows' fonts on Linux)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --compare     (compares the last run again; nothing is drawn)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --pairs       (as --compare, and every pair side by side in pairs/)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --rebaseline  (accepts the last run's A and B into the baseline)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --stock       (only Linux again, its own fonts; needs a full run)
#     TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh --selftest    (needs a full run first; about 2 minutes)
#
# The four ui.testEveryLanguageFits* classes run in English and German (TC_LANGUAGES=en,de) with TC_TREE_DUMP=1, so
# support.LanguageFit writes every window and tab it pictures with its component tree beside it.  Windows: through
# docs/tools/one.sh, prefixed by TC_SLOTRUN when set (a hidden-desktop slot runner).  At the same time Linux: WSL
# Ubuntu, Java 8, each class in its own Xvfb (1920x1080), from a copy of the worktree in ~/tc/linuxvis (cs2_sample_layout
# from `git archive HEAD`, LocDB.data from test/LocDB3_0_0.data, never a checkout's live ones).  A red fit claim is
# not a failure here: only the trees are compared.  Linux draws with its own fonts, as a machine without Windows' fonts
# would: the font names written into the windows (Segoe UI, Tahoma) become the look and feel's font (FR-280), and a B
# "fell back to Dialog" is one the swap missed.  --windows-fonts adds Windows' fonts (/etc/fonts/conf.d/60-windows-fonts.conf)
# and must find no A or B at all.
#
# docs/tools/LinuxVis.java (WSL's Java 21) compares each pair of trees, component by component, and grades:
#   A  broken on Linux: text wider than its component (more than 3 px), a line of a fit class's *-clipped.txt that
#      Windows does not have (table headings, menus, tab titles), a component overlapping one it does not overlap on
#      Windows, or cut off by the window's edge
#   B  wrong but usable: an icon missing, a font asked for by name that fell back, a component missing or of another
#      class, the window more than 10% (and 40 px) larger
#   C  font metrics: positions and sizes that moved, counted per window, never failing
# Writes TC_SCRATCH/linuxvis/report.txt and sheets/<letter>.png per A or B (Windows left, Linux right, the component
# outlined).  Lines of docs/tools/linuxvis-baseline.txt are accepted differences.  Exits 1 on an A or B not in it, 2 when
# a side drew nothing or the pairs do not match.
#
# --selftest runs only the Linux half of ui.testEveryLanguageFitsTheSettingsWindows twice against the last full run's
# Windows trees: as committed (must pass) and with docs/tools/linuxvis-selftest.patch narrowing a label in the copy
# (must exit 1 naming the English Preset Speed label as clipped).
set -u

TOOLS="$(cd "$(dirname "$0")" && pwd)"
CLASSES="ui.testEveryLanguageFits ui.testEveryLanguageFitsTheEditors ui.testEveryLanguageFitsThePopups ui.testEveryLanguageFitsTheSettingsWindows"
J21=/usr/lib/jvm/java-21-openjdk-amd64/bin/java

if [ "${1:-}" = --inside ]
then
    # ---- inside Linux: $2 the worktree as /mnt, $3 the output folder as /mnt, $4 a patch or "", $5 1 for --stock,
    # then the classes ----
    SRC="$2"; OUTW="$3"; PATCH="$4"; STOCK="$5"; shift 5
    L=~/tc/linuxvis
    mkdir -p "$L" && cd "$L" || exit 2
    rsync -a --delete --exclude=/build/ --exclude=/dist/ --exclude=/.git --exclude=/cs2_sample_layout/ \
        --exclude=/LocDB.data --exclude=/UIState.data --exclude=/nbproject/private/ "$SRC/" "$L/" || exit 2
    cp test/LocDB3_0_0.data LocDB.data

    # --stock: fontconfig without /etc/fonts/conf.d/60-windows-fonts.conf, as a Linux machine without Windows' fonts
    if [ "$STOCK" = 1 ]
    then
        F=~/tc/fonts-stock
        rm -rf "$F" && mkdir -p "$F/conf.d"
        for c in /etc/fonts/conf.d/*.conf; do [ "${c##*/}" = 60-windows-fonts.conf ] || ln -s "$c" "$F/conf.d/"; done
        sed "s|>conf.d<|>$F/conf.d<|" /etc/fonts/fonts.conf > "$F/fonts.conf"
        export FONTCONFIG_FILE="$F/fonts.conf"
    fi

    # Java keeps the font files fontconfig listed under ~/.java/fonts, so a --stock JVM gets a home of its own
    k=0
    for T in "$@"; do k=$((k + 1)); HOMES[$k]=""; [ "$STOCK" = 1 ] && HOMES[$k]="-Duser.home=$L/build/lv/home$k"; done
    # the copy's Java files are CRLF, and so is the patch once git checks it out: patch both as LF
    [ -z "$PATCH" ] || { mkdir -p build && tr -d '\r' < "$PATCH" > build/lv-selftest.patch && sed -n 's|^+++ b/||p' build/lv-selftest.patch | xargs sed -i 's/\r$//' && patch -s -p1 < build/lv-selftest.patch; } \
        || { echo "*** the self-test patch does not apply ***"; exit 2; }

    JDK8=/usr/lib/jvm/java-8-openjdk-amd64
    CP=$(sed -n 's/^CP="\(.*\)"$/\1/p' docs/tools/one.sh | head -1 | tr ';' ':')
    rm -rf build/lv && mkdir -p build/lv/classes build/lv/shots
    find src test -name "*.java" > build/lv/files.txt
    "$JDK8/bin/javac" -nowarn -encoding UTF-8 -d build/lv/classes -cp "$CP" @build/lv/files.txt 2> build/lv/javac.log \
        || { echo "*** the copy does not compile ***"; grep error build/lv/javac.log | head; exit 2; }

    k=0
    for T in "$@"
    do
        k=$((k + 1)); st="$L/build/lv/state$k"; id="linuxvis-$$-$k"
        mkdir -p "$st/tmp" && cp LocDB.data "$st/"
        ( TC_SCRATCH="$L/build/lv/shots" TC_TREE_DUMP=1 TC_LANGUAGES=en,de timeout 900 xvfb-run -n $((80 + k)) \
            -s "-screen 0 1920x1080x24" "$JDK8/bin/java" -Dtraincontrol.anyReceivePort=true -Xmx768m \
            -Dtraincontrol.dataDir="$st" -Dtraincontrol.preferences="$id" -Djava.io.tmpdir="$st/tmp/" \
            -Dtraincontrol.batteryRun="$id" ${HOMES[$k]} -cp "build/lv/classes:$CP" org.testng.TestNG \
            -listener support.NoUpdateCheck,support.WindowsNotOnTop,support.DialogWatchdog,support.DataFolderWatch \
            -testclass "$T" -d "$st/out" > "build/lv/$T.txt" 2>&1
          rm -rf ~/.java/.userPrefs/traincontrol-test-runs/"$id" ) &
    done
    wait

    for T in "$@"; do echo "linux $T: $(grep -h 'Total tests run' "build/lv/$T.txt" | tail -1)"; done
    rm -rf "$OUTW" && mkdir -p "$OUTW" && find build/lv/shots/language-shots -maxdepth 1 -type f -exec cp -t "$OUTW" {} +
    exit 0
fi

[ -f build.xml ] && [ -n "${TC_SCRATCH:-}" ] || { echo "usage: TC_SCRATCH=<dir> sh docs/tools/linuxvis.sh [--compare|--rebaseline|--selftest]" >&2; exit 2; }

started=$(date +%s)
STOCK=1
[ "${1:-}" = --windows-fonts ] && STOCK=0
OUT="$TC_SCRATCH/linuxvis"
mnt() { echo "/mnt/$(cygpath -m "$1" | sed 's|^\(.\):|\L\1|')"; }
wsl() { MSYS_NO_PATHCONV=1 wsl.exe -d Ubuntu -- "$@"; }
compare() { wsl "$J21" "$(mnt "$TOOLS")/LinuxVis.java" "$(mnt "$OUT/windows")" "$(mnt "$OUT/$1")" "$(mnt "$TOOLS/linuxvis-baseline.txt")" "$(mnt "$OUT")" "$2"; }

case "${1:-}" in
--compare) compare linux report; exit $? ;;
--pairs) compare linux pairs; exit $? ;;
--stock)
    [ -d "$OUT/windows" ] || { echo "*** --stock compares with a full run's Windows trees: run linuxvis.sh first ***"; exit 2; }
    wsl bash "$(mnt "$TOOLS")/linuxvis.sh" --inside "$(mnt "$(pwd)")" "$(mnt "$OUT/linux-stock")" "" 1 $CLASSES
    compare linux-stock only; exit $? ;;
--rebaseline) compare linux rebaseline; exit $? ;;
--selftest)
    [ -d "$OUT/windows" ] || { echo "*** --selftest compares with a full run's Windows trees: run linuxvis.sh first ***"; exit 2; }
    wsl bash "$(mnt "$TOOLS")/linuxvis.sh" --inside "$(mnt "$(pwd)")" "$(mnt "$OUT/selftest-plain")" "" 0 ui.testEveryLanguageFitsTheSettingsWindows
    compare selftest-plain only > "$OUT/selftest-plain.txt"; plain=$?
    wsl bash "$(mnt "$TOOLS")/linuxvis.sh" --inside "$(mnt "$(pwd)")" "$(mnt "$OUT/selftest-narrow")" "$(mnt "$TOOLS/linuxvis-selftest.patch")" 0 ui.testEveryLanguageFitsTheSettingsWindows
    compare selftest-narrow only > "$OUT/selftest-narrow.txt"; narrow=$?
    tail -3 "$OUT/selftest-plain.txt"; grep -m3 "^ *[A-Z]* *A " "$OUT/selftest-narrow.txt"
    if [ $plain = 0 ] && [ $narrow = 1 ] && grep -q 'clipped: JLabel "Preset Speed"' "$OUT/selftest-narrow.txt"
    then echo "linuxvis selftest: PASS ($(( $(date +%s) - started )) s)"; exit 0
    fi
    echo "linuxvis selftest: FAIL (as committed exit $plain, narrowed exit $narrow)"; exit 1 ;;
esac

# ---- both systems at once ----
mkdir -p "$OUT"
rm -rf "$TC_SCRATCH/language-shots"
wsl bash "$(mnt "$TOOLS")/linuxvis.sh" --inside "$(mnt "$(pwd)")" "$(mnt "$OUT/linux")" "" $STOCK $CLASSES > "$OUT/linux-run.txt" 2>&1 &
linux=$!
${TC_SLOTRUN:-} env TC_TREE_DUMP=1 TC_LANGUAGES=en,de TC_SCRATCH="$TC_SCRATCH" sh docs/tools/one.sh $CLASSES > "$OUT/windows-run.txt" 2>&1
wait $linux
grep -h "Total tests run" "$OUT/windows-run.txt" | sed 's/^/windows: /'; grep -h "^linux\|\*\*\*" "$OUT/linux-run.txt"
rm -rf "$OUT/windows" && mv "$TC_SCRATCH/language-shots" "$OUT/windows" || { echo "*** Windows drew nothing ***"; exit 2; }
compare linux report; rc=$?
echo "linuxvis: $(( $(date +%s) - started )) s, exit $rc; report in $OUT/report.txt"
exit $rc
