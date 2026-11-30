(ns social-promoter.views.common
  (:require [clojure.string :as str]))

(defn verification-badge
  [verified-by]
  (case verified-by
    "metadata" [:span.badge.badge-success {:title "Extracted directly from official publisher tags"} "✓ Official"]
    "saved"    [:span.badge.badge-purple {:title "Recalled from your saved directory"} "★ Saved in DB"]
    "ai"       [:span.badge.badge-blue {:title "Discovered by Gemini AI lookup"} "✦ AI Verified"]
    "inferred" [:span.badge.badge-amber {:title "Heuristic fallback, please verify"} "⚠ Inferred"]
    [:span.badge "—"]))

(defn extract-domain
  [url-str]
  (try
    (let [uri (java.net.URI. (or url-str ""))
          host (.getHost uri)]
      (if (seq host)
        (str/replace host #"^www\." "")
        (or url-str "Source")))
    (catch Exception _
      (or url-str "Source"))))

(defn test-link
  [url label]
  (when (seq url)
    [:a.check-link {:href url :target "_blank" :rel "noopener noreferrer" :title (str "Verify on " label)}
     (str "↗ " label)]))

(defn copy-button
  [target-id label]
  [:button.btn-copy
   {:type "button"
    :onclick (str "copyTextFrom('" target-id "', this)")}
   [:span.icon "📋"]
   [:span.btn-text (or label "Copy")]])

(defn copy-card
  [{:keys [id title badge content subtext button-label char-limit platform author-name]}]
  (let [c-count (count (or content ""))
        limit-badge (when char-limit
                      [:span.badge {:class (if (<= c-count char-limit) "badge-success" "badge-danger")}
                       (str c-count " / " char-limit " chars")])]
    [:div.card.content-card.social-post-card {:class (when platform (str "platform-" platform))}
     [:div.card-header
      [:div.title-row
       [:h4.card-title title]
       [:div.badge-group
        (when badge [:span.badge badge])
        limit-badge]]
      (when subtext [:p.card-subtext subtext])]
     [:div.card-body
      [:div.post-simulation-header
       [:div.sim-avatar {:class (or platform "default")}
        (case platform
          "linkedin" "in"
          "twitter" "𝕏"
          "whatsapp" "💬"
          "👤")]
       [:div.sim-author-meta
        [:div.sim-author-name
         [:strong (or author-name "Social Forge")]
         (when (= platform "linkedin") [:span.sim-submeta " • 1st • Just now • 🌐"])
         (when (= platform "twitter") [:span.sim-submeta " • Just now"])]
        (when (= platform "linkedin")
          [:div.sim-byline "Editorial Post • Zero-Click Playbook"])]]
      [:pre.text-box.post-body {:id id} content]]
     [:div.card-footer
      (copy-button id (or button-label "Copy to Clipboard"))]]))
