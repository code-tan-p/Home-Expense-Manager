package com.homeexpense.controller;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import com.homeexpense.dto.FinanceDtos;
import com.homeexpense.dto.FinanceDtos.OutstandingChoice;
import com.homeexpense.dto.FinanceDtos.OverpaymentChoice;
import com.homeexpense.dto.FinanceDtos.ShortfallChoice;
import com.homeexpense.model.finance.AdjustmentKind;
import com.homeexpense.model.finance.FinancialAdjustment;
import com.homeexpense.model.finance.SettlementRounding;
import com.homeexpense.money.Money;
import com.homeexpense.repository.FinancialAdjustmentRepository;
import com.homeexpense.service.EarningsService;
import com.homeexpense.service.FinanceLedger;
import com.homeexpense.exception.BusinessRuleException;
import com.homeexpense.model.finance.Settlement;
import com.homeexpense.model.finance.SettlementVersion;
import com.homeexpense.repository.SettlementRepository;
import com.homeexpense.repository.SettlementVersionRepository;
import com.homeexpense.service.SettlementService;
import com.homeexpense.service.WorkerService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * The month-end money picture for one worker: how the amount to pay was put together, what has been paid or carried
 * forward, every earlier version of the settlement, advances, and the ways to correct it (reopen, or add a correction).
 */
@Controller
public class SettlementController {

    private final SettlementService settlements;
    private final SettlementRepository settlementRepository;
    private final SettlementVersionRepository versions;
    private final WorkerService workers;
    private final EarningsService earnings;
    private final FinancialAdjustmentRepository adjustments;
    private final FinanceLedger ledger;
    private final Clock clock;

    /** One bonus, deduction or carried amount aimed at the month, with what is left of it after any undo. */
    public record AdjustmentRow(FinancialAdjustment adjustment, long netPaise, boolean undone, boolean canUndo, String kindText) {
    }

    public SettlementController(SettlementService settlements, SettlementRepository settlementRepository,
                                SettlementVersionRepository versions, WorkerService workers, EarningsService earnings,
                                FinancialAdjustmentRepository adjustments, FinanceLedger ledger, Clock clock) {
        this.earnings = earnings;
        this.adjustments = adjustments;
        this.ledger = ledger;
        this.settlements = settlements;
        this.settlementRepository = settlementRepository;
        this.versions = versions;
        this.workers = workers;
        this.clock = clock;
    }

    @GetMapping("/settlement/{workerId}")
    public String settlement(@PathVariable Long workerId, @RequestParam(required = false) YearMonth month, Model model) {
        LocalDate today = LocalDate.now(clock);
        YearMonth shown = month == null ? YearMonth.from(today) : InputRules.requireMonth(month, today);
        Settlement settlement = settlementRepository.findByWorkerIdAndPeriodStart(workerId, shown.atDay(1)).orElse(null);
        FinanceDtos.SettlementView view = null;
        List<SettlementVersion> history = List.of();
        if (settlement != null) {
            history = versions.findBySettlementIdOrderByVersionNoAsc(settlement.getId()).reversed();
            try {
                view = settlements.view(workerId, shown);
            } catch (BusinessRuleException ignored) {
                // Reopened and not prepared again: only the history is shown.
            }
        }
        model.addAttribute("page", "pay");
        model.addAttribute("worker", workers.getWorker(workerId));
        model.addAttribute("month", shown);
        model.addAttribute("previous", shown.minusMonths(1));
        model.addAttribute("next", shown.plusMonths(1));
        model.addAttribute("view", view);
        model.addAttribute("history", history);
        model.addAttribute("advances", settlements.advances(workerId));
        boolean settled = view != null && view.version().getStatus() == com.homeexpense.model.finance.SettlementStatus.SETTLED;
        model.addAttribute("settled", settled);
        model.addAttribute("open", view != null && view.version().isOpen());
        model.addAttribute("adjustments", adjustmentRows(workerId, shown, settled));
        model.addAttribute("roundings", SettlementRounding.values());
        return "settlement";
    }

    /** Adjustments aimed at the month, oldest first. Undo is offered only where the rules allow it. */
    private List<AdjustmentRow> adjustmentRows(Long workerId, YearMonth month, boolean settledNow) {
        boolean settled = settledNow || ledger.isMonthSettled(workerId, month.atDay(1));
        List<AdjustmentRow> rows = new java.util.ArrayList<>();
        FinanceLedger.netByRoot(adjustments.findTargeting(workerId, month.atDay(1))).forEach((root, net) -> {
            boolean undone = adjustments.isReversed(root.getId());
            // Only bonuses and deductions typed in by hand are undone here; carried amounts have their own flow.
            boolean canUndo = !settled && !undone && root.getKind() == AdjustmentKind.CORRECTION;
            rows.add(new AdjustmentRow(root, net, undone, canUndo, kindText(root)));
        });
        return rows;
    }

    private static String kindText(FinancialAdjustment adjustment) {
        String from = adjustment.getSourceSettlement() == null ? ""
                : " from " + YearMonth.from(adjustment.getSourceSettlement().getPeriodStart());
        return switch (adjustment.getKind()) {
            case CORRECTION -> adjustment.getAmountPaise() >= 0 ? "Bonus or extra" : "Deduction";
            case CARRY_FORWARD -> "Unpaid amount carried" + from;
            case OVERPAYMENT_CARRY -> "Overpayment carried" + from;
            case CARRY_CORRECTION -> "Carried amount moved" + from;
            case REMAINDER_CARRY -> "Deduction left over" + from;
            case REMAINDER_TO_ADVANCE -> "Deduction turned into an advance" + from;
            case REVERSAL -> "Undo";
        };
    }

    /** Rounding of an open month: exact by default; choosing Exact again undoes rounding. */
    @PostMapping("/settlement/{workerId}/rounding")
    public String rounding(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam SettlementRounding mode,
                           RedirectAttributes flash) {
        InputRules.requireMonth(month, LocalDate.now(clock));
        var view = settlements.setRounding(workerId, month, mode);
        flash.addFlashAttribute("ok", (mode == SettlementRounding.EXACT ? "Rounding removed. " : "Rounding saved. ")
                + "Amount to pay: " + Money.format(view.version().getNetPayablePaise()) + ".");
        return back(workerId, month);
    }

    /** A deduction larger than the month's earnings: turn it into an advance, carry it, or leave it pending. */
    @PostMapping("/settlement/{workerId}/shortfall")
    public String shortfall(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam ShortfallChoice choice,
                            @RequestParam(defaultValue = "") String amount, @RequestParam(required = false) YearMonth laterMonth,
                            @RequestParam String reason, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        InputRules.requireMonth(month, today);
        String cleaned = amount.isBlank() || choice == ShortfallChoice.PENDING ? null : InputRules.requireRupees(amount, "the amount");
        YearMonth target = choice == ShortfallChoice.CARRY ? requireLater(laterMonth, today) : null;
        settlements.resolveShortfall(workerId, month, choice, cleaned, target, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", switch (choice) {
            case TO_ADVANCE -> "Saved as an advance. It is taken back from later pay.";
            case CARRY -> "Moved to " + target + ".";
            case PENDING -> "Left pending. It stays listed until you decide.";
        });
        return back(workerId, month);
    }

    /**
     * Settles an open month with the user's own choices: what to do with an unpaid balance, or with more paid than
     * the month's amount. The amount reviewed on the screen must still be the amount to pay.
     */
    @PostMapping("/settlement/{workerId}/settle")
    public String settle(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam long expectedNetPaise,
                         @RequestParam(required = false) OutstandingChoice outstanding,
                         @RequestParam(required = false) OverpaymentChoice overpayment,
                         @RequestParam(required = false) YearMonth laterMonth, @RequestParam(defaultValue = "") String reason,
                         RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        InputRules.requireMonth(month, today);
        boolean needsMonth = outstanding == OutstandingChoice.CARRY_FORWARD || overpayment == OverpaymentChoice.CARRY;
        YearMonth target = needsMonth ? requireLater(laterMonth, today) : null;
        String why = InputRules.limited(reason, 200, "the reason");
        var view = settlements.settle(workerId, month, new FinanceDtos.SettleRequest(expectedNetPaise, outstanding, overpayment,
                target, why.isEmpty() ? null : why));
        long owed = view.outstandingPaise();
        flash.addFlashAttribute("ok", month + " is settled. " + (owed > 0 ? "Still to pay: " + Money.format(owed) + "."
                : owed < 0 ? "Overpaid by " + Money.format(-owed) + ", left pending." : "Nothing left to pay for this month."));
        return back(workerId, month);
    }

    /** Opens the days and pay of a closed month that is not settled yet, so they can be fixed. Nothing is erased. */
    @PostMapping("/settlement/{workerId}/reopen-days")
    public String reopenDays(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam String reason,
                             @RequestParam(defaultValue = "") String sure, RedirectAttributes flash) {
        InputRules.requireMonth(month, LocalDate.now(clock));
        if (sure.isBlank()) {
            throw new BusinessRuleException("Tick the box to confirm that you want to reopen the days.");
        }
        earnings.reopenEarnings(workerId, month, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "The days and pay for " + month + " are open again. Fix them, then close the month again from Monthly Pay.");
        return back(workerId, month);
    }

    /** Undoes a bonus, deduction or carried amount with a linked opposite record. The original stays in the history. */
    @PostMapping("/settlement/{workerId}/undo-adjustment")
    public String undoAdjustment(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam Long adjustmentId,
                                 @RequestParam String reason, RedirectAttributes flash) {
        InputRules.requireMonth(month, LocalDate.now(clock));
        FinancialAdjustment adjustment = adjustments.findById(adjustmentId)
                .filter(a -> a.getWorker().getId().equals(workerId))
                .orElseThrow(() -> new BusinessRuleException("That correction was not found for this worker."));
        settlements.reverseAdjustment(adjustment.getId(), null, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "Undone. The original and the undo both stay in the list.");
        return back(workerId, month);
    }

    private static YearMonth requireLater(YearMonth laterMonth, LocalDate today) {
        if (laterMonth == null) {
            throw new BusinessRuleException("Choose the later month.");
        }
        return InputRules.requireMonth(laterMonth, today);
    }

    private static String back(Long workerId, YearMonth month) {
        return "redirect:/settlement/" + workerId + "?month=" + month;
    }

    @PostMapping("/settlement/{workerId}/reopen")
    public String reopen(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam String reason,
                         @RequestParam(defaultValue = "") String sure, RedirectAttributes flash) {
        if (sure.isBlank()) {
            throw new BusinessRuleException("Tick the box to confirm that you want to reopen the month.");
        }
        settlements.reopenSettlement(workerId, month, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "The month is reopened. Its days and pay can be changed now, then close it again from Monthly Pay.");
        return "redirect:/settlement/" + workerId + "?month=" + month;
    }

    /** Moves the part of a balance that came from an earlier carry-forward to a later month. */
    @PostMapping("/settlement/{workerId}/carry")
    public String carry(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam YearMonth laterMonth,
                        @RequestParam String reason, RedirectAttributes flash) {
        LocalDate today = LocalDate.now(clock);
        InputRules.requireMonth(month, today);
        InputRules.requireMonth(laterMonth, today);
        settlements.correctCarry(workerId, month, laterMonth, InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "Moved to " + laterMonth + ".");
        return "redirect:/settlement/" + workerId + "?month=" + month;
    }

    @PostMapping("/settlement/{workerId}/correction")
    public String correction(@PathVariable Long workerId, @RequestParam YearMonth month, @RequestParam String direction,
                             @RequestParam String amount, @RequestParam(defaultValue = "") String owed, @RequestParam String reason,
                             RedirectAttributes flash) {
        InputRules.requireMonth(month, LocalDate.now(clock));
        String cleaned = InputRules.requireRupees(amount, "the amount");
        boolean add = "ADD".equals(direction);
        settlements.addCorrection(workerId, month, add ? cleaned : "-" + cleaned, add ? null : !owed.isBlank(),
                InputRules.limited(reason, 200, "the reason"));
        flash.addFlashAttribute("ok", "Correction added to " + month + ".");
        return "redirect:/settlement/" + workerId + "?month=" + month;
    }
}
