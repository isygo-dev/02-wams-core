package eu.isygoit.ui.kms.views.common;

import com.vaadin.flow.router.Route;
import com.vaadin.flow.spring.annotation.RouteScope;
import com.vaadin.flow.spring.annotation.SpringComponent;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsErrorCatalogService;
import eu.isygoit.ui.common.component.PageHeader;
import eu.isygoit.ui.common.component.RowCard;
import eu.isygoit.ui.common.component.RowCardList;
import eu.isygoit.ui.common.view.ManagementVerticalView;
import eu.isygoit.ui.kms.layout.KmsMainLayout;
import jakarta.annotation.security.PermitAll;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Catalog of the error codes of the KMS API: what each code means and how to fix it (developer help).
 */
@SpringComponent
@RouteScope
@Route(value = "kms/errors", layout = KmsMainLayout.class)
@PermitAll
public class ErrorCatalogView extends ManagementVerticalView {

    private final RowCardList<Map<String, Object>> list = new RowCardList<>();

    @Autowired
    public ErrorCatalogView(KmsErrorCatalogService catalogService) {
        setSizeFull();
        setPadding(true);
        setSpacing(true);

        add(new PageHeader("kms.errors.title", "kms.errors.subtitle"));

        list.setWidthFull();
        list.emptyText(I18n.t("kms.errors.title"));
        list.cardFactory(entry -> RowCard.create()
                .title(String.valueOf(entry.get("code")))
                .tag(KmsEnumTag.ofLabel("HTTP " + entry.get("httpStatus"), "UNKNOWN"))
                .fact(I18n.t("kms.errors.column.meaning"), String.valueOf(entry.get("meaning")))
                .fact(I18n.t("kms.errors.column.hint"), String.valueOf(entry.get("hint"))));
        add(list);

        List<Map<String, Object>> entries = new ArrayList<>();
        try {
            var response = catalogService.catalog();
            if (response.getBody() != null) {
                entries = response.getBody();
            }
        } catch (Exception e) {
            list.emptyText(I18n.t("kms.errors.load.failed", e.getMessage()));
        }
        list.setItems(entries);
    }

    @Override
    public String getPageTitle() {
        return I18n.t("kms.errors.title");
    }
}
