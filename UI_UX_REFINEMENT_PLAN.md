# UI/UX Refinement Plan: Option A (Progressive Input + Authentic Previews)

> **For agentic workers:** REQUIRED SUB-SKILL: Use `superpowers:executing-plans` or `superpowers:subagent-driven-development`. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Declutter the generation workspace via progressive disclosure, replace raw `<pre>` blocks with authentic social card previews, and refine navigation without introducing heavy client-side frameworks or breaking existing HTMX endpoints.

**Architecture:** Server-rendered Hiccup templates split cleanly across sub-namespaces (`views/layout.clj`, `views/components.clj`, `views/previews.clj`, `views/common.clj` coordinated through `views.clj`), styled with modular vanilla CSS (`resources/public/css/{base,forms,previews}.css` imported via `app.css`), and augmented with lightweight vanilla JavaScript (`resources/public/js/app.js`). All dynamic state interactions remain powered by HTMX swaps.

**Tech Stack:** Babashka (`bb`), Hiccup, HTMX 1.9.12, vanilla CSS3, vanilla JavaScript.

---

## Global Constraints

- **Zero New Dependencies:** Do not add Node.js, npm packages, Tailwind, React, or build steps.
- **Lean Runtime:** Pure Babashka + static asset serving. All CSS/JS must remain vanilla.
- **Contract & Test Compatibility:** Existing HTMX routes (`/fetch-article`, `/generate`, `/regenerate/*`, `/tabs/*`, `/directory/*`) and form parameter bindings (`url`, `canonical-url`, `title`, `source-name`, `source-handle`, `source-linkedin`, `author-name`, `author-handle`, `author-linkedin`, `text`) must remain 100% functional.
- **Facade Invariant:** `social-promoter.views` must continue exposing existing public functions (`page-layout`, `generator-workspace-component`, `promotion-results-component`, `article-form-component`, `history-view`, `directory-view`, etc.) so `core.clj` and tests require zero breaking imports.
- **Test Invariant:** `bb test` must pass after each task without breaking assertions.

---

## Task Breakdown

### Task 0: Modularize UI Layer (`views.clj` and `app.css`)

**Files:**
- Create: `src/social_promoter/views/common.clj` (badges, test links, domain extractor)
- Create: `src/social_promoter/views/components.clj` (article form, directory tables, history tables, copy cards)
- Create: `src/social_promoter/views/previews.clj` (visual, linkedin, twitter, whatsapp cards, revision stepper)
- Create: `src/social_promoter/views/layout.clj` (navbar, tabs, shell, generator workspace, page layout)
- Modify: `src/social_promoter/views.clj` (facade: requires and re-exports symbols to preserve 100% caller compatibility)
- Create: `resources/public/css/base.css` (variables, reset, typography, navbar, tabs, layout grid)
- Create: `resources/public/css/forms.css` (form inputs, buttons, tables, badges, accordions)
- Create: `resources/public/css/previews.css` (platform headers, content cards, quote graphic, revision stepper)
- Modify: `resources/public/css/app.css` (aggregates `@import "base.css";`, `@import "forms.css";`, `@import "previews.css";`)
- Test: `test/social_promoter/core_test.clj`

**Problem Solved:**
`views.clj` (730 lines) and `app.css` (1,119 lines) are monolithic files mixing unrelated concerns (shell layout, metadata forms, social previews, directory tables). Extending them directly causes high cognitive load, increases risk of CSS collisions, and makes adding refined social previews unwieldy.

**Key Changes:**
1. **Modular Clojure Views:**
   - Extract shared pure helpers into `views/common.clj`.
   - Extract forms and tables into `views/components.clj`.
   - Extract platform preview cards into `views/previews.clj`.
   - Extract page skeleton, header, and tabs into `views/layout.clj`.
   - Re-export or forward public definitions in `views.clj` so `core.clj` and all test suites remain 100% green without modification.
2. **Modular Static CSS:**
   - Split `app.css` into logical static files (`base.css`, `forms.css`, `previews.css`).
   - Use CSS `@import` in `app.css` (or link each in `layout.clj`), maintaining zero build-step overhead in Babashka.

- [ ] **Step 1: Run baseline test suite**
  Run: `bb test` (Ensure all 12 tests / 204 assertions pass).
- [ ] **Step 2: Create `src/social_promoter/views/common.clj` and move badges and link helpers**
- [ ] **Step 3: Create `src/social_promoter/views/components.clj` and move forms and tables**
- [ ] **Step 4: Create `src/social_promoter/views/previews.clj` and move social cards and stepper**
- [ ] **Step 5: Create `src/social_promoter/views/layout.clj` and move workspace, shell, and page layout**
- [ ] **Step 6: Update `src/social_promoter/views.clj` as the facade namespace**
- [ ] **Step 7: Split `resources/public/css/` into `base.css`, `forms.css`, and `previews.css`**
- [ ] **Step 8: Run tests to verify zero regressions**
  Run: `bb test`
- [ ] **Step 9: Git commit**
  ```bash
  git add src/social_promoter/views* resources/public/css/*.css
  git commit -m "refactor(ui): modularize views and stylesheets into domain sub-namespaces"
  ```

---

### Task 1: Progressive Input Flow & Compact Metadata Review Card

**Files:**
- Modify: `src/social_promoter/views/components.clj` and `src/social_promoter/views.clj` (`article-form-component`, `generator-workspace-component`)
- Modify: `resources/public/css/forms.css`
- Test: `test/social_promoter/core_test.clj`

**Problem Solved:**
Currently, loading `/` renders 8 empty text inputs immediately below the URL bar. This pushes the "Generate" button offscreen and causes visual fatigue.

**Key Changes:**
1. **Initial Empty State:** When no article has been fetched yet (`(empty? (or title url))`), render a clean, focused zero-state URL bar with subtle helper tips instead of 8 blank inputs.
2. **Post-Fetch Metadata Chip Summary:** When an article is fetched, display an editorial summary banner:
   - Publication badge (`✓ Official`, `★ Saved`, `✦ AI Verified`)
   - Author pill with live test links
   - Title display
   - "Edit Details" toggle button
3. **Collapsible Full Editor:** Wrap the granular inputs (Twitter/LinkedIn handles, URLs, and excerpt) in a clean `<details class="metadata-details">` or drawer. Inputs are always present in the DOM for `:hx-include` submission, but collapsed by default to keep the primary `Generate` button directly visible above the fold.

- [ ] **Step 1: Write/Update tests in `test/social_promoter/core_test.clj`**
  Verify that the form component renders the metadata chips and contains all necessary inputs and classes even when collapsed.
- [ ] **Step 2: Run tests to verify failure/baseline**
  Run: `bb test -n social-promoter.core-test`
- [ ] **Step 3: Update `article-form-component` in `src/social_promoter/views/components.clj`**
  Add summary metadata chip bar and collapsible manual edit section.
- [ ] **Step 4: Add CSS rules in `resources/public/css/forms.css`**
  Add styling for `.metadata-summary-bar`, `.metadata-chip`, and `.metadata-details`.
- [ ] **Step 5: Run tests to verify pass**
  Run: `bb test`
- [ ] **Step 6: Git commit**
  ```bash
  git add src/social_promoter/views/ resources/public/css/forms.css test/social_promoter/core_test.clj
  git commit -m "feat(ui): add progressive disclosure and metadata summary card to generator"
  ```

---

### Task 2: Authentic Social Post Previews & Thread Connectors

**Files:**
- Modify: `src/social_promoter/views/previews.clj` and `src/social_promoter/views.clj` (`linkedin-section-component`, `twitter-section-component`, `whatsapp-section-component`, `copy-card`)
- Modify: `resources/public/css/previews.css`
- Modify: `resources/public/js/app.js` (`copyTwitterThread`)
- Test: `test/social_promoter/core_test.clj`

**Problem Solved:**
Generated posts are currently wrapped in monospace `<pre class="text-box">` tags, making high-intent social copy look like code debug logs. Twitter threads look like 3 disconnected boxes.

**Key Changes:**
1. **Realistic Post Cards:**
   - Replace raw `<pre>` box with `.post-body` using readable system fonts, standard line heights, and `white-space: pre-wrap`.
   - Add platform identity headers (avatar placeholder, simulated verified checkmark, timestamp "Just now").
2. **Connected Twitter Thread:**
   - Connect Tweet 1, Tweet 2, and Tweet 3 with a continuous vertical connector line (`.thread-connector`).
   - Add a subtle circular character counter indicator ring alongside the numerical badge.
3. **Integrated LinkedIn 1st Comment:**
   - Embed the first-comment card cleanly directly beneath the selected LinkedIn variation with a linked visual connector or distinct tabbed container.
4. **WhatsApp Phone-Bubble Preview:**
   - Style WhatsApp status as a sleek dark-mode mobile chat/status bubble with timestamp and status ring.

- [ ] **Step 1: Update assertions in `test/social_promoter/core_test.clj`**
  Ensure test assertions for thread and LinkedIn bundle IDs remain intact.
- [ ] **Step 2: Run tests to verify baseline**
  Run: `bb test -n social-promoter.core-test`
- [ ] **Step 3: Update preview components in `src/social_promoter/views/previews.clj`**
  Restructure `copy-card`, `twitter-section-component`, and `linkedin-section-component` with post card semantics.
- [ ] **Step 4: Add preview styles in `resources/public/css/previews.css`**
  Add CSS for `.social-post-card`, `.post-header`, `.post-avatar`, `.post-content`, `.thread-connector`, and `.char-ring`.
- [ ] **Step 5: Run tests to verify pass**
  Run: `bb test`
- [ ] **Step 6: Git commit**
  ```bash
  git add src/social_promoter/views/ resources/public/css/previews.css resources/public/js/app.js test/social_promoter/core_test.clj
  git commit -m "feat(ui): render authentic social post cards and connected twitter thread"
  ```

---

### Task 3: Header Settings Popover & Restrained Visual System

**Files:**
- Modify: `src/social_promoter/views/layout.clj` and `src/social_promoter/views.clj` (`page-layout`, `nav-tabs-component`)
- Modify: `resources/public/css/base.css`
- Modify: `resources/public/js/app.js`
- Test: `test/social_promoter/core_test.clj`

**Problem Solved:**
The top navbar displays an unstyled password input box and eye toggle on every screen. Titles and buttons are crowded with 10+ emoji icons (`⚡`, `💼`, `𝕏`, `💬`, `🎨`, `📄`, `📋`, `✓`, `★`, `✦`, `⚠`, `➔`, `⤺`, `×`), making the interface feel visually noisy.

**Key Changes:**
1. **Settings Popover / Modal:**
   - Replace the exposed `#api-key-input` in the navbar with a single interactive status pill: `● Gemini API: Ready` (or `○ Unconfigured`).
   - Clicking the pill opens a compact settings popover with the key override input and model indicators.
   - Keep `#api-key-input` included in HTMX requests via hidden inputs or DOM references.
2. **Restrained Iconography & Typography:**
   - Replace loud emoji in action buttons and tabs with sleek inline SVG icons or refined text labels.
   - Standardize badge typography and card border radiuses.

- [ ] **Step 1: Update tests in `test/social_promoter/core_test.clj`**
  Verify navbar status pill and settings markup render properly.
- [ ] **Step 2: Update `page-layout` in `src/social_promoter/views/layout.clj`**
  Convert the raw API key inputs into a popover toggle.
- [ ] **Step 3: Add popover toggle script in `resources/public/js/app.js`**
  Add click-outside handler and keyboard ESC dismissal for the settings popover.
- [ ] **Step 4: Update styles in `resources/public/css/base.css`**
  Style the `.settings-popover`, `.settings-dropdown`, and clean tab typography.
- [ ] **Step 5: Run tests to verify pass**
  Run: `bb test`
- [ ] **Step 6: Git commit**
  ```bash
  git add src/social_promoter/views/ resources/public/css/base.css resources/public/js/app.js
  git commit -m "feat(ui): tuck api key into settings popover and streamline iconography"
  ```

---

### Task 4: Client-Side Instant Search for History & Directories

**Files:**
- Modify: `src/social_promoter/views/components.clj` (`history-view`, `directory-view`)
- Modify: `resources/public/js/app.js`
- Modify: `resources/public/css/forms.css`
- Test: `test/social_promoter/core_test.clj`

**Problem Solved:**
The History, Journalists, and Publications views show flat tables without filtering. Finding a past campaign or journalist handle requires manual scanning.

**Key Changes:**
1. **Search Input Bar:**
   - Add a lightweight filter input (`#table-search-input`) above the tables in History, Journalists, and Publications.
2. **Instant Vanilla JS Filter:**
   - Add a fast client-side filter function (`filterTableRows(tableId, query)`) in `app.js` that hides non-matching `<tr>` rows instantly on keyup.
   - Show an inline "No matching records found" message when query matches zero rows.

- [ ] **Step 1: Update view templates in `src/social_promoter/views.clj`**
  Add the search input above tables in `history-view` and `directory-view`.
- [ ] **Step 2: Add client-side filtering function in `resources/public/js/app.js`**
- [ ] **Step 3: Add styling in `resources/public/css/app.css`**
- [ ] **Step 4: Run tests to verify pass**
  Run: `bb test`
- [ ] **Step 5: Git commit**
  ```bash
  git add src/social_promoter/views.clj resources/public/js/app.js resources/public/css/app.css test/social_promoter/core_test.clj
  git commit -m "feat(ui): add instant client-side search to history and directories"
  ```

---

## Verification & Review Gates

- **Suite Check:** `bb test` (must pass 12 tests, 204+ assertions).
- **DOM Verification:** Inspect HTML output of `views/generator-workspace-component` and `views/promotion-results-component` via `bb -e "(require '[social-promoter.views :as v]) (v/page-layout {})"`.
- **HTMX Param Check:** Ensure `hx-include` payloads continue to pass all required query/form parameters.
