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
(db/init-db! default-db-path)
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

(defn handle-fetch-article
  [req]
  (let [params (get-params req)
        url (str/trim (or (:url params) ""))
        parsed (if (seq url)
                 (scraper/fetch-and-parse url)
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
      (let [content (gemini/generate-social-content! api-key article-data)
            prompt (:image_prompt content)
            img-path (gemini/generate-image! api-key prompt images-dir)
            promo-record (assoc article-data
                                :content-json content
                                :image-prompt prompt
                                :image-path img-path)
            new-id (db/save-promotion! default-db-path promo-record)
            full-record (assoc promo-record
                               :id new-id
                               :content content
                               :source_name (:source-name article-data)
                               :source_handle (:source-handle article-data)
                               :source_linkedin (:source-linkedin article-data)
                               :author_name (:author-name article-data)
                               :author_handle (:author-handle article-data)
                               :author_linkedin (:author-linkedin article-data))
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
            history (db/list-promotions default-db-path)]
        (response (views/page-layout {:api-key-configured? api-key?
                                      :history-items history})))

      ;; Fetch article metadata
      (and (= method :post) (= uri "/fetch-article"))
      (handle-fetch-article req)

      ;; Generate content
      (and (= method :post) (= uri "/generate"))
      (handle-generate req)

      ;; Get promotion by id
      (and (= method :get) (str/starts-with? uri "/promotions/"))
      (handle-get-promotion (subs uri (count "/promotions/")))

      ;; Delete promotion
      (and (= method :delete) (str/starts-with? uri "/promotions/"))
      (handle-delete-promotion (subs uri (count "/promotions/")))

      ;; History list
      (and (= method :get) (= uri "/history"))
      (response (h/html (views/history-list-component (db/list-promotions default-db-path))))

      ;; Static CSS / JS
      (and (= method :get) (= uri "/css/app.css"))
      (handle-static "resources/public/css/app.css" "text/css")

      (and (= method :get) (= uri "/js/app.js"))
      (handle-static "resources/public/js/app.js" "application/javascript")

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
