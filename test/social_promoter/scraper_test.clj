(ns social-promoter.scraper-test
  (:require [clojure.test :refer [deftest is testing]]
            [social-promoter.scraper :as scraper]))

(deftest test-url-normalization
  (testing "Strips tracking parameters and trailing slash"
    (is (= "https://example.com/article/1"
           (scraper/normalize-url "https://example.com/article/1/?utm_source=twitter&utm_medium=social&utm_campaign=winter")))
    (is (= "https://example.com/article/1"
           (scraper/normalize-url "https://example.com/article/1/")))
    (is (= "https://example.com/article/1?id=42"
           (scraper/normalize-url "https://example.com/article/1?id=42&fbclid=abc12345"))))

  (testing "Domain extraction"
    (is (= "example.com" (scraper/extract-domain "https://www.example.com/article/1")))
    (is (= "indianexpress.com" (scraper/extract-domain "https://indianexpress.com/article/cities/delhi/123/")))
    (is (= "thehindu.com" (scraper/extract-domain "http://thehindu.com")))))

(deftest test-html-metadata-extraction
  (let [sample-html "
    <!DOCTYPE html>
    <html>
      <head>
        <link rel=\"canonical\" href=\"https://technologyreview.com/quantum-breakthrough/\" />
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
    (testing "Extracts metadata correctly and canonical URL"
      (let [parsed (scraper/parse-html sample-html "https://technologyreview.com/quantum-breakthrough/?utm_source=test")]
        (is (= "https://technologyreview.com/quantum-breakthrough" (:canonical-url parsed)))
        (is (= "Quantum Computing Breakthrough at MIT" (:title parsed)))
        (is (= "MIT Technology Review" (:source-name parsed)))
        (is (= "@techreview" (:source-handle parsed)))
        (is (= "Gideon Lichfield" (:author-name parsed)))
        (is (= "@glichfield" (:author-handle parsed)))
        (is (.contains (:text parsed) "1000-qubit coherent system"))))))

(deftest test-ld-json-extraction-and-multiplatform-handles
  (let [sample-html "
    <!DOCTYPE html>
    <html>
      <head>
        <script type=\"application/ld+json\">
          {\"@type\":\"NewsArticle\",
           \"headline\":\"India Wins Venice Biennale\",
           \"author\":[{\"@type\":\"Person\",
                        \"name\":\"Trisha Mukherjee\",
                        \"sameAs\":[\"https://twitter.com/trishamukherjee\", \"https://www.linkedin.com/in/trishamukherjee/\"]}],
           \"publisher\":{\"@type\":\"NewsMediaOrganization\",
                          \"name\":\"The Indian Express\",
                          \"sameAs\":[\"https://twitter.com/IndianExpress\", \"https://www.linkedin.com/company/indian-express/\"]}}
        </script>
      </head>
      <body>
        <p>A major milestone was achieved as India won the top award at the Venice Biennale.</p>
      </body>
    </html>"]
    (testing "Extracts author, publisher, and both Twitter + LinkedIn handles"
      (let [parsed (scraper/parse-html sample-html "https://indianexpress.com/article/123")]
        (is (= "India Wins Venice Biennale" (:title parsed)))
        (is (= "Trisha Mukherjee" (:author-name parsed)))
        (is (= "@trishamukherjee" (:author-handle parsed)))
        (is (= "trishamukherjee" (:author-linkedin parsed)))
        (is (= "The Indian Express" (:source-name parsed)))
        (is (= "@IndianExpress" (:source-handle parsed)))
        (is (= "indian-express" (:source-linkedin parsed)))))))

(deftest test-fallback-handles
  (let [html-no-handles "<html><head><title>Some News</title></head><body><p>Article body long enough to qualify as text content here.</p></body></html>"]
    (let [parsed (scraper/parse-html html-no-handles "https://example.com/news/1")]
      (is (= "Some News" (:title parsed)))
      (is (string? (:source-handle parsed)))
      (is (.startsWith (:source-handle parsed) "@")))))
