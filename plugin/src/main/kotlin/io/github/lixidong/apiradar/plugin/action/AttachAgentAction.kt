package io.github.lixidong.apiradar.plugin.action

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.sun.tools.attach.VirtualMachineDescriptor
import io.github.lixidong.apiradar.plugin.service.AgentAttachService
import io.github.lixidong.apiradar.plugin.service.ApiRadarSettings
import io.github.lixidong.apiradar.plugin.service.EventBus
import io.github.lixidong.apiradar.plugin.service.IdeProcessFilters

/**
 * 手动 Attach：列出业务 Java 进程，选中后注入 agent。
 * 支持从 Tools 菜单和 API Radar 工具窗工具栏触发。
 */
class AttachAgentAction : AnAction(
    "Attach",
    "Attach API Radar agent to a running Java process",
    AllIcons.Actions.Execute
) {

    private val log = thisLogger()

    override fun actionPerformed(e: AnActionEvent) {
        log.info("Attach action invoked")
        val project = e.project
        if (project == null) {
            log.warn("Attach action invoked without a project; ignored")
            return
        }
        val attachService = service<AgentAttachService>()
        val eventBus = service<EventBus>()

        // 排除 IDEA 自己和它拉起的构建/索引类 JVM，避免误选。
        val selfPid = ProcessHandle.current().pid().toString()
        val processes = attachService.listJavaProcesses()
            .filter { it.id() != selfPid }
            .filter { vm -> !IdeProcessFilters.isIdeHelper(vm.displayName()) }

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
        project: Project,
    ) {
        try {
            val port = if (eventBus.port == 0) eventBus.start() else eventBus.port
            log.info("Attaching agent to pid=${target.id()} port=$port (${target.displayName()})")
            attachService.attach(target.id(), port)
            if (target.displayName().isNotBlank()) {
                // 记住目标，应用重启后 AutoAttachService 会自动重新注入
                ApiRadarSettings.getInstance().lastAttachMainClass = target.displayName()
            }
            log.info("Attach finished for pid=${target.id()}")
            Messages.showInfoMessage(
                project,
                "已注入 Agent 到 PID ${target.id()}\n上报端口: $port\n\n" +
                        "现在去触发业务里的 RestTemplate 请求，事件会出现在底部 API Radar 面板。\n" +
                        "下次同名进程启动时会自动 Attach（可在 Settings → Tools → API Radar 关闭）。",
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
