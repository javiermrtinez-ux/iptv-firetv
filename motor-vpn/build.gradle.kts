import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.OutputDirectory

// Sustituye a main/build.gradle.kts de ics-openvpn (GPLv2) para compilarlo como biblioteca, sin su interfaz
plugins { id("com.android.library") }

android {
    namespace = "de.blinkt.openvpn"
    compileSdk = 37
    ndkVersion = "30.0.14904198"
    buildFeatures {
        aidl = true
        buildConfig = true
    }
    defaultConfig {
        minSdk = 24
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
        aarMetadata { minCompileSdk = 34 } // la app se compila con la 34
    }
    externalNativeBuild { cmake { path = File("${projectDir}/src/main/cpp/CMakeLists.txt") } }
    sourceSets { getByName("main") { assets.directories.add("build/ovpnassets") } }
    flavorDimensions += listOf("implementation", "ovpnimpl")
    productFlavors {
        create("skeleton") { dimension = "implementation" }
        create("ovpn2") {
            dimension = "ovpnimpl"
            buildConfigField("boolean", "openvpn3", "false")
        }
    }
    compileOptions {
        targetCompatibility = JavaVersion.VERSION_17
        sourceCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            // OpenVPN 3 y la prueba de velocidad no se usan: 14 MB menos por arquitectura
            excludes += listOf("**/libovpn3.so", "**/libosslspeedtest.so")
        }
    }
}

abstract class GenerateSwigTask : Exec() {
    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty
}

androidComponents {
    onVariants(selector().all()) { variant ->
        val base = layout.buildDirectory.dir("generated/source/ovpn3swig/${variant.name}")
        val task = tasks.register<GenerateSwigTask>("generateOpenVPN3Swig${variant.name}") {
            val dir = base.get().asFile.resolve("net/openvpn/ovpn3")
            outputDir.set(base)
            doFirst { mkdir(dir) }
            commandLine("swig", "-outdir", dir.absolutePath, "-outcurrentdir", "-c++", "-java", "-package", "net.openvpn.ovpn3",
                "-Isrc/main/cpp/openvpn3/client", "-Isrc/main/cpp/openvpn3/", "-DOPENVPN_PLATFORM_ANDROID",
                "-o", "$dir/ovpncli_wrap.cxx", "-oh", "$dir/ovpncli_wrap.h", "src/main/cpp/openvpn3/client/ovpncli.i")
        }
        variant.sources.java?.addGeneratedSourceDirectory(task, GenerateSwigTask::outputDir)
    }
}

dependencies {
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.core.ktx)
}
