(ns social-promoter.db-test
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.db :as db]))

(deftest test-db-crud-and-deduplication
  (let [temp-db (str (fs/create-temp-file {:prefix "test-db-" :suffix ".sqlite"}))]
    (try
      (testing "Database initialization"
        (is (true? (db/init-db! temp-db))))

      (testing "Insert and retrieve promotion"
        (let [record {:url "https://example.com/ai-breakthrough?utm_source=twitter"
                      :canonical-url "https://example.com/ai-breakthrough"
                      :title "AI Breakthrough Announced"
                      :source-name "Tech Chronicle"
                      :source-handle "@techchronicle"
                      :source-linkedin "tech-chronicle"
                      :author-name "Jane Doe"
                      :author-handle "@janedoe"
                      :author-linkedin "jane-doe"
                      :article-excerpt "A massive new advancement in reasoning models..."
                      :content-json {:linkedin {:comment_driver "Check this out..."}
                                     :twitter {:single "Big AI news..."}
                                     :first_comment "Source: https://example.com"}
                      :image-prompt "Futuristic neural network glowing"
                      :image-path "/images/gen1.png"}
              id (db/save-promotion! temp-db record)]
          (is (pos? id))
          (let [fetched (db/get-promotion temp-db id)]
            (is (= "AI Breakthrough Announced" (:title fetched)))
            (is (= "https://example.com/ai-breakthrough" (:canonical_url fetched)))
            (is (= "tech-chronicle" (:source_linkedin fetched)))
            (is (= "jane-doe" (:author_linkedin fetched)))
            (is (= "Check this out..." (get-in fetched [:content :linkedin :comment_driver]))))))

      (testing "Deduplication: saving same canonical-url updates instead of creating duplicate"
        (let [updated-record {:url "https://example.com/ai-breakthrough?utm_source=newsletter"
                              :canonical-url "https://example.com/ai-breakthrough"
                              :title "AI Breakthrough Announced (Updated)"
                              :source-name "Tech Chronicle"
                              :source-handle "@techchronicle"
                              :source-linkedin "tech-chronicle"
                              :author-name "Jane Doe"
                              :author-handle "@janedoe"
                              :author-linkedin "jane-doe"
                              :article-excerpt "A massive new advancement in reasoning models..."
                              :content-json {:linkedin {:comment_driver "Updated post..."}}
                              :image-prompt "Updated prompt"
                              :image-path "/images/gen1.png"}
              returned-id (db/save-promotion! temp-db updated-record)
              all-items (db/list-promotions temp-db)]
          (is (= 1 (count all-items)))
          (is (= 1 returned-id))
          (let [fetched (db/get-promotion temp-db 1)]
            (is (= "AI Breakthrough Announced (Updated)" (:title fetched)))
            (is (= "Updated post..." (get-in fetched [:content :linkedin :comment_driver]))))))

      (testing "Immutable revision history tracking"
        (let [revs (db/list-revisions temp-db 1)]
          (is (= 2 (count revs)))
          (is (= 1 (:revision_num (first revs))))
          (is (= 2 (:revision_num (second revs)))))
        ;; Add revision 3 via channel update
        (let [new-content {:linkedin {:comment_driver "Rev 3 Stance"}
                           :twitter {:single "Rev 3 tweet"}}
              rev-num (db/update-promotion-content-json! temp-db 1 "twitter" new-content)]
          (is (= 3 rev-num))
          (let [all-revs (db/list-revisions temp-db 1)]
            (is (= 3 (count all-revs)))
            (is (= "twitter" (:trigger_type (last all-revs)))))
          ;; Fetch revision 1 snapshot specifically
          (let [rev1 (db/get-revision temp-db 1 1)]
            (is (= 1 (:revision_num rev1)))
            (is (= "Check this out..." (get-in rev1 [:content :linkedin :comment_driver]))))
          ;; Fetch revision 3 snapshot specifically
          (let [rev3 (db/get-revision temp-db 1 3)]
            (is (= 3 (:revision_num rev3)))
            (is (= "Rev 3 Stance" (get-in rev3 [:content :linkedin :comment_driver]))))
          ;; Switch active revision to 1
          (db/set-active-revision! temp-db 1 1)
          (let [active (db/get-promotion temp-db 1)]
            (is (= 1 (:active_revision_num active)))
            (is (= "Check this out..." (get-in active [:content :linkedin :comment_driver]))))))

      (testing "Verified handles directory saving and retrieval"
        (is (true? (db/save-verified-handle! temp-db
                                             {:entity-type "journalist"
                                              :name "Trisha Mukherjee"
                                              :publication "The Indian Express"
                                              :twitter-handle "@Trisha_Mukherjee"
                                              :linkedin-tag "Trisha Mukherjee"
                                              :verified-by "ai"})))
        (let [h (db/get-verified-handle temp-db "journalist" "Trisha Mukherjee" "The Indian Express")]
          (is (some? h))
          (is (= "@Trisha_Mukherjee" (:twitter_handle h)))
          (is (= "Trisha Mukherjee" (:linkedin_tag h)))
          (is (= "ai" (:verified_by h))))
        ;; Updating with user_confirmed
        (is (true? (db/save-verified-handle! temp-db
                                             {:entity-type "journalist"
                                              :name "Trisha Mukherjee"
                                              :publication "The Indian Express"
                                              :twitter-handle "@Trisha_M"
                                              :linkedin-tag "Trisha Mukherjee"
                                              :verified-by "user_confirmed"})))
        (let [h (db/get-verified-handle temp-db "journalist" "Trisha Mukherjee")]
          (is (= "@Trisha_M" (:twitter_handle h)))
          (is (= "user_confirmed" (:verified_by h))))
        ;; Multi-publication resolution: author writes for another publication
        (let [h-other (db/get-verified-handle temp-db "journalist" "Trisha Mukherjee" "The Hindu")]
          (is (some? h-other))
          (is (= "@Trisha_M" (:twitter_handle h-other)))))

      (testing "Publication deduplication by domain and name"
        ;; Clean domain normalization
        (is (= "indianexpress.com" (db/clean-domain "https://www.indianexpress.com/article/123")))
        (is (= "indianexpress.com" (db/clean-domain "indianexpress.com")))
        (is (= "thehindu.com" (db/clean-domain "http://thehindu.com/news/")))

        ;; First save of publication
        (is (true? (db/save-verified-handle! temp-db
                                             {:entity-type "publication"
                                              :name "The Indian Express"
                                              :domain "indianexpress.com"
                                              :twitter-handle "@indianexpress"
                                              :linkedin-tag "The Indian Express"})))
        ;; Second save with different casing / title variation but same domain
        (is (true? (db/save-verified-handle! temp-db
                                             {:entity-type "publication"
                                              :name "Indian Express"
                                              :domain "https://www.indianexpress.com"
                                              :twitter-handle "@indianexpress"
                                              :linkedin-tag "The Indian Express"})))
        ;; Third save with name variation
        (is (true? (db/save-verified-handle! temp-db
                                             {:entity-type "publication"
                                              :name "The Indian Express"
                                              :twitter-handle "@indianexpress"})))
        ;; Assert only 1 publication entry exists in total
        (let [pubs (db/list-verified-handles temp-db "publication")]
          (is (= 1 (count pubs)))
          (let [pub (first pubs)]
            (is (= "indianexpress.com" (:domain pub)))
            (is (= "@indianexpress" (:twitter_handle pub)))))

        ;; Lookup by domain
        (let [by-dom (db/get-verified-handle temp-db "publication" nil nil "indianexpress.com")]
          (is (some? by-dom))
          (is (= "@indianexpress" (:twitter_handle by-dom))))

        ;; Lookup by name
        (let [by-name (db/get-verified-handle temp-db "publication" "The Indian Express")]
          (is (some? by-name))
          (is (= "indianexpress.com" (:domain by-name)))))

      (testing "Database dump and restore via EDN seeds"
        (let [dump-dir (str (fs/create-temp-dir {:prefix "test-seeds-"}))
              restore-db-path (str (fs/create-temp-file {:prefix "test-restored-" :suffix ".sqlite"}))]
          (try
            ;; Dump active database containing promotions and handles to EDN seeds
            (is (= dump-dir (db/dump-db! temp-db dump-dir)))
            (let [handles-f (fs/file dump-dir "verified_handles.edn")
                  promos-f (fs/file dump-dir "promotions.edn")]
              (is (fs/exists? handles-f))
              (is (fs/exists? promos-f))
              (is (pos? (fs/size handles-f)))
              (is (pos? (fs/size promos-f)))
              (let [promos-edn (slurp promos-f)
                    handles-edn (slurp handles-f)]
                ;; Verify selective pruning: article_excerpt and image_path are omitted
                (is (not (str/includes? promos-edn ":article-excerpt")))
                (is (not (str/includes? promos-edn ":image-path")))
                (is (str/includes? handles-edn "Trisha Mukherjee"))
                (is (str/includes? promos-edn "AI Breakthrough Announced"))))

            ;; Restore into fresh database from EDN seeds
            (is (true? (db/restore-db! restore-db-path dump-dir)))
            (is (fs/exists? restore-db-path))
            (let [restored-promo (db/get-promotion restore-db-path 1)
                  restored-revs (db/list-revisions restore-db-path 1)
                  restored-handle (db/get-verified-handle restore-db-path "journalist" "Trisha Mukherjee")]
              (is (some? restored-promo))
              (is (pos? (count restored-revs)))
              (is (some? restored-handle))
              (is (= "@Trisha_M" (:twitter_handle restored-handle))))

            ;; Restore over existing database verifies backup creation
            (is (true? (db/restore-db! restore-db-path dump-dir)))
            (is (fs/exists? (str restore-db-path ".bak")))
            (let [parent-dir (or (fs/parent restore-db-path) "data")
                  backups-dir (fs/path parent-dir "backups")
                  backup-files (when (fs/exists? backups-dir) (fs/list-dir backups-dir))]
              (is (seq backup-files) "Timestamped backup file must be created on restore over existing DB"))
            (finally
              (fs/delete-tree dump-dir)
              (fs/delete-if-exists restore-db-path)
              (fs/delete-if-exists (str restore-db-path ".bak"))
              (let [parent-dir (or (fs/parent restore-db-path) "data")
                    backups-dir (fs/path parent-dir "backups")]
                (when (fs/exists? backups-dir)
                  (fs/delete-tree backups-dir)))))))

      (testing "Delete promotion"
        (let [items (db/list-promotions temp-db)
              id (:id (first items))]
          (is (true? (db/delete-promotion! temp-db id)))
          (is (nil? (db/get-promotion temp-db id)))
          (is (empty? (db/list-promotions temp-db)))))

      (finally
        (fs/delete-if-exists temp-db)))))

(deftest test-atomic-restore-protection
  (let [temp-db (str (fs/create-temp-file {:prefix "test-atomic-restore-" :suffix ".sqlite"}))
        corrupt-sql (str (fs/create-temp-file {:prefix "test-corrupt-" :suffix ".sql"}))
        empty-sql (str (fs/create-temp-file {:prefix "test-empty-" :suffix ".sql"}))
        corrupt-edn-dir (str (fs/create-temp-dir {:prefix "test-corrupt-seeds-"}))
        empty-edn-dir (str (fs/create-temp-dir {:prefix "test-empty-seeds-"}))]
    (try
      (db/init-db! temp-db)
      (let [promo-id (db/save-promotion! temp-db {:url "https://example.com/keep-safe"
                                                  :canonical-url "https://example.com/keep-safe"
                                                  :title "Keep Safe Article"
                                                  :content-json {:headline "Safe"}})]
        (is (pos? promo-id))
        ;; Prepare corrupt SQL dump and corrupt EDN seed
        (spit corrupt-sql "INSERT INTO non_existent_table VALUES (1, 'bad syntax';;;")
        (spit (fs/file corrupt-edn-dir "promotions.edn") "{:unclosed :map")

        ;; Attempting restore from empty SQL file or empty seed directory must fail with exception
        (is (thrown? Exception (db/restore-db! temp-db empty-sql)))
        (is (thrown? Exception (db/restore-db! temp-db empty-edn-dir)))
        (is (some? (db/get-promotion temp-db promo-id)) "Original record must remain intact after empty restore failure")

        ;; Attempting restore from corrupt SQL or corrupt EDN must fail with exception
        (is (thrown? Exception (db/restore-db! temp-db corrupt-sql)))
        (is (thrown? Exception (db/restore-db! temp-db corrupt-edn-dir)))
        (is (fs/exists? temp-db) "Database file must still exist after failed restore")
        (is (= "Keep Safe Article" (:title (db/get-promotion temp-db promo-id)))
            "Original database contents must remain untouched after failed restore")
        (is (not (fs/exists? (str temp-db ".restore.tmp")))
            "Temporary restore database must be cleaned up on failure"))
      (finally
        (fs/delete-if-exists temp-db)
        (fs/delete-if-exists (str temp-db ".bak"))
        (fs/delete-if-exists (str temp-db ".restore.tmp"))
        (fs/delete-if-exists corrupt-sql)
        (fs/delete-if-exists empty-sql)
        (fs/delete-tree corrupt-edn-dir)
        (fs/delete-tree empty-edn-dir)))))

(deftest test-delete-promotion-cascades-and-unlinks-images
  (let [temp-db (str (fs/create-temp-file {:prefix "test-delete-" :suffix ".sqlite"}))
        img-file-1 (str (fs/create-temp-file {:prefix "test-img1-" :suffix ".jpg"}))
        img-file-2 (str (fs/create-temp-file {:prefix "test-img2-" :suffix ".jpg"}))]
    (try
      (db/init-db! temp-db)
      (spit img-file-1 "fake image data 1")
      (spit img-file-2 "fake image data 2")
      (is (fs/exists? img-file-1))
      (is (fs/exists? img-file-2))

      (let [promo-id (db/save-promotion! temp-db {:url "https://example.com/delete-target"
                                                  :canonical-url "https://example.com/delete-target"
                                                  :title "Target to delete"
                                                  :content-json {:text "hello"}
                                                  :image-path img-file-1})]
        (is (pos? promo-id))
        ;; Add a revision with the second image
        (db/update-promotion-image! temp-db promo-id "Updated prompt" img-file-2)
        (is (= 2 (count (db/list-revisions temp-db promo-id))))

        ;; Delete promotion
        (is (true? (db/delete-promotion! temp-db promo-id)))

        ;; Promotion must be deleted
        (is (nil? (db/get-promotion temp-db promo-id)))

        ;; All revisions must be cascade deleted (0 orphaned revisions)
        (let [revs (db/exec-raw! temp-db (str "SELECT * FROM promotion_revisions WHERE promotion_id = " promo-id ";"))]
          (is (empty? revs) "Promotion revisions must be cascade-deleted"))

        ;; Disk image files must be unlinked
        (is (not (fs/exists? img-file-1)) "Primary image file must be deleted from disk")
        (is (not (fs/exists? img-file-2)) "Revision image file must be deleted from disk"))
      (finally
        (fs/delete-if-exists temp-db)
        (fs/delete-if-exists (str temp-db ".bak"))
        (fs/delete-if-exists img-file-1)
        (fs/delete-if-exists img-file-2)))))

(deftest test-init-db-is-non-destructive
  (let [temp-db (str (fs/create-temp-file {:prefix "test-init-nondestructive-" :suffix ".sqlite"}))]
    (try
      ;; Set up legacy schema before unique constraints were added
      (db/exec-raw! temp-db "
CREATE TABLE verified_handles (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity_type TEXT NOT NULL,
  name TEXT NOT NULL,
  domain TEXT,
  publication TEXT,
  twitter_handle TEXT,
  linkedin_tag TEXT,
  verified_by TEXT,
  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);")
      ;; Insert two historical publication records with same name but different verification status
      (db/exec-raw! temp-db "INSERT INTO verified_handles (id, entity_type, name, domain, publication, twitter_handle, linkedin_tag, verified_by) VALUES (10, 'publication', 'The Wire', '', '', '@thewire_first', 'The Wire', 'user_confirmed');")
      (db/exec-raw! temp-db "INSERT INTO verified_handles (id, entity_type, name, domain, publication, twitter_handle, linkedin_tag, verified_by) VALUES (20, 'publication', 'The Wire', '', '', '@thewire_second', 'The Wire', 'ai');")
      (let [before-count (count (db/exec-raw! temp-db "SELECT * FROM verified_handles;"))]
        (is (= 2 before-count))
        ;; Running init-db! must NOT run destructive bulk DELETE on startup
        (db/init-db! temp-db)
        (let [after-rows (db/exec-raw! temp-db "SELECT * FROM verified_handles ORDER BY id ASC;")]
          (is (= 2 (count after-rows)) "init-db! must not delete records from verified_handles")
          (is (= 10 (:id (first after-rows))) "Existing record ID 10 must not be deleted by init-db!")))
      (finally
        (fs/delete-if-exists temp-db)
        (fs/delete-if-exists (str temp-db ".bak"))))))



