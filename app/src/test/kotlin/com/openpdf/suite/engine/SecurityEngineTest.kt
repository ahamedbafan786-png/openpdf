package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class SecurityEngineTest {

    private fun createSamplePdf(): ByteArray {
        val doc = PDDocument()
        doc.addPage(PDPage())
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    @Test
    fun testPermissionsBitmask_roundtripConversion() {
        val perms = PdfPermissions(
            allowPrinting = true,
            allowCopying = false,
            allowAnnotations = true,
            allowFormFilling = true,
            allowPageAssembly = false,
            allowModify = false,
            allowAccessibility = true
        )

        val bitmask = perms.toBitmask()
        val decoded = PdfPermissions.fromBitmask(bitmask)

        assertEquals(perms.allowPrinting, decoded.allowPrinting)
        assertEquals(perms.allowCopying, decoded.allowCopying)
        assertEquals(perms.allowAnnotations, decoded.allowAnnotations)
        assertEquals(perms.allowFormFilling, decoded.allowFormFilling)
        assertEquals(perms.allowPageAssembly, decoded.allowPageAssembly)
        assertEquals(perms.allowModify, decoded.allowModify)
        assertEquals(perms.allowAccessibility, decoded.allowAccessibility)
    }

    @Test
    fun testProtectPdf_userAndOwnerPassword_aes256_verifiesKeyLengthAndAccess() {
        val srcPdf = createSamplePdf()
        val userPwd = "userSecret123"
        val ownerPwd = "ownerSecret456"

        val protectedOut = ByteArrayOutputStream()
        SecurityEngine.protectPdf(
            input = ByteArrayInputStream(srcPdf),
            output = protectedOut,
            userPassword = userPwd,
            ownerPassword = ownerPwd,
            permissions = PdfPermissions(
                allowPrinting = true,
                allowCopying = false,
                allowAnnotations = false,
                allowModify = false
            )
        )

        val protectedBytes = protectedOut.toByteArray()

        // Opening without password or with wrong password should fail
        assertThrows(InvalidPasswordException::class.java) {
            PDDocument.load(ByteArrayInputStream(protectedBytes))
        }
        assertThrows(InvalidPasswordException::class.java) {
            PDDocument.load(ByteArrayInputStream(protectedBytes), "wrongPassword")
        }

        // Opening with user password should succeed and verify AES-256 key length
        val userDoc = PDDocument.load(ByteArrayInputStream(protectedBytes), userPwd)
        assertTrue(userDoc.isEncrypted)
        assertEquals(256, userDoc.encryption.length)
        assertTrue(userDoc.currentAccessPermission.canPrint())
        assertFalse(userDoc.currentAccessPermission.canExtractContent())
        assertFalse(userDoc.currentAccessPermission.canModify())
        assertFalse(userDoc.currentAccessPermission.isOwnerPermission)
        userDoc.close()

        // Opening with owner password should succeed and grant full owner access
        val ownerDoc = PDDocument.load(ByteArrayInputStream(protectedBytes), ownerPwd)
        assertTrue(ownerDoc.isEncrypted)
        assertEquals(256, ownerDoc.encryption.length)
        assertTrue(ownerDoc.currentAccessPermission.isOwnerPermission)
        ownerDoc.close()
    }

    @Test
    fun testProtectPdf_ownerOnlyPassword_allowsOpenWithoutPasswordButRestrictsPermissions() {
        val srcPdf = createSamplePdf()
        val ownerPwd = "masterOnlyPassword"

        val protectedOut = ByteArrayOutputStream()
        SecurityEngine.protectPdf(
            input = ByteArrayInputStream(srcPdf),
            output = protectedOut,
            userPassword = "",
            ownerPassword = ownerPwd,
            permissions = PdfPermissions(
                allowPrinting = false,
                allowCopying = false,
                allowAnnotations = false,
                allowModify = false
            )
        )

        val protectedBytes = protectedOut.toByteArray()

        // Document can be opened with empty user password
        val openDoc = PDDocument.load(ByteArrayInputStream(protectedBytes))
        assertTrue(openDoc.isEncrypted)
        assertEquals(256, openDoc.encryption.length)
        assertFalse(openDoc.currentAccessPermission.isOwnerPermission)
        assertFalse(openDoc.currentAccessPermission.canPrint())
        assertFalse(openDoc.currentAccessPermission.canExtractContent())
        openDoc.close()

        // Owner password grants unrestricted access
        val ownerDoc = PDDocument.load(ByteArrayInputStream(protectedBytes), ownerPwd)
        assertTrue(ownerDoc.currentAccessPermission.isOwnerPermission)
        ownerDoc.close()
    }

    @Test
    fun testProtectPdf_emptyPasswords_throwsIllegalArgumentException() {
        val srcPdf = createSamplePdf()
        assertThrows(IllegalArgumentException::class.java) {
            SecurityEngine.protectPdf(
                input = ByteArrayInputStream(srcPdf),
                output = ByteArrayOutputStream(),
                userPassword = "",
                ownerPassword = ""
            )
        }
    }

    @Test
    fun testUnlockPdf_withOwnerPassword_removesEncryption() {
        val srcPdf = createSamplePdf()
        val userPwd = "userPassword"
        val ownerPwd = "ownerPassword"

        val protectedOut = ByteArrayOutputStream()
        SecurityEngine.protectPdf(
            input = ByteArrayInputStream(srcPdf),
            output = protectedOut,
            userPassword = userPwd,
            ownerPassword = ownerPwd
        )

        val unlockedOut = ByteArrayOutputStream()
        SecurityEngine.unlockPdf(
            input = ByteArrayInputStream(protectedOut.toByteArray()),
            output = unlockedOut,
            password = ownerPwd
        )

        val unlockedDoc = PDDocument.load(ByteArrayInputStream(unlockedOut.toByteArray()))
        assertFalse(unlockedDoc.isEncrypted)
        assertEquals(1, unlockedDoc.numberOfPages)
        unlockedDoc.close()
    }

    @Test
    fun testUnlockPdf_withWrongPassword_throwsInvalidPasswordException() {
        val srcPdf = createSamplePdf()
        val protectedOut = ByteArrayOutputStream()
        SecurityEngine.protectPdf(
            input = ByteArrayInputStream(srcPdf),
            output = protectedOut,
            userPassword = "correctPassword",
            ownerPassword = "correctPassword"
        )

        assertThrows(InvalidPasswordException::class.java) {
            SecurityEngine.unlockPdf(
                input = ByteArrayInputStream(protectedOut.toByteArray()),
                output = ByteArrayOutputStream(),
                password = "wrongPassword"
            )
        }
    }

    @Test
    fun testUnlockPdf_unencryptedDocument_passesThrough() {
        val srcPdf = createSamplePdf()
        val unlockedOut = ByteArrayOutputStream()
        SecurityEngine.unlockPdf(
            input = ByteArrayInputStream(srcPdf),
            output = unlockedOut,
            password = ""
        )

        val doc = PDDocument.load(ByteArrayInputStream(unlockedOut.toByteArray()))
        assertFalse(doc.isEncrypted)
        assertEquals(1, doc.numberOfPages)
        doc.close()
    }
}
