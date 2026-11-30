(ns social-promoter.core-test
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [hiccup.core :as h]
            [social-promoter.core :as core]
            [social-promoter.db :as db]
            [social-promoter.gemini :as gemini]
            [social-promoter.views :as views]))

(deftest test-get-params
  (testing "Parses query string and body params"
    (let [req {:query-string "a=1&b=hello"
               :body "c=world&d=foo%20bar"}
          params (core/get-params req)]
      (is (= "1" (:a params)))
      (is (= "hello" (:b params)))
      (is (= "world" (:c params)))
      (is (= "foo bar" (:d params))))))

(deftest test-routing
  (testing "GET / returns 200 with HTML dashboard and tabs"
    (let [test-db (str (fs/create-temp-file {:prefix "test-core-" :suffix ".sqlite"}))]
      (try
        (db/init-db! test-db)
        (with-redefs [core/default-db-path test-db]
          (let [resp (core/app {:request-method :get :uri "/"})]
            (is (= 200 (:status resp)))
            (is (str/includes? (:body resp) "Social News Promoter"))
            (is (str/includes? (:body resp) "Journalists"))
            (is (str/includes? (:body resp) "Publications"))
            (is (str/includes? (:body resp) "History"))))
        (finally
          (fs/delete-if-exists test-db)))))

  (testing "History tab and open-in-generator routing"
    (let [test-db (str (fs/create-temp-file {:prefix "test-hist-" :suffix ".sqlite"}))]
      (try
        (db/init-db! test-db)
        (with-redefs [core/default-db-path test-db]
          ;; 1. GET /tabs/history when empty
          (let [resp (core/app {:request-method :get :uri "/tabs/history"})]
            (is (= 200 (:status resp)))
            (is (str/includes? (:body resp) "Campaign History"))
            (is (str/includes? (:body resp) "No campaigns generated yet")))

          ;; 2. Save a promotion
          (let [promo-id (db/save-promotion! test-db {:url "https://example.com/ai-breakthrough"
                                                      :canonical-url "https://example.com/ai-breakthrough"
                                                      :title "AI Breakthrough Announced"
                                                      :source-name "TechDaily"
                                                      :source-handle "@techdaily"
                                                      :author-name "Jane Smith"
                                                      :author-handle "@janesmith"
                                                      :article-excerpt "Researchers announce huge leap."
                                                      :content-json {:linkedin {:comment_driver "Debate stance: AI is evolving fast."}
                                                                     :twitter {:single_tweet "Big AI news: @techdaily by @janesmith."}
                                                                     :first_comment "Source: https://example.com/ai-breakthrough"}})
                ;; 3. GET /tabs/history with items
                hist-resp (core/app {:request-method :get :uri "/tabs/history"})]
            (is (= 200 (:status hist-resp)))
            (is (str/includes? (:body hist-resp) "AI Breakthrough Announced"))
            (is (str/includes? (:body hist-resp) "TechDaily"))
            (is (str/includes? (:body hist-resp) "domain-pill"))
            (is (str/includes? (:body hist-resp) "example.com"))
            (is (str/includes? (:body hist-resp) "Open in Generator ➔"))

            ;; 4. GET /promotions/:id/open - restores campaign in Generator
            (let [open-resp (core/app {:request-method :get :uri (str "/promotions/" promo-id "/open")})]
              (is (= 200 (:status open-resp)))
              (is (str/includes? (:body open-resp) "AI Breakthrough Announced"))
              (is (str/includes? (:body open-resp) "Debate stance: AI is evolving fast."))
              (is (str/includes? (:body open-resp) "Jane Smith"))
              (is (str/includes? (:body open-resp) "platform-filter-bar"))
              (is (str/includes? (:body open-resp) "form-accordion"))
              (is (str/includes? (:body open-resp) "Copy LinkedIn Bundle")))

            ;; 5. DELETE /promotions/:id
            (let [del-resp (core/app {:request-method :delete :uri (str "/promotions/" promo-id)})]
              (is (= 200 (:status del-resp)))
              (is (nil? (db/get-promotion test-db promo-id))))))
        (finally
          (fs/delete-if-exists test-db)))))

  (testing "Channel-specific regeneration routes and revision tracking"
    (let [test-db (str (fs/create-temp-file {:prefix "test-regen-" :suffix ".sqlite"}))]
      (try
        (db/init-db! test-db)
        (with-redefs [core/default-db-path test-db
                      gemini/generate-channel-content! (fn [_ channel _]
                                                         (case channel
                                                           :linkedin {:linkedin {:comment_driver "New regenerated stance."}
                                                                      :first_comment "Source: https://example.com/regen"}
                                                           :twitter {:twitter {:single "Regenerated tweet under 140 chars."
                                                                               :thread ["T1" "T2" "T3"]}}
                                                           :whatsapp {:whatsapp_status "Regenerated WhatsApp status."}
                                                           :visual {:image_prompt "Regenerated image prompt."}))]
          (let [promo-id (db/save-promotion! test-db {:url "https://example.com/regen"
                                                      :title "Original Title"
                                                      :source-name "RegenPub"
                                                      :author-name "RegenAuthor"
                                                      :content-json {:linkedin {:comment_driver "Old stance"}}})]
            ;; 1. Regenerate LinkedIn
            (let [resp (core/app {:request-method :post
                                  :uri "/regenerate/linkedin"
                                  :body (str "id=" promo-id)})]
              (is (= 200 (:status resp)))
              (is (str/includes? (:body resp) "linkedin-section"))
              (is (str/includes? (:body resp) "New regenerated stance.")))

            ;; 2. Regenerate Twitter
            (let [resp (core/app {:request-method :post
                                  :uri "/regenerate/twitter"
                                  :body (str "id=" promo-id)})]
              (is (= 200 (:status resp)))
              (is (str/includes? (:body resp) "twitter-section"))
              (is (str/includes? (:body resp) "Regenerated tweet under 140 chars.")))

            ;; 3. Regenerate WhatsApp
            (let [resp (core/app {:request-method :post
                                  :uri "/regenerate/whatsapp"
                                  :body (str "id=" promo-id)})]
              (is (= 200 (:status resp)))
              (is (str/includes? (:body resp) "whatsapp-section"))
              (is (str/includes? (:body resp) "Regenerated WhatsApp status.")))

            ;; 4. Verify DB has created revisions
            (let [revs (db/list-revisions test-db promo-id)]
              (is (= 4 (count revs))))

            ;; 5. Time travel to Rev 1 (Original snapshot)
            (let [rev1-resp (core/app {:request-method :get
                                       :uri (str "/promotions/" promo-id "/revisions/1")})]
              (is (= 200 (:status rev1-resp)))
              (is (str/includes? (:body rev1-resp) "Old stance"))
              (is (str/includes? (:body rev1-resp) "revision-stepper-bar"))
              (is (str/includes? (:body rev1-resp) "Viewing Historical Snapshot"))
              (is (str/includes? (:body rev1-resp) "Restore as Current")))

            ;; 6. Restore Rev 1 as active
            (let [restore-resp (core/app {:request-method :post
                                          :uri (str "/promotions/" promo-id "/revisions/1/restore")})]
              (is (= 200 (:status restore-resp)))
              (is (str/includes? (:body restore-resp) "Old stance"))
              (let [active (db/get-promotion test-db promo-id)]
                (is (= "Old stance" (get-in active [:content :linkedin :comment_driver])))))))
        (finally
          (fs/delete-if-exists test-db)))))

  (testing "Directory tabs and CRUD routing"
    (let [test-db (str (fs/create-temp-file {:prefix "test-dir-" :suffix ".sqlite"}))]
      (try
        (db/init-db! test-db)
        (with-redefs [core/default-db-path test-db]
          ;; 1. GET /directory/journalists
          (let [resp (core/app {:request-method :get :uri "/directory/journalists"})]
            (is (= 200 (:status resp)))
            (is (str/includes? (:body resp) "Journalists Directory")))

          ;; 2. GET /directory/publications
          (let [resp (core/app {:request-method :get :uri "/directory/publications"})]
            (is (= 200 (:status resp)))
            (is (str/includes? (:body resp) "Publications Directory")))

          ;; 3. POST /directory/handles (Add journalist)
          (let [resp (core/app {:request-method :post
                                :uri "/directory/handles"
                                :body "entity-type=journalist&name=John+Doe&publication=Wired&twitter-handle=%40johndoe&linkedin-tag=john-doe"})]
            (is (= 200 (:status resp)))
            (is (str/includes? (:body resp) "John Doe"))
            (is (str/includes? (:body resp) "@johndoe")))

          ;; 4. Check DB and edit row
          (let [saved (db/get-verified-handle test-db "journalist" "John Doe")
                id (:id saved)
                edit-resp (core/app {:request-method :get :uri (str "/directory/handles/" id "/edit")})]
            (is (= 200 (:status edit-resp)))
            (is (str/includes? (:body edit-resp) "Save"))

            ;; 5. DELETE handle
            (let [del-resp (core/app {:request-method :delete :uri (str "/directory/handles/" id)})]
              (is (= 200 (:status del-resp)))
              (is (nil? (db/get-verified-handle test-db "journalist" "John Doe"))))))
        (finally
          (fs/delete-if-exists test-db)))))

  (testing "GET static CSS returns 200"
    (let [resp (core/app {:request-method :get :uri "/css/app.css"})]
      (is (= 200 (:status resp)))
      (is (str/includes? (:body resp) "--bg-primary"))))

  (testing "GET static CSS returns 200 for modular stylesheets"
    (doseq [css ["base.css" "forms.css" "previews.css"]]
      (let [resp (core/app {:request-method :get :uri (str "/css/" css)})]
        (is (= 200 (:status resp)) (str "Expected 200 for " css))
        (is (= "text/css" (get-in resp [:headers "Content-Type"]))))))

  (testing "GET static JS returns 200"
    (let [resp (core/app {:request-method :get :uri "/js/app.js"})]
      (is (= 200 (:status resp)))
      (is (str/includes? (:body resp) "copyTextFrom")))))

(deftest test-progressive-article-form
  (testing "Empty form displays zero-state prompt and declutters empty inputs"
    (let [html-empty (h/html (views/article-form-component {}))]
      (is (str/includes? html-empty "zero-state-banner"))
      (is (str/includes? html-empty "Ready to Forge Campaign"))
      (is (not (str/includes? html-empty "metadata-summary-card")))))

  (testing "Loaded form displays metadata summary card and collapsible editor"
    (let [html-loaded (h/html (views/article-form-component
                               {:title "Sample News"
                                :url "https://example.com/news"
                                :source-name "Tech Daily"
                                :author-name "Jane Doe"}))]
      (is (str/includes? html-loaded "metadata-summary-card"))
      (is (str/includes? html-loaded "Sample News"))
      (is (str/includes? html-loaded "Tech Daily"))
      (is (str/includes? html-loaded "Jane Doe"))
      (is (str/includes? html-loaded "metadata-editor-drawer"))
      (is (str/includes? html-loaded "input-title")))))

(deftest test-table-search-inputs
  (testing "History view includes client-side search input"
    (let [html (h/html (views/history-view {:items []}))]
      (is (str/includes? html "table-search-box"))
      (is (str/includes? html "filterTableRows"))
      (is (str/includes? html "history-table-body"))))

  (testing "Directory view includes client-side search input"
    (let [html (h/html (views/directory-view {:entity-type "journalist" :items []}))]
      (is (str/includes? html "table-search-box"))
      (is (str/includes? html "filterTableRows"))
      (is (str/includes? html "directory-table-body")))))
