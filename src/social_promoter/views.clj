(ns social-promoter.views
  (:require [social-promoter.views.common :as common]
            [social-promoter.views.components :as components]
            [social-promoter.views.layout :as layout]
            [social-promoter.views.previews :as previews]))

;; --- Common / Utilities ---
(def verification-badge common/verification-badge)
(def extract-domain common/extract-domain)
(def test-link common/test-link)
(def copy-button common/copy-button)
(def copy-card common/copy-card)

;; --- Granular Components ---
(def handle-row-component components/handle-row-component)
(def handle-edit-row-component components/handle-edit-row-component)
(def history-row-component components/history-row-component)
(def history-item-component components/history-item-component)
(def history-list-component components/history-list-component)
(def article-form-component components/article-form-component)

;; --- Platform Previews & Results ---
(def visual-section-component previews/visual-section-component)
(def linkedin-section-component previews/linkedin-section-component)
(def twitter-section-component previews/twitter-section-component)
(def whatsapp-section-component previews/whatsapp-section-component)
(def revision-stepper-component previews/revision-stepper-component)
(def promotion-results-component previews/promotion-results-component)

;; --- Layout & Full Views ---
(def nav-tabs-component layout/nav-tabs-component)
(def history-view layout/history-view)
(def directory-view layout/directory-view)
(def generator-workspace-component layout/generator-workspace-component)
(def page-layout layout/page-layout)
