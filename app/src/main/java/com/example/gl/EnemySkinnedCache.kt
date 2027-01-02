package com.example.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import com.example.model.EnemyKind
import kotlin.math.floor

/**
 * Builds and owns the shared GPU vertex-skinning resources for all 11 [EnemyKind] archetypes:
 * 1. A single 4x5 PBR texture atlas (`1024x1280`, 256x256 per material slot: albedo + normal + ORM)
 *    registered on [SkinnedLitProgram], eliminating mid-draw texture binds across enemy kinds.
 * 2. One shared [SkinnedGlMesh] VBO per [EnemyKind] containing every body part, armor piece,
 *    headgear, mantle, stole, shield, and weapon transformed to bone-local rest space with dual-bone
 *    weights (`deltoidCap`, `neck`, and `skirt`/`robeSkirt`/`apron` waist seams) and baked part tints.
 */
class EnemySkinnedCache(
    context: Context,
    heroTex: HeroTextures,
    skinnedLit: SkinnedLitProgram
) {
    val atlasAlbedoTex: Int
    val atlasNormalTex: Int
    val atlasOrmTex: Int

    private val meshesByKind: Array<SkinnedGlMesh?> = arrayOfNulls(EnemyKind.entries.size)

    init {
        val atlasIds = buildAndUploadAtlas(context, heroTex, skinnedLit)
        atlasAlbedoTex = atlasIds[0]
        atlasNormalTex = atlasIds[1]
        atlasOrmTex = atlasIds[2]

        val heroRaw = HeroMeshSet.buildEnemyRawParts()
        val enemyRaw = EnemyMeshSet.buildRawParts()
        val shovelText = context.assets.open("objects/enemies/gravedigger_shovel.obj")
            .bufferedReader()
            .use { it.readText() }
        val shovelRaw = AssetLoader.parseObjText(shovelText, convertXyZupToGl = true, scale = 1f)

        for (kind in EnemyKind.entries) {
            val data = if (kind == EnemyKind.HOUND) {
                buildHoundSkinnedData(enemyRaw)
            } else {
                buildBipedSkinnedData(kind, heroRaw, enemyRaw, shovelRaw)
            }
            meshesByKind[kind.ordinal] = SkinnedGlMesh(data)
        }
    }

    fun meshFor(kind: EnemyKind): SkinnedGlMesh =
        meshesByKind[kind.ordinal] ?: error("Missing SkinnedGlMesh for $kind")

    fun dispose() {
        for (i in meshesByKind.indices) {
            meshesByKind[i]?.dispose()
            meshesByKind[i] = null
        }
        GlTextureHelper.deleteTextures(intArrayOf(atlasAlbedoTex, atlasNormalTex, atlasOrmTex))
    }

    private fun buildAndUploadAtlas(
        context: Context,
        heroTex: HeroTextures,
        skinnedLit: SkinnedLitProgram
    ): IntArray {
        val sources = heroTex.buildEnemyAtlasSources(SLOT_SIZE)

        val atlasAlbedo = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)
        val atlasNormal = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)
        val atlasOrm = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)

        val cAlbedo = Canvas(atlasAlbedo)
        val cNormal = Canvas(atlasNormal)
        val cOrm = Canvas(atlasOrm)
        val srcRect = Rect(0, 0, SLOT_SIZE, SLOT_SIZE)

        fun stampSlot(slot: Int, albedoBmp: Bitmap, profile: PbrSurfaceProfile, assetNormalPath: String? = null) {
            val scaledAlbedo = ensureSlotSize(albedoBmp)
            val generated = PbrMapGenerator.generateBitmaps(scaledAlbedo, SLOT_SIZE, profile, wrap = true)
            val normalBmp: Bitmap
            if (assetNormalPath != null) {
                val loadedNorm = AssetLoader.loadBitmap(context, assetNormalPath, opaqueRgb565 = false, sampleSize = 1)
                if (loadedNorm != null) {
                    generated.first.recycle()
                    normalBmp = ensureSlotSize(loadedNorm)
                } else {
                    normalBmp = generated.first
                }
            } else {
                normalBmp = generated.first
            }
            val ormBmp = generated.second

            val col = slot % ATLAS_COLS
            val row = slot / ATLAS_COLS
            val dx = col * SLOT_SIZE
            val dy = row * SLOT_SIZE
            val dstRect = Rect(dx, dy, dx + SLOT_SIZE, dy + SLOT_SIZE)
            cAlbedo.drawBitmap(scaledAlbedo, srcRect, dstRect, null)
            cNormal.drawBitmap(normalBmp, srcRect, dstRect, null)
            cOrm.drawBitmap(ormBmp, srcRect, dstRect, null)

            if (scaledAlbedo !== albedoBmp) scaledAlbedo.recycle()
            albedoBmp.recycle()
            normalBmp.recycle()
            ormBmp.recycle()
        }

        fun loadAssetAlbedo(path: String, fallbackColor: Int, sampleSize: Int = 2): Bitmap {
            val raw = AssetLoader.loadBitmap(context, path, opaqueRgb565 = false, sampleSize = sampleSize)
                ?: GlTextureHelper.createSolidBitmap(SLOT_SIZE, fallbackColor)
            val scaled = ensureSlotSize(raw)
            if (scaled !== raw) raw.recycle()
            return scaled
        }

        stampSlot(SLOT_TROUSERS, sources.trousers, PbrSurfaceProfile.FABRIC)
        stampSlot(SLOT_WOOL_CLOAK, sources.woolCloak, PbrSurfaceProfile.FABRIC)
        stampSlot(SLOT_LEATHER, sources.leather, PbrSurfaceProfile.LEATHER)
        stampSlot(SLOT_CHAINMAIL, sources.chainmail, PbrSurfaceProfile.CHAINMAIL)
        stampSlot(SLOT_GAMBESON, sources.gambeson, PbrSurfaceProfile.GAMBESON)
        stampSlot(SLOT_PLATE_STEEL, sources.plateSteel, PbrSurfaceProfile.PLATE_STEEL)
        stampSlot(SLOT_SKIN, sources.skin, PbrSurfaceProfile.SKIN)
        stampSlot(SLOT_BLADE_STEEL, sources.bladeSteel, PbrSurfaceProfile.BLADE_STEEL)
        stampSlot(SLOT_SHIELD_WOOD, sources.shieldWood, PbrSurfaceProfile.DARK_WOOD)

        stampSlot(
            SLOT_WEATHERED_WOOD,
            loadAssetAlbedo("textures/materials/weathered_wood_albedo.png", Color.rgb(88, 64, 44)),
            PbrSurfaceProfile.DARK_WOOD,
            "textures/materials/weathered_wood_normal.png"
        )
        stampSlot(
            SLOT_HOUND,
            loadAssetAlbedo("objects/enemies/hound_albedo.png", Color.rgb(58, 44, 36), sampleSize = 1),
            PbrSurfaceProfile.FABRIC,
            "objects/enemies/hound_normal.png"
        )
        stampSlot(
            SLOT_GRAVEDIGGER,
            loadAssetAlbedo("objects/enemies/gravedigger_albedo.png", Color.rgb(74, 60, 48), sampleSize = 1),
            PbrSurfaceProfile.FABRIC,
            "objects/enemies/gravedigger_normal.png"
        )
        stampSlot(
            SLOT_ARMORED_GUARD,
            loadAssetAlbedo("objects/enemies/armored_guard_albedo.png", Color.rgb(94, 96, 102), sampleSize = 1),
            PbrSurfaceProfile.PLATE_STEEL,
            "objects/enemies/armored_guard_normal.png"
        )
        stampSlot(
            SLOT_SHOVEL,
            loadAssetAlbedo("objects/enemies/shovel_albedo.png", Color.rgb(120, 114, 108), sampleSize = 1),
            PbrSurfaceProfile.BLADE_STEEL,
            "objects/enemies/shovel_normal.png"
        )
        stampSlot(
            SLOT_WARDEN_PLATE,
            loadAssetAlbedo("textures/characters/warden_plate_albedo.png", Color.rgb(110, 92, 66), sampleSize = 1),
            PbrSurfaceProfile.PLATE_STEEL,
            "textures/characters/warden_plate_normal.png"
        )
        stampSlot(
            SLOT_INQUISITOR_PLATE,
            loadAssetAlbedo("textures/characters/inquisitor_plate_albedo.png", Color.rgb(104, 34, 34), sampleSize = 1),
            PbrSurfaceProfile.PLATE_STEEL,
            "textures/characters/inquisitor_plate_normal.png"
        )
        stampSlot(
            SLOT_LOOTER_GAMBESON,
            loadAssetAlbedo("textures/characters/looter_gambeson_albedo.png", Color.rgb(92, 68, 52), sampleSize = 1),
            PbrSurfaceProfile.GAMBESON,
            "textures/characters/looter_gambeson_normal.png"
        )
        stampSlot(
            SLOT_CROSSBOWMAN_LEATHER,
            loadAssetAlbedo("textures/characters/crossbowman_leather_albedo.png", Color.rgb(54, 72, 48), sampleSize = 1),
            PbrSurfaceProfile.LEATHER,
            "textures/characters/crossbowman_leather_normal.png"
        )
        stampSlot(
            SLOT_ZEALOT_ROBE,
            loadAssetAlbedo("textures/characters/zealot_robe_albedo.png", Color.rgb(96, 28, 28), sampleSize = 1),
            PbrSurfaceProfile.FABRIC,
            "textures/characters/zealot_robe_normal.png"
        )
        stampSlot(
            SLOT_EXECUTIONER_APRON,
            loadAssetAlbedo("textures/characters/executioner_apron_albedo.png", Color.rgb(66, 36, 32), sampleSize = 1),
            PbrSurfaceProfile.LEATHER,
            "textures/characters/executioner_apron_normal.png"
        )

        val albedoId = GlTextureHelper.upload2D(atlasAlbedo, repeat = false, mipmap = true)
        val normalId = GlTextureHelper.upload2D(atlasNormal, repeat = false, mipmap = true)
        val ormId = GlTextureHelper.upload2D(atlasOrm, repeat = false, mipmap = true)
        skinnedLit.registerMaterial(albedoId, normalId, ormId, normalScale = 1.0f)
        return intArrayOf(albedoId, normalId, ormId)
    }

    private fun ensureSlotSize(bmp: Bitmap): Bitmap {
        if (bmp.width == SLOT_SIZE && bmp.height == SLOT_SIZE) return bmp
        return Bitmap.createScaledBitmap(bmp, SLOT_SIZE, SLOT_SIZE, true)
    }

    internal class SkinnedAcc(
        initialFloats: Int = 65536,
        private val atlasCols: Int = ATLAS_COLS,
        atlasWidth: Int = ATLAS_WIDTH,
        atlasHeight: Int = ATLAS_HEIGHT,
        slotSize: Int = SLOT_SIZE
    ) {
        private var buf = FloatArray(initialFloats)
        var size: Int = 0
            private set

        private val slotUvSpanU = slotSize.toFloat() / atlasWidth.toFloat()
        private val slotUvSpanV = slotSize.toFloat() / atlasHeight.toFloat()
        private val insetU = 2f / atlasWidth.toFloat()
        private val insetV = 2f / atlasHeight.toFloat()

        private val tmpPos = FloatArray(3)
        private val tmpNorm = FloatArray(3)

        private fun ensure(extra: Int) {
            if (size + extra <= buf.size) return
            var cap = buf.size
            while (cap < size + extra) cap *= 2
            buf = buf.copyOf(cap)
        }

        fun appendPart(
            raw8: FloatArray,
            localMat: FloatArray,
            sx: Float = 1f,
            sy: Float = 1f,
            sz: Float = 1f,
            bone1: Int,
            bone2: Int = bone1,
            weight: Float = 1f,
            slot: Int,
            r: Float,
            g: Float,
            b: Float,
            weightFn: ((px: Float, py: Float, pz: Float) -> Float)? = null
        ) {
            val vertCount = raw8.size / 8
            if (vertCount == 0) return
            ensure(vertCount * SkinnedGlMesh.FLOATS_PER_VERTEX)

            val col = slot % atlasCols
            val row = slot / atlasCols
            val uBase = col * slotUvSpanU + insetU
            val vBase = row * slotUvSpanV + insetV
            val uvSpanU = slotUvSpanU - insetU * 2f
            val uvSpanV = slotUvSpanV - insetV * 2f
            val b1f = bone1.toFloat()
            val b2f = bone2.toFloat()

            var src = 0
            for (v in 0 until vertCount) {
                val px = raw8[src]
                val py = raw8[src + 1]
                val pz = raw8[src + 2]
                val nx = raw8[src + 3]
                val ny = raw8[src + 4]
                val nz = raw8[src + 5]
                val u = wrap01(raw8[src + 6])
                val tv = wrap01(raw8[src + 7])
                src += 8

                SkinnedBoneMath.transformPoint(localMat, px, py, pz, tmpPos, 0)
                SkinnedBoneMath.transformNormal(localMat, nx, ny, nz, sx, sy, sz, tmpNorm, 0)
                val w = weightFn?.invoke(px, py, pz) ?: weight

                buf[size++] = tmpPos[0]
                buf[size++] = tmpPos[1]
                buf[size++] = tmpPos[2]
                buf[size++] = tmpNorm[0]
                buf[size++] = tmpNorm[1]
                buf[size++] = tmpNorm[2]
                buf[size++] = uBase + u * uvSpanU
                buf[size++] = vBase + tv * uvSpanV
                buf[size++] = r
                buf[size++] = g
                buf[size++] = b
                buf[size++] = b1f
                buf[size++] = b2f
                buf[size++] = w
            }
        }

        fun toArray(): FloatArray = buf.copyOf(size)

        private fun wrap01(t: Float): Float {
            if (t >= 0f && t <= 1f) return t
            val r = t - floor(t)
            return if (r < 0f) r + 1f else r
        }
    }

    private fun buildHoundSkinnedData(enemyRaw: EnemyRawParts): FloatArray {
        val acc = SkinnedAcc(32768)
        val ident = FloatArray(16).also { SkinnedBoneMath.setIdentity(it, 0) }
        val collarMat = FloatArray(16).also {
            SkinnedBoneMath.setIdentity(it, 0)
            SkinnedBoneMath.translate(it, 0, 0f, 0.04f, 0.32f)
            SkinnedBoneMath.rotateX(it, 0, 78f)
        }

        acc.appendPart(enemyRaw.houndBody, ident, bone1 = 0, slot = SLOT_HOUND, r = 0.88f, g = 0.84f, b = 0.80f)
        acc.appendPart(enemyRaw.houndCollar, collarMat, bone1 = 0, slot = SLOT_HOUND, r = 0.34f, g = 0.34f, b = 0.38f)
        acc.appendPart(enemyRaw.houndHead, ident, bone1 = 1, slot = SLOT_HOUND, r = 0.82f, g = 0.78f, b = 0.74f)
        acc.appendPart(enemyRaw.houndTail, ident, bone1 = 2, slot = SLOT_HOUND, r = 0.78f, g = 0.74f, b = 0.70f)
        acc.appendPart(enemyRaw.houndLeg, ident, bone1 = 3, slot = SLOT_HOUND, r = 0.78f, g = 0.74f, b = 0.70f)
        acc.appendPart(enemyRaw.houndLeg, ident, bone1 = 4, slot = SLOT_HOUND, r = 0.78f, g = 0.74f, b = 0.70f)
        acc.appendPart(enemyRaw.houndLeg, ident, bone1 = 5, slot = SLOT_HOUND, r = 0.78f, g = 0.74f, b = 0.70f)
        acc.appendPart(enemyRaw.houndLeg, ident, bone1 = 6, slot = SLOT_HOUND, r = 0.78f, g = 0.74f, b = 0.70f)
        return acc.toArray()
    }

    private fun buildBipedSkinnedData(
        kind: EnemyKind,
        heroRaw: EnemyHeroRawParts,
        enemyRaw: EnemyRawParts,
        shovelRaw: FloatArray
    ): FloatArray {
        val acc = SkinnedAcc(180000)
        val ident = FloatArray(16).also { SkinnedBoneMath.setIdentity(it, 0) }
        val tmpMat = FloatArray(16)

        fun matTRS(
            tx: Float = 0f, ty: Float = 0f, tz: Float = 0f,
            rx: Float = 0f, rz: Float = 0f,
            sx: Float = 1f, sy: Float = 1f, sz: Float = 1f
        ): FloatArray {
            SkinnedBoneMath.setIdentity(tmpMat, 0)
            if (tx != 0f || ty != 0f || tz != 0f) SkinnedBoneMath.translate(tmpMat, 0, tx, ty, tz)
            if (rx != 0f) SkinnedBoneMath.rotateX(tmpMat, 0, rx)
            if (rz != 0f) SkinnedBoneMath.rotateZ(tmpMat, 0, rz)
            if (sx != 1f || sy != 1f || sz != 1f) SkinnedBoneMath.scale(tmpMat, 0, sx, sy, sz)
            return tmpMat
        }

        val skinR = 0.72f
        val skinG = 0.56f
        val skinB = 0.46f

        val torsoSlot: Int
        val tr: Float
        val tg: Float
        val tb: Float
        when (kind) {
            EnemyKind.LOOTER -> { torsoSlot = SLOT_LOOTER_GAMBESON; tr = 0.92f; tg = 0.88f; tb = 0.84f }
            EnemyKind.CROSSBOWMAN -> { torsoSlot = SLOT_CROSSBOWMAN_LEATHER; tr = 0.94f; tg = 0.96f; tb = 0.92f }
            EnemyKind.ZEALOT -> { torsoSlot = SLOT_ZEALOT_ROBE; tr = 0.92f; tg = 0.88f; tb = 0.88f }
            EnemyKind.SPEARMAN -> { torsoSlot = SLOT_CHAINMAIL; tr = 0.62f; tg = 0.64f; tb = 0.68f }
            EnemyKind.EXECUTIONER -> { torsoSlot = SLOT_PLATE_STEEL; tr = 0.30f; tg = 0.26f; tb = 0.28f }
            EnemyKind.BOSS_WARDEN -> { torsoSlot = SLOT_WARDEN_PLATE; tr = 0.96f; tg = 0.94f; tb = 0.90f }
            EnemyKind.BOSS_INQUISITOR -> { torsoSlot = SLOT_INQUISITOR_PLATE; tr = 0.96f; tg = 0.92f; tb = 0.92f }
            EnemyKind.HOUND -> { torsoSlot = SLOT_LEATHER; tr = 0.30f; tg = 0.22f; tb = 0.18f }
            EnemyKind.GRAVEDIGGER -> { torsoSlot = SLOT_GRAVEDIGGER; tr = 0.92f; tg = 0.88f; tb = 0.84f }
            EnemyKind.ARMORED_GUARD -> { torsoSlot = SLOT_ARMORED_GUARD; tr = 0.90f; tg = 0.92f; tb = 0.95f }
            EnemyKind.TRAINING_DUMMY -> { torsoSlot = SLOT_LEATHER; tr = 0.62f; tg = 0.46f; tb = 0.26f }
        }

        val armored = kind.isBoss || kind.isElite
        val legSlot = when (kind) {
            EnemyKind.BOSS_WARDEN -> SLOT_WARDEN_PLATE
            EnemyKind.BOSS_INQUISITOR -> SLOT_INQUISITOR_PLATE
            EnemyKind.ARMORED_GUARD -> SLOT_ARMORED_GUARD
            else -> if (armored) SLOT_PLATE_STEEL else SLOT_TROUSERS
        }
        val lr = if (kind == EnemyKind.BOSS_WARDEN || kind == EnemyKind.BOSS_INQUISITOR) 0.90f else if (kind == EnemyKind.ARMORED_GUARD) 0.86f else if (kind.isBoss) 0.48f else 0.26f
        val lg = if (kind == EnemyKind.BOSS_WARDEN || kind == EnemyKind.BOSS_INQUISITOR) 0.88f else if (kind == EnemyKind.ARMORED_GUARD) 0.88f else if (kind.isBoss) 0.50f else 0.22f
        val lb = if (kind == EnemyKind.BOSS_WARDEN || kind == EnemyKind.BOSS_INQUISITOR) 0.86f else if (kind == EnemyKind.ARMORED_GUARD) 0.92f else if (kind.isBoss) 0.52f else 0.20f

        // Pelvis (Bone 0)
        acc.appendPart(heroRaw.pelvis, ident, bone1 = 0, slot = SLOT_TROUSERS, r = 0.24f, g = 0.21f, b = 0.19f)

        // Waist garment (Bone 0 with dual-bone 0/1 blending at top waist seam)
        val waistWeightFn: (Float, Float, Float) -> Float = { _, py, _ -> if (py >= 0.02f) 0.65f else 1.0f }
        if (kind == EnemyKind.ZEALOT || kind == EnemyKind.BOSS_INQUISITOR) {
            acc.appendPart(enemyRaw.robeSkirt, ident, bone1 = 0, bone2 = 1, slot = SLOT_ZEALOT_ROBE, r = 0.90f, g = 0.85f, b = 0.85f, weightFn = waistWeightFn)
        } else if (kind == EnemyKind.EXECUTIONER) {
            acc.appendPart(enemyRaw.apron, ident, bone1 = 0, bone2 = 1, slot = SLOT_EXECUTIONER_APRON, r = 0.92f, g = 0.88f, b = 0.86f, weightFn = waistWeightFn)
        } else if (kind == EnemyKind.SPEARMAN || kind == EnemyKind.BOSS_WARDEN || kind == EnemyKind.ARMORED_GUARD) {
            acc.appendPart(heroRaw.skirt, ident, bone1 = 0, bone2 = 1, slot = SLOT_CHAINMAIL, r = 0.56f, g = 0.58f, b = 0.62f, weightFn = waistWeightFn)
        } else if (kind == EnemyKind.GRAVEDIGGER) {
            acc.appendPart(enemyRaw.robeSkirt, ident, bone1 = 0, bone2 = 1, slot = SLOT_GRAVEDIGGER, r = 0.86f, g = 0.82f, b = 0.78f, weightFn = waistWeightFn)
        }
        acc.appendPart(heroRaw.belt, matTRS(ty = 0.10f), bone1 = 0, slot = SLOT_LEATHER, r = 0.28f, g = 0.19f, b = 0.13f)

        // Legs (Bones 4..7) or wooden sparring stand (Bone 0)
        if (kind == EnemyKind.TRAINING_DUMMY) {
            acc.appendPart(heroRaw.cylinder, matTRS(ty = -0.45f, sx = 0.16f, sy = 0.90f, sz = 0.16f), sx = 0.16f, sy = 0.90f, sz = 0.16f, bone1 = 0, slot = SLOT_WEATHERED_WOOD, r = 0.46f, g = 0.31f, b = 0.18f)
            acc.appendPart(heroRaw.cube, matTRS(ty = -0.89f, sx = 0.64f, sy = 0.08f, sz = 0.16f), sx = 0.64f, sy = 0.08f, sz = 0.16f, bone1 = 0, slot = SLOT_WEATHERED_WOOD, r = 0.40f, g = 0.27f, b = 0.16f)
            acc.appendPart(heroRaw.cube, matTRS(ty = -0.89f, sx = 0.16f, sy = 0.08f, sz = 0.64f), sx = 0.16f, sy = 0.08f, sz = 0.64f, bone1 = 0, slot = SLOT_WEATHERED_WOOD, r = 0.40f, g = 0.27f, b = 0.16f)
        } else {
            val calfSlot = if (armored) legSlot else SLOT_LEATHER
            val cr = if (armored) lr else 0.28f
            val cg = if (armored) lg else 0.20f
            val cb = if (armored) lb else 0.14f
            // Left leg
            acc.appendPart(heroRaw.thigh, ident, bone1 = 4, slot = legSlot, r = lr, g = lg, b = lb)
            acc.appendPart(heroRaw.calf, ident, bone1 = 5, slot = calfSlot, r = cr, g = cg, b = cb)
            acc.appendPart(heroRaw.boot, matTRS(ty = -0.425f), bone1 = 5, slot = SLOT_LEATHER, r = 0.24f, g = 0.18f, b = 0.14f)
            // Right leg
            acc.appendPart(heroRaw.thigh, ident, bone1 = 6, slot = legSlot, r = lr, g = lg, b = lb)
            acc.appendPart(heroRaw.calf, ident, bone1 = 7, slot = calfSlot, r = cr, g = cg, b = cb)
            acc.appendPart(heroRaw.boot, matTRS(ty = -0.425f), bone1 = 7, slot = SLOT_LEATHER, r = 0.24f, g = 0.18f, b = 0.14f)
        }

        // Torso (Bone 1) + Cuirass + Mantle / Stole + Cape (Bones 15, 3)
        acc.appendPart(heroRaw.torso, ident, bone1 = 1, slot = torsoSlot, r = tr, g = tg, b = tb)
        if (kind == EnemyKind.GRAVEDIGGER) {
            acc.appendPart(enemyRaw.tatteredMantle, ident, bone1 = 1, slot = SLOT_GRAVEDIGGER, r = 0.88f, g = 0.84f, b = 0.80f)
        } else if (kind == EnemyKind.ZEALOT) {
            acc.appendPart(enemyRaw.tatteredMantle, ident, bone1 = 1, slot = SLOT_ZEALOT_ROBE, r = 0.94f, g = 0.90f, b = 0.90f)
        } else if (kind == EnemyKind.BOSS_INQUISITOR) {
            acc.appendPart(enemyRaw.inquisitorStole, ident, bone1 = 1, slot = SLOT_ZEALOT_ROBE, r = 0.96f, g = 0.90f, b = 0.86f)
        }
        if (armored) {
            val cuirassSlot = when (kind) {
                EnemyKind.BOSS_WARDEN -> SLOT_WARDEN_PLATE
                EnemyKind.BOSS_INQUISITOR -> SLOT_INQUISITOR_PLATE
                EnemyKind.ARMORED_GUARD -> SLOT_ARMORED_GUARD
                else -> SLOT_PLATE_STEEL
            }
            val crBoost = if (cuirassSlot == SLOT_PLATE_STEEL) tr * 1.05f else 0.96f
            val cgBoost = if (cuirassSlot == SLOT_PLATE_STEEL) tg * 1.02f else 0.94f
            val cbBoost = if (cuirassSlot == SLOT_PLATE_STEEL) tb * 1.02f else 0.94f
            acc.appendPart(heroRaw.cuirassPlate, ident, bone1 = 1, slot = cuirassSlot, r = crBoost, g = cgBoost, b = cbBoost)
            val capeR = if (kind == EnemyKind.BOSS_WARDEN) 0.26f else 0.46f
            val capeG = if (kind == EnemyKind.BOSS_WARDEN) 0.24f else 0.09f
            val capeB = if (kind == EnemyKind.BOSS_WARDEN) 0.28f else 0.09f
            acc.appendPart(heroRaw.capeTop, ident, bone1 = 15, slot = SLOT_WOOL_CLOAK, r = capeR, g = capeG, b = capeB)
            acc.appendPart(heroRaw.capeLower, ident, bone1 = 3, slot = SLOT_WOOL_CLOAK, r = capeR * 0.88f, g = capeG * 0.88f, b = capeB * 0.88f)
        }

        // Neck (Bone 2 with dual-bone 2/1 blending at base) + Head & Headgear (Bone 2 at T(0, 0.070, 0.006))
        acc.appendPart(heroRaw.neck, ident, bone1 = 2, bone2 = 1, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB) { _, py, _ ->
            if (py <= 0.005f) 0.60f else 1.0f
        }
        val headOffsetY = 0.070f
        val headOffsetZ = 0.006f
        acc.appendPart(heroRaw.head, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
        when (kind) {
            EnemyKind.LOOTER -> {
                acc.appendPart(enemyRaw.looterCap, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_LOOTER_GAMBESON, r = 0.92f, g = 0.88f, b = 0.84f)
                acc.appendPart(heroRaw.browRidge, matTRS(ty = headOffsetY + 0.160f, tz = headOffsetZ + 0.092f, sx = 0.90f, sy = 0.88f, sz = 0.88f), sx = 0.90f, sy = 0.88f, sz = 0.88f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.86f, g = skinG * 0.82f, b = skinB * 0.78f)
                acc.appendPart(heroRaw.nose, matTRS(ty = headOffsetY + 0.114f, tz = headOffsetZ + 0.100f, sx = 0.95f, sy = 1f, sz = 1f), sx = 0.95f, sy = 1f, sz = 1f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.95f, g = skinG * 0.90f, b = skinB * 0.86f)
            }
            EnemyKind.CROSSBOWMAN -> {
                acc.appendPart(heroRaw.hoodCowl, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_CROSSBOWMAN_LEATHER, r = 0.94f, g = 0.96f, b = 0.92f)
                acc.appendPart(heroRaw.browRidge, matTRS(ty = headOffsetY + 0.158f, tz = headOffsetZ + 0.092f, sx = 0.90f, sy = 0.86f, sz = 0.88f), sx = 0.90f, sy = 0.86f, sz = 0.88f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.86f, g = skinG * 0.82f, b = skinB * 0.78f)
                acc.appendPart(heroRaw.nose, matTRS(ty = headOffsetY + 0.114f, tz = headOffsetZ + 0.100f, sx = 0.95f, sy = 1f, sz = 1f), sx = 0.95f, sy = 1f, sz = 1f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.95f, g = skinG * 0.90f, b = skinB * 0.86f)
            }
            EnemyKind.ZEALOT -> {
                acc.appendPart(enemyRaw.hoodPointed, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_ZEALOT_ROBE, r = 0.94f, g = 0.90f, b = 0.90f)
            }
            EnemyKind.SPEARMAN -> {
                acc.appendPart(heroRaw.helmKettle, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_PLATE_STEEL, r = 0.62f, g = 0.64f, b = 0.68f)
                acc.appendPart(heroRaw.browRidge, matTRS(ty = headOffsetY + 0.136f, tz = headOffsetZ + 0.094f, sx = 0.85f, sy = 0.75f, sz = 0.85f), sx = 0.85f, sy = 0.75f, sz = 0.85f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.85f, g = skinG * 0.80f, b = skinB * 0.75f)
                acc.appendPart(heroRaw.nose, matTRS(ty = headOffsetY + 0.108f, tz = headOffsetZ + 0.100f, sx = 0.95f, sy = 0.95f, sz = 0.95f), sx = 0.95f, sy = 0.95f, sz = 0.95f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, b = skinB * 0.84f)
            }
            EnemyKind.EXECUTIONER -> {
                acc.appendPart(enemyRaw.hoodPointed, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_EXECUTIONER_APRON, r = 0.84f, g = 0.80f, b = 0.78f)
                acc.appendPart(
                    heroRaw.cube,
                    matTRS(ty = headOffsetY + 0.132f, tz = headOffsetZ + 0.116f, sx = 0.14f, sy = 0.025f, sz = 0.018f),
                    sx = 0.14f, sy = 0.025f, sz = 0.018f, bone1 = 2, slot = SLOT_PLATE_STEEL, r = 0.06f, g = 0.05f, b = 0.05f
                )
            }
            EnemyKind.BOSS_WARDEN -> {
                acc.appendPart(enemyRaw.crownGreathelm, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_WARDEN_PLATE, r = 0.96f, g = 0.94f, b = 0.90f)
                acc.appendPart(enemyRaw.helmCrest, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_WOOL_CLOAK, r = 0.62f, g = 0.14f, b = 0.14f)
            }
            EnemyKind.BOSS_INQUISITOR -> {
                acc.appendPart(enemyRaw.miterGreathelm, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_INQUISITOR_PLATE, r = 0.96f, g = 0.92f, b = 0.92f)
                acc.appendPart(enemyRaw.miterCrest, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_PLATE_STEEL, r = 0.88f, g = 0.72f, b = 0.34f)
            }
            EnemyKind.HOUND -> Unit
            EnemyKind.GRAVEDIGGER -> {
                acc.appendPart(enemyRaw.gravediggerHat, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_GRAVEDIGGER, r = 0.90f, g = 0.86f, b = 0.82f)
                acc.appendPart(heroRaw.browRidge, matTRS(ty = headOffsetY + 0.156f, tz = headOffsetZ + 0.092f, sx = 0.88f, sy = 0.82f, sz = 0.86f), sx = 0.88f, sy = 0.82f, sz = 0.86f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.85f, g = skinG * 0.80f, b = skinB * 0.75f)
                acc.appendPart(heroRaw.nose, matTRS(ty = headOffsetY + 0.112f, tz = headOffsetZ + 0.100f, sx = 0.95f, sy = 0.95f, sz = 0.95f), sx = 0.95f, sy = 0.95f, sz = 0.95f, bone1 = 2, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, b = skinB * 0.84f)
            }
            EnemyKind.ARMORED_GUARD -> {
                acc.appendPart(enemyRaw.helmArmetVisor, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_ARMORED_GUARD, r = 0.90f, g = 0.92f, b = 0.95f)
                acc.appendPart(enemyRaw.helmCrest, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_WOOL_CLOAK, r = 0.50f, g = 0.14f, b = 0.14f)
            }
            EnemyKind.TRAINING_DUMMY -> {
                acc.appendPart(
                    heroRaw.hairCap,
                    matTRS(ty = headOffsetY - 0.01f, tz = headOffsetZ, sx = 1.12f, sy = 1.14f, sz = 1.12f),
                    sx = 1.12f, sy = 1.14f, sz = 1.12f, bone1 = 2, slot = SLOT_LEATHER, r = 0.62f, g = 0.48f, b = 0.28f
                )
                acc.appendPart(heroRaw.helmKettle, matTRS(ty = headOffsetY, tz = headOffsetZ), bone1 = 2, slot = SLOT_PLATE_STEEL, r = 0.46f, g = 0.48f, b = 0.52f)
            }
        }

        val bracerSlot = if (armored) torsoSlot else SLOT_LEATHER
        val bracerR = if (armored) tr else 0.32f
        val bracerG = if (armored) tg else 0.22f
        val bracerB = if (armored) tb else 0.16f

        fun appendShoulderDecor(shoulderBone: Int, armBone: Int, sign: Float) {
            acc.appendPart(
                heroRaw.deltoidCap,
                matTRS(tx = -sign * 0.01f),
                bone1 = shoulderBone, bone2 = armBone, weight = 0.55f,
                slot = torsoSlot, r = tr, g = tg, b = tb
            )
            if (armored) {
                val pSlot = torsoSlot
                val pr = if (torsoSlot == SLOT_PLATE_STEEL) 0.54f else 0.96f
                val pg = if (torsoSlot == SLOT_PLATE_STEEL) 0.46f else 0.94f
                val pb = if (torsoSlot == SLOT_PLATE_STEEL) 0.42f else 0.92f
                acc.appendPart(
                    heroRaw.pauldron,
                    matTRS(tx = sign * 0.02f, ty = 0.028f, sx = 1.18f, sy = 1.16f, sz = 1.18f),
                    sx = 1.18f, sy = 1.16f, sz = 1.18f, bone1 = shoulderBone, slot = pSlot, r = pr, g = pg, b = pb
                )
            } else if (kind == EnemyKind.SPEARMAN) {
                acc.appendPart(
                    heroRaw.pauldron,
                    matTRS(tx = sign * 0.015f, ty = 0.020f, sx = 0.85f, sy = 0.84f, sz = 0.85f),
                    sx = 0.85f, sy = 0.84f, sz = 0.85f, bone1 = shoulderBone, slot = SLOT_PLATE_STEEL, r = 0.58f, g = 0.60f, b = 0.64f
                )
            }
        }

        // Right arm (Bones 8, 9, 10)
        appendShoulderDecor(shoulderBone = 8, armBone = 9, sign = 1f)
        acc.appendPart(heroRaw.upperArm, ident, bone1 = 9, slot = torsoSlot, r = tr, g = tg, b = tb)
        acc.appendPart(heroRaw.forearm, ident, bone1 = 10, slot = bracerSlot, r = bracerR, g = bracerG, b = bracerB)
        acc.appendPart(heroRaw.gauntlet, matTRS(ty = -0.29f), bone1 = 10, slot = bracerSlot, r = 0.28f, g = 0.24f, b = 0.22f)

        // Right weapon (Bone 11)
        when (kind) {
            EnemyKind.LOOTER -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.24f, rx = 90f, sx = 0.048f, sy = 0.64f, sz = 0.048f), sx = 0.048f, sy = 0.64f, sz = 0.048f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.44f, g = 0.30f, b = 0.18f)
                acc.appendPart(enemyRaw.clubHead, matTRS(tz = 0.42f, rx = 90f), bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.40f, g = 0.27f, b = 0.16f)
            }
            EnemyKind.CROSSBOWMAN -> {
                val stockMat = FloatArray(16).also {
                    SkinnedBoneMath.setIdentity(it, 0)
                    SkinnedBoneMath.rotateZ(it, 0, 90f)
                    SkinnedBoneMath.translate(it, 0, 0f, 0f, 0.14f)
                    SkinnedBoneMath.rotateX(it, 0, 90f)
                    SkinnedBoneMath.scale(it, 0, 0.055f, 0.62f, 0.055f)
                }
                acc.appendPart(heroRaw.cylinder, stockMat, sx = 0.055f, sy = 0.62f, sz = 0.055f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.40f, g = 0.26f, b = 0.16f)
                val prodMat = FloatArray(16).also {
                    SkinnedBoneMath.setIdentity(it, 0)
                    SkinnedBoneMath.rotateZ(it, 0, 90f)
                    SkinnedBoneMath.translate(it, 0, 0f, 0.02f, 0.38f)
                }
                acc.appendPart(enemyRaw.crossbowProd, prodMat, bone1 = 11, slot = SLOT_PLATE_STEEL, r = 0.56f, g = 0.58f, b = 0.62f)
            }
            EnemyKind.ZEALOT -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.30f, rx = 90f, sx = 0.046f, sy = 0.88f, sz = 0.046f), sx = 0.046f, sy = 0.88f, sz = 0.046f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.36f, g = 0.22f, b = 0.14f)
                acc.appendPart(enemyRaw.morningstar, matTRS(tz = 0.78f), bone1 = 11, slot = SLOT_PLATE_STEEL, r = 0.52f, g = 0.48f, b = 0.46f)
            }
            EnemyKind.SPEARMAN -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.46f, rx = 90f, sx = 0.046f, sy = 1.56f, sz = 0.046f), sx = 0.046f, sy = 1.56f, sz = 0.046f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.44f, g = 0.30f, b = 0.18f)
                acc.appendPart(enemyRaw.spearHead, matTRS(tz = 1.24f), bone1 = 11, slot = SLOT_BLADE_STEEL, r = 0.86f, g = 0.88f, b = 0.92f)
            }
            EnemyKind.EXECUTIONER -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.42f, rx = 90f, sx = 0.058f, sy = 1.44f, sz = 0.058f), sx = 0.058f, sy = 1.44f, sz = 0.058f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.32f, g = 0.21f, b = 0.14f)
                acc.appendPart(enemyRaw.executionerAxe, matTRS(tz = 0.96f), bone1 = 11, slot = SLOT_BLADE_STEEL, r = 0.76f, g = 0.74f, b = 0.74f)
            }
            EnemyKind.BOSS_WARDEN -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.44f, rx = 90f, sx = 0.064f, sy = 1.52f, sz = 0.064f), sx = 0.064f, sy = 1.52f, sz = 0.064f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.34f, g = 0.22f, b = 0.14f)
                acc.appendPart(enemyRaw.warhammerHead, matTRS(tz = 1.06f), bone1 = 11, slot = SLOT_PLATE_STEEL, r = 0.78f, g = 0.74f, b = 0.66f)
            }
            EnemyKind.BOSS_INQUISITOR -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.56f, rx = 90f, sx = 0.056f, sy = 1.88f, sz = 0.056f), sx = 0.056f, sy = 1.88f, sz = 0.056f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.28f, g = 0.16f, b = 0.14f)
                acc.appendPart(heroRaw.halberdHead, matTRS(tz = 1.38f), bone1 = 11, slot = SLOT_BLADE_STEEL, r = 0.88f, g = 0.84f, b = 0.82f)
            }
            EnemyKind.HOUND -> Unit
            EnemyKind.GRAVEDIGGER -> {
                val shovelMat = FloatArray(16).also {
                    SkinnedBoneMath.setIdentity(it, 0)
                    SkinnedBoneMath.rotateZ(it, 0, 90f)
                    SkinnedBoneMath.rotateX(it, 0, -90f)
                    SkinnedBoneMath.translate(it, 0, 0f, -0.84f, 0f)
                }
                acc.appendPart(shovelRaw, shovelMat, bone1 = 11, slot = SLOT_SHOVEL, r = 0.96f, g = 0.94f, b = 0.90f)
            }
            EnemyKind.ARMORED_GUARD -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.52f, rx = 90f, sx = 0.056f, sy = 1.76f, sz = 0.056f), sx = 0.056f, sy = 1.76f, sz = 0.056f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.34f, g = 0.22f, b = 0.14f)
                acc.appendPart(heroRaw.halberdHead, matTRS(tz = 1.32f), bone1 = 11, slot = SLOT_BLADE_STEEL, r = 0.86f, g = 0.88f, b = 0.92f)
            }
            EnemyKind.TRAINING_DUMMY -> {
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.38f, rx = 90f, sx = 0.078f, sy = 1.02f, sz = 0.078f), sx = 0.078f, sy = 1.02f, sz = 0.078f, bone1 = 11, slot = SLOT_WEATHERED_WOOD, r = 0.54f, g = 0.38f, b = 0.20f)
                acc.appendPart(heroRaw.cylinder, matTRS(tz = 0.74f, rx = 90f, sx = 0.11f, sy = 0.32f, sz = 0.11f), sx = 0.11f, sy = 0.32f, sz = 0.11f, bone1 = 11, slot = SLOT_LEATHER, r = 0.58f, g = 0.40f, b = 0.22f)
            }
        }

        // Left arm (Bones 12, 13, 14) + Spearman Buckler
        appendShoulderDecor(shoulderBone = 12, armBone = 13, sign = -1f)
        acc.appendPart(heroRaw.upperArm, ident, bone1 = 13, slot = torsoSlot, r = tr, g = tg, b = tb)
        acc.appendPart(heroRaw.forearm, ident, bone1 = 14, slot = bracerSlot, r = bracerR, g = bracerG, b = bracerB)
        acc.appendPart(heroRaw.gauntlet, matTRS(ty = -0.29f), bone1 = 14, slot = bracerSlot, r = 0.28f, g = 0.24f, b = 0.22f)
        if (kind == EnemyKind.SPEARMAN) {
            val bucklerMat = matTRS(tx = -0.07f, ty = -0.21f, tz = 0.04f, rx = 90f)
            acc.appendPart(heroRaw.bucklerBody, bucklerMat, bone1 = 14, slot = SLOT_SHIELD_WOOD, r = 0.42f, g = 0.42f * 0.8f, b = 0.42f * 0.6f)
            acc.appendPart(heroRaw.bucklerTrim, bucklerMat, bone1 = 14, slot = SLOT_PLATE_STEEL, r = 0.70f, g = 0.72f, b = 0.76f)
        }

        return acc.toArray()
    }

    companion object {
        private const val ATLAS_COLS = 4
        private const val ATLAS_ROWS = 5
        private const val ATLAS_WIDTH = 1024
        private const val ATLAS_HEIGHT = 1280
        private const val SLOT_SIZE = 256

        const val SLOT_TROUSERS = 0
        const val SLOT_WOOL_CLOAK = 1
        const val SLOT_LEATHER = 2
        const val SLOT_CHAINMAIL = 3
        const val SLOT_GAMBESON = 4
        const val SLOT_PLATE_STEEL = 5
        const val SLOT_SKIN = 6
        const val SLOT_BLADE_STEEL = 7
        const val SLOT_SHIELD_WOOD = 8
        const val SLOT_WEATHERED_WOOD = 9
        const val SLOT_HOUND = 10
        const val SLOT_GRAVEDIGGER = 11
        const val SLOT_ARMORED_GUARD = 12
        const val SLOT_SHOVEL = 13
        const val SLOT_WARDEN_PLATE = 14
        const val SLOT_INQUISITOR_PLATE = 15
        const val SLOT_LOOTER_GAMBESON = 16
        const val SLOT_CROSSBOWMAN_LEATHER = 17
        const val SLOT_ZEALOT_ROBE = 18
        const val SLOT_EXECUTIONER_APRON = 19
    }
}
