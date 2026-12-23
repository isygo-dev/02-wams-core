package eu.isygoit.ui.common.view;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.html.*;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.progressbar.ProgressBar;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.data.value.ValueChangeMode;
import com.vaadin.flow.router.HasDynamicTitle;
import eu.isygoit.dto.IImageUploadDto;
import eu.isygoit.dto.common.PaginatedResponseDto;
import eu.isygoit.i18n.I18n;
import eu.isygoit.model.IImageEntity;
import eu.isygoit.ui.common.component.FloatingRefreshButton;
import eu.isygoit.ui.common.component.ManagementGridSupport;
import eu.isygoit.ui.common.component.ManagementViewModeSwitch;
import eu.isygoit.ui.common.filters.FilterBar;
import eu.isygoit.ui.common.notification.AppNotifications;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Generic, server‑side paginated management view.
 * <p>
 * Provides:
 * <ul>
 *   <li>Header + toolbar (search + create button)</li>
 *   <li>Loading bar and empty‑state block</li>
 *   <li>Server‑side pagination via {@link #fetchPage(int, int)}</li>
 *   <li>Optional server‑side criteria filtering via
 *       {@link #fetchFilteredPage(String, int, int)} and
 *       {@link #fetchCriteriaMetadata()}</li>
 *   <li>Material‑UI‑style rounded {@link PaginationBar}</li>
 * </ul>
 *
 * @param <T> the row/card DTO type (e.g. {@code StudentMinDto})
 */
@Slf4j
public abstract class AbstractPaginatedView<T> extends ManagementVerticalView implements HasDynamicTitle {

    protected static final int DEFAULT_PAGE_SIZE = 20;

    // ─── Layout ────────────────────────────────────────────────────
    protected final Div cardsContainer = new Div();
    protected final ProgressBar loadingBar = new ProgressBar();
    protected final TextField searchField = new TextField();
    protected final Button createButton = new Button();
    protected final PaginationBar paginationBar = new PaginationBar();

    // ─── Optional table mode ───────────────────────────────────────
    /**
     * Table of the current page, available when {@link #configureGrid(Grid)} returns true.
     */
    protected final Grid<T> grid = new Grid<>();
    private final Map<String, byte[]> imageCache = new ConcurrentHashMap<>();
    // ─── Pagination state ──────────────────────────────────────────
    protected int currentPage = 0;
    protected int pageSize = DEFAULT_PAGE_SIZE;
    protected int totalPages = 0;
    protected long totalElements = 0;
    /**
     * Currently active server‑side criteria string (blank = none).
     */
    protected String currentCriteria = "";
    // ─── Data (current page only) ──────────────────────────────────
    protected List<T> currentItems = new ArrayList<>();
    private final FloatingRefreshButton refreshFab = new FloatingRefreshButton(this::onRefreshRequested);
    /**
     * True while an extra view mode added in {@link #configureViewModes} (e.g. a Kanban board) replaces the cards,
     * the table and the pagination: the base class then leaves those three hidden. The view that set it shows its
     * own component.
     */
    protected boolean customModeActive;
    private boolean gridSupported;
    private boolean gridMode;
    private int renderedCount;
    private boolean imageColumnChecked;

    // ══════════════════════════════════════════════════════════════
    //  Abstract contract — subclasses must implement
    // ══════════════════════════════════════════════════════════════
    // ─── Criteria state ────────────────────────────────────────────
    private ManagementViewModeSwitch viewModeSwitch;

    private static String imagePathOf(Object item) {
        if (item instanceof IImageEntity entity) {
            return entity.getImagePath();
        }
        if (item instanceof IImageUploadDto dto) {
            return dto.getImagePath();
        }
        return null;
    }

    private static boolean hasImage(Object item) {
        return item instanceof IImageEntity || item instanceof IImageUploadDto;
    }

    /**
     * Fetch one page from the backend. Return {@code null} for an empty page.
     */
    protected abstract PaginatedResponseDto<T> fetchPage(int page, int size);

    /**
     * Build the visual component for a single item (card, row, …).
     */
    protected abstract Component renderItem(T item);

    /**
     * Client‑side match over the current page only.
     */
    protected abstract boolean matchesSearch(T item, String search);

    /**
     * Open the create dialog. Remember to call {@link #refresh()} on success.
     */
    protected abstract void openCreateDialog();

    // i18n keys — one method per label so each view defines its own bundle keys
    protected abstract String getTitleKey();

    protected abstract String getSubtitleKey();

    protected abstract String getCreateButtonKey();

    // ══════════════════════════════════════════════════════════════
    //  Optional hooks — subclasses may override
    // ══════════════════════════════════════════════════════════════

    protected abstract String getSearchPlaceholderKey();

    protected abstract String getEmptyTitleKey();

    protected abstract String getEmptyDescriptionKey();

    protected abstract VaadinIcon getEmptyIcon();

    /**
     * Extra root CSS class names (e.g. {@code "student-view"}).
     */
    protected String[] getRootCssClasses() {
        return new String[0];
    }

    /**
     * Extra component placed between the toolbar and the loading bar
     * (for example a {@code FilterBar}). {@code null} means "none".
     */
    protected Component buildAdditionalToolbar() {
        Map<String, String> criteriaMetadata = fetchCriteriaMetadata();
        if (criteriaMetadata == null || criteriaMetadata.isEmpty()) {
            return null;
        }

        Map<String, String> supportedMetadata = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, String> field : criteriaMetadata.entrySet()) {
            if (isSupportedCriteriaType(field.getValue())) {
                supportedMetadata.put(field.getKey(), field.getValue());
            }
        }
        if (supportedMetadata.isEmpty()) {
            return null;
        }

        FilterBar filterBar = new FilterBar(supportedMetadata);
        filterBar.addClassName("management-filter-bar");
        filterBar.setOnApply(this::applyCriteria);
        filterBar.setOnClear(this::clearCriteria);
        return filterBar;
    }

    private boolean isSupportedCriteriaType(String type) {
        return type == null || switch (type) {
            case "String", "Integer", "int", "Long", "long", "Double", "double", "Float", "float",
                 "BigDecimal", "Boolean", "boolean", "LocalDate", "Date", "java.sql.Date",
                 "LocalDateTime", "Instant", "OffsetDateTime" -> true;
            default -> false;
        };
    }

    // ══════════════════════════════════════════════════════════════
    //  Criteria hooks — subclasses override when their backend
    //  supports /filter and /filter/criteria
    // ══════════════════════════════════════════════════════════════

    /**
     * Optional table mode: declare the columns of {@link #grid} and return {@code true} to offer a Cards / Table
     * switch. The table shows the same page, search and filters as the cards, so pagination and criteria are unchanged.
     * Default: no table (cards only).
     */
    protected boolean configureGrid(Grid<T> grid) {
        return false;
    }

    /**
     * Adds the actions column of a table by reusing the buttons of the item's card (same icons, tooltips, visibility
     * rules and handlers), so a table never needs its own copy of the card actions. The card is built but never
     * attached: only its button bar is moved into the cell.
     */
    protected Grid.Column<T> addCardActionsColumn(Grid<T> grid) {
        return ManagementGridSupport.addCardActionsColumn(grid, this::renderItem);
    }

    /**
     * i18n key used when the backend call fails.
     */
    protected String getLoadErrorKey() {
        return "common.load.error";
    }

    /**
     * Fetch a filtered page.
     * <p>
     * Return type is deliberately widened to {@code ? extends T} because the
     * backend's {@code /filter} endpoint returns the <em>full</em> DTO
     * ({@code PaginatedResponseDto<F>}), and {@code F extends M} but
     * {@code PaginatedResponseDto} is invariant.
     * <p>
     * The default delegates to {@link #fetchPage(int, int)} so views without
     * filtering keep working unchanged.
     */
    protected PaginatedResponseDto<? extends T> fetchFilteredPage(String criteria, int page, int size) {
        return fetchPage(page, size);
    }

    // ══════════════════════════════════════════════════════════════
    //  Template method — call from the subclass constructor
    // ══════════════════════════════════════════════════════════════

    /**
     * Backend‑provided criteria metadata: {@code fieldName -> typeSimpleName}.
     * Return an empty map if the backend does not expose this.
     */
    protected Map<String, String> fetchCriteriaMetadata() {
        return Map.of();
    }

    /**
     * Apply a criteria string and reload from page 0.
     */
    public void applyCriteria(String criteria) {
        this.currentCriteria = criteria == null ? "" : criteria;
        loadPage(0);
    }

    /**
     * Drop any active criteria and reload from page 0.
     */
    public void clearCriteria() {
        this.currentCriteria = "";
        loadPage(0);
    }

    // ══════════════════════════════════════════════════════════════
    //  Data loading
    // ══════════════════════════════════════════════════════════════

    /**
     * Builds the entire view shell and triggers the initial page load.
     * Must be called from the concrete constructor (after fields are set)
     * because it relies on abstract {@code getXxxKey()} methods.
     */
    protected void initPaginatedView() {
        setSizeFull();
        setPadding(false);
        setSpacing(false);
        addClassName("management-view");
        addClassName("administration-view");
        addClassName("paginated-view");
        for (String css : getRootCssClasses()) {
            addClassName(css);
        }

        // ─── Header ────────────────────────────────────────────────
        Div headerBlock = new Div();
        headerBlock.addClassName("administration-header");
        H2 header = new H2(I18n.t(getTitleKey()));
        headerBlock.add(header);
        String subtitleKey = getSubtitleKey();
        if (subtitleKey != null && !subtitleKey.isBlank()) {
            Paragraph subtitle = new Paragraph(I18n.t(subtitleKey));
            subtitle.addClassName("administration-subtitle");
            headerBlock.add(subtitle);
        }
        add(headerBlock);

        gridSupported = configureGrid(grid);
        if (gridSupported) {
            viewModeSwitch = new ManagementViewModeSwitch(getClass().getName(), this::setGridMode);
            gridMode = viewModeSwitch.isTableMode();
            configureViewModes(viewModeSwitch);
        }

        // ─── Panel shell ───────────────────────────────────────────
        VerticalLayout panel = new VerticalLayout();
        panel.setPadding(false);
        panel.setSpacing(false);
        panel.setWidthFull();
        panel.addClassName("admin-panel");

        Component pre = buildPreToolbarContent();
        if (pre != null) {
            panel.add(pre);
        }

        panel.add(buildToolbar());

        Component extra = buildAdditionalToolbar();
        if (extra != null) {
            panel.add(extra);
        }

        loadingBar.setIndeterminate(true);
        loadingBar.setVisible(false);
        loadingBar.addClassName("panel__loading");
        panel.add(loadingBar);

        cardsContainer.setWidthFull();
        cardsContainer.addClassName("cards-grid");
        panel.add(cardsContainer);

        if (gridSupported) {
            grid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_NO_BORDER);
            grid.setAllRowsVisible(true);
            grid.setWidthFull();
            grid.addClassName("management-grid");
            grid.setVisible(false);
            panel.add(grid);
        }

        paginationBar.setVisible(false);
        panel.add(paginationBar);

        add(panel);
        add(refreshFab);

        loadPage(0);
    }

    /**
     * Called when the user clicks the floating refresh button. Default: reload the current page with the
     * current criteria and page size. Override when the view caches data that must be re-queried first,
     * then call {@link #refresh()}.
     */
    protected void onRefreshRequested() {
        refresh();
    }

    /**
     * Toolbar: search field + create button. Override to customise.
     */
    protected HorizontalLayout buildToolbar() {
        searchField.addClassName("search-field");
        searchField.setLabel(I18n.t("common.filter.search"));
        searchField.setPlaceholder(I18n.t(getSearchPlaceholderKey()));
        searchField.setPrefixComponent(VaadinIcon.SEARCH.create());
        searchField.setClearButtonVisible(true);
        searchField.setValueChangeMode(ValueChangeMode.LAZY);
        searchField.addValueChangeListener(e -> onSearchChanged());

        createButton.setText(I18n.t(getCreateButtonKey()));
        createButton.setIcon(new Icon(VaadinIcon.PLUS_CIRCLE));
        createButton.addClassName("toolbar-add-btn");
        createButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        createButton.addClickListener(e -> openCreateDialog());

        HorizontalLayout toolbar = new HorizontalLayout();
        toolbar.setWidthFull();
        toolbar.setSpacing(false);
        toolbar.setPadding(false);
        toolbar.setAlignItems(FlexComponent.Alignment.END);
        toolbar.setJustifyContentMode(FlexComponent.JustifyContentMode.BETWEEN);
        toolbar.addClassName("administration-toolbar");

        // left block: search + optional filters/actions
        HorizontalLayout left = new HorizontalLayout();
        left.setSpacing(true);
        left.setPadding(false);
        left.setAlignItems(FlexComponent.Alignment.END);
        left.addClassName("toolbar-left");
        left.add(searchField);
        for (Component c : buildToolbarFilters()) {
            left.add(c);
        }

        // right block: extra actions + create
        HorizontalLayout right = new HorizontalLayout();
        right.setSpacing(true);
        right.setPadding(false);
        right.setAlignItems(FlexComponent.Alignment.END);
        right.addClassName("toolbar-right");
        for (Component c : buildToolbarActions()) {
            right.add(c);
        }
        if (gridSupported) {
            right.add(viewModeSwitch);
        }
        right.add(createButton);

        toolbar.add(left, right);
        return toolbar;
    }

    // ══════════════════════════════════════════════════════════════
    //  Filtering & rendering
    // ══════════════════════════════════════════════════════════════

    /**
     * Loads the given 0‑based page from the backend, refreshes the cards
     * and updates the pagination bar. Honours {@link #currentCriteria}.
     */
    public void loadPage(int page) {
        showLoading(true);
        try {
            boolean filtered = currentCriteria != null && !currentCriteria.isBlank();
            PaginatedResponseDto<? extends T> body = filtered
                    ? fetchFilteredPage(currentCriteria, page, pageSize)
                    : fetchPage(page, pageSize);

            if (body != null) {
                // Copy into a List<T> so we can use T-typed render/matches methods.
                currentItems = body.getContent() != null
                        ? new ArrayList<>(body.getContent())
                        : new ArrayList<>();
                totalPages = body.getTotalPages();
                totalElements = body.getTotalElements();
                currentPage = body.getPageNumber();
            } else {
                currentItems = new ArrayList<>();
                totalPages = 0;
                totalElements = 0;
                currentPage = 0;
            }
            applyLocalFilter();
            paginationBar.update(currentPage, totalPages, totalElements, pageSize);
            onPageLoaded();
        } catch (Exception e) {
            log.error("Error loading page {} of {}", page, getClass().getSimpleName(), e);
            AppNotifications.error(I18n.t(getLoadErrorKey(), extractErrorMessage(e)));
        } finally {
            showLoading(false);
        }
    }

    /**
     * Reload the current page — call this after a create / update / delete.
     */
    public void refresh() {
        loadPage(currentPage);
    }

    public void showLoading(boolean show) {
        loadingBar.setVisible(show);
        cardsContainer.setVisible(!show && !showingGrid() && !customModeActive);
        grid.setVisible(!show && showingGrid() && !customModeActive);
        createButton.setEnabled(!show);
        refreshFab.setLoading(show);
        paginationBar.setVisible(!show && totalElements > 0 && !customModeActive);
    }

    /**
     * Hook to add modes after Cards and Table ({@link ManagementViewModeSwitch#addMode}); only called when the view
     * offers a table. Default: none.
     */
    protected void configureViewModes(ManagementViewModeSwitch switchBar) {
    }

    /**
     * Re‑apply the local search filter to the current page.
     */
    protected void applyLocalFilter() {
        String search = searchField.getValue();
        List<T> filtered = currentItems.stream()
                .filter(item -> matchesSearch(item, search))
                .filter(this::matchesAdditionalFilters)
                .collect(Collectors.toList());
        renderItems(filtered);
    }

    /**
     * Bytes of the image of an item that implements {@code IImageEntity} / {@code IImageUploadDto}, shown in
     * the first column of the table mode. Override to download it (return {@code null} for none); the default
     * shows the initials from {@link #getItemImageLabel}.
     */
    protected byte[] downloadItemImage(T item) {
        return null;
    }

    /**
     * Name used for the initials of an item without (or before) its image.
     */
    protected String getItemImageLabel(T item) {
        return "";
    }

    /**
     * When the listed objects carry an image, add a round image column in first position (unless the view
     * already configured its own photo column).
     */
    private void ensureImageColumn(List<T> items) {
        if (imageColumnChecked || !gridSupported || items.isEmpty()) {
            return;
        }
        imageColumnChecked = true;
        if (grid.getColumnByKey(ManagementGridSupport.IMAGE_COLUMN_KEY) != null
                || items.stream().noneMatch(AbstractPaginatedView::hasImage)) {
            return;
        }
        List<Grid.Column<T>> order = new ArrayList<>();
        order.add(ManagementGridSupport.addImageColumn(grid, this::getItemImageLabel,
                AbstractPaginatedView::imagePathOf, this::downloadItemImage, imageCache));
        for (Grid.Column<T> column : grid.getColumns()) {
            if (!ManagementGridSupport.IMAGE_COLUMN_KEY.equals(column.getKey())) {
                order.add(column);
            }
        }
        grid.setColumnOrder(order);
    }

    protected void renderItems(List<T> items) {
        cardsContainer.removeAll();
        renderedCount = items.size();
        if (items.isEmpty()) {
            cardsContainer.add(buildEmptyState());
        } else if (gridSupported) {
            ensureImageColumn(items);
            grid.setItems(items);
        }
        if (!items.isEmpty() && !gridMode) {
            for (T item : items) {
                cardsContainer.add(renderItem(item));
            }
        }
        cardsContainer.setVisible(!showingGrid() && !customModeActive);
        grid.setVisible(showingGrid() && !customModeActive);
    }

    private boolean showingGrid() {
        return gridSupported && gridMode && renderedCount > 0;
    }

    private void setGridMode(boolean table) {
        if (gridMode == table) {
            return;
        }
        gridMode = table;
        applyLocalFilter();
    }

    protected Component buildEmptyState() {
        Div empty = new Div();
        empty.addClassName("panel__empty");

        Div iconWrap = new Div(getEmptyIcon().create());
        iconWrap.addClassName("panel__empty__icon");

        H4 title = new H4(I18n.t(getEmptyTitleKey()));
        title.addClassName("panel__empty__title");

        Paragraph description = new Paragraph(I18n.t(getEmptyDescriptionKey()));
        description.addClassName("panel__empty__description");

        empty.add(iconWrap, title, description);
        return empty;
    }

    // ══════════════════════════════════════════════════════════════
    //  Material‑UI‑style rounded pagination bar
    // ══════════════════════════════════════════════════════════════

    /**
     * Hook for additional client‑side filters (e.g. an enum status filter).
     */
    protected boolean matchesAdditionalFilters(T item) {
        return true;
    }

    // ══════════════════════════════════════════════════════════════
    //  Additional extension points
    // ══════════════════════════════════════════════════════════════

    /**
     * Extra component placed at the very top of the panel, before the toolbar.
     * Use this for KPI/statistics rows. {@code null} means "none".
     */
    protected Component buildPreToolbarContent() {
        return null;
    }

    /**
     * Called at the end of every successful {@link #loadPage(int)}.
     */
    protected void onPageLoaded() { /* no‑op by default */ }

    /**
     * Extract a user-readable message from a thrown exception.
     */
    protected String extractErrorMessage(Exception e) {
        return e.getMessage();
    }

    /**
     * Extra components inserted in the toolbar, right after the search field.
     */
    protected List<Component> buildToolbarFilters() {
        return List.of();
    }

    /**
     * Extra components inserted in the toolbar, just before the create button.
     */
    protected List<Component> buildToolbarActions() {
        return List.of();
    }

    /**
     * Deep link: when the address carries {@code ?q=text} (see {@code DeepLink}) the search box opens filled with it,
     * so a link from another screen or module lands on the object it points to.
     */
    @Override
    public void beforeEnter(com.vaadin.flow.router.BeforeEnterEvent event) {
        super.beforeEnter(event);
        event.getLocation().getQueryParameters().getParameters()
                .getOrDefault(eu.isygoit.ui.common.navigation.DeepLink.SEARCH_PARAM, java.util.List.of()).stream()
                .filter(value -> value != null && !value.isBlank()).findFirst()
                .ifPresent(searchField::setValue);
    }

    /**
     * Called when the search field value changes.
     * Default: re-filter the current page in place.
     */
    protected void onSearchChanged() {
        applyLocalFilter();
    }

    protected class PaginationBar extends HorizontalLayout {

        protected static final int MAX_VISIBLE_PAGES = 5;

        public PaginationBar() {
            setWidthFull();
            setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);
            setAlignItems(FlexComponent.Alignment.CENTER);
            addClassName("pagination-bar");
        }

        /**
         * Kept for subclasses: page buttons only, no record count.
         */
        public void update(int current, int total) {
            update(current, total, 0, 0);
        }

        /**
         * Total record count ("Showing 1 to 20 of 134") on the left, page buttons on the right when there is more
         * than one page. Hidden when there is nothing to show.
         */
        public void update(int current, int total, long totalRecords, int size) {
            removeAll();
            boolean showCount = totalRecords > 0 && size > 0;
            if (total <= 1 && !showCount) {
                setVisible(false);
                return;
            }
            setVisible(true);
            if (showCount) {
                long first = (long) current * size + 1;
                long last = Math.min(totalRecords, (long) (current + 1) * size);
                Span summary = new Span(String.format(I18n.t("common.pagination.showing"), first, last, totalRecords));
                summary.addClassName("pagination-summary");
                summary.getStyle().set("flex", "1");
                add(summary);
            }
            setJustifyContentMode(showCount ? FlexComponent.JustifyContentMode.START
                    : FlexComponent.JustifyContentMode.CENTER);
            if (total <= 1) {
                return;
            }

            // the buttons form one group, centred, with a small gap between them
            HorizontalLayout group = new HorizontalLayout();
            group.setSpacing(false);
            group.setPadding(false);
            group.setAlignItems(FlexComponent.Alignment.CENTER);
            group.getStyle().set("gap", "6px");
            group.add(createNavButton(VaadinIcon.ANGLE_DOUBLE_LEFT, 0, current == 0));
            group.add(createNavButton(VaadinIcon.ANGLE_LEFT, Math.max(0, current - 1), current == 0));

            for (int p : computePageNumbers(current, total)) {
                group.add(p == -1 ? createEllipsis() : createPageButton(p, p == current));
            }

            group.add(createNavButton(VaadinIcon.ANGLE_RIGHT, Math.min(total - 1, current + 1),
                    current == total - 1));
            group.add(createNavButton(VaadinIcon.ANGLE_DOUBLE_RIGHT, total - 1,
                    current == total - 1));
            add(group);
            if (showCount) {
                // mirrors the summary so the group stays in the middle
                Span balance = new Span();
                balance.getStyle().set("flex", "1");
                add(balance);
            }
        }

        protected Button createNavButton(VaadinIcon icon, int targetPage, boolean disabled) {
            Button btn = new Button(new Icon(icon));
            btn.addClassName("pagination-btn");
            btn.setEnabled(!disabled);
            btn.addClickListener(e -> {
                if (targetPage != currentPage) loadPage(targetPage);
            });
            return btn;
        }

        protected Button createPageButton(int page, boolean active) {
            Button btn = new Button(String.valueOf(page + 1));   // 1‑based label
            btn.addClassName("pagination-btn");
            btn.addClassName("pagination-btn--page");
            if (active) {
                btn.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
                btn.addClassName("pagination-btn--active");
            }
            btn.addClickListener(e -> {
                if (page != currentPage) loadPage(page);
            });
            return btn;
        }

        protected Span createEllipsis() {
            Span span = new Span("…");
            span.addClassName("pagination-ellipsis");
            return span;
        }

        /**
         * Compute the list of visible page indices (0‑based).
         * {@code -1} represents an ellipsis.
         */
        protected List<Integer> computePageNumbers(int current, int total) {
            List<Integer> result = new ArrayList<>();
            if (total <= MAX_VISIBLE_PAGES) {
                for (int i = 0; i < total; i++) result.add(i);
                return result;
            }

            int half = MAX_VISIBLE_PAGES / 2;
            int start = Math.max(0, current - half);
            int end = Math.min(total - 1, start + MAX_VISIBLE_PAGES - 1);

            if (start > 0) {
                result.add(0);
                if (start > 1) result.add(-1);
            }
            for (int i = start; i <= end; i++) result.add(i);
            if (end < total - 1) {
                if (end < total - 2) result.add(-1);
                result.add(total - 1);
            }
            return result;
        }
    }
}