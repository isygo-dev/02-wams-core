package eu.isygoit.ui.common.component;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.progressbar.ProgressBar;
import com.vaadin.flow.shared.communication.PushMode;
import eu.isygoit.async.ContextAwareAsync;
import eu.isygoit.i18n.I18n;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * A dashboard card that loads its own data, so that one slow or failing source never blocks the others.
 *
 * <p>The card shows, in turn: a loading bar; the content; an {@link StateView.Kind#EMPTY empty} state when
 * {@link #isEmpty} says there is nothing; or an {@link StateView.Kind#ERROR error} state with a support reference
 * (also written to the log) and a retry. A failure is never rendered as "empty". The footer tells when the data was
 * produced ("Updated 08:07"), and a refresh button reloads it.
 *
 * <p>Subclasses implement {@link #fetch()} (a blocking call, run off the UI thread with the caller's request context
 * propagated through {@link ContextAwareAsync}) and {@link #renderContent}. Title and texts are i18n keys.
 *
 * @param <T> what {@link #fetch()} returns
 */
@Slf4j
@CssImport("./styles/scss/common.scss")
public abstract class AsyncCardPanel<T> extends Div {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final Div body = new Div();
    private final Span updated = new Span();
    private final String emptyTitleKey;
    private final String emptyMessageKey;

    protected AsyncCardPanel(String titleKey, String emptyTitleKey, String emptyMessageKey) {
        this.emptyTitleKey = emptyTitleKey;
        this.emptyMessageKey = emptyMessageKey;
        addClassName("wams-async-card");
        getElement().setAttribute("role", "region");

        H3 title = new H3(I18n.t(titleKey));
        title.addClassName("wams-async-card__title");
        getElement().setAttribute("aria-label", title.getText());

        Button refresh = new Button(VaadinIcon.REFRESH.create(), event -> refresh());
        refresh.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ICON);
        refresh.getElement().setAttribute("aria-label", I18n.t("common.card.refresh"));
        refresh.getElement().setAttribute("title", I18n.t("common.card.refresh"));

        Div header = new Div(title, refresh);
        header.addClassName("wams-async-card__header");

        body.addClassName("wams-async-card__body");
        updated.addClassName("wams-async-card__updated");

        add(header, body, updated);
        showLoading();
    }

    /**
     * Loads the data. Blocking; called off the UI thread. Throw to signal a failure.
     */
    protected abstract T fetch();

    /**
     * True when {@code data} holds nothing to show (the card then shows {@link #emptyState}).
     */
    protected abstract boolean isEmpty(T data);

    protected abstract Component renderContent(T data);

    /**
     * The empty state; override when its text depends on the data (e.g. "next teaching day: ...").
     */
    protected StateView emptyState(T data) {
        return new StateView(StateView.Kind.EMPTY, emptyTitleKey, emptyMessageKey);
    }

    /**
     * When the data was produced by the source; the card falls back to the time it received it.
     */
    protected LocalDateTime generatedAt(T data) {
        return null;
    }

    @Override
    protected void onAttach(AttachEvent event) {
        super.onAttach(event);
        event.getUI().getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
        refresh();
    }

    /**
     * Reloads the data and redraws the card.
     */
    public void refresh() {
        UI ui = getUI().orElse(UI.getCurrent());
        if (ui == null) {
            return;
        }
        showLoading();
        ContextAwareAsync.supplyAsync(this::fetch)
                .whenComplete((data, failure) -> ui.access(() -> {
                    if (failure != null) {
                        showError(failure);
                    } else {
                        showData(data);
                    }
                }));
    }

    private void showLoading() {
        body.removeAll();
        updated.setText("");
        getElement().setAttribute("aria-busy", "true");
        ProgressBar bar = new ProgressBar();
        bar.setIndeterminate(true);
        bar.getElement().setAttribute("aria-label", I18n.t("common.card.loading"));
        body.add(bar);
    }

    private void showData(T data) {
        body.removeAll();
        getElement().setAttribute("aria-busy", "false");
        body.add(isEmpty(data) ? emptyState(data) : renderContent(data));
        LocalDateTime at = generatedAt(data);
        updated.setText(I18n.t("common.card.updated", (at == null ? LocalDateTime.now() : at).format(TIME)));
    }

    private void showError(Throwable failure) {
        String reference = UUID.randomUUID().toString().substring(0, 8);
        log.error("Card '{}' could not be loaded (reference {})", getClass().getSimpleName(), reference, failure);
        body.removeAll();
        getElement().setAttribute("aria-busy", "false");
        updated.setText("");
        body.add(new StateView(StateView.Kind.ERROR, "common.card.error.title", "common.card.error.message")
                .withDetail(I18n.t("common.state.reference", reference))
                .withRetry(this::refresh));
    }
}
