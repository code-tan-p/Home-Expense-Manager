package com.homeexpense.model;

import java.time.Instant;
import java.time.LocalDate;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.type.NumericBooleanConverter;

/** The tick for one timing on one day: done, or saved as not done. */
@Entity
@Table(name = "routine_check")
public class RoutineCheck {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "slot_id", nullable = false)
    private RoutineSlot slot;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Convert(converter = NumericBooleanConverter.class)
    @Column(nullable = false)
    private boolean done;

    @Column(name = "saved_at", nullable = false)
    private Instant savedAt;

    /** A day given off: neither came nor missed. */
    @Convert(converter = NumericBooleanConverter.class)
    @Column(nullable = false)
    private boolean holiday;

    protected RoutineCheck() {
        // Required by JPA
    }

    public RoutineCheck(RoutineSlot slot, LocalDate workDate, boolean done, Instant savedAt) {
        this.slot = slot;
        this.workDate = workDate;
        this.done = done;
        this.savedAt = savedAt;
    }

    public boolean isHoliday() {
        return holiday;
    }

    /** Marks the timing as a holiday on its day. */
    public void setHoliday(Instant when) {
        this.done = false;
        this.holiday = true;
        this.savedAt = when;
    }

    public void set(boolean newDone, Instant when) {
        this.holiday = false;
        this.done = newDone;
        this.savedAt = when;
    }

    public Long getId() {
        return id;
    }

    public RoutineSlot getSlot() {
        return slot;
    }

    public LocalDate getWorkDate() {
        return workDate;
    }

    public boolean isDone() {
        return done;
    }
}
