(ns social-promoter.gemini
  (:require [babashka.fs :as fs]
            [babashka.http-client :as http]
            [babashka.process :refer [sh]]
            [cheshire.core :as json]
            [clojure.string :as str]))

(defn get-api-key
  "Attempts to retrieve the Gemini API key from pass, then env, then optional override."
  ([] (get-api-key nil))
  ([override-key]
   (or (when (not (str/blank? override-key)) (str/trim override-key))
       (try
         (let [res (sh "pass" "GEMINI_API_KEY")]
           (when (zero? (:exit res))
             (let [k (str/trim (or (:out res) ""))]
               (when (seq k) k))))
         (catch Exception _ nil))
       (let [env-key (System/getenv "GEMINI_API_KEY")]
         (when (and env-key (seq (str/trim env-key)))
           (str/trim env-key))))))

(def default-model-config
  {:content "gemini-flash-latest"
   :handles "gemini-flash-lite-latest"
   :vision  "imagen-3.0-generate-002"})

(def ^:dynamic *model-overrides* (atom {}))

(defn set-model!
  "Overrides a model key (:content, :handles, :vision) in the active session."
  [k model-name]
  (swap! *model-overrides* assoc k model-name))

(defn reset-models!
  "Resets any runtime model overrides."
  []
  (reset! *model-overrides* {}))

(defn get-model
  "Resolves the active model for a task (:content, :handles, :vision).
   Precedence:
   1. Runtime override (*model-overrides*)
   2. Environment variables:
      - :content -> GEMINI_MODEL or GEMINI_CONTENT_MODEL
      - :handles -> GEMINI_HANDLES_MODEL
      - :vision  -> GEMINI_VISION_MODEL or IMAGEN_MODEL
   3. default-model-config"
  [k]
  (or (get @*model-overrides* k)
      (case k
        :content (or (not-empty (System/getenv "GEMINI_MODEL"))
                     (not-empty (System/getenv "GEMINI_CONTENT_MODEL"))
                     (get default-model-config :content))
        :handles (or (not-empty (System/getenv "GEMINI_HANDLES_MODEL"))
                     (get default-model-config :handles))
        :vision  (or (not-empty (System/getenv "GEMINI_VISION_MODEL"))
                     (not-empty (System/getenv "IMAGEN_MODEL"))
                     (get default-model-config :vision))
        (get default-model-config k))))

(defn get-model-config
  "Returns the active model configuration map."
  []
  {:content (get-model :content)
   :handles (get-model :handles)
   :vision  (get-model :vision)})

(def prompt-guidelines
  (str "Strict LinkedIn news repost guidelines:\n"
       "1. BREAK OUTBOUND LINK PENALTY: Never drop the article URL in the post body. Zero outbound links in body.\n"
       "2. NEWS-TO-THESIS TEMPLATE:\n"
       "   - Hook (Lines 1-2): State news in one short sentence, followed immediately by sharp non-obvious takeaway.\n"
       "   - Breakdown (3-4 bullets): Second-order effects, technical trade-offs, or architectural implications.\n"
       "   - Tag/Credit line: Must include 'Via @[Publication], reported by @[Author]' right above the debate trigger.\n"
       "   - Debate Trigger (Final line): Specific, slightly contrarian claim or binary trade-off question to pull peers into comments.\n"
       "3. THREE HIGH-INTENT ALGORITHMIC TRIGGERS:\n"
       "   - Comment-driver: Clear defensible stance; reasoned disagreement sparks threads.\n"
       "   - Save-driver: Quick reference, before vs after, or 3-point checklist people want to bookmark.\n"
       "   - Repost-driver: Ultra-concise insight peers will hit repost to share with their team.\n"
       "4. FIRST COMMENT:\n"
       "   - Dedicated text containing the source article URL to drop in the first comment."))

(defn build-generation-prompt
  [{:keys [url title source-name source-handle source-linkedin
           author-name author-handle author-linkedin text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "@source")
        source-li (or (not-empty source-linkedin) (not-empty source-name) "Source Publication")
        author-tw (or (not-empty author-handle) (not-empty author-name) "@author")
        author-li (or (not-empty author-linkedin) (not-empty author-name) "Journalist")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "You are an elite B2B and tech social media ghostwriter.\n"
     "Your task is to analyze this news article and craft a complete promotional bundle for LinkedIn, Twitter (X), and WhatsApp Status.\n\n"
     "ARTICLE DETAILS:\n"
     "- Title: " title "\n"
     "- Publication: " source-name "\n"
     "  * Twitter Handle: " source-tw "\n"
     "  * LinkedIn Tag: " source-li "\n"
     "- Journalist / Author: " author-name "\n"
     "  * Twitter Handle: " author-tw "\n"
     "  * LinkedIn Tag: " author-li "\n"
     "- URL: " url "\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     "STRICT GUIDELINES:\n"
     prompt-guidelines "\n\n"
     "CRITICAL LENGTH CONSTRAINTS (MANDATORY):\n"
     "1. TWITTER SINGLE TWEET: MUST BE LESS THAN 140 CHARACTERS TOTAL. Include hook, tags (" source-tw " " author-tw "), and question. Count every character!\n"
     "2. TWITTER THREAD TWEETS: EACH TWEET IN THE THREAD MUST BE LESS THAN 140 CHARACTERS.\n"
     "3. WHATSAPP STATUS: MUST BE LESS THAN 140 CHARACTERS TOTAL. Punchy headline + 1 micro takeaway + credit. Count every character!\n\n"
     "REQUIREMENTS FOR OUTPUT:\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"linkedin\": {\n"
     "    \"comment_driver\": \"Full post following News-to-Thesis template. Must include credit line: 'Via @" source-li ", reported by @" author-li "' right above the closing debate trigger question. ZERO links in body.\",\n"
     "    \"save_driver\": \"Full post formatted as a quick reference/checklist. Must include credit line: 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\",\n"
     "    \"repost_driver\": \"Full concise post framed for peer reposting. Must include credit line: 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\"\n"
     "  },\n"
     "  \"first_comment\": \"Source article: " url "\\nFull reporting by " author-li " on " source-li ".\",\n"
     "  \"twitter\": {\n"
     "    \"single\": \"Single tweet under 140 chars: Hook + takeaway + 'via " source-tw " by " author-tw "' + prompt. NO URLs.\",\n"
     "    \"thread\": [\n"
     "      \"Tweet 1 under 140 chars via " source-tw " by " author-tw "\",\n"
     "      \"Tweet 2 under 140 chars with key takeaway\",\n"
     "      \"Tweet 3 under 140 chars with debate prompt + 'Link in reply'\"\n"
     "    ]\n"
     "  },\n"
     "  \"whatsapp_status\": \"Status update strictly under 140 characters with punchline and credit.\",\n"
     "  \"image_prompt\": \"Detailed editorial graphic prompt capturing the conceptual core of this news. Do not include text in image.\"\n"
     "}")))

(defn build-linkedin-prompt
  [{:keys [url title source-name source-linkedin author-name author-linkedin text]}]
  (let [source-li (or (not-empty source-linkedin) (not-empty source-name) "Source Publication")
        author-li (or (not-empty author-linkedin) (not-empty author-name) "Journalist")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "You are an elite B2B and tech social media ghostwriter.\n"
     "Analyze this news article and craft the 3 LinkedIn variations following the News-to-Thesis template.\n\n"
     "ARTICLE DETAILS:\n"
     "- Title: " title "\n"
     "- Publication: " source-name " (" source-li ")\n"
     "- Journalist: " author-name " (" author-li ")\n"
     "- URL: " url "\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     prompt-guidelines "\n\n"
     "REQUIREMENTS FOR OUTPUT:\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"linkedin\": {\n"
     "    \"comment_driver\": \"Full post following News-to-Thesis template. Credit line 'Via @" source-li ", reported by @" author-li "' right above debate trigger question. ZERO links in body.\",\n"
     "    \"save_driver\": \"Full post formatted as quick reference/checklist. Credit line 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\",\n"
     "    \"repost_driver\": \"Full concise post framed for peer reposting. Credit line 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\"\n"
     "  },\n"
     "  \"first_comment\": \"Source article: " url "\\nFull reporting by " author-li " on " source-li ".\"\n"
     "}")))

(defn build-twitter-prompt
  [{:keys [title source-name source-handle author-name author-handle text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "@source")
        author-tw (or (not-empty author-handle) (not-empty author-name) "@author")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "You are an elite tech Twitter (X) ghostwriter.\n"
     "Craft a punchy single tweet and a 3-tweet mini-thread for this news piece.\n\n"
     "ARTICLE DETAILS:\n"
     "- Title: " title "\n"
     "- Publication: " source-name " (" source-tw ")\n"
     "- Journalist: " author-name " (" author-tw ")\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     "CRITICAL LENGTH CONSTRAINTS (MANDATORY):\n"
     "1. SINGLE TWEET: STRICTLY LESS THAN 140 CHARACTERS. Hook + takeaway + tags (" source-tw " " author-tw ") + prompt. NO links.\n"
     "2. MINI-THREAD: EXACTLY 3 TWEETS, EACH STRICTLY LESS THAN 140 CHARACTERS.\n\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"twitter\": {\n"
     "    \"single\": \"Single tweet strictly under 140 chars\",\n"
     "    \"thread\": [\n"
     "      \"Tweet 1 under 140 chars via " source-tw " by " author-tw "\",\n"
     "      \"Tweet 2 under 140 chars with key takeaway\",\n"
     "      \"Tweet 3 under 140 chars with debate prompt + 'Link in reply'\"\n"
     "    ]\n"
     "  }\n"
     "}")))

(defn build-whatsapp-prompt
  [{:keys [title source-name source-handle text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "Source")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "Craft a WhatsApp Status news update for this piece.\n"
     "- Title: " title "\n"
     "- Publication: " source-name "\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     "CRITICAL LENGTH CONSTRAINT: MUST BE STRICTLY LESS THAN 140 CHARACTERS TOTAL.\n"
     "Punchline headline + 1 micro takeaway + credit via " source-tw ".\n\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"whatsapp_status\": \"Status update strictly under 140 characters\"\n"
     "}")))

(defn build-visual-prompt
  [{:keys [title source-name text]}]
  (let [clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "Create a detailed AI image generation prompt for this news piece:\n"
     "- Title: " title "\n"
     "- Publication: " source-name "\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     "Describe a minimalist, modern editorial graphic capturing the conceptual core of this news. Do not include text in the image.\n\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"image_prompt\": \"Detailed image generation prompt\"\n"
     "}")))

(defn enforce-max-len
  "Guarantees that a string does not exceed max-len characters, trimming cleanly at word boundary if needed."
  [text max-len]
  (let [clean (str/trim (or text ""))]
    (if (<= (count clean) max-len)
      clean
      (let [truncated (subs clean 0 (dec max-len))]
        (if-let [idx (max (or (str/last-index-of truncated " ") -1)
                          (or (str/last-index-of truncated "\n") -1))]
          (if (pos? idx)
            (str/trim (subs truncated 0 idx))
            truncated)
          truncated)))))

(defn sanitize-content-lengths
  "Enforces strict 140 character limit on Twitter and WhatsApp status outputs."
  [content]
  (cond-> content
    (get-in content [:twitter :single]) (update-in [:twitter :single] #(enforce-max-len % 139))
    (get-in content [:twitter :thread]) (update-in [:twitter :thread] (fn [thread] (mapv #(enforce-max-len % 139) (or thread []))))
    (:whatsapp_status content) (update :whatsapp_status #(enforce-max-len % 139))))

(defn generate-channel-content!
  "Calls Gemini API to generate content for a specific channel (:linkedin, :twitter, :whatsapp, :visual)."
  [api-key channel article-data]
  (let [key (or (get-api-key api-key)
                (throw (ex-info "Missing Gemini API Key." {})))
        prompt (case channel
                 :linkedin (build-linkedin-prompt article-data)
                 :twitter (build-twitter-prompt article-data)
                 :whatsapp (build-whatsapp-prompt article-data)
                 :visual (build-visual-prompt article-data)
                 (throw (ex-info (str "Unknown channel: " channel) {:channel channel})))
        url (str "https://generativelanguage.googleapis.com/v1beta/models/" (get-model :content) ":generateContent?key=" key)
        payload {:contents [{:parts [{:text prompt}]}]
                 :generationConfig {:response_mime_type "application/json"
                                    :temperature 0.7}}
        resp (http/post url {:headers {"Content-Type" "application/json"}
                             :body (json/generate-string payload)})]
    (when-not (= 200 (:status resp))
      (throw (ex-info (str "Gemini API error (" (:status resp) "): " (:body resp))
                      {:status (:status resp) :body (:body resp)})))
    (let [body (json/parse-string (:body resp) true)
          raw-text (get-in body [:candidates 0 :content :parts 0 :text])]
      (if (str/blank? raw-text)
        (throw (ex-info "Empty response from Gemini API" {:body body}))
        (let [parsed (json/parse-string raw-text true)]
          (sanitize-content-lengths parsed))))))

(defn generate-social-content!
  "Calls Gemini API to generate the full promotion bundle, and enforces < 140 char constraints."
  [api-key article-data]
  (let [key (or (get-api-key api-key)
                (throw (ex-info "Missing Gemini API Key. Provide it in UI, via pass GEMINI_API_KEY, or set GEMINI_API_KEY environment variable." {})))
        prompt (build-generation-prompt article-data)
        url (str "https://generativelanguage.googleapis.com/v1beta/models/" (get-model :content) ":generateContent?key=" key)
        payload {:contents [{:parts [{:text prompt}]}]
                 :generationConfig {:response_mime_type "application/json"
                                    :temperature 0.7}}
        resp (http/post url {:headers {"Content-Type" "application/json"}
                             :body (json/generate-string payload)})]
    (when-not (= 200 (:status resp))
      (throw (ex-info (str "Gemini API error (" (:status resp) "): " (:body resp))
                      {:status (:status resp) :body (:body resp)})))
    (let [body (json/parse-string (:body resp) true)
          raw-text (get-in body [:candidates 0 :content :parts 0 :text])]
      (if (str/blank? raw-text)
        (throw (ex-info "Empty response from Gemini API" {:body body}))
        (let [parsed (json/parse-string raw-text true)]
          (sanitize-content-lengths parsed))))))

(defn lookup-social-handles!
  "Uses Gemini to discover verified social handles for an author and publication when not present in metadata."
  [api-key {:keys [author-name source-name]}]
  (let [key (get-api-key api-key)]
    (if (and key (seq (str/trim (or author-name ""))))
      (try
        (let [prompt (str "Identify the official Twitter/X handle and LinkedIn profile name for journalist '" author-name
                          "' who writes for '" source-name "'. "
                          "Respond in JSON ONLY: {\"twitter\": \"@handle or null\", \"linkedin\": \"name or null\", \"confidence\": \"high|low|none\"}")
              url (str "https://generativelanguage.googleapis.com/v1beta/models/" (get-model :handles) ":generateContent?key=" key)
              payload {:contents [{:parts [{:text prompt}]}]
                       :generationConfig {:response_mime_type "application/json"
                                          :temperature 0.2}}
              resp (http/post url {:headers {"Content-Type" "application/json"}
                                   :body (json/generate-string payload)})]
          (if (= 200 (:status resp))
            (let [body (json/parse-string (:body resp) true)
                  raw (get-in body [:candidates 0 :content :parts 0 :text])]
              (when (seq raw)
                (let [data (json/parse-string raw true)]
                  {:twitter (when-let [tw (:twitter data)]
                              (let [c (str/trim tw)]
                                (when (and (seq c) (not= (str/lower-case c) "null"))
                                  (if (str/starts-with? c "@") c (str "@" c)))))
                   :linkedin (when-let [li (:linkedin data)]
                               (let [c (str/trim li)]
                                 (when (and (seq c) (not= (str/lower-case c) "null"))
                                   c)))
                   :confidence (:confidence data)})))
            nil))
        (catch Exception _ nil))
      nil)))

(defn generate-image!
  "Calls Imagen 3 via Google Generative AI REST API."
  [api-key prompt output-dir]
  (fs/create-dirs output-dir)
  (let [img-id (str (java.util.UUID/randomUUID))
        jpg-file (fs/file output-dir (str img-id ".jpg"))
        key (get-api-key api-key)]
    (if (and key (not (str/blank? prompt)))
      (try
        (let [url (str "https://generativelanguage.googleapis.com/v1beta/models/" (get-model :vision) ":predict?key=" key)
              payload {:instances [{:prompt prompt}]
                       :parameters {:sampleCount 1
                                    :aspectRatio "16:9"
                                    :outputMimeType "image/jpeg"}}
              resp (http/post url {:headers {"Content-Type" "application/json"}
                                   :body (json/generate-string payload)})]
          (if (= 200 (:status resp))
            (let [body (json/parse-string (:body resp) true)
                  b64 (or (get-in body [:predictions 0 :bytesBase64Encoded])
                          (get-in body [:candidates 0 :content :parts 0 :inlineData :data]))]
              (if (seq b64)
                (let [bytes (.decode (java.util.Base64/getDecoder) ^String b64)]
                  (spit jpg-file bytes)
                  (str "/images/" img-id ".jpg"))
                nil))
            nil))
        (catch Exception _
          nil))
      nil)))
