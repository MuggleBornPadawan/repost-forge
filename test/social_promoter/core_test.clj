(ns social-promoter.core-test
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [social-promoter.core :as core]
            [social-promoter.db :as db]))

(deftest test-get-params
  (testing "Parses query string and body params"
    (let [req {:query-string "a=1&b=hello"
               :body "c=world&d=foo%20bar"}
          params (core/get-params req)]
      (is (= "1" (:a params)))
      (is (= "hello" (:b params)))
      (is (= "world" (:c params)))
      (is (= "foo bar" (:d params))))))

(deftest test-routing
  (testing "GET / returns 200 with HTML dashboard"
    (let [test-db (str (fs/create-temp-file {:prefix "test-core-" :suffix ".sqlite"}))]
      (try
        (db/init-db! test-db)
        (let [resp (core/app {:request-method :get :uri "/"})]
          (is (= 200 (:status resp)))
          (is (str/includes? (:body resp) "Social News Promoter"))
          (is (str/includes? (:body resp) "Fetch Article")))
        (finally
          (fs/delete-if-exists test-db)))))

  (testing "GET static CSS returns 200"
    (let [resp (core/app {:request-method :get :uri "/css/app.css"})]
      (is (= 200 (:status resp)))
      (is (str/includes? (:body resp) "--bg-primary"))))

  (testing "GET static JS returns 200"
    (let [resp (core/app {:request-method :get :uri "/js/app.js"})]
      (is (= 200 (:status resp)))
      (is (str/includes? (:body resp) "copyTextFrom")))))
