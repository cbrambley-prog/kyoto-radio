plugins { id("com.android.application") version "9.5.3" }

// The screen is the web app's own page, with its player script swapped for app.js.
val page = layout.buildDirectory.dir("page").get().asFile
val web = file("../index.html").readText()
check("<script>{" in web) { "index.html has changed: can't find the player script" }
page.mkdirs()
page.resolve("index.html").writeText(
    web.substringBefore("<script>{")
        .replace(Regex("<script src=\"now.js\"[^>]*></script>"), "")
        .replace(Regex("<link rel=\"(manifest|icon|apple-touch-icon)\"[^>]*>"), "") +
        "<script src=\"app.js\"></script></body></html>")

android {
    namespace = "io.github.cbrambleyprog.kyotoradio"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.cbrambleyprog.kyotoradio"
        minSdk = 30
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.$versionCode"
    }
    // Temporary signing key, until a permanent one is set up.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main").assets.srcDir(page)
    lint { checkReleaseBuilds = false }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
}
