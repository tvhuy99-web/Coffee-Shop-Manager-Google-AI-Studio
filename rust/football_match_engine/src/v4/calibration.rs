use std::collections::BTreeMap;
use std::time::Instant;

use serde::{Deserialize, Serialize};

use crate::v4::diagnostics::DurationDistributionMs;
use crate::v4::error::V4Error;
use crate::v4::input::{MatchInputV4, SimulationMode};
use crate::v4::player_stats::PositionGroupV4;
use crate::v4::session::{simulate_batch_fast_v4, simulate_v4};

/// Per-90-minute aggregated FM-grade player benchmark for a tactical position group.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PositionBenchmarkReportV4 {
    pub position: PositionGroupV4,
    pub player_appearances: usize,
    pub avg_minutes_played: f32,
    pub avg_distance_km_per90: f32,
    pub avg_high_intensity_m_per90: f32,
    pub avg_sprint_m_per90: f32,
    pub avg_sprints_per90: f32,
    pub avg_touches_per90: f32,
    pub avg_touches_in_box_per90: f32,
    pub avg_passes_attempted_per90: f32,
    pub pass_accuracy_pct: f32,
    pub avg_progressive_passes_per90: f32,
    pub avg_key_passes_per90: f32,
    pub avg_crosses_attempted_per90: f32,
    pub avg_shots_per90: f32,
    pub avg_shots_on_target_per90: f32,
    pub avg_xg_per90: f32,
    pub avg_goals_per90: f32,
    pub avg_assists_per90: f32,
    pub avg_dribbles_attempted_per90: f32,
    pub avg_dribbles_completed_per90: f32,
    pub avg_tackles_won_per90: f32,
    pub avg_dribbled_past_per90: f32,
    pub avg_interceptions_per90: f32,
    pub avg_clearances_per90: f32,
    pub avg_blocks_per90: f32,
    pub avg_aerial_duels_won_per90: f32,
    pub avg_fouls_committed_per90: f32,
    pub avg_saves_per90: f32,
    pub avg_rating: f32,
}

#[derive(Default)]
struct PositionAccum {
    appearances: usize,
    total_seconds: f64,
    distance_m: f64,
    hi_dist_m: f64,
    sprint_dist_m: f64,
    sprints: u64,
    touches: u64,
    touches_in_box: u64,
    passes_att: u64,
    passes_comp: u64,
    prog_passes: u64,
    key_passes: u64,
    crosses_att: u64,
    shots: u64,
    shots_on_target: u64,
    xg: f64,
    goals: u64,
    assists: u64,
    dribbles_att: u64,
    dribbles_comp: u64,
    tackles_won: u64,
    dribbled_past: u64,
    interceptions: u64,
    clearances: u64,
    blocks: u64,
    aerials_won: u64,
    fouls_committed: u64,
    saves: u64,
    rating_sum: f64,
}

/// Aggregated Monte Carlo statistical & throughput benchmark report for Match Engine V4.1 / DES v1.4.
/// Target football realism bands (90-minute regulation):
/// - Goals/match: 2.65 – 2.95
/// - Shots/match: 23 – 27
/// - Pass accuracy: 79% – 84%
/// - Fouls/match: 20 – 24
/// - Yellows/match: 3.4 – 4.3 | Reds/match: 0.12 – 0.18
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct MonteCarloReportV4 {
    pub match_count: usize,
    pub avg_goals_per_match: f32,
    pub avg_shots_per_match: f32,
    pub avg_shots_blocked_per_match: f32,
    pub avg_shots_off_target_per_match: f32,
    pub avg_saves_per_match: f32,
    pub avg_own_goals_per_match: f32,
    pub pass_accuracy_pct: f32,
    pub avg_fouls_per_match: f32,
    pub avg_yellow_cards_per_match: f32,
    pub avg_red_cards_per_match: f32,
    /// Phase 1 read-only attacking funnel diagnostics; exploratory, not realism gates.
    pub avg_possessions_per_match: f32,
    pub avg_final_third_possessions_per_match: f32,
    pub avg_penalty_area_possessions_per_match: f32,
    pub avg_penalty_area_without_shot_per_match: f32,
    pub avg_shot_possessions_per_match: f32,
    pub avg_shots_from_box_per_match: f32,
    pub avg_pass_interceptions_per_match: f32,
    pub avg_pass_misplacements_per_match: f32,
    pub avg_pass_out_of_play_per_match: f32,
    pub avg_first_touch_errors_per_match: f32,
    pub avg_dribble_tackles_per_match: f32,
    pub avg_unclassified_turnovers_per_match: f32,
    pub home_win_rate_pct: f32,
    pub draw_rate_pct: f32,
    pub away_win_rate_pct: f32,
    /// DES v1.4 aggregate timing, event-density, and dead-ball distribution metrics (Section X).
    pub avg_ball_in_play_min: f32,
    pub avg_ball_out_of_play_min: f32,
    pub avg_effective_added_min: f32,
    pub avg_des_steps_per_match: f32,
    pub avg_early_interceptions_per_match: f32,
    pub avg_one_touch_passes_per_match: f32,
    pub goal_celebration_dist: DurationDistributionMs,
    pub throw_in_dist: DurationDistributionMs,
    pub corner_dist: DurationDistributionMs,
    pub elapsed_ms: u128,
    pub matches_per_sec: f32,
    /// Stage 4: per-90-minute player telemetry aggregated by tactical position group.
    #[serde(default)]
    pub position_profiles: Vec<PositionBenchmarkReportV4>,
}

impl MonteCarloReportV4 {
    pub fn position_profile(&self, pos: PositionGroupV4) -> Option<&PositionBenchmarkReportV4> {
        self.position_profiles.iter().find(|p| p.position == pos)
    }

    pub fn format_position_report_table(&self) -> String {
        let mut out = String::from(
            "POS     | Apps | Dist(km) | Touch | Pass(Acc%) | KeyP | Cross | Shot(xG)    | Drib | Tkl | Int | Clr | Aer | Save | Rat
",
        );
        for p in &self.position_profiles {
            out.push_str(&format!(
                "{:<7} | {:>4} | {:>8.2} | {:>5.1} | {:>4.1}({:>4.1}%) | {:>4.2} | {:>5.2} | {:>4.2}({:>4.2}) | {:>4.2} | {:>3.1} | {:>3.1} | {:>3.1} | {:>3.1} | {:>4.2} | {:>4.2}
",
                p.position.as_str(),
                p.player_appearances,
                p.avg_distance_km_per90,
                p.avg_touches_per90,
                p.avg_passes_attempted_per90,
                p.pass_accuracy_pct,
                p.avg_key_passes_per90,
                p.avg_crosses_attempted_per90,
                p.avg_shots_per90,
                p.avg_xg_per90,
                p.avg_dribbles_completed_per90,
                p.avg_tackles_won_per90,
                p.avg_interceptions_per90,
                p.avg_clearances_per90,
                p.avg_aerial_duels_won_per90,
                p.avg_saves_per90,
                p.avg_rating,
            ));
        }
        out
    }
}

/// Runs a parallel `FastBatch` Monte Carlo simulation over `inputs` via Rayon and
/// computes full statistical balance + DES v1.4 timing/distribution + performance throughput metrics.
pub fn run_monte_carlo_v4(inputs: Vec<MatchInputV4>) -> Result<MonteCarloReportV4, V4Error> {
    if inputs.is_empty() {
        return Err(V4Error::InvalidInput("Monte Carlo input batch cannot be empty".into()));
    }
    let start = Instant::now();
    let outcomes = simulate_batch_fast_v4(inputs);
    let elapsed_ms = start.elapsed().as_millis();

    let mut total_goals = 0u64;
    let mut total_shots = 0u64;
    let mut total_blocked = 0u64;
    let mut total_off_target = 0u64;
    let mut total_saves = 0u64;
    let mut total_own_goals = 0u64;
    let mut total_passes_att = 0u64;
    let mut total_passes_comp = 0u64;
    let mut total_fouls = 0u64;
    let mut total_yellows = 0u64;
    let mut total_reds = 0u64;
    let mut possession_funnel = [0u64; 12];
    let mut total_ball_in_play_ms = 0i128;
    let mut total_ball_out_of_play_ms = 0i128;
    let mut total_effective_added_ms = 0i128;
    let mut total_des_steps = 0u64;
    let mut total_early_interceptions = 0u64;
    let mut total_one_touch_passes = 0u64;
    let mut goal_celebration_dists = Vec::new();
    let mut throw_in_dists = Vec::new();
    let mut corner_dists = Vec::new();
    let mut home_wins = 0usize;
    let mut draws = 0usize;
    let mut away_wins = 0usize;
    let mut count = 0usize;
    let mut pos_map: BTreeMap<PositionGroupV4, PositionAccum> = BTreeMap::new();

    for outcome in outcomes {
        let res = outcome?;
        let h = &res.summary.home;
        let a = &res.summary.away;
        total_goals += (h.goals + a.goals) as u64;
        total_shots += (h.shots + a.shots) as u64;
        total_blocked += (h.shots_blocked + a.shots_blocked) as u64;
        total_off_target += (h.shots_off_target + a.shots_off_target) as u64;
        total_saves += (h.saves + a.saves) as u64;
        total_own_goals += (h.own_goals_for + a.own_goals_for) as u64;
        total_passes_att += (h.passes_attempted + a.passes_attempted) as u64;
        total_passes_comp += (h.passes_completed + a.passes_completed) as u64;
        total_fouls += (h.fouls + a.fouls) as u64;
        total_yellows += (h.yellow_cards + a.yellow_cards) as u64;
        total_reds += (h.red_cards + a.red_cards) as u64;
        let diagnostic = res.diagnostics.as_ref().ok_or_else(|| {
            V4Error::InvalidInput("V4 result missing Phase 1 diagnostics".into())
        })?;
        diagnostic.validate_basic().map_err(V4Error::InvalidInput)?;
        for d in [&diagnostic.home, &diagnostic.away] {
            possession_funnel[0] += d.possessions as u64;
            possession_funnel[1] += d.final_third_possessions as u64;
            possession_funnel[2] += d.penalty_area_possessions as u64;
            possession_funnel[3] += d.penalty_area_without_shot as u64;
            possession_funnel[4] += d.possessions_with_shot as u64;
            possession_funnel[5] += d.shots_from_box as u64;
            possession_funnel[6] += d.turnovers.pass_intercepted as u64;
            possession_funnel[7] += d.turnovers.pass_misplaced as u64;
            possession_funnel[8] += d.turnovers.pass_out_of_play as u64;
            possession_funnel[9] += d.turnovers.first_touch_error as u64;
            possession_funnel[10] += d.turnovers.dribble_tackled as u64;
            possession_funnel[11] += d.turnovers.other_unclassified as u64;
        }
        let des = &diagnostic.des;
        total_ball_in_play_ms += des.ball_in_play_ms as i128;
        total_ball_out_of_play_ms += des.ball_out_of_play_ms as i128;
        total_effective_added_ms += (des.announced_added_ms + des.additional_added_ms) as i128;
        total_des_steps = total_des_steps.saturating_add(des.des_steps_total);
        total_early_interceptions += des.early_interceptions_detected as u64;
        total_one_touch_passes += des.one_touch_passes as u64;
        goal_celebration_dists.push(des.dead_ball_distributions.goal_celebration);
        throw_in_dists.push(des.dead_ball_distributions.throw_in);
        corner_dists.push(des.dead_ball_distributions.corner);

        if h.goals > a.goals {
            home_wins += 1;
        } else if h.goals == a.goals {
            draws += 1;
        } else {
            away_wins += 1;
        }
        for p in &res.summary.players {
            let is_gk = p.slot_id.eq_ignore_ascii_case("GK");
            let group = PositionGroupV4::from_slot_id(&p.slot_id, is_gk);
            let acc = pos_map.entry(group).or_default();
            acc.appearances += 1;
            acc.total_seconds += (p.stats.seconds_played.max(60.0)) as f64;
            acc.distance_m += p.distance_m as f64;
            acc.hi_dist_m += p.stats.high_intensity_distance_m as f64;
            acc.sprint_dist_m += p.stats.sprint_distance_m as f64;
            acc.sprints += p.stats.sprints as u64;
            acc.touches += p.stats.touches as u64;
            acc.touches_in_box += p.stats.touches_in_box as u64;
            acc.passes_att += p.stats.passes_attempted as u64;
            acc.passes_comp += p.stats.passes_completed as u64;
            acc.prog_passes += p.stats.progressive_passes as u64;
            acc.key_passes += p.stats.key_passes as u64;
            acc.crosses_att += p.stats.crosses_attempted as u64;
            acc.shots += p.stats.shots as u64;
            acc.shots_on_target += p.stats.shots_on_target as u64;
            acc.xg += p.stats.xg as f64;
            acc.goals += p.goals as u64;
            acc.assists += p.assists as u64;
            acc.dribbles_att += p.stats.dribbles_attempted as u64;
            acc.dribbles_comp += p.stats.dribbles_completed as u64;
            acc.tackles_won += p.stats.tackles_won as u64;
            acc.dribbled_past += p.stats.dribbled_past as u64;
            acc.interceptions += p.stats.interceptions as u64;
            acc.clearances += p.stats.clearances as u64;
            acc.blocks += p.stats.blocks as u64;
            acc.aerials_won += p.stats.aerial_duels_won as u64;
            acc.fouls_committed += p.stats.fouls_committed as u64;
            acc.saves += p.stats.saves as u64;
            acc.rating_sum += p.rating as f64;
        }
        count += 1;
    }

    let position_profiles: Vec<PositionBenchmarkReportV4> = pos_map
        .into_iter()
        .map(|(position, a)| {
            let apps = a.appearances.max(1) as f64;
            let per90_div = (a.total_seconds / 5400.0).max(0.01);
            PositionBenchmarkReportV4 {
                position,
                player_appearances: a.appearances,
                avg_minutes_played: (a.total_seconds / 60.0 / apps) as f32,
                avg_distance_km_per90: (a.distance_m / 1000.0 / per90_div) as f32,
                avg_high_intensity_m_per90: (a.hi_dist_m / per90_div) as f32,
                avg_sprint_m_per90: (a.sprint_dist_m / per90_div) as f32,
                avg_sprints_per90: (a.sprints as f64 / per90_div) as f32,
                avg_touches_per90: (a.touches as f64 / per90_div) as f32,
                avg_touches_in_box_per90: (a.touches_in_box as f64 / per90_div) as f32,
                avg_passes_attempted_per90: (a.passes_att as f64 / per90_div) as f32,
                pass_accuracy_pct: (a.passes_comp as f64 / a.passes_att.max(1) as f64 * 100.0) as f32,
                avg_progressive_passes_per90: (a.prog_passes as f64 / per90_div) as f32,
                avg_key_passes_per90: (a.key_passes as f64 / per90_div) as f32,
                avg_crosses_attempted_per90: (a.crosses_att as f64 / per90_div) as f32,
                avg_shots_per90: (a.shots as f64 / per90_div) as f32,
                avg_shots_on_target_per90: (a.shots_on_target as f64 / per90_div) as f32,
                avg_xg_per90: (a.xg / per90_div) as f32,
                avg_goals_per90: (a.goals as f64 / per90_div) as f32,
                avg_assists_per90: (a.assists as f64 / per90_div) as f32,
                avg_dribbles_attempted_per90: (a.dribbles_att as f64 / per90_div) as f32,
                avg_dribbles_completed_per90: (a.dribbles_comp as f64 / per90_div) as f32,
                avg_tackles_won_per90: (a.tackles_won as f64 / per90_div) as f32,
                avg_dribbled_past_per90: (a.dribbled_past as f64 / per90_div) as f32,
                avg_interceptions_per90: (a.interceptions as f64 / per90_div) as f32,
                avg_clearances_per90: (a.clearances as f64 / per90_div) as f32,
                avg_blocks_per90: (a.blocks as f64 / per90_div) as f32,
                avg_aerial_duels_won_per90: (a.aerials_won as f64 / per90_div) as f32,
                avg_fouls_committed_per90: (a.fouls_committed as f64 / per90_div) as f32,
                avg_saves_per90: (a.saves as f64 / per90_div) as f32,
                avg_rating: (a.rating_sum / apps) as f32,
            }
        })
        .collect();

    let n = count.max(1) as f32;
    let n_f64 = count.max(1) as f64;
    let secs = (elapsed_ms as f32 / 1000.0).max(0.001);

    Ok(MonteCarloReportV4 {
        match_count: count,
        avg_goals_per_match: total_goals as f32 / n,
        avg_shots_per_match: total_shots as f32 / n,
        avg_shots_blocked_per_match: total_blocked as f32 / n,
        avg_shots_off_target_per_match: total_off_target as f32 / n,
        avg_saves_per_match: total_saves as f32 / n,
        avg_own_goals_per_match: total_own_goals as f32 / n,
        pass_accuracy_pct: (total_passes_comp as f32 / total_passes_att.max(1) as f32) * 100.0,
        avg_fouls_per_match: total_fouls as f32 / n,
        avg_yellow_cards_per_match: total_yellows as f32 / n,
        avg_red_cards_per_match: total_reds as f32 / n,
        avg_possessions_per_match: possession_funnel[0] as f32 / n,
        avg_final_third_possessions_per_match: possession_funnel[1] as f32 / n,
        avg_penalty_area_possessions_per_match: possession_funnel[2] as f32 / n,
        avg_penalty_area_without_shot_per_match: possession_funnel[3] as f32 / n,
        avg_shot_possessions_per_match: possession_funnel[4] as f32 / n,
        avg_shots_from_box_per_match: possession_funnel[5] as f32 / n,
        avg_pass_interceptions_per_match: possession_funnel[6] as f32 / n,
        avg_pass_misplacements_per_match: possession_funnel[7] as f32 / n,
        avg_pass_out_of_play_per_match: possession_funnel[8] as f32 / n,
        avg_first_touch_errors_per_match: possession_funnel[9] as f32 / n,
        avg_dribble_tackles_per_match: possession_funnel[10] as f32 / n,
        avg_unclassified_turnovers_per_match: possession_funnel[11] as f32 / n,
        home_win_rate_pct: (home_wins as f32 / n) * 100.0,
        draw_rate_pct: (draws as f32 / n) * 100.0,
        away_win_rate_pct: (away_wins as f32 / n) * 100.0,
        avg_ball_in_play_min: (total_ball_in_play_ms as f64 / 60_000.0 / n_f64) as f32,
        avg_ball_out_of_play_min: (total_ball_out_of_play_ms as f64 / 60_000.0 / n_f64) as f32,
        avg_effective_added_min: (total_effective_added_ms as f64 / 60_000.0 / n_f64) as f32,
        avg_des_steps_per_match: total_des_steps as f32 / n,
        avg_early_interceptions_per_match: total_early_interceptions as f32 / n,
        avg_one_touch_passes_per_match: total_one_touch_passes as f32 / n,
        goal_celebration_dist: DurationDistributionMs::merge_summaries(&goal_celebration_dists),
        throw_in_dist: DurationDistributionMs::merge_summaries(&throw_in_dists),
        corner_dist: DurationDistributionMs::merge_summaries(&corner_dists),
        elapsed_ms,
        matches_per_sec: n / secs,
        position_profiles,
    })
}

/// Verifies the Global Seed-Replay invariant: running a match in `FastBatch` mode
/// (used for global day-processing) and later replaying the exact same immutable
/// `MatchInputV4` snapshot in `FullEvent` mode produces identical score, summary,
/// `event_count`, and `event_timeline_fingerprint`.
pub fn verify_seed_replay_parity(input: MatchInputV4) -> Result<bool, V4Error> {
    let mut fast_inp = input.clone();
    fast_inp.simulation_mode = SimulationMode::FastBatch;
    let mut full_inp = input;
    full_inp.simulation_mode = SimulationMode::FullEvent;

    let fast_res = simulate_v4(fast_inp)?;
    let full_res = simulate_v4(full_inp)?;

    Ok(fast_res.events.is_empty()
        && full_res.events.len() as u32 == full_res.event_count
        && fast_res.event_count == full_res.event_count
        && fast_res.event_timeline_fingerprint == full_res.event_timeline_fingerprint
        && fast_res.summary == full_res.summary)
}
