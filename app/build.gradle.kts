import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.gabriel.thordex"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gabriel.thordex"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.5.2"
        // O Thor é ARM64: empacota só essa arquitetura (APK bem menor)
        ndk { abiFilters += "arm64-v8a" }
        // Anúncios: o APK publicado (GitHub Actions, CI=true) usa o bloco real; builds locais usam o bloco de teste
        buildConfigField("boolean", "USE_TEST_ADS", if (System.getenv("CI") == null) "true" else "false")
    }

    signingConfigs {
        // Chave de debug fixa, versionada no repositório: o APK gerado no PC e no GitHub Actions
        // tem a mesma assinatura, então dá para atualizar o app sem desinstalar.
        // (Não é uma chave secreta — para publicar em loja, crie uma chave de release própria.)
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Chave de upload da Google Play: NUNCA versionada. Vem dos secrets do GitHub Actions
        // (THORDEX_KEYSTORE_*) ou de um keystore.properties local (também fora do git).
        val localProps = rootProject.file("keystore.properties").takeIf { it.exists() }
            ?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }
        fun secret(env: String, prop: String): String? = System.getenv(env) ?: localProps?.getProperty(prop)
        val storePath = secret("THORDEX_KEYSTORE_FILE", "storeFile")
        if (storePath != null && file(storePath).exists()) {
            create("upload") {
                storeFile = file(storePath)
                storePassword = secret("THORDEX_KEYSTORE_PASSWORD", "storePassword")
                keyAlias = secret("THORDEX_KEY_ALIAS", "keyAlias") ?: "upload"
                keyPassword = secret("THORDEX_KEY_PASSWORD", "keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sem a chave de upload, o AAB sai sem assinatura (não serve para a Play, mas o build não quebra)
            signingConfigs.findByName("upload")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        noCompress += "db"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // OCR offline (modelo embutido no APK)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Modo "Jogo na TV" (câmera)
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    // Painel flutuante (Compose numa janela de serviço)
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    // Banner de rodapé (AdMob) + consentimento (UMP)
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")
    // O SDK de anúncios puxa um "listenablefuture" vazio; a câmera (CameraX) precisa da classe de verdade
    implementation("com.google.guava:guava:33.3.1-android")
    // QR code do Pix (página About)
    implementation("com.google.zxing:core:3.5.3")
}

// ---------------------------------------------------------------------------------------------
// Libera a captura de tela do OCR de forma permanente (sem o diálogo do Android a cada sessão).
// Rode com o Thor conectado: painel Gradle › ThorDex › app › Tasks › thordex › grantOcrPermission
val adbExecutable = androidComponents.sdkComponents.adb
tasks.register("grantOcrPermission") {
    group = "thordex"
    description = "adb shell appops set com.gabriel.thordex PROJECT_MEDIA allow (em todos os aparelhos conectados)"
    onlyIf { System.getenv("CI") == null } // no GitHub Actions não há aparelho
    doLast {
        val adbFile = runCatching { adbExecutable.get().asFile }.getOrNull()
        if (adbFile == null || !adbFile.exists()) { println("grantOcrPermission: adb não encontrado"); return@doLast }
        val adb = adbFile.absolutePath
        fun run(vararg args: String): Pair<Int, String> {
            val p = ProcessBuilder(adb, *args).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            return p.waitFor() to out.trim()
        }
        val serials = run("devices").second.lines().drop(1)
            .map { it.trim().split(Regex("\\s+")) }
            .filter { it.size >= 2 && it[1] == "device" }
            .map { it[0] }
        if (serials.isEmpty()) { println("grantOcrPermission: nenhum aparelho conectado ao adb"); return@doLast }
        serials.forEach { s ->
            val (code, out) = run("-s", s, "shell", "appops", "set", "com.gabriel.thordex", "PROJECT_MEDIA", "allow")
            val (_, check) = run("-s", s, "shell", "appops", "get", "com.gabriel.thordex", "PROJECT_MEDIA")
            println("[$s] " + if (code == 0) "PROJECT_MEDIA: $check" else "ignorado: $out")
        }
    }
}

// Roda a liberação automaticamente ao fim de cada build de debug (o Thor está conectado nessa hora).
// Na primeira instalação o app ainda não existe no aparelho e o comando é ignorado; a partir da segunda vale.
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy("grantOcrPermission") }
