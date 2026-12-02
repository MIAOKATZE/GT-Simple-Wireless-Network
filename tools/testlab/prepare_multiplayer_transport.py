"""Freeze the shared Testlab worker and this project's multiplayer checks for one run."""

import hashlib
from pathlib import Path
import shutil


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
    return digests
