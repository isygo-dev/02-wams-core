package eu.isygoit.ui.common.dialog;

import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.server.VaadinService;
import eu.isygoit.dto.data.TenantDto;
import eu.isygoit.remote.ims.TenantLookupService;
import eu.isygoit.util.SecurityUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tenant combo of the dialogs: the value is the tenant code, the name is displayed.
 * Only a super admin (administrator of the super tenant) can change it; for anyone else it is read only
 * and shows the tenant of the user.
 */
@Slf4j
public final class TenantSelector extends ComboBox<String> {

    private final Map<String, String> namesByCode = new LinkedHashMap<>();
    private final boolean editable;

    private TenantSelector(String label) {
        super(label);
        String currentTenant = SecurityUtils.getCurrentTenant();
        editable = SecurityUtils.isSuperAdmin();

        setWidthFull();
        setClearButtonVisible(true);
        setItemLabelGenerator(value -> namesByCode.getOrDefault(value, value));
        loadTenants();

        String ownValue = currentTenant;
        if (editable) {
            ownValue = namesByCode.entrySet().stream()
                    .filter(entry -> entry.getValue().equalsIgnoreCase(currentTenant))
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElse(currentTenant);
        }
        setItems(new ArrayList<>(namesByCode.keySet()));
        select(this, ownValue);
        setReadOnly(false);
    }

    public static ComboBox<String> create(String label) {
        return new TenantSelector(label);
    }

    /**
     * Selects a stored tenant value, adding it to the items when it is not a known code.
     * The value is kept as stored.
     */
    public static void select(ComboBox<String> combo, String tenant) {
        if (!StringUtils.hasText(tenant)) {
            combo.clear();
            return;
        }
        List<String> items = new ArrayList<>(combo.getListDataView().getItems().toList());
        if (!items.contains(tenant)) {
            items.add(tenant);
            combo.setItems(items);
        }
        combo.setValue(tenant);
    }

    /**
     * A dialog can make the combo read only, but cannot make it editable for a user who is not a super admin.
     */
    @Override
    public void setReadOnly(boolean readOnly) {
        super.setReadOnly(readOnly || !editable);
    }

    private void loadTenants() {
        try {
            TenantLookupService service = VaadinService.getCurrent().getInstantiator()
                    .getOrCreate(TenantLookupService.class);
            if (editable) {
                List<TenantDto> tenants = service.findAllList().getBody();
                if (tenants != null) {
                    tenants.forEach(this::register);
                }
            } else {
                register(service.getByName().getBody());
            }
        } catch (Exception e) {
            // The dialog stays usable: the current value is shown as is
            log.warn("Unable to load the tenants from IMS: {}", e.getMessage());
        }
    }

    private void register(TenantDto tenant) {
        if (tenant != null && StringUtils.hasText(tenant.getCode()) && StringUtils.hasText(tenant.getName())) {
            namesByCode.put(tenant.getCode(), tenant.getName());
        }
    }
}
