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
import io.github.lixidong.apiradar.plugin.ApiRadarBundle
import io.github.lixidong.apiradar.plugin.service.AgentAttachService
import io.github.lixidong.apiradar.plugin.service.ApiRadarSettings
import io.github.lixidong.apiradar.plugin.service.EventBus
import io.github.lixidong.apiradar.plugin.service.IdeProcessFilters

/**
 * 手动 Attach：列出业务 Java 进程，选中后注入 agent。
 * 支持从 Tools 菜单和 API Radar 工具窗工具栏触发。
 */
class AttachAgentAction : AnAction(
    ApiRadarBundle.message("action.attach"),
    ApiRadarBundle.message("action.attach.description"),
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
                ApiRadarBundle.message("attach.noProcesses"),
                "API Radar"
            )
            return
        }

        val labels = processes.map { "${it.id()}  ${displayShortName(it)}" }

        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(labels)
            .setTitle(ApiRadarBundle.message("attach.chooseProcess"))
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
                ApiRadarBundle.message("attach.success", target.id(), port),
                "API Radar"
            )
        } catch (e: Exception) {
            log.error("Attach failed for pid=${target.id()}", e)
            Messages.showErrorDialog(
                project,
                ApiRadarBundle.message("attach.failed", e.message ?: ""),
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
