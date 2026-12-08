package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.Route;
import eu.isygoit.ui.common.component.INavRegistry.NavTarget;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Gives the standard page header ({@code administration-header}, see {@link PageHeader}) its banner look: the icon of
 * the page in the menu on the left, then the title and subtitle. The look itself is pure CSS
 * ({@code .wams-page-header}); this class only adds the class and the icon, so every layout that shows a view calls
 * it once with the icon of the view's menu entry.
 */
public final class PageHeaderBanner {

    public static final String CLASS_NAME = "wams-page-header";
    public static final String ICON_CLASS_NAME = CLASS_NAME + "__icon";

    private PageHeaderBanner() {
    }

    /**
     * The standard header among the direct children of the view, or {@code null} when the view has none.
     */
    public static Element findHeader(Component view) {
        return view.getElement().getChildren()
                .filter(child -> child.getClassList().contains("administration-header"))
                .findFirst().orElse(null);
    }

    /**
     * Turns the header of the view into a banner (idempotent) and returns it, or {@code null} when the view has no
     * standard header.
     *
     * @param icon icon of the page; {@code null} for the default one
     */
    public static Element decorate(Component view, VaadinIcon icon) {
        Element header = findHeader(view);
        if (header == null) {
            return null;
        }
        header.getClassList().add(CLASS_NAME);
        if (header.getChildren().noneMatch(child -> child.getClassList().contains(ICON_CLASS_NAME))) {
            Icon element = (icon == null ? VaadinIcon.ACADEMY_CAP : icon).create();
            element.addClassName(ICON_CLASS_NAME);
            header.insertChild(0, element.getElement());
        }
        return header;
    }

    /**
     * The icon of the menu entry of a view: the entry whose route is the longest match of the view's {@link Route}.
     *
     * @return the icon, or {@code null} when the view is not in the menu
     */
    public static VaadinIcon iconFor(Component view, Collection<NavTarget> targets) {
        Route route = view.getClass().getAnnotation(Route.class);
        if (route == null || targets == null) {
            return null;
        }
        String path = route.value();
        List<NavTarget> matching = targets.stream()
                .filter(target -> path.equals(target.route()) || path.startsWith(target.route() + "/"))
                .toList();
        return matching.stream()
                .max(Comparator.comparingInt(target -> target.route().length()))
                .map(NavTarget::icon).orElse(null);
    }
}
