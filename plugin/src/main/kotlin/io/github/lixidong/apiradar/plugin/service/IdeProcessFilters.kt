package io.github.lixidong.apiradar.plugin.service

/**
 * 判断一个 JVM 是否是 IDEA 自己的构建/索引辅助进程（Maven server、Kotlin 编译 daemon 等）。
 *
 * <p>自动 Attach 与手动 Attach 都用它做过滤，避免把 agent 注入到这些进程里。
 */
object IdeProcessFilters {

    private val IDE_HELPER_PREFIXES = listOf(
        "org.jetbrains.idea.maven.server.",
        "org.jetbrains.jps.",
        "org.jetbrains.kotlin.daemon.",
        "org.gradle.",
        "worker.org.gradle.",
        "com.intellij.",
        "sun.tools.jps",
        "jdk.jcmd"
    )

    fun isIdeHelper(displayName: String): Boolean =
        IDE_HELPER_PREFIXES.any { displayName.startsWith(it) }
}
