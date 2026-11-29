(ns social-promoter.integration-test
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.core :as core]
            [social-promoter.db :as db]
            [social-promoter.gemini :as gemini]))

(deftest test-end-to-end-pipeline
  (let [temp-db (str (fs/create-temp-file {:prefix "test-e2e-" :suffix ".sqlite"}))]
    (try
      (db/init-db! temp-db)

      (testing "1. Fetch article with empty URL returns friendly error"
        (let [resp (core/handle-fetch-article {:body "url="})]
          (is (= 200 (:status resp)))
          (is (str/includes? (:body resp) "Please provide a valid article URL."))))

      (testing "2. Generate social content and verify DB storage & view rendering"
        (with-redefs [gemini/generate-social-content!
                      (fn [_api-key _article-data]
                        {:linkedin {:comment_driver "SpaceX Starship just landed. Everyone is watching the booster, but the real breakthrough is launch economics.\n\n- 10x cost reduction\n- Reusability cycle shortened to hours\n- Heavy payload orbital mechanics\n\nVia @arstechnica, reported by @SciGuySpace\n\nIs traditional expendable rocketry dead, or does national security still require redundant legacy architectures?"
                                    :save_driver "STARSHIP V5 CHECKLIST:\n1. Raptor 3 hot-staging\n2. Mechazilla catch arms\n3. Full thermal tile validation\n\nVia @arstechnica, reported by @SciGuySpace"
                                    :repost_driver "The Starship catch wasn't just a flight test—it was an inflection point for the launch industry.\n\nVia @arstechnica, reported by @SciGuySpace"}
                         :first_comment "Source article: https://arstechnica.com/space/starship-5\nFull reporting by @SciGuySpace on @arstechnica."
                         :twitter {:single "Starship V5 caught by Mechazilla arms. Full paradigm shift for space logistics. via @arstechnica by @SciGuySpace. Are expendable rockets history?"
                                   :thread ["1/3 Starship V5 launch test success via @arstechnica by @SciGuySpace"
                                            "2/3 The real shift is 10x turnaround speed and orbital refueling."
                                            "3/3 Is this the end of single-use rockets? Debate in comments."]}
                         :whatsapp_status "🚀 SpaceX Starship V5 Test\n• Booster caught by mechanical arms\n• 10x cost reduction targeted\n• Full reusability imminent\n\nSource: Ars Technica / Eric Berger"
                         :image_prompt "Dramatic cinematic photo of a giant steel rocket being caught mid-air by mechanical launch tower arms at dawn."})
                      gemini/generate-image!
                      (fn [_api-key _prompt _dir]
                        "/images/mock-visual.jpg")
                      core/default-db-path
                      temp-db]
          (let [post-body "title=SpaceX+Starship+Test&url=https%3A%2F%2Farstechnica.com%2Fspace%2Fstarship-5&source-name=Ars+Technica&source-handle=%40arstechnica&author-name=Eric+Berger&author-handle=%40SciGuySpace&text=Full+article+content+about+the+booster+catch."
                resp (core/handle-generate {:body post-body})]
            (is (= 200 (:status resp)))
            (let [body (:body resp)]
              ;; Check LinkedIn News-to-Thesis compliance
              (is (str/includes? body "Comment Driver"))
              (is (str/includes? body "Save Driver"))
              (is (str/includes? body "Repost Driver"))
              (is (str/includes? body "Via @arstechnica, reported by @SciGuySpace"))
              (is (str/includes? body "Source article: https://arstechnica.com/space/starship-5"))
              ;; Check Twitter compliance
              (is (str/includes? body "Single Post (<280 Chars)"))
              (is (str/includes? body "Mini-Thread (3 Tweets)"))
              ;; Check WhatsApp status
              (is (str/includes? body "WhatsApp Status Update"))
              ;; Check Image visual preview & prompt
              (is (str/includes? body "/images/mock-visual.jpg"))
              (is (str/includes? body "Dramatic cinematic photo"))
              ;; Check Out-of-band swap for history
              (is (str/includes? body "hx-swap-oob=\"innerHTML\""))))))

      (testing "3. History lists the newly created promotion"
        (with-redefs [core/default-db-path temp-db]
          (let [promos (db/list-promotions temp-db)]
            (is (= 1 (count promos)))
            (let [item (first promos)]
              (is (= "SpaceX Starship Test" (:title item)))
              (is (= "@arstechnica" (:source_handle item)))
              (is (= "@SciGuySpace" (:author_handle item)))))))

      (testing "4. View and delete past promotion"
        (with-redefs [core/default-db-path temp-db]
          (let [item (first (db/list-promotions temp-db))
                id (:id item)
                get-resp (core/handle-get-promotion (str id))]
            (is (= 200 (:status get-resp)))
            (is (str/includes? (:body get-resp) "SpaceX Starship Test"))
            ;; Delete
            (let [del-resp (core/handle-delete-promotion (str id))]
              (is (= 200 (:status del-resp)))
              (is (empty? (db/list-promotions temp-db)))))))

      (finally
        (fs/delete-if-exists temp-db)))))
