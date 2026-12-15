"""Freeze the shared Testlab worker and this project's multiplayer checks for one run."""

import hashlib
from pathlib import Path
import shutil
import zipfile


HERE = Path(__file__).resolve().parent
SHARED = HERE.parents[2] / "tools/testlab"


def prepare_transport(output, nbt_module):
    output.mkdir(parents=True, exist_ok=False)
    sources = (SHARED / "gtswn_remote.py", SHARED / "gtswn_dedicated.py",
               HERE / "multiplayer_wire.py", HERE / "multiplayer_recovery.py", nbt_module)
    digests = {}
    for source in sources:
        name = "nbt.py" if source == nbt_module else source.name
        destination = output / name
        shutil.copyfile(source, destination)
        digests[name] = hashlib.sha256(destination.read_bytes()).hexdigest()
    # The registered Linux checkout owns the instance registry, not the worker API version.
    archive = output / "gtswn-worker.pyz"
    with zipfile.ZipFile(archive, "x", compression=zipfile.ZIP_DEFLATED) as worker:
        for name in digests:
            worker.write(output / name, "__main__.py" if name == "gtswn_remote.py" else name)
        for name in ("remote", "host", "file_state", "preparation", "client_qa", "opis", "profiler",
                     "runtime_windows", "build_bundle"):
            worker.write(SHARED / (name + ".py"), name + ".py")
    digests[archive.name] = hashlib.sha256(archive.read_bytes()).hexdigest()
    return digests
