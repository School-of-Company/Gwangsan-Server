---
name: write-pr
description: Generate PR title, body, and labels from commits since the base branch, then create the PR on GitHub. Handles base branch detection, label selection, and PR creation end-to-end.
allowed-tools: Bash(git *:*), Bash(gh *:*), Bash(bash *create-pr.sh:*), Bash(cat *:*), Bash(rm PR_BODY.md:*), Read, Write
---

## Step 1 — Find the Base Branch

Don't assume `develop` or `main` — ask the repo, since projects here use both.

```bash
git branch --show-current
gh repo view --json defaultBranchRef -q .defaultBranchRef.name
git ls-remote --heads origin develop development dev | sed 's#.*refs/heads/##'
```

`BASE` is the integration branch if the remote has one, otherwise the default branch. Use it everywhere
below.

## Step 2 — Gather Context

```bash
git fetch origin "$BASE" --quiet 2>/dev/null || true
git log "origin/$BASE..HEAD" --oneline
git diff "origin/$BASE...HEAD" --stat
git diff "origin/$BASE...HEAD"
```

## Step 3 — Learn This Project's Scope Vocabulary

Read `.agents/shared/commit-conventions.md` — it holds the commands for reading the repo's existing
scope vocabulary, the fallback for deriving one from the changed paths, and the title format. It ships
with this skill, so it is always present.

## Step 4 — Determine Labels

Labels differ per repo, so read the repo's own set and match against it:

```bash
gh label list --limit 100
```

Pick **1–2** by meaning, using `.agents/skills/write-pr/references/labels.md` as the mapping guide. If nothing
matches, attach none — a wrong label is worse than no label, and an undefined one fails PR creation.

## Step 5 — Generate PR Content

**Title** — Generate 3 options in the format `[scope] description`:

- Scope: from Step 3. Lowercase, in brackets — `[member]`, `[expo]`, `[global]`
- Description: Korean, concise, no emojis, max 50 characters total
- Wrap class names, method names, annotations, file names, and technical terms in backticks (e.g., `@Transactional`, `MemberService`, `SKILL.md`)

**Body** — a decision record, not a checklist. Write it so a reviewer learns *why* before *what*:

```markdown
## 문제와 이유
## 해결 방법
## 한계와 트레이드오프
## 영향 범위
## Edge Case
## 검토한 대안
## 파일별 리뷰 포인트
- 🔴 `path/to/file` — what to look at

Closes #<number>
```

- Keep it short: one to three sentences or bullets per section. Explain the reason, don't retell the diff
- Omit a section that has nothing real to say — no "없음" placeholders
- **검토한 대안**: only alternatives that actually came up (conversation, commits, code). Never invent one
- **파일별 리뷰 포인트**: you judge each file's risk from the diff and sort 🔴 first.
  🔴 data, security, public API, migration · 🟡 logic change · 🟢 docs, tests, renames.
  Group trivial 🟢 files into one line
- **Issue line**: end the body with one line per issue, in plain text — GitHub doesn't link it in backticks.
  Take the number from the request, the branch name or the commits, then read it with `gh issue view`.
  `Closes #<number>` when nothing in the issue is left to do after this PR, `Related #<number>` when
  something is. No issue: no line
- **Several PRs for one issue**: `Closes` goes only in the last PR you open, `Related` in the others. Merging
  that PR closes the issue, so while the others are open, say right above `Closes` that it merges last
- Korean 합쇼체: `~하였습니다`, `~되었습니다`, `~추가하였습니다`
- No AI signature: no `🤖 Generated with [Claude Code]…` footer and no `Co-Authored-By` line in the body
- Describe only what you ran. If the body says tests pass, run the project's test command first (the
  `verification-before-completion` skill, when installed, is the gate); otherwise say it was not run
- Wrap all proper nouns and technical identifiers in backticks: class names, method names, annotations, file names, field names, config keys, module names, and agent names.

## Step 6 — Write Body & Show Preview

Write the body to `PR_BODY.md`, then display:

```
## PR 제목 후보
1. [title1]
2. [title2]
3. [title3]

## 선택된 라벨
- label1, label2

## PR 본문 미리보기
[body content]
```

Ask the user which title to use (present options 1/2/3). Wait for the answer before proceeding.

## Step 7 — Create PR

Run the creation script with the confirmed title and labels (it resolves the base branch the same way
and silently drops labels this repo doesn't define):

```bash
bash .agents/skills/write-pr/scripts/create-pr.sh "<confirmed-title>" "PR_BODY.md" "<label1>,<label2>"
```

After creation, display the PR URL.
Cleanup: remove `PR_BODY.md`.
