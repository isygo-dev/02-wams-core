<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Work schedule published</title>
</head>
<body style="margin:0;padding:24px;background:#f4f5f7;font-family:Arial,sans-serif;color:#172b4d">
<main style="max-width:600px;margin:0 auto;padding:32px;background:#ffffff;border:1px solid #dfe1e3;border-radius:12px">
    <h1 style="margin-top:0;font-size:22px">Work schedule published</h1>
    <p>Hello ${(V_EMPLOYEE_NAME!"")?html},</p>
    <p>The work schedule <strong>${(V_SCHEDULE_CODE!"")?html}</strong> has been published.</p>
    <p>Schedule period: ${(V_START_DATE!"")?html} to ${(V_END_DATE!"")?html}</p>
    <p>Publication version: ${(V_PUBLICATION_VERSION!"")?html}</p>
    <p>This publication includes ${(V_CHANGED_ASSIGNMENT_COUNT!"0")?html} assignment changes.
        Sign in to Workforce to review your schedule.</p>
</main>
</body>
</html>
