package com.mapcontrol.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.Engine
import com.google.android.filament.Texture
import com.mapcontrol.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class Tiggo7ProMaxModelTest {
    private val ins get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = ins.targetContext
    private fun field(obj: Any, name: String) = obj.javaClass.getDeclaredField(name).apply { isAccessible = true }
    private fun <T : View> find(v: View, type: Class<T>): T? {
        if (type.isInstance(v)) return type.cast(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), type)?.let { return it }
        return null
    }
    @Test fun nativeSceneLoadsAndPreservesWheelsRoofWindowsAndAllArticulatedParts() {
        val prefs = context.getSharedPreferences(CarColorPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val before = prefs.all; val oldModel=CarModel.active; val oldOverride=CarModel.demoOverride
        val oldProfile=VehicleProfile.demoOverride
        val oldNumber=LicensePlate.currentNumber(context);LicensePlate.setNumber(context,"52 AEC 052")
        val paintKey=CarColorPrefs.key(CarModel.TIGGO7_PM)
        prefs.edit().putInt("car_model",5).putBoolean("tiggo7_pm_3d",true).putString(paintKey,"beyaz").commit()
        val activity=ins.startActivitySync(Intent(context,HomeLauncherActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(LauncherDemo.EXTRA,true).putExtra(LauncherDemo.EXTRA_STILL,true)
            .putExtra(CarModel.EXTRA_MODEL,"tiggo7_pm")
            .putExtra(LauncherDemo.EXTRA_LIGHTS,"head,front_fog")) as HomeLauncherActivity
        try {
            var car:Car3DStageView?=null
            val deadline=SystemClock.uptimeMillis()+30_000
            while(car==null && SystemClock.uptimeMillis()<deadline) {
                ins.runOnMainSync { find(activity.window.decorView,Car3DStageView::class.java)?.let { if(field(it,"asset").get(it)!=null)car=it } }
                if(car==null)SystemClock.sleep(100)
            }
            assertNotNull("The new model must not fall back to raster",car)
            val view=car!!
            ins.runOnMainSync {
                assertEquals(CarModel.TIGGO7_PM,view.model)
                assertEquals(R.string.home_screen_tiggo7_pm_3d, HomeScreenPrefs.model3dTitle(context))
                assertEquals(R.string.home_screen_tiggo7_pm_3d_help_on, HomeScreenPrefs.model3dHelp(context, true))
                assertTrue(LicensePlate.setNumber(context, "34 ABC 123"))
                val plate = field(view, "plateTexture").get(view) as Texture
                assertEquals(512, plate.getWidth(0))
                assertEquals(128, plate.getHeight(0))
                assertEquals(10, plate.levels)
                LicensePlate.setNumber(context, "52 AEC 052")
                val asset=field(view,"asset").get(view) as FilamentAsset
                for(name in listOf("Door_FL_Pivot","Door_FR_Pivot","Door_RL_Pivot","Door_RR_Pivot","Hood_Pivot","Trunk_Pivot","Sunroof_Glass","Sunshade_Panel","Mesh_Wheel_FL","Mesh_Wheel_FR","Mesh_Wheel_RL","Mesh_Wheel_RR"))
                    assertTrue("Missing articulated hardware: $name",asset.getFirstEntityByName(name)!=0)
                for (side in listOf("L", "R")) {
                    for (layer in listOf("Housing", "LED_Modules", "Lens", "Dark_Inserts", "Reflectors", "Light_Guide")) {
                        val name = "ProMax_Headlamp_${side}_$layer"
                        assertTrue("Missing headlamp layer: $name", asset.getFirstEntityByName(name) != 0)
                    }
                    for (section in listOf("Outer", "Inner")) {
                        val name = "ProMax_Taillamp_${side}_$section"
                        assertTrue("Missing tail lamp chamber: $name", asset.getFirstEntityByName(name) != 0)
                    }
                }
                for (side in listOf("Left", "Right")) {
                    val segments = field(view, "tiggo7Signal$side").get(view) as Array<*>
                    assertTrue("Every $side turn segment must be connected", segments.all { (it as List<*>).isNotEmpty() })
                }
                val emissive = field(view, "emissiveCache").get(view) as CarMaterialColorCache
                fun assertEmission(group: String, strength: Float, r: Float, g: Float, b: Float) {
                    val bindings = field(view, group).get(view) as List<*>
                    assertTrue("Missing optical material: $group", bindings.isNotEmpty())
                    assertTrue("Unexpected light output: $group", bindings.all {
                        it != null && emissive.matches(it, strength * r, strength * g, strength * b)
                    })
                }
                for (side in listOf("Left", "Right")) {
                    val mirrors = field(view, "turn${side}Mats").get(view) as List<*>
                    assertEquals("Expected one indicator lens on the $side mirror", 1, mirrors.size)
                }
                fun assertMirrorSignals(lights: CarLights, leftOn: Boolean, rightOn: Boolean) {
                    view.setLights(lights)
                    assertEmission("turnLeftMats", if (leftOn) 13.5f else 0f, 1f, .28f, .01f)
                    assertEmission("turnRightMats", if (rightOn) 13.5f else 0f, 1f, .28f, .01f)
                }
                assertMirrorSignals(CarLights(left = true, leftLampOn = true), leftOn = true, rightOn = false)
                assertMirrorSignals(CarLights(right = true, rightLampOn = true), leftOn = false, rightOn = true)
                assertMirrorSignals(CarLights(hazard = true, leftLampOn = true, rightLampOn = true), leftOn = true, rightOn = true)
                assertMirrorSignals(CarLights.OFF, leftOn = false, rightOn = false)
                view.setLights(CarLights(head = true))
                assertEmission("headMats", 6.5f, 1f, .99f, .97f)
                assertEmission("proMaxHighBeamMats", 0f, .96f, .99f, 1f)
                view.setLights(CarLights(head = true, highBeam = true))
                assertEmission("headMats", 6.5f, 1f, .99f, .97f)
                assertEmission("proMaxHighBeamMats", 20f, .96f, .99f, 1f)
                view.setLights(CarLights(head = true, brake = true))
                assertEmission("brakeMats", 1.15f, 1f, .007f, .004f)
                assertEmission("clearTailStripMats", 2.05f, 1f, .006f, .003f)
                assertEmission("reverseMats", 0f, .96f, .98f, 1f)
                view.setLights(CarLights(head = true, reverse = true))
                assertEmission("clearTailStripMats", 0f, .96f, .98f, 1f)
                assertEmission("reverseMats", 3.5f, .96f, .98f, 1f)
                assertEquals(5,(field(view,"partAnimations").get(view) as Map<*,*>).size)
                val frames=field(view,"glassFrameEntities").get(view) as Array<*>
                assertTrue(frames.all { (it as IntArray).all { n -> n!=0 } })
                val doc=GlbModelData.read(context.assets.open("models/tiggo_7_pro_max.glb").use{it.readBytes()}).document
                val mats=doc.getJSONArray("materials")
                for(i in 0 until mats.length()) {
                    val m=mats.getJSONObject(i)
                    if(m.optString("name").contains("Leather_Brown")) {
                        val c=m.getJSONObject("pbrMetallicRoughness").getJSONArray("baseColorFactor")
                        assertTrue("The copied leather must be black",(0..2).all{c.getDouble(it)<.03})
                    }
                }
            }
            fun pose(name:String,yaw:Float,parts:Set<CarPart>,roof:RoofState?=null,windows:Boolean=false,
                     lights:String="head,front_fog",color:CarColor?=null,pitch:Float=12f) {
                ins.runOnMainSync {
                    val keys=parts.map { it.demoKey } + if(windows)listOf("wlf","wrf","wlr","wrr")else emptyList()
                    val roofArg=if(roof==null)"" else "shade=${((roof.shade?:0f)*100).toInt()},glass=${(roof.glass*100).toInt()}"+(if (roof.tilt) ",tilt" else "")
                    LauncherDemo.applyFrom(activity,Intent().putExtra(LauncherDemo.EXTRA,true)
                        .putExtra(LauncherDemo.EXTRA_OPEN,keys.joinToString(","))
                        .putExtra(LauncherDemo.EXTRA_ROOF,roofArg)
                        .putExtra(LauncherDemo.EXTRA_LIGHTS,lights))
                    if(color!=null)view.setColor(color)
                    view.setOpen(parts,false)
                    view.setRoof(roof,false)
                    view.setGlass(if(windows)listOf(BodyPart.WINDOW_LF,BodyPart.WINDOW_RF,BodyPart.WINDOW_LR,BodyPart.WINDOW_RR)else emptyList(),false)
                    field(view,"camYaw").setFloat(view,yaw);field(view,"camPitch").setFloat(view,pitch);field(view,"cameraDirty").setBoolean(view,true)
                    view.javaClass.getDeclaredMethod("requestRender",Int::class.javaPrimitiveType).apply{isAccessible=true}.invoke(view,6)
                }
                SystemClock.sleep(900)
                val screen=ins.uiAutomation.takeScreenshot();assertNotNull(screen)
                File(context.cacheDir,"tiggo7pm-$name.png").outputStream().use { screen.compress(Bitmap.CompressFormat.PNG,100,it) };screen.recycle()
            }
            lateinit var fixedPlate:FloatArray
            fun plateWorld():FloatArray {
                val asset=field(view,"asset").get(view) as FilamentAsset
                val engine=field(view,"engine").get(view) as Engine
                val tm=engine.transformManager
                return tm.getWorldTransform(tm.getInstance(asset.getFirstEntityByName("Mesh_Plate_Rear")),FloatArray(16))
            }
            ins.runOnMainSync { fixedPlate=plateWorld() }
            pose("front",0f,emptySet())
            pose("front-high",0f,emptySet(),lights="head,high_beam,front_fog")
            pose("front-hazard",0f,emptySet(),lights="head,hazard,front_fog")
            pose("rear",180f,emptySet())
            pose("rear-reverse",180f,emptySet(),lights="head,reverse")
            pose("doors",-90f,setOf(CarPart.DOOR_FL,CarPart.DOOR_FR,CarPart.DOOR_RL,CarPart.DOOR_RR),RoofState(1f),true)
            pose("hood",0f,setOf(CarPart.HOOD))
            pose("trunk",180f,setOf(CarPart.TRUNK))
            ins.runOnMainSync { assertArrayEquals("The plate stays in the fixed bumper when the lid opens",fixedPlate,plateWorld(),.00001f) }
            pose("roof",-60f,emptySet(),RoofState(1f,glass=1f))
            pose("roof-half",-60f,emptySet(),RoofState(.5f),pitch=45f)
            pose("roof-tilt",-60f,emptySet(),RoofState(1f,tilt=true),pitch=45f)
            pose("rear-brake",180f,emptySet(),lights="head,brake",color=CarColor.SIYAH)
            pose("rear-hazard",160f,emptySet(),lights="head,hazard",color=CarColor.SIYAH)
            pose("front-merlot",-25f,emptySet(),color=CarColor.KIRMIZI_SIYAH)
        } finally {
            ins.runOnMainSync { LauncherDemo.applyFrom(activity,Intent().putExtra(LauncherDemo.EXTRA,false));activity.finish() }
            prefs.edit().apply { for(key in listOf("car_model","tiggo7_pm_3d",paintKey))when(val v=before[key]){is String->putString(key,v);is Int->putInt(key,v);is Boolean->putBoolean(key,v);else->remove(key)} }.commit()
            LicensePlate.setNumber(context,oldNumber)
            CarModel.active=oldModel;CarModel.demoOverride=oldOverride;VehicleProfile.demoOverride=oldProfile
        }
    }
}
