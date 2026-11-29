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

      (testing "Database dump and restore"
        (let [dump-file (str (fs/create-temp-file {:prefix "test-dump-" :suffix ".sql"}))
              restore-db-path (str (fs/create-temp-file {:prefix "test-restored-" :suffix ".sqlite"}))]
          (try
            ;; Dump active database containing promotions, revisions, and handles
            (is (= dump-file (db/dump-db! temp-db dump-file)))
            (is (fs/exists? dump-file))
            (is (pos? (fs/size dump-file)))
            (let [sql-dump (slurp dump-file)]
              (is (str/includes? sql-dump "promotions"))
              (is (str/includes? sql-dump "promotion_revisions"))
              (is (str/includes? sql-dump "verified_handles"))
              (is (str/includes? sql-dump "Trisha Mukherjee")))

            ;; Restore into fresh database
            (is (true? (db/restore-db! restore-db-path dump-file)))
            (is (fs/exists? restore-db-path))
            (let [restored-promo (db/get-promotion restore-db-path 1)
                  restored-revs (db/list-revisions restore-db-path 1)
                  restored-handle (db/get-verified-handle restore-db-path "journalist" "Trisha Mukherjee")]
              (is (some? restored-promo))
              (is (= 3 (count restored-revs)))
              (is (some? restored-handle))
              (is (= "@Trisha_M" (:twitter_handle restored-handle))))
            (finally
              (fs/delete-if-exists dump-file)
              (fs/delete-if-exists restore-db-path)
              (fs/delete-if-exists (str restore-db-path ".bak"))))))

      (testing "Delete promotion"
        (let [items (db/list-promotions temp-db)
              id (:id (first items))]
          (is (true? (db/delete-promotion! temp-db id)))
          (is (nil? (db/get-promotion temp-db id)))
          (is (empty? (db/list-promotions temp-db)))))

      (finally
        (fs/delete-if-exists temp-db)))))
