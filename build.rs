use std::io;
use std::path::PathBuf;
use std::process::Command;

fn run() -> io::Result<()> {
    println!("cargo:rerun-if-changed=packaging/windows");
    println!("cargo:rerun-if-changed=src/icons/flex");
    let out_dir = PathBuf::from(
        std::env::var_os("OUT_DIR").ok_or_else(|| io::Error::other("Cargo не передал OUT_DIR"))?,
    );
    let status = Command::new("glib-compile-resources")
        .args(["--sourcedir=src/icons/flex", "--target"])
        .arg(out_dir.join("flex-icons.gresource"))
        .arg("src/icons/flex/icons.gresource.xml")
        .status()
        .map_err(|error| {
            io::Error::other(format!(
                "Не удалось запустить glib-compile-resources: {error}"
            ))
        })?;
    if !status.success() {
        return Err(io::Error::other(format!(
            "Сборка значков завершилась с ошибкой: {status}"
        )));
    }
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() != Ok("windows") {
        return Ok(());
    }

    let output = out_dir.join("school-day-resource.o");
    let compiler =
        std::env::var_os("WINDRES").unwrap_or_else(|| "x86_64-w64-mingw32-windres".into());
    let version = env!("CARGO_PKG_VERSION");
    let version_parts = format!(
        "{},{},{},0",
        env!("CARGO_PKG_VERSION_MAJOR"),
        env!("CARGO_PKG_VERSION_MINOR"),
        env!("CARGO_PKG_VERSION_PATCH")
    );
    std::fs::write(
        out_dir.join("school-day-version.h"),
        format!(
            "#define APP_VERSION_TEXT \"{version}\\0\"\n#define APP_VERSION_NUM {version_parts}\n"
        ),
    )
    .map_err(|error| {
        io::Error::other(format!(
            "Не удалось записать версию для ресурсов Windows: {error}"
        ))
    })?;
    let status = Command::new(compiler)
        .args([
            "--codepage=65001",
            "--input=packaging/windows/school-day.rc",
        ])
        .arg("--include-dir")
        .arg(&out_dir)
        .arg("--output")
        .arg(&output)
        .arg("--output-format=coff")
        .status()
        .map_err(|error| io::Error::other(format!("Не удалось запустить windres: {error}")))?;
    if !status.success() {
        return Err(io::Error::other(format!(
            "Сборка ресурсов Windows завершилась с ошибкой: {status}"
        )));
    }
    println!("cargo:rustc-link-arg={}", output.display());
    Ok(())
}

fn main() -> std::process::ExitCode {
    if let Err(error) = run() {
        eprintln!("{error}");
        return std::process::ExitCode::FAILURE;
    }
    std::process::ExitCode::SUCCESS
}
