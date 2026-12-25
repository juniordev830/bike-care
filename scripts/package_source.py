"""Build an independent, deterministic source-only Bike Care ZIP."""
import argparse
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
FILES = (
    "ARQUITETURA.md", "BikeCare.kt", "BikeCareTests.kt",
    "CHANGELOG.md", "Main.kt", "README.md", "VERSION",
    "docs/ENGENHARIA_REVERSA.md", "docs/GUIA_DE_VALIDACAO.md",
    "docs/SPEC-CONSISTENCIA-SNAPSHOT.md", "docs/SPEC-DIAGNOSTICO-TSV-COMPONENTES.md",
    "docs/SPEC-IDENTIDADE-TSV-COMPONENTES.md", "docs/SPEC-UNICODE-SNAPSHOT.md",
    "docs/SPEC-UTF8-TSV-COMPONENTES.md", "examples/componentes.tsv",
    "scripts/package_source.py", "scripts/verify_package.sh", "tests/cli.sh",
)


def build(output: Path) -> None:
    assets = []
    for name in sorted(FILES):
        path = ROOT / name
        if not path.is_file() or path.resolve() != path:
            raise ValueError(f"expected a regular source file: {name}")
        assets.append((name, path.read_bytes()))
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(output, "x", compression=ZIP_STORED) as archive:
        for name, content in assets:
            member = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            member.create_system = 3
            member.external_attr = 0o100644 << 16
            archive.writestr(member, content)


def main() -> None:
    version = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
    if version != "0.1.0":
        raise ValueError("VERSION differs from the source bundle version")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path,
                        default=ROOT / "dist" / f"bike-care-{version}-source.zip")
    args = parser.parse_args()
    try:
        build(args.output)
    except (OSError, ValueError) as exc:
        parser.exit(1, f"source bundle: {exc}\n")
    print(args.output)


if __name__ == "__main__":
    main()
