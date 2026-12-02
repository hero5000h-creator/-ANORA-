# App icon (مشكاة)

Original artwork: a hanging lamp (mishkat) with an eight-point star of light, gold on dark green.
`icons.js` holds the SVG (108 dp adaptive-icon viewBox, art inside the 66 dp safe circle).

Regenerate all icons (Android adaptive fg/bg/monochrome + legacy, iOS 1024, desktop png) from the repo root:

    node tools/icon/render.js green .

Then rebuild `desktop/build/icon.ico` from a 256 px render with Pillow.
