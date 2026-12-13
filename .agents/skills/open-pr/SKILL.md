---
name: open-pr
description: >-
  Publish the current branch and open a pull request against Mudlet/android's main, with the "Area: change" title
  and the body headings its pull requests use. Use when asked to open a PR, create a pull request, or push changes
  for review - whether that is asked for by a person, or reached at the end of an agent's task.
license: GPL-3.0-or-later
argument-hint: Optional hint about what this PR does (e.g. "reconnect banner on the game screen")
user-invocable: true
---

## When to use

Use when the user asks to open a pull request, create a PR, or send their changes for review. This publishes the
current branch, then opens a PR against `main` in Mudlet/android.

Agents opening a pull request at the end of their own task use this too; steps 5 and 6 say what to do when there is
nobody to ask. Either way the branch must be finished first, because every push after the PR opens re-runs CI,
emulator jobs included:

- It has been through the `review-own-change` loop, and the last round found nothing left to fix.
- `scripts/lint.sh` passes, and the tests for what changed have run (the "Commands" in `CLAUDE.md`).
- A new test has been seen to fail on `main` without the fix.
- Formatting-only changes are in a commit of their own.
- A protocol change touches `docs/protocol.md`, the bridge, `Protocol.kt` and `protocol_client.py` together, and docs
  have changed with the code they describe.
- A new `scripts/mudlet-patches/*.patch` has its Mudlet/Mudlet pull request open, or says `Upstream: not opened yet`.

## Procedure

1. **Gather context.** Run `git status --porcelain` first. If anything is uncommitted, stop: ask the user to commit
   what belongs in the PR, or to confirm explicitly that it should be left out. A pull request is built from commits,
   so uncommitted work is silently absent from it.

   Then `git fetch origin main` and run `git log origin/main..HEAD --oneline` for the commit messages,
   `git diff origin/main...HEAD` to see what actually changed, and `git branch --show-current` for the branch name.
   An empty commit list means there is nothing to open a pull request for. If the branch is behind `main`, rebase
   it onto `origin/main` rather than merging `main` into it ("Merging" in `CONTRIBUTING.md`).

   `git branch --show-current` prints nothing on a detached HEAD. If it is empty, stop and ask the user to check out
   a named branch - every later step needs that name, and an empty one produces a malformed push and an unusable
   `--head`.

   For a stacked PR, the base is the branch below it instead of `main`; use that branch in place of `origin/main`
   here and in step 8.

2. **Choose the area.** The title starts with the part of the app a player, or a contributor, would look for the
   change in, then a colon. There is no fixed list and no bot checks it; take the area recent PRs used for the same
   part where there is one (`gh api 'repos/Mudlet/android/pulls?state=all&per_page=50' --jq '.[].title'`):

   | Area | Use for |
   | --- | --- |
   | `Game screen`, `Profile editor`, `Script editor`, `Settings`, `Tour`, `First start` ... | a screen or a flow the player sees |
   | `TV`, `Desktop`, `Tablets`, `TalkBack` | one kind of device or way of using the app |
   | `Map files`, `Notifications`, `Problem report`, `Store listing` ... | a feature that spans screens |
   | `Patches` | a `scripts/mudlet-patches/` patch that changes what the engine does |
   | `Host tests`, `CI`, `Build`, `Lint` | tests, workflows and tooling, nothing a player sees |

   A change with no one area may leave the prefix out: "Esc goes back but never leaves the game; the title shows its
   keyboard focus".

3. **Write the title.** `Area: what changes`, said as what is true once it merges, not as a command: "Game screen: a
   banner when a connect ends before it connects", "TV: the script editor works by the remote alone", "FFmpeg for
   sound only: build it audio-only, 15 MB off each APK". Capitalize the area and leave the rest in sentence case.
   Plain words a player would use; code names only where the change is about them.

   PRs are squashed into `main`, so the title becomes the commit's subject and stays in the history: keep it true to
   what is merged, and update it if the PR changes under review.

4. **Draft the body.** The repository has no PR template; its PRs use Mudlet's headings, and reviewers look for them:

   ```
   #### Brief overview of PR changes/additions
   #### Motivation for adding to Mudlet
   #### Other info (issues closed, discussion etc)
   ```

   - Overview: what changes, as bullets or a short paragraph, naming the files or symbols a reviewer opens. Cite code
     by file and symbol, never by line number.
   - Motivation: what the player saw, or what failed, before. A sentence or two.
   - Other info, each as a bullet where it applies:
     - `Fixes #<n>` for an issue here, or `Part of Mudlet/Mudlet#<n>`.
     - An upstream Mudlet/Mudlet PR this depends on or carries, and when the carried patch can go.

   Keep it terse, about one screen; a reviewer reads the diff for the rest. Write in the plain style of the repo's
   docs: short sentences, no fluff.

5. **Settle draft versus ready for review.** With a person in the conversation, show them the draft title and body
   and ask which to open, and wait for both answers. Unattended, open ready for review and report the title and body
   with the URL - draft only when the branch is knowingly unfinished, or waits on a PR below it in a stack.
   `gh pr ready <number>` promotes a draft later, so draft is the reversible choice.

6. **Confirm where the branch goes before pushing anything.** Branches of the core team live in Mudlet/android
   itself; anyone else pushes to their fork. Derive the owner from the URL `git push` will use, as a checkout can
   have several remotes and a `pushurl` that differs from the fetch URL:

   ```bash
   BRANCH=$(git branch --show-current)
   PUSH_OWNER=$(printf '%s' "$(git remote get-url --push origin)" \
     | sed -E 's#\.git$##; s#^[a-zA-Z+]+://##; s#^[^@/]+@##;
               s#^[^/:]+(:[0-9]+)?/##; s#^[^/:]+:##; s#/[^/]*$##')
   ```

   This handles the `https://`, `ssh://` and `git@host:owner/repo` forms, with or without a port. If `$PUSH_OWNER`
   is empty or still contains `/`, `:` or `@`, the URL was not in a form this understands - stop and report it
   rather than building a malformed `--head`.

   - `Mudlet` (any case): the branch goes to the upstream repository. That needs push access there, so check
     `gh api repos/Mudlet/android --jq .permissions.push` is `true`; if not, stop and ask for a fork. Never push to
     `main`, or to a branch someone else opened a PR from.
   - Anything else is a fork, and must be the account `gh` acts as (`gh api user --jq .login`). If it is not, show
     both values and ask before pushing; unattended, a match is confirmation enough.

7. **Publish the branch** with `git push -u origin "$BRANCH"`. Do this every time, not only when the branch lacks an
   upstream - a branch that already tracks `origin` can still hold local commits that have not been pushed, and those
   would be missing from the pull request. A branch rebased since its last push needs
   `git push --force-with-lease origin "$BRANCH"`; never a bare `--force`.

   The push must succeed before continuing. If it fails, stop and report the error; do not open a pull request
   against a branch whose commits are not pushed.

8. **Open the PR** against `main` (or the branch below it in a stack), adding `--draft` if that is what step 5
   settled on:

   ```bash
   gh pr create --repo Mudlet/android --base main \
     --head "${PUSH_OWNER}:${BRANCH}" \
     --title "Area: what changes" \
     --body "$(cat <<'EOF'
   <the body from step 4>
   EOF
   )"
   ```

   Where `gh pr create` is unavailable (it needs GraphQL), the REST API opens the same PR:
   `gh api repos/Mudlet/android/pulls -f base=main -f head="${PUSH_OWNER}:${BRANCH}" -f title=... -f body=...`
   (`-F draft=true` for a draft).

9. **Report the result** - the PR URL on success, the error output on failure. Then watch "CI result", the one check
   that sums up `ci.yml`: a PR whose changes start the emulator jobs is not done until they pass, and those are the
   only test of the engine on Android. A failed job is fixed with a new commit on the branch, never by skipping or
   disabling a test.

10. **Ask a person to test it by hand.** This is the step that matters most: CI and the emulator jobs prove the code
    does what its tests say, not that a player can use it. Ask the human to install the APK on a phone, tablet or TV
    (the `mudlet-debug-apk` artifact on the PR's `libmudlet` run, or `scripts/build-apk.sh`), go through what the PR
    changes the way a player would, and, for anything on screen, once more with TalkBack. Give them the exact steps:
    what to open, what to type, what they should see. Never fake that test, and never call the change finished
    without it; unattended, end the report by saying it is still owed.

## Notes

- Never force-push without `--force-with-lease`, and never to a branch you did not open.
- A PR that needs a Mudlet change carries it as a patch in `scripts/mudlet-patches/` and opens the Mudlet/Mudlet PR
  for it with that repository's own `open-pr` skill; this skill does not open PRs there.
