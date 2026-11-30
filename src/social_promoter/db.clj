(ns social-promoter.db
  (:require [babashka.fs :as fs]
            [babashka.process :refer [sh]]
            [cheshire.core :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.string :as str]))

(defn sql-escape
  "Escapes a string for SQLite literal insertion."
  [val]
  (if (nil? val)
    "NULL"
    (str "'" (str/replace (str val) "'" "''") "'")))

(defn exec-raw!
  "Executes SQL on the given sqlite database path and returns parsed JSON result (if any).
   Enforces foreign keys and busy timeout for SQLite sessions."
  [db-path sql]
  (let [session-sql (str "PRAGMA foreign_keys = ON;\n" sql)
        res (sh {:in session-sql} "sqlite3" "-cmd" ".timeout 5000" "-json" (str db-path))]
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

CREATE TABLE IF NOT EXISTS verified_handles (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_type TEXT NOT NULL,
  name TEXT NOT NULL,
  domain TEXT,
  publication TEXT,
  twitter_handle TEXT,
  linkedin_tag TEXT,
  verified_by TEXT,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_handles_name ON verified_handles(entity_type, name);

CREATE TABLE IF NOT EXISTS promotion_revisions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  promotion_id INTEGER NOT NULL REFERENCES promotions(id) ON DELETE CASCADE,
  revision_num INTEGER NOT NULL,
  trigger_type TEXT NOT NULL,
  content_json TEXT NOT NULL,
  image_prompt TEXT,
  image_path TEXT,
  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(promotion_id, revision_num)
);
CREATE INDEX IF NOT EXISTS idx_revs_promo ON promotion_revisions(promotion_id, revision_num DESC);
"]
    (exec-raw! db-path schema)
    ;; Migrations for existing tables
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN canonical_url TEXT;")
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN source_linkedin TEXT;")
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN author_linkedin TEXT;")
    (safe-alter-table! db-path "ALTER TABLE promotions ADD COLUMN active_revision_num INTEGER DEFAULT 1;")
    (safe-alter-table! db-path "CREATE UNIQUE INDEX IF NOT EXISTS idx_promotions_canonical_url ON promotions(canonical_url) WHERE canonical_url IS NOT NULL AND canonical_url != '';")
    (safe-alter-table! db-path "ALTER TABLE verified_handles ADD COLUMN domain TEXT;")
    (safe-alter-table! db-path "CREATE INDEX IF NOT EXISTS idx_handles_domain ON verified_handles(domain);")
    (safe-alter-table! db-path "CREATE UNIQUE INDEX IF NOT EXISTS idx_handles_pub_domain ON verified_handles(domain) WHERE entity_type = 'publication' AND domain IS NOT NULL AND domain != '';")
    (safe-alter-table! db-path "CREATE UNIQUE INDEX IF NOT EXISTS idx_handles_pub_name ON verified_handles(lower(trim(name))) WHERE entity_type = 'publication' AND (domain IS NULL OR domain = '');")
    (safe-alter-table! db-path "CREATE UNIQUE INDEX IF NOT EXISTS idx_handles_journalist ON verified_handles(lower(trim(name)), ifnull(lower(trim(publication)), '')) WHERE entity_type = 'journalist';")
    true))

(defn clean-domain
  "Extracts and normalizes clean base domain (e.g. 'https://www.indianexpress.com/article' -> 'indianexpress.com')."
  [s]
  (when (and s (seq (str/trim (str s))))
    (let [trimmed (str/lower-case (str/trim (str s)))
          no-proto (str/replace trimmed #"^https?://" "")
          host (first (str/split no-proto #"[/?#:]"))
          clean (str/replace (or host "") #"^www\." "")]
      (when (seq clean) clean))))

(defn normalize-pub-name
  "Strips leading 'the ' and trims for publication comparison."
  [s]
  (when (and s (seq (str/trim (str s))))
    (-> (str/trim (str s))
        str/lower-case
        (str/replace #"^the\s+" "")
        str/trim)))

(defn get-verified-handle
  "Finds a verified handle in the database for an entity.
   For publications, looks up by domain first, then by clean/normalized name.
   For journalists, prioritizes publication-specific handles, then falls back to any known handle for that person."
  ([db-path entity-type name] (get-verified-handle db-path entity-type name nil nil))
  ([db-path entity-type name publication] (get-verified-handle db-path entity-type name publication nil))
  ([db-path entity-type name publication domain]
   (let [clean-name (when (seq (str/trim (or name ""))) (str/lower-case (str/trim name)))
         norm-name (normalize-pub-name clean-name)
         clean-dom (clean-domain domain)]
     (cond
       (= entity-type "publication")
       (let [name-clause (when clean-name
                           (str "(lower(name) = " (sql-escape clean-name) " OR "
                                "lower(name) = " (sql-escape norm-name) " OR "
                                "lower(name) = " (sql-escape (str "the " norm-name)) ")"))
             sql (cond
                   (and clean-dom name-clause)
                   (str "SELECT * FROM verified_handles
                         WHERE entity_type = 'publication'
                           AND (domain = " (sql-escape clean-dom) " OR " name-clause ")
                         ORDER BY (domain = " (sql-escape clean-dom) ") DESC, (lower(name) = " (sql-escape clean-name) ") DESC, id DESC LIMIT 1;")
                   clean-dom
                   (str "SELECT * FROM verified_handles
                         WHERE entity_type = 'publication' AND domain = " (sql-escape clean-dom) "
                         ORDER BY id DESC LIMIT 1;")
                   name-clause
                   (str "SELECT * FROM verified_handles
                         WHERE entity_type = 'publication' AND " name-clause "
                         ORDER BY (lower(name) = " (sql-escape clean-name) ") DESC, id DESC LIMIT 1;")
                   :else nil)]
         (when sql (first (exec-raw! db-path sql))))

       (= entity-type "journalist")
       (when clean-name
         (let [sql (if (and publication (seq (str/trim publication)))
                     (str "SELECT * FROM verified_handles
                           WHERE entity_type = 'journalist'
                             AND lower(name) = " (sql-escape clean-name) "
                           ORDER BY (lower(ifnull(publication, '')) = " (sql-escape (str/lower-case (str/trim publication))) ") DESC, id DESC
                           LIMIT 1;")
                     (str "SELECT * FROM verified_handles
                           WHERE entity_type = 'journalist'
                             AND lower(name) = " (sql-escape clean-name) "
                           ORDER BY id DESC LIMIT 1;"))]
           (first (exec-raw! db-path sql))))

       :else nil))))

(defn save-verified-handle!
  "Saves or updates a verified handle in the database with strict deduplication.
   Publications are deduplicated by domain or normalized name.
   Journalists are deduplicated by normalized name and publication."
  [db-path {:keys [entity-type name publication domain twitter-handle linkedin-tag verified-by]}]
  (let [clean-name (when (seq (str/trim (or name ""))) (str/trim name))
        clean-pub (when (seq (str/trim (or publication ""))) (str/trim publication))
        clean-dom (clean-domain (or domain (when (= entity-type "publication") clean-pub)))
        v-by (or verified-by "user_confirmed")]
    (when (or clean-name clean-dom)
      (if (= entity-type "publication")
        (let [existing (get-verified-handle db-path "publication" clean-name nil clean-dom)]
          (if existing
            (let [sql (str "UPDATE verified_handles SET "
                           (when clean-name (str "name = " (sql-escape clean-name) ", "))
                           (when clean-dom (str "domain = " (sql-escape clean-dom) ", "))
                           (when (seq twitter-handle) (str "twitter_handle = " (sql-escape twitter-handle) ", "))
                           (when (seq linkedin-tag) (str "linkedin_tag = " (sql-escape linkedin-tag) ", "))
                           "verified_by = " (sql-escape v-by) ", "
                           "updated_at = CURRENT_TIMESTAMP "
                           "WHERE id = " (:id existing) ";")]
              (exec-raw! db-path sql)
              true)
            (let [sql (str "INSERT INTO verified_handles (entity_type, name, domain, publication, twitter_handle, linkedin_tag, verified_by, updated_at) "
                           "VALUES ('publication', "
                           (sql-escape (or clean-name clean-dom)) ", "
                           (sql-escape clean-dom) ", "
                           (sql-escape "") ", "
                           (sql-escape twitter-handle) ", "
                           (sql-escape linkedin-tag) ", "
                           (sql-escape v-by) ", CURRENT_TIMESTAMP);")]
              (exec-raw! db-path sql)
              true)))
        ;; Journalist
        (let [existing (get-verified-handle db-path "journalist" clean-name clean-pub)]
          (if existing
            (let [sql (str "UPDATE verified_handles SET "
                           "name = " (sql-escape clean-name) ", "
                           "publication = " (sql-escape (or clean-pub "")) ", "
                           (when (seq twitter-handle) (str "twitter_handle = " (sql-escape twitter-handle) ", "))
                           (when (seq linkedin-tag) (str "linkedin_tag = " (sql-escape linkedin-tag) ", "))
                           "verified_by = " (sql-escape v-by) ", "
                           "updated_at = CURRENT_TIMESTAMP "
                           "WHERE id = " (:id existing) ";")]
              (exec-raw! db-path sql)
              true)
            (let [sql (str "INSERT INTO verified_handles (entity_type, name, publication, domain, twitter_handle, linkedin_tag, verified_by, updated_at) "
                           "VALUES ('journalist', "
                           (sql-escape clean-name) ", "
                           (sql-escape (or clean-pub "")) ", "
                           "NULL, "
                           (sql-escape twitter-handle) ", "
                           (sql-escape linkedin-tag) ", "
                           (sql-escape v-by) ", CURRENT_TIMESTAMP);")]
              (exec-raw! db-path sql)
              true)))))))

(defn list-verified-handles
  "Lists verified handles for an entity type ('journalist' or 'publication')."
  [db-path entity-type]
  (let [sql (str "SELECT * FROM verified_handles
                  WHERE entity_type = " (sql-escape entity-type) "
                  ORDER BY updated_at DESC, name ASC;")
        rows (exec-raw! db-path sql)]
    (or rows [])))

(defn get-verified-handle-by-id
  [db-path id]
  (let [sql (str "SELECT * FROM verified_handles WHERE id = " (int id) " LIMIT 1;")
        res (exec-raw! db-path sql)]
    (first res)))

(defn delete-verified-handle!
  [db-path id]
  (let [sql (str "DELETE FROM verified_handles WHERE id = " (int id) ";")]
    (exec-raw! db-path sql)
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

(defn list-revisions
  "Lists all revisions for a promotion ordered by revision_num ASC."
  [db-path promotion-id]
  (when (and promotion-id (pos? (long promotion-id)))
    (let [sql (str "SELECT id, promotion_id, revision_num, trigger_type, created_at
                    FROM promotion_revisions
                    WHERE promotion_id = " (int promotion-id) "
                    ORDER BY revision_num ASC;")
          rows (exec-raw! db-path sql)]
      (or rows []))))

(defn get-next-revision-num
  [db-path promotion-id]
  (let [sql (str "SELECT ifnull(max(revision_num), 0) + 1 AS next_rev FROM promotion_revisions WHERE promotion_id = " (int promotion-id) ";")
        res (exec-raw! db-path sql)]
    (or (:next_rev (first res)) 1)))

(defn create-revision!
  "Appends a new revision snapshot for a promotion and updates active_revision_num on the promotion."
  [db-path promotion-id trigger-type content-json image-prompt image-path]
  (when (and promotion-id (pos? (long promotion-id)))
    (let [rev-num (get-next-revision-num db-path promotion-id)
          content-str (if (string? content-json) content-json (json/generate-string content-json))
          sql (str "
INSERT INTO promotion_revisions (
  promotion_id, revision_num, trigger_type, content_json, image_prompt, image_path
) VALUES (
  " (int promotion-id) ",
  " (int rev-num) ",
  " (sql-escape (or trigger-type "manual")) ",
  " (sql-escape content-str) ",
  " (sql-escape image-prompt) ",
  " (sql-escape image-path) "
);
UPDATE promotions SET
  content_json = " (sql-escape content-str) ",
  image_prompt = " (sql-escape image-prompt) ",
  image_path = " (sql-escape image-path) ",
  active_revision_num = " (int rev-num) ",
  created_at = CURRENT_TIMESTAMP
WHERE id = " (int promotion-id) ";
")]
      (exec-raw! db-path sql)
      rev-num)))

(defn set-active-revision!
  "Points the active_revision_num of a promotion to a given revision."
  [db-path promotion-id revision-num]
  (when (and promotion-id (pos? (long promotion-id)) revision-num)
    (let [sql (str "UPDATE promotions SET active_revision_num = " (int revision-num) " WHERE id = " (int promotion-id) ";")]
      (exec-raw! db-path sql)
      true)))

(defn get-revision
  "Retrieves a promotion populated with the snapshot from a specific revision_num."
  [db-path promotion-id revision-num]
  (when (and promotion-id (pos? (long promotion-id)))
    (let [sql (str "SELECT * FROM promotions WHERE id = " (int promotion-id) " LIMIT 1;")
          res (exec-raw! db-path sql)]
      (when-let [promo-raw (first res)]
        (let [promo (parse-promotion-record promo-raw)
              all-revs (list-revisions db-path promotion-id)
              target-rev-num (or revision-num (:active_revision_num promo) 1)
              rev-sql (str "SELECT * FROM promotion_revisions WHERE promotion_id = " (int promotion-id) " AND revision_num = " (int target-rev-num) " LIMIT 1;")
              rev-res (first (exec-raw! db-path rev-sql))]
          (if rev-res
            (let [parsed-rev (parse-promotion-record rev-res)]
              (assoc promo
                     :revision_num (:revision_num rev-res)
                     :trigger_type (:trigger_type rev-res)
                     :content_json (:content_json rev-res)
                     :content (:content parsed-rev)
                     :image_prompt (:image_prompt rev-res)
                     :image_path (:image_path rev-res)
                     :revisions all-revs
                     :active_revision_num (or (:active_revision_num promo) (:revision_num rev-res))))
            (assoc promo
                   :revision_num 1
                   :trigger_type "initial"
                   :revisions (or (seq all-revs) [{:revision_num 1 :trigger_type "initial" :created_at (:created_at promo)}])
                   :active_revision_num 1)))))))

(defn get-promotion
  "Retrieves a single promotion by ID, populated with its active revision snapshot."
  [db-path id]
  (when (and id (pos? (long id)))
    (get-revision db-path id nil)))

(defn save-promotion!
  "Inserts or updates a promotion record based on canonical URL deduplication, and records an immutable revision."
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
        (create-revision! db-path existing-id "all" content-str image-prompt (or image-path (:image_path existing)))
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
            res (exec-raw! db-path sql)
            new-id (:id (first res))]
        (create-revision! db-path new-id "initial" content-str image-prompt image-path)
        new-id))))

(defn list-promotions
  "Lists the most recent promotions."
  ([db-path] (list-promotions db-path 50))
  ([db-path limit]
   (let [sql (str "SELECT id, url, canonical_url, title, source_name, source_handle, source_linkedin, author_name, author_handle, author_linkedin,
                          substr(article_excerpt, 1, 150) AS excerpt_short,
                          image_prompt, image_path, created_at, active_revision_num
                   FROM promotions
                   ORDER BY id DESC LIMIT " (int limit) ";")
         rows (exec-raw! db-path sql)]
     (or rows []))))

(defn- unlink-image-path!
  "Deletes an image file from disk if it exists, checking absolute, relative, and static asset directory locations."
  [db-path path-str]
  (when (and path-str (not (str/blank? (str path-str))))
    (let [p (str path-str)
          filename (fs/file-name p)
          candidates [(fs/file p)
                      (fs/file (str/replace-first p #"^/" ""))
                      (fs/file "data/images" filename)
                      (when-let [parent (fs/parent db-path)]
                        (fs/file parent "images" filename))]]
      (doseq [c candidates
              :when (and c (fs/exists? c))]
        (fs/delete-if-exists c)))))

(defn delete-promotion!
  "Deletes a promotion by ID, unlinks associated disk image files, and cascades to revisions."
  [db-path id]
  (let [pid (int id)
        promo-rows (exec-raw! db-path (str "SELECT image_path FROM promotions WHERE id = " pid ";"))
        rev-rows (exec-raw! db-path (str "SELECT image_path FROM promotion_revisions WHERE promotion_id = " pid ";"))
        all-paths (->> (concat promo-rows rev-rows)
                       (map :image_path)
                       (remove str/blank?)
                       distinct)]
    (doseq [img-path all-paths]
      (unlink-image-path! db-path img-path))
    (let [sql (str "DELETE FROM promotion_revisions WHERE promotion_id = " pid ";\n"
                   "DELETE FROM promotions WHERE id = " pid ";")]
      (exec-raw! db-path sql)
      true)))

(defn update-promotion-content-json!
  "Appends a new revision snapshot for an updated content map."
  ([db-path id content-map] (update-promotion-content-json! db-path id "manual" content-map))
  ([db-path id trigger-type content-map]
   (when (and id (pos? (long id)))
     (let [promo (get-promotion db-path id)]
       (create-revision! db-path id trigger-type content-map (:image_prompt promo) (:image_path promo))))))

(defn update-promotion-image!
  "Appends a new revision snapshot for an updated image prompt and path."
  [db-path id image-prompt image-path]
  (when (and id (pos? (long id)))
    (let [promo (get-promotion db-path id)]
      (create-revision! db-path id "visual" (:content_json promo) image-prompt image-path))))

(defn dump-db!
  "Dumps selective application data (verified handles and promotions) to human-readable,
   Git-friendly EDN files in target-dir. Excludes transient scraped excerpts and duplicate draft revisions."
  ([db-path] (dump-db! db-path "data/seeds"))
  ([db-path target-dir]
   (when-not (fs/exists? (str db-path))
     (throw (ex-info (str "Database file does not exist: " db-path) {:db-path db-path})))
   (let [dir (fs/file (or target-dir "data/seeds"))
         handles-file (fs/file dir "verified_handles.edn")
         promos-file (fs/file dir "promotions.edn")]
     (fs/create-dirs dir)
     ;; 1. Dump verified_handles
     (let [handle-rows (exec-raw! db-path "SELECT entity_type, name, domain, publication, twitter_handle, linkedin_tag, verified_by FROM verified_handles ORDER BY entity_type ASC, publication ASC, name ASC;")
           pruned-handles (mapv (fn [row]
                                  (into (sorted-map)
                                        (remove (comp nil? val)
                                                {:entity-type (:entity_type row)
                                                 :name (:name row)
                                                 :domain (:domain row)
                                                 :publication (:publication row)
                                                 :twitter-handle (:twitter_handle row)
                                                 :linkedin-tag (:linkedin_tag row)
                                                 :verified-by (:verified_by row)})))
                                (or handle-rows []))]
       (with-open [w (io/writer handles-file)]
         (binding [*print-length* nil *print-level* nil]
           (pprint/pprint pruned-handles w))))
     ;; 2. Dump promotions (pruned: omit article_excerpt, image_path, parse content_json)
     (let [promo-rows (exec-raw! db-path "SELECT url, canonical_url, title, source_name, source_handle, source_linkedin, author_name, author_handle, author_linkedin, content_json, image_prompt, created_at, active_revision_num FROM promotions ORDER BY id ASC;")
           pruned-promos (mapv (fn [row]
                                 (let [content (try
                                                 (if-let [cj (:content_json row)]
                                                   (json/parse-string cj true)
                                                   {})
                                                 (catch Exception _ {}))]
                                   (into (sorted-map)
                                         (remove (comp nil? val)
                                                 {:canonical-url (:canonical_url row)
                                                  :url (:url row)
                                                  :title (:title row)
                                                  :source (into (sorted-map)
                                                                (remove (comp nil? val)
                                                                        {:name (:source_name row)
                                                                         :handle (:source_handle row)
                                                                         :linkedin (:source_linkedin row)}))
                                                  :author (into (sorted-map)
                                                                (remove (comp nil? val)
                                                                        {:name (:author_name row)
                                                                         :handle (:author_handle row)
                                                                         :linkedin (:author_linkedin row)}))
                                                  :created-at (:created_at row)
                                                  :image-prompt (:image_prompt row)
                                                  :content content}))))
                               (or promo-rows []))]
       (with-open [w (io/writer promos-file)]
         (binding [*print-length* nil *print-level* nil]
           (pprint/pprint pruned-promos w))))
     (str dir))))

(defn- restore-from-edn-data!
  [tmp-db source-path]
  (let [source-f (fs/file source-path)
        is-dir (fs/directory? source-f)
        handles-file (if is-dir
                       (fs/file source-f "verified_handles.edn")
                       (when (str/ends-with? (str source-path) "verified_handles.edn") source-f))
        promos-file (if is-dir
                      (fs/file source-f "promotions.edn")
                      (when (or (str/ends-with? (str source-path) "promotions.edn")
                                (and (not is-dir) (str/ends-with? (str source-path) ".edn")))
                        source-f))]
    (init-db! tmp-db)
    ;; Restore handles
    (when (and handles-file (fs/exists? handles-file) (pos? (fs/size handles-file)))
      (let [handles (edn/read-string (slurp handles-file))]
        (when (seq handles)
          (doseq [h handles]
            (save-verified-handle! tmp-db h)))))
    ;; Restore promotions
    (when (and promos-file (fs/exists? promos-file) (pos? (fs/size promos-file)))
      (let [promos (edn/read-string (slurp promos-file))]
        (when (seq promos)
          (doseq [p promos]
            (let [new-id (save-promotion! tmp-db
                           {:url (:url p)
                            :canonical-url (:canonical-url p)
                            :title (:title p)
                            :source-name (get-in p [:source :name])
                            :source-handle (get-in p [:source :handle])
                            :source-linkedin (get-in p [:source :linkedin])
                            :author-name (get-in p [:author :name])
                            :author-handle (get-in p [:author :handle])
                            :author-linkedin (get-in p [:author :linkedin])
                            :image-prompt (:image-prompt p)
                            :content-json (:content p)})]
              (when (and new-id (:created-at p))
                (exec-raw! tmp-db (str "UPDATE promotions SET created_at = "
                                       (sql-escape (:created-at p))
                                       " WHERE id = " (int new-id) ";"))))))))))

(defn restore-db!
  "Restores a SQLite database atomically from an EDN seed directory (or legacy SQL dump) with integrity verification."
  ([db-path] (restore-db! db-path "data/seeds"))
  ([db-path source-path]
   (when-not (and source-path (fs/exists? (str source-path)))
     (throw (ex-info (str "Backup/seed path does not exist: " source-path)
                     {:source source-path})))
   (let [source-f (fs/file source-path)
         is-dir (fs/directory? source-f)
         is-sql (and (not is-dir) (str/ends-with? (str source-path) ".sql"))
         handles-file (when is-dir (fs/file source-f "verified_handles.edn"))
         promos-file (when is-dir (fs/file source-f "promotions.edn"))]
     (when (and (not is-dir) (zero? (fs/size source-f)))
       (throw (ex-info (str "Backup file is empty: " source-path) {:source source-path})))
     (when (and is-dir
                (not (and handles-file (fs/exists? handles-file) (pos? (fs/size handles-file))))
                (not (and promos-file (fs/exists? promos-file) (pos? (fs/size promos-file)))))
       (throw (ex-info (str "No seed files found in directory: " source-path) {:source source-path})))
     (let [tmp-db (str db-path ".restore.tmp")]
       (fs/delete-if-exists tmp-db)
       (when-let [p (fs/parent tmp-db)]
         (fs/create-dirs p))
       (try
         (if is-sql
           (let [sql (slurp source-f)
                 res (sh {:in sql} "sqlite3" tmp-db)]
             (when-not (zero? (:exit res))
               (throw (ex-info (str "Failed to restore SQLite DB: " (:err res))
                               {:exit (:exit res) :source source-path}))))
           (restore-from-edn-data! tmp-db source-path))
         (let [integrity-res (exec-raw! tmp-db "PRAGMA integrity_check;")
               status (get (first integrity-res) :integrity_check)]
           (when-not (= "ok" status)
             (throw (ex-info (str "Database integrity check failed: " status)
                             {:integrity_check integrity-res :source source-path}))))
         (when (fs/exists? (str db-path))
           (let [parent-dir (or (fs/parent db-path) "data")
                 backups-dir (fs/path parent-dir "backups")
                 base-name (fs/file-name (fs/strip-ext db-path))
                 ts (str (System/currentTimeMillis))
                 ts-backup (str (fs/path backups-dir (str base-name "_" ts ".sqlite")))]
             (fs/create-dirs backups-dir)
             (fs/copy (str db-path) ts-backup {:replace-existing true})
             (fs/copy (str db-path) (str db-path ".bak") {:replace-existing true})))
         (fs/move tmp-db (str db-path) {:replace-existing true})
         (init-db! db-path)
         true
         (catch Exception e
           (fs/delete-if-exists tmp-db)
           (throw e)))))))

(defn dump-cli!
  [& args]
  (let [target (or (first args) "data/seeds")]
    (println "Exporting selective EDN seeds to" target "...")
    (dump-db! "data/social_promoter.sqlite" target)
    (println "✓ Selective EDN seeds successfully dumped to" target "(ready to be committed to Git).")))

(defn restore-cli!
  [& args]
  (let [source (or (first args) "data/seeds")]
    (println "Restoring SQLite database from" source "...")
    (restore-db! "data/social_promoter.sqlite" source)
    (println "✓ Database successfully restored from" source ".")))
