# Prompt: Generate the Home-Expense-Manager Technical Guide (PDF + Markdown)

> **How to use this file:** open a new Claude Code chat in the Home-Expense-Manager repository
> and say: *"Read `GENERATE_TEACHER_GUIDE.md` and follow it."* Everything below is addressed
> to that Claude session.

---

## 0. Your task

You are writing a **student-friendly, technically accurate study guide** about this repository.
The student built it with Claude Code and must understand it deeply and explain it to their
teacher, including in a viva (oral examination).

Produce two files in the **repository root**:

1. `Home-Expense-Manager-Technical-Guide.md`, the full guide in Markdown.
2. `Home-Expense-Manager-Technical-Guide.pdf`, the same content rendered as a professional PDF.

The two must agree in content. Write the Markdown first, then generate the PDF from it.

This is a **documentation-only** task. Read the safety rules in §2 before doing anything.

---

## 1. Source of truth

The **actual repository** is the only authority. In priority order:

1. Source code under `src/main/java/com/homeexpense/`
2. Flyway migrations under `src/main/resources/db/migration/` (`V1__…sql` to the latest)
3. Tests under `src/test/java/com/homeexpense/`
4. Configuration: `pom.xml`, `src/main/resources/application.properties`,
   `src/test/resources/config/application.properties`, `.mvn/`, `mvnw`, `.gitignore`
5. `CLAUDE.md` (project requirements) and `README.md`
6. `CLAUDE_HANDOFF_PHASES_1_TO_5.md` (handoff notes, if present). Use it for orientation and
   decision history, but **verify every claim against the code**.

Rules:
- **Do not invent** features, classes, methods, endpoints, screens, schema tables or columns,
  triggers, tests or completed phases. If you cite a name, it must exist in the repository.
- When code and documents disagree, **the code wins**. Note the disagreement in the guide.
- Label anything not verified in code or by a command you ran:
  - **Planned:** future phase work.
  - **Reported:** a claim from documentation or history that you did not re-check.
  - **Recommendation:** advice that is not implemented.
- If you cannot access something (a file, a tool, the test run), **say so explicitly** in the
  guide instead of guessing.

---

## 2. Safety rules (mandatory)

- **Documentation only.** Do not modify application source, tests, migrations, `pom.xml`,
  configuration, `CLAUDE.md` or `README.md`. Create only the two guide files, plus temporary
  build files in your scratchpad or a temporary directory outside the repository.
- **Live database:** `~/.home-expense-manager/home-expense.db` holds real household data.
  - Never write to it, migrate it, restore it or copy its contents into the guide.
  - Do not start the app against it. If you demonstrate a run, use a throwaway folder:
    `--home-expense.data-dir=<temp dir>`.
  - If you check its schema version at all, use a read-only connection with `immutable=1`, and
    only while the app is stopped. Report only the Flyway version number. Never print rows.
  - Never delete `-wal` or `-shm` files.
  - It is acceptable to skip the live-database check and say so.
- **Backups** in `~/.home-expense-manager-backups/`: do not open, copy or describe their
  contents. Mentioning that the folder exists is fine.
- **Git: read-only commands only** (`git status -sb`, `git log --oneline`, `git branch -a`,
  `git stash list`, `git remote -v`, `git show --stat`). Do not commit, push, pull, fetch,
  reset, rebase, merge, checkout or switch, stash, clean, or create or delete branches. Don't
  stage the guide files either. Leave them untracked for the student to decide.
- **No sensitive data** in the guide: no credentials, tokens, private financial figures, real
  worker names, or database or backup checksums. Avoid personal details such as the home
  directory username; write `~` instead.
- **Tests:** you may run `./mvnw -B clean verify` to report current results.
  - First check that no instance of this app is running (for example
    `ss -ltnp | grep 8080` or `pgrep -af spring-boot:run`). `clean` deletes the classes a
    running app uses.
  - If an instance is running, do not stop it yourself. Ask the user, or skip the run and
    label the test results "Reported".
  - Tests use temporary SQLite databases by design. Never point them at the live folder.
  - **Never claim tests passed unless you ran them and saw the result.** Quote the exact
    `Tests run: …, Failures: …, Errors: …, Skipped: …` line.
- **Tools:** do not install system packages or change global configuration without asking
  the user. Python packages in a temporary virtual environment are acceptable if the network
  allows it. See §6 for PDF tooling.

---

## 3. Project orientation (reported; verify it)

The student reports the following. Treat every item as a claim to check.

- Home-Expense-Manager is a **local, offline** household worker expense and payment manager for
  one household on one computer. There is no login in version 1, and the server binds to
  127.0.0.1.
- Reported stack: Java 21, Spring Boot, Spring Data JPA, Hibernate, SQLite, Flyway, Maven
  Wrapper, Thymeleaf, HTML/CSS/JavaScript, JUnit.
- **Phases 1–5 were reported complete as backend-only work**, with **330 passing tests**
  from `./mvnw -B clean verify`. There are no user-interface screens beyond a placeholder home
  page. Phases 6–8 were reported **not started**.
- Migration **V9** was first verified on a temporary copy of the live V8 database. An older
  status said the live database "had not yet been migrated". **A later handoff note says the
  live database was then migrated to V9 with the user's authorization.** Treat this as
  Reported: verify it read-only per §2, or describe it as reported.
- Reported milestone commit: **`8f867812f0b0d0475fb62d7564ad0b25ccd17b49`** ("Complete backend
  phases 1-5"), reportedly on local `main` and `backend` and pushed as `origin/backend`.
  `origin/main` was reportedly still at the initial commit. **Verify the current state.**
  Branches and commits may have changed since.

---

## 4. Workflow

1. Read `CLAUDE.md` completely, then `README.md` and `CLAUDE_HANDOFF_PHASES_1_TO_5.md`.
2. Run the read-only Git checks from §2 and record the current branch, the latest commits,
   and whether the working tree has uncommitted changes.
3. Inventory the repository:
   - packages and classes
   - every migration file, read in full
   - every test class: count the `@Test` and `@ParameterizedTest` methods per class
   - dependency versions from `pom.xml`. Use `./mvnw -B -q dependency:list` if resolving
     versions helps. It needs no network if dependencies are cached.
4. Read the core services in depth before you write about them:
   - `WorkerService`, `ScheduleService`, `PayService`
   - `DailyWorkService`
   - `EarningsCalculator`, `EarningsService`, `FinalizedEarningsGuard`
   - `PaymentService`, `SettlementService`, `FinanceLedger`
   - `Money`, `Fraction`, `EffectivePeriods`
   - `DataSourceConfig`, `HomeExpenseSQLiteDialect`

   Confirm these names exist. Use whatever the code actually contains.
5. Optionally run the test suite (§2) and record the exact result.
6. Write the Markdown guide (§5). Build every worked example by **tracing the real calculation
   code**, and check each example against a test where one exists. Cite the test.
7. Generate the PDF (§6) and verify it (§7).
8. Report to the user (§8).

---

## 5. Required guide contents

Use these 17 chapters in this order, with consistent heading levels. Start with a title page:
project name, "Technical Guide", date, and the commit hash you verified. Follow it with a
table of contents.

Teaching style for every chapter:
- Explain **what** each part does and **why** it exists.
- Define jargon in plain English the first time you use it (for example "dependency
  injection", "transaction", "migration", "foreign key", "trigger", "effective-dated",
  "idempotent", "WAL").
- Explain **cause and effect**: which problem a design decision prevents, and what would go
  wrong without it.
- Use diagrams (Mermaid or ASCII, rendered legibly in the PDF), tables, short code snippets
  (5–25 lines, quoted exactly from the source with their path), and step-by-step workflows.
- Give **source references** everywhere: path, class, method and test name, so the student
  can trace each claim, e.g. `service/SettlementService.java` → `settle(...)`, tested by
  `SettlementFlowIntegrationTest`.
- Make it comprehensive enough to study from, while keeping it readable. Summarize each
  chapter in a "Key points" box.

### Chapter 1: Project overview
Problem statement (why a household needs this), intended users, the requirements in
`CLAUDE.md`, the single-household, offline, local-only design and the reasons for it.

### Chapter 2: Technology stack
For each of Java 21, Spring Boot, Spring Data JPA, Hibernate, SQLite, Flyway, Maven Wrapper,
Thymeleaf, HTML/CSS/JavaScript and JUnit:
- what it is
- why it was chosen
- the exact version from `pom.xml` and the resolved dependencies
- **where it is used in this code**

State honestly where use is minimal. For example, check how much Thymeleaf, HTML, CSS and
JavaScript actually exists. Explain the SQLite-specific choices:
- the community dialect and the custom dialect subclass
- one connection in the pool
- per-connection pragmas
- `ddl-auto=validate`

### Chapter 3: Architecture
- the layered architecture: controller → service → repository → entity → database
- the request flow for the existing controller endpoint(s)
- dependency injection with constructor examples
- configuration classes
- validation: service-level rules plus database CHECKs and triggers
- transactions (`@Transactional`) and why atomicity matters for money
- error handling: `BusinessRuleException`, and how constraint violations become
  `DataIntegrityViolationException` through the dialect

Include a component diagram.

### Chapter 4: Repository and package tour
A directory tree with every package's purpose, plus a table of important classes:
responsibility, key methods, and collaborators. Show how the components work together in one
end-to-end example.

### Chapter 5: Database design
- an ER diagram, split into readable groups (workers and schedules, rates, work records,
  earnings, finance)
- tables, key columns, relationships, foreign keys, CHECK constraints, unique indexes and
  triggers
- storage conventions: integer paise, ISO date and time text, day-of-week 1–7, booleans 0/1,
  and why NULL-tolerant CHECKs needed `IS` or `IFNULL`
- a **migration-by-migration explanation of V1 to the latest version**: what each adds, and
  notable changes. For example, if V9 replaces a V8 index with a trigger, explain why without
  editing V8.
- why applied migrations must never be edited (Flyway checksums)

### Chapter 6: Phases 1–8
For each phase:
- objective
- features delivered
- engineering concepts learned
- source evidence (files and tests)
- **actual status**: Complete (verified), Reported, or Planned

Phases 6–8 must be described as **planned**, never as done.

### Chapter 7: Domain workflows
Step by step with sequence diagrams:
- creating a worker and employment period
- tasks and shifts
- schedules
- pay arrangement and rates
- opening a date and seeing expected activities
- recording work, absences and corrections
- calculating and reviewing monthly earnings, and finalizing
- recording payments and allocations
- advances and recovery
- preparing and settling a month, with rounding and carry-forward
- reopening

Name the service method for each step.

### Chapter 8: Pay models and worked financial examples
- all six primary models and the extra-work rules, as implemented
- integer paise: why `long` paise, why never `double` or `float`, with a small demonstration
  of floating-point error
- exact fractions (`Fraction`), and HALF_UP rounding applied once per amount
- display formatting

Give **at least one fully worked example per model**, plus salary proration, a partial-day
absence, a holiday, extra work on a day off, advance recovery with a cap, a payment with
excess, settlement rounding (each mode) and carry-forward.
- Show every intermediate step in paise.
- Derive each example from the code, and prefer the numbers in existing tests (cite them).
- **Double-check every arithmetic result.**

### Chapter 9: Business rules and edge cases
Cover the following, each with the rule, the reason, the source location and the test that
proves it:
- schedules vs confirmed work; unrecorded activities
- holidays (scheduled day vs day off)
- approved leave
- unauthorized absence and deduction decisions
- partial work suggestions and review
- extra work and precedence (double-counting prevention)
- rate history and effective dates
- missing rates (`NO_APPLICABLE_RATE` or equivalent)
- finalization rules and locks
- recovery eligibility and caps
- excess payments
- carry-forward
- overpayment and shortfall handling
- reopening
- immutability (void-and-replace, reversal records, triggers)
- audit trail

### Chapter 10: Testing strategy
- unit tests vs integration tests
- the base class and temporary database isolation, including the guard in
  `src/test/resources/config/application.properties`
- raw-SQL schema and trigger tests
- atomicity and rollback tests
- fixtures

Include a table of every test class with its purpose and test count. Explain
`./mvnw -B clean verify` and how a parameterized test expands its count. Report the current
test result only if you ran it this session; otherwise label it Reported (330).

### Chapter 11: Reliability, privacy, security, and Git hygiene
- local-only binding, no login (and why that is acceptable here; its risks)
- offline operation; data outside the repository
- `.gitignore` coverage
- WAL and why copying only the `.db` file is unsafe
- migration safety and backup-before-migrate practice
- Git hygiene: no `git add .`, reviewing diffs

Use two clearly separated lists: **Implemented safeguards** (with evidence) and
**Recommendations / not yet implemented**. Note that no in-app backup or restore feature
exists until Phase 7, if the code confirms that.

### Chapter 12: Running, stopping, testing and demonstrating safely
- prerequisites
- commands to build, test, run and stop
- running against a temporary data directory
- why the app must be stopped before `clean verify`
- a **safe demo plan** using illustrative data. Since there are no screens, the demo can
  walk through tests or a test-style scenario. Never use private data.

### Chapter 13: Teacher and viva questions
**30–35 questions** with accurate, concise model answers, grouped from beginner to advanced:
Java and Spring basics, architecture, database design, migrations, financial correctness,
testing, security, limitations, and "what would you do differently". Answers must match the
code.

### Chapter 14: Presentation scripts
- A natural **3-minute explanation** of about 400–450 words.
- A detailed **7–10-minute presentation script** of about 1,000–1,400 words, with suggested
  section timings and points to show on screen.

### Chapter 15: Glossary
At least 40 terms, in alphabetical order, each with a plain-English definition.

### Chapter 16: Limitations and future work
- known unfinished work and limitations, verified from the code and documents
- the goals of Phases 6, 7 and 8 from `CLAUDE.md` §18

### Chapter 17: Appendix
- A. Key files table
- B. Important commands
- C. Migration timeline (version, file, purpose)
- D. Test summary table
- E. Class and method reference for the main services, with signatures copied from the code
- F. Verification log: the Git state, migration count, test result (or "not run"), and tools
  used, all from this session

---

## 6. PDF generation

1. Check which tools are available without installing anything system-wide:
   `pandoc`, `xelatex` or `lualatex`, `wkhtmltopdf`, `chromium` or `google-chrome`
   (headless `--print-to-pdf`), `weasyprint`, and Python 3.
2. Preferred route: Markdown → HTML with a print stylesheet → PDF using headless Chromium or
   WeasyPrint. Alternatively, use Pandoc with a LaTeX engine.
3. If no PDF tool exists, ask the user before installing anything. Suggest a Python virtual
   environment with WeasyPrint or `markdown` plus a headless browser.
4. Layout requirements:
   - A4 page size and sensible margins
   - a title page and a clickable table of contents
   - **page numbers** in the footer
   - consistent heading styles
   - monospace code blocks with light shading, wrapped so no line is cut off
   - tables that fit the page width
   - diagrams rendered as images or clean monospace blocks. Do not leave raw Mermaid source
     in the PDF: render it if a renderer is available, else convert it to ASCII diagrams.
   - a font that renders the rupee sign `₹` (for example DejaVu Sans or Noto Sans)
5. Keep build files (HTML, CSS, images, scripts) in a temporary directory outside the
   repository. Only the two final files go in the repository root.

---

## 7. Verification before reporting

- Both files exist in the repository root and are non-empty.
- Extract the PDF's text (for example `pdftotext` or a Python PDF library) and confirm:
  - all 17 chapter headings are present
  - `₹` renders correctly
  - code blocks are intact
  - page numbers appear
- Render at least 3 sample pages to images and look at them: the title page or table of
  contents, a page with a table or code, and a page with a diagram. Fix any layout problems.
- Check that the Markdown and the PDF agree: the same chapters and the same question count.
- Search the guide for sensitive data: `/home/`, usernames, tokens, SHA-256 hashes of backups,
  and real names. Remove anything found.
- Spot-check 10 or more class, method and test names cited in the guide against the source
  (for example with `grep`). Fix any that don't exist.
- Recheck the arithmetic of every worked example.
- Confirm with `git status` that no tracked file changed. Only the two new untracked guide
  files should appear (plus any files that were already untracked).

---

## 8. Final report to the user

Report:
- the exact paths of both files, the PDF page count and the file sizes
- the tools used to build the PDF
- what was verified this session (Git state, migration count, tests run or not run, with the
  exact result line) and what remains **Reported**
- any gaps, uncertainties, or disagreements between the documents and the code
- a confirmation that no code, tests, migrations, Git state or live database were changed,
  and nothing was committed
