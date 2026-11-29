(ns run-tests
  (:require [clojure.test :as t]
            [social-promoter.core-test]
            [social-promoter.db-test]
            [social-promoter.gemini-test]
            [social-promoter.integration-test]
            [social-promoter.scraper-test]))

(let [res (t/run-tests 'social-promoter.db-test
                       'social-promoter.scraper-test
                       'social-promoter.gemini-test
                       'social-promoter.core-test
                       'social-promoter.integration-test)]
  (when (pos? (+ (:fail res) (:error res)))
    (System/exit 1)))
