package com.homeexpense.controller;

import java.util.Map;

import com.homeexpense.model.AuditEvent;

/**
 * Plain words for the change history. Every saved change writes an audit entry with a technical name; the profile
 * shows it as a short sentence. The technical details stay underneath, unchanged, so nothing is hidden.
 */
public final class HistoryText {

    private static final Map<String, String> TEXT = Map.ofEntries(
            Map.entry("WORKER/CREATE", "Added as a worker"),
            Map.entry("WORKER/UPDATE", "Details changed"),
            Map.entry("WORKER/DEACTIVATE", "Marked as no longer working"),
            Map.entry("WORKER/REACTIVATE", "Marked as working again"),
            Map.entry("WORKER/FIRST_MONTH_CORRECTED", "First month's salary difference taken off a later month"),
            Map.entry("WORKER/FIRST_MONTH_KEPT", "First month's salary kept as it was"),
            Map.entry("WORK_SCHEDULE/CREATE", "New weekdays saved"),
            Map.entry("WORK_SCHEDULE/END", "Earlier weekdays ended"),
            Map.entry("PAY_ARRANGEMENT/CREATE", "Way of paying set"),
            Map.entry("PAY_ARRANGEMENT/END", "Earlier way of paying ended"),
            Map.entry("PAY_RATE/CREATE", "New pay amount saved"),
            Map.entry("PAY_RATE/END", "A pay amount ended"),
            Map.entry("PAY_RATE/CORRECT_AMOUNT", "Pay amount typing mistake fixed"),
            Map.entry("WORK_RECORD/RECORD", "Day recorded"),
            Map.entry("WORK_RECORD/CORRECT", "Day corrected"),
            Map.entry("WORK_RECORD/VOID", "Day entry undone"),
            Map.entry("WORK_RECORD/DEDUCTION_DECISION", "Decision on reducing pay for an absence"),
            Map.entry("UNRECORDED_CONFIRMATION/CONFIRM_UNRECORDED", "Unrecorded days confirmed as not worked"),
            Map.entry("EARNING_RUN/FINALIZE", "Month's days and pay closed"),
            Map.entry("EARNING_RUN/REOPEN", "Month's days and pay reopened"),
            Map.entry("SETTLEMENT/CREATE", "Month-end started"),
            Map.entry("SETTLEMENT_VERSION/PREPARE", "Month-end amount worked out"),
            Map.entry("SETTLEMENT_VERSION/ROUNDING", "Rounding changed"),
            Map.entry("SETTLEMENT_VERSION/SETTLE", "Month settled"),
            Map.entry("SETTLEMENT_VERSION/REOPEN", "Settled month reopened"),
            Map.entry("SETTLEMENT_VERSION/SUPERSEDE", "Month-end replaced by a new version"),
            Map.entry("SETTLEMENT_VERSION/SHORTFALL_PENDING", "Left-over deduction left pending"),
            Map.entry("FINANCIAL_ADJUSTMENT/CREATE", "Bonus, deduction or carried amount added"),
            Map.entry("FINANCIAL_ADJUSTMENT/REVERSE", "Bonus, deduction or carried amount undone"),
            Map.entry("FINANCIAL_ADJUSTMENT/REVERSE_CARRY", "Carried amount undone"),
            Map.entry("PAYMENT/RECORD", "Payment recorded"),
            Map.entry("PAYMENT/RECORD_REPLACEMENT", "Corrected payment recorded"),
            Map.entry("PAYMENT/VOID", "Payment replaced by a correction"),
            Map.entry("PAYMENT/ALLOCATE", "Payment placed against a month"),
            Map.entry("PAYMENT_ALLOCATION/REALLOCATE_TO_ADVANCE", "Part of a payment moved to an advance"),
            Map.entry("ADVANCE/CREATE_FROM_OVERPAYMENT", "Overpayment turned into an advance"),
            Map.entry("ADVANCE/CREATE_FROM_SHORTFALL", "Left-over deduction turned into an advance"),
            Map.entry("ADVANCE_RECOVERY/RECOVER", "Advance taken back from pay"),
            Map.entry("ADVANCE_RECOVERY/REVERSE", "Advance take-back recalculated"));

    private HistoryText() {
    }

    /** A short sentence for the entry, or a neutral one for anything not listed. */
    public static String describe(AuditEvent event) {
        String key = event.getEntityType() + "/" + event.getAction();
        if ("EARNING_REVIEW".equals(event.getEntityType())) {
            return "Amount needing a decision was decided";
        }
        return TEXT.getOrDefault(key, "Change saved");
    }

    /** Working out a draft is repeated on every look at the pay, so it is left out of the history list. */
    public static boolean worthShowing(AuditEvent event) {
        return !("EARNING_RUN".equals(event.getEntityType()) && "CALCULATE".equals(event.getAction()));
    }
}
