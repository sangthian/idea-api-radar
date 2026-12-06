package io.github.lixidong.apiradar.plugin.action

import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import io.github.lixidong.apiradar.plugin.service.AgentAttachService
import io.github.lixidong.apiradar.plugin.service.EventBus
import com.sun.tools.attach.VirtualMachineDescriptor

class AttachAgentAction : AnAction() {

    private val log = thisLogger()

    private companion object {
        /** IDEA 自身及其构建/索引辅助进程的主类前缀，选中它们没有意义。 */
        val IDE_HELPER_PREFIXES = listOf(
            "org.jetbrains.idea.maven.server.",
            "org.jetbrains.jps.",
            "org.jetbrains.kotlin.daemon.",
            "org.gradle.",
            "worker.org.gradle.",
            "com.intellij.",
            "sun.tools.jps",
            "jdk.jcmd"
        )
    }

    override fun actionPerformed(e: AnActionEvent) {
        log.info("Attach action invoked")
        val project = e.project
        if (project == null) {
            log.warn("Attach action invoked without a project; ignored")
            return
        }
        val attachService = service<AgentAttachService>()
        val eventBus = service<EventBus>()

        // 只排除 IDEA 自己和它拉起的构建/索引类 JVM，避免用户误选：
        // Maven server、Kotlin 编译 daemon、Gradle daemon、JPS build 进程等都不是业务进程。
        val selfPid = ProcessHandle.current().pid().toString()
        val processes = attachService.listJavaProcesses()
            .filter { it.id() != selfPid }
            .filter { vm -> IDE_HELPER_PREFIXES.none { prefix -> vm.displayName().startsWith(prefix) } }

        log.info("Attach candidates: " + processes.joinToString(", ") { "${it.id()}:${it.displayName()}" })

        if (processes.isEmpty()) {
            Messages.showWarningDialog(
                project,
                "未发现可附加的 Java 进程。\n" +
                        "请确认目标进程已启动，且与 IDEA 使用同一 Windows 用户运行。",
                "API Radar"
            )
            return
        }

        val labels = processes.map { "${it.id()}  ${displayShortName(it)}" }

        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(labels)
            .setTitle("选择目标 Java 进程")
            .setItemChosenCallback { selected ->
                val idx = labels.indexOf(selected)
                if (idx < 0) return@setItemChosenCallback
                val target = processes[idx]
                doAttach(target, attachService, eventBus, project)
            }
            .createPopup()
            .showCenteredInCurrentWindow(project)
    }

    private fun doAttach(
        target: VirtualMachineDescriptor,
        attachService: AgentAttachService,
        eventBus: EventBus,
        project: com.intellij.openapi.project.Project,
    ) {
        try {
            val port = if (eventBus.port == 0) eventBus.start() else eventBus.port
            log.info("Attaching agent to pid=${target.id()} port=$port (${target.displayName()})")
            attachService.attach(target.id(), port)
            log.info("Attach finished for pid=${target.id()}")
            Messages.showInfoMessage(
                project,
                "已注入 Agent 到 PID ${target.id()}\n上报端口: $port\n\n" +
                        "现在去触发业务里的 RestTemplate 请求，事件会出现在底部 API Radar 面板。\n" +
                        "也可在 Settings → Tools → API Radar 调整阈值与 URL 过滤。",
                "API Radar"
            )
        } catch (e: Exception) {
            log.error("Attach failed for pid=${target.id()}", e)
            Messages.showErrorDialog(
                project,
                "Attach 失败: ${e.message}\n\n" +
                        "排查建议：\n" +
                        "1) 目标进程与 IDEA 需同一 Windows 用户启动\n" +
                        "2) 目标若是 JDK 8，插件需为最新版本（agent 字节码 Java 8）\n" +
                        "3) 详见 Help → Show Log in Explorer 中的 idea.log",
                "API Radar"
            )
        }
    }

    private fun displayShortName(vm: VirtualMachineDescriptor): String {
        val full = vm.displayName()
        // 简化显示：取主类或 jar 名
        return full.substringAfterLast('.').take(120)
    }
}
