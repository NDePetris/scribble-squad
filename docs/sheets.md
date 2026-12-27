# Check coloring sheets

1. Put PNG, JPG, WebP or PDF files in a folder named `sheets` at the top of the repo, with one subfolder per pack. Git ignores that folder, because the repo is public.
2. Run `./gradlew -q :packtool:run --args="review sheets"`.
3. Open `packtool/build/review.html`. Every section has its own tint, so a leak shows as one color crossing a line. **Tap to fill** colors one section at a time, the way the app will. **Original** shows the sheet before its lines were cleaned up, so you can switch back and forth and spot lost details.

Sheets are processed one at a time, so a big folder is fine. Images over 50 million pixels, about 7000 x 7000, are refused. Shrink them first.

Parents can also add single sheets on a tablet, in the parent area. `SPEC.md` says how that works. This page is about packs that come with the app.

## Processed isn't approved

The tool can tell that it finished a sheet. It can't tell whether the sheet is good to color. A sheet is approved only when a person has looked at it and checked that:

- **All sections** shows no color crossing a line.
- **Original** shows nothing that is missing from the cleaned-up lines.
- The parts a kid would want to color each fill with one tap, and few are too small to hit.

Only approved sheets get into a pack. Each sheet has a review code on the page. To approve sheets, run `./gradlew -q :packtool:run --args="approve sheets 1a2b3c4d 5e6f7a8b"` with their codes. This writes `approved=` and the SHA-256 of the lines, sections and small picture into the sheet's settings file. If the sheet, its settings or the tool change what comes out, the approval doesn't fit anymore and the sheet has to be looked at again.

## Make packs

1. Put a `pack.properties` into the pack's folder, with `id=ocean-friends` and `title=Ocean Friends`.
2. Add `id=turtle` and `title=Sea Turtle` to each sheet's settings file, and for yourself `source=` and `rights=`. Those two stay on the computer.
3. Run `./gradlew -q :packtool:run --args="build sheets"`. The packs go to `private-packs/packs`, which Git ignores, and the next build of the app has them.

**Never remove or change what is finished.** Children's pictures need it. The tool never makes a finished page again, and stops if a sheet or pack behind one is gone. Changed art needs a new `id`. To take a pack away from children, add `retired=true` to its `pack.properties`. To show a finished sheet in another pack, add `shownIn=` and that pack's ID to the sheet's settings file. Leave the sheet itself in its old folder.

Keep the `sheets` and `private-packs` folders safe, but not in this repo: a release needs both. Store them as zip files. Some shared folders add hidden data to PNG files, and then a finished page no longer matches the release list.

## The Art Studio

The eight sheets in `app/src/main/assets/packs/art-studio` have no lines, so the tool doesn't make them. They were made once and are finished: never change or remove them. `SPEC.md` says what is special about them. `packtool check` also locks how they paint, with a line that ends in `/painting` for each in the release list.

## Fix a sheet

Next to the sheet, add a file with the same name plus `.properties`, such as `bee.webp.properties`. For one page of a longer PDF, use `book.pdf-2.properties`. Include only what you want to change, such as `gapBridge=8`, then run the tool again.

The same file holds the notes for making packs, which are explained above.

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
