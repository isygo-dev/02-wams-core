package eu.isygoit.ui.dms.views.linkedFile;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.spring.annotation.RouteScope;
import com.vaadin.flow.spring.annotation.SpringComponent;
import eu.isygoit.dto.common.LinkedFileResponseDto;
import eu.isygoit.dto.common.PaginatedResponseDto;
import eu.isygoit.dto.data.CategoryDto;
import eu.isygoit.i18n.I18n;
import eu.isygoit.remote.dms.CategoryService;
import eu.isygoit.remote.dms.LinkedFileService;
import eu.isygoit.ui.common.view.AbstractPaginatedView;
import eu.isygoit.ui.dms.layout.DmsMainLayout;
import eu.isygoit.ui.dms.views.linkedFile.dialog.UploadLinkedFileDialog;
import jakarta.annotation.security.PermitAll;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@SpringComponent
@RouteScope
@Route(value = "dms/linked-files", layout = DmsMainLayout.class)
@PermitAll
public class LinkedFileManagementView extends AbstractPaginatedView<LinkedFileResponseDto> {
    private final LinkedFileService linkedFileService;
    private final CategoryService categoryService;
    private final Button clearFiltersButton = new Button(I18n.t("dms.linkedfile.view.clear.filters"), new Icon(VaadinIcon.ERASER));
    private final TextField tagsField = new TextField();
    private final ComboBox<String> categoryFilterComboBox = new ComboBox<>();

    private boolean suppressFilterEvents = false;
    private String currentTenant;
    private final boolean directUploadEnabled;
    private final long maximumDirectUploadFileSize;

    @Autowired
    public LinkedFileManagementView(LinkedFileService linkedFileService,
                                    CategoryService categoryService,
                                    @Value("${app.dms.presigned-upload.enabled:false}") boolean directUploadEnabled,
                                    @Value("${app.dms.local-storage:true}") boolean localStorage,
                                    @Value("${app.dms.presigned-upload.max-file-size-bytes:5368709120}") long maximumDirectUploadFileSize) {
        this.linkedFileService = linkedFileService;
        this.categoryService = categoryService;
        this.directUploadEnabled = directUploadEnabled && !localStorage;
        this.maximumDirectUploadFileSize = maximumDirectUploadFileSize;
        this.pageSize = 10;

        // Get tenant from security context or use default
        this.currentTenant = getTenant();

        initPaginatedView();
        createButton.setIcon(new Icon(VaadinIcon.UPLOAD));
        createButton.setTooltipText(I18n.t("dms.linkedfile.view.upload.tooltip"));
    }

    @Override
    public String getPageTitle() {
        return I18n.t("dms.linkedfile.view.title");
    }

    // ─── Data ────────────────────────────────────────────────────────────────

    @Override
    protected PaginatedResponseDto<LinkedFileResponseDto> fetchPage(int page, int size) {
        String query = StringUtils.hasText(searchField.getValue()) ? searchField.getValue().trim() : null;
        String tags = StringUtils.hasText(tagsField.getValue())
                ? java.util.Arrays.stream(tagsField.getValue().split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining(","))
                : null;
        String category = StringUtils.hasText(categoryFilterComboBox.getValue())
                ? categoryFilterComboBox.getValue().trim() : null;
        ResponseEntity<PaginatedResponseDto<LinkedFileResponseDto>> response =
                linkedFileService.searchPage(query, tags, category, page, size);
        if (response.getBody() == null) {
            throw new IllegalStateException("Document service returned an empty page response");
        }
        return response.getBody();
    }

    /**
     * All filters are applied by the document service as part of the paged query.
     */
    @Override
    protected boolean matchesSearch(LinkedFileResponseDto item, String search) {
        return true;
    }

    /**
     * Re-query the backend so search results and page totals remain consistent.
     */
    @Override
    protected void onSearchChanged() {
        if (!suppressFilterEvents) {
            loadPage(0);
        }
    }

    /**
     * Re-query the backend after a filter change or upload.
     */
    private void reloadFromBackend() {
        if (suppressFilterEvents) {
            return;
        }
        loadPage(0);
    }

    /**
     * Floating refresh button: re-query the backend, keeping current page and filters.
     */
    @Override
    protected void onRefreshRequested() {
        if (suppressFilterEvents) {
            return;
        }
        refresh();
    }

    private void clearFilters() {
        suppressFilterEvents = true;
        try {
            searchField.clear();
            tagsField.clear();
            categoryFilterComboBox.clear();
        } finally {
            suppressFilterEvents = false;
        }
        reloadFromBackend();
    }

    // ─── Rendering ───────────────────────────────────────────────────────────

    @Override
    protected Component renderItem(LinkedFileResponseDto item) {
        return new LinkedFileCard(this, linkedFileService, item, this::reloadFromBackend);
    }

    @Override
    protected boolean configureGrid(Grid<LinkedFileResponseDto> grid) {
        grid.addColumn(LinkedFileResponseDto::getOriginalFileName)
                .setHeader(I18n.t("dms.linkedfile.table.name")).setAutoWidth(true).setFlexGrow(1);
        grid.addColumn(LinkedFileResponseDto::getCode)
                .setHeader(I18n.t("dms.linkedfile.table.code")).setAutoWidth(true);
        grid.addColumn(LinkedFileResponseDto::getPath)
                .setHeader(I18n.t("dms.linkedfile.card.path")).setAutoWidth(true).setFlexGrow(1);
        // Single String category in LinkedFileResponseDto.
        grid.addColumn(file -> file.getFileCategory() == null ? "" : file.getFileCategory())
                .setHeader(I18n.t("dms.linkedfile.card.categories")).setAutoWidth(true);
        addCardActionsColumn(grid);
        return true;
    }

    @Override
    protected void openCreateDialog() {
        new UploadLinkedFileDialog(this, linkedFileService, categoryService, directUploadEnabled,
                maximumDirectUploadFileSize, this::reloadFromBackend).open();
    }

    // ─── Toolbar ─────────────────────────────────────────────────────────────

    @Override
    protected List<Component> buildToolbarFilters() {
        loadCategories();

        tagsField.setPlaceholder(I18n.t("dms.linkedfile.view.tags.placeholder"));
        tagsField.setClearButtonVisible(true);
        tagsField.setValueChangeMode(ValueChangeMode.LAZY);
        tagsField.setWidth("220px");
        tagsField.addValueChangeListener(e -> reloadFromBackend());

        categoryFilterComboBox.setPlaceholder(I18n.t("dms.linkedfile.view.category.placeholder"));
        categoryFilterComboBox.setClearButtonVisible(true);
        categoryFilterComboBox.setWidth("200px");
        categoryFilterComboBox.addValueChangeListener(e -> reloadFromBackend());

        return List.of(tagsField, categoryFilterComboBox);
    }

    @Override
    protected List<Component> buildToolbarActions() {
        clearFiltersButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        clearFiltersButton.setTooltipText(I18n.t("dms.linkedfile.view.clear.filters.tooltip"));
        clearFiltersButton.addClickListener(e -> clearFilters());

        return List.of(clearFiltersButton);
    }

    private void loadCategories() {
        try {
            ResponseEntity<PaginatedResponseDto<CategoryDto>> response = categoryService.findAll(0, 100);
            if (response.getBody() != null && response.getBody().getContent() != null) {
                List<String> categoryNames = response.getBody().getContent().stream()
                        .map(CategoryDto::getName)
                        .collect(Collectors.toList());
                categoryFilterComboBox.setItems(categoryNames);
            }
        } catch (Exception e) {
            log.error("Failed to load categories", e);
        }
    }

    public String getTenant() {
        return currentTenant != null ? currentTenant : "default";
    }

    // ─── Shell hooks ─────────────────────────────────────────────────────────

    @Override
    protected String[] getRootCssClasses() {
        return new String[]{"linked-file-management-view"};
    }

    @Override
    protected String getLoadErrorKey() {
        return "dms.linkedfile.view.load.error";
    }

    @Override
    protected String getTitleKey() {
        return "dms.linkedfile.view.title";
    }

    @Override
    protected String getSubtitleKey() {
        return "dms.linkedfile.view.subtitle";
    }

    @Override
    protected String getCreateButtonKey() {
        return "dms.linkedfile.view.upload.button";
    }

    @Override
    protected String getSearchPlaceholderKey() {
        return "dms.linkedfile.view.search.placeholder";
    }

    @Override
    protected String getEmptyTitleKey() {
        return "dms.linkedfile.view.empty.title";
    }

    @Override
    protected String getEmptyDescriptionKey() {
        return "dms.linkedfile.view.empty.description";
    }

    @Override
    protected VaadinIcon getEmptyIcon() {
        return VaadinIcon.FILE_O;
    }
}