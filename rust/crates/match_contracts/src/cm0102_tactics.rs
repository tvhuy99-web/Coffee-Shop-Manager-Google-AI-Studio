use serde::{Deserialize, Serialize};

use crate::team_instructions::TeamInstructionsV4;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Cm0102Mentality {
    Defensive,
    Normal,
    Attacking,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Cm0102PassingStyle {
    Short,
    Mixed,
    Direct,
    LongBall,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Cm0102Tackling {
    Easy,
    Normal,
    Hard,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum Cm0102Marking {
    None,
    Zonal,
    Man,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cm0102TeamInstructions {
    pub mentality: Cm0102Mentality,
    pub passing: Cm0102PassingStyle,
    pub tackling: Cm0102Tackling,
    pub pressing: bool,
    pub offside_trap: bool,
    pub counter_attack: bool,
    pub men_behind_ball: bool,
}

impl Default for Cm0102TeamInstructions {
    fn default() -> Self {
        Self {
            mentality: Cm0102Mentality::Normal,
            passing: Cm0102PassingStyle::Mixed,
            tackling: Cm0102Tackling::Normal,
            pressing: false,
            offside_trap: false,
            counter_attack: false,
            men_behind_ball: false,
        }
    }
}

impl Cm0102TeamInstructions {
    pub fn from_team_flags(flags: u32) -> Self {
        let passing = match flags & 15 {
            2 => Cm0102PassingStyle::Short,
            4 => Cm0102PassingStyle::Direct,
            8 => Cm0102PassingStyle::LongBall,
            _ => Cm0102PassingStyle::Mixed,
        };
        let tackling = match flags & 112 {
            32 => Cm0102Tackling::Hard,
            64 => Cm0102Tackling::Easy,
            _ => Cm0102Tackling::Normal,
        };
        let mentality = if (flags & 16384) != 0 {
            Cm0102Mentality::Attacking
        } else if (flags & 4096) != 0 {
            Cm0102Mentality::Defensive
        } else {
            Cm0102Mentality::Normal
        };
        Self {
            mentality,
            passing,
            tackling,
            pressing: (flags & 256) != 0,
            offside_trap: (flags & 1024) != 0,
            counter_attack: (flags & 2048) != 0,
            men_behind_ball: (flags & 131072) != 0,
        }
    }

    pub fn to_team_flags(&self) -> u32 {
        let mut flags: u32 = 0;
        flags |= match self.passing {
            Cm0102PassingStyle::Mixed => 1,
            Cm0102PassingStyle::Short => 2,
            Cm0102PassingStyle::Direct => 4,
            Cm0102PassingStyle::LongBall => 8,
        };
        flags |= match self.tackling {
            Cm0102Tackling::Normal => 16,
            Cm0102Tackling::Hard => 32,
            Cm0102Tackling::Easy => 64,
        };
        if self.pressing {
            flags |= 256;
        }
        if self.offside_trap {
            flags |= 1024;
        }
        if self.counter_attack {
            flags |= 2048;
        }
        flags |= match self.mentality {
            Cm0102Mentality::Defensive => 4096,
            Cm0102Mentality::Normal => 8192,
            Cm0102Mentality::Attacking => 16384,
        };
        if self.men_behind_ball {
            flags |= 131072;
        }
        flags
    }

    pub fn to_team_instructions_v4(&self) -> TeamInstructionsV4 {
        let (base_line, base_risk, base_tempo, base_time_wasting) = match self.mentality {
            Cm0102Mentality::Defensive => (34i32, 32i32, 42i32, 35i32),
            Cm0102Mentality::Normal => (52i32, 50i32, 52i32, 15i32),
            Cm0102Mentality::Attacking => (72i32, 72i32, 66i32, 5i32),
        };
        let (pass_tempo_delta, pass_width, pass_build_risk) = match self.passing {
            Cm0102PassingStyle::Short => (-8i32, 44i32, 40i32),
            Cm0102PassingStyle::Mixed => (0i32, 54i32, 52i32),
            Cm0102PassingStyle::Direct => (12i32, 60i32, 64i32),
            Cm0102PassingStyle::LongBall => (16i32, 66i32, 74i32),
        };
        let aggression = match self.tackling {
            Cm0102Tackling::Easy => 30u8,
            Cm0102Tackling::Normal => 52u8,
            Cm0102Tackling::Hard => 78u8,
        };
        let pressing_intensity = if self.pressing { 78u8 } else { 42u8 };
        let line_height = (base_line
            + if self.offside_trap { 14 } else { 0 }
            - if self.men_behind_ball { 10 } else { 0 })
            .clamp(20, 90) as u8;
        let tempo = (base_tempo
            + pass_tempo_delta
            + if self.counter_attack { 10 } else { 0 })
            .clamp(20, 95) as u8;
        let transition_risk = (base_risk + if self.counter_attack { 16 } else { 0 }).clamp(15, 95) as u8;
        let build_up_risk = ((base_risk + pass_build_risk) / 2).clamp(15, 95) as u8;
        let concentration = if self.men_behind_ball || self.mentality == Cm0102Mentality::Defensive {
            68u8
        } else {
            54u8
        };

        TeamInstructionsV4 {
            pressing_intensity,
            tempo,
            line_height,
            width: pass_width.clamp(25, 85) as u8,
            time_wasting: base_time_wasting.clamp(0, 90) as u8,
            offside_trap: self.offside_trap,
            aggression,
            transition_risk,
            build_up_risk,
            concentration,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cm0102SlotInput {
    pub slot: u8,
    pub pos_code: u16,
    #[serde(default)]
    pub ball_code: u16,
    #[serde(default)]
    pub instr_lo: u32,
    #[serde(default)]
    pub instr_hi: u32,
    #[serde(default)]
    pub marking: u8,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cm0102SlotDecoded {
    pub slot: u8,
    pub pos_code: u16,
    pub ball_code: u16,
    pub line: String,
    pub pressing: bool,
    pub free_role: bool,
    pub forward_runs: bool,
    pub marking: Cm0102Marking,
}

impl Cm0102SlotInput {
    pub fn decode(&self) -> Cm0102SlotDecoded {
        let role_bits = self.pos_code & 127;
        let line = match role_bits {
            1 => "GK",
            2 | 4 => "DEF",
            8 => "DM",
            16 => "MID",
            32 => "AM",
            64 => "FWD",
            _ => "MID",
        };
        let marking = if (self.marking & 4) != 0 {
            Cm0102Marking::Man
        } else if (self.marking & 2) != 0 {
            Cm0102Marking::Zonal
        } else {
            Cm0102Marking::None
        };
        Cm0102SlotDecoded {
            slot: self.slot,
            pos_code: self.pos_code,
            ball_code: if self.ball_code == 0 { self.pos_code } else { self.ball_code },
            line: line.to_string(),
            pressing: (self.instr_lo & 32768) != 0,
            free_role: (self.instr_lo & 2097152) != 0,
            forward_runs: (self.instr_lo & 8388608) != 0,
            marking,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Cm0102TacticInput {
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub team_flags: u32,
    #[serde(default)]
    pub instructions: Option<Cm0102TeamInstructions>,
    #[serde(default)]
    pub slots: Vec<Cm0102SlotInput>,
}

impl Cm0102TacticInput {
    pub fn resolved_instructions(&self) -> Cm0102TeamInstructions {
        self.instructions
            .clone()
            .unwrap_or_else(|| Cm0102TeamInstructions::from_team_flags(self.team_flags))
    }

    pub fn to_engine_team_instructions(&self) -> TeamInstructionsV4 {
        let base = self.resolved_instructions();
        let mut v4 = base.to_team_instructions_v4();
        if !self.slots.is_empty() {
            let decoded: Vec<Cm0102SlotDecoded> = self.slots.iter().map(|s| s.decode()).collect();
            let press_slots = decoded.iter().filter(|s| s.pressing).count() as i32;
            let fwd_slots = decoded.iter().filter(|s| s.forward_runs).count() as i32;
            let press_adj = (v4.pressing_intensity as i32 + press_slots * 2).clamp(20, 95) as u8;
            let risk_adj = (v4.transition_risk as i32 + fwd_slots * 2).clamp(15, 95) as u8;
            v4.pressing_intensity = press_adj;
            v4.transition_risk = risk_adj;
        }
        v4
    }

    pub fn formation_string(&self) -> String {
        let mut def = 0u8;
        let mut dm = 0u8;
        let mut mid = 0u8;
        let mut am = 0u8;
        let mut fwd = 0u8;
        for s in &self.slots {
            match s.pos_code & 127 {
                2 | 4 => def += 1,
                8 => dm += 1,
                16 => mid += 1,
                32 => am += 1,
                64 => fwd += 1,
                _ => {}
            }
        }
        let mut parts = Vec::new();
        if def > 0 { parts.push(def.to_string()); }
        if dm > 0 { parts.push(dm.to_string()); }
        if mid > 0 { parts.push(mid.to_string()); }
        if am > 0 { parts.push(am.to_string()); }
        if fwd > 0 { parts.push(fwd.to_string()); }
        if parts.is_empty() {
            "4-4-2".to_string()
        } else {
            parts.join("-")
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn decodes_default_442_flags_and_converts_to_v4() {
        let instr = Cm0102TeamInstructions::from_team_flags(141969);
        assert_eq!(instr.passing, Cm0102PassingStyle::Mixed);
        assert_eq!(instr.tackling, Cm0102Tackling::Normal);
        assert_eq!(instr.mentality, Cm0102Mentality::Normal);
        assert!(!instr.pressing);
        assert!(!instr.offside_trap);
        assert!(instr.counter_attack);
        assert!(instr.men_behind_ball);
        let v4 = instr.to_team_instructions_v4();
        assert!(!v4.offside_trap);
        assert_eq!(v4.pressing_intensity, 42);
        assert_eq!(v4.line_height, 42);
        assert!(v4.transition_risk >= 60);
    }

    #[test]
    fn round_trips_team_flags() {
        let custom = Cm0102TeamInstructions {
            mentality: Cm0102Mentality::Attacking,
            passing: Cm0102PassingStyle::Short,
            tackling: Cm0102Tackling::Hard,
            pressing: true,
            offside_trap: false,
            counter_attack: true,
            men_behind_ball: false,
        };
        let encoded = custom.to_team_flags();
        let decoded = Cm0102TeamInstructions::from_team_flags(encoded);
        assert_eq!(decoded, custom);
    }
}
