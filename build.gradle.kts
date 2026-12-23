import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties

plugins {
    kotlin("jvm") version "2.0.21" apply false
    kotlin("android") version "2.0.21" apply false
    id("com.android.application") version "8.7.3" apply false
}

// Release builds are signed with the key named in local.properties (see README), or this computer's debug key.
// Use them on the watch: debug builds of the map app draw several times slower.
val local = Properties().apply { file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
subprojects {
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<ApplicationExtension> {
            val key = local.getProperty("release.keystore")?.let { path ->
                signingConfigs.create("release") {
                    storeFile = file(path)
                    storePassword = local.getProperty("release.password")
                    keyAlias = local.getProperty("release.alias")
                    keyPassword = local.getProperty("release.password")
                }
            }
            buildTypes.getByName("release").signingConfig = key ?: signingConfigs.getByName("debug")
        }
    }
}
