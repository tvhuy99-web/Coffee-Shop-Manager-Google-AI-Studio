//! Coach Intelligence integration with the match engine.

use crate::v4::ball_play::EmittedPlayEvent;
use crate::v4::events::{EventMetadataV4, EventTypeV4, HighlightTier};
use crate::v4::input::{AiCoachProfileV4, MatchInputV4, TeamMatchSnapshotV4};
use crate::v4::psychology::substitute_psychology;
use crate::v4::spatial::{TeamSideV4, Vec2, Vec3};
use crate::v4::state::{
    compute_position_familiarity, MatchStateV4, PlayerRuntimeStateV4, TwoPoolFatigueState,
};
use crate::v4::substitution::resolve_bench_profile_idx;

pub use crate::v4::substitution::{
    apply_manual_substitution_group, MAX_SUBSTITUTIONS, MAX_SUBSTITUTION_WINDOWS,
};

fn to_coach_profile(p: AiCoachProfileV4) -> coach_intelligence::CoachProfile {
    coach_intelligence::CoachProfile {
        attacking_bias: p.attacking_bias,
        possession_vs_direct: p.possession_vs_direct,
        pressing_intensity: p.pressing_intensity,
        tactical_flexibility: p.tactical_flexibility,
        youth_trust: p.youth_trust,
        sub_fitness_threshold: p.sub_fitness_threshold,
        youth_sub_minute: p.youth_sub_minute,
        chase_goal_minute: p.chase_goal_minute,
        protect_lead_minute: p.protect_lead_minute,
    }
}

pub fn evaluate_ai_managers(state: &mut MatchStateV4, input: &MatchInputV4) -> Vec<EmittedPlayEvent> {
    let mut events = Vec::new();
    let game_sec = state.clock.game_second;

    if input.ai_home_manager {
        events.extend(evaluate_side(state, input, TeamSideV4::Home, game_sec));
    }
    if input.ai_away_manager {
        events.extend(evaluate_side(state, input, TeamSideV4::Away, game_sec));
    }
    events
}

fn evaluate_side(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
    side: TeamSideV4,
    game_sec: i32,
) -> Vec<EmittedPlayEvent> {
    let mut events = Vec::new();
    let opp = side.opposite();

    let own_goals = state.team_state(side).goals as i32;
    let opp_goals = state.team_state(opp).goals as i32;
    let goal_diff = own_goals - opp_goals;

    let own_xg = state.team_state(side).xg_millis as f32 / 1000.0;
    let opp_xg = state.team_state(opp).xg_millis as f32 / 1000.0;

    let active_count = state
        .players
        .iter()
        .filter(|p| p.side == side && p.on_pitch && !p.sent_off)
        .count();
    let down_to_ten = active_count <= 10;

    let team_snap = match side {
        TeamSideV4::Home => &input.home_team,
        TeamSideV4::Away => &input.away_team,
    };
    let profile = to_coach_profile(team_snap.ai_coach_profile);

    let base_ti = team_snap.team_instructions.clone();
    let next_ti = coach_intelligence::propose_tactics_with_profile(
        base_ti,
        coach_intelligence::CoachObservation {
            goal_diff,
            own_xg,
            opp_xg,
            down_to_ten,
            game_sec,
        },
        profile,
    );

    let prev_ti = state.active_instructions(side).clone();
    if next_ti != prev_ti {
        let high_line = next_ti.line_height >= 68;
        let wasting = next_ti.time_wasting >= 55;
        let ball_pos = state.ball.pos;
        *state.active_instructions_mut(side) = next_ti;
        events.push(EmittedPlayEvent {
            kind: EventTypeV4::TacticalPhaseChanged,
            tier: HighlightTier::None,
            seq_id: None,
            side: Some(side),
            actor: None,
            target: None,
            ball_pos,
            metadata: EventMetadataV4 {
                high_defensive_line: if high_line { Some(true) } else { None },
                time_wasting: if wasting { Some(true) } else { None },
                ten_men: if down_to_ten { Some(true) } else { None },
                cause: Some("AI_MANAGER_ADAPTATION".into()),
                ..EventMetadataV4::default()
            },
        });
    }

    let bench_profile_base = match side {
        TeamSideV4::Home => input.home_team.lineup.len(),
        TeamSideV4::Away => {
            input.home_team.lineup.len()
                + input.home_team.bench.len()
                + input.away_team.lineup.len()
        }
    };

    let subs_used = state.team_state(side).substitutions_used;
    let windows_used = state.team_state(side).substitution_windows_used;
    let ruleset = input.effective_ruleset();
    let max_subs = ruleset.max_substitutions_for_period(state.des_clock.period);
    let max_windows = ruleset.max_in_play_sub_windows_for_period(state.des_clock.period);

    if subs_used < max_subs && windows_used < max_windows {
        if let Some(inj_sub) = try_make_substitution(
            state,
            input,
            team_snap,
            bench_profile_base,
            side,
            game_sec,
            goal_diff,
            profile,
            true,
        ) {
            events.push(inj_sub);
            return events;
        }
        let sub_start_sec = if profile.sub_fitness_threshold >= 66 || goal_diff < 0 { 3120 } else { 3360 };
        if game_sec >= sub_start_sec {
            if let Some(sub_ev) = try_make_substitution(
                state,
                input,
                team_snap,
                bench_profile_base,
                side,
                game_sec,
                goal_diff,
                profile,
                false,
            ) {
                events.push(sub_ev);
            }
        }
    }

    events
}

#[allow(clippy::too_many_arguments)]
fn try_make_substitution(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
    team_snap: &TeamMatchSnapshotV4,
    bench_profile_base: usize,
    side: TeamSideV4,
    game_sec: i32,
    goal_diff: i32,
    profile: coach_intelligence::CoachProfile,
    injury_only: bool,
) -> Option<EmittedPlayEvent> {
    if team_snap.bench.is_empty() {
        return None;
    }

    let observations: Vec<_> = state
        .players
        .iter()
        .map(|p| coach_intelligence::SubstitutionCandidateV2 {
            eligible: p.side == side && p.on_pitch && !p.sent_off,
            injured: p.injury.is_some(),
            goalkeeper: p.is_goalkeeper,
            yellow_cards: p.yellow_cards,
            aerobic: p.fatigue.aerobic,
            rating_tenths: p.rating_tenths,
        })
        .collect();
    let out_idx = coach_intelligence::choose_outgoing_with_profile(
        &observations,
        game_sec,
        injury_only,
        goal_diff,
        profile,
    )?;

    let target_slot = state.players[out_idx].slot_id.clone();
    let is_replacing_gk = state.players[out_idx].is_goalkeeper;

    let has_eligible_bench_gk = is_replacing_gk
        && team_snap.bench.iter().any(|bp| {
            !bp.injured
                && bp.eligible
                && !state.players.iter().any(|rp| rp.player_id == bp.player_id)
                && (bp.primary_position.trim().eq_ignore_ascii_case("GK")
                    || bp.secondary_position.trim().eq_ignore_ascii_case("GK"))
        });

    let candidates: Vec<_> = team_snap
        .bench
        .iter()
        .map(|bp| {
            if bp.injured
                || !bp.eligible
                || state.players.iter().any(|rp| rp.player_id == bp.player_id)
            {
                return None;
            }
            if has_eligible_bench_gk
                && !bp.primary_position.trim().eq_ignore_ascii_case("GK")
                && !bp.secondary_position.trim().eq_ignore_ascii_case("GK")
            {
                return None;
            }
            let fam = compute_position_familiarity(
                &bp.primary_position,
                &bp.secondary_position,
                &target_slot,
            );
            Some((fam, bp.condition, bp.age))
        })
        .collect();
    let bench_idx =
        coach_intelligence::choose_incoming_with_profile(&candidates, goal_diff, game_sec, profile)?;
    let bench_snap = &team_snap.bench[bench_idx];
    let out_id = state.players[out_idx].player_id.clone();
    let target_slot_idx = state.players[out_idx].slot_idx;
    let out_pos = state.players[out_idx].pos;
    let out_facing = state.players[out_idx].facing_rad;
    let profile_idx = resolve_bench_profile_idx(state, bench_snap, bench_profile_base + bench_idx);

    state.players[out_idx].on_pitch = false;
    let fam = compute_position_familiarity(
        &bench_snap.primary_position,
        &bench_snap.secondary_position,
        &target_slot,
    );
    state.players.push(PlayerRuntimeStateV4 {
        player_id: bench_snap.player_id.clone(),
        side,
        slot_id: target_slot,
        profile_idx,
        slot_idx: target_slot_idx,
        last_moved_m: 0.0,
        pos: out_pos,
        target_pos: out_pos,
        vel: Vec2::default(),
        facing_rad: out_facing,
        on_pitch: true,
        is_goalkeeper: is_replacing_gk,
        sent_off: false,
        yellow_cards: 0,
        injury: None,
        position_familiarity: fam,
        fatigue: TwoPoolFatigueState::from_condition(bench_snap.condition),
        psychology: substitute_psychology(input, side, bench_snap),
        goals: 0,
        own_goals: 0,
        assists: 0,
        rating_tenths: 60,
    });

    state.team_state_mut(side).substitutions_used =
        state.team_state(side).substitutions_used.saturating_add(1);
    state.team_state_mut(side).substitution_windows_used =
        state.team_state(side).substitution_windows_used.saturating_add(1);

    let seq_id = state.next_highlight_sequence_id;
    state.next_highlight_sequence_id = state.next_highlight_sequence_id.saturating_add(1);

    let sub_cause = if injury_only {
        "INJURY_FORCED_SUB"
    } else if goal_diff >= 2 && bench_snap.age <= 21 {
        "AI_YOUTH_SUB"
    } else {
        "AI_MANAGER_SUB"
    };

    Some(EmittedPlayEvent {
        kind: EventTypeV4::Substitution,
        tier: HighlightTier::Extended,
        seq_id: Some(seq_id),
        side: Some(side),
        actor: Some(bench_snap.player_id.clone()),
        target: Some(out_id),
        ball_pos: Vec3::ground(out_pos.x, out_pos.y).clamp_to_pitch(),
        metadata: EventMetadataV4 {
            cause: Some(sub_cause.into()),
            ..EventMetadataV4::default()
        },
    })
}
