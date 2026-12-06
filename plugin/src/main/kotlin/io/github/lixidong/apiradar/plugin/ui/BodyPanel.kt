package io.github.lixidong.apiradar.plugin.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.editor.colors.EditorColors
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.ui.JBColor
import com.intellij.ui.PopupHandler
import com.intellij.ui.SearchTextField
import com.intellij.ui.components.JBScrollPane
import io.github.lixidong.apiradar.plugin.ApiRadarBundle
import io.github.lixidong.apiradar.plugin.service.ApiRadarSettings
import io.github.lixidong.apiradar.plugin.util.JsonPretty
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.BorderFactory
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JTextArea
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.text.DefaultHighlighter
import javax.swing.text.Highlighter

/**
 * 详情面板里展示 Request Body / Response Body 的可复用组件。
 *
 * <p>顶部工具栏：Pretty/Raw 切换 + 当前 body 内全文搜索高亮。
 * 高亮颜色取自 IDE 编辑器配色（搜索命中色），跟随深色/浅色主题，不再用刺眼的固定黄色。
 */
class BodyPanel : JPanel(BorderLayout()) {

    private val textArea = JTextArea().apply {
        isEditable = false
        lineWrap = true
        wrapStyleWord = true
    }
    private val searchField = SearchTextField().apply {
        textEditor.toolTipText = ApiRadarBundle.message("tooltip.bodySearch")
    }

    private var rawText: String = ""
    private var contentType: String? = null
    private var pretty: Boolean = ApiRadarSettings.getInstance().prettyJsonByDefault

    init {
        val group = DefaultActionGroup().apply { add(PrettyToggleAction()) }
        val toolbar = ActionManager.getInstance()
            .createActionToolbar(ActionPlaces.TOOLWINDOW_CONTENT, group, true)
        toolbar.targetComponent = textArea

        val top = JPanel(BorderLayout()).apply {
            add(toolbar.component, BorderLayout.WEST)
            add(searchField, BorderLayout.CENTER)
            border = BorderFactory.createEmptyBorder(2, 2, 2, 2)
        }
        add(top, BorderLayout.NORTH)
        add(JBScrollPane(textArea), BorderLayout.CENTER)

        searchField.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = applyHighlight()
            override fun removeUpdate(e: DocumentEvent) = applyHighlight()
            override fun changedUpdate(e: DocumentEvent) = applyHighlight()
        })

        installPopup()
    }

    fun show(text: String?, contentType: String?) {
        rawText = text ?: ""
        this.contentType = contentType
        // 新选中行时，默认按全局设置决定要不要美化；切回 Pretty=true
        pretty = ApiRadarSettings.getInstance().prettyJsonByDefault
        searchField.text = ""
        refreshText()
    }

    private fun refreshText() {
        textArea.text = if (pretty && JsonPretty.looksLikeJson(contentType)) {
            JsonPretty.prettyOrSelf(rawText)
        } else {
            rawText
        }
        textArea.caretPosition = 0
        applyHighlight()
    }

    private fun applyHighlight() {
        textArea.highlighter.removeAllHighlights()
        val needle = searchField.text
        if (needle.isNullOrEmpty()) return
        val haystack = textArea.text
        if (haystack.isEmpty()) return
        val lcHaystack = haystack.lowercase()
        val lcNeedle = needle.lowercase()
        val painter = highlightPainter()
        var idx = lcHaystack.indexOf(lcNeedle)
        while (idx >= 0) {
            try {
                textArea.highlighter.addHighlight(idx, idx + needle.length, painter)
            } catch (_: Exception) {}
            idx = lcHaystack.indexOf(lcNeedle, idx + needle.length)
        }
    }

    /**
     * 取 IDE 当前配色方案里的“搜索命中”背景色：
     * 深色主题下是低饱和的暗色块，浅色主题下是浅黄/浅绿，不会像固定亮黄那样刺眼。
     */
    private fun highlightPainter(): Highlighter.HighlightPainter {
        val scheme = EditorColorsManager.getInstance().globalScheme
        val attrs = scheme.getAttributes(EditorColors.TEXT_SEARCH_RESULT_ATTRIBUTES)
            ?: scheme.getAttributes(EditorColors.SEARCH_RESULT_ATTRIBUTES)
        val background = attrs?.backgroundColor ?: JBColor(Color(0xFFF2B0), Color(0x3A3A1E))
        return DefaultHighlighter.DefaultHighlightPainter(background)
    }

    private fun installPopup() {
        textArea.addMouseListener(object : PopupHandler() {
            override fun invokePopup(comp: Component?, x: Int, y: Int) {
                val menu = JPopupMenu()
                val selected = textArea.selectedText
                menu.add(JMenuItem(ApiRadarBundle.message("body.copySelection")).apply {
                    isEnabled = !selected.isNullOrEmpty()
                    addActionListener { copyToClipboard(selected) }
                })
                menu.add(JMenuItem(ApiRadarBundle.message("body.copyAll")).apply {
                    addActionListener { copyToClipboard(textArea.text) }
                })
                menu.show(comp, x, y)
            }
        })
    }

    private fun copyToClipboard(text: String?) {
        if (text.isNullOrEmpty()) return
        Toolkit.getDefaultToolkit().systemClipboard
            .setContents(StringSelection(text), null)
    }

    private inner class PrettyToggleAction : ToggleAction(
        ApiRadarBundle.message("action.prettyJson"),
        ApiRadarBundle.message("action.prettyJson.description"),
        AllIcons.Actions.PrettyPrint
    ) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent): Boolean = pretty
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            pretty = state
            refreshText()
        }
    }
}
