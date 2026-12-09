package eu.isygoit.ui.kms.views.cryptography.keyStore.dialog;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import eu.isygoit.dto.KmsDtos;
import eu.isygoit.enums.IEnumCustomKeyStoreType;
import eu.isygoit.helper.DateHelper;
import eu.isygoit.i18n.I18n;
import eu.isygoit.ui.common.dialog.DialogLayout;
import eu.isygoit.ui.kms.views.common.KmsDetailsDialog;
import eu.isygoit.ui.kms.views.common.KmsEnumTag;

import java.time.LocalDateTime;

/**
 * Read-only dialog showing every field of a
 * {@link KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore}, for use when
 * the compact {@code StoreCard} isn't enough (i.e. "Details" action).
 */
@CssImport("./styles/kms.scss")
public class CustomKeyStoreDetailsViewDialog extends KmsDetailsDialog {

    public CustomKeyStoreDetailsViewDialog(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        super(I18n.t("kms.keystore.details.title"));

        applyWidth(DialogLayout.WIDTH_L);
        setModal(true);
        setDraggable(true);
        addClassName("custom-keystore-details-dialog");

        buildContent(store);
    }

    private void buildContent(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        String type = store.getCustomKeyStoreType();
        buildIdentitySection(store);
        // Unknown types retain both configuration tabs as a fallback.
        if (!isExternalKeyStore(type)) {
            buildCloudHsmSection(store);
        }
        if (!isCloudHsm(type)) {
            buildExternalKeyStoreSection(store);
        }
        buildHealthSection(store);
        buildConnectionSettingsSection(store);
        buildMetadataSection(store);
        buildAudit(store);
    }

    private void buildIdentitySection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div grid = createDetailGrid();
        addFieldToGrid(grid, VaadinIcon.TAG, I18n.t("kms.keystore.details.field.name"), store.getName());
        grid.add(KmsEnumTag.detailField(VaadinIcon.COG, I18n.t("kms.keystore.details.field.type"),
                KmsEnumTag.ofValue(store.getCustomKeyStoreType(), "kms.enum")));
        grid.add(KmsEnumTag.detailField(VaadinIcon.FLAG, I18n.t("kms.keystore.details.field.status"),
                KmsEnumTag.ofOrUnknown(store.getStatus(), "kms.enum")));
        grid.add(KmsEnumTag.detailField(VaadinIcon.CONNECT, I18n.t("kms.keystore.details.field.connection.state"),
                KmsEnumTag.ofValue(store.getConnectionState(), "kms.enum")));
        // Connection IDs remain copyable even when short.
        addFieldToGrid(grid, VaadinIcon.HASH, I18n.t("kms.keystore.details.field.connection.id"),
                store.getConnectionId(), true);
        addDetailsTab("identity", grid);
    }

    private void buildCloudHsmSection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div credentialsGrid = createDetailGrid();
        // Cluster IDs remain copyable even when short.
        addFieldToGrid(credentialsGrid, VaadinIcon.CLOUD, I18n.t("kms.keystore.details.field.cloudhsm.cluster"),
                store.getCloudHsmClusterId(), true);
        // Never expose the configured password in the details view.
        addFieldToGrid(credentialsGrid, VaadinIcon.LOCK, I18n.t("kms.keystore.details.field.keystore.password"),
                store.getKeyStorePassword() != null ? I18n.t("kms.keystore.details.value.redacted") : null);

        Div certificateGrid = createDetailGrid();
        // Trust anchor certificates are PEM material and remain copyable.
        addFieldToGrid(certificateGrid, VaadinIcon.FILE_TEXT, I18n.t("kms.keystore.details.field.trust.anchor"),
                store.getTrustAnchorCertificate(), true);

        VerticalLayout content = new VerticalLayout(credentialsGrid, certificateGrid);
        content.setWidthFull();
        content.setPadding(false);
        content.setSpacing(true);
        addDetailsTab("cloudhsm", content);
    }

    private void buildExternalKeyStoreSection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div grid = createDetailGrid();
        // Endpoints and paths remain copyable even when short.
        addFieldToGrid(grid, VaadinIcon.LINK, I18n.t("kms.keystore.details.field.xks.endpoint"),
                store.getXksProxyUriEndpoint(), true);
        addFieldToGrid(grid, VaadinIcon.ROAD, I18n.t("kms.keystore.details.field.xks.path"),
                store.getXksProxyUriPath(), true);
        // Never expose the configured credential in the details view.
        addFieldToGrid(grid, VaadinIcon.LOCK, I18n.t("kms.keystore.details.field.xks.credential"),
                store.getXksProxyAuthenticationCredential() != null
                        ? I18n.t("kms.keystore.details.value.redacted") : null);
        grid.add(KmsEnumTag.detailField(VaadinIcon.CONNECT,
                I18n.t("kms.keystore.details.field.xks.connectivity"),
                KmsEnumTag.ofValue(store.getXksProxyConnectivity(), "kms.enum")));
        addFieldToGrid(grid, VaadinIcon.CODE, I18n.t("kms.keystore.details.field.type.specific.data"),
                store.getCustomKeyStoreTypeSpecificData());
        addDetailsTab("xks", grid);
    }

    private void buildHealthSection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div grid = createDetailGrid();
        grid.add(KmsEnumTag.detailField(VaadinIcon.HEART, I18n.t("kms.keystore.details.field.health"),
                KmsEnumTag.ofValue(store.getHealthStatus(), "kms.enum")));
        addFieldToGrid(grid, VaadinIcon.EXCLAMATION_CIRCLE, I18n.t("kms.keystore.details.field.error"),
                store.getConnectionError());
        addFieldToGrid(grid, VaadinIcon.KEY, I18n.t("kms.keystore.details.field.max.keys"),
                store.getMaxKeys() != null ? String.valueOf(store.getMaxKeys()) : null);
        addFieldToGrid(grid, VaadinIcon.CONNECT, I18n.t("kms.keystore.details.field.last.connected"),
                formatDate(store.getLastSuccessfulConnection()));
        addFieldToGrid(grid, VaadinIcon.CLOCK, I18n.t("kms.keystore.details.field.last.attempt"),
                formatDate(store.getLastConnectionAttempt()));
        addFieldToGrid(grid, VaadinIcon.STOPWATCH, I18n.t("kms.keystore.details.field.last.health.check"),
                formatDate(store.getLastHealthCheck()));
        addDetailsTab("health", grid);
    }

    private void buildConnectionSettingsSection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div grid = createDetailGrid();
        addFieldToGrid(grid, VaadinIcon.TIMER, I18n.t("kms.keystore.details.field.timeout"),
                formatSeconds(store.getConnectionTimeoutSeconds()));
        addFieldToGrid(grid, VaadinIcon.SPARK_LINE, I18n.t("kms.keystore.details.field.health.interval"),
                formatSeconds(store.getHealthCheckIntervalSeconds()));
        addFieldToGrid(grid, VaadinIcon.REFRESH, I18n.t("kms.keystore.details.field.auto.reconnect"),
                store.getAutoReconnect() == null ? null
                        : I18n.t(store.getAutoReconnect() ? "kms.keystore.card.on" : "kms.keystore.card.off"));
        addDetailsTab("settings", grid);
    }

    private void buildMetadataSection(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        Div grid = createDetailGrid();
        addFieldToGrid(grid, VaadinIcon.TAGS, I18n.t("kms.keystore.details.field.metadata"), store.getMetadata());
        addFieldToGrid(grid, VaadinIcon.TAGS, I18n.t("kms.keystore.details.field.tags"), store.getTags());
        addDetailsTab("metadata", grid);
    }

    private void addDetailsTab(String section, Component content) {
        String title = I18n.t("kms.keystore.details.section." + section);
        addTab(title, createSection(title, content));
    }

    private void buildAudit(KmsDtos.DescribeCustomKeyStoreResponse.CustomKeyStore store) {
        setAudit(null, formatDate(store.getCreateDate()), null, formatDate(store.getUpdateDate()));
    }

    private String formatDate(LocalDateTime date) {
        return date == null ? null : DateHelper.formatToHumanReadable(date);
    }

    private String formatSeconds(Integer seconds) {
        return seconds == null ? null : seconds + "s";
    }

    private boolean isCloudHsm(String type) {
        return IEnumCustomKeyStoreType.Types.WAMS_CLOUDHSM.name().equals(type);
    }

    private boolean isExternalKeyStore(String type) {
        return IEnumCustomKeyStoreType.Types.EXTERNAL_KEY_STORE.name().equals(type);
    }
}
