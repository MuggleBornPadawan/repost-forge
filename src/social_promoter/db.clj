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

(defn init-db!
  "Initializes the database schema if not present."
  [db-path]
  (when-let [p (fs/parent db-path)]
    (fs/create-dirs p))
  (let [schema "
CREATE TABLE IF NOT EXISTS promotions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  url TEXT,
  title TEXT,
  source_name TEXT,
  source_handle TEXT,
  author_name TEXT,
  author_handle TEXT,
  article_excerpt TEXT,
  content_json TEXT,
  image_prompt TEXT,
  image_path TEXT,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_promotions_created_at ON promotions(created_at DESC);
"]
    (exec-raw! db-path schema)
    true))

(defn save-promotion!
  "Inserts a promotion record into the database and returns the new ID."
  [db-path {:keys [url title source-name source-handle author-name author-handle
                   article-excerpt content-json image-prompt image-path]}]
  (let [sql (str "
INSERT INTO promotions (
  url, title, source_name, source_handle, author_name, author_handle,
  article_excerpt, content_json, image_prompt, image_path
) VALUES (
  " (sql-escape url) ",
  " (sql-escape title) ",
  " (sql-escape source-name) ",
  " (sql-escape source-handle) ",
  " (sql-escape author-name) ",
  " (sql-escape author-handle) ",
  " (sql-escape article-excerpt) ",
  " (sql-escape (if (string? content-json) content-json (json/generate-string content-json))) ",
  " (sql-escape image-prompt) ",
  " (sql-escape image-path) "
);
SELECT last_insert_rowid() AS id;
")
        res (exec-raw! db-path sql)]
    (:id (first res))))

(defn parse-promotion-record
  [rec]
  (if (and rec (:content_json rec))
    (try
      (assoc rec :content (json/parse-string (:content_json rec) true))
      (catch Exception _
        rec))
    rec))

(defn list-promotions
  "Lists the most recent promotions."
  ([db-path] (list-promotions db-path 50))
  ([db-path limit]
   (let [sql (str "SELECT id, url, title, source_name, source_handle, author_name, author_handle,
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
