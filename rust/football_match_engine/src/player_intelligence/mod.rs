//! Player Intelligence 4.0: compatibility re-export surface.
//! Pure policy lives in the `player_intelligence` crate; engine-side adapters live in `v4::pi_adapter`.
mod intent;
mod off_ball;
mod defensive;
mod support;
mod timing;
mod version;
mod utility;
mod on_ball;

pub(crate) use crate::v4::pi_adapter::pass_forecast;
pub(crate) use crate::v4::pi_adapter::tackle::evaluate_tackle;
pub(crate) use defensive::{assign_defense, assign_defense_with_tight_marking, DefensiveRole, DefenderObservation, DefensiveIntent};
pub(crate) use support::{
    ObservedPlayer, SupportObservation, select_coordinated_support_target, count_open_outlets,
};
pub(crate) use on_ball::carry_target;

pub use crate::v4::pi_adapter::decision::{
    perceive_evaluate_and_decide, perceive_evaluate_and_decide_des,
};
pub(crate) use crate::v4::pi_adapter::decision::{observe_pass_risk, reconsider_short_pass};
#[cfg(test)]
pub(crate) use crate::v4::pi_adapter::decision::decision_uncertainty;
pub use crate::v4::pi_adapter::goalkeeper::choose_gk_distribution;
pub use intent::{CandidateOption, CarryIntentV4, DecisionPlanV4, PassKindV4, PlannedActionV4};
pub use off_ball::{select_movement_target, MovementObservation};
pub use timing::evaluate_one_touch_intent;
pub use version::{PI_MODULE_VERSION, PI_POLICY_ID, PI_BASELINE_COMMIT};
