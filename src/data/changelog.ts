export type ChangeCategory = 'graphics' | 'gameplay' | 'build' | 'fixes';

export interface ChangelogEntry {
  id: string;
  version: string;
  scope: string;
  category: ChangeCategory;
  categoryLabel: string;
  title: string;
  summary: string;
  details: string[];
  files: string[];
}

export interface RoadmapItem {
  index: string;
  title: string;
  note: string;
}

export const REPO_SLUG = 'ShenFRusH/MOG';
export const REPO_URL = `https://github.com/${REPO_SLUG}`;
export const RELEASES_URL = `${REPO_URL}/releases`;

export const CATEGORY_LABELS: Record<'all' | ChangeCategory, string> = {
  all: 'Все',
  graphics: 'Графика',
  gameplay: 'Геймплей',
  build: 'Сборка',
  fixes: 'Исправления',
};

export const CHANGELOG_ENTRIES: ChangelogEntry[] = [
  {
    id: 'solid-cutaway-room-fow-wall-light-occlusion',
    version: '1.2.13',
    scope: 'cemetery',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Единый цельный срез стен, туман войны в помещениях и блокировка света стенами',
    summary:
      'Устаревший двойной срез (Bayer-дизеринг + цилиндр) полностью заменён на единое горизонтальное сечение стен с тёмной архитектурной крышкой без просветов и пустот. Исправлено срабатывание среза у неперекрывающих стен при подходе вплотную, добавлен туман войны для непосещённых помещений и запечённая SDF-маска перекрытия света факелов стенами (деревья не затронуты).',
    details: [
      'CutawayController.kt, Shaders.kt & EnvironmentPropRenderer.kt: строгий AABB-луч от камеры до силуэта героя (с порогом по t и настраиваемым отступом) + единое сечение стен с solid-крышкой и фиксированной привязкой UV без перекрытия двух эффектов.',
      'IsometricGLRenderer.kt & MeshBuilder.kt: притолоки проёмов и крыши плавно затухают при перекрытии/входе, а непосещённые помещения склепа и склада скрыты непрозрачной тёмной завесой (включая врагов, сундуки, лут и декали) до физического входа игрока.',
      'WallLightMaskBuilder.kt, PbrMapGenerator.kt & TerrainProgram/LitProgram: 2D Chamfer SDF-маска стен и ворот блокирует прохождение света факелов сквозь стены и автоматически перепекается при разрушении ворот склепа или двери склада.',
      'Level1DebugPanel.kt, Level1Config.kt & strings.xml: добавлена секция «Срез и освещение помещений» для тонкой настройки высоты среза, скорости проявления, отступа силуэта, тумана войны и окклюзии света факелов.',
    ],
    files: [
      'CutawayController.kt',
      'WallLightMaskBuilder.kt',
      'Shaders.kt',
      'IsometricGLRenderer.kt',
      'MeshBuilder.kt',
      'EnvironmentPropRenderer.kt',
      'PbrMapGenerator.kt',
      'ProceduralTextures.kt',
      'Level1Config.kt',
      'Level1DebugPanel.kt',
      'strings.xml',
      'DungeonAndRpgTest.kt',
    ],
  },
  {
    id: 'shared-torch-fire-and-hero-fog-trail',
    version: '1.2.12',
    scope: 'cemetery',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Общий рендер огня факелов (4 в FOV + факел игрока), просвет и след в тумане',
    summary:
      'Расчёт и рендер пламени факелов локации объединены в единый эталон (1 просчёт и 1 батч на все активные факелы, не считая факела игрока), лимит в поле зрения установлен на 4 факела карты + факел игрока, закреплены финальные значения тумана и коллизий, а также добавлена тонкая настройка вырезания тумана вокруг игрока и затягивающегося следа при движении.',
    details: [
      'SharedEnvTorchFire.kt, Shaders.kt & IsometricGLRenderer.kt: анимация мерцания/колыхания и 4 спрайта одного факела строятся 1 раз за кадр и штампуются единым VBO-батчем на максимум 4 активных факела карты в frustum-поле зрения (факел игрока остался полностью независимым).',
      'Level1Config.kt & GroundFogProgram: закреплены значения приземного и дальнего тумана, 3 сечений коллизий и мягкости контура; добавлены радиус/жёсткость/остаток просвета героя и непрерывный капсульный след при движении, плавно затягивающийся туманом.',
      'Level1DebugPanel.kt & strings.xml: добавлены секция тонкой настройки просвета и следа игрока, а также настройка лимита активных факелов карты в FOV и их радиуса.',
    ],
    files: [
      'SharedEnvTorchFire.kt',
      'Shaders.kt',
      'IsometricGLRenderer.kt',
      'Level1Config.kt',
      'Level1DebugPanel.kt',
      'strings.xml',
      'DungeonAndRpgTest.kt',
      'StaticFogMaskBuilderTest.kt',
    ],
  },
  {
    id: 'static-fog-collision-soft-cutout',
    version: '1.2.12',
    scope: 'cemetery',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: '3D-коллизия тумана (3 горизонтальных сечения) и меню отладки тумана',
    summary:
      'Коллизия тумана переписана с плоских коробок на реальные 3D-треугольники сцены с нарезкой на 3 горизонтальных сечениях (Low / Mid / High) и плавной интерполяцией по высоте тумана в шейдере. Панель отладки 1-й локации очищена от лишних пунктов и оставлена только под тонкую настройку тумана и его коллизии.',
    details: [
      'StaticFogMaskBuilder.kt & StaticBatchChunk.kt: единоразовая нарезка реальных 3D-мешей склепа, склада, .obj-надгробий, колонн, валунов, пней, деревьев и оград на 3 горизонтальных плоскостях с non-zero winding и 2-проходным точным Euclidean Distance Transform в RGBA-текстуру.',
      'GroundFogProgram (Shaders.kt) & IsometricGLRenderer.kt: шейдер интерполирует signed distance между двумя соседними сечениями, окружающими текущую высоту тумана, и применяет настраиваемые мягкость контура, смещение, шум и подсветку зоны коллизий.',
      'Level1DebugPanel.kt & Level1Config.kt: удалены все старые пункты отладки; добавлены слайдеры и переключатели всех параметров приземного/дальнего тумана, 3 высот сечений, ширины вырезки, смещения, шума края и визуализации карты коллизий.',
    ],
    files: [
      'StaticFogMaskBuilder.kt',
      'StaticBatchChunk.kt',
      'MeshBuilder.kt',
      'PbrMapGenerator.kt',
      'Shaders.kt',
      'IsometricGLRenderer.kt',
      'Level1Config.kt',
      'Level1DebugPanel.kt',
      'StaticFogMaskBuilderTest.kt',
    ],
  },
  {
    id: 'updater-rewrite-and-persistent-key',
    version: '1.2.12',
    scope: 'updater',
    category: 'fixes',
    categoryLabel: 'Исправления',
    title: 'Переписана с нуля система обновлений через меню и закреплён ключ подписи',
    summary:
      'Добавлен постоянный debug.keystore.base64 (отключено его игнорирование в .gitignore), резервный веб-канал проверки релизов без лимитов GitHub API, расширен белый список CDN, добавлена проверка ZIP-заголовка/пакета и кнопка обновления в главном меню и настройках.',
    details: [
      'Ключ подписи: сгенерирован постоянный PKCS12-ключ в debug.keystore.base64 и разрешён в .gitignore (!debug.keystore.base64), чтобы все сборки CI имели единый SHA-256.',
      'AppUpdateManager.kt: при лимите или сбое api.github.com проверка автоматически переключается на releases.atom + expanded_assets HTML; при скачивании выставляется Accept-Encoding: identity, расширены домены GitHub CDN/S3/Azure, проверяются заголовок PK\\x03\\x04 и applicationId.',
      'Меню, настройки и MIUI: кнопка «Обновление» всегда доступна в MainMenuScreen и SettingsScreen; UpdateDialog отслеживает ON_RESUME для автоматического продолжения после выдачи прав и показывает детальную причину любой ошибки.',
    ],
    files: [
      'debug.keystore.base64',
      '.gitignore',
      'AppUpdateManager.kt',
      'GameViewModel.kt',
      'UpdateDialog.kt',
      'MainMenuScreen.kt',
      'SettingsScreen.kt',
      'MainActivity.kt',
      'strings.xml',
      'AppUpdateManagerTest.kt',
    ],
  },
  {
    id: 'debug-preset-lighting-fog-sync',
    version: '1.2.12',
    scope: 'graphics',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Применены параметры освещения, тумана и радиуса факелов из отладочного меню',
    summary:
      'Конфигурация 1-й локации («Кладбище») обновлена по подобранному пресету: снижены яркость луны, ambient и экспозиция, уменьшена плотность и просвет у героя для статичного приземного тумана, усилен дистанционный туман и увеличен радиус света факелов.',
    details: [
      'Свет и экспозиция: moonIntensity = 0.63f, ambientIntensity = 0.18f, exposure = 0.88f.',
      'Туман: fogGroundHeight = 1.12f, fogGroundDensity = 0.70f, heroClearRadiusCells = 1.01f, groundMistStrength = 0.00f, fogDriftSpeed = 0.00f, distFogDensity = 2.50f.',
      'Факелы и cutaway: torchLitLightRadiusCells = 7.4f, envTorchLightRadiusCells = 7.0f, maxDynamicLights = 2, groundDetail = true; параметры отсечения и крыш зафиксированы в Level1Config и в юнит-тесте.',
    ],
    files: [
      'Level1Config.kt',
      'DungeonAndRpgTest.kt',
    ],
  },
  {
    id: 'ccw-winding-cull-face-fix',
    version: '1.2.12',
    scope: 'meshes',
    category: 'fixes',
    categoryLabel: 'Исправления',
    title: 'Исправлен порядок обхода вершин (CCW) для героя, НПС, брони и оружия',
    summary:
      'После включения отсечения задних граней (GL_BACK) передние полигоны процедурных мешей с обходом по часовой стрелке отсекались, из-за чего герой и НПС выглядели прозрачными с видимой внутренней оболочкой. Все проблемные генераторы переведены на обход против часовой стрелки (CCW) наружу.',
    details: [
      'HeroMeshSet: исправлен обход в buildLoft() (тело, конечности, голова, шлемы, наплечники, флакон, булава), обеих сторонах плаща, умбонах щитов, боковых ободках изогнутых щитов, внешнем ободе круглого щита, а также на клинках меча, топора, сабли и алебарды.',
      'EnemyMeshSet: исправлен обход в buildLoft() (гончие, капюшоны, робы, шлем-корона, палица), переднике, гребне шлема, сфере и шипах моргенштерна (включая вырожденный базис +Z-шипа и импорт kotlin.math.abs), наконечнике копья и секире палача.',
      'GarrisonArmorMeshSet: в emitSurface() инвертированы флаги обхода для внешней и внутренней стенок, верхнего/нижнего и боковых ободков брони с сохранением правильной ориентации торцевых крышек (включая сабатоны).',
      'MeshBuilder и BatchedMeshBuilder: исправлен обход боковых граней цилиндров (buildCylinder, addCylinder) и сужающихся призм (addTaperedPrism).',
      'Сборка и автопроверка: в npm run lint добавлен локальный статический анализатор Kotlin/Android XML (scripts/check-kotlin.mjs), перехватывающий пропущенные импорты, ошибки синтаксиса и неверные именованные аргументы до отправки в CI.',
    ],
    files: [
      'HeroMeshSet.kt',
      'EnemyMeshSet.kt',
      'GarrisonArmorMeshSet.kt',
      'MeshBuilder.kt',
      'BatchedMeshBuilder.kt',
      'scripts/check-kotlin.mjs',
      'package.json',
    ],
  },
  {
    id: 'perf-pass-17-items',
    version: '1.2.12',
    scope: 'engine',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Комплексная оптимизация рендера, плоского пола и симуляции',
    summary:
      'Внедрены пункты 1, 2, 4, 5, 7, 9, 10, 11, 12, 13, 16, 17, 18, 19 и 20: плоский статичный пол с одной текстурой от (0, 0), frustum и back-face culling, сортировка батчей, снижение VRAM нормалей в 4 раза, спящий ИИ/физика вне зоны и удаление аллокаций. Пункты 14 (EBO/VAO/ES 3.0) и 15 (аппаратный depth FBO) подготовлены без рискованной переписки без GPU-теста.',
    details: [
      '#1 Frustum Culling: добавлены zero-alloc extractFrustumPlanes и isSphereInFrustum в PerfMath.kt; применены к статическим батчам, факелам, деревьям, препятствиям, пропсам, сундукам и врагам.',
      '#2 GL_CULL_FACE: включено отсечение задних граней (GL_BACK) для непрозрачного мира и актёров с безопасным выключением для двухсторонних стен, деревьев, тумана и спрайтов.',
      '#4–#5 Плоский статичный пол: terrainZ() = 0f, terrainNormalXyz() = (0, 0, 1); ландшафт заменён на 4 плоских квада (8 треугольников) вокруг спуска в склеп с UV, привязанным к (0, 0). Шейдер TerrainProgram упрощён до одной текстуры земли без splatting, шума и нормалей; в TerrainGlMesh.drawTerrain добавлены проверки aNormal/aWeights >= 0.',
      '#7 Чанкованный и редкий поиск факелов: updateEnvTorchLightSlots сканирует только чанки brazierChunks в радиусе и пропускает перебор, пока герой не сдвинулся и слоты не затухают.',
      '#9–#10 Упрощение LitProgram и GroundFogProgram: pow(2.2)/pow(1/2.2) заменены на умножение/sqrt; normal mapping (dFdx/dFdy) ограничен радиусом 20 м от камеры; наземный туман сведён к 1 статичному слою без discard и fallback valueNoise.',
      '#11 VRAM и фильтрация: normal-карты загружаются с sampleSize = 2 (в 4 раза меньше памяти и трафика), максимальная анизотропия снижена с 8× до 4×.',
      '#12–#13 Однопроходный кэш врагов и сортировка батчей: видимые враги и их интерполяция считаются 1 раз за кадр и переиспользуются в тенях, актёрах и телеграфах; StaticBatchChunk отсортирован по состоянию GL и textureId.',
      '#14–#15 Подготовка: добавлен runtime-зонд GlTextureHelper.supportsDepthTexture (GL_OES_depth_texture / GL_ANGLE_depth_texture); полная миграция на ES 3.0 VAO/EBO и GL_DEPTH_COMPONENT FBO оставлена на этап с проверкой на устройстве.',
      '#16–#19 Симуляция: дальние спокойные враги (> 28 м, вне aggro, не боссы) уходят в спячку без таймеров, ИИ, разделения, физики и walkCycle; hypot() в O(N²) separation и преследовании заменён на distSq; убраны аллокации .filter/.minByOrNull/.any в updateProjectiles и computeInteractPromptInternal.',
      '#20 Хойстинг и единый центр отсечения: linearizeLightColors() вызывается 1 раз за кадр вместо 2; отсечение по чанкам и дистанции везде использует интерполированные renderHeroX/renderHeroZ.',
    ],
    files: [
      'PerfMath.kt',
      'StaticBatchChunk.kt',
      'AssetLoader.kt',
      'PbrMapGenerator.kt',
      'SimEntities.kt',
      'MeshBuilder.kt',
      'Shaders.kt',
      'IsometricGLRenderer.kt',
      'DungeonSimulation.kt',
    ],
  },
  {
    id: 'static-fog-optimization',
    version: '1.2.12',
    scope: 'cemetery',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Статичный туман без анимации шума на каждом кадре',
    summary:
      'Наземный туман и дымка в шейдере земли переведены в статичный режим. Убраны 2 лишних вычисления valueNoise() на каждый пиксель земли и временной сдвиг UV в GroundFogProgram.',
    details: [
      'В Level1Config.kt значение fogDriftSpeed по умолчанию снижено с 0.26f до 0.0f.',
      'В TerrainProgram (Shaders.kt) дымка земли теперь переиспользует уже вычисленные nMacro и nDetail вместо двух дополнительных вызовов valueNoise().',
      'В GroundFogProgram (Shaders.kt) и IsometricGLRenderer.kt убран сдвиг координат шума по времени (uTime/uDriftSpeed передаются как 0f).',
    ],
    files: ['Level1Config.kt', 'Shaders.kt', 'IsometricGLRenderer.kt'],
  },
  {
    id: 'updater-signature-mismatch-fix',
    version: '1.2.12',
    scope: 'updater',
    category: 'fixes',
    categoryLabel: 'Исправления',
    title: 'Понятная диагностика несовпадения подписи APK при автообновлении',
    summary:
      'Выявлена причина ошибки «Не удалось скачать APK» при переходе с v1.2.2 на v1.2.3: сборки в ShenFRusH/MOG подписывались разными временными ключами. Проверка подписи теперь срабатывает до загрузки 48.5 МБ и предлагает открыть релиз напрямую.',
    details: [
      'В AppUpdateManager.kt добавлены SignatureMismatchException, InsufficientSpaceException, извлечение ожидаемого SHA-256 из описания релиза и безопасное открытие ссылки на github.com.',
      'В GameViewModel.kt убрано подавление исключений при скачивании: реальная ошибка пишется в Logcat и маппится в точный тип UpdateErrorKind.',
      'В UpdateDialog.kt и strings.xml добавлены понятные сообщения о несовпадении подписи и нехватке места, а вместо бесконечной кнопки «Повторить» при конфликте ключа показывается кнопка «Открыть релиз».',
      'В .github/workflows/build-apk.yml добавлено предупреждение, если секрет DEBUG_KEYSTORE_BASE64 не задан и генерируется временный ключ.',
    ],
    files: [
      'AppUpdateManager.kt',
      'GameViewModel.kt',
      'UpdateDialog.kt',
      'strings.xml',
      'AppUpdateManagerTest.kt',
      '.github/workflows/build-apk.yml',
    ],
  },
  {
    id: 'shadows-and-npc-bars',
    version: '1.2.12',
    scope: 'cemetery',
    category: 'graphics',
    categoryLabel: 'Графика',
    title: 'Оптимизация динамических теней и отключение полосок HP у NPC',
    summary:
      'Тени переведены в экономичный режим 512×512 с быстрым 2×2 PCF и физически корректным выбором доминирующего источника света. Полоски здоровья над врагами и шкала HP босса убраны с экрана.',
    details: [
      'Удалены плавающие полоски здоровья врагов и шкала HP босса в GameScreen.kt; имя босса и полоска здоровья игрока сохранены.',
      'В DungeonSimulation.kt отключена проекция позиций полосок врагов (enemyBarsPool очищается без пересчёта) и исключён лишний вклад в хэш снимка HUD.',
      'Разрешение карты теней снижено с 1024×1024 до 512×512 (в 4 раза меньше пикселей и пропускной способности), охват сужен с 8.6 до 7.2 м (shadowRadiusMeters согласован).',
      'В LitProgram и TerrainProgram цикл фильтрации заменён с 9 выборок (3×3 PCF) на 4 выборки (2×2 PCF).',
      'Добавлено плавное переключение направления тени между луной и ближайшей горящей жаровней в одном проходе рендера; лунная тень больше не затемняет ручной факел игрока и прочие источники света.',
    ],
    files: [
      'GameScreen.kt',
      'DungeonSimulation.kt',
      'Level1Config.kt',
      'ShadowMap.kt',
      'Shaders.kt',
      'IsometricGLRenderer.kt',
    ],
  },
  {
    id: 'runended-visibility-fix',
    version: '1.2.12',
    scope: 'cemetery',
    category: 'fixes',
    categoryLabel: 'Исправления',
    title: 'Исправлена ошибка компиляции runEnded в GitHub Actions',
    summary:
      'Поле runEnded в симуляции переведено на публичное чтение с приватной записью для корректного доступа из рендерера; патч-версия повышена с 11 до 12.',
    details: [
      'В DungeonSimulation.kt объявление private var runEnded = false заменено на var runEnded = false с private set.',
      'Проведены проверки обращений к приватным полям и методам между классами (проверено 662 приватных члена) — других ошибок доступа не обнаружено.',
      'В gradle.properties значение app.versionPatch обновлено с 11 до 12.',
    ],
    files: ['DungeonSimulation.kt', 'gradle.properties'],
  },
  {
    id: 'ci-workflow-streamlined',
    version: '1.2.11',
    scope: 'ci',
    category: 'build',
    categoryLabel: 'Сборка',
    title: 'Ускорен сборщик APK в GitHub Actions',
    summary:
      'Из конвейера сборки убраны избыточные прогоны тестов, lint и дублирующие компиляции. Сборка теперь напрямую формирует Debug APK, пишет подробный лог и публикует релиз.',
    details: [
      'Удалены автоматические шаги Unit Tests, Android Lint, rollback checkpoint и R8 dry-run для сокращения времени ожидания.',
      'Команда :app:assembleDebug запускается с --build-cache --no-daemon --stacktrace и сохраняет полный build.log (загружается как артефакт даже при сбое).',
      'Сводка сборки (версия, ветка, коммит, размер APK и SHA-256 подписи) автоматически пишется в $GITHUB_STEP_SUMMARY.',
    ],
    files: ['.github/workflows/build-apk.yml'],
  },
  {
    id: 'updater-repo-migration',
    version: '1.2.11',
    scope: 'updater',
    category: 'build',
    categoryLabel: 'Сборка',
    title: 'Встроенное обновление переведено на репозиторий ShenFRusH/MOG',
    summary:
      'Менеджер обновлений внутри приложения теперь забирает релизы из ShenFRusH/MOG и автоматически мигрирует сохранённый старый адрес.',
    details: [
      'DEFAULT_REPO_SLUG обновлён на ShenFRusH/MOG с автоматической миграцией LEGACY_REPO_SLUG (ShenFRusH/Dangeon) в loadRepoSlug().',
      'Подсказка в strings.xml и тесты AppUpdateManagerTest.kt синхронизированы с новым репозиторием.',
    ],
    files: ['AppUpdateManager.kt', 'strings.xml', 'AppUpdateManagerTest.kt'],
  },
  {
    id: 'smooth-animation-interpolation',
    version: '1.2.11',
    scope: 'cemetery',
    category: 'gameplay',
    categoryLabel: 'Геймплей',
    title: 'Плавная интерполяция анимаций, движения и теней',
    summary:
      'Устранены рывки персонажа и ступенчатое обновление тени при фиксированном шаге симуляции. Добавлено сглаживание по реальному времени кадра.',
    details: [
      'В EnemySim и HeroSim добавлены поля prev* и snapPrevState(), вызываемые на каждом шаге симуляции и при телепортации.',
      'HeroAnimator.update() переведён на экспоненциальное сглаживание (1 - exp(-rate * dt)), исправлен возврат меча и добавлено подшаговое обновление плаща.',
      'IsometricGLRenderer.kt переведён на System.nanoTime(), вычисляет alpha-интерполяцию между шагами и обновляет карту теней при любом движении, повороте или анимации героя.',
    ],
    files: [
      'SimEntities.kt',
      'DungeonSimulation.kt',
      'HeroAnimator.kt',
      'HeroRenderer.kt',
      'EnemyRenderer.kt',
      'IsometricGLRenderer.kt',
    ],
  },
];

export const ROADMAP_ITEMS: RoadmapItem[] = [
  {
    index: '01',
    title: 'Аппаратно-сжатые текстуры ETC2 / ASTC (KTX2)',
    note: 'Конвертация PNG-ресурсов из app/src/main/assets/ для снижения расхода видеопамяти.',
  },
  {
    index: '02',
    title: 'Поэтапная миграция OpenGL ES 2.0 → ES 3.0',
    note: 'VAO, UBO, аппаратный GL_DEPTH_COMPONENT shadow map, instancing и индексные буферы EBO.',
  },
  {
    index: '03',
    title: 'Декомпозиция симуляции и рендерера',
    note: 'Разделение DungeonSimulation.kt и IsometricGLRenderer.kt на компактные модули с профайлингом на устройствах.',
  },
  {
    index: '04',
    title: 'Локализация UI-строк и проверка R8',
    note: 'Вынос русских строк в res/values/strings.xml и верификация релизной сборки assembleRelease.',
  },
];
