//! Pure shared contracts. No engine, physics state, JNI or Android dependencies.
pub mod attributes;
pub mod error;
pub mod fingerprints;
pub mod ports;
pub mod spatial;
pub mod units;

pub mod team_instructions;
pub mod tactical_phase;

pub mod rule_types;

pub mod event_types;

pub mod decision_observation;

pub mod cm0102;
pub use cm0102::Cm0102PlayerAttributes;

pub mod cm0102_tactics;
pub use cm0102_tactics::{Cm0102TacticInput, Cm0102TeamInstructions};
