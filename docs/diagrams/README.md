# Diagrams

> **Back to:** [documentation home](../README.md)

Every diagram is written in [Mermaid](https://mermaid.js.org/) **inside the chapter that explains it**. The chapter is the source of truth. This folder holds copies made for tools that need separate files.

| Path | What |
| --- | --- |
| [`INDEX.md`](INDEX.md) | Generated list of every diagram, with its title and chapter |
| [`source/`](source) | One `<id>.mmd` file per diagram (generated) |
| `rendered/` | SVG output, after you run the render command below (not committed yet) |
| [`extract-diagrams.mjs`](extract-diagrams.mjs) | Copies every diagram that has a `%% id:` line from the Markdown into `source/` |

## Viewing

- **GitHub** renders Mermaid blocks in Markdown automatically.
- **VS Code:** install a Mermaid preview extension (for example *Markdown Preview Mermaid Support*), then open the Markdown preview.
- **Browser:** paste a `.mmd` file into <https://mermaid.live>. Only paste diagrams you are allowed to share: the site runs in your browser, but treat it as an external tool.

## Updating

1. Edit the diagram in its chapter. Keep the header:
   ```text
   ---
   title: Human readable title
   ---
   %% id: kebab-case-id
   ```
2. Re-generate the copies:
   ```bash
   node docs/diagrams/extract-diagrams.mjs
   ```

## Rendering to SVG or PNG

Rendering needs the Mermaid CLI, which drives a headless Chrome. This was **not done** while writing these docs, because the Chrome download is blocked in that environment. Run it on a machine with internet access:

```bash
cd docs/diagrams
mkdir -p rendered
# one diagram
npx -p @mermaid-js/mermaid-cli mmdc -i source/unified-architecture.mmd -o rendered/unified-architecture.svg -b white
# all diagrams
for f in source/*.mmd; do
  npx -p @mermaid-js/mermaid-cli mmdc -i "$f" -o "rendered/$(basename "${f%.mmd}").svg" -b white
done
```

Use `-o …png` for PNG. If `npx` cannot start Chrome, install it with `npx puppeteer browsers install chrome-headless-shell`, or point `PUPPETEER_EXECUTABLE_PATH` at an existing Chrome or Chromium.

## Conventions

| Rule | Why |
| --- | --- |
| Every diagram has a `title` and an `%% id` | Readers know what they are looking at. The extractor names the file after the id. |
| Same colours everywhere (see the [legend](../README.md#colour-legend-same-in-every-diagram)) | A component has the same colour in every picture |
| Dashed borders or arrows = not implemented, unused, or proposed | The planned system is never confused with the real one |
| No `;` inside sequence-diagram messages or notes | Mermaid treats `;` as a line break there, which breaks the diagram |

All diagrams were checked with the Mermaid parser (mermaid 12.4.1) when these docs were written.
