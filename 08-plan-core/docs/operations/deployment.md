# Plan service deployment

## Kafka job topic partitions

The service declares `plan-jobs` with `app.plan.kafka.jobs-topic-partitions` partitions (default 8) and the configured
replica count when creating a topic. Kafka does not reduce partitions on an existing topic; the `NewTopic` declaration
can increase an existing topic when the configured count is higher, but does not change its replication factor. Before
scaling consumers, ensure the existing topic has at least as many partitions as
`app.plan.kafka.consumers × service replicas`.

For clusters where topic administration is managed separately, increase the topic explicitly, for example:

```shell
kafka-topics --bootstrap-server <broker> --alter --topic isygo.plan.jobs --partitions 8
```

Changing the partition count can change key-to-partition mapping for future messages. Existing jobs are keyed by job
id, so the change does not alter their persisted state; apply it as a planned Kafka administration change and confirm
the effective partition count before increasing the worker consumer count.

## Terminal job events

The service creates `spring.kafka.topics.plan-jobs-events` (default `isygo.plan.jobs.events`) with eight partitions.
`PlanJobTerminalEventPublisher` publishes terminal metadata keyed by job id for worker completions, API cancellation,
recovery failures/cancellations, and dead-lettered jobs. It never includes request, result, or diagnostics payloads,
and an event-send failure does not change the persisted job outcome.
