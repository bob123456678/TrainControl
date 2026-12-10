package org.traincontrol.model;

/** What start-up shows while the station is reached; each step does its Swing on the event thread (D447). */
public interface StartUpScreen
{
    void installLook() throws InterruptedException;
    View buildWindow() throws InterruptedException;
    void showConnecting(View window, String said);
    void connectingFailed(View window, boolean asking);
    /** The button (0 OK, 1 Cancel, 2 Auto-Detect, -1 closed) and the text. */
    java.util.Map.Entry<Integer, String> askForTheAddress(String lastIP) throws InterruptedException;
    void tell(String said) throws InterruptedException;
    <T> T whileTheSignSays(String message, java.util.function.Function<java.util.function.Consumer<String>, T> slow);
    boolean wire(View window, ViewListener station) throws InterruptedException;
    void display(View window, Runnable shown);
}
