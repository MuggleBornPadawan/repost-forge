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

(def prompt-guidelines
  (str "Strict LinkedIn news repost guidelines:\n"
       "1. BREAK OUTBOUND LINK PENALTY: Never drop the article URL in the post body. Zero outbound links in body.\n"
       "2. NEWS-TO-THESIS TEMPLATE:\n"
       "   - Hook (Lines 1-2): State news in one short sentence, followed immediately by sharp non-obvious takeaway.\n"
       "   - Breakdown (3-4 bullets): Second-order effects, technical trade-offs, or architectural implications.\n"
       "   - Tag/Credit line: Must include 'Via @Publication, reported by @Author' right above the debate trigger.\n"
       "   - Debate Trigger (Final line): Specific, slightly contrarian claim or binary trade-off question to pull peers into comments.\n"
       "3. THREE HIGH-INTENT ALGORITHMIC TRIGGERS:\n"
       "   - Comment-driver: Clear defensible stance; reasoned disagreement sparks threads.\n"
       "   - Save-driver: Quick reference, before vs after, or 3-point checklist people want to bookmark.\n"
       "   - Repost-driver: Ultra-concise insight peers will hit repost to share with their team.\n"
       "4. FIRST COMMENT:\n"
       "   - Dedicated text containing the source article URL to drop in the first comment."))

(defn build-generation-prompt
  [{:keys [url title source-name source-handle author-name author-handle text]}]
  (let [source-tag (or (not-empty source-handle) (not-empty source-name) "the source publication")
        author-tag (or (not-empty author-handle) (not-empty author-name) "the journalist")
        clean-text (subs (or text "") 0 (min 3500 (count (or text ""))))]
    (str
     "You are an elite B2B and tech social media ghostwriter.\n"
     "Your task is to analyze this news article and craft a complete promotional bundle for LinkedIn, Twitter (X), and WhatsApp Status.\n\n"
     "ARTICLE DETAILS:\n"
     "- Title: " title "\n"
     "- Source Publication: " source-name " (Tag: " source-tag ")\n"
     "- Author / Journalist: " author-name " (Tag: " author-tag ")\n"
     "- URL: " url "\n"
     "- Content Excerpt:\n" clean-text "\n\n"
     "STRICT GUIDELINES:\n"
     prompt-guidelines "\n\n"
     "REQUIREMENTS FOR OUTPUT:\n"
     "Respond with ONLY valid JSON matching this schema:\n"
     "{\n"
     "  \"linkedin\": {\n"
     "    \"comment_driver\": \"Full post text following the News-to-Thesis template. Must include credit line: 'Via " source-tag ", reported by " author-tag "' right above the closing debate trigger question. ZERO links in body.\",\n"
     "    \"save_driver\": \"Full post formatted as a quick reference/framework checklist. Must include credit line: 'Via " source-tag ", reported by " author-tag "'. ZERO links in body.\",\n"
     "    \"repost_driver\": \"Full concise post framed for peer reposting. Must include credit line: 'Via " source-tag ", reported by " author-tag "'. ZERO links in body.\"\n"
     "  },\n"
     "  \"first_comment\": \"Source article: " url "\\nFull reporting by " author-tag " on " source-tag ".\",\n"
     "  \"twitter\": {\n"
     "    \"single\": \"Single punchy tweet (<280 chars) with hook, takeaway, 'via " source-tag " by " author-tag "', and debate trigger. No URL.\",\n"
     "    \"thread\": [\n"
     "      \"Tweet 1: Hook and core announcement via " source-tag " by " author-tag "\",\n"
     "      \"Tweet 2: 3 key second-order implications\",\n"
     "      \"Tweet 3: Debate trigger question + 'Full link in reply'\"\n"
     "    ]\n"
     "  },\n"
     "  \"whatsapp_status\": \"Clean, high-impact mobile status (<600 chars) with key headline, 3 bullet takeaways, and source credit.\",\n"
     "  \"image_prompt\": \"Detailed, modern minimalist editorial graphic prompt capturing the conceptual core of this news (ideal for Imagen generation). Do not include text in the image prompt.\"\n"
     "}")))

(defn generate-social-content!
  "Calls Gemini API to generate the full promotion bundle."
  [api-key article-data]
  (let [key (or (get-api-key api-key)
                (throw (ex-info "Missing Gemini API Key. Provide it in UI, via pass GEMINI_API_KEY, or set GEMINI_API_KEY environment variable." {})))
        prompt (build-generation-prompt article-data)
        url (str "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" key)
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
        (json/parse-string raw-text true)))))

(defn generate-image!
  "Calls Imagen 3 via Google Generative AI REST API."
  [api-key prompt output-dir]
  (fs/create-dirs output-dir)
  (let [img-id (str (java.util.UUID/randomUUID))
        jpg-file (fs/file output-dir (str img-id ".jpg"))
        key (get-api-key api-key)]
    (if (and key (not (str/blank? prompt)))
      (try
        (let [url (str "https://generativelanguage.googleapis.com/v1beta/models/imagen-3.0-generate-002:predict?key=" key)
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
