# Vendored agent skills

These skills are copied from the GitHub repository
[chrisbanes/skills](https://github.com/chrisbanes/skills) (Apache-2.0, see `LICENSE`).

- Source commit: `ed1d97f452f61ff88a5c76fecf7227cef6e6ccb1` (main, fetched 2026-12-31)
- Package layout: Agent Plugins v1.0.0 (`plugin.json` + `skills/<name>/SKILL.md`)
- Included skills:
  - `compose-animations` — used for the popup card enter/exit, drag and content transitions
  - `compose-state-and-effects` — referenced by the animation skill
  - `compose-performance` — referenced by the animation skill
  - `compose-component-design` — companion composition guidance

They are referenced by `notes.md` (2026-12-31 popup fix round) and are not part of the
Android build inputs.
