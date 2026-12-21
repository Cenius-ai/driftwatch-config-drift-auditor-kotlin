# Driftwatch Config Drift Auditor — Kotlin/Ktor monitoring dashboard reference implementation

This repository contains the complete source for **Driftwatch Config Drift Auditor**, an open-source monitoring dashboard built with Kotlin/Ktor. **Driftwatch Config Drift Auditor** is a self-hosted web app that answers one question for an infrastructure team: *which hosts have drifted away from the declared baseline, and what did we decide about it?*

### What…. Everything Driftwatch Config Drift Auditor needs to run is here — code, seed data, install scripts. Apache-2.0-licensed — use Driftwatch Config Drift Auditor commercially, self-host it, or [remix Driftwatch Config Drift Auditor on cenius.ai](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin) to make it yours.


[![License: Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE) ![Stack](https://img.shields.io/badge/Stack-Kotlin%2FKtor-3b82f6) [![Built with cenius.ai](https://img.shields.io/badge/Built%20with-cenius.ai-8b5cf6)](https://cenius.ai)

[![Open in cenius.ai](https://img.shields.io/badge/▶%20Open%20%26%20edit%20in-cenius.ai-8b5cf6?style=for-the-badge)](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin)

> **▶ [Open & edit in cenius.ai](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin)** — one click to an editable workspace: describe changes in plain English, get an instant preview, one-click deploy and host. Modifications made on the platform come with full rebrand & relicense rights.

_Local clone? See [Quick start](#quick-start) below. cenius.ai is the zero-setup path._

## Demo

![Driftwatch Config Drift Auditor — monitoring dashboard](.github/media/poster.png)

![Driftwatch Config Drift Auditor demo — monitoring dashboard built with Kotlin/Ktor](.github/media/hero_flagship.gif)

▶ **[See it in action](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin)** — full demo on the project page · [MP4](.github/media/demo.mp4)

## Screenshots

<img src=".github/media/shot-1.png" width="32%" alt="Driftwatch Config Drift Auditor monitoring dashboard screenshot 1"/> <img src=".github/media/shot-2.png" width="32%" alt="Driftwatch Config Drift Auditor monitoring dashboard screenshot 2"/> <img src=".github/media/shot-3.png" width="32%" alt="Driftwatch Config Drift Auditor monitoring dashboard screenshot 3"/>

## Quick start

```bash
./install.sh   # installs dependencies + seeds demo data
```

See [`INSTALL.md`](INSTALL.md) for full setup and usage instructions.

## Architecture

The repository contains 63 files of Kotlin/Ktor source, organised under `data/`, `gradle/`, `src/`. Starting up is just `./install.sh`: it installs what is needed and pre-fills the database so you have data to work with straight away. Step-by-step setup guide: [`INSTALL.md`](INSTALL.md).

## Usage guide

Everything below happens in the running app (`sh gradlew run --console=plain`, then
<http://localhost:8080>). Sign in as `cenius@cenius.ai` / `cenius`.

### 1. Read the estate at a glance

After signing in you land on **Drift overview**. The bento shows, from the seeded data:

* **Open findings** — 11 of the 13 findings recorded by the live run;
* **Compliant hosts** — 6 of 14 matched every baseline key;
* **Critical open** — 5 (missing keys and `security.*` regressions);
* the **drift trend per host group** line chart over the last eight completed runs;
* **Recent audit runs** and an **attention queue** of the highest-severity open findings.

Every number is computed from the database at request time. Nothing is hardcoded.

### 2. Work the drift report

1. Click **Drift report** in the rail.
2. Filter by severity `critical` and apply — the table narrows and the header states
   `filtered by severity critical`.
3. Click **Review** on a row (for example `edge-fra-02 · security.ssh.permit_root_login`).
4. The finding page shows the declared baseline (`no`) against what the host reported (`yes`), the
   severity, and the run that recorded it.

### 3. Acknowledge a finding

On the finding page, type a note and press **Acknowledge**.

_Full guide: [`USAGE.md`](USAGE.md)_

## FAQ

### How do I self-host Driftwatch Config Drift Auditor?

Grab the repo and run `./install.sh` — it handles packages and seed data in one go. After that, [`INSTALL.md`](INSTALL.md) walks you through starting the server. No external accounts required.

### How can I customize Driftwatch Config Drift Auditor without editing code?

Non-developers can use [cenius.ai](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin) to make changes. Describe your goal in everyday language and the platform delivers an updated, ready-to-run project — zero coding on your part.

### Which technology stack does Driftwatch Config Drift Auditor use?

Powered by Kotlin/Ktor. This repo is the real thing — full source, seed data, and all — ready to clone and start up.

### Can I build a business on Driftwatch Config Drift Auditor?

Yes. The code is Apache-2.0-licensed — use it, modify it, and ship it commercially. See [LICENSE](LICENSE).

### How do I make Driftwatch Config Drift Auditor my own brand?

Rebranding is straightforward under the MIT license — change what you want in the source. Or [open it on cenius.ai](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin): the platform handles the changes and grants full rebrand rights on the result.

## License & rebranding

Released under the [Apache License 2.0](LICENSE) (© 2026 Cenius AI) — free for personal and commercial use. The Cenius name/logo are trademarks (see NOTICE).

**Need a customized version?** [Remix this app on cenius.ai](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin) — modifications made on the platform come with **full rebrand & relicense rights** over your derivative.

## Built with cenius.ai

This entire application — code, design, seeded demo data — was generated on **[cenius.ai](https://cenius.ai)** from a plain-English description.

- 🚀 [Build your own app on cenius.ai](https://cenius.ai)
- 🎛️ [Remix Driftwatch Config Drift Auditor on the marketplace](https://cenius.ai/marketplace/p/driftwatch-config-drift-auditor?ref=gh&utm_campaign=driftwatch-config-drift-auditor-kotlin) — open it in a workspace, prompt for changes, and ship your own version.

More open-source apps: [the Cenius-ai catalog](https://github.com/Cenius-ai) · [showcase index](https://github.com/Cenius-ai/showcase)
