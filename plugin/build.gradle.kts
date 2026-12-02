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
        intellijIdeaCommunity(platformVersion)
        bundledPlugin("com.intellij.java")
    }

    // JSON 解析（轻量，避免引入 Jackson 等大库与 IDE 内嵌冲突）
    implementation("com.google.code.gson:gson:2.11.0")
}

intellijPlatform {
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
