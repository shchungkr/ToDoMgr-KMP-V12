import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.sqldelight)
}

// 버전은 git tag에서 읽거나 기본값 사용
val versionFromFile: String = rootProject.file("version.properties").takeIf { it.exists() }
    ?.readLines()?.firstOrNull { it.startsWith("version=") }?.removePrefix("version=")?.trim()
    ?: "1.0.0"
val appVersion: String = System.getenv("APP_VERSION")?.takeIf { it.isNotBlank() }
    ?: (System.getenv("GITHUB_REF_NAME")
        ?.removePrefix("v")
        ?.takeIf { it.matches(Regex("""\d+\.\d+\.\d+""")) })
    ?: versionFromFile

kotlin {
    jvmToolchain(17)
    jvm("desktop")

    sourceSets {
        val desktopMain by getting {
            dependencies {
                implementation(project(":shared"))
                implementation(compose.desktop.currentOs)
                implementation(compose.material3)
                implementation(compose.materialIconsExtended)
                implementation(libs.coroutines.swing)
                implementation(libs.sqldelight.driver.sqlite)
                implementation(libs.sqldelight.coroutines)
                implementation(libs.dbx.core)
                implementation(libs.okhttp)
                implementation("org.json:json:20240303")
            }
        }
    }
}

sqldelight {
    databases {
        create("AppDatabase") {
            packageName.set("com.done.app.db")
            srcDirs("src/desktopMain/sqldelight")
        }
    }
    linkSqlite.set(true)
}

compose.desktop {
    application {
        mainClass = "com.done.app.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi)

            packageName    = "ToDoMgr"
            packageVersion = appVersion
            description    = "A simple, cross-platform To-Do manager"
            copyright      = "© 2025 shchung"
            vendor         = "shchung"

            modules(
                "java.sql",
                "java.naming",
                "java.logging",
                "java.desktop",
                "jdk.unsupported",
                // 네트워크/HTTPS (Dropbox 동기화 필수)
                "java.net.http",
                "jdk.crypto.ec",
                "jdk.crypto.cryptoki",
                "jdk.security.auth",
                "java.security.jgss",
                "jdk.zipfs",
                // Windows 트레이 메뉴(AWT 네이티브 메뉴) 한글: MS949 변환기·로케일 데이터가 있어야 네모(□)로 안 깨짐
                "jdk.charsets",
                "jdk.localedata"
            )

            macOS {
                bundleID    = "com.done.app"
                appCategory = "public.app-category.productivity"
                iconFile.set(project.file("src/desktopMain/resources/AppIcon.icns"))
            }

            windows {
                menuGroup      = "ToDoMgr"
                perUserInstall = true
                upgradeUuid    = "A1B2C3D4-E5F6-7890-ABCD-EF1234567890"
                iconFile.set(project.file("src/desktopMain/resources/AppIcon.ico"))
                shortcut       = true
                dirChooser     = true
            }
        }

        jvmArgs(
            "-Xmx512m",
            "-Xms128m",
            "-Dfile.encoding=UTF-8",
            "-Dtodomgr.version=$appVersion"   // 앱 화면(About)에서 같은 버전 표시
        )
    }
}

// 컴파일 타임 UTF-8 강제 (Windows 빌드 환경 한글 깨짐 방지)
tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    kotlinOptions.freeCompilerArgs += listOf("-Xjvm-default=all")
}
tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
