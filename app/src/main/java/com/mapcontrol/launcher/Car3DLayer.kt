package com.mapcontrol.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.opengl.Matrix
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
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
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Sahne aracının 3D hali ([CarModel.scene3d]; yalnız [CarStageView] içinde, 2D katmanların yerine). Modeldeki ayrı
 * düğümler: bagaj kapağı ([NODE_TAILGATE], menteşe orijinde), kapılar, kaput, cam tavanın kayan ön paneli ve
 * perde ayrı düğüm, lambalar ve lastikler ayrı malzeme (yayılım rengi burada açılır). Araç döner platformun ([NODE_PLATFORM])
 * üstünde durur; farlar açıkken huzme ([NODE_BEAM]) görünür.
 *
 * Çizim yalnızca bir şey değişirken yapılır: sürükleme, bagaj / tavan hareketi, lamba geçişi, sinyal ve geri dönüş. Durunca
 * kare istenmez, GPU boşta kalır; çizim [CarFramePacer] ile en çok 30 FPS. Filament motoru görünüm pencereye bağlanınca
 * kurulur, ayrılınca tamamen bırakılır. Model dosyası arka planda okunur ([prepare]), dokular kare kare yüklenir; araç
 * sahneye ancak hazır olunca eklenir (ana iş parçacığı model yüklerken bloklanmaz).
 *
 * Koordinatlar (glTF): burun +Z, yukarı +Y, aracın solu +X. Varsayılan bakış ("Dikey" araç tercihinden bağımsız) sol ön çapraz:
 * burun solda, sol yan görünür, hafif yukarıdan. Bakış yalnız kullanıcı sürükleyince değişir (Tiggo sahnesiyle aynı):
 * kapı / cam / tavan açılması kamerayı çevirmez.
 */
internal class Car3DLayer(context: Context, private val assetPath: String) : TextureView(context) {

    // --- Durum (motor yokken de tutulur; motor kurulunca uygulanır) ---
    private var paint: CarColor = CarColor.GRAFIT
    private var lights = CarLights.OFF
    private var lampState = CarLampPolicy.resolve(ThemeMode.DAY, false, CarLights.OFF)
    private var turnL = 0f
    private var turnR = 0f
    private var trunk = 0f
    private var trunkTarget = 0f
    private var shade = 0f
    private var glass = 0f
    private var tilt = false
    private var active = false

    /** Motor ya da model kurulamadı: ata görünüm 2D çizime döner ([onFailed]). */
    var failed = false
        private set
    var onFailed: (() -> Unit)? = null

    // Lamba düzeyleri: hedefe üstel yaklaşır (yanış hızlı, sönüş yavaş).
    private val lampNow = FloatArray(LAMP_KEYS.size)
    private val lampTarget = FloatArray(LAMP_KEYS.size)

    // --- Bakış (derece): varsayılan bakışa ([DEFAULT_YAW], [DEFAULT_PITCH]) göre sürüklemeyle eklenen sapma ---
    private var yaw = 0f
    private var pitch = 0f

    // --- Dokunuş ---
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    // --- Filament ---
    private var engine: Engine? = null
    private var renderer: Renderer? = null
    private var scene: Scene? = null
    private var fView: View? = null
    private var camera: Camera? = null
    private var swapChain: SwapChain? = null
    private var uiHelper: UiHelper? = null
    private var provider: UbershaderProvider? = null
    private var loader: AssetLoader? = null
    private var resLoader: ResourceLoader? = null
    private var asset: FilamentAsset? = null
    private var sun = 0
    private var ibl: IndirectLight? = null
    private var envTex: Texture? = null
    private var grading: ColorGrading? = null
    private var center = floatArrayOf(0f, 0.8f, 0f)
    private val half = floatArrayOf(1.07f, 0.8f, 2.25f)
    private var steadyHalfU = 0f
    private var steadyDist = 0f

    private var tailgate = 0
    private var hoodNode = 0
    private val hood = Tween(HOOD_MS)
    private var beam = 0
    private var beamShown = true
    private var beamMats: List<MaterialInstance> = emptyList()
    private var platformMats: List<MaterialInstance> = emptyList()
    private val tireMats = Array<List<MaterialInstance>>(NODE_TIRES.size) { emptyList() }
    private var tireAlert: Int? = null
    /** Lastik uyarısının başlangıcı (ns); 0: sonraki karede başlar, -1: nabız bitti, sabit yanar. */
    private var tireStart = -1L
    private var tireLevel = 0f
    private val doorNodes = IntArray(NODE_DOORS.size)
    private val windowNodes = IntArray(NODE_WINDOWS.size)
    // Kapılar ve yan camlar (sıra [NODE_DOORS] / [NODE_WINDOWS]): 0 kapalı … 1 açık, her biri bağımsız hareket eder.
    private val doors = Array(NODE_DOORS.size) { Tween(DOOR_MS) }
    private val windows = Array(NODE_WINDOWS.size) { Tween(WINDOW_MS) }
    private var sunroof = 0
    private var shadeNode = 0
    private val rest = HashMap<Int, FloatArray>()
    private var paintMats: List<MaterialInstance> = emptyList()
    private var plateMats: List<MaterialInstance> = emptyList()
    private var plateTexture: Texture? = null
    private var showBeam = HomeScreenPrefs.headlightBeam(context)
    // Alan olarak tutulur: SharedPreferences dinleyicileri zayıf başvuruyla saklar.
    private val plateListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == LicensePlate.KEY) { applyPlate(); requestFrame() }
    }
    private val beamListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == HomeScreenPrefs.KEY_HEADLIGHT_BEAM) { showBeam = HomeScreenPrefs.headlightBeam(context); requestFrame() }
    }
    private fun plateStore() = context.applicationContext.getSharedPreferences(CarColorPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
    private fun beamStore() = context.applicationContext.getSharedPreferences("launcher_settings", android.content.Context.MODE_PRIVATE)
    private val lampMats = Array<List<MaterialInstance>>(LAMP_KEYS.size) { emptyList() }
    private val emissiveCache = CarMaterialColorCache()

    private val trunkEase = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    private var trunkFrom = 0f
    private var trunkStart = 0L
    private var lastFrameNs = 0L

    /** Zamanla, ease ile hedefe giden açıklık; yarıda gelen ters istek o anki halinden döner. */
    private inner class Tween(private val ms: Float) {
        var value = 0f
            private set
        private var target = 0f
        private var from = 0f
        private var start = 0L

        /** Bir şey değiştiyse true (yeni kare gerekir). */
        fun set(open: Boolean, animate: Boolean): Boolean {
            val t = if (open) 1f else 0f
            if (t == target && (animate || value == t)) return false
            target = t
            if (!animate) value = t else { from = value; start = 0L }
            return true
        }

        /** Kareyi ilerletir; hareket sürüyorsa true. */
        fun step(nanos: Long): Boolean {
            if (value == target) return false
            if (start == 0L) start = nanos
            val f = ((nanos - start) / 1e6f / ms).coerceIn(0f, 1f)
            value = from + (target - from) * trunkEase.getInterpolation(f)
            if (f < 1f) return true
            value = target
            return false
        }
    }

    private var frameQueued = false
    /** Arka plan yüklemesi bu görünüm bağlıyken başlatıldıysa geçerli; ayrılınca artar. */
    private var loadToken = 0
    private var resourcesLoading = false
    private val framePacer = CarFramePacer()
    private val frameCallback = Choreographer.FrameCallback { t ->
        frameQueued = false
        // 60/120 Hz ekranda ara yenilemeler atlanır: sahne en çok 30 FPS çizilir (Tiggo sahnesiyle aynı).
        if (framePacer.shouldRender(t)) doFrame(t) else requestFrame()
    }

    init {
        isOpaque = false
    }

    // ------------------------------------------------------------------------------------------------------------
    // Dışarıya açık durum ([CarStageView] çağırır)

    fun setColor(c: CarColor) {
        paint = c
        applyPaint()
        requestFrame()
    }

    fun setTrunk(open: Boolean, animate: Boolean) {
        val t = if (open) 1f else 0f
        if (t == trunkTarget && (animate || trunk == t)) return
        trunkTarget = t
        if (!animate) trunk = t else { trunkFrom = trunk; trunkStart = 0L }
        requestFrame()
    }

    fun setHood(open: Boolean, animate: Boolean) {
        if (hood.set(open, animate)) requestFrame()
    }

    /** Düşük basınçlı lastik ([TireDecode] sırası, null yok): bir kez yavaş nabız, sonra sabit kehribar. */
    fun setTireAlert(wheel: Int?, animate: Boolean) {
        if (wheel == tireAlert) return
        tireAlert = wheel
        tireStart = if (wheel != null && animate) 0L else -1L
        requestFrame()
    }

    /** Yan kapılar, [NODE_DOORS] sırasıyla (sol ön, sağ ön, sol arka, sağ arka). */
    fun setDoors(open: BooleanArray, animate: Boolean) {
        var changed = false
        for (i in doors.indices) changed = doors[i].set(open[i], animate) or changed
        if (changed) requestFrame()
    }

    /** Yan camlar (açık = inik), [NODE_WINDOWS] sırasıyla. */
    fun setWindows(open: BooleanArray, animate: Boolean) {
        var changed = false
        for (i in windows.indices) changed = windows[i].set(open[i], animate) or changed
        if (changed) requestFrame()
    }

    /** Tavan: perde açıklığı (0 kapalı … 1 açık), ön panel açıklığı, havalandırma. [CarStageView] her tavan karesinde çağırır. */
    fun setRoof(shadeOpen: Float, glassOpen: Float, vent: Boolean) {
        if (shadeOpen == shade && glassOpen == glass && vent == tilt) return
        shade = shadeOpen
        glass = glassOpen
        tilt = vent
        requestFrame()
    }

    /** Dokunulabilir camlar (model uzayında, kapalı konum); model yüklenince dolar. */
    private var glassFaces: List<CarTapProjection.Face> = emptyList()
    /** Yan camların gerçek hattı (glb düğüm extras'ı, düğümün kendi koordinatında); yoksa kutudan dörtgen kullanılır. */
    private var tapOutlines: Map<String, List<FloatArray>> = emptyMap()
    private var tapCamera: CarTapProjection.Camera? = null

    /** (x, y: bu görünümün koordinatı) bir cama ya da tavana geliyorsa hedef ve ekrandaki köşeleri. */
    fun hitGlass(x: Float, y: Float): Pair<GlassTarget, List<FloatArray>>? {
        val c = tapCamera?.takeIf { !failed } ?: return null
        val face = CarTapProjection.hit(c, glassFaces, x, y) ?: return null
        return face.target to (CarTapProjection.outline(c, face) ?: return null)
    }

    /** Balon açılıp kapanırken çağrılır. Kamera kendiliğinden dönmediği için vurgu zaten camın üstünde kalır; kapanınca yeniden çizilir. */
    fun holdView(on: Boolean) {
        if (!on) requestFrame()
    }

    /** Nesnenin dünya kutusu (alt, üst köşe); düğümler yalnız ötelenmiş. */
    private fun worldBox(e: Engine, entity: Int): Pair<FloatArray, FloatArray>? {
        val rm = e.renderableManager
        if (entity == 0 || !rm.hasComponent(entity)) return null
        val box = com.google.android.filament.Box()
        rm.getAxisAlignedBoundingBox(rm.getInstance(entity), box)
        val world = FloatArray(16)
        val tm = e.transformManager
        tm.getWorldTransform(tm.getInstance(entity), world)
        return FloatArray(3) { box.center[it] - box.halfExtent[it] + world[12 + it] } to
            FloatArray(3) { box.center[it] + box.halfExtent[it] + world[12 + it] }
    }

    private fun buildGlassFaces(e: Engine) {
        val faces = ArrayList<CarTapProjection.Face>()
        val tm = e.transformManager
        val world = FloatArray(16)
        for (i in windowNodes.indices) {
            val node = windowNodes[i]
            val line = tapOutlines[NODE_WINDOWS[i]]?.takeIf { node != 0 && tm.hasComponent(node) }?.let {
                tm.getWorldTransform(tm.getInstance(node), world)
                CarTapProjection.transform(world, it)
            }
            val face = line?.let { CarTapProjection.outlineFace(i, it) }
                ?: worldBox(e, node)?.let { CarTapProjection.windowFace(i, it.first, it.second) }
            if (face != null) faces += face
        }
        worldBox(e, sunroof)?.let { (lo, hi) ->
            // Arka sabit cam gövdenin parçası: yüz ön panelden arkaya uzatılır.
            faces += CarTapProjection.roofFace(maxOf(-lo[0], hi[0]) + ROOF_TAP_MARGIN, hi[1], lo[2] - ROOF_TAP_BACK, hi[2] + ROOF_TAP_MARGIN)
        }
        glassFaces = faces
    }

    fun setLights(l: CarLights, animate: Boolean) {
        lights = l
        // Tiggo sahnesiyle aynı politika: tema gece ise far ve park lambası araç verisi olmadan da yanar, fren pedalı izler.
        val lamps = CarLampPolicy.resolve(ThemeMode.read(context), LauncherTheme.night, l)
        lampState = lamps
        lampTarget[LAMP_HEAD] = if (lamps.headlights) 1f else 0f
        lampTarget[LAMP_TAIL] = if (lamps.brake) 1f else if (lamps.tail) TAIL_POSITION else 0f
        if (!animate) lampTarget.copyInto(lampNow)
        requestFrame()
    }

    /** Sinyal düzeyleri (0..1); 2D sahnenin yanıp sönme döngüsünden gelir, iki taraf aynı fazda. */
    fun setTurn(left: Float, right: Float) {
        if (left == turnL && right == turnR) return
        turnL = left
        turnR = right
        requestFrame()
    }

    fun setActive(on: Boolean) {
        active = on
        if (on) requestFrame()
    }

    /**
     * Sürükleme: eşik aşılınca true döner ve araç döner (dokunuş ata görünüme tıklama olarak gitmez); eşik aşılmadıysa false
     * (dokunuş araç detayını açar). Ekran koordinatı kullanılır, araç döndürülmüş görünümde
     * de eksenler sabit kalsın diye.
     */
    fun onDrag(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; lastX = e.rawX; lastY = e.rawY
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop)) dragging = true
                if (dragging) {
                    yaw = (yaw - (e.rawX - lastX) * DRAG_YAW_PER_PX) % 360f
                    pitch = (DEFAULT_PITCH + pitch + (e.rawY - lastY) * DRAG_PITCH_PER_PX).coerceIn(MIN_PITCH, MAX_PITCH) - DEFAULT_PITCH
                    lastX = e.rawX; lastY = e.rawY
                    requestFrame()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                val was = dragging
                dragging = false
                return was
            }
        }
        return dragging
    }

    // ------------------------------------------------------------------------------------------------------------
    // Yaşam döngüsü

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        plateStore().registerOnSharedPreferenceChangeListener(plateListener)
        beamStore().registerOnSharedPreferenceChangeListener(beamListener)
        showBeam = HomeScreenPrefs.headlightBeam(context)
        if (failed) return
        val token = ++loadToken
        // Dosya okuma ve dokunma hattı ayrıştırma ana iş parçacığını bekletmesin.
        LOAD_IO.runSafely {
            val prepared = runCatching { prepare(context, assetPath) }
            post {
                if (token != loadToken || !isAttachedToWindow) return@post
                prepared.fold({ start(it) }, { fail(it) })
            }
        }
    }

    private fun start(p: Prepared) {
        try {
            setUp(p)
        } catch (t: Throwable) {
            fail(t)
        }
    }

    private fun fail(t: Throwable) {
        LLog.i("Car3D", "3D araç kurulamadı, 2D çizime dönülüyor: $t")
        tearDown()
        failed = true
        visibility = GONE
        onFailed?.invoke()
    }

    override fun onDetachedFromWindow() {
        loadToken++ // arka plandaki yükleme sonucu artık kurulmaz
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        frameQueued = false
        plateStore().unregisterOnSharedPreferenceChangeListener(plateListener)
        beamStore().unregisterOnSharedPreferenceChangeListener(beamListener)
        tearDown()
        super.onDetachedFromWindow()
    }

    private fun setUp(p: Prepared) {
        ensureNative()
        // Yalnız değişince çizildiği için gölgelendiriciler eşzamanlı derlenir: koşut derlemede hazır olmayan parça atlanır
        // ve yeni bir olay gelmezse araç ekranda hiç belirmez.
        val e = Engine.Builder().config(Engine.Config().apply { disableParallelShaderCompile = true }).build()
        engine = e
        renderer = e.createRenderer().apply {
            clearOptions = clearOptions.apply { clear = true; clearColor = floatArrayOf(0f, 0f, 0f, 0f) }
        }
        val sc = e.createScene()
        scene = sc
        val cam = e.createCamera(EntityManager.get().create()).apply { setExposure(16f, 1f / 125f, EXPOSURE_ISO) }
        camera = cam
        fView = e.createView().apply {
            scene = sc
            camera = cam
            blendMode = View.BlendMode.TRANSLUCENT
            antiAliasing = View.AntiAliasing.NONE
            multiSampleAntiAliasingOptions = multiSampleAntiAliasingOptions.apply { enabled = true; sampleCount = 2 } // Tiggo sahnesiyle aynı
            bloomOptions = bloomOptions.apply { enabled = true; strength = 0.095f; resolution = 360; threshold = true; highlight = 100f }
            ambientOcclusionOptions = ambientOcclusionOptions.apply { enabled = false }
            dynamicResolutionOptions = dynamicResolutionOptions.apply { enabled = false }
        }

        // Işık düzeni: koyu stüdyoda keskin ışık şeritleri boyayı parlatır. Modelin burnu +Z olduğundan ortam ve güneş yönü
        // 90 derece çevrilir.
        val night = LauncherTheme.night
        sun = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(1f, 1f, 1f).intensity(if (night) 110_000f else 100_000f).direction(0.45f, -0.78f, -0.42f)
            .castShadows(false).build(e, sun)
        sc.addEntity(sun)
        val env = studioEnvironment(e)
        envTex = env
        val gain = if (night) 1.0f else 0.80f
        val bands = floatArrayOf(0.78f, 0.32f, 0.10f, 0.09f, 0.04f, 0.03f, 0.17f, 0.03f, 0.05f)
        ibl = IndirectLight.Builder().reflections(env)
            .irradiance(3, FloatArray(bands.size * 3) { bands[it / 3] * gain })
            .rotation(floatArrayOf(0f, 0f, 1f, 0f, 1f, 0f, -1f, 0f, 0f))
            .intensity(if (night) 36_000f else 34_000f).build(e)
        sc.indirectLight = ibl

        // Model
        val bytes = p.bytes
        tapOutlines = p.outlines
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes)
        buf.flip()
        val prov = UbershaderProvider(e)
        provider = prov
        val ld = AssetLoader(e, prov, EntityManager.get())
        loader = ld
        val rl = ResourceLoader(e)
        resLoader = rl
        val a = ld.createAsset(buf) ?: error("glb okunamadı")
        asset = a
        // Dokular Filament iş parçacıklarında çözülür; kare döngüsü [finishLoad] ile bitirir. Araç sahneye ancak
        // yükleme bitince eklenir (yarı dokulu araç görünmez).
        check(rl.asyncBeginLoad(a)) { "glb kaynakları yüklenemedi" }
        resourcesLoading = true
        fitBounds(e, a)

        hoodNode = a.getFirstEntityByName(NODE_HOOD)
        beam = a.getFirstEntityByName(NODE_BEAM)
        beamShown = true
        tailgate = a.getFirstEntityByName(NODE_TAILGATE)
        sunroof = a.getFirstEntityByName(NODE_SUNROOF)
        shadeNode = a.getFirstEntityByName(NODE_SHADE)
        for (i in NODE_DOORS.indices) doorNodes[i] = a.getFirstEntityByName(NODE_DOORS[i])
        for (i in NODE_WINDOWS.indices) windowNodes[i] = a.getFirstEntityByName(NODE_WINDOWS[i])
        buildGlassFaces(e) // pozlar uygulanmadan: camlar kapalı yerinde
        val tm = e.transformManager
        for (n in intArrayOf(tailgate, hoodNode, sunroof, shadeNode) + doorNodes + windowNodes) {
            if (n == 0) continue
            val m = FloatArray(16)
            tm.getTransform(tm.getInstance(n), m)
            rest[n] = m
        }
        val mats = a.instance.materialInstances.toList()
        paintMats = mats.filter { it.name == MAT_PAINT }
        plateMats = mats.filter { it.name == MAT_PLATE }
        applyPlate()
        for (i in LAMP_KEYS.indices) lampMats[i] = mats.filter { it.name in LAMP_KEYS[i] }
        LLog.i("Car3D", "model yüklendi: ${bytes.size / 1024} KB, ${a.entities.size} öğe, boya=${paintMats.size}, " +
            "bagaj=${tailgate != 0}, kapı=${doorNodes.count { it != 0 }}, cam=${windowNodes.count { it != 0 }}, tavan=${sunroof != 0}, perde=${shadeNode != 0}")
        beamMats = mats.filter { it.name.startsWith(MAT_BEAM) }
        platformMats = mats.filter { it.name.startsWith(MAT_PLATFORM) }
        for (i in NODE_TIRES.indices) tireMats[i] = mats.filter { it.name == NODE_TIRES[i] }
        // Gündüz temasında platform açık gri (doku gece tonunda).
        if (!LauncherTheme.night) for (m in platformMats) m.setParameter("baseColorFactor", DAY_PLATFORM, DAY_PLATFORM, DAY_PLATFORM, 1f)
        applyPaint()

        val ui = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
        uiHelper = ui
        ui.isOpaque = false
        ui.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                val eng = engine ?: return
                swapChain?.let { eng.destroySwapChain(it) }
                swapChain = eng.createSwapChain(surface, ui.swapChainFlags)
                requestFrame()
            }

            override fun onDetachedFromSurface() {
                val eng = engine ?: return
                swapChain?.let { eng.destroySwapChain(it); eng.flushAndWait() }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                // Yüzey kurulumdan önce hazırsa UiHelper.attachTo burayı 0×0 ile çağırır (desired size verilmedi):
                // görünüm boyutuna düşülür, yoksa görünüm alanı 0 kalır ve araç hiç çizilmez.
                applyViewport(width, height)
                requestFrame()
            }
        }
        ui.attachTo(this)
    }

    private fun applyViewport(w: Int = width, h: Int = height) {
        val vw = if (w > 0) w else width
        val vh = if (h > 0) h else height
        if (vw > 0 && vh > 0) fView?.viewport = Viewport(0, 0, vw, vh)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (fView != null) {
            applyViewport(w, h)
            requestFrame()
        }
    }

    private fun tearDown() {
        val e = engine ?: return
        uiHelper?.detach()
        uiHelper = null
        if (resourcesLoading) resLoader?.asyncCancelLoad()
        resourcesLoading = false
        asset?.let { a -> scene?.removeEntities(a.entities); loader?.destroyAsset(a) }
        asset = null
        resLoader?.destroy(); resLoader = null
        emissiveCache.clear()
        framePacer.reset()
        loader?.destroy(); loader = null
        provider?.let { it.destroyMaterials(); it.destroy() }; provider = null
        ibl?.let { e.destroyIndirectLight(it) }; ibl = null
        plateTexture?.let { e.destroyTexture(it) }; plateTexture = null
        envTex?.let { e.destroyTexture(it) }; envTex = null
        grading?.let { e.destroyColorGrading(it) }; grading = null
        if (sun != 0) { e.destroyEntity(sun); EntityManager.get().destroy(sun); sun = 0 }
        swapChain?.let { e.destroySwapChain(it) }; swapChain = null
        renderer?.let { e.destroyRenderer(it) }; renderer = null
        fView?.let { e.destroyView(it) }; fView = null
        scene?.let { e.destroyScene(it) }; scene = null
        camera?.let { val ent = it.entity; e.destroyCameraComponent(ent); EntityManager.get().destroy(ent) }; camera = null
        paintMats = emptyList()
        plateMats = emptyList()
        for (i in lampMats.indices) lampMats[i] = emptyList()
        rest.clear()
        tailgate = 0; sunroof = 0; shadeNode = 0; hoodNode = 0; beam = 0
        beamMats = emptyList(); platformMats = emptyList()
        for (i in tireMats.indices) tireMats[i] = emptyList()
        doorNodes.fill(0); windowNodes.fill(0)
        e.destroy()
        engine = null
    }

    // ------------------------------------------------------------------------------------------------------------
    // Kare

    private fun requestFrame() {
        if (frameQueued || engine == null) return
        frameQueued = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    /** Asenkron doku yüklemesini ilerletir; bitince kaynak verisi bırakılır ve araç sahneye eklenir. */
    private fun finishLoad(): Boolean {
        val rl = resLoader ?: return true
        val a = asset ?: return true
        rl.asyncUpdateLoad()
        if (rl.asyncGetLoadProgress() < 1f) return false
        a.releaseSourceData()
        rl.destroy()
        resLoader = null
        resourcesLoading = false
        scene?.addEntities(a.entities)
        return true
    }

    private fun doFrame(nanos: Long) {
        val e = engine ?: return
        if (resourcesLoading && !finishLoad()) { requestFrame(); return }
        val dt = if (lastFrameNs == 0L) 0.016f else ((nanos - lastFrameNs) / 1e9f).coerceIn(0f, 0.1f)
        lastFrameNs = nanos
        var more = false

        // Bagaj (zamanla, ease)
        if (trunk != trunkTarget) {
            if (trunkStart == 0L) trunkStart = nanos
            val f = ((nanos - trunkStart) / 1e6f / TRUNK_MS).coerceIn(0f, 1f)
            trunk = trunkFrom + (trunkTarget - trunkFrom) * trunkEase.getInterpolation(f)
            if (f >= 1f) { trunk = trunkTarget; trunkStart = 0L } else more = true
        }
        for (t in doors) more = t.step(nanos) or more
        for (t in windows) more = t.step(nanos) or more
        more = hood.step(nanos) or more
        more = stepTire(nanos) or more
        // Lambalar
        for (i in lampNow.indices) {
            val d = lampTarget[i] - lampNow[i]
            if (abs(d) > 0.002f) {
                val tau = if (d > 0) LAMP_IN_S else LAMP_OUT_S
                lampNow[i] += d * (1f - exp(-dt / tau))
                more = true
            } else lampNow[i] = lampTarget[i]
        }


        applyPose(e)
        applyLamps()
        applyBeam()
        applyTires()
        updateCamera()

        val sc = swapChain
        val r = renderer
        val v = fView
        var skipped = false
        if (sc != null && r != null && v != null) {
            if (r.beginFrame(sc, nanos)) {
                r.render(v)
                r.endFrame()
            } else skipped = true // GPU geride: bu durum çizilene dek yeniden denenir
        }
        if (more || dragging || skipped) requestFrame() else lastFrameNs = 0L
    }

    private val tmp = FloatArray(16)
    private val out = FloatArray(16)

    private fun applyPose(e: Engine) {
        val tm = e.transformManager
        rest[tailgate]?.let { r ->
            Matrix.setRotateM(tmp, 0, TRUNK_DEG * trunk, 1f, 0f, 0f)
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(tailgate), out)
        }
        rest[hoodNode]?.let { r ->
            // Menteşe arkada; burun yukarı kalkar.
            Matrix.setRotateM(tmp, 0, -HOOD_DEG * hood.value, 1f, 0f, 0f)
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(hoodNode), out)
        }
        for (i in doorNodes.indices) rest[doorNodes[i]]?.let { r ->
            // Menteşe önde, dikey eksen; sol kapılar +X'e, sağ kapılar -X'e açılır.
            val side = if (i % 2 == 0) -1f else 1f
            Matrix.setRotateM(tmp, 0, side * DOOR_DEG * doors[i].value, 0f, 1f, 0f)
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(doorNodes[i]), out)
        }
        for (i in windowNodes.indices) rest[windowNodes[i]]?.let { r ->
            // Cam kapının içine, dış sacın arkasına iner (kapının çocuğu: kapıyla birlikte döner).
            Matrix.setIdentityM(tmp, 0)
            Matrix.translateM(tmp, 0, 0f, -WINDOW_DROP * windows[i].value, 0f)
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(windowNodes[i]), out)
        }
        rest[sunroof]?.let { r ->
            Matrix.setIdentityM(tmp, 0)
            // Ön panel önce biraz kalkar, sonra arkaya kayar (glTF: arka -Z).
            val lift = SUNROOF_LIFT * min(1f, glass * 6f) + if (tilt) SUNROOF_LIFT else 0f
            Matrix.translateM(tmp, 0, 0f, lift, -SUNROOF_TRAVEL * glass)
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(sunroof), out)
        }
        rest[shadeNode]?.let { r ->
            Matrix.setIdentityM(tmp, 0)
            Matrix.scaleM(tmp, 0, 1f, 1f, max(0.02f, 1f - shade))
            Matrix.multiplyMM(out, 0, r, 0, tmp, 0)
            tm.setTransform(tm.getInstance(shadeNode), out)
        }
    }

    private fun applyPaint() {
        val c = PAINT_LINEAR[paint] ?: return
        for (m in paintMats) {
            m.setParameter("baseColorFactor", (c[0] * PAINT_GAIN).coerceAtMost(1f), (c[1] * PAINT_GAIN).coerceAtMost(1f),
                (c[2] * PAINT_GAIN).coerceAtMost(1f), 1f)
            // Tiggo modellerindeki gibi pürüzsüz boya ve vernik.
            if (m.material.hasParameter("roughnessFactor")) m.setParameter("roughnessFactor", PAINT_ROUGHNESS)
            if (m.material.hasParameter("clearCoatRoughnessFactor")) m.setParameter("clearCoatRoughnessFactor", 0.07f)
        }
    }

    /** Plaka yazısı (Ana ekran ayarı) iki plaka yüzeyine dokunur; boşsa yalnız TR şeritli boş plaka. */
    private fun applyPlate() {
        val e = engine ?: return
        if (plateMats.isEmpty()) return
        val bitmap = LicensePlate.bitmap(context)
        val texture = plateTexture ?: Texture.Builder().width(bitmap.width).height(bitmap.height).levels(0xff)
            .sampler(Texture.Sampler.SAMPLER_2D).format(Texture.InternalFormat.SRGB8_A8).build(e).also { plateTexture = it }
        com.google.android.filament.android.TextureHelper.setBitmap(e, texture, 0, bitmap)
        texture.generateMipmaps(e)
        val sampler = com.google.android.filament.TextureSampler(
            com.google.android.filament.TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
            com.google.android.filament.TextureSampler.MagFilter.LINEAR,
            com.google.android.filament.TextureSampler.WrapMode.CLAMP_TO_EDGE)
        sampler.anisotropy = 8f
        for (m in plateMats) m.setParameter("baseColorMap", texture, sampler)
    }

    private fun applyLamps() {
        emit(LAMP_HEAD, WHITE, lampNow[LAMP_HEAD] * HEAD_LEVEL)
        // Gündüz farı her zaman hafif yanar; o taraf sinyal verirken kehribar.
        emitSide(LAMP_DRL_L, turnL, DRL_LEVEL)
        emitSide(LAMP_DRL_R, turnR, DRL_LEVEL)
        emitSide(LAMP_MIRROR_L, turnL, 0f)
        emitSide(LAMP_MIRROR_R, turnR, 0f)
        val tail = lampNow[LAMP_TAIL]
        emit(LAMP_TAIL, RED, tail * TAIL_LEVEL)
        emit(LAMP_HMSL, RED, if (lampState.brake) lampNow[LAMP_TAIL] * TAIL_LEVEL else 0f)
        // Yan stoplar sinyalde kehribar
        emitSide(LAMP_TAIL_L, turnL, 0f, base = RED, baseLevel = tail * TAIL_LEVEL)
        emitSide(LAMP_TAIL_R, turnR, 0f, base = RED, baseLevel = tail * TAIL_LEVEL)
    }

    private fun emitSide(i: Int, turn: Float, drl: Float, base: FloatArray = WHITE, baseLevel: Float = drl) {
        if (turn > 0.001f) emit(i, AMBER, turn * TURN_LEVEL) else emit(i, base, baseLevel)
    }

    private fun emit(i: Int, c: FloatArray, level: Float) {
        for (m in lampMats[i]) setEmissive(m, c[0] * level, c[1] * level, c[2] * level)
    }

    /** Her karede çağrılır: değer değişmediyse JNI çağrısı yapılmaz ([CarMaterialColorCache]). */
    private fun setEmissive(m: MaterialInstance, r: Float, g: Float, b: Float) {
        if (emissiveCache.matches(m, r, g, b)) return
        m.setParameter("emissiveFactor", r, g, b)
        emissiveCache.remember(m, r, g, b)
    }

    /** Huzme far düzeyiyle belirir; sönükken çizimden çıkar. */
    private fun applyBeam() {
        val level = lampNow[LAMP_HEAD]
        val show = level > 0.004f && showBeam
        if (beam != 0 && show != beamShown) {
            if (show) scene?.addEntity(beam) else scene?.removeEntity(beam)
            beamShown = show
        }
        if (!show) return
        val a = level * if (LauncherTheme.night) 1f else DAY_BEAM
        for (m in beamMats) m.setParameter("baseColorFactor", 1f, 1f, 1f, a)
    }

    private fun stepTire(nanos: Long): Boolean {
        if (tireAlert == null) { tireLevel = 0f; return false }
        if (tireStart < 0L) { tireLevel = 1f; return false }
        if (tireStart == 0L) tireStart = nanos
        val f = (nanos - tireStart) / 1e6f / TIRE_PULSE_MS
        if (f >= 1f) { tireStart = -1L; tireLevel = 1f; return false }
        // yanar, bir kez kısılır, tekrar yanar
        tireLevel = when {
            f < 1f / 3 -> f * 3f
            f < 2f / 3 -> 1f - (f * 3f - 1f) * (1f - TIRE_PULSE_LOW)
            else -> TIRE_PULSE_LOW + (f * 3f - 2f) * (1f - TIRE_PULSE_LOW)
        }
        return true
    }

    private fun applyTires() {
        for (i in tireMats.indices) {
            val l = if (i == tireAlert) tireLevel * TIRE_LEVEL else 0f
            for (m in tireMats[i]) setEmissive(m, AMBER[0] * l, AMBER[1] * l, AMBER[2] * l)
        }
    }

    /** Kadraj yalnız araca göre: platform ve huzme sınır kutusuna katılmaz. */
    private fun fitBounds(e: Engine, a: FilamentAsset) {
        val rm = e.renderableManager
        val tm = e.transformManager
        val lo = floatArrayOf(1e9f, 1e9f, 1e9f)
        val hi = floatArrayOf(-1e9f, -1e9f, -1e9f)
        val box = com.google.android.filament.Box()
        val world = FloatArray(16)
        val skip = intArrayOf(a.getFirstEntityByName(NODE_PLATFORM), a.getFirstEntityByName(NODE_BEAM))
        for (ent in a.entities) {
            if (ent in skip || !rm.hasComponent(ent)) continue
            rm.getAxisAlignedBoundingBox(rm.getInstance(ent), box)
            // Düğümler yalnız ötelenmiş (ölçek / dönüş yok): dünya kutusu = yerel kutu + öteleme.
            tm.getWorldTransform(tm.getInstance(ent), world)
            for (k in 0 until 3) {
                lo[k] = min(lo[k], box.center[k] - box.halfExtent[k] + world[12 + k])
                hi[k] = max(hi[k], box.center[k] + box.halfExtent[k] + world[12 + k])
            }
        }
        for (k in 0 until 3) {
            center[k] = (lo[k] + hi[k]) / 2f
            half[k] = (hi[k] - lo[k]) / 2f
        }
        steadyHalfU = 0f
    }

    /**
     * Bu bakış açısında aracın yatayda [halfU] içinde kalacağı en yakın kamera uzaklığı. Ayak izi köşeleri yuvarlatılmış
     * dikdörtgen (süper elips) sayılır: kutu köşeleri boş olduğundan kutuyla hesap aracı gereksiz küçültür.
     */
    private fun fitDistance(yr: Double, pr: Double, halfU: Float): Float {
        var need = 0.0
        for (i in 0 until FIT_SAMPLES) {
            val t = 2.0 * Math.PI * i / FIT_SAMPLES
            val x = half[0] * sign(cos(t)) * sqrt(abs(cos(t)))
            val z = half[2] * sign(sin(t)) * sqrt(abs(sin(t)))
            val across = abs(x * cos(yr) - z * sin(yr))
            for (y in floatArrayOf(-half[1] * 0.5f, 0f)) { // en geniş bant: tampon ve çamurluk yüksekliği
                val toward = x * cos(pr) * sin(yr) + y * sin(pr) + z * cos(pr) * cos(yr)
                need = max(need, across / halfU + toward)
            }
        }
        return need.toFloat()
    }

    /**
     * Her dönüş açısında aracı [halfU] içinde tutan en yakın sabit kamera uzaklığı (araç boyu görünüm genişliğine göre;
     * yükseklik yalnız taşma payı). En alçak bakış en geniş yeri verir.
     */
    private fun steadyDistance(halfU: Float): Float {
        if (halfU != steadyHalfU) {
            val pr = Math.toRadians(MIN_PITCH.toDouble())
            var d = 0f
            for (deg in 0 until 360 step YAW_STEP) d = max(d, fitDistance(Math.toRadians(deg.toDouble()), pr, halfU))
            steadyHalfU = halfU
            steadyDist = d
        }
        return steadyDist
    }

    private fun updateCamera() {
        val cam = camera ?: return
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val aspect = w.toDouble() / h
        cam.setProjection(FOV_DEG, aspect, 0.1, 50.0, Camera.Fov.VERTICAL)
        val halfV = tan(Math.toRadians(FOV_DEG / 2.0)).toFloat()
        val halfU = halfV * aspect.toFloat()
        val yr = Math.toRadians((DEFAULT_YAW + yaw).toDouble())
        val pr = Math.toRadians((DEFAULT_PITCH + pitch).toDouble())
        // Uzaklık bakıştan bağımsız: araç döndürülürken büyüyüp küçülmez.
        val dist = steadyDistance(halfU * EDGE)
        val cx = center[0].toDouble()
        val cy = center[1].toDouble() - 0.05
        val cz = center[2].toDouble()
        val ex = cx + dist * cos(pr) * sin(yr)
        val ey = cy + dist * sin(pr)
        val ez = cz + dist * cos(pr) * cos(yr)
        cam.lookAt(ex, ey, ez, cx, cy, cz, 0.0, 1.0, 0.0)
        tapCamera = CarTapProjection.Camera(floatArrayOf(ex.toFloat(), ey.toFloat(), ez.toFloat()),
            floatArrayOf(cx.toFloat(), cy.toFloat(), cz.toFloat()), FOV_DEG, w, h)
    }

    companion object {
        const val NODE_TAILGATE = "Tailgate"
        const val NODE_HOOD = "Hood"
        const val NODE_PLATFORM = "Platform"
        const val NODE_BEAM = "Beam"
        const val MAT_PLATFORM = "Platform_"
        const val MAT_BEAM = "Beam_"
        /** Lastik malzemeleri, [TireDecode] sırasıyla. */
        val NODE_TIRES = arrayOf("Tire_FL", "Tire_FR", "Tire_RL", "Tire_RR")
        const val NODE_SUNROOF = "SunroofGlass"
        const val NODE_SHADE = "Shade"
        /** Sol ön, sağ ön, sol arka, sağ arka (çift sıra sol). */
        val NODE_DOORS = arrayOf("DoorFL", "DoorFR", "DoorRL", "DoorRR")
        val NODE_WINDOWS = arrayOf("GlassFL", "GlassFR", "GlassRL", "GlassRR")
        const val MAT_PAINT = "CarPaint"
        const val MAT_PLATE = "NumberPlate"

        private const val LAMP_HEAD = 0
        private const val LAMP_DRL_L = 1
        private const val LAMP_DRL_R = 2
        private const val LAMP_MIRROR_L = 3
        private const val LAMP_MIRROR_R = 4
        private const val LAMP_TAIL = 5
        private const val LAMP_TAIL_L = 6
        private const val LAMP_TAIL_R = 7
        private const val LAMP_HMSL = 8
        /** Lamba malzeme adları; [LAMP_TAIL] bagajdaki orta şerittir, [LAMP_HMSL] gövdededir. */
        private val LAMP_KEYS = arrayOf(
            setOf("Lamp_Head_L", "Lamp_Head_R"),
            setOf("Lamp_Drl_L"), setOf("Lamp_Drl_R"),
            setOf("Lamp_Mirror_L"), setOf("Lamp_Mirror_R"),
            setOf("Lamp_TailCenter"),
            setOf("Lamp_Tail_L"), setOf("Lamp_Tail_R"),
            setOf("Lamp_Hmsl"),
        )

        private val WHITE = floatArrayOf(1f, 0.97f, 0.92f)
        private val RED = floatArrayOf(1f, 0.0f, 0.0f)
        private val AMBER = floatArrayOf(1f, 0.30f, 0.0f)
        private const val HEAD_LEVEL = 8f
        private const val DRL_LEVEL = 3f
        /** Frende stop parlak ve parlamalı (park lambası 2, fren 18; bu modelin stop şeridi ince, düşük değerde fren anı fark edilmiyordu). */
        private const val TAIL_LEVEL = 18f
        private const val TURN_LEVEL = 6f
        /** Farla birlikte stoplar hafif yanar (park lambası, düzey 2), frende tam. */
        private const val TAIL_POSITION = 2f / 18f
        private const val LAMP_IN_S = 0.06f
        private const val LAMP_OUT_S = 0.18f

        /** Sahne aydınlığı: kamera duyarlılığı, güneş (lux) ve ortam ışığı. */
        private const val EXPOSURE_ISO = 100f
        private const val PAINT_GAIN = 1.12f
        private const val PAINT_ROUGHNESS = 0.10f

        private const val HOOD_DEG = 42f
        private const val HOOD_MS = 1300f
        private const val TIRE_PULSE_MS = 1800f
        private const val TIRE_PULSE_LOW = 0.35f
        private const val TIRE_LEVEL = 1.6f
        private const val DAY_PLATFORM = 3.2f
        private const val DAY_BEAM = 0.8f
        private const val TRUNK_DEG = 62f
        private const val TRUNK_MS = 1600f
        private const val DOOR_DEG = 55f
        private const val DOOR_MS = 1100f
        private const val WINDOW_DROP = 0.41f
        private const val WINDOW_MS = 2200f
        private const val SUNROOF_TRAVEL = 0.52f
        private const val SUNROOF_LIFT = 0.03f
        /** Tavan dokunma yüzünün ön panel kutusuna eklediği paylar (m). */
        private const val ROOF_TAP_MARGIN = 0.1f
        private const val ROOF_TAP_BACK = 0.9f

        /** Varsayılan bakış: sol ön çapraz (burun solda), hafif yukarıdan. */
        private const val DEFAULT_YAW = -38f
        private const val DEFAULT_PITCH = 11f
        private const val MIN_PITCH = 6f
        private const val MAX_PITCH = 55f
        private const val DRAG_YAW_PER_PX = 0.35f
        private const val DRAG_PITCH_PER_PX = 0.25f
        private const val FOV_DEG = 28.0
        /** 3D görüntü [CarStageView] kutusunun dışına bu oranda taşar (kutunun kısa kenarına göre, iki yandan); dokunuş kutuda kalır. */
        const val OVERFLOW = 0.45f
        /**
         * [fitDistance]'a verilen yarım görünüm genişliği payı (büyük = büyük araç). Dikey ekranda tam dönüşte ölçüldü:
         * en geniş açıda iki yanda yaklaşık %1 boşluk kalır; daha büyüğü burnu görünüm kenarında keser.
         */
        private const val EDGE = 0.975f
        private const val FIT_SAMPLES = 48
        private const val YAW_STEP = 3

        /** Boya renkleri (doğrusal RGB); seçicideki [CarColor.swatch] tonlarının araç boyası karşılığı. */
        private val PAINT_LINEAR: Map<CarColor, FloatArray> = CarColor.values().associateWith { c ->
            val s = when (c) {
                CarColor.BEYAZ -> 0xFFEDEBE6.toInt()
                CarColor.SIYAH -> 0xFF15171A.toInt()
                CarColor.GRAFIT -> 0xFF44484E.toInt()
                CarColor.GUMUS -> 0xFFB4B8BE.toInt()
                CarColor.KIRMIZI -> 0xFF9E1C22.toInt()
                CarColor.MAVI -> 0xFF22408F.toInt()
                else -> c.rasterColor.swatch
            }
            floatArrayOf(lin((s shr 16) and 0xFF), lin((s shr 8) and 0xFF), lin(s and 0xFF))
        }

        private fun lin(v: Int): Float {
            val c = v / 255f
            return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        }

        @Volatile private var nativeReady = false

        /** Arka planda okunan model: ham glb ve camların dokunma hattı. */
        private class Prepared(val bytes: ByteArray, val outlines: Map<String, List<FloatArray>>)

        /** Dokunma hattı modele bağlı, bir kez ayrıştırılır; glb baytları bellekte tutulmaz (kurulumda yeniden okunur). */
        private val OUTLINES = java.util.concurrent.ConcurrentHashMap<String, Map<String, List<FloatArray>>>()
        private val LOAD_IO = LauncherIo.serial()

        private fun prepare(context: Context, path: String): Prepared {
            val bytes = context.assets.open(path).use { it.readBytes() }
            return Prepared(bytes, OUTLINES.getOrPut(path) { CarTapProjection.tapOutlines(bytes) })
        }

        private fun ensureNative() {
            if (nativeReady) return
            Filament.init()
            Gltfio.init()
            nativeReady = true
        }

        /**
         * Yumuşak stüdyo ortamı (küp harita, 64 px yüz): koyu zemin, açık gri gökyüzü degradesi ve tepede iki uzun ışık
         * kutusu. Boya ve camda yansıma çizgisi verir; ön filtreli mip'ler Filament'te üretilir.
         */
        /** Stüdyo yansıma küpü: koyu kubbe, tavan ve yanlarda iki dar ışık şeridi. */
        private fun studioEnvironment(e: Engine): Texture {
            val levels = 6
            val base = 64
            val tex = Texture.Builder().width(base).height(base).levels(levels)
                .sampler(Texture.Sampler.SAMPLER_CUBEMAP).format(Texture.InternalFormat.RGBA8).build(e)
            for (level in 0 until levels) {
                val size = (base shr level).coerceAtLeast(1)
                val faceBytes = size * size * 4
                val buf = ByteBuffer.allocateDirect(faceBytes * 6)
                val blur = level.toFloat() / (levels - 1)
                for (face in 0 until 6) for (y in 0 until size) {
                    val v = if (size > 1) y.toFloat() / (size - 1) * 2f - 1f else 0f
                    for (x in 0 until size) {
                        val u = if (size > 1) x.toFloat() / (size - 1) * 2f - 1f else 0f
                        val d = ((abs(u) - 0.43f) / (0.16f + blur * 0.18f))
                        val strip = exp(-d * d)
                        val lum = when (face) {
                            2 -> 0.085f + 0.80f * strip
                            3 -> 0.025f + 0.025f * blur
                            else -> 0.085f + 0.86f * strip * ((1f - v) * 0.5f).coerceIn(0.15f, 1f)
                        }
                        val c = (lum.coerceIn(0f, 1f) * 255f).toInt().toByte()
                        buf.put(c); buf.put(c); buf.put(c); buf.put(255.toByte())
                    }
                }
                buf.flip()
                tex.setImage(e, level, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE),
                    IntArray(6) { it * faceBytes })
            }
            return tex
        }
    }
}
