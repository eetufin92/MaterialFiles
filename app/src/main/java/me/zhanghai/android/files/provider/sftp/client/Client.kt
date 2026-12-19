/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.sftp.client

import java8.nio.channels.SeekableByteChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.provider.common.LocalWatchService
import me.zhanghai.android.files.provider.common.NotifyEntryModifiedSeekableByteChannel
import me.zhanghai.android.files.util.closeSafe
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.ConnectionException
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.RemoteFile
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.TransportException
import net.schmizz.sshj.transport.verification.PromiscuousVerifier
import net.schmizz.sshj.userauth.UserAuthException
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicLong
import java8.nio.file.Path as Java8Path

object Client {
    private const val CONNECT_TIMEOUT_MILLIS = 10_000
    private const val TIMEOUT_MILLIS = 20_000
    private const val KEEP_ALIVE_INTERVAL_SECONDS = 30
    private const val MAX_RETRIES = 2
    private const val RETRY_DELAY_MILLIS = 250L

    @Volatile
    lateinit var authenticator: Authenticator

    private data class ClientConnection(
        val sshClient: SSHClient,
        val sftpClient: SFTPClient
    )

    private val clients = ConcurrentHashMap<Authority, ClientConnection>()
    private val authorityLocks = ConcurrentHashMap<Authority, Any>()
    private val resetEpochs = ConcurrentHashMap<Authority, AtomicLong>()
    private val currentAttemptClient = ThreadLocal<Pair<Authority, ClientConnection>?>()

    private val directoryFileAttributesCache =
        Collections.synchronizedMap(WeakHashMap<Path, FileAttributes>())

    fun resetConnection(authority: Authority) {
        resetEpochs.getOrPut(authority) { AtomicLong() }.incrementAndGet()
        val connection = clients.remove(authority) ?: return
        closeConnectionAsync(connection)
    }

    private fun invalidateClient(authority: Authority, connection: ClientConnection) {
        if (clients.remove(authority, connection)) {
            closeConnectionAsync(connection)
        }
    }

    private fun closeConnectionAsync(connection: ClientConnection) {
        @Suppress("OPT_IN_USAGE")
        GlobalScope.launch(Dispatchers.IO) {
            connection.sftpClient.closeSafe()
            connection.sshClient.closeSafe()
        }
    }

    private fun <T> runWithRetry(authority: Authority, block: () -> T): T {
        val previousClient = currentAttemptClient.get()
        try {
            var lastException: ClientException? = null
            for (attempt in 0..MAX_RETRIES) {
                currentAttemptClient.set(null)
                try {
                    return block()
                } catch (e: ClientException) {
                    lastException = e
                    if (attempt >= MAX_RETRIES || Thread.currentThread().isInterrupted ||
                        !e.isRecoverableError
                    ) {
                        throw e
                    }
                    val failedAttempt = currentAttemptClient.get()
                    if (failedAttempt != null) {
                        invalidateClient(failedAttempt.first, failedAttempt.second)
                    } else {
                        clients.remove(authority)?.let { closeConnectionAsync(it) }
                    }
                    if (attempt > 0) {
                        try {
                            Thread.sleep(RETRY_DELAY_MILLIS)
                        } catch (ie: InterruptedException) {
                            Thread.currentThread().interrupt()
                            throw e
                        }
                    }
                }
            }
            throw lastException!!
        } finally {
            if (previousClient != null) {
                currentAttemptClient.set(previousClient)
            } else {
                currentAttemptClient.remove()
            }
        }
    }

    private val ClientException.isRecoverableError: Boolean
        get() {
            var current: Throwable? = this
            var hasRecoverableSignal = false
            while (current != null) {
                if (current is UserAuthException) {
                    return false
                }
                if (current is SocketTimeoutException) {
                    hasRecoverableSignal = true
                } else if (current is InterruptedException || current is InterruptedIOException) {
                    return false
                }
                if (current is TransportException ||
                    current is ConnectionException ||
                    current is EOFException ||
                    current is SocketException ||
                    current is TimeoutException
                ) {
                    hasRecoverableSignal = true
                } else if (current is IOException) {
                    val message = current.message
                    if (message != null && (
                        message.contains("Broken pipe", ignoreCase = true) ||
                        message.contains("Connection reset", ignoreCase = true) ||
                        message.contains("Connection abort", ignoreCase = true) ||
                        message.contains("Socket closed", ignoreCase = true) ||
                        message.contains("Stream closed", ignoreCase = true) ||
                        message.contains("Read timed out", ignoreCase = true) ||
                        message.contains("Write timed out", ignoreCase = true) ||
                        message.contains("Connection timed out", ignoreCase = true) ||
                        message.contains("Broken transport", ignoreCase = true) ||
                        message.contains("EOF", ignoreCase = true)
                    )) {
                        hasRecoverableSignal = true
                    }
                }
                current = current.cause
            }
            return hasRecoverableSignal
        }

    @Throws(ClientException::class)
    fun access(path: Path, flags: Set<OpenMode>) {
        runWithRetry(path.authority) {
            val file = open(path, flags, FileAttributes.EMPTY)
            try {
                file.close()
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
    }

    @Throws(ClientException::class)
    fun lstat(path: Path): FileAttributes = runWithRetry(path.authority) {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.let {
                return@runWithRetry it.also { directoryFileAttributesCache -= path }
            }
        }
        try {
            client.lstat(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun mkdir(path: Path, attributes: FileAttributes) {
        runWithRetry(path.authority) {
            val client = getClient(path.authority)
            try {
                client.sftpEngine.makeDir(path.remotePath, attributes)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        LocalWatchService.onEntryCreated(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun open(path: Path, flags: Set<OpenMode>, attributes: FileAttributes): RemoteFile {
        val client = getClient(path.authority)
        return try {
            client.open(path.remotePath, flags, attributes)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun openByteChannel(
        path: Path,
        flags: Set<OpenMode>,
        attributes: FileAttributes
    ): SeekableByteChannel = runWithRetry(path.authority) {
        val file = open(path, flags, attributes)
        NotifyEntryModifiedSeekableByteChannel(
            FileByteChannel(file, flags.contains(OpenMode.APPEND)), path as Java8Path
        )
    }

    @Throws(ClientException::class)
    fun readlink(path: Path): String = runWithRetry(path.authority) {
        val client = getClient(path.authority)
        try {
            client.readlink(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun realpath(path: Path): Path = runWithRetry(path.authority) {
        val client = getClient(path.authority)
        val realPath = try {
            client.canonicalize(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        path.resolve(realPath)
    }

    @Throws(ClientException::class)
    fun remove(path: Path) {
        val attributes = lstat(path)
        val isDirectory = attributes.type == FileMode.Type.DIRECTORY
        if (isDirectory) {
            rmdir(path)
        } else {
            unlink(path)
        }
    }

    // Note that unlike POSIX rename(), this won't overwrite an existing file.
    @Throws(ClientException::class)
    fun rename(path: Path, newPath: Path) {
        if (newPath.authority != path.authority) {
            throw ClientException(
                SFTPException(Response.StatusCode.FAILURE, "Paths aren't on the same authority")
            )
        }
        runWithRetry(path.authority) {
            val client = getClient(path.authority)
            try {
                client.rename(path.remotePath, newPath.remotePath)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        directoryFileAttributesCache -= path
        directoryFileAttributesCache -= newPath
        LocalWatchService.onEntryDeleted(path as Java8Path)
        LocalWatchService.onEntryCreated(newPath as Java8Path)
    }

    @Throws(ClientException::class)
    fun rmdir(path: Path) {
        runWithRetry(path.authority) {
            val client = getClient(path.authority)
            try {
                client.rmdir(path.remotePath)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun scandir(path: Path): List<Path> = runWithRetry(path.authority) {
        val client = getClient(path.authority)
        val files = try {
            client.ls(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
        files.map { file ->
            // The attributes here are from lstat().
            // https://github.com/openssh/openssh-portable/blob/71241fc05db4bbb11bb29340b44b92e2575373d8/sftp-server.c#L1110
            path.resolve(file.name).also { directoryFileAttributesCache[it] = file.attributes }
        }
    }

    @Throws(ClientException::class)
    fun setstat(path: Path, attributes: FileAttributes) {
        runWithRetry(path.authority) {
            val client = getClient(path.authority)
            try {
                client.setattr(path.remotePath, attributes)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryModified(path as Java8Path)
    }

    @Throws(ClientException::class)
    fun stat(path: Path): FileAttributes = runWithRetry(path.authority) {
        val client = getClient(path.authority)
        synchronized(directoryFileAttributesCache) {
            directoryFileAttributesCache[path]?.let {
                if (it.type != FileMode.Type.SYMLINK) {
                    return@runWithRetry it.also { directoryFileAttributesCache -= path }
                }
            }
        }
        try {
            client.stat(path.remotePath)
        } catch (e: IOException) {
            throw ClientException(e)
        }
    }

    @Throws(ClientException::class)
    fun symlink(link: Path, target: String) {
        runWithRetry(link.authority) {
            val client = getClient(link.authority)
            try {
                client.symlink(link.remotePath, target)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        LocalWatchService.onEntryCreated(link as Java8Path)
    }

    @Throws(ClientException::class)
    fun unlink(path: Path) {
        runWithRetry(path.authority) {
            val client = getClient(path.authority)
            try {
                client.rm(path.remotePath)
            } catch (e: IOException) {
                throw ClientException(e)
            }
        }
        directoryFileAttributesCache -= path
        LocalWatchService.onEntryDeleted(path as Java8Path)
    }

    @Throws(ClientException::class)
    private fun getClient(authority: Authority): SFTPClient {
        val lock = authorityLocks.getOrPut(authority) { Any() }
        synchronized(lock) {
            clients[authority]?.let { existing ->
                if (existing.sshClient.isConnected &&
                    existing.sftpClient.sftpEngine.subsystem.isOpen
                ) {
                    currentAttemptClient.set(authority to existing)
                    return existing.sftpClient
                } else {
                    clients.remove(authority, existing)
                    closeConnectionAsync(existing)
                }
            }
            val epochBefore = resetEpochs.getOrPut(authority) { AtomicLong() }.get()
            val authentication = authenticator.getAuthentication(authority)
                ?: throw ClientException("No authentication found for $authority")
            val config = DefaultConfig().apply {
                keepAliveProvider = KeepAliveProvider.KEEP_ALIVE
            }
            val sshClient = SSHClient(config).apply {
                addHostKeyVerifier(PromiscuousVerifier())
                connectTimeout = CONNECT_TIMEOUT_MILLIS
                timeout = TIMEOUT_MILLIS
                connection.timeoutMs = TIMEOUT_MILLIS
                connection.keepAlive.keepAliveInterval = KEEP_ALIVE_INTERVAL_SECONDS
            }
            try {
                sshClient.connect(authority.host, authority.port)
                sshClient.auth(authority.username, authentication.toAuthMethod())
                val sftpClient = sshClient.newSFTPClient()
                val connection = ClientConnection(sshClient, sftpClient)
                val epochAfter = resetEpochs.getOrPut(authority) { AtomicLong() }.get()
                if (epochAfter != epochBefore) {
                    closeConnectionAsync(connection)
                    throw ClientException(IOException("Connection was reset"))
                }
                clients[authority] = connection
                currentAttemptClient.set(authority to connection)
                return sftpClient
            } catch (e: UserAuthException) {
                sshClient.closeSafe()
                throw ClientException(e)
            } catch (e: IOException) {
                sshClient.closeSafe()
                throw ClientException(e)
            }
        }
    }

    interface Path {
        val authority: Authority
        val remotePath: String
        fun resolve(other: String): Path
    }
}
