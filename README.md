This is a Kotlin Multiplatform project targeting Android, Desktop (JVM), iOS, Web, built with
the [Kotlin Toolchain](https://kotlin-toolchain.org/dev/).

- [/app/androidApp](./app/androidApp) contains the Android application.
- [/app/desktopApp](./app/desktopApp) contains the desktop (JVM) application.
- [/app/iosApp](./app/iosApp) contains the iOS application.
- [/app/shared](./app/shared) holds the code shared across your applications — Compose UI, business logic, and
  platform-specific implementations. [src](./app/shared/src) is for common code; the sibling `src@<platform>` folders
  (for example `src@android`) hold code compiled only for the platform named in the folder.
- [/app/wasmJsApp](./app/wasmJsApp) contains the web application, compiled to WebAssembly with Kotlin/Wasm.
- [/app/jsApp](./app/jsApp) contains the Kotlin/JS application. Both web apps share the same entry point
  `startWebApp()` in [app/shared/src@web/WebAppEntry.kt](./app/shared/src@web/WebAppEntry.kt); each app's `main()`
  simply delegates to it.
- [/lib/core](./lib/core) holds the code shared across the project, including the greeting helper used by the apps.

The `kotlin` (macOS/Linux) and `kotlin.bat` (Windows) scripts in the project root are self-bootstrapping wrappers for
the Kotlin Toolchain: they download the pinned toolchain version on first use, so no separate installation is required.
Build the whole project with `./kotlin build`.

### Running

Use the run configurations provided by the run widget in your IDE's toolbar. You can also run each module from the
command line:

- Android app: `./kotlin run -m androidApp`
- Desktop app: `./kotlin run -m desktopApp`
- iOS app: `./kotlin run -m iosApp`
- Web app (Kotlin/Wasm): `./kotlin run -m wasmJsApp`
- Kotlin/JS app: `./kotlin build -m jsApp` (the `js/app` product type is still in preview and cannot be launched
  directly by `kotlin run`; its compiled output under `build/tasks/` needs to be hosted manually in a browser or run
  with a JS runtime)

### Testing

Run the project's tests with `./kotlin test`, or `./kotlin test -m <module>` for a single module.

---

Learn more
about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html), [Kotlin Toolchain](https://kotlin-toolchain.org/dev/), [Compose Multiplatform](https://kotlinlang.org/compose-multiplatform/), [Kotlin/Wasm](https://kotl.in/wasm/), [Kotlin/JS](https://kotlinlang.org/docs/js-overview.html).
