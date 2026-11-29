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
  (str "<distribution_playbook>\n"
       "  <rule name=\"outbound_link_isolation\">\n"
       "    Omit all URLs, hyperlinks, and website addresses from post bodies. ZERO links in body.\n"
       "    The source article URL belongs exclusively in the 'first_comment' payload.\n"
       "  </rule>\n"
       "  <rule name=\"news_to_thesis_structure\">\n"
       "    Line 1-2: Concise news statement + sharp non-obvious analytical takeaway.\n"
       "    Line 3-6: 3 concise bullet points on second-order effects, trade-offs, or structural shifts.\n"
       "    Line 7: Mandatory attribution line directly above final line: 'Via @[Publication], reported by @[Author]'.\n"
       "    Line 8: Debate trigger: Specific binary dilemma or contrarian challenge to drive comments.\n"
       "  </rule>\n"
       "  <rule name=\"algorithmic_intents\">\n"
       "    <intent name=\"comment_driver\">\n"
       "      Formula: [Contrarian stance] -> [Mechanical reason conventional wisdom fails] -> [Attribution] -> [Binary debate question].\n"
       "    </intent>\n"
       "    <intent name=\"save_driver\">\n"
       "      Formula: [Actionable framework title] -> [3 numbered mental model principles] -> [Attribution] -> [1-line execution checklist].\n"
       "    </intent>\n"
       "    <intent name=\"repost_driver\">\n"
       "      Formula: [Executive reality check] -> [Striking paradox or asymmetry] -> [Attribution] -> [Actionable punchline peers forward to teams].\n"
       "    </intent>\n"
       "  </rule>\n"
       "</distribution_playbook>"))

(defn build-generation-prompt
  [{:keys [url title source-name source-handle source-linkedin
           author-name author-handle author-linkedin text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "@source")
        source-li (or (not-empty source-linkedin) (not-empty source-name) "Source Publication")
        author-tw (or (not-empty author-handle) (not-empty author-name) "@author")
        author-li (or (not-empty author-linkedin) (not-empty author-name) "Journalist")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "<task>\n"
     "Synthesize high-discovery, zero-click social news campaign bundles for LinkedIn, Twitter (X), and WhatsApp.\n"
     "</task>\n\n"
     "<article>\n"
     "  <title>" title "</title>\n"
     "  <publication name=\"" source-name "\">\n"
     "    <twitter>" source-tw "</twitter>\n"
     "    <linkedin>" source-li "</linkedin>\n"
     "  </publication>\n"
     "  <journalist name=\"" author-name "\">\n"
     "    <twitter>" author-tw "</twitter>\n"
     "    <linkedin>" author-li "</linkedin>\n"
     "  </journalist>\n"
     "  <url>" url "</url>\n"
     "  <excerpt>\n" clean-text "\n  </excerpt>\n"
     "</article>\n\n"
     prompt-guidelines "\n\n"
     "<constraints>\n"
     "  <constraint channel=\"twitter_single\">\n"
     "    Strict length ceiling: LESS THAN 140 CHARACTERS total. Target word budget: strictly 18 to 23 words.\n"
     "    Structure: [Punchy hook] + [Core takeaway] + [Via " source-tw " by " author-tw "] + [Debate prompt]. ZERO links in body.\n"
     "  </constraint>\n"
     "  <constraint channel=\"twitter_thread\">\n"
     "    Mini-thread of EXACTLY 3 tweets. EACH tweet must be strictly LESS THAN 140 CHARACTERS (18-23 words each).\n"
     "    Tweet 1: News hook + attribution (via " source-tw " by " author-tw ").\n"
     "    Tweet 2: Structural implication / second-order effect.\n"
     "    Tweet 3: Contrarian question + 'Link in reply'.\n"
     "  </constraint>\n"
     "  <constraint channel=\"whatsapp_status\">\n"
     "    Strict length ceiling: LESS THAN 140 CHARACTERS total. Target word budget: strictly 16 to 22 words.\n"
     "    Structure: [Punchy headline] + [1 micro takeaway] + [via " source-tw "]. ZERO links in body.\n"
     "  </constraint>\n"
     "  <constraint channel=\"linkedin\">\n"
     "    All 3 variations must include attribution: 'Via @" source-li ", reported by @" author-li "' right above the closing debate trigger. ZERO links in body.\n"
     "  </constraint>\n"
     "</constraints>\n\n"
     "<output_schema format=\"json\">\n"
     "Respond with ONLY a valid JSON object matching this schema:\n"
     "{\n"
     "  \"linkedin\": {\n"
     "    \"comment_driver\": \"Full post matching comment_driver formula. Mandatory credit: 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\",\n"
     "    \"save_driver\": \"Full post matching save_driver formula (checklist/framework). Mandatory credit: 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\",\n"
     "    \"repost_driver\": \"Full post matching repost_driver formula (peer team value). Mandatory credit: 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\"\n"
     "  },\n"
     "  \"first_comment\": \"Source article: " url "\\nFull reporting by " author-li " on " source-li ".\",\n"
     "  \"twitter\": {\n"
     "    \"single\": \"Single tweet strictly 18-23 words under 140 chars: [Hook] + [Takeaway] + via " source-tw " by " author-tw " + [Question]\",\n"
     "    \"thread\": [\n"
     "      \"Tweet 1 (18-23 words): Hook + via " source-tw " by " author-tw "\",\n"
     "      \"Tweet 2 (18-23 words): Second-order consequence\",\n"
     "      \"Tweet 3 (18-23 words): Dilemma question + Link in reply\"\n"
     "    ]\n"
     "  },\n"
     "  \"whatsapp_status\": \"Status update strictly 16-22 words under 140 chars: [Punchline] + [Micro-takeaway] + via " source-tw "\",\n"
     "  \"image_prompt\": \"Editorial graphic prompt: minimalist, modern editorial aesthetic capturing the news concept. Do not include text in image.\"\n"
     "}\n"
     "</output_schema>")))

(defn build-linkedin-prompt
  [{:keys [url title source-name source-linkedin author-name author-linkedin text]}]
  (let [source-li (or (not-empty source-linkedin) (not-empty source-name) "Source Publication")
        author-li (or (not-empty author-linkedin) (not-empty author-name) "Journalist")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "<task>\n"
     "Craft the 3 LinkedIn post variations following the News-to-Thesis playbook.\n"
     "</task>\n\n"
     "<article>\n"
     "  <title>" title "</title>\n"
     "  <publication name=\"" source-name "\" linkedin=\"" source-li "\" />\n"
     "  <journalist name=\"" author-name "\" linkedin=\"" author-li "\" />\n"
     "  <url>" url "</url>\n"
     "  <excerpt>\n" clean-text "\n  </excerpt>\n"
     "</article>\n\n"
     prompt-guidelines "\n\n"
     "<constraints>\n"
     "  All variations must include attribution: 'Via @" source-li ", reported by @" author-li "' right above the closing debate trigger. ZERO links in body.\n"
     "</constraints>\n\n"
     "<output_schema format=\"json\">\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"linkedin\": {\n"
     "    \"comment_driver\": \"Full post following comment_driver formula. Credit line 'Via @" source-li ", reported by @" author-li "' right above debate trigger question. ZERO links in body.\",\n"
     "    \"save_driver\": \"Full post following save_driver formula (checklist/framework). Credit line 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\",\n"
     "    \"repost_driver\": \"Full concise post framed for peer reposting. Credit line 'Via @" source-li ", reported by @" author-li "'. ZERO links in body.\"\n"
     "  },\n"
     "  \"first_comment\": \"Source article: " url "\\nFull reporting by @" author-li " on @" source-li ".\"\n"
     "}\n"
     "</output_schema>")))

(defn build-twitter-prompt
  [{:keys [title source-name source-handle author-name author-handle text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "@source")
        author-tw (or (not-empty author-handle) (not-empty author-name) "@author")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "<task>\n"
     "Craft a punchy single tweet and an exact 3-tweet mini-thread for Twitter (X).\n"
     "</task>\n\n"
     "<article>\n"
     "  <title>" title "</title>\n"
     "  <publication name=\"" source-name "\" twitter=\"" source-tw "\" />\n"
     "  <journalist name=\"" author-name "\" twitter=\"" author-tw "\" />\n"
     "  <excerpt>\n" clean-text "\n  </excerpt>\n"
     "</article>\n\n"
     "<constraints>\n"
     "  <constraint name=\"single_tweet\">\n"
     "    Strict length ceiling: LESS THAN 140 CHARACTERS total. Target word budget: strictly 18 to 23 words.\n"
     "    Structure: [Punchy hook] + [Takeaway] + [via " source-tw " by " author-tw "] + [Short question]. ZERO links.\n"
     "  </constraint>\n"
     "  <constraint name=\"thread\">\n"
     "    EXACTLY 3 tweets. Each tweet must be strictly LESS THAN 140 CHARACTERS (18-23 words each).\n"
     "    Tweet 1: Hook & attribution (via " source-tw " by " author-tw ").\n"
     "    Tweet 2: Underlying trade-off / key takeaway.\n"
     "    Tweet 3: Contrarian question + 'Link in reply'.\n"
     "  </constraint>\n"
     "</constraints>\n\n"
     "<output_schema format=\"json\">\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"twitter\": {\n"
     "    \"single\": \"Single tweet strictly 18-23 words under 140 chars: Hook + takeaway + via " source-tw " by " author-tw " + question\",\n"
     "    \"thread\": [\n"
     "      \"Tweet 1 (18-23 words): Hook + via " source-tw " by " author-tw "\",\n"
     "      \"Tweet 2 (18-23 words): Key takeaway\",\n"
     "      \"Tweet 3 (18-23 words): Debate prompt + 'Link in reply'\"\n"
     "    ]\n"
     "  }\n"
     "}\n"
     "</output_schema>")))

(defn build-whatsapp-prompt
  [{:keys [title source-name source-handle text]}]
  (let [source-tw (or (not-empty source-handle) (not-empty source-name) "Source")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "<task>\n"
     "Craft an ultra-dense WhatsApp Status news update.\n"
     "</task>\n\n"
     "<article>\n"
     "  <title>" title "</title>\n"
     "  <publication name=\"" source-name "\" handle=\"" source-tw "\" />\n"
     "  <excerpt>\n" clean-text "\n  </excerpt>\n"
     "</article>\n\n"
     "<constraints>\n"
     "  Strict length ceiling: LESS THAN 140 CHARACTERS total. Target word budget: strictly 16 to 22 words.\n"
     "  Structure: [Punchline headline] + [1 micro takeaway] + [via " source-tw "]. ZERO links.\n"
     "</constraints>\n\n"
     "<output_schema format=\"json\">\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"whatsapp_status\": \"Status update strictly 16-22 words under 140 chars with punchline and credit.\"\n"
     "}\n"
     "</output_schema>")))

(defn build-visual-prompt
  [{:keys [title source-name text]}]
  (let [clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "<task>\n"
     "Create a detailed text-to-image prompt for Imagen 3 capturing the editorial core of this news.\n"
     "</task>\n\n"
     "<article>\n"
     "  <title>" title "</title>\n"
     "  <publication>" source-name "</publication>\n"
     "  <excerpt>\n" clean-text "\n  </excerpt>\n"
     "</article>\n\n"
     "<visual_guidelines>\n"
     "  Aesthetic: Minimalist, modern editorial magazine illustration. Conceptual, metaphorical visual capturing the core tension of the news.\n"
     "  Negative constraint: Do not describe or include any text, typography, alphabets, or numbers inside the image.\n"
     "  Composition: Clean focal point, 16:9 cinematic aspect ratio, sophisticated color palette.\n"
     "</visual_guidelines>\n\n"
     "<output_schema format=\"json\">\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"image_prompt\": \"Detailed text-to-image prompt adhering to the visual guidelines.\"\n"
     "}\n"
     "</output_schema>")))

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
