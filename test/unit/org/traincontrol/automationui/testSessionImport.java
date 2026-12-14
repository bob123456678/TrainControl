package org.traincontrol.automationui;

import org.json.JSONArray;
import org.json.JSONObject;
import org.testng.annotations.Test;
import org.traincontrol.automationui.SessionImport.ImportFormat;
import static org.testng.Assert.*;

/**
 * `SessionImport`'s rules on their own (FR-343).  The imports themselves are claimed in
 * `core.testALegacyImportBringsWhatItCanAndSaysWhatItLeaves` and `regression.testTheImportDoorReadsAnOldFile`.
 */
public class testSessionImport
{
    /**
     * Each kind of file is told apart by its shape; a configuration with its points gone is still one.
     *
     * MUTATION: in `detectImportFormat`, drop the "globals" rule, and this fails.
     */
    @Test
    public void testEachKindOfFileIsToldApart() throws Exception
    {
        assertEquals(SessionImport.detectImportFormat(new JSONObject().put("configuration", new JSONObject())),
            ImportFormat.BUNDLE);
        assertEquals(SessionImport.detectImportFormat(new JSONObject().put("points", new JSONArray())),
            ImportFormat.LEGACY_GRAPH);
        assertEquals(SessionImport.detectImportFormat(new JSONObject().put("points", new JSONObject())),
            ImportFormat.CONFIGURATION);
        assertEquals(SessionImport.detectImportFormat(new JSONObject().put("globals", new JSONObject())),
            ImportFormat.CONFIGURATION);
        assertEquals(SessionImport.detectImportFormat(new JSONObject().put("name", "x")), ImportFormat.UNKNOWN);
        assertEquals(SessionImport.detectImportFormat(null), ImportFormat.UNKNOWN);
    }

    /**
     * A signal's address is read from "Signal 116", with a protocol after it, and nothing else.
     *
     * MUTATION: in `legacySignalAddress`, drop the space after "Signal", and this fails.
     */
    @Test
    public void testOnlyASignalGivesAnAddress() throws Exception
    {
        assertEquals(SessionImport.legacySignalAddress(" Signal 116 DCC "), Integer.valueOf(116));
        assertNull(SessionImport.legacySignalAddress("Signalbox 116"));
        assertNull(SessionImport.legacySignalAddress("Signal +116"));
        assertNull(SessionImport.legacySignalAddress("Switch 5"));
        assertNull(SessionImport.legacySignalAddress(null));
    }

    /**
     * An import keeps the configuration already chosen; only with none chosen is the imported one loaded.
     *
     * MUTATION: in `configurationToLoadAfterImport`, prefer the imported name, and this fails.
     */
    @Test
    public void testAnImportKeepsTheChosenConfiguration() throws Exception
    {
        assertEquals(SessionImport.configurationToLoadAfterImport("Yard", "Adam 1"), "Yard");
        assertEquals(SessionImport.configurationToLoadAfterImport(" ", " Adam 1 "), "Adam 1");
        assertNull(SessionImport.configurationToLoadAfterImport(null, " "));
    }
}
