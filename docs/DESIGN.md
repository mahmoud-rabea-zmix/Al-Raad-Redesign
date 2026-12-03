# Al-Raad — Full Visual Redesign
Branch: `muse/visual-redesign` | PR: `[Muse] Full visual redesign`
Status: Do not merge — visual review only

## 1. Goal
A person opening the old version must see at first launch that the app
was literally changed. New design system, new icons, new player, new
browser, new Library/Settings. Functionality unchanged.

## 2. Design Principles
1. Arabic RTL-first. Layout, icons, gestures mirror in RTL.
2. Dark theme first. One dark palette, no light-theme flash.
3. One thumb reach. Primary actions in bottom 40% of screen.
4. Posters first. Imagery drives Home / Library, not lists of text.
5. Motion = meaning. 250ms navigation, staggered lists, spring sheets.

## 3. Color Palette — Exact Hex
| Token | Hex | Usage |
|---|---|---|
| Background | `#0B0F14` | App background, screens |
| Surface | `#12181F` | Cards, sheets, bars |
| Surface Elevated | `#1A222D` | Dialogs, menus, player controls |
| Border | `#26303C` | 1dp card / input borders |
| Primary / Raad Red | `#FF3D2E` | CTA, active tab, progress, seek |
| Primary Dark | `#C1271B` | Pressed state |
| Accent Gold | `#FFC53D` | Seek thumb, badges, ratings, sniffer live dot |
| Text Primary | `#FFFFFF` | Titles, body |
| Text Secondary | `#A8B3C0` | Subtitles, metadata |
| Text Disabled | `#5C6B7A` | Disabled |
| Success | `#22C55E` | Connected, downloaded |
| Error | `#EF4444` | Errors, DRM / blocked |
| Scrim | `#B3000000` | Overlays (70% black) |

Gradients:
- Poster: `#00000000` -> `#CC0B0F14` bottom
- Header: `#0B0F14` -> `#000B0F14` fade

## 4. Typography — Exact Fonts & Sizes
Fonts: `Cairo` + `Tajawal` for Arabic, `Inter` for Latin / numbers.
All text uses `FontFamily` defined in `Type.kt`.

| Style | Font | Size | Weight | LineHeight |
|---|---|---|---|---|
| Display | Cairo Bold | 28sp | 700 | 36sp |
| Title | Cairo Bold | 22sp | 700 | 28sp |
| Headline | Cairo SemiBold | 18sp | 600 | 24sp |
| Body | Tajawal Regular | 15sp | 400 | 22sp |
| Body Bold | Tajawal Bold | 15sp | 700 | 22sp |
| Label | Tajawal Medium | 13sp | 500 | 18sp |
| Caption | 【entity-Inter¦canonical_name=Inter】 Medium | 12sp | 500 | 16sp |
| Button | Cairo Bold | 15sp | 700 | 20sp |

Letter spacing: -0.2sp for titles, 0sp body.
Numbers / URLs always LTR, `Inter`.

## 5. Spacing, Radii, Elevation
Spacing scale: 4 / 8 / 12 / 16 / 24 / 32dp
Screen padding: 16dp sides, 24dp top for headers
Card padding: 16dp, List item gap: 12dp

Radii:
- Cards: 20dp
- Buttons: 14dp
- TextFields / URL pill: 999dp
- Chips: 999dp
- Bottom Sheets: 28dp top only
- Dialogs: 24dp
- Poster: 16dp

Elevation: Cards 0dp + 1dp border, Sheets 8dp, Dialogs 12dp.
Press: scale 0.97, ripple in Primary 12% alpha.

## 6. Icon List — Every Screen / Tab
All icons are Material Symbols / vector drawables, 24dp, 2dp stroke.
Filled = active, Outline = inactive.

| Location | Icon | State |
|---|---|---|
| Tab: Home | `home` | filled when active |
| Tab: Browser | `language` / `public` | filled when active |
| Tab: Library | `video_library` | filled when active |
| Tab: Settings | `settings` | filled when active |
| Home header | `bolt` (Raad) logo mark | Primary |
| Browser: Back | `arrow_back` (mirrored in RTL) | — |
| Browser: Forward | `arrow_forward` | — |
| Browser: Reload | `refresh` | — |
| Browser: Home | `home` | — |
| Browser: Sniffer | `radar` + Gold dot when stream found | — |
| Browser: Tabs | `tab` + count badge | — |
| Player: Play/Pause | `play_arrow` / `pause` 64dp | — |
| Player: Seek -10s | `replay_10` | — |
| Player: Seek +10s | `forward_10` | — |
| Player: Fullscreen | `fullscreen` / `fullscreen_exit` | — |
| Player: Speed | `speed` | — |
| Player: Quality | `tune` / `hd` | — |
| Player: Subtitles | `closed_caption` | — |
| Player: Lock | `lock` | — |
| Library: Search | `search` | — |
| Library: Filter | `filter_list` | — |
| Library: Grid | `grid_view` | — |
| Library: Empty | `movie_filter` 72dp | — |
| Settings: Appearance | `dark_mode` | — |
| Settings: Player | `play_circle` | — |
| Settings: Browser | `language` | — |
| Settings: Diagnostics | `bug_report` | — |
| Settings: About | `info` | — |

## 7. Screen-by-Screen

### 7.1 Splash / First Launch
- Full `#0B0F14`, centered Raad bolt in Primary 72dp, wordmark Cairo 28sp.
- Gold progress shimmer, 600ms fade to Home.
- This is the first “it changed” signal.

### 7.2 Home
- Top bar: Logo + Search pill + Avatar.
- Hero card: Featured poster, 16:9, gradient overlay, Play CTA.
- Horizontal rails: Continue Watching, Trending, Recently Added.
- Cards: 160dp wide, 20dp radius, title + meta below.

### 7.3 Browser (In-App)
- URL pill: Surface Elevated, 999dp, lock icon, domain in Primary.
- Progress bar: 3dp, Primary, under URL bar.
- Bottom toolbar: Back / Forward / Reload / Sniffer / Tabs / Menu.
- Sniffer badge: Gold dot + count. Tap opens Stream Picker sheet.
- Empty state: Globe icon + “Paste a link to start” + Paste button.

### 7.4 Video Player
- Controls auto-hide after 3s, tap to show.
- Top overlay: Back, Title, Cast / More.
- Center: Replay10 / Play-Pause 64dp / Forward10.
- Bottom: Seek bar 4dp track, Gold thumb 14dp, time LTR, Speed + Quality + Subtitles + Fullscreen.
- Stream Picker: Bottom sheet 28dp radius, list of streams, quality badge, DRM badge (never bypassed).
- Gestures: Left side brightness, right side volume, double-tap seek.
- Lock mode hides all except unlock.

### 7.5 Library
- Search pill + Filter chips: All / Movies / Series / Downloads / History.
- Grid 2-col, 12dp gap, poster cards.
- Long-press: Delete / Share / Details.
- Empty state: Large icon, CTA to Browser.

### 7.6 Settings
- Grouped sections with 20dp cards: Appearance, Player, Browser, Library, Diagnostics, About.
- Switches in Primary, chevrons mirrored in RTL.
- Language: Arabic (default) / English toggle, RTL flips instantly.
- Diagnostics: Copy logs button, version, device info.

## 8. RTL + Dark Theme
- `android:supportsRtl="true"`, `LayoutDirection` from locale.
- All arrows / seek / back icons auto-mirror.
- Text alignment: Start, never Left/Right hardcoded.
- Dark only: `isSystemInDarkTheme()` forced to dark palette.

## 9. Animations
- Navigation: 250ms fade + slide 12dp, EaseOutCubic.
- Lists: Staggered fade 40ms per item, max 8 items.
- Sheets: Spring damping 0.8, 300ms.
- Buttons: scale 0.97 on press, 120ms.
- Player controls: fade 200ms, seek thumb scale 1.2 on scrub.
- No animation blocks playback.

## 10. What Did NOT Change
- Browser engine, stream sniffer detection logic, Media3 ExoPlayer setup,
  Library storage, Diagnostics collection.
- No DRM bypass. DRM-protected streams show badge + error state only.
