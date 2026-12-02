import org.gradle.api.tasks.bundling.Zip
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("java")
    kotlin("jvm")
    id("org.jetbrains.intellij.platform") version "2.1.0"
}

val pluginGroup: String by project
val pluginVersion: String by project
val pluginSinceBuild: String by project
val platformVersion: String by project
val javaVersion: String by project

// 可选：如果本机已安装目标 IDE，可在 gradle.properties 里配置 platformLocalPath
// 直接复用本地安装目录，构建时不再联网下载 ~800MB 的平台包。
val platformLocalPath: String? = (findProperty("platformLocalPath") as String?)
    ?.trim()
    ?.takeIf { it.isNotEmpty() }

group = pluginGroup
version = pluginVersion

repositories {
    maven("https://maven.aliyun.com/repository/public")
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    // 目标平台固定为 IntelliJ IDEA Community 2023.3.2（build 233）。
    // 只依赖社区版即可：插件仅使用 platform + com.intellij.java 的公开 API。
    intellijPlatform {
        if (platformLocalPath != null) {
            local(platformLocalPath)
        } else {
            intellijIdeaCommunity(platformVersion)
        }
        bundledPlugin("com.intellij.java")
    }

    // JSON 解析（轻量，避免引入 Jackson 等大库与 IDE 内嵌冲突）
    implementation("com.google.code.gson:gson:2.11.0")
}

intellijPlatform {
    // 本插件没有 .form 表单、也不需要 @NotNull 字节码注入，关闭 instrumentCode
    // 可以避免额外拉取 java-compiler-ant-tasks（本地 IDE 不附带该 jar）。
    instrumentCode = false
    // 不在构建期启动 IDE 建搜索索引（本插件无需要被 Settings 搜索的扩展点）
    buildSearchableOptions = false

    pluginConfiguration {
        name = "API Radar"
        version = pluginVersion
        ideaVersion {
            // 2023.3.2 = 233.*；不设置 untilBuild，表示对更高版本保持兼容
            sinceBuild = pluginSinceBuild
        }
    }
}

java {
    sourceCompatibility = JavaVersion.toVersion(javaVersion)
    targetCompatibility = JavaVersion.toVersion(javaVersion)
}

// 产物命名：api-radar-<version>.zip / api-radar-<version>.jar
base {
    archivesName = "api-radar"
}

tasks.named<Zip>("buildPlugin") {
    archiveBaseName.set("api-radar")
}

// Kotlin 1.9.x 的标准写法：在 KotlinCompile 任务上指定 jvmTarget
tasks.withType<KotlinCompile>().configureEach {
    kotlinOptions {
        jvmTarget = javaVersion
    }
}

tasks {
    // 把 agent fat jar 复制进插件资源（运行时由 AgentAttachService 释放到临时目录）
    processResources {
        dependsOn(":agent:agentJar")
        from(project(":agent").tasks.named("agentJar")) {
            into("agent")
            rename { "api-radar-agent.jar" }
        }
    }
}
