# Железный Обет (IronVow / Dangeon)

Мрачная офлайн 3D изометрическая экшен-RPG и роглайт для Android (Kotlin, Jetpack Compose, OpenGL ES, Room).

## Архитектура

- `app/src/main/java/com/example/game/` — симуляция (`DungeonSimulation`), генерация этажей (`Level1CemeteryGenerator`, `DungeonGenerator`), `CutawayController`, `LootAndPerks`, `PerformanceControl`.
- `app/src/main/java/com/example/gl/` — OpenGL ES рендерер (`IsometricGLRenderer`), шейдеры (`Shaders`), тени (`ShadowMap`), батчинг/кэши (`BatchedGlMesh`, `FenceMeshCache`, `TreeMeshCache`, `Level1SpatialGrid`), загрузчик `.obj`/текстур (`AssetLoader`).
- `app/src/main/java/com/example/data/` — Room БД (`AppDatabase`, `GameDao`, `Entities`), репозитории (`GameRepository`, `DevTuningRepository`) и общий `AppJson.moshi`.
- `app/src/main/java/com/example/audio/` — процедурный `SoundSynth` (`SoundPool`, AudioFocus, обработка `ACTION_AUDIO_BECOMING_NOISY`, троттлинг, бесшовный OGG Vorbis `torch_fire_loop.ogg`).
- `app/src/main/java/com/example/ui/` — экраны и HUD на Jetpack Compose (высокочастотный `hud` `StateFlow` ограничен веткой `ScreenRoute.GAME`; дев-инструменты закрыты `BuildConfig.DEBUG`).
- `app/src/main/java/com/example/update/` — `AppUpdateManager` с allow-list хостов GitHub Releases, лимитом размера, проверкой свободного места (`StatFs`) и сверкой SHA-256 подписи APK.

## Сборка и проверки

```bash
# Unit-тесты (JVM / Robolectric)
./gradlew :app:testDebugUnitTest

# Android Lint
./gradlew :app:lintDebug

# Debug APK
./gradlew :app:assembleDebug

# Release-компиляция / R8 (при наличии keystore)
./gradlew :app:compileReleaseKotlin
```

## CI/CD

Workflow `.github/workflows/build-apk.yml`:
- Запускается на `push`, `pull_request` (`main`/`master`) и `workflow_dispatch` с `timeout-minutes: 30`.
- Обязательно прогоняет `testDebugUnitTest` и `lintDebug` перед сборкой и публикацией APK.
- На PR публикация релизов отключена; проверяется `compileReleaseKotlin`.
- Для закрепления сертификата автообновления можно задать Gradle-свойство `-Pupdate.pinnedCertSha256=<HEX>`.

## Дорожная карта (следующие шаги на Android SDK / устройстве)

1. Конвертировать PNG-текстуры из `app/src/main/assets/` в аппаратно-сжатые **ETC2/ASTC (KTX2)**.
2. Спроектировать поэтапную миграцию **OpenGL ES 2.0 → ES 3.0** (VAO, UBO, аппаратный `GL_DEPTH_COMPONENT` shadow map, `glDrawElementsInstanced`, индексные буферы EBO).
3. Разбить монолиты `DungeonSimulation.kt` (5k+ строк) и `IsometricGLRenderer.kt` (3k+ строк) на модули с прогоном полного набора тестов и профайлингом на целевых устройствах.
4. Вынести захардкоженные русские строки из `ui/` в `res/values/strings.xml`.
5. Проверить фактический `R8` (`assembleRelease`) и при необходимости дополнить `app/proguard-rules.pro`.
