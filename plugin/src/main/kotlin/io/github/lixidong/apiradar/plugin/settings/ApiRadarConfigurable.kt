package io.github.lixidong.apiradar.plugin.settings

import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextArea
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import com.intellij.util.ui.JBUI
import io.github.lixidong.apiradar.plugin.ApiRadarBundle
import io.github.lixidong.apiradar.plugin.service.ApiRadarSettings
import io.github.lixidong.apiradar.plugin.service.EventBus
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Settings → Tools → API Radar 配置面板。
 *
 * <p>修改保存后，会立刻通过 EventBus 把最新配置广播给已连接的 agent，实现热更新。
 */
class ApiRadarConfigurable : Configurable {

    private val maxBodyBytesField = JBTextField()
    private val skipBodyOverBytesField = JBTextField()
    private val slowThresholdField = JBTextField()
    private val includesArea = JBTextArea(4, 40)
    private val excludesArea = JBTextArea(4, 40)
    private val prettyJsonCheck = javax.swing.JCheckBox(ApiRadarBundle.message("settings.prettyJson"))
    private val autoScrollCheck = javax.swing.JCheckBox(ApiRadarBundle.message("settings.autoScroll"))
    private val autoAttachOnRunCheck = javax.swing.JCheckBox(ApiRadarBundle.message("settings.autoAttach"))
    private val autoReattachCheck = javax.swing.JCheckBox(ApiRadarBundle.message("settings.autoReattach"))
    private var rootPanel: JPanel? = null

    override fun getDisplayName(): String = "API Radar"

    override fun createComponent(): JComponent {
        val panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel(ApiRadarBundle.message("settings.maxBody")), maxBodyBytesField, 1, false)
            .addTooltip(ApiRadarBundle.message("settings.tooltip.maxBody"))
            .addLabeledComponent(JBLabel(ApiRadarBundle.message("settings.skipBody")), skipBodyOverBytesField, 1, false)
            .addTooltip(ApiRadarBundle.message("settings.tooltip.skipBody"))
            .addLabeledComponent(JBLabel(ApiRadarBundle.message("settings.slowThreshold")), slowThresholdField, 1, false)
            .addTooltip(ApiRadarBundle.message("settings.tooltip.slow"))
            .addComponent(prettyJsonCheck)
            .addComponent(autoScrollCheck)
            .addComponent(autoAttachOnRunCheck)
            .addComponent(autoReattachCheck)
            .addLabeledComponent(JBLabel(ApiRadarBundle.message("settings.includes")), includesArea, 1, true)
            .addLabeledComponent(JBLabel(ApiRadarBundle.message("settings.excludes")), excludesArea, 1, true)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        panel.border = JBUI.Borders.empty(10)
        rootPanel = panel
        reset()
        return panel
    }

    override fun isModified(): Boolean {
        val s = ApiRadarSettings.getInstance()
        return maxBodyBytesField.text.trim() != s.maxBodyBytes.toString()
                || skipBodyOverBytesField.text.trim() != s.skipBodyOverBytes.toString()
                || slowThresholdField.text.trim() != s.slowThresholdMs.toString()
                || prettyJsonCheck.isSelected != s.prettyJsonByDefault
                || autoScrollCheck.isSelected != s.autoScroll
                || autoAttachOnRunCheck.isSelected != s.autoAttachOnRun
                || autoReattachCheck.isSelected != s.autoReattach
                || textToList(includesArea.text) != s.includes
                || textToList(excludesArea.text) != s.excludes
    }

    override fun apply() {
        val s = ApiRadarSettings.getInstance()
        s.maxBodyBytes = parseIntOr(maxBodyBytesField.text, s.maxBodyBytes)
        s.skipBodyOverBytes = parseIntOr(skipBodyOverBytesField.text, s.skipBodyOverBytes)
        s.slowThresholdMs = parseIntOr(slowThresholdField.text, s.slowThresholdMs)
        s.prettyJsonByDefault = prettyJsonCheck.isSelected
        s.autoScroll = autoScrollCheck.isSelected
        s.autoAttachOnRun = autoAttachOnRunCheck.isSelected
        s.autoReattach = autoReattachCheck.isSelected
        s.includes = textToList(includesArea.text).toMutableList()
        s.excludes = textToList(excludesArea.text).toMutableList()

        // 把最新配置推给 agent
        service<EventBus>().broadcastControl(s.toControlJson())
    }

    override fun reset() {
        val s = ApiRadarSettings.getInstance()
        maxBodyBytesField.text = s.maxBodyBytes.toString()
        skipBodyOverBytesField.text = s.skipBodyOverBytes.toString()
        slowThresholdField.text = s.slowThresholdMs.toString()
        prettyJsonCheck.isSelected = s.prettyJsonByDefault
        autoScrollCheck.isSelected = s.autoScroll
        autoAttachOnRunCheck.isSelected = s.autoAttachOnRun
        autoReattachCheck.isSelected = s.autoReattach
        includesArea.text = s.includes.joinToString("\n")
        excludesArea.text = s.excludes.joinToString("\n")
    }

    override fun disposeUIResources() {
        rootPanel = null
    }

    private fun parseIntOr(s: String, fallback: Int): Int =
        s.trim().toIntOrNull() ?: fallback

    private fun textToList(text: String): List<String> =
        text.split('\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }
}
