"""Builds the Java mini project report (UCS553) in the department's format. Run: python build_report.py"""
import os
from docx import Document
from docx.enum.section import WD_SECTION
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH, WD_BREAK
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(HERE, "shots")
OUT = os.path.join(HERE, "..", "Home_Expense_Manager_Project_Report.docx")
FONT = "Times New Roman"

doc = Document()
sec = doc.sections[0]
sec.page_width, sec.page_height = Cm(21.0), Cm(29.7)
sec.left_margin, sec.right_margin = Cm(3.0), Cm(2.5)
sec.top_margin, sec.bottom_margin = Cm(2.5), Cm(2.5)

normal = doc.styles["Normal"]
normal.font.name = FONT
normal.font.size = Pt(12)
normal.element.rPr.rFonts.set(qn("w:eastAsia"), FONT)
normal.paragraph_format.line_spacing = 1.5
normal.paragraph_format.space_after = Pt(6)
for name, size, before in (("Heading 1", 16, 18), ("Heading 2", 13.5, 14), ("Heading 3", 12, 10)):
    st = doc.styles[name]
    st.font.name = FONT
    st.font.size = Pt(size)
    st.font.bold = True
    st.font.color.rgb = RGBColor(0, 0, 0)
    st.element.rPr.rFonts.set(qn("w:eastAsia"), FONT)
    st.paragraph_format.space_before = Pt(before)
    st.paragraph_format.space_after = Pt(6)
    st.paragraph_format.keep_with_next = True


# ---------------------------------------------------------------- helpers
def para(text="", bold=False, italic=False, size=None, align=None, space_after=None, keep=False, indent=None):
    p = doc.add_paragraph()
    run = p.add_run(text)
    run.bold, run.italic = bold, italic
    if size:
        run.font.size = Pt(size)
    if align is not None:
        p.alignment = align
    if space_after is not None:
        p.paragraph_format.space_after = Pt(space_after)
    if keep:
        p.paragraph_format.keep_with_next = True
    if indent:
        p.paragraph_format.left_indent = Cm(indent)
    return p


def body(text):
    p = para(text)
    p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
    return p


def bullets(items):
    for item in items:
        p = doc.add_paragraph(style="List Bullet")
        p.paragraph_format.line_spacing = 1.3
        p.paragraph_format.space_after = Pt(2)
        p.add_run(item)


def numbered(items):
    for item in items:
        p = doc.add_paragraph(style="List Number")
        p.paragraph_format.line_spacing = 1.3
        p.paragraph_format.space_after = Pt(2)
        p.add_run(item)


def page_break():
    doc.add_paragraph().add_run().add_break(WD_BREAK.PAGE)


def shade(cell, color):
    tcPr = cell._tc.get_or_add_tcPr()
    shd = OxmlElement("w:shd")
    shd.set(qn("w:val"), "clear")
    shd.set(qn("w:color"), "auto")
    shd.set(qn("w:fill"), color)
    tcPr.append(shd)


def table(rows, widths, header=True, size=10.5):
    t = doc.add_table(rows=len(rows), cols=len(rows[0]))
    t.style = "Table Grid"
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    for i, row in enumerate(rows):
        for j, text in enumerate(row):
            cell = t.cell(i, j)
            cell.width = Cm(widths[j])
            cell.text = ""
            p = cell.paragraphs[0]
            p.paragraph_format.line_spacing = 1.15
            p.paragraph_format.space_after = Pt(2)
            r = p.add_run(text)
            r.font.size = Pt(size)
            if header and i == 0:
                r.bold = True
                shade(cell, "D9D9D9")
    doc.add_paragraph().paragraph_format.space_after = Pt(4)
    return t


def figure(name, width_cm, caption):
    p = doc.add_paragraph()
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    p.paragraph_format.keep_with_next = True
    p.add_run().add_picture(os.path.join(SHOTS if name.endswith(".jpg") else HERE, name), width=Cm(width_cm))
    c = para(caption, italic=True, size=10.5, align=WD_ALIGN_PARAGRAPH.CENTER)
    c.paragraph_format.space_after = Pt(10)


def code(text):
    for line in text.strip("\n").split("\n"):
        p = doc.add_paragraph()
        pPr = p._p.get_or_add_pPr()
        shd = OxmlElement("w:shd")
        shd.set(qn("w:val"), "clear")
        shd.set(qn("w:color"), "auto")
        shd.set(qn("w:fill"), "F2F2F2")
        pPr.append(shd)           # first, so the formatting below is inserted after it in schema order
        p.paragraph_format.line_spacing = 1.0
        p.paragraph_format.space_after = Pt(0)
        p.paragraph_format.left_indent = Cm(0.4)
        r = p.add_run(line if line else " ")
        r.font.name = "Consolas"
        r.element.rPr.rFonts.set(qn("w:eastAsia"), "Consolas")
        r.font.size = Pt(8.5)
    doc.add_paragraph().paragraph_format.space_after = Pt(4)


def add_field(paragraph, instruction, dirty=False):
    run = paragraph.add_run()
    begin = OxmlElement("w:fldChar")
    begin.set(qn("w:fldCharType"), "begin")
    if dirty:
        begin.set(qn("w:dirty"), "true")
    instr = OxmlElement("w:instrText")
    instr.set(qn("xml:space"), "preserve")
    instr.text = instruction
    sep = OxmlElement("w:fldChar")
    sep.set(qn("w:fldCharType"), "separate")
    txt = OxmlElement("w:t")
    txt.text = "Right-click here and choose Update Field to show the page numbers."
    end = OxmlElement("w:fldChar")
    end.set(qn("w:fldCharType"), "end")
    for el in (begin, instr, sep, txt, end):
        run._r.append(el)


def footer_page_numbers(section):
    p = section.footer.paragraphs[0]
    p.alignment = WD_ALIGN_PARAGRAPH.CENTER
    add_field(p, "PAGE")
    # the field placeholder text is not wanted in the footer; Word fills in the number
    for t in p._p.iter(qn("w:t")):
        t.text = "1"


# ---------------------------------------------------------------- cover page
for _ in range(2):
    para("")
para("UCS553: Enterprise Web Application", bold=True, size=16, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=4)
para("Mini Project Report", bold=True, size=14, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=22)
para("Home Expense Manager", bold=True, size=22, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=4)
para("A web application for household worker attendance, pay, advances and monthly settlement",
     italic=True, size=13, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=26)
para("Under the Guidance of", size=12, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=2)
para("[Guide name, designation]", bold=True, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para("[Department], Thapar Institute of Engineering Technology", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=22)
para("Submitted By:", bold=True, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=2)
para("[Roll number]    Tanmay", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para("[Roll number]    [Student 2, if any]", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para("[Roll number]    [Student 3, if any]", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=24)
para("Computer Science Engineering Department", bold=True, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=0)
para("Thapar Institute of Engineering Technology, Patiala", bold=True, align=WD_ALIGN_PARAGRAPH.CENTER, space_after=18)
para("In Partial Fulfilment of the Requirements for the Degree of Bachelor of Engineering in Computer Engineering",
     align=WD_ALIGN_PARAGRAPH.CENTER, space_after=6)
para("at", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=6)
para("Thapar Institute of Engineering Technology, Patiala", align=WD_ALIGN_PARAGRAPH.CENTER, space_after=18)
para("November 2026", bold=True, align=WD_ALIGN_PARAGRAPH.CENTER)
page_break()

# ---------------------------------------------------------------- abstract
doc.add_heading("Abstract", level=1)
body("Many households in India depend on people who come in for a few hours a day: a maid, a cook, a milkman, a driver. "
     "Each is paid in a different way. One gets a fixed monthly salary, one is paid per litre of milk, one per day worked. "
     "Most families track this in a notebook, and arguments about missed days, advances and part payments are common.")
body("Home Expense Manager is a Java 21 web application, built with Spring Boot, that replaces the notebook. The owner records "
     "each day who came and what they did. The program works out what every person has earned under their own pay model, "
     "recovers advances, records part payments and shows what is still owed. A month can be closed, and reopened later "
     "with the full history kept. Money is stored as whole paise, so no amount is ever rounded without the owner choosing it.")
body("Many families can use one installation. Each family has a private household with its own database file, and one "
     "household can never see another's records. The application has backup and restore, CSV, Excel and PDF reports, "
     "password reset by email, and protections against common web attacks. It is deployed on Render with an optional "
     "Neon (PostgreSQL) copy of its data so records survive restarts. It is covered by 418 automated tests, all passing.")
para("Keywords: Java, Spring Boot, SQLite, Flyway, Thymeleaf, Spring Security, household payroll, multi-tenant web application.",
     italic=True, size=11)
page_break()

# ---------------------------------------------------------------- table of contents
doc.add_heading("Table of Contents", level=1)
tp = doc.add_paragraph()
add_field(tp, 'TOC \\o "1-2" \\h \\z \\u', dirty=True)
para("The page numbers appear once the field is updated in Word (right-click the list, then Update Field).",
     italic=True, size=10)
page_break()

# ================================================================= CHAPTER 1
doc.add_heading("Chapter 1: Introduction", level=1)
doc.add_heading("1.1 Introduction to the Project", level=2)
body("Home Expense Manager is a server-rendered web application for managing the people who work in a home and the money "
     "owed to them. The owner signs in, adds each worker with a job (maid, cook, milkman, driver, cleaner, gardener or a custom job), "
     "chooses how that person is paid, and then records the day's work on a Today screen. A calendar shows who came, who was "
     "off and why. A Pay screen shows what each person has earned in the month, what has been paid, and what is left.")
body("The project grew in phases. The first phases built the database and the worker, schedule and rate rules. Later phases added "
     "daily attendance, the earnings calculation, advances and payments, monthly settlement with corrections, and finally the "
     "screens, reports and backups. A last phase made it a hosted service: sign-up for many households, password reset by email, "
     "and deployment on Render with a Neon database copy.")
doc.add_heading("1.2 Problem Statement", level=2)
body("Paying household staff correctly is harder than it looks. Pay models differ, workers take leave, holidays and unannounced "
     "days off must be treated differently, advances have to be recovered from later pay, and part payments need to be matched "
     "to the right month. A paper notebook or a spreadsheet does not enforce any of these rules. The owner loses track of "
     "what is owed, history gets overwritten, and disputes cannot be settled because the original entries are gone.")
body("The problem to solve is: give an ordinary household a simple tool that records work as it happens, applies the agreed pay "
     "rules the same way every time, never loses or silently changes history, and works from a phone.")
doc.add_heading("1.3 Objectives of the Project", level=2)
bullets([
    "Support the main pay models: monthly salary, per day, per hour, per unit (milk per litre) and per task, plus extra work on top.",
    "Record daily attendance, including partial work, household holidays, approved leave and unauthorised absence.",
    "Calculate earnings exactly, with money kept as integer paise and no hidden rounding.",
    "Track advances and recover them from eligible earnings, never more than is available and never twice.",
    "Record part payments and match each to a month, keeping any excess separate until the owner decides.",
    "Close a month, reopen it, and correct it later, while keeping an unchangeable history.",
    "Let many families use one installation with strict separation between households.",
    "Provide backup and restore, exports (CSV, Excel, PDF) and a safe, tested deployment.",
])
doc.add_heading("1.4 Scope of the Project", level=2)
body("Inside the scope: sign-up and sign-in for many households; staff, schedules and pay history; daily work and attendance; "
     "earnings, advances, payments and settlements; household expenses; reports; backup and restore; password reset by email; "
     "hosting on Render with optional Neon storage; a layout that works on phones.")
body("Outside the scope: income tax, provident fund or any legal payroll filing; paying money through the application (it only "
     "records payments made by cash, UPI, card or bank transfer); more than one sign-in per household; and a native mobile app.")
page_break()

# ================================================================= CHAPTER 2
doc.add_heading("Chapter 2: System Design", level=1)
doc.add_heading("2.1 System Architecture", level=2)
body("The application is a layered Spring Boot program. A request passes through the Spring Security filters, reaches a "
     "controller, which calls a service, which reads and writes through Spring Data repositories. The unusual part is the "
     "data layer: the program does not use one database. Every household has its own SQLite file, and a routing data source "
     "opens the right file for the signed-in household.")
figure("architecture.png", 14.5, "Figure 2.1: System architecture")
body("The filter chain protects every page. SameOriginFilter refuses form posts that came from another website, every form carries "
     "a one-time CSRF token, ThrottleFilter locks sign-in after five wrong tries, and HouseholdFilter binds the signed-in "
     "household to the request. If no household is bound, any database access fails, so a missing binding can never fall "
     "through to someone else's records. Sign-in details live in a separate small file, accounts.db, so restoring or deleting a "
     "household's records cannot change who can sign in.")
body("Two optional parts sit at the edge. MailService sends reset links by SMTP. NeonStore copies the database files to a Neon "
     "(PostgreSQL) database and restores them at start-up, which is what lets the free Render plan, which has no permanent disk, "
     "keep its records.")
doc.add_heading("2.2 Use Case Diagram", level=2)
figure("usecase.png", 13.5, "Figure 2.2: Use case diagram")
body("The household owner is the main actor. The mail server is a secondary actor used only for password reset. The table below "
     "names the use cases and the screen that provides each.")
table([
    ["Use case", "Screen", "What the owner does"],
    ["Sign up and sign in", "Sign in, Create account", "Makes a household, signs in with email and password"],
    ["Reset a forgotten password", "Forgot password, Choose a new password", "Gets a one-time link valid for 30 minutes"],
    ["Add and manage workers", "Staff", "Adds a person, changes pay or last day, restarts later"],
    ["Set pay model, rates, weekdays", "Staff", "Chooses monthly, daily, hourly, per litre or per task pay"],
    ["Record daily work", "Today", "Marks done, absent, holiday or leave; enters litres or hours"],
    ["View attendance calendar", "Calendar", "Sees each day's status for one person"],
    ["Record payments and advances", "Pay", "Records a payment, gives an advance"],
    ["Close and reopen a month", "Pay, settlement pages", "Closes a month, corrects it later"],
    ["Review earnings before closing", "Review page", "Confirms unrecorded days and amounts that need a decision"],
    ["Export reports", "Reports", "Downloads CSV, Excel or PDF"],
    ["Back up and restore", "Backup", "Downloads one file, restores it after a check"],
], [4.6, 4.2, 6.2])
doc.add_heading("2.3 Class Diagram", level=2)
figure("classdiagram.png", 15.2, "Figure 2.3: Class diagram of the main entities")
body("The model package holds 57 classes. The diagram shows the central ones. A Worker has a WorkerType, one or more "
     "EmploymentPeriods, effective-dated WorkSchedules (each with ScheduleEntries), effective-dated PayArrangements and PayRates, "
     "and WorkRecords for what actually happened. An EarningRun turns work records into EarningLines for a month. Payments "
     "are separate from the PaymentAllocations that match them to months. Advances are recovered through AdvanceRecoveries "
     "linked to earning lines. A Settlement has versions, so a closed month can be reopened without losing the first close.")
doc.add_heading("2.4 Activity Diagram", level=2)
figure("activity.png", 11.0, "Figure 2.4: Activity diagram from daily work to a closed month")
body("The flow is the same each month. Work is recorded day by day. At the month end the owner reviews days that were never recorded, "
     "sees the earnings preview with its basis, lets advances be recovered, and records payments. If everything adds up, the "
     "month is closed. If not, the owner fixes entries and goes round again.")
doc.add_heading("2.5 Database Design / ER Diagram", level=2)
figure("er.png", 15.2, "Figure 2.5: Database design (main tables)")
body("Each household database has 32 tables, created by ten Flyway migrations (V1 to V10). The design follows a few firm rules:")
bullets([
    "Money is stored as integer paise (a long in Java). No floating-point type is used for money anywhere.",
    "Dates are ISO text (YYYY-MM-DD) with a check constraint, so they sort correctly and bad dates are refused by the database.",
    "Nothing financial is edited or deleted. Work records, payments and expenses are voided and replaced by a new row that points back to the old one.",
    "The database enforces the rules itself with 78 triggers: periods of one worker cannot overlap, audit rows cannot change, finalised earnings cannot be edited.",
    "Foreign keys are switched on for every connection.",
])
doc.add_heading("2.6 Module Description", level=2)
table([
    ["Module", "Main classes", "Purpose"],
    ["Accounts and sign-in", "LoginController, AccountService, AccountStore", "Sign-up, sign-in, reset by email, delete account"],
    ["Household isolation", "HouseholdContext, RoutingDataSource, HouseholdDatabases", "Binds each request to one household's database"],
    ["Staff", "StaffController, WorkerService, ScheduleService", "Workers, employment periods, schedules, pay changes"],
    ["Daily work", "HomeController, DailyWorkService", "Today screen, attendance, quantities, holidays"],
    ["Calendar and history", "CalendarController, CalendarService", "Day-by-day status and monthly summary"],
    ["Earnings", "EarningsService, EarningsCalculator, PayService", "Rate lookup, proration, preview and finalised runs"],
    ["Payments and advances", "PaymentService, FinanceLedger, PayController", "Payments, allocations, advances, recoveries"],
    ["Settlement", "SettlementService, SettlementController", "Close, reopen, corrections, rounding choice"],
    ["Reports and exports", "ReportsController, PdfReport, XlsxWriter", "CSV, Excel and PDF output"],
    ["Backup and restore", "BackupService, BackupController", "Consistent backup, checked restore, nightly copy"],
    ["Hosting", "NeonStore, SecurityConfig, render.yaml", "Neon copy, proxy-aware limits, Render blueprint"],
], [3.6, 6.0, 5.4], size=10)
page_break()

# ================================================================= CHAPTER 3
doc.add_heading("Chapter 3: Implementation", level=1)
doc.add_heading("3.1 Technologies and Tools Used", level=2)
table([
    ["Area", "Technology", "Use in this project"],
    ["Language", "Java 21", "All server code"],
    ["Framework", "Spring Boot 4.1.1", "Web layer, configuration, scheduling"],
    ["Persistence", "Spring Data JPA, Hibernate", "Entities and repositories"],
    ["Database", "SQLite (sqlite-jdbc), HikariCP", "One file per household, one file for accounts"],
    ["Migrations", "Flyway", "Ten versioned schema scripts, run per household"],
    ["Views", "Thymeleaf, HTML, CSS, JavaScript", "Server-rendered pages with a small amount of script"],
    ["Security", "Spring Security", "Sign-in, CSRF, headers, session checks"],
    ["Reports", "OpenPDF, a small XLSX writer", "PDF and Excel output"],
    ["Mail", "Spring Mail (SMTP)", "Password reset link"],
    ["Build", "Maven and the Maven Wrapper", "Build and test with one command"],
    ["Testing", "JUnit 5, Spring MockMvc, AssertJ, Mockito", "418 automated tests"],
    ["Hosting", "Docker, Render (free plan)", "Running service with HTTPS"],
    ["Cloud copy", "Neon (PostgreSQL), PostgreSQL JDBC", "Keeps database files across restarts"],
], [3.0, 5.5, 6.5], size=10)
doc.add_heading("3.2 Project Structure / Package Structure", level=2)
code("""
Home-Expense-Manager/
  pom.xml, mvnw, Dockerfile, docker-compose.yml, render.yaml
  src/main/java/com/homeexpense/
    HomeExpenseManagerApplication.java      start-up (restores from Neon first)
    config/        6 classes   security, rate limiter, same-origin filter, data source
    controller/   20 classes   one per screen group, plus error handling
    dto/          12 classes   data carried between layers
    exception/     1 class     BusinessRuleException
    export/        2 classes   PdfReport, XlsxWriter
    household/     7 classes   accounts, routing data source, Neon copy
    model/        57 classes   entities and enums (model/finance, model/earnings)
    money/         2 classes   Money (paise), Fraction (exact ratios)
    repository/   30 classes   Spring Data repositories
    service/      19 classes   business rules
  src/main/resources/
    db/migration/  V1 to V10   Flyway scripts (32 tables, 78 triggers)
    templates/     21 pages    Thymeleaf
    static/        css, js, fonts
  src/test/java/               about 8,800 lines of tests
""")
body("The main code is about 14,000 lines of Java. The controllers only translate between web requests and service calls. "
     "All business rules live in the services, so they can be tested without a browser.")
doc.add_heading("3.3 Description of Classes and Interfaces", level=2)
table([
    ["Class", "Role"],
    ["HouseholdContext", "Remembers which household the current thread works for. Fails loudly if none is bound."],
    ["RoutingDataSource", "A DataSource that hands out connections to the bound household's database."],
    ["HouseholdDatabases", "Creates, opens, migrates, replaces and deletes household database files."],
    ["AccountStore", "Reads and writes sign-in details and reset codes in accounts.db."],
    ["Money", "Converts text and rupees to exact paise and back. Rejects more than two decimal places."],
    ["EarningsCalculator", "Works out pay for each model from the recorded work and the rate in force on that date."],
    ["PaymentService, FinanceLedger", "Record payments, allocate them to months and keep the running balance."],
    ["SettlementService", "Closes and reopens months and applies the owner's rounding choice."],
    ["BackupService", "Makes a consistent copy with VACUUM INTO and restores a checked file."],
    ["NeonStore", "Copies database files to Neon and restores them at start-up."],
    ["SecurityConfig", "Filter chain, sign-in limits, headers and the session check."],
    ["WebErrorAdvice", "Turns exceptions into plain pages and never shows a stack trace."],
], [4.6, 10.4], size=10)
doc.add_heading("3.4 Implementation of Major Modules", level=2)
doc.add_heading("Household isolation", level=3)
body("Every request binds the signed-in person's household in HouseholdFilter. RoutingDataSource asks HouseholdContext for that "
     "household and opens its file. Because there is no shared table of records, a mistake in a query cannot show another "
     "household's data. Object ids such as a worker or payment id are looked up only inside the caller's own file.")
doc.add_heading("Earnings and the pay models", level=3)
body("Each worker has one primary pay arrangement for any date, with optional extra rates for agreed extra tasks, hours or days. "
     "Rates are effective-dated, so changing a rate affects future days only and old earnings keep the rate that applied when "
     "the work was done. Monthly salary is prorated for a part month by scheduled working days, and the calculation basis is shown "
     "to the owner. Intermediate daily amounts are not rounded.")
doc.add_heading("Payments, advances and settlement", level=3)
body("A payment is separate from its allocation to a month. If a payment is more than the selected balance, only the matching part "
     "is allocated and the excess stays unallocated until the owner says what it is. Advances are recovered first from eligible "
     "earnings and never beyond what is available. A closed month can be reopened. After a payment, corrections add a separate "
     "adjustment with an amount, reason and date, so the original payment is never altered.")
doc.add_heading("Backup and restore", level=3)
body("A backup is one SQLite file made with VACUUM INTO, which folds in the write-ahead log, so a single file is complete. On restore "
     "the file is opened read-only and checked: it must pass SQLite's integrity check, carry Flyway's history table, not come from a "
     "newer version, and contain only triggers and views that this program's own migrations create. Uploads are limited to 50 MB. "
     "The old records are kept beside the new ones as a safety copy.")
doc.add_heading("Hosting and the Neon copy", level=3)
body("Render's free plan wipes the disk on every restart. When DATABASE_URL points to a Neon database, NeonStore copies every database "
     "file there about every 15 seconds and restores them before the program opens anything. Each row carries a revision number, and a "
     "copy is written only if the row still has the revision this instance last saw. That stops an old instance, still shutting down "
     "during a deploy, from overwriting newer data.")
doc.add_heading("Security", level=3)
body("Passwords are stored with bcrypt through Spring's delegating encoder, with length and complexity rules. Reset tokens are 256 random "
     "bits, stored only as a hash, valid once for 30 minutes. A reset link is built from the configured site address and never from "
     "the Host header the visitor sent. Sessions end when the password changes or the account is deleted. Pages send a Referrer-Policy "
     "and a report-only Content-Security-Policy.")
doc.add_heading("3.5 Exception Handling", level=2)
body("Rule violations throw BusinessRuleException with a message written for the owner, such as 'Enter the litres first, or press No "
     "delivery.' WebErrorAdvice catches it and shows the message on a plain page. A page that was opened with GET shows the error "
     "itself and never redirects, so a bad record cannot trap the browser in a redirect loop. Database errors, oversized uploads and "
     "anything unexpected each have their own handler. Stack traces are never shown (server.error.include-stacktrace=never). "
     "The database adds a second line of defence: its triggers raise errors for forbidden changes, which Spring turns into "
     "DataIntegrityViolationException. NeonStore treats a failed copy as a warning and retries, but refuses to start the program "
     "if the saved copy cannot be read, because starting empty would later overwrite it.")
doc.add_heading("3.6 Collection Framework Usage", level=2)
bullets([
    "ConcurrentHashMap<Long, HikariDataSource> in HouseholdDatabases keeps one open connection pool per household, safely shared between threads.",
    "HashMap and HashSet in NeonStore remember the revision, hash and change signature of every saved file and the set of files that no longer exist.",
    "An immutable Set (Set.copyOf) in BackupService holds the trigger and view names a valid backup may contain.",
    "List and Stream are used to list and filter backup files, and in the services to group work records and earnings by month and by worker.",
    "Maps and collectors in EarningsCalculator, PaymentService and FinanceLedger look up rates by date and total amounts by month.",
])
doc.add_heading("3.7 Database Connectivity", level=2)
body("Household databases use HikariCP with one connection each, SQLite foreign keys on, WAL mode and a five-second busy timeout. Idle "
     "connections close after ten seconds so many households do not keep many files open. Flyway runs its scripts on a household's "
     "file the first time it is opened. Hibernate only validates the schema (ddl-auto=none); it never changes it. accounts.db is "
     "reached through a JdbcTemplate. NeonStore uses plain JDBC over TLS to Neon's PostgreSQL, with a prepared statement for every write.")
doc.add_heading("3.8 Important Code Snippets", level=2)
para("HouseholdContext.current(): no household bound means no database access.", bold=True, size=11, keep=True)
code("""
public long current() {
    Long id = CURRENT.get();
    if (id != null) {
        return id;
    }
    if (fixed != null) {
        return fixed;                      // used only by automated tests
    }
    throw new IllegalStateException("No household is signed in for this work.");
}
""")
para("Money.toPaise(): exact conversion, no hidden rounding.", bold=True, size=11, keep=True)
code("""
public static long toPaise(BigDecimal rupees) {
    if (rupees.stripTrailingZeros().scale() > 2) {
        throw new BusinessRuleException("The amount " + rupees.toPlainString()
            + " has more than two decimal places. Amounts are recorded to the paisa "
            + "and are never rounded automatically.");
    }
    return rupees.movePointRight(2).longValueExact();
}
""")
para("A database trigger (V6): audit history can never be changed.", bold=True, size=11, keep=True)
code("""
CREATE TRIGGER trg_audit_event_no_update
BEFORE UPDATE ON audit_event
BEGIN
    SELECT RAISE(ABORT, 'Audit events cannot be changed');
END;
""")
para("NeonStore.write(): a copy is saved only if nobody else changed the row.", bold=True, size=11, keep=True)
code("""
UPDATE db_snapshot SET data = ?, updated_at = now(), rev = rev + 1
 WHERE name = ? AND rev = ?        -- the revision this instance last saw
RETURNING rev
-- no row returned: another instance wrote newer data, so this one stops saving that file
""")
para("BackupService: only triggers and views the program itself creates are allowed in a restored file.", bold=True, size=11, keep=True)
code("""
Set<String> known = knownTriggersAndViews();   // built once from the program's own migrations
try (ResultSet r = s.executeQuery(
        "SELECT name FROM sqlite_master WHERE type IN ('trigger', 'view')")) {
    while (r.next()) {
        if (!known.contains(r.getString(1))) {
            throw new BusinessRuleException("That backup contains parts this program did not create, "
                + "so it was not used. Your records were not changed.");
        }
    }
}
""")
page_break()

# ================================================================= CHAPTER 4
doc.add_heading("Chapter 4: Results and Screenshots", level=1)
body("The screenshots below were taken from the running application with a sample household: Demo Family, with three workers "
     "(Sunita Devi, a maid on a monthly salary; Ramesh Kumar, a milkman paid per litre; Geeta Sharma, a cook paid per day). "
     "The live service runs at https://home-expense-manager-oidw.onrender.com.")
doc.add_heading("4.1 Main Application Screen", level=2)
figure("overview.jpg", 14.0, "Figure 4.1: Overview screen with the month's totals and what needs attention")
body("The Overview shows how many people work in the home, how many entries are still to record today, what has been earned and paid "
     "in the month, what is still to pay and the advances to take back. The 'Needs attention' list names days that were never recorded.")
doc.add_heading("4.2 Functional Screenshots", level=2)
figure("login.jpg", 11.0, "Figure 4.2: Sign-in screen")
figure("today.jpg", 14.0, "Figure 4.3: Today screen, where each day's work is recorded")
figure("staff.jpg", 14.0, "Figure 4.4: Staff screen with each person's job and pay")
figure("pay.jpg", 14.0, "Figure 4.5: Monthly Pay screen with payment entry")
figure("calendar.jpg", 14.0, "Figure 4.6: Calendar showing each day's status for one person")
figure("backup.jpg", 14.0, "Figure 4.7: Backup screen: download, automatic copies and restore")
doc.add_heading("4.3 Input and Output Demonstrations", level=2)
table([
    ["Input", "Output"],
    ["Add Sunita Devi, Maid, monthly salary 9000, Monday to Saturday", "Staff screen lists 'Maid - Rs 9000.00 a month'"],
    ["Add Ramesh Kumar, Milkman, 60 per litre, every day", "Staff screen lists 'Rs 60.00 per litre (pay depends on litres delivered)'; Today asks for litres"],
    ["Add Geeta Sharma, Cook, 400 per day, Mon, Wed, Fri", "Staff screen lists 'Cook - Rs 400.00 a day'"],
    ["'Mark all as worked' for 23 to 30 November", "Pay screen: Sunita earned Rs 9000.00 for the month"],
    ["Pay 5000 to Sunita by UPI, reference 'UPI demo'", "Pay screen: Paid so far Rs 5000.00; Overview: Paid this month Rs 5000.00, Still to pay Rs 4000.00"],
    ["Open the Overview", "Needs attention: 'Ramesh Kumar: 29 days are not recorded yet this month'"],
], [7.2, 7.8], size=10)
doc.add_heading("4.4 Error Handling Demonstrations", level=2)
figure("error404.jpg", 13.0, "Figure 4.8: A page that does not exist shows a plain message, not a stack trace")
figure("mobile_signup.jpg", 6.2, "Figure 4.9: On a phone, with the notice shown when the host has no database connected")
table([
    ["Situation", "What the program does"],
    ["Five wrong sign-in attempts", "Locks sign-in for ten minutes with a clear message"],
    ["Password reset link used twice or after 30 minutes", "Shows that the link is not valid any more"],
    ["Password reset when email is not set up", "Writes the link to the server log for the person who runs the server"],
    ["Backup file over 50 MB", "Shows 'That file is too big' and explains what to do"],
    ["Backup file with an extra trigger or view", "Refuses it and leaves the current records unchanged"],
    ["Amount with more than two decimal places", "Refuses it and explains the format"],
    ["Password changed on another device", "The old session is signed out with an explanation"],
    ["Hosted with no Neon database", "Every page shows that records can be lost on a restart"],
], [6.5, 8.5], size=10)
doc.add_heading("Testing summary", level=3)
body("The build runs 418 automated tests with no failures and none skipped. They include the schema and trigger rules, all pay models, "
     "partial months, leave and holidays, advance recovery, payment allocation and excess, settlement, rounding and reopening, "
     "household isolation, sign-up and reset, upload limits, restore checks, and the Neon save and restore. Command: "
     "./mvnw verify (the Neon tests need a throw-away PostgreSQL database and the NEON_TEST_URL setting). "
     "A real backup download, restore, tampered-file refusal and 60 MB upload were also tried by hand against a running copy.")
page_break()

# ---------------------------------------------------------------- references
doc.add_heading("References", level=1)
numbered([
    "Spring Boot reference documentation. https://spring.io/projects/spring-boot",
    "Spring Security reference. https://docs.spring.io/spring-security/reference/",
    "Spring Data JPA and Hibernate ORM documentation. https://hibernate.org/orm/documentation/",
    "SQLite documentation: VACUUM INTO and write-ahead logging. https://www.sqlite.org/lang_vacuum.html and https://www.sqlite.org/wal.html",
    "Flyway documentation. https://documentation.red-gate.com/flyway",
    "Thymeleaf documentation. https://www.thymeleaf.org/documentation.html",
    "OpenPDF library. https://github.com/LibrePDF/OpenPDF",
    "Java SE 21 documentation (BigDecimal, java.time, java.util.concurrent). https://docs.oracle.com/en/java/javase/21/",
    "Render documentation: web services, blueprints, free plan limits. https://render.com/docs",
    "Neon documentation: connecting to PostgreSQL. https://neon.com/docs",
    "OWASP Top 10:2025. https://owasp.org/Top10/",
    "Project repository: Home-Expense-Manager, branch render-deploy. https://github.com/code-tan-p/Home-Expense-Manager",
])

footer_page_numbers(sec)
for zoom in doc.settings.element.iter(qn("w:zoom")):
    zoom.set(qn("w:percent"), "100")
props = doc.core_properties
props.author = "Tanmay"
props.last_modified_by = "Tanmay"
props.title = "Home Expense Manager - Mini Project Report"
props.subject = "UCS553: Enterprise Web Application"
props.comments = ""
props.keywords = ""
doc.save(OUT)
print("saved", os.path.abspath(OUT))
