package com.example.carriex.diagnostics

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class DiagnosticLoggerTest {
    private fun directory() = Files.createTempDirectory("carriex-logs-").toFile()

    @Test fun journalPersistsAndRotatesWithinTwoHardByteBounds() {
        val dir = directory()
        try {
            val journal = DiagnosticJournal(dir,512)
            repeat(100) { journal.append("event.$it " + "😀".repeat(100)) }
            assertEquals(2, dir.listFiles()!!.size)
            assertTrue(dir.listFiles()!!.all { it.length() <= 512 })
            val restored = DiagnosticJournal(dir,512).contents()
            assertTrue(restored.contains("event.99"))
            assertFalse(restored.contains("event.0 "))
            assertFalse(restored.contains('\uFFFD'))
        } finally { dir.deleteRecursively() }
    }

    @Test fun loggerDefaultsToEnabledSurvivesRestartAndHonorsOptOutAndClear() {
        val dir = directory()
        try {
            DiagnosticLogger(dir).use { logger ->
                assertTrue(logger.enabled)
                logger.event("APP","FIRST")
                assertTrue(logger.snapshot().contains("APP FIRST"))
                logger.enable(false)
                logger.event("APP","SHOULD_NOT_EXIST")
                assertFalse(logger.snapshot().contains("SHOULD_NOT_EXIST"))
            }
            DiagnosticLogger(dir,false).use { logger ->
                assertTrue(logger.snapshot().contains("APP FIRST"))
                logger.enable(true); logger.event("APP","SECOND")
                assertTrue(logger.snapshot().contains("APP SECOND"))
                logger.clear(); assertEquals("",logger.snapshot()); assertTrue(logger.live().isEmpty())
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun errorsAndFieldsExcludeSecretsWhileRetainingCodeLocations() {
        val dir = directory()
        try {
            DiagnosticLogger(dir).use { logger ->
                val error = IOException("MESSAGE CONTENT password=private token=xyz https://private.example")
                logger.failure("HTTP","REQUEST",error,listOf("token" to "SECRET_TOKEN","body" to "MESSAGE CONTENT","server" to "private.example"))
                val text = logger.snapshot()
                for(secret in listOf("MESSAGE CONTENT","SECRET_TOKEN","password=private","token=xyz","private.example")) assertFalse(text.contains(secret))
                assertTrue(text.contains("java.io.IOException"))
                assertTrue(text.contains("DiagnosticLoggerTest"))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun crashWritesSynchronouslyAndDelegatesNoThrowableMessagesToDisk() {
        val dir = directory()
        try {
            DiagnosticLogger(dir).use { logger ->
                logger.failure("APP","UNCAUGHT",IllegalStateException("SECRET_CRASH_MESSAGE"),immediate=true)
                val persisted = DiagnosticJournal(dir).contents()
                assertTrue(persisted.contains("APP UNCAUGHT"))
                assertTrue(persisted.contains("java.lang.IllegalStateException"))
                assertFalse(persisted.contains("SECRET_CRASH_MESSAGE"))
            }
        } finally { dir.deleteRecursively() }
    }

    @Test fun referencePseudonymsDependOnInstallSaltAndHideRoutesAndIdentifiers() {
        val a = DiagnosticPrivacy.reference("https://private.server",ByteArray(32) { 1 })
        assertEquals(a,DiagnosticPrivacy.reference("https://private.server",ByteArray(32) { 1 }))
        assertNotEquals(a,DiagnosticPrivacy.reference("https://private.server",ByteArray(32) { 2 }))
        assertEquals("messages.ack",DiagnosticPrivacy.endpoint(listOf("messages","PRIVATE_ID","ack")))
        assertEquals("groups",DiagnosticPrivacy.endpoint(listOf("groups","SECRET_GROUP")))
        assertEquals("[redacted]",DiagnosticPrivacy.field("server","a".repeat(64)))
    }

    @Test fun storageFailureIsReportedWithoutThrowingOrExposingAPath() {
        val file = File.createTempFile("carriex-log-not-directory-",".tmp")
        try {
            val journal = DiagnosticJournal(file)
            journal.append("event")
            assertNotNull(journal.failure)
            assertFalse(journal.failure!!.contains(file.path))
        } finally { file.delete() }
    }
}
