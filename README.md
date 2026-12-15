# Cenacle mobile app

> This folder is `mobile/` of the main repository,
> [Cenacle-TR/cenacle](https://github.com/Cenacle-TR/cenacle). The repository
> [Cenacle-TR/cenacle-mobile](https://github.com/Cenacle-TR/cenacle-mobile) is a read-only copy of it, updated
> from the main repository. Install, build, report issues and send changes there.

A [Capacitor](https://capacitorjs.com) app for Android and iOS. It opens on a pairing page:
people enter their organization's Cenacle server address, the app checks that it answers as
Cenacle (`/api/meta`) and then opens that server's web app, as the desktop app does. Data and
updates come from the server; the app holds the list of recent servers and, on launch, opens
the one used last. _Change server_ (in Settings and on the sign-in page) goes back to the
pairing page through `cenacle://servers`.

Signing in works like the desktop app's (ADR 0074): when the server's page goes to
`/api/auth/login`, the app adds the PKCE challenge of a verifier only it knows, exchanges the
one-time code where the sign-in ends and puts the session into the web view's session cookie.
That session belongs to the app, so it keeps working when the administrators turn the web app
off. The pages never see the token.

Only the app's own pairing page reaches Capacitor's native bridge: `server.allowNavigation` is
empty, so the server's pages run as plain web pages. The server's pages and its sign-in (Cenacle
ID and an organization's own provider, reached by redirect) stay in the app; a link someone taps
to another site opens in the system browser (`NavigationPolicy` on Android, `NavigationGuard` on
iOS). On Android the app keeps nothing in device or cloud backups (`allowBackup="false"`), since
the web view holds the chat session cookie, and needs Android 8.0 and Android System WebView 120
or later. On iOS, WKWebView offers the bridge to every page it loads; the navigation guard keeps
tapped links out of it.

Push notifications use [UnifiedPush](https://unifiedpush.org) (ADR 0075), not Firebase: with a
distributor on the phone (for example ntfy), the app subscribes its endpoint with the server's
own Web Push, and messages arrive encrypted to keys only the app holds. The server needs web
push turned on (`CENACLE_WEB_PUSH=true`); the first subscription turns on the person's push
setting, and the app drops its live connection while in the background so that the server
sends push. Without a distributor the app works and does not ask for the notification
permission. A notification opens its page
of the server that sent it, and `cenacle://open/<path>[?server=<host>]` links (the desktop
app's) open a page of a server the app knows.

Status: Android is ready for the Play Store with 1.1. The iOS project has the scaffold only; the app's sign-in is ported
to it when it is built on macOS.

## Build an Android debug APK

Needs JDK 21 and the Android SDK command-line tools (platform 37.0).

```sh
export JAVA_HOME=/opt/jdk-21 ANDROID_HOME=/opt/android-sdk
pnpm --filter @cenacle/mobile android:debug
# → mobile/android/app/build/outputs/apk/debug/app-debug.apk
```

Install it with `adb install app-debug.apk` or by opening the file on the phone. Debug builds
are signed with the Android debug key and are for testing only.

## Release builds and the Play Store

`./gradlew assembleRelease bundleRelease` (in `mobile/android`) builds the minified release
APK and the bundle for the Play Store. They are signed when `CENACLE_ANDROID_KEYSTORE` (a
keystore file), `CENACLE_ANDROID_KEYSTORE_PASSWORD` and `CENACLE_ANDROID_KEY_ALIAS` are set,
and unsigned otherwise; the release pipeline signs with the upload key (job
`mobile-android`, docs/operations/ci.md). The store listing's texts are in
`android/fastlane/metadata/android/` (English and Turkish), in the layout the Play Store's
tools and F-Droid read; `pnpm --filter @cenacle/mobile assets` also renders its icon and
feature graphic there.

What the app sends, for the Play Console's data safety form: everything goes to the
organization's server the person adds (sign-in, messages, files, the push subscription) and
nowhere else; push messages pass through the UnifiedPush distributor the person installed,
encrypted to keys only the app holds. The app has no analytics, advertising or crash
reporting, and its permissions are the internet, notifications and a wake lock (from the
UnifiedPush library).

## iOS

`mobile/ios` is the Xcode project (Swift Package Manager, no CocoaPods). It builds on macOS
with Xcode: `pnpm --filter @cenacle/mobile sync`, then open `mobile/ios/App/App.xcodeproj`.

## Icons, splash screens and version

`pnpm --filter @cenacle/mobile assets` renders the launcher icons and splash screens from
`web/public/brand` and copies the version into the Xcode project. Run it when the logo or the
version changes and commit the results. The Android build reads the version from
`package.json` itself (versionCode = major·10⁶ + minor·10³ + patch).

## Tests

```sh
cd mobile/android && ./gradlew testDebugUnitTest
```
