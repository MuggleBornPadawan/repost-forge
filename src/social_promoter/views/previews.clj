(ns social-promoter.views.previews
  (:require [clojure.string :as str]
            [social-promoter.views.common :as common]))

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
        (common/copy-button "image-prompt-text" "Copy Image Prompt")]]]]))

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
      (common/copy-card {:id "li-comment"
                         :title "1. Comment Driver"
                         :badge "High Discussion"
                         :platform "linkedin"
                         :author-name author-name
                         :subtext "Takes a clear defensible stance to pull peers into comments."
                         :content (get li :comment_driver "Generating...")})
      (common/copy-card {:id "li-save"
                         :title "2. Save Driver"
                         :badge "High Bookmarks"
                         :platform "linkedin"
                         :author-name author-name
                         :subtext "Structured as a checklist/reference peers want to revisit."
                         :content (get li :save_driver "Generating...")})
      (common/copy-card {:id "li-repost"
                         :title "3. Repost Driver"
                         :badge "Viral Reach"
                         :platform "linkedin"
                         :author-name author-name
                         :subtext "Ultra-concise insight peers can hit repost to share."
                         :content (get li :repost_driver "Generating...")})]

     ;; First comment
     [:div.first-comment-container
      (common/copy-card {:id "li-first-comment"
                         :title "💬 LinkedIn First Comment (Source URL)"
                         :badge "Required"
                         :platform "linkedin"
                         :author-name author-name
                         :subtext "Post this in the 1st comment to break the outbound link penalty without penalizing reach."
                         :content (or fc (str "Source article: " url "\nFull reporting by " author-name " on " source-name "."))
                         :button-label "Copy 1st Comment"})]]))

(defn twitter-section-component
  [rec]
  (let [id (:id rec)
        content (:content rec)
        author-name (or (:author_name rec) (:author-name rec))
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

     (common/copy-card {:id "tw-single"
                        :title "Single Post (<140 Chars)"
                        :badge "Fast Tweet"
                        :char-limit 140
                        :platform "twitter"
                        :author-name author-name
                        :subtext "Concise hook + tags + debate trigger"
                        :content (get tw :single "Generating...")})

     [:div.card.content-card.thread-card
      [:div.card-header
       [:div.title-row
        [:h4.card-title "Mini-Thread (3 Tweets, <140 Chars Each)"]
        [:span.badge "Deep Dive"]]
       [:p.card-subtext "Hook announcement -> Implications -> Debate closer"]]
      [:div.card-body
       (if (seq thread)
         [:div.thread-flow
          (for [[idx tweet] (map-indexed vector thread)]
            (let [tw-len (count (or tweet ""))
                  is-last? (= idx (dec (count thread)))]
              [:div.thread-item {:style "position: relative; padding-left: 2.25rem; margin-bottom: 1.25rem;"}
               ;; Continuous vertical connector line
               (when-not is-last?
                 [:div.thread-vertical-line])
               ;; Numbered node bubble
               [:div.thread-node (str (inc idx))]
               [:div.thread-bubble-card
                [:div.thread-num-row {:style "display: flex; justify-content: space-between; align-items: center; margin-bottom: 0.35rem;"}
                 [:span.thread-num {:style "font-weight: 600; font-size: 0.8rem; color: #cbd5e1;"} (str "Tweet " (inc idx) " of " (count thread))]
                 [:span.badge {:class (if (<= tw-len 140) "badge-success" "badge-danger")}
                  (str tw-len " / 140 chars")]]
                [:pre.text-box.post-body {:id (str "tw-thread-" idx)} tweet]
                [:div {:style "margin-top: 0.4rem;"}
                 (common/copy-button (str "tw-thread-" idx) (str "Copy Tweet " (inc idx)))]]]))]
         [:pre.text-box.post-body "Generating thread..."])]]]))

(defn whatsapp-section-component
  [rec]
  (let [id (:id rec)
        content (:content rec)
        wa (:whatsapp_status content)
        wa-len (count (or wa ""))]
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

     [:div.card.content-card.whatsapp-card
      [:div.card-header
       [:div.title-row
        [:h4.card-title "WhatsApp Status Update"]
        [:div.badge-group
         [:span.badge "Mobile Clean"]
         [:span.badge {:class (if (<= wa-len 140) "badge-success" "badge-danger")}
          (str wa-len " / 140 chars")]]]
       [:p.card-subtext "Punchline headline + key insight + credit (<140 chars)"]]
      [:div.card-body
       [:div.phone-status-frame
        [:div.phone-status-header
         [:div.status-avatar-ring "WA"]
         [:div
          [:div.status-author-name "Status Update"]
          [:div.status-time "Visible to Contacts • Just now"]]]
        [:pre#wa-status.text-box.post-body.whatsapp-bubble (or wa "Generating...")]]]
      [:div.card-footer
       (common/copy-button "wa-status" "Copy WhatsApp Status")]]]))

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
