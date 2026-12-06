package io.github.lixidong.apiradar.plugin.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.service
import com.intellij.openapi.fileChooser.FileChooserFactory
import com.intellij.openapi.fileChooser.FileSaverDescriptor
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.SearchTextField
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.table.JBTable
import io.github.lixidong.apiradar.plugin.ApiRadarBundle
import io.github.lixidong.apiradar.plugin.model.HttpEvent
import io.github.lixidong.apiradar.plugin.service.ApiRadarSettings
import io.github.lixidong.apiradar.plugin.service.EventBus
import io.github.lixidong.apiradar.plugin.settings.ApiRadarConfigurable
import io.github.lixidong.apiradar.plugin.util.CurlBuilder
import io.github.lixidong.apiradar.plugin.util.HarExporter
import io.github.lixidong.apiradar.plugin.util.PostmanCollectionExporter
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Font
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Files
import javax.swing.BorderFactory
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JScrollPane
import javax.swing.JTabbedPane
import javax.swing.JTable
import javax.swing.JTextArea
import javax.swing.ListSelectionModel
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.DefaultTableModel
import javax.swing.table.TableRowSorter

class ApiRadarToolWindowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = ApiRadarPanel(project)
        val content = ContentFactory.getInstance().createContent(
            panel.root, ApiRadarBundle.message("toolwindow.content.title"), false
        )
        toolWindow.contentManager.addContent(content)
    }
}

private class ApiRadarPanel(private val project: Project) {

    private val events = mutableListOf<HttpEvent>()

    // === Filter state ===
    private val searchField = SearchTextField().apply {
        textEditor.toolTipText = ApiRadarBundle.message("tooltip.search")
    }
    private var showOnlyErrors = false
    private var showOnlySlow = false

    private class ReadOnlyTableModel(columns: Array<String>) :
        DefaultTableModel(columns as Array<out Any>, 0) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
        override fun getColumnClass(columnIndex: Int): Class<*> = when (columnIndex) {
            3 -> Integer::class.java          // Status
            4 -> java.lang.Long::class.java   // Duration
            else -> String::class.java
        }
    }

    private val tableModel = ReadOnlyTableModel(
        arrayOf(
            ApiRadarBundle.message("column.time"),
            ApiRadarBundle.message("column.method"),
            ApiRadarBundle.message("column.url"),
            ApiRadarBundle.message("column.status"),
            ApiRadarBundle.message("column.duration"),
            ApiRadarBundle.message("column.source")
        )
    )
    private val rowSorter = TableRowSorter(tableModel)
    private val table = JBTable(tableModel).apply {
        selectionModel.selectionMode = ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        rowSorter = this@ApiRadarPanel.rowSorter
        setDefaultRenderer(Any::class.java, CellRenderer())
        setDefaultRenderer(Integer::class.java, CellRenderer())
        setDefaultRenderer(java.lang.Long::class.java, CellRenderer())
    }

    // === Detail panels ===
    private val requestHeadersTable = HeadersTable()
    private val responseHeadersTable = HeadersTable()
    private val requestBodyPanel = BodyPanel(project)
    private val responseBodyPanel = BodyPanel(project)
    private val errorArea = JTextArea().apply {
        isEditable = false; lineWrap = true; wrapStyleWord = true
        foreground = Color(0xCC4B37)
    }
    private val portLabel = JLabel(ApiRadarBundle.message("label.port", "-"))
    private val pausedLabel = JLabel(ApiRadarBundle.message("label.paused")).apply {
        foreground = Color(0xCC4B37)
        font = font.deriveFont(Font.BOLD)
        toolTipText = ApiRadarBundle.message("tooltip.paused")
        isVisible = ApiRadarSettings.getInstance().paused
    }

    val root: JPanel = JPanel(BorderLayout()).apply {
        add(buildToolbar(), BorderLayout.NORTH)
        add(buildMainSplit(), BorderLayout.CENTER)
    }

    init {
        installRowFilter()
        startListening()
        bindSelection()
        installPopup()
    }

    // ===== Toolbar =====
    private fun buildToolbar(): JPanel {
        val group = DefaultActionGroup().apply {
            add(io.github.lixidong.apiradar.plugin.action.AttachAgentAction())
            add(PauseToggleAction())
            add(ClearAction())
            addSeparator()
            add(ErrorsOnlyAction())
            add(SlowOnlyAction())
            add(AutoScrollAction())
            addSeparator()
            add(ExportGroup())
            add(SettingsAction())
        }
        val toolbar = ActionManager.getInstance().createActionToolbar(
            ActionPlaces.TOOLWINDOW_CONTENT, group, true
        )
        toolbar.targetComponent = table

        val east = JPanel(java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 8, 0)).apply {
            add(pausedLabel)
            add(portLabel)
        }
        val container = JPanel(BorderLayout()).apply {
            add(toolbar.component, BorderLayout.WEST)
            add(searchField, BorderLayout.CENTER)
            add(east, BorderLayout.EAST)
            border = BorderFactory.createEmptyBorder(2, 2, 2, 4)
        }
        return container
    }

    private fun installRowFilter() {
        rowSorter.rowFilter = object : javax.swing.RowFilter<DefaultTableModel, Int>() {
            override fun include(entry: Entry<out DefaultTableModel, out Int>): Boolean {
                val idx = entry.identifier
                if (idx < 0 || idx >= events.size) return true
                val event = events[idx]
                val needle = searchField.text?.trim()?.lowercase().orEmpty()
                if (needle.isNotEmpty()) {
                    val haystack = (event.method.orEmpty() + " " +
                            event.url.orEmpty() + " " +
                            event.responseCode.toString()).lowercase()
                    if (!haystack.contains(needle)) return false
                }
                if (showOnlyErrors && (event.responseCode in 200..399 && event.error.isNullOrEmpty())) {
                    return false
                }
                if (showOnlySlow && event.duration < ApiRadarSettings.getInstance().slowThresholdMs) {
                    return false
                }
                return true
            }
        }
        searchField.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent) = rowSorter.sort()
            override fun removeUpdate(e: DocumentEvent) = rowSorter.sort()
            override fun changedUpdate(e: DocumentEvent) = rowSorter.sort()
        })
    }

    // ===== Main split & details =====
    private fun buildMainSplit(): OnePixelSplitter = OnePixelSplitter(false, 0.4f).apply {
        firstComponent = JScrollPane(table)
        secondComponent = buildDetailTabs()
    }

    private fun buildDetailTabs(): JTabbedPane = JTabbedPane().apply {
        addTab(ApiRadarBundle.message("tab.requestHeaders"), JScrollPane(requestHeadersTable))
        addTab(ApiRadarBundle.message("tab.requestBody"), requestBodyPanel)
        addTab(ApiRadarBundle.message("tab.responseHeaders"), JScrollPane(responseHeadersTable))
        addTab(ApiRadarBundle.message("tab.responseBody"), responseBodyPanel)
        addTab(ApiRadarBundle.message("tab.error"), JScrollPane(errorArea))
    }

    private fun startListening() {
        val bus = service<EventBus>()
        val port = if (bus.port == 0) bus.start() else bus.port
        portLabel.text = ApiRadarBundle.message("label.port", port) + "  "

        bus.addListener { event ->
            ApplicationManager.getApplication().invokeLater {
                events.add(event)
                tableModel.addRow(
                    arrayOf<Any>(
                        formatTime(event.timestamp),
                        event.method ?: "",
                        event.url ?: "",
                        event.responseCode,
                        event.duration,
                        event.source ?: ""
                    )
                )
                if (ApiRadarSettings.getInstance().autoScroll) {
                    val last = table.rowCount - 1
                    if (last >= 0) table.scrollRectToVisible(table.getCellRect(last, 0, true))
                }
            }
        }
    }

    private fun bindSelection() {
        table.selectionModel.addListSelectionListener { e ->
            if (e.valueIsAdjusting) return@addListSelectionListener
            val event = currentEvent() ?: return@addListSelectionListener
            requestHeadersTable.show(event.requestHeaders)
            responseHeadersTable.show(event.responseHeaders)
            requestBodyPanel.show(event.requestBody, contentTypeOf(event.requestHeaders))
            responseBodyPanel.show(event.responseBody, contentTypeOf(event.responseHeaders))
            errorArea.text = event.error.orEmpty()
        }
    }

    private fun currentEvent(): HttpEvent? {
        val viewRow = table.selectedRow
        if (viewRow < 0) return null
        val modelRow = table.convertRowIndexToModel(viewRow)
        if (modelRow < 0 || modelRow >= events.size) return null
        return events[modelRow]
    }

    private fun selectedEvents(): List<HttpEvent> {
        val rows = table.selectedRows
        if (rows.isEmpty()) return emptyList()
        val result = ArrayList<HttpEvent>(rows.size)
        for (vr in rows) {
            val mr = table.convertRowIndexToModel(vr)
            events.getOrNull(mr)?.let { result.add(it) }
        }
        return result
    }

    private fun visibleEvents(): List<HttpEvent> {
        val count = table.rowCount
        val result = ArrayList<HttpEvent>(count)
        for (vr in 0 until count) {
            val mr = table.convertRowIndexToModel(vr)
            events.getOrNull(mr)?.let { result.add(it) }
        }
        return result
    }

    // ===== Popup menu =====
    private fun installPopup() {
        table.addMouseListener(object : PopupHandler() {
            override fun invokePopup(comp: Component?, x: Int, y: Int) {
                val viewRow = table.rowAtPoint(java.awt.Point(x, y))
                if (viewRow >= 0 && !table.isRowSelected(viewRow)) {
                    table.setRowSelectionInterval(viewRow, viewRow)
                }
                buildContextMenu().show(comp, x, y)
            }
        })
    }

    private fun buildContextMenu(): JPopupMenu = JPopupMenu().apply {
        add(menuItem(ApiRadarBundle.message("menu.copyUrl")) {
            currentEvent()?.url?.let(::copyToClipboard)
        })
        add(menuItem(ApiRadarBundle.message("menu.copyCurl")) {
            currentEvent()?.let { copyToClipboard(CurlBuilder.toCurl(it)) }
        })
        add(menuItem(ApiRadarBundle.message("menu.copyRequestHeaders")) {
            currentEvent()?.let { copyToClipboard(headersToText(it.requestHeaders)) }
        })
        add(menuItem(ApiRadarBundle.message("menu.copyRequestBody")) {
            currentEvent()?.requestBody?.let(::copyToClipboard)
        })
        add(menuItem(ApiRadarBundle.message("menu.copyResponseBody")) {
            currentEvent()?.responseBody?.let(::copyToClipboard)
        })
        addSeparator()
        add(menuItem(ApiRadarBundle.message("menu.exportHar")) {
            exportHar(selectedEvents(), suffix = "selected")
        })
        add(menuItem(ApiRadarBundle.message("menu.exportPostman")) {
            exportPostman(selectedEvents(), suffix = "selected")
        })
    }

    private fun menuItem(text: String, onClick: () -> Unit): javax.swing.JMenuItem =
        javax.swing.JMenuItem(text).apply { addActionListener { onClick() } }

    // ===== Helpers =====
    private fun copyToClipboard(text: String) {
        Toolkit.getDefaultToolkit().systemClipboard
            .setContents(StringSelection(text), null)
    }

    private fun contentTypeOf(headers: Map<String, String>): String? =
        headers["Content-Type"] ?: headers["content-type"]

    private fun headersToText(headers: Map<String, String>): String =
        headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }

    private fun formatTime(ts: Long): String {
        if (ts == 0L) return ""
        return java.text.SimpleDateFormat("HH:mm:ss.SSS").format(java.util.Date(ts))
    }

    private fun exportHar(items: List<HttpEvent>, suffix: String) {
        if (items.isEmpty()) {
            Messages.showInfoMessage(project, ApiRadarBundle.message("dialog.noExportable"), "API Radar")
            return
        }
        val descriptor = FileSaverDescriptor(
            ApiRadarBundle.message("dialog.exportHar.title"),
            ApiRadarBundle.message("dialog.save.description"),
            "har"
        )
        val dialog = FileChooserFactory.getInstance()
            .createSaveFileDialog(descriptor, project)
        val baseDir: java.nio.file.Path? = null
        val wrapper = dialog.save(baseDir, "api-radar-$suffix.har") ?: return
        val target = wrapper.file.toPath()
        Files.writeString(target, HarExporter.toHarJson(items))
        Messages.showInfoMessage(
            project,
            ApiRadarBundle.message("dialog.exported", items.size, target.toString()),
            "API Radar"
        )
    }

    private fun exportPostman(items: List<HttpEvent>, suffix: String) {
        if (items.isEmpty()) {
            Messages.showInfoMessage(project, ApiRadarBundle.message("dialog.noExportable"), "API Radar")
            return
        }
        val descriptor = FileSaverDescriptor(
            ApiRadarBundle.message("dialog.exportPostman.title"),
            ApiRadarBundle.message("dialog.save.description"),
            "json"
        )
        val dialog = FileChooserFactory.getInstance()
            .createSaveFileDialog(descriptor, project)
        val baseDir: java.nio.file.Path? = null
        val wrapper = dialog.save(baseDir, "api-radar-postman-$suffix.json") ?: return
        val target = wrapper.file.toPath()
        Files.writeString(target, PostmanCollectionExporter.toCollection(items))
        Messages.showInfoMessage(
            project,
            ApiRadarBundle.message("dialog.exported", items.size, target.toString()) +
                    "\n\n" + ApiRadarBundle.message("dialog.postmanHint"),
            "API Radar"
        )
    }

    /** 工具栏导出：有选中行时只导出选中，否则导出当前过滤后可见的全部。 */
    private fun eventsForExport(): List<HttpEvent> {
        val selected = selectedEvents()
        return if (selected.isNotEmpty()) selected else visibleEvents()
    }

    // ===== Renderer =====
    private inner class CellRenderer : DefaultTableCellRenderer() {
        override fun getTableCellRendererComponent(
            table: JTable, value: Any?, isSelected: Boolean, hasFocus: Boolean,
            row: Int, column: Int
        ): Component {
            val comp = super.getTableCellRendererComponent(
                table, value, isSelected, hasFocus, row, column
            ) as JLabel
            val modelRow = table.convertRowIndexToModel(row)
            val event = events.getOrNull(modelRow)

            // 默认重置
            comp.font = comp.font.deriveFont(Font.PLAIN)
            if (!isSelected) comp.foreground = table.foreground

            if (event != null) {
                if (event.duration >= ApiRadarSettings.getInstance().slowThresholdMs) {
                    comp.font = comp.font.deriveFont(Font.BOLD)
                }
                if (column == 3 && !isSelected) {
                    comp.foreground = statusColor(event.responseCode, event.error)
                    comp.font = comp.font.deriveFont(Font.BOLD)
                }
                if (column == 3 && event.responseCode == 0) {
                    comp.text = if (event.error.isNullOrEmpty()) "" else "ERR"
                }
            }
            return comp
        }
    }

    private fun statusColor(code: Int, error: String?): Color {
        if (!error.isNullOrEmpty()) return Color(0xCC4B37)
        return when (code) {
            in 200..299 -> Color(0x2E7D32)
            in 300..399 -> Color(0x808080)
            in 400..499 -> Color(0xE08E0B)
            in 500..599 -> Color(0xCC4B37)
            else -> Color(0x808080)
        }
    }

    // ===== Actions =====
    private inner class PauseToggleAction :
        ToggleAction(
            ApiRadarBundle.message("action.pause"),
            ApiRadarBundle.message("action.pause.description"),
            AllIcons.Actions.Pause
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent) = ApiRadarSettings.getInstance().paused
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            val s = ApiRadarSettings.getInstance()
            s.paused = state
            pausedLabel.isVisible = state
            service<EventBus>().broadcastControl(s.toControlJson())
        }
    }

    private inner class ClearAction :
        AnAction(
            ApiRadarBundle.message("action.clear"),
            ApiRadarBundle.message("action.clear.description"),
            AllIcons.Actions.GC
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            events.clear()
            tableModel.rowCount = 0
            requestHeadersTable.show(emptyMap())
            responseHeadersTable.show(emptyMap())
            requestBodyPanel.show(null, null)
            responseBodyPanel.show(null, null)
            errorArea.text = ""
        }
    }

    private inner class ErrorsOnlyAction :
        ToggleAction(
            ApiRadarBundle.message("action.errorsOnly"),
            ApiRadarBundle.message("action.errorsOnly.description"),
            AllIcons.General.Error
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent) = showOnlyErrors
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            showOnlyErrors = state; rowSorter.sort()
        }
    }

    private inner class SlowOnlyAction :
        ToggleAction(
            ApiRadarBundle.message("action.slowOnly"),
            ApiRadarBundle.message("action.slowOnly.description"),
            AllIcons.Actions.Profile
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent) = showOnlySlow
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            showOnlySlow = state; rowSorter.sort()
        }
    }

    private inner class AutoScrollAction :
        ToggleAction(
            ApiRadarBundle.message("action.autoScroll"),
            ApiRadarBundle.message("action.autoScroll.description"),
            AllIcons.RunConfigurations.Scroll_down
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun isSelected(e: AnActionEvent) = ApiRadarSettings.getInstance().autoScroll
        override fun setSelected(e: AnActionEvent, state: Boolean) {
            ApiRadarSettings.getInstance().autoScroll = state
        }
    }

    /** 工具栏上的导出下拉：HAR / Postman Collection。 */
    private inner class ExportGroup : DefaultActionGroup(ApiRadarBundle.message("action.export"), true) {
        init {
            add(ExportHarAction())
            add(ExportPostmanAction())
        }
    }

    private inner class ExportHarAction :
        AnAction(
            ApiRadarBundle.message("action.exportHar"),
            ApiRadarBundle.message("action.exportHar.description"),
            AllIcons.ToolbarDecorator.Export
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            exportHar(eventsForExport(), suffix = if (table.selectedRowCount > 0) "selected" else "visible")
        }
    }

    private inner class ExportPostmanAction :
        AnAction(
            ApiRadarBundle.message("action.exportPostman"),
            ApiRadarBundle.message("action.exportPostman.description"),
            AllIcons.ToolbarDecorator.Export
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            exportPostman(eventsForExport(), suffix = if (table.selectedRowCount > 0) "selected" else "visible")
        }
    }

    private inner class SettingsAction :
        AnAction(
            ApiRadarBundle.message("action.settings"),
            ApiRadarBundle.message("action.settings.description"),
            AllIcons.General.Settings
        ) {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT
        override fun actionPerformed(e: AnActionEvent) {
            ShowSettingsUtil.getInstance().showSettingsDialog(project, ApiRadarConfigurable::class.java)
        }
    }
}
