package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;

import java.util.List;
import java.util.Locale;

/**
 * Card with a heatmap: one row per row label, one column per column label, the cell colour giving the value relative
 * to the maximum. Every cell carries a tooltip (its {@code title}) and its value as text, so the intensity is not the
 * only signal. Styles: {@code styles/scss/components/_heatmap-chart.scss}.
 */
@CssImport("./styles/scss/common.scss")
public class HeatmapChart extends Div {

    /**
     * @param values   {@code values[row][column]}, never negative
     * @param tooltips {@code tooltips[row][column]}, the text shown when hovering a cell
     */
    public HeatmapChart(String title, String emptyText, String lowLabel, String highLabel, List<String> rowLabels,
                        List<String> columnLabels, double[][] values, String[][] tooltips) {
        addClassName("wams-heatmap");
        H3 heading = new H3(title);
        heading.addClassName("wams-heatmap__title");
        add(heading);
        double max = 0;
        for (double[] row : values) {
            for (double value : row) {
                max = Math.max(max, value);
            }
        }
        if (rowLabels.isEmpty() || columnLabels.isEmpty() || max <= 0) {
            Span empty = new Span(emptyText);
            empty.addClassName("wams-heatmap__empty");
            add(empty);
            return;
        }
        Div grid = new Div();
        grid.addClassName("wams-heatmap__grid");
        grid.getStyle().set("--wams-heat-columns", String.valueOf(columnLabels.size()));
        grid.add(new Div());
        columnLabels.forEach(label -> grid.add(labelCell(label, "wams-heatmap__column")));
        for (int row = 0; row < rowLabels.size(); row++) {
            grid.add(labelCell(rowLabels.get(row), "wams-heatmap__row"));
            for (int column = 0; column < columnLabels.size(); column++) {
                double value = values[row][column];
                Span cell = new Span(value <= 0 ? "" : format(value));
                cell.addClassName("wams-heatmap__cell");
                cell.getStyle().set("--wams-heat", String.format(Locale.ROOT, "%.3f", value / max));
                cell.getElement().setAttribute("title", tooltips[row][column]);
                grid.add(cell);
            }
        }
        Span low = new Span(lowLabel);
        Span high = new Span(highLabel);
        Div ramp = new Div();
        ramp.addClassName("wams-heatmap__ramp");
        Div legend = new Div(low, ramp, high);
        legend.addClassName("wams-heatmap__legend");
        add(grid, legend);
    }

    private static Span labelCell(String text, String className) {
        Span label = new Span(text);
        label.addClassNames("wams-heatmap__label", className);
        label.getElement().setAttribute("title", text);
        return label;
    }

    private static String format(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value) : String.format(Locale.ROOT, "%.1f", value);
    }
}
