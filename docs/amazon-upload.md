# Upload to Amazon and install in a child profile

Button names come from Amazon's help pages as of December 2026 and may differ slightly on screen.

## 1. Get the files

- `app-release.apk`, the signed app
- `icon-512.png`, for the app icon field

Both are in the Scribble Squad project's files, in the `step-0` folder.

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

Raise `versionCode`, build again, then use **Add upcoming version** on the same test. Never uninstall the app once it holds real pictures.

## Sources

- [Get started with Live App Testing](https://developer.amazon.com/docs/app-testing/live-app-testing-getting-started.html)
- [Manage testers](https://developer.amazon.com/docs/app-testing/manage-testers)
- [Prepare app testers](https://developer.amazon.com/docs/app-testing/prepare-app-testers.html)
- [Share a test app to a child profile](https://developer.amazon.com/docs/in-app-purchasing/test-pending-purchases)
- [Understanding submission](https://developer.amazon.com/docs/app-submission/understanding-submission)
