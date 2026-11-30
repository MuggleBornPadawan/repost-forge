# Database Layer: Behavior and Risk Analysis

- **Module:** `src/social_promoter/db.clj`
- **Commit:** `f096e70` (2026-11-29)
- **Scope:** persistence, migrations, handle directory, revision log, dump/restore
- **Status:** analysis only; no code changed

Severity assumes the app is localhost-only. If it is exposed to a network, add authentication and treat concurrency as critical.

---

## 1. Purpose

`social-promoter.db` is the entire persistence layer for RepostForge: schema and migrations, the verified-handle directory, promotion records, and an append-only revision log. Storage is an embedded SQLite file accessed through the external `sqlite3` CLI — there is no JDBC driver and no connection pool.

---

## 2. Architecture

- Every read and write spawns a new `sqlite3 -json <db>` process (`exec-raw!`, db.clj:14).
- SQL is assembled as strings; values are quoted by `sql-escape` (db.clj:7), IDs and limits are cast with `int`.
- Rows return with snake_case keyword keys. `content_json` stays a string until `parse-promotion-record` parses it into `:content`.
- Three tables:
  - `promotions` — current promotion row plus `active_revision_num`
  - `promotion_revisions` — immutable snapshots, `UNIQUE(promotion_id, revision_num)`
  - `verified_handles` — publications and journalists, deduplicated by partial unique indexes
- Database path is passed into every function; callers use `core/default-db-path` = `data/social_promoter.sqlite`.

---

## 3. Key functions

| Function | Role |
|---|---|
| `exec-raw!` (14) | Pipes SQL into `sqlite3 -json`, parses the last result, throws on non-zero exit |
| `sql-escape` (7) | Builds SQL literals; `nil` → `NULL`, `'` doubled |
| `init-db!` (31) | Creates schema, applies migrations, deduplicates handles, backfills Indian Express |
| `clean-domain` (113) | Lowercases, strips scheme and `www.`, splits on `[/?#:]` |
| `normalize-pub-name` (123) | Lowercases and strips a leading `the ` |
| `get-verified-handle` (132) | Publication by domain then name; journalist by name with publication ordered first |
| `save-verified-handle!` (181) | Check-then-update/insert with per-entity deduplication |
| `save-promotion!` (365) | Deduplicates by exact canonical URL, inserts or updates, appends a revision |
| `create-revision!` (294) | `INSERT` snapshot then `UPDATE` promotion content and `active_revision_num` |
| `get-revision` (330) | Promotion row overlaid with a specific or active revision snapshot |
| `get-promotion` (359) | `get-revision` with `nil`, i.e. the active revision |
| `list-revisions` (277) | Metadata only (no content) for the revision stepper |
| `list-promotions` (425) | History list, excerpt truncated to 150 chars, limit 50 by default |
| `delete-promotion!` (437) | Deletes the promotion row only |
| `update-promotion-content-json!` (444) | Appends a revision with the current image fields |
| `update-promotion-image!` (452) | Appends a revision with the current content fields |
| `dump-db!` / `restore-db!` (459, 472) | Text `.dump` / replay, with a single `.bak` safety copy |
| `dump-cli!` / `restore-cli!` (489, 496) | `bb db:dump` / `bb db:restore` wrappers with hardcoded DB path |

---

## 4. Data flow

### Handles

1. `core/enhance-with-verified-handles` looks up a publication by name + domain, then a journalist by name + publication.
2. A DB hit wins over metadata; otherwise Gemini lookup or metadata fallback.
3. `handle-generate` saves the user-approved values before generating content.
4. `save-verified-handle!` finds an existing row and updates it, or inserts a new one.

### Promotions and revisions

1. `save-promotion!` computes `canon = canonical-url or url`.
2. `find-by-canonical-url` does an exact string match.
3. Existing row: `UPDATE promotions`, then `create-revision!` with trigger `"all"`.
4. New row: `INSERT promotions`, then `create-revision!` with trigger `"initial"`.
5. `create-revision!` computes `max(revision_num) + 1`, inserts the snapshot, then copies it into `promotions` and sets `active_revision_num`.
6. `get-promotion` → `get-revision` with the active number, so reads see the snapshot, not just the row.

### Dump / restore

- Dump: `sqlite3 <db> .dump` → text file (default `data/backup.sql`).
- Restore: copy live DB to `<db>.bak` → delete live DB → pipe SQL into `sqlite3` → `init-db!` again.
- The dump contains `PRAGMA foreign_keys=OFF;` and `BEGIN TRANSACTION;`, and `backup.sql` is intended to be committed to Git.

---

## 5. Risk register

### Critical — silent data loss

#### C1. Startup migration deletes handles on every run

- **Where:** `init-db!` dedupe `DELETE` (db.clj:93), hardcoded Indian Express backfill (db.clj:105), called at namespace load (core.clj:15), in `-main`, and through `bb.edn` `:init`.
- **Trigger:** any duplicate rows, every task and server start.
- **Impact:** keeps `MAX(id)`, not the best-verified row; an AI-inferred duplicate can replace a user-confirmed handle. No log, no backup, no dry run.
- **Mitigation:** make it a one-time, logged migration; merge instead of delete; back up before migrating; remove the project-specific backfill.

#### C2. Restore can destroy the last good backup

- **Where:** `restore-db!` (db.clj:472–487).
- **Trigger:** invalid or partial dump; restoring a second time after a failed restore.
- **Impact:** the live DB is deleted before replay; a failed replay leaves a partial DB, and the next restore copies that partial DB over the only `.bak`.
- **Mitigation:** replay into a temp DB and verify (`PRAGMA integrity_check`), then atomically rename; keep timestamped backups; validate the dump first.

#### C3. Deletes leave orphan revisions and images

- **Where:** `delete-promotion!` (db.clj:437); schema cascade at db.clj:71; image generation at core.clj:139 and 194; delete handler at core.clj:260.
- **Trigger:** deleting a promotion.
- **Impact:** `ON DELETE CASCADE` is declared but not enforced because each `sqlite3` process starts with `PRAGMA foreign_keys = 0` (verified). Revisions survive; image files are never removed. "Deleted" campaigns persist in the DB, dumps, and Git history.
- **Mitigation:** run `PRAGMA foreign_keys=ON` in the same SQL batch as the delete (or delete revisions explicitly), delete the image file, and audit orphans.

### High — wrong published output or failed writes

#### H1. Cross-outlet journalist handles

- **Where:** `get-verified-handle` journalist branch (db.clj:132–179).
- **Trigger:** common name; missing or unknown publication.
- **Impact:** publication match is only `ORDER BY`, not a filter, so a same-named journalist at another outlet supplies the handle. The tool then tags the wrong person in a published post.
- **Mitigation:** require a publication match or mark the result unverified; never silently reuse a global identity.

#### H2. Exact-domain matching misses real outlets

- **Where:** `clean-domain` (db.clj:113), publication lookup (db.clj:132).
- **Trigger:** `m.`/`amp.`/country subdomains, ports, IPv6, or a publication name passed as `domain`.
- **Impact:** duplicate publication rows, missed cached handles, repeated AI lookups, inconsistent handles. `clean-domain` only strips `www.` and splits on `:`.
- **Mitigation:** normalize to registrable domain (public suffix list), validate domains on save, and match subdomains explicitly.

#### H3. No transactions and no busy timeout

- **Where:** `exec-raw!` (db.clj:14), `create-revision!` (db.clj:294), `save-promotion!` (db.clj:365).
- **Trigger:** concurrent http-kit requests, two server instances, or a failure between steps.
- **Impact:** `busy_timeout` is `0` and journal mode is `delete` (verified), so writers fail immediately with `SQLITE_BUSY`. Each `exec-raw!` is a separate process; `create-revision!`'s INSERT and UPDATE autocommit separately, and `save-promotion!` inserts before its first revision exists. Partial writes and revision-number collisions are possible.
- **Mitigation:** serialize writes in one owner process, use `BEGIN IMMEDIATE`/`COMMIT` in a single invocation, set a busy timeout, and enable WAL.

#### H4. Missing revisions are masked

- **Where:** `get-revision` fallback (db.clj:330–357); callers at core.clj:233 and 243.
- **Trigger:** stale revision URL, deleted or never-created snapshot.
- **Impact:** the function returns the current promotion row labelled revision 1 instead of `nil`, so the UI shows the wrong snapshot and "restore" appends a bogus `restored_vN` revision.
- **Mitigation:** return `nil` when the requested revision does not exist; let callers 404.

#### H5. Dumps are a retention and privacy liability

- **Where:** `dump-db!` (db.clj:459), README workflow, `.gitignore` (SQLite ignored, `backup.sql` not).
- **Trigger:** `bb db:dump` followed by a commit.
- **Impact:** deleted promotions, article text, and journalist handles remain in Git history forever. No API keys are stored, but content is not sanitized and there is no retention policy.
- **Mitigation:** separate operational backups from repo fixtures; sanitize or encrypt dumps; document that deletion is not erasure.

### Medium — fragile, not always broken

| Risk | Where | Impact |
|---|---|---|
| Check-then-insert race on handles | `save-verified-handle!` (181) | Unique-index violations become 500s under concurrency |
| Handles cannot be cleared | same | Empty `twitter_handle`/`linkedin_tag` are skipped, preserving stale values; `verified_by` is always overwritten with no freshness check |
| Migration errors swallowed | `safe-alter-table!` (25), `init-db!` | Disk-full, lock, or corruption failures look like success |
| `dump-db!` NPE on a bare filename | `fs/create-dirs (fs/parent ...)` (468) | `bb db:dump foo.sql` throws; only paths with a directory work (verified) |
| `created_at` reset on save | `save-promotion!` (391), `create-revision!` (316) | History only looks right because lists order by `id`; external reports see the wrong creation time |
| `set-active-revision!` unused and unvalidated | db.clj:322 | If wired up later, it can point a promotion at another promotion's revision |
| `int` casts and negative limits | IDs and `list-promotions` | Overflow above 2.1B; negative limit means "no limit" in SQLite |
| Delete returns `true` for missing IDs | `delete-promotion!` (437), `delete-verified-handle!` (253) | Callers cannot distinguish success from a no-op |
| Hand-built SQL | everywhere | No injection found in current paths (values escaped, IDs `int`-cast), but every future call site must remember to escape |

---

## 6. Recommended remediation order

1. Validate dumps into a temp DB, then atomic rename; keep timestamped backups.
2. Enable `PRAGMA foreign_keys=ON` per connection (or delete revisions explicitly) and delete image files.
3. Make migrations non-destructive: log, merge, or soft-delete instead of `DELETE`.
4. Serialize writes, add `BEGIN IMMEDIATE`/`COMMIT` and a busy timeout, enable WAL.
5. Require publication matches for journalist handles and normalize to registrable domains.
6. Return `nil` for missing revisions; remove the synthetic fallback.
7. Sanitize or exclude dumps from Git; document retention.

---

## 7. Verification notes

Checked locally on 2026-11-29:

```bash
# Foreign keys are off for every new sqlite3 process
sqlite3 data/social_promoter.sqlite "PRAGMA foreign_keys;"   # 0

# No busy timeout, rollback journal
sqlite3 data/social_promoter.sqlite "PRAGMA busy_timeout; PRAGMA journal_mode;"  # 0, delete

# Dump starts with foreign_keys=OFF and a transaction
sqlite3 data/social_promoter.sqlite ".dump" | head -2

# dump-db! parent-directory failure mode
bb -e '(require (quote [babashka.fs :as fs])) (fs/create-dirs (fs/parent (fs/file "backup.sql")))'
# NullPointerException

# babashka.process/sh returns on non-zero exit; it does not throw
bb -e '(require (quote [babashka.process :refer [sh]])) (println (sh "false"))'
# {:exit 1 ...}
```

Cascade behavior was inferred from `PRAGMA foreign_keys = 0` plus the absence of an enabling pragma anywhere in the code. It was not exercised destructively against `data/social_promoter.sqlite`.
