package eu.isygoit.ui.kms.views.common;

import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.spring.annotation.RouteScope;
import com.vaadin.flow.spring.annotation.SpringComponent;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsErrorCatalogService;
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

    private final Grid<Map<String, Object>> grid = new Grid<>();

    @Autowired
    public ErrorCatalogView(KmsErrorCatalogService catalogService) {
        setSizeFull();
        setPadding(true);
        setSpacing(true);

        add(new H2(I18n.tWithDefault("kms.errors.title", "Error catalog")));
        add(new Paragraph(I18n.tWithDefault("kms.errors.subtitle",
                "Codes returned by the KMS API (field \"code\" of the error body), what they mean and how to fix them.")));

        grid.addColumn(e -> String.valueOf(e.get("code")))
                .setHeader(I18n.tWithDefault("kms.errors.column.code", "Code")).setAutoWidth(true).setSortable(true);
        grid.addColumn(e -> String.valueOf(e.get("httpStatus")))
                .setHeader(I18n.tWithDefault("kms.errors.column.status", "HTTP status")).setAutoWidth(true);
        grid.addColumn(e -> String.valueOf(e.get("meaning")))
                .setHeader(I18n.tWithDefault("kms.errors.column.meaning", "Meaning")).setFlexGrow(2);
        grid.addColumn(e -> String.valueOf(e.get("hint")))
                .setHeader(I18n.tWithDefault("kms.errors.column.hint", "How to fix")).setFlexGrow(3);
        grid.setSizeFull();
        add(grid);

        List<Map<String, Object>> entries = new ArrayList<>();
        try {
            var response = catalogService.catalog();
            if (response.getBody() != null) {
                entries = response.getBody();
            }
        } catch (Exception e) {
            add(new Paragraph(I18n.tWithDefault("kms.errors.load.failed", "The error catalog could not be loaded: {0}", e.getMessage())));
        }
        grid.setItems(entries);
    }

    @Override
    public String getPageTitle() {
        return I18n.tWithDefault("kms.errors.title", "Error catalog");
    }
}
