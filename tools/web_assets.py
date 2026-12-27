"""Use the exact current WebView resources for browser tests before packaging."""
from contextlib import contextmanager
from pathlib import Path
from zipfile import ZipFile


@contextmanager
def web_assets(apk):
    if apk:
        with ZipFile(apk) as archive:
            yield archive
        return
    root = Path(__file__).resolve().parents[1] / "app/src/main"
    folder = root / "assets/www"
    assert (folder / "index.html").is_file(), "先在 web 下运行 npm run build"
    files = {p.relative_to(root).as_posix(): p for p in folder.rglob("*") if p.is_file()}

    class Assets:
        def namelist(self):
            return list(files)

        def read(self, name):
            return files[name].read_bytes()

    yield Assets()
