# Klar

An Android to-do app that shows what counts now and keeps the rest out of sight. Klar is Swedish for done. There is no account and no server.

- **Today** shows this part of the day, and what is still open from earlier. The rest of the day is one line. With more than five tasks it helps you choose.
- **Small steps**: "Help me break it down" asks for one step at a time, starting with a tiny one. Finished steps are kept, to use again.
- **Just one thing**: one step on the whole screen, with a timer you can see. "I'm stuck" makes the step smaller.
- **Schedule**: a day, a part of the day or a time, and weekdays to repeat on. "Pick a day and time" sets both while you add something.
- **Multiple times a day** lets you choose several reminder times for one task. Check off, snooze or skip each time separately. Open any upcoming occurrence and tap "Edit all reminder times" to change the schedule.
- **Just write it**: "return the rental tomorrow at 10" gets its day and time by itself. You see what Klar understood before you add it. In English.
- **Heads-up**: a task with a time can warn you up to a day before, and remind you when you have to leave.
- **Coming up**: a month with a dot on the days that have something. Tap a day to see it or to add to it.
- **Reminders** with a time come back until you tap Done, Snooze or Not today. The morning tells you everything planned for the day, and tasks without a time get one reminder when their part of the day starts.
- **Calendar**: shows events from Google Calendar and other calendars on the phone, if you turn it on. It only reads them. It reminds you to get ready, and to leave if you set how long you travel.
- **Plants**: with the plant app [Spira](https://github.com/SlamJ/plant-app), what your plants need shows up as tasks. Ticking one off here ticks it there.
- **Add from anywhere**: share a text or link to Klar, or use its button in the quick settings.
- **Pick for me** chooses a task and starts five minutes. **Low energy** keeps what you can manage and moves the rest.
- **Evening**: what you got done, and up to three things for tomorrow.
- **Time guesses**: guess how long a task takes, and see how long it took.
- **Add** takes a whole brain dump, typed or spoken: each line is a task. **Later** keeps what has no day yet.
- **No guilt**: what is left from before asks once: today, tomorrow or let it go? There are no streaks.
- **Backup**: one file, for example in Google Drive, that the app updates after every change.

The rules are in `Model.kt`.

## Install

Download `klar.apk` from the newest release on GitHub and open it. It needs Android 13 or newer.

When there is a new version, the app says so and shows what is new. Nothing is downloaded before you tap Update, and Android asks once more before it installs. You can turn this off under Settings.

## Build

Needs Linux with podman.

```
tools/gradle.sh testDebugUnitTest
tools/build-apk.sh      # makes dist/klar.apk
tools/emulator.sh       # starts a test phone, needs /dev/kvm
```

**Back up `klar.keystore` and `keystore.properties`.** The first build creates them and git ignores them. Android only installs an update signed with the same key.

## Release

Commit first: the version is 1.0. and the number of commits. The tag must be `v1.0.<number>`, with one APK attached.
