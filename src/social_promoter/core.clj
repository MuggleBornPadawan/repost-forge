(ns social-promoter.core
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [hiccup.core :as h]
            [org.httpkit.server :as server]
            [social-promoter.db :as db]
            [social-promoter.gemini :as gemini]
            [social-promoter.scraper :as scraper]
            [social-promoter.views :as views]))

(def default-db-path "data/social_promoter.sqlite")
(def images-dir "data/images")

;; Ensure DB and image dir exist on load
(try (db/init-db! default-db-path) (catch Exception _ nil))
(fs/create-dirs images-dir)

(defn parse-query-string
  [s]
  (into {}
        (for [pair (str/split (or s "") #"&")
              :when (seq pair)
              :let [[k v] (str/split pair #"=" 2)]]
          [(keyword (java.net.URLDecoder/decode k "UTF-8"))
           (if v (java.net.URLDecoder/decode v "UTF-8") "")])))

(defn get-params
  [req]
  (let [query-params (when-let [q (:query-string req)]
                       (parse-query-string q))
        body-str (when-let [b (:body req)]
                   (if (instance? java.io.InputStream b)
                     (slurp b)
                     (str b)))
        form-params (when (seq body-str)
                      (parse-query-string body-str))]
    (merge query-params form-params)))

(defn response
  ([body] (response 200 body "text/html; charset=utf-8"))
  ([status body] (response status body "text/html; charset=utf-8"))
  ([status body content-type]
   {:status status
    :headers {"Content-Type" content-type}
    :body body}))

(defn not-found-response []
  (response 404 "<div class='alert alert-error'>Resource not found</div>"))

(defn enhance-with-verified-handles
  [api-key parsed]
  (let [source-name (:source-name parsed)
        source-domain (:source-domain parsed)
        author-name (:author-name parsed)
        ;; 1. Publication handle check (by domain first, then name)
        db-pub (db/get-verified-handle default-db-path "publication" source-name nil source-domain)
        pub-info (if db-pub
                   {:source-handle (or (:twitter_handle db-pub) (:source-handle parsed))
                    :source-linkedin (or (:linkedin_tag db-pub) (:source-linkedin parsed))
                    :source-verified-by "saved"}
                   {:source-handle (:source-handle parsed)
                    :source-linkedin (:source-linkedin parsed)
                    :source-verified-by (or (:source-verified-by parsed) "metadata")})
        ;; 2. Journalist handle check
        db-author (db/get-verified-handle default-db-path "journalist" author-name source-name)
        author-info (cond
                      db-author
                      {:author-handle (or (:twitter_handle db-author) (:author-handle parsed))
                       :author-linkedin (or (:linkedin_tag db-author) (:author-linkedin parsed))
                       :author-verified-by "saved"}

                      (= (:author-verified-by parsed) "metadata")
                      {:author-handle (:author-handle parsed)
                       :author-linkedin (:author-linkedin parsed)
                       :author-verified-by "metadata"}

                      :else
                      (if-let [ai-handles (gemini/lookup-social-handles! api-key {:author-name author-name :source-name source-name})]
                        {:author-handle (or (:twitter ai-handles) (:author-handle parsed))
                         :author-linkedin (or (:linkedin ai-handles) (:author-linkedin parsed))
                         :author-verified-by (if (:twitter ai-handles) "ai" "inferred")}
                        {:author-handle (:author-handle parsed)
                         :author-linkedin (:author-linkedin parsed)
                         :author-verified-by "inferred"}))]
    (merge parsed pub-info author-info)))

(defn handle-fetch-article
  [req]
  (let [params (get-params req)
        url (str/trim (or (:url params) ""))
        api-key (not-empty (:api-key params))
        parsed (if (seq url)
                 (let [raw-parsed (scraper/fetch-and-parse url)]
                   (if (:error raw-parsed)
                     raw-parsed
                     (enhance-with-verified-handles api-key raw-parsed)))
                 {:error "Please provide a valid article URL."})]
    (response (h/html (views/article-form-component parsed)))))

(defn handle-generate
  [req]
  (let [params (get-params req)
        raw-url (str/trim (or (:url params) ""))
        canon-url (or (not-empty (:canonical-url params)) (scraper/normalize-url raw-url))
        article-data {:url raw-url
                      :canonical-url canon-url
                      :title (str/trim (or (:title params) "Untitled News Article"))
                      :source-name (str/trim (or (:source-name params) "Source"))
                      :source-handle (str/trim (or (:source-handle params) ""))
                      :source-linkedin (str/trim (or (:source-linkedin params) ""))
                      :author-name (str/trim (or (:author-name params) "Staff Reporter"))
                      :author-handle (str/trim (or (:author-handle params) ""))
                      :author-linkedin (str/trim (or (:author-linkedin params) ""))
                      :text (str/trim (or (:text params) ""))}
        api-key (not-empty (:api-key params))]
    (try
      ;; Save user-approved handles to persistent directory
      (when (seq (:source-name article-data))
        (let [domain (or (scraper/extract-domain (:canonical-url article-data))
                         (scraper/extract-domain (:url article-data)))]
          (db/save-verified-handle! default-db-path
                                    {:entity-type "publication"
                                     :name (:source-name article-data)
                                     :domain domain
                                     :twitter-handle (:source-handle article-data)
                                     :linkedin-tag (:source-linkedin article-data)
                                     :verified-by "user_confirmed"})))
      (when (seq (:author-name article-data))
        (db/save-verified-handle! default-db-path
                                  {:entity-type "journalist"
                                   :name (:author-name article-data)
                                   :publication (:source-name article-data)
                                   :twitter-handle (:author-handle article-data)
                                   :linkedin-tag (:author-linkedin article-data)
                                   :verified-by "user_confirmed"}))

      (let [content (gemini/generate-social-content! api-key article-data)
            prompt (:image_prompt content)
            img-path (gemini/generate-image! api-key prompt images-dir)
            promo-record (assoc article-data
                                :content-json content
                                :image-prompt prompt
                                :image-path img-path)
            new-id (db/save-promotion! default-db-path promo-record)
            saved-record (db/get-promotion default-db-path new-id)
            full-record (merge promo-record
                               saved-record
                               {:id new-id
                                :content content
                                :source_name (:source-name article-data)
                                :source_handle (:source-handle article-data)
                                :source_linkedin (:source-linkedin article-data)
                                :author_name (:author-name article-data)
                                :author_handle (:author-handle article-data)
                                :author_linkedin (:author-linkedin article-data)})
            all-history (db/list-promotions default-db-path)]
        ;; Render results + out-of-band swap for history sidebar
        (response
         (h/html
          [:div
           (views/promotion-results-component full-record)
           [:div#history-list-wrapper {:hx-swap-oob "innerHTML"}
            (views/history-list-component all-history)]])))
      (catch Exception e
        (response 500
                  (h/html
                   [:div.alert.alert-error
                    [:h4 "Generation Error"]
                    [:p (.getMessage e)]
                    [:p.subtext "Tip: Ensure GEMINI_API_KEY is available via pass or entered in the header override box."]]))))))

(defn handle-regenerate-channel
  [channel req]
  (let [params (get-params req)
        id (some-> (:id params) parse-long)
        existing (when id (db/get-promotion default-db-path id))
        raw-url (str/trim (or (:url params) (:url existing) ""))
        canon-url (or (not-empty (:canonical-url params)) (:canonical_url existing) (scraper/normalize-url raw-url))
        article-data {:url raw-url
                      :canonical-url canon-url
                      :title (str/trim (or (:title params) (:title existing) "Untitled News Article"))
                      :source-name (str/trim (or (:source-name params) (:source_name existing) "Source"))
                      :source-handle (str/trim (or (:source-handle params) (:source_handle existing) ""))
                      :source-linkedin (str/trim (or (:source-linkedin params) (:source_linkedin existing) ""))
                      :author-name (str/trim (or (:author-name params) (:author_name existing) "Staff Reporter"))
                      :author-handle (str/trim (or (:author-handle params) (:author_handle existing) ""))
                      :author-linkedin (str/trim (or (:author-linkedin params) (:author_linkedin existing) ""))
                      :text (str/trim (or (:text params) (:article_excerpt existing) ""))}
        api-key (not-empty (:api-key params))]
    (try
      (if (= channel :visual)
        (let [content (gemini/generate-channel-content! api-key :visual article-data)
              prompt (:image_prompt content)
              img-path (gemini/generate-image! api-key prompt images-dir)]
          (when id
            (db/update-promotion-image! default-db-path id prompt img-path))
          (let [updated (assoc (or existing article-data)
                               :id id
                               :image_prompt prompt
                               :image-prompt prompt
                               :image_path img-path
                               :image-path img-path)]
            (response (h/html (views/visual-section-component updated)))))
        ;; Text channels (:linkedin, :twitter, :whatsapp)
        (let [new-slice (gemini/generate-channel-content! api-key channel article-data)
              old-content (or (:content existing) {})
              merged-content (case channel
                               :linkedin (assoc old-content
                                                :linkedin (:linkedin new-slice)
                                                :first_comment (:first_comment new-slice))
                               :twitter (assoc old-content :twitter (:twitter new-slice))
                               :whatsapp (assoc old-content :whatsapp_status (:whatsapp_status new-slice)))]
          (when id
            (db/update-promotion-content-json! default-db-path id (name channel) merged-content))
          (let [updated (assoc (or existing article-data)
                               :id id
                               :content merged-content)]
            (case channel
              :linkedin (response (h/html (views/linkedin-section-component updated)))
              :twitter (response (h/html (views/twitter-section-component updated)))
              :whatsapp (response (h/html (views/whatsapp-section-component updated)))))))
      (catch Exception e
        (response 500
                  (h/html
                   [:div.alert.alert-error
                    [:h4 (str "Regeneration Error (" (name channel) ")")]
                    [:p (.getMessage e)]]))))))

(defn handle-get-revision
  [id-str rev-str]
  (if-let [id (parse-long id-str)]
    (if-let [rev-num (parse-long rev-str)]
      (if-let [record (db/get-revision default-db-path id rev-num)]
        (response (h/html (views/promotion-results-component record)))
        (not-found-response))
      (not-found-response))
    (not-found-response)))

(defn handle-restore-revision
  [id-str rev-str]
  (if-let [id (parse-long id-str)]
    (if-let [rev-num (parse-long rev-str)]
      (if-let [record (db/get-revision default-db-path id rev-num)]
        (do
          (db/create-revision! default-db-path id (str "restored_v" rev-num) (:content_json record) (:image_prompt record) (:image_path record))
          (let [updated (db/get-promotion default-db-path id)]
            (response (h/html (views/promotion-results-component updated)))))
        (not-found-response))
      (not-found-response))
    (not-found-response)))

(defn handle-get-promotion
  [id-str]
  (if-let [id (parse-long id-str)]
    (if-let [record (db/get-promotion default-db-path id)]
      (response (h/html (views/promotion-results-component record)))
      (not-found-response))
    (not-found-response)))

(defn handle-delete-promotion
  [id-str]
  (if-let [id (parse-long id-str)]
    (do
      (db/delete-promotion! default-db-path id)
      (response 200 ""))
    (not-found-response)))

(defn handle-static
  [path mime-type]
  (if (fs/exists? path)
    (response 200 (slurp (fs/file path)) mime-type)
    (not-found-response)))

(defn handle-directory-view
  [entity-type]
  (let [items (db/list-verified-handles default-db-path entity-type)
        h-count (count (db/list-promotions default-db-path))
        j-count (count (db/list-verified-handles default-db-path "journalist"))
        p-count (count (db/list-verified-handles default-db-path "publication"))]
    (response (h/html (views/directory-view {:entity-type entity-type
                                            :items items
                                            :active-tab (if (= entity-type "journalist") :journalists :publications)
                                            :history-count h-count
                                            :journalist-count j-count
                                            :publication-count p-count})))))

(defn handle-generator-tab []
  (let [h-count (count (db/list-promotions default-db-path))
        j-count (count (db/list-verified-handles default-db-path "journalist"))
        p-count (count (db/list-verified-handles default-db-path "publication"))]
    (response (h/html (views/generator-workspace-component {:history-count h-count
                                                            :journalist-count j-count
                                                            :publication-count p-count})))))

(defn handle-history-tab []
  (let [items (db/list-promotions default-db-path)
        h-count (count items)
        j-count (count (db/list-verified-handles default-db-path "journalist"))
        p-count (count (db/list-verified-handles default-db-path "publication"))]
    (response (h/html (views/history-view {:items items
                                           :history-count h-count
                                           :journalist-count j-count
                                           :publication-count p-count})))))

(defn handle-open-promotion
  [id-str]
  (if-let [id (parse-long id-str)]
    (if-let [record (db/get-promotion default-db-path id)]
      (let [initial-form {:url (:url record)
                          :canonical-url (:canonical_url record)
                          :title (:title record)
                          :source-name (:source_name record)
                          :source-handle (:source_handle record)
                          :source-linkedin (:source_linkedin record)
                          :source-verified-by "saved"
                          :author-name (:author_name record)
                          :author-handle (:author_handle record)
                          :author-linkedin (:author_linkedin record)
                          :author-verified-by "saved"
                          :text (:article_excerpt record)}
            h-count (count (db/list-promotions default-db-path))
            j-count (count (db/list-verified-handles default-db-path "journalist"))
            p-count (count (db/list-verified-handles default-db-path "publication"))]
        (response (h/html (views/generator-workspace-component {:initial-form initial-form
                                                                :initial-results record
                                                                :history-count h-count
                                                                :journalist-count j-count
                                                                :publication-count p-count}))))
      (not-found-response))
    (not-found-response)))

(defn handle-save-directory-handle
  [req]
  (let [params (get-params req)
        entity-type (or (:entity-type params) "journalist")
        handle-data {:entity-type entity-type
                     :name (:name params)
                     :domain (:domain params)
                     :publication (:publication params)
                     :twitter-handle (:twitter-handle params)
                     :linkedin-tag (:linkedin-tag params)
                     :verified-by "user_confirmed"}]
    (db/save-verified-handle! default-db-path handle-data)
    (let [saved (db/get-verified-handle default-db-path entity-type (:name params) (:publication params) (:domain params))]
      (response (h/html (views/handle-row-component (or saved handle-data) entity-type))))))

(defn handle-edit-directory-row
  [id-str req]
  (if-let [id (parse-long id-str)]
    (if-let [handle (db/get-verified-handle-by-id default-db-path id)]
      (let [params (get-params req)
            entity-type (or (:entity-type params) (:entity_type handle))]
        (response (h/html (views/handle-edit-row-component handle entity-type))))
      (not-found-response))
    (not-found-response)))

(defn handle-get-directory-row
  [id-str req]
  (if-let [id (parse-long id-str)]
    (if-let [handle (db/get-verified-handle-by-id default-db-path id)]
      (let [params (get-params req)
            entity-type (or (:entity-type params) (:entity_type handle))]
        (response (h/html (views/handle-row-component handle entity-type))))
      (not-found-response))
    (not-found-response)))

(defn handle-delete-directory-handle
  [id-str]
  (if-let [id (parse-long id-str)]
    (do
      (db/delete-verified-handle! default-db-path id)
      (response 200 ""))
    (not-found-response)))

(defn handle-image
  [filename]
  (let [file (fs/file images-dir filename)]
    (if (fs/exists? file)
      {:status 200
       :headers {"Content-Type" "image/jpeg"
                 "Cache-Control" "public, max-age=86400"}
       :body (java.io.FileInputStream. file)}
      (not-found-response))))

(defn app [req]
  (let [uri (:uri req)
        method (:request-method req)]
    (cond
      ;; Home
      (and (= method :get) (= uri "/"))
      (let [api-key? (boolean (gemini/get-api-key))
            h-count (count (db/list-promotions default-db-path))
            j-count (count (db/list-verified-handles default-db-path "journalist"))
            p-count (count (db/list-verified-handles default-db-path "publication"))]
        (response (views/page-layout {:api-key-configured? api-key?
                                      :history-count h-count
                                      :journalist-count j-count
                                      :publication-count p-count})))

      ;; Generator Tab
      (and (= method :get) (= uri "/tabs/generator"))
      (handle-generator-tab)

      ;; History Tab
      (and (= method :get) (= uri "/tabs/history"))
      (handle-history-tab)

      ;; Open promotion in Generator Tab
      (and (= method :get) (re-find #"^/promotions/(\d+)/open$" uri))
      (let [[_ id] (re-find #"^/promotions/(\d+)/open$" uri)]
        (handle-open-promotion id))

      ;; Directory Views (Journalists / Publications)
      (and (= method :get) (= uri "/directory/journalists"))
      (handle-directory-view "journalist")

      (and (= method :get) (= uri "/directory/publications"))
      (handle-directory-view "publication")

      ;; Directory CRUD
      (and (= method :post) (= uri "/directory/handles"))
      (handle-save-directory-handle req)

      (and (= method :get) (re-find #"^/directory/handles/(\d+)/edit$" uri))
      (let [[_ id] (re-find #"^/directory/handles/(\d+)/edit$" uri)]
        (handle-edit-directory-row id req))

      (and (= method :get) (re-find #"^/directory/handles/(\d+)/row$" uri))
      (let [[_ id] (re-find #"^/directory/handles/(\d+)/row$" uri)]
        (handle-get-directory-row id req))

      (and (= method :post) (re-find #"^/directory/handles/(\d+)$" uri))
      (handle-save-directory-handle req)

      (and (= method :delete) (re-find #"^/directory/handles/(\d+)$" uri))
      (let [[_ id] (re-find #"^/directory/handles/(\d+)$" uri)]
        (handle-delete-directory-handle id))

      ;; Fetch article metadata
      (and (= method :post) (= uri "/fetch-article"))
      (handle-fetch-article req)

      ;; Generate content
      (and (= method :post) (= uri "/generate"))
      (handle-generate req)

      ;; Channel-specific regeneration
      (and (= method :post) (= uri "/regenerate/visual"))
      (handle-regenerate-channel :visual req)

      (and (= method :post) (= uri "/regenerate/linkedin"))
      (handle-regenerate-channel :linkedin req)

      (and (= method :post) (= uri "/regenerate/twitter"))
      (handle-regenerate-channel :twitter req)

      (and (= method :post) (= uri "/regenerate/whatsapp"))
      (handle-regenerate-channel :whatsapp req)

      ;; Revision management
      (and (= method :get) (re-find #"^/promotions/(\d+)/revisions/(\d+)$" uri))
      (let [[_ id rev-num] (re-find #"^/promotions/(\d+)/revisions/(\d+)$" uri)]
        (handle-get-revision id rev-num))

      (and (= method :post) (re-find #"^/promotions/(\d+)/revisions/(\d+)/restore$" uri))
      (let [[_ id rev-num] (re-find #"^/promotions/(\d+)/revisions/(\d+)/restore$" uri)]
        (handle-restore-revision id rev-num))

      ;; Get promotion by id
      (and (= method :get) (re-find #"^/promotions/(\d+)$" uri))
      (let [[_ id] (re-find #"^/promotions/(\d+)$" uri)]
        (handle-get-promotion id))

      ;; Delete promotion
      (and (= method :delete) (re-find #"^/promotions/(\d+)$" uri))
      (let [[_ id] (re-find #"^/promotions/(\d+)$" uri)]
        (handle-delete-promotion id))

      ;; History list
      (and (= method :get) (= uri "/history"))
      (response (h/html (views/history-list-component (db/list-promotions default-db-path))))

      ;; Static CSS / JS
      (and (= method :get) (re-find #"^/css/([a-zA-Z0-9_\-]+\.css)$" uri))
      (let [[_ filename] (re-find #"^/css/([a-zA-Z0-9_\-]+\.css)$" uri)]
        (handle-static (str "resources/public/css/" filename) "text/css"))

      (and (= method :get) (re-find #"^/js/([a-zA-Z0-9_\-]+\.js)$" uri))
      (let [[_ filename] (re-find #"^/js/([a-zA-Z0-9_\-]+\.js)$" uri)]
        (handle-static (str "resources/public/js/" filename) "application/javascript"))

      ;; Generated Images
      (and (= method :get) (str/starts-with? uri "/images/"))
      (handle-image (subs uri (count "/images/")))

      :else
      (not-found-response))))

(defn -main [& args]
  (let [port (or (some-> (first args) parse-long) 3000)]
    (println "Starting Social News Promoter on http://localhost:" port)
    (db/init-db! default-db-path)
    (fs/create-dirs images-dir)
    (let [key-detected? (boolean (gemini/get-api-key))]
      (if key-detected?
        (println "✓ Gemini API key detected (pass/env).")
        (println "⚠ Gemini API key not detected. You can provide it via `pass GEMINI_API_KEY`, `export GEMINI_API_KEY=...`, or in the web UI header.")))
    (server/run-server app {:port port})
    (println "Server running. Press Ctrl+C to exit.")
    @(promise)))
