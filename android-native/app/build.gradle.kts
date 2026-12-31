import java.util.Properties
import java.net.URI
import java.util.zip.ZipInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("androidx.baselineprofile")
}

// Release signing uses the same key.properties format as the Tauri app
// (storeFile, storePassword, keyAlias, keyPassword); it is git-ignored.
val keyProperties = Properties().apply {
    val file = rootProject.file("key.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// armeabi-v7a: TVs and TV boxes, which mostly run 32-bit Android even on 64-bit chips.
val abis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val splitAbis = gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }

// ---- Full ONNX Runtime for the manga upscaler and Moonshine ----
// Moonshine is built against 1.23.2, which crashes on chips with SME but not SME2 such as the Snapdragon 8
// Elite Gen 5 (microsoft/onnxruntime#26377). Newer versions still answer to 1.23's C API; only the version
// name Moonshine's library asks for has to follow.
val ortVersion = "1.25.1"
val moonshineVersion = "0.1.6"
val moonshineOrtVersion = "1.23.2"
val ortFullDir = layout.buildDirectory.dir("ort-full").get().asFile
val extractOrtFull by tasks.registering(Copy::class) {
    val aar = configurations.detachedConfiguration(dependencies.create("com.microsoft.onnxruntime:onnxruntime-android:$ortVersion@aar"))
    from({ zipTree(aar.singleFile) }) {
        include("jni/**/libonnxruntime.so")
        eachFile { path = path.removePrefix("jni/") }
    }
    includeEmptyDirs = false
    into(ortFullDir)
}
val moonshineLibsDir = layout.buildDirectory.dir("moonshine-libs").get().asFile
val linkMoonshineToOrt by tasks.registering {
    val aar = configurations.detachedConfiguration(dependencies.create("ai.moonshine:moonshine-voice:$moonshineVersion@aar"))
    inputs.files(aar)
    inputs.property("versions", "$moonshineOrtVersion>$ortVersion")
    outputs.dir(moonshineLibsDir)
    doLast {
        fun elfHash(name: String): ByteArray {
            var h = 0L
            for (c in name) {
                h = ((h shl 4) + c.code) and 0xffffffffL
                val g = h and 0xf0000000L
                h = (h xor (g shr 24)) and g.inv()
            }
            return ByteArray(4) { (h shr (8 * it)).toByte() }
        }
        fun replaceOnce(bytes: ByteArray, from: ByteArray, to: ByteArray) {
            val at = (0..bytes.size - from.size).filter { i -> bytes[i] == from[0] && from.indices.all { bytes[i + it] == from[it] } }
            check(from.size == to.size && at.size == 1) { "Moonshine's link to ONNX Runtime changed (${at.size} matches)" }
            to.copyInto(bytes, at.single())
        }
        val from = "VERS_$moonshineOrtVersion"
        val to = "VERS_$ortVersion"
        zipTree(aar.singleFile).matching { include("jni/**/libmoonshine.so") }.forEach { lib ->
            val bytes = lib.readBytes()
            replaceOnce(bytes, from.toByteArray(), to.toByteArray())
            replaceOnce(bytes, elfHash(from), elfHash(to))
            File(moonshineLibsDir, "${lib.parentFile.name}/${lib.name}").apply { parentFile.mkdirs() }.writeBytes(bytes)
        }
    }
}
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(extractOrtFull, linkMoonshineToOrt) }

// ---- Harbor's shared core (../../harbor-core), built for Android through harbor-core-jni ----
// The same Rust crate the desktop app links, so ranking matches it exactly. Needs rustup with
// the aarch64-linux-android and x86_64-linux-android targets, and the NDK below.
val ndkVersionUsed = "27.2.12479018"
val sdkFromProperties: String? = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}.getProperty("sdk.dir")
val sdkDir = sequenceOf(sdkFromProperties, System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"))
    .filterNotNull().firstOrNull { File(it).isDirectory } ?: ""
val rustTargets = mapOf("arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7-linux-androideabi", "x86_64" to "x86_64-linux-android")
// The NDK names its 32-bit ARM compilers armv7a-…, where Rust says armv7-….
val clangPrefix = mapOf("armv7-linux-androideabi" to "armv7a-linux-androideabi")
val coreJniDir = rootProject.file("harbor-core-jni")
val coreLibsDir = layout.buildDirectory.dir("harborCoreJniLibs")

val buildHarborCore by tasks.registering {
    description = "Builds harbor-core for Android (libharbor_core_jni.so per ABI)."
    inputs.dir(coreJniDir.resolve("src"))
    inputs.file(coreJniDir.resolve("Cargo.toml"))
    inputs.dir(rootProject.file("../harbor-core/src"))
    outputs.dir(coreLibsDir)
    doLast {
        val windows = System.getProperty("os.name").lowercase().contains("windows")
        val host = when {
            windows -> "windows-x86_64"
            System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val clangDir = File(sdkDir, "ndk/$ndkVersionUsed/toolchains/llvm/prebuilt/$host/bin")
        val cargoHome = File(System.getProperty("user.home"), ".cargo/bin")
        val cargo = File(cargoHome, if (windows) "cargo.exe" else "cargo").takeIf { it.exists() }?.path ?: "cargo"
        rustTargets.forEach { (abi, triple) ->
            val linker = File(clangDir, "${clangPrefix[triple] ?: triple}26-clang" + if (windows) ".cmd" else "")
            val ar = File(clangDir, "llvm-ar" + if (windows) ".exe" else "")
            val tripleEnv = triple.replace('-', '_')
            providers.exec {
                workingDir = coreJniDir
                commandLine(cargo, "build", "--release", "--target", triple)
                environment("CARGO_TARGET_${tripleEnv.uppercase()}_LINKER", linker.path)
                // Needed by cc-rs / ring inside librqbit when cross-compiling C/asm for Android ABIs.
                environment("CC_$tripleEnv", linker.path)
                environment("AR_$tripleEnv", ar.path)
                environment("PATH", cargoHome.path + File.pathSeparator + System.getenv("PATH"))
                // 16 KB pages (Android 15+ devices): the library must be aligned for them to load.
                environment("RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
            }.result.get()
            val so = coreJniDir.resolve("target/$triple/release/libharbor_core_jni.so")
            so.copyTo(coreLibsDir.get().asFile.resolve("$abi/libharbor_core_jni.so"), overwrite = true)
        }
    }
}
tasks.named("preBuild") { dependsOn(buildHarborCore) }

// Harbor's own typefaces (Sentient, Switzer, General Sans, Cabinet Grotesk) come from Fontshare, as
// the desktop app loads them. Their licence (ITF FFL) allows embedding them in an app but not
// publishing the files, so they are fetched at build time into the APK, never committed.
val fontshareDir = layout.buildDirectory.dir("fontshareAssets")
val fontshareFonts = mapOf(
    "sentient" to "Sentient-Variable.ttf",
    "switzer" to "Switzer-Variable.ttf",
    "general-sans" to "GeneralSans-Variable.ttf",
    "cabinet-grotesk" to "CabinetGrotesk-Variable.ttf",
)
val fetchFontshareFonts by tasks.registering {
    description = "Downloads Harbor's Fontshare typefaces into the app's assets."
    outputs.dir(fontshareDir)
    doLast {
        val out = fontshareDir.get().asFile.resolve("fonts").apply { mkdirs() }
        fontshareFonts.forEach { (slug, variable) ->
            val target = out.resolve("$slug.ttf")
            if (target.length() > 0) return@forEach
            val zip = URI("https://api.fontshare.com/v2/fonts/download/$slug").toURL().openStream()
            ZipInputStream(zip).use { entries ->
                while (true) {
                    val entry = entries.nextEntry ?: break
                    if (entry.name.endsWith("/TTF/$variable")) {
                        target.outputStream().use { entries.copyTo(it) }
                        break
                    }
                }
            }
            check(target.length() > 0) { "Fontshare's $slug download has no $variable" }
        }
    }
}
tasks.named("preBuild") { dependsOn(fetchFontshareFonts) }

// NewPipeExtractor calls Java methods that Android only has from version 13, so on anything older every
// YouTube lookup failed. Its calls go to ones that exist everywhere; nothing else is touched.
abstract class NewPipeOnOldAndroid : com.android.build.api.instrumentation.AsmClassVisitorFactory<com.android.build.api.instrumentation.InstrumentationParameters.None> {
    override fun isInstrumentable(classData: com.android.build.api.instrumentation.ClassData) = classData.className.startsWith("org.schabi.newpipe.extractor.")
    override fun createClassVisitor(classContext: com.android.build.api.instrumentation.ClassContext, nextClassVisitor: org.objectweb.asm.ClassVisitor): org.objectweb.asm.ClassVisitor =
        object : org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String?, descriptor: String?, signature: String?, exceptions: Array<out String>?): org.objectweb.asm.MethodVisitor =
                object : org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9, super.visitMethod(access, name, descriptor, signature, exceptions)) {
                    override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) = when {
                        (owner == "java/net/URLDecoder" || owner == "java/net/URLEncoder") && descriptor.startsWith("(Ljava/lang/String;Ljava/nio/charset/Charset;)") ->
                            super.visitMethodInsn(opcode, "app/harbor/android/data/OldAndroid", name, descriptor, false)
                        owner == "java/util/stream/Collectors" && name == "toUnmodifiableList" -> super.visitMethodInsn(opcode, owner, "toList", descriptor, isInterface)
                        else -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface)
                    }
                }
        }
}
androidComponents {
    onVariants { it.instrumentation.transformClassesWith(NewPipeOnOldAndroid::class.java, com.android.build.api.instrumentation.InstrumentationScope.ALL) {} }
}

android {
    namespace = "app.harbor.android"
    compileSdk = 36
    ndkVersion = ndkVersionUsed
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }

    defaultConfig {
        // Harbor for Android: its own id, so it installs beside any other Harbor or Lart build.
        applicationId = "app.harbor.android"
        minSdk = 26
        targetSdk = 36
        // Android Auto parked app mode (see docs/android-auto-parked-mode.md).
        // "video" is Harbor's category; -PharborParkedAsGame switches to "game", the parked
        // category Android Auto lists on more head units. Both stay parked-only.
        manifestPlaceholders["harborParkedAppCategory"] =
            if (project.hasProperty("harborParkedAsGame")) "game" else "video"
        // Whisper has a private C++ runtime. mpv's newer shared runtime must keep winning
        // its existing dependency merge; substituting the NDK's can prevent mpv loading.
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
        versionCode = 45
        versionName = "1.0.25.1"
        // Phones (arm64), 32-bit TVs (armeabi-v7a) and the x86_64 emulator; mpv adds about 25 MB per ABI.
        if (!splitAbis) ndk { abiFilters += abis }
        // Only the languages Harbor has (assets/i18n; "in" is Android's old code for Indonesian), so the
        // libraries' own strings in some 60 other languages don't ship. Those devices get their English.
        resourceConfigurations += listOf("en", "ar", "de", "es", "fr", "hi", "id", "in", "it", "ja", "ko", "pl", "pt", "ru", "tr", "vi", "zh")
    }

    // Release builds come as one APK per ABI, so a phone downloads only arm64's
    // libraries (about half the size), plus one universal APK with every ABI for anyone unsure which
    // to pick; debug builds keep both in one APK.
    splits {
        abi {
            isEnable = splitAbis
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = true
        }
    }

    signingConfigs {
        if (keyProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(keyProperties.getProperty("storeFile"))
                storePassword = keyProperties.getProperty("storePassword")
                keyAlias = keyProperties.getProperty("keyAlias")
                keyPassword = keyProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // Side-by-side debug build for testing parked app mode next to an installed Harbor:
        // own application id and launcher label, so Android Auto lists it separately.
        debug {
            applicationIdSuffix = ".autotest"
            resValue("string", "app_name", "Harbor (Auto Test)")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
            // Speed checks: -PharborPerf builds a release copy with its own id (app.harbor.android.perf),
            // signed with the debug key, so it installs beside the real app without touching its data.
            if (project.hasProperty("harborPerf")) {
                applicationIdSuffix = ".perf"
                signingConfig = signingConfigs.getByName("debug")
                // -PharborTrace as well: readable names and a debuggable app, for method traces on a device.
                if (project.hasProperty("harborTrace")) {
                    isMinifyEnabled = false
                    isShrinkResources = false
                    isDebuggable = true
                }
            }
        }
    }

    // harbor-core's library (buildHarborCore above) ships beside mpv's.
    sourceSets["main"].jniLibs.srcDir(coreLibsDir)
    // The full ONNX Runtime (loads .onnx upscaler models) wins over Moonshine's slim copy.
    sourceSets["main"].jniLibs.srcDir(ortFullDir)
    sourceSets["main"].jniLibs.srcDir(moonshineLibsDir)
    sourceSets["main"].assets.srcDir(fontshareDir)

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // OkHttp 5 add-ons each ship the same OSGi manifest.
        resources.excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
        // Bouncy Castle's data files (post-quantum key tables, about 4 MB): R8 removes every Bouncy Castle
        // class, so nothing can read them.
        resources.excludes += "org/bouncycastle/**"
        // libmpv and the FFmpeg audio decoder both ship the C++ runtime.
        jniLibs.pickFirsts += "**/libc++_shared.so"
        // Native libraries go in the APK compressed. Stored as they are, arm64's came to 76 MB of a 113 MB
        // APK; compressed they are about 34 MB, so every download and in-app update is about 43 MB smaller.
        // Android unpacks them once at install, which takes about 33 MB more storage and a few seconds.
        jniLibs.useLegacyPackaging = true
        // Moonshine voice and the manga upscaler both bundle ONNX Runtime; one copy ships.
        jniLibs.pickFirsts += "**/libonnxruntime.so"
        jniLibs.pickFirsts += "**/libmoonshine.so"
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

baselineProfile {
    // R8 puts the classes in the startup profile (src/release/generated/baselineProfiles/startup-prof.txt)
    // in the first dex file, so a cold start reads fewer pages of code. Without this the startup profile
    // is generated but not used.
    dexLayoutOptimization = true
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    // Installs the baseline profile (baselineprofile/) so the first launch is already compiled.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // QR codes for setting up a TV from a phone (Big Picture's phone setup).
    implementation("com.google.zxing:core:3.5.3")
    baselineProfile(project(":baselineprofile"))
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json-okio:1.7.3")
    // Not used by Harbor: Mihon gives it to its extensions, and those that read protobuf crash without it.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.7.3")
    // The JavaScript engine Mihon gives its extensions (app.cash.quickjs), in the build they compile against.
    implementation("com.github.zhanghai.quickjs-java:quickjs-android:547f5b1597")
    // Runs Mangayomi's extensions: unlike the one above, it also finishes async work.
    implementation("wang.harlon.quickjs:wrapper-android:3.2.3")
    // OkHttp 5: Mihon extensions on tachiyomix 1.6 use its CompressionInterceptor / Gzip and the
    // Brotli + Zstd decoders from the host app.
    implementation("com.squareup.okhttp3:okhttp:5.4.0")
    implementation("com.squareup.okhttp3:okhttp-brotli:5.4.0")
    implementation("com.squareup.okhttp3:okhttp-zstd:5.4.0")
    // Manga section: HTML parsing (Tachiyomi ParsedHttpSource, HTML sources, JS DOM bridge),
    // RxJava 1.x (Tachiyomi/Mihon extension API surface), and Rhino JS engine (Harbor plugins & Mangayomi JS).
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("io.reactivex:rxjava:1.3.8")
    implementation("io.reactivex:rxandroid:1.2.1")
    implementation("org.mozilla:rhino:1.7.15")
    implementation("androidx.documentfile:documentfile:1.0.1")
    // Lets the Cloudflare WebView drop its "X-Requested-With: app.harbor.android" header, a tell of an app WebView.
    implementation("androidx.webkit:webkit:1.12.1")
    // Manga page upscaling: ONNX Runtime (NNAPI/GPU where available, CPU fallback) + WorkManager for persistent queue.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:$ortVersion")
    // Mihon extensions built on tachiyomix 1.6 expect kotlin-stdlib 2.3+ from the host app.
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.3.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Harbor's streaming-service logos are SVGs (assets/services).
    implementation("io.coil-kt:coil-svg:2.7.0")
    // Trailer streams from YouTube, as Harbor gets them with yt-dlp (GPL-3, like the rest).
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    // Cloudstream's extension library (GPL-3): the API surface Android extensions (.cs3, Harbor's
    // "android-extension" plugins) are built against, so they load and run here as in Cloudstream.
    // Android pieces Cloudstream extensions use from the Cloudstream app (settings screens, preferences).
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.github.recloudstream.cloudstream:library:4.8.0") {
        // The same NewPipeExtractor as above under another group spelling; one copy, the newer.
        exclude(group = "com.github.teamnewpipe")
    }
    // The HTTP client that library brings along, named here so Harbor can set it up.
    implementation("com.github.Blatzar:NiceHttp:0.4.18")

    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.9.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.9.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    // Radio goes on in the background, with Android's media controls.
    implementation("androidx.media3:media3-session:1.9.0")
    // AC3, E-AC3, DTS, TrueHD and 7.1 audio the device cannot decode (GPL-3.0).
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1")
    // mpv, the main player engine (libmpv-android, MIT; mpv and FFmpeg inside are LGPL/GPL).
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    // Moonshine speech recognition for subtitle Auto sync (MIT; models downloaded per language on request).
    implementation("ai.moonshine:moonshine-voice:$moonshineVersion")
    // Reads the optional offline anime identity dataset (.jsonl.zst); BSD licence.
    implementation("com.github.luben:zstd-jni:1.5.7-6@aar")
    // Plays PC's Harbor boat loader (assets/lottie/harbor-loader.json); Apache 2.0.
    implementation("com.airbnb.android:lottie-compose:6.6.2")
    // PDF text + bounding-box extraction on Android API 26+ (Android's PdfRenderer text layer is API 35+ only); Apache 2.0.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // Chromecast: the Cast framework with Google's default media receiver.
    implementation("com.google.android.gms:play-services-cast-framework:22.0.0")
    implementation("androidx.mediarouter:mediarouter:1.7.0")
    implementation("androidx.media:media:1.6.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
}
