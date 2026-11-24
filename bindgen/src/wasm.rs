//! Preparing a crate's `.wasm` for the wasm player.

use anyhow::{Context, Result};
use camino::Utf8Path;
use fs_err as fs;

/// The name the player looks the function table up by.
const TABLE_EXPORT: &str = "__indirect_function_table";

/// Writes the `.wasm` at `input` to `output`, ready for the player.
///
/// The player installs its callback trampolines in the module's function table, so the table has
/// to be exported, without an upper bound. `wasm-ld` does that given `--export-table
/// --growable-table`, but link arguments belong to the cdylib's own link step, where neither a
/// dependency nor the plugin can add them without overriding the crate's own `RUSTFLAGS`. And a
/// prebuilt library was linked by someone else entirely. So the table is exported afterwards.
///
/// A module without a function table makes no indirect calls, so it can't call back into JS, and
/// is left as it is.
pub fn stage_wasm(input: &Utf8Path, output: &Utf8Path) -> Result<()> {
    let mut module = walrus::Module::from_file(input.as_std_path())
        .with_context(|| format!("failed to read {input}"))?;

    if let Some(table) = module.tables.main_function_table()? {
        // Dropping the upper bound only widens what the table accepts, so it cannot invalidate
        // the element segments that initialize it.
        module.tables.get_mut(table).maximum = None;
        if !module.exports.iter().any(|e| e.name == TABLE_EXPORT) {
            module.exports.add(TABLE_EXPORT, table);
        }
    }

    fs::write(output, module.emit_wasm()).with_context(|| format!("failed to write {output}"))?;
    Ok(())
}

