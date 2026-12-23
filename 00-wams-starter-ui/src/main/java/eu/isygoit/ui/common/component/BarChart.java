package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;

import java.util.List;
import java.util.Locale;

/**
 * Card with horizontal bars, one per {@link Bar}, scaled to the largest value. Each bar has a label, a text value, a
 * tooltip and an optional CSS colour (for example {@code var(--wams-severity-warning)} to flag an outlier). Pure CSS,
 * no chart library. Styles: {@code styles/scss/components/_bar-chart.scss}.
 */
@CssImport("./styles/scss/common.scss")
public class BarChart extends Div {

    public BarChart(String title, String emptyText, List<Bar> bars) {
        addClassName("wams-bar-chart");
        H3 heading = new H3(title);
        heading.addClassName("wams-bar-chart__title");
        add(heading);
        double max = bars.stream().mapToDouble(Bar::value).max().orElse(0);
        if (bars.isEmpty() || max <= 0) {
            Span empty = new Span(emptyText);
            empty.addClassName("wams-bar-chart__empty");
            add(empty);
            return;
        }
        for (Bar bar : bars) {
            Span label = new Span(bar.label());
            label.addClassName("wams-bar-chart__label");
            Div fill = new Div();
            fill.addClassName("wams-bar-chart__fill");
            fill.getStyle().set("width", String.format(Locale.ROOT, "%.1f%%", bar.value() * 100 / max));
            if (bar.color() != null) {
                fill.getStyle().set("background", bar.color());
            }
            Div track = new Div(fill);
            track.addClassName("wams-bar-chart__track");
            Span value = new Span(bar.display());
            value.addClassName("wams-bar-chart__value");
            Div row = new Div(label, track, value);
            row.addClassName("wams-bar-chart__row");
            if (bar.tooltip() != null) {
                row.getElement().setAttribute("title", bar.tooltip());
            }
            add(row);
        }
    }

    /** One bar; the value must not be negative, {@code display} is the text shown at its end. */
    public record Bar(String label, double value, String display, String tooltip, String color) {
        public Bar {
            if (value < 0) {
                throw new IllegalArgumentException("A bar cannot be negative");
            }
        }
    }
}
