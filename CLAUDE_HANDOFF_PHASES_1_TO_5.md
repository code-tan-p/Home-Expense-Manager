# Claude Code Handoff — Home-Expense-Manager, Phases 1–5

> **Read this file and `CLAUDE.md` first.** `CLAUDE.md` holds the binding project requirements;
> this file records what has been built, the decisions made along the way, the current state and
> the safety rules. If they ever disagree, `CLAUDE.md` wins — report the conflict to the user.

Labels used below:
- **[VERIFIED 2026-10-11]** — checked directly when this file was written (read-only checks).
- **[REPORTED]** — result from earlier work; re-check before relying on it.
- **[DECISION]** — business rule approved by the user during development. Do not change it.
- **[PLAN]** — future work, not yet started.

---

## 1. Project at a glance

| Item | Value |
|---|---|
| Purpose | Offline household worker and expense manager: workers, schedules, daily work, attendance, earnings, payments, advances, monthly settlements, reports, backups. |
| Users | One household, one computer. **No login in version 1.** |
| Runtime | Fully offline. Web server bound to **127.0.0.1:8080** only. Internet only needed to download build dependencies. |
| Stack | Java 21, Spring Boot **4.1.1**, Spring Data JPA / Hibernate 7.4 (+ community SQLite dialect), SQLite (xerial sqlite-jdbc 3.53), Flyway 12.4, Thymeleaf, JUnit 6, Maven Wrapper (Maven 3.9.16). |
| Project path | `/home/parv/Home-Expense-Manager` |
| Live database | `~/.home-expense-manager/home-expense.db` (outside the repository; created on first start) |
| Backups (local, outside repo) | `~/.home-expense-manager-backups/` — see §6 |
| Interface | **Backend only.** One placeholder page (`/` → `templates/index.html`). Screens are Phase 6. |

[VERIFIED 2026-10-11] `pom.xml`: parent `spring-boot-starter-parent` 4.1.1, `java.version` 21.
121 main Java files, 33 test Java files, migrations V1–V9 present.

---

## 2. Architecture

Package root: `src/main/java/com/homeexpense/`

| Package | Role | Key classes |
|---|---|---|
| `config` | Infrastructure | `DataSourceConfig` (creates data folder safely, builds the single SQLite pool), `HomeExpenseSQLiteDialect` (INTEGER≡BIGINT for schema validation; translates SQLITE_CONSTRAINT to `ConstraintViolationException`), `ClockConfig` (injectable `Clock`). |
| `model` (+ `converter`) | JPA entities and enums. Converters store `LocalDate` as `YYYY-MM-DD`, `LocalTime` as `HH:MM`, `Instant` as fixed-width UTC text, `DayOfWeek` as 1–7; booleans 0/1 via `NumericBooleanConverter`. | `Worker`, `WorkerType`, `EmploymentPeriod`, `Task`, `Shift`, `WorkSchedule`, `ScheduleEntry`, `PayArrangement`, `PayRate`, `WorkRecord`, `AuditEvent`, `EffectiveDated` |
| `model.earnings` | Phase 4 entities | `EarningRun`, `EarningLine`, `EarningRecordTreatment`, `EarningReview`, `UnrecordedConfirmation`, `EarningRunNote`, `EarningRunSupersession` |
| `model.finance` | Phase 5 entities | `Payment`, `PaymentVoid`, `PaymentAllocation`, `AllocationReversal`, `Advance`, `AdvanceRecovery`, `RecoveryReversal`, `Settlement`, `SettlementVersion`, `SettlementItem`, `FinancialAdjustment` |
| `money` | Exact money | `Money` (rupee text ⇄ integer paise, rejects >2 decimals, formats `₹115.38`), `Fraction` (exact BigInteger rationals; `roundHalfUp()` once per amount) |
| `repository` | Spring Data repositories | Note `EarningRunRepository.findActive(...)` and the "not superseded" queries. |
| `service` | Business logic (all public methods transactional) | `WorkerService`, `CatalogService`, `ScheduleService`, `PayService`, `DailyWorkService`, `EarningsCalculator` (read-only), `EarningsService`, `FinalizedEarningsGuard` (implements `EarningsGuard`), `FinanceLedger` (derived balances), `SettlementService`, `PaymentService`, `AuditService`, `EffectivePeriods` |
| `dto` | Request/result records | `FinanceDtos` (payments/settlements), `DayView`, `WorkDetails`, `EarningsResult`, … |
| `exception` | `BusinessRuleException` | Plain-language message for the user. |
| `controller` | `HomeController` | Placeholder only. |

Configuration: `src/main/resources/application.properties` (127.0.0.1:8080; data dir
`${user.home}/.home-expense-manager`; Hikari pool size **1**; per-connection `foreign_keys=true`,
`journal_mode=WAL`, `busy_timeout=5000`; `ddl-auto=validate`; Flyway enabled).

Tests: `src/test/java/com/homeexpense/` — integration tests extend `SqliteIntegrationTest`
(temporary SQLite folder). `src/test/resources/config/application.properties` **forces every
test to set a temporary data directory**; a test that does not cannot start.

---

## 3. Phases 1–5 summary

### Phase 1 — Foundation
- Spring Boot + SQLite + Flyway + Maven Wrapper; data folder created safely; server on 127.0.0.1.
- Migration **V1** `app_setting`.
- Tests: `DatabaseFoundationIntegrationTest`, `HomeExpenseManagerApplicationTests`, `DataSourceConfigTest`, `HomeControllerTest`.

### Phase 2 — Workers, schedules, rates
- Workers (duplicates allowed with warning), built-in + custom worker types, employment periods (active status is derived; deactivation closes the period; reactivation adds a period to the **same** worker; schedules/rates carry over, never copied).
- Household-wide tasks and shifts; weekly effective-dated schedules; entries may override shift times; **no overnight shifts, no alternate-week patterns** in v1.
- One primary payment model per worker over time (`PayArrangement`), effective-dated rates (`PayRate`) keyed by (worker, rate type, task, shift); specific beats standard.
- `EffectivePeriods.place`: a change starting on date D shortens the covering version to D-1; same start date is rejected (no in-place rewrite).
- Rate correction in place only while no earnings use it (audited).
- Migrations **V2–V6**. Tests: `WorkerService…`, `ScheduleService…`, `PayService…`, `SchemaConstraints…`, `PersistenceConventions…`, `EffectivePeriodsTest`, `MoneyTest`, `EarningsGuardIntegrationTest`.

### Phase 3 — Daily work and attendance
- Expected activities are **computed from schedules, never stored**. Work records are explicit confirmations; an unrecorded activity is "not recorded yet", never "done".
- Outcomes COMPLETED / PARTIAL / NOT_DONE; reasons HOUSEHOLD_HOLIDAY / APPROVED_LEAVE / UNAUTHORIZED_ABSENCE (deduction decision PENDING → APPROVED/WAIVED, decided once).
- Corrections are **void-and-replace** with a linked chain; records are immutable (triggers).
- Unscheduled work, duplicate warnings needing confirmation, whole-day marking, future dates only for holiday/leave.
- Migration **V7**. Tests: `DailyWorkService…`, `WorkRecordCorrection…`, `WorkRecordProtection…`, `WorkRecordEarningsLock…`, `WorkRecordSchema…`.

### Phase 4 — Earnings
- Calendar month per worker. Exact fractions; **HALF_UP once per line**; no negative lines.
- All six models; holiday pay rules; partial work → suggestion excluded until reviewed; unrecorded activities block finalizing until recorded or explicitly confirmed (confirmation expires when the set changes).
- Finalized runs lock their dates (service guard + triggers).
- Migration **V8**. Tests: `EarningsSalary…`, `EarningsModels…`, `EarningsExtraWork…`, `EarningsLifecycle…`, `EarningsSchema…`, `EarningsAtomicity…`, `FractionTest`.

### Phase 5 — Payments, advances, settlements, reopening
- Payments (Cash/UPI/Bank transfer/Other) with allocation modes AUTO / EXPLICIT / KEEP_UNALLOCATED.
- Advances, automatic recovery, versioned monthly settlements, rounding, carry-forward, overpayment handling, shortfall handling, audited reopening of earnings and settlements, void-and-replace of payments with reviewed preview.
- Migration **V9** (also replaces V8's one-run-per-month unique index with a one-*active*-run trigger and re-creates three V8 lock triggers to ignore superseded runs — V8's file itself is unchanged).
- `CLAUDE.md` §12 received one approved sentence about automatic oldest-first allocation.
- Tests: `SettlementFlow…`, `Reopen…`, `PaymentReplacement…`, `FinanceSchema…`, `FinanceAtomicity…`.

---

## 4. Business rules that must not be changed accidentally

### Money
- Stored money is **INTEGER paise** (`long`); CHECKs use `typeof(x)='integer'`. Never REAL/double.
- Calculations use `Fraction`/`BigDecimal`. **Round HALF_UP exactly once** per recorded amount; never round intermediate daily amounts.
- Entered amounts with more than 2 decimals are **rejected, never rounded**.
- Display: exactly two decimals, e.g. `₹115.38`, `₹100.00`.

### Pay models and rates
- One primary model per worker at a time: MONTHLY_SALARY, PER_TASK, HOURLY, PER_UNIT, PER_DAY, PER_SHIFT. Extra rules: EXTRA_TASK, EXTRA_HOUR, EXTRA_DAY.
- Extra rules that duplicate the primary model are rejected (EXTRA_TASK vs PER_TASK, EXTRA_HOUR vs HOURLY, EXTRA_DAY vs PER_DAY).
- Rates are effective-dated; earnings always use the rate in force **on the work date**.
- Schedule changes never change rates (and vice versa).

### Work and attendance
- Expected ≠ actual. Unrecorded never earns.
- Household holiday on a scheduled day is paid; on a regular day off, nothing is recorded or paid.
- Approved leave unpaid by default. Unauthorized absence: **no salary reduction unless the deduction is APPROVED**; for non-salary models an absence earns nothing regardless of decision (no penalty).
- Partial work compares actual vs expected minutes; suggestion must be accepted/overridden.

### Earnings (Phase 4) [DECISION E1–E12, F1–F6, C1–C4]
- Monthly salary = rate × paid scheduled day-units ÷ scheduled day-units of the month (split by rate segment). Partial-day absence weighted by scheduled minutes (activity count fallback).
- Holiday pay: salary not reduced; per-day/per-shift/per-task/hourly pay expected earnings; **per-unit no holiday pay**; mixed per-day holiday days use minute weighting else review; hourly holiday without expected minutes → manual review; holiday entry without task/shift → NO_APPLICABLE_RATE warning.
- Extra-work precedence: day off → EXTRA_DAY (once per date; **never for per-unit**) → EXTRA_TASK → primary → EXTRA_HOUR → NO_APPLICABLE_RATE. Per-unit with quantity always pays quantity × unit rate. Per-day: **at most one day-rate line per date**.
- Every current work record gets exactly one treatment per run (unique index).
- Finalize only after month end, with no pending reviews/blockers, and with unchanged total.

### Payments and allocations (Phase 5) [DECISION D1–D14, Q1–Q8, R1–R7, U1–U2]
- **AUTO** (default when user names no target) allocates oldest outstanding month first **only at the moment of recording**; never re-runs later.
- **KEEP_UNALLOCATED** and AUTO-with-nothing-outstanding stay unallocated; never auto-allocated when a settlement is later prepared.
- Excess choices are explicit: allocate to another outstanding month, record as advance, or leave as credit (warning).
- Allocations never exceed the payment or a month's payable outstanding (service + aggregate triggers). Payable outstanding = net payable − active allocations − amounts carried/corrected out of the month.
- Settled months left outstanding can receive more allocations; the snapshot is unchanged.
- Payment mistakes: void-and-replace only while unallocated or every allocation targets an OPEN month; preview first, confirm must match the preview; invalid explicit targets are never redirected. Otherwise use adjustments.

### Advances and recovery
- Recovery is automatic, oldest advance first, capped by each balance and by **E + N** (earnings plus negative adjustments); positive carries never raise the cap.
- **Eligibility [DECISION]:** an advance is recovered from month M only if (1) given on or before M's last day, (2) not an overpayment of M itself, (3) its funding payment did not also pay M.
- Recovery rows are written **only when the month is settled** (Q8), atomically; reopened months reconcile with reversal rows.
- Overpayment advances are dated at the **latest payment date** moved into them.

### Settlements
- One settlement identity per worker-month; immutable **versions** (OPEN → SETTLED → SUPERSEDED) tied to one finalized active earnings run.
- Order: earnings → carried adjustments (before recovery) → shortfall check → recovery → rounding (EXACT default; UP/DOWN/NEAREST to rupee as separate undoable item; none for whole rupees). Net ≥ 0.
- Shortfall (E + N < 0) blocks settling until each part is converted to an advance (**only money declared owed by the worker**, computed conservatively), carried to a later month, or left pending.
- Outstanding > 0 at settle requires an explicit choice: CARRY_FORWARD (target later, not settled; applied exactly once) or LEAVE_OUTSTANDING.
- Overpayment: carry-backed portion is corrected first (reverse the carry if the target is unsettled, else a CARRY_CORRECTION to a later chosen month; **never an advance**); payment-backed portion gets D9 choices: convert to advance (reallocation), carry negative adjustment, or leave pending (warning).
- Pending shortfalls/overpayments are resolved **only by reopening** the month (no separate operation in Phase 5).

### Reopening and history
- Finalized earnings are never updated; reopening adds an `earning_run_supersession` row and a replacement run. A settled month is reopened only together with its earnings, with a reason.
- Payments, allocations, recoveries, adjustments, versions, earning lines and audit events are **never updated or deleted** (triggers). Corrections are new linked records.
- Every financial state change writes an `audit_event` (append-only).

---

## 5. Database safety rules

1. **Tests must use temporary databases.** Never point a test at `~/.home-expense-manager`.
2. **Never modify the live database** (no SQL, no restores, no migrations) without explicit, task-specific user authorization.
3. **Never edit V1–V9.** Flyway checksums are validated on startup against the live database; editing an applied migration will stop the app. Schema changes go in a **new** migration (V10, …).
4. Before any live migration: stop the app → online backup (SQLite backup API, new timestamped file, never overwrite) → verify `integrity_check`, `foreign_key_check`, Flyway version, SHA-256 → migrate → verify again. Stop and report on any failure; no improvised repair or restore.
5. Never delete SQLite `-wal`/`-shm` files manually. A read-only (non-immutable) connection recreates them; use `?immutable=1` read-only connections only when no process is writing.
6. **Stop the running app before `./mvnw clean verify`** — `clean` deletes the classes a running `spring-boot:run` uses (this caused an HTTP 500 earlier).
7. Never test schema changes on the live database; use a temporary copy made with the backup API.

---

## 6. Current state

| Item | Status |
|---|---|
| Phases 1–5 code, tests, migrations | Present in the repository [VERIFIED 2026-10-11] |
| Test suite | **330 tests, 0 failures/errors/skips** with `./mvnw -B clean verify` [REPORTED, last run 2026-10-11 before commit]. The source has 301 `@Test`/`@ParameterizedTest` annotations; parameterized cases expand to 330. Re-run to confirm. |
| V9 on a temporary copy of the live V8 database | Passed integrity, foreign keys, expected tables/indexes/triggers [REPORTED] |
| **Live database** | **At V9** — migrated with user authorization on 2026-10-11 [VERIFIED 2026-10-11: Flyway current version 9, integrity ok, 0 foreign-key rows, no household data yet (0 workers)]. *Older notes saying "live database at V8" are out of date.* |
| Pre-V9 backup | `~/.home-expense-manager-backups/home-expense-20261011-102404-pre-v9.db` (V8). Earlier: `…20261010-203657.db` (V7), `…20261010-180841.db` (V6), `…20261010-174054.db` (V1). [VERIFIED present] |

---

## 7. Git context [VERIFIED 2026-10-11, read-only]

- Remote `origin`: `https://github.com/code-tan-p/Home-Expense-Manager.git`.
- Commit **`8f867812f0b0d0475fb62d7564ad0b25ccd17b49`** "Complete backend phases 1-5" (parent `cc64d0a` Initial commit).
- Local branches: `main` → 8f86781, **`backend` (current, checked out)** → 8f86781, `appmod/java-upgrade-20261010111439` → cc64d0a (left by a GitHub Copilot Java-upgrade tool; keep it).
- **`origin/backend` = 8f86781 (pushed; upstream set).** **`origin/main` is still `cc64d0a`** — local `main` is one commit ahead and has **not** been pushed (the user chose to publish on `backend`, not `main`).
- Two stashes (`stash@{0}`, `stash@{1}`, "Auto-stash: Save uncommitted changes before migration") were created by the Copilot tool; they hold old copies of Phase 1 work and build output. **Keep them** unless the user says otherwise.
- HTTPS pushes need the user's credentials; Claude's shell cannot prompt, so pushes must be run by the user (or after the user sets up authentication themselves).
- Ignored local folders: `target/`, `.vscode/`, `.github/modernize/` (Copilot logs; ignored only by a nested `.gitignore` the tool created).
- This handoff file itself is new and **untracked** until the user decides to commit it.

### Git safety rules
- **No** commit, push, merge, reset, rebase, amend, force-push, stash, branch create/delete, clean or checkout of others' work without explicit user permission for that specific action.
- **Never `git add .` / `git add -A`.** Stage explicit file paths after showing the list, and check for databases, backups, logs, build output and secrets first.
- Before committing, show the staged list and diff and wait for approval; verify staged content is unchanged since review.
- Do not run the Copilot "app modernization" Java upgrade on this project (it stashed all work and targets Java 25; the stack is Java 21).

---

## 8. Commands

```bash
cd /home/parv/Home-Expense-Manager

# Build and run all tests (stop the app first)
./mvnw -B clean verify

# Run one test class
./mvnw -B verify -Dtest='SettlementFlowIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false

# Start the app against the live database (http://127.0.0.1:8080/), Ctrl+C to stop
./mvnw spring-boot:run

# Start the app against a trial folder instead of the live database
./mvnw spring-boot:run -Dspring-boot.run.arguments=--home-expense.data-dir=/tmp/hem-trial

# Git state (read-only)
git status -sb && git branch -a && git log --oneline -3 && git stash list
```

Notes: `spring-boot:run` stopped with SIGTERM reports Maven "exit code 143" — that is the stop signal, not an app error. There is no `sqlite3` CLI installed; read-only DB checks were done with small Java programs using sqlite-jdbc.

---

## 9. Roadmap (from `CLAUDE.md` §18)

1. Foundation — **done**
2. Workers, employment, schedules, tasks, shifts, rate history — **done**
3. Daily activity and attendance — **done**
4. Earnings engine — **done**
5. Advances, payments, allocations, settlements, corrections — **done**
6. **[PLAN] Dashboard, daily-entry interface, calendar, reports** — Thymeleaf screens (large text, plain language, minimal typing, confirmations, readable calculation details; sections in `CLAUDE.md` §15). No screens exist yet: workers, schedules, rates, daily entry, reviews, unrecorded-day confirmation, finalization, payments, settlements and reopening are only reachable through services.
7. **[PLAN] Backup, restore and exports** — full database backup/restore with validation and confirmation (WAL-consistent; use the SQLite backup API), timestamped backups separate from the live DB, CSV/Excel exports and PDF reports, tested restore.
8. **[PLAN] Integration testing, reliability checks, documentation, packaging.**

Per `CLAUDE.md` §18: before each phase explain changes, affected files, schema changes, business rules and edge cases; after it run tests, fix failures, report exact commands/results, and **wait for approval** before the next phase.

---

## 10. Instructions for a fresh Claude Code session

1. Read `CLAUDE.md` completely, then this file.
2. Inspect the repository read-only: `git status -sb`, branches, stashes, `src/`, migrations, `README.md`.
3. Verify current facts rather than trusting this file: test results (`./mvnw -B clean verify` with the app stopped), Git state, and — read-only only — the live DB's Flyway version.
4. Summarize your understanding and any differences you found to the user.
5. Ask for task-specific approval before changing files, the database or Git. Flag ambiguities instead of inventing business rules.

---

## 11. Known limitations, open items and cautions

- **No user interface** beyond the placeholder page (Phase 6).
- **No backup/restore feature** in the app yet (Phase 7); backups so far were made manually with the SQLite backup API.
- Pending shortfalls/overpayments can only be resolved by reopening the month (approved limitation).
- `SettlementService.deactivationWarnings` lives in `SettlementService` (not `WorkerService`) to avoid a circular dependency; `WorkerService.deactivate` itself does not show those warnings — a future UI should call it first.
- `NO_APPLICABLE_RATE` is a warning, not a blocker, at finalization — work with no rate is unpaid unless the user fixes the configuration.
- Earnings, settlements and payments have no automatic recalculation triggers; drafts/OPEN versions recalculate when called, and settling/finalizing rejects stale totals.
- Optional `.gitignore` hardening was proposed but **not approved**: add `*.db-journal` and `.github/modernize/`.
- `main` is not pushed to GitHub; the work is on `origin/backend`. Merging/pushing `main` requires the user's decision.
- The `appmod/java-upgrade-…` branch, both stashes, `.github/modernize/` and JDK 25 at `~/.jdk/jdk-25.0.2` are leftovers from the Copilot tool; do not use or delete them without permission.
- Test-only data from failure-injection tests (`EarningsAtomicity…`, `FinanceAtomicity…`) is committed to the temporary test database by design; other tests scope their queries to their own worker.
