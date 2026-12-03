#!/usr/bin/env node
// Generates scaled school-timetable benchmark requests (same shape as ../g12-school-timetable.json).
//   node generate-school.js            -> school-m / school-l / school-xl (+ "-nc" variants without no_overlap)
// The "-nc" variants exist because Timefold has no no_overlap contributor (see ../README.md note on G12).
// Seeded, so the files are reproducible. Real Pilot requests can be dropped next to these and listed in bench.yml.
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

const SUBJECTS = ['math', 'science', 'french', 'english', 'history', 'pe', 'art', 'music'];
const DAYS = ['mon', 'tue', 'wed', 'thu', 'fri'];
const PERIODS = 7;

function build(name, classes, teachersPerSubject, lessonsPerSubject, seed, withNoOverlap) {
    const rand = rng(seed);
    const start = Date.UTC(2026, 8, 7, 7, 0, 0);
    const slots = [];
    DAYS.forEach((day, d) => {
        for (let p = 0; p < PERIODS; p++) {
            const s = start + d * 86400000 + p * 3600000;
            slots.push({
                id: `${day}-p${p + 1}`, typeId: 'period', label: `${day} P${p + 1}`,
                start: new Date(s).toISOString().replace('.000Z', 'Z'),
                end: new Date(s + 3600000).toISOString().replace('.000Z', 'Z'),
                cost: d + p * 0.2, // later in the week / day costs more
                attributes: {day, periodNumber: p + 1},
            });
        }
    });
    const slotIds = slots.map(s => s.id);
    const resources = [];
    for (const subject of SUBJECTS) {
        for (let t = 0; t < teachersPerSubject; t++) {
            resources.push({
                id: `teacher-${subject}-${t + 1}`, typeId: 'teacher', name: `${subject} teacher ${t + 1}`,
                capacity: 1, skills: [subject]
            });
        }
    }
    const tasks = [];
    for (let c = 0; c < classes; c++) {
        const classId = `C${String(c + 1).padStart(3, '0')}`;
        for (const subject of SUBJECTS) {
            for (let l = 0; l < lessonsPerSubject; l++) {
                // each lesson can start in ~85% of the slots (room / availability restrictions)
                const allowed = slotIds.filter(() => rand() < 0.85);
                tasks.push({
                    id: `${classId}-${subject}-${l + 1}`, typeId: 'lesson', name: `${classId} ${subject} ${l + 1}`,
                    tags: [`class-${classId}`], startSlots: allowed.length ? allowed : slotIds,
                    requirements: [{role: 'teacher', selector: {skills: [subject]}}],
                    attributes: {classId, subject},
                });
            }
        }
    }
    const constraints = withNoOverlap ? [{
        id: 'class-no-overlap', type: 'no_overlap', enforcement: 'STRICTLY_REQUIRED',
        scope: {kind: 'all'}, params: {groupByTagPrefix: 'class-'},
    }] : [];
    return {
        meta: {
            clientRef: name,
            version: '2.0',
            domainName: 'school-timetable',
            locale: 'en-US',
            timezone: 'Europe/Paris'
        },
        domain: {
            resourceTypes: [{id: 'teacher', attributes: ['name']}],
            taskTypes: [{id: 'lesson', attributes: ['classId', 'subject']}],
            slotTypes: [{id: 'period', attributes: ['day', 'periodNumber']}],
        },
        horizon: {
            start: new Date(start).toISOString().replace('.000Z', 'Z'),
            end: new Date(start + 4 * 86400000 + PERIODS * 3600000).toISOString().replace('.000Z', 'Z'),
            tickSeconds: 3600
        },
        slots, resources, tasks, constraints,
        objectives: [{id: 'prefer-early-slots', type: 'minimize_slot_cost', weight: 1}],
        solverOptions: {engine: 'cp_sat', maxTimeSeconds: 30, numWorkers: 1, seed: 0},
    };
}

// classes, teachers per subject, lessons per subject per class (a class has 8*lessons periods of 35)
const SIZES = [
    ['school-m', 12, 3, 3],    //  288 tasks,  24 teachers
    ['school-l', 40, 10, 3],   //  960 tasks,  80 teachers
    ['school-xl', 120, 30, 3], // 2880 tasks, 240 teachers
];
SIZES.forEach(([name, classes, teachers, lessons], i) => {
    for (const nc of [false, true]) {
        const label = nc ? `${name}-nc` : name;
        const request = build(label, classes, teachers, lessons, 1000 + i, !nc);
        fs.writeFileSync(path.join(__dirname, `${label}.json`), JSON.stringify(request));
        console.log(label, 'tasks', request.tasks.length, 'resources', request.resources.length);
    }
});
