package io.github.lixidong.apiradar.plugin.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.colors.EditorColors
import com.intellij.openapi.editor.colors.EditorColorsManager
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileTypes.FileType
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.fileTypes.PlainTextFileType
import com.intellij.openapi.project.Project
import com.intellij.testFramework.LightVirtualFile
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
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener

/**
 * 详情面板里展示 Request Body / Response Body 的可复用组件。
 *
 * <p>用只读 Editor 渲染：JSON 会有语法高亮、可折叠，搜索命中用 IDE 配色方案里的
 * 搜索背景色（深色主题下不刺眼）。非 JSON 内容回退为纯文本编辑器。
 */
class BodyPanel(private val project: Project) : JPanel(BorderLayout()) {

    private val editorHolder = JPanel(BorderLayout())
    private val searchField = SearchTextField().apply {
        textEditor.toolTipText = ApiRadarBundle.message("tooltip.bodySearch")
    }

    private var editor: Editor? = null
    private var rawText: String = ""
    private var contentType: String? = null
    private var pretty: Boolean = ApiRadarSettings.getInstance().prettyJsonByDefault

    init {
        val group = DefaultActionGroup().apply { add(PrettyToggleAction()) }
        val toolbar = ActionManager.getInstance()
            .createActionToolbar(ActionPlaces.TOOLWINDOW_CONTENT, group, true)

        val top = JPanel(BorderLayout()).apply {
            add(toolbar.component, BorderLayout.WEST)
            add(searchField, BorderLayout.CENTER)
            border = BorderFactory.createEmptyBorder(2, 2, 2, 2)
        }
        add(top, BorderLayout.NORTH)
        add(editorHolder, BorderLayout.CENTER)

        searchField.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = applyHighlight()
            override fun removeUpdate(e: DocumentEvent) = applyHighlight()
            override fun changedUpdate(e: DocumentEvent) = applyHighlight()
        })
    }

    fun show(text: String?, contentType: String?) {
        rawText = text ?: ""
        this.contentType = contentType
        // 新选中行时，默认按全局设置决定要不要美化
        pretty = ApiRadarSettings.getInstance().prettyJsonByDefault
        searchField.text = ""
        refreshText()
    }

    private fun refreshText() {
        val isJson = JsonPretty.looksLikeJson(contentType)
        val displayed = if (pretty && isJson) JsonPretty.prettyOrSelf(rawText) else rawText
        rebuildEditor(displayed, isJson)
        applyHighlight()
    }

    private fun rebuildEditor(text: String, json: Boolean) {
        releaseEditor()
        val fileType: FileType =
            if (json) FileTypeManager.getInstance().getFileTypeByExtension("json") else PlainTextFileType.INSTANCE
        val extension = fileType.defaultExtension.ifEmpty { "txt" }
        val virtualFile = LightVirtualFile("api-radar-body.$extension", fileType, text)
        val document = FileDocumentManager.getInstance().getDocument(virtualFile)
            ?: EditorFactory.getInstance().createDocument(text)
        val newEditor = EditorFactory.getInstance().createEditor(document, project, virtualFile, true)
        newEditor.settings.apply {
            isLineNumbersShown = true
            isUseSoftWraps = true
            isFoldingOutlineShown = true
            additionalLinesCount = 0
            additionalColumnsCount = 0
        }
        installationPopup(newEditor)
        editor = newEditor
        editorHolder.removeAll()
        editorHolder.add(JBScrollPane(newEditor.component), BorderLayout.CENTER)
        editorHolder.revalidate()
        editorHolder.repaint()
    }

    private fun releaseEditor() {
        val old = editor ?: return
        editor = null
        EditorFactory.getInstance().releaseEditor(old)
        editorHolder.removeAll()
    }

    private fun applyHighlight() {
        val ed = editor ?: return
        ed.markupModel.removeAllHighlighters()
        val needle = searchField.text
        if (needle.isNullOrEmpty()) return
        val haystack = ed.document.text
        if (haystack.isEmpty()) return
        val lcHaystack = haystack.lowercase()
        val lcNeedle = needle.lowercase()
        val attributes = TextAttributes().apply { backgroundColor = highlightColor() }
        var idx = lcHaystack.indexOf(lcNeedle)
        while (idx >= 0) {
            ed.markupModel.addRangeHighlighter(
                idx, idx + needle.length,
                HighlighterLayer.SELECTION - 1,
                attributes,
                HighlighterTargetArea.EXACT_RANGE
            )
            idx = lcHaystack.indexOf(lcNeedle, idx + needle.length)
        }
    }

    /**
     * 取 IDE 当前配色方案里的“搜索命中”背景色：
     * 深色主题下是低饱和暗色块，浅色主题下是浅黄/浅绿。
     */
    private fun highlightColor(): Color {
        val scheme = EditorColorsManager.getInstance().globalScheme
        val attrs = scheme.getAttributes(EditorColors.TEXT_SEARCH_RESULT_ATTRIBUTES)
            ?: scheme.getAttributes(EditorColors.SEARCH_RESULT_ATTRIBUTES)
        return attrs?.backgroundColor ?: JBColor(Color(0xFFF2B0), Color(0x3A3A1E))
    }

    private fun installationPopup(ed: Editor) {
        ed.contentComponent.addMouseListener(object : PopupHandler() {
            override fun invokePopup(comp: Component?, x: Int, y: Int) {
                val menu = JPopupMenu()
                val selected = ed.selectionModel.selectedText
                menu.add(JMenuItem(ApiRadarBundle.message("body.copySelection")).apply {
                    isEnabled = !selected.isNullOrEmpty()
                    addActionListener { copyToClipboard(selected) }
                })
                menu.add(JMenuItem(ApiRadarBundle.message("body.copyAll")).apply {
                    addActionListener { copyToClipboard(ed.document.text) }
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
