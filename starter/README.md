# Weft starter

A small app for Android and iOS whose screens come from a portal on your own computer. Change a screen in the browser, and the open app
shows it. Everything here is free and runs without an account anywhere.

You need JDK 21 and Android Studio, and for iOS a Mac with Xcode. Copy this folder to begin a project of your own.

> [!NOTE]
> A copy takes Weft 0.2.0 from Maven Central, where it may not be yet. Until then, use the folder inside the Weft repository: it builds the
> Weft next to it. The first start then takes several minutes.

## 1. Start the portal

```bash
./gradlew :portal:run
```

Open <http://localhost:8090> and sign in as `me@example.com` with the password `weft-starter`. Your app is there already, with two screens.
The first start downloads a small PostgreSQL database. What you change is kept in `portal/data`; delete that folder to start again.

## 2. Start the app

- **Android emulator:** open this folder in Android Studio and run `androidApp`. Or, with an emulator running:
  ```bash
  ./gradlew :androidApp:installDebug
  ```
- **Android phone:** connect it with a cable, and let it reach your computer before you run the app:
  ```bash
  adb reverse tcp:8090 tcp:8090
  ```
- **iPhone simulator:** open `iosApp/Starter.xcodeproj` in Xcode and press Run.

The app also starts without the portal, because it has a copy of its first screens inside.

## 3. Change a screen

1. In the portal, open the app **starter**, then **Screens**, then `home`.
2. Click the greeting and write something else.
3. Release it to everyone. The open app changes by itself.

## Where things are

| Folder | What it is |
|---|---|
| `shared` | The app: one function, `App`, that connects to the portal and shows its screens |
| `screens` | The first screens, written in Kotlin. After the first start, change them in the portal |
| `androidApp`, `iosApp` | The Android and iOS programs around `App` |
| `portal` | The portal for this computer |

## Make it yours

- **Name:** change `applicationId` in `androidApp/build.gradle.kts`, `PRODUCT_BUNDLE_IDENTIFIER` in Xcode, and the app's label in both.
- **Look:** the colors are in `screens/src/commonMain/kotlin/starter/Screens.kt`, and each screen can have its own in the builder.
- **A portal on the internet:** [host one](https://github.com/KhubaibKhan4/weft/blob/main/docs/guide.md#run-a-portal-for-several-apps), make
  an app in it, and put its address in `PORTAL` in `App.kt` and its id and key in `Screens.kt`. The local portal is only for this computer,
  because its password is in the code.
- **Privacy:** the app sends a random id for the phone, the names of events, and problems with a screen. Say so in your privacy policy.
