package eu.isygoit.ui.plan.common;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.enums.IEnumLogLevel;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.i18n.I18n;
import eu.isygoit.ui.common.component.EnumTags;

import java.util.Locale;

/**
 * Plan entry point to the shared enum tag renderer ({@link EnumTags}): job statuses and log levels are shown as
 * the same coloured, translated tags as every other module. The tone of a tag is chosen by passing the name of
 * a constant the shared renderer already knows (for example {@code SUCCESS} for green), so no plan specific CSS
 * is needed.
 *
 * <ul>
 *   <li>SUCCEEDED: success</li>
 *   <li>FAILED: danger</li>
 *   <li>INFEASIBLE, STOPPING: warning</li>
 *   <li>CANCELLED: neutral</li>
 *   <li>CREATED, ACCEPTED, VALIDATING, NORMALIZING, SOLVING: info</li>
 * </ul>
 */
public final class PlanEnumTag {

    private static final EnumTags TAGS = new EnumTags("plan.enum", null);

    private PlanEnumTag() {
    }

    /**
     * Translated, coloured tag of a job status; {@code null} when the status is missing.
     */
    public static Span ofStatus(IEnumJobStatusCode.Types status) {
        if (status == null) {
            return null;
        }
        String label = statusLabel(status);
        Span tag = TAGS.ofLabel(label, statusTone(status));
        tag.getElement().setAttribute("title", label);
        return tag;
    }

    /**
     * Status tag preceded by a blinking dot while the job is being computed (see
     * {@link PlanJobStatusRules#isActive}); the plain tag otherwise.
     */
    public static Span ofStatusLive(IEnumJobStatusCode.Types status) {
        Span tag = ofStatus(status);
        if (tag == null || !PlanJobStatusRules.isActive(status)) {
            return tag;
        }
        Span dot = new Span();
        dot.addClassNames("plan-job-live-dot", "plan-job-live-dot--" + status.name().toLowerCase(java.util.Locale.ROOT));
        dot.getElement().setAttribute("title", statusLabel(status));
        Span wrapper = new Span(dot, tag);
        wrapper.addClassName("plan-job-status");
        return wrapper;
    }

    /**
     * Translated job status ({@code plan.ui.status.*}); a dash when missing.
     */
    public static String statusLabel(IEnumJobStatusCode.Types status) {
        return status == null ? "-" : I18n.t("plan.ui.status." + status.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Translated, coloured tag of a log level.
     */
    public static Span ofLevel(IEnumLogLevel.Types level) {
        if (level == null) {
            return null;
        }
        String label = levelLabel(level);
        Span tag = TAGS.ofLabel(label, levelTone(level));
        tag.getElement().setAttribute("title", label);
        return tag;
    }

    /**
     * Translated log level ({@code plan.ui.log.level.*}); a dash when missing.
     */
    public static String levelLabel(IEnumLogLevel.Types level) {
        return level == null ? "-" : I18n.t("plan.ui.log.level." + level.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Translated solver status ({@code plan.ui.solver.status.*}); a dash when missing.
     */
    public static String solverStatusLabel(IEnumSolverStatus.Types status) {
        return status == null ? "-" : I18n.t("plan.ui.solver.status." + status.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Translated label of a known solver engine or engine selection; unknown engine identifiers remain unchanged.
     */
    public static String engineLabel(String engine) {
        if (engine == null) {
            return null;
        }
        return switch (engine.trim().toLowerCase(Locale.ROOT)) {
            case SolverOptions.ENGINE_CP_SAT, "cp-sat", "cpsat" -> I18n.t("plan.ui.job.engine.cp_sat");
            case SolverOptions.ENGINE_TIMEFOLD -> I18n.t("plan.ui.job.engine.timefold");
            case SolverOptions.ENGINE_AUTO -> I18n.t("plan.ui.job.engine.auto");
            case "try_both" -> I18n.t("plan.ui.job.engine.try_both");
            default -> engine;
        };
    }

    /**
     * Translated label of a solver progress phase; unknown phase values remain unchanged.
     */
    public static String progressPhaseLabel(String phase) {
        if (phase == null || phase.isBlank()) {
            return "-";
        }
        return switch (phase.trim().toUpperCase(Locale.ROOT)) {
            case "BUILD" -> I18n.t("plan.ui.progress.phase.build");
            case "SEARCH" -> I18n.t("plan.ui.progress.phase.search");
            case "TIER_FIXING" -> I18n.t("plan.ui.progress.phase.tier.fixing");
            default -> phase;
        };
    }

    /**
     * Read-only detail field (icon, label, any component) laid out like the shared details dialogs.
     */
    public static Component detailField(VaadinIcon icon, String label, Component value) {
        return TAGS.detailField(icon, label, value);
    }

    private static String statusTone(IEnumJobStatusCode.Types status) {
        return switch (status) {
            case SUCCEEDED -> "SUCCESS";
            case FAILED -> "FAILED";
            case INFEASIBLE, STOPPING -> "WARNING";
            case CANCELLED -> "CLOSED";
            case CREATED, ACCEPTED, VALIDATING, NORMALIZING, SOLVING -> "ASSIGNED";
        };
    }

    private static String levelTone(IEnumLogLevel.Types level) {
        return switch (level) {
            case ERROR -> "FAILED";
            case WARN -> "WARNING";
            case INFO -> "ASSIGNED";
            case DEBUG, TRACE -> "NONE";
        };
    }
}
