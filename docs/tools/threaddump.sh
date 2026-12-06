# Sourced by one.sh and battery.sh once $JAVA is set.  dump_threads <pid> <file> writes the jstack of a hung test JVM
# (<pid> as the shell knows it) to <file> before the runner ends it, and prints what its HUNG line says about the dump.
# Best effort: a jstack that is missing, fails or takes over a minute is said in that phrase, and the run carries on.
dump_threads()
{
    JSTACK="$(dirname "$JAVA")/jstack"
    WINPID=$(cat "/proc/$1/winpid" 2>/dev/null || echo "$1")

    if [ ! -e "$JSTACK" ] && [ ! -e "$JSTACK.exe" ]
    then
        echo "no thread dump: no jstack beside $JAVA"
    elif timeout 60 "$JSTACK" -l "$WINPID" > "$2" 2>&1
    then
        echo "threads in $2"
    else
        echo "no thread dump: jstack failed on pid $WINPID (its output is in $2)"
    fi
}
