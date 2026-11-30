(ns social-promoter.views.components
  (:require [clojure.string :as str]
            [social-promoter.views.common :as common]))

(defn handle-row-component
  [{:keys [id name domain publication twitter_handle linkedin_tag verified_by updated_at]} entity-type]
  [:tr {:id (str "handle-row-" id)}
   [:td
    [:div.entity-name-cell
     [:strong name]
     (common/verification-badge verified_by)]]
   (if (= entity-type "journalist")
     [:td.text-muted (or publication "—")]
     [:td
      (if (seq domain)
        [:a.check-link {:href (str "https://" domain) :target "_blank" :rel "noopener noreferrer" :title (str "Visit " domain)}
         (str "🌐 " domain " ↗")]
        [:span.text-muted "—"])])
   [:td
    (if (seq twitter_handle)
      [:div.link-cell
       [:code twitter_handle]
       (common/test-link (str "https://x.com/" (str/replace twitter_handle #"^@" "")) "X")]
      [:span.text-muted "—"])]
   [:td
    (if (seq linkedin_tag)
      [:div.link-cell
       [:span linkedin_tag]
       (common/test-link (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or linkedin_tag name) "UTF-8")) "LinkedIn")]
      [:span.text-muted "—"])]
   [:td.text-muted.text-sm
    (if updated_at (subs (str updated_at) 0 (min 10 (count (str updated_at)))) "—")]
   [:td.actions-cell
    [:button.btn.btn-xs.btn-secondary
     {:hx-get (str "/directory/handles/" id "/edit?entity-type=" entity-type)
      :hx-target (str "#handle-row-" id)
      :hx-swap "outerHTML"}
     "Edit"]
    [:button.btn.btn-xs.btn-danger
     {:hx-delete (str "/directory/handles/" id)
      :hx-target (str "#handle-row-" id)
      :hx-swap "outerHTML"
      :hx-confirm (str "Are you sure you want to delete " name "?")}
     "×"]]])

(defn handle-edit-row-component
  [{:keys [id name domain publication twitter_handle linkedin_tag]} entity-type]
  [:tr.edit-row {:id (str "handle-row-" id)}
   [:input {:type "hidden" :name "entity-type" :value entity-type}]
   [:td
    [:input.form-input.input-sm {:type "text" :name "name" :value (or name "") :required true}]]
   (if (= entity-type "journalist")
     [:td
      [:input.form-input.input-sm {:type "text" :name "publication" :value (or publication "") :placeholder "Publication"}]]
     [:td
      [:input.form-input.input-sm {:type "text" :name "domain" :value (or domain "") :placeholder "e.g. indianexpress.com"}]])
   [:td
    [:input.form-input.input-sm {:type "text" :name "twitter-handle" :value (or twitter_handle "") :placeholder "@handle"}]]
   [:td
    [:input.form-input.input-sm {:type "text" :name "linkedin-tag" :value (or linkedin_tag "") :placeholder "LinkedIn Tag"}]]
   [:td {:colspan 2}
    [:div.edit-actions
     [:button.btn.btn-xs.btn-primary
      {:hx-post (str "/directory/handles/" id)
       :hx-include (str "#handle-row-" id " input")
       :hx-target (str "#handle-row-" id)
       :hx-swap "outerHTML"}
      "Save"]
     [:button.btn.btn-xs.btn-secondary
      {:hx-get (str "/directory/handles/" id "/row?entity-type=" entity-type)
       :hx-target (str "#handle-row-" id)
       :hx-swap "outerHTML"}
      "Cancel"]]]])

(defn history-row-component
  [{:keys [id title url canonical_url source_name author_name image_path created_at]}]
  [:tr {:id (str "history-row-" id)}
   [:td {:style "width: 50px; text-align: center;"}
    (if (and image_path (seq image_path))
      [:img.history-thumb {:src image_path :alt "Thumbnail"}]
      [:span.thumb-fallback "🎨"])]
   [:td
    [:div.entity-name-cell
     [:strong.history-title-text (or title "Untitled Campaign")]
     [:div.text-muted.text-sm
      (or source_name "Source")
      (when (seq author_name) (str " • " author_name))]]]
   [:td
    (let [target-url (or canonical_url url)]
      [:a.domain-pill {:href target-url :target "_blank" :rel "noopener noreferrer" :title target-url}
       [:span.domain-name (common/extract-domain target-url)]
       [:span.external-arrow " ↗"]])]
   [:td.text-muted.text-sm
    (if created_at (subs (str created_at) 0 (min 16 (count (str created_at)))) "—")]
   [:td.actions-cell
    [:button.btn.btn-xs.btn-primary
     {:hx-get (str "/promotions/" id "/open")
      :hx-target "#main-container"
      :hx-swap "outerHTML"}
     "Open in Generator ➔"]
    [:button.btn.btn-xs.btn-danger
     {:hx-delete (str "/promotions/" id)
      :hx-target (str "#history-row-" id)
      :hx-swap "outerHTML"
      :hx-confirm "Delete this generated campaign from history?"}
     "×"]]])

(defn history-item-component
  [{:keys [id title source_name author_name created_at]}]
  [:div.history-item {:id (str "history-item-" id)}
   [:div.history-info
    {:hx-get (str "/promotions/" id)
     :hx-target "#results-container"
     :hx-indicator "#loading-spinner"
     :style "cursor: pointer;"}
    [:div.history-title (or title "Untitled Article")]
    [:div.history-meta
     [:span.meta-source (or source_name "Source")]
     (when (seq author_name)
       [:span.meta-author (str " • " author_name)])
     [:span.meta-date (str " • " (subs (str created_at) 0 (min 10 (count (str created_at)))))]]]
   [:button.btn-delete
    {:hx-delete (str "/promotions/" id)
     :hx-target (str "#history-item-" id)
     :hx-swap "outerHTML"
     :title "Delete item"}
    "×"]])

(defn history-list-component
  [items]
  [:div#history-list.history-list
   (if (seq items)
     (for [item items]
       (history-item-component item))
     [:div.empty-state "No promotions saved yet. Fetch an article and generate to create one!"])])

(defn article-form-component
  [{:keys [url canonical-url title source-name source-handle source-linkedin source-verified-by
           author-name author-handle author-linkedin author-verified-by text error]}]
  (let [has-metadata? (boolean (or (seq title) (seq url)))]
    [:div#article-form-wrapper
     (when error
       [:div.alert.alert-error
        [:strong "Note: "] error])

     (if-not has-metadata?
       ;; Clean zero-state prompt when no article URL has been fetched yet
       [:div.zero-state-banner
        [:div.zero-state-icon "⚡"]
        [:div.zero-state-content
         [:h4 "Ready to Forge Campaign"]
         [:p "Enter an article URL above to auto-extract publication handles, journalist credentials, and verified article excerpts."]]]

       ;; When article data is loaded:
       [:div.metadata-loaded-container
        ;; 1. Compact Editorial Summary Card
        [:div.metadata-summary-card
         [:div.summary-header
          [:div.summary-title-col
           [:h3.summary-article-title (or title "Untitled Article")]
           [:div.summary-badges-row
            (when (seq source-name)
              [:span.summary-chip
               [:strong source-name]
               (common/verification-badge source-verified-by)])
            (when (seq author-name)
              [:span.summary-chip
               [:span "By " (or author-name "Author")]
               (common/verification-badge author-verified-by)])
            (when (seq text)
              [:span.summary-chip.chip-dim
               (str (count (str/split (str/trim text) #"\s+")) " words")])]]
          [:div.summary-actions
           [:button.btn.btn-xs.btn-secondary.btn-toggle-edit
            {:type "button"
             :onclick "document.getElementById('metadata-editor-drawer').classList.toggle('open');"}
            "✎ Edit Details"]]]]

        ;; 2. Collapsible Full Editor Drawer (inputs stay in DOM for form submission)
        [:div#metadata-editor-drawer.metadata-editor-drawer
         [:div.drawer-content
          [:input {:type "hidden" :name "canonical-url" :value (or canonical-url url "")}]

          [:div.grid-2
           [:div.form-group
            [:label {:for "input-title"} "Article Title"]
            [:input#input-title.form-input {:type "text" :name "title" :value (or title "") :placeholder "Title of the news piece"}]]
           [:div.form-group
            [:label {:for "input-url"} "Article URL (For First-Comment Link)"]
            [:input#input-url.form-input {:type "url" :name "url" :value (or url "") :placeholder "https://..."}]
            (when (and canonical-url (not= canonical-url url))
              [:small.meta-info (str "Canonical: " canonical-url)])]]

          [:div.grid-3
           [:div.form-group
            [:div.label-row
             [:label {:for "input-source-name"} "News Publication"]
             (common/verification-badge source-verified-by)]
            [:input#input-source-name.form-input {:type "text" :name "source-name" :value (or source-name "") :placeholder "e.g. The Indian Express"}]]
           [:div.form-group
            [:div.label-row
             [:label {:for "input-source-handle"} "Publication Twitter Handle"]
             (common/test-link (when (seq source-handle) (str "https://x.com/" (str/replace source-handle #"^@" ""))) "X")]
            [:input#input-source-handle.form-input {:type "text" :name "source-handle" :value (or source-handle "") :placeholder "e.g. @IndianExpress"}]]
           [:div.form-group
            [:div.label-row
             [:label {:for "input-source-linkedin"} "Publication LinkedIn Tag"]
             (common/test-link (when (seq source-name) (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or source-linkedin source-name) "UTF-8"))) "LinkedIn")]
            [:input#input-source-linkedin.form-input {:type "text" :name "source-linkedin" :value (or source-linkedin "") :placeholder "e.g. Indian Express"}]]]

          [:div.grid-3
           [:div.form-group
            [:div.label-row
             [:label {:for "input-author-name"} "Journalist / Author"]
             (common/verification-badge author-verified-by)]
            [:input#input-author-name.form-input {:type "text" :name "author-name" :value (or author-name "") :placeholder "e.g. Trisha Mukherjee"}]]
           [:div.form-group
            [:div.label-row
             [:label {:for "input-author-handle"} "Journalist Twitter Handle"]
             (common/test-link (when (seq author-handle) (str "https://x.com/" (str/replace author-handle #"^@" ""))) "X")]
            [:input#input-author-handle.form-input {:type "text" :name "author-handle" :value (or author-handle "") :placeholder "e.g. @Trisha_Mukherjee"}]]
           [:div.form-group
            [:div.label-row
             [:label {:for "input-author-linkedin"} "Journalist LinkedIn Tag"]
             (common/test-link (when (seq author-name) (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or author-linkedin author-name) "UTF-8"))) "LinkedIn")]
            [:input#input-author-linkedin.form-input {:type "text" :name "author-linkedin" :value (or author-linkedin "") :placeholder "e.g. Trisha Mukherjee"}]]]

          [:details.form-accordion
           [:summary.accordion-summary
            [:span.summary-title "📄 Raw Article Excerpt (Optional)"]
            [:span.summary-badge (if (seq text) (str (count (str/split (str/trim text) #"\s+")) " words") "Expand to edit")]]
           [:div.accordion-content
            [:textarea#input-text.form-textarea
             {:name "text" :rows "4" :placeholder "Key paragraphs or full text of the article..."}
             (or text "")]]]]]

        ;; 3. Prominent Action Bar directly below summary card
        [:div.action-bar
         [:button.btn.btn-primary
          {:type "submit"
           :hx-post "/generate"
           :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
           :hx-target "#results-container"
           :hx-indicator "#loading-spinner"}
          "⚡ Generate Multi-Platform Promotions & Visual"]]])]))
