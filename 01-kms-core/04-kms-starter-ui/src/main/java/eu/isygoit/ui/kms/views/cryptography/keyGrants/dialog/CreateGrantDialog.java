package eu.isygoit.ui.kms.views.cryptography.keyGrants.dialog;

import eu.isygoit.ui.kms.views.common.KmsErrorMessages;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaadin.flow.component.checkbox.CheckboxGroup;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import eu.isygoit.dto.KmsDtos;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsApiService;
import eu.isygoit.ui.common.dialog.DialogLayout;
import eu.isygoit.ui.kms.views.common.KmsActionDialog;
import feign.FeignException;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class CreateGrantDialog extends KmsActionDialog {

    private final String keyId;
    private final KmsApiService kmsApiService;
    private final ObjectMapper objectMapper;

    private TextField keyIdField;
    private TextField granteeField;
    private TextField retiringField;
    private CheckboxGroup<String> operationsGroup;

    private static String operationLabel(String code) {
        String key = switch (code) {
            case "Decrypt" -> "decrypt";
            case "Encrypt" -> "encrypt";
            case "GenerateDataKey" -> "generate.data.key";
            case "GenerateDataKeyWithoutPlaintext" -> "generate.data.key.without.plaintext";
            case "ReEncryptFrom" -> "reencrypt.from";
            case "ReEncryptTo" -> "reencrypt.to";
            case "Sign" -> "sign";
            case "Verify" -> "verify";
            case "GenerateMac" -> "generate.mac";
            case "VerifyMac" -> "verify.mac";
            case "GetPublicKey" -> "get.public.key";
            case "DescribeKey" -> "describe.key";
            default -> "retire.grant";
        };
        return I18n.tWithDefault("kms.grant.dialog.operation." + key, code);
    }
    private TextArea constraintsArea;
    private TextField nameField;

    public CreateGrantDialog(String keyId, KmsApiService kmsApiService, ObjectMapper objectMapper, Runnable onSuccess) {
        super(I18n.t("kms.grant.dialog.create.title"), onSuccess);
        this.keyId = keyId;
        this.kmsApiService = kmsApiService;
        this.objectMapper = objectMapper;
        setOkButtonText(I18n.t("kms.grant.dialog.create.button"));
        DialogLayout.size(this, DialogLayout.WIDTH_M);
        buildForm();
    }

    private void buildForm() {
        FormLayout form = DialogLayout.responsiveForm();

        // Target key (CreateGrantRequest.keyId): read-only business identifier
        keyIdField = new TextField(I18n.t("kms.grant.details.field.key.id"));
        keyIdField.setValue(keyId != null ? keyId : "");
        keyIdField.setReadOnly(true);
        keyIdField.setWidthFull();

        granteeField = new TextField(I18n.t("kms.grant.dialog.field.grantee"));
        granteeField.setRequired(true);
        granteeField.setPlaceholder(I18n.t("kms.grant.dialog.field.grantee.placeholder"));
        granteeField.setWidthFull();

        retiringField = new TextField(I18n.t("kms.grant.dialog.field.retiring"));
        retiringField.setPlaceholder(I18n.t("kms.grant.dialog.field.retiring.placeholder"));
        retiringField.setWidthFull();

        operationsGroup = new CheckboxGroup<>(I18n.t("kms.grant.dialog.field.operations"));
        // The operation codes are sent to the server (never the translated labels)
        operationsGroup.setItems("Decrypt", "Encrypt", "GenerateDataKey", "GenerateDataKeyWithoutPlaintext",
                "ReEncryptFrom", "ReEncryptTo", "Sign", "Verify", "GenerateMac", "VerifyMac", "GetPublicKey",
                "DescribeKey", "RetireGrant");
        operationsGroup.setItemLabelGenerator(CreateGrantDialog::operationLabel);
        operationsGroup.setRequired(true);
        operationsGroup.setWidthFull();

        constraintsArea = DialogLayout.tall(new TextArea(I18n.t("kms.grant.dialog.field.constraints")));
        constraintsArea.setPlaceholder(I18n.t("kms.grant.dialog.field.constraints.placeholder"));

        nameField = new TextField(I18n.t("kms.grant.dialog.field.name"));
        nameField.setPlaceholder(I18n.t("kms.grant.dialog.field.name.placeholder"));
        nameField.setWidthFull();

        form.add(keyIdField, nameField, granteeField, retiringField, operationsGroup, constraintsArea);
        form.setColspan(keyIdField, 2);
        form.setColspan(operationsGroup, 2);
        form.setColspan(constraintsArea, 2);
        addContent(form);
    }

    @Override
    protected boolean onOk() {
        String grantee = granteeField.getValue();
        if (!StringUtils.hasText(grantee)) {
            append(I18n.t("kms.grant.dialog.field.grantee.required"));
            return false;
        }
        if (!grantee.matches("^wrn:wams:iam::\\d+:.*")) {
            append(I18n.t("kms.grant.dialog.field.grantee.invalid"));
            return false;
        }

        String retiring = retiringField.getValue();
        if (StringUtils.hasText(retiring) && !retiring.matches("^wrn:wams:iam::\\d+:.*")) {
            append(I18n.t("kms.grant.dialog.field.retiring.invalid"));
            return false;
        }

        if (operationsGroup.getSelectedItems().isEmpty()) {
            append(I18n.t("kms.grant.dialog.field.operations.required"));
            return false;
        }
        List<String> operations = new ArrayList<>(operationsGroup.getSelectedItems());

        String constraintsText = constraintsArea.getValue();
        KmsDtos.CreateGrantRequest.GrantConstraints constraints = null;
        if (StringUtils.hasText(constraintsText)) {
            try {
                Map<String, Object> constraintsMap = objectMapper.readValue(constraintsText, new TypeReference<>() {
                });
                constraints = KmsDtos.CreateGrantRequest.GrantConstraints.builder()
                        .encryptionContextSubset((Map<String, String>) constraintsMap.get("encryptionContextSubset"))
                        .encryptionContextEquals((Map<String, String>) constraintsMap.get("encryptionContextEquals"))
                        .build();
            } catch (Exception e) {
                append(I18n.t("kms.grant.dialog.field.constraints.invalid", e.getMessage()));
                return false;
            }
        }

        String name = nameField.getValue();
        if (StringUtils.hasText(name) && name.length() > 128) {
            append(I18n.t("kms.grant.dialog.field.name.too.long"));
            return false;
        }

        try {
            KmsDtos.CreateGrantRequest request = KmsDtos.CreateGrantRequest.builder()
                    .keyId(keyId)
                    .granteePrincipal(grantee)
                    .retiringPrincipal(StringUtils.hasText(retiring) ? retiring : null)
                    .operations(operations)
                    .constraints(constraints)
                    .name(StringUtils.hasText(name) ? name : null)
                    .build();
            ResponseEntity<KmsDtos.CreateGrantResponse> response = kmsApiService.createGrant(keyId, request);
            if (response.getStatusCode().is2xxSuccessful()) {
                append(I18n.t("kms.grant.dialog.create.success"));
                return true;
            } else {
                append(I18n.t("kms.grant.dialog.create.failed", response.getStatusCode()));
                return false;
            }
        } catch (FeignException ex) {
            append(KmsErrorMessages.of(ex));
        } catch (Exception e) {
            append(I18n.t("kms.grant.dialog.create.failed", e.getMessage()));
        }

        return false;
    }
}