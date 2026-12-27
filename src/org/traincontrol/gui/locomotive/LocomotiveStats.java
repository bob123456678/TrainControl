package org.traincontrol.gui.locomotive;

import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.RowFilter;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import org.traincontrol.base.Locomotive;
import org.traincontrol.util.Preference;
import org.traincontrol.gui.widgets.QuickFileChooser;
import org.traincontrol.util.Conversion;
import org.traincontrol.util.I18n;
import org.traincontrol.gui.util.UiStyle;
import javax.swing.JComponent;

/**
 *
 */
public class LocomotiveStats extends javax.swing.JPanel
{
    UsageChart.Main tcui;
    
    /**
     * Creates new form LocomotiveStats
     */
    public LocomotiveStats(UsageChart.Main tcui)
    {
        initComponents();
        this.tcui = tcui;
        
        statsTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        UiStyle.plain((JComponent) statsTable.getDefaultRenderer(Object.class));
        
        refresh();
    }
    
    /**
     * Long wrapper to correctly sort timestamps in the table
     */
    private class TimestampString implements Comparable<TimestampString>
    {
        private final Long value;

        public TimestampString(Long value)
        {
            this.value = value;
        }

        public Long getValue()
        {
            return value;
        }

        @Override
        public String toString()
        {
            return Conversion.convertSecondsToHMmSs(value);
        }

        @Override
        public int compareTo(TimestampString other)
        {
            return this.value.compareTo(other.getValue());
        }
    }

    public final void refresh()
    {
        javax.swing.SwingUtilities.invokeLater(() ->
        {
            try
            {
                // Aggregate stats
                Long todaysTotalRuntime = 0L;
                int todaysLocsRun = 0;
                Long totalRuntime = 0L;
                int totalLocsRun = 0;

                String col[] = {
                    I18n.t("stats.ui.columnLocomotive"),
                    I18n.t("stats.ui.columnOverallRuntime"),
                    I18n.t("stats.ui.columnTodaysRuntime"),
                    I18n.t("stats.ui.columnLastRun"),
                    I18n.t("stats.ui.columnFirstRun"),
                    I18n.t("stats.ui.columnDaysRun")
                };

                // Ensure correct sorting
                DefaultTableModel tableModel = new DefaultTableModel(col, 0)
                {
                    @Override
                    public Class getColumnClass(int column)
                    {
                        switch (column)
                        {
                            case 1:
                                return TimestampString.class;
                            case 2:
                                return TimestampString.class;
                            case 5:
                                return Integer.class;
                            default:
                                return String.class;
                        }
                    }

                    // Disable editing
                    @Override
                    public boolean isCellEditable(int row, int column)
                    {  
                        return false;  
                    }
                };

                List<Locomotive> sortedLocs = new ArrayList();

                for (Locomotive l : tcui.getModel().getLocomotives())
                {
                    sortedLocs.add(l);
                }

                if (!sortedLocs.isEmpty())
                {               
                    sortedLocs.sort((Locomotive l1, Locomotive l2) -> Long.valueOf(l2.getTotalRuntime()).compareTo(l1.getTotalRuntime()));
                }

                for (Locomotive l : sortedLocs)
                {        
                    boolean isMultiUnit = l.getDecoderType() == Locomotive.decoderType.MULTI_UNIT ||
                            l.hasLinkedLocomotives();
                    
                    Object[] data = {l.getName() + (isMultiUnit ? " (" + I18n.t("loc.multiUnit") + ")" : ""),
                        new TimestampString(l.getTotalRuntime()), new TimestampString(l.getRuntimeToday()), 
                        l.getOperatingDate(true), l.getOperatingDate(false), l.getNumDaysRun()};

                    tableModel.addRow(data);

                    // Populate stats
                    
                    // Skip multi-units because they will always pass through to another locomotive
                    if (!isMultiUnit)
                    {
                        todaysTotalRuntime += l.getRuntimeToday();
                        if (l.getRuntimeToday() > 0) todaysLocsRun +=1;
                    }
                    
                    if (!isMultiUnit)
                    {
                        totalRuntime += l.getTotalRuntime();
                        if (l.getTotalRuntime() > 0) totalLocsRun +=1;
                    }
                }

                this.todaysRuntimeVal.setText(
                    Conversion.convertSecondsToHMmSs(todaysTotalRuntime)
                );
                this.locCountVal.setText(Integer.toString(todaysLocsRun));
                this.locomotivesLabel.setText(
                    todaysLocsRun == 1
                        ? I18n.t("stats.ui.labelLocomotiveSingular")
                        : I18n.t("stats.ui.labelLocomotivePlural")
                );

                this.cumulativeRuntimeVal.setText(
                    Conversion.convertSecondsToHMmSs(totalRuntime)
                );
                this.locCountCumulativeVal.setText(Integer.toString(totalLocsRun));
                this.locomotivesCumulativeLabel.setText(
                    totalLocsRun == 1
                        ? I18n.t("stats.ui.labelLocomotiveSingular")
                        : I18n.t("stats.ui.labelLocomotivePlural")
                );

                this.statsTable.setModel(tableModel);
                this.statsTable.setAutoCreateRowSorter(true);
                filterTable();
                
                // Widen locomotive name column
                TableColumn locCol = statsTable.getColumnModel().getColumn(0);
                locCol.setPreferredWidth(145);
                // No column narrower than its heading in the font in use: without Segoe UI, Linux cut two (FR-279)
                for (int i = 0; i < statsTable.getColumnCount(); i++)
                {
                    TableColumn column = statsTable.getColumnModel().getColumn(i);
                    column.setMinWidth(statsTable.getTableHeader().getDefaultRenderer().getTableCellRendererComponent(
                        statsTable, column.getHeaderValue(), false, false, -1, i).getPreferredSize().width);
                }
            }
            catch (Exception e)
            {
                this.tcui.getModel().logf("stats.ui.errorRenderingLocomotiveStatsPage");  
                
                if (this.tcui.getModel().isDebug())
                {
                    this.tcui.getModel().log(e);
                }
            }
        });
    }
    
    private void filterTable()
    {
        String text = this.filterField.getText();
        
        if (text.trim().length() == 0)
        {
            ((TableRowSorter<TableModel>) statsTable.getRowSorter()).setRowFilter(null);
        }
        else
        {
            // Quoted: what is typed is text to find, so a ( or . in a name is that character, not a pattern (OB-385)
            ((TableRowSorter<TableModel>) statsTable.getRowSorter()).setRowFilter(
                RowFilter.regexFilter("(?i)" + java.util.regex.Pattern.quote(text)));
        }
    }
    
    /**
     * This method is called from within the constructor to initialize the form.
     * WARNING: Do NOT modify this code. The content of this method is always
     * regenerated by the Form Editor.
     */
    @SuppressWarnings("unchecked")
    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents() {

        jScrollPane1 = new javax.swing.JScrollPane();
        statsTable = new javax.swing.JTable();
        exportData = new javax.swing.JButton();
        refresh = new javax.swing.JButton();
        filterLabel = new javax.swing.JLabel();
        filterField = new javax.swing.JTextField();
        todaysRuntimeVal = new javax.swing.JLabel();
        todaysRuntimeLabel = new javax.swing.JLabel();
        cumulativeRuntimeLabel = new javax.swing.JLabel();
        cumulativeRuntimeVal = new javax.swing.JLabel();
        byLabel = new javax.swing.JLabel();
        locCountVal = new javax.swing.JLabel();
        locomotivesLabel = new javax.swing.JLabel();
        byLabel1 = new javax.swing.JLabel();
        locCountCumulativeVal = new javax.swing.JLabel();
        locomotivesCumulativeLabel = new javax.swing.JLabel();
        jSeparator1 = new javax.swing.JSeparator();
        viewUsageGraph = new javax.swing.JButton();

        setBackground(new java.awt.Color(255, 255, 255));
        setPreferredSize(new java.awt.Dimension(806, 605));
        addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent evt) {
                formMouseClicked(evt);
            }
        });

        statsTable.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        statsTable.setModel(new javax.swing.table.DefaultTableModel(
            new Object [][] {
                {null, null, null, null},
                {null, null, null, null},
                {null, null, null, null},
                {null, null, null, null}
            },
            new String [] {
                "Title 1", "Title 2", "Title 3", "Title 4"
            }
        ));
        jScrollPane1.setViewportView(statsTable);

        exportData.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        java.util.ResourceBundle bundle = java.util.ResourceBundle.getBundle("org/traincontrol/resources/messages"); // NOI18N
        exportData.setText(bundle.getString("stats.ui.exportRawData")); // NOI18N
        exportData.setFocusable(false);
        exportData.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                exportDataActionPerformed(evt);
            }
        });

        refresh.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        refresh.setText(bundle.getString("ui.refresh")); // NOI18N
        refresh.setFocusable(false);
        refresh.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                refreshActionPerformed(evt);
            }
        });

        filterLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        filterLabel.setForeground(new java.awt.Color(0, 0, 115));
        filterLabel.setText(bundle.getString("loc.ui.filterList")); // NOI18N

        filterField.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        filterField.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyReleased(java.awt.event.KeyEvent evt) {
                filterFieldKeyReleased(evt);
            }
            public void keyTyped(java.awt.event.KeyEvent evt) {
                filterFieldKeyTyped(evt);
            }
        });

        todaysRuntimeVal.setFont(new java.awt.Font("Segoe UI", 1, 14)); // NOI18N
        todaysRuntimeVal.setText("jLabel2");

        todaysRuntimeLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        todaysRuntimeLabel.setForeground(new java.awt.Color(0, 0, 115));
        todaysRuntimeLabel.setText(bundle.getString("stats.ui.todaysRuntime")); // NOI18N

        cumulativeRuntimeLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        cumulativeRuntimeLabel.setForeground(new java.awt.Color(0, 0, 115));
        cumulativeRuntimeLabel.setText(bundle.getString("stats.ui.cumulativeRuntime")); // NOI18N

        cumulativeRuntimeVal.setFont(new java.awt.Font("Segoe UI", 1, 14)); // NOI18N
        cumulativeRuntimeVal.setText("jLabel5");

        byLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        byLabel.setForeground(new java.awt.Color(0, 0, 115));
        byLabel.setText(bundle.getString("ui.by")); // NOI18N

        locCountVal.setFont(new java.awt.Font("Segoe UI", 1, 14)); // NOI18N
        locCountVal.setText("jLabel2");

        locomotivesLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        locomotivesLabel.setForeground(new java.awt.Color(0, 0, 115));
        locomotivesLabel.setText(bundle.getString("loc.locomotives")); // NOI18N

        byLabel1.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        byLabel1.setForeground(new java.awt.Color(0, 0, 115));
        byLabel1.setText(bundle.getString("ui.by")); // NOI18N

        locCountCumulativeVal.setFont(new java.awt.Font("Segoe UI", 1, 14)); // NOI18N
        locCountCumulativeVal.setText("jLabel2");

        locomotivesCumulativeLabel.setFont(new java.awt.Font("Segoe UI", 0, 14)); // NOI18N
        locomotivesCumulativeLabel.setForeground(new java.awt.Color(0, 0, 115));
        locomotivesCumulativeLabel.setText(bundle.getString("loc.locomotives")); // NOI18N

        viewUsageGraph.setFont(new java.awt.Font("Segoe UI", 1, 12)); // NOI18N
        viewUsageGraph.setText(bundle.getString("stats.ui.usageGraph30Day")); // NOI18N
        viewUsageGraph.setFocusable(false);
        viewUsageGraph.addActionListener(new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent evt) {
                viewUsageGraphActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(this);
        this.setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                    .addComponent(jSeparator1)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(filterLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(filterField, javax.swing.GroupLayout.PREFERRED_SIZE, 220, javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, 127, Short.MAX_VALUE)
                        .addComponent(viewUsageGraph)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(exportData)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(refresh))
                    .addComponent(jScrollPane1)
                    .addGroup(layout.createSequentialGroup()
                        .addComponent(todaysRuntimeLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(todaysRuntimeVal)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(byLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(locCountVal)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(locomotivesLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED, javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                        .addComponent(cumulativeRuntimeLabel)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(cumulativeRuntimeVal)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(byLabel1)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(locCountCumulativeVal)
                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                        .addComponent(locomotivesCumulativeLabel)))
                .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
            .addGroup(layout.createSequentialGroup()
                .addContainerGap()
                .addComponent(jScrollPane1, javax.swing.GroupLayout.DEFAULT_SIZE, 523, Short.MAX_VALUE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(todaysRuntimeLabel)
                    .addComponent(todaysRuntimeVal)
                    .addComponent(byLabel)
                    .addComponent(locCountVal)
                    .addComponent(locomotivesLabel)
                    .addComponent(cumulativeRuntimeLabel)
                    .addComponent(cumulativeRuntimeVal)
                    .addComponent(byLabel1)
                    .addComponent(locCountCumulativeVal)
                    .addComponent(locomotivesCumulativeLabel))
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addComponent(jSeparator1, javax.swing.GroupLayout.PREFERRED_SIZE, 4, javax.swing.GroupLayout.PREFERRED_SIZE)
                .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                    .addComponent(exportData)
                    .addComponent(refresh)
                    .addComponent(filterLabel)
                    .addComponent(filterField, javax.swing.GroupLayout.PREFERRED_SIZE, javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addComponent(viewUsageGraph))
                .addGap(6, 6, 6))
        );
    }// </editor-fold>//GEN-END:initComponents

    private void exportDataActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_exportDataActionPerformed
        this.exportData.setEnabled(false);
        new Thread(() ->
        {
            try
            {
                // Build the CSV once; the data does not change between retries
                String data = "";

                for (Locomotive l : this.tcui.getModel().getLocomotives())
                {
                    for (Entry<String, Long> e : l.getHistoricalOperatingTime().entrySet())
                    {
                        data += "\"" + l.getName() + "\"," + e.getKey() + "," + e.getValue() + "\n";
                    }
                }

                // Loop so a failed write re-prompts for another location instead of aborting
                while (true)
                {
                    File f = chooseSaveFile();   // shown on the EDT; null means the user canceled

                    if (f == null) break;

                    try
                    {
                        Files.write(Paths.get(f.getPath()), data.trim().getBytes(StandardCharsets.UTF_8));
                        Preference.node().put(Preference.LAST_USED_FOLDER.key, f.getParent());
                        break;
                    }
                    catch (IOException e)
                    {
                        this.tcui.getModel().log(e);

                        // Show the error, then loop back so the user can pick another location
                        javax.swing.SwingUtilities.invokeAndWait(() ->
                            JOptionPane.showMessageDialog(this, I18n.t("error.writingToFile")));
                    }
                }
            }
            catch (InterruptedException | InvocationTargetException e)
            {
                this.tcui.getModel().log(e);
            }
            finally
            {
                javax.swing.SwingUtilities.invokeLater(() ->
                {
                    this.exportData.setEnabled(true);
                    this.tcui.resetFocus();
                });
            }
        }).start();
    }//GEN-LAST:event_exportDataActionPerformed

    /**
     * Shows the CSV save chooser on the EDT and returns the chosen file, or null if the user canceled.
     * @return the selected file, or null
     * @throws InterruptedException
     * @throws InvocationTargetException
     */
    private File chooseSaveFile() throws InterruptedException, InvocationTargetException
    {
        final File[] chosen = { null };

        javax.swing.SwingUtilities.invokeAndWait(() ->
        {
            JFileChooser fc = new QuickFileChooser(Preference.LAST_USED_FOLDER.text());
            fc.addChoosableFileFilter(new FileNameExtensionFilter(I18n.t("ui.csvFile"), "csv"));
            fc.setSelectedFile(new File("TC_locstats_" + new SimpleDateFormat("yyyyMMdd_HHmmss").format(System.currentTimeMillis()) + ".csv"));

            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) chosen[0] = fc.getSelectedFile();
        });

        return chosen[0];
    }

    private void refreshActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_refreshActionPerformed
        this.refresh();
        this.tcui.resetFocus();
    }//GEN-LAST:event_refreshActionPerformed

    private void filterFieldKeyReleased(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_filterFieldKeyReleased
        filterTable();
    }//GEN-LAST:event_filterFieldKeyReleased

    private void filterFieldKeyTyped(java.awt.event.KeyEvent evt) {//GEN-FIRST:event_filterFieldKeyTyped
        filterTable();
    }//GEN-LAST:event_filterFieldKeyTyped

    private void formMouseClicked(java.awt.event.MouseEvent evt) {//GEN-FIRST:event_formMouseClicked
        this.tcui.resetFocus();
    }//GEN-LAST:event_formMouseClicked

    private void viewUsageGraphActionPerformed(java.awt.event.ActionEvent evt) {//GEN-FIRST:event_viewUsageGraphActionPerformed
        
        javax.swing.SwingUtilities.invokeLater(() -> 
        {
            new UsageChart(this.tcui).setVisible(true);
        });
    }//GEN-LAST:event_viewUsageGraphActionPerformed

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JLabel byLabel;
    private javax.swing.JLabel byLabel1;
    private javax.swing.JLabel cumulativeRuntimeLabel;
    private javax.swing.JLabel cumulativeRuntimeVal;
    private javax.swing.JButton exportData;
    private javax.swing.JTextField filterField;
    private javax.swing.JLabel filterLabel;
    private javax.swing.JScrollPane jScrollPane1;
    private javax.swing.JSeparator jSeparator1;
    private javax.swing.JLabel locCountCumulativeVal;
    private javax.swing.JLabel locCountVal;
    private javax.swing.JLabel locomotivesCumulativeLabel;
    private javax.swing.JLabel locomotivesLabel;
    private javax.swing.JButton refresh;
    private javax.swing.JTable statsTable;
    private javax.swing.JLabel todaysRuntimeLabel;
    private javax.swing.JLabel todaysRuntimeVal;
    private javax.swing.JButton viewUsageGraph;
    // End of variables declaration//GEN-END:variables
}
