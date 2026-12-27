package org.traincontrol.marklin;

import java.util.Iterator;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.traincontrol.base.Accessory;
import org.traincontrol.base.DeviceTile;
import org.traincontrol.base.RemoteDevice;
import org.traincontrol.marklin.udp.CS2Message;
import org.traincontrol.util.Conversion;

/**
 * A marklin switch or signal
 * @author Adam
 */
public class MarklinAccessory extends Accessory
    implements java.io.Serializable, RemoteDevice<Accessory, CS2Message>
{
    // The type of decoder used
    private final accessoryDecoderType decoderType;
    
    // Calculated UID
    private final int UID;
    
    // Raw address
    private final int address;
    
    // Network reference
    private final MarklinControlStation network;
    
    // Gui reference
    // ConcurrentHashMap-backed set: addTile is called from the EDT as track diagram windows open,
    // while updateTiles iterates and prunes from a Central Station message thread.  A plain HashSet
    // threw ConcurrentModificationException there, silently killing the thread mid-refresh.
    private final Set<DeviceTile> tiles;

    // System.nanoTime() of the last echo, so a position the station reported before it does not undo it
    private long lastEchoAt;
    
    // Delay between threeway switches
    public static final int THREEWAY_DELAY_MS = 350;
        
    public static final int MM2_BASE = 0x3000;
    public static final int DCC_BASE = 0x3800;
        
    /** Constructor; the UID is derived from the raw address and the decoder type. */
    public MarklinAccessory(MarklinControlStation network, int address, accessoryType type, accessoryDecoderType decoderType, String name, boolean state, int numActuations)
    {
        super(name, type, false);
        
        // Store raw address
        this.address = address;
        
        // Save the decoder type. 
        this.decoderType = decoderType;
        
        // Add 0x3000 or 0x3800 for accessory UID
        this.UID = UIDfromAddress(address, this.decoderType);
        
        // Set network type
        this.network = network;
        
        // Set state
        this._setSwitched(state);
        
        this.tiles = java.util.concurrent.ConcurrentHashMap.newKeySet();
        
        this.numActuations.set(numActuations);
        this.stateAtLastActuation = this.switched;
    }
    
    /**
     * Validates the accessory address
     */
    public boolean isValidAddress()
    {
        if (this.decoderType == accessoryDecoderType.DCC)
        {
            return isValidDCCAddress(this.address);
        }
        else
        {
            return isValidMM2Address(this.address);
        }
    }
     
    /**
     * Returns the UID for the specified integer address
     */
    public static int UIDfromAddress(int address, accessoryDecoderType type)
    {
        if (type == accessoryDecoderType.DCC)
        {
            return address + DCC_BASE;
        }
        else
        {
            return address + MM2_BASE;
        }
    }
        
    /**
     * Adds a UI tile to be updated whenever a CS2 event fires
     */
    @Override
    public void addTile(DeviceTile l)//, boolean dynamic)
    {   
        // The tiles this one replaces go now; nothing else can drop them on the main window.
        DeviceTile.forgetReplaced(this.tiles, l);
        this.tiles.add(l);
    }
            
    /**
     * Refreshes tile images on all tiles in the list
     * Deletes tiles that are no longer visible (e.g., from closed windows)
     */
    @Override
    public void updateTiles(boolean forceHighlight)
    {        
        Iterator<DeviceTile> i = this.tiles.iterator();
        while (i.hasNext())
        {
            DeviceTile nxtTile = i.next();
            nxtTile.updateImage(forceHighlight);

            if (!nxtTile.isParentVisible())
            {
                i.remove();
            }
        }
    }
    
    /**
     * Takes the position the station reported, sending nothing and counting no actuation, unless an echo has arrived
     * since the report was asked for (FR-171).
     * @param switched true for turned (red)
     * @param asked System.nanoTime() when the report was asked for
     */
    synchronized public void adoptStationPosition(boolean switched, long asked)
    {
        if (this.lastEchoAt != 0 && this.lastEchoAt - asked >= 0) return;

        this._setSwitched(switched);
        this.stateAtLastActuation = switched;
        this.updateTiles(false);
    }

    @Override
    synchronized public void parseMessage(CS2Message m)
    {
        // Double-check the UID just in case        
        if (m.extractUID() != UID)
        {
            return;
        }
                      
        if (m.getCommand().equals(CS2Message.CMD_ACC_SWITCH))
        {
            if (m.getLength() >= 6)
            {
                int setting = CS2Message.mergeBytes(
                    new byte[] {m.getData()[4]}
                );
                final boolean before = this.switched;
                                        
                if (setting == 0)
                {
                    this._setSwitched(true);
                }
                else if (setting == 1)
                {
                    this._setSwitched(false);
                }
                                
                // Only increment if the state changed
                if (this.switched != stateAtLastActuation)
                {
                    this.stateAtLastActuation = !stateAtLastActuation;
                    this.numActuations.incrementAndGet();
                }

                // Any echo is an acknowledgment from the Central Station, whether or not it moved the accessory, so it
                // confirms the position and wakes the waiter either way.  Set before the notify so a woken waiter sees
                // it.
                this.lastEchoAt = System.nanoTime();
                this.actuationConfirmed = true;

                // Answers the oldest change commanded if it shows that one's position: `commanded` when the count is odd
                int left = this.unanswered.get();
                boolean oldest = left % 2 != 0 ? this.commanded : !this.commanded;
                if (left > 0 && this.switched == oldest) this.unanswered.compareAndSet(left, left - 1);

                // Wakes path validation; its own monitor, so Locomotive.accessoryMonitor's waiters are undisturbed.
                synchronized (Accessory.actuationConfirmedMonitor)
                {
                    Accessory.echoes++;
                    Accessory.lastEchoed = this;
                    Accessory.actuationConfirmedMonitor.notifyAll();
                }

                this.updateTiles(false);
                                                
                this.network.logEcho(
                    this.switched != before, runs -> runs.isOnATrip(this),
                    "acc.setting",
                    this.getName(),
                    switchedToAccessorySetting(this.isSwitched(), this.getType()).toString().toLowerCase(Locale.ROOT)
                );
            }
        }
    }
    
    @Override
    synchronized public Accessory setSwitched(boolean state)
    {
        this._setSwitched(state);
        this.updateTiles(false);

        if (this.network.getGUI() != null)
        {
            // Dirty workaround to update UI state
            this.network.getGUI().repaintSwitch(this.getAddress() + 1, this.getDecoderType());
            
            // Not necessary because we can update a single keyboard button at a time above
            // this.network.getGUI().repaintSwitches();
        }

        // A forgotten accessory counts only echoes after this command, which this monitor orders (OB-567)
        if (this.confirmAfterNextCommand) this.confirmAfterNextCommand = this.actuationConfirmed = false;

        // Before it goes out, as its echo may come at once
        if (this.getUnanswered() == 0) this.unanswered.set(0);
        if (this.unanswered.get() > 0 ? state != this.commanded : !this.isConfirmedAt(state))
        {
            if (this.unanswered.get() == 0) this.unansweredSince = System.nanoTime();
            this.unanswered.incrementAndGet();
        }
        this.commanded = state;

        this.network.exec(CS2Message.forUid(CS2Message.CMD_ACC_SWITCH, UID, this.switched ? 0 : 1, 1)); // position, then 1 for power on
                
        return this;
    }

    @Override
    synchronized public Accessory syncFromState()
    {
        return this.setSwitched(this.isSwitched());        
    }

    @Override
    public Accessory syncFromNetwork()
    {
        // Not supported by the protocol
        return this;
    }
    
    /**
     * Gets the raw accessory address
     */
    public int getAddress()
    {
        return this.address;
    }
    
    /**
     * Gets the accessory's UID
     */
    public int getUID()
    {
        return UID;
    }
    
    /**
     * Returns an accessory setting string for this accessory
     */
    @Override
    public String toAccessorySettingString()
    {
        // Add 1 because internal addresses start at 0
        return MarklinAccessory.toAccessorySettingString(this.getType(), this.getAddress() + 1, this.decoderType.toString(), this.isSwitched());
    }
    
    /**
     * Returns an accessory setting string for this accessory and a hypothetical setting
     */
    @Override
    public String toAccessorySettingString(boolean setting, String protocol)
    {
        return MarklinAccessory.toAccessorySettingString(this.getType(), this.getAddress() + 1, protocol, setting);
    }
        
    /**
     * Gets the decoder type
     */
    @Override
    public accessoryDecoderType getDecoderType()
    {
        return decoderType;
    }
    
    @Override
    public String toString()
    {        
        return super.toString() + "\n" +
            "UID: " + Conversion.intToHex(this.UID) + "\n" +
            "Address: " + Conversion.intToHex(this.address);
    }
    
    /**
     * Gets the standardized accessory name along with the protocol
     * DCC Signal 1: "Signal 1 DCC"
     * MM2 Signal 1: "Signal 1"
     */
    public static String getNameWithProtocol(int address, accessoryType type, accessoryDecoderType decoder)
    {
        return Accessory.accessoryTypeToPrettyString(type) + " " + Integer.toString(address) + 
                getProtocolStringForName(decoder.toString());
    }
    
    /**
     * Gets the standardized accessory name along with the protocol.
     *
     * Built from the LOGICAL address, which is one above the raw address this class stores - the
     * database is keyed on the logical one, so passing this.address produced a name one lower than
     * getName() and than anything getAccessoryByName could resolve.  Has no callers today; this is
     * corrected so the first one does not inherit an off-by-one.
     */
    public String getNameWithProtocol()
    {
        return getNameWithProtocol(this.address + 1, this.getType(), this.getDecoderType());
    }

    @Override
    public int hashCode()
    {
        int hash = 5;
        hash = 53 * hash + Objects.hashCode(this.decoderType);
        hash = 53 * hash + this.UID;
        hash = 53 * hash + this.address;
        return hash;
    }

    @Override
    public boolean equals(Object obj)
    {
        if (this == obj)
        {
            return true;
        }
        
        if (obj == null)
        {
            return false;
        }
        
        if (getClass() != obj.getClass())
        {
            return false;
        }
        
        final MarklinAccessory other = (MarklinAccessory) obj;
        if (this.UID != other.UID)
        {
            return false;
        }
        
        if (this.address != other.address)
        {
            return false;
        }
        
        return this.decoderType == other.decoderType;
    }
    
    @Override
    public int getThreeWaySwitchingDelay()
    {
        return MarklinAccessory.THREEWAY_DELAY_MS;
    }
}
