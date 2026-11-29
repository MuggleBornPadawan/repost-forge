# Social News Repost Promoter

A web application built with **Babashka**, **http-kit**, **Hiccup**, and **HTMX** designed for high-discovery, zero-click social media news reposts.

Adheres strictly to the playbook in [linkedin_news_repost_guidelines.md](file:///home/rgroot/d/d/linkedin_news_repost_guidelines.md).

---

## Features

- **Multi-Platform Bundling**:
  - **LinkedIn (3 Algorithmic Triggers)**:
    - *Comment Driver*: Takes a clear, defensible stance to spark threads.
    - *Save Driver*: Formatted as a high-intent reference checklist/mental model.
    - *Repost Driver*: Concise insight peers can hit repost to share with their teams.
    - *First Comment Box*: Source link relegated to the first comment to break the outbound link reach penalty.
  - **Twitter / X**: Single punchy tweet (<280 chars) and a 3-tweet mini-thread.
  - **WhatsApp Status**: Mobile-friendly, high-contrast concise bulleted summary (<600 chars).
- **Source & Author Tagging**:
  - Auto-extracts publication names, journalist bylines, and Twitter/social handles (`@Publication`, `@Author`).
  - Displays them in editable input fields in the UI before generation.
  - Automatically formats credit lines (`"Via @Publication, reported by @Author"`) placed cleanly above the closing debate trigger.
- **Contextual Visuals / Image Options**:
  - Gemini / Imagen 3 API generates contextual editorial visuals based on the article's core thesis.
  - One-click image download and copyable AI image prompts.
- **Local Persistence & History**:
  - Embedded **SQLite database** (`data/social_promoter.sqlite`) stores past URLs, handles, generated posts, and image paths.
  - Interactive history sidebar to revisit or delete past campaigns.
- **Ultra-Lean Clojure Stack**:
  - Runs in Babashka with sub-second startup and ~35MB RAM footprint.
  - No build step or JVM warmup required.

---

## Quick Start

### 1. Gemini API Key Setup
The application resolves your API key in the following priority order:
1. `pass GEMINI_API_KEY` (via GNU `pass`)
2. `export GEMINI_API_KEY="your-api-key"`
3. Web UI header override input box

### 2. Start the Server
```bash
bb server
# or specify a custom port:
bb server 3000
```
Open **`http://localhost:3000`** in your browser.

### 3. Run the Test Suite
```bash
bb test-all
```
