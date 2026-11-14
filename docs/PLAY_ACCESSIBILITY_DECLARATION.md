# Play Console: Accessibility API declaration

Google Play requires apps that use `AccessibilityService` without being an accessibility tool to
declare and justify it (Policy Center → *Permissions and APIs that access sensitive information* →
*AccessibilityService API*). Paste the text below and record the short video described at the end.

## Is your app an accessibility tool?
No (`isAccessibilityTool` is not set).

## Description of the feature that uses the API
ReelBlocker limits short-form video (Instagram Reels and YouTube Shorts) inside the official apps,
on a schedule the user chooses (a gradual taper or an immediate block). The Accessibility Service:

- reads which screen is open in Instagram and YouTube (for example the Reels tab or the Shorts
  player) using view IDs and labels, to decide whether that screen is currently allowed;
- performs Back / Home, taps the app's own Home tab, or shows a full-screen block screen when it isn't;
- covers the Reels / Shorts tab buttons while they're blocked;
- on YouTube, presses YouTube's own "Show fewer Shorts" option on Shorts tiles in the feed
  (only when the user has enabled "Remove Shorts from YouTube's feed");
- in optional Strict Mode, backs out of the system screens that would disable or uninstall ReelBlocker.

## Why the API is needed
There is no other Android API that lets an app tell which screen another app is showing, or block a
single section (Reels / Shorts) while leaving the rest of the app (messages, stories, search,
long-form video) usable. Usage-stats APIs only report which app is in the foreground.

## Data handling
- Screen content is processed on the device to classify the screen and is never stored or sent
  anywhere. Only the screen type (e.g. "Reels", "Feed") and minutes spent are stored locally.
- No messages, text, contacts or media are collected.
- The only network use is optional: (1) when the user does a push-up/squat challenge to earn time,
  a few low-resolution camera frames are sent to the AI provider the user configured, with their own
  API key, to verify the exercise; (2) an optional user-configured URL for updated detection rules.

## Prominent disclosure (shown in-app before the user enables the service)
"ReelBlocker uses Android's Accessibility Service API to read which screen is open in Instagram and
YouTube (for example, the Reels tab or the Shorts player) and to press Back or show a block screen
when that screen is limited. It also detects the system Settings pages that would turn it off while
Strict Mode is on. It doesn't read your messages, record your screen or collect personal data."
(Onboarding step 2; the user must tap "I agree, open Accessibility settings".)

## Video to record (≤ 90 s)
1. Fresh install → onboarding → the disclosure above → "I agree" → enable ReelBlocker in Accessibility settings.
2. Open Instagram → tap Reels → block screen appears → "Close" returns to the feed.
3. Open YouTube → tap Shorts → block screen.
4. Show that DMs and a normal YouTube video still work.

---

# Hosting updated detection rules

When Instagram or YouTube changes its layout:
1. Use Settings → Developer → "Capture screen in 6s" on the broken screen to see the new view IDs.
2. Edit `app/src/main/assets/detection_rules.json`, **increase `"version"`**, and publish the file
   somewhere reachable, e.g. a GitHub repo, and copy its *raw* URL
   (`https://raw.githubusercontent.com/<you>/<repo>/main/detection_rules.json`).
3. Paste that URL into Settings → Detection rules → Save. Phones check it daily (or tap "Check now").
   A downloaded file is only used if it parses and its version is higher than the bundled one.

# Release signing

`keystore/reelblocker-release.jks` and `keystore.properties` are git-ignored. **Back both up**
somewhere safe: without them you can't publish updates to an installed release build.
Build with `./gradlew :app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk`.
