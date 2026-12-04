package core;

import java.util.ArrayList;
import java.util.List;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CSDetect;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.marklin.file.CS2File;
import support.Reflect;

/**
 *
 */
public class testAutoDetect
{    
    public static MarklinControlStation model;
    public static MarklinLocomotive l;
    
    // Expected IP of the central station
    public static String targetIP = "192.168.50.25";
    
    // How many times to repeat each test
    public static int numAttempts = 1;
    
    // Configuration for the detection class
    public static int TEST_NET_TIMEOUT_MS = 200;
    public static int TEST_CONCURRENCY = 10;
    public static int TEST_WEB_TIMEOUT_MS = 500;
    public static int TEST_PING_RETRY = 2;
    
    public testAutoDetect()
    {
        
    }
    
    /**
     * Test locomotive address validation
     */
    @Test
    public void testAutoDetect()
    {  
        int success = 0;
        List<Long> times = new ArrayList<>();
        
        for (int i = 0; i < numAttempts; i++)
        {
            long start = System.currentTimeMillis();
            if (targetIP.equals(CSDetect.detectCentralStation(CSDetect.getLocalSubnet(), subnet -> { }))) success++;
            times.add(System.currentTimeMillis() - start);
        }
        
        System.out.println("Average time to auto detect: " + times.stream().mapToLong(Long::longValue).average().orElse(0) + " ms");
        
        assertEquals(success, numAttempts);
    }
    
    /**
     * Test ICMP based ping
     */
    @Test
    public void testPing()
    {  
        int success = 0;
        
        for (int i = 0; i < numAttempts; i++)
        {
            if (CSDetect.isReachable(targetIP, CSDetect.PING_RETRY)) success++;
        }
        
        assertEquals(success, numAttempts);
    }
    
    /**
     * Validates CS3 version detection
     */
    @Test
    public void test404() throws Exception
    {   
        CS2File parser = new CS2File(CSDetect.detectCentralStation(CSDetect.getLocalSubnet(), subnet -> { }), null);
                   
        boolean is260_plus = parser.isNotFoundError(parser.getCS3LocDBUrl(260));
        boolean isOld = parser.isNotFoundError(parser.getCS3LocDBUrl(250));

        // One or the other, but not both
        assertTrue(is260_plus || isOld);
        assertFalse(is260_plus && isOld);
    }

    @BeforeClass
    public static void setUpClass() throws Exception
    {
        // Once tests reliably pass, input these values into the class
        Reflect.setStatic(CSDetect.class, "NET_TIMEOUT_MS", TEST_NET_TIMEOUT_MS);
        Reflect.setStatic(CSDetect.class, "THREAD_POOL_SIZE", TEST_CONCURRENCY);
        Reflect.setStatic(CSDetect.class, "WEB_TIMEOUT_MS", TEST_WEB_TIMEOUT_MS);
        Reflect.setStatic(CSDetect.class, "PING_RETRY", TEST_PING_RETRY);
    }

    @AfterClass(alwaysRun = true)
    public static void tearDownClass() throws Exception
    {
    }

    @BeforeMethod
    public void setUpMethod() throws Exception
    {
    }

    @AfterMethod
    public void tearDownMethod() throws Exception
    {
    }
}
