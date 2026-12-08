package com.mapcontrol

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * values XML'lerinde ham 4 baytlık UTF-8 karakter (emoji gibi, U+10000 üstü) olmamalı; `🔥` kaçışı kullanılır.
 *
 * Neden: AGP'nin parse*LocalResources görevi birleştirilmiş values.xml'i Apache Xerces 2.12.0 ile okur. Bu sürüm 4 baytlık bir
 * karakter okuma tamponunun belli bir konumuna düşünce "Invalid byte 2 of 4-byte UTF-8 sequence" ile derlemeyi kırar
 * (8 Aralık: ilgisiz bir metin değişikliği emojiyi kaydırınca release derlemesi durdu). aapt2 kaçışı doğru emojiye çevirir.
 */
class ResourceSupplementaryCharTest {

    @Test
    fun valuesXmlHasNoRawSupplementaryChars() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val offenders = res.listFiles { f -> f.isDirectory && f.name.startsWith("values") }.orEmpty()
            .flatMap { dir -> dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().toList() }
            .filter { f -> f.readText().codePoints().anyMatch { it > 0xFFFF } }
            .map { it.relativeTo(res).path }
        assertTrue("Ham emoji yerine \\uXXXX\\uXXXX kaçışı kullanın: $offenders", offenders.isEmpty())
    }
}
