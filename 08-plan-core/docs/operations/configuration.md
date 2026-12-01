# Plan service configuration

## Kafka job consumers

`app.plan.kafka.consumers` controls the Camel `plan-jobs` consumer count. When unset, it resolves to
`PlanLimitsProperties.resolveMaxConcurrentSolves()`: the configured `app.plan.limits.max-concurrent-solves`, or
`max(1, availableProcessors / max-workers)`. `app.plan.kafka.jobs-topic-partitions` defaults to 8 and must be at least
the consumer count per instance. Kafka consumer groups distribute partitions across all instances, so to use the full
consumer capacity with multiple replicas, size partitions to at least `consumers × replicas`. Tune the values to the
CPU and memory limits of the deployment.

Terminal status events use `spring.kafka.topics.plan-jobs-events`, defaulting to `isygo.plan.jobs.events`. Override
the default with `PLAN_KAFKA_JOBS_EVENTS_TOPIC` when the deployment manages topic names centrally.

Each concurrent solve builds and retains an independent model and solver state. Reserve heap for
`max concurrent solves × peak memory per solve`, plus the application baseline and operational headroom. Solver worker
threads also add CPU and memory pressure; increasing `numWorkers` does not replace sizing for concurrent solves.

## Kafka poll interval

When `app.plan.kafka.max-poll-interval-ms` is unset, it is derived as
`(max-time-seconds + stale-job-grace-seconds + solve-queue-timeout-seconds + 120) × 1000`. With the current defaults,
this is 4,260,000 ms. An explicit value must be at least
`(max-time-seconds + stale-job-grace-seconds) × 1000`; startup fails if it is too small. Configure overrides with
`PLAN_KAFKA_MAX_POLL_INTERVAL_MS` or `app.plan.kafka.max-poll-interval-ms`.

The derived consumer count and poll interval are resolved before Camel loads the job route.

## Worker leases, retry and producer reliability

Worker claims use `app.plan.execution.lease-seconds` (default 60) and renew every
`app.plan.execution.heartbeat-ms` (default 15000). The heartbeat interval must be shorter than the lease. A lease
expiry triggers a worker-loss retry up to `app.plan.execution.max-run-attempts` (default 2); exhaustion ends the job
with `WORKER_LOST`. Jobs without a lease retain the legacy `maxTimeSeconds + stale-job-grace-seconds` recovery
fallback. The hard watchdog cancels and fails a solve at `maxTimeSeconds + hard-timeout-grace-seconds` (default 60).

Plan Kafka producers use `acks=all`, idempotence, and at most five in-flight requests per connection. Keep
`spring.kafka.producer.properties.delivery.timeout.ms` at least as large as `app.plan.kafka.send-timeout-ms` (default
15000 ms); startup validation rejects a lower value. The central deployment config exposes the delivery timeout as
`PLAN_KAFKA_DELIVERY_TIMEOUT_MS` (default 30000 ms).
