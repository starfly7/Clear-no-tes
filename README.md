# Clear Notes — Android note-taking app

**Made for everyone.**

Clear Notes is Daniel's personal note-taking app for Android, built with Kotlin and Jetpack Compose, with accessibility at its heart.

## Accessibility first

Clear Notes is made for everyone, including people who use Android screen readers. It is not made for just one screen reader: it is designed to be usable with SandFly, Talk Forward, TalkBack, and other Android screen readers.

Daniel, the app's creator, personally uses SandFly (created by Aaron) and Talk Forward (created by Yannick), with TalkBack as a backup if needed. He has tested Clear Notes with a screen reader and uses the app himself on a daily basis.

## About the creator

<img src="docs/images/daniel.svg" alt="Daniel, the creator of Clear Notes, sitting indoors with a white dog beside him" width="200">

Clear Notes was created by Daniel, who uses Android screen readers himself and made this app for everyone.

**The Clear family, brought to you by Dan and Serenity.**

## Features

- Large, bold labels and generous touch targets
- Notes list with search
- **Sort by** Name, Date or Time buttons (tap the selected one again to reverse the order); the choice is remembered. Search results are announced to screen readers once typing pauses
- Date and time filter ("notes changed since") using a date picker, then a time picker with keyboard entry or a clock dial
- Select mode: long-press a note or tap **Select**, then use **Select all** and **Delete** with a confirmation. Screen readers announce the selected count and each note as a checkbox
- Note title and content editor
- Delayed autosave (internal SharedPreferences persistence)
- Save, Share (Android Sharesheet), and a separate Cloud button: one-tap send to Google Drive, Dropbox, OneDrive or Box when installed, plus any other cloud or folder via the Storage Access Framework. Cloud apps are hidden from the Sharesheet to keep it short.
- Import plain-text notes via SAF
- Spell-check / auto-correction preference passed to the IME
- Brief accessibility hints preference (adds spoken action hints, e.g. "Open note")
- Delete confirmation, system Back support, and save-on-exit so edits are never lost
- Accessibility semantics for Android screen readers, including custom actions on each note (open your screen reader actions menu on a note to find **Delete note**), "Select note" on long-press, and item-position announcements ("item 3 of 12")

## Requirements

- Android Studio (a recent stable release that supports Android Gradle Plugin 8.13)
- JDK 17
- Android SDK 35

## How to build and run

1. Open the `ClearNotes` folder in Android Studio.
2. Let Gradle sync (Android Studio will download the Gradle wrapper and dependencies on first open).
3. Connect a device or start an emulator (API 26+).
4. Click **Run** on the `app` configuration.

### Generate a release APK

In Android Studio:

1. **Build → Generate Signed Bundle / APK…**
2. Choose **APK**
3. Create or select a keystore
4. Build the release variant

Or from the terminal (after Android Studio has generated the wrapper):

```bash
./gradlew assembleDebug          # debug APK
./gradlew assembleRelease        # release APK (unsigned unless configured)
```

Debug APK location:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Project structure

```
ClearNotes/
├── app/
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/io/github/starfly7/clearnotes/
│       │   ├── MainActivity.kt
│       │   ├── data/
│       │   │   ├── Note.kt
│       │   │   └── NotesRepository.kt
│       │   └── ui/
│       │       ├── ClearNotesApp.kt
│       │       ├── NoteActions.kt
│       │       ├── NotesViewModel.kt
│       │       ├── NotesListScreen.kt
│       │       ├── NoteEditorScreen.kt
│       │       ├── SettingsScreen.kt
│       │       └── Theme.kt
│       └── res/
├── gradle/libs.versions.toml   (version catalog)
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## Implementation notes

This is a complete, runnable prototype. Before a production release:

1. Validate SandFly, Talk Forward, TalkBack, other Android screen readers, Switch Access, Voice Access, and Braille display on physical devices.
2. Migrate persistence from SharedPreferences to Room (or similar) with backup/restore and optional encryption.
3. Add UI tests and automated accessibility checks.
4. Consider rich text, attachments, categories, widgets, and real cloud sync if needed.
5. Cloud/Export currently produces a `.txt` copy through SAF; it does not create provider-specific share links.

## App identity

- Package: `io.github.starfly7.clearnotes`
- Display name: `ClearNotes`
