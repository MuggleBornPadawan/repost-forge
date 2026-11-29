(ns social-promoter.db-test
  (:require [babashka.fs :as fs]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.db :as db]))

(deftest test-db-crud
  (let [temp-db (str (fs/create-temp-file {:prefix "test-db-" :suffix ".sqlite"}))]
    (try
      (testing "Database initialization"
        (is (true? (db/init-db! temp-db))))

      (testing "Insert and retrieve promotion"
        (let [record {:url "https://example.com/ai-breakthrough"
                      :title "AI Breakthrough Announced"
                      :source-name "Tech Chronicle"
                      :source-handle "@techchronicle"
                      :author-name "Jane Doe"
                      :author-handle "@janedoe"
                      :article-excerpt "A massive new advancement in reasoning models..."
                      :content-json {:linkedin {:comment_driver "Check this out..."}
                                     :twitter {:single "Big AI news..."}
                                     :first_comment "Source: https://example.com"}
                      :image-prompt "Futuristic neural network glowing"
                      :image-path "/images/gen1.png"}
              id (db/save-promotion! temp-db record)]
          (is (pos? id))
          (let [fetched (db/get-promotion temp-db id)]
            (is (= "AI Breakthrough Announced" (:title fetched)))
            (is (= "Tech Chronicle" (:source_name fetched)))
            (is (= "@techchronicle" (:source_handle fetched)))
            (is (= "@janedoe" (:author_handle fetched)))
            (is (= "Check this out..." (get-in fetched [:content :linkedin :comment_driver]))))))

      (testing "List promotions"
        (let [items (db/list-promotions temp-db 10)]
          (is (= 1 (count items)))
          (is (= "AI Breakthrough Announced" (:title (first items))))))

      (testing "Delete promotion"
        (let [items (db/list-promotions temp-db)
              id (:id (first items))]
          (is (true? (db/delete-promotion! temp-db id)))
          (is (nil? (db/get-promotion temp-db id)))
          (is (empty? (db/list-promotions temp-db)))))

      (finally
        (fs/delete-if-exists temp-db)))))
