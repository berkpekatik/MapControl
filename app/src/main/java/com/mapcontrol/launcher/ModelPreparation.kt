package com.mapcontrol.launcher

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Model-wide material adjustments, followed by the user-owned plate artwork. */
internal object ModelPreparation {
    internal fun isPaintMaterial(name: String): Boolean {
        val base = name.substringBefore('.')
        return base == "Mat_Body_Paint" || base == "Car paint"
    }

    fun prepare(bytes: ByteArray, plate: Bitmap): ByteArray {
        val model = GlbModelData.read(bytes)
        val materials = model.document.getJSONArray("materials")
        for (i in 0 until materials.length()) {
            val material = materials.getJSONObject(i)
            if (!isPaintMaterial(material.optString("name"))) continue
            material.getJSONObject("pbrMetallicRoughness").put("roughnessFactor", 0.10)
            val extensions = material.optJSONObject("extensions")
                ?: JSONObject().also { material.put("extensions", it) }
            extensions.put("KHR_materials_clearcoat", JSONObject()
                .put("clearcoatFactor", 0.85).put("clearcoatRoughnessFactor", 0.07))
            val used = model.document.optJSONArray("extensionsUsed")
                ?: JSONArray().also { model.document.put("extensionsUsed", it) }
            if ((0 until used.length()).none { used.getString(it) == "KHR_materials_clearcoat" }) {
                used.put("KHR_materials_clearcoat")
            }
        }
        if ((0 until materials.length()).any { materials.getJSONObject(it).optString("name") == "NumberPlate" }) {
            LicensePlate.embed(model, plate)
        }
        return model.encode()
    }
}

/** The JSON and binary chunks share one encoder so material and plate edits preserve offsets. */
internal class GlbModelData(val document: JSONObject, var binary: ByteArray) {
    fun encode(): ByteArray {
        var json = document.toString().replace("\\/", "/").toByteArray(Charsets.UTF_8)
        json += ByteArray((4 - json.size % 4) % 4) { 32 }
        val size = 28 + json.size + binary.size
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(0x46546c67).putInt(2).putInt(size)
            .putInt(json.size).putInt(0x4e4f534a).put(json)
            .putInt(binary.size).putInt(0x004e4942).put(binary).array()
    }

    companion object {
        fun read(bytes: ByteArray): GlbModelData {
            val input = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val jsonLength = input.getInt(12)
            val document = JSONObject(String(bytes, 20, jsonLength, Charsets.UTF_8))
            val binaryLength = input.getInt(20 + jsonLength)
            return GlbModelData(document, bytes.copyOfRange(28 + jsonLength, 28 + jsonLength + binaryLength))
        }
    }
}
