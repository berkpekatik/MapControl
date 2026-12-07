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

/**
 * Tesla tarzı gerçek zamanlı 3D araç sahnesi (Google Filament + glTF/GLB).
 * - Kapı/kaput/bagaj açıldığında kamera yumuşakça yan-çapraz veya arka-çapraz profile kayar ve
 *   menteşe ekseninden açılan kapı üzerinden aracın iç mekanı görünür.
 * - Far, fren, sinyaller (760 ms ritim) ve boya rengi canlı olarak güncellenir.
 * - Tek parmakla araç etrafında döndürülebilir; kısa dokunuşta araç detay sayfasını açar.
 */
class Car3DStageView(context: Context) : FrameLayout(context) {

    companion object {
        private const val TAG = "Car3DStageView"
        private const val DEFAULT_YAW = 38f
        private const val DEFAULT_PITCH = 11.0f
        private const val DEFAULT_DIST = 6.05f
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
    private var rendering = false
    val model: CarModel = CarModel.active
    private val modelAssetPath = when (model) {
        CarModel.TIGGO -> "models/tiggo7_2026_prestige.glb"
        else -> "models/tiggo8_3d.glb"
    }
    private val geo = model.geometry

    // Dış 3D tuval çerçevesini simetrik genişletir (+%16 yatay, +%28 dikey); böylece 3D standın alt kavisi ve
    // far hüzmeleri görünüm kenarından kesilmeden şeffaf sahneye tam sığar (FOV orantılı artırıldığı için araç boyutu değişmez).
    private fun baseWidthFor(carW: Int): Int = (carW * (CarAnimSpec.BASE_W + geo.padLeft + geo.padRight) / CarAnimSpec.BASE_W).toInt()
    private fun baseHeightFor(carW: Int): Int = (carW * (CarAnimSpec.BASE_H + geo.padTop + geo.padBottom) / CarAnimSpec.BASE_W).toInt()
    private fun extraPadX(carW: Int): Int = (baseWidthFor(carW) * 0.08f).toInt()
    private fun extraPadY(carW: Int): Int = (baseHeightFor(carW) * 0.14f).toInt()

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
    private var indirectLight: IndirectLight? = null
    private var envCubemap: Texture? = null

    private val sceneLights = IntArray(3)

    // Base local matrices of articulated nodes (captured once on load)
    private val baseMatrices = HashMap<Int, FloatArray>()
    private val partEntities = HashMap<CarPart, Int>()
    private val engineBayEntities = ArrayList<Int>()
    private val hiddenSceneEntities = HashSet<Int>()
    private var engineBayVisible = true
    private var sunroofEntity: Int = 0
    private var sunshadeEntity: Int = 0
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
    private var fuelCapAlertEntity: Int = 0
    private var fuelCapAlertMat: MaterialInstance? = null
    private var poolHeadEntity: Int = 0

    // Material instances by name (multiple meshes can share the same material name)
    private val paintMats = ArrayList<MaterialInstance>()
    private val roofPaintMats = ArrayList<MaterialInstance>()
    private val plateMats = ArrayList<MaterialInstance>()
    private var plateTexture: Texture? = null
    @Volatile private var loadedPlateNumber: String? = null
    private val headMats = ArrayList<MaterialInstance>()
    private val brakeMats = ArrayList<MaterialInstance>()
    private val highBrakeMats = ArrayList<MaterialInstance>()
    private val turnLeftMats = ArrayList<MaterialInstance>()
    private val turnRightMats = ArrayList<MaterialInstance>()
    private val tiggo7DrlLeft = ArrayList<MaterialInstance>()
    private val tiggo7DrlRight = ArrayList<MaterialInstance>()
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

    // Camera spherical orbit state
    private var camYaw = DEFAULT_YAW
    private var camPitch = DEFAULT_PITCH
    private var camDist = DEFAULT_DIST
    private var targetYaw = DEFAULT_YAW
    private var targetPitch = DEFAULT_PITCH
    private var targetDist = DEFAULT_DIST
    private val cameraFocus = CarCameraFocus()

    // Touch orbit tracking
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    // Vehicle state
    private var lights = CarLights.OFF
    private val lampState get() = CarLampPolicy.resolve(lights)
    private var blinking = false
    private var flashing = false
    private var flashUntilMs = 0L
    private var blinkStartMs = 0L
    private var lastLookYaw = Float.NaN
    private var lastLookPitch = Float.NaN
    private var lastLookDist = Float.NaN
    private var lastFrameNs = 0L
    private val framePacer = CarFramePacer()
    private var roofShadeCurrent = 0f
    private val shadeMotion = RoofFollower()
    private var previousRoof: RoofState? = null
    // Sunroof 2 kademeli mekanizma:
    // - Tek kademe (tilt): roofTiltCurrent 0 -> 1 (ön menteşe sabit, arka kenar +8.8° havalanır)
    // - İki kademeli kayar açılış (slide): Kademe 1 (roofLiftCurrent 0 -> 1 yükselme) -> Kademe 2 (roofSlideCurrent 0 -> glass geriye kayma)
    private var roofTiltCurrent = 0f
    private var roofTiltTarget = 0f
    private var roofLiftCurrent = 0f
    private var roofSlideCurrent = 0f
    private var roofSlideTarget = 0f
    private var tireAlertWheels: Set<Int> = emptySet()
    private var fuelCapAlertOn = false
    private val batteryServiceMats = mutableListOf<MaterialInstance>()
    private var engineAlertOn = false

    private var active = false
    private var attached = false
    private var wantActive = false
    private var frameScheduled = false
    private var dirtyFrames = 4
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
        }
    }


    /** Only render while changing; active scenes are capped at 30 FPS and retain their GPU resources when idle. */
    private fun requestRender(frames: Int = 3) {
        if (frames > dirtyFrames) dirtyFrames = frames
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
            val keepGoing = if (framePacer.shouldRender(frameTimeNanos)) renderFrame(frameTimeNanos) else true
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
            // 2x MSAA: araç ünitesinde düşük GPU yüküyle temiz kenar yumuşatma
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
                    val aspect = if (height > 0) width.toDouble() / height.toDouble() else 1.0
                    camera?.setProjection(45.0, aspect, 0.1, 50.0, Camera.Fov.VERTICAL)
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
                val plateBitmap = LicensePlate.bitmap(context, plateNumber)
                val bytes = try {
                    ModelPreparation.prepare(context.assets.open(modelAssetPath).use { it.readBytes() }, plateBitmap)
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
        if (model == CarModel.TIGGO) {
            vehicleAnimator = loaded.instance.animator.also { animator ->
                val clips = mapOf(
                    "front_left_door_open" to CarPart.DOOR_FL,
                    "front_right_door_open" to CarPart.DOOR_FR,
                    "rear_left_door_open" to CarPart.DOOR_RL,
                    "rear_right_door_open" to CarPart.DOOR_RR,
                    "trunk_open" to CarPart.TRUNK,
                )
                for (i in 0 until animator.animationCount) {
                    clips[animator.getAnimationName(i)]?.let { partAnimations[it] = i }
                }
            }
        }
        loaded.releaseSourceData()
        scn.addEntities(loaded.entities)
        android.util.Log.i("Car3DStageView", "Loaded $modelAssetPath (${loaded.entities.size} entities)")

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
        bindPart(CarPart.HOOD, "Hood_Pivot")
        bindPart(CarPart.TRUNK, "Trunk_Pivot")

        sunroofEntity = loaded.getFirstEntityByName("Sunroof_Glass")
        if (sunroofEntity != 0) {
            val inst = tm.getInstance(sunroofEntity)
            if (inst != 0) baseMatrices[sunroofEntity] = tm.getTransform(inst, FloatArray(16))
        }
        sunshadeEntity = loaded.getFirstEntityByName("Sunshade_Panel")
        if (sunshadeEntity != 0) {
            val inst = tm.getInstance(sunshadeEntity)
            if (inst != 0) baseMatrices[sunshadeEntity] = tm.getTransform(inst, FloatArray(16))
        }

        val glassSides = arrayOf("FL", "FR", "RL", "RR")
        for (i in glassSides.indices) {
            val side = glassSides[i]
            val selected = (glassCurrent[i] * 32f).toInt().coerceIn(0, 32)
            var foundFrames = false
            for (frame in 0 until 32) {
                val e = loaded.getFirstEntityByName("Glass_${side}_Frame_${frame.toString().padStart(2, '0')}")
                glassFrameEntities[i][frame] = e
                if (e != 0) {
                    foundFrames = true
                    val inst = tm.getInstance(e)
                    if (inst != 0) baseMatrices[e] = tm.getTransform(inst, FloatArray(16))
                    setNodeVisible(e, frame == selected)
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

        fun bindToggleNode(name: String): Int {
            val e = loaded.getFirstEntityByName(name)
            if (e != 0) {
                val inst = tm.getInstance(e)
                if (inst != 0) baseMatrices[e] = tm.getTransform(inst, FloatArray(16))
            }
            return e
        }
        fuelCapAlertEntity = bindToggleNode("Alert_FuelCap")
        poolHeadEntity = bindToggleNode("Pool_HeadBeam")
        // Unused GLB effect/warning meshes stay hidden once on load.
        for (unused in arrayOf("Alert_Tire_0", "Alert_Tire_1", "Alert_Tire_2", "Alert_Tire_3", "WasherLowWarning", "Alert_Hood", "Pool_Brake", "Pool_Reverse")) {
            setNodeVisible(bindToggleNode(unused), false)
        }

        // Bind named materials for dynamic paint color & emissive lights, and track engine bay entities for closed-hood culling
        val rm = eng.renderableManager
        for (entity in loaded.entities) {
            val rInst = rm.getInstance(entity)
            if (rInst == 0) continue
            val nodeName = loaded.getName(entity)
            if (model == CarModel.TIGGO8 && nodeName != null && (nodeName.startsWith("EngineBay_") || nodeName == "Hood_AcousticFelt")) {
                engineBayEntities.add(entity)
            }
            val count = rm.getPrimitiveCount(rInst)
            for (p in 0 until count) {
                val mi = rm.getMaterialInstanceAt(rInst, p)
                val name = mi.name
                when {
                    isPaintMaterial(name) -> {
                        if (model == CarModel.TIGGO && name == "Mat_Body_Paint.001") roofPaintMats.add(mi)
                        else paintMats.add(mi)
                    }
                    name == "NumberPlate" -> plateMats.add(mi)
                    name == "Mat_Light_Head" || name == "Mat_Light_Head_Beam" -> headMats.add(mi)
                    name == "Mat_Light_TailBar" || name == "Mat_Light_TailSegments" -> brakeMats.add(mi)
                    name == "Mat_Light_HighBrake" -> highBrakeMats.add(mi)
                    name == "Mat_Light_Turn_L" -> turnLeftMats.add(mi)
                    name == "Mat_Light_Turn_R" -> turnRightMats.add(mi)
                    name == "Mat_T7_DRL_L" -> tiggo7DrlLeft.add(mi)
                    name == "Mat_T7_DRL_R" -> tiggo7DrlRight.add(mi)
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
        setEngineBayVisible(partCurrent[CarPart.HOOD.ordinal] > 0.002f)


        applyLightsStatic()
        applyAlertsVisuals()
        updateSmartCameraTarget()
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

        // Smooth camera interpolation toward Tesla focus angle (unless user is actively orbiting)
        val nowMs = SystemClock.uptimeMillis()
        var cameraMoving = false
        if (!dragging && !cameraFocus.manual) {
            val yawDiff = abs(shortestAngleDelta(camYaw, targetYaw))
            val pitchDiff = abs(targetPitch - camPitch)
            val distDiff = abs(targetDist - camDist)
            if (yawDiff > 0.08f || pitchDiff > 0.05f || distDiff > 0.004f) {
                val k = (dtSec * 2.6f).coerceIn(0f, 1f)
                camYaw = lerpAngle(camYaw, targetYaw, k)
                camPitch += (targetPitch - camPitch) * k
                camDist += (targetDist - camDist) * k
                cameraMoving = true
            } else {
                camYaw = targetYaw
                camPitch = targetPitch
                camDist = targetDist
            }
        }
        updateCameraLookAt(cam)

        // Smooth door / hood / trunk hinge animation
        val tm = eng.transformManager
        val parts = CarPart.values()
        var partsMoving = false
        for (i in parts.indices) {
            val p = parts[i]
            val cur = partCurrent[i]
            val tgt = partTarget[i]
            val next = if (abs(tgt - cur) < 0.002f) tgt else {
                partsMoving = true
                cur + (tgt - cur) * (dtSec * 3.4f).coerceIn(0f, 1f)
            }
            partCurrent[i] = next
            val clip = partAnimations[p]
            if (clip != null) {
                vehicleAnimator?.let { animator ->
                    // Scrub the exported opening clip in either direction; trunk struts follow the lid.
                    val duration = animator.getAnimationDuration(clip)
                    // gltfio loops at exactly the duration; keep the open pose just before that boundary.
                    animator.applyAnimation(clip, (duration * next).coerceAtMost((duration - 0.0001f).coerceAtLeast(0f)))
                }
                continue
            }
            val e = partEntities[p] ?: continue
            val base = baseMatrices[e] ?: continue
            val inst = tm.getInstance(e)
            if (inst == 0) continue

            val out = base.copyOf()
            when (p) {
                CarPart.DOOR_FL, CarPart.DOOR_RL -> rotateMatrixY(out, -62f * next)
                CarPart.DOOR_FR, CarPart.DOOR_RR -> rotateMatrixY(out, 62f * next)
                CarPart.HOOD -> if (model == CarModel.TIGGO) rotateMatrixX(out, -64f * next) else rotateMatrixZ(out, 42f * next)
                CarPart.TRUNK -> rotateMatrixZ(out, -64f * next)
            }
            tm.setTransform(inst, out)
        }
        setEngineBayVisible(partCurrent[CarPart.HOOD.ordinal] > 0.002f)

        // Smooth 4 side window roll-down / roll-up animation
        var windowsMoving = false
        for (i in glassEntities.indices) {
            val cur = glassCurrent[i]
            val tgt = glassTarget[i]
            val next = if (abs(tgt - cur) < 0.002f) tgt else {
                windowsMoving = true
                cur + (tgt - cur) * (dtSec * 3.2f).coerceIn(0f, 1f)
            }
            glassCurrent[i] = next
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
                    val out = base.copyOf()
                    // Camlar ~18.5° içeri eğimli (tumblehome) olduğu için sadece dikey inerse
                    // iç kapı döşemesini (door_Map_0) deler; ray açısını takip ederek kapı boşluğuna iner.
                    // glTF Y-up ekseninde: sol kapılar (0=FL, 2=RL) dışa doğru -Z, sağ kapılar (1=FR, 3=RR) +Z.
                    if (model == CarModel.TIGGO) {
                        // The original Tiggo 7 rig uses centimetres, +Z down and +X to the driver's side.
                        val side = if (i == 0 || i == 2) 1f else -1f
                        out[14] += 36f * next
                        out[12] += side * 12.2f * next
                    } else {
                        val outDirZ = if (i == 0 || i == 2) -1f else 1f
                        out[13] -= 0.36f * next
                        out[14] += outDirZ * 0.122f * next
                    }
                    tm.setTransform(inst, out)
                }
            }
        }

        // Kusursuz 2 kademeli panoramik sunroof & perde kinematiği:
        // - Perde (Sunshade_Panel): arka rulo kasetinden (pivot) yerel Z ölçeği ile geriye doğru pürüzsüz toplanır
        // - Tek kademe Tilt: sadece arka kenar ön menteşeden +8.8° yukarı açılır (geriye kayma yok)
        // - İki kademeli kayar açılış:
        //     Açılırken: önce Kademe 1 (roofLiftCurrent 0->1 yükselip arka camı kurtarır), %80'e gelince Kademe 2 (roofSlideCurrent geriye kayar)
        //     Kapanırken: önce Kademe 2 (roofSlideCurrent -> 0 öne kayar), %14'ün altına inince Kademe 1 (roofLiftCurrent -> 0 yuvaya iner)
        roofShadeCurrent = shadeMotion.at(nowMs)
        var roofMoving = shadeMotion.active(nowMs)

        val wantSlide = roofSlideTarget > 0.01f
        val wantTilt = roofTiltTarget > 0.01f && !wantSlide

        // Kademe 1 (yükselme) ve Kademe 2 (geriye kayma) sıralı koordinasyonu
        val desiredLift = when {
            wantSlide -> 1f
            roofSlideCurrent > 0.14f -> 1f // Öne kayma bitene kadar yüksekte kal (arka camla asla çarpışmasın!)
            else -> 0f
        }
        val desiredSlide = when {
            wantSlide && roofLiftCurrent >= 0.78f -> roofSlideTarget
            wantSlide -> roofSlideCurrent // Yükselme tamamlanmadan geriye kaymaya başlama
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

        if (sunshadeEntity != 0) {
            baseMatrices[sunshadeEntity]?.let { base ->
                val out = base.copyOf()
                // Arka kaset ekseninde Z ölçeği:
                // 0.00 = tam kapalı (1.00), 0.50..0.60 = araçta 1. kademe duruş aralığı orta kalın direğin tam altında (0.485..0.475), 1.00 = tam açık (0.04)
                val zScale = when {
                    roofShadeCurrent <= 0.50f -> 1f - 1.03f * roofShadeCurrent
                    roofShadeCurrent <= 0.60f -> 0.485f - 0.10f * (roofShadeCurrent - 0.50f)
                    else -> 0.475f - 1.0875f * (roofShadeCurrent - 0.60f)
                }
                if (model == CarModel.TIGGO) GlMatrix.scaleM(out, 0, 1f, zScale, 1f)
                else scaleMatrixZ(out, zScale)
                tm.getInstance(sunshadeEntity).takeIf { it != 0 }?.let { tm.setTransform(it, out) }
            }
        }
        if (sunroofEntity != 0) {
            baseMatrices[sunroofEntity]?.let { base ->
                val out = base.copyOf()
                val liftEase = smoothStep01(roofLiftCurrent)
                val slideEase = smoothStep01(roofSlideCurrent)
                val tiltEase = smoothStep01(roofTiltCurrent)

                // glTF yerel eksenler (Tiggo8_Root altında): +X = Sol, +Y = Yukarı, -Z = Arkaya
                // Kapalı konumda ön cam tavan eğimine uyduğu için +4.58° arka-yukarı eğimlidir; arka sabit tavan ise neredeyse düzdür (+0.43°).
                // 1) Dikey yükselme: Kademe 1'de +3.6cm yükselir; Kademe 2'de ön ray +4.4cm daha çıkıp toplam +8.0cm'ye ulaşır
                //    (arka sabit cam Z=1.675..1.680 iken kayan panel hem önde hem arkada +1.9cm net boşlukla tavana TAM PARALEL gider!)
                val dy = 0.036f * liftEase + 0.044f * slideEase
                // 2) Boylamasına geriye kayma: Kademe 2'de -0.57m arkaya (arka sabit panoramik camın üstüne) kayar
                val dz = -0.57f * slideEase
                // 3) Eğim açısı (+X etrafında pozitif dönüş arka kenarı yukarı kaldırır):
                //    - Tek kademe Tilt: +7.5° havalandırma açısı (cam + 4 kenar siyah çıta birlikte kalkar)
                //    - İki kademe Slide: Kademe 1'de hafif +1.8° yuvadan çıkar, Kademe 2'de -5.95° yatıp net -4.15° açı alarak
                //      ön tavanın +4.58° eğimini sıfırlar ve tavana TAM PARALEL (+0.43°) şekilde geriye kayar!
                val pitchDeg = 7.5f * tiltEase + 1.8f * liftEase - 5.95f * slideEase

                if (model == CarModel.TIGGO) {
                    out[14] -= dy * 100f
                    out[13] += dz * 100f
                } else {
                    out[13] += dy
                    out[14] += dz
                }
                if (abs(pitchDeg) > 0.01f) {
                    rotateMatrixX(out, if (model == CarModel.TIGGO) 7.5f * tiltEase + 1.8f * liftEase else pitchDeg)
                }
                tm.getInstance(sunroofEntity).takeIf { it != 0 }?.let { tm.setTransform(it, out) }
            }
        }

        // Active warnings breathe gently without ever disappearing.
        val alertPulsing = tireAlertWheels.isNotEmpty() || engineAlertOn || fuelCapAlertOn
        if (alertPulsing) applyWarningPulse(nowMs)

        // Animate turn signal blinking (760 ms period synced with CarAnimSpec)
        updateTurnBlinkEmissive(nowMs)

        if (rnd.beginFrame(chain, frameTimeNanos)) {
            rnd.render(view)
            rnd.endFrame()
        }
        if (dirtyFrames > 0) dirtyFrames--
        return dragging || cameraMoving || partsMoving || windowsMoving || roofMoving || alertPulsing || blinking || flashing || dirtyFrames > 0
    }

    private fun updateCameraLookAt(cam: Camera) {
        if (camYaw == lastLookYaw && camPitch == lastLookPitch && camDist == lastLookDist) return
        lastLookYaw = camYaw
        lastLookPitch = camPitch
        lastLookDist = camDist
        val yawRad = Math.toRadians(camYaw.toDouble())
        val pitchRad = Math.toRadians(camPitch.toDouble())
        val cosP = cos(pitchRad)
        val cx = camDist * cosP * cos(yawRad)
        val cy = 0.76 + camDist * sin(pitchRad)
        val cz = camDist * cosP * sin(yawRad)
        cam.lookAt(cx, cy, cz, 0.0, 0.74, 0.0, 0.0, 1.0, 0.0)
    }

    /** Re-evaluate only camera-relevant state; lighting never changes the viewing angle. */
    private fun updateSmartCameraTarget() {
        val doors = arrayOf(CarPart.DOOR_FL, CarPart.DOOR_FR, CarPart.DOOR_RL, CarPart.DOOR_RR)
        val windows = arrayOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        val state = CarCameraPolicy.State(
            doorMask = doors.indices.fold(0) { mask, i -> if (doors[i] in openSet) mask or (1 shl i) else mask },
            windowMask = windows.indices.fold(0) { mask, i -> if (windows[i] in openWindows) mask or (1 shl i) else mask },
            hood = CarPart.HOOD in openSet, trunk = CarPart.TRUNK in openSet,
            roof = roofTiltTarget > 0.05f || roofSlideTarget > 0.05f,
            tires = tireAlertWheels, fuelCap = fuelCapAlertOn, engine = engineAlertOn,
        )
        val pose = cameraFocus.update(state) ?: return
        if (com.mapcontrol.BuildConfig.DEBUG) android.util.Log.d("Car3DCamera", "focus=$state pose=$pose")
        targetYaw = pose.yaw
        targetPitch = pose.pitch
        targetDist = pose.distance
    }

    fun setOpen(open: Set<CarPart>, animate: Boolean) {
        openSet = open
        val parts = CarPart.values()
        for (i in parts.indices) {
            val t = if (parts[i] in open) 1f else 0f
            partTarget[i] = t
            if (!animate) partCurrent[i] = t
        }
        updateSmartCameraTarget()
        if (!animate && !cameraFocus.manual) {
            camYaw = targetYaw
            camPitch = targetPitch
            camDist = targetDist
        }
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
        val bitmap = LicensePlate.bitmap(context, number)
        val texture = plateTexture ?: Texture.Builder()
            .width(bitmap.width).height(bitmap.height).levels(12)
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
        if (destroyed || engine == null || paintMats.isEmpty()) return
        val bodyColor = when (color) {
            CarColor.BEYAZ_SIYAH -> CarColor.BEYAZ
            CarColor.KIRMIZI_SIYAH -> CarColor.KIRMIZI
            else -> color
        }
        val r: Float
        val g: Float
        val b: Float
        if (bodyColor == CarColor.SIYAH && model != CarModel.TIGGO) {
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
            // sRGB -> Linear (gamma 2.2) dönüşümü: Filament doğrusal renk uzayı bekler, böylece boya soluk değil derin metalik görünür!
            r = Math.pow((Color.red(c) / 255.0), 2.2).toFloat()
            g = Math.pow((Color.green(c) / 255.0), 2.2).toFloat()
            b = Math.pow((Color.blue(c) / 255.0), 2.2).toFloat()
        }
        for (mi in paintMats) {
            try {
                mi.setParameter(
                    "baseColorFactor",
                    (r * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f),
                    (g * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f),
                    (b * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f),
                    1f
                )
            } catch (e: Exception) {
                Log.w(TAG, "Failed to update paint baseColorFactor", e)
            }
        }
        val blackRoof = CarPaintPalette.isTwoTone(color)
        setBaseColorAll(roofPaintMats,
            if (blackRoof) 0.004f else (r * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f),
            if (blackRoof) 0.0045f else (g * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f),
            if (blackRoof) 0.0055f else (b * PAINT_BRIGHTNESS_GAIN).coerceAtMost(1f))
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
        rightLampOn: Boolean? = null
    ) {
        lights = CarLights(head = head, brake = brake, reverse = reverse, left = turnLeft, right = turnRight,
            turnEpochMs = turnEpochMs, leftLampOn = leftLampOn, rightLampOn = rightLampOn)
        val wantBlink = turnLeft || turnRight
        if (wantBlink && (turnEpochMs > 0L && turnEpochMs != blinkStartMs || !blinking)) {
            blinkStartMs = turnEpochMs.takeIf { it > 0L } ?: SystemClock.uptimeMillis()
        }
        blinking = wantBlink
        applyLightsStatic()
        if (hazardFlash) flashHazard()
        requestRender(4)
    }

    fun setLights(l: CarLights) = setLights(l.head, l.brake, l.reverse, l.blinkLeft, l.blinkRight, turnEpochMs = l.turnEpochMs, leftLampOn = l.leftLampOn, rightLampOn = l.rightLampOn)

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
        val tiggo7 = model == CarModel.TIGGO
        // The projector and DRL use separate source geometry, so white emission cannot fill the whole housing.
        setEmissiveAll(headMats, if (lamps.headlights) { if (tiggo7) 6.5f else 28f } else 0f, 1.0f, 0.99f, 0.97f)
        setBaseColorAll(headMats, if (lamps.headlights) 0.8f else 0.12f, if (lamps.headlights) 0.82f else 0.13f, if (lamps.headlights) 0.84f else 0.15f)

        // Arka boydan boya stop çizgisi (Mat_Light_TailBar) ve kesik kesik stop çizgileri (Mat_Light_TailSegments):
        // Normal park/far açıkken zarif yakut kırmızı (2.0f), frene basınca dışa taşmadan lens içinde net parlak fren kırmızısı (11.0f)!
        when {
            lamps.brake -> {
                setEmissiveAll(brakeMats, if (tiggo7) 4f else 11f, 1.0f, 0.055f, 0.015f)
                setBaseColorAll(brakeMats, if (tiggo7) 0.55f else 1f, 0.035f, 0.015f)
            }
            lamps.tail -> {
                setEmissiveAll(brakeMats, if (tiggo7) 0.9f else 2f, 1.0f, 0.025f, 0.01f)
                setBaseColorAll(brakeMats, if (tiggo7) 0.32f else 0.72f, 0.012f, 0.008f)
            }
            else -> {
                setEmissiveAll(brakeMats, 0.0f, 1.0f, 0.01f, 0.01f)
                setBaseColorAll(brakeMats, 0.18f, 0.02f, 0.02f)
            }
        }
        // The spoiler-mounted third stop lamp is brake-only, independent of position lights.
        setEmissiveAll(highBrakeMats, if (lamps.brake) { if (tiggo7) 4f else 11f } else 0f, 1f, 0.055f, 0.015f)
        setBaseColorAll(highBrakeMats, if (lamps.brake) 1f else 0.18f, if (lamps.brake) 0.14f else 0.008f, if (lamps.brake) 0.06f else 0.004f)
        setEmissiveAll(reverseMats, if (lights.reverse) 3f else 0f, 1f, 0.99f, 0.97f)
        setNodeVisible(poolHeadEntity, lamps.headlights && showHeadBeam)
        updateTurnBlinkEmissive(SystemClock.uptimeMillis())
    }

    private fun updateTurnBlinkEmissive(nowMs: Long) {
        if (flashing && nowMs >= flashUntilMs) {
            flashing = false
        }
        val activeBlink = blinking || flashing
        val phase = if (!activeBlink) 0f else {
            ((nowMs - blinkStartMs) % CarAnimSpec.BLINK_MS).toFloat() / CarAnimSpec.BLINK_MS.toFloat()
        }
        val leftRequested = flashing || (blinking && lights.left)
        val rightRequested = flashing || (blinking && lights.right)
        val leftActive = leftRequested && (flashing || lights.leftLampOn != false)
        val rightActive = rightRequested && (flashing || lights.rightLampOn != false)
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

        applyTiggo7Drl(tiggo7DrlLeft)
        applyTiggo7Drl(tiggo7DrlRight)
        applyTiggo7Signal(tiggo7SignalLeft, leftRequested, leftActive, leftPhase)
        applyTiggo7Signal(tiggo7SignalRight, rightRequested, rightActive, rightPhase)

        applyFrontSignal(frontSeqLeft, leftRequested, leftActive, leftPhase)
        applyFrontSignal(frontSeqRight, rightRequested, rightActive, rightPhase)

        // Arka 6 bölgeli kayar (sequential) yatay sinyal şeridi: içten dışa akar (0 -> 5)
        applyRearSignal(rearSeqLeft, leftActive, leftPhase, peakStrength, amberR, amberG, amberB)
        applyRearSignal(rearSeqRight, rightActive, rightPhase, peakStrength, amberR, amberG, amberB)
    }

    private fun applyTiggo7Drl(materials: List<MaterialInstance>) {
        setEmissiveAll(materials, if (lampState.headlights) 0.8f else 1.15f, 1f, 0.99f, 0.97f)
        setBaseColorAll(materials, 0.75f, 0.78f, 0.82f)
    }

    private fun applyTiggo7Signal(zones: Array<ArrayList<MaterialInstance>>, requested: Boolean, active: Boolean, phase: Float) {
        for (i in zones.indices) {
            val materials = zones[i]
            if (requested) {
                val level = if (active) Tiggo7FrontSignal.level(phase, i) else 0f
                setEmissiveAll(materials, level * 13.5f, 1f, 0.28f, 0.01f)
                setTurnBaseColor(materials, level)
            } else {
                applyTiggo7Drl(materials)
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
    private fun applyFrontSignal(zones: Array<ArrayList<MaterialInstance>>, requested: Boolean, active: Boolean, phase: Float) {
        for (i in zones.indices) {
            val materials = zones[i]
            if (requested) {
                val level = if (active) sequentialZoneLevel(phase, i, zones.size) else 0f
                setEmissiveAll(materials, level * 13.5f, 1f, 0.28f, 0.01f)
                setTurnBaseColor(materials, level)
            } else {
                setEmissiveAll(materials, if (lampState.headlights) 1.4f else 2.1f, 1f, 0.99f, 0.97f)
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
            try {
                mi.setParameter("baseColorFactor", r, g, b, 1f)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to set baseColorFactor", e)
            }
        }
    }

    private fun setEmissiveAll(list: List<MaterialInstance>, strength: Float, r: Float, g: Float, b: Float) {
        if (destroyed || engine == null) return
        for (mi in list) {
            try {
                mi.setParameter("emissiveFactor", r * strength, g * strength, b * strength)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to set emissiveFactor", e)
            }
        }
    }

    fun setRoof(state: RoofState?, animate: Boolean) {
        val effective = state?.let { if (it.shade == null && it.glassOpen) it.copy(shade = 1f) else it }
        RoofFeed.applyShade(shadeMotion, previousRoof, effective, animate, SystemClock.uptimeMillis())
        previousRoof = effective
        val prevActive = roofTiltTarget > 0.05f || roofSlideTarget > 0.05f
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
        }
        val nextActive = roofTiltTarget > 0.05f || roofSlideTarget > 0.05f
        if (nextActive != prevActive) {
            updateSmartCameraTarget()
        }
        requestRender(6)
    }

    fun setSpeed(@Suppress("UNUSED_PARAMETER") kmh: Int?) {
        // Wheel spinning is disabled to keep the 3D scene idle (0 FPS) during steady driving.
    }

    internal fun setGlass(windows: List<BodyPart>, animate: Boolean) {
        val next = windows.toSet()
        if (next == openWindows) return
        openWindows = next
        val parts = arrayOf(BodyPart.WINDOW_LF, BodyPart.WINDOW_RF, BodyPart.WINDOW_LR, BodyPart.WINDOW_RR)
        for (i in parts.indices) {
            val t = if (parts[i] in next) 1f else 0f
            glassTarget[i] = t
            if (!animate) glassCurrent[i] = t
        }
        updateSmartCameraTarget()
        requestRender(4)
    }

    fun setTireAlerts(wheels: Set<Int>) {
        val next = wheels.filterTo(LinkedHashSet()) { it in 0..3 }
        if (next == tireAlertWheels) return
        tireAlertWheels = next
        applyAlertsVisuals()
        updateSmartCameraTarget()
        requestRender(6)
    }

    fun setPartAlerts(fuelCapOpen: Boolean, engine: Boolean) {
        if (fuelCapOpen == fuelCapAlertOn && engine == engineAlertOn) return
        fuelCapAlertOn = fuelCapOpen
        engineAlertOn = engine
        applyAlertsVisuals()
        updateSmartCameraTarget()
        requestRender(4)
    }

    private fun applyAlertsVisuals() {
        if (destroyed || engine == null) return
        for (i in 0..3) {
            setBaseColorAll(tireTreadMats[i], 0.015f, 0.015f, 0.017f)
            setEmissiveAll(tireTreadMats[i], 0f, 0f, 0f, 0f)
        }
        setNodeVisible(fuelCapAlertEntity, fuelCapAlertOn)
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

    private fun setEngineBayVisible(visible: Boolean) {
        if (visible == engineBayVisible) return
        engineBayVisible = visible
        for (e in engineBayEntities) {
            setNodeVisible(e, visible)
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
                    cameraFocus.orbit()
                    lastX = event.rawX
                    lastY = event.rawY

                    requestRender(2)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (!dragging) {
                    performClick()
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
        roofPaintMats.clear()
        plateMats.clear()
        headMats.clear()
        brakeMats.clear()
        highBrakeMats.clear()
        turnLeftMats.clear()
        turnRightMats.clear()
        tiggo7DrlLeft.clear()
        tiggo7DrlRight.clear()
        tiggo7SignalLeft.forEach { it.clear() }
        tiggo7SignalRight.forEach { it.clear() }
        reverseMats.clear()
        vehicleAnimator = null
        partAnimations.clear()
        frontSeqLeft.forEach { it.clear() }
        frontSeqRight.forEach { it.clear() }
        rearSeqLeft.forEach { it.clear() }
        rearSeqRight.forEach { it.clear() }
        tireTreadMats.forEach { it.clear() }
        batteryServiceMats.clear()
        fuelCapAlertMat = null
        baseMatrices.clear()
        partEntities.clear()
        engineBayEntities.clear()
        hiddenSceneEntities.clear()
        engineBayVisible = true
        lastLookYaw = Float.NaN
        lastLookPitch = Float.NaN
        lastLookDist = Float.NaN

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
        val sc = FloatArray(16)
        GlMatrix.setIdentityM(sc, 0)
        GlMatrix.scaleM(sc, 0, 1f, 1f, sz)
        val res = FloatArray(16)
        GlMatrix.multiplyMM(res, 0, m, 0, sc, 0)
        System.arraycopy(res, 0, m, 0, 16)
    }

    private fun smoothStep01(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun rotateMatrixY(m: FloatArray, deg: Float) = rotateMatrix(m, deg, 0f, 1f, 0f)

    private fun rotateMatrixZ(m: FloatArray, deg: Float) = rotateMatrix(m, deg, 0f, 0f, 1f)

    private fun rotateMatrix(m: FloatArray, deg: Float, x: Float, y: Float, z: Float) {
        val rot = FloatArray(16)
        GlMatrix.setIdentityM(rot, 0)
        GlMatrix.rotateM(rot, 0, deg, x, y, z)
        val res = FloatArray(16)
        GlMatrix.multiplyMM(res, 0, m, 0, rot, 0)
        System.arraycopy(res, 0, m, 0, 16)
    }

    private fun shortestAngleDelta(from: Float, to: Float): Float =
        ((((to - from + 180f) % 360f) + 360f) % 360f) - 180f

    private fun lerpAngle(from: Float, to: Float, t: Float): Float =
        from + shortestAngleDelta(from, to) * t
}







