package eu.isygoit.ui.kms.views.dashbord;

import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.progressbar.ProgressBar;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsQuotaService;

import java.util.Map;

/**
 * Quota usage of the tenant (keys, aliases, grants); hidden for users who cannot read it (tenant administrators only).
 */
public class QuotaPanel extends VerticalLayout {

    public QuotaPanel(KmsQuotaService quotaService) {
        setPadding(true);
        setSpacing(false);
        add(new H3(I18n.tWithDefault("kms.quota.title", "Quotas")));
        try {
            Map<String, Object> body = quotaService.usage().getBody();
            if (body == null) {
                setVisible(false);
                return;
            }
            addLine(I18n.tWithDefault("kms.quota.keys", "Keys"), body.get("keys"));
            addLine(I18n.tWithDefault("kms.quota.aliases", "Aliases"), body.get("aliases"));
            addLine(I18n.tWithDefault("kms.quota.grants", "Grants"), body.get("grants"));
        } catch (Exception e) {
            // not an administrator, or the quota endpoint is not available: nothing to show
            setVisible(false);
        }
    }

    @SuppressWarnings("unchecked")
    private void addLine(String label, Object entry) {
        if (!(entry instanceof Map)) {
            return;
        }
        Map<String, Object> usage = (Map<String, Object>) entry;
        long used = usage.get("used") instanceof Number n ? n.longValue() : 0L;
        long limit = usage.get("limit") instanceof Number n ? n.longValue() : 0L;
        String text = limit > 0
                ? label + ": " + used + " / " + limit
                : label + ": " + used + " (" + I18n.tWithDefault("kms.quota.unlimited", "no limit") + ")";
        add(new Span(text));
        if (limit > 0) {
            ProgressBar bar = new ProgressBar(0, limit, Math.min(used, limit));
            bar.setWidth("300px");
            add(bar);
        }
    }
}
