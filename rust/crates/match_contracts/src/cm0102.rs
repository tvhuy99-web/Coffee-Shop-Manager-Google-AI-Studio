use serde::{Deserialize, Serialize};

use crate::attributes::{
    GoalkeepingAttributes, HiddenAttributes, MentalAttributes, PhysicalAttributes,
    PlayerAttributes54, TechnicalAttributes, ATTR_MAX, ATTR_MIN,
};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cm0102PlayerAttributes {
    pub acceleration: u8,
    pub aggression: u8,
    pub agility: u8,
    pub anticipation: u8,
    pub balance: u8,
    pub bravery: u8,
    pub consistency: u8,
    pub corners: u8,
    pub crossing: u8,
    pub decisions: u8,
    pub dirtiness: u8,
    pub dribbling: u8,
    pub finishing: u8,
    pub flair: u8,
    pub free_kicks: u8,
    pub handling: u8,
    pub heading: u8,
    pub important_matches: u8,
    pub injury_proneness: u8,
    pub jumping: u8,
    pub influence: u8,
    pub left_foot: u8,
    pub long_shots: u8,
    pub marking: u8,
    pub off_the_ball: u8,
    pub natural_fitness: u8,
    pub one_on_ones: u8,
    pub pace: u8,
    pub passing: u8,
    pub penalties: u8,
    pub positioning: u8,
    pub reflexes: u8,
    pub right_foot: u8,
    pub stamina: u8,
    pub strength: u8,
    pub tackling: u8,
    pub teamwork: u8,
    pub technique: u8,
    pub throw_ins: u8,
    pub versatility: u8,
    pub creativity: u8,
    pub work_rate: u8,
    pub adaptability: u8,
    pub ambition: u8,
    pub determination: u8,
    pub loyalty: u8,
    pub pressure: u8,
    pub professionalism: u8,
    pub sportsmanship: u8,
    pub temperament: u8,
}

fn clamp_attr(v: u8) -> u8 {
    if v == 0 {
        10
    } else {
        v.clamp(ATTR_MIN, ATTR_MAX)
    }
}

fn blend2(a: u8, wa: u16, b: u8, wb: u16) -> u8 {
    let total = wa + wb;
    let sum = (a as u16) * wa + (b as u16) * wb + total / 2;
    (sum / total).clamp(ATTR_MIN as u16, ATTR_MAX as u16) as u8
}

impl Cm0102PlayerAttributes {
    pub fn from_raw_blobs(attr42: &[u8], pers8: &[u8]) -> Self {
        let a = |idx: usize| clamp_attr(attr42.get(idx).copied().unwrap_or(10));
        let p = |idx: usize| clamp_attr(pers8.get(idx).copied().unwrap_or(10));
        Self {
            acceleration: a(0),
            aggression: a(1),
            agility: a(2),
            anticipation: a(3),
            balance: a(4),
            bravery: a(5),
            consistency: a(6),
            corners: a(7),
            crossing: a(8),
            decisions: a(9),
            dirtiness: a(10),
            dribbling: a(11),
            finishing: a(12),
            flair: a(13),
            free_kicks: a(14),
            handling: a(15),
            heading: a(16),
            important_matches: a(17),
            injury_proneness: a(18),
            jumping: a(19),
            influence: a(20),
            left_foot: a(21),
            long_shots: a(22),
            marking: a(23),
            off_the_ball: a(24),
            natural_fitness: a(25),
            one_on_ones: a(26),
            pace: a(27),
            passing: a(28),
            penalties: a(29),
            positioning: a(30),
            reflexes: a(31),
            right_foot: a(32),
            stamina: a(33),
            strength: a(34),
            tackling: a(35),
            teamwork: a(36),
            technique: a(37),
            throw_ins: a(38),
            versatility: a(39),
            creativity: a(40),
            work_rate: a(41),
            adaptability: p(0),
            ambition: p(1),
            determination: p(2),
            loyalty: p(3),
            pressure: p(4),
            professionalism: p(5),
            sportsmanship: p(6),
            temperament: p(7),
        }
    }

    pub fn to_engine_attributes(&self) -> PlayerAttributes54 {
        let first_touch = blend2(clamp_attr(self.technique), 7, clamp_attr(self.balance), 3);
        let composure = blend2(clamp_attr(self.decisions), 6, clamp_attr(self.pressure), 4);
        let concentration = blend2(clamp_attr(self.decisions), 5, clamp_attr(self.consistency), 5);

        let command_of_area = blend2(clamp_attr(self.positioning), 6, clamp_attr(self.influence), 4);
        let aerial_reach = blend2(clamp_attr(self.jumping), 6, clamp_attr(self.handling), 4);
        let kicking = blend2(clamp_attr(self.passing), 6, clamp_attr(self.strength), 4);
        let throwing = blend2(clamp_attr(self.handling), 5, clamp_attr(self.passing), 5);
        let rushing_out = blend2(clamp_attr(self.anticipation), 5, clamp_attr(self.bravery), 5);
        let punching = blend2(clamp_attr(self.bravery), 6, clamp_attr(self.jumping), 4);

        let aggression_with_dirtiness =
            blend2(clamp_attr(self.aggression), 7, clamp_attr(self.dirtiness), 3);

        PlayerAttributes54 {
            technical: TechnicalAttributes {
                finishing: clamp_attr(self.finishing),
                passing: clamp_attr(self.passing),
                dribbling: clamp_attr(self.dribbling),
                technique: clamp_attr(self.technique),
                first_touch,
                crossing: clamp_attr(self.crossing),
                heading: clamp_attr(self.heading),
                long_shots: clamp_attr(self.long_shots),
                tackling: clamp_attr(self.tackling),
                marking: clamp_attr(self.marking),
                free_kicks: clamp_attr(self.free_kicks),
                penalties: clamp_attr(self.penalties),
                corners: clamp_attr(self.corners),
            },
            mental: MentalAttributes {
                vision: clamp_attr(self.creativity),
                decisions: clamp_attr(self.decisions),
                composure,
                concentration,
                off_the_ball: clamp_attr(self.off_the_ball),
                positioning: clamp_attr(self.positioning),
                anticipation: clamp_attr(self.anticipation),
                teamwork: clamp_attr(self.teamwork),
                determination: clamp_attr(self.determination),
                work_rate: clamp_attr(self.work_rate),
                leadership: clamp_attr(self.influence),
                flair: clamp_attr(self.flair),
                aggression: aggression_with_dirtiness,
                bravery: clamp_attr(self.bravery),
            },
            physical: PhysicalAttributes {
                pace: clamp_attr(self.pace),
                acceleration: clamp_attr(self.acceleration),
                strength: clamp_attr(self.strength),
                stamina: clamp_attr(self.stamina),
                balance: clamp_attr(self.balance),
                agility: clamp_attr(self.agility),
                jumping_reach: clamp_attr(self.jumping),
                natural_fitness: clamp_attr(self.natural_fitness),
            },
            goalkeeping: GoalkeepingAttributes {
                reflexes: clamp_attr(self.reflexes),
                handling: clamp_attr(self.handling),
                one_on_ones: clamp_attr(self.one_on_ones),
                command_of_area,
                aerial_reach,
                kicking,
                throwing,
                rushing_out,
                punching,
            },
            hidden: HiddenAttributes {
                professionalism: clamp_attr(self.professionalism),
                ambition: clamp_attr(self.ambition),
                consistency: clamp_attr(self.consistency),
                big_matches: clamp_attr(self.important_matches),
                adaptability: clamp_attr(self.adaptability),
                loyalty: clamp_attr(self.loyalty),
                pressure: clamp_attr(self.pressure),
                injury_proneness: clamp_attr(self.injury_proneness),
                temperament: clamp_attr(self.temperament),
                sportsmanship: clamp_attr(self.sportsmanship),
            },
        }
    }

    pub fn preferred_foot_label(&self) -> &'static str {
        let l = clamp_attr(self.left_foot);
        let r = clamp_attr(self.right_foot);
        if l >= 16 && r >= 16 {
            "BOTH"
        } else if l > r {
            "LEFT"
        } else {
            "RIGHT"
        }
    }

    pub fn weak_foot_rating(&self) -> u8 {
        let l = clamp_attr(self.left_foot);
        let r = clamp_attr(self.right_foot);
        l.min(r)
    }

    pub fn dirtiness_foul_multiplier(&self) -> f32 {
        0.75 + (clamp_attr(self.dirtiness) as f32 / 20.0) * 0.65
    }

    pub fn versatility_familiarity_bonus(&self) -> f32 {
        (clamp_attr(self.versatility) as f32 / 20.0) * 0.15
    }

    pub fn throw_in_range_multiplier(&self) -> f32 {
        0.80 + (clamp_attr(self.throw_ins) as f32 / 20.0) * 0.45
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn converts_cm0102_blobs_into_valid_engine_attributes() {
        let attr42 = [15u8; 42];
        let pers8 = [14u8; 8];
        let cm = Cm0102PlayerAttributes::from_raw_blobs(&attr42, &pers8);
        let eng = cm.to_engine_attributes();
        assert!(eng.validate().is_ok());
        assert_eq!(eng.technical.finishing, 15);
        assert_eq!(eng.mental.vision, 15);
        assert_eq!(eng.hidden.professionalism, 14);
    }

    #[test]
    fn derives_foot_and_native_cm0102_modifiers() {
        let mut attr42 = [12u8; 42];
        attr42[10] = 19;
        attr42[21] = 18;
        attr42[32] = 9;
        attr42[39] = 18;
        let cm = Cm0102PlayerAttributes::from_raw_blobs(&attr42, &[12u8; 8]);
        assert_eq!(cm.preferred_foot_label(), "LEFT");
        assert_eq!(cm.weak_foot_rating(), 9);
        assert!(cm.dirtiness_foul_multiplier() > 1.3);
        assert!(cm.versatility_familiarity_bonus() > 0.12);
    }
}
