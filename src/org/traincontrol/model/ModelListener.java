package org.traincontrol.model;

import org.traincontrol.base.udp.CANMessage;

/**
 * Required model functionality interface
 * @author Adam
 */
public interface ModelListener
{
    // Process and interpret a network message
    public void receiveMessage(CANMessage message);
    
    // Initializes a fixed buffer to read from the network (maximum CAN message size)
    public byte[] initMessageBuffer();
    
    // Create a message object based on the buffer
    CANMessage createMessage(byte[] rawBuffer);

    // The s88 contacts the model knows, for the network to ask their state after a lost connection
    public java.util.List<Integer> knownSensors();

    // Waits, not for ever, until every sensor frame received so far has set its sensor (OB-629)
    public default void awaitSensorsApplied()
    {
    }

    // Whether a trip or a route is under way, for the network to change its connection only between them (FR-370)
    public default boolean isUnderWay()
    {
        return false;
    }

    // Logging methods
    public void logf(String key, Object... args);
    public default void logf(java.util.logging.Level level, String key, Object... args)
    {
        logf(key, args);
    }
    public void log(String message);
    public void log(Exception e);
}
