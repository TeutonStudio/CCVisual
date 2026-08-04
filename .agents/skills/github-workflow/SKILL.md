---
name: github-workflow
description: Turn an analysed CCVisual task into a precise issue, branch, commit and pull request without mixing unrelated work.
---

# GitHub Workflow

## Issue

Describe:

- current and expected behaviour;
- affected Minecraft and NeoForge line;
- acceptance criteria;
- client/server, persistence and compatibility impact;
- test plan;
- non-goals and dependencies.

Use labels for type, area, risk and platform when available.

## Branch and commit

- Branch examples: `issue/42-graph-sync`, `bugfix/73-server-crash`, `migration/mc-26-1`.
- Keep one logical change per commit.
- Separate agent-system maintenance from gameplay implementation.
- Do not commit generated caches, run directories or logs.

## Pull request

Include:

- what changed and why;
- user/developer impact;
- validation commands and results;
- manual checks still required;
- compatibility and migration notes;
- linked issue.

Create a draft pull request when validation is incomplete.
