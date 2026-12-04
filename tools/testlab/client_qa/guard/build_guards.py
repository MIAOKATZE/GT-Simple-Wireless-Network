"""Rebuild the exact Windows input guard and render witness used by the registered Testlab clients."""
import argparse
from datetime import datetime, timezone
from hashlib import sha256
import json
import os
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory


HERE = Path(__file__).resolve().parent
EXPECTED = {
    'render-desktop-witness.jar': '39c93e088df9ae92bcfcecbf39250b57214854ca34ba8bc6d1e3643aad5d5032',
    'testlab-input-witness-guard.jar': 'fda063517ab4f078bfca6cb6aef80fe84eeecad0b1cd3be481dcf161cda95eb2',
    'desktop_witness.py': '576bb878578c491259ec8ade02c0afabf1091ca3308332305b481700aba4e360',
}


def set_archive_times(root, entries, clock):
    # Keep the DOS directory and file timestamps from the first tested archives.
    timestamp = datetime(2026, 12, 2, *clock, tzinfo=timezone.utc).timestamp()
    for entry in entries:
        os.utime(root / entry, (timestamp, timestamp))


def build(jdk, output):
    javac, jar = (jdk.resolve() / 'bin' / name for name in ('javac.exe', 'jar.exe'))
    output = output.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output.parent) as temporary:
        root = Path(temporary)
        subprocess.run([javac, '-J-Xmx96m', '-J-XX:ActiveProcessorCount=1', '-d', root,
                        HERE / 'RenderDesktopWitness.java', HERE / 'TestlabMouseGuard.java'], check=True)
        meta = root / 'META-INF'
        meta.mkdir()
        manifest = meta / 'MANIFEST.MF'
        reporter = root / 'render-desktop-witness.jar'
        guard = root / 'testlab-input-witness-guard.jar'
        jar_command = [jar, '-J-Duser.timezone=UTC', '--create', '--no-manifest', '--file']
        creator = b'Created-By: 26.0.2.1 (Oracle Corporation)\r\n\r\n'
        manifest.write_bytes(b'Manifest-Version: 1.0\r\n' + creator)
        set_archive_times(root, ['META-INF', 'META-INF/MANIFEST.MF', 'testlab/input/RenderDesktopWitness.class'],
                          (22, 58, 36))
        set_archive_times(root, ['testlab', 'testlab/input'], (22, 58, 10))
        subprocess.run([*jar_command, reporter, 'META-INF/', 'testlab/'], check=True, cwd=root)
        manifest.write_bytes(b'Manifest-Version: 1.0\r\nPremain-Class: TestlabMouseGuard\r\n' + creator)
        agent_classes = ['TestlabMouseGuard.class', 'TestlabMouseGuard$1.class']
        set_archive_times(root, ['META-INF', 'META-INF/MANIFEST.MF', *agent_classes], (23, 3, 22))
        subprocess.run([*jar_command, guard, 'META-INF/', *agent_classes], check=True, cwd=root)

        witness = root / 'desktop_witness.py'
        witness.write_text((HERE / witness.name).read_text(encoding='utf-8'), encoding='utf-8', newline='\r\n')
        produced = {name: sha256((root / name).read_bytes()).hexdigest() for name in EXPECTED}
        if produced != EXPECTED:
            raise ValueError(f'Guard build differs from the tested Oracle JDK 26.0.2.1 artifacts: {produced}')
        output.mkdir(exist_ok=True)
        for name in EXPECTED:
            existing = output / name
            if existing.exists() and sha256(existing.read_bytes()).hexdigest() != EXPECTED[name]:
                raise ValueError(f'Different artifact already present at {existing}')
        for name, expected in EXPECTED.items():
            try:
                os.link(root / name, output / name)
            except FileExistsError:
                if sha256((output / name).read_bytes()).hexdigest() != expected:
                    raise ValueError(f'Different artifact already present at {output / name}') from None
        return produced


if __name__ == '__main__':
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--jdk', type=Path, required=True, help='Oracle JDK 26.0.2.1 home directory')
    args.add_argument('--output', type=Path, required=True, help='guardsDirectory used in --client-plan')
    options = args.parse_args()
    print(json.dumps(build(options.jdk, options.output), indent=2))
