package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import eu.isygoit.i18n.I18n;

/**
 * Canonical "nothing to show" block: an icon, a title, an explanation and an optional action.
 *
 * <p>Use it wherever a panel, card or page cannot show its data, so that the four situations a user meets are
 * always told apart and always look the same:
 * <ul>
 *   <li>{@link Kind#EMPTY}: the data legitimately does not exist (yet);</li>
 *   <li>{@link Kind#INFO}: the user must act elsewhere (e.g. account not linked, contact the administrator);</li>
 *   <li>{@link Kind#WARNING}: the data exists but is unusable as is (e.g. ambiguous configuration);</li>
 *   <li>{@link Kind#ERROR}: the data could not be loaded (service unavailable): never rendered as an empty list.</li>
 * </ul>
 * Title and message are i18n keys, resolved with {@link I18n#t(String)}. Styling comes from
 * {@code styles/scss/components/_state-view.scss}.
 */
@CssImport("./styles/scss/common.scss")
public class StateView extends Div {

    /**
     * Situation shown; drives the icon, the colour and the ARIA role.
     */
    public enum Kind {
        EMPTY(VaadinIcon.INBOX, "status"),
        INFO(VaadinIcon.INFO_CIRCLE_O, "status"),
        WARNING(VaadinIcon.WARNING, "alert"),
        ERROR(VaadinIcon.EXCLAMATION_CIRCLE_O, "alert");

        private final VaadinIcon icon;
        private final String role;

        Kind(VaadinIcon icon, String role) {
            this.icon = icon;
            this.role = role;
        }
    }

    public StateView(Kind kind, String titleKey, String messageKey) {
        this(kind, I18n.t(titleKey), messageKey == null || messageKey.isBlank() ? null : I18n.t(messageKey), true);
    }

    /**
     * For text that is already resolved (it carries data, e.g. a date); prefer the key-based constructor otherwise.
     */
    public static StateView resolved(Kind kind, String title, String message) {
        return new StateView(kind, title, message, true);
    }

    private StateView(Kind kind, String title, String message, boolean resolved) {
        addClassNames("wams-state-view", "wams-state-view--" + kind.name().toLowerCase());
        getElement().setAttribute("role", kind.role);

        Icon icon = kind.icon.create();
        icon.addClassName("wams-state-view__icon");
        icon.getElement().setAttribute("aria-hidden", "true");

        H4 titleComponent = new H4(title);
        titleComponent.addClassName("wams-state-view__title");
        add(icon, titleComponent);

        if (message != null && !message.isBlank()) {
            Paragraph messageComponent = new Paragraph(message);
            messageComponent.addClassName("wams-state-view__message");
            add(messageComponent);
        }
    }

    /**
     * Adds a secondary details line, for text that is already resolved (e.g. a correlation id to quote to support).
     */
    public StateView withDetail(String resolvedText) {
        if (resolvedText != null && !resolvedText.isBlank()) {
            Div detail = new Div(resolvedText);
            detail.addClassName("wams-state-view__detail");
            add(detail);
        }
        return this;
    }

    /**
     * Adds an action button (typically "Retry" on an {@link Kind#ERROR} state).
     *
     * @param labelKey i18n key of the button label, {@code common.state.retry} for the standard retry
     */
    public StateView withAction(String labelKey, Runnable action) {
        Button button = new Button(I18n.t(labelKey), event -> action.run());
        button.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        button.addClassName("wams-state-view__action");
        add((Component) button);
        return this;
    }

    /**
     * Standard retry action.
     */
    public StateView withRetry(Runnable retry) {
        return withAction("common.state.retry", retry);
    }
}
