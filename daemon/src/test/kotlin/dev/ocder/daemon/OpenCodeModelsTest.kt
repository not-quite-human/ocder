package dev.ocder.daemon

import kotlin.test.Test
import kotlin.test.assertEquals

class OpenCodeModelsTest {
    @Test fun keepsOnlyProviderSlashModelLines() {
        val out = """
            uyarı: güncelleme var
            opencode/big-pickle
            google/gemini-x-flash
            amazon-bedrock/amazon.nova-lite-v1:0
            google/gemini-x-flash

            Toplam 3 model
        """.trimIndent()
        assertEquals(listOf("opencode/big-pickle", "google/gemini-x-flash", "amazon-bedrock/amazon.nova-lite-v1:0"), parseOpenCodeModels(out))
    }
}
