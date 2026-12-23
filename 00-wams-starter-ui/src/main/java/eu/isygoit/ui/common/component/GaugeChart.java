package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;

import java.util.Locale;

/**
 * Card with a ring gauge (inline SVG) for a percentage: green at or above {@code goodAt}, amber at or above
 * {@code warnAt}, red below. The state is also written as text next to the ring, so the colour is never the only
 * signal. Styles: {@code styles/scss/components/_gauge-chart.scss}.
 */
@CssImport("./styles/scss/common.scss")
public class GaugeChart extends Div {

    private static final double RADIUS = 46;
    private static final double CIRCUMFERENCE = 2 * Math.PI * RADIUS;

    public enum Level { GOOD, WARN, BAD }

    public GaugeChart(String title, double percent, String caption, double goodAt, double warnAt,
                      String goodText, String warnText, String badText) {
        addClassName("wams-gauge-chart");
        Level level = percent >= goodAt ? Level.GOOD : percent >= warnAt ? Level.WARN : Level.BAD;
        addClassName("wams-gauge-chart--" + level.name().toLowerCase(Locale.ROOT));
        double clamped = Math.max(0, Math.min(100, percent));
        double length = CIRCUMFERENCE * clamped / 100;
        String svg = String.format(Locale.ROOT,
                "<div class=\"wams-gauge-chart__plot\"><svg viewBox=\"0 0 120 120\" role=\"img\" aria-label=\"%s: %.1f%%\">"
                        + "<circle class=\"wams-gauge-chart__track\" cx=\"60\" cy=\"60\" r=\"%.2f\"/>"
                        + "<circle class=\"wams-gauge-chart__value\" cx=\"60\" cy=\"60\" r=\"%.2f\" "
                        + "stroke-dasharray=\"%.3f %.3f\"/>"
                        + "<text class=\"wams-gauge-chart__percent\" x=\"60\" y=\"66\" text-anchor=\"middle\">%.0f%%"
                        + "</text></svg></div>",
                escape(title), percent, RADIUS, RADIUS, length, CIRCUMFERENCE - length, percent);
        H3 heading = new H3(title);
        heading.addClassName("wams-gauge-chart__title");
        Span state = new Span(level == Level.GOOD ? goodText : level == Level.WARN ? warnText : badText);
        state.addClassName("wams-gauge-chart__state");
        Span note = new Span(caption);
        note.addClassName("wams-gauge-chart__caption");
        Div text = new Div(heading, state, note);
        text.addClassName("wams-gauge-chart__text");
        add(new Html(svg), text);
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
