# Upload to Amazon and install in a child profile

Button names come from Amazon's help pages as of December 2026 and may differ slightly on screen.

## 1. Get the files

- `app-release.apk`, the signed app
- `icon-512.png`, for the app icon field

The newest app and icon are in the Scribble Squad project's files, named `release-1.1/scribble-squad-0.0.23-test.apk` and `steps-6-to-8/squad-icon-512.png`.

Don't also copy the APK onto a tablet by hand. Amazon re-signs the app, so a hand-installed copy and an Amazon copy can't update each other.

## 2. Create the app (first time only)

1. Sign in to the [Amazon Developer Console](https://developer.amazon.com/apps-and-games) with the account you use for Mystery Pixels.
2. Select **My Apps**, then **Add new app**, and choose Android / Fire OS if it asks.
3. Name it `Scribble Squad`, fill in the rest of the page and click **Save**.

## 3. Create the test

1. Under the app name in the sidebar, select **Live App Testing**, then **Create new parallel test**. Name it `Tablet check`.
2. Upload `app-release.apk`.
3. Under supported devices, make sure both Fire HD 8 models are included.
4. Fill in the other required fields: title, category, icon, language, content rating and export compliance. This build collects nothing and has no ads, accounts or purchases. It does connect to the internet, over HTTPS, to download one test image.
5. Select the tester group you use for Mystery Pixels. It must include the email of the Amazon account that each tablet is registered to. To add one, go to **Tools & Services** > **Tester Management** > **Add new testers**.
6. Click **Submit Test**. Don't promote it: promoting starts a public release.

## 4. Install it on each tablet

1. Wait for the invitation email. Amazon doesn't say how long it takes.
2. Open the link for your marketplace, select **Get App** and choose the tablet. It installs in the parent profile.
3. On the tablet, open the **Amazon Kids** app and tap the gear next to the child's profile.
4. Select **Add Content**, then **Share Content**, then **Games & Apps**. Pick Scribble Squad and tap **Done**.
5. Open the child's profile and check that Scribble Squad is there.

**Protect Mystery Pixels.** It is also a Live App Testing app, and Amazon's [tester page](https://developer.amazon.com/docs/app-testing/prepare-app-testers.html) says to uninstall one test app before installing another. That may only mean two tests of the same app, but it isn't clear. Install on one tablet first, and check that Mystery Pixels still opens with its progress before you do the second. If Amazon asks you to uninstall Mystery Pixels, stop: that would erase its progress on that tablet.

## 5. Fill in the checklist

Follow [device-check.md](device-check.md) on both tablets.

## Later uploads

1. Raise `versionCode` and `versionName`, and commit. Build only from a clean commit: `git status` shows no changes.
2. Put the private packs in place (`docs/sheets.md`) and run `./gradlew assembleRelease`.
3. Check what is really inside the app, against the list of the last version that went to a tablet:

   ```
   ./gradlew -q :packtool:run --args="check app/build/outputs/apk/release/app-release.apk last.sha256 private-packs/packs new.sha256"
   ```

   It stops if a page of the last version is missing or different, or if a finished page didn't make it in. Keep `new.sha256` with the private files. It becomes the last list once this version is on a tablet.
4. Add a row to the upload log.
5. Use **Add upcoming version** on the same test.

If a parent forgot the PIN, raise `RESETS` in `Settings.kt` by one for the next build. That version forgets the PIN once and changes nothing else. Never clear the app's data, because that deletes every picture.

Never uninstall the app once it holds real pictures.

## Upload log

The release APK records the commit it was built from. To read it, and the checksum:

```
unzip -p app-release.apk META-INF/version-control-info.textproto
sha256sum app-release.apk
```

| versionCode | versionName | Source commit | APK SHA-256 | Where it went |
| --- | --- | --- | --- | --- |
| 1 | 0.0.1 | `32b01ad` (the APK itself says `cd544a9`, because it was built just before that commit) | `413d4ea3a458e7d43b66b6286a6338cd71bd0c7a6800482458096ce67da9d964` | Pixel 9 Pro, installed directly |
| 2 | 0.0.2 | `d3257d0` | `c5ae38ed04c533b5c90d18176916088e7cc5ed8c5d5a02ec2444169b6a49fcdf` | Pixel 9 Pro (Android 17), installed directly: all checks passed. Not on the Fire tablets yet |
| 3 | 0.0.3 | `92ccbba` | `56c585ae554a3d0e402c5195ad052b123cdfef173a11f5178ce2c2818d07bfc8` | Pixel 9 Pro, installed directly: drawing worked, 100% of 4,268 frames under 33 ms. Not on the Fire tablets yet |
| 4 | 0.0.4 | `99f21b0` | `20edd5e9565fb6db45e93cbc23ade4a97df45c69aade9e97fb74aea3bbf6ec85` | Built for the Fire tablet test. Not installed yet |
| 5 | 0.0.5 | `1c859de` | `19e247ae96520035dce79a0d001b9e904df1d98dc8f81090c7a965d101cf53d0` | Replaced by build 6 after a review |
| 6 | 0.0.6 | `f95eb8c` | `29777988a44d0345c82d2f7b0848f161f6111462746ba8aff9c944b3f418cfec` | Pixel 9 Pro, installed directly: looked good. Not on the Fire tablets yet |
| 7 | 0.0.7 | `cb7779d` | `2bc0678d7a787128122858ad4321c98a92e64a3998051da75c8db81318b55ff6` | Replaced by build 8 after a review |
| 8 | 0.0.8 | `7687b81` | `816bb1d27a30f81420fbcde2a0c70756698a16394e5c4ecfb8cffd30fe81d493` | Built for a try of saving on the Pixel 9 Pro. Not installed yet |
| 9 | 0.0.9 | `afa9795` | `881c31f69a90f1c67504dbaeae9bb07d93af454bb83fbbdd175e6135ec484909` | Home and My Pictures, for trying with a child. Replaced by build 10 after a review |
| 10 | 0.0.10 | `f19c31c` | `bf741ffc316dec4178268d530c60e1f4775440d551568e17fc5799f1c75d4333` | Review fixes, the watercolor squad and the new icon. Not installed yet |
| 11 | 0.0.11 | `b19258f` | `b110740b0c120d1f3d0a65de29b8b6fb7e86b4b6cf607fc7b1f5d14fe3695ef5` | Private packs, the parent area, replay and Save to Photos. Updating from build 10 on an emulator left every saved picture file unchanged. Replaced by build 12 after a review |
| 12 | 0.0.12 | `7bd621a` | `1ce77963a74f88e62179199fc299558c3a38b25a7d032376b43a9c3c74e31748` | Review fixes, and replay numbers for the tablet test. Updating from build 11 on an emulator left every saved picture file unchanged. Not installed on a tablet yet |
| 13 | 0.0.13 | `ee5e211` | `52aa6556a4c0297e2932fe99753d473395d5d8988c06a693f180461c38741881` | Five new private packs, 65 sheets. Updating from build 12 on an emulator left every saved picture file unchanged. Replaced by build 14 |
| 14 | 0.0.14 | `6c60a6b` | `4529c726cf9d255952f43fdf7088dc0621f7aaee186a452ac242323f6abb5fb5` | Release 1.2: stickers, glitter, more patterns, the color mixer and the eyedropper. Updating from build 13 on an emulator left every saved picture file unchanged. Replaced by build 15 after a review. No picture made with it needs to be kept |
| 15 | 0.0.15 | `9cd6a47` | `78e100f8ffee5e3d325aecdbf033a95a484c794acfc4876d3767531818c57aa4` | Review fixes: only the eraser changes stickers, and paint files with stickers have their own format. Updating from build 13 on an emulator left every saved picture file unchanged. Older builds can't read stickers, so don't go back. The sticker test in `device-check.md` comes before it goes to the children. Not installed on a tablet yet |
| 16 | 0.0.16 | `0324fe5` | `f97c0640090a3a7f1d37debff5e1672f04801c4c021b22c07c5ab5184f707e89` | Release 1.3: the Art Studio with blank paper, mirror, kaleidoscope and scratch art. Updating from build 15 on an emulator left every saved picture file unchanged. Older builds don't have these sheets, so don't go back. Replaced by build 17 after a review |
| 17 | 0.0.17 | `25d7abc` | `7cc2ea5298283ba56b6fa350254fbe12f0901fa71ea70dcd3a6bf42a3240d85d` | Only for the tablet test: a second fill takes the old color out of the edges. Replaced by build 18 before it was used |
| 18 | 0.0.18 | `008e294` | `6a1f6841cd938df947a5dbf8fa2f1f1089cd7423cf3710bce131183759dd1cb3` | Only for steps 10 to 12 in `device-check.md`, not for the children: the Art Studio has its own buttons on Home, Animal Friends is retired, and two of its sheets moved. The final build of release 1.3 follows once the tablet has decided about the kaleidoscope's copies and the fill. Art Studio pictures made with this build may look different in that one. Updating from build 15 on an emulator left every saved picture file unchanged. Replaced by build 19 |
| 19 | 0.0.19 | `e909d11` | `71006cd3799a22cbceef3ee1c0ce4f4b481ec479cb6194435bce8ee4d39ccb6a` | Only for steps 10 to 14 in `device-check.md`, not for the children: the refined Art Studio on Home and the new drawing controls. Its Art Studio paints exactly like build 18. The final build of release 1.3 follows once the tablet has decided about the kaleidoscope's copies and the fill. Updating from build 15 on an emulator left every saved picture file unchanged. Not installed on a tablet yet |
| 20 | 0.0.20 | `cbecc83` | `cf15929d6a51b82731c4b8bc0df2e83e0ef72cf69793939198afe9ffc99edd32` | Not for the children, replaced by build 21: the newest sticker can be moved, resized and turned, and new stamps are paint. It saved those stamps as kind 7, which means above the paint in every other build, so a stamp made with it can move on top when its picture is repeated from the log. Updating from build 19 on an emulator left every saved picture file unchanged, and stamps in an older picture stayed on top. Older builds can't read resized stickers or new stamps, so don't go back |
| 21 | 0.0.21 | `b022fb7` | `820bb3c8469337cbed1b705d2d82c514ff3576c7f5a30c0e25520f718cae282b` | For the children's test and steps 10 to 15 in `device-check.md`: moving, resizing and turning the newest sticker, stamps as paint with their own kind of action, and Solid and Pattern buttons for Fill. Updating from build 19 on an emulator left every saved picture file unchanged, and its stamp stayed above new paint. Don't go back to an older build. Not installed on a tablet yet |
| 22 | 0.0.22 | `0376739` | `f25619fe82de6795c438dfa852c1337b94957b996a77b3a495b16a7f0f62b085` | Only for the parent's checks in `device-check.md`, not for the children: adding sheets from image and PDF files, and the Sections button that measures the memory for it. Updating from build 21 on an emulator left every saved picture file unchanged. Older builds can't open pictures of added sheets, so don't go back after coloring one. Replaced by build 23 after a review |
| 23 | 0.0.23 | `8cdeda5` | `93d901e40ba8d8d82f89532f84f339c6bbb957f22e24b14bbf257d65e097521f` | Only for the parent's checks in `device-check.md`, not for the children: the review's fixes for adding sheets, and a Memory check that goes through several imports by itself. Updating from build 22 on an emulator left an added sheet and its picture unchanged. Not installed on a tablet yet |

## Signing key

- **What:** `upload.jks` and `keystore.properties`, which holds its password. Both are ignored by git and must never be committed.
- **Who has it:** Nick owns it. The working copy is in the private project files, in the `signing` folder. To build a release, copy both files to the top of the repo.
- **Backup:** Nick keeps a second copy of both files outside the project, such as in a password manager. Date backed up: ____
- **Check a backup:** `keytool -list -v -keystore upload.jks` should show this SHA-256 certificate fingerprint:
  `81:05:94:74:1B:34:7D:AB:71:C3:9B:02:8F:0C:7A:03:D1:8C:E1:B2:23:99:1A:DE:89:F3:62:3E:73:E1:09:8C`
- **If it is lost or leaked:** Amazon replaces this signature with its own before delivery, so installed copies and saved pictures don't depend on it. Amazon's pages don't say whether it accepts an update signed with a different key, so ask Amazon support before switching.

## Sources

- [Get started with Live App Testing](https://developer.amazon.com/docs/app-testing/live-app-testing-getting-started.html)
- [Manage testers](https://developer.amazon.com/docs/app-testing/manage-testers)
- [Prepare app testers](https://developer.amazon.com/docs/app-testing/prepare-app-testers.html)
- [Share a test app to a child profile](https://developer.amazon.com/docs/in-app-purchasing/test-pending-purchases)
- [Understanding submission](https://developer.amazon.com/docs/app-submission/understanding-submission)
