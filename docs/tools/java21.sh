# Sourced by one.sh, battery.sh and wsl.sh once their JVM flags are set (FR-237).  TC_JAVA=21 runs the test JVMs on
# Java 21: TC_JAVA21, Android Studio's runtime on Windows by default, on classes JDK 8 compiled for Java 8 as always.
# Unset, nothing here changes the Java 8 command.  The flags open only what the tests reach; the product's own launch
# keeps just its manifest's export.
#   sun.awt.shell  the export the jar's manifest gives the product, which a class path run lacks
#   sun.awt        support.Mouse's grab events (SunToolkit, UngrabEvent)
#   sun.swing      testSwingSpeaksOurLanguage asks Swing's FilePane what it shows
#   java.awt, java.awt.event, java.awt.dnd (+ its peer), javax.swing, javax.swing.plaf.basic  members the window tests reach
#                  directly: a cursor, processKeyBinding, paintComponent, createTransferable, calculateGeometry, extendedKeyCode,
#                  a drop target's context peer
#   java.util      support.SetupDump seeds the generator Collections.shuffle shares
#   security.manager=allow  the tests that catch System.exit with a SecurityManager, which Java 18+ refuses unless asked
JAVA21_FLAGS="--add-exports=java.desktop/sun.awt.shell=ALL-UNNAMED --add-exports=java.desktop/sun.awt=ALL-UNNAMED"
JAVA21_FLAGS="$JAVA21_FLAGS --add-exports=java.desktop/sun.swing=ALL-UNNAMED"
for P in java.awt java.awt.event java.awt.dnd javax.swing javax.swing.plaf.basic
do
    JAVA21_FLAGS="$JAVA21_FLAGS --add-opens=java.desktop/$P=ALL-UNNAMED"
done
JAVA21_FLAGS="$JAVA21_FLAGS --add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED"
JAVA21_FLAGS="$JAVA21_FLAGS -Djava.security.manager=allow"

if [ "${TC_JAVA:-}" = 21 ]
then
    JAVA="${TC_JAVA21:-/c/Program Files/Android/Android Studio/jbr/bin/java}"
    JAVA_FLAGS="$JAVA_FLAGS $JAVA21_FLAGS"
    LANE_FLAGS="${LANE_FLAGS:+$LANE_FLAGS $JAVA21_FLAGS}"
fi
