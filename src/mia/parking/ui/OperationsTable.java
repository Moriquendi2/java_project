/* Team 7: Hao Yang, Zexuan Li, Haolin Chen. */
package mia.parking.ui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;

/** Read-only table for operational records and live occupancy. */
final class OperationsTable extends JPanel {
    private final DefaultTableModel model;
    private final JLabel empty = new JLabel();

    OperationsTable(String... headings) {
        super(new BorderLayout(0, 6));
        model = new DefaultTableModel(headings, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        JTable table = new JTable(model);
        table.setRowHeight(26);
        table.setFillsViewportHeight(true);
        add(new JScrollPane(table), BorderLayout.CENTER);
        add(empty, BorderLayout.SOUTH);
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);
        setPreferredSize(new Dimension(850, 210));
        setMaximumSize(new Dimension(Integer.MAX_VALUE, 210));
    }

    void update(List<Object[]> rows, String emptyMessage) {
        boolean unchanged = model.getRowCount() == rows.size();
        for (int index = 0; unchanged && index < rows.size(); index++) {
            unchanged = Arrays.equals(rows.get(index), model.getDataVector().get(index).toArray());
        }
        if (!unchanged) {
            model.setRowCount(0);
            rows.forEach(model::addRow);
        }
        empty.setText(emptyMessage);
        empty.setVisible(rows.isEmpty());
    }
}
