# Технические заметки по оптимизации и OpenGL ES 3.0 (RU)

## 1. Миграция на OpenGL ES 3.0
- Все графические модули переведены на `android.opengl.GLES30` и шейдеры `#version 300 es` (`in`/`out`, `out vec4 fragColor`, `texture()`, встроенные производные без `GL_OES_standard_derivatives`).
- `AndroidManifest.xml` требует `android:glEsVersion="0x00030000"`.
- `MsaaEglConfigChooser` запрашивает строго `EGL_OPENGL_ES3_BIT_KHR` (`0x0040`). Тихого отката на OpenGL ES 2.0 нет.
- `GlDiagnostics` проверяет `GL_MAJOR_VERSION >= 3`, список расширений через `glGetStringi`, логи шейдеров/FBO и ошибки GL. При неподдерживаемом устройстве показывается явное русское окно ошибки.
- `GlResourceTracker` ведёт атомарные счётчики активных мешей, VBO, VAO, текстур и вершин.
- Кэшируются VAO в `GlMesh`, `TerrainGlMesh`, `BatchedGlMesh`, `WeaponTrailRenderer` и для батча факелов (`envFlameVaoId`).
- Одноканальные маски света стен переведены на `GL_R8`/`GL_RED`/`GL_UNSIGNED_BYTE`. Устранена дублирующая копия меша земли на 1-й локации (`sharedTerrainMesh`).

## 2. Асинхронная загрузка и переходы между локациями
- `LocationLoadStateMachine` управляет фазами `preparing -> generating -> building -> uploading -> ready | failed`, отменяет устаревшие эпохи, дедуплицирует повторные запросы `(floor, seed)`, ограничивает число повторов (`maxAttempts = 3`) и фиксирует тайминги (`genMs`, `buildMs`, `uploadMs`, `totalMs`).
- `GameViewModel` генерирует 2-ю локацию (`DungeonGenerator.generate(2, ...)`) в фоне (`Dispatchers.Default`), в том числе при автоматическом спуске по лестнице склепа.
- `IsometricGLRenderer` сразу освобождает меши старого этажа, строит CPU-данные катакомб (`CatacombMeshBuilder.prepareCpuData`) в фоновом потоке `mog-mesh-builder` и загружает чанки в GPU с лимитом `4.5 мс/кадр`, освобождая CPU-массивы сразу после создания VBO.
- Во время загрузки/ошибки в `GameScreen` отображается русский оверлей с прогресс-баром и кнопкой «Повторить».

## 3. Оптимизации симуляции, коллизий и ИИ
- `DungeonFloor.sampleVerticalAt()` принимает пространственные корзины `colObsBuckets` / `colObsBaseY` без аллокаций вместо полного прохода по 1500+ препятствиям.
- `updateProjectiles()` использует корзины жаровен, препятствий и сундуков и игнорирует разрушенные препятствия.
- `updateCatacombFog()` кэширует двери по ID (`cachedCatDoorById`) и пропускает кадры, когда туман стабилизирован и позиция/версия дверей не менялись.
- `hasCatacombSight()` проверяет кэшированный массив закрытых непрозрачных дверей с ранним AABB-отсечением отрезка.
- Предикат `packIsBlockedFn` вынесен в поле, чтобы не создавать замыкание каждый тик при обновлении стай волков.

## 4. Централизованная «Неуязвимость»
- Добавлен единый шлюз `applyHeroHpDamage(amount, lethal, deathCause)` в `DungeonSimulation`.
- При включённом режиме «Неуязвимость» (`DevTuningConfig.godMode`, по умолчанию ВЫКЛ) HP героя не уменьшается ни от ударов врагов, ни от молнии, при этом полностью сохраняются определение попадания, отбрасывание, блок/парирование, вспышки, искры, звук и оглушение врага.
- Переключатель вынесен в общее меню отладки (`CatacombUnifiedDebugContent`), доступное из `DevTuningOverlay` и `Level1DebugPanel`.

## 5. Непроверенные на устройстве пункты
- В контейнере отсутствуют JDK, Android SDK и Gradle: `./gradlew :app:assembleDebug`, `:app:testDebugUnitTest`, реальный запуск на OpenGL ES 3.0 и замеры 60 FPS / пиковой памяти требуют прогона в GitHub Actions CI и на физическом Android-устройстве.
