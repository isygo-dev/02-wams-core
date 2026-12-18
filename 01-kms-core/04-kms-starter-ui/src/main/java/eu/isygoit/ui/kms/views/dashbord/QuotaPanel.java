package eu.isygoit.ui.kms.views.dashbord;

import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.kms.KmsQuotaService;
import eu.isygoit.ui.common.component.StatCard;

import java.util.Map;

/**
 * Quota usage of the tenant (keys, aliases, grants) as stat cards, in the look of the key statistics; hidden for users
 * who cannot read it (tenant administrators only).
 */
public class QuotaPanel extends VerticalLayout {

    public QuotaPanel(KmsQuotaService quotaService) {
        setSpacing(true);
        setPadding(false);
        setWidthFull();
        try {
            Map<String, Object> body = quotaService.usage().getBody();
            if (body == null) {
                setVisible(false);
                return;
            }
            add(new H3(I18n.t("kms.quota.title")));

            VerticalLayout group = new VerticalLayout();
            group.setSpacing(false);
            group.setPadding(false);
            group.addClassName("kms-parta-stats-group");
            Span header = new Span(I18n.t("kms.quota.title"));
            header.addClassName("kms-parta-stats-group__title");
            group.add(header);

            HorizontalLayout row = new HorizontalLayout();
            row.setWidthFull();
            row.setSpacing(true);
            row.addClassName("kms-parta-stats-wrap");
            row.add(card(VaadinIcon.KEY, I18n.t("kms.quota.keys"), body.get("keys")),
                    card(VaadinIcon.TAG, I18n.t("kms.quota.aliases"), body.get("aliases")),
                    card(VaadinIcon.SHARE, I18n.t("kms.quota.grants"), body.get("grants")));
            group.add(row);

            VerticalLayout container = new VerticalLayout();
            container.setWidthFull();
            container.setSpacing(false);
            container.setPadding(false);
            container.addClassName("kms-parta-stats-groups");
            container.add(group);
            add(container);
        } catch (Exception e) {
            // not an administrator, or the quota endpoint is not available: nothing to show
            setVisible(false);
        }
    }

    @SuppressWarnings("unchecked")
    private StatCard card(VaadinIcon icon, String label, Object entry) {
        long used = 0;
        long limit = 0;
        if (entry instanceof Map) {
            Map<String, Object> usage = (Map<String, Object>) entry;
            used = usage.get("used") instanceof Number n ? n.longValue() : 0L;
            limit = usage.get("limit") instanceof Number n ? n.longValue() : 0L;
        }
        String value = limit > 0 ? used + " / " + limit : String.valueOf(used);
        StatCard.Variant variant = limit > 0 && used * 10 >= limit * 9 ? StatCard.Variant.WARNING : StatCard.Variant.NEUTRAL;
        return new StatCard(icon, variant, label, value,
                limit > 0 ? null : I18n.t("kms.quota.unlimited"));
    }
}
