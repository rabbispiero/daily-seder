# Daily Seder (Android)

The Daily Seder app for Android. It shows daily-seder.vercel.app inside the app itself (Android's built-in web view), so it runs without Chrome, and an app blocker that pauses Chrome doesn't pause Seder. Changes to the website show up in the app on their own; this file only needs rebuilding for a new icon, name or setting.

- **Sign-in:** Google doesn't allow sign-in inside an app's web view, so the first sign-in opens Chrome once at `/app-signin.html`, which hands the session and the unlock key back to the app (`dailyseder://signin`). After that the app opens without Chrome.
- **Reminders:** the page's two-week reminder plan is passed to the app (`assets/inject.js`), and the phone shows them with its own notifications and alarms, so they work even when the app is closed.
- **Back swipe:** goes to the previous page, then closes the app.

App id: `app.dailyseder` (can't change after the Play Store).

## How it's built
GitHub builds the app file on every change (`.github/workflows/build.yml`, source in `android/`) and puts **DailySeder.apk** on the repo's "latest" release. The signing key is made on the first build and kept in GitHub's Actions cache (a weekly run keeps it from expiring); its fingerprint goes on the release as fingerprint.txt. 

## Install on your phone
1. Download **DailySeder.apk** from the link.
2. Open the file. If Android asks, allow installs from Chrome (or your file app), then tap **Install**.
3. Open **Daily Seder** and sign in with Google if it asks. Chrome opens once for this; tap **Open Daily Seder** to come back.
4. If you had added Daily Seder to your home screen from Chrome before, you can remove that old icon.
