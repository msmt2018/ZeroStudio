---
name: "Material 3 Adaptive Personalization"
description: "Jetpack Compose Material 3 adaptive design system for Compact, Medium, and Expanded WindowSizeClass layouts with tactile state layers, dynamic theming, and AMOLED dark mode support."
---

## Overview

This design system translates **Jetpack Compose Material 3** adaptive guidelines into a cohesive, tactile personalization and system settings experience across **Compact** (portrait phone), **Medium** (foldable / portrait tablet), and **Expanded** (landscape tablet / desktop) form factors.

The visual language balances calm, high-legibility tonal surfaces with expressive lavender-violet primary accents (`#6750A4` / `#CFBCFF`), crisp `24dp` (`24px`) card containment, and authentic Material 3 state layers (hover 8%, focus/press 12%, ripple wave) paired with Compose `HapticFeedbackType` micro-feedback (`TextHandleMove`, `LongPress`, `ToggleOn`/`ToggleOff`).

## Colors

The palette follows the **Material 3** tonal color system seeded from `#6750A4`, supporting both **Light** (`#FDF7FF` surface) and **Dark** (`#141218` surface, with optional `#000000` AMOLED pure-black mode) polarities. Preset theme swatches are defined as mode-agnostic tokens so users can preview and switch seed palettes live.

- **Primary & Secondary:** Lavender-violet (`primary`, `secondary-container`) drives active navigation pills, checked switches, and segmented button selections.
- **Tonal Surfaces:** Nested hierarchy moves outward from `surface` (`#FDF7FF` / `#141218`) to `surface-container-low` and `surface-container-lowest` (`#FFFFFF` / `#0F0D13`) without heavy drop shadows.
- **Swatch Tokens:** Mode-agnostic preset colors (`swatch-sakura`, `swatch-bay`, `swatch-meadow`, `swatch-autumn`, `swatch-neutral`, `swatch-minimal`, `swatch-polar`, `swatch-coral`, `swatch-violet`, `swatch-teal`, `swatch-crimson`, `swatch-indigo`, `swatch-amber`, `swatch-ice`, `swatch-gold`, `amoled-black`) and **Monet (莫奈取色)** tri-tone palette tokens (`monet-lily-*`, `monet-sunrise-*`, `monet-haystack-*`, `monet-giverny-*`, `monet-rouen-*`, `monet-venice-*`) power the interactive theme picker.

```yaml
colors:
  swatch-sakura: "#F2B8C6"
  swatch-bay: "#4378A2"
  swatch-meadow: "#627F55"
  swatch-autumn: "#E6A938"
  swatch-neutral: "#2B2B2B"
  swatch-minimal: "#F5F6F7"
  swatch-polar: "#4C5E6B"
  swatch-coral: "#E86A42"
  swatch-violet: "#7C4DFF"
  swatch-teal: "#2A8C82"
  swatch-crimson: "#B83B5E"
  swatch-indigo: "#3B4CCA"
  swatch-amber: "#9C6644"
  swatch-ice: "#56CFE1"
  swatch-gold: "#C9A227"
  monet-lily-primary: "#6E8FA3"
  monet-lily-secondary: "#A8C3B8"
  monet-lily-tertiary: "#D7B4C4"
  monet-sunrise-primary: "#D97B48"
  monet-sunrise-secondary: "#6A8196"
  monet-sunrise-tertiary: "#E5B88B"
  monet-haystack-primary: "#C88D55"
  monet-haystack-secondary: "#7C6A87"
  monet-haystack-tertiary: "#E8C597"
  monet-giverny-primary: "#5D8A66"
  monet-giverny-secondary: "#C97B93"
  monet-giverny-tertiary: "#D6CFA8"
  monet-rouen-primary: "#8C7AA8"
  monet-rouen-secondary: "#C4A484"
  monet-rouen-tertiary: "#5B6B82"
  monet-venice-primary: "#B85A6C"
  monet-venice-secondary: "#5C7FA3"
  monet-venice-tertiary: "#E3B26F"
  amoled-black: "#000000"
  light:
    primary: "#4F378A"
    on-primary: "#FFFFFF"
    primary-container: "#6750A4"
    on-primary-container: "#E0D2FF"
    secondary: "#63597C"
    on-secondary: "#FFFFFF"
    secondary-container: "#E1D4FD"
    on-secondary-container: "#1F1635"
    tertiary: "#765B00"
    on-tertiary: "#FFFFFF"
    tertiary-container: "#C9A74D"
    on-tertiary-container: "#241A00"
    error: "#BA1A1A"
    on-error: "#FFFFFF"
    error-container: "#FFDAD6"
    on-error-container: "#410002"
    background: "#FDF7FF"
    on-background: "#1D1B20"
    surface: "#FDF7FF"
    surface-dim: "#DED8E0"
    surface-bright: "#FDF7FF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F8F2FA"
    surface-container: "#F2ECF4"
    surface-container-high: "#ECE6EE"
    surface-container-highest: "#E6E0E9"
    on-surface: "#1D1B20"
    surface-variant: "#E7E0EE"
    on-surface-variant: "#494551"
    outline: "#7A7582"
    outline-variant: "#CBC4D2"
    inverse-surface: "#322F35"
    inverse-on-surface: "#F5EFF7"
    inverse-primary: "#CFBCFF"
  dark:
    primary: "#CFBCFF"
    on-primary: "#381E72"
    primary-container: "#6750A4"
    on-primary-container: "#E0D2FF"
    secondary: "#CDC0E9"
    on-secondary: "#342B4B"
    secondary-container: "#4D4465"
    on-secondary-container: "#E9DDFF"
    tertiary: "#E7C365"
    on-tertiary: "#3E2E00"
    tertiary-container: "#C9A74D"
    on-tertiary-container: "#241A00"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#141218"
    on-background: "#E6E0E9"
    surface: "#141218"
    surface-dim: "#141218"
    surface-bright: "#3B383E"
    surface-container-lowest: "#0F0D13"
    surface-container-low: "#1D1B20"
    surface-container: "#211F24"
    surface-container-high: "#2B292F"
    surface-container-highest: "#36343A"
    on-surface: "#E6E0E9"
    surface-variant: "#494551"
    on-surface-variant: "#CBC4D2"
    outline: "#948E9C"
    outline-variant: "#494551"
    inverse-surface: "#E6E0E9"
    inverse-on-surface: "#322F35"
    inverse-primary: "#6750A4"
```

## Typography

Typography pairs **Red Hat Text** for headlines and section titles with **Instrument Sans** for dense body copy, controls, and Chinese/Latin UI labels, plus **Source Code Pro** for Jetpack Compose / WindowSizeClass technical telemetry badges.

```yaml
typography:
  display-lg:
    fontFamily: "Red Hat Text"
    fontSize: 36px
    fontWeight: 600
    lineHeight: 44px
    letterSpacing: -0.25px
  display-lg-mobile:
    fontFamily: "Red Hat Text"
    fontSize: 28px
    fontWeight: 600
    lineHeight: 36px
    letterSpacing: 0px
  headline-md:
    fontFamily: "Red Hat Text"
    fontSize: 24px
    fontWeight: 500
    lineHeight: 32px
    letterSpacing: 0px
  title-lg:
    fontFamily: "Red Hat Text"
    fontSize: 20px
    fontWeight: 500
    lineHeight: 28px
    letterSpacing: 0px
  title-md:
    fontFamily: "Instrument Sans"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 24px
    letterSpacing: 0.15px
  body-md:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 400
    lineHeight: 20px
    letterSpacing: 0.25px
  label-lg:
    fontFamily: "Instrument Sans"
    fontSize: 14px
    fontWeight: 500
    lineHeight: 20px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Instrument Sans"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0.4px
  mono-sm:
    fontFamily: "Source Code Pro"
    fontSize: 12px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

The layout implements **Material 3 WindowSizeClass** adaptive breakpoints on a strict `4dp`/`8dp` (`4px`/`8px`) grid:

- **Compact (`< 600dp` / 390px):** Compact `72px` vertical Navigation Rail or TopAppBar + single-column scrolling settings pane (`12px`–`16px` page margins, `12px` card gaps).
- **Medium (`600dp–840dp` / 768px foldable & portrait tablet):** `80px` Material 3 `NavigationRail` with top action pill + spacious single-column or 2-column swatch grid (`20px` pane padding, `16px` gutters).
- **Expanded (`>= 840dp` / 1280px landscape tablet & desktop):** `240px` `PermanentNavigationDrawer` with grouped category headers (`外观`, `系统`, `信息`) + **Two-Column Adaptive Grid** (`24px` gutters) separating primary visual theme swatches on the left from behavioral toggles and mode selectors on the right.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 16px
```

## Elevation & Depth

Hierarchy relies on **Material 3 Tonal Elevation** rather than drop shadows. Base background uses `surface` (`#FDF7FF` / `#141218`), navigation rails sit on `surface-container-low`, and interactive preference cards sit on `surface-container-lowest` (light) or `surface-container` (dark) with subtle `1px` `outline-variant` hairlines when needed for segmented controls and outlined buttons.

## Shapes

Material 3 rounded geometry emphasizes approachability and touch-target clarity: `24px` (`xl`) for preference cards, `9999px` (`full`) for navigation active pills, switches, segmented buttons, and color swatches, and `16px` (`lg`) for action icon containers.

```yaml
rounded:
  sm: 8px
  DEFAULT: 12px
  md: 16px
  lg: 20px
  xl: 24px
  full: 9999px
```

## Motion & Micro-interaction

Interactions follow Material 3 emphasized easing (`cubic-bezier(0.2, 0, 0, 1)`) and standard spring-like feedback:

- **Visual State Layers & Ripple:** Every clickable card, swatch, nav item, and button renders an expanding M3 ripple wave on press (`pointerdown`) and a subtle scale-down (`scale(0.97)`) on active press.
- **Tactile / Haptic Feedback Simulation:** Controls emit realistic Jetpack Compose `LocalHapticFeedback` events (`ToggleOn`, `ToggleOff`, `SegmentTick`, `SwatchConfirm`) surfaced via a non-intrusive live haptic pulse indicator so reviewers can inspect both visual and tactile timing.

```yaml
motion:
  state-change:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  ripple-expand:
    duration: 350ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-enter:
    duration: 280ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
```

## Voice & Content Strategy

All interface copy uses concise, natural **Simplified Chinese** matching Android / Material 3 system conventions:

- **Titles & Headings:** Short noun phrases (`个性化`, `主题`, `动态颜色`, `AMOLED 暗色模式`, `颜色模式`, `语言`).
- **Helper Subtitles:** Clear single-sentence explanations of system behavior (`是否基于壁纸动态生成 app 主题配色`, `在暗色主题中使用纯黑背景，适合 AMOLED 屏幕`).
- **Action Labels:** Direct verb phrases (`+ 导入`, `+ 新建`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Card** → `@components/card.html` — `card-elevated`, `card-action`, `card-interactive`, `card-interactive-2`
- **Toggle** → `@components/toggle.html` — `toggle-standard`, `toggle-label`, `toggle-description`
- **Typography** → `@components/typography.html` — `typography-display`, `typography-body`, `typography-label`
