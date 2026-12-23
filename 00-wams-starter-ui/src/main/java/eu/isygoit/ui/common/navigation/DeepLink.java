package eu.isygoit.ui.common.navigation;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.router.RouteConfiguration;

import java.util.List;
import java.util.Map;

/**
 * Links from one object to the screen that lists it, in this module or in another one. The target screen opens with the
 * search box already filled with {@code search} (see {@code AbstractPaginatedView}), so the object is the one shown.
 *
 * <p>Modules can run as separate applications: a route that this application does not serve cannot be opened, so
 * {@link #link} then returns plain text instead of a dead link.
 */
public final class DeepLink {

    /** Query parameter read by the paginated list views: text put in the search box on arrival. */
    public static final String SEARCH_PARAM = "q";

    private DeepLink() {
    }

    /** True when this application serves the route (for example {@code aps/production-orders}). */
    public static boolean isAvailable(String route) {
        try {
            return RouteConfiguration.forSessionScope().isPathAvailable(route);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** Opens the list screen of {@code route} filtered on {@code search}. */
    public static void open(String route, String search) {
        UI ui = UI.getCurrent();
        if (ui == null) {
            return;
        }
        if (search == null || search.isBlank()) {
            ui.navigate(route);
        } else {
            ui.navigate(route, new QueryParameters(Map.of(SEARCH_PARAM, List.of(search.trim()))));
        }
    }

    /**
     * A link-looking button that opens the list screen on {@code search}; plain text when the route is unavailable or
     * there is nothing to search for.
     */
    public static Component link(String text, String route, String search, String tooltip) {
        if (text == null || text.isBlank() || search == null || search.isBlank() || !isAvailable(route)) {
            return new Span(text == null ? "" : text);
        }
        Button button = new Button(text, event -> open(route, search));
        button.addThemeVariants(ButtonVariant.LUMO_TERTIARY_INLINE);
        if (tooltip != null && !tooltip.isBlank()) {
            button.getElement().setAttribute("title", tooltip);
        }
        return button;
    }
}
