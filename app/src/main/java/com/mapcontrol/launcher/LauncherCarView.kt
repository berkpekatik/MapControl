package com.mapcontrol.launcher

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** Shared launcher 3D scene with a raster fallback and independent model preferences. */
internal class LauncherCarView(context: Context) : FrameLayout(context) {
    val model = CarModel.active
    val is3d: Boolean get() = scene != null
    private var scene: Car3DStageView? = null
    private var art: CarStageView? = null
    private var disposed = false
    private var openParts: Set<CarPart> = emptySet()
    private var windows: List<BodyPart> = emptyList()
    private var sunroof = false
    private var roof: RoofState? = null
    private var lights = CarLights.OFF
    private var tireAlerts: Set<Int> = emptySet()
    private var fuelCapOpen = false
    private var engineAlert = false
    private var floorReflection = false
    private var active = false
    private val content: View get() = scene ?: art!!
    init {
        clipChildren = false
        clipToPadding = false
        if (HomeScreenPrefs.model3d(context, model)) {
            try {
                scene = Car3DStageView(context).also { it.onLoadFailed = { showRasterFallback() } }
            } catch (error: LinkageError) {
                android.util.Log.e("LauncherCarView", "3D renderer unavailable; using raster fallback", error)
            }
        }
        if (scene == null) art = CarStageView(context, allow3d = true)
        installContent()
    }

    private fun installContent() {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        content.setOnClickListener { performClick() }
    }

    private fun showRasterFallback() {
        if (disposed || art != null) return
        val failed = scene ?: return
        failed.onLoadFailed = null
        try {
            failed.destroy()
        } catch (error: Exception) {
            android.util.Log.e("LauncherCarView", "Failed to release 3D renderer", error)
        }
        removeView(failed)
        scene = null
        art = CarStageView(context).also {
            it.flatAlpha = flatAlpha
            it.onAnimatingChanged = onAnimatingChanged
            it.onGlassTap = onGlassTap
            it.setOpen(openParts, false)
            it.setGlass(windows, sunroof, false)
            it.setRoof(roof, false)
            it.setLights(lights)
            it.setTireAlert(tireAlerts.firstOrNull())
            it.setPartAlerts(fuelCapOpen, engineAlert)
            it.setFloorReflection(floorReflection)
            it.setActive(active)
        }
        installContent()
        requestLayout()
        onFallbackToRaster?.invoke()
    }

    /** Jaecoo 7 3D katmanı ([Car3DLayer]) çiziliyor mu; [is3d] Tiggo 7/8 sahnesidir, yerleşimi ayrıdır. */
    val isLayer3d: Boolean get() = art?.is3d == true
    var onRender2d: (() -> Unit)? = null
        set(value) { field = value; art?.onRender2d = value }
    internal var onGlassTap: ((GlassTarget, List<FloatArray>, Float, Float) -> Unit)? = null
        set(value) { field = value; art?.onGlassTap = value; scene?.onGlassTap = value }
    fun holdView(on: Boolean) { art?.holdView(on) }
    var onFallbackToRaster: (() -> Unit)? = null
    var onAnimatingChanged: ((Boolean) -> Unit)? = null
        set(value) { field = value; scene?.onAnimatingChanged = value; art?.onAnimatingChanged = value }
    var flatAlpha: Boolean = false
        set(value) { field = value; art?.flatAlpha = value }
    override fun hasOverlappingRendering(): Boolean = !flatAlpha
    /** Ana ekranda tam sahneye yayılan 3D (yalnız Jaecoo 7, [Car3DStageView.setStageFrame]); kenarlarda kesilme olmaz. */
    val isStage3d: Boolean get() = scene?.model == CarModel.JAECOO7
    fun setStageFrame(refHeight: Int, shiftX: Float, shiftY: Float, touch: android.graphics.Rect?) =
        scene?.setStageFrame(refHeight, shiftX, shiftY, touch)
    fun widthFor(w: Int) = scene?.widthFor(w) ?: art!!.widthFor(w)
    fun heightFor(w: Int) = scene?.heightFor(w) ?: art!!.heightFor(w)
    fun carLeft(w: Int) = scene?.carLeft(w) ?: art!!.carLeft(w)
    fun carTop(w: Int) = scene?.carTop(w) ?: art!!.carTop(w)
    fun setOpen(parts: Set<CarPart>, animate: Boolean) { openParts = parts.toSet(); scene?.setOpen(parts, animate); art?.setOpen(parts, animate) }
    fun setGlass(windows: List<BodyPart>, sunroof: Boolean, animate: Boolean) { this.windows = windows.toList(); this.sunroof = sunroof; scene?.setGlass(windows, animate); art?.setGlass(windows, sunroof, animate) }
    fun setRoof(roof: RoofState?, animate: Boolean) { this.roof = roof; scene?.setRoof(roof, animate); art?.setRoof(roof, animate) }
    fun setLights(lights: CarLights) { this.lights = lights; scene?.setLights(lights); art?.setLights(lights) }
    fun setSpeed(speed: Int?) { scene?.setSpeed(speed) }
    fun setTireAlerts(wheels: Set<Int>) { tireAlerts = wheels.toSet(); scene?.setTireAlerts(wheels); art?.setTireAlert(wheels.firstOrNull()) }
    fun setPartAlerts(fuelCapOpen: Boolean, engine: Boolean) { this.fuelCapOpen = fuelCapOpen; engineAlert = engine; scene?.setPartAlerts(fuelCapOpen, engine); art?.setPartAlerts(fuelCapOpen, engine) }
    // Raster-only floor reflection; the 3D scene has its own modeled platform.
    fun setFloorReflection(on: Boolean) { floorReflection = on; art?.setFloorReflection(on) }
    fun flashHeadlamps(durationMs: Int) { scene?.flashHeadlamps(durationMs) }
    fun flashHazard() { scene?.flashHazard(); art?.flashHazard() }
    fun setActive(on: Boolean) { active = on; scene?.setActive(on); art?.setActive(on) }
    fun destroy() { disposed = true; scene?.destroy(); art?.setActive(false) }
}
