package com.example.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import com.example.game.DungeonSimulation
import com.example.model.ArmorClass
import com.example.model.ArmorSetId
import com.example.model.GearItem
import com.example.model.HeroOrigin
import com.example.model.ItemRarity
import com.example.model.WeaponKind

/**
 * Owns the hero's GPU vertex-skinning resources, reusing [SkinnedLitProgram],
 * [SkinnedShadowProgram], [SkinnedGlMesh], and [EnemySkinnedCache.SkinnedAcc]:
 * 1. A single 4x5 PBR texture atlas (`1024x1280`, 256x256 per slot: albedo + normal + ORM)
 *    containing all 17 [HeroTextures] materials (including disk-baked character PBR sheets).
 * 2. One unified [SkinnedGlMesh] containing every hero body part, armor piece, helm, weapon,
 *    shield, flask, held torch, and cloak transformed into bone-local rest space with dual-bone
 *    blend weights at neck, shoulders, elbows, and knees.
 *
 * The unified VBO is rebuilt **only** when [HeroSkinnedKey] changes (origin, equipped item
 * kind/set/class/rarity, quantized durability wear tier, or `holdingTorch`/`holdingFlask`),
 * disposing the previous mesh immediately.
 */
class HeroSkinnedCache(
    heroTex: HeroTextures,
    skinnedLit: SkinnedLitProgram
) {
    val atlasAlbedoTex: Int
    val atlasNormalTex: Int
    val atlasOrmTex: Int

    private val rawParts: HeroRawParts = HeroMeshSet.buildHeroRawParts()
    private var currentKey: HeroSkinnedKey? = null
    private var currentMesh: SkinnedGlMesh? = null

    init {
        val atlasIds = buildAndUploadAtlas(heroTex, skinnedLit)
        atlasAlbedoTex = atlasIds[0]
        atlasNormalTex = atlasIds[1]
        atlasOrmTex = atlasIds[2]
    }

    /** Returns the cached unified [SkinnedGlMesh], rebuilding only if equipment/wear/held state changed. */
    fun ensureMeshFor(
        sim: DungeonSimulation,
        holdingTorch: Boolean,
        holdingFlask: Boolean
    ): SkinnedGlMesh {
        val key = HeroSkinnedKey.fromEquipment(
            origin = sim.origin,
            weapon = sim.equippedWeapon,
            offhand = sim.equippedOffhand,
            armor = sim.equippedArmor,
            helm = sim.equippedHelm,
            holdingTorch = holdingTorch,
            holdingFlask = holdingFlask
        )
        val cached = currentMesh
        if (cached != null && key == currentKey) return cached

        val data = buildHeroSkinnedData(
            raw = rawParts,
            origin = sim.origin,
            wpnItem = sim.equippedWeapon,
            offhandItem = sim.equippedOffhand,
            armorItem = sim.equippedArmor,
            helmItem = sim.equippedHelm,
            holdingTorch = holdingTorch,
            holdingFlask = holdingFlask
        )
        val nextMesh = SkinnedGlMesh(data)
        cached?.dispose()
        currentMesh = nextMesh
        currentKey = key
        return nextMesh
    }

    fun dispose() {
        currentMesh?.dispose()
        currentMesh = null
        currentKey = null
        GlTextureHelper.deleteTextures(intArrayOf(atlasAlbedoTex, atlasNormalTex, atlasOrmTex))
    }

    private fun buildAndUploadAtlas(
        heroTex: HeroTextures,
        skinnedLit: SkinnedLitProgram
    ): IntArray {
        val sources = heroTex.buildHeroAtlasSources(SLOT_SIZE)

        val atlasAlbedo = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)
        val atlasNormal = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)
        val atlasOrm = Bitmap.createBitmap(ATLAS_WIDTH, ATLAS_HEIGHT, Bitmap.Config.ARGB_8888)

        val cAlbedo = Canvas(atlasAlbedo)
        val cNormal = Canvas(atlasNormal)
        val cOrm = Canvas(atlasOrm)
        val srcRect = Rect(0, 0, SLOT_SIZE, SLOT_SIZE)

        fun stampSlot(
            slot: Int,
            albedoBmp: Bitmap,
            profile: PbrSurfaceProfile,
            assetNormalPath: String? = null
        ) {
            val scaled = if (albedoBmp.width == SLOT_SIZE && albedoBmp.height == SLOT_SIZE) {
                albedoBmp
            } else {
                Bitmap.createScaledBitmap(albedoBmp, SLOT_SIZE, SLOT_SIZE, true)
            }
            val (genNorm, ormBmp) = PbrMapGenerator.generateBitmaps(scaled, SLOT_SIZE, profile, wrap = true)
            val normalBmp = if (assetNormalPath != null) {
                val loadedNorm = heroTex.loadCharacterNormalBitmap(assetNormalPath, SLOT_SIZE)
                if (loadedNorm != null) {
                    genNorm.recycle()
                    loadedNorm
                } else {
                    genNorm
                }
            } else {
                genNorm
            }
            val col = slot % ATLAS_COLS
            val row = slot / ATLAS_COLS
            val dstRect = Rect(col * SLOT_SIZE, row * SLOT_SIZE, (col + 1) * SLOT_SIZE, (row + 1) * SLOT_SIZE)
            cAlbedo.drawBitmap(scaled, srcRect, dstRect, null)
            cNormal.drawBitmap(normalBmp, srcRect, dstRect, null)
            cOrm.drawBitmap(ormBmp, srcRect, dstRect, null)
            if (scaled !== albedoBmp) scaled.recycle()
            albedoBmp.recycle()
            normalBmp.recycle()
            ormBmp.recycle()
        }

        stampSlot(SLOT_PLATE_STEEL, sources.plateSteel, PbrSurfaceProfile.PLATE_STEEL)
        stampSlot(SLOT_CHAINMAIL, sources.chainmail, PbrSurfaceProfile.CHAINMAIL)
        stampSlot(SLOT_SCALE_MAIL, sources.scaleMail, PbrSurfaceProfile.SCALE_MAIL)
        stampSlot(SLOT_GAMBESON, sources.gambeson, PbrSurfaceProfile.GAMBESON)
        stampSlot(SLOT_LEATHER, sources.leather, PbrSurfaceProfile.LEATHER)
        stampSlot(SLOT_LINEN, sources.linen, PbrSurfaceProfile.FABRIC)
        stampSlot(SLOT_WOOL_CLOAK, sources.woolCloak, PbrSurfaceProfile.FABRIC)
        stampSlot(SLOT_TROUSERS, sources.trousers, PbrSurfaceProfile.FABRIC)
        stampSlot(SLOT_SKIN, sources.skin, PbrSurfaceProfile.SKIN)
        stampSlot(SLOT_HAIR, sources.hair, PbrSurfaceProfile.HAIR)
        stampSlot(SLOT_BLADE_STEEL, sources.bladeSteel, PbrSurfaceProfile.BLADE_STEEL)
        stampSlot(SLOT_SHIELD_WOOD, sources.shieldWood, PbrSurfaceProfile.DARK_WOOD)
        stampSlot(SLOT_BRIGANDINE, sources.brigandine, PbrSurfaceProfile.BRIGANDINE, "textures/characters/hero_brigandine_normal.png")
        stampSlot(SLOT_RUSTED_STEEL, sources.rustedSteel, PbrSurfaceProfile.RUSTED_STEEL)
        stampSlot(SLOT_SALLET_STEEL, sources.salletSteel, PbrSurfaceProfile.RUSTED_STEEL)
        stampSlot(SLOT_RUSTED_CHAINMAIL, sources.rustedChainmail, PbrSurfaceProfile.RUSTED_CHAINMAIL)
        stampSlot(SLOT_SCOUT_LEATHER, sources.scoutLeather, PbrSurfaceProfile.LEATHER, "textures/characters/crossbowman_leather_normal.png")

        val albedoId = GlTextureHelper.upload2D(atlasAlbedo, repeat = false, mipmap = true)
        val normalId = GlTextureHelper.upload2D(atlasNormal, repeat = false, mipmap = true)
        val ormId = GlTextureHelper.upload2D(atlasOrm, repeat = false, mipmap = true)
        skinnedLit.registerMaterial(albedoId, normalId, ormId, normalScale = 1.0f)
        return intArrayOf(albedoId, normalId, ormId)
    }

    private fun matTRS(
        tx: Float = 0f, ty: Float = 0f, tz: Float = 0f,
        rx: Float = 0f, ry: Float = 0f, rz: Float = 0f,
        sx: Float = 1f, sy: Float = 1f, sz: Float = 1f
    ): FloatArray {
        val m = FloatArray(16)
        SkinnedBoneMath.setIdentity(m, 0)
        if (tx != 0f || ty != 0f || tz != 0f) SkinnedBoneMath.translate(m, 0, tx, ty, tz)
        if (rx != 0f) SkinnedBoneMath.rotateX(m, 0, rx)
        if (ry != 0f) SkinnedBoneMath.rotateY(m, 0, ry)
        if (rz != 0f) SkinnedBoneMath.rotateZ(m, 0, rz)
        if (sx != 1f || sy != 1f || sz != 1f) SkinnedBoneMath.scale(m, 0, sx, sy, sz)
        return m
    }

    private fun wearTint(item: GearItem?): Float {
        if (item == null || item.maxDurability <= 0) return 1.0f
        val r = item.durabilityRatio
        return if (r >= 0.45f) 1.0f else 0.70f + (r / 0.45f) * 0.30f
    }

    private fun armorPalette(item: GearItem?, wear: Float): FloatArray {
        if (item == null) return floatArrayOf(0.54f, 0.53f, 0.52f)
        val r: Float; val g: Float; val b: Float
        when (item.armorSet) {
            ArmorSetId.EXECUTIONER_PLATE -> { r = 0.42f; g = 0.40f; b = 0.42f }
            ArmorSetId.MERCENARY_SCALE -> { r = 0.78f; g = 0.70f; b = 0.54f }
            ArmorSetId.IRON_VOW_PLATE -> { r = 0.76f; g = 0.78f; b = 0.82f }
            else -> when (item.rarity) {
                ItemRarity.WORN -> { r = 0.60f; g = 0.58f; b = 0.56f }
                ItemRarity.FORGED -> { r = 0.72f; g = 0.74f; b = 0.78f }
                ItemRarity.MASTERWORK -> { r = 0.80f; g = 0.78f; b = 0.74f }
                ItemRarity.RELIC -> { r = 0.52f; g = 0.41f; b = 0.40f }
            }
        }
        return floatArrayOf(r * wear, g * wear, b * wear)
    }

    private fun trimPalette(rarity: ItemRarity): FloatArray = when (rarity) {
        ItemRarity.WORN -> floatArrayOf(0.64f, 0.60f, 0.54f)
        ItemRarity.FORGED -> floatArrayOf(0.80f, 0.76f, 0.68f)
        ItemRarity.MASTERWORK -> floatArrayOf(0.90f, 0.68f, 0.30f)
        ItemRarity.RELIC -> floatArrayOf(0.92f, 0.38f, 0.26f)
    }

    private fun clothPalette(set: ArmorSetId?, origin: HeroOrigin): FloatArray = when (set) {
        ArmorSetId.SCOUT_LEATHER -> floatArrayOf(0.22f, 0.34f, 0.21f)
        ArmorSetId.REAVER_GAMBESON -> floatArrayOf(0.44f, 0.24f, 0.16f)
        ArmorSetId.GARRISON_MAIL -> floatArrayOf(0.56f, 0.18f, 0.15f)
        ArmorSetId.MERCENARY_SCALE -> floatArrayOf(0.46f, 0.36f, 0.22f)
        ArmorSetId.IRON_VOW_PLATE -> floatArrayOf(0.58f, 0.15f, 0.14f)
        ArmorSetId.EXECUTIONER_PLATE -> floatArrayOf(0.24f, 0.14f, 0.14f)
        null -> when (origin) {
            HeroOrigin.MAN_AT_ARMS -> floatArrayOf(0.58f, 0.16f, 0.14f)
            HeroOrigin.EXECUTIONER -> floatArrayOf(0.32f, 0.15f, 0.14f)
            HeroOrigin.RANGER -> floatArrayOf(0.24f, 0.35f, 0.22f)
        }
    }

    private fun buildHeroSkinnedData(
        raw: HeroRawParts,
        origin: HeroOrigin,
        wpnItem: GearItem?,
        offhandItem: GearItem?,
        armorItem: GearItem?,
        helmItem: GearItem?,
        holdingTorch: Boolean,
        holdingFlask: Boolean
    ): FloatArray {
        val acc = EnemySkinnedCache.SkinnedAcc(
            initialFloats = 131072,
            atlasCols = ATLAS_COLS,
            atlasWidth = ATLAS_WIDTH,
            atlasHeight = ATLAS_HEIGHT,
            slotSize = SLOT_SIZE
        )
        val ident = matTRS()
        val b = raw.base
        val gMap = raw.garrison

        val armorClass = armorItem?.armorClass
        val armorSet = armorItem?.armorSet
        val isGarrison = HeroRenderer.usesGarrisonBrigandine(armorItem)
        val armorWear = wearTint(armorItem)
        val helmWear = wearTint(helmItem)
        val wpnWear = wearTint(wpnItem)

        val skinR = 0.84f; val skinG = 0.66f; val skinB = 0.53f
        val hairR = 0.28f; val hairG = 0.20f; val hairB = 0.13f
        val leatherR = 0.36f; val leatherG = 0.25f; val leatherB = 0.17f
        val linenR = 0.86f; val linenG = 0.82f; val linenB = 0.74f
        val trouserR = 0.29f; val trouserG = 0.25f; val trouserB = 0.22f

        val cloth = clothPalette(armorSet, origin)
        val clothR = cloth[0]; val clothG = cloth[1]; val clothB = cloth[2]
        val metal = armorPalette(armorItem, armorWear)
        val metalR = metal[0]; val metalG = metal[1]; val metalB = metal[2]
        val trim = trimPalette(armorItem?.rarity ?: ItemRarity.WORN)
        val trimR = trim[0]; val trimG = trim[1]; val trimB = trim[2]

        val gambR: Float; val gambG: Float; val gambB: Float
        when (armorSet) {
            ArmorSetId.SCOUT_LEATHER -> { gambR = 0.94f * armorWear; gambG = 0.96f * armorWear; gambB = 0.92f * armorWear }
            ArmorSetId.REAVER_GAMBESON -> { gambR = 0.44f * armorWear; gambG = 0.30f * armorWear; gambB = 0.20f * armorWear }
            ArmorSetId.GARRISON_MAIL -> { gambR = 0.42f * armorWear; gambG = 0.28f * armorWear; gambB = 0.21f * armorWear }
            ArmorSetId.MERCENARY_SCALE -> { gambR = 0.38f * armorWear; gambG = 0.32f * armorWear; gambB = 0.24f * armorWear }
            else -> { gambR = 0.32f * armorWear; gambG = 0.25f * armorWear; gambB = 0.20f * armorWear }
        }
        val lightSlot = if (armorSet == ArmorSetId.SCOUT_LEATHER) SLOT_SCOUT_LEATHER else SLOT_GAMBESON
        val medSlot = if (armorSet == ArmorSetId.MERCENARY_SCALE) SLOT_SCALE_MAIL else SLOT_CHAINMAIL

        val garSteelR: Float; val garSteelG: Float; val garSteelB: Float
        val garBrigR: Float; val garBrigG: Float; val garBrigB: Float
        val garMailR: Float; val garMailG: Float; val garMailB: Float
        val garGambR = 0.78f * armorWear; val garGambG = 0.71f * armorWear; val garGambB = 0.58f * armorWear
        val garStrapR = 0.36f * armorWear; val garStrapG = 0.23f * armorWear; val garStrapB = 0.14f * armorWear
        val garBrassR = (0.76f * 0.65f + trimR * 0.35f) * armorWear
        val garBrassG = (0.60f * 0.65f + trimG * 0.35f) * armorWear
        val garBrassB = (0.32f * 0.65f + trimB * 0.35f) * armorWear
        when (armorItem?.rarity) {
            ItemRarity.FORGED -> {
                garSteelR = 0.96f * armorWear; garSteelG = 0.97f * armorWear; garSteelB = 0.98f * armorWear
                garBrigR = 0.98f * armorWear; garBrigG = 0.95f * armorWear; garBrigB = 0.92f * armorWear
                garMailR = 0.92f * armorWear; garMailG = 0.90f * armorWear; garMailB = 0.87f * armorWear
            }
            ItemRarity.MASTERWORK -> {
                garSteelR = 1.00f * armorWear; garSteelG = 0.96f * armorWear; garSteelB = 0.88f * armorWear
                garBrigR = 1.00f * armorWear; garBrigG = 0.94f * armorWear; garBrigB = 0.86f * armorWear
                garMailR = 0.96f * armorWear; garMailG = 0.92f * armorWear; garMailB = 0.86f * armorWear
            }
            ItemRarity.RELIC -> {
                garSteelR = 0.76f * armorWear; garSteelG = 0.65f * armorWear; garSteelB = 0.63f * armorWear
                garBrigR = 0.88f * armorWear; garBrigG = 0.70f * armorWear; garBrigB = 0.66f * armorWear
                garMailR = 0.78f * armorWear; garMailG = 0.70f * armorWear; garMailB = 0.68f * armorWear
            }
            else -> {
                garSteelR = 0.90f * armorWear; garSteelG = 0.88f * armorWear; garSteelB = 0.85f * armorWear
                garBrigR = 0.96f * armorWear; garBrigG = 0.93f * armorWear; garBrigB = 0.90f * armorWear
                garMailR = 0.88f * armorWear; garMailG = 0.85f * armorWear; garMailB = 0.80f * armorWear
            }
        }

        // === PELVIS (Bone 0) ===
        val bp = HeroSkinnedBoneMath.BONE_PELVIS
        when {
            armorClass == null -> {
                acc.appendPart(raw.underwear, ident, bone1 = bp, slot = SLOT_LINEN, r = linenR, g = linenG, b = linenB)
                acc.appendPart(b.belt, matTRS(ty = 0.105f, sx = 0.96f, sy = 0.34f, sz = 0.96f), sx = 0.96f, sy = 0.34f, sz = 0.96f, bone1 = bp, slot = SLOT_LEATHER, r = 0.42f, g = 0.32f, b = 0.22f)
            }
            isGarrison -> {
                acc.appendPart(b.pelvis, ident, bone1 = bp, slot = SLOT_TROUSERS, r = 0.22f * armorWear, g = 0.17f * armorWear, b = 0.13f * armorWear)
                acc.appendPart(gMap.getValue("chainmailSkirt"), ident, bone1 = bp, slot = SLOT_RUSTED_CHAINMAIL, r = garMailR, g = garMailG, b = garMailB)
                acc.appendPart(gMap.getValue("gambesonHipTab"), ident, bone1 = bp, slot = SLOT_GAMBESON, r = garGambR, g = garGambG, b = garGambB)
                acc.appendPart(gMap.getValue("brigandineFauld"), ident, bone1 = bp, slot = SLOT_BRIGANDINE, r = garBrigR, g = garBrigG, b = garBrigB)
                acc.appendPart(gMap.getValue("waistBelt"), ident, bone1 = bp, slot = SLOT_LEATHER, r = garStrapR, g = garStrapG, b = garStrapB)
                acc.appendPart(gMap.getValue("beltStraps"), ident, bone1 = bp, slot = SLOT_LEATHER, r = garStrapR * 1.04f, g = garStrapG * 1.02f, b = garStrapB * 0.98f)
                acc.appendPart(raw.jointCap, matTRS(tx = 0.012f, ty = 0.084f, tz = 0.172f, sx = 0.072f, sy = 0.060f, sz = 0.028f), sx = 0.072f, sy = 0.060f, sz = 0.028f, bone1 = bp, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
            }
            else -> {
                acc.appendPart(b.pelvis, ident, bone1 = bp, slot = SLOT_TROUSERS, r = trouserR, g = trouserG, b = trouserB)
                val skirtSlot = when (armorClass) {
                    ArmorClass.LIGHT -> lightSlot
                    ArmorClass.MEDIUM -> medSlot
                    ArmorClass.HEAVY -> SLOT_PLATE_STEEL
                }
                val sr = when (armorClass) { ArmorClass.LIGHT -> gambR; ArmorClass.MEDIUM -> metalR * 0.88f; ArmorClass.HEAVY -> metalR * 0.92f }
                val sg = when (armorClass) { ArmorClass.LIGHT -> gambG; ArmorClass.MEDIUM -> metalG * 0.88f; ArmorClass.HEAVY -> metalG * 0.92f }
                val sb = when (armorClass) { ArmorClass.LIGHT -> gambB; ArmorClass.MEDIUM -> metalB * 0.90f; ArmorClass.HEAVY -> metalB * 0.92f }
                val skirtSy = if (armorClass == ArmorClass.LIGHT) 0.78f else 1.0f
                acc.appendPart(b.skirt, matTRS(ty = 0.01f, sy = skirtSy), sy = skirtSy, bone1 = bp, slot = skirtSlot, r = sr, g = sg, b = sb)
                acc.appendPart(b.belt, matTRS(ty = 0.105f), bone1 = bp, slot = SLOT_LEATHER, r = leatherR, g = leatherG, b = leatherB)
                acc.appendPart(raw.jointCap, matTRS(ty = 0.105f, tz = 0.156f, sx = 0.095f, sy = 0.082f, sz = 0.042f), sx = 0.095f, sy = 0.082f, sz = 0.042f, bone1 = bp, slot = SLOT_PLATE_STEEL, r = trimR, g = trimG, b = trimB)
            }
        }

        // === SPINE / TORSO (Bone 1) ===
        val bs = HeroSkinnedBoneMath.BONE_SPINE
        when (armorClass) {
            null -> acc.appendPart(b.torso, ident, bone1 = bs, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
            ArmorClass.LIGHT -> {
                acc.appendPart(b.torso, ident, bone1 = bs, slot = lightSlot, r = gambR, g = gambG, b = gambB)
                if (armorSet == ArmorSetId.SCOUT_LEATHER) {
                    for (sign in floatArrayOf(-1f, 1f)) {
                        val bm = matTRS(ty = 0.295f, tz = 0.172f, rz = sign * 38f, sx = 0.040f, sy = 0.42f, sz = 0.022f)
                        acc.appendPart(b.cube, bm, sx = 0.040f, sy = 0.42f, sz = 0.022f, bone1 = bs, slot = SLOT_LEATHER, r = leatherR * 0.86f, g = leatherG * 0.86f, b = leatherB * 0.86f)
                    }
                } else {
                    acc.appendPart(b.cube, matTRS(ty = 0.28f, tz = 0.168f, sx = 0.068f, sy = 0.34f, sz = 0.022f), sx = 0.068f, sy = 0.34f, sz = 0.022f, bone1 = bs, slot = SLOT_LEATHER, r = leatherR * 0.85f, g = leatherG * 0.85f, b = leatherB * 0.85f)
                }
            }
            ArmorClass.MEDIUM -> {
                if (isGarrison) {
                    acc.appendPart(gMap.getValue("brigandineTorso"), ident, bone1 = bs, slot = SLOT_BRIGANDINE, r = garBrigR, g = garBrigG, b = garBrigB)
                    for (sign in floatArrayOf(-1f, 1f)) {
                        val sm = matTRS(tx = sign * 0.156f, ty = 0.498f, tz = 0.012f, rz = -sign * 20f, rx = 10f)
                        val strapM = FloatArray(16)
                        SkinnedBoneMath.copyMatrix(sm, 0, strapM, 0)
                        SkinnedBoneMath.scale(strapM, 0, 0.044f, 0.022f, 0.24f)
                        acc.appendPart(b.cube, strapM, sx = 0.044f, sy = 0.022f, sz = 0.24f, bone1 = bs, slot = SLOT_LEATHER, r = garStrapR, g = garStrapG, b = garStrapB)
                        val buckM = FloatArray(16)
                        SkinnedBoneMath.copyMatrix(sm, 0, buckM, 0)
                        SkinnedBoneMath.translate(buckM, 0, -sign * 0.004f, -0.006f, 0.118f)
                        SkinnedBoneMath.scale(buckM, 0, 0.036f, 0.028f, 0.020f)
                        acc.appendPart(raw.jointCap, buckM, sx = 0.036f, sy = 0.028f, sz = 0.020f, bone1 = bs, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
                    }
                } else {
                    acc.appendPart(b.torso, ident, bone1 = bs, slot = medSlot, r = metalR * 0.92f, g = metalG * 0.92f, b = metalB * 0.94f)
                    acc.appendPart(b.cube, matTRS(ty = 0.26f, tz = 0.180f, sx = 0.098f, sy = 0.30f, sz = 0.020f), sx = 0.098f, sy = 0.30f, sz = 0.020f, bone1 = bs, slot = SLOT_WOOL_CLOAK, r = clothR, g = clothG, b = clothB)
                    acc.appendPart(b.belt, matTRS(ty = 0.495f, sx = 0.68f, sy = 0.70f, sz = 0.68f), sx = 0.68f, sy = 0.70f, sz = 0.68f, bone1 = bs, slot = SLOT_LEATHER, r = leatherR, g = leatherG, b = leatherB)
                }
            }
            ArmorClass.HEAVY -> {
                acc.appendPart(b.torso, ident, bone1 = bs, slot = SLOT_CHAINMAIL, r = 0.66f * armorWear, g = 0.68f * armorWear, b = 0.72f * armorWear)
                acc.appendPart(b.cuirassPlate, ident, bone1 = bs, slot = SLOT_PLATE_STEEL, r = metalR, g = metalG, b = metalB)
                acc.appendPart(b.cube, matTRS(ty = 0.27f, tz = 0.198f, sx = 0.112f, sy = 0.33f, sz = 0.020f), sx = 0.112f, sy = 0.33f, sz = 0.020f, bone1 = bs, slot = SLOT_WOOL_CLOAK, r = clothR, g = clothG, b = clothB)
                acc.appendPart(b.belt, matTRS(ty = 0.500f, sx = 0.70f, sy = 0.82f, sz = 0.70f), sx = 0.70f, sy = 0.82f, sz = 0.70f, bone1 = bs, slot = SLOT_PLATE_STEEL, r = trimR, g = trimG, b = trimB)
            }
        }

        // === CLOAK (Bone 15) ===
        val bc = HeroSkinnedBoneMath.BONE_CAPE
        if (armorClass == ArmorClass.HEAVY) {
            acc.appendPart(b.capeTop, ident, bone1 = bc, slot = SLOT_WOOL_CLOAK, r = clothR, g = clothG, b = clothB)
            acc.appendPart(b.capeLower, matTRS(ty = -0.42f, tz = -0.050f), bone1 = bc, slot = SLOT_WOOL_CLOAK, r = clothR * 0.90f, g = clothG * 0.90f, b = clothB * 0.90f)
        } else if (armorClass == ArmorClass.MEDIUM && !isGarrison) {
            acc.appendPart(b.capeTop, matTRS(sx = 0.84f, sy = 0.80f, sz = 0.84f), sx = 0.84f, sy = 0.80f, sz = 0.84f, bone1 = bc, slot = SLOT_WOOL_CLOAK, r = clothR, g = clothG, b = clothB)
        } else if (armorClass == ArmorClass.LIGHT && armorSet == ArmorSetId.SCOUT_LEATHER) {
            acc.appendPart(b.capeTop, matTRS(sx = 0.86f, sy = 0.88f, sz = 0.86f), sx = 0.86f, sy = 0.88f, sz = 0.86f, bone1 = bc, slot = SLOT_WOOL_CLOAK, r = clothR, g = clothG, b = clothB)
        }

        // === NECK & HEAD / HELM (Bone 2, dual-bone blended neck base) ===
        val bh = HeroSkinnedBoneMath.BONE_HEAD
        if (isGarrison) {
            acc.appendPart(gMap.getValue("neckCollar"), ident, bone1 = bh, bone2 = bs, weightFn = { _, py, _ -> if (py < 0.02f) 0.65f else 1f }, slot = SLOT_GAMBESON, r = garGambR, g = garGambG, b = garGambB)
        } else {
            acc.appendPart(b.neck, ident, bone1 = bh, bone2 = bs, weightFn = { _, py, _ -> if (py < 0.02f) 0.65f else 1f }, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
        }
        val hm = matTRS(ty = 0.070f, tz = 0.006f)
        fun headPart(data: FloatArray, tx: Float = 0f, ty: Float = 0f, tz: Float = 0f, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f, slot: Int, r: Float, g: Float, bCol: Float) {
            val m = FloatArray(16)
            SkinnedBoneMath.copyMatrix(hm, 0, m, 0)
            if (tx != 0f || ty != 0f || tz != 0f) SkinnedBoneMath.translate(m, 0, tx, ty, tz)
            if (sx != 1f || sy != 1f || sz != 1f) SkinnedBoneMath.scale(m, 0, sx, sy, sz)
            acc.appendPart(data, m, sx = sx, sy = sy, sz = sz, bone1 = bh, slot = slot, r = r, g = g, b = bCol)
        }
        if (helmItem == null) {
            headPart(b.head, slot = SLOT_SKIN, r = skinR, g = skinG, bCol = skinB)
            headPart(b.hairCap, slot = SLOT_HAIR, r = hairR, g = hairG, bCol = hairB)
            headPart(b.browRidge, ty = 0.160f, tz = 0.092f, sx = 0.90f, sy = 0.88f, sz = 0.88f, slot = SLOT_SKIN, r = skinR * 0.86f, g = skinG * 0.82f, bCol = skinB * 0.78f)
            headPart(b.nose, ty = 0.114f, tz = 0.100f, sx = 0.95f, sy = 1f, sz = 1f, slot = SLOT_SKIN, r = skinR * 0.95f, g = skinG * 0.90f, bCol = skinB * 0.86f)
            headPart(raw.ear, tx = -0.086f, ty = 0.120f, tz = -0.006f, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, bCol = skinB * 0.84f)
            headPart(raw.ear, tx = 0.086f, ty = 0.120f, tz = -0.006f, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, bCol = skinB * 0.84f)
            headPart(raw.jointCap, tx = -0.034f, ty = 0.144f, tz = 0.096f, sx = 0.024f, sy = 0.014f, sz = 0.014f, slot = SLOT_HAIR, r = 0.16f, g = 0.12f, bCol = 0.10f)
            headPart(raw.jointCap, tx = 0.034f, ty = 0.144f, tz = 0.096f, sx = 0.024f, sy = 0.014f, sz = 0.014f, slot = SLOT_HAIR, r = 0.16f, g = 0.12f, bCol = 0.10f)
        } else {
            val hPal = armorPalette(helmItem, helmWear)
            val hTrim = trimPalette(helmItem.rarity)
            val isGarHelm = HeroRenderer.usesGarrisonBrigandine(helmItem)
            if (isGarHelm) {
                headPart(b.head, ty = 0.005f, sx = 0.90f, sy = 0.88f, sz = 0.90f, slot = SLOT_LEATHER, r = 0.08f, g = 0.07f, bCol = 0.07f)
            } else {
                headPart(b.head, slot = SLOT_SKIN, r = skinR * 0.88f, g = skinG * 0.84f, bCol = skinB * 0.80f)
            }
            when (helmItem.armorClass ?: ArmorClass.MEDIUM) {
                ArmorClass.LIGHT -> {
                    if (helmItem.armorSet == ArmorSetId.SCOUT_LEATHER) {
                        val cr = 0.94f * helmWear
                        val cg = 0.96f * helmWear
                        val cb = 0.92f * helmWear
                        headPart(b.hoodCowl, slot = SLOT_SCOUT_LEATHER, r = cr, g = cg, bCol = cb)
                        headPart(b.browRidge, ty = 0.158f, tz = 0.092f, sx = 0.90f, sy = 0.86f, sz = 0.88f, slot = SLOT_SKIN, r = skinR * 0.86f, g = skinG * 0.82f, bCol = skinB * 0.78f)
                    } else {
                        val cr = clothR * 0.85f
                        val cg = clothG * 0.85f
                        val cb = clothB * 0.85f
                        headPart(b.hairCap, ty = -0.008f, tz = -0.008f, sx = 1.12f, sy = 1.14f, sz = 1.14f, slot = SLOT_LEATHER, r = cr, g = cg, bCol = cb)
                        headPart(b.browRidge, ty = 0.168f, tz = 0.098f, sx = 1.05f, sy = 1f, sz = 1.05f, slot = SLOT_LEATHER, r = cr * 0.82f, g = cg * 0.82f, bCol = cb * 0.82f)
                    }
                    headPart(b.nose, ty = 0.114f, tz = 0.100f, sx = 0.95f, sy = 1f, sz = 1f, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, bCol = skinB * 0.84f)
                    headPart(raw.jointCap, tx = -0.034f, ty = 0.142f, tz = 0.096f, sx = 0.022f, sy = 0.013f, sz = 0.013f, slot = SLOT_HAIR, r = 0.14f, g = 0.11f, bCol = 0.10f)
                    headPart(raw.jointCap, tx = 0.034f, ty = 0.142f, tz = 0.096f, sx = 0.022f, sy = 0.013f, sz = 0.013f, slot = SLOT_HAIR, r = 0.14f, g = 0.11f, bCol = 0.10f)
                }
                ArmorClass.MEDIUM -> {
                    if (isGarHelm) {
                        val sR: Float; val sG: Float; val sB: Float
                        when (helmItem.rarity) {
                            ItemRarity.FORGED -> { sR = 0.96f * helmWear; sG = 0.97f * helmWear; sB = 0.98f * helmWear }
                            ItemRarity.MASTERWORK -> { sR = 1.00f * helmWear; sG = 0.96f * helmWear; sB = 0.88f * helmWear }
                            ItemRarity.RELIC -> { sR = 0.76f * helmWear; sG = 0.65f * helmWear; sB = 0.63f * helmWear }
                            else -> { sR = 0.92f * helmWear; sG = 0.90f * helmWear; sB = 0.87f * helmWear }
                        }
                        headPart(gMap.getValue("helmSallet"), slot = SLOT_SALLET_STEEL, r = sR, g = sG, bCol = sB)
                        headPart(raw.jointCap, tx = -0.118f, ty = 0.146f, tz = 0.012f, sx = 0.022f, sy = 0.022f, sz = 0.022f, slot = SLOT_RUSTED_STEEL, r = sR * 0.92f, g = sG * 0.90f, bCol = sB * 0.88f)
                        headPart(raw.jointCap, tx = 0.118f, ty = 0.146f, tz = 0.012f, sx = 0.022f, sy = 0.022f, sz = 0.022f, slot = SLOT_RUSTED_STEEL, r = sR * 0.92f, g = sG * 0.90f, bCol = sB * 0.88f)
                    } else {
                        headPart(b.helmKettle, slot = SLOT_PLATE_STEEL, r = hPal[0], g = hPal[1], bCol = hPal[2])
                        headPart(b.browRidge, ty = 0.136f, tz = 0.094f, sx = 0.85f, sy = 0.75f, sz = 0.85f, slot = SLOT_SKIN, r = skinR * 0.85f, g = skinG * 0.80f, bCol = skinB * 0.75f)
                        headPart(b.nose, ty = 0.108f, tz = 0.100f, sx = 0.95f, sy = 0.95f, sz = 0.95f, slot = SLOT_SKIN, r = skinR * 0.92f, g = skinG * 0.88f, bCol = skinB * 0.84f)
                    }
                }
                ArmorClass.HEAVY -> {
                    if (helmItem.armorSet == ArmorSetId.EXECUTIONER_PLATE) {
                        headPart(raw.helmExecutioner, slot = SLOT_PLATE_STEEL, r = hPal[0] * 0.78f, g = hPal[1] * 0.76f, bCol = hPal[2] * 0.78f)
                        headPart(b.cube, ty = 0.128f, tz = 0.128f, sx = 0.17f, sy = 0.028f, sz = 0.020f, slot = SLOT_PLATE_STEEL, r = 0.08f, g = 0.07f, bCol = 0.07f)
                    } else {
                        headPart(raw.helmBarbute, slot = SLOT_PLATE_STEEL, r = hPal[0], g = hPal[1], bCol = hPal[2])
                        headPart(b.cube, ty = 0.140f, tz = 0.128f, sx = 0.18f, sy = 0.034f, sz = 0.024f, slot = SLOT_PLATE_STEEL, r = hTrim[0], g = hTrim[1], bCol = hTrim[2])
                        headPart(b.cube, ty = 0.090f, tz = 0.132f, sx = 0.032f, sy = 0.098f, sz = 0.024f, slot = SLOT_PLATE_STEEL, r = hTrim[0], g = hTrim[1], bCol = hTrim[2])
                    }
                }
            }
        }

        // === ARMS (Left: 3/4, Right: 6/7) ===
        fun appendArm(isLeft: Boolean, bUpper: Int, bFore: Int) {
            val sideSign = if (isLeft) -1f else 1f
            val aR = if (isGarrison) garSteelR else metalR
            val aG = if (isGarrison) garSteelG else metalG
            val aB = if (isGarrison) garSteelB else metalB
            val gR = if (isGarrison) garGambR else gambR
            val gG = if (isGarrison) garGambG else gambG
            val gB = if (isGarrison) garGambB else gambB
            val lR = if (isGarrison) garStrapR else leatherR
            val lG = if (isGarrison) garStrapG else leatherG
            val lB = if (isGarrison) garStrapB else leatherB

            // Deltoid cap & pauldron (dual-bone blended with torso for smooth shoulder articulation)
            when (armorClass) {
                null -> acc.appendPart(b.deltoidCap, matTRS(tx = -sideSign * 0.012f, ty = -0.002f), bone1 = bUpper, bone2 = bs, weight = 0.55f, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
                ArmorClass.LIGHT -> acc.appendPart(b.deltoidCap, matTRS(tx = -sideSign * 0.012f, ty = -0.002f, sx = 1.04f, sy = 1.02f, sz = 1.04f), sx = 1.04f, sy = 1.02f, sz = 1.04f, bone1 = bUpper, bone2 = bs, weight = 0.55f, slot = lightSlot, r = if (armorSet == ArmorSetId.SCOUT_LEATHER) gR else gR * 1.06f, g = if (armorSet == ArmorSetId.SCOUT_LEATHER) gG else gG * 1.06f, b = if (armorSet == ArmorSetId.SCOUT_LEATHER) gB else gB * 1.06f)
                ArmorClass.MEDIUM -> {
                    if (isGarrison) {
                        acc.appendPart(b.deltoidCap, matTRS(tx = -sideSign * 0.012f, ty = -0.002f, sx = 1.06f, sy = 1.04f, sz = 1.06f), sx = 1.06f, sy = 1.04f, sz = 1.06f, bone1 = bUpper, bone2 = bs, weight = 0.55f, slot = SLOT_GAMBESON, r = gR, g = gG, b = gB)
                        val pKey = if (isLeft) "pauldronLeft" else "pauldronRight"
                        acc.appendPart(gMap.getValue(pKey), ident, bone1 = bUpper, bone2 = bs, weight = 0.30f, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                    } else {
                        acc.appendPart(b.deltoidCap, matTRS(tx = -sideSign * 0.012f, ty = -0.002f, sx = 1.04f, sy = 1.02f, sz = 1.04f), sx = 1.04f, sy = 1.02f, sz = 1.04f, bone1 = bUpper, bone2 = bs, weight = 0.55f, slot = medSlot, r = aR * 0.88f, g = aG * 0.89f, b = aB * 0.92f)
                        acc.appendPart(b.pauldron, matTRS(tx = sideSign * 0.014f, ty = 0.022f, sx = 0.86f, sy = 0.84f, sz = 0.86f), sx = 0.86f, sy = 0.84f, sz = 0.86f, bone1 = bUpper, bone2 = bs, weight = 0.30f, slot = medSlot, r = aR * 0.90f, g = aG * 0.90f, b = aB * 0.92f)
                    }
                }
                ArmorClass.HEAVY -> {
                    acc.appendPart(b.deltoidCap, matTRS(tx = -sideSign * 0.012f, ty = -0.002f, sx = 1.04f, sy = 1.02f, sz = 1.04f), sx = 1.04f, sy = 1.02f, sz = 1.04f, bone1 = bUpper, bone2 = bs, weight = 0.55f, slot = SLOT_GAMBESON, r = gR * 1.10f, g = gG * 1.10f, b = gB * 1.10f)
                    acc.appendPart(b.pauldron, matTRS(tx = sideSign * 0.018f, ty = 0.026f, sx = 1.12f, sy = 1.12f, sz = 1.12f), sx = 1.12f, sy = 1.12f, sz = 1.12f, bone1 = bUpper, bone2 = bs, weight = 0.30f, slot = SLOT_PLATE_STEEL, r = aR, g = aG, b = aB)
                }
            }

            // Upper arm
            when (armorClass) {
                null -> acc.appendPart(b.upperArm, ident, bone1 = bUpper, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
                ArmorClass.LIGHT -> acc.appendPart(b.upperArm, ident, bone1 = bUpper, slot = lightSlot, r = if (armorSet == ArmorSetId.SCOUT_LEATHER) gR else gR * 1.08f, g = if (armorSet == ArmorSetId.SCOUT_LEATHER) gG else gG * 1.08f, b = if (armorSet == ArmorSetId.SCOUT_LEATHER) gB else gB * 1.08f)
                ArmorClass.MEDIUM -> {
                    if (isGarrison) {
                        acc.appendPart(b.upperArm, ident, bone1 = bUpper, slot = SLOT_RUSTED_CHAINMAIL, r = garMailR, g = garMailG, b = garMailB)
                        acc.appendPart(gMap.getValue("gambesonSleeveCap"), ident, bone1 = bUpper, slot = SLOT_GAMBESON, r = gR, g = gG, b = gB)
                        acc.appendPart(b.belt, matTRS(ty = -0.145f, sx = 0.49f, sy = 0.28f, sz = 0.65f), sx = 0.49f, sy = 0.28f, sz = 0.65f, bone1 = bUpper, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                    } else {
                        acc.appendPart(b.upperArm, ident, bone1 = bUpper, slot = medSlot, r = aR * 0.88f, g = aG * 0.89f, b = aB * 0.92f)
                    }
                }
                ArmorClass.HEAVY -> acc.appendPart(b.upperArm, ident, bone1 = bUpper, slot = SLOT_GAMBESON, r = gR * 1.12f, g = gG * 1.12f, b = gB * 1.12f)
            }

            // Elbow cap / couter (dual-bone blended 0.45 at elbow seam)
            if (armorClass == ArmorClass.HEAVY) {
                acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.008f, tz = -0.028f, sx = 0.118f, sy = 0.110f, sz = 0.110f), sx = 0.118f, sy = 0.110f, sz = 0.110f, bone1 = bFore, bone2 = bUpper, weight = 0.45f, slot = SLOT_PLATE_STEEL, r = aR, g = aG, b = aB)
            } else if (armorClass == ArmorClass.MEDIUM) {
                if (isGarrison) {
                    val cKey = if (isLeft) "couterLeft" else "couterRight"
                    acc.appendPart(gMap.getValue(cKey), ident, bone1 = bFore, bone2 = bUpper, weight = 0.45f, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                    acc.appendPart(b.belt, matTRS(ty = -0.002f, sx = 0.35f, sy = 0.26f, sz = 0.46f), sx = 0.35f, sy = 0.26f, sz = 0.46f, bone1 = bFore, bone2 = bUpper, weight = 0.45f, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                } else {
                    acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.008f, tz = -0.024f, sx = 0.094f, sy = 0.088f, sz = 0.088f), sx = 0.094f, sy = 0.088f, sz = 0.088f, bone1 = bFore, bone2 = bUpper, weight = 0.45f, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                }
            }

            // Forearm
            when (armorClass) {
                null -> acc.appendPart(b.forearm, ident, bone1 = bFore, slot = SLOT_SKIN, r = skinR * 0.97f, g = skinG * 0.97f, b = skinB * 0.97f)
                ArmorClass.LIGHT -> acc.appendPart(b.forearm, ident, bone1 = bFore, slot = SLOT_LEATHER, r = lR * 1.1f, g = lG * 1.1f, b = lB * 1.1f)
                ArmorClass.MEDIUM -> {
                    if (isGarrison) {
                        acc.appendPart(b.forearm, ident, bone1 = bFore, slot = SLOT_RUSTED_CHAINMAIL, r = garMailR, g = garMailG, b = garMailB)
                    } else {
                        acc.appendPart(b.forearm, ident, bone1 = bFore, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                    }
                }
                ArmorClass.HEAVY -> acc.appendPart(b.forearm, ident, bone1 = bFore, slot = SLOT_PLATE_STEEL, r = aR * 0.94f, g = aG * 0.94f, b = aB * 0.94f)
            }

            // Hand / Gauntlet (offset -0.29 in forearm space)
            val handM = matTRS(ty = -0.29f)
            when {
                armorClass == null -> acc.appendPart(raw.hand, handM, bone1 = bFore, slot = SLOT_SKIN, r = skinR * 0.94f, g = skinG * 0.94f, b = skinB * 0.94f)
                armorClass == ArmorClass.HEAVY -> acc.appendPart(b.gauntlet, handM, bone1 = bFore, slot = SLOT_PLATE_STEEL, r = aR * 0.88f, g = aG * 0.88f, b = aB * 0.90f)
                isGarrison -> acc.appendPart(gMap.getValue("gauntlet"), handM, bone1 = bFore, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                else -> acc.appendPart(b.gauntlet, handM, bone1 = bFore, slot = SLOT_LEATHER, r = lR * 1.2f, g = lG * 1.2f, b = lB * 1.2f)
            }
        }
        appendArm(isLeft = true, bUpper = HeroSkinnedBoneMath.BONE_L_UPPER_ARM, bFore = HeroSkinnedBoneMath.BONE_L_FOREARM)
        appendArm(isLeft = false, bUpper = HeroSkinnedBoneMath.BONE_R_UPPER_ARM, bFore = HeroSkinnedBoneMath.BONE_R_FOREARM)

        // === WEAPON (Bone 5) ===
        if (wpnItem != null) {
            val bw = HeroSkinnedBoneMath.BONE_WEAPON
            val wKind = wpnItem.weaponKind ?: WeaponKind.SWORD
            val wt = trimPalette(wpnItem.rarity)
            val wtr = wt[0] * wpnWear; val wtg = wt[1] * wpnWear; val wtb = wt[2] * wpnWear
            val bladeR = 0.90f * wpnWear; val bladeG = 0.92f * wpnWear; val bladeB = 0.95f * wpnWear
            when (wKind) {
                WeaponKind.SWORD -> {
                    acc.appendPart(raw.jointCap, matTRS(tz = -0.23f, sx = 0.086f, sy = 0.044f, sz = 0.086f), sx = 0.086f, sy = 0.044f, sz = 0.086f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(tz = -0.28f, sx = 0.032f, sy = 0.032f, sz = 0.026f), sx = 0.032f, sy = 0.032f, sz = 0.026f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.105f, rx = 90f, sx = 0.040f, sy = 0.21f, sz = 0.044f), sx = 0.040f, sy = 0.21f, sz = 0.044f, bone1 = bw, slot = SLOT_LEATHER, r = 0.36f, g = 0.24f, b = 0.16f)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.105f, rx = 90f, sx = 0.046f, sy = 0.022f, sz = 0.050f), sx = 0.046f, sy = 0.022f, sz = 0.050f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(tz = 0.015f, sx = 0.30f, sy = 0.048f, sz = 0.044f), sx = 0.30f, sy = 0.048f, sz = 0.044f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.jointCap, matTRS(tx = 0.16f, tz = 0.025f, sx = 0.036f, sy = 0.036f, sz = 0.046f), sx = 0.036f, sy = 0.036f, sz = 0.046f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.jointCap, matTRS(tx = -0.16f, tz = 0.025f, sx = 0.036f, sy = 0.036f, sz = 0.046f), sx = 0.036f, sy = 0.036f, sz = 0.046f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(tz = 0.045f, sx = 0.088f, sy = 0.056f, sz = 0.058f), sx = 0.088f, sy = 0.056f, sz = 0.058f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.swordBlade, matTRS(tz = 0.04f), bone1 = bw, slot = SLOT_BLADE_STEEL, r = bladeR, g = bladeG, b = bladeB)
                }
                WeaponKind.AXE -> {
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.36f, rx = 90f, sx = 0.056f, sy = 1.32f, sz = 0.056f), sx = 0.056f, sy = 1.32f, sz = 0.056f, bone1 = bw, slot = SLOT_SHIELD_WOOD, r = 0.48f, g = 0.32f, b = 0.20f)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.29f, rx = 90f, sx = 0.068f, sy = 0.06f, sz = 0.068f), sx = 0.068f, sy = 0.06f, sz = 0.068f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.02f, rx = 90f, sx = 0.064f, sy = 0.20f, sz = 0.064f), sx = 0.064f, sy = 0.20f, sz = 0.064f, bone1 = bw, slot = SLOT_LEATHER, r = 0.32f, g = 0.22f, b = 0.15f)
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.84f, rx = 90f, sx = 0.088f, sy = 0.18f, sz = 0.092f), sx = 0.088f, sy = 0.18f, sz = 0.092f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(ty = 0.032f, tz = 0.65f, sx = 0.032f, sy = 0.016f, sz = 0.30f), sx = 0.032f, sy = 0.016f, sz = 0.30f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(ty = -0.032f, tz = 0.65f, sx = 0.032f, sy = 0.016f, sz = 0.30f), sx = 0.032f, sy = 0.016f, sz = 0.30f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.axeBlade, matTRS(tz = 0.84f), bone1 = bw, slot = SLOT_BLADE_STEEL, r = bladeR * 0.96f, g = bladeG * 0.96f, b = bladeB * 0.98f)
                }
                WeaponKind.MACE -> {
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.28f, rx = 90f, sx = 0.050f, sy = 0.98f, sz = 0.050f), sx = 0.050f, sy = 0.98f, sz = 0.050f, bone1 = bw, slot = SLOT_SHIELD_WOOD, r = 0.40f, g = 0.28f, b = 0.18f)
                    acc.appendPart(raw.jointCap, matTRS(tz = -0.22f, sx = 0.072f, sy = 0.072f, sz = 0.072f), sx = 0.072f, sy = 0.072f, sz = 0.072f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.04f, rx = 90f, sx = 0.058f, sy = 0.24f, sz = 0.058f), sx = 0.058f, sy = 0.24f, sz = 0.058f, bone1 = bw, slot = SLOT_LEATHER, r = 0.32f, g = 0.20f, b = 0.14f)
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.48f, rx = 90f, sx = 0.064f, sy = 0.045f, sz = 0.064f), sx = 0.064f, sy = 0.045f, sz = 0.064f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.63f, rx = 90f, sx = 0.078f, sy = 0.06f, sz = 0.078f), sx = 0.078f, sy = 0.06f, sz = 0.078f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.maceHead, matTRS(tz = 0.78f, rx = 90f), bone1 = bw, slot = SLOT_PLATE_STEEL, r = bladeR * 0.92f, g = bladeG * 0.92f, b = bladeB * 0.95f)
                }
                WeaponKind.SABER -> {
                    acc.appendPart(raw.jointCap, matTRS(tz = -0.20f, sx = 0.064f, sy = 0.056f, sz = 0.064f), sx = 0.064f, sy = 0.056f, sz = 0.064f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.09f, rx = 90f, sx = 0.038f, sy = 0.21f, sz = 0.042f), sx = 0.038f, sy = 0.21f, sz = 0.042f, bone1 = bw, slot = SLOT_LEATHER, r = 0.34f, g = 0.22f, b = 0.15f)
                    acc.appendPart(b.cube, matTRS(tx = 0.062f, tz = -0.03f, sx = 0.14f, sy = 0.036f, sz = 0.17f), sx = 0.14f, sy = 0.036f, sz = 0.17f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(tx = -0.055f, tz = 0.02f, sx = 0.12f, sy = 0.038f, sz = 0.040f), sx = 0.12f, sy = 0.038f, sz = 0.040f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.saberBlade, matTRS(tz = 0.025f), bone1 = bw, slot = SLOT_BLADE_STEEL, r = bladeR, g = bladeG, b = bladeB)
                }
                WeaponKind.HALBERD -> {
                    acc.appendPart(raw.cylinder, matTRS(tz = 0.56f, rx = 90f, sx = 0.054f, sy = 1.78f, sz = 0.054f), sx = 0.054f, sy = 1.78f, sz = 0.054f, bone1 = bw, slot = SLOT_SHIELD_WOOD, r = 0.46f, g = 0.30f, b = 0.18f)
                    acc.appendPart(raw.cylinder, matTRS(tz = -0.32f, rx = 90f, sx = 0.064f, sy = 0.08f, sz = 0.064f), sx = 0.064f, sy = 0.08f, sz = 0.064f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(raw.cylinder, matTRS(tz = 1.32f, rx = 90f, sx = 0.078f, sy = 0.18f, sz = 0.082f), sx = 0.078f, sy = 0.18f, sz = 0.082f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(ty = 0.030f, tz = 1.06f, sx = 0.028f, sy = 0.016f, sz = 0.44f), sx = 0.028f, sy = 0.016f, sz = 0.44f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.cube, matTRS(ty = -0.030f, tz = 1.06f, sx = 0.028f, sy = 0.016f, sz = 0.44f), sx = 0.028f, sy = 0.016f, sz = 0.44f, bone1 = bw, slot = SLOT_PLATE_STEEL, r = wtr, g = wtg, b = wtb)
                    acc.appendPart(b.halberdHead, matTRS(tz = 1.38f), bone1 = bw, slot = SLOT_BLADE_STEEL, r = bladeR * 0.98f, g = bladeG * 0.98f, b = bladeB)
                }
            }
        }

        // === OFFHAND: SHIELD / TORCH (Bone 8) & FLASK (Bone 7) ===
        val bo = HeroSkinnedBoneMath.BONE_OFFHAND
        val offhandIsBuckler = HeroSkinnedBoneMath.isBuckler(offhandItem)
        if (offhandItem != null && !holdingTorch && !(holdingFlask && offhandIsBuckler)) {
            val sSet = offhandItem.armorSet ?: when (offhandItem.armorClass ?: ArmorClass.MEDIUM) {
                ArmorClass.LIGHT -> ArmorSetId.SCOUT_LEATHER
                ArmorClass.MEDIUM -> ArmorSetId.GARRISON_MAIL
                ArmorClass.HEAVY -> ArmorSetId.IRON_VOW_PLATE
            }
            val sWear = wearTint(offhandItem)
            val sPal = armorPalette(offhandItem, sWear)
            val sTr = trimPalette(offhandItem.rarity)
            val str = sTr[0] * sWear; val stg = sTr[1] * sWear; val stb = sTr[2] * sWear
            val bodyData: FloatArray; val trimData: FloatArray; val bodySlot: Int
            val br: Float; val bg: Float; val bb: Float
            val trR: Float; val trG: Float; val trB: Float
            when (sSet) {
                ArmorSetId.SCOUT_LEATHER -> {
                    bodyData = b.bucklerBody; trimData = b.bucklerTrim; bodySlot = SLOT_PLATE_STEEL
                    br = sPal[0] * 0.84f; bg = sPal[1] * 0.82f; bb = sPal[2] * 0.78f
                    trR = str; trG = stg; trB = stb
                }
                ArmorSetId.REAVER_GAMBESON -> {
                    bodyData = raw.targeBody; trimData = raw.targeTrim; bodySlot = SLOT_SHIELD_WOOD
                    br = 0.50f * sWear; bg = 0.34f * sWear; bb = 0.22f * sWear
                    trR = str * 0.90f; trG = stg * 0.88f; trB = stb * 0.84f
                }
                ArmorSetId.GARRISON_MAIL -> {
                    bodyData = raw.kiteBody; trimData = raw.kiteTrim; bodySlot = SLOT_SHIELD_WOOD
                    br = 0.56f * sWear; bg = 0.22f * sWear; bb = 0.18f * sWear
                    trR = str; trG = stg; trB = stb
                }
                ArmorSetId.MERCENARY_SCALE -> {
                    bodyData = raw.roundBody; trimData = raw.roundTrim; bodySlot = SLOT_SHIELD_WOOD
                    br = 0.58f * sWear; bg = 0.44f * sWear; bb = 0.26f * sWear
                    trR = 0.80f * 0.6f + str * 0.4f; trG = 0.66f * 0.6f + stg * 0.4f; trB = 0.38f * 0.6f + stb * 0.4f
                }
                ArmorSetId.IRON_VOW_PLATE -> {
                    bodyData = raw.paviseBody; trimData = raw.paviseTrim; bodySlot = SLOT_PLATE_STEEL
                    br = sPal[0] * 0.78f; bg = sPal[1] * 0.80f; bb = sPal[2] * 0.84f
                    trR = str; trG = stg; trB = stb
                }
                ArmorSetId.EXECUTIONER_PLATE -> {
                    bodyData = raw.ecuBody; trimData = raw.ecuTrim; bodySlot = SLOT_PLATE_STEEL
                    br = 0.34f * sWear; bg = 0.32f * sWear; bb = 0.35f * sWear
                    trR = str; trG = stg; trB = stb
                }
            }
            acc.appendPart(bodyData, ident, bone1 = bo, slot = bodySlot, r = br, g = bg, b = bb)
            acc.appendPart(trimData, ident, bone1 = bo, slot = SLOT_PLATE_STEEL, r = trR, g = trG, b = trB)
        }
        if (holdingFlask) {
            // Right-hand flask matrix relative to right forearm (Bone 7)
            val bf = HeroSkinnedBoneMath.BONE_R_FOREARM
            val fm = matTRS(tx = -0.02f, ty = -0.33f, tz = 0.04f, rx = 90f)
            acc.appendPart(raw.flask, fm, bone1 = bf, slot = SLOT_LEATHER, r = 0.50f, g = 0.30f, b = 0.18f)
            val c1 = FloatArray(16); SkinnedBoneMath.copyMatrix(fm, 0, c1, 0)
            SkinnedBoneMath.translate(c1, 0, 0f, 0.068f, 0f); SkinnedBoneMath.scale(c1, 0, 0.048f, 0.018f, 0.048f)
            acc.appendPart(raw.jointCap, c1, sx = 0.048f, sy = 0.018f, sz = 0.048f, bone1 = bf, slot = SLOT_PLATE_STEEL, r = 0.78f, g = 0.64f, b = 0.34f)
            val c2 = FloatArray(16); SkinnedBoneMath.copyMatrix(fm, 0, c2, 0)
            SkinnedBoneMath.translate(c2, 0, 0f, 0.088f, 0f); SkinnedBoneMath.scale(c2, 0, 0.030f, 0.022f, 0.030f)
            acc.appendPart(raw.jointCap, c2, sx = 0.030f, sy = 0.022f, sz = 0.030f, bone1 = bf, slot = SLOT_LINEN, r = 0.76f, g = 0.60f, b = 0.40f)
        } else if (holdingTorch) {
            acc.appendPart(raw.cylinder, matTRS(ty = 0.16f, sx = 0.055f, sy = 0.52f, sz = 0.055f), sx = 0.055f, sy = 0.52f, sz = 0.055f, bone1 = bo, slot = SLOT_SHIELD_WOOD, r = 0.90f, g = 0.78f, b = 0.66f)
            acc.appendPart(raw.cylinder, matTRS(ty = 0.36f, sx = 0.095f, sy = 0.045f, sz = 0.095f), sx = 0.095f, sy = 0.045f, sz = 0.095f, bone1 = bo, slot = SLOT_RUSTED_STEEL, r = 0.50f, g = 0.46f, b = 0.44f)
            acc.appendPart(raw.cylinder, matTRS(ty = 0.42f, sx = 0.115f, sy = 0.12f, sz = 0.115f), sx = 0.115f, sy = 0.12f, sz = 0.115f, bone1 = bo, slot = SLOT_LINEN, r = 0.24f, g = 0.16f, b = 0.12f)
            acc.appendPart(raw.cylinder, matTRS(ty = 0.47f, sx = 0.092f, sy = 0.045f, sz = 0.092f), sx = 0.092f, sy = 0.045f, sz = 0.092f, bone1 = bo, slot = SLOT_RUSTED_STEEL, r = 0.95f, g = 0.36f, b = 0.08f)
        }

        // === LEGS (Left: 9/10/11, Right: 12/13/14) ===
        fun appendLeg(isLeft: Boolean, bThigh: Int, bCalf: Int, bFoot: Int) {
            val sideSign = if (isLeft) -1f else 1f
            val aR = if (isGarrison) garSteelR else metalR
            val aG = if (isGarrison) garSteelG else metalG
            val aB = if (isGarrison) garSteelB else metalB
            val lR = if (isGarrison) garStrapR else leatherR
            val lG = if (isGarrison) garStrapG else leatherG
            val lB = if (isGarrison) garStrapB else leatherB

            when {
                armorClass == null -> {
                    acc.appendPart(b.thigh, ident, bone1 = bThigh, slot = SLOT_SKIN, r = skinR, g = skinG, b = skinB)
                    acc.appendPart(raw.underwearLeg, ident, bone1 = bThigh, slot = SLOT_LINEN, r = linenR, g = linenG, b = linenB)
                }
                isGarrison -> {
                    acc.appendPart(b.thigh, ident, bone1 = bThigh, slot = SLOT_LEATHER, r = lR * 0.68f, g = lG * 0.64f, b = lB * 0.60f)
                    acc.appendPart(gMap.getValue("cuisse"), ident, bone1 = bThigh, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                    acc.appendPart(b.belt, matTRS(ty = -0.355f, tz = -0.002f, sx = 0.47f, sy = 0.24f, sz = 0.62f), sx = 0.47f, sy = 0.24f, sz = 0.62f, bone1 = bThigh, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                    acc.appendPart(b.belt, matTRS(ty = -0.255f, tz = 0.002f, sx = 0.54f, sy = 0.24f, sz = 0.72f), sx = 0.54f, sy = 0.24f, sz = 0.72f, bone1 = bThigh, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                    acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.096f, ty = -0.355f, tz = -0.012f, sx = 0.024f, sy = 0.026f, sz = 0.028f), sx = 0.024f, sy = 0.026f, sz = 0.028f, bone1 = bThigh, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
                    acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.108f, ty = -0.255f, tz = -0.010f, sx = 0.024f, sy = 0.026f, sz = 0.028f), sx = 0.024f, sy = 0.026f, sz = 0.028f, bone1 = bThigh, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
                }
                else -> {
                    acc.appendPart(b.thigh, ident, bone1 = bThigh, slot = SLOT_TROUSERS, r = trouserR, g = trouserG, b = trouserB)
                    if (armorClass == ArmorClass.HEAVY) {
                        acc.appendPart(raw.jointCap, matTRS(ty = -0.435f, tz = 0.072f, sx = 0.132f, sy = 0.126f, sz = 0.088f), sx = 0.132f, sy = 0.126f, sz = 0.088f, bone1 = bThigh, slot = SLOT_PLATE_STEEL, r = aR, g = aG, b = aB)
                    }
                }
            }

            // Poleyn / knee strap blended 0.45 at knee seam
            if (isGarrison) {
                val pKey = if (isLeft) "poleynLeft" else "poleynRight"
                acc.appendPart(gMap.getValue(pKey), ident, bone1 = bCalf, bone2 = bThigh, weight = 0.45f, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                acc.appendPart(b.belt, matTRS(tz = -0.008f, sx = 0.42f, sy = 0.26f, sz = 0.56f), sx = 0.42f, sy = 0.26f, sz = 0.56f, bone1 = bCalf, bone2 = bThigh, weight = 0.45f, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
            }

            // Calf / greave
            when (armorClass) {
                null -> acc.appendPart(b.calf, ident, bone1 = bCalf, slot = SLOT_SKIN, r = skinR * 0.96f, g = skinG * 0.96f, b = skinB * 0.96f)
                ArmorClass.LIGHT -> acc.appendPart(b.calf, ident, bone1 = bCalf, slot = SLOT_LEATHER, r = lR * 1.1f, g = lG * 1.1f, b = lB * 1.1f)
                ArmorClass.MEDIUM -> {
                    if (isGarrison) {
                        acc.appendPart(b.calf, ident, bone1 = bCalf, slot = SLOT_LEATHER, r = lR * 0.66f, g = lG * 0.62f, b = lB * 0.58f)
                        acc.appendPart(gMap.getValue("greave"), ident, bone1 = bCalf, slot = SLOT_RUSTED_STEEL, r = aR, g = aG, b = aB)
                        acc.appendPart(b.belt, matTRS(ty = -0.145f, tz = -0.010f, sx = 0.44f, sy = 0.22f, sz = 0.64f), sx = 0.44f, sy = 0.22f, sz = 0.64f, bone1 = bCalf, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                        acc.appendPart(b.belt, matTRS(ty = -0.265f, tz = -0.008f, sx = 0.39f, sy = 0.22f, sz = 0.58f), sx = 0.39f, sy = 0.22f, sz = 0.58f, bone1 = bCalf, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                        acc.appendPart(b.belt, matTRS(ty = -0.365f, tz = -0.004f, sx = 0.32f, sy = 0.20f, sz = 0.46f), sx = 0.32f, sy = 0.20f, sz = 0.46f, bone1 = bCalf, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
                        acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.088f, ty = -0.145f, tz = -0.022f, sx = 0.022f, sy = 0.024f, sz = 0.026f), sx = 0.022f, sy = 0.024f, sz = 0.026f, bone1 = bCalf, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
                        acc.appendPart(raw.jointCap, matTRS(tx = sideSign * 0.078f, ty = -0.265f, tz = -0.020f, sx = 0.022f, sy = 0.024f, sz = 0.026f), sx = 0.022f, sy = 0.024f, sz = 0.026f, bone1 = bCalf, slot = SLOT_PLATE_STEEL, r = garBrassR, g = garBrassG, b = garBrassB)
                    } else {
                        acc.appendPart(b.calf, ident, bone1 = bCalf, slot = SLOT_LEATHER, r = lR * 0.95f, g = lG * 0.95f, b = lB * 0.95f)
                    }
                }
                ArmorClass.HEAVY -> acc.appendPart(b.calf, ident, bone1 = bCalf, slot = SLOT_PLATE_STEEL, r = aR, g = aG, b = aB)
            }

            // Foot / Boot / Sabaton
            when {
                armorClass == null -> acc.appendPart(raw.bareFoot, ident, bone1 = bFoot, slot = SLOT_SKIN, r = skinR * 0.93f, g = skinG * 0.91f, b = skinB * 0.89f)
                isGarrison -> acc.appendPart(gMap.getValue("sabaton"), ident, bone1 = bFoot, slot = SLOT_RUSTED_STEEL, r = aR * 0.96f, g = aG * 0.94f, b = aB * 0.91f)
                else -> acc.appendPart(b.boot, ident, bone1 = bFoot, slot = SLOT_LEATHER, r = lR, g = lG, b = lB)
            }
        }
        appendLeg(isLeft = true, bThigh = HeroSkinnedBoneMath.BONE_L_THIGH, bCalf = HeroSkinnedBoneMath.BONE_L_CALF, bFoot = HeroSkinnedBoneMath.BONE_L_FOOT)
        appendLeg(isLeft = false, bThigh = HeroSkinnedBoneMath.BONE_R_THIGH, bCalf = HeroSkinnedBoneMath.BONE_R_CALF, bFoot = HeroSkinnedBoneMath.BONE_R_FOOT)

        return acc.toArray()
    }

    companion object {
        private const val ATLAS_COLS = 4
        private const val ATLAS_WIDTH = 1024
        private const val ATLAS_HEIGHT = 1280
        private const val SLOT_SIZE = 256

        const val SLOT_PLATE_STEEL = 0
        const val SLOT_CHAINMAIL = 1
        const val SLOT_SCALE_MAIL = 2
        const val SLOT_GAMBESON = 3
        const val SLOT_LEATHER = 4
        const val SLOT_LINEN = 5
        const val SLOT_WOOL_CLOAK = 6
        const val SLOT_TROUSERS = 7
        const val SLOT_SKIN = 8
        const val SLOT_HAIR = 9
        const val SLOT_BLADE_STEEL = 10
        const val SLOT_SHIELD_WOOD = 11
        const val SLOT_BRIGANDINE = 12
        const val SLOT_RUSTED_STEEL = 13
        const val SLOT_SALLET_STEEL = 14
        const val SLOT_RUSTED_CHAINMAIL = 15
        const val SLOT_SCOUT_LEATHER = 16
    }
}
