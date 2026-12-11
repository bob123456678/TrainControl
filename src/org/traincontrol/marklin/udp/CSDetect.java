package org.traincontrol.marklin.udp;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.URL;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.traincontrol.marklin.file.CS2File;
import org.traincontrol.util.I18n;

/**
 * This class attempts to automatically detect a central station on the network
 * @author Adam
 */
public class CSDetect
{
    // How long we wait for web requests to complete
    public static final int WEB_TIMEOUT_MS = 500;
    
    // How long we wait for network pings to complete
    public static final int NET_TIMEOUT_MS = 200;
    
    // Concurrent requests to send
    public static final int THREAD_POOL_SIZE = 10;
    
    // Sometimes pings fail.  How many times do we retry?
    public static final int PING_RETRY = 2;

    /**
     * How many times the web check is tried on a host that has already answered a ping (MT-060): a single timeout must
     * not throw away a station that just answered, and three attempts turn a one-in-ten failure into one in a thousand.
     * Only reachable hosts get here, so the scan is no longer.
     */
    public static final int WEB_RETRY = 3;
    
    public static boolean isCentralStation(String host)
    {
        return checkWebServer(host, CS2File.getLayoutMasterURL(""));
    }

    /** Test hooks (OB-480): when not empty, the subnets searched in place of the adapters' own, and how many hosts of each. */
    static List<String> subnetsForATest = Collections.emptyList();
    static int hostsPerSubnet = 254;

    /**
     * Searches these subnets in turn; `searching` is told each one ("192.168.1.x") as the search reaches it.  Once
     * `canceled`, the hosts not yet probed and the subnets after are skipped, and the search ends with the probes
     * already under way (OB-594).
     */
    public static String detectCentralStation(List<String> subnets, Consumer<String> searching, AtomicBoolean canceled)
    {
        for (String subnet : subnets)
        {
            if (canceled.get()) return null;

            System.out.println(I18n.f("network.detectedLocalSubnet", subnet));
            searching.accept(subnet + "x");

            String urlPath = CS2File.getLayoutMasterURL("");
            ExecutorService executor = Executors.newFixedThreadPool(THREAD_POOL_SIZE);
            List<Future<String>> futures = new ArrayList<>();

            for (int i = 1; i <= hostsPerSubnet; i++)
            {
                final String host = subnet + i;
                
                // Skipped by running to nothing, not drained: the result loop must never wait on a task that never ran
                Future<String> future = executor.submit(() ->
                {
                    if (canceled.get()) return null;

                    System.out.print(".");
                    
                    //System.out.println("Testing " + host);
                    if (isReachable(host, PING_RETRY))
                    {
                        System.out.println("\n" + I18n.f("network.hostReachable", host));
                        if (checkWebServer(host, urlPath, WEB_RETRY, canceled))
                        {
                            System.out.println(I18n.f("network.webServerFoundAt", host, urlPath));
                            executor.shutdownNow();
                            return host;
                        }
                    }
                    
                    return null;
                });
                
                futures.add(future);
            }

            executor.shutdown();

            // Loop through the results
            for (Future<String> future : futures)
            {
                try
                {
                    String result = future.get();
                    if (result != null)
                    {
                        System.out.println(I18n.f("network.centralStationDetectedAt", result));
                        return result;
                    }
                }
                catch (Exception e)
                {
                    e.printStackTrace();
                }
            }
        }

        return null;
    }
    
    /** The site-local subnets whose gateway answers a ping, each as "192.168.1.". */
    public static List<String> getLocalSubnet()
    {
        if (!subnetsForATest.isEmpty()) return new ArrayList<>(subnetsForATest);

        List<String> out = new ArrayList<>();

        try
        {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements())
            {
                NetworkInterface networkInterface = interfaces.nextElement();

                if (networkInterface.isLoopback() || !networkInterface.isUp())
                {
                    continue;
                }

                List<InterfaceAddress> addresses = networkInterface.getInterfaceAddresses();
                for (InterfaceAddress address : addresses)
                {
                    InetAddress inetAddress = address.getAddress();
                    InetAddress broadcast = address.getBroadcast();

                    if (inetAddress.isSiteLocalAddress() && broadcast != null)
                    {
                        // Check for default gateway by sending a ping
                        //
                        // Retried, like every other ping in this class (MT-060): one dropped reply makes
                        // `getLocalSubnet()` return empty and tells the operator auto-detect is not possible at all.
                        if (isReachable(inetAddress.getHostAddress().substring(0, inetAddress.getHostAddress().lastIndexOf('.')) + ".1", PING_RETRY))
                        {
                            String ip = inetAddress.getHostAddress();
                            out.add(ip.substring(0, ip.lastIndexOf('.') + 1));
                        }
                    }
                }
            }
        }
        catch (SocketException e)
        {
            e.printStackTrace();
        }
        
        return out;
    }
    
    public static boolean isReachable(String host)
    {
        try
        {
            InetAddress inet = InetAddress.getByName(host);
            return inet.isReachable(NET_TIMEOUT_MS);
        }
        catch (Exception e)
        {            
            return false;
        }
    }

    public static boolean isReachable(String host, int attempts)
    {
        for (int i = 0; i < attempts; i++)
        {
            if (isReachable(host))
            {
                return true;
            }
        }
        
        return false;
    }
    
    /**
     * Whether there is a Central Station web server on this host (which may carry a port for a test), retried (MT-060).
     * The retry lives in the name every caller already uses, so no call site has to remember a second method.  `path`
     * identifies a Central Station.
     */
    public static boolean checkWebServer(String host, String path)
    {
        return checkWebServer(host, path, WEB_RETRY);
    }

    /** The same, with the number of attempts named - the way in for a test (MT-060). */
    public static boolean checkWebServer(String host, String path, int attempts)
    {
        return checkWebServer(host, path, attempts, new AtomicBoolean());
    }

    /** The same, giving up between attempts once `canceled` (OB-594). */
    private static boolean checkWebServer(String host, String path, int attempts, AtomicBoolean canceled)
    {
        for (int tries = 0; tries < Math.max(1, attempts) && !canceled.get(); tries++)
        {
            if (askWebServer(host, path)) return true;
        }

        return false;
    }

    private static boolean askWebServer(String host, String path)
    {
        HttpURLConnection connection = null;

        try
        {
            URL url = new URL("http://" + host + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(WEB_TIMEOUT_MS);
            connection.setReadTimeout(WEB_TIMEOUT_MS);

            int responseCode = connection.getResponseCode();
            //System.out.println(url);
            //System.out.println(responseCode);
            if (responseCode == 200)
            {
                /*BufferedReader in = new BufferedReader(new InputStreamReader(connection.getInputStream()));
                String inputLine;
                StringBuilder content = new StringBuilder();
                while ((inputLine = in.readLine()) != null)
                {
                    content.append(inputLine);
                }
                in.close();
                System.out.println("Content: " + content.toString());*/
                return true;
            }
        }
        catch (Exception e)
        {
            // Ignore unreachable hosts
        }
        finally
        {
            if (connection != null) connection.disconnect();
        }

        return false;
    }
    
    public static boolean isVNCAvailable(String host)
    {
        return isPortOpen(host, 5900, WEB_TIMEOUT_MS);
    }

    private static boolean isPortOpen(String host, int port, int timeout)
    {
        try (Socket socket = new Socket())
        {
            SocketAddress socketAddress = new InetSocketAddress(host, port);
            socket.connect(socketAddress, timeout);
            return true;
        }
        catch (IOException e)
        {
            return false;
        }
    }
}
