package com.homeexpense.model;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** One timing of a worker's task, such as Cook in the Morning. It has an end date when it is taken away. */
@Entity
@Table(name = "worker_routine_slot")
public class RoutineSlot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "worker_id", nullable = false)
    private Worker worker;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id", nullable = false)
    private Task task;

    @Column(nullable = false)
    private String name;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    @Column(name = "to_date")
    private LocalDate toDate;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Weekdays the task is done on, such as "MONDAY,TUESDAY". Null means every day. */
    @Column(name = "days")
    private String days;

    protected RoutineSlot() {
        // Required by JPA
    }

    public RoutineSlot(Worker worker, Task task, String name, int sortOrder, LocalDate fromDate, Instant createdAt) {
        this.worker = worker;
        this.task = task;
        this.name = name;
        this.sortOrder = sortOrder;
        this.fromDate = fromDate;
        this.createdAt = createdAt;
    }

    /** The timing exists on that date and the task is done on that weekday. */
    public boolean appliesOn(LocalDate date) {
        return coversOn(date) && worksOn(date.getDayOfWeek());
    }

    public boolean worksOn(java.time.DayOfWeek day) {
        return days == null || days.isBlank() || java.util.Arrays.asList(days.split(",")).contains(day.name());
    }

    public java.util.Set<java.time.DayOfWeek> daySet() {
        java.util.Set<java.time.DayOfWeek> set = java.util.EnumSet.noneOf(java.time.DayOfWeek.class);
        for (java.time.DayOfWeek d : java.time.DayOfWeek.values()) {
            if (worksOn(d)) {
                set.add(d);
            }
        }
        return set;
    }

    /** "Every day", "Mon–Sat", or the days, such as "Mon, Wed, Fri". */
    public String daysLabel() {
        java.util.Set<java.time.DayOfWeek> set = daySet();
        if (set.size() == 7) {
            return "Every day";
        }
        if (set.size() == 6 && !set.contains(java.time.DayOfWeek.SUNDAY)) {
            return "Mon–Sat";
        }
        return set.stream().map(d -> d.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    public String getDays() {
        return days;
    }

    public void setDays(String days) {
        this.days = days;
    }

    public boolean coversOn(LocalDate date) {
        return !date.isBefore(fromDate) && (toDate == null || !date.isAfter(toDate));
    }

    public void moveFrom(LocalDate newFrom) {
        this.fromDate = newFrom;
    }

    public boolean isActive() {
        return toDate == null;
    }

    public void rename(String newName) {
        this.name = newName;
    }

    public void endOn(LocalDate lastDay) {
        this.toDate = lastDay;
    }

    public Long getId() {
        return id;
    }

    public Worker getWorker() {
        return worker;
    }

    public Task getTask() {
        return task;
    }

    public String getName() {
        return name;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public LocalDate getFromDate() {
        return fromDate;
    }

    public LocalDate getToDate() {
        return toDate;
    }
}
