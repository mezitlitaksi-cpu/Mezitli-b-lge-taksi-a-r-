import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.mersigo.yolcu"
    compileSdk = 35

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    defaultConfig {
        applicationId = "com.mersigo.yolcu"
        minSdk = 26
        targetSdk = 33
        versionCode = 13
        versionName = "2.3"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    // MapLibre geçişi: eski harita kodu taşınırken geçici birlikte bulunma.
    implementation("org.maplibre.gl:android-sdk-opengl:13.6.1")
    implementation("org.maplibre.gl:android-plugin-annotation:4.0.0")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-functions")
}

val generatedCustomerSounds = layout.buildDirectory.dir("generated/res/customerNotificationSounds")

android.sourceSets.getByName("main").res.srcDir(generatedCustomerSounds)

tasks.register("generateCustomerNotificationSounds") {
    outputs.dir(generatedCustomerSounds)
    doLast {
        val rawDir = File(generatedCustomerSounds.get().asFile, "raw")
        rawDir.mkdirs()

        fun writeTone(fileName: String, notes: IntArray) {
            val sampleRate = 22050
            val noteSeconds = 0.14
            val gapSeconds = 0.045
            val samples = notes.sumOf { (sampleRate * noteSeconds).toInt() } +
                ((notes.size - 1).coerceAtLeast(0) * (sampleRate * gapSeconds).toInt())
            val pcm = ByteBuffer.allocate(samples * 2).order(ByteOrder.LITTLE_ENDIAN)
            notes.forEachIndexed { noteIndex, frequency ->
                val noteSamples = (sampleRate * noteSeconds).toInt()
                for (i in 0 until noteSamples) {
                    val fadeIn = (i / (sampleRate * 0.012)).coerceIn(0.0, 1.0)
                    val fadeOut = ((noteSamples - i) / (sampleRate * 0.035)).coerceIn(0.0, 1.0)
                    val envelope = minOf(fadeIn, fadeOut)
                    val wave = sin(2.0 * PI * frequency * i / sampleRate)
                    pcm.putShort((wave * envelope * 10500.0).toInt().toShort())
                }
                if (noteIndex < notes.lastIndex) {
                    repeat((sampleRate * gapSeconds).toInt()) { pcm.putShort(0) }
                }
            }
            val audio = pcm.array()
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + audio.size)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1.toShort())
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2.toShort())
            header.putShort(16.toShort())
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(audio.size)
            File(rawDir, "$fileName.wav").writeBytes(header.array() + audio)
        }

        writeTone("driver_rejected", intArrayOf(880, 587))
        writeTone("driver_cancelled", intArrayOf(523, 659, 784))
    }
}

tasks.named("preBuild").configure {
    dependsOn("generateCustomerNotificationSounds")
}
