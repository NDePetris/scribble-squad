# Scribble Squad

A private coloring app for Fire tablets, for kids aged 6 to 10. `SPEC.md` is the plan. Read it before you start a step.

## Build

Needs JDK 17 or newer and the Android SDK (platform 36), found through `ANDROID_HOME` or `local.properties`.

- `./gradlew assembleDebug` builds a test copy.
- `./gradlew :core:test :packtool:test` tests the section finder and the pack tool.
- `./gradlew -q :packtool:run --args="review sheets"` builds the review page. `docs/sheets.md` explains it.
- `./gradlew connectedDebugAndroidTest` tests the paint on a connected device or emulator. It uninstalls the app afterward, so never run it on a tablet that holds pictures.
- `./gradlew assembleDebug assembleDebugAndroidTest lintDebug testDebugUnitTest :core:test :packtool:test` is what GitHub Actions runs on every pull request. A second job runs the paint tests on an Android 9 emulator. Both must pass before a merge.
- `tools/force-stop-test.sh` stops the app 20 times while it saves, and checks what is left. Run it on an emulator after changing how pictures are saved.
- `./gradlew assembleRelease` builds `app/build/outputs/apk/release/app-release.apk` for Amazon. Without `keystore.properties` it is named `app-release-unsigned.apk` and can't be uploaded.

`docs/amazon-upload.md` covers uploading and installing.

## Keep it small

- Store everything in files. V1 needs no database.
- Add no server code, analytics, dependency injection framework or drawing engine without a written reason in the repo.

## Rules that protect the kids' pictures

- Never change the app ID, `com.ndepetris.coloring`.
- Raise `versionCode` in `app/build.gradle.kts` for every upload, build from a clean commit, and add a row to the upload log in `docs/amazon-upload.md`.
- Never commit `keystore.properties` or a `.jks` file.
- Never commit real coloring sheets, finished packs or release lists. The repo is public. The generated `art-studio` pack is the one exception.
- Never remove a pack or change a finished page. Run `packtool check` on every release (`docs/amazon-upload.md`).

- Old pictures must keep opening. Never change an `id` in `Tool`, `Pattern` or `Sticker`, or a sticker's picture in `app/src/main/resources/stickers` once it is released (add a new one instead), or how a file in `PictureFiles` or `Action` is laid out. If a brush, pattern or fill looks different, raise `Tool.LOOK` and keep the old look for old strokes.
- Pictures need the sheets that parents add (`ImportedSheets`). Never change how their files are laid out, and never let the section finder come out differently (`SameResultTest`).
- How an Art Studio sheet paints never changes once it is released: its size, copies, colors, scratch look and fill (`SheetKind`, `FreeFill`). Add a new kind and a new sheet instead.

## How to work

- Build one step of "V1 build order" at a time, on one branch with one pull request, unless Nick says otherwise. Start in plan mode and stop when the step's check passes.
- The tablet test is `CheckActivity`, `DrawView` and `TestReadout`, behind the parent area. Delete it, its part of `ParentScreen` and the internet permission after the family trial.
- The pack in `app/src/main/assets/packs/generated` holds placeholder sheets. Real packs are private: `docs/sheets.md` says how they get into a release. Never change its `under-the-sea` sheet or its ID: test pictures use it, and `GalleryTest` checks it.
