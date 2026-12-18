package app.homepaper.prototype

import androidx.compose.ui.graphics.luminance
import app.homepaper.prototype.domain.registration.MunicipalityConflictChoice
import app.homepaper.prototype.domain.registration.RegistrationBoardState
import app.homepaper.prototype.domain.registration.RegistrationEntrance
import app.homepaper.prototype.domain.registration.RegistrationStepId
import app.homepaper.prototype.domain.registration.StepVisualState
import app.homepaper.prototype.domain.theme.AppColorTheme
import app.homepaper.prototype.domain.theme.AppThemeMode
import app.homepaper.prototype.domain.theme.AppearanceSettings
import app.homepaper.prototype.domain.theme.resolveDarkMode
import app.homepaper.prototype.ui.theme.HomePaperPalettes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class V7DesignAndBoardTest {

    @Test
    fun fixedStepSequence_matchesAllThreeEntrancesInOrder() {
        assertEquals(
            listOf(
                RegistrationStepId.CAPTURE_SOURCE,
                RegistrationStepId.CAPTURE_READ,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            ),
            RegistrationEntrance.CAPTURE.steps,
        )
        assertEquals(
            listOf(
                RegistrationStepId.TEXT_WRITE,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            ),
            RegistrationEntrance.TEXT_INPUT.steps,
        )
        assertEquals(
            listOf(
                RegistrationStepId.MUNICIPALITY_SELECT,
                RegistrationStepId.MUNICIPALITY_AREA,
                RegistrationStepId.REVIEW,
                RegistrationStepId.REGISTER,
            ),
            RegistrationEntrance.MUNICIPALITY.steps,
        )
    }

    @Test
    fun boardCells_andJumpToCompletedStep_enforceTokenRules() {
        val initial = RegistrationBoardState(entrance = RegistrationEntrance.CAPTURE)
            .withSummary(RegistrationStepId.CAPTURE_SOURCE, "写真 2枚")
            .advance() // at CAPTURE_READ
            .withSummary(RegistrationStepId.CAPTURE_READ, "142文字")
            .advance() // at REVIEW

        val cellsAtReview = initial.cells()
        assertEquals(4, cellsAtReview.size)
        assertEquals(StepVisualState.COMPLETED, cellsAtReview[0].visualState)
        assertTrue(cellsAtReview[0].canTap)
        assertEquals("写真 2枚", cellsAtReview[0].summaryLine)
        assertEquals(StepVisualState.COMPLETED, cellsAtReview[1].visualState)
        assertTrue(cellsAtReview[1].canTap)
        assertEquals(StepVisualState.ACTIVE, cellsAtReview[2].visualState)
        assertFalse(cellsAtReview[2].canTap)
        assertEquals(StepVisualState.UPCOMING, cellsAtReview[3].visualState)
        assertFalse(cellsAtReview[3].canTap)

        // Jumping back to COMPLETED step moves token without altering fixed step list
        val jumpedBack = initial.jumpToCompletedStep(RegistrationStepId.CAPTURE_SOURCE)
        assertEquals(RegistrationStepId.CAPTURE_SOURCE, jumpedBack.activeStepId)
        assertEquals(RegistrationEntrance.CAPTURE.steps, jumpedBack.steps)

        // Trying to jump forward to UPCOMING or ACTIVE is ignored
        val ignoredForward = jumpedBack.jumpToCompletedStep(RegistrationStepId.REVIEW)
        assertEquals(RegistrationStepId.CAPTURE_SOURCE, ignoredForward.activeStepId)

        // Once confirmed at final step, completed steps lock against jumping back
        val confirmedAtEnd = initial
            .copy(activeDraftDocId = 42L, draftConfirmed = true)
            .advance()
        assertEquals(RegistrationStepId.REGISTER, confirmedAtEnd.activeStepId)
        assertTrue(confirmedAtEnd.cells().take(3).none { it.canTap })
        val lockedJump = confirmedAtEnd.jumpToCompletedStep(RegistrationStepId.CAPTURE_SOURCE)
        assertEquals(RegistrationStepId.REGISTER, lockedJump.activeStepId)
    }

    @Test
    fun invalidateDownstreamFrom_clearsStaleDownstreamState() {
        val textState = RegistrationBoardState(entrance = RegistrationEntrance.TEXT_INPUT)
            .withSummary(RegistrationStepId.TEXT_WRITE, "下書き作成済み")
            .advance()
            .withSummary(RegistrationStepId.REVIEW, "確認済み")
            .copy(activeDraftDocId = 99L, draftConfirmed = true)
            .jumpToCompletedStep(RegistrationStepId.TEXT_WRITE)
            .invalidateDownstreamFrom(RegistrationStepId.TEXT_WRITE)

        assertNull(textState.activeDraftDocId)
        assertFalse(textState.draftConfirmed)
        assertEquals("下書き作成済み", textState.stepSummaries[RegistrationStepId.TEXT_WRITE])
        assertNull(textState.stepSummaries[RegistrationStepId.REVIEW])

        val muniState = RegistrationBoardState(entrance = RegistrationEntrance.MUNICIPALITY)
            .withSummary(RegistrationStepId.MUNICIPALITY_SELECT, "福井県福井市")
            .advance()
            .withSummary(RegistrationStepId.MUNICIPALITY_AREA, "順化地区")
            .advance()
            .copy(
                municipalityRegistered = true,
                municipalityConflictChoices = mapOf(1L to MunicipalityConflictChoice.KEEP_USER_EDIT),
            )
            .invalidateDownstreamFrom(RegistrationStepId.MUNICIPALITY_SELECT)

        assertFalse(muniState.municipalityRegistered)
        assertTrue(muniState.municipalityConflictChoices.isEmpty())
        assertNull(muniState.stepSummaries[RegistrationStepId.MUNICIPALITY_AREA])
        assertEquals("福井県福井市", muniState.stepSummaries[RegistrationStepId.MUNICIPALITY_SELECT])
    }

    @Test
    fun evaluateReviewGate_blocksUntilDocumentReadyAndZeroUnreviewed() {
        val noDoc = RegistrationBoardState.evaluateReviewGate(
            hasDocument = false,
            unreviewedRuleCount = 0,
            unreviewedFactCount = 0,
            unreviewedContactCount = 0,
        )
        assertFalse(noDoc.canRegister)
        assertNotNull(noDoc.blockerMessage)

        val blocked = RegistrationBoardState.evaluateReviewGate(
            hasDocument = true,
            unreviewedRuleCount = 2,
            unreviewedFactCount = 1,
            unreviewedContactCount = 0,
        )
        assertFalse(blocked.canRegister)
        assertEquals(3, blocked.unreviewedCount)
        assertNotNull(blocked.blockerMessage)

        val ready = RegistrationBoardState.evaluateReviewGate(
            hasDocument = true,
            unreviewedRuleCount = 0,
            unreviewedFactCount = 0,
            unreviewedContactCount = 0,
        )
        assertTrue(ready.canRegister)
        assertEquals(0, ready.unreviewedCount)
        assertNull(ready.blockerMessage)
    }

    @Test
    fun appearanceSettingsAndPalettes_supportIndependentThemeAndModeAxes() {
        val defaults = AppearanceSettings()
        assertEquals(AppColorTheme.WASHI_TEAL, defaults.colorTheme)
        assertEquals(AppThemeMode.SYSTEM, defaults.themeMode)

        assertEquals(AppColorTheme.WASHI_TEAL, AppColorTheme.fromIdOrDefault("unknown"))
        assertEquals(AppColorTheme.AIZOME_INDIGO, AppColorTheme.fromIdOrDefault("aizome_indigo"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromIdOrDefault("unknown"))
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromIdOrDefault("dark"))

        assertFalse(resolveDarkMode(AppThemeMode.SYSTEM, isSystemDark = false))
        assertTrue(resolveDarkMode(AppThemeMode.SYSTEM, isSystemDark = true))
        assertFalse(resolveDarkMode(AppThemeMode.LIGHT, isSystemDark = true))
        assertTrue(resolveDarkMode(AppThemeMode.DARK, isSystemDark = false))

        val lightPrimaries = AppColorTheme.entries.map {
            HomePaperPalettes.colorSchemeFor(it, darkTheme = false).primary
        }.toSet()
        assertEquals(4, lightPrimaries.size)

        AppColorTheme.entries.forEach { theme ->
            val light = HomePaperPalettes.colorSchemeFor(theme, darkTheme = false)
            val dark = HomePaperPalettes.colorSchemeFor(theme, darkTheme = true)
            assertTrue(light.background.luminance() > 0.7f)
            assertTrue(light.onBackground.luminance() < 0.2f)
            assertTrue(dark.background.luminance() < 0.12f)
            assertTrue(dark.onBackground.luminance() > 0.6f)
        }
    }
}
