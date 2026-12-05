"""Child processes in their own process groups, so Ctrl-C can kill every running agent, build, and oracle."""
import os
import signal
import subprocess
import threading

_lock = threading.Lock()
_running = set()
STOP = threading.Event()


class Aborted(Exception):
    """The wave is shutting down (Ctrl-C or a usage limit); the current stage stays unfinished."""


def run(cmd, timeout=None, **kw):
    """subprocess.run-alike in a new session. Returns (returncode or "timeout", None). Raises Aborted on stop."""
    if STOP.is_set():
        raise Aborted()
    p = subprocess.Popen(cmd, start_new_session=True, **kw)
    with _lock:
        _running.add(p)
    try:
        try:
            code = p.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            _kill(p)
            p.wait()
            code = "timeout"
    finally:
        with _lock:
            _running.discard(p)
    if STOP.is_set():
        raise Aborted()
    return code


def _kill(p):
    try:
        os.killpg(p.pid, signal.SIGKILL)
    except (ProcessLookupError, PermissionError):
        pass


def stop_all():
    STOP.set()
    with _lock:
        procs = list(_running)
    for p in procs:
        _kill(p)
