# Clock Widget

Android home-screen widget app with realistic watch dials. Pick a dial, put it on your home screen — the widget ticks every minute, with a live second hand on analog dials.

## Screenshots

<table>
<tr>
<td><img src="screenshots/home-screen-analog.jpg" width="270" alt="Analog dial on the home screen"></td>
<td><img src="screenshots/home-screen-digital.jpg" width="270" alt="Big Hour digital dial on the home screen"></td>
<td><img src="screenshots/gallery.jpg" width="270" alt="Dial gallery"></td>
</tr>
<tr>
<td><img src="screenshots/studio.jpg" width="270" alt="Studio — Slats with live tick"></td>
<td><img src="screenshots/app-home.jpg" width="270" alt="Dial home with featured Slats"></td>
</tr>
</table>

## What it has

- **Realistic watch dials** — each keeps its own case shape from its photo (round stays round, squircle stays squircle), all the same size
- **Digital** — one digital dial, "Black"; **Hybrid** — one hybrid clock, "Hybrid Square" (analog disc and digital time in separate zones that never overlap); **word clocks** with glowing letters
- **Studio** — customise the kept dials: 10 fonts with a weight slider, face styles (Glass / Translucent / Adaptive / Normal), digital layout (one row or stacked), show/hide colon and time size, hybrid position and size sliders, colours (swatches, colour wheel, From photo)
- **Slats** — featured slat clock: shaded vertical slats over rotating number rings, lacquered rim, white capsule window with the time. Recolour it from the Studio
- **In-app updates** — on open, the app checks GitHub releases and offers new versions to download and install without leaving the app
- **Live second tick** on analog dials (needs unrestricted battery permission)
- **Responsive sizing**, date window on all analog dials, word clocks with glowing letters
- Tap the widget only opens the app — dials change inside the app

## Widget stays on time

v2.2 fixed a frozen-clock bug: the widget now re-renders every minute through two independent paths (a minute alarm plus a foreground tick service), and opening the app repairs a stalled update chain. Needs unrestricted battery + exact alarms for the most reliable ticking.

v2.3 added a soft frosted-glass look to the digital and hybrid widget backgrounds: each style keeps its own background colour at ~60% opacity, so the home-screen wallpaper faintly shows through, with a soft top light and a bright rim. Analog dials are unchanged.

v3.9.6 removed the photo dials ("From photo") and applied the three refinements from the fixed source: sweep runs only while seconds are shown, and the in-app update dialog only closes once the installer actually opens, with an error message telling you to check the connection or allow installing apps from this source. A phone that had photo dials saved opens on the French dial instead, and the saved photo files are deleted.

v2.4 cut the Digital section from 38 dials to the 19 most distinct ones, removed the Device, Battery, Calendar and Quick-tools widgets, added the featured Slats clock (red slats over rotating number rings), and added in-app update checks: when a new release is published here, opening the app offers it to download and install without leaving the app.

## Build

Open in Android Studio (minSdk 26, targetSdk 34, compileSdk 37) or build with Gradle. Internet is used only to check GitHub releases for app updates; no accounts, no data leaves the phone otherwise.

v3.3 — the Slats capsule now always shows the seconds, small, next to the minutes (05:40:23), ticking every second with the live tick.

v3.4 — Klokers KLOK-01 dial added to Featured.

v3.5 — Klokers fixes: orange locked so Studio colours can't recolour it, minute numbers every 5 minutes, inner SECOND ring with fine ticks and a SECOND label, bigger orange centre disc, longer top marker, orange triangle at 3 o'clock, grey fabric strap.

v3.6 — slimmer dial body.

v3.7 — case lugs removed from every dial (strap band stays).

v3.8 — kept only 1 digital ("Black") and 1 hybrid ("Hybrid Square"); the other 18 digital styles, 6 hybrid styles, Classic Seiko Gold digital and the "Sunset" Studio preset were removed. Word clocks kept. Studio rebuilt: 10 fonts with weight slider, face styles, digital layout/colon/time size, hybrid position and size sliders, Reset customisation, 13 colour swatches + colour wheel + From photo.

v3.2 — fixes: a White colour picked in the Studio was ignored on Apply (white is -1, the old "none" marker); the Slats minute ring showed 00 instead of 60; wallpaper detection failed on phones that return hardware bitmaps; the Studio preview could crash while swapping frames; system Back now returns to the gallery. New: a redesigned app (bottom navigation, gallery filters, tabbed Studio), nicer Slats with Studio colour control, and half of the digital designs moved into the Studio.

v3.9.9 — three new Featured dials from photos: Noir 24 (dark hybrid — big hour over a 24-hour strip, orange minute strip, date, weather, battery), Chrono (white chronograph — 30-minute and 12-hour subdials that follow the real time, date window at 3), Planetarium (starry blue dial — orbit rings, planets, month ring with a gold marker on the current month, gold case).

v3.9.10 — Noir 24: 12-hour option in the Studio (12-hour strip with an AM/PM marker), and seconds — a small seconds readout at the bottom, ticking every second while "Show seconds" is on, in the preview and on the widget.

v3.9.11 — Planetarium: zodiac names paired with the months on the ring, plus degree numbers 0–330 at the outer edge (January stays at the top, planets fixed as in the photo). Noir 24: orange minute marker on the edge track at the current minute, and a thin orange seconds arc sweeping the edge while "Show seconds" is on.
v3.9.12 — Noir 24: Aurora light — Good Lock-style coloured glow inside the face, drifting slowly with the time. On by default; Studio → Face → "Aurora light" picks three colours to make your own mix, with Lagoon, Ultraviolet and Ember presets.
v3.11 — Two new Featured dials from his photos: Nothing (six round black dot-matrix faces — striped time, temp + battery arcs, overlapping circles, analog mini + date, time + date circle, concentric rings; the widget swipes between the six faces, the app preview swipes too) and Braun (clean white face, big red hour numerals, small blue minute numerals 1-60, BRAUN under 12, quarter labels, red hour hand, blue minute hand). Klokers: the seconds X is now one straight line. The photo's KCAL/STEPS rings have no data source in the app, so the Nothing faces show the real battery % there instead, labelled BATTERY.
v3.10 — Antigravity's cleanup pass over v3.9.12: renderer, Studio and MainActivity refactored; widget receiver fixed to exported, update check moved to the modern signing API. Aurora, Telegram button and updater unchanged.
v3.11 — Two new Featured dials from his photos: Nothing (six round black dot-matrix faces, swipeable in the widget) and Braun (clean white wall clock, large numerals, quarter-past wording). Klokers second hand: the X is gone, now one straight orange line with a pointed arrow tip. App icon changed to Chrono (white chronograph) at his pick.
v3.12 — Chrono icon fixed: the four 12/3/6/9 tick marks were missing from the first cut — added, so it matches the direction he picked.
v3.13 — App icon replaced with his Klokers picture (glowing blue edge, silver dial). The picture's 6 and 9 were swapped — fixed (6 at the bottom, 9 on the left). Chrono vector kept as the notification small icon.

v3.19 — HD pass: widgets now render at your phone's real resolution (the old 480 px cap is gone; the limit comes from the screen size), in-app previews use the real screen density, Studio previews are 1.5x sharper, gradients are dithered (no banding on dark dials), text is subpixel-positioned, dial grain scales with resolution, Slats numbers use a 2x sharper glyph atlas, and previews downscale with high-quality filtering.
