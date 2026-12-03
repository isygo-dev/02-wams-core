# Plan API errors and troubleshooting

Plan error codes are stable wire values registered in
`eu.isygoit.enums.ErrorCodes` in `02-plan-shared`. Do not rename a published code;
change its explanation or add a new code instead. API messages are localized by
`plan.error.<lowercase code with dots>`; warning issues use
`plan.warning.<lowercase code with dots>`. The response `code` remains the
machine-readable value even when the translated message changes.

| Code                                                             | Meaning                                                           | First check                                                                                               |
|------------------------------------------------------------------|-------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| `INVALID_REQUEST`                                                | Request could not be decoded or failed a generic request check.   | Inspect the response `detail` and request path; correct the field or JSON shape.                          |
| `TENANT_REQUIRED`                                                | The request has no authenticated tenant scope.                    | Check token claims and tenant propagation; do not send a tenant in the request body.                      |
| `LIMIT_EXCEEDED`                                                 | A configured request or model limit was exceeded.                 | Check the relevant `app.plan.limits` setting and request dimensions before increasing limits.             |
| `PRECEDENCE_CYCLE`                                               | Task precedence contains a cycle.                                 | Follow the reported task path and remove or reverse a precedence edge.                                    |
| `ENGINE_UNSUPPORTED_FEATURE`                                     | The selected engine cannot solve a feature in this request.       | Read the issue path and the engine capability response; choose a supported engine or remove that feature. |
| `ENGINE_UNSUPPORTED_CONSTRAINT` / `ENGINE_UNSUPPORTED_OBJECTIVE` | The selected engine has no implementation for a requested family. | Compare the family against `GET /api/v1/private/plan/job/capabilities`.                                   |
| `SOLVE_AGAIN_SEED_RESULT_REQUIRED`                               | The source job has no solution to seed a new solve.               | Use a completed job whose result contains a solution.                                                     |
| `INVALID_LOCKED_ASSIGNMENTS`                                     | Locked assignment ids are blank or duplicated.                    | Send one complete pinned assignment per task id.                                                          |
| `SOLVER_BUSY` / `SOLVER_UNAVAILABLE`                             | Solve capacity is exhausted or the engine is unavailable.         | Retry after the configured queue/backoff interval; inspect host capacity and solver logs.                 |
| `INTERNAL_ERROR`                                                 | An unexpected server error occurred.                              | Use the request id and server logs; internal exception details are intentionally not returned.            |

Validation failures may include an `issues` array with stable issue codes, severity,
request path, English fallback, localized message, and arguments. Preserve the code
and path when presenting or relaying an issue to a client. `DiagnosticIssue` also
supports a message key, hint key, and related entity references for user-facing
correction flows.
