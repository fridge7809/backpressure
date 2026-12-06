"""Hermetic claude environment and the check that it held, from the stream-json system/init event.

Field names are not pinned by a recorded sample, so the parser is tolerant: lists of strings or of objects
with a name, under any of several keys."""
import json
import os
import shutil
from pathlib import Path

from common import matrix_defaults

AUTH_VARS = ("CLAUDE_CODE_OAUTH_TOKEN", "ANTHROPIC_API_KEY")
AUTH_HELP = ("no auth for the hermetic config dir: run `claude setup-token` once and export "
             "CLAUDE_CODE_OAUTH_TOKEN=<token> (or set ANTHROPIC_API_KEY)")
ALLOWED_PLUGIN = "backpressure"
BUILTIN_SKILLS = {"code-review"}  # shipped in the claude binary; a personal skill of the same name is not a leak
BUILTIN_PLUGIN_PREFIX = "cc-plugin-"  # plugins bundled with the claude binary; present with an empty config dir


def auth_ok():
    return any(os.environ.get(v) for v in AUTH_VARS)


def bare():
    return matrix_defaults().get("BARE", "") in ("1", "true", "yes")


def hermetic_env(config_dir):
    """Environment for one claude call: a fresh, empty CLAUDE_CONFIG_DIR (no personal skills, plugins,
    settings, CLAUDE.md, memory or sessions). Auth comes from CLAUDE_CODE_OAUTH_TOKEN or ANTHROPIC_API_KEY."""
    config_dir = Path(config_dir)
    shutil.rmtree(config_dir, ignore_errors=True)
    config_dir.mkdir(parents=True)
    env = dict(os.environ)
    env["CLAUDE_CONFIG_DIR"] = str(config_dir)
    return env


def extra_flags():
    return ["--bare"] if bare() else []


# ---------------------------------------------------------------- inventory

def _names(v):
    out = []
    for x in v or []:
        if isinstance(x, str):
            out.append(x)
        elif isinstance(x, dict):
            out.append(str(x.get("name") or x.get("id") or x.get("path") or json.dumps(x, sort_keys=True)))
    return sorted(set(out))


def inventory(lines):
    """The first system/init event of a transcript as {tools, mcp_servers, skills, plugins, slash_commands,
    agents}, or None when there is none."""
    for line in lines:
        try:
            ev = json.loads(line)
        except ValueError:
            continue
        if ev.get("type") == "system" and ev.get("subtype") == "init":
            get = lambda *ks: next((ev[k] for k in ks if k in ev), [])  # noqa: E731
            return {
                "tools": _names(get("tools")),
                "mcp_servers": _names(get("mcp_servers", "mcpServers")),
                "skills": _names(get("skills")),
                "plugins": _names(get("plugins")),
                "slash_commands": _names(get("slash_commands", "slashCommands")),
                "agents": _names(get("agents")),
            }
    return None


def personal_names():
    """Names of the user's own skills, commands, agents and plugins, which must never show up."""
    home = Path.home() / ".claude"
    names = set()
    for sub in ("skills", "commands", "agents"):
        d = home / sub
        if d.is_dir():
            names |= {p.stem for p in d.iterdir()}
    plugins = home / "plugins"
    for f in plugins.rglob("plugin.json") if plugins.is_dir() else []:
        try:
            names.add(json.loads(f.read_text()).get("name"))
        except (ValueError, OSError):
            pass
    names.discard(None)
    names.discard(ALLOWED_PLUGIN)
    names -= BUILTIN_SKILLS
    return names


def violations(inv, arm, personal=None):
    """Evidence strings for anything beyond the arm's allowance."""
    if inv is None:
        return ["no system/init event in the transcript"]
    personal = personal_names() if personal is None else personal
    ok_ns = (ALLOWED_PLUGIN,) if arm == "skill" else ()
    ev = []
    if inv["mcp_servers"]:
        ev.append(f"mcp_servers: {inv['mcp_servers']}")
    bad_plugins = [p for p in inv["plugins"] if not (p.startswith(BUILTIN_PLUGIN_PREFIX) or (arm == "skill" and ALLOWED_PLUGIN in p))]
    if bad_plugins:
        ev.append(f"plugins: {bad_plugins}")
    for key in ("skills", "slash_commands", "agents"):
        bad = []
        for n in inv[key]:
            ns = n.split(":", 1)[0] if ":" in n else None
            if ns and ns not in ok_ns:
                bad.append(n)  # namespaced = from a plugin
            elif n in personal:
                bad.append(n)
            elif key == "skills" and arm == "noskill" and ALLOWED_PLUGIN in n:
                bad.append(n)
        if bad:
            ev.append(f"{key}: {bad}")
    return ev


def tools_differ(inv_a, inv_b):
    if not inv_a or not inv_b:
        return None
    a, b = set(inv_a["tools"]), set(inv_b["tools"])
    return None if a == b else f"tools differ between arms: only skill {sorted(a - b)}, only noskill {sorted(b - a)}"
