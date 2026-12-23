# Check coloring sheets

1. Put PNG, JPG, WebP or PDF files in a folder named `sheets` at the top of the repo, with one subfolder per pack. Git ignores that folder, because the repo is public.
2. Run `./gradlew -q :packtool:run --args="review sheets"`.
3. Open `packtool/build/review.html`. Every section has its own tint, so a leak shows as one color crossing a line. **Tap to fill** colors one section at a time, the way the app will.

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
