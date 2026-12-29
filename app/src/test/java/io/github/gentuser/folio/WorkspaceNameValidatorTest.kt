package io.github.gentuser.folio

import io.github.gentuser.folio.data.model.WorkspaceNameValidator
import io.github.gentuser.folio.data.model.WorkspaceNameValidator.ExistingWorkspace
import io.github.gentuser.folio.data.model.WorkspaceNameValidator.ValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceNameValidatorTest {

    @Test
    fun `folderNameFor lowercases, strips accents and replaces spaces`() {
        assertEquals("ricette_di_mamma", WorkspaceNameValidator.folderNameFor("Ricette di mamma"))
        assertEquals("spese_cafe", WorkspaceNameValidator.folderNameFor("Spese café"))
        assertEquals("a_e_i_o_u", WorkspaceNameValidator.folderNameFor("À è ì ò ù"))
        assertEquals("note_2024", WorkspaceNameValidator.folderNameFor("  Note  2024 "))
        assertEquals("generale", WorkspaceNameValidator.folderNameFor("Generale"))
    }

    @Test
    fun `validate accepts a valid name and keeps displayName as typed`() {
        val result = WorkspaceNameValidator.validate(
            "  Ricette di mamma  ",
            listOf(ExistingWorkspace("Generale", "generale"))
        )
        assertEquals(ValidationResult.Valid("Ricette di mamma", "ricette_di_mamma"), result)
    }

    @Test
    fun `validate rejects empty names`() {
        assertEquals(
            ValidationResult.Invalid(WorkspaceNameValidator.ErrorReason.INVALID),
            WorkspaceNameValidator.validate("   ", emptyList())
        )
    }

    @Test
    fun `validate rejects forbidden characters and emoji`() {
        listOf("a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b", "Café ☕").forEach { raw ->
            assertEquals(
                "input: $raw",
                ValidationResult.Invalid(WorkspaceNameValidator.ErrorReason.INVALID),
                WorkspaceNameValidator.validate(raw, emptyList())
            )
        }
    }

    @Test
    fun `validate rejects case-insensitive duplicates after trim`() {
        val result = WorkspaceNameValidator.validate(
            "  generale ",
            listOf(ExistingWorkspace("Generale", "generale"))
        )
        assertEquals(ValidationResult.Invalid(WorkspaceNameValidator.ErrorReason.DUPLICATE), result)
    }

    @Test
    fun `validate rejects folderName collisions from different display names`() {
        val result = WorkspaceNameValidator.validate(
            "Spese cafe",
            listOf(ExistingWorkspace("Spese café", "spese_cafe"))
        )
        assertEquals(ValidationResult.Invalid(WorkspaceNameValidator.ErrorReason.FOLDER_COLLISION), result)
    }

    @Test
    fun `validate accepts accented letters, digits, hyphen and underscore`() {
        val result = WorkspaceNameValidator.validate("Città-2024_à", emptyList())
        assertTrue(result is ValidationResult.Valid)
        assertEquals("citta-2024_a", (result as ValidationResult.Valid).folderName)
    }
}
