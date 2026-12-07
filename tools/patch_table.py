#!/usr/bin/env python3
"""Writes the README's patch table from patch/Patches.java, the source of truth for Camafy's patches.

    python tools/patch_table.py            prints the table (Markdown)
    python tools/patch_table.py --write    replaces the table in README.md
    python tools/patch_table.py --check    exits 1 when the README's table differs from the code

The table is the block between the markers `<!-- patches:start -->` and `<!-- patches:end -->` in README.md.
Every `p("id", "description", "targets", "mixins", "switches", "neededBy")` in `Patches.ALL` is one row; a
`// ---- Group ----` comment in the list starts a new sub-table.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
PATCHES = ROOT / "src/main/java/net/camacraft/camafy/patch/Patches.java"
README = ROOT / "README.md"
START, END = "<!-- patches:start -->", "<!-- patches:end -->"

STRING = re.compile(r'"((?:[^"\\]|\\.)*)"')


def java_strings(expr):
    """The Java string literals of an expression joined with +, concatenated."""
    out = []
    for lit in STRING.findall(expr):
        out.append(lit.encode().decode("unicode_escape") if "\\" in lit else lit)
    return "".join(out)


def matching_close(text, i):
    """Index just past the parenthesis that closes the one opened before position i."""
    depth, in_str = 1, False
    while depth:
        c = text[i]
        if in_str:
            if c == "\\":
                i += 1
            elif c == '"':
                in_str = False
        elif c == '"':
            in_str = True
        elif c == "(":
            depth += 1
        elif c == ")":
            depth -= 1
        i += 1
    return i


def split_args(body):
    """Splits the arguments of a call at top-level commas (outside string literals and parentheses)."""
    args, depth, in_str, cur, i = [], 0, False, [], 0
    while i < len(body):
        c = body[i]
        if in_str:
            cur.append(c)
            if c == "\\":
                cur.append(body[i + 1])
                i += 1
            elif c == '"':
                in_str = False
        elif c == '"':
            in_str = True
            cur.append(c)
        elif c in "([{":
            depth += 1
            cur.append(c)
        elif c in ")]}":
            depth -= 1
            cur.append(c)
        elif c == "," and depth == 0:
            args.append("".join(cur))
            cur = []
        else:
            cur.append(c)
        i += 1
    if cur:
        args.append("".join(cur))
    return args


def patches(source=None):
    """[(group, id, description, targets, mixins, switches, neededBy)] in the order of Patches.ALL."""
    text = (source or PATCHES).read_text(encoding="utf-8")
    start = text.index("List<Patch> ALL = List.of(") + len("List<Patch> ALL = List.of(")
    block = text[start:matching_close(text, start) - 1]
    rows, group = [], "Other"
    for m in re.finditer(r"//\s*-{2,}\s*(.+?)\s*-{2,}\s*$|(?<![\w.])p\(", block, re.M):
        if m.group(1):
            group = m.group(1).strip()
            group = group[:1].upper() + group[1:]
            continue
        end = matching_close(block, m.end())
        args = [java_strings(a) for a in split_args(block[m.end():end - 1])]
        if len(args) != 6:
            raise SystemExit(f"a p(...) with {len(args)} arguments near: {block[m.start():m.start() + 80]!r}")
        rows.append((group, *args))
    return rows


def cell(s):
    return s.replace("|", "\\|").replace("\n", " ").strip()


def codes(s):
    return " ".join(f"`{w}`" for w in s.split()) if s.strip() else ""


def table(rows):
    out = [START, "",
           "Generated from `patch/Patches.java` by `tools/patch_table.py` (`--write` replaces this block, `--check` compares it): edit the code, then run the script.",
           "*Acts on* is the mod a patch needs loaded (`minecraft`: the game itself); *Older switch* a system property (`-D<name>=false`) or config key that also turns it off; *Needed by* the mods that have it on whatever the master switch says.",
           ""]
    groups = []
    for r in rows:
        if not groups or groups[-1][0] != r[0]:
            groups.append((r[0], []))
        groups[-1][1].append(r)
    for name, rs in groups:
        out.append(f"### {name} ({len(rs)})")
        out.append("")
        out.append("| Patch | What it does | Acts on | Older switch | Needed by |")
        out.append("|---|---|---|---|---|")
        for _, pid, desc, targets, mixins, switches, needed in rs:
            out.append(f"| `{pid}` | {cell(desc)} | {codes(targets)} | {codes(switches)} | {codes(needed)} |")
        out.append("")
    out.append(f"{len(rows)} patches.")
    out.append("")
    out.append(END)
    return "\n".join(out)


def main(argv):
    rows = patches()
    text = table(rows)
    if "--check" in argv or "--write" in argv:
        readme = README.read_text(encoding="utf-8")
        if START not in readme or END not in readme:
            print("README.md has no patch table markers")
            return 1
        if "--check" in argv:
            current = readme[readme.index(START):readme.index(END) + len(END)]
            if current.strip() != text.strip():
                print("README.md's patch table is out of date: run python tools/patch_table.py --write")
                return 1
            print(f"README.md's patch table matches the code ({len(rows)} patches)")
            return 0
        new = readme[:readme.index(START)] + text + readme[readme.index(END) + len(END):]
        README.write_text(new, encoding="utf-8", newline="\n")
        print(f"README.md: patch table written ({len(rows)} patches)")
        return 0
    print(text)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
