# Home Expense Manager for Android

An offline Android app with the daily-use screens of the computer program: **Overview (Day and Month), Attendance,
Staff (view, add, each person's page with their tasks, timings and days, Add work), Reports and Backup**, and the
"How to use" guide in the menu. Its words and rules are the same as on the computer.

Made for a phone:

- On Attendance and Overview the calendar folds into one bar at the top (day before, the date, day after). Tap the date
  to open the full calendar. On a wide screen it stays open at the top right, as on the computer.
- Attendance boxes are thumb-sized. Each tap moves to the next mark: ✓ came, ✗ missed, H holiday, then empty again.
  A day still to come can only be marked as a holiday.
- Reports makes the month as Excel or PDF on the phone, then asks: **Send or save** (WhatsApp, email, Drive, Files) or
  **Save in Downloads**. The Excel file is the same sheet the computer makes. The PDF is the month drawn as an A4 page,
  so every name and the ✓ ✗ marks show as on screen.

It is a web-app wrapper (Capacitor 8). The screens are web pages inside the app, and the records are kept in SQLite
(sql.js) in the app's private folder on the phone. The app has no internet permission, so it never goes online.

## What it does not do (yet)

- No pay, advances, payments or settlements. The computer program has switched those pages off for now too.
- No sign-in: the phone keeps one household.

## Phone and computer

The phone and the computer each keep their own records. They do not sync. Both use the same database layout, built
from the same migration files (`src/main/resources/db/migration`), so **a backup file from one restores on the other**:

- Phone to computer: Backup → **Send or save backup** (WhatsApp, email, Drive, Files) or **Save in Downloads**. On the
  computer: Backup → Restore a backup.
- Computer to phone: Backup → Download backup on the computer, get the file onto the phone, then on the phone use
  Backup → Restore a backup.

A restore replaces everything on that device; the records it had are kept as a safety copy. Enter new ticks on one
device at a time.

The app also keeps an automatic copy each day (the newest 14) and a safety copy before every restore, in its own folder.
Android's cloud backup is switched off for this app. Records leave the phone only when you send a backup yourself.

## Build

Needs Node 22+, Java 21 and the Android SDK (platform 36, build tools 36). From this folder:

```
npm install
npm test                  # logic, backup, report-file and computer-compatibility tests (one runs the computer's Flyway)
npm run build             # www/
npx cap sync android      # copies www/ into the Android project
cd android && ANDROID_HOME=~/Android/Sdk ./gradlew assembleDebug
# → android/app/build/outputs/apk/debug/app-debug.apk
```

To try it in a desktop browser at phone size: `npm run build && npm run serve`, then open http://127.0.0.1:8095/.
In a browser the records are kept in the browser's own storage.

### After adding a database migration

Run `npm run migrations` (needs the computer program's Maven dependencies). It runs the computer program's own Flyway on
an empty database and writes `src/generated/migrations.js` with each migration's SQL and Flyway checksum. The phone then
upgrades its database the same way Flyway does on the computer. `npm test` fails until this has been done.

### Icons

`python3 scripts/make-icons.py` makes the launcher icons and splash screens from `../packaging/icon.png`.

## Layout

| Path | What it is |
| --- | --- |
| `src/core/household.js` | The rules: a port of WorkerService, CatalogService, ScheduleService, RoutineService and the Staff, Attendance, Overview and Reports pages |
| `src/core/xlsx.js`, `src/core/pdf.js` | The Excel workbook (a port of XlsxWriter, with its own small zip writer) and the one-page PDF |
| `src/core/db.js` | The SQLite database, migrations as Flyway does them, and backup checks (as BackupService.validate) |
| `src/core/dates.js` | Dates as `YYYY-MM-DD` text, written the way the computer pages write them |
| `src/app/` | The screens (`views.js`), page switching and forms (`main.js`), saving on the phone (`storage.js`), drawing a report (`report.js`) |
| `src/index.html`, `src/mobile.css` | The page frame; the computer program's `app.css` is copied in unchanged at build time |
| `test/` | `node --test` tests, ported from the computer program's StaffPagesTest and WorkerPageTest, plus backup and report-file tests |
| `android/` | The Android project made by `npx cap add android` (manifest: no internet permission, no cloud backup) |
