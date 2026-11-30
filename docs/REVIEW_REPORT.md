# Review report and sprint plan

Date: 2026-11-30. Branch: `render-deploy`. Scope: the Neon change plus a read-only audit of the whole app.

## What was reviewed

| Review | Result |
|---|---|
| Code review of the Neon change | 6 findings. The main one (an old instance overwriting newer data during a deploy) is fixed in code, not yet tested. |
| Security review of the same change | Nothing reportable with confidence. |
| OWASP Top 10:2025 audit of the whole app | 10 findings, below. One household cannot reach another's data. |
| Committee (security, delivery risk, product/UX critics) | Changed the plan in five places, below. |
| Cloudflare Agents SDK | Skipped. It is for building Cloudflare agents, not Spring apps. |

## Findings to fix, in order

| # | Severity | Problem | Fix |
|---|---|---|---|
| 1 | High | Reset link host can come from the request (`LoginController.java:97,130-135`) when `HOME_EXPENSE_BASE_URL` is unset. A forged Host header makes the victim's email point at an attacker's site. | Refuse to send a reset email when the base URL is empty. Do not stop the whole app, because local and test runs have no base URL. Add `Referrer-Policy: no-referrer` and `Cache-Control: no-store` on `/reset`. |
| 2 | Medium | Behind Render every visitor shares the proxy IP (`SecurityConfig.java:88-90`, forward headers default to `none`). Five bad logins from anyone lock everyone out for 10 minutes. | Use Tomcat's `native` forwarding with Render's proxy range as the only trusted proxy, then check that redirects, the secure cookie and the same-origin check still work. Also review the per-email lockout, which can lock out one named person. |
| 3 | Medium | A restore upload can be 200 MB with no cap per household, and the Neon sync buffers whole files in memory. | Make the cap configurable and lower it (about 50 MB). Show a plain error page. |
| 4 | Low | Restore only runs `integrity_check`. A tampered file could carry extra triggers. | Compare triggers and views against the names the app's own migrations create, and reject only extra ones. **Do not reject all triggers.** The app has about 78, so that would block every real restore. |
| 5 | Low | A password reset does not end other sessions, and a deleted account's open session can recreate an empty database. | End sessions on reset and delete, and show "Password changed, please sign in again". |
| 6 | Low | No CSP or Referrer-Policy headers. | Start with Referrer-Policy and a report-only CSP. 16 templates have inline scripts or styles, so a strict CSP would break them. |
| 7 | Low | Sign-up says which emails exist. | **Deferred.** A generic message confuses users and only works if timing is equal too. The sign-up limit is the brake for now. |
| 8 | Info | Everyone's data sits in one Neon database as plain files, so anyone with `DATABASE_URL` can read all of it. | Keep it a Render secret. Encrypting snapshots is a later task. |
| 9 | Info | CSRF is skipped when `fixed-household` is set. That is a test setting. | Add a startup guard so it can never be set in production. |

## Changes the committee made to the plan

1. **Tests move into each fix**, instead of one step at the end where they are easy to drop. Add a Host-forgery test and a forwarded-IP test.
2. **Restore validation uses an allowlist**, not a blanket trigger ban.
3. **Secure cookie default stays off.** Turning it on by default stops local `http` sign-in. Render already forces it on.
4. **Neon Docker test is optional.** It needs Docker Desktop running. Skip it when `NEON_TEST_URL` is not set.
5. **Three items from the UX critic are added** because they matter most for a hosted app:
   - A notice when Neon is not connected, because data would then be lost on restart.
   - A way for the owner to reset a password without email, since the reset link needs SMTP and is a dead end without it.
   - A "waking up, 1–2 minutes" page for the free plan's cold start, plus friendly error pages (400, 403, 413, 429, 500).

## One sprint, in order

The `/dev`, `/ui` and `/human` skills are required parts of this sprint, not extras. Each has its own steps and its own line in the final report.

### Facts checked in the code before planning

- `LoginController.forgot` uses `requestBase(request)` only when `home-expense.base-url` is empty. The live site has `HOME_EXPENSE_BASE_URL` set, so **finding 1 is not exploitable on the live site today**. It still needs fixing for any deploy without it.
- `SecurityConfig.addressKey` uses `getRemoteAddr()`. The live service runs with forward headers `none`, because `HOME_EXPENSE_FORWARD_HEADERS` was added to `render.yaml` after the service was created. So every visitor shares the proxy address, and **finding 2 is live**.
- Upload limit is `200MB` (`application.properties:30`). `error.html` already exists, so the friendly errors extend it rather than adding new pages.
- `accounts.db` is not managed by Flyway. Adding a column to it is a hand-written schema change, so session invalidation is done without one (step 4).

### Corrections to the earlier plan

- **The "waking up" page is dropped.** While the free instance sleeps, the app is not running, so it cannot serve any page. Render shows its own loading screen. The README explains the wait instead.
- **Owner password reset without email:** when no mail server is set, the reset link is written to the server log (Render's Logs tab), which only the owner can read. This needs no new screen or bypass. Setting up a real mail server needs your SMTP login and stays optional.
- **Session invalidation** stores a fingerprint of the password hash in the session at sign-in. Each request checks that the account still exists and the fingerprint still matches. No schema change.
- **Restore allowlist** builds a fresh database at the backup's own migration version and compares the trigger and view names. Older backups pass, and extra objects are refused.
- **Client IP:** Tomcat's `native` forwarding trusts private-range proxies by default, which is how Render's proxy connects. This is checked on the live site in step 9 (bad logins from one client must not lock out another).
- **Per-email lockout** stays as an accepted risk: someone can lock one named person out for 10 minutes. It is documented, not changed.

### Steps

| Step | Work | Skill used | Done when |
|---|---|---|---|
| 0 | Load `/dev`, `/ui` and `/human`. Run the full test suite on the uncommitted Neon change, then commit it on its own. | all three | Suite passes; Neon test skipped or passing (needs Docker) |
| 1 | Reset link: refuse to email when the base URL is unset (log the link instead, see above). Add `Cache-Control: no-store` and `Referrer-Policy: no-referrer` on `/reset`. | `/dev` | Test: a forged Host header never appears in a sent link |
| 2 | Client IP: set `native` forwarding in `render.yaml` and `application.properties` default for hosted use. | `/dev` | Test: two clients behind one proxy are limited separately; redirects and cookie still work |
| 3 | Upload cap (configurable, default 50 MB) with a plain 413 message. Restore allowlist. | `/dev` | Tests: a current backup and an older-version backup restore; a file with an extra trigger is refused; an oversized upload shows the message |
| 4 | Session check per request (account exists, password fingerprint matches). | `/dev` | Test: after a reset, an old session is signed out with "Your password was changed, please sign in again" |
| 5 | Screens: "records are not being saved" notice when hosted without Neon (`HOME_EXPENSE_HOSTED=true` and no `DATABASE_URL`); friendly 400/403/413/429/500 in `error.html`; empty states; phone-width check of daily entry, staff and pay. | `/ui` | Each screen checked at 375 px and desktop |
| 6 | All user-facing wording: error messages, the notice, reset and sign-in text, README deploy and free-plan section. | `/human` | Read-through done |
| 7 | CSP in report-only mode, plus Referrer-Policy site-wide. | `/dev` | Every page clicked through; violations listed for a later strict CSP |
| 8 | `mvnw verify`, manual restore round-trip, local sign-in over `http`. | `/dev` | All green |
| 9 | Download a live backup. Push `render-deploy`. Set `HOME_EXPENSE_FORWARD_HEADERS=native` and `HOME_EXPENSE_HOSTED=true` on the live service. Check health, sign-in, the IP limit from two clients, and that data survives a manual restart. | `/dev` | All checks pass on the live site |
| 10 | Final report: what each skill was used for and what it changed. | `/human` | Report written |

**Cut or deferred:** dark-mode tweaks and animations, the sign-up message change, a strict (enforcing) CSP, snapshot encryption, and a cold-start page (not possible on the free plan).

**Limit to know:** `/ui` is built around React and Tailwind. This app uses Thymeleaf and plain CSS, so step 5 uses its design and accessibility principles, not its component libraries.

## Before pushing to the live branch

- The Neon files (`NeonStore.java`, `NeonStoreTest.java`, `render.yaml`) are still uncommitted. Commit and review them first.
- Download a backup from the live site first.
- Rollback is Render's Rollback button. It reverts code only and leaves data in Neon.
- Make no schema changes this sprint.
- Expect about 140 seconds of cold start when verifying the live site.

## Not assessed

Dependency CVEs, security-event logging and alerting, how Render's proxy handles `X-Forwarded-*` in practice, and whether the SQLite build keeps extension loading off.
