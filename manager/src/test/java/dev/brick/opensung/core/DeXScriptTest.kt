package dev.brick.opensung.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeXScriptTest {

    private fun script(name: String, vararg args: Class<*>): String {
        val method = DeXManager::class.java.getDeclaredMethod(name, *args)
        method.isAccessible = true
        return method.invoke(DeXManager, *args.map { arg ->
            when (arg) {
                String::class.java -> "com.android.launcher3/.uioverrides.QuickstepLauncher"
                else -> arg
            }
        }.toTypedArray()) as String
    }

    private fun assertValidShell(name: String, text: String) {
        val file = File.createTempFile("dex-$name-", ".sh")
        file.writeText(text)
        try {
            val p = ProcessBuilder("sh", "-n", file.absolutePath).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            assertEquals("$name script syntax error: $out", 0, p.waitFor())
        } finally {
            file.delete()
        }
    }

    @Test fun generatedShellScriptsAreValid() {
        val repair = script("repairScript", String::class.java)
        val apply = script("applyScript")
        val exit = script("exitScript", String::class.java)

        assertValidShell("repair", repair)
        assertValidShell("apply", apply)
        assertValidShell("exit", exit)
        assertValidShell("enter", repair + "\n" + apply)

        assertTrue(repair.contains("echo DEX_REPAIRED"))
        assertTrue(apply.contains("echo DEX_OK"))
        assertTrue(exit.contains("echo DEX_OFF"))
        assertTrue(repair.contains("lineagesettings"))
        assertTrue(repair.contains("enable_taskbar"))
        assertTrue(apply.contains("immersive.full=*"))
        // No home activity change in the v5 apply script.
        assertTrue(!apply.contains("set-home-activity"))
        // Exit restores the saved home only from a legacy env entry.
        assertTrue(exit.contains("set-home-activity"))
    }
}
