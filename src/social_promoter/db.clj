(ns social-promoter.db
  (:require [babashka.fs :as fs]
            [babashka.process :refer [sh]]
            [cheshire.core :as json]
            [clojure.string :as str]))

(defn sql-escape
  "Escapes a string for SQLite literal insertion."
  [val]
  (if (nil? val)
    "NULL"
    (str "'" (str/replace (str val) "'" "''") "'")))

(defn exec-raw!
  "Executes SQL on the given sqlite database path and returns parsed JSON result (if any)."
  [db-path sql]
  (let [res (sh {:in sql} "sqlite3" "-json" (str db-path))]
    (when-not (zero? (:exit res))
      (throw (ex-info (str "SQLite error: " (:err res)) {:sql sql :exit (:exit res)})))
    (let [out (str/trim (or (:out res) ""))]
      (if (str/blank? out)
        nil
        (json/parse-string out true)))))

(defn safe-alter-table!
  [db-path sql]
  (try
    (exec-raw! db-path sql)
    (catch Exception _ nil)))

(defn init-db!
  "Initializes the database schema if not present, and applies migrations."
  [db-path]
  (when-let [p (fs/parent db-path)]
    (fs/create-dirs p))
  (let [schema "
CREATE TABLE IF NOT EXISTS promotions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  url TEXT,
  canonical_url TEXT,
  title TEXT,
  source_name TEXT,
  source_handle TEXT,
  source_linkedin TEXT,
  author_name TEXT,
  author_handle TEXT,
  author_linkedin TEXT,
  article_excerpt TEXT,
  content_json TEXT,
  image_prompt TEXT,
  image_path TEXT,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_promotions_created_at ON promotions(created_at DESC);
"]
    (exec-raw! db-path schema)
    ;; Migrations for existing tables
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN canonical_url TEXT;")
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN source_linkedin TEXT;")
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN author_linkedin TEXT;")
    (safe-alter-table! db-path "CREATE UNIQUE INDEX IF NOT EXISTS idx_promotions_canonical_url ON promotions(canonical_url) WHERE canonical_url IS NOT NULL AND canonical_url != '';")
    true))

(defn parse-promotion-record
  [rec]
  (if (and rec (:content_json rec))
    (try
      (assoc rec :content (json/parse-string (:content_json rec) true))
      (catch Exception _
        rec))
    rec))

(defn find-by-canonical-url
  "Finds an existing promotion by its canonical URL."
  [db-path canonical-url]
  (when (and canonical-url (seq (str/trim canonical-url)))
    (let [sql (str "SELECT * FROM promotions WHERE canonical_url = " (sql-escape (str/trim canonical-url)) " LIMIT 1;")
          res (exec-raw! db-path sql)]
      (when-let [row (first res)]
        (parse-promotion-record row)))))

(defn save-promotion!
  "Inserts or updates a promotion record based on canonical URL deduplication."
  [db-path {:keys [url canonical-url title source-name source-handle source-linkedin
                   author-name author-handle author-linkedin
                   article-excerpt content-json image-prompt image-path]}]
  (let [canon (or (not-empty canonical-url) (not-empty url))
        existing (find-by-canonical-url db-path canon)
        content-str (if (string? content-json) content-json (json/generate-string content-json))]
    (if existing
      ;; Update existing promotion
      (let [existing-id (:id existing)
            sql (str "
UPDATE promotions SET
  url = " (sql-escape url) ",
  canonical_url = " (sql-escape canon) ",
  title = " (sql-escape title) ",
  source_name = " (sql-escape source-name) ",
  source_handle = " (sql-escape source-handle) ",
  source_linkedin = " (sql-escape source-linkedin) ",
  author_name = " (sql-escape author-name) ",
  author_handle = " (sql-escape author-handle) ",
  author_linkedin = " (sql-escape author-linkedin) ",
  article_excerpt = " (sql-escape article-excerpt) ",
  content_json = " (sql-escape content-str) ",
  image_prompt = " (sql-escape image-prompt) ",
  image_path = " (sql-escape (or image-path (:image_path existing))) ",
  created_at = CURRENT_TIMESTAMP
WHERE id = " (int existing-id) ";
")]
        (exec-raw! db-path sql)
        existing-id)
      ;; Insert new promotion
      (let [sql (str "
INSERT INTO promotions (
  url, canonical_url, title, source_name, source_handle, source_linkedin,
  author_name, author_handle, author_linkedin,
  article_excerpt, content_json, image_prompt, image_path
) VALUES (
  " (sql-escape url) ",
  " (sql-escape canon) ",
  " (sql-escape title) ",
  " (sql-escape source-name) ",
  " (sql-escape source-handle) ",
  " (sql-escape source-linkedin) ",
  " (sql-escape author-name) ",
  " (sql-escape author-handle) ",
  " (sql-escape author-linkedin) ",
  " (sql-escape article-excerpt) ",
  " (sql-escape content-str) ",
  " (sql-escape image-prompt) ",
  " (sql-escape image-path) "
);
SELECT last_insert_rowid() AS id;
")
            res (exec-raw! db-path sql)]
        (:id (first res))))))

(defn list-promotions
  "Lists the most recent promotions."
  ([db-path] (list-promotions db-path 50))
  ([db-path limit]
   (let [sql (str "SELECT id, url, canonical_url, title, source_name, source_handle, source_linkedin, author_name, author_handle, author_linkedin,
                          substr(article_excerpt, 1, 150) AS excerpt_short,
                          image_prompt, image_path, created_at
                   FROM promotions
                   ORDER BY id DESC LIMIT " (int limit) ";")
         rows (exec-raw! db-path sql)]
     (or rows []))))

(defn get-promotion
  "Retrieves a single promotion by ID."
  [db-path id]
  (let [sql (str "SELECT * FROM promotions WHERE id = " (int id) " LIMIT 1;")
        res (exec-raw! db-path sql)]
    (when-let [row (first res)]
      (parse-promotion-record row))))

(defn delete-promotion!
  "Deletes a promotion by ID."
  [db-path id]
  (let [sql (str "DELETE FROM promotions WHERE id = " (int id) ";")]
    (exec-raw! db-path sql)
    true))
