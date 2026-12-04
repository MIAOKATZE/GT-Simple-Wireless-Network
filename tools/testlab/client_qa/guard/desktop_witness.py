"""Read-only Win32 observation for a run-owned private-desktop JVM."""
import argparse
import ctypes as c
from ctypes import wintypes as w
import json
from pathlib import Path
import re
import sys
import time


u = c.WinDLL('user32', use_last_error=True)
k = c.WinDLL('kernel32', use_last_error=True)
DWORD_PTR = c.POINTER(w.DWORD)
WNDENUMPROC = c.WINFUNCTYPE(w.BOOL, w.HWND, w.LPARAM)


def bind(dll, name, result, *arguments):
    fn = getattr(dll, name)
    fn.restype, fn.argtypes = result, arguments
    return fn


open_input = bind(u, 'OpenInputDesktop', w.HANDLE, w.DWORD, w.BOOL, w.DWORD)
open_desktop = bind(u, 'OpenDesktopW', w.HANDLE, w.LPCWSTR, w.DWORD, w.BOOL, w.DWORD)
close_desktop = bind(u, 'CloseDesktop', w.BOOL, w.HANDLE)
thread_desktop = bind(u, 'GetThreadDesktop', w.HANDLE, w.DWORD)
object_info = bind(u, 'GetUserObjectInformationW', w.BOOL, w.HANDLE, c.c_int, c.c_void_p, w.DWORD, DWORD_PTR)
foreground = bind(u, 'GetForegroundWindow', w.HWND)
window_thread = bind(u, 'GetWindowThreadProcessId', w.DWORD, w.HWND, DWORD_PTR)
class_name = bind(u, 'GetClassNameW', c.c_int, w.HWND, w.LPWSTR, c.c_int)
window_rect = bind(u, 'GetClientRect', w.BOOL, w.HWND, c.POINTER(w.RECT))
clip_rect = bind(u, 'GetClipCursor', w.BOOL, c.POINTER(w.RECT))
enum_windows = bind(u, 'EnumDesktopWindows', w.BOOL, w.HANDLE, WNDENUMPROC, w.LPARAM)


class ProcessEntry(c.Structure):
    _fields_ = [('size', w.DWORD), ('usage', w.DWORD), ('pid', w.DWORD), ('heap', c.c_size_t),
                ('module', w.DWORD), ('threads', w.DWORD), ('parent', w.DWORD), ('priority', w.LONG),
                ('flags', w.DWORD), ('name', w.WCHAR * 260)]


snapshot = bind(k, 'CreateToolhelp32Snapshot', w.HANDLE, w.DWORD, w.DWORD)
first = bind(k, 'Process32FirstW', w.BOOL, w.HANDLE, c.POINTER(ProcessEntry))
advance = bind(k, 'Process32NextW', w.BOOL, w.HANDLE, c.POINTER(ProcessEntry))
close_handle = bind(k, 'CloseHandle', w.BOOL, w.HANDLE)


def descendants(pid):
    handle = snapshot(2, 0)
    if handle == c.c_void_p(-1).value:
        raise c.WinError(c.get_last_error())
    edges = []
    try:
        row = ProcessEntry()
        row.size = c.sizeof(row)
        if first(handle, c.byref(row)):
            while True:
                edges.append((row.parent, row.pid))
                if not advance(handle, c.byref(row)):
                    break
    finally:
        close_handle(handle)
    owned = {pid}
    while True:
        new = {child for parent, child in edges if parent in owned} - owned
        if not new:
            return owned
        owned.update(new)


def desk_name(handle):
    name, used = c.create_unicode_buffer(256), w.DWORD()
    if not handle or not object_info(handle, 2, name, c.sizeof(name), c.byref(used)):
        raise c.WinError(c.get_last_error())
    return name.value


def input_state():
    handle = open_input(0, False, 1)
    if not handle:
        raise c.WinError(c.get_last_error())
    try:
        name = desk_name(handle)
    finally:
        close_desktop(handle)
    bounds = w.RECT()
    if not clip_rect(c.byref(bounds)):
        raise c.WinError(c.get_last_error())
    current_pid = w.DWORD()
    handle = foreground()
    if handle:
        window_thread(handle, c.byref(current_pid))
    return name, current_pid.value, [bounds.left, bounds.top, bounds.right, bounds.bottom]


def game_windows(expected, owned):
    handle = open_desktop(expected, 0, False, 0x41)
    if not handle:
        return []
    result = []

    @WNDENUMPROC
    def visitor(hwnd, _):
        pid = w.DWORD()
        tid = window_thread(hwnd, c.byref(pid))
        if pid.value in owned:
            name = c.create_unicode_buffer(256)
            bounds = w.RECT()
            if class_name(hwnd, name, len(name)) and window_rect(hwnd, c.byref(bounds)) and bounds.right >= 640 and bounds.bottom >= 360:
                result.append({'pid': pid.value, 'threadId': tid, 'desktop': expected, 'class': name.value,
                               'desktopSource': 'EnumDesktopWindows on named Win32 HDESK',
                               'clientWidth': bounds.right, 'clientHeight': bounds.bottom})
        return True

    try:
        enum_windows(handle, visitor, 0)
    finally:
        close_desktop(handle)
    return result



class DesktopWitness:
    def __init__(self, expected, output):
        self.expected = expected.split('\\')[-1]
        self.output = output
        desktop, _, clip = input_state()
        if self.expected.casefold() == desktop.casefold():
            raise RuntimeError('Expected fixture desktop is the input desktop')
        self.report = {'expectedDesktop': self.expected, 'baselineInputDesktop': desktop, 'baselineClipRect': clip,
                       'sampleCount': 0, 'maximumSampleGapMs': 0, 'foregroundObservedOwned': False,
                       'inputDesktopChanged': False, 'cursorClipChanged': False, 'renderDesktopMismatch': False,
                       'windowProof': [], 'renderProof': []}
        self.last_time = None

    def sample(self, pid=None):
        now = time.monotonic()
        desktop, focus, clip = input_state()
        report = self.report
        report['sampleCount'] += 1
        if self.last_time is not None:
            report['maximumSampleGapMs'] = max(report['maximumSampleGapMs'], round((now - self.last_time) * 1000, 2))
        self.last_time = now
        report['inputDesktopChanged'] |= desktop.casefold() != report['baselineInputDesktop'].casefold()
        report['cursorClipChanged'] |= clip != report['baselineClipRect']
        if pid is None:
            return
        owned = descendants(pid)
        if focus in owned and not report['foregroundObservedOwned']:
            report['foregroundObservedOwned'] = True
            report['firstOwnedForegroundPid'] = focus
        if not any(row['class'] == 'SDL_app' for row in report['windowProof']):
            windows = game_windows(self.expected, owned)
            if windows:
                report['windowProof'] = windows

    def write(self, guard_witness):
        facts = self.report
        facts['bothSdlClassesGuarded'] = guard_witness
        facts['passed'] = (bool(facts['windowProof']) and bool(facts['renderProof']) and guard_witness
                           and all(row['desktop'] == self.expected for row in facts['windowProof'] + facts['renderProof'])
                           and not any(facts[key] for key in ('inputDesktopChanged', 'cursorClipChanged', 'foregroundObservedOwned', 'renderDesktopMismatch')))
        self.output.write_text(json.dumps(facts, indent=2) + '\n', encoding='utf-8')
        return facts['passed']


def monitor(args):
    sys.path.insert(0, str(Path(__file__).resolve().parents[4] / 'tools/testlab'))
    import host

    witness = DesktopWitness(args.desktop, args.output)
    if args.ready_marker is not None:
        args.ready_marker.write_text('read-only input check armed\n', encoding='utf-8')
    until = time.monotonic() + args.deadline
    identity = None
    observed = set()
    checked_bytes = 0
    try:
        while time.monotonic() < until and (args.finish_marker is None or not args.finish_marker.exists()):
            if identity is None and args.pid_record.is_file():
                try:
                    current = host.read(args.pid_record)
                except (ValueError, OSError):
                    current = {}
                if args.expected_run and current and current.get('hostRunId') != args.expected_run:
                    raise ValueError('Observed client PID record belongs to a different host run')
                identity = current.get('identity') or (current if current.get('birth') else None)
            if identity is not None and not host.alive(identity):
                break
            if identity is not None and args.client_log.is_file():
                with args.client_log.open('rb') as stream:
                    stream.seek(checked_bytes)
                    for line in stream:
                        match = re.search(rb'\[GTSWN-TESTLAB-RENDER-DESKTOP\] (\d+) (\d+) (\S+) \| (.*)', line)
                        if match:
                            pid, tid = int(match[1]), int(match[2])
                            if pid in descendants(identity['pid']):
                                desk = match[3].decode('utf-8', 'replace')
                                witness.report['renderDesktopMismatch'] |= desk != witness.expected
                                witness.report['renderProof'].append({'pid': pid, 'threadId': tid,
                                    'desktop': desk,
                                    'threadName': match[4].decode('utf-8', 'replace').rstrip(),
                                    'desktopSource': 'in-JVM GetThreadDesktop on actual SDL swap thread'})
                        if b'[GTSWN-TESTLAB-INPUT-GUARD] org/lwjgl/sdl/SDLMouse' in line:
                            observed.add('mouse')
                        if b'[GTSWN-TESTLAB-INPUT-GUARD] org/lwjgl/sdl/SDLVideo' in line:
                            observed.add('video')
                    checked_bytes = stream.tell()
            witness.sample(identity['pid'] if identity is not None else None)
            if args.fail_close and identity is not None and any(witness.report[key] for key in
                    ('inputDesktopChanged', 'cursorClipChanged', 'foregroundObservedOwned', 'renderDesktopMismatch')):
                witness.report['terminatedOnlyOwnedPid'] = host.terminate_owned(identity)
                break
            time.sleep(.20)
    except (OSError, ValueError) as error:
        witness.report['observationError'] = str(error)
        witness.write(False)
        return 2
    return 0 if witness.write(len(observed) == 2) else 2


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--desktop')
    parser.add_argument('--pid-record', type=Path)
    parser.add_argument('--client-log', type=Path)
    parser.add_argument('--output', type=Path)
    parser.add_argument('--expected-run')
    parser.add_argument('--finish-marker', type=Path)
    parser.add_argument('--ready-marker', type=Path)
    parser.add_argument('--fail-close', action='store_true')
    parser.add_argument('--deadline', type=int, default=1200)
    parser.add_argument('--preflight', action='store_true')
    args = parser.parse_args()
    if args.preflight:
        desktop, foreground_pid, clipping = input_state()
        print(json.dumps({'inputDesktop':desktop, 'foregroundPid':foreground_pid, 'clipRect':clipping}))
        return 0
    return monitor(args)


if __name__ == '__main__':
    raise SystemExit(main())
