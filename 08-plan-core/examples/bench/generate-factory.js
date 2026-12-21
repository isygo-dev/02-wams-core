#!/usr/bin/env node
// Generates the Lot 0 load benchmark of the multi-project factory (scenario S2 of the Workforce production plan):
// optional line runs, each tied to its operator tasks by `same_presence`, machine alternatives, simultaneous
// dependencies between lines, weekly relaxable `cumulative_target` per line. Shape of one run (see ../g15-line-runs.json):
//   run-<line>-<day>-<shift>    machine role (1 of 2-3 alternatives), tags line-<line> and run-<line>-<day>-<shift>
//   op-<line>-<day>-<shift>-<k> employee role (eligible list of ~30), tag run-<line>-<day>-<shift>
//
//   node generate-factory.js [--days 28] [--lines 15] [--machines 45] [--employees 120] [--tick 60]
//                            [--seed 1] [--time 300] [--out factory-s2.json]
//
// Seeded, so the file is reproducible. The output is large and is NOT committed (generate it on demand).
// What it measures: size of the model (tasks, literals, constraints), time to the first solution and to an acceptable
// solution, memory. The decision thresholds are in docs/operations/factory-benchmark.md.
const fs = require('fs');
const path = require('path');

function rng(seed) { // mulberry32
    let a = seed >>> 0;
    return () => {
        a = (a + 0x6D2B79F5) >>> 0;
        let t = a;
        t = Math.imul(t ^ (t >>> 15), t | 1);
        t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
        return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
    };
}

function args() {
    const defaults = {days: 28, lines: 15, machines: 45, employees: 120, tick: 60, seed: 1, time: 300, out: 'factory-s2.json'};
    const result = {...defaults};
    for (let i = 2; i < process.argv.length; i += 2) {
        const key = process.argv[i].replace(/^--/, '');
        if (!(key in defaults)) {
            throw new Error('unknown option --' + key);
        }
        result[key] = key === 'out' ? process.argv[i + 1] : Number(process.argv[i + 1]);
    }
    return result;
}

const o = args();
const rand = rng(o.seed);
const DAY_MS = 86400000;
const HOUR_MS = 3600000;
const start = Date.UTC(2026, 8, 7, 6, 0, 0); // Monday 06:00 UTC, first shift start
const SHIFT_HOURS = 8;
const SHIFTS_PER_DAY = 3;
const iso = ms => new Date(ms).toISOString().replace('.000Z', 'Z');
const pad = n => String(n).padStart(2, '0');

const resources = [];
for (let m = 0; m < o.machines; m++) {
    resources.push({id: 'M' + pad(m), typeId: 'machine', name: 'Machine ' + m, capacity: 1});
}
for (let e = 0; e < o.employees; e++) {
    // two rotating days off per week
    const unavailable = [];
    for (let w = 0; w * 7 < o.days; w++) {
        for (let k = 0; k < 2; k++) {
            const day = w * 7 + ((e + k * 3) % 7);
            if (day < o.days) {
                unavailable.push({start: iso(start + day * DAY_MS), end: iso(start + (day + 1) * DAY_MS)});
            }
        }
    }
    resources.push({id: 'E' + String(e).padStart(3, '0'), typeId: 'employee', name: 'Employee ' + e, capacity: 1, unavailable});
}

// line definitions: own machines, a shared machine, operators needed, eligible employees, priority prize
const lines = [];
for (let k = 0; k < o.lines; k++) {
    const own = [(3 * k) % o.machines, (3 * k + 1) % o.machines];
    const shared = (o.machines - 1 - (k % 5)) % o.machines;
    const eligible = [];
    for (let j = 0; j < 30; j++) {
        eligible.push('E' + String((k * 8 + j) % o.employees).padStart(3, '0'));
    }
    lines.push({
        id: 'L' + pad(k),
        machines: [...new Set([...own, shared])].map(m => 'M' + pad(m)),
        operators: 2 + Math.floor(rand() * 3), // 2..4
        eligible,
        prize: [10, 50, 100][k % 3],
        // every third line is "C" of an A, B, C triple: it needs the two previous lines in the same shift
        upstream: k % 5 === 2 ? [k - 1, k - 2] : [],
    });
}

const tasks = [];
let runCount = 0;
let operatorCount = 0;
for (let d = 0; d < o.days; d++) {
    for (let s = 0; s < SHIFTS_PER_DAY; s++) {
        const shiftStart = start + d * DAY_MS + s * SHIFT_HOURS * HOUR_MS;
        const shiftEnd = shiftStart + SHIFT_HOURS * HOUR_MS;
        const duration = (SHIFT_HOURS * HOUR_MS) / (o.tick * 1000);
        for (const line of lines) {
            const key = `${line.id}-D${pad(d)}-S${s + 1}`;
            const runId = 'run-' + key;
            const run = {
                id: runId, duration, required: false, prize: line.prize,
                release: iso(shiftStart), deadline: iso(shiftEnd),
                requirements: [{role: 'machine', selector: {resourceIds: line.machines}, count: 1}],
                tags: ['line-' + line.id, runId],
            };
            if (line.upstream.length > 0) {
                run.predecessors = line.upstream.map(u => ({
                    taskId: `run-${lines[u].id}-D${pad(d)}-S${s + 1}`, type: 'START_START', minLag: 0, presence: 'IMPLIES'}));
            }
            tasks.push(run);
            runCount++;
            for (let k = 0; k < line.operators; k++) {
                tasks.push({
                    id: `op-${key}-${k + 1}`, duration, required: false, prize: 0,
                    release: iso(shiftStart), deadline: iso(shiftEnd),
                    requirements: [{role: 'employee', selector: {resourceIds: line.eligible}, count: 1}],
                    tags: [runId],
                });
                operatorCount++;
            }
        }
    }
}

const constraints = [{
    id: 'run-all-or-nothing', type: 'same_presence', enforcement: 'STRICTLY_REQUIRED',
    scope: {kind: 'all'}, params: {groupByTagPrefix: 'run-'},
}];
// weekly target per line: 70 % of the possible runs, relaxable; priority follows the line prize
for (const line of lines) {
    for (let w = 0; w * 7 < o.days; w++) {
        const days = Math.min(7, o.days - w * 7);
        const windowStart = start + w * 7 * DAY_MS;
        constraints.push({
            id: `target-${line.id}-W${w + 1}`, type: 'cumulative_target', enforcement: 'RELAXABLE_WITH_AUTHORIZATION',
            scope: {kind: 'tag', value: 'line-' + line.id},
            params: {
                quantityPerTask: 100, target: Math.ceil(0.7 * days * SHIFTS_PER_DAY) * 100,
                windowStart: iso(windowStart), deadline: iso(windowStart + days * DAY_MS),
            },
            relaxation: {authorized: true, priority: line.prize === 100 ? 5 : line.prize === 50 ? 2 : 0, maxRelaxation: 1.0},
        });
    }
}

const doc = {
    meta: {clientRef: 'bench-factory-s2', version: '2.0', domainName: 'factory', locale: 'en-US', timezone: 'UTC'},
    horizon: {start: iso(start), end: iso(start + o.days * DAY_MS), tickSeconds: o.tick},
    resources, tasks, constraints, objectives: [],
    solverOptions: {engine: 'cp_sat', maxTimeSeconds: o.time, numWorkers: 8, seed: 0, deterministic: false},
};
const file = path.resolve(process.cwd(), o.out);
fs.writeFileSync(file, JSON.stringify(doc));
console.log(JSON.stringify({
    file, bytes: fs.statSync(file).size, lines: o.lines, days: o.days, runs: runCount, operatorTasks: operatorCount,
    tasks: tasks.length, resources: resources.length, constraints: constraints.length,
    employeeCandidatesPerOperatorTask: 30,
}, null, 2));
