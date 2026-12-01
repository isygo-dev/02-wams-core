# ADR-003: Keep dispatch recovery without an outbox

- **Status:** Accepted
- **Date:** 2026-12-01
- **Scope:** Plan job submission and Kafka dispatch

## Context

Creating a `CREATED` job and publishing its Kafka message cannot be made atomic without a transactional outbox.
An outbox would add a table, a write on every submission, and another polling/cleanup path. The current Plan job
repository already tracks dispatch claims and attempts, and `JobDispatchRecovery` can rediscover created jobs.

## Decision

Do not add an outbox. Submit dispatches only after the job transaction commits, performs one immediate retry after a dispatch failure
(`app.plan.execution.submit-dispatch-retries`, default `1`), then releases its dispatch claim and lets the indexed
recovery sweep retry the job. The sweep defaults to five seconds
(`app.plan.execution.recovery-interval-ms`).

## Consequences

- A crash between database commit and Kafka publish is repaired by the recovery sweep rather than an outbox relay.
- Duplicate publications remain possible; worker claims and attempt markers make duplicate deliveries safe.
- Dispatch state and recovery remain observable through the existing dispatch-attempt fields and logs.
- If measured recovery load or delivery guarantees later require a stronger mechanism, revisit this decision with
  broker/DB measurements rather than adding an outbox pre-emptively.
