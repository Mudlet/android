#!/usr/bin/env python3
"""The store listing and the privacy policy cite code by file and symbol, never by an unpinned line number.

Play's reviewers and the Data safety answers rely on those citations, and a line number in a file that keeps changing
points at other code within weeks. A citation of Mudlet's code that links to one commit of Mudlet/Mudlet keeps its line
numbers true and is allowed; any other `name.ext:12`, `name.ext:12-34` or `:12` is not, linked or not.

usage: check-doc-citations.py [--self-test] [doc...]
  (docs/store-listing.md and docs/privacy-policy.md, relative to the repository's top, when no doc is named)
"""
import os
import re
import sys

DOCS = ["docs/store-listing.md", "docs/privacy-policy.md"]
CITATION = re.compile(r"`([^`\s]*\.[A-Za-z]\w*|):\d+(?:[-,]\d+)*`(?!\]\(https://github\.com/Mudlet/Mudlet/blob/[0-9a-f]{40}/)")


def citations(text):
    """Each line-number citation in text that is not pinned to a commit of Mudlet's, with its line number."""
    return [(text.count("\n", 0, m.start()) + 1, m.group(0)) for m in CITATION.finditer(text)]


def self_test():
    pinned = "https://github.com/Mudlet/Mudlet/blob/" + "a" * 40 + "/src/ctelnet.cpp#L12"
    refused = ["`Console.kt:96`", "`app/build.gradle.kts:39-44`", "`:88-91`", "`./scripts/lint.sh:12`", "`Console.kt:96,100`",
               "[`Console.kt:96`](../app/Console.kt#L96)",
               "[`ctelnet.cpp:12`](https://github.com/Mudlet/Mudlet/blob/development/src/ctelnet.cpp#L12)"]
    allowed = [f"[`ctelnet.cpp:12`]({pinned})", f"[`:12`]({pinned})", "`Console.kt`", "`MudletEngine::start`",
               "(`EngineSession.statePath`)", "`host:port`", "`127.0.0.1:23`"]
    wrong = [c for c in refused if not citations(c)] + [c for c in allowed if citations(c)]
    for case in wrong:
        print(f"self-test: {case} is {'not ' if case in refused else ''}taken for an unpinned line-number citation")
    return not wrong


def main(args):
    if args[:1] == ["--self-test"]:
        if not self_test():
            return 1
        args = args[1:]
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
    found = []
    for doc in args or DOCS:
        with open(os.path.join(root, doc), encoding="utf-8") as f:
            found += [f"{doc}:{number}: {citation}" for number, citation in citations(f.read())]
    for citation in found:
        print(f"{citation} cites a line number that drifts: cite the file and a symbol in it, or Mudlet's code at a commit")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
