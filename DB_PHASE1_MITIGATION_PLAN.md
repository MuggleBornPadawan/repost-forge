# Database Phase 1 Mitigation Plan: Data Safety & Loss Prevention

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:executing-plans` or `superpowers:subagent-driven-development`. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Eliminate silent data loss vulnerabilities (C1, C2, C3 from `DB_RISKS.md`) by implementing atomic database restore with integrity verification, enforcing foreign key cascades and image file unlinking on deletion, and removing destructive deduplication queries from startup.

**Architecture:** Pure Babashka + embedded SQLite3 CLI. Multi-step database operations use temporary files, atomic renames (`fs/move`), explicit connection pragmas (`PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;`), and filesystem disk cleanup without external libraries.

**Tech Stack:** Babashka (`bb`), embedded SQLite3 CLI, `babashka.fs`, `babashka.process`, `clojure.test`.

---

## Global Constraints

- **Zero New Dependencies:** Do not add libraries to `bb.edn`.
- **Pure Babashka Runtime:** All scripts, migrations, and assertions execute in `bb` (~35MB RAM, ~15ms start).
- **Embedded SQLite:** Storage remains single-file SQLite database (`data/social_promoter.sqlite`).
- **Test Invariant:** `bb test` must pass after every task with 0 failures and 0 errors.

---

## Stack Alignment Audit

| Rule / Requirement | Stack Specification | Plan Compliance |
| :--- | :--- | :--- |
| **Engine** | Local embedded SQLite3 | Unchanged; fixes execution pragmas and atomic file handling |
| **Runtime** | Babashka (`bb`) | Uses built-in `babashka.fs` and `babashka.process/sh` |
| **Memory / Footprint** | Lean box (< 6GB RAM, Crostini) | 0 background daemons; 0 new processes |
| **Dependencies** | Minimal; no new deps without approval | 0 additions to `bb.edn` |
| **Test Runner** | `clojure.test` via `bb test` | TDD cycle enforced per task using `bb test -n social-promoter.db-test` |

---

## Task Breakdown

### Task 1: Atomic Database Restore with Integrity Check

**Files:**
- Modify: `src/social_promoter/db.clj` (`restore-db!`)
- Test: `test/social_promoter/db_test.clj`

**Problem Solved (C2):**
`restore-db!` currently deletes the active database before replaying the SQL dump. If replay fails or the dump is corrupted, the active database is lost, and a subsequent restore overwrites the single `.bak` copy with the corrupted database.

**Key Changes:**
1. Check that the source dump file exists and is non-empty.
2. Replay SQL into a temporary database file (`<db-path>.restore.tmp`).
3. Run `PRAGMA integrity_check;` on the temporary database. If it returns anything other than `[{"integrity_check" "ok"}]`, delete the temp file and throw an exception.
4. On verification pass:
   - Create a timestamped backup of the current database: `data/backups/social_promoter_<timestamp>.sqlite` (and maintain `<db-path>.bak`).
   - Atomically rename (`fs/move` with replace-existing) the verified temp database over the active database file.

- [ ] **Step 1: Write failing test in `test/social_promoter/db_test.clj`**
  Assert that attempting to restore a corrupted SQL file:
  - Fails with an exception.
  - Leaves the original database intact.
  - Does not corrupt or overwrite the existing database file.
- [ ] **Step 2: Run test to verify failure**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 3: Implement atomic restore in `src/social_promoter/db.clj`**
  Update `restore-db!` with temporary replay, integrity check, timestamped backup, and atomic rename.
- [ ] **Step 4: Run test to verify pass**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 5: Git commit**
  ```bash
  git add src/social_promoter/db.clj test/social_promoter/db_test.clj
  git commit -m "fix(db): implement atomic restore with integrity verification"
  ```

---

### Task 2: Foreign Key Cascade Enforcement & Disk Image Cleanup

**Files:**
- Modify: `src/social_promoter/db.clj` (`exec-raw!`, `delete-promotion!`)
- Test: `test/social_promoter/db_test.clj`

**Problem Solved (C3):**
Each `sqlite3` CLI process runs with `PRAGMA foreign_keys = 0` by default. Deleting a promotion leaves orphaned `promotion_revisions` in the database. Generated editorial image files on disk (`data/images/*.jpg`) are never deleted when a campaign is removed.

**Key Changes:**
1. In `exec-raw!`, prepend session configuration pragmas:
   `PRAGMA foreign_keys = ON; PRAGMA busy_timeout = 5000;`
2. In `delete-promotion!`:
   - Query all `image_path` records for the promotion and its revisions from `promotion_revisions` and `promotions`.
   - Delete image files on disk using `fs/delete-if-exists`.
   - Delete associated revisions explicitly:
     `DELETE FROM promotion_revisions WHERE promotion_id = <id>; DELETE FROM promotions WHERE id = <id>;` inside a single SQL batch.

- [ ] **Step 1: Write failing test in `test/social_promoter/db_test.clj`**
  Create a promotion with revisions and a dummy image file. Assert that calling `delete-promotion!` deletes the promotion, deletes its revisions from `promotion_revisions`, and unlinks the image file from disk.
- [ ] **Step 2: Run test to verify failure**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 3: Update `exec-raw!` and `delete-promotion!` in `src/social_promoter/db.clj`**
  Enable foreign keys and busy timeout; unlink image files and cascade delete revisions.
- [ ] **Step 4: Run test to verify pass**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 5: Git commit**
  ```bash
  git add src/social_promoter/db.clj test/social_promoter/db_test.clj
  git commit -m "fix(db): enforce foreign keys and unlink image files on promotion deletion"
  ```

---

### Task 3: Non-Destructive Startup in `init-db!`

**Files:**
- Modify: `src/social_promoter/db.clj` (`init-db!`)
- Test: `test/social_promoter/db_test.clj`

**Problem Solved (C1):**
`init-db!` runs an unconditional `DELETE FROM verified_handles` deduplication query (db.clj:93–102) and an outlet-specific hardcoded update for Indian Express on every server startup and namespace load. It keeps `MAX(id)`, which can overwrite user-verified handles with lower-confidence AI-discovered records.

**Key Changes:**
1. Remove lines 91–107 in `init-db!`.
2. Ensure table indexes are created with `IF NOT EXISTS` without deleting existing rows.
3. Keep handle deduplication logic inside `save-verified-handle!`, updating existing records rather than executing bulk deletes on startup.

- [ ] **Step 1: Write failing test in `test/social_promoter/db_test.clj`**
  Insert multiple handle records into a test database (e.g. verified `metadata` with low ID, and unverified with higher ID). Call `init-db!` and assert that no records are deleted.
- [ ] **Step 2: Run test to verify failure**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 3: Remove destructive `DELETE` and hardcoded update from `init-db!` in `src/social_promoter/db.clj`**
- [ ] **Step 4: Run test to verify pass**
  Run: `bb test -n social-promoter.db-test`
- [ ] **Step 5: Git commit**
  ```bash
  git add src/social_promoter/db.clj test/social_promoter/db_test.clj
  git commit -m "fix(db): remove destructive deduplication and hardcoded backfill from init-db"
  ```

---

## Verification & Review Gates

- **Suite Check:** `bb test` (must pass all tests with 0 failures).
- **Integrity Validation:** Run `bb -e "(require '[social-promoter.db :as db]) (db/restore-db! \"data/social_promoter.sqlite\" \"data/backup.sql\")"` on a scratch database.
- **Cascade Audit:** Verify zero orphaned revision records via:
  `sqlite3 data/social_promoter.sqlite "SELECT count(*) FROM promotion_revisions WHERE promotion_id NOT IN (SELECT id FROM promotions);"` (must return `0`).
