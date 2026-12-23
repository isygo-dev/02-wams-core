package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;

/**
 * Presentation banner of a module's home page: what the module is for (tagline) and its objectives as a row of cards,
 * with optional call-to-action buttons. Shared by every module so the presentation looks the same everywhere. See
 * {@code styles/scss/components/_module-hero.scss} for the {@code wams-module-hero} rules (gradient from the primary
 * colour, responsive objective grid).
 */
@CssImport("./styles/scss/common.scss")
public class ModuleHero extends Div {

    private final Div objectives = new Div();
    private final Div actions = new Div();

    public ModuleHero(VaadinIcon icon, String eyebrow, String title, String tagline) {
        addClassName("wams-module-hero");
        Icon badge = icon.create();
        badge.addClassName("wams-module-hero__icon");
        Div badgeCircle = new Div(badge);
        badgeCircle.addClassName("wams-module-hero__badge");

        Span eyebrowText = new Span(eyebrow);
        eyebrowText.addClassName("wams-module-hero__eyebrow");
        H2 heading = new H2(title);
        heading.addClassName("wams-module-hero__title");
        Paragraph lead = new Paragraph(tagline);
        lead.addClassName("wams-module-hero__tagline");
        Div text = new Div(eyebrowText, heading, lead);
        text.addClassName("wams-module-hero__text");

        actions.addClassName("wams-module-hero__actions");
        actions.setVisible(false);
        Div intro = new Div(badgeCircle, text);
        intro.addClassName("wams-module-hero__intro");
        objectives.addClassName("wams-module-hero__objectives");
        add(intro, actions, objectives);
    }

    /** Adds an objective card (icon, short title, one-sentence description). */
    public ModuleHero addObjective(VaadinIcon icon, String title, String description) {
        Icon objectiveIcon = icon.create();
        objectiveIcon.addClassName("wams-module-hero__objective-icon");
        Span heading = new Span(title);
        heading.addClassName("wams-module-hero__objective-title");
        Span body = new Span(description);
        body.addClassName("wams-module-hero__objective-text");
        Div card = new Div(objectiveIcon, heading, body);
        card.addClassName("wams-module-hero__objective");
        objectives.add(card);
        return this;
    }

    /** Adds a call-to-action button; the primary one is filled, the others are outlined on the banner. */
    public ModuleHero addAction(String label, VaadinIcon icon, Runnable action, boolean primary) {
        Button button = new Button(label, icon.create(), event -> action.run());
        button.addClassName(primary ? "wams-module-hero__action--primary" : "wams-module-hero__action");
        button.addThemeVariants(ButtonVariant.LUMO_SMALL);
        actions.add(button);
        actions.setVisible(true);
        return this;
    }
}
