# Anime Character Bible — Office sprites (PENDING, not implemented)

Goal: replace Kenney boxy sprites (`kenney_chars.png`) with anime chibi
characters matching the night-ops office theme. User approved the design
direction but execution is on hold until user generates/reviews assets.

## Characters (6 agents + 1 generic)

| Agent | Zone | Design |
|---|---|---|
| Gemini | exec — supervisor | silver-white long hair, black suit + cyan tie, calm manager |
| Devin Local | eng — builder | orange-brown hair + headphones, orange hoodie, focused |
| OpenCode Local | dev — UI | messy purple hair, cyan cap backwards, lavender tee, cheerful |
| Kilo | display — flashy | pink twin-tails, magenta stage jacket w/ glow trim, idol energy |
| Hermes Local | lounge — sage | messy brown hair, earth-tone robe/cardigan, calm sleepy vibe |
| Groq | research | dark blue hair, white lab coat + glasses, thoughtful |
| Generic | fallback | yellow-green hoodie mascot, friendly |

## Asset spec (matches ObliqueArt.sheet layout)

Current engine expects: sprite sheet, `CELL=96` px cells,
layout = characters stacked vertically, each occupying 3 anim rows
(idle / walkA / walkB) x 4 direction columns (S/E/N/W via agentCol).
Any new sheet must be sliced to that grid or ObliqueArt.agentCol/
agentRow/charIndex adapted to the new layout.

## Generation prompts (per character — paste into ChatGPT/image gen)

Base template (repeat per character):

```
Chibi anime character sprite sheet for a 2D office simulation game.
Grid layout: 1 row x 6 equal columns.
Frame 1: idle standing pose, front view.
Frames 2-6: walk cycle, side view facing right, legs in different
stride positions.
Style: cel-shaded anime, clean bold outlines, flat vibrant colors,
chibi proportions (big head, small body), full body visible
head-to-toe, same character in every frame, same scale, feet on a
common baseline, evenly spaced cells.
Background: solid pure magenta #FF00FF, no shadows, no text,
no ground.
```

Per-character suffix:

- Gemini: "young manager type, long silver-white hair, confident
  smile, formal black suit jacket, white shirt, cyan necktie, dark
  pants, black shoes. Calm authoritative expression."
- Devin: "male engineer, messy orange-brown hair under headphones,
  orange hoodie with black drawstrings, dark jeans, sneakers,
  focused expression, small tool/wrench emblem on hoodie."
- OpenCode: "creative designer, messy purple hair, cyan baseball cap
  worn backwards, loose lavender t-shirt, dark shorts, sneakers,
  cheerful expression, paint-splatter pattern on shirt."
- Kilo: "flashy idol type, hot pink twin-tail hair, magenta stage
  jacket with glowing trim, black shorts, platform boots, energetic
  confident pose, star accessories."
- Hermes: "relaxed sage type, messy brown hair, loose earth-tone
  robe/cardigan (olive green + brown), simple sandals, calm
  sleepy-friendly expression, small leaf accessory in hair."
- Groq: "young scientist, dark blue hair, white lab coat over blue
  shirt, round glasses, dark pants, white shoes, thoughtful
  expression, small flask/badge on coat."
- Generic: "neutral chibi mascot, yellow-green hooded jacket, dark
  pants, simple friendly face, no accessories."

## Known risks

- AI sheets drift between frames (proportions/outfit details) —
  generate per character, keep frames few (idle + 2-3 walk).
- Walk cycles may look stiff; acceptable fallback = idle + subtle
  bob, or keep reduced-motion path.
- Needs chroma-key (magenta) -> transparent, then slice to grid.
- If AI output unusable: user can hand-generate via ChatGPT and drop
  PNGs into DCIM/projek1 or Download; pull via `omalauncher get`.

## Pipeline once assets arrive

1. Slice PNGs -> per-character cells -> assemble sheet matching
   ObliqueArt expectations (or adapt agentCol/agentRow/charIndex).
2. Replace `app/src/main/assets/.../kenney_chars.png`.
3. Build via `gh workflow run build.yml --ref feature/big-update`,
   install APK, verify on device.
