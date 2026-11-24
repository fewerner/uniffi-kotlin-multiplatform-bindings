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

#[cfg(test)]
mod test {
    use super::*;
    use walrus::{ExportItem, Module, RefType};

    fn staged(module: &mut Module) -> Module {
        let dir = camino_tempdir();
        let input = dir.join("in.wasm");
        let output = dir.join("out.wasm");
        fs::write(&input, module.emit_wasm()).unwrap();
        stage_wasm(&input, &output).unwrap();
        Module::from_file(output.as_std_path()).unwrap()
    }

    fn camino_tempdir() -> camino::Utf8PathBuf {
        let dir = std::env::temp_dir().join(format!(
            "oxikt-stage-wasm-{}-{:?}",
            std::process::id(),
            std::thread::current().id()
        ));
        std::fs::create_dir_all(&dir).unwrap();
        camino::Utf8PathBuf::from_path_buf(dir).unwrap()
    }

    #[test]
    fn the_function_table_is_exported_without_a_maximum() {
        let mut module = Module::default();
        module.tables.add_local(false, 1, Some(1), RefType::FUNCREF);

        let staged = staged(&mut module);

        let table = staged.tables.main_function_table().unwrap().unwrap();
        assert_eq!(staged.tables.get(table).maximum, None);
        let export = staged
            .exports
            .iter()
            .find(|e| e.name == TABLE_EXPORT)
            .unwrap();
        assert!(matches!(export.item, ExportItem::Table(t) if t == table));
    }

    #[test]
    fn an_exported_table_is_not_exported_twice() {
        let mut module = Module::default();
        let table = module.tables.add_local(false, 1, None, RefType::FUNCREF);
        module.exports.add(TABLE_EXPORT, table);

        let staged = staged(&mut module);

        assert_eq!(
            staged
                .exports
                .iter()
                .filter(|e| e.name == TABLE_EXPORT)
                .count(),
            1
        );
    }

    #[test]
    fn a_module_without_a_function_table_is_left_alone() {
        let mut module = Module::default();

        let staged = staged(&mut module);

        assert!(staged.tables.main_function_table().unwrap().is_none());
        assert_eq!(staged.exports.iter().count(), 0);
    }
}
