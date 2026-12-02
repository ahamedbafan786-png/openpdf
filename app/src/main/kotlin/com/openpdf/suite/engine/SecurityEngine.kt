package com.openpdf.suite.engine

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.InputStream
import java.io.OutputStream

data class PdfPermissions(
    val allowPrinting: Boolean = false,
    val allowCopying: Boolean = false,
    val allowAnnotations: Boolean = false,
    val allowFormFilling: Boolean = false,
    val allowPageAssembly: Boolean = false,
    val allowModify: Boolean = false,
    val allowAccessibility: Boolean = true
) {
    fun toAccessPermission(): AccessPermission {
        val perm = AccessPermission()
        perm.setCanPrint(allowPrinting)
        perm.setCanPrintDegraded(allowPrinting)
        perm.setCanExtractContent(allowCopying)
        perm.setCanModifyAnnotations(allowAnnotations)
        perm.setCanFillInForm(allowFormFilling)
        perm.setCanAssembleDocument(allowPageAssembly)
        perm.setCanModify(allowModify)
        perm.setCanExtractForAccessibility(allowAccessibility)
        return perm
    }

    /**
     * Standard ISO 32000 32-bit permission bitmask.
     */
    fun toBitmask(): Int = toAccessPermission().permissionBytes

    companion object {
        fun fromBitmask(mask: Int): PdfPermissions {
            val perm = AccessPermission(mask)
            return fromAccessPermission(perm)
        }

        fun fromAccessPermission(perm: AccessPermission): PdfPermissions {
            return PdfPermissions(
                allowPrinting = perm.canPrint(),
                allowCopying = perm.canExtractContent(),
                allowAnnotations = perm.canModifyAnnotations(),
                allowFormFilling = perm.canFillInForm(),
                allowPageAssembly = perm.canAssembleDocument(),
                allowModify = perm.canModify(),
                allowAccessibility = perm.canExtractForAccessibility()
            )
        }
    }
}

object SecurityEngine {

    /**
     * Encrypts a PDF document with ISO 32000-2 AES-256 encryption.
     * Supports dual passwords: userPassword for document open, ownerPassword for permission unlocking.
     */
    fun protectPdf(
        input: InputStream,
        output: OutputStream,
        userPassword: String?,
        ownerPassword: String?,
        permissions: PdfPermissions = PdfPermissions()
    ) {
        val uPwd = userPassword ?: ""
        val oPwd = if (!ownerPassword.isNullOrEmpty()) ownerPassword else uPwd

        require(uPwd.isNotEmpty() || oPwd.isNotEmpty()) {
            "At least one password (User or Owner) must be provided to protect the PDF."
        }

        val document = PDDocument.load(input)
        try {
            val accessPermission = permissions.toAccessPermission()

            // StandardProtectionPolicy with owner password, user password, and permissions
            val policy = StandardProtectionPolicy(oPwd, uPwd, accessPermission).apply {
                setEncryptionKeyLength(256)
                setPreferAES(true)
            }

            document.protect(policy)
            document.save(output)
            output.flush()
        } finally {
            document.close()
        }
    }

    /**
     * Unlocks and completely decrypts a PDF document using the provided password.
     */
    fun unlockPdf(
        input: InputStream,
        output: OutputStream,
        password: String = ""
    ) {
        val document = PDDocument.load(input, password)
        try {
            if (document.isEncrypted) {
                document.isAllSecurityToBeRemoved = true
            }
            document.save(output)
            output.flush()
        } finally {
            document.close()
        }
    }
}
