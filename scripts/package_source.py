"""Build an independent, deterministic source-only Bike Care ZIP."""
import argparse
import os
import stat
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parents[1]
MAX_SOURCE_BYTES = 2 * 1024 * 1024
FILES = (
    "ARQUITETURA.md", "BikeCare.kt", "BikeCareTests.kt",
    "CHANGELOG.md", "Main.kt", "README.md", "VERSION",
    "docs/ENGENHARIA_REVERSA.md", "docs/GUIA_DE_VALIDACAO.md",
    "docs/SPEC-CONSISTENCIA-SNAPSHOT.md", "docs/SPEC-DIAGNOSTICO-TSV-COMPONENTES.md",
    "docs/SPEC-IDENTIDADE-TSV-COMPONENTES.md", "docs/SPEC-UNICODE-SNAPSHOT.md",
    "docs/SPEC-UTF8-TSV-COMPONENTES.md", "examples/componentes.tsv",
    "scripts/package_source.py", "scripts/verify_package.sh", "tests/cli.sh",
    "tests/test_package.py",
)


def build(output: Path) -> None:
    assets = []
    for name in sorted(FILES):
        path = ROOT / name
        if not path.is_file() or path.resolve() != path:
            raise ValueError(f"expected a regular source file: {name}")
        flags = os.O_RDONLY | getattr(os, "O_BINARY", 0)
        flags |= getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0)
        with os.fdopen(os.open(path, flags), "rb") as source:
            info = os.fstat(source.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1:
                raise ValueError(f"expected a regular source file with one hard link: {name}")
            if info.st_size > MAX_SOURCE_BYTES:
                raise ValueError("source member exceeds 2 MiB")
            content = source.read(MAX_SOURCE_BYTES + 1)
            if len(content) > MAX_SOURCE_BYTES:
                raise ValueError("source member exceeds 2 MiB")
            assets.append((name, content))
    output.parent.mkdir(parents=True, exist_ok=True)
    # The internal archive is private from creation, even with a permissive umask.
    flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_BINARY", 0)
    identity = None
    try:
        with os.fdopen(os.open(output, flags, 0o600), "wb") as target:
            info = os.fstat(target.fileno())
            identity = (info.st_dev, info.st_ino)
            with ZipFile(target, "w", compression=ZIP_STORED) as archive:
                for name, content in assets:
                    member = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                    member.create_system = 3
                    member.external_attr = 0o100644 << 16
                    archive.writestr(member, content)
    except BaseException:
        # Do not remove an existing destination or a replacement at this path.
        if identity is not None:
            try:
                current = output.lstat()
                if (current.st_dev, current.st_ino) == identity:
                    output.unlink()
            except OSError:
                pass
        raise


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
