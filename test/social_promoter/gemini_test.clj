(ns social-promoter.gemini-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.gemini :as gemini]))

(deftest test-prompt-construction
  (testing "Prompt contains key article details and guideline enforcement"
    (let [prompt (gemini/build-generation-prompt
                  {:url "https://news.ycombinator.com"
                   :title "Breakthrough in AI Memory"
                   :source-name "TechCrunch"
                   :source-handle "@techcrunch"
                   :author-name "Alice Smith"
                   :author-handle "@alicesmith"
                   :text "Researchers have uncovered a novel way to reduce LLM memory footprint."})]
      (is (str/includes? prompt "Breakthrough in AI Memory"))
      (is (str/includes? prompt "TechCrunch"))
      (is (str/includes? prompt "@techcrunch"))
      (is (str/includes? prompt "@alicesmith"))
      (is (str/includes? prompt "ZERO links in body"))
      (is (str/includes? prompt "Via @techcrunch, reported by @alicesmith"))
      (is (str/includes? prompt "comment_driver"))
      (is (str/includes? prompt "save_driver"))
      (is (str/includes? prompt "repost_driver"))
      (is (str/includes? prompt "first_comment")))))

(deftest test-get-api-key-resolution
  (testing "Explicit override takes priority"
    (is (= "test-key-123" (gemini/get-api-key "test-key-123")))))
