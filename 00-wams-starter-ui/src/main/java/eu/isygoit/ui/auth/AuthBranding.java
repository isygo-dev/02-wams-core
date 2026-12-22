package eu.isygoit.ui.auth;

import com.vaadin.flow.component.html.Image;
import eu.isygoit.i18n.I18n;

/**
 * Brand of the authentication pages. The default brand keeps the compact centred card; an application opts in to
 * another brand by defining {@code auth.brand.variant} in its own message bundle (for example {@code edyra}), which
 * switches on the split-screen layout with its hero section.
 *
 * <p>Everything specific to a brand lives in the module that defines it, not here:
 * <ul>
 *   <li>texts: {@code auth.brand.<variant>.*} and {@code auth.hero.<variant>.*} (a missing key falls back to the
 *       shared one);</li>
 *   <li>images: {@code auth.brand.<variant>.assets} is the folder (under {@code META-INF/resources}) of the module's
 *       SVG files, for example {@code VAADIN/static/<module>/auth}: {@code logo.svg}, {@code background.svg},
 *       {@code illustration.svg} and {@code icon-benefit-1..3.svg}. The generic form icons ({@code icon-lock.svg},
 *       {@code input-field.svg}...) are shared and live in {@code VAADIN/static/common/auth}. None of them carries
 *       text, every word shown comes from the message bundles.</li>
 * </ul>
 */
final class AuthBranding {

    static final String DEFAULT = "default";
    private static final String VARIANT_KEY = "auth.brand.variant";

    /**
     * Folder (under {@code META-INF/resources}) of the generic form icons shared by every module. The files of
     * {@code COMMON_ASSETS} are read from there, everything else from the brand's own folder.
     */
    static final String COMMON_ASSETS_FOLDER = "VAADIN/static/common/auth";
    private static final java.util.Set<String> COMMON_ASSETS = java.util.Set.of(
            "icon-lock.svg", "icon-user.svg", "icon-user-plus.svg", "icon-arrow-right.svg", "icon-school.svg",
            "input-field.svg");

    private AuthBranding() {
    }

    /**
     * The active brand variant, {@code "default"} when the application did not choose one.
     */
    static String variant() {
        if (I18n.hasKey(VARIANT_KEY)) {
            String value = I18n.t(VARIANT_KEY);
            if (value != null && !value.isBlank()) {
                return value.trim().toLowerCase(java.util.Locale.ROOT);
            }
        }
        return DEFAULT;
    }

    /**
     * Visual theme of the brand: {@code auth.brand.<variant>.theme} ({@code plan} or {@code edyra}); the {@code edyra}
     * brand keeps its own theme, every other brand uses {@code plan}.
     */
    static String theme() {
        String key = "auth.brand." + variant() + ".theme";
        if (I18n.hasKey(key)) {
            String value = I18n.t(key);
            if (value != null && !value.isBlank()) {
                return value.trim().toLowerCase(java.util.Locale.ROOT);
            }
        }
        return "edyra".equals(variant()) ? "edyra" : "plan";
    }

    /**
     * Main colour of the brand ({@code auth.brand.<variant>.color}, a CSS colour), {@code null} when it has none; the
     * themes use it for accents (headline, underline stroke).
     */
    static String color() {
        String key = "auth.brand." + variant() + ".color";
        if (I18n.hasKey(key)) {
            String value = I18n.t(key);
            if (value != null && value.matches("#[0-9a-fA-F]{3,8}")) {
                return value;
            }
        }
        return null;
    }

    static boolean isBranded() {
        return !DEFAULT.equals(variant());
    }

    /**
     * Brand name (also the first heading of the login page).
     */
    static String title() {
        return text("auth.brand." + variant() + ".title", "auth.common.brand.title");
    }

    static String subtitle() {
        return text("auth.brand." + variant() + ".subtitle", "auth.common.brand.subtitle");
    }

    /**
     * Heading of the login page; the brand name when the brand has no dedicated sentence.
     */
    static String loginHeading() {
        return text("auth.brand." + variant() + ".login.heading", "auth.brand." + variant() + ".title",
                "auth.common.brand.title");
    }

    /**
     * Text of the hero section of the active brand.
     */
    static String hero(String name) {
        return text("auth.hero." + variant() + "." + name, "auth.hero." + DEFAULT + "." + name);
    }

    /**
     * Any shared authentication text, or the brand's own wording of it: the key {@code auth.login.field.tenant.label}
     * is overridden by {@code auth.brand.<variant>.login.field.tenant.label}.
     */
    static String text(String sharedKey) {
        String suffix = sharedKey.startsWith("auth.") ? sharedKey.substring("auth.".length()) : sharedKey;
        return text("auth.brand." + variant() + "." + suffix, sharedKey);
    }

    /**
     * URL of one of the brand's SVG files, {@code null} when the brand has none. The generic form icons come from
     * {@link #COMMON_ASSETS_FOLDER}, the other files from the module's own folder.
     */
    static String asset(String file) {
        String key = "auth.brand." + variant() + ".assets";
        if (!I18n.hasKey(key)) {
            return null;
        }
        String base = I18n.t(key).trim();
        if (base.isEmpty()) {
            return null;
        }
        return (COMMON_ASSETS.contains(file) ? COMMON_ASSETS_FOLDER : base) + "/" + file;
    }

    /**
     * A decorative image of the brand ({@code null} when it has no assets). It is hidden from assistive technology:
     * the text next to it carries the meaning.
     */
    static Image image(String file, String cssClass) {
        String url = asset(file);
        if (url == null) {
            return null;
        }
        Image image = new Image(url, "");
        image.addClassName(cssClass);
        image.getElement().setAttribute("aria-hidden", "true");
        return image;
    }

    /**
     * The first key that exists wins; the last one is returned as it is (the usual i18n fallback).
     */
    private static String text(String... keys) {
        for (String key : keys) {
            if (I18n.hasKey(key)) {
                return I18n.t(key);
            }
        }
        return I18n.t(keys[keys.length - 1]);
    }
}
