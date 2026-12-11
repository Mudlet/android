#!/usr/bin/env python3
"""The store listing and the privacy policy cite this repository's code by file and symbol, never by line number.

Play's reviewers and the Data safety answers rely on those citations, and a line number in a file that keeps changing
points at other code within weeks. A citation of Mudlet's own code is a link pinned to one commit, so its line numbers
stay true and are allowed.

usage: check-doc-citations.py [doc...]   (docs/store-listing.md and docs/privacy-policy.md when none is named)
"""
import os
import re
import subprocess
import sys

DOCS = ["docs/store-listing.md", "docs/privacy-policy.md"]
# `path/or/name.ext:12` or `name.ext:12-34`, not followed by a link of its own
CITATION = re.compile(r"`([\w./-]+\.\w+):\d+(?:-\d+)?`(?!\]\()")


def main(docs):
    root = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
    tracked = subprocess.run(["git", "-C", root, "ls-files"], capture_output=True, text=True, check=True).stdout.split()
    names = {os.path.basename(path) for path in tracked} | set(tracked)
    found = []
    for doc in docs:
        with open(os.path.join(root, doc), encoding="utf-8") as f:
            for number, line in enumerate(f, 1):
                found += [f"{doc}:{number}: {m.group(0)}" for m in CITATION.finditer(line) if m.group(1) in names]
    for citation in found:
        print(f"{citation} cites a line number of this repository's code: cite the file and a symbol in it instead")
    if not found:
        print(f"no line-number citation of this repository's code in {', '.join(docs)}")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:] or DOCS))
