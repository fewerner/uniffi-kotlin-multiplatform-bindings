//! Preparing a crate's `.wasm` for the wasm player.

use std::process::Command;

use anyhow::{bail, Context, Result};
use camino::Utf8Path;
use fs_err as fs;

/// The name the player looks the function table up by.
const TABLE_EXPORT: &str = "__indirect_function_table";

/// The import module of a `.wasm` that `wasm-bindgen` still has to rewrite.
const WASM_BINDGEN_PLACEHOLDER: &str = "__wbindgen_placeholder__";

/// Overrides the `wasm-bindgen` on `PATH`.
const WASM_BINDGEN_ENV: &str = "OXIKT_WASM_BINDGEN";

/// Writes the `.wasm` at `input` to `output`, ready for the player.
///
/// A crate that uses `wasm-bindgen`, directly or through `js-sys` or `web-sys`, links imports
/// against a placeholder that only the `wasm-bindgen` CLI resolves. So such a module is rewritten
/// with it first, which also writes the JS glue the imports end up in, as `<stem>_bg.js` next to
/// `output`. The app hands that module to `uniffiOpenWasm`.
///
/// The player installs its callback trampolines in the module's function table, so the table has
/// to be exported, without an upper bound. `wasm-ld` does that given `--export-table
/// --growable-table`, but link arguments belong to the cdylib's own link step, where neither a
/// dependency nor the plugin can add them without overriding the crate's own `RUSTFLAGS`. And a
/// prebuilt library was linked by someone else entirely. So the table is exported afterwards, after
/// `wasm-bindgen`, which would otherwise drop the export again.
///
/// A module without a function table makes no indirect calls, so it can't call back into JS, and
/// is left as it is.
pub fn stage_wasm(input: &Utf8Path, output: &Utf8Path) -> Result<()> {
    let directory = output.parent().context("the output has no directory")?;
    let stem = output.file_stem().context("the output has no file name")?;
    fs::create_dir_all(directory)?;
    // The glue from an earlier staging would otherwise outlive a crate that dropped wasm-bindgen:
    // its module, and the inline JS of its dependencies.
    let _ = fs::remove_file(directory.join(format!("{stem}_bg.js")));
    let _ = fs::remove_dir_all(directory.join("snippets"));

    let module = walrus::Module::from_file(input.as_std_path())
        .with_context(|| format!("failed to read {input}"))?;
    let mut module = if needs_wasm_bindgen(&module) {
        run_wasm_bindgen(input, directory, stem)?;
        // wasm-bindgen writes `<stem>_bg.wasm` and `<stem>_bg.js`, plus an entry module that would
        // instantiate the `.wasm` itself, which is the player's job.
        let bg_wasm = directory.join(format!("{stem}_bg.wasm"));
        for unused in [
            format!("{stem}.js"),
            format!("{stem}.d.ts"),
            format!("{stem}_bg.wasm.d.ts"),
        ] {
            let _ = fs::remove_file(directory.join(unused));
        }
        let module = walrus::Module::from_file(bg_wasm.as_std_path())
            .with_context(|| format!("failed to read {bg_wasm}"))?;
        fs::remove_file(&bg_wasm)?;
        module
    } else {
        module
    };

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

/// Whether the module imports from wasm-bindgen's placeholder. Asking the import section, not
/// searching the file for the name, which also turns up in the name section and in data.
fn needs_wasm_bindgen(module: &walrus::Module) -> bool {
    module
        .imports
        .iter()
        .any(|i| i.module == WASM_BINDGEN_PLACEHOLDER)
}

fn run_wasm_bindgen(input: &Utf8Path, directory: &Utf8Path, stem: &str) -> Result<()> {
    let program = std::env::var(WASM_BINDGEN_ENV).unwrap_or_else(|_| "wasm-bindgen".to_owned());
    // `bundler`, because the glue is an ES module the app imports itself. The player calls the
    // crate's own exports, which `--keep-lld-exports` keeps.
    let output = Command::new(&program)
        .arg(input.as_std_path())
        .args([
            "--target",
            "bundler",
            "--keep-lld-exports",
            "--omit-default-module-path",
        ])
        .arg("--out-dir")
        .arg(directory.as_std_path())
        .args(["--out-name", stem])
        .output()
        .with_context(|| {
            format!(
                "failed to run {program}, which {input} needs. Install the wasm-bindgen CLI of the \
                 version the crate was built with, or set {WASM_BINDGEN_ENV} to it"
            )
        })?;
    if !output.status.success() {
        bail!(
            "{program} failed on {input}. It only accepts modules built with its own version.\n{}",
            String::from_utf8_lossy(&output.stderr)
        );
    }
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
    fn only_imports_from_the_placeholder_need_wasm_bindgen() {
        let mut module = Module::default();
        let ty = module.types.add(&[], &[]);
        module.add_import_func("env", "__wbindgen_placeholder__", ty);
        assert!(!needs_wasm_bindgen(&module), "the name alone mustn't count");

        module.add_import_func(WASM_BINDGEN_PLACEHOLDER, "__wbg_abs", ty);
        assert!(needs_wasm_bindgen(&module));
    }

    #[test]
    fn a_module_without_a_function_table_is_left_alone() {
        let mut module = Module::default();

        let staged = staged(&mut module);

        assert!(staged.tables.main_function_table().unwrap().is_none());
        assert_eq!(staged.exports.iter().count(), 0);
    }
}
