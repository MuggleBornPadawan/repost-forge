# RepostForge 🚀

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
[![Stack](https://img.shields.io/badge/Stack-Babashka%20%7C%20HTMX%20%7C%20SQLite-black)](https://babashka.org)
[![Tests](https://img.shields.io/badge/Tests-17%20tests%20%7C%20251%20passing-brightgreen)](test/)

> **High-discovery, zero-click social news campaign generator.**  
> Built with **Babashka**, **http-kit**, **Hiccup**, and **HTMX** on embedded **SQLite**.

RepostForge takes any news article URL, auto-extracts publication metadata and verified journalist handles, and generates platform-tailored reposts following zero-click LinkedIn distribution guidelines, Twitter (X) threads, WhatsApp status updates, and contextual editorial visuals.

---

## ⚡ Key Highlights

### 1. Zero-Click Distribution Playbook
- **XML Scaffolding & Steerability**: Prompts leverage structured XML tags (`<distribution_playbook>`, `<constraints>`, `<output_schema>`) and explicit word budgets to prevent drift, hallucinations, and conversational bloat.
- **LinkedIn 3 Algorithmic Triggers**:
  - **Comment-Driver**: Takes a clear, defensible contrarian stance using a mechanical formula to spark debate.
  - **Save-Driver**: Formatted as a high-intent framework or actionable 3-point checklist peers bookmark.
  - **Repost-Driver**: Ultra-concise executive paradox framed for peers to re-share with their teams.
- **Outbound Link Penalty Isolation**: Article links are never placed in the main post body; a dedicated first-comment payload is generated automatically.

### 2. 4-Tier Social Handle Verification
Handles for journalists and publications are sourced and verified hierarchically:
1. **Publisher Metadata**: Schema.org `application/ld+json` (`author.sameAs`, `publisher.sameAs`) and OpenGraph tags (`✓ Official`).
2. **Persistent Directory**: Local SQLite cache of previously confirmed handles (`★ Saved in DB`).
3. **Gemini AI Lookup**: Auto-discovers missing handles via Gemini (`gemini-flash-lite-latest` by default) (`✦ AI Verified`).
4. **Interactive Badging & Test Links**: Every handle includes 1-click test links (`↗ X`, `↗ LinkedIn`) to verify live profiles before generating.
5. **Multi-Publication Author Support**: Resolves outlet-specific beat handles first, falling back to the journalist's global identity.

### 3. Strict Character & Word-Budget Constraints
- **Twitter Single Post**: Strictly `< 140` characters total and targeted to 18–23 words (Hook + Takeaway + Tags + Question).
- **Twitter Mini-Thread**: 3 tweets, each strictly `< 140` characters (18–23 words each).
- **WhatsApp Status**: Mobile-friendly punchline + takeaway + credit strictly `< 140` characters (16–22 words).

### 4. Epochal Revision History & Time-Travel
- Modeled after Clojure's epochal time model (*Identity is a succession of immutable values*).
- An append-only SQLite log (`promotion_revisions`) records an immutable snapshot of all channels whenever a campaign is generated or regenerated.
- **Interactive Revision Stepper**: Jump between historical snapshots (`v1·ini`, `v2·twi`, `v3·vis`) in ~2ms.
- **1-Click Rollback**: View any historical revision and click `⤺ Restore as Active` to make it current while maintaining a full audit trail.

### 5. Granular Iteration & Quick Bundling
- **Regenerate All**: Re-run the entire multi-platform bundle from the top filter bar.
- **Channel-Specific Regeneration**: Targeted `🔄 Regenerate` buttons on LinkedIn, Twitter, WhatsApp, or Visual headers update that channel in-place without overwriting content you already liked.
- **1-Click Bundle Copy**: Copy post copy and first-comment link in a single formatted click (`📋 Copy LinkedIn Bundle`, `📋 Copy Full Thread`).

### 6. Clean, Decluttered UI & Previews
- **Collapsible Excerpt**: Raw scraped article text is tucked inside an accordion (`📄 Raw Article Excerpt (Optional)`) to keep primary action buttons above the fold.
- **Channel Filters**: Focus on a single platform (`All Channels`, `💼 LinkedIn`, `𝕏 Twitter (X)`, `💬 WhatsApp`, `🎨 Visual`).
- **Authentic Social Previews**: Card-style platform mockups and connected Twitter threads with vertical timeline connector styling.
- **Instant Client-Side Search**: Filter-as-you-type instant search across History, Journalists, and Publications directories.
- **Settings Popover**: Dedicated settings popover modal (`⚙️ Settings`) for session API key management, keeping the header clean.
- **Dedicated Tabs**:
  - `⚡ Generator`: Full-width generation workspace.
  - `📜 History`: Compact line-item archive with thumbnail previews, domain chips (`domain.com ↗`), instant search, and rollback.
  - `✍️ Journalists`: Searchable directory with publication beats and handles.
  - `📰 Publications`: Searchable directory of verified media outlets.

---

## 🛠 Tech Stack

- **Runtime**: [Babashka](https://babashka.org) (~15ms startup, ~35MB RAM footprint).
- **Server**: [http-kit](https://http-kit.github.io/) asynchronous HTTP server.
- **Templating**: [Hiccup](https://github.com/weavejester/hiccup) HTML rendering.
- **Interactivity**: [HTMX](https://htmx.org) for zero-framework server-driven UI swaps.
- **Storage**: Local embedded [SQLite3](https://sqlite.org) (`data/social_promoter.sqlite`).
- **LLM & Vision**: Google Gemini (centrally configurable via `gemini-flash-latest`, `gemini-flash-lite-latest`) & Imagen 3.

---

## 🚀 Quick Start

### Prerequisites
- [Babashka](https://github.com/babashka/babashka#installation) (`bb` v1.3+)
- [SQLite3](https://sqlite.org) CLI installed on your system

### 1. Clone Repository
```bash
git clone https://github.com/MuggleBornPadawan/repost-forge.git
cd repost-forge
```

### 2. Configure Gemini API Key & Models
RepostForge discovers your Gemini API key automatically in the following order:
1. `pass GEMINI_API_KEY` (via GNU `pass`)
2. Environment variable: `export GEMINI_API_KEY="your-api-key"`
3. Web UI Settings popover modal (`⚙️ Settings`) (persisted in your active browser session)

**Model Stack Configuration (Optional)**:
The model stack is centrally managed and configurable via environment variables:
| Environment Variable | Default | Purpose |
| :--- | :--- | :--- |
| `GEMINI_MODEL` (or `GEMINI_CONTENT_MODEL`) | `gemini-flash-latest` | Content & bundle generation |
| `GEMINI_HANDLES_MODEL` | `gemini-flash-lite-latest` | Ultra-fast journalist/outlet handle lookup |
| `GEMINI_VISION_MODEL` | `imagen-3.0-generate-002` | Editorial graphic generation |

### 3. Run Web Application
```bash
# Start server on default port 3000
bb server

# Or specify a custom port
bb server 8080
```
Open **`http://localhost:3000`** in your browser.

### 4. Run Automated Test Suite
```bash
# Run all test suites
bb test
# or
bb test-all
```
Executes 17 tests across 5 test suites (251 assertions) covering database migrations, deduplication, handle resolution, length sanitization, XML prompt construction, model resolution, selective EDN seeds dump/restore with integrity checks, and revision time-travel.

### 5. Database Backup & Restore (Git-Friendly Selective EDN)
Binary `.sqlite` databases are omitted from Git to avoid repo bloat and merge conflicts. RepostForge provides tasks to dump and restore application state via human-readable, line-by-line Clojure EDN seed files in `data/seeds/`:

- **Pruned & Deduplicated**: Raw scraped article excerpts (`article_excerpt`) and duplicate draft revisions are pruned, preserving only curated handles and final active campaign copy.
- **Atomic Restoration**: Restore verifies database health via `PRAGMA integrity_check;`, applies schema migrations, and safeguards existing databases with timestamped rollbacks in `data/backups/`.

```bash
# Export selective EDN seeds to data/seeds/ (verified_handles.edn and promotions.edn)
bb db:dump

# Restore SQLite database from data/seeds/ (creates an automatic .bak and timestamped rollback)
bb db:restore
```

Commit `data/seeds/` directly to Git to synchronize handles and campaign copy across workstations with clean, line-by-line pull request diffs.

---

## 📁 Project Structure

```
repost-forge/
├── bb.edn                           # Babashka project tasks and paths
├── data/                            # Persistent SQLite database, EDN seeds, and generated visuals
│   ├── seeds/                       # Version-controlled, human-readable EDN backup seeds
│   │   ├── promotions.edn           # Pruned active campaigns and channel copy
│   │   └── verified_handles.edn     # Curated journalist & publication handle directory
│   ├── social_promoter.sqlite
│   └── images/
├── resources/
│   └── public/
│       ├── css/                     # Modular dark-theme styling, badges, cards, and forms
│       │   ├── app.css              # Entrypoint bundle stylesheet
│       │   ├── base.css             # Theme tokens, typography, grid, layout
│       │   ├── forms.css            # Buttons, inputs, modals, popovers
│       │   └── previews.css         # Social card mockups and connected thread styles
│       └── js/app.js                # Instant search, toasts, and channel filters
├── src/
│   └── social_promoter/
│       ├── core.clj                 # HTTP routes, request handlers, server entrypoint
│       ├── db.clj                   # SQLite schema, handles directory, append-only revisions, EDN seeds
│       ├── gemini.clj               # LLM prompts, 140-char sanitization, Imagen generation
│       ├── scraper.clj              # Article fetching, LD+JSON parsing, URL normalization
│       ├── views.clj                # View orchestration and top-level pages
│       └── views/                   # Modular UI components and sub-namespaces
│           ├── common.clj           # Navigation, header, settings popover, footer
│           ├── components.clj       # Handle chips, steppers, badges, action buttons
│           ├── layout.clj           # HTML5 shell, asset inclusion, tab framing
│           └── previews.clj         # Social post cards (LinkedIn, Twitter thread, WhatsApp)
├── test/
│   ├── run_tests.clj                # Test runner
│   └── social_promoter/             # 5 test suites (17 tests, 251 assertions)
├── LICENSE                          # GNU General Public License v3.0
└── README.md
```

---

## 📜 License

This project is licensed under the terms of the **GNU General Public License v3.0 (GPLv3)**.  
See the [LICENSE](LICENSE) file for the full license text.
