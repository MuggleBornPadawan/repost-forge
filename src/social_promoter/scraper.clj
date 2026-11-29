(ns social-promoter.scraper
  (:require [babashka.http-client :as http]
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

(defn extract-meta
  "Finds a meta tag by attribute key and value, extracting its content attribute."
  [html attr-key attr-val]
  (let [pattern (re-pattern (str "(?is)<meta\\s+[^>]*?" attr-key "=[\"']" (java.util.regex.Pattern/quote attr-val) "[\"'][^>]*?>"))]
    (when-let [tag (re-find pattern html)]
      (let [content-match (or (re-find #"(?is)content=[\"'](.*?)[\"']" tag)
                              (re-find #"(?is)value=[\"'](.*?)[\"']" tag))]
        (when-let [c (second content-match)]
          (decode-html-entities c))))))

(defn extract-title
  [html url]
  (or (extract-meta html "property" "og:title")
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
  (or (extract-meta html "property" "og:site_name")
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
  (or (extract-meta html "name" "author")
      (extract-meta html "property" "article:author")
      (extract-meta html "name" "byl")
      (when-let [m (re-find #"(?is)<[^>]+rel=[\"']author[\"'][^>]*>(.*?)</[^>]+>" html)]
        (decode-html-entities (str/replace (second m) #"<[^>]+>" "")))
      (when-let [m (re-find #"(?is)(?:by|reported by)\s+([A-Z][a-z]+(?:\s+[A-Z][a-z]+){1,3})" html)]
        (decode-html-entities (second m)))
      "Staff Reporter"))

(defn extract-handles
  [html]
  (let [site-handle (or (extract-meta html "name" "twitter:site")
                        (extract-meta html "property" "twitter:site"))
        author-handle (or (extract-meta html "name" "twitter:creator")
                          (extract-meta html "property" "twitter:creator"))]
    {:source-handle (when (seq site-handle)
                      (if (str/starts-with? site-handle "@") site-handle (str "@" site-handle)))
     :author-handle (when (seq author-handle)
                      (if (str/starts-with? author-handle "@") author-handle (str "@" author-handle)))}))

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
  "Extracts all metadata and article text from an HTML string."
  [html url]
  (let [title (extract-title html url)
        source-name (derive-source-name html url)
        author-name (extract-author html)
        {:keys [source-handle author-handle]} (extract-handles html)
        body-text (extract-article-text html)]
    {:url url
     :title title
     :source-name source-name
     :source-handle (or source-handle (str "@" (str/replace (str/lower-case source-name) #"[^a-z0-9_]" "")))
     :author-name author-name
     :author-handle (or author-handle (str "@" (str/replace (str/lower-case author-name) #"[^a-z0-9_]" "")))
     :text body-text
     :excerpt (subs body-text 0 (min 200 (count body-text)))}))

(defn fetch-and-parse
  "Fetches the URL over HTTP and parses article metadata."
  [url]
  (try
    (let [resp (http/get url {:headers {"User-Agent" "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                                        "Accept" "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"}
                              :timeout 10000})]
      (if (and (:status resp) (<= 200 (:status resp) 299))
        (parse-html (:body resp) url)
        {:error (str "HTTP " (:status resp) " error while fetching URL.")
         :url url}))
    (catch Exception e
      {:error (str "Failed to fetch article: " (.getMessage e))
       :url url})))
