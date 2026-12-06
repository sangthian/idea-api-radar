package io.github.lixidong.apiradar.plugin.service

import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

/**
 * 项目启动时激活 [AutoAttachService]，这样即使用户没打开 API Radar 面板，
 * Run/Debug 启动应用也能自动注入 agent。
 */
class AutoAttachStarter : ProjectActivity {

    override suspend fun execute(project: Project) {
        project.service<AutoAttachService>()
    }
}
