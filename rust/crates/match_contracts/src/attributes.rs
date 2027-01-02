use serde::{Deserialize, Serialize};

use crate::error::V4Error;
use crate::fingerprints;

pub const ATTR_MIN: u8 = 1;
pub const ATTR_MAX: u8 = 20;

/// Bit-exact non-linear S-curve lookup table for 1..=20 attributes.
/// Using a const LUT guarantees identical floating-point behavior across
/// x86_64 and aarch64-linux-android without libm `powf` drift.
const NORMALIZE_LUT: [f32; 21] = [
    0.000, // unused index 0
    0.040, // 1
    0.075, // 2
    0.110, // 3
    0.148, // 4  (lower tier)
    0.190, // 5
    0.236, // 6
    0.286, // 7
    0.340, // 8
    0.398, // 9
    0.460, // 10 (mid tier)
    0.524, // 11
    0.590, // 12
    0.656, // 13
    0.720, // 14 (strong tier)
    0.780, // 15
    0.835, // 16
    0.884, // 17 (elite tier)
    0.928, // 18
    0.966, // 19
    1.000, // 20
];

/// Convex elite-separation lookup table for high-leverage actions
/// (e.g., clinical finishing, world-class reflexes, creativity breakthroughs),
/// ensuring clear separation between 16, 17, 18, 19, and 20.
const NORMALIZE_ELITE_LUT: [f32; 21] = [
    0.000, // unused index 0
    0.025, // 1
    0.050, // 2
    0.078, // 3
    0.110, // 4
    0.146, // 5
    0.186, // 6
    0.230, // 7
    0.278, // 8
    0.330, // 9
    0.386, // 10
    0.445, // 11
    0.506, // 12
    0.570, // 13
    0.636, // 14
    0.704, // 15
    0.772, // 16
    0.836, // 17
    0.896, // 18
    0.950, // 19
    1.000, // 20
];

#[inline]
pub fn normalize_attr(raw: u8) -> f32 {
    NORMALIZE_LUT[raw.clamp(ATTR_MIN, ATTR_MAX) as usize]
}

#[inline]
pub fn normalize_attr_elite(raw: u8) -> f32 {
    NORMALIZE_ELITE_LUT[raw.clamp(ATTR_MIN, ATTR_MAX) as usize]
}

/// 13 Technical attributes (1..=20), synced 1-to-1 with database schema.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct TechnicalAttributes {
    pub finishing: u8,
    pub passing: u8,
    pub dribbling: u8,
    pub technique: u8,
    pub crossing: u8,
    pub heading: u8,
    pub long_shots: u8,
    pub tackling: u8,
    pub marking: u8,
    pub free_kicks: u8,
    pub penalties: u8,
    pub corners: u8,
    pub throw_ins: u8,
}

/// 13 Mental attributes (1..=20), synced 1-to-1 with database schema.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct MentalAttributes {
    pub creativity: u8,
    pub decisions: u8,
    pub off_the_ball: u8,
    pub positioning: u8,
    pub anticipation: u8,
    pub teamwork: u8,
    pub determination: u8,
    pub work_rate: u8,
    pub influence: u8,
    pub flair: u8,
    pub aggression: u8,
    pub bravery: u8,
    pub versatility: u8,
}

/// 8 Physical attributes (1..=20), synced 1-to-1 with database schema.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct PhysicalAttributes {
    pub pace: u8,
    pub acceleration: u8,
    pub strength: u8,
    pub stamina: u8,
    pub balance: u8,
    pub agility: u8,
    pub jumping: u8,
    pub natural_fitness: u8,
}

/// 3 Goalkeeping attributes (1..=20), synced 1-to-1 with database schema.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct GoalkeepingAttributes {
    pub reflexes: u8,
    pub handling: u8,
    pub one_on_ones: u8,
}

/// 11 Hidden & Personality attributes (1..=20), synced 1-to-1 with database schema.
/// Split logically into:
/// - 7 In-Match hidden attributes: `consistency`, `important_matches`, `pressure`,
///   `injury_proneness`, `temperament`, `sportsmanship`, `dirtiness`
/// - 4 Meta/Career attributes: `professionalism`, `ambition`, `adaptability`, `loyalty`
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct HiddenAttributes {
    pub professionalism: u8,
    pub ambition: u8,
    pub consistency: u8,
    pub important_matches: u8,
    pub adaptability: u8,
    pub loyalty: u8,
    pub pressure: u8,
    pub injury_proneness: u8,
    pub temperament: u8,
    pub sportsmanship: u8,
    pub dirtiness: u8,
}

/// Player attribute model synced 1-to-1 with the database's native 42 match attributes
/// and 8 personality attributes (left_foot/right_foot map directly to `preferred_foot`/`weak_foot`
/// on `PlayerMatchSnapshotV4`, leaving all 48 core/hidden attributes verbatim here).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub struct PlayerAttributes {
    pub technical: TechnicalAttributes,
    pub mental: MentalAttributes,
    pub physical: PhysicalAttributes,
    pub goalkeeping: GoalkeepingAttributes,
    pub hidden: HiddenAttributes,
}

impl PlayerAttributes {
    /// Creates a uniform attribute profile (useful for synthetic Attribute Impact Tests).
    pub fn uniform(value: u8) -> Result<Self, V4Error> {
        let profile = Self {
            technical: TechnicalAttributes {
                finishing: value,
                passing: value,
                dribbling: value,
                technique: value,
                crossing: value,
                heading: value,
                long_shots: value,
                tackling: value,
                marking: value,
                free_kicks: value,
                penalties: value,
                corners: value,
                throw_ins: value,
            },
            mental: MentalAttributes {
                creativity: value,
                decisions: value,
                off_the_ball: value,
                positioning: value,
                anticipation: value,
                teamwork: value,
                determination: value,
                work_rate: value,
                influence: value,
                flair: value,
                aggression: value,
                bravery: value,
                versatility: value,
            },
            physical: PhysicalAttributes {
                pace: value,
                acceleration: value,
                strength: value,
                stamina: value,
                balance: value,
                agility: value,
                jumping: value,
                natural_fitness: value,
            },
            goalkeeping: GoalkeepingAttributes {
                reflexes: value,
                handling: value,
                one_on_ones: value,
            },
            hidden: HiddenAttributes {
                professionalism: value,
                ambition: value,
                consistency: value,
                important_matches: value,
                adaptability: value,
                loyalty: value,
                pressure: value,
                injury_proneness: value,
                temperament: value,
                sportsmanship: value,
                dirtiness: value,
            },
        };
        profile.validate()?;
        Ok(profile)
    }

    /// Returns all 48 native attributes in fixed canonical order `(field_name, value)`.
    pub fn all_named(&self) -> [(&'static str, u8); 48] {
        let t = &self.technical;
        let m = &self.mental;
        let p = &self.physical;
        let g = &self.goalkeeping;
        let h = &self.hidden;
        [
            // Technical (13)
            ("finishing", t.finishing),
            ("passing", t.passing),
            ("dribbling", t.dribbling),
            ("technique", t.technique),
            ("crossing", t.crossing),
            ("heading", t.heading),
            ("long_shots", t.long_shots),
            ("tackling", t.tackling),
            ("marking", t.marking),
            ("free_kicks", t.free_kicks),
            ("penalties", t.penalties),
            ("corners", t.corners),
            ("throw_ins", t.throw_ins),
            // Mental (13)
            ("creativity", m.creativity),
            ("decisions", m.decisions),
            ("off_the_ball", m.off_the_ball),
            ("positioning", m.positioning),
            ("anticipation", m.anticipation),
            ("teamwork", m.teamwork),
            ("determination", m.determination),
            ("work_rate", m.work_rate),
            ("influence", m.influence),
            ("flair", m.flair),
            ("aggression", m.aggression),
            ("bravery", m.bravery),
            ("versatility", m.versatility),
            // Physical (8)
            ("pace", p.pace),
            ("acceleration", p.acceleration),
            ("strength", p.strength),
            ("stamina", p.stamina),
            ("balance", p.balance),
            ("agility", p.agility),
            ("jumping", p.jumping),
            ("natural_fitness", p.natural_fitness),
            // Goalkeeping (3)
            ("reflexes", g.reflexes),
            ("handling", g.handling),
            ("one_on_ones", g.one_on_ones),
            // Hidden & Personality (11)
            ("professionalism", h.professionalism),
            ("ambition", h.ambition),
            ("consistency", h.consistency),
            ("important_matches", h.important_matches),
            ("adaptability", h.adaptability),
            ("loyalty", h.loyalty),
            ("pressure", h.pressure),
            ("injury_proneness", h.injury_proneness),
            ("temperament", h.temperament),
            ("sportsmanship", h.sportsmanship),
            ("dirtiness", h.dirtiness),
        ]
    }

    /// Validates that every attribute lies in `1..=20`.
    pub fn validate(&self) -> Result<(), V4Error> {
        for (field, value) in self.all_named() {
            if !(ATTR_MIN..=ATTR_MAX).contains(&value) {
                return Err(V4Error::InvalidAttribute { field, value });
            }
        }
        Ok(())
    }

    /// Deterministic FNV-1a fingerprint over all attributes.
    pub fn fingerprint(&self) -> u64 {
        let mut h = fingerprints::start();
        for (_, value) in self.all_named() {
            h = fingerprints::mix_i32(h, value as i32);
        }
        h
    }

    // ------------------------------------------------------------------------
    // Direct in-engine situational evaluations computed from native attributes
    // ------------------------------------------------------------------------

    /// Ball control on first contact (`technique` + `balance`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_first_touch(&self) -> f32 {
        (normalize_attr(self.technical.technique) * 0.70
            + normalize_attr(self.physical.balance) * 0.30)
            .clamp(0.0, 1.0)
    }

    /// Raw 1..=20 equivalent of ball control on first contact (`technique` + `balance`).
    #[inline]
    pub fn effective_first_touch_raw(&self) -> u8 {
        let sum = (self.technical.technique as u16) * 7 + (self.physical.balance as u16) * 3 + 5;
        (sum / 10).clamp(ATTR_MIN as u16, ATTR_MAX as u16) as u8
    }

    /// Calmness under pressure (`decisions` + `pressure`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_composure(&self) -> f32 {
        (normalize_attr(self.mental.decisions) * 0.60
            + normalize_attr(self.hidden.pressure) * 0.40)
            .clamp(0.0, 1.0)
    }

    /// Raw 1..=20 calmness under pressure (`decisions` + `pressure`).
    #[inline]
    pub fn effective_composure_raw(&self) -> u8 {
        let sum = (self.mental.decisions as u16) * 6 + (self.hidden.pressure as u16) * 4 + 5;
        (sum / 10).clamp(ATTR_MIN as u16, ATTR_MAX as u16) as u8
    }

    /// Match focus (`decisions` + `consistency`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_concentration(&self) -> f32 {
        (normalize_attr(self.mental.decisions) * 0.50
            + normalize_attr(self.hidden.consistency) * 0.50)
            .clamp(0.0, 1.0)
    }

    /// GK box command (`positioning` + `influence`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_command_of_area(&self) -> f32 {
        (normalize_attr(self.mental.positioning) * 0.60
            + normalize_attr(self.mental.influence) * 0.40)
            .clamp(0.0, 1.0)
    }

    /// GK aerial reach (`jumping` + `handling`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_aerial_reach(&self) -> f32 {
        (normalize_attr(self.physical.jumping) * 0.60
            + normalize_attr(self.goalkeeping.handling) * 0.40)
            .clamp(0.0, 1.0)
    }

    /// GK long distribution (`passing` + `strength`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_gk_kicking(&self) -> f32 {
        (normalize_attr(self.technical.passing) * 0.60
            + normalize_attr(self.physical.strength) * 0.40)
            .clamp(0.0, 1.0)
    }

    /// GK short distribution (`handling` + `passing`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_gk_throwing(&self) -> f32 {
        (normalize_attr(self.goalkeeping.handling) * 0.50
            + normalize_attr(self.technical.passing) * 0.50)
            .clamp(0.0, 1.0)
    }

    /// GK sweeping/rushing out (`anticipation` + `bravery`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_rushing_out(&self) -> f32 {
        (normalize_attr(self.mental.anticipation) * 0.50
            + normalize_attr(self.mental.bravery) * 0.50)
            .clamp(0.0, 1.0)
    }

    /// GK punching tendency under aerial pressure (`bravery` + `jumping`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_punching(&self) -> f32 {
        (normalize_attr(self.mental.bravery) * 0.60
            + normalize_attr(self.physical.jumping) * 0.40)
            .clamp(0.0, 1.0)
    }

    /// Foul-prone aggression (`aggression` + `dirtiness`) in `0.0..=1.0`.
    #[inline]
    pub fn effective_foul_aggression(&self) -> f32 {
        (normalize_attr(self.mental.aggression) * 0.70
            + normalize_attr(self.hidden.dirtiness) * 0.30)
            .clamp(0.0, 1.0)
    }

    /// Out-of-position familiarity recovery bonus from `versatility` (`0.0..=0.15`).
    #[inline]
    pub fn effective_versatility_bonus(&self) -> f32 {
        (normalize_attr(self.mental.versatility) * 0.15).clamp(0.0, 0.15)
    }

    /// Throw-in range/threat multiplier from `throw_ins` (`0.80..=1.25`).
    #[inline]
    pub fn effective_throw_in_range(&self) -> f32 {
        (0.80 + normalize_attr(self.technical.throw_ins) * 0.45).clamp(0.80, 1.25)
    }

    /// Composite attacking quality on 0.0..=1.0 using non-linear normalization.
    pub fn attacking_composite(&self) -> f32 {
        (normalize_attr_elite(self.technical.finishing) * 0.25
            + normalize_attr(self.technical.passing) * 0.15
            + normalize_attr(self.technical.dribbling) * 0.15
            + self.effective_first_touch() * 0.15
            + normalize_attr(self.mental.off_the_ball) * 0.15
            + self.effective_composure() * 0.15)
            .clamp(0.0, 1.0)
    }

    /// Composite defensive quality on 0.0..=1.0 using non-linear normalization.
    pub fn defensive_composite(&self) -> f32 {
        (normalize_attr(self.technical.tackling) * 0.22
            + normalize_attr(self.technical.marking) * 0.20
            + normalize_attr(self.mental.positioning) * 0.22
            + normalize_attr(self.mental.anticipation) * 0.18
            + self.effective_concentration() * 0.10
            + normalize_attr(self.physical.strength) * 0.08)
            .clamp(0.0, 1.0)
    }

    /// Composite goalkeeping quality on 0.0..=1.0 using native GK & supporting attributes.
    pub fn goalkeeping_composite(&self) -> f32 {
        let g = &self.goalkeeping;
        (normalize_attr_elite(g.reflexes) * 0.25
            + normalize_attr(g.handling) * 0.18
            + normalize_attr(g.one_on_ones) * 0.15
            + self.effective_command_of_area() * 0.12
            + self.effective_aerial_reach() * 0.10
            + self.effective_rushing_out() * 0.08
            + self.effective_gk_kicking() * 0.06
            + self.effective_gk_throwing() * 0.06)
            .clamp(0.0, 1.0)
    }

    /// Meta/career readiness hook (professionalism + adaptability) in 0.0..=1.0.
    pub fn career_readiness_hook(&self) -> f32 {
        (normalize_attr(self.hidden.professionalism) * 0.55
            + normalize_attr(self.hidden.adaptability) * 0.45)
            .clamp(0.0, 1.0)
    }
}
