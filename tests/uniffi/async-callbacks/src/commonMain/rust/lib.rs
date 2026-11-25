/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at http://mozilla.org/MPL/2.0/. */

//! Async methods of a trait implemented in Kotlin, which Rust awaits.
//!
//! Unlike the `futures` fixture, this needs no async runtime, so it runs on wasm too.

// Links the helper crate, whose allocator the wasm player calls, though nothing here uses it.
#[cfg(target_arch = "wasm32")]
extern crate uniffi_runtime_wasm as _;

use std::sync::Arc;

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum StoreError {
    #[error("no value for {key}")]
    NotFound { key: String },
    #[error("unexpected error")]
    Unexpected,
}

impl From<uniffi::UnexpectedUniFFICallbackError> for StoreError {
    fn from(_: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Unexpected
    }
}

/// A key-value store, implemented in Kotlin.
///
/// On wasm, UniFFI implements foreign traits with futures that aren't `Send`, since everything
/// runs on one thread, so the trait mustn't require them to be.
#[uniffi::export(with_foreign)]
#[cfg_attr(not(target_arch = "wasm32"), async_trait::async_trait)]
#[cfg_attr(target_arch = "wasm32", async_trait::async_trait(?Send))]
pub trait Store: Send + Sync {
    async fn get(&self, key: String) -> Result<String, StoreError>;
    async fn put(&self, key: String, value: String);
    async fn count(&self) -> u64;
}

/// The value the store has for `key`.
#[uniffi::export]
async fn fetch(store: Arc<dyn Store>, key: String) -> Result<String, StoreError> {
    store.get(key).await
}

/// Stores `value` for `key`, and returns how many values the store has afterwards.
#[uniffi::export]
async fn put_then_count(store: Arc<dyn Store>, key: String, value: String) -> u64 {
    store.put(key, value).await;
    store.count().await
}

uniffi::setup_scaffolding!("async_callbacks");
