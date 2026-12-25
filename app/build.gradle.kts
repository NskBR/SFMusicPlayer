plugins {
 id("com.android.application") version "9.1.1"
 id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}
android {
 namespace = "br.sf.player"
 compileSdk = 36
 defaultConfig {
  applicationId = "br.sf.musicplayer"
  minSdk = 26
  targetSdk = 36
  versionCode = providers.gradleProperty("sfCode").orNull?.toInt() ?: 10
  versionName = providers.gradleProperty("sfVersion").orNull ?: "0.4.6"
 }
 buildTypes { debug { applicationIdSuffix = ".debug" } }
 buildFeatures { compose = true }
}
dependencies {
 implementation("androidx.activity:activity-compose:1.10.1")
 implementation("androidx.compose.material3:material3:1.3.2")
 implementation("androidx.compose.material:material-icons-extended:1.7.8")
 implementation("androidx.media3:media3-exoplayer:1.6.1")
 implementation("androidx.media3:media3-session:1.6.1")
}










