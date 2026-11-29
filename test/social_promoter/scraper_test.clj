(ns social-promoter.scraper-test
  (:require [clojure.test :refer [deftest is testing]]
            [social-promoter.scraper :as scraper]))

(deftest test-html-metadata-extraction
  (let [sample-html "
    <!DOCTYPE html>
    <html>
      <head>
        <title>Quantum Computing Breakthrough at MIT</title>
        <meta property=\"og:site_name\" content=\"MIT Technology Review\">
        <meta name=\"twitter:site\" content=\"@techreview\">
        <meta name=\"author\" content=\"Gideon Lichfield\">
        <meta name=\"twitter:creator\" content=\"@glichfield\">
      </head>
      <body>
        <article>
          <h1>Quantum Computing Breakthrough at MIT</h1>
          <p>Physicists have demonstrated a reliable 1000-qubit coherent system with zero thermal drift.</p>
          <p>This development fundamentally alters the timeline for cryptographic quantum supremacy.</p>
        </article>
      </body>
    </html>"]
    (testing "Extracts metadata correctly"
      (let [parsed (scraper/parse-html sample-html "https://technologyreview.com/quantum-breakthrough")]
        (is (= "Quantum Computing Breakthrough at MIT" (:title parsed)))
        (is (= "MIT Technology Review" (:source-name parsed)))
        (is (= "@techreview" (:source-handle parsed)))
        (is (= "Gideon Lichfield" (:author-name parsed)))
        (is (= "@glichfield" (:author-handle parsed)))
        (is (.contains (:text parsed) "1000-qubit coherent system"))))))

(deftest test-ld-json-extraction
  (let [sample-html "
    <!DOCTYPE html>
    <html>
      <head>
        <script type=\"application/ld+json\">
          {\"@type\":\"NewsArticle\",
           \"headline\":\"India Wins Venice Biennale\",
           \"author\":[{\"@type\":\"Person\",\"name\":\"Trisha Mukherjee\"}],
           \"publisher\":{\"@type\":\"NewsMediaOrganization\",\"name\":\"The Indian Express\"}}
        </script>
      </head>
      <body>
        <p>A major milestone was achieved as India won the top award at the Venice Biennale.</p>
      </body>
    </html>"]
    (testing "Extracts author and publisher from application/ld+json"
      (let [parsed (scraper/parse-html sample-html "https://indianexpress.com/article/123")]
        (is (= "India Wins Venice Biennale" (:title parsed)))
        (is (= "Trisha Mukherjee" (:author-name parsed)))
        (is (= "@trishamukherjee" (:author-handle parsed)))
        (is (= "The Indian Express" (:source-name parsed)))))))

(deftest test-fallback-handles
  (let [html-no-handles "<html><head><title>Some News</title></head><body><p>Article body long enough to qualify as text content here.</p></body></html>"]
    (let [parsed (scraper/parse-html html-no-handles "https://example.com/news/1")]
      (is (= "Some News" (:title parsed)))
      (is (string? (:source-handle parsed)))
      (is (.startsWith (:source-handle parsed) "@")))))
