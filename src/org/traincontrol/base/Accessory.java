package org.traincontrol.base;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * Abstract switch/signal class
 * 
 * @author Adam
 */
abstract public class Accessory
{
    // List of available decoders
    public static enum accessoryDecoderType {MM2, DCC};
    
    public static final accessoryDecoderType DEFAULT_IMPLICIT_PROTOCOL = accessoryDecoderType.MM2;
    
    public static enum accessoryType {SWITCH, SIGNAL};
    public static enum accessorySetting {GREEN, RED, STRAIGHT, TURN};

    // State of the switch/signal
    protected boolean switched;
    
    // The type of this accessory
    private final accessoryType type;
    
    // Name of this accessory
    private final String name;
    
    // Number of times this accessory has been actuated; atomic, so Reset Counts never waits on this accessory's lock
    protected final AtomicInteger numActuations = new AtomicInteger();
    
    // volatile: read without locking by autonomy path validation (which waits on actuationConfirmedMonitor)
    // while parseMessage writes it, so the reader sees updates without taking this accessory's lock.
    protected volatile boolean stateAtLastActuation;

    // Whether the station has echoed this accessory at all: stateAtLastActuation starts from the ASSUMED state, so an
    // unacknowledged command agreeing with it would otherwise pass isConfirmedAt.  volatile as above.
    protected volatile boolean actuationConfirmed = false;
    // A path gave up on this accessory: no echo before its next command confirms it (OB-567)
    protected volatile boolean confirmAfterNextCommand;

    // The changes of position commanded that no echo has answered yet, alternating and ending at `commanded`.  A repeat
    // adds none and a doubled echo answers none, as an echo names only a position (OB-679).  Written under this
    protected final AtomicInteger unanswered = new AtomicInteger();
    protected boolean commanded;
    protected volatile long lastChangeCommandedAt;

    // Twice a path's longest wait on a busy station: an echo this late is lost
    private static final long UNANSWERED_LIMIT_NS = 60L * 1000000000L;

    // Notified whenever a CS echo advances stateAtLastActuation (see MarklinAccessory.parseMessage), so
    // autonomy path validation can wait for confirmed actuations.  Deliberately separate from Locomotive's
    // accessoryMonitor, which also fires on optimistic setSwitched() changes and drives unrelated waits.
    public static final Object actuationConfirmedMonitor = new Object();

    // The CS echoes of any accessory so far and the last one echoed, so path validation can tell a busy station from a
    // silent one.  Guarded by actuationConfirmedMonitor.
    public static long echoes;
    public static Accessory lastEchoed;
    
    // Maximum MM2 and DCC addresses.  These are the low level addresses, not the logical addresses of 320 and 2048
    public static final int MAX_MM2_ADDRESS = 319;
    public static final int MAX_DCC_ADDRESS = 2047;

    /**
     * Whether a LOGICAL address, the number the operator types, is one this protocol has.  The maxima above are RAW:
     * the diagram editor converts before asking (`isValidAddress(address - 1, ...)`).  An over-strict guard costs more
     * than it buys, so this is the one place that says what is legal.
     *
     * @param logical the address as the operator writes it, from 1
     * @param type MM2 or DCC
     * @return true when this protocol has that address
     */
    public static boolean isValidLogicalAddress(int logical, accessoryDecoderType type)
    {
        return logical >= 1 && isValidAddress(logical - 1, type);
    }
    
    /**
     * Simple constructors
     */
    public Accessory(String name, accessoryType type, boolean state)
    {
       this.name = name;
       this.switched = state;
       this.type = type;
    }
    
    /**
     * Sets the state; _setSwitched should be called from this method
     */
    abstract public Accessory setSwitched(boolean state);
    
    /**
     * Sets internal state
     */
    protected final void _setSwitched(boolean state)
    {
        synchronized (Locomotive.accessoryMonitor)
        {
            this.switched = state;
        
            Locomotive.accessoryMonitor.notifyAll();
        }
    }
    
    /**
     * Whether this setting throws the accessory, as opposed to releasing it to straight.
     *
     * Everything that decides whether a setting is thrown asks here so they cannot disagree: setState, autonomy path
     * configuration (which orders its commands by it) and path actuation (which checks confirmation against it).  A
     * three-way turnout is two drives, and its diverging drive has to be commanded after the other has been released.
     *
     * @param state the setting
     * @return true if it throws the accessory
     */
    public static boolean isThrow(accessorySetting state)
    {
        return state == accessorySetting.TURN || state == accessorySetting.RED;
    }

    /**
     * Sets state based on the provided accessory setting
     * @return was the state value valid?
     */
    public boolean setState(accessorySetting state)
    {
        if (isThrow(state))
        {   
            this.turn();
            return true;
        }
        else if (state == accessorySetting.STRAIGHT || state == accessorySetting.GREEN)
        {
            this.straight();
            return true;
        }
        
        return false;
    }
    
    /**
     * Sets to green
     */
    public Accessory green()
    {
        return this.setSwitched(false);
    }
    
    /**
     * Sets to red
     */
    public Accessory red()
    {
        return this.setSwitched(true);
    }
    
    /**
     * Sets to turned
     */
    public Accessory turn()
    {
        return this.setSwitched(true);
    }
    
    /**
     * Swaps the state
     */
    public Accessory doSwitch()
    {
        if (this.isStraight())
        {
            return this.turn();
        }
        else
        {
            return this.straight();
        }
    }
     
    /**
     * Delays execution for the specified number of milliseconds
     */
    public Accessory delay(long ms)
    {
        try
        {
            Thread.sleep(ms);
        } catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
        }
        
        return this;
    }
    
    /**
     * Switches to straight
     */
    public Accessory straight()
    {
        return this.setSwitched(false);        
    }
    
    /**
     * returns switch state
     */
    public boolean isSwitched()
    {
        return this.switched;
    }

    /**
     * Whether the network has confirmed (echoed) this accessory at the given state.  setSwitched() sets {@code
     * switched} optimistically, but {@code stateAtLastActuation} advances only when the CS echoes an actuation, so this
     * reflects the last CS-confirmed position.  An echo must have been seen at all: otherwise an accessory whose
     * ASSUMED startup state matches the command would pass unconfirmed.  Safe to require, because setSwitched() always
     * transmits, so an echo is always expected.
     *
     * @param desired the commanded switched state
     * @return true if the CS has echoed this accessory and its last confirmed actuation matches {@code desired}
     */
    public boolean isConfirmedAt(boolean desired)
    {
        return this.actuationConfirmed && this.stateAtLastActuation == desired;
    }

    /** For a path that gave up: its command may still be queued, so the last echo no longer counts. */
    public void forgetConfirmation()
    {
        this.confirmAfterNextCommand = true;
        this.actuationConfirmed = false;
    }

    /**
     * How many commanded changes of position the station may still have to carry out: until 0, an echo may be an earlier
     * command's (OB-679).
     */
    public int getUnanswered()
    {
        return System.nanoTime() - this.lastChangeCommandedAt < UNANSWERED_LIMIT_NS ? this.unanswered.get() : 0;
    }

    /** For a path that heard nothing more from the station: the echoes still missing are lost. */
    public void forgetUnanswered()
    {
        this.unanswered.set(0);
    }

    /**
     * Returns switch state
     */
    public boolean isStraight()
    {
        return !this.switched;
    }
    
    /**
     * Returns switch state
     */
    public boolean isTurned()
    {
        return this.switched;
    }
    
    /**
     * Returns switch state
     */
    public boolean isGreen()
    {
        return !this.switched;
    }
    
    /**
     * Returns switch state
     */
    public boolean isRed()
    {
        return this.switched;
    }
    
    /**
     * The name of this switch
     */
    public String getName()
    {
        return this.name;
    }
    
    /**
     * Is this a switch?
     */
    public boolean isSwitch()
    {
        return this.type == accessoryType.SWITCH;
    }
    
    /**
     * Is this a signal?
     */
    public boolean isSignal()
    {
        return this.type == accessoryType.SIGNAL;
    }
    
    /**
     * Returns the accessory type
     */
    public accessoryType getType()
    {
        return this.type;
    }
    
    /**
     * Gets the number of times this accessory has been switched
     */
    public int getNumActuations()
    {
        return numActuations.get();
    }

    public void resetNumActuations()
    {
        this.numActuations.set(0);
    }
    
    // Helper methods to convert accessory state to human-readable strings
    
    /**
     * Converts a string (if valid) to an accessorySetting
     */
    public static Accessory.accessorySetting stringToAccessorySetting(String setting)
    {
        if (setting != null)
        {
            for (Accessory.accessorySetting a : Accessory.accessorySetting.values())
            {
                if (Util.foldCase(setting.trim()).equals(a.toString().toLowerCase(Locale.ROOT))) return a;
            }
        }
        
        return null;
    }
    
    /**
     * Converts turn/red to true, straight/green to false
     * @throws java.lang.Exception 
     */
    public static boolean stringAccessorySettingToSetting(String setting) throws Exception
    {
        accessorySetting read = stringToAccessorySetting(setting);

        if (read == accessorySetting.RED || read == accessorySetting.TURN) return true;
        if (read == accessorySetting.GREEN || read == accessorySetting.STRAIGHT) return false;

        throw new Exception(
            I18n.f("acc.invalidAccessorySetting", setting == null ? null : setting.trim().toLowerCase(Locale.ROOT))
        );
    }
    
    /**
     * Converts a string (such as "switch") to the corresponding accessoryType
     * @throws java.lang.Exception 
     */
    public static accessoryType stringToAccessoryType(String type) throws Exception
    {   
        if (type != null)
        {
            for (Accessory.accessoryType a : Accessory.accessoryType.values())
            {
                if (Util.foldCase(type.trim()).equals(a.toString().toLowerCase(Locale.ROOT)))
                {
                    return a;
                }
            }
        }
        
        throw new Exception(
            I18n.f("acc.invalidAccessoryType", type)
        );
    }
    
    /**
     * Converts a setting (true or false) plus an accessory type to the corresponding accessory setting (red, turn, etc.)
     */
    public static accessorySetting switchedToAccessorySetting(boolean setting, accessoryType type)
    {
        if (type == accessoryType.SIGNAL)
        {
            return setting ? accessorySetting.RED : accessorySetting.GREEN;
        }
        else if (type == accessoryType.SWITCH)
        {
            return setting ? accessorySetting.TURN : accessorySetting.STRAIGHT;
        }
        
        return null;   
    }
    
    /**
     * Pretty printing for the accessory type (Signal, Switch)
     */
    public static String accessoryTypeToPrettyString(accessoryType type)
    {
        String str = type.toString();
        return str.substring(0, 1).toUpperCase() + str.substring(1).toLowerCase(Locale.ROOT);
    } 
        
    /**
     * Prints the accessory name and state in a standardized string, for this specific Accessory
     */
    public abstract String toAccessorySettingString();
    
    /**
     * Prints the accessory name and state in a standardized string, for this specific Accessory but with a hypothetical setting
     */
    public abstract String toAccessorySettingString(boolean state, String protocol);
    
        /**
     * Converts a string to accessoryDecoderType
     * @param type - null if invalid
     */
    public static accessoryDecoderType stringToAccessoryDecoderType(String type)
    {
        try
        {
            return accessoryDecoderType.valueOf(type.toUpperCase());
        } 
        catch (IllegalArgumentException | NullPointerException e)
        {
            // Handle cases where the input doesn't match any enum value
            return null;
        }
    }
    
    /**
     * Converts string to accessoryDecoderType - guarantees non-null result defaulting to DEFAULT_IMPLICIT_PROTOCOL
     */
    public static accessoryDecoderType determineAccessoryDecoderType(String type)
    {
        accessoryDecoderType result = stringToAccessoryDecoderType(type);
        
        if (result == null) result = DEFAULT_IMPLICIT_PROTOCOL;
        
        return result;
    }
    
    /**
     * Gets the protocol string used for names - blank if default
     */
    public static String getProtocolStringForName(String protocol)
    {
        String protocolString = "";
        accessoryDecoderType decoder = determineAccessoryDecoderType(protocol);
        
        if (decoder != DEFAULT_IMPLICIT_PROTOCOL) protocolString = " " + decoder.toString();
        
        return protocolString;
    }
    
    /**
     * Returns an accessory setting string for the given accessory type, address, and setting.
     */
    public static String toAccessorySettingString(accessoryType type, int address, String protocol, boolean setting)
    {                       
        return accessoryTypeToPrettyString(type) + " " + address + 
                getProtocolStringForName(protocol)  
                + "," + switchedToAccessorySetting(setting, type).toString().toLowerCase(Locale.ROOT);
    }
    
    @Override
    public String toString()
    {
        return 
            "Accessory \"" + this.name + "\" (" + accessoryTypeToPrettyString(this.getType()) + ")\n" + 
            "State: " + switchedToAccessorySetting(this.isSwitched(), this.getType()).toString().toLowerCase(Locale.ROOT);
    }
    
    public static boolean isValidAddress(int addr, accessoryDecoderType protocol)
    {
        if (protocol == accessoryDecoderType.DCC)
        {
            return isValidDCCAddress(addr);
        }
        else
        {
            return isValidMM2Address(addr);
        }
    }
    
    public static boolean isValidDCCAddress(int addr)
    {
        return addr >= 0 && addr <= MAX_DCC_ADDRESS;
    }
    
    public static boolean isValidMM2Address(int addr)
    {
        return addr >= 0 && addr <= MAX_MM2_ADDRESS;
    }
    
    abstract public accessoryDecoderType getDecoderType();
    
    abstract public void updateTiles(boolean forceHighlight);
    abstract public void addTile(DeviceTile l);
    abstract public int getThreeWaySwitchingDelay();
}