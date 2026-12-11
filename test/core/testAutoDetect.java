package core;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.traincontrol.marklin.MarklinControlStation;
import org.traincontrol.marklin.MarklinLocomotive;
import org.traincontrol.marklin.udp.CSDetect;
import static org.testng.Assert.*;
import org.testng.annotations.AfterClass;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import org.traincontrol.marklin.file.CS2File;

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
            String found = CSDetect.detectCentralStation(CSDetect.getLocalSubnet(), subnet -> { }, new AtomicBoolean());
            if (targetIP.equals(found)) success++;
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
        CS2File parser = new CS2File(CSDetect.detectCentralStation(CSDetect.getLocalSubnet(), subnet -> { },
            new AtomicBoolean()), null);
                   
        boolean is260_plus = parser.isNotFoundError(parser.getCS3LocDBUrl(260));
        boolean isOld = parser.isNotFoundError(parser.getCS3LocDBUrl(250));

        // One or the other, but not both
        assertTrue(is260_plus || isOld);
        assertFalse(is260_plus && isOld);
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
