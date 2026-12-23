package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;

import java.util.List;
import java.util.Locale;

/**
 * Card with a donut chart (inline SVG, no chart library) and its legend: one segment per {@link Segment}, the total in
 * the centre. Colours come from the {@code --wams-chart-1..6} custom properties (see
 * {@code styles/scss/components/_donut-chart.scss}), so a theme can recolour every chart. Segments with a zero value are
 * listed in the legend but not drawn; with no data at all the card shows the empty text.
 */
@CssImport("./styles/scss/common.scss")
public class DonutChart extends Div {

    private static final int PALETTE_SIZE = 6;
    private static final double RADIUS = 46;
    private static final double CIRCUMFERENCE = 2 * Math.PI * RADIUS;

    public DonutChart(String title, String centerLabel, String emptyText, List<Segment> segments) {
        addClassName("wams-donut-chart");
        H3 heading = new H3(title);
        heading.addClassName("wams-donut-chart__title");
        add(heading);
        long total = segments.stream().mapToLong(Segment::value).sum();
        if (total <= 0) {
            Span empty = new Span(emptyText);
            empty.addClassName("wams-donut-chart__empty");
            add(empty);
            return;
        }
        Div body = new Div(new Html(svg(title, centerLabel, segments, total)), legend(segments, total));
        body.addClassName("wams-donut-chart__body");
        add(body);
    }

    private static String svg(String title, String centerLabel, List<Segment> segments, long total) {
        StringBuilder svg = new StringBuilder("<div class=\"wams-donut-chart__plot\"><svg viewBox=\"0 0 120 120\" ")
                .append("role=\"img\" aria-label=\"").append(escape(title)).append("\">")
                .append("<circle class=\"wams-donut-chart__track\" cx=\"60\" cy=\"60\" r=\"").append(RADIUS)
                .append("\"/>");
        double offset = 0;
        for (int index = 0; index < segments.size(); index++) {
            Segment segment = segments.get(index);
            if (segment.value() <= 0) {
                continue;
            }
            double length = CIRCUMFERENCE * segment.value() / total;
            svg.append(String.format(Locale.ROOT,
                    "<circle class=\"wams-donut-chart__segment wams-donut-chart__segment--%d\" cx=\"60\" cy=\"60\" "
                            + "r=\"%.2f\" stroke-dasharray=\"%.3f %.3f\" stroke-dashoffset=\"%.3f\"%s><title>%s: %d"
                            + "</title></circle>",
                    index % PALETTE_SIZE + 1, RADIUS, length, CIRCUMFERENCE - length, -offset,
                    segment.color() == null ? "" : " style=\"stroke:" + escape(segment.color()) + "\"",
                    escape(segment.label()), segment.value()));
            offset += length;
        }
        svg.append("<text class=\"wams-donut-chart__total\" x=\"60\" y=\"60\" text-anchor=\"middle\">").append(total)
                .append("</text><text class=\"wams-donut-chart__caption\" x=\"60\" y=\"76\" text-anchor=\"middle\">")
                .append(escape(centerLabel)).append("</text></svg></div>");
        return svg.toString();
    }

    private static Div legend(List<Segment> segments, long total) {
        Div legend = new Div();
        legend.addClassName("wams-donut-chart__legend");
        for (int index = 0; index < segments.size(); index++) {
            Segment segment = segments.get(index);
            Span dot = new Span();
            dot.addClassNames("wams-donut-chart__dot", "wams-donut-chart__dot--" + (index % PALETTE_SIZE + 1));
            if (segment.color() != null) {
                dot.getStyle().set("background", segment.color());
            }
            Span label = new Span(segment.label());
            label.addClassName("wams-donut-chart__label");
            Span value = new Span(segment.value() + " (" + Math.round(segment.value() * 100.0 / total) + "%)");
            value.addClassName("wams-donut-chart__value");
            Div row = new Div(dot, label, value);
            row.addClassName("wams-donut-chart__row");
            legend.add(row);
        }
        return legend;
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /**
     * One slice of the donut; the value must not be negative. {@code color} is an optional CSS colour (for example
     * {@code var(--wams-severity-blocking)}); without it the slice takes the next palette colour.
     */
    public record Segment(String label, long value, String color) {
        public Segment {
            if (value < 0) {
                throw new IllegalArgumentException("A donut segment cannot be negative");
            }
        }

        public Segment(String label, long value) {
            this(label, value, null);
        }
    }
}
