package eu.isygoit.ui.auth;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Tag;

@Tag("auth-layout")
public class AuthLayout extends Component {

    private final AuthCard card = new AuthCard();

    public AuthLayout() {
        getElement().setAttribute("role", "main");
        getElement().setAttribute("data-variant", AuthBranding.variant());
        if (AuthBranding.isBranded()) {
            getElement().setAttribute("data-theme", AuthBranding.theme());
            String color = AuthBranding.color();
            if (color != null) {
                getElement().getStyle().set("--auth-brand-color", color);
            }
            // images of the brand reach the stylesheet as custom properties: the theme names no module's file
            String background = AuthBranding.asset("background.svg");
            if (background != null) {
                getElement().getStyle().set("--auth-brand-background", cssUrl(background));
            }
            String input = AuthBranding.asset("input-field.svg");
            if (input != null) {
                getElement().getStyle().set("--auth-brand-input", cssUrl(input));
            }
            getElement().appendChild(new AuthHero().getElement());
        }
        getElement().appendChild(new AuthToolbar().getElement());
        getElement().appendChild(card.getElement());
    }

    /**
     * CSS url() of a brand asset. It is resolved against the stylesheet that reads the custom property, not against
     * the page, so it must be absolute from the root (unlike the src of an image).
     */
    private static String cssUrl(String asset) {
        String path = asset.startsWith("/") || asset.contains("://") ? asset : "/" + asset;
        return "url(\"" + path + "\")";
    }

    public void addToCard(Component... components) {
        card.add(components);
    }

    public void setWideLayout(boolean wide) {
        if (wide) {
            getElement().setAttribute("data-size", "wide");
        } else {
            getElement().removeAttribute("data-size");
        }
    }
}
