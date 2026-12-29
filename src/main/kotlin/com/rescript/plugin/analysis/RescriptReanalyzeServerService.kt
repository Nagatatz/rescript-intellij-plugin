package com.rescript.plugin.analysis

import com.intellij.execution.ExecutionException
import com.intellij.execution.configurations.GeneralCommandLine
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.util.concurrency.AppExecutorUtil
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Project-level service that manages the lifecycle of the `reanalyze-server` daemon process.
 *
 * When ReScript >= 12.1.0 is installed and the setting is enabled, this service starts
 * `rescript-tools reanalyze-server` as a background process. The server communicates via a
 * Unix socket (`.rescript-reanalyze.sock`) and transparently accelerates existing
 * `reanalyze -json` invocations from [RescriptReanalyzeAnnotator] and
 * [RescriptUnusedCodeInspection] without any protocol changes.
 *
 * Features:
 * - Detects externally started servers (socket exists but no managed process)
 * - Periodic health checks (every 5 seconds) with automatic restart (up to 3 times)
 * - Clean shutdown on project close via [Disposable]
 *
 * @see RescriptReanalyzeVersionDetector
 * @see RescriptReanalyzeServerStartupActivity
 * @see RescriptCompilationStatusService for a similar service pattern
 */
@Service(Service.Level.PROJECT)
class RescriptReanalyzeServerService(
    private val project: Project,
) : Disposable {
    @Volatile
    var serverState: ServerState = ServerState.STOPPED
        private set

    private var serverProcess: Process? = null
    private var startedByUs: Boolean = false
    private var restartCount = 0
    private var generation = 0L
    private var disposed = false
    private var runningSince = 0L
    private var healthCheckFuture: ScheduledFuture<*>? = null

    /**
     * Represents the possible states of the reanalyze server.
     */
    enum class ServerState {
        /** Server is not running. */
        STOPPED,

        /** Server is being started; waiting for socket. */
        STARTING,

        /** Server was started by this service and is running. */
        RUNNING,

        /** An external server was detected (socket exists, not managed by us). */
        EXTERNAL,
    }

    /**
     * Starts the reanalyze server if conditions are met.
     *
     * Checks for an existing socket (external server), then attempts to start
     * `rescript-tools reanalyze-server` and waits for the socket to appear.
     */
    @Synchronized
    fun startServer() {
        if (disposed || project.isDisposed || serverState != ServerState.STOPPED) return
        restartCount = 0
        scheduleStart(0L)
    }

    private fun scheduleStart(delaySeconds: Long) {
        stopHealthCheck()
        serverState = ServerState.STARTING
        val ticket = ++generation
        healthCheckFuture =
            AppExecutorUtil.getAppScheduledExecutorService().schedule(
                { launch(ticket) },
                delaySeconds,
                TimeUnit.SECONDS,
            )
    }

    @Synchronized
    private fun launch(ticket: Long) {
        if (ticket != generation || disposed || project.isDisposed) return
        val basePath = project.basePath
        if (basePath == null) {
            serverState = ServerState.STOPPED
            return
        }

        // Check for externally started server
        if (isSocketPresent(basePath)) {
            LOG.info("External reanalyze server detected (socket exists)")
            serverState = ServerState.EXTERNAL
            startHealthCheck()
            return
        }

        val toolPath =
            RescriptReanalyzeAnnotator.findReanalyzeTool(basePath) ?: run {
                serverState = ServerState.STOPPED
                LOG.debug("rescript-tools not found, cannot start reanalyze server")
                return
            }

        serverState = ServerState.STARTING

        try {
            val commandLine =
                GeneralCommandLine(toolPath, "reanalyze-server")
                    .withWorkDirectory(basePath)
                    .withCharset(Charsets.UTF_8)

            val process = commandLine.createProcess()
            serverProcess = process
            startedByUs = true

            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(SOCKET_WAIT_TIMEOUT_MS)
            pollSocket(ticket, basePath, deadline)
        } catch (e: ExecutionException) {
            LOG.warn("Failed to create reanalyze server process (command: $toolPath reanalyze-server)", e)
            serverState = ServerState.STOPPED
            notifyServerStartFailure(e.message ?: "Process creation failed")
        } catch (e: IOException) {
            LOG.warn("I/O error while starting reanalyze server (command: $toolPath reanalyze-server)", e)
            serverState = ServerState.STOPPED
            notifyServerStartFailure(e.message ?: "I/O error")
        }
    }

    /**
     * Stops the reanalyze server if it was started by this service.
     */
    @Synchronized
    fun stopServer() {
        generation++
        stopHealthCheck()

        if (startedByUs) {
            stopServerProcess()
            cleanupSocket()
        }

        serverProcess = null
        startedByUs = false
        restartCount = 0
        serverState = ServerState.STOPPED
        LOG.info("Reanalyze server stopped")
    }

    @Synchronized
    override fun dispose() {
        disposed = true
        stopServer()
    }

    private fun stopServerProcess() {
        val process = serverProcess ?: return
        if (process.isAlive) {
            process.destroy()
            try {
                if (!process.waitFor(PROCESS_STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                }
            } catch (e: InterruptedException) {
                process.destroyForcibly()
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun cleanupSocket() {
        val basePath = project.basePath ?: return
        val socketPath = getSocketPath(basePath)
        try {
            Files.deleteIfExists(socketPath)
        } catch (e: IOException) {
            LOG.debug("Failed to delete socket file: $socketPath", e)
        }
    }

    /**
     * Sends a balloon notification to the user when the reanalyze server fails to start.
     *
     * @param reason a human-readable description of the failure cause
     */
    private fun notifyServerStartFailure(reason: String) {
        NotificationGroupManager
            .getInstance()
            .getNotificationGroup("ReScript")
            .createNotification(
                "Reanalyze server failed to start",
                reason,
                NotificationType.WARNING,
            ).notify(project)
    }

    private fun startHealthCheck() {
        stopHealthCheck()
        val ticket = generation
        healthCheckFuture =
            AppExecutorUtil.getAppScheduledExecutorService().scheduleWithFixedDelay(
                { performHealthCheck(ticket) },
                HEALTH_CHECK_INTERVAL_SECONDS,
                HEALTH_CHECK_INTERVAL_SECONDS,
                TimeUnit.SECONDS,
            )
    }

    private fun stopHealthCheck() {
        healthCheckFuture?.cancel(false)
        healthCheckFuture = null
    }

    @Synchronized
    private fun performHealthCheck(ticket: Long) {
        if (ticket != generation || disposed || project.isDisposed) return
        val basePath = project.basePath
        val isProcessAlive = serverProcess?.isAlive == true
        val socketPresent = basePath != null && isSocketPresent(basePath)

        val action =
            RescriptReanalyzeHealthChecker.determineAction(
                state = serverState,
                isProcessAlive = isProcessAlive,
                isSocketPresent = socketPresent,
                restartCount = restartCount,
                maxRestartCount = MAX_RESTART_COUNT,
            )

        when (action) {
            RescriptReanalyzeHealthChecker.HealthCheckAction.HEALTHY -> {
                if (System.nanoTime() - runningSince >= TimeUnit.MINUTES.toNanos(1)) restartCount = 0
            }

            RescriptReanalyzeHealthChecker.HealthCheckAction.NO_CHECK_NEEDED,
            -> { /* no action */ }

            RescriptReanalyzeHealthChecker.HealthCheckAction.RESTART -> {
                LOG.warn("Reanalyze server process died unexpectedly, will restart")
                cleanupSocket()
                startedByUs = false
                serverProcess = null
                restartCount++
                LOG.info("Attempting restart ($restartCount/$MAX_RESTART_COUNT)")
                scheduleStart(restartDelaySeconds(restartCount))
            }

            RescriptReanalyzeHealthChecker.HealthCheckAction.MAX_RESTARTS_REACHED -> {
                LOG.warn("Reanalyze server process died, max restart attempts reached")
                cleanupSocket()
                startedByUs = false
                serverProcess = null
                serverState = ServerState.STOPPED
                stopHealthCheck()
            }

            RescriptReanalyzeHealthChecker.HealthCheckAction.EXTERNAL_LOST -> {
                LOG.info("External reanalyze server no longer available")
                serverState = ServerState.STOPPED
                stopHealthCheck()
            }
        }
    }

    // A pending poll must never publish RUNNING after Stop or an intervening start.
    @Synchronized
    private fun pollSocket(
        ticket: Long,
        basePath: String,
        deadline: Long,
    ) {
        if (ticket != generation || disposed || project.isDisposed) return
        when {
            serverProcess?.isAlive != true || System.nanoTime() - deadline >= 0 -> {
                LOG.warn("Reanalyze server stopped before becoming ready")
                stopServer()
            }

            isSocketPresent(basePath) -> {
                runningSince = System.nanoTime()
                serverState = ServerState.RUNNING
                startHealthCheck()
            }

            else -> {
                healthCheckFuture =
                    AppExecutorUtil.getAppScheduledExecutorService().schedule(
                        { pollSocket(ticket, basePath, deadline) },
                        SOCKET_POLL_INTERVAL_MS,
                        TimeUnit.MILLISECONDS,
                    )
            }
        }
    }

    companion object {
        private val LOG = logger<RescriptReanalyzeServerService>()

        /** Name of the Unix socket file created by `reanalyze-server`. */
        const val SOCKET_FILE_NAME = ".rescript-reanalyze.sock"

        /** The first three automatic starts are delayed by one, two and four seconds. */
        internal fun restartDelaySeconds(attempt: Int): Long = 1L shl (attempt - 1).coerceIn(0, MAX_RESTART_COUNT - 1)

        /** Maximum number of automatic restart attempts after a crash. */
        const val MAX_RESTART_COUNT = 3

        /** Interval between health checks in seconds. */
        const val HEALTH_CHECK_INTERVAL_SECONDS = 5L

        /** Maximum time to wait for the socket to appear in milliseconds. */
        const val SOCKET_WAIT_TIMEOUT_MS = 10_000L

        /** Time to wait for the server process to stop gracefully. */
        const val PROCESS_STOP_TIMEOUT_SECONDS = 5L

        /** Interval between socket existence polls in milliseconds. */
        private const val SOCKET_POLL_INTERVAL_MS = 200L

        /**
         * Returns the path to the reanalyze socket file.
         *
         * @param basePath the project base path
         * @return the socket file path
         */
        fun getSocketPath(basePath: String): Path = Path.of(basePath).resolve(SOCKET_FILE_NAME)

        /**
         * Checks whether the reanalyze socket file exists.
         *
         * @param basePath the project base path
         * @return true if the socket file exists
         */
        fun isSocketPresent(basePath: String): Boolean = Files.exists(getSocketPath(basePath))

        fun getInstance(project: Project): RescriptReanalyzeServerService = project.service()
    }
}
