//! Read-only position intentions. The engine alone applies movement, time and fatigue.
use match_contracts::attributes::{normalize_attr, PlayerAttributes};
use match_contracts::ports::RngSampleSource;
use match_contracts::spatial::{attacking_progress_m, TeamSideV4, Vec2, PITCH_LENGTH_M};
use match_contracts::tactical_phase::TacticalPhaseV4;
use match_contracts::team_instructions::TeamInstructionsV4;

/// Inputs already available to the pre-extraction movement policy.
/// Values are borrowed or copied; no mutable match state is exposed.
pub struct MovementObservation<'a> {
    pub is_carrier: bool,
    pub is_gk: bool,
    pub in_poss: bool,
    pub side: TeamSideV4,
    pub phase: TacticalPhaseV4,
    pub attrs: &'a PlayerAttributes,
    pub instructions: &'a TeamInstructionsV4,
    pub anchor: Vec2,
    pub ball_xy: Vec2,
    pub ball_progress_home: f32,
    pub receiving_line: Option<f32>,
    pub noise_scale: f32,
    pub slot_id: &'a str,
    pub position_familiarity: f32,
    pub aerobic: f32,
    pub system_familiarity: u8,
    pub slot_forward_movement: u8,
    pub slot_support_distance: u8,
    pub slot_roaming: u8,
    pub slot_defensive_aggression: u8,
    pub opponent_line_height: u8,
    pub is_give_and_go_runner: bool,
}

#[inline]
fn base_slot_code(slot_id: &str) -> &str {
    match slot_id.rsplit_once('_') {
        Some((head, tail)) if !tail.is_empty() && tail.chars().all(|c| c.is_ascii_digit()) => head,
        _ => slot_id,
    }
}

#[inline]
fn is_defensive_line_slot(sid: &str) -> bool {
    matches!(sid, "CB" | "LCB" | "RCB" | "LB" | "RB" | "LWB" | "RWB" | "SW")
}

#[inline]
fn is_line_breaker_slot(sid: &str) -> bool {
    matches!(
        sid,
        "ST" | "CF" | "LS" | "RS" | "FW" | "F" | "LW" | "RW" | "AM" | "CAM" | "LAM" | "RAM"
    )
}

#[inline]
pub fn select_movement_target(
    observation: MovementObservation<'_>,
    rng: &mut impl RngSampleSource,
) -> Vec2 {
    let MovementObservation {
        is_carrier,
        is_gk,
        in_poss,
        side,
        phase,
        attrs,
        instructions: ti,
        anchor,
        ball_xy,
        ball_progress_home,
        receiving_line,
        noise_scale,
        slot_id,
        position_familiarity,
        aerobic,
        system_familiarity,
        slot_forward_movement,
        slot_support_distance,
        slot_roaming,
        slot_defensive_aggression,
        opponent_line_height,
        is_give_and_go_runner,
    } = observation;

    let fam_norm = (system_familiarity as f32 / 100.0).clamp(0.0, 1.0);
    let effective_fam = (position_familiarity * (0.90 + fam_norm * 0.16)).clamp(0.45, 1.05);

    if is_carrier {
        ball_xy
    } else if is_gk {
        let line_shift = (ti.line_height as f32 / 100.0) * 6.5;
        let rush_bonus = attrs.effective_rushing_out() * 3.5;
        let gk_x = match side {
            TeamSideV4::Home => {
                (4.5 + ball_progress_home * (line_shift + rush_bonus)).clamp(2.5, 16.5)
            }
            TeamSideV4::Away => (PITCH_LENGTH_M
                - 4.5
                - (1.0 - ball_progress_home) * (line_shift + rush_bonus))
                .clamp(PITCH_LENGTH_M - 16.5, PITCH_LENGTH_M - 2.5),
        };
        let gk_y = (34.0 + (ball_xy.y - 34.0) * 0.22).clamp(24.0, 44.0);
        Vec2::new(gk_x, gk_y)
    } else if in_poss {
        let otb = normalize_attr(attrs.mental.off_the_ball);
        let work = normalize_attr(attrs.mental.work_rate);
        let pace = normalize_attr(attrs.physical.pace);
        let accel = normalize_attr(attrs.physical.acceleration);
        let width_factor = 0.80 + (ti.width as f32 / 100.0) * 0.40;
        let transition_surge = if phase == TacticalPhaseV4::AttackingTransition {
            (ti.transition_risk as f32 / 100.0) * 6.5 * (0.85 + fam_norm * 0.30)
        } else {
            0.0
        };

        // Support distance adjusts how tightly players pull toward the ball horizontally
        let support_pull = ((50.0 - slot_support_distance as f32) / 50.0).clamp(-1.0, 1.0) * 0.12;
        let shift_x = (ball_xy.x - PITCH_LENGTH_M * 0.5) * (0.34 + support_pull);
        let dir = match side {
            TeamSideV4::Home => 1.0f32,
            TeamSideV4::Away => -1.0f32,
        };
        let ball_prog_team = attacking_progress_m(side, ball_xy);
        let sid = base_slot_code(slot_id);
        let (mut cut_in, mut extra_fwd) = (0.0f32, 0.0f32);
        if (sid == "LW" || sid == "RW") && ball_prog_team > 52.0 {
            cut_in = (34.0 - anchor.y) * (0.38 + otb * 0.25);
            extra_fwd = 4.5 + otb * 4.0;
        } else if (sid == "LCM" || sid == "RCM" || sid == "CM") && ball_prog_team > 58.0 {
            extra_fwd = 8.0 + otb * 9.0;
        } else if (sid == "LB" || sid == "RB") && ball_prog_team > 52.0 {
            extra_fwd = 9.0 + otb * 6.0;
        }

        // Individual slot instructions shape forward runs and roaming drift
        let slot_fwd_bias = ((slot_forward_movement as f32 - 50.0) / 50.0).clamp(-1.0, 1.0) * 8.0;
        let slot_roam_bias = ((slot_roaming as f32 - 50.0) / 50.0).clamp(-1.0, 1.0);
        extra_fwd += slot_fwd_bias;
        if slot_roam_bias > 0.0 {
            cut_in += (34.0 - anchor.y) * slot_roam_bias * 0.22;
        }

        // Stage 2A: Runs in behind a high defensive line (diagonal channel runs onto the last defender's shoulder)
        let high_line_open = opponent_line_height >= 58
            || receiving_line.is_some_and(|line| line <= 84.0);
        if high_line_open
            && (is_line_breaker_slot(sid) || slot_forward_movement >= 68)
            && (36.0..=82.0).contains(&ball_prog_team)
        {
            let high_line_factor =
                (((opponent_line_height as f32 - 50.0).max(0.0) / 50.0) * 0.65 + 0.35).clamp(0.35, 1.0);
            let runner_drive = (otb * 0.45 + pace * 0.30 + accel * 0.25) * high_line_factor;
            extra_fwd += 5.5 + runner_drive * 9.5;
            // Diagonal channel bend toward the half-space (between CB and FB)
            let channel_y = if anchor.y < 34.0 { 22.0 } else { 46.0 };
            cut_in += (channel_y - anchor.y) * (0.20 + runner_drive * 0.22);
        }

        // Stage 2B: Give-and-Go (pass-and-move) burst into space immediately after a short pass
        if is_give_and_go_runner && ball_prog_team >= 48.0 {
            extra_fwd += 6.5 + otb * 5.0 + accel * 3.0;
            // Angle slightly toward the central corridor for a return wall pass
            cut_in += (34.0 - anchor.y) * (0.20 + otb * 0.16);
        }

        let pocket_run = dir
            * (otb * 6.0 + work * 2.0 + extra_fwd + transition_surge)
            * effective_fam;
        let roam_jitter_scale = 1.0 + slot_roam_bias * 0.35;
        let jitter_x =
            (rng.next_double() as f32 - 0.5) * (6.0 - otb * 3.0) * roam_jitter_scale * noise_scale;
        let jitter_y =
            (rng.next_double() as f32 - 0.5) * (7.0 - otb * 3.0) * roam_jitter_scale * noise_scale;
        let stretched_y = 34.0 + (anchor.y - 34.0) * width_factor + cut_in;
        let mut target = Vec2::new(
            anchor.x + shift_x + pocket_run + jitter_x,
            stretched_y + jitter_y,
        )
        .clamp_to_pitch();
        if let Some(line) = receiving_line {
            // Better off-ball movement, anticipation and decisions improve run timing.
            // A weak reader can still overshoot; a defender stepping up can still trap
            // anyone. Only the intended destination changes, never teleport the player.
            let awareness = (otb * 0.50
                + normalize_attr(attrs.mental.anticipation) * 0.25
                + normalize_attr(attrs.mental.decisions) * 0.25)
                * effective_fam;
            let awareness = awareness.clamp(0.0, 1.0);
            let margin_m = 0.6 + 1.8 * awareness;
            let timing_error_m = 3.0 * (1.0 - awareness);
            let intended_limit = (line - margin_m + timing_error_m).clamp(0.0, PITCH_LENGTH_M);
            if attacking_progress_m(side, target) > intended_limit {
                target.x = match side {
                    TeamSideV4::Home => intended_limit,
                    TeamSideV4::Away => PITCH_LENGTH_M - intended_limit,
                };
            }
        }
        target
    } else {
        let pos_skill = normalize_attr(attrs.mental.positioning);
        let conc = attrs.effective_concentration();
        let teamwork = normalize_attr(attrs.mental.teamwork);
        let line_bias = ((ti.line_height as f32 - 50.0) / 50.0) * 12.0;
        let counter_press_push =
            if phase == TacticalPhaseV4::DefensiveTransition && ti.pressing_intensity >= 62 {
                4.5 * (0.85 + fam_norm * 0.30)
            } else {
                0.0
            };
        let slot_def_push =
            ((slot_defensive_aggression as f32 - 50.0) / 50.0).clamp(-1.0, 1.0) * 4.0;
        let dir = match side {
            TeamSideV4::Home => 1.0f32,
            TeamSideV4::Away => -1.0f32,
        };

        let sid = base_slot_code(slot_id);
        let fatigue_penalty = ((100.0 - aerobic) / 100.0) * 0.35;
        let fam_discipline_bonus = (fam_norm - 0.5) * 0.14;
        let lapse_risk = ((1.0 - conc * 0.65 - pos_skill * 0.35)
            + fatigue_penalty
            + (1.0 - position_familiarity) * 0.6
            - fam_discipline_bonus)
            .clamp(0.04, 0.85);

        // Active offside trap: defensive line steps up in unison based on teamwork,
        // concentration, and system familiarity; a mental lapse drops a defender
        // behind the line, playing attackers onside into space.
        let mut trap_shift = 0.0f32;
        let is_line_def = is_defensive_line_slot(sid);
        let ball_prog_def = attacking_progress_m(side, ball_xy);
        if ti.offside_trap && is_line_def && ball_prog_def >= 28.0 && ball_prog_def <= 78.0 {
            let trap_sync = (teamwork * 0.40 + conc * 0.35 + pos_skill * 0.25)
                * (0.75 + fam_norm * 0.35);
            trap_shift = 3.2 + 2.4 * trap_sync.clamp(0.0, 1.1);
        }

        let shift_x = (ball_xy.x - PITCH_LENGTH_M * 0.5) * 0.42
            + dir * (line_bias + counter_press_push + slot_def_push + trap_shift);
        let compact_y = anchor.y + (ball_xy.y - anchor.y) * 0.28;

        let lapse_x = if (rng.next_double() as f32) < lapse_risk * 0.35 * noise_scale {
            if ti.offside_trap && is_line_def {
                // Broken offside trap: defender gets caught ball-watching behind the line
                -dir * (3.2 + 3.8 * lapse_risk) * noise_scale
            } else {
                (rng.next_double() as f32 - 0.5) * 9.5 * lapse_risk * noise_scale
            }
        } else {
            (rng.next_double() as f32 - 0.5) * 2.4 * noise_scale
        };
        let lapse_y =
            (rng.next_double() as f32 - 0.5) * (3.0 + 4.0 * lapse_risk) * noise_scale;

        Vec2::new(anchor.x + shift_x + lapse_x, compact_y + lapse_y).clamp_to_pitch()
    }
}
