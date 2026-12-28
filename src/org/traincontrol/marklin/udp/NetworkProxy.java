package org.traincontrol.marklin.udp;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.traincontrol.base.udp.CANMessage;
import org.traincontrol.model.ModelListener;
import org.traincontrol.util.I18n;

/**
 *  This class facilitates communication with the Marklin CS2/CS3 over UDP, and with a CS3 over one TCP connection to
 *  its port 15731 once connectOverTcp is asked and the station takes it (FR-186).  Both carry the same 13-byte frames,
 *  sent the same and handed to the same model.receiveMessage.  While a lost connection is replaced, commands go over
 *  UDP at once, and nothing is held or sent again, as another copy or the station's handset may have commanded since.
 *  With no connection, UDP carries everything and a CS3 is tried again now and then (FR-370).
 */
public class NetworkProxy
{
    // Ports as defined in the marklin protocol
    public static final int RX_PORT = 15730;
    public static final int TX_PORT = 15731;

    /** The station's TCP port: the same frames as a stream, resent when lost and in order. */
    public static final int TCP_PORT = 15731;
    
    // UDP socket used to send and receive packets.  volatile because sendMessage can replace it after
    // a failure while the reader thread is looping on it.
    private volatile DatagramSocket socket;

    /**
     * Whether this process may take ANY receive port instead of the Marklin one.  Off for the application: a Central
     * Station sends to 15730 only, so another port would transmit but hear nothing.  For tests, which each bind the
     * port; the battery sets -Dtraincontrol.anyReceivePort=true.
     */
    public static final boolean ANY_RECEIVE_PORT =
        Boolean.getBoolean("traincontrol.anyReceivePort");

    /** The TCP port a simulation connects to: 0 unless a test sets it through TEST_TCP_PORT_FIELD. */
    private static volatile int TEST_TCP_PORT = 0;

    /** The name of the field above, for a test that sets it. */
    public static final String TEST_TCP_PORT_FIELD = "TEST_TCP_PORT";

    // How long to wait after a recoverable receive error, so that a persistent fault cannot spin
    private static final long RECEIVE_ERROR_BACKOFF_MS = 50;
    // How long stopListening waits for the listener to end, so its last line is logged before a shutdown goes on
    private static final long STOP_WAIT_MS = 2000;

    /** The receive buffer asked for: about 80,000 frames, minutes of the station's busiest traffic (OB-421). */
    private static final int RECEIVE_BUFFER_BYTES = 1024 * 1024;
    
    /** To connect and be answered.  Short, because a station that will not take TCP holds the start-up up by this much. */
    private static final int TCP_CONNECT_TIMEOUT_MS = 2000;

    private static volatile int tcpConnectTimeoutMs = TCP_CONNECT_TIMEOUT_MS;

    private static final int TCP_RECONNECT_TRIES = 3;

    private static volatile int tcpReconnectTries = TCP_RECONNECT_TRIES;

    /** The pause before each reconnect, times the try's number. */
    private static final long TCP_RECONNECT_BACKOFF_MS = 1000;

    private static volatile long tcpReconnectBackoffMs = TCP_RECONNECT_BACKOFF_MS;

    /** The pauses before the later tries for a connection, the last one repeated; LATER_LONGER times as long after a
     * second fall back to UDP, and none after LAST_FALL (FR-370). */
    private static final long[] LATER_MS = {5000, 10000, 30000, 60000};
    private static final int LATER_LONGER = 5;
    private static final int LAST_FALL = 3;
    /** By how much a test shortens those pauses. */
    private static volatile int laterDivisor = 1;
    /** A later try's limit to connect, TCP_ANSWER_LIMIT_MS more to be answered: nothing waits for it. */
    private static final int LATER_CONNECT_MS = 10000;
    /** Nothing but pings sent over UDP for this long: what goes over TCP next cannot overtake it (FR-370). */
    private static final long QUIET_NS = 1000L * 1000000L;

    /** For tests only: shortened connect timeout, tries and backoff; restoreTcpTimeoutsAfterATest undoes it. */
    public static void setTcpTimeoutsForATest(int connectTimeoutMs, int reconnectTries, long reconnectBackoffMs)
    {
        tcpConnectTimeoutMs = connectTimeoutMs;
        tcpReconnectTries = reconnectTries;
        tcpReconnectBackoffMs = reconnectBackoffMs;
    }

    /** For tests only: the real connect timeout, tries and backoff again. */
    public static void restoreTcpTimeoutsAfterATest()
    {
        setTcpTimeoutsForATest(TCP_CONNECT_TIMEOUT_MS, TCP_RECONNECT_TRIES, TCP_RECONNECT_BACKOFF_MS);
    }

    /**
     * A connection silent this long after a frame was sent on it is taken as hung.  A frame unanswered past
     * TCP_SUSPECT_MS draws one ping.  Silence alone is not, as a CS2 may send nothing unasked.
     */
    private static final long TCP_ANSWER_LIMIT_MS = 3000;

    /** The ping that probes a suspect connection; its answer may make a latency reading low by one ping interval. */
    private static final byte[] PROBE = new CS2Message(CS2Message.CAN_CMD_PING, new byte[0]).getRawMessage();

    /** A send unanswered this long makes the connection suspect: a Stop then goes over UDP as well. */
    private static final long TCP_SUSPECT_MS = 1000;

    /** How often a TCP read wakes to check the answer limit. */
    private static final int TCP_READ_WAKE_MS = 1000;

    /** A frame counts as received once the connection carried something this long after it was sent. */
    private static final long CONFIRM_MARGIN_NS = 250L * 1000000L;

    /** The gap between two sensor queries: the Link S88 answers each within about 20 ms, 60 take 0.3 s. */
    private static final long RESYNC_PACE_NS = 5L * 1000000L;

    /** How long a resync waits for its answers after the last query. */
    private static final long RESYNC_WAIT_NS = 1000L * 1000000L;

    /** When a second UDP pass starts after the first: before the first reconnect try, 1 s on, sets UDP aside. */
    private static final long RESYNC_AGAIN_NS = 500L * 1000000L;
    /** Longer than the window's ping interval, so awaitAnAnswerAndAsk pings only where no window does. */
    private static final long ASK_THE_STATION_MS = 6000;

    // Transmission IP/port
    private final InetAddress transmitIP;
    private final int transmitPort;
    
    // The station's TCP port, once connectOverTcp is asked; 0 before
    private volatile int tcpPort;

    // Set by connectOverTcp before there is a model: setModel connects
    private boolean tcpWanted;

    // The TCP connection, null in UDP mode
    private volatile Socket tcp;

    // Guarded by this: when each frame was written since the connection last carried anything, for the loss's log line
    private final ArrayDeque<Long> unconfirmed = new ArrayDeque<>();

    // Written under this: the listener is replacing a lost connection, and sends go over UDP meanwhile
    private volatile boolean replacing;

    // A lost connection's sensors are not asked again yet: no new trip until then, on TCP (OB-627) or, once the station
    // has answered there, on UDP (OB-625).  Set under this, before `replacing` ends
    private volatile boolean unheard;
    // Whether a UDP frame may be that answer: not one still queued as UDP took over
    private volatile boolean heeding;
    private volatile java.util.concurrent.CountDownLatch stationAnswered = new java.util.concurrent.CountDownLatch(1);
    // A later connection is about to take over: no new trip from here, before the model is asked whether one is out
    private volatile boolean takingOver;
    // System.nanoTime of the last frame but a ping sent over UDP
    private volatile long sentOverUdpAt = System.nanoTime();
    // The listener's own: how many connections were lost for UDP
    private int falls;
    // Whether a ping went over UDP since awaitAnAnswerAndAsk last looked
    private volatile boolean pinged;

    // Counts the times `replacing` went true, so two reads tell whether a replacement began between them
    private final AtomicInteger replacements = new AtomicInteger();

    // Why a send found the connection broken, for the listener's log line
    private volatile String lostBecause;

    // System.nanoTime of the last bytes read off the connection, and of the first frame sent after them
    private volatile long lastHeardAt;
    private volatile long firstUnansweredAt;

    // Whether the current connection has carried a frame since it was taken; one that never has is not worth reconnecting
    private volatile boolean carried;

    // The listener's own: the first unanswered send it has probed for, so a suspect spell draws one ping
    private long probed;

    private volatile boolean stopRequested;

    /**
     * One transport is live at a time; UDP stays bound under TCP so a second copy finds the port taken.  Guards
     * udpLive and udpSetAside.
     */
    private final Object udpLock = new Object();

    private boolean udpLive = true;

    // How many datagrams were set aside while TCP ran
    private long udpSetAside;

    // Changes whenever the live transport does, so a resync for an earlier one stops
    private final AtomicInteger liveEpoch = new AtomicInteger();

    // How many tries to replace a lost connection have failed
    private final AtomicInteger triesFailed = new AtomicInteger();

    // Each s88 contact's device, learned from the station's events once learnsDevices is set: for a CS3 only
    private final Map<Integer, Integer> sensorDevice = new ConcurrentHashMap<>();

    // The contacts that have answered, their old state equal to their new: a route asks no other (FR-372)
    private final Set<Integer> answered = ConcurrentHashMap.newKeySet();

    // The trip that awaited each contact as it was asked for, until an answer or a change: that trip takes the answer
    private final Map<Integer, Object> askedFor = new ConcurrentHashMap<>();

    // The trip that awaits a contact, or null, as the railway that asked last has it
    private volatile Function<Integer, Object> awaiting = contact -> null;

    // Set by connectOverTcp and by a sync's syncSensors, both for a CS3 only
    private volatile boolean learnsDevices;

    // Each contact's device as the station's device list has it, and as last saved, for a contact no event placed
    private volatile Map<Integer, Integer> listedDevice = new java.util.HashMap<>();
    private volatile Map<Integer, Integer> savedDevice = new java.util.HashMap<>();

    // Each contact asked, and its first real event since the query (0 for none); forgotten RESYNC_WAIT_NS after the
    // last ask; guards asks and askEnded
    private final Map<Integer, Long> overtaken = new ConcurrentHashMap<>();

    // The syncs' and reconnects' passes under way
    private int asks;

    // The passes among `asks` that hold routes: a connect's and a reconnect's (D133, D139); guarded as `asks` is
    private int holds;

    // Whether the connect's pass, the first sync's with a model, has been asked
    private boolean connectAsked;
    private final java.util.concurrent.atomic.AtomicBoolean connectBegun = new java.util.concurrent.atomic.AtomicBoolean();

    private volatile long askEnded;

    // Counted down when the UDP listener reads the datagram awaitTheBacklog sends this socket
    private volatile java.util.concurrent.CountDownLatch caughtUp = new java.util.concurrent.CountDownLatch(1);

    // Woken by an answer, a change of live transport and a stop: what a resync waits on
    private final Object resyncLock = new Object();

    // Guarded by resyncLock.  The passes under way, each the contacts it has not had answered; one that empties wakes it
    private final List<Set<Integer>> openPasses = new ArrayList<>();

    // Guarded by resyncLock: when the next query of any pass may be written, so that they take turns
    private long nextQueryAt = System.nanoTime();

    // The TCP listener thread, while there is one
    private volatile Thread tcpReader;

    // Model listener class reference
    private ModelListener model;

    /**
     * Constructor
     * 
     * @param transmitIP - the IP to send to
     * 
     * @throws IOException on error with the socket
     */
    public NetworkProxy(InetAddress transmitIP) throws IOException
    {
        this.socket = openReceiveSocket();
        this.transmitIP = transmitIP;
        this.transmitPort = NetworkProxy.TX_PORT;
    }

    /** The TCP port a simulation gets: 0 unless a test set TEST_TCP_PORT (a refused local connect takes 2 s). */
    public static int simulationTcpPort()
    {
        return TEST_TCP_PORT;
    }

    /**
     * The receive socket: the Marklin port, or any free one under ANY_RECEIVE_PORT; shared by constructor and reopen.
     */
    private static DatagramSocket openReceiveSocket() throws IOException
    {
        DatagramSocket opened = ANY_RECEIVE_PORT ? new DatagramSocket() : new DatagramSocket(NetworkProxy.RX_PORT);

        // Room for frames arriving while the listener is held up (OB-421); a hint, the system may grant less
        try
        {
            opened.setReceiveBufferSize(RECEIVE_BUFFER_BYTES);
        }
        catch (SocketException refused)
        {
            // The default buffer is kept
        }

        return opened;
    }

    /**
     * Moves the frames onto TCP to the station's port when it takes one, else UDP carries on and the log says why.
     * CS3 only (FR-186).  Before setModel, setModel connects.  A port of 0 does nothing.
     */
    public void connectOverTcp(int port)
    {
        synchronized (this)
        {
            if (port <= 0 || this.tcp != null || this.tcpPort > 0) return;

            this.tcpPort = port;
            this.learnsDevices = true;

            if (this.model == null)
            {
                this.tcpWanted = true;
                return;
            }
        }

        startTcp();
    }

    /** Connects and starts the TCP listener, logging a failure; UDP stays live until connected. */
    private void startTcp()
    {
        try
        {
            Socket connected = connectTcp(tcpConnectTimeoutMs);
            setUdpLive(false);
            useTcp(connected);
            model.logf("network.tcpConnected");
        }
        catch (IOException e)
        {
            // A simulation has no station to reach: a notice there, a warning otherwise
            model.logf(this.tcpPort == simulationTcpPort() ? Level.INFO : Level.WARNING, "network.tcpUnavailable", reasonOf(e));
        }

        Thread reading = new Thread(this::readTcp, "cs2-can-listener-tcp");
        reading.setDaemon(true);
        this.tcpReader = reading;
        reading.start();
    }

    /** Waits, at most tcpConnectTimeoutMs, until the UDP listener has read what the socket held; whether it has. */
    private boolean awaitTheBacklog()
    {
        java.util.concurrent.CountDownLatch reached = new java.util.concurrent.CountDownLatch(1);
        this.caughtUp = reached;
        try
        {
            synchronized (this)
            {
                int port = this.socket.getLocalPort();
                this.socket.send(new DatagramPacket(new byte[1], 1, InetAddress.getLoopbackAddress(), port));
            }
            return reached.await(tcpConnectTimeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
        // The port reads -1 once the socket is closed
        catch (IOException | IllegalArgumentException e)
        {
            return false;
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** A connection to the station's TCP port on which it has answered a ping, both within `limitMs` (OB-854).  UDP carries
     * and hears everything until then: what came here before the answer is left out, what comes after it waits to be read.
     * Keepalive is on, though Java 8 cannot shorten its 2 hours. */
    private Socket connectTcp(int limitMs) throws IOException
    {
        Socket opened = new Socket();
        long until = System.nanoTime() + limitMs * 1000000L;

        try
        {
            opened.setTcpNoDelay(true);
            opened.setKeepAlive(true);
            opened.connect(new InetSocketAddress(this.transmitIP, this.tcpPort), Math.min(limitMs, LATER_CONNECT_MS));
            opened.getOutputStream().write(PROBE);
            awaitTheAnswer(opened, Math.min(until - System.nanoTime(), TCP_ANSWER_LIMIT_MS * 1000000L));
            awaitTheBacklog();
            opened.setSoTimeout(TCP_READ_WAKE_MS);
            return opened;
        }
        catch (IOException e)
        {
            opened.close();
            throw e;
        }
    }

    /** Reads a new connection's frames up to the answer to a ping; throws after `limitNs`, on a stop and at its end. */
    private void awaitTheAnswer(Socket fresh, long limitNs) throws IOException
    {
        long start = System.nanoTime();
        byte[] frame = new byte[PROBE.length];

        for (int filled = 0; filled < frame.length || command(frame) != CS2Message.CAN_CMD_PING || (frame[1] & 1) == 0; )
        {
            if (filled == frame.length) filled = 0;

            long left = (limitNs - (System.nanoTime() - start)) / 1000000L;
            if (left <= 0 || this.stopRequested) throw new IOException(I18n.f("network.tcpNoAnswer", 1 + limitNs / 1000000000L));

            try
            {
                fresh.setSoTimeout((int) Math.min(left, 100));
                int read = fresh.getInputStream().read(frame, filled, frame.length - filled);
                if (read < 0) throw new IOException(I18n.t("network.tcpClosedByStation"));
                filled += read;
            }
            catch (SocketTimeoutException quiet)
            {
                // Until the limit
            }
        }
    }

    /** Makes a connected socket the transport. */
    private synchronized void useTcp(Socket connected)
    {
        this.lastHeardAt = System.nanoTime();
        this.firstUnansweredAt = 0;
        this.carried = false;
        this.tcp = connected;
    }

    /** An exception's message for a log line, or its name when it has none. */
    private static String reasonOf(Exception e)
    {
        return e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
    }

    private static void closeQuietly(Socket s)
    {
        try
        {
            if (s != null) s.close();
        }
        catch (IOException ignored)
        {
            // Nothing to do: it is being given up
        }
    }

    /** The granted receive buffer in KB, for the listener's start line, or "?" when the socket will not say. */
    private Object receiveBufferKb()
    {
        try
        {
            return this.socket.getReceiveBufferSize() / 1024;
        }
        catch (SocketException e)
        {
            return "?";
        }
    }
    
    /**
     * Gets the Central Station's address, as a literal IP suitable for building URLs
     */
    public String getIP()
    {
        // InetAddress.toString() is "hostname/literal", with the hostname empty when none is known.
        // Stripping the slash therefore only worked for an address entered as a dotted quad, where the
        // hostname is null: given a hostname the two halves were concatenated into nonsense such as
        // "localhost127.0.0.1", every HTTP fetch then failed, and the operator was told the Central
        // Station was unreachable moments after the connection check had passed.
        return this.transmitIP.getHostAddress();
    }

    // The listener thread, kept so that `listen()` can tell whether one is still running.
    private ReadMessages reader;

    /**
     * Closes the socket, which ends the listener, so a caller that finishes with a control station gives the port back,
     * and waits a moment for the listener to say so.  The TCP connection is closed first, outside the lock a stuck write
     * may hold, and again under it; later sends use UDP.
     */
    public void stopListening()
    {
        this.stopRequested = true;
        closeQuietly(this.tcp);

        Thread ending;
        synchronized (this)
        {
            ending = this.reader;
            closeQuietly(this.tcp);
            this.tcp = null;
            this.replacing = false;
            this.unheard = false;
            this.stationAnswered.countDown();
            this.unconfirmed.clear();
            notifyAll();
            wakeResync();

            if (this.socket != null && !this.socket.isClosed()) this.socket.close();
        }
        try
        {
            if (ending != null && ending != Thread.currentThread()) ending.join(STOP_WAIT_MS);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Sets the model field
     * 
     * @param model the model instance
     */
    public void setModel(ModelListener model)
    {
    	// Set reference
        this.model = model;
          
        model.logf(
            "network.initializingCanListener",
            this.getIP()
        );
        
        // Start reader.
        listen();

        boolean wanted;

        synchronized (this)
        {
            wanted = this.tcpWanted;
            this.tcpWanted = false;
        }

        if (wanted) startTcp();
    }

    /**
     * Makes sure something is listening on the socket, starting a listener if nothing is: the other half of the reopen.
     */
    private synchronized void listen()
    {
        if (this.reader != null && this.reader.isAlive()) return;

        // Not before there is a model: ReadMessages.run() opens with model.initMessageBuffer()
        if (this.model == null) return;

        this.reader = new ReadMessages();

        // A daemon: it exits only when the socket closes, and must not keep the JVM alive
        this.reader.setName("cs2-can-listener");
        this.reader.setDaemon(true);
        this.reader.start();
    }
    
    /**
     * Public interface to send a message out to the CS2 
     
     * @param m a CANMessage object 
     * @return true on success, else false
     */
    public boolean sendMessage(CANMessage m)
    {
    	return this.sendMessage(m.getRawMessage());
    }
   
    // Private methods
        
    /**
     * Sends a message over the network
     * 
     * @param message, a raw byte array
     * @return true on success, else false
     */
    synchronized private boolean sendMessage(byte[] message)
    {
        Socket connection = this.tcp;

        // While a lost connection is replaced, over UDP at once and never again on the new one (FR-186)
        if (connection == null || this.replacing) return sendUdp(message);

        // A Stop must not wait on a connection that may be hung: over UDP at once as well
        boolean overUdp = isUrgentStop(message) && suspect() && sendUdp(message);

        try
        {
            writeTcp(connection, message);
        }
        catch (IOException e)
        {
            // The listener, woken by the close, replaces the connection; the frame did not go out on it
            startReplacing(reasonOf(e));
            closeQuietly(connection);

            if (!overUdp) return sendUdp(message);
        }

        return true;
    }

    /** Whether a lost TCP connection is being replaced; never on UDP alone.  Not under the lock a stuck write holds. */
    public boolean isReplacing()
    {
        return this.replacing;
    }

    /** Whether TCP carries the frames: a CS3's connection, live and not being replaced; UDP carries them otherwise. */
    public boolean isOnTcp()
    {
        return this.tcp != null && !this.replacing;
    }

    /** Whether a connection was replaced, or is about to be, and the station's answer or its sensors are awaited (OB-625). */
    public boolean isAwaitingTheStation()
    {
        return this.takingOver || this.unheard;
    }

    /** Whether the station is not answering: a TCP frame unanswered over TCP_SUSPECT_MS, or a loss it is silent since. */
    public boolean isNotAnswering()
    {
        return this.replacing || (this.tcp != null ? suspect() : this.unheard && this.stationAnswered.getCount() > 0);
    }

    /** How many replacements have begun; not under the lock either. */
    public int replacements()
    {
        return this.replacements.get();
    }

    /** Under this: the connection is lost and being replaced, the replacement counted as it begins. */
    private void startReplacing(String because)
    {
        if (!this.replacing) this.replacements.incrementAndGet();

        this.replacing = true;
        this.lostBecause = because;
    }

    /** A frame's command, as CS2Message reads it. */
    private static int command(byte[] frame)
    {
        return ((frame[0] & 0x01) << 7) | ((frame[1] & 0xFF) >> 1);
    }

    /** Stop, Halt, emergency stop or speed 0 (OB-432): what may overtake.  Go may not, or power precedes a speed 0. */
    private static boolean isUrgentStop(byte[] frame)
    {
        if (frame.length < 11) return false;
        if (command(frame) == CS2Message.CMD_LOCO_VELOCITY) return frame[4] == 6 && frame[9] == 0 && frame[10] == 0;
        if (command(frame) != CS2Message.CMD_SYSTEM || frame[4] < 5) return false;

        int sub = frame[9] & 0xFF;

        return sub == CS2Message.CMD_SYSSUB_STOP || sub == CS2Message.CMD_SYSSUB_HALT
            || sub == CS2Message.CMD_SYSSUB_TRAINSTOP;
    }

    /** Whether a frame sent on the connection has gone unanswered for TCP_SUSPECT_MS.  Reads volatiles only. */
    private boolean suspect()
    {
        long first = this.firstUnansweredAt;

        return first != 0 && first - this.lastHeardAt > 0 && System.nanoTime() - first > TCP_SUSPECT_MS * 1000000L;
    }

    /** Writes one frame to the connection and notes when, until the connection carries something after it. */
    private void writeTcp(Socket connection, byte[] message) throws IOException
    {
        long now = System.nanoTime();

        forgetReceived();

        // The first send since the connection last carried anything starts the answer clock
        long first = this.firstUnansweredAt;

        if (first == 0 || first - this.lastHeardAt <= 0) this.firstUnansweredAt = now;

        OutputStream out = connection.getOutputStream();
        out.write(message);
        out.flush();
        this.unconfirmed.addLast(now);
    }

    /** Forgets the frames sent well before the connection last carried anything: taken as received.  Holds this. */
    private void forgetReceived()
    {
        while (!this.unconfirmed.isEmpty() && this.unconfirmed.peekFirst() + CONFIRM_MARGIN_NS - this.lastHeardAt < 0)
        {
            this.unconfirmed.pollFirst();
        }
    }

    /** Sends a datagram, as before TCP. */
    private synchronized boolean sendUdp(byte[] message)
    {    	
	// Generate a packet containing the message
    	DatagramPacket packet = new DatagramPacket(message, message.length, 
            transmitIP, transmitPort);
        // No command, so nothing is lost if the next one overtakes it
        if (command(message) == CS2Message.CAN_CMD_PING) this.pinged = true;
        else this.sentOverUdpAt = System.nanoTime();

    	// Transmit
        try
        {
            // Checked before sending: send() throws on a closed socket, so a reopen after it would never run.
            if (this.socket.isClosed())
            {
                this.socket = openReceiveSocket();

                listen();
            }

            socket.send(packet);
        }
        catch (IOException e)
        {
            // No model yet at start-up: the control station's constructor transmits before setModel
            if (this.model != null)
            {
                this.model.logf(
                    "network.errorFailedToSendPacket"
                );            
                this.model.log(e.getMessage());
            }
            
            return false;
        }
        
        return true;
    }

    /** Makes UDP the live transport, or sets its datagrams aside; once this returns, none is delivered unless live. */
    private void setUdpLive(boolean live)
    {
        synchronized (this.udpLock)
        {
            this.udpLive = live;
            this.heeding = false;
            this.liveEpoch.incrementAndGet();
        }

        wakeResync();
    }

    private void wakeResync()
    {
        synchronized (this.resyncLock)
        {
            this.openPasses.clear();
            this.resyncLock.notifyAll();
        }
    }

    /** Delivers a UDP frame while UDP is live; while TCP runs, sets it aside. */
    private void deliverUdp(byte[] buffer, InetAddress from)
    {
        synchronized (this.udpLock)
        {
            if (!this.udpLive)
            {
                this.udpSetAside++;
                return;
            }
            // The station's first answer: a response, which no program's own frame is, from its address.  Its sensors'
            // passes are counted before it is delivered, so no route fires on it (D133)
            if (this.heeding && (buffer[1] & 1) != 0 && this.transmitIP.equals(from))
            {
                this.heeding = false;
                beginAsk(true);
                this.stationAnswered.countDown();
            }

            deliver(buffer);
        }
    }

    /** Delivers a TCP frame. */
    private void deliverTcp(byte[] frame)
    {
        try
        {
            deliver(frame);
        }
        catch (Exception e)
        {
            model.log(e);
        }
    }

    /** Hands a frame on, and only then counts it as an answer: a pass ends with the model holding them all (OB-629). */
    private void deliver(byte[] frame)
    {
        CANMessage message = model.createMessage(frame);

        if (!learn(frame, message)) model.receiveMessage(message);

        if (!isSensorFrame(frame) || frame[9] != frame[10]) return;

        synchronized (this.resyncLock)
        {
            for (Set<Integer> pass : this.openPasses) pass.remove(contactOf(frame));
            this.resyncLock.notifyAll();
        }
    }

    /** Whether a frame is a sensor's state, a change or an answer, once learnsDevices is set. */
    private boolean isSensorFrame(byte[] frame)
    {
        return this.learnsDevices && command(frame) == CS2Message.CMD_ACC_SENSOR && frame[4] == 8;
    }

    private static int contactOf(byte[] frame)
    {
        return ((frame[7] & 0xFF) << 8) | (frame[8] & 0xFF);
    }

    /**
     * Once learnsDevices is set, notes a contact's device from a sensor event (a state change); a frame with the state
     * unchanged is an answer.  True, and not delivered, when it is an answer older than a real event for the contact
     * since its query (OB-418).  Stamps `message` with the passes under way (OB-490), and as a state, however late, if
     * its contact has changed before: such a contact's press is a change (FR-372).
     */
    private boolean learn(byte[] frame, CANMessage message)
    {
        if (!isSensorFrame(frame)) return false;

        int contact = contactOf(frame);
        boolean state = frame[9] == frame[10] && this.sensorDevice.containsKey(contact);
        // Now, not as it is applied: an answer heard before a sync asked is not the sync's
        Object asked = this.askedFor.remove(contact);

        synchronized (this.overtaken)
        {
            if (this.asks == 0 && System.nanoTime() - this.askEnded >= RESYNC_WAIT_NS) this.overtaken.clear();

            if (message instanceof CS2Message) ((CS2Message) message).heardDuring(this.asks > 0 || state, this.holds > 0);
            if (state && message instanceof CS2Message) ((CS2Message) message).awaitedIf(() ->
                this.awaiting.andThen(trip -> trip != null && trip != asked).apply(contact));
        }

        if (frame[9] != frame[10])
        {
            this.sensorDevice.put(contact, ((frame[5] & 0xFF) << 8) | (frame[6] & 0xFF));
            this.overtaken.replace(contact, System.nanoTime());
            return false;
        }

        this.answered.add(contact);
        Long event = this.overtaken.get(contact);

        return event != null && event != 0 && System.nanoTime() - event < RESYNC_WAIT_NS;
    }

    /**
     * Asks each sensor whose device is known (deviceOf) for its state on the live transport and logs the counts;
     * returns when every query is answered or RESYNC_WAIT_NS after the last.  Over UDP twice.  Events teach devices
     * from the first call on, for a CS3's sync (OB-418).  Before setModel, only that.
     */
    public void syncSensors()
    {
        this.learnsDevices = true;

        if (this.model == null || this.stopRequested) return;

        int epoch = this.liveEpoch.get();
        boolean overTcp = !isUdpLive();
        boolean holding;
        boolean begun;

        synchronized (this.overtaken)
        {
            begun = this.connectBegun.getAndSet(false);
            holding = begun || !this.connectAsked;
            this.connectAsked = true;
        }

        if (!begun) beginAsk(holding);
        ask(null, overTcp, epoch, overTcp ? 1 : 2, "network.sensorsSynced", holding);
    }

    /**
     * Asks these contacts once, on a thread of its own (FR-372), but none a trip is `awaiting`, nor one that has not both
     * changed and answered: its answer could not be told from a press.  Waits up to `waitMs` until the model holds the
     * answers.  Nothing while a connection is replaced, whose own pass asks every sensor.
     */
    public void askSensors(Collection<Integer> contacts, Function<Integer, Object> awaiting, long waitMs)
    {
        this.awaiting = awaiting;
        if (!this.learnsDevices || this.model == null || isReplacing() || isAwaitingTheStation()) return;
        int epoch = this.liveEpoch.get();
        boolean overTcp = !isUdpLive();
        Set<Integer> pass = openPass(contacts);
        pass.removeIf(contact -> !this.sensorDevice.containsKey(contact) || !this.answered.contains(contact));
        Thread asking = new Thread(() -> ask(pass, overTcp, epoch, 1, null, false), "cs2-s88-route");
        asking.setDaemon(true);
        asking.start();
        if (waitMs > 0 && waitFor(System.nanoTime() + waitMs * 1000000L, epoch, pass)) model.awaitSensorsApplied();
    }

    private boolean isUdpLive()
    {
        synchronized (this.udpLock)
        {
            return this.udpLive;
        }
    }

    /** Begins the connect's pass before setModel delivers the backlog (D133); a syncSensors must follow to ask it. */
    public void beginTheConnectPass()
    {
        this.learnsDevices = true;
        if (this.connectBegun.compareAndSet(false, true)) beginAsk(true);
    }

    /**
     * The device a contact is asked at: a real event's, else the station's list's, else the saved one; null if none.
     */
    public Integer deviceOf(int contact)
    {
        Integer device = this.sensorDevice.get(contact);

        if (device == null) device = this.listedDevice.get(contact);

        return device != null ? device : this.savedDevice.get(contact);
    }

    /**
     * Whether a CS3's state confirmation after a connect or reconnect is under way: a sensor change then updates the
     * state but fires no route (D133).  Never for a CS2.
     */
    public boolean isConfirming()
    {
        synchronized (this.overtaken)
        {
            return this.learnsDevices && this.holds > 0;
        }
    }

    /** Whether any pass of queries to a CS3, a sync's included, is under way: its answers are then no events. */
    public boolean isAsking()
    {
        synchronized (this.overtaken)
        {
            return this.learnsDevices && this.asks > 0;
        }
    }

    /** The device a real event showed for a contact, or null. */
    public Integer learnedDeviceOf(int contact)
    {
        return this.sensorDevice.get(contact);
    }

    /** The devices the station's device list places, and those saved before a restart (OB-418). */
    public void knowDevices(Map<Integer, Integer> listed, Map<Integer, Integer> saved)
    {
        this.listedDevice = new java.util.HashMap<>(listed);
        this.savedDevice = new java.util.HashMap<>(saved);
    }

    /**
     * Asks each sensor the model knows (deviceOf) for its state on the transport just made live, as frames missed
     * meanwhile are gone; over UDP again RESYNC_AGAIN_NS later, for a late copy.  Runs on a thread of its own that stops
     * when the live transport changes.  Over TCP its end lets new trips start (OB-627).  `holding` after a loss: a change
     * then only puts the state right (D133), else it sets off its route.
     */
    private void resync(boolean overTcp, boolean holding)
    {
        int epoch = this.liveEpoch.get();

        // Counted here, not on the thread, so no frame between this call and the thread's start fires a route (D133)
        beginAsk(holding);

        Thread asking = new Thread(() ->
        {
            try
            {
                ask(null, overTcp, epoch, overTcp ? 1 : 2, "network.sensorsResynced", holding);
                if (overTcp) model.awaitSensorsApplied();
            }
            finally
            {
                if (overTcp) letGo(epoch);
            }
        }, "cs2-s88-resync");

        asking.setDaemon(true);
        asking.start();
    }

    /** Ends the hold on new trips, unless the live transport has changed since `epoch`: that has a hold of its own. */
    private synchronized void letGo(int epoch)
    {
        if (this.liveEpoch.get() == epoch) this.unheard = false;
    }

    /** Counts a confirmation pass that ask will end, and whether it holds routes. */
    private void beginAsk(boolean holding)
    {
        synchronized (this.overtaken)
        {
            this.asks++;

            if (holding) this.holds++;
        }
    }

    /** Asks `given`, a route's, or else all, after beginAsk, `passes` times, each RESYNC_AGAIN_NS after the last one's
     * start, until superseded. */
    private void ask(Set<Integer> given, boolean overTcp, int epoch, int passes, String key, boolean holding)
    {
        try
        {
            for (int n = 0; n < passes; n++)
            {
                long start = System.nanoTime();
                long until = n + 1 < passes ? start + RESYNC_AGAIN_NS : 0;
                List<Integer> known = model.knownSensors();
                Set<Integer> pass = given != null ? given : openPass(known);
                if (!askOnce(pass, known.size() - pass.size(), overTcp, epoch, until, key)) return;
                if (n + 1 < passes && !waitFor(start + RESYNC_AGAIN_NS, epoch, null)) return;
            }
        }
        finally
        {
            synchronized (this.overtaken)
            {
                if (given == null) this.asks--;
                this.askEnded = System.nanoTime();
                if (holding) this.holds--;
            }
        }
    }

    /** A pass over those of these contacts whose device is known, for askOnce, which takes it out again. */
    private Set<Integer> openPass(Collection<Integer> contacts)
    {
        Set<Integer> pass = ConcurrentHashMap.newKeySet();
        for (Integer contact : contacts) if (deviceOf(contact) != null) pass.add(contact);
        synchronized (this.resyncLock)
        {
            this.openPasses.add(pass);
        }
        return pass;
    }

    /** Waits until RESYNC_PACE_NS after the last query of any pass, without a lock. */
    private void awaitTheTurn()
    {
        long wait;
        synchronized (this.resyncLock)
        {
            long now = System.nanoTime();
            wait = Math.max(0, this.nextQueryAt - now);
            this.nextQueryAt = now + wait + RESYNC_PACE_NS;
        }
        try
        {
            // Not parkNanos, which Windows rounds up to 15 ms
            java.util.concurrent.TimeUnit.NANOSECONDS.sleep(wait);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** One pass: paced queries, then answers awaited until `until` (RESYNC_WAIT_NS when 0), and logged under `key`, null
     * for a route's.  False once superseded. */
    private boolean askOnce(Set<Integer> pass, int skipped, boolean overTcp, int epoch, long until, String key)
    {
        List<Integer> contacts = new ArrayList<>(pass);
        int sent = 0;
        boolean current = true;

        for (Integer contact : contacts)
        {
            // Not in the pass: answered for another one since
            if (pass.contains(contact)) awaitTheTurn();
            synchronized (this)
            {
                current = isLive(epoch);
                if (!current) break;
                // Set off over: its answer would come with that train on its way
                if (key == null && this.awaiting.apply(contact) != null) pass.remove(contact);
                if (!pass.contains(contact))
                {
                    sent++;
                    continue;
                }

                // Marked as it is written, so only a later event overtakes its answer; an answer another pass still
                // waits for may be older than the event since its query, whose mark then stays
                synchronized (this.resyncLock)
                {
                    this.overtaken.merge(contact, 0L, (mark, none) -> this.openPasses.stream().anyMatch(other ->
                        other != pass && other.contains(contact)) ? mark : none);
                }
                this.askEnded = System.nanoTime();
                this.askedFor.compute(contact, (same, last) -> this.awaiting.apply(contact));
                int device = deviceOf(contact);
                byte[] query = new CS2Message(CS2Message.CMD_ACC_SENSOR, new byte[]
                    {(byte) (device >> 8), (byte) device, (byte) (contact >> 8), (byte) (int) contact}).getRawMessage();

                if (overTcp ? sendQuery(query) : sendUdp(query)) sent++;
            }
        }

        if (current) current = waitFor(until != 0 ? until : System.nanoTime() + RESYNC_WAIT_NS, epoch, pass);

        synchronized (this.resyncLock)
        {
            this.openPasses.removeIf(each -> each == pass);
            // A start may wait for a pass that a train setting off has emptied
            this.resyncLock.notifyAll();
        }
        if (key != null && !this.stopRequested) model.logf(key, sent, contacts.size() - pass.size(), skipped);
        return current;
    }

    /** Waits until `deadline`, or until `pass`, if any, is answered; false on a stop or a new transport. */
    private boolean waitFor(long deadline, int epoch, Set<Integer> pass)
    {
        synchronized (this.resyncLock)
        {
            try
            {
                for (long left = deadline - System.nanoTime(); left > 0 && !this.stopRequested
                    && this.liveEpoch.get() == epoch && !(pass != null && pass.isEmpty());
                    left = deadline - System.nanoTime())
                {
                    this.resyncLock.wait(Math.max(1, left / 1000000L));
                }
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        return !this.stopRequested && this.liveEpoch.get() == epoch;
    }

    /** Writes a sensor query or the probe; false when not written.  Neither is a lost command or starts the clock. */
    private synchronized boolean sendQuery(byte[] query)
    {
        Socket connection = this.tcp;

        if (connection == null || this.replacing) return false;

        try
        {
            OutputStream out = connection.getOutputStream();
            out.write(query);
            out.flush();
            return true;
        }
        catch (IOException e)
        {
            startReplacing(reasonOf(e));
            closeQuietly(connection);
            return false;
        }
    }

    /** The TCP listener: reads the connection, and each that comes after it, until a stop or UDP is kept for good. */
    private void readTcp()
    {
        byte[] frame = model.initMessageBuffer();
        if (this.tcp != null) model.logf("network.canListenerRunningTcp");

        try
        {
            while (!this.stopRequested)
            {
                Socket connection = this.tcp;
                if (connection == null)
                {
                    if (!connectLater()) return;
                    continue;
                }
                String reason = readUntilLost(connection, frame);

                if (this.stopRequested) return;

                recover(connection, reason);
            }
        }
        catch (RuntimeException e)
        {
            // Nothing is left replacing the connection: UDP for the session, or autonomy would hold new routes for ever
            closeQuietly(this.tcp);
            synchronized (this)
            {
                this.tcp = null;
                this.unheard = true;
                this.replacing = false;
            }
            // As recover does on its own move to UDP: what changed while UDP was set aside is asked again
            setUdpLive(true);
            awaitTheStation();
            resync(false, true);
            model.logf(Level.WARNING, "network.tcpLostUsingUdp", reasonOf(e));

            throw e;
        }
    }

    /** With no connection, tries for one until it has taken over from UDP, saying nothing of a try that fails; false on
     * a stop and after the last fall back to UDP (FR-370). */
    private boolean connectLater()
    {
        int longer = this.falls > 1 ? LATER_LONGER : 1;

        for (int n = 0; this.falls < LAST_FALL; n++)
        {
            if (!pause(LATER_MS[Math.min(n, LATER_MS.length - 1)] * longer / laterDivisor)) return false;

            // Not while something is under way, so that no connection is made for nothing
            while (!isQuiet() || model.isUnderWay())
            {
                if (!pause(TCP_READ_WAKE_MS / 4)) return false;
            }

            Socket fresh = null;
            try
            {
                fresh = connectTcp(LATER_CONNECT_MS + (int) TCP_ANSWER_LIMIT_MS);
                if (takesOver(fresh)) return true;
            }
            catch (IOException e)
            {
                // The first failure was logged, and nothing has changed
            }
            closeQuietly(fresh);
        }

        return false;
    }

    /** Whether nothing but pings was sent over UDP in the last QUIET_NS. */
    private boolean isQuiet()
    {
        return System.nanoTime() - this.sentOverUdpAt > QUIET_NS;
    }

    /** Makes a later connection the transport if nothing is under way.  A trip setting off sees the hold, or is seen
     * here, or finds a replacement counted since its dispatch; a route's first command over UDP ends the quiet. */
    private boolean takesOver(Socket fresh)
    {
        this.takingOver = true;

        try
        {
            if (model.isUnderWay()) return false;
            synchronized (this)
            {
                if (this.stopRequested || !isQuiet()) return false;
                useTcp(fresh);
                this.replacements.incrementAndGet();
            }

            nowOverTcp("network.tcpConnected", false);
            return true;
        }
        finally
        {
            this.takingOver = false;
        }
    }

    /** Sets UDP aside for a new connection, not read yet and so holding every frame, and asks the sensors on it, new trips
     * held until then (OB-627), and the sensors' routes when `holding`. */
    private void nowOverTcp(String key, boolean holding)
    {
        setUdpLive(false);
        synchronized (this)
        {
            this.unheard = true;
            this.replacing = false;
        }
        model.logf(key);
        resync(true, holding);
    }

    /** Delivers one connection's frames, reassembled at 13 bytes however the reads split them; returns why it ended. */
    private String readUntilLost(Socket connection, byte[] frame)
    {
        int filled = 0;

        try
        {
            InputStream in = new BufferedInputStream(connection.getInputStream());

            while (true)
            {
                try
                {
                    int read = in.read(frame, filled, frame.length - filled);

                    if (read < 0) return I18n.t("network.tcpClosedByStation");

                    this.lastHeardAt = System.nanoTime();
                    this.carried = true;
                    filled += read;

                    if (filled == frame.length)
                    {
                        filled = 0;
                        deliverTcp(frame);
                    }
                }
                catch (SocketTimeoutException quiet)
                {
                    if (this.stopRequested) return "";

                    long first = this.firstUnansweredAt;

                    // On a thread of its own, as the write may wait behind a send stuck on a hung station
                    if (first != this.probed && suspect())
                    {
                        this.probed = first;
                        Thread probe = new Thread(() -> sendQuery(PROBE), "cs2-tcp-probe");
                        probe.setDaemon(true);
                        probe.start();
                    }

                    // Else: after a whole-program pause the probe gets its own wake before the limit is asked
                    else if (first != 0 && first - this.lastHeardAt > 0 && System.nanoTime() - first > TCP_ANSWER_LIMIT_MS * 1000000L)
                    {
                        return I18n.f("network.tcpNoAnswer", TCP_ANSWER_LIMIT_MS / 1000);
                    }
                }
            }
        }
        catch (IOException e)
        {
            // Not under the lock, which a send stuck in a write may hold
            String because = this.lostBecause;
            return because != null ? because : reasonOf(e);
        }
    }

    /**
     * Replaces a lost connection: up to tcpReconnectTries new ones, then UDP; one that never carried a
     * frame goes straight to UDP.  UDP carries every command meanwhile and nothing is sent again, so possibly lost
     * frames are only counted (FR-186).  Sensors are resynced on each transport made live.
     */
    private void recover(Socket lost, String reason)
    {
        // Reset, so unsent data is discarded and never goes out late.
        try
        {
            lost.setSoLinger(true, 0);
        }
        catch (SocketException ignored)
        {
            // Already closed
        }

        closeQuietly(lost);

        boolean retry = this.carried;
        int cutOff;

        synchronized (this)
        {
            startReplacing(null);
            forgetReceived();
            cutOff = this.unconfirmed.size();
            this.unconfirmed.clear();
        }

        setUdpLive(true);

        model.logf(retry ? Level.INFO : Level.WARNING, retry ? "network.tcpLostReconnecting" : "network.tcpLostUsingUdp", reason);

        if (cutOff > 0) model.logf(Level.WARNING, "network.framesMayNotHaveArrived", cutOff);

        resync(false, true);

        IOException failed = null;

        for (int attempt = 1; retry && attempt <= tcpReconnectTries; attempt++)
        {
            if (!pause(tcpReconnectBackoffMs * attempt)) return;

            try
            {
                Socket fresh = connectTcp(tcpConnectTimeoutMs);

                synchronized (this)
                {
                    if (this.stopRequested)
                    {
                        closeQuietly(fresh);
                        return;
                    }

                    useTcp(fresh);
                }

                nowOverTcp("network.tcpReconnected", true);
                return;
            }
            catch (IOException e)
            {
                failed = e;
                this.triesFailed.incrementAndGet();
            }
        }

        synchronized (this)
        {
            if (this.stopRequested) return;

            // The hold before `replacing` ends, so no trip starts between the two
            this.unheard = true;
            this.tcp = null;
            this.replacing = false;
        }
        this.falls++;
        if (failed != null) model.logf(Level.SEVERE, "network.tcpReconnectFailed", reasonOf(failed));
        awaitTheStation();
    }

    /** Ends the hold on new trips, on a thread of its own, once the station is back over UDP (OB-625). */
    private void awaitTheStation()
    {
        int epoch = this.liveEpoch.get();
        java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
        this.stationAnswered = answer;
        Thread waiting = new Thread(() -> awaitAnAnswerAndAsk(epoch, answer), "cs2-udp-answer");
        waiting.setDaemon(true);
        waiting.start();
    }

    /** Whether the transport made live at `epoch` still is, and no stop came. */
    private boolean isLive(int epoch)
    {
        return !this.stopRequested && this.liveEpoch.get() == epoch;
    }

    /** Waits for the station's first answer over UDP, until TCP is back, then asks its sensors, answered or not. */
    private void awaitAnAnswerAndAsk(int epoch, java.util.concurrent.CountDownLatch answer)
    {
        try
        {
            while (isLive(epoch) && !awaitTheBacklog()) Thread.sleep(TCP_READ_WAKE_MS);
            this.pinged = false;
            synchronized (this.udpLock)
            {
                this.heeding = isLive(epoch);
            }
            while (isLive(epoch) && !answer.await(ASK_THE_STATION_MS, java.util.concurrent.TimeUnit.MILLISECONDS))
            {
                synchronized (this)
                {
                    // Not after a stop: sendUdp opens a closed socket again
                    if (!this.pinged && isLive(epoch)) sendUdp(PROBE);
                }
                this.pinged = false;
            }

            // TCP was back first: its own pass ends the hold.  An answer's pass is ended below in any case
            if (answer.getCount() > 0) return;
            try
            {
                if (!this.stopRequested) ask(null, false, epoch, 2, "network.sensorsResynced", true);
                model.awaitSensorsApplied();
            }
            finally
            {
                letGo(epoch);
            }
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }

    /** Waits before a reconnect; false when a stop came meanwhile. */
    private synchronized boolean pause(long ms)
    {
        long until = System.currentTimeMillis() + ms;

        try
        {
            for (long left = ms; !this.stopRequested && left > 0; left = until - System.currentTimeMillis()) wait(left);
        }
        catch (InterruptedException e)
        {
            // Not a stop: the tries go on, unpaused, and end in UDP
            Thread.currentThread().interrupt();
        }

        return !this.stopRequested;
    }
    
    /**
     * Threaded class that processes responses from the server
     * and sends them to the view listener for display
     */
    private class ReadMessages extends Thread
    { 	
    	/**
    	 * Constructor
    	 */
    	public ReadMessages()
    	{
            // Starting reader
    	}
    	
        /**
         * Sends messages to the model
         */
        @Override
        public void run()
        {
            // One byte more than a frame, or a longer datagram would arrive cut to a frame's length
            byte[] buffer = new byte[model.initMessageBuffer().length + 1];

            // Create a packet to receive the data
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

            model.logf(
                "network.canListenerRunning",
                receiveBufferKb()
            );

            try
            {
                // A failure must not end this loop, or TrainControl would transmit but be deaf; only a closed socket
                // stops it.
                while (!socket.isClosed())
                {
                    try
                    {
                        // Wait to receive a datagram
                        socket.receive(packet);

                        // Only a datagram of the right length is parsed: the buffer is reused, so a short one would
                        // re-apply a stale command.
                        if (packet.getLength() == buffer.length - 1)
                        {
                            deliverUdp(java.util.Arrays.copyOf(buffer, packet.getLength()), packet.getAddress());
                        }
                        else if (packet.getLength() == 1) caughtUp.countDown();

                        // Reset the length of the packet just in case
                        packet.setLength(buffer.length);
                    }
                    catch (IOException e)
                    {
                        // A closed socket is handled by the loop test.  Anything else is treated as
                        // recoverable: log it, pause briefly so a persistent fault cannot spin, and
                        // keep listening.  sendMessage may also have replaced the socket by now, in
                        // which case the next pass picks up the new one.
                        if (socket.isClosed()) break;

                        model.log(e);

                        try
                        {
                            Thread.sleep(RECEIVE_ERROR_BACKOFF_MS);
                        }
                        catch (InterruptedException interrupted)
                        {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    catch (Exception e)
                    {
                        // A single malformed packet must not stop reception either
                        model.log(e);
                    }
                }
            }
            finally
            {
                model.logf(
                    "network.canListenerClosed"
                );

                // Deliberately does NOT close the socket.  The loop only exits once the socket is
                // already closed, so there is nothing to close - and because the loop re-reads the
                // field in order to pick up a socket sendMessage may have reopened, closing it here
                // could shut down a healthy replacement instead.
            }
        }
    }
}
