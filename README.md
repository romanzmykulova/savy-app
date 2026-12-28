# Savy

The phone app of the Savy CRM: Team Chat, AI chats and voice calls, for more than one company at once. Android first; the iPhone app comes from the same code. **In the making: there is nothing to install yet.**

| | |
|---|---|
| `shared` | everything that is no screen: the network, accounts, the voice line. Tests run natively on Linux. |
| `ui` | every screen, in Compose Multiplatform |
| `androidApp`, `iosApp` | what only the one or the other phone does |
| `tools` | the guard before every push, the tests on an emulator |

```
./gradlew :androidApp:assembleDebug          # the Android app
./gradlew :shared:linuxX64Test               # the tests of the logic
iosApp/on-a-mac.sh use                       # on a Mac: the iPhone app in the simulator
git config core.hooksPath tools/hooks        # once after cloning, before anything is pushed
```

A push to `main` builds the Android app, compiles the iPhone app's Kotlin and runs the tests. A push to `e2e` lets an Android emulator use the app, a push to `e2e-ios` an iPhone simulator; pictures and verdicts come to the branches `ci-android` and `ci-ios`.

Public to read; all rights reserved.
