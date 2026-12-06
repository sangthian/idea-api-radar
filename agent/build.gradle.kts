import org.gradle.api.tasks.compile.JavaCompile

plugins {
    id("java")
}

val pluginGroup: String by project
val pluginVersion: String by project

group = pluginGroup
version = pluginVersion

java {
    // Agent 运行在目标业务 JVM 里：目标可能是 JDK 8（Spring Boot 2.x），
    // 因此字节码必须是 Java 8，否则 loadAgent 会抛 UnsupportedClassVersionError。
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

// 用 --release 8 编译，保证不会误用 JDK 9+ 的 API（否则在 JDK 8 上运行会 NoSuchMethodError）。
tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
}

dependencies {
    implementation("net.bytebuddy:byte-buddy:1.15.11")
    implementation("net.bytebuddy:byte-buddy-agent:1.15.11")
    // 不引入 gson，避免与目标项目类冲突；agent 内手写极简 JSON 序列化
}

tasks.jar {
    manifest {
        attributes(
            "Premain-Class" to "io.github.lixidong.apiradar.agent.ApiRadarAgent",
            "Agent-Class" to "io.github.lixidong.apiradar.agent.ApiRadarAgent",
            "Can-Redefine-Classes" to "true",
            "Can-Retransform-Classes" to "true",
            "Boot-Class-Path" to "api-radar-agent.jar"
        )
    }
}

// 把 ByteBuddy 等依赖打进 fat jar，避免目标项目缺依赖
val agentJar by tasks.registering(Jar::class) {
    archiveClassifier.set("all")
    archiveBaseName.set("api-radar-agent")

    manifest {
        attributes(
            "Premain-Class" to "io.github.lixidong.apiradar.agent.ApiRadarAgent",
            "Agent-Class" to "io.github.lixidong.apiradar.agent.ApiRadarAgent",
            "Can-Redefine-Classes" to "true",
            "Can-Retransform-Classes" to "true"
        )
    }

    from(sourceSets.main.get().output)

    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith("jar") }
            .map { zipTree(it) }
    })

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
}

configurations {
    create("agentJar") {
        isCanBeResolved = false
        isCanBeConsumed = true
    }
}

artifacts {
    add("agentJar", agentJar)
}
