plugins {
    kotlin("jvm") version "2.3.0"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "local"
version = "1.0.4"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Rider 대상. useInstaller=false 가 Rider에서는 필수다.
        val riderHomeProp = providers.gradleProperty("riderHome").orNull
        if (!riderHomeProp.isNullOrBlank()) {
            local(file(riderHomeProp))
        } else {
            create("RD", providers.gradleProperty("platformVersion").get()) {
                useInstaller = false
            }
        }
        // Rider 2026.2부터 솔루션 관련 클래스가 이 모듈로 분리됐다.
        bundledModule("intellij.rider.rdclient.dotnet")
    }

    // 내부 API 클래스가 위 의존성으로 안 잡히면, 설치된 Rider의 lib jar들을
    // 컴파일 전용으로 직접 참조한다. gradle.properties의 riderHome을 채울 것.
    // (실행 시에는 Rider 자체 jar를 쓰므로 패키지에 포함되지 않는다.)
    val riderHome = providers.gradleProperty("riderHome").orNull
    if (!riderHome.isNullOrBlank()) {
        compileOnly(fileTree("$riderHome/lib") { include("**/*.jar") })
        compileOnly(fileTree("$riderHome/plugins") { include("**/lib/*.jar") })
    }

    // 순수 로직(ProxyAuth) 단위 테스트. IntelliJ 테스트 프레임워크는 쓰지 않는다.
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = providers.gradleProperty("pluginUntilBuild")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
}

tasks.withType<org.jetbrains.intellij.platform.gradle.tasks.GenerateManifestTask>().configureEach {
    kotlinJvmTarget.set("25")
}

