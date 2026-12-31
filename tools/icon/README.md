# App icon («مشكاة النور»)

Original artwork, chosen 2026-12-31: a mishkat in its first sense, a niche in a wall, holding a glass with an
eight-point star of light (the Verse of Light: niche, glass, shining star). Gold on dark green.
Drawn and tested with logo-design-skill (github.com/kaankiziltug/logo-design-skill, MIT): built in a 256 box,
passes the skill's SVG audit at 100/100 and still reads at 16 px and in one colour.

`icons.js` holds the SVG (`iconNiche`, 108 dp adaptive-icon viewBox, art inside the 66 dp safe circle).
The older options (mushaf, hanging lamp, letters) stay in the file for reference.

Regenerate every icon from the repo root:

    node tools/icon/render.js green .

It writes Android adaptive fg/bg/monochrome + legacy + launch splash, iOS 1024, desktop png, Microsoft Store
tiles (desktop/build/appx), the website icons (docs/img) and store/play/icon-512.png.
Then rebuild `desktop/build/icon.ico` from `_ico256.png` with Pillow and delete `_ico256.png`.
The three in-app drawings in src/app.html (.spi on the opening screen, .sx-lamp, .su-lamp) are the same art.
