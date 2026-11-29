(ns social-promoter.gemini-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.gemini :as gemini]))

(deftest test-prompt-construction
  (testing "Prompt contains key article details, handles, and character constraints"
    (let [prompt (gemini/build-generation-prompt
                  {:url "https://news.ycombinator.com"
                   :title "Breakthrough in AI Memory"
                   :source-name "TechCrunch"
                   :source-handle "@techcrunch"
                   :source-linkedin "techcrunch-media"
                   :author-name "Alice Smith"
                   :author-handle "@alicesmith"
                   :author-linkedin "alice-smith-ai"
                   :text "Researchers have uncovered a novel way to reduce LLM memory footprint."})]
      (is (str/includes? prompt "Breakthrough in AI Memory"))
      (is (str/includes? prompt "TechCrunch"))
      (is (str/includes? prompt "@techcrunch"))
      (is (str/includes? prompt "techcrunch-media"))
      (is (str/includes? prompt "@alicesmith"))
      (is (str/includes? prompt "alice-smith-ai"))
      (is (str/includes? prompt "LESS THAN 140 CHARACTERS"))
      (is (str/includes? prompt "ZERO links in body"))
      (is (str/includes? prompt "Via @techcrunch-media, reported by @alice-smith-ai"))))

  (testing "Channel-specific prompt builders"
    (let [data {:url "https://news.ycombinator.com"
                :title "Breakthrough in AI Memory"
                :source-name "TechCrunch"
                :source-handle "@techcrunch"
                :source-linkedin "techcrunch-media"
                :author-name "Alice Smith"
                :author-handle "@alicesmith"
                :author-linkedin "alice-smith-ai"
                :text "Researchers have uncovered a novel way to reduce LLM memory footprint."}
          li-prompt (gemini/build-linkedin-prompt data)
          tw-prompt (gemini/build-twitter-prompt data)
          wa-prompt (gemini/build-whatsapp-prompt data)
          vis-prompt (gemini/build-visual-prompt data)]
      (is (str/includes? li-prompt "comment_driver"))
      (is (str/includes? li-prompt "save_driver"))
      (is (str/includes? tw-prompt "twitter"))
      (is (str/includes? tw-prompt "thread"))
      (is (str/includes? wa-prompt "whatsapp_status"))
      (is (str/includes? vis-prompt "image_prompt")))))

(deftest test-strict-140-char-enforcement
  (testing "enforce-max-len strictly limits strings to <= 140 chars at word boundary"
    (let [long-text "India's Venice Biennale pavilion just clinched the prestigious Visitors' Lions award! This win signals a powerful democratization of global art criticism. Thoughts? Via @IE by @Author"
          trimmed (gemini/enforce-max-len long-text 139)]
      (is (<= (count trimmed) 139))
      (is (not (str/ends-with? trimmed " ")))
      (is (str/includes? trimmed "India's Venice Biennale pavilion"))))

  (testing "sanitize-content-lengths limits twitter and whatsapp status"
    (let [bundle {:twitter {:single (apply str (repeat 200 "a "))
                            :thread [(apply str (repeat 180 "b "))
                                     (apply str (repeat 190 "c "))]}
                  :whatsapp_status (apply str (repeat 250 "w "))}
          sanitized (gemini/sanitize-content-lengths bundle)]
      (is (<= (count (get-in sanitized [:twitter :single])) 139))
      (is (<= (count (first (get-in sanitized [:twitter :thread]))) 139))
      (is (<= (count (second (get-in sanitized [:twitter :thread]))) 139))
      (is (<= (count (:whatsapp_status sanitized)) 139)))))

(deftest test-get-api-key-resolution
  (testing "Explicit override takes priority"
    (is (= "test-key-123" (gemini/get-api-key "test-key-123")))))

(deftest test-model-configuration
  (testing "Default model configuration"
    (gemini/reset-models!)
    (is (= "gemini-flash-latest" (gemini/get-model :content)))
    (is (= "gemini-flash-lite-latest" (gemini/get-model :handles)))
    (is (= "imagen-3.0-generate-002" (gemini/get-model :vision)))
    (let [cfg (gemini/get-model-config)]
      (is (= "gemini-flash-latest" (:content cfg)))
      (is (= "gemini-flash-lite-latest" (:handles cfg)))
      (is (= "imagen-3.0-generate-002" (:vision cfg)))))

  (testing "Runtime model overrides"
    (try
      (gemini/set-model! :content "gemini-3-flash-preview")
      (gemini/set-model! :handles "gemini-2.5-flash-lite")
      (is (= "gemini-3-flash-preview" (gemini/get-model :content)))
      (is (= "gemini-2.5-flash-lite" (gemini/get-model :handles)))
      (finally
        (gemini/reset-models!)))
    (is (= "gemini-flash-latest" (gemini/get-model :content)))))
