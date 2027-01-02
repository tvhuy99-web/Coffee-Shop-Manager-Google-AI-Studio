// Engine-owned transition implementation; included in session.rs.
impl MatchSessionV4 {
    /// Proportionally credits elapsed compensable stoppage time if a dead-ball phase is active
    /// when added time is announced or period-end is checked, preventing lost stoppage without double counting.
    fn credit_ongoing_dead_ball_compensable_ms(&mut self) {
        let now_ms = self.state.des_clock.sim_time_ms;
        let credit = if let Some(db) = self.state.dead_ball.as_mut() {
            if db.phase_compensable_ms > 0 && db.phase_ends_at_ms > db.phase_started_at_ms {
                let total = (db.phase_ends_at_ms - db.phase_started_at_ms).max(1);
                let elapsed = now_ms.saturating_sub(db.phase_started_at_ms).clamp(0, total);
                let accrued = ((db.phase_compensable_ms as i128 * elapsed as i128) / total as i128) as i64;
                let take = accrued.saturating_sub(db.phase_compensable_credited_ms).max(0);
                db.phase_compensable_credited_ms = db.phase_compensable_credited_ms.saturating_add(take);
                take
            } else {
                0
            }
        } else {
            0
        };
        if credit > 0 {
            self.state.des_clock.record_compensable_lost_ms(credit);
            self.state.sync_legacy_clock();
            self.sync_stage_from_clock();
        }
    }

    fn handle_announce_added_time(
        &mut self,
        period: Period,
        auto_advance_breaks: bool,
    ) -> Result<(), V4Error> {
        self.credit_ongoing_dead_ball_compensable_ms();
        if !self.state.des_clock.added_time_locked {
            let rounded_ms = self
                .ruleset
                .round_announced_added_time_ms(self.state.des_clock.compensable_lost_ms);
            let announced_ms = self.state.des_clock.lock_announced_added_ms(rounded_ms);
            self.state.sync_legacy_clock();
            self.sync_stage_from_clock();

            if announced_ms > 0 {
                let mut meta = EventMetadataV4::default();
                meta.extra
                    .insert("addedSeconds".into(), (announced_ms / 1000).to_string());
                meta.extra
                    .insert("addedMs".into(), announced_ms.to_string());
                self.emit(
                    EventTypeV4::AddedTimeAnnounced,
                    HighlightTier::None,
                    None,
                    None,
                    None,
                    None,
                    meta,
                );
            }
        }

        let target_ms = self
            .state
            .des_clock
            .period_started_at_ms
            .saturating_add(self.state.des_clock.period_target_ms());
        let now_ms = self.state.des_clock.sim_time_ms;
        if target_ms <= now_ms {
            self.handle_check_period_end(period, auto_advance_breaks)?;
        } else {
            self.scheduler
                .schedule(
                    target_ms,
                    EventPriority::PeriodBoundary,
                    CancellationScope::PeriodScoped,
                    DesEventPayload::CheckPeriodEnd { period },
                )
                .map_err(|e| V4Error::InvalidClock(e.into()))?;
        }
        Ok(())
    }

    fn handle_check_period_end(
        &mut self,
        period: Period,
        auto_advance_breaks: bool,
    ) -> Result<(), V4Error> {
        self.credit_ongoing_dead_ball_compensable_ms();
        // Dynamically read `effective_added_ms()` (no static added_target lock!).
        let dynamic_target_elapsed = self.state.des_clock.period_target_ms();
        let elapsed_now = self.state.des_clock.period_elapsed_ms;
        let now_ms = self.state.des_clock.sim_time_ms;

        if elapsed_now < dynamic_target_elapsed {
            let next_check_ms = self
                .state
                .des_clock
                .period_started_at_ms
                .saturating_add(dynamic_target_elapsed);
            self.scheduler
                .schedule(
                    next_check_ms.max(now_ms.saturating_add(1)),
                    EventPriority::PeriodBoundary,
                    CancellationScope::PeriodScoped,
                    DesEventPayload::CheckPeriodEnd { period },
                )
                .map_err(|e| V4Error::InvalidClock(e.into()))?;
            return Ok(());
        }

        // Law 7: never blow whistle during an awarded penalty kick, or an active dangerous attack
        // under `HalfEndPolicy::AllowAttackCompletion` (bounded by watchdog).
        let penalty_active = matches!(
            self.state.dead_ball.as_ref().map(|d| d.kind),
            Some(DeadBallKind::PenaltyKick)
        );
        let dangerous_attack = self.ruleset.half_end_policy == HalfEndPolicy::AllowAttackCompletion
            && self.state.dead_ball.is_none()
            && is_in_attacking_penalty_box(self.possession_side, self.state.ball.pos.xy())
            && elapsed_now < dynamic_target_elapsed.saturating_add(15_000);

        if penalty_active || dangerous_attack {
            let defer_ms = now_ms.saturating_add(3_000);
            self.scheduler
                .schedule(
                    defer_ms,
                    EventPriority::PeriodBoundary,
                    CancellationScope::PeriodScoped,
                    DesEventPayload::CheckPeriodEnd { period },
                )
                .map_err(|e| V4Error::InvalidClock(e.into()))?;
            return Ok(());
        }

        self.complete_current_half(period, auto_advance_breaks)
    }

    fn handle_tactical_command_effective(&mut self, command_index: usize, side: TeamSideV4) {
        let Some(entry) = self.pending_tactical_commands.get_mut(command_index) else {
            return;
        };
        if entry.status != CommandLifecycleStatus::Scheduled || entry.side != side {
            return;
        }
        let now_ms = self.state.des_clock.sim_time_ms;
        let cmd_id = entry.command_id;
        let instructions = entry.instructions.clone();
        entry.status = CommandLifecycleStatus::Applied;
        entry.actual_effective_sim_time_ms = Some(now_ms);

        for rec in &mut self.command_timeline {
            if rec.command_id == cmd_id {
                rec.status = CommandLifecycleStatus::Applied;
                rec.actual_effective_sim_time_ms = Some(now_ms);
            }
        }

        self.apply_tactical_instructions_now(side, instructions, "USER_TACTICS_UPDATE");
    }

    fn apply_tactical_instructions_now(
        &mut self,
        side: TeamSideV4,
        instructions: TeamInstructionsV4,
        cause: &str,
    ) {
        let high_line = instructions.line_height >= 68;
        let wasting = instructions.time_wasting >= 55;
        *self.state.active_instructions_mut(side) = instructions;
        let ball_pos = self.state.ball.pos;
        self.emit(
            EventTypeV4::TacticalPhaseChanged,
            HighlightTier::None,
            None,
            Some(side),
            None,
            None,
            EventMetadataV4 {
                high_defensive_line: if high_line { Some(true) } else { None },
                time_wasting: if wasting { Some(true) } else { None },
                cause: Some(cause.into()),
                ..EventMetadataV4::default()
            },
        );
        self.state.ball.pos = ball_pos;
    }

    fn run_ai_manager_evaluation(&mut self) {
        let now_ms = self.state.des_clock.sim_time_ms;
        let effective_period = self.effective_rules_period();
        let plan = plan_ai_managers(
            &mut self.state,
            &self.input,
            effective_period,
            &self.pending_substitutions,
        );
        if !plan.tactical_events.is_empty() {
            let poss = self.possession_side;
            self.flush_play_events(plan.tactical_events, poss);
        }
        for sub in plan.substitutions {
            self.pending_substitutions.push(PendingSubstitutionItem {
                command_id: 0,
                side: sub.side,
                origin: CommandOrigin::AiManager,
                player_out_id: sub.player_out_id,
                player_in_id: sub.player_in_id,
                accepted_sim_time_ms: now_ms,
                status: CommandLifecycleStatus::QueuedForDeadBall,
                cause: Some(sub.cause.to_string()),
                rejection_reason: None,
            });
        }
    }

    fn handle_ai_manager_check(&mut self, period: Period) -> Result<(), V4Error> {
        let now_ms = self.state.des_clock.sim_time_ms;
        self.state.last_ai_eval_second = (now_ms / 1000) as i32;

        // Apply AI tactical adaptations immediately; queue AI substitutions for the next
        // dead-ball stoppage so on-pitch rosters never mutate mid-play.
        self.run_ai_manager_evaluation();

        // Schedule next periodic AI manager evaluation (+300_000 ms) if still within period.
        let period_end_est = self
            .state
            .des_clock
            .period_started_at_ms
            .saturating_add(self.state.des_clock.period_target_ms());
        let next_ai_ms = now_ms.saturating_add(300_000);
        if next_ai_ms < period_end_est {
            let _ = self.scheduler.schedule(
                next_ai_ms,
                EventPriority::TacticalAndCommand,
                CancellationScope::PeriodScoped,
                DesEventPayload::AiManagerCheck {
                    side: TeamSideV4::Home,
                },
            );
        }
        let _ = period;
        Ok(())
    }

    fn open_dead_ball(
        &mut self,
        kind: DeadBallKind,
        restart_side: TeamSideV4,
        restart_spot: Vec3,
        has_injury: bool,
        has_discipline_review: bool,
    ) -> Result<(), V4Error> {
        self.scheduler.invalidate_live_play();

        let now_ms = self.state.des_clock.sim_time_ms;
        let has_pending_subs = self.has_pending_substitutions();
        let initial_phase = initial_dead_ball_phase(
            kind,
            has_injury,
            has_discipline_review,
            has_pending_subs,
        );
        let pending_count = self.count_pending_substitutions();
        let goal_diff = self.goal_diff_for(restart_side);
        let tw = self.state.active_instructions(restart_side).time_wasting;
        let ref_strict = self.input.referee_profile.strictness;

        let (phase_dur_ms, comp_ms) = estimate_dead_ball_phase_ms(
            &self.input.timing_model,
            kind,
            initial_phase,
            goal_diff,
            now_ms,
            tw,
            ref_strict,
            pending_count,
            &mut self.rng,
        );

        let db = DeadBallState::new(
            kind,
            initial_phase,
            restart_side,
            restart_spot.clamp_to_pitch(),
            now_ms,
            phase_dur_ms,
            comp_ms,
        );
        let phase_end_ms = db.phase_ends_at_ms;
        self.state.ball.pos = db.restart_spot;
        self.state.ball.vel = Vec3::default();
        self.state.ball.control = BallControlState::DeadBall;
        self.pending_flight = None;
        self.pending_decision = None;
        self.pending_carry = None;
        self.state.dead_ball = Some(db);

        self.scheduler
            .schedule(
                phase_end_ms,
                EventPriority::DeadBallAndSubstitution,
                CancellationScope::PeriodScoped,
                DesEventPayload::DeadBallPhaseComplete {
                    phase_tag: format!("{:?}::{:?}", kind, initial_phase),
                },
            )
            .map_err(|e| V4Error::InvalidClock(e.into()))?;

        Ok(())
    }

    fn handle_dead_ball_phase_complete(&mut self, dt_ms: i64) -> Result<(), V4Error> {
        let Some(db_snapshot) = self.state.dead_ball.clone() else {
            return Ok(());
        };
        let _ = dt_ms;
        let now_ms = self.state.des_clock.sim_time_ms;

        // Record compensable lost time accrued in this completed phase now that
        // `advance_ms(dt_ms, false)` has added the phase duration to `ball_out_of_play_ms`.
        let prev_comp_ms = db_snapshot.phase_compensable_ms.saturating_sub(db_snapshot.phase_compensable_credited_ms);
        if prev_comp_ms > 0 {
            self.state.des_clock.record_compensable_lost_ms(prev_comp_ms);
            self.state.sync_legacy_clock();
            self.sync_stage_from_clock();
        }

        // Execute queued substitutions upon completing `ProcessingSubstitutions`.
        if db_snapshot.phase == DeadBallPhase::ProcessingSubstitutions {
            self.flush_pending_substitutions();
        }

        let has_pending_subs = self.has_pending_substitutions();
        let next_phase = next_dead_ball_phase(&db_snapshot, has_pending_subs, false, false);

        if let Some(next_p) = next_phase {
            let pending_count = self.count_pending_substitutions();
            let goal_diff = self.goal_diff_for(db_snapshot.restart_side);
            let tw = self
                .state
                .active_instructions(db_snapshot.restart_side)
                .time_wasting;
            let ref_strict = self.input.referee_profile.strictness;

            let (next_dur_ms, next_comp_ms) = estimate_dead_ball_phase_ms(
                &self.input.timing_model,
                db_snapshot.kind,
                next_p,
                goal_diff,
                now_ms,
                tw,
                ref_strict,
                pending_count,
                &mut self.rng,
            );

            if let Some(db) = self.state.dead_ball.as_mut() {
                db.advance_to(next_p, now_ms, next_dur_ms, next_comp_ms);
                let phase_end_ms = db.phase_ends_at_ms;
                let kind = db.kind;
                self.scheduler
                    .schedule(
                        phase_end_ms,
                        EventPriority::DeadBallAndSubstitution,
                        CancellationScope::PeriodScoped,
                        DesEventPayload::DeadBallPhaseComplete {
                            phase_tag: format!("{:?}::{:?}", kind, next_p),
                        },
                    )
                    .map_err(|e| V4Error::InvalidClock(e.into()))?;
            }
            return Ok(());
        }

        // Dead ball completed! Record total duration diagnostics & compensable lost time
        // for the initial phase if not yet counted.
        let total_db_ms = now_ms.saturating_sub(db_snapshot.started_at_ms).max(0);
        if let Some(diag_kind) = map_dead_ball_diag_kind(db_snapshot.kind) {
            self.diagnostics
                .record_dead_ball_duration(diag_kind, total_db_ms);
        }
        // Clear dead ball and execute the actual restart.
        self.state.dead_ball = None;
        self.execute_dead_ball_restart(db_snapshot)?;
        Ok(())
    }

    fn execute_dead_ball_restart(&mut self, db: DeadBallState) -> Result<(), V4Error> {
        let now_ms = self.state.des_clock.sim_time_ms;
        let restart_side = db.restart_side;
        let def_side = restart_side.opposite();

        match db.kind {
            DeadBallKind::GoalCelebration | DeadBallKind::Kickoff => {
                let kicker_idx = self.restart_after_goal_kickoff(restart_side);
                self.schedule_next_decision(kicker_idx, restart_side, now_ms, false)?;
            }
            DeadBallKind::Corner => {
                let corner_out =
                    execute_corner_v4(&mut self.state, &self.input, restart_side, &mut self.rng);
                let scored = corner_out
                    .events
                    .iter()
                    .any(|e| matches!(e.kind, EventTypeV4::Goal | EventTypeV4::OwnGoal));
                self.flush_play_events(corner_out.events, restart_side);
                if scored {
                    shift_momentum(&mut self.state, restart_side, 0.35);
                    self.open_dead_ball(
                        DeadBallKind::GoalCelebration,
                        def_side,
                        Vec3::center_spot(),
                        false,
                        false,
                    )?;
                } else {
                    self.possession_side = corner_out.next_side;
                    self.carrier_idx = corner_out.next_carrier_idx;
                    self.ensure_valid_carrier();
                    self.schedule_next_decision(self.carrier_idx, self.possession_side, now_ms, false)?;
                }
            }
            DeadBallKind::PenaltyKick => {
                let sp_out = execute_penalty_kick_v4_with_rules(
                    &mut self.state,
                    &self.input,
                    restart_side,
                    self.ruleset.allow_penalty_rebound,
                    &mut self.rng,
                );
                let scored = sp_out
                    .events
                    .iter()
                    .any(|e| matches!(e.kind, EventTypeV4::Goal | EventTypeV4::OwnGoal));
                self.flush_play_events(sp_out.events, restart_side);
                if scored {
                    shift_momentum(&mut self.state, restart_side, 0.35);
                    self.open_dead_ball(
                        DeadBallKind::GoalCelebration,
                        def_side,
                        Vec3::center_spot(),
                        false,
                        false,
                    )?;
                } else {
                    self.possession_side = sp_out.next_side;
                    self.carrier_idx = sp_out.next_carrier_idx;
                    self.ensure_valid_carrier();
                    let one_touch = self.state.ball.control == BallControlState::Loose;
                    self.schedule_next_decision(
                        self.carrier_idx,
                        self.possession_side,
                        now_ms,
                        one_touch,
                    )?;
                }
            }
            DeadBallKind::DirectFreeKick
            | DeadBallKind::IndirectFreeKick
            | DeadBallKind::QuickFreeKick => {
                let sp_out = execute_free_kick_v4(
                    &mut self.state,
                    &self.input,
                    restart_side,
                    db.restart_spot.xy(),
                    &mut self.rng,
                );
                let scored = sp_out
                    .events
                    .iter()
                    .any(|e| matches!(e.kind, EventTypeV4::Goal | EventTypeV4::OwnGoal));
                self.flush_play_events(sp_out.events, restart_side);
                if scored {
                    shift_momentum(&mut self.state, restart_side, 0.35);
                    self.open_dead_ball(
                        DeadBallKind::GoalCelebration,
                        def_side,
                        Vec3::center_spot(),
                        false,
                        false,
                    )?;
                } else {
                    self.possession_side = sp_out.next_side;
                    self.carrier_idx = sp_out.next_carrier_idx;
                    self.ensure_valid_carrier();
                    self.schedule_next_decision(self.carrier_idx, self.possession_side, now_ms, false)?;
                }
            }
            DeadBallKind::ThrowIn
            | DeadBallKind::GoalKick
            | DeadBallKind::Offside
            | DeadBallKind::InjuryStoppage
            | DeadBallKind::SubstitutionWindow => {
                self.possession_side = restart_side;
                self.carrier_idx = if db.kind == DeadBallKind::GoalKick {
                    self.find_goalkeeper_index(restart_side)
                } else {
                    self.pick_outfield_index(restart_side)
                };
                self.ensure_valid_carrier();
                let cid = self.state.players[self.carrier_idx].player_id.clone();
                self.state.ball.pos = db.restart_spot.clamp_to_pitch();
                self.state.ball.control = BallControlState::Controlled;
                self.state.ball.owner_side = Some(restart_side);
                self.state.ball.owner_player_id = Some(cid);
                self.schedule_next_decision(self.carrier_idx, restart_side, now_ms, false)?;
            }
        }
        Ok(())
    }

    fn flush_pending_substitutions(&mut self) {
        let now_ms = self.state.des_clock.sim_time_ms;
        let effective_period = self.effective_rules_period();
        let max_subs = self.ruleset.max_substitutions_for_period(effective_period) as usize;
        let max_windows = self.ruleset.max_in_play_sub_windows_for_period(effective_period);

        for side in [TeamSideV4::Home, TeamSideV4::Away] {
            let queued_indices: Vec<usize> = self
                .pending_substitutions
                .iter()
                .enumerate()
                .filter(|(_, item)| {
                    item.side == side && item.status == CommandLifecycleStatus::QueuedForDeadBall
                })
                .map(|(i, _)| i)
                .collect();
            if queued_indices.is_empty() {
                continue;
            }

            let team_snap = match side {
                TeamSideV4::Home => &self.input.home_team,
                TeamSideV4::Away => &self.input.away_team,
            };
            let used_subs = self.state.team_state(side).substitutions_used as usize;
            let windows_used = self.state.team_state(side).substitution_windows_used;

            // Validate each queued item individually so one newly-ineligible player
            // (e.g. sent off before the stoppage) does not cancel unrelated valid subs.
            let mut valid_indices: Vec<usize> = Vec::new();
            let mut seen_out: std::collections::HashSet<String> = std::collections::HashSet::new();
            let mut seen_in: std::collections::HashSet<String> = std::collections::HashSet::new();
            let mut rejected_cmd_ids: Vec<u64> = Vec::new();

            for idx in queued_indices {
                let (out_id, in_id, cmd_id) = {
                    let item = &self.pending_substitutions[idx];
                    (
                        item.player_out_id.clone(),
                        item.player_in_id.clone(),
                        item.command_id,
                    )
                };
                let rejection: Option<&'static str> = if windows_used >= max_windows {
                    Some("substitution window limit reached")
                } else if used_subs + valid_indices.len() >= max_subs {
                    Some("substitution limit reached")
                } else if out_id == in_id
                    || seen_out.contains(&out_id)
                    || seen_in.contains(&in_id)
                    || seen_in.contains(&out_id)
                    || seen_out.contains(&in_id)
                {
                    Some("duplicate or self-referential substitution")
                } else if !self.state.players.iter().any(|p| {
                    p.side == side && p.player_id == out_id && p.on_pitch && !p.sent_off
                }) {
                    Some("outgoing player no longer active on pitch")
                } else if self.state.players.iter().any(|p| p.player_id == in_id) {
                    Some("incoming player already played")
                } else if !team_snap
                    .bench
                    .iter()
                    .any(|p| p.player_id == in_id && !p.injured && p.eligible)
                {
                    Some("incoming player no longer available on bench")
                } else {
                    None
                };

                if let Some(reason) = rejection {
                    let item = &mut self.pending_substitutions[idx];
                    item.status = CommandLifecycleStatus::Rejected;
                    item.rejection_reason = Some(reason.to_string());
                    if cmd_id != 0 {
                        rejected_cmd_ids.push(cmd_id);
                    }
                } else {
                    seen_out.insert(out_id);
                    seen_in.insert(in_id);
                    valid_indices.push(idx);
                }
            }

            let mut applied_cmd_ids: Vec<u64> = Vec::new();
            if !valid_indices.is_empty() {
                let owned_specs: Vec<(String, String, String)> = valid_indices
                    .iter()
                    .map(|&idx| {
                        let item = &self.pending_substitutions[idx];
                        let cause = item
                            .cause
                            .clone()
                            .unwrap_or_else(|| "USER_MANUAL_SUB".to_string());
                        (
                            item.player_out_id.clone(),
                            item.player_in_id.clone(),
                            cause,
                        )
                    })
                    .collect();
                let borrowed_specs: Vec<(&str, &str, &str)> = owned_specs
                    .iter()
                    .map(|(o, i, c)| (o.as_str(), i.as_str(), c.as_str()))
                    .collect();

                match apply_substitution_group_with_causes(
                    &mut self.state,
                    &self.input,
                    side,
                    &borrowed_specs,
                    false,
                    effective_period,
                ) {
                    Ok(events) => {
                        let poss = self.possession_side;
                        self.flush_play_events(events, poss);
                        self.ensure_valid_carrier();
                        for &idx in &valid_indices {
                            let item = &mut self.pending_substitutions[idx];
                            item.status = CommandLifecycleStatus::Applied;
                            if item.command_id != 0 {
                                applied_cmd_ids.push(item.command_id);
                            }
                        }
                    }
                    Err(err_reason) => {
                        for &idx in &valid_indices {
                            let item = &mut self.pending_substitutions[idx];
                            item.status = CommandLifecycleStatus::Rejected;
                            item.rejection_reason = Some(err_reason.to_string());
                            if item.command_id != 0 {
                                rejected_cmd_ids.push(item.command_id);
                            }
                        }
                    }
                }
            }

            for rec in &mut self.command_timeline {
                if applied_cmd_ids.contains(&rec.command_id) {
                    rec.status = CommandLifecycleStatus::Applied;
                    rec.actual_effective_sim_time_ms = Some(now_ms);
                } else if rejected_cmd_ids.contains(&rec.command_id) {
                    rec.status = CommandLifecycleStatus::Rejected;
                }
            }
        }
    }
}
