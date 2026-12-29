# Event DND

An Android app that turns on Do Not Disturb while a calendar event is happening and turns it off afterwards. Needs Android 15 or newer.

## Which events count

Timed events on visible calendars, unless they are marked "free", declined or cancelled. All-day events are ignored. To change this, edit `silencesPhone` in `app/src/main/java/com/localtouch/eventdnd/Planner.kt`.

Alarms and media still play. Calls and messages follow your phone's own DND exceptions.

## Texting people back (optional, off by default)

When a contact calls during an event and you don't answer, Event DND can text them a message you choose. It texts each person once per event, and only while DND is on. It ignores numbers that aren't in your contacts, hidden numbers, and calls that arrive while you're already on another call. Your phone plan's normal text rates apply.

Android blocks text and call access for apps installed outside the Play Store. If the permission prompt is refused, open the app's settings page, tap the three dots, choose **Allow restricted settings**, then allow access under Permissions.

## Samsung Routines (optional, off by default)

Event DND can post a notification titled **Event DND started** when it turns DND on, and **Event DND ended** when DND goes off, even if you turned it off by hand. A routine with the "Notification received" condition can react to those titles.

## Install

1. On your phone, download [event-dnd.apk](https://github.com/mrcarl007/event-dnd/releases/latest/download/event-dnd.apk) and open it. If it saved under another name, rename it to `event-dnd.apk`.
2. Allow installs from that app if asked. Samsung's **Auto Blocker** (Settings > Security and privacy) blocks sideloaded apps, so you may need to turn it off while installing.
3. Open Event DND, grant the three permissions and turn on the switch.

From version 1.2, the app shows an **Update** button when you open it and a newer version is out. Tap it, then open the download to install it over the old one. Version 1.0 was signed with a temporary key, so uninstall that one first.

## Publish a new version

Raise `versionCode` and `versionName` in `app/build.gradle.kts` and push to the default branch. GitHub tests, signs and publishes it. This needs two repository secrets, `SIGNING_KEY_BASE64` and `SIGNING_KEY_PASSWORD`. Never commit the key: without it, existing users can't update.

## How it works

`Syncer.sync()` reads the next 24 hours of events, sets DND to match, and sets an alarm for the next start or end. It also runs when the calendar changes, after a restart, and at least every 6 hours.

`AutoReply` handles missed calls. It keeps no call history, only who has been texted during the current event and the last result.

Calendar, call and contact data stay on the phone. The app uses the internet only to ask GitHub for the newest version number when you open it.

## Build it yourself

`./gradlew testDebugUnitTest assembleDebug` (needs JDK 17+ and the Android SDK). This makes a test version called "Event DND Test" that installs next to the real app.
