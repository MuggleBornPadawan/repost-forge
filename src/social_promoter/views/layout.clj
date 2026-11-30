(ns social-promoter.views.layout
  (:require [hiccup.core :as h]
            [social-promoter.views.components :as components]
            [social-promoter.views.previews :as previews]))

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
      [:div.title-row
       [:div
        [:h3.card-title "Campaign History"]
        [:p.card-subtext "All generated promotions stored in your local SQLite database. Click any campaign to restore it in the Generator."]]
       [:div.table-search-box
        [:input.form-input.input-sm.search-input
         {:type "search"
          :placeholder "Search campaigns..."
          :onkeyup "filterTableRows('history-table-body', this.value)"}]]]]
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
            (components/history-row-component item))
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
      [:div.title-row
       [:div
        [:h3.card-title (if (= entity-type "journalist") "Journalists Directory" "Publications Directory")]
        [:p.card-subtext "Edit or verify social handles. These take precedence during article ingestion."]]
       [:div.table-search-box
        [:input.form-input.input-sm.search-input
         {:type "search"
          :placeholder (if (= entity-type "journalist") "Search journalists..." "Search publications...")
          :onkeyup "filterTableRows('directory-table-body', this.value)"}]]]]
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
            (components/handle-row-component item entity-type))
          [:tr [:td {:colspan 6 :style "text-align: center; color: var(--text-muted); padding: 2rem;"}
                (str "No " (if (= entity-type "journalist") "journalists" "publications") " saved yet. Add one above or generate a campaign to auto-save!")]])]]]]]])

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
     (components/article-form-component (or initial-form {}))]

    ;; Loading indicator for generation
    [:div#loading-spinner.htmx-indicator.loading-banner
     [:div.spinner]
     [:div
      [:strong "Generating Multi-Platform Variations & Visual..."]
      [:p "Applying LinkedIn News-to-Thesis template, algorithmic triggers, and handle tagging..."]]]

    ;; Results Container
    [:div#results-container
     (if initial-results
       (previews/promotion-results-component initial-results)
       [:div.placeholder-state
        [:div.placeholder-icon "📰"]
        [:h3 "No Promotions Generated Yet"]
        [:p "Enter an article URL above, review the extracted journalist/publication handles, and click Generate."]])]]])

(defn page-layout
  [{:keys [api-key-configured? history-count initial-form initial-results journalist-count publication-count]}]
  (str "<!DOCTYPE html>\n"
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
           [:span.status-pill.status-green {:title "Gemini API discovered via pass or GEMINI_API_KEY"} "● Gemini API: Ready"]
           [:span.status-pill.status-amber {:title "Gemini API key not found in pass or GEMINI_API_KEY"} "○ Gemini API: Unset"])]
        [:div.settings-trigger-wrapper {:style "position: relative;"}
         [:button#settings-toggle-btn.btn.btn-xs.btn-secondary
          {:type "button"
           :onclick "toggleSettingsPopover(event)"
           :title "Configure API key & view models"}
          "⚙ Settings"]
         [:div#settings-popover.settings-popover
          [:div.popover-header
           [:h4 "Settings & Models"]
           [:button.popover-close {:type "button" :onclick "toggleSettingsPopover(event)"} "×"]]
          [:div.popover-body
           [:div.form-group
            [:label "Gemini API Key Override"]
            [:div.key-override-box
             [:input#api-key-input.input-sm
              {:type "password"
               :name "api-key"
               :placeholder "Paste Gemini key..."}]
             [:button.btn.btn-xs.btn-secondary
              {:type "button"
               :onclick "document.getElementById('api-key-input').type = document.getElementById('api-key-input').type === 'password' ? 'text' : 'password'"}
              "👁"]]]
           [:div.models-summary
            [:div.model-row [:span.model-label "Content Generation: "] [:code "gemini-flash-latest"]]
            [:div.model-row [:span.model-label "Handles Lookup: "] [:code "gemini-flash-lite-latest"]]
            [:div.model-row [:span.model-label "Editorial Visual: "] [:code "imagen-3.0-generate-002"]]]]]]]]

      ;; Main Workspace / Tabs Area
      (generator-workspace-component {:initial-form initial-form
                                      :initial-results initial-results
                                      :history-count history-count
                                      :journalist-count journalist-count
                                      :publication-count publication-count})

      ;; Toast notification
      [:div#toast.toast "Copied to clipboard!"]]

     ;; Client-side scripts
     [:script {:src "/js/app.js"}]]])))
