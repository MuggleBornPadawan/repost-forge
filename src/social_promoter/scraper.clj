(ns social-promoter.scraper
  (:require [babashka.http-client :as http]
            [cheshire.core :as json]
            [clojure.string :as str]))

(defn decode-html-entities
  [s]
  (if (nil? s)
    ""
    (-> s
        (str/replace #"&amp;" "&")
        (str/replace #"&quot;" "\"")
        (str/replace #"&#039;" "'")
        (str/replace #"&#39;" "'")
        (str/replace #"&lt;" "<")
        (str/replace #"&gt;" ">")
        (str/replace #"&nbsp;" " ")
        (str/replace #"\s+" " ")
        str/trim)))

(def tracking-params
  #{"utm_source" "utm_medium" "utm_campaign" "utm_term" "utm_content"
    "fbclid" "gclid" "ref" "source" "ref_src" "igshid" "mc_cid" "mc_eid"})

(defn normalize-url
  "Strips tracking query params, normalizes host, and strips trailing slash."
  [raw-url]
  (if (str/blank? raw-url)
    ""
    (try
      (let [uri (java.net.URI. (str/trim raw-url))
            scheme (str/lower-case (or (.getScheme uri) "https"))
            host (str/lower-case (or (.getHost uri) ""))
            path (let [p (or (.getPath uri) "")]
                   (if (and (> (count p) 1) (str/ends-with? p "/"))
                     (subs p 0 (dec (count p)))
                     p))
            raw-query (.getQuery uri)
            clean-query (when (seq raw-query)
                          (let [pairs (for [pair (str/split raw-query #"&")
                                            :let [[k v] (str/split pair #"=" 2)]
                                            :when (and (seq k) (not (contains? tracking-params (str/lower-case k))))]
                                pair)]
                            (when (seq pairs)
                              (str/join "&" pairs))))]
        (str scheme "://" host path (if (seq clean-query) (str "?" clean-query) "")))
      (catch Exception _
        (str/replace (str/trim raw-url) #"/+$" "")))))

(defn extract-domain
  "Extracts clean base domain from a URL (e.g. 'https://www.indianexpress.com/article' -> 'indianexpress.com')."
  [raw-url]
  (when (seq (str/trim (or raw-url "")))
    (try
      (let [uri (java.net.URI. (str/trim raw-url))
            host (.getHost uri)
            clean (str/replace (or host "") #"^www\." "")]
        (when (seq clean) (str/lower-case clean)))
      (catch Exception _
        (let [s (str/replace (str/trim raw-url) #"^https?://" "")
              host (first (str/split s #"[/?#:]"))]
          (when (seq host)
            (str/lower-case (str/replace host #"^www\." ""))))))))

(defn extract-meta
  "Finds a meta tag by attribute key and value, extracting its content attribute."
  [html attr-key attr-val]
  (let [pattern (re-pattern (str "(?is)<meta\\s+[^>]*?" attr-key "=[\"']" (java.util.regex.Pattern/quote attr-val) "[\"'][^>]*?>"))]
    (when-let [tag (re-find pattern html)]
      (let [content-match (or (re-find #"(?is)content=[\"'](.*?)[\"']" tag)
                              (re-find #"(?is)value=[\"'](.*?)[\"']" tag))]
        (when-let [c (second content-match)]
          (decode-html-entities c))))))

(defn extract-canonical-url
  "Extracts canonical URL from HTML link rel=canonical or og:url, with fallback to normalized raw URL."
  [html raw-url]
  (let [canonical (or (when-let [m (re-find #"(?is)<link[^>]+rel=[\"']canonical[\"'][^>]+href=[\"']([^\"']+)[\"']" (or html ""))]
                        (second m))
                      (when-let [m (re-find #"(?is)<link[^>]+href=[\"']([^\"']+)[\"'][^>]+rel=[\"']canonical[\"']" (or html ""))]
                        (second m))
                      (extract-meta html "property" "og:url")
                      raw-url)]
    (normalize-url canonical)))

(defn parse-social-link
  "Extracts platform and handle from a profile URL."
  [url]
  (when (seq url)
    (cond
      (re-find #"(?i)twitter\.com/([^/?#]+)|x\.com/([^/?#]+)" url)
      (let [[_ t1 t2] (re-find #"(?i)twitter\.com/([^/?#]+)|x\.com/([^/?#]+)" url)
            h (or t1 t2)]
        (when-not (#{"intent" "share" "home" "search" "hashtag"} (str/lower-case h))
          {:platform :twitter :handle (if (str/starts-with? h "@") h (str "@" h))}))

      (re-find #"(?i)linkedin\.com/(?:company|in)/([^/?#]+)" url)
      (let [[_ l] (re-find #"(?i)linkedin\.com/(?:company|in)/([^/?#]+)" url)]
        {:platform :linkedin :handle l})

      :else nil)))

(defn extract-ld-json
  "Extracts structured NewsArticle metadata from application/ld+json blocks."
  [html]
  (let [scripts (map second (re-seq #"(?is)<script[^>]+type=[\"']application/ld\+json[\"'][^>]*>(.*?)</script>" (or html "")))]
    (first
     (for [s scripts
           :let [data (try (json/parse-string s true) (catch Exception _ nil))]
           :when (map? data)
           :let [author (:author data)
                 author-map (cond
                              (map? author) author
                              (and (sequential? author) (map? (first author))) (first author)
                              :else nil)
                 author-name (cond
                               (string? author) author
                               author-map (:name author-map)
                               (and (sequential? author) (string? (first author))) (first author))
                 author-same-as (when author-map (flatten [(:sameAs author-map)]))
                 publisher (:publisher data)
                 pub-map (when (map? publisher) publisher)
                 pub-name (cond
                            (string? publisher) publisher
                            pub-map (:name pub-map))
                 pub-same-as (when pub-map (flatten [(:sameAs pub-map)]))]
           :when (or (seq author-name) (seq pub-name))]
       {:author-name (when (seq author-name) (decode-html-entities author-name))
        :author-same-as (filter some? author-same-as)
        :publisher-name (when (seq pub-name) (decode-html-entities pub-name))
        :publisher-same-as (filter some? pub-same-as)
        :headline (when-let [h (:headline data)] (decode-html-entities h))}))))

(defn extract-title
  [html url]
  (or (:headline (extract-ld-json html))
      (extract-meta html "property" "og:title")
      (extract-meta html "name" "twitter:title")
      (when-let [m (re-find #"(?is)<title[^>]*>(.*?)</title>" html)]
        (decode-html-entities (second m)))
      (when-let [m (re-find #"(?is)<h1[^>]*>(.*?)</h1>" html)]
        (decode-html-entities (str/replace (second m) #"<[^>]+>" "")))
      (if (seq url)
        (str/replace (last (str/split url #"/")) #"-|_" " ")
        "Untitled News Article")))

(defn derive-source-name
  [html url]
  (or (:publisher-name (extract-ld-json html))
      (extract-meta html "property" "og:site_name")
      (extract-meta html "name" "application-name")
      (when (seq url)
        (try
          (let [uri (java.net.URI. url)
                host (.getHost uri)
                clean-host (str/replace (or host "") #"^www\." "")]
            (first (str/split clean-host #"\.")))
          (catch Exception _ nil)))
      "News Source"))

(defn extract-author
  [html]
  (or (:author-name (extract-ld-json html))
      (extract-meta html "name" "author")
      (extract-meta html "property" "article:author")
      (extract-meta html "name" "byl")
      (when-let [m (re-find #"(?is)<[^>]+rel=[\"']author[\"'][^>]*>(.*?)</[^>]+>" html)]
        (decode-html-entities (str/replace (second m) #"<[^>]+>" "")))
      (when-let [m (re-find #"(?is)<(?:span|div|a)[^>]+class=[\"'][^\"']*(?:author|byline)[^\"']*[\"'][^>]*>(.*?)</(?:span|div|a)>" html)]
        (let [cleaned (decode-html-entities (str/replace (second m) #"<[^>]+>" ""))]
          (when (and (seq cleaned) (< (count cleaned) 60))
            (str/replace cleaned #"(?i)^by\s+" ""))))
      (when-let [m (re-find #"(?is)(?:by|reported by)\s+([A-Z][a-z]+(?:\s+[A-Z][a-z]+){1,2})(?:\s|,|\.|$)" html)]
        (decode-html-entities (second m)))
      "Staff Reporter"))

(defn extract-handles
  "Extracts Twitter and LinkedIn handles for both publication and author."
  [html source-name author-name]
  (let [ld (extract-ld-json html)
        pub-links (or (:publisher-same-as ld) [])
        author-links (or (:author-same-as ld) [])
        ;; Parse social URLs from sameAs
        pub-socials (keep parse-social-link pub-links)
        author-socials (keep parse-social-link author-links)

        ;; Publication Twitter & LinkedIn
        meta-site-tw (or (extract-meta html "name" "twitter:site")
                         (extract-meta html "property" "twitter:site"))
        ld-site-tw (:handle (first (filter #(= (:platform %) :twitter) pub-socials)))
        source-twitter (or ld-site-tw
                           (when (seq meta-site-tw)
                             (if (str/starts-with? meta-site-tw "@") meta-site-tw (str "@" meta-site-tw)))
                           (str "@" (str/replace (str/lower-case (or source-name "source")) #"[^a-z0-9_]" "")))

        ld-site-li (:handle (first (filter #(= (:platform %) :linkedin) pub-socials)))
        source-linkedin (or ld-site-li (or source-name "News Publication"))

        ;; Author Twitter & LinkedIn
        meta-author-tw (or (extract-meta html "name" "twitter:creator")
                           (extract-meta html "property" "twitter:creator"))
        ld-author-tw (:handle (first (filter #(= (:platform %) :twitter) author-socials)))
        ;; If meta author twitter matches site twitter, treat as site fallback
        clean-author-meta (when (and (seq meta-author-tw)
                                     (not= (str/lower-case (str/replace meta-author-tw #"^@" ""))
                                           (str/lower-case (str/replace source-twitter #"^@" ""))))
                            (if (str/starts-with? meta-author-tw "@") meta-author-tw (str "@" meta-author-tw)))
        author-twitter (or ld-author-tw
                           clean-author-meta
                           (str "@" (str/replace (str/lower-case (or author-name "author")) #"[^a-z0-9_]" "")))

        ld-author-li (:handle (first (filter #(= (:platform %) :linkedin) author-socials)))
        author-linkedin (or ld-author-li (or author-name "Staff Reporter"))]

    {:source-handle source-twitter
     :source-linkedin source-linkedin
     :source-verified-by (if (or ld-site-tw meta-site-tw ld-site-li) "metadata" "inferred")
     :author-handle author-twitter
     :author-linkedin author-linkedin
     :author-verified-by (if (or ld-author-tw clean-author-meta ld-author-li) "metadata" "inferred")}))

(defn extract-article-text
  [html]
  (let [stripped (-> (or html "")
                     (str/replace #"(?is)<script[^>]*>.*?</script>" "")
                     (str/replace #"(?is)<style[^>]*>.*?</style>" "")
                     (str/replace #"(?is)<nav[^>]*>.*?</nav>" "")
                     (str/replace #"(?is)<header[^>]*>.*?</header>" "")
                     (str/replace #"(?is)<footer[^>]*>.*?</footer>" "")
                     (str/replace #"(?is)<noscript[^>]*>.*?</noscript>" ""))
        paragraphs (map (fn [[_ p]]
                          (decode-html-entities (str/replace p #"<[^>]+>" "")))
                        (re-seq #"(?is)<p[^>]*>(.*?)</p>" stripped))
        clean-paras (filter #(> (count %) 30) paragraphs)]
    (if (seq clean-paras)
      (str/join "\n\n" clean-paras)
      (decode-html-entities (str/replace stripped #"<[^>]+>" " ")))))

(defn parse-html
  "Extracts all metadata, canonical URL, and article text from an HTML string."
  [html raw-url]
  (let [canonical-url (extract-canonical-url html raw-url)
        domain (extract-domain (or canonical-url raw-url))
        title (extract-title html raw-url)
        source-name (derive-source-name html raw-url)
        author-name (extract-author html)
        {:keys [source-handle source-linkedin source-verified-by
                author-handle author-linkedin author-verified-by]}
        (extract-handles html source-name author-name)
        body-text (extract-article-text html)]
    {:url (or raw-url canonical-url)
     :canonical-url canonical-url
     :source-domain domain
     :title title
     :source-name source-name
     :source-handle source-handle
     :source-linkedin source-linkedin
     :source-verified-by source-verified-by
     :author-name author-name
     :author-handle author-handle
     :author-linkedin author-linkedin
     :author-verified-by author-verified-by
     :text body-text
     :excerpt (subs body-text 0 (min 200 (count body-text)))}))

(defn fetch-and-parse
  "Fetches the URL over HTTP and parses article metadata."
  [raw-url]
  (try
    (let [norm-url (normalize-url raw-url)
          resp (http/get norm-url {:headers {"User-Agent" "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                                             "Accept" "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"}
                                   :timeout 10000})]
      (if (and (:status resp) (<= 200 (:status resp) 299))
        (parse-html (:body resp) norm-url)
        {:error (str "HTTP " (:status resp) " error while fetching URL.")
         :url raw-url
         :canonical-url norm-url
         :source-domain (extract-domain norm-url)}))
    (catch Exception e
      {:error (str "Failed to fetch article: " (.getMessage e))
       :url raw-url
       :canonical-url (normalize-url raw-url)
       :source-domain (extract-domain raw-url)})))
