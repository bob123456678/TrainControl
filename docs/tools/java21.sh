# Sourced by one.sh, battery.sh and wsl.sh once their JVM flags are set (FR-237).  TC_JAVA=21 runs the test JVMs on
# Java 21: TC_JAVA21, Android Studio's runtime on Windows by default, on classes JDK 8 compiled for Java 8 as always.
# Unset, nothing here changes the Java 8 command.  The flags open only what the tests reach; the product's own launch
# keeps just its manifest's export.
#   sun.awt.shell  the export the jar's manifest gives the product, which a class path run lacks
#   sun.awt        support.Mouse's grab events (SunToolkit, UngrabEvent)
JAVA21_FLAGS="--add-exports=java.desktop/sun.awt.shell=ALL-UNNAMED --add-exports=java.desktop/sun.awt=ALL-UNNAMED"

if [ "${TC_JAVA:-}" = 21 ]
then
    JAVA="${TC_JAVA21:-/c/Program Files/Android/Android Studio/jbr/bin/java}"
    JAVA_FLAGS="$JAVA_FLAGS $JAVA21_FLAGS"
    LANE_FLAGS="${LANE_FLAGS:+$LANE_FLAGS $JAVA21_FLAGS}"
fi
