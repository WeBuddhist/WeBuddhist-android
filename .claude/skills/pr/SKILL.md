---
name: pr
description: Push the current branch of WeBuddhist-android and open (or update) its pull request against develop, with the team's PR description format and uploaded screenshots. Use when the user types /pr or asks to push and create the PR.
disable-model-invocation: true
argument-hint: "[issue ref] [screenshot files or folder] [draft] [edit]"
---

# /pr — push and open the pull request

Ported from the Flutter repo's `/pr` skill (`../WeBuddhist-app/.claude/skills/pr`), with Gradle checks and the porting rules of `CLAUDE.md`.

Arguments (all optional, any order): `$ARGUMENTS`

- An issue reference: `5`, `#5`, `WeBuddhist/WeBuddhist-Backend#1261` or an issue URL.
- Screenshot or video paths, or a folder of them.
- `draft` to open the PR as a draft.
- `edit` to open the drafted description in Zed for the user to change before anything is pushed (step 3b).
- `shots` as the first word: only add the given screenshots to the PR that already exists (skip to step 5).

## 1. Check the branch

- `git status --short`, `git branch --show-current`, `git fetch origin develop`.
- Stop if the branch is `develop` or `main`. The branch must not track `develop` (`git rev-parse --abbrev-ref @{upstream}`); if it does, say so before pushing.
- If there are uncommitted changes, list them and ask whether to commit them (Conventional Commits, like `feat(core): ...`) or leave them out. If they are to be committed, follow "Commits" in `CLAUDE.md` (message opened in Zed, no Claude attribution). Never commit `env/*.properties`, `key.properties`, `local.properties` or keystores.
- Read what the PR will contain: `git log --oneline origin/develop..HEAD` and `git diff origin/develop...HEAD`. Read the diff properly; the description must come from the code, not from commit titles.
- If any commit message in the range has a `Co-Authored-By: Claude` line, tell the user before pushing; removing it rewrites those commits, so only do that when they say so.

## 2. Find the issue

Use the argument if given. Otherwise take a trailing number from the branch name (`feat/plan-day-lock-12` → 12) and confirm it with `gh issue view <n> --repo WeBuddhist/WeBuddhist-android --json title,body` (Android cards live there; try `WeBuddhist/WeBuddhist-Backend`, then `WeBuddhist/WeBuddhist-app` next). If no issue can be found, ask the user once; if they have none, leave the `Closes` line out.

Read the issue body: its checklist or acceptance criteria become the checklist in the PR. For a card that is only partly done by this PR, write `Part of #<n>` instead of `Closes`.

## 3. Write the description

Write it to a file in the scratchpad, following `template.md` in this skill's folder. Rules:

- First line: `Closes <owner>/<repo>#<n>` (plain `Closes #<n>` if the issue is in this repo), or `Part of #<n>`.
- Second line: `Ported from WeBuddhist-app@<short hash>`, the Flutter commit the port was read from (`CLAUDE.md`, porting workflow step 1; it is usually in the commit messages or the plan file). Leave out for work that ports nothing.
- `## Summary`: one or two sentences, then a numbered list if the PR has more than one part. Say whether new endpoints are needed (normally not: same backend as Flutter).
- One `## N. <Part>` section per part, separated by `---`. A single-part PR drops the numbering and uses `## What changed`, `## Acceptance criteria`, `## Screenshots` directly.
- `### What changed`: bullets a reviewer can check against the diff. Bold the UI surface (`**Day strip**:`), put class names, modules (`:core:share`), endpoints, files and enum values in backticks, and describe behaviour, not the edit history.
- `### Changed from Flutter`: the behaviour deliberately different from the Flutter app (porting workflow step 4; the plan file's "Deliberate changes" list). Leave out if there is none.
- `### Acceptance criteria`: the issue's criteria as a checklist. Tick `[x]` only what the code in this branch does; leave `[ ]` and say why for anything not done.
- `### Screenshots`: see step 5. Leave the section out if there are no screenshots; do not leave empty tables.
- `## Testing`: which tests were added or ported from Flutter, which Gradle tasks pass (`./gradlew checkModuleGraph assembleDebug testDebugUnitTest lintDebug` or the module tasks; only claim what was actually run in this session or what the user confirms), and what was checked on a device (installed over the Flutter app or not, Tibetan screens).
- `## Notes`: follow-ups, new string keys needing Tolgee review (never pushed from here), `versionCode`, permissions added to the merged manifest, known gaps, merge state against `develop`. Leave out if empty.
- Plain words, short sentences. No diff-hunk links, no "This pull request introduces a comprehensive...".
- Do not end the description with `🤖 Generated with [Claude Code](...)` or any other Claude or AI attribution.

Title: Conventional Commits style, under 72 characters, e.g. `feat(core): app shell, deep links and shared services`.

## 3b. Review in Zed (`edit` argument)

If the arguments include `edit`:

1. Write the draft to `.local/pr/<branch-with-slashes-as-dashes>.md` with the title as a first line `# <title>`. Add any screenshots already given as `![alt](/abs/path.png)` in the tables.
2. Run `zed --wait <file>` with `run_in_background: true` and tell the user: edit the text, add screenshots as `![caption](path)` (dragging an image file from Finder into the Zed buffer inserts its path), then close the tab.
3. When the command exits, read the file again. The first `# ` line is the title; the rest is the body. An empty file means cancel: stop without pushing.
4. Find every image or video reference with a local path in the body, check each file exists and look at it as in step 5.1, and pass each one with `--attach`. Then continue with step 4; skip showing the description again, the user has just edited it.

## 4. Push and create

- Show the user the title and the description, then push: `git push -u origin HEAD`. Never force-push without being asked.
- If a PR already exists for the branch (`gh pr view --json number,url`), update it with `gh pr edit --title ... --body-file ...` instead of creating one.
- Otherwise: `gh pr create --repo WeBuddhist/WeBuddhist-android --base develop --title "<title>" --body-file <file> --assignee @me` (add `--draft` if asked).

## 5. Screenshots

GitHub CLI 2.99+ uploads images and videos with `--attach` (png, jpg, gif, webp, mp4, mov and similar; up to 50 per command). Check `gh --version`; if older, tell the user to run `brew upgrade gh`.

1. Collect the files from the arguments. For a folder, take its images and videos. Screenshots from a connected phone: `adb exec-out screencap -p > <file>.png`. Look at each image (Read tool) so the caption and alt text say what it shows, and so nothing private (tokens, personal data, another person's account) gets uploaded. Ask before uploading anything doubtful.
2. In the body file, reference each file by its absolute path in a table under the right `### Screenshots` heading, three per row at most:

   ```markdown
   | Locked until today | Opened on time |
   |---|---|
   | ![Locked until 1:47 PM](/abs/path/locked.png) | ![Opened on time](/abs/path/opened.png) |
   ```

   Add a line above the table saying which API (dev, staging, prod) and data the shots were taken on, if known.
3. Pass each file with `--attach <path>` on the same `gh pr create` / `gh pr edit --body-file` command. `gh` uploads the files and rewrites the references to `https://github.com/user-attachments/assets/...` URLs.
4. Then turn the markdown images into fixed-width `<img>` tags so phone screenshots do not fill the page:

   ```bash
   python3 .claude/skills/pr/img_width.py <pr-number> 270
   ```

   Use 270 for phone screenshots, 600 for tablet or desktop ones. Videos are left alone.
5. If `gh` exits non-zero, some uploads failed: read the PR body, say which files are missing, and retry those with `gh pr edit <n> --attach <path>`; they are appended at the end, so move them into the table afterwards.

For `shots` mode: fetch the current body (`gh pr view --json body --jq .body`), add or extend the `### Screenshots` tables, then do steps 3–4 with `gh pr edit`.

## 6. Report

Give the PR URL, the title, and anything left unticked or not uploaded. Do not merge the PR.
