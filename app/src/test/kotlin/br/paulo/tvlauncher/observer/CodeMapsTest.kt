package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** O smaps do processo vira memória de código por arquivo (04/12/2026, `EXTRAS --es o leveza`, campo "codigo"). */
class CodeMapsTest {
    private val app = "/data/app/~~1-CDJ==/tv.sofaly.launcher-aYr0==/"

    /** Um pedaço de smaps com o formato do Android 14: duas regiões do mesmo apk, um .so, uma anônima e um dex na memória. */
    private val smaps = """
        12c00000-12e00000 rw-p 00000000 00:00 0                                  [anon:dalvik-main space]
        Size:               2048 kB
        Rss:                1024 kB
        Pss:                1000 kB
        Private_Clean:         0 kB
        Private_Dirty:      1000 kB
        70000000-70800000 r--p 00000000 fd:05 1234                               ${app}base.apk
        Size:               8192 kB
        Rss:                3000 kB
        Pss:                2900 kB
        Shared_Clean:        100 kB
        Private_Clean:      2900 kB
        Private_Dirty:         0 kB
        70800000-70900000 r--p 00800000 fd:05 1234                               ${app}base.apk
        Rss:                 200 kB
        Pss:                 200 kB
        Private_Clean:       200 kB
        Private_Dirty:         0 kB
        71000000-71100000 r-xp 00000000 fd:05 99                                 /system/lib/libhwui.so
        Rss:                4000 kB
        Pss:                 400 kB
        Private_Clean:         0 kB
        Private_Dirty:        12 kB
        72000000-72100000 r--p 00000000 00:00 0                                  [anon:dalvik-classes.dex extracted in memory from ${app}split_translate.apk]
        Rss:                 300 kB
        Pss:                 300 kB
        Private_Clean:         0 kB
        Private_Dirty:       300 kB
        73000000-73001000 r--p 00000000 00:00 0
        Pss:                  99 kB
    """.trimIndent()

    @Test fun somaPorArquivo() {
        val l = CodeMaps.parse(smaps.lineSequence())
        val apk = l.single { it.path.endsWith("base.apk") }
        assertEquals("as duas regiões do apk somam", 3100, apk.pssKb)
        assertEquals(3100, apk.privateCleanKb)
        assertEquals(3200, apk.rssKb)
        assertEquals(400, l.single { it.path.endsWith("libhwui.so") }.pssKb)
        assertEquals("dex na memória entra", 300, l.single { it.path.startsWith("[anon:dalvik-classes") }.privateDirtyKb)
        assertEquals("anônima e sem caminho ficam de fora", 3, l.size)
    }

    @Test fun tipos() {
        assertEquals(".apk", CodeMaps.kind("${app}base.apk"))
        assertEquals(".so", CodeMaps.kind("/data/app/x/lib/arm/libavcodec.so (deleted)"))
        assertEquals(".vdex", CodeMaps.kind("${app}oat/arm/base.vdex"))
        assertEquals(".dex (anon)", CodeMaps.kind("[anon:dalvik-classes2.dex extracted in memory from x.apk]"))
        assertNull(CodeMaps.kind("[anon:dalvik-main space]"))
        assertNull(CodeMaps.kind("/dev/ashmem"))
    }

    @Test fun jsonComCaminhoCurto() {
        val j = CodeMaps.json(CodeMaps.parse(smaps.lineSequence()), top = 2)
        assertEquals(3800, j.getLong("pssKb"))
        assertEquals(3100, j.getJSONObject("porTipo").getJSONObject(".apk").getLong("pssKb"))
        val arquivos = j.getJSONArray("arquivos")
        assertEquals(2, arquivos.length())
        assertEquals("o maior primeiro, sem o pedaço aleatório", "app/base.apk", arquivos.getJSONObject(0).getString("arquivo"))
    }
}
