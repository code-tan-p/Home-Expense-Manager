package com.homeexpense.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;

import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.service.FirstMonthCheckService;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** The three choices for a first month worked out over too few working days. The list is on the Staff page. */
@Controller
public class FirstMonthController {

    private final FirstMonthCheckService check;
    private final Clock clock;

    public FirstMonthController(FirstMonthCheckService check, Clock clock) {
        this.check = check;
        this.clock = clock;
    }

    @PostMapping("/staff/first-month/fix")
    public String fix(@RequestParam Long workerId, @RequestParam LocalDate start, RedirectAttributes flash) {
        check.fixWeekdays(workerId, start);
        flash.addFlashAttribute("ok", "Weekdays now start on the first of the month. The first month's salary is shared over "
                + "all its working days; see it on Monthly Pay.");
        return "redirect:/staff/list#first-month";
    }

    @PostMapping("/staff/first-month/correct")
    public String correct(@RequestParam Long workerId, @RequestParam LocalDate start, @RequestParam YearMonth laterMonth,
                          @RequestParam(defaultValue = "") String owed, @RequestParam String reason, RedirectAttributes flash) {
        InputRules.requireMonth(laterMonth, LocalDate.now(clock));
        String why = InputRules.limited(reason, 200, "the reason");
        if (why.isEmpty()) {
            throw new BusinessRuleException("Enter a reason.");
        }
        check.takeOffLaterMonth(workerId, start, laterMonth, !owed.isBlank(), why);
        flash.addFlashAttribute("ok", "The difference is taken off " + laterMonth + ". It shows there as a deduction with your reason.");
        return "redirect:/staff/list#first-month";
    }

    @PostMapping("/staff/first-month/keep")
    public String keep(@RequestParam Long workerId, @RequestParam LocalDate start, @RequestParam String reason,
                       RedirectAttributes flash) {
        check.keepAsItIs(workerId, start, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "Kept as it is. Your reason is in the change history.");
        return "redirect:/staff/list#first-month";
    }
}
