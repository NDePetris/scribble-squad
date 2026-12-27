# Scribble Squad: v1 and full version spec

Dec 22, 2026 · @Nick

## Summary

Scribble Squad is a private, ad-free coloring app for Fire tablets, built for kids aged 6 to 10. In v1, a child picks a sheet, colors it with drawing tools or tap-to-fill, and can watch the picture replay from the first stroke. New sheets are prepared as packs on a computer and arrive inside app updates.

V1 succeeds if three things are true:

- Fill and stay-inside work on at least 13 of 15 sheets taken from real websites, with no hand editing of the images.
- Drawing keeps up with a finger on the oldest tablet in the house.
- No child loses a picture.

The full version adds three ways to bring in sheets on the tablet itself, more kinds of art, and ways to print and back up finished pictures.

## Decisions and defaults

**Confirmed**

- The app is called Scribble Squad.
- The app ID is `com.ndepetris.coloring`. It stays the same even if the name changes, because a new ID would install as a separate app without the saved pictures.
- Each child has their own tablet, so the app needs no artist profiles.
- The app runs inside an Amazon Kids child profile and is delivered through the Amazon developer account, the same way as Mystery Pixels.
- The full version supports four ways to add sheets: packs from a computer, a file on the tablet, a link, and a photo of a paper page.
- Time-lapse replay is in v1.
- The app is built in Claude Code.

**Defaults, open to change**

- Computer-made packs ship inside app updates. Parents can also add sheets of their own on the tablet, as far as a child profile allows it.
- Art mode and fill mode share one screen. Fill is a tool in the tray, so a child can fill the sky and then draw on it with a pencil.
- Stay-inside starts on, and one tap turns it off.
- Lines on top starts on, and each picture remembers its own setting.
- The app works in portrait and landscape, because most sheets are portrait and tablet stands are landscape.
- Drawing is designed for fingers and basic rubber-tip styluses, with no pressure sensitivity.
- The app has its own repo. It has content packs like the puzzle packs in Mystery Pixels, but shares no code or setup with it.
- There are no accounts, ads, analytics or purchases.

## Scope

V1 covers the whole loop of picking, coloring, saving and replaying. The full version widens each step.

| Area | V1 | Added by the full version |
| --- | --- | --- |
| Tools | Pencil, marker, paintbrush, pattern brush, fill, eraser | Glitter, stamps and stickers, color mixer, eyedropper |
| Helpers | Stay inside, lines on top, undo and redo, pinch to zoom | More patterns, saved custom colors |
| Kinds of art | Coloring sheets | Blank canvas, mirror and kaleidoscope, scratch art, color-by-number |
| Adding sheets | Packs made on a computer and built into the app | File on the tablet, direct link, photo of a paper page, picking an image from a web page, pack downloads if needed |
| Pictures | Autosave, My Pictures, several versions of a sheet, trash, replay | Favorites, replay saved as a video |
| Getting art out | Save to the tablet’s photos | Print, send to a home computer, backup and restore |
| Parent area | PIN, hide packs, restore from trash or delete for good, storage | Add and clean up sheets, approve sheets a child asks for |

Not planned for any release: social sharing, AI image generation and general photo editing.

## Screens

V1 has six screens, and a child should reach a sheet they can color in two taps from Home.

| Screen | What it shows | How it behaves |
| --- | --- | --- |
| Home | The picture worked on last, large, with Keep Going and My Pictures beside it. It can be from the Art Studio too. Then a button for each kind of art in the Art Studio, a shelf of packs, and other recent pictures under Saved pictures | The app opens here. Works offline from the first launch, because every pack ships inside the app |
| Pack | A grid of sheets, with started ones showing the picture colored last | Tapping a started sheet opens its latest picture. Two buttons on its card offer Start New and Gallery, which shows all pictures of that sheet. Start New keeps the old picture and opens a blank one |
| Coloring | The sheet, a quiet bar with Home, Inside, Lines, Undo, Redo and Hide, the squad of tools, and one shelf with what the chosen tool needs | In portrait the bar is above the sheet and the tools are below it. In landscape they are at the left and right, where a sheet leaves room. All colors, patterns, stickers and sizes open as a grid over the sheet, so the sheet never changes its size. A touch beside a grid only closes it, and so does Back. Back also cancels Pick before it leaves the sheet. One tap hides all controls, and Show is where Hide was. Hiding or showing them never paints |
| My Pictures | Every picture, newest first, or all pictures of one sheet | Each picture offers Color, Play, Save to Photos and Trash |
| Replay | The picture redrawing itself | Plays full screen, then offers Play Again and Done |
| Parent area | Add sheets, hide packs, trash, storage used, pictures whose pack is missing, and the tablet test until the trial is over | Opens with a two-second hold on the gear, then a 4-digit PIN set on first use. Closes when the app goes to the background, except for the tablet's file picker while the parent chooses a file |

Rules for every screen:

- Buttons are at least 48 dp, and coloring tools are 56 dp.
- Icons carry a one-word label.
- Children can move pictures to the trash, and undo that for about eight seconds. After that, only the parent area can bring a picture back or empty the trash.
- A feature that doesn’t work yet has no button.
- Leaving a picture never asks about saving, because saving is automatic.

## Coloring tools

The tools should feel different from one another, so choosing a marker over a pencil matters.

**The squad.** Each tool is an original cartoon character: a pencil, a marker, a paintbrush, a pattern brush, a paint bucket for fill, an eraser and a roll of stickers. The characters are the tool buttons, and a group of them is the app icon. Each must be recognizable by shape alone at 56 dp.

| Tool | Look | Behavior |
| --- | --- | --- |
| Pencil | Thin, with paper grain | Builds up darker as the child goes over it |
| Marker | Bold and even | Flat within one stroke, darker where two strokes overlap |
| Paintbrush | Soft edges | Wider when slow, thinner when fast |
| Pattern brush | Glitter, rainbow, stripes, dots, stars, hearts, checks, zigzag, waves, flowers, paws | The pattern is fixed to the page, so separate strokes line up |
| Fill | Solid color or any pattern, with a button for each side by side | Replaces all paint in the tapped section, also below stickers |
| Eraser | Removes paint, and parts of stickers, along its path | Never removes the printed lines. One stroke is one undo step for both |
| Stickers | 24 color stickers | Follows the finger, and stays loose where it lifts. While it is loose, a finger can move it, and a handle beside one corner resizes and turns it. It settles with the next sticker, another tool, size, color or sticker, and when the child leaves. Always lies above the paint and the printed lines, and above older stickers. Once settled, only the eraser changes it. |
| Stamps | 12 shapes in the chosen color | A second group of the sticker tool, and placed the same way. Once settled, a stamp is paint: it lies below the printed lines and all stickers, and brushes, fill and the eraser change it. Stay inside doesn't cut it off. In pictures from before stamps were paint, they stay on top like stickers |

**A loose sticker.** Only the newest sticker can be changed, and only until it settles.

- It is 96 to 768 page pixels wide and turns freely, but snaps when it is within 5 degrees of upright. Its middle stays on the page.
- A tap anywhere on the page places the next sticker, also a quick one on the loose sticker, so many can be placed fast. Two fingers still zoom and move the page.
- Undo settles it and takes it back, and Redo brings it back settled. Redo is off while a sticker is loose.
- Turning the tablet, hiding the tools and opening a grid leave it loose.
- It is saved once, when it settles. A crash loses it, and nothing else.
- The outline and handle are only on the screen. A mirror or kaleidoscope repeats the sticker while it changes, but not these.

**Stay inside.** When it is on, paint lands only in the section where the stroke began. A stroke that starts on a line uses the nearest section. This applies to every brush and to erasing paint. Stickers are never cut off at a section, and the eraser takes them off along its whole path.

**Lines on top.** When it is on, the black lines always show above the paint. When it is off, paint covers them. The switch affects the whole picture and can be changed at any time without losing work.

**Colors.** There are 24 colors, including six skin tones. The everyday ones are always on the shelf, 8 in portrait and 16 in landscape, and never change their place when the tool changes. More Colors opens a grid with all of them, the last 12 mixed colors as My Colors, Mix and Pick. Its button always shows the chosen color. Mix blends two colors the way paint does. Pick takes a color from the picture and ignores the printed lines. Every brush has four sizes.

**Gestures.** One finger draws. Two fingers zoom from 1x to 6x and move the page. If a second finger lands within 150 ms of a stroke starting, the app cancels the stroke and zooms instead. Very large touches are treated as a resting palm and ignored.

## Turning a sheet into a colorable page

Every pixel on a page belongs to exactly one section, including the pixels under the black lines. Fill and stay-inside both rely on this rule, and it prevents white halos along the lines.

1. Load a PNG, JPG, WebP or PDF. Turn transparent areas white, and treat each PDF page as its own sheet.
2. Trim empty margins and scale the long edge to 2,048 pixels, which prints at about 185 dpi on letter paper.
3. Separate lines from paper by comparing each area with its surroundings, so gray backgrounds and shadows don’t count as lines. A faint, thin stretch counts if it continues a proper line. Keep the soft line edges for display.
4. Remove specks.
5. On a hidden copy, thicken the lines slightly to bridge small gaps. The lines a child sees do not change. An opening only counts as a gap if the shapes on both sides are clearly wider than it, so long, thin shapes stay whole.
6. Label each enclosed area as a section. Areas that touch only at a corner stay separate.
7. Drop areas too small to tap, under about 200 pixels.
8. Assign every remaining pixel, including lines and dropped areas, to its nearest section.

Each sheet can override four settings: line darkness, gap bridging, speck size, and crop or rotation. Gap bridging starts at 4 pixels and ranges from 0 to 12.

The pack tool flags a sheet for review when any of these is true. The limits are starting points to tune on real sheets.

- It has fewer than 5 or more than 400 sections.
- One section covers more than 70% of the page, which often means a leak.
- Solid black covers more than 10% of the page.

## Adding sheets and the pack format

In v1, all the slow or fiddly work happens on the computer, so a tablet only ever receives finished pages.

1. On the computer, put images or PDF files in the sheet folder, with one subfolder per pack.
2. The pack tool cleans the lines, closes gaps and finds sections.
3. The review page tints every section. Fix any problem sheet and run the tool again. A sheet that a person likes is approved, and the approval holds the SHA-256 of exactly what was on the page.
4. The finished packs go inside the app build, and Amazon delivers the update.
5. The update adds the new packs and keeps every saved picture. Every pack works offline.
6. The coloring screen uses each page's saved sections for fill and stay-inside.

The pack tool has four commands. `packtool review` builds the review page, `packtool approve` remembers what a person approved, `packtool build` makes packs of the approved sheets, and `packtool check` looks inside a finished app before it is released. `docs/sheets.md` explains them. Sheets, finished packs, and notes on sources and rights are private and never go into the public repo. Each pack is one folder:

- `pack.json` describes the pack and its pages.
- `lines.png` holds one page’s lines, with line darkness stored as gray.
- `sections.bin` holds one 16-bit section number per pixel. It is not an image, because Android image loading can change exact values.
- `thumb.png` is the blank sheet at a quarter of its size, for the grid.

```json
{
  "format": 1,
  "id": "ocean-friends",
  "title": "Ocean Friends",
  "pages": [
    {
      "id": "ocean-friends/turtle-1",
      "title": "Sea Turtle",
      "width": 1583,
      "height": 2048,
      "sections": 64
    }
  ]
}
```

Rules that protect finished work:

- A page ID never changes meaning. If the art changes, the page gets a new ID.
- A finished page is never made again. The tool refuses to replace it.
- A pack is never removed. `"retired": true` in `pack.json` takes it away from children, like hiding it in the parent area. Its pages stay in the app, so its pictures can still be opened, colored, replayed, saved to photos and restored. Only Start New is gone.
- A sheet can move to another pack. `"shownIn": "pikachu"` on its page in `pack.json` puts it at the end of that pack. Its ID and files stay where they are, so its old pictures belong to it as before.
- If a pack is missing after all, its pictures stay untouched, and the parent area names the pack.
- Every release is compared with a list of all page files in the last one, and of how each Art Studio page paints. A missing or changed file stops it, and so does a `pack.json` or section map that isn't right in every detail.
- If a damaged pack gets into the app all the same, only its own sheets are missing.
- An app update never touches saved pictures.
- Every build gets a higher version number, because Amazon [does not deliver an update without one](https://developer.amazon.com/docs/app-submission/understanding-submission).

### Sheets that parents add

In the parent area, a parent picks a PNG, JPG, WebP, HEIC or PDF file, frames the page, checks its sections, names it and adds it. It then is in **My Sheets**, the first of the coloring packs, and works like any other sheet. All of this stays on the tablet: if the app is uninstalled or its data is cleared, these sheets are lost with the pictures.

- **The section finder is the same as the pack tool's.** Its results must never change, because people have approved sheets that it made. `SameResultTest` guards that, and that the largest page needs less than 80 MB. The app doesn't ask Android for a large heap.
- **What the parent sees is what is saved.** The review shows the page at its final size, never a smaller one, because that has other sections. After a change of the settings, Add is off until the page fits them again. The page from before is given up first, because two at once need too much memory. Until the new one is ready, a small, pale copy stays on screen.
- The parent can switch between the original and the tinted sections, zoom, tap a section to see how far it goes, find more or fewer lines, close more or fewer gaps, and reset both. There are no tools for repairing lines.
- Files are read on their own thread, one at a time, never on the saving thread. What is really in a file counts, not its name. The most is 50 MB and 50 megapixels. Big pictures are made smaller while they are read, and a PDF is drawn one page at a time.
- The app works on a copy of the file. It is deleted when the sheet is added, when the parent throws it away, or after a day, which the app checks whenever the parent area opens. Until then the parent can go on with it. Each copy has its own name, so finishing one sheet never deletes the file of the next.
- The parent area stays open for the answer of the file picker, but for nothing else, and for ten minutes at most. If somebody starts the app anew, or Android has closed it, the PIN comes first.

**Files**

Each sheet is one folder in `my-sheets`, named with a random ID. There is no list of them that could be lost.

- `sheet.properties` has the format, sizes, date and checksums. `lines.gz`, `sections.gz` and `thumb.gz` hold one number per pixel, like the files of a pack. None of the four ever changes. Changed art is a new sheet.
- `about.properties` has the name and whether children see the sheet. If it is lost, the sheet is still there.
- A sheet is written to a folder with another name, read back, and renamed in one step. What a crash leaves behind is removed at the next start.
- Reading unpacks no more than the page needs and compares the checksums. That happens only when a sheet is needed, never for all of them at the start. If the packed files turn out to be damaged, the app remembers the sheet, and the parent area names it until it can be read again. A sheet without readable facts is left out, and the parent area counts it. The files and pictures of both stay.
- No built-in pack can be called `my-sheets`. The app and the pack tool refuse it.

**Hiding and deleting**

- A hidden sheet can't be started, but its pictures can still be opened, replayed, saved to photos and restored.
- A sheet can be deleted only while no picture uses it: none that is open, still being saved, in a gallery or in the trash. The app looks right before deleting, on the thread that saves pictures. If any picture's files can't be read, it deletes nothing, because that picture might need the sheet.

### The Art Studio

Home doesn't show the Art Studio as a pack, but as four buttons: Draw, Mirror, Kaleidoscope and Scratch. Each starts a new picture. Older ones are in My Pictures, and a page without any marks isn't kept. Draw and Scratch take the page in the shape that the tablet is held in. The rainbow and the sunset under the black paper take turns, going by the scratch picture that was worked on last. The buttons stand four across, or two by two where the box is narrow, as beside Keep Going on a tablet held sideways. Their pictures are drawn for Home with the app's own tools and are part of the app, not of the pack. A parent can hide the whole Art Studio like a pack.

Behind the buttons is the `art-studio` pack. It has eight sheets without printed lines: blank paper, scratch art over a rainbow and over a sunset, each upright and sideways, a mirror and a kaleidoscope. It is generated and stays in the public repo. Each of its pages has two things that other pages don't:

- `"kind"` in `pack.json` says how the page paints: `blank`, `mirror`, `kaleidoscope`, `scratch-rainbow` or `scratch-sunset`. A page without it has printed lines.
- `cover.png` is a decorated picture, as large as `thumb.png`, that shows until a child starts the sheet. It never gets into a picture or its preview.

| Kind | What it does |
| --- | --- |
| Blank | Paints like any sheet, without lines or sections |
| Mirror | Every mark and sticker has a reflected copy on the other half |
| Kaleidoscope | Every mark and sticker has five copies, three of the six reflected. Patterns and grain stay fixed to the page. The soft brush sets half as many dots, twice as strong, because six strokes at once are a lot of work |
| Scratch art | The paper is black. Scratching paints the color that belongs to that spot of the page, so nothing has to be saved below the black. The tools are Scratch, Eraser and the color stickers |

- A blank mirror or kaleidoscope shows faint dashed lines where it repeats, until the first mark. Only the canvas on the screen draws them, so they never get into a picture, preview, photo or replay.
- One gesture is one saved action and one undo step, with all its copies. The log and paint files are the same as for other sheets. The sheet alone decides what an action looks like.
- Where a grainy or soft mark meets its own copies, each stays in its part of the page, so the paint gets no darker there. Stickers that meet their copies overlap.
- **Fill goes by what the child has drawn.** It colors everything around the spot with nearly the same color, in a solid color only. Gaps of up to 8 pixels are closed. The color goes under soft edges and pencil grain. Stickers don't count. Edges that a color went under get an opacity of 254 instead of 255, which nobody can see. The next fill finds them by that and exchanges the color, so the old one doesn't stay in the outline. A few edge pixels can still look slightly off. On a mirror or kaleidoscope, all copies of the spot are looked up on the page as it was before the tap. Filling patterned or heavily shaded paint can miss spots.
- Fill repeats exactly from the log as long as the paint before it is exactly the same. A new Android version might draw a brush a little differently. The saved paint keeps such a picture right.
- **How a kind paints never changes once it is released**, because old pictures repeat their actions. `SheetKind.contract` lists the size, copies, paper and fill of a page, how many dots of the soft brush are set and how strong they are, the lines at which building marks are cut between copies, and the scratch colors and how they spread over the page. `packtool check` keeps its SHA-256 in the release list and stops if it is different. Tests compare the pixels. A new idea gets a new kind and a new sheet.

## Saving, undo and replay

Each picture keeps a log of everything a child does. That one log powers replay and crash recovery.

In this order, saving must: never lose a whole picture, never interrupt coloring, stay simple, lose little recent work in a crash, and keep the replay exact.

**Files per picture**

Every picture is one folder in the app's private storage. A sheet can have any number of pictures. The folder appears with the first stroke.

- `actions-<baseline>.log` holds every stroke, fill, erase, undo, redo and change of the lines-on-top setting, with the brush version, all positions and their timing. A sticker that is upright and in one of the four sizes is saved with its size, and any other one with its width and angle. Both of these lie above the paint, also when an older picture has a stamp saved like that. New stamps have their own kind of action, which makes them paint. It only grows. The baseline is 0 for a log that starts from a blank page. A log that starts from saved paint names that paint.
- `paint-<number>.bin` holds the exact paint, without the lines, after the action with that number. Stickers are pixels too, in a second layer of tiles, numbered after the page's. A paint file with stickers is format 2 (`SSP2`). Without any it stays format 1 (`SSP1`), as before release 1.2. The app keeps the newest two, and the one that the current log starts from. Older paint is deleted, even if an old log started from it.
- Both files start with what the picture is: sheet ID and version, page size, checksum of the sections, creation date and the lines-on-top setting. There is no separate file for this that could be lost or disagree. The date a picture was last colored is the date of its newest file.
- `preview-<revision>.webp` is a small picture for the galleries. The revision changes with every saved action, so an outdated preview is noticed and made again from the paint. That happens on its own thread and never holds up the action log. Strokes that only the log has show up in it after the next saved paint. Repeating them for a small picture would be too slow.
- Pictures are sorted by the time of their files. Android 9 counts that in whole seconds, so of two pictures colored in the same second, the one started later comes first. This can be wrong until the next stroke, and isn't worth a change to the files.
- A picture has one saver at a time, also if it is opened, cancelled and opened again. The saver lets go only when the last action is safe. A new picture that storage refuses stays in the galleries from memory.
- A picture in the trash is its whole folder, moved to `pictures-trash` in one step. Anything still waiting to be saved goes with it.

**Saving**

- One background thread does all writing. Finished actions are written first, and should be on the storage chip within one to two seconds. The drawing thread never waits.
- The paint is saved five seconds after the last action, after 30 actions without a pause, when the child leaves the picture, and when the app goes to the background.
- A picture that is still being saved when the child leaves it keeps trying by itself. Opening it again goes on from memory if storage still fails, so two savers never share one picture.
- Paint and new logs are written to a temporary file with checksums, then swapped in, so a crash can't leave half a file. Older paint is deleted only after that.
- A crash can lose the stroke in progress and the last second or two.
- If storage fails, coloring goes on and the app tries again quietly. If more than 8 MB of actions wait, the app keeps the picture and gives up part of the replay: the next saved paint that has every finished action starts a new log. Paint that is behind never does, because the old log may hold newer actions. More coloring can't put off that paint. A child sees a message only after a minute of failures.
- Android's cloud backup is off, so pictures never leave the tablet by themselves.

**Opening**

- The app reads the log that reaches the latest action. It takes the newest saved paint that still agrees with that log, and repeats the actions after it. Paint that can't be restored is set aside, and the next newest is used. If no paint fits, the app repeats the whole log. All of this happens without a message.
- A half-written end of a log is ignored. Damaged files are set aside, never deleted.
- After a damaged log, a new one starts from the best paint that was found.
- If a sheet's size, version or sections changed, its old pictures stay untouched and aren't opened on it.
- A picture repeated from its log is exact on the same Android version, and may differ by a shade after an Android update.

**Undo and redo**

- A child can undo at least 30 steps in the current session.
- If a child fills the whole page over and over faster than the tablet can pack the copies, the oldest steps may go sooner, so that drawing never freezes.
- Undo stores only the parts of the picture that changed, capped at 64 MB.

**Replay**

- Every replay lasts 3 to 30 seconds. A few taps are over quickly, and long work is sped up.
- Pauses and undone steps are skipped. The brushes still get the times that the child's finger took, because the paintbrush width depends on them.
- The picture is read at one moment, on the saving thread: which actions count, the paint that the log starts from, and the finished picture, which may still be only in memory. Replaying then needs neither the saving thread nor a saver, and changes no file. While a picture is still being saved, only the part of its log that is surely saved counts, because a failed write is cut off and repeated. The replay may then miss the newest steps, but it still ends on the right picture.
- A replay ends on the finished picture, so a later brush change cannot alter finished art. If a part of the way is missing, or the tablet is too slow to show it all in 30 seconds, it goes straight to the finished picture.
- It stops at once when the child leaves or the app goes to the background, also while it is still loading.

**Save to Photos**

- A photo is the whole page at full size, as the coloring screen shows it, in an album named after the app. It is read like a replay, so it has the newest strokes even if storage fails.
- Children don't need the PIN. Android 9 asks for permission the first time.
- Either the whole photo arrives or nothing does, and the picture itself is never touched.
- If the tablet test shows that a child's profile can't save photos, a switch in the parent area takes the button away on that tablet.

**Deleting for good**

- Only the parent area can do it, on the saving thread. Right before, it checks again that the picture is still in the trash and that nothing is still being saved in it.
- Empty Trash deletes only the pictures that were there when the parent was asked. It skips one that is still being saved, and doesn't come back for it later.
- If storage keeps some files of a deleted picture, the app says so, counts them as used, and tries again with the next Empty Trash.

## Technical approach

The app is native Android in Kotlin, and the code that finds sections is shared by the tablet app and the computer tool. A sheet therefore behaves the same wherever it was processed.

**Three modules**

- `core` is plain Kotlin with no Android code. It holds section finding, the pack format, the action log and stroke math, so its tests run on a computer.
- `app` is the tablet app: screens, canvas, files and the built-in packs.
- `packtool` is the command-line tool, built on `core`.

**Platform**

- Target API 30, because [Fire OS 8 is based on Android 11](https://developer.amazon.com/de/docs/fire-tablets/fire-os-8.html). Support API 28 and up, because the tablet ordered in June 2022 should be a 2020 model on Fire OS 7.
- Test builds go through Amazon’s Live App Testing to the parent profile, then [get shared to the child profile](https://developer.amazon.com/docs/in-app-purchasing/test-pending-purchases) in the Amazon Kids app.
- Use one install route per tablet. Amazon [replaces the developer’s signature](https://developer.amazon.com/docs/app-submission/understanding-submission) with its own, so a sideloaded copy and an Amazon copy cannot update each other. Switching means uninstalling, which erases the pictures.

**Canvas**

- Use a custom Android view for the canvas, with paper, paint, live stroke and lines as separate layers.
- Split the paint into 256-pixel tiles, and update only the tiles a stroke touches. Undo saves those same tiles.
- Plan for 2 GB of RAM and a 1280 x 800 screen, which the standard 2020 and 2022 Fire HD 8 models share. A full page needs about 23 MB: 13 MB for paint, 6.5 MB for sections and 3.2 MB for lines. Undo can add up to 64 MB.
- Android [keeps image pixels outside the normal app heap](https://developer.android.com/topic/performance/graphics/manage-memory), so track this memory directly and don’t rely on heap limits to catch problems.

**Targets on the oldest tablet**

- A sheet opens in under 2 seconds.
- 95% of frames while drawing take under 33 ms.
- A fill shows in under 200 ms.

**Keep it small**

- Store everything in files. V1 needs no database.
- Add no server code, analytics, dependency injection framework or drawing engine without a written reason in the repo.

## V1 build order

The two riskiest parts, child profile limits and section finding, come first. Each step is one branch and one pull request, and the next step starts only when its check passes.

| Step | Build | Done when |
| --- | --- | --- |
| 0. Tablet check | A tiny app, delivered through Amazon into a child profile, that draws, downloads a file, saves an image to photos, and opens the camera and file picker | Results for each tablet are written in `docs/device-check.md` |
| 1. Section finder | `core` page processing and the `packtool` review page | Ten generated sheets pass automated tests, including ones with gaps, gray backgrounds and blurry lines. Three to five representative real sheets also pass on the review page: every area a child would tap is its own section and none leaks, using per-sheet settings only and no hand editing of the images |
| 2. Canvas | Layers, zoom and pan, pencil, marker, lines on top | Ten minutes of steady drawing meets the frame target on the June 2022 tablet |
| 3. All tools | Fill, stay inside, paintbrush, pattern brush, eraser, undo and redo | Automated tests confirm no paint crosses a section edge |
| 4. Saving | Action log, autosave, recovery | The app is force-stopped 20 times, and everything that had reached storage is still there. Finished actions normally reach storage within one to two seconds. Losing a little newer work is acceptable |
| 5. Screens | Home, Pack, My Pictures, trash, squad characters and app icon | A child finds and reopens yesterday’s picture without help |
| 6. Packs | Built-in packs, hiding packs, PIN and parent area | An app update adds a pack and leaves every saved picture intact |
| 7. Replay | Replay screen, Save to Photos | A long picture and a short one both replay in 3 to 30 seconds |
| 8. Real art and family trial | Load the real sheets, then a week of normal use, then fixes | At least 13 of the first 15 real sheets work, also counting those that were replaced. Up to five of the biggest problems the kids hit are fixed, and every one that loses pictures or stops the app |

**Working in Claude Code**

- Put this spec in the repo as `SPEC.md`, and add a short `CLAUDE.md` with the build commands, the Keep it small rules and a pointer to the spec.
- Start each step in plan mode, give Claude that step’s row, and ask it to stop when the check passes.
- Have Claude generate simple line-art sheets as placeholders until the real art is ready. Keep generated test sheets in the repo’s test files. The repo is public, so keep real sheets found online out of it and load them from a local folder. Rerun both whenever page processing changes, and compare section counts and review images.

## After v1

Five releases lead to the full version, and each one is useful alone. The family trial may change the order.

| Release | Adds | Needs first |
| --- | --- | --- |
| 1.1 Add on the tablet | File picker and cleanup screen, then direct image or PDF link and photo of a paper page | Tablet check shows the picker and camera work in a child profile, and that the section finder has enough memory |
| 1.2 More tools | Stamps and stickers, glitter, more patterns, color mixer, eyedropper | Nothing beyond v1 |
| 1.3 More kinds of art | The Art Studio: blank canvas, mirror and kaleidoscope, scratch art | Nothing beyond v1 |
| 1.4 Getting art out | Print, send to a home computer, backup and restore, replay as video | A place on the home network to receive files |
| 2.0 Full version | Pick an image from a web page, color-by-number, favorites, sheet requests that a parent approves | Release 1.1 |

**How the bigger features work**

- **Paper page:** The parent drags four corners onto the page. The app straightens it, then runs the normal processing.
- **Links:** In 1.1 the link must point straight to an image or PDF of 20 MB or less. In 2.0, a web page link shows its large images to choose from. Links are always behind the PIN.
- **Pack downloads:** Add these only if app updates become a chore. Each pack becomes one zip in a private web folder, listed in a catalog with its version, size and SHA-256 checksum. The app downloads to a temporary folder, checks the file, rejects paths outside the pack, then moves it into place.
- **Scratch art:** A black layer covers a rainbow or a finished picture, and the child scrapes it away.
- **Color-by-number:** The app turns a child’s own filled-in picture into a numbered sheet for a sibling, using the color in each section.
- **Backup:** It copies pictures and their logs to a home computer, so a replaced tablet can restore them.

## Risks and open questions

The biggest unknown is what an app can do inside a child profile, so step 0 tests it before anything else is built.

| Risk | Effect | Plan |
| --- | --- | --- |
| The child profile blocks the camera, file picker or saving to photos | Release 1.1 or Save to Photos may not work there | Packs from the computer still cover adding sheets; send pictures over Wi-Fi in place of photos |
| Real art arrives after the section finder is built | Problems that only messy web images cause show up late | Step 1 passes only once three to five real sheets work, even if they never ship |
| Real sheets have open lines or heavy shading | Fill leaks or sections are too tiny | Adjust per-sheet settings, and skip sheets that still fail |
| Drawing lags on older tablets | Kids stop using the brushes | Test on the oldest tablet in step 2, before building more tools |
| The app is uninstalled or a tablet is replaced | Pictures are lost | Stay on one install route, and move backup earlier if this happens |

**Open questions**

- [ ] Do the tablets match their order dates? The June 2022 one should be a 2020 model on Fire OS 7. The July 2023 one is most likely a 2022 model on Fire OS 8. Check the model name in each tablet’s device settings.
- [ ] Which 15 real sheets will be used in step 8? Include thick and thin lines, a PDF, a low-quality JPG and one very detailed page.
- [ ] Does the full name fit under the icon on both tablets? Check during step 0.

## Sources

- [Fire OS 8 for Fire tablets](https://developer.amazon.com/de/docs/fire-tablets/fire-os-8.html), Amazon
- [Fire HD 8 2022 and 2020 compared](https://liliputing.com/amazon-fire-hd-8-2022-arrives-with-a-faster-processor-and-a-100-starting-price/), Liliputing; it covers the standard models, not the Kids versions
- [Test Pending Purchases](https://developer.amazon.com/docs/in-app-purchasing/test-pending-purchases), Amazon, for sharing a test app to a child profile
- [Understanding Amazon Appstore submission](https://developer.amazon.com/docs/app-submission/understanding-submission), Amazon
- [Optimize bitmap memory](https://developer.android.com/topic/performance/graphics/manage-memory), Android Developers
