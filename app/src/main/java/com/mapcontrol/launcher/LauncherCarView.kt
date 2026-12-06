package com.mapcontrol.launcher

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/** Keeps the existing 2D models; the Tiggo 8 alone uses its 3D scene and editable plates. */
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
        if (model == CarModel.TIGGO8 && HomeScreenPrefs.tiggo8Model3d(context)) {
            try {
                scene = Car3DStageView(context).also { it.onLoadFailed = { showRasterFallback() } }
            } catch (error: LinkageError) {
                android.util.Log.e("LauncherCarView", "3D renderer unavailable; using raster fallback", error)
            }
        }
        if (scene == null) art = CarStageView(context)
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

    var onFallbackToRaster: (() -> Unit)? = null
    var onAnimatingChanged: ((Boolean) -> Unit)? = null
        set(value) { field = value; scene?.onAnimatingChanged = value; art?.onAnimatingChanged = value }
    var flatAlpha: Boolean = false
        set(value) { field = value; art?.flatAlpha = value }
    override fun hasOverlappingRendering(): Boolean = !flatAlpha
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
    fun flashHazard() { scene?.flashHazard(); art?.flashHazard() }
    fun setActive(on: Boolean) { active = on; scene?.setActive(on); art?.setActive(on) }
    fun destroy() { disposed = true; scene?.destroy(); art?.setActive(false) }
}
