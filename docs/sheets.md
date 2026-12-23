# Check coloring sheets

1. Put PNG, JPG, WebP or PDF files in a folder named `sheets` at the top of the repo, with one subfolder per pack. Git ignores that folder, because the repo is public.
2. Run `./gradlew -q :packtool:run --args="review sheets"`.
3. Open `packtool/build/review.html`. Every section has its own tint, so a leak shows as one color crossing a line. **Tap to fill** colors one section at a time, the way the app will. **Original** shows the sheet before its lines were cleaned up, so you can switch back and forth and spot lost details.

Sheets are processed one at a time, so a big folder is fine. Images over 50 million pixels, about 7000 x 7000, are refused. Shrink them first.

## Processed isn't approved

The tool can tell that it finished a sheet. It can't tell whether the sheet is good to color. A sheet is approved only when a person has looked at it and checked that:

- **All sections** shows no color crossing a line.
- **Original** shows nothing that is missing from the cleaned-up lines.
- The parts a kid would want to color each fill with one tap, and few are too small to hit.

Leave a sheet out of the app until it is approved.

## Fix a sheet

Next to the sheet, add a file with the same name plus `.properties`, such as `bee.webp.properties`. For one page of a longer PDF, use `book.pdf-2.properties`. Include only what you want to change, such as `gapBridge=8`, then run the tool again.

| Setting | Normal | Change it when |
| --- | --- | --- |
| `gapBridge` | 4 (0 to 12) | Color leaks through a gap: raise it. One shape is split where there is no line: lower it |
| `lineDarkness` | 25 (5 to 90) | Faint lines are missed: lower it. Shading or stains become lines: raise it |
| `speckSize` | 20 (0 to 5000) | Dirt shows up: raise it. Small dots disappear: lower it |
| `crop` | `0,0,0,0` | Cut off a logo or page edge: left, top, right, bottom, in percent |
| `rotate` | 0 | The sheet is sideways: 90, 180 or 270, clockwise |

## Generated sheets

`./gradlew :core:test` checks ten generated sheets and saves them. To look at them, run `./gradlew -q :packtool:run --args="review core/build/generated-sheets"`.

## Known limits

- It is fine to turn a sheet down. Shading, gray fills, heavy texture, color art and photos of paper often don't work.
- A gap wider than `gapBridge` leaks, measured on the finished page, where the long side is 2048 pixels.
- An opening about as narrow as `gapBridge` looks like a gap, so a thin neck can be split. Raising `gapBridge` splits more of them.
- When closing a gap cuts off a sliver narrower than about twice `gapBridge`, the sliver joins the neighbor it touches most, which isn't always the right one.
- Shapes drawn with open or dashed lines aren't sections. They join the area around them.
- A sheet with no frame has one background section that runs around the art. Art that touches the edge can cut it into several.
- Logos and page text stay in the picture unless you use `crop`.
- JPEG smudges can thicken lines slightly or leave specks.
