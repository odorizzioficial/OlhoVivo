import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Versão em um lugar só: usada no app e no nome do arquivo gerado.
val versaoApp = "1.10.0"
val versaoCodigo = 17

android {
    namespace = "com.odorizzi.olhovivo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.odorizzi.olhovivo"
        minSdk = 26
        targetSdk = 35
        versionCode = versaoCodigo
        versionName = versaoApp
        resourceConfigurations += listOf("pt-rBR", "en", "es")

        // Nuvem P2P da Xiongmai/JFTech (ICSee/Xmeye) para ver as câmeras fora de casa.
        // As chaves podem vir daqui (local.properties) ou ser digitadas no app.
        val props = Properties().apply {
            rootProject.file("jftech.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        fun chave(nome: String) = (props.getProperty(nome) ?: "").replace("\"", "")
        buildConfigField("String", "JF_APP_UUID", "\"${chave("jf.appUuid")}\"")
        buildConfigField("String", "JF_APP_KEY", "\"${chave("jf.appKey")}\"")
        buildConfigField("String", "JF_APP_SECRET", "\"${chave("jf.appSecret")}\"")
        buildConfigField("int", "JF_MOVED_CARD", chave("jf.movedCard").toIntOrNull()?.toString() ?: "0")
    }

    /**
     * Assinatura lida de variáveis de ambiente (igual ao Fecha Tudo Plus):
     * no GitHub Actions vem dos secrets; na sua máquina o Android Studio usa
     * o diálogo de sempre.
     */
    signingConfigs {
        // Chave fixa do app (keystore.properties na raiz do projeto). Precisa ser
        // sempre a mesma: o login Google é cadastrado com a SHA-1 dela.
        val chaveProps = rootProject.file("keystore.properties")
        val chave = Properties().apply { if (chaveProps.exists()) chaveProps.inputStream().use { load(it) } }
        create("release") {
            val caminhoChave = System.getenv("KEYSTORE_FILE")
            if (chave.getProperty("storeFile") != null) {
                storeFile = rootProject.file(chave.getProperty("storeFile"))
                storePassword = chave.getProperty("storePassword")
                keyAlias = chave.getProperty("keyAlias")
                keyPassword = chave.getProperty("keyPassword")
            } else if (caminhoChave != null) {
                storeFile = file(caminhoChave)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Mesma chave no debug, para o login Google funcionar rodando pelo Android Studio.
            val r = signingConfigs.getByName("release")
            if (r.storeFile != null) signingConfig = r
        }
        release {
            val assinaturaRelease = signingConfigs.getByName("release")
            // Sem chave própria, assina com a chave de teste: dá para instalar o
            // APK otimizado (bem mais rápido que o de depuração) direto no celular.
            signingConfig = if (assinaturaRelease.storeFile != null) assinaturaRelease else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // O Media3 marca boa parte da API de RTSP como "instável"; o uso aqui é
    // o documentado e não deve travar o build de release.
    lint {
        disable += "UnsafeOptInUsageError"
        abortOnError = false
        checkReleaseBuilds = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val arquivo = output as? com.android.build.api.variant.impl.VariantOutputImpl
            arquivo?.outputFileName?.set("OlhoVivo-$versaoApp-${variant.name}.apk")
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Vídeo ao vivo das câmeras (RTSP, H.264/H.265, áudio AAC/G.711)
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")

    // Digital, rosto, PIN, padrão ou senha do celular
    implementation("androidx.biometric:biometric:1.1.0")

    // QR Code do número de série da câmera (tela "Sobre o dispositivo")
    implementation("com.google.zxing:core:3.5.3")

    // Vigia com IA: detector offline (TensorFlow Lite) e, opcional, Claude pela SDK oficial
    implementation("org.tensorflow:tensorflow-lite:2.16.1")
    implementation("com.anthropic:anthropic-java:3.26.0")

    // Leitor de QR Code (câmera sem pedir permissão) e leitura de QR em foto da galeria
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    implementation("com.google.android.gms:play-services-mlkit-barcode-scanning:18.3.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // Login Google + pasta oculta do app no Google Drive (backup).
    implementation("com.google.android.gms:play-services-auth:21.3.0")

    // SDK oficial da JFTech (FunSDK) para a nuvem P2P das câmeras ICSee/Xmeye:
    // conecta pelo número de série, sem abrir portas no roteador.
    // https://github.com/jlinklab/jlink-funsdk-android-demo (aar copiado do exemplo deles)
    implementation(files("libs/libxmfunsdk-release.aar"))
    implementation("io.github.xmcamera:uilibrary:2.2")
    implementation("com.alibaba:fastjson:1.1.72.android")
    implementation("org.apache.commons:commons-lang3:3.12.0")
    implementation("com.squareup.okhttp3:okhttp:4.9.2")
    implementation("com.squareup.okhttp3:logging-interceptor:4.9.2")
    implementation("com.squareup.retrofit2:retrofit:2.9.0")
    implementation("com.squareup.retrofit2:converter-gson:2.9.0")
    implementation("com.google.code.gson:gson:2.10.1")
    implementation("io.reactivex.rxjava2:rxandroid:2.1.1")
    implementation("io.reactivex.rxjava2:rxjava:2.2.21")
    implementation("com.blankj:utilcodex:1.31.0")
    implementation("org.greenrobot:eventbus:3.2.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
