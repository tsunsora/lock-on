//! Catalog, deck and exchange formats used by both clients.

pub mod abilities;
pub mod catalog_format;
pub mod lists;
pub mod model;
pub mod poster_data;
pub mod practice;
pub mod revision_fingerprint;
pub mod rules;
pub mod transfer;

#[cfg(test)]
const SAMPLE: &str = include_str!("../../assets/sample-catalog.json");
