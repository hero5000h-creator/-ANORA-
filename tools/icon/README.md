# App icon (المشكاة المُحسّنة)

Original artwork: the hanging mishkat lamp with an eight-point star of light, gold on dark green.
Redrawn 2026-12-31 with logo-design-skill (github.com/kaankiziltug/logo-design-skill, MIT): one hanger instead
of three thin chains, a bolder glass outline and a larger true khatam star, so it reads at small sizes and in one
colour. The Windows .ico uses a simpler cut (no hanger, larger star) for 16, 24 and 32 px.

`icons.js` holds the SVG (`iconLampBold`, 108 dp adaptive-icon viewBox, art inside the 66 dp safe circle).
The other options (mushaf, thin lamp, niche, letters) stay in the file for reference.

Regenerate every icon from the repo root:

    node tools/icon/render.js green .

It writes Android adaptive fg/bg/monochrome + legacy + launch splash, iOS 1024, desktop png, Microsoft Store
tiles (desktop/build/appx), the website icons (docs/img) and store/play/icon-512.png.
Then pack `desktop/build/icon.ico` with Pillow from `_ico256.png` plus `_ico16/24/32.png` as append_images, and delete the `_ico*.png` files.
The three in-app drawings in src/app.html (.spi on the opening screen, .sx-lamp, .su-lamp) are the same art.
