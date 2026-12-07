/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

//! A crate generated with `async_delivery`, where every call into Rust suspends.
//!
//! Most of it is synchronous in Rust, which is the case `async_delivery` changes.

// Links the helper crate, whose allocator the wasm player calls, though nothing here uses it.
#[cfg(target_arch = "wasm32")]
extern crate uniffi_runtime_wasm as _;

use std::sync::{
    atomic::{AtomicU32, Ordering},
    Arc,
};

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MathError {
    #[error("division by zero")]
    DivisionByZero,
    #[error("not a number: {text}")]
    NotANumber { text: String },
}

#[uniffi::export]
fn add(a: u32, b: u32) -> u32 {
    a + b
}

#[uniffi::export]
fn checked_div(a: u32, b: u32) -> Result<u32, MathError> {
    a.checked_div(b).ok_or(MathError::DivisionByZero)
}

/// A counter, with a synchronous primary constructor.
#[derive(uniffi::Object)]
pub struct Counter {
    value: AtomicU32,
}

#[uniffi::export]
impl Counter {
    #[uniffi::constructor]
    fn new(start: u32) -> Self {
        Self {
            value: AtomicU32::new(start),
        }
    }

    #[uniffi::constructor]
    fn parse(text: String) -> Result<Arc<Self>, MathError> {
        let start = text.parse().map_err(|_| MathError::NotANumber { text })?;
        Ok(Arc::new(Self::new(start)))
    }

    /// Increments the counter and returns the new value.
    fn increment(&self) -> u32 {
        self.value.fetch_add(1, Ordering::SeqCst) + 1
    }

    async fn value(&self) -> u32 {
        self.value.load(Ordering::SeqCst)
    }
}

/// An object whose primary constructor is async in Rust.
#[derive(uniffi::Object)]
pub struct Later {
    value: u32,
}

#[uniffi::export]
impl Later {
    #[uniffi::constructor]
    async fn new(value: u32) -> Self {
        Self { value }
    }

    fn value(&self) -> u32 {
        self.value
    }
}

/// An object with uniffi trait exports.
#[derive(Debug, PartialEq, Eq, Hash, PartialOrd, Ord, uniffi::Object)]
#[uniffi::export(Display, Eq, Hash, Ord)]
pub struct Label {
    text: String,
}

#[uniffi::export]
impl Label {
    #[uniffi::constructor]
    fn new(text: String) -> Self {
        Self { text }
    }
}

impl std::fmt::Display for Label {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "Label({})", self.text)
    }
}

/// A record with a method and uniffi trait exports.
#[derive(Debug, PartialEq, Eq, PartialOrd, Ord, uniffi::Record)]
#[uniffi::export(Display, Eq, Ord)]
pub struct Point {
    pub x: i32,
    pub y: i32,
}

#[uniffi::export]
impl Point {
    fn length_squared(&self) -> i32 {
        self.x * self.x + self.y * self.y
    }
}

impl std::fmt::Display for Point {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(f, "({}, {})", self.x, self.y)
    }
}

/// A trait implemented in Kotlin. `async_delivery` needs its methods to be async.
#[uniffi::export(with_foreign)]
#[cfg_attr(not(target_arch = "wasm32"), async_trait::async_trait)]
#[cfg_attr(target_arch = "wasm32", async_trait::async_trait(?Send))]
pub trait Doubler: Send + Sync {
    async fn double(&self, value: u32) -> u32;
}

#[uniffi::export]
async fn double_with(doubler: Arc<dyn Doubler>, value: u32) -> u32 {
    doubler.double(value).await
}

uniffi::setup_scaffolding!("async_delivery");
