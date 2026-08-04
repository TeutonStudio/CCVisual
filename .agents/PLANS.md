# Execution Plans

Use an execution plan for work that is cross-cutting, risky, version-sensitive or likely to span multiple sessions.

## Location

Active plans: `docs/plans/active/<issue-or-topic>.md`

Completed plans: `docs/plans/archive/<issue-or-topic>.md`

## Required structure

```markdown
# Goal

# Current state

# User-visible result

# Non-goals

# Affected components

# Technical decisions

# Client/server model

# Persistence and networking

# Compatibility

# Milestones

# Validation plan

# Progress

# Decision log

# Unexpected findings

# Completion evidence
```

## Rules

- Keep the plan current while implementing, not merely before work starts.
- Record decisions that another agent would otherwise have to rediscover.
- Mark completed milestones and list the exact validation commands run.
- Do not claim completion while required checks are missing.
- Move the plan to `archive/` after the change is merged or otherwise accepted.
