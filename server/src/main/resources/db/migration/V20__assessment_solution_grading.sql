-- ExamLense: an exam's model solution and AI grading against it.
-- The new columns sit on tables that already carry org_id and the org_isolation policy (V9).

-- The uploaded solution document (bucket exam-pdfs, key <org_id>/<exam_id>-solution.pdf) and the
-- state of reading it into the tasks' reference answers: null (not read yet), parsing, done, failed.
alter table assessment.exams add column solution_file_url text;
alter table assessment.exams add column solution_status text;
alter table assessment.exams add column solution_error text;
alter table assessment.exams add constraint exams_solution_status_check
    check (solution_status = any (array['parsing'::text, 'done'::text, 'failed'::text]));
-- The read that owns the 'parsing' state and when it started: a newer upload or read takes over,
-- an older run then writes nothing, and a read that never finished (a restart mid-read) counts as
-- interrupted after a while and may be started again.
alter table assessment.exams add column solution_run_id uuid;
alter table assessment.exams add column solution_started_at timestamptz;

-- A grade set by the AI judge explains itself and names the model that set it; both stay null for
-- a grade a person set from scratch.
-- The AI grading run that holds the exam: one at a time, so a second start cannot grade every task
-- twice; a run that never finished (a restart) is taken over after a while.
alter table assessment.exams add column ai_grade_run_id uuid;
alter table assessment.exams add column ai_grade_started_at timestamptz;

alter table assessment.task_grades add column rationale text;
alter table assessment.task_grades add column grader_model text;
