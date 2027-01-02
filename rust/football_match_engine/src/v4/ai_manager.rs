//! Coach Intelligence integration with the match engine.

use std::collections::HashSet;

use crate::clock::Period;
use crate::v4::ball_play::EmittedPlayEvent;
use crate::v4::events::{EventMetadataV4, EventTypeV4, HighlightTier};
use crate::v4::input::{AiCoachProfileV4, MatchInputV4, TeamInstructionsV4, TeamMatchSnapshotV4};
use crate::v4::rules::{CommandLifecycleStatus, PendingSubstitutionItem};
use crate::v4::spatial::TeamSideV4;
use crate::v4::state::{compute_position_familiarity, MatchStateV4};
use crate::v4::substitution::apply_substitution_group_with_causes;

pub use crate::v4::substitution::{
    apply_manual_substitution_group, apply_manual_substitution_group_for_period, MAX_SUBSTITUTIONS,
    MAX_SUBSTITUTION_WINDOWS,
};

const MAX_TACTICAL_AI_SUBS_PER_CHECK: usize = 2;

#[derive(Debug, Clone)]
pub struct PlannedAiSubstitution {
    pub side: TeamSideV4,
    pub player_out_id: String,
    pub player_in_id: String,
    pub cause: &'static str,
}

#[derive(Debug, Default)]
pub struct AiManagerPlanV4 {
    pub tactical_events: Vec<EmittedPlayEvent>,
    pub substitutions: Vec<PlannedAiSubstitution>,
}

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

/// Evaluates AI tactical adaptations (applied immediately) and plans queued substitutions
/// without mutating on-pitch rosters mid-play. Allows batching multiple substitutions into
/// a single dead-ball window.
pub fn plan_ai_managers(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
    effective_period: Period,
    pending_subs: &[PendingSubstitutionItem],
) -> AiManagerPlanV4 {
    let mut plan = AiManagerPlanV4::default();
    let game_sec = state.clock.game_second;

    if input.ai_home_manager {
        plan_side(
            state,
            input,
            TeamSideV4::Home,
            game_sec,
            effective_period,
            pending_subs,
            &mut plan,
        );
    }
    if input.ai_away_manager {
        plan_side(
            state,
            input,
            TeamSideV4::Away,
            game_sec,
            effective_period,
            pending_subs,
            &mut plan,
        );
    }
    plan
}

/// Standalone AI evaluation entrypoint (used by direct state-level tests).
/// Applies tactical adaptations and executes any planned substitutions per side
/// atomically in a single substitution window.
pub fn evaluate_ai_managers(state: &mut MatchStateV4, input: &MatchInputV4) -> Vec<EmittedPlayEvent> {
    let effective_period = state.des_clock.period;
    let plan = plan_ai_managers(state, input, effective_period, &[]);
    let mut events = plan.tactical_events;

    for side in [TeamSideV4::Home, TeamSideV4::Away] {
        let specs: Vec<(&str, &str, &str)> = plan
            .substitutions
            .iter()
            .filter(|s| s.side == side)
            .map(|s| (s.player_out_id.as_str(), s.player_in_id.as_str(), s.cause))
            .collect();
        if specs.is_empty() {
            continue;
        }
        if let Ok(sub_events) = apply_substitution_group_with_causes(
            state,
            input,
            side,
            &specs,
            false,
            effective_period,
        ) {
            events.extend(sub_events);
        }
    }
    events
}

#[allow(clippy::too_many_arguments)]
fn plan_side(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
    side: TeamSideV4,
    game_sec: i32,
    effective_period: Period,
    pending_subs: &[PendingSubstitutionItem],
    plan: &mut AiManagerPlanV4,
) {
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
    let opp_ti = state.active_instructions(opp).clone();
    let proposed_ti = coach_intelligence::propose_tactics_with_profile(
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
    let next_ti = apply_opponent_counter_adaptation(
        proposed_ti,
        &opp_ti,
        goal_diff,
        own_xg,
        opp_xg,
        game_sec,
        profile,
    );

    let prev_ti = state.active_instructions(side).clone();
    if next_ti != prev_ti {
        let high_line = next_ti.line_height >= 68;
        let wasting = next_ti.time_wasting >= 55;
        let ball_pos = state.ball.pos;
        *state.active_instructions_mut(side) = next_ti;
        plan.tactical_events.push(EmittedPlayEvent {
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

    if team_snap.bench.is_empty() {
        return;
    }

    let subs_used = state.team_state(side).substitutions_used as usize;
    let windows_used = state.team_state(side).substitution_windows_used;
    let ruleset = input.effective_ruleset();
    let max_subs = ruleset.max_substitutions_for_period(effective_period) as usize;
    let max_windows = ruleset.max_in_play_sub_windows_for_period(effective_period);

    let mut already_out: HashSet<String> = HashSet::new();
    let mut already_in: HashSet<String> = HashSet::new();
    let mut pending_for_side = 0usize;
    for item in pending_subs {
        if item.side == side && item.status == CommandLifecycleStatus::QueuedForDeadBall {
            pending_for_side += 1;
            already_out.insert(item.player_out_id.clone());
            already_in.insert(item.player_in_id.clone());
        }
    }

    let can_open_or_join_window = windows_used < max_windows || pending_for_side > 0;
    let mut remaining_subs = max_subs.saturating_sub(subs_used + pending_for_side);
    if remaining_subs == 0 || !can_open_or_join_window {
        return;
    }

    // 1. Prioritize any injury-forced substitutions first (can batch multiple injured players).
    while remaining_subs > 0 {
        let Some(planned) = pick_single_ai_substitution(
            state,
            team_snap,
            side,
            game_sec,
            goal_diff,
            profile,
            true,
            &already_out,
            &already_in,
        ) else {
            break;
        };
        already_out.insert(planned.player_out_id.clone());
        already_in.insert(planned.player_in_id.clone());
        plan.substitutions.push(planned);
        remaining_subs -= 1;
    }

    // 2. Plan tactical / fatigue substitutions, batching up to MAX_TACTICAL_AI_SUBS_PER_CHECK
    //    into the same dead-ball window so AI can utilize all 5 (or 6 in ET) substitutions
    //    within 3 (or 4) windows.
    let sub_start_sec = if profile.sub_fitness_threshold >= 66 || goal_diff < 0 {
        3120
    } else {
        3360
    };
    if game_sec >= sub_start_sec {
        let mut planned_tactical = 0usize;
        while remaining_subs > 0 && planned_tactical < MAX_TACTICAL_AI_SUBS_PER_CHECK {
            let Some(planned) = pick_single_ai_substitution(
                state,
                team_snap,
                side,
                game_sec,
                goal_diff,
                profile,
                false,
                &already_out,
                &already_in,
            ) else {
                break;
            };
            already_out.insert(planned.player_out_id.clone());
            already_in.insert(planned.player_in_id.clone());
            plan.substitutions.push(planned);
            remaining_subs -= 1;
            planned_tactical += 1;
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn pick_single_ai_substitution(
    state: &MatchStateV4,
    team_snap: &TeamMatchSnapshotV4,
    side: TeamSideV4,
    game_sec: i32,
    goal_diff: i32,
    profile: coach_intelligence::CoachProfile,
    injury_only: bool,
    already_out: &HashSet<String>,
    already_in: &HashSet<String>,
) -> Option<PlannedAiSubstitution> {
    let observations: Vec<_> = state
        .players
        .iter()
        .map(|p| {
            // Phase 4: Booked-player protection after 55' so AI proactively spares yellow-carded
            // outfield players from a second booking, especially when protecting a lead.
            let booked_protection_pen = if !injury_only
                && game_sec >= 3300
                && p.yellow_cards > 0
                && !p.is_goalkeeper
            {
                if goal_diff >= 1 { 18.0 } else { 14.0 }
            } else {
                0.0
            };
            coach_intelligence::SubstitutionCandidateV2 {
                eligible: p.side == side
                    && p.on_pitch
                    && !p.sent_off
                    && !already_out.contains(&p.player_id),
                injured: p.injury.is_some(),
                goalkeeper: p.is_goalkeeper,
                yellow_cards: p.yellow_cards,
                aerobic: (p.fatigue.aerobic - booked_protection_pen).max(0.0),
                rating_tenths: p.rating_tenths,
            }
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
                && !already_in.contains(&bp.player_id)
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
                || already_in.contains(&bp.player_id)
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

    let out_yellows = state.players[out_idx].yellow_cards;
    let cause = if injury_only {
        "INJURY_FORCED_SUB"
    } else if game_sec >= 3300 && out_yellows > 0 && !is_replacing_gk {
        "AI_BOOKED_PROTECTION_SUB"
    } else if goal_diff >= 2 && bench_snap.age <= 21 {
        "AI_YOUTH_SUB"
    } else {
        "AI_MANAGER_SUB"
    };

    Some(PlannedAiSubstitution {
        side,
        player_out_id: out_id,
        player_in_id: bench_snap.player_id.clone(),
        cause,
    })
}

/// Phase 4: Opponent-aware live tactical counter-adaptation layered on top of
/// `coach_intelligence::propose_tactics_with_profile`.
fn apply_opponent_counter_adaptation(
    mut ti: TeamInstructionsV4,
    opp_ti: &TeamInstructionsV4,
    goal_diff: i32,
    own_xg: f32,
    opp_xg: f32,
    game_sec: i32,
    profile: coach_intelligence::CoachProfile,
) -> TeamInstructionsV4 {
    // 1. Exploit opponent high defensive line when level or trailing
    if opp_ti.line_height >= 72 && goal_diff <= 0 && profile.tactical_flexibility >= 45 {
        ti.transition_risk = ti.transition_risk.saturating_add(12).min(95);
        ti.tempo = ti.tempo.saturating_add(8).min(92);
    }

    // 2. Late lead lockdown under sustained xG siege
    if goal_diff >= 1 && game_sec >= 4500 && (opp_xg - own_xg) >= 0.70 {
        ti.line_height = ti.line_height.saturating_sub(14).max(18);
        ti.time_wasting = ti.time_wasting.max(72).min(90);
        ti.pressing_intensity = ti.pressing_intensity.saturating_sub(10).max(24);
        ti.concentration = ti.concentration.saturating_add(10).min(95);
    }

    // 3. Stretch an ultra-low block when chasing or level in the second half
    if opp_ti.line_height <= 32
        && goal_diff <= 0
        && game_sec >= 2700
        && profile.tactical_flexibility >= 55
    {
        ti.width = ti.width.saturating_add(12).min(90);
        ti.pressing_intensity = ti.pressing_intensity.saturating_add(8).min(92);
    }

    ti
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_profile(flexibility: u8) -> coach_intelligence::CoachProfile {
        coach_intelligence::CoachProfile {
            attacking_bias: 55,
            possession_vs_direct: 50,
            pressing_intensity: 55,
            tactical_flexibility: flexibility,
            youth_trust: 60,
            sub_fitness_threshold: 64,
            youth_sub_minute: 72,
            chase_goal_minute: 62,
            protect_lead_minute: 78,
        }
    }

    #[test]
    fn high_line_opponent_boosts_transition_and_tempo_when_not_leading() {
        let base = TeamInstructionsV4::default();
        let opp = TeamInstructionsV4 {
            line_height: 78,
            ..TeamInstructionsV4::default()
        };
        let adapted =
            apply_opponent_counter_adaptation(base.clone(), &opp, 0, 0.5, 0.6, 2400, sample_profile(60));
        assert_eq!(adapted.transition_risk, base.transition_risk + 12);
        assert_eq!(adapted.tempo, base.tempo + 8);
    }

    #[test]
    fn late_lead_under_xg_siege_triggers_lockdown() {
        let base = TeamInstructionsV4 {
            line_height: 55,
            pressing_intensity: 60,
            time_wasting: 25,
            concentration: 55,
            ..TeamInstructionsV4::default()
        };
        let opp = TeamInstructionsV4::default();
        let adapted =
            apply_opponent_counter_adaptation(base, &opp, 1, 0.4, 1.35, 4800, sample_profile(50));
        assert!(adapted.line_height <= 41);
        assert!(adapted.time_wasting >= 72);
        assert!(adapted.pressing_intensity <= 50);
        assert!(adapted.concentration >= 65);
    }

    #[test]
    fn low_block_opponent_widens_pitch_when_flexible() {
        let base = TeamInstructionsV4::default();
        let opp = TeamInstructionsV4 {
            line_height: 28,
            ..TeamInstructionsV4::default()
        };
        let adapted =
            apply_opponent_counter_adaptation(base.clone(), &opp, -1, 0.9, 0.4, 3200, sample_profile(68));
        assert_eq!(adapted.width, base.width + 12);
        assert_eq!(adapted.pressing_intensity, base.pressing_intensity + 8);

        // Rigid coach (flexibility < 55) should not trigger low-block widening
        let rigid =
            apply_opponent_counter_adaptation(base.clone(), &opp, -1, 0.9, 0.4, 3200, sample_profile(40));
        assert_eq!(rigid.width, base.width);
    }
}
