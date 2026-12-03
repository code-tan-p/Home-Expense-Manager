package com.homeexpense.controller;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

import org.springframework.ui.Model;

/** The small month calendar shown at the top right of the Pay and Overview pages. */
final class MiniCalendar {

    private MiniCalendar() {
    }

    /** Monday-first weeks of a month, with null for the empty cells. */
    static List<List<LocalDate>> weeks(YearMonth month) {
        List<List<LocalDate>> weeks = new ArrayList<>();
        List<LocalDate> week = new ArrayList<>();
        for (int i = 1; i < month.atDay(1).getDayOfWeek().getValue(); i++) {
            week.add(null);
        }
        for (int d = 1; d <= month.lengthOfMonth(); d++) {
            week.add(month.atDay(d));
            if (week.size() == 7) {
                weeks.add(week);
                week = new ArrayList<>();
            }
        }
        if (!week.isEmpty()) {
            while (week.size() < 7) {
                week.add(null);
            }
            weeks.add(week);
        }
        return weeks;
    }

    /** Puts everything the calendar card needs into the page: the month shown, today and the day picked. */
    static void addTo(Model model, YearMonth month, LocalDate today, LocalDate selected) {
        model.addAttribute("calWeeks", weeks(month));
        model.addAttribute("calMonth", month);
        model.addAttribute("calPrevious", month.minusMonths(1));
        model.addAttribute("calNext", month.plusMonths(1));
        model.addAttribute("calToday", today);
        model.addAttribute("calSelected", selected);
    }
}
