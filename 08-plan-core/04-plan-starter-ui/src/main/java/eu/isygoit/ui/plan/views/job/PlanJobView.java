package eu.isygoit.ui.plan.views.job;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.Tabs;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.shared.Registration;
import com.vaadin.flow.spring.annotation.RouteScope;
import com.vaadin.flow.spring.annotation.SpringComponent;
import eu.isygoit.async.ContextAwareAsync;
import eu.isygoit.dto.data.PlanJobMinDto;
import eu.isygoit.dto.data.PlanJobStatusDto;
import eu.isygoit.dto.data.PlanJobSummaryDto;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.dto.response.UnassignedTask;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.plan.PlanFeignService;
import eu.isygoit.ui.common.component.FloatingRefreshButton;
import eu.isygoit.ui.common.component.PageHeader;
import eu.isygoit.ui.common.dialog.DialogLayout;
import eu.isygoit.ui.common.notification.AppNotifications;
import eu.isygoit.ui.common.view.ManagementVerticalView;
import eu.isygoit.ui.plan.common.*;
import eu.isygoit.ui.plan.layout.PlanMainLayout;
import jakarta.annotation.security.PermitAll;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Full page of one planning job (route {@code plan/job/:id}): lightweight live status, request and response
 * inspection, plus the same status-gated actions as the jobs list.
 *
 * <p><b>Polling.</b> While the job is not finished the page polls its status every few seconds. The UI-wide poll
 * interval is shared by the whole UI, so this view sets it only while it is attached and the job is running,
 * removes its own poll listener and resets the interval on detach (and only when it was the one that set it),
 * so a stale instance can never leave polling switched on. Request and result payloads are loaded only when the
 * corresponding tab is opened or the user explicitly asks to load the full response.
 */
@Slf4j
@SpringComponent
@RouteScope
@Route(value = "plan/job", layout = PlanMainLayout.class)
@PermitAll
public class PlanJobView extends ManagementVerticalView implements HasUrlParameter<String> {

    private static final int POLL_INTERVAL_MILLIS = 3000;

    private final PlanFeignService service;
    private final ObjectMapper objectMapper;
    private final PlanJobActions actions;
    private final Div infoHolder = new Div();
    private final Div requestHolder = new Div();
    private final Div responseHolder = new Div();
    private final Div responseSummaryHolder = new Div();
    private final Div overviewPanel = new Div();
    private final Div requestPanel = new Div();
    private final Div responsePanel = new Div();
    private final HorizontalLayout actionsBar = new HorizontalLayout();
    private final Tabs contentTabs;
    private final PlanJsonEditor requestText;
    private final PlanJsonEditor resultText;
    private final Button loadRequestButton;
    private final Button loadResultButton;
    private final Span requestMessage = new Span();
    private final Span resultMessage = new Span();
    private final Tab overviewTab;
    private final Tab requestTab;
    private final Tab responseTab;
    private final AtomicBoolean loading = new AtomicBoolean();
    private final AtomicBoolean requestLoading = new AtomicBoolean();
    private final AtomicBoolean summaryLoading = new AtomicBoolean();
    private final AtomicBoolean resultLoading = new AtomicBoolean();
    private Long jobId;
    private PlanJobMinDto current;
    private PlanJobStatusDto currentStatus;    private final FloatingRefreshButton refreshButton = new FloatingRefreshButton(this::refreshStatus);
    private boolean requestLoaded;
    private boolean summaryLoaded;
    private boolean resultLoaded;
    private Registration pollRegistration;
    private UI pollUi;
    @Autowired
    public PlanJobView(PlanFeignService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
        this.actions = new PlanJobActions(service, objectMapper);
        this.requestText = new PlanJsonEditor(objectMapper, I18n.t("plan.ui.job.request.json"), null, true);
        this.resultText = new PlanJsonEditor(objectMapper, I18n.t("plan.ui.result.title"), null, true);
        this.loadRequestButton = button("plan.ui.job.request.load", VaadinIcon.FILE_TEXT_O, this::loadRequest);
        this.loadResultButton = button("plan.ui.result.load", VaadinIcon.FILE_TEXT, this::loadResult);
        this.overviewTab = new Tab(I18n.t("plan.ui.job.tab.overview"));
        this.requestTab = new Tab(I18n.t("plan.ui.job.tab.request"));
        this.responseTab = new Tab(I18n.t("plan.ui.job.tab.response"));
        this.contentTabs = new Tabs(overviewTab, requestTab, responseTab);
        PlanPush.ensure(UI.getCurrent());

        setSizeFull();
        setPadding(true);
        setSpacing(true);
        addClassName("plan-job-view");
        add(new PageHeader("plan.ui.job.title", "plan.ui.job.subtitle"));

        infoHolder.setWidthFull();
        actionsBar.addClassName("plan-job-actions");
        actionsBar.setWidthFull();

        configurePanels();
        DialogLayout.tall(resultText);
        DialogLayout.tall(requestText);
        loadRequestButton.setEnabled(false);
        loadResultButton.setEnabled(false);

        add(actionsBar, contentTabs, overviewPanel, requestPanel, responsePanel, refreshButton);
        requestPanel.setVisible(false);
        responsePanel.setVisible(false);
        contentTabs.addSelectedChangeListener(event -> {
            Tab selected = event.getSelectedTab();
            overviewPanel.setVisible(selected == overviewTab);
            requestPanel.setVisible(selected == requestTab);
            responsePanel.setVisible(selected == responseTab);
            if (selected == requestTab) {
                loadRequest();
            } else if (selected == responseTab) {
                loadResultSummary();
            }
        });
    }

    @Override
    public String getPageTitle() {
        return I18n.t("plan.ui.job.title");
    }

    @Override
    public void setParameter(BeforeEvent event, String parameter) {
        Long parsed;
        try {
            parsed = Long.valueOf(parameter == null ? "" : parameter.trim());
        } catch (NumberFormatException exception) {
            AppNotifications.error(I18n.t("plan.ui.job.id.invalid"));
            return;
        }
        if (!parsed.equals(jobId)) {
            stopPolling();
            loading.set(false);
            current = null;
            currentStatus = null;
            requestLoaded = false;
            summaryLoaded = false;
            resultLoaded = false;
            requestLoading.set(false);
            summaryLoading.set(false);
            resultLoading.set(false);
            loadRequestButton.setEnabled(true);
            loadResultButton.setEnabled(false);
            contentTabs.setSelectedTab(overviewTab);
            requestText.setValue("");
            resultText.setValue("");
            infoHolder.removeAll();
            actionsBar.removeAll();
            requestMessage.setText("");
            resultMessage.setText("");
            responseSummaryHolder.removeAll();
        }
        jobId = parsed;
        refreshStatus();
    }

    private void refreshStatus() {
        if (jobId == null || !loading.compareAndSet(false, true)) {
            return;
        }
        UI ui = getUI().orElseGet(UI::getCurrent);
        Long requested = jobId;
        refreshButton.setLoading(true);
        ContextAwareAsync.supplyAsync(() -> service.getStatus(requested)).whenComplete((response, failure) -> ui.access(() -> {
            if (!requested.equals(jobId)) {
                return;
            }
            loading.set(false);
            refreshButton.setLoading(false);
            if (failure != null) {
                log.error("Unable to load plan job {}", requested, failure);
                AppNotifications.error(I18n.t("plan.ui.job.load.error") + " " + PlanErrors.describe(failure));
                stopPolling();
            } else if (response == null || !response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                AppNotifications.error(I18n.t("plan.ui.job.load.error"));
                stopPolling();
            } else {
                apply(response.getBody());
            }
        }));
    }

    private void apply(PlanJobStatusDto status) {
        IEnumJobStatusCode.Types previousStatus = current == null ? null : current.getStatus();
        currentStatus = status;
        current = toJobMin(status, current);
        infoHolder.removeAll();
        infoHolder.add(buildInfo(current));
        rebuildActions(current);
        loadResultButton.setEnabled(status.resultAvailable());
        resultMessage.setText(status.resultAvailable() ? "" : I18n.t("plan.ui.result.unavailable"));

        if (PlanJobStatusRules.isTerminal(status.status())) {
            notifyTerminalStatus(previousStatus, status.status());
            stopPolling();
        } else {
            startPolling();
        }
        if (contentTabs.getSelectedTab() == responseTab) {
            loadResultSummary();
        }
    }

    private PlanJobMinDto toJobMin(PlanJobStatusDto status, PlanJobMinDto existing) {
        PlanJobMinDto job = existing == null ? new PlanJobMinDto() : existing;
        job.setId(status.id());
        job.setCode(status.code());
        job.setStatus(status.status());
        job.setEngine(status.engine());
        job.setSubmittedAt(status.submittedAt());
        job.setStartedAt(status.startedAt());
        job.setCompletedAt(status.completedAt());
        job.setErrorCode(status.errorCode());
        job.setMessage(status.message());
        return job;
    }

    private void notifyTerminalStatus(IEnumJobStatusCode.Types previousStatus, IEnumJobStatusCode.Types status) {
        if (previousStatus == null || PlanJobStatusRules.isTerminal(previousStatus)) {
            return;
        }

        switch (status) {
            case SUCCEEDED -> AppNotifications.success(I18n.t("plan.ui.job.terminal.succeeded"));
            case INFEASIBLE -> AppNotifications.warning(I18n.t("plan.ui.job.terminal.infeasible"));
            case CANCELLED -> AppNotifications.warning(I18n.t("plan.ui.job.terminal.cancelled"));
            case FAILED -> AppNotifications.error(I18n.t("plan.ui.job.terminal.failed"));
            default -> {
            }
        }
    }

    private void configurePanels() {
        overviewPanel.setWidthFull();
        requestPanel.setWidthFull();
        responsePanel.setWidthFull();
        overviewPanel.add(infoHolder);
        requestHolder.setWidthFull();
        requestHolder.add(requestMessage, loadRequestButton, requestText);
        requestPanel.add(requestHolder);
        responseSummaryHolder.setWidthFull();
        responseHolder.setWidthFull();
        responseHolder.add(resultMessage, responseSummaryHolder, loadResultButton, resultText);
        responsePanel.add(responseHolder);
    }

    private Div buildInfo(PlanJobMinDto job) {
        Div holder = new Div();
        VerticalLayout stack = DialogLayout.stack();
        VerticalLayout identity = DialogLayout.section(I18n.t("plan.ui.job.details.section.identity"), VaadinIcon.INFO_CIRCLE);
        identity.add(PlanJobInfo.identity(job));
        VerticalLayout timing = DialogLayout.section(I18n.t("plan.ui.job.details.section.timing"), VaadinIcon.CLOCK);
        timing.add(PlanJobInfo.timing(job));
        if (currentStatus != null && currentStatus.progress() != null) {
            PlanJobStatusDto.Progress progress = currentStatus.progress();
            Div progressFields = PlanJobInfo.newGrid();
            PlanJobInfo.addText(progressFields, VaadinIcon.COG, I18n.t("plan.ui.job.progress.phase"),
                    PlanEnumTag.progressPhaseLabel(progress.phase()), false);
            PlanJobInfo.addText(progressFields, VaadinIcon.LIGHTBULB, I18n.t("plan.ui.result.solutionsFound"),
                    String.valueOf(progress.solutions()), false);
            PlanJobInfo.addText(progressFields, VaadinIcon.TIMER, I18n.t("plan.ui.jobs.duration"),
                    PlanFormats.millis(progress.elapsedMs()), false);
            timing.add(progressFields);
        }
        stack.add(identity, timing);
        Div failure = PlanJobInfo.failure(job);
        if (failure != null) {
            VerticalLayout error = DialogLayout.section(I18n.t("plan.ui.job.details.section.error"), VaadinIcon.WARNING);
            error.add(failure);
            stack.add(error);
        }
        holder.add(stack);
        return holder;
    }

    private void showJson(PlanJsonEditor editor, Object value, String errorKey) {
        try {
            editor.setValue(objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(value));
        } catch (JsonProcessingException exception) {
            log.error("Unable to format planning job payload for {}", jobId, exception);
            AppNotifications.error(I18n.t(errorKey));
        }
    }

    private void loadRequest() {
        if (jobId == null || requestLoaded || !requestLoading.compareAndSet(false, true)) {
            return;
        }
        UI ui = getUI().orElseGet(UI::getCurrent);
        Long requested = jobId;
        loadRequestButton.setEnabled(false);
        requestMessage.setText("");
        ContextAwareAsync.supplyAsync(() -> service.getRequest(requested)).whenComplete((response, failure) ->
                ui.access(() -> {
                    if (!requested.equals(jobId)) {
                        return;
                    }
                    requestLoading.set(false);
                    loadRequestButton.setEnabled(true);
                    PlanningRequest request = response == null ? null : response.getBody();
                    if (failure != null) {
                        log.error("Unable to load plan request for {}", requested, failure);
                        requestMessage.setText(I18n.t("plan.ui.job.request.unavailable"));
                        AppNotifications.error(I18n.t("plan.ui.job.request.unavailable") + " "
                                + PlanErrors.describe(failure));
                    } else if (response == null || !response.getStatusCode().is2xxSuccessful() || request == null) {
                        requestMessage.setText(I18n.t("plan.ui.job.request.unavailable"));
                    } else {
                        requestMessage.setText("");
                        showJson(requestText, request, "plan.ui.job.request.unavailable");
                        requestLoaded = true;
                        if (current != null && request.meta() != null) {
                            current.setClientRef(request.meta().clientRef());
                            infoHolder.removeAll();
                            infoHolder.add(buildInfo(current));
                        }
                        loadRequestButton.setEnabled(false);
                    }
                }));
    }

    private void loadResultSummary() {
        if (jobId == null || currentStatus == null || !currentStatus.resultAvailable()
                || summaryLoaded || !summaryLoading.compareAndSet(false, true)) {
            return;
        }
        UI ui = getUI().orElseGet(UI::getCurrent);
        Long requested = jobId;
        ContextAwareAsync.supplyAsync(() -> service.getSummary(requested)).whenComplete((response, failure) ->
                ui.access(() -> {
                    if (!requested.equals(jobId)) {
                        return;
                    }
                    summaryLoading.set(false);
                    PlanJobSummaryDto summary = response == null ? null : response.getBody();
                    if (failure != null) {
                        log.error("Unable to load plan result summary for {}", requested, failure);
                        resultMessage.setText(I18n.t("plan.ui.result.unavailable"));
                        AppNotifications.error(I18n.t("plan.ui.result.unavailable") + " "
                                + PlanErrors.describe(failure));
                    } else if (response == null || !response.getStatusCode().is2xxSuccessful() || summary == null) {
                        resultMessage.setText(I18n.t("plan.ui.result.unavailable"));
                    } else {
                        resultMessage.setText("");
                        responseSummaryHolder.removeAll();
                        responseSummaryHolder.add(buildResultSummary(summary));
                        summaryLoaded = true;
                    }
                }));
    }

    private Div buildResultSummary(PlanJobSummaryDto summary) {
        Div holder = new Div();
        VerticalLayout stack = DialogLayout.stack();
        VerticalLayout section = DialogLayout.section(I18n.t("plan.ui.job.details.section.result"),
                VaadinIcon.BAR_CHART);
        Div fields = PlanJobInfo.newGrid();
        PlanJobInfo.addText(fields, VaadinIcon.FLAG, I18n.t("plan.ui.result.status"),
                PlanEnumTag.solverStatusLabel(summary.resultStatus()), false);
        PlanJobInfo.addText(fields, VaadinIcon.CHECK, I18n.t("plan.ui.result.assignments"),
                String.valueOf(summary.assignmentCount()), false);
        PlanJobInfo.addText(fields, VaadinIcon.WARNING, I18n.t("plan.ui.result.unassigned"),
                String.valueOf(summary.unassignedTaskCount()), false);
        section.add(fields);
        if (!summary.unassignedTasks().isEmpty()) {
            VerticalLayout unassigned = new VerticalLayout();
            unassigned.setPadding(false);
            unassigned.setSpacing(false);
            unassigned.add(new H3(I18n.t("plan.ui.result.unassigned")));
            for (UnassignedTask task : summary.unassignedTasks()) {
                Div item = new Div();
                item.addClassName("plan-job-unassigned-task");
                item.add(new Span(task.taskId() == null ? "" : task.taskId()));
                if (task.reasonCode() != null && !task.reasonCode().isBlank()) {
                    Span reason = new Span(I18n.t("plan.ui.result.unassigned.reason."
                            + task.reasonCode().toLowerCase(Locale.ROOT)));
                    reason.addClassName("plan-job-unassigned-task__reason");
                    item.add(reason);
                }
                if (task.suggestion() != null && !task.suggestion().isBlank()) {
                    Span suggestion = new Span(I18n.t("plan.ui.result.unassigned.suggestion") + ": "
                            + task.suggestion());
                    suggestion.addClassName("plan-job-unassigned-task__suggestion");
                    item.add(suggestion);
                }
                unassigned.add(item);
            }
            section.add(unassigned);
        }
        stack.add(section);
        holder.add(stack);
        return holder;
    }

    private void loadResult() {
        if (jobId == null || currentStatus == null || !currentStatus.resultAvailable()
                || resultLoaded || !resultLoading.compareAndSet(false, true)) {
            return;
        }
        UI ui = getUI().orElseGet(UI::getCurrent);
        Long requested = jobId;
        loadResultButton.setEnabled(false);
        ContextAwareAsync.supplyAsync(() -> service.getResult(requested)).whenComplete((response, failure) ->
                ui.access(() -> {
                    if (!requested.equals(jobId)) {
                        return;
                    }
                    resultLoading.set(false);
                    loadResultButton.setEnabled(true);
                    SolveResult result = response == null ? null : response.getBody();
                    if (failure != null) {
                        log.error("Unable to load plan result for {}", requested, failure);
                        resultMessage.setText(I18n.t("plan.ui.result.unavailable"));
                        AppNotifications.error(I18n.t("plan.ui.result.unavailable") + " "
                                + PlanErrors.describe(failure));
                    } else if (response == null || !response.getStatusCode().is2xxSuccessful() || result == null) {
                        resultMessage.setText(I18n.t("plan.ui.result.unavailable"));
                    } else {
                        resultMessage.setText("");
                        showJson(resultText, result, "plan.ui.result.load.error");
                        resultLoaded = true;
                        loadResultButton.setEnabled(false);
                    }
                }));
    }

    private void rebuildActions(PlanJobMinDto job) {
        actionsBar.removeAll();
        IEnumJobStatusCode.Types status = job.getStatus();

        if (PlanJobStatusRules.isExportable(status) && currentStatus != null && currentStatus.resultAvailable()) {
            Button result = button("plan.ui.result.load", VaadinIcon.FILE_TEXT, () -> {
                contentTabs.setSelectedTab(responseTab);
                loadResultSummary();
                loadResult();
            });
            result.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
            actionsBar.add(result);
        }
        if (PlanJobStatusRules.isEditable(status)) {
            actionsBar.add(button("plan.ui.action.edit", VaadinIcon.EDIT, () -> actions.openEdit(job, () -> {
                requestLoaded = false;
                requestText.setValue("");
                loadRequestButton.setEnabled(true);
                refreshStatus();
                if (contentTabs.getSelectedTab() == requestTab) {
                    loadRequest();
                }
            })));
        }
        actionsBar.add(button("plan.ui.action.clone", VaadinIcon.COPY, () -> actions.openClone(job, this::openList)));
        actionsBar.add(button("plan.ui.logs.open", VaadinIcon.FILE_TEXT_O, () -> actions.openLogs(job.getId())));
        if (PlanJobStatusRules.isStoppable(status)) {
            actionsBar.add(button("plan.ui.action.stop", VaadinIcon.STOP,
                    () -> actions.confirmStop(job, this::refreshStatus, null)));
        }
        if (PlanJobStatusRules.isCancellable(status)) {
            actionsBar.add(button("plan.ui.action.cancel", VaadinIcon.CLOSE_CIRCLE_O,
                    () -> actions.confirmCancel(job, this::refreshStatus, null)));
        }
        if (PlanJobStatusRules.isExportable(status)) {
            actionsBar.add(button("plan.ui.action.export", VaadinIcon.DOWNLOAD, () -> actions.exportResult(job)));
        }
        if (PlanJobStatusRules.isDeletable(status)) {
            Button delete = button("plan.ui.action.delete", VaadinIcon.TRASH,
                    () -> actions.confirmDelete(job, this::openList, null));
            delete.addThemeVariants(ButtonVariant.LUMO_ERROR);
            actionsBar.add(delete);
        }
    }

    private Button button(String labelKey, VaadinIcon icon, Runnable onClick) {
        Button button = new Button(I18n.t(labelKey), icon.create());
        button.addClickListener(event -> onClick.run());
        return button;
    }

    private void openList() {
        getUI().ifPresent(ui -> ui.navigate("plan/jobs"));
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        if (current != null && !PlanJobStatusRules.isTerminal(current.getStatus())) {
            startPolling();
        }
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        stopPolling();
        super.onDetach(detachEvent);
    }

    private void startPolling() {
        if (pollRegistration != null) {
            return;
        }
        UI ui = getUI().orElse(null);
        if (ui == null) {
            return;   // not attached yet: onAttach starts it
        }
        pollUi = ui;
        pollRegistration = ui.addPollListener(event -> {
            if (isAttached()) {
                refreshStatus();
            }
        });
        ui.setPollInterval(POLL_INTERVAL_MILLIS);
    }

    private void stopPolling() {
        if (pollRegistration == null) {
            return;
        }
        pollRegistration.remove();
        pollRegistration = null;
        if (pollUi != null) {
            pollUi.setPollInterval(-1);
            pollUi = null;
        }
    }

    // ══════════════════════════════════════════════════════════════
    //  Actions (same gating as the cards)
    // ══════════════════════════════════════════════════════════════




}
