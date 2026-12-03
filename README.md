# Home Expense Manager

A simple, offline household staff and pay application for a single household on one
computer. Tell it each day what happened (worked, litres of milk, hours, leave, holiday) and
it works out what each person has earned in the month, exactly to the paisa.

## How to use it

1. **Staff**: add each worker once: job, start date, how they are paid (monthly salary, per
   day, per hour, per litre) and the weekdays they work.
2. **Today**: each day tap **Done** for each worker. For the milkman type the litres and press
   **Save litres**, or press **No delivery**. For an hourly worker type the hours. Use
   **Our holiday**, **On leave** or **Didn't come** when someone did not work. Wrong tap? Press **Undo**.
3. **Monthly Pay**: see what each person earned, what was paid so far and what is still to pay.
   Type the amount and press **Record payment**. **Give an advance** for money ahead of pay.
   After a month ends, press **Close this month** (choose rounding to the rupee there if you want it;
   the exact amount is the default). If someone did not come, answer **Reduce pay for this day?** on
   the Today screen first. If closing needs a decision (a deduction larger than the pay, or more paid
   than the month's amount), the **Month-end** screen opens with the choices; nothing is decided for you.
4. **Month-end** (from Monthly Pay): see how the amount was put together, change rounding, settle with
   your own choice for an unpaid or overpaid balance, reopen the days or the whole month with a reason,
   and add or undo a bonus or deduction. Every earlier version stays listed.
5. **Profile** (from Staff): fix a pay amount typed wrongly (only while no worked-out pay uses it),
   agree extra-work pay for a salaried worker (a day off, or extra hours), and see the full change history.
6. **Backup**: download one file with all your records and keep it safe. To go back to a backup,
   choose the file on the same page; it replaces your records straight away after it has been checked.
7. **Reports**: find a worker or show one job (the total adds up only the rows shown), and download
   the month as **Excel** (salary, payments and advances, amounts as numbers), as a **PDF**, or as CSV.
   Each worker's salary slip can be downloaded as a PDF. A download is not a backup.
8. **Payments** (from Monthly Pay): money that is paid but not yet placed against a month is shown on
   each payment, with the choice to place it on a closed month or to count it as an advance. Nothing is
   placed or turned into an advance without your choice.
9. **First month check** (Staff page, when needed): monthly workers added partway through a month before
   27 November 2026 may have had their first month counted as a full month. For each, choose to fix
   the weekdays (month not closed), take the difference off a later month (month settled), or keep it.

On **Today**, recording a day updates the page in place without jumping to the top. Opening a day from the
**Calendar** goes straight to that worker on Today. Steps that change a lot (closing, settling, reopening,
undoing a correction, marking someone as left, restoring a backup, deleting the account) ask once more
in plain words before going ahead.

The menu is on the left (a slide-in menu on a phone). At its foot are the colour choice
(**Light**, **Dark**, or **System** to follow the device), your account and **Sign out**.

## Known limits (version 1)

- One login per household: no separate roles for family members. A form post that came from another website is
  always refused (`SameOriginFilter`).
- Closing a month from Monthly Pay leaves any unpaid amount as "still to pay". To carry it to a later
  month instead, settle from the Month-end screen. An overpayment is never turned into an advance
  without your choice.
- Shifts and extra-task rates exist in the services but have no screens: the screens use one daily task.
- PDF reports embed the DejaVu Sans font (for the rupee sign); its licence is in
  `src/main/resources/fonts/LICENSE-DejaVu.txt`. PDFs are made with OpenPDF 3.0.6 (LGPL-2.1 / MPL-2.0).
- An advance is taken back from the next month closed after it was given, never from an earlier month.
- Changing pay or weekdays only works from a date with no recorded work or finished earnings after it.
- Restoring a backup takes effect straight away. The records it replaced are kept beside the
  household's file as `<number>.db.before-restore` in the `households` folder.
- Leave rule (as in the original project): approved leave is unpaid for monthly-salary staff
  (one day's pay is taken off); a household holiday is paid. Pinned by `BreakItTest`.
- Opening Monthly Pay recalculates in memory only; nothing is saved until a month is closed.

## Design

**Layers** (each only calls the one below it):

```
browser -> controller (HTTP, form parsing, messages)
        -> service    (all business rules, @Transactional, audit log)
        -> repository (Spring Data JPA)
        -> SQLite     (schema owned by Flyway migrations)
```

`controller/` has one class per screen plus `WebErrorAdvice`, which turns a
`BusinessRuleException` into a plain message on the same page. All money maths is in
`service/EarningsCalculator` using exact fractions (`money/Fraction`), rounded half-up once to
the paisa.

**Use cases**

| Who | Does | Screen |
| --- | --- | --- |
| Homemaker | Add a worker with pay and weekdays | Staff |
| Homemaker | Change pay or weekdays from a date, or record a last working day | Staff |
| Homemaker | Record the day: done, litres, hours, leave, holiday, no delivery | Today |
| Homemaker | Take back a wrong entry | Today (Undo) |
| Homemaker | See what each person earned, paid so far and still to pay | Monthly Pay |
| Homemaker | Record a payment | Monthly Pay |
| Homemaker | Keep a copy of all records | Backup |

**Main tables** (full schema in `src/main/resources/db/migration`):

```mermaid
erDiagram
    WORKER_TYPE ||--o{ WORKER : "is a"
    WORKER ||--o{ EMPLOYMENT_PERIOD : "works during"
    WORKER ||--o{ WORK_SCHEDULE : "has versions of"
    WORK_SCHEDULE ||--o{ SCHEDULE_ENTRY : "expects"
    TASK ||--o{ SCHEDULE_ENTRY : "for"
    WORKER ||--o{ PAY_ARRANGEMENT : "is paid by"
    WORKER ||--o{ PAY_RATE : "earns at"
    WORKER ||--o{ WORK_RECORD : "did"
    SCHEDULE_ENTRY ||--o{ WORK_RECORD : "confirmed by"
    WORKER ||--o{ EARNING_RUN : "earned in a month"
    EARNING_RUN ||--o{ EARNING_LINE : "explained by"
    WORKER ||--o{ PAYMENT : "was paid"
    PAYMENT ||--o{ PAYMENT_ALLOCATION : "applied to"
```

Records are never edited or deleted: a correction voids the old row and adds a linked one, so
the history always shows what was entered and when.

## Status

- Phase 1 (project foundation): Spring Boot application, SQLite connection, Flyway
  migrations, a placeholder home page and automated tests.
- Phase 2 (workers, schedules and rates): database tables, services, validation and
  tests for workers and employment periods, tasks and shifts, effective-dated weekly
  schedules, payment arrangements and pay-rate history, plus an audit log. There are no
  screens for these yet.
- Phase 3 (daily work and attendance): recording what actually happened for each
  scheduled activity (done, partly done, or not done because of a household holiday,
  approved leave or unauthorized absence), unscheduled extra work, duplicate warnings,
  deduction decisions for unauthorized absences, and void-and-replace corrections with
  full history. Backend only; no screens yet, and no earnings are calculated.

- Phase 4 (earnings calculation): monthly earnings per worker for all six payment models,
  calculated from recorded work, effective-dated rates and schedules. Every amount is an
  exact fraction rounded half-up once to the paisa and explained line by line. Partial
  work and amounts without a baseline wait for review; unrecorded scheduled activities
  block finalizing until recorded or explicitly confirmed. Finalized months lock their
  work records, rates and schedules. Backend only; no screens yet.

- Phase 5 (payments and settlements): payments with automatic oldest-first, explicit or
  "keep unallocated" allocation; excess handling; advances and automatic recovery;
  versioned monthly settlements with rounding, carry-forward and overpayment decisions;
  audited reopening of earnings and settlements; corrections by adjustment, reversal or
  reviewed void-and-replace. Financial history is never edited or deleted. Backend only.

- Phase 6 (screens): a Thymeleaf website in an earthy, minimal theme (see
  `src/main/resources/static/css/app.css`) built on the services above. Today, Staff,
  Monthly Pay and Backup. Settlements, advances and corrections have no screens yet.

## Requirements

- JDK 21
- An internet connection the first time you build (to download Maven and dependencies).
  The application itself runs fully offline.

You do not need Maven installed: the included Maven Wrapper (`./mvnw`) downloads the
correct version (3.9.16) automatically.

## Technology

Java 21, Spring Boot 4.1, Spring Data JPA / Hibernate 7.4 with the SQLite community
dialect, SQLite (xerial sqlite-jdbc), Flyway, Thymeleaf, JUnit.

## Build and test

```bash
./mvnw clean verify
```

Integration tests use a real SQLite database in a temporary folder. They never touch
the live household database.

## Run

**Easiest:** double-click `run.bat` (Windows) or run `./run.sh` (Mac/Linux). The first start builds the
program (about a minute), then your browser opens at <http://127.0.0.1:8080/>. Close the window to stop it.

**For development:** `./mvnw spring-boot:run`, or build once with `./mvnw -DskipTests package` and run
`java -jar target/home-expense-manager.jar`.

By default the server only accepts connections from this computer. To let other people use it, set
`SERVER_ADDRESS=0.0.0.0` and put HTTPS in front (see **Accounts** below).

## Android app (offline)

`mobile/` has an Android app with the daily-use screens (Overview, Attendance, Staff, Reports, Backup). It works offline with its own
SQLite database on the phone. Records move between the phone and the computer by backup file: a backup from one restores
on the other. See [mobile/README.md](mobile/README.md).

## Install on a computer (offline, one household)

The installed version is the same program with its own Java and its own window inside, so nothing else needs
installing. Starting it opens the program's own window, with the pages shown inside it (JavaFX's built-in web
view); no browser opens. The window is served from `http://127.0.0.1:8080/`, an address only this computer can reach.
Closing the window asks "Stop the program?"; answer Yes to stop it. Starting it a second time brings the first
window to the front. There is no sign-in: it is one household on one computer. The records are in
`.home-expense-manager` in your user folder, and the log is `logs/home-expense.log` inside it.

Inside the window: **Ctrl and + or -** change the text size (Ctrl and 0 resets it), and a download (Excel, PDF, CSV, a
backup) asks where to save it. There is no Print button there; the PDF downloads do the same job. Only if the window
cannot start on a computer (a missing system library) does the program open your browser instead, with a small window
to stop it.

Build it with `packaging/build-desktop.sh` (needs JDK 21; see the top of the script):

| Command | Result in `packaging/output/` | Build it on |
|---|---|---|
| `packaging/build-desktop.sh deb` | `home-expense-manager_0.1.0_amd64.deb` (about 160 MB); install with `sudo apt install /full/path/to/home-expense-manager_0.1.0_amd64.deb` | Linux |
| `packaging/build-desktop.sh exe` | a Windows installer (needs the WiX Toolset 3) | Windows |
| `packaging/build-desktop.sh app-image` | a plain folder you can run without installing | any |

A Windows installer can only be built on Windows. The workflow `.github/workflows/desktop-installers.yml` does it for
you: on GitHub open **Actions → Desktop installers → Run workflow**, then download the files from **Artifacts**
(a Windows `.exe` installer, a Windows zip that needs no install, and the Linux `.deb`).
Windows will say "Unknown publisher" until the installer is code-signed; choose **More info → Run anyway**.
The desktop build adds JavaFX (`./mvnw -Pdesktop package`, which the script runs for you); the web-server and Docker
builds leave it out. To run the plain program in this mode from a desktop build:
`java -Dhome-expense.desktop=true -jar target/home-expense-manager.jar`.

## Run with Docker

1. `docker compose up -d`
2. Open <http://localhost:8080/> and choose **Create your free account**.

Records are kept in the Docker volume `home-expense-data`, so they survive restarts and upgrades. To upgrade:
`git pull`, then `docker compose up -d --build`. Check health with `docker compose ps` or
<http://localhost:8080/actuator/health>. The container runs as a normal (non-root) user. Keep the data volume
on a local disk, not a network drive (SQLite needs a real local file system).

The compose file publishes the port to this computer only. To open it to your home network change the port
line to `"8080:8080"`, and put HTTPS in front (for example a reverse proxy), because a password typed over
plain HTTP can be read on the network.

## Accounts: many people, each with a private household

Anyone can **sign up** with a name, email and password. Each person gets a household of their own, with its own
database file (`<data folder>/households/<id>.db`), so one household can never see another's records. Sign-in
details live separately in `<data folder>/accounts.db`.

- **Passwords:** at least 9 characters with an uppercase letter, a lowercase letter, a digit and a special character.
  The sign-up page shows a strength bar, a show-password button, a live "passwords match" message and can suggest one.
- **Forgot password:** the person types their email and is sent a link that works once for 30 minutes. There is no
  change-password form: the same Forgot password link is the only way to choose a new password. This needs the server's
  mail settings (below); until they are set the page says reset by email is not set up yet.
- **Safety:** forms carry a one-time token, five wrong sign-ins lock that email and that address for ten minutes,
  sign-ups are limited to five per address per hour and `HOME_EXPENSE_MAX_HOUSEHOLDS` in total (default 500).
- **Delete my account** on the Account page asks for the word DELETE and the password, then removes the household's file and backups.
- **Records made with the older one-household version** are kept: the first person to sign up takes them over.
- Behind HTTPS, set `HOME_EXPENSE_SECURE_COOKIE=true`.
- Email is not verified when someone signs up. It is used only for the password reset link.

## Email for password reset

Set these as environment variables on the server (never in the code):
`SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`,
`SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH=true`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE=true`,
`HOME_EXPENSE_MAIL_FROM` (the sender address) and `HOME_EXPENSE_BASE_URL` (the public address of the site, for example
`https://pay.example.com`, used to build the link in the email). For Gmail use an app password.

## How different workers are handled

- **Monthly salary:** choose the weekdays they work. Days with no entry are "not recorded" and must be recorded or
  confirmed as not worked (Monthly Pay, "Review and fix before closing") before the month can be closed.
- **Milkman:** every day. Enter the litres each day; pay is litres times the price per litre.
- **Per day, per hour, per task:** listed every day. Mark only the days they came. An unmarked day simply means they did not
  work, so there is nothing to catch up and nothing nags.
- **A holiday or leave for one worker only** is added on the worker's profile page.

## Settings

Set these as environment variables (or as `--name=value` options):

| Variable | Meaning | Default |
| --- | --- | --- |
| `HOME_EXPENSE_DATA_DIR` | Folder holding all records (one file per household) | `~/.home-expense-manager` |
| `HOME_EXPENSE_TIMEZONE` | Time zone for "today" and month ends, for example `Asia/Kolkata` | this computer's zone |
| `HOME_EXPENSE_SECURE_COOKIE` | `true` once the site is served over HTTPS | `false` |
| `HOME_EXPENSE_MAX_HOUSEHOLDS` | How many households may sign up | `500` |
| `SERVER_ADDRESS` | Address to listen on. `0.0.0.0` lets other devices connect (use HTTPS) | `127.0.0.1` |
| `SERVER_PORT` | Port | `8080` |

## Backups

- **By hand:** the **Backup** screen downloads one file with your household's records. Keep copies away from this computer.
- **Automatic:** every day at 02:00 the program saves a copy of each household in `<data folder>/backups/<id>` and keeps the
  newest 14. These are on the same computer, so they protect against mistakes, not against losing the
  computer.
- **Restore:** choose a downloaded backup on the Backup screen. The file is checked first (a damaged file or one
  from a newer version is refused), then it replaces only your household's records at once. The records you had
  before are kept beside it as `<id>.db.before-restore`.

## Testing

`./mvnw clean verify` runs every test. `BreakItTest` tries to break the website (bad numbers, extreme dates,
double clicks, hostile text, damaged backups, forged posts); a `.github/workflows/build.yml` workflow runs the
same on every push. The limits it enforces are in `controller/InputRules.java`: litres up to 1,000 a day,
hours up to 24, amounts up to ₹10,00,000, dates from 2000 to one year ahead.

## Where data is stored

The live database is stored outside this repository:

```
~/.home-expense-manager/home-expense.db
```

The folder is created automatically on first start. SQLite runs in WAL mode, so the
folder may also contain `home-expense.db-wal` and `home-expense.db-shm` files; these are
part of the live database. Do not copy only the `.db` file as a backup. A proper backup
feature is the **Backup** screen: it downloads one complete, consistent copy of the database
(`VACUUM INTO`), so a single file is enough.

To use a different folder (for example, for a trial run):

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments=--home-expense.data-dir=/path/to/folder
```

## Database conventions

- Schema changes are made only through Flyway migrations in
  `src/main/resources/db/migration`. Hibernate validates the schema but never changes it.
- SQLite foreign keys are enforced on every connection.
- Money is stored as whole paise in `INTEGER` columns (Java `long`; ₹1 = 100 paise),
  never as SQLite `REAL`. Calculations use `BigDecimal`. Entered amounts with more than
  two decimal places are rejected, never rounded.
- Dates are stored as ISO text `YYYY-MM-DD`, times as `HH:MM`, timestamps as UTC text,
  days of the week as 1 (Monday) to 7 (Sunday), and booleans as 0/1. JPA converters in
  `model/converter` apply these conventions.
- Effective-dated records (schedules, payment arrangements, pay rates, employment
  periods) never overlap; this is enforced by triggers as well as by the services. A
  change adds a new version instead of editing an old one.
- Expected activities are not stored; they are worked out from the schedules. Work
  records are confirmed facts and are never edited or deleted: a correction voids the
  record and inserts a linked replacement. Database triggers enforce this.
- `HomeExpenseSQLiteDialect` adjusts Hibernate's SQLite dialect so that schema
  validation accepts SQLite `INTEGER` keys for Java `long`, and so that constraint
  failures are reported as data-integrity errors.

Stop the application before running `./mvnw clean verify`: the build deletes the
compiled classes a running application is using, which makes its pages fail.

## Release checklist

What is done, what is missing and what the review committees found: [docs/RELEASE_CHECKLIST.md](docs/RELEASE_CHECKLIST.md).
