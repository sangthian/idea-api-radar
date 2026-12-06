package io.github.lixidong.apiradar.plugin.ui

import com.intellij.ui.PopupHandler
import com.intellij.ui.table.JBTable
import io.github.lixidong.apiradar.plugin.ApiRadarBundle
import java.awt.Component
import java.awt.Point
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.table.DefaultTableModel

/**
 * 详情面板中以两列表格展示 headers，便于横向阅读和单元格复制。
 *
 * <p>右键支持：复制值 / 复制「名称: 值」/ 复制全部。
 */
class HeadersTable : JBTable() {

    private val model = object : DefaultTableModel(
        arrayOf<Any>(
            ApiRadarBundle.message("headers.name"),
            ApiRadarBundle.message("headers.value")
        ), 0
    ) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }

    init {
        setModel(model)
        rowHeight = 22
        autoResizeMode = AUTO_RESIZE_LAST_COLUMN
        columnModel.getColumn(0).preferredWidth = 200
        installPopup()
    }

    fun show(headers: Map<String, String>) {
        model.rowCount = 0
        headers.forEach { (k, v) -> model.addRow(arrayOf<Any>(k, v)) }
    }

    private fun installPopup() {
        addMouseListener(object : PopupHandler() {
            override fun invokePopup(comp: Component?, x: Int, y: Int) {
                val row = rowAtPoint(Point(x, y))
                if (row >= 0 && !isRowSelected(row)) {
                    setRowSelectionInterval(row, row)
                }
                buildMenu().show(comp, x, y)
            }
        })
    }

    private fun buildMenu(): JPopupMenu = JPopupMenu().apply {
        add(JMenuItem(ApiRadarBundle.message("headers.copyValue")).apply {
            addActionListener {
                val row = selectedRow
                if (row >= 0) copyToClipboard(this@HeadersTable.model.getValueAt(row, 1)?.toString())
            }
        })
        add(JMenuItem(ApiRadarBundle.message("headers.copyNameValue")).apply {
            addActionListener {
                val row = selectedRow
                if (row >= 0) {
                    copyToClipboard("${this@HeadersTable.model.getValueAt(row, 0)}: ${this@HeadersTable.model.getValueAt(row, 1)}")
                }
            }
        })
        addSeparator()
        add(JMenuItem(ApiRadarBundle.message("headers.copyAll")).apply {
            addActionListener { copyToClipboard(allAsText()) }
        })
    }

    private fun allAsText(): String {
        val sb = StringBuilder()
        for (i in 0 until model.rowCount) {
            if (i > 0) sb.append('\n')
            sb.append(model.getValueAt(i, 0)).append(": ").append(model.getValueAt(i, 1))
        }
        return sb.toString()
    }

    private fun copyToClipboard(text: String?) {
        if (text.isNullOrEmpty()) return
        Toolkit.getDefaultToolkit().systemClipboard
            .setContents(StringSelection(text), null)
    }
}
