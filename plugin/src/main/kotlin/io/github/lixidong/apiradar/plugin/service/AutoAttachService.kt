package io.github.lixidong.apiradar.plugin.service

import com.intellij.execution.ExecutionListener
import com.intellij.execution.ExecutionManager
import com.intellij.execution.process.OSProcessHandler
import com.intellij.execution.process.ProcessHandler
import com.intellij.execution.runners.ExecutionEnvironment
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import com.sun.tools.attach.VirtualMachine
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 自动注入 agent：
 *
 * <ul>
 *     <li><b>Run/Debug 自动 Attach</b>：IDEA 启动 Java 进程后，按 PID 自动注入（可关）。</li>
 *     <li><b>重启自动重连</b>：记住最后一次 Attach 的主类，同名进程再次出现时自动注入，
 *         用于应用重启后免手动 Attach（可关）。</li>
 * </ul>
 */
@Service(Service.Level.PROJECT)
class AutoAttachService(private val project: Project) : Disposable {

    private val log = thisLogger()
    private val disposed = AtomicBoolean(false)
    private val failedPids: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val watcher: ScheduledFuture<*>

    init {
        project.messageBus.connect(this).subscribe(ExecutionManager.EXECUTION_TOPIC, object : ExecutionListener {
            override fun processStarted(
                executionId: String,
                env: ExecutionEnvironment,
                handler: ProcessHandler
            ) {
                if (!ApiRadarSettings.getInstance().autoAttachOnRun) return
                val pid = pidOf(handler) ?: return
                log.info("run process started: pid=$pid, auto-attach in background")
                scheduleAttach(pid, 25)
            }
        })

        watcher = AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(
            { safeWatch() }, 3, 3, TimeUnit.SECONDS
        )
        log.info("AutoAttachService started for project '${project.name}'")
    }

    private fun safeWatch() {
        if (disposed.get()) return
        val settings = ApiRadarSettings.getInstance()
        if (!settings.autoReattach) return
        val mainClass = settings.lastAttachMainClass
        if (mainClass.isBlank()) return
        try {
            for (vm in VirtualMachine.list()) {
                if (vm.displayName() != mainClass) continue
                if (IdeProcessFilters.isIdeHelper(vm.displayName())) continue
                if (attachService().isAttached(vm.id()) || vm.id() in failedPids) continue
                log.info("re-attach '$mainClass' to new pid=${vm.id()}")
                attachNow(vm.id(), mainClass)
            }
        } catch (t: Throwable) {
            log.warn("auto reattach scan failed", t)
        }
    }

    /** 进程刚启动时 JVM 可能还没准备好，按 400ms 间隔重试。 */
    private fun scheduleAttach(pid: String, attempts: Int) {
        if (disposed.get() || attempts <= 0 || pid in failedPids) return
        AppExecutorUtil.getAppScheduledExecutorService().schedule({
            if (disposed.get()) return@schedule
            if (attachService().isAttached(pid)) return@schedule
            val descriptor = try {
                VirtualMachine.list().firstOrNull { it.id() == pid }
            } catch (t: Throwable) {
                null
            }
            if (descriptor == null) return@schedule
            if (IdeProcessFilters.isIdeHelper(descriptor.displayName())) {
                log.info("skip auto-attach for IDE helper pid=$pid (${descriptor.displayName()})")
                return@schedule
            }
            try {
                attachAndRemember(pid, descriptor.displayName())
            } catch (t: Throwable) {
                log.info("auto-attach retry pid=$pid, remaining=${attempts - 1}: ${t.message}")
                scheduleAttach(pid, attempts - 1)
            }
        }, 400, TimeUnit.MILLISECONDS)
    }

    private fun attachNow(pid: String, mainClass: String) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                attachAndRemember(pid, mainClass)
            } catch (t: Throwable) {
                failedPids.add(pid)
                log.warn("auto attach failed for pid=$pid ($mainClass)", t)
            }
        }
    }

    private fun attachAndRemember(pid: String, mainClass: String) {
        val bus = ApplicationManager.getApplication().getService(EventBus::class.java)
        val port = if (bus.port == 0) bus.start() else bus.port
        attachService().attach(pid, port)
        if (mainClass.isNotBlank()) {
            ApiRadarSettings.getInstance().lastAttachMainClass = mainClass
        }
        log.info("auto-attached agent to pid=$pid ($mainClass)")
    }

    private fun attachService(): AgentAttachService =
        ApplicationManager.getApplication().getService(AgentAttachService::class.java)

    private fun pidOf(handler: ProcessHandler): String? {
        try {
            (handler as? OSProcessHandler)?.process?.let { return it.pid().toString() }
            // 兜底：某些进程处理器不是 OSProcessHandler，但同样暴露 getProcess()
            val method = handler.javaClass.methods.firstOrNull {
                it.name == "getProcess" && it.parameterCount == 0
            } ?: return null
            return (method.invoke(handler) as? Process)?.pid()?.toString()
        } catch (t: Throwable) {
            return null
        }
    }

    override fun dispose() {
        disposed.set(true)
        watcher.cancel(false)
    }
}
