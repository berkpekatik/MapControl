package com.mapcontrol.launcher

/** Only persistent openings and service warnings can request automatic camera focus.
 * Lights, braking, reverse, speed, paint and ordinary telemetry are deliberately excluded. */
internal object CarCameraPolicy {
    data class State(
        val doorMask: Int = 0, val windowMask: Int = 0,
        val hood: Boolean = false, val trunk: Boolean = false,
        val roof: Boolean = false, val tires: Set<Int> = emptySet(),
        val fuelCap: Boolean = false, val engine: Boolean = false,
    )
    data class Pose(val yaw: Float, val pitch: Float, val distance: Float)
    fun resolve(state: State): Pose {
        var targetYaw: Float
        var targetPitch: Float
        var targetDist: Float
        val leftDoor = state.doorMask and 1 != 0 || state.doorMask and 4 != 0
        val rightDoor = state.doorMask and 2 != 0 || state.doorMask and 8 != 0
        val leftWin = state.windowMask and 1 != 0 || state.windowMask and 4 != 0
        val rightWin = state.windowMask and 2 != 0 || state.windowMask and 8 != 0
        val leftTire = 0 in state.tires || 2 in state.tires
        val rightTire = 1 in state.tires || 3 in state.tires
        val frontTire = 0 in state.tires || 1 in state.tires
        val rearTire = 2 in state.tires || 3 in state.tires
        val singleTire = if (state.tires.size == 1) state.tires.first() else null
        val rearTireCount = (if (2 in state.tires) 1 else 0) + (if (3 in state.tires) 1 else 0)
        val frontTireCount = (if (0 in state.tires) 1 else 0) + (if (1 in state.tires) 1 else 0)

        val needLeft = leftDoor || leftWin || leftTire || state.fuelCap
        val needRight = rightDoor || rightWin || rightTire
        val needFront = state.hood || state.engine || frontTire
        val needRear = state.trunk || rearTire || state.fuelCap

        when {
            // İki taraf birden aktifse (ör. sol+sağ kapı veya 2-3-4 lastik uyarısı): çoğunluğun olduğu cepheden genel bakış
            needLeft && needRight -> {
                val preferRear = (needRear && !needFront) || (rearTireCount > frontTireCount && !state.hood && !state.engine)
                if (preferRear) {
                    targetYaw = if (3 in state.tires && 2 !in state.tires) 142f else -142f
                    targetPitch = 18.0f
                    targetDist = 6.00f
                } else {
                    targetYaw = if (0 in state.tires && 1 !in state.tires) -32f else 32f
                    targetPitch = 18.0f
                    targetDist = 6.05f
                }
            }
            // Tek tarafta hem ön hem arka aktifse (ör. sol kapı + sol arka lastik/yakıt kapağı veya sol ön+arka lastik)
            needLeft && needFront && needRear -> {
                targetYaw = -90f
                targetPitch = 15.0f
                targetDist = 5.80f
            }
            needRight && needFront && needRear -> {
                targetYaw = 90f
                targetPitch = 15.0f
                targetDist = 5.80f
            }
            // Tekil odaklı durumlar
            leftDoor -> {
                targetYaw = -70f; targetPitch = 11.5f; targetDist = 5.45f
            }
            rightDoor -> {
                targetYaw = 70f; targetPitch = 11.5f; targetDist = 5.45f
            }
            state.trunk -> {
                targetYaw = 142f; targetPitch = 14.0f; targetDist = 5.65f
            }
            state.hood || state.engine -> {
                targetYaw = 24f; targetPitch = 16.5f; targetDist = 5.60f
            }
            singleTire == 0 -> {
                targetYaw = -46f; targetPitch = 12.5f; targetDist = 5.55f
            }
            singleTire == 1 -> {
                targetYaw = 46f; targetPitch = 12.5f; targetDist = 5.55f
            }
            singleTire == 2 -> {
                targetYaw = -132f; targetPitch = 12.5f; targetDist = 5.55f
            }
            singleTire == 3 -> {
                targetYaw = 132f; targetPitch = 12.5f; targetDist = 5.55f
            }
            state.fuelCap -> {
                targetYaw = -122f; targetPitch = 13.5f; targetDist = 5.60f
            }
            leftWin -> {
                targetYaw = -76f; targetPitch = 12.5f; targetDist = 5.55f
            }
            rightWin -> {
                targetYaw = 76f; targetPitch = 12.5f; targetDist = 5.55f
            }
            state.roof -> {
                // Sunroof tilt veya kayar açıkken tavan hareketi net görünsün diye hafif yükseltilmiş çapraz showroom açısı
                targetYaw = 46f; targetPitch = 23.0f; targetDist = 5.85f
            }
            else -> {
                targetYaw = 38f
                targetPitch = 11f
                targetDist = 6.05f
            }
        }
        if (state.roof) {
            targetPitch = maxOf(targetPitch, 20.5f)
        }

        return Pose(targetYaw, targetPitch, targetDist)
    }
}

/** Once the user orbits manually, opening/closing doors, hood, trunk, windows, sunroof or alerts preserve their chosen angle. */
internal class CarCameraFocus {
    private var state: CarCameraPolicy.State? = null
    private var pose: CarCameraPolicy.Pose? = null
    var manual = false
        private set
    fun orbit() { manual = true }
    fun update(next: CarCameraPolicy.State): CarCameraPolicy.Pose? {
        if (state == next) return null
        state = next.copy(tires = next.tires.toSet())
        val resolved = CarCameraPolicy.resolve(next)
        if (resolved == pose) return null
        pose = resolved
        if (manual) return null
        return resolved
    }
}
