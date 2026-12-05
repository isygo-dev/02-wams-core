package eu.isygoit.ui.common.time;

import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.contextmenu.SubMenu;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.menubar.MenuBar;
import com.vaadin.flow.component.menubar.MenuBarVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import eu.isygoit.dto.common.DayTimeSlot;
import eu.isygoit.i18n.I18n;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@CssImport("./styles/scss/time-grid.scss")
public class MonthlyTableGrid<E extends DayTimeSlot> extends VerticalLayout {

    private final MonthlyTableGridConfig<E> config;
    private final Div gridContainer = new Div();
    private YearMonth yearMonth;
    private List<E> events;

    public MonthlyTableGrid(MonthlyTableGridConfig<E> config) {
        this.config = config;
        setPadding(false);
        setSpacing(false);
        setWidthFull();
        addClassName("monthly-grid-wrapper");
        addClassName("calendar-view-container");

        gridContainer.setWidthFull();
        gridContainer.addClassName("monthly-grid");
        add(gridContainer);
    }

    private static <T, R> R safeApply(Function<T, R> fn, T value, R fallback) {
        if (fn == null) return fallback;
        try {
            R result = fn.apply(value);
            return result != null ? result : fallback;
        } catch (Exception ex) {
            return fallback;
        }
    }

    public void setMonth(YearMonth yearMonth, List<E> events) {
        this.yearMonth = yearMonth;
        this.events = events != null ? events : List.of();
        buildGrid();
    }

    private void buildGrid() {
        gridContainer.removeAll();

        // Header — translated weekday names via timetable.day.*
        Div headerRow = new Div();
        headerRow.addClassName("monthly-grid-header");
        for (DayOfWeek day : DayOfWeek.values()) {
            Span dayLabel = new Span(I18n.t("timetable.day." + day.name()));
            dayLabel.addClassName("monthly-grid-header-cell");
            headerRow.add(dayLabel);
        }
        gridContainer.add(headerRow);

        // Grid inner
        Div gridInner = new Div();
        gridInner.addClassName("monthly-grid-inner");
        gridContainer.add(gridInner);

        LocalDate firstDay = yearMonth.atDay(1);
        int dayOfWeekOffset = firstDay.getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue();
        if (dayOfWeekOffset < 0) dayOfWeekOffset += 7;

        int daysInMonth = yearMonth.lengthOfMonth();
        int totalCells = ((dayOfWeekOffset + daysInMonth + 6) / 7) * 7;

        // Group events by their date. Defensive: skip events whose dateExtractor returns null
        // (rather than letting Collectors.groupingBy throw NPE and take the whole grid down).
        Map<LocalDate, List<E>> eventsByDate = new HashMap<>();
        for (E evt : events) {
            LocalDate date = config.getDateExtractor().apply(evt);
            if (date == null) continue;
            eventsByDate.computeIfAbsent(date, k -> new ArrayList<>()).add(evt);
        }

        for (int i = 0; i < totalCells; i++) {
            int dayNumber = i - dayOfWeekOffset + 1;
            LocalDate date = null;
            if (dayNumber >= 1 && dayNumber <= daysInMonth) {
                date = yearMonth.atDay(dayNumber);
            }
            Div cell = buildCell(date, dayNumber, eventsByDate);
            gridInner.add(cell);
        }
    }

    private Div buildCell(LocalDate date, int dayNumber, Map<LocalDate, List<E>> eventsByDate) {
        Div cell = new Div();
        cell.addClassName("monthly-grid-cell");

        if (date == null) {
            cell.addClassName("monthly-grid-cell--empty");
            return cell;
        }

        Span daySpan = new Span(String.valueOf(dayNumber));
        daySpan.addClassName("monthly-grid-day-number");

        if (date.equals(LocalDate.now())) {
            cell.addClassName("monthly-grid-cell--today");
        }
        if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) {
            cell.addClassName("monthly-grid-cell--weekend");
        }

        // Events container
        Div eventsContainer = new Div();
        eventsContainer.addClassName("monthly-grid-events");
        List<E> dayEvents = eventsByDate.getOrDefault(date, List.of());

        int maxDots = 4;
        int count = 0;
        for (E evt : dayEvents) {
            if (count >= maxDots) {
                Span more = new Span("+" + (dayEvents.size() - maxDots));
                more.addClassName("monthly-grid-event-more");
                eventsContainer.add(more);
                break;
            }
            Div dot = buildEnhancedEventDot(evt);
            eventsContainer.add(dot);
            count++;
        }

        if (config.getOnDayClick() != null) {
            cell.addClickListener(e -> config.getOnDayClick().accept(date));
        }

        cell.add(daySpan, eventsContainer);
        return cell;
    }

    private Div buildEnhancedEventDot(E evt) {
        Div dot = new Div();
        dot.addClassName("monthly-grid-event-dot-enhanced");

        String color = config.getColorExtractor().apply(evt);
        if (color != null) {
            dot.getStyle().set("background-color", color);
        }

        String tooltip = buildTooltipText(evt);
        dot.getElement().setAttribute("title", tooltip);

        if (config.getOnEventClick() != null) {
            dot.addClassName("monthly-grid-event-dot--interactive");
            dot.getElement().setAttribute("role", "button");
            dot.getElement().setAttribute("tabindex", "0");
            dot.getElement().setAttribute("aria-label", tooltip);
            dot.addClickListener(e -> config.getOnEventClick().accept(evt));
            dot.getElement().addEventListener("keydown", e -> config.getOnEventClick().accept(evt))
                    .setFilter("event.target === event.currentTarget && (event.key === 'Enter' || event.key === ' ')");
        }

        // Context menu with Edit and Delete
        if (config.getIsEditable().test(evt)
                && (config.getOnEventDelete() != null || config.getOnEventEdit() != null)) {
            MenuBar menuBar = new MenuBar();
            menuBar.addThemeVariants(MenuBarVariant.LUMO_TERTIARY_INLINE,
                    MenuBarVariant.LUMO_ICON, MenuBarVariant.LUMO_SMALL);
            menuBar.addClassName("monthly-grid-event-menu");
            menuBar.getElement().executeJs("this.addEventListener('click', (e) => e.stopPropagation());");

            MenuItem rootItem = menuBar.addItem(new Icon(VaadinIcon.ELLIPSIS_DOTS_V));
            SubMenu subMenu = rootItem.getSubMenu();

            if (config.getOnEventEdit() != null) {
                subMenu.addItem(I18n.t("calendar.grid.edit"), e -> config.getOnEventEdit().accept(evt));
            }
            if (config.getOnEventDelete() != null) {
                MenuItem deleteItem = subMenu.addItem(I18n.t("calendar.grid.delete"),
                        e -> config.getOnEventDelete().accept(evt));
                deleteItem.addClassName("timetable-delete-menu-item");
            }
            dot.add(menuBar);
        }

        config.getEventDotPopulator().accept(dot, evt);
        return dot;
    }

    /**
     * Builds a tooltip from the configured extractors.
     * Every extractor access is null-safe so a config that forgot to set an
     * optional extractor will not throw NPE here.
     */
    private String buildTooltipText(E evt) {
        if (config.getTooltipExtractor() != null) {
            String custom = safeApply(config.getTooltipExtractor(), evt, null);
            if (custom != null && !custom.isBlank()) {
                return custom;
            }
        }
        StringBuilder sb = new StringBuilder();

        sb.append(safeApply(config.getTitleExtractor(), evt, ""));

        String desc = safeApply(config.getDescriptionExtractor(), evt, null);
        if (desc != null && !desc.isBlank()) {
            sb.append("\n").append(desc);
        }

        LocalDate date = safeApply(config.getDateExtractor(), evt, null);
        if (date != null) {
            sb.append("\n").append(date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
        }

        if (config.getStartTimeExtractor() != null && config.getEndTimeExtractor() != null) {
            LocalTime start = config.getStartTimeExtractor().apply(evt);
            LocalTime end = config.getEndTimeExtractor().apply(evt);
            if (start != null && end != null) {
                sb.append("\n").append(start).append(" – ").append(end);
            }
        }

        String owner = safeApply(config.getOwnerExtractor(), evt, null);
        if (owner != null && !owner.isBlank()) {
            sb.append("\n").append(I18n.t("calendar.grid.owner")).append(" ").append(owner);
        }

        String location = safeApply(config.getLocationExtractor(), evt, null);
        if (location != null && !location.isBlank()) {
            sb.append("\n").append(I18n.t("calendar.grid.location")).append(" ").append(location);
        }

        return sb.toString();
    }

    @Override
    protected void onAttach(com.vaadin.flow.component.AttachEvent attachEvent) {
        super.onAttach(attachEvent);
    }
}