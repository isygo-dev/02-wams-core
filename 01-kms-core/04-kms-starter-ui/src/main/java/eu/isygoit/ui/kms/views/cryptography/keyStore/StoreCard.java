package eu.isygoit.ui.kms.views.cryptography.keyStore;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.FlexLayout;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.theme.lumo.LumoUtility;
import eu.isygoit.dto.KmsDtos;
import eu.isygoit.enums.IEnumCustomKeyStoreStatus;
import eu.isygoit.helper.DateHelper;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsApiService;
import eu.isygoit.ui.common.card.BaseStatusCard;
import eu.isygoit.ui.kms.views.common.KmsConfirmationDialog;
import eu.isygoit.ui.kms.views.common.KmsEnumTag;
import eu.isygoit.ui.kms.views.cryptography.keyStore.dialog.CustomKeyStoreDetailsViewDialog;
import eu.isygoit.ui.kms.views.cryptography.keyStore.dialog.DeleteCustomKeyStoreDialog;
import eu.isygoit.ui.kms.views.cryptography.keyStore.dialog.UpdateCustomKeyStoreDialog;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

@Slf4j
public class StoreCard extends BaseStatusCard<CustomKeyStoresView, KmsApiService> {

    private final KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store;
    private final Long storeId;
    private final String storeName;
    private final String storeType;
    private final String storeStatus;
    private final String connectionState;
    private final String creationDate;
    private final String errorCode;

    // ── Constructor ───────────────────────────────────────────────────────────

    public StoreCard(CustomKeyStoresView parentView,
                     KmsApiService kmsApiService,
                     KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        super(parentView, kmsApiService);
        this.store = store;
        this.storeId = store.getCustomKeyStoreId();
        this.storeName = store.getName();
        this.storeType = store.getCustomKeyStoreType();
        this.storeStatus = store.getStatus() != null ? store.getStatus().name() : "UNKNOWN";
        this.connectionState = store.getConnectionState();
        this.creationDate = store.getCreateDate() != null
                ? DateHelper.formatToHumanReadable(store.getCreateDate()) : "-";
        this.errorCode = store.getConnectionError();
        initCard();
    }

    // ── Overrides ─────────────────────────────────────────────────────────────

    @Override
    protected String cardCssClassName() {
        return "store-card";
    }

    @Override
    protected Span buildStatusTag() {
        return KmsEnumTag.ofValue(storeStatus, "kms.enum");
    }

    @Override
    protected Component buildTitle() {
        HorizontalLayout left = new HorizontalLayout();
        left.setAlignItems(FlexComponent.Alignment.CENTER);
        left.setSpacing(true);
        left.addClassName("kms-partc-title-wrap");

        Span titleSpan = buildTitleSpan(storeName, storeName);
        left.add(titleSpan);
        return left;
    }

    @Override
    protected Component buildEnumTags() {
        FlexLayout tags = new FlexLayout();
        tags.setWidthFull();
        tags.setFlexWrap(FlexLayout.FlexWrap.WRAP);
        tags.setAlignItems(FlexComponent.Alignment.CENTER);
        tags.addClassName("store-card__enum-tags");
        tags.add(KmsEnumTag.ofValue(storeType, "kms.enum"));
        if (StringUtils.hasText(connectionState)) {
            tags.add(KmsEnumTag.ofValue(connectionState, "kms.enum"));
        }
        if (!StringUtils.hasText(errorCode) && StringUtils.hasText(store.getHealthStatus())) {
            tags.add(KmsEnumTag.ofValue(store.getHealthStatus(), "kms.enum"));
        }
        return tags.getComponentCount() == 0 ? null : tags;
    }

    @Override
    protected List<Button> buildActionButtons() {
        // Keep the connection action in the visible slots; deletion is only valid while disconnected.
        Button detailsBtn = createDetailsButton(I18n.t("kms.keystore.card.details"), this::showDetails);

        Button updateBtn = createEditButton(I18n.t("kms.keystore.card.update"), this::updateCustomKeyStore);
        updateBtn.setEnabled(isEditable());

        Button connectionBtn = buildConnectionButton();
        List<Button> buttons = new ArrayList<>(List.of(detailsBtn, updateBtn, connectionBtn));

        if (isDisconnected()) {
            buttons.add(createDeleteButton(I18n.t("kms.keystore.card.delete"), this::confirmDelete));
        }
        return buttons;
    }

    private Button buildConnectionButton() {
        IEnumCustomKeyStoreStatus.Types status = store.getStatus();
        if (status == IEnumCustomKeyStoreStatus.Types.CONNECTED) {
            Button disconnectBtn = createIconButton(VaadinIcon.OUT, I18n.t("kms.keystore.card.disconnect"));
            disconnectBtn.addClickListener(e -> confirmDisconnect());
            return disconnectBtn;
        }
        if (status == IEnumCustomKeyStoreStatus.Types.DISCONNECTED
                || status == IEnumCustomKeyStoreStatus.Types.FAILED) {
            Button connectBtn = createIconButton(VaadinIcon.CONNECT, I18n.t("kms.keystore.card.connect"));
            connectBtn.addClickListener(e -> confirmConnect());
            return connectBtn;
        }

        Button pendingBtn = createIconButton(VaadinIcon.CLOCK, KmsEnumTag.label(storeStatus, "kms.enum"));
        pendingBtn.setEnabled(false);
        return pendingBtn;
    }

    private boolean isEditable() {
        return isDisconnected() || store.getStatus() == IEnumCustomKeyStoreStatus.Types.FAILED;
    }

    private boolean isDisconnected() {
        return store.getStatus() == IEnumCustomKeyStoreStatus.Types.DISCONNECTED;
    }

    @Override
    protected void buildBodyRows() {
        // Created (kept as the one always-present timestamp for quick scanning)
        add(createIconRow(VaadinIcon.CALENDAR, I18n.t("kms.keystore.card.created"), creationDate));

        // Health status / connection error — a broken connection must stay visible on the card
        if (StringUtils.hasText(errorCode)) {
            add(createIconRow(VaadinIcon.EXCLAMATION_CIRCLE, I18n.t("kms.keystore.card.error"), errorCode));
        }
    }

    // ── Helper row builders ──────────────────────────────────────────────────

    private HorizontalLayout createIconRow(VaadinIcon icon, String label, String value) {
        HorizontalLayout row = new HorizontalLayout();
        row.setAlignItems(FlexComponent.Alignment.CENTER);
        row.setSpacing(true);
        row.setWidthFull();
        row.addClassName("meta-row");

        Icon iconComponent = icon.create();
        iconComponent.setSize("16px");
        iconComponent.addClassName("kms-partc-row-icon");

        Span labelSpan = new Span(label + ":");
        labelSpan.addClassName(LumoUtility.FontWeight.SEMIBOLD);
        labelSpan.addClassName(LumoUtility.FontSize.XSMALL);
        labelSpan.addClassName("kms-partc-row-label");

        Span valueSpan = new Span(value != null ? value : "—");
        valueSpan.addClassName(LumoUtility.FontSize.XSMALL);
        valueSpan.addClassName("kms-partc-row-value");

        row.add(iconComponent, labelSpan, valueSpan);
        row.expand(valueSpan);
        return row;
    }

    // ── Action handlers ──────────────────────────────────────────────────────

    private void showDetails() {
        new CustomKeyStoreDetailsViewDialog(store).open();
    }

    private void confirmConnect() {
        new KmsConfirmationDialog(
                I18n.t("kms.keystore.connect.confirm.title"),
                I18n.t("kms.keystore.connect.confirm.message", storeName),
                I18n.t("kms.keystore.connect.confirm.button"),
                I18n.t("common.dialog.base.cancel"),
                this::connectStore,
                ButtonVariant.LUMO_SUCCESS).open();
    }

    private void confirmDisconnect() {
        new KmsConfirmationDialog(
                I18n.t("kms.keystore.disconnect.confirm.title"),
                I18n.t("kms.keystore.disconnect.confirm.message"),
                I18n.t("kms.keystore.disconnect.confirm.button"),
                I18n.t("common.dialog.base.cancel"),
                this::disconnectStore,
                ButtonVariant.LUMO_WARNING).open();
    }

    private void connectStore() {
        parentView.showLoading(true);
        try {
            ResponseEntity<KmsDtos.ConnectCustomKeyStoreResponse> resp =
                    objectService.connectCustomKeyStore(storeId);
            boolean ok = resp.getStatusCode().is2xxSuccessful();
            notify(ok ? I18n.t("kms.keystore.connect.success") : I18n.t("kms.keystore.connect.failed"), ok);
            if (ok) parentView.loadStores();
        } catch (FeignException ex) {
            String msg = (ex.status() == 500 || ex.status() == 400) ? ex.contentUTF8() : ex.getMessage();
            notify(I18n.t("kms.keystore.action.error", msg), false);
            log.error("Failed to connect store {}", storeId, ex);
        } catch (Exception ex) {
            notify(I18n.t("kms.keystore.action.error", ex.getMessage()), false);
            log.error("Failed to connect store {}", storeId, ex);
        } finally {
            parentView.showLoading(false);
        }
    }

    private void disconnectStore() {
        parentView.showLoading(true);
        try {
            ResponseEntity<KmsDtos.DisconnectCustomKeyStoreResponse> resp =
                    objectService.disconnectCustomKeyStore(storeId);
            boolean ok = resp.getStatusCode().is2xxSuccessful();
            notify(ok ? I18n.t("kms.keystore.disconnect.success") : I18n.t("kms.keystore.disconnect.failed"), ok);
            if (ok) parentView.loadStores();
        } catch (FeignException ex) {
            String msg = (ex.status() == 500 || ex.status() == 400) ? ex.contentUTF8() : ex.getMessage();
            notify(I18n.t("kms.keystore.action.error", msg), false);
            log.error("Failed to disconnect store {}", storeId, ex);
        } catch (Exception ex) {
            notify(I18n.t("kms.keystore.action.error", ex.getMessage()), false);
            log.error("Failed to disconnect store {}", storeId, ex);
        } finally {
            parentView.showLoading(false);
        }
    }

    private void updateCustomKeyStore() {
        new UpdateCustomKeyStoreDialog(parentView, objectService, parentView::loadStores, store).open();
    }

    private void confirmDelete() {
        new DeleteCustomKeyStoreDialog(parentView, objectService, parentView::loadStores, store).open();
    }

    private void notify(String msg, boolean success) {
        Notification notification = Notification.show(msg, 6000, Notification.Position.BOTTOM_END);
        notification.addThemeVariants(
                success ? NotificationVariant.LUMO_SUCCESS : NotificationVariant.LUMO_ERROR
        );
    }
}