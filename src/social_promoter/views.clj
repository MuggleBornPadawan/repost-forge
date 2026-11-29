(ns social-promoter.views
  (:require [clojure.string :as str]
            [hiccup.core :as h]))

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

(defn handle-row-component
  [{:keys [id name domain publication twitter_handle linkedin_tag verified_by updated_at]} entity-type]
  [:tr {:id (str "handle-row-" id)}
   [:td
    [:div.entity-name-cell
     [:strong name]
     (verification-badge verified_by)]]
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
       (test-link (str "https://x.com/" (str/replace twitter_handle #"^@" "")) "X")]
      [:span.text-muted "—"])]
   [:td
    (if (seq linkedin_tag)
      [:div.link-cell
       [:span linkedin_tag]
       (test-link (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or linkedin_tag name) "UTF-8")) "LinkedIn")]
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

(defn nav-tabs-component
  [{:keys [active-tab history-count journalist-count publication-count]}]
  [:nav.app-tabs
   [:button.tab-btn
    {:class (if (= active-tab :generator) "active" "")
     :hx-get "/tabs/generator"
     :hx-target "#main-container"
     :hx-swap "outerHTML"}
    "⚡ Generator"]
   [:button.tab-btn
    {:class (if (= active-tab :history) "active" "")
     :hx-get "/tabs/history"
     :hx-target "#main-container"
     :hx-swap "outerHTML"}
    "📜 History"
    (when (and history-count (pos? history-count))
      [:span.badge.badge-tab (str history-count)])]
   [:button.tab-btn
    {:class (if (= active-tab :journalists) "active" "")
     :hx-get "/directory/journalists"
     :hx-target "#main-container"
     :hx-swap "outerHTML"}
    "✍️ Journalists"
    (when (and journalist-count (pos? journalist-count))
      [:span.badge.badge-tab (str journalist-count)])]
   [:button.tab-btn
    {:class (if (= active-tab :publications) "active" "")
     :hx-get "/directory/publications"
     :hx-target "#main-container"
     :hx-swap "outerHTML"}
    "📰 Publications"
    (when (and publication-count (pos? publication-count))
      [:span.badge.badge-tab (str publication-count)])]])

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
       [:span.domain-name (extract-domain target-url)]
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

(defn history-view
  [{:keys [items history-count journalist-count publication-count]}]
  [:div#main-container.main-container.single-column
   (nav-tabs-component {:active-tab :history
                        :history-count history-count
                        :journalist-count journalist-count
                        :publication-count publication-count})

   [:div.directory-wrapper
    [:div.card.directory-table-card
     [:div.card-header
      [:h3.card-title "Campaign History"]
      [:p.card-subtext "All generated promotions stored in your local SQLite database. Click any campaign to restore it in the Generator."]]
     [:div.table-responsive
      [:table.data-table
       [:thead
        [:tr
         [:th {:style "width: 50px;"} "Thumb"]
         [:th "Article & Source"]
         [:th "Source Link"]
         [:th "Generated On"]
         [:th "Actions"]]]
       [:tbody#history-table-body
        (if (seq items)
          (for [item items]
            (history-row-component item))
          [:tr [:td {:colspan 5 :style "text-align: center; color: var(--text-muted); padding: 3rem;"}
                "No campaigns generated yet. Use the Generator tab to create your first promotion!"]])]]]]]])

(defn directory-view
  [{:keys [entity-type items active-tab history-count journalist-count publication-count]}]
  [:div#main-container.main-container.single-column
   (nav-tabs-component {:active-tab active-tab
                        :history-count history-count
                        :journalist-count journalist-count
                        :publication-count publication-count})

   [:div.directory-wrapper
    [:div.card.add-handle-card
     [:div.card-header
      [:h3.card-title (if (= entity-type "journalist") "Add New Journalist" "Add New Publication")]
      [:p.card-subtext "Saved handles are automatically suggested and populated when fetching news articles."]]
     [:form.add-handle-form
      {:hx-post "/directory/handles"
       :hx-target "#directory-table-body"
       :hx-swap "afterbegin"}
      [:input {:type "hidden" :name "entity-type" :value entity-type}]
      [:div.grid-4
       [:div.form-group
        [:label "Name"]
        [:input.form-input {:type "text" :name "name" :placeholder (if (= entity-type "journalist") "e.g. Trisha Mukherjee" "e.g. The Indian Express") :required true}]]
       (if (= entity-type "journalist")
         [:div.form-group
          [:label "Publication"]
          [:input.form-input {:type "text" :name "publication" :placeholder "e.g. The Indian Express"}]]
         [:div.form-group
          [:label "Website / Domain"]
          [:input.form-input {:type "text" :name "domain" :placeholder "e.g. indianexpress.com"}]])
       [:div.form-group
        [:label "Twitter Handle"]
        [:input.form-input {:type "text" :name "twitter-handle" :placeholder "@handle"}]]
       [:div.form-group
        [:label "LinkedIn Tag / Company"]
        [:input.form-input {:type "text" :name "linkedin-tag" :placeholder "LinkedIn name or slug"}]]]
      [:div {:style "margin-top: 0.5rem; text-align: right;"}
       [:button.btn.btn-primary {:type "submit" :style "width: auto; padding: 0.5rem 1.25rem;"}
        (str "+ Add " (if (= entity-type "journalist") "Journalist" "Publication"))]]]]

    [:div.card.directory-table-card
     [:div.card-header
      [:h3.card-title (if (= entity-type "journalist") "Journalists Directory" "Publications Directory")]
      [:p.card-subtext "Edit or verify social handles. These take precedence during article ingestion."]]
     [:div.table-responsive
      [:table.data-table
       [:thead
        [:tr
         [:th "Name"]
         (if (= entity-type "journalist") [:th "Publication"] [:th "Website / Domain"])
         [:th "Twitter / X"]
         [:th "LinkedIn"]
         [:th "Updated"]
         [:th "Actions"]]]
       [:tbody#directory-table-body
        (if (seq items)
          (for [item items]
            (handle-row-component item entity-type))
          [:tr [:td {:colspan 6 :style "text-align: center; color: var(--text-muted); padding: 2rem;"}
                (str "No " (if (= entity-type "journalist") "journalists" "publications") " saved yet. Add one above or generate a campaign to auto-save!")]])]]]]]])

(defn copy-button
  [target-id label]
  [:button.btn-copy
   {:type "button"
    :onclick (str "copyTextFrom('" target-id "', this)")}
   [:span.icon "📋"]
   [:span.btn-text (or label "Copy")]])

(defn copy-card
  [{:keys [id title badge content subtext button-label char-limit]}]
  (let [c-count (count (or content ""))
        limit-badge (when char-limit
                      [:span.badge {:class (if (<= c-count char-limit) "badge-success" "badge-danger")}
                       (str c-count " / " char-limit " chars")])]
    [:div.card.content-card
     [:div.card-header
      [:div.title-row
       [:h4.card-title title]
       [:div.badge-group
        (when badge [:span.badge badge])
        limit-badge]]
      (when subtext [:p.card-subtext subtext])]
     [:div.card-body
      [:pre.text-box {:id id} content]]
     [:div.card-footer
      (copy-button id (or button-label "Copy to Clipboard"))]]))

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
  [:div#article-form-wrapper
   (when error
     [:div.alert.alert-error
      [:strong "Note: "] error])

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
      (verification-badge source-verified-by)]
     [:input#input-source-name.form-input {:type "text" :name "source-name" :value (or source-name "") :placeholder "e.g. The Indian Express"}]]
    [:div.form-group
     [:div.label-row
      [:label {:for "input-source-handle"} "Publication Twitter Handle"]
      (test-link (when (seq source-handle) (str "https://x.com/" (str/replace source-handle #"^@" ""))) "X")]
     [:input#input-source-handle.form-input {:type "text" :name "source-handle" :value (or source-handle "") :placeholder "e.g. @IndianExpress"}]]
    [:div.form-group
     [:div.label-row
      [:label {:for "input-source-linkedin"} "Publication LinkedIn Tag"]
      (test-link (when (seq source-name) (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or source-linkedin source-name) "UTF-8"))) "LinkedIn")]
     [:input#input-source-linkedin.form-input {:type "text" :name "source-linkedin" :value (or source-linkedin "") :placeholder "e.g. Indian Express"}]]]

   [:div.grid-3
    [:div.form-group
     [:div.label-row
      [:label {:for "input-author-name"} "Journalist / Author"]
      (verification-badge author-verified-by)]
     [:input#input-author-name.form-input {:type "text" :name "author-name" :value (or author-name "") :placeholder "e.g. Trisha Mukherjee"}]]
    [:div.form-group
     [:div.label-row
      [:label {:for "input-author-handle"} "Journalist Twitter Handle"]
      (test-link (when (seq author-handle) (str "https://x.com/" (str/replace author-handle #"^@" ""))) "X")]
     [:input#input-author-handle.form-input {:type "text" :name "author-handle" :value (or author-handle "") :placeholder "e.g. @Trisha_Mukherjee"}]]
    [:div.form-group
     [:div.label-row
      [:label {:for "input-author-linkedin"} "Journalist LinkedIn Tag"]
      (test-link (when (seq author-name) (str "https://www.linkedin.com/search/results/all/?keywords=" (java.net.URLEncoder/encode (or author-linkedin author-name) "UTF-8"))) "LinkedIn")]
     [:input#input-author-linkedin.form-input {:type "text" :name "author-linkedin" :value (or author-linkedin "") :placeholder "e.g. Trisha Mukherjee"}]]]

   [:details.form-accordion
    [:summary.accordion-summary
     [:span.summary-title "📄 Raw Article Excerpt (Optional)"]
     [:span.summary-badge (if (seq text) (str (count (str/split (str/trim text) #"\s+")) " words") "Expand to edit")]]
    [:div.accordion-content
     [:textarea#input-text.form-textarea
      {:name "text" :rows "4" :placeholder "Key paragraphs or full text of the article..."}
      (or text "")]]]

   [:div.action-bar
    [:button.btn.btn-primary
     {:type "submit"
      :hx-post "/generate"
      :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
      :hx-target "#results-container"
      :hx-indicator "#loading-spinner"}
     "⚡ Generate Multi-Platform Promotions & Visual"]]])

(defn visual-section-component
  [rec]
  (let [id (:id rec)
        title (:title rec)
        source-name (or (:source_name rec) (:source-name rec))
        author-name (or (:author_name rec) (:author-name rec))
        image-prompt (or (:image_prompt rec) (:image-prompt rec))
        image-path (or (:image_path rec) (:image-path rec))]
    [:div#visual-section.card.image-card {:data-platform "visual"}
     [:div.card-header
      [:div.title-row
       [:h4.card-title "🎨 Relevant Image & Visual"]
       [:div.badge-group
        [:span.badge.badge-accent "Native Visual"]
        [:button.btn.btn-xs.btn-secondary.btn-regenerate
         {:hx-post (str "/regenerate/visual" (when id (str "?id=" id)))
          :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
          :hx-target "#visual-section"
          :hx-swap "outerHTML"
          :hx-indicator "#loading-spinner"}
         "🔄 Regenerate Visual"]]]]
     [:div.image-card-body
      (if (and image-path (seq image-path))
        [:div.image-preview-wrapper
         [:img.generated-image {:src image-path :alt "Generated contextual visual"}]
         [:div.image-actions
          [:a.btn.btn-secondary {:href image-path :download (str "visual-" (or id "promo") ".jpg")}
           "⬇ Download Image"]]]
        [:div.image-fallback
         [:div.quote-graphic
          [:div.quote-brand (or source-name "News Feature")]
          [:div.quote-headline (str "“" (or title "Industry Shift") "”")]
          [:div.quote-byline (str "Reported by " (or author-name "Staff Reporter"))]]
         [:p.fallback-note "No direct Imagen key generated; use the editorial quote card above or the AI prompt below:"]])
      [:div.prompt-box
       [:label "AI Image Prompt:"]
       [:pre.prompt-text {:id "image-prompt-text"} (or image-prompt "Minimalist editorial graphic illustrating the core technical thesis.")]
       [:div {:style "margin-top: 0.5rem;"}
        (copy-button "image-prompt-text" "Copy Image Prompt")]]]]))

(defn linkedin-section-component
  [rec]
  (let [id (:id rec)
        url (:url rec)
        source-name (or (:source_name rec) (:source-name rec))
        author-name (or (:author_name rec) (:author-name rec))
        content (:content rec)
        li (:linkedin content)
        fc (:first_comment content)]
    [:div#linkedin-section.platform-section {:data-platform "linkedin"}
     [:div.platform-header
      [:div.platform-icon.linkedin-icon "in"]
      [:div
       [:h3 "LinkedIn Repost Options (Zero-Click Playbook)"]
       [:p "Hook + Breakdown + Tags ('Via @Pub, reported by @Author') + Debate Trigger"]]
      [:div.header-actions {:style "margin-left: auto;"}
       [:button.btn.btn-xs.btn-secondary.btn-regenerate
        {:hx-post (str "/regenerate/linkedin" (when id (str "?id=" id)))
         :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
         :hx-target "#linkedin-section"
         :hx-swap "outerHTML"
         :hx-indicator "#loading-spinner"}
        "🔄 Regenerate LinkedIn"]]]

     [:div.grid-3
      (copy-card {:id "li-comment"
                  :title "1. Comment Driver"
                  :badge "High Discussion"
                  :subtext "Takes a clear defensible stance to pull peers into comments."
                  :content (get li :comment_driver "Generating...")})
      (copy-card {:id "li-save"
                  :title "2. Save Driver"
                  :badge "High Bookmarks"
                  :subtext "Structured as a checklist/reference peers want to revisit."
                  :content (get li :save_driver "Generating...")})
      (copy-card {:id "li-repost"
                  :title "3. Repost Driver"
                  :badge "Viral Reach"
                  :subtext "Ultra-concise insight peers can hit repost to share."
                  :content (get li :repost_driver "Generating...")})]

     ;; First comment
     [:div.first-comment-container
      (copy-card {:id "li-first-comment"
                  :title "💬 LinkedIn First Comment (Source URL)"
                  :badge "Required"
                  :subtext "Post this in the 1st comment to break the outbound link penalty without penalizing reach."
                  :content (or fc (str "Source article: " url "\nFull reporting by " author-name " on " source-name "."))
                  :button-label "Copy 1st Comment"})]]))

(defn twitter-section-component
  [rec]
  (let [id (:id rec)
        content (:content rec)
        tw (:twitter content)
        thread (get tw :thread [])]
    [:div#twitter-section.platform-section {:data-platform "twitter"}
     [:div.platform-header
      [:div.platform-icon.twitter-icon "𝕏"]
      [:div
       [:h3 "Twitter (X) Promotions"]
       [:p "Punchy hooks, tagged handles, debate prompt"]]
      [:div.header-actions {:style "margin-left: auto;"}
       [:button.btn.btn-xs.btn-secondary.btn-regenerate
        {:hx-post (str "/regenerate/twitter" (when id (str "?id=" id)))
         :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
         :hx-target "#twitter-section"
         :hx-swap "outerHTML"
         :hx-indicator "#loading-spinner"}
        "🔄 Regenerate Twitter"]]]

     (copy-card {:id "tw-single"
                 :title "Single Post (<140 Chars)"
                 :badge "Fast Tweet"
                 :char-limit 140
                 :subtext "Concise hook + tags + debate trigger"
                 :content (get tw :single "Generating...")})

     [:div.card.content-card
      [:div.card-header
       [:div.title-row
        [:h4.card-title "Mini-Thread (3 Tweets, <140 Chars Each)"]
        [:span.badge "Deep Dive"]]
       [:p.card-subtext "Hook announcement -> Implications -> Debate closer"]]
      [:div.card-body
       (if (seq thread)
         (for [[idx tweet] (map-indexed vector thread)]
           (let [tw-len (count (or tweet ""))]
             [:div.thread-item {:style "margin-bottom: 0.75rem;"}
              [:div.thread-num-row {:style "display: flex; justify-content: space-between; margin-bottom: 0.2rem;"}
               [:span.thread-num (str "Tweet " (inc idx) "/3:")]
               [:span.badge {:class (if (<= tw-len 140) "badge-success" "badge-danger")}
                (str tw-len " / 140 chars")]]
              [:pre.text-box {:id (str "tw-thread-" idx)} tweet]
              [:div {:style "margin-top: 0.25rem;"}
               (copy-button (str "tw-thread-" idx) (str "Copy Tweet " (inc idx)))]]))
         [:pre.text-box "Generating thread..."])]]]))

(defn whatsapp-section-component
  [rec]
  (let [id (:id rec)
        content (:content rec)
        wa (:whatsapp_status content)]
    [:div#whatsapp-section.platform-section {:data-platform "whatsapp"}
     [:div.platform-header
      [:div.platform-icon.whatsapp-icon "💬"]
      [:div
       [:h3 "WhatsApp Status (<140 Chars)"]
       [:p "Mobile-friendly, ultra-compact status summary"]]
      [:div.header-actions {:style "margin-left: auto;"}
       [:button.btn.btn-xs.btn-secondary.btn-regenerate
        {:hx-post (str "/regenerate/whatsapp" (when id (str "?id=" id)))
         :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
         :hx-target "#whatsapp-section"
         :hx-swap "outerHTML"
         :hx-indicator "#loading-spinner"}
        "🔄 Regenerate WhatsApp"]]]

     (copy-card {:id "wa-status"
                 :title "WhatsApp Status Update"
                 :badge "Mobile Clean"
                 :char-limit 140
                 :subtext "Punchline headline + key insight + credit (<140 chars)"
                 :content (or wa "Generating...")})]))

(defn revision-stepper-component
  [rec]
  (when-let [promo-id (:id rec)]
    (let [revisions (or (:revisions rec) [])
          current-rev (or (:revision_num rec) (:active_revision_num rec) 1)
          latest-rev (if (seq revisions) (:revision_num (last revisions)) 1)
          is-latest? (= current-rev latest-rev)]
      (when (> (count revisions) 1)
        [:div.revision-stepper-bar
         [:div.stepper-left
          [:span.rev-stepper-label "Revisions:"]
          [:div.rev-pill-group
           (for [{:keys [revision_num trigger_type]} revisions]
             (let [active? (= revision_num current-rev)]
               [:button.rev-pill
                {:type "button"
                 :class (if active? "active" "")
                 :hx-get (str "/promotions/" promo-id "/revisions/" revision_num)
                 :hx-target "#results-container"
                 :hx-indicator "#loading-spinner"
                 :title (str "Revision " revision_num " (Trigger: " (or trigger_type "update") ")")}
                (str "v" revision_num)
                (when trigger_type
                  [:span.rev-trigger (str "·" (subs trigger_type 0 (min 3 (count trigger_type))))])]))]]
         (when-not is-latest?
           [:div.rev-rollback-box
            [:span.historical-badge "Viewing Historical Snapshot"]
            [:button.btn.btn-xs.btn-restore
             {:type "button"
              :hx-post (str "/promotions/" promo-id "/revisions/" current-rev "/restore")
              :hx-target "#results-container"
              :hx-indicator "#loading-spinner"
              :title "Make this historical version the active current revision"}
             "⤺ Restore as Current"]])]))))

(defn promotion-results-component
  [rec]
  (let [id (:id rec)
        title (:title rec)
        content (:content rec)
        tw (:twitter content)]
    [:div.results-wrapper
     [:div.results-header
      [:div
       [:h3.results-title (str "Generated Campaign: " (or title "News Repost"))]
       [:p.results-subtitle "Tailored to algorithm triggers. Remember: never place links in the main post body!"]]
      [:div.header-badges-row
       (when id
         [:span.saved-badge (str "✓ Saved to SQLite #" id)])]]

     (revision-stepper-component rec)

     ;; Platform Filter Bar & Quick Actions
     [:div.platform-filter-bar
      [:div.filter-pills
       [:button.filter-pill.active {:type "button" :onclick "filterPlatform('all', this)"} "All Channels"]
       [:button.filter-pill {:type "button" :onclick "filterPlatform('linkedin', this)"} "💼 LinkedIn"]
       [:button.filter-pill {:type "button" :onclick "filterPlatform('twitter', this)"} "𝕏 Twitter (X)"]
       [:button.filter-pill {:type "button" :onclick "filterPlatform('whatsapp', this)"} "💬 WhatsApp"]
       [:button.filter-pill {:type "button" :onclick "filterPlatform('visual', this)"} "🎨 Visual"]]
      [:div.bundle-actions
       [:button.btn.btn-xs.btn-primary.btn-regenerate-all
        {:type "button"
         :hx-post (str "/generate" (when id (str "?id=" id)))
         :hx-include "#article-form-wrapper input, #article-form-wrapper textarea, #api-key-input"
         :hx-target "#results-container"
         :hx-indicator "#loading-spinner"}
        "🔄 Regenerate All Channels"]
       [:button.btn.btn-xs.btn-bundle
        {:type "button"
         :onclick "copyLinkedInBundle('li-comment', 'li-first-comment', this)"
         :title "Copy Comment-Driver Post and First-Comment Link together"}
        "📋 Copy LinkedIn Bundle"]
       (when (seq (get tw :thread []))
         [:button.btn.btn-xs.btn-bundle
          {:type "button"
           :onclick "copyTwitterThread(this)"
           :title "Copy all 3 thread tweets formatted"}
          "📋 Copy Full Thread"])]]

     (visual-section-component rec)
     (linkedin-section-component rec)
     [:div.platform-grid
      (twitter-section-component rec)
      (whatsapp-section-component rec)]]))

(defn generator-workspace-component
  [{:keys [history-count initial-form initial-results journalist-count publication-count]}]
  [:div#main-container.main-container.single-column
   [:div.tabs-header-wrapper
    (nav-tabs-component {:active-tab :generator
                         :history-count history-count
                         :journalist-count journalist-count
                         :publication-count publication-count})]
   [:main.workspace {:style "width: 100%;"}
    ;; URL Fetcher Card
    [:div.card.fetcher-card
     [:div.card-header
      [:h2.section-heading "1. Input News Article"]
      [:p.section-sub "Enter an article URL to auto-extract publication, author handles, and content:"]]
     [:form.fetch-form
      {:hx-post "/fetch-article"
       :hx-include "#api-key-input"
       :hx-target "#article-form-container"
       :hx-indicator "#fetch-spinner"}
      [:div.input-with-button
       [:input.form-input
        {:type "url"
         :name "url"
         :value (or (:url initial-form) "")
         :placeholder "https://arstechnica.com/science/2024/... or any news URL"
         :required true}]
       [:button.btn.btn-fetch {:type "submit"}
        "Fetch Article ➔"]]
      [:div#fetch-spinner.htmx-indicator "Extracting article metadata & handles..."]]]

    ;; Form Container
    [:div#article-form-container
     (article-form-component (or initial-form {}))]

    ;; Loading indicator for generation
    [:div#loading-spinner.htmx-indicator.loading-banner
     [:div.spinner]
     [:div
      [:strong "Generating Multi-Platform Variations & Visual..."]
      [:p "Applying LinkedIn News-to-Thesis template, algorithmic triggers, and handle tagging..."]]]

    ;; Results Container
    [:div#results-container
     (if initial-results
       (promotion-results-component initial-results)
       [:div.placeholder-state
        [:div.placeholder-icon "📰"]
        [:h3 "No Promotions Generated Yet"]
        [:p "Enter an article URL above, review the extracted journalist/publication handles, and click Generate."]])]]])

(defn page-layout
  [{:keys [api-key-configured? history-count initial-form initial-results journalist-count publication-count]}]
  (h/html
   [:html {:lang "en"}
    [:head
     [:meta {:charset "UTF-8"}]
     [:meta {:name "viewport" :content "width=device-width, initial-scale=1.0"}]
     [:title "News Repost Promoter | LinkedIn, Twitter & WhatsApp"]
     [:script {:src "https://unpkg.com/htmx.org@1.9.12"}]
     [:link {:rel "stylesheet" :href "/css/app.css"}]]
    [:body
     [:div.app-shell
      ;; Top Navbar
      [:header.navbar
       [:div.navbar-brand
        [:span.logo-icon "🚀"]
        [:div
         [:h1.app-title "Social News Promoter"]
         [:p.app-tagline "High-Discovery News Reposts for LinkedIn, Twitter (X) & WhatsApp Status"]]]
       [:div.navbar-tools
        [:div.api-key-badge
         (if api-key-configured?
           [:span.status-pill.status-green "● Gemini API Key: Active (pass/env)"]
           [:span.status-pill.status-amber "○ Gemini API Key: Not Detected (pass GEMINI_API_KEY)"])]
        [:div.key-override-box
         [:input#api-key-input.input-sm
          {:type "password"
           :name "api-key"
           :placeholder "Optional override API key..."}]
         [:button.btn.btn-sm
          {:onclick "document.getElementById('api-key-input').type = document.getElementById('api-key-input').type === 'password' ? 'text' : 'password'"}
          "👁"]]]]

      ;; Main Workspace / Tabs Area
      (generator-workspace-component {:initial-form initial-form
                                      :initial-results initial-results
                                      :history-count history-count
                                      :journalist-count journalist-count
                                      :publication-count publication-count})

      ;; Toast notification
      [:div#toast.toast "Copied to clipboard!"]]

     ;; Client-side scripts
     [:script {:src "/js/app.js"}]]]))
