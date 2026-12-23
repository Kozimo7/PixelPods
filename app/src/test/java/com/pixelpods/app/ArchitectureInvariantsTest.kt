package com.pixelpods.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ArchitectureInvariantsTest {

    private fun repoRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile
    }

    @Test
    fun pureKotlinPackagesHaveNoAndroidImports() {
        val root = repoRoot()
        val packageDirs = listOf(
            File(root, "app/src/main/java/com/pixelpods/app/model"),
            File(root, "app/src/main/java/com/pixelpods/app/protocol"),
        )
        val forbiddenImport = Regex("""^\s*import\s+android(x)?\.""")

        val violations = mutableListOf<String>()
        packageDirs.forEach { dir ->
            assertTrue("Missing package directory: ${dir.path}", dir.isDirectory)
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.readLines().forEachIndexed { idx, line ->
                        if (forbiddenImport.containsMatchIn(line)) {
                            violations += "${file.name}:${idx + 1}: $line"
                        }
                    }
                }
        }

        assertTrue("Pure Kotlin packages must not import Android/AndroidX: $violations", violations.isEmpty())
    }

    @Test
    fun sourceManifestEnforcesLeastPrivilege() {
        val manifest = File(repoRoot(), "app/src/main/AndroidManifest.xml").readText()
        val forbiddenPermissions = listOf(
            "android.permission.INTERNET",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.READ_PHONE_STATE",
            "android.permission.CALL_PHONE",
            "android.permission.READ_CALL_LOG",
            "android.permission.WAKE_LOCK",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SYSTEM_ALERT_WINDOW",
        )
        forbiddenPermissions.forEach { permission ->
            assertFalse("Manifest must not declare $permission", manifest.contains(permission))
        }

        assertTrue("BLUETOOTH_SCAN must declare neverForLocation", manifest.contains("neverForLocation"))
        assertTrue(
            "Foreground service must declare foregroundServiceType=\"connectedDevice\"",
            manifest.contains("foregroundServiceType=\"connectedDevice\""),
        )
        assertTrue("Manifest must disable backups", manifest.contains("android:allowBackup=\"false\""))
        assertTrue("Manifest must declare dataExtractionRules", manifest.contains("android:dataExtractionRules="))
        assertTrue("Manifest must forbid cleartext traffic", manifest.contains("android:usesCleartextTraffic=\"false\""))
    }

    @Test
    fun buildFilesExcludeBannedDependencies() {
        val root = repoRoot()
        val buildText = File(root, "app/build.gradle.kts").readText() +
            "\n" +
            File(root, "gradle/libs.versions.toml").readText()

        val bannedDeps = listOf(
            "material-icons-extended",
            "hilt",
            "androidx.room",
            "retrofit",
            "gson",
            "lottie",
            "coil",
            "datastore",
            "androidx.glance",
            "androidx.work",
            "androidx.navigation",
        )
        bannedDeps.forEach { dep ->
            assertFalse("Build config must not declare banned dependency '$dep'", buildText.contains(dep))
        }
    }
}
