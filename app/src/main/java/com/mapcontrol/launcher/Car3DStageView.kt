package com.mapcontrol.launcher

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.opengl.Matrix as GlMatrix
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.ViewConfiguration
import android.widget.FrameLayout
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.Filament
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.View as FilamentView
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.android.TextureHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.Animator
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Tesla tarzı gerçek zamanlı 3D araç sahnesi (Google Filament + glTF/GLB).
 * - Kapı/kaput/bagaj/sunroof açıldığında kullanıcı kamerası sabit kalır; menteşe ekseninden açılan
 *   kapı üzerinden aracın iç mekanı görünür.
 * - Far, fren (3. spoiler stop dahil), arka sis, geri vites, sinyaller (760 ms ritim) ve boya rengi canlı güncellenir.
 * - Tek parmakla araç etrafında döndürülebilir; kısa dokunuşta araç detay sayfasını açar.
 */
class Car3DStageView(context: Context) : FrameLayout(context) {

    companion object {
        private const val TAG = "Car3DStageView"
        private const val DEFAULT_YAW = 38f
        private const val DEFAULT_PITCH = 11.0f
        private const val DEFAULT_DIST = 6.05f
        /**
         * Jaecoo 7 (jaecoo_j7.glb): eski 3D katmanı ([Car3DLayer]) gibi dar açı (28°) ve uzaktan bakış. Ortak 45° ile yaklaşınca
         * perspektif bozuluyor (burun şişiyor); boy, 6,05/45° görünümünün ~1,76 katı (araçtaki ekran görüntüsünden ölçüldü).
         */
        // Araç boyu buradan ayarlanır (küçük = büyük araç). Uzaklık, dikey payı 0,24 olan kutunun yüksekliğine göredir; ana ekranda
        // görünüm sahneye yayılınca [distScale] ile aynı boy korunur. 6,94 ≈ araçta onaylanan 6,0/0,14 boyu; 6,3 ondan ~%10 büyük.
        private const val JAECOO7_DIST = 6.3f
        private const val JAECOO7_FOV = 28.0
        private const val JAECOO7_PAD_X = 0.22f
        /** Platformun ön kavisi altta kesiliyordu; dikey pay büyük, uzaklık buna göre artırıldı (araç boyu değişmez). */
        private const val JAECOO7_PAD_Y = 0.24f
        private const val VERTICAL_FOV = 45.0
        private val WINDOW_SIDES = arrayOf("FL", "FR", "RL", "RR")
        private val GAZE_TARGET = floatArrayOf(0f, .74f, 0f)
        // A small paint-only lift for the darker in-car display (about 5% in sRGB).
        private const val PAINT_BRIGHTNESS_GAIN = 1.12f

        internal fun isPaintMaterial(name: String): Boolean = ModelPreparation.isPaintMaterial(name)

        init {
            Filament.init()
            Gltfio.init()
        }
    }

    var onAnimatingChanged: ((Boolean) -> Unit)? = null
    internal var onLoadFailed: ((Throwable) -> Unit)? = null
    private var loadFailed = false
    internal var onGlassTap: ((GlassTarget, List<FloatArray>, Float, Float) -> Unit)? = null
    private var glassTapOutlines = emptyMap<String, List<FloatArray>>()
    private var roofTapEntity = 0
    private var rendering = false
    val model: CarModel = CarModel.active
    private val modelAssetPath = when (model) {
        CarModel.JAECOO7 -> JaecooModelAssets.ASSET
        CarModel.TIGGO -> "models/tiggo7_2026_prestige.glb"
        CarModel.TIGGO7_PM -> "models/tiggo_7_pro_max.glb"
        CarModel.OMODA5 -> "models/omoda_5.glb"
        CarModel.TIGGO8_PM -> "models/tiggo_8_pro_max.glb"
        else -> "models/tiggo8_3d.glb"
    }
    private val geo = model.geometry
    private val fovDeg = if (model == CarModel.JAECOO7) JAECOO7_FOV else VERTICAL_FOV

    // Dış 3D tuval çerçevesini simetrik genişletir (+%16 yatay, +%28 dikey); böylece 3D standın alt kavisi ve
    // far hüzmeleri görünüm kenarından kesilmeden şeffaf sahneye tam sığar (FOV orantılı artırıldığı için araç boyutu değişmez).
    private fun baseWidthFor(carW: Int): Int = (carW * (CarAnimSpec.BASE_W + geo.padLeft + geo.padRight) / CarAnimSpec.BASE_W).toInt()
    private fun baseHeightFor(carW: Int): Int = (carW * (CarAnimSpec.BASE_H + geo.padTop + geo.padBottom) / CarAnimSpec.BASE_W).toInt()
    // Jaecoo 7: far/sis hüzmeleri burnun ~1,8 birim ilerisine uzanır ve araç büyük çizilir; yatay pay geniş tutulur. Dikey FOV sabit olduğundan
    // yalnız genişlik artar, araç boyutu değişmez (yalnız kesilme azalır).
    private fun extraPadX(carW: Int): Int = (baseWidthFor(carW) * (if (model == CarModel.JAECOO7) JAECOO7_PAD_X else 0.08f)).toInt()
    private fun extraPadY(carW: Int): Int = (baseHeightFor(carW) * (if (model == CarModel.JAECOO7) JAECOO7_PAD_Y else 0.14f)).toInt()

    fun widthFor(carW: Int): Int = baseWidthFor(carW) + extraPadX(carW) * 2
    fun heightFor(carW: Int): Int = baseHeightFor(carW) + extraPadY(carW) * 2
    fun carLeft(carW: Int): Int = (carW * geo.padLeft / CarAnimSpec.BASE_W).toInt() + extraPadX(carW)
    fun carTop(carW: Int): Int = (carW * geo.padTop / CarAnimSpec.BASE_W).toInt() + extraPadY(carW)

    private val textureView = TextureView(context).apply {
        isOpaque = false
    }

    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var filamentView: FilamentView? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var uiHelper: UiHelper? = null
    private var assetLoader: AssetLoader? = null
    private var resourceLoader: ResourceLoader? = null
    private var materialProvider: MaterialProvider? = null
    private var asset: FilamentAsset? = null
    private var vehicleAnimator: Animator? = null
    private val partAnimations = HashMap<CarPart, Int>()
    private var trunkFollowerAnimations = IntArray(0)
    private var indirectLight: IndirectLight? = null
    private var envCubemap: Texture? = null

    private val sceneLights = IntArray(3)

    // Base local matrices of articulated nodes (captured once on load)
    private val baseMatrices = HashMap<Int, FloatArray>()
    private val partEntities = HashMap<CarPart, Int>()
    private val carParts = CarPart.values()
    private val tmpMat = FloatArray(16)
    private val tmpRot = FloatArray(16)
    private val tmpMul = FloatArray(16)
    private var engineBayEntities: IntArray = IntArray(0)
    private var engineBayVisible = true
    private var deflectorMeshEntities: IntArray = IntArray(0)
    private var deflectorMeshVisible = true
    private var sunroofTiltLegsEntity: Int = 0
    private var tiltLegsEntities: IntArray = IntArray(0)
    private var tiltLegsVisible = true
    private val hiddenSceneEntities = HashSet<Int>()
    private var transformsDirty = true
    private var cameraDirty = true

    // Tam sahne düzeni ([setStageFrame]; yalnız ana ekran Jaecoo 7): görünüm sahne boyunca büyür, araç boyu ve yeri eski kutuyla aynı kalır.
    private var stageRefHeight = 0
    private var stageShiftX = 0f
    private var stageShiftY = 0f
    private var touchBox: android.graphics.Rect? = null
    /** Kamera uzaklığı çarpanı: dikey FOV sabit olduğundan araç boyu görünüm yüksekliğiyle büyür; eski kutu yüksekliğine oranla geri alınır. */
    private val distScale: Float get() = if (stageRefHeight > 0 && height > 0) height.toFloat() / stageRefHeight else 1f

    /**
     * Görünüm sahnenin tamamını kaplarken araç, [refHeight] yüksekliğindeki eski kutudaki boyunda çizilir; görüntü merkezi
     * ([shiftX], [shiftY] px) eski kutunun merkezine kaydırılır. Dokunuş yalnız [touch] (görünüm koordinatı) içinde alınır,
     * dışındaki dokunuşlar alttaki öğelere geçer. Sınırsız kalırsa (0) eski davranış.
     */
    internal fun setStageFrame(refHeight: Int, shiftX: Float, shiftY: Float, touch: android.graphics.Rect?) {
        if (refHeight == stageRefHeight && shiftX == stageShiftX && shiftY == stageShiftY && touch == touchBox) return
        stageRefHeight = refHeight
        stageShiftX = shiftX
        stageShiftY = shiftY
        touchBox = touch
        applyProjection(width, height)
        cameraDirty = true
        requestRender(4)
    }

    private fun applyProjection(w: Int, h: Int) {
        val cam = camera ?: return
        val aspect = if (h > 0) w.toDouble() / h.toDouble() else 1.0
        cam.setProjection(fovDeg, aspect, 0.1, 50.0, Camera.Fov.VERTICAL)
        // NDC'de kaydırma: 1 = görünümün yarısı; y yukarı pozitif.
        cam.setShift(if (w > 0) 2.0 * stageShiftX / w else 0.0, if (h > 0) -2.0 * stageShiftY / h else 0.0)
    }
    private var sunroofEntity: Int = 0
    private var sunroofDeflectorEntity: Int = 0
    private var sunroofDeflectorMeshEntity: Int = 0
    private var sunshadeEntity: Int = 0
    private var sunshadeBarEntity: Int = 0
    private val glassEntities = IntArray(4) // 0=FL, 1=FR, 2=RL, 3=RR
    private val glassFrameEntities = Array(4) { IntArray(32) }
    private val activeGlassFrames = IntArray(4) { -1 }
    private val hasGlassFrames = BooleanArray(4)
    private val glassCurrent = FloatArray(4)
    private val glassTarget = FloatArray(4)
    private var openWindows: Set<BodyPart> = emptySet()

    // Uyarı ve zemin efekt düğümleri
    // Mat_Tire_Tread_N primitives include the full rubber, including sidewalls.
    private val tireTreadMats = Array(4) { ArrayList<MaterialInstance>() }
    private var fuelCapAlertEntities: IntArray = IntArray(0)
    private var fuelCapAlertVisible = true
    private var fuelCapAlertMat: MaterialInstance? = null
    private var poolHeadEntities: IntArray = IntArray(0)
    private var poolHeadVisible = true
    private var poolFogEntities: IntArray = IntArray(0)
    private var poolFogVisible = true

    // Material instances by name (multiple meshes can share the same material name)
    private val paintMats = ArrayList<MaterialInstance>()
    private val jaecooLampSides = arrayOf("L", "R")
    private val jaecooLights = HashMap<String, ArrayList<MaterialInstance>>()
    private val omodaLights = HashMap<String, ArrayList<MaterialInstance>>()
    private val omodaGuideLeft = ArrayList<MaterialInstance>()
    private val omodaGuideRight = ArrayList<MaterialInstance>()
    private val omodaMirrorLeft = ArrayList<MaterialInstance>()
    private val omodaMirrorRight = ArrayList<MaterialInstance>()
    private val frontFogPoolMaterials = ArrayList<MaterialInstance>()
    private val omodaRearSignals = Array(2) { Array(OmodaLighting.REAR_ZONES) { ArrayList<MaterialInstance>() } }
    private val roofPaintMats = ArrayList<MaterialInstance>()
    private val plateMats = ArrayList<MaterialInstance>()
    private var plateTexture: Texture? = null
    @Volatile private var loadedPlateNumber: String? = null
    private val headMats = ArrayList<MaterialInstance>()
    private val proMaxHighBeamMats = ArrayList<MaterialInstance>()
    private val poolHeadMats = ArrayList<MaterialInstance>()
    private val frontFogMats = ArrayList<MaterialInstance>()
    private val baseColorCache = CarMaterialColorCache()
    private val emissiveCache = CarMaterialColorCache()
    private val brakeMats = ArrayList<MaterialInstance>()
    private val highBrakeMats = ArrayList<MaterialInstance>()
    private val rearFogMats = ArrayList<MaterialInstance>()
    private val clearTailStripMats = ArrayList<MaterialInstance>()
    private val turnLeftMats = ArrayList<MaterialInstance>()
    private val turnRightMats = ArrayList<MaterialInstance>()
    private val tiggo7DrlLeft = ArrayList<MaterialInstance>()
    private val tiggo7DrlRight = ArrayList<MaterialInstance>()
    private val tiggo7RearTurnLeft = ArrayList<MaterialInstance>()
    private val tiggo7RearTurnRight = ArrayList<MaterialInstance>()
    private val tiggo7SignalLeft = Array(Tiggo7FrontSignal.SEGMENTS) { ArrayList<MaterialInstance>() }
    private val tiggo7SignalRight = Array(Tiggo7FrontSignal.SEGMENTS) { ArrayList<MaterialInstance>() }
    private val reverseMats = ArrayList<MaterialInstance>()
    // Ön 4 parçalı kayar (sequential) switchback LED kaşlar (0 = iç ızgara -> 3 = dış çamurluk)
    private val frontSeqLeft = Array(4) { ArrayList<MaterialInstance>() }
    private val frontSeqRight = Array(4) { ArrayList<MaterialInstance>() }
    // Arka 6 bölgeli kayar (sequential) yatay sinyal şeritleri (0 = iç bagaj -> 5 = dış çamurluk)
    private val rearSeqLeft = Array(6) { ArrayList<MaterialInstance>() }
    private val rearSeqRight = Array(6) { ArrayList<MaterialInstance>() }

    // Animation state (0..1 open fraction per CarPart)
    private val partCurrent = FloatArray(CarPart.values().size)
    private val partTarget = FloatArray(CarPart.values().size)
    private var openSet: Set<CarPart> = emptySet()
    private var openStateInitialized = false

    // Camera spherical orbit state (strictly user-controlled)
    private var camYaw = DEFAULT_YAW
    private var camPitch = DEFAULT_PITCH
    private var camDist = if (model == CarModel.JAECOO7) JAECOO7_DIST else DEFAULT_DIST

    // Touch orbit tracking
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // Vehicle state
    private var lights = CarLights.OFF
    private var lampMode: CarLampMode = CarLampMode.fromIndex(HomeScreenPrefs.carLampMode(context))
    private var headlampFlashEndMs = 0L
    private val lampState get() = CarLampPolicy.resolve(lampMode, lights)
    private var blinking = false
    private var flashing = false
    private var flashUntilMs = 0L
    private var blinkStartMs = 0L
    private var lastFrameNs = 0L
    private val framePacer = CarFramePacer()
    private var warningOnlyRendering = false
    private var roofShadeCurrent = 0f
    private val shadeMotion = RoofFollower()
    private var previousRoof: RoofState? = null
    private var roofStateInitialized = false
    // Sunroof 2 kademeli mekanizma:
    // - Tek kademe (tilt): roofTiltCurrent 0 -> 1 (ön menteşe sabit, arka kenar +8.8° havalanır)
    // - İki kademeli kayar açılış (slide): Kademe 1 (roofLiftCurrent 0 -> 1 yükselme) -> Kademe 2 (roofSlideCurrent 0 -> glass geriye kayma)
    private var roofTiltCurrent = 0f
    private var roofTiltTarget = 0f
    private var roofLiftCurrent = 0f
    private var roofSlideCurrent = 0f
    private var roofSlideTarget = 0f
    private var roofDeflectorCurrent = 0f
    private var tireAlertWheels: Set<Int> = emptySet()
    private var fuelCapAlertOn = false
    private val batteryServiceMats = mutableListOf<MaterialInstance>()
    private var engineAlertOn = false

    private var active = false
    private var attached = false
    private var wantActive = false
    private var frameScheduled = false
    @Volatile
    private var destroyed = false
    private var currentColor: CarColor = CarColorPrefs.get(context, model)
    private var showHeadBeam: Boolean = HomeScreenPrefs.headlightBeam(context)

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (destroyed || engine == null) return@OnSharedPreferenceChangeListener
        if (CarColorPrefs.affects(model, key)) setColor(CarColorPrefs.get(context, model))
        else if (key == LicensePlate.KEY) updateLicensePlate()
        else if (key == HomeScreenPrefs.KEY_HEADLIGHT_BEAM) {
            showHeadBeam = HomeScreenPrefs.headlightBeam(context)
            applyLightsStatic()
            requestRender(3)
        } else if (key == HomeScreenPrefs.KEY_CAR_LAMP_MODE) {
            lampMode = CarLampMode.fromIndex(HomeScreenPrefs.carLampMode(context))
            blinking = lampState.allowBlink && (lights.left || lights.right)
            if (!lampState.allowBlink) flashing = false
            applyLightsStatic()
            requestRender(3)
        }
    }


    /** Render on demand; warning-only pulses run at 15 FPS, interactions at 30 FPS. */
    private fun requestRender(frames: Int = 3) {
        framePacer.requestFrames(frames)
        warningOnlyRendering = false
        if (active && !destroyed && !frameScheduled) {
            frameScheduled = true
            setRendering(true)
            lastFrameNs = 0L
            framePacer.reset()
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameScheduled = false
            if (!active || destroyed) { setRendering(false); return }
            // Skip both scene updates and GPU submission on intermediate display refreshes.
            val keepGoing = if (framePacer.shouldRender(frameTimeNanos, warningOnlyRendering)) renderFrame(frameTimeNanos) else true
            if (keepGoing && active && !destroyed && !frameScheduled) {
                frameScheduled = true
                Choreographer.getInstance().postFrameCallback(this)
            } else setRendering(false)
        }
    }

    init {
        addView(textureView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        try {
            initFilament()
        } catch (error: Exception) {
            reportLoadFailure(error)
        } catch (error: LinkageError) {
            reportLoadFailure(error)
        }
    }

    private fun setRendering(on: Boolean) {
        if (rendering == on) return
        rendering = on
        onAnimatingChanged?.invoke(on)
    }

    private fun reportLoadFailure(error: Throwable) {
        post {
            if (!destroyed && !loadFailed) {
                loadFailed = true
                android.util.Log.e("Car3DStageView", "3D vehicle load failed; using raster fallback", error)
                onLoadFailed?.invoke(error)
            }
        }
    }

    private fun initFilament() {
        val eng = Engine.create()
        engine = eng
        renderer = eng.createRenderer().apply {
            clearOptions = Renderer.ClearOptions().apply {
                clear = true
                clearColor = floatArrayOf(0f, 0f, 0f, 0f)
            }
        }
        scene = eng.createScene()
        camera = eng.createCamera(eng.entityManager.create())
        filamentView = eng.createView().apply {
            this.scene = this@Car3DStageView.scene
            this.camera = this@Car3DStageView.camera
            blendMode = FilamentView.BlendMode.TRANSLUCENT
            isPostProcessingEnabled = true
            antiAliasing = FilamentView.AntiAliasing.NONE
            multiSampleAntiAliasingOptions = FilamentView.MultiSampleAntiAliasingOptions().apply {
                enabled = true
                sampleCount = 2
            }
            // Çok hafif ve sıkı HDR eşikli Bloom: ışık sadece far/stop/sinyal gövdesi içinde canlı parlar, dışa taşmaz
            bloomOptions = FilamentView.BloomOptions().apply {
                enabled = true
                strength = 0.095f
                resolution = 360
                threshold = true
                highlight = 100f
            }
            dynamicResolutionOptions = FilamentView.DynamicResolutionOptions().apply {
                enabled = false
            }
        }

        // Parlak Showroom Stüdyo Softbox Reflection Cubemap (eski parlaklığın çok az altı — sahne canlı, boya patlamaz)
        envCubemap = createStudioReflectionCubemap(eng)
        val nightStudio = LauncherTheme.night
        val shBands = floatArrayOf(
            0.78f, 0.78f, 0.78f,   // L00 (canlı aydınlık showroom ortamı)
            0.32f, 0.32f, 0.32f,   // L1-1 (yumuşatılmış tavan softbox)
            0.10f, 0.10f, 0.10f,   // L10
            0.09f, 0.09f, 0.09f,   // L11
            0.04f, 0.04f, 0.04f,   // L2-2
            0.03f, 0.03f, 0.03f,   // L2-1
            0.17f, 0.17f, 0.17f,   // L20
            0.03f, 0.03f, 0.03f,   // L21
            0.05f, 0.05f, 0.05f    // L22
        )
        indirectLight = IndirectLight.Builder()
            .reflections(envCubemap!!)
            .irradiance(3, shBands.map { it * (if (nightStudio) 0.60f else 0.46f) }.toFloatArray())
            .intensity(if (nightStudio) 36_000f else 34_000f)
            .build(eng)
        scene?.indirectLight = indirectLight

        // Eski parlaklığın çok az altında dengeli showroom ışıkları (sahne kararmadan canlı kalır)
        addDirectionalLight(eng, scene!!, 0, floatArrayOf(-0.42f, -0.78f, -0.45f), if (nightStudio) 90_000f else 82_000f, 1.0f, 1.0f, 1.0f)
        addDirectionalLight(eng, scene!!, 1, floatArrayOf(0.65f, -0.35f, 0.65f), if (nightStudio) 45_000f else 36_000f, 1.0f, 1.0f, 1.0f)
        addDirectionalLight(eng, scene!!, 2, floatArrayOf(-0.20f, -0.35f, -0.75f), if (nightStudio) 85_000f else 66_000f, 1.0f, 1.0f, 1.0f)

        materialProvider = UbershaderProvider(eng)
        assetLoader = AssetLoader(eng, materialProvider!!, EntityManager.get())
        resourceLoader = ResourceLoader(eng)

        post { if (!destroyed) loadCarGlbAsync() }

        uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK).apply {
            isOpaque = false
            renderCallback = object : UiHelper.RendererCallback {
                override fun onNativeWindowChanged(surface: Surface) {
                    if (destroyed) return
                    val e = engine ?: return
                    swapChain?.let { e.destroySwapChain(it) }
                    swapChain = e.createSwapChain(surface)
                    requestRender(4)
                }

                override fun onDetachedFromSurface() {
                    val e = engine ?: return
                    swapChain?.let {
                        e.destroySwapChain(it)
                        e.flushAndWait()
                        swapChain = null
                    }
                }

                override fun onResized(width: Int, height: Int) {
                    if (destroyed) return
                    val v = filamentView ?: return
                    v.viewport = Viewport(0, 0, width, height)
                    applyProjection(width, height)
                    cameraDirty = true
                    requestRender(4)
                }
            }
            attachTo(textureView)
        }
    }

    /**
     * 6 yüzlü ve 6 mipmap seviyeli prosedürel Showroom Stüdyo Softbox Cubemap'i üretir.
     * Filament PBR'da metalik boya, krom çıta, ayna, jant ve camların Sketchfab gibi parlak
     * yansıma vermesi için gereklidir.
     */
    private fun createStudioReflectionCubemap(eng: Engine): Texture {
        val levels = 6
        val baseSize = 64
        val tex = Texture.Builder()
            .width(baseSize)
            .height(baseSize)
            .levels(levels)
            .sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .format(Texture.InternalFormat.RGBA8)
            .build(eng)

        for (level in 0 until levels) {
            val size = (baseSize shr level).coerceAtLeast(1)
            val faceBytes = size * size * 4
            val buf = ByteBuffer.allocateDirect(faceBytes * 6)
            val offsets = IntArray(6) { it * faceBytes }
            val blur = level.toFloat() / (levels - 1).toFloat()

            for (face in 0 until 6) {
                for (y in 0 until size) {
                    val v = if (size > 1) (y.toFloat() / (size - 1)) * 2f - 1f else 0f
                    for (x in 0 until size) {
                        val u = if (size > 1) (x.toFloat() / (size - 1)) * 2f - 1f else 0f
                        // Studio dome brightness by face (+X=0, -X=1, +Y=2 top, -Y=3 bottom, +Z=4, -Z=5)
                        // Eski parlaklığın çok az altı: sahne canlı ve net, tavan yansıması aşırı patlamaz
                        val strip = kotlin.math.exp((-Math.pow(((abs(u) - 0.43f) / (0.16f + blur * 0.18f)).toDouble(), 2.0))).toFloat()
                        // Both UI themes use dark studio reflections to preserve paint colors.
                        val lum = when (face) {
                            2 -> 0.085f + 0.80f * strip
                            3 -> 0.025f + 0.025f * blur
                            else -> 0.085f + 0.86f * strip * ((1f - v) * 0.5f).coerceIn(0.15f, 1f)
                        }
                        val c = (lum.coerceIn(0f, 1f) * 255f).toInt().toByte()
                        buf.put(c)
                        buf.put(c)
                        buf.put(c)
                        buf.put(255.toByte())
                    }
                }
            }
            buf.flip()
            val pbd = Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE)
            tex.setImage(eng, level, pbd, offsets)
        }
        return tex
    }

    private fun addDirectionalLight(
        eng: Engine,
        scn: Scene,
        idx: Int,
        dir: FloatArray,
        lux: Float,
        r: Float,
        g: Float,
        b: Float
    ) {
        val e = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(r, g, b)
            .intensity(lux)
            .direction(dir[0], dir[1], dir[2])
            .castShadows(idx == 0)
            .build(eng, e)
        scn.addEntity(e)
        sceneLights[idx] = e
    }

    private fun loadCarGlbAsync() {
        Thread({
            val prepared = try {
                val plateNumber = LicensePlate.currentNumber(context)
                loadedPlateNumber = plateNumber
                val plateBitmap = LicensePlate.bitmap(context, plateNumber, model)
                val bytes = try {
                    val source = context.assets.open(modelAssetPath).use { it.readBytes() }
                    if (model == CarModel.JAECOO7) glassTapOutlines = CarTapProjection.tapOutlines(source)
                    ModelPreparation.prepare(source, plateBitmap)
                } finally {
                    plateBitmap.recycle()
                }
                ByteBuffer.allocateDirect(bytes.size).apply {
                    put(bytes)
                    rewind()
                }
            } catch (error: Exception) {
                reportLoadFailure(error)
                return@Thread
            } catch (error: OutOfMemoryError) {
                reportLoadFailure(error)
                return@Thread
            }
            if (!destroyed) {
                post {
                    if (!destroyed) {
                        try {
                            attachLoadedGlb(prepared)
                        } catch (error: Exception) {
                            reportLoadFailure(error)
                        } catch (error: OutOfMemoryError) {
                            reportLoadFailure(error)
                        }
                    }
                }
            }
        }, "Car3DGlbLoader").start()
    }

    private fun attachLoadedGlb(buf: ByteBuffer) {
        val loader = assetLoader ?: return
        val resLoader = resourceLoader ?: return
        val eng = engine ?: return
        val scn = scene ?: return
        if (destroyed || asset != null) return

        val loaded = checkNotNull(loader.createAsset(buf)) { "Filament rejected the vehicle GLB" }
        // Assign immediately so fallback also releases partially loaded resources.
        asset = loaded
        resLoader.loadResources(loaded)
        if (model.usesTiggo7Rig || model == CarModel.TIGGO8_PM || model == CarModel.OMODA5 || model == CarModel.JAECOO7) {
            vehicleAnimator = loaded.instance.animator.also { animator ->
                val clips = when {
                    model == CarModel.OMODA5 -> mapOf("hood_open" to CarPart.HOOD, "trunk_open" to CarPart.TRUNK)
                    model.usesTiggo7Rig || model == CarModel.JAECOO7 -> mapOf(
                        "front_left_door_open" to CarPart.DOOR_FL,
                        "front_right_door_open" to CarPart.DOOR_FR,
                        "rear_left_door_open" to CarPart.DOOR_RL,
                        "rear_right_door_open" to CarPart.DOOR_RR,
                        "trunk_open" to CarPart.TRUNK,
                    )
                    else -> mapOf("Trunk|Take 001|BaseLayer" to CarPart.TRUNK)
                }
                val followers = ArrayList<Int>()
                for (i in 0 until animator.animationCount) {
                    clips[animator.getAnimationName(i)]?.let { partAnimations[it] = i }
                    if (model == CarModel.TIGGO8_PM && (animator.getAnimationName(i).startsWith("gg|") ||
                        animator.getAnimationName(i).startsWith("60_"))) followers.add(i)
                }
                trunkFollowerAnimations = followers.toIntArray()
            }
        }
        loaded.releaseSourceData()
        scn.addEntities(loaded.entities)
        android.util.Log.i(TAG, "Loaded $modelAssetPath (${loaded.entities.size} entities)")

        // Capture articulated node base transforms
        val tm = eng.transformManager
        fun bindPart(part: CarPart, nodeName: String) {
            val e = loaded.getFirstEntityByName(nodeName)
            if (e != 0) {
                partEntities[part] = e
                val inst = tm.getInstance(e)
                if (inst != 0) {
                    baseMatrices[e] = tm.getTransform(inst, FloatArray(16))
                }
            }
        }
        bindPart(CarPart.DOOR_FL, "Door_FL_Pivot")
        bindPart(CarPart.DOOR_FR, "Door_FR_Pivot")
        bindPart(CarPart.DOOR_RL, "Door_RL_Pivot")
        bindPart(CarPart.DOOR_RR, "Door_RR_Pivot")
        if (model.supportsHoodAnimation) bindPart(CarPart.HOOD, "Hood_Pivot")
        bindPart(CarPart.TRUNK, "Trunk_Pivot")

        // Collect all renderable meshes under Tiggo7_EngineBay so they can be removed from the Scene while the hood is closed.
        val rmCheck = eng.renderableManager
        fun collectSubtreeRenderables(rootEntity: Int): IntArray {
            if (rootEntity == 0) return IntArray(0)
            val list = ArrayList<Int>()
            for (entity in loaded.entities) {
                if (rmCheck.getInstance(entity) == 0) continue
                var cur = entity
                while (cur != 0) {
                    if (cur == rootEntity) {
                        list.add(entity)
                        break
                    }
                    val tInst = tm.getInstance(cur)
                    cur = if (tInst != 0) tm.getParent(tInst) else 0
                }
            }
            return list.toIntArray()
        }
        val engineBayRoot = loaded.getFirstEntityByName(if (model == CarModel.OMODA5) "Omoda_EngineBay" else "Tiggo7_EngineBay")
        if (engineBayRoot != 0) {
            engineBayEntities = collectSubtreeRenderables(engineBayRoot)
            engineBayVisible = true
            syncEngineBayVisibility(scn)
            android.util.Log.i("Car3DStageView", "Engine bay culling bound (${engineBayEntities.size} renderables)")
        } else if (model == CarModel.TIGGO8) {
            // Tiggo 8 GLB has no engine-bay root; its parts are named EngineBay_* (+ hood felt).
            engineBayEntities = loaded.entities.filter { entity ->
                if (rmCheck.getInstance(entity) == 0) return@filter false
                val name = loaded.getName(entity) ?: return@filter false
                name.startsWith("EngineBay_") || name == "Hood_AcousticFelt"
            }.toIntArray()
            engineBayVisible = true
            syncEngineBayVisibility(scn)
        }

        sunroofEntity = loaded.getFirstEntityByName("Sunroof_Glass")
        if (model == CarModel.JAECOO7) roofTapEntity = loaded.getFirstEntityByName("Sunroof_Glass_Sliding_Panorama_12")
        if (sunroofEntity != 0) {
            val inst = tm.getInstance(sunroofEntity)
            if (inst != 0) baseMatrices[sunroofEntity] = tm.getTransform(inst, FloatArray(16))
        }
        sunroofDeflectorEntity = loaded.getFirstEntityByName("Sunroof_Deflector")
        if (sunroofDeflectorEntity != 0) {
            val inst = tm.getInstance(sunroofDeflectorEntity)
            if (inst != 0) baseMatrices[sunroofDeflectorEntity] = tm.getTransform(inst, FloatArray(16))
        }
        sunroofDeflectorMeshEntity = loaded.getFirstEntityByName("Sunroof_Deflector_Mesh")
        if (sunroofDeflectorMeshEntity != 0) {
            val inst = tm.getInstance(sunroofDeflectorMeshEntity)
            if (inst != 0) {
                val base = tm.getTransform(inst, FloatArray(16))
                if (model.usesTiggo7Rig) {
                    val ly = sqrt(base[4] * base[4] + base[5] * base[5] + base[6] * base[6])
                    if (ly > 0f) for (i in 4..6) base[i] /= ly
                    val lz = sqrt(base[8] * base[8] + base[9] * base[9] + base[10] * base[10])
                    if (lz > 0f) for (i in 8..10) base[i] /= lz
                }
                baseMatrices[sunroofDeflectorMeshEntity] = base
            }
            deflectorMeshEntities = collectSubtreeRenderables(sunroofDeflectorMeshEntity)
            deflectorMeshVisible = true
            syncDeflectorMeshVisibility(scn, smoothStep01(roofDeflectorCurrent) > 0.015f)
        }
        sunroofTiltLegsEntity = loaded.getFirstEntityByName("Sunroof_Tilt_Legs")
        if (sunroofTiltLegsEntity != 0) {
            val inst = tm.getInstance(sunroofTiltLegsEntity)
            if (inst != 0) {
                val base = tm.getTransform(inst, FloatArray(16))
                if (model.usesTiggo7Rig) {
                    val lz = sqrt(base[8] * base[8] + base[9] * base[9] + base[10] * base[10])
                    if (lz > 0f) for (i in 8..10) base[i] /= lz
                }
                baseMatrices[sunroofTiltLegsEntity] = base
            }
            tiltLegsEntities = collectSubtreeRenderables(sunroofTiltLegsEntity)
            tiltLegsVisible = true
            syncTiltLegsVisibility(scn, roofTiltCurrent > 0.015f || roofLiftCurrent > 0.015f)
        }
        sunshadeEntity = loaded.getFirstEntityByName("Sunshade_Panel")
        if (sunshadeEntity != 0) {
            val inst = tm.getInstance(sunshadeEntity)
            if (inst != 0) {
                val base = tm.getTransform(inst, FloatArray(16))
                if (model.usesTiggo7Rig) {
                    // The standalone GLB parks the blind open. Vehicle state uses its full-length basis.
                    val length = sqrt(base[4] * base[4] + base[5] * base[5] + base[6] * base[6])
                    if (length > 0f) for (i in 4..6) base[i] /= length
                }
                baseMatrices[sunshadeEntity] = base
            }
        }
        sunshadeBarEntity = loaded.getFirstEntityByName("Sunshade_Bar")
        if (sunshadeBarEntity != 0) {
            val inst = tm.getInstance(sunshadeBarEntity)
            if (inst != 0) baseMatrices[sunshadeBarEntity] = tm.getTransform(inst, FloatArray(16))
        }

        for (i in WINDOW_SIDES.indices) {
            val side = WINDOW_SIDES[i]
            val selected = (glassCurrent[i] * 32f).toInt().coerceIn(0, 32)
            var foundFrames = false
            for (frame in 0 until 32) {
                val e = loaded.getFirstEntityByName("Glass_${side}_Frame_${frame.toString().padStart(2, '0')}")
                glassFrameEntities[i][frame] = e
                if (e != 0) {
                    foundFrames = true
                    val inst = tm.getInstance(e)
                    setNodeVisible(e, frame == selected)
                    if (inst != 0) {
                        val base = tm.getTransform(inst, FloatArray(16))
                        if (model == CarModel.OMODA5 && frame > 0) {
                            // Alternate panes are hidden by zero scale for standalone GLB viewing.
                            // Filament keeps only the selected renderable in the scene.
                            GlMatrix.setIdentityM(base, 0)
                            tm.setTransform(inst, base)
                        }
                        baseMatrices[e] = base
                    }
                }
            }
            hasGlassFrames[i] = foundFrames
            activeGlassFrames[i] = selected
            val e = loaded.getFirstEntityByName("Glass_$side")
            glassEntities[i] = e
            if (e != 0) {
                val inst = tm.getInstance(e)
                if (inst != 0) baseMatrices[e] = tm.getTransform(inst, FloatArray(16))
            }
        }

        fuelCapAlertEntities = collectSubtreeRenderables(loaded.getFirstEntityByName("Alert_FuelCap"))
        fuelCapAlertVisible = true
        poolHeadEntities = collectSubtreeRenderables(loaded.getFirstEntityByName("Pool_HeadBeam"))
        poolHeadVisible = true
        poolFogEntities = collectSubtreeRenderables(loaded.getFirstEntityByName("Pool_FogBeam"))
        poolFogVisible = true
        // Remove permanently unused GLB effect/warning meshes from the Scene so they never pay draw-call overhead.
        for (unused in arrayOf("Alert_Tire_0", "Alert_Tire_1", "Alert_Tire_2", "Alert_Tire_3", "WasherLowWarning", "Alert_Hood", "Pool_Brake", "Pool_Reverse")) {
            val e = loaded.getFirstEntityByName(unused)
            if (e != 0) {
                val sub = collectSubtreeRenderables(e)
                if (sub.isNotEmpty()) scn.removeEntities(sub)
                else scn.removeEntity(e)
            }
        }
        transformsDirty = true

        // Bind named materials for dynamic paint color & emissive lights
        val rm = eng.renderableManager
        for (entity in loaded.entities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val count = rm.getPrimitiveCount(rInst)
            for (p in 0 until count) {
                val mi = rm.getMaterialInstanceAt(rInst, p)
                val name = mi.name
                when {
                    model == CarModel.JAECOO7 && name == "Mat_J7_Roof_Paint" -> roofPaintMats.add(mi)
                    model == CarModel.JAECOO7 && name.startsWith("Mat_J7_") ->
                        jaecooLights.getOrPut(name.removePrefix("Mat_J7_")) { ArrayList() }.add(mi)
                    isPaintMaterial(name) -> {
                        if (model.usesTiggo7Rig && name == "Mat_Body_Paint.001") roofPaintMats.add(mi)
                        else paintMats.add(mi)
                    }
                    name == "Mat_Omoda_FrontGuide_L" -> omodaGuideLeft.add(mi)
                    name == "Mat_Omoda_FrontGuide_R" -> omodaGuideRight.add(mi)
                    name == "Mat_Omoda_MirrorTurn_L" -> omodaMirrorLeft.add(mi)
                    name == "Mat_Omoda_MirrorTurn_R" -> omodaMirrorRight.add(mi)
                    name == "Mat_Pool_FogBeam" && (model == CarModel.OMODA5 || model == CarModel.JAECOO7) -> frontFogPoolMaterials.add(mi)
                    name.startsWith("Mat_Omoda_RearTurn_") -> {
                        val zone = name.last().digitToInt()
                        val side = if (name.endsWith("_L_$zone")) 0 else 1
                        omodaRearSignals[side][zone].add(mi)
                    }
                    model == CarModel.OMODA5 && name.startsWith("Mat_Omoda_") && mi.material.hasParameter("emissiveFactor") ->
                        omodaLights.getOrPut(name.removePrefix("Mat_Omoda_")) { ArrayList() }.add(mi)
                    name == "NumberPlate" -> plateMats.add(mi)
                    name == "Mat_Light_Head" || name == "Mat_Light_Head_Beam" -> headMats.add(mi)
                    name == "Mat_T7PM_HighBeam" -> proMaxHighBeamMats.add(mi)
                    name == "Mat_Pool_HeadBeam" -> poolHeadMats.add(mi)
                    name == "Mat_T7_Fog_Projector" && model == CarModel.TIGGO7_PM -> tiggo7DrlLeft.add(mi)
                    name == "Mat_T7_Fog_Projector" || name == "Mat_T7_Fog_Reflector" -> frontFogMats.add(mi)
                    name == "Mat_Light_TailBar" || name == "Mat_Light_TailSegments" -> brakeMats.add(mi)
                    name == "Mat_Light_HighBrake" -> highBrakeMats.add(mi)
                    name == "Mat_T7_Rear_Fog" -> rearFogMats.add(mi)
                    name == "Mat_T7_Tail_ClearStrip" -> clearTailStripMats.add(mi)
                    name == "Mat_Light_Turn_L" -> turnLeftMats.add(mi)
                    name == "Mat_Light_Turn_R" -> turnRightMats.add(mi)
                    name == "Mat_T7_DRL_L" -> tiggo7DrlLeft.add(mi)
                    name == "Mat_T7_DRL_R" -> tiggo7DrlRight.add(mi)
                    name == "Mat_T7_Rear_Turn_L" -> tiggo7RearTurnLeft.add(mi)
                    name == "Mat_T7_Rear_Turn_R" -> tiggo7RearTurnRight.add(mi)
                    name.startsWith("Mat_T7_Turn_L_") -> {
                        name.removePrefix("Mat_T7_Turn_L_").toIntOrNull()?.let { i ->
                            if (i in tiggo7SignalLeft.indices) tiggo7SignalLeft[i].add(mi)
                        }
                    }
                    name.startsWith("Mat_T7_Turn_R_") -> {
                        name.removePrefix("Mat_T7_Turn_R_").toIntOrNull()?.let { i ->
                            if (i in tiggo7SignalRight.indices) tiggo7SignalRight[i].add(mi)
                        }
                    }
                    name == "Mat_T7_Reverse" -> reverseMats.add(mi)
                    name == "Mat_Alert_FuelCap" -> fuelCapAlertMat = mi
                    name == "Battery molded graphite" -> batteryServiceMats.add(mi)
                    name.startsWith("Mat_Tire_Tread_") -> {
                        val idx = name.removePrefix("Mat_Tire_Tread_").toIntOrNull()
                        if (idx != null && idx in tireTreadMats.indices) tireTreadMats[idx].add(mi)
                    }
                    name.startsWith("Mat_Light_DRL_Turn_L_") -> {
                        val idx = name.removePrefix("Mat_Light_DRL_Turn_L_").toIntOrNull()
                        if (idx != null && idx in frontSeqLeft.indices) frontSeqLeft[idx].add(mi)
                    }
                    name.startsWith("Mat_Light_DRL_Turn_R_") -> {
                        val idx = name.removePrefix("Mat_Light_DRL_Turn_R_").toIntOrNull()
                        if (idx != null && idx in frontSeqRight.indices) frontSeqRight[idx].add(mi)
                    }
                    name.startsWith("Mat_Light_Rear_Turn_L_") -> {
                        val idx = name.removePrefix("Mat_Light_Rear_Turn_L_").toIntOrNull()
                        if (idx != null && idx in rearSeqLeft.indices) rearSeqLeft[idx].add(mi)
                    }
                    name.startsWith("Mat_Light_Rear_Turn_R_") -> {
                        val idx = name.removePrefix("Mat_Light_Rear_Turn_R_").toIntOrNull()
                        if (idx != null && idx in rearSeqRight.indices) rearSeqRight[idx].add(mi)
                    }
                }
            }
        }
        applyPaintColor(currentColor)
        updateLicensePlate()


        applyLightsStatic()
        applyAlertsVisuals()
        requestRender(6)
    }

    /** Bir kare çizer; animasyon/sinyal/dönüş devam ediyorsa true döner, sahne tamamen durgunsa false dönüp GPU'yu uyutur. */
    private fun renderFrame(frameTimeNanos: Long): Boolean {
        val eng = engine ?: return false
        val rnd = renderer ?: return false
        val chain = swapChain ?: return false
        val view = filamentView ?: return false
        val cam = camera ?: return false

        val dtSec = if (lastFrameNs == 0L) 0.016f else ((frameTimeNanos - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = frameTimeNanos

        // Keep camera angle fixed at the user's chosen orientation; only update Filament camera when dragged or resized.
        val nowMs = SystemClock.uptimeMillis()
        if (dragging || cameraDirty) {
            updateCameraLookAt(cam)
            cameraDirty = false
        }

        // Batch all transform mutations in one Filament transaction to coalesce scene-graph hierarchy updates.
        val tm = eng.transformManager
        val forceTransforms = transformsDirty
        transformsDirty = false
        tm.openLocalTransformTransaction()
        try {
            // Smooth door / hood / trunk hinge animation
            var partsMoving = false
            for (i in carParts.indices) {
                val p = carParts[i]
                val cur = partCurrent[i]
                val tgt = partTarget[i]
                val next = if (abs(tgt - cur) < 0.002f) tgt else {
                    partsMoving = true
                    cur + (tgt - cur) * (dtSec * 3.4f).coerceIn(0f, 1f)
                }
                val changed = next != cur
                partCurrent[i] = next
                if (!changed && !forceTransforms) continue
                val clip = partAnimations[p]
                if (clip != null) {
                    vehicleAnimator?.let { animator ->
                        // Scrub the exported opening clip in either direction; trunk struts follow the lid.
                        val duration = animator.getAnimationDuration(clip)
                        // gltfio loops at exactly the duration; keep the open pose just before that boundary.
                        animator.applyAnimation(clip, (duration * next).coerceAtMost((duration - 0.0001f).coerceAtLeast(0f)))
                        if (p == CarPart.TRUNK) for (follower in trunkFollowerAnimations) {
                            val followerDuration = animator.getAnimationDuration(follower)
                            animator.applyAnimation(follower, (followerDuration * next)
                                .coerceAtMost((followerDuration - 0.0001f).coerceAtLeast(0f)))
                        }
                    }
                    continue
                }
                val e = partEntities[p] ?: continue
                val base = baseMatrices[e] ?: continue
                val inst = tm.getInstance(e)
                if (inst == 0) continue

                System.arraycopy(base, 0, tmpMat, 0, 16)
                when (p) {
                    CarPart.DOOR_FL, CarPart.DOOR_RL -> rotateMatrixY(tmpMat, -62f * next)
                    CarPart.DOOR_FR, CarPart.DOOR_RR -> rotateMatrixY(tmpMat, 62f * next)
                    CarPart.HOOD -> when (model) {
                        CarModel.TIGGO, CarModel.TIGGO7_PM -> rotateMatrixX(tmpMat, -64f * next)
                        CarModel.TIGGO8_PM -> rotateMatrixZ(tmpMat, 62f * next)
                        else -> rotateMatrixZ(tmpMat, 42f * next)
                    }
                    CarPart.TRUNK -> rotateMatrixZ(tmpMat, -64f * next)
                }
                tm.setTransform(inst, tmpMat)
            }
            scene?.let { syncEngineBayVisibility(it) }

            // Smooth 4 side window roll-down / roll-up animation
            var windowsMoving = false
            for (i in glassEntities.indices) {
                val cur = glassCurrent[i]
                val tgt = glassTarget[i]
                val next = if (abs(tgt - cur) < 0.002f) tgt else {
                    windowsMoving = true
                    cur + (tgt - cur) * (dtSec * 3.2f).coerceIn(0f, 1f)
                }
                val changed = next != cur
                glassCurrent[i] = next
                if (!changed && !forceTransforms) continue
                if (hasGlassFrames[i]) {
                    val selected = (next * 32f).toInt().coerceIn(0, 32)
                    if (selected != activeGlassFrames[i]) {
                        val previous = activeGlassFrames[i]
                        if (previous in 0 until 32) setNodeVisible(glassFrameEntities[i][previous], false)
                        if (selected in 0 until 32) setNodeVisible(glassFrameEntities[i][selected], true)
                        activeGlassFrames[i] = selected
                    }
                    continue
                }
                val e = glassEntities[i]
                if (e != 0) {
                    val base = baseMatrices[e]
                    val inst = tm.getInstance(e)
                    if (base != null && inst != 0) {
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        // Camlar ~18.5° içeri eğimli (tumblehome) olduğu için sadece dikey inerse
                        // iç kapı döşemesini (door_Map_0) deler; ray açısını takip ederek kapı boşluğuna iner.
                        // glTF Y-up ekseninde: sol kapılar (0=FL, 2=RL) dışa doğru -Z, sağ kapılar (1=FR, 3=RR) +Z.
                        if (model.usesTiggo7Rig) {
                            // The original Tiggo 7 rig uses centimetres, +Z down and +X to the driver's side.
                            // Follow the glass tumblehome angle cleanly inside the hollow door cavity without piercing either panel.
                            val side = if (i == 0 || i == 2) 1f else -1f
                            tmpMat[14] += 42f * next
                            tmpMat[12] += side * 4.5f * next
                        } else if (model == CarModel.JAECOO7) {
                            val outward = if (i == 0 || i == 2) -1f else 1f
                            tmpMat[13] -= 0.430f * next
                            tmpMat[14] += outward * 0.104f * next
                            setNodeVisible(e, next < .985f)
                        } else {
                            val outDirZ = if (i == 0 || i == 2) -1f else 1f
                            tmpMat[13] -= 0.36f * next
                            tmpMat[14] += outDirZ * 0.122f * next
                        }
                        tm.setTransform(inst, tmpMat)
                    }
                }
            }

            // Kusursuz 2 kademeli panoramik sunroof & perde kinematiği:
            val prevShade = roofShadeCurrent
            val prevLift = roofLiftCurrent
            val prevSlide = roofSlideCurrent
            val prevTilt = roofTiltCurrent
            val prevDeflector = roofDeflectorCurrent
            roofShadeCurrent = shadeMotion.at(nowMs)
            var roofMoving = shadeMotion.active(nowMs)

            val wantSlide = roofSlideTarget > 0.01f
            val wantTilt = roofTiltTarget > 0.01f && !wantSlide

            val desiredLift = when {
                wantSlide -> 1f
                roofSlideCurrent > (if (model == CarModel.JAECOO7) 0.004f else 0.14f) -> 1f
                else -> 0f
            }
            val desiredSlide = when {
                wantSlide && roofLiftCurrent >= (if (model == CarModel.JAECOO7) 0.98f else 0.78f) -> roofSlideTarget
                wantSlide -> roofSlideCurrent
                else -> 0f
            }
            val desiredTilt = when {
                wantTilt && roofSlideCurrent <= 0.10f && roofLiftCurrent <= 0.18f -> 1f
                else -> 0f
            }

            if (abs(desiredLift - roofLiftCurrent) > 0.002f) {
                roofMoving = true
                val step = dtSec * 2.4f
                roofLiftCurrent = if (desiredLift > roofLiftCurrent) {
                    (roofLiftCurrent + step).coerceAtMost(desiredLift)
                } else {
                    (roofLiftCurrent - step).coerceAtLeast(desiredLift)
                }
            } else {
                roofLiftCurrent = desiredLift
            }

            if (abs(desiredSlide - roofSlideCurrent) > 0.002f) {
                roofMoving = true
                roofSlideCurrent += (desiredSlide - roofSlideCurrent) * (dtSec * 2.6f).coerceIn(0f, 1f)
                if (abs(desiredSlide - roofSlideCurrent) < 0.004f) roofSlideCurrent = desiredSlide
            } else {
                roofSlideCurrent = desiredSlide
            }

            if (abs(desiredTilt - roofTiltCurrent) > 0.002f) {
                roofMoving = true
                roofTiltCurrent += (desiredTilt - roofTiltCurrent) * (dtSec * 3.0f).coerceIn(0f, 1f)
                if (abs(desiredTilt - roofTiltCurrent) < 0.004f) roofTiltCurrent = desiredTilt
            } else {
                roofTiltCurrent = desiredTilt
            }

            val desiredDeflector = ((roofSlideCurrent - 0.04f) / 0.35f).coerceIn(0f, 1f)
            if (abs(desiredDeflector - roofDeflectorCurrent) > 0.002f) {
                roofMoving = true
                val step = dtSec * 4.5f
                roofDeflectorCurrent = if (desiredDeflector > roofDeflectorCurrent) {
                    (roofDeflectorCurrent + step).coerceAtMost(desiredDeflector)
                } else {
                    (roofDeflectorCurrent - step).coerceAtLeast(desiredDeflector)
                }
            } else {
                roofDeflectorCurrent = desiredDeflector
            }

            val shadeChanged = roofShadeCurrent != prevShade || forceTransforms
            if (shadeChanged) {
                val zScale = when {
                    roofShadeCurrent <= 0.50f -> 1f - 1.03f * roofShadeCurrent
                    roofShadeCurrent <= 0.60f -> 0.485f - 0.10f * (roofShadeCurrent - 0.50f)
                    else -> 0.475f - 1.0875f * (roofShadeCurrent - 0.60f)
                }
                if (sunshadeEntity != 0) {
                    baseMatrices[sunshadeEntity]?.let { base ->
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        when (model) {
                            CarModel.TIGGO, CarModel.TIGGO7_PM -> GlMatrix.scaleM(tmpMat, 0, 1f, zScale, 1f)
                            // The PM blind keeps the T7's inclined rail in its local X basis.
                            CarModel.TIGGO8_PM, CarModel.JAECOO7 -> GlMatrix.scaleM(tmpMat, 0, zScale, 1f, 1f)
                            else -> scaleMatrixZ(tmpMat, zScale)
                        }
                        tm.getInstance(sunshadeEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                    }
                }
                if (sunshadeBarEntity != 0 && (model.usesTiggo7Rig || model == CarModel.TIGGO8_PM)) {
                    baseMatrices[sunshadeBarEntity]?.let { base ->
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        val travel = (1f - zScale).coerceIn(0f, 0.96f)
                        if (model.usesTiggo7Rig) {
                            tmpMat[13] += -1.370f * travel * 100f
                            tmpMat[14] -= 0.038f * travel * 100f
                        } else {
                            tmpMat[12] -= 1.370f * travel
                            tmpMat[13] += 0.038f * travel
                        }
                        tm.getInstance(sunshadeBarEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                    }
                }
            }

            val glassChanged = roofLiftCurrent != prevLift || roofSlideCurrent != prevSlide || roofTiltCurrent != prevTilt || forceTransforms
            if (glassChanged && sunroofEntity != 0) {
                baseMatrices[sunroofEntity]?.let { base ->
                    System.arraycopy(base, 0, tmpMat, 0, 16)
                    val liftEase = smoothStep01(roofLiftCurrent)
                    val slideEase = smoothStep01(roofSlideCurrent)
                    val tiltEase = smoothStep01(roofTiltCurrent)

                    when (model) {
                        CarModel.JAECOO7 -> {
                            tmpMat[12] -= 0.625f * slideEase
                            tmpMat[13] += (0.047f - 0.009f * slideEase) * liftEase
                            rotateMatrixZ(tmpMat, -6.5f * tiltEase - (2.8f - 2.2f * slideEase) * liftEase)
                        }
                        CarModel.OMODA5 -> {
                            rotateMatrixZ(tmpMat, -5.2f * tiltEase)
                        }
                        CarModel.TIGGO, CarModel.TIGGO7_PM -> {
                            val dy = 0.040f * liftEase + 0.052f * slideEase
                            val dz = -0.56f * slideEase
                            val pitchDeg = 7.5f * tiltEase + 2.0f * liftEase - 6.8f * slideEase
                            tmpMat[14] -= dy * 100f
                            tmpMat[13] += dz * 100f
                            if (abs(pitchDeg) > 0.01f) rotateMatrixX(tmpMat, pitchDeg)
                        }
                        CarModel.TIGGO8_PM -> {
                            val dy = 0.040f * liftEase + 0.052f * slideEase
                            val dx = -0.56f * slideEase
                            val pitchDeg = 7.5f * tiltEase + 2.0f * liftEase - 6.8f * slideEase
                            tmpMat[12] += dx
                            tmpMat[13] += dy
                            if (abs(pitchDeg) > 0.01f) rotateMatrixZ(tmpMat, -pitchDeg)
                        }
                        else -> {
                            val dy = 0.036f * liftEase + 0.044f * slideEase
                            val dz = -0.57f * slideEase
                            val pitchDeg = 7.5f * tiltEase + 1.8f * liftEase - 5.95f * slideEase
                            tmpMat[13] += dy
                            tmpMat[14] += dz
                            if (abs(pitchDeg) > 0.01f) rotateMatrixX(tmpMat, pitchDeg)
                        }
                    }
                    tm.getInstance(sunroofEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                }
            }
            if (glassChanged && (model.usesTiggo7Rig || model == CarModel.TIGGO8_PM) && sunroofTiltLegsEntity != 0) {
                val liftEase = smoothStep01(roofLiftCurrent)
                val slideEase = smoothStep01(roofSlideCurrent)
                val tiltEase = smoothStep01(roofTiltCurrent)
                val legHeight = maxOf(tiltEase, liftEase * 0.50f + slideEase * 0.16f)
                val showLegs = legHeight > 0.015f
                scene?.let { syncTiltLegsVisibility(it, showLegs) }
                if (showLegs) {
                    baseMatrices[sunroofTiltLegsEntity]?.let { base ->
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        if (model.usesTiggo7Rig) {
                            tmpMat[13] += -0.56f * slideEase * 100f
                            GlMatrix.scaleM(tmpMat, 0, 1f, 1f, legHeight)
                        } else {
                            tmpMat[12] -= 0.56f * slideEase
                            GlMatrix.scaleM(tmpMat, 0, 1f, legHeight, 1f)
                        }
                        tm.getInstance(sunroofTiltLegsEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                    }
                }
            }

            val deflectorChanged = roofDeflectorCurrent != prevDeflector || forceTransforms
            if (deflectorChanged && (model.usesTiggo7Rig || model == CarModel.TIGGO8_PM || model == CarModel.JAECOO7)) {
                val deflectorEase = smoothStep01(roofDeflectorCurrent)
                if (sunroofDeflectorEntity != 0) {
                    baseMatrices[sunroofDeflectorEntity]?.let { base ->
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        if (deflectorEase > 0.005f) {
                            if (model.usesTiggo7Rig) rotateMatrixX(tmpMat, -19f * deflectorEase)
                            else rotateMatrixZ(tmpMat, (if (model == CarModel.JAECOO7) -35f else 19f) * deflectorEase)
                        }
                        tm.getInstance(sunroofDeflectorEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                    }
                }
                val showMesh = deflectorEase > 0.015f
                scene?.let { syncDeflectorMeshVisibility(it, showMesh) }
                if (showMesh && sunroofDeflectorMeshEntity != 0) {
                    baseMatrices[sunroofDeflectorMeshEntity]?.let { base ->
                        System.arraycopy(base, 0, tmpMat, 0, 16)
                        if (model.usesTiggo7Rig) GlMatrix.scaleM(tmpMat, 0, 1f, deflectorEase, deflectorEase)
                        else GlMatrix.scaleM(tmpMat, 0, deflectorEase, deflectorEase, 1f)
                        tm.getInstance(sunroofDeflectorMeshEntity).takeIf { it != 0 }?.let { tm.setTransform(it, tmpMat) }
                    }
                }
            }

            // Active warnings breathe gently without ever disappearing.
            val alertPulsing = tireAlertWheels.isNotEmpty() || engineAlertOn || fuelCapAlertOn
            if (alertPulsing) applyWarningPulse(nowMs)

            // Only update turn-signal uniforms while blinking/flashing; idle state is applied statically in applyLightsStatic().
            if (headlampFlashEndMs != 0L && nowMs >= headlampFlashEndMs) {
                headlampFlashEndMs = 0L
                if (model == CarModel.JAECOO7) applyJaecooLights(lampState)
            }
            if (blinking || flashing) {
                updateTurnBlinkEmissive(nowMs)
            }

            tm.commitLocalTransformTransaction()

            val rendered = rnd.beginFrame(chain, frameTimeNanos)
            if (rendered) {
                rnd.render(view)
                rnd.endFrame()
            }
            // Keep a retry even if the final animation pose was reached on a skipped frame.
            framePacer.onFrameResult(rendered)
            val animating = dragging || partsMoving || windowsMoving || roofMoving || blinking || flashing || headlampFlashEndMs != 0L
            warningOnlyRendering = alertPulsing && !animating && framePacer.pendingFrames == 0
            return animating || alertPulsing || framePacer.pendingFrames > 0
        } catch (t: Throwable) {
            tm.commitLocalTransformTransaction()
            throw t
        }
    }

    private fun updateCameraLookAt(cam: Camera) {
        val eye = cameraEye()
        cam.lookAt(eye[0].toDouble(), eye[1].toDouble(), eye[2].toDouble(),
            0.0, GAZE_TARGET[1].toDouble(), 0.0, 0.0, 1.0, 0.0)
    }

    private fun cameraEye(): FloatArray {
        val yaw = Math.toRadians(camYaw.toDouble())
        val pitch = Math.toRadians(camPitch.toDouble())
        val dist = camDist * distScale
        val horizontal = dist * cos(pitch)
        return floatArrayOf((horizontal * cos(yaw)).toFloat(), (.76 + dist * sin(pitch)).toFloat(),
            (horizontal * sin(yaw)).toFloat())
    }

    private fun dispatchGlassTap(x: Float, y: Float): Boolean {
        val listener = onGlassTap ?: return false
        val tm = engine?.transformManager ?: return false
        if (width == 0 || height == 0 || glassTapOutlines.isEmpty()) return false
        val projection = CarTapProjection.Camera(cameraEye(), GAZE_TARGET, fovDeg, width, height)
        val faces = ArrayList<CarTapProjection.Face>(5)
        val world = FloatArray(16)
        fun addFace(name: String, entity: Int, target: GlassTarget, normal: FloatArray) {
            if (entity == 0) return
            val outline = glassTapOutlines[name] ?: return
            tm.getWorldTransform(tm.getInstance(entity), world)
            val corners = CarTapProjection.transform(world, outline)
            val n = FloatArray(3) { i -> world[i] * normal[0] + world[4 + i] * normal[1] + world[8 + i] * normal[2] }
            faces.add(CarTapProjection.Face(target, corners.toTypedArray(), n))
        }
        for ((i, side) in WINDOW_SIDES.withIndex()) {
            if (glassCurrent[i] >= .98f) continue
            val outward = if (i % 2 == 0) -1f else 1f
            addFace("Glass_$side", glassEntities[i], GlassTarget.Window(i), floatArrayOf(0f, .35f, outward))
        }
        addFace("Sunroof_Glass_Sliding_Panorama_12", roofTapEntity, GlassTarget.Roof, floatArrayOf(0f, 1f, 0f))
        val hit = CarTapProjection.hit(projection, faces, x, y) ?: return false
        val outline = CarTapProjection.outline(projection, hit) ?: return false
        val matrix = android.graphics.Matrix()
        transformMatrixToGlobal(matrix)
        val screen = IntArray(2).also(rootView::getLocationOnScreen)
        val window = IntArray(2).also(rootView::getLocationInWindow)
        val tap = floatArrayOf(x,y)
        matrix.mapPoints(tap)
        val corners = outline.map { p ->
            matrix.mapPoints(p)
            floatArrayOf(p[0] - screen[0] + window[0], p[1] - screen[1] + window[1])
        }
        listener(hit.target, corners, tap[0] - screen[0] + window[0], tap[1] - screen[1] + window[1])
        return true
    }

    fun setOpen(open: Set<CarPart>, animate: Boolean) {
        val supported = if (model.supportsHoodAnimation) open else open - CarPart.HOOD
        if (openStateInitialized && animate && supported == openSet) return
        openStateInitialized = true
        openSet = supported.toSet()
        for (i in carParts.indices) {
            val t = if (carParts[i] in supported) 1f else 0f
            partTarget[i] = t
            if (!animate) partCurrent[i] = t
        }
        if (!animate) transformsDirty = true
        requestRender(4)
    }

    fun setColor(color: CarColor) {
        currentColor = color
        applyPaintColor(color)
        requestRender(3)
    }

    private fun updateLicensePlate() {
        val eng = engine ?: return
        if (destroyed || plateMats.isEmpty()) return
        val number = LicensePlate.currentNumber(context)
        if (number == loadedPlateNumber) return
        val bitmap = LicensePlate.bitmap(context, number, model)
        val texture = plateTexture ?: Texture.Builder()
            .width(bitmap.width).height(bitmap.height).levels(0xff)
            .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8)
            .build(eng).also { plateTexture = it }
        TextureHelper.setBitmap(eng, texture, 0, bitmap, android.os.Handler(android.os.Looper.getMainLooper()), Runnable { bitmap.recycle() })
        texture.generateMipmaps(eng)
        val sampler = TextureSampler(TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
            TextureSampler.MagFilter.LINEAR, TextureSampler.WrapMode.CLAMP_TO_EDGE)
        for (material in plateMats) material.setParameter("baseColorMap", texture, sampler)
        loadedPlateNumber = number
        requestRender(4)
    }

    private fun applyPaintColor(color: CarColor) {
        if (destroyed || engine == null) return
        if (model == CarModel.OMODA5) {
            val instance = asset?.instance ?: return
            val name = OmodaPaint.option(color).variant
            val variant = instance.materialVariantNames.indexOf(name)
            if (variant >= 0) instance.applyMaterialVariant(variant)
            else Log.w(TAG, "Omoda 5 paint variant is missing: $name")
            return
        }
        if (paintMats.isEmpty()) return
        val catalogPaint = model == CarModel.TIGGO7_PM || model == CarModel.JAECOO7
        fun linear(channel: Int): Float {
            val srgb = channel / 255.0
            if (!catalogPaint) return Math.pow(srgb, 2.2).toFloat()
            return (if (srgb <= 0.04045) srgb / 12.92 else Math.pow((srgb + 0.055) / 1.055, 2.4)).toFloat()
        }
        val bodyColor = when (color) {
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.KIRMIZI_SIYAH -> CarColor.KIRMIZI
            else -> color
        }
        val r: Float
        val g: Float
        val b: Float
        if (bodyColor == CarColor.SIYAH && !model.usesTiggo7Rig && model != CarModel.JAECOO7) {
            r = 0.014f
            g = 0.016f
            b = 0.019f
        } else if (bodyColor == CarColor.BAMBU) {
            if (LauncherTheme.night) {
                // Gece modunda koyu metalik Bambu Gri
                r = 0.0165f
                g = 0.0245f
                b = 0.0185f
            } else {
                // Aydınlık modda nötr metalik griye yakın, içinde çok hafif soğuk yeşil-arduvaz tonu olan Bambu Gri
                r = 0.0285f
                g = 0.0385f
                b = 0.0335f
            }
        } else {
            val c = CarPaintPalette.bodyColor(model, color)
            r = linear(Color.red(c))
            g = linear(Color.green(c))
            b = linear(Color.blue(c))
        }
        val gain = if (catalogPaint) 1f else PAINT_BRIGHTNESS_GAIN
        val red = (r * gain).coerceAtMost(1f)
        val green = (g * gain).coerceAtMost(1f)
        val blue = (b * gain).coerceAtMost(1f)
        val finish = CarPaintFinish.forColor(model, bodyColor)
        for (mi in paintMats) {
            try {
                mi.setParameter(
                    "baseColorFactor",
                    red, green, blue,
                    1f
                )
                if (finish != null) {
                    CarPaintFinish.applyTo(mi, finish)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to update paint baseColorFactor", e)
            }
        }
        val blackRoof = CarPaintPalette.isTwoTone(model, color)
        val roofFinish = when {
            blackRoof && model == CarModel.JAECOO7 -> {
                val roof = CarPaintPalette.bodyColor(model, CarColor.SIYAH)
                setBaseColorAll(roofPaintMats, linear(Color.red(roof)), linear(Color.green(roof)), linear(Color.blue(roof)))
                CarPaintFinish.forColor(model, CarColor.SIYAH)
            }
            blackRoof && catalogPaint -> {
                val roof = CarPaintPalette.tiggo7ProMaxRoofColor
                setBaseColorAll(roofPaintMats, linear(Color.red(roof)), linear(Color.green(roof)), linear(Color.blue(roof)))
                CarPaintFinish.tiggo7ProMaxRoof
            }
            blackRoof -> {
                setBaseColorAll(roofPaintMats, 0.004f, 0.0045f, 0.0055f)
                CarPaintFinish.forColor(model, CarColor.SIYAH)
            }
            else -> {
                setBaseColorAll(roofPaintMats, red, green, blue)
                finish
            }
        }
        if (roofFinish != null) {
            for (mi in roofPaintMats) {
                try {
                    CarPaintFinish.applyTo(mi, roofFinish)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update roof paint finish", e)
                }
            }
        }
    }

    fun setLights(
        head: Boolean,
        brake: Boolean,
        reverse: Boolean,
        turnLeft: Boolean,
        turnRight: Boolean,
        hazardFlash: Boolean = false,
        turnEpochMs: Long = 0L,
        leftLampOn: Boolean? = null,
        rightLampOn: Boolean? = null,
        rearFog: Boolean = false,
        frontFog: Boolean = false,
        highBeam: Boolean = false,
    ) {
        lights = CarLights(head = head, brake = brake, reverse = reverse, left = turnLeft, right = turnRight,
            rearFog = rearFog, frontFog = frontFog, highBeam = highBeam, turnEpochMs = turnEpochMs, leftLampOn = leftLampOn, rightLampOn = rightLampOn)
        val wantBlink = lampState.allowBlink && (turnLeft || turnRight)
        if (wantBlink && (turnEpochMs > 0L && turnEpochMs != blinkStartMs || !blinking)) {
            blinkStartMs = turnEpochMs.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        }
        blinking = wantBlink
        if (!lampState.allowBlink) flashing = false
        applyLightsStatic()
        if (hazardFlash && lampState.allowBlink) flashHazard()
        requestRender(4)
    }

    fun setLights(l: CarLights) = setLights(l.head, l.brake, l.reverse, l.blinkLeft, l.blinkRight, turnEpochMs = l.turnEpochMs, leftLampOn = l.leftLampOn, rightLampOn = l.rightLampOn, rearFog = l.rearFog, frontFog = l.frontFog, highBeam = l.highBeam)

    internal fun flashHeadlamps(durationMs: Int) {
        if (model != CarModel.JAECOO7 || !lampState.allowBlink) return
        headlampFlashEndMs = SystemClock.uptimeMillis() + durationMs.coerceIn(100, 2000)
        applyJaecooLights(lampState)
        requestRender(3)
    }

    fun flashHazard() {
        if (!active || blinking) return
        flashing = true
        flashUntilMs = SystemClock.uptimeMillis() + CarAnimSpec.BLINK_MS
        blinkStartMs = SystemClock.uptimeMillis()
        requestRender(3)
    }

    private fun applyLightsStatic() {
        if (destroyed || engine == null) return
        val lamps = lampState
        if (model == CarModel.JAECOO7) {
            applyJaecooLights(lamps)
            updateTurnBlinkEmissive(SystemClock.uptimeMillis(), lamps)
            return
        }
        if (model == CarModel.OMODA5) {
            applyOmodaLights(lamps)
            updateTurnBlinkEmissive(SystemClock.uptimeMillis(), lamps)
            return
        }
        val tiggo7 = model.usesTiggo7Rig
        val tiggo7ProMax = model == CarModel.TIGGO7_PM
        val highBeam = lamps.highBeam
        val headOn = lamps.headlights || highBeam
        val boostDippedBeam = highBeam && proMaxHighBeamMats.isEmpty()
        val dippedBeamOn = lamps.headlights || boostDippedBeam
        // The projector and DRL use separate source geometry, so white emission cannot fill the whole housing.
        val headStrength = when {
            boostDippedBeam -> if (tiggo7) 34.0f else 56f
            lamps.headlights -> if (tiggo7) 6.5f else 28f
            else -> 0f
        }
        setEmissiveAll(headMats, headStrength, if (boostDippedBeam) 0.96f else 1.0f, 0.99f, if (boostDippedBeam) 1.0f else 0.97f)
        setBaseColorAll(
            headMats,
            if (boostDippedBeam) 1.0f else if (dippedBeamOn) 0.8f else 0.12f,
            if (boostDippedBeam) 1.0f else if (dippedBeamOn) 0.82f else 0.13f,
            if (boostDippedBeam) 1.0f else if (dippedBeamOn) 0.84f else 0.15f
        )
        setEmissiveAll(proMaxHighBeamMats, if (highBeam) 20f else 0f, 0.96f, 0.99f, 1f)
        setBaseColorAll(proMaxHighBeamMats, if (highBeam) 1f else 0.055f,
            if (highBeam) 1f else 0.060f, if (highBeam) 1f else 0.068f)

        // Arka boydan boya stop çizgisi (Mat_Light_TailBar) ve kesik kesik stop çizgileri (Mat_Light_TailSegments):
        // Normal park/far açıkken zarif yakut kırmızı (2.0f), frene basınca dışa taşmadan lens içinde net parlak fren kırmızısı (11.0f)!
        if (tiggo7) {
            // Tiggo 7: full-width sculpted LED bar is position/tail-light only; braking lights the dedicated
            // lower horizontal stop strip (clearTailStripMats) + spoiler 3rd brake lamp.
            if (lamps.tail) {
                if (tiggo7ProMax) setEmissiveAll(brakeMats, 1.15f, 1f, 0.007f, 0.004f)
                else setEmissiveAll(brakeMats, 1.6f, 1.0f, 0.025f, 0.01f)
                setBaseColorAll(brakeMats, 0.65f, 0.020f, 0.010f)
            } else {
                setEmissiveAll(brakeMats, 0.0f, 1.0f, 0.01f, 0.01f)
                setBaseColorAll(brakeMats, 0.16f, 0.015f, 0.012f)
            }
        } else {
            when {
                lamps.brake -> {
                    setEmissiveAll(brakeMats, 11f, 1.0f, 0.055f, 0.015f)
                    setBaseColorAll(brakeMats, 1f, 0.035f, 0.015f)
                }
                lamps.tail -> {
                    setEmissiveAll(brakeMats, 2f, 1.0f, 0.025f, 0.01f)
                    setBaseColorAll(brakeMats, 0.72f, 0.020f, 0.010f)
                }
                else -> {
                    setEmissiveAll(brakeMats, 0.0f, 1.0f, 0.01f, 0.01f)
                    setBaseColorAll(brakeMats, 0.18f, 0.02f, 0.02f)
                }
            }
        }
        // Dedicated lower horizontal brake strips between rear turn & reverse lamps:
        // subtle smoked crystal when off, vivid crimson red ONLY when braking.
        if (lamps.brake) {
            if (tiggo7ProMax) {
                setEmissiveAll(clearTailStripMats, 2.05f, 1f, 0.006f, 0.003f)
                setBaseColorAll(clearTailStripMats, 0.78f, 0.009f, 0.005f)
            } else {
                setEmissiveAll(clearTailStripMats, 6.0f, 1.0f, 0.045f, 0.012f)
                setBaseColorAll(clearTailStripMats, 0.98f, 0.08f, 0.03f)
            }
        } else {
            setEmissiveAll(clearTailStripMats, 0f, 0.96f, 0.98f, 1.0f)
            if (tiggo7ProMax) setBaseColorAll(clearTailStripMats, 0.085f, 0.005f, 0.008f)
            else if (lamps.tail) setBaseColorAll(clearTailStripMats, 0.22f, 0.24f, 0.27f)
            else setBaseColorAll(clearTailStripMats, 0.14f, 0.15f, 0.18f)
        }
        // The spoiler-mounted 14-LED third stop lamp is brake-only, independent of position lights.
        if (tiggo7ProMax) {
            setEmissiveAll(highBrakeMats, if (lamps.brake) 2.05f else 0f, 1f, 0.006f, 0.003f)
        } else {
            setEmissiveAll(highBrakeMats, if (lamps.brake) { if (tiggo7) 6.5f else 11f } else 0f, 1f, 0.045f, 0.012f)
        }
        setBaseColorAll(highBrakeMats, if (lamps.brake) 1f else 0.18f, if (lamps.brake) 0.12f else 0.012f, if (lamps.brake) 0.04f else 0.008f)
        // Recessed round front bumper fog-lamp optics: bright warm-white LED glow ONLY when front fog is active.
        setEmissiveAll(frontFogMats, if (lamps.frontFog) 14.0f else 0f, 1.0f, 0.97f, 0.88f)
        setBaseColorAll(frontFogMats, if (lamps.frontFog) 1.0f else 0.16f, if (lamps.frontFog) 0.98f else 0.17f, if (lamps.frontFog) 0.92f else 0.19f)
        scene?.let { syncPoolFogVisibility(it, !tiggo7ProMax && lamps.frontFog && showHeadBeam) }
        // Lower-center rear bumper fog lamp: vivid crimson when rear fog is active, deep smoked ruby when off.
        setEmissiveAll(rearFogMats, if (lamps.rearFog) 7.0f else 0f, 1f, 0.035f, 0.010f)
        setBaseColorAll(rearFogMats, if (lamps.rearFog) 1f else 0.38f, if (lamps.rearFog) 0.06f else 0.012f, if (lamps.rearFog) 0.02f else 0.008f)
        // Reverse lamp lights crisp white ONLY in reverse gear; otherwise subtle smoked reflector behind lamp lens.
        setEmissiveAll(reverseMats, if (lamps.reverse) 3.5f else 0f, 0.96f, 0.98f, 1.0f)
        if (lamps.reverse) setBaseColorAll(reverseMats, 0.95f, 0.97f, 1.0f)
        else setBaseColorAll(reverseMats, 0.20f, 0.22f, 0.25f)
        val beamVisible = headOn && showHeadBeam
        scene?.let { syncPoolHeadVisibility(it, beamVisible) }
        if (beamVisible && poolHeadMats.isNotEmpty()) {
            val alpha = if (highBeam) 0.92f else 0.36f
            val em = if (highBeam) 4.2f else 0.65f
            for (mi in poolHeadMats) {
                try {
                    mi.setParameter("baseColorFactor", 1f, 1f, 1f, alpha)
                    mi.setParameter("emissiveFactor", (if (highBeam) 0.94f else 0.88f) * em, (if (highBeam) 0.98f else 0.94f) * em, em)
                } catch (_: Throwable) {}
            }
        }
        updateTurnBlinkEmissive(SystemClock.uptimeMillis(), lamps)
    }

    private fun updateTurnBlinkEmissive(nowMs: Long, lamps: CarLampPolicy.State = lampState) {
        if (flashing && nowMs >= flashUntilMs) {
            flashing = false
        }
        if (model == CarModel.OMODA5) {
            val phase = OmodaLighting.phase(nowMs - blinkStartMs)
            applyOmodaSignal(0, lamps, flashing || (blinking && lights.left), lights.leftLampOn, phase)
            applyOmodaSignal(1, lamps, flashing || (blinking && lights.right), lights.rightLampOn, phase)
            return
        }
        val activeBlink = lamps.allowBlink && (blinking || flashing)
        val phase = if (!activeBlink) 0f else {
            ((nowMs - blinkStartMs) % CarAnimSpec.BLINK_MS).toFloat() / CarAnimSpec.BLINK_MS.toFloat()
        }
        val leftRequested = lamps.allowBlink && (flashing || (blinking && lights.left))
        val rightRequested = lamps.allowBlink && (flashing || (blinking && lights.right))
        val leftActive = leftRequested && (flashing || lights.leftLampOn != false)
        val rightActive = rightRequested && (flashing || lights.rightLampOn != false)
        if (model == CarModel.JAECOO7) {
            applyJaecooSignal("L", lamps, leftRequested, leftActive && (flashing || lights.leftLampOn == true || phase < .52f))
            applyJaecooSignal("R", lamps, rightRequested, rightActive && (flashing || lights.rightLampOn == true || phase < .52f))
            return
        }
        val leftPhase = if (lights.leftLampOn == true) minOf(phase, 0.57f) else phase
        val rightPhase = if (lights.rightLampOn == true) minOf(phase, 0.57f) else phase

        // Net ve seçilir OEM LED sinyal kehribarı (abartısız ama yandığı hemen belli olan parlak altın-amber)
        val amberR = 1.0f
        val amberG = 0.28f
        val amberB = 0.01f
        val peakStrength = 13.5f

        // Yan ayna sinyalleri: kayar dalganın ortasında yumuşak yanıp tüm barla birlikte söner
        val mirrorLevel = if (activeBlink) sequentialZoneLevel(phase, 1, 3) else 0f
        val leftMirrorLvl = if (leftActive) { if (lights.leftLampOn == true) 1f else mirrorLevel } else 0f
        val rightMirrorLvl = if (rightActive) { if (lights.rightLampOn == true) 1f else mirrorLevel } else 0f
        setEmissiveAll(turnLeftMats, leftMirrorLvl * peakStrength, amberR, amberG, amberB)
        setEmissiveAll(turnRightMats, rightMirrorLvl * peakStrength, amberR, amberG, amberB)
        setTurnBaseColor(turnLeftMats, leftMirrorLvl)
        setTurnBaseColor(turnRightMats, rightMirrorLvl)
        applyTiggo7RearTurn(tiggo7RearTurnLeft, leftMirrorLvl)
        applyTiggo7RearTurn(tiggo7RearTurnRight, rightMirrorLvl)

        applyTiggo7Drl(tiggo7DrlLeft, lamps)
        applyTiggo7Drl(tiggo7DrlRight, lamps)
        applyTiggo7Signal(tiggo7SignalLeft, leftRequested, leftActive, leftPhase, lamps)
        applyTiggo7Signal(tiggo7SignalRight, rightRequested, rightActive, rightPhase, lamps)

        applyFrontSignal(frontSeqLeft, leftRequested, leftActive, leftPhase, lamps.headlights)
        applyFrontSignal(frontSeqRight, rightRequested, rightActive, rightPhase, lamps.headlights)

        // Arka 6 bölgeli kayar (sequential) yatay sinyal şeridi: içten dışa akar (0 -> 5)
        applyRearSignal(rearSeqLeft, leftActive, leftPhase, peakStrength, amberR, amberG, amberB)
        applyRearSignal(rearSeqRight, rightActive, rightPhase, peakStrength, amberR, amberG, amberB)
    }

    private fun applyJaecooLights(lamps: CarLampPolicy.State) {
        val tail = if (lamps.tail) .85f else 0f
        val highBeam = lamps.highBeam || (lamps.allowBlink && SystemClock.uptimeMillis() < headlampFlashEndMs)
        for (side in jaecooLampSides) {
            setJaecooLamp("RearOuter_$side", tail, 1f, .07f, .035f)
            setJaecooLamp("RearBrake_$side", if (lamps.brake) 1.65f else 0f, 1f, .006f, .004f)
            setJaecooLamp("LowBeam_$side", if (lamps.headlights) 5.2f else 0f, 1f, .98f, .94f)
            setJaecooLamp("HighBeam_$side", if (highBeam) 7.0f else 0f, 1f, .99f, .96f)
            setJaecooLamp("FrontFog_$side", if (lamps.frontFog) 3.4f else 0f, 1f, .95f, .88f)
            setJaecooLamp("PlateLight_$side", if (lamps.tail) .42f else 0f, 1f, .98f, .94f)
            setJaecooLamp("Reverse_$side", if (lamps.reverse) 2.8f else 0f, 1f, .98f, .94f)
        }
        setJaecooLamp("TailBar", tail, 1f, .07f, .035f)
        setJaecooLamp("ThirdBrake", if (lamps.brake) 3.5f else 0f, 1f, .025f, .015f)
        setJaecooLamp("RearFog", if (JaecooLighting.rearFog(lamps)) 3.1f else 0f, 1f, .035f, .015f)
        scene?.let {
            syncPoolHeadVisibility(it, showHeadBeam && (lamps.headlights || highBeam))
            syncPoolFogVisibility(it, showHeadBeam && lamps.frontFog)
        }
        for (material in poolHeadMats) {
            material.setParameter("baseColorFactor", 1f, 1f, 1f, if (highBeam) .50f else .34f)
        }
        setEmissiveAll(poolHeadMats, if (highBeam) 1.35f else .65f, .95f, .98f, 1f)
        setEmissiveAll(frontFogPoolMaterials, .55f, 1f, .98f, .93f)
    }

    private fun applyJaecooSignal(side: String, lamps: CarLampPolicy.State, requested: Boolean, on: Boolean) {
        val strength = if (on) 4.3f else 0f
        setJaecooLamp("MirrorTurn_$side", strength, 1f, .31f, .025f)
        setJaecooLamp("RearTurn_$side", strength, 1f, .31f, .025f)
        setJaecooLamp("RearHatchTurn_$side", strength, 1f, .31f, .025f)
        if (on) {
            setJaecooLamp("FrontDrl_$side", strength, 1f, .31f, .025f)
        } else {
            setJaecooLamp("FrontDrl_$side", JaecooLighting.frontWhite(lamps, requested), .94f, .97f, 1f)
        }
    }

    private fun setJaecooLamp(name: String, strength: Float, r: Float, g: Float, b: Float) {
        val materials = jaecooLights[name].orEmpty()
        if (name.startsWith("RearTurn_") || name.startsWith("RearHatchTurn_") ||
            name.startsWith("Reverse_") || name.startsWith("RearBrake_")) {
            for (material in materials) {
                if (!emissiveCache.matches(material, r * strength, g * strength, b * strength)) {
                    material.setParameter("baseColorFactor", .05f, .05f, .05f, if (strength > 0f) 1f else 0f)
                }
            }
        }
        setEmissiveAll(materials, strength, r, g, b)
    }

    private fun applyOmodaLights(lamps: CarLampPolicy.State) {
        val light = OmodaLighting
        val red = if (lamps.brake) light.stop else light.position
        val redIntensity = light.redIntensity(lamps)
        for (side in listOf("L", "R")) {
            setOmodaLight("RedInner_$side", redIntensity, red)
            setOmodaLight("RedOuter_$side", redIntensity, red)
            setOmodaLight("PositionInner_$side", if (lamps.tail) 0.85f else 0f, light.position)
            setOmodaLight("PositionOuter_$side", if (lamps.tail) 0.85f else 0f, light.position)
            setOmodaLight("LowBeam_$side", if (lamps.headlights) 5.2f else 0f, light.daylight)
            setOmodaLight("HighBeam_$side", if (lamps.highBeam) 8f else 0f, light.daylight)
            setOmodaLight("FrontFog_$side", if (lamps.frontFog) 3.1f else 0f, light.frontFog)
            setOmodaLight("Reverse_$side", if (lamps.reverse) 2.9f else 0f, light.reverse)
            setOmodaLight("PlateLight_$side", if (lamps.tail) 0.45f else 0f, light.plate)
        }
        setOmodaLight("ThirdBrake", if (lamps.brake) 2.65f else 0f, light.stop)
        setOmodaLight("RearFog", if (lamps.rearFog) 3.1f else 0f, light.fog)
        val beam = showHeadBeam && (lamps.headlights || lamps.highBeam)
        val fog = showHeadBeam && lamps.frontFog
        scene?.let {
            syncPoolHeadVisibility(it, beam)
            syncPoolFogVisibility(it, fog)
        }
        for (material in poolHeadMats) {
            material.setParameter("baseColorFactor", 1f, 1f, 1f, if (lamps.highBeam) 0.70f else 0.38f)
        }
        setEmissiveAll(poolHeadMats, if (lamps.highBeam) 2f else 0.64f, 0.92f, 0.97f, 1f)
        setEmissiveAll(frontFogPoolMaterials, 0.55f, 1f, 0.98f, 0.93f)
    }

    private fun applyOmodaSignal(index: Int, lamps: CarLampPolicy.State, requested: Boolean,
                                lampOn: Boolean?, phase: Long) {
        val light = OmodaLighting
        val signaling = lamps.allowBlink && requested
        val amberOn = light.amberOn(signaling, if (flashing) null else lampOn, phase)
        val guide = if (index == 0) omodaGuideLeft else omodaGuideRight
        val mirror = if (index == 0) omodaMirrorLeft else omodaMirrorRight
        val white = light.guideWhite(lamps, signaling)
        setEmissiveAll(guide, if (amberOn) 2.65f else white, if (amberOn) light.guideAmber else light.daylight)
        setEmissiveAll(mirror, if (amberOn) 2.4f else 0f, light.amber)
        for (zone in omodaRearSignals[index].indices) {
            val lit = amberOn && light.rearSegmentOn(zone, phase)
            setEmissiveAll(omodaRearSignals[index][zone], if (lit) 3.15f else 0f, light.amber)
        }
    }

    private fun setOmodaLight(name: String, strength: Float, color: OmodaLighting.Color) {
        setEmissiveAll(omodaLights[name].orEmpty(), strength, color)
    }

    private fun setEmissiveAll(list: List<MaterialInstance>, strength: Float, color: OmodaLighting.Color) {
        setEmissiveAll(list, strength, color.r, color.g, color.b)
    }

    private fun applyTiggo7Drl(materials: List<MaterialInstance>, lamps: CarLampPolicy.State) {
        if (!lamps.drl) {
            setEmissiveAll(materials, 0f, 0.96f, 0.99f, 1.0f)
            setBaseColorAll(materials, 0.14f, 0.15f, 0.18f)
            return
        }
        // Radiant crystalline optical-guide signature glow that catches tight Filament bloom cleanly.
        val strength = when {
            lamps.highBeam -> 4.2f
            lamps.headlights -> 2.6f
            else -> 3.2f
        }
        setEmissiveAll(materials, strength, 0.96f, 0.99f, 1.0f)
        setBaseColorAll(materials, 0.96f, 0.98f, 1.0f)
    }

    /** The outer clear rear inserts are amber indicators; when idle they stay subtle smoked silver behind the lens. */
    private fun applyTiggo7RearTurn(materials: List<MaterialInstance>, level: Float) {
        if (level > 0f) {
            if (model == CarModel.TIGGO7_PM) setEmissiveAll(materials, level * 3.2f, 1f, 0.14f, 0.003f)
            else setEmissiveAll(materials, level * 6f, 1f, 0.28f, 0.01f)
            setTurnBaseColor(materials, level)
        } else {
            setEmissiveAll(materials, 0f, 1f, 0.99f, 0.97f)
            setBaseColorAll(materials, 0.20f, 0.22f, 0.25f)
        }
    }

    private fun applyTiggo7Signal(zones: Array<ArrayList<MaterialInstance>>, requested: Boolean, active: Boolean, phase: Float, lamps: CarLampPolicy.State) {
        val tiggo7ProMax = model == CarModel.TIGGO7_PM
        for (i in zones.indices) {
            val materials = zones[i]
            if (requested) {
                val level = if (active) Tiggo7FrontSignal.level(phase, i) else 0f
                if (tiggo7ProMax) setEmissiveAll(materials, level * 3.2f, 1f, 0.14f, 0.003f)
                else setEmissiveAll(materials, level * 13.5f, 1f, 0.28f, 0.01f)
                setTurnBaseColor(materials, level)
            } else if (tiggo7ProMax) {
                setEmissiveAll(materials, 0f, 1f, 0.99f, 0.97f)
                setTurnBaseColor(materials, 0f)
            } else {
                // Match the adjacent projector lens while idle; ignite brightly during high-beam / selektör flash.
                val idleEm = when {
                    lamps.highBeam -> 14.0f
                    lamps.headlights -> 0.8f
                    else -> 0f
                }
                setEmissiveAll(materials, idleEm, if (lamps.highBeam) 0.96f else 1f, 0.99f, if (lamps.highBeam) 1f else 0.97f)
                if (lamps.highBeam) setBaseColorAll(materials, 1f, 1f, 1f)
                else if (lamps.headlights) setBaseColorAll(materials, 0.8f, 0.82f, 0.84f)
                else setBaseColorAll(materials, 0.12f, 0.13f, 0.15f)
            }
        }
    }

    private fun applyRearSignal(
        zones: Array<ArrayList<MaterialInstance>>,
        active: Boolean,
        phase: Float,
        peakStrength: Float,
        amberR: Float,
        amberG: Float,
        amberB: Float
    ) {
        for (i in zones.indices) {
            val lvl = if (active) sequentialZoneLevel(phase, i, zones.size) else 0f
            setEmissiveAll(zones[i], lvl * peakStrength, amberR, amberG, amberB)
            setTurnBaseColor(zones[i], lvl)
        }
    }

    /** The white DRL yields to the sequential amber signal independently on each side. */
    private fun applyFrontSignal(zones: Array<ArrayList<MaterialInstance>>, requested: Boolean, active: Boolean, phase: Float, headlights: Boolean) {
        for (i in zones.indices) {
            val materials = zones[i]
            if (requested) {
                val level = if (active) sequentialZoneLevel(phase, i, zones.size) else 0f
                setEmissiveAll(materials, level * 13.5f, 1f, 0.28f, 0.01f)
                setTurnBaseColor(materials, level)
            } else {
                setEmissiveAll(materials, if (headlights) 1.4f else 2.1f, 1f, 0.99f, 0.97f)
                setBaseColorAll(materials, 1f, 1f, 1f)
            }
        }
    }

    /**
     * Gerçek 2026 Chery Tiggo 8 / Audi tarzı kayar sinyal dalgası (phase 0..1):
     * - 0.00..0.34: İç bölgeden (idx=0) dış bölgeye (idx=count-1) sırayla akarak yanar
     * - 0.34..0.58: Tüm bar birlikte tam parlaklıkta kalır
     * - 0.58..0.68: Tüm bar birlikte yumuşakça söner
     * - 0.68..1.00: Temiz karanlık bekleme
     */
    private fun sequentialZoneLevel(phase: Float, idx: Int, count: Int): Float {
        if (phase >= 0.68f) return 0f
        val start = (idx.toFloat() / count.toFloat()) * 0.30f
        val ramp = 0.065f
        val onLevel = when {
            phase < start -> 0f
            phase < start + ramp -> (phase - start) / ramp
            else -> 1f
        }
        val offLevel = when {
            phase < 0.58f -> 1f
            else -> (1f - (phase - 0.58f) / 0.10f).coerceIn(0f, 1f)
        }
        return (onLevel * offLevel).coerceIn(0f, 1f)
    }

    private fun setTurnBaseColor(list: List<MaterialInstance>, amberMix: Float) {
        val t = amberMix.coerceIn(0f, 1f)
        val r = 0.22f + (1.0f - 0.22f) * t
        val g = 0.24f + (0.36f - 0.24f) * t
        val b = 0.26f * (1f - t) + 0.02f * t
        setBaseColorAll(list, r, g, b)
    }

    private fun setBaseColorAll(list: List<MaterialInstance>, r: Float, g: Float, b: Float) {
        if (destroyed || engine == null) return
        for (mi in list) {
            if (baseColorCache.matches(mi, r, g, b)) continue
            try {
                mi.setParameter("baseColorFactor", r, g, b, 1f)
                baseColorCache.remember(mi, r, g, b)
            } catch (_: Throwable) {
            }
        }
    }

    private fun setEmissiveAll(list: List<MaterialInstance>, strength: Float, r: Float, g: Float, b: Float) {
        if (destroyed || engine == null) return
        val red = r * strength
        val green = g * strength
        val blue = b * strength
        for (mi in list) {
            if (emissiveCache.matches(mi, red, green, blue)) continue
            try {
                mi.setParameter("emissiveFactor", red, green, blue)
                emissiveCache.remember(mi, red, green, blue)
            } catch (_: Throwable) {
            }
        }
    }

    fun setRoof(roof: RoofState?, animate: Boolean) {
        val state = if (model == CarModel.OMODA5) roof?.let { RoofState(shade = null, tilt = it.glassOpen) } else roof
        val effective = state?.let {
            when {
                it.glass > RoofDecode.OPEN_EPS -> it.copy(shade = maxOf(it.shade ?: 1f, it.glass))
                it.shade == null && it.glassOpen -> it.copy(shade = 1f)
                else -> it
            }
        }
        if (roofStateInitialized && animate && effective == previousRoof) return
        roofStateInitialized = true
        RoofFeed.applyShade(shadeMotion, previousRoof, effective, animate, SystemClock.uptimeMillis())
        previousRoof = effective
        if (state == null) {
            roofTiltTarget = 0f
            roofSlideTarget = 0f
        } else {
            val glassAmt = state.glass.coerceIn(0f, 1f)
            if (glassAmt > RoofDecode.OPEN_EPS) {
                // İki kademeli tam/kısmi kayar açılış
                roofTiltTarget = 0f
                roofSlideTarget = glassAmt
            } else if (state.tilt) {
                // Tek kademe sadece tilt (havalandırma)
                roofTiltTarget = 1f
                roofSlideTarget = 0f
            } else {
                // Kapalı
                roofTiltTarget = 0f
                roofSlideTarget = 0f
            }
        }
        if (!animate) {
            roofTiltCurrent = roofTiltTarget
            roofSlideCurrent = roofSlideTarget
            roofLiftCurrent = if (roofSlideTarget > 0.01f) 1f else 0f
            roofDeflectorCurrent = ((roofSlideTarget - 0.04f) / 0.35f).coerceIn(0f, 1f)
            transformsDirty = true
        }
        requestRender(6)
    }

    /** Wheel spinning is intentionally disabled to avoid continuous GPU/CPU rendering while driving. */
    fun setSpeed(@Suppress("UNUSED_PARAMETER") kmh: Int?) = Unit

    /** Keep Tiggo 7 engine-bay meshes out of the Filament Scene while the hood is closed. */
    private fun syncEngineBayVisibility(scn: Scene) {
        if (engineBayEntities.isEmpty()) return
        val hoodIdx = CarPart.HOOD.ordinal
        val shouldShow = partCurrent[hoodIdx] > 0.005f || partTarget[hoodIdx] > 0.005f
        if (shouldShow != engineBayVisible) {
            engineBayVisible = shouldShow
            if (shouldShow) scn.addEntities(engineBayEntities)
            else scn.removeEntities(engineBayEntities)
        }
    }

    /** Keep transparent wind-deflector mesh out of the Scene while the sunroof is closed/tilted. */
    private fun syncDeflectorMeshVisibility(scn: Scene, show: Boolean) {
        if (deflectorMeshEntities.isEmpty()) return
        if (show != deflectorMeshVisible) {
            deflectorMeshVisible = show
            if (show) scn.addEntities(deflectorMeshEntities)
            else scn.removeEntities(deflectorMeshEntities)
        }
    }

    /** Keep sunroof rear-corner tilt/slide support legs out of the Scene while the sunroof is closed. */
    private fun syncTiltLegsVisibility(scn: Scene, show: Boolean) {
        if (tiltLegsEntities.isEmpty()) return
        if (show != tiltLegsVisible) {
            tiltLegsVisible = show
            if (show) scn.addEntities(tiltLegsEntities)
            else scn.removeEntities(tiltLegsEntities)
        }
    }

    /** Keep headlight ground-beam pool out of the Scene while headlights or beam preview are off. */
    private fun syncPoolHeadVisibility(scn: Scene, show: Boolean) {
        if (poolHeadEntities.isEmpty()) return
        if (show != poolHeadVisible) {
            poolHeadVisible = show
            if (show) scn.addEntities(poolHeadEntities)
            else scn.removeEntities(poolHeadEntities)
        }
    }

    /** Keep front fog-lamp ground-beam pool out of the Scene while front fog is off (0 idle draw calls). */
    private fun syncPoolFogVisibility(scn: Scene, show: Boolean) {
        if (poolFogEntities.isEmpty()) return
        if (show != poolFogVisible) {
            poolFogVisible = show
            if (show) scn.addEntities(poolFogEntities)
            else scn.removeEntities(poolFogEntities)
        }
    }

    /** Keep fuel-cap alert mesh out of the Scene while the fuel cap is closed. */
    private fun syncFuelCapAlertVisibility(scn: Scene, show: Boolean) {
        if (fuelCapAlertEntities.isEmpty()) return
        if (show != fuelCapAlertVisible) {
            fuelCapAlertVisible = show
            if (show) scn.addEntities(fuelCapAlertEntities)
            else scn.removeEntities(fuelCapAlertEntities)
        }
    }

    internal fun setGlass(windows: List<BodyPart>, animate: Boolean) {
        val next = windows.toSet()
        if (next == openWindows && animate) return
        openWindows = next
        val parts = arrayOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        for (i in parts.indices) {
            val t = if (parts[i] in next) 1f else 0f
            glassTarget[i] = t
            if (!animate) glassCurrent[i] = t
        }
        if (!animate) transformsDirty = true
        requestRender(4)
    }

    fun setTireAlerts(wheels: Set<Int>) {
        val next = wheels.filterTo(LinkedHashSet()) { it in 0..3 }
        if (next == tireAlertWheels) return
        tireAlertWheels = next
        applyAlertsVisuals()
        requestRender(6)
    }

    fun setPartAlerts(fuelCapOpen: Boolean, engine: Boolean) {
        if (fuelCapOpen == fuelCapAlertOn && engine == engineAlertOn) return
        fuelCapAlertOn = fuelCapOpen
        engineAlertOn = engine
        applyAlertsVisuals()
        requestRender(4)
    }

    private fun applyAlertsVisuals() {
        if (destroyed || engine == null) return
        for (i in 0..3) {
            setBaseColorAll(tireTreadMats[i], 0.015f, 0.015f, 0.017f)
            setEmissiveAll(tireTreadMats[i], 0f, 0f, 0f, 0f)
        }
        scene?.let { syncFuelCapAlertVisibility(it, fuelCapAlertOn) }
        setEmissiveAll(batteryServiceMats, 0f, 1f, 0.18f, 0.008f)
        applyWarningPulse(SystemClock.uptimeMillis())
    }

    private fun applyWarningPulse(nowMs: Long) {
        if (destroyed || engine == null) return
        // A three-second cycle, from normal amber to only 25% brighter and back.
        val phase = (nowMs % 3000L) / 3000.0 * Math.PI * 2.0
        val glow = 1f + 0.25f * (0.5f - 0.5f * kotlin.math.cos(phase).toFloat())
        val tireWave = 0.5f - 0.5f * kotlin.math.cos(phase).toFloat()
        // Preserve the rubber base color and tread shading; add a clearer, lighter warning glow.
        // Using the actual tire surface avoids any floating ring or alignment error.
        val tireLight = 0.08f + 0.18f * tireWave
        for (wheel in tireAlertWheels) {
            setEmissiveAll(tireTreadMats[wheel], tireLight, 1f, 0.30f, 0.03f)
        }
        if (engineAlertOn) setEmissiveAll(batteryServiceMats, 0.55f * glow, 1f, 0.18f, 0.008f)
        if (fuelCapAlertOn) fuelCapAlertMat?.let {
            val fuelLight = 0.10f + 0.55f * tireWave
            it.setParameter("baseColorFactor", 0.035f, 0.008f, 0.002f, 1f)
            it.setParameter("emissiveFactor", fuelLight * 1.0f, fuelLight * 0.18f, fuelLight * 0.008f)
        }
    }

    private fun setNodeVisible(entity: Int, visible: Boolean) {
        if (entity == 0) return
        val eng = engine ?: return
        val scn = scene ?: return
        if (eng.renderableManager.hasComponent(entity)) {
            if (visible) {
                if (hiddenSceneEntities.remove(entity)) scn.addEntity(entity)
            } else {
                if (hiddenSceneEntities.add(entity)) scn.removeEntity(entity)
            }
            return
        }
        val base = baseMatrices[entity] ?: return
        val inst = eng.transformManager.getInstance(entity)
        if (inst == 0) return
        if (visible) {
            eng.transformManager.setTransform(inst, base)
        } else {
            val zero = base.copyOf()
            for (k in 0..11) zero[k] = 0f
            eng.transformManager.setTransform(inst, zero)
        }
    }

    fun setActive(on: Boolean) {
        wantActive = on
        syncActive()
    }

    private fun syncActive() {
        val next = wantActive && attached
        if (next == active) return
        active = next
        if (active) {
            requestRender(4)
        } else {
            frameScheduled = false
            setRendering(false)

            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Tam sahnede aracın kutusu dışı alttaki öğelere kalır.
                touchBox?.let { if (!it.contains(event.x.toInt(), event.y.toInt())) return false }
                // Screen coordinates keep orbit axes stable when the launcher rotates this view.
                downX = event.rawX
                downY = event.rawY
                lastX = event.rawX
                lastY = event.rawY
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - lastX
                val dy = event.rawY - lastY
                if (!dragging && (abs(event.rawX - downX) > touchSlop || abs(event.rawY - downY) > touchSlop)) {
                    dragging = true
                }
                if (dragging) {
                    camYaw = (camYaw + dx * 0.35f) % 360f
                    camPitch = (camPitch + dy * 0.25f).coerceIn(6f, 55f)
                    cameraDirty = true
                    lastX = event.rawX
                    lastY = event.rawY

                    requestRender(2)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragging) {
                    if (!dispatchGlassTap(event.x - stageShiftX, event.y - stageShiftY)) performClick()
                } else {

                    requestRender(2)
                }
                dragging = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (dragging) {

                    requestRender(2)
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (destroyed || engine == null) return
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        setColor(CarColorPrefs.get(context, model))
        showHeadBeam = HomeScreenPrefs.headlightBeam(context)
        lampMode = CarLampMode.fromIndex(HomeScreenPrefs.carLampMode(context))
        blinking = lampState.allowBlink && (lights.left || lights.right)
        applyLightsStatic()
        syncActive()
    }

    override fun onDetachedFromWindow() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        attached = false
        syncActive()
        super.onDetachedFromWindow()
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        active = false
        frameScheduled = false
        setRendering(false)

        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        paintMats.clear()
        jaecooLights.clear()
        omodaLights.clear()
        omodaGuideLeft.clear()
        omodaGuideRight.clear()
        omodaMirrorLeft.clear()
        omodaMirrorRight.clear()
        frontFogPoolMaterials.clear()
        for (side in omodaRearSignals) for (zone in side) zone.clear()
        roofPaintMats.clear()
        plateMats.clear()
        headMats.clear()
        proMaxHighBeamMats.clear()
        poolHeadMats.clear()
        frontFogMats.clear()
        baseColorCache.clear()
        emissiveCache.clear()
        brakeMats.clear()
        highBrakeMats.clear()
        rearFogMats.clear()
        clearTailStripMats.clear()
        tiggo7RearTurnLeft.clear()
        tiggo7RearTurnRight.clear()
        turnLeftMats.clear()
        turnRightMats.clear()
        tiggo7DrlLeft.clear()
        tiggo7DrlRight.clear()
        tiggo7SignalLeft.forEach { it.clear() }
        tiggo7SignalRight.forEach { it.clear() }
        reverseMats.clear()
        vehicleAnimator = null
        partAnimations.clear()
        trunkFollowerAnimations = IntArray(0)
        frontSeqLeft.forEach { it.clear() }
        frontSeqRight.forEach { it.clear() }
        rearSeqLeft.forEach { it.clear() }
        rearSeqRight.forEach { it.clear() }
        tireTreadMats.forEach { it.clear() }
        batteryServiceMats.clear()
        fuelCapAlertMat = null
        baseMatrices.clear()
        partEntities.clear()
        glassTapOutlines = emptyMap()
        roofTapEntity = 0
        engineBayEntities = IntArray(0)
        hiddenSceneEntities.clear()
        for (i in 0 until 4) {
            glassFrameEntities[i].fill(0)
            activeGlassFrames[i] = -1
            hasGlassFrames[i] = false
        }
        engineBayVisible = true
        deflectorMeshEntities = IntArray(0)
        deflectorMeshVisible = true
        sunroofTiltLegsEntity = 0
        tiltLegsEntities = IntArray(0)
        tiltLegsVisible = true
        poolHeadEntities = IntArray(0)
        poolHeadVisible = true
        poolFogEntities = IntArray(0)
        poolFogVisible = true
        fuelCapAlertEntities = IntArray(0)
        fuelCapAlertVisible = true
        transformsDirty = true
        cameraDirty = true
        sunroofEntity = 0
        sunroofDeflectorEntity = 0
        sunroofDeflectorMeshEntity = 0
        sunshadeEntity = 0
        sunshadeBarEntity = 0

        uiHelper?.detach()
        uiHelper = null
        val eng = engine ?: return
        asset?.let {
            scene?.removeEntities(it.entities)
            assetLoader?.destroyAsset(it)
        }
        asset = null
        assetLoader?.destroy(); assetLoader = null
        resourceLoader?.let { it.evictResourceData(); it.destroy() }; resourceLoader = null
        materialProvider?.let { it.destroyMaterials(); it.destroy() }; materialProvider = null
        for (i in sceneLights.indices) {
            val e = sceneLights[i]
            if (e != 0) {
                eng.destroyEntity(e)
                EntityManager.get().destroy(e)
                sceneLights[i] = 0
            }
        }
        indirectLight?.let { eng.destroyIndirectLight(it) }
        indirectLight = null
        envCubemap?.let { eng.destroyTexture(it) }
        envCubemap = null
        plateTexture?.let { eng.destroyTexture(it) }
        plateTexture = null
        filamentView?.let { eng.destroyView(it) }; filamentView = null
        scene?.let { eng.destroyScene(it) }; scene = null
        camera?.let {
            val camEntity = it.entity
            eng.destroyCameraComponent(camEntity)
            EntityManager.get().destroy(camEntity)
        }
        camera = null
        renderer?.let { eng.destroyRenderer(it) }; renderer = null
        swapChain?.let { eng.destroySwapChain(it); eng.flushAndWait() }
        swapChain = null
        eng.destroy()
        engine = null
    }

    private fun rotateMatrixX(m: FloatArray, deg: Float) = rotateMatrix(m, deg, 1f, 0f, 0f)

    private fun scaleMatrixZ(m: FloatArray, sz: Float) {
        GlMatrix.setIdentityM(tmpRot, 0)
        GlMatrix.scaleM(tmpRot, 0, 1f, 1f, sz)
        GlMatrix.multiplyMM(tmpMul, 0, m, 0, tmpRot, 0)
        System.arraycopy(tmpMul, 0, m, 0, 16)
    }

    private fun smoothStep01(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun rotateMatrixY(m: FloatArray, deg: Float) = rotateMatrix(m, deg, 0f, 1f, 0f)

    private fun rotateMatrixZ(m: FloatArray, deg: Float) = rotateMatrix(m, deg, 0f, 0f, 1f)

    private fun rotateMatrix(m: FloatArray, deg: Float, x: Float, y: Float, z: Float) {
        GlMatrix.setIdentityM(tmpRot, 0)
        GlMatrix.rotateM(tmpRot, 0, deg, x, y, z)
        GlMatrix.multiplyMM(tmpMul, 0, m, 0, tmpRot, 0)
        System.arraycopy(tmpMul, 0, m, 0, 16)
    }
}







