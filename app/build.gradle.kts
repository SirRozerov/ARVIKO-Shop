import java.util.Properties
import java.security.SecureRandom
// Módulo Android de la app de prueba. Requiere el Android SDK con sus licencias aceptadas.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "arviko.app"
    // Compose (BOM 2026.12) exige compilar contra Android 17 (API 37.1).
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        // Provisional: el applicationId definitivo depende del dominio o nombre que se elija.
        applicationId = "arviko.app.prueba"
        minSdk = 24
        targetSdk = 36
        versionCode = 42
        versionName = "0.24.0"
    }

    buildFeatures { compose = true; buildConfig = true }
    // Robolectric necesita los recursos de la app para las pruebas de pantallas.
    testOptions { unitTests.isIncludeAndroidResources = true }

    // Dos apps: «ARVIKO» (normal) y «ARVIKO + Telegram» (prototipo privado). La segunda lleva TDLib,
    // compilada en GitHub Actions y descomprimida en tdlib/ (fuera de Git), y las claves de Telegram
    // de local.properties (nunca en el repositorio).
    flavorDimensions += "canal"
    productFlavors {
        create("normal") { dimension = "canal" }
        create("telegram") {
            dimension = "canal"
            // Misma app que la normal (mismo applicationId y firma): se instala encima. Es la versión
            // con Telegram (TDLib); el APK que se publica es este, compilado sin claves.
            // TDLib compilada para 64 bits (arm64-v8a, la mayoría) y 32 bits (armeabi-v7a, teléfonos
            // baratos como el Galaxy A04, desde la 0.22).
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            // Las claves de local.properties solo entran con -Parviko.clavesLocales=true (APK personal de
            // pruebas, nunca se publica). Sin esa opción el APK no lleva claves: cada persona pone las suyas.
            val locales = Properties().apply {
                if (providers.gradleProperty("arviko.clavesLocales").orNull == "true")
                    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText.orNull?.let { load(it.reader()) }
            }
            buildConfigField("int", "TG_API_ID", (locales.getProperty("telegram.api_id") ?: "0").trim())
            buildConfigField("String", "TG_API_HASH", "\"" + (locales.getProperty("telegram.api_hash") ?: "").trim() + "\"")
        }
    }
    sourceSets {
        getByName("telegram") {
            java.srcDir(rootProject.file("tdlib/java"))
            jniLibs.srcDir(rootProject.file("tdlib/libs"))
        }
    }

    // Firma propia de ARVIKO: la llave y su contraseña están fuera del repositorio, en
    // ~/.config/arviko/firma.properties (solo legible por su dueña). Si no existe, se usa la de depuración.
    // Se lee con «providers» para que la caché de configuración note si el archivo aparece o cambia.
    val firma = Properties().apply {
        val archivo = File(System.getProperty("user.home"), ".config/arviko/firma.properties")
        providers.fileContents(objects.fileProperty().fileValue(archivo)).asText.orNull?.let { load(it.reader()) }
    }
    signingConfigs {
        if (!firma.isEmpty) create("arviko") {
            storeFile = File(firma.getProperty("storeFile"))
            storePassword = firma.getProperty("storePassword")
            keyAlias = firma.getProperty("keyAlias")
            keyPassword = firma.getProperty("keyPassword")
        }
    }

    buildTypes {
        // Versión «release»: optimizada con R8 y firmada con la llave propia de ARVIKO (desde la
        // 0.13, 3 dic 2026). Sin firma.properties se firma con la de depuración (solo para pruebas).
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (!firma.isEmpty) signingConfigs.getByName("arviko") else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // java.time (LocalDate, Instant) solo existe desde Android 8: en Android 7 lo aporta la desugarización.
        isCoreLibraryDesugaringEnabled = true
    }

    // Capa 3: biblioteca nativa con la clave oficial, solo al compilar con ella (necesita el NDK).
    if (providers.gradleProperty("arviko.claveOficial").orNull == "true") {
        ndkVersion = "28.2.13676358"
        externalNativeBuild { cmake { path = file("src/telegram/cpp/CMakeLists.txt"); version = "3.22.1" } }
        defaultConfig { externalNativeBuild { cmake {
            arguments += "-DARVIKO_GEN=" + layout.buildDirectory.dir("generated/arviko/cpp").get().asFile.absolutePath
        } } }
    }

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

// El archivo de correspondencias de Compose (solo para informes de fallos ofuscados) necesitaría
// descargar otra herramienta; no hace falta para la app.
composeCompiler { includeComposeMappingFile = false }

dependencies {
    implementation(project(":datos"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.core.ktx)
    // Revisión de alertas con la app cerrada (opcional, apagada de fábrica). Decisión del proyecto (3 dic 2026).
    implementation(libs.work.runtime)
    // Etapa 3 de seguridad (3 dic 2026): huella para desbloquear y base cifrada (SQLCipher, licencia BSD).
    implementation(libs.biometric)
    implementation(libs.sqlcipher)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    // Pruebas de pantallas en la computadora con Robolectric (sin teléfono). No van en el APK de publicación.
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

/*
 * Clave oficial de ARVIKO Shop (capas 1, 2 y 3, decisión del proyecto, 4 dic 2026).
 * Capa 1: la clave NUNCA está en el repositorio. Solo entra al compilar con -Parviko.claveOficial=true,
 *   desde ~/.config/arviko/clave-oficial.properties (api_id=… y api_hash=…), fuera de Git.
 * Capa 2: no se guarda tal cual: va mezclada con un flujo aleatorio distinto en cada compilación y con
 *   los trozos desordenados, en una cabecera C generada en build/ (fuera de Git).
 * Capa 3: esa cabecera solo la usa la biblioteca nativa (src/telegram/cpp), que además comprueba la
 *   firma del APK antes de dar la clave. En Kotlin solo queda la marca de que va incluida (D.n).
 * Sin la opción no se compila nada nativo y cada persona usa su propia clave, como hasta ahora.
 */
val claveOficialActiva = providers.gradleProperty("arviko.claveOficial").orNull == "true"
val archivoClaveOficial: File = providers.gradleProperty("arviko.claveOficialArchivo").orNull?.let(::File)
    ?: File(System.getProperty("user.home"), ".config/arviko/clave-oficial.properties")

abstract class GenerarClaveOficial : DefaultTask() {
    @get:Input abstract val activa: Property<Boolean>
    @get:OutputDirectory abstract val salida: DirectoryProperty

    @TaskAction fun generar() {
        val dir = salida.get().asFile.resolve("arviko/app/telegram/oficial")
        dir.mkdirs()
        dir.resolve("D.kt").writeText("package arviko.app.telegram.oficial\n\n/** Generado al compilar: si esta versión lleva la clave oficial (que está en la biblioteca nativa). */\n" +
            "internal object D { const val n = ${activa.get()} }\n")
    }
}

abstract class GenerarClaveNativa : DefaultTask() {
    @get:Input @get:Optional abstract val contenido: Property<String>
    @get:OutputDirectory abstract val salida: DirectoryProperty

    @TaskAction fun generar() {
        val dir = salida.get().asFile
        dir.mkdirs()
        val p = Properties()
        contenido.orNull?.let { p.load(it.reader()) }
        val id = p.getProperty("api_id")?.trim()?.toIntOrNull()
        val hash = p.getProperty("api_hash")?.trim()?.lowercase()?.takeIf { Regex("[0-9a-f]{32}").matches(it) }
        if (id == null || hash == null)
            throw GradleException("Falta o está mal ~/.config/arviko/clave-oficial.properties (api_id=números, api_hash=32 hex).")
        val azar = SecureRandom()
        val s = azar.nextInt(); var t = azar.nextInt()
        while (s xor t == 0) t = azar.nextInt()
        var x = s xor t
        fun siguiente(): Int { x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5); return x }
        val bytes = hash.toByteArray()
        val orden = bytes.indices.toList().shuffled(azar)
        val valores = orden.map { ((bytes[it].toInt() and 0xff) xor (siguiente() and 0xff)) }
        val idMasc = id xor siguiente()
        fun hex(v: Int) = "0x" + Integer.toHexString(v) + "u"
        dir.resolve("clave.h").writeText("""
            /* Generado al compilar. NUNCA se guarda en Git. */
            #define ARVK_N ${bytes.size}
            #define ARVK_S ${hex(s)}
            #define ARVK_T ${hex(t)}
            #define ARVK_I ${hex(idMasc)}
            static const uint8_t ARVK_P[${bytes.size}] = {${orden.joinToString(",")}};
            static const uint8_t ARVK_V[${bytes.size}] = {${valores.joinToString(",")}};
        """.trimIndent() + "\n")
    }
}

val dirClaveNativa = layout.buildDirectory.dir("generated/arviko/cpp")
val generarClaveNativa = tasks.register<GenerarClaveNativa>("generarClaveNativa") {
    if (claveOficialActiva) contenido.set(providers.fileContents(objects.fileProperty().fileValue(archivoClaveOficial)).asText)
    salida.set(dirClaveNativa)
}
// La biblioteca nativa necesita la cabecera antes de configurarse.
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach { dependsOn(generarClaveNativa) }

androidComponents {
    onVariants(selector().withFlavor("canal" to "telegram")) { v ->
        val nombre = v.name.replaceFirstChar { it.uppercase() }
        val tarea = tasks.register<GenerarClaveOficial>("generarClaveOficial$nombre") { activa.set(claveOficialActiva) }
        v.sources.java?.addGeneratedSourceDirectory(tarea, GenerarClaveOficial::salida)
    }
}

/*
 * Robolectric con Android 16 (SDK 36) necesita Java 21 para las pruebas de pantallas.
 * Se usa el Java 21 del sistema si existe; la compilación sigue con el JDK 17 de siempre.
 */
val java21 = File("/usr/lib/jvm/java-21-openjdk-amd64/bin/java")
tasks.withType<Test>().configureEach { if (java21.exists()) executable = java21.path }
