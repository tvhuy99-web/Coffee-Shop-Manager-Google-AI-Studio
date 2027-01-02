package com.fma11y.football.model

import com.fma11y.football.ai.AiMatchDirectives
import com.fma11y.football.data.ActiveLoanRow
import com.fma11y.football.data.ClubAiStateRow
import com.fma11y.football.data.CupEngine
import com.fma11y.football.data.TransferAiEngine
import com.fma11y.football.engine.MatchInputBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4AiIntelligenceTest {

    private fun sampleDirectives(flexibility: Int, attackingBias: Int = 55, youthTrust: Int = 60): AiMatchDirectives =
        AiMatchDirectives(
            clubId = 10,
            formation = "442_default",
            secondaryFormation = "433_default",
            importanceCode = "STANDARD",
            attackingBias = attackingBias,
            possessionVsDirect = 52,
            pressingIntensity = 58,
            tacticalFlexibility = flexibility,
            youthTrust = youthTrust,
            subFitnessThreshold = 64,
            youthSubMinute = 72,
            chaseGoalMinute = 62,
            protectLeadMinute = 78
        )

    private fun samplePreset(): CmTacticPreset {
        val posCodes = listOf(1, 2, 2, 2, 2, 16, 16, 16, 16, 64, 64)
        val slots = posCodes.mapIndexed { idx, code ->
            CmSlotSpec(slot = idx, posCode = code, ballCode = code, instrLo = 0L, instrHi = 0L, marking = 0)
        }
        return CmTacticPreset(
            name = "442_test",
            displayNameVi = "4-4-2",
            teamFlags = 0L,
            instructions = CmTeamInstructions(),
            slots = slots
        )
    }

    private fun mkPlayer(
        id: Int,
        pos: String,
        ca: Int,
        pa: Int = ca,
        birthYear: Int = 1998
    ): PlayerSummary = PlayerSummary(
        id = id,
        displayName = "Player $id",
        birthYear = birthYear,
        nationId = 1,
        clubId = 10,
        squadNumber = id,
        ca = ca,
        pa = pa,
        wage = 5000,
        value = 1_000_000,
        positionLabelVi = pos
    )

    @Test
    fun clubAiStateRowHoldsFormationAndFamiliarity() {
        val row = ClubAiStateRow(
            clubId = 42,
            managerId = 9001,
            primaryFormation = "433_attack",
            tacticalFamiliarity = 42,
            lastUpdatedEpoch = 20500
        )
        assertEquals(42, row.clubId)
        assertEquals(9001, row.managerId)
        assertEquals("433_attack", row.primaryFormation)
        assertEquals(42, row.tacticalFamiliarity)
    }

    @Test
    fun squadPlannerBlocksPositionHoardingAndFlagsExpiringAgingStarters() {
        // Anti-hoarding cap: 8 players for a target of 6 -> urgency must be 0
        val hoardedUrgency = TransferAiEngine.computePositionGapUrgency(
            currentCount = 8,
            targetCount = 6,
            avgBucketCa = 100.0,
            avgFirstCa = 130.0,
            agingCount = 2,
            expiringStartersCount = 2,
            youthReady = false,
            youthTrust = 50
        )
        assertEquals(0, hoardedUrgency)

        // 2-year planner: full headcount (6/6), same CA, but 2 expiring + 2 aging starters -> high urgency
        val futureGapUrgency = TransferAiEngine.computePositionGapUrgency(
            currentCount = 6,
            targetCount = 6,
            avgBucketCa = 125.0,
            avgFirstCa = 125.0,
            agingCount = 2,
            expiringStartersCount = 2,
            youthReady = false,
            youthTrust = 50
        )
        assertTrue("Expected >= 40 urgency for 2 aging + 2 expiring starters, got $futureGapUrgency", futureGapUrgency >= 40)

        // Youth successor dampens urgency
        val withYouthUrgency = TransferAiEngine.computePositionGapUrgency(
            currentCount = 6,
            targetCount = 6,
            avgBucketCa = 125.0,
            avgFirstCa = 125.0,
            agingCount = 2,
            expiringStartersCount = 2,
            youthReady = true,
            youthTrust = 78
        )
        assertTrue(withYouthUrgency < futureGapUrgency)
    }

    @Test
    fun preMatchCounterTacticsAdaptsOnlyWhenFlexible() {
        val base = CmTeamInstructions(
            mentality = CmMentality.NORMAL,
            passing = CmPassingStyle.SHORT,
            pressing = false,
            counterAttack = false,
            menBehindBall = false
        )
        val highPressOpp = CmTeamInstructions(
            mentality = CmMentality.ATTACKING,
            pressing = true
        )
        val flexibleAdapted = MatchInputBuilder.applyPreMatchCounterTactics(
            base = base,
            opponent = highPressOpp,
            directives = sampleDirectives(flexibility = 72, attackingBias = 55)
        )
        assertTrue(flexibleAdapted.counterAttack)
        assertEquals(CmPassingStyle.DIRECT, flexibleAdapted.passing)

        val rigidAdapted = MatchInputBuilder.applyPreMatchCounterTactics(
            base = base,
            opponent = highPressOpp,
            directives = sampleDirectives(flexibility = 40, attackingBias = 55)
        )
        assertEquals(base, rigidAdapted)

        val lowBlockOpp = CmTeamInstructions(
            mentality = CmMentality.DEFENSIVE,
            menBehindBall = true
        )
        val vsBus = MatchInputBuilder.applyPreMatchCounterTactics(
            base = base,
            opponent = lowBlockOpp,
            directives = sampleDirectives(flexibility = 70, attackingBias = 62)
        )
        assertEquals(CmMentality.ATTACKING, vsBus.mentality)
        assertTrue(vsBus.pressing)
        assertFalse(vsBus.menBehindBall)
    }

    @Test
    fun smartAiLineupFiltersInjuredPenalizesFatigueAndRotatesWonderkids() {
        val preset = samplePreset()
        val squad = listOf(
            mkPlayer(1, "TM", 130),
            mkPlayer(2, "HV", 132),
            mkPlayer(3, "HV", 130),
            mkPlayer(4, "HV", 128),
            mkPlayer(5, "HV", 126),
            mkPlayer(6, "TV", 134),
            mkPlayer(7, "TV", 131),
            mkPlayer(8, "TV", 129),
            mkPlayer(9, "TV", 127),
            // Striker 10 is injured despite highest CA
            mkPlayer(10, "TĐ", 150),
            // Striker 11 is exhausted (high CA 138, low condition 54, high fatigue 78)
            mkPlayer(11, "TĐ", 138),
            // Striker 12 is fresh starter (CA 128)
            mkPlayer(12, "TĐ", 128),
            // Striker 13 is a 19yo wonderkid (CA 121, PA 168) -> should get youthTrust boost over exhausted vet
            mkPlayer(13, "TĐ", 121, pa = 168, birthYear = 2007)
        )
        val medicalMap = mapOf(
            10 to PlayerMedicalState(personId = 10, condition = 60, sharpness = 70, fatigue = 20, injuryDaysLeft = 14),
            11 to PlayerMedicalState(personId = 11, condition = 54, sharpness = 80, fatigue = 78, injuryDaysLeft = 0),
            12 to PlayerMedicalState(personId = 12, condition = 95, sharpness = 85, fatigue = 12, injuryDaysLeft = 0),
            13 to PlayerMedicalState(personId = 13, condition = 96, sharpness = 82, fatigue = 8, injuryDaysLeft = 0)
        )

        val (starters, _) = MatchInputBuilder.pickSmartAiLineup(
            preset = preset,
            squad = squad,
            medicalMap = medicalMap,
            currentYear = 2026,
            knockoutRules = false,
            youthTrust = 88,
            maxSubs = 7
        )

        assertFalse("Injured striker 10 must be excluded when >= 11 healthy players exist", 10 in starters)
        assertTrue("Fresh striker 12 should start", 12 in starters)
        assertTrue("Wonderkid 13 should start ahead of exhausted striker 11", 13 in starters)
        assertFalse("Exhausted striker 11 should be rested on bench", 11 in starters)
    }

    @Test
    fun confedMappingCoversAllWorldRegionsAccurately() {
        assertEquals("CAF", CupEngine.confedForNationRegion("North Africa"))
        assertEquals("CAF", CupEngine.confedForNationRegion("South Africa"))
        assertEquals("CAF", CupEngine.confedForNationRegion("Châu Phi"))
        assertEquals("CONMEBOL", CupEngine.confedForNationRegion("Brazil"))
        assertEquals("CONMEBOL", CupEngine.confedForNationRegion("Nam Mỹ"))
        assertEquals("AFC", CupEngine.confedForNationRegion("Japan"))
        assertEquals("AFC", CupEngine.confedForNationRegion("Trung Đông"))
        assertEquals("AFC", CupEngine.confedForNationRegion("Đông Nam Á"))
        assertEquals("CONCACAF", CupEngine.confedForNationRegion("Caribe"))
        assertEquals("OFC", CupEngine.confedForNationRegion("Châu Đại Dương"))
        assertEquals("UEFA", CupEngine.confedForNationRegion("Britain"))
        assertEquals("UEFA", CupEngine.confedForNationRegion("Balkan"))
        assertEquals("UEFA", CupEngine.confedForNationRegion("Đông Âu"))
    }

    @Test
    fun activeLoanRowStoresParentAndLoanClub() {
        val loan = ActiveLoanRow(
            personId = 1234,
            parentClubId = 10,
            loanClubId = 25,
            loanWagePct = 70,
            endYear = 2027,
            endMonth = 6
        )
        assertEquals(10, loan.parentClubId)
        assertEquals(25, loan.loanClubId)
        assertEquals(2027, loan.endYear)
    }
}
