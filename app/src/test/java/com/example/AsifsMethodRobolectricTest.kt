package com.example

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.repository.AppDataRepository
import com.example.engine.SequenceEngine
import com.example.security.BackupCryptoManager
import com.example.security.PinHasher
import com.example.security.ValueCipher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeCipher : ValueCipher {
    override fun encrypt(plaintext: String): String =
        "fake:" + Base64.encodeToString(plaintext.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun decrypt(ciphertext: String): String {
        if (!ciphertext.startsWith("fake:")) return ""
        val decoded = Base64.decode(ciphertext.removePrefix("fake:"), Base64.NO_WRAP)
        return String(decoded, Charsets.UTF_8)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AsifsMethodRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: AppDataRepository
    private lateinit var sequenceEngine: SequenceEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = AppDataRepository(database, FakeCipher())
        sequenceEngine = SequenceEngine(repository)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun appNameMatchesAsifsMethod() {
        assertEquals("Asif's Method", context.getString(R.string.app_name))
    }

    @Test
    fun independentSequencesWrapAndResetSilently() = runTest {
        val superProxy = "com.example.superproxy"
        val gmail = "com.google.android.gm"

        repository.addApplication(superProxy, "Super Proxy")
        repository.addValue(superProxy, "Server", "10.0.0.1", false)
        repository.addValue(superProxy, "Port", "8080", false)
        repository.addValue(superProxy, "User", "asif", false)
        repository.addValue(superProxy, "Pass", "s3cr3t", true)

        repository.addApplication(gmail, "Gmail")
        repository.addValue(gmail, "Email", "user@example.com", false)
        repository.addValue(gmail, "Password", "mailpass", true)

        // Advance Super Proxy twice
        assertEquals("10.0.0.1", sequenceEngine.nextValueForApp(superProxy)?.valueText)
        assertEquals("8080", sequenceEngine.nextValueForApp(superProxy)?.valueText)

        // Gmail must remain completely independent and start at Email
        assertEquals("user@example.com", sequenceEngine.nextValueForApp(gmail)?.valueText)

        // Continue Super Proxy to end and verify wrap-around
        assertEquals("asif", sequenceEngine.nextValueForApp(superProxy)?.valueText)
        assertEquals("s3cr3t", sequenceEngine.nextValueForApp(superProxy)?.valueText)
        assertEquals("10.0.0.1", sequenceEngine.nextValueForApp(superProxy)?.valueText)

        // Advance both then reset all
        assertEquals("8080", sequenceEngine.nextValueForApp(superProxy)?.valueText)
        assertEquals("mailpass", sequenceEngine.nextValueForApp(gmail)?.valueText)

        sequenceEngine.resetAll()

        // Both restart at their respective first values without data loss
        assertEquals("10.0.0.1", sequenceEngine.nextValueForApp(superProxy)?.valueText)
        assertEquals("user@example.com", sequenceEngine.nextValueForApp(gmail)?.valueText)
        assertEquals(4, repository.getDecryptedValuesForApp(superProxy).size)
        assertEquals(2, repository.getDecryptedValuesForApp(gmail).size)
    }

    @Test
    fun reorderAndDeleteDoNotLeakAcrossApps() = runTest {
        val appA = "pkg.alpha"
        val appB = "pkg.beta"
        repository.addApplication(appA, "Alpha")
        repository.addApplication(appB, "Beta")

        val id1 = repository.addValue(appA, "First", "A1", false)
        val id2 = repository.addValue(appA, "Second", "A2", false)
        repository.addValue(appB, "Only", "B1", false)

        // Reorder appA: Second before First
        repository.reorderValues(appA, listOf(id2, id1))
        val reordered = repository.getDecryptedValuesForApp(appA)
        assertEquals(listOf("A2", "A1"), reordered.map { it.plaintext })

        // Deleting appA must NOT affect appB
        repository.deleteApplication(appA)
        assertTrue(repository.getDecryptedValuesForApp(appA).isEmpty())
        assertEquals(listOf("B1"), repository.getDecryptedValuesForApp(appB).map { it.plaintext })
    }

    @Test
    fun encryptedBackupRoundtripRestoresAppsAndValues() = runTest {
        val pkg = "pkg.proxy"
        repository.addApplication(pkg, "Super Proxy")
        repository.addValue(pkg, "Server", "proxy.local", false)
        repository.addValue(pkg, "Password", "topsecret", true)

        val json = repository.exportBackupJson()
        val encrypted = BackupCryptoManager.encryptBackup(json, "strongpass".toCharArray())
        assertNotEquals(json, encrypted)
        assertFalse(encrypted.contains("topsecret"))

        // Wipe and restore
        repository.deleteApplication(pkg)
        assertTrue(repository.getDecryptedValuesForApp(pkg).isEmpty())

        val decryptedJson = BackupCryptoManager.decryptBackup(encrypted, "strongpass".toCharArray())
        val restoredCount = repository.importBackupJson(decryptedJson, replaceExisting = true)
        assertEquals(1, restoredCount)

        val restored = repository.getDecryptedValuesForApp(pkg)
        assertEquals(2, restored.size)
        assertEquals("proxy.local", restored[0].plaintext)
        assertEquals("topsecret", restored[1].plaintext)
        assertTrue(restored[1].isSensitive)
    }

    @Test
    fun pinHasherVerifiesValidPinAndRejectsInvalid() {
        val record = PinHasher.hashPin("2580")
        assertTrue(PinHasher.verifyPin("2580", record.hashBase64, record.saltBase64))
        assertFalse(PinHasher.verifyPin("1234", record.hashBase64, record.saltBase64))
    }
}
