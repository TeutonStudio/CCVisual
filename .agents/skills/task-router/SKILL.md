---
name: task-router
description: Classify a CCVisual task, select the required repository skills, determine risk and define the validation path before implementation.
---

# Task Router

1. Read the required context from `AGENTS.md`.
2. Classify the request as analysis, issue drafting, bug fix, feature, refactor, compatibility work, migration, release or agent-system maintenance.
3. Identify affected packages, resources, persistence, networking, client/server boundaries and external mods.
4. Assign risk:
   - low: local documentation, translation or isolated resource change;
   - medium: registry, GUI, configuration, parser or integration change;
   - high: persistence, networking, world data, rendering pipeline, public API or platform migration.
5. Select the smallest sufficient skill chain.
6. Require an execution plan for medium cross-cutting work and all high-risk work.
7. State the validation commands before code changes begin.

Typical chains:

- Bug: repository-analysis -> testing -> kotlin-neoforge -> testing -> code-review.
- Feature: repository-analysis -> feature-design -> neoforge-research when needed -> kotlin-neoforge -> datagen when needed -> testing -> compatibility -> code-review.
- Migration: migration -> neoforge-research -> kotlin-neoforge -> datagen -> testing -> compatibility -> code-review.
- GitHub publication: github-workflow only after implementation and validation are complete.
