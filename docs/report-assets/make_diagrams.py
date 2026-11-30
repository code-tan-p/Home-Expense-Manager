"""Draws the five diagrams used in the project report. Run: python make_diagrams.py"""
import os
import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib.patches import FancyBboxPatch, Ellipse, FancyArrowPatch, Circle

OUT = os.path.dirname(os.path.abspath(__file__))
GREEN, SAND, INK, LINE = "#4f6340", "#f3ece0", "#2b3a2f", "#6b7a63"


def canvas(w, h):
    fig, ax = plt.subplots(figsize=(w, h))
    ax.set_xlim(0, w * 10)
    ax.set_ylim(0, h * 10)
    ax.axis("off")
    return fig, ax


def box(ax, x, y, w, h, title, lines=(), fill=SAND, head=GREEN, fs=9):
    ax.add_patch(FancyBboxPatch((x, y), w, h, boxstyle="round,pad=0.2,rounding_size=1.2", fc=fill, ec=LINE, lw=1.2))
    if lines:
        ax.add_patch(FancyBboxPatch((x, y + h - 4.2), w, 4.2, boxstyle="round,pad=0.2,rounding_size=1.2", fc=head, ec=LINE, lw=1.2))
        ax.text(x + w / 2, y + h - 2.1, title, ha="center", va="center", color="white", fontsize=fs, fontweight="bold")
        for i, line in enumerate(lines):
            ax.text(x + 1.2, y + h - 6.6 - i * 3.0, line, ha="left", va="center", color=INK, fontsize=fs - 1.5)
    else:
        ax.text(x + w / 2, y + h / 2, title, ha="center", va="center", color=INK, fontsize=fs, fontweight="bold")


def arrow(ax, a, b, label="", style="-|>", rad=0.0, dashed=False, fs=7.5):
    ax.add_patch(FancyArrowPatch(a, b, arrowstyle=style, mutation_scale=11, lw=1.2, color=LINE,
                                 linestyle="--" if dashed else "-", connectionstyle=f"arc3,rad={rad}"))
    if label:
        ax.text((a[0] + b[0]) / 2, (a[1] + b[1]) / 2 + 1.2, label, ha="center", va="bottom", fontsize=fs, color=INK,
                bbox=dict(fc="white", ec="none", pad=0.6, alpha=0.9))


def save(fig, name):
    fig.savefig(os.path.join(OUT, name), dpi=170, bbox_inches="tight", facecolor="white")
    plt.close(fig)


# ------------------------------------------------------------------ 1 architecture
def architecture():
    fig, ax = canvas(10.6, 10.9)
    box(ax, 4, 88, 26, 12, "Browser", ["Thymeleaf pages, CSS, small JS", "Phone or computer"])
    box(ax, 40, 88, 52, 12, "Render (free plan) - HTTPS proxy", ["Passes X-Forwarded-For to the app", "Sleeps when idle, wakes on a visit"])
    box(ax, 4, 66, 88, 17, "Spring Security filter chain", [
        "SameOriginFilter - refuses posts that came from another site",
        "CSRF token on every form  |  ThrottleFilter - 5 wrong sign-ins lock for 10 minutes",
        "HouseholdFilter - binds the signed-in household, ends sessions after a password change",
        "Headers: Referrer-Policy, report-only Content-Security-Policy"])
    box(ax, 4, 46, 28, 16, "Controllers (20)", ["Login, Account, Home (Today)", "Staff, Calendar, Pay", "Settlement, Reports, Backup"])
    box(ax, 36, 46, 28, 16, "Services (19)", ["WorkerService, DailyWorkService", "EarningsService, PaymentService", "SettlementService, BackupService"])
    box(ax, 68, 46, 24, 16, "Repositories (30)", ["Spring Data JPA", "Hibernate + SQLite dialect"])
    box(ax, 4, 22, 40, 17, "RoutingDataSource", ["Reads the household from HouseholdContext", "Opens that household's database only", "No household bound = access fails"])
    box(ax, 48, 22, 22, 17, "households/<id>.db", ["One SQLite file per", "household (Flyway", "migrations V1 to V10)"])
    box(ax, 74, 22, 18, 17, "accounts.db", ["Sign-in details only", "Reset codes (hashed)"])
    box(ax, 4, 2, 40, 14, "MailService (optional)", ["SMTP, for reset links", "No SMTP: link goes to server log"])
    box(ax, 48, 2, 44, 15, "NeonStore (optional)", ["Copies database files to Neon (Postgres)", "every 15 s, restores them on start", "Revision check stops an old copy overwriting"])
    arrow(ax, (17, 88), (17, 83.5)); arrow(ax, (40, 94), (30, 94), "HTTPS")
    arrow(ax, (18, 66), (18, 62)); arrow(ax, (32, 54), (36, 54)); arrow(ax, (64, 54), (68, 54))
    arrow(ax, (80, 46), (60, 39), rad=-0.1); arrow(ax, (50, 46), (30, 39.5), rad=0.1)
    arrow(ax, (44, 30), (48, 30)); arrow(ax, (70, 30), (74, 30), style="<|-|>")
    arrow(ax, (59, 22), (65, 16), dashed=True); arrow(ax, (83, 22), (80, 16), dashed=True)
    ax.plot([4, 0.5, 0.5], [52, 52, 9], color=LINE, lw=1.2, linestyle='--'); arrow(ax, (0.5, 9), (4, 9), dashed=True)
    ax.text(48, 104.5, "Figure 2.1  System architecture", ha="center", fontsize=11, fontweight="bold", color=INK)
    save(fig, "architecture.png")


# ------------------------------------------------------------------ 2 use case
def usecase():
    fig, ax = canvas(15, 11.5)
    ax.add_patch(FancyBboxPatch((38, 4), 100, 106, boxstyle="round,pad=0.3,rounding_size=2", fc="white", ec=LINE, lw=1.4))
    ax.text(88, 106, "Home Expense Manager", ha="center", fontsize=11, fontweight="bold", color=INK)
    cases = ["Sign up and sign in", "Reset a forgotten password", "Add and manage workers", "Set pay model, rates and weekdays",
             "Record daily work (Today)", "View attendance calendar", "Record payments and advances",
             "Close and reopen a month", "Review earnings before closing", "Export reports (CSV, Excel, PDF)", "Back up and restore records"]
    pos = []
    for i, text in enumerate(cases):
        y = 98 - i * 8.6
        ax.add_patch(Ellipse((88, y), 62, 6.6, fc=SAND, ec=LINE, lw=1.1))
        ax.text(88, y, text, ha="center", va="center", fontsize=8.5, color=INK)
        pos.append((57, y))
    # actors
    def actor(x, y, label):
        ax.add_patch(Circle((x, y + 9), 2.2, fc="white", ec=INK, lw=1.4))
        ax.plot([x, x], [y + 6.8, y + 1.5], color=INK, lw=1.4); ax.plot([x - 3.5, x + 3.5], [y + 5, y + 5], color=INK, lw=1.4)
        ax.plot([x, x - 3], [y + 1.5, y - 3], color=INK, lw=1.4); ax.plot([x, x + 3], [y + 1.5, y - 3], color=INK, lw=1.4)
        ax.text(x, y - 7, label, ha="center", fontsize=9, fontweight="bold", color=INK)
    actor(14, 52, "Household owner")
    actor(14, 14, "Mail server\n(optional)")
    for p in pos:
        ax.plot([20, p[0]], [56, p[1]], color=LINE, lw=0.8)
    ax.plot([20, 57], [18, pos[1][1]], color=LINE, lw=0.8, linestyle="--")
    ax.text(88, 0.5, "Figure 2.2  Use case diagram", ha="center", fontsize=11, fontweight="bold", color=INK)
    save(fig, "usecase.png")


# ------------------------------------------------------------------ 3 class diagram
def classdiagram():
    fig, ax = canvas(17.6, 11.4)
    W, H = 34, 17
    c0, c1, c2, c3 = 4, 48, 92, 136
    r1, r2, r3, r4 = 98, 76, 54, 32
    spec = {
        "WorkerType": (c0, r1, ["name, builtIn", "Maid, Cook, Milkman,", "Driver, Cleaner, Gardener"]),
        "Worker": (c1, r1, ["id, name, phone, notes", "workerType: WorkerType", "createdAt"]),
        "EmploymentPeriod": (c2, r1, ["startDate, endDate", "endReason", "covers(date)  overlaps()"]),
        "WorkSchedule": (c0, r2, ["effectiveFrom, effectiveTo", "note", "entries: ScheduleEntry[]"]),
        "WorkRecord": (c1, r2, ["workDate, outcome", "actualStart, actualEnd", "quantityMilli", "voidedAt, replacesRecord"]),
        "PayArrangement": (c2, r2, ["primaryModel: PaymentModel", "effectiveFrom, effectiveTo"]),
        "PayRate": (c3, r2, ["rateType, amountPaise", "task, shift, unitLabel", "effectiveFrom, effectiveTo"]),
        "ScheduleEntry": (c0, r3, ["dayOfWeek, task, shift", "startTime, endTime", "expectedQuantityMilli"]),
        "EarningRun": (c1, r3, ["month, status (DRAFT/FINAL)", "lines: EarningLine[]", "reviews, treatments, notes"]),
        "EarningLine": (c2, r3, ["type, basis, amountPaise", "date range, rate used"]),
        "AuditEvent": (c3, r3, ["occurredAt, entityType", "action, details", "append-only"]),
        "Payment": (c0, r4, ["paidOn, amountPaise", "method, reference", "voided: PaymentVoid"]),
        "PaymentAllocation": (c1, r4, ["month, amountPaise", "kind, mode (AUTO/MANUAL)"]),
        "Advance": (c2, r4, ["amountPaise, givenOn", "recoveries: AdvanceRecovery[]"]),
        "Settlement": (c3, r4, ["month, versions", "status OPEN/SETTLED/REOPENED", "rounding, adjustments"]),
    }
    for name, (x, y, lines) in spec.items():
        box(ax, x, y - H + 3, W, H, name, lines, fs=9)
    def pt(n, side):
        x, y = spec[n][0], spec[n][1] - H + 3
        return {"l": (x, y + H / 2), "r": (x + W, y + H / 2), "t": (x + W / 2, y + H), "b": (x + W / 2, y),
                "tl": (x + 6, y + H), "tr": (x + W - 6, y + H), "bl": (x + 6, y), "br": (x + W - 6, y)}[side]
    rel = [("Worker", "l", "WorkerType", "r", "type"), ("Worker", "r", "EmploymentPeriod", "l", "1..*"),
           ("Worker", "bl", "WorkSchedule", "tr", "1..*"), ("Worker", "b", "WorkRecord", "t", "1..*"),
           ("Worker", "br", "PayArrangement", "tl", "1..*"), ("PayArrangement", "r", "PayRate", "l", ""),
           ("WorkSchedule", "b", "ScheduleEntry", "t", "1..*"), ("WorkRecord", "b", "EarningRun", "t", "counted in"),
           ("EarningRun", "r", "EarningLine", "l", "1..*"), ("EarningRun", "b", "PaymentAllocation", "t", "paid by"),
           ("Payment", "r", "PaymentAllocation", "l", "1..*"), ("Advance", "t", "EarningLine", "b", "recovered from")]
    for a_, sa, b_, sb, label in rel:
        arrow(ax, pt(a_, sa), pt(b_, sb), label)
    ax.text(85, 103, "Figure 2.3  Class diagram (main entities, package com.homeexpense.model)", ha="center", fontsize=11, fontweight="bold", color=INK)
    save(fig, "classdiagram.png")


# ------------------------------------------------------------------ 4 activity
def activity():
    fig, ax = canvas(12, 14.5)
    ax.add_patch(Circle((60, 140), 2.5, fc=INK))
    steps = [("Open Today, pick the date", 126), ("Mark each person: done / absent / holiday / leave", 112),
             ("Quantity work: enter litres or hours", 98), ("Open Pay for the month: review unrecorded days", 84),
             ("Preview earnings (draft run, basis shown)", 70), ("Recover advances from eligible earnings", 56),
             ("Record payments, allocate to months (auto or chosen)", 42)]
    prev = (60, 137.5)
    for text, y in steps:
        ax.add_patch(FancyBboxPatch((14, y - 4.5), 92, 9, boxstyle="round,pad=0.2,rounding_size=2.5", fc=SAND, ec=LINE, lw=1.2))
        ax.text(60, y, text, ha="center", va="center", fontsize=9, color=INK)
        arrow(ax, prev, (60, y + 4.8)); prev = (60, y - 4.8)
    ax.add_patch(Ellipse((60, 28), 58, 10, fc="white", ec=LINE, lw=1.3))
    ax.text(60, 28, "Month fully paid and recorded?", ha="center", va="center", fontsize=9, color=INK)
    arrow(ax, prev, (60, 33))
    ax.add_patch(FancyBboxPatch((14, 8), 44, 9, boxstyle="round,pad=0.2,rounding_size=2.5", fc=SAND, ec=LINE, lw=1.2))
    ax.text(36, 12.5, "Close month (SETTLED)", ha="center", va="center", fontsize=9, color=INK)
    ax.add_patch(FancyBboxPatch((70, 8), 40, 9, boxstyle="round,pad=0.2,rounding_size=2.5", fc=SAND, ec=LINE, lw=1.2))
    ax.text(90, 12.5, "Fix and record more", ha="center", va="center", fontsize=9, color=INK)
    arrow(ax, (40, 25), (36, 17.3), "yes"); arrow(ax, (80, 25), (90, 17.3), "no")
    arrow(ax, (110, 12.5), (113, 12.5), style="-"); arrow(ax, (113, 12.5), (113, 112), style="-"); arrow(ax, (113, 112), (106, 112))
    ax.add_patch(Circle((36, 4.2), 2.5, fc="white", ec=INK, lw=1.6)); ax.add_patch(Circle((36, 4.2), 1.3, fc=INK))
    arrow(ax, (36, 8), (36, 7))
    ax.text(60, 146, "Figure 2.4  Activity diagram: from daily work to a closed month", ha="center", fontsize=11, fontweight="bold", color=INK)
    save(fig, "activity.png")


# ------------------------------------------------------------------ 5 ER
def er():
    fig, ax = canvas(17.6, 13.5)
    W, H = 34, 17
    c0, c1, c2, c3 = 4, 48, 92, 136
    r1, r2, r3, r4, r5 = 124, 102, 80, 58, 36
    spec = {
        "worker_type": (c0, r1, ["PK id", "name (unique)", "built_in"]),
        "worker": (c1, r1, ["PK id", "FK worker_type_id", "name, phone, notes"]),
        "pay_arrangement": (c2, r1, ["PK id", "FK worker_id", "primary_model, dates"]),
        "pay_rate": (c3, r1, ["PK id", "FK worker_id", "rate_type, amount_paise"]),
        "work_schedule": (c0, r2, ["PK id", "FK worker_id", "effective_from/_to"]),
        "work_record": (c1, r2, ["PK id", "FK worker_id", "work_date, outcome", "replaces_record_id"]),
        "employment_period": (c2, r2, ["PK id", "FK worker_id", "start_date, end_date"]),
        "payment": (c3, r2, ["PK id", "FK worker_id", "paid_on, amount_paise"]),
        "schedule_entry": (c0, r3, ["PK id", "FK schedule_id", "day_of_week, task, shift"]),
        "earning_run": (c1, r3, ["PK id", "FK worker_id", "period, status"]),
        "earning_line": (c2, r3, ["PK id", "FK run_id", "type, amount_paise"]),
        "payment_allocation": (c3, r3, ["PK id", "FK payment_id", "month, amount_paise"]),
        "advance": (c0, r4, ["PK id", "FK worker_id", "amount_paise"]),
        "advance_recovery": (c1, r4, ["PK id", "FK advance_id", "FK earning_line_id"]),
        "settlement": (c2, r4, ["PK id", "FK worker_id", "month, status"]),
        "audit_event": (c3, r4, ["PK id", "FK worker_id", "entity_type, action", "append-only"]),
        "expense_category": (c0, r5, ["PK id", "name (unique)", "built_in"]),
        "expense": (c1, r5, ["PK id", "FK category_id", "amount_paise, method", "voided_at"]),
    }
    for name, (x, y, lines) in spec.items():
        box(ax, x, y - H + 3, W, H, name, lines, fs=8.5)
    def pt(n, side):
        x, y = spec[n][0], spec[n][1] - H + 3
        return {"l": (x, y + H / 2), "r": (x + W, y + H / 2), "t": (x + W / 2, y + H), "b": (x + W / 2, y),
                "tl": (x + 6, y + H), "tr": (x + W - 6, y + H), "bl": (x + 6, y), "br": (x + W - 6, y)}[side]
    links = [("worker", "l", "worker_type", "r", "N : 1"), ("worker", "r", "pay_arrangement", "l", "1 : N"),
             ("pay_arrangement", "r", "pay_rate", "l", ""), ("worker", "bl", "work_schedule", "tr", "1 : N"),
             ("worker", "b", "work_record", "t", "1 : N"), ("worker", "br", "employment_period", "tl", "1 : N"),
             ("work_schedule", "b", "schedule_entry", "t", "1 : N"), ("work_record", "b", "earning_run", "t", ""),
             ("earning_run", "r", "earning_line", "l", "1 : N"), ("payment", "b", "payment_allocation", "t", "1 : N"),
             ("advance", "r", "advance_recovery", "l", "1 : N"), ("earning_line", "bl", "advance_recovery", "tr", "1 : N"),
             ("expense_category", "r", "expense", "l", "1 : N")]
    for a_, sa, b_, sb, label in links:
        arrow(ax, pt(a_, sa), pt(b_, sb), label)
    ax.text(85, 130, "Figure 2.5  Database design (main tables of each household database)", ha="center", fontsize=11, fontweight="bold", color=INK)
    ax.text(85, 15, "Every table with a worker_id column belongs to one worker. Settlement, audit_event and advance are not drawn linked, to keep the figure readable.",
            ha="center", va="top", fontsize=8, color=INK)
    ax.text(85, 11, "Each household has its own SQLite file with these tables. accounts.db holds only app_user, household and password_reset.",
            ha="center", va="top", fontsize=8, color=INK)
    save(fig, "er.png")


if __name__ == "__main__":
    architecture(); usecase(); classdiagram(); activity(); er()
    print("ok")
