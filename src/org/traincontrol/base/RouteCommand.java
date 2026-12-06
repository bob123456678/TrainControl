package org.traincontrol.base;

import static org.traincontrol.base.RouteCommand.commandType.TYPE_ACCESSORY;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LIGHTS_ON;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_AUTONOMY_LIGHTS_ON;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_FUNCTION;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_FUNCTIONS_OFF;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LOCOMOTIVE;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_STOP;
import java.util.LinkedHashMap;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;
import static org.traincontrol.base.Locomotive.locDirection.DIR_BACKWARD;
import static org.traincontrol.base.Locomotive.locDirection.DIR_FORWARD;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_AUTO_LOCOMOTIVE;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_FEEDBACK;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_LOCOMOTIVE_DIRECTION;
import static org.traincontrol.base.RouteCommand.commandType.TYPE_ROUTE;
import org.traincontrol.util.I18n;
import org.traincontrol.util.Util;

/**
 * Individual route command
 * 
 * @author Adam
 */
public class RouteCommand implements java.io.Serializable
{    
    public static enum commandType {TYPE_ACCESSORY, TYPE_LOCOMOTIVE, TYPE_LOCOMOTIVE_DIRECTION, TYPE_FUNCTION, 
    TYPE_STOP, TYPE_AUTONOMY_LIGHTS_ON, TYPE_FUNCTIONS_OFF, TYPE_LIGHTS_ON, TYPE_FEEDBACK, TYPE_ROUTE,
    TYPE_AUTO_LOCOMOTIVE};

    public static final String LOC_AUTO_PREFIX = "autoloc";
    public static final String LOC_SPEED_PREFIX = "locspeed";
    public static final String LOC_FUNC_PREFIX = "locfunc";
    public static final String LOC_DIRECTION_PREFIX = "locdir";
    public static final String LOC_REVERSE = "reverse";
    public static final String FEEDBACK_PREFIX = "Feedback";
    
    public static final String COMMAND_ROUTE_PREFIX = "Route";
    public static final String COMMAND_EMERGENCY_STOP = "Emergency Stop";
    public static final String COMMAND_ALL_LIGHTS_ON_AUTONOMY_LOCOMOTIVES_ONLY = "All Lights On (Autonomy Locomotives Only)";
    public static final String COMMAND_ALL_LIGHTS_ON = "All Lights On";
    public static final String COMMAND_ALL_FUNCTIONS_OFF = "All Functions Off";
        
    public static final String KEY_NAME = "NAME";
    public static final String KEY_ADDRESS = "ADDRESS";
    public static final String KEY_FUNCTION = "FUNCTION";
    public static final String KEY_SETTING = "SETTING";
    public static final String KEY_SPEED = "SPEED";
    public static final String KEY_DELAY = "DELAY";
    public static final String KEY_PROTOCOL = "PROTOCOL";
    public static final String KEY_DIRECTION = "DIRECTION";
    public static final String KEY_ACCESSORY_TYPE = "ACCESSORY_TYPE";
    public static final String KEY_REVERSE = "REVERSE";

    // Settings
    
    // The type of command
    protected commandType type;
    
    // Arbitrary command configuration
    protected LinkedHashMap<String, String> commandConfig;
    
    // Track class version to avoid resetting state every time
    private static final long serialVersionUID = -9112930314120758839L;
        
    /**
     * Base constructor
     */
    private RouteCommand(commandType type)
    {
        this.commandConfig = new LinkedHashMap<>();
        this.type = type;
    }
    
    /**
     * Returns a full accessory command
     */
    public static RouteCommand RouteCommandAccessory(int address, Accessory.accessoryDecoderType protocol, boolean setting)
    {
        RouteCommand r = new RouteCommand(TYPE_ACCESSORY);
        
        r.commandConfig.put(KEY_ADDRESS, Integer.toString(address));
        r.commandConfig.put(KEY_SETTING, Boolean.toString(setting));
        r.commandConfig.put(KEY_PROTOCOL, protocol.toString());
                
        return r;
    }
    
    /**
     * Returns a full feedback command
     */
    public static RouteCommand RouteCommandFeedback(int address, boolean setting)
    {
        RouteCommand r = new RouteCommand(TYPE_FEEDBACK);
        
        r.commandConfig.put(KEY_ADDRESS, Integer.toString(address));
        r.commandConfig.put(KEY_SETTING, Boolean.toString(setting));
        
        return r;
    }
    
    /**
     * Returns a full route command
     */
    public static RouteCommand RouteCommandRoute(String name)
    {
        RouteCommand r = new RouteCommand(TYPE_ROUTE);
        
        r.commandConfig.put(KEY_NAME, name);
        
        return r;
    }
    
    /**
     * Returns a full function command
     */
    public static RouteCommand RouteCommandFunction(String name, int function, boolean setting)
    {
        RouteCommand r = new RouteCommand(TYPE_FUNCTION);
        
        r.commandConfig.put(KEY_NAME, name);
        r.commandConfig.put(KEY_FUNCTION, Integer.toString(function));
        r.commandConfig.put(KEY_SETTING, Boolean.toString(setting));
        
        return r;
    }
    
    /**
     * Returns a full locomotive speed command
     */
    public static RouteCommand RouteCommandLocomotiveSpeed(String name, int speed)
    {
        RouteCommand r = new RouteCommand(TYPE_LOCOMOTIVE);

        // Clamped here, where every door meets (fromLine, fromJSON, the CS3 import): execRoute passes the speed to
        // setSpeed, and _setSpeed DISCARDS an out-of-range value, so a speed of 150 re-transmitted the head's previous
        // speed while the members got min(150 x multiplier, 100), the engines of one consist pulling against each
        // other.  A negative is not clamped to zero: fromLine normalizes it to -1, which execRoute reads as an instant
        // stop.
        if (speed < 0) speed = -1;
        if (speed > 100) speed = 100;

        r.commandConfig.put(KEY_NAME, name);
        r.commandConfig.put(KEY_SPEED, Integer.toString(speed));
        
        return r;
    }
    
    /**
     * Returns a full locomotive direction command
     */
    public static RouteCommand RouteCommandLocomotiveDirection(String name, Locomotive.locDirection direction)
    {
        RouteCommand r = new RouteCommand(TYPE_LOCOMOTIVE_DIRECTION);
        
        r.commandConfig.put(KEY_NAME, name);
        r.commandConfig.put(KEY_DIRECTION, direction.toString());
        
        return r;
    }
    
    /**
     * Flips the direction the locomotive has when the step runs, which also stops it (FR-264).  Saved as a Forward
     * direction command marked REVERSE, so 3.1.2 still reads a database or route file with one, and runs it as Forward.
     */
    public static RouteCommand locomotiveReverse(String name)
    {
        RouteCommand r = RouteCommandLocomotiveDirection(name, DIR_FORWARD);
        r.commandConfig.put(KEY_REVERSE, Boolean.toString(true));
        return r;
    }

    /**
     * Returns a full auto locomotive command
     */
    public static RouteCommand RouteCommandAutoLocomotive(String name, int s88)
    {
        return RouteCommandAutoLocomotive(name, s88, true);
    }
    
    /**
     * A train at a sensor, or NOT at it (FR-141).  Only "not at" writes a SETTING, so every route saved before FR-141
     * goes on reading as "at" and equals a command built here as "at".
     *
     * @param name the locomotive
     * @param s88 the sensor's address
     * @param at true for the train standing at the sensor, false for it not standing there
     */
    public static RouteCommand RouteCommandAutoLocomotive(String name, int s88, boolean at)
    {
        RouteCommand r = new RouteCommand(TYPE_AUTO_LOCOMOTIVE);
        
        r.commandConfig.put(KEY_NAME, name);
        r.commandConfig.put(KEY_ADDRESS, Integer.toString(s88));
        
        if (!at) r.commandConfig.put(KEY_SETTING, Boolean.toString(false));
        
        return r;
    }
    
    /**
     * Returns a stop command
     */
    public static RouteCommand RouteCommandStop()
    {
        RouteCommand r = new RouteCommand(TYPE_STOP);
        
        return r;
    }
    
    public static RouteCommand RouteCommandAutonomyLightsOn()
    {
        RouteCommand r = new RouteCommand(TYPE_AUTONOMY_LIGHTS_ON);
        
        return r;
    }
    
    public static RouteCommand RouteCommandLightsOn()
    {
        RouteCommand r = new RouteCommand(TYPE_LIGHTS_ON);
        
        return r;
    }
    
    public static RouteCommand RouteCommandFunctionsOff()
    {
        RouteCommand r = new RouteCommand(TYPE_FUNCTIONS_OFF);
        
        return r;
    }
    
    public boolean isLightsOn()
    {
        return this.type == TYPE_LIGHTS_ON;
    }
    
    public boolean isAutonomyLightsOn()
    {
        return this.type == TYPE_AUTONOMY_LIGHTS_ON;
    }
    
    public boolean isFunctionsOff()
    {
        return this.type == TYPE_FUNCTIONS_OFF;
    }

    public boolean isStop()
    {
        return this.type == TYPE_STOP;
    }
    
    public boolean isRoute()
    {
        return this.type == TYPE_ROUTE;
    }
    
    public boolean isLocomotiveSpeed()
    {
        return this.type == TYPE_LOCOMOTIVE;
    }
    
    public boolean isLocomotiveDirection()
    {
        return this.type == TYPE_LOCOMOTIVE_DIRECTION && !Boolean.parseBoolean(this.commandConfig.get(KEY_REVERSE));
    }
    
    public boolean isLocomotiveReverse()
    {
        return this.type == TYPE_LOCOMOTIVE_DIRECTION && Boolean.parseBoolean(this.commandConfig.get(KEY_REVERSE));
    }

    public boolean isAutoLocomotive()
    {
        return this.type == TYPE_AUTO_LOCOMOTIVE;
    }
    
    public boolean isAccessory()
    {
        return this.type == TYPE_ACCESSORY;
    }
    
    public boolean isFunction()
    {
        return this.type == TYPE_FUNCTION;
    }
    
    public boolean isFeedback()
    {
        return this.type == TYPE_FEEDBACK;
    }
    
    public commandType getType()
    {
        return type;
    }
    
    public LinkedHashMap<String, String> getCommandConfig()
    {
        return commandConfig;
    }
    
    public String getName()
    {
        return this.commandConfig.get(KEY_NAME);
    }
    
    /**
     * Changes the stored name of the route command
     * Used primarily when renaming routes
     */
    public void setName(String name)
    {
        this.commandConfig.put(KEY_NAME, name);
    }
    
    public Accessory.accessoryDecoderType getProtocol()
    {
        return Accessory.determineAccessoryDecoderType(this.commandConfig.get(KEY_PROTOCOL));
    }
    
    public boolean getSetting()
    {
        return Boolean.parseBoolean(this.commandConfig.get(KEY_SETTING));
    }
    
    /**
     * Whether an auto locomotive condition asks for the train AT its sensor (true) or NOT at it (false) - FR-141.
     * A missing SETTING here is "at", unlike getSetting.
     */
    public boolean isAtSensor()
    {
        return !Boolean.toString(false).equalsIgnoreCase(this.commandConfig.get(KEY_SETTING));
    }
    
    /**
     * Returns whether this command carries an address.  Accessory, feedback and auto locomotive
     * commands do; speed, direction, function, route and the standalone commands do not.
     * Callers that iterate over a mixed route must check this before calling getAddress.
     */
    public boolean hasAddress()
    {
        return this.commandConfig.containsKey(KEY_ADDRESS);
    }

    /**
     * Returns this command's address.  Only valid when hasAddress() is true - other command types
     * have no address and this will throw.
     */
    public int getAddress()
    {
        return Integer.parseInt(this.commandConfig.get(KEY_ADDRESS));
    }
    
    public int getSpeed()
    {
        return Integer.parseInt(this.commandConfig.get(KEY_SPEED));
    }
    
    public Locomotive.locDirection getDirection()
    {
        return Locomotive.locDirection.valueOf(this.commandConfig.get(KEY_DIRECTION));
    }
    
    public String getAccessoryType()
    {
        return this.commandConfig.get(KEY_ACCESSORY_TYPE);
    }
    
    public int getDelay()
    {
        if (this.commandConfig.containsKey(KEY_DELAY))
        {
            return Integer.parseInt(this.commandConfig.get(KEY_DELAY));
        }
        
        return 0;
    }
    
    public int getFunction()
    {
        return Integer.parseInt(this.commandConfig.get(KEY_FUNCTION));
    }
    
    @Override
    public boolean equals(Object o)
    {
        // If the object is compared with itself then return true 
        if (o == this)
        {
            return true;
        }
 
        if (!(o instanceof RouteCommand))
        {
            return false;
        }
         
        // typecast o to RouteCommand so that we can compare data members
        RouteCommand rc = (RouteCommand) o;
        
        return this.type == rc.getType() && this.commandConfig.equals(rc.getCommandConfig());
    }

    @Override
    public int hashCode()
    {
        int hash = 7;
        hash = 37 * hash + Objects.hashCode(this.type);
        hash = 37 * hash + Objects.hashCode(this.commandConfig);
        return hash;
    }
    
    public void setDelay(int delay)
    {
        // "No delay" is the ABSENCE of the key, canonically.  Storing DELAY=0 created a second
        // representation that compared unequal to the first: the line round trip drops a zero delay
        // (toLine only emits positive ones), so a command built with setDelay(0) stopped equalling
        // its own toLine/fromLine round trip - a 1-in-2000 flake in the randomized route tests, and
        // a real asymmetry for anything comparing commands.
        if (delay <= 0)
        {
            this.commandConfig.remove(KEY_DELAY);
        }
        else
        {
            this.commandConfig.put(KEY_DELAY, Integer.toString(delay));
        }
    }
    
    @Override
    public String toString()
    {
        String typeString = "undefined";
        
        if (this.isAccessory())
        {
            typeString = "Accessory";
        }
        else if (this.isFunction())
        {
            typeString = "Function";
        }
        else if (this.isLocomotiveSpeed())
        {
            typeString = "Locomotive Speed";
        }
        else if (this.type == TYPE_LOCOMOTIVE_DIRECTION)
        {
            typeString = this.isLocomotiveReverse() ? "Locomotive Stop & Reverse Direction" : "Locomotive Direction";
        }
        else if (this.isFeedback())
        {
            typeString = "Feedback";
        }
        else if (this.isRoute())
        {
            typeString = COMMAND_ROUTE_PREFIX;
        }
        else if (this.isStop())
        {
            return COMMAND_EMERGENCY_STOP;
        }
        else if (this.isAutonomyLightsOn())
        {
            return COMMAND_ALL_LIGHTS_ON_AUTONOMY_LOCOMOTIVES_ONLY;
        }
        else if (this.isLightsOn())
        {
            return COMMAND_ALL_LIGHTS_ON;
        }
        else if (this.isFunctionsOff())
        {
            return COMMAND_ALL_FUNCTIONS_OFF;
        }
        else if (this.isAutoLocomotive())
        {
            return LOC_AUTO_PREFIX;
        }
        
        return typeString + ": " + this.commandConfig.toString();
    }
    
    public JSONObject toJSON() throws IllegalArgumentException, IllegalAccessException, NoSuchFieldException
    {		
        JSONObject jsonObj = Util.orderedJSON();
        
        jsonObj.put("type", this.getType().toString());

        JSONObject configObj = Util.orderedJSON();
        
        for (Entry<String, String> e: this.getCommandConfig().entrySet())
        {
            configObj.put(e.getKey(), e.getValue());
        }
            
        jsonObj.put("state", configObj);
  
        return jsonObj;
    }
    
    public static RouteCommand fromJSON(JSONObject jsonObject) throws IllegalArgumentException
    {
        RouteCommand.commandType type = RouteCommand.commandType.valueOf(jsonObject.getString("type"));
        RouteCommand routeCommand;

        switch (type)
        {
            case TYPE_ACCESSORY:
                int address = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_ADDRESS));
                boolean setting = Boolean.parseBoolean(jsonObject.getJSONObject("state").getString(KEY_SETTING));
                String protocol = jsonObject.getJSONObject("state").optString(KEY_PROTOCOL, "");
                routeCommand = RouteCommand.RouteCommandAccessory(address, Accessory.determineAccessoryDecoderType(protocol), setting);
                break;
                
            case TYPE_FEEDBACK:
                int fAddress = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_ADDRESS));
                boolean fSetting = Boolean.parseBoolean(jsonObject.getJSONObject("state").getString(KEY_SETTING));
                routeCommand = RouteCommand.RouteCommandFeedback(fAddress, fSetting);
                break;

            case TYPE_FUNCTION:
                String name = jsonObject.getJSONObject("state").getString(KEY_NAME);
                int function = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_FUNCTION));
                boolean functionSetting = Boolean.parseBoolean(jsonObject.getJSONObject("state").getString(KEY_SETTING));
                routeCommand = RouteCommand.RouteCommandFunction(name, function, functionSetting);
                break;

            case TYPE_LOCOMOTIVE:
                String locoName = jsonObject.getJSONObject("state").getString(KEY_NAME);
                int speed = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_SPEED));
                routeCommand = RouteCommand.RouteCommandLocomotiveSpeed(locoName, speed);
                break;
                
            case TYPE_LOCOMOTIVE_DIRECTION:
                String locoDirectionName = jsonObject.getJSONObject("state").getString(KEY_NAME);
                if (jsonObject.getJSONObject("state").optBoolean(KEY_REVERSE))
                {
                    routeCommand = RouteCommand.locomotiveReverse(locoDirectionName);
                    break;
                }
                
                // Fix error here so this is read correctly
                Locomotive.locDirection direction = Locomotive.locDirection.valueOf(jsonObject.getJSONObject("state").getString(KEY_DIRECTION)); 
                routeCommand = RouteCommand.RouteCommandLocomotiveDirection(locoDirectionName, direction);
                break;

            case TYPE_STOP:
                routeCommand = RouteCommand.RouteCommandStop();
                break;
                
            case TYPE_LIGHTS_ON:
                routeCommand = RouteCommand.RouteCommandLightsOn();
                break;
                
            case TYPE_AUTONOMY_LIGHTS_ON:
                routeCommand = RouteCommand.RouteCommandAutonomyLightsOn();
                break;
                
            case TYPE_FUNCTIONS_OFF:
                routeCommand = RouteCommand.RouteCommandFunctionsOff();
                break;
                
            case TYPE_ROUTE:
                String rName = jsonObject.getJSONObject("state").getString(KEY_NAME);
                routeCommand = RouteCommand.RouteCommandRoute(rName);
                break;
                
            case TYPE_AUTO_LOCOMOTIVE:
                String locName = jsonObject.getJSONObject("state").getString(KEY_NAME);
                int s88Addr = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_ADDRESS));

                // No SETTING is "at", which is every route saved before FR-141
                boolean atSensor = !Boolean.toString(false).equalsIgnoreCase(
                    jsonObject.getJSONObject("state").optString(KEY_SETTING, Boolean.toString(true)));
                routeCommand = RouteCommand.RouteCommandAutoLocomotive(locName, s88Addr, atSensor);
                break;

            default:
                throw new IllegalArgumentException("Invalid command type in route command JSON.");
        }
        
        // Adding delay if present
        if (jsonObject.getJSONObject("state").has(KEY_DELAY) && !jsonObject.getJSONObject("state").getString(KEY_DELAY).isEmpty())
        {
            int delay = Integer.parseInt(jsonObject.getJSONObject("state").getString(KEY_DELAY));
            routeCommand.setDelay(delay);
        }

        return routeCommand;
    }
    
    /**
     * Whether a locomotive name can survive this class's text format: a command is written as "prefix,name,value" and
     * read back by splitting on commas, so a name carrying one comes back as a different locomotive; that is all this
     * refuses.  Brackets are allowed ("bracketed loc names should just be allowed"), since conditions are not stored
     * as text.  The rule lives next to the format because several doors must agree: the route editor and the two
     * rename dialogs ask, and Add Locomotive; the Central Station sync does not.  A null name is reported usable.
     *
     * @return false when a route could not store this name
     */
    public static boolean isNameUsable(String name)
    {
        if (name == null) return true;

        return !name.contains(",");
    }

    /**
     * Returns a simple string representation of this command
     * @param linkedAccessory the accessory object linked to this command's address - so that we can pretty print the accessory type
     */
    public String toLine(Accessory linkedAccessory)
    {
        if (this.isFeedback())
        {
            // Newline, like every other branch.  Without it MarklinRoute.toCSV - which concatenates
            // toLine output with no separator - glued a feedback command to the one after it, and the
            // merged line still parsed: fromLine read the address from the first field and evaluated
            // the state as "1".equals("1locspeed"), so no error was raised and the following command
            // was silently dropped from the route on the next save.
            //
            // Conditions are unaffected: NodeExpression.toTextRepresentation collapses repeated
            // newlines and trims, so it absorbs this one.
            return RouteCommand.FEEDBACK_PREFIX + " " + Integer.toString(this.getAddress()) + "," + (this.getSetting() ? "1" : "0") + "\n";
        }
        else if (this.isRoute())
        {
            return RouteCommand.COMMAND_ROUTE_PREFIX + " " + this.getName() + "\n";
        }
        else if (this.isAccessory())
        {
            String delayString = (this.getDelay() > 0 ? "," + this.getDelay() : "") + "\n";
            
            if (linkedAccessory != null)
            {
                return linkedAccessory.toAccessorySettingString(this.getSetting(), this.getProtocol().toString()) + delayString;
            }
            else
            {
                String protocol = "";
                
                if (this.getProtocol() != null && this.getProtocol() != Accessory.DEFAULT_IMPLICIT_PROTOCOL)
                {
                    protocol = " " + this.getProtocol().toString();
                }
                
                return Integer.toString(this.getAddress()) + protocol + "," + (this.getSetting() ? "1" : "0") + delayString;
            }
        }
        else if (this.isStop() || this.isFunctionsOff() || this.isLightsOn() || this.isAutonomyLightsOn())
        {
            return this.toString() + "\n";
        }
        else if (this.isLocomotiveDirection() || this.isLocomotiveReverse())
        {
            String way = this.isLocomotiveReverse() ? LOC_REVERSE : (this.getDirection() == DIR_FORWARD ? "forward" : "backward");
            return LOC_DIRECTION_PREFIX + "," + this.getName() + "," + way + (this.getDelay() > 0 ? "," + this.getDelay() : "") + "\n";
        }
        else if (this.isLocomotiveSpeed())
        {
            return LOC_SPEED_PREFIX + "," + this.getName() + "," + this.getSpeed() + (this.getDelay() > 0 ? "," + this.getDelay() : "") + "\n";
        }
        else if (this.isFunction())
        {
            return LOC_FUNC_PREFIX + "," + this.getName() + "," + this.getFunction() + "," + (this.getSetting() ? "1" : "0") + (this.getDelay() > 0 ? "," + this.getDelay() : "") + "\n";
        }
        else if (this.isAutoLocomotive())
        {
            // A fourth field only for "not at" (FR-141), so a line written before it is written the same way again
            return LOC_AUTO_PREFIX + "," + this.getName() + "," + this.getAddress() + (this.isAtSensor() ? "" : ",0") + "\n";
        }
        
        return "invalid command";
    }
    
    /**
     * Converts a route command integer (1 or 0) to boolean, throws an error otherwise
     * @throws Exception 
     */
    private static boolean intToAccessorySwitched(int setting) throws Exception
    {
        if (setting != 1 && setting != 0)
        {
            throw new Exception(
                I18n.f("acc.invalidAccessorySettingValue", setting)
            );
        }
        
        return setting == 1;
    }
    
    /**
     * Parses a simple string representation of the route (equivalent to Route.toCSV).
     *
     * Any malformed line is reported as a checked Exception carrying the friendly error.invalidLine message, which is
     * what callers (the route editor, the autonomy edge parser and NodeExpression.parseLine) expect and display.  The
     * unchecked ArrayIndexOutOfBounds/NumberFormatException that splitting and parsing user text can raise are
     * converted here, which covers every branch including any added later.
     *
     * @throws java.lang.Exception
     */
    public static RouteCommand fromLine(String line, boolean extractAccessoryType) throws Exception
    {
        try
        {
            return parseLine(line, extractAccessoryType);
        }
        catch (RuntimeException e)
        {
            // Only unchecked exceptions are converted.  The friendly messages parseLine raises itself
            // are checked, so they pass straight through with their own wording intact.
            throw new Exception(
                I18n.f("error.invalidLine", line == null ? "" : line.trim())
            );
        }
    }

    /**
     * The parser proper.  Callers go through fromLine, which turns a malformed line into a readable
     * error rather than an unchecked exception.
     * @throws java.lang.Exception
     */
    private static RouteCommand parseLine(String line, boolean extractAccessoryType) throws Exception
    {
        line = line.trim();
        String lower = line.toLowerCase(java.util.Locale.ROOT);

        // Case does not decide whether a command is a command.  Forgiving cannot break a file this program wrote, since
        // the exporter emits the canonical casing.
        if (COMMAND_EMERGENCY_STOP.equalsIgnoreCase(line))
        {
            return RouteCommand.RouteCommandStop();
        }
        else if (COMMAND_ALL_LIGHTS_ON.equalsIgnoreCase(line))
        {
            return RouteCommand.RouteCommandLightsOn();
        }
        else if (COMMAND_ALL_LIGHTS_ON_AUTONOMY_LOCOMOTIVES_ONLY.equalsIgnoreCase(line))
        {
            return RouteCommand.RouteCommandAutonomyLightsOn();
        }
        else if (COMMAND_ALL_FUNCTIONS_OFF.equalsIgnoreCase(line))
        {
            return RouteCommand.RouteCommandFunctionsOff();
        }
        else if (line.toLowerCase().startsWith((COMMAND_ROUTE_PREFIX).toLowerCase()))
        {
            String routeName = line.substring(COMMAND_ROUTE_PREFIX.length()).trim();
            
            if ("".equals(routeName))
            {
                throw new Exception(
                    I18n.f("route.errorCommandMissingRouteName", line)
                );
            }
            
            return RouteCommand.RouteCommandRoute(routeName);
        }
        else if (line.toLowerCase(java.util.Locale.ROOT).startsWith((LOC_DIRECTION_PREFIX + ",").toLowerCase())) 
        {
            String[] parts = line.split(",");

            String name = parts[1].trim();
            String directionStr = parts[2].trim();

            // Only the two real directions and "reverse" parse; anything else (a typo, "forwards") gets the friendly
            // invalid-line error rather than silently reversing the locomotive.
            RouteCommand rc;
            if ("forward".equals(directionStr.toLowerCase()))
            {
                rc = RouteCommand.RouteCommandLocomotiveDirection(name, DIR_FORWARD);
            }
            else if ("backward".equals(directionStr.toLowerCase()))
            {
                rc = RouteCommand.RouteCommandLocomotiveDirection(name, DIR_BACKWARD);
            }
            else if (LOC_REVERSE.equals(directionStr.toLowerCase()))
            {
                rc = RouteCommand.locomotiveReverse(name);
            }
            else
            {
                throw new Exception(
                    I18n.f("error.invalidLine", line.trim())
                );
            }

            if (parts.length > 3)
            {
                rc.setDelay(Math.abs(Integer.parseInt(parts[3].trim())));
            }

            return rc;
        }
        else if (lower.startsWith(LOC_SPEED_PREFIX + ","))
        {
            String name = line.split(",")[1].trim();
            int speed = Integer.parseInt(line.split(",")[2].trim());
            
            // Validate speed, negative means instant stop
            if (speed < 0) speed = -1;
            if (speed > 100) speed = 100;

            RouteCommand rc = RouteCommand.RouteCommandLocomotiveSpeed(name, speed);

            if (line.split(",").length > 3)
            {
                rc.setDelay(Math.abs(Integer.parseInt(line.split(",")[3].trim())));     
            }

            return rc;
        }
        else if (lower.startsWith(LOC_FUNC_PREFIX + ","))
        {
            String name = line.split(",")[1].trim();
            int fno = Math.abs(Integer.parseInt(line.split(",")[2].trim()));
            boolean state = line.split(",")[3].trim().equals("1");

            RouteCommand rc = RouteCommand.RouteCommandFunction(name, fno, state);

            if (line.split(",").length > 4)
            {
                rc.setDelay(Math.abs(Integer.parseInt(line.split(",")[4].trim())));     
            }

            return rc;
        }
        else if (lower.startsWith(LOC_AUTO_PREFIX + ","))
        {
            String[] parts = line.split(",");

            String name = parts[1].trim();
            int s88 = Math.abs(Integer.parseInt(parts[2].trim()));

            // AT (1) OR NOT AT (0), FR-141.  Without the field it is at, which is every line written before it; anything
            // else is refused rather than guessed, since a guess is a condition turned into its opposite
            boolean at = true;

            if (parts.length > 3)
            {
                String said = parts[3].trim();

                if ("0".equals(said))
                {
                    at = false;
                }
                else if (!"1".equals(said))
                {
                    throw new Exception(
                        I18n.f("error.invalidLine", line.trim())
                    );
                }
            }

            RouteCommand rc = RouteCommand.RouteCommandAutoLocomotive(name, s88, at);

            return rc;
        }
        else if (line.toLowerCase().startsWith(FEEDBACK_PREFIX.toLowerCase()))
        {
            String originalLine = line;
            
            line = line.toLowerCase().replace(FEEDBACK_PREFIX.toLowerCase(), "").trim();
            
            try
            {
                int address = Math.abs(Integer.parseInt(line.split(",")[0].trim()));
                // Trimmed like every other state token in this parser, so "Feedback 3, 1" does not parse as CLEAR.
                boolean state = "1".equals(line.split(",")[1].trim());
                
                return RouteCommand.RouteCommandFeedback(address, state);
            }
            catch (Exception e2)
            {
                throw new Exception(
                    I18n.f("error.invalidLine", originalLine)
                );
            }
        }
        else if (line.length() > 0)
        {
            // Filter text - pretend it's just numbers
            String originalLine = line;
            
            // Input here could be any of: 
            // switch 1,1 
            // switch 1,turn
            // switch 1 dcc,turn,200
            // 1,1
            // 1,turn
            
            line = line.trim();
            
            // Switch 1 dcc
            // Switch 1
            // 1 dcc
            // 1
            String regex = "^([A-Za-z]*)\\s*([0-9]+)\\s*([A-Za-z0-9]*)$";

            // Compile the pattern
            Pattern pattern = Pattern.compile(regex);
            Matcher matcher = pattern.matcher(line.split(",")[0].trim());
            
            String accessoryTypePrefix = "";
            String accessoryAddress = "";
            String accessoryProtocol = "";

            // Check if the input matches the pattern
            if (matcher.matches())
            {
                // Extract and print the capturing groups
                accessoryTypePrefix = matcher.group(1); // First capturing group
                accessoryAddress = matcher.group(2); // Second capturing group
                accessoryProtocol = matcher.group(3); // Third capturing group
            }
            
            // Not needed because this info gets discarded
            // line = line.replace(Accessory.accessoryTypeToPrettyString(Accessory.accessoryType.SWITCH), "");

            int address = Math.abs(Integer.parseInt(accessoryAddress));
            
            // Validate & default protocol
            Accessory.accessoryDecoderType decoderType = Accessory.determineAccessoryDecoderType(accessoryProtocol);
                        
            boolean state;
            
            // If parsing the string fails, treat it as a number
            try
            {
                state = intToAccessorySwitched(Integer.parseInt(line.split(",")[1].trim()));
            }
            catch (NumberFormatException e)
            {
                try
                {
                    state = Accessory.stringAccessorySettingToSetting(line.split(",")[1].trim());
                }
                catch (Exception e2)
                {
                    throw new Exception(
                        I18n.f("error.invalidLine", originalLine)
                    );
                }
            }
            
            RouteCommand rc = RouteCommand.RouteCommandAccessory(address, decoderType, state);

            if (line.split(",").length > 2)
            {
                rc.setDelay(Math.abs(Integer.parseInt(line.split(",")[2].trim())));     
            }

            if (extractAccessoryType)
            {
                rc.getCommandConfig().put(KEY_ACCESSORY_TYPE, accessoryTypePrefix);
            }
            
            return rc;
        }
        
        return null;
    }
    
    /**
     * Returns whether this RouteCommand can be a condition, rather than a directly executed command
     */
    public boolean isConditionCommand()
    {
        return this.isAccessory() || this.isFeedback() || this.isAutoLocomotive();
    }
}
