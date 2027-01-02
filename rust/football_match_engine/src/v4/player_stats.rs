use serde::{Deserialize, Serialize};

use crate::v4::events::{EventMetadataV4, EventTypeV4};
use crate::v4::spatial::{is_in_attacking_penalty_box, TeamSideV4, Vec3};
use crate::v4::state::{MatchStateV4, PlayerRuntimeStateV4};

/// High-level tactical position bucket used for Football Manager-style
/// match rating weights and 100-match role-profile calibration.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, PartialOrd, Ord, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum PositionGroupV4 {
    Gk,
    Cb,
    Fb,
    Dm,
    Cm,
    Winger,
    Striker,
}

impl PositionGroupV4 {
    pub fn as_str(self) -> &'static str {
        match self {
            PositionGroupV4::Gk => "GK",
            PositionGroupV4::Cb => "CB",
            PositionGroupV4::Fb => "FB",
            PositionGroupV4::Dm => "DM",
            PositionGroupV4::Cm => "CM",
            PositionGroupV4::Winger => "WINGER",
            PositionGroupV4::Striker => "STRIKER",
        }
    }

    pub fn from_slot_id(slot_id: &str, is_goalkeeper: bool) -> Self {
        if is_goalkeeper {
            return PositionGroupV4::Gk;
        }
        let s = slot_id.to_ascii_uppercase();
        if s == "GK" {
            PositionGroupV4::Gk
        } else if s.contains("CB") || s == "DC" || s == "SW" {
            PositionGroupV4::Cb
        } else if s.contains("LB") || s.contains("RB") || s.contains("WB") || s == "DL" || s == "DR" {
            PositionGroupV4::Fb
        } else if s.contains("DM") || s == "CDM" || s == "ANC" {
            PositionGroupV4::Dm
        } else if s.contains("CM") || s == "MC" || s == "AM" || s == "CAM" || s == "AMC" {
            PositionGroupV4::Cm
        } else if s.contains("LW")
            || s.contains("RW")
            || s.contains("LM")
            || s.contains("RM")
            || s == "ML"
            || s == "MR"
            || s == "AML"
            || s == "AMR"
        {
            PositionGroupV4::Winger
        } else {
            PositionGroupV4::Striker
        }
    }
}

/// Comprehensive FM-grade per-player match statistics tracked live in the DES engine.
#[derive(Debug, Clone, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PlayerDetailedStatsV4 {
    // --- Movement & Participation ---
    pub seconds_played: f32,
    pub minutes_played: u16,
    pub high_intensity_distance_m: f32,
    pub sprint_distance_m: f32,
    pub sprints: u16,

    // --- Ball Involvement & Distribution ---
    pub touches: u16,
    pub touches_in_box: u16,
    pub passes_attempted: u16,
    pub passes_completed: u16,
    pub short_passes_completed: u16,
    pub long_passes_attempted: u16,
    pub long_passes_completed: u16,
    pub through_balls_attempted: u16,
    pub through_balls_completed: u16,
    pub progressive_passes: u16,
    pub key_passes: u16,
    pub crosses_attempted: u16,
    pub crosses_completed: u16,
    pub wall_passes: u16,

    // --- Attacking & Ball Carrying ---
    pub shots: u16,
    pub shots_on_target: u16,
    pub shots_off_target: u16,
    pub shots_blocked: u16,
    pub xg: f32,
    pub dribbles_attempted: u16,
    pub dribbles_completed: u16,
    pub carries: u16,
    pub offsides: u16,
    pub fouls_won: u16,

    // --- Defending & Duels ---
    pub tackles_attempted: u16,
    pub tackles_won: u16,
    pub dribbled_past: u16,
    pub interceptions: u16,
    pub clearances: u16,
    pub blocks: u16,
    pub aerial_duels_won: u16,
    pub aerial_duels_lost: u16,
    pub second_balls_won: u16,
    pub fouls_committed: u16,
    pub turnovers: u16,

    // --- Goalkeeping ---
    pub saves: u16,
    pub goals_conceded: u16,
    pub gk_claims: u16,
    pub gk_punches: u16,
    pub gk_distributions: u16,
    #[serde(default)]
    pub last_key_pass_id: u32,
}

impl PlayerDetailedStatsV4 {
    pub fn finalize_rounding(&mut self) {
        self.minutes_played = (self.seconds_played / 60.0).round().max(0.0) as u16;
        self.seconds_played = self.seconds_played.round();
        self.high_intensity_distance_m = self.high_intensity_distance_m.round();
        self.sprint_distance_m = self.sprint_distance_m.round();
        self.xg = (self.xg * 1000.0).round() / 1000.0;
    }
}

fn find_player_idx(state: &MatchStateV4, player_id: Option<&str>) -> Option<usize> {
    let id = player_id?;
    state.players.iter().position(|p| p.player_id == id)
}

fn record_touch(state: &mut MatchStateV4, idx: usize, ball_pos: Vec3) {
    let now_ms = state.des_clock.sim_time_ms;
    let side = state.players[idx].side;
    state.players[idx].last_touch_sim_ms = now_ms;
    state.players[idx].stats.touches = state.players[idx].stats.touches.saturating_add(1);
    if is_in_attacking_penalty_box(side, ball_pos.xy()) {
        state.players[idx].stats.touches_in_box =
            state.players[idx].stats.touches_in_box.saturating_add(1);
    }
}

fn record_touch_dedup(state: &mut MatchStateV4, idx: usize, ball_pos: Vec3) {
    let now_ms = state.des_clock.sim_time_ms;
    if now_ms.saturating_sub(state.players[idx].last_touch_sim_ms) <= 50 {
        return;
    }
    record_touch(state, idx, ball_pos);
}

/// Credits a Key Pass strictly from the read-only `LastPassReceiptV4` without ever
/// mutating AI tactical memory (`last_passer_idx` / `last_receipt`).
fn maybe_credit_key_pass(state: &mut MatchStateV4, att_side: TeamSideV4, shooter_idx: usize) {
    let now_ms = state.des_clock.sim_time_ms;
    let receipt = state.team_state(att_side).last_receipt.clone();
    if let Some(rec) = receipt {
        if rec.passer_idx != shooter_idx
            && rec.receiver_idx == shooter_idx
            && rec.passer_idx < state.players.len()
            && state.players[rec.passer_idx].side == att_side
            && now_ms.saturating_sub(rec.received_at_ms) <= 6_500
            && state.players[rec.passer_idx].stats.last_key_pass_id != rec.pass_id
        {
            state.players[rec.passer_idx].stats.key_passes =
                state.players[rec.passer_idx].stats.key_passes.saturating_add(1);
            state.players[rec.passer_idx].stats.last_key_pass_id = rec.pass_id;
        }
    }
}

/// Authoritative per-player event stat observer called from `MatchSessionV4::emit`
/// for every non-shootout match event (works identically in `FullEvent` and `FastBatch`).
pub fn observe_player_stats(
    state: &mut MatchStateV4,
    kind: EventTypeV4,
    side: Option<TeamSideV4>,
    actor: Option<&str>,
    target: Option<&str>,
    ball_pos: Vec3,
    meta: &EventMetadataV4,
) {
    let actor_idx = find_player_idx(state, actor);
    let target_idx = find_player_idx(state, target);

    match kind {
        EventTypeV4::PassCompleted | EventTypeV4::ThroughBall => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.passes_attempted = s.passes_attempted.saturating_add(1);
                s.passes_completed = s.passes_completed.saturating_add(1);
                let pt = meta.pass_type.as_deref().unwrap_or("SHORT");
                if kind == EventTypeV4::ThroughBall || pt == "THROUGH" {
                    s.through_balls_attempted = s.through_balls_attempted.saturating_add(1);
                    s.through_balls_completed = s.through_balls_completed.saturating_add(1);
                } else if pt == "LONG" {
                    s.long_passes_attempted = s.long_passes_attempted.saturating_add(1);
                    s.long_passes_completed = s.long_passes_completed.saturating_add(1);
                } else if pt == "CROSS" {
                    s.crosses_attempted = s.crosses_attempted.saturating_add(1);
                    s.crosses_completed = s.crosses_completed.saturating_add(1);
                } else {
                    s.short_passes_completed = s.short_passes_completed.saturating_add(1);
                }
                if meta.progress_gain.unwrap_or(0) >= 10 {
                    s.progressive_passes = s.progressive_passes.saturating_add(1);
                }
                if meta.extra.get("wallPass").map(String::as_str) == Some("true") {
                    s.wall_passes = s.wall_passes.saturating_add(1);
                }
            }
            if let Some(t) = target_idx {
                record_touch(state, t, ball_pos);
            }
        }
        EventTypeV4::Cross => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.passes_attempted = s.passes_attempted.saturating_add(1);
                s.passes_completed = s.passes_completed.saturating_add(1);
                s.crosses_attempted = s.crosses_attempted.saturating_add(1);
                s.crosses_completed = s.crosses_completed.saturating_add(1);
                if meta.progress_gain.unwrap_or(0) >= 10 {
                    s.progressive_passes = s.progressive_passes.saturating_add(1);
                }
            }
            if let Some(t) = target_idx {
                record_touch(state, t, ball_pos);
            }
        }
        EventTypeV4::PassFailed => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.passes_attempted = s.passes_attempted.saturating_add(1);
                s.turnovers = s.turnovers.saturating_add(1);
                match meta.pass_type.as_deref() {
                    Some("LONG") => {
                        s.long_passes_attempted = s.long_passes_attempted.saturating_add(1);
                    }
                    Some("THROUGH") => {
                        s.through_balls_attempted = s.through_balls_attempted.saturating_add(1);
                    }
                    Some("CROSS") => {
                        s.crosses_attempted = s.crosses_attempted.saturating_add(1);
                    }
                    _ => {}
                }
            }
        }
        EventTypeV4::Carry => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.carries = state.players[i].stats.carries.saturating_add(1);
            }
        }
        EventTypeV4::FirstTouch => {
            if let Some(i) = actor_idx {
                record_touch_dedup(state, i, ball_pos);
                if meta.outcome.as_deref() == Some("MISCONTROL")
                    || meta.cause.as_deref() == Some("FIRST_TOUCH_ERROR")
                {
                    state.players[i].stats.turnovers =
                        state.players[i].stats.turnovers.saturating_add(1);
                }
            }
        }
        EventTypeV4::DribbleWon => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.dribbles_attempted = s.dribbles_attempted.saturating_add(1);
                s.dribbles_completed = s.dribbles_completed.saturating_add(1);
            }
            if let Some(d) = target_idx {
                let ds = &mut state.players[d].stats;
                ds.tackles_attempted = ds.tackles_attempted.saturating_add(1);
                ds.dribbled_past = ds.dribbled_past.saturating_add(1);
            }
        }
        EventTypeV4::DribbleLost => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.dribbles_attempted = s.dribbles_attempted.saturating_add(1);
                s.turnovers = s.turnovers.saturating_add(1);
            }
        }
        EventTypeV4::TackleWon => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.tackles_attempted = s.tackles_attempted.saturating_add(1);
                s.tackles_won = s.tackles_won.saturating_add(1);
            }
        }
        EventTypeV4::Interception => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.interceptions =
                    state.players[i].stats.interceptions.saturating_add(1);
            }
        }
        EventTypeV4::Clearance => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.clearances =
                    state.players[i].stats.clearances.saturating_add(1);
            }
        }
        EventTypeV4::Block => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.blocks = state.players[i].stats.blocks.saturating_add(1);
            }
        }
        EventTypeV4::AerialDuel => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.aerial_duels_won =
                    state.players[i].stats.aerial_duels_won.saturating_add(1);
            }
            if let Some(t) = target_idx {
                state.players[t].stats.aerial_duels_lost =
                    state.players[t].stats.aerial_duels_lost.saturating_add(1);
            }
        }
        EventTypeV4::SecondBallWon => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.second_balls_won =
                    state.players[i].stats.second_balls_won.saturating_add(1);
            }
        }
        EventTypeV4::Turnover => {
            if let Some(i) = actor_idx {
                state.players[i].stats.turnovers =
                    state.players[i].stats.turnovers.saturating_add(1);
            }
        }
        EventTypeV4::Shot | EventTypeV4::Header => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let att_side = state.players[i].side;
                let s = &mut state.players[i].stats;
                s.shots = s.shots.saturating_add(1);
                if meta.outcome.as_deref() == Some("BLOCKED") {
                    s.shots_blocked = s.shots_blocked.saturating_add(1);
                }
                if let Some(xg) = meta.xg {
                    s.xg += xg.max(0.0);
                }
                maybe_credit_key_pass(state, att_side, i);
            }
        }
        EventTypeV4::ShotOnTarget => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let att_side = state.players[i].side;
                let s = &mut state.players[i].stats;
                s.shots = s.shots.saturating_add(1);
                s.shots_on_target = s.shots_on_target.saturating_add(1);
                if let Some(xg) = meta.xg {
                    s.xg += xg.max(0.0);
                }
                maybe_credit_key_pass(state, att_side, i);
            }
        }
        EventTypeV4::ShotOffTarget => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let att_side = state.players[i].side;
                let s = &mut state.players[i].stats;
                s.shots = s.shots.saturating_add(1);
                s.shots_off_target = s.shots_off_target.saturating_add(1);
                if let Some(xg) = meta.xg {
                    s.xg += xg.max(0.0);
                }
                maybe_credit_key_pass(state, att_side, i);
            }
        }
        EventTypeV4::Goal | EventTypeV4::OwnGoal => {
            if let Some(att_side) = side {
                let def_side = att_side.opposite();
                if let Some(gk) = state
                    .players
                    .iter_mut()
                    .find(|p| p.side == def_side && p.is_goalkeeper && p.on_pitch)
                {
                    gk.stats.goals_conceded = gk.stats.goals_conceded.saturating_add(1);
                }
            }
        }
        EventTypeV4::Save => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.saves = state.players[i].stats.saves.saturating_add(1);
            }
        }
        EventTypeV4::GoalkeeperClaim => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.gk_claims =
                    state.players[i].stats.gk_claims.saturating_add(1);
            }
        }
        EventTypeV4::GoalkeeperPunch => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                state.players[i].stats.gk_punches =
                    state.players[i].stats.gk_punches.saturating_add(1);
            }
        }
        EventTypeV4::GoalkeeperDistribution => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.gk_distributions = s.gk_distributions.saturating_add(1);
                s.passes_attempted = s.passes_attempted.saturating_add(1);
                s.passes_completed = s.passes_completed.saturating_add(1);
            }
            if let Some(t) = target_idx {
                record_touch(state, t, ball_pos);
            }
        }
        EventTypeV4::Foul => {
            if let Some(i) = actor_idx {
                state.players[i].stats.fouls_committed =
                    state.players[i].stats.fouls_committed.saturating_add(1);
            }
            if let Some(t) = target_idx {
                state.players[t].stats.fouls_won =
                    state.players[t].stats.fouls_won.saturating_add(1);
            }
        }
        EventTypeV4::Offside => {
            if let Some(i) = actor_idx {
                state.players[i].stats.offsides =
                    state.players[i].stats.offsides.saturating_add(1);
            }
        }
        EventTypeV4::PenaltyKick => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
                let s = &mut state.players[i].stats;
                s.shots = s.shots.saturating_add(1);
                s.xg += meta.xg.unwrap_or(0.78).max(0.0);
                if meta.scored == Some(true) || meta.outcome.as_deref() == Some("SAVED") {
                    s.shots_on_target = s.shots_on_target.saturating_add(1);
                } else if meta.outcome.as_deref() == Some("MISSED") {
                    s.shots_off_target = s.shots_off_target.saturating_add(1);
                } else {
                    s.shots_on_target = s.shots_on_target.saturating_add(1);
                }
            }
        }
        EventTypeV4::Corner | EventTypeV4::FreeKick | EventTypeV4::ThrowIn | EventTypeV4::GoalKick => {
            if let Some(i) = actor_idx {
                record_touch(state, i, ball_pos);
            }
        }
        _ => {}
    }
}

/// Computes an FM-style position-aware match rating on a `1.0..=10.0` scale
/// from the player's detailed statistics and match context.
pub fn compute_fm_match_rating(
    p: &PlayerRuntimeStateV4,
    team_goals_for: u16,
    team_goals_against: u16,
) -> f32 {
    let s = &p.stats;
    let mins = (s.seconds_played / 60.0).max(0.0);
    let pos = PositionGroupV4::from_slot_id(&p.slot_id, p.is_goalkeeper);

    // Players with very few minutes start near neutral 6.2 unless decisive
    let mut r = if mins < 15.0 { 6.2 } else { 6.4 };

    // 1. Goals & Assists (higher bonus for defenders/midfielders scoring)
    let goal_weight = match pos {
        PositionGroupV4::Gk | PositionGroupV4::Cb | PositionGroupV4::Fb => 1.15,
        PositionGroupV4::Dm | PositionGroupV4::Cm => 0.95,
        PositionGroupV4::Winger | PositionGroupV4::Striker => 0.80,
    };
    r += (p.goals as f32) * goal_weight;
    r += (p.assists as f32) * 0.45;
    r -= (p.own_goals as f32) * 0.85;

    // 2. Chance creation & Shooting
    r += (s.key_passes as f32 * 0.09).min(0.45);
    r += (s.shots_on_target as f32 * 0.05).min(0.25);
    if matches!(pos, PositionGroupV4::Striker | PositionGroupV4::Winger) && s.xg >= 0.75 && p.goals == 0 {
        // Missed big chances penalty for forwards
        r -= ((s.xg - 0.50) * 0.35).min(0.50);
    }

    // 3. Passing & Ball Progression (weighted by tactical role)
    if s.passes_attempted >= 8 {
        let acc = s.passes_completed as f32 / s.passes_attempted as f32;
        let expected_acc = match pos {
            PositionGroupV4::Gk => 0.68,
            PositionGroupV4::Cb | PositionGroupV4::Dm => 0.78,
            PositionGroupV4::Cm => 0.78,
            PositionGroupV4::Fb => 0.74,
            PositionGroupV4::Winger | PositionGroupV4::Striker => 0.72,
        };
        let acc_delta = ((acc - expected_acc) * 1.8).clamp(-0.35, 0.35);
        r += acc_delta;
    }
    r += (s.progressive_passes as f32 * 0.025).min(0.22);
    r += (s.crosses_completed as f32 * 0.06).min(0.26);
    r += (s.wall_passes as f32 * 0.035).min(0.14);

    // 4. Dribbling & Fouls Won
    let dribble_net = s.dribbles_completed as f32 * 0.10
        - s.dribbles_attempted.saturating_sub(s.dribbles_completed) as f32 * 0.05;
    r += dribble_net.clamp(-0.25, 0.45);
    r += (s.fouls_won as f32 * 0.04).min(0.16);

    // 5. Defending, Duels & Clean Sheet
    let def_mult = match pos {
        PositionGroupV4::Cb | PositionGroupV4::Fb | PositionGroupV4::Dm => 1.05,
        PositionGroupV4::Cm => 0.85,
        _ => 0.65,
    };
    let def_contrib = (s.tackles_won as f32 * 0.11
        + s.interceptions as f32 * 0.08
        + s.clearances as f32 * 0.06
        + s.blocks as f32 * 0.11
        + s.aerial_duels_won as f32 * 0.05
        + s.second_balls_won as f32 * 0.025)
        * def_mult;
    r += def_contrib.min(0.75);

    if matches!(pos, PositionGroupV4::Gk | PositionGroupV4::Cb | PositionGroupV4::Fb)
        && mins >= 45.0
        && team_goals_against == 0
    {
        r += 0.25;
    }

    // 6. Goalkeeper-specific impact (baseline ~1.5 routine saves is par)
    if pos == PositionGroupV4::Gk {
        let saves_above_par = (s.saves as f32 - 1.2).max(0.0);
        r += (saves_above_par * 0.20).min(1.20);
        r += ((s.gk_claims + s.gk_punches) as f32 * 0.07).min(0.28);
        r -= (s.goals_conceded as f32 * 0.26).min(1.30);
    }

    // 7. Errors, Discipline & Negative Actions
    r -= (s.dribbled_past as f32 * 0.09).min(0.40);
    r -= (s.fouls_committed as f32 * 0.05).min(0.25);
    r -= (s.turnovers as f32 * 0.025).min(0.35);
    r -= (s.offsides as f32 * 0.06).min(0.22);
    r -= (p.yellow_cards as f32) * 0.25;
    if p.sent_off {
        r -= 1.25;
    }

    // 8. Team result tint
    if team_goals_for > team_goals_against {
        r += 0.12;
    } else if team_goals_for < team_goals_against {
        r -= 0.10;
    }

    // Soft compression above 7.2 so 8.5+ requires truly decisive match-winning output
    let r = if r > 7.2 {
        7.2 + (r - 7.2) * 0.72
    } else {
        r
    };

    let clamped = r.clamp(1.0, 10.0);
    (clamped * 10.0).round() / 10.0
}
