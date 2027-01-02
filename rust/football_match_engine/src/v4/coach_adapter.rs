//! Coach evaluation adapter preserving evaluation and commit order.
use crate::clock::Period;
use crate::contracts::MatchInputV4;
use crate::v4::ai_manager::AiManagerPlanV4;
use crate::v4::ball_play::EmittedPlayEvent;
use crate::v4::rules::PendingSubstitutionItem;
use crate::v4::state::MatchStateV4;

pub(crate) fn plan_ai_managers(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
    effective_period: Period,
    pending_subs: &[PendingSubstitutionItem],
) -> AiManagerPlanV4 {
    crate::v4::ai_manager::plan_ai_managers(state, input, effective_period, pending_subs)
}

#[allow(dead_code)]
pub(crate) fn evaluate_ai_managers(
    state: &mut MatchStateV4,
    input: &MatchInputV4,
) -> Vec<EmittedPlayEvent> {
    crate::v4::ai_manager::evaluate_ai_managers(state, input)
}
