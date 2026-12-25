# WithFam — approved Human Link / Coral Pop (v2.0)
Approved 25 December 2026. Replaces the earlier Shared Stride W and plum/amber exploration. Do not mix the previous logo or palette into new assets.
- Primary: #FF596A Coral Pop; dark on-primary / secondary: #150B14; supporting peach: #FFE0BA.
- Light UI: #FFF5F3 background, #FFFFFF surface, #231725 text.
- Approved mark: two unequal-sized circular heads and a single continuous bridge, representing mutual care and generations connected without control. Exact WithFam capitalization, Manrope Bold custom-tracked outlines. Use dark ink on light/coral and white on dark. Coral-only transparent logo is decorative on dark; do not use coral for normal text on a white/light surface.
## What is where
- Logos — primary, horizontal, vertical, symbol-only, full color, ink, black, white, light and dark variants, SVG and PNG.
- Wordmarks — exact wordmark-only versions.
- App Icons — Android / Google Play, iOS, dark and tinted art, adaptive separate layers, themed and small notification icons, SVG source.
- Splash Screens — Android system icon and static layout references.
- Website Assets — favicon, PWA, manifest, maskable icon, Apple touch, header and HTML.
- Social Media Assets — profile, covers, square/portrait artwork.
- Brand Guidelines — 9-page PDF, editable SVG pages.
- Editable Source Files — SVG masters, outline typography and Manrope fonts with OFL.
- Developer Resources — Android resource sample, iOS default app icon asset catalog, CSS and JSON color tokens, contrast evidence.
- Previews — approved mockups and final identity board.
## Android integration
Copy the relevant folders from Developer Resources/android-res into your existing module res tree. Keep the existing application theme and resource names unless you intentionally migrate them. Reference @mipmap/ic_withfam from manifest android:icon (and roundIcon if appropriate). v26 and v33 adaptive XML uses the 108dp foreground; mark fits central safe zone. Use @drawable/ic_withfam_notification for the notification small icon. Use the splash symbol in the platform/AndroidX SplashScreen configuration; the sample v31 style is an example, not a replacement for your existing theme. Legacy density icons are supplied with transparent corners. Google Play upload: google-play-icon-512.png (512x512 RGBA, full bleed, no baked-in rounding). Verify launcher mask and splash appearance in emulator/device.
## iOS integration
Copy the default AppIcon.appiconset catalog (or import the 1024 PNG) into the app target's Assets.xcassets. It is opaque and square, and platform masking applies. The separate dark/tinted art is provided for optional current SDK/appearance configurations, not a promise of compatibility for every target. Use static splash layout only as design inspiration and configure native launch screen in Xcode.
## Web integration
Copy Website Assets to your public directory. Update relative manifest icon paths and start_url if your deployment uses a subpath. Insert favicon-snippet.html in the page head as appropriate. Edit theme tokens CSS/JSON in Developer Resources. Use header SVG (light or dark).
## Accessibility & privacy
All token foreground/background text pairs shown in contrast-results.json pass 4.5:1. Action fill/label has 6.32:1 contrast. Color-vision simulations compare estimated primary-on-ink pair; not a guarantee of individual perception. Maintain a visible outline for coral actions on pale surfaces. Use explicit labels and icons for arrival, paused sharing, warnings and SOS. Allow text scaling. All maps/screens are illustrative, not live location data or a shipped application. Use clear consent, pause/revoke controls and visible location-sharing status; never imply guaranteed safety.
## Tests and sources
- WCAG 2.2: https://www.w3.org/TR/WCAG22/ (1.4.1, 1.4.3 and 1.4.11)
- Machado, Oliveira & Fernandes (2009), color-vision simulation: https://lume.ufrgs.br/bitstream/handle/10183/27630/000751721.pdf#page=1; tritan column is severe tritanomaly approximation.
- Android adaptive: https://developer.android.com/develop/ui/compose/system/icon_design_adaptive
- Android splash: https://developer.android.com/develop/ui/views/launch/splash-screen
- Play assets: https://support.google.com/googleplay/android-developer/answer/9866151
- Apple app icons: https://developer.apple.com/design/human-interface-guidelines/app-icons
- Manrope OFL: https://github.com/google/fonts/blob/main/ofl/manrope/OFL.txt
- Noto fonts: https://github.com/notofonts/noto-docs/blob/main/docs/website/use.md
Design guidelines are complete; trademark searches, OS build checks, product implementation, and real-user validation remain separate.
