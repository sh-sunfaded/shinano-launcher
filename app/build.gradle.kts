import java.awt.AlphaComposite
import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(17)
}

/**
 * ENG-29: 共有シート「咲季に投げる」専用アイコンの自動生成タスク。
 * - 非公開ローカル素材(local-assets/mini-saki-icon/、.gitignore 対象)があれば
 *   mipmap-anydpi-v26 の adaptive icon と旧端末向け各密度 PNG を生成する。
 * - 素材がない公開リポジトリ環境では、従来の ic_launcher へ安全にフォールバックする。
 */
abstract class GenerateShareSakiIconResTask : DefaultTask() {

    @get:InputFiles
    @get:Optional
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val localAssetFiles: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fallbackMipmapFiles: ConfigurableFileCollection

    @get:Input
    abstract val localAssetDirPath: Property<String>

    @get:Input
    abstract val fallbackResDirPath: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val out = outputDir.get().asFile
        if (out.exists()) out.deleteRecursively()
        out.mkdirs()

        val assetDir = File(localAssetDirPath.get())
        val fgSource = File(assetDir, "saki-adaptive-foreground-432.png").takeIf { it.isFile }
        val squareSource = File(assetDir, "saki-icon-512.png").takeIf { it.isFile }
        val bgSource = File(assetDir, "saki-adaptive-background-432.png").takeIf { it.isFile }
        val bgColorHex = File(assetDir, "background.txt")
            .takeIf { it.isFile }
            ?.readText()
            ?.trim()
            ?.takeIf { Regex("^#[0-9A-Fa-f]{6}$").matches(it) }
            ?: "#FCE8EC"

        if (fgSource != null || squareSource != null) {
            generateCustomIcons(out, fgSource, squareSource, bgSource, bgColorHex)
        } else {
            generateFallbackIcons(out, File(fallbackResDirPath.get()))
        }
    }

    private fun generateCustomIcons(
        out: File,
        fgSource: File?,
        squareSource: File?,
        bgSource: File?,
        bgColorHex: String,
    ) {
        val fgDir = File(out, "drawable-xxxhdpi").apply { mkdirs() }
        val fgDest = File(fgDir, "ic_share_saki_foreground.png")
        if (fgSource != null) {
            fgSource.copyTo(fgDest, overwrite = true)
        } else {
            val src = ImageIO.read(squareSource!!)
            val canvas = BufferedImage(432, 432, BufferedImage.TYPE_INT_ARGB)
            val g = canvas.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            // Adaptive icon の安全圏(中央 66.7% = 288px)に顔を収める
            val safe = 288
            val offset = (432 - safe) / 2
            g.clip = Ellipse2D.Double(offset.toDouble(), offset.toDouble(), safe.toDouble(), safe.toDouble())
            g.drawImage(src, offset, offset, safe, safe, null)
            g.dispose()
            ImageIO.write(canvas, "png", fgDest)
        }

        if (bgSource != null) {
            bgSource.copyTo(File(fgDir, "ic_share_saki_background.png"), overwrite = true)
        } else {
            val bgXmlDir = File(out, "drawable").apply { mkdirs() }
            File(bgXmlDir, "ic_share_saki_background.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <vector xmlns:android="http://schemas.android.com/apk/res/android"
                    android:width="108dp"
                    android:height="108dp"
                    android:viewportWidth="108"
                    android:viewportHeight="108">
                    <path
                        android:fillColor="$bgColorHex"
                        android:pathData="M0,0h108v108h-108z" />
                </vector>
                """.trimIndent() + "\n"
            )
        }

        val anydpiDir = File(out, "mipmap-anydpi-v26").apply { mkdirs() }
        val adaptiveXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@drawable/ic_share_saki_background" />
                <foreground android:drawable="@drawable/ic_share_saki_foreground" />
            </adaptive-icon>
        """.trimIndent() + "\n"
        File(anydpiDir, "ic_share_saki.xml").writeText(adaptiveXml)
        File(anydpiDir, "ic_share_saki_round.xml").writeText(adaptiveXml)

        // 旧端末互換・ツール互換のため各密度 PNG(四角 + 丸)を生成
        val legacyBase: BufferedImage = if (squareSource != null) {
            ImageIO.read(squareSource)
        } else {
            val fgImg = ImageIO.read(fgDest)
            val composed = BufferedImage(432, 432, BufferedImage.TYPE_INT_ARGB)
            val g = composed.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            if (bgSource != null) {
                g.drawImage(ImageIO.read(bgSource), 0, 0, 432, 432, null)
            } else {
                g.color = Color.decode(bgColorHex)
                g.fillRect(0, 0, 432, 432)
            }
            g.drawImage(fgImg, 0, 0, 432, 432, null)
            g.dispose()
            // Adaptive icon の中央 72/108 (= 288px) を切り出して旧アイコン比率に合わせる
            composed.getSubimage(72, 72, 288, 288)
        }

        val densities = listOf(
            "mipmap-mdpi" to 48,
            "mipmap-hdpi" to 72,
            "mipmap-xhdpi" to 96,
            "mipmap-xxhdpi" to 144,
            "mipmap-xxxhdpi" to 192,
        )
        for ((dirName, size) in densities) {
            val dir = File(out, dirName).apply { mkdirs() }
            ImageIO.write(scaleSquare(legacyBase, size), "png", File(dir, "ic_share_saki.png"))
            ImageIO.write(scaleRound(legacyBase, size), "png", File(dir, "ic_share_saki_round.png"))
        }
    }

    private fun generateFallbackIcons(out: File, fallbackResDir: File) {
        val anydpiDir = File(out, "mipmap-anydpi-v26").apply { mkdirs() }
        val fallbackXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@drawable/ic_launcher_background" />
                <foreground android:drawable="@drawable/ic_launcher_foreground" />
                <monochrome android:drawable="@drawable/ic_launcher_foreground" />
            </adaptive-icon>
        """.trimIndent() + "\n"
        File(anydpiDir, "ic_share_saki.xml").writeText(fallbackXml)
        File(anydpiDir, "ic_share_saki_round.xml").writeText(fallbackXml)

        val densities = listOf("mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi")
        for (dirName in densities) {
            val srcDir = File(fallbackResDir, dirName)
            val dstDir = File(out, dirName).apply { mkdirs() }
            val square = File(srcDir, "ic_launcher.webp")
            val round = File(srcDir, "ic_launcher_round.webp")
            if (square.isFile) square.copyTo(File(dstDir, "ic_share_saki.webp"), overwrite = true)
            if (round.isFile) round.copyTo(File(dstDir, "ic_share_saki_round.webp"), overwrite = true)
        }
    }

    private fun scaleSquare(src: BufferedImage, size: Int): BufferedImage {
        val dst = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = dst.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(src, 0, 0, size, size, null)
        g.dispose()
        return dst
    }

    private fun scaleRound(src: BufferedImage, size: Int): BufferedImage {
        val scaled = scaleSquare(src, size)
        val dst = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = dst.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.fill(Ellipse2D.Double(0.0, 0.0, size.toDouble(), size.toDouble()))
        g.composite = AlphaComposite.SrcIn
        g.drawImage(scaled, 0, 0, null)
        g.dispose()
        return dst
    }
}

val shareSakiIconOverridePath = providers.gradleProperty("shareSakiIconDir").orNull
val shareSakiIconDir: File = if (!shareSakiIconOverridePath.isNullOrBlank()) {
    File(shareSakiIconOverridePath)
} else {
    rootProject.file("local-assets/mini-saki-icon")
}

androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { it.uppercase() }
        val genTask = tasks.register<GenerateShareSakiIconResTask>("generate${capName}ShareSakiIconRes") {
            localAssetDirPath.set(shareSakiIconDir.absolutePath)
            fallbackResDirPath.set(project.file("src/main/res").absolutePath)
            localAssetFiles.from(
                project.fileTree(shareSakiIconDir) {
                    include("saki-adaptive-foreground-432.png", "saki-icon-512.png", "saki-adaptive-background-432.png", "background.txt")
                }
            )
            fallbackMipmapFiles.from(
                project.fileTree("src/main/res") {
                    include("mipmap-*/ic_launcher*.webp")
                }
            )
        }
        variant.sources.res?.addGeneratedSourceDirectory(genTask, GenerateShareSakiIconResTask::outputDir)
    }
}

// release の署名: ルートの keystore.properties(Git 管理外)があればそれを使い、なければ debug 署名にする。
// keystore.properties の形式: storeFile=<keystore へのパス> / storePassword / keyAlias / keyPassword
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.shinano.launcher"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "dev.shinano.launcher"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // R8 を有効にする。Android Studio のテンプレートにあった packageScope(androidx / kotlin / kotlinx を
            // 最適化の対象に広げる指定)は、kotlin.sequences の再パッケージで IllegalAccessError を起こすため外した。
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
