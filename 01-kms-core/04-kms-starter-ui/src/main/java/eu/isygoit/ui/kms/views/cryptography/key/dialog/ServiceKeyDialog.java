package eu.isygoit.ui.kms.views.cryptography.key.dialog;

import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsServiceKeyService;
import eu.isygoit.ui.common.dialog.DialogLayout;
import eu.isygoit.ui.kms.views.common.KmsActionDialog;
import eu.isygoit.ui.kms.views.common.KmsErrorMessages;
import feign.FeignException;
import org.springframework.http.ResponseEntity;

import java.util.Map;

/**
 * Gets (creating it on first use) the platform-managed key alias/wams/&lt;service&gt; of the tenant. The key is symmetric,
 * rotates automatically and cannot be disabled or deleted by tenant users.
 */
public class ServiceKeyDialog extends KmsActionDialog {

    private final KmsServiceKeyService serviceKeyService;
    private final TextField serviceField = new TextField(I18n.tWithDefault("kms.service.key.field.service", "Service name"));

    public ServiceKeyDialog(KmsServiceKeyService serviceKeyService, Runnable onSuccess) {
        super(I18n.tWithDefault("kms.service.key.title", "Service-managed key"), onSuccess);
        this.serviceKeyService = serviceKeyService;
        setOkButtonText(I18n.tWithDefault("kms.service.key.button", "Get or create"));
        DialogLayout.size(this, DialogLayout.WIDTH_S);

        serviceField.setPlaceholder("ims");
        serviceField.setHelperText(I18n.tWithDefault("kms.service.key.field.service.helper",
                "Lower case letters, digits and '-' (e.g. ims). The key alias is alias/wams/<service>. Requires the administrator role."));
        serviceField.setWidthFull();
        VerticalLayout section = DialogLayout.section(
                I18n.tWithDefault("kms.service.key.title", "Service-managed key"), VaadinIcon.CLOUD);
        section.add(serviceField);
        addContent(section);
    }

    @Override
    protected boolean onOk() {
        String service = serviceField.getValue() == null ? "" : serviceField.getValue().trim();
        if (!service.matches("[a-z0-9-]{1,64}")) {
            append(I18n.tWithDefault("kms.service.key.invalid", "Invalid service name: use lower case letters, digits and '-' (max 64)."));
            return false;
        }
        try {
            ResponseEntity<Map<String, String>> response = serviceKeyService.getOrCreate(service);
            Map<String, String> body = response.getBody();
            String text = body != null
                    ? body.get("alias") + " -> " + body.get("keyId")
                    : I18n.tWithDefault("kms.service.key.done", "Service key ready");
            Notification.show(text, 8000, Notification.Position.BOTTOM_END)
                    .addThemeVariants(NotificationVariant.LUMO_SUCCESS);
            return true;
        } catch (FeignException ex) {
            append(KmsErrorMessages.of(ex));
        } catch (Exception e) {
            append(e.getMessage());
        }
        return false;
    }
}
