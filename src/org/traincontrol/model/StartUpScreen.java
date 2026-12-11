package org.traincontrol.model;

/** What start-up shows while the station is reached; each step does its Swing on the event thread (D447). */
public interface StartUpScreen
{
    /** The application's look, before any dialog; on the event thread, waited for. */
    void installLook() throws InterruptedException;

    /** Builds the main window on the event thread (OB-444). */
    View buildWindow() throws InterruptedException;

    /** The connecting notice on the window, which becomes the owner of windowless dialogs again (OB-522). */
    void showConnecting(View window, String said);

    /** Takes the notice down; `asking` also gives up the window as the dialogs' owner while the address is asked. */
    void connectingFailed(View window, boolean asking);

    /** The address question on the event thread: the button (0 OK, 1 Cancel, 2 Auto-Detect, -1 closed) and the text. */
    java.util.Map.Entry<Integer, String> askForTheAddress(String lastIP) throws InterruptedException;

    /** A start-up message box, waited for and on top (OB-445, OB-480). */
    void tell(String said) throws InterruptedException;

    /**
     * Runs `slow` behind the busy sign, which `slow` may reword through its argument; call it off the event thread.
     * The sign's Cancel sets `canceled`, for `slow` to heed (OB-594).
     */
    <T> T whileTheSignSays(String message, java.util.function.Function<java.util.function.Consumer<String>, T> slow,
        java.util.concurrent.atomic.AtomicBoolean canceled);

    /** Wires the window to the station on the event thread and waits; false where the build failed (logged). */
    boolean wire(View window, ViewListener station) throws InterruptedException;

    /** Puts the window on screen, then runs `shown` on the event thread. */
    void display(View window, Runnable shown);
}
