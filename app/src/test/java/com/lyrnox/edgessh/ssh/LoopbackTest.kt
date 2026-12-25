package com.lyrnox.edgessh.ssh

import com.lyrnox.edgessh.data.Host
import java.security.KeyPairGenerator
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.server.SshServer
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** No device, external host or persistent credentials. The SFTP root is a fresh temp directory. */
class LoopbackTest {
    @get:Rule val folder = TemporaryFolder()

    @Test(timeout = 45_000)
    fun verifyBeforeLoginAndTransferBinaryFile() {
        val serverKey = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val logins = AtomicInteger()
        val root = folder.newFolder().toPath()
        val server = SshServer.setUpDefaultServer().apply {
            host = "127.0.0.1"
            port = 0
            keyPairProvider = KeyPairProvider.wrap(serverKey)
            setPasswordAuthenticator { name, password, _ ->
                logins.incrementAndGet()
                name == "fixture" && password == "test-only"
            }
            fileSystemFactory = VirtualFileSystemFactory(root)
            subsystemFactories = listOf(SftpSubsystemFactory.Builder().build())
        }
        val pins = object : HostPins {
            @Volatile var saved: String? = null
            override fun get(hostname: String, port: Int) = saved
            override fun put(hostname: String, port: Int, fingerprint: String) { saved = fingerprint }
        }
        val conn = SshConnection(pins)
        val sftp = SftpManager(conn)
        try {
            server.start()
            val host = Host(name = "local", hostname = "127.0.0.1", port = server.port, username = "fixture")
            fun connect() = runBlocking { conn.connect(host, SshCredentials(password = "test-only")) }
            val first = assertThrows(FingerprintUnknownException::class.java) { connect() }
            assertNull(first.previousFingerprint)
            assertEquals(host.port, first.port)
            assertEquals(hostFingerprint(serverKey.public), first.sha256Fingerprint)
            pins.saved = "SHA256:prior"
            val changed = assertThrows(FingerprintUnknownException::class.java) { connect() }
            assertEquals("SHA256:prior", changed.previousFingerprint)
            assertEquals(0, logins.get())
            pins.saved = first.sha256Fingerprint
            connect()
            assertTrue(conn.isConnected)
            assertEquals(1, logins.get())
            runBlocking {
                val data = ByteArray(120_001) { it.toByte() }
                val path = "/传输 test.bin"
                sftp.uploadStream(data.inputStream(), path, overwrite = false) {}
                val entry = sftp.listDir("/").single()
                assertEquals(path, entry.path)
                val local = folder.newFile()
                sftp.download(entry.path, local)
                assertArrayEquals(data, local.readBytes())
                val remote = root.resolve(entry.name)
                val refused = runCatching { sftp.uploadStream(byteArrayOf(1).inputStream(), path, false) {} }
                assertTrue(refused.exceptionOrNull() is IllegalStateException)
                assertArrayEquals(data, Files.readAllBytes(remote))
                val executable = PosixFilePermissions.fromString("rwxr-x---")
                Files.setPosixFilePermissions(remote, executable)
                val replacement = "replacement".toByteArray()
                sftp.uploadStream(replacement.inputStream(), path, true) {}
                assertArrayEquals(replacement, Files.readAllBytes(remote))
                assertEquals(executable, Files.getPosixFilePermissions(remote))
                sftp.delete(entry)
                assertTrue(sftp.listDir("/").isEmpty())
            }
        } finally {
            sftp.close()
            conn.disconnect()
            server.stop(true)
        }
        assertFalse(conn.isConnected)
    }
}
